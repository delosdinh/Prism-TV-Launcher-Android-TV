package com.prismtv.launcher.ui.home

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.launcher.LauncherViewModel
import com.prismtv.launcher.Overlay
import com.prismtv.launcher.data.LauncherApp
import com.prismtv.launcher.i18n.I18n
import com.prismtv.launcher.ui.KidsLayout
import com.prismtv.launcher.ui.components.AppArtwork
import com.prismtv.launcher.ui.components.Avatar
import com.prismtv.launcher.ui.components.HSpace
import com.prismtv.launcher.ui.components.PIcon
import com.prismtv.launcher.ui.components.PText
import com.prismtv.launcher.ui.components.VSpace
import com.prismtv.launcher.ui.glass.LocalBackdrop
import com.prismtv.launcher.ui.theme.LocalPrism

private val KidsShape = RoundedCornerShape(KidsLayout.Radius.dp)

/**
 * Kids Home (Settings › Profiles › Kids Home): the allowed apps as big tiles, three to a row, under a
 * greeting. No Top Shelf, widgets, sidebar or time pill: arrows move between tiles, OK opens one, Menu
 * opens a simpler Control Centre. Folders on this profile's Home Screen open out into their apps.
 */
@Composable
fun KidsHome(vm: LauncherViewModel, clock: String) {
    val theme = LocalPrism.current
    val p = theme.palette
    val apps = vm.kidsApps
    val focus = vm.kidsFocus.coerceIn(0, (apps.size - 1).coerceAtLeast(0))
    val focusRow = focus / KidsLayout.Cols
    val scrollState = animateFloatAsState(KidsLayout.scroll(focusRow), spring(dampingRatio = 0.86f, stiffness = 160f), label = "kidsScroll")
    // The wallpaper, blurred and tinted as behind the Home Screen's app grid, so the tiles stand out.
    val aerial = vm.wallpaperKey == com.prismtv.launcher.AerialWallpaperKey && vm.homeVisible && !vm.prefs.liteMode
    val art = vm.wallpaperArt ?: vm.currentArt
    val luma = if (aerial) AerialLuma else art?.luma ?: if (p.isDark) 0.15f else 0.7f
    val ink = homeLabelColor(true, luma, p)
    val homeFocused = vm.overlay == Overlay.None

    Box(Modifier.fillMaxSize()) {
        HomeBackdrop(art, blurred = true, palette = p, backdrop = LocalBackdrop.current, aerial = aerial, aerialSave = vm.prefs.aerialSave.count)

        // The greeting and the time, scrolling away with the first row.
        Row(
            Modifier
                .offset { IntOffset(KidsLayout.Left.dp.roundToPx(), (KidsLayout.HeaderTop - scrollState.value).dp.roundToPx()) }
                .size(KidsLayout.GridW.dp, 56.dp)
                .graphicsLayer { alpha = (1f - scrollState.value / 90f).coerceIn(0f, 1f) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Avatar(52.dp)
            HSpace(16.dp)
            Column(Modifier.weight(1f)) {
                PText(I18n.f("Hi, %s!", vm.profileName()), 30.sp, FontWeight.Bold, ink, shadow = ink == Color.White, letterSpacing = (-0.4).sp)
            }
            // Control Centre shows the time in its own header.
            val clockAlpha by animateFloatAsState(if (vm.overlay == Overlay.ControlCentre) 0f else 1f, tween(250), label = "kidsClock")
            PText(clock, 22.sp, FontWeight.SemiBold, ink, Modifier.graphicsLayer { alpha = clockAlpha }, shadow = ink == Color.White)
        }

        if (apps.isEmpty()) {
            Column(
                Modifier
                    .align(Alignment.Center)
                    .width(560.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                PIcon(Icons.Rounded.Apps, ink.copy(alpha = 0.8f), 54.dp)
                VSpace(14.dp)
                PText("No apps here yet", 26.sp, FontWeight.Bold, ink, shadow = ink == Color.White, align = TextAlign.Center)
                VSpace(8.dp)
                PText(
                    "Ask a grown-up to choose some: Menu, then Grown-Ups.", 16.sp, FontWeight.Medium, ink.copy(alpha = 0.8f),
                    maxLines = 2, align = TextAlign.Center, shadow = ink == Color.White,
                )
            }
        }

        // Rows well off screen aren't drawn.
        val firstRow = (focusRow - 2).coerceAtLeast(0)
        val lastRow = focusRow + 2
        apps.forEachIndexed { i, app ->
            val r = i / KidsLayout.Cols
            if (r < firstRow || r > lastRow) return@forEachIndexed
            key(app.id) {
                KidsTile(
                    app = app,
                    focused = homeFocused && i == focus,
                    ink = ink,
                    modifier = Modifier
                        .offset {
                            val rect = KidsLayout.tileRect(i, scrollState.value)
                            IntOffset(rect.left.dp.roundToPx(), rect.top.dp.roundToPx())
                        }
                        .size(KidsLayout.TileW.dp, KidsLayout.TileH.dp),
                )
            }
        }
    }
}

@Composable
private fun KidsTile(app: LauncherApp, focused: Boolean, ink: Color, modifier: Modifier) {
    // A springy grow, a white ring and the app's own colour glowing under it: easy to spot from the sofa.
    val scale by animateFloatAsState(
        if (focused) KidsLayout.FocusScale else 1f,
        if (focused) spring(dampingRatio = 0.55f, stiffness = 380f) else spring(dampingRatio = 1f, stiffness = 600f),
        label = "kidsTile",
    )
    val elevation by animateDpAsState(if (focused) 26.dp else 4.dp, tween(200), label = "kidsElev")
    val ring by animateFloatAsState(if (focused) 1f else 0f, tween(160), label = "kidsRing")
    Box(modifier) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    shadowElevation = elevation.toPx()
                    shape = KidsShape
                    clip = true
                    ambientShadowColor = app.tint
                    spotShadowColor = app.tint
                }
                .drawWithContent {
                    drawContent()
                    if (ring > 0.01f) {
                        val w = 4.dp.toPx()
                        drawRoundRect(
                            Color.White.copy(alpha = ring),
                            topLeft = Offset(w / 2f, w / 2f),
                            size = Size(size.width - w, size.height - w),
                            cornerRadius = CornerRadius(KidsLayout.Radius.dp.toPx() - w / 2f),
                            style = Stroke(w),
                        )
                    }
                }
        ) {
            AppArtwork(app)
        }
        PText(
            app.label, 18.sp, if (focused) FontWeight.Bold else FontWeight.SemiBold,
            ink.copy(alpha = if (focused) 1f else 0.82f),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .requiredWidth((KidsLayout.TileW + 24f).dp)
                .offset { IntOffset(0, (KidsLayout.TileH * (scale - 1f) / 2f + 32f).dp.roundToPx()) },
            align = TextAlign.Center,
            shadow = ink == Color.White,
            raw = true,
        )
    }
}
