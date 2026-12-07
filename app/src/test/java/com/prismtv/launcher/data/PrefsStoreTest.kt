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
        for ((k, v) in kv) when (v) { is String -> e.putString(k, v); is Boolean -> e.putBoolean(k, v) }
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
        // The colour itself is kept; Automatic (sunset to sunrise) isn't a stop on the Colour slider.
        assertEquals(GlassColour.Clear, loadOld("material" to "Liquid", "glassColour" to "Clear", "uiTransparency" to "High").glassColour)
        assertEquals(AppearanceSetting.Balanced, loadOld("appearance" to "Automatic").appearance)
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
}
