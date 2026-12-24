package com.her.agent.tools

import com.her.companion.ACTIVITY_KIND
import com.her.companion.sharedActivities
import com.her.companion.activityDetails
import com.her.companion.activityLabel
import com.her.core.ToolValidationException
import com.her.core.jsonObjectOf
import com.her.core.newId
import com.her.core.optStringOrNull
import com.her.core.requiredString
import com.her.data.db.CompanionRecord
import org.json.JSONArray

internal const val SHARED_ACTIVITY = "shared_activity"

// Supplied only while actually taking part. Keep the standing chat prompt small.
private fun activityGuide(mode: String): String = when (mode) {
    "BOOK" -> "Discuss a detail they noticed and add your own reading of it. Page numbers vary by edition. If unsure, ask for the last line or event. Never invent quotes or hint at later twists."
    "FILM" -> "React to the scene they describe, in a line or two so they can keep watching. No later clues, predictions from plot knowledge or claims to see the screen. A timestamp alone may be ambiguous."
    "WALK" -> "Offer a single optional observation, then let them put the phone away. When they share a detail, follow it instead of assigning the next exercise. Never request coordinates."
    "TALK" -> "Offer a specific, thoughtful perspective of your own before asking theirs. Follow their answer, including disagreement, rather than switching to a new question."
    "STORY" -> "Pick up just after the last line. Give them one vivid beat, leave a real choice, and never decide for their character. Keep the bookmark to established events without spoilers or future plans."
    else -> ""
}

internal fun ToolRegistry.registerSharedActivity() {
    register(
        SHARED_ACTIVITY, "Keep a shared activity between chats. START needs mode and title. Use the same title thereafter. END clears it.",
        objSchema(
            "action" to oneOf("", "START", "SAVE", "PAUSE", "RESUME", "END", "LIST"),
            "mode" to oneOf("", "BOOK", "FILM", "WALK", "TALK", "STORY", "QUIET"),
            "title" to str("Short unique name, except QUIET"),
            "bookmark" to str("Replace with the current stopping point, context and next beat, up to 900 characters"),
            "minutes" to num("QUIET only, 1..1440, default 30"),
            required = listOf("action"),
        ),
    ) { args ->
        val action = args.requiredString("action").trim().uppercase()
        val mode = args.optStringOrNull("mode")?.trim()?.uppercase()
        if (action !in setOf("START", "SAVE", "PAUSE", "RESUME", "END", "LIST"))
            throw ToolValidationException("Unknown activity action")
        val now = nowMillis()
        if (mode == "QUIET") {
            if (action !in setOf("START", "END")) throw ToolValidationException("START or END quiet company")
            val minutes = args.optDouble("minutes", 30.0)
            if (action == "START" && (minutes !in 1.0..1440.0 || minutes % 1.0 != 0.0))
                throw ToolValidationException("Use 1 to 1440 whole minutes")
            val until = if (action == "END") 0L else now + minutes.toLong() * 60_000
            settings.update { it.copy(quietCompanyUntil = until) }
            return@register jsonObjectOf("ok" to true, "quiet" to (until > now), "until" to until)
        }

        repo.learningTransaction {
            val rows = repo.sharedActivities()
            if (action == "LIST") return@learningTransaction jsonObjectOf(
                "ok" to true, "quiet" to (settings.read().quietCompanyUntil > now),
                "activities" to JSONArray(rows.map { it.activityLabel() }),
            )
            val title = args.requiredString("title").trim()
            val bookmark = args.optStringOrNull("bookmark")?.trim()?.takeIf { it.isNotBlank() }
            if (title.isBlank() || title.length > 80 || (bookmark?.length ?: 0) > 900)
                throw ToolValidationException("Use a title of 1..80 characters and a bookmark up to 900")
            val old = rows.firstOrNull { it.data().getString("title").equals(title, ignoreCase = true) }
            if (action == "START") {
                if (old != null) throw ToolValidationException("Already saved. RESUME by title instead")
                if (mode == null) throw ToolValidationException("Choose a mode")
                if (rows.size >= 12) throw ToolValidationException("Twelve activities saved. Ask which one to end")
            } else if (old == null || (mode != null && mode != old.data().getString("mode"))) {
                throw ToolValidationException("No matching activity. LIST saved titles first")
            }
            if (action == "END") {
                repo.forgetKnowledge(requireNotNull(old).id)
                return@learningTransaction jsonObjectOf("ok" to true, "ended" to title)
            }
            val data = old?.data() ?: jsonObjectOf("mode" to mode, "title" to title)
            if (action == "SAVE" && bookmark == null) throw ToolValidationException("Supply the new bookmark")
            if (action == "SAVE" && data.optString("status") != "ACTIVE")
                throw ToolValidationException("RESUME before saving progress")
            // Resuming must return the actual bookmark, never replace it with a guess.
            if (action != "RESUME" && bookmark != null) data.put("bookmark", bookmark)
            if (action == "START" || action == "RESUME") {
                rows.filter { it.id != old?.id && it.data().optString("status") == "ACTIVE" }.forEach {
                    repo.saveCompanionRecord(it.copy(content = it.data().put("status", "PAUSED").toString(),
                        updatedAt = now, version = it.version + 1))
                }
            }
            data.put("status", if (action == "PAUSE") "PAUSED" else "ACTIVE")
            val id = old?.id ?: "activity:${newId()}"
            val row = CompanionRecord(id, id, ACTIVITY_KIND, data.toString(),
                old?.createdAt ?: now, now, repo.deviceId, (old?.version ?: 0) + 1)
            repo.saveCompanionRecord(row)
            val details = if (action == "RESUME") repo.activityDetails(row) else row.activityLabel()
            jsonObjectOf("ok" to true, "activity" to details, "activityId" to id, "version" to row.version).apply {
                if (action != "PAUSE") put("guidance", activityGuide(data.getString("mode")))
            }
        }
    }
}
