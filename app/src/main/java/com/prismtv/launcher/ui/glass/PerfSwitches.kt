package com.prismtv.launcher.ui.glass

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Drawing shortcuts for overlays' opening and closing animations on slow TVs. Each one changes only how
 * frames are produced while something moves, never how anything looks at rest, so they can be timed against
 * each other on a TV and compared by eye there:
 *
 *     adb shell dumpsys activity com.prismtv.launcher/.MainActivity perf               (lists them)
 *     adb shell dumpsys activity com.prismtv.launcher/.MainActivity perf <name> on|off
 *
 * Not saved: restarting Prism TV puts back the defaults.
 */
object PerfSwitches {
    /**
     * The Home Screen stays cached as one layer under an overlay until the overlay has finished closing,
     * not only while it's open. Closing used to drop the cache on its first frame, so every frame of the
     * closing animation drew the whole Home Screen again (the cache is what took Control Centre from 300 to
     * 15 ms frames on the AM9). Looks the same as while the overlay is open.
     */
    var cacheUntilClosed by mutableStateOf(true)

    /**
     * App Switcher: while the Home card grows or shrinks, it draws the Home Screen's offscreen copy (rendered
     * once, at full size) scaled to the card, instead of replaying everything on the Home Screen at each new
     * size, which redraws every line of text at that size. At rest the card draws Home live, as before.
     */
    var switcherHomeCopy by mutableStateOf(false)

    /**
     * Control Centre: while the cluster zooms in or out, its Liquid Glass tiles keep the backdrop they show at
     * rest instead of following each frame's position. Every tile's lens (a separate layer with its own
     * shader) was re-rendered on each frame of the zoom.
     */
    var ccSteadyLens by mutableStateOf(false)

    /**
     * Control Centre: while it's open or opening or closing, the Home Screen's time pill is drawn just above
     * the Home Screen's layer instead of in it, in the same place. The pill fades as Control Centre opens and
     * closes; in the layer, each frame of that fade re-rendered the whole Home Screen layer, its blurred copy
     * and every Control Centre lens that looks through it. Only the lenses' view of the fading pill differs.
     */
    var ccPillAbove by mutableStateOf(false)

    /**
     * Android 12+: every glass surface over a blurred backdrop draws one small blurred texture of it, instead of each
     * blurring its own part of the screen again in every frame ([BackdropState.sharedBlur]).
     */
    var frostShared by mutableStateOf(true)

    /*
     * Frosted glass on Android 11 and older (no live blur; BackdropState.low and its pictures). Each part can be
     * turned off to time it against the others on a TV; all of them off draws the pre-blurred wallpaper picture,
     * as before.
     */

    /** Glass over the Home Screen and over everything shows a blurred picture of what's behind it. */
    var frostPictures by mutableStateOf(true)

    /**
     * Glass over the background (the dock, the pills) may show its small live copy, so it follows the backdrop:
     * while an aerial plays, or always with [frostBgPicture] off (BackdropState.chainWanted).
     */
    var frostLiveBackground by mutableStateOf(true)

    /**
     * Each glass over the background draws its small copy through a layer of its own, clipped to it. The copy is
     * drawn by several glass surfaces and draws the background, which Home draws too: a layer drawn twice in a
     * frame makes Android redraw everything around it (RenderNode::prepareTreeImpl pushes the largest damage
     * onto the parent), and under an overlay that was all of Home's cached layer, every frame. Clipped, only the
     * glass's own rectangle is redrawn.
     */
    var frostChainClip by mutableStateOf(true)

    /**
     * Glass over the background shows a picture of it, taken as the background changes (and fading in over the
     * last), instead of its live copy, which re-rendered on every frame of Home (Android redraws a layer drawn
     * twice in a frame): on the SHIELD (0.2.492) the live copy cost Control Centre 3 to 4 more dropped frames in
     * 100 and about 1.4 ms of drawing a frame. With an aerial playing, the live copy stays, except under an overlay.
     */
    var frostBgPicture by mutableStateOf(true)

