package com.example.projectcapstone

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

class WorkspaceScheduleTest {
    private val zone = ZoneId.of("Asia/Jakarta")

    @Test
    fun timestampUsesSelectedDateTimeAndZone() {
        assertEquals(
            "2026-12-05T09:30:00+07:00",
            workspaceScheduleTimestamp(LocalDate.of(2026, 12, 5), LocalTime.of(9, 30), zone)
        )
    }

    @Test
    fun backendUtcTimestampDisplaysInSelectedZone() {
        val expected = LocalDate.of(2026, 12, 5).atTime(9, 30).atZone(zone)
            .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT))
        assertEquals(expected, formatWorkspaceSchedule("2026-12-05T02:30:00.000Z", zone))
    }

    @Test
    fun missingOrUnrecognizedTimestampRemainsVisible() {
        assertEquals("-", formatWorkspaceSchedule(null, zone))
        assertEquals("invalid", formatWorkspaceSchedule("invalid", zone))
    }
}
