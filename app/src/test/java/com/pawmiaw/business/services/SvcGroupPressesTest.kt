package com.pawmiaw.business.services

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** A group walk run from a phone with no signal: what its cards show, and when it is late. */
class SvcGroupPressesTest {
    private fun pet(id: String, status: String) = SvcSessionPet(appointmentId = id, providerClientPetId = "p$id", providerClientId = "c$id", name = id, status = status, clientName = "Ana")

    private fun walk(vararg pets: SvcSessionPet) = SvcSessionDetail(
        id = "w1", status = "active", serviceLabel = "Walk", startsAt = "2026-12-28T15:00:00Z", endsAt = "2026-12-28T16:00:00Z",
        size = pets.size, pets = pets.toList(),
    )

    private fun press(kind: String, pet: String? = null, state: String = "queued") = SvcOutboxEntry(
        id = "$kind$pet", kind = kind, itemId = SvcGroupWalkRecorder.key("w1"),
        path = if (pet != null) "/provider-appointments/$pet/step" else "/provider-sessions/w1/step",
        body = emptyMap(), pressedAt = "2026-12-28T15:00:00Z", state = state, attempts = 0,
    )

    private fun statuses(session: SvcSessionDetail) = session.pets.map { it.status }

    @Test
    fun unsentPressesMoveThePets() {
        val session = walk(pet("a", "scheduled"), pet("b", "scheduled"))
        assertEquals(listOf("checked_in", "scheduled"), statuses(session.withPresses(listOf(press("group_check_in", "a")))))
        assertEquals(listOf("in_progress", "scheduled"), statuses(session.withPresses(listOf(press("group_check_in", "a"), press("group_start")))))
        assertEquals(
            listOf("completed", "scheduled"),
            statuses(session.withPresses(listOf(press("group_check_in", "a"), press("group_start"), press("group_home", "a")))),
        )
    }

    @Test
    fun nothingShowsFromARefusedPressOn() {
        val session = walk(pet("a", "scheduled"))
        val presses = listOf(press("group_check_in", "a"), press("group_start", state = "failed"), press("group_finish"))
        assertEquals(1, shownPresses(presses).size)
        assertEquals(listOf("checked_in"), statuses(session.withPresses(presses)))
    }

    @Test
    fun aPressWhoseAnswerWasLostIsNotSentTwice() {
        assertTrue(walk(pet("a", "in_progress")).alreadyDone(press("group_check_in", "a")))
        assertFalse(walk(pet("a", "scheduled")).alreadyDone(press("group_check_in", "a")))
        assertTrue(walk(pet("a", "completed")).alreadyDone(press("group_home", "a")))
        assertFalse(walk(pet("a", "checked_in")).alreadyDone(press("group_start")))
    }

    @Test
    fun aWalkNobodyStartedIsLate() {
        val session = walk(pet("a", "scheduled"))
        assertNull(session.lateMinutes(Instant.parse("2026-12-28T15:10:00Z"), after = 10))
        assertEquals(25, session.lateMinutes(Instant.parse("2026-12-28T15:25:00Z"), after = 10))
        // Out already, or a day that went by: not late.
        assertNull(walk(pet("a", "in_progress")).lateMinutes(Instant.parse("2026-12-28T15:25:00Z"), after = 10))
        assertNull(session.lateMinutes(Instant.parse("2026-12-29T15:25:00Z"), after = 10))
    }
}
