package com.prismtv.launcher.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.prismtv.launcher.R
import com.prismtv.launcher.data.FocusEffect
import com.prismtv.launcher.data.GlassMaterial
import com.prismtv.launcher.data.LabelMode
import com.prismtv.launcher.data.MaterialStyle
import com.prismtv.launcher.data.UiTransparency
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class Appearance { Light, Balanced, Dark }

/**
 * Colour tokens, taken from the Light / Balanced / Dark design sheets
 * (Settings UI component libraries + Liquid Glass and Classic control libraries).
 */
@Immutable
data class PrismPalette(
    val appearance: Appearance,
    val isDark: Boolean,
    // Surfaces
    val bgBase: Color,
    val bgAccent: Color,
    val panelGlass: Color,
    val panelOpacity: Float,
    val backgroundDim: Float,
    // Settings buttons
    val buttonUnfocused: Color,
    val buttonFocused: Color,
    // Text
    val textPrimary: Color,
    val textSecondary: Color,
    val textFocused: Color,
    // Liquid Glass controls
    val liquidIdle: Color,
    val liquidFocus: Color,
    val liquidTint: Color,
    val liquidEdge: Color,
    // Classic (frosted) controls
    val classicBase: Color,
    val classicFocused: Color,
    val classicSecondary: Color,
    val classicDisabled: Color,
    // Semantic
    val accent: Color,
    // Settings: a row at rest (its rim in Dark only), and a switch that's off
    val rowIdle: Color,
    val switchOff: Color,
    /** The same switch on the focused (white) row. */
    val switchOffFocused: Color = Color(0xFF7C8296).copy(alpha = 0.42f),
    /** A slider's track and step dots. */
    val track: Color = textSecondary,
) {
    /**
     * How solid faded words are on a Settings page: in Light and Balanced, words at half strength or more keep only 30 % of their
     * distance to solid (80 % becomes 94 %), so they read over the Home Screen showing through. The same as in Prism TV.
     */
    fun wordsAlpha(alpha: Float): Float =
        if (appearance != Appearance.Dark && alpha >= 0.5f) 1f - (1f - alpha) * 0.3f else alpha
}

/**
 * Apple's system blue as iOS 26 and tvOS 26 set it (Human Interface Guidelines, Color): [Light], and [Dark] on dark
 * surfaces, Balanced's included (it has white words too).
 */
object AppleBlue {
    val Light = Color(0xFF0088FF)
    val Dark = Color(0xFF0091FF)
}

object Palettes {
    val Light = PrismPalette(
        appearance = Appearance.Light, isDark = false,
        bgBase = Color(0xFFD6D9E8), bgAccent = Color(0xFFB8C5E3),
        panelGlass = Color(0xFFE4E7EF), panelOpacity = 0.85f, backgroundDim = 0.30f,
        buttonUnfocused = Color(0xFFB9C0D1), buttonFocused = Color(0xFFF5F6FA),
        textPrimary = Color(0xFF161923), textSecondary = Color(0xFF626879), textFocused = Color(0xFF11131A),
        liquidIdle = Color(0xFFB9C0D1), liquidFocus = Color(0xFFFFFFFF), liquidTint = Color(0xFFF4F6FF), liquidEdge = Color(0xFFFFFFFF),
        classicBase = Color(0xFFE8EAF3), classicFocused = Color(0xFFFFFFFF), classicSecondary = Color(0xFFF2F4F9), classicDisabled = Color(0xFFD5D8E1),
        accent = AppleBlue.Light,
        rowIdle = Color(0xFFF5F6FA).copy(alpha = 0.50f), switchOff = Color(0xFF8E96AC).copy(alpha = 0.46f),
    )

    val Balanced = PrismPalette(
        appearance = Appearance.Balanced, isDark = true,
        bgBase = Color(0xFF454B76), bgAccent = Color(0xFF71628E),
        panelGlass = Color(0xFF777BA5), panelOpacity = 0.75f, backgroundDim = 0.35f,
        buttonUnfocused = Color(0xFF666D94), buttonFocused = Color(0xFFDADCF0),
        textPrimary = Color(0xFFF4F4FA), textSecondary = Color(0xFFC4C7DE), textFocused = Color(0xFF181B30),
        liquidIdle = Color(0xFF666D94), liquidFocus = Color(0xFFE6E7FF), liquidTint = Color(0xFF8F8FB5), liquidEdge = Color(0xFFD8D9F5),
        classicBase = Color(0xFF757BA7), classicFocused = Color(0xFFF2F2F7), classicSecondary = Color(0xFF8F8FB5), classicDisabled = Color(0xFF666D94),
        accent = AppleBlue.Dark,
        rowIdle = Color(0xFF8A90BC).copy(alpha = 0.42f), switchOff = Color(0xFF4E5378).copy(alpha = 0.70f),
    )

