package com.prismtv.launcher.data

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Every switch in Settings is saved and read back (a new one missing from save() or load() fails here). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PrefsStoreTest {
    private val cls = LauncherPrefs::class.java
    private val defaults = LauncherPrefs()
    private val components = cls.methods.filter { it.name.matches(Regex("component\\d+")) }
        .sortedBy { it.name.removePrefix("component").toInt() }
    private val names = cls.declaredFields.filter { !java.lang.reflect.Modifier.isStatic(it.modifiers) }.map { it.name }

    @Test
    fun everySwitchSurvivesASaveAndLoad() {
        val values = components.map { it.invoke(defaults) }.toTypedArray()
        val flipped = values.map { if (it is Boolean) !it else it }.toTypedArray()
        val ctor = cls.constructors.first { it.parameterCount == values.size }
        val changed = ctor.newInstance(*flipped) as LauncherPrefs
        val store = PrefsStore(ApplicationProvider.getApplicationContext())
        store.save(changed)
        val back = store.load()
        components.forEachIndexed { i, m ->
            if (values[i] is Boolean) assertEquals(names.getOrElse(i) { m.name }, m.invoke(changed), m.invoke(back))
        }
    }

    @Test
    fun defaultsSurviveASaveAndLoad() {
        val store = PrefsStore(ApplicationProvider.getApplicationContext())
        store.save(defaults)
        assertEquals(defaults, store.load())
    }

    /** Before the sliders: Material, Material Colour › Clear and Reduce Transparency become the stop that looks the same. */
    private fun loadOld(vararg kv: Pair<String, Any>): LauncherPrefs {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val e = ctx.getSharedPreferences("prism_prefs", android.content.Context.MODE_PRIVATE).edit().clear()
        for ((k, v) in kv) when (v) { is String -> e.putString(k, v); is Boolean -> e.putBoolean(k, v); is Int -> e.putInt(k, v) }
        e.commit()
        return PrefsStore(ctx).load()
    }

    @Test
    fun oldLooksBecomeSliderStops() {
        assertEquals(MaterialStyle.ClearLiquid, loadOld("material" to "Liquid", "glassColour" to "Clear", "uiTransparency" to "High").materialStyle)
        assertEquals(MaterialStyle.SolidLiquid, loadOld("material" to "Liquid", "glassColour" to "Dark", "uiTransparency" to "High").materialStyle)
        assertEquals(MaterialStyle.ClearFrosted, loadOld("material" to "Frosted", "glassColour" to "Clear", "uiTransparency" to "High").materialStyle)
        assertEquals(MaterialStyle.SolidFrosted, loadOld("material" to "Frosted", "glassColour" to "Automatic", "uiTransparency" to "High").materialStyle)
        assertEquals(MaterialStyle.Opaque, loadOld("material" to "Liquid", "reduceTransparency" to true).materialStyle)
        // The colour itself is kept, Automatic included (the Colour slider's last stop).
        assertEquals(GlassColour.Clear, loadOld("material" to "Liquid", "glassColour" to "Clear", "uiTransparency" to "High").glassColour)
        assertEquals(AppearanceSetting.Automatic, loadOld("appearance" to "Automatic").appearance)
        assertEquals(AppearanceSetting.Dark, loadOld("appearance" to "Dark").appearance)
        // A new install takes the default.
        assertEquals(LauncherPrefs().materialStyle, loadOld().materialStyle)
    }

    @Test
    fun aSliderStopIsKept() {
        val store = PrefsStore(ApplicationProvider.getApplicationContext())
        for (m in MaterialStyle.entries) {
            store.save(LauncherPrefs(materialStyle = m))
            assertEquals(m, store.load().materialStyle)
        }
    }

    /** The lean stays as it was until someone moves the slider, and every stop is kept. */
    @Test
    fun aTiltSizeIsKept() {
        assertEquals(100, loadOld("focusWobble" to true).tiltSize)
        assertEquals(listOf(50, 75, 100, 125, 150, 175, 200, 225, 250), TiltSizeStops)
        val store = PrefsStore(ApplicationProvider.getApplicationContext())
        for (size in TiltSizeStops) {
            store.save(LauncherPrefs(tiltSize = size))
            assertEquals(size, store.load().tiltSize)
        }
        assertEquals("not a stop", 100, loadOld("tiltSize" to 1000).tiltSize)
    }

    /** New installs start on Liquid Glass, Clear Glass, Balanced and a Blurred Settings Background. */
    @Test
    fun aNewInstallStartsOnLiquidGlass() {
        val p = loadOld()
        assertEquals(MaterialStyle.SolidLiquid, p.materialStyle)
        assertEquals(GlassColour.Clear, p.glassColour)
        assertEquals(AppearanceSetting.Balanced, p.appearance)
        assertEquals(UiTransparency.Medium, p.uiTransparency)
        assertEquals(1f, p.textScale)
        // The first start then writes settings of its own; it's still the new look the next time.
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        ctx.getSharedPreferences("prism_prefs", android.content.Context.MODE_PRIVATE).edit().putBoolean("askedTvListings", true).commit()
        assertEquals(p, PrefsStore(ctx).load())
    }

    /** Reading the settings before Prism TV was ever opened (the keyboard does) leaves it looking new to the setup tour. */
    @Test
    fun readingANewInstallLeavesItNew() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        loadOld()
        assertEquals(false, SetupTour.usedBefore(ctx))
    }

    /** A TV used before keeps the look it started with, though nobody ever chose it. */
    @Test
    fun aUsedTvKeepsTheOldStartingLook() {
        val p = loadOld("askedTvListings" to true)
        assertEquals(MaterialStyle.ClearLiquid, p.materialStyle)
        assertEquals(GlassColour.Clear, p.glassColour)
        assertEquals(UiTransparency.High, p.uiTransparency)
        assertEquals(p, PrefsStore(ApplicationProvider.getApplicationContext()).load())
    }

    /** Chosen looks stay as they are, whatever the new starting look. */
    @Test
    fun chosenLooksAreKept() {
        val p = loadOld("materialStyle" to "SolidFrosted", "glassColour" to "Dark", "uiTransparency" to "Low", "appearance" to "Light")
        assertEquals(MaterialStyle.SolidFrosted, p.materialStyle)
        assertEquals(GlassColour.Dark, p.glassColour)
        assertEquals(UiTransparency.Low, p.uiTransparency)
        assertEquals(AppearanceSetting.Light, p.appearance)
        // From before the sliders, when Clear was a material: still read as Clear after the look is written down.
        val old = loadOld("material" to "Clear", "glassColour" to "Automatic")
        assertEquals(GlassColour.Clear, old.glassColour)
        assertEquals(old, PrefsStore(ApplicationProvider.getApplicationContext()).load())
    }

    @Test
    fun oldTextSizesMoveToTheNearestStep() {
        val want = listOf(0.92f, 1f, 1.08f, 1.08f, 1.16f, 1.2f, 1.27f, 1.33f, 1.4f)
        want.forEachIndexed { i, scale -> assertEquals("size $i", scale, loadOld("textSize" to i).textScale) }
        // 120 % and up is kept, through a save too.
        val store = PrefsStore(ApplicationProvider.getApplicationContext())
        for (scale in want + listOf(0.84f)) {
            store.save(LauncherPrefs(textScale = scale))
            assertEquals(scale, store.load().textScale)
        }
        // An older version put back on for a while writes only its own number: the size chosen there counts.
        store.save(LauncherPrefs())
        ApplicationProvider.getApplicationContext<android.content.Context>()
            .getSharedPreferences("prism_prefs", android.content.Context.MODE_PRIVATE).edit().putInt("textSize", 8).commit()
        assertEquals(1.4f, store.load().textScale)
        assertEquals(null, TextSize.at(1.33f))
        assertEquals(TextSize.Default, TextSize.entries[TextSize.entries.size / 2])
    }
}
