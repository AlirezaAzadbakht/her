package com.her

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.her.agent.prompt.ContextBuilder
import com.her.agent.runner.AgentOrchestrator
import com.her.agent.runner.TurnState
import com.her.agent.tools.ToolRegistry
import com.her.data.calendar.CalendarDataSource
import com.her.data.db.HerDatabase
import com.her.data.remote.LlmClient
import com.her.data.remote.WebSearchClient
import com.her.data.repository.HerRepository
import com.her.data.retrieval.HybridRanker
import com.her.data.secure.AppSettingsStore
import com.her.data.secure.LlmSettings
import com.her.domain.LlmMessage
import com.her.domain.LlmResponse
import com.her.domain.LlmUsage
import com.her.domain.MessageRole
import com.her.domain.MessageStatus
import com.her.domain.ToolSpec
import com.her.notify.NotificationPolicy
import com.her.notify.Notifier
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class OutboxTest {
    private lateinit var db: HerDatabase
    private lateinit var repo: HerRepository
    private lateinit var orchestrator: AgentOrchestrator
    private lateinit var llm: RecordingLlm
    private val answers = mutableListOf<String>()
    private var visible = true

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        db = Room.inMemoryDatabaseBuilder(context, HerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val settings = AppSettingsStore(context)
        repo = HerRepository(db, settings)
        llm = RecordingLlm()
        val ranker = HybridRanker(repo)
        orchestrator = AgentOrchestrator(
            repo = repo,
            llm = llm,
            llmSettings = { LlmSettings("http://example.invalid", "test", "test") },
            settings = settings,
            contextBuilder = ContextBuilder(repo, ranker, settings, CalendarDataSource(context)),
            tools = ToolRegistry(repo, ranker, settings, CalendarDataSource(context), WebSearchClient()),
            notifier = object : Notifier(context) {
                override fun showAnswer(text: String) { answers += text }
            },
            policy = NotificationPolicy(settings),
            onScreen = { visible },
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun pendingBatchBecomesOneTurn() = runBlocking {
        orchestrator.enqueueUserMessage("We're out of coffee.")
        orchestrator.enqueueUserMessage("Also rice.")
        orchestrator.enqueueUserMessage("Amir's birthday is June 4.")

        val pending = repo.pendingUserMessages()
        assertEquals(3, pending.size)
        assertTrue(pending.all { it.status == MessageStatus.PENDING })

        val result = orchestrator.processOutbox()
        assertTrue(result != null && !result.failed)
        assertEquals("Heard all three.", result?.assistantText)

        val after = repo.pendingUserMessages()
        assertTrue(after.isEmpty())
        val users = repo.recentMessages(20).filter { it.role == MessageRole.USER }
        assertEquals(3, users.size)
        assertTrue(users.all { it.status == MessageStatus.SENT })

        val joined = llm.lastUserTexts.joinToString("\n\n")
        assertTrue(joined.contains("coffee"))
        assertTrue(joined.contains("rice"))
        assertTrue(joined.contains("Amir"))
        assertEquals(1, llm.streamCalls)
        assertTrue("she is on screen, so no notification", answers.isEmpty())
    }

    /** They answered one of her notifications, or wrote from the widget. */
    @Test
    fun anAnswerTheyCannotSeeIsNotified() = runBlocking {
        visible = false
        orchestrator.enqueueUserMessage("Yes, move it to Friday.")
        orchestrator.processOutbox()
        assertEquals(listOf("Heard all three."), answers)
        orchestrator.processOutbox()
        assertEquals("nothing left to answer", 1, answers.size)
    }

    /** They left mid-reply: the queued job waits for that answer and adds none of its own. */
    @Test
    fun leavingWhileSheAnswersGivesOneAnswer() = runBlocking {
        orchestrator.enqueueUserMessage("Move it to Friday.")
        llm.gate = CompletableDeferred()
        val inApp = launch(Dispatchers.Default) { orchestrator.processOutbox() }
        orchestrator.turnState.first { it !is TurnState.Idle }
        visible = false
        val queued = async(Dispatchers.Default) { orchestrator.processOutbox() }
        llm.gate!!.complete(Unit)
        inApp.join()
        assertNull(queued.await())
        assertEquals(1, llm.streamCalls)
        assertEquals(1, answers.size)
    }

    /** Android closed the app mid-reply: the queued job answers instead. */
    @Test
    fun theQueuedJobAnswersWhenTheAppIsClosed() = runBlocking {
        orchestrator.enqueueUserMessage("Move it to Friday.")
        llm.gate = CompletableDeferred()
        val inApp = launch(Dispatchers.Default) { orchestrator.processOutbox() }
        orchestrator.turnState.first { it !is TurnState.Idle }
        visible = false
        inApp.cancelAndJoin()
        assertTrue(answers.isEmpty())
        llm.gate = null
        assertEquals("Heard all three.", orchestrator.processOutbox()?.assistantText)
        assertEquals(1, answers.size)
        assertTrue(repo.pendingUserMessages().isEmpty())
    }

    /** She picked a waiting message up by herself, as the app opened or the connection came back: Stop has to reach that too. */
    @Test
    fun stopReachesAnAnswerNobodyOnScreenAskedFor() = runBlocking {
        orchestrator.enqueueUserMessage("Move it to Friday.")
        llm.gate = CompletableDeferred()
        val caller = async(Dispatchers.Default) { orchestrator.processOutbox() }
        orchestrator.turnState.first { it !is TurnState.Idle }
        orchestrator.stopAnswering()!!.join()
        assertNull("the caller goes on, with nothing to show", caller.await())
        assertTrue(orchestrator.turnState.value is TurnState.Idle)
        assertTrue("she said nothing", repo.recentMessages(10).none { it.role == MessageRole.ASSISTANT })
        assertEquals("their message is still there to take back", 1, repo.pendingUserMessages().size)
        assertNull("nothing left to stop", orchestrator.stopAnswering())
    }

    /** The worst moment to stop her is the one she starts thinking in: whatever isn't cleaned up then leaves her thinking for good. */
    @Test
    fun stoppingTheMomentSheStartsLeavesHerIdle() = runBlocking {
        orchestrator.enqueueUserMessage("Move it to Friday.")
        // Unconfined runs this inside the very line that says she is thinking.
        launch(Dispatchers.Unconfined) {
            orchestrator.turnState.first { it is TurnState.Thinking }
            orchestrator.stopAnswering()
        }
        assertNull(withContext(Dispatchers.Default) { orchestrator.processOutbox() })
        assertTrue(orchestrator.turnState.value is TurnState.Idle)
    }

    @Test
    fun swipingAwayAnAnswerIsNotIgnoringHer() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val shown = shadowOf(context.getSystemService(NotificationManager::class.java))
        fun buttons() = shown.getNotification(Notifier.NOTIFICATION_ID).actions.map { it.title.toString() }

        Notifier(context).showAnswer("**Friday** it is.")
        val answer = shown.getNotification(Notifier.NOTIFICATION_ID)
        assertNull(answer.deleteIntent)
        assertEquals("Friday it is.", answer.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(listOf("Reply", "❤️"), buttons())
        // A heart looks her message up by what she wrote, not by the plain words shown.
        assertEquals("**Friday** it is.", shadowOf(answer.actions.last().actionIntent).savedIntent.getStringExtra(Notifier.EXTRA_TEXT))

        Notifier(context).show("The board deck is due today.", briefing = false)
        assertNotNull(shown.getNotification(Notifier.NOTIFICATION_ID).deleteIntent)
        assertEquals(listOf("Reply", "Later", "❤️"), buttons())
    }

    private class RecordingLlm : LlmClient() {
        var streamCalls = 0
        @Volatile var gate: CompletableDeferred<Unit>? = null
        val lastUserTexts = mutableListOf<String>()

        override suspend fun stream(
            settings: LlmSettings,
            messages: List<LlmMessage>,
            tools: List<ToolSpec>,
            onDelta: (String) -> Unit,
        ): LlmResponse {
            streamCalls += 1
            lastUserTexts += messages.mapNotNull { it.content }
            gate?.await()
            onDelta("Heard all three.")
            return LlmResponse(
                message = LlmMessage(role = "assistant", content = "Heard all three."),
                usage = LlmUsage(1, 1, 1),
                rawJson = "{}",
            )
        }
    }
}
