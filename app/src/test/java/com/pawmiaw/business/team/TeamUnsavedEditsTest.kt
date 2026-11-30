package com.pawmiaw.business.team

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What "Leave without saving?" names: every open page with changes, oldest first. */
class TeamUnsavedEditsTest {
    private val hours = TeamUnsavedChange("Hours.", "clock-3")
    private val profile = TeamUnsavedChange("Profile.", "triangle-alert")

    @Test
    fun namesEveryPageAndWearsTheNewestIcon() {
        val edits = TeamUnsavedEdits()
        val first = Any()
        val second = Any()
        assertNull(edits.pending)
        edits.report(first, hours)
        edits.report(second, profile)
        assertEquals(TeamUnsavedChange("Hours. Profile.", "triangle-alert"), edits.pending)
        // A change of words keeps its place.
        edits.report(first, hours.copy(message = "Rules."))
        assertEquals("Rules. Profile.", edits.pending?.message)
        edits.report(second, null)
        assertEquals("clock-3", edits.pending?.icon)
        edits.report(first, null)
        assertNull(edits.pending)
    }

    @Test
    fun anotherSectionForgetsThemAll() {
        val edits = TeamUnsavedEdits()
        edits.report(Any(), hours)
        edits.clear()
        assertNull(edits.pending)
    }
}
