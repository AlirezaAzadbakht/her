package com.her

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.her.agent.prompt.ContextBuilder
import com.her.agent.tools.ToolRegistry
import com.her.core.FakeClock
import com.her.data.calendar.CalendarDataSource
import com.her.data.db.HerDatabase
import com.her.data.remote.WebSearchClient
import com.her.data.repository.HerRepository
import com.her.data.retrieval.HybridRanker
import com.her.data.secure.AppSettingsStore
import com.her.domain.AgentRunType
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
class PromptSizeTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val db = Room.inMemoryDatabaseBuilder(context, HerDatabase::class.java).allowMainThreadQueries().build()
    private val settings = AppSettingsStore(context, "prompt_size_${System.nanoTime()}")
    private val repo = HerRepository(db, settings, FakeClock(Instant.parse("2026-10-07T10:00:00Z").toEpochMilli()))
    private val tools = ToolRegistry(repo, HybridRanker(repo), settings, CalendarDataSource(context), WebSearchClient(), sql = com.her.data.db.SqlBrowser(db))
    private val contextBuilder = ContextBuilder(repo, HybridRanker(repo), settings, CalendarDataSource(context))

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun chatPromptStaysSmallAndStaticInstructionsLead() = runBlocking {
        val specs = tools.specsFor(AgentRunType.CHAT)
        val toolChars = specs.sumOf { it.name.length + it.description.length + it.parametersJson.length }
        val built = contextBuilder.build("hello")
        val system = built.messages.first().content.orEmpty()
        println("promptSize tools=${specs.size} toolChars=$toolChars systemChars=${system.length} bundleChars=${built.systemBundle.length}")
        assertEquals(118, specs.size)
        assertTrue("tool schemas grew to $toolChars", toolChars <= TOOL_CHARS)
        assertTrue("system prompt grew to ${system.length}", system.length <= SYSTEM_CHARS)
        assertTrue("context bundle grew to ${built.systemBundle.length}", built.systemBundle.length <= BUNDLE_CHARS)
        // Chat only feels and recalls; filing feelings is the nightly review's work.
        assertFalse(system.contains("save_emotional_thread"))
        assertFalse(built.systemBundle.contains("save_emotional_thread"))
        assertTrue(specs.none { it.name in com.her.agent.tools.REFLECTION_ONLY_TOOLS })
        assertTrue(com.her.agent.prompt.Identity.NIGHTLY_PHASES.any { it.prompt.contains("save_emotional_thread") })
        assertTrue(tools.specsFor(AgentRunType.NIGHTLY).map { it.name }.containsAll(com.her.agent.tools.REFLECTION_ONLY_TOOLS))
        // Rules that used to contradict each other stay settled.
        listOf("say you will keep it in mind", "MUST use send_companion_checkin", "never mention their silence", "Social-only reconnection requires").forEach {
            assertFalse(it, (system + com.her.agent.prompt.Identity.HOURLY_PROMPT).contains(it))
        }
        val clockAt = built.systemBundle.indexOf("Current local time")
        assertTrue(clockAt > 0)
        assertFalse(built.systemBundle.substring(0, clockAt).contains("Your feeling"))
    }

    /** OpenAI refuses a request with more than 128 tools, and then nothing she is asked gets an answer. */
    @Test
    fun everySwitchOnStillFitsOpenAisToolLimit() = runBlocking {
        settings.update { it.copy(webSearchEnabled = true, weatherEnabled = true, contactsEnabled = true) }
        AgentRunType.entries.forEach { type ->
            val offered = tools.specsFor(type).size
            println("promptSize $type allOn=$offered")
            assertTrue("$type offers $offered tools", offered <= 128)
        }
    }

    @Test
    fun weatherIsOfferedOnlyWhenItIsOn() = runBlocking {
        fun offered() = tools.specsFor(AgentRunType.CHAT).any { it.name == "get_weather" }
        assertFalse(offered())
        assertTrue(contextBuilder.build("Will it rain?").systemBundle.contains("Weather: off."))
        assertFalse("a morning note says nothing about the switch", contextBuilder.build().systemBundle.contains("Weather: off."))
        settings.update { it.copy(weatherEnabled = true) }
        assertTrue(offered())
        assertFalse(contextBuilder.build("Will it rain?").systemBundle.contains("Weather: off."))
    }

    /** From a real backup: a Persian morning note said Wednesday 18 Nov on Sunday the 15th. */
    @Test
    fun aPersianSpeakerGetsTheJalaliDate() = runBlocking {
        assertFalse(contextBuilder.build("hello").systemBundle.contains("Jalali"))
        repo.saveProfile(repo.getProfile().copy(timezone = "Asia/Tehran", preferredLanguage = "Persian"))
        val bundle = contextBuilder.build("سلام").systemBundle
        // 2026-10-07 10:00 UTC is Wednesday 15 Mehr 1405 in Tehran.
        assertTrue(bundle, bundle.contains("Jalali: چهارشنبه 15 مهر 1405"))
        assertTrue(bundle, bundle.contains("Thu Oct 8 (پنجشنبه 16 مهر)"))
    }

    @Test
    fun backgroundPassesGetNoConversationRules() = runBlocking {
        val system = contextBuilder.build().messages.first().content.orEmpty()
        println("promptSize backgroundSystemChars=${system.length}")
        assertTrue("background system prompt grew to ${system.length}", system.length <= BACKGROUND_SYSTEM_CHARS)
        listOf("Checklists:", "When they open their heart:", "Classify carefully", "Getting to know them:").forEach { assertFalse(it, system.contains(it)) }
        assertTrue(system.contains("Review:") && system.contains("send_learning_reminder") && system.contains("send_companion_checkin"))
    }

    @Test
    fun aBirthdayTomorrowSaysTomorrow() = runBlocking {
        // 2026-10-07 10:00 UTC; from a live briefing that called tomorrow's birthday "today".
        tools.execute("update_person", """{"name":"Neda","birthday":"2026-10-08"}""")
        assertTrue(contextBuilder.build().systemBundle.contains("2026-10-08 Neda's birthday (tomorrow)"))
    }

    @Test
    fun writingInPersianIsEnoughForJalali() = runBlocking {
        repo.saveProfile(repo.getProfile().copy(timezone = "Asia/Tehran"))
        repo.saveMessage(repo.newChatMessage(com.her.domain.MessageRole.USER, "فردا ساعت چند جلسه دارم؟", com.her.domain.MessageStatus.SENT))
        assertTrue(contextBuilder.build("فردا ساعت چند جلسه دارم؟").systemBundle.contains("Jalali: چهارشنبه 15 مهر 1405"))
    }

    @Test
    fun longChatHistoryStaysWithinBudget() = runBlocking {
        repeat(24) { i ->
            val role = if (i % 2 == 0) com.her.domain.MessageRole.USER else com.her.domain.MessageRole.ASSISTANT
            repo.saveMessage(repo.newChatMessage(role, "m$i " + "x".repeat(3_000), com.her.domain.MessageStatus.SENT))
        }
        repo.saveMessage(repo.newChatMessage(com.her.domain.MessageRole.USER, "short", com.her.domain.MessageStatus.SENT))
        val history = contextBuilder.build("short").messages.drop(2)
        val chars = history.sumOf { it.content.orEmpty().length }
        assertTrue("history grew to $chars", chars <= com.her.agent.prompt.HISTORY_CHARS)
        assertEquals("short", history.last().content)
        // The newest four go whole; older ones are clipped, so more of the conversation fits.
        assertEquals(6, history.size)
        assertTrue(history.first().content!!.endsWith("…"))
        assertFalse(history[history.size - 2].content!!.endsWith("…"))
    }

    @Test
    fun herUnansweredMessagesBecomeOneNoteAtTheEnd() = runBlocking {
        say(com.her.domain.MessageRole.USER, "Mark the Excel task done")
        say(com.her.domain.MessageRole.ASSISTANT, "Done, marked it.")
        say(com.her.domain.MessageRole.ASSISTANT, "Morning! Dentist at 10.", """{"proactive":true}""")
        say(com.her.domain.MessageRole.ASSISTANT, "How is Peyman these days?", """{"proactive":true,"initiative":"person:p1"}""")
        say(com.her.domain.MessageRole.ASSISTANT, "Take your vitamin D", """{"reminder":"r1"}""")
        val history = contextBuilder.build().messages.drop(2)
        val note = history.last()
        val text = note.content.orEmpty()
        assertEquals("system", note.role)
        assertTrue(text, text.startsWith(com.her.agent.prompt.UNANSWERED_NOTE))
        assertTrue(text, text.indexOf("Dentist") in 0 until text.indexOf("Peyman") && text.indexOf("Peyman") < text.indexOf("vitamin D"))
        // Her reply to their message is not one she sent on her own: it stays her turn.
        assertEquals("assistant", history[history.size - 2].role)
        assertEquals("Done, marked it.", history[history.size - 2].content)
        assertTrue(history.none { it.role == "assistant" && "[sent" in it.content.orEmpty() })

        // Once they write, a chat turn sees her messages as her own turns again.
        say(com.her.domain.MessageRole.USER, "hi")
        val chat = contextBuilder.build("hi").messages.drop(2)
        assertTrue(chat.none { it.content.orEmpty().startsWith(com.her.agent.prompt.UNANSWERED_NOTE) })
        assertEquals("hi", chat.last().content)

        // A single unanswered message is left as it is.
        say(com.her.domain.MessageRole.ASSISTANT, "Lunch with Sara at 1.", """{"proactive":true}""")
        assertEquals("assistant", contextBuilder.build().messages.last().role)
    }

    private suspend fun say(role: com.her.domain.MessageRole, text: String, meta: String? = null) =
        repo.saveMessage(repo.newChatMessage(role, text, com.her.domain.MessageStatus.SENT, meta))

    @Test
    fun queryRecordsNamesTheLocalTimeOfAStoredMoment() = runBlocking {
        repo.saveProfile(repo.getProfile().copy(timezone = "Asia/Tehran"))
        assertTrue(tools.execute("create_task", """{"title":"Call dad","dueAt":"2026-12-16T19:00:00+03:30"}""").ok)
        val result = tools.execute("query_records", """{"sql":"SELECT title, dueAt FROM tasks WHERE deletedAt IS NULL"}""")
        assertTrue(result.payloadJson, result.payloadJson.contains("1797435000000 (Wednesday, December 16, 2026 at 7:00 PM)"))
    }

    private companion object {
        // Just above the trimmed sizes (tools 38159, system 27410, empty bundle 776).
        // Raised for rename_list, then clear_done, then the reply field on quiet saves.
        const val TOOL_CHARS = 50_750
        // Raised for the crisis lines and trusted person in the safety rule, for when to read the app guide, for replying with quiet saves, and for emoji reactions.
        const val SYSTEM_CHARS = 41_100
        const val BACKGROUND_SYSTEM_CHARS = 10_000
        const val BUNDLE_CHARS = 1_100
    }
}
