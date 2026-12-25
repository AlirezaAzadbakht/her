package com.her

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.her.agent.tools.ToolRegistry
import com.her.agent.tools.daysToRemember
import com.her.core.FakeClock
import com.her.data.calendar.CalendarDataSource
import com.her.data.db.HerDatabase
import com.her.data.remote.WebSearchClient
import com.her.data.repository.HerRepository
import com.her.data.retrieval.HybridRanker
import com.her.data.secure.AppSettingsStore
import com.her.domain.AgentRunType
import com.her.domain.LongTermMemory
import com.her.domain.MemorySource
import com.her.domain.MemoryStatus
import com.her.domain.MessageRole
import com.her.domain.MessageStatus
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class EpisodeTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val db = Room.inMemoryDatabaseBuilder(context, HerDatabase::class.java).allowMainThreadQueries().build()
    private val settings = AppSettingsStore(context, "episode_${System.nanoTime()}")
    private val clock = FakeClock(Instant.parse("2026-10-27T10:00:00Z").toEpochMilli(), tickMs = 0)
    private val repo = HerRepository(db, settings, clock)
    private val tools = ToolRegistry(repo, HybridRanker(repo), settings, CalendarDataSource(context), WebSearchClient(), { }).apply { runType = AgentRunType.NIGHTLY }

    @After fun close() = db.close()

    @Test
    fun sharedMomentsUseTheirOwnWordsAndRespectForgetting() = runBlocking {
        repo.saveProfile(repo.getProfile().copy(timezone = "UTC"))
        val text = "I finally rode my bicycle all the way to work!"
        val message = repo.newChatMessage(MessageRole.USER, text, MessageStatus.SENT)
        repo.saveMessage(message)
        suspend fun keep(quote: String) = tools.execute("remember", JSONObject()
            .put("type", "shared_moment").put("sourceMessageId", message.id).put("content", quote).toString())
        tools.runType = AgentRunType.NIGHTLY
        assertFalse(keep(text).ok)
        tools.runType = AgentRunType.CHAT
        assertFalse(keep("We rode together").ok)
        assertTrue(keep(text).ok)
        assertTrue(keep(text).ok)
        val moment = repo.sharedMoments().single()
        val browser = com.her.data.db.SqlBrowser(db)
        assertTrue(browser.knownTopics().none { moment.id in it.ids })
        assertTrue(browser.recentMemories().none { it.id == moment.id })
        assertEquals(text, moment.content)
        assertEquals(message.id, moment.sourceMessageId)
        assertTrue(tools.execute("remember", """{"content":"I bought a bicycle"}""").ok)
        assertEquals(listOf(moment.id), HybridRanker(repo).search("bicycle", listOf("shared_moment")).map { it.id })
        suspend fun offered() = com.her.companion.rituals(repo, settings, message).map { it.about }
        assertFalse(moment.id in offered())
        clock.set(Instant.parse("2026-11-27T10:00:00Z").toEpochMilli())
        assertTrue(moment.id in offered())
        settings.update { it.copy(initiativeEnabled = false) }
        assertTrue(com.her.companion.openings(repo, settings).isEmpty())
        repo.forgetKnowledge(moment.id)
        assertFalse(moment.id in offered())
        assertTrue(repo.sharedMoments().isEmpty())
        assertFalse(keep(text).ok)
        clock.set(Instant.parse("2027-10-27T10:00:00Z").toEpochMilli())
        assertFalse("yearago:${message.id}" in offered())
    }

    private suspend fun episode(period: String, start: String, content: String = "Talked about the move to Berlin") =
        tools.execute("save_episode", JSONObject().put("period", period).put("start", start).put("content", content).toString())

    /** A user message at 10:00 UTC on [day], plus a fact learned from it. */
    private suspend fun talk(day: String, fact: String): String {
        clock.set(Instant.parse("${day}T10:00:00Z").toEpochMilli())
        val message = repo.newChatMessage(MessageRole.USER, fact, MessageStatus.SENT)
        repo.saveMessage(message)
        val now = clock.nowMillis()
        repo.upsertLong(LongTermMemory("fact-$day", fact, "general", 0.8, 0.5, now, now, null, MemorySource.USER_EXPLICIT, message.id,
            null, now, null, MemoryStatus.ACTIVE, null, repo.deviceId, 1, null))
        return "fact-$day"
    }

    @Test
    fun aDayEpisodeIsReplacedNotDuplicatedAndForgottenWithItsFacts() = runBlocking {
        val fact = talk("2026-10-27", "I'm moving to Berlin next month")
        assertTrue(episode("day", "2026-10-27").ok)
        assertTrue(episode("day", "2026-10-27", "Planned the Berlin move and worried about the visa").ok)

        val saved = repo.getLong("episode:day:2026-10-27")!!
        assertEquals(2L, saved.version)
        assertEquals(1, repo.allLong().count { it.category == "episode" })
        assertTrue("episode:day:2026-10-27" in HybridRanker(repo).search("Berlin visa").map { it.id })

        repo.forgetKnowledge(fact)
        assertEquals("", repo.getLong("episode:day:2026-10-27")!!.content)
        assertFalse(episode("day", "2026-10-27").ok)
    }

    @Test
    fun emptyAndFutureDaysAreRefused() = runBlocking {
        val empty = JSONObject(episode("day", "2026-10-20").payloadJson)
        assertFalse("a day without conversation saves nothing, without counting as a failure", empty.getBoolean("saved"))
        assertNull(repo.getLong("episode:day:2026-10-20"))
        assertFalse(episode("day", "2026-10-28").ok)
        assertFalse(episode("week", "2026-10-21").ok)
    }

    @Test
    fun oldDaysRollUpIntoAWeekThatForgettingStillReaches() = runBlocking {
        for (day in listOf("2026-10-05", "2026-10-06", "2026-10-07")) {
            talk(day, "Something happened on $day")
            assertTrue(episode("day", day, "Notes for $day").ok)
        }
        talk("2026-10-27", "Back from the trip")
        val due = JSONObject(episode("day", "2026-10-27").payloadJson).getJSONArray("rollUpDue")
        assertEquals(1, due.length())
        assertEquals("2026-10-05", due.getJSONObject(0).getString("start"))
        assertEquals(3, due.getJSONObject(0).getJSONArray("episodes").length())

        val rolled = episode("week", "2026-10-05", "A busy first week of October")
        assertTrue(rolled.payloadJson, rolled.ok)
        assertEquals(MemoryStatus.ARCHIVED, repo.getLong("episode:day:2026-10-06")!!.status)
        val recalled = HybridRanker(repo).search("first week of October notes").map { it.id }
        assertTrue("episode:week:2026-10-05" in recalled)
        assertFalse("episode:day:2026-10-06" in recalled)
        assertEquals(0, JSONObject(episode("day", "2026-10-27").payloadJson).getJSONArray("rollUpDue").length())
        assertTrue("a retried roll-up still succeeds", episode("week", "2026-10-05", "A busy first week of October").ok)

        repo.forgetKnowledge("fact-2026-10-06")
        assertEquals("", repo.getLong("episode:day:2026-10-06")!!.content)
        assertEquals("", repo.getLong("episode:week:2026-10-05")!!.content)
        assertEquals("Notes for 2026-10-05", repo.getLong("episode:day:2026-10-05")!!.content)
    }

    @Test
    fun theNightlyReviewIsToldWhichDaysStillNeedAnEpisode() = runBlocking {
        repo.saveProfile(repo.getProfile().copy(timezone = "UTC"))
        talk("2026-10-25", "Quiet Sunday at home")
        talk("2026-10-26", "Long day at the office")
        clock.set(Instant.parse("2026-10-26T20:00:00Z").toEpochMilli())
        assertTrue(episode("day", "2026-10-26").ok)

        clock.set(Instant.parse("2026-10-27T03:00:00Z").toEpochMilli())
        assertEquals(listOf("2026-10-25"), daysToRemember(repo).map { it.toString() })

        clock.set(Instant.parse("2026-10-26T22:00:00Z").toEpochMilli())
        repo.saveMessage(repo.newChatMessage(MessageRole.USER, "One more thing before bed", MessageStatus.SENT))
        clock.set(Instant.parse("2026-10-27T03:00:00Z").toEpochMilli())
        assertEquals("a newer message makes the note out of date", listOf("2026-10-25", "2026-10-26"), daysToRemember(repo).map { it.toString() })
    }

    @Test
    fun onlyTheNightlyReviewWritesEpisodes() {
        assertTrue(tools.specsFor(AgentRunType.CHAT).none { it.name == "save_episode" })
        assertTrue(tools.specsFor(AgentRunType.NIGHTLY).any { it.name == "save_episode" })
    }
}
