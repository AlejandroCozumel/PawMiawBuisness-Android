package com.pawmiaw.business.places

import com.pawmiaw.business.clients.ClientsTyped
import org.junit.Assert.assertEquals
import org.junit.Test

class PlacesDistinctNameTest {
    private fun shown(name: String, vararg names: String) = PlacesLocationRules.distinctName(name, names.toList())

    @Test
    fun showsThePartThatTellsLocationsApart() {
        assertEquals("Centro", shown("Sucursal Centro", "Sucursal Centro", "Sucursal Norte"))
        assertEquals("Centro", shown("Centro", "Centro", "Norte"))
        assertEquals("Sucursal Centro", shown("Sucursal Centro", "Sucursal Centro"))
        // Never an empty name.
        assertEquals("Sucursal", shown("Sucursal", "Sucursal", "Sucursal Norte"))
        assertEquals("Sucursal Norte", shown("Sucursal Norte", "Sucursal", "Sucursal Norte"))
    }

    @Test
    fun whatWasTypedToFindAClientStartsInItsOwnBox() {
        fun boxes(text: String) = ClientsTyped(text).let { listOf(it.firstName, it.lastName, it.email, it.phone) }
        assertEquals(listOf("Marta", "", "", ""), boxes(" Marta "))
        assertEquals(listOf("Marta", "Gómez Ruiz", "", ""), boxes("Marta Gómez Ruiz"))
        assertEquals(listOf("", "", "marta@x.test", ""), boxes("marta@x.test"))
        assertEquals(listOf("", "", "", "+52 55 1234"), boxes("+52 55 1234"))
        assertEquals(listOf("", "", "", ""), boxes(""))
    }
}
