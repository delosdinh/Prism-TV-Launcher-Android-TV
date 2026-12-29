package com.prismtv.launcher.ui.glass

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.rememberGraphicsLayer
import kotlin.math.roundToInt
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.runtime.derivedStateOf
import kotlin.math.ceil
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.prismtv.launcher.ui.theme.LocalPrism

/** What a glass surface refracts. */
enum class GlassSource {
    /** Only the wallpaper / hero artwork. Used by surfaces that live *inside* the Home Screen (dock tray, pills). */
    Background,

    /** The whole Home Screen (wallpaper + icons). Used by Control Centre, folders, the app switcher. */
    Scene,

    /** Everything on screen, including Settings and overlays. Used by dialogs, menus and the keyboard. */
    Full,

    /**
     * What a notification banner lies over: [Full] and what opens above it (menus, dialogs, the keyboard, search
     * results, Who's Watching). Recorded only while a banner is up ([BackdropState.bannerShown]).
     */
    Top,

    /** The Home Screen, blurred to Settings & Pop-ups Transparency (Settings' own backdrop). */
    SceneUi,
}

val SupportsLiveBlur: Boolean = Build.VERSION.SDK_INT >= 31

/**
 * Holds the live layers that glass surfaces sample from. Each source is recorded by its host when it
 * changes, with a blurred twin (RenderEffect, Android 12+) that glass draws through [sharedBlur].
 * On older Android versions glass falls back to pre-blurred artwork.
 */
