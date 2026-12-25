package com.her.ui.her

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import com.her.ui.markdown.markdownToPlain
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.TextRange
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.her.R
import com.her.agent.runner.Receipts
import com.her.agent.runner.TurnFailure
import com.her.agent.runner.TurnState
import androidx.compose.ui.platform.LocalUriHandler
import com.her.domain.DEFAULT_LIST
import com.her.domain.GroceryStatus
import com.her.ui.ATTACH_TYPES
import com.her.ui.HerViewModel
import com.her.ui.components.HerButton
import com.her.ui.components.HerButtonTone
import com.her.ui.components.NoteWithDetails
import com.her.ui.onboarding.HerCloudUrl
import com.her.ui.components.GlassPill
import com.her.ui.components.sharedPresence
import com.her.ui.markdown.ContentDirection
import com.her.ui.markdown.ConversationMarkdown
import com.her.ui.markdown.firstStrongDirection
import com.her.ui.orbs.HerPresence
import com.her.ui.orbs.OrbSize
import com.her.ui.orbs.OrbState
import com.her.ui.orbs.PresenceLook
import com.her.ui.orbs.PresenceMood
import com.her.ui.orbs.ThinkingOrb
import com.her.ui.orbs.animatedPalette
import com.her.ui.orbs.feelingPalette
import com.her.ui.orbs.nextLook
import com.her.ui.orbs.presenceFor
import com.her.feelings.Reaction
import com.her.feelings.reaction
import com.her.ui.theme.ConversationStyle
import com.her.ui.theme.Her
import com.her.ui.theme.HerMotion
import com.her.ui.theme.herResponseFontFamily
import com.her.ui.theme.rememberHerHaptics
import com.her.ui.theme.rememberShake
import com.her.ui.theme.shake
import kotlinx.coroutines.delay
import kotlin.random.Random

private const val PinSlackPx = 80
private val SmallOrb = 28.dp
private val BigOrb = 150.dp

// A phone on its side is ~360dp tall: the full orb would crowd out the composer.
private val ShortScreenOrb = 96.dp

private sealed interface HerStatus {
    data class Offline(val count: Int) : HerStatus
    data class Shared(val items: List<com.her.domain.SharedItem>) : HerStatus
    data class Reading(val text: String) : HerStatus
}

