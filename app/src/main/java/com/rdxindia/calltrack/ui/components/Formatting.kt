package com.rdxindia.calltrack.ui.components

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * WHAT THIS FILE DOES
 * -------------------
 * Small display helpers shared by every list screen: turning epoch millis into something
 * a human reads, and seconds into "2m 13s".
 *
 * Kept out of the Composables so the screens stay about layout, and so these can be
 * unit-tested without an emulator.
 *
 * NOTE ON java.time
 * -----------------
 * java.time (Instant, LocalDate, DateTimeFormatter) is available from API 26, which is
 * exactly this app's minSdk — so no desugaring is needed. On an older minSdk these
 * imports would need coreLibraryDesugaring enabled.
 */

private val TIME_FORMAT: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())

private val DATE_TIME_FORMAT: DateTimeFormatter =
    DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.getDefault())

/**
 * "14:02" for calls today, "19 Jul, 14:02" otherwise.
 *
 * Showing the date only when it is not today keeps the common case scannable — most of
 * what the office looks at is from the last few hours.
 */
fun formatCallTime(epochMillis: Long): String {
    val zone = ZoneId.systemDefault()
    val dateTime = Instant.ofEpochMilli(epochMillis).atZone(zone)

    return if (dateTime.toLocalDate() == LocalDate.now(zone)) {
        dateTime.format(TIME_FORMAT)
    } else {
        dateTime.format(DATE_TIME_FORMAT)
    }
}

/** Full timestamp for the detail screen, where exactness is the point. */
fun formatFullTimestamp(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis)
        .atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm:ss", Locale.getDefault()))

/**
 * "45s", "2m 13s", "1h 04m". Returns "—" for zero, since a zero-duration call was never
 * connected and printing "0s" reads like a data error.
 */
fun formatDuration(seconds: Long): String = when {
    seconds <= 0 -> "—"
    seconds < 60 -> "${seconds}s"
    seconds < 3600 -> "${seconds / 60}m ${seconds % 60}s"
    // KOTLIN NOTE — `String.format` works as in Java; `%02d` zero-pads to two digits.
    else -> String.format(Locale.getDefault(), "%dh %02dm", seconds / 3600, (seconds % 3600) / 60)
}

/** "3 hours ago" style text for how long a missed call has gone unreturned. */
fun formatElapsed(sinceEpochMillis: Long, now: Long = System.currentTimeMillis()): String {
    val elapsedMinutes = (now - sinceEpochMillis) / 60_000

    return when {
        elapsedMinutes < 1 -> "just now"
        elapsedMinutes < 60 -> "$elapsedMinutes min ago"
        elapsedMinutes < 60 * 24 -> "${elapsedMinutes / 60} hr ago"
        else -> "${elapsedMinutes / (60 * 24)} d ago"
    }
}
