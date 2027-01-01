package com.prismtv.launcher.data

import android.content.Context

enum class AppearanceSetting(val label: String) {
    Light("Light"), Balanced("Balanced"), Dark("Dark"), Automatic("Automatic")
}

/** Settings › Appearance › Material Colour: the Home Screen glass (dock, sidebar, Control Centre, menus, folders). */
enum class GlassColour(val label: String) {
    /** Follows System Colour (stored as Automatic, its name before the sliders). */
    Automatic("Same as System Colour"), Light("Light"), Balanced("Balanced"), Dark("Dark"),
    /** The most see-through glass: no tint, colours follow System Colour. */
    Clear("Clear Glass"),
}

/**
 * Settings › Appearance › Settings Background: how much of the Home Screen shows through Settings and pop-ups (always
 * frosted glass). High, Medium and Low are the names they're stored under, from before Prism TV's names.
 */
enum class UiTransparency(val label: String) {
    High("Blurred, More See-Through"), Medium("Blurred"), Low("Blurred, Less See-Through"),
    /** The page's own colour behind Settings, with no picture. Pop-ups stay [Medium]. */
    Plain("Plain"),
}

/** Settings Background's slider, from the most solid to the most see-through. */
val SettingsBackgroundStops = listOf(UiTransparency.Plain, UiTransparency.Low, UiTransparency.Medium, UiTransparency.High)

/** Wallpaper › Shuffle intervals, in seconds (0 = Off). */
val ShuffleChoices = listOf(0, 30, 60, 300, 900, 1800, 3600, 86400)

fun shuffleLabel(seconds: Int): String = when (seconds) {
    0 -> "Off"
    30 -> "Every 30 Seconds"
    60 -> "Every Minute"
    3600 -> "Every Hour"
    86400 -> "Daily"
    else -> com.prismtv.launcher.i18n.I18n.f("Every %d Minutes", seconds / 60)
}

enum class GlassMaterial(val label: String) {
    /** Liquid Glass: the lens with a gentle veil so text stays legible. */
    Liquid("Liquid Glass"),
    /** Drawing material only: Liquid Glass with Material Colour › Clear (no veil). Never stored. */
    Clear("Clear Glass"),
    Frosted("Frosted Glass"),
}

/** How the Top Shelf shows the focused app's titles. */
enum class TopShelfStyle(val label: String) { FullScreen("Full Screen"), Spotlight("Card Spotlight") }

/**
 * Settings › Appearance › Material Design, a slider from the most see-through glass to none (as on Prism for Kodi):
 * which glass the Home Screen is made of, and how solid it is. Opaque is the old Reduce Transparency. SolidLiquid and
 * SolidFrosted are the names Liquid Glass and Frosted Glass are stored under, from when they were "More Solid".
 */
enum class MaterialStyle(val label: String, val frosted: Boolean = false, val clear: Boolean = false) {
    ClearLiquid("Clear Liquid Glass", clear = true),
    ThinLiquid("Thin Liquid Glass"),
    SolidLiquid("Liquid Glass"),
    ClearFrosted("Clear Frosted Glass", frosted = true, clear = true),
    SolidFrosted("Frosted Glass", frosted = true),
    Opaque("Opaque", frosted = true),
}

/** Settings › Appearance › System Colour slider stops; Automatic (Light by day, Dark at night) is the last. */
val ColourStops = listOf(AppearanceSetting.Light, AppearanceSetting.Balanced, AppearanceSetting.Dark, AppearanceSetting.Automatic)

/** Colour of Prism TV's on-screen keyboard; Automatic follows Appearance. */
/** Keyboard colour; Clear is clear Liquid Glass (over the Home Screen) or smoked see-through glass (other apps). */
enum class KeyboardColour(val label: String) { Automatic("Automatic"), Light("Light"), Balanced("Balanced"), Dark("Dark"), Clear("Clear") }

/** The letter keys of Prism's keyboard: QWERTY, or A to Z in a grid tuned for the D-pad. */
enum class KeyboardLayoutStyle(val label: String) { Qwerty("QWERTY"), Abc("ABC") }

/** Where a widget row sits on the Home Screen. */
enum class WidgetPlace(val label: String) { Off("Off"), Above("Above Dock"), Below("Below Dock") }

