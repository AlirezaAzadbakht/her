package com.her.agent.tools

import com.her.agent.prompt.Identity
import com.her.companion.CompanionInstructions
import com.her.companion.sharedActivities
import com.her.core.ToolValidationException
import com.her.core.requiredString
import com.her.data.repository.HerRepository
import com.her.data.secure.AppSettingsStore
import com.her.learning.LearningInstructions
import org.json.JSONObject

/** Opens a [ToolGroup] for the turn; the orchestrator adds its tools and rules to the next call. Chat only. */
internal const val OPEN_TOOLS = "open_tools"

/**
 * Tools and rules most messages never need. A chat turn starts without them, which keeps every message about a third
 * lighter; she opens a group when a message calls for it, and one already in use is open from the start.
 */
internal enum class ToolGroup(val covers: String, val tools: Set<String>) {
    MONEY(
        "logging what they spent, limits, money lent or owed, splitting a bill, a repeating bill, saving up, should I buy this",
        setOf("log_expense", "get_expenses", "update_expense", "set_spending_limit", "log_debt", "settle_debt", "get_debts", "split_bill", "save_decision"),
    ),
    SUPPORT(
        "an ongoing situation to follow; what someone owes them or work given to someone; meeting notes or preparation; what needs them today, a catch-up or a daily plan; " +
            "saving a decision; a working session or draft to come back to; skipping, pausing or moving one time of a routine; check-in settings, or no more nudges about something",
        companionToolNames + supportToolNames,
    ),
    LEARNING(
        "teaching a subject over time, not a quick question: roadmap, lessons, exercises, reviews",
        setOf("get_learning", "save_learning_path", "save_learning_lesson", "set_learning_exercise", "record_learning_answer", "send_learning_reminder"),
    ),
    TOGETHER("shared activities: reading a book, watching a film, walking by text, late-night talks, co-writing a story, quiet company, pausing or resuming a bookmark", setOf(SHARED_ACTIVITY)),
    GAMES("20 Questions, hangman, riddles, word chain, Esm-Famil, two truths and a lie, trivia. In an easy chat you may offer one, at most once a day, not soon after a no", setOf("hangman")),
    FOCUS("a pomodoro or timed focus session", setOf("start_focus", "stop_focus"));

    val rules: String
        get() = when (this) {
            MONEY -> Identity.MONEY_RULES
            SUPPORT -> Identity.DELEGATION_RULES + "\n\n" + CompanionInstructions.GROUP
            LEARNING -> LearningInstructions.SYSTEM.trim()
            TOGETHER -> Identity.TOGETHER_RULES
            GAMES -> Identity.GAME_RULES
            FOCUS -> Identity.FOCUS_RULES
        }

    companion object {
        private const val STAY_OPEN_MS = 30 * 60 * 1000L

        fun of(name: String) = entries.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }

        /**
         * What a chat turn starts with: groups with something going on (a course under way, a game being played, a timer
         * running), those she opened within the last half hour, and, on a retry, those this message had already opened.
         */
        suspend fun atStart(repo: HerRepository, settings: AppSettingsStore, openedAt: Map<ToolGroup, Long>, retried: List<String>): Set<ToolGroup> = buildSet {
            openedAt.forEach { (group, at) -> if (repo.clock.nowMillis() - at in 0..STAY_OPEN_MS) add(group) }
            retried.forEach { args -> runCatching { JSONObject(args).optString("group") }.getOrNull()?.let(::of)?.let { add(it) } }
            if (repo.learningRecords().any { it.kind == "PATH" && it.data().optString("status") == "ACTIVE" }) add(LEARNING)
            if (repo.agentState().any { it.kind == Identity.GAME_KIND && !it.content.startsWith("No game") }) add(GAMES)
            if (settings.read().quietCompanyUntil > repo.clock.nowMillis() ||
                repo.sharedActivities().any { it.data().optString("status") == "ACTIVE" }) add(TOGETHER)
            if (settings.read().focus != null) add(FOCUS)
        }

        /** Tools no open group brings. One that is in two groups comes with either. */
        fun closedTools(open: Set<ToolGroup>): Set<String> = entries.flatMap { it.tools }.toSet() - open.flatMap { it.tools }.toSet()

        /** What the prompt says about the groups that are still closed; nothing when they all are open. */
        fun index(open: Set<ToolGroup>): String = if (open.containsAll(entries)) "" else (entries - open).joinToString("\n", prefix = """
Tools in groups:
- These jobs have their own tools and rules, closed until you need them. When a message calls for one, call open_tools with its group first; the tools and how to use them are there on your next call. Never answer that you can't, or save it as a plain memory or task instead.
""".trimStart()) { "- ${it.name.lowercase()}: ${it.covers}." }
    }
}

internal fun ToolRegistry.registerToolGroups() {
    register(
        OPEN_TOOLS,
        "Open a group of tools this message needs. They can be called from your next round.",
        objSchema("group" to oneOf("The group, as listed under Tools in groups", *ToolGroup.entries.map { it.name.lowercase() }.toTypedArray()), required = listOf("group")),
    ) { args ->
        val group = ToolGroup.of(args.requiredString("group")) ?: throw ToolValidationException("No such group; groups: ${ToolGroup.entries.joinToString { it.name.lowercase() }}")
        openGroups += group
        groupOpenedAt[group] = nowMillis()
        JSONObject().put("ok", true).put("tools", group.tools.joinToString())
    }
}
