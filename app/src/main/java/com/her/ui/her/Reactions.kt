package com.her.ui.her

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.her.R
import com.her.feelings.HEART
import com.her.feelings.Reaction
import com.her.ui.components.GlassPill
import com.her.ui.components.HerIconButton
import com.her.ui.theme.Her
import com.her.ui.theme.HerMotion
import com.her.ui.theme.LocalReducedMotion
import com.her.ui.theme.rememberHerHaptics

private const val BurstMs = 950

@get:StringRes
private val Reaction.label: Int
    get() = when (this) {
        Reaction.Heart -> R.string.reaction_heart
        Reaction.ThumbsUp -> R.string.reaction_thumbs_up
        Reaction.ThumbsDown -> R.string.reaction_thumbs_down
        Reaction.Laugh -> R.string.reaction_laugh
        Reaction.Wow -> R.string.reaction_wow
        Reaction.Sad -> R.string.reaction_sad
        Reaction.Thanks -> R.string.reaction_thanks
    }

/**
 * Under her finished reply: a faint heart, the seven emojis once it is tapped, then the one they picked.
 * It keeps its height while hidden, so her words never shift when it appears.
 */
@Composable
internal fun ReactionLine(messageId: String?, reaction: Reaction?, visible: Boolean, onReact: (Reaction?) -> Unit) {
    var open by remember(messageId, visible) { mutableStateOf(false) }
    val haptics = rememberHerHaptics()
    val alpha by animateFloatAsState(if (visible) 1f else 0f, tween(HerMotion.Standard), label = "reaction-alpha")
    Box(
        Modifier.fillMaxWidth().padding(top = 12.dp).height(56.dp).graphicsLayer { this.alpha = alpha },
        contentAlignment = Alignment.Center,
    ) {
        if (!visible) return@Box
        AnimatedContent(
            targetState = open to reaction,
            transitionSpec = {
                (fadeIn(HerMotion.enter()) + scaleIn(HerMotion.snappy(), initialScale = 0.7f)) togetherWith
                    (fadeOut(HerMotion.exit()) + scaleOut(HerMotion.exit(), targetScale = 0.8f))
            },
            contentAlignment = Alignment.Center,
            label = "reaction",
        ) { (picking, picked) ->
            when {
                picking -> ReactionBar(picked) { choice ->
                    open = false
                    haptics.confirm()
                    onReact(choice.takeIf { it != picked })
                }
                picked == null -> HerIconButton(
                    R.drawable.ic_heart,
                    stringResource(R.string.react),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                ) {
                    haptics.soft()
                    open = true
                }
                else -> {
                    val description = stringResource(R.string.reaction_yours, stringResource(picked.label))
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.reaction_change)) {
                                haptics.soft()
                                open = true
                            }
                            .semantics { contentDescription = description },
                        contentAlignment = Alignment.Center,
                    ) {
                        GlassPill(Modifier.size(40.dp), shape = CircleShape) { Emoji(picked.emoji, 19, Modifier.align(Alignment.Center)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReactionBar(picked: Reaction?, onPick: (Reaction) -> Unit) {
    val reduced = LocalReducedMotion.current
    val glow = Her.colors.glowRose.copy(alpha = 0.28f)
    GlassPill {
        Row(Modifier.padding(horizontal = 4.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Reaction.entries.forEachIndexed { index, choice ->
                val pop = remember { Animatable(if (reduced) 1f else 0f) }
                LaunchedEffect(Unit) {
                    if (reduced) return@LaunchedEffect
                    kotlinx.coroutines.delay(index * 35L)
                    pop.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 500f))
                }
                val label = stringResource(choice.label)
                Box(
                    Modifier
                        .weight(1f, fill = false)
                        .widthIn(max = 46.dp)
                        .height(48.dp)
                        .fillMaxWidth()
                        .clip(CircleShape)
                        .background(if (choice == picked) glow else Color.Transparent)
                        .clickable(role = Role.Button) { onPick(choice) }
                        .semantics {
                            contentDescription = label
                            selected = choice == picked
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Emoji(choice.emoji, 25, Modifier.graphicsLayer {
                        scaleX = pop.value
                        scaleY = pop.value
                        translationY = (1f - pop.value) * 12.dp.toPx()
                    })
                }
            }
        }
    }
}

/** The label on its button is what TalkBack reads, not the emoji's own name. */
@Composable
private fun Emoji(emoji: String, size: Int, modifier: Modifier = Modifier) {
    Text(emoji, fontSize = size.sp, modifier = modifier.clearAndSetSemantics {})
}

/**
 * Runs [onDoubleTap] on the second of two quick taps. A tap a link or a checkbox took doesn't count, and the second
 * one is kept from the text underneath, which would otherwise select a word.
 */
@Composable
internal fun Modifier.doubleTap(onDoubleTap: ((Offset) -> Unit)?): Modifier {
    val action by rememberUpdatedState(onDoubleTap)
    if (onDoubleTap == null) return this
    return pointerInput(Unit) {
        val near = 48.dp.toPx()
        awaitEachGesture {
            val first = awaitFirstDown()
            waitForUpOrCancellation() ?: return@awaitEachGesture
            val second = withTimeoutOrNull(viewConfiguration.doubleTapTimeoutMillis) {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            } ?: return@awaitEachGesture
            if ((second.position - first.position).getDistance() > near) return@awaitEachGesture
            second.consume()
            action?.invoke(second.position)
            waitForUpOrCancellation(PointerEventPass.Initial)?.consume()
        }
    }
}

/** A heart that springs up where they tapped, floats and fades. [count] starts it again. */
@Composable
internal fun HeartBurst(count: Int, at: Offset, modifier: Modifier = Modifier) {
    if (count == 0 || LocalReducedMotion.current) return
    key(count) {
        val time = remember { Animatable(0f) }
        val scale = remember { Animatable(0.2f) }
        LaunchedEffect(Unit) { scale.animateTo(1f, spring(dampingRatio = 0.4f, stiffness = 380f)) }
        LaunchedEffect(Unit) { time.animateTo(1f, tween(BurstMs, easing = LinearEasing)) }
        if (time.value < 1f) {
            Emoji(HEART, 64, modifier.graphicsLayer {
                val leaving = ((time.value - 0.5f) / 0.5f).coerceIn(0f, 1f)
                translationX = at.x - size.width / 2
                translationY = at.y - size.height / 2 - 70.dp.toPx() * leaving * leaving
                scaleX = scale.value * (1f + 0.15f * leaving)
                scaleY = scaleX
                rotationZ = -10f * (1f - scale.value)
                alpha = 1f - leaving
            })
        }
    }
}
