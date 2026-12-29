package com.pawmiaw.business

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** The server's offer (PlanOffer.kt) and the plans one step up (PlanCatalog.kt). */
class PlanOfferTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun readsTheServersAnswer() {
        val offer = json.decodeFromString<PlanOffer>(
            """{"trial":{"days":7,"eligible":true},"free":{"available":false},"card":"storage",
            "storage":{"usedBytes":859832320,"limitBytes":1073741824,"nearlyFull":true,"photoBytes":1,"documentBytes":2},
            "payments":{"web":false,"appStore":{"publicKey":"appl_x"},"playStore":{"publicKey":"goog_x"}},
            "plans":[{"plan":"pro","cycle":"annual","appleProductId":"pawmiaw_business_business_annual",
            "googleProductId":"pawmiaw_business_business","googleBasePlanId":"annual","listPriceInCents":99000}]}""",
        )
        assertEquals(7, offer.freeDays?.days)
        assertEquals("goog_x", offer.payments.playStore?.publicKey)
        assertEquals("pawmiaw_business_business:annual", offer.product("pro", PlanCycle.annual)?.playId)
        assertNull(offer.product("pro", PlanCycle.monthly))
    }

    @Test
    fun noFreeDaysAndNoStore() {
        val offer = json.decodeFromString<PlanOffer>("""{"trial":{"days":7,"eligible":false},"card":null,"storage":null,"payments":{"web":false,"appStore":null,"playStore":null},"plans":[]}""")
        assertNull(offer.freeDays)
        assertNull(offer.payments.playStore)
        assertNotNull(offer.free)
    }

    @Test
    fun theNextPlansUp() {
        assertEquals(listOf("basic", "pro", "clinic"), PlanCatalog.bigger("free").map { it.plan })
        // Starter has one location too: it is no answer to "another location".
        assertEquals(listOf("pro", "clinic"), PlanCatalog.bigger("free", locations = true).map { it.plan })
        assertEquals(listOf("clinic"), PlanCatalog.bigger("pro").map { it.plan })
        assertEquals(emptyList<String>(), PlanCatalog.bigger("clinic").map { it.plan })
        // Business with four locations already has Clinic's room.
        assertEquals(emptyList<String>(), PlanCatalog.bigger("pro", locations = true, over = 4).map { it.plan })
    }

    @Test
    fun clinicIsMonthlyHere() {
        val clinic = PlanCatalog.entry("clinic")!!
        assertEquals(199, clinic.price(clinic.sold(PlanCycle.annual)))
        assertEquals(PlanCycle.annual, PlanCatalog.entry("pro")!!.sold(PlanCycle.annual))
    }
}