@Composable
fun HerScreen(vm: HerViewModel, onOpenSettings: () -> Unit) {
    val latest by vm.latestAssistant.collectAsState()
    val turn by vm.turnState.collectAsState()
    val notice by vm.notice.collectAsState()
    val share by vm.pendingShare.collectAsState()
    val reading by vm.reading.collectAsState()
    val pendingCount by vm.pendingCount.collectAsState()
    val online by vm.online.collectAsState()
    val appSettings by vm.settings.collectAsState()
    val feelingBlend by vm.feelingBlend.collectAsState()
    var together by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    // What they last sent, echoed above her until she starts answering.
    var lastSent by rememberSaveable { mutableStateOf("") }
    val withdrawn by vm.withdrawn.collectAsState()
    LaunchedEffect(withdrawn) {
        val back = withdrawn ?: return@LaunchedEffect
        val text = if (draft.text.isBlank()) back else listOf(back, draft.text).filter { it.isNotBlank() }.joinToString("\n")
        draft = TextFieldValue(text, TextRange(text.length))
        lastSent = ""
        vm.withdrawn.value = null
    }
    val scroll = rememberScrollState()
    val resources = LocalContext.current.resources
    val responseStyle = remember {
        ConversationStyle.copy(fontFamily = herResponseFontFamily(resources))
    }
    val haptics = rememberHerHaptics()
    val scheme = MaterialTheme.colorScheme
    var heldStream by remember { mutableStateOf("") }
    var pinToBottom by remember { mutableStateOf(true) }

    val streamingText = (turn as? TurnState.Streaming)?.text.orEmpty()
    val nextHeld = StreamReveal.heldReply(streamingText, turn is TurnState.Thinking, latest?.content, heldStream)
    SideEffect {
        if (heldStream != nextHeld) heldStream = nextHeld
    }

    val awaitingFirstToken = turn is TurnState.Thinking ||
        (turn is TurnState.Streaming && streamingText.isBlank())
    val displayText = when {
        streamingText.isNotBlank() -> streamingText
        nextHeld.isNotBlank() -> nextHeld
        awaitingFirstToken -> ""
        else -> latest?.content.orEmpty()
    }
    val showCaret = displayText.isNotBlank() &&
        (turn is TurnState.Streaming || nextHeld.isNotBlank())
    val follow = showCaret
    var shown by remember { mutableStateOf(displayText) }
    LaunchedEffect(displayText, showCaret) {
        if (!showCaret) {
            shown = displayText
            return@LaunchedEffect
        }
        if (!displayText.startsWith(shown)) {
            shown = displayText.substring(0, StreamReveal.prefixLength(shown, displayText))
        }
        while (shown.length < displayText.length) {
            val behind = displayText.length - shown.length
            shown = StreamReveal.advance(shown, displayText, StreamReveal.catchUpUnits(behind))
            delay(StreamReveal.catchUpDelayMs(behind))
        }
    }

    // Keyed on busy, not on turn: turn changes with every streamed token, and resetting then would fight the reader's scroll.
    val busy = turn !is TurnState.Idle
    LaunchedEffect(busy) {
        if (busy) {
            pinToBottom = true
            scroll.scrollTo(0)
        }
    }
    LaunchedEffect(scroll, busy) {
        var lastMax = 0
        snapshotFlow { scroll.value to scroll.maxValue }.collect { (value, max) ->
            val grew = max > lastMax
            lastMax = max
            val nearBottom = max - value <= PinSlackPx
            pinToBottom = when {
                nearBottom -> true
                grew -> pinToBottom
                else -> false
            }
        }
    }
    LaunchedEffect(shown, follow, scroll.maxValue, pinToBottom) {
        if (follow && pinToBottom) scroll.scrollTo(scroll.maxValue)
    }

    // The newest graphemes ink in while streaming, then settle to full once the reply is whole.
    val tail = remember { Animatable(0f) }
    LaunchedEffect(showCaret) {
        if (showCaret) tail.snapTo(1f) else tail.animateTo(0f, tween(HerMotion.Emphasized, easing = HerMotion.StandardEasing))
    }

    // One soft tick when her first words land in a turn.
    var firstWordsArmed by remember { mutableStateOf(false) }
    LaunchedEffect(awaitingFirstToken) { if (awaitingFirstToken) firstWordsArmed = true }
    LaunchedEffect(firstWordsArmed, shown.isNotBlank()) {
        if (firstWordsArmed && shown.isNotBlank()) {
            haptics.soft()
            firstWordsArmed = false
        }
    }

    // TalkBack reads her reply once, when a turn you started ends with a new message, never per streamed word.
    val view = LocalView.current
    var announceAfter by remember { mutableStateOf<String?>(null) }
    var announceArmed by remember { mutableStateOf(false) }
    LaunchedEffect(busy) {
        if (busy && !announceArmed) {
            announceArmed = true
            announceAfter = latest?.id
        }
    }
    LaunchedEffect(announceArmed, busy, nextHeld.isBlank(), latest?.id) {
        val reply = latest
        if (announceArmed && !busy && nextHeld.isBlank() && reply != null && reply.id != announceAfter) {
            announceArmed = false
            @Suppress("DEPRECATION") // No live region fits: the reply re-renders every few ms while it streams.
            view.announceForAccessibility(markdownToPlain(reply.content))
        }
    }

    val palettes = Her.colors.palettes
    var look by remember { mutableStateOf(PresenceLook(OrbState.Breathing, 0)) }
    var sendsLeft by remember { mutableIntStateOf(Random.nextInt(2, 4)) }
    var sendPulse by remember { mutableIntStateOf(0) }
    var pulsing by remember { mutableStateOf(false) }
    LaunchedEffect(sendPulse) {
        if (sendPulse == 0) return@LaunchedEffect
        pulsing = true
        delay(600)
        pulsing = false
    }
    val bump = if (pulsing) 0.2f else 0f

    // Keep the last words on screen while they drift out, so the exit has something to show.
    var lastText by remember { mutableStateOf(shown) }
    SideEffect { if (shown.isNotBlank()) lastText = shown }
    val replyText = if (shown.isNotBlank()) shown else lastText
    val hasText = shown.isNotBlank()

    val mood = presenceFor(turn, revealing = showCaret, draftNotEmpty = draft.text.isNotBlank(), hasError = notice != null)
    val ink = lerp(scheme.onBackground, scheme.onSurfaceVariant, 0.35f)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 22.dp),
    ) {
        // The composer is measured first, so it keeps its height however tall the notice gets; the notice scrolls.
        Column(Modifier.weight(1f).fillMaxWidth()) {
            val palette = animatedPalette(feelingPalette(feelingBlend, Her.colors.feelingPalettes) ?: palettes[look.palette])
            PresenceSlot(visible = hasText, mood = mood, bump = bump, palette = palette)
            AnimatedVisibility(
                visible = awaitingFirstToken && lastSent.isNotBlank(),
                enter = fadeIn(HerMotion.enter(delayMillis = 200)),
                exit = fadeOut(HerMotion.exit()),
            ) {
                Text(
                    lastSent,
                    color = scheme.onSurfaceVariant,
                    fontSize = 14.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    style = LocalTextStyle.current.copy(textDirection = TextDirection.Content),
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                )
            }
            // Her saved reply is on screen in full, so it can be reacted to.
            val replyDone = latest != null && hasText && turn is TurnState.Idle && nextHeld.isBlank()
            ReplyStage(
                hasText = hasText,
                thinking = awaitingFirstToken,
                bump = bump,
                orbState = look.state,
                palette = palette,
                scroll = scroll,
                text = replyText,
                ink = ink,
                style = responseStyle,
                showCaret = showCaret,
                tailStrength = tail.value,
                // Never takes a reaction back: a second double-tap is still a yes.
                onDoubleTap = latest?.takeIf { replyDone }?.let { message ->
                    {
                        haptics.confirm()
                        sendPulse += 1
                        vm.react(message.id, Reaction.Heart)
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                // Shown once her reply is whole, like the receipts; the rows follow the saved list, so a tick updates in place.
                val lists = remember(latest?.metadataJson) { Receipts.listsOf(latest?.metadataJson) }
                AnimatedVisibility(
                    visible = lists.isNotEmpty() && turn is TurnState.Idle && nextHeld.isBlank(),
                    enter = expandVertically(HerMotion.enter()) + fadeIn(HerMotion.enter(delayMillis = 80)),
                    exit = shrinkVertically(HerMotion.exit()) + fadeOut(HerMotion.exit()),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        lists.forEach { name ->
                            key(name) {
                                val items by remember(name) { vm.listItems(name) }.collectAsState(initial = emptyList())
                                // Groceries bought before this reply stay hidden; ones ticked in the store since stay, so they can be unticked.
                                val since = latest?.createdAt ?: 0L
                                val rows = if (name != DEFAULT_LIST) items else items.filter { it.status == GroceryStatus.ACTIVE || it.updatedAt >= since }
                                Checklist(name, rows, responseStyle, onToggle = { item, done -> vm.setListItemDone(item.id, done) })
                            }
                        }
                    }
                }
                ReactionLine(latest?.id, latest?.reaction(), visible = replyDone) { choice ->
                    if (choice != null) sendPulse += 1
                    latest?.let { vm.react(it.id, choice) }
                }
            }

            val message = latest
            val receipts = remember(message?.id, message?.metadataJson) { Receipts.fromMetadata(message?.metadataJson) }
            val showReceipts = message != null && appSettings.showReceipts && receipts.isNotEmpty() &&
                turn is TurnState.Idle && nextHeld.isBlank()
            var lastReceipts by remember { mutableStateOf(receipts to message?.id) }
            SideEffect { if (showReceipts) lastReceipts = receipts to message.id }
            AnimatedVisibility(
                visible = showReceipts,
                enter = expandVertically(HerMotion.enter()) + fadeIn(HerMotion.enter(delayMillis = 80)),
                exit = shrinkVertically(HerMotion.exit()) + fadeOut(HerMotion.exit()),
            ) {
                val (items, id) = if (showReceipts) receipts to message.id else lastReceipts
                ReceiptLine(items, onUndo = { picked -> if (id != null) vm.undoReceipts(id, picked) })
            }

            val readingText = reading
            val status: HerStatus? = when {
                !online && pendingCount > 0 -> HerStatus.Offline(pendingCount)
                readingText != null -> HerStatus.Reading(readingText)
                share.isNotEmpty() -> HerStatus.Shared(share)
                else -> null
            }
            AnimatedContent(
                targetState = status,
                transitionSpec = {
                    (fadeIn(HerMotion.enter()) + slideInVertically(HerMotion.enter()) { it / 2 }) togetherWith
                        fadeOut(HerMotion.exit()) using SizeTransform(clip = false)
                },
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxWidth(),
                label = "her-status",
            ) { current ->
                if (current != null) {
                    Box(Modifier.fillMaxWidth().padding(bottom = 8.dp), contentAlignment = Alignment.Center) {
                        if (current is HerStatus.Shared) {
                            SharedChips(current.items, photo = vm::attachmentFile, onRemove = vm::removeShared)
                        } else {
                            StatusChip(current, onCancelReading = vm::cancelReading)
                        }
                    }
                }
            }

            var noticeShake by remember { mutableIntStateOf(0) }
            LaunchedEffect(notice) {
                if (notice != null) {
                    haptics.reject()
                    noticeShake += 1
                }
            }
            val shake = rememberShake(noticeShake)

            // Not a chat message: it is never saved or sent to the model, and clears on the next send.
            AnimatedVisibility(
                visible = notice != null,
                enter = expandVertically(HerMotion.enter()) + fadeIn(HerMotion.enter()),
                exit = shrinkVertically(HerMotion.exit()) + fadeOut(HerMotion.exit()),
            ) {
                val uriHandler = LocalUriHandler.current
                var lastNotice by remember { mutableStateOf(notice) }
                SideEffect { notice?.let { lastNotice = it } }
                val shown = notice ?: lastNotice
                val failure = shown?.failure
                GlassPill(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .shake(shake)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                    shape = RoundedCornerShape(24.dp),
                ) {
                    NoteWithDetails(
                        text = shown?.notice.orEmpty(),
                        details = shown?.error,
                        color = scheme.onSurface,
                        centered = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                    ) {
                        when (failure) {
                            TurnFailure.OutOfCredit -> HerButton(stringResource(R.string.her_cloud), onClick = { uriHandler.openUri(HerCloudUrl) })
                            TurnFailure.BadKey, TurnFailure.BadSettings -> HerButton(stringResource(R.string.settings), onClick = onOpenSettings)
                            else -> Unit
                        }
                        val hasOwnFix = failure == TurnFailure.OutOfCredit || failure == TurnFailure.BadKey || failure == TurnFailure.BadSettings
                        // Try again only redoes a turn or a list tick; a file that wouldn't read or an undo that failed just goes away.
                        val canRetry = failure != null || shown?.notice == stringResource(R.string.list_save_failed)
                        if (canRetry) {
                            HerButton(
                                stringResource(R.string.try_again),
                                tone = if (hasOwnFix) HerButtonTone.Quiet else HerButtonTone.Primary,
                                onClick = vm::retry,
                            )
                        } else {
                            HerButton(stringResource(R.string.dismiss), tone = HerButtonTone.Quiet, onClick = vm::dismissNotice)
                        }
                    }
                }
            }
        }

        var ghostText by remember { mutableStateOf("") }
        var ghostKey by remember { mutableIntStateOf(0) }
        val ghost = remember { Animatable(1f) }
        LaunchedEffect(ghostKey) {
            if (ghostKey == 0) return@LaunchedEffect
            ghost.snapTo(0f)
            ghost.animateTo(1f, tween(420, easing = HerMotion.EmphasizedDecelerate))
        }

        // Sending waits for the files, or they would miss their message.
        val canSend = reading == null && (draft.text.isNotBlank() || share.isNotEmpty())
        val attach = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.attach(it) }

        fun sendDraft() {
            val text = draft.text
            if (canSend) {
                lastSent = text.trim().ifEmpty { share.joinToString { it.name ?: it.text.take(60) } }
                vm.send(text)
                ghostText = text
                ghostKey += 1
                sendPulse += 1
                sendsLeft -= 1
                if (sendsLeft <= 0) {
                    look = nextLook(look, palettes.size)
                    sendsLeft = Random.nextInt(2, 4)
                }
                draft = TextFieldValue("")
                haptics.confirm()
            }
        }

        if (together) {
            TogetherSheet(vm, onClose = { together = false }) { prompt ->
                draft = TextFieldValue(prompt, TextRange(prompt.length))
                together = false
            }
        }
        val fieldStyle = ConversationStyle.copy(
            color = scheme.onBackground,
            fontSize = 17.sp,
            textDirection = TextDirection.Content,
        )
        val composerFocus = remember { MutableInteractionSource() }
        val composerFocused by composerFocus.collectIsFocusedAsState()
        val draftDir = when (firstStrongDirection(draft.text)) {
            ContentDirection.Rtl -> LayoutDirection.Rtl
            ContentDirection.Ltr -> LayoutDirection.Ltr
            null -> LocalLayoutDirection.current
        }
        Box(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp)) {
            GlassPill(Modifier.fillMaxWidth(), focused = composerFocused) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .padding(start = 4.dp, end = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { attach.launch(ATTACH_TYPES) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(painterResource(R.drawable.ic_attach), stringResource(R.string.attach), Modifier.size(22.dp), tint = scheme.onSurfaceVariant)
                    }
                    Box(Modifier.weight(1f).padding(end = 10.dp)) {
                        CompositionLocalProvider(LocalLayoutDirection provides draftDir) {
                            BasicTextField(
                                value = draft,
                                onValueChange = { draft = it },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onPreviewKeyEvent { event ->
                                        val enter = event.key == Key.Enter || event.key == Key.NumPadEnter
                                        if (enter && !event.isShiftPressed) {
                                            if (event.type == KeyEventType.KeyDown) sendDraft()
                                            true
                                        } else {
                                            false
                                        }
                                    },
                                minLines = 1,
                                maxLines = 6,
                                textStyle = fieldStyle,
                                cursorBrush = SolidColor(scheme.primary),
                                keyboardOptions = KeyboardOptions(
                                    capitalization = KeyboardCapitalization.Sentences,
                                    imeAction = ImeAction.Send,
                                ),
                                keyboardActions = KeyboardActions(onSend = { sendDraft() }),
                                interactionSource = composerFocus,
                                decorationBox = { inner ->
                                    Box(contentAlignment = Alignment.TopStart) {
                                        if (draft.text.isEmpty()) {
                                            Text(stringResource(R.string.composer_hint), style = fieldStyle.copy(color = scheme.onSurfaceVariant))
                                        }
                                        inner()
                                    }
                                },
                            )
                        }
                    }
                    // The send button stays composed under Together, so it can spring in at the first letter and out again.
                    Box(contentAlignment = Alignment.CenterEnd) {
                        SendButton(
                            visible = canSend || busy,
                            // Typed words send, as the keyboard does (a send replaces her running turn); with nothing typed it stops her.
                            stop = busy && !canSend,
                            onClick = { if (canSend) sendDraft() else vm.cancelTurn() },
                        )
                        if (!busy && !canSend && reading == null) TogetherButton(appSettings.quietCompanyUntil) { together = true }
                    }
                }
            }
            if (ghost.value < 1f && ghostText.isNotEmpty()) {
                // Where the field drew it: by the text's own script, whichever way the app is laid out.
                val ghostAlign = if (firstStrongDirection(ghostText) == ContentDirection.Rtl) {
                    AbsoluteAlignment.CenterRight
                } else {
                    AbsoluteAlignment.CenterLeft
                }
                Text(
                    ghostText,
                    style = fieldStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(ghostAlign)
                        .padding(start = 52.dp, end = 60.dp)
                        .graphicsLayer {
                            val p = ghost.value
                            translationY = -24.dp.toPx() * p
                            alpha = 1f - p
                        },
                )
            }
        }
    }
}