/** Settings › Appearance › Text Size: five steps, as in Prism TV and on Prism for Kodi. */
enum class TextSize(val label: String, val scale: Float) {
    Smaller("Smaller", 0.84f), Small("Small", 0.92f), Default("Default", 1f), Large("Large", 1.08f), Larger("Larger", 1.16f);

    companion object {
        /** The nine sizes before December 2026, which were stored by their place in this list. */
        private val Before = listOf(0.9f, 1f, 1.05f, 1.1f, 1.15f, 1.2f, 1.27f, 1.33f, 1.4f)

        /** The step at exactly [scale], or null for a [kept] size. */
        fun at(scale: Float): TextSize? = entries.firstOrNull { it.scale == scale }

        /**
         * Sizes from 120 % up have no step to move to, and shrinking them would make the text harder to read, so they
         * stay as they are until someone moves the slider.
         */
        fun kept(scale: Float): Boolean = scale > Larger.scale && scale in Before

        /** What the size stored as [index] before the five steps becomes: the nearest step, or itself if [kept]. */
        fun fromBefore(index: Int): Float {
            val old = Before[index.coerceIn(0, Before.size - 1)]
            return when {
                kept(old) -> old
                old == 1.15f -> Larger.scale
                old > 1f -> Large.scale
                old < 1f -> Small.scale
                else -> Default.scale
            }
        }

        /** The nearest of the old sizes to [scale], for a build from before the five steps. */
        fun toBefore(scale: Float): Int = Before.indices.minBy { kotlin.math.abs(Before[it] - scale) }
    }
}

enum class FocusEffect(val label: String) {
    Grow("Grow"), GrowShrink("Grow & Shrink"), Lift("Lift & Shine")
}

enum class LabelMode(val label: String) {
    Focused("Focused Only"), Always("Always"), Never("Never")
}

/**
 * Screensaver source. Shuffle takes turns between aerials, your pictures and Prism's scenes. Black shows nothing at
 * all (no clock or weather either), so an OLED TV's pixels are off.
 */
enum class AerialSource(val label: String) {
    Apple("Apple TV Aerials"), Prism("Prism Scenes"), Black("Black"), Pictures("Your Pictures"), Shuffle("Shuffle")
}

enum class AerialQuality(val label: String) {
    Auto("Automatic"), HD("1080p"), UHD("4K")
}

/**
 * The screensaver's clock: Small is the time in the top corner (free); Large (top left, with the date) and
 * Centred (top middle, under the date, like a lock screen) are Prism Pro.
 */
enum class ScreensaverClock(val label: String) {
    Off("Off"), Small("Small"), Large("Large"), Centred("Centred")
}

enum class TemperatureUnit(val label: String) {
    Auto("Automatic"), Celsius("Celsius"), Fahrenheit("Fahrenheit")
}

/** Apple publishes its HDR aerials in Dolby Vision (profile 5) only, so HDR here means Dolby Vision. */
enum class AerialRange(val label: String) {
    Auto("Automatic"), SDR("SDR"), DolbyVision("Dolby Vision")
}

/** How many of the Home Screen's aerials are kept on the TV instead of downloading again (see AerialStore). */
enum class AerialSaving(val label: String, val count: Int = 0) {
    Off("Off"), Six("6 Aerials", 6), Twelve("12 Aerials", 12)
}

enum class HeroSource(val label: String) {
    Recommendations("Recommendations"), AppArtwork("App Artwork")
}

/** Do Not Disturb's key in prism_prefs: the notification listener reads it too (banners over apps). */
const val DoNotDisturbKey = "doNotDisturb"

