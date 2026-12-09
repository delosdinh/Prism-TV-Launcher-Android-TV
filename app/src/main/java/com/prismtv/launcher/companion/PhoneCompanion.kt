package com.prismtv.launcher.companion

import android.content.ContentValues
import android.content.Context
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.launcher.BuildConfig
import com.prismtv.launcher.data.Backup
import com.prismtv.launcher.data.Pro
import org.json.JSONObject
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Phone Companion: scan a code on the TV and your phone types into the TV's text boxes (passwords too),
 * sends photos for the wallpaper and screensaver (Prism Pro), and saves or restores backups.
 *
 * The web server behind it runs only while it's needed: while the code is on screen (Settings › Phone
 * Companion), while Prism Keyboard is open on a text box and a phone has been paired, and for a few
 * minutes after a paired phone last spoke. Otherwise nothing on the TV is listening. Settings › Phone
 * Companion › Off turns it off altogether. Data goes only between the phone and the TV, encrypted.
 */
object PhoneCompanion {
    private const val Tag = "PrismCompanion"
    /** How long a code stays good: renewed while it is on screen, ended when the page closes. */
    private const val PairingValidMs = 5 * 60_000L
    /** With no code on screen and no keyboard open: stop this long after a phone last spoke. */
    private const val IdleMs = 5 * 60_000L
    private const val CheckEveryMs = 30_000L
    private const val Prefs = "prism_companion"

    /** A text box the phone can type into: Prism Keyboard's (any app) or, on the GitHub edition, Power & Home Button's. */
    interface TextTarget {
        /** Different for every text box that opens, so typing never lands in the wrong one. */
        val id: Int
        /** What the phone page shows (main thread): app, label, hint, kind, action, actionLabel, text, via. */
        fun info(): JSONObject
        /** Puts [text] in the box in place of what's there (main thread). */
        fun setText(text: String): Boolean
        /** The box's own Search / Go / Next / Done (main thread). */
        fun action(): Boolean
    }

    /** What only the Home Screen can do: settings, banners and dialogs (LauncherViewModel). */
    interface Launcher {
        fun proActive(): Boolean
        /** A restricted profile is in use, with settings behind a passcode. */
        fun settingsLocked(): Boolean
        /** A photo from a phone, saved at [uri] ([mediaId] in MediaStore when it's there). Returns what to tell the phone. */
        fun photoArrived(uri: Uri, mediaId: Long?, wallpaper: Boolean, screensaver: Boolean, last: Boolean): String
        /** Asks on the TV before a backup from [phone] replaces the settings; [done] says what happened. */
        fun confirmRestore(phone: String, json: String, done: (ok: Boolean, message: String) -> Unit)
        fun phonePaired(phone: String)
    }

    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private var core: CompanionCore? = null
    private var server: CompanionServer? = null
    private var nextFieldId = 1

    @Volatile var launcher: Launcher? = null

    // ---- What Settings › Phone Companion shows (Compose state).
    /** The link in the QR code while it's on screen, or null. */
    var pairingUrl by mutableStateOf<String?>(null)
        private set
    var phones by mutableStateOf<List<PairedPhone>>(emptyList())
        private set
    /** Why there's no code to show (no network), or null. */
    var problem by mutableStateOf<String?>(null)
        private set

    // ---- Why the server should be running.
    private var codeShown = false
    /** Prism Keyboard's open text box. */
    private var imeTarget: TextTarget? = null
    /** GitHub edition with another keyboard: the focused box, found through Power & Home Button. */
    private var a11yTarget: A11yTarget? = null
    private var a11yText: String? = null
    private val target: TextTarget? get() = imeTarget ?: a11yTarget
    /** A phone's answer to a restore, shown on that phone (id changes each time). */
    @Volatile private var result: JSONObject? = null

    fun init(ctx: Context) {
        if (::app.isInitialized) return
        app = ctx.applicationContext
        val c = CompanionCore(host)
        c.load(PhoneStore.decode(sp().getString("phones", null)))
        core = c
        phones = c.phones()
    }

    private fun sp() = app.getSharedPreferences(Prefs, Context.MODE_PRIVATE)

    fun enabled(ctx: Context): Boolean = ctx.getSharedPreferences(Prefs, Context.MODE_PRIVATE).getBoolean("enabled", true)

    fun setEnabled(on: Boolean) {
        sp().edit().putBoolean("enabled", on).apply()
        update()
    }

    val running: Boolean get() = server?.running == true

    // ------------------------------------------------------------------------------- triggers