/** The small orb above her reply; it takes over from the big one once words arrive. */
@Composable
private fun PresenceSlot(visible: Boolean, mood: PresenceMood, bump: Float, palette: List<Color>) {
    val state = when (mood) {
        PresenceMood.Speaking -> OrbState.Composing
        PresenceMood.Listening -> OrbState.Listening
        else -> OrbState.Breathing
    }
    val energy = when (mood) {
        PresenceMood.Speaking -> 0.7f
        PresenceMood.Thinking -> 0.8f
        PresenceMood.Listening -> 0.5f
        PresenceMood.Idle -> 0.2f
        PresenceMood.Error -> 0.08f
    } + bump
    Box(
        modifier = Modifier.fillMaxWidth().height(SmallOrb * 2),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(HerMotion.enter(HerMotion.Emphasized, delayMillis = 140)) +
                scaleIn(HerMotion.enter(HerMotion.Emphasized, delayMillis = 140), initialScale = 1.8f),
            exit = fadeOut(HerMotion.exit()) + scaleOut(HerMotion.exit(), targetScale = 0.6f),
        ) {
            HerPresence(
                state = state,
                orbSize = SmallOrb,
                size = OrbSize.Px20,
                energy = energy,
                paused = mood == PresenceMood.Idle || mood == PresenceMood.Error,
                palette = palette,
                modifier = if (visible) Modifier.sharedPresence() else Modifier,
            )
        }
    }
}

