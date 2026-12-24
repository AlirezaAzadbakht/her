package com.her.ui.her

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.her.R
import com.her.companion.ActivityEdit
import com.her.companion.PIN_LIMIT
import com.her.core.nowMillis
import com.her.data.db.CompanionRecord
import com.her.ui.HerViewModel
import com.her.ui.components.ownScriptStyle
import com.her.ui.markdown.markdownToPlain
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class Idea(val label: Int, val draft: Int) {
    BOOK(R.string.together_book, R.string.together_read_draft),
    FILM(R.string.together_film, R.string.together_film_draft),
    WALK(R.string.together_walk, R.string.together_walk_draft),
    STORY(R.string.together_story, R.string.together_story_draft),
    TALK(R.string.together_talk, R.string.together_talk_draft),
}

private fun minutesIn(ms: Long) = ((ms + 59999) / 60000).coerceAtLeast(0).toInt()

@Composable
private fun minutesLeft(until: Long): Int {
    // Counted before the first frame, or a running timer shows as off for a moment.
    val left by produceState(minutesIn(until - nowMillis()), until) {
        do {
            val ms = until - nowMillis()
            value = minutesIn(ms)
            if (ms <= 0) break
            delay((ms - 1) % 60000 + 1)
        } while (true)
    }
    return left
}

