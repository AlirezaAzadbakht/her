package com.her.ui

import androidx.compose.material3.LocalTextStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.her.R
import com.her.data.secure.LlmSettings
import com.her.ui.components.AmbientBackground
import com.her.ui.components.ownScriptStyle
import com.her.ui.components.GlassPill
import com.her.ui.components.LocalSharedTransitionScope
import com.her.ui.components.LocalStageVisibilityScope
import com.her.ui.components.sharedPresence
import com.her.ui.her.HerScreen
import com.her.ui.lists.ListsScreen
import com.her.ui.memory.SqlNavigatorScreen
import com.her.ui.onboarding.NameOnboarding
import com.her.ui.onboarding.RequestNotificationsAfterFirstReply
import com.her.agent.runner.TurnState
import com.her.ui.onboarding.SetupScreen
import com.her.ui.orbs.HerPresence
import com.her.ui.orbs.OrbState
import com.her.ui.orbs.feelingPalette
import com.her.ui.settings.SettingsScreen
import com.her.ui.theme.Her
import com.her.ui.theme.HerFontFamily
import com.her.ui.theme.HerMotion
import com.her.ui.theme.rememberHerHaptics
import kotlinx.coroutines.launch

enum class Dest(@StringRes val label: Int) {
    Her(R.string.tab_her),
    Lists(R.string.tab_lists),
    Memory(R.string.tab_memory),
    Settings(R.string.settings),
}

private enum class Stage { Loading, Names, Setup, Main }

@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalAnimationApi::class)
@Composable
fun HerApp(vm: HerViewModel) {
    val settings by vm.settings.collectAsState()
    val profile by vm.profile.collectAsState()
    val connectionMessage by vm.connectionMessage.collectAsState()
    val connectionOk by vm.connectionOk.collectAsState()
    val connectionDetail by vm.connectionDetail.collectAsState()
    val checkingConnection by vm.checkingConnection.collectAsState()
    val named = !profile?.userName.isNullOrBlank() && !profile?.assistantName.isNullOrBlank()
    val stage = when {
        // Wait for the profile row so first-run name steps do not flash the LLM form.
        profile == null -> Stage.Loading
        !named -> Stage.Names
        !settings.apiConfiguredOnce && !settings.setupSkipped -> Stage.Setup
        else -> Stage.Main
    }
    var dest by rememberSaveable { mutableStateOf(Dest.Her) }

    // Text shared from another app lands on Her, where its chip and the composer are.
    val share by vm.pendingShare.collectAsState()
    LaunchedEffect(share) {
        if (share.isNotEmpty()) dest = Dest.Her
    }
    LaunchedEffect(settings.memoryTabEnabled, settings.listsTabEnabled) {
        if (!settings.memoryTabEnabled && dest == Dest.Memory) dest = Dest.Her
        if (!settings.listsTabEnabled && dest == Dest.Lists) dest = Dest.Her
    }

    val feelingBlend by vm.feelingBlend.collectAsState()
    AmbientBackground(Modifier.fillMaxSize(), tint = feelingPalette(feelingBlend, Her.colors.feelingPalettes)) {
        // Clear the cutout and side bars in landscape, and keep lines a readable width on wide screens.
        SharedTransitionLayout(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .wrapContentWidth()
                .widthIn(max = 640.dp),
        ) {
            AnimatedContent(
                targetState = stage,
                transitionSpec = { stageTransition() },
                label = "stage",
            ) { current ->
                // Leaving stages soften out of focus on API 31+; blur is a no-op below that.
                val blur by transition.animateFloat(
                    transitionSpec = { tween(HerMotion.Standard, easing = HerMotion.StandardEasing) },
                    label = "stage-blur",
                ) { if (it == EnterExitState.Visible) 0f else 12f }
                CompositionLocalProvider(
                    LocalSharedTransitionScope provides this@SharedTransitionLayout,
                    LocalStageVisibilityScope provides this,
                ) {
                    Box(Modifier.fillMaxSize().blur(blur.dp)) {
                        when (current) {
                            Stage.Loading -> LoadingStage()
                            Stage.Names -> NamesStage(vm, profile?.userName)
                            Stage.Setup -> SetupScreen(
                                initial = vm.llmSettings(),
                                message = connectionMessage,
                                ok = connectionOk,
                                details = connectionDetail,
                                checking = checkingConnection,
                                onSave = { next: LlmSettings -> vm.saveAndTest(next) },
                                onSkip = vm::skipSetup,
                            )
                            Stage.Main -> MainStage(vm, dest) { dest = it }
                        }
                    }
                }
            }
        }
    }
}

