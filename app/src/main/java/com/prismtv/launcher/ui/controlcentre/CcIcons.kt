package com.prismtv.launcher.ui.controlcentre

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * The Control Centre's icons from Prism TV for Kodi, so the launcher and the Kodi skin share one set.
 *
 * Each is the skin's own drawing (AppleTV-Claude, tools/gen_textures.py: i_power, i_wifi, i_ethernet,
 * i_speaker, i_bell, i_close, i_play, i_pause, i_prev, i_next, i_music) traced onto a 24-unit vector:
 * the skin draws in fractions of the icon square, so every point here is that fraction × 24, its 7/96
 * stroke is 1.75 units, and lines have round ends and joins as the skin's do. Arcs use the skin's
 * angles (degrees clockwise from 3 o'clock).
 *
 * Sleep Timer and Screensaver stay Material's Timer and Landscape: the skin took those two from the
 * launcher (0.99.20), so they already match. Bluetooth, Picture, Free Up Memory and Accessibility have
 * no Kodi counterpart and keep Material's icons.
 *
 * Everything is drawn in white so [com.prismtv.launcher.ui.components.PIcon]'s tint colours it, as it
 * does the Material icons (focus and the coloured circles behave as before).
 */
object CcIcons {
    private const val U = 24f                 // the viewport: a skin fraction × U
    private const val STROKE = 1.75f          // gen_textures icon(): stroke 7 on a 96 px square
    private val White = SolidColor(Color.White)

    private fun build(name: String, block: Icon.() -> Unit): ImageVector =
        Icon(ImageVector.Builder(name, 24.dp, 24.dp, U, U)).apply(block).b.build()

    private class Icon(val b: ImageVector.Builder) {
        /** A round-ended polyline (the skin's `_line`). Points are fractions of the square. */
        fun line(vararg p: Pair<Float, Float>, width: Float = STROKE, alpha: Float = 1f) {
            b.addPath(
                pathData = PathBuilder().apply {
                    moveTo(p[0].first * U, p[0].second * U)
                    for (i in 1 until p.size) lineTo(p[i].first * U, p[i].second * U)
                }.nodes,
                stroke = White, strokeAlpha = alpha, strokeLineWidth = width,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
            )
        }

        /** PIL's `arc(box, start, end)`, stroked centred with round ends (the skin's `_Centred.arc`). */
        fun arc(x0: Float, y0: Float, x1: Float, y1: Float, start: Float, end: Float, width: Float = STROKE, alpha: Float = 1f) {
            val cx = (x0 + x1) / 2f * U
            val cy = (y0 + y1) / 2f * U
            val rx = (x1 - x0) / 2f * U
            val ry = (y1 - y0) / 2f * U
            fun pt(a: Float): Pair<Float, Float> {
                val t = Math.toRadians(a.toDouble())
                return (cx + rx * cos(t).toFloat()) to (cy + ry * sin(t).toFloat())
            }
            val sweep = end - start
            val (sx, sy) = pt(start)
            val (ex, ey) = pt(end)
            b.addPath(
                pathData = PathBuilder().apply {
                    moveTo(sx, sy)
                    // Clockwise on screen (y down) is SVG's positive sweep.
                    arcTo(rx, ry, 0f, abs(sweep) > 180f, sweep > 0f, ex, ey)
                }.nodes,
                stroke = White, strokeAlpha = alpha, strokeLineWidth = width,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
            )
        }

        /** A filled polygon. */
        fun poly(vararg p: Pair<Float, Float>) {
            b.addPath(
                pathData = PathBuilder().apply {
                    moveTo(p[0].first * U, p[0].second * U)
                    for (i in 1 until p.size) lineTo(p[i].first * U, p[i].second * U)
                    close()
                }.nodes,
                fill = White,
            )
        }

        /** A filled ellipse in a box. */
        fun oval(x0: Float, y0: Float, x1: Float, y1: Float, alpha: Float = 1f) {
            val rx = (x1 - x0) / 2f * U
            val ry = (y1 - y0) / 2f * U
            val cy = (y0 + y1) / 2f * U
            b.addPath(
                pathData = PathBuilder().apply {
                    moveTo(x0 * U, cy)
                    arcTo(rx, ry, 0f, false, true, x1 * U, cy)
                    arcTo(rx, ry, 0f, false, true, x0 * U, cy)
                    close()
                }.nodes,
                fill = White, fillAlpha = alpha,
            )
        }

        /** A filled rounded box. */
        fun roundRect(x0: Float, y0: Float, x1: Float, y1: Float, r: Float) {
            val l = x0 * U; val t = y0 * U; val rr = x1 * U; val bt = y1 * U; val k = r * U
            b.addPath(
                pathData = PathBuilder().apply {
                    moveTo(l + k, t)
                    lineTo(rr - k, t); arcTo(k, k, 0f, false, true, rr, t + k)
                    lineTo(rr, bt - k); arcTo(k, k, 0f, false, true, rr - k, bt)
                    lineTo(l + k, bt); arcTo(k, k, 0f, false, true, l, bt - k)
                    lineTo(l, t + k); arcTo(k, k, 0f, false, true, l + k, t)
                    close()
                }.nodes,
                fill = White,
            )
        }
    }

    /** i_power: an open ring and a bar. */
    val Power: ImageVector by lazy {
        build("cc.power") {
            arc(0.18f, 0.2f, 0.82f, 0.84f, -55f, 235f)
            line(0.5f to 0.12f, 0.5f to 0.48f)
        }
    }

    // i_wifi: a dot and three arcs, in two layers as the skin draws them: the parts the signal lights
    // (blue, or white on the focused blue circle) and the parts it doesn't (always a faint grey,
    // 66808080 in the skin). The dot is always lit while connected.
    private val WifiArcs = floatArrayOf(0.20f, 0.38f, 0.56f)

    private fun wifiLayer(bars: Int, lit: Boolean, slash: Boolean = false): ImageVector = build("cc.wifi.$bars.$lit.$slash") {
        val cx = 0.5f
        val cy = 0.80f
        val d = 0.065f
        if (lit) oval(cx - d, cy - d, cx + d, cy + d)
        WifiArcs.forEachIndexed { i, r ->
            if ((bars >= i + 1) == lit) arc(cx - r, cy - r, cx + r, cy + r, 225f, 315f, width = STROKE * 1.15f)
        }
        // Not connected: the skin has no mark for it; the whole fan with a stroke through it.
        if (slash) line(0.18f to 0.14f, 0.82f to 0.86f)
    }

    private val wifiCache = HashMap<String, ImageVector>()

    /** The parts of the Wi-Fi mark that [bars] (1 to 3) lights: the dot and that many arcs. */
    fun wifiLit(bars: Int): ImageVector = bars.coerceIn(1, 3).let { n -> wifiCache.getOrPut("lit$n") { wifiLayer(n, true) } }

    /** The arcs [bars] leaves unlit (empty at full signal). */
    fun wifiUnlit(bars: Int): ImageVector = bars.coerceIn(1, 3).let { n -> wifiCache.getOrPut("unlit$n") { wifiLayer(n, false) } }

    /** Not connected: the whole fan, struck through, in one ink. */
    val WifiOff: ImageVector by lazy { wifiLayer(3, true, slash = true) }

    /** i_ethernet: tvOS's wired mark, two angle brackets with three points between. */
    val Ethernet: ImageVector by lazy {
        build("cc.ethernet") {
            line(0.30f to 0.30f, 0.10f to 0.50f, 0.30f to 0.70f)
            line(0.70f to 0.30f, 0.90f to 0.50f, 0.70f to 0.70f)
            val r = 0.05f
            for (x in floatArrayOf(0.36f, 0.50f, 0.64f)) oval(x - r, 0.50f - r, x + r, 0.50f + r)
        }
    }

    /** i_speaker: a loudspeaker with two waves (the skin's Audio Output). */
    val Speaker: ImageVector by lazy {
        build("cc.speaker") {
            poly(0.10f to 0.38f, 0.26f to 0.38f, 0.46f to 0.20f, 0.46f to 0.80f, 0.26f to 0.62f, 0.10f to 0.62f)
            arc(0.36f, 0.32f, 0.72f, 0.68f, -50f, 50f)
            arc(0.30f, 0.16f, 0.92f, 0.84f, -50f, 50f)
        }
    }

    /**
     * i_sleep: the crescent moon of Do Not Disturb (the skin fills a circle and cuts a second one out of
     * it: 0.14..0.86, minus 0.36,0.04..0.98,0.66). Traced as the two arcs that meet where they cross.
     */
    val Moon: ImageVector by lazy {
        build("cc.moon") {
            b.addPath(
                pathData = PathBuilder().apply {
                    moveTo(10.487f, 3.493f)
                    // round the big circle's far side (r 0.36), then back inside it along the cut (r 0.31)
                    arcTo(8.64f, 8.64f, 0f, true, false, 20.252f, 14.56f)
                    arcTo(7.44f, 7.44f, 0f, false, true, 10.487f, 3.493f)
                    close()
                }.nodes,
                fill = White,
            )
        }
    }

    /** i_gear: eight teeth round a ring with a hole (the TV's Settings). */
    val Gear: ImageVector by lazy {
        build("cc.gear") {
            for (k in 0 until 8) {
                val a = k * Math.PI / 4
                val c = cos(a).toFloat()
                val s = sin(a).toFloat()
                line((0.5f + c * 0.30f) to (0.5f + s * 0.30f), (0.5f + c * 0.42f) to (0.5f + s * 0.42f), width = STROKE * 1.3f)
            }
            arc(0.21f, 0.21f, 0.79f, 0.79f, 0f, 180f)
            arc(0.21f, 0.21f, 0.79f, 0.79f, 180f, 360f)
            arc(0.39f, 0.39f, 0.61f, 0.61f, 0f, 180f)
            arc(0.39f, 0.39f, 0.61f, 0.61f, 180f, 360f)
        }
    }

    /** i_mute: the loudspeaker, crossed (navigation sounds off). */
    val Mute: ImageVector by lazy {
        build("cc.mute") {
            poly(0.10f to 0.38f, 0.26f to 0.38f, 0.46f to 0.20f, 0.46f to 0.80f, 0.26f to 0.62f, 0.10f to 0.62f)
            line(0.60f to 0.38f, 0.84f to 0.62f)
            line(0.84f to 0.38f, 0.60f to 0.62f)
        }
    }

    /** i_bell: the notifications bell. */
    val Bell: ImageVector by lazy {
        build("cc.bell") {
            arc(0.24f, 0.16f, 0.76f, 0.68f, 180f, 360f)
            line(0.24f to 0.42f, 0.24f to 0.62f, 0.14f to 0.74f, 0.86f to 0.74f, 0.76f to 0.62f, 0.76f to 0.42f)
            line(0.42f to 0.86f, 0.58f to 0.86f)
        }
    }

    /** i_close: the ✕ that clears notifications. */
    val Close: ImageVector by lazy {
        build("cc.close") {
            line(0.26f to 0.26f, 0.74f to 0.74f)
            line(0.74f to 0.26f, 0.26f to 0.74f)
        }
    }

    /** i_play. */
    val Play: ImageVector by lazy { build("cc.play") { poly(0.30f to 0.18f, 0.82f to 0.5f, 0.30f to 0.82f) } }

    /** i_pause. */
    val Pause: ImageVector by lazy {
        build("cc.pause") {
            roundRect(0.26f, 0.2f, 0.42f, 0.8f, 0.04f)
            roundRect(0.58f, 0.2f, 0.74f, 0.8f, 0.04f)
        }
    }

    /** i_prev. */
    val Previous: ImageVector by lazy {
        build("cc.prev") {
            poly(0.84f to 0.24f, 0.52f to 0.5f, 0.84f to 0.76f)
            poly(0.56f to 0.24f, 0.24f to 0.5f, 0.56f to 0.76f)
            roundRect(0.15f, 0.24f, 0.24f, 0.76f, 0.02f)
        }
    }

    /** i_next. */
    val Next: ImageVector by lazy {
        build("cc.next") {
            poly(0.16f to 0.24f, 0.48f to 0.5f, 0.16f to 0.76f)
            poly(0.44f to 0.24f, 0.76f to 0.5f, 0.44f to 0.76f)
            roundRect(0.76f, 0.24f, 0.85f, 0.76f, 0.02f)
        }
    }

    /** i_music: a note (Now Playing without artwork). */
    val Music: ImageVector by lazy {
        build("cc.music") {
            oval(0.16f, 0.60f, 0.44f, 0.86f)
            line(0.40f to 0.72f, 0.40f to 0.18f, 0.78f to 0.12f, 0.78f to 0.30f)
        }
    }
}