@Stable
class BackdropState(
    val bg: GraphicsLayer,
    val bgBlur: GraphicsLayer,
    val scene: GraphicsLayer,
    val sceneBlur: GraphicsLayer,
    val full: GraphicsLayer,
    val fullBlur: GraphicsLayer,
    /** The scene blurred for Settings (its own radius, from Settings & Pop-ups Transparency). */
    val sceneUiBlur: GraphicsLayer,
    /**
     * Offscreen copies of the scene and the full canvas, for Liquid Glass. Drawing a source replays
     * everything in it (every tile, image and line of text on the Home Screen), and each lens draws its
     * backdrop once (Android 13+, into its shader) or twice (the approximation before 13): Control
     * Centre's tiles replayed the whole Home Screen ten to twenty times a frame. A copy rendered once
     * per frame makes each of those one texture draw.
     */
    val sceneSharp: GraphicsLayer,
    val fullSharp: GraphicsLayer,
    /** Everything under a banner ([GlassSource.Top]), its blurred twin and its offscreen copy. */
    val top: GraphicsLayer,
    val topBlur: GraphicsLayer,
    val topSharp: GraphicsLayer,
) {
    init {
        topSharp.compositingStrategy = CompositingStrategy.Offscreen
        sceneSharp.compositingStrategy = CompositingStrategy.Offscreen
        fullSharp.compositingStrategy = CompositingStrategy.Offscreen
    }

    /**
     * Android 11 and older, which can't blur live. Frosted glass used to show only a pre-blurred copy of the
     * wallpaper picture there, whatever was really behind it. Now:
     * - over the background (the dock and the pills: the wallpaper, the Top Shelf card, a playing aerial), a small
     *   copy of it, rendered every frame it changes ([LowCopy]), so the glass follows a moving aerial (while
     *   something is open over Home, a picture of it instead: [snapWanted]);
     * - over the Home Screen (Control Centre, the sidebar, folders, Settings) and over everything (menus, dialogs,
     *   the keyboard, banners), a picture of it taken when the glass appears and again when it changes, blurred
     *   off the main thread ([snapOf], [runSnaps]). A banner's follows what moves under it ([GlassSource.Top]).
     * A shared copy drawn by every glass surface made Android re-walk all of Home's drawing once per surface and
     * per step of the copy, each frame: 0.2.476 froze the SHIELD for seconds (ANRs). A picture is a plain image.
     * Set by the host; empty on Android 12+, where glass blurs live.
     */
    var low: Map<GlassSource, LowCopy> = emptyMap()

    /** The small layers the Home Screen and the whole canvas are rendered into for their pictures. */
    var snapLayers: Map<GlassSource, GraphicsLayer> = emptyMap()

    /** Off in Lite Mode (glass keeps the pre-blurred picture, and nothing extra is rendered). */
    var lowEnabled = true

    /** The background's small copy, which frosted glass stretches 4 times (only while it's live: [chainWanted]). */
    fun lowOf(source: GlassSource): GraphicsLayer? =
        if (!chainWanted(source)) null else low[lowKey(source)]?.top

    /**
     * Whether glass over the background draws its live small copy: only while an aerial plays behind Home (a
     * picture can't follow the video), or with [PerfSwitches.frostBgPicture] off. Otherwise it shows a picture
     * of the background, taken as the background changes: the live copy redrew on every frame of Home, which
     * cost Control Centre on the SHIELD 3 to 4 dropped frames in 100 (0.2.492, frostLiveBackground on against
     * off, 10 openings 3 times over), and about 1.4 ms of the main thread's drawing in every frame.
     */
    fun chainWanted(source: GlassSource): Boolean =
        lowEnabled && PerfSwitches.frostLiveBackground && lowKey(source) == GlassSource.Background &&
            (GlassPerf.aerialPlaying || !PerfSwitches.frostBgPicture)

    /** The blurred picture of the Home Screen or the whole canvas, in root pixels' proportions (null: none yet). */
    fun snapOf(source: GlassSource): ImageBitmap? =
        if (!snapWanted(source)) null else snaps[lowKey(source)]?.value

    /** Whether frosted glass over [source] has something better than the wallpaper picture to draw. */
    fun frostsLive(source: GlassSource): Boolean = lowEnabled && when (lowKey(source)) {
        GlassSource.Background -> (PerfSwitches.frostLiveBackground && low.containsKey(GlassSource.Background)) ||
            (PerfSwitches.frostBgPicture && snapLayers.containsKey(GlassSource.Background))
        else -> PerfSwitches.frostPictures && snapLayers.containsKey(lowKey(source))
    }

    private fun lowKey(source: GlassSource) = if (source == GlassSource.SceneUi) GlassSource.Scene else source

    /**
     * Android 12+: each source's blurred twin rendered once into a small texture that every glass surface draws
     * ([PerfSwitches.frostShared], [drawBlurredBackdrop]). Android keeps one blurred result per layer, and only for
     * the rectangle it was last drawn in (RenderNode::updateSnapshotIfRequired compares the clip), so a layer with a
     * blur on it that a dozen Control Centre tiles draw was blurred a dozen times in every frame, though nothing
     * behind them had changed: on the AM9, 40 ms a frame against 18 with Liquid Glass and 12 in Lite Mode (0.2.495).
     * A quarter of the size, as a blur this wide has no finer detail: a sixteenth of the pixels to blur when Home does
     * change. Set by the host; empty on Android 11 and older.
     */
    var sharedBlur: Map<GlassSource, GraphicsLayer> = emptyMap()

    /** The shared texture glass over [source] draws, or null to draw the blurred twin itself. */
    fun sharedBlurOf(source: GlassSource): GraphicsLayer? = if (PerfSwitches.frostShared) sharedBlur[source] else null

    /** The blur for a source's twin, [radius] in screen pixels: smaller when the twin is recorded at a quarter of its size. */
    fun blurEffect(radius: Float): BlurEffect {
        val r = if (sharedBlur.isEmpty() || !PerfSwitches.frostShared) radius else smallBlurRadius(radius)
        return BlurEffect(r, r, TileMode.Clamp)
    }

    /** How many glass surfaces on screen draw each source's copy or picture; nothing is made while none does. */
    private val lowUse = mapOf(
        GlassSource.Background to mutableIntStateOf(0),
        GlassSource.Scene to mutableIntStateOf(0),
        GlassSource.Full to mutableIntStateOf(0),
        GlassSource.Top to mutableIntStateOf(0),
    )

    /**
     * Whether any glass uses each source, as a state of its own: the sources read it while drawing, and a count
     * read there redrew all of Home (and re-rendered its cached layer) each time one more Control Centre tile came
     * or went, where only the first and the last matter.
     */
    private val lowInUse = lowUse.mapValues { (_, n) -> derivedStateOf { n.intValue > 0 } }

    /** Whether a glass surface on screen draws [source]'s copy (read while drawing: a change redraws). */
    fun lowUsed(source: GlassSource): Boolean = lowInUse[lowKey(source)]?.value ?: false

    /** Whether something is open over Home (see [overlaysShown]), as a state of its own for the same reason. */
    private val anyOverlay = derivedStateOf { overlaysShown > 0 }

    internal fun useLow(source: GlassSource, by: Int) {
        lowUse[lowKey(source)]?.let { it.intValue += by }
    }

    private val snaps = mapOf(
        GlassSource.Background to mutableStateOf<ImageBitmap?>(null),
        GlassSource.Scene to mutableStateOf<ImageBitmap?>(null),
        GlassSource.Full to mutableStateOf<ImageBitmap?>(null),
        GlassSource.Top to mutableStateOf<ImageBitmap?>(null),
    )
    /** The picture a new one is fading in over (the background's and a banner's), and how far that fade is. */
    private class SnapFade(val ms: Long) {
        val prev = mutableStateOf<ImageBitmap?>(null)
        val alpha = androidx.compose.animation.core.Animatable(1f)
    }
    private val snapFades = mapOf(
        GlassSource.Background to SnapFade(BgFadeMs),
        GlassSource.Top to SnapFade(TopFadeMs),
    )

    /** The picture [snapOf] is fading in over, if any, and the new one's alpha. */
    fun prevSnapOf(source: GlassSource): ImageBitmap? = snapFades[lowKey(source)]?.prev?.value
    fun snapFadeAlpha(source: GlassSource): Float = snapFades[lowKey(source)]?.alpha?.value ?: 1f

    private val snapAsks = mapOf(
        GlassSource.Background to Channel<Unit>(Channel.CONFLATED),
        GlassSource.Scene to Channel<Unit>(Channel.CONFLATED),
        GlassSource.Full to Channel<Unit>(Channel.CONFLATED),
        GlassSource.Top to Channel<Unit>(Channel.CONFLATED),
    )

    /**
     * Whether [source]'s picture is wanted: while glass shows it. The background's with [PerfSwitches.frostBgPicture],
     * except while its live copy is drawn instead ([chainWanted]: an aerial playing), unless something is open over
     * Home (its glass then holds still on a picture rather than re-render the live copy on every frame of the overlay).
     */
    fun snapWanted(source: GlassSource): Boolean {
        if (!lowEnabled) return false
        val key = lowKey(source)
        return if (key == GlassSource.Background) {
            PerfSwitches.frostBgPicture && lowUsed(key) && (!chainWanted(key) || anyOverlay.value)
        } else {
            PerfSwitches.frostPictures && lowUsed(key)
        }
    }

    /**
     * Set by the host (Android 8 to 11): copies the window's last frame into the bitmap, shrunk to its size, and
     * says whether it worked. Called off the main thread. Null: every picture is rendered from its layer.
     */
    var windowCopy: (suspend (android.graphics.Bitmap) -> Boolean)? = null

    /** Set by the host (Android 8 to 11): draws pictures through a surface kept between them ([SurfacePicture]). */
    internal var surfacePicture: SurfacePicture? = null

    /** Set by the host: the layer [prepare] renders its pictures from, and the density to record it at. */
    var prepLayer: GraphicsLayer? = null
    var density: androidx.compose.ui.unit.Density = androidx.compose.ui.unit.Density(1f)

    /** When [prepare] last made each source's picture (main thread only). */
    private val preparedAt = HashMap<GlassSource, Long>()

    /**
     * Whether an overlay over the Home Screen should wait for [prepare] before it opens ([frostReady]): Android 11
     * and older with frosted pictures on, when no glass already shows the Home Screen's picture (an overlay opened
     * from another has it).
     */
    fun needsPrepare(lite: Boolean, reduceTransparency: Boolean): Boolean =
        !SupportsLiveBlur && lowEnabled && !lite && !reduceTransparency && PerfSwitches.frostPrepare &&
            PerfSwitches.frostPictures && prepLayer != null && snapLayers.isNotEmpty() && !lowUsed(GlassSource.Scene)

    /**
     * Takes the pictures an overlay over the Home Screen frosts with before it opens, while Home is still, rather
     * than in its first frames, where each one (Android drawing Home into a new bitmap and reading it back) cost
     * Control Centre a dropped frame or two on the SHIELD (0.2.484, 0.2.490). The Home Screen's picture and, with
     * [PerfSwitches.frostBgPicture], the background's for the dock and pills under the overlay are rendered side
     * by side into one bitmap, read back once and blurred off the main thread.
     */
    suspend fun prepare() {
        val combo = prepLayer ?: return
        val wanted = buildList {
            if (PerfSwitches.frostPictures) add(GlassSource.Scene)
            if (PerfSwitches.frostBgPicture && PerfSwitches.frostLiveBackground && lowUsed(GlassSource.Background)) add(GlassSource.Background)
        }
        val parts = wanted.mapNotNull { k -> raw(k).takeIf { it.size.width > 0 && it.size.height > 0 }?.let { k to it } }
        if (parts.isEmpty()) return
        val quarters = parts.map { (_, l) ->
            IntSize(ceil(l.size.width / 4f).toInt().coerceAtLeast(1), ceil(l.size.height / 4f).toInt().coerceAtLeast(1))
        }
        combo.record(density, androidx.compose.ui.unit.LayoutDirection.Ltr, IntSize(quarters.sumOf { it.width }, quarters.maxOf { it.height })) {
            var x = 0f
            parts.forEachIndexed { i, (_, l) ->
                withTransform({
                    translate(x, 0f)
                    scale(0.25f, 0.25f, pivot = Offset.Zero)
                }) { drawLayer(l) }
                x += quarters[i].width
            }
        }
        val started = android.os.SystemClock.uptimeMillis()
        val shot = runCatching { combo.toImageBitmap() }.getOrNull() ?: return
        val shotAt = android.os.SystemClock.uptimeMillis()
        val pictures = withContext(Dispatchers.Default) {
            runCatching {
                val raw = shot.asAndroidBitmap()
                val soft = if (Build.VERSION.SDK_INT >= 26 && raw.config == android.graphics.Bitmap.Config.HARDWARE) raw.copy(android.graphics.Bitmap.Config.ARGB_8888, false) else raw
                var x = 0
                val out = parts.mapIndexed { i, (k, _) ->
                    val w = quarters[i].width.coerceAtMost(soft.width - x)
                    val h = quarters[i].height.coerceAtMost(soft.height)
                    val piece = android.graphics.Bitmap.createBitmap(soft, x, 0, w, h)
                    x += quarters[i].width
                    k to com.prismtv.launcher.data.Blur.blur(piece, SnapWidth, SnapRadius).also { if (piece !== soft) piece.recycle() }
                }
                if (soft !== raw) soft.recycle()
                out
            }.getOrNull()
        } ?: return
        FrostStats.prepared(pictures.size, shotAt - started, android.os.SystemClock.uptimeMillis() - shotAt)
        val now = android.os.SystemClock.uptimeMillis()
        for ((k, b) in pictures) {
            snaps[k]?.value = b.asImageBitmap()
            preparedAt[k] = now
        }
    }

    /**
     * Whether pictures of [source] wait for now (set by the host): an overlay over the Home Screen that is closing
     * fades out over the picture it has; Home refocusing under it took pictures that only slowed the fade.
     */
    var snapsPaused: (GlassSource) -> Boolean = { false }

    /** The source changed while glass shows its picture: take a new one (at most every [SnapGapMs]). */
    internal fun askSnap(source: GlassSource) {
        snapAsks[lowKey(source)]?.trySend(Unit)
    }

    /**
     * Keeps [source]'s picture current while glass shows it, on the main thread (the host runs one per source).
     * The first picture, as the glass appears, is a copy of the window's last frame ([windowCopy]), which still
     * shows what's behind the glass (an overlay's first frame is all but transparent). Later ones, when the
     * source redraws or once an overlay's opening has settled (tiles shrinking back, a title fading out under the
     * sidebar change Home through their own layers, which don't redraw the source), are rendered from the source's
     * small layer, after it has stopped changing. Each is shrunk and blurred off the main thread.
     */
    suspend fun runSnaps(source: GlassSource) = coroutineScope {
        val asks = snapAsks[source] ?: return@coroutineScope
        val layer = snapLayers[source] ?: return@coroutineScope
        var wantedAt = 0L
        launch {
            snapshotFlow { snapWanted(source) }.collectLatest { used ->
                if (!used) {
                    snaps[source]?.value = null
                } else {
                    wantedAt = android.os.SystemClock.uptimeMillis()
                    // A picture prepare() took just before this glass's overlay opened needs no first one.
                    val prepared = snaps[source]?.value != null && wantedAt - (preparedAt[source] ?: Long.MIN_VALUE / 2) < PreparedFreshMs
                    if (!prepared) {
                        // (A picture left from a prepare whose overlay never opened would show the Home of then.)
                        snaps[source]?.value = null
                        asks.trySend(Unit)
                    }
                    if (source == GlassSource.Top) {
                        // A banner stays up for seconds while Home is used under it: tiles, the Top Shelf and
                        // aerials move through layers of their own, which don't redraw the source, so its picture
                        // is taken again and again until the banner has gone.
                        while (true) {
                            delay(TopFollowMs)
                            asks.trySend(Unit)
                        }
                    }
                    // The background doesn't change as focus leaves Home; no second picture of it.
                    if (PerfSwitches.frostSettlePicture && source != GlassSource.Background) {
                        delay(SnapSettleMs)
                        asks.trySend(Unit)
                    }
                }
            }
        }
        while (true) {
            asks.receive()
            val first = snaps[source]?.value == null
            // (The background's asks come timed from Home's backdrop, after its changes: BackdropState.bgChanged.)
            // (A banner's follow what moves under it instead of waiting for it to stop.)
            if (!first && PerfSwitches.frostQuietPictures && source != GlassSource.Background && source != GlassSource.Top) {
                // Wait until the source has stopped changing: each new ask starts the wait again (at most
                // SnapMaxWaitMs in all), so a picture is taken once, after an animation, rather than during it.
                val from = android.os.SystemClock.uptimeMillis()
                while (android.os.SystemClock.uptimeMillis() - from < SnapMaxWaitMs) {
                    withTimeoutOrNull(SnapQuietMs) { asks.receive() } ?: break
                }
            }
            if (!snapWanted(source) || snapsPaused(source)) continue
            val started = android.os.SystemClock.uptimeMillis()
            val copy = windowCopy
            val fromWindow = first && copy != null && PerfSwitches.frostWindowCopy &&
                lowKey(source) != GlassSource.Background && started - wantedAt <= WindowCopyLateMs
            var blurred: android.graphics.Bitmap? = null
            if (fromWindow) {
                val size = rootSize
                blurred = withContext(Dispatchers.Default) {
                    runCatching {
                        val dest = android.graphics.Bitmap.createBitmap(
                            (size.width / 4).coerceAtLeast(8), (size.height / 4).coerceAtLeast(8), android.graphics.Bitmap.Config.ARGB_8888,
                        )
                        val ok = copy!!(dest)
                        val result = if (ok) com.prismtv.launcher.data.Blur.blur(dest, SnapWidth, SnapRadius) else null
                        dest.recycle()
                        result
                    }.getOrNull()
                }
                FrostStats.window(source, android.os.SystemClock.uptimeMillis() - started, blurred != null)
            }
            // Asks made before this picture (the source redrawing as the glass appeared) are answered by it.
            if (first) while (asks.tryReceive().isSuccess) Unit
            if (blurred == null) blurred = renderPicture(source, layer)
            if (blurred != null && snapWanted(source)) {
                val old = snaps[source]?.value
                // Nothing moved under the banner: keep the picture it has, and draw nothing.
                if (source == GlassSource.Top && old != null && old.asAndroidBitmap().sameAs(blurred)) continue
                snaps[source]?.value = blurred.asImageBitmap()
                // The background changing under the dock (or anything under a banner): the new picture fades in
                // over the old one, as the background itself cross-fades, rather than switching in one frame.
                val fade = snapFades[source]
                if (fade != null && old != null) {
                    fade.prev.value = old
                    launch {
                        try {
                            fade.alpha.snapTo(0f)
                            fade.alpha.animateTo(1f, androidx.compose.animation.core.tween(fade.ms.toInt()))
                        } finally {
                            if (fade.prev.value === old) fade.prev.value = null
                        }
                    }
                }
            }
            if (!PerfSwitches.frostQuietPictures) delay((SnapGapMs - (android.os.SystemClock.uptimeMillis() - started)).coerceAtLeast(0))
        }
    }

    /**
     * A picture rendered from [layer] (the source drawn at a quarter of its size): Android draws it into a new
     * bitmap on its drawing thread while the main thread waits, and reading it back for the blur waits on that
     * thread again.
     */
    private suspend fun renderPicture(source: GlassSource, layer: GraphicsLayer): android.graphics.Bitmap? {
        val from = raw(source)
        if (from.size.width <= 0 || from.size.height <= 0) return null
        val surface = surfacePicture
        if (surface != null && PerfSwitches.frostSurfacePictures) {
            val started = android.os.SystemClock.uptimeMillis()
            val picture = surface.render(from, 0.25f, density) ?: return null
            val blurred = withContext(Dispatchers.Default) {
                runCatching { com.prismtv.launcher.data.Blur.blur(picture, SnapWidth, SnapRadius) }.getOrNull().also { picture.recycle() }
            }
            val main = surface.lastMainMs
            FrostStats.layer(source, main, android.os.SystemClock.uptimeMillis() - started - main)
            return blurred
        }
        // The source at a quarter of its size, recorded now (the layer itself is never drawn on screen).
        val quarter = IntSize(ceil(from.size.width / 4f).toInt().coerceAtLeast(1), ceil(from.size.height / 4f).toInt().coerceAtLeast(1))
        layer.record(density, androidx.compose.ui.unit.LayoutDirection.Ltr, quarter) {
            withTransform({ scale(0.25f, 0.25f, pivot = Offset.Zero) }) { drawLayer(from) }
        }
        val started = android.os.SystemClock.uptimeMillis()
        val shot = runCatching { layer.toImageBitmap() }.getOrNull() ?: return null
        val shotAt = android.os.SystemClock.uptimeMillis()
        val blurred = withContext(Dispatchers.Default) {
            runCatching {
                val raw = shot.asAndroidBitmap()
                val soft = if (Build.VERSION.SDK_INT >= 26 && raw.config == android.graphics.Bitmap.Config.HARDWARE) raw.copy(android.graphics.Bitmap.Config.ARGB_8888, false) else raw
                com.prismtv.launcher.data.Blur.blur(soft, SnapWidth, SnapRadius).also { if (soft !== raw) soft.recycle() }
            }.getOrNull()
        }
        FrostStats.layer(source, shotAt - started, android.os.SystemClock.uptimeMillis() - shotAt)
        return blurred
    }

    /** Debug builds: CI turns the copies off to time them against drawing the sources directly. */
    var sharpCopies by mutableStateOf(true)

    var fallbackLight by mutableStateOf<ImageBitmap?>(null)
    var fallbackHeavy by mutableStateOf<ImageBitmap?>(null)
    var fallbackDim by mutableStateOf(Color.Transparent)
    var rootSize by mutableStateOf(IntSize(1920, 1080))

    /**
     * While the App Switcher shows the Home Screen as a scaled, translucent card, lens shaders inside
     * it fall back to the band approximation: nesting runtime-shader layers inside that card has
     * stalled GPU drivers (it reliably crashed the Android 14 emulator).
     */
    var lensSuspended by mutableStateOf(false)

    /** Overlays composed right now, from the first frame of opening to the last of closing ([HoldSceneCache]). */
    var overlaysShown by mutableIntStateOf(0)

    /** A notification banner is composed, from before it slides in until it has gone: [GlassSource.Top] is recorded. */
    var bannerShown by mutableStateOf(false)

    /** Control Centre is composed (opening, open or closing); see [PerfSwitches.ccPillAbove]. */
    var ccShown by mutableStateOf(false)

    /** The Home Screen time pill's fade, shared with its stand-in above the Home Screen's layer. */
    var pillAlpha: androidx.compose.runtime.State<Float>? = null

    fun blurred(source: GlassSource): GraphicsLayer = when (source) {
        GlassSource.Background -> bgBlur
        GlassSource.Scene -> sceneBlur
        GlassSource.Full -> fullBlur
        GlassSource.Top -> topBlur
        GlassSource.SceneUi -> sceneUiBlur
    }

    /** The source's offscreen copy, or its own layer (the background is a single image: cheap to replay). */
    fun copyOf(source: GlassSource): GraphicsLayer? = when (source) {
        GlassSource.Background -> null
        GlassSource.Scene, GlassSource.SceneUi -> sceneSharp
        GlassSource.Full -> fullSharp
        GlassSource.Top -> topSharp
    }

    /** What the Liquid Glass approximation draws through: the copy when there is one. */
    fun sharp(source: GlassSource): GraphicsLayer = copyOf(source)?.takeIf { sharpCopies } ?: raw(source)

    fun raw(source: GlassSource): GraphicsLayer = when (source) {
        GlassSource.Background -> bg
        GlassSource.Scene -> scene
        GlassSource.Full -> full
        GlassSource.Top -> top
        GlassSource.SceneUi -> scene
    }
}

