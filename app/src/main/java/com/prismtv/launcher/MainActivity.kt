package com.prismtv.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import com.prismtv.launcher.ui.theme.uiBlurRadius
import com.prismtv.launcher.ui.theme.uiSaturation
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.prismtv.launcher.data.AppearanceSetting
import com.prismtv.launcher.data.GlassColour
import com.prismtv.launcher.data.GlassMaterial
import com.prismtv.launcher.data.MaterialStyle
import com.prismtv.launcher.data.KeyboardColour
import com.prismtv.launcher.ui.keyboard.KeyboardOverlay
import com.prismtv.launcher.ui.components.BannerHost
import com.prismtv.launcher.ui.components.LocalAvatar
import com.prismtv.launcher.ui.LocalFocusMotion
import com.prismtv.launcher.ui.components.DialogHost
import com.prismtv.launcher.ui.components.LaunchOverlay
import com.prismtv.launcher.ui.controlcentre.ControlCentre
import com.prismtv.launcher.ui.glass.BackdropState
import com.prismtv.launcher.ui.glass.GlassSource
import com.prismtv.launcher.ui.glass.LiquidSaturation
import com.prismtv.launcher.ui.glass.LocalBackdrop
import com.prismtv.launcher.ui.glass.SupportsLiveBlur
import com.prismtv.launcher.ui.glass.backdropSource
import com.prismtv.launcher.ui.glass.blurRadiusFor
import com.prismtv.launcher.ui.home.ContextMenuHost
import com.prismtv.launcher.ui.home.FolderOverlay
import com.prismtv.launcher.ui.home.HomeScreen
import com.prismtv.launcher.ui.home.Sidebar
import com.prismtv.launcher.ui.settings.SettingsScreen
import com.prismtv.launcher.ui.switcher.AppSwitcher
import com.prismtv.launcher.ui.theme.Appearance
import com.prismtv.launcher.ui.theme.LocalPrism
import com.prismtv.launcher.ui.theme.Palettes
import com.prismtv.launcher.ui.theme.PrismTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Date
import kotlin.math.min

