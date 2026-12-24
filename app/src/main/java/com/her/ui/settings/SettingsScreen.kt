package com.her.ui.settings

import android.app.AlarmManager
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.her.BuildConfig
import com.her.R
import com.her.core.QuietHours
import com.her.data.backup.AutoBackupProblem
import com.her.data.secure.AppSettings
import com.her.data.secure.LlmSettings
import com.her.ui.AUTO_BACKUP_FILE
import com.her.ui.BACKUP_TYPES
import com.her.ui.HerViewModel
import com.her.ui.backupFileName
import com.her.ui.components.HerButton
import com.her.ui.components.HerButtonTone
import com.her.ui.components.HerSwitch
import com.her.ui.components.HerTextField
import com.her.ui.components.NoteWithDetails
import com.her.ui.components.RowDivider
import com.her.ui.components.SectionCard
import com.her.ui.onboarding.Disclosure
import com.her.ui.onboarding.HerCloudConnect
import com.her.ui.onboarding.rememberCalendarPermissionRequester
import com.her.ui.theme.ControlShape
import com.her.ui.theme.HerMotion
import com.her.ui.theme.rememberEntrance
import com.her.ui.theme.rememberHerHaptics
import com.her.ui.theme.rise
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToLong
import kotlinx.coroutines.delay

private const val GITHUB_URL = "https://github.com/AlirezaAzadbakht/her"
private const val ORBS_URL = "https://github.com/Jakubantalik/Libraries.dev/tree/main/packages/thinking-orbs"


// Sections rise in on first open; after this window they stay put when scrolled back into view.
private const val IntroWindowMs = 1400L

