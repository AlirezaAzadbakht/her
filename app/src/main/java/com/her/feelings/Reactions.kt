package com.her.feelings

import com.her.companion.saveEvent
import com.her.data.repository.HerRepository
import com.her.data.secure.AppSettingsStore
import com.her.domain.ChatMessage
import com.her.domain.Feeling
import com.her.domain.MessageRole
import org.json.JSONObject

const val HEART = "❤️"
private const val REACTION_KEY = "reaction"

/** What they can answer her with instead of words, and what each leaves her feeling. It fades like any passing moment. */
enum class Reaction(val emoji: String, internal val feeling: Feeling, internal val intensity: Double) {
    Heart(HEART, Feeling.TENDER, 0.4),
    ThumbsUp("👍", Feeling.GLAD, 0.25),
    ThumbsDown("👎", Feeling.PENSIVE, 0.3),
    Laugh("😂", Feeling.PLAYFUL, 0.4),
    Wow("😮", Feeling.CURIOUS, 0.3),
    Sad("😢", Feeling.TENDER, 0.3),
    Thanks("🙏", Feeling.TENDER, 0.35),
}

/** Their reaction to this message of hers, kept in its metadata beside the receipts. */
fun ChatMessage.reaction(): Reaction? = takeIf { it.role == MessageRole.ASSISTANT }?.metadataJson
    ?.let { runCatching { JSONObject(it).optString(REACTION_KEY) }.getOrNull() }
    ?.let { emoji -> Reaction.entries.firstOrNull { it.emoji == emoji } }

/**
 * Saves their reaction to a message of hers; null takes it back. It is a whole answer: no message is queued and no
 * model runs. She feels it now, reads it in context next time, and an opening of hers no longer counts as ignored.
 */
suspend fun react(repo: HerRepository, settings: AppSettingsStore, messageId: String, reaction: Reaction?) {
    val changed = repo.learningTransaction {
        val message = repo.getMessage(messageId)?.takeIf { it.role == MessageRole.ASSISTANT && it.deletedAt == null }
        if (message == null || message.reaction() == reaction) return@learningTransaction false
        val meta = runCatching { JSONObject(message.metadataJson ?: "{}") }.getOrDefault(JSONObject())
        if (reaction == null) meta.remove(REACTION_KEY) else meta.put(REACTION_KEY, reaction.emoji)
        repo.saveMessage(message.copy(metadataJson = meta.toString(), updatedAt = repo.clock.nowMillis(), version = message.version + 1))
        val event = "EMOTION_EVENT:MOMENT:reaction:$messageId"
        if (reaction == null) {
            markStale(repo, event)
        } else {
            saveEvent(repo, event, reaction.feeling, reaction.intensity, "They reacted ${reaction.emoji} to what I said", messageId)
            markStale(repo, "EMOTION_EVENT:UNANSWERED:$messageId")
            markStale(repo, "EMOTION_EVENT:SILENCE:$messageId")
        }
        true
    }
    if (changed && reaction != null && settings.read().swipedNudges > 0) settings.update { it.copy(swipedNudges = 0) }
}

/** Stale, not deleted: a deleted record can never come back, and they may react again. */
private suspend fun markStale(repo: HerRepository, id: String) {
    val row = repo.getCompanionRecord(id)?.takeIf { it.deletedAt == null } ?: return
    repo.saveCompanionRecord(row.copy(content = row.data().put("stale", true).toString(), updatedAt = repo.clock.nowMillis(), version = row.version + 1))
}