val LocalBackdrop = staticCompositionLocalOf<BackdropState> { error("No BackdropState provided") }

/**
 * Where a glass surface would sit with its container's opening zoom taken out, from where it is now (both in
 * root pixels). Control Centre provides it while [PerfSwitches.ccSteadyLens] is on; null draws each lens from
 * wherever this frame puts it.
 */
val LocalLensRest = compositionLocalOf<((Offset) -> Offset)?> { null }

/**
 * Called by an overlay over the Home Screen for as long as it's composed, closing animation included, so
 * the Home Screen under it stays cached as one layer until it's gone ([PerfSwitches.cacheUntilClosed]).
 */
@Composable
fun HoldSceneCache() {
    val backdrop = LocalBackdrop.current
    DisposableEffect(backdrop) {
        backdrop.overlaysShown++
        onDispose { backdrop.overlaysShown-- }
    }
}

/**
 * For an overlay over the Home Screen: whether it may open now that it's [wanted]. On Android 11 and older with
 * frosted glass, it first waits for the blurred pictures of Home ([BackdropState.prepare]), at most
 * [PrepareWaitMs], so it opens a few frames later but with nothing to render during its opening. Call it on every
 * composition, before the overlay's early return.
 */
@Composable
fun frostReady(wanted: Boolean): Boolean {
    val backdrop = LocalBackdrop.current
    val theme = LocalPrism.current
    val needs = backdrop.needsPrepare(theme.lite, theme.reduceTransparency)
    var ready by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(wanted, needs) {
        if (wanted && needs) {
            runCatching { withTimeoutOrNull(PrepareWaitMs) { backdrop.prepare() } }
            ready = true
        } else {
            ready = false
        }
    }
    return !needs || ready
}

