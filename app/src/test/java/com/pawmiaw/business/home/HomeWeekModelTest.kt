package com.pawmiaw.business.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Home's week: put away until it is asked for, and on the chosen day each time it opens. */
class HomeWeekModelTest {
    private val today = "2026-11-30"

    @Test
    fun itStartsClosed() {
        val week = HomeWeekModel()
        assertFalse(week.open)
        week.toggle()
        assertTrue(week.open)
        week.toggle()
        assertFalse(week.open)
    }

    @Test
    fun openedAgainItIsTheChosenDaysWeek() {
        val week = HomeWeekModel()
        week.toggle()
        week.shownWeek.turn("2026-12-21", day = "2026-12-08", today = today)
        assertEquals("2026-12-21", week.shownWeek.start("2026-12-08", today))
        // Closing leaves it as it is while it goes.
        week.toggle()
        assertEquals("2026-12-21", week.shownWeek.start("2026-12-08", today))
        week.toggle()
        assertEquals("2026-12-07", week.shownWeek.start("2026-12-08", today))
    }
}
