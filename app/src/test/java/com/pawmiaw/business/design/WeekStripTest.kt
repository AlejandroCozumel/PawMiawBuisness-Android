package com.pawmiaw.business

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.Locale

/** The week: which days it holds and which can be chosen, how it is named and turned, and whose dots it shows. */
class WeekStripTest {
    private val today = "2026-11-30"
    private val spanish = Locale("es", "MX")

    // MARK: The weeks

    @Test
    fun weeksCountFromTodayBothWays() {
        for (ahead in 0..6) assertEquals(today, WeekDays.start(WeekDays.shift(today, ahead), today))
        for (ahead in 7..13) assertEquals("2026-12-07", WeekDays.start(WeekDays.shift(today, ahead), today))
        for (before in 1..7) assertEquals("2026-11-23", WeekDays.start(WeekDays.shift(today, -before), today))
        assertEquals("2026-11-16", WeekDays.start("2026-11-22", today))
    }

    @Test
    fun whereNoDayAheadOpensTheyEndToday() {
        for (before in 0..6) assertEquals("2026-11-24", WeekDays.start(WeekDays.shift(today, -before), today, endsToday = true))
        for (before in 7..13) assertEquals("2026-11-17", WeekDays.start(WeekDays.shift(today, -before), today, endsToday = true))
        assertEquals("2026-12-01", WeekDays.start("2026-12-01", today, endsToday = true))
        assertEquals("soon", WeekDays.start("soon", today, endsToday = true))
        // Over the year, and the next day.
        assertEquals("2026-12-27", WeekDays.start("2026-12-31", "2027-01-02", endsToday = true))
        assertEquals("2026-11-25", WeekDays.start(today, "2026-12-01", endsToday = true))
    }

    @Test
    fun pastMidnightTheyCountFromTheNewDay() {
        assertEquals("2026-12-01", WeekDays.start("2026-12-01", "2026-12-01"))
        assertEquals("2026-11-24", WeekDays.start(today, "2026-12-01"))
    }

    @Test
    fun aWeekGoesOverTheYearAndTheLeapDay() {
        assertEquals("2027-01-03", WeekDays.shift("2026-12-28", 6))
        assertEquals("2026-12-28", WeekDays.start("2027-01-03", "2026-12-28"))
        assertEquals("2026-12-25", WeekDays.start("2026-12-31", "2027-01-01"))
        assertEquals("2028-02-29", WeekDays.shift("2028-02-28", 1))
        assertEquals("2028-03-01", WeekDays.shift("2028-02-28", 2))
        assertEquals("2027-03-01", WeekDays.shift("2027-02-28", 1))
        assertEquals("2028-02-25", WeekDays.start("2028-03-02", "2028-02-25"))
        assertEquals("2028-03-03", WeekDays.start("2028-03-03", "2028-02-25"))
    }

    @Test
    fun theMonthIsNamedWithBothWhenAWeekHasTwoAndItsYearWhenItIsAnother() {
        assertEquals("Noviembre", WeekDays.months("2026-11-23", today, spanish))
        assertEquals("Nov – Dic", WeekDays.months(today, today, spanish))
        assertEquals("November", WeekDays.months("2026-11-23", today, Locale.US))
        assertEquals("Dic – Ene 2027", WeekDays.months("2026-12-28", today, spanish))
        assertEquals("Enero 2027", WeekDays.months("2027-01-04", today, spanish))
        assertEquals("Diciembre 2025", WeekDays.months("2025-12-15", today, spanish))
        // This year's first days, in a week that began in the last one.
        assertEquals("Dic – Ene 2026", WeekDays.months("2025-12-29", today, spanish))
    }

    @Test
    fun theWeekdayIsShortWithNoDot() {
        assertEquals("Lun", WeekDays.weekday(today, spanish))
        assertEquals("Mié", WeekDays.weekday("2026-12-02", spanish))
        assertEquals("Mon", WeekDays.weekday(today, Locale.US))
    }