    /** Settings › Phone Companion is open (true) or was left (false). */
    fun showCode(on: Boolean) {
        codeShown = on
        if (!on) {
            core?.endPairing()
            pairingUrl = null
        }
        update()
    }

    fun newFieldId(): Int = nextFieldId++

    /** A text box opened on the TV (Prism Keyboard, or Power & Home Button's view of the screen). */
    fun fieldOpened(t: TextTarget) {
        if (!::app.isInitialized) return
        imeTarget = t
        update()
        core?.changed()
    }

    /** The text in the open box changed on the TV itself. */
    fun fieldChanged(t: TextTarget) {
        if (target?.id != t.id) return
        main.removeCallbacks(changedSoon)
        main.postDelayed(changedSoon, 120)
    }

    private val changedSoon = Runnable { core?.changed() }

    fun fieldClosed(t: TextTarget) {
        if (imeTarget?.id != t.id) return
        imeTarget = null
        core?.changed()
        update()
    }

    /**
     * GitHub edition: while a phone is connected and Prism Keyboard isn't the one typing, look once a second
     * for the text box that has focus (Power & Home Button), so the phone can type into it.
     */
    private val watchA11y = object : Runnable {
        override fun run() {
            main.removeCallbacks(this)
            val c = core ?: return
            val connected = running && System.currentTimeMillis() - c.lastPhoneAt < 60_000L
            val svc = com.prismtv.launcher.system.PrismAccessibilityService.instance
            if (BuildConfig.PLAY || !connected || svc == null || imeTarget != null) {
                if (a11yTarget != null) { a11yTarget = null; c.changed() }
                if (connected) main.postDelayed(this, 1000)
                return
            }
            val node = runCatching { svc.findFocus(android.view.accessibility.AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull()
                ?.takeIf { it.isEditable && it.packageName?.toString() != app.packageName }
            val was = a11yTarget
            when {
                node == null -> if (was != null) { a11yTarget = null; c.changed() }
                was == null || !was.same(node) -> { a11yTarget = A11yTarget(svc, node); a11yText = null; c.changed() }
                else -> {
                    val text = if (node.isPassword) "" else node.text?.toString()
                    if (text != a11yText) { a11yText = text; c.changed() }
                }
            }
            main.postDelayed(this, 1000)
        }
    }

    /** The TV went to sleep: nothing listens while it's off. */
    fun screenOff() {
        if (!::app.isInitialized) return
        stop()
    }

    /** The TV woke up: listen again if the code is still on screen or a box is still open. */
    fun screenOn() = update()

    fun forget(id: String) {
        core?.forget(id)
        phones = core?.phones().orEmpty()
        update()
    }

    fun forgetAll() {
        core?.forgetAll()
        phones = emptyList()
        update()
    }

    // ------------------------------------------------------------------------------- running

    private val check = Runnable { update() }

    private fun update() {
        if (!::app.isInitialized) return
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { update() }
            return
        }
        val c = core ?: return
        val busy = System.currentTimeMillis() - c.lastPhoneAt < IdleMs
        val wanted = enabled(app) && (codeShown || (imeTarget != null && phones.isNotEmpty()) || (running && busy))
        if (wanted) start() else {
            stop()
            problem = null
        }
        main.removeCallbacks(check)
        if (running) main.postDelayed(check, CheckEveryMs)
        if (running && !BuildConfig.PLAY) main.post(watchA11y)
        // The code on screen: kept fresh while it shows (and remade after each phone pairs).
        if (codeShown && running) {
            val key = c.extendPairing(PairingValidMs) ?: c.newPairing(PairingValidMs)
            pairingUrl = "http://${server?.hostPort}/#p=$key"
        } else if (!codeShown) pairingUrl = null
    }

    private fun start() {
        val addr = lanAddress()
        if (addr == null) {
            problem = "Connect this TV to Wi-Fi or Ethernet to use Phone Companion."
            stop()
            return
        }
        problem = null
        val s = server ?: CompanionServer(core!!, ::file).also { server = it }
        if (s.running && s.address == addr) return
        try {
            val port = s.start(addr, sp().getInt("port", 0).takeIf { it > 0 } ?: (49152 + (Math.random() * 15000).toInt()))
            sp().edit().putInt("port", port).apply()
            if (BuildConfig.DEBUG) Log.d(Tag, "listening on ${s.hostPort}")
        } catch (e: Exception) {
            problem = "Phone Companion couldn't start on this network."
            Log.w(Tag, "start failed", e)
        }
    }

    private fun stop() {
        if (server?.running == true && BuildConfig.DEBUG) Log.d(Tag, "stopped")
        server?.stop()
        main.removeCallbacks(check)
        pairingUrl = null
    }

    /** The TV's address on the home network: Wi-Fi or Ethernet (never a VPN's), IPv4. */
    private fun lanAddress(): InetAddress? {
        runCatching {
            val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val nets = listOfNotNull(cm.activeNetwork) + cm.allNetworks.toList()
            for (n in nets.distinct()) {
                val caps = cm.getNetworkCapabilities(n) ?: continue
                if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) continue
                cm.getLinkProperties(n)?.linkAddresses?.map { it.address }
                    ?.firstOrNull { it is Inet4Address && CompanionServer.isLocal(it) }?.let { return it }
            }
        }
        return runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback && !it.isVirtual && !it.name.startsWith("tun") }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && CompanionServer.isLocal(it) }
        }.getOrNull()
    }

    // ------------------------------------------------------------------------------- the page's files

    private val types = mapOf("html" to "text/html; charset=utf-8", "js" to "text/javascript; charset=utf-8", "css" to "text/css; charset=utf-8", "png" to "image/png")
    private val names = setOf("index.html", "app.js", "app.css", "nacl.js", "icon.png")
    private val cache = HashMap<String, CompanionServer.StaticFile>()

    private fun file(path: String): CompanionServer.StaticFile? {
        val name = if (path == "/") "index.html" else path.removePrefix("/")
        if (name !in names) return null
        synchronized(cache) {
            cache[name]?.let { return it }
            val bytes = runCatching { app.assets.open("companion/$name").use { it.readBytes() } }.getOrNull() ?: return null
            return CompanionServer.StaticFile(types.getValue(name.substringAfterLast('.')), bytes).also { cache[name] = it }
        }
    }

    // ------------------------------------------------------------------------------- what phones ask for

    /** Runs [block] on the main thread and waits (up to 3 s) for its answer. */
    private fun <T> onMain(fallback: T, block: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return runCatching(block).getOrDefault(fallback)
        var out = fallback
        val latch = CountDownLatch(1)
        main.post {
            try {
                out = block()
            } catch (_: Throwable) {
            } finally {
                latch.countDown()
            }
        }
        latch.await(3, TimeUnit.SECONDS)
        return out
    }

    private fun tvName(): String =
        runCatching { Settings.Global.getString(app.contentResolver, "device_name") }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: Build.MODEL.ifBlank { "Prism TV Launcher" }

    private fun proActive(): Boolean = launcher?.proActive() ?: Pro.active(app)
    private fun locked(): Boolean = launcher?.settingsLocked() ?: false

    private val proText: String get() =
        if (BuildConfig.PLAY) "Unlock Prism Pro on your TV in Settings › Prism Pro to send photos from your phone."
        else "Sending photos needs Prism Pro, which takes an invite code on your TV: Settings › Prism Pro."

    private val host = object : CompanionHost {
        override fun tvName(): String = this@PhoneCompanion.tvName()

        override fun state(phone: PairedPhone): JSONObject {
            if (!BuildConfig.PLAY) main.post(watchA11y)
            val field = onMain<JSONObject?>(null) { target?.let { t -> t.info().put("id", t.id) } }
            return JSONObject()
                .put("field", field ?: JSONObject.NULL)
                .put("pro", proActive())
                .put("proText", proText)
                .put("locked", locked())
                // Android 9 and older keep the photo in Prism TV's own folder, which the screensaver can't list.
                .put("screensaver", Build.VERSION.SDK_INT >= 29)
                .put("result", result ?: JSONObject.NULL)
        }

        override fun call(phone: PairedPhone, op: String, args: JSONObject, payload: ByteArray): CompanionReply = when (op) {
            "text", "action" -> typing(op, args)
            "photo" -> photo(args, payload)
            "backup" -> backup()
            "restore" -> restore(phone, payload)
            else -> CompanionReply.error("unknown", "This TV doesn't know how to do that yet. Update Prism TV Launcher.")
        }

        override fun paired(phone: PairedPhone) {
            main.post {
                phones = core?.phones().orEmpty()
                launcher?.phonePaired(phone.name)
                update() // a new code for the next phone
            }
        }

        override fun savePhones(phones: List<PairedPhone>) {
            sp().edit().putString("phones", PhoneStore.encode(phones)).apply()
            main.post { this@PhoneCompanion.phones = phones }
        }
    }

    private fun typing(op: String, args: JSONObject): CompanionReply {
        val wanted = args.optInt("field", -1)
        val ok = onMain<Boolean?>(null) {
            val t = target ?: return@onMain null
            // Typed for a box that has since closed: never put it in another one (a password in a search box).
            if (t.id != wanted) return@onMain null
            if (op == "text") t.setText(args.optString("text").take(4000)) else t.action()
        }
        return when (ok) {
            null -> CompanionReply.error("nofield", "That text box closed on the TV.")
            true -> CompanionReply.ok()
            false -> CompanionReply.error("failed", "The TV didn't take that. Try typing on the TV.")
        }
    }

    private fun photo(args: JSONObject, bytes: ByteArray): CompanionReply {
        if (locked()) return CompanionReply.error("locked", "Settings are locked on the TV.")
        if (!proActive()) return CompanionReply.error("pro", proText)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val type = bounds.outMimeType
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || type == null || !type.startsWith("image/") ||
            bounds.outWidth.toLong() * bounds.outHeight > 60_000_000L
        ) return CompanionReply.error("image", "That photo couldn't be opened on the TV.")
        val ext = when (type) { "image/png" -> "png"; "image/webp" -> "webp"; else -> "jpg" }
        val stamp = SimpleDateFormat("yyyy-MM-dd HHmmss", Locale.US).format(Date())
        val name = "Phone $stamp-${args.optInt("index")}.$ext"
        val saved = runCatching { save(bytes, name, type) }.getOrNull()
            ?: return CompanionReply.error("space", "The TV couldn't save that photo. Is its storage full?")
        val (uri, id) = saved
        val wallpaper = args.optBoolean("wallpaper")
        val screensaver = args.optBoolean("screensaver") && id != null
        val last = args.optInt("index") >= args.optInt("count", 1) - 1
        val message = onMain("Saved on the TV.") {
            launcher?.photoArrived(uri, id, wallpaper, screensaver, last) ?: "Saved on the TV. Open Prism TV Launcher to use it."
        }
        return CompanionReply(JSONObject().put("ok", true).put("message", message))
    }

    /** Into Pictures › Prism TV (Android 10+, where the wallpaper and screensaver lists see it), or Prism TV's own folder. */
    private fun save(bytes: ByteArray, name: String, type: String): Pair<Uri, Long?> {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, type)
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Prism TV")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val cr = app.contentResolver
            val uri = cr.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: error("insert")
            try {
                cr.openOutputStream(uri)?.use { it.write(bytes) } ?: error("open")
                cr.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                cr.delete(uri, null, null)
                throw e
            }
            return uri to android.content.ContentUris.parseId(uri)
        }
        val dir = File(app.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: app.filesDir, "Prism TV").apply { mkdirs() }
        val f = File(dir, name)
        f.writeBytes(bytes)
        return Uri.fromFile(f) to null
    }

    private fun backup(): CompanionReply {
        if (locked()) return CompanionReply.error("locked", "Settings are locked on the TV.")
        val bytes = runCatching { Backup.exportBytes(app, BuildConfig.VERSION_NAME) }.getOrNull()
            ?: return CompanionReply.error("failed", "The TV couldn't make a backup.")
        return CompanionReply(JSONObject().put("ok", true).put("name", Backup.fileName()), bytes)
    }

    private fun restore(phone: PairedPhone, bytes: ByteArray): CompanionReply {
        if (locked()) return CompanionReply.error("locked", "Settings are locked on the TV.")
        val text = bytes.decodeToString()
        if (!Backup.isBackup(text)) return CompanionReply.error("notbackup", "That isn't a Prism TV Launcher backup.")
        val l = launcher ?: return CompanionReply.error("away", "Go to the Home Screen on your TV, then try again.")
        main.post {
            l.confirmRestore(phone.name, text) { ok, message ->
                result = JSONObject().put("id", System.nanoTime()).put("ok", ok).put("message", message)
                core?.changed()
            }
        }
        return CompanionReply.ok()
    }

    /** `dumpsys activity com.prismtv.launcher/.MainActivity companion`: whether it's listening, where, and the phones. */
    fun report(): List<String> {
        if (!::app.isInitialized) return listOf("not started")
        val s = server
        return listOf(
            "enabled=${enabled(app)} running=$running address=${if (running) s?.hostPort else "-"} codeShown=$codeShown " +
                "field=${target?.id ?: "-"} phones=${phones.size} lastPhone=${core?.lastPhoneAt?.let { if (it == 0L) "-" else "${(System.currentTimeMillis() - it) / 1000}s ago" }}",
        ) + phones.map { "  ${it.name} (${it.id}) seen ${(System.currentTimeMillis() - it.lastSeen) / 60_000} min ago" } +
            listOfNotNull(pairingUrl?.let { "pairing: $it" })
    }
}
