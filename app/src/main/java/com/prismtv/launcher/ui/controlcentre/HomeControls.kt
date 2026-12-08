package com.prismtv.launcher.ui.controlcentre

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Power
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.DeviceHub
import androidx.compose.material.icons.rounded.ToggleOn
import androidx.compose.material.icons.rounded.Toys
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VerticalSplit
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.launcher.home.HaAction
import com.prismtv.launcher.home.HaEntity
import com.prismtv.launcher.home.SmartHomeLayout
import com.prismtv.launcher.home.SmartHome
import com.prismtv.launcher.ui.components.HSpace
import com.prismtv.launcher.ui.components.PIcon
import com.prismtv.launcher.ui.components.PText
import com.prismtv.launcher.ui.components.lerpF

/**
 * Control Centre's Home column (Smart Home, Prism Pro): your Home Assistant tiles and cameras, to the
 * left of Control Centre's own controls. OK toggles a tile (or runs a scene), hold OK on a light to
 * change its brightness with the arrows, OK on a camera to watch it full screen.
 */
@Composable
internal fun HomeColumn(focus: Int, t: Float, left: Float, clusterRight: Float) {
    val sh = SmartHome
    val slots = homeSlots()
    Box(
        Modifier
            .offset(left.dp, 24.dp)
            .size(SmartHomeLayout.ColumnW.dp, 500.dp)
            .graphicsLayer {
                alpha = t
                val s = lerpF(0.86f, 1f, t)
                scaleX = s
                scaleY = s
                // Grows from the same corner as the rest of Control Centre.
                transformOrigin = TransformOrigin((clusterRight - left) / SmartHomeLayout.ColumnW, 0f)
            }
    ) {
        // Header, level with the time pill's: the home's name, and how the connection is doing.
        Row(
            Modifier
                .size(SmartHomeLayout.ColumnW.dp, 32.dp)
                .padding(start = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PIcon(Icons.Rounded.Home, Color.White, 18.dp)
            HSpace(6.dp)
            PText(sh.name.ifEmpty { "Home" }, 16.sp, FontWeight.SemiBold, Color.White, shadow = true)
            val note = when (sh.status) {
                SmartHome.Status.Connecting -> if (sh.states.isEmpty()) "Connecting…" else null
                SmartHome.Status.Offline -> "Can't Connect"
                SmartHome.Status.SignInAgain -> "Sign In Again"
                else -> null
            }
            if (note != null) {
                HSpace(8.dp)
                PText(note, 12.sp, FontWeight.Medium, Color.White.copy(alpha = 0.78f), shadow = true)
            }
        }
        for (s in slots) {
            val m = Modifier.offset(s.x.dp, s.y.dp)
            when {
                s.isTile -> {
                    val id = sh.tiles.getOrNull(s.index) ?: continue
                    HomeTile(id, sh.states[id], focus == s.focus, adjusting = sh.adjusting == id, flashing = id in sh.flashing, modifier = m.size(s.w.dp, s.h.dp))
                }
                s.isCamera -> {
                    val id = sh.cameras.getOrNull(s.index) ?: continue
                    CameraCard(id, sh.states[id], focus == s.focus, big = s.h > SmartHomeLayout.SmallCameraH, modifier = m.size(s.w.dp, s.h.dp))
                }
                else -> SetupTile(focus == s.focus, m.size(s.w.dp, s.h.dp))
            }
        }
    }
}

/** The slots for what Smart Home shows now (Control Centre's drawing and the remote both use this). */
fun homeSlots(): List<SmartHomeLayout.Slot> {
    val sh = SmartHome
    val setup = sh.status == SmartHome.Status.SignInAgain
    return SmartHomeLayout.slots(sh.tiles.size, sh.cameras.size, setup)
}

private val LightOn = Color(0xFFFFC52E)
private val SwitchOn = Color(0xFF34C759)
private val FanOn = Color(0xFF5AC8FA)
private val SceneOn = Color(0xFFFF9F0A)

private fun iconFor(domain: String): ImageVector = when (domain) {
    "light" -> Icons.Rounded.Lightbulb
    "switch" -> Icons.Rounded.Power
    "fan" -> Icons.Rounded.Toys
    "input_boolean" -> Icons.Rounded.ToggleOn
    "scene" -> Icons.Rounded.AutoAwesome
    "script" -> Icons.Rounded.PlayArrow
    "cover" -> Icons.Rounded.VerticalSplit
    "button", "input_button" -> Icons.Rounded.TouchApp
    else -> Icons.Rounded.DeviceHub
}

private fun colourFor(domain: String): Color = when (domain) {
    "light" -> LightOn
    "fan" -> FanOn
    "scene", "script", "button", "input_button" -> SceneOn
    "cover" -> Color(0xFF0A84FF)
    else -> SwitchOn
}

/** What a tile says under its name. */
private fun stateLabel(e: HaEntity?, adjusting: Boolean): String = when {
    e == null -> "…"
    e.unavailable -> "Unavailable"
    // The tile's fill shows it's the brightness that's changing; the number has to fit beside the name.
    adjusting -> if (e.on) "${e.brightnessPct ?: 100}%" else "Off"
    e.action == HaAction.Activate -> if (e.domain == "scene") "Scene" else "Run"
    e.action == HaAction.Press -> "Press"
    e.domain == "cover" -> when (e.state) { "open" -> "Open"; "closed" -> "Closed"; "opening" -> "Opening…"; "closing" -> "Closing…"; else -> e.state.replaceFirstChar { it.uppercase() } }
    e.on -> e.brightnessPct?.let { "$it%" } ?: "On"
    else -> "Off"
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun HomeTile(id: String, e: HaEntity?, focused: Boolean, adjusting: Boolean, flashing: Boolean, modifier: Modifier) {
    val domain = id.substringBefore('.')
    val lit = e != null && !e.unavailable && (e.on || flashing)
    val accent = colourFor(domain)
    val shape = RoundedCornerShape(50)
    val level by animateFloatAsState(
        if (adjusting && e != null && e.on) (e.brightnessPct ?: 100) / 100f else 0f,
        spring(dampingRatio = 0.9f, stiffness = 500f), label = "brightness",
    )
    Tile(focused || adjusting, modifier, shape) { fg ->
        // Hold OK on a light: the tile fills with its brightness, like the iOS slider.
        if (adjusting) {
            Box(Modifier.fillMaxSize().clip(shape)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(level.coerceIn(0f, 1f)).background(accent.copy(alpha = 0.42f)))
            }
        }
        Row(
            Modifier
                .fillMaxSize()
                .padding(start = 8.dp, end = 7.dp)
                .graphicsLayer { alpha = if (e?.unavailable == true) 0.55f else 1f },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(26.dp)
                    .background(if (lit) accent else if (focused || adjusting) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.9f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                PIcon(iconFor(domain), if (lit) Color.White else Color(0xFF1C1C1E), 16.dp)
            }
            HSpace(6.dp)
            Column {
                // A name too long for the tile scrolls a few times while it has focus, then rests.
                PText(
                    e?.name ?: HaEntity.prettyId(id), 12.sp, FontWeight.Medium, fg,
                    if (focused) Modifier.basicMarquee(iterations = 3, initialDelayMillis = 900) else Modifier,
                    lineHeight = 14.sp,
                )
                PText(stateLabel(e, adjusting), 11.5.sp, FontWeight.Normal, fg.copy(alpha = 0.68f), lineHeight = 14.sp)
            }
        }
    }
}

@Composable
private fun CameraCard(id: String, e: HaEntity?, focused: Boolean, big: Boolean, modifier: Modifier) {
    val shape = RoundedCornerShape(if (big) 22.dp else 16.dp)
    val picture = SmartHome.snapshots[id]
    Tile(focused, modifier, shape, soft = true) { _ ->
        Box(Modifier.fillMaxSize().clip(shape).background(Color(0xFF15161A))) {
            if (picture != null) {
                Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, filterQuality = FilterQuality.Medium)
            } else {
                PIcon(Icons.Rounded.Videocam, Color.White.copy(alpha = 0.5f), if (big) 34.dp else 22.dp, Modifier.align(Alignment.Center))
            }
            // The camera's name on a soft shade along the bottom.
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .size(SmartHomeLayout.ColumnW.dp, if (big) 40.dp else 28.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f))))
            )
            Row(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = if (big) 12.dp else 8.dp, bottom = if (big) 8.dp else 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Start,
            ) {
                PIcon(Icons.Rounded.Videocam, Color.White, if (big) 14.dp else 11.dp)
                HSpace(4.dp)
                PText(e?.name ?: HaEntity.prettyId(id), if (big) 12.sp else 10.5.sp, FontWeight.SemiBold, Color.White, shadow = true)
            }
        }
        if (focused) Box(Modifier.fillMaxSize().border(2.dp, Color.White, shape))
    }
}

@Composable
private fun SetupTile(focused: Boolean, modifier: Modifier) {
    val sh = SmartHome
    val (title, subtitle) = when (sh.status) {
        SmartHome.Status.SignInAgain -> "Sign In Again" to "Settings › Smart Home"
        else -> "Choose Accessories" to "Settings › Smart Home"
    }
    Tile(focused, modifier, RoundedCornerShape(50)) { fg ->
        Row(Modifier.fillMaxSize().padding(start = 8.dp, end = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(26.dp).background(SceneOn, CircleShape), contentAlignment = Alignment.Center) {
                PIcon(Icons.Rounded.Home, Color.White, 16.dp)
            }
            HSpace(6.dp)
            Column {
                PText(title, 12.sp, FontWeight.Medium, fg, lineHeight = 14.sp)
                PText(subtitle, 11.5.sp, FontWeight.Normal, fg.copy(alpha = 0.68f), lineHeight = 14.sp)
            }
        }
    }
}
