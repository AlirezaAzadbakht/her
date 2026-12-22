package com.her.ui.lists

import android.content.Intent
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.her.R
import com.her.agent.prompt.Identity
import com.her.core.JalaliDate
import com.her.core.nowMillis
import com.her.data.repository.HerRepository
import com.her.domain.DEFAULT_LIST
import com.her.domain.FollowUp
import com.her.domain.GroceryItem
import com.her.domain.GroceryStatus
import com.her.domain.MAX_ITEM_LENGTH
import com.her.domain.ProjectStatus
import com.her.domain.REPEATS
import com.her.domain.TaskItem
import com.her.domain.TaskStatus
import com.her.domain.dueAgain
import com.her.domain.listName
import com.her.ui.HerViewModel
import com.her.ui.components.HerButton
import com.her.ui.components.HerIconButton
import com.her.ui.components.HerTextField
import com.her.ui.components.RowDivider
import com.her.ui.components.SectionTitle
import com.her.ui.components.ownScriptStyle
import com.her.ui.her.CheckBox
import com.her.ui.orbs.OrbSize
import com.her.ui.orbs.OrbState
import com.her.ui.orbs.ThinkingOrb
import com.her.ui.theme.ControlShape
import com.her.ui.theme.Her
import com.her.ui.theme.rememberHerHaptics
import com.her.ui.theme.rowShape
import com.her.work.BackgroundRunPolicy
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/** Her tasks sit beside the named lists; no list can have a blank name. */
private const val TASKS = ""

/** Everything with a due date, from every list; a list name is trimmed, so none can start with a space. */
private const val UPCOMING = " upcoming"

/** What they starred, and what is due today or overdue, from every list. */
private const val TODAY = " today"

/** What they promised people and what people owe them; added by telling her, not typed here. */
private const val PEOPLE = " people"

/** What matches what they typed, done or not, from every list. */
private const val SEARCH = " search"

/** Views over every list rather than lists of their own: no add menu, no order of their own. */
private val VIEWS = setOf(TODAY, UPCOMING, PEOPLE, SEARCH)
private const val DONE_SHOWN = 10

/** A row on the tab: an item on a named list, or a task when [list] is [TASKS]. */
private data class Todo(
    val id: String,
    val list: String,
    val name: String,
    val quantity: String?,
    val note: String?,
    val done: Boolean,
    val dueAt: Long?,
    val doneAt: Long?,
    /** The aisle, for groceries. */
    val category: String? = null,
    val starred: Boolean = false,
    /** How a task repeats; see [com.her.domain.REPEATS]. */
    val repeat: String? = null,
    /** The project a task is under. */
    val project: String? = null,
    /** On [PEOPLE]: someone owes them this, rather than they promised it. */
    val waiting: Boolean = false,
)

private fun GroceryItem.todo() = Todo(id, list, name, quantity, notes, status == GroceryStatus.PURCHASED, dueAt, doneAt, category?.trim()?.lowercase()?.ifBlank { null }, starred)
/** The person goes where a quantity would, under the words. */
private fun FollowUp.todo(person: String?) = Todo(id, PEOPLE, title, person, null, false, dueAt, null, waiting = waiting)

private fun TaskItem.todo() = Todo(id, TASKS, title, null, description, status == TaskStatus.DONE, dueAt, doneAt, starred = starred, repeat = repeat, project = relatedProjectId)

private suspend fun HerRepository.add(list: String, name: String) = when (list) {
    TASKS -> addTask(name)
    TODAY -> addTask(name, starred = true)
    else -> addListItem(list, name)
}

private suspend fun HerRepository.star(todo: Todo, on: Boolean): Unit =
    if (todo.list == TASKS) editTask(todo.id) { it.copy(starred = on) } else editListItem(todo.id) { it.copy(starred = on) }

private suspend fun HerRepository.save(todo: Todo) = if (todo.list == PEOPLE) {
    editFollowUp(todo.id, todo.name, todo.dueAt)
} else if (todo.list == TASKS) {
    editTask(todo.id) { it.copy(title = todo.name, description = todo.note, dueAt = todo.dueAt, repeat = todo.repeat, relatedProjectId = todo.project) }
} else {
    editListItem(todo.id) { it.copy(name = todo.name, quantity = todo.quantity, notes = todo.note, dueAt = todo.dueAt, list = todo.list, category = todo.category) }
}

private suspend fun HerRepository.tick(todo: Todo, done: Boolean) =
    if (todo.list == PEOPLE) setFollowUp(todo.id, if (done) "DONE" else "OPEN")
    else if (todo.list == TASKS) editTask(todo.id) { it.copy(status = if (done) TaskStatus.DONE else TaskStatus.OPEN) }
    else setListItemDone(todo.id, done)

private suspend fun HerRepository.delete(todo: Todo) =
    if (todo.list == PEOPLE) setFollowUp(todo.id, "DROPPED")
    else if (todo.list == TASKS) editTask(todo.id) { it.copy(status = TaskStatus.DROPPED) }
    else editListItem(todo.id) { it.copy(status = GroceryStatus.DROPPED) }

