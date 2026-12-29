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
 *  - Frosted: one shade for the dock and every button.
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
        val clear = step == MaterialStyle.ClearFrosted
        return when (look) {
            Look.Light -> Tint(0xE8EAF6, if (clear) 0.62f else 0.82f)
            Look.Balanced -> Tint(0x666D94, if (clear) 0.60f else 0.80f)
            Look.Dark -> Tint(0x30343D, if (clear) 0.62f else 0.80f)
            // Prism TV puts white words on Clear Glass whatever the System Colour. Here Light keeps its dark words, and
            // those need a pale frost to stand on, so Light takes its own frost at Clear Glass's strength.
            Look.Clear -> Tint(if (system == Appearance.Light) 0xE8EAF6 else 0x30343D, if (clear) 0.28f else 0.40f)
        }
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
