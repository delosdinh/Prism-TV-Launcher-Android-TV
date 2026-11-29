package com.prismtv.launcher.ui.keyboard

import com.prismtv.launcher.R

/**
 * Prism Keyboard's languages (Settings › Keyboard › Languages; all but English are Prism Pro). Each has its
 * own word list and phrases (res/raw/<tag>_words / _next, see tools/keyboard) and the letter layout people
 * know from that country's keyboards, as iOS has them: Spanish ñ, Portuguese ç, French AZERTY, German QWERTZ.
 */
enum class KeyboardLanguage(
    val tag: String,
    /** In its own language, as on the space bar and in Settings. */
    val label: String,
    /** The letter rows, top to bottom (the bottom one sits between shift and delete). */
    val rows: List<String>,
    /** Held letters offer these accents first (é before è in Spanish, à first in French). */
    val accentsFirst: String,
    internal val wordsRes: Int,
    internal val nextRes: Int,
) {
    English("en", "English", listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"), "", R.raw.en_words, R.raw.en_next),
    Spanish("es", "Español", listOf("qwertyuiop", "asdfghjklñ", "zxcvbnm"), "áéíóúüñ", R.raw.es_words, R.raw.es_next),
    French("fr", "Français", listOf("azertyuiop", "qsdfghjklm", "wxcvbn'"), "àâæçéèêëîïôœùûüÿ", R.raw.fr_words, R.raw.fr_next),
    German("de", "Deutsch", listOf("qwertzuiopü", "asdfghjklöä", "yxcvbnm"), "äöüß", R.raw.de_words, R.raw.de_next),
    Portuguese("pt", "Português", listOf("qwertyuiop", "asdfghjklç", "zxcvbnm"), "ãáàâçéêíóôõú", R.raw.pt_words, R.raw.pt_next);

    /** Two letters for a narrow key (the ABC grid's globe). */
    val short: String get() = tag.uppercase()

    companion object {
        fun of(tag: String?): KeyboardLanguage? = entries.firstOrNull { it.tag.equals(tag, ignoreCase = true) }

        /**
         * The saved choice ("es,en"), in order; nothing saved yet → the language Prism (or the TV) is in, with
         * English after it, or just English. Unknown tags are skipped, and there's always at least one.
         */
        fun parse(saved: String, uiTag: String): List<KeyboardLanguage> {
            val chosen = saved.split(',').mapNotNull { of(it.trim()) }.distinct()
            if (chosen.isNotEmpty()) return chosen
            val ui = of(uiTag.substringBefore('-').substringBefore('_'))
            return if (ui == null || ui == English) listOf(English) else listOf(ui, English)
        }

        fun encode(list: List<KeyboardLanguage>): String = list.joinToString(",") { it.tag }
    }
}