/** Every list she keeps, as a to-do app: what changes here is what she reads on her next turn. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ListsScreen(vm: HerViewModel) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val resources = LocalResources.current
    val scheme = MaterialTheme.colorScheme
    val items by vm.listItems.collectAsState()
    val tasks by vm.tasks.collectAsState()
    val followUps by vm.followUps.collectAsState()
    val allProjects by vm.projects.collectAsState()
    // A finished or dropped project no longer takes new tasks, but tasks still under it keep its name.
    val projectNames = allProjects.associate { it.id to it.name }
    val activeProjects = allProjects.filter { it.status == ProjectStatus.ACTIVE }
    val profile by vm.profile.collectAsState()
    val zone = remember(profile?.timezone) { runCatching { ZoneId.of(profile?.timezone) }.getOrDefault(ZoneId.systemDefault()) }
    var selected by rememberSaveable { mutableStateOf(TODAY) }
    var draft by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    // Where closing the search goes back to.
    var beforeSearch by rememberSaveable { mutableStateOf(TODAY) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var creating by rememberSaveable { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    val snackbar = remember { SnackbarHostState() }
    // Groceries keep everything ever bought: the newest few are what matters.
    var allDone by rememberSaveable { mutableStateOf(false) }

    /** [onFail] puts back what they typed. */
    fun edit(onFail: () -> Unit = {}, block: suspend HerRepository.() -> Unit) {
        scope.launch {
            val saved = vm.editLists(block)
            error = if (saved) null else R.string.lists_save_failed
            if (!saved) onFail()
        }
    }

    val loadedItems = items ?: return
    val loadedTasks = tasks ?: return
    val loadedFollowUps = followUps ?: return
    val promisedTo = stringResource(R.string.promised_to)
    val owedBy = stringResource(R.string.owed_by)
    val people = loadedFollowUps.map { it.todo(it.person?.let { name -> (if (it.waiting) owedBy else promisedTo).format(name) }) }

    /** A change the snackbar can take back: the rows in [touched] are put back as they were before it. */
    fun undoable(message: String, touched: List<Todo>, block: suspend HerRepository.() -> Unit) {
        val ids = touched.map { it.id }.toSet()
        val beforeItems = loadedItems.filter { it.id in ids }
        val beforeTasks = loadedTasks.filter { it.id in ids }
        scope.launch {
            val saved = vm.editLists(block)
            error = if (saved) null else R.string.lists_save_failed
            if (!saved) return@launch
            snackbar.currentSnackbarData?.dismiss()
            if (snackbar.showSnackbar(message, resources.getString(R.string.undo_action), duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) {
                // A promise or waiting-on only ever leaves by being ticked or dropped, so undo opens it again.
                val reopen = touched.filter { it.list == PEOPLE }
                if (!vm.editLists { restoreListItems(beforeItems); restoreTasks(beforeTasks); reopen.forEach { setFollowUp(it.id, "OPEN") } }) error = R.string.lists_save_failed
            }
        }
    }

    /** A promise kept leaves the view, so its tick can be taken back. */
    fun tickOne(todo: Todo, on: Boolean) = when {
        todo.list == PEOPLE -> undoable(resources.getString(R.string.kept, todo.name), listOf(todo)) { tick(todo, on) }
        // It doesn't go to Done: it comes round again, so say so.
        todo.list == TASKS && on && todo.repeat != null -> undoable(resources.getString(R.string.comes_back, todo.name), listOf(todo)) { tick(todo, on) }
        else -> edit { tick(todo, on) }
    }

    val lists = listOf(TODAY, UPCOMING, PEOPLE, TASKS, DEFAULT_LIST) + (loadedItems.map { it.list }.distinct() - DEFAULT_LIST).sorted()
    // A list lives as long as its items do.
    val list = selected.takeIf { it in lists || it == SEARCH } ?: TASKS
    val now = Instant.ofEpochMilli(nowMillis()).atZone(zone)
    val endOfToday = now.toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val everything = { loadedTasks.map { it.todo() } + loadedItems.map { it.todo() } + people }
    val todos = when (list) {
        TODAY -> everything().filter { !it.done && (it.starred || (it.dueAt != null && it.dueAt < endOfToday)) }
            .sortedWith(compareBy({ !it.starred }, { it.dueAt ?: Long.MAX_VALUE }))
        UPCOMING -> everything().filter { !it.done && it.dueAt != null }.sortedBy { it.dueAt }
        PEOPLE -> people.sortedBy { it.dueAt ?: Long.MAX_VALUE }
        // ponytail: an in-memory scan of what the tab already holds; a DAO query if lists grow to thousands.
        SEARCH -> query.trim().takeIf { it.isNotEmpty() }?.let { q ->
            everything().filter { todo -> listOfNotNull(todo.name, todo.note, todo.quantity).any { it.contains(q, ignoreCase = true) } }
        }.orEmpty()
        TASKS -> loadedTasks.map { it.todo() }
        else -> loadedItems.filter { it.list == list }.map { it.todo() }
    }
    val (done, open) = todos.partition { it.done }
    // Groceries keep everything ever bought, so what was bought stays folded away until asked for.
    var showDone by rememberSaveable(list) { mutableStateOf(list != DEFAULT_LIST) }
    val title = label(list)
    // While a row is dragged, the order on screen runs ahead of the saved one.
    var dragged by remember(list) { mutableStateOf<List<Todo>?>(null) }
    val shownOpen = dragged ?: open
    // Groceries with aisles are shown by aisle, which their order can't cross, so they aren't dragged.
    val sections: List<Pair<String, List<Todo>>>? = when {
        list == SEARCH -> listOf(stringResource(R.string.found, open.size) to open).filter { open.isNotEmpty() }
        list == PEOPLE -> open.groupBy { it.waiting }.entries.sortedBy { it.key }
            .map { (waiting, rows) -> stringResource(if (waiting) R.string.waiting_on else R.string.you_promised) to rows }
        list == TODAY -> open.groupBy { todo ->
            when {
                todo.starred -> R.string.starred
                todo.dueAt != null && BackgroundRunPolicy.deadlineState(todo.dueAt, now) == "overdue" -> R.string.overdue
                else -> R.string.today
            }
        }.map { (title, rows) -> stringResource(title) to rows }
        list == UPCOMING -> open.groupBy { todo ->
            val day = Instant.ofEpochMilli(todo.dueAt!!).atZone(zone).toLocalDate()
            when {
                BackgroundRunPolicy.deadlineState(todo.dueAt, now) == "overdue" -> R.string.overdue
                day == now.toLocalDate() -> R.string.today
                day == now.toLocalDate().plusDays(1) -> R.string.tomorrow
                else -> R.string.later
            }
        }.map { (title, rows) -> stringResource(title) to rows }
        list == TASKS && open.any { it.project != null } -> open.groupBy { it.project?.let { id -> projectNames[id] } }.entries
            .sortedWith(compareBy({ it.key == null }, { it.key }))
            .map { (project, rows) -> "${project ?: stringResource(R.string.no_project)} · ${localDigits(rows.size.toString(), LocalConfiguration.current.locales[0])}" to rows }
        list == DEFAULT_LIST && open.any { it.category != null } -> open.groupBy { it.category }.entries.sortedWith(compareBy({ it.key == null }, { it.key }))
            .map { (aisle, rows) -> (aisle?.replaceFirstChar { it.uppercase() } ?: stringResource(R.string.aisle_other)) to rows }
        else -> null
    }
    val buyAgain = if (list == DEFAULT_LIST) loadedItems.filter { it.dueAgain(nowMillis()) }.sortedBy { it.doneAt } else emptyList()
    // Each list opens at its top, and its rows don't animate over the ones shown before.
    val listState = key(list) { rememberLazyListState() }
    val pickerState = rememberLazyListState()
    LaunchedEffect(list) { lists.indexOf(list).takeIf { it >= 0 }?.let { pickerState.animateScrollToItem(it) } }
    BackHandler(enabled = list == SEARCH) { selected = beforeSearch }

    fun saveOrder(order: List<Todo>) {
        val ids = order.map { it.id }
        scope.launch {
            if (!vm.editLists { if (list == TASKS) reorderTasks(ids) else reorderList(list, ids) }) error = R.string.lists_save_failed
            dragged = null
        }
    }

    fun move(todo: Todo, by: Int) {
        val order = open.toMutableList()
        val from = order.indexOf(todo)
        if (from + by !in order.indices) return
        order.add(from + by, order.removeAt(from))
        saveOrder(order)
    }

    val reorder = rememberReorderableLazyListState(listState) { from, to ->
        val order = (dragged ?: open).toMutableList()
        val a = order.indexOfFirst { it.id == from.key }
        val b = order.indexOfFirst { it.id == to.key }
        // Only open rows trade places; headers and done rows stay put.
        if (a >= 0 && b >= 0) {
            order.add(b, order.removeAt(a))
            dragged = order
        }
    }

    fun addDraft() {
        val text = draft.trim()
        if (text.isEmpty()) return
        draft = ""
        edit(onFail = { if (draft.isEmpty()) draft = text }) { add(list, text) }
    }

    /** A paste of several lines adds each line as its own item. */
    fun typed(value: String) {
        val lines = pastedLines(value)
        if ('\n' !in value || lines.size < 2) {
            draft = value.replace('\n', ' ')
            return
        }
        draft = ""
        edit(onFail = { if (draft.isEmpty()) draft = lines.joinToString(" ") }) { lines.forEach { add(list, it) } }
    }

    val menu = if (list in VIEWS) emptyList() else buildList<Pair<Int, () -> Unit>> {
        if (open.isNotEmpty()) add(R.string.share_list to {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, shareText(title, open))
            context.startActivity(Intent.createChooser(send, null))
        })
        if (list != TASKS) {
            if (open.isNotEmpty()) add(R.string.tick_all to {
                undoable(resources.getString(R.string.ticked_all), open) { editList(list) { it.copy(status = GroceryStatus.PURCHASED) } }
            })
            // Groceries keep everything ever bought, so unticking them all would fill the list.
            if (list != DEFAULT_LIST && done.isNotEmpty()) add(R.string.untick_all to {
                undoable(resources.getString(R.string.unticked_all), done) { editList(list) { it.copy(status = GroceryStatus.ACTIVE) } }
            })
        }
        // Bought groceries are what "buy again" learns from, so they stay.
        if (list != DEFAULT_LIST && done.isNotEmpty()) add(R.string.clear_done to {
            undoable(resources.getString(R.string.cleared_done, done.size), done) { done.forEach { delete(it) } }
        })
        if (list != TASKS && list != DEFAULT_LIST) {
            // Her morning note finds this one by its name.
            if (list != Identity.WATCH_LIST) add(R.string.rename_list to { renaming = true })
            add(R.string.delete_list to { deleting = true })
        }
    }

    Box(Modifier.fillMaxSize()) {
        key(list) { LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Edge, end = Edge, top = 16.dp, bottom = 88.dp),
        ) {
            item(key = "title") {
                Row(Modifier.padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title,
                        color = scheme.onBackground,
                        style = ownScriptStyle(MaterialTheme.typography.headlineMedium),
                        modifier = Modifier.weight(1f).semantics { heading() },
                    )
                    if (list == SEARCH) {
                        HerIconButton(R.drawable.ic_close, stringResource(R.string.close_search)) { selected = beforeSearch }
                    } else {
                        HerIconButton(R.drawable.ic_search, stringResource(R.string.search)) {
                            beforeSearch = list
                            query = ""
                            selected = SEARCH
                        }
                        if (menu.isNotEmpty()) ListMenu(menu)
                    }
                }
            }
            if (list == SEARCH) item(key = "search") {
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { if (query.isEmpty()) focus.requestFocus() }
                HerTextField(
                    stringResource(R.string.search_hint), query, keyboard = KeyboardType.Text, labelInside = true,
                    modifier = Modifier.focusRequester(focus),
                ) { query = it.replace('\n', ' ') }
            } else item(key = "lists") {
                LazyRow(
                    state = pickerState,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = Edge),
                    modifier = Modifier.pastEdges(Edge).padding(bottom = 16.dp),
                ) {
                    items(lists, key = { it }) { name -> Chip(label(name), name == list) { selected = name } }
                    item { Chip(stringResource(R.string.new_list), null) { creating = true } }
                }
            }
            if (list !in VIEWS || list == TODAY) item(key = "add") {
                HerTextField(
                    stringResource(if (list == TASKS || list == TODAY) R.string.add_task else R.string.add_item),
                    draft,
                    keyboard = KeyboardType.Text,
                    labelInside = true,
                    // A lambda, not ::addDraft: references to it compare equal, so the field would keep adding to the list chosen before.
                    onDone = { addDraft() },
                    trailing = {
                        HerIconButton(R.drawable.ic_add, stringResource(R.string.add), enabled = draft.isNotBlank(), tint = scheme.primary) { addDraft() }
                    },
                ) { typed(it) }
            }
            error?.let {
                item(key = "error") {
                    Text(
                        stringResource(it), color = scheme.error, style = ownScriptStyle(MaterialTheme.typography.bodySmall),
                        modifier = Modifier.padding(bottom = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
            if (todos.isEmpty() && !(list == SEARCH && query.isBlank())) {
                item(key = "empty") {
                    Column(Modifier.fillMaxWidth().padding(vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        ThinkingOrb(OrbState.Breathing, size = OrbSize.Px64, displaySize = 64.dp, paused = true)
                        Text(
                            stringResource(when (list) { UPCOMING -> R.string.upcoming_empty; TODAY -> R.string.today_empty; PEOPLE -> R.string.people_empty; SEARCH -> R.string.nothing_found; else -> R.string.list_empty }),
                            color = scheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 16.dp).widthIn(max = 300.dp),
                        )
                    }
                }
            }
            if (buyAgain.isNotEmpty()) {
                item(key = "buy-again") {
                    Column(Modifier.padding(bottom = 16.dp)) {
                        SectionTitle(stringResource(R.string.buy_again), Modifier.padding(bottom = 8.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            buyAgain.forEach { item -> Chip("+ ${item.name}", null) { edit { addListItem(DEFAULT_LIST, item.name) } } }
                        }
                    }
                }
            }
            if (sections != null) sections.forEach { (heading, rows) ->
                item(key = "section:$heading") {
                    SectionTitle(heading, Modifier.animateItem().padding(top = 12.dp, bottom = 8.dp))
                }
                itemsIndexed(rows, key = { _, it -> it.id }) { index, todo ->
                    Swipeable(
                        todo.done, first = index == 0, last = index == rows.lastIndex,
                        onTick = { tickOne(todo, true) },
                        onDelete = { undoable(resources.getString(R.string.deleted_item, todo.name), listOf(todo)) { delete(todo) } },
                        modifier = Modifier.animateItem(),
                    ) {
                        TodoRow(
                            todo, zone, Modifier, listLabel = if (list in VIEWS && list != PEOPLE) label(todo.list) else null,
                            onStar = if (todo.list == PEOPLE) null else { on -> edit { star(todo, on) } },
                            // A promise kept leaves the view, so it can be taken back.
                            onToggle = { tickOne(todo, it) },
                        ) { editingId = todo.id }
                    }
                }
            } else items(shownOpen, key = { it.id }) { todo ->
                ReorderableItem(reorder, key = todo.id) { dragging ->
                    val place = shownOpen.indexOf(todo)
                    val moves = listOfNotNull(
                        CustomAccessibilityAction(stringResource(R.string.move_up)) { move(todo, -1); true }.takeIf { place > 0 },
                        CustomAccessibilityAction(stringResource(R.string.move_down)) { move(todo, 1); true }.takeIf { place < shownOpen.size - 1 },
                    )
                    val handle = if (shownOpen.size > 1) Modifier.draggableHandle(onDragStopped = { dragged?.let { saveOrder(it) } }) else null
                    Swipeable(
                        todo.done, first = place == 0, last = place == shownOpen.lastIndex,
                        onTick = { tickOne(todo, true) },
                        onDelete = { undoable(resources.getString(R.string.deleted_item, todo.name), listOf(todo)) { delete(todo) } },
                    ) {
                        TodoRow(todo, zone, Modifier, dragging, handle, moves, onStar = { edit { star(todo, it) } }, onToggle = { edit { tick(todo, it) } }) { editingId = todo.id }
                    }
                }
            }
            if (done.isNotEmpty()) {
                item(key = "done") {
                    val turn by animateFloatAsState(if (showDone) 90f else 0f, label = "done-chevron")
                    Row(
                        Modifier
                            .padding(top = 12.dp)
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(ControlShape)
                            .toggleable(showDone, role = Role.Button) { showDone = it }
                            .padding(end = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SectionTitle(stringResource(R.string.done_count, done.size), Modifier.weight(1f))
                        Chevron(turn)
                    }
                }
                val newest = done.sortedByDescending { it.doneAt }
                val doneRows = if (allDone) newest else newest.take(DONE_SHOWN)
                if (showDone) itemsIndexed(doneRows, key = { _, it -> it.id }) { index, todo ->
                    Swipeable(
                        todo.done, first = index == 0, last = index == doneRows.lastIndex,
                        onTick = { edit { tick(todo, false) } },
                        onDelete = { undoable(resources.getString(R.string.deleted_item, todo.name), listOf(todo)) { delete(todo) } },
                        modifier = Modifier.animateItem(),
                    ) {
                        TodoRow(todo, zone, Modifier, listLabel = if (list == SEARCH) label(todo.list) else null, onToggle = { edit { tick(todo, it) } }) { editingId = todo.id }
                    }
                }
                if (showDone && newest.size > DONE_SHOWN) {
                    item(key = "all-done") {
                        TextButton(onClick = { allDone = !allDone }, Modifier.animateItem()) {
                            Text(if (allDone) stringResource(R.string.show_fewer) else stringResource(R.string.show_all_done, newest.size))
                        }
                    }
                }
            }
        } }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }

    todos.firstOrNull { it.id == editingId }?.let { todo ->
        EditSheet(
            todo, lists - TASKS - VIEWS, zone, activeProjects.map { it.id to it.name },
            onDelete = {
                editingId = null
                undoable(resources.getString(R.string.deleted_item, todo.name), listOf(todo)) { delete(todo) }
            },
            onSave = { editingId = null; edit { save(it) } },
            onDismiss = { editingId = null },
        )
    }
    if (creating) {
        NewListDialog(lists, onDismiss = { creating = false }) { name, first ->
            creating = false
            edit {
                add(name, first)
                selected = name
            }
        }
    }
    if (renaming) {
        RenameDialog(list, lists, onDismiss = { renaming = false }) { to ->
            renaming = false
            if (to != list) edit {
                check(renameList(list, to)) { "name taken" }
                selected = to
            }
        }
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.delete_list_title, title)) },
            text = { Text(stringResource(R.string.delete_list_text, todos.size)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = false
                    undoable(resources.getString(R.string.deleted_item, title), todos) { editList(list) { it.copy(status = GroceryStatus.DROPPED) } }
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** Lines of a pasted list, without their bullets, numbers or checkboxes. */
internal fun pastedLines(text: String): List<String> =
    text.lines().map { it.trim().replace(BULLET, "").trim().take(MAX_ITEM_LENGTH) }.filter { it.isNotEmpty() }

private val BULLET = Regex("""^(?:[-*•–]|\d+[.)]|\[[ xX]?])\s+""")

/** What still needs doing, as text to send someone. */
private fun shareText(title: String, open: List<Todo>): String =
    (listOf(title) + open.map { todo -> "- ${todo.name}${todo.quantity?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()}" }).joinToString("\n")

@Composable
private fun repeatLabel(repeat: String): String = stringResource(
    when (repeat) {
        "DAILY" -> R.string.repeat_daily
        "WEEKLY" -> R.string.repeat_weekly
        "MONTHLY" -> R.string.repeat_monthly
        else -> R.string.repeat_yearly
    },
)

@Composable
private fun label(list: String): String = when (list) {
    TASKS -> stringResource(R.string.list_tasks)
    UPCOMING -> stringResource(R.string.upcoming)
    TODAY -> stringResource(R.string.today)
    PEOPLE -> stringResource(R.string.people)
    SEARCH -> stringResource(R.string.search)
    DEFAULT_LIST -> stringResource(R.string.list_groceries)
    Identity.WATCH_LIST -> stringResource(R.string.list_watch)
    else -> list.replaceFirstChar { it.uppercase() }
}

/** Rows, titles and fields start and end this far from the screen's sides. */
private val Edge = 22.dp

/** Lets a sideways-scrolling row reach the screen's sides from inside a list padded by [by]. */
private fun Modifier.pastEdges(by: Dp) = layout { measurable, constraints ->
    val extra = by.roundToPx()
    val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = constraints.maxWidth + extra * 2))
    layout(placeable.width - extra * 2, placeable.height) { placeable.place(-extra, 0) }
}

/** [selected] is null for a chip that does something rather than picking a list. */
@Composable
private fun Chip(text: String, selected: Boolean?, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .then(if (selected == null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier.selectable(selected, role = Role.Tab, onClick = onClick))
            // A 40dp pill inside a 48dp target.
            .padding(vertical = 4.dp)
            .heightIn(min = 40.dp)
            .background(if (selected == true) scheme.primary else scheme.onSurfaceVariant.copy(alpha = 0.12f), CircleShape)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (selected == true) scheme.onPrimary else if (selected == null) scheme.primary else scheme.onBackground,
            style = ownScriptStyle(MaterialTheme.typography.labelLarge),
            maxLines = 1,
        )
    }
}

