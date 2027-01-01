package com.prismtv.launcher.ui.theme

import com.prismtv.launcher.data.FocusEffect
import com.prismtv.launcher.data.GlassMaterial
import com.prismtv.launcher.data.LabelMode
import com.prismtv.launcher.data.MaterialStyle
import com.prismtv.launcher.data.UiTransparency
import com.prismtv.launcher.ui.theme.GlassTints.Look
import com.prismtv.launcher.ui.theme.GlassTints.Role
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The glass tints are Prism TV's own numbers (its GlassRecipes.fill, read on 29 December 2026). */
class GlassTintsTest {
    private fun check(want: String, t: Tint) =
        assertEquals(want, "%06X %.4f".format(java.util.Locale.US, t.rgb, t.alpha))

    private fun liquid(look: Look, step: MaterialStyle, role: Role) = GlassTints.liquid(look, Appearance.Balanced, step, role)

    @Test
    fun liquidStepsArePrismTvs() {
        check("CFD1D7 0.2519", liquid(Look.Light, MaterialStyle.ClearLiquid, Role.Dock))
        check("D0D2D8 0.3189", liquid(Look.Light, MaterialStyle.ThinLiquid, Role.Dock))
        check("D0D2D8 0.3859", liquid(Look.Light, MaterialStyle.SolidLiquid, Role.Dock))
        check("575884 0.2690", liquid(Look.Balanced, MaterialStyle.ClearLiquid, Role.Control))
        check("595985 0.3463", liquid(Look.Balanced, MaterialStyle.ThinLiquid, Role.Control))
        check("5A5A86 0.4235", liquid(Look.Balanced, MaterialStyle.SolidLiquid, Role.Control))
        check("141519 0.2639", liquid(Look.Dark, MaterialStyle.ClearLiquid, Role.Dock))
        check("1B1C22 0.4229", liquid(Look.Dark, MaterialStyle.ThinLiquid, Role.Control))
        check("1B1C22 0.5159", liquid(Look.Dark, MaterialStyle.SolidLiquid, Role.Control))
        // Clear Glass takes System Colour's colours.
        check("8F8FB5 0.0528", liquid(Look.Clear, MaterialStyle.ThinLiquid, Role.Dock))
        check("30343D 0.1260", GlassTints.liquid(Look.Clear, Appearance.Dark, MaterialStyle.SolidLiquid, Role.Control))
    }

    @Test
    fun eachLiquidStepIsFullerThanTheLast() {
        for (look in Look.entries) for (system in Appearance.entries) for (role in Role.entries) {
            val a = listOf(MaterialStyle.ClearLiquid, MaterialStyle.ThinLiquid, MaterialStyle.SolidLiquid)
                .map { GlassTints.liquid(look, system, it, role).alpha }
            assertTrue("$look $system $role $a", a[0] < a[1] && a[1] < a[2])
        }
    }

    @Test
    fun frostedIsThisLaunchersOwnAtOneStrength() {
        fun f(look: Look, step: MaterialStyle, system: Appearance = Appearance.Balanced) = GlassTints.frosted(look, system, step)
        check("E4E7EF 0.5500", f(Look.Light, MaterialStyle.SolidFrosted))
        check("777BA5 0.3850", f(Look.Balanced, MaterialStyle.ClearFrosted))
        check("777BA5 0.5500", f(Look.Balanced, MaterialStyle.SolidFrosted))
        check("30343D 0.3850", f(Look.Dark, MaterialStyle.ClearFrosted))
        check("30343D 0.5500", f(Look.Dark, MaterialStyle.SolidFrosted))
        // Clear Glass takes System Colour's, thinner; Light keeps a pale frost there for its dark words.
        check("30343D 0.2772", f(Look.Clear, MaterialStyle.ClearFrosted, Appearance.Dark))
        check("E4E7EF 0.3960", f(Look.Clear, MaterialStyle.SolidFrosted, Appearance.Light))
    }

    @Test
    fun lightsClearFrostedIsGreyUnderWhiteWords() {
        check("8E8E96 0.4000", GlassTints.frosted(Look.Light, Appearance.Light, MaterialStyle.ClearFrosted))
        val grey = theme(MaterialStyle.ClearFrosted, look = Appearance.Light)
        assertEquals(Color.White, grey.pillInk)
        assertEquals(Palettes.Light.textPrimary, theme(MaterialStyle.SolidFrosted, look = Appearance.Light).pillInk)
        assertEquals(Palettes.Light.textPrimary, theme(MaterialStyle.ClearFrosted, clear = true, look = Appearance.Light).pillInk)
        // White words keep at least 3 : 1 (Prism TV's own limit) whatever the picture's brightness.
        for (i in 0..100) {
            val luma = i / 100f
            val glass = grey.pillFill(luma)
            val under = Color(luma, luma, luma)
            val mixed = glass.compositeOver(under)
            val contrast = 1.05f / (mixed.luminance() + 0.05f)
            assertTrue("$luma: $contrast", contrast >= 3f)
        }
    }

    private fun theme(step: MaterialStyle, clear: Boolean = false, look: Appearance = Appearance.Dark, ui: UiTransparency = UiTransparency.Medium) = PrismTheme(
        palette = Palettes.of(look),
        material = if (step.frosted) GlassMaterial.Frosted else if (clear) GlassMaterial.Clear else GlassMaterial.Liquid,
        reduceTransparency = step == MaterialStyle.Opaque, focusEffect = FocusEffect.GrowShrink, labels = LabelMode.Focused,
        clearTint = clear, step = step, ui = ui,
    )

    @Test
    fun onlyLiquidGlassIsBlurredInside() {
        for (step in MaterialStyle.entries) assertEquals(step.name, step == MaterialStyle.SolidLiquid, theme(step).blurredInside)
        assertTrue(theme(MaterialStyle.SolidLiquid, clear = true).blurredInside)
        assertFalse(theme(MaterialStyle.ThinLiquid, clear = true).blurredInside)
    }

    @Test
    fun theDockAndButtonsShareOneFrost() {
        for (step in listOf(MaterialStyle.ClearFrosted, MaterialStyle.SolidFrosted)) for (clear in listOf(false, true)) {
            val t = theme(step, clear)
            assertEquals(t.trayFill(), t.pillFill())
        }
    }

    @Test
    fun plainKeepsPopUpsBlurred() {
        val plain = theme(MaterialStyle.SolidLiquid, ui = UiTransparency.Plain)
        val blurred = theme(MaterialStyle.SolidLiquid)
        assertEquals(Palettes.Dark.bgBase, plain.settingsVeil())
        assertEquals(blurred.popUpVeil(), plain.popUpVeil())
        assertEquals(blurred.sheetFill(), plain.sheetFill())
        assertEquals(uiBlurRadius(UiTransparency.Medium), uiBlurRadius(UiTransparency.Plain))
    }
}
