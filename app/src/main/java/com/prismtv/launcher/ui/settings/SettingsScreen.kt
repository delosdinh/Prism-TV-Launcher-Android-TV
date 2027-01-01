package com.prismtv.launcher.ui.settings

import androidx.compose.animation.AnimatedContent
import com.prismtv.launcher.ui.components.atLeast
import com.prismtv.launcher.ui.glass.glass
import com.prismtv.launcher.ui.glass.GlassSource
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.SortByAlpha
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.ViewCarousel
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.DeviceThermostat
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material.icons.rounded.Spellcheck
import androidx.compose.material.icons.automirrored.rounded.ShortText
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.automirrored.rounded.Input
import androidx.compose.material.icons.rounded.SettingsBackupRestore
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Recommend
import androidx.compose.material.icons.rounded.Panorama
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.HighlightOff
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DeveloperMode
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.ManageAccounts
import androidx.compose.material.icons.rounded.PhonelinkErase
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.FilterQuality
import com.prismtv.launcher.companion.PhoneCompanion
import com.prismtv.launcher.ui.components.Avatar
import com.prismtv.launcher.ui.components.AvatarLook
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.HdrOn
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.Opacity
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.HourglassBottom
import androidx.compose.material.icons.rounded.ChildCare
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Timelapse
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.launcher.LauncherViewModel
import com.prismtv.launcher.Overlay
import com.prismtv.launcher.SettingsPage
import com.prismtv.launcher.SettingsRow
import com.prismtv.launcher.data.LauncherApp
import com.prismtv.launcher.ui.FocusMotion
import com.prismtv.launcher.ui.HomeLayout
import com.prismtv.launcher.ui.LocalFocusMotion
import com.prismtv.launcher.ui.components.AppArtwork
import com.prismtv.launcher.ui.components.HSpace
import com.prismtv.launcher.ui.components.PIcon
import com.prismtv.launcher.ui.components.PText
import com.prismtv.launcher.ui.components.PrismLogo
import com.prismtv.launcher.ui.components.PrismLogoMark
import com.prismtv.launcher.ui.components.VSpace
import com.prismtv.launcher.ui.components.lerpF
import com.prismtv.launcher.ui.home.GridTile
import com.prismtv.launcher.ui.theme.LocalPrism
import com.prismtv.launcher.ui.theme.PrismPalette
import kotlinx.coroutines.delay

private val RowShape = RoundedCornerShape(12.dp)
private const val RowH = 40f
private const val RowGap = 6f
private const val HeaderH = 30f
private const val ViewportH = 404f

/** tvOS-style Settings: device artwork on the left, a focused list on the right. */
@Composable
fun SettingsScreen(vm: LauncherViewModel) {
    // Android 11 and older: opens once the blurred pictures of Home are ready (frostReady).
    val wanted = vm.overlay == Overlay.Settings
    val visible = com.prismtv.launcher.ui.glass.frostReady(wanted) && wanted
    val tState = animateFloatAsState(if (visible) 1f else 0f, spring(dampingRatio = 0.9f, stiffness = 320f), label = "settings")
    val t by tState
    if (!tState.atLeast(0.002f)) return
    com.prismtv.launcher.ui.glass.HoldSceneCache()
    if (com.prismtv.launcher.BuildConfig.DEBUG) androidx.compose.runtime.SideEffect { android.util.Log.d("PrismComp", "settings") }
    val theme = LocalPrism.current
    val p = theme.palette
    val page = vm.settingsStack.last()

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = t
                val s = lerpF(1.04f, 1f, t)
                scaleX = s
                scaleY = s
            }
            // Settings are always frosted glass over the Home Screen, whatever the material; Settings Background
            // sets the blur (SceneUi) and the tint, or leaves the Home Screen out (Plain).
            .then(
                if (theme.ui == com.prismtv.launcher.data.UiTransparency.Plain) Modifier.background(theme.settingsVeil())
                else Modifier.glass(
                    RectangleShape,
                    theme.settingsVeil(),
                    GlassSource.SceneUi, rimStrength = 0f, lens = false, frosted = true,
                )
            )
            .drawBehind {
                drawRect(
                    Brush.radialGradient(
                        listOf(p.bgAccent.copy(alpha = 0.35f), Color.Transparent),
                        center = Offset(size.width * 0.24f, size.height * 0.5f),
                        radius = size.width * 0.5f,
                    )
                )
            }
    ) {
        AnimatedContent(
            targetState = page,
            transitionSpec = {
                val forward = targetState.ordinal >= initialState.ordinal
                (fadeIn(tween(260)) + slideInHorizontally(tween(320)) { w -> if (forward) w / 10 else -w / 10 })
                    .togetherWith(fadeOut(tween(180)) + slideOutHorizontally(tween(260)) { w -> if (forward) -w / 10 else w / 10 })
            },
            label = "settingsPage",
        ) { pg ->
            if (pg == SettingsPage.TextSize) {
                TextSizePage(vm, p)
                return@AnimatedContent
            }
            SmartHomeEffects(pg, vm.smartHomeTarget)
            if (pg in com.prismtv.launcher.SliderPages) {
                LookSliderPage(vm, pg, p)
                return@AnimatedContent
            }
            Box(Modifier.fillMaxSize()) {
                PText(
                    vm.pageTitle(pg), 26.sp, FontWeight.SemiBold, p.textPrimary,
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 30.dp),
                )
                val rows = vm.settingsRows(pg)
                val focus = (vm.settingsFocus[pg] ?: 0).coerceIn(0, (rows.size - 1).coerceAtLeast(0))
                // Phone Companion's code: the server listens and a code is valid only while this page shows.
                if (pg == SettingsPage.PhoneCompanion) {
                    DisposableEffect(Unit) {
                        PhoneCompanion.showCode(true)
                        onDispose { PhoneCompanion.showCode(false) }
                    }
                }
                // Each tab has its own glyph; on the main list it follows focus, like tvOS.
                val art: Any = when (pg) {
                    SettingsPage.Root, SettingsPage.Appearance, SettingsPage.HomeScreen, SettingsPage.Keyboard,
                    SettingsPage.Screensaver, SettingsPage.Access, SettingsPage.Closing, SettingsPage.Shizuku, SettingsPage.HomeApp,
                    SettingsPage.RemoteButtons, SettingsPage.RemoteButton, SettingsPage.ScreenTime ->
                        rows.getOrNull(focus)?.let { if (it.id == "profile") vm.avatarLook else glyphFor(it.id) } ?: pageGlyph(pg)
                    SettingsPage.Apps, SettingsPage.WidgetApps, SettingsPage.Startup, SettingsPage.Restrictions, SettingsPage.Inputs,
                    SettingsPage.RemoteAction, SettingsPage.Storage ->
                        rows.getOrNull(focus)?.app ?: rows.getOrNull(focus)?.let { glyphFor(it.id) } ?: pageGlyph(pg)
                    SettingsPage.Banner -> rows.getOrNull(focus)?.let { vm.bannerPreview(it.id) } ?: pageGlyph(pg)
                    SettingsPage.ScreensaverPictures -> rows.getOrNull(focus)?.let { vm.picturePreview(it.id) } ?: pageGlyph(pg)
                    SettingsPage.Profiles -> rows.getOrNull(focus)?.let { vm.profileListPreview(it.id) } ?: pageGlyph(pg)
                    SettingsPage.Wallpaper -> rows.getOrNull(focus)?.let { vm.wallpaperPreview(it.id) } ?: pageGlyph(pg)
                    SettingsPage.Profile -> rows.getOrNull(focus)?.let { vm.profilePreview(it.id) } ?: vm.avatarLook
                    SettingsPage.PhoneCompanion -> PhoneCompanion.pairingUrl?.let { QrArt(it) } ?: pageGlyph(pg)
                    SettingsPage.StorageApp -> vm.storageArt() ?: pageGlyph(pg)
                    // Sign In: the QR code for the phone, whatever's focused.
                    SettingsPage.SmartHomeSignIn -> com.prismtv.launcher.home.SmartHome.pairing ?: pageGlyph(pg)
                    else -> pageGlyph(pg)
                }
                PageArt(
                    art,
                    Modifier
                        .offset(126.dp, 156.dp)
                        .size(228.dp),
                    p,
                )
                // What the focused setting does, under its artwork (as on tvOS).
                androidx.compose.animation.Crossfade(
                    (if (pg == SettingsPage.PhoneCompanion) PhoneCompanion.problem else null) ?: settingsHelp(pg, rows.getOrNull(focus)?.id),
                    Modifier
                        .offset(80.dp, 404.dp)
                        .width(320.dp),
                    animationSpec = tween(220),
                    label = "settingsHelp",
                ) { text ->
                    if (text != null) {
                        PText(
                            text, 13.sp, FontWeight.Normal, p.textSecondary,
                            // Six lines: German and French run about a third longer than English.
                            Modifier.fillMaxWidth(), maxLines = 6, align = TextAlign.Center, lineHeight = 18.sp,
                        )
                    }
                }
                SettingsList(
                    rows = rows,
                    focus = if (pg == page) focus else -1,
                    modifier = Modifier
                        .offset(458.dp, 96.dp)
                        .size(456.dp, ViewportH.dp),
                )
            }
        }
    }
}

