package com.pawmiaw.business.onboarding

import com.pawmiaw.business.OnboardCountryDefaults
import com.pawmiaw.business.OnboardSetupModel
import org.junit.Assert.assertEquals
import org.junit.Test

/** The cash alert setup starts with: 500, or the currency's own when 500 is next to nothing in it. */
class SetupCashAlertTest {
    private val countries = listOf("MXN" to 5_000, "USD" to 500, "COP" to 2_000_000)
        .map { (currency, amount) -> OnboardCountryDefaults.Entry(currency = currency, cashDifferenceAlertAmount = amount) }

    private fun alert(currency: String) = OnboardSetupModel.alertDefault(currency, countries)

    @Test
    fun isNeverUnder500NorMissing() {
        assertEquals(2_000_000, alert("COP"))
        assertEquals(50_000, alert("MXN"))
        assertEquals(50_000, alert("USD"))
        assertEquals(50_000, alert("BRL"))
        // The countries couldn't be read, or an older server has no amounts.
        assertEquals(50_000, OnboardSetupModel.alertDefault("COP", emptyList()))
        assertEquals(50_000, OnboardSetupModel.alertDefault("COP", listOf(OnboardCountryDefaults.Entry(currency = "COP"))))
    }
}
