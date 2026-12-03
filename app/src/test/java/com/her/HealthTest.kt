package com.her

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.her.agent.tools.ToolRegistry
import com.her.core.FakeClock
import com.her.data.calendar.CalendarDataSource
import com.her.data.db.HerDatabase
import com.her.data.remote.WebSearchClient
import com.her.data.repository.HerRepository
import com.her.data.retrieval.HybridRanker
import com.her.data.secure.AppSettingsStore
import java.time.Instant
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
class HealthTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val db = Room.inMemoryDatabaseBuilder(context, HerDatabase::class.java).allowMainThreadQueries().build()
    private val settings = AppSettingsStore(context, "health_${System.nanoTime()}")
    private val clock = FakeClock(Instant.parse("2026-10-01T10:00:00Z").toEpochMilli())
    private val repo = HerRepository(db, settings, clock)
    private val tools = ToolRegistry(repo, HybridRanker(repo), settings, CalendarDataSource(context), WebSearchClient())
    private val day = 24 * 60 * 60 * 1000L

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun call(name: String, args: String) = tools.execute(name, args).also { assertTrue(it.payloadJson, it.ok) }.let { JSONObject(it.payloadJson) }

    @Test
    fun visitSummaryShowsEnergyByWeekAndMedicines() = runBlocking {
        call("log_energy", """{"level":4,"feeling":"hopeful"}""")
        call("log_medication", """{"name":"Sertraline","status":"TAKEN"}""")
        clock.advance(8 * day)
        call("log_energy", """{"level":2,"social":1,"drained":"office party"}""")
        call("log_energy", """{"level":1}""")
        call("log_medication", """{"name":"sertraline","status":"MISSED"}""")
        call("log_medication", """{"name":"sertraline","status":"SIDE_EFFECT","note":"dizzy in the mornings"}""")
        assertFalse(tools.execute("log_medication", """{"name":"x","status":"DOUBLED"}""").ok)

        val summary = call("get_visit_summary", """{"days":30}""")
        val weeks = summary.getJSONArray("energyByWeek")
        assertEquals(2, weeks.length())
        // Oldest week first, so the drop reads in order.
        assertEquals(4.0, weeks.getJSONObject(0).getDouble("level"), 0.0)
        assertEquals(1.5, weeks.getJSONObject(1).getDouble("level"), 0.0)
        assertEquals("office party", summary.getJSONArray("drainedBy").getString(0))
        val med = summary.getJSONArray("medicines")
        assertEquals(1, med.length())
        assertEquals(1, med.getJSONObject(0).getInt("taken"))
        assertEquals(1, med.getJSONObject(0).getInt("missed"))
        assertEquals("dizzy in the mornings", med.getJSONObject(0).getJSONArray("sideEffects").getString(0))

        // Logging the same missed dose again a message later must not read as two; two doses said at once do.
        assertTrue(call("log_medication", """{"name":"Sertraline","status":"MISSED","doses":0}""").getBoolean("alreadyLogged"))
        call("log_medication", """{"name":"iron","status":"MISSED","doses":2}""")
        val again = call("get_visit_summary", """{"days":0}""").getJSONArray("medicines")
        val missed = (0 until again.length()).associate { again.getJSONObject(it).getString("name").lowercase() to again.getJSONObject(it).getInt("missed") }
        assertEquals(mapOf("sertraline" to 1, "iron" to 2), missed)
        // One wrong entry can be taken back by the id the summary gives.
        val iron = (0 until again.length()).map { again.getJSONObject(it) }.first { it.getString("name") == "iron" }
        call("forget_memory", JSONObject().put("id", iron.getJSONArray("logs").getJSONObject(0).getString("id")).toString())
        assertEquals(1, call("get_visit_summary", "{}").getJSONArray("medicines").length())

        // A shorter window leaves out what came before it.
        val lastWeek = call("get_visit_summary", """{"days":7}""")
        assertEquals(1, lastWeek.getJSONArray("energyByWeek").length())
        assertEquals(0, lastWeek.getJSONArray("medicines").getJSONObject(0).getInt("taken"))
    }
}
