package com.her.ui.memory

import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.her.R
import com.her.core.nowMillis
import com.her.data.db.MemoryCounts
import com.her.data.db.PersonSummary
import com.her.data.db.PersonaTrait
import com.her.data.db.QueryResult
import com.her.data.db.RecentMemory
import com.her.data.db.SqlGuard
import com.her.data.db.TableInfo
import com.her.data.db.Topic
import com.her.domain.Feeling
import com.her.domain.HerFeeling
import com.her.ui.HerViewModel
import com.her.ui.components.HerButton
import com.her.ui.components.HerIconButton
import com.her.ui.components.RowDivider
import com.her.ui.components.SectionTitle
import com.her.ui.components.SkeletonRows
import com.her.ui.components.card
import com.her.ui.components.ownScriptStyle
import com.her.ui.orbs.HerPresence
import com.her.ui.orbs.OrbSize
import com.her.ui.orbs.OrbState
import com.her.ui.orbs.ThinkingOrb
import com.her.ui.theme.ControlShape
import com.her.ui.theme.Her
import com.her.ui.theme.HerMotion
import com.her.ui.theme.rememberEntrance
import com.her.ui.theme.rememberHerHaptics
import com.her.ui.theme.rememberShake
import com.her.ui.theme.rise
import com.her.ui.theme.shake
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Most reads finish in a few milliseconds; loaders only appear for work slow enough to notice.
private const val LoaderGraceMs = 150L
private const val StaggeredRows = 20
private const val TablesPerPage = 6
private const val RowsPerPage = 50

private const val RecentShown = 3
private const val RecentMore = 30

// Title, feeling with the counts, lately, who she is, what she knows, people, the Advanced header, the table page and the query card
// are one item each, so results always start here.
private const val ResultIndex = 9

