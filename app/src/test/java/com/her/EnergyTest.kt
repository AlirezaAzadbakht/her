package com.her

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.her.agent.tools.ToolRegistry
import com.her.agent.tools.energyAverages
import com.her.agent.tools.recentEnergyBand
import com.her.core.FakeClock
import com.her.data.calendar.CalendarDataSource
import com.her.data.db.HerDatabase
import com.her.data.remote.WebSearchClient
import com.her.data.repository.HerRepository
import com.her.data.retrieval.HybridRanker
import com.her.data.secure.AppSettingsStore
import com.her.notify.NotificationPolicy
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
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
class EnergyTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val db = Room.inMemoryDatabaseBuilder(context, HerDatabase::class.java).allowMainThreadQueries().build()
    private val settings = AppSettingsStore(context, "energy_${System.nanoTime()}")
    private val clock = FakeClock(Instant.parse("2026-10-07T10:00:00Z").toEpochMilli())
    private val repo = HerRepository(db, settings, clock)
    private val tools = ToolRegistry(repo, HybridRanker(repo), settings, CalendarDataSource(context), WebSearchClient())

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun call(name: String, args: String) = tools.execute(name, args).also { assertTrue(it.payloadJson, it.ok) }.let { JSONObject(it.payloadJson) }

    @Test
    fun recentWeekIsAveragedApartFromTheWeeksBefore() = runBlocking {
        call("log_energy", """{"level":4}""")
        clock.advance(10L * 24 * 60 * 60 * 1000)
        call("log_energy", """{"level":2,"social":1,"drained":"office party"}""")
        call("log_energy", """{"level":1}""")
        val energy = call("get_energy", "{}")
        assertEquals(3, energy.getInt("count"))
        assertEquals(1.5, energy.getDouble("average7Days"), 0.0)
        assertEquals(4.0, energy.getDouble("averageBefore"), 0.0)
        assertFalse(tools.execute("log_energy", """{"level":7}""").ok)
        assertFalse(tools.execute("log_energy", """{"level":2.5}""").ok)
        assertFalse(tools.execute("log_energy", """{"level":0}""").ok)
        // Zero means not given, and a feeling alone is enough; it doesn't count toward the averages.
        call("log_energy", """{"level":3,"social":0,"sensory":0}""")
        call("log_energy", """{"feeling":"restless"}""")
        assertEquals(2.0, call("get_energy", "{}").getDouble("average7Days"), 0.0)
    }

    @Test
    fun lowDemandHoldsNonUrgentNotificationsUntilItEnds() = runBlocking {
        val policy = NotificationPolicy(settings)
        val now = Instant.ofEpochMilli(clock.peek()).atZone(ZoneId.of("UTC"))
        call("set_low_demand", """{"hours":2}""")
        assertEquals("low demand", policy.shouldNotify("x", urgent = false, now = now).reason)
        assertTrue(policy.shouldNotify("x", urgent = true, now = now).notify)
        assertTrue(policy.shouldNotify("x", urgent = false, now = now.plusHours(3)).notify)
        call("set_low_demand", """{"hours":0}""")
        assertTrue(policy.shouldNotify("x", urgent = false, now = now).notify)
    }

    @Test
    fun aSustainedLowWeekIsADropAndFeedsThePlanner() = runBlocking {
        repeat(3) { call("log_energy", """{"level":4}""") }
        assertFalse(com.her.agent.tools.energyDropped(repo.energyAverages(clock.peek(), 3).first, repo.energyAverages(clock.peek(), 3).second))
        clock.advance(10L * 24 * 60 * 60 * 1000)
        repeat(2) { call("log_energy", """{"level":2}""") }
        // Two entries are not yet a week.
        assertFalse(repo.energyAverages(clock.peek(), 3).let { com.her.agent.tools.energyDropped(it.first, it.second) })
        call("log_energy", """{"level":1,"feeling":"flat"}""")
        assertTrue(repo.energyAverages(clock.peek(), 3).let { com.her.agent.tools.energyDropped(it.first, it.second) })
        assertFalse(com.her.agent.tools.energyDropped(3.0, 3.5))
        assertEquals("LOW", repo.recentEnergyBand(clock.peek()))
        assertEquals("LOW, from what they logged today", com.her.companion.capacityPlan(repo, 60, "").getString("energy"))
        assertEquals("HIGH", com.her.companion.capacityPlan(repo, 60, "HIGH").getString("energy"))
    }
}
