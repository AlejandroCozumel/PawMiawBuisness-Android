package com.pawmiaw.business.design

import com.pawmiaw.business.PhotoSet
import com.pawmiaw.business.PhotoSetItem
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** Saving a room's photos: new ones up, the ones taken out removed, in the form's order. */
class PhotoSetTest {
    private val calls = mutableListOf<String>()

    private fun save(before: List<String>, items: List<PhotoSetItem>): List<String> = runBlocking {
        var server = before
        PhotoSet.save(
            before, items,
            add = { files ->
                server = server + files.map { "new-${it.data[0]}" }
                check(server.size <= PhotoSet.MAX)
                calls += "add ${files.size}"
                server
            },
            order = { urls -> server = urls; calls += "order"; server },
        )
        server
    }

    private fun old(url: String) = PhotoSetItem(url)
    private fun new(mark: Int) = PhotoSetItem(byteArrayOf(mark.toByte()))

    @Test fun nothingChangedSendsNothing() {
        assertEquals(listOf("a", "b"), save(listOf("a", "b"), listOf(old("a"), old("b"))))
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun newOnesGoUpBeforeAnyIsRemoved() {
        assertEquals(listOf("new-1", "b", "new-2"), save(listOf("a", "b"), listOf(new(1), old("b"), new(2))))
        assertEquals(listOf("add 2", "order"), calls)
    }

    @Test fun aFullRoomMakesPlaceFirst() {
        val before = listOf("a", "b", "c", "d", "e", "f")
        assertEquals(listOf("b", "c", "d", "e", "f", "new-1"), save(before, before.drop(1).map(::old) + new(1)))
        assertEquals(listOf("order", "add 1"), calls)
    }

    @Test fun anOlderServerSendsOnlyTheFirst() {
        assertEquals(listOf("a"), PhotoSet.of(null, "a"))
        assertEquals(emptyList<String>(), PhotoSet.of(null, null))
        assertEquals(listOf("a", "b"), PhotoSet.of(listOf("a", "b"), "a"))
    }
}
