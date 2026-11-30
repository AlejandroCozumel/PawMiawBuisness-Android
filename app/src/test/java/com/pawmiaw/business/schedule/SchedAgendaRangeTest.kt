package com.pawmiaw.business.schedule

import com.pawmiaw.business.WeekDays
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Agenda's days: the grid shows exactly the week card's, and which taps open one. */
class SchedAgendaRangeTest {
    private val today = "2026-11-30"

    private fun week(first: String) = (0..6).map { WeekDays.shift(first, it) }

    @Test
    fun theDayViewIsThatDay() {
        assertEquals(listOf("2026-12-03"), SchedAgendaRange.days("day", "2026-12-03", today))
    }

    @Test
    fun theWeekViewIsTheWeekCardsSevenDays() {
        for (offset in -15..15) {
            val day = WeekDays.shift(today, offset)
            val days = SchedAgendaRange.days("week", day, today)
            assertEquals(week(WeekDays.start(day, today)), days)
            assertTrue(day in days)
        }
        assertEquals(week(today), SchedAgendaRange.days("week", "2026-12-03", today))
        assertEquals(week("2026-11-23"), SchedAgendaRange.days("week", "2026-11-29", today))
    }

    @Test
    fun onlyADayOfTheWeekOnScreenOpensInTheDayView() {
        val shown = SchedAgendaRange.days("week", "2026-12-03", today)
        for (day in shown) assertTrue(SchedAgendaRange.opensDay("week", day, shown))
        assertFalse(SchedAgendaRange.opensDay("week", "2026-11-29", shown))
        assertFalse(SchedAgendaRange.opensDay("week", "2026-12-07", shown))
        assertFalse(SchedAgendaRange.opensDay("day", "2026-12-03", listOf("2026-12-03")))
    }

    @Test
    fun theArrowsMoveToAnotherWeekAndOpenNoDay() {
        val limits = WeekDays.limits(null, null, today)
        for (offset in 0..6) for (weeks in listOf(1, -1)) {
            val day = WeekDays.shift(today, offset)
            val next = WeekDays.turnDay(day, weeks, limits)
            assertFalse(SchedAgendaRange.opensDay("week", next, SchedAgendaRange.days("week", day, today)))
            assertEquals(week(WeekDays.shift(today, weeks * 7)), SchedAgendaRange.days("week", next, today))
        }
    }

    @Test
    fun pastMidnightAWeekLeftOnTodayStaysOnTodays() {
        val now = "2026-12-01"
        assertEquals(now, SchedAgendaRange.asked("week", today, today, now))
        assertEquals(week(now), SchedAgendaRange.days("week", SchedAgendaRange.asked("week", today, today, now), now))
        // Another day asked, or the day view, stays where it was.
        assertEquals("2026-12-03", SchedAgendaRange.asked("week", "2026-12-03", today, now))
        assertEquals(today, SchedAgendaRange.asked("day", today, today, now))
    }
}
