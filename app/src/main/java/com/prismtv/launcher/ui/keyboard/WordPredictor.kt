package com.prismtv.launcher.ui.keyboard

import android.content.Context
import kotlin.math.ln

/**
 * Suggestions and auto-correction for Prism Keyboard, one per language, from a bundled list of the 56,000
 * (English) or 60,000 most common words in frequency order (see tools/keyboard). On a TV the usual slip is
 * landing on the key next to the one you meant, so neighbouring-key mistakes are the cheapest corrections.
 *
 * Next-word predictions come from the most common two- and three-word phrases (en_next etc., see
 * tools/keyboard), with what you've typed after a word before ahead of them.
 *
 * Accents are hard work with a remote (hold the letter, then pick), so outside English they're matched
 * loosely: "ecole" completes and corrects to "école", "strasse" to "Straße", and "esta" offers "está".
 * Words keep the capital they're written with (German nouns: "haus" becomes "Haus").
 */
class WordPredictor internal constructor(val language: KeyboardLanguage, private val store: Store) {
    /** Where what you've taught the keyboard is kept (the "prism_keyboard" preferences; a map in tests). */
    interface Store {
        fun strings(key: String): Set<String>
        fun putStrings(key: String, value: Set<String>)
        fun string(key: String): String?
        fun putString(key: String, value: String)
    }

    private val english = language == KeyboardLanguage.English

    /** By rank (0 = most common): each word in lowercase, as written where that differs ("Haus"), quiet, firm capital. */
    private lateinit var words: Array<String>
    private lateinit var written: Array<String?>
    /** Known words that are never suggested. */
    private lateinit var quietByRank: BooleanArray
    /** A capital that's nearly always there, so a lowercase "haus" is corrected to it. */
    private lateinit var firmCapital: BooleanArray
    /**
     * Every word without its accents, alphabetical, with its rank alongside: flat arrays instead of a hash
     * map (a few MB less in memory), and look-ups are a binary search. English words have no accents, so
     * this is the list itself.
     */
    private lateinit var folded: Array<String>
    private lateinit var foldedRank: IntArray
    private val userWords = HashSet<String>()
    /** Context ("of", "i am") → likely next words, most likely first. */
    private val nextByContext = HashMap<String, Array<String>>(4_000)
    /** "previous\tnext" → times you typed it, most recently used last (capped). */
    private val learnedNext = LinkedHashMap<String, Int>(256, 0.75f, true)

    // English keeps the keys it always had, so nothing learnt before languages came along is lost.
    private val userWordsKey = if (english) "userWords" else "userWords_${language.tag}"
    private val learnedNextKey = if (english) "learnedNext" else "learnedNext_${language.tag}"

    /** Reads the word list and phrases (each a line of the bundled files). */
    internal fun load(wordLines: Sequence<String>, nextLines: Sequence<String>) {
        val list = ArrayList<String>(64_000)
        val shownList = ArrayList<String?>(64_000)
        val quietList = ArrayList<Boolean>(64_000)
        val firmList = ArrayList<Boolean>(64_000)
        wordLines.forEach { raw ->
            if (raw.isBlank()) return@forEach
            var w = raw
            val q = w.startsWith("!")
            if (q) w = w.substring(1)
            // ~: a capital that isn't certain ("Leben", also the verb "leben"), offered but never forced.
            val unsure = w.startsWith("~")
            if (unsure) w = w.substring(1)
            val low = w.lowercase()
            list += low
            shownList += if (low == w) null else w
            quietList += q
            firmList += !unsure && low != w
        }
        words = list.toTypedArray()
        written = shownList.toTypedArray()
        quietByRank = BooleanArray(list.size) { quietList[it] }
        firmCapital = BooleanArray(list.size) { firmList[it] }
        val keys = Array(list.size) { fold(list[it]) }
        val order = list.indices.sortedWith(compareBy<Int> { keys[it] }.thenBy { it })
        folded = Array(order.size) { keys[order[it]] }
        foldedRank = IntArray(order.size) { order[it] }
        userWords += store.strings(userWordsKey)
        nextLines.forEach { line ->
            val tab = line.indexOf('\t')
            if (tab > 0) nextByContext[line.substring(0, tab)] = line.substring(tab + 1).split(' ').toTypedArray()
        }
        store.string(learnedNextKey)?.lineSequence()?.forEach { line ->
            val parts = line.split('\t')
            if (parts.size == 3) parts[2].toIntOrNull()?.let { learnedNext[parts[0] + "\t" + parts[1]] = it }
        }
    }

