package com.her

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.her.agent.prompt.ContextBuilder
import com.her.agent.prompt.Identity
import com.her.agent.runner.AgentOrchestrator
import com.her.agent.tools.OPEN_TOOLS
import com.her.agent.tools.ToolGroup
import com.her.agent.tools.ToolRegistry
import com.her.core.FakeClock
import com.her.data.calendar.CalendarDataSource
import com.her.data.db.HerDatabase
import com.her.data.remote.LlmClient
import com.her.data.remote.LlmException
import com.her.data.remote.WebSearchClient
import com.her.data.repository.HerRepository
import com.her.data.retrieval.HybridRanker
import com.her.data.secure.AppSettingsStore
import com.her.data.secure.LlmSettings
import com.her.domain.AgentRunType
import com.her.domain.LlmMessage
import com.her.domain.LlmResponse
import com.her.domain.LlmToolCall
import com.her.domain.LlmUsage
import com.her.domain.ToolSpec
import com.her.notify.NotificationPolicy
import com.her.notify.Notifier
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class ToolGroupsTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val db = Room.inMemoryDatabaseBuilder(context, HerDatabase::class.java).allowMainThreadQueries().build()
    private val settings = AppSettingsStore(context, "tool_groups_${System.nanoTime()}")
    private val clock = FakeClock(Instant.parse("2026-12-24T10:00:00Z").toEpochMilli())
    private val repo = HerRepository(db, settings, clock)
    private val calendar = CalendarDataSource(context)
    private val tools = ToolRegistry(repo, HybridRanker(repo), settings, calendar, WebSearchClient(), sql = com.her.data.db.SqlBrowser(db))
    private val contextBuilder = ContextBuilder(repo, HybridRanker(repo), settings, calendar)
    private val llm = ScriptedLlm()
    private val orchestrator = AgentOrchestrator(repo, llm, { LlmSettings("http://example.invalid", "test", "test") }, settings, contextBuilder, tools,
        Notifier(context), NotificationPolicy(settings), retryDelayMs = { 0L })

    @After
    fun tearDown() = db.close()

    private fun offered(type: AgentRunType = AgentRunType.CHAT) = tools.specsFor(type).map { it.name }.toSet()

    @Test
    fun aMessageStartsWithoutTheGroupsButKnowsWhatTheyDo() = runBlocking {
        val grouped = ToolGroup.entries.flatMap { it.tools }.toSet()
        assertEquals("no group is open yet", emptySet<String>(), offered() intersect grouped)
        assertTrue(OPEN_TOOLS in offered())
        val system = contextBuilder.build("hello").messages.first().content.orEmpty()
        ToolGroup.entries.forEach {
            assertTrue(it.name, system.contains("- ${it.name.lowercase()}: "))
            assertFalse(it.name, system.contains(it.rules.lines().last()))
        }
        // The rules that are always there must not name a tool she doesn't have.
        grouped.forEach { assertFalse(it, Regex("\\b$it\\b").containsMatchIn(Identity.CHAT_PROMPT)) }
        // Every tool a group names exists, so opening it really offers them all.
        tools.openGroups += ToolGroup.entries
        assertEquals(emptySet<String>(), grouped - offered())
    }

    /** A rule that comes with a group must not ask for a tool only another group brings. */
    @Test
    fun aGroupsRulesOnlyUseToolsItBrings() {
        val all = tools.specs().map { it.name }
        ToolGroup.entries.forEach { group ->
            val with = tools.specsFor(AgentRunType.CHAT, setOf(group)).map { it.name }.toSet()
            assertEquals(group.name, emptyList<String>(), all.filter { it !in with && Regex("\\b$it\\b").containsMatchIn(group.rules) })
        }
    }

    @Test
    fun openingAGroupOffersItsToolsInTheSameTurn() = runBlocking {
        llm.script += call(OPEN_TOOLS, """{"group":"money"}""")
        llm.script += call("log_expense", """{"amount":200,"what":"lunch","category":"food"}""")
        llm.script += say("Noted.")
        orchestrator.enqueueUserMessage("spent 200 on lunch")
        assertEquals("Noted.", orchestrator.processOutbox()?.assistantText)
        assertFalse("log_expense" in llm.offered[0])
        assertTrue("log_expense" in llm.offered[1])
        assertEquals("the rules came with it, once and whole", 1, llm.lastMessages.count { it.role == "system" && it.content == ToolGroup.MONEY.rules })
        assertEquals(1, repo.expensesBetween(0, Long.MAX_VALUE).size)

        // "and 50 for coffee" a minute later needs no second opening; tomorrow does.
        clock.advance(60_000)
        llm.script += say("Okay.")
        orchestrator.enqueueUserMessage("and 50 for coffee")
        orchestrator.processOutbox()
        assertTrue("log_expense" in llm.offered.last())
        clock.advance(24 * 60 * 60_000L)
        llm.script += say("Morning.")
        orchestrator.enqueueUserMessage("good morning")
        orchestrator.processOutbox()
        assertFalse("log_expense" in llm.offered.last())
    }

    /** The first try opened the group and then the model failed: the retry must still have the tools. */
    @Test
    fun aRetriedMessageKeepsTheGroupItOpened() = runBlocking {
        llm.script += call(OPEN_TOOLS, """{"group":"focus"}""")
        llm.script += { throw LlmException("LLM request failed (400): bad", 400) }
        orchestrator.enqueueUserMessage("25 minutes on the report")
        assertTrue(orchestrator.processOutbox()!!.failed)
        clock.advance(2 * 60 * 60_000L)
        llm.script += say("Starting.")
        orchestrator.processOutbox()
        assertTrue("start_focus" in llm.offered.last())
    }

    @Test
    fun aGroupWithSomethingGoingOnIsOpenFromTheStart() = runBlocking {
        suspend fun open() = ToolGroup.atStart(repo, settings, emptyMap(), emptyList())
        assertEquals(emptySet<ToolGroup>(), open())
        assertTrue(tools.execute("save_learning_path", """{"id":"spanish","title":"Spanish","goal":"travel","level":"beginner","language":"English","minutesPerDay":10}""").payloadJson, repo.learningRecords().isNotEmpty())
        tools.execute("update_agent_state", """{"kind":"game","content":"20 Questions; secret: whale; question 3"}""")
        assertEquals(setOf(ToolGroup.LEARNING, ToolGroup.GAMES), open())
        tools.execute("update_agent_state", """{"kind":"game","content":"No game."}""")
        assertEquals(setOf(ToolGroup.LEARNING), open())
    }

    @Test
    fun backgroundRunsAreLeftAsTheyWere() {
        listOf(AgentRunType.HOURLY, AgentRunType.NIGHTLY, AgentRunType.BRIEFING).forEach { type ->
            assertFalse(OPEN_TOOLS in offered(type))
            assertTrue(type.name, "get_life_context" in offered(type) && "send_learning_reminder" in offered(type) && "get_expenses" in offered(type))
        }
    }

    private fun call(name: String, args: String): () -> LlmResponse =
        { LlmResponse(LlmMessage(role = "assistant", content = null, toolCalls = listOf(LlmToolCall("c-${System.nanoTime()}", name, args))), LlmUsage(1, 1, 1), "{}") }

    private fun say(text: String): () -> LlmResponse = { LlmResponse(LlmMessage(role = "assistant", content = text), LlmUsage(1, 1, 1), "{}") }

    private class ScriptedLlm : LlmClient() {
        val script = ArrayDeque<() -> LlmResponse>()
        val offered = mutableListOf<Set<String>>()
        var lastMessages: List<LlmMessage> = emptyList()

        override suspend fun stream(settings: LlmSettings, messages: List<LlmMessage>, tools: List<ToolSpec>, onDelta: (String) -> Unit): LlmResponse {
            offered += tools.map { it.name }.toSet()
            lastMessages = messages
            return script.removeFirst()()
        }
    }
}