private fun AnimatedContentTransitionScope<Stage>.stageTransition(): ContentTransform =
    (fadeIn(HerMotion.enter(HerMotion.Emphasized, delayMillis = 90)) +
        scaleIn(HerMotion.enter(HerMotion.Emphasized, delayMillis = 90), initialScale = 0.97f)) togetherWith
        fadeOut(tween(HerMotion.Standard, easing = HerMotion.EmphasizedAccelerate))

@Composable
private fun NamesStage(vm: HerViewModel, userName: String?) {
    val restoring by vm.backupBusy.collectAsState()
    val restoreMessage by vm.backupMessage.collectAsState()
    val pickBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(vm::importBackup)
    }
    NameOnboarding(
        userName = userName,
        onSaveUserName = { vm.saveUserName(it) },
        onSaveAssistantName = { vm.saveAssistantName(it) },
        restoring = restoring,
        restoreMessage = restoreMessage,
        onRestore = { pickBackup.launch(BACKUP_TYPES) },
    )
}

@Composable
private fun LoadingStage() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        HerPresence(
            state = OrbState.Breathing,
            orbSize = 96.dp,
            energy = 0.35f,
            modifier = Modifier.sharedPresence(),
        )
    }
}

@Composable
private fun MainStage(vm: HerViewModel, dest: Dest, onDest: (Dest) -> Unit) {
    val settings by vm.settings.collectAsState()
    // Notifications are asked for once she has answered something, when it is clear what they are for.
    val turn by vm.turnState.collectAsState()
    var hadTurn by remember { mutableStateOf(false) }
    LaunchedEffect(turn) { if (turn !is TurnState.Idle) hadTurn = true }
    RequestNotificationsAfterFirstReply(
        asked = settings.runtimePermissionsAsked,
        ready = hadTurn && turn is TurnState.Idle,
    ) {
        vm.updateSettings { it.copy(runtimePermissionsAsked = true, contactsPermissionAsked = true) }
    }
    val tabs = buildList {
        add(Dest.Her)
        if (settings.listsTabEnabled) add(Dest.Lists)
        if (settings.memoryTabEnabled) add(Dest.Memory)
        add(Dest.Settings)
    }

    BackHandler(enabled = dest != Dest.Her) { onDest(Dest.Her) }

    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    Column(Modifier.fillMaxSize().imePadding()) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            // Keeps each tab's saved state (a half-typed message, a list draft) while another tab is shown.
            val tabState = rememberSaveableStateHolder()
            AnimatedContent(
                targetState = dest,
                transitionSpec = { tabTransition(rtl) },
                label = "dest",
            ) { current ->
                tabState.SaveableStateProvider(current.name) { when (current) {
                    Dest.Her -> HerScreen(vm, onOpenSettings = { onDest(Dest.Settings) })
                    // Notes, topics and people can be in either language: shape each by its own script, aligned to the UI's start.
                    Dest.Lists -> CompositionLocalProvider(LocalTextStyle provides ownScriptStyle()) {
                        ListsScreen(vm)
                    }
                    Dest.Memory -> CompositionLocalProvider(LocalTextStyle provides ownScriptStyle()) {
                        SqlNavigatorScreen(vm)
                    }
                    Dest.Settings -> SettingsScreen(vm)
                } }
            }
        }
        AnimatedVisibility(
            visible = !imeVisible,
            enter = slideInVertically(HerMotion.enter()) { it } + fadeIn(HerMotion.enter()),
            exit = slideOutVertically(HerMotion.exit()) { it } + fadeOut(HerMotion.exit()),
        ) {
            FloatingNav(dest, tabs, onDest)
        }
    }
}