    /**
     * The first picture of the Home Screen (or of everything) as glass appears is a copy of the window's last frame,
     * shrunk on the GPU (PixelCopy), instead of drawing the Home Screen again into a new bitmap: each of those set
     * up a surface of its own and waited for the GPU, and Control Centre on the SHIELD took up to 7 an opening.
     * Off: measured on the SHIELD (0.2.490), each copy took about 42 ms and Control Centre dropped more frames
     * (5.4% against 3.9% with rendered pictures).
     */
    var frostWindowCopy by mutableStateOf(false)

    /**
     * An overlay over the Home Screen waits (a few frames at most) for its pictures, taken before it opens, instead
     * of taking them during its opening ([frostReady]). Off: measured on the SHIELD (0.2.492) it opened Control
     * Centre about 90 ms later and dropped no fewer frames.
     */
    var frostPrepare by mutableStateOf(false)

    /**
     * Pictures are drawn through one surface kept between them, and read back on a thread of their own
     * ([SurfacePicture]), instead of GraphicsLayer.toImageBitmap, which set up a new surface each time and held
     * the main thread 15 to 22 ms on the SHIELD (0.2.492).
     */
    var frostSurfacePictures by mutableStateOf(true)

    /** A second picture once an overlay's opening has settled (tiles shrinking back, a title fading out under it). */
    var frostSettlePicture by mutableStateOf(true)

    /** New pictures wait until what's behind has stopped changing (otherwise one every 300 ms while it changes). */
    var frostQuietPictures by mutableStateOf(true)

    private val all: Map<String, Pair<() -> Boolean, (Boolean) -> Unit>> = mapOf(
        "cacheUntilClosed" to ({ cacheUntilClosed } to { v: Boolean -> cacheUntilClosed = v }),
        "switcherHomeCopy" to ({ switcherHomeCopy } to { v: Boolean -> switcherHomeCopy = v }),
        "ccSteadyLens" to ({ ccSteadyLens } to { v: Boolean -> ccSteadyLens = v }),
        "ccPillAbove" to ({ ccPillAbove } to { v: Boolean -> ccPillAbove = v }),
        "frostShared" to ({ frostShared } to { v: Boolean -> frostShared = v }),
        "frostPictures" to ({ frostPictures } to { v: Boolean -> frostPictures = v }),
        "frostLiveBackground" to ({ frostLiveBackground } to { v: Boolean -> frostLiveBackground = v }),
        "frostChainClip" to ({ frostChainClip } to { v: Boolean -> frostChainClip = v }),
        "frostBgPicture" to ({ frostBgPicture } to { v: Boolean -> frostBgPicture = v }),
        "frostWindowCopy" to ({ frostWindowCopy } to { v: Boolean -> frostWindowCopy = v }),
        "frostPrepare" to ({ frostPrepare } to { v: Boolean -> frostPrepare = v }),
        "frostSurfacePictures" to ({ frostSurfacePictures } to { v: Boolean -> frostSurfacePictures = v }),
        "frostSettlePicture" to ({ frostSettlePicture } to { v: Boolean -> frostSettlePicture = v }),
        "frostQuietPictures" to ({ frostQuietPictures } to { v: Boolean -> frostQuietPictures = v }),
    )

    fun report(): String =
        all.entries.joinToString(", ") { (k, v) -> "$k=${if (v.first()) "on" else "off"}" } + "; " + FrostStats.report()

