package com.her.work

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.her.HerApplication
import com.her.R
import com.her.agent.runner.AgentOrchestrator
import com.her.core.nowMillis
import com.her.di.AppGraph
import com.her.reminders.rearmAll
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking

class HourlyWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = graph() ?: return Result.retry()
        val manual = inputData.getBoolean(KEY_MANUAL, false)
        // A safety net for alarms the system delayed or dropped; runs even when the LLM pass is skipped.
        runCatching {
            graph.reminderDelivery.fireDue()
            graph.reminderAlarms.rearmAll(graph.repo)
        }
        // Like reminders, a moved or cancelled meeting is told even when the LLM pass is skipped.
        runCatching {
            com.her.companion.deliverCalendarChanges(applicationContext, graph.repo, graph.settings,
                com.her.data.calendar.SystemCalendar(graph.repo, graph.calendar, graph.settings), graph.policy, graph.notifier)
        }
        return try {
            if (!manual) {
                val app = graph.settings.read()
                val verdict = BackgroundRunPolicy.decideHourly(
                    llmConfigured = graph.secure.read().isConfigured,
                    lastSuccessAt = app.lastHourlyRunAt,
                    nowMs = nowMillis(),
                    inQuietHours = graph.repo.inQuietHours(app.quietHours),
                    hourlyDuringQuietHours = app.hourlyDuringQuietHours,
                    power = readDevicePower(applicationContext),
                )
                if (verdict.decision != RunDecision.RUN) {
                    graph.repo.logActivity("hourly", verdict.reason)
                    return Result.success()
                }
            }
            graph.orchestrator.runHourly(gated = !manual) { becomeForeground() }
            Result.success()
        } catch (_: Exception) {
            Result.success()
        }
    }
}

class NightlyWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = graph() ?: return Result.retry()
        val manual = inputData.getBoolean(KEY_MANUAL, false)
        var scheduleNext = !manual
        try {
            if (!manual) {
                // Before the run is gated on a model or battery, so old logs go even on nights she doesn't run.
                runCatching { graph.repo.pruneLogs() }
                val app = graph.settings.read()
                val verdict = BackgroundRunPolicy.decideNightly(
                    llmConfigured = graph.secure.read().isConfigured,
                    alreadyCompletedToday = app.lastNightlyDate == graph.repo.today().toString(),
                    power = readDevicePower(applicationContext),
                )
                when (verdict.decision) {
                    RunDecision.SKIP -> {
                        graph.repo.logActivity("nightly", verdict.reason)
                        return Result.success()
                    }
                    RunDecision.DEFER -> {
                        graph.repo.logActivity("nightly", verdict.reason)
                        scheduleNext = false
                        return Result.retry()
                    }
                    RunDecision.RUN -> { }
                }
            }
            val result = graph.orchestrator.runNightly(gated = !manual) { becomeForeground() }
            if (result.error == AgentOrchestrator.YIELDED || (!manual && BackgroundRunPolicy.retryAfterFailure(result.failure, runAttemptCount))) {
                // A chat message went first, or the model was briefly out of reach; try again shortly instead of waiting for tomorrow.
                scheduleNext = false
                return Result.retry()
            }
            return Result.success()
        } catch (_: Exception) {
            return Result.success()
        } finally {
            // A stopped worker (network lost, time limit) runs again as this same request; queuing one here would pile up runs.
            if (scheduleNext && !isStopped) graph.scheduler.enqueueNextNightly()
        }
    }
}

class BriefingWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = graph() ?: return Result.retry()
        val manual = inputData.getBoolean(KEY_MANUAL, false)
        var scheduleNext = !manual
        try {
            if (!manual) {
                val app = graph.settings.read()
                val verdict = BackgroundRunPolicy.decideBriefing(
                    llmConfigured = graph.secure.read().isConfigured,
                    alreadyCompletedToday = app.lastBriefingDate == graph.repo.today().toString(),
                    power = readDevicePower(applicationContext),
                )
                if (verdict.decision != RunDecision.RUN) {
                    graph.repo.logActivity("briefing", verdict.reason)
                    return Result.success()
                }
            }
            val result = graph.orchestrator.runBriefing(gated = !manual) { becomeForeground() }
            if (result.error == AgentOrchestrator.YIELDED || (!manual && BackgroundRunPolicy.retryAfterFailure(result.failure, runAttemptCount))) {
                // A chat message went first, or the model was briefly out of reach; try again shortly instead of waiting for tomorrow.
                scheduleNext = false
                return Result.retry()
            }
            return Result.success()
        } catch (_: Exception) {
            return Result.success()
        } finally {
            // A stopped worker (network lost, time limit) runs again as this same request; queuing one here would pile up runs.
            if (scheduleNext && !isStopped) graph.scheduler.enqueueNextBriefing()
        }
    }
}

class OutboxWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = graph() ?: return Result.retry()
        return try {
            val result = graph.orchestrator.processOutbox()
            // The message stays pending; a settings change or their next message sends it again.
            if (result?.failed == true && result.failure !in BackgroundRunPolicy.NEEDS_THEM) Result.retry() else Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}

private fun CoroutineWorker.graph(): AppGraph? =
    (applicationContext as? HerApplication)?.graph

/** All passes share one notification; a failure here only means the pass runs as a plain job. */
private suspend fun CoroutineWorker.becomeForeground() = runCatching {
    val context = applicationContext
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                WORK_CHANNEL,
                context.getString(R.string.channel_her_work),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                setShowBadge(false)
                setSound(null, null)
            },
        )
    }
    val notification = NotificationCompat.Builder(context, WORK_CHANNEL)
        .setSmallIcon(R.drawable.ic_notification)
        .setColor(context.getColor(R.color.her_accent))
        .setContentTitle(context.getString(R.string.work_running))
        .setOngoing(true)
        .setSilent(true)
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .build()
    setForeground(
        ForegroundInfo(
            NOTIF_WORK,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        ),
    )
}

internal fun readDevicePower(context: Context): DevicePower {
    val sticky = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val level = sticky?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = sticky?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
    val status = sticky?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
    val percent = if (level >= 0 && scale > 0) (level * 100) / scale else 100
    val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
        status == BatteryManager.BATTERY_STATUS_FULL
    return DevicePower(percent, charging)
}

class Scheduler(private val context: Context, private val settings: com.her.data.secure.AppSettingsStore) {
    fun enqueueAll() {
        val wm = WorkManager.getInstance(context)
        val fingerprint = BackgroundRunPolicy.scheduleFingerprint(settings.read().quietHours.endLocalTime())
        val changed = fingerprint != settings.readScheduleFingerprint()
        val periodicPolicy = if (changed) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP
        wm.enqueueUniquePeriodicWork(
            HOURLY,
            periodicPolicy,
            PeriodicWorkRequestBuilder<HourlyWorker>(1, TimeUnit.HOURS)
                .setConstraints(networkAndBattery())
                .build(),
        )
        // Drive sync is gone; drop the job older installs still have scheduled.
        wm.cancelUniqueWork(SYNC)
        enqueueDailyIfNeeded(NIGHTLY, changed) {
            OneTimeWorkRequestBuilder<NightlyWorker>()
                .setInitialDelay(delayUntil(BackgroundRunPolicy.NIGHTLY_AT), TimeUnit.MILLISECONDS)
                .setConstraints(networkOnly())
                .build()
        }
        val quietEnd = settings.read().quietHours.endLocalTime()
        enqueueDailyIfNeeded(BRIEFING, changed) {
            OneTimeWorkRequestBuilder<BriefingWorker>()
                .setInitialDelay(delayUntil(quietEnd), TimeUnit.MILLISECONDS)
                .setConstraints(networkOnly())
                .build()
        }
        settings.writeScheduleFingerprint(fingerprint)
        enqueueOutbox()
    }

    fun enqueueNextNightly() {
        enqueueDailySuccessor(NIGHTLY) {
            OneTimeWorkRequestBuilder<NightlyWorker>()
                .setInitialDelay(delayUntil(BackgroundRunPolicy.NIGHTLY_AT), TimeUnit.MILLISECONDS)
                .setConstraints(networkOnly())
                .build()
        }
    }

