package com.qurangarden.core.reminders

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** A clock preference is never notification consent. Consent belongs to the current device. */
data class HabitReminderOccurrence(
    val localDate: LocalDate,
    val scheduledAt: Instant,
    val zoneId: String,
)

/** Daily wall-clock scheduling, including DST. No exact alarms or elapsed 24-hour drift. */
object HabitReminderSchedule {
    val MAXIMUM_LATENESS: Duration = Duration.ofMinutes(30)

    /** Empty removes the clock preference. Arabic/other decimal digits retain the same clock value. */
    fun parseOptionalClock(text: String): LocalTime? {
        val normalized = text.trim().map { character ->
            val digit = Character.digit(character, 10)
            if (digit in 0..9) ('0'.code + digit).toChar() else character
        }.joinToString("")
        if (normalized.isEmpty()) return null
        require(Regex("[0-9]{2}:[0-9]{2}").matches(normalized)) { "Use HH:mm for an optional clock time." }
        return LocalTime.of(normalized.substring(0, 2).toInt(), normalized.substring(3, 5).toInt())
    }

    fun next(
        clockTime: LocalTime,
        now: Instant,
        zone: ZoneId,
        lastNotifiedDate: LocalDate? = null,
    ): HabitReminderOccurrence {
        require(clockTime.second == 0 && clockTime.nano == 0) { "Reminder times use minute precision." }
        var date = now.atZone(zone).toLocalDate()
        if (lastNotifiedDate != null && !date.isAfter(lastNotifiedDate)) date = lastNotifiedDate.plusDays(1)
        var candidate = date.atTime(clockTime).atZone(zone).toInstant()
        while (!candidate.isAfter(now)) {
            date = date.plusDays(1)
            candidate = date.atTime(clockTime).atZone(zone).toInstant()
        }
        // java.time moves a nonexistent spring time forward and selects the first fall overlap.
        return HabitReminderOccurrence(candidate.atZone(zone).toLocalDate(), candidate, zone.id)
    }

    /** A late queued worker must not turn a missed reminder into a later interruption. */
    fun shouldNotify(
        occurrence: HabitReminderOccurrence,
        now: Instant,
        currentZone: ZoneId,
        lastNotifiedDate: LocalDate?,
    ): Boolean = occurrence.zoneId == currentZone.id &&
        now.atZone(currentZone).toLocalDate() == occurrence.localDate &&
        (lastNotifiedDate == null || occurrence.localDate.isAfter(lastNotifiedDate)) &&
        !now.isBefore(occurrence.scheduledAt) &&
        !now.isAfter(occurrence.scheduledAt.plus(MAXIMUM_LATENESS))
}
