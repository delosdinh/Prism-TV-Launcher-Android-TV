package com.prismtv.launcher.ui.search

import androidx.compose.animation.core.animateFloatAsState
import com.prismtv.launcher.ui.components.atLeast
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.launcher.AppSearchResult
import com.prismtv.launcher.InAppSearchHeading
import com.prismtv.launcher.InAppSearchResult
import com.prismtv.launcher.LauncherViewModel
import com.prismtv.launcher.SearchResult
import com.prismtv.launcher.SettingSearchResult
import com.prismtv.launcher.TitleSearchResult
import com.prismtv.launcher.ui.components.AppArtwork
import com.prismtv.launcher.ui.components.PIcon
import com.prismtv.launcher.ui.components.PText

/** Card size on the 960 × 540 canvas, and the gap between cards. */
private const val CardW = 150f
private const val CardH = 84f
private const val Gap = 22f
private const val RowLeft = 60f
/** Extra space between Prism's own results and the "Search in Apps" cards. */
private const val SectionGap = 26f
/** How close "Search in Apps" comes before "Top Results" has faded out. */
private const val HeadingHandOver = 180f
/** Room left of the first card beside the ABC keyboard, for its focus growth and shadow. */
private const val SideClipPad = 28f

/**
 * Prism Search, as on tvOS: results in a row above Prism's keyboard, updating with each letter. Up
 * from the keyboard's top row moves into them; Down goes back to typing.
 */
@Composable
fun SearchResults(vm: LauncherViewModel) {
    val open = vm.searchOpen
    val tState = animateFloatAsState(if (open) 1f else 0f, spring(dampingRatio = 0.86f, stiffness = 300f), label = "search")
    val t by tState
    if (!tState.atLeast(0.01f)) return
    val results = vm.searchResults
    val focus = vm.searchFocus
    val ink = searchInk()
    val side = com.prismtv.launcher.ui.keyboard.KeyboardLayout.alphabetical
    // With the ABC keyboard down the left (as on Apple TV) the results sit to its right.
    val left = if (side) com.prismtv.launcher.ui.keyboard.SideKeyboardLayout.Right + 32f else RowLeft
    // Prism's own results, then (a little apart, under their own heading) each app's own search.
    val split = results.indexOfFirst { it is InAppSearchResult }
    fun xOf(i: Int): Float = i * (CardW + Gap) + if (split > 0 && i >= split) SectionGap else 0f
    // The row scrolls so the focused card stays on screen.
    val visible = ((960f - left - RowLeft) / (CardW + Gap)).toInt().coerceAtLeast(1)
    val first = if (focus < 0) 0 else (focus - visible + 2).coerceIn(0, (results.size - visible).coerceAtLeast(0))
    val scroll by animateFloatAsState(xOf(first), spring(dampingRatio = 0.9f, stiffness = 260f), label = "searchScroll")

    // A deeper shade over the top of the screen, so results read clearly over the Top Shelf (the ABC
    // keyboard brings its own backdrop instead).
    if (!com.prismtv.launcher.ui.keyboard.KeyboardLayout.alphabetical) Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = t }
            .background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.62f), 0.42f to Color.Black.copy(alpha = 0.38f), 0.6f to Color.Transparent))
    )
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = t; translationY = (1f - t) * -24.dp.toPx() }
    ) {
        // "Search in Apps" slides along with its cards, then waits at the left as the row scrolls on,
        // taking over from "Top Results" (which fades as it arrives).
        val inX = if (split > 0) left + xOf(split) - scroll else Float.MAX_VALUE
        PText(
            vm.searchHeading, 14.sp, FontWeight.SemiBold, ink.copy(alpha = 0.78f * ((inX - left) / HeadingHandOver).coerceIn(0f, 1f)),
            Modifier.offset(left.dp, 22.dp), shadow = searchShadow(),
        )
        if (split > 0) PText(
            InAppSearchHeading, 14.sp, FontWeight.SemiBold, ink.copy(alpha = 0.78f),
            Modifier.offset(inX.coerceAtLeast(left).dp, 22.dp), shadow = searchShadow(),
        )
        if (results.isEmpty() && vm.keyboardText.isNotBlank()) {
            PText(
                "Try another word, or an app's name.", 13.sp, FontWeight.Normal, ink.copy(alpha = 0.6f),
                Modifier.offset(left.dp, 46.dp), shadow = searchShadow(),
            )
        }
        // Beside the ABC keyboard, cards scrolled off to the left go under its edge instead of over its keys.
        val clipLeft = if (side) left - SideClipPad else 0f
        Box(
            Modifier
                .offset(clipLeft.dp, 0.dp)
                .fillMaxSize()
                .then(if (side) Modifier.clipToBounds() else Modifier)
        ) {
            results.forEachIndexed { i, r ->
                key(r.key) {
                    val x = left + xOf(i) - scroll
                    if (x > clipLeft - CardW - 40f && x < 1000f) ResultCard(vm, r, i == focus, x - clipLeft)
                }
            }
        }
    }
}

