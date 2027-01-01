package com.prismtv.launcher.ui.controlcentre

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import com.prismtv.launcher.ui.components.atLeast
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import com.prismtv.launcher.system.PrismNotification
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import com.prismtv.launcher.ui.glass.LocalLensRest
import com.prismtv.launcher.ui.glass.PerfSwitches
import kotlin.math.roundToInt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.launcher.CC
import com.prismtv.launcher.LauncherViewModel
import com.prismtv.launcher.data.label
import com.prismtv.launcher.ui.home.WeatherGlyph
import com.prismtv.launcher.Overlay
import com.prismtv.launcher.ui.components.Avatar
import com.prismtv.launcher.ui.components.HSpace
import com.prismtv.launcher.ui.components.PIcon
import com.prismtv.launcher.ui.components.PText
import com.prismtv.launcher.ui.components.VSpace
import com.prismtv.launcher.ui.components.lerpF
import com.prismtv.launcher.ui.glass.GlassSource
import com.prismtv.launcher.ui.glass.glass
import com.prismtv.launcher.ui.theme.LocalPrism

private const val ClusterW = 252f
private const val ClusterLeft = 960f - 34f - ClusterW
private const val TilesTop = 44f
private const val Big = 110f
private const val PillW = ClusterW - Big - 7f
private const val PillH = 50f
private const val Gutter = 7f
private const val Circle = 46f
private const val CirclesTop = TilesTop + Big + Gutter + PillH + 9f
private const val NotesTop = CirclesTop + Circle + 36f
private const val NotesHeaderH = 24f
private const val NoteH = 50f
private const val ClearW = 62f
private const val NowTop = CirclesTop + Circle + 38f
private const val NowH = 72f

private val captions = mapOf(
    CC.Memory to "Free Up Memory",
    CC.Screensaver to "Show Screensaver",
    CC.Settings to "TV Settings",
)

/**
 * Control Centre: quick TV controls in floating glass, in the top-right corner. Navigation (Search,
 * Recent Apps, Settings) lives in the sidebar capsule, so nothing here doubles up with it.
 */
