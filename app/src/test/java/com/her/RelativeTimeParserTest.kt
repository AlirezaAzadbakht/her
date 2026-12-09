package com.her

import com.her.core.JalaliDate
import com.her.core.RelativeTimeParser
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RelativeTimeParserTest {
    private val now = ZonedDateTime.of(LocalDate.of(2026, 9, 11), LocalTime.of(15, 0), ZoneId.of("UTC"))

    @Test
    fun aDeadlineCanBeAWholeMonthAndMeansItsLastDay() {
        assertEquals(LocalDate.of(2027, 3, 31), RelativeTimeParser.parseDeadline("March 2027", now)?.toLocalDate())
        assertEquals(LocalDate.of(2027, 2, 28), RelativeTimeParser.parseDeadline("By Feb 2027", now)?.toLocalDate())
        assertEquals(LocalDate.of(2026, 9, 18), RelativeTimeParser.parseDeadline("next Friday", now)?.toLocalDate())
        assertNull(RelativeTimeParser.parseDeadline("sometime soon", now))
    }

    @Test
    fun anEventTimeCannotBeAWholeMonth() {
        assertNull(RelativeTimeParser.parse("March 2027", now))
    }

    @Test
    fun tomorrowAndInThreeDays() {
        assertEquals(LocalDate.of(2026, 9, 12), RelativeTimeParser.parse("tomorrow", now)?.toLocalDate())
        assertEquals(LocalDate.of(2026, 9, 14), RelativeTimeParser.parse("in three days", now)?.toLocalDate())
    }

    @Test
    fun aBareDurationCountsFromNow() {
        mapOf(
            "a week" to now.plusWeeks(1), "two weeks" to now.plusWeeks(2), "3 days" to now.plusDays(3),
            "a month" to now.plusMonths(1), "in two weeks" to now.plusWeeks(2), "for two weeks" to now.plusWeeks(2),
            "دو هفته" to now.plusWeeks(2), "یک هفته" to now.plusWeeks(1), "۳ روز" to now.plusDays(3),
            "یه ماه" to now.plusMonths(1), "تا دو هفته دیگه" to now.plusWeeks(2), "دو ساعت" to now.plusHours(2),
        ).forEach { (phrase, expected) -> assertEquals(phrase, expected, RelativeTimeParser.parse(phrase, now)) }
        assertNull(RelativeTimeParser.parse("2 days ago", now))
    }

    /** From a live run: a Persian chat said "by Friday", and `remember` got "جمعه", which nothing read. */
    @Test
    fun persianWeekdaysReadLikeTheirEnglishNames() {
        listOf(
            "جمعه" to "friday", "شنبه" to "saturday", "یکشنبه" to "sunday", "یک‌شنبه" to "sunday", "يكشنبه" to "sunday",
            "دوشنبه" to "monday", "سه‌شنبه" to "tuesday", "سه شنبه" to "tuesday", "سهشنبه" to "tuesday",
            "چهارشنبه" to "wednesday", "پنجشنبه" to "thursday", "پنج‌شنبه" to "thursday", "جمعة" to "friday",
            "جمعه ساعت ۵ عصر" to "friday at 5pm", "جمعه ساعت ۹ صبح" to "friday at 9am", "دوشنبه ۱۰:۳۰" to "monday 10:30",
            "تا جمعه" to "by friday", "تا یکشنبه ساعت ۸ شب" to "by sunday at 8pm",
            "این شنبه" to "this saturday", "روز جمعه" to "on friday", "هر دوشنبه" to "every monday", "جمعه‌ها" to "fridays",
            "جمعه بعد" to "next friday", "جمعهٔ آینده" to "next friday", "جمعه‌ی بعد" to "next friday", "شنبه دیگه" to "next saturday",
        ).forEach { (persian, english) ->
            val expected = RelativeTimeParser.parse(english, now)
            assertNotNull(english, expected)
            assertEquals(persian, expected, RelativeTimeParser.parse(persian, now))
        }
        // Said on a Friday afternoon, a morning that is gone means next week's, as in English.
        assertEquals(LocalDate.of(2026, 9, 18), RelativeTimeParser.parse("جمعه ساعت ۹ صبح", now)?.toLocalDate())
        // The context's Jalali dates put the weekday first.
        assertEquals(JalaliDate.parse("27 شهریور 1405", now), RelativeTimeParser.parse("جمعه 27 شهریور 1405", now)?.toLocalDate())
        assertEquals(LocalTime.of(10, 0), RelativeTimeParser.parse("جمعه ۲۷ شهریور ساعت ۱۰", now)?.toLocalTime())
        listOf("شب", "شنبه‌بازار", "جمعهات").forEach { assertNull(it, RelativeTimeParser.parse(it, now)) }
    }

    @Test
    fun nextFriday() {
        // 2026-09-11 is Friday, so next Friday is 2026-09-18
        assertEquals(LocalDate.of(2026, 9, 18), RelativeTimeParser.parse("next Friday", now)?.toLocalDate())
    }

    @Test
    fun plainWeekdayWithAClockIsTheUpcomingOne() {
        // 2026-09-11 is Friday, 15:00.
        assertEquals(ZonedDateTime.of(LocalDate.of(2026, 9, 17), LocalTime.of(9, 0), ZoneId.of("UTC")), RelativeTimeParser.parse("Thursday at 9am", now))
        assertEquals(ZonedDateTime.of(LocalDate.of(2026, 9, 13), LocalTime.of(20, 0), ZoneId.of("UTC")), RelativeTimeParser.parse("every Sunday at 8pm", now))
        assertEquals(ZonedDateTime.of(LocalDate.of(2026, 9, 11), LocalTime.of(17, 0), ZoneId.of("UTC")), RelativeTimeParser.parse("Friday at 5:00 PM", now))
    }

    @Test
    fun todaysWeekdayAtAPassedClockMeansNextWeek() {
        assertEquals(LocalDate.of(2026, 9, 18), RelativeTimeParser.parse("Friday at 9am", now)?.toLocalDate())
    }

    @Test
    fun partsOfTheDay() {
        assertEquals(ZonedDateTime.of(LocalDate.of(2026, 9, 17), LocalTime.of(9, 0), ZoneId.of("UTC")), RelativeTimeParser.parse("Thursday morning", now))
        assertEquals(ZonedDateTime.of(LocalDate.of(2026, 9, 12), LocalTime.of(20, 0), ZoneId.of("UTC")), RelativeTimeParser.parse("tomorrow night", now))
        assertEquals(18, RelativeTimeParser.parse("this evening", now)?.hour)
    }

    @Test
    fun namedNoonKeepsExplicitDatesAndWeekdayRollover() {
        assertEquals(now.toLocalDate().atTime(LocalTime.NOON).atZone(now.zone), RelativeTimeParser.parse("today at noon", now))
        assertEquals(now.toLocalDate().plusDays(1).atTime(LocalTime.NOON).atZone(now.zone), RelativeTimeParser.parse("tomorrow noon", now))
        assertEquals(now.toLocalDate().plusWeeks(1).atTime(LocalTime.NOON).atZone(now.zone), RelativeTimeParser.parse("Friday at NOON", now))
        val localNoon = now.withZoneSameInstant(ZoneId.of("Asia/Tehran")).toLocalDate().plusDays(1)
            .atTime(LocalTime.NOON).atZone(ZoneId.of("Asia/Tehran"))
        assertEquals(localNoon.toInstant(), RelativeTimeParser.parse("tomorrow at noon Asia/Tehran", now)?.toInstant())
    }

    @Test
    fun persianRelativeDays() {
        assertEquals(ZonedDateTime.of(LocalDate.of(2026, 9, 12), LocalTime.of(9, 0), ZoneId.of("UTC")), RelativeTimeParser.parse("فردا ساعت ۹ صبح", now))
        assertEquals(LocalDate.of(2026, 9, 13), RelativeTimeParser.parse("پس‌فردا", now)?.toLocalDate())
        assertEquals(LocalDate.of(2026, 9, 11), RelativeTimeParser.parse("امروز", now)?.toLocalDate())
    }

    @Test
    fun trailingZoneNamesTheClock() {
        assertEquals(
            ZonedDateTime.of(LocalDate.of(2026, 9, 22), LocalTime.of(10, 0), ZoneId.of("Asia/Tehran")).toInstant(),
            RelativeTimeParser.parse("2026-09-22 10:00 Asia/Tehran", now)?.toInstant(),
        )
        assertEquals(
            ZonedDateTime.of(LocalDate.of(2026, 9, 22), LocalTime.of(10, 0), ZoneId.of("UTC")).toInstant(),
            RelativeTimeParser.parse("2026-09-22 10:00 UTC", now.withZoneSameInstant(ZoneId.of("Asia/Tehran")))?.toInstant(),
        )
        assertEquals(
            ZonedDateTime.of(LocalDate.of(2027, 3, 20), LocalTime.of(19, 10), ZoneId.of("Europe/Istanbul")).toInstant(),
            RelativeTimeParser.parse("2027-03-20 19:10 Europe/Istanbul", now)?.toInstant(),
        )
    }

    @Test
    fun aClockRangeKeepsItsStart() {
        assertEquals(ZonedDateTime.of(LocalDate.of(2027, 9, 23), LocalTime.of(10, 0), ZoneId.of("UTC")), RelativeTimeParser.parse("۱۴۰۶/۰۷/۰۱ ساعت ۱۰ تا ۱۱ صبح", now))
        assertEquals(ZonedDateTime.of(LocalDate.of(2026, 9, 12), LocalTime.of(14, 0), ZoneId.of("UTC")), RelativeTimeParser.parse("tomorrow at 2 to 3 pm", now))
    }

    @Test
    fun deadlineWordsStillNameTheDay() {
        assertEquals(LocalDate.of(2026, 9, 17), RelativeTimeParser.parse("before next Thursday", now)?.toLocalDate())
        assertEquals(LocalDate.of(2026, 9, 12), RelativeTimeParser.parse("by tomorrow", now)?.toLocalDate())
    }

    @Test
    fun lastWeekAndNextMonth() {
        assertEquals(LocalDate.of(2026, 9, 4), RelativeTimeParser.parse("last week", now)?.toLocalDate())
        assertEquals(LocalDate.of(2026, 10, 11), RelativeTimeParser.parse("next month", now)?.toLocalDate())
    }

    @Test
    fun thisEvening() {
        val parsed = RelativeTimeParser.parse("this evening", now)
        assertNotNull(parsed)
        assertEquals(18, parsed!!.hour)
    }

    @Test
    fun isoOffsetDateTime() {
        val tehran = ZonedDateTime.of(LocalDate.of(2026, 9, 13), LocalTime.of(0, 6), ZoneId.of("Asia/Tehran"))
        val parsed = RelativeTimeParser.parse("2026-09-15T10:00:00+03:30", tehran)
        assertNotNull(parsed)
        assertEquals(LocalDate.of(2026, 9, 15), parsed!!.toLocalDate())
        assertEquals(10, parsed.hour)
        assertEquals(0, parsed.minute)
    }

    @Test
    fun spaceSeparatedDateTime() {
        val parsed = RelativeTimeParser.parse("2026-09-15 10:00", now)
        assertNotNull(parsed)
        assertEquals(LocalDate.of(2026, 9, 15), parsed!!.toLocalDate())
        assertEquals(10, parsed.hour)
    }

    @Test
    fun naturalContextBundleFormat() {
        val tehran = ZonedDateTime.of(LocalDate.of(2026, 9, 13), LocalTime.of(0, 6), ZoneId.of("Asia/Tehran"))
        val parsed = RelativeTimeParser.parse("Tuesday, September 15, 2026 at 10:00 AM Asia/Tehran", tehran)
        assertNotNull(parsed)
        assertEquals(LocalDate.of(2026, 9, 15), parsed!!.toLocalDate())
        assertEquals(10, parsed.hour)
        assertEquals(ZoneId.of("Asia/Tehran"), parsed.zone)
    }

    @Test
    fun englishMonthDayYear() {
        val tehran = ZonedDateTime.of(LocalDate.of(2026, 9, 13), LocalTime.of(11, 0), ZoneId.of("Asia/Tehran"))
        val parsed = RelativeTimeParser.parse("September 27, 2026", tehran)
        assertNotNull(parsed)
        assertEquals(LocalDate.of(2026, 9, 27), parsed!!.toLocalDate())
        assertEquals(0, parsed.hour)
    }

    @Test
    fun nextTuesdayAtTen() {
        val tehran = ZonedDateTime.of(LocalDate.of(2026, 9, 13), LocalTime.of(0, 6), ZoneId.of("Asia/Tehran"))
        val parsed = RelativeTimeParser.parse("next Tuesday at 10am", tehran)
        assertNotNull(parsed)
        assertEquals(LocalDate.of(2026, 9, 15), parsed!!.toLocalDate())
        assertEquals(10, parsed.hour)
        assertEquals(0, parsed.minute)
    }
}
