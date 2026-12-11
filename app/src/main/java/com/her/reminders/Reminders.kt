package com.her.reminders

import android.app.ActivityManager
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import com.her.HerApplication
import com.her.MainActivity
import com.her.core.newId
import com.her.data.db.PlaceEntity
import com.her.data.repository.HerRepository
import com.her.domain.CommitmentStatus
import com.her.domain.GroceryStatus
import com.her.domain.MessageRole
import com.her.domain.MessageStatus
import com.her.domain.Reminder
import com.her.domain.ReminderRepeat
import com.her.domain.ReminderStatus
import com.her.domain.ReminderTrigger
import com.her.domain.TaskStatus
import com.her.notify.Notifier
import com.her.work.BackgroundRunPolicy
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

/** Arms and disarms the wake-up for a clock reminder. */
interface ReminderAlarms {
    fun arm(reminder: Reminder)
    fun disarm(id: String)

    /** Whether a reminder or alarm rings on the minute; Android 12+ asks the user first. */
    fun exactAllowed(): Boolean = true

    /** Watches for arriving at [place]; only called while [placesWatched]. */
    fun armPlace(reminder: Reminder, place: PlaceEntity) = Unit

    /** Whether place alerts may be registered: the setting is on and location is allowed all the time. */
    fun placesWatched(): Boolean = false

    companion object {
        val NONE: ReminderAlarms = object : ReminderAlarms {
            override fun arm(reminder: Reminder) = Unit
            override fun disarm(id: String) = Unit
        }
    }
}

/**
 * Arms every clock and place reminder this device owns and disarms the rest. Safe to call any time. Place alerts
 * are removed while the setting is off or location isn't allowed all the time. While location is switched off,
 * Android itself stops polling and keeps the alerts inactive until it is back on, so that costs no battery either.
 */
/** The reminder that rings at a due time is named after its task or list item. */
const val DUE_REMINDER_PREFIX = "due-"

/**
 * One alarm per open task or list item whose due date has a time (midnight means any time that day) still ahead:
 * a new or moved time is armed, and one that is no longer wanted (ticked, deleted, date removed) is cancelled.
 * Cheap enough to run after every change to tasks or lists.
 */
suspend fun ReminderAlarms.syncDueReminders(repo: HerRepository) {
    val zone = repo.profileZone()
    val now = repo.clock.nowMillis()
    fun timed(dueAt: Long?) = dueAt?.takeIf { it > now && !BackgroundRunPolicy.isDateOnly(Instant.ofEpochMilli(it).atZone(zone)) }
    // Reminder id to (record type, what it says, when).
    val wanted = buildMap {
        repo.tasks().filter { it.status == TaskStatus.OPEN }.forEach { t -> timed(t.dueAt)?.let { put(DUE_REMINDER_PREFIX + t.id, Triple("tasks" to t.id, t.title, it)) } }
        repo.groceries().filter { it.status == GroceryStatus.ACTIVE }.forEach { g -> timed(g.dueAt)?.let { put(DUE_REMINDER_PREFIX + g.id, Triple("groceries" to g.id, g.name, it)) } }
    }
    val existing = repo.reminders().filter { it.id.startsWith(DUE_REMINDER_PREFIX) }.associateBy { it.id }
    existing.values.filter { it.status == ReminderStatus.SCHEDULED && it.id !in wanted }.forEach {
        repo.saveReminder(it.copy(status = ReminderStatus.CANCELLED, updatedAt = now, version = it.version + 1))
        disarm(it.id)
    }
    wanted.forEach { (id, want) ->
        val (record, message, fireAt) = want
        val old = existing[id]
        if (old != null && old.status == ReminderStatus.SCHEDULED && old.fireAt == fireAt && old.message == message) return@forEach
        val reminder = Reminder(
            id = id, message = message, trigger = ReminderTrigger.TIME, fireAt = fireAt, repeat = ReminderRepeat.NONE,
            personId = null, place = null, onlyIfEntityType = record.first, onlyIfEntityId = record.second,
            status = ReminderStatus.SCHEDULED, firedAt = null, sourceMessageId = null,
            createdAt = old?.createdAt ?: now, updatedAt = now, deviceId = repo.deviceId, version = (old?.version ?: 0) + 1, deletedAt = null,
        )
        repo.saveReminder(reminder)
        arm(reminder)
    }
}