/** The stage: a big thinking orb while she has no words yet, then her reply, centred. */
@OptIn(ExperimentalAnimationApi::class)
@Composable
private fun ReplyStage(
    hasText: Boolean,
    thinking: Boolean,
    bump: Float,
    orbState: OrbState,
    palette: List<Color>,
    scroll: ScrollState,
    text: String,
    ink: Color,
    style: TextStyle,
    showCaret: Boolean,
    tailStrength: Float,
    modifier: Modifier = Modifier,
    onDoubleTap: (() -> Unit)? = null,
    below: @Composable () -> Unit = {},
) {
    var burst by remember { mutableIntStateOf(0) }
    var burstAt by remember { mutableStateOf(Offset.Zero) }
    Box(modifier) {
        AnimatedVisibility(
            visible = !hasText,
            modifier = Modifier.align(Alignment.Center),
            enter = fadeIn(HerMotion.enter(HerMotion.Emphasized)) +
                scaleIn(HerMotion.enter(HerMotion.Emphasized), initialScale = 0.6f),
            exit = fadeOut(HerMotion.exit(HerMotion.Standard)) +
                scaleOut(HerMotion.exit(HerMotion.Standard), targetScale = 0.25f) +
                slideOutVertically(HerMotion.exit(HerMotion.Standard)) { -it },
        ) {
            HerPresence(
                state = orbState,
                orbSize = if (LocalConfiguration.current.screenHeightDp < 480) ShortScreenOrb else BigOrb,
                energy = (if (thinking) 0.85f else 0.25f) + bump,
                paused = !thinking,
                palette = palette,
                modifier = if (!hasText) Modifier.sharedPresence() else Modifier,
            )
        }
        AnimatedVisibility(
            visible = hasText,
            modifier = Modifier.fillMaxSize(),
            enter = fadeIn(HerMotion.enter(HerMotion.Emphasized)) +
                slideInVertically(HerMotion.enter(HerMotion.Emphasized)) { it / 24 },
            exit = fadeOut(HerMotion.exit(HerMotion.Standard)) +
                slideOutVertically(HerMotion.exit(HerMotion.Standard)) { -it / 20 },
        ) {
            // The outgoing reply softens out of focus on API 31+.
            val blur by transition.animateFloat(
                transitionSpec = { tween(HerMotion.Standard) },
                label = "reply-blur",
            ) { if (it == EnterExitState.Visible) 0f else 8f }
            BoxWithConstraints(
                Modifier.fillMaxSize().blur(blur.dp).doubleTap(onDoubleTap?.let { react ->
                    { at ->
                        burstAt = at
                        burst += 1
                        react()
                    }
                }),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = maxHeight)
                        .verticalScroll(scroll)
                        .padding(vertical = 20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        // Long-press selects, so her words can be copied.
                        SelectionContainer {
                            ConversationMarkdown(
                                content = text,
                                color = ink,
                                style = style,
                                textAlign = TextAlign.Center,
                                showCaret = showCaret,
                                tailStrength = tailStrength,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        below()
                    }
                }
                // Taps are measured from the left edge, in a right-to-left layout too.
                HeartBurst(burst, burstAt, Modifier.align(AbsoluteAlignment.TopLeft))
            }
        }
    }
}