    fun enqueueNextBriefing() {
        val quietEnd = settings.read().quietHours.endLocalTime()
        enqueueDailySuccessor(BRIEFING) {
            OneTimeWorkRequestBuilder<BriefingWorker>()
                .setInitialDelay(delayUntil(quietEnd), TimeUnit.MILLISECONDS)
                .setConstraints(networkOnly())
                .build()
        }
    }

    fun enqueueOutbox() {
        WorkManager.getInstance(context).enqueueUniqueWork(
            OUTBOX,
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<OutboxWorker>()
                .setConstraints(networkOnly())
                .build(),
        )
    }

    fun runHourlyNow() = runNow<HourlyWorker>("hourly-now")
    fun runNightlyNow() = runNow<NightlyWorker>("nightly-now")
    fun runBriefingNow() = runNow<BriefingWorker>("briefing-now")

    /** A developer run: ungated, and it schedules nothing after itself. */
    private inline fun <reified W : CoroutineWorker> runNow(name: String) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            name,
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<W>()
                .setInputData(workDataOf(KEY_MANUAL to true))
                .setConstraints(networkOnly())
                .build(),
        )
    }

    private fun enqueueDailyIfNeeded(
        name: String,
        force: Boolean,
        request: () -> androidx.work.OneTimeWorkRequest,
    ) {
        val wm = WorkManager.getInstance(context)
        val active = uniqueWorkIsActive(wm, name)
        if (active && !force) return
        if (force) wm.cancelUniqueWork(name)
        wm.enqueueUniqueWork(name, ExistingWorkPolicy.REPLACE, request())
    }

    private fun enqueueDailySuccessor(name: String, request: () -> androidx.work.OneTimeWorkRequest) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            name,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            request(),
        )
    }

    private fun uniqueWorkIsActive(wm: WorkManager, name: String): Boolean {
        return try {
            wm.getWorkInfosForUniqueWork(name).get().any { info ->
                info.state == WorkInfo.State.ENQUEUED ||
                    info.state == WorkInfo.State.RUNNING ||
                    info.state == WorkInfo.State.BLOCKED
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun delayUntil(time: LocalTime): Long {
        val now = ZonedDateTime.now()
        var target = now.with(time).withSecond(0).withNano(0)
        if (!target.isAfter(now)) target = target.plusDays(1)
        return Duration.between(now, target).toMillis()
    }

    companion object {
        const val HOURLY = "her-hourly"
        const val NIGHTLY = "her-nightly"
        const val BRIEFING = "her-briefing"
        const val SYNC = "her-sync"
        const val OUTBOX = "her-outbox"
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in REARM_ACTIONS) return
        val app = context.applicationContext as? HerApplication ?: return
        // Alarms and place alerts do not survive a reboot or an update, and a clock or timezone change moves when they should ring.
        val pending = goAsync()
        app.graph.io.execute {
            try {
                if (intent.action == Intent.ACTION_BOOT_COMPLETED) runCatching { app.graph.scheduler.enqueueAll() }
                runBlocking { runCatching { app.graph.reminderAlarms.rearmAll(app.graph.repo) } }
                runCatching { app.graph.focus.rearm() }
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        val REARM_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
        )
    }
}

class HerWorkerFactory(private val graphProvider: () -> AppGraph) : androidx.work.WorkerFactory() {
    override fun createWorker(
        appContext: Context,
        workerClassName: String,
        workerParameters: WorkerParameters,
    ): androidx.work.ListenableWorker? {
        return when (workerClassName) {
            HourlyWorker::class.java.name -> HourlyWorker(appContext, workerParameters)
            NightlyWorker::class.java.name -> NightlyWorker(appContext, workerParameters)
            BriefingWorker::class.java.name -> BriefingWorker(appContext, workerParameters)
            OutboxWorker::class.java.name -> OutboxWorker(appContext, workerParameters)
            else -> null
        }
    }
}

internal const val KEY_MANUAL = "manual"
internal const val WORK_CHANNEL = "her-work"
internal const val NOTIF_WORK = 41

private fun networkOnly(): Constraints =
    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

private fun networkAndBattery(): Constraints =
    Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .setRequiresBatteryNotLow(true)
        .build()
