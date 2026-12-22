package com.her.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.her.ui.theme.CardShape
import com.her.ui.theme.Her

/** A titled card, with an optional one-line [description] under the title. */
@Composable
fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth()) {
        SectionTitle(title, Modifier.padding(bottom = if (description == null) 8.dp else 0.dp))
        if (description != null) {
            Text(
                description,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(start = 6.dp, bottom = 10.dp),
            )
        }
        Column(
            modifier = Modifier.card().padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            content = content,
        )
    }
}

/** The heading over a card or a group of rows. */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        color = MaterialTheme.colorScheme.onBackground,
        style = ownScriptStyle(MaterialTheme.typography.titleSmall),
        modifier = modifier.padding(start = 6.dp).semantics { heading() },
    )
}

@Composable
fun Modifier.card(): Modifier = fillMaxWidth().clip(CardShape).background(Her.colors.glassFill)

/** A hairline between two rows of a card. */
@Composable
fun RowDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(modifier, thickness = 1.dp, color = Her.colors.glassStroke)
}
