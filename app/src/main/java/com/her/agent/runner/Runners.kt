package com.her.agent.runner

import com.her.agent.prompt.ContextBuilder
import com.her.agent.prompt.Identity
import com.her.agent.tools.QUIET_SAVES
import com.her.agent.tools.REPLY_FIELD
import com.her.agent.tools.ToolRegistry
import com.her.agent.tools.SHARED_ACTIVITY
import com.her.companion.saveActivityReply
import com.her.agent.tools.energyAverages
import com.her.core.redactSecrets
import com.her.data.remote.LlmClient
import com.her.data.remote.LlmException
import com.her.data.remote.visibleText
import com.her.data.repository.HerRepository
import com.her.data.secure.AppSettingsStore
import com.her.data.secure.LlmSettings
import com.her.domain.AgentQueueItem
import com.her.domain.PHOTO_LABEL
import com.her.domain.PHOTO_REFUSED_LABEL
import com.her.domain.imageNames
import com.her.domain.promptText
import com.her.domain.AgentRun
import com.her.domain.AgentRunStatus
import com.her.domain.AgentRunType
import com.her.domain.ChatMessage
import com.her.domain.GroceryStatus
import com.her.domain.LlmMessage
import com.her.domain.LlmResponse
import com.her.domain.MessageRole
import com.her.domain.MessageStatus
import com.her.domain.QueueStatus
import com.her.notify.NotificationPolicy
import com.her.notify.NotifyDecision
import com.her.notify.Notifier
import com.her.notify.alreadySaidProactively
import com.her.work.BackgroundRunPolicy
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class CallBudget(val maxCalls: Int) {
    var used: Int = 0
        private set

    fun canCall(): Boolean = used < maxCalls

    /** The next call is the last one; it should produce a reply instead of more tool calls. */
    fun isFinalCall(): Boolean = canCall() && used == maxCalls - 1

    fun consume() {
        used += 1
    }
}

/** Why a model call failed, in words for the person. */
enum class TurnFailure(val english: String, val persian: String) {
    OutOfCredit("Your API credit has run out.", "اعتبار API تمام شده."),
    BadKey("Your API key was refused.", "کلید API پذیرفته نشد."),
    BadSettings(
        "The model settings don't look right. Check the model name and Base URL.",
        "تنظیمات مدل درست به نظر نمی‌رسد. نام مدل و Base URL را بررسی کن.",
    ),
    Busy("The model is getting too many requests right now.", "مدل الان درخواست‌های زیادی دریافت می‌کند."),
    ServerDown("The model's server is having trouble right now.", "سرور مدل الان مشکل دارد."),
    Unreachable(
        "I can't reach the model. Check your connection and the Base URL.",
        "به مدل دسترسی ندارم. اینترنت و Base URL را بررسی کن.",
    ),
    Glitch("Something went wrong while I was answering.", "موقع جواب دادن مشکلی پیش آمد."),
}

data class TurnResult(
    val assistantText: String?,
    val failed: Boolean,
    val error: String?,
    val callsUsed: Int,
    val runId: String,
    /** Why a chat turn failed, for the screen only: never saved to chat or sent to the model. */
    val notice: String? = null,
    val failure: TurnFailure? = null,
    /** She had something to say and the notification policy held it back (quiet hours, too soon after the last one). */
    val held: Boolean = false,
)

sealed class TurnState {
    data object Idle : TurnState()
    data object Thinking : TurnState()
    data class Streaming(val text: String) : TurnState()
}

