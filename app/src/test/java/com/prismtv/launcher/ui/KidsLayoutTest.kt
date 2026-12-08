package com.prismtv.launcher.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KidsLayoutTest {
    @Test
    fun tilesAreBiggerThanTheHomeScreens() {
        assertTrue(KidsLayout.TileW > HomeLayout.iconW(5) * 1.5f)
        // Focused tiles grow into the gap, not over their neighbours.
        assertTrue(KidsLayout.TileW * (KidsLayout.FocusScale - 1f) < KidsLayout.Gap)
        val right = KidsLayout.tileRect(KidsLayout.Cols - 1, 0f)
        assertEquals(HomeLayout.ScreenW - KidsLayout.Left, right.right, 0.01f)
    }

    @Test
    fun twoRowsFitWithoutScrolling() {
        assertEquals(0f, KidsLayout.scroll(0), 0f)
        assertEquals(0f, KidsLayout.scroll(1), 0f)
        val s = KidsLayout.scroll(2)
        assertTrue(s > 0f)
        // The focused row is on screen once scrolled.
        val r = KidsLayout.tileRect(2 * KidsLayout.Cols, s)
        assertTrue(r.top >= 0f && r.bottom + KidsLayout.LabelH <= HomeLayout.ScreenH)
    }

    @Test
    fun arrowsStayInsideTheGrid() {
        // Seven tiles: rows of 3, 3 and 1.
        assertEquals(0, KidsLayout.move(0, 7, -1, 0))
        assertEquals(1, KidsLayout.move(0, 7, 1, 0))
        assertEquals(2, KidsLayout.move(2, 7, 1, 0))
        assertEquals(0, KidsLayout.move(0, 7, 0, -1))
        assertEquals(3, KidsLayout.move(0, 7, 0, 1))
        // Down into the short last row lands on its tile.
        assertEquals(6, KidsLayout.move(5, 7, 0, 1))
        assertEquals(6, KidsLayout.move(6, 7, 0, 1))
        assertEquals(6, KidsLayout.move(6, 7, 1, 0))
        assertEquals(3, KidsLayout.move(6, 7, 0, -1))
        assertEquals(0, KidsLayout.move(0, 0, 1, 0))
    }
}
