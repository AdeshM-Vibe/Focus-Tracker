package com.trackmyfocus.tracking

import java.time.Instant
import java.time.ZoneId

data class DaySlice(val date: String, val durationMs: Long)

fun splitByDay(start: Long, end: Long, zone: ZoneId): List<DaySlice> {
    if (end <= start) return emptyList()
    val result = mutableListOf<DaySlice>()
    var cursor = start
    while (cursor < end) {
        val date = Instant.ofEpochMilli(cursor).atZone(zone).toLocalDate()
        val boundary = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val next = minOf(end, boundary)
        check(next > cursor)
        result.add(DaySlice(date.toString(), next - cursor))
        cursor = next
    }
    return result
}
