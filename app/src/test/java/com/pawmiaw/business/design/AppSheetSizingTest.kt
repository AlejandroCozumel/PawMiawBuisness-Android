package com.pawmiaw.business

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppSheetSizingTest {
    @Test
    fun unfoldedWindowCapsFormsAndConfirmationsSeparately() {
        assertEquals(640.dp, AppSheetSizing.cardWidth(930.dp, 702.dp, small = false))
        assertEquals(480.dp, AppSheetSizing.cardWidth(930.dp, 702.dp, small = true))
    }

    @Test
    fun narrowestTabletKeepsBothSideMargins() {
        assertEquals(488.dp, AppSheetSizing.cardWidth(600.dp, 960.dp, small = false))
        assertEquals(480.dp, AppSheetSizing.cardWidth(600.dp, 960.dp, small = true))
    }

    @Test
    fun phoneAndShortWindowsUseBottomSheets() {
        assertNull(AppSheetSizing.cardWidth(390.dp, 880.dp, small = true))
        assertNull(AppSheetSizing.cardWidth(880.dp, 390.dp, small = false))
        assertNull(AppSheetSizing.cardWidth(599.dp, 800.dp, small = false))
    }
}
