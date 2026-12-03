package com.example.projectcapstone

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.FormatStyle

internal fun workspaceScheduleTimestamp(date: LocalDate, time: LocalTime, zone: ZoneId): String =
    LocalDateTime.of(date, time).atZone(zone).toOffsetDateTime().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)

internal fun formatWorkspaceSchedule(value: String?, zone: ZoneId): String {
    if (value == null) return "-"
    return try {
        OffsetDateTime.parse(value).atZoneSameInstant(zone)
            .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT))
    } catch (e: DateTimeParseException) {
        value
    }
}