/** Tabs slide in from the side they sit on, so the motion matches the nav. */
private fun AnimatedContentTransitionScope<Dest>.tabTransition(rtl: Boolean): ContentTransform {
    // In RTL the nav is mirrored, so a later tab sits to the left.
    val direction = (if (targetState.ordinal > initialState.ordinal) 1 else -1) * (if (rtl) -1 else 1)
    return (
        fadeIn(HerMotion.enter(HerMotion.Emphasized)) +
            slideInHorizontally(HerMotion.enter(HerMotion.Emphasized)) { width -> direction * width * 6 / 100 } +
            scaleIn(HerMotion.enter(HerMotion.Emphasized), initialScale = 0.98f)
        ) togetherWith (
        fadeOut(tween(HerMotion.Quick)) +
            slideOutHorizontally(HerMotion.exit(HerMotion.Standard)) { width -> -direction * width * 6 / 100 }
        )
}

@Composable
private fun FloatingNav(dest: Dest, tabs: List<Dest>, onSelect: (Dest) -> Unit) {
    val colors = Her.colors
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberHerHaptics()
    val bounds = remember { mutableStateMapOf<Dest, Pair<Float, Float>>() }
    val indicatorLeft = remember { Animatable(0f) }
    val indicatorWidth = remember { Animatable(0f) }
    val target = bounds[dest]
    LaunchedEffect(target) {
        val (left, width) = target ?: return@LaunchedEffect
        if (indicatorWidth.value == 0f) {
            indicatorLeft.snapTo(left)
            indicatorWidth.snapTo(width)
        } else {
            launch { indicatorLeft.animateTo(left, HerMotion.snappy()) }
            indicatorWidth.animateTo(width, HerMotion.snappy())
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        GlassPill(shape = CircleShape) {
            Box(
                Modifier
                    // Only moves when the labels can't fit, as with very large text.
                    .horizontalScroll(rememberScrollState())
                    .padding(4.dp)
                    .drawBehind {
                        val width = indicatorWidth.value
                        if (width > 0f) {
                            drawRoundRect(
                                brush = Brush.horizontalGradient(
                                    listOf(colors.glowCoral.copy(alpha = 0.26f), colors.glowAmber.copy(alpha = 0.18f)),
                                ),
                                topLeft = Offset(indicatorLeft.value, 0f),
                                size = Size(width, size.height),
                                cornerRadius = CornerRadius(size.height / 2),
                            )
                        }
                    },
            ) {
                Row(Modifier.selectableGroup()) {
                    tabs.forEach { item ->
                        val selected = item == dest
                        val color by animateColorAsState(
                            if (selected) scheme.primary else scheme.onSurfaceVariant,
                            tween(HerMotion.Standard),
                            label = "nav-color",
                        )
                        val scale by animateFloatAsState(if (selected) 1f else 0.96f, HerMotion.snappy(), label = "nav-scale")
                        Text(
                            text = stringResource(item.label),
                            modifier = Modifier
                                .onGloballyPositioned { coords ->
                                    bounds[item] = coords.positionInParent().x to coords.size.width.toFloat()
                                }
                                .clip(CircleShape)
                                .selectable(selected, interactionSource = null, indication = null, role = Role.Tab) {
                                    if (item != dest) {
                                        haptics.tick()
                                        onSelect(item)
                                    }
                                }
                                // Four tabs still fit a narrow phone.
                                .padding(horizontal = if (tabs.size > 3) 10.dp else 20.dp, vertical = 14.dp)
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                },
                            color = color,
                            maxLines = 1,
                            fontFamily = HerFontFamily,
                            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                            fontSize = 14.sp,
                            letterSpacing = 1.2.sp,
                        )
                    }
                }
            }
        }
    }
}