/** A Settings tab's glyph: a white symbol on a coloured, gently lit tile (iOS / tvOS style). */
private data class Glyph(val icon: ImageVector, val top: Color, val bottom: Color)

/** Marker for the Prism TV logo tile. */
internal object LogoGlyph

/** Phone Companion's pairing code, drawn as a QR code. */
private data class QrArt(val url: String)

private fun glyph(icon: ImageVector, top: Long, bottom: Long) = Glyph(icon, Color(top), Color(bottom))

private val Glyphs: Map<String, Glyph> = mapOf(
    "appearance" to glyph(Icons.Rounded.Palette, 0xFF7D7AFF, 0xFF4B48D6),
    "material" to glyph(Icons.Rounded.Opacity, 0xFF64D2FF, 0xFF1A8CFF),
    "colour" to glyph(Icons.Rounded.Palette, 0xFF7D7AFF, 0xFF4B48D6),
    "glassColour" to glyph(Icons.Rounded.ColorLens, 0xFFFF9F0A, 0xFFE06A00),
    "uiBlur" to glyph(Icons.Rounded.Opacity, 0xFF5AA9FF, 0xFF1A6CE0),
    "home" to glyph(Icons.Rounded.Dashboard, 0xFF3D9BFF, 0xFF0A5FE0),
    "screensaver" to glyph(Icons.Rounded.Landscape, 0xFF4CD0DF, 0xFF1C8AA6),
    "sounds" to glyph(Icons.AutoMirrored.Rounded.VolumeUp, 0xFFFF6482, 0xFFE0264A),
    "apps" to glyph(Icons.Rounded.Apps, 0xFF4CD964, 0xFF239B3E),
    "usage" to glyph(Icons.Rounded.History, 0xFFFFB340, 0xFFE07A0B),
    "a11y" to glyph(Icons.Rounded.SettingsRemote, 0xFF9C9CA3, 0xFF5E5E64),
    "homeOverride" to glyph(Icons.Rounded.Home, 0xFF8E8BFF, 0xFF5E5BDA),
    "startup" to glyph(Icons.Rounded.PowerSettingsNew, 0xFF4CD964, 0xFF239B3E),
    "sleep" to glyph(Icons.Rounded.Timer, 0xFFC27BFF, 0xFF8A3FD1),
    "about" to glyph(Icons.Rounded.Info, 0xFF9C9CA3, 0xFF5E5E64),
    "pro" to glyph(Icons.Rounded.WorkspacePremium, 0xFFFFC94D, 0xFFE08A00),
    "pro:buy" to glyph(Icons.Rounded.WorkspacePremium, 0xFFFFC94D, 0xFFE08A00),
    "pro:status" to glyph(Icons.Rounded.WorkspacePremium, 0xFFFFC94D, 0xFFE08A00),
    "pro:restore" to glyph(Icons.Rounded.WorkspacePremium, 0xFFFFC94D, 0xFFE08A00),
    "restart" to glyph(Icons.Rounded.RestartAlt, 0xFF9C9CA3, 0xFF5E5E64),
    "reset" to glyph(Icons.Rounded.Restore, 0xFFFF6961, 0xFFD63A31),
    "upd:check" to glyph(com.prismtv.launcher.ui.components.PrismIcons.TvUpdate, 0xFF5AC8FA, 0xFF0A6CFF),
    "update" to glyph(com.prismtv.launcher.ui.components.PrismIcons.TvUpdate, 0xFF5AC8FA, 0xFF0A6CFF),
    "ss:range" to glyph(Icons.Rounded.HdrOn, 0xFFFFC94D, 0xFFE08A00),
    "kbColour" to glyph(Icons.Rounded.Keyboard, 0xFF9C9CA3, 0xFF5E5E64),
    "textSize" to glyph(Icons.Rounded.FormatSize, 0xFF3D9BFF, 0xFF0A5FE0),
    "reduce" to glyph(Icons.Rounded.Contrast, 0xFF3D9BFF, 0xFF0A5FE0),
    "notif" to glyph(Icons.Rounded.Notifications, 0xFFFF6961, 0xFFD63A31),
    "widgets" to glyph(Icons.Rounded.Widgets, 0xFF5E5CE6, 0xFF3634A3),
    "media" to glyph(Icons.Rounded.VideoLibrary, 0xFFFF9F0A, 0xFFE0500A),
    "wallpaper" to glyph(Icons.Rounded.Wallpaper, 0xFF4CD0DF, 0xFF1C8AA6),
    "topShelf" to glyph(Icons.Rounded.ViewCarousel, 0xFFFF9F0A, 0xFFE06A00),
    "keyboard" to glyph(Icons.Rounded.Keyboard, 0xFF9C9CA3, 0xFF5E5E64),
    "language" to glyph(Icons.Rounded.Language, 0xFF3D9BFF, 0xFF0A5FE0),
    "kb:system" to glyph(Icons.Rounded.Keyboard, 0xFF3D9BFF, 0xFF0A5FE0),
    "kb:autocorrect" to glyph(Icons.Rounded.Spellcheck, 0xFF4CD964, 0xFF239B3E),
    "kbLangs" to glyph(Icons.Rounded.Language, 0xFF5AC8FA, 0xFF0A6CFF),
    "kb:predictive" to glyph(Icons.AutoMirrored.Rounded.ShortText, 0xFF5E5CE6, 0xFF3634A3),
    "kb:mic" to glyph(Icons.Rounded.Mic, 0xFFFF6482, 0xFFE0264A),
    "wobble" to glyph(Icons.Rounded.Animation, 0xFF8E8BFF, 0xFF5E5BDA),
    "tilt" to glyph(Icons.Rounded.Animation, 0xFF8E8BFF, 0xFF5E5BDA),
    "logos" to glyph(Icons.Rounded.Title, 0xFFFF9F0A, 0xFFE06A00),
    "wp:shuffle" to glyph(Icons.Rounded.Shuffle, 0xFF4CD0DF, 0xFF1C8AA6),
    "w:order" to glyph(Icons.Rounded.SwapVert, 0xFF5E5CE6, 0xFF3634A3),
    "pf:name" to glyph(Icons.Rounded.Badge, 0xFF3D9BFF, 0xFF0A5FE0),
    "pf:google" to glyph(Icons.Rounded.ManageAccounts, 0xFF5AC8FA, 0xFF0A6CFF),
    "ui:High" to glyph(Icons.Rounded.Opacity, 0xFF64D2FF, 0xFF1A8CFF),
    "ui:Medium" to glyph(Icons.Rounded.Opacity, 0xFF5AA9FF, 0xFF1A6CE0),
    "ui:Low" to glyph(Icons.Rounded.Opacity, 0xFF7C86A8, 0xFF4A5170),
    "lite" to glyph(Icons.Rounded.Speed, 0xFF4CD964, 0xFF239B3E),
    "ss:media" to glyph(Icons.Rounded.MusicNote, 0xFFFF6482, 0xFFE0264A),
    "startupApp" to glyph(Icons.Rounded.RocketLaunch, 0xFFFF9F0A, 0xFFE06A00),
    "inputs" to glyph(Icons.AutoMirrored.Rounded.Input, 0xFF5AC8FA, 0xFF0A6CFF),
    "backup" to glyph(Icons.Rounded.SettingsBackupRestore, 0xFF4CD964, 0xFF239B3E),
    "iconPack" to glyph(Icons.Rounded.Style, 0xFFFF6482, 0xFFE0264A),
    "banner" to glyph(Icons.Rounded.Image, 0xFFFF9F0A, 0xFFE06A00),
    "profiles" to glyph(Icons.Rounded.Groups, 0xFF3D9BFF, 0xFF0A5FE0),
    "restrictions" to glyph(Icons.Rounded.Lock, 0xFFFF9F0A, 0xFFE06A00),
    "kbLayout" to glyph(Icons.Rounded.SortByAlpha, 0xFF9C9CA3, 0xFF5E5E64),
    "kbField" to glyph(Icons.Rounded.TextFields, 0xFF9C9CA3, 0xFF5E5E64),
    "ss:pictures" to glyph(Icons.Rounded.PhotoLibrary, 0xFFFFCC00, 0xFFFF9500),
    "acc:photos" to glyph(Icons.Rounded.PhotoLibrary, 0xFFFFCC00, 0xFFFF9500),
    "access" to glyph(Icons.Rounded.PrivacyTip, 0xFF3D9BFF, 0xFF0A5FE0),
    "recs" to glyph(Icons.Rounded.Recommend, 0xFF3D9BFF, 0xFF0A5FE0),
    "hero" to glyph(Icons.Rounded.Panorama, 0xFF5AC8FA, 0xFF0A6CFF),
    "source" to glyph(Icons.Rounded.Collections, 0xFFFF9F0A, 0xFFE06A00),
    "autorotate" to glyph(Icons.Rounded.Autorenew, 0xFF4CD964, 0xFF239B3E),
    "ss:show" to glyph(Icons.Rounded.PlayCircle, 0xFF5AC8FA, 0xFF0091FF),
    "ss:after" to glyph(Icons.Rounded.Timer, 0xFF9C9CA3, 0xFF5E5E64),
    "ss:source" to glyph(Icons.Rounded.Landscape, 0xFF64D2FF, 0xFF1A8FB8),
    "ss:location" to glyph(Icons.Rounded.Place, 0xFFFF6961, 0xFFD63A31),
    "ss:quality" to glyph(Icons.Rounded.HighQuality, 0xFFBF5AF2, 0xFF8E2DC4),
    "ss:save" to glyph(Icons.Rounded.DownloadForOffline, 0xFF4CD964, 0xFF239B3E),
    "closing" to glyph(Icons.Rounded.HighlightOff, 0xFFFF6961, 0xFFD63A31),
    "cl:full" to glyph(Icons.Rounded.HighlightOff, 0xFFFF6961, 0xFFD63A31),
    "cl:using" to glyph(Icons.Rounded.Tune, 0xFF9C9CA3, 0xFF5E5E64),
    "cl:shizuku" to glyph(Icons.Rounded.Terminal, 0xFF5AC8FA, 0xFF0A6CFF),
    "cl:a11y" to glyph(Icons.Rounded.SettingsRemote, 0xFF9C9CA3, 0xFF5E5E64),
    "cl:root" to glyph(Icons.Rounded.AdminPanelSettings, 0xFF4CD964, 0xFF239B3E),
    "sz:install" to glyph(Icons.Rounded.Download, 0xFF5AC8FA, 0xFF0A6CFF),
    "sz:debug" to glyph(Icons.Rounded.DeveloperMode, 0xFF9C9CA3, 0xFF5E5E64),
    "sz:start" to glyph(Icons.Rounded.PlayArrow, 0xFF4CD964, 0xFF239B3E),
    "sz:allow" to glyph(Icons.Rounded.VerifiedUser, 0xFFFF9F0A, 0xFFE06A00),
    "sz:boot" to glyph(Icons.Rounded.PowerSettingsNew, 0xFF4CD964, 0xFF239B3E),
    "sz:open" to glyph(Icons.Rounded.Terminal, 0xFF5AC8FA, 0xFF0A6CFF),
    "homeApp" to glyph(Icons.Rounded.Home, 0xFF3D9BFF, 0xFF0A5FE0),
    // The setup tour's rows.
    "tour:home" to glyph(Icons.Rounded.Home, 0xFF3D9BFF, 0xFF0A5FE0),
    "tour:goto:Home" to glyph(Icons.Rounded.Home, 0xFF3D9BFF, 0xFF0A5FE0),
    "tour:a11yForMe" to glyph(Icons.Rounded.SettingsRemote, 0xFF9C9CA3, 0xFF5E5E64),
    "tour:a11yOpen" to glyph(Icons.Rounded.SettingsRemote, 0xFF9C9CA3, 0xFF5E5E64),
    "tour:a11yPlay" to glyph(Icons.Rounded.SettingsRemote, 0xFF9C9CA3, 0xFF5E5E64),
    "tour:goto:Power" to glyph(Icons.Rounded.SettingsRemote, 0xFF9C9CA3, 0xFF5E5E64),
    "tour:allowAll" to glyph(Icons.Rounded.VerifiedUser, 0xFF4CD964, 0xFF239B3E),
    "tour:goto:Access:notif" to glyph(Icons.Rounded.Notifications, 0xFFFF6961, 0xFFD63A31),
    "tour:goto:Access:recs" to glyph(Icons.Rounded.Recommend, 0xFF3D9BFF, 0xFF0A5FE0),
    "tour:goto:Access:usage" to glyph(Icons.Rounded.History, 0xFFFFB340, 0xFFE07A0B),
    "pro:invite" to glyph(Icons.Rounded.WorkspacePremium, 0xFFFFC94D, 0xFFE08A00),
    "ha:prism" to glyph(Icons.Rounded.Home, 0xFF3D9BFF, 0xFF0A5FE0),
    "ha:stock" to glyph(Icons.Rounded.Dashboard, 0xFF9C9CA3, 0xFF5E5E64),
    "ha:restore" to glyph(Icons.Rounded.Restore, 0xFFFF9F0A, 0xFFE06A00),
    "remote" to glyph(Icons.Rounded.SettingsRemote, 0xFFB66CFF, 0xFF7B2FD6),
    "cl:recents" to glyph(Icons.Rounded.Dashboard, 0xFF9C9CA3, 0xFF5E5E64),
    "rb:a11y" to glyph(Icons.Rounded.SettingsRemote, 0xFF9C9CA3, 0xFF5E5E64),
    "rb:homeHold" to glyph(Icons.Rounded.Home, 0xFF3D9BFF, 0xFF0A5FE0),
    "rb:add" to glyph(Icons.Rounded.AddCircle, 0xFF34C759, 0xFF1E9E40),
    "rb:btn" to glyph(Icons.Rounded.SettingsRemote, 0xFFB66CFF, 0xFF7B2FD6),
    "rbe:press" to glyph(Icons.Rounded.TouchApp, 0xFFB66CFF, 0xFF7B2FD6),
    "rbe:hold" to glyph(Icons.Rounded.Timer, 0xFFC27BFF, 0xFF8A3FD1),
    "rbe:remove" to glyph(Icons.Rounded.Restore, 0xFFFF9F0A, 0xFFE06A00),
    "rb:battery" to glyph(Icons.Rounded.BatteryStd, 0xFF34C759, 0xFF1E9E40),
    "acc:bt" to glyph(Icons.Rounded.Bluetooth, 0xFF3D9BFF, 0xFF0A5FE0),
    "pr:screentime" to glyph(Icons.Rounded.HourglassBottom, 0xFF7D7AFF, 0xFF4B3FD6),
    "pr:kids" to glyph(Icons.Rounded.ChildCare, 0xFFFFC94D, 0xFFE08A00),
    "st:limit" to glyph(Icons.Rounded.HourglassBottom, 0xFF7D7AFF, 0xFF4B3FD6),
    "st:downtime" to glyph(Icons.Rounded.Bedtime, 0xFF5E5CE6, 0xFF3634A3),
    "st:used" to glyph(Icons.Rounded.BarChart, 0xFF7D7AFF, 0xFF4B3FD6),
    "st:left" to glyph(Icons.Rounded.Timelapse, 0xFF7D7AFF, 0xFF4B3FD6),
    "st:passcode" to glyph(Icons.Rounded.Lock, 0xFFFF9F0A, 0xFFE06A00),
    "bannersOver" to glyph(Icons.Rounded.NotificationsActive, 0xFFFF6961, 0xFFD63A31),
    "snapshots" to glyph(Icons.Rounded.ViewCarousel, 0xFF3D9BFF, 0xFF0A5FE0),
    "weather" to glyph(Icons.Rounded.WbSunny, 0xFF5AB8FF, 0xFF2B7BE4),
    "tempUnit" to glyph(Icons.Rounded.DeviceThermostat, 0xFFFF9F0A, 0xFFE06A00),
    "wifi" to glyph(Icons.Rounded.Wifi, 0xFF3D9BFF, 0xFF0A5FE0),
    "companion" to glyph(Icons.Rounded.QrCode2, 0xFF5AC8FA, 0xFF0091FF),
    "cp:on" to glyph(Icons.Rounded.QrCode2, 0xFF5AC8FA, 0xFF0091FF),
    "cp:none" to glyph(Icons.Rounded.Smartphone, 0xFF5AC8FA, 0xFF0091FF),
    "cp:phone" to glyph(Icons.Rounded.Smartphone, 0xFF5AC8FA, 0xFF0091FF),
    "cp:forgetAll" to glyph(Icons.Rounded.PhonelinkErase, 0xFFFF6961, 0xFFD63A31),
    "storage" to glyph(Icons.Rounded.Storage, 0xFF9C9CA3, 0xFF5E5E64),
    "sg:space" to glyph(Icons.Rounded.Storage, 0xFF9C9CA3, 0xFF5E5E64),
    "sg:memory" to glyph(Icons.Rounded.Memory, 0xFF4CD964, 0xFF239B3E),
    "sg:clearAll" to glyph(Icons.Rounded.CleaningServices, 0xFFFF9F0A, 0xFFE06A00),
    "sg:allow" to glyph(Icons.Rounded.History, 0xFFFFB340, 0xFFE07A0B),
    "sg:sort" to glyph(Icons.AutoMirrored.Rounded.Sort, 0xFF3D9BFF, 0xFF0A5FE0),
    "sg:app" to glyph(Icons.Rounded.Apps, 0xFF9C9CA3, 0xFF5E5E64),
    "sga:clear" to glyph(Icons.Rounded.CleaningServices, 0xFFFF9F0A, 0xFFE06A00),
    "sga:delete" to glyph(Icons.Rounded.Delete, 0xFFFF6961, 0xFFD63A31),
    "sga:info" to glyph(Icons.Rounded.Info, 0xFF9C9CA3, 0xFF5E5E64),
    "smartHome" to glyph(Icons.Rounded.Home, 0xFFFFB340, 0xFFF07B0A),
)

