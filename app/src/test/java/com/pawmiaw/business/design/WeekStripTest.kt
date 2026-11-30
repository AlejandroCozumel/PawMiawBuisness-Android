package com.pawmiaw.business

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException
import java.util.Locale

/** Home's week: which days it holds, how it is named and turned, and whose dots it shows. */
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

    // MARK: Turning

    @Test
    fun aWeekTurnsAsFarAsAYearEitherWay() {
        assertEquals("2026-12-07", WeekDays.turn(today, 1, today))
        assertEquals("2026-11-23", WeekDays.turn(today, -1, today))
        for (step in listOf(1, -1)) {
            val last = WeekDays.shift(today, step * 371)
            assertEquals(last, WeekDays.turn(WeekDays.shift(last, -step * 7), step, today))
            assertNull(WeekDays.turn(last, step, today))
        }
    }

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
