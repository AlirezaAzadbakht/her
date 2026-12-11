package com.her

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.her.agent.prompt.ContextBuilder
import com.her.agent.runner.Receipts
import com.her.agent.tools.ToolRegistry
import com.her.core.FakeClock
import com.her.data.calendar.CalendarDataSource
import com.her.data.db.HerDatabase
import com.her.data.remote.WebSearchClient
import com.her.data.repository.HerRepository
import com.her.data.retrieval.HybridRanker
import com.her.data.secure.AppSettingsStore
import com.her.domain.DEFAULT_LIST
import com.her.domain.GroceryStatus
import com.her.domain.dueAgain
import com.her.reminders.syncDueReminders
import com.her.domain.TaskStatus
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class ChecklistTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val dbName = "checklist_${System.nanoTime()}.db"
    private val clock = FakeClock(Instant.parse("2026-11-23T10:00:00Z").toEpochMilli())
    private val settings = AppSettingsStore(context, "checklist_${System.nanoTime()}")
    private lateinit var db: HerDatabase
    private lateinit var repo: HerRepository
    private lateinit var tools: ToolRegistry

    @Before
    fun setup() = open()

    @After
    fun tearDown() {
        db.close()
        context.deleteDatabase(dbName)
    }

    private fun open() {
        db = Room.databaseBuilder(context, HerDatabase::class.java, dbName).allowMainThreadQueries().build()
        repo = HerRepository(db, settings, clock)
        tools = ToolRegistry(repo, HybridRanker(repo), settings, CalendarDataSource(context), WebSearchClient())
    }

    private suspend fun call(name: String, args: String): JSONObject {
        val result = tools.execute(name, args)
        assertTrue("$name $args -> ${result.payloadJson}", result.ok)
        return JSONObject(result.payloadJson)
    }

    private suspend fun items(list: String) = repo.observeList(list).first()
    private suspend fun names(list: String) = items(list).map { it.name }
    private suspend fun id(list: String, name: String) = items(list).single { it.name == name }.id
    private suspend fun room() = call("add_list_items", """{"list":"Room","items":["Put clothes in the basket","Clear the desk","Take out the trash"]}""")

    @Test
    fun aChecklistKeepsItsOrderAndTicksAcrossARestart() = runBlocking {
        room()
        repo.setListItemDone(id("room", "Clear the desk"), true)
        db.close()
        open()
        assertEquals(listOf("Put clothes in the basket", "Clear the desk", "Take out the trash"), names("room"))
        assertEquals(listOf(GroceryStatus.ACTIVE, GroceryStatus.PURCHASED, GroceryStatus.ACTIVE), items("room").map { it.status })
    }

    @Test
    fun badChangesAreRefusedAndChangeNothing() = runBlocking {
        room()
        call("add_list_items", """{"list":"trip","items":["Passport"]}""")
        val passport = id("trip", "Passport")
        val before = items("room") + items("trip")
        assertFalse(tools.execute("update_grocery", """{"id":"nope","status":"PURCHASED"}""").ok)
        assertFalse("an item on another list", tools.execute("remove_grocery", """{"id":"$passport","list":"room"}""").ok)
        assertFalse("breaking down another list's item", tools.execute("add_list_items", """{"list":"room","items":["x"],"replace":"$passport"}""").ok)
        assertFalse(tools.execute("add_list_items", """{"list":"room","items":["  "]}""").ok)
        assertFalse(tools.execute("add_list_items", """{"list":"groceries","items":["milk"]}""").ok)
        assertFalse(tools.execute("add_list_items", """{"list":"room","items":["${"x".repeat(201)}"]}""").ok)
        assertEquals(before, items("room") + items("trip"))
    }

    @Test
    fun breakingAStepDownPutsTheStepsInItsPlace() = runBlocking {
        room()
        call("update_grocery", """{"id":"${id("room", "Put clothes in the basket")}","status":"PURCHASED"}""")
        val trip = call("add_list_items", """{"list":"trip","items":["Passport"]}""")
        val tripBefore = items("trip")
        val desk = id("room", "Clear the desk")
        call("add_list_items", """{"list":"room","items":["Take cups to the kitchen","Throw away desk rubbish","Put loose things in one pile"],"replace":"$desk"}""")
        assertEquals(
            listOf("Put clothes in the basket", "Take cups to the kitchen", "Throw away desk rubbish", "Put loose things in one pile", "Take out the trash"),
            names("room"),
        )
        assertEquals(GroceryStatus.PURCHASED, items("room").first().status)
        assertEquals(GroceryStatus.DROPPED, repo.getGrocery(desk)?.status)
        assertEquals("another list is untouched", tripBefore, items("trip"))
        assertEquals("trip", trip.getString("list"))
    }

    @Test
    fun retriesDoNotDuplicateOrReapply() = runBlocking {
        room()
        val again = room()
        assertEquals(3, again.getJSONArray("skipped").length())
        assertEquals(3, items("room").size)
        val desk = id("room", "Clear the desk")
        val breakdown = """{"list":"room","items":["Cups","Rubbish"],"replace":"$desk"}"""
        call("add_list_items", breakdown)
        assertTrue(call("add_list_items", breakdown).getBoolean("alreadyReplaced"))
        assertEquals(listOf("Put clothes in the basket", "Cups", "Rubbish", "Take out the trash"), names("room"))
    }

    @Test
    fun undoPutsBackHerTurnButKeepsLaterTaps() = runBlocking {
        room()
        val clothes = id("room", "Put clothes in the basket")
        val trash = id("room", "Take out the trash")
        // One turn: "Clothes are done, and I should change the sheets."
        val tick = """{"id":"$clothes","status":"PURCHASED"}"""
        val add = """{"list":"room","items":["Change the sheets"]}"""
        val receipts = listOf(
            Receipts.describe("update_grocery", tick, call("update_grocery", tick).toString())!!,
            Receipts.describe("add_list_items", add, call("add_list_items", add).toString())!!,
        )
        val merged = Receipts.fromMetadata(Receipts.toMetadata(receipts, listOf("room"))).single()
        assertEquals(Receipts.LISTS, merged.entityType)
        assertTrue(merged.undoable)
        repo.setListItemDone(trash, true)

        assertTrue(tools.undoList(merged.undo))
        assertEquals(listOf("Put clothes in the basket", "Clear the desk", "Take out the trash"), names("room"))
        assertEquals(GroceryStatus.ACTIVE, repo.getGrocery(clothes)?.status)
        assertEquals("their later tap stays", GroceryStatus.PURCHASED, repo.getGrocery(trash)?.status)
    }

    @Test
    fun undoNeverOverwritesAnItemTheyChangedSince() = runBlocking {
        room()
        val desk = id("room", "Clear the desk")
        val renamed = call("update_grocery", """{"id":"$desk","name":"Clear the desk top"}""")
        repo.setListItemDone(desk, true)
        assertFalse(tools.undoList(renamed.getJSONArray("undo").toString()))
        assertEquals("Clear the desk top", repo.getGrocery(desk)?.name)
        assertEquals(GroceryStatus.PURCHASED, repo.getGrocery(desk)?.status)
    }

    @Test
    fun aTapDuringHerTurnWinsOverHerStaleUpdate() = runBlocking {
        room()
        val desk = id("room", "Clear the desk")
        tools.turnStartedAt = clock.peek()
        repo.setListItemDone(desk, true)
        val stale = tools.execute("update_grocery", """{"id":"$desk","status":"ACTIVE"}""")
        assertFalse(stale.ok)
        assertTrue(stale.payloadJson.contains("by hand"))
        assertEquals(GroceryStatus.PURCHASED, repo.getGrocery(desk)?.status)
        tools.turnStartedAt = Long.MAX_VALUE
        assertTrue("on a later turn she may change it", tools.execute("update_grocery", """{"id":"$desk","status":"ACTIVE"}""").ok)
    }

    @Test
    fun herNextTurnSeesTheirTicksAndNotes() = runBlocking {
        room()
        repo.setListItemDone(id("room", "Clear the desk"), true)
        call("update_grocery", """{"id":"${id("room", "Take out the trash")}","notes":"leave alone"}""")
        val bundle = ContextBuilder(repo, HybridRanker(repo), settings, CalendarDataSource(context)).build("hi").systemBundle
        val clothes = bundle.indexOf("[ ] Put clothes in the basket")
        val desk = bundle.indexOf("[x] Clear the desk")
        assertTrue(bundle, clothes in 0 until desk)
        assertTrue(bundle, bundle.contains("[ ] Take out the trash (note: leave alone)"))
    }

    @Test
    fun everythingIsDoneSkipsATapFromThisTurnAndCanBeUndone() = runBlocking {
        room()
        val desk = id("room", "Clear the desk")
        tools.turnStartedAt = clock.peek()
        repo.setListItemDone(desk, true)
        repo.setListItemDone(desk, false)
        val args = """{"list":"room"}"""
        val done = call("tick_all", args)
        assertEquals(listOf("Clear the desk"), (0 until done.getJSONArray("skipped").length()).map { done.getJSONArray("skipped").getString(it) })
        assertEquals(listOf(GroceryStatus.PURCHASED, GroceryStatus.ACTIVE, GroceryStatus.PURCHASED), items("room").map { it.status })
        tools.turnStartedAt = Long.MAX_VALUE
        val receipt = Receipts.describe("tick_all", args, done.toString())!!
        assertTrue(receipt.undoable)
        assertTrue(tools.undoList(receipt.undo))
        assertTrue(items("room").all { it.status == GroceryStatus.ACTIVE })
    }

    @Test
    fun emptyFieldsFromTheModelKeepTheNote() = runBlocking {
        room()
        val trash = id("room", "Take out the trash")
        call("update_grocery", """{"id":"$trash","notes":"leave alone"}""")
        call("update_grocery", """{"id":"$trash","name":"","notes":"","quantity":"","status":"PURCHASED"}""")
        assertEquals("leave alone", repo.getGrocery(trash)?.notes)
        assertEquals("Take out the trash", repo.getGrocery(trash)?.name)
    }

    @Test
    fun aDroppedItemLeavesTheList() = runBlocking {
        room()
        call("update_grocery", """{"id":"${id("room", "Clear the desk")}","status":"DROPPED"}""")
        assertEquals(listOf("Put clothes in the basket", "Take out the trash"), names("room"))
        val bundle = ContextBuilder(repo, HybridRanker(repo), settings, CalendarDataSource(context)).build("hi").systemBundle
        assertFalse(bundle, bundle.contains("Clear the desk"))
    }

    @Test
    fun undoOnTheListsTabBringsBackADeletedItemOrTask() = runBlocking {
        room()
        val desk = id("room", "Clear the desk")
        repo.setListItemDone(desk, true)
        val ticked = repo.getGrocery(desk)!!
        repo.editListItem(desk) { it.copy(status = GroceryStatus.DROPPED) }
        assertEquals(2, items("room").size)
        repo.restoreListItems(listOf(ticked))
        assertEquals(GroceryStatus.PURCHASED, items("room").single { it.name == "Clear the desk" }.status)

        repo.addTask("Buy stamps")
        val stamps = repo.observeTasks().first().single { it.title == "Buy stamps" }
        val task = stamps.id
        repo.editTask(task) { it.copy(status = com.her.domain.TaskStatus.DROPPED) }
        assertTrue(repo.observeTasks().first().none { it.id == task })
        repo.restoreTasks(listOf(stamps))
        assertEquals(com.her.domain.TaskStatus.OPEN, repo.observeTasks().first().single { it.id == task }.status)
    }

    @Test
    fun addingATickedStepAgainReopensItInsteadOfCopyingIt() = runBlocking {
        room()
        repo.setListItemDone(id("room", "Clear the desk"), true)
        assertFalse(call("add_grocery", """{"name":"clear the desk","list":"room"}""").getBoolean("created"))
        assertEquals(3, items("room").size)
        assertEquals(GroceryStatus.ACTIVE, items("room").single { it.name == "Clear the desk" }.status)
    }

    @Test
    fun undoPutsBackAMoveAndAQuantity() = runBlocking {
        room()
        val trash = id("room", "Take out the trash")
        call("update_grocery", """{"id":"$trash","quantity":"2 bags"}""")
        val moved = call("update_grocery", """{"id":"$trash","list":"chores","quantity":"3 bags"}""")
        assertTrue(tools.undoList(moved.getJSONArray("undo").toString()))
        assertEquals("room", repo.getGrocery(trash)?.list)
        assertEquals("2 bags", repo.getGrocery(trash)?.quantity)
    }

    @Test
    fun aLongListStillShowsHerTheOpenSteps() = runBlocking {
        call("add_list_items", """{"list":"films","items":[${(1..25).joinToString(",") { "\"Film $it\"" }}]}""")
        items("films").forEach { repo.setListItemDone(it.id, true) }
        call("add_list_items", """{"list":"films","items":["Still to watch"]}""")
        val bundle = ContextBuilder(repo, HybridRanker(repo), settings, CalendarDataSource(context)).build("hi").systemBundle
        assertTrue(bundle, bundle.contains("[ ] Still to watch"))
    }

    private suspend fun bundle() = ContextBuilder(repo, HybridRanker(repo), settings, CalendarDataSource(context)).build("hi").systemBundle

    @Test
    fun aListFinishedOverADayAgoShrinksToItsName() = runBlocking {
        room()
        call("tick_all", """{"list":"room"}""")
        assertTrue("just finished: ids stay so she can untick one", bundle().contains("[x] Clear the desk"))
        clock.advance(25 * 60 * 60 * 1000L)
        val later = bundle()
        assertFalse(later, later.contains("Clear the desk"))
        assertTrue(later, later.contains("room (3 done)"))
    }

    @Test
    fun aWholeListIsRemovedOrResetAndUndoBringsItBack() = runBlocking {
        room()
        call("tick_all", """{"list":"room"}""")
        val reset = call("tick_all", """{"list":"room","untick":true}""")
        assertEquals(List(3) { GroceryStatus.ACTIVE }, items("room").map { it.status })
        assertTrue(tools.undoList(reset.getJSONArray("undo").toString()))
        assertEquals(List(3) { GroceryStatus.PURCHASED }, items("room").map { it.status })

        val desk = id("room", "Clear the desk")
        tools.turnStartedAt = clock.peek()
        repo.setListItemDone(desk, false)
        val removed = call("remove_list", """{"list":"room"}""")
        assertEquals("a tap this turn keeps its item", listOf("Clear the desk"), names("room"))
        assertEquals("Clear the desk", removed.getJSONArray("skipped").getString(0))
        tools.turnStartedAt = Long.MAX_VALUE
        assertTrue(tools.undoList(removed.getJSONArray("undo").toString()))
        assertEquals(listOf("Put clothes in the basket", "Clear the desk", "Take out the trash"), names("room"))
    }

    @Test
    fun aListIsRenamedWholeAndUndoBringsBackItsName() = runBlocking {
        room()
        val renamed = call("rename_list", """{"list":"room","to":"Bedroom"}""")
        assertEquals("bedroom", renamed.getString("list"))
        assertEquals(listOf("Put clothes in the basket", "Clear the desk", "Take out the trash"), names("bedroom"))
        assertTrue(names("room").isEmpty())
        assertTrue(tools.undoList(renamed.getJSONArray("undo").toString()))
        assertEquals(3, names("room").size)

        call("add_list_items", """{"list":"desk","items":["Lamp"]}""")
        for (args in listOf("""{"list":"room","to":"desk"}""", """{"list":"groceries","to":"food"}""", """{"list":"nope","to":"x"}""")) {
            assertFalse(args, tools.execute("rename_list", args).ok)
        }
        assertEquals(3, names("room").size)
    }

    @Test
    fun undoOnTheTabPutsBackDeletedItemsAndTasks() = runBlocking {
        room()
        repo.addTask("Call the bank")
        val before = items("room")
        val task = repo.tasks().single()
        repo.editList("room") { it.copy(status = GroceryStatus.DROPPED) }
        repo.editTask(task.id) { it.copy(status = TaskStatus.DROPPED) }
        assertTrue(names("room").isEmpty())
        assertTrue(repo.tasks().isEmpty())
        repo.restoreListItems(before)
        repo.restoreTasks(listOf(task))
        assertEquals(before.map { it.name }, names("room"))
        assertEquals(listOf("Call the bank"), repo.tasks().map { it.title })
    }

    @Test
    fun milkBoughtWeeklyComesBackAsBuyAgainAfterAWeek() = runBlocking {
        suspend fun buyMilk() {
            repo.addListItem(DEFAULT_LIST, "Milk")
            clock.advance(7 * DAY)
            repo.setListItemDone(id(DEFAULT_LIST, "Milk"), true)
        }
        suspend fun bundle() = ContextBuilder(repo, HybridRanker(repo), settings, CalendarDataSource(context)).build("hi").systemBundle
        buyMilk()
        clock.advance(30 * DAY)
        assertFalse("bought once is not a habit", items(DEFAULT_LIST).single().dueAgain(clock.peek()))
        buyMilk()
        val milk = items(DEFAULT_LIST).single()
        assertEquals(2.0, milk.recurrenceScore, 0.0)
        repo.editListItem(milk.id) { it.copy(notes = "oat") }
        assertEquals("an edit is not a buy", 2.0, items(DEFAULT_LIST).single().recurrenceScore, 0.0)
        // First added 44 days before the second buy, so about every 22 days.
        clock.advance(21 * DAY)
        assertFalse(items(DEFAULT_LIST).single().dueAgain(clock.peek()))
        assertFalse(bundle().contains("due again"))
        clock.advance(DAY)
        assertTrue(items(DEFAULT_LIST).single().dueAgain(clock.peek()))
        assertTrue(bundle().contains("Usually bought, due again"))
        repo.addListItem(DEFAULT_LIST, "Milk")
        assertFalse("on the list again", items(DEFAULT_LIST).single().dueAgain(clock.peek()))
    }

    @Test
    fun aDueTimeRingsUntilItIsDoneButADueDayDoesNot() = runBlocking {
        val alarms = com.her.reminders.FakeReminderAlarms()
        suspend fun sync() = alarms.syncDueReminders(repo)
        val zone = repo.profileZone()
        val at = clock.peek() + 3 * 60 * 60 * 1000L + 17 * 60 * 1000L
        repo.addTask("Call the bank")
        val task = repo.tasks().single().id
        repo.editTask(task) { it.copy(dueAt = at) }
        repo.addListItem("room", "Clear the desk")
        val desk = id("room", "Clear the desk")
        val tomorrow = java.time.Instant.ofEpochMilli(clock.peek()).atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        repo.editListItem(desk) { it.copy(dueAt = tomorrow) }
        sync()
        assertEquals("a day with no time rings nothing", mapOf("due-$task" to at), alarms.armed)

        repo.editListItem(desk) { it.copy(dueAt = at + DAY) }
        repo.editTask(task) { it.copy(dueAt = at + 60_000) }
        sync()
        assertEquals(mapOf("due-$task" to at + 60_000, "due-$desk" to at + DAY), alarms.armed.toMap())
        assertEquals("groceries", repo.getReminder("due-$desk")?.onlyIfEntityType)

        repo.editTask(task) { it.copy(status = TaskStatus.DONE) }
        repo.setListItemDone(desk, true)
        sync()
        assertTrue(alarms.armed.isEmpty())
        assertEquals(com.her.domain.ReminderStatus.CANCELLED, repo.getReminder("due-$task")?.status)
        sync()
        assertTrue("nothing changes twice", alarms.armed.isEmpty())
    }

    @Test
    fun aMonthlyTaskDueOnThe31stComesBackOnThe31st() {
        val zone = java.time.ZoneId.of("UTC")
        fun at(date: String) = java.time.LocalDate.parse(date).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        val jan31 = at("2027-01-31")
        assertEquals(at("2027-02-28"), com.her.domain.nextDue(jan31, "MONTHLY", zone, jan31))
        assertEquals("counted from the first date, not the short month", at("2027-03-31"), com.her.domain.nextDue(jan31, "MONTHLY", zone, at("2027-02-28")))
        assertEquals("an overdue weekly one skips to the first time ahead", at("2027-02-14"), com.her.domain.nextDue(jan31, "WEEKLY", zone, at("2027-02-10")))
        assertEquals(at("2028-01-31"), com.her.domain.nextDue(jan31, "YEARLY", zone, jan31))
    }

    @Test
    fun aRepeatingTaskTickedComesRoundAgainAndUndoPutsItBack() = runBlocking {
        val due = clock.peek() + 2 * 60 * 60 * 1000L
        call("create_task", """{"title":"Review the pipeline","dueAt":"${Instant.ofEpochMilli(due)}","repeat":"WEEKLY","star":"STAR"}""")
        val before = repo.tasks().single()
        assertEquals("WEEKLY", before.repeat)
        assertTrue(before.starred)
        val done = call("update_task", """{"id":"Review the pipeline","status":"DONE","star":""}""")
        assertEquals("OPEN", done.getString("status"))
        val after = repo.getTask(before.id)!!
        assertEquals(TaskStatus.OPEN, after.status)
        assertEquals(due + 7 * DAY, after.dueAt)
        assertTrue("an empty star leaves it starred", after.starred)

        // Ticked on the tab: the same path, and undo restores the row as it was.
        repo.editTask(before.id) { it.copy(status = TaskStatus.DONE) }
        assertEquals(due + 14 * DAY, repo.getTask(before.id)!!.dueAt)
        repo.restoreTasks(listOf(after))
        assertEquals(due + 7 * DAY, repo.getTask(before.id)!!.dueAt)

        call("update_task", """{"id":"Review the pipeline","repeat":"NONE"}""")
        repo.editTask(before.id) { it.copy(status = TaskStatus.DONE) }
        assertEquals("no longer repeating, a tick closes it", TaskStatus.DONE, repo.getTask(before.id)!!.status)
    }

    @Test
    fun tomorrowOnADueNotificationMovesTheTaskItselfAndOnOthersRingsAgain() = runBlocking {
        val alarms = com.her.reminders.FakeReminderAlarms()
        val delivery = com.her.reminders.ReminderDelivery(repo, object : com.her.notify.Notifier(context) {})
        val at = clock.peek() + 60 * 60 * 1000L
        repo.addTask("Call the bank")
        val task = repo.tasks().single().id
        repo.editTask(task) { it.copy(dueAt = at) }
        alarms.syncDueReminders(repo)
        delivery.tomorrow("due-$task")
        alarms.syncDueReminders(repo)
        assertEquals(at + DAY, repo.getTask(task)!!.dueAt)
        assertEquals("one alarm, moved with it", mapOf("due-$task" to at + DAY), alarms.armed.toMap())

        call("set_reminder", """{"message":"Stretch","when":"${Instant.ofEpochMilli(at)}"}""")
        val stretch = repo.reminders().single { it.message == "Stretch" }
        delivery.tomorrow(stretch.id)
        val again = repo.reminders().single { it.message == "Stretch" && it.id != stretch.id }.fireAt!!
        // The fake clock ticks on each read.
        assertTrue("about a day from now: $again", again - (clock.peek() + DAY) in -100L..100L)
    }

    @Test
    fun aStarredItemIsMarkedForHerAndANewStarredTaskComesFromToday() = runBlocking {
        call("add_grocery", """{"name":"Milk","star":"STAR"}""")
        repo.addTask("Board deck", starred = true)
        repo.addTask("Water the plants")
        assertTrue(repo.groceries().single().starred)
        assertEquals(listOf("Board deck"), repo.tasks().filter { it.starred }.map { it.title })
        call("update_grocery", """{"id":"${repo.groceries().single().id}","star":"UNSTAR"}""")
        assertTrue(!repo.groceries().single().starred)
    }

    @Test
    fun aNewTaskFindsItsProjectByNameOrIsRefused() = runBlocking {
        val launch = call("update_project", """{"name":"Launch"}""").getString("id")
        call("create_task", """{"title":"Book the venue","relatedProjectId":"launch"}""")
        assertEquals(launch, repo.tasks().single().relatedProjectId)
        assertFalse("a made-up project is refused, not saved raw", tools.execute("create_task", """{"title":"X","relatedProjectId":"Nope"}""").ok)
        assertTrue(bundle().contains("Book the venue [OPEN] project: Launch"))
    }

    @Test
    fun theWidgetShowsWhatTodayShowsStarredFirst() = runBlocking {
        val end = clock.peek() + DAY
        repo.addTask("Later", starred = false)
        repo.addTask("Board deck", starred = true)
        repo.addTask("Call the bank")
        val bank = repo.tasks().single { it.title == "Call the bank" }.id
        repo.editTask(bank) { it.copy(dueAt = clock.peek() + 60_000) }
        repo.addListItem(DEFAULT_LIST, "Milk")
        val milk = repo.groceries().single().id
        repo.editListItem(milk) { it.copy(starred = true, dueAt = clock.peek() - DAY) }
        val rows = com.her.widget.HerListsWidget.today(repo.tasks(), repo.groceries(), end)
        assertEquals(listOf("Milk", "Board deck", "Call the bank"), rows.map { it.name })
        assertEquals(listOf("groceries", "tasks", "tasks"), rows.map { it.kind })
    }

    @Test
    fun aPastedListLosesItsBullets() {
        assertEquals(
            listOf("Milk", "Eggs", "Bread", "Rice", "Tea"),
            com.her.ui.lists.pastedLines("- Milk\n• Eggs\n\n1. Bread\n[ ] Rice\n  Tea  \n"),
        )
        assertEquals("a dash inside a name stays", listOf("Coca-Cola"), com.her.ui.lists.pastedLines("Coca-Cola"))
    }

    @Test
    fun aStepMovesToTheFrontWithoutTouchingTheOthers() = runBlocking {
        room()
        val versions = items("room").associate { it.id to it.version }
        val trash = id("room", "Take out the trash")
        call("update_grocery", """{"id":"$trash","position":1}""")
        assertEquals(listOf("Take out the trash", "Put clothes in the basket", "Clear the desk"), names("room"))
        items("room").filter { it.id != trash }.forEach { assertEquals(versions[it.id], it.version) }
        call("update_grocery", """{"id":"$trash","position":0,"notes":""}""")
        assertEquals("an empty position leaves it where it is", "Take out the trash", names("room").first())
        call("update_grocery", """{"id":"$trash","position":9}""")
        assertEquals("Take out the trash", names("room").last())
    }

    @Test
    fun groceriesShowOnlyWhatIsStillToBuy() = runBlocking {
        call("add_grocery", """{"name":"rice"}""")
        val milk = call("add_grocery", """{"name":"milk"}""").getString("id")
        repo.setListItemDone(milk, true)
        val shown = call("show_list", """{"list":"groceries"}""").getJSONArray("items")
        assertEquals(1, shown.length())
        assertEquals("rice", shown.getJSONObject(0).getString("name"))
        repo.setListItemDone(id("groceries", "rice"), true)
        assertFalse(tools.execute("show_list", """{"list":"groceries"}""").ok)
    }

    @Test
    fun theRepliesThatShowAListSayWhichOne() {
        val metadata = Receipts.toMetadata(emptyList(), listOf("room", "room", "trip"))
        assertEquals(listOf("room", "trip"), Receipts.listsOf(metadata))
        assertNull(Receipts.toMetadata(emptyList(), emptyList()))
    }

    @Test
    fun theDayItWasDoneIsKeptUntilItIsReopened() = runBlocking {
        room()
        val desk = id("room", "Clear the desk")
        repo.setListItemDone(desk, true)
        val doneAt = repo.getGrocery(desk)?.doneAt
        assertTrue(doneAt != null)
        clock.advance(DAY)
        repo.editListItem(desk) { it.copy(notes = "top drawer too") }
        assertEquals("an edit is not a new tick", doneAt, repo.getGrocery(desk)?.doneAt)
        repo.setListItemDone(desk, false)
        assertNull(repo.getGrocery(desk)?.doneAt)

        repo.addTask("  Call the bank ")
        val task = repo.tasks().single()
        assertEquals("Call the bank", task.title)
        call("update_task", """{"id":"${task.id}","status":"DONE"}""")
        assertTrue(repo.getTask(task.id)?.doneAt != null)
        repo.editTask(task.id) { it.copy(status = TaskStatus.OPEN) }
        assertNull(repo.getTask(task.id)?.doneAt)
        repo.editTask(task.id) { it.copy(status = TaskStatus.DROPPED) }
        assertTrue(repo.tasks().isEmpty())
    }

    @Test
    fun listsAreChangedByHand() = runBlocking {
        room()
        repo.addListItem("room", "Open the window")
        repo.addListItem("room", " ")
        repo.addListItem("room", "clear the DESK")
        assertEquals(listOf("Put clothes in the basket", "Clear the desk", "Take out the trash", "Open the window"), names("room"))

        // A drag orders the open ones, which is what they see; ticked ones follow.
        repo.setListItemDone(id("room", "Take out the trash"), true)
        val versions = items("room").associate { it.id to it.version }
        repo.reorderList("room", listOf("Open the window", "Put clothes in the basket", "Clear the desk").map { id("room", it) })
        assertEquals(listOf("Open the window", "Put clothes in the basket", "Clear the desk", "Take out the trash"), names("room"))
        items("room").forEach { assertEquals("ordering is not an edit", versions[it.id], it.version) }

        repo.addTask("Call the bank")
        repo.addTask("Pay rent")
        val (bank, rent) = repo.tasks().sortedBy { it.title }.map { it.id }
        repo.reorderTasks(listOf(rent, bank))
        repo.addTask("Book a dentist")
        assertEquals("a new task comes first, then their order", listOf("Book a dentist", "Pay rent", "Call the bank"), repo.tasks().map { it.title })

        repo.addListItem("room", "Take out the trash")
        assertEquals("typing a ticked one brings it back", GroceryStatus.ACTIVE, items("room").single { it.name == "Take out the trash" }.status)

        repo.addListItem("trip", "Passport")
        repo.editListItem(id("room", "Open the window")) { it.copy(list = "trip") }
        assertEquals(listOf("Passport", "Open the window"), names("trip"))
        assertFalse("another list has that name", repo.renameList("trip", "room"))
        assertTrue(repo.renameList("trip", "holiday"))
        assertEquals(listOf("Passport", "Open the window"), names("holiday"))
        repo.editList("holiday") { it.copy(status = GroceryStatus.DROPPED) }
        assertTrue(items("holiday").isEmpty())
        assertEquals(3, items("room").size)
    }

    @Test
    fun aDueDateFromChatShowsInContextAndCanBeUndone() = runBlocking {
        room()
        val desk = id("room", "Clear the desk")
        val set = call("update_grocery", """{"id":"$desk","dueAt":"tomorrow"}""")
        assertTrue(bundle(), bundle().contains(Regex("Clear the desk due .*due tomorrow")))
        call("update_grocery", """{"id":"${id("room", "Take out the trash")}","dueAt":""}""")
        assertNull(repo.getGrocery(id("room", "Take out the trash"))?.dueAt)
        assertTrue(tools.undoList(set.getJSONArray("undo").toString()))
        assertNull(repo.getGrocery(desk)?.dueAt)
    }

    @Test
    fun migrationFromFifteenDatesWhatIsAlreadyDone() = runBlocking {
        room()
        repo.setListItemDone(id("room", "Clear the desk"), true)
        db.close()
        android.database.sqlite.SQLiteDatabase.openDatabase(context.getDatabasePath(dbName).path, null, android.database.sqlite.SQLiteDatabase.OPEN_READWRITE).use {
            it.execSQL("""CREATE TABLE `old` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `quantity` TEXT, `category` TEXT,
                `status` TEXT NOT NULL, `reason` TEXT, `recurrenceScore` REAL NOT NULL, `notes` TEXT, `store` TEXT,
                `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `deviceId` TEXT NOT NULL, `version` INTEGER NOT NULL,
                `deletedAt` INTEGER, `list` TEXT NOT NULL DEFAULT 'groceries', `position` INTEGER NOT NULL DEFAULT 0, `userEditedAt` INTEGER, PRIMARY KEY(`id`))""")
            it.execSQL("INSERT INTO old SELECT id,name,quantity,category,status,reason,recurrenceScore,notes,store,createdAt,updatedAt,deviceId,version,deletedAt,list,position,userEditedAt FROM groceries")
            it.execSQL("DROP TABLE groceries")
            it.execSQL("ALTER TABLE old RENAME TO groceries")
            it.version = 15
        }
        db = Room.databaseBuilder(context, HerDatabase::class.java, dbName).addMigrations(*HerDatabase.ALL_MIGRATIONS).allowMainThreadQueries().build()
        repo = HerRepository(db, settings, clock)
        val rows = items("room")
        assertEquals(3, rows.size)
        assertEquals(listOf(null, rows[1].updatedAt, null), rows.map { it.doneAt })
    }

    @Test
    fun migrationFromFourteenKeepsItemsAndOrdersByAge() = runBlocking {
        db.close()
        context.deleteDatabase(dbName)
        Room.databaseBuilder(context, HerDatabase::class.java, dbName).build().apply { openHelper.writableDatabase; close() }
        android.database.sqlite.SQLiteDatabase.openDatabase(context.getDatabasePath(dbName).path, null, android.database.sqlite.SQLiteDatabase.OPEN_READWRITE).use {
            it.execSQL("DROP TABLE groceries")
            it.execSQL("""CREATE TABLE `groceries` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `quantity` TEXT, `category` TEXT,
                `status` TEXT NOT NULL, `reason` TEXT, `recurrenceScore` REAL NOT NULL, `notes` TEXT, `store` TEXT,
                `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `deviceId` TEXT NOT NULL, `version` INTEGER NOT NULL,
                `deletedAt` INTEGER, `list` TEXT NOT NULL DEFAULT 'groceries', PRIMARY KEY(`id`))""")
            it.execSQL("INSERT INTO groceries VALUES ('p2','socks',NULL,NULL,'ACTIVE',NULL,0.0,NULL,NULL,2,2,'dev',1,NULL,'packing')")
            it.execSQL("INSERT INTO groceries VALUES ('p1','passport',NULL,NULL,'PURCHASED',NULL,0.0,NULL,NULL,1,1,'dev',1,NULL,'packing')")
            it.version = 14
        }
        db = Room.databaseBuilder(context, HerDatabase::class.java, dbName).addMigrations(*HerDatabase.ALL_MIGRATIONS).allowMainThreadQueries().build()
        repo = HerRepository(db, settings, clock)
        assertEquals(listOf("passport", "socks"), repo.observeList("packing").first().map { it.name })
        assertNull(repo.getGrocery("p1")?.userEditedAt)
    }

    @Test
    fun herCanDoWhatTheListsMenuDoes() = runBlocking {
        room()
        val miss = tools.execute("remove_list", """{"list":"trip"}""")
        assertFalse("a near miss isn't reported as done", miss.ok)
        assertTrue(miss.payloadJson, miss.payloadJson.contains("room"))
        call("add_grocery", """{"name":"Milk"}""")
        assertFalse("groceries stay", tools.execute("remove_list", """{"list":"groceries"}""").ok)
        assertFalse("bought groceries stay", tools.execute("clear_done", """{"list":"groceries"}""").ok)

        call("update_grocery", """{"id":"${id("room", "Clear the desk")}","status":"PURCHASED"}""")
        val cleared = call("clear_done", """{"list":"Room"}""")
        assertEquals(listOf("Put clothes in the basket", "Take out the trash"), names("room"))
        assertTrue(tools.undoList(cleared.getJSONArray("undo").toString()))
        assertEquals(3, names("room").size)

        val milk = items("groceries").single().id
        call("update_grocery", """{"id":"$milk","category":"Dairy"}""")
        assertEquals("dairy", repo.getGrocery(milk)!!.category)

        val a = call("create_task", """{"title":"A"}""").getString("id")
        val b = call("create_task", """{"title":"B"}""").getString("id")
        call("update_task", """{"id":"$a","position":1}""")
        call("update_task", """{"id":"$b","position":0}""")
        assertEquals("A goes first; position 0 moves nothing", listOf("A", "B"), repo.tasks().sortedBy { it.position }.map { it.title })
        call("update_task", """{"id":"$a","status":"DONE"}""")
        assertEquals(1, call("clear_done", """{"list":"tasks"}""").getInt("removed"))
        assertEquals(listOf("B"), repo.tasks().map { it.title })
    }
}

private const val DAY = 24 * 60 * 60 * 1000L