data class LauncherPrefs(
    val appearance: AppearanceSetting = AppearanceSetting.Balanced,
    /** Settings › Appearance › Material Design (sets [material] and [reduceTransparency]). */
    val materialStyle: MaterialStyle = MaterialStyle.SolidLiquid,
    val focusEffect: FocusEffect = FocusEffect.GrowShrink,
    val labels: LabelMode = LabelMode.Focused,
    val heroEnabled: Boolean = true,
    val heroAutoRotate: Boolean = true,
    val heroSource: HeroSource = HeroSource.Recommendations,
    val columns: Int = 5,
    val demoContent: Boolean = false,
    val hiddenApps: Set<String> = emptySet(),
    /** With the accessibility service on, the remote's Home button opens Prism TV. */
    val homeOverride: Boolean = true,
    val aerialSource: AerialSource = AerialSource.Apple,
    val aerialQuality: AerialQuality = AerialQuality.Auto,
    val aerialShowLocation: Boolean = true,
    val aerialRange: AerialRange = AerialRange.Auto,
    /** Settings › Screensaver › Save on This TV: Home's aerials kept on the TV, so they don't download again. */
    val aerialSave: AerialSaving = AerialSaving.Twelve,
    /** Look for new Prism TV builds and offer to install them. */
    val updateCheck: Boolean = true,
    /** Software Update › Update Channel: Testing gets every test build, not only main (GitHub edition). */
    val updateTesting: Boolean = false,
    /** A version the user chose "Later" for; not offered again automatically. */
    val skippedUpdate: Int = 0,
    /** Current weather in the time pill. */
    val weather: Boolean = true,
    /** Wi-Fi signal (or Ethernet, or no connection) in the time pill. */
    val wifiStatus: Boolean = true,
    val temperatureUnit: TemperatureUnit = TemperatureUnit.Auto,
    /** Prism TV Originals navigation sounds (focus, select, back…). */
    val sounds: Boolean = true,
    /** Control Centre's Do Not Disturb (as Prism TV for Kodi's): no banners for new notifications; they still gather in Control Centre. */
    val doNotDisturb: Boolean = false,
    /** Material Colour; Automatic follows [appearance] (System Colour), Clear has no tint. */
    val glassColour: GlassColour = GlassColour.Clear,
    /** Settings Background (pop-ups follow it too). */
    val uiTransparency: UiTransparency = UiTransparency.Medium,
    /** Minutes without a button press on the Home Screen before the aerials start; 0 = Never. */
    val screensaverAfter: Int = 2,
    /** Don't start the screensaver while music or a video is playing. */
    val screensaverWaitForMedia: Boolean = true,
    /** Your Pictures / Shuffle: every picture, or just [screensaverPictures]. */
    val screensaverAllPictures: Boolean = true,
    /** Chosen albums ("album:<id>") and pictures ("photo:<id>") for the screensaver. */
    val screensaverPictures: Set<String> = emptySet(),
    /** Settings › Screensaver › Clock. */
    val screensaverClock: ScreensaverClock = ScreensaverClock.Small,
    /** The temperature and conditions beside the screensaver's clock (Prism Pro). */
    val screensaverWeather: Boolean = true,
    /** What's playing, with its artwork, over the screensaver (Prism Pro; needs Notification access). */
    val screensaverNowPlaying: Boolean = true,
    /** A [TextSize] step's scale, or an older, larger size that was kept ([TextSize.kept]). */
    val textScale: Float = TextSize.Default.scale,
    val topShelfStyle: TopShelfStyle = TopShelfStyle.Spotlight,
    /** "scene:<name>" (a Prism wallpaper) or "photo:<content uri>" (one of the user's pictures). */
    val wallpaper: String = "scene:aurora",
    /** Widget rows (by row key) placed above or below the dock. */
    val widgets: Map<String, WidgetPlace> = mapOf("all:continue" to WidgetPlace.Below),
    val keyboardColour: KeyboardColour = KeyboardColour.Automatic,
    val keyboardLayout: KeyboardLayoutStyle = KeyboardLayoutStyle.Qwerty,
    /** With the Power & Home Button service on: show Prism TV after the TV restarts (Google TV). */
    val openAtStartup: Boolean = true,
    /** tvOS-style focus motion: a springy settle, a lean toward the move and a nudge at edges. */
    val focusWobble: Boolean = true,
    /** With [focusWobble]: how far the lean goes, one of [TiltSizeStops]. */
    val tiltSize: Int = DefaultTiltSize,
    /** Prism Keyboard: fix misspelt words on space, and show suggestions above the keys. */
    val autoCorrect: Boolean = true,
    val predictive: Boolean = true,
    /**
     * Settings › Keyboard › Languages, in the globe key's order ("es,en"; see KeyboardLanguage). Empty until
     * chosen: the TV's language (with English) then. Languages other than English are Prism Pro.
     */
    val keyboardLanguages: String = "",
    /** Widget row keys in the order the user arranged them (others follow in their own order). */
    val widgetOrder: List<String> = emptyList(),
    /** Rows gathered from every app ("all:…"): only these packages; empty = every app. */
    val widgetApps: Map<String, Set<String>> = emptyMap(),
    /** Seconds between wallpapers (0 = Off). */
    val wallpaperShuffle: Int = 30,
    /** Wallpapers in the shuffle ("scene:…" / "photo:…"); empty = every Prism wallpaper. */
    val shuffleSet: Set<String> = emptySet(),
    /** The Top Shelf shows a title's logo artwork in place of its name when the app or Nuvio has one. */
    val titleLogos: Boolean = true,
    /** Profile picture: "preset:<n>" (a Prism avatar) or "photo:<content uri>". */
    val avatar: String = "preset:0",
    /** Name in the sidebar and Settings › Profile; blank = the TV's device name. */
    val profileName: String = "",
    /**
     * Lite Mode: pre-blurred artwork instead of live blur and Liquid Glass refraction, no extra motion,
     * and smaller artwork in memory. For slower or 2 GB boxes.
     */
    val liteMode: Boolean = false,
    /** An app opened once each time the TV starts (its id); empty = stay on the Home Screen. */
    val startupApp: String = "",
    /** Seconds to wait before opening [startupApp]. */
    val startupDelay: Int = 0,
    /** Your names for the TV's inputs (input id → name). */
    val inputNames: Map<String, String> = emptyMap(),
    /** Banners you picked for apps (app id → "photo:<uri>"). */
    val customBanners: Map<String, String> = emptyMap(),
    /** An installed icon pack's package; empty = the apps' own banners. */
    val iconPack: String = "",
    /** Everyone's profiles; empty = just the one (whose name and picture are [profileName]/[avatar]). */
    val profiles: List<ProfileSpec> = emptyList(),
    /** The profile in use; its name and picture live in [profileName] and [avatar]. */
    val activeProfile: String = "",
    /** Show "Who's Watching?" when the TV wakes (with two or more profiles). */
    val profilePickerOnWake: Boolean = true,
    /** Show "Who's Watching?" when the TV starts up (with two or more profiles). */
    val profilePickerOnStart: Boolean = true,
    /** Prism's own keyboard text field; Automatic matches the keyboard. */
    val keyboardFieldColour: KeyboardColour = KeyboardColour.Clear,
    /** Apps swiped away in the App Switcher are force stopped (Shizuku, root or Power & Home Button), not just trimmed. */
    val closeCompletely: Boolean = true,
    /** Closing Apps may use `su` (asked for once, from Settings). */
    val rootClose: Boolean = false,
    /** Shizuku stops when the TV restarts: start it again through the TV's own adb (once set up). */
    val shizukuAutoStart: Boolean = true,
    /** The TV's own launcher Prism TV hid ("package/activity"), to restore before uninstalling. */
    val hiddenLauncher: String = "",
    /** App Switcher cards show what each app was showing (a snapshot taken as you press Home). */
    val appSnapshots: Boolean = true,
    /** New notifications slide in over the app you're watching (through Power & Home Button). */
    val bannersOverApps: Boolean = true,
    /** Control Centre shows the remote's battery, and a banner says when it runs low (system/RemoteBattery.kt). */
    val remoteBattery: Boolean = true,
    /** Settings › Remote Buttons (see RemoteButtons.encode), and what holding Home does. */
    val remoteButtons: String = "",
    val homeHold: String = "default",
    /** The still (and Shuffle) to go back to when Apple TV Aerials are turned off. */
    val lastStillWallpaper: String = "",
    val lastShuffle: Int = 0,
) {
    /** Liquid or Frosted, from [materialStyle] (Opaque is drawn as solid frosted panels). */
    val material: GlassMaterial get() = if (materialStyle.frosted) GlassMaterial.Frosted else GlassMaterial.Liquid

    /** Material Design › Opaque: every glass surface drawn solid (tvOS Reduce Transparency). */
    val reduceTransparency: Boolean get() = materialStyle == MaterialStyle.Opaque

    /** The material glass is drawn with: Liquid Glass (Tinted or Clear) or Frosted. */
    val glass: GlassMaterial
        get() = when {
            material == GlassMaterial.Frosted -> GlassMaterial.Frosted
            glassColour == GlassColour.Clear -> GlassMaterial.Clear
            else -> GlassMaterial.Liquid
        }
}