suspend fun ReminderAlarms.rearmAll(repo: HerRepository) {
    val watched = placesWatched()
    repo.reminders().filter { it.deviceId == repo.deviceId }.forEach {
        val live = it.status == ReminderStatus.SCHEDULED
        when (it.trigger) {
            ReminderTrigger.TIME -> if (live && it.fireAt != null) arm(it) else disarm(it.id)
            ReminderTrigger.PLACE -> {
                val place = if (live && watched) it.place?.let { name -> repo.placeNamed(name) } else null
                if (place != null) armPlace(it, place) else disarm(it.id)
            }
            ReminderTrigger.PERSON -> Unit
        }
    }
}

/** Sets an alarm in the phone's own clock app. */
interface AlarmClockPort {
    /** [days] are java.util.Calendar weekdays (Sunday = 1); empty means only the next occurrence. */
    fun set(hour: Int, minute: Int, label: String?, days: List<Int>): Result<Unit>

    companion object {
        val UNAVAILABLE: AlarmClockPort = object : AlarmClockPort {
            override fun set(hour: Int, minute: Int, label: String?, days: List<Int>): Result<Unit> =
                Result.failure(IllegalStateException("Setting clock alarms is not available here"))
        }
    }
}

/**
 * Delivers clock reminders that are due. The alarm receiver, the hourly worker, and the scenario harness all
 * call it, so a reminder missed while the phone was off still fires the next time any of them runs.
 */