/** Records this node's content into [source]'s layer (and its blurred twin) and draws it. */
fun Modifier.backdropSource(state: BackdropState, source: GlassSource): Modifier = this.drawWithContent {
    // Debug builds: CI counts how often each source is re-recorded (each one re-renders its copy and blur).
    if (com.prismtv.launcher.BuildConfig.DEBUG) android.util.Log.d("PrismDraw", source.name)
    val layer = state.raw(source)
    layer.record { this@drawWithContent.drawContent() }
    drawLayer(layer)
    recordBlurred(state, source, layer)
    // Settings blurs the same scene with its own radius. Recording is a single draw op; the blur
    // itself only runs in frames where Settings actually draws it.
    if (source == GlassSource.Scene) recordBlurred(state, GlassSource.SceneUi, layer)
    // Android 11 and older, while frosted glass shows this source: its small copy, and a new picture if glass
    // shows one (the picture is drawn from this layer when it's taken). Whether one is wanted is read without
    // redrawing on its change: an overlay opening made the background record itself and its copy again, for nothing.
    if (state.lowEnabled && state.lowUsed(source)) {
        if (state.chainWanted(source)) state.low[source]?.record(this, layer, size)
        // The background's pictures are asked for by Home's backdrop, timed after its changes (most of which,
        // the hero art cross-fading, are drawn by layers of their own and don't record the background again).
        if (source != GlassSource.Background &&
            androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { state.snapWanted(source) }
        ) state.askSnap(source)
    }
    // The same for the copy Liquid Glass draws through: rendered only in frames where a glass surface
    // draws it (Frosted never does).
    state.copyOf(source)?.record { drawLayer(layer) }
}