@Composable
fun ControlCentre(vm: LauncherViewModel, clock: String) {
    // Android 11 and older: opens once the blurred pictures of Home are ready (frostReady).
    val wanted = vm.overlay == Overlay.ControlCentre
    val visible = com.prismtv.launcher.ui.glass.frostReady(wanted) && wanted
    val tState = animateFloatAsState(if (visible) 1f else 0f, spring(dampingRatio = 0.84f, stiffness = 280f), label = "cc")
    val t by tState
    if (!tState.atLeast(0.002f)) return
    com.prismtv.launcher.ui.glass.HoldSceneCache()
    // While Control Centre is composed, Home may draw its time pill above its layer (PerfSwitches.ccPillAbove).
    val backdrop = com.prismtv.launcher.ui.glass.LocalBackdrop.current
    androidx.compose.runtime.DisposableEffect(backdrop) {
        backdrop.ccShown = true
        onDispose { backdrop.ccShown = false }
    }
    if (com.prismtv.launcher.BuildConfig.DEBUG) androidx.compose.runtime.SideEffect { android.util.Log.d("PrismComp", "cc") }
    // Smart Home keeps its tiles current only while Control Centre shows them.
    val homeOn = vm.homeInControlCentre
    androidx.compose.runtime.DisposableEffect(visible, homeOn) {
        com.prismtv.launcher.home.SmartHome.controlCentre(visible && homeOn)
        onDispose { com.prismtv.launcher.home.SmartHome.controlCentre(false) }
    }
    val theme = LocalPrism.current
    val p = theme.palette
    val net = vm.network
    val f = vm.ccFocus
    // Header and caption sit straight on the dimmed backdrop, not on glass, so they're always white
    // (whatever the Glass Colour) with a soft shadow, over a shade that darkens the corner behind them.
    val ink = Color.White
    val weather = if (vm.prefs.weather) vm.weather else null
    // Wi-Fi's Connection panel unfolds out of its tile while the rest of Control Centre fades back. It
    // starts from wherever focus is when Control Centre opens (closed, except in CI screenshots).
    val netOpen = vm.ccFocus == CC.NetTest || vm.ccFocus == CC.NetSettings
    val netAnim = remember { Animatable(if (netOpen) 1f else 0f) }
    LaunchedEffect(netOpen) { netAnim.animateTo(if (netOpen) 1f else 0f, spring(dampingRatio = 0.86f, stiffness = 320f)) }
    val netShown by remember { derivedStateOf { netAnim.value > 0.002f } }
    // Kids Home: Power, the Sleep Timer and Grown-Ups (Settings, with a grown-up's passcode) only.
    val kids = vm.kidsHome

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = t }
                .background(Color(0xFF1B1C20).copy(alpha = if (p.isDark) 0.46f else 0.30f))
                .background(
                    Brush.radialGradient(
                        listOf(Color.Black.copy(alpha = 0.34f), Color.Transparent),
                        center = Offset(Float.POSITIVE_INFINITY, 0f),
                        // Reaches further with the Home column, so the shade sits behind its tiles too.
                        radius = if (homeOn) 1500f else 1100f,
                    )
                )
        )
        // PerfSwitches.ccSteadyLens: while the cluster zooms, each tile's lens samples the backdrop where the tile
        // rests (its position with the zoom taken out) instead of where this frame puts it, so the lenses aren't
        // re-rendered on every frame. Exactly the resting position once the zoom ends.
        val zoomOrigin = remember { floatArrayOf(Float.NaN, Float.NaN) }
        val lensRest: ((Offset) -> Offset)? = if (PerfSwitches.ccSteadyLens) remember {
            { pos: Offset ->
                val s = lerpF(0.86f, 1f, tState.value) * lerpF(1f, 0.94f, netAnim.value.coerceIn(0f, 1f))
                val ox = zoomOrigin[0]
                val oy = zoomOrigin[1]
                if (s == 1f || s <= 0f || ox.isNaN()) pos
                else Offset((ox + (pos.x - ox) / s).roundToInt().toFloat(), (oy + (pos.y - oy) / s).roundToInt().toFloat())
            }
        } else null
        CompositionLocalProvider(LocalLensRest provides lensRest) {
            Box(
                Modifier
                    .offset(ClusterLeft.dp, 24.dp)
                    .size(ClusterW.dp, 500.dp)
                    // Where the zoom is anchored (the cluster's top-right corner), outside its layer so unzoomed.
                    .onGloballyPositioned {
                        val b = it.boundsInRoot()
                        zoomOrigin[0] = b.right
                        zoomOrigin[1] = b.top
                    }
                    .graphicsLayer {
                        val n = netAnim.value.coerceIn(0f, 1f)
                        alpha = t * (1f - n)
                        val s = lerpF(0.86f, 1f, t) * lerpF(1f, 0.94f, n)
                        scaleX = s
                        scaleY = s
                        transformOrigin = TransformOrigin(1f, 0f)
                    }
            ) {
                // Header: the time pill unfolds into the Control Centre header.
                Row(
                    Modifier
                        .size(ClusterW.dp, 32.dp)
                        .padding(start = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PText(clock, 16.sp, FontWeight.SemiBold, ink, shadow = true, raw = true)
                    if (weather != null) {
                        HSpace(10.dp)
                        WeatherGlyph(weather, 17.dp)
                        HSpace(4.dp)
                        PText(weather.label(vm.prefs.temperatureUnit), 15.sp, FontWeight.SemiBold, ink, shadow = true)
                        if (weather.place.isNotBlank()) {
                            HSpace(6.dp)
                            PText(weather.place, 12.sp, FontWeight.Medium, ink.copy(alpha = 0.78f), shadow = true, raw = true)
                        }
                    }
                    Box(Modifier.weight(1f))
                    Avatar(30.dp, focused = f == CC.Profile)
                }

                Tile(f == CC.Power, Modifier.offset(0.dp, TilesTop.dp).size(Big.dp, Big.dp), RoundedCornerShape(28.dp)) { c ->
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        PIcon(CcIcons.Power, c, 50.dp)
                        VSpace(6.dp)
                        PText("Power", 13.sp, FontWeight.SemiBold, c)
                    }
                }
                if (!kids) PillTile(
                    f == CC.WiFi, Modifier.offset((Big + Gutter).dp, TilesTop.dp),
                    icon = when {
                        net.ethernet -> CcIcons.Ethernet
                        net.connected -> CcIcons.wifiLit(net.bars)
                        else -> CcIcons.WifiOff
                    },
                    on = if (net.connected) OnBlue else null,
                    faint = if (net.connected && !net.ethernet) CcIcons.wifiUnlit(net.bars) else null,
                    title = net.title, subtitle = if (net.connected && !net.ethernet) "On" else net.subtitle,
                )
                // Do Not Disturb under the network, as in Prism TV for Kodi: the moon, purple while it's on.
                if (!kids) PillTile(
                    f == CC.DoNotDisturb, Modifier.offset((Big + Gutter).dp, (TilesTop + PillH + Gutter).dp),
                    icon = CcIcons.Moon,
                    on = if (vm.prefs.doNotDisturb) OnPurple else null,
                    // Kodi's two lines: the whole name doesn't fit one line of the pill.
                    title = "Do Not", subtitle = "Disturb", subtitleStrong = true,
                )
                // Bluetooth where Kodi has Phone (under Power), with the remote's battery when it reports one:
                // amber when low, red when very low.
                val battery = vm.remoteBatteryShown
                if (!kids) PillTile(
                    f == CC.Bluetooth, Modifier.offset(0.dp, (TilesTop + Big + Gutter).dp), width = Big,
                    icon = Icons.Rounded.Bluetooth,
                    on = OnBlue,
                    title = "Bluetooth",
                    // Short enough for the narrow pill; the caption under the circles has the remote's full name.
                    subtitle = if (battery != null) "${battery.percent}%" else "Remotes",
                    subtitleColor = when {
                        battery == null -> null
                        battery.percent <= com.prismtv.launcher.system.RemoteBattery.VeryLowPercent -> Color(0xFFFF453A)
                        battery.percent <= com.prismtv.launcher.system.RemoteBattery.LowPercent -> Color(0xFFFF9F0A)
                        else -> null
                    },
                )
                // Sleep Timer on the right, beside Bluetooth (Kodi's order).
                PillTile(
                    f == CC.Sleep,
                    if (kids) Modifier.offset((Big + Gutter).dp, TilesTop.dp) else Modifier.offset((Big + Gutter).dp, (TilesTop + Big + Gutter).dp),
                    width = PillW,
                    icon = Icons.Rounded.Timer,
                    on = if (vm.sleepMinutes > 0) OnOrange else null,
                    title = "Sleep", subtitle = if (vm.sleepMinutes > 0) vm.sleepLabel() else "Timer", subtitleStrong = vm.sleepMinutes == 0,
                )
                if (kids) PillTile(
                    f == CC.GrownUps, Modifier.offset((Big + Gutter).dp, (TilesTop + PillH + Gutter).dp),
                    icon = Icons.Rounded.Lock, on = null,
                    title = "Grown-Ups", subtitle = "Settings",
                )
                // Kodi's four circles: Free Up Memory (where Kodi refreshes its rows), navigation sounds on/off,
                // Screensaver, the TV's own Settings. Sounds off is Kodi's red: the crossed speaker in red,
                // and focused a red circle with it in white.
                val soundsOff = !vm.prefs.sounds
                val circles = listOf(
                    CC.Memory to Icons.Rounded.Memory,
                    CC.Sounds to if (soundsOff) CcIcons.Mute else CcIcons.Speaker,
                    CC.Screensaver to Icons.Rounded.Landscape,
                    CC.Settings to CcIcons.Gear,
                )
                // Four circles spread evenly under the tiles above.
                val step = (ClusterW - Circle) / (circles.size - 1)
                if (!kids) circles.forEachIndexed { i, (id, icon) ->
                    val off = id == CC.Sounds && soundsOff
                    Tile(
                        f == id,
                        Modifier
                            .offset((step * i).dp, CirclesTop.dp)
                            .size(Circle.dp),
                        CircleShape,
                        focusFill = if (off) OnRed else null,
                    ) { c ->
                        val glyph = if (!off) c else if (f == id) Color.White else OnRed
                        PIcon(icon, glyph, 20.dp, Modifier.align(Alignment.Center)) // the skin's 40 px icon in a 92 px circle
                    }
                }
                // Caption for icon-only controls, like the tvOS focus label.
                // Free Up Memory says what it's doing, then what it freed, in its caption.
                // The profile picture opens Who's Watching? with two or more profiles, else the profile page.
                val caption = when (f) {
                    CC.Memory -> vm.memoryCaption ?: captions[f]
                    CC.Profile -> if (vm.profileList.size >= 2) "Switch Profile" else "Profile"
                    // Bluetooth: the remote's full name and level, or how to turn Remote Battery on (hold OK).
                    CC.Bluetooth -> when {
                        battery != null -> "${battery.name} · ${battery.percent}%"
                        vm.remoteBatteryNeedsAccess -> "Hold OK to Show Remote Battery"
                        vm.prefs.remoteBattery -> vm.remoteBatterySilent.firstOrNull()?.let { com.prismtv.launcher.i18n.I18n.f("%s Doesn't Report Its Battery", it) }
                        else -> null
                    }
                    CC.GrownUps -> "Asks for a Grown-Up's Passcode"
                    CC.Sounds -> if (soundsOff) "Navigation Sounds Off" else "Navigation Sounds On"
                    else -> captions[f]
                }
                PText(
                    caption ?: "", 13.sp, FontWeight.SemiBold, ink,
                    Modifier
                        .offset(0.dp, (if (kids) TilesTop + Big + 12f else CirclesTop + Circle + 12f).dp)
                        .size(ClusterW.dp, 20.dp)
                        .graphicsLayer { alpha = if (caption != null) 1f else 0f },
                    align = TextAlign.Center, shadow = true,
                )
                // Now Playing: what another app is playing, with previous / play-pause / next.
                val np = if (kids) null else vm.nowPlaying
                if (np != null) {
                    NowPlayingTile(
                        np, f,
                        Modifier
                            .offset(0.dp, NowTop.dp)
                            .size(ClusterW.dp, NowH.dp),
                    )
                }
                // Notifications: the latest few, newest first, under a header with a small ✕ (Clear All, as on
                // iOS). Select opens one; Left or Right slides it aside to show Clear; hold OK clears it too.
                val shown = if (kids) 0 else vm.ccNotificationsShown
                if (shown > 0) {
                    val headerTop = if (np != null) NowTop + NowH + Gutter else NotesTop
                    val notesTop = headerTop + NotesHeaderH
                    val more = vm.notifications.size - shown
                    Row(
                        Modifier
                            .offset(0.dp, headerTop.dp)
                            .size(ClusterW.dp, (NotesHeaderH - 4f).dp)
                            .padding(start = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PText("Notifications", 13.sp, FontWeight.SemiBold, ink, shadow = true)
                        if (more > 0) {
                            HSpace(6.dp)
                            PText(com.prismtv.launcher.i18n.I18n.f("%d more", more), 11.sp, FontWeight.Medium, ink.copy(alpha = 0.72f), shadow = true)
                        }
                        Box(Modifier.weight(1f))
                        ClearAllButton(f == CC.ClearAll)
                    }
                    vm.notifications.take(shown).forEachIndexed { i, n ->
                        NotificationTile(
                            n,
                            focused = f == CC.Notification + i,
                            clearing = f == CC.NotificationClear + i,
                            modifier = Modifier
                                .offset(0.dp, (notesTop + i * (NoteH + Gutter)).dp)
                                .size(ClusterW.dp, NoteH.dp),
                        )
                    }
                }
            }
            // Smart Home: Home Assistant's tiles and cameras in a column of their own, to the left. It zooms
            // about the same corner as the cluster, so the steady lens above holds for its tiles too.
            // It fades back with the rest of Control Centre while Wi-Fi's Connection panel is open.
            if (homeOn) Box(Modifier.graphicsLayer { alpha = 1f - netAnim.value.coerceIn(0f, 1f) }) {
                HomeColumn(
                    f, t,
                    left = ClusterLeft - com.prismtv.launcher.home.SmartHomeLayout.Gap - com.prismtv.launcher.home.SmartHomeLayout.ColumnW,
                    clusterRight = ClusterLeft + ClusterW,
                )
            }
        }
        if (netShown) ConnectionPanel(vm, alpha = { (t * netAnim.value).coerceIn(0f, 1f) }, grow = { netAnim.value.coerceIn(0f, 1.05f) })
    }
}