class ReminderDelivery(
    private val repo: HerRepository,
    private val notifier: Notifier,
) {
    suspend fun fireDue(): List<Reminder> {
        val due = repo.dueTimeReminders()
        due.forEach { candidate ->
            val deliver = repo.learningTransaction {
                val reminder = repo.getReminder(candidate.id)?.takeIf { it.deletedAt == null && it.status == ReminderStatus.SCHEDULED && it.fireAt == candidate.fireAt }
                    ?: return@learningTransaction null
                val now = repo.clock.nowMillis()
                val schedule = com.her.companion.scheduleForReminder(repo, reminder)
                val postponed = schedule?.let { s -> repo.companionRecords().firstOrNull { it.kind == "OCCURRENCE" && it.parentId == s.id && it.data().optString("status") == "POSTPONED" && it.data().optLong("until") == reminder.fireAt } }
                val originalAt = postponed?.data()?.optLong("scheduledAt") ?: reminder.fireAt!!
                val occurrenceId = schedule?.let { com.her.companion.occurrenceId(it, originalAt) }
                val occurrence = schedule?.let { com.her.companion.findOccurrence(repo, it, originalAt) }
                val data = schedule?.data()
                val paused = data != null && ((data.optString("status") == "PAUSED" && data.optLong("pauseUntil") <= 0) || data.optLong("pauseUntil") > now)
                val alreadyHandled = occurrence?.data()?.optString("status") in setOf("SKIPPED", "COMPLETED", "NOTIFIED")
                val deferred = occurrence?.data()?.optString("status") == "POSTPONED" && occurrence.data().optLong("until") > now
                val wanted = stillWanted(reminder)
                val next = if (deferred) occurrence.data().getLong("until") else if (schedule != null) com.her.companion.nextScheduleAt(repo, schedule, now) else nextFireAt(reminder, now)
                val key = "reminder-delivery:${reminder.id}:${reminder.fireAt}"
                val reserved = repo.getCompanionRecord(key) != null
                repo.saveReminder(reminder.copy(status = when {
                    !wanted -> ReminderStatus.SKIPPED
                    next != null -> ReminderStatus.SCHEDULED
                    paused -> ReminderStatus.SKIPPED
                    else -> ReminderStatus.FIRED
                }, fireAt = next ?: reminder.fireAt, firedAt = if (!paused && !alreadyHandled && !deferred && wanted) now else reminder.firedAt,
                    updatedAt = now, version = reminder.version + 1))
                if (paused || alreadyHandled || deferred || !wanted || reserved) return@learningTransaction null
                repo.saveCompanionRecord(com.her.data.db.CompanionRecord(key, reminder.id, "DELIVERY", "{}", now, now, repo.deviceId, 1))
                if (occurrenceId != null) {
                    val occurrenceData = (occurrence?.data() ?: JSONObject()).put("status", "NOTIFIED").put("scheduledAt", originalAt)
                        .put("occurrenceIndex", com.her.companion.occurrenceIndex(repo, schedule, originalAt)).put("scheduleIdentity", com.her.companion.scheduleIdentity(schedule))
                    repo.saveCompanionRecord(com.her.data.db.CompanionRecord(occurrence?.id ?: occurrenceId, schedule.id, "OCCURRENCE", occurrenceData.toString(), occurrence?.createdAt ?: now, now, repo.deviceId, (occurrence?.version ?: 0) + 1))
                }
                reminder
            }
            if (deliver != null) announce(deliver)
        }
        return due
    }

    /** They arrived at the place a reminder waits for. Fires it once; false when it was no longer waiting. */
    suspend fun firePlace(id: String): Boolean {
        val deliver = repo.learningTransaction {
            val reminder = repo.getReminder(id)
                ?.takeIf { it.deletedAt == null && it.status == ReminderStatus.SCHEDULED && it.trigger == ReminderTrigger.PLACE }
                ?: return@learningTransaction null
            val now = repo.clock.nowMillis()
            val wanted = stillWanted(reminder)
            repo.saveReminder(reminder.copy(status = if (wanted) ReminderStatus.FIRED else ReminderStatus.SKIPPED,
                firedAt = if (wanted) now else reminder.firedAt, updatedAt = now, version = reminder.version + 1))
            reminder.takeIf { wanted }
        } ?: return false
        announce(deliver)
        return true
    }

    private suspend fun announce(reminder: Reminder) {
        val metadata = JSONObject().put("reminder", reminder.id).toString()
        repo.saveMessage(repo.newChatMessage(MessageRole.ASSISTANT, reminder.message, MessageStatus.SENT, metadata))
        if (reminder.alarm) notifier.showAlarm(reminder.id, reminder.message) else notifier.showReminder(reminder.id, reminder.message)
        repo.logActivity("reminder", "Fired: ${reminder.message.take(80)}")
    }

    /** "Done" on a reminder that rang: closes the task or commitment it was waiting on, without the model. */
    suspend fun done(id: String) {
        val reminder = repo.getReminder(id) ?: return
        val entityId = reminder.onlyIfEntityId
        val now = repo.clock.nowMillis()
        when (reminder.onlyIfEntityType) {
            "tasks" -> entityId?.let { repo.getTask(it) }?.takeIf { it.status == TaskStatus.OPEN }?.let {
                repo.saveTask(it.copy(status = TaskStatus.DONE, updatedAt = now, version = it.version + 1))
            }
            "commitments" -> entityId?.let { repo.getCommitment(it) }
                ?.takeIf { it.status == CommitmentStatus.OPEN || it.status == CommitmentStatus.MISSED }
                ?.let { repo.saveCommitment(it.copy(status = CommitmentStatus.DONE, updatedAt = now, version = it.version + 1)) }
            "groceries" -> entityId?.let { repo.getGrocery(it) }?.takeIf { it.deletedAt == null && it.status == GroceryStatus.ACTIVE }
                ?.let { repo.setListItemDone(it.id, true) }
        }
        repo.logActivity("reminder", "Done from the notification: ${reminder.message.take(80)}")
    }

    /**
     * "Tomorrow": a due time moves its task or list item a day on, so the item and its alarm stay in step;
     * any other reminder rings again at this time tomorrow.
     */
    suspend fun tomorrow(id: String) {
        val reminder = repo.getReminder(id) ?: return
        val entityId = reminder.onlyIfEntityId
        val zone = repo.profileZone()
        fun dayOn(millis: Long) = Instant.ofEpochMilli(millis).atZone(zone).plusDays(1).toInstant().toEpochMilli()
        if (id.startsWith(DUE_REMINDER_PREFIX) && entityId != null) {
            // A task or item already gone or done has nothing left to move.
            runCatching {
                when (reminder.onlyIfEntityType) {
                    "tasks" -> repo.editTask(entityId) { it.copy(dueAt = it.dueAt?.let(::dayOn)) }
                    "groceries" -> repo.editListItem(entityId) { it.copy(dueAt = it.dueAt?.let(::dayOn)) }
                }
            }
            repo.logActivity("reminder", "Moved to tomorrow: ${reminder.message.take(80)}")
            return
        }
        snooze(id, until = dayOn(repo.clock.nowMillis()))
    }

    /** Rings the same words again in [minutes] (or at [until]) as a one-off, keeping any "only if still open" condition. */
    suspend fun snooze(id: String, minutes: Long = SNOOZE_MINUTES, until: Long? = null): Reminder? {
        val reminder = repo.getReminder(id) ?: return null
        val now = repo.clock.nowMillis()
        val again = reminder.copy(
            id = newId(),
            trigger = ReminderTrigger.TIME,
            fireAt = until ?: (now + minutes * 60 * 1000),
            repeat = ReminderRepeat.NONE,
            status = ReminderStatus.SCHEDULED,
            firedAt = null,
            createdAt = now,
            updatedAt = now,
            deviceId = repo.deviceId,
            version = 1,
        )
        repo.saveReminder(again)
        repo.logActivity("reminder", if (until != null) "Snoozed until tomorrow: ${reminder.message.take(80)}" else "Snoozed $minutes minutes: ${reminder.message.take(80)}")
        return again
    }

    /** An "only if I haven't done it" reminder is dropped once its task or commitment is finished. */
    private suspend fun stillWanted(reminder: Reminder): Boolean {
        val id = reminder.onlyIfEntityId ?: return true
        return when (reminder.onlyIfEntityType) {
            "tasks" -> repo.getTask(id)?.let { it.deletedAt == null && it.status == TaskStatus.OPEN } ?: false
            "commitments" -> repo.getCommitment(id)?.let {
                it.deletedAt == null && (it.status == CommitmentStatus.OPEN || it.status == CommitmentStatus.MISSED)
            } ?: false
            "groceries" -> repo.getGrocery(id)?.let { it.deletedAt == null && it.status == GroceryStatus.ACTIVE } ?: false
            else -> true
        }
    }

    private suspend fun nextFireAt(reminder: Reminder, now: Long): Long? {
        val start = reminder.fireAt ?: return null
        if (reminder.repeat == ReminderRepeat.NONE) return null
        var next = Instant.ofEpochMilli(start).atZone(repo.profileZone())
        while (next.toInstant().toEpochMilli() <= now) {
            next = when (reminder.repeat) {
                ReminderRepeat.DAILY -> next.plusDays(1)
                ReminderRepeat.WEEKLY -> next.plusWeeks(1)
                ReminderRepeat.MONTHLY -> next.plusMonths(1)
                ReminderRepeat.NONE -> return null
            }
        }
        return next.toInstant().toEpochMilli()
    }

    companion object {
        const val SNOOZE_MINUTES = 10L
    }
}