/** Records [source]'s blurred twin from [layer], and the small texture every glass surface shares ([BackdropState.sharedBlur]). */
private fun DrawScope.recordBlurred(state: BackdropState, source: GlassSource, layer: GraphicsLayer) {
    val twin = state.blurred(source)
    val shared = state.sharedBlurOf(source)
    if (shared == null) {
        twin.record { drawLayer(layer) }
        return
    }
    val small = IntSize(ceil(size.width / BlurScale).toInt().coerceAtLeast(1), ceil(size.height / BlurScale).toInt().coerceAtLeast(1))
    twin.record(size = small) {
        withTransform({ scale(1f / BlurScale, 1f / BlurScale, pivot = Offset.Zero) }) { drawLayer(layer) }
    }
    // A border around it holds the blur's run-out past the screen's edges, where a lens near an edge looks.
    shared.record(size = IntSize(small.width + BlurBorder * 2, small.height + BlurBorder * 2)) {
        translate(BlurBorder.toFloat(), BlurBorder.toFloat()) { drawLayer(twin) }
    }
}

/**
 * Draws [source] blurred, in root pixels (Android 12+). Glass draws it through this, not the blurred layer itself:
 * see [BackdropState.sharedBlur].
 */
fun DrawScope.drawBlurredBackdrop(state: BackdropState, source: GlassSource) {
    val shared = state.sharedBlurOf(source)
    if (shared == null) {
        drawLayer(state.blurred(source))
        return
    }
    withTransform({
        scale(BlurScale, BlurScale, pivot = Offset.Zero)
        translate(-BlurBorder.toFloat(), -BlurBorder.toFloat())
    }) { drawLayer(shared) }
}

/**
 * The radius that blurs a picture [BlurScale] times smaller as much as [radius] blurs the full-size one. Android's
 * blur is 0.57735 x radius + 0.5 pixels wide (sigma), so a quarter of the radius alone would blur a little more.
 */
internal fun smallBlurRadius(radius: Float): Float =
    (((0.57735f * radius + 0.5f) / BlurScale - 0.5f) / 0.57735f).coerceAtLeast(0.1f)

/** How much smaller than the screen the shared blurred texture is, and the border around it, in its own pixels. */
private const val BlurScale = 4f
private const val BlurBorder = 8

/** Liquid Glass picks up more colour from what's behind it. */
val LiquidSaturation: ColorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(1.45f) })

/**
 * Liquid Glass / Frosted Glass surface.
 *
 * Liquid (iOS / tvOS 27): the content behind stays sharp. The glass is a lens: a rounded bevel
 * refracts what lies just outside the shape into the rim, with a specular edge. On Android 13+
 * this is a real refraction shader with chromatic dispersion; on older Android it is built from
 * concentric refraction bands of the live backdrop.
 *
 * Frosted (classic tvOS): blurred backdrop, denser tint, hairline edge.
 */