    @Test
    fun whatIsNotADayStaysAsItIs() {
        assertEquals("", WeekDays.shift("", 7))
        assertEquals("soon", WeekDays.start("soon", today))
    }

    // MARK: The days that can be chosen

    @Test
    fun aPageThatSaysNothingGoesTenYearsEachWay() {
        val limits = WeekDays.limits(null, null, today)
        assertEquals(WeekDays.shift(today, -3650), limits.start)
        assertEquals(WeekDays.shift(today, 3650), limits.endInclusive)
        // With one of them, the other keeps its ten years.
        assertEquals(today..WeekDays.shift(today, 3650), WeekDays.limits(today, null, today))
        assertEquals(WeekDays.shift(today, -3650)..today, WeekDays.limits(null, today, today))
        // Never backwards: the calendar would have no day at all.
        assertEquals("2026-12-05".."2026-12-05", WeekDays.limits("2026-12-05", today, today))
    }

    @Test
    fun theFirstAndLastDayCanBeChosenAndTheOnesBesideThemCannot() {
        val limits = WeekDays.limits(WeekDays.shift(today, -7), WeekDays.shift(today, 30), today)
        assertTrue("2026-11-23" in limits)
        assertFalse("2026-11-22" in limits)
        assertTrue("2026-12-30" in limits)
        assertFalse("2026-12-31" in limits)
    }

    // MARK: Turning

    @Test
    fun theArrowsStopWhereNoDayOfTheNextWeekCanBeChosen() {
        // Domicilio: a week back, and 30 days ahead (the last week holds only three of them).
        val visits = WeekDays.limits(WeekDays.shift(today, -7), WeekDays.shift(today, 30), today)
        assertTrue(WeekDays.canTurn(today, -1, visits))
        assertFalse(WeekDays.canTurn("2026-11-23", -1, visits))
        assertTrue(WeekDays.canTurn("2026-12-21", 1, visits))
        assertFalse(WeekDays.canTurn("2026-12-28", 1, visits))
        // Online booking: never before today.
        val ahead = WeekDays.limits(today, null, today)
        assertFalse(WeekDays.canTurn(today, -1, ahead))
        assertTrue(WeekDays.canTurn(today, 1, ahead))
    }

    @Test
    fun theFrontDesksSevenDaysAreOneWeekThatDoesNotTurn() {
        val start = WeekDays.start(today, today, endsToday = true)
        val desk = WeekDays.limits(WeekDays.shift(today, -6), today, today)
        for (day in 0..6) assertTrue(WeekDays.shift(start, day) in desk)
        assertFalse(WeekDays.canTurn(start, -1, desk))
        assertFalse(WeekDays.canTurn(start, 1, desk))
        // Business finances go back, and never ahead.
        val finances = WeekDays.limits(null, today, today)
        assertTrue(WeekDays.canTurn(start, -1, finances))
        assertFalse(WeekDays.canTurn(start, 1, finances))
    }

    @Test
    fun homesWeekHoldsAYearAndADayEachWay() {
        val limits = WeekDays.limits(WeekDays.shift(today, -366), WeekDays.shift(today, 366), today)
        for (step in listOf(1, -1)) {
            var week = today
            while (WeekDays.canTurn(week, step, limits)) week = WeekDays.shift(week, step * 7)
            assertTrue(WeekDays.shift(today, step * 366) in week..WeekDays.shift(week, 6))
        }
    }

    @Test
    fun theDayTurnsWithItsWeekAsFarAsItCanGo() {
        val limits = WeekDays.limits("2026-11-27", "2026-12-08", today)
        assertEquals("2026-12-07", WeekDays.turnDay(today, 1, limits))
        assertEquals("2026-12-08", WeekDays.turnDay("2026-12-04", 1, limits))
        assertEquals("2026-11-27", WeekDays.turnDay("2026-12-01", -1, limits))
        // Where the arrow can go, the day lands in the week it goes to.
        for (offset in -3..8) for (weeks in listOf(1, -1)) {
            val day = WeekDays.shift(today, offset)
            val start = WeekDays.start(day, today)
            if (WeekDays.canTurn(start, weeks, limits)) {
                assertEquals(WeekDays.shift(start, weeks * 7), WeekDays.start(WeekDays.turnDay(day, weeks, limits), today))
            }
        }
    }

