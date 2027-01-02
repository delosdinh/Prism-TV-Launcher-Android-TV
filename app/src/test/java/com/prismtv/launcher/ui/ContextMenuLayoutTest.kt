package com.prismtv.launcher.ui

import androidx.compose.ui.geometry.Rect
import com.prismtv.launcher.ui.ContextMenuLayout.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextMenuLayoutTest {
    private fun dock(c: Int) = HomeLayout.tileRect(5, c, HomeLayout.TrayTopHero, HomeLayout.RowGapHero)
    private fun grid(i: Int) = HomeLayout.tileRect(5, i, HomeLayout.TrayTopGrid, HomeLayout.RowGapGrid)

    @Test
    fun anAppsSixRowsAreTheSizeOfPrismTvsMenu() {
        // Prism TV's MenuPlace.height(6): 6 x 31 + 2 x 6.
        assertEquals(198f, ContextMenuLayout.height(6, title = false), 0f)
    }

    @Test
    fun aboveADockTileAndBelowAGridOne() {
        val dock = ContextMenuLayout.place(dock(2), 6, title = false)
        assertEquals(Side.Above, dock.side)
        assertEquals(HomeLayout.ScreenW / 2f, dock.left + ContextMenuLayout.W / 2f, 0.01f)
        assertEquals(Side.Below, ContextMenuLayout.place(grid(6), 6, title = false).side)
    }

    @Test
    fun besideATileWithNoRoomAboveOrBelow() {
        val tall = { left: Float -> Rect(left, 200f, left + 150f, 340f) }
        assertEquals(Side.Right, ContextMenuLayout.place(tall(100f), 9, title = false).side)
        assertEquals(Side.Left, ContextMenuLayout.place(tall(700f), 9, title = false).side)
    }

    @Test
    fun aLongFolderListStaysOnScreenAndScrolls() {
        for (rows in 1..40) for (i in 0 until 15) {
            val p = ContextMenuLayout.place(grid(i), rows, title = true)
            assertTrue("$rows rows at tile $i", p.top >= 0f && p.left >= 0f)
            assertTrue("$rows rows at tile $i", p.top + ContextMenuLayout.height(rows, title = true) <= HomeLayout.ScreenH)
            assertTrue("$rows rows at tile $i", p.left + ContextMenuLayout.W <= HomeLayout.ScreenW)
        }
        assertEquals(0, ContextMenuLayout.firstVisible(8, 20))
        assertEquals(1, ContextMenuLayout.firstVisible(9, 20))
        assertEquals(11, ContextMenuLayout.firstVisible(19, 20))
        assertEquals(0, ContextMenuLayout.firstVisible(3, 4))
    }
}