private enum class QuietEdge { Start, End }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(vm: HerViewModel) {
    val app by vm.settings.collectAsState()
    val usage by vm.usage.collectAsState()
    val activity by vm.activity.collectAsState()
    val debug by vm.debugEvents.collectAsState()
    val runs by vm.runs.collectAsState()
    val connection by vm.connectionMessage.collectAsState()
    val connectionOk by vm.connectionOk.collectAsState()
    val connectionDetail by vm.connectionDetail.collectAsState()
    val checking by vm.checkingConnection.collectAsState()
    val backupBusy by vm.backupBusy.collectAsState()
    val backupMessage by vm.backupMessage.collectAsState()
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberHerHaptics()
    val saveBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        uri?.let(vm::saveBackup)
    }
    val pickAutoBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        uri?.let(vm::startAutoBackup)
    }
    var importing by remember { mutableStateOf<Uri?>(null) }
    val pickBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { importing = it }

    val llm = remember { vm.llmSettings() }
    var base by rememberSaveable { mutableStateOf(llm.baseUrl) }
    var key by remember { mutableStateOf(llm.apiKey) }
    var model by rememberSaveable { mutableStateOf(llm.model) }
    var searchUrl by rememberSaveable { mutableStateOf(app.webSearchEndpoint) }
    var searchKey by remember { mutableStateOf(vm.searchKey()) }
    var embeddingModel by rememberSaveable { mutableStateOf(com.her.data.secure.embeddingModelFor(llm.baseUrl, app.embeddingModel)) }
    var backgroundModel by rememberSaveable { mutableStateOf(app.backgroundModel) }
    var backgroundCap by rememberSaveable { mutableStateOf(app.backgroundTokenCap.takeIf { it > 0 }?.toString().orEmpty()) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var endpointOpen by rememberSaveable { mutableStateOf(false) }
    var logsOpen by remember { mutableStateOf<String?>(null) }
    var editingQuiet by remember { mutableStateOf<QuietEdge?>(null) }
    var lockNeedsScreenLock by remember { mutableStateOf(false) }

    var testedHere by remember { mutableStateOf(false) }
    var connectedCheck by remember { mutableStateOf(false) }
    var keyShake by remember { mutableIntStateOf(0) }
    LaunchedEffect(checking) {
        if (checking) {
            connectedCheck = false
            return@LaunchedEffect
        }
        if (!testedHere) return@LaunchedEffect
        testedHere = false
        if (vm.connectionOk.value) {
            haptics.confirm()
            connectedCheck = true
            delay(1600)
            connectedCheck = false
        } else {
            haptics.reject()
            keyShake += 1
        }
    }

    var calendarBlocked by remember { mutableStateOf(false) }
    var contactsBlocked by remember { mutableStateOf(false) }
    val requestCalendar = rememberCalendarPermissionRequester(onBlocked = { calendarBlocked = true }) {
        vm.updateSettings { it.copy(calendarEnabled = true) }
    }
    val requestContacts = com.her.ui.onboarding.rememberContactsPermissionRequester(onBlocked = { contactsBlocked = true }) {
        vm.updateSettings { it.copy(contactsEnabled = true) }
    }
    val context = LocalContext.current
    var locationBlocked by remember { mutableStateOf(false) }
    var placeState by remember { mutableStateOf(placeReminderState(context)) }
    val onLocationAnswer = { placeState = placeReminderState(context); vm.rearmReminders() }
    val requestLocation = com.her.ui.onboarding.rememberLocationPermissionRequester(onBlocked = { locationBlocked = true }, onDone = onLocationAnswer)
    val requestAlwaysLocation = com.her.ui.onboarding.rememberLocationPermissionRequester(background = true, onDone = onLocationAnswer)
    val lifecycleOwner = LocalLifecycleOwner.current
    var unrestrictedBattery by remember {
        mutableStateOf(isIgnoringBatteryOptimizations(context))
    }
    var exactReminders by remember { mutableStateOf(canScheduleExactAlarms(context)) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                unrestrictedBattery = isIgnoringBatteryOptimizations(context)
                exactReminders = canScheduleExactAlarms(context)
                placeState = placeReminderState(context)
                vm.rearmReminders()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var intro by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        delay(IntroWindowMs)
        intro = false
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        item(key = "title") {
            Text(
                stringResource(R.string.settings),
                style = MaterialTheme.typography.headlineMedium,
                color = scheme.onBackground,
                modifier = Modifier.animateItem().introRise(0, intro).semantics { heading() },
            )
        }
        item(key = "mind") {
            SectionCard(stringResource(R.string.her_mind), Modifier.animateItem().introRise(1, intro), stringResource(R.string.her_mind_desc)) {
                if (model.isNotBlank()) Hint(stringResource(if (connectedCheck) R.string.connected_model else R.string.using_model, model))
                HerCloudConnect(checking = checking) { found ->
                    if (found.baseUrl.isNotBlank()) base = found.baseUrl
                    if (found.apiKey.isNotBlank()) key = found.apiKey
                    if (found.model.isNotBlank()) model = found.model
                    if (found.isConfigured) {
                        embeddingModel = found.embeddingModel ?: com.her.data.secure.embeddingModelFor(found.baseUrl, app.embeddingModel)
                        testedHere = true
                        vm.saveAndTest(found)
                    } else {
                        endpointOpen = true
                    }
                }
                val failedCheck = !checking && !connectedCheck && connection != null && !connectionOk
                // A failed check opens it, so the fields that need fixing are in view.
                Disclosure(stringResource(R.string.endpoint_details), open = endpointOpen || failedCheck, onToggle = { endpointOpen = !endpointOpen }) {
                    HerTextField(stringResource(R.string.base_url), base, shakeTrigger = keyShake) { base = it }
                    HerTextField(stringResource(R.string.api_key), key, secret = true, shakeTrigger = keyShake) { key = it }
                    HerTextField(stringResource(R.string.model), model, shakeTrigger = keyShake) { model = it }
                    Spacer(Modifier.height(8.dp))
                    HerButton(
                        stringResource(R.string.save_and_test),
                        onClick = {
                            testedHere = true
                            vm.saveAndTest(LlmSettings(base, key, model))
                        },
                        loading = checking,
                        loadingText = stringResource(R.string.checking),
                        success = connectedCheck,
                    )
                }
                AnimatedVisibility(
                    visible = !checking && !connectedCheck && connection != null,
                    enter = expandVertically(HerMotion.enter()) + fadeIn(HerMotion.enter()),
                    exit = shrinkVertically(HerMotion.exit()) + fadeOut(HerMotion.exit()),
                ) {
                    NoteWithDetails(connection.orEmpty(), connectionDetail, Modifier.padding(top = 6.dp))
                }
            }
        }
        item(key = "connections") {
            SectionCard(stringResource(R.string.what_she_can_use), Modifier.animateItem().introRise(2, intro), stringResource(R.string.what_she_can_use_desc)) {
                ToggleRow(stringResource(R.string.calendar_access), app.calendarEnabled) {
                    if (app.calendarEnabled) {
                        vm.updateSettings { it.copy(calendarEnabled = false) }
                    } else {
                        requestCalendar()
                    }
                }
                if (calendarBlocked && !app.calendarEnabled) BlockedPermission(stringResource(R.string.calendar))
                RowDivider()
                ToggleRow(
                    stringResource(R.string.contacts_access),
                    app.contactsEnabled,
                    description = stringResource(R.string.contacts_access_hint),
                ) {
                    if (app.contactsEnabled) {
                        vm.updateSettings { it.copy(contactsEnabled = false) }
                    } else {
                        requestContacts()
                    }
                }
                if (contactsBlocked && !app.contactsEnabled) BlockedPermission(stringResource(R.string.contacts))
                RowDivider()
                ToggleRow(
                    stringResource(R.string.place_reminders),
                    app.placeRemindersEnabled,
                    description = stringResource(R.string.place_reminders_hint),
                ) {
                    vm.updateSettings { it.copy(placeRemindersEnabled = !it.placeRemindersEnabled) }
                    if (!app.placeRemindersEnabled && placeState == PlaceState.NO_PERMISSION) requestLocation()
                }
                if (app.placeRemindersEnabled) when (placeState) {
                    PlaceState.NO_PERMISSION -> if (locationBlocked) BlockedPermission(stringResource(R.string.location)) else {
                        Hint(stringResource(R.string.place_needs_location))
                        Spacer(Modifier.height(6.dp))
                        HerButton(stringResource(R.string.allow_location), tone = HerButtonTone.Quiet, onClick = requestLocation)
                    }
                    PlaceState.NOT_ALWAYS -> {
                        Hint(stringResource(R.string.place_needs_always))
                        Spacer(Modifier.height(6.dp))
                        HerButton(stringResource(R.string.allow_location_always), tone = HerButtonTone.Quiet, onClick = requestAlwaysLocation)
                    }
                    PlaceState.LOCATION_OFF -> Hint(stringResource(R.string.place_location_off))
                    PlaceState.READY -> Unit
                }
                RowDivider()
                ToggleRow(
                    stringResource(R.string.weather),
                    app.weatherEnabled,
                    description = stringResource(R.string.weather_hint),
                ) {
                    vm.updateSettings { it.copy(weatherEnabled = !it.weatherEnabled) }
                    if (!app.weatherEnabled && placeState == PlaceState.NO_PERMISSION) requestLocation()
                }
                // Without location the forecast can't know where they are: say so, as place reminders do.
                if (app.weatherEnabled && placeState == PlaceState.NO_PERMISSION) {
                    if (locationBlocked) BlockedPermission(stringResource(R.string.location)) else {
                        Hint(stringResource(R.string.weather_needs_location))
                        Spacer(Modifier.height(6.dp))
                        HerButton(stringResource(R.string.allow_location), tone = HerButtonTone.Quiet, onClick = requestLocation)
                    }
                }
                RowDivider()
                ToggleRow(
                    stringResource(R.string.web_search),
                    app.webSearchEnabled,
                    description = stringResource(R.string.web_search_hint),
                ) { vm.updateSettings { it.copy(webSearchEnabled = !it.webSearchEnabled) } }
                AnimatedVisibility(
                    visible = app.webSearchEnabled,
                    enter = expandVertically(HerMotion.enter()) + fadeIn(HerMotion.enter()),
                    exit = shrinkVertically(HerMotion.exit()) + fadeOut(HerMotion.exit()),
                ) {
                    Column(Modifier.padding(top = 8.dp)) {
                        HerTextField(stringResource(R.string.search_endpoint), searchUrl) {
                            searchUrl = it
                            vm.updateSettings { s -> s.copy(webSearchEndpoint = it) }
                        }
                        HerTextField(stringResource(R.string.search_api_key), searchKey, secret = true) {
                            searchKey = it
                            vm.saveSearchKey(it)
                        }
                    }
                }
                RowDivider()
                ToggleRow(
                    stringResource(R.string.embeddings),
                    app.embeddingsEnabled,
                    description = stringResource(R.string.embeddings_hint),
                ) { vm.updateSettings { it.copy(embeddingsEnabled = !it.embeddingsEnabled) } }
                AnimatedVisibility(
                    visible = app.embeddingsEnabled,
                    enter = expandVertically(HerMotion.enter()) + fadeIn(HerMotion.enter()),
                    exit = shrinkVertically(HerMotion.exit()) + fadeOut(HerMotion.exit()),
                ) {
                    Column(Modifier.padding(top = 8.dp)) {
                        HerTextField(stringResource(R.string.embedding_model), embeddingModel) {
                            embeddingModel = it
                            vm.updateSettings { s -> s.copy(embeddingModel = it) }
                        }
                        Hint(stringResource(R.string.embedding_model_hint))
                    }
                }
            }
        }
        item(key = "quiet") {
            SectionCard(stringResource(R.string.quiet_and_reminders), Modifier.animateItem().introRise(3, intro), stringResource(R.string.quiet_and_reminders_desc)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TimeChip(stringResource(R.string.quiet_from_chip), app.quietHours.startMinutes, Modifier.weight(1f)) { editingQuiet = QuietEdge.Start }
                    TimeChip(stringResource(R.string.quiet_until_chip), app.quietHours.endMinutes, Modifier.weight(1f)) { editingQuiet = QuietEdge.End }
                }
                ToggleRow(stringResource(R.string.starts_conversations), app.initiativeEnabled, description = stringResource(R.string.starts_conversations_hint)) {
                    vm.updateSettings { it.copy(initiativeEnabled = !it.initiativeEnabled) }
                }
                RowDivider()
                ToggleRow(stringResource(R.string.hourly_in_quiet), app.hourlyDuringQuietHours) {
                    vm.updateSettings { it.copy(hourlyDuringQuietHours = !it.hourlyDuringQuietHours) }
                }
                RowDivider(Modifier.padding(bottom = 6.dp))
                if (unrestrictedBattery) {
                    Hint(stringResource(R.string.background_unrestricted))
                } else {
                    Hint(stringResource(R.string.background_needed))
                    HerButton(
                        stringResource(R.string.allow_background),
                        tone = HerButtonTone.Quiet,
                        onClick = {
                            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                                .setData(Uri.parse("package:${context.packageName}"))
                            runCatching { context.startActivity(intent) }
                        },
                    )
                }
                if (!exactReminders && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Hint(stringResource(R.string.exact_alarms_hint), Modifier.padding(top = 10.dp))
                    Spacer(Modifier.height(6.dp))
                    HerButton(
                        stringResource(R.string.allow_exact_alarms),
                        tone = HerButtonTone.Quiet,
                        onClick = {
                            val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                                .setData(Uri.parse("package:${context.packageName}"))
                            runCatching { context.startActivity(intent) }
                        },
                    )
                }
            }
        }
        item(key = "tabs") {
            SectionCard(stringResource(R.string.tabs_section), Modifier.animateItem().introRise(4, intro), stringResource(R.string.tabs_section_desc)) {
                ToggleRow(stringResource(R.string.lists_tab), app.listsTabEnabled) {
                    vm.updateSettings { it.copy(listsTabEnabled = !it.listsTabEnabled) }
                }
                RowDivider()
                ToggleRow(stringResource(R.string.memory_navigator), app.memoryTabEnabled) {
                    vm.updateSettings { it.copy(memoryTabEnabled = !it.memoryTabEnabled) }
                }
            }
        }
        item(key = "privacy") {
            SectionCard(stringResource(R.string.privacy), Modifier.animateItem().introRise(4, intro), stringResource(R.string.privacy_desc)) {
                ToggleRow(
                    stringResource(R.string.app_lock),
                    app.appLock,
                    description = stringResource(if (lockNeedsScreenLock) R.string.app_lock_needs_screen_lock else R.string.app_lock_hint),
                ) {
                    // Turning it on needs a screen lock to check against; turning it off never does.
                    if (app.appLock || context.getSystemService(KeyguardManager::class.java).isDeviceSecure) {
                        lockNeedsScreenLock = false
                        vm.updateSettings { it.copy(appLock = !it.appLock) }
                    } else {
                        lockNeedsScreenLock = true
                    }
                }
                if (lockNeedsScreenLock) {
                    HerButton(
                        stringResource(R.string.set_screen_lock),
                        tone = HerButtonTone.Quiet,
                        onClick = { runCatching { context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) } },
                    )
                }
            }
        }
        item(key = "backup") {
            SectionCard(stringResource(R.string.backup), Modifier.animateItem().introRise(4, intro), stringResource(R.string.backup_desc)) {
                Hint(stringResource(R.string.backup_hint))
                HerButton(
                    stringResource(R.string.save_backup),
                    onClick = { saveBackup.launch(backupFileName()) },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
                    enabled = !backupBusy,
                )
                ToggleRow(stringResource(R.string.auto_backup), app.autoBackupUri.isNotBlank(), description = autoBackupLine(app)) {
                    if (app.autoBackupUri.isBlank()) pickAutoBackup.launch(AUTO_BACKUP_FILE) else vm.stopAutoBackup()
                }
                RowDivider()
                LinkRow(stringResource(R.string.share), enabled = !backupBusy) { vm.shareBackup() }
                RowDivider()
                LinkRow(stringResource(R.string.import_backup), enabled = !backupBusy) { pickBackup.launch(BACKUP_TYPES) }
                RowDivider()
                LinkRow(stringResource(R.string.export_text), enabled = !backupBusy) { vm.shareReadable() }
                AnimatedVisibility(
                    visible = backupMessage != null,
                    enter = expandVertically(HerMotion.enter()) + fadeIn(HerMotion.enter()),
                    exit = shrinkVertically(HerMotion.exit()) + fadeOut(HerMotion.exit()),
                ) {
                    Hint(backupMessage.orEmpty(), Modifier.padding(top = 6.dp))
                }
            }
        }
        item(key = "advanced-toggle") {
            AdvancedToggle(advanced, Modifier.animateItem().introRise(6, intro)) { advanced = !advanced }
        }
        if (advanced) {
            item(key = "today") {
                SectionCard(stringResource(R.string.usage_today), Modifier.animateItem(), stringResource(R.string.usage_today_desc)) {
                    val u = usage
                    if (u == null) {
                        Hint(stringResource(R.string.no_requests))
                    } else {
                        Row(Modifier.fillMaxWidth()) {
                            Stat(stringResource(R.string.stat_requests), u.requests, Modifier.weight(1f))
                            Stat(stringResource(R.string.stat_tokens_in), u.inputTokens, Modifier.weight(1f))
                            Stat(stringResource(R.string.stat_tokens_out), u.outputTokens, Modifier.weight(1f))
                        }
                        Row(Modifier.fillMaxWidth()) {
                            Stat(stringResource(R.string.stat_errors), u.errors, Modifier.weight(1f))
                            Stat(stringResource(R.string.stat_avg_ms), if (u.requests == 0) 0 else u.totalLatencyMs / u.requests, Modifier.weight(1f))
                            Stat(stringResource(R.string.stat_cached), if (u.inputTokens == 0L) 0 else u.cachedInputTokens * 100 / u.inputTokens, Modifier.weight(1f))
                        }
                        Hint(stringResource(R.string.usage_calls, u.chatCalls.toString(), u.hourlyCalls.toString(), u.nightlyCalls.toString()))
                        Hint(stringResource(R.string.usage_background, u.backgroundTokens.toString()))
                    }
                }
            }
            item(key = "background") {
                SectionCard(stringResource(R.string.background_thinking), Modifier.animateItem(), stringResource(R.string.background_thinking_desc)) {
                    HerTextField(stringResource(R.string.background_model), backgroundModel) {
                        backgroundModel = it
                        vm.updateSettings { s -> s.copy(backgroundModel = it) }
                    }
                    Hint(stringResource(R.string.background_model_hint))
                    HerTextField(stringResource(R.string.background_cap), backgroundCap, keyboard = KeyboardType.Number) {
                        backgroundCap = it.filter(Char::isDigit)
                        vm.updateSettings { s -> s.copy(backgroundTokenCap = backgroundCap.toLongOrNull() ?: 0L) }
                    }
                    Hint(stringResource(R.string.background_cap_hint))
                }
            }
            item(key = "experimental") {
                SectionCard(stringResource(R.string.experimental), Modifier.animateItem()) {
                    ToggleRow(stringResource(R.string.show_receipts), app.showReceipts) {
                        vm.updateSettings { it.copy(showReceipts = !it.showReceipts) }
                    }
                }
            }
            item(key = "developer") {
                SectionCard(stringResource(R.string.developer), Modifier.animateItem()) {
                    ToggleRow(stringResource(R.string.developer_mode), app.developerMode) {
                        vm.updateSettings { it.copy(developerMode = !it.developerMode) }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        HerButton(stringResource(R.string.run_hourly), tone = HerButtonTone.Quiet, onClick = { vm.runHourly() })
                        HerButton(stringResource(R.string.run_nightly), tone = HerButtonTone.Quiet, onClick = { vm.runNightly() })
                        HerButton(stringResource(R.string.run_briefing), tone = HerButtonTone.Quiet, onClick = { vm.runBriefing() })
                    }
                }
            }
            item(key = "logs") {
                SectionCard(stringResource(R.string.logs), Modifier.animateItem()) {
                    Disclosure(stringResource(R.string.log_activity), open = logsOpen == "activity", onToggle = { logsOpen = if (logsOpen == "activity") null else "activity" }) {
                        activity.take(30).forEach { entry -> LogCard("${entry.category}: ${entry.message}") }
                    }
                    Disclosure(stringResource(R.string.log_runs), open = logsOpen == "runs", onToggle = { logsOpen = if (logsOpen == "runs") null else "runs" }) {
                        runs.take(20).forEach { run -> LogCard("${run.type} ${run.status} calls=${run.callsUsed} ${run.error ?: ""}") }
                    }
                    Disclosure(stringResource(R.string.log_debug), open = logsOpen == "debug", onToggle = { logsOpen = if (logsOpen == "debug") null else "debug" }) {
                        debug.take(20).forEach { event -> LogCard("${event.kind}\n${event.payload.take(500)}", muted = true) }
                    }
                }
            }
        }
        item(key = "about") { AboutLine(Modifier.animateItem()) }
    }

    importing?.let { uri ->
        AlertDialog(
            onDismissRequest = { importing = null },
            confirmButton = {
                TextButton(onClick = {
                    importing = null
                    vm.importBackup(uri)
                }) { Text(stringResource(R.string.replace)) }
            },
            dismissButton = { TextButton(onClick = { importing = null }) { Text(stringResource(R.string.cancel)) } },
            title = { Text(stringResource(R.string.import_title)) },
            text = { Text(stringResource(R.string.import_text)) },
        )
    }

    editingQuiet?.let { edge ->
        val start = edge == QuietEdge.Start
        QuietTimeDialog(
            title = stringResource(if (start) R.string.quiet_from else R.string.quiet_until),
            minutes = if (start) app.quietHours.startMinutes else app.quietHours.endMinutes,
            onDismiss = { editingQuiet = null },
            onConfirm = { minutes ->
                vm.updateSettings { current ->
                    val hours = current.quietHours
                    current.copy(
                        quietHours = if (start) QuietHours(minutes, hours.endMinutes) else QuietHours(hours.startMinutes, minutes),
                    )
                }
                haptics.confirm()
                editingQuiet = null
            },
        )
    }
}