    /** First index in [folded] at or after [key]. */
    private fun lowerBound(key: String): Int {
        val i = folded.binarySearch(key)
        if (i < 0) return -i - 1
        var j = i
        while (j > 0 && folded[j - 1] == key) j--
        return j
    }

    /** Frequency rank of [w] (lowercase), or -1 if it isn't in the list. */
    private fun rankOf(w: String): Int {
        val f = fold(w)
        var i = lowerBound(f)
        while (i < folded.size && folded[i] == f) {
            val r = foldedRank[i] // ascending within a key
            if (words[r] == w) return r
            i++
        }
        return -1
    }

    /** The word at rank [r] as it's written. */
    private fun shown(r: Int): String = written[r] ?: words[r]

    /**
     * What usually follows [prev1] (with [prev2] before it, if any), best first: what you've typed after
     * it before, then common three-word phrases, then two-word ones.
     */
    @Synchronized
    fun nextWords(prev2: String?, prev1: String, n: Int): List<String> {
        val p1 = prev1.lowercase()
        val out = ArrayList<String>(n)
        fun add(w: String) {
            if (out.size < n && out.none { it.equals(w, ignoreCase = true) }) out += w
        }
        val phrase: List<String> = prev2?.let { nextByContext[it.lowercase() + " " + p1]?.asList() }.orEmpty()
        val pair: List<String> = nextByContext[p1]?.asList().orEmpty()
        // Learnt words are kept lowercase: written as the phrase lists write them where they can (York).
        val spelt = (phrase + pair).associateBy { it.lowercase() }
        learnedNext.entries.filter { it.key.startsWith(p1 + "\t") }.sortedByDescending { it.value }
            .forEach { e -> e.key.substringAfter('\t').let { add(spelt[it] ?: shownNext(it)) } }
        phrase.forEach(::add)
        pair.forEach(::add)
        return out
    }

    /** Remembers that you typed [word] after [prev], so it's offered there next time. */
    @Synchronized
    fun learnNext(prev: String, word: String) {
        val a = prev.lowercase()
        val b = word.lowercase()
        if (a.isEmpty() || b.isEmpty() || a.length > 30 || b.length > 30) return
        if (!(a.all { it.isLetter() || it == '\'' } && b.all { it.isLetter() || it == '\'' })) return
        val key = a + "\t" + b
        learnedNext[key] = (learnedNext[key] ?: 0) + 1
        while (learnedNext.size > MaxLearnedNext) learnedNext.remove(learnedNext.keys.first())
        store.putString(learnedNextKey, learnedNext.entries.joinToString("\n") { it.key + "\t" + it.value })
    }

    /** A learnt word as it's written ("I", "I'm", "Haus"; otherwise lowercase, cased later to fit). */
    private fun shownNext(w: String): String = when {
        english -> if (w == "i" || w.startsWith("i'")) "I" + w.substring(1) else w
        else -> rankOf(w).let { if (it >= 0) shown(it) else w }
    }

    fun isWord(word: String): Boolean {
        val w = word.lowercase()
        return rankOf(w) >= 0 || w in userWords || w.all { it.isDigit() }
    }

    /** Remembers a word the user kept as typed, so it's never corrected again. */
    fun learn(word: String) {
        val w = word.lowercase()
        if (w.length < 2 || w.length > 30 || w in userWords) return
        // Known words needn't be learnt, unless auto-correct would change them (commonSlip, a capital).
        if (isWord(w) && autoCorrection(w) == null) return
        userWords += w
        store.putStrings(userWordsKey, HashSet(userWords))
    }

