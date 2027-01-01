package com.prismtv.launcher.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test

/** Settings' colours are Prism TV's own (its design Palette.kt, read on 31 December 2026). */
class SettingsColoursTest {
    @Test
    fun darkIsNeutralGreysOnBlack() {
        val p = Palettes.settings(Appearance.Dark)
        assertEquals(Color(0xFF000000), p.bgBase)
        assertEquals(Color(0xFF2C2C2E), p.bgAccent)
        assertEquals(Color(0xFF48484A).copy(alpha = 0.50f), p.rowIdle)
        assertEquals(Color(0xFF39393D).copy(alpha = 0.85f), p.switchOff)
        assertEquals(Color(0xFFA1A1A6), p.textSecondary)
    }

    @Test
    fun popUpsInDarkAreOnBlackAndOtherwiseUnchanged() {
        val p = Palettes.popUp(Appearance.Dark)
        assertEquals(Palettes.Dark.copy(bgBase = Color.Black, bgAccent = Color(0xFF2C2C2E)), p)
        for (a in listOf(Appearance.Light, Appearance.Balanced)) assertEquals(Palettes.of(a), Palettes.popUp(a))
    }

    @Test
    fun lightChangesOnlyItsSecondWords() {
        assertEquals(Palettes.Light.copy(textSecondary = Color(0xFF222226)), Palettes.settings(Appearance.Light))
        // The sliders' tracks keep the launcher's grey.
        assertEquals(Palettes.Light.textSecondary, Palettes.settings(Appearance.Light).track)
    }

    @Test
    fun balancedChangesOnlyItsSecondWords() {
        assertEquals(Palettes.Balanced.copy(textSecondary = Color(0xFFF2F2FC)), Palettes.settings(Appearance.Balanced))
        assertEquals(Palettes.Balanced.textSecondary, Palettes.settings(Appearance.Balanced).track)
    }

    @Test
    fun lightsAndBalancedsFadedWordsAreMoreSolid() {
        assertEquals(0.94f, Palettes.Light.wordsAlpha(0.8f), 0.001f)
        assertEquals(0.4f, Palettes.Light.wordsAlpha(0.4f), 0.001f)
        assertEquals(0.94f, Palettes.Balanced.wordsAlpha(0.8f), 0.001f)
        assertEquals(0.8f, Palettes.Dark.wordsAlpha(0.8f), 0.001f)
    }
}
