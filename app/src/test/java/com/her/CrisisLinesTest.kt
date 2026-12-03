package com.her

import com.her.core.crisisLines
import org.junit.Assert.*
import org.junit.Test

class CrisisLinesTest {
    @Test fun iranByTimeZoneOtherwiseByRegion() {
        // A Persian phone set to the US region in Tehran still gets Iran's lines.
        assertTrue(crisisLines("Asia/Tehran", "US")!!.contains("[1480](tel:1480)"))
        assertTrue(crisisLines("America/New_York", "us")!!.contains("[988](tel:988)"))
        assertTrue(crisisLines("Europe/London", "GB")!!.contains("(tel:116123)"))
        assertNull(crisisLines("Asia/Tokyo", "JP"))
    }
}
