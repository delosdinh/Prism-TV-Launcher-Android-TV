package com.prismtv.launcher.home

import kotlin.math.abs

/**
 * Where Control Centre's Home column puts its tiles and cameras (dp, from the column's top-left), and
 * how the arrows move between them. Shared by the drawing (ui/controlcentre/HomeControls.kt) and the
 * remote (LauncherViewModel), so focus always lands on what's drawn.
 *
 * The column sits to the left of Control Centre's own controls, a little wider than them so that
 * names like "Bedside Lamp" fit: tiles two to a row at the height of Control Centre's pills, then the
 * cameras: one large 16:9 picture, or two to a row.
 */
object SmartHomeLayout {
    const val ColumnW = 268f
    /** Between the Home column and Control Centre's own controls. */
    const val Gap = 14f
    const val Top = 44f
    const val TileH = 50f
    const val Gutter = 7f
    const val TileW = (ColumnW - Gutter) / 2f
    const val BigCameraH = 151f
    const val SmallCameraH = 69f

    /** Control Centre focus ids: a tile is [TileFocus] + its index, a camera [CameraFocus] + its index. */
    const val TileFocus = 1000
    const val CameraFocus = 1100
    /** The one wide tile shown when there's nothing else (choose accessories, sign in again…). */
    const val SetupFocus = 1200

    fun isHome(focus: Int) = focus >= TileFocus

    data class Slot(val focus: Int, val x: Float, val y: Float, val w: Float, val h: Float) {
        val cx: Float get() = x + w / 2f
        val cy: Float get() = y + h / 2f
        val index: Int get() = when {
            focus >= SetupFocus -> 0
            focus >= CameraFocus -> focus - CameraFocus
            else -> focus - TileFocus
        }
        val isTile: Boolean get() = focus in TileFocus until CameraFocus
        val isCamera: Boolean get() = focus in CameraFocus until SetupFocus
    }

    fun slots(tiles: Int, cameras: Int, setup: Boolean): List<Slot> {
        if (setup || tiles == 0 && cameras == 0) return listOf(Slot(SetupFocus, 0f, Top, ColumnW, TileH))
        val out = ArrayList<Slot>(tiles + cameras)
        for (i in 0 until tiles) {
            out += Slot(TileFocus + i, (i % 2) * (TileW + Gutter), Top + (i / 2) * (TileH + Gutter), TileW, TileH)
        }
        val rows = (tiles + 1) / 2
        val camTop = if (rows == 0) Top else Top + rows * (TileH + Gutter) + 2f
        if (cameras == 1) {
            out += Slot(CameraFocus, 0f, camTop, ColumnW, BigCameraH)
        } else for (i in 0 until cameras) {
            out += Slot(CameraFocus + i, (i % 2) * (TileW + Gutter), camTop + (i / 2) * (SmallCameraH + Gutter), TileW, SmallCameraH)
        }
        return out
    }

    enum class Dir { Up, Down, Left, Right }

    /** The slot the arrow goes to, or null at the column's edge. */
    fun move(slots: List<Slot>, from: Slot, dir: Dir): Slot? {
        val candidates = slots.filter { s ->
            s !== from && when (dir) {
                Dir.Right -> s.x >= from.x + from.w - 1f
                Dir.Left -> s.x + s.w <= from.x + 1f
                Dir.Down -> s.y >= from.y + from.h - 1f
                Dir.Up -> s.y + s.h <= from.y + 1f
            }
        }
        return candidates.minByOrNull { s ->
            when (dir) {
                // Along the arrow first; across it counts double, so the arrow keeps to its row or column.
                Dir.Left, Dir.Right -> abs(s.cx - from.cx) + 2f * abs(s.cy - from.cy)
                Dir.Up, Dir.Down -> abs(s.cy - from.cy) + 2f * abs(s.cx - from.cx)
            }
        }
    }

    /** Coming in from Control Centre's own controls (Left): the right-hand slot nearest [y]. */
    fun entry(slots: List<Slot>, y: Float): Slot? {
        val right = slots.maxOfOrNull { it.x + it.w } ?: return null
        return slots.filter { it.x + it.w >= right - 1f }.minByOrNull { abs(it.cy - y) }
    }
}