@Composable
internal fun Tile(
    focused: Boolean,
    modifier: Modifier,
    shape: Shape,
    /**
     * Control Centre's glass bends a blurred Home Screen, as tvOS 26's platters blur and refract what's
     * behind them: app icons behind a label soften instead of showing through it. The Clear material
     * keeps its sharp, see-through lens, except on text cards ([soft]: notifications, Now Playing).
     */
    soft: Boolean = false,
    /** Focused, this colour instead of the white focus (Kodi's red circle for sounds off). */
    focusFill: Color? = null,
    content: @Composable BoxScope.(Color) -> Unit,
) {
    val theme = LocalPrism.current
    val p = theme.palette
    val scale by animateFloatAsState(if (focused) 1.07f else 1f, spring(dampingRatio = 0.62f, stiffness = 420f), label = "tile")
    val fg = if (focused) p.textFocused else if (p.isDark) Color.White else p.textPrimary
    // The lens samples the undimmed Home Screen, so the veil carries the scrim's dimming: controls stay
    // legible over busy app grids while still bending what's behind them.
    val tint = theme.overlayVeil(dark = 0.40f, light = 0.56f)
    Box(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .then(
                if (focused) Modifier.shadow(20.dp, shape).background(focusFill ?: theme.controlFocused(), shape)
                else Modifier.glass(shape, tint, GlassSource.Scene, elevation = 6.dp, blurredLens = soft || !theme.clear, bendIn = true)
            )
    ) {
        content(fg)
    }
}

