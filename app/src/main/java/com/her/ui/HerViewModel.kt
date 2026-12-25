package com.her.ui

import com.her.reminders.syncDueReminders
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.her.HerApplication
import com.her.R
import com.her.companion.activityReply
import com.her.companion.editActivity
import com.her.companion.ActivityEdit
import com.her.data.db.CompanionRecord
import com.her.agent.runner.AgentOrchestrator
import com.her.agent.runner.Receipt
import com.her.agent.runner.Receipts
import com.her.agent.runner.TurnFailure
import com.her.agent.runner.TurnResult
import com.her.agent.runner.TurnState
import com.her.core.redactSecrets
import com.her.core.nowMillis
import com.her.data.backup.Backup
import com.her.data.remote.DOCX_TYPE
import com.her.data.remote.PdfPages
import com.her.data.remote.READ_IMAGE_SIDE
import com.her.data.remote.decodeScaled
import com.her.data.remote.jpeg
import com.her.data.remote.readDocx
import com.her.data.remote.readPages
import com.her.data.remote.readTextFile
import com.her.data.secure.LlmSettings
import com.her.domain.ChatMessage
import com.her.domain.Feeling
import com.her.domain.HerFeeling
import com.her.domain.MAX_SHARED
import com.her.domain.SharedItem
import com.her.domain.UserProfile
import com.her.domain.imageNames
import com.her.domain.sharedText
import com.her.reminders.rearmAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    /** What goes with the next message, at most [MAX_SHARED] things. */
    val pendingShare = MutableStateFlow(emptyList<SharedItem>())
    /** What she says while a file is read into text ("Reading page 2 of 5…"); null when she isn't. */
    val reading = MutableStateFlow<String?>(null)
    private val readTurn = Mutex()
    private val readJobs = mutableListOf<Job>()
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
    fun searchKey(): String = graph.secure.searchKey
    fun saveSearchKey(key: String) { graph.secure.searchKey = key }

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
                    // Imported settings that name an embedding model turn embeddings on with it.
                    settings.embeddingModel?.let { m -> graph.settings.update { it.copy(embeddingModel = m, embeddingsEnabled = true) } }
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
                    // A message stuck on the old settings, or written before any model was connected, can go now.
                    if (notice.value != null || pendingCount.value > 0) retry()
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
        // Taken now, so a second tap can't send the same files again.
        val shared = pendingShare.value.sharedText()
        val images = pendingShare.value.flatMap { it.images }
        val trimmed = text.trim().ifEmpty { if (shared == null) return else ATTACHMENT_ONLY }
        pendingShare.value = emptyList()
        val metadata = shared?.let { JSONObject().put("shared", it).apply { if (images.isNotEmpty()) put("images", org.json.JSONArray(images)) }.toString() }
        runPending {
            graph.orchestrator.enqueueUserMessage(trimmed, metadata)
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

    val sharedActivities = graph.repo.observeSharedActivities()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    internal suspend fun lastActivityReply(row: CompanionRecord) = graph.repo.activityReply(row)

    internal suspend fun changeActivity(row: CompanionRecord, edit: ActivityEdit, note: String = "") =
        viewModelScope.async(Dispatchers.IO) {
            try {
                graph.repo.editActivity(row, edit, note)
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
        }.await()

    suspend fun sharedMoments() = graph.repo.sharedMoments()

    /** Forgets one memory picked on the Memory tab, the same way as when they ask her to; [onDone] runs after. */
    fun forgetMemory(id: String, onDone: () -> Unit) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                graph.repo.forgetKnowledge(id)
                graph.repo.logActivity("memory", "Forgotten from the Memory tab: $id")
            }
            onDone()
        }
    }

    /** Into the app with no model yet: her greeting is there, and messages wait until one is connected. */
    fun skipSetup() {
        viewModelScope.launch(Dispatchers.IO) {
            graph.settings.update { it.copy(setupSkipped = true) }
            runCatching { graph.orchestrator.seedOnboardingIfNeeded() }
        }
    }

    fun dismissNotice() {
        notice.value = null
    }

    /** A tick that did not save, so Try again can save it. */
    private var failedTick: Pair<String, Boolean>? = null

    fun listItems(list: String) = graph.repo.observeList(list)

    /** Everything on the Lists tab; null until it is read. */
    val listItems: StateFlow<List<com.her.domain.GroceryItem>?> = graph.repo.observeLists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val tasks: StateFlow<List<com.her.domain.TaskItem>?> = graph.repo.observeTasks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val followUps: StateFlow<List<com.her.domain.FollowUp>?> = graph.repo.observeFollowUps()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val projects: StateFlow<List<com.her.domain.Project>> = graph.repo.observeProjects()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** A change made on the Lists tab: no message, no reply. It finishes even if they leave the tab. False when it did not save. */
    suspend fun editLists(block: suspend com.her.data.repository.HerRepository.() -> Unit): Boolean =
        viewModelScope.async(Dispatchers.IO) {
            try {
                graph.repo.block()
                graph.reminderAlarms.syncDueReminders(graph.repo)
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
                graph.reminderAlarms.syncDueReminders(graph.repo)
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
        if (!graph.settings.state.value.apiConfiguredOnce || !graph.secure.read().isConfigured) {
            // Nothing to answer with (yet, or since the saved key stopped being readable): keep the message and say
            // where to connect a model.
            viewModelScope.launch(Dispatchers.IO) {
                before()
                notice.value = TurnResult(null, failed = true, error = null, callsUsed = 0, runId = "", notice = app.getString(R.string.no_model_yet), failure = TurnFailure.BadSettings)
            }
            return
        }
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

    /**
     * They left while she was answering. The queued job waits for that answer, and gives it itself if Android closes the
     * app first; either way it reaches them as a notification.
     */
    fun finishOutside() {
        if (turnJob?.isActive == true || turnState.value !is TurnState.Idle) graph.scheduler.enqueueOutbox()
    }

    /** Words Stop took back, for the composer to put back; null once it has. */
    val withdrawn = MutableStateFlow<String?>(null)

    /**
     * Stops her. Messages she hadn't answered yet are taken back, words to the composer and files to the chip,
     * so they can be changed, and don't go out silently with the next message.
     */
    fun cancelTurn() {
        val job = turnJob?.takeIf { it.isActive }
        val answer = graph.orchestrator.stopAnswering()
        if (job == null && answer == null) return
        job?.cancel()
        viewModelScope.launch(Dispatchers.IO) {
            answer?.join()
            job?.join()
            val pending = graph.repo.pendingUserMessages()
            if (pending.isEmpty()) return@launch
            // She already answered them, and only marking them sent was cut short: leave them.
            if ((latestAssistant.value?.createdAt ?: 0L) >= pending.first().createdAt) return@launch
            val now = nowMillis()
            pending.forEach { graph.repo.saveMessage(it.copy(deletedAt = now, updatedAt = now)) }
            // The queued job may have taken them up in that moment; there is nothing left for it to answer.
            graph.orchestrator.stopAnswering()
            val files = pending.mapNotNull { message ->
                message.metadataJson?.let { runCatching { JSONObject(it).optString("shared") }.getOrNull() }?.takeIf { it.isNotEmpty() }
                    ?.let { SharedItem(null, it, message.imageNames()) }
            }
            if (files.isNotEmpty()) pendingShare.value = (pendingShare.value + files).take(MAX_SHARED)
            withdrawn.value = pending.map { it.content }.filter { it != ATTACHMENT_ONLY }.joinToString("\n\n")
        }
    }

    /** Their emoji on a message of hers, or null to take it back. Saved even if they close the app right after. */
    fun react(messageId: String, reaction: com.her.feelings.Reaction?) {
        viewModelScope.launch(Dispatchers.IO) {
            withContext(kotlinx.coroutines.NonCancellable) { com.her.feelings.react(graph.repo, graph.settings, messageId, reaction) }
        }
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

    /** Text from another app, kept for the next message. */
    fun consumeShare(shared: String) {
        if (pendingShare.value.size < MAX_SHARED) pendingShare.value += SharedItem(null, shared) else sayFull()
    }

    private fun sayFull() {
        notice.value = TurnResult(null, failed = true, error = null, callsUsed = 0, runId = "", notice = app.getString(R.string.attach_limit, MAX_SHARED))
    }

    fun removeShared(index: Int) {
        val gone = pendingShare.value.getOrNull(index) ?: return
        pendingShare.value = pendingShare.value.filterIndexed { i, _ -> i != index }
        viewModelScope.launch(Dispatchers.IO) { graph.attachments.delete(gone.images) }
    }

    /**
     * Turns files into text for the next message, one after another and up to [MAX_SHARED] in all. A photo is kept too, until she has answered it.
     * One that fails is named in the notice card and the rest still go. [type] is for a share, whose app names it.
     */
    fun attach(uris: List<Uri>, type: String? = null) {
        if (uris.isEmpty()) return
        reading.value = app.getString(R.string.reading_file)
        readJobs.removeAll { it.isCompleted }
        readJobs += viewModelScope.launch {
            readTurn.withLock {
                val fits = uris.take(MAX_SHARED - pendingShare.value.size)
                val problems = linkedSetOf<String>()
                if (fits.size < uris.size) problems += app.getString(R.string.attach_limit, MAX_SHARED)
                try {
                    for ((i, uri) in fits.withIndex()) {
                        val which = if (fits.size > 1) app.getString(R.string.reading_count, i + 1, fits.size) + " " else ""
                        val name = withContext(Dispatchers.IO) { fileName(uri) }
                        try {
                            pendingShare.value += withContext(Dispatchers.IO) { readFile(uri, name, type) { reading.value = which + it } }
                        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                            throw e
                        } catch (e: Unreadable) {
                            problems += listOfNotNull(name, app.getString(e.res)).joinToString(": ")
                        } catch (e: com.her.data.remote.ImageUnsupportedException) {
                            problems += app.getString(R.string.image_unsupported)
                        } catch (e: Exception) {
                            // No credit or no connection: the rest would fail the same way.
                            val why = AgentOrchestrator.failureOf(e).let { if (persianUi()) it.persian else it.english }
                            problems += listOfNotNull(name, "$why ${app.getString(R.string.image_share_again)}").joinToString(": ")
                            break
                        }
                    }
                } finally {
                    reading.value = null
                }
                if (problems.isNotEmpty()) {
                    notice.value = TurnResult(null, failed = true, error = null, callsUsed = 0, runId = "", notice = problems.joinToString("\n"))
                }
            }
        }
    }

    fun attachmentFile(name: String) = graph.attachments.file(name)

    /** Stops reading; what was already read stays. */
    fun cancelReading() = readJobs.forEach { it.cancel() }

    private fun fileName(uri: Uri): String? = runCatching {
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()

    /** Images and PDF pages are read by the chat model, text and Word files on the phone. A photo is also kept to send. */
    private suspend fun readFile(uri: Uri, name: String?, sharedType: String?, onStep: (String) -> Unit): SharedItem {
        // Another app could share a path inside Her's own storage; a real share is always content://.
        if (uri.scheme != "content") throw Unreadable(R.string.file_unreadable)
        val type = sharedType ?: app.contentResolver.getType(uri).orEmpty()
        if (type.startsWith("image/")) {
            onStep(app.getString(R.string.reading_image))
            val jpeg = runCatching { decodeScaled(app, uri, READ_IMAGE_SIDE).jpeg() }.getOrElse { throw Unreadable(R.string.image_unreadable) }
            val text = graph.imageReader.read(jpeg)
            return SharedItem(name, text, listOf(graph.attachments.save(jpeg)))
        }
        return SharedItem(name, when {
            type == "application/pdf" -> {
                onStep(app.getString(R.string.reading_pdf))
                val pdf = runCatching { PdfPages(app, uri) }.getOrElse { throw Unreadable(R.string.pdf_unreadable) }
                pdf.use {
                    if (pdf.count == 0) throw Unreadable(R.string.pdf_unreadable)
                    readPages(pdf.count, { page, of -> onStep(app.getString(R.string.reading_pdf_page, page, of)) }) { i ->
                        graph.imageReader.read(runCatching { pdf.render(i, READ_IMAGE_SIDE).jpeg() }.getOrElse { throw Unreadable(R.string.pdf_unreadable) }, photo = false)
                    }
                }
            }
            type == DOCX_TYPE || type.startsWith("text/") || type == "application/json" -> {
                onStep(app.getString(R.string.reading_file))
                runCatching { app.contentResolver.openInputStream(uri)!!.use { if (type == DOCX_TYPE) readDocx(it) else readTextFile(it) } }
                    .getOrNull()?.ifBlank { null } ?: throw Unreadable(R.string.file_unreadable)
            }
            else -> throw Unreadable(R.string.file_unreadable)
        })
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

    /** Keeps the file they just picked for automatic backup, and saves there at once so they can see it works. */
    fun startAutoBackup(uri: Uri) = backupJob {
        withContext(Dispatchers.IO) {
            try {
                app.contentResolver.takePersistableUriPermission(uri, AUTO_BACKUP_ACCESS)
            } catch (e: SecurityException) {
                error(app.getString(R.string.auto_backup_refused))
            }
            graph.settings.update { it.copy(autoBackupUri = uri.toString(), autoBackupAt = 0L, autoBackupBytes = 0L, autoBackupProblem = null) }
            Backup.auto(app, graph.db, graph.settings, nowMillis())
        }
    }

    /** The copy they have stays where it is. */
    fun stopAutoBackup() {
        val uri = Uri.parse(graph.settings.read().autoBackupUri)
        graph.settings.update { it.copy(autoBackupUri = "", autoBackupAt = 0L, autoBackupBytes = 0L, autoBackupProblem = null) }
        runCatching { app.contentResolver.releasePersistableUriPermission(uri, AUTO_BACKUP_ACCESS) }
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

private const val AUTO_BACKUP_ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

/** No date: automatic backup keeps saving over this one file. */
const val AUTO_BACKUP_FILE = "her-backup.zip"

fun backupFileName(): String = "her-backup-${LocalDate.now()}.zip"

/** Zip types file pickers report; some label a zip as plain bytes. */
val BACKUP_TYPES = arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")

/** What she can read when it is attached. */
val ATTACH_TYPES = arrayOf("image/*", "application/pdf", "text/*", "application/json", DOCX_TYPE)

/** The text of a message that is only files: the model reads the files, so it needs no words. */
private const val ATTACHMENT_ONLY = "📎"