fun Modifier.glass(
    shape: Shape,
    tint: Color,
    source: GlassSource = GlassSource.Background,
    elevation: Dp = 0.dp,
    rimStrength: Float = 1f,
    lens: Boolean = true,
    /** Always blur (full-screen scrims behind the switcher and folders), whatever the material. */
    frosted: Boolean = false,
    /**
     * With [frosted] on a lens material: keep the blurred interior but bend the backdrop around the
     * rim, like iOS menus and folders (frosted for legibility, Liquid Glass at the edge).
     */
    bentRim: Boolean = false,
    /**
     * Liquid Glass over a blurred backdrop (open folders, Control Centre, the Clear keyboard): the lens
     * bends the *blurred* scene, so the panel reads as glass over a soft background rather than over
     * sharp icons. Every surface shares the source's one blurred texture ([BackdropState.sharedBlur]); before
     * Android 12 it's a blurred picture, or the pre-blurred artwork.
     */
    blurredLens: Boolean = false,
    /**
     * Liquid Glass: the rim bends the glass's own backdrop back into it, instead of pulling in what lies just
     * outside. Control Centre stands a few pixels from the Top Shelf card, which it dims but its glass doesn't: a
     * bright strip of the card showed along the left edge of the left-hand tiles.
     */
    bendIn: Boolean = false,
    /**
     * Android 11 and older, over the background: lay a little of the blurred wallpaper picture over its copy, which
     * smooths a playing aerial. Off for glass that lies over the Top Shelf card, where the wallpaper isn't what's
     * behind it (the time pill).
     */
    mixStill: Boolean = true,
): Modifier = composed {
    val theme = LocalPrism.current
    // Liquid Glass at its full step is blurred inside wherever it is; Clear and Thin only where the caller asks.
    @Suppress("NAME_SHADOWING")
    val blurredLens = blurredLens || theme.blurredInside
    val backdrop = LocalBackdrop.current
    // Lite Mode draws every glass as frosted over pre-blurred artwork: no live blur, no refraction.
    val lite = theme.lite
    val liquid = theme.liquid && !lite
    val liveBlur = SupportsLiveBlur && !lite
    // Without live blur, frosted pop-ups over everything were drawn solid; with a small copy of the screen to
    // stretch they're frosted like the rest.
    val reduce = theme.reduceTransparency || (!liquid && !liveBlur && (source == GlassSource.Full || source == GlassSource.Top) && (lite || !backdrop.frostsLive(source)))
    val edge = theme.palette.liquidEdge
    val isDark = theme.palette.isDark
    // Android 13+ TVs measured too slow for the refraction shader draw a lighter approximation instead
    // (GlassPerf): the backdrop once, with a rim light, and no refracting band.
    // (Only slow over a moving aerial: the shader stays, the aerial holds still instead. On the AM9's Mali
    // the bands cost more GPU than the shader, 11 ms against 5-7.)
    val gpuOk = GlassPerf.shaderOk
    // Android 11 and older: frosted glass (and Liquid Glass over a blurred backdrop) draws the source's small copy,
    // which the source renders only while a surface like this one is on screen.
    val usesLow = !liveBlur && !lite && !theme.reduceTransparency && (!liquid || frosted || blurredLens)
    DisposableEffect(backdrop, source, usesLow) {
        if (usesLow) backdrop.useLow(source, 1)
        onDispose { if (usesLow) backdrop.useLow(source, -1) }
    }
    val originState = remember { mutableStateOf(Offset.Zero) }
    val lensRest = LocalLensRest.current
    val lensLayer = rememberGraphicsLayer()
    // Android 11 and older, over the background: this glass's own clipped layers for its small copy (one for
    // the plain draw, one for a bent rim's: a layer is drawn once a frame). See PerfSwitches.frostChainClip.
    val chainLayer = rememberGraphicsLayer()
    val chainRimLayer = rememberGraphicsLayer()

    val base = if (elevation > 0.dp) {
        Modifier.shadow(
            elevation, shape, clip = false,
            ambientColor = Color.Black.copy(alpha = 0.30f),
            spotColor = Color.Black.copy(alpha = 0.42f),
        )
    } else Modifier

    this
        .then(base)
        .onGloballyPositioned {
            val p = it.positionInRoot()
            originState.value = lensRest?.invoke(p) ?: p
        }
        .drawWithCache {
            val outline = shape.createOutline(size, layoutDirection, this)
            val clip = Path().apply { addOutline(outline) }
            fun insetPath(inset: Float): Path {
                val o = shape.createOutline(
                    Size((size.width - inset * 2).coerceAtLeast(1f), (size.height - inset * 2).coerceAtLeast(1f)),
                    layoutDirection, this
                )
                return Path().apply {
                    addOutline(o)
                    translate(Offset(inset, inset))
                }
            }
            val minSide = minOf(size.width, size.height)
            val bevel = minOf(16.dp.toPx(), minSide * 0.42f)
            val strength = minOf(22.dp.toPx(), minSide * 0.5f)
            // How far past the glass its lens looks (not at all when it bends inwards, bar the edge's smoothing).
            val margin = (if (bendIn) 0f else strength) + 4.dp.toPx()
            val bend = if (bendIn) -1f else 1f
            // The shader bends inwards by much less: at full strength the rim folded back over itself, and where the
            // Top Shelf card ends behind a tile, what's past it showed as a small oval of its own (Android 14, CI).
            val lensStrength = if (bendIn) -bevel * InwardBend else strength
            // Corner radius in px, for the shader's rounded-rect model.
            val radius = when (outline) {
                is Outline.Rounded -> outline.roundRect.topLeftCornerRadius.x
                else -> 0f
            }
            val useShader = liquid && lens && !frosted && SupportsLensShader && gpuOk && !backdrop.lensSuspended
            val lensEffect = if (useShader) {
                LensShader.effect(size.width, size.height, margin, radius, bevel, lensStrength, isDark)
            } else null
            val layerSize = IntSize((size.width + margin * 2).roundToInt(), (size.height + margin * 2).roundToInt())
            // Approximation for Android < 13 (no runtime shaders), kept to two backdrop draws so it stays
            // fast on older TV boxes: a sharp, slightly magnified interior plus one refracting rim band
            // that samples from further outside. On Android 12 the rim uses the shared blurred layer,
            // which hides the step between interior and rim like a smeared bevel.
            val rimBand = insetPath(bevel * 0.62f)
            // Frosted panels with a bent rim keep the bend subtle: a narrow band and a softer edge.
            val softRim = liquid && frosted && bentRim
            val bentBand = if (softRim) insetPath(bevel * 0.36f) else rimBand
            val edgeScale = if (softRim) 0.5f else 1f

            val strokeW = if (liquid) 1.3.dp.toPx() else 1.dp.toPx()
            val edgeBrush = if (liquid) {
                Brush.linearGradient(
                    0f to edge.copy(alpha = 0.72f * rimStrength * edgeScale),
                    0.30f to edge.copy(alpha = 0.18f * rimStrength * edgeScale),
                    0.62f to edge.copy(alpha = 0.06f * rimStrength * edgeScale),
                    1f to edge.copy(alpha = 0.42f * rimStrength * edgeScale),
                    start = Offset.Zero, end = Offset(size.width, size.height),
                )
            } else {
                Brush.linearGradient(
                    listOf(Color.White.copy(alpha = 0.16f * rimStrength), Color.White.copy(alpha = 0.06f * rimStrength)),
                    start = Offset.Zero, end = Offset(size.width, size.height),
                )
            }
            val specular = Brush.verticalGradient(
                0f to Color.White.copy(alpha = if (isDark) 0.08f else 0.16f),
                0.35f to Color.Transparent,
                startY = 0f, endY = size.height,
            )
            val rimLight = Brush.linearGradient(
                0f to Color.White.copy(alpha = 0.22f),
                0.5f to Color.Transparent,
                1f to Color.White.copy(alpha = 0.08f),
                start = Offset.Zero, end = Offset(size.width, size.height),
            )

            onDrawBehind {
                val origin = originState.value
                val glassW = size.width
                val glassH = size.height

                fun DrawScope.drawRaw(dx: Float, dy: Float) {
                    // Non-uniform scale so the displacement is the same on every edge.
                    val sx = (1f - 2f * dx / size.width).coerceAtLeast(0.2f)
                    val sy = (1f - 2f * dy / size.height).coerceAtLeast(0.2f)
                    withTransform({
                        scale(sx, sy, pivot = center)
                        translate(-origin.x, -origin.y)
                    }) {
                        drawLayer(backdrop.sharp(source))
                    }
                }

                // The pre-blurred wallpaper still, in root coordinates (the caller has translated to them).
                fun DrawScope.drawStill(alpha: Float = 1f) {
                    val img = backdrop.fallbackHeavy
                    if (img != null) {
                        drawImage(
                            image = img,
                            srcOffset = IntOffset.Zero,
                            srcSize = IntSize(img.width, img.height),
                            dstOffset = IntOffset.Zero,
                            dstSize = backdrop.rootSize,
                            alpha = alpha,
                            filterQuality = FilterQuality.Low,
                        )
                        drawRect(
                            backdrop.fallbackDim,
                            size = Size(backdrop.rootSize.width.toFloat(), backdrop.rootSize.height.toFloat()),
                            alpha = alpha,
                        )
                    }
                }

                // Lens glass over an aerial on the video layer shows the video through it (the app can't bend or
                // blur it); a little of the blurred still under it frosts the glass a touch there. Over anything
                // else the lens draws opaque on top, so this only shows where the video does. Glass that is blurred
                // inside takes as much of it as Frosted Glass.
                fun DrawScope.frostOverVideo() {
                    if (com.prismtv.launcher.aerial.AerialVideoLayer.player == null) return
                    translate(-origin.x, -origin.y) { drawStill(if (theme.blurredInside) FrostedVideoStill else LensVideoFrost) }
                }

                // [rim]: the second draw of the frame, in the rim, which takes its own layer (chainRimLayer).
                fun DrawScope.drawBlurred(d: Float = 0f, rim: Boolean = false) {
                    val sx = (1f - 2f * d / size.width).coerceAtLeast(0.2f)
                    val sy = (1f - 2f * d / size.height).coerceAtLeast(0.2f)
                    withTransform({
                        if (d != 0f) scale(sx, sy, pivot = center)
                        translate(-origin.x, -origin.y)
                    }) {
                        if (liveBlur) {
                            // An aerial on the video layer leaves Home's backdrop clear (the app can't read or blur
                            // the video), so frosted glass would show the sharp screen through it. The blurred still
                            // goes under it there, as behind the app grid.
                            // Half of it, as behind the app grid (HomeScreen's VideoLayerFrost): the moving aerial
                            // reads through as soft colour. A full still hid it, so frosted glass looked like a fixed
                            // pale panel whatever the aerial showed.
                            if (com.prismtv.launcher.aerial.AerialVideoLayer.player != null) drawStill(FrostedVideoStill)
                            drawBlurredBackdrop(backdrop, source)
                        } else if (!lite && backdrop.snapOf(source) != null) {
                            // Android 11 and older (the SHIELD) can't blur live: a blurred picture of the Home Screen (or
                            // of everything, under menus), so the glass shows what's really behind it. The pre-blurred
                            // wallpaper picture alone showed the wallpaper through the Top Shelf card and the apps.
                            // (The dock's glass draws a picture of the background too, while an overlay is open.)
                            val img = backdrop.snapOf(source)!!
                            val prev = backdrop.prevSnapOf(source)
                            if (prev != null) drawImage(
                                image = prev,
                                srcOffset = IntOffset.Zero,
                                srcSize = IntSize(prev.width, prev.height),
                                dstOffset = IntOffset.Zero,
                                dstSize = backdrop.rootSize,
                                filterQuality = FilterQuality.Low,
                            )
                            drawImage(
                                image = img,
                                srcOffset = IntOffset.Zero,
                                srcSize = IntSize(img.width, img.height),
                                dstOffset = IntOffset.Zero,
                                dstSize = backdrop.rootSize,
                                alpha = if (prev != null) backdrop.snapFadeAlpha(source) else 1f,
                                filterQuality = FilterQuality.Low,
                            )
                            // As over the background's live copy (below), so the dock looks the same either way.
                            if (source == GlassSource.Background && mixStill) drawStill(LowCopyStill)
                        } else if (!lite && backdrop.lowOf(source) != null) {
                            // Over the background: its small copy stretched back up (LowCopy), so the glass follows a
                            // moving aerial; a little of the still laid on top smooths it.
                            val top = backdrop.lowOf(source)!!
                            if (PerfSwitches.frostChainClip) {
                                // Through a layer of this glass's own, clipped to it (with room for a bent rim's
                                // stretch), so the copy being drawn by several surfaces makes Android redraw only
                                // this rectangle around each, not everything up to the screen (PerfSwitches).
                                val own = if (rim) chainRimLayer else chainLayer
                                val left = kotlin.math.floor(origin.x - margin).toInt()
                                val topEdge = kotlin.math.floor(origin.y - margin).toInt()
                                val w = ceil(origin.x + glassW + margin).toInt() - left
                                val h = ceil(origin.y + glassH + margin).toInt() - topEdge
                                own.clip = true
                                own.topLeft = IntOffset(left, topEdge)
                                own.record(size = IntSize(w.coerceAtLeast(1), h.coerceAtLeast(1))) {
                                    translate(-left.toFloat(), -topEdge.toFloat()) {
                                        withTransform({ scale(4f, 4f, pivot = Offset.Zero) }) { drawLayer(top) }
                                    }
                                }
                                drawLayer(own)
                            } else {
                                withTransform({ scale(4f, 4f, pivot = Offset.Zero) }) { drawLayer(top) }
                            }
                            if (source == GlassSource.Background && mixStill) drawStill(LowCopyStill)
                        } else {
                            drawStill()
                        }
                    }
                }

                when {
                    reduce -> drawOutline(outline, tint.copy(alpha = 1f))
                    !liquid || frosted -> clipPath(clip) {
                        drawBlurred()
                        drawRect(tint)
                        if (liquid && bentRim && gpuOk) {
                            // Bend the (blurred) backdrop around the rim: thick-glass edges without
                            // sharp fragments of what's behind showing through.
                            clipPath(bentBand, clipOp = ClipOp.Difference) {
                                drawBlurred(strength * 0.30f, rim = true)
                                drawRect(tint)
                            }
                        }
                    }
                    useShader -> {
                        lensLayer.renderEffect = lensEffect
                        lensLayer.record(size = layerSize) {
                            translate(-origin.x + margin, -origin.y + margin) {
                                if (blurredLens) drawBlurredBackdrop(backdrop, source) else drawLayer(backdrop.sharp(source))
                            }
                        }
                        clipPath(clip) {
                            frostOverVideo()
                            translate(-margin, -margin) { drawLayer(lensLayer) }
                            drawRect(tint)
                        }
                    }
                    blurredLens -> clipPath(clip) {
                        drawBlurred(-strength * 0.04f)
                        if (lens) {
                            clipPath(rimBand, clipOp = ClipOp.Difference) {
                                // A slow GPU draws the blurred backdrop once (Control Centre has a dozen of these).
                                if (gpuOk) drawBlurred(strength * 0.40f * bend, rim = true)
                                drawRect(rimLight)
                            }
                        }
                        drawRect(tint)
                        drawRect(specular)
                    }
                    else -> clipPath(clip) {
                        frostOverVideo()
                        drawRaw(-strength * 0.04f, -strength * 0.04f)
                        if (lens) {
                            clipPath(rimBand, clipOp = ClipOp.Difference) {
                                // A TV measured too slow for the shader (Android 13+) draws no second copy in the rim:
                                // unblurred, its step from the interior read as a hard panel inside every glass
                                // (offset, and black where it reached past the screen's edge, on the AM9). The
                                // glass stays seamless, with its rim light and edge, and draws the backdrop once.
                                if (gpuOk) {
                                    if (liveBlur) drawBlurred(strength * 0.40f * bend, rim = true) else drawRaw(strength * 0.30f * bend, strength * 0.30f * bend)
                                }
                                drawRect(rimLight)
                            }
                        }
                        drawRect(tint)
                        drawRect(specular)
                    }
                }
                drawOutline(outline, edgeBrush, style = Stroke(strokeW))
            }
        }
}

