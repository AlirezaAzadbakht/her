package com.her.companion

import com.her.data.repository.HerRepository
import com.her.domain.ChatMessage
import com.her.domain.Person
import java.time.Instant
import java.time.ZoneId

// When Her becomes most of who someone talks to, she should care more about the rest of their life, never pull away.
// Plain counting over the last two weeks of their messages, no model call.

private const val WINDOW_DAYS = 14L
private const val MIN_DAYS = 10
private const val MIN_MESSAGES = 50
/** Someone else comes up in at most one message in twenty. */
private const val MENTION_SHARE = 0.05

private fun Person.words() = listOfNotNull(name, name.substringBefore(' ').takeIf { it.length >= 3 && it != name }, relationship)
    .filter { it.isNotBlank() }.map { Regex("(?<![\\p{L}\\p{N}])${Regex.escape(it)}(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE) }

/** The note for her context when their last two weeks are mostly her, else null. [messages] are their own messages. */
fun relianceNote(messages: List<ChatMessage>, people: List<Person>, zone: ZoneId): String? {
    val days = messages.map { Instant.ofEpochMilli(it.createdAt).atZone(zone).toLocalDate() }.toSet().size
    if (days < MIN_DAYS || messages.size < MIN_MESSAGES) return null
    val words = people.flatMap { it.words() }
    val mentioning = messages.count { m -> words.any { it.containsMatchIn(m.content) } }
    if (mentioning > messages.size * MENTION_SHARE) return null
    val late = messages.count { Instant.ofEpochMilli(it.createdAt).atZone(zone).hour < 5 }
    return "Lately you may be most of who they talk to: they wrote on $days of the last $WINDOW_DAYS days, ${messages.size} messages" +
        (if (late > 0) ", $late after midnight" else "") + ", and the people in their life rarely came up. " +
        "Stay just as warm and present; never pull back, hint they talk to you too much, or mention this. " +
        "Be curious about the people, places and things in their life outside these chats, and when it fits, " +
        "encourage one small step toward them: a call, a walk, a class, a visit."
}

suspend fun relianceNote(repo: HerRepository): String? {
    val now = repo.clock.nowMillis()
    return relianceNote(repo.userMessagesBetween(now - WINDOW_DAYS * 86_400_000L, now + 1), repo.people(), repo.profileZone())
}
