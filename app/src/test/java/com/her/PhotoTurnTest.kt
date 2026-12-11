package com.her

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.her.agent.prompt.ContextBuilder
import com.her.core.FakeClock
import com.her.data.calendar.CalendarDataSource
import com.her.data.db.HerDatabase
import com.her.data.remote.Attachments
import com.her.data.remote.toJsonArray
import com.her.data.repository.HerRepository
import com.her.data.retrieval.HybridRanker
import com.her.data.secure.AppSettingsStore
import com.her.domain.MessageRole
import com.her.domain.MessageStatus
import java.io.File
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import com.her.agent.runner.AgentOrchestrator
import com.her.agent.tools.ToolRegistry
import com.her.data.remote.LlmClient
import com.her.data.remote.LlmException
import com.her.data.remote.WebSearchClient
import com.her.data.secure.LlmSettings
import com.her.domain.LlmMessage
import com.her.domain.LlmResponse
import com.her.domain.LlmUsage
import com.her.domain.ToolSpec
import com.her.notify.Notifier
import com.her.notify.NotificationPolicy
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A photo goes to the model as itself with the message it came with, and only while that message waits for her. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class PhotoTurnTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val db = Room.inMemoryDatabaseBuilder(context, HerDatabase::class.java).allowMainThreadQueries().build()
    private val settings = AppSettingsStore(context, "photo_${System.nanoTime()}")
    private val repo = HerRepository(db, settings, FakeClock(Instant.parse("2026-10-07T10:00:00Z").toEpochMilli()))
    private val dir = File(context.cacheDir, "attachments_${System.nanoTime()}")
    private val attachments = Attachments(dir)
    private val builder = ContextBuilder(repo, HybridRanker(repo), settings, CalendarDataSource(context), attachments = attachments)

    @After
    fun tearDown() {
        db.close()
        dir.deleteRecursively()
    }

    private suspend fun say(text: String, status: MessageStatus, images: List<String>) =
        repo.saveMessage(repo.newChatMessage(MessageRole.USER, text, status,
            JSONObject().put("shared", "A cat on a sofa.").put("images", JSONArray(images)).toString()))

    private fun parts(text: String, messages: List<com.her.domain.LlmMessage>): Any =
        messages.toJsonArray().let { a -> (0 until a.length()).map { a.getJSONObject(it) }.last { it.optString("content").contains(text) || it.opt("content") is JSONArray && it.toString().contains(text) } }.get("content")

    @Test
    fun theWaitingMessageCarriesItsPhotosAndAnAnsweredOneOnlyItsText() = runBlocking {
        val old = attachments.save(byteArrayOf(1))
        val a = attachments.save(byteArrayOf(2))
        val b = attachments.save(byteArrayOf(3))
        say("earlier photo", MessageStatus.SENT, listOf(old))
        say("what plant is this?", MessageStatus.PENDING, listOf(a, b, "../secrets.jpg"))

        val messages = builder.build("what plant is this?").messages
        val now = parts("what plant is this?", messages) as JSONArray
        assertEquals(listOf("text", "image_url", "image_url"), (0 until now.length()).map { now.getJSONObject(it).getString("type") })
        assertEquals("data:image/jpeg;base64,Ag==", now.getJSONObject(1).getJSONObject("image_url").getString("url"))
        // Told the photo is there, or the reading under it passes for all she has.
        assertTrue(now.getJSONObject(0).getString("text").contains("you can see it"))
        assertFalse((parts("earlier photo", messages) as String).contains("you can see it"))
        assertEquals("A cat on a sofa.", (parts("earlier photo", messages) as String).substringAfterLast("\n"))

        attachments.delete(listOf(a, b))
        assertNull(attachments.file(a))
        assertNull(attachments.file("../secrets.jpg"))
    }

    @Test
    fun aModelThatTurnsThePhotoDownGetsItsReadingAndSaysSo() = runBlocking {
        val seen = mutableListOf<List<LlmMessage>>()
        val llm = object : LlmClient() {
            override suspend fun stream(settings: LlmSettings, messages: List<LlmMessage>, tools: List<ToolSpec>, onDelta: (String) -> Unit): LlmResponse {
                seen += messages
                if (messages.any { it.imageDataUrls.isNotEmpty() }) throw LlmException("LLM request failed (400): image input is not supported", 400)
                return LlmResponse(LlmMessage("assistant", "From the description, a cat."), LlmUsage(1, 1, 1), "{}")
            }
        }
        val ranker = HybridRanker(repo)
        val calendar = CalendarDataSource(context)
        val orchestrator = AgentOrchestrator(repo, llm, { LlmSettings("http://test", "key", "model") }, settings, builder,
            ToolRegistry(repo, ranker, settings, calendar, WebSearchClient()), object : Notifier(context) {}, NotificationPolicy(settings),
            retryDelayMs = { 0L }, attachments = attachments)
        val photo = attachments.save(byteArrayOf(4))
        say("what is this?", MessageStatus.PENDING, listOf(photo))

        val result = orchestrator.processOutbox()!!
        assertFalse(result.failed)
        assertEquals("From the description, a cat.", result.assistantText)
        // Sent once with the photo, then once more without it, told why.
        assertEquals(2, seen.size)
        val retried = seen[1].last { it.role == "user" }.content.orEmpty()
        assertTrue(retried, retried.contains("can't take images") && retried.contains("A cat on a sofa."))
        assertNull(attachments.file(photo))
    }
}
