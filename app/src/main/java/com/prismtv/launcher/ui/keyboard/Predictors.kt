package com.prismtv.launcher.ui.keyboard

import android.content.Context
import android.os.Handler
import android.os.Looper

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
            runCatching { WordPredictor.get(app, language) }
            main.post(ready)
        }.apply { name = "PrismWords-${language.tag}" }.start()
    }
}