    val Dark = PrismPalette(
        appearance = Appearance.Dark, isDark = true,
        bgBase = Color(0xFF101319), bgAccent = Color(0xFF292E39),
        panelGlass = Color(0xFF30343D), panelOpacity = 0.85f, backgroundDim = 0.45f,
        buttonUnfocused = Color(0xFF454951), buttonFocused = Color(0xFFE4E5E9),
        textPrimary = Color(0xFFF5F5F7), textSecondary = Color(0xFFA1A5AF), textFocused = Color(0xFF111318),
        liquidIdle = Color(0xFF454951), liquidFocus = Color(0xFFE4E5E9), liquidTint = Color(0xFF30343D), liquidEdge = Color(0xFFA5AEC8),
        classicBase = Color(0xFF3A3C45), classicFocused = Color(0xFFE4E5E9), classicSecondary = Color(0xFF4A4D57), classicDisabled = Color(0xFF30343D),
        accent = AppleBlue.Dark,
        rowIdle = Color(0xFF454951).copy(alpha = 0.50f), switchOff = Color(0xFF3A3D45).copy(alpha = 0.85f),
    )

    fun of(a: Appearance): PrismPalette = when (a) {
        Appearance.Light -> Light
        Appearance.Balanced -> Balanced
        Appearance.Dark -> Dark
    }

    /**
     * Settings and the setup tour, in the same colours as Prism TV's Settings (the user's pick, 31 December 2026):
     * Dark is neutral greys on black instead of navy, and the second words are the ones Prism TV and Prism for Kodi
     * use. Light's and Balanced's surfaces stay the launcher's. The Home Screen's glass
     * keeps [of].
     */
    private val SettingsLight = Light.copy(textSecondary = Color(0xFF222226))

    private val SettingsBalanced = Balanced.copy(textSecondary = Color(0xFFF2F2FC))

    private val PopUpDark = Dark.copy(bgBase = Color(0xFF000000), bgAccent = Color(0xFF2C2C2E))

    private val SettingsDark = PopUpDark.copy(
        textSecondary = Color(0xFFA1A1A6), track = Color(0xFFA1A1A6),
        rowIdle = Color(0xFF48484A).copy(alpha = 0.50f),
        switchOff = Color(0xFF39393D).copy(alpha = 0.85f), switchOffFocused = Color(0xFF7C7C80).copy(alpha = 0.42f),
    )

    /** Pop-ups, Search, the side keyboard and the passcode pad: in Dark, black behind them as in Settings (not navy). */
    fun popUp(a: Appearance): PrismPalette = if (a == Appearance.Dark) PopUpDark else of(a)

    fun settings(a: Appearance): PrismPalette = when (a) {
        Appearance.Light -> SettingsLight
        Appearance.Balanced -> SettingsBalanced
        Appearance.Dark -> SettingsDark
    }
}

val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)

