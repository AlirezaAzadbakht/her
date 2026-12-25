package com.her.agent.tools

import com.her.reminders.rearmAll

import com.her.core.COMMON_DONE
import com.her.core.COMMON_DROPPED
import com.her.core.RelativeTimeParser
import com.her.core.ToolValidationException
import com.her.core.jsonObjectOf
import com.her.core.normalizeStatusKey
import com.her.data.calendar.CalendarDataSource
import com.her.data.calendar.SystemCalendar
import com.her.data.remote.WebSearchClient
import com.her.data.repository.HerRepository
import com.her.data.retrieval.MemoryRanker
import com.her.data.secure.AppSettingsStore
import com.her.domain.AgentRunType
import com.her.domain.CalendarSource
import com.her.domain.Commitment
import com.her.domain.CommitmentStatus
import com.her.domain.ConfirmationKind
import com.her.domain.GoalStatus
import com.her.domain.GroceryStatus
import com.her.domain.MessageRole
import com.her.domain.OpenLoopStatus
import com.her.domain.PendingConfirmation
import com.her.domain.ReminderStatus
import com.her.domain.TaskItem
import com.her.focus.FocusTimer
import com.her.reminders.AlarmClockPort
import com.her.reminders.ReminderAlarms
import com.her.reminders.syncDueReminders
import com.her.domain.TaskStatus
import com.her.domain.ToolResult
import com.her.domain.ToolSpec
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import org.json.JSONException
import org.json.JSONObject

fun interface ToolHandler {
    suspend fun invoke(args: JSONObject): JSONObject
}

