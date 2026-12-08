package com.prismtv.launcher.ui.keyboard

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.EmojiFoodBeverage
import androidx.compose.material.icons.rounded.EmojiNature
import androidx.compose.material.icons.rounded.EmojiObjects
import androidx.compose.material.icons.rounded.EmojiPeople
import androidx.compose.material.icons.rounded.EmojiSymbols
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector

enum class KeyKind { Char, Shift, Delete, Clear, Layer, Space, Done, Emoji, Mic, EmojiCategory, Globe }

/** A key: [units] wide (10 per row); [target] is the layer (Layer) or category (EmojiCategory). */
data class Key(val label: String, val kind: KeyKind = KeyKind.Char, val units: Float = 1f, val target: Int = 0)

/** iOS-style layouts: letters, numbers, symbols and the emoji bar. Widths are in key units (10 per row). */
object KeyboardLayout {
    const val Letters = 0
    const val Numbers = 1
    const val Symbols = 2
    const val Emoji = 3

    private fun chars(s: String) = s.map { Key(it.toString()) }

    /**
     * 123 · emoji · space · mic · clear · return. Clear empties the field (Delete straight after puts it back).
     * With more than one language, a globe after 123 switches between them (the space bar a key narrower).
     */
    private fun bottom(switchLabel: String, switchTarget: Int, globe: Boolean) = listOfNotNull(
        Key(switchLabel, KeyKind.Layer, 1.25f, target = switchTarget),
        if (globe) Key("globe", KeyKind.Globe, 1f) else null,
        Key("emoji", KeyKind.Emoji, 1f),
        Key("space", KeyKind.Space, if (globe) 3f else 4f),
        Key("mic", KeyKind.Mic, 1f),
        Key("clear", KeyKind.Clear, 1f),
        Key("return", KeyKind.Done, 1.75f),
    )

    /** A row of letters: up to ten a key wide, more (German's eleven) sharing the width. */
    private fun letters(s: String) = if (s.length > 10) s.map { Key(it.toString(), units = 10f / s.length) } else chars(s)

    /** The language's letters (QWERTY, AZERTY, QWERTZ, with ñ or ç), as iOS lays them out. */
    private fun letterRows(lang: KeyboardLanguage, globe: Boolean): List<List<Key>> = listOf(
        letters(lang.rows[0]),
        letters(lang.rows[1]),
        listOf(Key("shift", KeyKind.Shift, 1.5f)) + chars(lang.rows[2]) + Key("delete", KeyKind.Delete, 1.5f),
        bottom("123", Numbers, globe),
    )
    private fun numberRows(globe: Boolean): List<List<Key>> = listOf(
        chars("1234567890"),
        chars("-/:;()$&@\""),
        listOf(Key("#+=", KeyKind.Layer, 1.5f, target = Symbols)) + ".,?!'".map { Key(it.toString(), units = 1.4f) } + Key("delete", KeyKind.Delete, 1.5f),
        bottom("ABC", Letters, globe),
    )
    private fun symbolRows(globe: Boolean): List<List<Key>> = listOf(
        chars("[]{}#%^*+="),
        chars("_\\|~<>€£¥•"),
        listOf(Key("123", KeyKind.Layer, 1.5f, target = Numbers)) + ".,?!'".map { Key(it.toString(), units = 1.4f) } + Key("delete", KeyKind.Delete, 1.5f),
        bottom("ABC", Letters, globe),
    )

    /** The emoji keyboard's bottom bar: ABC, the categories, delete. */
    val emojiBar: List<Key> = listOf(Key("ABC", KeyKind.Layer, 1f, target = Letters)) +
        EmojiData.categories.indices.map { Key("cat", KeyKind.EmojiCategory, 1f, target = it) } +
        Key("delete", KeyKind.Delete, 1f)

    /**
     * Settings › Keyboard › Keyboard Layout: the tvOS-style ABC grid (with its own 123 and #+= grids)
     * instead of QWERTY; emoji is shared. Set from the saved setting wherever a keyboard opens.
     */
    var alphabetical by mutableStateOf(false)

    /**
     * Settings › Keyboard › Languages, in order (only English without Prism Pro), and the one typing now.
     * Set wherever a keyboard opens ([KeyboardController.useLanguages]); the globe key moves along the list.
     */
    var languages by mutableStateOf(listOf(KeyboardLanguage.English))
    var language by mutableStateOf(KeyboardLanguage.English)

    /** More than one language: the globe key shows. */
    val globe: Boolean get() = languages.size > 1

    private const val GridUnits = 10f / 6f
    private fun grid(s: String) = s.map { Key(it.toString(), units = GridUnits) }