internal fun glyphFor(id: String): Any? = when {
    id == "about" -> LogoGlyph
    id.startsWith("rb:btn:") -> Glyphs["rb:btn"]
    id.startsWith("rb:level:") -> Glyphs["rb:battery"]
    id.startsWith("ra:") -> Glyphs["remote"]
    id.startsWith("ms:") -> Glyphs["media"]
    id.startsWith("cp:phone:") -> Glyphs["cp:phone"]
    id.startsWith("sg:app:") -> Glyphs["sg:app"]
    id.startsWith("sh:") -> Glyphs["smartHome"]
    else -> Glyphs[id]
}

private fun pageGlyph(page: SettingsPage): Any = when (page) {
    SettingsPage.Root, SettingsPage.About, SettingsPage.Acknowledgements -> LogoGlyph
    SettingsPage.Appearance -> Glyphs.getValue("appearance")
    SettingsPage.HomeScreen -> Glyphs.getValue("home")
    SettingsPage.Screensaver -> Glyphs.getValue("screensaver")
    SettingsPage.Apps -> Glyphs.getValue("apps")
    SettingsPage.SoftwareUpdate -> Glyphs.getValue("update")
    SettingsPage.TextSize -> Glyphs.getValue("textSize")
    SettingsPage.Colour -> Glyphs.getValue("colour")
    SettingsPage.Material -> Glyphs.getValue("material")
    SettingsPage.MaterialColour -> Glyphs.getValue("glassColour")
    SettingsPage.SettingsBackground -> Glyphs.getValue("uiBlur")
    SettingsPage.TiltSize -> Glyphs.getValue("tilt")
    SettingsPage.Wallpaper -> Glyphs.getValue("wallpaper")
    SettingsPage.Widgets, SettingsPage.WidgetApps, SettingsPage.WidgetOrder -> Glyphs.getValue("widgets")
    SettingsPage.Keyboard -> Glyphs.getValue("keyboard")
    SettingsPage.KeyboardLanguages -> Glyphs.getValue("kbLangs")
    SettingsPage.Profile -> Glyphs.getValue("pf:name")
    SettingsPage.Startup -> Glyphs.getValue("startupApp")
    SettingsPage.Inputs -> Glyphs.getValue("inputs")
    SettingsPage.Backup -> Glyphs.getValue("backup")
    SettingsPage.IconPack -> Glyphs.getValue("iconPack")
    SettingsPage.Banner -> Glyphs.getValue("banner")
    SettingsPage.Profiles -> Glyphs.getValue("profiles")
    SettingsPage.Restrictions -> Glyphs.getValue("restrictions")
    SettingsPage.ScreensaverPictures -> Glyphs.getValue("ss:pictures")
    SettingsPage.Access -> Glyphs.getValue("access")
    SettingsPage.Closing -> Glyphs.getValue("closing")
    SettingsPage.Shizuku -> Glyphs.getValue("cl:shizuku")
    SettingsPage.Pro -> Glyphs.getValue("pro")
    SettingsPage.PhoneCompanion -> Glyphs.getValue("companion")
    SettingsPage.HomeApp -> Glyphs.getValue("homeApp")
    SettingsPage.RemoteButtons, SettingsPage.RemoteButton, SettingsPage.RemoteAction -> Glyphs.getValue("remote")
    SettingsPage.ScreenTime -> Glyphs.getValue("pr:screentime")
    SettingsPage.MediaServers, SettingsPage.MediaFind -> Glyphs.getValue("media")
    SettingsPage.Storage -> Glyphs.getValue("storage")
    SettingsPage.StorageApp -> Glyphs.getValue("sg:app")
    SettingsPage.Language -> Glyphs.getValue("language")
    SettingsPage.SmartHome, SettingsPage.SmartHomeSignIn, SettingsPage.SmartHomeTiles, SettingsPage.SmartHomeCameras -> Glyphs.getValue("smartHome")
}