class AndroidReminderAlarms(private val context: Context, private val location: AndroidLocation? = null) : ReminderAlarms {
    private val manager: AlarmManager? = context.getSystemService(AlarmManager::class.java)
    private val locations: LocationManager? = context.getSystemService(LocationManager::class.java)

    override fun placesWatched(): Boolean = location?.watching() == true

    // ponytail: addProximityAlert is deprecated but needs no Play Services; switch to GeofencingClient if it ever stops working.
    @Suppress("DEPRECATION", "MissingPermission")
    override fun armPlace(reminder: Reminder, place: PlaceEntity) {
        val intent = placeIntent(reminder.id, create = true) ?: return
        runCatching { locations?.addProximityAlert(place.lat, place.lng, place.radiusM, -1, intent) }
    }

    /** False on Android 12+ until they allow exact alarms; reminders then ring within a few minutes. */
    override fun exactAllowed(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || manager?.canScheduleExactAlarms() == true

    override fun arm(reminder: Reminder) {
        val at = reminder.fireAt ?: return
        val manager = manager ?: return
        val intent = pendingIntent(reminder.id, create = true) ?: return
        // An alarm clock alarm shows in the status bar and is let through Doze on the minute.
        if (reminder.alarm && exactAllowed()) {
            val open = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            if (runCatching { manager.setAlarmClock(AlarmManager.AlarmClockInfo(at, open), intent) }.isSuccess) return
        }
        val exact = exactAllowed() &&
            runCatching { manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent) }.isSuccess
        if (!exact) manager.setWindow(AlarmManager.RTC_WAKEUP, at, INEXACT_WINDOW_MS, intent)
    }