    /**
     * ABC, laid out like tvOS: a row of switches on top (abc · 123 · #+= · emoji · mic · return, with the
     * current one lit; abc again toggles capitals), then the characters six across in reading order, and
     * space · delete · clear after the last two. Each switch sits over a column of the grid.
     */
    private fun gridTop(current: Int) = listOf(
        if (current == Letters) Key("abc", KeyKind.Shift, GridUnits) else Key("abc", KeyKind.Layer, GridUnits, target = Letters),
        Key("123", KeyKind.Layer, GridUnits, target = Numbers),
        Key("#+=", KeyKind.Layer, GridUnits, target = Symbols),
        Key("emoji", KeyKind.Emoji, GridUnits),
        Key("mic", KeyKind.Mic, GridUnits),
        Key("return", KeyKind.Done, GridUnits),
    )

    /**
     * Six across, then the last two characters with space, delete and clear (with more than one language,
     * the globe takes half of the space bar). Every language has the same a to z here, so the grid never
     * changes shape: accents are a hold away, and typing without them is corrected (ecole → école).
     */
    private fun gridRows(current: Int, chars: String, globe: Boolean): List<List<Key>> {
        val full = chars.length - 2
        return listOf(gridTop(current)) +
            (0 until full step 6).map { grid(chars.substring(it, it + 6)) } +
            listOf(
                grid(chars.substring(full)) + listOfNotNull(
                    Key("space", KeyKind.Space, if (globe) GridUnits else GridUnits * 2),
                    if (globe) Key("globe", KeyKind.Globe, GridUnits) else null,
                    Key("delete", KeyKind.Delete, GridUnits),
                    Key("clear", KeyKind.Clear, GridUnits),
                ),
            )
    }

    /** Every layout made so far, by layer, ABC or not, globe or not and language (made once each). */
    private val made = arrayOfNulls<List<List<Key>>>(4 * 2 * 2 * KeyboardLanguage.entries.size)

    /** The row of switches on the ABC grid (row 0 of every layer but emoji). */
    fun isSwitchRow(layer: Int, row: Int): Boolean = alphabetical && layer != Emoji && row == 0

    fun of(layer: Int): List<List<Key>> {
        val abc = alphabetical
        val g = globe
        // Numbers and symbols are the same in every language.
        val lang = if (layer == Letters && !abc) language else KeyboardLanguage.English
        val i = ((lang.ordinal * 2 + (if (g) 1 else 0)) * 2 + (if (abc) 1 else 0)) * 4 + layer.coerceIn(0, 3)
        return made[i] ?: when (layer) {
            Numbers -> if (abc) gridRows(Numbers, "1234567890.,?!'\"-/@#$%&*:;", g) else numberRows(g)
            Symbols -> if (abc) gridRows(Symbols, "()[]{}<>+=_~\\|^`¿¡€£¥¢°§…•", g) else symbolRows(g)
            Emoji -> listOf(emojiBar)
            else -> if (abc) gridRows(Letters, "abcdefghijklmnopqrstuvwxyz", g) else letterRows(lang, g)
        }.also { made[i] = it }
    }

    /** The most rows any layer has: the size the keyboard is drawn at. */
    fun rows(): Int = if (alphabetical) 6 else 4

    /** Where focus starts: g on QWERTY, a on ABC (as on tvOS). */
    fun startKey(): Pair<Int, Int> = if (alphabetical) 1 to 0 else 1 to 4

    /** Row starts in key units: QWERTY's nine-key second row is indented half a key, like iOS. */
    fun indent(layer: Int, row: Int): Float =
        if (layer == Letters && row == 1 && !alphabetical) ((10 - language.rows[1].length) / 2f).coerceAtLeast(0f) else 0f

    /** Horizontal centre (in units) of [col] in [row]. */
    fun centre(layer: Int, row: Int, col: Int): Float {
        val keys = of(layer)[row]
        var x = indent(layer, row)
        for (i in 0 until col.coerceAtMost(keys.size - 1)) x += keys[i].units
        return x + keys[col.coerceIn(0, keys.size - 1)].units / 2f
    }

    /** The key in [row] nearest to [x] units. */
    fun nearest(layer: Int, row: Int, x: Float): Int {
        val keys = of(layer)[row]
        return keys.indices.minByOrNull { kotlin.math.abs(centre(layer, row, it) - x) } ?: 0
    }
}

/**
 * What holding a key offers, as on iOS: accented letters (é, ü, ñ…) and punctuation relatives (… for .,
 * ¿ for ?, “ ” for ", currencies for $). The language typing now puts its own accents first (á before à in
 * Spanish, ã in Portuguese).
 */
