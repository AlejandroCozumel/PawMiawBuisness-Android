package com.pawmiaw.business.core

import com.pawmiaw.business.Money
import com.pawmiaw.business.NameText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The web's own cases (pawmiaw-web `src/lib/money-input.test.ts`), so the three clients read the same. */
class MoneyInputTest {
    private val amounts = listOf(
        "1500" to 150_000,
        "1500.5" to 150_050,
        "1500.50" to 150_050,
        "0.5" to 50,
        ".5" to 50,
        "5." to 500,
        "0" to 0,
        "007" to 700,
        "1,500" to 150_000,
        "12,345" to 1_234_500,
        "999,999" to 99_999_900,
        "1,500.00" to 150_000,
        "1,500.5" to 150_050,
        "12,345,678.9" to 1_234_567_890,
        "12,345,678" to 1_234_567_800,
        "1,5" to 150,
        "1,50" to 150,
        "0,5" to 50,
        "1500,5" to 150_050,
        "5," to 500,
        "1.500,00" to 150_000,
        "1.500,5" to 150_050,
        "12.345.678,90" to 1_234_567_890,
        "1.500.000" to 150_000_000,
        "1 500,50" to 150_050,
        "1 500" to 150_000,
        "1\u00a0500.50" to 150_050,
        "12\u202f345\u202f678,9" to 1_234_567_890,
        "1\u2019500.50" to 150_050,
        "\$1,500.00" to 150_000,
        "\$ 4,500 MXN" to 450_000,
        "MX\$1,500" to 150_000,
        "US\$ 12.50" to 1250,
        "MXN 1500" to 150_000,
        "1500 usd" to 150_000,
        "1.500,00 \u20ac" to 150_000,
        "  350  " to 35_000,
    )
    private val refused = listOf(
        "abc",
        "\$",
        ",",
        ".",
        "12abc",
        "abc12",
        "12 xyz",
        "1500 pesos",
        "12 34",
        "1+2",
        "4.5.0",
        "1e3",
        "1,50,0",
        "1,5,0",
        "1,50.00",
        "1.50,00.0",
        "1,500,00",
        "1.500.00",
        "1,500.00,5",
        "1234,567.00",
        "-5",
        "-\$5",
        "\$-5.00",
        "\u22121,500",
        "12.345",
        "1.500",
        "1500.555",
        "0,500",
        "1,5000",
        "1234,567",
        "1,500.123",
        "99999999999999",
        "1,000,000,000,000,000",
    )

    @Test
    fun readsWhatTheWebReads() {
        for ((typed, cents) in amounts) assertEquals(typed, Money.Reading.Amount(cents), Money.read(typed))
    }

    @Test
    fun refusesWhatTheWebRefuses() {
        for (typed in refused) {
            assertEquals(typed, Money.Reading.Unreadable, Money.read(typed))
            assertNull(typed, Money.parse(typed))
            assertEquals(typed, Money.tidy(typed))
        }
        for (typed in listOf("", "   ")) assertEquals(Money.Reading.Empty, Money.read(typed))
    }

    @Test
    fun aThousandsPointIsNeverReadAsDecimals() {
        assertNull(Money.parse("45.000"))
        assertNull(Money.parse("25.000"))
        assertEquals(4_500_000, Money.parse("45,000"))
        assertEquals(4_500_000, Money.parse("45000"))
        assertEquals(450_000_000, Money.parse("4.500.000"))
    }

    @Test
    fun neverMoreThanAnIntHolds() {
        assertEquals(Money.Reading.Amount(Int.MAX_VALUE), Money.read("21,474,836.47"))
        for (typed in listOf("21,474,836.48", "21474836.48", "99,999,999,999.99", "42949672.96")) {
            assertEquals(typed, Money.Reading.Unreadable, Money.read(typed))
        }
    }

    @Test
    fun showsBackWhatItUnderstood() {
        assertEquals("1,500.00", Money.tidy("1,500"))
        assertEquals("1.50", Money.tidy("1,5"))
        assertEquals("350.00", Money.tidy("\$ 350 MXN"))
        for ((typed, cents) in amounts) assertEquals(typed, cents, Money.parse(Money.tidy(typed)))
    }

    @Test
    fun aTitleIsNotPartOfTheInitials() {
        assertEquals("VC", NameText.initials("Dra. Vera Campos"))
        assertEquals("AR", NameText.initials("MVZ Ana Ríos"))
        assertEquals("LE", NameText.firstLetters("Dr. Leo"))
        assertEquals("D", NameText.initials("Dr"))
        assertEquals("PR", NameText.initials("Paula Ruiz"))
        assertEquals("?", NameText.initials(null))
        assertEquals("?", NameText.firstLetters("  "))
    }
}