/** The large artwork on the left of Settings: the tab's glyph, the logo, an app or a wallpaper. */
@Composable
internal fun PageArt(art: Any, modifier: Modifier, p: PrismPalette) {
    // Glyph changes cross-fade, as on tvOS. Each layer fades per draw (ModulateAlpha) rather than in an
    // offscreen buffer, so the glows outside the tile are never clipped mid-fade.
    var current by remember { mutableStateOf(art) }
    var previous by remember { mutableStateOf<Any?>(null) }
    val fade = remember { Animatable(1f) }
    LaunchedEffect(art) {
        if (art == current) return@LaunchedEffect
        previous = current
        current = art
        fade.snapTo(0f)
        fade.animateTo(1f, tween(320, easing = LinearOutSlowInEasing))
        previous = null
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        previous?.let { old ->
            ArtContent(old, p, Modifier.graphicsLayer {
                alpha = 1f - fade.value
                compositingStrategy = CompositingStrategy.ModulateAlpha
            })
        }
        ArtContent(current, p, Modifier.graphicsLayer {
            alpha = fade.value
            compositingStrategy = CompositingStrategy.ModulateAlpha
        })
    }
}

@Composable
private fun ArtContent(a: Any, p: PrismPalette, modifier: Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when (a) {
            is Glyph -> GlyphTile(a, Modifier.size(228.dp), corner = 54.dp, iconSize = 116.dp)
            is LauncherApp -> {
                val shape = RoundedCornerShape(26.dp)
                Box(
                    Modifier
                        .size(228.dp, 137.dp)
                        .glow(a.tint, 26.dp)
                        .clip(shape)
                ) { AppArtwork(a) }
            }
            is AvatarLook -> Avatar(196.dp, look = a, modifier = Modifier.glow(Color(0xFF6C5CFF), 98.dp))
            is com.prismtv.launcher.home.SmartHome.Pairing -> QrTile(a.qr, a.phoneOpened)
            is ImageBitmap -> {
                val shape = RoundedCornerShape(20.dp)
                Image(
                    a, null,
                    Modifier
                        .size(300.dp, 169.dp)
                        .shadow(24.dp, shape)
                        .clip(shape)
                        .border(1.dp, Color.White.copy(alpha = 0.25f), shape),
                    contentScale = ContentScale.Crop,
                )
            }
            is QrArt -> QrCard(a.url)
            else -> LogoTile(Modifier.size(228.dp), p)
        }
    }
}

