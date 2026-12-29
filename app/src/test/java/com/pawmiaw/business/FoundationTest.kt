package com.pawmiaw.business

import org.junit.Assert.*
import org.junit.Test

class FoundationTest {
    @Test fun balancesRowsWithinAvailableColumns() {
        assertEquals(3, filledGridColumns(6, 5))
        assertEquals(4, filledGridColumns(7, 5))
        assertEquals(2, filledGridColumns(2, 8))
        assertEquals(1, filledGridColumns(6, 1))
    }

    @Test fun pausedWorkspaceKeepsViewsAndBlocksWrites() {
        assertTrue(Permission.recordsView.isReadOnly)
        assertTrue(Permission.notificationsClientMessages.isReadOnly)
        assertFalse(Permission.recordsApprove.isReadOnly)
        assertFalse(Permission.salesSell.isReadOnly)
    }

    @Test fun currencySymbolsFollowTheInvoice() {
        assertEquals("€", Money.symbol("eur"))
        assertEquals("S/", Money.symbol("PEN"))
        assertEquals("₡", Money.symbol("CRC"))
        assertEquals("Q", Money.symbol("GTQ"))
        assertEquals("$", Money.symbol("USD"))
    }
}