/** Settings › Home Screen › Tilt Size's stops, in per cent, as in Prism TV: 100 is the lean Prism TV Launcher has always had. */
val TiltSizeStops = (50..250 step 25).toList()
const val DefaultTiltSize = 100

/** Settings › Open at Startup › Wait choices, in seconds. */
val StartupDelays = listOf(0, 5, 10, 20, 30)

/** Settings › Screensaver › Start After choices, in minutes (0 = Never). */
val StartAfterChoices = listOf(0, 2, 5, 10, 15, 30)

class PrefsStore(private val context: Context) {
    private val sp = context.getSharedPreferences("prism_prefs", Context.MODE_PRIVATE)

    companion object {
        /** Which starting look this TV has had: absent before December 2026, when Clear Liquid Glass was the first. */
        const val LooksKey = "looks"
        private const val LooksNow = 2
    }

    fun load(): LauncherPrefs {
        // New installs start on Liquid Glass over a Blurred Settings Background. A TV that has been used before keeps the
        // look it has, chosen or not, so the old starting look is written down once, before anything asks again.
        val settled = sp.getInt(LooksKey, 0) >= LooksNow
        val keepOld = !settled && SetupTour.usedBefore(context)
        val p = read(if (keepOld) LauncherPrefs(materialStyle = MaterialStyle.ClearLiquid, uiTransparency = UiTransparency.High) else LauncherPrefs())
        if (!settled) sp.edit().apply {
            putInt(LooksKey, LooksNow)
            // Only on a TV that has been used: a new install's file has to look new to SetupTour.
            if (keepOld) {
                putString("materialStyle", p.materialStyle.name)
                putString("glassColour", p.glassColour.name)
                putString("uiTransparency", p.uiTransparency.name)
            }
        }.apply()
        return p
    }

