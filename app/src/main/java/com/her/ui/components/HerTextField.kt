package com.her.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.her.R
import com.her.ui.theme.ControlShape
import com.her.ui.theme.Her
import com.her.ui.theme.HerMotion
import com.her.ui.theme.rememberShake
import com.her.ui.theme.shake

/**
 * A filled field whose label and edge warm on focus. [shakeTrigger] shakes the field each time it increases.
 * With [labelInside] the label is a hint in the empty box, for a field that stands alone; [trailing] sits at its end.
 */
@Composable
fun HerTextField(
    label: String,
    value: String,
    secret: Boolean = false,
    keyboard: KeyboardType = if (secret) KeyboardType.Password else KeyboardType.Uri,
    modifier: Modifier = Modifier,
    error: Boolean = false,
    shakeTrigger: Int = 0,
    onDone: (() -> Unit)? = null,
    labelInside: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    onChange: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val labelColor by animateColorAsState(
        targetValue = when {
            error -> scheme.error
            focused -> scheme.primary
            else -> scheme.onSurfaceVariant
        },
        animationSpec = tween(HerMotion.Standard),
        label = "field-label",
    )
    val edge by animateColorAsState(
        targetValue = when {
            error -> scheme.error
            focused -> scheme.primary
            else -> scheme.outlineVariant
        },
        animationSpec = tween(HerMotion.Standard),
        label = "field-edge",
    )
    val shake = rememberShake(shakeTrigger)
    // A pasted key can be checked for typos: the most common reason a connection fails.
    var revealed by remember { mutableStateOf(false) }
    val style = MaterialTheme.typography.bodyLarge.copy(color = scheme.onBackground)
    Column(modifier.fillMaxWidth().padding(bottom = 14.dp).shake(shake)) {
        if (!labelInside) {
            Text(label, color = labelColor, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
        }
        Row(
            Modifier
                .fillMaxWidth()
                .clip(ControlShape)
                // On its own it is a card; inside a card it needs to stand off it.
                .background(if (labelInside) Her.colors.glassFill else scheme.onSurfaceVariant.copy(alpha = 0.1f))
                .border(1.dp, edge, ControlShape),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                value = value,
                onValueChange = onChange,
                textStyle = style,
                cursorBrush = SolidColor(scheme.primary),
                visualTransformation = if (secret && !revealed) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = if (onDone != null) ImeAction.Done else ImeAction.Unspecified),
                keyboardActions = KeyboardActions(onDone = onDone?.let { done -> { done() } }),
                singleLine = true,
                interactionSource = interaction,
                // The label above is a separate Text; this ties it to the field for TalkBack.
                modifier = Modifier.weight(1f).semantics { contentDescription = label },
                // Padded in here, so a tap anywhere in the box lands on the field.
                decorationBox = { inner ->
                    Box(Modifier.heightIn(min = 50.dp).padding(horizontal = 14.dp, vertical = 12.dp), contentAlignment = Alignment.CenterStart) {
                        if (labelInside && value.isEmpty()) {
                            Text(label, style = style, color = scheme.onSurfaceVariant, maxLines = 1, modifier = Modifier.clearAndSetSemantics {})
                        }
                        inner()
                    }
                },
            )
            if (secret) {
                Text(
                    stringResource(if (revealed) R.string.hide_secret else R.string.show_secret),
                    color = scheme.primary,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier
                        .clip(ControlShape)
                        .clickable(role = Role.Button) { revealed = !revealed }
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                )
            }
            trailing?.invoke()
        }
    }
}