class MainActivity : ComponentActivity() {
    private val vm: LauncherViewModel by viewModels()
    private var lastHomePress = 0L

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    vm.onScreenOff()
                    com.prismtv.launcher.companion.PhoneCompanion.screenOff()
                }
                Intent.ACTION_SCREEN_ON -> {
                    vm.onScreenOn()
                    com.prismtv.launcher.companion.PhoneCompanion.screenOn()
                }
            }
        }
    }

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            vm.refreshApps(debounce = true)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        com.prismtv.launcher.system.CrashLog.install(this)
        // Crashing as fast as Android reopens it: show the rescue screen instead of the launcher (and its
        // view model, which is never created here). onDestroy is the only other callback that then runs.
        if (intent?.let { isDebugIntent(it) } != true && com.prismtv.launcher.system.CrashLog.isCrashLooping(this)) {
            super.onCreate(null)
            runCatching {
                startActivity(
                    Intent(this, com.prismtv.launcher.system.RescueActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
                )
            }
            finish()
            return
        }
        // New install or not: decided before anything below writes Prism's own files.
        com.prismtv.launcher.data.SetupTour.decide(this)
        super.onCreate(savedInstanceState)
        hideSystemBars()
        intent?.let { i -> i.extras?.let { if (isDebugIntent(i)) vm.applyDebug(it) } }
        intent?.getStringExtra(com.prismtv.launcher.system.PrismAccessibilityService.ExtraAction)?.let { vm.remoteAction(it) }
        com.prismtv.launcher.ui.glass.GlassPerf.init(this)
        setContent { PrismApp(vm) }
        com.prismtv.launcher.ui.glass.GlassPerf.watch(window)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(this, packageReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
        // Who's Watching? when the TV wakes (Settings › Profiles).
        ContextCompat.registerReceiver(
            this, screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        // The TV there or not (off, or an HDMI switch on another box): Home's aerials and Start After follow it.
        vm.onTvConnection(com.prismtv.launcher.system.TvConnection.connected(this))
        stopTvWatch = com.prismtv.launcher.system.TvConnection.watch(this) { vm.onTvConnection(it) }
        if (savedInstanceState == null && intent?.let { isDebugIntent(it) } != true) askForRecommendationsOnce()
        com.prismtv.launcher.system.AppCloser.snapshotter = snapshot
    }

    private var stopTvWatch: (() -> Unit)? = null

    /** A still of this window, shown over Settings while it closes apps you swiped away. */
    private val snapshot: suspend () -> android.graphics.Bitmap? = { captureWindow() }

    private suspend fun captureWindow(): android.graphics.Bitmap? {
        if (Build.VERSION.SDK_INT < 26 || isFinishing) return null
        val v = window.decorView
        if (v.width <= 0 || v.height <= 0) return null
        val bmp = try {
            android.graphics.Bitmap.createBitmap(v.width, v.height, android.graphics.Bitmap.Config.ARGB_8888)
        } catch (_: Throwable) {
            return null
        }
        return kotlinx.coroutines.withTimeoutOrNull(1000) {
            kotlinx.coroutines.suspendCancellableCoroutine { cont ->
                try {
                    android.view.PixelCopy.request(
                        window, bmp,
                        { result -> if (cont.isActive) cont.resumeWith(Result.success(if (result == android.view.PixelCopy.SUCCESS) bmp else null)) },
                        android.os.Handler(android.os.Looper.getMainLooper()),
                    )
                } catch (_: Throwable) {
                    if (cont.isActive) cont.resumeWith(Result.success(null))
                }
            }
        }
    }

    /** First launch: ask once for access to other apps' recommendation cards. */
    private fun askForRecommendationsOnce() {
        if (vm.hasRecommendationAccess()) return
        // A new install's setup tour asks, on its own page.
        if (vm.tourComing) return
        val sp = getSharedPreferences("prism_prefs", MODE_PRIVATE)
        if (sp.getBoolean("askedTvListings", false)) return
        sp.edit().putBoolean("askedTvListings", true).apply()
        requestRecommendationAccess()
    }

    /** Settings › Backup & Restore › Choose a File… (Android's document picker, where the TV has one). */
    private val backupPicker = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.confirmRestore(uri)
    }

    fun pickBackupFile() {
        val probe = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        if (probe.resolveActivity(packageManager) == null) {
            vm.noFilePicker()
            return
        }
        runCatching { backupPicker.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
            .onFailure { vm.noFilePicker() }
    }

    /** Settings › Screensaver › Pictures › Choose a Folder on a USB Drive (Android's folder picker). */
    private val photoFolderPicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.data?.let { vm.addPhotoFolder(it) }
    }

    fun pickPhotoFolder() {
        val picker = com.prismtv.launcher.data.PhotoFolders.picker(this)
        if (picker == null || runCatching { photoFolderPicker.launch(picker) }.isFailure) vm.noFolderPicker()
    }

    /** Settings › Wallpaper › Your Pictures. */
    fun requestPhotoAccess() {
        val perm = if (Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_IMAGES else android.Manifest.permission.READ_EXTERNAL_STORAGE
        if (checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED) {
            vm.loadPhotos()
            return
        }
        askPhotos.launch(perm)
    }

    fun requestRecommendationAccess() {
        if (!shouldShowRequestPermissionRationale(TV_LISTINGS) &&
            getSharedPreferences("prism_prefs", MODE_PRIVATE).getBoolean("deniedTvListings", false)
        ) {
            // Previously denied with "don't ask again": send the user to the app's permission page.
            runCatching {
                startActivity(
                    Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                        .setData(android.net.Uri.parse("package:$packageName"))
                )
            }
            return
        }
        askTvListings.launch(TV_LISTINGS)
    }

    /** The setup tour's Home step: Android's own "Set Prism TV as your Home app?" (Android 10 and later). */
    fun requestHomeRole() {
        val intent = if (Build.VERSION.SDK_INT >= 29) {
            runCatching {
                getSystemService(android.app.role.RoleManager::class.java)
                    ?.takeIf { it.isRoleAvailable(android.app.role.RoleManager.ROLE_HOME) }
                    ?.createRequestRoleIntent(android.app.role.RoleManager.ROLE_HOME)
            }.getOrNull()
        } else null
        if (intent == null || runCatching { askHomeRole.launch(intent) }.isFailure) vm.homeRoleAnswered()
    }

    private val askHomeRole = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { vm.homeRoleAnswered() }

    // Android's own permission questions (Activity Result API): what happens after each answer.
    private val askTvListings = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        getSharedPreferences("prism_prefs", MODE_PRIVATE).edit().putBoolean("deniedTvListings", !granted).apply()
        if (granted) vm.refreshRecommendations(force = true)
    }
    private val askPhotos = registerForActivityResult(ActivityResultContracts.RequestPermission()) { vm.loadPhotos() }
    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { vm.resumeTick++ }

    /** Settings › Keyboard › Dictation Microphone: Prism Keyboard listens through the remote's mic. */
    fun requestMicAccess() {
        askMic.launch(android.Manifest.permission.RECORD_AUDIO)
    }

    private val askBluetooth = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        vm.onBluetoothPermission(granted)
    }

    /** Control Centre › Bluetooth (hold OK) or Settings › Remote Buttons › Remote Battery: Nearby Devices (Android 12+). */
    fun requestBluetoothAccess() {
        runCatching { askBluetooth.launch(com.prismtv.launcher.system.RemoteBattery.permission) }
            .onFailure { vm.onBluetoothPermission(false) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val extras = intent.extras
        if (extras != null && isDebugIntent(intent)) {
            vm.applyDebug(extras)
            return
        }
        // A remote button set to a Prism TV action (Settings › Remote Buttons).
        intent.getStringExtra(com.prismtv.launcher.system.PrismAccessibilityService.ExtraAction)?.let {
            vm.remoteAction(it)
            return
        }
        if (intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)) {
            // Double-press Home/TV opens the App Switcher, like tvOS.
            val now = SystemClock.uptimeMillis()
            if (now - lastHomePress < 450) {
                vm.openSwitcher()
                lastHomePress = 0
            } else {
                vm.onHomePressed()
                lastHomePress = now
            }
        }
    }

    override fun onResume() {
        com.prismtv.launcher.system.MemTrace.start()
        com.prismtv.launcher.system.MemTrace.count("returns to Prism")
        super.onResume()
        com.prismtv.launcher.system.Foreground.prismResumed = true
        hideSystemBars()
        vm.onResume()
        com.prismtv.launcher.system.Foreground.menuSink = { if (com.prismtv.launcher.system.Foreground.prismResumed) vm.onKey(NavKey.Menu, repeat = false) }
    }

    override fun onPause() {
        com.prismtv.launcher.system.Foreground.prismResumed = false
        com.prismtv.launcher.system.Foreground.menuSink = null
        vm.onPause()
        super.onPause()
    }

    /** Every button press (volume included) counts as activity for Screensaver › Start After. */
    override fun onUserInteraction() {
        super.onUserInteraction()
        vm.noteInteraction()
    }

    /** Android is short of memory: give back cached artwork rather than be killed (and "reset"). */
    /** `dumpsys activity com.prismtv.launcher/.MainActivity` adds what Prism's memory holds, by kind. */
    override fun dump(prefix: String, fd: java.io.FileDescriptor?, writer: java.io.PrintWriter, args: Array<out String>?) {
        super.dump(prefix, fd, writer, args)
        writer.println("${prefix}Prism memory:")
        // `… MainActivity gc`: also collect garbage first, to tell memory still held from memory waiting to be freed.
        val collect = args?.any { it == "gc" } == true
        // `… MainActivity glass`: which Liquid Glass path this TV draws and what was measured; `glass reprobe` measures again.
        if (args?.any { it == "glass" } == true) {
            if (args?.any { it == "reprobe" } == true) runOnUiThread { com.prismtv.launcher.ui.glass.GlassPerf.reprobe(window) }
            writer.println("$prefix  ${com.prismtv.launcher.ui.glass.GlassPerf.report()}")
        }
        // `… MainActivity perf [<name> on|off]`: the drawing shortcuts for overlay animations, to time and compare on a TV.
        if (args?.any { it == "perf" } == true) {
            val done = java.util.concurrent.CountDownLatch(1)
            var result = ""
            runOnUiThread {
                result = com.prismtv.launcher.ui.glass.PerfSwitches.apply(args?.toList().orEmpty())
                done.countDown()
            }
            done.await(2, java.util.concurrent.TimeUnit.SECONDS)
            writer.println("$prefix  perf: $result")
        }
        // `… MainActivity aerials`: Home's saved aerials (Settings › Screensaver › Save on This TV).
        if (args?.any { it == "aerials" } == true) writer.println("$prefix  ${com.prismtv.launcher.aerial.AerialStore.report()}")
        // `… MainActivity keyboard`: each keyboard language's load time, memory and time to correct a word, on this TV.
        if (args?.any { it == "keyboard" } == true) {
            runCatching { com.prismtv.launcher.ui.keyboard.Predictors.bench(this) }.getOrElse { "unavailable: $it" }
                .lines().filter { it.isNotBlank() }.forEach { writer.println("$prefix  keyboard $it") }
        }
        if (args?.any { it == "hwtest" } == true) writer.println("$prefix  ${com.prismtv.launcher.system.HardwareProbe.run()}")
        // `… MainActivity tour`: open the setup tour from the start (as Settings › About › Setup Tour does).
        if (args?.any { it == "tour" } == true) runOnUiThread { vm.runSetupAgain() }
        writer.println("${prefix}Setup tour: ${com.prismtv.launcher.data.SetupTour.describe(this)}")
        // `… MainActivity media`: the signed-in media servers and how their rows last loaded (no tokens).
        if (args?.any { it == "media" } == true) vm.mediaReport().forEach { writer.println("$prefix  media: $it") }
        // `… MainActivity net`: Control Centre › Wi-Fi's network details, internet check and last speed test.
        if (args?.any { it == "net" } == true) runCatching { vm.connection.dumpLines() }.getOrElse { listOf("unavailable: $it") }.forEach { writer.println("$prefix  $it") }
        // `… MainActivity remote [read]`: the remote's battery, where it came from, and the last reads (`read`: read again now).
        if (args?.any { it == "remote" } == true) {
            writer.println("${prefix}Prism remote battery:")
            com.prismtv.launcher.system.RemoteBattery.report(this, readNow = args?.any { it == "read" } == true)
                .forEach { writer.println("$prefix  $it") }
        }
        // `… MainActivity companion`: Phone Companion's server (listening or not, where) and the paired phones.
        if (args?.any { it == "companion" } == true) com.prismtv.launcher.companion.PhoneCompanion.report().forEach { writer.println("$prefix  Companion: $it") }
        // `… MainActivity storage`: what Settings › Storage measures; `storage clear <package>` clears that app's cache as Clear Cache does.
        if (args != null && args.firstOrNull() == "storage") {
            val clear = args.indexOf("clear").takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }
            runCatching { com.prismtv.launcher.system.AppStorage.report(this, clear, vm.rootAllowed()) }
                .getOrElse { listOf("storage: $it") }.forEach { writer.println("$prefix  $it") }
            return
        }
        // `… MainActivity i18n [de|ja|auto…]`: the language (chosen first, if one's given) and what's still English.
        val i18n = args?.indexOf("i18n") ?: -1
        if (i18n >= 0) {
            args?.getOrNull(i18n + 1)?.let { want ->
                val tag = if (want == "auto") "" else com.prismtv.launcher.i18n.I18n.Languages.firstOrNull { it.tag.equals(want, true) }?.tag
                if (tag != null) {
                    val done = java.util.concurrent.CountDownLatch(1)
                    com.prismtv.launcher.i18n.I18n.watching = true
                    runOnUiThread { runCatching { com.prismtv.launcher.i18n.I18n.choose(this, tag) }; done.countDown() }
                    done.await(3, java.util.concurrent.TimeUnit.SECONDS)
                } else writer.println("$prefix  i18n: no language $want (${com.prismtv.launcher.i18n.I18n.Languages.joinToString { it.tag }}, auto)")
            }
            com.prismtv.launcher.i18n.I18n.report().forEach { writer.println("$prefix  $it") }
            return
        }
        // `… MainActivity home`: Smart Home's connection, tiles and cameras.
        if (args?.any { it == "home" } == true) {
            writer.println("${prefix}Smart Home:")
            runCatching { com.prismtv.launcher.home.SmartHome.report() }.getOrElse { listOf("unavailable: $it") }.forEach { writer.println("$prefix  $it") }
        }
        runCatching { vm.memoryReport(collect) }.getOrElse { listOf("unavailable: $it") }.forEach { writer.println("$prefix  $it") }
        writer.println("${prefix}Prism memory history (a line a minute when anything happened):")
        com.prismtv.launcher.system.MemTrace.history().forEach { writer.println("$prefix  $it") }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        vm.trimMemory(level)
    }

    override fun onDestroy() {
        if (com.prismtv.launcher.system.AppCloser.snapshotter === snapshot) com.prismtv.launcher.system.AppCloser.snapshotter = null
        runCatching { unregisterReceiver(packageReceiver) }
        runCatching { unregisterReceiver(screenReceiver) }
        stopTvWatch?.invoke()
        stopTvWatch = null
        com.prismtv.launcher.ui.glass.GlassPerf.unwatch()
        super.onDestroy()
    }

    /** Screenshot/preview driver – debug builds only. */
    private fun isDebugIntent(i: Intent): Boolean =
        BuildConfig.DEBUG && (i.hasExtra("screen") || i.hasExtra("demo") || i.hasExtra("appearance"))

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}