object Accents {
    private val letters = mapOf(
        'a' to "à á â ä æ ã å ā", 'c' to "ç ć č", 'e' to "è é ê ë ē ė ę", 'i' to "î ï í ī į ì",
        'l' to "ł", 'n' to "ñ ń", 'o' to "ô ö ò ó œ ø ō õ", 's' to "ß ś š", 'u' to "û ü ù ú ū",
        'y' to "ÿ", 'z' to "ž ź ż",
    ).mapValues { it.value.split(' ') }
    private val marks = mapOf(
        "." to "…", "?" to "¿", "!" to "¡", "'" to "‘ ’ `", "\"" to "“ ” „ « »", "-" to "– — •",
        "$" to "€ £ ¥ ₩ ₽ ¢", "&" to "§", "0" to "°", "%" to "‰", "/" to "\\",
    ).mapValues { it.value.split(' ') }

    /** The variants for [label] (in capitals when [upper], except ß), or null when it has none. */
    fun of(label: String, upper: Boolean, language: KeyboardLanguage = KeyboardLayout.language): List<String>? {
        marks[label]?.let { return it }
        val c = label.singleOrNull()?.lowercaseChar() ?: return null
        val all = letters[c] ?: return null
        val first = language.accentsFirst
        val v = if (first.isEmpty()) all else all.sortedBy { a -> first.indexOf(a[0]).let { if (it < 0) Int.MAX_VALUE else it } }
        return if (upper) v.map { if (it == "ß") it else it.uppercase() } else v
    }
}

/** Emoji in the categories iOS uses (Unicode 11 and earlier, so they draw on every Android TV). */
object EmojiData {
    class Category(val name: String, val icon: ImageVector, val emoji: List<String>)

