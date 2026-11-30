package com.pawmiaw.business.inbox

import com.pawmiaw.business.ProviderRoute
import com.pawmiaw.business.ProviderSection
import org.junit.Assert.assertEquals
import org.junit.Test

/** The web addresses notifications carry, as the page each opens. */
class InboxRoutesTest {
    private fun route(path: String, vararg query: Pair<String, String>) = InboxRoutes.route(path = path, query = mapOf(*query))

    @Test
    fun theRegisterAndTheBillsToChargeOpenAtTheirLocation() {
        assertEquals(ProviderRoute.storeRegister("north"), route("/provider/store", "tab" to "register", "location" to "north"))
        assertEquals(ProviderRoute.storeRegister(null), route("/provider/store", "tab" to "register"))
        assertEquals(ProviderRoute.invoicesToCharge("north"), route("/provider/invoices", "view" to "charging", "location" to "north"))
        // A sale or a bill named in the address comes first.
        assertEquals(ProviderRoute.sale("s1"), route("/provider/store", "sale" to "s1", "tab" to "register"))
        assertEquals(ProviderRoute.invoice("i1"), route("/provider/invoices", "invoice" to "i1", "view" to "charging"))
        assertEquals(ProviderRoute.section(ProviderSection.store), route("/provider/store"))
    }

    @Test
    fun recordsToCompleteAndAccountSecurity() {
        assertEquals(ProviderRoute.recordsToComplete, route("/provider/records", "view" to "to-complete"))
        assertEquals(ProviderRoute.record("r1"), route("/provider/records/r1", "view" to "to-complete"))
        assertEquals(ProviderRoute.section(ProviderSection.accountSecurity), route("/app/account/security"))
    }
}
