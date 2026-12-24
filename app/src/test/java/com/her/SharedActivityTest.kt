package com.her

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.her.agent.prompt.ContextBuilder
import com.her.companion.sharedActivities
import com.her.companion.editActivity
import com.her.companion.ActivityEdit
import com.her.agent.tools.ToolRegistry
import com.her.notify.NotificationPolicy
import com.her.core.FakeClock
import com.her.data.calendar.CalendarDataSource
import com.her.data.db.HerDatabase
import com.her.data.remote.WebSearchClient
import com.her.data.repository.HerRepository
import com.her.data.retrieval.HybridRanker
import com.her.data.secure.AppSettingsStore
import com.her.domain.AgentRunType
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class SharedActivityTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val db = Room.inMemoryDatabaseBuilder(context, HerDatabase::class.java).allowMainThreadQueries().build()
    private val settings = AppSettingsStore(context, "activities_${System.nanoTime()}")
    private val clock = FakeClock(Instant.parse("2026-11-07T08:00:00Z").toEpochMilli(), tickMs = 0)
    private val repo = HerRepository(db, settings, clock)
    private val tools = ToolRegistry(repo, HybridRanker(repo), settings, CalendarDataSource(context), WebSearchClient())
    @After fun close() = db.close()

    private suspend fun activity(json: String) = tools.execute("shared_activity", json)

    @Test fun switchPauseResumeAndClearAfterDays() = runBlocking {
        val builder = ContextBuilder(repo, HybridRanker(repo), settings, CalendarDataSource(context))
        assertTrue(activity("""{"action":"START","mode":"STORY","title":"Tide","bookmark":"A blue door"}""").ok)
        assertTrue(activity("""{"action":"SAVE","title":"Tide","bookmark":"Mina opens the blue door with a coral key"}""").ok)
        assertTrue(activity("""{"action":"START","mode":"BOOK","title":"Dune","bookmark":"Chapter 3"}""").ok)
        assertTrue(activity("""{"action":"LIST"}""").payloadJson.contains("Tide"))
        assertFalse(activity("""{"action":"SAVE","title":"Tide","bookmark":"overwrite"}""").ok)
        clock.advance(9L * 24 * 3600000)
        val chat = builder.build("What were we doing?").systemBundle
        assertTrue(chat.contains("Tide") && chat.contains("Chapter 3"))
        assertFalse(chat.contains("coral key"))
        assertFalse(builder.build().systemBundle.contains("Chapter 3"))
        val resumed = activity("""{"action":"RESUME","title":"Tide","bookmark":"wrong"}""")
        assertTrue(resumed.payloadJson.contains("coral key"))
        assertEquals(1, repo.sharedActivities().count { it.data().getString("status") == "ACTIVE" })
        assertTrue(activity("""{"action":"PAUSE","title":"Tide"}""").ok)
        assertTrue(activity("""{"action":"END","title":"Tide"}""").ok)
        assertFalse(activity("""{"action":"RESUME","title":"Tide"}""").ok)
        assertEquals("Dune", repo.sharedActivities().single().data().getString("title"))
        assertTrue(repo.activeLong().isEmpty())
    }

    @Test fun personalNoteSurvivesNewBookmarksAndPausedNotesStayOutOfContext() = runBlocking {
        val builder = ContextBuilder(repo, HybridRanker(repo), settings, CalendarDataSource(context))
        assertTrue(activity("""{"action":"START","mode":"BOOK","title":"Cloud"}""").ok)
        val original = repo.sharedActivities().single()
        assertTrue(repo.editActivity(original, ActivityEdit.PIN, "No spoilers beyond chapter four"))
        assertFalse(repo.editActivity(original, ActivityEdit.CLEAR))
        assertTrue(activity("""{"action":"SAVE","title":"Cloud","bookmark":"Page 20"}""").ok)
        assertTrue(builder.build("read").systemBundle.contains("No spoilers"))
        assertTrue(repo.editActivity(repo.sharedActivities().single(), ActivityEdit.PAUSE))
        assertFalse(builder.build("read").systemBundle.contains("No spoilers"))
        assertFalse(activity("""{"action":"LIST"}""").payloadJson.contains("No spoilers"))
        assertTrue(activity("""{"action":"RESUME","title":"Cloud"}""").payloadJson.contains("No spoilers"))
        assertTrue(repo.editActivity(repo.sharedActivities().single(), ActivityEdit.CLEAR))
        assertTrue(repo.sharedActivities().isEmpty())
    }

    @Test fun holdsCasualNotificationsOnlyAndExpires() = runBlocking {
        repo.saveProfile(repo.getProfile().copy(timezone = "UTC"))
        clock.advance(4 * 3600000L)
        val policy = NotificationPolicy(settings)
        assertFalse(activity("""{"action":"START","mode":"QUIET","minutes":-1}""").ok)
        assertTrue(activity("""{"action":"START","mode":"QUIET","minutes":15}""").ok)
        assertEquals("quiet company", com.her.companion.initiativeBlock(repo, settings))
        assertFalse(policy.shouldNotify("chat", false, repo.now()).notify)
        assertTrue(policy.shouldNotify("urgent", true, repo.now()).notify)
        clock.advance(15 * 60000L)
        assertTrue(policy.shouldNotify("chat", false, repo.now()).notify)
        val until = clock.nowMillis() + 3600000
        settings.update { it.copy(lowDemandUntil = until) }
        assertTrue(activity("""{"action":"START","mode":"QUIET"}""").ok)
        assertTrue(activity("""{"action":"END","mode":"QUIET"}""").ok)
        assertEquals(until, settings.read().lowDemandUntil)
        assertEquals(0L, settings.read().quietCompanyUntil)
    }

    @Test fun cannotOverwriteOrChangeInBackground() = runBlocking {
        val start = """{"action":"START","mode":"WALK","title":"Park"}"""
        assertTrue(activity(start).ok)
        assertFalse(activity(start).ok)
        assertFalse(activity("""{"action":"SAVE","title":"Park","bookmark":"${"a".repeat(901)}"}""").ok)
        tools.runType = AgentRunType.NIGHTLY
        assertFalse(activity("""{"action":"END","title":"Park"}""").ok)
        assertEquals(1, repo.sharedActivities().size)
    }
}
