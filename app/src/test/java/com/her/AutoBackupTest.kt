package com.her

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.her.agent.runner.TurnWrites
import com.her.data.backup.AutoBackupProblem
import com.her.data.backup.Backup
import com.her.data.db.HerDatabase
import com.her.data.repository.HerRepository
import com.her.data.secure.AppSettingsStore
import com.her.domain.GroceryItem
import com.her.domain.GroceryStatus
import com.her.domain.MessageRole
import com.her.domain.MessageStatus
import java.io.File
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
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
class AutoBackupTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val db = HerDatabase.build(context)
    private val settings = AppSettingsStore(context, "auto_backup_${System.nanoTime()}")
    private val repo = HerRepository(db, settings)
    private val file = File(context.cacheDir, "her-backup.zip")

    @After
    fun tearDown() {
        db.close()
        context.deleteDatabase("her.db")
        context.deleteDatabase("restore.db")
    }

    // Room refuses transactions on the main thread, which is where Robolectric runs tests.
    private fun night(block: suspend () -> Unit = {}) = runBlocking(Dispatchers.IO) {
        block()
        Backup.auto(context, db, settings, System.currentTimeMillis())
        Thread.sleep(2) // the next change is later than this save
    }

    private suspend fun say(text: String) = repo.saveMessage(repo.newChatMessage(MessageRole.USER, text, MessageStatus.SENT))

    private fun turnOn(target: File = file) = settings.update { it.copy(autoBackupUri = Uri.fromFile(target).toString()) }

    @Test
    fun savesACopyThatCanBeRestored() {
        night { say("before it was on") }
        assertFalse("off until they pick a file", file.exists())

        turnOn()
        night { say("my sister is Mina") }
        assertNull(settings.read().autoBackupProblem)
        assertEquals(file.length(), settings.read().autoBackupBytes)
        Backup.stage(context, file.inputStream())
        HerDatabase.build(context, "restore.db").apply {
            openHelper.readableDatabase.query("SELECT content FROM chat_messages ORDER BY createdAt DESC LIMIT 1").use {
                assertTrue(it.moveToFirst())
                assertEquals("my sister is Mina", it.getString(0))
            }
            close()
        }
        assertFalse("nothing is left in the cache", File(context.cacheDir, "auto-backup.zip").exists())
    }

    @Test
    fun savesAgainOnlyWhenSomethingChanged() {
        turnOn()
        night { say("hello") }
        val first = settings.read().autoBackupAt
        night()
        assertEquals("a quiet day needs no new copy", first, settings.read().autoBackupAt)
        // A tick on the Lists tab, with no message to her.
        night { repo.saveGrocery(grocery("rice")) }
        assertTrue(settings.read().autoBackupAt > first)
    }

    @Test
    fun aWipedDatabaseDoesNotReplaceTheGoodCopy() {
        turnOn()
        night { say("everything she knows") }
        val good = file.readBytes()
        // As if the last copy had been far bigger than what is left now.
        settings.update { it.copy(autoBackupBytes = good.size * 3L) }
        night { say("hi, who are you?") }
        assertArrayEquals(good, file.readBytes())
        assertEquals(AutoBackupProblem.KEPT_OLDER, settings.read().autoBackupProblem)
    }

    /** What her tools returned can be most of the file, so clearing it must not look like a wiped database, nor hide one. */
    @Test
    fun clearingOldToolResultsIsNotAWipe() {
        val random = Random(1)
        suspend fun answeredBefore(chars: Int) {
            val page = buildString { repeat(chars) { append(('a'..'z').random(random)) } }
            val kept = TurnWrites.save(null, listOf(TurnWrites.Write("read_page", "{}", page)))
            repo.saveMessage(repo.newChatMessage(MessageRole.USER, "hi", MessageStatus.SENT, kept))
        }
        turnOn()
        night { answeredBefore(400_000) }
        val big = file.length()
        night { repo.pruneLogs() }
        assertNull(settings.read().autoBackupProblem)
        assertTrue("the smaller copy is saved", file.length() < big / 2)

        settings.update { it.copy(autoBackupBytes = big) }
        night {
            answeredBefore(100)
            repo.pruneLogs()
        }
        assertEquals(AutoBackupProblem.KEPT_OLDER, settings.read().autoBackupProblem)
    }

    @Test
    fun aPlaceThatStopsWorkingIsReportedUntilASaveWorks() {
        val gone = File(context.cacheDir, "unplugged/her-backup.zip")
        turnOn(gone)
        night { say("hello") }
        assertEquals(AutoBackupProblem.NOT_SAVED, settings.read().autoBackupProblem)
        assertEquals("so the next night tries again", 0L, settings.read().autoBackupAt)

        gone.parentFile!!.mkdirs()
        night()
        assertNull(settings.read().autoBackupProblem)
        assertTrue(gone.length() > 0)
    }

    private fun grocery(name: String) = System.currentTimeMillis().let { now ->
        GroceryItem(name, name, null, null, GroceryStatus.ACTIVE, null, 0.0, null, null, now, now, "phone", 1, null)
    }
}
