package com.prismtv.launcher.i18n

import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.util.JsonReader
import android.util.JsonToken
import android.util.Log
import androidx.compose.runtime.mutableStateOf
import java.util.Locale

/**
 * Prism TV in other languages (docs/translations.md).
 *
 * The code keeps its English words. Each language is a file, assets/i18n/<tag>.json, that maps English text
 * to that language's words. Text is looked up as it's drawn: [com.prismtv.launcher.ui.components.PText] passes
 * everything it shows through [tr], unless it's told the text is someone's own (an app's name, a title, what
 * you typed). So settings rows, dialogs and banners stay English inside Prism TV (and code that compares them
 * keeps working), and anything a language file doesn't have yet simply shows in English.
 *
 * Text made from parts (a count, a name) has no fixed English to look up, so it's translated where it's
 * made: [f] fills a template ("%d Hidden"), [tr] translates each fixed piece.
 *
 * The language is Settings › Language: Automatic follows the TV's own language (the first of the TV's
 * languages that Prism TV speaks), or one chosen there.
 */
object I18n {
    data class Language(val tag: String, val name: String)

    /** Every language Prism TV speaks, each in its own words, in the order Settings › Language lists them. */
    val Languages: List<Language> = listOf(
        Language("de", "Deutsch"),
        Language("en", "English"),
        Language("es", "Español"),
        Language("fr", "Français"),
        Language("it", "Italiano"),
        Language("pt-BR", "Português (Brasil)"),
        Language("vi", "Tiếng Việt"),
        Language("ja", "日本語"),
        Language("ko", "한국어"),
        Language("zh-Hans", "简体中文"),
        Language("zh-Hant", "繁體中文"),
    )

    private const val TAG = "PrismI18n"
    private const val PREFS = "prism_language"
    private const val KEY = "language"

    private class Table(val tag: String, val locale: Locale, val words: Map<String, String>, val shown: Set<String>)

    private val English = Table("en", Locale.ENGLISH, emptyMap(), emptySet())

    /** Snapshot state, so everything drawn with [tr] redraws when the language changes. */
    private val current = mutableStateOf(English)

    @Volatile private var app: Context? = null

    /** The language Prism TV is showing, as a BCP 47 tag ("en", "es", "pt-BR", "zh-Hans"…). */
    val tag: String get() = current.value.tag

    /** [tag] as a Locale, for numbers and dates in the same language as the words. */
    val locale: Locale get() = current.value.locale

    /**
     * The locale to write dates in: the TV's own while Prism TV speaks the TV's language (so an Australian TV
     * keeps "27 November" and an American one "November 27"), else [locale].
     */
    val dateLocale: Locale get() = Locale.getDefault().let { if (match(it) == tag) it else locale }

    val isEnglish: Boolean get() = current.value.words.isEmpty()