    private fun score(r: Int): Double = ln((if (r < 0) 200_000 else r) + 10.0)

    /**
     * True if [cand] keeps every accent typed in [typed]: an accent was chosen on purpose, so "é" never
     * matches a plain "e" (while a plain letter matches any of its accents).
     */
    private fun keepsAccents(typed: String, cand: String): Boolean =
        typed.all { it.code < 128 || it in cand }

    /** Most common words starting with [prefix] (not the prefix itself), as they're written. */
    fun complete(prefix: String, n: Int): List<String> {
        val p = prefix.lowercase()
        if (p.isEmpty()) return emptyList()
        val fp = fold(p)
        var lo = lowerBound(fp)
        val found = ArrayList<Pair<String, Int>>()
        while (lo < folded.size && folded[lo].startsWith(fp)) {
            val r = foldedRank[lo]
            val w = words[r]
            if (w != p && !quietByRank[r] && (english || keepsAccents(p, w))) found += shown(r) to r
            lo++
        }
        userWords.filter { fold(it).startsWith(fp) && it != p && (english || keepsAccents(p, it)) }.forEach { found += it to 150_000 }
        found.sortBy { it.second }
        // A rare spelling of a word already offered (nào after não) is a misspelling, not another word.
        val seen = HashSet<String>()
        return found.filter { (w, r) -> seen.add(fold(w.lowercase())) || r < 20_000 }.take(n).map { it.first }
    }

    /**
     * Likely intended words for [typed], best first, as they're written: one slip away (a neighbouring key,
     * two keys swapped, a doubled or a missed letter), weighted by how common each candidate is. Outside
     * English the same word with its accents ("ecole" → "école") comes first.
     */
    fun corrections(typed: String, n: Int): List<String> {
        val w = typed.lowercase()
        if (w.length < 2) return emptyList()
        // English: an accent was chosen on purpose: "café" shouldn't offer "caf" (the é dropped as a slip).
        if (english && w.any { it.code > 127 }) return emptyList()
        contraction(w)?.let { return listOf(it) }
        return correctionRanks(w, n).map { shown(it) }
    }

    /** [corrections] as ranks; [w] is lowercase. */
    private fun correctionRanks(w: String, n: Int): List<Int> {
        if (w.length < 2) return emptyList()
        val best = HashMap<Int, Double>()
        fun offer(key: String, cost: Double) {
            var i = lowerBound(key)
            while (i < folded.size && folded[i] == key) {
                val r = foldedRank[i++]
                if (quietByRank[r] || words[r] == w) continue
                // Losing an accent you typed costs as much as a slip.
                val s = score(r) + cost + if (english || keepsAccents(w, words[r])) 0.0 else 1.5
                if (s < (best[r] ?: Double.MAX_VALUE)) best[r] = s
            }
        }
        val f = fold(w)
        // The accents left out (ecole → école, strasse → Straße, ano → año): ahead of any slip, as the
        // letters are all there ("ano" is año, not "no" with an extra letter).
        if (!english) offer(f, -50.0)
        for (i in 0..f.length) {
            val a = f.substring(0, i)
            val b = f.substring(i)
            if (b.isNotEmpty()) {
                // An extra letter (often a doubled press).
                offer(a + b.substring(1), if (i > 0 && f[i - 1] == b[0]) 0.7 else 1.4)
                for (ch in 'a'..'z') {
                    if (ch == b[0]) continue
                    offer(a + ch + b.substring(1), if (near(b[0], ch)) 0.6 else 2.2)
                }
            }
            if (b.length > 1) offer(a + b[1] + b[0] + b.substring(2), 1.0)
            // A missed letter.
            for (ch in 'a'..'z') offer(a + ch + b, 1.3)
        }
        return best.entries.sortedBy { it.value }.take(n).map { it.key }
    }

