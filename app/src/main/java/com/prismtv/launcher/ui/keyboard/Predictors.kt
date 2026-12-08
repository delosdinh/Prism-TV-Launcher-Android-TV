package com.prismtv.launcher.ui.keyboard

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log

/** Loads a language's word lists from the app's resources, with what you've taught it in "prism_keyboard". */
internal object Predictors {
    fun load(context: Context, language: KeyboardLanguage): WordPredictor {
        val app = context.applicationContext
        val sp = app.getSharedPreferences("prism_keyboard", Context.MODE_PRIVATE)
        val store = object : WordPredictor.Store {
            override fun strings(key: String): Set<String> = sp.getStringSet(key, emptySet()).orEmpty()
            override fun putStrings(key: String, value: Set<String>) = sp.edit().putStringSet(key, value).apply()
            override fun string(key: String): String? = sp.getString(key, null)
            override fun putString(key: String, value: String) = sp.edit().putString(key, value).apply()
        }
        val res = app.resources
        return res.openRawResource(language.wordsRes).bufferedReader().use { words ->
            res.openRawResource(language.nextRes).bufferedReader().use { next ->
                WordPredictor.from(language, store, words.lineSequence(), next.lineSequence())
            }
        }
    }

    /**
     * Settings › Keyboard › Languages as saved ("es,en"), or before you've chosen, Prism's own language
     * (Settings › Language, when it's set) or the TV's, with English. Only English without Prism Pro.
     */
    fun chosen(context: Context, saved: String, pro: Boolean = com.prismtv.launcher.data.Pro.active(context)): List<KeyboardLanguage> {
        if (!pro) return listOf(KeyboardLanguage.English)
        val ui = context.getSharedPreferences("prism_language", Context.MODE_PRIVATE).getString("language", null)
            ?.takeIf { it.isNotBlank() } ?: java.util.Locale.getDefault().language
        return KeyboardLanguage.parse(saved, ui)
    }

    private val main = Handler(Looper.getMainLooper())

    /** Loads [language] off the main thread if it isn't yet, then runs [ready] on the main thread. */
    fun preload(context: Context, language: KeyboardLanguage, ready: () -> Unit) {
        if (WordPredictor.peek(language) != null) {
            ready()
            return
        }
        val app = context.applicationContext
        Thread {
            val t0 = SystemClock.elapsedRealtime()
            runCatching { WordPredictor.get(app, language) }
                .onFailure { Log.w("PrismWords", "Couldn't load ${language.tag}", it) }
            Log.i("PrismWords", "${language.tag} ready in ${SystemClock.elapsedRealtime() - t0} ms")
            main.post(ready)
        }.apply { name = "PrismWords-${language.tag}" }.start()
    }

    /**
     * `dumpsys activity com.prismtv.launcher/.MainActivity keyboard`: on this TV, how long each language's word
     * lists take to load, roughly how much memory they hold, and how long a word takes to correct and complete.
     * It loads copies of its own, so what the keyboard holds and what you've taught it are left as they are.
     */
    fun bench(context: Context): String = buildString {
        val rt = Runtime.getRuntime()
        for (l in KeyboardLanguage.entries) {
            System.gc()
            val before = rt.totalMemory() - rt.freeMemory()
            val t0 = SystemClock.elapsedRealtimeNanos()
            val p = load(context, l)
            val loaded = SystemClock.elapsedRealtimeNanos() - t0
            System.gc()
            val held = rt.totalMemory() - rt.freeMemory() - before
            val words = BenchWords.getValue(l)
            val t1 = SystemClock.elapsedRealtimeNanos()
            repeat(20) { for (w in words) { p.autoCorrection(w); p.complete(w, 3) } }
            val each = (SystemClock.elapsedRealtimeNanos() - t1) / (20.0 * words.size)
            appendLine("${l.tag}: load ${loaded / 1_000_000} ms, about ${"%.1f".format(held / 1e6)} MB, correct + complete ${"%.2f".format(each / 1e6)} ms a word")
        }
    }

    /** Slips, left-out accents and short prefixes (which have the most completions to rank). */
    private val BenchWords = mapOf(
        KeyboardLanguage.English to listOf("teh", "yoy", "helo", "dont", "wat", "pro", "the"),
        KeyboardLanguage.Spanish to listOf("tambien", "qiero", "ano", "telefono", "pro", "esta", "que"),
        KeyboardLanguage.French to listOf("ecole", "bonjoir", "cest", "tres", "pro", "etait", "je"),
        KeyboardLanguage.German to listOf("haus", "strasse", "fur", "madchen", "pro", "leben", "ich"),
        KeyboardLanguage.Portuguese to listOf("nao", "voce", "obrigafo", "coracao", "pro", "esta", "eu"),
    )
}
