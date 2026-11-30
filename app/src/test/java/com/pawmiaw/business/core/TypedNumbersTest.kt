package com.pawmiaw.business.core

import com.pawmiaw.business.Money
import com.pawmiaw.business.PetWeight
import com.pawmiaw.business.Workspace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Weights and amounts typed by a person: read exactly, or refused (never wrapped, never a crash). */
class TypedNumbersTest {
    @Test
    fun weightsAreReadWithACommaOrAPoint() {
        assertEquals(12_500, PetWeight.grams("12.5"))
        assertEquals(12_500, PetWeight.grams(" 12,5 "))
        assertEquals(4_536, PetWeight.grams("10", unitInGrams = 453.59237))
        assertEquals(200_000, PetWeight.grams("200", maximumGrams = 200_000))
    }

    @Test
    fun whatIsNotAWeightIsRefused() {
        for (text in listOf("", "abc", "NaN", "Infinity", "12f", "0", "-3", "0.0001", "1e400", "9999999999")) {
            assertNull(text, PetWeight.grams(text))
        }
        assertNull(PetWeight.grams("200.01", maximumGrams = 200_000))
    }

    @Test
    fun amountsTooLargeForCentsAreRefused() {
        assertEquals(150_000, Money.parse("$1,500"))
        assertEquals(12_350, Money.parse("123,50"))
        assertEquals(Int.MAX_VALUE, Money.parse("21474836.47"))
        assertNull(Money.parse("21474836.48"))
        assertNull(Money.parse("1e999999999"))
    }

    @Test
    fun aBusinessStartsWithItsCountrysCurrency() {
        assertEquals("MXN", Workspace.startingCurrency(null))
        assertEquals("COP", Workspace.startingCurrency("co"))
        assertEquals("CAD", Workspace.startingCurrency("CA"))
        assertEquals("USD", Workspace.startingCurrency("BR"))
    }
}
