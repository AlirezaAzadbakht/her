package com.her.notify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import com.her.MainActivity
import com.her.R
import com.her.core.QuietHours
import com.her.core.lexicalOverlap
import com.her.data.secure.AppSettingsStore
import com.her.domain.ChatMessage
import com.her.domain.MessageRole
import com.her.domain.QueueStatus
import com.her.focus.FocusReceiver
import com.her.focus.FocusSession
import com.her.reminders.ReminderDelivery
import com.her.reminders.rearmAll
import com.her.reminders.syncDueReminders
import com.her.ui.markdown.markdownToPlain
import java.time.ZonedDateTime

data class NotifyDecision(
    val notify: Boolean,
    val reason: String,
    val key: String,
)

class NotificationPolicy(private val settings: AppSettingsStore) {
    fun shouldNotify(
        key: String,
        urgent: Boolean,
        now: ZonedDateTime,
        cooldownMs: Long = 45 * 60 * 1000,
    ): NotifyDecision {
        val app = settings.read()
        val quiet = app.quietHours.contains(now.toLocalTime())
        if (quiet && !urgent) {
            return NotifyDecision(false, "quiet hours", key)
        }
        if (app.focus?.isWork == true && !urgent) {
            return NotifyDecision(false, "focusing", key)
        }
        if (app.quietCompanyUntil > now.toInstant().toEpochMilli() && !urgent) {
            return NotifyDecision(false, "quiet company", key)
        }
        if (app.lowDemandUntil > now.toInstant().toEpochMilli() && !urgent) {
            return NotifyDecision(false, "low demand", key)
        }
        if (app.lastNotificationKey == key && now.toInstant().toEpochMilli() - app.lastNotificationAt < cooldownMs) {
            return NotifyDecision(false, "duplicate/cooldown", key)
        }
        if (!urgent && now.toInstant().toEpochMilli() - app.lastNotificationAt < 20 * 60 * 1000) {
            return NotifyDecision(false, "too soon after last notification", key)
        }
        return NotifyDecision(true, "allowed", key)
    }

    fun inQuietHours(now: ZonedDateTime, hours: QuietHours = settings.read().quietHours): Boolean =
        hours.contains(now.toLocalTime())
}

internal const val ALREADY_SAID_WINDOW_MS = 12L * 60 * 60 * 1000
internal const val ALREADY_SAID_OVERLAP = 0.5

/**
 * True when anything she said in the last 12 hours, a chat reply included, is about the same thing.
 * A background pass that re-reads the conversation must not answer the last message a second time.
 */
internal fun alreadySaidProactively(
    messages: List<ChatMessage>,
    deliveryText: String,
    nowMs: Long,
    createdBefore: Long = nowMs,
): Boolean {
    val cutoff = nowMs - ALREADY_SAID_WINDOW_MS
    return messages.any { message ->
        message.role == MessageRole.ASSISTANT &&
            message.deletedAt == null &&
            message.createdAt >= cutoff &&
            message.createdAt < createdBefore &&
            lexicalOverlap(deliveryText, message.content) >= ALREADY_SAID_OVERLAP
    }
}

