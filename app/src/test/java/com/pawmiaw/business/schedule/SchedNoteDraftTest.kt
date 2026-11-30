package com.pawmiaw.business.schedule

import com.pawmiaw.business.schedule.SchedNoteDraft.Fit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A visit's note kept on the phone: what comes back, what is never covered, and what is never written. */
class SchedNoteDraftTest {
    private val files = HashMap<String, ByteArray>()
    private val before = SchedNoteDraft.store
    private val one = SchedNoteText(details = "one")
    private val two = SchedNoteText(details = "one two")
    private val blank = SchedNoteText()

    @Before
    fun ownStore() {
        SchedNoteDraft.store = object : SchedNoteDraft.Store {
            override fun read(name: String) = files[name]
            override fun write(name: String, data: ByteArray?) {
                if (data == null) files.remove(name) else files[name] = data
            }
        }
    }

    @After
    fun appStore() {
        SchedNoteDraft.store = before
    }

    @Test
    fun goesOnTheNoteItWasWrittenOver() {
        assertEquals(Fit.saved, SchedNoteDraft().fit("r", 3, one))
        assertEquals(Fit.current, SchedNoteDraft(two).fit(null, 0, blank))
        assertEquals(Fit.current, SchedNoteDraft(two, "r", 2).fit("r", 2, one))
        assertEquals(Fit.saved, SchedNoteDraft(SchedNoteText("one \n"), "r", 2).fit("r", 9, one))
        assertEquals(Fit.current, SchedNoteDraft(two).fit("new", 0, blank))
    }

    @Test
    fun knowsItsOwnSaveWhenOnlyTheAnswerWasLost() {
        assertEquals(Fit.current, SchedNoteDraft(two, "r", 2, sent = one).fit("r", 3, one))
        assertEquals(Fit.current, SchedNoteDraft(two, sent = one).fit("new", 0, one))
        assertEquals(Fit.changed, SchedNoteDraft(two, "r", 2, sent = one).fit("other", 1, one))
    }

    @Test
    fun neverCoversSomeoneElsesWords() {
        assertEquals(Fit.changed, SchedNoteDraft(two).fit("new", 0, one))
        assertEquals(Fit.changed, SchedNoteDraft(two, "r", 2).fit("r", 3, SchedNoteText("theirs")))
        assertEquals(Fit.changed, SchedNoteDraft(two, "r", 2).fit(null, 0, blank))
    }

    @Test
    fun onASignedNoteOnlyItsFindingsOrSummaryAreACorrection() {
        val signed = SchedNoteText("found", "for the family", "staff")
        assertEquals(false, signed.copy(internalNote = "other").corrects(signed))
        assertEquals(false, signed.copy(details = " found \n").corrects(signed))
        assertTrue(signed.copy(details = "found more").corrects(signed))
        assertTrue(signed.copy(summary = "").corrects(signed))
        // Written over it before it was signed: current, so it must wait for its signature, never count as saved.
        val draft = SchedNoteDraft(signed.copy(details = "found more"), "r", 2)
        assertEquals(Fit.current, draft.fit("r", 2, signed))
        assertTrue(draft.text!!.corrects(signed))
    }

    @Test
    fun setsWordsAsideWithoutLosingTheEarlierOnes() {
        val first = SchedNoteDraft(one, "r", 2, sent = one).settingAside(one)
        assertEquals(SchedNoteDraft(null, "r", 2, null, one), first)
        assertEquals(one, first.settingAside(one).aside)
        assertEquals("one\n\none two", first.settingAside(two).aside?.joined)
        assertEquals(one, first.settingAside(blank).aside)
    }

    @Test
    fun isKeptUntilConfirmed() {
        val key = SchedNoteDraft.key("c", "u", "a")
        val draft = SchedNoteDraft(two, "r", 2, sent = one)
        SchedNoteDraft.write(draft, key)
        assertEquals(draft, SchedNoteDraft.read(key))
        SchedNoteDraft.write(draft.copy(text = null, sent = null), key)
        assertNull(SchedNoteDraft.read(key))
        assertTrue(files.isEmpty())
    }

    @Test
    fun signedOutWritesNothing() {
        val key = SchedNoteDraft.key("c", "u", "a")
        assertNull(SchedNoteDraft.key("c", null, "a"))
        assertNull(SchedNoteDraft.key(null, "u", "a"))
        assertEquals(key, SchedNoteDraft.keyOf(writer = "u", signedIn = "u", key = key))
        // Signed out, or someone else is in now: a save still on its way keeps nothing.
        for (signedIn in listOf(null, "someone-else")) {
            SchedNoteDraft.write(SchedNoteDraft(two), SchedNoteDraft.keyOf(writer = "u", signedIn = signedIn, key = key))
        }
        assertNull(SchedNoteDraft.keyOf(writer = null, signedIn = null, key = key))
        assertTrue(files.isEmpty())
    }
}