open class ToolRegistry(
    internal val repo: HerRepository,
    internal val ranker: MemoryRanker,
    internal val settings: AppSettingsStore,
    internal val calendar: CalendarDataSource,
    internal val webSearch: WebSearchClient,
    internal val onUserMessage: suspend (String) -> Unit = {},
    internal val reminderAlarms: ReminderAlarms = ReminderAlarms.NONE,
    internal val alarmClock: AlarmClockPort = AlarmClockPort.UNAVAILABLE,
    internal val focus: FocusTimer? = null,
    internal val contacts: com.her.data.contacts.ContactsSource = com.her.data.contacts.ContactsSource.NONE,
    internal val composer: com.her.data.contacts.MessageComposer = com.her.data.contacts.MessageComposer.NONE,
    internal val sql: com.her.data.db.SqlBrowser? = null,
    internal val location: com.her.reminders.CurrentLocation = com.her.reminders.CurrentLocation.NONE,
    internal val weather: com.her.data.remote.WeatherClient = com.her.data.remote.WeatherClient(),
    internal val appGuide: () -> String = { "" },
) {
    private val handlers = linkedMapOf<String, Pair<ToolSpec, ToolHandler>>()
    internal val systemCalendar = SystemCalendar(repo, calendar, settings)
    /** Chat may use every tool; autonomous runs cannot wipe or rewrite identity. */
    var runType: AgentRunType = AgentRunType.CHAT
    /** When the running turn began; a list item ticked by hand after this is theirs, not hers to change. */
    var turnStartedAt: Long = Long.MAX_VALUE
    /** What a tool says in chat that belongs after her reply (a saved question); the orchestrator delivers it then. */
    val afterReply = mutableListOf<String>()
    /** The tool groups open in the running chat turn; the orchestrator sets it, and open_tools adds to it. */
    internal val openGroups = mutableSetOf<ToolGroup>()
    internal val groupOpenedAt = mutableMapOf<ToolGroup, Long>()

    internal fun nowMillis(): Long = repo.clock.nowMillis()

    init {
        registerAll()
    }

    /** Everything a chat message could use, whichever groups are open. */
    fun specs(): List<ToolSpec> = specsFor(AgentRunType.CHAT, ToolGroup.entries.toSet())

    fun specsFor(type: AgentRunType): List<ToolSpec> = specsFor(type, openGroups)

    internal fun specsFor(type: AgentRunType, open: Set<ToolGroup>): List<ToolSpec> {
        val all = handlers.values.map { it.first }
        val app = settings.read()
        val closed = ToolGroup.closedTools(open)
        val visible = (if (app.webSearchEnabled) all else all.filter { it.name !in WEB_TOOLS })
            .filter { app.contactsEnabled || it.name != CONTACTS_TOOL }
            .filter { app.weatherEnabled || it.name != WEATHER_TOOL }
            .filter { type == AgentRunType.NIGHTLY || it.name !in REFLECTION_ONLY_TOOLS }
            .filter { type in setOf(AgentRunType.HOURLY, AgentRunType.CATCH_UP) || it.name != START_CONVERSATION }
            .filter { it.name !in (if (type == AgentRunType.CHAT) closed else setOf(OPEN_TOOLS)) }
        return if (type == AgentRunType.CHAT) visible.map { if (it.name in QUIET_SAVES) it.withReply() else it } else visible.filter { it.name !in AUTONOMOUS_BLOCKED_TOOLS && it.name !in USER_RECORD_WRITES }
    }

    open suspend fun execute(name: String, arguments: String): ToolResult {
        if (runType != AgentRunType.CHAT && (name in AUTONOMOUS_BLOCKED_TOOLS || name in USER_RECORD_WRITES)) {
            return ToolResult(name, false, jsonObjectOf("ok" to false, "error" to "Not available during autonomous runs").toString())
        }
        val spec = handlers[name] ?: return ToolResult(name, false, jsonObjectOf("error" to "Unknown tool: $name").toString())
        val args = try {
            if (arguments.isBlank()) JSONObject() else JSONObject(arguments)
        } catch (e: JSONException) {
            val error = "Arguments were not a valid JSON object (${e.message}). Resend the call with a JSON object."
            return ToolResult(name, false, jsonObjectOf("ok" to false, "error" to error).toString())
        }
        return try {
            resolveSourceMessage(args)
            validateRequired(spec.first, args)
            validateTypes(spec.first, args)
            if (name in companionToolNames || name in wonderingToolNames || name in understandingToolNames || name in supportToolNames || name in emotionalToolNames) validateCompanionSchema(spec.first, args)
            if (name in emotionalToolNames) {
                args.keys().forEach { key ->
                    val v = args.get(key)
                    if (v is String && v.length > 800) throw ToolValidationException("Field too long: $key")
                    if (key in setOf("confidence", "intensity", "contribution", "expectedness", "uncertainty") && (v !is Number || v.toDouble() !in 0.0..1.0)) throw ToolValidationException("$key must be between 0 and 1")
                    if (key == "goalProgress" && (v !is Number || v.toDouble() !in -1.0..1.0)) throw ToolValidationException("goalProgress must be between -1 and 1")
                    if (key in setOf("offset", "expectedVersion") && (v !is Number || v.toDouble() != v.toLong().toDouble())) throw ToolValidationException("$key must be an integer")
                }
            }
            val payload = spec.second.invoke(args)
            if (name in setOf("set_reminder", "save_work_session")) {
                try { captureEmotionalWork(name, payload) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { repo.logActivity("emotion", "Could not capture work evidence", null) }
            }
            if (name == "update_user_profile") reminderAlarms.rearmAll(repo)
            if (name in DUE_DATE_WRITES) reminderAlarms.syncDueReminders(repo)
            repo.logActivity("tool", name, if (name == SHARED_ACTIVITY || name in companionToolNames || name in wonderingToolNames || name in understandingToolNames || name in supportToolNames || name in emotionalToolNames) null else payload.toString().take(2000))
            ToolResult(name, payload.optBoolean("ok", true), payload.toString())
        } catch (e: ToolValidationException) {
            ToolResult(name, false, jsonObjectOf("ok" to false, "error" to e.message).toString())
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            ToolResult(name, false, jsonObjectOf("ok" to false, "error" to (e.message ?: "tool failed")).toString())
        }
    }

    internal fun register(name: String, description: String, schema: String, handler: ToolHandler) {
        handlers[name] = ToolSpec(name, description, schema) to handler
    }

    /**
     * The context shows ids only for their latest messages, so the model often writes "latest" or "current" instead.
     * Only their own messages are evidence. In chat a made-up id means the newest message this turn is answering (not
     * one typed while it runs); in a background run there is none, so the claim is dropped.
     */
    private suspend fun resolveSourceMessage(args: JSONObject) {
        val id = args.optString("sourceMessageId").takeIf { it.isNotBlank() } ?: return
        if (repo.getMessage(id)?.role == com.her.domain.MessageRole.USER) return
        val latest = if (runType == AgentRunType.CHAT) {
            repo.recentMessages(30).lastOrNull { it.role == com.her.domain.MessageRole.USER && it.createdAt <= turnStartedAt }?.id
        } else null
        if (latest != null) args.put("sourceMessageId", latest) else args.remove("sourceMessageId")
    }

    private fun validateRequired(spec: ToolSpec, args: JSONObject) {
        val required = JSONObject(spec.parametersJson).optJSONArray("required") ?: return
        for (i in 0 until required.length()) {
            val key = required.getString(i)
            if (!args.has(key) || args.isNull(key) || args.optString(key).isBlank() && args.opt(key) is String) {
                throw ToolValidationException("Missing required field: $key")
            }
        }
    }

    private fun validateTypes(spec: ToolSpec, args: JSONObject) {
        val properties = JSONObject(spec.parametersJson).optJSONObject("properties") ?: return
        args.keys().forEach { key ->
            // A field the tool doesn't have was silently dropped while the call still said ok.
            val field = properties.optJSONObject(key)
                ?: throw ToolValidationException("Unknown field: $key. ${spec.name} takes: ${properties.keys().asSequence().joinToString()}")
            if (args.isNull(key)) return@forEach
            val value = args.get(key)
            val valid = when (field.optString("type")) {
                "string" -> value is String
                "boolean" -> value is Boolean
                "number" -> value is Number && value.toDouble().isFinite()
                "array" -> value is org.json.JSONArray && (0 until value.length()).all { value.get(it) is String }
                else -> true
            }
            if (!valid) throw ToolValidationException("Invalid type for $key")
            if (!enumAllowed(field, value)) throw ToolValidationException("Invalid value for $key")
        }
    }

    private fun enumAllowed(field: JSONObject, value: Any): Boolean {
        val values = field.optJSONArray("enum") ?: return true
        val text = value.toString()
        if ((0 until values.length()).any { values.get(it).toString() == text }) return true
        val mapped = COMMON_DONE[normalizeStatusKey(text)]
            ?: COMMON_DROPPED[normalizeStatusKey(text)]
            ?: normalizeStatusKey(text)
        return (0 until values.length()).any { values.get(it).toString() == mapped }
    }

    /**
     * A confirmId is only valid after a later user message. Same-turn retries from the model
     * cannot consume the token they just created.
     */
    internal suspend fun consumeConfirmation(confirmId: String, kind: ConfirmationKind): PendingConfirmation {
        val pending = repo.getConfirmation(confirmId)?.takeIf { it.kind == kind }
            ?: throw ToolValidationException("Confirmation not found")
        val lastUser = repo.recentMessages(48).lastOrNull { it.role == MessageRole.USER }
            ?: throw ToolValidationException("Wait for them to confirm before using this confirmId")
        if (pending.createdAt >= lastUser.createdAt) {
            throw ToolValidationException("Wait for them to confirm before using this confirmId")
        }
        repo.deleteConfirmation(confirmId)
        return pending
    }

    private fun validateCompanionSchema(spec: ToolSpec, args: JSONObject) {
        val properties = JSONObject(spec.parametersJson).getJSONObject("properties")
        args.keys().forEach { key ->
            val field = properties.optJSONObject(key) ?: throw ToolValidationException("Unknown field: $key")
            if (!args.isNull(key)) {
                val value = args.get(key)
                val valid = when (field.getString("type")) {
                    "string" -> value is String
                    "boolean" -> value is Boolean
                    "number" -> value is Number && value.toDouble().isFinite() && (spec.name in emotionalToolNames || value.toDouble() == value.toLong().toDouble())
                    "array" -> value is org.json.JSONArray && (0 until value.length()).all { value.get(it) is String }
                    else -> false
                }
                if (!valid) throw ToolValidationException("Invalid type for $key")
                field.optJSONArray("enum")?.let { values ->
                    if ((0 until values.length()).none { values.get(it) == value }) throw ToolValidationException("Invalid value for $key")
                }
            }
        }
    }

    private fun registerAll() {
        registerMemoryTools()
        registerEntityTools()
        registerAgentTools()
        registerCalendarTools()
        registerMessagingTools()
        registerReminderTools()
        registerLearningTools()
        registerCompanionTools()
        registerUnderstandingTools()
        registerWonderingTools()
        registerSupportTools()
        registerEmotionalTools()
        registerFocusTools()
        registerMoneyTools()
        registerMoneyExtras()
        registerContactTools()
        registerGameTools()
        registerSharedActivity()
        registerEnergyTools()
        registerHealthTools()
        registerAppGuideTools()
        registerToolGroups()
    }

    /** Reverses a record created during a turn, for the undo on a write receipt. False when there is nothing to undo. */
    suspend fun undo(entityType: String, id: String): Boolean {
        val now = nowMillis()
        when (entityType) {
            "companion_records" -> {
                repo.getCompanionRecord(id)?.takeIf { it.deletedAt == null } ?: return false
                repo.forgetCompanion(id)
            }
            "long_term_memories" -> {
                repo.getLong(id)?.takeIf { it.deletedAt == null } ?: return false
                repo.deleteLong(id)
            }
            "short_term_memories" -> {
                repo.getShort(id)?.takeIf { it.deletedAt == null } ?: return false
                repo.deleteShort(id)
            }
            "tasks" -> {
                val item = repo.getTask(id)?.takeIf { it.deletedAt == null } ?: return false
                repo.saveTask(item.copy(status = TaskStatus.DROPPED, deletedAt = now, updatedAt = now, version = item.version + 1))
            }
            "commitments" -> {
                val item = repo.getCommitment(id)?.takeIf { it.deletedAt == null } ?: return false
                repo.saveCommitment(item.copy(status = CommitmentStatus.DROPPED, deletedAt = now, updatedAt = now, version = item.version + 1))
            }
            "groceries" -> {
                val item = repo.getGrocery(id)?.takeIf { it.deletedAt == null } ?: return false
                repo.saveGrocery(item.copy(status = GroceryStatus.DROPPED, deletedAt = now, updatedAt = now, version = item.version + 1))
            }
            "goals" -> {
                val item = repo.getGoal(id)?.takeIf { it.deletedAt == null } ?: return false
                repo.saveGoal(item.copy(status = GoalStatus.DROPPED, deletedAt = now, updatedAt = now, version = item.version + 1))
            }
            "open_loops" -> {
                val item = repo.getOpenLoop(id)?.takeIf { it.deletedAt == null } ?: return false
                repo.saveOpenLoop(item.copy(status = OpenLoopStatus.DROPPED, deletedAt = now, updatedAt = now, version = item.version + 1))
            }
            "routines" -> {
                val item = repo.getRoutine(id)?.takeIf { it.deletedAt == null } ?: return false
                repo.saveRoutine(item.copy(deletedAt = now, updatedAt = now, version = item.version + 1))
            }
            "important_dates" -> {
                val item = repo.getImportantDate(id)?.takeIf { it.deletedAt == null } ?: return false
                repo.saveImportantDate(item.copy(deletedAt = now, updatedAt = now, version = item.version + 1))
            }
            "recurring_responsibilities" -> {
                val item = repo.getResponsibility(id)?.takeIf { it.deletedAt == null } ?: return false
                repo.saveResponsibility(item.copy(deletedAt = now, updatedAt = now, version = item.version + 1))
            }
            "calendar_events" -> {
                val event = repo.getCalendarEvent(id)?.takeIf { it.deletedAt == null } ?: return false
                if (event.source == CalendarSource.SYSTEM) systemCalendar.delete(event)
                repo.deleteCalendarEvent(id)
            }
            "expenses" -> {
                val item = repo.getExpense(id)?.takeIf { it.deletedAt == null } ?: return false
                repo.saveExpense(item.copy(deletedAt = now, updatedAt = now, version = item.version + 1))
            }
            "reminders" -> {
                val item = repo.getReminder(id)?.takeIf { it.deletedAt == null } ?: return false
                repo.saveReminder(item.copy(status = ReminderStatus.CANCELLED, deletedAt = now, updatedAt = now, version = item.version + 1))
                reminderAlarms.disarm(id)
            }
            else -> return false
        }
        repo.logActivity("undo", "$entityType $id")
        return true
    }

    /**
     * Puts back what one reply changed on a named list. An item changed since (a tap, a later reply) keeps
     * its newer state. True when every item came back.
     */
    suspend fun undoList(undoJson: String?): Boolean {
        val entries = runCatching { org.json.JSONArray(undoJson) }.getOrNull() ?: return false
        val now = nowMillis()
        val restored = repo.learningTransaction {
            (entries.length() - 1 downTo 0).map { entries.getJSONObject(it) }.count { entry ->
                val item = repo.getGrocery(entry.getString("id"))
                if (item == null || item.version != entry.getLong("versionAfter")) return@count false
                val before = entry.optJSONObject("before")
                repo.saveGrocery(
                    if (before == null) {
                        item.copy(status = GroceryStatus.DROPPED, deletedAt = now, updatedAt = now, version = item.version + 1)
                    } else {
                        val status = GroceryStatus.valueOf(before.getString("status"))
                        item.copy(
                            name = before.getString("name"),
                            status = status,
                            // Taking back her tick takes back the buy it counted.
                            recurrenceScore = if (item.status == GroceryStatus.PURCHASED && status != GroceryStatus.PURCHASED) (item.recurrenceScore - 1).coerceAtLeast(0.0) else item.recurrenceScore,
                            notes = if (before.has("notes")) before.getString("notes") else null,
                            quantity = if (before.has("quantity")) before.getString("quantity") else null,
                            list = before.getString("list"),
                            dueAt = if (before.has("dueAt")) before.getLong("dueAt") else null,
                            deletedAt = if (before.has("deletedAt")) before.getLong("deletedAt") else null,
                            updatedAt = now,
                            version = item.version + 1,
                        )
                    },
                )
                true
            }
        }
        reminderAlarms.syncDueReminders(repo)
        repo.logActivity("undo", "lists: $restored of ${entries.length()}")
        return restored == entries.length()
    }

    internal suspend fun nowZoned(): ZonedDateTime {
        val profile = repo.getProfile()
        val zone = runCatching { ZoneId.of(profile.timezone ?: ZoneId.systemDefault().id) }.getOrDefault(ZoneId.systemDefault())
        return Instant.ofEpochMilli(nowMillis()).atZone(zone)
    }

    /** Null only when no time was sent. One that was sent must parse: dropping it would report success for a date never saved. */
    internal suspend fun parseWhen(raw: String?, parser: (String, ZonedDateTime) -> ZonedDateTime? = RelativeTimeParser::parse): Long? {
        if (raw.isNullOrBlank()) return null
        raw.toLongOrNull()?.let { return it }
        return parser(raw, nowZoned())?.toInstant()?.toEpochMilli()
            ?: throw ToolValidationException("Could not understand the time '$raw', so nothing was saved. Use $WHEN_HINT.")
    }

    /** A due date or target, where a whole month ("March 2027") is enough. */
    internal suspend fun parseDeadline(raw: String?): Long? = parseWhen(raw, RelativeTimeParser::parseDeadline)

    internal suspend fun requireTask(idOrTitle: String): TaskItem {
        repo.getTask(idOrTitle)?.let { return it }
        val all = repo.tasks()
        all.firstOrNull { it.id.equals(idOrTitle, ignoreCase = true) }?.let { return it }
        val exact = all.filter { it.title.equals(idOrTitle, ignoreCase = true) }
        if (exact.size == 1) return exact.first()
        val loose = all.filter { it.title.contains(idOrTitle, ignoreCase = true) }
        return loose.singleOrNull()
            ?: throw ToolValidationException(
                if (exact.isEmpty() && loose.isEmpty()) "Task not found: $idOrTitle"
                else "Multiple tasks match '$idOrTitle'; pass the id from context",
            )
    }

    /** A project by id or name; a task under a project that isn't there would be lost from it. */
    internal suspend fun findProject(ref: String): String =
        (repo.getProject(ref) ?: repo.projects().firstOrNull { it.name.equals(ref.trim(), true) })?.id ?: throw ToolValidationException("Project not found: $ref")

    internal suspend fun requireCommitment(idOrTitle: String): Commitment {
        repo.getCommitment(idOrTitle)?.let { return it }
        val all = repo.commitments()
        val exact = all.filter { it.title.equals(idOrTitle, ignoreCase = true) }
        if (exact.size == 1) return exact.first()
        val loose = all.filter { it.title.contains(idOrTitle, ignoreCase = true) }
        return loose.singleOrNull()
            ?: throw ToolValidationException(
                if (exact.isEmpty() && loose.isEmpty()) "Commitment not found: $idOrTitle"
                else "Multiple commitments match '$idOrTitle'; pass the id from context",
            )
    }
}

/** Saves about them that her answer never depends on, so in chat the answer may come in the same call, as [REPLY_FIELD]. */
internal val QUIET_SAVES = setOf("remember", "update_user_understanding", "update_user_profile")

/** Read and taken off by the orchestrator; the tool itself never sees it. */
internal const val REPLY_FIELD = "reply"

private fun ToolSpec.withReply(): ToolSpec {
    val schema = JSONObject(parametersJson)
    schema.getJSONObject("properties").put(REPLY_FIELD, JSONObject().put("type", "string")
        .put("description", "Your finished reply to them, when quiet saves are all this round needs"))
    return copy(parametersJson = schema.toString())
}

/** Offered only when Settings → Web search is on. */
internal val WEB_TOOLS = setOf("web_search", "fetch_url")

/** Offered only when Settings → Weather is on; the context says so when it is off. */
internal const val WEATHER_TOOL = "get_weather"

internal val AUTONOMOUS_BLOCKED_TOOLS = setOf("forget_memory", "delete_calendar_event", "update_user_profile", "ask_wondering", COMPOSE_TOOL, SHARE_TOOL, CALL_TOOL, EMAIL_TOOL, SAVE_CONTACT_TOOL, "save_place", "hangman", APP_GUIDE_TOOL)

/**
 * The person's own records. Only they change these, in chat: a background run that "tidies" a task or a
 * reminder ends up completing, moving or rewriting something nobody asked it to touch.
 */
internal val USER_RECORD_WRITES = setOf(
    SHARED_ACTIVITY, "log_energy", "set_low_demand", "log_medication",
    "update_person", "update_project", "create_goal", "update_goal",
    "create_task", "update_task", "create_commitment", "update_commitment",
    "create_routine", "update_routine", "create_important_date", "update_important_date",
    "create_recurring_responsibility", "update_recurring_responsibility",
    "add_grocery", "update_grocery", "remove_grocery", "tick_all", "add_list_items", "remove_list", "clear_done", "rename_list", "show_list",
    "set_reminder", "update_reminder", "cancel_reminder", "complete_reminder", "set_alarm",
    "create_calendar_event", "update_calendar_event", "log_expense", "update_expense", "set_spending_limit", "log_debt", "settle_debt", "split_bill", "start_focus", "stop_focus",
    "accept_daily_plan", "manage_occurrence",
)

/** Tools that can add, move or end a due date, after which the alarms for due times are brought in line. */
internal val DUE_DATE_WRITES = setOf(
    "create_task", "update_task", "add_grocery", "update_grocery", "remove_grocery", "tick_all", "add_list_items", "remove_list", "clear_done", "rename_list",
)

/** Filing feelings and writing episodes is the nightly review's work; chat and the other passes only feel (after the reply) and recall. */
internal val REFLECTION_ONLY_TOOLS = emotionalToolNames - "get_emotional_state" + "set_feeling" + "save_episode"
