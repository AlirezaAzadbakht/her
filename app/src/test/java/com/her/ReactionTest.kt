package com.her

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.her.agent.prompt.ContextBuilder
import com.her.companion.CHECKIN
import com.her.companion.initiativeBlock
import com.her.companion.noteUnanswered
import com.her.core.FakeClock
import com.her.core.QuietHours
import com.her.data.calendar.CalendarDataSource
import com.her.data.db.HerDatabase
import com.her.data.repository.HerRepository
import com.her.data.retrieval.HybridRanker
import com.her.data.secure.AppSettingsStore
import com.her.domain.Feeling
import com.her.domain.MessageRole
import com.her.domain.MessageStatus
import com.her.feelings.Reaction
import com.her.feelings.emotionalState
import com.her.feelings.react
import com.her.feelings.reaction
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class ReactionTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val db = Room.inMemoryDatabaseBuilder(context, HerDatabase::class.java).allowMainThreadQueries().build()
    private val settings = AppSettingsStore(context, "reaction_${System.nanoTime()}")
    private val clock = FakeClock(Instant.parse("2026-10-17T08:00:00Z").toEpochMilli())
    private val repo = HerRepository(db, settings, clock)
    private val hour = 3_600_000L
    @After fun close() = db.close()

    private suspend fun say(role: MessageRole, text: String, meta: String? = null) =
        repo.newChatMessage(role, text, MessageStatus.SENT, meta).also { repo.saveMessage(it) }
    private suspend fun score(feeling: Feeling) = emotionalState(repo.companionRecords(), clock.nowMillis()).score(feeling)

    @Test fun reactingChangingAndTakingItBackLeavesOneFeelingAndKeepsTheRest() = runBlocking {
        val hers = say(MessageRole.ASSISTANT, "I'm proud of you.", """{"shownLists":["x"]}""")
        settings.update { it.copy(swipedNudges = 2) }
        react(repo, settings, hers.id, Reaction.Laugh)
        assertTrue(score(Feeling.PLAYFUL) > 0)
        react(repo, settings, hers.id, Reaction.Heart)
        assertEquals(Reaction.Heart, repo.getMessage(hers.id)!!.reaction())
        assertEquals("x", JSONObject(repo.getMessage(hers.id)!!.metadataJson!!).getJSONArray("shownLists").getString(0))
        assertEquals(0.0, score(Feeling.PLAYFUL), 1e-9)
        assertTrue(score(Feeling.TENDER) > 0)
        assertEquals(0, settings.read().swipedNudges)
        react(repo, settings, hers.id, null)
        assertNull(repo.getMessage(hers.id)!!.reaction())
        assertEquals(0.0, score(Feeling.TENDER), 1e-9)
        react(repo, settings, hers.id, Reaction.ThumbsDown)
        assertTrue(score(Feeling.PENSIVE) > 0)
        assertEquals(1, repo.companionRecords().size)
        // Nothing waits for an answer, so no reply starts.
        assertTrue(repo.pendingUserMessages().isEmpty())
        // Praise is a feeling, not proof she helped.
        assertEquals(0.5, emotionalState(repo.companionRecords(), clock.nowMillis()).purpose.getValue("usefulness"), 1e-9)
    }

    @Test fun onlyHerMessagesTakeAReaction() = runBlocking {
        val mine = say(MessageRole.USER, "hello")
        react(repo, settings, mine.id, Reaction.Heart)
        react(repo, settings, "missing", Reaction.Heart)
        assertNull(repo.getMessage(mine.id)!!.metadataJson)
        assertTrue(repo.companionRecords().isEmpty())
        assertNull(say(MessageRole.ASSISTANT, "hi", """{"reaction":"🍕"}""").reaction())
    }

    @Test fun sheSeesItInTheNextTurnAndInABackgroundPass() = runBlocking {
        val builder = ContextBuilder(repo, HybridRanker(repo), settings, CalendarDataSource(context))
        say(MessageRole.USER, "I passed the exam")
        val hers = say(MessageRole.ASSISTANT, "You did it!")
        react(repo, settings, hers.id, Reaction.Heart)
        val background = builder.build()
        assertTrue(background.systemBundle.contains("answered with a reaction: ❤️ to your message \"You did it!\""))
        // On her own line it would teach her to write one.
        assertEquals("You did it!", background.messages.last { it.role == "assistant" }.content)
        say(MessageRole.USER, "So, what's next?")
        val chat = builder.build("So, what's next?")
        assertEquals("[before writing this they reacted ❤️ to your message \"You did it!\"]\nSo, what's next?", chat.messages.last().content)
        assertFalse(chat.systemBundle.contains("answered with a reaction"))
    }

    @Test fun aReactionAnswersAMessageSheStarted() = runBlocking {
        repo.saveProfile(repo.getProfile().copy(timezone = "UTC", assistantName = "Her"))
        settings.update { it.copy(quietHours = QuietHours(0, 0)) }
        say(MessageRole.USER, "Off to work")
        clock.advance(26 * hour)
        val opening = say(MessageRole.ASSISTANT, "Are you okay?", """{"proactive":true,"initiative":"$CHECKIN"}""")
        val unanswered = "EMOTION_EVENT:UNANSWERED:${opening.id}"
        clock.advance(4 * hour)
        noteUnanswered(repo, swiped = false)
        assertTrue(score(Feeling.WISTFUL) > 0)
        assertEquals("waiting for them to write after checking in", initiativeBlock(repo, settings))
        react(repo, settings, opening.id, Reaction.ThumbsUp)
        assertEquals(0.0, score(Feeling.WISTFUL), 1e-9)
        assertNull(initiativeBlock(repo, settings))
        val version = repo.getCompanionRecord(unanswered)!!.version
        noteUnanswered(repo, swiped = true)
        assertEquals(version, repo.getCompanionRecord(unanswered)!!.version)
    }
}