@Composable
private fun Modifier.introRise(index: Int, playing: Boolean): Modifier {
    val progress: State<Float> = if (playing) {
        rememberEntrance(delayMillis = index * 60)
    } else {
        remember { mutableFloatStateOf(1f) }
    }
    return rise(progress, 18.dp)
}

private enum class PlaceState { READY, NO_PERMISSION, NOT_ALWAYS, LOCATION_OFF }

private fun placeReminderState(context: Context): PlaceState {
    fun granted(p: String) = androidx.core.content.ContextCompat.checkSelfPermission(context, p) == android.content.pm.PackageManager.PERMISSION_GRANTED
    val manager = context.getSystemService(android.location.LocationManager::class.java)
    return when {
        !granted(android.Manifest.permission.ACCESS_FINE_LOCATION) -> PlaceState.NO_PERMISSION
        !granted(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION) -> PlaceState.NOT_ALWAYS
        manager == null || !androidx.core.location.LocationManagerCompat.isLocationEnabled(manager) -> PlaceState.LOCATION_OFF
        else -> PlaceState.READY
    }
}

/** Shown once Android has stopped offering the permission prompt, so the toggle no longer looks dead. */
/** Under the automatic backup switch: what it does while off, then when it last saved or what went wrong. */
@Composable
private fun autoBackupLine(app: AppSettings): String {
    if (app.autoBackupUri.isBlank()) return stringResource(R.string.auto_backup_hint)
    val problem = when (app.autoBackupProblem) {
        AutoBackupProblem.NOT_SAVED -> stringResource(R.string.auto_backup_not_saved)
        AutoBackupProblem.KEPT_OLDER -> stringResource(R.string.auto_backup_kept_older)
        null -> null
    }
    val saved = app.autoBackupAt.takeIf { it > 0 }?.let {
        stringResource(R.string.auto_backup_saved, DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS))
    }
    return listOfNotNull(problem, saved).joinToString(" ").ifEmpty { stringResource(R.string.auto_backup_first) }
}

