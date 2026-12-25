package com.her.companion

import com.her.data.db.CompanionRecord
import com.her.data.repository.HerRepository
import com.her.domain.ChatMessage
import com.her.domain.MessageRole
import org.json.JSONObject

internal const val ACTIVITY_KIND = "SHARED_ACTIVITY"
internal const val PIN_LIMIT = 400

internal suspend fun HerRepository.sharedActivities() = companionRecords()
    .filter { it.kind == ACTIVITY_KIND }
    .sortedByDescending { it.updatedAt }

// Tool calls come before her answer. A bookmark alone can miss the line she added to the story.
internal suspend fun HerRepository.saveActivityReply(reply: ChatMessage, id: String, version: Long) = learningTransaction {
    saveMessage(reply)
    val row = getCompanionRecord(id) ?: return@learningTransaction
    if (row.kind != ACTIVITY_KIND || row.deletedAt != null || row.version != version) return@learningTransaction
    val data = row.data()
    if (data.optString("status") != "ACTIVE") return@learningTransaction
    data.put("replyId", reply.id)
    saveCompanionRecord(row.copy(content = data.toString(), version = version + 1, updatedAt = reply.createdAt))
}

internal suspend fun HerRepository.activityReply(row: CompanionRecord): String? {
    val id = row.data().optString("replyId").takeIf { it.isNotBlank() } ?: return null
    return getMessage(id)?.takeIf { it.role == MessageRole.ASSISTANT && it.deletedAt == null }?.content
}

internal fun CompanionRecord.activityLabel() = data().let {
    JSONObject().put("title", it.getString("title")).put("mode", it.getString("mode")).put("status", it.getString("status"))
}

internal suspend fun HerRepository.activityDetails(row: CompanionRecord): JSONObject {
    val data = row.data().apply { remove("replyId") }
    activityReply(row)?.let { data.put("lastReply", it.takeLast(600)) }
    return data
}

/** Paused activities contribute only titles and modes. RESUME fetches their details. */
internal suspend fun HerRepository.activityContext() = sharedActivities().map { row ->
    if (row.data().optString("status") == "ACTIVE") activityDetails(row).toString() else row.activityLabel().toString()
}

internal enum class ActivityEdit { PAUSE, PIN, CLEAR }

/** Reject a stale sheet edit if the conversation has changed its bookmark in the meantime. */
internal suspend fun HerRepository.editActivity(snapshot: CompanionRecord, edit: ActivityEdit, note: String = "") = learningTransaction {
    val row = getCompanionRecord(snapshot.id) ?: return@learningTransaction false
    if (row.kind != ACTIVITY_KIND || row.deletedAt != null || row.version != snapshot.version) return@learningTransaction false
    val data = row.data()
    when (edit) {
        ActivityEdit.CLEAR -> {
            forgetKnowledge(row.id)
            return@learningTransaction true
        }
        ActivityEdit.PAUSE -> data.put("status", "PAUSED")
        ActivityEdit.PIN -> {
            if (note.length > PIN_LIMIT) return@learningTransaction false
            if (note.isBlank()) data.remove("pin") else data.put("pin", note.trim())
        }
    }
    saveCompanionRecord(row.copy(content = data.toString(), version = row.version + 1, updatedAt = clock.nowMillis()))
    true
}