    private fun list(s: String) = s.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }

    val categories: List<Category> = listOf(
        Category("Frequently Used", Icons.Rounded.Schedule, emptyList()),
        Category("Smileys", Icons.Rounded.EmojiEmotions, list("""
            😀 😃 😄 😁 😆 😅 😂 🤣 😊 😇 🙂 🙃 😉 😌 😍 🥰 😘 😗 😙 😚 😋 😛 😝 😜 🤪 🤨 🧐 🤓 😎 🤩
            🥳 😏 😒 😞 😔 😟 😕 🙁 😣 😖 😫 😩 🥺 😢 😭 😤 😠 😡 🤬 🤯 😳 🥵 🥶 😱 😨 😰 😥 😓 🤗 🤔
            🤭 🤫 🤥 😶 😐 😑 😬 🙄 😯 😦 😧 😮 😲 😴 🤤 😪 😵 🤐 🥴 🤢 🤮 🤧 😷 🤒 🤕 🤑 🤠 😈 👿 👻
            💀 👽 🤖 💩 😺 😸 😹 😻 😼 😽 🙀 😿 😾
        """)),
        Category("People", Icons.Rounded.EmojiPeople, list("""
            👋 🤚 ✋ 🖖 👌 ✌️ 🤞 🤟 🤘 🤙 👈 👉 👆 👇 ☝️ 👍 👎 ✊ 👊 🤛 🤜 👏 🙌 👐 🤲 🤝 🙏 💪 👀 👂
            👃 🧠 👅 👄 💋 👶 🧒 👦 👧 🧑 👱 👨 🧔 👩 🧓 👴 👵 🙍 🙎 🙅 🙆 💁 🙋 🙇 🤦 🤷 👮 💂 👷 🤴
            👸 👳 👲 🧕 🤵 👰 🤰 🤱 👼 🎅 🤶 🦸 🦹 🧙 🧚 🧛 🧜 🧝 🧞 🧟 💆 💇 🚶 🏃 💃 🕺 👯 🧖 🧘 👪
        """)),
        Category("Animals & Nature", Icons.Rounded.EmojiNature, list("""
            🐶 🐱 🐭 🐹 🐰 🦊 🐻 🐼 🐨 🐯 🦁 🐮 🐷 🐸 🐵 🙈 🙉 🙊 🐔 🐧 🐦 🐤 🦆 🦅 🦉 🦇 🐺 🐗 🐴 🦄
            🐝 🐛 🦋 🐌 🐞 🐜 🐢 🐍 🦎 🦖 🦕 🐙 🦑 🦐 🦀 🐡 🐠 🐟 🐬 🐳 🐋 🦈 🐊 🐅 🐆 🦓 🦍 🐘 🦏 🦛
            🐪 🦒 🦘 🐄 🐎 🐖 🐑 🦙 🐐 🦌 🐕 🐈 🐓 🦃 🦚 🦜 🦢 🐇 🦝 🦔 🌵 🎄 🌲 🌳 🌴 🌱 🌿 🍀 🍁 🍄
            🌷 🌹 🌺 🌸 🌼 🌻 🌞 🌝 🌛 🌚 🌕 🌙 🌎 ⭐ 🌟 ✨ ⚡ 🔥 🌈 ☀️ ⛅ ☁️ ❄️ ⛄ 💧 🌊
        """)),
        Category("Food & Drink", Icons.Rounded.EmojiFoodBeverage, list("""
            🍏 🍎 🍐 🍊 🍋 🍌 🍉 🍇 🍓 🍈 🍒 🍑 🥭 🍍 🥥 🥝 🍅 🍆 🥑 🥦 🥬 🥒 🌽 🥕 🥔 🥐 🥯 🍞 🥖 🥨
            🧀 🥚 🍳 🥞 🥓 🥩 🍗 🍖 🌭 🍔 🍟 🍕 🥪 🥙 🌮 🌯 🥗 🥘 🍝 🍜 🍲 🍛 🍣 🍱 🥟 🍤 🍙 🍚 🍥 🥠
            🍢 🍡 🍧 🍨 🍦 🥧 🧁 🍰 🎂 🍮 🍭 🍬 🍫 🍿 🍩 🍪 🥜 🍯 🥛 ☕ 🍵 🥤 🍺 🍻 🥂 🍷 🥃 🍸 🍹 🍾
        """)),
        Category("Activity & Travel", Icons.Rounded.EmojiEvents, list("""
            ⚽ 🏀 🏈 ⚾ 🥎 🎾 🏐 🏉 🥏 🎱 🏓 🏸 🏒 🏏 ⛳ 🏹 🎣 🥊 🥋 🛹 ⛸ 🎿 🏂 🏄 🏊 🚴 🏆 🥇 🥈 🥉
            🏅 🎫 🎪 🎭 🎨 🎬 🎤 🎧 🎼 🎹 🥁 🎷 🎺 🎸 🎻 🎲 🧩 🎯 🎳 🎮 🚗 🚕 🚙 🚌 🏎 🚓 🚑 🚒 🚚 🚜
            🛴 🚲 🛵 🏍 🚨 ✈️ 🚀 🛸 🚁 ⛵ 🚤 🚢 ⚓ 🗽 🗼 🏰 🏯 🎡 🎢 🎠 ⛲ 🏖 🏝 🌋 🏔 🗻 🏕 🏠 🏡 🌃
        """)),
        Category("Objects", Icons.Rounded.EmojiObjects, list("""
            ⌚ 📱 💻 ⌨️ 🖥 🖨 🕹 💾 💿 📷 📸 📹 🎥 📞 📺 📻 🎙 ⏰ ⏳ 📡 🔋 🔌 💡 🔦 🕯 💸 💵 💰 💳 💎
            🔧 🔨 🛠 🔩 ⚙️ 🧲 🧨 🔪 🛡 🔮 💈 🔭 🔬 💊 💉 🧬 🧪 🌡 🧹 🧺 🧻 🚿 🛁 🧼 🔑 🚪 🛋 🛏 🧸 🖼
            🛍 🛒 🎁 🎈 🎀 🎊 🎉 ✉️ 📩 📦 📮 📜 📄 📊 📈 📉 📅 📋 📁 📰 📓 📚 📖 🔖 🔗 📎 📌 📍 ✂️ 📝
        """)),
        Category("Symbols", Icons.Rounded.EmojiSymbols, list("""
            ❤️ 🧡 💛 💚 💙 💜 🖤 💔 ❣️ 💕 💞 💓 💗 💖 💘 💝 ☮️ ☯️ ♈ ♉ ♊ ♋ ♌ ♍ ♎ ♏ ♐ ♑ ♒ ♓
            🆔 ⚛️ 🆚 💯 💢 ❌ ⭕ 🛑 ⛔ 🚫 ❗ ❓ ‼️ ⁉️ ⚠️ ♻️ ✅ ❎ 🌐 💤 🆗 🆙 🆒 🆕 🆓 🔟 ▶️ ⏸ ⏹ ⏺
            ⏭ ⏮ ⏩ ⏪ 🔀 🔁 🔂 🔄 🎵 🎶 ➕ ➖ ➗ ✖️ 💲 ™️ ©️ ®️ ✔️ ☑️ 🔘 🔴 🔵 ⚪ ⚫ 🔺 🔻 🔸 🔹 🔶
        """)),
    )
}