    /** `perf <name> on|off` from dumpsys; call on the main thread. Returns what happened, for the dump. */
    fun apply(args: List<String>): String {
        val i = args.indexOf("perf")
        val name = args.getOrNull(i + 1) ?: return report()
        // `perf reset`: start counting frosted-glass pictures again (FrostStats).
        if (name.equals("reset", ignoreCase = true)) {
            FrostStats.reset()
            return report()
        }
        val entry = all.entries.firstOrNull { it.key.equals(name, ignoreCase = true) } ?: return "unknown: $name (${all.keys.joinToString()})"
        val on = when (args.getOrNull(i + 2)?.lowercase()) {
            "on", "1", "true" -> true
            "off", "0", "false" -> false
            else -> return "${entry.key}=${if (entry.value.first()) "on" else "off"}"
        }
        entry.value.second(on)
        return "${entry.key}=${if (on) "on" else "off"}"
    }
}

/**
 * Frosted-glass pictures taken since Prism TV started (or `perf reset`), for `dumpsys … perf`: how many, and how
 * long each held the main thread and Android's drawing thread (the window copies and the readback of a rendered
 * picture both run on the drawing thread).
 */
object FrostStats {
    private val windowCopies = java.util.concurrent.atomic.AtomicInteger()
    private val windowFails = java.util.concurrent.atomic.AtomicInteger()
    private val windowMs = java.util.concurrent.atomic.AtomicLong()
    private val layerPictures = java.util.concurrent.atomic.AtomicInteger()
    private val layerMainMs = java.util.concurrent.atomic.AtomicLong()
    private val layerCopyMs = java.util.concurrent.atomic.AtomicLong()
    private val bySource = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicInteger>()
    private val prepares = java.util.concurrent.atomic.AtomicInteger()
    private val preparedPictures = java.util.concurrent.atomic.AtomicInteger()
    private val prepareMainMs = java.util.concurrent.atomic.AtomicLong()
    private val prepareCopyMs = java.util.concurrent.atomic.AtomicLong()

    fun prepared(pictures: Int, mainMs: Long, copyMs: Long) {
        prepares.incrementAndGet()
        preparedPictures.addAndGet(pictures)
        prepareMainMs.addAndGet(mainMs)
        prepareCopyMs.addAndGet(copyMs)
    }

    fun window(source: GlassSource, ms: Long, ok: Boolean) {
        if (ok) windowCopies.incrementAndGet() else windowFails.incrementAndGet()
        windowMs.addAndGet(ms)
        if (ok) count(source)
    }

    fun layer(source: GlassSource, mainMs: Long, copyMs: Long) {
        layerPictures.incrementAndGet()
        layerMainMs.addAndGet(mainMs)
        layerCopyMs.addAndGet(copyMs)
        count(source)
    }

    private fun count(source: GlassSource) {
        bySource.getOrPut(source.name) { java.util.concurrent.atomic.AtomicInteger() }.incrementAndGet()
    }

    fun reset() {
        windowCopies.set(0); windowFails.set(0); windowMs.set(0)
        layerPictures.set(0); layerMainMs.set(0); layerCopyMs.set(0)
        bySource.clear()
        prepares.set(0); preparedPictures.set(0); prepareMainMs.set(0); prepareCopyMs.set(0)
    }

    fun report(): String {
        val w = windowCopies.get() + windowFails.get()
        val l = layerPictures.get()
        fun avg(total: Long, n: Int) = if (n == 0) "-" else String.format(java.util.Locale.US, "%.1f", total.toDouble() / n)
        val pr = prepares.get()
        return "pictures: prepared ${pr}x ${preparedPictures.get()} (main avg ${avg(prepareMainMs.get(), pr)} ms, readback+blur avg ${avg(prepareCopyMs.get(), pr)} ms), " +
            "window ${windowCopies.get()} (failed ${windowFails.get()}, avg ${avg(windowMs.get(), w)} ms), " +
            "rendered $l (main avg ${avg(layerMainMs.get(), l)} ms, readback+blur avg ${avg(layerCopyMs.get(), l)} ms), " +
            "by source ${bySource.entries.sortedBy { it.key }.joinToString(" ") { "${it.key}=${it.value.get()}" }}"
    }
}
