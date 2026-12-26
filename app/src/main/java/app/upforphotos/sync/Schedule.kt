package app.upforphotos.sync

import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/** When automatic uploads start. The conditions "Wi-Fi only" and "only while charging" apply in addition. */
enum class Schedule { ON_NEW_MEDIA, INTERVAL, DAILY }

val INTERVAL_HOURS = listOf(1, 3, 6, 12, 24)

/** @return the next planned start, or null if new media starts the upload */
fun nextStart(
    schedule: Schedule, intervalHours: Int, dailyMinute: Int, lastStart: ZonedDateTime?, now: ZonedDateTime,
): ZonedDateTime? = when (schedule) {
    Schedule.ON_NEW_MEDIA -> null
    Schedule.INTERVAL -> lastStart?.plusHours(intervalHours.toLong())?.takeIf { it > now } ?: now
    Schedule.DAILY -> {
        val time = LocalTime.of(dailyMinute / 60, dailyMinute % 60)
        val today = now.truncatedTo(ChronoUnit.DAYS).with(time)
        if (today > now) today else now.plusDays(1).truncatedTo(ChronoUnit.DAYS).with(time)
    }
}
