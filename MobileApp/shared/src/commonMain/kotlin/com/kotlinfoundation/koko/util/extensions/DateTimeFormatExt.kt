package com.kotlinfoundation.koko.util.extensions

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.format.DateTimeFormat
import kotlinx.datetime.format.char
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Instant

/** Day-first date format, e.g. `07.03.2026`. */
val DayMonthYearFormat: DateTimeFormat<LocalDate> =
    LocalDate.Format {
        day()
        char('.')
        monthNumber()
        char('.')
        year()
    }

/** Current wall-clock time in epoch milliseconds. */
fun nowEpochMillis(): Long = Clock.System.now().toEpochMilliseconds()

fun Long.asFormattedDate(
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
    format: DateTimeFormat<LocalDate> = DayMonthYearFormat,
): String = format.format(Instant.fromEpochMilliseconds(this).toLocalDateTime(timeZone).date)