    private fun read(d: LauncherPrefs): LauncherPrefs {
        // Clear was once a material, then a Liquid Glass look; it's now a Material Colour.
        val storedMaterial = enumOr(sp.getString("material", null), GlassMaterial.Liquid)
        val wasClear = storedMaterial == GlassMaterial.Clear || sp.getString("liquidTint", null) == "Clear"
        val storedColour = enumOr(sp.getString("glassColour", null), d.glassColour)
        val glassColour = if (wasClear && storedColour == GlassColour.Automatic && !sp.contains("uiTransparency")) GlassColour.Clear else storedColour
        val appearance = enumOr(sp.getString("appearance", null), d.appearance)
        return LauncherPrefs(
            appearance = appearance,
            materialStyle = loadMaterialStyle(storedMaterial, glassColour) ?: d.materialStyle,
            glassColour = glassColour,
            uiTransparency = enumOr(sp.getString("uiTransparency", null), d.uiTransparency),
            focusWobble = sp.getBoolean("focusWobble", d.focusWobble),
            tiltSize = sp.getInt("tiltSize", d.tiltSize).takeIf { it in TiltSizeStops } ?: d.tiltSize,
            autoCorrect = sp.getBoolean("autoCorrect", d.autoCorrect),
            predictive = sp.getBoolean("predictive", d.predictive),
            keyboardLanguages = sp.getString("keyboardLanguages", null) ?: d.keyboardLanguages,
            widgetOrder = sp.getString("widgetOrder", null)?.split('\n')?.filter { it.isNotBlank() } ?: d.widgetOrder,
            widgetApps = parseWidgetApps(sp.getString("widgetApps", null)),
            wallpaperShuffle = sp.getInt("wallpaperShuffle", d.wallpaperShuffle).takeIf { it in ShuffleChoices } ?: d.wallpaperShuffle,
            shuffleSet = sp.getStringSet("shuffleSet", emptySet())?.toSet() ?: emptySet(),
            titleLogos = sp.getBoolean("titleLogos", d.titleLogos),
            avatar = sp.getString("avatar", null) ?: d.avatar,
            profileName = sp.getString("profileName", null) ?: d.profileName,
            liteMode = sp.getBoolean("liteMode", d.liteMode),
            textScale = loadTextScale() ?: d.textScale,
            topShelfStyle = enumOr(sp.getString("topShelfStyle", null), d.topShelfStyle),
            wallpaper = sp.getString("wallpaper", null) ?: d.wallpaper,
            // Never saved → the default rows; saved empty → you turned every row off.
            widgets = sp.getString("widgets", null)?.let { parseWidgets(it) } ?: d.widgets,
            keyboardColour = enumOr(sp.getString("keyboardColour", null), d.keyboardColour),
            keyboardLayout = enumOr(sp.getString("keyboardLayout", null), d.keyboardLayout),
            openAtStartup = sp.getBoolean("openAtStartup", d.openAtStartup),
            focusEffect = enumOr(sp.getString("focusEffect", null), d.focusEffect),
            labels = enumOr(sp.getString("labels", null), d.labels),
            heroEnabled = sp.getBoolean("heroEnabled", d.heroEnabled),
            heroAutoRotate = sp.getBoolean("heroAutoRotate", d.heroAutoRotate),
            heroSource = enumOr(sp.getString("heroSource", null), d.heroSource),
            columns = sp.getInt("columns", d.columns).coerceIn(5, 6),
            demoContent = sp.getBoolean("demoContent", d.demoContent),
            hiddenApps = sp.getStringSet("hiddenApps", emptySet())?.toSet() ?: emptySet(),
            homeOverride = sp.getBoolean("homeOverride", d.homeOverride),
            aerialSource = enumOr(sp.getString("aerialSource", null), d.aerialSource),
            aerialQuality = enumOr(sp.getString("aerialQuality", null), d.aerialQuality),
            aerialShowLocation = sp.getBoolean("aerialShowLocation", d.aerialShowLocation),
            aerialRange = enumOr(sp.getString("aerialRange", null), d.aerialRange),
            aerialSave = enumOr(sp.getString("aerialSave", null), d.aerialSave),
            updateCheck = sp.getBoolean("updateCheck", d.updateCheck),
            updateTesting = sp.getBoolean("updateTesting", d.updateTesting),
            skippedUpdate = sp.getInt("skippedUpdate", d.skippedUpdate),
            weather = sp.getBoolean("weather", d.weather),
            wifiStatus = sp.getBoolean("wifiStatus", d.wifiStatus),
            temperatureUnit = enumOr(sp.getString("temperatureUnit", null), d.temperatureUnit),
            sounds = sp.getBoolean("sounds", d.sounds),
            doNotDisturb = sp.getBoolean(DoNotDisturbKey, d.doNotDisturb),
            screensaverAfter = sp.getInt("screensaverAfter", d.screensaverAfter).takeIf { it in StartAfterChoices } ?: d.screensaverAfter,
            screensaverWaitForMedia = sp.getBoolean("screensaverWaitForMedia", d.screensaverWaitForMedia),
            screensaverAllPictures = sp.getBoolean("screensaverAllPictures", d.screensaverAllPictures),
            screensaverPictures = sp.getStringSet("screensaverPictures", null)?.toSet() ?: d.screensaverPictures,
            screensaverClock = enumOr(sp.getString("screensaverClock", null), d.screensaverClock),
            screensaverWeather = sp.getBoolean("screensaverWeather", d.screensaverWeather),
            screensaverNowPlaying = sp.getBoolean("screensaverNowPlaying", d.screensaverNowPlaying),
            startupApp = sp.getString("startupApp", d.startupApp).orEmpty(),
            startupDelay = sp.getInt("startupDelay", d.startupDelay).takeIf { it in StartupDelays } ?: d.startupDelay,
            inputNames = parseStringMap(sp.getString("inputNames", null)),
            customBanners = parseStringMap(sp.getString("customBanners", null)),
            iconPack = sp.getString("iconPack", d.iconPack).orEmpty(),
            profiles = Profiles.decode(sp.getString("profiles", null)),
            activeProfile = sp.getString("activeProfile", d.activeProfile).orEmpty(),
            profilePickerOnWake = sp.getBoolean("profilePickerOnWake", d.profilePickerOnWake),
            profilePickerOnStart = sp.getBoolean("profilePickerOnStart", d.profilePickerOnStart),
            keyboardFieldColour = KeyboardColour.entries.firstOrNull { it.name == sp.getString("keyboardFieldColour", null) } ?: d.keyboardFieldColour,
            closeCompletely = sp.getBoolean("closeCompletely", d.closeCompletely),
            rootClose = sp.getBoolean("rootClose", d.rootClose),
            shizukuAutoStart = sp.getBoolean("shizukuAutoStart", d.shizukuAutoStart),
            hiddenLauncher = sp.getString("hiddenLauncher", d.hiddenLauncher).orEmpty(),
            appSnapshots = sp.getBoolean("appSnapshots", d.appSnapshots),
            bannersOverApps = sp.getBoolean("bannersOverApps", d.bannersOverApps),
            remoteBattery = sp.getBoolean("remoteBattery", d.remoteBattery),
            remoteButtons = sp.getString("remoteButtons", d.remoteButtons).orEmpty(),
            homeHold = sp.getString("homeHold", d.homeHold) ?: d.homeHold,
            lastStillWallpaper = sp.getString("lastStillWallpaper", d.lastStillWallpaper).orEmpty(),
            lastShuffle = sp.getInt("lastShuffle", d.lastShuffle),
        )
    }