@Composable
fun PrismApp(vm: LauncherViewModel) {
    // Scale to the window Prism actually draws into. Configuration.screenWidthDp/HeightDp leave out
    // the system bars even while they're hidden, and on tablet-style firmware (Ugoos and others) that
    // made the canvas too small and pinned Home to the left.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        PrismCanvas(vm, if (constraints.hasBoundedWidth) w else 0, if (constraints.hasBoundedHeight) h else 0)
    }
}

@Composable
private fun PrismCanvas(vm: LauncherViewModel, windowW: Int, windowH: Int) {
    val config = LocalConfiguration.current
    val base = LocalDensity.current
    // Design canvas is 960×540dp (1080p @ xhdpi). Normalise so every TV renders the same layout.
    val px = if (windowW > 0 && windowH > 0) min(windowW / 960f, windowH / 540f)
    else base.density * (min(config.screenWidthDp / 960f, config.screenHeightDp / 540f).takeIf { it > 0f } ?: 1f)
    // Settings › Appearance › Text Size scales Prism's text on top of the system font size.
    val density = Density(px, base.fontScale * vm.prefs.textScale)

    val appearance = when (vm.prefs.appearance) {
        AppearanceSetting.Light -> Appearance.Light
        AppearanceSetting.Balanced -> Appearance.Balanced
        AppearanceSetting.Dark -> Appearance.Dark
        AppearanceSetting.Automatic -> if (vm.automaticIsDark()) Appearance.Dark else Appearance.Light
    }
    // Glass surfaces take the Glass Colour (Automatic follows Appearance); Settings and pop-ups take
    // Appearance and are always frosted.
    val glassAppearance = when (vm.prefs.glassColour) {
        GlassColour.Automatic -> appearance
        GlassColour.Light -> Appearance.Light
        GlassColour.Balanced -> Appearance.Balanced
        GlassColour.Dark -> Appearance.Dark
        GlassColour.Clear -> appearance
    }
    val theme = PrismTheme(
        palette = Palettes.of(glassAppearance),
        material = vm.prefs.glass,
        reduceTransparency = vm.prefs.reduceTransparency,
        focusEffect = vm.prefs.focusEffect,
        labels = vm.prefs.labels,
        clearTint = vm.prefs.glassColour == GlassColour.Clear,
        step = vm.prefs.materialStyle,
        ui = vm.prefs.uiTransparency,
        wobble = vm.prefs.focusWobble && !vm.prefs.liteMode,
        lite = vm.prefs.liteMode,
    )
    val uiTheme = theme.copy(palette = Palettes.popUp(appearance), material = GlassMaterial.Frosted, clearTint = false,
        step = if (theme.reduceTransparency) MaterialStyle.Opaque else MaterialStyle.SolidFrosted)
    val settingsTheme = uiTheme.copy(palette = Palettes.settings(appearance))
    // Banners Over Apps look like Prism TV's own banners: the Home Screen's Material and Material Colour.
    SideEffect { com.prismtv.launcher.system.BannerOverlay.style = overlayBannerStyle(theme) }

    val bg = rememberGraphicsLayer()
    val bgBlur = rememberGraphicsLayer()
    val scene = rememberGraphicsLayer()
    val sceneBlur = rememberGraphicsLayer()
    val full = rememberGraphicsLayer()
    val fullBlur = rememberGraphicsLayer()
    val sceneUiBlur = rememberGraphicsLayer()
    val sceneSharp = rememberGraphicsLayer()
    val fullSharp = rememberGraphicsLayer()
    val top = rememberGraphicsLayer()
    val topBlur = rememberGraphicsLayer()
    val topSharp = rememberGraphicsLayer()
    val backdrop = remember { BackdropState(bg, bgBlur, scene, sceneBlur, full, fullBlur, sceneUiBlur, sceneSharp, fullSharp, top, topBlur, topSharp) }
    // Android 12+: the small blurred texture of each source that all its glass draws (BackdropState.sharedBlur).
    if (SupportsLiveBlur) {
        val shared = List(GlassSource.entries.size) { rememberGraphicsLayer() }
        backdrop.sharedBlur = remember(backdrop, shared) {
            shared.forEach { it.compositingStrategy = androidx.compose.ui.graphics.layer.CompositingStrategy.Offscreen }
            GlassSource.entries.zip(shared).toMap()
        }
    }
    // Android 11 and older: small copies of each source for frosted glass to stretch (BackdropState.low).
    if (!SupportsLiveBlur) {
        val lows = List(11) { rememberGraphicsLayer() }
        val hostDensity = LocalDensity.current
        val hostActivity = androidx.activity.compose.LocalActivity.current
        SideEffect {
            // The first picture as glass appears: the window's last frame, shrunk on the GPU (PixelCopy, Android 8+;
            // through Android 11 it copies on the calling thread, off the main one, and then posts the result).
            if (backdrop.windowCopy == null && hostActivity != null && Build.VERSION.SDK_INT >= 26) {
                val window = hostActivity.window
                val main = android.os.Handler(android.os.Looper.getMainLooper())
                backdrop.windowCopy = { dest ->
                    kotlinx.coroutines.suspendCancellableCoroutine { cont ->
                        try {
                            android.view.PixelCopy.request(window, dest, { result ->
                                if (cont.isActive) cont.resumeWith(Result.success(result == android.view.PixelCopy.SUCCESS))
                            }, main)
                        } catch (e: RuntimeException) {
                            // No surface yet (or any more): render the picture instead.
                            if (cont.isActive) cont.resumeWith(Result.success(false))
                        }
                    }
                }
            }
            backdrop.density = hostDensity
            if (backdrop.low.isEmpty()) {
                backdrop.prepLayer = lows[9]
                backdrop.low = mapOf(GlassSource.Background to com.prismtv.launcher.ui.glass.LowCopy(lows.subList(0, 6)))
                backdrop.snapLayers = mapOf(GlassSource.Scene to lows[6], GlassSource.Full to lows[7], GlassSource.Background to lows[8], GlassSource.Top to lows[10])
                // Every glass over the Home Screen belongs to an overlay (or the setup tour): while it closes, no new
                // pictures.
                backdrop.snapsPaused = { source -> source == GlassSource.Scene && vm.overlay == Overlay.None && vm.tour == null }
            }
            backdrop.lowEnabled = !vm.prefs.liteMode
        }
        androidx.compose.runtime.DisposableEffect(backdrop) {
            val pictures = com.prismtv.launcher.ui.glass.SurfacePicture()
            backdrop.surfacePicture = pictures
            onDispose {
                backdrop.surfacePicture = null
                pictures.release()
            }
        }
        LaunchedEffect(backdrop) {
            launch { backdrop.runSnaps(GlassSource.Scene) }
            launch { backdrop.runSnaps(GlassSource.Full) }
            launch { backdrop.runSnaps(GlassSource.Top) }
            launch { backdrop.runSnaps(GlassSource.Background) }
        }
    }
    SideEffect { backdrop.sharpCopies = vm.sharpCopies }
    val blurPx = with(density) { blurRadiusFor(theme.liquid).toPx() }
    // Settings and pop-ups: always frosted, as see-through as Settings Background says.
    val uiBlurPx = with(density) { uiBlurRadius(vm.prefs.uiTransparency).toPx() }
    val uiSat = uiSaturation(vm.prefs.uiTransparency)
    // The picture glass falls back to (Android 11 and older, Lite Mode, and under an aerial on the video layer) is
    // what's behind Home, as HomeScreen draws it: the wallpaper in Spotlight or with the Top Shelf off, not the
    // focused app's card. It was always the card, so frosted glass over a moving aerial took the focused app's
    // colour (a blue dock while Prime Video was focused).
    val art = if (vm.spotlight || !vm.prefs.heroEnabled) vm.wallpaperArt ?: vm.currentArt else vm.currentArt
    val gridMode = vm.isGridMode

    // Blur settings are applied only when they change: setting a new RenderEffect re-renders the blurred
    // layers, and this composable also recomposes for unrelated things (art, grid mode).
    val blurKey = remember { arrayOfNulls<Any>(1) }
    val blurConfig = listOf(theme.lite, theme.liquid, blurPx, uiBlurPx, uiSat, com.prismtv.launcher.ui.glass.PerfSwitches.frostShared)
    SideEffect {
        if (blurKey[0] == blurConfig) {
            // unchanged
        } else if (SupportsLiveBlur && theme.lite) {
            blurKey[0] = blurConfig
            // Lite Mode: nothing blurs live, so the blurred twins cost nothing even if drawn.
            listOf(backdrop.bgBlur, backdrop.sceneBlur, backdrop.fullBlur, backdrop.topBlur, backdrop.sceneUiBlur).forEach {
                it.renderEffect = null
                it.colorFilter = null
            }
        } else if (SupportsLiveBlur) {
            blurKey[0] = blurConfig
            listOf(backdrop.bgBlur, backdrop.sceneBlur).forEach {
                it.renderEffect = backdrop.blurEffect(blurPx)
                it.colorFilter = if (theme.liquid) LiquidSaturation else null
            }
            listOf(backdrop.fullBlur, backdrop.topBlur, backdrop.sceneUiBlur).forEach {
                it.renderEffect = backdrop.blurEffect(uiBlurPx)
                it.colorFilter = if (uiSat > 1.01f) ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(uiSat) }) else null
            }
        }
        backdrop.fallbackLight = if (gridMode) art?.heavy else art?.light
        backdrop.fallbackHeavy = art?.heavy
        backdrop.fallbackDim = if (gridMode) theme.palette.bgBase.copy(alpha = theme.palette.backgroundDim * 0.6f) else Color.Transparent
    }

    val clock = rememberClock(vm.clockOverride)
    LaunchedEffect(vm.overlay) { if (vm.overlay != Overlay.None) com.prismtv.launcher.system.MemTrace.opened(vm.overlay.name) }
    val scope = rememberCoroutineScope()
    val keys = remember { RemoteKeys(vm, scope) }
    val focusRequester = remember { FocusRequester() }
    val activity = androidx.activity.compose.LocalActivity.current
    // One-off requests from the view model. It outlives the window, so each request is marked as handled:
    // otherwise a rebuilt window saw the same request again (Restart Launcher restarted forever).
    LaunchedEffect(vm.restartTick) {
        if (vm.consumeTick("restart", vm.restartTick)) {
            if (activity == null || !com.prismtv.launcher.system.RestartActivity.restart(activity)) activity?.recreate()
        }
    }
    LaunchedEffect(vm.permissionRequestTick) {
        if (vm.consumeTick("recs", vm.permissionRequestTick)) (activity as? MainActivity)?.requestRecommendationAccess()
    }
    LaunchedEffect(vm.homeRoleTick) {
        if (vm.consumeTick("homeRole", vm.homeRoleTick)) (activity as? MainActivity)?.requestHomeRole()
    }
    LaunchedEffect(vm.backupPickTick) {
        if (vm.consumeTick("backup", vm.backupPickTick)) (activity as? MainActivity)?.pickBackupFile()
    }
    LaunchedEffect(vm.photoPermissionTick) {
        if (vm.consumeTick("photos", vm.photoPermissionTick)) (activity as? MainActivity)?.requestPhotoAccess()
    }
    LaunchedEffect(vm.photoFolderTick) {
        if (vm.consumeTick("photoFolder", vm.photoFolderTick)) (activity as? MainActivity)?.pickPhotoFolder()
    }
    LaunchedEffect(vm.micPermissionTick) {
        if (vm.consumeTick("mic", vm.micPermissionTick)) (activity as? MainActivity)?.requestMicAccess()
    }
    LaunchedEffect(vm.bluetoothPermissionTick) {
        if (vm.consumeTick("bluetooth", vm.bluetoothPermissionTick)) (activity as? MainActivity)?.requestBluetoothAccess()
    }
    // Settings › Prism Pro › Unlock (Play edition): Google Play's purchase sheet, over Prism TV.
    LaunchedEffect(vm.purchaseTick) {
        if (vm.consumeTick("pro", vm.purchaseTick)) {
            val act = activity as? MainActivity
            if (act == null || !com.prismtv.launcher.data.ProStore.buy(act)) vm.proUnavailable()
        }
    }
    val keyboardLook = when (vm.prefs.keyboardColour) {
        KeyboardColour.Automatic -> appearance
        KeyboardColour.Light -> Appearance.Light
        KeyboardColour.Balanced -> Appearance.Balanced
        KeyboardColour.Dark -> Appearance.Dark
        KeyboardColour.Clear -> Appearance.Dark
    }
    // The text field above the keyboard: its own colour, or the keyboard's.
    val keyboardClear = vm.prefs.keyboardColour == KeyboardColour.Clear
    val fieldColour = vm.prefs.keyboardFieldColour
    val fieldLook = when (fieldColour) {
        KeyboardColour.Automatic -> keyboardLook
        KeyboardColour.Light -> Appearance.Light
        KeyboardColour.Balanced -> Appearance.Balanced
        KeyboardColour.Dark, KeyboardColour.Clear -> Appearance.Dark
    }
    val fieldClear = if (fieldColour == KeyboardColour.Automatic) keyboardClear else fieldColour == KeyboardColour.Clear

    CompositionLocalProvider(
        LocalDensity provides density,
        LocalPrism provides theme,
        com.prismtv.launcher.ui.theme.LocalHomeTheme provides theme,
        LocalBackdrop provides backdrop,
        LocalAvatar provides vm.avatarLook,
        LocalFocusMotion provides vm.focusMotion,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .onSizeChanged { backdrop.rootSize = it }
                .focusRequester(focusRequester)
                .focusable()
                .onPreviewKeyEvent { keys.handle(it) }
        ) {
            // Each source host draws in a layer of its own. Otherwise its drawing belongs to the layer above
            // it, and anything else that redraws there (an overlay opening, a banner) re-records the source:
            // a new recording makes Liquid Glass's copy and the blurred twin render the whole Home Screen
            // again in that frame, although nothing on it changed. A plain layer draws exactly the same.
            val isolate = if (vm.isolateScene) Modifier.graphicsLayer() else Modifier
            // A slow TV's Home aerial, on the video layer under everything (see AerialVideoLayerHost).
            com.prismtv.launcher.aerial.AerialVideoLayerHost(Modifier.fillMaxSize())
            // Everything a banner can lie over, recorded for its glass only while one is up: it frosts what's really
            // under it, a menu or Who's Watching included, not the Home Screen behind them.
            UnderBanner(backdrop) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .then(isolate)
                        .backdropSource(backdrop, GlassSource.Full)
                ) {
                    // While something is open over Home (Control Centre, the sidebar, a folder, Settings…), Home is
                    // kept as one rendered picture: every frame of the overlay otherwise re-issued all of Home's
                    // drawing (each tile, image and glass surface) under it. On the AM9 that was most of a
                    // Control Centre frame. Home renders into it again only when something on it changes. It stays
                    // cached until the overlay has finished closing: dropping it as soon as closing began drew all of
                    // Home again on every frame of the closing animation. The setup tour counts as an overlay too.
                    val sceneCached = vm.overlay != Overlay.None || vm.tour != null ||
                        (com.prismtv.launcher.ui.glass.PerfSwitches.cacheUntilClosed && backdrop.overlaysShown > 0)
                    Box(
                        Modifier
                            .fillMaxSize()
                            .then(
                                if (vm.isolateScene || sceneCached) Modifier.graphicsLayer {
                                    compositingStrategy = if (sceneCached) CompositingStrategy.Offscreen else CompositingStrategy.Auto
                                } else Modifier
                            )
                            .backdropSource(backdrop, GlassSource.Scene)
                    ) {
                        // Kids Home (Settings › Profiles › Kids Home) takes the Home Screen's place.
                        if (vm.kidsHome) com.prismtv.launcher.ui.home.KidsHome(vm, clock) else HomeScreen(vm, clock)
                    }
                    com.prismtv.launcher.ui.home.TimePillAbove(vm, clock)
                    FolderOverlay(vm)
                    Sidebar(vm, clock)
                    ControlCentre(vm, clock)
                    AppSwitcher(vm)
                    CompositionLocalProvider(LocalPrism provides settingsTheme) { SettingsScreen(vm) }
                    // Inside the backdrop, so the dialogs its steps open frost the tour, not the Home Screen under it.
                    CompositionLocalProvider(LocalPrism provides settingsTheme) { com.prismtv.launcher.ui.settings.SetupTourScreen(vm) }
                }
                ContextMenuHost(vm)
                CompositionLocalProvider(LocalPrism provides uiTheme) { DialogLayer(vm) }
                com.prismtv.launcher.ui.home.ProfilePicker(vm)
                CompositionLocalProvider(LocalPrism provides uiTheme) { KeyboardOverlay(vm, keyboardLook, clear = keyboardClear, fieldLook = fieldLook, fieldClear = fieldClear) }
                // Over the ABC keyboard's backdrop (drawn in uiTheme) the results take uiTheme's text colour too:
                // dark in Light, so they read on the light frost.
                CompositionLocalProvider(LocalPrism provides uiTheme) { com.prismtv.launcher.ui.search.SearchResults(vm) }
                CompositionLocalProvider(LocalPrism provides uiTheme) { com.prismtv.launcher.ui.home.PasscodePad(vm) }
                LaunchOverlay(vm)
            }
            // Banners take the Home Screen's Material and Material Colour; Settings and dialogs stay frosted.
            BannerLayer(vm)
        }
    }

    FocusKeeper(vm, focusRequester)
    BackHandler { vm.onBack() }
}

