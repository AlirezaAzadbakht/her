package com.her.ui.components

import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection

/**
 * Shape each text in its own script, but keep it on the UI's start edge, so a Persian name in an
 * English row (or the reverse) lines up with its neighbours instead of sticking to the far side.
 * Long paragraphs that should read from their own side pass `textAlign = TextAlign.Start` themselves.
 */
@Composable
fun ownScriptStyle(base: TextStyle = LocalTextStyle.current): TextStyle = base.copy(
    textDirection = TextDirection.Content,
    textAlign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left,
)