    /** Null when no size was ever chosen. */
    private fun loadTextScale(): Float? {
        val before = if (sp.contains("textSize")) sp.getInt("textSize", 1) else null
        val scale = if (sp.contains("textScale")) sp.getFloat("textScale", 1f) else null
        // [save] writes both. Where they disagree, a build from before the five steps was put back on and saved its own.
        val current = scale != null && (before == null || before == TextSize.toBefore(scale)) &&
            (TextSize.at(scale) != null || TextSize.kept(scale))
        return if (current) scale else before?.let(TextSize::fromBefore)
    }

    /**
     * The Material slider's stop. Before it, Material was Liquid or Frosted, the clear look was Material
     * Colour › Clear and solid glass was Reduce Transparency: those become the stop that looks the same
     * (Clear colour with a glass → that glass's Clear stop, the rest → More Solid, Reduce Transparency → Opaque).
     * Null when nothing was ever chosen (a new install takes the default).
     */
    private fun loadMaterialStyle(storedMaterial: GlassMaterial, glassColour: GlassColour): MaterialStyle? {
        sp.getString("materialStyle", null)?.let { v -> MaterialStyle.entries.firstOrNull { it.name == v }?.let { return it } }
        if (!sp.contains("material") && !sp.contains("reduceTransparency")) return null
        val clear = glassColour == GlassColour.Clear
        return when {
            sp.getBoolean("reduceTransparency", false) -> MaterialStyle.Opaque
            storedMaterial == GlassMaterial.Frosted -> if (clear) MaterialStyle.ClearFrosted else MaterialStyle.SolidFrosted
            else -> if (clear) MaterialStyle.ClearLiquid else MaterialStyle.SolidLiquid
        }
    }

