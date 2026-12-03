package com.her

import com.her.companion.relianceNote
import com.her.domain.ChatMessage
import com.her.domain.MessageRole
import com.her.domain.MessageStatus
import com.her.domain.Person
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class RelianceTest {
    private val zone = ZoneOffset.UTC
    private fun at(day: Int, hour: Int, text: String) = LocalDateTime.of(2026, 11, day, hour, 0).toInstant(zone).toEpochMilli()
        .let { ChatMessage("$day-$hour", MessageRole.USER, text, it, it, "d", 1, null, MessageStatus.SENT, null) }
    private val sara = Person("p", "Sara Ahmadi", "sister", null, null, null, null, 0.8, 0, 0, "d", 1, null)
    /** Five messages a day for [days] days, one of them at 1am. */
    private fun weeks(days: Int, text: (Int) -> String = { "just thinking out loud again" }) =
        (1..days).flatMap { d -> listOf(1, 10, 14, 19, 22).map { h -> at(d, h, text(d)) } }

    @Test fun mostlyHerIsNoticed() {
        val note = relianceNote(weeks(12), listOf(sara), zone)!!
        assertTrue(note, note.contains("12 of the last 14 days, 60 messages, 12 after midnight"))
    }

    @Test fun aLifeWithOthersInItOrAFewQuietDaysIsNot() {
        // Sara, or just "Sara" or "my sister", comes up most days.
        assertNull(relianceNote(weeks(12) { if (it % 3 == 0) "called my sister" else if (it % 3 == 1) "Sara says hi" else "work again" }, listOf(sara), zone))
        assertNull(relianceNote(weeks(9), listOf(sara), zone))
        assertNull(relianceNote(weeks(12).take(45), listOf(sara), zone))
        // "Sarah" is not Sara, and "sisterhood" is not a sister.
        assertNotNull(relianceNote(weeks(12) { "sisterhood and Sarahs" }, listOf(sara), zone))
    }
}