// Small wrappers so a dialog's focus, a banner or a refresh only recomposes these, not the whole canvas.
@Composable
private fun UnderBanner(backdrop: BackdropState, content: @Composable () -> Unit) {
    val source = if (backdrop.bannerShown) Modifier.graphicsLayer().backdropSource(backdrop, GlassSource.Top) else Modifier
    Box(Modifier.fillMaxSize().then(source)) { content() }
}

@Composable
private fun DialogLayer(vm: LauncherViewModel) = DialogHost(vm.dialog, vm.dialogFocus)

@Composable
private fun BannerLayer(vm: LauncherViewModel) = BannerHost(vm.banner)

@Composable
private fun FocusKeeper(vm: LauncherViewModel, focusRequester: FocusRequester) {
    LaunchedEffect(vm.resumeTick) {
        runCatching { focusRequester.requestFocus() }
    }
}

/**
 * Maps remote keys to [NavKey]s. OK/Select fires on release so that holding it can open the context
 * menu instead (like tvOS): a hold is detected from key repeats, the long-press flag, or a timer for
 * remotes that don't auto-repeat.
 */
private class RemoteKeys(private val vm: LauncherViewModel, private val scope: CoroutineScope) {
    private var selectDown = false
    private var longFired = false
    private var holdJob: Job? = null

