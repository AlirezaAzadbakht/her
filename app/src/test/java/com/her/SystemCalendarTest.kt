package com.her

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.her.agent.prompt.ContextBuilder
import com.her.agent.tools.ToolRegistry
import com.her.data.calendar.CalendarWindows
import com.her.data.calendar.FakeCalendarDataSource
import com.her.data.calendar.SystemCalendar
import com.her.data.db.HerDatabase
import com.her.data.remote.WebSearchClient
import com.her.data.repository.HerRepository
import com.her.data.retrieval.HybridRanker
import com.her.data.secure.AppSettingsStore
import com.her.core.RelativeTimeParser
import com.her.domain.CalendarSource
import com.her.domain.MessageRole
import com.her.domain.MessageStatus
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class SystemCalendarTest {
    private lateinit var db: HerDatabase
    private lateinit var repo: HerRepository
    private lateinit var settings: AppSettingsStore
    private lateinit var calendar: FakeCalendarDataSource
    private lateinit var tools: ToolRegistry
    private lateinit var contextBuilder: ContextBuilder

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        db = Room.inMemoryDatabaseBuilder(context, HerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        settings = AppSettingsStore(context, "her_system_calendar_test_${System.nanoTime()}")
        repo = HerRepository(db, settings)
        calendar = FakeCalendarDataSource(context, granted = true)
        settings.update { it.copy(calendarEnabled = true) }
        val ranker = HybridRanker(repo)
        tools = ToolRegistry(repo, ranker, settings, calendar, WebSearchClient())
        contextBuilder = ContextBuilder(repo, ranker, settings, calendar)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun createWritesDeviceAndRoom() = runBlocking {
        val result = tools.execute(
            "create_calendar_event",
            """{"title":"Call with Sara","when":"tomorrow at 10am"}""",
        )
        assertTrue(result.ok)
        assertEquals(1, calendar.all().size)
        assertEquals("Call with Sara", calendar.all().single().title)
        val stored = repo.calendarInRange(0, Long.MAX_VALUE).single()
        assertEquals(CalendarSource.SYSTEM, stored.source)
        assertEquals(calendar.all().single().id, CalendarWindows.deviceEventId(stored.externalId!!))
        assertTrue(JSONObject(result.payloadJson).getBoolean("systemWrite"))
    }

    @Test
    fun updateMovesDeviceEvent() = runBlocking {
        val original = parseWhen("tomorrow at 10am")
        val movedAt = parseWhen("tomorrow at 3pm")
        val externalId = calendar.seed("Roadmap review", original)
        val result = tools.execute(
            "update_calendar_event",
            """{"id":"$externalId","when":"tomorrow at 3pm"}""",
        )
        assertTrue(result.ok)
        assertEquals(1, calendar.all().size)
        assertEquals("Roadmap review", calendar.all().single().title)
        assertEquals(movedAt, calendar.all().single().startAt)
    }

    @Test
    fun deleteNeedsConfirmationThenRemovesDeviceEvent() = runBlocking {
        calendar.seed("Dentist", parseWhen("tomorrow at 10am"))
        contextBuilder.build()
        val first = tools.execute("delete_calendar_event", """{"id":"Dentist"}""")
        assertTrue(JSONObject(first.payloadJson).getBoolean("needsConfirmation"))
        assertEquals(1, calendar.all().size)
        val confirmId = JSONObject(first.payloadJson).getString("confirmId")
        val roomId = repo.calendarInRange(0, Long.MAX_VALUE).single().id
        assertTrue(!tools.execute("delete_calendar_event", """{"id":"$roomId","confirmId":"$confirmId"}""").ok)
        theyConfirm()
        val second = tools.execute("delete_calendar_event", """{"id":"$roomId","confirmId":"$confirmId"}""")
        assertTrue(second.ok)
        assertTrue(calendar.all().isEmpty())
        calendar.seed("Dentist", parseWhen("tomorrow at 10am"))
        contextBuilder.build()
        val confirmed = tools.execute("delete_calendar_event", """{"id":"Dentist","confirmed":true}""")
        assertTrue(!confirmed.ok)
        assertTrue(JSONObject(confirmed.payloadJson).getBoolean("needsConfirmation"))
        assertEquals(1, calendar.all().size)
    }

    private suspend fun theyConfirm() {
        Thread.sleep(5)
        repo.saveMessage(repo.newChatMessage(MessageRole.USER, "yes, delete it", MessageStatus.SENT))
    }

    @Test
    fun withoutAccessStaysInternal() = runBlocking {
        calendar.granted = false
        settings.update { it.copy(calendarEnabled = false) }
        val result = tools.execute(
            "create_calendar_event",
            """{"title":"Solo note","when":"tomorrow at 10am"}""",
        )
        assertTrue(result.ok)
        assertTrue(calendar.all().isEmpty())
        assertEquals(CalendarSource.INTERNAL, repo.calendarInRange(0, Long.MAX_VALUE).single().source)
        assertTrue(!JSONObject(result.payloadJson).getBoolean("systemWrite"))
    }

    @Test
    fun contextListsSeededDeviceEvents() = runBlocking {
        calendar.seed("Dentist", parseWhen("tomorrow at 10am"))
        val bundle = contextBuilder.build().systemBundle
        assertTrue(bundle.contains("Dentist"))
        assertTrue(bundle.contains("System calendar"))
    }

    @Test
    fun aBusyWeekSaysEventsAreCutOff() = runBlocking {
        repeat(20) { calendar.seed("Meeting $it", parseWhen("in ${it % 5 + 1} days at ${8 + it % 4}am")) }
        val bundle = contextBuilder.build().systemBundle
        assertTrue(bundle, bundle.contains("… and 4 more not shown; call get_calendar_events"))
    }

    @Test
    fun getCalendarEventsReadsASingleFutureDay() = runBlocking {
        calendar.seed("Team standup", parseWhen("today at 2pm"))
        calendar.seed("Visa interview", parseWhen("in 14 days at 10am"))
        val result = tools.execute("get_calendar_events", """{"from":"in 14 days"}""")
        assertTrue(result.ok)
        val payload = JSONObject(result.payloadJson)
        assertEquals(1, payload.getJSONArray("system").length())
        val event = payload.getJSONArray("system").getJSONObject(0)
        assertTrue(event.getString("title").contains("visa", ignoreCase = true))
        assertTrue(event.getString("when").contains("10:00 AM"))
    }

    @Test
    fun getCalendarEventsReadsAnAfternoonSlice() = runBlocking {
        calendar.seed("Morning standup", parseWhen("today at 9am"))
        calendar.seed("Design review", parseWhen("today at 4pm"))
        val result = tools.execute(
            "get_calendar_events",
            """{"from":"today at 3pm","to":"today at 6pm"}""",
        )
        assertTrue(result.ok)
        val system = JSONObject(result.payloadJson).getJSONArray("system")
        assertEquals(1, system.length())
        assertTrue(system.getJSONObject(0).getString("title").contains("design", ignoreCase = true))
    }

    @Test
    fun overlappingEventStartingYesterdayAppearsToday() = runBlocking {
        val start = parseWhen("yesterday")
        val end = parseWhen("today at 11pm")
        calendar.seed("Overnight on-call", start, end)
        val from = parseWhen("today")
        val to = from + 7L * 24 * 60 * 60 * 1000
        val system = SystemCalendar(repo, calendar, settings)
        val events = system.mirror(from, to)
        assertEquals(1, events.size)
        assertEquals("Overnight on-call", events.single().title)
    }

    /** From a real backup: every event was mirrored three times, and all-day ones read as 03:30. */
    @Test
    fun aSecondCopyOfAnEventGoesOnTheNextSync() = runBlocking {
        calendar.seed("Standup", parseWhen("tomorrow at 10am"))
        val from = parseWhen("today")
        val to = from + 7L * 24 * 60 * 60 * 1000
        val system = SystemCalendar(repo, calendar, settings)
        repo.saveCalendarEvent(system.mirror(from, to).single().copy(id = "second-copy"))
        assertEquals(2, repo.calendarInRange(from, to).size)

        system.mirror(from, to)
        assertEquals(1, repo.calendarInRange(from, to).size)
    }

    @Test
    fun anAllDayEventHasNoClockTime() = runBlocking {
        val day = parseWhen("tomorrow")
        calendar.seed("Sara's birthday", day, day + 24 * 60 * 60 * 1000)
        val bundle = contextBuilder.build().systemBundle
        assertTrue(bundle, bundle.contains("all day Sara's birthday"))
        assertTrue(bundle, !bundle.contains("12:00 AM"))
        val tehran = ZoneId.of("Asia/Tehran")
        val utcMidnight = Instant.parse("2026-11-20T00:00:00Z").toEpochMilli()
        assertEquals(Instant.parse("2026-11-19T20:30:00Z").toEpochMilli(), CalendarWindows.utcDateToLocalMidnight(utcMidnight, tehran))
        assertTrue(CalendarWindows.isAllDay(CalendarWindows.utcDateToLocalMidnight(utcMidnight, tehran), CalendarWindows.utcDateToLocalMidnight(utcMidnight + 86_400_000, tehran), tehran))
    }

    private suspend fun changes() = repo.companionRecords().filter { it.kind == com.her.data.calendar.CALENDAR_CHANGE_KIND }.map { it.data() }

    private suspend fun sync() = SystemCalendar(repo, calendar, settings).let { val now = System.currentTimeMillis(); it.mirror(now, now + 2 * 86_400_000L) }

    /** From a real backup: "Vitamin D" was reported gone twice while it stayed on the phone. */
    @Test
    fun anAllDayEventAtTheWindowsEdgeIsNotReadAsCancelled() = runBlocking {
        val now = System.currentTimeMillis()
        val start = now + 47 * 3_600_000L
        calendar.seed("Vitamin D", start, start + 86_400_000L)
        sync()
        calendar.matchShiftMs = 3 * 3_600_000L + 1_800_000L
        sync()
        assertTrue(changes().toString(), changes().isEmpty())
        assertEquals(listOf("Vitamin D"), repo.calendarInRange(now, now + 2 * 86_400_000L).map { it.title })
    }

    @Test
    fun anEventSomeoneElseMovesOrCancelsIsNoted() = runBlocking {
        val start = parseWhen("tomorrow at 10am")
        val moved = calendar.seed("Roadmap review", start)
        val cancelled = calendar.seed("Dentist", parseWhen("tomorrow at 2pm"))
        sync()
        assertTrue(changes().isEmpty())
        calendar.updateEvent(moved, null, parseWhen("tomorrow at 11am"), null, null)
        calendar.deleteEvent(cancelled)
        sync()
        sync()
        val noted = changes().associateBy { it.getString("title") }
        assertEquals(2, noted.size)
        assertEquals(parseWhen("tomorrow at 11am"), noted.getValue("Roadmap review").getLong("to"))
        assertTrue(!noted.getValue("Dentist").has("to"))
        val context = ApplicationProvider.getApplicationContext<Application>()
        val line = com.her.companion.calendarChangeLine(context, "Roadmap review", start, parseWhen("tomorrow at 11am"), ZoneId.systemDefault())
        assertTrue(line, line.startsWith("“Roadmap review” moved from ") && line.contains("10:00") && line.contains("11:00"))
    }

    @Test
    fun aFailedReadKeepsTheMirrorAndNotesNothing() = runBlocking {
        calendar.seed("Dentist", parseWhen("tomorrow at 2pm"))
        sync()
        calendar.broken = true
        assertEquals(listOf("Dentist"), sync().map { it.title })
        val now = System.currentTimeMillis()
        assertEquals(listOf("Dentist"), repo.calendarInRange(now, now + 2 * 86_400_000L).map { it.title })
        assertTrue(changes().toString(), changes().isEmpty())
    }

    @Test
    fun aFailedPhoneWriteIsReportedAndRoomIsUnchanged() = runBlocking {
        val externalId = calendar.seed("Roadmap review", parseWhen("tomorrow at 10am"))
        sync()
        calendar.broken = true
        assertTrue(!tools.execute("update_calendar_event", """{"id":"$externalId","when":"tomorrow at 3pm"}""").ok)
        val now = System.currentTimeMillis()
        assertEquals(listOf(parseWhen("tomorrow at 10am")), repo.calendarInRange(now, now + 2 * 86_400_000L).map { it.startAt })
    }

    @Test
    fun herOwnMoveIsNotNoted() = runBlocking {
        val externalId = calendar.seed("Roadmap review", parseWhen("tomorrow at 10am"))
        sync()
        assertTrue(tools.execute("update_calendar_event", """{"id":"$externalId","when":"tomorrow at 3pm"}""").ok)
        sync()
        assertTrue(changes().toString(), changes().isEmpty())
    }

    private fun parseWhen(phrase: String): Long {
        val now = Instant.ofEpochMilli(System.currentTimeMillis()).atZone(ZoneId.systemDefault())
        return RelativeTimeParser.parse(phrase, now)!!.toInstant().toEpochMilli()
    }
}
