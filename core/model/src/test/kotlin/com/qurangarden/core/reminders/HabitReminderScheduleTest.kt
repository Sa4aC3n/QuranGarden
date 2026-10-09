package com.qurangarden.core.reminders

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class HabitReminderScheduleTest {
    private val utc = ZoneId.of("UTC")
    private val time = LocalTime.of(9, 0)

    @Test fun blankClockRemovesThePreferenceWithoutEnablingAnyReminder() {
        assertNull(HabitReminderSchedule.parseOptionalClock("  "))
    }

    @Test fun validClockSupportsLocalArabicDigits() {
        assertEquals(LocalTime.of(9, 30), HabitReminderSchedule.parseOptionalClock("٠٩:٣٠"))
        assertEquals(LocalTime.of(23, 59), HabitReminderSchedule.parseOptionalClock("23:59"))
    }

    @Test fun invalidClockInputsCannotReachTheSchedulingBoundary() {
        listOf("9:30", "24:00", "12:60", "12:30:00", "noon", "1:2", "1230").forEach { value ->
            try {
                HabitReminderSchedule.parseOptionalClock(value)
                fail("Invalid clock accepted: $value")
            } catch (_: IllegalArgumentException) {
                // Numeric shape/range must be valid before storing a habit clock.
            } catch (_: java.time.DateTimeException) {
                // LocalTime also rejects out-of-range clock values.
            }
        }
    }

    @Test fun upcomingTimeUsesToday() {
        val occurrence = HabitReminderSchedule.next(time, Instant.parse("2026-10-09T08:00:00Z"), utc)
        assertEquals(LocalDate.parse("2026-10-09"), occurrence.localDate)
        assertEquals(Instant.parse("2026-10-09T09:00:00Z"), occurrence.scheduledAt)
    }

    @Test fun passedTimeDoesNotFireImmediately() {
        val occurrence = HabitReminderSchedule.next(time, Instant.parse("2026-10-09T09:00:00Z"), utc)
        assertEquals(Instant.parse("2026-10-10T09:00:00Z"), occurrence.scheduledAt)
    }

    @Test fun alreadyNotifiedLocalDayCannotBeRescheduled() {
        val occurrence = HabitReminderSchedule.next(time, Instant.parse("2026-10-09T08:00:00Z"), utc,
            LocalDate.parse("2026-10-09"))
        assertEquals(LocalDate.parse("2026-10-10"), occurrence.localDate)
    }

    @Test fun backwardDateChangeDoesNotRepeatPreviouslyNotifiedDays() {
        val occurrence = HabitReminderSchedule.next(time, Instant.parse("2026-10-08T08:00:00Z"), utc,
            LocalDate.parse("2026-10-09"))
        assertEquals(LocalDate.parse("2026-10-10"), occurrence.localDate)
    }

    @Test fun zoneUsesLocalWallTimeRatherThanUtcHour() {
        val occurrence = HabitReminderSchedule.next(time, Instant.parse("2026-10-09T02:00:00Z"),
            ZoneId.of("Asia/Kolkata"))
        assertEquals(Instant.parse("2026-10-09T03:30:00Z"), occurrence.scheduledAt)
    }

    @Test fun springGapMovesForwardWithoutLosingTheDay() {
        val occurrence = HabitReminderSchedule.next(LocalTime.of(2, 30),
            Instant.parse("2026-03-29T00:00:00Z"), ZoneId.of("Europe/Berlin"))
        assertEquals(LocalDate.parse("2026-03-29"), occurrence.localDate)
        assertEquals(Instant.parse("2026-03-29T01:30:00Z"), occurrence.scheduledAt)
    }

    @Test fun autumnOverlapUsesFirstOccurrenceOnly() {
        val zone = ZoneId.of("Europe/Berlin")
        val first = HabitReminderSchedule.next(LocalTime.of(2, 30),
            Instant.parse("2026-10-25T00:00:00Z"), zone)
        assertEquals(Instant.parse("2026-10-25T00:30:00Z"), first.scheduledAt)
        val afterFirst = HabitReminderSchedule.next(LocalTime.of(2, 30),
            Instant.parse("2026-10-25T00:31:00Z"), zone)
        assertEquals(LocalDate.parse("2026-10-26"), afterFirst.localDate)
    }

    @Test fun nextDayRemainsAtWallTimeAcrossOffsetChange() {
        val occurrence = HabitReminderSchedule.next(time, Instant.parse("2026-03-28T09:00:00Z"),
            ZoneId.of("Europe/Berlin"))
        assertEquals(Instant.parse("2026-03-29T07:00:00Z"), occurrence.scheduledAt)
    }

    @Test fun onTimeNotificationIsEligible() {
        val occurrence = occurrence()
        assertTrue(HabitReminderSchedule.shouldNotify(occurrence, occurrence.scheduledAt, utc, null))
    }

    @Test fun thirtyMinutesLateIsStillAnApproximateReminder() {
        val occurrence = occurrence()
        assertTrue(HabitReminderSchedule.shouldNotify(occurrence, occurrence.scheduledAt.plusSeconds(1800), utc, null))
    }

    @Test fun delayedWorkerSkipsRatherThanInterruptingLater() {
        val occurrence = occurrence()
        assertFalse(HabitReminderSchedule.shouldNotify(occurrence, occurrence.scheduledAt.plusSeconds(1801), utc, null))
    }

    @Test fun earlyWorkerCannotNotify() {
        val occurrence = occurrence()
        assertFalse(HabitReminderSchedule.shouldNotify(occurrence, occurrence.scheduledAt.minusSeconds(1), utc, null))
    }

    @Test fun changedTimezoneInvalidatesOldSchedule() {
        val occurrence = occurrence()
        assertFalse(HabitReminderSchedule.shouldNotify(occurrence, occurrence.scheduledAt,
            ZoneId.of("Europe/London"), null))
    }

    @Test fun duplicateDeliveryIsSuppressed() {
        val occurrence = occurrence()
        assertFalse(HabitReminderSchedule.shouldNotify(occurrence, occurrence.scheduledAt, utc,
            occurrence.localDate))
    }

    @Test fun midnightDelayCannotNotifyOnAnotherLocalDay() {
        val occurrence = HabitReminderOccurrence(LocalDate.parse("2026-10-09"),
            Instant.parse("2026-10-09T23:59:00Z"), "UTC")
        assertFalse(HabitReminderSchedule.shouldNotify(occurrence,
            Instant.parse("2026-10-10T00:01:00Z"), utc, null))
    }

    @Test(expected = IllegalArgumentException::class)
    fun secondPrecisionIsRejected() {
        HabitReminderSchedule.next(LocalTime.of(9, 0, 1), Instant.parse("2026-10-09T08:00:00Z"), utc)
    }

    private fun occurrence() = HabitReminderOccurrence(LocalDate.parse("2026-10-09"),
        Instant.parse("2026-10-09T09:00:00Z"), "UTC")
}