    fun handle(e: KeyEvent): Boolean {
        val native = e.nativeKeyEvent
        val key = when (native.keyCode) {
            AndroidKeyEvent.KEYCODE_DPAD_UP -> NavKey.Up
            AndroidKeyEvent.KEYCODE_DPAD_DOWN -> NavKey.Down
            AndroidKeyEvent.KEYCODE_DPAD_LEFT -> NavKey.Left
            AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> NavKey.Right
            AndroidKeyEvent.KEYCODE_DPAD_CENTER,
            AndroidKeyEvent.KEYCODE_ENTER,
            AndroidKeyEvent.KEYCODE_NUMPAD_ENTER,
            AndroidKeyEvent.KEYCODE_BUTTON_A -> return handleSelect(native)
            AndroidKeyEvent.KEYCODE_MENU,
            AndroidKeyEvent.KEYCODE_BUTTON_Y -> NavKey.Menu
            AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            AndroidKeyEvent.KEYCODE_MEDIA_PLAY -> NavKey.PlayPause
            in AndroidKeyEvent.KEYCODE_0..AndroidKeyEvent.KEYCODE_9 -> {
                // Number keys type into a passcode; otherwise they're left to Android.
                if (vm.passcode == null) return false
                if (native.action == AndroidKeyEvent.ACTION_DOWN && native.repeatCount == 0) {
                    vm.typePasscodeDigit('0' + (native.keyCode - AndroidKeyEvent.KEYCODE_0))
                }
                return true
            }
            AndroidKeyEvent.KEYCODE_APP_SWITCH -> {
                if (native.action == AndroidKeyEvent.ACTION_DOWN && native.repeatCount == 0) vm.openSwitcher()
                return true
            }
            else -> return false
        }
        if (native.action == AndroidKeyEvent.ACTION_DOWN) {
            // The same Menu press may already have come through Power & Home Button (Foreground.claimMenu).
            val dupe = native.keyCode == AndroidKeyEvent.KEYCODE_MENU && native.repeatCount == 0 &&
                !com.prismtv.launcher.system.Foreground.claimMenu(native.downTime, "screen")
            if (!dupe) vm.onKey(key, repeat = native.repeatCount > 0)
        }
        return true
    }