    override fun disarm(id: String) {
        placeIntent(id, create = false)?.let { runCatching { locations?.removeProximityAlert(it) }; it.cancel() }
        val intent = pendingIntent(id, create = false) ?: return
        manager?.cancel(intent)
        intent.cancel()
    }

    private fun placeIntent(id: String, create: Boolean): PendingIntent? {
        val intent = Intent(context, ReminderReceiver::class.java)
            .setAction(ReminderReceiver.ACTION_PLACE)
            .setData(Uri.parse("her-place://$id"))
        // Mutable: the location service adds whether they are entering or leaving.
        val flags = PendingIntent.FLAG_MUTABLE or
            if (create) PendingIntent.FLAG_UPDATE_CURRENT else PendingIntent.FLAG_NO_CREATE
        return PendingIntent.getBroadcast(context, 0, intent, flags)
    }

    private fun pendingIntent(id: String, create: Boolean): PendingIntent? {
        // The data URI gives each reminder its own PendingIntent without leaning on request-code hashes.
        val intent = Intent(context, ReminderReceiver::class.java)
            .setAction(ReminderReceiver.ACTION_FIRE)
            .setData(Uri.parse("her-reminder://$id"))
        val flags = PendingIntent.FLAG_IMMUTABLE or
            if (create) PendingIntent.FLAG_UPDATE_CURRENT else PendingIntent.FLAG_NO_CREATE
        return PendingIntent.getBroadcast(context, 0, intent, flags)
    }

    companion object {
        const val INEXACT_WINDOW_MS = 10 * 60 * 1000L
    }
}

class SystemAlarmClock(private val context: Context) : AlarmClockPort {
    override fun set(hour: Int, minute: Int, label: String?, days: List<Int>): Result<Unit> = runCatching {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, minute)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        label?.let { intent.putExtra(AlarmClock.EXTRA_MESSAGE, it) }
        if (days.isNotEmpty()) intent.putExtra(AlarmClock.EXTRA_DAYS, ArrayList(days))
        if (intent.resolveActivity(context.packageManager) == null) {
            error("No clock app on this phone accepts alarms")
        }
        // Android drops activity starts from the background without an error, so an alarm set from a notification
        // reply or a background pass would never exist. Say so rather than report success.
        if (!herOnScreen()) {
            error("The clock app can only be opened while Her is on screen. Set a reminder for that time instead.")
        }
        context.startActivity(intent)
    }
}

/** Android drops activity starts made while Her is in the background, without an error. */
fun herOnScreen(): Boolean {
    val state = ActivityManager.RunningAppProcessInfo().also { ActivityManager.getMyMemoryState(it) }
    return state.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val arriving = intent.action == ACTION_PLACE && intent.getBooleanExtra(LocationManager.KEY_PROXIMITY_ENTERING, false)
        if (intent.action != ACTION_FIRE && !arriving) return
        val graph = (context.applicationContext as? HerApplication)?.graph ?: return
        val pending = goAsync()
        graph.io.execute {
            try {
                runBlocking {
                    if (arriving) intent.data?.host?.let { graph.reminderDelivery.firePlace(it) } else graph.reminderDelivery.fireDue()
                    graph.reminderAlarms.rearmAll(graph.repo)
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_FIRE = "com.her.REMINDER_FIRE"
        const val ACTION_PLACE = "com.her.REMINDER_PLACE"
    }
}
