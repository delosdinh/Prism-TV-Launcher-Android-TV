package com.prismtv.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** Without Pro, paid settings go back to their free choice and free ones are left alone. */
class ProTest {
    private val paid = LauncherPrefs(
        appearance = AppearanceSetting.Dark,
        materialStyle = MaterialStyle.SolidFrosted,
        glassColour = GlassColour.Dark,
        uiTransparency = UiTransparency.Low,
        topShelfStyle = TopShelfStyle.Spotlight,
        titleLogos = true,
        widgets = mapOf("all:continue" to WidgetPlace.Below),
        focusEffect = FocusEffect.Lift,
        focusWobble = true,
        wallpaper = "photo:content://x/1",
        wallpaperShuffle = 60,
        aerialSource = AerialSource.Shuffle,
        aerialQuality = AerialQuality.UHD,
        aerialRange = AerialRange.DolbyVision,
        screensaverClock = ScreensaverClock.Large,
        screensaverWeather = true,
        screensaverNowPlaying = true,
        iconPack = "com.example.icons",
        customBanners = mapOf("app" to "photo:content://x/2"),
        keyboardColour = KeyboardColour.Dark,
        predictive = true,
        keyboardLanguages = "es,fr",
        bannersOverApps = true,
        remoteButtons = "183\t0\tcc\tsleep\n184\t0\tsearch\tdefault",
        homeHold = "cc",
        columns = 6,
        liteMode = true,
    )

    @Test
    fun paidSettingsGoBackToFree() {
        val free = Pro.freeOnly(paid)
        assertEquals(GlassColour.Automatic, free.glassColour)
        assertEquals(UiTransparency.Medium, free.uiTransparency)
        assertEquals(TopShelfStyle.FullScreen, free.topShelfStyle)
        assertFalse(free.titleLogos)
        assertEquals(emptyMap<String, WidgetPlace>(), free.widgets)
        assertEquals(FocusEffect.GrowShrink, free.focusEffect)
        assertFalse(free.focusWobble)
        assertEquals("scene:aurora", free.wallpaper)
        assertEquals(0, free.wallpaperShuffle)
        assertEquals(AerialSource.Prism, free.aerialSource)
        assertEquals(AerialQuality.Auto, free.aerialQuality)
        assertEquals(AerialRange.Auto, free.aerialRange)
        assertEquals(ScreensaverClock.Small, free.screensaverClock)
        assertFalse(free.screensaverWeather)
        assertFalse(free.screensaverNowPlaying)
        assertEquals("", free.iconPack)
        assertFalse(free.predictive)
        assertEquals("", free.keyboardLanguages)
        assertFalse(free.bannersOverApps)
        assertEquals("default", free.homeHold)
        // One changed button stays, press only.
        assertEquals("183\t0\tcc\tdefault", free.remoteButtons)
    }

    @Test
    fun freeSettingsAreKept() {
        val free = Pro.freeOnly(paid)
        assertEquals(AppearanceSetting.Dark, free.appearance)
        assertEquals(MaterialStyle.SolidFrosted, free.materialStyle)
        assertEquals(6, free.columns)
        assertEquals(true, free.liteMode)
        assertEquals("scene:dunes", Pro.freeOnly(paid.copy(wallpaper = "scene:dunes")).wallpaper)
        // No clock stays no clock; the small one stays small.
        assertEquals(ScreensaverClock.Off, Pro.freeOnly(paid.copy(screensaverClock = ScreensaverClock.Off)).screensaverClock)
        assertEquals(ScreensaverClock.Small, Pro.freeOnly(paid.copy(screensaverClock = ScreensaverClock.Small)).screensaverClock)
    }

    /** Where new installs start, and the free one before December 2026, are both free. */
    @Test
    fun blurredAndMoreSeeThroughAreFree() {
        for (u in UiTransparency.entries) {
            val free = u == UiTransparency.Medium || u == UiTransparency.High
            assertEquals(u.name, if (free) u else UiTransparency.Medium, Pro.freeOnly(paid.copy(uiTransparency = u)).uiTransparency)
        }
        assertEquals(LauncherPrefs().uiTransparency, Pro.freeOnly(LauncherPrefs()).uiTransparency)
        assertEquals(LauncherPrefs().materialStyle, Pro.freeOnly(LauncherPrefs()).materialStyle)
    }

    /** The black screensaver looks after an OLED TV, so it's free, in both editions. */
    @Test
    fun blackScreensaverIsFree() {
        val black = paid.copy(aerialSource = AerialSource.Black)
        assertEquals(AerialSource.Black, Pro.freeOnly(black).aerialSource)
        assertEquals(AerialSource.Black, Pro.playOnly(black).aerialSource)
    }

    @Test
    fun applyingTwiceChangesNothing() {
        val once = Pro.freeOnly(paid)
        assertEquals(once, Pro.freeOnly(once))
    }
}