@Composable
private fun StatusChip(status: HerStatus, onCancelReading: () -> Unit) {
    val colors = Her.colors
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(colors.glassFill)
            .border(1.dp, colors.glassStroke, CircleShape)
            .then(
                when (status) {
                    is HerStatus.Reading -> Modifier.clickable(onClickLabel = stringResource(R.string.stop), onClick = onCancelReading)
                    else -> Modifier
                },
            )
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when (status) {
            is HerStatus.Offline -> {
                ThinkingOrb(OrbState.Weaving, size = OrbSize.Px20, displaySize = 16.dp)
                Text(pluralStringResource(R.plurals.offline_waiting, status.count, status.count), color = scheme.onSurfaceVariant, fontSize = 13.sp)
            }
            is HerStatus.Reading -> {
                ThinkingOrb(OrbState.Weaving, size = OrbSize.Px20, displaySize = 16.dp)
                Text(status.text, color = scheme.onSurfaceVariant, fontSize = 13.sp)
                Text("✕", color = scheme.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.clearAndSetSemantics {})
            }
            is HerStatus.Shared -> Unit
        }
    }
}

/** One chip per thing going with the next message, each with its own ✕. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SharedChips(items: List<com.her.domain.SharedItem>, photo: (String) -> java.io.File?, onRemove: (Int) -> Unit) {
    val colors = Her.colors
    val scheme = MaterialTheme.colorScheme
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items.forEachIndexed { index, item ->
            val name = item.name ?: item.text.take(120).replace('\n', ' ')
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colors.glassFill)
                    .border(1.dp, colors.glassStroke, CircleShape)
                    .clickable(onClickLabel = stringResource(R.string.share_remove_one, name)) { onRemove(index) }
                    .padding(start = if (item.images.isEmpty()) 12.dp else 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item.images.firstOrNull()?.let { PhotoThumb(it, photo) }
                Text(
                    name,
                    color = scheme.primary,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 160.dp),
                )
                Text("✕", color = scheme.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.clearAndSetSemantics {})
            }
        }
    }
}

/** A small square of an attached photo, so they can see what goes with the message. */
@Composable
private fun PhotoThumb(image: String, photo: (String) -> java.io.File?) {
    val thumb by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, image) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            photo(image)?.let { file ->
                // The JPEG is at most 1568px on its long side; an eighth is plenty for a 32dp square.
                android.graphics.BitmapFactory.decodeFile(file.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = 8 })
            }?.asImageBitmap()
        }
    }
    Box(Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(Her.colors.glassStroke)) {
        thumb?.let {
            androidx.compose.foundation.Image(it, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        }
    }
}

