package com.her

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.her.agent.runner.TurnWrites
import com.her.data.db.HerDatabase
import com.her.data.repository.HerRepository
import com.her.data.secure.AppSettingsStore
import com.her.domain.MessageRole
import com.her.domain.MessageStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class LogPruneTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val db = Room.inMemoryDatabaseBuilder(context, HerDatabase::class.java).allowMainThreadQueries().build()
    private val repo = HerRepository(db, AppSettingsStore(context, "her_log_prune_test_${System.nanoTime()}"))

    @After
    fun tearDown() = db.close()

    @Test
    fun logsOlderThanTwoWeeksGo() = runBlocking {
        repo.logActivity("tool", "save_memory", "{\"content\":\"something they later forgot\"}")
        repo.logDebug("tool", "save_memory {...}")
        val now = System.currentTimeMillis()
        repo.pruneLogs(now + 13L * 86_400_000)
        assertEquals(1, repo.observeActivity().first().size)
        assertEquals(1, repo.observeDebug().first().size)
        repo.pruneLogs(now + 15L * 86_400_000)
        assertEquals(0, repo.observeActivity().first().size)
        assertEquals(0, repo.observeDebug().first().size)
    }

    /** What her tools returned waits in a message for a retry. Where none can come, it's a hidden copy of what they may forget. */
    @Test
    fun toolResultsStayOnlyWhereARetryNeedsThem() = runBlocking {
        val metadata = TurnWrites.save("""{"images":["a.jpg"]}""", listOf(TurnWrites.Write("remember", "{}", """{"content":"something they later forgot"}""")))
        suspend fun message(status: MessageStatus, stoppedAt: Long? = null) =
            repo.newChatMessage(MessageRole.USER, "hi", status, metadata).copy(updatedAt = 1, deletedAt = stoppedAt).also { repo.saveMessage(it) }
        val waiting = message(MessageStatus.PENDING)
        val settled = listOf(message(MessageStatus.SENT), message(MessageStatus.PENDING, stoppedAt = 1))

        repo.pruneLogs()
        assertEquals("A retry needs it", waiting, repo.getMessage(waiting.id))
        val cleaned = settled.map { repo.getMessage(it.id)!! }
        cleaned.forEach {
            assertEquals("""{"images":["a.jpg"]}""", it.metadataJson)
            assertTrue("The automatic backup saves what changed", it.updatedAt > 1)
        }
        repo.pruneLogs()
        assertEquals("Once is enough, or every night would look like a change", cleaned, cleaned.map { repo.getMessage(it.id) })
    }
}