/** The pairing code: crisp black modules on a white card, sized for a phone camera across the room. */
@Composable
private fun QrCard(url: String) {
    val bmp = remember(url) { com.prismtv.launcher.companion.CompanionQr.bitmap(url) }
    val shape = RoundedCornerShape(28.dp)
    Box(
        Modifier
            .size(228.dp)
            .shadow(24.dp, shape)
            .clip(shape)
            .background(Color.White)
            .padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (bmp != null) {
            Image(bmp, "Code to scan with your phone", Modifier.fillMaxSize(), filterQuality = FilterQuality.None)
        }
    }
}

/** Settings › Appearance › Text Size: a tvOS-style slider from small to large type. */
@Composable
private fun TextSizePage(vm: LauncherViewModel, p: PrismPalette) {
    val (step, steps) = vm.sliderStop(SettingsPage.TextSize)
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = 120.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PText("Text Size", 38.sp, FontWeight.Bold, p.textPrimary)
            VSpace(12.dp)
            PText(
                "Prism TV Launcher's text adjusts to your preferred reading size below.",
                16.sp, FontWeight.Normal, p.textSecondary,
                Modifier.width(520.dp), maxLines = 2, align = TextAlign.Center, lineHeight = 22.sp,
            )
            VSpace(64.dp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(40.dp), contentAlignment = Alignment.Center) { PText("A", 14.sp, FontWeight.SemiBold, p.textPrimary) }
                // Room for the knob, which reaches 24 dp past the track at either end.
                HSpace(28.dp)
                SliderTrack(step, steps, 460f, p)
                HSpace(28.dp)
                Box(Modifier.width(40.dp), contentAlignment = Alignment.Center) { PText("A", 30.sp, FontWeight.SemiBold, p.textPrimary) }
            }
            StopLabels(vm.textSizeLabels(), step, 460f, p)
        }
    }
}

/** A tvOS-style slider: a track filled up to a glass capsule knob, with a dot under every stop. */
@Composable
private fun SliderTrack(step: Int, steps: Int, trackW: Float, p: PrismPalette) {
    val knobX by animateFloatAsState(trackW * step / (steps - 1).coerceAtLeast(1).toFloat(), spring(dampingRatio = 0.8f, stiffness = 420f), label = "knob")
    Box(Modifier.size(trackW.dp, 56.dp)) {
        // Track: filled up to the knob.
        Box(
            Modifier
                .offset(0.dp, 25.dp)
                .size(trackW.dp, 6.dp)
                .background(p.track.copy(alpha = 0.32f), RoundedCornerShape(3.dp))
        )
        Box(
            Modifier
                .offset(0.dp, 25.dp)
                .size(knobX.dp.coerceAtLeast(6.dp), 6.dp)
                .background(p.textPrimary.copy(alpha = 0.85f), RoundedCornerShape(3.dp))
        )
        // Step dots.
        for (i in 0 until steps) {
            Box(
                Modifier
                    .offset((trackW * i / (steps - 1).coerceAtLeast(1) - 2f).dp, 44.dp)
                    .size(4.dp)
                    .background(p.track.copy(alpha = 0.7f), RoundedCornerShape(2.dp))
            )
        }
        // Knob: a little glass capsule.
        Box(
            Modifier
                .offset((knobX - 24f).dp, 13.dp)
                .size(48.dp, 30.dp)
                .shadow(10.dp, RoundedCornerShape(15.dp))
                .background(Brush.verticalGradient(listOf(Color.White, Color(0xFFE6E8EE))), RoundedCornerShape(15.dp))
                .border(1.dp, Color.White.copy(alpha = 0.9f), RoundedCornerShape(15.dp))
        )
    }
}

/**
 * Settings › Appearance › System Colour, Material Design, Material Colour and Settings Background: a slider like Text Size's,
 * each stop named under it, over a live preview of the Home Screen's glass on the wallpaper. Settings › Home Screen ›
 * Tilt Size is one too, over three of the Home Screen's apps.
 */
@Composable
private fun LookSliderPage(vm: LauncherViewModel, page: SettingsPage, p: PrismPalette) {
    val (step, steps) = vm.sliderStop(page)
    val labels = when (page) {
        SettingsPage.Colour -> com.prismtv.launcher.data.ColourStops.map { it.label }
        SettingsPage.Material -> com.prismtv.launcher.data.MaterialStyle.entries.map { it.label }
        SettingsPage.SettingsBackground -> com.prismtv.launcher.data.SettingsBackgroundStops.map { it.label }
        SettingsPage.TiltSize -> com.prismtv.launcher.data.TiltSizeStops.map { "$it%" }
        else -> com.prismtv.launcher.MaterialColourStops.map { it.label }
    }
    val intro = when (page) {
        SettingsPage.Colour -> "The colour of Settings, menus and pop-ups, and of the Home Screen's glass while Material Colour is Same as System Colour. Automatic is Light by day and Dark at night."
        SettingsPage.Material -> "What the Home Screen's glass is made of, from clear Liquid Glass to opaque."
        SettingsPage.SettingsBackground -> "What's behind Settings: a plain colour, or the Home Screen, blurred. This page's own background changes as you move it."
        SettingsPage.TiltSize -> TiltSizeHelp
        else -> "The tint of the Home Screen's glass. It can follow System Colour; Clear Glass has no tint."
    }
    // Material Design has six stops and Tilt Size nine: a longer track, so their names keep clear of each other.
    val trackW = if (steps > 5) 600f else 520f
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = 30.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PText(page.title, 30.sp, FontWeight.Bold, p.textPrimary)
            VSpace(6.dp)
            PText(
                intro, 14.sp, FontWeight.Normal, p.textSecondary,
                Modifier.width(600.dp), maxLines = 3, align = TextAlign.Center, lineHeight = 19.sp,
            )
            VSpace(16.dp)
            // Settings' own frosted background is the preview here: a sample of Settings' rows stands on it.
            when (page) {
                SettingsPage.SettingsBackground -> BackgroundPreview(Modifier.size(600.dp, 232.dp), p)
                SettingsPage.TiltSize -> LookPreview(vm, Modifier.size(600.dp, 232.dp)) { TiltPreview(vm, step) }
                else -> LookPreview(vm, Modifier.size(600.dp, 232.dp))
            }
            VSpace(14.dp)
            SliderTrack(step, steps, trackW, p)
            StopLabels(labels, step, trackW, p)
        }
    }
}

