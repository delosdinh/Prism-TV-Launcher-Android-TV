package com.prismtv.launcher.keyboard

import androidx.test.core.app.ApplicationProvider
import com.prismtv.launcher.ui.keyboard.Accents
import com.prismtv.launcher.ui.keyboard.KbNav
import com.prismtv.launcher.ui.keyboard.KeyKind
import com.prismtv.launcher.ui.keyboard.KeyboardController
import com.prismtv.launcher.ui.keyboard.KeyboardEditor
import com.prismtv.launcher.ui.keyboard.KeyboardLanguage
import com.prismtv.launcher.ui.keyboard.KeyboardLayout
import com.prismtv.launcher.ui.keyboard.WordPredictor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Spanish, French, German and Portuguese: their word lists, layouts and the globe key. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class KeyboardLanguagesTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private fun words(l: KeyboardLanguage) = WordPredictor.get(ctx, l)

    @After
    fun english() {
        KeyboardLayout.languages = listOf(KeyboardLanguage.English)
        KeyboardLayout.language = KeyboardLanguage.English
        KeyboardLayout.alphabetical = false
    }

    @Test
    fun accentsLeftOutArePutBack() {
        assertEquals("también", words(KeyboardLanguage.Spanish).autoCorrection("tambien"))
        assertEquals("año", words(KeyboardLanguage.Spanish).autoCorrection("ano"))
        assertEquals("école", words(KeyboardLanguage.French).autoCorrection("ecole"))
        assertEquals("für", words(KeyboardLanguage.German).autoCorrection("fur"))
        assertEquals("Straße", words(KeyboardLanguage.German).autoCorrection("strasse"))
        assertEquals("não", words(KeyboardLanguage.Portuguese).autoCorrection("nao"))
        assertEquals("você", words(KeyboardLanguage.Portuguese).autoCorrection("voce"))
    }

    @Test
    fun bothSpellingsStayWhenBothAreWords() {
        val es = words(KeyboardLanguage.Spanish)
        assertNull(es.autoCorrection("esta"))
        // …but the accented one is offered.
        assertTrue("está" in es.complete("esta", 3))
        assertNull(words(KeyboardLanguage.Portuguese).autoCorrection("esta"))
    }

    @Test
    fun slipsAreFixedInEveryLanguage() {
        assertEquals("quiero", words(KeyboardLanguage.Spanish).autoCorrection("qiero"))
        assertEquals("bonjour", words(KeyboardLanguage.French).autoCorrection("bonjoir"))
        assertEquals("obrigado", words(KeyboardLanguage.Portuguese).autoCorrection("obrigafo"))
    }

    @Test
    fun germanNounsGetTheirCapital() {
        val de = words(KeyboardLanguage.German)
        assertEquals("Haus", de.autoCorrection("haus"))
        assertNull(de.autoCorrection("Haus"))
        // Leben is also the verb leben: offered, never forced.
        assertNull(de.autoCorrection("leben"))
        assertTrue(de.complete("stra", 3).any { it.startsWith("Stra") })
    }

    @Test
    fun frenchElisionsWithoutTheApostrophe() {
        val fr = words(KeyboardLanguage.French)
        assertEquals("c'est", fr.autoCorrection("cest"))
        assertTrue("aujourd'hui" in fr.complete("aujourd", 3))
    }

    @Test
    fun eachLanguagePredictsItsNextWords() {
        assertTrue("la" in words(KeyboardLanguage.Spanish).nextWords(null, "de", 3))
        assertTrue("suis" in words(KeyboardLanguage.French).nextWords(null, "je", 3))
        assertTrue("habe" in words(KeyboardLanguage.German).nextWords(null, "ich", 3))
        assertTrue("não" in words(KeyboardLanguage.Portuguese).nextWords(null, "eu", 3))
    }

    @Test
    fun whatYouTeachOneLanguageStaysThere() {
        // (Word lists stay loaded between tests, so this teaches words no other test uses.)
        val es = words(KeyboardLanguage.Spanish)
        assertEquals("teléfono", es.autoCorrection("telefono"))
        es.learn("telefono")
        assertNull(es.autoCorrection("telefono"))
        words(KeyboardLanguage.French).learn("yoi")
        assertEquals("you", words(KeyboardLanguage.English).autoCorrection("yoi"))
    }

    @Test
    fun englishWordsAreKnownButNeverACorrection() {
        val es = words(KeyboardLanguage.Spanish)
        assertTrue(es.isWord("the"))
        assertNull(es.autoCorrection("the"))
        // "fot" is foto (a missed letter), not the English "for" (a slip).
        assertEquals("foto", es.autoCorrection("fot"))
    }

    @Test
    fun neighboursFollowEachLayout() {
        val fr = KeyboardLanguage.French.rows
        assertTrue(WordPredictor.keyNeighbours(fr, 'a', 'z'))
        assertTrue(WordPredictor.keyNeighbours(fr, 'a', 'q'))
        assertFalse(WordPredictor.keyNeighbours(fr, 'a', 'w'))
        val de = KeyboardLanguage.German.rows
        assertTrue(WordPredictor.keyNeighbours(de, 't', 'z'))
        assertTrue(WordPredictor.keyNeighbours(de, 'y', 'x'))
    }

    @Test
    fun eachLanguageHasItsLetters() {
        fun letters(l: KeyboardLanguage): List<String> {
            KeyboardLayout.language = l
            return KeyboardLayout.of(KeyboardLayout.Letters).take(3).flatten().filter { it.kind == KeyKind.Char }.map { it.label }
        }
        assertTrue("ñ" in letters(KeyboardLanguage.Spanish))
        assertTrue("ç" in letters(KeyboardLanguage.Portuguese))
        assertEquals("a", letters(KeyboardLanguage.French).first())
        assertTrue("'" in letters(KeyboardLanguage.French))
        val de = letters(KeyboardLanguage.German)
        assertEquals("z", de[5])
        assertTrue(listOf("ü", "ö", "ä").all { it in de })
        assertFalse("ñ" in letters(KeyboardLanguage.English))
    }

    @Test
    fun everyLayoutFillsItsRowsAndFindsItsKeys() {
        for (abc in listOf(false, true)) for (globe in listOf(false, true)) for (l in KeyboardLanguage.entries) {
            KeyboardLayout.alphabetical = abc
            KeyboardLayout.languages = if (globe) listOf(l, KeyboardLanguage.English).distinct().let { if (it.size < 2) listOf(l, KeyboardLanguage.Spanish) else it } else listOf(l)
            KeyboardLayout.language = l
            for (layer in listOf(KeyboardLayout.Letters, KeyboardLayout.Numbers, KeyboardLayout.Symbols)) {
                val rows = KeyboardLayout.of(layer)
                rows.forEachIndexed { r, keys ->
                    val width = KeyboardLayout.indent(layer, r) + keys.sumOf { it.units.toDouble() }
                    assertTrue("$l abc=$abc globe=$globe layer $layer row $r is $width wide", width <= 10.01)
                    keys.indices.forEach { c ->
                        assertEquals("$l $layer $r $c", c, KeyboardLayout.nearest(layer, r, KeyboardLayout.centre(layer, r, c)))
                    }
                }
                assertEquals("$l abc=$abc layer $layer", globe, rows.flatten().any { it.kind == KeyKind.Globe })
            }
        }
    }

    @Test
    fun heldLettersOfferTheLanguagesOwnAccentsFirst() {
        assertEquals("à", Accents.of("a", upper = false, language = KeyboardLanguage.English)!!.first())
        assertEquals("á", Accents.of("a", upper = false, language = KeyboardLanguage.Spanish)!!.first())
        assertEquals("ã", Accents.of("a", upper = false, language = KeyboardLanguage.Portuguese)!!.first())
        assertEquals("ä", Accents.of("a", upper = false, language = KeyboardLanguage.German)!!.first())
        assertEquals("ß", Accents.of("s", upper = true, language = KeyboardLanguage.German)!!.first())
    }

    @Test
    fun savedChoiceOrTheTvsLanguage() {
        assertEquals(listOf(KeyboardLanguage.Spanish, KeyboardLanguage.English), KeyboardLanguage.parse("", "es-MX"))
        assertEquals(listOf(KeyboardLanguage.English), KeyboardLanguage.parse("", "ja"))
        assertEquals(listOf(KeyboardLanguage.German, KeyboardLanguage.French), KeyboardLanguage.parse("de,fr,xx", "es"))
        assertEquals("pt,en", KeyboardLanguage.encode(listOf(KeyboardLanguage.Portuguese, KeyboardLanguage.English)))
    }

    // ------------------------------------------------------------------ typing

    private class Field : KeyboardEditor {
        val text = StringBuilder()
        override fun textBefore(n: Int) = text.takeLast(n).toString()
        override fun commit(text: String) { this.text.append(text) }
        override fun deleteBefore(n: Int) { text.setLength((text.length - n).coerceAtLeast(0)) }
        override fun capsMode() = text.isEmpty() || text.trimEnd().endsWith('.')
        override fun action() = Unit
    }

    private fun keyboard(vararg langs: KeyboardLanguage): Pair<KeyboardController, Field> {
        langs.forEach { words(it) }
        ctx.getSharedPreferences("prism_keyboard", android.content.Context.MODE_PRIVATE).edit().putString("language", langs.first().tag).commit()
        val kb = KeyboardController(ctx, sound = {}, dictate = {})
        val f = Field()
        kb.editor = f
        kb.useLanguages(langs.toList())
        return kb to f
    }

    /** Puts [text] in the field and presses space. */
    private fun typeThenSpace(kb: KeyboardController, f: Field, text: String) {
        f.text.setLength(0)
        f.text.append(text)
        kb.reset()
        val space = KeyboardLayout.of(KeyboardLayout.Letters)[3].indexOfFirst { it.kind == KeyKind.Space }
        kb.debugState(KeyboardLayout.Letters, 3, space)
        kb.nav(KbNav.Select)
    }

    @Test
    fun spaceCorrectsInTheLanguageTyping() {
        val (kb, f) = keyboard(KeyboardLanguage.German, KeyboardLanguage.English)
        typeThenSpace(kb, f, "das haus")
        assertEquals("das Haus ", f.text.toString())
    }

    @Test
    fun frenchCorrectsTheWordAfterAnElision() {
        val (kb, f) = keyboard(KeyboardLanguage.French)
        typeThenSpace(kb, f, "l'ecole")
        assertEquals("l'école ", f.text.toString())
        typeThenSpace(kb, f, "aujourdhui")
        assertEquals("aujourd'hui ", f.text.toString())
    }

    @Test
    fun theGlobeKeyGoesThroughTheLanguages() {
        val (kb, _) = keyboard(KeyboardLanguage.Spanish, KeyboardLanguage.English)
        assertEquals(KeyboardLanguage.Spanish, KeyboardLayout.language)
        assertTrue(KeyboardLayout.globe)
        val globe = KeyboardLayout.of(KeyboardLayout.Letters)[3].indexOfFirst { it.kind == KeyKind.Globe }
        assertEquals(1, globe) // after 123
        kb.debugState(KeyboardLayout.Letters, 3, globe)
        kb.nav(KbNav.Select)
        assertEquals(KeyboardLanguage.English, KeyboardLayout.language)
        assertEquals("English", kb.notice)
        assertEquals(3, kb.row); assertEquals(globe, kb.col) // still on the globe
        kb.nav(KbNav.Select)
        assertEquals(KeyboardLanguage.Spanish, KeyboardLayout.language)
        // Remembered for the next keyboard, as on iOS.
        assertEquals("es", ctx.getSharedPreferences("prism_keyboard", android.content.Context.MODE_PRIVATE).getString("language", null))
    }
}
