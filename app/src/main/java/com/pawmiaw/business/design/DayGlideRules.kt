package com.pawmiaw.business

//
//  What moving between days does, with no screen in it (tests: DayGlideRulesTest). DayGlide.kt
//  draws it; the pages read their days with `LatestAnswer`.
//

/** How a day leaves and how the next one comes in. Days are their keys ("2026-11-30"). */
object DayGlideRules {
    /** The day on screen while the next one is read, and the next one as it starts to come in: nothing is ever blank. */
    const val FADED = 0.4f
    /** How far (dp) the day on screen leans the way it will leave. */
    const val LEAN = 12f
    /** How long it takes to fade. A day that needs no reading waits this long too, or it would cut in. */
    const val LEAVING_MILLIS = 160
    /** How far (dp) the new one comes from. */
    const val SIDE = 44f
    const val ENTERING_MILLIS = 400

    /** Where the layer is: its opacity and its shift (dp). */
    data class Place(val alpha: Float, val shift: Float)

    val still = Place(1f, 0f)

    /** Where `to` comes from: 1 the right (a later day), -1 the left, 0 nowhere (the first day, or none, isn't a move). */
    fun side(from: String, to: String): Int = when {
        from.isEmpty() || to.isEmpty() || from == to -> 0
        to > from -> 1
        else -> -1
    }

    /** The day asked for isn't the one on screen. With none on screen there is nothing to fade. */
    fun waits(shown: String, asked: String): Boolean = side(shown, asked) != 0

    /** Where a new day is on its first frame: as faded as the other was left, at its side. In place when nothing may move. */
    fun start(side: Int, moves: Boolean): Place = if (side == 0 || !moves) still else Place(FADED, side * SIDE)

    /** Where the day on screen goes: faded and leaning away from the one being read, else in its place. */
    fun target(shown: String, asked: String, moves: Boolean): Place = when (val side = side(shown, asked)) {
        0 -> still
        else -> Place(FADED, if (moves) -side * LEAN else 0f)
    }

    /** How long a day that needs no reading waits for the one on screen to fade. */
    fun leaving(moves: Boolean): Long = if (moves) LEAVING_MILLIS.toLong() else 0
}

/** The days drawn, one after another: which side each comes in from. */
class DayGlideSteps {
    private var last = ""

    fun arrive(day: String): Int = DayGlideRules.side(last, day).also { last = day }
}

/**
 * Which answer a page takes when several readings are under way. `Key` is all a reading
 * depends on (its day, person, place). One is taken only while its key is still the one asked
 * for and nothing newer has answered. Not "only the last one started": when that one is
 * cancelled, the page would never hear back. Used on the main thread only.
 */
class LatestAnswer<Key> {
    class Reading<Key>(val key: Key, val order: Int)

    private var started = 0
    private var answered = 0

    fun start(key: Key): Reading<Key> = Reading(key, ++started)

    /** Whether it may still change the page. What fails asks only this: an answer may still come. */
    fun stands(reading: Reading<Key>, asked: Key): Boolean = reading.key == asked && reading.order >= answered

    /** The same, as its answer is put on screen: from then on nothing older changes the page. */
    fun takes(reading: Reading<Key>, asked: Key): Boolean {
        if (!stands(reading, asked)) return false
        answered = reading.order
        return true
    }
}
