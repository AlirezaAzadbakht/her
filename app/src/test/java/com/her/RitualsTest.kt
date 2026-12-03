package com.her

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.her.companion.GOODNIGHT
import com.her.companion.minutesUntil
import com.her.companion.openings
import com.her.companion.togetherLabel
import com.her.core.FakeClock
import com.her.core.QuietHours
import com.her.data.db.HerDatabase
import com.her.data.repository.HerRepository
import com.her.data.secure.AppSettingsStore
import com.her.domain.MessageRole
import com.her.domain.MessageStatus
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class RitualsTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val db = Room.inMemoryDatabaseBuilder(context, HerDatabase::class.java).allowMainThreadQueries().build()
    private val settings = AppSettingsStore(context, "rituals_${System.nanoTime()}")
    // They met Her on a Saturday morning a year before the test's evening.
    private val clock = FakeClock(Instant.parse("2025-10-18T09:00:00Z").toEpochMilli(), tickMs = 0)
    private val repo = HerRepository(db, settings, clock)
    private val hour = 3_600_000L
    @After fun close() = db.close()

    private suspend fun user(text: String) = repo.newChatMessage(MessageRole.USER, text, MessageStatus.SENT).also { repo.saveMessage(it) }

    @Test fun anniversariesAndBedtimeWindow() {
        assertEquals("a month", togetherLabel(1))
        assertEquals("a year", togetherLabel(12))
        assertEquals("3 years", togetherLabel(36))
        assertNull(togetherLabel(2))
        assertEquals(90, minutesUntil(LocalTime.of(23, 0), LocalTime.of(0, 30)))
        assertEquals(0, minutesUntil(LocalTime.of(23, 30), LocalTime.of(23, 30)))
    }

    @Test fun aYearOnSheMarksItRecallsThatDayAndSaysGoodnight() = runBlocking {
        repo.saveProfile(repo.getProfile().copy(timezone = "UTC"))
        settings.update { it.copy(quietHours = QuietHours(23 * 60 + 30, 8 * 60)) }
        val then = user("Starting my new job at the bakery on Monday and I'm honestly terrified of the early shifts")
        user("ok")
        clock.advance(365 * 24 * hour + 11 * hour) // 2026-10-18 20:00
        user("Long day, finally home")
        clock.advance(2 * hour + 45 * 60_000) // 22:45, the hour before quiet hours begin
        val about = openings(repo, settings).map { it.about }
        assertTrue(about.toString(), "together:12" in about)
        assertTrue(about.toString(), "yearago:${then.id}" in about)
        assertTrue(about.toString(), GOODNIGHT in about)
        // The next morning it is none of these.
        clock.advance(10 * hour)
        assertTrue(openings(repo, settings).none { it.about == GOODNIGHT || it.about.startsWith("together:") || it.about.startsWith("yearago:") })
    }
}
