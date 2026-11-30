package com.pawmiaw.business.services

import com.pawmiaw.business.API
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Domicilio's copy of today, for when there is no signal: never another place's. */
class SvcCachedDayTest {
    private val day = API.json.decodeFromString(SvcHomeVisitsDay.serializer(), """{"date":"2026-11-30","isToday":true,"items":[]}""")

    private fun kept(place: String?): SvcCachedDay {
        val text = API.json.encodeToString(SvcCachedDay.serializer(), SvcCachedDay(savedAt = "2026-11-30T10:00:00Z", day = day, place = place))
        return API.json.decodeFromString(SvcCachedDay.serializer(), text)
    }

    @Test
    fun itIsShownOnlyAtItsPlace() {
        assertTrue(kept("centro").isOf("centro"))
        assertFalse(kept("centro").isOf("norte"))
        assertFalse(kept("centro").isOf(null))
        assertTrue(kept("").isOf(null))
        assertFalse(kept("").isOf("norte"))
    }

    @Test
    fun aCopyKeptBeforeItSaidItsPlaceStillWorks() {
        assertTrue(kept(null).isOf("centro"))
        assertTrue(kept(null).isOf(null))
    }
}