    /**
     * The correction auto-correct would make for [typed], or null. Only for words it doesn't know (or
     * barely knows, see [commonSlip]), and only when the fix is clearly likely (a common word one slip away,
     * or the same word with its accents). A known word only ever gets its usual capital (haus → Haus).
     */
    fun autoCorrection(typed: String): String? {
        val w = typed.lowercase()
        if (english && w == "i") return "I"
        if (w.length < 2 || w.any { !it.isLetter() && it != '\'' }) return null
        // English: an accent was chosen on purpose (café, naïve), never "corrected" away.
        if (english && w.any { it.code > 127 }) return null
        if (w in userWords) return null
        val r = rankOf(w)
        if (r >= 0) {
            if (english) return commonSlip(w)
            return if (firmCapital[r] && typed == w) shown(r) else null
        }
        contraction(w)?.let { return it }
        val c = correctionRanks(w, 1).firstOrNull() ?: return null
        // A common word one slip away, or (outside English) the very word with its accents put back.
        val sameWord = !english && fold(words[c]) == fold(w)
        return shown(c).takeIf { c < (if (sameWord) words.size else 30_000) }
    }

    /** Words written without their apostrophe ("dont", "cest"), as iOS fixes them. */
    private fun contraction(w: String): String? = when (language) {
        KeyboardLanguage.English -> Contractions[w]
        KeyboardLanguage.French -> FrenchContractions[w]
        else -> null
    }

    /**
     * The English word list comes from scanned books, so it also holds misreadings and abbreviations such
     * as "rhe", "tou" and "yoy". A rare three-letter word like that, one neighbouring key from one of the
     * hundred commonest words, is almost always that word mistyped ("rhe" → "the"). Words you've kept
     * as typed are never changed.
     */
    private fun commonSlip(w: String): String? {
        if (!english || w.length != 3 || w in userWords || rankOf(w) < RareRank) return null
        var best: String? = null
        var bestRank = CommonRank
        for (i in w.indices) {
            for (ch in 'a'..'z') {
                if (ch == w[i] || !near(w[i], ch)) continue
                val c = w.substring(0, i) + ch + w.substring(i + 1)
                val r = rankOf(c)
                if (r in 0 until bestRank && !quietByRank[r]) {
                    best = c
                    bestRank = r
                }
            }
        }
        return best
    }

    /** Keys touching each other on this language's letter layout (same row, or the row above / below). */
    private fun near(a: Char, b: Char): Boolean = if (english) neighbours(a, b) else keyNeighbours(language.rows, a, b)