@Immutable
data class PrismTheme(
    val palette: PrismPalette,
    val material: GlassMaterial,
    val reduceTransparency: Boolean,
    val focusEffect: FocusEffect,
    val labels: LabelMode,
    /** Material Colour › Clear Glass: the glass without most of its tint. */
    val clearTint: Boolean = false,
    /** Settings › Appearance › Material Design: how full the glass is. */
    val step: MaterialStyle = MaterialStyle.SolidLiquid,
    /** Settings › Appearance › Settings Background (pop-ups follow it too). */
    val ui: UiTransparency = UiTransparency.Medium,
    /** tvOS focus motion (springy settle, lean, edge nudge). */
    val wobble: Boolean = true,
    /** Settings › Home Screen › Tilt Size: how far the lean goes, 1 = as it was before there was a setting. */
    val tiltSize: Float = 1f,
    /** Lite Mode: glass uses pre-blurred artwork (no live blur, no refraction) and motion is pared back. */
    val lite: Boolean = false,
) {
    /** Lens materials (Liquid and Clear) bend the backdrop; Frosted only blurs it. */
    val liquid: Boolean get() = material == GlassMaterial.Liquid || material == GlassMaterial.Clear
    /** Material Colour › Clear Glass: untinted glass (menus and folders take their Clear look). */
    val clear: Boolean get() = material == GlassMaterial.Clear || clearTint

    /**
     * Liquid Glass blurs what's inside it before the lens bends it, so words on it stay readable (Apple's regular
     * glass). Clear and Thin Liquid Glass stay sharp inside (Apple's clear glass, for pictures and video).
     */
    val blurredInside: Boolean get() = liquid && step == MaterialStyle.SolidLiquid

    /** Which of [GlassTints]' colours the glass takes. */
    private val look: GlassTints.Look
        get() = if (clear) GlassTints.Look.Clear else when (palette.appearance) {
            Appearance.Light -> GlassTints.Look.Light
            Appearance.Balanced -> GlassTints.Look.Balanced
            Appearance.Dark -> GlassTints.Look.Dark
        }

    /**
     * How much of a tint is kept. Material Design's Clear steps ([step]) and Material Colour › Clear Glass ([clear])
     * each take some away; Thin Liquid Glass takes half as much as Clear Liquid Glass.
     */
    private fun keep(glass: Float, tint: Float): Float = when {
        step.clear -> glass
        step == MaterialStyle.ThinLiquid -> (1f + glass) / 2f
        else -> 1f
    } * (if (clear) tint else 1f)

    /** Veil strength for lens glass. */
    private fun veil(a: Float): Float = a * keep(0.6f, 0.6f)

    /**
     * The dock's and every button's Frosted tint. Opaque is drawn solid, in its own colour. [luma] is how bright the
     * picture under it is, for the one glass that needs to know ([GlassTints.brightDim]).
     */
    private fun frost(luma: Float): Color {
        if (step == MaterialStyle.Opaque) return palette.panelGlass.copy(alpha = palette.panelOpacity)
        val t = GlassTints.frosted(look, palette.appearance, step)
        return (if (whiteOnFrost) GlassTints.over(GlassTints.brightDim(luma), t) else t).colour()
    }

    private val whiteOnFrost: Boolean get() = !liquid && GlassTints.whiteWords(look, step)

    /** Words on [pillFill]: white, but dark on Light's pale glass. */
    val pillInk: Color get() = if (palette.isDark || whiteOnFrost) Color.White else palette.textPrimary

    /**
     * Frosted glass over a dimmed screen (Control Centre, the sidebar) or with a banner's words on it. It blurs the
     * undimmed screen, so it's this launcher's denser frost, as Prism TV keeps for its panels; its words follow the
     * palette's.
     */
    private fun fullFrost(share: Float): Color = palette.panelGlass.copy(alpha = palette.panelOpacity * share * keep(0.7f, 0.72f))

    /** Menus' Frosted tint: their own, whatever the dock's (their look wasn't part of the shared design). */
    fun menuFrost(): Color = palette.panelGlass.copy(alpha = palette.panelOpacity * 0.9f * keep(0.7f, 0.72f))

    /**
     * What Settings lie on: the frosted Home Screen under this tint. More See-Through (High) shows the most of it
     * (a lighter tint, a shorter blur), Less See-Through (Low) the least. Plain is the page's own colour, solid.
     */
    fun settingsVeil(): Color = if (ui == UiTransparency.Plain) palette.bgBase else popUpVeil()

    /** The same for what isn't Settings (the side keyboard): under Plain it stays Blurred. */
    fun popUpVeil(): Color = uiVeil(palette, ui)

    /**
     * Liquid Glass tint for this appearance, from the control library: frosty #F4F6FF (Light),
     * translucent lavender #8F8FB5 (Balanced), smoked #30343D (Dark).
     */
    private fun liquidVeil(light: Float, balanced: Float, dark: Float): Color = palette.liquidTint.copy(
        alpha = veil(
            when (palette.appearance) {
                Appearance.Light -> light
                Appearance.Balanced -> balanced
                Appearance.Dark -> dark
            }
        )
    )

    /** Floating controls (Control Centre tiles, sidebar): clear glass with a light veil for legibility. */
    fun controlGlass(): Color = if (liquid) liquidVeil(0.38f, 0.50f, 0.56f) else fullFrost(0.9f)

    /** Dialogs, banners and the keyboard: denser so text stays legible; Settings Background sets how much. */
    fun sheetFill(): Color {
        val base = if (liquid) (if (palette.isDark) 0.74f else 0.80f) else palette.panelOpacity
        val k = when (ui) { UiTransparency.High -> 0.80f; UiTransparency.Medium, UiTransparency.Plain -> 0.93f; UiTransparency.Low -> 1.08f }
        return palette.panelGlass.copy(alpha = (base * k).coerceAtMost(0.96f))
    }

    /** Notification banners: they follow Material (a Liquid Glass lens with a legible veil, or frosted). */
    fun bannerFill(): Color = if (liquid) liquidVeil(0.56f, 0.64f, 0.68f) else fullFrost(0.94f)

    /** The dock tray on the Home Screen. */
    fun trayFill(luma: Float = 0f): Color =
        if (liquid) GlassTints.liquid(look, palette.appearance, step, GlassTints.Role.Dock).colour() else frost(luma)

    /** Small floating pills (time pill, hero buttons). */
    fun pillFill(luma: Float = 0f): Color =
        if (liquid) GlassTints.liquid(look, palette.appearance, step, GlassTints.Role.Control).colour() else frost(luma)

    fun controlIdle(): Color = if (liquid) palette.liquidIdle.copy(alpha = 0.42f) else palette.classicBase.copy(alpha = 0.78f)

    fun controlFocused(): Color = if (liquid) palette.liquidFocus else palette.classicFocused

    /**
     * Veil for lens panels drawn over a dimmed screen (menus, sidebar, Control Centre). The lens samples
     * the undimmed screen, so Liquid carries the scrim's dimming for legibility; Clear stays see-through.
     */
    fun overlayVeil(dark: Float, light: Float): Color {
        if (!liquid) return controlGlass()
        // The tint is lighter than black, so it needs a little more of it to carry the same dimming.
        val a = if (palette.isDark) (dark * 1.45f).coerceAtMost(0.85f) else light
        return palette.liquidTint.copy(alpha = a * keep(0.67f, 0.67f))
    }

    fun edgeBrush(strength: Float = 1f): Brush = if (liquid) {
        Brush.linearGradient(
            0f to palette.liquidEdge.copy(alpha = 0.70f * strength),
            0.45f to palette.liquidEdge.copy(alpha = 0.06f * strength),
            1f to palette.liquidEdge.copy(alpha = 0.32f * strength),
        )
    } else {
        Brush.linearGradient(
            listOf(Color.White.copy(alpha = 0.10f * strength), Color.White.copy(alpha = 0.05f * strength))
        )
    }
}

