package com.trackmyfocus.tracking
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class DaySlicesTest {
    @Test fun midnight() {
        val start = Instant.parse("2026-12-12T23:59:55Z").toEpochMilli()
        assertEquals(listOf(DaySlice("2026-12-12",5000), DaySlice("2026-12-13",5000)), splitByDay(start,start+10000,ZoneId.of("UTC")))
    }
    @Test fun reversedClock() {
        assertTrue(splitByDay(2000,1000,ZoneId.of("UTC")).isEmpty())
    }
    @Test fun daylightSaving() {
        val start = Instant.parse("2026-03-08T05:00:00Z").toEpochMilli()
        val end = Instant.parse("2026-03-09T04:00:00Z").toEpochMilli()
        assertEquals(listOf(DaySlice("2026-03-08",23*3600000L)),splitByDay(start,end,ZoneId.of("America/New_York")))
    }
}
