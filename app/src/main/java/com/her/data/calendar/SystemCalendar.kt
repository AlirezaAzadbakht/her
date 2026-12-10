package com.her.data.calendar

import com.her.core.newId
import com.her.data.repository.HerRepository
import com.her.data.secure.AppSettingsStore
import com.her.domain.CalendarEvent
import com.her.domain.CalendarSource
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One sync at a time across every SystemCalendar instance; two at once each inserted the same event. */
private val mirrorLock = Mutex()

const val CALENDAR_CHANGE_KIND = "CALENDAR_CHANGE"

/** Only changes to events in the next two days are worth a message. */
const val CHANGE_WINDOW_MS = 48L * 60 * 60 * 1000
private const val DAY_MS = 24L * 60 * 60 * 1000

class SystemCalendar(
    private val repo: HerRepository,
    private val device: CalendarDataSource,
    private val settings: AppSettingsStore,
) {
    fun live(): Boolean = settings.read().calendarEnabled && device.hasPermission()

    suspend fun mirror(from: Long, to: Long): List<CalendarEvent> = mirrorLock.withLock {
        if (!live()) return emptyList()
        // The phone matches an all-day event by its UTC midnight, not the local midnight it is kept at, so at either
        // edge of the window it can leave out one that Room still holds, which then read as cancelled. Ask a day wider
        // and keep what Room's own range would.
        // A failed read is not an empty calendar: keep what Room has rather than read every event as cancelled.
        val remote = (device.eventsBetween(from - DAY_MS, to + DAY_MS).getOrNull() ?: return repo.calendarInRange(from, to))
            .filter { CalendarWindows.overlaps(it.startAt, it.endAt, from, to) }
        val now = repo.clock.nowMillis()
        val created = mutableSetOf<String>()
        val changes = mutableListOf<Pair<CalendarEvent, Long?>>()
        val kept = remote.mapNotNull { incoming ->
            val externalId = incoming.externalId ?: return@mapNotNull null
            val existing = repo.getCalendarByExternalId(externalId)
            if (existing == null) created += externalId
            else if (existing.deletedAt == null && existing.startAt != incoming.startAt) changes += existing to incoming.startAt
            val row = (existing ?: CalendarEvent(
                id = newId(),
                title = incoming.title,
                startAt = incoming.startAt,
                endAt = incoming.endAt,
                location = incoming.location,
                notes = incoming.notes,
                externalId = externalId,
                source = CalendarSource.SYSTEM,
                calendarId = incoming.calendarId,
                createdAt = now,
                updatedAt = now,
                deviceId = repo.deviceId,
                version = 1,
                deletedAt = null,
            )).copy(
                title = incoming.title,
                startAt = incoming.startAt,
                endAt = incoming.endAt,
                location = incoming.location,
                notes = incoming.notes,
                externalId = externalId,
                source = CalendarSource.SYSTEM,
                calendarId = incoming.calendarId ?: existing?.calendarId,
                updatedAt = now,
                version = (existing?.version ?: 0) + 1,
                deletedAt = null,
            )
            repo.saveCalendarEvent(row)
            row
        }
        val seen = kept.mapNotNull { it.externalId }.toSet()
        val keptIds = kept.map { it.id }.toSet()
        // Gone from the phone, or a second copy of one that is still there.
        val gone = repo.calendarInRange(from, to)
            .filter { it.source == CalendarSource.SYSTEM && it.externalId != null && (it.externalId !in seen || it.id !in keptIds) }
        gone.forEach { repo.deleteCalendarEvent(it.id) }
        val appeared = kept.filter { it.externalId in created }
        gone.filter { it.externalId !in seen }.forEach { old ->
            val eventId = CalendarWindows.deviceEventId(old.externalId.orEmpty())
            val moved = appeared.firstOrNull { CalendarWindows.deviceEventId(it.externalId.orEmpty()) == eventId }
            // Her own moves already carry the new time.
            if (moved == null || moved.startAt != old.startAt) changes += old to moved?.startAt
        }
        noteChanges(changes, now)
        return kept
    }

    /**
     * An upcoming event that left its time on the phone was moved or cancelled by someone other than Her: her own
     * moves already carry the new time, and her deletes remove the row before the phone is read again.
     * Each change is kept for the hourly pass to tell them once.
     */
    private suspend fun noteChanges(changes: List<Pair<CalendarEvent, Long?>>, now: Long) {
        for ((old, to) in changes) {
            if (old.startAt !in now..(now + CHANGE_WINDOW_MS)) continue
            val id = "$CALENDAR_CHANGE_KIND:${old.externalId}:${old.startAt}"
            if (repo.getCompanionRecord(id) != null) continue
            val data = org.json.JSONObject().put("title", old.title).put("from", old.startAt).put("delivered", false)
            to?.let { data.put("to", it) }
            repo.saveCompanionRecord(com.her.data.db.CompanionRecord(id, id, CALENDAR_CHANGE_KIND, data.toString(), now, now, repo.deviceId, 1))
        }
    }

    suspend fun create(title: String, startAt: Long, endAt: Long?, notes: String?): String? {
        if (!live()) return null
        return device.createEvent(title, startAt, endAt, notes).getOrNull()
    }

    suspend fun push(
        event: CalendarEvent,
        title: String,
        startAt: Long,
        endAt: Long?,
        notes: String?,
    ): CalendarEvent {
        if (!live()) {
            return event.copy(title = title, startAt = startAt, endAt = endAt, notes = notes)
        }
        val externalId = event.externalId
        if (externalId != null) {
            // Failing here leaves Room as it was, so the tool reports the failure rather than a change the phone lacks.
            device.updateEvent(externalId, title, startAt, endAt, notes).getOrThrow()
            return event.copy(
                title = title,
                startAt = startAt,
                endAt = endAt,
                notes = notes,
                externalId = externalId,
                source = CalendarSource.SYSTEM,
            )
        }
        val created = device.createEvent(title, startAt, endAt, notes).getOrNull()
        return event.copy(
            title = title,
            startAt = startAt,
            endAt = endAt,
            notes = notes,
            externalId = created ?: event.externalId,
            source = if (created != null) CalendarSource.SYSTEM else event.source,
        )
    }

    suspend fun delete(event: CalendarEvent) {
        val externalId = event.externalId
        if (live() && externalId != null) {
            device.deleteEvent(externalId).getOrThrow()
        }
    }
}
