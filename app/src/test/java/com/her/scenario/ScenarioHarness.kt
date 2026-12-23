package com.her.scenario

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.her.agent.prompt.ContextBuilder
import com.her.agent.runner.AgentOrchestrator
import com.her.agent.tools.ToolRegistry
import com.her.core.DeterministicIds
import com.her.core.FakeClock
import com.her.core.RelativeTimeParser
import com.her.data.calendar.CalendarDataSource
import com.her.data.calendar.FakeCalendarDataSource
import com.her.data.db.HerDatabase
import com.her.data.remote.FakeWebSearchClient
import com.her.data.remote.WebSearchClient
import com.her.data.repository.HerRepository
import com.her.data.retrieval.HybridRanker
import com.her.data.secure.AppSettingsStore
import com.her.data.secure.LlmSettings
import com.her.domain.AgentRunType
import com.her.domain.ChatMessage
import com.her.domain.MessageRole
import com.her.domain.MessageStatus
import com.her.domain.ToolResult
import com.her.focus.FocusAlarm
import com.her.focus.FocusSession
import com.her.focus.FocusTimer
import com.her.notify.NotificationPolicy
import com.her.notify.Notifier
import com.her.reminders.AlarmClockPort
import com.her.reminders.FakeAlarmClock
import com.her.reminders.FakeReminderAlarms
import com.her.reminders.ReminderAlarms
import com.her.reminders.ReminderDelivery
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class RecordedNotification(
    val text: String,
    val briefing: Boolean,
)

class RecordingToolRegistry(
    repo: HerRepository,
    ranker: HybridRanker,
    settings: AppSettingsStore,
    calendar: CalendarDataSource,
    webSearch: WebSearchClient,
    onUserMessage: suspend (String) -> Unit,
    reminderAlarms: ReminderAlarms,
    alarmClock: AlarmClockPort,
    focus: FocusTimer,
    contacts: com.her.data.contacts.ContactsSource = com.her.data.contacts.ContactsSource.NONE,
    sql: com.her.data.db.SqlBrowser? = null,
    composer: com.her.data.contacts.MessageComposer = com.her.data.contacts.MessageComposer.NONE,
    appGuide: () -> String = { "" },
) : ToolRegistry(repo, ranker, settings, calendar, webSearch, onUserMessage, reminderAlarms, alarmClock, focus, contacts, composer, sql, appGuide = appGuide) {
    private val recorded = mutableListOf<RecordedToolCall>()
    val calls: List<RecordedToolCall> get() = recorded.toList()

    fun clear() {
        recorded.clear()
    }

    override suspend fun execute(name: String, arguments: String): ToolResult {
        val result = super.execute(name, arguments)
        recorded += RecordedToolCall(name, arguments, result.ok, result.payloadJson)
        return result
    }
}

class RecordingNotifier(context: android.content.Context) : Notifier(context) {
    private val recorded = mutableListOf<RecordedNotification>()
    val notifications: List<RecordedNotification> get() = recorded.toList()

    override fun show(text: String, briefing: Boolean) {
        recorded += RecordedNotification(text, briefing)
    }

    override fun showReminder(id: String, text: String) {
        recorded += RecordedNotification(text, briefing = false)
    }

    override fun showAlarm(id: String, text: String) {
        recorded += RecordedNotification(text, briefing = false)
    }

    override fun showFocus(session: FocusSession, text: String?, alert: Boolean) {
        if (alert && text != null) recorded += RecordedNotification(text, briefing = false)
    }

    override fun clearFocus() = Unit
}

/** Focus phases change only when a scenario moves the clock and something calls the timer; nothing rings on its own. */
private object SilentFocusAlarm : FocusAlarm {
    override fun arm(at: Long) = Unit
    override fun cancel() = Unit
    override fun exactAllowed(): Boolean = true
}

data class HarnessOutcome(
    val toolCalls: List<RecordedToolCall>,
    val notifications: List<RecordedNotification>,
    val messages: List<ChatMessage>,
    val lastReply: String?,
    val systemBundle: String,
    val tableDump: String,
    val inputTokens: Long,
    val outputTokens: Long,
    val llmCalls: Int,
    val error: String?,
    val cachedInputTokens: Long = 0,
    val toolNames: Set<String> = emptySet(),
    val chatCalls: Int = 0,
    val chatMs: Long = 0,
)

