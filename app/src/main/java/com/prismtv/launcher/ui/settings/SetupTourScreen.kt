package com.prismtv.launcher.ui.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.launcher.LauncherViewModel
import com.prismtv.launcher.data.SetupTour
import com.prismtv.launcher.ui.components.PText
import com.prismtv.launcher.ui.components.VSpace
import com.prismtv.launcher.ui.components.atLeast
import com.prismtv.launcher.ui.components.lerpF
import com.prismtv.launcher.ui.glass.GlassSource
import com.prismtv.launcher.ui.glass.glass
import com.prismtv.launcher.ui.theme.LocalPrism

/**
 * The setup tour (data/SetupTour.kt), drawn like Settings: frosted glass over the Home Screen, the step's
 * artwork and words on the left, its choices on the right, and a dot for each step at the top. Choosing a
 * look changes the Home Screen behind it as you go.
 */
@Composable
fun SetupTourScreen(vm: LauncherViewModel) {
    val step = vm.tour
    // The last step stays drawn while the tour fades out.
    val holder = remember { arrayOfNulls<SetupTour.Step>(1) }
    if (step != null) holder[0] = step
    val shown = holder[0] ?: return
    val tState = animateFloatAsState(if (step != null) 1f else 0f, spring(dampingRatio = 0.9f, stiffness = 320f), label = "tour")
    val t by tState
    if (!tState.atLeast(0.002f)) return
    val theme = LocalPrism.current
    val p = theme.palette

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = t
                val s = lerpF(1.04f, 1f, t)
                scaleX = s
                scaleY = s
            }
            // Never Plain: Choose a Look says Home changes behind the page.
            .glass(RectangleShape, theme.popUpVeil(), GlassSource.SceneUi, rimStrength = 0f, lens = false, frosted = true)
            .drawBehind {
                drawRect(
                    Brush.radialGradient(
                        listOf(p.bgAccent.copy(alpha = 0.35f), Color.Transparent),
                        center = Offset(size.width * 0.25f, size.height * 0.42f),
                        radius = size.width * 0.5f,
                    )
                )
            }
    ) {
        val (lit, count) = vm.tourDots(shown)
        PageDots(lit, count, Modifier.align(Alignment.TopCenter).padding(top = 28.dp))
        AnimatedContent(
            targetState = shown,
            transitionSpec = {
                val forward = targetState.ordinal >= initialState.ordinal
                (fadeIn(tween(260)) + slideInHorizontally(tween(320)) { w -> if (forward) w / 10 else -w / 10 })
                    .togetherWith(fadeOut(tween(180)) + slideOutHorizontally(tween(260)) { w -> if (forward) -w / 10 else w / 10 })
            },
            label = "tourStep",
        ) { st ->
            val page = vm.tourPage(st)
            val rows = page.rows
            val focus = if (st == shown) vm.tourFocus.coerceIn(0, (rows.size - 1).coerceAtLeast(0)) else -1
            val focusedId = rows.getOrNull(focus)?.id
            // The focused choice's picture where it has one (a wallpaper, or what an Allow row is for).
            val art: Any = when {
                focusedId == null -> artOf(page.art)
                focusedId.startsWith("wp:") -> vm.wallpaperPreview(focusedId) ?: artOf(page.art)
                focusedId.startsWith("mat:") -> artOf("material")
                st == SetupTour.Step.Access -> glyphFor(focusedId) ?: artOf(page.art)
                else -> artOf(page.art)
            }
            Box(Modifier.fillMaxSize()) {
                Column(
                    Modifier
                        .offset(40.dp, 58.dp)
                        .width(400.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    PageArt(art, Modifier.size(228.dp), p)
                    VSpace(18.dp)
                    PText(
                        page.title, 26.sp, FontWeight.SemiBold, p.textPrimary,
                        Modifier.fillMaxWidth(), maxLines = 2, align = TextAlign.Center, lineHeight = 31.sp,
                    )
                    VSpace(10.dp)
                    PText(
                        page.body, 14.sp, FontWeight.Normal, p.textSecondary,
                        Modifier.fillMaxWidth(), maxLines = 8, align = TextAlign.Center, lineHeight = 20.sp,
                    )
                }
                SettingsList(
                    rows = rows,
                    focus = focus,
                    modifier = Modifier
                        .offset(458.dp, 96.dp)
                        .size(456.dp, 404.dp),
                    centre = true,
                )
            }
        }
    }
}

/** A page's artwork by name: the Prism TV logo, or a Settings glyph. */
private fun artOf(name: String): Any = if (name == "logo") LogoGlyph else glyphFor(name) ?: LogoGlyph

/** One dot per step; the current one is a longer pill, as on tvOS and iOS. */
@Composable
private fun PageDots(lit: Int, count: Int, modifier: Modifier) {
    val p = LocalPrism.current.palette
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            val on = i == lit
            val w by animateFloatAsState(if (on) 22f else 7f, spring(dampingRatio = 0.8f, stiffness = 420f), label = "dot")
            Box(
                Modifier
                    .width(w.dp)
                    .height(7.dp)
                    .background(p.textPrimary.copy(alpha = if (on) 0.9f else 0.28f), RoundedCornerShape(50))
            )
        }
    }
}
