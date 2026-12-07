package com.prismtv.launcher.aerial

import android.content.Context
import android.os.Build

/**
 * Whether this TV reaches Apple's aerial host over HTTPS. sylvan.apple.com chains to Apple's own root,
 * which Android's trust store lacks (the SHIELD logged "Trust anchor for certification path not found"),
 * so network_security_config now bundles that root for this host and HTTPS works. If HTTPS still fails,
 * the screensaver and the Home wallpaper retry over plain HTTP (allowed for that one host). Once a TLS
 * failure has been seen on this Android build, both start on HTTP straight away instead of failing first
 * every time; an OS update (new fingerprint) tries HTTPS again.
 */
internal object AerialNet {
    private const val PREFS = "prism_aerial_net"
    /** Bumped when Prism's own TLS setup for the host changes (v2: bundled Apple Root CA), so a TV that
     *  fell back to HTTP before tries HTTPS once more. */
    private const val KEY = "http_v2"
    @Volatile private var cached: Boolean? = null

    fun preferHttp(context: Context): Boolean = cached ?: run {
        val sp = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        (sp.getString(KEY, null) == Build.FINGERPRINT).also { cached = it }
    }

    /** [error] made the player fall back to HTTP; remember that only if it was a TLS failure. */
    fun fellBack(context: Context, error: Throwable?) {
        if (cached == true || !isTls(error)) return
        cached = true
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove("http").putString(KEY, Build.FINGERPRINT).apply()
        android.util.Log.i("PrismAerial", "HTTPS to the aerial host fails on this TV: using HTTP from now on")
    }

    /**
     * The network side of every aerial player and of the saved-aerials cache. Apple's host now answers
     * plain HTTP with a 302 to the same file over HTTPS; Media3 refuses a redirect that changes protocol
     * unless told to, so an HTTP stream failed with "redirect not followed" instead of playing.
     */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun dataSource(context: Context): androidx.media3.datasource.DataSource.Factory =
        androidx.media3.datasource.DefaultDataSource.Factory(
            context.applicationContext,
            androidx.media3.datasource.DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true),
        )

    private fun isTls(error: Throwable?): Boolean {
        var e = error
        var depth = 0
        while (e != null && depth++ < 12) {
            if (e is javax.net.ssl.SSLException || e is java.security.cert.CertificateException) return true
            e = e.cause
        }
        return false
    }
}