class ScenarioHarness(
    private val spec: ScenarioSpec,
    private val llmSettings: LlmSettings,
    private val llm: ScenarioLlmClient,
    attempt: Int,
    startMillis: Long,
) {
    private val idPrefix = "${spec.id}:$startMillis"
    private val context = ApplicationProvider.getApplicationContext<Application>()
    val clock = FakeClock(startMillis)
    private val settings = AppSettingsStore(context, "her_scenario_${spec.id}_${attempt}_${System.nanoTime()}")
    private val db: HerDatabase = Room.inMemoryDatabaseBuilder(context, HerDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    val repo = HerRepository(db, settings, clock)
    val calendar = FakeCalendarDataSource(context)
    val webSearch = FakeWebSearchClient()
    private val ranker = HybridRanker(repo)
    val reminderAlarms = FakeReminderAlarms()
    val alarmClock = FakeAlarmClock()
    private val shared = mutableListOf<Map<String, Any?>>()
    private val composer = object : com.her.data.contacts.MessageComposer {
        override fun compose(phone: String, text: String): Result<Unit> { shared += mapOf("app" to "sms", "to" to phone, "text" to text); return Result.success(Unit) }
        override fun share(text: String, subject: String?): Result<Unit> { shared += mapOf("app" to "share sheet", "subject" to subject, "text" to text); return Result.success(Unit) }
        override fun dial(phone: String): Result<Unit> { shared += mapOf("app" to "dialer", "to" to phone); return Result.success(Unit) }
        override fun email(to: String, subject: String?, text: String): Result<Unit> { shared += mapOf("app" to "email", "to" to to, "subject" to subject, "text" to text); return Result.success(Unit) }
        override fun addContact(name: String, phone: String?, email: String?, company: String?, title: String?): Result<Unit> {
            shared += mapOf("app" to "new contact", "name" to name, "phone" to phone, "email" to email, "company" to company, "title" to title)
            return Result.success(Unit)
        }
    }
    private val notifier = RecordingNotifier(context)
    private val focus = FocusTimer(settings, repo, notifier, SilentFocusAlarm)
    private val tools = RecordingToolRegistry(repo, ranker, settings, calendar, webSearch, { text ->
        repo.saveMessage(repo.newChatMessage(MessageRole.ASSISTANT, text, MessageStatus.SENT, """{"proactive":true}"""))
    }, reminderAlarms, alarmClock, focus, { name -> spec.seed.contacts.filter { it.name.contains(name, ignoreCase = true) } }, com.her.data.db.SqlBrowser(db), composer,
        { com.her.agent.tools.appGuide(context, settings.read()) })
    private val reminders = ReminderDelivery(repo, notifier)
    private val contextBuilder = ContextBuilder(repo, ranker, settings, calendar)
    private val orchestrator = AgentOrchestrator(
        repo = repo,
        llm = llm,
        llmSettings = { llmSettings },
        settings = settings,
        contextBuilder = contextBuilder,
        tools = tools,
        notifier = notifier,
        policy = NotificationPolicy(settings),
        appraiser = com.her.feelings.FastAppraiser(repo, llm) { llmSettings },
        weekStart = { spec.settings.weeklyReviewDay },
    )

    suspend fun run(): HarnessOutcome = withContext(DeterministicIds(idPrefix)) {
        var lastReply: String? = null
        var error: String? = null
        try {
            seed()
            tools.clear()
            for ((turnIndex, turn) in spec.turns.withIndex()) {
                val result = when (turn) {
                    is ScenarioTurn.Check -> {
                        val messages = repo.recentMessages(200)
                        val snapshot = HarnessOutcome(tools.calls, notifier.notifications, messages,
                            Checks.lastAssistantReply(messages, lastReply), "", "", llm.inputTokens, llm.outputTokens, llm.calls, error)
                        val failures = Checks.evaluate(spec.copy(expect = turn.expect), repo, snapshot, extraTables()).filterNot { it.passed }
                        check(failures.isEmpty()) { "Checkpoint at turn ${turnIndex + 1} failed: " + failures.joinToString("; ") { "${it.name}: ${it.detail}" } }
                        null
                    }
                    is ScenarioTurn.User -> {
                        orchestrator.enqueueUserMessage(turn.text, turn.shared?.let { org.json.JSONObject().put("shared", it).toString() })
                        if (turn.queued) null else orchestrator.processOutbox()
                    }
                    // Gated like the scheduled workers, so a pass with nothing new skips the model as it would on the phone.
                    is ScenarioTurn.Run -> {
                        suspend fun runAutonomous() = when (turn.kind) {
                            AutonomousRun.HOURLY -> orchestrator.runHourly(gated = true)
                            AutonomousRun.NIGHTLY -> orchestrator.runNightly(gated = true)
                            AutonomousRun.BRIEFING -> orchestrator.runBriefing(gated = true)
                        }
                        val userText = turn.concurrentWithUser
                        if (userText == null) {
                            runAutonomous()
                        } else {
                            coroutineScope {
                                val background = async { runAutonomous() }
                                val chat = async {
                                    orchestrator.enqueueUserMessage(userText)
                                    orchestrator.processOutbox()
                                }
                                background.await()
                                chat.await()
                            }
                        }
                    }
                    // Moving the clock stands in for AlarmManager: anything due rings before the next turn.
                    is ScenarioTurn.Advance -> {
                        clock.advance(turn.millis)
                        reminders.fireDue()
                        null
                    }
                    is ScenarioTurn.At -> {
                        val target = RelativeTimeParser.parse(turn.phrase, repo.now())?.toInstant()?.toEpochMilli()
                            ?: error("Could not parse at '${turn.phrase}'")
                        if (target < clock.peek()) error("at '${turn.phrase}' is in the past; the harness clock only moves forward")
                        clock.set(target)
                        reminders.fireDue()
                        null
                    }
                }
                if (result?.failed == true) {
                    error = result.error ?: "turn failed"
                }
                lastReply = result?.assistantText?.takeIf { it.isNotBlank() } ?: lastReply
            }
        } catch (e: Exception) {
            error = e.message ?: e::class.java.simpleName
        }
        val messages = repo.recentMessages(200)
        val reply = Checks.lastAssistantReply(messages, lastReply)
        val bundle = runCatching { contextBuilder.build().systemBundle }.getOrDefault("")
        return@withContext HarnessOutcome(
            toolCalls = tools.calls,
            notifications = notifier.notifications,
            messages = messages,
            lastReply = reply,
            systemBundle = bundle,
            tableDump = Checks.dumpTables(repo, extraTables()),
            inputTokens = llm.inputTokens,
            outputTokens = llm.outputTokens,
            llmCalls = llm.calls,
            error = error,
            cachedInputTokens = llm.cachedInputTokens,
            chatCalls = llm.chatCalls,
            chatMs = llm.chatMs,
            toolNames = (tools.specsFor(AgentRunType.CHAT) + tools.specsFor(AgentRunType.NIGHTLY)).map { it.name }.toSet(),
        )
    }

    fun close() {
        db.close()
    }

    fun extraTables(): Map<String, List<Map<String, Any?>>> =
        mapOf(
            "system_calendar" to calendar.rows(),
            "alarms" to alarmClock.rows(),
            "shares" to shared.toList(),
        )

    private suspend fun seed() {
        settings.update { it.copy(initiativeEnabled = spec.settings.initiative) }
        spec.settings.chatToolCallLimit?.let { limit ->
            settings.update { it.copy(chatToolCallLimit = limit) }
        }
        val enableCalendar = spec.settings.calendarEnabled || spec.seed.systemCalendar.isNotEmpty()
        if (enableCalendar) {
            calendar.granted = true
            settings.update { it.copy(calendarEnabled = true) }
        }
        if (spec.seed.contacts.isNotEmpty()) settings.update { it.copy(contactsEnabled = true) }
        val enableSearch = spec.settings.webSearchEnabled || spec.seed.webSearch.isNotEmpty()
        if (enableSearch) {
            settings.update { it.copy(webSearchEnabled = true) }
        }
        webSearch.seed(
            spec.seed.webSearch.map { hit ->
                FakeWebSearchClient.Fixture(hit.queryContainsAny, hit.title, hit.snippets)
            },
        )
        if (spec.seed.profile.isNotEmpty()) {
            val current = repo.getProfile()
            val fields = spec.seed.profile
            repo.saveProfile(
                current.copy(
                    userName = fields["userName"] ?: current.userName,
                    assistantName = fields["assistantName"] ?: current.assistantName,
                    timezone = fields["timezone"] ?: current.timezone,
                    preferredLanguage = fields["preferredLanguage"] ?: current.preferredLanguage,
                    country = fields["country"] ?: current.country,
                    typicalWakeTime = fields["typicalWakeTime"] ?: current.typicalWakeTime,
                    typicalSleepTime = fields["typicalSleepTime"] ?: current.typicalSleepTime,
                    occupationOrStudyContext = fields["occupationOrStudyContext"] ?: current.occupationOrStudyContext,
                    updatedAt = clock.nowMillis(),
                    version = current.version + 1,
                ),
            )
        }
        spec.seed.chat.forEach { line ->
            val now = repo.now()
            val at = now.toLocalDate().minusDays(line.daysAgo).atTime(line.time).atZone(now.zone).toInstant().toEpochMilli()
            require(at < clock.peek()) { "seed chat line '${line.text.take(30)}' is not in the past" }
            val message = repo.newChatMessage(if (line.user) MessageRole.USER else MessageRole.ASSISTANT, line.text, MessageStatus.SENT,
                """{"proactive":true}""".takeIf { line.proactive })
            repo.saveMessage(message.copy(createdAt = at, updatedAt = at))
            line.reaction?.let { com.her.feelings.react(repo, settings, message.id, it) }
        }
        if (spec.seed.persona.isNotEmpty()) {
            repo.persona().forEach { row ->
                spec.seed.persona[row.trait]?.let { repo.savePersonaTrait(row.copy(value = it, seed = it)) }
            }
        }
        spec.seed.systemCalendar.forEach { event ->
            val start = parseSeedWhen(event.whenPhrase)
                ?: error("Could not parse system_calendar when '${event.whenPhrase}'")
            calendar.seed(event.title, start, start + 60 * 60 * 1000, event.notes)
        }
        val seedResults = mutableListOf<JSONObject>()
        spec.seed.tools.forEach { call ->
            val arguments = resolveSeedArguments(JSONObject(call.argumentsJson), seedResults)
            val result = tools.execute(call.name, arguments.toString())
            if (!result.ok && !JSONObject(result.payloadJson).optBoolean("ok", false)) {
                error("Seed tool ${call.name} failed: ${result.payloadJson}")
            }
            seedResults += JSONObject(result.payloadJson)
        }
    }

    private suspend fun parseSeedWhen(raw: String): Long? {
        raw.toLongOrNull()?.let { return it }
        return RelativeTimeParser.parse(raw, repo.now())?.toInstant()?.toEpochMilli()
    }
}

/** Exact, top-level references only; seed results never become model instructions. */
internal fun resolveSeedArguments(arguments: JSONObject, results: List<JSONObject>): JSONObject {
    val resolved = JSONObject(arguments.toString())
    val reference = Regex("""^\${'$'}seed\.(\d+)\.([A-Za-z][A-Za-z0-9_]*)$""")
    arguments.keys().forEach { key ->
        val value = arguments.opt(key) as? String ?: return@forEach
        val match = reference.matchEntire(value) ?: return@forEach
        val index = match.groupValues[1].toIntOrNull() ?: error("Invalid seed reference: $value")
        val result = results.getOrNull(index) ?: error("Seed reference must point to an earlier result: $value")
        val field = match.groupValues[2]
        check(result.has(field) && !result.isNull(field)) { "Missing seed result field: $value" }
        resolved.put(key, result.get(field))
    }
    return resolved
}
