package com.her.companion

import android.content.Context
import com.her.R
import com.her.data.calendar.CALENDAR_CHANGE_KIND
import com.her.data.calendar.CHANGE_WINDOW_MS
import com.her.data.calendar.SystemCalendar
import com.her.data.repository.HerRepository
import com.her.domain.MessageRole
import com.her.domain.MessageStatus
import com.her.notify.NotificationPolicy
import com.her.notify.Notifier
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** One line per change: "“Team sync” moved from Tuesday 15:00 to Tuesday 16:00." */
fun calendarChangeLine(context: Context, title: String, from: Long, to: Long?, zone: ZoneId): String {
    val format = DateTimeFormatter.ofPattern("EEEE HH:mm", context.resources.configuration.locales[0])
    fun at(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).format(format)
    return if (to != null) context.getString(R.string.calendar_moved, title, at(from), at(to))
    else context.getString(R.string.calendar_gone, title, at(from))
}

/**
 * Reads the next two days of the phone calendar, then tells them once, in one message, about events someone
 * else moved or cancelled. Held messages wait for the next hour, like any other note she writes first.
 */
suspend fun deliverCalendarChanges(
    context: Context,
    repo: HerRepository,
    settings: com.her.data.secure.AppSettingsStore,
    calendar: SystemCalendar,
    policy: NotificationPolicy,
    notifier: Notifier,
) {
    if (!calendar.live()) return
    val now = repo.clock.nowMillis()
    calendar.mirror(now, now + CHANGE_WINDOW_MS)
    fun done(row: com.her.data.db.CompanionRecord) =
        row.copy(content = row.data().put("delivered", true).toString(), updatedAt = now, version = row.version + 1)
    val (pending, stale) = repo.companionRecords().filter { it.kind == CALENDAR_CHANGE_KIND && it.deletedAt == null && !it.data().optBoolean("delivered") }
        .partition { it.data().let { d -> maxOf(d.optLong("from"), d.optLong("to")) > now } }
    // Held past the time it was about: no longer worth a message.
    stale.forEach { repo.saveCompanionRecord(done(it)) }
    if (pending.isEmpty()) return
    val zone = repo.now().zone
    val text = pending.sortedBy { it.data().optLong("from") }.joinToString("\n") {
        val d = it.data()
        calendarChangeLine(context, d.optString("title"), d.optLong("from"), d.optLong("to").takeIf { d.has("to") }, zone)
    }
    val decision = policy.shouldNotify("calendar:${pending.joinToString { it.id }}", urgent = false, now = repo.now())
    if (!decision.notify) return repo.logActivity("notify", "Calendar change held: ${decision.reason}")
    repo.saveMessage(repo.newChatMessage(MessageRole.ASSISTANT, text, MessageStatus.SENT, org.json.JSONObject().put("proactive", true).toString()))
    notifier.show(text, briefing = false)
    settings.update { it.copy(lastNotificationKey = decision.key, lastNotificationAt = now) }
    pending.forEach { repo.saveCompanionRecord(done(it)) }
}
