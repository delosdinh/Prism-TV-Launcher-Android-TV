package com.prismtv.launcher.i18n

import android.content.Context
import android.content.res.Configuration
import android.util.JsonReader
import androidx.test.core.app.ApplicationProvider
import com.prismtv.launcher.Edition
import com.prismtv.launcher.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/**
 * The language files (assets/i18n/<tag>.json, docs/translations.md): every language Settings › Language lists has
 * one, they all translate the same English, and each translation keeps its %s and %d parts, so I18n.f can't
 * show a sentence with a hole in it or fail to fill one.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class I18nTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val others = I18n.Languages.filter { it.tag != "en" }

    @After
    fun backToEnglish() = I18n.choose(ctx, "en")

    private fun read(tag: String): Map<String, String> = ctx.assets.open("i18n/$tag.json").use { s ->
        JsonReader(s.bufferedReader()).use { r ->
            val m = LinkedHashMap<String, String>()
            r.beginObject()
            while (r.hasNext()) m[r.nextName()] = r.nextString()
            r.endObject()
            m
        }
    }

    private val spec = Regex("%(\\d+\\$)?[-#+ 0,(]*\\d*(\\.\\d+)?([sdfx%])")

    /** The parts a template fills, as (position, kind): "%s %d" and "%2\$d %1\$s" fill the same ones. */
    private fun parts(s: String): List<String> {
        var next = 0
        return spec.findAll(s).mapNotNull { m ->
            val kind = m.groupValues[3]
            if (kind == "%") return@mapNotNull null
            val at = m.groupValues[1].removeSuffix("\$").toIntOrNull() ?: ++next
            "$at$kind"
        }.toList().sorted()
    }

    private fun english(key: String) = key.substringAfter("::")

    @Test
    fun everyLanguageHasAFile() {
        for (l in others) assertTrue("${l.tag} has no words", read(l.tag).size > 500)
    }

    @Test
    fun everyLanguageTranslatesTheSameEnglish() {
        val first = read(others.first().tag).keys
        for (l in others.drop(1)) {
            val keys = read(l.tag).keys
            assertEquals("${l.tag} is missing: ${first - keys}", emptySet<String>(), first - keys)
            assertEquals("${l.tag} has extra: ${keys - first}", emptySet<String>(), keys - first)
        }
    }

    @Test
    fun translationsKeepTheirParts() {
        for (l in others) for ((k, v) in read(l.tag)) {
            assertEquals("${l.tag}: \"$v\" for \"$k\"", parts(english(k)), parts(v))
            assertTrue("${l.tag}: \"$v\" is blank", v.isNotBlank())
            // Each template fills without an error, as I18n.f will.
            val args = parts(english(k)).sortedBy { it.dropLast(1).toInt() }.map<String, Any> { p ->
                when (p.last()) { 'd', 'x' -> 7; 'f' -> 1.5; else -> "Kodi" }
            }.toTypedArray()
            if (args.isNotEmpty()) String.format(Locale.forLanguageTag(l.tag), v, *args)
        }
    }

    @Test
    fun translationsDontAddApplesNames() {
        // The Play edition avoids them (Edition), so a translation mustn't bring them back.
        for (l in others) for ((k, v) in read(l.tag)) for (w in listOf("tvOS", "Liquid Glass", "Apple")) {
            if (w in v) assertTrue("${l.tag}: \"$v\" adds $w", w in k)
        }
    }

    @Test
    fun thePlayEditionsWordsAreTranslatedToo() {
        for (l in others) {
            val words = read(l.tag)
            for (k in words.keys) {
                val play = Edition.playShellIntro(Edition.playText(k))
                assertTrue("${l.tag} has no translation of the Play edition's \"$play\"", play in words)
            }
        }
    }

    @Test
    fun androidsLabelsMatchTheMenus() {
        // Android's Accessibility settings list the service by its own label (res/values-<language>), and Prism TV's
        // menus tell people to look for it by that name, so the two have to agree.
        val find = "Find Prism TV Launcher Power & Home Button in the TV's Settings › System › Accessibility, or type these commands in a shell on the TV:"
        for (l in others) {
            val conf = Configuration(ctx.resources.configuration).apply { setLocale(Locale.forLanguageTag(l.tag)) }
            val label = ctx.createConfigurationContext(conf).getString(R.string.accessibility_label)
            val words = read(l.tag).getValue(find)
            assertTrue("${l.tag}: \"$label\" isn't in \"$words\"", label != "Prism TV Launcher Power & Home Button" && label in words)
        }
    }

    @Test
    fun translatingTwiceChangesNothing() {
        for (l in others) {
            I18n.choose(ctx, l.tag)
            assertEquals(l.tag, I18n.tag)
            val words = read(l.tag)
            for (k in words.keys.filter { "::" !in it }) {
                val once = I18n.tr(k)
                // German "Profile" is Profiles, and the English for Profil: that one can't stay as it is.
                if (once != k && once in words) continue
                assertEquals("${l.tag}: \"$k\"", once, I18n.tr(once))
            }
        }
    }

    @Test
    fun englishStaysAsItIs() {
        I18n.choose(ctx, "en")
        assertTrue(I18n.isEnglish)
        assertEquals("Settings", I18n.tr("Settings"))
        assertEquals("Clear", I18n.tr("colour", "Clear"))
        assertEquals("3 Apps", I18n.f("%d Apps", 3))
        assertEquals("Prism TV Launcher 1.2 is available. You have 1.1.", I18n.f("Prism TV Launcher %1\$s is available. You have %2\$s.", "1.2", "1.1"))
    }

    @Test
    fun aTranslationIsUsedWhenChosen() {
        I18n.choose(ctx, "de")
        assertEquals("Einstellungen", I18n.tr("Settings"))
        assertEquals("Klar", I18n.tr("colour", "Clear"))
        assertEquals("Löschen", I18n.tr("Clear"))
        // Each part of a " · " line on its own; a name in it stays as it is.
        assertEquals("Weiterschauen · Netflix", I18n.tr("Continue Watching · Netflix"))
        assertEquals("3 Apps", I18n.f("%d Apps", 3))
        // Someone's own words aren't in the file, so they come back as they are.
        assertEquals("Living Room", I18n.tr("Living Room"))
    }

    @Test
    fun theTvsLanguageMatchesOneOfOurs() {
        assertEquals("de", I18n.match(Locale.GERMANY))
        assertEquals("pt-BR", I18n.match(Locale.forLanguageTag("pt-PT")))
        assertEquals("zh-Hans", I18n.match(Locale.SIMPLIFIED_CHINESE))
        assertEquals("zh-Hant", I18n.match(Locale.TRADITIONAL_CHINESE))
        assertEquals("zh-Hant", I18n.match(Locale.forLanguageTag("zh-HK")))
        assertEquals("zh-Hant", I18n.match(Locale.forLanguageTag("zh-Hant-CN")))
        assertEquals("ja", I18n.match(Locale.JAPAN))
        assertEquals(null, I18n.match(Locale.forLanguageTag("ru-RU")))
    }
}