    private fun handleSelect(native: AndroidKeyEvent): Boolean {
        when (native.action) {
            AndroidKeyEvent.ACTION_DOWN -> {
                if (native.repeatCount == 0) {
                    selectDown = true
                    longFired = false
                    holdJob?.cancel()
                    holdJob = scope.launch {
                        delay(LONG_PRESS_MS)
                        fireLong()
                    }
                } else if (selectDown && (native.isLongPress || native.eventTime - native.downTime >= LONG_PRESS_MS)) {
                    fireLong()
                }
            }
            AndroidKeyEvent.ACTION_UP -> {
                holdJob?.cancel()
                holdJob = null
                // Ignore a release whose press happened before we had focus (e.g. the press that opened us).
                if (selectDown && !longFired) vm.onKey(NavKey.Select)
                selectDown = false
                longFired = false
            }
        }
        return true
    }

    private fun fireLong() {
        if (!selectDown || longFired) return
        longFired = true
        holdJob?.cancel()
        vm.onKey(NavKey.LongSelect)
    }

    private companion object {
        const val LONG_PRESS_MS = 550L
    }
}

@Composable
private fun rememberClock(override: String?): String {
    val ctx = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            val t = System.currentTimeMillis()
            now = t
            delay(60_000L - t % 60_000L + 50L)
        }
    }
    return override ?: android.text.format.DateFormat.getTimeFormat(ctx).format(Date(now))
}

