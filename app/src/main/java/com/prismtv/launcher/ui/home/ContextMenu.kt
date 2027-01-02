package com.prismtv.launcher.ui.home

import androidx.compose.animation.core.animateFloatAsState
import com.prismtv.launcher.ui.components.atLeast
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.launcher.ContextMenuState
import com.prismtv.launcher.LauncherViewModel
import com.prismtv.launcher.MenuAction
import com.prismtv.launcher.data.AppItem
import com.prismtv.launcher.data.FolderItem
import com.prismtv.launcher.ui.ContextMenuLayout
import com.prismtv.launcher.ui.HomeLayout
import com.prismtv.launcher.ui.components.AppArtwork
import com.prismtv.launcher.ui.components.FolderArtwork
import com.prismtv.launcher.ui.components.HSpace
import com.prismtv.launcher.ui.components.PIcon
import com.prismtv.launcher.ui.components.PText
import com.prismtv.launcher.ui.components.lerpF
import com.prismtv.launcher.ui.glass.GlassSource
import com.prismtv.launcher.ui.glass.glass
import com.prismtv.launcher.ui.theme.Appearance
import com.prismtv.launcher.ui.theme.LocalPrism

/**
 * The removing row's red. Prism TV's own (FF453A) didn't read at this size on see-through glass, on the SHIELD in every
 * style, so it's deeper under dark words and on the focused row, and paler under white words.
 */
private val DestructiveOnLight = Color(0xFFD70015)
private val DestructiveOnDark = Color(0xFFFF9C94)

/**
 * Hold-OK context menu in the iOS 26 style: a rounded glass sheet beside the lifted tile, icons leading
 * each row, the destructive action first in red. Its glass follows Settings › Material: Liquid (tinted,
 * dark and frosted with a bent rim), Clear (light and see-through) or Frosted.
 */
@Composable
fun ContextMenuHost(vm: LauncherViewModel) {
    val holder = remember { arrayOfNulls<ContextMenuState>(1) }
    val live = vm.contextMenu
    if (live != null) holder[0] = live
    val m = holder[0] ?: return
    val tState = animateFloatAsState(if (live != null) 1f else 0f, spring(dampingRatio = 0.78f, stiffness = 420f), label = "menu")
    val t by tState
    if (!tState.atLeast(0.002f)) return
    val theme = LocalPrism.current
    val p = theme.palette

    // Submenus (Add to Folder) keep a small title; the main menu has none, like iOS.
    val showTitle = m.actions.any { it.id.startsWith("pick:") }
    val a = m.anchor
    val place = ContextMenuLayout.place(a, m.actions.size, showTitle)
    val origin = when (place.side) {
        ContextMenuLayout.Side.Below -> TransformOrigin(0.5f, 0f)
        ContextMenuLayout.Side.Above -> TransformOrigin(0.5f, 1f)
        ContextMenuLayout.Side.Right -> TransformOrigin(0f, 0.5f)
        ContextMenuLayout.Side.Left -> TransformOrigin(1f, 0.5f)
    }

    // Clear: a light, see-through sheet with dark text. Liquid (tinted): dark frosted glass. Frosted: classic.
    // Balanced gets its own sheet: translucent indigo with white text, lavender focus.
    val balanced = p.appearance == Appearance.Balanced
    val lightSheet = !balanced && (theme.clear || !p.isDark)
    val sheetTint = when {
        balanced -> when {
            theme.clear -> Color(0xFF8F8FB5).copy(alpha = 0.40f)
            theme.liquid -> Color(0xFF3E4370).copy(alpha = 0.64f)
            else -> Color(0xFF5C6192).copy(alpha = 0.88f)
        }
        theme.clear -> Color.White.copy(alpha = if (p.isDark) 0.34f else 0.42f)
        theme.liquid -> if (p.isDark) Color(0xFF1C1C22).copy(alpha = 0.58f) else Color.White.copy(alpha = 0.62f)
        else -> theme.menuFrost()
    }
    val ink = if (lightSheet) Color(0xFF111114) else Color.White

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = t }
                .background(Color.Black.copy(alpha = 0.38f))
        )
        // The held tile stays lifted above the dimmed screen.
        Box(
            Modifier
                .offset(a.left.dp, a.top.dp)
                .size(a.width.dp, a.height.dp)
                .graphicsLayer {
                    alpha = t
                    val s = HomeLayout.FocusScale + 0.04f * t
                    scaleX = s
                    scaleY = s
                    shadowElevation = 30.dp.toPx()
                    shape = RoundedCornerShape(13.dp)
                    clip = true
                }
        ) {
            when (val item = m.item) {
                is AppItem -> AppArtwork(item.app)
                is FolderItem -> FolderArtwork(item, plate = Color.White.copy(alpha = if (p.isDark) 0.22f else 0.45f))
            }
        }
        Column(
            Modifier
                .offset(place.left.dp, place.top.dp)
                .width(ContextMenuLayout.W.dp)
                .graphicsLayer {
                    alpha = t
                    val s = lerpF(0.8f, 1f, t)
                    scaleX = s
                    scaleY = s
                    transformOrigin = origin
                }
                .glass(
                    RoundedCornerShape(ContextMenuLayout.Radius.dp), sheetTint, GlassSource.Full,
                    elevation = 30.dp, frosted = true, bentRim = theme.liquid,
                )
                .padding(ContextMenuLayout.Pad.dp)
        ) {
            if (showTitle) {
                PText(
                    m.title, 13.sp, FontWeight.SemiBold, ink.copy(alpha = 0.6f),
                    Modifier
                        .height(ContextMenuLayout.TitleH.dp)
                        .padding(start = 12.dp, end = 12.dp, top = 7.dp),
                    // An app's own name stays as it is.
                    raw = m.app != null && m.title == m.app.label,
                )
            }
            val first = ContextMenuLayout.firstVisible(vm.contextFocus, m.actions.size)
            m.actions.drop(first).take(ContextMenuLayout.MaxRows).forEachIndexed { i, action ->
                MenuRow(action, focused = live != null && first + i == vm.contextFocus, ink = ink, lightSheet = lightSheet)
            }
        }
    }
}

@Composable
private fun MenuRow(action: MenuAction, focused: Boolean, ink: Color, lightSheet: Boolean) {
    val theme = LocalPrism.current
    val p = theme.palette
    val scale by animateFloatAsState(if (focused) 1.03f else 1f, spring(dampingRatio = 0.7f, stiffness = 480f), label = "menuRow")
    val shape = RoundedCornerShape(50)
    val fg = when {
        action.destructive -> if (focused || lightSheet) DestructiveOnLight else DestructiveOnDark
        focused -> p.textFocused
        else -> ink
    }
    Row(
        Modifier
            .fillMaxWidth()
            .height(ContextMenuLayout.RowH.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .then(
                if (focused) {
                    Modifier.background(if (p.appearance == Appearance.Balanced) p.liquidFocus else Color.White.copy(alpha = 0.94f), shape)
                } else Modifier
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PIcon(action.icon, fg, 15.dp)
        HSpace(9.dp)
        PText(action.label, 12.5.sp, if (focused) FontWeight.SemiBold else FontWeight.Medium, fg, Modifier.weight(1f))
    }
}
