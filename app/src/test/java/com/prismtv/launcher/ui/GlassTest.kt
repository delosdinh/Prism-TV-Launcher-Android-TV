package com.prismtv.launcher.ui

import com.prismtv.launcher.data.FocusEffect
import com.prismtv.launcher.data.GlassMaterial
import com.prismtv.launcher.data.LabelMode
import com.prismtv.launcher.data.MaterialStyle
import com.prismtv.launcher.ui.components.bannerVeil
import com.prismtv.launcher.ui.glass.smallBlurRadius
import com.prismtv.launcher.ui.theme.Palettes
import com.prismtv.launcher.ui.theme.PrismTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassTest {
    /** Android's blur, in pixels (sigma), for a RenderEffect radius. */
    private fun sigma(radius: Float) = 0.57735f * radius + 0.5f

    @Test
    fun smallTextureBlursAsMuchOnScreen() {
        // Liquid Glass, Frosted Glass and the pop-ups' blurs on a 1080p TV (2 pixels to a dp).
        for (dp in listOf(17f, 18f, 22f, 28f, 34f, 40f)) {
            assertEquals("$dp dp", sigma(dp * 2f), 4f * sigma(smallBlurRadius(dp * 2f)), 0.01f)
        }
    }

    @Test
    fun aBlurTooSmallToShrinkStaysAValidRadius() {
        assertTrue(smallBlurRadius(0f) > 0f)
    }

    @Test
    fun clearBannersKeepEnoughTintToRead() {
        val clear = PrismTheme(Palettes.Dark, GlassMaterial.Clear, false, FocusEffect.GrowShrink, LabelMode.Focused, clearTint = true, step = MaterialStyle.ClearLiquid)
        assertTrue(clear.bannerFill().alpha < 0.3f)
        assertEquals(0.55f, bannerVeil(clear).alpha, 0.01f)
        // The other steps already have more, and keep it.
        val liquid = PrismTheme(Palettes.Dark, GlassMaterial.Liquid, false, FocusEffect.GrowShrink, LabelMode.Focused)
        assertEquals(liquid.bannerFill(), bannerVeil(liquid))
        val frosted = PrismTheme(Palettes.Dark, GlassMaterial.Frosted, false, FocusEffect.GrowShrink, LabelMode.Focused, step = MaterialStyle.ClearFrosted)
        assertEquals(frosted.bannerFill(), bannerVeil(frosted))
    }
}
