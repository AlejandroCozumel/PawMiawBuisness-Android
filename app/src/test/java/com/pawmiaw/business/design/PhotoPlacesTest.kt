package com.pawmiaw.business.design

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntOffset
import com.pawmiaw.business.PhotoCrop
import com.pawmiaw.business.PhotoGrid
import com.pawmiaw.business.moved
import org.junit.Assert.assertEquals
import org.junit.Test

/** Where photos go in a form's squares, and what is kept of one that is placed. */
class PhotoPlacesTest {
    @Test fun `three across a phone and more where there is room`() {
        assertEquals(3, PhotoGrid(320, 12, 116).columns)
        assertEquals(4, PhotoGrid(560, 12, 116).columns)
        // The squares fill the whole width.
        val grid = PhotoGrid(324, 12, 116)
        assertEquals(100, grid.side)
        assertEquals(IntOffset(224, 112), grid.origin(5))
        assertEquals(212, grid.height(4))
        assertEquals(0, grid.height(0))
    }

    @Test fun `a finger over a square is that place and never past the last photo`() {
        val grid = PhotoGrid(324, 12, 116)
        assertEquals(0, grid.place(Offset(50f, 50f), 5))
        assertEquals(4, grid.place(Offset(160f, 160f), 5))
        assertEquals(4, grid.place(Offset(300f, 900f), 5))
        assertEquals(0, grid.place(Offset(-40f, -40f), 5))
    }

    @Test fun `a photo takes the place of the one it is dropped on`() {
        val photos = listOf("a", "b", "c", "d")
        assertEquals(listOf("b", "c", "a", "d"), photos.moved("a", "c"))
        assertEquals(listOf("d", "a", "b", "c"), photos.moved("d", "a"))
        assertEquals(photos, photos.moved("a", "a"))
        assertEquals(photos, photos.moved("x", "a"))
    }

    @Test fun `the middle square of a wide photo, and all of a logo with white around it`() {
        val face = PhotoCrop.centred(400, 200)
        assertEquals(0.25f, face.left, 0.001f)
        assertEquals(0.75f, face.right, 0.001f)
        assertEquals(1f, face.height, 0.001f)
        val logo = PhotoCrop.whole(400, 200)
        assertEquals(0f, logo.left, 0.001f)
        assertEquals(-0.5f, logo.top, 0.001f)
        assertEquals(1.5f, logo.bottom, 0.001f)
    }

    @Test fun `a photo always covers its frame, and a smaller one stays in the middle`() {
        assertEquals(10f, PhotoCrop.held(60f, 300f, 10f, 100f), 0.001f)
        assertEquals(-190f, PhotoCrop.held(-500f, 300f, 10f, 100f), 0.001f)
        assertEquals(35f, PhotoCrop.held(0f, 50f, 10f, 100f), 0.001f)
    }
}