    /** Called once per process (PrismApplication). Cheap in English: a file is only read for another language. */
    fun init(ctx: Context) {
        if (app != null) return
        val a = ctx.applicationContext ?: ctx
        app = a
        load(a)
        // The TV's language can change while Prism TV runs (MainActivity handles locale changes itself).
        a.registerComponentCallbacks(object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) {
                if (choice(a).isEmpty() && resolve(a) != current.value.tag) load(a)
            }
            @Deprecated("Deprecated in Java")
            override fun onLowMemory() = Unit
        })
    }

    /** Settings › Language: "" (Automatic, the TV's language) or one of [Languages]' tags. */
    fun choice(ctx: Context): String =
        runCatching { ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "") }.getOrNull().orEmpty()

    fun choose(ctx: Context, tag: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, tag).apply()
        load(ctx.applicationContext ?: ctx)
    }

    /** The TV's own language, as the first of the TV's languages that Prism TV speaks (else English). */
    fun systemTag(): String {
        val list = Resources.getSystem().configuration.locales
        for (i in 0 until list.size()) match(list[i])?.let { return it }
        return "en"
    }

    /** Which of [Languages] [l] reads as, or null if Prism TV doesn't speak it. */
    fun match(l: Locale): String? = when (l.language) {
        "zh" -> if (l.script == "Hant" || (l.script.isEmpty() && l.country in setOf("TW", "HK", "MO"))) "zh-Hant" else "zh-Hans"
        // Brazilian Portuguese is closer for Portugal than English is.
        "pt" -> "pt-BR"
        else -> Languages.firstOrNull { it.tag == l.language }?.tag
    }

    fun nameOf(tag: String): String = Languages.firstOrNull { it.tag == tag }?.name ?: tag

    private fun resolve(ctx: Context): String =
        choice(ctx).takeIf { c -> Languages.any { it.tag == c } } ?: systemTag()

    private fun load(ctx: Context) {
        val tag = resolve(ctx)
        if (tag == "en") {
            current.value = English
        } else {
            val t0 = android.os.SystemClock.elapsedRealtime()
            val words = runCatching { read(ctx, tag) }.getOrElse {
                Log.w(TAG, "Couldn't read the $tag words", it)
                emptyMap()
            }
            // Already in this language: the translations, and each language's own name (Settings › Language).
            val shown = HashSet(words.values).apply { Languages.forEach { add(it.name) } }
            current.value = Table(tag, Locale.forLanguageTag(tag), words, shown)
            Log.i(TAG, "$tag: ${words.size} strings in ${android.os.SystemClock.elapsedRealtime() - t0} ms")
        }
        synchronized(missing) { missing.clear(); joined.clear(); cut.clear() }
    }

    private fun read(ctx: Context, tag: String): Map<String, String> =
        ctx.assets.open("i18n/$tag.json").use { s ->
            JsonReader(s.bufferedReader(Charsets.UTF_8)).use { r ->
                val m = HashMap<String, String>(4096)
                r.beginObject()
                while (r.hasNext()) {
                    val k = r.nextName()
                    if (r.peek() == JsonToken.STRING) r.nextString().takeIf { it.isNotEmpty() }?.let { m[k] = it } else r.skipValue()
                }
                r.endObject()
                m
            }
        }

    /** [s] in Prism TV's language, or [s] itself when there's no translation (or it's already translated). */
    fun tr(s: String): String {
        val t = current.value
        if (t.words.isEmpty() || s.isEmpty()) return s
        t.words[s]?.let { return it }
        if (s in t.shown) return s
        // "Above Dock · All Apps", "PRISM WALLPAPERS · IN SHUFFLE", "Continue Watching · Netflix": each part on
        // its own (a part that's a name stays as it is).
        if (s.contains(" · ")) {
            val parts = s.split(" · ")
            if (parts.any { it in t.words }) return parts.joinToString(" · ") { t.words[it] ?: it }
        }
        noteMissing(s)
        return s
    }

    /**
     * [s] where the same English means something else elsewhere: Clear the colour (see-through) and Clear the
     * button (remove). The files list these as "context::English".
     */
    fun tr(context: String, s: String): String {
        val t = current.value
        if (t.words.isEmpty()) return s
        return t.words["$context::$s"] ?: tr(s)
    }

    /**
     * A sentence with parts filled in, in Prism TV's language: [template] is the English, with String.format's
     * %s, %d, %.1f (or %1$s, %2$s… where a language puts the parts in another order).
     */
    fun f(template: String, vararg args: Any?): String {
        val t = current.value
        val pattern = if (t.words.isEmpty()) template else t.words[template] ?: template.also { noteMissing(it) }
        val out = runCatching { String.format(t.locale, pattern, *args) }
            .getOrElse { runCatching { String.format(Locale.ROOT, template, *args) }.getOrDefault(template) }
        if (t.words.isNotEmpty()) remember(out)
        return out
    }

    // ------------------------------------------------------------------ what's still English (for testers)

    private val missing = LinkedHashSet<String>()

    /** Recently made sentences ([f]), so drawing them doesn't count them as missing. */
    private val made = object : LinkedHashMap<String, Unit>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Unit>?) = size > 256
    }

    private fun remember(s: String) = synchronized(made) { made[s] = Unit }

    private fun hasWords(s: String) = s.count { it.isLetter() } >= 2

    /** Drawn text that's translated sentences joined together ("…" + " " + "…"), so not missing. */
    private val joined = HashSet<String>()

    private fun noteMissing(s: String) {
        if (!hasWords(s)) return
        if (synchronized(made) { made.containsKey(s) || s.split(" · ").any { it in made } }) return
        synchronized(missing) {
            if (s in missing || s in joined) return
            val words = current.value.words
            if (words.any { (k, v) -> v != k && v.length >= 12 && s.contains(v) }) {
                if (joined.size < 500) joined.add(s)
            } else if (missing.size < 500) missing.add(s)
        }
    }

    /**
     * On once a tester has picked a language through dumpsys: PText then says which text was cut short. Off
     * otherwise, because listening for a text's layout makes Compose draw it the slower way.
     */
    @Volatile var watching = false

    /** Text that ended in "…" because it didn't fit. */
    private val cut = LinkedHashSet<String>()

    fun noteCut(s: String) = synchronized(missing) { if (cut.size < 500) cut.add(s) }

    /**
     * `adb shell dumpsys activity com.prismtv.launcher/.MainActivity i18n [tag|auto]`: the language, the
     * English text drawn since it was chosen that has no translation yet (app names and titles show up too),
     * and the text that was cut short.
     */
    fun report(): List<String> {
        val t = current.value
        val head = "language ${t.tag} (${nameOf(t.tag)}), ${t.words.size} strings; chosen: ${app?.let { choice(it) }?.ifEmpty { "Automatic" } ?: "?"}; TV: ${systemTag()}"
        val (miss, short) = synchronized(missing) { missing.toList() to cut.toList() }
        fun lines(l: List<String>) = l.map { "  " + it.replace("\n", "\\n") }
        return listOf(head, "drawn without a translation: ${miss.size}") + lines(miss) + "cut short: ${short.size}" + lines(short)
    }
}
