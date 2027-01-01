package com.prismtv.launcher.ui.controlcentre

import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prismtv.launcher.CC
import com.prismtv.launcher.LauncherViewModel
import com.prismtv.launcher.i18n.I18n
import com.prismtv.launcher.system.InternetState
import com.prismtv.launcher.system.NetDetails
import com.prismtv.launcher.system.NetMath
import com.prismtv.launcher.system.SpeedResult
import com.prismtv.launcher.system.SpeedState
import com.prismtv.launcher.system.SpeedTest
import com.prismtv.launcher.ui.components.HSpace
import com.prismtv.launcher.ui.components.PIcon
import com.prismtv.launcher.ui.components.PText
import com.prismtv.launcher.ui.components.VSpace
import com.prismtv.launcher.ui.components.lerpF
import com.prismtv.launcher.ui.glass.GlassSource
import com.prismtv.launcher.ui.glass.glass
import com.prismtv.launcher.ui.theme.LocalPrism

/** The panel's top-right corner is the Wi-Fi tile's, so it unfolds out of it. */
private const val PanelW = 340f
private const val PanelRight = 960f - 34f
private const val PanelTop = 24f + 44f

/** Status colours: the bright system ones on dark glass, deeper ones that stay legible on light glass. */
private fun green(dark: Boolean) = if (dark) Color(0xFF30D158) else Color(0xFF1E8A3A)
private fun orange(dark: Boolean) = if (dark) Color(0xFFFF9F0A) else Color(0xFFC25400)

/**
 * Control Centre › Wi-Fi: the network the TV is on (signal, band, link speed, addresses), whether the
 * internet answers and how fast, and a download speed test. Left and Right move between Test Speed and
 * Network Settings; Back folds it into the Wi-Fi tile again.
 */
