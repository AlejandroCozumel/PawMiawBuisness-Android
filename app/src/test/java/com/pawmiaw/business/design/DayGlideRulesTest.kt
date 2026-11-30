package com.pawmiaw.business

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** How days move, and which answer a page takes. */
class DayGlideRulesTest {
    private val nov29 = "2026-11-29"
    private val nov30 = "2026-11-30"
    private val dec1 = "2026-12-01"

    // MARK: The move

    @Test
    fun aLaterDayComesFromTheRightAndAnEarlierOneFromTheLeft() {
        assertEquals(1, DayGlideRules.side(nov30, dec1))
        assertEquals(-1, DayGlideRules.side(nov30, nov29))
        assertEquals(1, DayGlideRules.side("2026-12-31", "2027-01-01"))
        assertEquals(0, DayGlideRules.side(nov30, nov30))
    }

    @Test
    fun theDayOnScreenLeansAwayFromTheOneComing() {
        assertEquals(DayGlideRules.Place(0.4f, -12f), DayGlideRules.target(shown = nov30, asked = dec1, moves = true))
        assertEquals(DayGlideRules.Place(0.4f, 12f), DayGlideRules.target(shown = nov30, asked = nov29, moves = true))
        assertEquals(DayGlideRules.still, DayGlideRules.target(shown = nov30, asked = nov30, moves = true))
    }

    @Test
    fun theFirstDayIsNotAMove() {
        assertEquals(0, DayGlideSteps().arrive(nov30))
        // Nothing on screen yet, or an error in its place: nothing fades and nothing is blocked.
        val steps = DayGlideSteps()
        assertEquals(0, steps.arrive(""))
        assertEquals(0, steps.arrive(nov30))
        assertEquals(0, steps.arrive(""))
        assertEquals(0, steps.arrive(dec1))
        assertFalse(DayGlideRules.waits(shown = "", asked = nov30))
        assertFalse(DayGlideRules.waits(shown = nov30, asked = ""))
        assertEquals(DayGlideRules.still, DayGlideRules.start(side = 0, moves = true))
        assertEquals(DayGlideRules.still, DayGlideRules.target(shown = "", asked = nov30, moves = true))
    }

    @Test
    fun eachDayComesFromTheOneBeforeItHoweverFastTheyCome() {
        val steps = DayGlideSteps()
        assertEquals(listOf(0, 1, -1, -1, 1), listOf(nov30, dec1, nov30, nov29, dec1).map { steps.arrive(it) })
    }

    @Test
    fun askingAgainForTheDayOnScreenStopsTheWait() {
        assertTrue(DayGlideRules.waits(shown = nov30, asked = dec1))
        assertTrue(DayGlideRules.waits(shown = nov30, asked = nov29))
        assertFalse(DayGlideRules.waits(shown = nov30, asked = nov30))
    }

    @Test
    fun aNewDayStartsAsFadedAsTheOtherWasLeftAndEndsInPlace() {
        for ((side, from, to) in listOf(Triple(1, nov30, dec1), Triple(-1, dec1, nov30))) {
            val left = DayGlideRules.target(shown = from, asked = to, moves = true)
            val start = DayGlideRules.start(side, moves = true)
            // Never blank, never a jump in how faded it is, and all the way at its side.
            assertEquals(left.alpha, start.alpha, 0f)
            assertEquals(0.4f, start.alpha, 0f)
            assertEquals(side * 44f, start.shift, 0f)
            assertEquals(DayGlideRules.Place(1f, 0f), DayGlideRules.target(shown = to, asked = to, moves = true))
        }
    }

    @Test
    fun withAnimationsOffNothingMovesAndNothingWaits() {
        assertEquals(DayGlideRules.still, DayGlideRules.start(side = 1, moves = false))
        assertEquals(DayGlideRules.Place(0.4f, 0f), DayGlideRules.target(shown = nov30, asked = dec1, moves = false))
        assertEquals(0L, DayGlideRules.leaving(moves = false))
        assertEquals(160L, DayGlideRules.leaving(moves = true))
    }

    // MARK: Which answer

    private data class Key(val day: String, val person: String? = null, val place: String = "centro")

    /** A page as they all are: the day chosen, the one on screen, and what happens as answers come. */
    private class Page(first: Key, private val goesBack: Boolean) {
        val answers = LatestAnswer<Key>()
        var asked = first
        var shown: Key? = first
        var data: String? = "first"
        var failed = false