@Composable
private fun ResultCard(vm: LauncherViewModel, r: SearchResult, focused: Boolean, x: Float) {
    val grow by animateFloatAsState(if (focused) 1.1f else 1f, spring(dampingRatio = 0.7f, stiffness = 320f), label = "resultGrow")
    val lift by animateFloatAsState(if (focused) 1f else 0f, tween(200), label = "resultLift")
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier
            .offset(x.dp, 46.dp)
            .width(CardW.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(CardW.dp, CardH.dp)
                .graphicsLayer {
                    scaleX = grow
                    scaleY = grow
                    shadowElevation = (6f + 18f * lift).dp.toPx()
                    this.shape = shape
                    clip = true
                }
                .background(Color(0xFF24262C))
                .then(if (focused) Modifier.border(2.dp, Color.White.copy(alpha = 0.85f), shape) else Modifier)
        ) {
            when (r) {
                is AppSearchResult -> AppArtwork(r.app)
                is TitleSearchResult -> {
                    val art = vm.thumb(r.item.art, 400)
                    if (art != null) Image(art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.65f)))
                    )
                    PText(
                        r.item.appLabel.uppercase(), 8.sp, FontWeight.SemiBold, Color.White.copy(alpha = 0.8f),
                        Modifier.align(Alignment.BottomStart).padding(start = 9.dp, bottom = 7.dp), letterSpacing = 0.8.sp,
                        raw = true,
                    )
                }
                is SettingSearchResult -> Box(
                    Modifier
                        .fillMaxSize()
                        .background(Brush.verticalGradient(listOf(Color(0xFFA3A6AE), Color(0xFF6C6F77)))),
                    contentAlignment = Alignment.Center,
                ) { PIcon(Icons.Rounded.Settings, Color.White, 40.dp) }
                is InAppSearchResult -> {
                    // The app's own artwork, with a magnifier: this opens its search, not the app.
                    AppArtwork(r.app)
                    Box(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(7.dp)
                            .size(26.dp)
                            .background(Color.Black.copy(alpha = 0.6f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { PIcon(Icons.Rounded.Search, Color.White, 16.dp) }
                }
            }
        }
        val sub = when (r) {
            is AppSearchResult -> "App"
            is TitleSearchResult -> r.item.meta.ifBlank { r.item.appLabel }
            is SettingSearchResult -> r.where
            is InAppSearchResult -> com.prismtv.launcher.i18n.I18n.f("Search \u201C%s\u201D", r.query)
        }
        PText(
            r.label, 12.sp, FontWeight.SemiBold, searchInk().copy(alpha = if (focused) 1f else 0.85f),
            Modifier.padding(top = if (focused) 12.dp else 8.dp), align = TextAlign.Center, shadow = searchShadow(),
            // Apps' and titles' own names; places in Settings are Prism TV's words.
            raw = r !is SettingSearchResult,
        )
        PText(sub, 10.sp, FontWeight.Normal, searchInk().copy(alpha = 0.6f), align = TextAlign.Center, shadow = searchShadow(), raw = r is TitleSearchResult)
    }
}

/** White over the Home Screen; the System Colour's text colour over the ABC keyboard's Settings-style backdrop. */
@Composable
private fun searchInk(): Color =
    if (com.prismtv.launcher.ui.keyboard.KeyboardLayout.alphabetical) com.prismtv.launcher.ui.theme.LocalPrism.current.palette.textPrimary else Color.White

/** A soft shadow under white text only: under dark text (Light) it just smudges it. */
@Composable
private fun searchShadow(): Boolean = searchInk().luminance() > 0.5f
