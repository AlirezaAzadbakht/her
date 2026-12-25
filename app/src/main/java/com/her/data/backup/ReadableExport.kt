package com.her.data.backup

import com.her.agent.tools.LIMIT_KIND
import com.her.agent.tools.openDebts
import com.her.companion.sharedActivities
import com.her.data.repository.HerRepository
import com.her.domain.ReminderStatus
import java.time.Instant
import java.time.format.DateTimeFormatter

/** Everything she keeps about them as one Markdown file a person can read, unlike the backup zip. */
object ReadableExport {
    private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    suspend fun markdown(repo: HerRepository): String {
        val zone = repo.profileZone()
        fun at(millis: Long?): String = millis?.let { " (${Instant.ofEpochMilli(it).atZone(zone).format(stamp)})" }.orEmpty()
        fun words(vararg parts: String?): String = parts.filterNot { it.isNullOrBlank() }.joinToString(" — ")
        val out = StringBuilder("# What Her knows\n\nExported ${repo.now().format(stamp)}\n")
        fun section(title: String, lines: List<String>) {
            if (lines.isEmpty()) return
            out.append("\n## ").append(title).append("\n\n")
            lines.forEach { out.append("- ").append(it.replace("\n", " ")).append('\n') }
        }
        section("About you", repo.activeUserUnderstandings().map { "${it.facet}: ${it.content}" })
        section("Memories", repo.activeLong().map { it.content })
        section("People", repo.people().map { words(it.name, it.relationship, it.birthday?.let { b -> "birthday $b" }, it.importantNotes, it.preferences) })
        section("Projects", repo.projects().map { words(it.name, it.summary ?: it.description) })
        section("Goals", repo.goals().map { "[${it.status}] " + words(it.title, it.progressSummary) + at(it.targetDate) })
        section("Tasks", repo.tasks().map { "[${it.status}] " + words(it.title, it.description) + at(it.dueAt) })
        section("Commitments", repo.commitments().map { "[${it.status}] " + words(it.title, it.promisedTo?.let { p -> "to $p" }) + at(it.dueAt) })
        section("Waiting on", repo.openLoops().map { "[${it.status}] ${it.description}" })
        section("Routines", repo.routines().map { words(it.title, it.schedule) })
        section("Important dates", repo.importantDates().map { words(it.dateIso, it.title, it.recurrence) })
        section("Time together", repo.sharedActivities().map { it.data() }.map { d ->
            "[${d.optString("status")}] " + words(d.optString("title"), d.optString("bookmark"), d.optString("pin").ifBlank { null }?.let { "your note: $it" })
        })
        section(
            "Reminders",
            repo.reminders().filter { it.status == ReminderStatus.SCHEDULED }.map { it.message + at(it.fireAt) },
        )
        section(
            "Spending",
            repo.expensesBetween(0, Long.MAX_VALUE).map { words("${it.amount} ${it.currency.orEmpty()}".trim(), it.what, it.category) + at(it.spentAt) },
        )
        section("Money owed", repo.openDebts().map { it.data() }.map { d ->
            val amount = "${d.optDouble("amount")} ${d.optString("currency")}".trim()
            val who = d.optString("person")
            words(if (d.optString("direction") == "I_OWE") "You owe $who $amount" else "$who owes you $amount", d.optString("what").ifBlank { null })
        })
        section("Spending limits", repo.companionRecords().filter { it.kind == LIMIT_KIND && it.deletedAt == null }.map { it.data() }.map { d ->
            "${d.optString("category").ifBlank { "all" }}: ${d.optDouble("limit")} ${d.optString("currency")}".trim() + " a ${d.optString("period")}"
        })
        repo.groceries().groupBy { it.list }.forEach { (list, items) ->
            section("List: $list", items.map { "[${it.status}] " + words(it.name, it.quantity, it.notes) + at(it.dueAt) })
        }
        return out.toString()
    }
}