    fun save(p: LauncherPrefs) {
        sp.edit()
            .putString("appearance", p.appearance.name)
            .putInt(LooksKey, LooksNow)
            .putString("materialStyle", p.materialStyle.name)
            // Still written, so a build from before the sliders reads the nearest look.
            .putString("material", p.material.name)
            .putBoolean("reduceTransparency", p.reduceTransparency)
            .putString("focusEffect", p.focusEffect.name)
            .putString("labels", p.labels.name)
            .putBoolean("heroEnabled", p.heroEnabled)
            .putBoolean("heroAutoRotate", p.heroAutoRotate)
            .putString("heroSource", p.heroSource.name)
            .putInt("columns", p.columns)
            .putBoolean("demoContent", p.demoContent)
            .putStringSet("hiddenApps", p.hiddenApps)
            .putBoolean("homeOverride", p.homeOverride)
            .putString("aerialSource", p.aerialSource.name)
            .putString("aerialQuality", p.aerialQuality.name)
            .putBoolean("aerialShowLocation", p.aerialShowLocation)
            .putString("aerialRange", p.aerialRange.name)
            .putString("aerialSave", p.aerialSave.name)
            .putBoolean("updateCheck", p.updateCheck)
            .putBoolean("updateTesting", p.updateTesting)
            .putInt("skippedUpdate", p.skippedUpdate)
            .putBoolean("weather", p.weather)
            .putBoolean("wifiStatus", p.wifiStatus)
            .putString("temperatureUnit", p.temperatureUnit.name)
            .putBoolean("sounds", p.sounds)
            .putBoolean(DoNotDisturbKey, p.doNotDisturb)
            .putString("glassColour", p.glassColour.name)
            .putInt("screensaverAfter", p.screensaverAfter)
            .putBoolean("screensaverWaitForMedia", p.screensaverWaitForMedia)
            .putBoolean("screensaverAllPictures", p.screensaverAllPictures)
            .putStringSet("screensaverPictures", p.screensaverPictures)
            .putString("screensaverClock", p.screensaverClock.name)
            .putBoolean("screensaverWeather", p.screensaverWeather)
            .putBoolean("screensaverNowPlaying", p.screensaverNowPlaying)
            .putString("startupApp", p.startupApp)
            .putInt("startupDelay", p.startupDelay)
            .putString("inputNames", encodeStringMap(p.inputNames))
            .putString("customBanners", encodeStringMap(p.customBanners))
            .putString("iconPack", p.iconPack)
            .putString("profiles", Profiles.encode(p.profiles))
            .putString("activeProfile", p.activeProfile)
            .putBoolean("profilePickerOnWake", p.profilePickerOnWake)
            .putBoolean("profilePickerOnStart", p.profilePickerOnStart)
            .putString("keyboardFieldColour", p.keyboardFieldColour.name)
            .putBoolean("closeCompletely", p.closeCompletely)
            .putBoolean("rootClose", p.rootClose)
            .putBoolean("shizukuAutoStart", p.shizukuAutoStart)
            .putString("hiddenLauncher", p.hiddenLauncher)
            .putBoolean("appSnapshots", p.appSnapshots)
            .putBoolean("bannersOverApps", p.bannersOverApps)
            .putBoolean("remoteBattery", p.remoteBattery)
            .putString("remoteButtons", p.remoteButtons)
            .putString("homeHold", p.homeHold)
            .putString("lastStillWallpaper", p.lastStillWallpaper)
            .putInt("lastShuffle", p.lastShuffle)
            .remove("liquidTint")
            .putString("uiTransparency", p.uiTransparency.name)
            .putBoolean("focusWobble", p.focusWobble)
            .putInt("tiltSize", p.tiltSize)
            .putBoolean("autoCorrect", p.autoCorrect)
            .putBoolean("predictive", p.predictive)
            .putString("keyboardLanguages", p.keyboardLanguages)
            .putString("widgetOrder", p.widgetOrder.joinToString("\n"))
            .putString("widgetApps", p.widgetApps.entries.joinToString("\n") { "${it.key}\t${it.value.joinToString(",")}" })
            .putInt("wallpaperShuffle", p.wallpaperShuffle)
            .putStringSet("shuffleSet", p.shuffleSet)
            .putBoolean("titleLogos", p.titleLogos)
            .putString("avatar", p.avatar)
            .putString("profileName", p.profileName)
            .putBoolean("liteMode", p.liteMode)
            .putFloat("textScale", p.textScale)
            // Still written, so a build from before the five steps reads the nearest size.
            .putInt("textSize", TextSize.toBefore(p.textScale))
            .putString("topShelfStyle", p.topShelfStyle.name)
            .putString("wallpaper", p.wallpaper)
            .putString("widgets", p.widgets.entries.joinToString("\n") { "${it.key}\t${it.value.name}" })
            .putString("keyboardColour", p.keyboardColour.name)
            .putString("keyboardLayout", p.keyboardLayout.name)
            .putBoolean("openAtStartup", p.openAtStartup)
            .apply()
    }