/** How far the lens shader bends inwards, against its bevel's width: the most that doesn't visibly fold back. */
private const val InwardBend = 0.35f

/** How much of the blurred still frosted glass draws over an aerial on the video layer (the rest is the moving video). */
private const val FrostedVideoStill = 0.5f

/** How much of the blurred still goes over the stretched small copy of a playing aerial (Android 11 and older). */
private const val LowCopyStill = 0.25f

/**
 * The background's small copy for Android 11 and older ([BackdropState.low]): halved four times to a sixteenth of
 * the screen (each step averages 2 x 2 pixels, so edges don't alias into blocks), then doubled twice back to a
 * quarter, which frosted glass stretches 4 times. Doubling in steps rounds off each small pixel's corners, where
 * one 16-times stretch showed them as stair-steps (SHIELD, 0.2.468). Each step draws the one before exactly once:
 * drawing a layer more than once a frame (0.2.471's and 0.2.476's blur taps) makes Android walk everything under
 * it again for every draw, which multiplied up to seconds a frame on the SHIELD.
 */
class LowCopy(val steps: List<GraphicsLayer>) {
    init {
        require(steps.size == 6)
        steps.forEach { it.compositingStrategy = CompositingStrategy.Offscreen }
    }

    /** What glass draws, 4 times larger. */
    val top: GraphicsLayer get() = steps.last()