/** Each stop's name under its dot; the one in use stands out. */
@Composable
private fun StopLabels(labels: List<String>, step: Int, trackW: Float, p: PrismPalette) {
    val gap = trackW / (labels.size - 1).coerceAtLeast(1)
    val w = minOf(150f, gap - 6f)
    Box(Modifier.size((trackW + 120f).dp, 40.dp)) {
        labels.forEachIndexed { i, label ->
            val on = i == step
            PText(
                label, 13.sp, if (on) FontWeight.SemiBold else FontWeight.Normal,
                if (on) p.textPrimary else p.textSecondary.copy(alpha = p.wordsAlpha(0.8f)),
                Modifier
                    .offset((60f + gap * i - w / 2f).dp, 0.dp)
                    .width(w.dp),
                maxLines = 2, align = TextAlign.Center, lineHeight = 16.sp,
            )
        }
    }
}

/**
 * A window onto the wallpaper with a few of the Home Screen's glass surfaces on it (a Control Centre panel, a
 * banner, the time pill and the dock), or with [sample] instead, drawn with the Home Screen's own theme and glass:
 * what the slider sets.
 */
@Composable
private fun LookPreview(vm: LauncherViewModel, modifier: Modifier, sample: (@Composable () -> Unit)? = null) {
    val home = com.prismtv.launcher.ui.theme.LocalHomeTheme.current ?: LocalPrism.current
    val screen = com.prismtv.launcher.ui.glass.LocalBackdrop.current
    // The preview's own backdrop: the wallpaper alone, full screen, so its glass shows the wallpaper (or the aerial's
    // still) whatever is focused on Home. Home's own backdrop has the Top Shelf card in it, and over a video-layer
    // aerial nothing else: the preview showed the focused app's card instead of the wallpaper.
    val layers = List(12) { androidx.compose.ui.graphics.rememberGraphicsLayer() }
    val own = androidx.compose.runtime.remember(layers) {
        com.prismtv.launcher.ui.glass.BackdropState(layers[0], layers[1], layers[2], layers[3], layers[4], layers[5], layers[6], layers[7], layers[8], layers[9], layers[10], layers[11])
    }
    val wall = vm.wallpaperArt ?: vm.currentArt
    own.rootSize = screen.rootSize
    own.fallbackHeavy = wall?.heavy
    own.fallbackLight = wall?.light
    val blurPx = with(androidx.compose.ui.platform.LocalDensity.current) { com.prismtv.launcher.ui.glass.blurRadiusFor(home.liquid).toPx() }
    androidx.compose.runtime.SideEffect {
        if (com.prismtv.launcher.ui.glass.SupportsLiveBlur) {
            own.bgBlur.renderEffect = androidx.compose.ui.graphics.BlurEffect(blurPx, blurPx, androidx.compose.ui.graphics.TileMode.Clamp)
            own.bgBlur.colorFilter = if (home.liquid) com.prismtv.launcher.ui.glass.LiquidSaturation else null
        }
    }
    val shape = RoundedCornerShape(24.dp)
    var origin by androidx.compose.runtime.remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier
            .onGloballyPositioned { origin = it.positionInRoot() }
            .shadow(24.dp, shape)
            .clip(shape)
            // Recorded here, before the glass inside draws: the wallpaper over the whole screen (cropped to fill it,
            // as Home shows it), and its blurred twin. The window shows the part of it where the preview sits.
            .drawBehind {
                val root = own.rootSize
                own.bg.record(size = root) {
                    drawRect(Color.Black)
                    val img = wall?.full
                    if (img != null) {
                        val scale = maxOf(root.width / img.width.toFloat(), root.height / img.height.toFloat())
                        val sw = (root.width / scale).toInt().coerceIn(1, img.width)
                        val sh = (root.height / scale).toInt().coerceIn(1, img.height)
                        drawImage(
                            img,
                            srcOffset = androidx.compose.ui.unit.IntOffset((img.width - sw) / 2, (img.height - sh) / 2),
                            srcSize = androidx.compose.ui.unit.IntSize(sw, sh),
                            dstSize = root,
                        )
                    }
                }
                own.bgBlur.record(size = root) { drawLayer(own.bg) }
                translate(-origin.x, -origin.y) { drawLayer(own.bg) }
            }
            .border(1.dp, Color.White.copy(alpha = 0.22f), shape)
    ) {
        CompositionLocalProvider(LocalPrism provides home, com.prismtv.launcher.ui.glass.LocalBackdrop provides own) {
            if (sample != null) {
                sample()
                return@CompositionLocalProvider
            }
            val hp = home.palette
            // Control Centre panel.
            Column(
                Modifier
                    .offset(20.dp, 18.dp)
                    .size(196.dp, 112.dp)
                    .glass(RoundedCornerShape(22.dp), home.controlGlass(), GlassSource.Background, elevation = 6.dp)
                    .padding(14.dp),
            ) {
                PreviewTile(Icons.Rounded.Wifi, "Wi-Fi", hp.accent, hp)
                VSpace(10.dp)
                PreviewTile(Icons.Rounded.Timer, "Sleep Timer", Color(0xFFFF9F0A), hp)
            }
            // Time pill.
            Box(
                Modifier
                    .offset(500.dp, 18.dp)
                    .size(80.dp, 30.dp)
                    .glass(RoundedCornerShape(15.dp), home.pillFill(), GlassSource.Background),
                contentAlignment = Alignment.Center,
            ) { PText("9:41", 14.sp, FontWeight.SemiBold, home.pillInk, raw = true) }
            // A banner.
            Row(
                Modifier
                    .offset(236.dp, 60.dp)
                    .size(316.dp, 62.dp)
                    .glass(RoundedCornerShape(20.dp), com.prismtv.launcher.ui.components.bannerVeil(home), GlassSource.Background, elevation = 12.dp, rimStrength = 1.1f, blurredLens = true)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(34.dp)
                        .background(Brush.verticalGradient(listOf(Color(0xFF7D7AFF), Color(0xFF4B48D6))), RoundedCornerShape(9.dp)),
                    contentAlignment = Alignment.Center,
                ) { PIcon(Icons.Rounded.Notifications, Color.White, 20.dp) }
                HSpace(12.dp)
                Column {
                    PText("Prism TV Launcher", 14.sp, FontWeight.SemiBold, hp.textPrimary, raw = true)
                    PText("This is how your glass looks.", 12.sp, FontWeight.Normal, hp.textSecondary, maxLines = 1)
                }
            }
            // The dock.
            Row(
                Modifier
                    .offset(20.dp, 146.dp)
                    .size(560.dp, 70.dp)
                    .glass(RoundedCornerShape(26.dp), home.trayFill(), GlassSource.Background, rimStrength = 1.1f)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PreviewDockColours.forEachIndexed { i, (top, bottom) ->
                    if (i > 0) HSpace(10.dp)
                    Box(
                        Modifier
                            .size(78.dp, 46.dp)
                            .background(Brush.verticalGradient(listOf(Color(top), Color(bottom))), RoundedCornerShape(10.dp))
                            .border(0.5.dp, Color.White.copy(alpha = 0.3f), RoundedCornerShape(10.dp))
                    )
                }
            }
        }
    }
}

/**
 * Tilt Size: three of the Home Screen's own apps in a piece of its dock, at their real size. The middle one leans, as if
 * the focus had just arrived on it, when the page opens and then the way the slider moves ([step] is its stop).
 */
