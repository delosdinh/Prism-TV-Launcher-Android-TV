package com.prismtv.launcher.ui.theme

import com.prismtv.launcher.data.MaterialStyle

/** A colour (0xRRGGBB) at a strength (0..1). */
data class Tint(val rgb: Int, val alpha: Float)

/**
 * The dock's and the buttons' glass tints for each step of Settings › Appearance › Material Design, the same numbers
 * as Prism TV for Android TV (its core/looks/GlassRecipes.kt) and the Kodi skin, so the three look alike. Change
 * them there too.
 *
 *  - Liquid: each step is halfway between the skin's older, smokier tint and this launcher's own light veil. Thin
 *    Liquid Glass is halfway between Clear Liquid Glass and Liquid Glass.
 *  - Frosted: this launcher's own frost at one strength, the dock's 55 %, on the dock and every button (the user's pick,
 *    1 January 2027; Prism TV and the Kodi skin took it from here). In Light, Clear Frosted Glass is a see-through grey
 *    under white words ([whiteWords]).
 *
 * [Look.Clear] is Material Colour › Clear Glass, whose colours come from System Colour.
 */
object GlassTints {
    enum class Look { Light, Balanced, Dark, Clear }

    /** What the glass is: the dock, or a button or pill. */
    enum class Role { Dock, Control }

    /** The skin's Liquid Glass is this much fuller than its Clear Liquid Glass, and never over [FullMost]. */
    private const val Full = 1.5f
    private const val FullMost = 0.92f

    /** This launcher's veil keeps this much of itself in Clear Liquid Glass, and again in Clear Glass. */
    private const val ClearKeeps = 0.6f

    fun liquid(look: Look, system: Appearance, step: MaterialStyle, role: Role): Tint = when (step) {
        MaterialStyle.ThinLiquid -> mix(
            liquid(look, system, MaterialStyle.ClearLiquid, role),
            liquid(look, system, MaterialStyle.SolidLiquid, role),
        )
        else -> mix(older(look, step, role), veil(look, system, step, role))
    }

    /** The skin's Liquid tint before 27 December 2026. */
    private fun older(look: Look, step: MaterialStyle, role: Role): Tint {
        val base = when (look) {
            Look.Light -> Tint(0xC6C8CE, 104 / 255f)
            Look.Balanced -> Tint(0x2A2B5C, (if (role == Role.Dock) 70 else 76) / 255f)
            Look.Dark -> Tint(0x0C0C0F, 104 / 255f)
            Look.Clear -> Tint(0x0C0C0F, 0f)
        }
        return if (step == MaterialStyle.ClearLiquid) base else base.copy(alpha = minOf(FullMost, base.alpha * Full))
    }

    /** This launcher's own Liquid tint before 29 December 2026. */
    private fun veil(look: Look, system: Appearance, step: MaterialStyle, role: Role): Tint {
        val dock = role == Role.Dock
        val base = when (paletteOf(look, system)) {
            Appearance.Light -> Tint(0xF4F6FF, if (dock) 0.16f else 0.30f)
            Appearance.Balanced -> Tint(0x8F8FB5, if (dock) 0.22f else 0.40f)
            Appearance.Dark -> Tint(0x30343D, if (dock) 0.20f else 0.42f)
        }
        val keep = (if (step == MaterialStyle.ClearLiquid) ClearKeeps else 1f) * (if (look == Look.Clear) ClearKeeps else 1f)
        return base.copy(alpha = base.alpha * keep)
    }

    fun frosted(look: Look, system: Appearance, step: MaterialStyle): Tint {
        if (whiteWords(look, step)) return LightClearGrey
        val rgb = when (paletteOf(look, system)) {
            Appearance.Light -> 0xE4E7EF
            Appearance.Balanced -> 0x777BA5
            Appearance.Dark -> 0x30343D
        }
        val keep = (if (step == MaterialStyle.ClearFrosted) 0.7f else 1f) * (if (look == Look.Clear) 0.72f else 1f)
        return Tint(rgb, Frost * keep)
    }

    private const val Frost = 0.55f
    private val LightClearGrey = Tint(0x8E8E96, 0.40f)

    /** Light's Clear Frosted Glass: the one Light glass with white words on the dock's and buttons' tint. */
    fun whiteWords(look: Look, step: MaterialStyle): Boolean = look == Look.Light && step == MaterialStyle.ClearFrosted

    /**
     * How much black goes under [LightClearGrey] so that white words read over a bright picture: none, 30 %, then a
     * quarter more, as in Prism TV. [luma] is the picture's mean (0..1, as HeroArt.luma).
     */
    fun brightDim(luma: Float): Float = when {
        luma > 0.60f -> 1f - 0.70f * 0.75f
        luma > 0.45f -> 0.30f
        else -> 0f
    }

    /** [tint] with a black layer of [black] under it, as one tint. */
    fun over(black: Float, tint: Tint): Tint {
        val alpha = 1f - (1f - black) * (1f - tint.alpha)
        if (alpha <= 0f) return tint
        fun channel(shift: Int) = Math.round((tint.rgb shr shift and 0xFF) * tint.alpha / alpha).coerceIn(0, 255) shl shift
        return Tint(channel(16) or channel(8) or channel(0), alpha)
    }

    private fun paletteOf(look: Look, system: Appearance): Appearance = when (look) {
        Look.Light -> Appearance.Light
        Look.Balanced -> Appearance.Balanced
        Look.Dark -> Appearance.Dark
        Look.Clear -> system
    }

    /** Halfway from [a] to [b] as the eye sees it: the strengths averaged, the colours weighted by how much each covers. */
    fun mix(a: Tint, b: Tint): Tint {
        val alpha = (a.alpha + b.alpha) / 2f
        if (alpha <= 0f) return Tint(a.rgb, 0f)
        val wa = a.alpha / 2f / alpha
        val wb = b.alpha / 2f / alpha
        fun channel(shift: Int) = Math.round((a.rgb shr shift and 0xFF) * wa + (b.rgb shr shift and 0xFF) * wb).coerceIn(0, 255) shl shift
        return Tint(channel(16) or channel(8) or channel(0), Math.round(alpha * 10000f) / 10000f)
    }
}