    @Test
    fun todayIsOfferedFromAnotherDayOrAnotherWeek() {
        fun away(start: String, day: String, whole: Boolean = false, endsToday: Boolean = false) =
            WeekDays.isAway(start, day, today, endsToday = endsToday, wholeWeek = whole)
        assertFalse(away(today, today))
        assertTrue(away(today, "2026-12-02"))
        assertTrue(away("2026-12-07", today))
        // Where the whole week is chosen, only from another one.
        assertFalse(away(today, "2026-12-02", whole = true))
        assertTrue(away("2026-12-07", "2026-12-09", whole = true))
        assertFalse(away("2026-11-24", today, endsToday = true))
        assertTrue(away("2026-11-17", today, endsToday = true))
    }

    // MARK: The week on show

    @Test
    fun itIsTheChosenDaysWeekUntilItIsTurned() {
        val shown = ShownWeek()
        assertEquals(today, shown.start("2026-12-02", today))
        assertEquals("2026-11-24", shown.start(today, today, endsToday = true))
        shown.turn("2026-12-14", day = today, today = today)
        assertEquals("2026-12-14", shown.start(today, today))
        shown.reset()
        assertEquals(today, shown.start(today, today))
    }

    @Test
    fun anotherDayOrPastMidnightBringsItsOwnWeekBack() {
        val shown = ShownWeek()
        shown.turn("2026-12-14", day = today, today = today)
        assertEquals("2026-12-07", shown.start("2026-12-08", today))
        assertEquals("2026-11-24", shown.start(today, "2026-12-01"))
        // Still the same day: turned as it was.
        shown.follow(today, today)
        assertEquals("2026-12-14", shown.start(today, today))
        // Chosen again after another one, it doesn't go back to where it had been turned.
        shown.follow("2026-12-08", today)
        assertEquals(today, shown.start(today, today))
    }

    @Test
    fun whereTheArrowsMoveTheDayItIsAlwaysTheChosenDaysWeek() {
        // Turned in the Agenda's day view, then the week view: the card shows the grid's week.
        val shown = ShownWeek()
        shown.turn("2026-12-14", day = today, today = today)
        assertEquals("2026-12-14", shown.start(today, today))
        assertEquals(today, shown.start(today, today, turnsDay = true))
    }

    // MARK: Swipes

    @Test
    fun onlyAClearSwipeSidewaysTurnsIt() {
        assertEquals(1, WeekDays.swiped(dx = -60f, dy = 10f))
        assertEquals(-1, WeekDays.swiped(dx = 60f, dy = -39f))
        assertEquals(0, WeekDays.swiped(dx = 50f, dy = 0f))
        assertEquals(0, WeekDays.swiped(dx = 60f, dy = 40f))
        assertEquals(0, WeekDays.swiped(dx = 10f, dy = -200f))
    }

    // MARK: The dots

    /** The server, which answers when told to. */
    private class Server {
        class Call(val query: Map<String, String?>, val answer: CompletableDeferred<List<DayMark>> = CompletableDeferred())

        val calls = mutableListOf<Call>()
        val marks = DayMarks { query -> Call(query).also { calls += it }.answer.await() }
    }

    private fun onServer(test: suspend Server.(load: (String, String?, String?) -> Job) -> Unit) = runBlocking {
        val server = Server()
        server.test { start, clinic, location -> launch(start = CoroutineStart.UNDISPATCHED) { server.marks.load(start, clinic, location) } }
    }