@Composable
private fun TiltPreview(vm: LauncherViewModel, step: Int) {
    val apps = vm.items.filterIsInstance<com.prismtv.launcher.data.AppItem>().take(3)
    val cols = vm.prefs.columns
    val w = HomeLayout.iconW(cols)
    val h = HomeLayout.iconH(cols)
    val trayW = apps.size * w + (apps.size - 1).coerceAtLeast(0) * HomeLayout.Gap + HomeLayout.TrayInset * 2
    val left = (600f - trayW) / 2f
    val top = (232f - HomeLayout.trayH(cols)) / 2f
    val motion = remember { FocusMotion() }
    var last by remember { mutableIntStateOf(-1) }
    // A new number is a new arrival: the middle app starts again with the focus on it, and its lean plays.
    var arrivals by remember { mutableIntStateOf(0) }
    LaunchedEffect(step) {
        if (last < 0) delay(450) // once the page has slid in
        motion.moved(if (step < last) -1f else 1f, 0f)
        last = step
        arrivals++
    }
    Box(
        Modifier
            .offset(left.dp, top.dp)
            .size(trayW.dp, HomeLayout.trayH(cols).dp)
            .glass(RoundedCornerShape(34.dp), LocalPrism.current.trayFill(), GlassSource.Background, rimStrength = 1.1f)
    )
    CompositionLocalProvider(LocalFocusMotion provides motion) {
        apps.forEachIndexed { i, app ->
            val focused = i == apps.size / 2
            key(i, if (focused) arrivals else 0) {
                GridTile(
                    item = app,
                    focused = focused,
                    unfocusedScale = 1f,
                    showLabel = false,
                    labelColor = Color.White,
                    labelOffset = 0f,
                    modifier = Modifier
                        .offset((left + HomeLayout.TrayInset + i * (w + HomeLayout.Gap)).dp, (top + HomeLayout.TrayPad).dp)
                        .size(w.dp, h.dp),
                    tileH = h,
                )
            }
        }
    }
}

/** Settings Background: a few Settings rows, as they stand on the page's own frosted background (nothing under them). */
@Composable
private fun BackgroundPreview(modifier: Modifier, p: PrismPalette) {
    Column(modifier.padding(horizontal = 72.dp, vertical = 20.dp)) {
        listOf("colour" to "System Colour", "material" to "Material Design", "wallpaper" to "Wallpaper").forEachIndexed { i, (id, title) ->
            if (i > 0) VSpace(10.dp)
            val focused = i == 0
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .background(if (focused) Color.White.copy(alpha = if (p.isDark) 0.92f else 1f) else p.rowIdle, RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyphs[id]?.let { GlyphTile(it, Modifier.size(30.dp), 8.dp, 18.dp) }
                HSpace(12.dp)
                PText(title, 17.sp, FontWeight.Medium, if (focused) Color(0xFF111318) else p.textPrimary)
            }
        }
    }
}

/** The preview dock's app tiles (Settings tile colour pairs). */
private val PreviewDockColours = listOf(
    0xFFFF6482 to 0xFFE0264A, 0xFF3D9BFF to 0xFF0A5FE0, 0xFF4CD964 to 0xFF239B3E,
    0xFFFFB340 to 0xFFE07A0B, 0xFF5E5CE6 to 0xFF3634A3, 0xFF4CD0DF to 0xFF1C8AA6,
)

@Composable
private fun PreviewTile(icon: ImageVector, label: String, colour: Color, hp: PrismPalette) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(32.dp).background(colour, CircleShape), contentAlignment = Alignment.Center) {
            PIcon(icon, Color.White, 18.dp)
        }
        HSpace(10.dp)
        PText(label, 14.sp, FontWeight.Medium, hp.textPrimary)
    }
}

/** A soft coloured glow under a tile (drawn, not an elevation shadow), fading fully to nothing. */
@Suppress("UNUSED_PARAMETER")
private fun Modifier.glow(color: Color, corner: Dp): Modifier = drawBehind {
    val r = size.maxDimension * 0.78f
    val c = Offset(size.width / 2f, size.height / 2f + size.height * 0.08f)
    drawCircle(
        Brush.radialGradient(
            0f to color.copy(alpha = 0.32f),
            0.55f to color.copy(alpha = 0.12f),
            1f to Color.Transparent,
            center = c,
            radius = r,
        ),
        radius = r,
        center = c,
    )
}

@Composable
private fun GlyphTile(g: Glyph, modifier: Modifier, corner: Dp, iconSize: Dp) {
    val shape = RoundedCornerShape(corner)
    val big = iconSize > 40.dp
    Box(
        modifier
            .then(if (big) Modifier.glow(g.bottom, corner) else Modifier)
            // Clip after the glow so the top light below stays inside the rounded tile (it was
            // drawn as a full rectangle, leaving faint square corners above the tile).
            .clip(shape)
            .background(Brush.verticalGradient(listOf(g.top, g.bottom)), shape)
            .drawBehind {
                // Soft top light, like the glossy tvOS settings tiles.
                drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.18f), 0.5f to Color.Transparent))
            }
            .border(
                (if (big) 1.dp else 0.5.dp),
                Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.45f), Color.White.copy(alpha = 0.06f))),
                shape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        PIcon(g.icon, Color.White, iconSize)
    }
}

@Composable
private fun LogoTile(modifier: Modifier, p: PrismPalette) {
    val shape = RoundedCornerShape(54.dp)
    Box(
        modifier
            .glow(Color(0xFF6C5CFF), 54.dp)
            .background(Brush.verticalGradient(listOf(Color(0xFF262833), Color(0xFF0B0C10))), shape)
            .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = if (p.isDark) 0.30f else 0.45f), Color.White.copy(alpha = 0.04f))), shape),
        contentAlignment = Alignment.Center,
    ) {
        PrismLogo(Modifier.size(180.dp, 88.dp))
    }
}

/** [centre]: a list shorter than the viewport sits in its middle (the setup tour), not at its top. */
@Composable
internal fun SettingsList(rows: List<SettingsRow>, focus: Int, modifier: Modifier, centre: Boolean = false) {
    // Pre-compute row positions (section headers take extra space).
    val ys = FloatArray(rows.size)
    val headed = BooleanArray(rows.size)
    var y = 0f
    var last: String? = "\u0000"
    rows.forEachIndexed { i, r ->
        if (r.section != last) {
            if (r.section != null) {
                y += HeaderH
                headed[i] = true
            }
            last = r.section
        }
        ys[i] = y
        y += RowH + RowGap
    }
    val total = y
    val lead = if (centre && total < ViewportH) (ViewportH - total) / 2f else 0f
    val target = if (focus < 0 || rows.isEmpty()) 0f else (ys[focus] - 150f).coerceIn(0f, (total - ViewportH + 12f).coerceAtLeast(0f))
    val scroll = animateFloatAsState(target, spring(dampingRatio = 0.9f, stiffness = 300f, visibilityThreshold = 0.1f), label = "settingsScroll")
    // Only the rows on screen, and a few either side of it, are composed: long pages (Apps, Restrictions)
    // open without building every row. The range follows the scroll, but changes only when a row comes
    // within (or goes beyond) that margin, so scrolling doesn't recompose the list on every frame.
    val window by remember(rows) {
        derivedStateOf(structuralEqualityPolicy()) {
            if (ys.isEmpty()) IntRange.EMPTY
            else {
                val top = scroll.value - ListMargin
                val bottom = scroll.value + ViewportH + ListMargin
                var first = 0
                while (first < ys.size - 1 && ys[first] + RowH < top) first++
                var end = first
                while (end < ys.size - 1 && ys[end + 1] - (if (headed[end + 1]) HeaderH else 0f) < bottom) end++
                first..end
            }
        }
    }

    Box(modifier.clipToBounds()) {
        Box(
            Modifier
                // The whole list's height (not just what fits the viewport) so long pages scroll fully.
                .wrapContentHeight(align = Alignment.Top, unbounded = true)
                .padding(horizontal = 12.dp)
                .offset { IntOffset(0, -scroll.value.dp.roundToPx() + (6f + lead).dp.roundToPx()) }
                .fillMaxWidth()
                .height(total.dp)
        ) {
            for (i in window) {
                val r = rows[i]
                key(r.id) {
                    val s = r.section
                    if (headed[i] && s != null) {
                        val headerY = ys[i] - HeaderH
                        SectionHeader(s, Modifier.offset { IntOffset(0, headerY.dp.roundToPx()) })
                    }
                    val rowY = ys[i]
                    SettingsRowView(r, i == focus, Modifier.offset { IntOffset(0, rowY.dp.roundToPx()) })
                }
            }
        }
    }
}