@Composable
internal fun ConnectionPanel(vm: LauncherViewModel, alpha: () -> Float, grow: () -> Float) {
    val theme = LocalPrism.current
    val p = theme.palette
    val fg = if (p.isDark) Color.White else p.textPrimary
    val dim = fg.copy(alpha = 0.66f)
    val net = vm.connection
    val d = net.details
    val internet = net.internet
    val speed = net.speed
    val f = vm.ccFocus
    val shape = RoundedCornerShape(28.dp)
    Box(
        Modifier
            .offset((PanelRight - PanelW).dp, PanelTop.dp)
            .width(PanelW.dp)
            .graphicsLayer {
                this.alpha = alpha()
                val s = lerpF(0.55f, 1f, grow())
                scaleX = s
                scaleY = s
                transformOrigin = TransformOrigin(1f, 0f)
            }
            .glass(shape, theme.overlayVeil(dark = 0.40f, light = 0.56f), GlassSource.Scene, elevation = 8.dp, blurredLens = true)
            .padding(horizontal = 18.dp, vertical = 16.dp)
    ) {
        Column(Modifier.fillMaxWidth()) {
            Header(d, internet, fg, dim)
            VSpace(12.dp)
            Divider(fg)
            VSpace(8.dp)
            Details(d, internet, fg, dim)
            VSpace(8.dp)
            Divider(fg)
            VSpace(10.dp)
            SpeedSection(d, internet, speed, net.last, fg, dim)
            VSpace(14.dp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val shown = (speed as? SpeedState.Done)?.result ?: net.last
                val label = when {
                    speed is SpeedState.Running -> "Stop"
                    shown != null || speed is SpeedState.Failed -> "Test Again"
                    else -> "Test Speed"
                }
                PanelButton(label, f == CC.NetTest, Modifier.weight(1f))
                PanelButton("Network Settings", f == CC.NetSettings, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Header(d: NetDetails?, internet: InternetState, fg: Color, dim: Color) {
    val dark = LocalPrism.current.palette.isDark
    Row(verticalAlignment = Alignment.CenterVertically) {
        val connected = d?.connected != false
        Box(
            Modifier
                .size(36.dp)
                .background(if (connected) LocalPrism.current.palette.accent else fg.copy(alpha = 0.22f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            val icon = when {
                d?.ethernet == true -> CcIcons.Ethernet
                connected -> CcIcons.wifiLit(3)
                else -> CcIcons.WifiOff
            }
            PIcon(icon, Color.White, 21.dp)
        }
        HSpace(12.dp)
        Column(Modifier.weight(1f)) {
            PText(d?.name ?: "Network", 15.sp, FontWeight.SemiBold, fg, lineHeight = 18.sp)
            val (status, color) = when (internet) {
                is InternetState.Online -> "Connected to the Internet" to green(dark)
                is InternetState.Problem -> internet.title to orange(dark)
                InternetState.Checking -> "Checking the Internet…" to dim
                InternetState.Idle -> (if (d == null) "Reading the Network…" else "") to dim
            }
            PText(status, 12.sp, FontWeight.Medium, color, lineHeight = 15.sp)
        }
    }
}

@Composable
private fun Details(d: NetDetails?, internet: InternetState, fg: Color, dim: Color) {
    val rows = buildList<Triple<String, String, Int>> {
        if (d != null && d.connected) {
            if (!d.ethernet && d.rssi != null) {
                val (word, bars) = NetMath.signal(d.rssi)
                add(Triple("Signal", I18n.tr(word) + " · ${d.rssi} dBm", bars))
            }
            if (!d.ethernet && d.band != null) add(Triple("Band", listOfNotNull(d.band, d.standard).joinToString(" · "), 0))
            else if (!d.ethernet && d.standard != null) add(Triple("Standard", d.standard, 0))
            d.linkMbps?.let { add(Triple("Link Speed", linkText(it), 0)) }
            d.ip?.let { add(Triple("IP Address", it, 0)) }
            d.router?.let { add(Triple("Router", it, 0)) }
            d.dns?.let { add(Triple("DNS", it, 0)) }
        }
        val ping = when (internet) {
            is InternetState.Online -> internet.pingMs?.let { ms -> "$ms ms" + (internet.jitterMs?.let { " · " + I18n.f("Jitter %d ms", it) } ?: "") } ?: "Test server unreachable"
            InternetState.Checking -> "Checking…"
            else -> null
        }
        ping?.let { add(Triple("Ping", it, 0)) }
    }
    if (rows.isEmpty()) {
        PText(
            (internet as? InternetState.Problem)?.hint ?: "Reading the network…",
            12.sp, FontWeight.Normal, dim, maxLines = 3, lineHeight = 16.sp,
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        rows.forEach { (label, value, bars) ->
            Row(Modifier.fillMaxWidth().height(18.dp), verticalAlignment = Alignment.CenterVertically) {
                PText(label, 12.sp, FontWeight.Normal, dim, Modifier.widthIn(max = 136.dp))
                HSpace(8.dp)
                PText(value, 12.sp, FontWeight.Medium, fg, Modifier.weight(1f), align = TextAlign.End)
                if (bars > 0) {
                    HSpace(8.dp)
                    SignalBars(bars, fg)
                }
            }
        }
    }
}

@Composable
private fun SpeedSection(d: NetDetails?, internet: InternetState, speed: SpeedState, last: SpeedResult?, fg: Color, dim: Color) {
    val ctx = LocalContext.current
    val shown = (speed as? SpeedState.Done)?.result ?: last?.takeIf { speed is SpeedState.Idle }
    PText("Download Speed", 11.sp, FontWeight.Medium, dim)
    VSpace(2.dp)
    Row(verticalAlignment = Alignment.Bottom) {
        val number = when (speed) {
            is SpeedState.Running -> speed.mbps?.let(NetMath::mbpsText) ?: "–"
            else -> shown?.mbps?.let(NetMath::mbpsText) ?: "–"
        }
        PText(number, 34.sp, FontWeight.SemiBold, fg, lineHeight = 38.sp)
        HSpace(6.dp)
        PText("Mbps", 14.sp, FontWeight.Medium, dim, Modifier.padding(bottom = 6.dp))
    }
    VSpace(4.dp)
    when {
        speed is SpeedState.Running -> {
            ProgressBar(speed.fraction, fg)
            VSpace(6.dp)
            PText(
                if (speed.pinging) "Measuring ping…" else I18n.f("Downloading… %d MB", speed.bytes / 1_000_000),
                12.sp, FontWeight.Normal, dim,
            )
        }
        speed is SpeedState.Failed -> PText(speed.message, 12.sp, FontWeight.Medium, orange(LocalPrism.current.palette.isDark), maxLines = 2, lineHeight = 16.sp)
        shown != null -> {
            PText(NetMath.verdict(shown.mbps), 12.5.sp, FontWeight.Medium, fg, maxLines = 2, lineHeight = 16.sp)
            hint(d, shown)?.let {
                VSpace(2.dp)
                PText(it, 11.5.sp, FontWeight.Normal, dim, maxLines = 2, lineHeight = 15.sp)
            }
            VSpace(4.dp)
            // The ping is in the rows above; this line is about the test itself.
            val meta = I18n.f("Used %d MB", (shown.bytes + 500_000) / 1_000_000) + " · " + I18n.f("Tested %s", whenText(ctx, shown.at))
            PText(meta, 11.sp, FontWeight.Normal, dim)
        }
        internet is InternetState.Problem && d?.connected != false ->
            PText(internet.hint, 12.sp, FontWeight.Normal, dim, maxLines = 3, lineHeight = 16.sp)
        else -> PText(
            I18n.f("How fast the internet is here, for streaming. A test uses up to %d MB.", SpeedTest.MaxBytes / 1_000_000),
            12.sp, FontWeight.Normal, dim, maxLines = 2, lineHeight = 16.sp,
        )
    }
}

/** What might be slowing the TV down, from what the panel knows. */
private fun hint(d: NetDetails?, r: SpeedResult): String? = when {
    d == null || !d.connected || d.ethernet -> if ((r.pingMs ?: 0) >= 100) "High ping: live TV and games may lag." else null
    d.rssi != null && d.rssi < -70 -> "The Wi-Fi signal is weak here. A router nearer the TV, or Ethernet, would help."
    d.band != null && !d.fiveGhzOrMore && r.mbps < 50 -> "On 2.4 GHz. A 5 GHz network, if the router has one, is usually faster."
    (r.pingMs ?: 0) >= 100 -> "High ping: live TV and games may lag."
    else -> null
}

private fun linkText(mbps: Int): String =
    if (mbps >= 1000 && mbps % 1000 == 0) "${mbps / 1000} Gbps" else "$mbps Mbps"

/** "3:42 PM" today, else "26 Nov" (in the menus' language). */
private fun whenText(ctx: android.content.Context, at: Long): String =
    if (DateUtils.isToday(at)) DateFormat.getTimeFormat(ctx).format(java.util.Date(at))
    else I18n.dateLocale.let { l -> java.text.SimpleDateFormat(DateFormat.getBestDateTimePattern(l, "dMMM"), l).format(java.util.Date(at)) }

@Composable
private fun Divider(fg: Color) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(fg.copy(alpha = 0.14f))
    )
}

@Composable
private fun ProgressBar(fraction: Float, fg: Color) {
    val shown by animateFloatAsState(fraction.coerceIn(0f, 1f), spring(dampingRatio = 1f, stiffness = 200f), label = "netProgress")
    Box(
        Modifier
            .fillMaxWidth()
            .height(4.dp)
            .background(fg.copy(alpha = 0.16f), CircleShape)
    ) {
        Box(
            Modifier
                .fillMaxWidth(shown.coerceAtLeast(0.02f))
                .height(4.dp)
                .background(LocalPrism.current.palette.accent, CircleShape)
        )
    }
}

@Composable
private fun SignalBars(bars: Int, fg: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
        for (i in 1..4) {
            Box(
                Modifier
                    .size(3.dp, (3 + i * 3).dp)
                    .background(if (i <= bars) fg else fg.copy(alpha = 0.25f), RoundedCornerShape(1.dp))
            )
        }
    }
}

@Composable
private fun PanelButton(label: String, focused: Boolean, modifier: Modifier) {
    val theme = LocalPrism.current
    val p = theme.palette
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, spring(dampingRatio = 0.62f, stiffness = 420f), label = "netButton")
    val fg = if (focused) p.textFocused else if (p.isDark) Color.White else p.textPrimary
    Box(
        modifier
            .height(38.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .then(
                if (focused) Modifier.shadow(14.dp, CircleShape).background(theme.controlFocused(), CircleShape)
                else Modifier.background(fg.copy(alpha = 0.13f), CircleShape)
            ),
        contentAlignment = Alignment.Center,
    ) {
        PText(label, 13.sp, FontWeight.SemiBold, fg)
    }
}
