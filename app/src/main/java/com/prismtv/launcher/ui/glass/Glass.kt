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

    /** Everything on screen, including Settings and overlays. Used by dialogs and banners. */
    Full,

    /** The Home Screen, blurred to Settings & Pop-ups Transparency (Settings' own backdrop). */
    SceneUi,
}

val SupportsLiveBlur: Boolean = Build.VERSION.SDK_INT >= 31

/**
 * Holds the live layers that glass surfaces sample from. Each source is recorded once per frame
 * by its host and a blurred twin (RenderEffect, Android 12+) is drawn by every glass surface.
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
) {
    init {
        sceneSharp.compositingStrategy = CompositingStrategy.Offscreen
        fullSharp.compositingStrategy = CompositingStrategy.Offscreen
    }

    /**
     * Android 11 and older, which can't blur live: each source shrunk to a sixteenth of the screen, then softened
     * there ([LowCopy]). Frosted glass draws the soft copy stretched back up, a blur of what is really behind it
     * (the Top Shelf card, the apps, Home under Control Centre or the sidebar, a playing aerial), where it used to
     * show only a pre-blurred copy of the wallpaper picture. Set by the host; empty on Android 12+, where glass
     * blurs live.
     */
    var low: Map<GlassSource, LowCopy> = emptyMap()

    /** Off in Lite Mode (glass keeps the pre-blurred picture, and nothing extra is rendered). */
    var lowEnabled = true

    /** The soft sixteenth-size copy frosted glass stretches for [source] (Settings' backdrop is the scene's). */
    fun lowOf(source: GlassSource): GraphicsLayer? =
        if (!lowEnabled) null else low[lowKey(source)]?.soft

    private fun lowKey(source: GlassSource) = if (source == GlassSource.SceneUi) GlassSource.Scene else source

    /**
     * How many glass surfaces on screen draw each source's small copy. A source renders its copy only while
     * one does: re-rendering it on every frame of Home (or of Home under Control Centre) cost the SHIELD frames.
     */
    private val lowUse = mapOf(
        GlassSource.Background to mutableIntStateOf(0),
        GlassSource.Scene to mutableIntStateOf(0),
        GlassSource.Full to mutableIntStateOf(0),
    )

    /** Whether a glass surface on screen draws [source]'s small copy (read while drawing: a change redraws). */
    fun lowUsed(source: GlassSource): Boolean = (lowUse[lowKey(source)]?.intValue ?: 0) > 0

    internal fun useLow(source: GlassSource, by: Int) {
        lowUse[lowKey(source)]?.let { it.intValue += by }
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

    /** Control Centre is composed (opening, open or closing); see [PerfSwitches.ccPillAbove]. */
    var ccShown by mutableStateOf(false)

    /** The Home Screen time pill's fade, shared with its stand-in above the Home Screen's layer. */
    var pillAlpha: androidx.compose.runtime.State<Float>? = null

    fun blurred(source: GlassSource): GraphicsLayer = when (source) {
        GlassSource.Background -> bgBlur
        GlassSource.Scene -> sceneBlur
        GlassSource.Full -> fullBlur
        GlassSource.SceneUi -> sceneUiBlur
    }

    /** The source's offscreen copy, or its own layer (the background is a single image: cheap to replay). */
    fun copyOf(source: GlassSource): GraphicsLayer? = when (source) {
        GlassSource.Background -> null
        GlassSource.Scene, GlassSource.SceneUi -> sceneSharp
        GlassSource.Full -> fullSharp
    }

    /** What the Liquid Glass approximation draws through: the copy when there is one. */
    fun sharp(source: GlassSource): GraphicsLayer = copyOf(source)?.takeIf { sharpCopies } ?: raw(source)

    fun raw(source: GlassSource): GraphicsLayer = when (source) {
        GlassSource.Background -> bg
        GlassSource.Scene -> scene
        GlassSource.Full -> full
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

/** Records this node's content into [source]'s layer (and its blurred twin) and draws it. */
fun Modifier.backdropSource(state: BackdropState, source: GlassSource): Modifier = this.drawWithContent {
    // Debug builds: CI counts how often each source is re-recorded (each one re-renders its copy and blur).
    if (com.prismtv.launcher.BuildConfig.DEBUG) android.util.Log.d("PrismDraw", source.name)
    val layer = state.raw(source)
    val blurLayer = state.blurred(source)
    val copy = state.copyOf(source)
    val low = if (state.lowEnabled && state.lowUsed(source)) state.low[source] else null
    layer.record { this@drawWithContent.drawContent() }
    // The copy Liquid Glass draws through: rendered only in frames where something draws it.
    copy?.record { drawLayer(layer) }
    // While frosted glass on Android 11 draws this source's small copy, the source is drawn on screen from its
    // rendered copy, and the small copy is made from that same picture: drawn from the source itself, the whole
    // Home Screen was drawn twice in each frame that changed it (and drawn again from scratch for the copy).
    drawLayer(if (low != null && copy != null) copy else layer)
    blurLayer.record { drawLayer(layer) }
    // Settings blurs the same scene with its own radius. Recording is a single draw op; the blur
    // itself only runs in frames where Settings actually draws it.
    if (source == GlassSource.Scene) state.sceneUiBlur.record { drawLayer(layer) }
    if (low != null) low.record(this, copy ?: layer, size)
}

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
     * sharp icons. Every surface shares the source's one blurred layer (Android 12+ keeps its blurred
     * result until the source changes); before Android 12 it's the pre-blurred artwork.
     */
    blurredLens: Boolean = false,
): Modifier = composed {
    val theme = LocalPrism.current
    val backdrop = LocalBackdrop.current
    // Lite Mode draws every glass as frosted over pre-blurred artwork: no live blur, no refraction.
    val lite = theme.lite
    val liquid = theme.liquid && !lite
    val liveBlur = SupportsLiveBlur && !lite
    // Without live blur, frosted pop-ups over everything were drawn solid; with a small copy of the screen to
    // stretch they're frosted like the rest.
    val reduce = theme.reduceTransparency || (!liquid && !liveBlur && source == GlassSource.Full && (lite || backdrop.lowOf(source) == null))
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
            val margin = strength + 4.dp.toPx()
            // Corner radius in px, for the shader's rounded-rect model.
            val radius = when (outline) {
                is Outline.Rounded -> outline.roundRect.topLeftCornerRadius.x
                else -> 0f
            }
            val useShader = liquid && lens && !frosted && SupportsLensShader && gpuOk && !backdrop.lensSuspended
            val lensEffect = if (useShader) {
                LensShader.effect(size.width, size.height, margin, radius, bevel, strength, isDark)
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
                // else the lens draws opaque on top, so this only shows where the video does.
                fun DrawScope.frostOverVideo() {
                    if (com.prismtv.launcher.aerial.AerialVideoLayer.player == null) return
                    translate(-origin.x, -origin.y) { drawStill(LensVideoFrost) }
                }

                fun DrawScope.drawBlurred(d: Float = 0f) {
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
                            drawLayer(backdrop.blurred(source))
                        } else if (!lite && backdrop.lowOf(source) != null) {
                            // Android 11 and older (the SHIELD) can't blur live. The pre-blurred wallpaper picture alone
                            // showed none of what was really behind the glass (the Top Shelf card, the apps, Home under
                            // Control Centre or Settings, a playing aerial). The sixteenth-size copy of the source
                            // stretched back up, softened at that size first (LowCopy), is a blur of it; over the
                            // background a little of the still is laid on top.
                            withTransform({ scale(16f, 16f, pivot = Offset.Zero) }) { drawLayer(backdrop.lowOf(source)!!) }
                            if (source == GlassSource.Background) drawStill(LowCopyStill)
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
                                drawBlurred(strength * 0.30f)
                                drawRect(tint)
                            }
                        }
                    }
                    useShader -> {
                        lensLayer.renderEffect = lensEffect
                        lensLayer.record(size = layerSize) {
                            translate(-origin.x + margin, -origin.y + margin) {
                                drawLayer(if (blurredLens) backdrop.blurred(source) else backdrop.sharp(source))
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
                                if (gpuOk) drawBlurred(strength * 0.40f)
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
                                    if (liveBlur) drawBlurred(strength * 0.40f) else drawRaw(strength * 0.30f, strength * 0.30f)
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

/** How much of the blurred still frosted glass draws over an aerial on the video layer (the rest is the moving video). */
private const val FrostedVideoStill = 0.5f

/** How much of the blurred still goes over the stretched small copy of a playing aerial (Android 11 and older). */
private const val LowCopyStill = 0.25f

/**
 * A source's small copy for Android 11 and older ([BackdropState.low]), in three pictures: [quarter] (a quarter of
 * the screen each way), [sixteenth], and [soft], the sixteenth blurred. Each step down draws its source five times,
 * at its centre and one source pixel off diagonally, stacked at alpha 1, 1/2, 1/3, 1/4, 1/5 so all five weigh the
 * same; each draw's bilinear read averages 2 x 2 pixels, so a step averages the 4 x 4 pixels it shrinks, and text
 * and hard edges don't alias into blocks. [soft] is the sixteenth drawn the same way at half a pixel off (a tent
 * blur): stretched up 16 times, the sixteenth alone showed its pixels as stair-steps (SHIELD, 0.2.468).
 * The off-centre draws are [taps], four for each picture, which only carry an offset and an alpha (ModulateAlpha:
 * no picture of their own). Three pictures instead of nine (0.2.471, which halved four times) and the screen drawn
 * once instead of twice made Control Centre on frosted glass drop frames on the SHIELD.
 */
class LowCopy(val quarter: GraphicsLayer, val sixteenth: GraphicsLayer, val soft: GraphicsLayer, val taps: List<GraphicsLayer>) {
    init {
        require(taps.size == 12)
        listOf(quarter, sixteenth, soft).forEach { it.compositingStrategy = CompositingStrategy.Offscreen }
        taps.forEachIndexed { i, t ->
            val k = i % 4
            val d = if (i < 8) 1f else 0.5f
            t.compositingStrategy = CompositingStrategy.ModulateAlpha
            t.alpha = 1f / (k + 2)
            t.translationX = if (k % 2 == 0) -d else d
            t.translationY = if (k < 2) -d else d
        }
    }

    /** Records the three pictures from [source] ([size]: its size in pixels). */
    fun record(scope: DrawScope, source: GraphicsLayer, size: Size) = with(scope) {
        val q = IntSize((size.width / 4f).roundToInt().coerceAtLeast(1), (size.height / 4f).roundToInt().coerceAtLeast(1))
        val s = IntSize((size.width / 16f).roundToInt().coerceAtLeast(1), (size.height / 16f).roundToInt().coerceAtLeast(1))
        step(quarter, source, taps.subList(0, 4), q, IntSize(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1)), 0.25f)
        step(sixteenth, quarter, taps.subList(4, 8), s, q, 0.25f)
        step(soft, sixteenth, taps.subList(8, 12), s, s, 1f)
    }

    private fun DrawScope.step(into: GraphicsLayer, from: GraphicsLayer, fromTaps: List<GraphicsLayer>, size: IntSize, fromSize: IntSize, by: Float) {
        fromTaps.forEach { it.record(size = fromSize) { drawLayer(from) } }
        into.record(size = size) {
            withTransform({ if (by != 1f) scale(by, by, pivot = Offset.Zero) }) {
                drawLayer(from)
                fromTaps.forEach { drawLayer(it) }
            }
        }
    }
}

/** How much of the blurred still frosts lens glass over an aerial on the video layer (the rest is the video). */
private const val LensVideoFrost = 0.20f

/** Width of the blur applied to live backdrops, per material. */
fun blurRadiusFor(liquid: Boolean): Dp = if (liquid) 22.dp else 34.dp