/** Kodi's Control Centre colours for a control that's on (Prism TV for Kodi, Home.xml). */
private val OnBlue = Color(0xFF3088FF)
private val OnOrange = Color(0xFFFF9F0A)
private val OnPurple = Color(0xFF7D7AFF)
private val OnRed = Color(0xFFFF453A)
/** The skin's grey for the Wi-Fi arcs the signal doesn't light, focused or not. */
private val WifiFaint = Color(0x66808080)

/**
 * A toggle's icon as Prism TV for Kodi draws it: bare, in [fg] while off and in its colour ([on]) while
 * on; focused and on, white on a disc of that colour. [disc] is the disc's size; the icon is the skin's
 * 40/52 of it.
 */
@Composable
internal fun ToggleIcon(icon: ImageVector, on: Color?, focused: Boolean, fg: Color, disc: androidx.compose.ui.unit.Dp, faint: ImageVector? = null) {
    Box(
        Modifier
            .size(disc)
            .then(if (focused && on != null) Modifier.background(on, CircleShape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        val size = disc * (40f / 52f)
        if (faint != null) PIcon(faint, WifiFaint, size)
        PIcon(icon, if (on == null) fg else if (focused) Color.White else on, size)
    }
}

/**
 * A pill with an icon, a title and a subtitle, drawn the way Prism TV for Kodi draws its Control Centre
 * toggles: the icon stands bare on the glass, in the pill's ink while off and in its colour ([on]) while
 * on. Focused, the pill turns white; an off icon goes dark with the text, an on icon turns white on a
 * disc of its colour (the only filled circle, and only under focus).
 */
@Composable
private fun PillTile(
    focused: Boolean,
    modifier: Modifier,
    icon: ImageVector,
    /** The control's colour while it's on; null while it's off. */
    on: Color?,
    title: String,
    subtitle: String?,
    width: Float = PillW,
    subtitleStrong: Boolean = false,
    /** A warning colour for the subtitle (the remote's battery running low); the focused tile keeps its ink. */
    subtitleColor: Color? = null,
    /** Parts of the icon drawn under it in the skin's faint grey whatever the state (Wi-Fi's unlit arcs). */
    faint: ImageVector? = null,
) {
    Tile(focused, modifier.size(width.dp, PillH.dp), RoundedCornerShape(50)) { fg ->
        Row(
            Modifier
                .fillMaxSize()
                .padding(start = 8.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The skin's proportions on a 92 px pill: a 52 px disc, a 40 px icon.
            ToggleIcon(icon, on, focused, fg, 28.dp, faint)
            HSpace(6.dp)
            Column {
                PText(title, 12.sp, FontWeight.Medium, fg, lineHeight = 14.sp)
                if (subtitle != null) {
                    PText(
                        subtitle, 11.5.sp, if (subtitleStrong || subtitleColor != null) FontWeight.Medium else FontWeight.Normal,
                        when {
                            subtitleColor != null && !focused -> subtitleColor
                            subtitleStrong || subtitleColor != null -> fg
                            else -> fg.copy(alpha = 0.68f)
                        },
                        lineHeight = 14.sp,
                    )
                }
            }
        }
    }
}

/** The small ✕ above the notifications; focused, it opens out into "Clear All". */
@Composable
private fun ClearAllButton(focused: Boolean) {
    val theme = LocalPrism.current
    val p = theme.palette
    val open by animateFloatAsState(if (focused) 1f else 0f, spring(dampingRatio = 0.78f, stiffness = 420f), label = "clearAll")
    val h = 20f
    val fg = if (focused) p.textFocused else Color.White
    Box(
        Modifier
            .size(lerpF(h, 76f, open).dp, h.dp)
            .then(
                if (focused) Modifier.shadow(10.dp, CircleShape).background(theme.controlFocused(), CircleShape)
                else Modifier.glass(CircleShape, theme.overlayVeil(dark = 0.40f, light = 0.56f), GlassSource.Scene, elevation = 3.dp, blurredLens = !theme.clear, bendIn = true)
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PIcon(CcIcons.Close, fg, 12.dp)
            if (open > 0.02f) {
                HSpace((4f * open).dp)
                PText("Clear All", 10.5.sp, FontWeight.SemiBold, fg, Modifier.graphicsLayer { alpha = open }, maxLines = 1)
            }
        }
    }
}

/**
 * A notification. While [clearing], it slides left to show a Clear button beside it (focused), like
 * swiping one aside on iOS.
 */
@Composable
private fun NotificationTile(n: PrismNotification, focused: Boolean, clearing: Boolean, modifier: Modifier) {
    val slide by animateFloatAsState(if (clearing) 1f else 0f, spring(dampingRatio = 0.82f, stiffness = 420f), label = "noteSlide")
    Box(modifier) {
        if (slide > 0.01f) {
            Tile(
                clearing,
                Modifier
                    .offset((ClusterW - ClearW).dp, 0.dp)
                    .size(ClearW.dp, NoteH.dp)
                    .graphicsLayer {
                        alpha = slide
                        val s = lerpF(0.7f, 1f, slide)
                        scaleX = s
                        scaleY = s
                    },
                RoundedCornerShape(20.dp),
                soft = true,
            ) { c ->
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    PIcon(CcIcons.Close, c, 16.dp)
                    PText("Clear", 11.sp, FontWeight.SemiBold, c)
                }
            }
        }
        NotificationCard(
            n, focused,
            Modifier
                .fillMaxSize()
                .graphicsLayer { translationX = -(ClearW + Gutter).dp.toPx() * slide },
        )
    }
}

@Composable
private fun NotificationCard(n: PrismNotification, focused: Boolean, modifier: Modifier) {
    Tile(focused, modifier, RoundedCornerShape(20.dp), soft = true) { c ->
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val icon = n.icon
            if (icon != null) {
                androidx.compose.foundation.Image(
                    icon, null,
                    Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(8.dp)),
                )
            } else {
                Box(
                    Modifier
                        .size(30.dp)
                        .background(Color(0xFFFF3B30), RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center,
                ) { PIcon(CcIcons.Bell, Color.White, 18.dp) }
            }
            HSpace(10.dp)
            Column(Modifier.weight(1f)) {
                PText(n.title, 12.sp, FontWeight.SemiBold, c, raw = true)
                PText(n.text.ifBlank { n.appLabel }, 11.sp, FontWeight.Normal, c.copy(alpha = 0.72f), raw = true)
            }
        }
    }
}

@Composable
private fun NowPlayingTile(np: com.prismtv.launcher.system.NowPlaying, focus: Int, modifier: Modifier) {
    val theme = LocalPrism.current
    val p = theme.palette
    val fg = if (p.isDark) Color.White else p.textPrimary
    val shape = RoundedCornerShape(22.dp)
    val tint = theme.overlayVeil(dark = 0.40f, light = 0.56f)
    Box(modifier.glass(shape, tint, GlassSource.Scene, elevation = 6.dp, blurredLens = true, bendIn = true)) {
        Row(
            Modifier
                .fillMaxSize()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Artwork (or the app's icon), like the tvOS Now Playing tile.
            val art = np.art ?: np.appIcon
            Box(
                Modifier
                    .size(52.dp)
                    .shadow(6.dp, RoundedCornerShape(10.dp))
                    .clip(RoundedCornerShape(10.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFFFF375F), Color(0xFFBF5AF2)))),
                contentAlignment = Alignment.Center,
            ) {
                if (art != null) {
                    androidx.compose.foundation.Image(
                        art, null, Modifier.fillMaxSize(),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    )
                } else {
                    PIcon(CcIcons.Music, Color.White, 26.dp)
                }
            }
            HSpace(10.dp)
            Column(Modifier.weight(1f)) {
                PText(np.title, 12.sp, FontWeight.SemiBold, fg, lineHeight = 14.sp, raw = true)
                PText(np.subtitle, 11.sp, FontWeight.Normal, fg.copy(alpha = 0.68f), lineHeight = 13.sp, raw = true)
                VSpace(4.dp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MediaButton(CcIcons.Previous, focus == CC.NowPrev)
                    HSpace(6.dp)
                    MediaButton(if (np.playing) CcIcons.Pause else CcIcons.Play, focus == CC.NowPlay)
                    HSpace(6.dp)
                    MediaButton(CcIcons.Next, focus == CC.NowNext)
                }
            }
        }
    }
}

@Composable
private fun MediaButton(icon: ImageVector, focused: Boolean) {
    val theme = LocalPrism.current
    val p = theme.palette
    val scale by animateFloatAsState(if (focused) 1.14f else 1f, spring(dampingRatio = 0.6f, stiffness = 420f), label = "media")
    Box(
        Modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .size(28.dp)
            .then(if (focused) Modifier.shadow(10.dp, CircleShape).background(theme.controlFocused(), CircleShape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        PIcon(icon, if (focused) p.textFocused else if (p.isDark) Color.White else p.textPrimary, 20.dp)
    }
}
