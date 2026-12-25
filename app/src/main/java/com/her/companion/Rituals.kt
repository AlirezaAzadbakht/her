package com.her.companion

import com.her.data.repository.HerRepository
import com.her.data.secure.AppSettingsStore
import com.her.domain.ChatMessage
import java.time.Instant
import java.time.LocalTime
import java.time.temporal.ChronoUnit

// Small rituals that mark time together: a goodnight on days they talked, how long they've known each other, and
// what they told her a year ago today. They are openings like any other, so her allowance, quiet hours and backoff apply.

const val GOODNIGHT = "goodnight"
private const val BEFORE_BED_MIN = 60
private const val YEAR_AGO_MIN_CHARS = 40

/** "a month", "six months", "a year", "3 years": the anniversaries worth marking, or null for any other month count. */
internal fun togetherLabel(months: Long): String? = when {
    months == 1L -> "a month"
    months == 6L -> "six months"
    months == 12L -> "a year"
    months > 12 && months % 12 == 0L -> "${months / 12} years"
    else -> null
}

/** Minutes until [bed] from [now], across midnight: 23:00 is 90 minutes before 00:30. */
internal fun minutesUntil(now: LocalTime, bed: LocalTime): Int = ((bed.toSecondOfDay() - now.toSecondOfDay()) / 60 + 1440) % 1440

internal suspend fun rituals(repo: HerRepository, settings: AppSettingsStore, lastUser: ChatMessage?): List<Opening> {
    val now = repo.now()
    val today = now.toLocalDate()
    val profile = repo.getProfile()
    return buildList {
        // One opportunity per moment, on the local calendar. The usual initiative limits still apply.
        repo.sharedMoments().firstOrNull {
            Instant.ofEpochMilli(it.createdAt).atZone(now.zone).toLocalDate().plusMonths(1) == today
        }?.let { add(Opening(it.id, "A month ago they wrote: “${it.content}”")) }
        profile.firstUseDate?.let { first ->
            val met = Instant.ofEpochMilli(first).atZone(now.zone).toLocalDate()
            val months = ChronoUnit.MONTHS.between(met, today)
            togetherLabel(months)?.takeIf { met.plusMonths(months) == today }?.let {
                add(Opening("together:$months", "Today it's $it since you first talked, on $met"))
            }
        }
        val yearAgo = today.minusYears(1)
        repo.userMessagesBetween(yearAgo.atStartOfDay(now.zone).toInstant().toEpochMilli(), yearAgo.plusDays(1).atStartOfDay(now.zone).toInstant().toEpochMilli())
            .filter { it.content.length >= YEAR_AGO_MIN_CHARS && !repo.knowledgeForgotten(it.id) && !repo.knowledgeForgotten("moment:${it.id}") }
            .maxByOrNull { it.content.length }
            ?.let { add(Opening("yearago:${it.id}", "A year ago today they wrote: “${it.content.take(200)}”")) }
        // Bedtime is what they told her, else when her quiet hours begin.
        val bed = profile.typicalSleepTime?.let { runCatching { LocalTime.parse(it.trim()) }.getOrNull() }
            ?: settings.read().quietHours.startMinutes.let { LocalTime.of(it / 60, it % 60) }
        val wroteToday = lastUser != null && Instant.ofEpochMilli(lastUser.createdAt).atZone(now.zone).toLocalDate() == today
        if (wroteToday && minutesUntil(now.toLocalTime(), bed) in 1..BEFORE_BED_MIN) {
            add(Opening(GOODNIGHT, "It's nearly their bedtime ($bed) and you talked today; they last wrote: “${lastUser!!.content.take(120)}”"))
        }
    }
}

/** How to use the ritual openings, added only when one is offered. */
internal fun ritualGuide(openings: List<Opening>): String = buildString {
    if (openings.any { it.about.startsWith("moment:") }) append("\nA moment: opening is a shared memory. Only if still joyful and welcome, recall it briefly in their language. Skip anything sensitive, painful or private. Never embellish or ask for an update.")
    if (openings.any { it.about == GOODNIGHT }) append("\nA goodnight is one short warm line that picks up something from today; no question, nothing to answer.")
    if (openings.any { it.about.startsWith("together:") }) append("\nA together: opening marks how long you've known each other: say it in a line or two, warmly, from what you actually know of them; never invent shared moments.")
    if (openings.any { it.about.startsWith("yearago:") }) append("\nA yearago: opening is what they told you a year ago today: bring it up gently and ask how it turned out or how things look now. Skip it if it was painful or private.")
}