open class Notifier(private val context: Context) {
    var companionNoticeKey: String? = null
    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.channel_her), NotificationManager.IMPORTANCE_DEFAULT).apply {
                    setShowBadge(false)
                },
            )
            manager.createNotificationChannel(
                NotificationChannel(REMINDER_CHANNEL, context.getString(R.string.channel_her_reminders), NotificationManager.IMPORTANCE_HIGH),
            )
            manager.createNotificationChannel(
                NotificationChannel(ALARM_CHANNEL, context.getString(R.string.channel_her_alarms), NotificationManager.IMPORTANCE_HIGH).apply {
                    setSound(
                        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                },
            )
            manager.createNotificationChannel(
                NotificationChannel(FOCUS_CHANNEL, context.getString(R.string.channel_her_focus), NotificationManager.IMPORTANCE_DEFAULT).apply {
                    setShowBadge(false)
                },
            )
            // Its own channel, so they can mute hourly nudges and keep the morning note.
            manager.createNotificationChannel(
                NotificationChannel(BRIEFING_CHANNEL, context.getString(R.string.channel_her_briefing), NotificationManager.IMPORTANCE_DEFAULT).apply {
                    setShowBadge(false)
                },
            )
        }
    }

    private fun reminderAction(action: String, id: String): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        // The data URI gives each reminder's buttons their own PendingIntent.
        Intent(context, NotificationActionReceiver::class.java).setAction(action).setData(Uri.parse("her-reminder://$id")),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** A reminder they asked for rings even in quiet hours, and each one keeps its own notification. */
    open fun showReminder(id: String, text: String) {
        val open = PendingIntent.getActivity(
            context,
            1,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, REMINDER_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Her")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .addAction(0, context.getString(R.string.mark_done), reminderAction(ACTION_REMINDER_DONE, id))
            .addAction(0, context.getString(R.string.snooze_minutes, ReminderDelivery.SNOOZE_MINUTES), reminderAction(ACTION_REMINDER_SNOOZE, id))
            .addAction(0, context.getString(R.string.tomorrow), reminderAction(ACTION_REMINDER_TOMORROW, id))
            .build()
        try {
            NotificationManagerCompat.from(context).notify(reminderNotificationId(id), notification)
        } catch (_: SecurityException) {
        }
    }

    /** An alarm she set rings at alarm volume, over and over, until they stop or snooze it. */
    open fun showAlarm(id: String, text: String) {
        // Over the lock screen this opens AlarmActivity. Where Android does not allow full-screen intents
        // (14+ unless granted), the same notification still rings as a heads-up with Stop and Snooze.
        val fullScreen = PendingIntent.getActivity(
            context,
            2,
            AlarmActivity.intent(context, id, text),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val open = PendingIntent.getActivity(
            context,
            1,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, ALARM_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Her")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setFullScreenIntent(fullScreen, true)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .addAction(0, context.getString(R.string.stop), reminderAction(ACTION_REMINDER_DONE, id))
            .addAction(0, context.getString(R.string.snooze_minutes, ReminderDelivery.SNOOZE_MINUTES), reminderAction(ACTION_REMINDER_SNOOZE, id))
            .build()
            .apply { flags = flags or Notification.FLAG_INSISTENT }
        try {
            NotificationManagerCompat.from(context).notify(reminderNotificationId(id), notification)
        } catch (_: SecurityException) {
        }
    }

    /** The running pomodoro. Android ticks the countdown itself; [alert] sounds only when a phase changes. */
    open fun showFocus(session: FocusSession, text: String?, alert: Boolean) {
        val open = PendingIntent.getActivity(
            context,
            1,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = if (session.isWork) context.getString(R.string.focus_round, session.round, session.rounds)
            else context.getString(R.string.focus_break, session.breakMin)
        val notification = NotificationCompat.Builder(context, FOCUS_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(context.getColor(R.color.her_accent))
            .setContentTitle(title)
            .setContentText(text ?: session.label)
            .setStyle(NotificationCompat.BigTextStyle().bigText(listOfNotNull(text, session.label).distinct().joinToString("\n")))
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setWhen(session.phaseEndsAt)
            .setShowWhen(true)
            .setOngoing(true)
            .setSilent(!alert)
            .setContentIntent(open)
            .addAction(0, context.getString(R.string.skip), FocusReceiver.intent(context, FocusReceiver.ACTION_SKIP))
            .addAction(0, context.getString(R.string.stop), FocusReceiver.intent(context, FocusReceiver.ACTION_STOP))
            .build()
        try {
            NotificationManagerCompat.from(context).notify(FOCUS_NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
        }
    }

    open fun clearFocus() {
        NotificationManagerCompat.from(context).cancel(FOCUS_NOTIFICATION_ID)
    }

    /** Something she says on her own: a nudge, the morning note, an opening. */
    open fun show(text: String, briefing: Boolean) = post(text, if (briefing) BRIEFING_CHANNEL else CHANNEL, nudge = true)

    /**
     * Her answer to something they wrote, when they can't see her screen. Swiping it away says nothing about her, so it
     * isn't counted like an ignored nudge, and there is nothing to put off for later.
     */
    open fun showAnswer(text: String) = post(text, CHANNEL, nudge = false)

    private fun post(text: String, channel: String, nudge: Boolean) {
        // Plain words in the shade; the buttons keep what she wrote, since a heart finds its message by it.
        val shown = markdownToPlain(text)
        val open = PendingIntent.getActivity(
            context,
            1,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // RemoteInput fills the reply into this intent, so it has to stay mutable.
        val reply = PendingIntent.getBroadcast(
            context,
            2,
            Intent(context, NotificationActionReceiver::class.java).setAction(ACTION_REPLY),
            PendingIntent.FLAG_UPDATE_CURRENT or mutableFlag(),
        )
        val later = PendingIntent.getBroadcast(
            context,
            3,
            Intent(context, NotificationActionReceiver::class.java).setAction(ACTION_LATER).putExtra(EXTRA_TEXT, text).putExtra(EXTRA_NOTICE, companionNoticeKey),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // Answers without opening the app. A tap on the notification itself still opens it.
        val heart = PendingIntent.getBroadcast(
            context,
            5,
            Intent(context, NotificationActionReceiver::class.java).setAction(ACTION_HEART).putExtra(EXTRA_TEXT, text),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val dismiss = PendingIntent.getBroadcast(context, 4,
            Intent(context, NotificationActionReceiver::class.java).setAction(ACTION_DISMISS).putExtra(EXTRA_NOTICE, companionNoticeKey),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val replyAction = NotificationCompat.Action.Builder(0, context.getString(R.string.reply), reply)
            .addRemoteInput(RemoteInput.Builder(KEY_REPLY).setLabel(context.getString(R.string.reply)).build())
            .setAllowGeneratedReplies(false)
            .build()
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(context.getColor(R.color.her_accent))
            .setContentTitle("Her")
            .setContentText(shown)
            .setStyle(NotificationCompat.BigTextStyle().bigText(shown))
            .setContentIntent(open)
            .setAutoCancel(true)
            .addAction(replyAction)
            .apply { if (nudge) setDeleteIntent(dismiss).addAction(0, context.getString(R.string.later), later) }
            .addAction(0, com.her.feelings.HEART, heart)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
        }
    }

    private fun mutableFlag(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0

    companion object {
        /** Opening the conversation acknowledges its alerts, including reminders. */
        fun clearSeenNotifications(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            // Cancel only conversation alerts; background work has its own channel.
            manager.activeNotifications
                .filter { it.notification.channelId == CHANNEL || it.notification.channelId == REMINDER_CHANNEL }
                .forEach { manager.cancel(it.tag, it.id) }
        }

        const val CHANNEL = "her"
        const val REMINDER_CHANNEL = "her-reminders"
        const val BRIEFING_CHANNEL = "her-briefing"
        const val ALARM_CHANNEL = "her-alarms"
        const val FOCUS_CHANNEL = "her-focus"
        const val FOCUS_NOTIFICATION_ID = 18
        const val NOTIFICATION_ID = 17
        const val REMINDER_NOTIFICATION_BASE = 1000
        const val ACTION_REPLY = "com.her.NOTIFY_REPLY"
        const val ACTION_DISMISS = "com.her.NOTIFY_DISMISS"
        const val EXTRA_NOTICE = "companionNotice"
        const val ACTION_HEART = "com.her.NOTIFY_HEART"
        const val ACTION_LATER = "com.her.NOTIFY_LATER"
        const val ACTION_REMINDER_DONE = "com.her.REMINDER_DONE"
        const val ACTION_REMINDER_SNOOZE = "com.her.REMINDER_SNOOZE"
        const val ACTION_REMINDER_TOMORROW = "com.her.REMINDER_TOMORROW"
        const val KEY_REPLY = "reply"
        const val EXTRA_TEXT = "text"

        fun reminderNotificationId(id: String): Int = REMINDER_NOTIFICATION_BASE + (id.hashCode() and 0xFFFF)
    }
}

/** What a notification action asks for, decided without Android or the database. */
sealed class NotificationAction {
    data class Reply(val text: String) : NotificationAction()
    data class Later(val description: String) : NotificationAction()
    data class Heart(val text: String) : NotificationAction()
    data class ReminderDone(val id: String) : NotificationAction()
    data class ReminderSnooze(val id: String) : NotificationAction()
    data class ReminderTomorrow(val id: String) : NotificationAction()
    data object Dismissed : NotificationAction()
    data object Ignore : NotificationAction()
}

object NotificationActions {
    /** [reminderId] comes from a reminder button's `her-reminder://<id>` data URI. */
    fun decide(
        action: String?,
        replyText: CharSequence?,
        notificationText: String?,
        reminderId: String? = null,
    ): NotificationAction = when (action) {
        Notifier.ACTION_REPLY ->
            replyText?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { NotificationAction.Reply(it) }
                ?: NotificationAction.Ignore
        Notifier.ACTION_LATER -> NotificationAction.Later(laterDescription(notificationText))
        Notifier.ACTION_HEART -> notificationText?.takeIf { it.isNotBlank() }?.let { NotificationAction.Heart(it) } ?: NotificationAction.Ignore
        Notifier.ACTION_REMINDER_DONE -> reminderId?.takeIf { it.isNotBlank() }?.let { NotificationAction.ReminderDone(it) }
            ?: NotificationAction.Ignore
        Notifier.ACTION_REMINDER_SNOOZE -> reminderId?.takeIf { it.isNotBlank() }?.let { NotificationAction.ReminderSnooze(it) }
            ?: NotificationAction.Ignore
        Notifier.ACTION_REMINDER_TOMORROW -> reminderId?.takeIf { it.isNotBlank() }?.let { NotificationAction.ReminderTomorrow(it) }
            ?: NotificationAction.Ignore
        Notifier.ACTION_DISMISS -> NotificationAction.Dismissed
        else -> NotificationAction.Ignore
    }

    fun laterDescription(notificationText: String?): String {
        val text = notificationText?.trim().orEmpty()
        return if (text.isEmpty()) "Follow up later on the last notification." else "Follow up later: ${text.take(280)}"
    }
}

class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? com.her.HerApplication ?: return
        val graph = app.graph
        val reminderId = intent.data?.takeIf { it.scheme == "her-reminder" }?.host
        val noticeKey = intent.getStringExtra(Notifier.EXTRA_NOTICE)
        if (noticeKey != null && intent.action in setOf(Notifier.ACTION_DISMISS, Notifier.ACTION_LATER)) {
            val pending = goAsync()
            graph.io.execute {
                try {
                    kotlinx.coroutines.runBlocking {
                        com.her.companion.recordCompanionNotificationResponse(graph.repo, noticeKey, intent.action == Notifier.ACTION_DISMISS)
                        // A swipe-away without a reply is how they say "not now"; she reads the count in context.
                        if (intent.action == Notifier.ACTION_DISMISS) graph.settings.update { it.copy(swipedNudges = it.swipedNudges + 1) }
                        if (intent.action == Notifier.ACTION_DISMISS) com.her.companion.noteUnanswered(graph.repo, swiped = true)
                    }
                } finally { pending.finish() }
            }
            NotificationManagerCompat.from(context).cancel(Notifier.NOTIFICATION_ID)
            return
        }
        val decision = NotificationActions.decide(
            action = intent.action,
            replyText = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(Notifier.KEY_REPLY),
            notificationText = intent.getStringExtra(Notifier.EXTRA_TEXT),
            reminderId = reminderId,
        )
        if (decision != NotificationAction.Ignore) {
            val pending = goAsync()
            graph.io.execute {
                try {
                    kotlinx.coroutines.runBlocking {
                        when (decision) {
                            is NotificationAction.Reply ->
                                graph.queueFromOutside(decision.text, "notify", "Reply from notification queued.")
                            is NotificationAction.Heart ->
                                graph.repo.recentMessages(20).lastOrNull { it.role == MessageRole.ASSISTANT && it.content == decision.text }
                                    ?.let { com.her.feelings.react(graph.repo, graph.settings, it.id, com.her.feelings.Reaction.Heart) }
                            is NotificationAction.Later -> {
                                val now = graph.repo.clock.nowMillis()
                                graph.repo.saveAgentQueue(
                                    com.her.domain.AgentQueueItem(
                                        id = com.her.core.newId(),
                                        description = decision.description,
                                        status = QueueStatus.OPEN,
                                        priority = 0.4,
                                        dueAt = now + 24 * 60 * 60 * 1000,
                                        relatedEntityType = null,
                                        relatedEntityId = null,
                                        createdAt = now,
                                        updatedAt = now,
                                        deviceId = graph.repo.deviceId,
                                        version = 1,
                                        deletedAt = null,
                                    ),
                                )
                                graph.repo.logActivity("notify", "Snoozed notification until tomorrow.")
                            }
                            NotificationAction.Dismissed -> {
                                graph.settings.update { it.copy(swipedNudges = it.swipedNudges + 1) }
                                com.her.companion.noteUnanswered(graph.repo, swiped = true)
                            }
                            is NotificationAction.ReminderDone -> {
                                AlarmActivity.close(decision.id)
                                graph.reminderDelivery.done(decision.id)
                                // A repeating task comes round again with a new due time to ring at.
                                graph.reminderAlarms.syncDueReminders(graph.repo)
                            }
                            is NotificationAction.ReminderTomorrow -> {
                                graph.reminderDelivery.tomorrow(decision.id)
                                graph.reminderAlarms.syncDueReminders(graph.repo)
                                graph.reminderAlarms.rearmAll(graph.repo)
                            }
                            is NotificationAction.ReminderSnooze -> {
                                AlarmActivity.close(decision.id)
                                graph.reminderDelivery.snooze(decision.id)
                                graph.reminderAlarms.rearmAll(graph.repo)
                            }
                            NotificationAction.Ignore -> Unit
                        }
                    }
                } finally {
                    pending.finish()
                }
            }
        }
        val shown = if (reminderId != null) Notifier.reminderNotificationId(reminderId) else Notifier.NOTIFICATION_ID
        NotificationManagerCompat.from(context).cancel(shown)
    }
}