        fun start() = answers.start(asked)

        fun answer(reading: LatestAnswer.Reading<Key>, value: String) {
            if (!answers.takes(reading, asked)) return
            shown = reading.key
            data = value
            failed = false
        }

        fun fail(reading: LatestAnswer.Reading<Key>) {
            if (!answers.stands(reading, asked)) return
            if (goesBack) {
                asked = shown ?: return
            } else {
                if (shown != reading.key) data = null
                shown = reading.key
                failed = true
            }
        }

        val waits get() = DayGlideRules.waits(shown?.day ?: "", asked.day)
    }

    @Test
    fun aLateAnswerForAnotherDayPersonOrPlaceIsDropped() {
        val now = Key(dec1, person = "ana", place = "centro")
        for (before in listOf(now.copy(day = nov30), now.copy(person = null), now.copy(place = "norte"))) {
            val page = Page(before, goesBack = false)
            val late = page.start()
            page.asked = now
            val right = page.start()
            // Before its own answer, and after.
            page.answer(late, "late")
            assertEquals("first", page.data)
            page.answer(right, "right")
            page.answer(late, "late")
            page.fail(late)
            assertEquals("right", page.data)
            assertEquals(now, page.shown)
            assertFalse(page.failed)
        }
    }

    @Test
    fun anAnswerIsDroppedAsSoonAsAnotherDayIsChosen() {
        // Chosen, and its own reading not even started.
        val page = Page(Key(nov30), goesBack = false)
        val reading = page.start()
        page.asked = Key(dec1)
        page.answer(reading, "november")
        assertEquals("first", page.data)
        assertTrue(page.waits)
    }

    @Test
    fun anOlderAnswerForTheSameDayNeverReplacesANewerOne() {
        val page = Page(Key(nov30), goesBack = false)
        val older = page.start()
        val newer = page.start()
        page.answer(newer, "newer")
        page.answer(older, "older")
        assertEquals("newer", page.data)
    }

    @Test
    fun aNewerReadingThatNeverAnswersDoesNotLeaveThePageWaiting() {
        val page = Page(Key(nov30), goesBack = false)
        page.asked = Key(dec1)
        val first = page.start()
        page.start() // A pull to refresh, cancelled.
        page.answer(first, "december")
        assertEquals("december", page.data)
        assertFalse(page.waits)
    }

    @Test
    fun thereAndBackEndsOnTheDayOnScreen() {
        val page = Page(Key(nov30), goesBack = true)
        page.asked = Key(dec1)
        val there = page.start()
        page.asked = Key(nov30)
        val back = page.start()
        assertFalse(page.waits)
        page.answer(there, "december")
        page.answer(back, "november")
        assertEquals("november", page.data)
        assertFalse(page.waits)
    }

    @Test
    fun aFailureEndsTheWaitEitherWay() {
        // Home, the Agenda, Finance: the error is the day chosen's, with none of the last one's data.
        val stays = Page(Key(nov30), goesBack = false)
        stays.asked = Key(dec1)
        stays.fail(stays.start())
        assertEquals(Key(dec1), stays.shown)
        assertEquals(null, stays.data)
        assertTrue(stays.failed)
        assertFalse(stays.waits)
        // Tried again.
        stays.answer(stays.start(), "december")
        assertEquals("december", stays.data)
        assertFalse(stays.failed)

        // The hotel and home visits: back to the day on screen, with its data.
        val back = Page(Key(nov30), goesBack = true)
        back.asked = Key(dec1)
        back.fail(back.start())
        assertEquals(Key(nov30), back.asked)
        assertEquals("first", back.data)
        assertFalse(back.waits)
    }

    @Test
    fun anOlderAnswerStillCountsWhenANewerReadingFailed() {
        val page = Page(Key(nov30), goesBack = false)
        page.asked = Key(dec1)
        val first = page.start()
        val second = page.start()
        page.fail(second)
        assertTrue(page.failed)
        page.answer(first, "december")
        assertEquals("december", page.data)
        assertFalse(page.failed)
    }

    @Test
    fun aLateFailureForAnotherDayChangesNothing() {
        val page = Page(Key(nov30), goesBack = true)
        page.asked = Key(dec1)
        val late = page.start()
        page.asked = Key("2026-12-02")
        page.fail(late)
        assertEquals(Key("2026-12-02"), page.asked)
        assertEquals("first", page.data)
    }
}
