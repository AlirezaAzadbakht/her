package com.her.agent.tools

import com.her.core.ToolValidationException
import com.her.core.jsonObjectOf
import com.her.core.newId
import com.her.core.optStringOrNull
import com.her.data.db.CompanionRecord
import org.json.JSONArray
import org.json.JSONObject

internal const val ENERGY_KIND = "ENERGY"
private const val DAY_MS = 24 * HOUR_MS

/** The newest energy entries first, for context and trends. */
internal suspend fun com.her.data.repository.HerRepository.energyEntries(since: Long): List<CompanionRecord> =
    companionRecords().filter { it.kind == ENERGY_KIND && it.deletedAt == null && it.createdAt >= since }.sortedByDescending { it.createdAt }

/** Average energy over the last 7 days and over the 21 days before, each null with fewer than [minEntries]. */
internal suspend fun com.her.data.repository.HerRepository.energyAverages(now: Long, minEntries: Int = 1): Pair<Double?, Double?> {
    val rows = energyEntries(now - 28 * DAY_MS)
    fun avg(from: Long, to: Long) = rows.filter { it.createdAt in from until to && it.data().has("level") }.map { it.data().optInt("level") }
        .takeIf { it.size >= minEntries }?.average()?.let { Math.round(it * 10) / 10.0 }
    return avg(now - 7 * DAY_MS, now + 1) to avg(now - 28 * DAY_MS, now - 7 * DAY_MS)
}

/**
 * A sustained drop worth saying out loud: at least three entries in each period, this week a full point lower
 * than before, and low in itself. ponytail: a fixed threshold, tune it once there is real data.
 */
internal fun energyDropped(recent: Double?, before: Double?): Boolean =
    recent != null && before != null && recent <= before - 1.0 && recent <= 2.5

/** The newest energy level from the last day, as the planner's LOW / MEDIUM / HIGH, or "" when none. */
internal suspend fun com.her.data.repository.HerRepository.recentEnergyBand(now: Long): String =
    energyEntries(now - DAY_MS).firstOrNull { it.data().has("level") }?.data()?.optInt("level")?.let { if (it <= 2) "LOW" else if (it == 3) "MEDIUM" else "HIGH" }.orEmpty()

internal fun ToolRegistry.registerEnergyTools() {
    register(
        "log_energy",
        "Note how they are doing for energy when they say it (\"I'm wiped\", \"too loud today, I'm fried\", \"good day, lots left\"). Scores 1 (empty) to 5 (full), only as they said or clearly meant; never guess a score they did not give a sense of.",
        objSchema(
            "level" to num("Overall energy 1..5, if they gave a sense of it"),
            "social" to num("Social battery 1..5, only if they spoke to it"),
            "sensory" to num("Sensory load 1..5 where 5 is overloaded, only if they spoke to it"),
            "drained" to str("What drained them, in their words"),
            "restored" to str("What helped, in their words"),
            "feeling" to str("The feeling they named or chose, in their words"),
            required = emptyList(),
        ),
    ) { a ->
        val data = JSONObject()
        for (key in listOf("level", "social", "sensory")) {
            // Providers fill unused optional numbers with zero; it means not given.
            if (!a.has(key) || a.isNull(key) || a.optDouble(key) == 0.0) continue
            val v = a.getDouble(key)
            if (v !in 1.0..5.0 || v != Math.floor(v)) throw ToolValidationException("$key must be a whole number from 1 to 5")
            data.put(key, v.toInt())
        }
        a.optStringOrNull("drained")?.let { data.put("drained", it.trim().take(200)) }
        a.optStringOrNull("restored")?.let { data.put("restored", it.trim().take(200)) }
        a.optStringOrNull("feeling")?.let { data.put("feeling", it.trim().take(100)) }
        if (!data.has("level") && !data.has("feeling")) throw ToolValidationException("Give a level or a feeling")
        val now = nowMillis()
        val id = "$ENERGY_KIND:${newId()}"
        repo.saveCompanionRecord(CompanionRecord(id, id, ENERGY_KIND, data.toString(), now, now, repo.deviceId, 1))
        jsonObjectOf("ok" to true, "id" to id)
    }
    register(
        "get_energy",
        "Their logged energy over recent days, with averages for the last 7 days and the 21 before. Call before saying how their energy has been; never estimate it from memory.",
        objSchema("days" to num("How far back, 1..90 (default 28)")),
    ) { a ->
        val days = a.whole("days", 28, 1..90)
        val now = nowMillis()
        val rows = repo.energyEntries(now - days * DAY_MS)
        val (recent, before) = repo.energyAverages(now)
        val zone = nowZoned().zone
        jsonObjectOf(
            "ok" to true,
            "count" to rows.size,
            "average7Days" to (recent ?: JSONObject.NULL),
            "averageBefore" to (before ?: JSONObject.NULL),
            "entries" to JSONArray(rows.take(30).map {
                it.data().put("when", java.time.Instant.ofEpochMilli(it.createdAt).atZone(zone).toLocalDateTime().withNano(0).toString())
            }),
        )
    }
    register(
        "set_low_demand",
        "Low-demand mode, for when they are overloaded or shutting down and ask you to go easy (\"low demand\", \"I'm in shutdown\", \"keep it minimal for a bit\"). While on, she keeps replies very short, asks nothing, and holds back messages she would send first; reminders they set still ring. hours=0 ends it.",
        objSchema("hours" to num("1..24, default 4; 0 to end it now")),
    ) { a ->
        val hours = a.whole("hours", 4, 0..24)
        val until = if (hours == 0) 0L else nowMillis() + hours * HOUR_MS
        settings.update { it.copy(lowDemandUntil = until) }
        jsonObjectOf("ok" to true, "on" to (hours > 0), "until" to if (until > 0) java.time.Instant.ofEpochMilli(until).atZone(nowZoned().zone).toLocalTime().withNano(0).toString() else JSONObject.NULL)
    }
}