/** Prism TV's banner look for Banners Over Apps (which can't bend or blur another app's picture). */
private fun overlayBannerStyle(theme: PrismTheme): com.prismtv.launcher.system.BannerOverlay.Style {
    val p = theme.palette
    fun white(a: Float) = androidx.compose.ui.graphics.Color.White.copy(alpha = a).toArgb()
    return when {
        theme.clearTint -> com.prismtv.launcher.system.BannerOverlay.Style(
            fill = androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.42f).toArgb(),
            rimTop = white(0.62f), rimBottom = white(0.16f),
            title = white(1f), body = white(0.78f), shadow = true,
        )
        theme.liquid -> {
            val f = theme.bannerFill()
            com.prismtv.launcher.system.BannerOverlay.Style(
                fill = f.copy(alpha = f.alpha.coerceAtLeast(0.84f)).toArgb(),
                rimTop = white(if (p.isDark) 0.46f else 0.85f), rimBottom = white(if (p.isDark) 0.10f else 0.30f),
                title = p.textPrimary.toArgb(), body = p.textSecondary.toArgb(), shadow = p.isDark,
            )
        }
        else -> {
            val f = theme.bannerFill()
            com.prismtv.launcher.system.BannerOverlay.Style(
                fill = f.copy(alpha = f.alpha.coerceAtLeast(0.92f)).toArgb(),
                rimTop = white(if (p.isDark) 0.16f else 0.55f), rimBottom = white(if (p.isDark) 0.06f else 0.20f),
                title = p.textPrimary.toArgb(), body = p.textSecondary.toArgb(), shadow = false,
            )
        }
    }
}