@Composable
private fun Chevron(degrees: Float) {
    // Turning toward down is clockwise left to right, and the other way when the icon is mirrored.
    val turn = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -degrees else degrees
    Icon(painterResource(R.drawable.ic_chevron), null, Modifier.size(18.dp).rotate(turn), tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun TodoRow(
    todo: Todo,
    zone: ZoneId,
    modifier: Modifier,
    dragging: Boolean = false,
    handle: Modifier? = null,
    moves: List<CustomAccessibilityAction> = emptyList(),
    listLabel: String? = null,
    onStar: ((Boolean) -> Unit)? = null,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberHerHaptics()
    val fill by animateFloatAsState(if (todo.done) 1f else 0f, label = "check")
    val shape = ControlShape
    val small = ownScriptStyle(MaterialTheme.typography.bodySmall)
    Row(
        modifier
            .fillMaxWidth()
            .background(if (dragging) scheme.surfaceContainerHighest else Her.colors.glassFill)
            .heightIn(min = 56.dp)
            .semantics { if (moves.isNotEmpty()) customActions = moves },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(48.dp)
                .clip(shape)
                .toggleable(todo.done, role = Role.Checkbox) {
                    haptics.toggle(it)
                    onToggle(it)
                }
                .semantics { contentDescription = todo.name },
            contentAlignment = Alignment.Center,
        ) { CheckBox(fill) }
        Column(
            Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .clip(shape)
                .clickable(onClickLabel = stringResource(R.string.edit_item), onClick = onEdit)
                .padding(horizontal = 4.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
        ) {
            Text(
                todo.name,
                color = if (todo.done) scheme.onSurfaceVariant else scheme.onBackground,
                style = ownScriptStyle(MaterialTheme.typography.bodyLarge),
                textDecoration = if (todo.done) TextDecoration.LineThrough else null,
            )
            val date = if (todo.done) todo.doneAt else todo.dueAt
            val facts = listOfNotNull(listLabel, todo.quantity).filter { it.isNotBlank() }
            if (facts.isNotEmpty() || todo.repeat != null || date != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (date != null) {
                    val overdue = !todo.done && BackgroundRunPolicy.deadlineState(date, Instant.ofEpochMilli(nowMillis()).atZone(zone)) == "overdue"
                    val text = if (todo.done) R.string.done_on else if (overdue) R.string.overdue_on else R.string.due_on
                    // The minute it was ticked is noise; a due time is not.
                    Text(
                        stringResource(text, dateLabel(date, zone, withTime = !todo.done)),
                        color = if (overdue) scheme.error else scheme.onSurfaceVariant,
                        style = small,
                    )
                }
                facts.forEach { Text(it, color = scheme.onSurfaceVariant, style = small) }
                todo.repeat?.let {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(painterResource(R.drawable.ic_repeat), null, Modifier.size(13.dp), tint = scheme.onSurfaceVariant)
                        Text(repeatLabel(it), color = scheme.onSurfaceVariant, style = small)
                    }
                }
            }
            todo.note?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = scheme.onSurfaceVariant, style = small, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (onStar != null && !todo.done) {
            val description = stringResource(if (todo.starred) R.string.unstar else R.string.star)
            Box(
                Modifier
                    .size(48.dp)
                    .clip(shape)
                    .toggleable(todo.starred, role = Role.Switch) {
                        haptics.toggle(it)
                        onStar(it)
                    }
                    .semantics { contentDescription = description },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(if (todo.starred) R.drawable.ic_star_filled else R.drawable.ic_star), null, Modifier.size(20.dp),
                    tint = if (todo.starred) scheme.primary else scheme.onSurfaceVariant,
                )
            }
        }
        if (handle != null) {
            // Drag here; with TalkBack, the row's Move up and Move down actions do the same.
            Box(handle.size(48.dp).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_drag), null, Modifier.size(20.dp), tint = scheme.onSurfaceVariant)
            }
        }
    }
}

