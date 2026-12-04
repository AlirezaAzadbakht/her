package com.her.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.her.HerApplication
import com.her.R
import com.her.agent.runner.AgentOrchestrator
import com.her.agent.runner.Receipt
import com.her.agent.runner.Receipts
import com.her.agent.runner.TurnResult
import com.her.agent.runner.TurnState
import com.her.core.redactSecrets
import com.her.core.nowMillis
import com.her.data.backup.Backup
import com.her.data.remote.PdfPages
import com.her.data.remote.READ_IMAGE_SIDE
import com.her.data.remote.decodeScaled
import com.her.data.remote.readPages
import com.her.data.secure.LlmSettings
import com.her.domain.ChatMessage
import com.her.domain.Feeling
import com.her.domain.HerFeeling
import com.her.domain.UserProfile
import com.her.reminders.rearmAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import org.json.JSONObject

class HerViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application
    private val graph = (application as HerApplication).graph

    val latestAssistant: StateFlow<ChatMessage?> = graph.repo.observeLatestAssistant()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val profile: StateFlow<UserProfile?> = graph.repo.observeProfile()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val feeling: StateFlow<HerFeeling?> = graph.repo.observeFeeling()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val feelingBlend: StateFlow<List<Pair<Feeling, Double>>> = graph.repo.observeEmotionalBlend()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val persona: StateFlow<List<com.her.data.db.PersonaTrait>> = graph.repo.observePersona()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val pendingCount: StateFlow<Int> = graph.repo.observePendingCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
    val online: StateFlow<Boolean> = graph.connectivity.online
    val turnState: StateFlow<TurnState> = graph.orchestrator.turnState
    val settings = graph.settings.state

    /** True while App lock covers her; MainActivity sets it again each time she leaves the screen. */
    val locked = MutableStateFlow(graph.settings.read().appLock)
    fun lock() { if (graph.settings.read().appLock) locked.value = true }
    fun unlock() { locked.value = false }
    val sqlBrowser = graph.sqlBrowser
    val memoryState = com.her.ui.memory.MemoryScreenState()

    val notice = MutableStateFlow<TurnResult?>(null)
    val connectionMessage = MutableStateFlow<String?>(null)
    /** Whether the last Save & test reached the model; screens read this, not the wording of the message. */
    val connectionOk = MutableStateFlow(false)
    val connectionDetail = MutableStateFlow<String?>(null)
    val checkingConnection = MutableStateFlow(false)
    val backupBusy = MutableStateFlow(false)
    val backupMessage = MutableStateFlow<String?>(null)
    val pendingShare = MutableStateFlow<String?>(null)
    /** What she says while a shared image or PDF is read into text ("Reading page 2 of 5…"); null when she isn't. */
    val reading = MutableStateFlow<String?>(null)
    private var turnJob: Job? = null
    private var backupJob: Job? = null

    val activity = graph.repo.observeActivity().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val debugEvents = graph.repo.observeDebug().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val runs = graph.repo.observeRuns().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val usage = graph.repo.observeUsageToday().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        // Where they are now, for the morning forecast; a no-op while weather is off.
        viewModelScope.launch(Dispatchers.IO) { runCatching { graph.location.weatherPoint(fresh = true) } }
        viewModelScope.launch {
            graph.connectivity.online.collect { on ->
                if (!on) return@collect
                val result = withContext(Dispatchers.IO) { graph.orchestrator.processOutbox() }
                showOutcome(result)
            }
        }
    }

    /** A later success clears the notice, so it never outlives the message it was about. */
    private fun showOutcome(result: TurnResult?) {
        notice.value = result?.takeIf { it.failed }
    }

    fun saveUserName(name: String) {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val current = graph.repo.getProfile()
                graph.repo.saveProfile(
                    current.copy(userName = trimmed, updatedAt = nowMillis(), version = current.version + 1),
                )
            }
        }
    }

    fun saveAssistantName(name: String) {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val current = graph.repo.getProfile()
                graph.repo.saveProfile(
                    current.copy(assistantName = trimmed, updatedAt = nowMillis(), version = current.version + 1),
                )
            }
        }
    }

    fun llmSettings(): LlmSettings = graph.secure.read()

    /** The app's own language, which follows the phone (or the per-app choice on Android 13+). */
    private fun persianUi(): Boolean = app.resources.configuration.locales[0].language == "fa"

    fun saveAndTest(settings: LlmSettings) {
        if (checkingConnection.value) return
        checkingConnection.value = true
        connectionOk.value = false
        connectionMessage.value = app.getString(R.string.checking)
        connectionDetail.value = null
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    graph.secure.write(settings)
                    graph.llm.ping(graph.secure.read())
                }
            }
            result.fold(
                onSuccess = {
                    graph.settings.update { s -> s.copy(apiConfiguredOnce = true) }
                    runCatching {
                        withContext(Dispatchers.IO) { graph.orchestrator.seedOnboardingIfNeeded() }
                    }
                    connectionMessage.value = app.getString(R.string.connected)
                    connectionOk.value = true
                    // A message stuck on the old settings can go now.
                    if (notice.value != null) retry()
                },
                onFailure = {
                    connectionMessage.value = AgentOrchestrator.failureOf(it).let { f -> if (persianUi()) f.persian else f.english }
                    connectionDetail.value = redactSecrets(it.message ?: it::class.java.simpleName)
                },
            )
            checkingConnection.value = false
        }
    }

    fun send(text: String) {
        val trimmed = text.trim()
        if (trimmed.isBlank()) return
        runPending {
            graph.orchestrator.enqueueUserMessage(
                trimmed,
                pendingShare.value?.let { JSONObject().put("shared", it).toString() },
            )
            pendingShare.value = null
        }
    }

    /** Sends whatever a failed turn left waiting. */
    fun retry() {
        val tick = failedTick
        failedTick = null
        // Only while its own notice is up: a failed tick retries alone, no turn is cancelled or sent.
        if (tick != null && notice.value?.notice == app.getString(R.string.list_save_failed)) {
            notice.value = null
            setListItemDone(tick.first, tick.second)
            return
        }
        runPending {}
    }

    /** A tick that did not save, so Try again can save it. */
    private var failedTick: Pair<String, Boolean>? = null

    fun listItems(list: String) = graph.repo.observeList(list)

    /** Everything on the Lists tab; null until it is read. */
    val listItems: StateFlow<List<com.her.domain.GroceryItem>?> = graph.repo.observeLists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val tasks: StateFlow<List<com.her.domain.TaskItem>?> = graph.repo.observeTasks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** A change made on the Lists tab: no message, no reply. It finishes even if they leave the tab. False when it did not save. */
    suspend fun editLists(block: suspend com.her.data.repository.HerRepository.() -> Unit): Boolean =
        viewModelScope.async(Dispatchers.IO) {
            try {
                graph.repo.block()
                true
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                graph.repo.logActivity("lists", "Save failed: ${redactSecrets(e.message.orEmpty())}")
                false
            }
        }.await()

    /** A checkbox tap is saved on its own: no message, no reply. On failure the box shows what was saved before. */
    fun setListItemDone(id: String, done: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                graph.repo.setListItemDone(id, done)
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                failedTick = id to done
                notice.value = TurnResult(null, failed = true, error = redactSecrets(e.message ?: "save failed"), callsUsed = 0, runId = "", notice = app.getString(R.string.list_save_failed))
            }
        }
    }

    private fun runPending(before: suspend () -> Unit) {
        notice.value = null
        turnJob?.cancel()
        turnJob = viewModelScope.launch {
            withContext(Dispatchers.IO) {
                before()
                if (graph.connectivity.online.value) {
                    showOutcome(graph.orchestrator.processOutbox())
                } else {
                    graph.scheduler.enqueueOutbox()
                }
            }
        }
    }

    fun cancelTurn() {
        turnJob?.cancel()
    }

    fun undoReceipts(messageId: String, receipts: List<Receipt>) {
        val targets = receipts.filter { it.undoable && !it.undone }
        if (targets.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            var complete = true
            val reversed = targets.filter { receipt ->
                if (receipt.entityType == Receipts.LISTS) {
                    // A partial list undo still counts as done: what was left had changed since, and trying again cannot help.
                    val all = runCatching { graph.tools.undoList(receipt.undo) }
                    complete = complete && all.getOrDefault(false)
                    all.isSuccess
                } else {
                    runCatching { graph.tools.undo(receipt.entityType, receipt.entityId) }.getOrDefault(false).also { complete = complete && it }
                }
            }
            if (!complete) {
                notice.value = TurnResult(
                    assistantText = null,
                    failed = true,
                    error = null,
                    callsUsed = 0,
                    runId = "",
                    notice = app.getString(R.string.undo_failed),
                )
            }
            if (reversed.isEmpty()) return@launch
            graph.repo.getMessage(messageId)?.let { message ->
                graph.repo.saveMessage(
                    message.copy(
                        metadataJson = Receipts.markUndone(message.metadataJson, reversed),
                        updatedAt = nowMillis(),
                        version = message.version + 1,
                    ),
                )
            }
        }
    }

    fun consumeShare(shared: String) {
        pendingShare.value = shared
    }

    /** Reads a shared image into text with the chat model; only the text is kept, as a share for the next message. */
    fun consumeSharedImage(uri: Uri) = readShared(app.getString(R.string.reading_image)) {
        val bitmap = runCatching { decodeScaled(app, uri, READ_IMAGE_SIDE) }.getOrElse { throw Unreadable(R.string.image_unreadable) }
        graph.imageReader.read(bitmap)
    }

    /** Reads a shared PDF page by page, each page like an image; only the text is kept. */
    fun consumeSharedPdf(uri: Uri) = readShared(app.getString(R.string.reading_pdf)) {
        val pdf = runCatching { PdfPages(app, uri) }.getOrElse { throw Unreadable(R.string.pdf_unreadable) }
        pdf.use {
            if (pdf.count == 0) throw Unreadable(R.string.pdf_unreadable)
            readPages(pdf.count, { page, of -> reading.value = app.getString(R.string.reading_pdf_page, page, of) }) { i ->
                graph.imageReader.read(runCatching { pdf.render(i, READ_IMAGE_SIDE) }.getOrElse { throw Unreadable(R.string.pdf_unreadable) }, photo = false)
            }
        }
    }

    /** Turns a shared file into text off the main thread, showing [label] meanwhile. A failure becomes the notice card. */
    private fun readShared(label: String, read: suspend () -> String) {
        reading.value = label
        viewModelScope.launch(Dispatchers.IO) {
            val failure: String? = try {
                pendingShare.value = read()
                null
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Unreadable) {
                app.getString(e.res)
            } catch (e: com.her.data.remote.ImageUnsupportedException) {
                app.getString(R.string.image_unsupported)
            } catch (e: Exception) {
                val why = AgentOrchestrator.failureOf(e).let { if (app.resources.configuration.locales[0].language == "fa") it.persian else it.english }
                "$why ${app.getString(R.string.image_share_again)}"
            } finally {
                reading.value = null
            }
            if (failure != null) notice.value = TurnResult(null, failed = true, error = null, callsUsed = 0, runId = "", notice = failure)
        }
    }

    /** The shared file itself would not open; [res] says so. */
    private class Unreadable(val res: Int) : Exception()

    fun updateSettings(transform: (com.her.data.secure.AppSettings) -> com.her.data.secure.AppSettings) {
        val before = graph.settings.read()
        graph.settings.update(transform)
        val after = graph.settings.read()
        if (before.quietHours != after.quietHours) {
            viewModelScope.launch(Dispatchers.IO) { graph.scheduler.enqueueAll() }
        }
        if (before.placeRemindersEnabled != after.placeRemindersEnabled || (!before.weatherEnabled && after.weatherEnabled)) rearmReminders()
        if (before.appLock != after.appLock) viewModelScope.launch(Dispatchers.IO) { com.her.widget.Widgets.refreshAll(app) }
    }

    /**
     * Adds or removes place alerts after the setting, a location permission, or the location switch changed.
     * Also saves where they are for the forecast, so the morning note knows without background location.
     */
    fun rearmReminders() {
        viewModelScope.launch(Dispatchers.IO) { runCatching { graph.reminderAlarms.rearmAll(graph.repo) } }
        viewModelScope.launch(Dispatchers.IO) { runCatching { graph.location.weatherPoint(fresh = true) } }
    }

    fun runHourly() = graph.scheduler.runHourlyNow()
    fun runNightly() = graph.scheduler.runNightlyNow()
    fun runBriefing() {
        // "Run it now" means again: today's note already being written doesn't stop it.
        graph.settings.update { it.copy(lastBriefingDate = "") }
        graph.scheduler.runBriefingNow()
    }
    fun saveBackup(uri: Uri) = backupJob {
        withContext(Dispatchers.IO) {
            val out = app.contentResolver.openOutputStream(uri) ?: error(app.getString(R.string.file_open_failed))
            out.use { Backup.write(app, graph.db, graph.settings.read(), it) }
        }
        backupMessage.value = app.getString(R.string.backup_saved)
    }

    fun shareBackup() = backupJob {
        val file = withContext(Dispatchers.IO) {
            val dir = File(app.cacheDir, "backup").apply { deleteRecursively(); mkdirs() }
            File(dir, backupFileName()).also { f -> f.outputStream().use { Backup.write(app, graph.db, graph.settings.read(), it) } }
        }
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("application/zip")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        app.startActivity(Intent.createChooser(send, app.getString(R.string.share_backup)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Hands a Markdown file of what she knows to another app, for reading rather than restoring. */
    fun shareReadable() = backupJob {
        val file = withContext(Dispatchers.IO) {
            val dir = File(app.cacheDir, "backup").apply { deleteRecursively(); mkdirs() }
            File(dir, "her-${LocalDate.now()}.md").also { it.writeText(com.her.data.backup.ReadableExport.markdown(graph.repo)) }
        }
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/markdown")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        app.startActivity(Intent.createChooser(send, app.getString(R.string.share_readable)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Replaces everything on this phone with the backup, then restarts the app to open it. */
    fun importBackup(uri: Uri) = backupJob {
        withContext(Dispatchers.IO) {
            val input = app.contentResolver.openInputStream(uri) ?: error(app.getString(R.string.file_open_failed))
            input.use { Backup.stage(app, it) }
        }
        Backup.restart(app)
    }

    private fun backupJob(block: suspend () -> Unit) {
        if (backupJob?.isActive == true) return
        backupJob = viewModelScope.launch {
            backupBusy.value = true
            backupMessage.value = null
            try {
                block()
            } catch (e: Exception) {
                backupMessage.value = e.message ?: app.getString(R.string.backup_failed)
            } finally {
                backupBusy.value = false
            }
        }
    }
}

fun backupFileName(): String = "her-backup-${LocalDate.now()}.zip"

/** Zip types file pickers report; some label a zip as plain bytes. */
val BACKUP_TYPES = arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")