/** A warm round send button that springs in once there is something to send. */
@Composable
private fun SendButton(visible: Boolean, stop: Boolean = false, onClick: () -> Unit) {
    val colors = Her.colors
    val arrow = MaterialTheme.colorScheme.background
    val description = stringResource(if (stop) R.string.stop else R.string.send)
    val scale by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
        label = "send-scale",
    )
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            // Out of sight, it is out of a screen reader's way too: Together is in its place.
            .then(if (visible) Modifier else Modifier.clearAndSetSemantics {})
            // Taps are caught outside the scale layer: a layer that sprang up from scale 0 can keep rejecting hits.
            .clickable(enabled = visible, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = scale.coerceIn(0f, 1f)
            }
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(colors.glowCoral, colors.glowAmber))),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(16.dp)) {
            if (stop) {
                val side = size.width * 0.7f
                val inset = (size.width - side) / 2
                drawRoundRect(arrow, Offset(inset, inset), Size(side, side), CornerRadius(2.dp.toPx()))
                return@Canvas
            }
            val stroke = 2.dp.toPx()
            val cx = size.width / 2
            val tip = Offset(cx, size.height * 0.14f)
            drawLine(arrow, Offset(cx, size.height * 0.86f), tip, stroke, StrokeCap.Round)
            drawLine(arrow, tip, Offset(size.width * 0.2f, size.height * 0.5f), stroke, StrokeCap.Round)
            drawLine(arrow, tip, Offset(size.width * 0.8f, size.height * 0.5f), stroke, StrokeCap.Round)
        }
    }
}