private fun Tint.colour(): Color = Color(0xFF000000.toInt() or rgb).copy(alpha = alpha)

/** The tint over the blurred screen behind Settings and full-screen keyboards. */
fun uiVeil(p: PrismPalette, level: UiTransparency): Color {
    val a = when (level) {
        UiTransparency.High -> if (p.isDark) 0.50f else 0.42f
        UiTransparency.Medium, UiTransparency.Plain -> if (p.isDark) 0.64f else 0.56f
        UiTransparency.Low -> if (p.isDark) 0.80f else 0.72f
    }
    return (if (p.isDark) p.bgBase else Color.White).copy(alpha = a)
}

/** Blur behind Settings and pop-ups for each Settings Background. Plain is for Settings; pop-ups stay Blurred under it. */
fun uiBlurRadius(level: UiTransparency): Dp = when (level) {
    UiTransparency.High -> 18.dp
    UiTransparency.Medium, UiTransparency.Plain -> 28.dp
    UiTransparency.Low -> 40.dp
}

/** Colour lift behind Settings and pop-ups: More See-Through is the most vivid, like Liquid Glass. */
fun uiSaturation(level: UiTransparency): Float = when (level) {
    UiTransparency.High -> 1.38f
    UiTransparency.Medium, UiTransparency.Plain -> 1.18f
    UiTransparency.Low -> 1.0f
}

val LocalPrism = staticCompositionLocalOf {
    PrismTheme(Palettes.Dark, GlassMaterial.Liquid, false, FocusEffect.GrowShrink, LabelMode.Focused)
}

/** The Home Screen's theme (Material Design and Material Colour), for Settings' live previews drawn inside uiTheme. */
val LocalHomeTheme = staticCompositionLocalOf<PrismTheme?> { null }