/** A row of a card, [first] and [last] rounding its ends. Swipe toward the end to tick (or untick), toward the start to delete; the row springs back either way. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Swipeable(done: Boolean, first: Boolean, last: Boolean, onTick: () -> Unit, onDelete: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val state = rememberSwipeToDismissBoxState()
    SwipeToDismissBox(
        state,
        modifier = modifier.clip(rowShape(first, last)),
        backgroundContent = {
            val deleting = state.dismissDirection == SwipeToDismissBoxValue.EndToStart
            if (state.dismissDirection == SwipeToDismissBoxValue.Settled) return@SwipeToDismissBox
            // The strip the row has uncovered, so the word sits in the middle of it.
            val width = with(LocalDensity.current) { abs(runCatching { state.requireOffset() }.getOrDefault(0f)).toDp() }
            Box(Modifier.fillMaxSize()) {
                Box(
                    Modifier
                        .align(if (deleting) Alignment.CenterEnd else Alignment.CenterStart)
                        .fillMaxHeight()
                        .width(width)
                        .background(if (deleting) scheme.errorContainer else scheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    if (width > 72.dp) Text(
                        stringResource(if (deleting) R.string.delete else if (done) R.string.mark_not_done else R.string.mark_done),
                        color = if (deleting) scheme.onErrorContainer else scheme.onPrimaryContainer,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                }
            }
        },
        onDismiss = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) onDelete() else onTick()
            scope.launch { state.snapTo(SwipeToDismissBoxValue.Settled) }
        },
    ) {
        Box {
            content()
            if (!first) RowDivider(Modifier.padding(start = 52.dp))
        }
    }
}

/** "Today", "Tomorrow", or the day in the calendar of the app's language. */
@Composable
private fun dateLabel(millis: Long, zone: ZoneId, withTime: Boolean = true): String {
    val at = Instant.ofEpochMilli(millis).atZone(zone)
    val date = at.toLocalDate()
    val today = LocalDate.now(zone)
    val locale = LocalConfiguration.current.locales[0]
    val day = when {
        date == today -> stringResource(R.string.today)
        date == today.plusDays(1) -> stringResource(R.string.tomorrow)
        else -> longDate(date, locale, withYear = date.year != today.year)
    }
    return if (withTime && !BackgroundRunPolicy.isDateOnly(at)) "$day ${localDigits(at.format(DateTimeFormatter.ofPattern("HH:mm")), locale)}" else day
}

