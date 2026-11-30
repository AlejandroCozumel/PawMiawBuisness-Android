package com.pawmiaw.business

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The tablet's sidebar: the choice this device keeps, its shortcut and what its icons say. */
class SidebarRailTest {
    @Test
    fun theChoiceStartsAsKeptAndEveryChangeIsKept() {
        for (stored in listOf(false, true)) {
            val kept = mutableListOf<Boolean>()
            val choice = SidebarChoice(stored) { kept += it }
            assertEquals(stored, choice.collapsed)
            assertTrue(kept.isEmpty())
            choice.toggle()
            assertEquals(!stored, choice.collapsed)
            choice.toggle()
            assertEquals(stored, choice.collapsed)
            assertEquals(listOf(!stored, stored), kept)
            // Opened again.
            assertEquals(stored, SidebarChoice(kept.last()) {}.collapsed)
        }
    }

    @Test
    fun onlyCtrlBAloneIsItsShortcut() {
        fun shortcut(key: Int = KeyEvent.KEYCODE_B, ctrl: Boolean = true, shift: Boolean = false, alt: Boolean = false, meta: Boolean = false) =
            SidebarRules.isShortcut(key, ctrl, shift, alt, meta)
        assertTrue(shortcut())
        // Typing: a b, a capital one, and AltGr (Ctrl + Alt).
        assertFalse(shortcut(ctrl = false))
        assertFalse(shortcut(ctrl = false, shift = true))
        assertFalse(shortcut(alt = true))
        assertFalse(shortcut(shift = true))
        assertFalse(shortcut(meta = true))
        for (key in listOf(KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_C, KeyEvent.KEYCODE_V, KeyEvent.KEYCODE_X, KeyEvent.KEYCODE_Z)) {
            assertFalse(shortcut(key = key))
        }
    }

    @Test
    fun anIconSaysItsNameAndItsNumber() {
        assertEquals("Agenda", SidebarRules.spoken("Agenda", 0))
        assertEquals("Agenda, 3", SidebarRules.spoken("Agenda", 3))
        assertEquals("Agenda, 99", SidebarRules.spoken("Agenda", 99))
        assertEquals("Agenda, 99+", SidebarRules.spoken("Agenda", 100))
    }
}