    companion object {
        /** See [commonSlip]: rarer than this, and one slip from a word commoner than [CommonRank]. */
        private const val RareRank = 30_000
        private const val CommonRank = 100

        /** Phrases learnt from your typing, at most (the least recently used go first). */
        private const val MaxLearnedNext = 1_500

        private val instances = java.util.concurrent.ConcurrentHashMap<KeyboardLanguage, WordPredictor>()

        /** Loads [language]'s word list the first time (about 100–250 ms); call off the main thread. */
        fun get(context: Context, language: KeyboardLanguage = KeyboardLayout.language): WordPredictor =
            instances[language] ?: synchronized(this) {
                instances[language] ?: Predictors.load(context, language).also { instances[language] = it }
            }

        fun peek(language: KeyboardLanguage = KeyboardLayout.language): WordPredictor? = instances[language]

        /** Frees the word lists of languages no longer chosen (a few MB each). */
        fun keepOnly(languages: Collection<KeyboardLanguage>) {
            instances.keys.retainAll(languages.toSet() + KeyboardLanguage.English)
        }

        /** For tests on the JVM: a predictor from the files' lines. */
        internal fun from(language: KeyboardLanguage, store: Store, words: Sequence<String>, next: Sequence<String>) =
            WordPredictor(language, store).also { it.load(words, next) }

        /** The word without accents, as words are matched outside English (é → e, ß → ss, œ → oe). */
        fun fold(w: String): String {
            if (w.all { it.code < 128 }) return w
            val sb = StringBuilder(w.length + 2)
            for (c in w) when (c) {
                'ß' -> sb.append("ss")
                'æ' -> sb.append("ae")
                'œ' -> sb.append("oe")
                else -> if (c.code < 128) sb.append(c) else {
                    val d = java.text.Normalizer.normalize(c.toString(), java.text.Normalizer.Form.NFD)
                    d.forEach { x -> if (Character.getType(x) != Character.NON_SPACING_MARK.toInt()) sb.append(x) }
                }
            }
            return sb.toString()
        }

        /** Apostrophe-less contractions, as iOS fixes them. */
        private val Contractions = mapOf(
            "im" to "I'm", "ive" to "I've", "id" to "I'd", "ill" to "I'll",
            "dont" to "don't", "cant" to "can't", "wont" to "won't", "didnt" to "didn't", "doesnt" to "doesn't",
            "isnt" to "isn't", "wasnt" to "wasn't", "arent" to "aren't", "werent" to "weren't", "havent" to "haven't",
            "hasnt" to "hasn't", "hadnt" to "hadn't", "wouldnt" to "wouldn't", "couldnt" to "couldn't",
            "shouldnt" to "shouldn't", "thats" to "that's", "whats" to "what's", "youre" to "you're",
            "theyre" to "they're", "youve" to "you've", "youll" to "you'll", "theyve" to "they've",
            "theyll" to "they'll", "theres" to "there's", "heres" to "here's", "wheres" to "where's",
            "hes" to "he's", "shes" to "she's", "weve" to "we've", "aint" to "ain't", "yall" to "y'all",
        ).filterKeys { it != "id" && it != "ill" }

        /** French elisions typed without their apostrophe (tools/keyboard drops these from the word list). */
        private val FrenchContractions = mapOf(
            "cest" to "c'est", "jai" to "j'ai", "quil" to "qu'il", "quils" to "qu'ils", "quelle" to "qu'elle",
            "nest" to "n'est", "jaime" to "j'aime", "jetais" to "j'étais", "cetait" to "c'était",
            "quon" to "qu'on", "jusqua" to "jusqu'à", "daccord" to "d'accord", "aujourdhui" to "aujourd'hui",
            "quelquun" to "quelqu'un", "jarrive" to "j'arrive", "jespere" to "j'espère",
        ).filterKeys { it != "quelle" }

        private val Rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")

        /** Keys touching each other on the English keyboard (same row, or the row above / below). */
        fun neighbours(a: Char, b: Char): Boolean {
            val ra = Rows.indexOfFirst { a in it }
            val rb = Rows.indexOfFirst { b in it }
            if (ra < 0 || rb < 0 || kotlin.math.abs(ra - rb) > 1) return false
            // Row starts are offset by about half a key each row down.
            val xa = Rows[ra].indexOf(a) + ra * 0.5f
            val xb = Rows[rb].indexOf(b) + rb * 0.5f
            return kotlin.math.abs(xa - xb) <= 1.01f
        }

        /**
         * The same on another layout, from where its keys really sit (as [KeyboardLayout] draws them): rows of
         * ten or more fill the width, shorter ones are centred, and the bottom row starts after shift.
         */
        internal fun keyNeighbours(rows: List<String>, a: Char, b: Char): Boolean {
            val ra = rows.indexOfFirst { a in it }
            val rb = rows.indexOfFirst { b in it }
            if (ra < 0 || rb < 0 || kotlin.math.abs(ra - rb) > 1) return false
            fun x(r: Int, c: Char): Float {
                val row = rows[r]
                val i = row.indexOf(c)
                return when {
                    r == rows.size - 1 -> 1.5f + i + 0.5f
                    row.length >= 10 -> (i + 0.5f) * 10f / row.length
                    else -> (10 - row.length) / 2f + i + 0.5f
                }
            }
            return kotlin.math.abs(x(ra, a) - x(rb, b)) <= 1.01f
        }
    }
}