@Composable
internal fun TogetherButton(until: Long, open: () -> Unit) {
    val left = minutesLeft(until)
    if (left > 0) {
        TextButton(onClick = open) {
            Icon(painterResource(R.drawable.ic_together), stringResource(R.string.together_quiet), Modifier.size(19.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.together_minutes, left), style = MaterialTheme.typography.labelSmall)
        }
        return
    }
    val configuration = LocalConfiguration.current
    if (configuration.screenWidthDp >= 360 && configuration.fontScale <= 1.1f) {
        TextButton(onClick = open, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)) {
            Icon(painterResource(R.drawable.ic_together), null, Modifier.size(20.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.together), style = MaterialTheme.typography.labelMedium)
        }
    } else {
        IconButton(onClick = open) {
            Icon(painterResource(R.drawable.ic_together), stringResource(R.string.together),
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun TogetherSheet(vm: HerViewModel, onClose: () -> Unit, compose: (String) -> Unit) {
    val activities by vm.sharedActivities.collectAsState()
    val settings by vm.settings.collectAsState()
    TogetherPanel(activities, settings.quietCompanyUntil, onClose, compose,
        setQuiet = { until -> vm.updateSettings { it.copy(quietCompanyUntil = until) } },
        lastReply = vm::lastActivityReply, editActivity = vm::changeActivity)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun TogetherPanel(
    activities: List<CompanionRecord>,
    quietUntil: Long,
    onClose: () -> Unit,
    compose: (String) -> Unit,
    setQuiet: (Long) -> Unit,
    lastReply: suspend (CompanionRecord) -> String?,
    editActivity: suspend (CompanionRecord, ActivityEdit, String) -> Boolean,
) {
    val left = minutesLeft(quietUntil)
    val scheme = MaterialTheme.colorScheme
    val ordered = remember(activities) { activities.sortedByDescending { it.data().optString("status") == "ACTIVE" } }
    var all by rememberSaveable { mutableStateOf(false) }
    val scroll = rememberScrollState()
    LaunchedEffect(left > 0) { if (left > 0) scroll.scrollTo(0) }
    var media by rememberSaveable { mutableStateOf<Idea?>(null) }
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        val selected = media
        if (selected != null) {
            MediaForm(selected, { media = null }, compose)
            return@ModalBottomSheet
        }
        Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(painterResource(R.drawable.ic_together), null, Modifier.size(28.dp), tint = scheme.primary)
                Text(stringResource(R.string.together), style = MaterialTheme.typography.headlineSmall)
            }
            if (left > 0) {
                FilledTonalButton(onClick = { setQuiet(0L) }) {
                    Text(stringResource(R.string.together_end_quiet) + " · " + stringResource(R.string.together_left, left))
                }
            }
            if (activities.isNotEmpty()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.together_saved), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (ordered.size > 1) TextButton(onClick = { all = !all }) {
                        Text(if (all) stringResource(R.string.show_less) else stringResource(R.string.together_all, ordered.size))
                    }
                }
                (if (all) ordered else ordered.take(1)).forEach { row ->
                    key(row.id) {
                        Bookmark(row, expanded == row.id, {
                            expanded = if (expanded == row.id) null else row.id
                        }, compose, lastReply, editActivity)
                    }
                }
            }
            Text(stringResource(R.string.together_new), Modifier.padding(top = 5.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.together_hint), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Idea.entries.forEach { idea ->
                    val text = stringResource(idea.draft)
                    FilledTonalButton(onClick = {
                        if (idea == Idea.BOOK || idea == Idea.FILM) media = idea else compose(text)
                    }) {
                        Text(stringResource(idea.label))
                    }
                }
            }
            if (left == 0) {
                Text(stringResource(R.string.together_quiet), Modifier.padding(top = 5.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.together_quiet_hint), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(10, 30, 60).forEach { minutes ->
                        OutlinedButton(onClick = { setQuiet(nowMillis() + minutes * 60000L) },
                            modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)) {
                            Text(stringResource(R.string.together_minutes, minutes))
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun MediaForm(idea: Idea, cancel: () -> Unit, compose: (String) -> Unit) {
    var title by rememberSaveable { mutableStateOf("") }
    var place by rememberSaveable { mutableStateOf("") }
    val draft = stringResource(idea.draft, title.trim(), place.trim())
    Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(idea.label), style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(title, { title = it.take(80) }, Modifier.fillMaxWidth(), textStyle = ownScriptStyle(), singleLine = true,
            label = { Text(stringResource(R.string.together_title)) })
        OutlinedTextField(place, { place = it }, Modifier.fillMaxWidth(), textStyle = ownScriptStyle(), maxLines = 3,
            label = { Text(stringResource(if (idea == Idea.BOOK) R.string.together_page else R.string.together_scene)) })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = cancel) { Text(stringResource(R.string.cancel)) }
            FilledTonalButton(onClick = { compose(draft) }, enabled = title.isNotBlank() && place.isNotBlank()) {
                Text(stringResource(R.string.together_prepare))
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Bookmark(
    row: CompanionRecord, expanded: Boolean, toggle: () -> Unit, compose: (String) -> Unit,
    lastReply: suspend (CompanionRecord) -> String?,
    editActivity: suspend (CompanionRecord, ActivityEdit, String) -> Boolean,
) {
    val data = remember(row) { row.data() }
    val title = data.getString("title")
    val draft = stringResource(R.string.together_draft, title)
    val active = data.getString("status") == "ACTIVE"
    val idea = Idea.entries.find { it.name == data.optString("mode") }
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var editing by rememberSaveable(expanded) { mutableStateOf<ActivityEdit?>(null) }
    var failed by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    fun change(edit: ActivityEdit, note: String = "") {
        if (saving) return
        saving = true
        scope.launch {
            failed = !editActivity(row, edit, note)
            saving = false
            if (!failed) editing = null
        }
    }

    Surface(shape = RoundedCornerShape(20.dp), color = scheme.surfaceContainerHigh) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(Modifier.fillMaxWidth().clickable(onClick = toggle)) {
                Text(listOfNotNull(idea?.let { stringResource(it.label) },
                    stringResource(if (active) R.string.together_active else R.string.together_paused)).joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                Text(title, style = ownScriptStyle(MaterialTheme.typography.titleMedium), fontWeight = FontWeight.SemiBold)
                data.optString("bookmark").takeIf { it.isNotBlank() }?.let {
                    Text(it, style = ownScriptStyle(MaterialTheme.typography.bodyMedium), color = scheme.onSurfaceVariant,
                        maxLines = if (expanded) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (expanded) {
                data.optString("pin").takeIf { it.isNotBlank() }?.let {
                    Text(stringResource(R.string.together_pin), color = scheme.primary, style = MaterialTheme.typography.labelMedium)
                    Text(it, style = ownScriptStyle())
                }
                val reply by produceState<String?>(null, row.version) { value = lastReply(row) }
                reply?.let {
                    Text(stringResource(R.string.together_last), color = scheme.primary, style = MaterialTheme.typography.labelMedium)
                    Text(markdownToPlain(it), style = ownScriptStyle(MaterialTheme.typography.bodyMedium))
                }
            }
            val edit = editing
            if (edit != null && expanded) {
                val pin = edit == ActivityEdit.PIN
                var note by rememberSaveable(edit) { mutableStateOf(data.optString("pin")) }
                if (pin) OutlinedTextField(value = note, onValueChange = { note = it.take(PIN_LIMIT) }, textStyle = ownScriptStyle(),
                    label = { Text(stringResource(R.string.together_pin)) },
                    placeholder = { Text(stringResource(R.string.together_pin_hint)) }, minLines = 3, maxLines = 6,
                    supportingText = { Text("${note.length}/$PIN_LIMIT") })
                else Text(stringResource(R.string.together_confirm, title))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { editing = null }) { Text(stringResource(R.string.cancel)) }
                    FilledTonalButton(onClick = { change(edit, note) }, enabled = !saving) {
                        Text(stringResource(if (pin) R.string.save else R.string.delete))
                    }
                }
            } else FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                FilledTonalButton(onClick = { compose(draft) }, contentPadding = PaddingValues(horizontal = 12.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = scheme.primary.copy(alpha = 0.15f), contentColor = scheme.onSurface)) { Text(stringResource(R.string.together_continue)) }
                TextButton(onClick = toggle, colors = ButtonDefaults.textButtonColors(contentColor = scheme.onSurface)) { Text(stringResource(if (expanded) R.string.show_less else R.string.show_more)) }
                if (active) TextButton(onClick = { change(ActivityEdit.PAUSE) }, enabled = !saving, colors = ButtonDefaults.textButtonColors(contentColor = scheme.onSurface)) {
                    Text(stringResource(R.string.together_pause))
                }
                if (expanded) {
                    TextButton(onClick = { editing = ActivityEdit.PIN }) { Text(stringResource(R.string.together_pin)) }
                    TextButton(onClick = { editing = ActivityEdit.CLEAR }) {
                        Text(stringResource(R.string.together_clear), color = scheme.error)
                    }
                }
            }
            if (failed) Text(stringResource(R.string.lists_save_failed), color = scheme.error)
        }
    }
}