private fun longDate(date: LocalDate, locale: Locale, withYear: Boolean): String =
    if (locale.language == "fa") localDigits(JalaliDate.persianLong(date, withYear), locale)
    else date.format(DateTimeFormatter.ofPattern(if (withYear) "EEE, MMM d, yyyy" else "EEE, MMM d", locale))

@Composable
private fun ListMenu(entries: List<Pair<Int, () -> Unit>>) {
    var open by remember { mutableStateOf(false) }
    Box {
        HerIconButton(R.drawable.ic_more, stringResource(R.string.list_options)) { open = true }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            entries.forEach { (text, onClick) ->
                DropdownMenuItem(
                    text = { Text(stringResource(text)) },
                    onClick = {
                        open = false
                        onClick()
                    },
                )
            }
        }
    }
}

@Composable
private fun RenameDialog(list: String, lists: List<String>, onDismiss: () -> Unit, onRename: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(list) }
    val to = listName(name)
    val taken = to != list && name.isNotBlank() && to in lists
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rename_list)) },
        text = {
            HerTextField(stringResource(if (taken) R.string.list_name_taken else R.string.list_name), name, keyboard = KeyboardType.Text, error = taken) { name = it }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && !taken, onClick = { onRename(to) }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** A list starts with its first item: there is no such thing as an empty one. */
@Composable
private fun NewListDialog(lists: List<String>, onDismiss: () -> Unit, onCreate: (String, String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var first by rememberSaveable { mutableStateOf("") }
    // A new list with an old name would quietly add to that list.
    val taken = name.isNotBlank() && listName(name) in lists
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.new_list_title)) },
        text = {
            Column {
                HerTextField(stringResource(if (taken) R.string.list_name_taken else R.string.list_name), name, keyboard = KeyboardType.Text, error = taken) { name = it }
                HerTextField(stringResource(R.string.first_item), first, keyboard = KeyboardType.Text) { first = it }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && !taken && first.isNotBlank(), onClick = { onCreate(listName(name), first) }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun EditSheet(
    todo: Todo,
    lists: List<String>,
    zone: ZoneId,
    projects: List<Pair<String, String>>,
    onDelete: () -> Unit,
    onSave: (Todo) -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var name by rememberSaveable(todo.id) { mutableStateOf(todo.name) }
    var quantity by rememberSaveable(todo.id) { mutableStateOf(todo.quantity.orEmpty()) }
    var category by rememberSaveable(todo.id) { mutableStateOf(todo.category.orEmpty()) }
    var note by rememberSaveable(todo.id) { mutableStateOf(todo.note.orEmpty()) }
    var dueAt by rememberSaveable(todo.id) { mutableStateOf(todo.dueAt) }
    var list by rememberSaveable(todo.id) { mutableStateOf(todo.list) }
    var repeat by rememberSaveable(todo.id) { mutableStateOf(todo.repeat) }
    var project by rememberSaveable(todo.id) { mutableStateOf(todo.project) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var timing by rememberSaveable { mutableStateOf(false) }
    fun edited() = todo.copy(
        name = name.trim().take(MAX_ITEM_LENGTH), quantity = quantity.trim().ifBlank { null }, note = note.trim().ifBlank { null },
        dueAt = dueAt, list = list, category = category.trim().lowercase().ifBlank { null }, repeat = repeat, project = project,
    )
    ModalBottomSheet(
        // Swiping the sheet away keeps what they changed, as leaving a note app does.
        onDismissRequest = { if (name.isNotBlank() && edited() != todo) onSave(edited()) else onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = scheme.surfaceContainerHigh,
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).padding(bottom = 20.dp)) {
            HerTextField(stringResource(R.string.item_name), name, keyboard = KeyboardType.Text) { name = it }

            // A day or a week from today, at the time it already had.
            fun from(days: Long): Long {
                val time = dueAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalTime() } ?: LocalTime.MIDNIGHT
                return LocalDate.now(zone).plusDays(days).atTime(time).atZone(zone).toInstant().toEpochMilli()
            }
            Choices(stringResource(R.string.due_date)) {
                Chip(dueAt?.let { dateLabel(it, zone, withTime = false) } ?: stringResource(R.string.set_date), if (dueAt == null) null else true) { picking = true }
                dueAt?.let { Instant.ofEpochMilli(it).atZone(zone) }?.let { at ->
                    val dateOnly = BackgroundRunPolicy.isDateOnly(at)
                    Chip(
                        if (dateOnly) stringResource(R.string.add_time) else localDigits(at.format(DateTimeFormatter.ofPattern("HH:mm")), LocalConfiguration.current.locales[0]),
                        if (dateOnly) null else true,
                    ) { timing = true }
                }
                Chip(stringResource(R.string.tomorrow), null) { dueAt = from(1) }
                Chip(stringResource(R.string.next_week), null) { dueAt = from(7) }
                if (dueAt != null) Chip(stringResource(R.string.remove_date), null) { dueAt = null }
            }
            if (todo.list == TASKS) {
                Choices(stringResource(R.string.repeats)) {
                    Chip(stringResource(R.string.repeat_none), repeat == null) { repeat = null }
                    REPEATS.forEach { r -> Chip(repeatLabel(r), repeat == r) { repeat = r } }
                }
                // A task under a project that has since closed keeps it until they pick another.
                if (projects.isNotEmpty() || todo.project != null) Choices(stringResource(R.string.project)) {
                    Chip(stringResource(R.string.no_project), project == null) { project = null }
                    projects.forEach { (id, name) -> Chip(name, project == id) { project = id } }
                }
            }
            if (todo.list != TASKS && todo.list != PEOPLE) {
                Choices(stringResource(R.string.on_list)) { lists.forEach { Chip(label(it), it == list) { list = it } } }
                HerTextField(stringResource(R.string.quantity), quantity, keyboard = KeyboardType.Text) { quantity = it }
            }
            if (list == DEFAULT_LIST) HerTextField(stringResource(R.string.aisle), category, keyboard = KeyboardType.Text) { category = it }
            if (todo.list != PEOPLE) HerTextField(stringResource(R.string.note), note, keyboard = KeyboardType.Text) { note = it }

            HerButton(stringResource(R.string.save), onClick = { onSave(edited()) }, modifier = Modifier.fillMaxWidth(), enabled = name.isNotBlank())
            TextButton(onClick = onDelete, Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp)) { Text(stringResource(R.string.delete), color = scheme.error) }
        }
    }
    if (picking) {
        DueDateDialog(dueAt?.let { Instant.ofEpochMilli(it).atZone(zone) }, zone, onDismiss = { picking = false }) {
            dueAt = it
            picking = false
        }
    }
    val due = dueAt
    if (timing && due != null) {
        DueTimeDialog(Instant.ofEpochMilli(due).atZone(zone), onDismiss = { timing = false }) {
            dueAt = it
            timing = false
        }
    }
}