    fun clear() {
        sp.edit().clear().apply()
    }

    private fun parseWidgets(raw: String?): Map<String, WidgetPlace> {
        if (raw.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, WidgetPlace>()
        raw.split('\n').forEach { line ->
            val tab = line.lastIndexOf('\t')
            if (tab > 0) {
                val place = enumOr(line.substring(tab + 1), WidgetPlace.Off)
                if (place != WidgetPlace.Off) out[line.substring(0, tab)] = place
            }
        }
        return out
    }

    private fun parseStringMap(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        raw.split('\n').forEach { line ->
            val tab = line.indexOf('\t')
            if (tab > 0 && tab < line.length - 1) out[line.substring(0, tab)] = line.substring(tab + 1)
        }
        return out
    }

    private fun encodeStringMap(map: Map<String, String>): String =
        map.entries.joinToString("\n") { (k, v) -> k.replace('\t', ' ').replace('\n', ' ') + "\t" + v.replace('\t', ' ').replace('\n', ' ') }

    private fun parseWidgetApps(raw: String?): Map<String, Set<String>> {
        if (raw.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, Set<String>>()
        raw.split('\n').forEach { line ->
            val tab = line.indexOf('\t')
            if (tab > 0) {
                val pkgs = line.substring(tab + 1).split(',').filter { it.isNotBlank() }.toSet()
                if (pkgs.isNotEmpty()) out[line.substring(0, tab)] = pkgs
            }
        }
        return out
    }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: default
}