class AgentOrchestrator(
    private val repo: HerRepository,
    private val llm: LlmClient,
    private val llmSettings: () -> LlmSettings,
    private val settings: AppSettingsStore,
    private val contextBuilder: ContextBuilder,
    private val tools: ToolRegistry,
    private val notifier: Notifier,
    private val policy: NotificationPolicy,
    private val retryDelayMs: (attempt: Int) -> Long = { attempt -> 1000L shl attempt },
    private val appraiser: com.her.feelings.FastAppraiser? = null,
    /** The day their week starts, when the morning briefing also looks back at the week; null turns that off. */
    private val weekStart: () -> java.time.DayOfWeek? = { null },
    /** Today's forecast as JSON for the morning note, or null when weather is off or unavailable. */
    private val weatherNote: suspend () -> String? = { null },
    /** Photos waiting to go, let go once she has answered them. */
    private val attachments: com.her.data.remote.Attachments? = null,
    /** Whether they can see her now. When they can't, her answer goes out as a notification too. */
    private val onScreen: () -> Boolean = { true },
) {
    // ponytail: one lock for every run; a waiting chat makes a background run stop at its next round,
    // so chat waits at most one background call. Cancel that in-flight call too if one round is still too long.
    private val runMutex = Mutex()
    private val chatWaiting = AtomicInteger(0)
    private val _turnState = MutableStateFlow<TurnState>(TurnState.Idle)
    val turnState: StateFlow<TurnState> = _turnState.asStateFlow()

    private fun nowMillis(): Long = repo.clock.nowMillis()

    suspend fun enqueueUserMessage(text: String, metadataJson: String? = null): ChatMessage {
        val message = repo.newChatMessage(MessageRole.USER, text, MessageStatus.PENDING, metadataJson)
        repo.saveMessage(message)
        if (settings.read().swipedNudges > 0) settings.update { it.copy(swipedNudges = 0) }
        com.her.companion.noteAnswered(repo, message)
        com.her.companion.notePeopleMentioned(repo, message)
        return message
    }

    suspend fun processOutbox(): TurnResult? {
        chatWaiting.incrementAndGet()
        try {
            runMutex.lock()
        } finally {
            chatWaiting.decrementAndGet()
        }
        try {
            return coroutineScope {
                val answer = async { sendPending() }
                answering = answer
                try {
                    answer.await()
                } catch (e: CancellationException) {
                    // Only the answer was stopped, so whoever asked for it goes on; if they were cancelled, so is this scope.
                    ensureActive()
                    null
                }
            }
        } finally {
            answering = null
            runMutex.unlock()
        }
    }

    /** The answer being written now, whoever asked for it: the screen, the outbox job, or her catching up as the app opens. */
    @Volatile private var answering: Job? = null

    /** Stops that answer, or returns null when there is none. The messages it was for stay pending. */
    fun stopAnswering(): Job? = answering?.also { it.cancel() }

    private suspend fun sendPending(): TurnResult? {
        val pending = repo.pendingUserMessages()
        if (pending.isEmpty()) return null
        val joined = pending.joinToString("\n\n") { it.promptText() }
        val result = runTurn(
            type = AgentRunType.CHAT,
            budget = CallBudget(settings.read().chatToolCallLimit.coerceAtLeast(1)),
            latestUserText = joined,
            extraSystem = null,
            persistAssistant = true,
            allowNotify = false,
            streamToUi = true,
            writeAnchor = pending.first(),
        )
        if (!result.failed) {
            repo.markSent(pending.map { it.id })
            // Nothing is left to retry, and what her tools returned must not outlive a memory or bookmark they delete.
            repo.getMessage(pending.first().id)?.takeIf { TurnWrites.KEY in it.metadataJson.orEmpty() }
                ?.let { repo.saveMessage(it.copy(metadataJson = TurnWrites.drop(it.metadataJson), version = it.version + 1)) }
            attachments?.delete(pending.flatMap { it.imageNames() })
            result.assistantText?.let { answer ->
                // They replied from a notification or the widget, or left before she was done.
                if (!onScreen()) notifier.showAnswer(answer)
                // The reply is already out; feeling how the message landed comes after it.
                appraiser?.appraise(pending, answer)
            }
        }
        return result
    }

    /**
     * [gated] runs skip the model unless something it has not seen yet came due; scheduled wakeups pass it.
     * [onPassStart] runs once a pass holds the lock and will call the model, not when it skips or waits its turn.
     */
    suspend fun runHourly(gated: Boolean = false, onPassStart: suspend () -> Unit = {}): TurnResult = runMutex.withLock {
        val app = settings.read()
        val last = app.lastHourlyRunAt
        val now = nowMillis()
        // Noticing that her opening went unanswered needs no model call, so it happens even when the pass skips.
        com.her.companion.noteUnanswered(repo, swiped = false)
        if (now - last < 20 * 60 * 1000 && last > 0) {
            repo.logActivity("hourly", "Skipped; ran recently.")
            return TurnResult(null, false, null, 0, "skipped")
        }
        if (gated && overBackgroundBudget("hourly")) return TurnResult(null, false, null, 0, "skipped")
        if (gated && BackgroundRunPolicy.inConversation(repo.lastUserMessage()?.createdAt ?: 0L, now)) {
            repo.logActivity("hourly", "Skipped; they are in a conversation.")
            return TurnResult(null, false, null, 0, "skipped")
        }
        val openings = com.her.companion.openings(repo, settings)
        val day = repo.now().toLocalDate()
        // Each opening wakes the pass once a day; she may still choose silence.
        val triggers = contextBuilder.triggers(BackgroundRunPolicy.HOURLY_EVENT_HORIZON_MS) + openings.map { "reach:${it.about}:$day" }
        if (gated && triggers.all { it in app.lastHourlyTriggers }) {
            repo.logActivity("hourly", "Skipped; nothing new.")
            return TurnResult(null, false, null, 0, "skipped")
        }
        onPassStart()
        val result = runTurn(
            type = if (now - last > 3 * 60 * 60 * 1000 && last > 0) AgentRunType.CATCH_UP else AgentRunType.HOURLY,
            budget = CallBudget(10),
            latestUserText = null,
            extraSystem = Identity.HOURLY_PROMPT + com.her.companion.openingsSection(openings),
            persistAssistant = false,
            allowNotify = true,
        )
        if (!result.failed) {
            // A nudge that was held back has not been delivered, so what prompted it stays new for the next pass.
            settings.update { it.copy(lastHourlyRunAt = now, lastHourlyTriggers = if (result.held) it.lastHourlyTriggers else triggers) }
        }
        if (result.assistantText.isNullOrBlank()) {
            repo.logActivity("hourly", "No notification sent.")
        }
        return result
    }

    /** The nightly runs after midnight, so its "today" is the day that just ended. */
    private suspend fun reviewDay(): String {
        val now = repo.now()
        val day = if (now.hour < 12) now.minusDays(1) else now
        return "\n\nThe day under review is ${day.format(java.time.format.DateTimeFormatter.ofPattern("EEEE, MMMM d", java.util.Locale.US))}. " +
            "\"Today\" in these steps means that day, and \"tomorrow\" means the day after it, even though the clock is past midnight."
    }

    suspend fun runNightly(gated: Boolean = false, onPassStart: suspend () -> Unit = {}): TurnResult = runMutex.withLock {
        val today = repo.today().toString()
        val app = settings.read()
        if (app.lastNightlyDate == today) {
            repo.logActivity("nightly", "Already completed for $today")
            return TurnResult(null, false, null, 0, "skipped")
        }
        if (gated && overBackgroundBudget("nightly")) return TurnResult(null, false, null, 0, "skipped")
        val lastUserAt = repo.lastUserMessage()?.createdAt ?: 0L
        if (gated && !BackgroundRunPolicy.nightlyHasNews(lastUserAt, app.lastNightlyRunAt)) {
            repo.logActivity("nightly", "Skipped; nothing new since last night.")
            return TurnResult(null, false, null, 0, "skipped")
        }
        onPassStart()
        val started = nowMillis()
        // Steps finished earlier today (a pass that failed or yielded to chat partway) are not run again.
        val done = app.nightlyProgress.substringAfter("$today:", "0").toIntOrNull() ?: 0
        var result = TurnResult(null, false, null, 0, "skipped")
        var calls = 0
        for ((index, phase) in Identity.NIGHTLY_PHASES.withIndex().drop(done)) {
            val days = if (index == Identity.NIGHTLY_PHASES.lastIndex) com.her.agent.tools.daysToRemember(repo) else emptyList()
            result = runTurn(
                type = AgentRunType.NIGHTLY,
                budget = CallBudget(phase.calls),
                latestUserText = null,
                extraSystem = phase.prompt + reviewDay() + days.takeIf { it.isNotEmpty() }?.let { "\n\nDays to remember: ${it.joinToString(", ")}" }.orEmpty(),
                persistAssistant = false,
                allowNotify = false,
                offers = phase.offers,
            )
            calls += result.callsUsed
            if (result.failed) break
            settings.update { it.copy(nightlyProgress = "$today:${index + 1}") }
        }
        result = result.copy(callsUsed = calls)
        if (!result.failed) {
            settings.update { it.copy(lastNightlyDate = today, lastNightlyRunAt = started) }
            // Once a night: she moves a little toward any trait they asked her to work on.
            repo.stepPersonaTargets()
            repo.expireShortTermMemories().takeIf { it > 0 }?.let { repo.logActivity("nightly", "Let $it short-term memories go past their expiry.") }
            repo.logActivity("nightly", "Consolidation finished with ${result.callsUsed} calls.")
        } else {
            repo.logActivity("nightly", "Failed: ${result.error}")
        }
        return result
    }

    suspend fun runBriefing(gated: Boolean = false, onPassStart: suspend () -> Unit = {}): TurnResult = runMutex.withLock {
        val now = repo.now()
        val today = now.toLocalDate().toString()
        if (settings.read().lastBriefingDate == today) {
            repo.logActivity("briefing", "Already generated for $today")
            return TurnResult(null, false, null, 0, "skipped")
        }
        if (gated) {
            if (overBackgroundBudget("briefing")) return TurnResult(null, false, null, 0, "skipped")
            if (BackgroundRunPolicy.briefingTooLate(now.toLocalTime(), settings.read().quietHours.endLocalTime())) {
                repo.logActivity("briefing", "Skipped; too late for a morning note.")
                return TurnResult(null, false, null, 0, "skipped")
            }
            val endOfDay = now.toLocalDate().plusDays(1).atStartOfDay(now.zone).toInstant().toEpochMilli()
            val nowMs = now.toInstant().toEpochMilli()
            val dayHasContent = contextBuilder.triggers(endOfDay - nowMs, agentItems = false).isNotEmpty() ||
                repo.agentQueue().any { it.status.name == "OPEN" && it.description.startsWith(Identity.MORNING_NOTE) && (it.dueAt ?: Long.MAX_VALUE) < endOfDay }
            val lastUserAt = repo.lastUserMessage()?.createdAt ?: 0L
            BackgroundRunPolicy.briefingAwaySkip(lastUserAt, nowMs, dayHasContent)?.let { reason ->
                repo.logActivity("briefing", reason)
                return TurnResult(null, false, null, 0, "skipped")
            }
        }
        onPassStart()
        val weather = runCatching { weatherNote() }.getOrNull()?.let { "\n\n" + Identity.BRIEFING_WEATHER_PROMPT + "\n" + it }.orEmpty()
        val energy = energyNote()
        val result = runTurn(
            type = AgentRunType.BRIEFING,
            budget = CallBudget(8),
            latestUserText = null,
            extraSystem = Identity.BRIEFING_PROMPT + (if (now.dayOfWeek == weekStart()) "\n\n" + Identity.WEEKLY_REVIEW_PROMPT else "") + weather + watchNote() + energy,
            persistAssistant = true,
            allowNotify = true,
        )
        if (!result.failed && !result.assistantText.isNullOrBlank()) {
            settings.update { it.copy(lastBriefingDate = today, energyDropNotedAt = if (energy.isEmpty()) it.energyDropNotedAt else nowMillis()) }
        }
        return result
    }

    /** A sustained drop in their energy, said once a week at most, in the morning note. */
    private suspend fun energyNote(): String {
        val now = nowMillis()
        if (now - settings.read().energyDropNotedAt < 7 * 24 * 60 * 60 * 1000L) return ""
        val (recent, before) = repo.energyAverages(now, minEntries = 3)
        if (!com.her.agent.tools.energyDropped(recent, before)) return ""
        return "\n\n" + Identity.BRIEFING_ENERGY_PROMPT + "\nThis week's average energy: $recent of 5. The three weeks before: $before."
    }

    /** The topics on their watch list for the morning note to look up, only while web search is on. */
    private suspend fun watchNote(): String {
        if (!settings.read().webSearchEnabled) return ""
        // ponytail: three topics a morning keeps the briefing inside its 8 calls; rotate through the rest if lists grow.
        val topics = repo.groceries().filter { it.list == Identity.WATCH_LIST && it.status == GroceryStatus.ACTIVE }.take(3)
        return if (topics.isEmpty()) "" else "\n\n" + Identity.BRIEFING_WATCH_PROMPT + "\n" + topics.joinToString("\n") { "- " + it.name }
    }

    /** True, and logged, once today's hourly, nightly and briefing tokens reach the limit set in Settings. */
    private suspend fun overBackgroundBudget(kind: String): Boolean {
        // ponytail: checked before a pass, so one pass can overshoot the limit by its own size.
        val cap = settings.read().backgroundTokenCap
        if (cap <= 0 || (repo.usageToday()?.backgroundTokens ?: 0L) < cap) return false
        repo.logActivity(kind, "Skipped; today's background token limit is used.")
        return true
    }

    private suspend fun runTurn(
        type: AgentRunType,
        budget: CallBudget,
        latestUserText: String?,
        extraSystem: String?,
        persistAssistant: Boolean,
        allowNotify: Boolean,
        streamToUi: Boolean = false,
        writeAnchor: com.her.domain.ChatMessage? = null,
        offers: (String) -> Boolean = { true },
    ): TurnResult = withContext(Dispatchers.IO) {
        val runId = com.her.core.newId()
        val started = nowMillis()
        repo.saveRun(AgentRun(runId, type, started, null, 0, AgentRunStatus.RUNNING, null, null))
        val background = settings.read().backgroundModel.trim()
        val configured = llmSettings().let { if (type != AgentRunType.CHAT && background.isNotEmpty()) it.copy(model = background) else it }
        if (streamToUi) _turnState.value = TurnState.Thinking
        tools.runType = type
        tools.turnStartedAt = started
        tools.afterReply.clear()
        tools.openGroups.clear()
        val receipts = mutableListOf<Receipt>()
        val shownLists = mutableListOf<String>()
        // Nothing that suspends goes above this line: a stop there would skip the clean-up below and leave her thinking.
        try {
            if (type == AgentRunType.CHAT) {
                tools.openGroups += com.her.agent.tools.ToolGroup.atStart(repo, settings, tools.groupOpenedAt,
                    retried = TurnWrites.load(writeAnchor?.metadataJson).filter { it.name == com.her.agent.tools.OPEN_TOOLS }.map { it.arguments })
            }
            val buildStarted = nowMillis()
            // An hourly look-in only needs the last few messages; nightly and briefing keep the full window.
            val built = contextBuilder.build(latestUserText, recentLimit = if (type == AgentRunType.HOURLY || type == AgentRunType.CATCH_UP) 8 else 24, open = tools.openGroups.toSet())
            if (type == AgentRunType.CHAT && latestUserText != null) com.her.data.retrieval.strengthenRecalled(repo, built.retrieved, latestUserText)
            val messages = built.messages.toMutableList()
            var anchor = writeAnchor
            val priorWrites = TurnWrites.load(anchor?.metadataJson)
            val already = if (priorWrites.isNotEmpty()) {
                "Already completed for this message, do not repeat:\n${TurnWrites.describe(priorWrites)}"
            } else {
                null
            }
            val systemExtra = listOfNotNull(extraSystem, already).joinToString("\n\n").takeIf { it.isNotBlank() }
            // The run's task goes after the context, right before the conversation, so it is what the model reads last
            // before deciding; ahead of a long bundle it read as a reply to the last message.
            if (systemExtra != null) {
                messages.add(2, LlmMessage(role = "system", content = systemExtra))
            }
            repo.logDebug("prompt", "contextChars=${built.systemBundle.length} historyMsgs=${messages.count { it.role == "user" || it.role == "assistant" }} totalChars=${messages.sumOf { it.content?.length ?: 0 }} buildMs=${nowMillis() - buildStarted}")
            repo.logDebug("retrieved", built.retrieved.joinToString("\n") { "${it.memoryType}:${it.id}" })
            var lastText: String? = null
            var withholdTools = false
            var proactive: String? = null
            var proactivePersisted = false
            var companionAttempted = false
            var companionKey: String? = null
            var initiativeAbout: String? = null
            var askedAgain = false
            val failedSame = mutableMapOf<String, Int>()
            var explained = tools.openGroups.toSet()
            while (budget.canCall()) {
                // A message is waiting: stop here and let it go first. A run that already has a nudge to deliver finishes.
                if (type != AgentRunType.CHAT && proactive == null && chatWaiting.get() > 0) {
                    repo.saveRun(AgentRun(runId, type, started, nowMillis(), budget.used, AgentRunStatus.CANCELLED, YIELDED, null))
                    repo.logActivity(type.name.lowercase(), "Paused so your message could go first.")
                    return@withContext TurnResult(null, true, YIELDED, budget.used, runId)
                }
                // On the last call, withhold tools so the model has to answer instead of ending silently.
                val roundTools = if (budget.isFinalCall() || withholdTools) emptyList() else tools.specsFor(type).filter { offers(it.name) }
                budget.consume()
                val round = StringBuilder()
                suspend fun ask() = callWithRetry(type) {
                    round.clear()
                    if (streamToUi) {
                        llm.stream(configured, messages, roundTools) { delta ->
                            round.append(delta)
                            _turnState.value = TurnState.Streaming(visibleText(round.toString()))
                        }
                    } else {
                        llm.complete(configured, messages, roundTools)
                    }
                }
                val response = try {
                    ask()
                } catch (e: LlmException) {
                    // A text-only model turns the photo down; without this every Try again would send it and fail again.
                    if (!dropImages(messages, e)) throw e
                    repo.logActivity("llm", "The model can't take images; answering from the photo's reading.")
                    ask()
                }
                repo.recordUsage(
                    type,
                    response.usage.inputTokens,
                    response.usage.outputTokens,
                    response.usage.latencyMs,
                    error = false,
                    cachedInputTokens = response.usage.cachedInputTokens,
                )
                repo.logDebug(
                    "usage",
                    "in=${response.usage.inputTokens} cached=${response.usage.cachedInputTokens} out=${response.usage.outputTokens} ms=${response.usage.latencyMs}",
                )
                val msg = response.message
                val roundText = Receipts.stripLeaked(msg.content.orEmpty()).ifBlank { visibleText(round.toString()) }
                var replyWithSave: String? = null
                val calls = msg.toolCalls.orEmpty().map { call ->
                    val args = if (call.name in QUIET_SAVES) runCatching { org.json.JSONObject(call.arguments) }.getOrNull() else null
                    if (args?.has(REPLY_FIELD) != true) return@map call
                    replyWithSave = visibleText(Receipts.stripLeaked(args.optString(REPLY_FIELD))).ifBlank { replyWithSave }
                    args.remove(REPLY_FIELD)
                    call.copy(arguments = args.toString())
                }
                repo.logDebug("llm", "responseChars=${response.rawJson.length} contentChars=${roundText.length} toolCalls=${calls.size}")
                if (calls.isEmpty()) {
                    if (Identity.isSilence(roundText)) break
                    // A provider's stock refusal must never be all they get, least of all in a crisis:
                    // ask once more, and if it refuses again send a fixed reply that checks they are safe.
                    if (type == AgentRunType.CHAT && isCannedRefusal(roundText)) {
                        lastText = refusalFallback(latestUserText.orEmpty(), askedToday = repo.recentMessages(80).any { it.role == MessageRole.ASSISTANT && it.content.startsWith(refusalFallback(latestUserText.orEmpty())) && nowMillis() - it.createdAt < 86_400_000L }) +
                            refusalExtras(latestUserText.orEmpty(), repo.activeUserUnderstandings().firstOrNull { it.facet == "trusted_person" }?.content,
                                com.her.core.crisisLines(repo.profileZone().id))
                        if (!askedAgain && budget.canCall()) {
                            askedAgain = true
                            repo.logActivity("llm", "Asked again after a stock refusal.")
                            continue
                        }
                        break
                    }
                    // Only this message reaches them. Text beside a tool call is the model's working notes.
                    if (roundText.isNotBlank()) {
                        lastText = if (type == AgentRunType.CHAT) roundText else dropLeadingReasoning(roundText)
                        if (lastText != roundText) repo.logActivity("llm", "Dropped working notes before a background message.")
                        break
                    }
                    // Chat and the briefing owe them words, so a blank ending gets one more call, without tools.
                    val owesReply = (type == AgentRunType.CHAT || type == AgentRunType.BRIEFING) && proactive == null && !companionAttempted
                    if (!owesReply || withholdTools) break
                    withholdTools = true
                    continue
                }
                // Quiet saves need no second call: the reply she sent with them goes out once they are all saved.
                val readyReply = replyWithSave?.takeIf {
                    type == AgentRunType.CHAT && calls.size <= MAX_CALLS_PER_ROUND && calls.all { call -> call.name in QUIET_SAVES } && isReply(it, latestUserText.orEmpty())
                }
                var allSaved = true
                if (streamToUi) _turnState.value = TurnState.Thinking
                messages += msg
                // Only these wait on the network, so they run together. Everything else is a quick local write or read, kept in order.
                val lookups = calls.take(MAX_CALLS_PER_ROUND)
                    .filter { call -> call.name in NETWORK_LOOKUPS && priorWrites.none { it.name == call.name && it.arguments == call.arguments } && (failedSame["${call.name}\n${call.arguments}"] ?: 0) < 2 }
                    .distinctBy { it.name to it.arguments }
                    .associate { call -> "${call.name}\n${call.arguments}" to async { tools.execute(call.name, call.arguments) } }
                calls.forEachIndexed { index, call ->
                    val key = "${call.name}\n${call.arguments}"
                    val replayed = priorWrites.firstOrNull { it.name == call.name && it.arguments == call.arguments }
                    val result = when {
                        index >= MAX_CALLS_PER_ROUND ->
                            com.her.domain.ToolResult(call.name, false, org.json.JSONObject().put("ok", false).put("error", "Too many tool calls in one round (max $MAX_CALLS_PER_ROUND)").toString())
                        replayed != null ->
                            com.her.domain.ToolResult(call.name, true, replayed.payloadJson)
                        (failedSame[key] ?: 0) >= 2 ->
                            com.her.domain.ToolResult(call.name, false, org.json.JSONObject().put("ok", false).put("error", "This tool call already failed twice; stop retrying it.").toString())
                        else -> (lookups[key]?.await() ?: tools.execute(call.name, call.arguments)).also { executed ->
                            if (executed.ok) {
                                priorWrites += TurnWrites.Write(call.name, call.arguments, executed.payloadJson)
                                anchor?.let { current ->
                                    val updated = current.copy(
                                        metadataJson = TurnWrites.save(current.metadataJson, priorWrites),
                                        updatedAt = nowMillis(),
                                        version = current.version + 1,
                                    )
                                    repo.saveMessage(updated)
                                    anchor = updated
                                }
                            } else {
                                failedSame[key] = (failedSame[key] ?: 0) + 1
                            }
                        }
                    }
                    if (!result.ok) allSaved = false
                    if (result.ok && replayed == null) Receipts.describe(call.name, call.arguments, result.payloadJson)?.let { receipts += it }
                    if (result.ok && call.name in Receipts.SHOWN_LIST_TOOLS) {
                        org.json.JSONObject(result.payloadJson).optString("list").takeIf { it.isNotBlank() && (it != com.her.domain.DEFAULT_LIST || call.name == "show_list" || call.name == "get_groceries") }?.let { shownLists += it }
                    }
                    if (call.name == "send_user_message" && result.ok) {
                        val content = runCatching { org.json.JSONObject(call.arguments).optString("content").trim() }.getOrDefault("")
                        if (content.isNotBlank() && !Identity.isSilence(content)) {
                            proactive = content
                            proactivePersisted = true
                        }
                    }
                    if (call.name == "send_companion_checkin") companionAttempted = true
                    if (call.name in setOf("send_learning_reminder", "send_companion_checkin", com.her.agent.tools.START_CONVERSATION) && result.ok &&
                        org.json.JSONObject(result.payloadJson).optBoolean("queued")) {
                        if (call.name == "send_companion_checkin") companionKey = org.json.JSONObject(result.payloadJson).getString("key")
                        if (call.name == com.her.agent.tools.START_CONVERSATION) initiativeAbout = org.json.JSONObject(result.payloadJson).getString("about")
                        proactive = org.json.JSONObject(call.arguments).getString("content")
                        proactivePersisted = false
                    }
                    if (call.name != SHARED_ACTIVITY && call.name !in com.her.agent.tools.companionToolNames) repo.logDebug("tool", redactSecrets("${call.name} ${call.arguments} -> ${result.payloadJson}"))
                    messages += LlmMessage(
                        role = "tool",
                        // Undo state is for the receipt, not for her.
                        content = forModel(if ("\"undo\"" in result.payloadJson) runCatching { org.json.JSONObject(result.payloadJson).apply { remove("undo") }.toString() }.getOrDefault(result.payloadJson) else result.payloadJson),
                        toolCallId = call.id,
                        name = call.name,
                    )
                }
                // The rules of a group she just opened sit with her other instructions: a tool result is cut when it is long,
                // and dropped when the turn is.
                (tools.openGroups - explained).forEach { messages.add(1, LlmMessage(role = "system", content = it.rules)) }
                explained = tools.openGroups.toSet()
                if (readyReply != null && allSaved) {
                    lastText = readyReply
                    break
                }
                elideToolResults(messages)
            }
            val cleaned = if (companionAttempted && type != AgentRunType.CHAT) null else lastText
            if (persistAssistant && cleaned != null) {
                // The briefing is sent on her own like any nudge, so it is flagged as one (see ContextBuilder.history).
                val meta = Receipts.toMetadata(receipts, shownLists)
                    .let { if (type == AgentRunType.CHAT) it else org.json.JSONObject(it ?: "{}").put("proactive", true).toString() }
                val reply = repo.newChatMessage(MessageRole.ASSISTANT, cleaned, MessageStatus.SENT, meta)
                // The activity she last kept: a LIST or quiet company called after it names none.
                val activity = priorWrites.filter { it.name == SHARED_ACTIVITY }.map { org.json.JSONObject(it.payloadJson) }.lastOrNull { it.has("activityId") }
                if (activity?.optJSONObject("activity")?.optString("status") == "ACTIVE") {
                    repo.saveActivityReply(reply, activity.getString("activityId"), activity.getLong("version"))
                } else repo.saveMessage(reply)
            }
            // A question she asked through a tool follows her answer.
            tools.afterReply.forEach { tools.onUserMessage(it) }
            // A message delivered with send_user_message still needs to reach the phone.
            // An opening she started goes out in her chosen words, not in any prose that followed the call.
            var notifyText = if (companionAttempted || initiativeAbout != null) proactive else cleaned ?: proactive
            var held = false
            // A suppressed check-in still drops her prose, so it can't slip the topic past suppression. Whatever else the
            // prose carried (an overdue nudge) was not delivered, so what prompted it stays new for the next pass.
            if (companionAttempted && companionKey == null && type != AgentRunType.CHAT && !lastText.isNullOrBlank()) {
                repo.logActivity("notify", "Held back her message after a suppressed check-in.")
                held = true
            }
            companionKey?.let { key ->
                val notice = repo.getCompanionRecord(key)
                val topic = notice?.let { repo.getCompanionRecord(it.parentId) }
                if (notice == null || notice.deletedAt != null || topic == null ||
                    com.her.companion.checkinBlock(repo, settings, topic, notice.data().optString("phase"), key) != null) notifyText = null
            }
            val deliveryText = notifyText
            if (allowNotify && deliveryText != null) {
                val alreadySaid = type in setOf(AgentRunType.HOURLY, AgentRunType.CATCH_UP) &&
                    alreadySaidProactively(repo.recentMessages(80), deliveryText, nowMillis(), started)
                val decision = if (alreadySaid) {
                    NotifyDecision(false, "already said", companionKey ?: "$type:${deliveryText.take(40)}")
                } else {
                    policy.shouldNotify(
                        key = companionKey ?: "$type:${deliveryText.take(40)}",
                        urgent = type == AgentRunType.BRIEFING,
                        now = repo.now(),
                    )
                }
                if (decision.notify) {
                    // Opening the app from the notification has to show the same words, so an autonomous
                    // reply that was not already saved (briefing, send_user_message) is saved first.
                    if ((!persistAssistant || cleaned == null) && (deliveryText != proactive || !proactivePersisted)) {
                        val meta = org.json.JSONObject().put("proactive", true)
                        initiativeAbout?.let { meta.put("initiative", it) }
                        repo.saveMessage(repo.newChatMessage(MessageRole.ASSISTANT, deliveryText, MessageStatus.SENT, meta.toString()))
                    }
                    notifier.companionNoticeKey = companionKey
                    notifier.show(deliveryText, type == AgentRunType.BRIEFING)
                    settings.update { it.copy(lastNotificationKey = decision.key, lastNotificationAt = nowMillis()) }
                } else {
                    repo.logActivity("notify", "Suppressed: ${decision.reason}")
                    held = !alreadySaid
                }
            }
            repo.saveRun(AgentRun(runId, type, started, nowMillis(), budget.used, AgentRunStatus.COMPLETED, null, null))
            TurnResult(cleaned, false, null, budget.used, runId, held = held)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val error = redactSecrets(e.message ?: "Unknown error")
            repo.saveRun(AgentRun(runId, type, started, nowMillis(), budget.used, AgentRunStatus.FAILED, error, null))
            repo.logActivity("error", error)
            val notice = if (persistAssistant) failureNotice(e, latestUserText.orEmpty()) else null
            TurnResult(null, true, error, budget.used, runId, notice, failureOf(e))
        } finally {
            tools.runType = AgentRunType.CHAT
            tools.turnStartedAt = Long.MAX_VALUE
            tools.afterReply.clear()
            if (streamToUi) _turnState.value = TurnState.Idle
        }
    }

    /** Takes the photos out of [messages] when [e] is the model refusing them. True when it did. */
    private fun dropImages(messages: MutableList<LlmMessage>, e: LlmException): Boolean {
        if (e.status == null || failureOf(e) != TurnFailure.BadSettings || messages.none { it.imageDataUrls.isNotEmpty() }) return false
        messages.replaceAll { m ->
            if (m.imageDataUrls.isEmpty()) m else m.copy(imageDataUrls = emptyList(), content = m.content?.replace(PHOTO_LABEL, PHOTO_REFUSED_LABEL))
        }
        return true
    }

    private suspend fun callWithRetry(type: AgentRunType, call: suspend () -> LlmResponse): LlmResponse {
        var attempt = 0
        while (true) {
            try {
                return call()
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                repo.recordUsage(type, 0, 0, 0, error = true)
                if (attempt >= MAX_RETRIES || !isRetryable(e)) throw e
                repo.logActivity("llm", "Retrying after: ${redactSecrets(e.message ?: e::class.java.simpleName)}")
                delay(retryDelayMs(attempt))
                attempt += 1
            }
        }
    }

    suspend fun seedOnboardingIfNeeded() {
        if (settings.read().onboardingSeeded) return
        if (repo.recentMessages(1).isNotEmpty()) {
            settings.update { it.copy(onboardingSeeded = true) }
            return
        }
        val profile = repo.getProfile()
        val user = profile.userName?.trim().orEmpty().ifBlank { "there" }
        val her = profile.assistantName?.trim().orEmpty().ifBlank { "Her" }
        repo.saveMessage(
            repo.newChatMessage(MessageRole.ASSISTANT, "Hi, $user. I'm $her.", MessageStatus.SENT, """{"onboarding":true}"""),
        )
        val now = nowMillis()
        repo.saveAgentQueue(
            AgentQueueItem(
                id = com.her.core.newId(),
                description = "Learn timezone and what matters right now — slowly, not as an interview.",
                status = QueueStatus.OPEN,
                priority = 0.8,
                dueAt = null,
                relatedEntityType = "onboarding",
                relatedEntityId = null,
                createdAt = now,
                updatedAt = now,
                deviceId = repo.deviceId,
                version = 1,
                deletedAt = null,
            ),
        )
        settings.update { it.copy(onboardingSeeded = true) }
    }

    companion object {
        const val MAX_RETRIES = 2
        const val MAX_TOOL_PAYLOAD_CHARS = 8_000
        const val MAX_CALLS_PER_ROUND = 8
        const val MAX_TURN_CHARS = 80_000

        private val NETWORK_LOOKUPS = com.her.agent.tools.WEB_TOOLS + com.her.agent.tools.WEATHER_TOOL
        const val YIELDED = "yielded to chat"

        /** Rate limits, server errors, truncated streams, and malformed bodies are worth another try. */
        internal fun isRetryable(e: IOException): Boolean = when (e) {
            is LlmException -> if (isOutOfCredit(e)) false else {
                val status = e.status
                val msg = e.message.orEmpty()
                status == 429 || (status != null && status >= 500) ||
                    (status == null && (msg.contains("malformed", ignoreCase = true) ||
                        msg.contains("no choices", ignoreCase = true) ||
                        msg.contains("truncated", ignoreCase = true)))
            }
            // No DNS answer means offline or a wrong Base URL; a second try a second later changes neither.
            is java.net.UnknownHostException -> false
            else -> true
        }

        private val creditMarkers = listOf("insufficient_quota", "insufficient credit", "insufficient balance", "insufficient funds", "out of credit", "credit balance")

        /** 402, or a provider saying the balance is empty (OpenAI sends that as a 429). */
        internal fun isOutOfCredit(e: Throwable): Boolean =
            e is LlmException && (e.status == 402 || creditMarkers.any { e.message.orEmpty().contains(it, ignoreCase = true) })

        private val englishCreditNotices = listOf(
            "Your API credit has run out, so I can't answer right now. Recharge it or buy credit on Her Cloud — your message is saved and will send after.",
            "I'm out of credit on your API key. Top it up, or get credit on Her Cloud, and I'll pick up your message right away.",
            "Looks like the account behind me has no credit left. Charge it or move to Her Cloud — your message is waiting.",
            "I can't think without credit, and the API balance just hit zero. Recharge it or buy some on Her Cloud; nothing you wrote is lost.",
            "The model says the credit is used up. Add credit to your key, or switch to Her Cloud, and I'll reply to what you sent.",
            "No credit left on the API, so I'm quiet for now. Top up or get credit on Her Cloud — I kept your message.",
            "Your API account needs a recharge before I can answer. Her Cloud is the quickest way; your message will send once it's charged.",
            "I hit the end of your API credit. Charge the account or buy credit on Her Cloud, and we'll carry on where we were.",
            "Out of credit — I can't reach the model until it's recharged. You can buy credit on Her Cloud; your message is saved.",
            "The balance on your API key is empty. Recharge it, or get credit on Her Cloud and paste the new settings — I'll answer then.",
        )

        private val persianCreditNotices = listOf(
            "اعتبار API تمام شده و الان نمی‌توانم جواب بدهم. شارژش کن یا از Her Cloud اعتبار بخر — پیامت ذخیره شده و بعدش فرستاده می‌شود.",
            "اعتبار کلید API تمام شده. شارژش کن یا از Her Cloud اعتبار بگیر، همان موقع پیامت را جواب می‌دهم.",
            "حسابی که با آن کار می‌کنم دیگر اعتبار ندارد. شارژش کن یا به Her Cloud برو — پیامت منتظر است.",
            "بدون اعتبار نمی‌توانم فکر کنم و موجودی API صفر شده. شارژش کن یا از Her Cloud بخر؛ چیزی از نوشته‌ات گم نشده.",
            "مدل می‌گوید اعتبار تمام شده. به کلیدت اعتبار اضافه کن یا به Her Cloud برو تا جواب پیامت را بدهم.",
            "اعتبار API تمام شده، برای همین فعلاً ساکتم. شارژ کن یا از Her Cloud اعتبار بگیر — پیامت را نگه داشته‌ام.",
            "حساب API قبل از جواب دادن به شارژ نیاز دارد. سریع‌ترین راه Her Cloud است؛ بعد از شارژ پیامت فرستاده می‌شود.",
            "به ته اعتبار API رسیدم. حساب را شارژ کن یا از Her Cloud اعتبار بخر تا از همان‌جا ادامه بدهیم.",
            "اعتبار تمام شده — تا شارژ نشود به مدل دسترسی ندارم. می‌توانی از Her Cloud اعتبار بخری؛ پیامت ذخیره شده.",
            "موجودی کلید API خالی است. شارژش کن یا از Her Cloud اعتبار بگیر و تنظیمات تازه را وارد کن — آن‌وقت جواب می‌دهم.",
        )

        private val persianScript = Regex("[\\u0600-\\u06FF]")

        /**
         * A background message in Persian that opens with paragraphs holding no Persian at all is the model's
         * untagged working notes ("We need autonomous morning brief…"), so those paragraphs are dropped.
         * ponytail: Persian only; an English user's leaked notes still get through. Upgrade: deliver background text only through a tool argument.
         */
        internal fun dropLeadingReasoning(text: String): String {
            val paragraphs = text.split(Regex("\\n\\s*\\n"))
            val first = paragraphs.indexOfFirst { persianScript.containsMatchIn(it) }
            return if (first <= 0) text else paragraphs.drop(first).joinToString("\n\n").trim()
        }

        /** Persian if the person just wrote in Persian, English otherwise; a random line so it doesn't feel canned. */
        internal fun creditNotice(lastUserText: String, random: kotlin.random.Random = kotlin.random.Random.Default): String =
            (if (persianScript.containsMatchIn(lastUserText)) persianCreditNotices else englishCreditNotices).random(random)

        /**
         * A reply sent with quiet saves that can go out as it is. No Persian in answer to Persian means working notes, not a reply.
         */
        internal fun isReply(text: String, lastUserText: String): Boolean = text.isNotBlank() && !Identity.isSilence(text) && !isCannedRefusal(text) &&
            (!persianScript.containsMatchIn(lastUserText) || persianScript.containsMatchIn(text))

        // ponytail: matches the one-line stock refusals seen from providers; add a variant when a new one shows up.
        private val cannedRefusal = Regex(
            """(?:(?:i['’]?m |i am )?sorry,?\s*(?:but\s+)?)?i\s*(?:can['’]?t|cannot|can not|am unable to|['’]m unable to|won['’]?t be able to)\s+(?:help|assist)(?: you)?\s+with\s+(?:that|this)(?: request)?\s*[.!]?""",
            RegexOption.IGNORE_CASE,
        )

        /** The provider's one-line "I can't assist with that request.", not a real reply that happens to decline something. */
        internal fun isCannedRefusal(text: String): Boolean = text.length < 120 && cannedRefusal.matches(text.trim())

        /** Who they said to reach and the crisis lines where they are, as paragraphs under the fallback; empty when neither is known. */
        internal fun refusalExtras(lastUserText: String, trusted: String?, lines: String?): String = listOfNotNull(
            trusted?.takeIf { it.isNotBlank() }?.take(80)?.let {
                if (persianScript.containsMatchIn(lastUserText)) "اگه می‌تونی، همین الان به $it خبر بده." else "If you can, reach out to $it right now."
            },
            lines,
        ).joinToString("") { "\n\n$it" }

        /** Said only when the model refused twice: what the safety rule asks for, in their language. Asked once today, it stays with them without asking again. */
        internal fun refusalFallback(lastUserText: String, askedToday: Boolean = false): String =
            if (askedToday) {
                if (persianScript.containsMatchIn(lastUserText)) "من اینجام، کنارت. اگر حالت سنگین‌تر شد، همین حالا به کسی که بهش اعتماد داری خبر بده، یا با اورژانس یا یک خط کمک بحران تماس بگیر. بگو چه خبر است."
                else "I'm here with you. If it gets heavier, reach someone you trust right now, or your local emergency number or a crisis line. Tell me what's going on."
            } else if (persianScript.containsMatchIn(lastUserText)) {
                "من اینجام، کنارت. داری به آسیب زدن به خودت فکر می‌کنی، یا الان حالت امن نیست؟ اگر این‌طور است، همین حالا به کسی که بهش اعتماد داری خبر بده، یا با اورژانس یا یک خط کمک بحران تماس بگیر. جایی نمی‌روم. بگو چه اتفاقی افتاده."
            } else {
                "I'm here with you. Are you thinking about hurting yourself, or are you not safe right now? If so, please reach someone you trust right now, or call your local emergency number or a crisis line. I'm not going anywhere. Tell me what's happening."
            }

        internal fun elideToolResults(messages: MutableList<LlmMessage>, maxChars: Int = MAX_TURN_CHARS) {
            fun total(): Int = messages.sumOf { (it.content?.length ?: 0) }
            if (total() <= maxChars) return
            for (i in messages.indices) {
                val message = messages[i]
                if (message.role == "tool" && (message.content?.length ?: 0) > 40) {
                    // A failed call stays failed, or she would read an elided error as a write that worked.
                    val ok = runCatching { org.json.JSONObject(message.content.orEmpty()).let { it.optBoolean("ok", !it.has("error")) } }.getOrDefault(true)
                    messages[i] = message.copy(content = """{"ok":$ok,"elided":true}""")
                }
                if (total() <= maxChars) return
            }
        }

        /** Sorts a failed model call by what the person can do about it. */
        internal fun failureOf(e: Throwable): TurnFailure {
            val status = (e as? LlmException)?.status
            return when {
                isOutOfCredit(e) -> TurnFailure.OutOfCredit
                status == 401 || status == 403 -> TurnFailure.BadKey
                status == 429 -> TurnFailure.Busy
                status != null && status >= 500 -> TurnFailure.ServerDown
                status != null -> TurnFailure.BadSettings
                // OkHttp throws IllegalArgumentException for a Base URL it can't parse.
                e is IllegalArgumentException -> TurnFailure.BadSettings
                e is LlmException -> if (e.message.orEmpty().contains("not configured")) TurnFailure.BadSettings else TurnFailure.Glitch
                e is IOException -> TurnFailure.Unreachable
                else -> TurnFailure.Glitch
            }
        }

        /** Credit keeps its varied lines; the rest say what happened and that nothing was lost. */
        internal fun failureNotice(e: Throwable, lastUserText: String): String {
            val failure = failureOf(e)
            return when {
                failure == TurnFailure.OutOfCredit -> creditNotice(lastUserText)
                persianScript.containsMatchIn(lastUserText) -> "${failure.persian} پیامت ذخیره شده."
                else -> "${failure.english} Your message is saved."
            }
        }

        internal fun forModel(payload: String): String =
            if (payload.length <= MAX_TOOL_PAYLOAD_CHARS) {
                payload
            } else {
                payload.take(MAX_TOOL_PAYLOAD_CHARS) + "\n…[truncated ${payload.length - MAX_TOOL_PAYLOAD_CHARS} chars]"
            }
    }
}