@Composable
private fun BlockedPermission(name: String) {
    val context = LocalContext.current
    Hint(stringResource(R.string.permission_blocked, name))
    Spacer(Modifier.height(6.dp))
    HerButton(
        stringResource(R.string.open_android_settings),
        tone = HerButtonTone.Quiet,
        onClick = {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(Uri.parse("package:${context.packageName}"))
            runCatching { context.startActivity(intent) }
        },
    )
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
        modifier = modifier,
    )
}

@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    description: String? = null,
    onToggle: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberHerHaptics()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            // One control for TalkBack: the label, its state and the switch role.
            .toggleable(value = checked, interactionSource = null, indication = null, role = Role.Switch) {
                haptics.toggle(it)
                onToggle()
            }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(label, color = scheme.onBackground, style = MaterialTheme.typography.bodyLarge)
            if (description != null) Hint(description, Modifier.padding(top = 2.dp))
        }
        HerSwitch(checked = checked, onCheckedChange = null)
    }
}

/** A row that opens something, inside a card. */
@Composable
private fun LinkRow(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(ControlShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else 0.42f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = scheme.onBackground, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Icon(painterResource(R.drawable.ic_chevron), null, Modifier.size(18.dp), tint = scheme.onSurfaceVariant)
    }
}

@Composable
private fun TimeChip(label: String, minutes: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = ControlShape
    Column(
        modifier = modifier
            .clip(shape)
            .background(scheme.onSurfaceVariant.copy(alpha = 0.1f))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(label, color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Text(
            formatMinutes(minutes),
            color = scheme.onBackground,
            style = MaterialTheme.typography.titleLarge,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuietTimeDialog(title: String, minutes: Int, onDismiss: () -> Unit, onConfirm: (Int) -> Unit) {
    val state = rememberTimePickerState(initialHour = minutes / 60, initialMinute = minutes % 60, is24Hour = DateFormat.is24HourFormat(LocalContext.current))
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onConfirm(state.hour * 60 + state.minute) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        title = { Text(title) },
        text = { TimePicker(state = state) },
    )
}

/** A number that counts up from zero the first time it is shown, then glides to new values. */
@Composable
private fun Stat(label: String, value: Number, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val animated = remember { Animatable(0f) }
    LaunchedEffect(value.toFloat()) {
        animated.animateTo(value.toFloat(), tween(900, easing = HerMotion.EmphasizedDecelerate))
    }
    Column(modifier.padding(vertical = 6.dp)) {
        Text(
            "%,d".format(animated.value.roundToLong()),
            color = scheme.onBackground,
            style = MaterialTheme.typography.titleLarge,
        )
        Text(label, color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun AdvancedToggle(open: Boolean, modifier: Modifier = Modifier, onToggle: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val rotation by animateFloatAsState(if (open) 180f else 0f, HerMotion.snappy(), label = "advanced-chevron")
    Row(
        modifier = modifier
            .clip(CircleShape)
            .clickable(onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(if (open) R.string.hide_advanced else R.string.advanced), color = scheme.primary, style = MaterialTheme.typography.labelLarge)
        Canvas(Modifier.size(12.dp).graphicsLayer { rotationZ = rotation }) {
            val stroke = 1.6.dp.toPx()
            val tip = Offset(size.width * 0.5f, size.height * 0.7f)
            drawLine(scheme.primary, Offset(size.width * 0.15f, size.height * 0.35f), tip, stroke, StrokeCap.Round)
            drawLine(scheme.primary, Offset(size.width * 0.85f, size.height * 0.35f), tip, stroke, StrokeCap.Round)
        }
    }
}

@Composable
private fun LogCard(text: String, muted: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    Text(
        text,
        color = if (muted) scheme.onSurfaceVariant else scheme.onBackground,
        fontFamily = FontFamily.Monospace,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(ControlShape)
            .background(scheme.onSurfaceVariant.copy(alpha = 0.06f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

@Composable
private fun AboutLine(modifier: Modifier = Modifier) {
    val uriHandler = LocalUriHandler.current
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(stringResource(R.string.about_version, BuildConfig.VERSION_NAME), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.about_open_on) + " ", color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            Text(
                "GitHub",
                color = scheme.primary,
                style = MaterialTheme.typography.bodySmall,
                textDecoration = TextDecoration.Underline,
                modifier = Modifier.clickable { uriHandler.openUri(GITHUB_URL) },
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.about_orbs_from) + " ", color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            Text(
                "thinking-orbs",
                color = scheme.primary,
                style = MaterialTheme.typography.bodySmall,
                textDecoration = TextDecoration.Underline,
                modifier = Modifier.clickable { uriHandler.openUri(ORBS_URL) },
            )
        }
    }
}

private fun formatMinutes(minutes: Int): String =
    LocalTime.of(minutes / 60, minutes % 60).format(DateTimeFormatter.ofPattern("HH:mm"))

private fun isIgnoringBatteryOptimizations(context: Context): Boolean {
    val pm = context.getSystemService(PowerManager::class.java) ?: return false
    return pm.isIgnoringBatteryOptimizations(context.packageName)
}

private fun canScheduleExactAlarms(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true