/** How far beyond the viewport rows stay composed (in dp): about three rows each side. */
private const val ListMargin = 3 * (RowH + RowGap)

@Composable
private fun SectionHeader(title: String, modifier: Modifier = Modifier) {
    val p = LocalPrism.current.palette
    Box(modifier.fillMaxWidth().height(HeaderH.dp), contentAlignment = Alignment.BottomStart) {
        PText(
            title, 11.sp, FontWeight.SemiBold, p.textSecondary,
            Modifier.padding(start = 14.dp, bottom = 7.dp),
            letterSpacing = 0.7.sp,
        )
    }
}

@Composable
private fun SettingsRowView(r: SettingsRow, focused: Boolean, modifier: Modifier = Modifier) {
    if (com.prismtv.launcher.BuildConfig.DEBUG) androidx.compose.runtime.SideEffect { android.util.Log.d("PrismComp", "row") }
    val theme = LocalPrism.current
    val p = theme.palette
    val scale by animateFloatAsState(if (focused) 1.035f else 1f, spring(dampingRatio = 0.7f, stiffness = 420f), label = "row")
    val fg = if (focused) p.textFocused else p.textPrimary
    val surface = if (focused) {
        Modifier
            .shadow(16.dp, RowShape, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.32f))
            .background(theme.controlFocused(), RowShape)
    } else {
        // Dark has a faint rim, so its rows stand out from the page; Light and Balanced have none.
        Modifier
            .background(p.rowIdle, RowShape)
            .then(
                if (p.appearance != com.prismtv.launcher.ui.theme.Appearance.Dark) Modifier
                else Modifier.border(0.5.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.13f), Color.White.copy(alpha = 0.10f))), RowShape)
            )
    }
    Row(
        modifier
            .fillMaxWidth()
            .height(RowH.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .then(surface)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val app = r.app
        // Storage's apps that have no Home Screen tile (Google Play services…) get a plain app glyph.
        val g = Glyphs[r.id] ?: if (r.app == null && r.id.startsWith("sg:app:")) Glyphs["sg:app"] else null
        when {
            app != null -> {
                Box(Modifier.size(38.dp, 23.dp).clip(RoundedCornerShape(5.dp))) { AppArtwork(app) }
                HSpace(12.dp)
            }
            g != null -> {
                GlyphTile(g, Modifier.size(26.dp), corner = 7.dp, iconSize = 17.dp)
                HSpace(12.dp)
            }
            r.id == "profile" -> {
                Avatar(26.dp)
                HSpace(12.dp)
            }
            r.id.startsWith("pf:preset:") -> {
                Avatar(26.dp, look = AvatarLook.Preset(r.id.removePrefix("pf:preset:").toIntOrNull() ?: 0))
                HSpace(12.dp)
            }
            r.id == "about" -> {
                Box(
                    Modifier
                        .size(26.dp)
                        .background(Brush.verticalGradient(listOf(Color(0xFF2A2C36), Color(0xFF0B0C10))), RoundedCornerShape(7.dp)),
                    contentAlignment = Alignment.Center,
                ) { PrismLogoMark(Modifier.size(17.dp)) }
                HSpace(12.dp)
            }
        }
        PText(r.title, 15.sp, if (focused) FontWeight.SemiBold else FontWeight.Medium, fg, Modifier.weight(1f))
        val value = r.value
        // On/off settings are switches, as on iOS; text values stay text.
        val toggle = r.toggle ?: if (!r.chevron && !r.selectable && (value == "On" || value == "Off")) value == "On" else null
        if (toggle != null) {
            Switch(toggle, focused)
        } else if (value != null) {
            PText(value, 14.sp, FontWeight.Normal, if (focused) p.textFocused.copy(alpha = 0.55f) else p.textSecondary)
        }
        if (r.selectable && r.checked) {
            HSpace(8.dp)
            PIcon(Icons.Rounded.Check, if (focused) p.textFocused else p.textPrimary, 18.dp)
        }
        if (r.chevron) {
            HSpace(6.dp)
            PIcon(Icons.Rounded.ChevronRight, if (focused) p.textFocused.copy(alpha = 0.5f) else p.textSecondary, 18.dp)
        }
    }
}

/** The small green switch of tvOS, the same as in Prism TV and on Prism for Kodi: the thumb slides, the trough fills. */
@Composable
private fun Switch(on: Boolean, focused: Boolean) {
    val p = LocalPrism.current.palette
    val pos by animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = 0.72f, stiffness = 380f), label = "switchPos")
    val off = if (focused) p.switchOffFocused else p.switchOff
    val round = RoundedCornerShape(50)
    fun edge(top: Float, foot: Float) = Brush.verticalGradient(listOf(Color.White.copy(alpha = top), Color.White.copy(alpha = foot)))
    Box(
        Modifier
            .size(SwitchW.dp, SwitchH.dp)
            // The spring runs a little past either end; the colour doesn't.
            .background(
                pos.coerceIn(0f, 1f).let { t ->
                    Brush.verticalGradient(listOf(androidx.compose.ui.graphics.lerp(off, SwitchOnTop, t), androidx.compose.ui.graphics.lerp(off, SwitchOnFoot, t)))
                },
                round,
            )
            .border(0.5.dp, edge(0.30f, 0.04f), round),
    ) {
        Box(
            Modifier
                .offset((SwitchInset + (SwitchW - 2 * SwitchInset - SwitchThumb) * pos).dp, ((SwitchH - SwitchThumb) / 2f).dp)
                .size(SwitchThumb.dp)
                .shadow(1.5.dp, round, ambientColor = Color.Black.copy(alpha = 0.30f), spotColor = Color.Black.copy(alpha = 0.30f))
                .background(Brush.verticalGradient(listOf(Color.White, Color(0xFFE6EAF4))), round)
                .border(0.5.dp, edge(0.9f, 0.2f), round),
        )
    }
}

private const val SwitchW = 34f
private const val SwitchH = 16f
private const val SwitchThumb = 13f
private const val SwitchInset = 1.5f
private val SwitchOnTop = Color(0xFF4CD964)
private val SwitchOnFoot = Color(0xFF34C759)

/** Settings › Smart Home › Sign In: the code the phone scans, on white so every phone camera reads it. */
@Composable
private fun QrTile(qr: ImageBitmap, phoneOpened: Boolean) {
    val shape = RoundedCornerShape(28.dp)
    Box(
        Modifier
            .size(228.dp)
            .glow(Color(0xFFFFB340), 28.dp)
            .shadow(18.dp, shape)
            .background(Color.White, shape)
            .padding(18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            qr, "QR code",
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = if (phoneOpened) 0.25f else 1f },
            contentScale = ContentScale.Fit,
            filterQuality = androidx.compose.ui.graphics.FilterQuality.None,
        )
        if (phoneOpened) {
            PText("Continue on\nyour phone", 17.sp, FontWeight.SemiBold, Color(0xFF1C1C1E), maxLines = 2, align = TextAlign.Center, lineHeight = 22.sp)
        }
    }
}

/**
 * Smart Home's pages look for Home Assistant on the network, or show the sign-in page for the phone,
 * only while they're on screen. Each page's own effect ends what it started (pages overlap briefly as
 * they slide, so the one leaving doesn't stop the one arriving).
 */
@Composable
private fun SmartHomeEffects(page: SettingsPage, target: com.prismtv.launcher.home.HaServer?) {
    val sh = com.prismtv.launcher.home.SmartHome
    when (page) {
        SettingsPage.SmartHome -> if (!sh.signedIn) androidx.compose.runtime.DisposableEffect(Unit) {
            val h = sh.startDiscovery()
            onDispose { sh.stopDiscovery(h) }
        }
        SettingsPage.SmartHomeSignIn -> androidx.compose.runtime.DisposableEffect(target) {
            val h = sh.startPairing(target)
            onDispose { sh.stopPairing(h) }
        }
        else -> Unit
    }
}
