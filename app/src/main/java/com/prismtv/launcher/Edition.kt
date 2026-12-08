package com.prismtv.launcher

/**
 * What differs in the Google Play edition (BuildConfig.PLAY) besides features: its wording. Google Play's
 * intellectual-property rules make Apple's names (Apple TV, tvOS, Liquid Glass) a review risk, so the Play
 * edition says them its own way. The GitHub edition keeps the original words.
 */
object Edition {
    const val PrivacyPolicyUrl = "https://delosdinh.github.io/Prism-TV-Launcher-Releases/privacy-policy.html"

    private val PlayWords = listOf(
        ", like tvOS 26." to ".",
        ", like tvOS." to ".",
        ", as on Apple TV." to ".",
        " (tvOS)" to "",
        "Apple TV Aerials" to "Aerials",
        // At the start of a sentence ("Apple TV aerials play…", "Apple TV aerials, Prism's own scenes…").
        "Apple TV aerials play" to "Aerials play",
        "Apple TV aerials, " to "Aerials, ",
        "Apple TV aerials" to "aerials",
        "Liquid Glass" to "Prism Glass",
        "tvOS" to "TV",
    )

    /** [s] as the Play edition shows it. */
    fun text(s: String): String = if (BuildConfig.PLAY) playText(s) else s

    /** [s] in the Play edition's words, whichever edition this is (the translations test checks every one has a translation). */
    internal fun playText(s: String): String {
        var t = s
        for ((from, to) in PlayWords) if (t.contains(from)) t = t.replace(from, to)
        return t
    }

    /** A "type this command" dialog's intro: the Play edition has no Do It for Me (no Shizuku, root or adb). */
    fun shellIntro(s: String): String = if (BuildConfig.PLAY) playShellIntro(s) else s

    internal fun playShellIntro(s: String): String = s
        .replace("select Do It for Me, or type", "type")
        .replace("Select Do It for Me, or type", "Type")
        .replace("Select Ask Android or Do It for Me, or type", "Select Ask Android, or type")
}
