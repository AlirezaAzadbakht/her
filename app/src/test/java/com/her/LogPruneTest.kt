package com.her

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.her.data.db.HerDatabase
import com.her.data.repository.HerRepository
import com.her.data.secure.AppSettingsStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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
}