    /** Records the steps from [source] ([size]: its size in pixels). */
    fun record(scope: DrawScope, source: GraphicsLayer, size: Size) = with(scope) {
        var from = source
        steps.forEachIndexed { i, into ->
            // 1/2, 1/4, 1/8, 1/16, then 1/8 and 1/4 of the source.
            val div = if (i < 4) 2 shl i else 128 shr i
            val by = if (i < 4) 0.5f else 2f
            val src = from
            into.record(size = IntSize(ceil(size.width / div).toInt().coerceAtLeast(1), ceil(size.height / div).toInt().coerceAtLeast(1))) {
                withTransform({ scale(by, by, pivot = Offset.Zero) }) { drawLayer(src) }
            }
            from = into
        }
    }
}

/** The pictures of the Home Screen and of everything: shrunk to this width and blurred (Android 11 and older). */
private const val SnapWidth = 192
private const val SnapRadius = 3

/** At most one picture of a source this often while it keeps changing ([PerfSwitches.frostQuietPictures] off). */
private const val SnapGapMs = 300L

/** A new picture waits until its source has been still this long ([PerfSwitches.frostQuietPictures])... */
private const val SnapQuietMs = 300L

/** ...but no longer than this, for a source that keeps changing (a playing aerial). */
private const val SnapMaxWaitMs = 1500L

/** The second picture, once an overlay's opening has settled ([PerfSwitches.frostSettlePicture]). */
private const val SnapSettleMs = 700L

/**
 * The window copy is used for the first picture only this soon after the glass appears: later, the window's last
 * frame shows the glass's own overlay too far faded in.
 */
private const val WindowCopyLateMs = 60L

/** How long a new picture of the background takes to fade in over the last one. */
private const val BgFadeMs = 350L

/** A banner takes a new picture of what's under it this often while it's up, each fading in over the last. */
private const val TopFollowMs = 400L
private const val TopFadeMs = 250L

/** A picture [BackdropState.prepare] took this recently is the one the opening overlay's glass starts with. */
private const val PreparedFreshMs = 2000L

/** An overlay waits at most this long for [BackdropState.prepare] before it opens anyway. */
private const val PrepareWaitMs = 300L

/** How much of the blurred still frosts lens glass over an aerial on the video layer (the rest is the video). */
private const val LensVideoFrost = 0.20f

/**
 * Width of the blur applied to live backdrops, per material. Liquid Glass's comes to 10 dp (sigma) on a 1080p TV, as
 * inside Prism TV's: Android's blur is 0.57735 x this in pixels, and half a pixel.
 */
fun blurRadiusFor(liquid: Boolean): Dp = if (liquid) 17.dp else 34.dp
