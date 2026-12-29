package com.pawmiaw.business.schedule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A client who doesn't come loses the deposit; nobody else does. */
class SchedLostDepositTest {
    private val paid = SchedCancelPreview(keptDeposit = SchedCancelPreview.Fee(amount = 15_000, currency = "MXN"))

    @Test
    fun aNoShowLosesIt() {
        assertEquals(15_000, SchedVisitCancel.lostDeposit("no_show", onlyThisPet = false, preview = paid)?.amount)
    }

    @Test
    fun aCancellationKeepsIt() {
        assertNull(SchedVisitCancel.lostDeposit("cancel", onlyThisPet = false, preview = paid))
    }

    @Test
    fun onePetOfSeveralLosesNothingYet() {
        assertNull(SchedVisitCancel.lostDeposit("no_show", onlyThisPet = true, preview = paid))
    }

    @Test
    fun withNoDepositThereIsNothingToLose() {
        assertNull(SchedVisitCancel.lostDeposit("no_show", onlyThisPet = false, preview = null))
        assertNull(SchedVisitCancel.lostDeposit("no_show", onlyThisPet = false, preview = SchedCancelPreview()))
        assertNull(SchedVisitCancel.lostDeposit("no_show", onlyThisPet = false, preview = SchedCancelPreview(keptDeposit = SchedCancelPreview.Fee(amount = 0))))
    }

    @Test
    fun theFeeIsAskedOnlyWhenThereIsOne() {
        assertNull(paid.missedFee)
        assertEquals(20_000, SchedCancelPreview(noShowFee = SchedCancelPreview.Fee(amount = 20_000)).missedFee?.amount)
    }
}