/** A labelled set of chips in the edit sheet. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choices(title: String, chips: @Composable () -> Unit) {
    Text(
        title,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(start = 4.dp, bottom = 2.dp),
    )
    FlowRow(Modifier.padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { chips() }
}

/** A time on the day already picked; "No time" puts it back to any time that day. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DueTimeDialog(current: ZonedDateTime, onDismiss: () -> Unit, onPick: (Long) -> Unit) {
    val dateOnly = BackgroundRunPolicy.isDateOnly(current)
    val state = rememberTimePickerState(
        initialHour = if (dateOnly) 9 else current.hour,
        initialMinute = if (dateOnly) 0 else current.minute,
        is24Hour = DateFormat.is24HourFormat(LocalContext.current),
    )
    fun at(time: LocalTime) = current.toLocalDate().atTime(time).atZone(current.zone).toInstant().toEpochMilli()
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { TimePicker(state) },
        confirmButton = { TextButton(onClick = { onPick(at(LocalTime.of(state.hour, state.minute))) }) { Text(stringResource(R.string.save)) } },
        dismissButton = {
            Row {
                if (!dateOnly) TextButton(onClick = { onPick(at(LocalTime.MIDNIGHT)) }) { Text(stringResource(R.string.no_time)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DueDateDialog(current: ZonedDateTime?, zone: ZoneId, onDismiss: () -> Unit, onPick: (Long) -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    // Material's month grid is Gregorian only; in Persian the months are Jalali.
    if (locale.language == "fa") {
        JalaliDateDialog(current?.toLocalDate() ?: LocalDate.now(zone), locale, onDismiss) { day ->
            onPick(day.atTime(current?.toLocalTime() ?: LocalTime.MIDNIGHT).atZone(zone).toInstant().toEpochMilli())
        }
        return
    }
    // The picker speaks UTC midnights.
    val state = rememberDatePickerState((current?.toLocalDate() ?: LocalDate.now(zone)).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    val picked = state.selectedDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(enabled = picked != null, onClick = {
                // A new day keeps the hour they told her; without one, midnight means any time that day.
                picked?.let { onPick(it.atTime(current?.toLocalTime() ?: LocalTime.MIDNIGHT).atZone(zone).toInstant().toEpochMilli()) }
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    ) {
        DatePicker(
            state,
            Modifier.verticalScroll(rememberScrollState()),
            headline = { Text(picked?.let { longDate(it, locale, withYear = true) }.orEmpty(), fontSize = 20.sp, modifier = Modifier.padding(start = 24.dp, bottom = 12.dp)) },
        )
    }
}

/** A Jalali month grid, Saturday first, for picking a day in Persian. */
@Composable
private fun JalaliDateDialog(initial: LocalDate, locale: java.util.Locale, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val start = remember(initial) { JalaliDate.fromGregorian(initial) }
    var year by rememberSaveable { mutableIntStateOf(start.first) }
    var month by rememberSaveable { mutableIntStateOf(start.second) }
    var pickedDay by rememberSaveable { mutableLongStateOf(initial.toEpochDay()) }
    val picked = LocalDate.ofEpochDay(pickedDay)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onPick(picked) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        title = { Text(longDate(picked, locale, withYear = true), fontSize = 20.sp) },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val previous = stringResource(R.string.previous_month)
                    val next = stringResource(R.string.next_month)
                    // Laid out right to left: the earlier month sits on the right, pointing right.
                    // Arrows mirror in right-to-left text, so each is pinned left-to-right to point the way it is drawn.
                    val arrow = LocalTextStyle.current.copy(fontSize = 20.sp, textDirection = TextDirection.Ltr)
                    TextButton(
                        onClick = { if (month == 1) { month = 12; year -= 1 } else month -= 1 },
                        modifier = Modifier.semantics { contentDescription = previous },
                    ) { Text("›", style = arrow) }
                    Text(
                        "${JalaliDate.monthName(month)} ${localDigits(year.toString(), locale)}",
                        modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                        textAlign = TextAlign.Center,
                    )
                    TextButton(
                        onClick = { if (month == 12) { month = 1; year += 1 } else month += 1 },
                        modifier = Modifier.semantics { contentDescription = next },
                    ) { Text("‹", style = arrow) }
                }
                Row {
                    listOf("ش", "ی", "د", "س", "چ", "پ", "ج").forEach {
                        Text(it, Modifier.weight(1f).clearAndSetSemantics {}, color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                    }
                }
                val first = JalaliDate.toGregorian(year, month, 1)
                // Saturday is the first column.
                val blanks = (first.dayOfWeek.value + 1) % 7
                val cells = List(blanks) { null } + (1..JalaliDate.lengthOfMonth(year, month)).toList()
                cells.chunked(7).forEach { week ->
                    Row {
                        for (i in 0 until 7) {
                            val day = week.getOrNull(i)
                            Box(Modifier.weight(1f).height(44.dp), contentAlignment = Alignment.Center) {
                                if (day != null) {
                                    val date = first.plusDays(day - 1L)
                                    val selected = date == picked
                                    Box(
                                        Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(if (selected) scheme.primary else Color.Transparent)
                                            .selectable(selected, role = Role.RadioButton) { pickedDay = date.toEpochDay() }
                                            .semantics { contentDescription = longDate(date, locale, withYear = false) },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(localDigits(day.toString(), locale), color = if (selected) scheme.onPrimary else scheme.onSurface)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
    )
}

private fun localDigits(text: String, locale: java.util.Locale): String =
    if (locale.language == "fa") text.map { if (it in '0'..'9') '۰' + (it - '0') else it }.joinToString("") else text
