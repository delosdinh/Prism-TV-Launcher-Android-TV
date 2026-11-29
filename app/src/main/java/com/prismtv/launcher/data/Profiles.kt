package com.prismtv.launcher.data

import android.content.Context
import java.security.MessageDigest

/**
 * A person using the TV: their name and picture, an optional passcode (needed to switch to them) and
 * the apps they can't see (tvOS 27's per-profile app blocking). Each keeps their own Home Screen layout.
 */
data class ProfileSpec(
    val id: String,
    val name: String,
    /** "preset:<n>" or "photo:<content uri>". */
    val avatar: String,
    /** Hash of the 4-digit passcode; empty = none. */
    val passcode: String = "",
    /** App ids hidden from this profile. */
    val blocked: Set<String> = emptySet(),
    /** Screen Time: minutes of apps a day (0 = no limit). */
    val limitMinutes: Int = 0,
    /** Screen Time: no apps between these hours ("21:00-07:00"; empty = no downtime). */
    val downtime: String = "",
    /**
     * Kids Home (Settings › Profiles › Kids Home): big tiles of the allowed apps, no sidebar or Settings and
     * a simpler Control Centre. Leaving it (switching profile, opening Settings) needs a grown-up's passcode.
     */
    val kids: Boolean = false,
    /**
     * Kids Home: the app ids it shows. An allow list rather than [blocked], so an app installed later stays
     * out of Kids Home until a grown-up allows it.
     */
    val allowed: Set<String> = emptySet(),
) {
    val locked: Boolean get() = passcode.isNotEmpty()
    val restricted: Boolean get() = kids || blocked.isNotEmpty() || timeLimited
    val timeLimited: Boolean get() = limitMinutes > 0 || downtime.isNotEmpty()

    /** This profile can't see the app [id] (a "package/activity" app id). */
    fun hides(id: String): Boolean = if (kids) id !in allowed else id in blocked

    /** This profile may open the package [pkg] (a remote button set to open an app checks this). */
    fun canOpen(pkg: String): Boolean =
        if (kids) allowed.any { it.substringBefore('/') == pkg } else blocked.none { it.substringBefore('/') == pkg }
}

object Profiles {
    /** The profile everyone starts with (the original single profile). */
    const val MainId = "main"

    fun hash(code: String): String =
        MessageDigest.getInstance("SHA-256").digest("prism-profile:$code".toByteArray())
            .joinToString("") { "%02x".format(it) }

    fun matches(p: ProfileSpec, code: String): Boolean = p.locked && p.passcode == hash(code)

    /** A grown-up's passcode: one set on a profile that isn't in Kids Home (a child's own passcode doesn't count). */
    fun grownUps(list: List<ProfileSpec>): List<ProfileSpec> = list.filter { !it.kids && it.locked }

    fun matchesGrownUp(list: List<ProfileSpec>, code: String): Boolean = grownUps(list).any { matches(it, code) }

    fun newId(): String = "p" + System.currentTimeMillis().toString(36)

    /**
     * One line per profile: id, name, avatar, passcode hash, blocked app ids, daily limit, downtime, Kids
     * Home ("kids" or empty), Kids Home's allowed app ids (tab-separated). Older versions read the first
     * seven and ignore the rest.
     */
    fun encode(list: List<ProfileSpec>): String = list.joinToString("\n") { p ->
        listOf(
            p.id, p.name, p.avatar, p.passcode, p.blocked.joinToString(","), p.limitMinutes.toString(), p.downtime,
            if (p.kids) "kids" else "", p.allowed.joinToString(","),
        ).joinToString("\t") { it.replace('\t', ' ').replace('\n', ' ') }
    }

    fun decode(raw: String?): List<ProfileSpec> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split('\n').mapNotNull { line ->
            val f = line.split('\t')
            if (f.size < 3 || f[0].isBlank()) return@mapNotNull null
            ProfileSpec(
                id = f[0],
                name = f[1],
                avatar = f[2].ifBlank { "preset:0" },
                passcode = f.getOrNull(3).orEmpty(),
                blocked = ids(f.getOrNull(4)),
                limitMinutes = f.getOrNull(5)?.toIntOrNull() ?: 0,
                downtime = f.getOrNull(6).orEmpty(),
                kids = f.getOrNull(7) == "kids",
                allowed = ids(f.getOrNull(8)),
            )
        }
    }

    private fun ids(raw: String?): Set<String> = raw.orEmpty().split(',').filter { it.isNotBlank() }.toSet()

    private var cachedRaw: String? = null
    private var cachedActive: String? = null
    private var cached: ProfileSpec? = null

    /**
     * The profile in use, read straight from Prism TV's saved settings: Power & Home Button checks it on
     * remote presses, and may run before (or without) Prism TV's screen. Null with a single profile.
     */
    @Synchronized fun active(ctx: Context): ProfileSpec? {
        val sp = ctx.getSharedPreferences("prism_prefs", Context.MODE_PRIVATE)
        val raw = sp.getString("profiles", null)
        val activeId = sp.getString("activeProfile", null).orEmpty()
        if (raw != cachedRaw || activeId != cachedActive) {
            val list = decode(raw)
            val id = activeId.ifEmpty { list.firstOrNull()?.id ?: MainId }
            cached = list.firstOrNull { it.id == id } ?: list.firstOrNull()
            cachedRaw = raw
            cachedActive = activeId
        }
        return cached
    }
}