/** What the person typed and ran, kept by the view model so it survives switching tabs. */
class MemoryScreenState {
    var query by mutableStateOf("")
    var tablePage by mutableIntStateOf(0)
    var result by mutableStateOf<QueryResult?>(null)
    var lastSql by mutableStateOf<String?>(null)
    var resultPage by mutableIntStateOf(0)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SqlNavigatorScreen(vm: HerViewModel) {
    val kept = vm.memoryState
    val browser = vm.sqlBrowser
    val scope = rememberCoroutineScope()
    val haptics = rememberHerHaptics()
    val scheme = MaterialTheme.colorScheme
    val listState = rememberLazyListState()
    val feeling by vm.feeling.collectAsState()
    val blend by vm.feelingBlend.collectAsState()
    val persona by vm.persona.collectAsState()
    var loadedMoments by remember { mutableStateOf<List<com.her.domain.LongTermMemory>>(emptyList()) }
    var shown by rememberSaveable { mutableIntStateOf(RecentShown) }
    val moments = loadedMoments
    val visibleCount = minOf(moments.size, shown)
    val momentRows = if (moments.isEmpty()) 0 else 1 + visibleCount + (if (moments.size > RecentShown) 1 else 0)
    var recent by remember { mutableStateOf<List<RecentMemory>?>(null) }
    var showAllRecent by rememberSaveable { mutableStateOf(false) }
    var counts by remember { mutableStateOf<MemoryCounts?>(null) }
    var topics by remember { mutableStateOf<List<Topic>>(emptyList()) }
    var openTopic by remember { mutableStateOf<Topic?>(null) }
    var people by remember { mutableStateOf<List<PersonSummary>>(emptyList()) }
    var advancedOpen by rememberSaveable { mutableStateOf(false) }
    val appSettings by vm.settings.collectAsState()
    var query by kept::query
    var tables by remember { mutableStateOf<List<TableInfo>>(emptyList()) }
    var tablesLoaded by remember { mutableStateOf(false) }
    var tablePage by kept::tablePage
    var result by kept::result
    var lastSql by kept::lastSql
    var resultPage by kept::resultPage
    var reveal by remember { mutableIntStateOf(0) }
    var expanded by remember { mutableStateOf<Detail?>(null) }
    var forgetting by remember { mutableStateOf<Detail?>(null) }
    var running by remember { mutableStateOf(false) }
    var errorShake by remember { mutableIntStateOf(0) }

    // Read again after each of her replies, since that is when she learns things; the tab stays current while open.
    val latest by vm.latestAssistant.collectAsState()
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(latest?.id, reload) {
        withContext(Dispatchers.IO) {
            loadedMoments = vm.sharedMoments()
            counts = browser.memoryCounts()
            recent = browser.recentMemories(RecentMore)
            topics = browser.knownTopics()
            people = browser.people()
        }
    }
    // Counting every table is the slow part, so it waits until someone opens Advanced.
    LaunchedEffect(advancedOpen) {
        if (advancedOpen && !tablesLoaded) {
            tables = withContext(Dispatchers.IO) { browser.tables() }
            tablesLoaded = true
        }
    }
    // Runs after the result is composed, so its item exists to scroll to.
    LaunchedEffect(reveal) {
        if (reveal > 0) listState.animateScrollToItem(ResultIndex + momentRows)
    }
    val showSkeleton by afterGrace(!tablesLoaded)
    val showRunningOrb by afterGrace(running)

    fun run(sql: String, page: Int = 0) {
        val trimmed = sql.trim()
        if (trimmed.isBlank() || running) return
        scope.launch {
            running = true
            try {
                lastSql = trimmed
                resultPage = page
                val next = withContext(Dispatchers.IO) { browser.query(trimmed, rowCap = RowsPerPage, offset = page * RowsPerPage) }
                result = next
                if (next.error != null) {
                    haptics.reject()
                    errorShake += 1
                }
                reveal += 1
                tables = withContext(Dispatchers.IO) { browser.tables() }
            } finally {
                running = false
            }
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "title") {
            Text(
                stringResource(R.string.tab_memory),
                color = scheme.onBackground,
                style = ownScriptStyle(MaterialTheme.typography.headlineMedium),
                modifier = Modifier.padding(bottom = 4.dp).semantics { heading() },
            )
        }
        item(key = "feeling") {
            FeelingNow(feeling, blend, counts, Modifier.padding(bottom = 12.dp))
        }
        if (moments.isNotEmpty()) {
            item(key = "moments") { SectionTitle(stringResource(R.string.shared_moments)) }
            items(visibleCount, key = { moments[it].id }) { index ->
                val moment = moments[index]
                val title = stringResource(R.string.shared_moments)
                Column(Modifier.card()) {
                    RecentRow(RecentMemory("moment", moment.content, moment.createdAt, moment.createdAt, moment.id), nowMillis()) {
                        expanded = Detail(title, moment.content, moment.id)
                    }
                }
            }
            if (moments.size > RecentShown) item(key = "more-moments") {
                val more = shown < moments.size
                Text(
                    stringResource(if (more) R.string.show_more else R.string.show_less),
                    color = scheme.primary, fontSize = 13.sp,
                    modifier = Modifier.fillMaxWidth().clickable { shown = if (more) shown + RecentMore else RecentShown }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }
        item(key = "recent") {
            Column {
                val lately = stringResource(R.string.lately)
                SectionTitle(lately, Modifier.padding(bottom = 8.dp))
                val items = recent
                when {
                    items == null -> Spacer(Modifier.height(48.dp))
                    items.isEmpty() -> Text(
                        stringResource(R.string.lately_empty),
                        color = scheme.onSurfaceVariant,
                        style = ownScriptStyle(MaterialTheme.typography.bodySmall),
                        modifier = Modifier.padding(start = 6.dp),
                    )
                    else -> Column(Modifier.card()) {
                        val now = nowMillis()
                        items.take(if (showAllRecent) RecentMore else RecentShown)
                            .forEachIndexed { index, memory ->
                                if (index > 0) RowDivider(RowInset)
                                RecentRow(memory, now) { expanded = Detail(lately, memory.content, memory.id) }
                            }
                        if (items.size > RecentShown) {
                            RowDivider(RowInset)
                            Text(
                                stringResource(if (showAllRecent) R.string.show_less else R.string.show_more),
                                color = scheme.primary,
                                style = ownScriptStyle(MaterialTheme.typography.labelLarge),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showAllRecent = !showAllRecent }
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                            )
                        }
                    }
                }
            }
        }
        item(key = "persona") {
            PersonaWeb(persona, Modifier.padding(top = 8.dp, bottom = 12.dp))
        }
        item(key = "topics") {
            if (topics.isNotEmpty()) {
                Column(Modifier.padding(top = 8.dp, bottom = 12.dp)) {
                    SectionTitle(stringResource(R.string.what_she_knows), Modifier.padding(bottom = 4.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        topics.forEach { topic ->
                            val open = openTopic == topic
                            TopicChip(topicName(topic.name), topic.items.size, open) {
                                openTopic = if (open) null else topic
                            }
                        }
                    }
                    openTopic?.let { topic ->
                        Column(Modifier.padding(top = 8.dp).card()) {
                            topic.items.forEachIndexed { index, item ->
                                if (index > 0) RowDivider(RowInset)
                                Text(
                                    item,
                                    color = scheme.onBackground,
                                    style = ownScriptStyle(MaterialTheme.typography.bodyLarge),
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { expanded = Detail(topicName(topic.name), item, topic.ids.getOrNull(index)) }
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
        item(key = "people") {
            if (people.isNotEmpty()) {
                Column(Modifier.padding(bottom = 12.dp)) {
                    SectionTitle(stringResource(R.string.people_she_knows), Modifier.padding(bottom = 8.dp))
                    Column(Modifier.card()) {
                        val now = nowMillis()
                        people.forEachIndexed { index, person ->
                            if (index > 0) RowDivider(RowInset)
                            PersonRow(person, now) { expanded = Detail(person.name, person.details) }
                        }
                    }
                }
            }
        }
        // The raw tables are for whoever builds or debugs her, not for everyday reading.
        if (!appSettings.developerMode) return@LazyColumn
        item(key = "advanced") {
            AdvancedHeader(advancedOpen) { advancedOpen = !advancedOpen }
        }
        if (!advancedOpen) return@LazyColumn
        item(key = "tables") {
            Column(Modifier.animateItem()) {
                Label(stringResource(R.string.database), Modifier.padding(top = 4.dp, bottom = 4.dp))
                if (!tablesLoaded) {
                    if (showSkeleton) SkeletonRows(TablesPerPage, Modifier.padding(vertical = 8.dp))
                } else {
                    val pages = tables.chunked(TablesPerPage)
                    val page = tablePage.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
                    pages.getOrNull(page)?.forEach { table ->
                        CountRow(table.name, table.rowCount, monospace = true) {
                            val sql = "SELECT * FROM ${SqlGuard.quoteIdent(table.name)} ORDER BY rowid DESC"
                            query = sql
                            run(sql)
                        }
                    }
                    if (pages.size > 1) {
                        Pager(
                            "${page + 1} / ${pages.size}",
                            hasPrev = page > 0,
                            hasNext = page < pages.size - 1,
                            onPrev = { tablePage = page - 1 },
                            onNext = { tablePage = page + 1 },
                        )
                    }
                }
            }
        }
        item(key = "query") {
            Column(
                Modifier
                    .animateItem()
                    .card()
                    .padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 8.dp),
            ) {
                // SQL reads left to right whatever the app's language.
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = scheme.onBackground,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                        ),
                        cursorBrush = SolidColor(scheme.primary),
                        modifier = Modifier.fillMaxWidth().padding(end = 8.dp),
                        minLines = 3,
                        decorationBox = { inner ->
                            Box {
                                if (query.isEmpty()) {
                                    Text("SELECT …", color = scheme.onSurfaceVariant, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                                }
                                inner()
                            }
                        },
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    HerButton(
                        stringResource(R.string.run),
                        onClick = { run(query) },
                        enabled = query.isNotBlank(),
                        loading = running,
                        loadingOrb = OrbState.Searching,
                    )
                }
            }
        }
        // Once a result is showing, the Run button's orb carries progress, so the result stays at ResultIndex.
        if (showRunningOrb && result == null) {
            item(key = "running") {
                Box(Modifier.fillMaxWidth().padding(vertical = 24.dp).animateItem(), contentAlignment = Alignment.Center) {
                    ThinkingOrb(OrbState.Searching, size = OrbSize.Px64, displaySize = 72.dp)
                }
            }
        }
        val current = result
        if (current != null) {
            item(key = "result-label") {
                Label(
                    if (current.error != null) stringResource(R.string.error) else stringResource(R.string.result_page, resultPage + 1),
                    Modifier.padding(top = 16.dp).animateItem(),
                    color = if (current.error != null) scheme.error else null,
                )
            }
            if (current.error != null) {
                item(key = "result-error") {
                    val shake = rememberShake(errorShake)
                    val shape = ControlShape
                    Text(
                        current.error,
                        color = scheme.error,
                        fontSize = 13.sp,
                        modifier = Modifier
                            .animateItem()
                            .shake(shake)
                            .fillMaxWidth()
                            .clip(shape)
                            .border(1.dp, scheme.error.copy(alpha = 0.35f), shape)
                            .padding(12.dp),
                    )
                }
            } else {
                item(key = "result-grid") {
                    ResultGrid(current, Modifier.animateItem(), onCell = { expanded = Detail(null, it) })
                }
                if (resultPage > 0 || current.truncated) {
                    item(key = "result-pager") {
                        Pager(
                            "${resultPage + 1}",
                            hasPrev = resultPage > 0 && !running,
                            hasNext = current.truncated && !running,
                            onPrev = { lastSql?.let { run(it, resultPage - 1) } },
                            onNext = { lastSql?.let { run(it, resultPage + 1) } },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }
        }
    }

    forgetting?.let { detail ->
        AlertDialog(
            onDismissRequest = { forgetting = null },
            title = { Text(stringResource(R.string.forget_this_title)) },
            text = { Text(stringResource(R.string.forget_this_text)) },
            confirmButton = {
                TextButton(onClick = {
                    val id = detail.forgetId ?: return@TextButton
                    forgetting = null
                    expanded = null
                    haptics.confirm()
                    vm.forgetMemory(id) { reload += 1 }
                }) { Text(stringResource(R.string.forget)) }
            },
            dismissButton = { TextButton(onClick = { forgetting = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    expanded?.let { detail ->
        ModalBottomSheet(
            onDismissRequest = { expanded = null },
            containerColor = scheme.surfaceContainerHigh,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp)
                    .padding(bottom = 28.dp),
            ) {
                Label(detail.title ?: stringResource(R.string.value))
                Spacer(Modifier.height(8.dp))
                SelectionContainer {
                    // A cell is data, in monospace; a memory reads as her words.
                    if (detail.title == null) {
                        Text(detail.value, color = scheme.onBackground, fontFamily = FontFamily.Monospace, fontSize = 13.sp, textAlign = TextAlign.Start)
                    } else {
                        Text(detail.value, color = scheme.onBackground, style = ownScriptStyle(MaterialTheme.typography.bodyLarge), textAlign = TextAlign.Start)
                    }
                }
                // Wrong or not theirs to keep: forgetting here is the same as asking her to forget it.
                if (detail.forgetId != null) {
                    Spacer(Modifier.height(12.dp))
                    TextButton(onClick = { forgetting = detail }) { Text(stringResource(R.string.forget_this), color = scheme.error) }
                }
            }
        }
    }
}

/** True only once [active] has held for the grace period, so fast work never flashes a loader. */
@Composable
private fun afterGrace(active: Boolean): State<Boolean> = produceState(initialValue = false, active) {
    if (active) {
        delay(LoaderGraceMs)
        value = true
    } else {
        value = false
    }
}

/** Lines a divider up with the words of the rows it sits between. */
private val RowInset = Modifier.padding(start = 16.dp)

@Composable
private fun Label(text: String, modifier: Modifier = Modifier, color: Color? = null) {
    Text(
        text,
        color = color ?: MaterialTheme.colorScheme.onSurfaceVariant,
        style = ownScriptStyle(MaterialTheme.typography.titleSmall),
        modifier = modifier.semantics { heading() },
    )
}

/** What the bottom sheet shows: a memory under its section's [title], or a query cell (no title) in monospace. */
private data class Detail(val title: String?, val value: String, val forgetId: String? = null)

private fun topicName(key: String) = key.replace('_', ' ').replaceFirstChar { it.uppercase() }

@Composable
private fun RecentRow(memory: RecentMemory, now: Long, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val verb = when {
        memory.kind == "moment" -> stringResource(R.string.your_words)
        memory.updatedAt - memory.createdAt > DateUtils.MINUTE_IN_MILLIS -> stringResource(R.string.memory_updated)
        memory.kind == "learnt" -> stringResource(R.string.memory_learnt)
        memory.kind == "noted" -> stringResource(R.string.memory_noted)
        else -> stringResource(R.string.memory_remembered)
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        val small = ownScriptStyle(MaterialTheme.typography.bodySmall)
        Text(
            memory.content,
            color = scheme.onBackground,
            style = ownScriptStyle(MaterialTheme.typography.bodyLarge),
            maxLines = if (memory.kind == "moment") 3 else 2,
            overflow = TextOverflow.Ellipsis,
        )
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(verb, color = scheme.primary, style = small, modifier = Modifier.weight(1f))
            Text(
                DateUtils.getRelativeTimeSpanString(memory.updatedAt, now, DateUtils.MINUTE_IN_MILLIS).toString(),
                color = scheme.onSurfaceVariant,
                style = small,
            )
        }
    }
}

/** How she feels and why, with what she holds in numbers under it. */
@Composable
private fun FeelingNow(feeling: HerFeeling?, blend: List<Pair<Feeling, Double>>, counts: MemoryCounts?, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val main = feeling?.feeling ?: Feeling.CALM
    val second = blend.map { it.first }.firstOrNull { it != main && it != Feeling.CALM }
    val palette = Her.colors.feelingPalettes.getValue(main)
    Column(modifier.card().padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            HerPresence(OrbState.Breathing, orbSize = 44.dp, energy = 0.35f, paused = true, palette = palette)
            Column(Modifier.weight(1f)) {
                Label(stringResource(R.string.how_she_feels))
                Crossfade(main, label = "feeling") { shown ->
                    Text(stringResource(shown.word()), style = ownScriptStyle(MaterialTheme.typography.headlineMedium), color = scheme.onBackground)
                }
                if (second != null) {
                    Text(
                        stringResource(R.string.feeling_second, stringResource(second.word()).lowercase()),
                        color = scheme.onSurfaceVariant,
                        style = ownScriptStyle(MaterialTheme.typography.bodySmall),
                    )
                }
            }
        }
        Text(
            feeling?.note?.takeIf { it.isNotBlank() } ?: stringResource(R.string.feeling_none),
            color = scheme.onBackground,
            style = ownScriptStyle(MaterialTheme.typography.bodyMedium),
            textAlign = TextAlign.Start,
            modifier = Modifier.padding(top = 14.dp),
        )
        counts?.let { Glance(it, Modifier.padding(top = 14.dp)) }
    }
}

@StringRes
internal fun Feeling.word(): Int = when (this) {
    Feeling.CALM -> R.string.feeling_calm
    Feeling.CURIOUS -> R.string.feeling_curious
    Feeling.PLAYFUL -> R.string.feeling_playful
    Feeling.TENDER -> R.string.feeling_tender
    Feeling.GLAD -> R.string.feeling_glad
    Feeling.CONCERNED -> R.string.feeling_concerned
    Feeling.WISTFUL -> R.string.feeling_wistful
    Feeling.HOPEFUL -> R.string.feeling_hopeful
    Feeling.PENSIVE -> R.string.feeling_pensive
    Feeling.RELIEVED -> R.string.feeling_relieved
}

/** A trait's name in the app's language; one she grows later that has no translation shows as stored. */
@Composable
private fun traitName(trait: String): String = when (trait) {
    "warmth" -> stringResource(R.string.trait_warmth)
    "playfulness" -> stringResource(R.string.trait_playfulness)
    "curiosity" -> stringResource(R.string.trait_curiosity)
    "directness" -> stringResource(R.string.trait_directness)
    "patience" -> stringResource(R.string.trait_patience)
    "expressiveness" -> stringResource(R.string.trait_expressiveness)
    else -> trait
}

/** Her six traits as a web: the dashed outline is who her name made her, the fill is who she is now. */
@Composable
private fun PersonaWeb(traits: List<PersonaTrait>, modifier: Modifier = Modifier) {
    if (traits.isEmpty()) return
    val scheme = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.bodySmall.copy(color = scheme.onSurfaceVariant)
    val names = traits.map { traitName(it.trait) }
    val described = traits.mapIndexed { i, it -> stringResource(R.string.trait_percent, names[i], (it.value * 100).roundToInt()) }
        .joinToString()
    val working = traits.mapIndexedNotNull { i, it ->
        val target = it.target ?: return@mapIndexedNotNull null
        stringResource(if (target > it.value) R.string.persona_more else R.string.persona_less, names[i])
    }.joinToString(" ")
    Column(modifier.fillMaxWidth()) {
        SectionTitle(stringResource(R.string.who_she_is), Modifier.padding(bottom = 8.dp))
        Column(Modifier.card().padding(16.dp)) {
            Canvas(
                Modifier.fillMaxWidth().height(240.dp).semantics {
                    contentDescription = described
                },
            ) {
                val center = Offset(size.width / 2, size.height / 2)
                val radius = minOf(size.width, size.height) / 2 - 28.dp.toPx()
                fun point(i: Int, r: Float): Offset {
                    val angle = -PI / 2 + 2 * PI * i / traits.size
                    return center + Offset((cos(angle) * r).toFloat(), (sin(angle) * r).toFloat())
                }
                fun polygon(values: List<Double>) = Path().apply {
                    values.forEachIndexed { i, v -> point(i, radius * v.toFloat()).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }
                    close()
                }
                val grid = scheme.onSurfaceVariant.copy(alpha = 0.18f)
                for (ring in 1..3) drawPath(polygon(List(traits.size) { ring / 3.0 }), grid, style = Stroke(1.dp.toPx()))
                traits.indices.forEach { drawLine(grid, center, point(it, radius), 1.dp.toPx()) }
                drawPath(
                    polygon(traits.map { it.seed }),
                    scheme.onSurfaceVariant.copy(alpha = 0.5f),
                    style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))),
                )
                val now = polygon(traits.map { it.value })
                drawPath(now, scheme.primary.copy(alpha = 0.22f))
                drawPath(now, scheme.primary, style = Stroke(2.dp.toPx()))
                traits.forEachIndexed { i, trait ->
                    val label = measurer.measure(names[i], labelStyle)
                    drawText(label, topLeft = point(i, radius + 16.dp.toPx()) - Offset(label.size.width / 2f, label.size.height / 2f))
                }
            }
            val grown = traits.any { it.value != it.seed }
            Text(
                "${stringResource(if (grown) R.string.persona_grown else R.string.persona_seed)} $working".trim(),
                color = scheme.onSurfaceVariant,
                style = ownScriptStyle(MaterialTheme.typography.bodySmall),
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun Pager(
    label: String,
    hasPrev: Boolean,
    hasNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().padding(top = 4.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The chevron points to the next page and mirrors with the layout; turned round, it points back.
        HerIconButton(R.drawable.ic_chevron, stringResource(R.string.previous_page), Modifier.rotate(180f), hasPrev, MaterialTheme.colorScheme.primary, onPrev)
        Text(
            label,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontFamily = FontFamily.Monospace,
            // "1 / 6" is all neutral characters, which an RTL line would lay out backwards.
            style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr),
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        HerIconButton(R.drawable.ic_chevron, stringResource(R.string.next_page), enabled = hasNext, tint = MaterialTheme.colorScheme.primary, onClick = onNext)
    }
}

@Composable
private fun CountRow(
    text: String,
    count: Int,
    modifier: Modifier = Modifier,
    monospace: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = Her.colors
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(ControlShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            color = scheme.onBackground,
            fontFamily = if (monospace) FontFamily.Monospace else null,
            fontSize = if (monospace) 13.sp else 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            "$count",
            color = scheme.primary,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            modifier = Modifier
                .clip(CircleShape)
                .background(colors.glassFill)
                .padding(horizontal = 10.dp, vertical = 3.dp),
        )
    }
}

/** Points down when its section is open. */
@Composable
private fun Chevron(open: Boolean, modifier: Modifier = Modifier) {
    // Clockwise turns it down left to right, and the other way when the icon is mirrored.
    val turn = if (!open) 0f else if (LocalLayoutDirection.current == LayoutDirection.Rtl) -90f else 90f
    Icon(painterResource(R.drawable.ic_chevron), null, modifier.size(18.dp).rotate(turn), tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** The counts as one wrapping line: "128 memories · 14 insights · …", skipping the empty ones. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Glance(counts: MemoryCounts, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val stats = listOf(
        counts.remembered to R.string.stat_memories,
        counts.learnt to R.string.stat_insights,
        counts.noted to R.string.stat_notes,
        counts.people to R.string.stat_people,
        counts.dates to R.string.stat_dates,
    ).filter { it.first > 0 }
    if (stats.isEmpty()) return
    FlowRow(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.Bottom,
    ) {
        stats.forEach { (n, label) ->
            Row(verticalAlignment = Alignment.Bottom) {
                Text("$n", color = scheme.onBackground, style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(label).lowercase(),
                    color = scheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(start = 4.dp, bottom = 1.dp),
                )
            }
        }
    }
}

/** A topic as a pill with its count; the open one is filled. A 40dp pill inside a 48dp target. */
@Composable
private fun TopicChip(text: String, count: Int, open: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val ink = if (open) scheme.onPrimary else scheme.onBackground
    Row(
        Modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 4.dp)
            .heightIn(min = 40.dp)
            .background(if (open) scheme.primary else scheme.onSurfaceVariant.copy(alpha = 0.12f), CircleShape)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = ink, style = ownScriptStyle(MaterialTheme.typography.labelLarge), maxLines = 1)
        Text("$count", color = if (open) ink else scheme.primary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun PersonRow(person: PersonSummary, now: Long, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(person.name, color = scheme.onBackground, style = ownScriptStyle(MaterialTheme.typography.bodyLarge), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            person.lastMentioned?.let {
                Text(
                    DateUtils.getRelativeTimeSpanString(it, now, DateUtils.MINUTE_IN_MILLIS).toString(),
                    color = scheme.onSurfaceVariant,
                    style = ownScriptStyle(MaterialTheme.typography.bodySmall),
                )
            }
        }
        person.relationship?.let {
            Text(it, color = scheme.primary, style = ownScriptStyle(MaterialTheme.typography.bodySmall), modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
private fun AdvancedHeader(open: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .padding(top = 12.dp)
            .card()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Label(stringResource(R.string.advanced))
            Text(stringResource(R.string.advanced_memory_hint), color = MaterialTheme.colorScheme.onSurfaceVariant, style = ownScriptStyle(MaterialTheme.typography.bodySmall))
        }
        Chevron(open)
    }
}

@Composable
private fun ResultGrid(result: QueryResult, modifier: Modifier = Modifier, onCell: (String) -> Unit) {
    val hScroll = rememberScrollState()
    val scheme = MaterialTheme.colorScheme
    val zebra = scheme.onSurfaceVariant.copy(alpha = 0.06f)
    Column(modifier.horizontalScroll(hScroll)) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            result.columns.forEach { col ->
                Text(
                    col,
                    color = scheme.primary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    modifier = Modifier.widthIn(min = 96.dp, max = 220.dp),
                )
            }
        }
        if (result.rows.isEmpty()) {
            Text(
                stringResource(R.string.no_rows),
                color = scheme.onSurfaceVariant,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
        result.rows.forEachIndexed { index, row ->
            val entrance = if (index < StaggeredRows) {
                rememberEntrance(key = result, delayMillis = index * 25, durationMillis = HerMotion.Standard)
            } else {
                null
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .then(if (entrance != null) Modifier.rise(entrance, 6.dp) else Modifier)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (index % 2 == 0) zebra else Color.Transparent)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                row.forEach { cell ->
                    Text(
                        (cell ?: "∅").take(48),
                        color = if (cell == null) scheme.onSurfaceVariant else scheme.onBackground,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        maxLines = 1,
                        modifier = Modifier
                            .widthIn(min = 96.dp, max = 220.dp)
                            .clickable { onCell(cell ?: "null") },
                    )
                }
            }
        }
    }
}