    @Test
    fun aWeekIsReadWithTheOnesBesideIt() = onServer { load ->
        val reading = load(today, "vet", "centro")
        assertEquals(mapOf("from" to "2026-11-23", "days" to "21", "locationId" to "centro"), calls.single().query)
        calls[0].answer.complete(listOf(DayMark(today, 2, 1), DayMark("2026-12-07", 0, null)))
        reading.join()
        assertEquals(DayMark(today, 2, 1), marks.of(today))
        assertEquals(DayMark("2026-12-07", 0, null), marks.of("2026-12-07"))
        assertNull(marks.of("2026-12-08"))
    }

    @Test
    fun aPageWithNoDotsAsksForNothing() = runBlocking {
        val server = Server()
        server.marks.load(today, "vet", "centro", emptySet())
        server.marks.load("2026-12-07", "vet", "centro", emptySet())
        assertTrue(server.calls.isEmpty())
        val reading = launch(start = CoroutineStart.UNDISPATCHED) { server.marks.load(today, "vet", "centro", setOf(WeekDots.stays)) }
        assertEquals(1, server.calls.size)
        server.calls[0].answer.complete(emptyList())
        reading.join()
    }

    @Test
    fun onlyThePagesOwnCountsAreShownOrRead() {
        val mark = DayMark(today, visits = 2, stays = 1)
        assertEquals(mark, mark.only(WeekDots.all))
        assertEquals(DayMark(today, visits = 2), mark.only(setOf(WeekDots.visits)))
        assertEquals(DayMark(today, stays = 1), mark.only(setOf(WeekDots.stays)))
        assertEquals(DayMark(today), mark.only(emptySet()))
    }

    @Test
    fun anotherPlacesDotsAreClearedAtOnceAndItsLateAnswerIsDropped() {
        for ((clinic, location) in listOf("vet" to "norte", "vet" to null, "other" to "centro")) onServer { load ->
            val first = load(today, "vet", "centro")
            calls[0].answer.complete(listOf(DayMark(today, 2)))
            first.join()
            val late = load(today, "vet", "centro")
            val right = load(today, clinic, location)
            assertNull(marks.of(today))
            calls[1].answer.complete(listOf(DayMark(today, 9)))
            late.join()
            assertNull(marks.of(today))
            calls[2].answer.complete(listOf(DayMark(today, 4)))
            right.join()
            assertEquals(4, marks.of(today)?.visits)
        }
    }

    @Test
    fun goingBackToAPlaceNeverTakesAnAnswerFromBefore() = onServer { load ->
        val before = load(today, "vet", "centro")
        val between = load(today, "vet", "norte")
        val now = load(today, "vet", "centro")
        calls[2].answer.complete(listOf(DayMark(today, 3)))
        now.join()
        calls[0].answer.complete(listOf(DayMark(today, 1)))
        calls[1].answer.complete(listOf(DayMark(today, 2)))
        before.join()
        between.join()
        assertEquals(3, marks.of(today)?.visits)
    }

    @Test
    fun theWeeksAlreadySeenStayAndALateOneIsDropped() = onServer { load ->
        val first = load(today, "vet", null)
        calls[0].answer.complete(listOf(DayMark(today, 1)))
        first.join()
        val late = load("2026-12-07", "vet", null)
        val next = load("2026-12-14", "vet", null)
        calls[2].answer.complete(listOf(DayMark("2026-12-14", 5)))
        next.join()
        calls[1].answer.complete(listOf(DayMark("2026-12-14", 8)))
        late.join()
        assertEquals(1, marks.of(today)?.visits)
        assertEquals(5, marks.of("2026-12-14")?.visits)
    }

    @Test
    fun withoutAnAnswerThereAreNoDotsAndTheNextReadingStillCounts() = onServer { load ->
        val failed = load(today, "vet", null)
        calls[0].answer.completeExceptionally(IOException("404"))
        failed.join()
        assertNull(marks.of(today))
        val again = load(today, "vet", null)
        calls[1].answer.complete(listOf(DayMark(today, 1)))
        again.join()
        assertEquals(1, marks.of(today)?.visits)
    }
}
