package com.her.agent.tools

import com.her.core.jsonObjectOf
import com.her.core.newId
import com.her.core.optStringOrNull
import com.her.core.requiredString
import com.her.data.db.CompanionRecord
import org.json.JSONArray
import org.json.JSONObject

internal const val MEDICATION_KIND = "MEDICATION"
private const val WEEK_MS = 7 * 24 * HOUR_MS

/** Their own words about medicines and how their weeks went, gathered for them to take to a doctor. Never advice. */
internal fun ToolRegistry.registerHealthTools() {
    register(
        "log_medication",
        "A medicine they say they took or missed, or a side effect they mention. Their words; never advise.",
        objSchema(
            "name" to str(),
            "status" to oneOf("", "TAKEN", "MISSED", "SIDE_EFFECT"),
            "note" to str("Side effect, their words"),
            required = listOf("name", "status"),
        ),
    ) { a ->
        val status = a.requiredString("status")
        if (status !in setOf("TAKEN", "MISSED", "SIDE_EFFECT")) throw com.her.core.ToolValidationException("status must be TAKEN, MISSED or SIDE_EFFECT")
        val data = JSONObject().put("name", a.requiredString("name").trim().take(60)).put("status", status)
        a.optStringOrNull("note")?.let { data.put("note", it.trim().take(200)) }
        val now = nowMillis()
        val id = "$MEDICATION_KIND:${newId()}"
        repo.saveCompanionRecord(CompanionRecord(id, id, MEDICATION_KIND, data.toString(), now, now, repo.deviceId, 1))
        jsonObjectOf("ok" to true, "id" to id)
    }
    register(
        "get_visit_summary",
        "For \"summarize for my doctor\": energy by week, medicines, open worries, events. Write a short plain note of what they told you, no diagnosis or advice; then offer $SHARE_TOOL.",
        objSchema("days" to num("1..180, default 30")),
    ) { a ->
        val days = a.whole("days", 30, 1..180)
        val now = nowMillis()
        visitSummary(repo, now, now - days * 24 * HOUR_MS, nowZoned().zone).put("days", days)
    }
}

/** What [get_visit_summary] returns; split out so it can be tested without a model. */
internal suspend fun visitSummary(repo: com.her.data.repository.HerRepository, now: Long, since: Long, zone: java.time.ZoneId): JSONObject {
    val rows = repo.companionRecords().filter { it.deletedAt == null }
    val energy = repo.energyEntries(since)
    fun avg(list: List<CompanionRecord>, key: String) =
        list.filter { it.data().has(key) }.map { it.data().optInt(key) }.takeIf { it.isNotEmpty() }?.average()?.let { Math.round(it * 10) / 10.0 }
    // Whole weeks counted back from now, oldest first, so a trend reads left to right.
    val weeks = mutableListOf<JSONObject>()
    var end = now + 1
    while (end > since) {
        val start = maxOf(since, end - WEEK_MS)
        val week = energy.filter { it.createdAt in start until end }
        if (week.isNotEmpty()) weeks.add(0, jsonObjectOf(
            "weekStarting" to java.time.Instant.ofEpochMilli(start).atZone(zone).toLocalDate().toString(), "entries" to week.size,
            "level" to (avg(week, "level") ?: JSONObject.NULL), "social" to (avg(week, "social") ?: JSONObject.NULL), "sensory" to (avg(week, "sensory") ?: JSONObject.NULL),
        ))
        end = start
    }
    fun words(key: String) = JSONArray(energy.mapNotNull { it.data().optStringOrNull(key) }.distinct().take(8))
    val medicines = JSONArray()
    rows.filter { it.kind == MEDICATION_KIND && it.createdAt >= since }.groupBy { it.data().optString("name").lowercase() }.values.forEach { logs ->
        fun count(status: String) = logs.count { it.data().optString("status") == status }
        medicines.put(jsonObjectOf(
            "name" to logs.first().data().optString("name"), "taken" to count("TAKEN"), "missed" to count("MISSED"),
            "sideEffects" to JSONArray(logs.filter { it.data().optString("status") == "SIDE_EFFECT" }.mapNotNull { it.data().optStringOrNull("note") }.distinct()),
        ))
    }
    val emotional = rows.filter { it.kind in com.her.feelings.emotionalKinds && !it.data().optBoolean("stale") }
    val worries = com.her.feelings.heldConcerns(emotional, now).sortedByDescending { it.second }.take(4)
        .map { (row, _) -> listOf(row.data().optString("intention"), row.data().optString("unresolved")).filter { it.isNotBlank() }.joinToString("; open question: ") }
    // Sensitive situations stay out, as in the briefings; they can tell the doctor those themselves.
    val events = rows.filter { it.kind == "THREAD" && it.updatedAt >= since && !it.data().optBoolean("sensitive") }
        .sortedByDescending { it.updatedAt }.take(6).map { it.data().optString("summary", it.data().optString("title")) }.filter { it.isNotBlank() }
    return jsonObjectOf(
        "ok" to true,
        "energyByWeek" to JSONArray(weeks), "feelings" to words("feeling"), "drainedBy" to words("drained"),
        "medicines" to medicines, "worriesStillOpen" to JSONArray(worries), "goingOn" to JSONArray(events),
        "coverage" to "Only what they told Her, not a medical record. Energy is 1 (empty) to 5 (full); sensory 5 is overloaded.",
    )
}
