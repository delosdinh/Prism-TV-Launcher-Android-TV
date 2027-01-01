package com.prismtv.launcher.home

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.prismtv.launcher.i18n.I18n
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * Smart Home (Prism Pro): Home Assistant's lights, switches, scenes and cameras in Control Centre.
 *
 * One signed-in Home Assistant per TV ([HaStore]). While Control Centre is open, one WebSocket keeps
 * the tiles' states current (subscribe_entities, for just the tiles shown) and camera pictures refresh
 * every few seconds; a couple of minutes after it closes, the connection is let go, so nothing runs
 * while you watch. State here is Compose state, read by Control Centre and Settings.
 */
@android.annotation.SuppressLint("StaticFieldLeak") // only the application context, kept for the process's life
object SmartHome {
    private const val Tag = "PrismHome"
    /** How long the connection stays after Control Centre closes, so opening it again is instant. */
    private const val KeepOpenMs = 120_000L
    private const val SnapshotEveryMs = 8_000L

    enum class Status { SignedOut, Connecting, Connected, Offline, SignInAgain }

    /** The QR code sign-in on the TV ([HaPairServer]). */
    data class Pairing(val server: HaServer?, val url: String, val qr: ImageBitmap, val phoneOpened: Boolean = false)

    /** Everything Settings can put in Control Centre, by room. */
    data class Catalogue(val entities: List<HaEntity>, val registry: HaRegistry)

    private lateinit var ctx: Context
    private lateinit var store: HaStore
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var conn: HaConnection? = null
    private val live = HaStates()
    private var subscription: Int? = null
    private var subscribedTo: List<String> = emptyList()
    private var liveJob: Job? = null
    private var idleJob: Job? = null
    private var snapshotJob: Job? = null
    private var brightnessJob: Job? = null
    private var pairServer: HaPairServer? = null
    private var discovery: HaDiscovery? = null
    private var ccOpen = false
    private var resumed = true

    var status by mutableStateOf(Status.SignedOut)
        private set
    /** Why it can't connect, for Settings. */
    var problem by mutableStateOf<String?>(null)
        private set
    var name by mutableStateOf("")
        private set
    var base by mutableStateOf("")
        private set
    var show by mutableStateOf(true)
        private set
    var tiles by mutableStateOf<List<String>>(emptyList())
        private set
    var cameras by mutableStateOf<List<String>>(emptyList())
        private set
    /** The current state of each tile and camera shown. */
    var states by mutableStateOf<Map<String, HaEntity>>(emptyMap())
        private set
    var snapshots by mutableStateOf<Map<String, ImageBitmap>>(emptyMap())
        private set
    /** A light whose brightness the arrows are changing (hold OK on it), or null. */
    var adjusting by mutableStateOf<String?>(null)
        private set
    /** Scenes and scripts just run: their tiles light up for a moment. */
    var flashing by mutableStateOf<Set<String>>(emptySet())
        private set
    var catalogue by mutableStateOf<Catalogue?>(null)
        private set
    var discovered by mutableStateOf<List<HaServer>>(emptyList())
        private set
    var pairing by mutableStateOf<Pairing?>(null)
        private set
    /** Errors worth a banner (a tile that couldn't change). Set by the launcher. */
    var onBanner: ((title: String, message: String) -> Unit)? = null
    /** Signed in from the phone: the launcher goes back to Settings › Smart Home. */
    var onSignedIn: (() -> Unit)? = null

    val signedIn: Boolean get() = status != Status.SignedOut

    fun init(context: Context) {
        if (::ctx.isInitialized) return
        ctx = context.applicationContext
        store = HaStore(ctx)
        val creds = store.credentials
        if (creds == null || store.base.isEmpty()) {
            if (store.base.isNotEmpty()) store.signOut()
            return
        }
        base = store.base
        name = store.name
        show = store.show
        tiles = store.tiles.orEmpty()
        cameras = store.cameras.orEmpty()
        conn = newConnection(store.base, creds)
        status = Status.Offline
    }

    private fun newConnection(base: String, creds: HaCredentials): HaConnection {
        lateinit var made: HaConnection
        made = HaConnection(
            base, creds,
            onCredentials = { /* Only the access token changed; it isn't kept on disk. */ },
            onClosed = { error ->
                scope.launch {
                    // A connection since replaced (signed in again, or signed out) has nothing to say.
                    if (conn !== made) return@launch
                    subscription = null
                    subscribedTo = emptyList()
                    if (status == Status.Connected) status = Status.Offline
                    Log.i(Tag, "Home Assistant connection closed: ${error ?: "by Home Assistant"}")
                    // Still showing (Home Assistant restarting, Wi-Fi blinking): try again in a moment.
                    delay(4_000)
                    if (ccOpen && conn === made) goLive()
                }
            },
        )
        return made
    }

    // ------------------------------------------------------------------ Control Centre

    /** Control Centre opened or closed. */
    fun controlCentre(open: Boolean) {
        if (!::ctx.isInitialized) return
        ccOpen = open
        if (!open) adjusting = null
        if (!signedIn || !show) return
        if (open) {
            idleJob?.cancel()
            goLive()
            startSnapshots()
        } else {
            snapshotJob?.cancel()
            idleJob?.cancel()
            idleJob = scope.launch {
                delay(KeepOpenMs)
                disconnect()
            }
        }
    }

    /** Prism went behind another app (or came back). */
    fun resumed(on: Boolean) {
        resumed = on
        if (on && ccOpen && signedIn && show) startSnapshots() else snapshotJob?.cancel()
    }

    private fun disconnect() {
        liveJob?.cancel()
        conn?.close()
        subscription = null
        subscribedTo = emptyList()
        if (status == Status.Connected) status = Status.Offline
    }

    /** Connects (if needed), picks tiles the first time, and follows the shown entities' states. */
    private fun goLive() {
        val c = conn ?: return
        if (liveJob?.isActive == true) return
        liveJob = scope.launch {
            while (true) {
                try {
                    if (!c.connected) status = Status.Connecting
                    c.connect()
                    status = Status.Connected
                    problem = null
                    if (store.tiles == null || store.cameras == null) chooseDefaults(c)
                    follow(c, (tiles + cameras).distinct())
                    return@launch
                } catch (e: CancellationException) {
                    throw e
                } catch (e: HaAuthException) {
                    if (e.invalid) {
                        signInAgain()
                        return@launch
                    }
                    fail(e)
                } catch (e: Exception) {
                    fail(e)
                }
                // Can't reach it: keep trying while Control Centre shows the tiles.
                delay(10_000)
                if (!ccOpen || conn !== c) return@launch
            }
        }
    }

    private fun signInAgain() {
        status = Status.SignInAgain
        problem = "Home Assistant no longer accepts this TV's sign-in. Sign in again."
    }

    private fun fail(e: Exception) {
        Log.i(Tag, "Can't reach Home Assistant: $e")
        status = Status.Offline
        problem = I18n.f("Prism TV Launcher can't reach Home Assistant at %s.", HaAuth.shortAddress(base))
    }

    private suspend fun chooseDefaults(c: HaConnection) {
        val cat = loadCatalogue(c)
        if (store.tiles == null) saveTiles(HaDefaults.tiles(cat.entities, cat.registry))
        if (store.cameras == null) saveCameras(HaDefaults.cameras(cat.entities, cat.registry))
    }

    private suspend fun follow(c: HaConnection, ids: List<String>) {
        if (ids == subscribedTo && subscription != null) return
        subscription?.let { runCatching { c.unsubscribe(it) } }
        subscription = null
        synchronized(live) { live.clear() }
        subscribedTo = ids
        if (ids.isEmpty()) {
            states = emptyMap()
            return
        }
        subscription = c.subscribe(JSONObject().put("type", "subscribe_entities").put("entity_ids", JSONArray(ids))) { e ->
            val all = synchronized(live) {
                live.apply(e)
                live.all()
            }
            scope.launch { states = all.associateBy { it.id } }
        }
    }

    private fun startSnapshots() {
        if (snapshotJob?.isActive == true || !resumed) return
        snapshotJob = scope.launch {
            while (isActive) {
                val c = conn ?: break
                for (id in cameras) {
                    val bmp = withContext(Dispatchers.IO) { runCatching { snapshot(c, id, 640) }.getOrNull() }
                    if (bmp != null) snapshots = snapshots + (id to bmp)
                }
                delay(SnapshotEveryMs)
            }
        }
    }

    /** A camera's latest picture, about [width] wide. */
    suspend fun snapshot(c: HaConnection, id: String, width: Int): ImageBitmap? {
        val r = c.rest("GET", "/api/camera_proxy/$id?width=$width&height=${width * 9 / 16}", timeoutMs = 8_000)
        if (r.code != 200 || r.body.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(r.body, 0, r.body.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= width) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return BitmapFactory.decodeByteArray(r.body, 0, r.body.size, opts)?.asImageBitmap()
    }

    /** OK on a tile: toggles it, runs the scene or script, or presses the button. */
    fun press(id: String) {
        val c = conn ?: return
        val e = states[id] ?: return
        if (e.unavailable) {
            onBanner?.invoke(e.name, I18n.f("%s isn't available in Home Assistant right now.", e.name))
            return
        }
        val (service, flip) = when (e.action) {
            HaAction.Toggle -> "toggle" to (e.domain != "cover")
            HaAction.Activate -> "turn_on" to false
            HaAction.Press -> "press" to false
            HaAction.None -> return
        }
        if (flip) assume(id, if (e.on) "off" else "on")
        if (e.action != HaAction.Toggle) flash(id)
        scope.launch {
            try {
                c.callService(e.domain, service, id)
            } catch (x: Exception) {
                Log.i(Tag, "$service $id failed: $x")
                onBanner?.invoke(e.name, I18n.f("Home Assistant couldn't change %s.", e.name))
                // The subscription brings the real state back; without one, put it back by hand.
                if (flip && subscription == null) assume(id, e.state)
            }
        }
    }

    /** Hold OK on a dimmable light: the arrows change its brightness. */
    fun startAdjusting(id: String): Boolean {
        val e = states[id] ?: return false
        if (!e.dimmable || e.unavailable) return false
        adjusting = id
        return true
    }

    fun stopAdjusting() {
        adjusting = null
    }

    /** Brightness up or down by [step] percent (sent once the arrows pause, as iOS's slider does). */
    fun adjust(step: Int) {
        val id = adjusting ?: return
        val e = states[id] ?: return
        val now = if (e.on) e.brightnessPct ?: 100 else 0
        val next = (now + step).coerceIn(0, 100)
        if (next == now) return
        assume(id, if (next > 0) "on" else "off", mapOf("brightness" to if (next > 0) (next * 255 + 50) / 100 else null))
        brightnessJob?.cancel()
        brightnessJob = scope.launch {
            delay(280)
            val c = conn ?: return@launch
            try {
                if (next == 0) c.callService("light", "turn_off", id)
                else c.callService("light", "turn_on", id, JSONObject().put("brightness_pct", next))
            } catch (x: Exception) {
                onBanner?.invoke(e.name, I18n.f("Home Assistant couldn't change %s.", e.name))
            }
        }
    }

    private fun assume(id: String, state: String, attrs: Map<String, Any?> = emptyMap()) {
        val all = synchronized(live) {
            live.assume(id, state, attrs)
            live.all()
        }
        states = all.associateBy { it.id }
    }

    private fun flash(id: String) {
        flashing = flashing + id
        scope.launch {
            delay(1_200)
            flashing = flashing - id
        }
    }

    /** For the camera view: the connection, once signed in. */
    fun connection(): HaConnection? = conn

    // ------------------------------------------------------------------ Settings

    /** Settings › Smart Home › Accessories / Cameras: everything that can be shown, by room. */
    fun refreshCatalogue() {
        val c = conn ?: return
        scope.launch {
            try {
                c.connect()
                if (status != Status.Connected) {
                    status = Status.Connected
                    problem = null
                }
                loadCatalogue(c)
            } catch (e: HaAuthException) {
                if (e.invalid) signInAgain() else fail(e)
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    private suspend fun loadCatalogue(c: HaConnection): Catalogue {
        val statesJson = c.command(JSONObject().put("type", "get_states"), 30_000).getJSONArray("result")
        val all = (0 until statesJson.length()).mapNotNull { runCatching { HaEntity.fromState(statesJson.getJSONObject(it)) }.getOrNull() }
        // The registries are only for rooms and for leaving out hidden things: carry on without them.
        val areas = runCatching { c.command(JSONObject().put("type", "config/area_registry/list")).optJSONArray("result") }.getOrNull()
        val devices = runCatching { c.command(JSONObject().put("type", "config/device_registry/list"), 30_000).optJSONArray("result") }.getOrNull()
        val entities = runCatching { c.command(JSONObject().put("type", "config/entity_registry/list_for_display"), 30_000).optJSONObject("result") }.getOrNull()
        val cat = Catalogue(all.filter { it.domain in HaEntity.TileDomains || it.domain == "camera" }, HaRegistry.parse(areas, devices, entities))
        catalogue = cat
        return cat
    }

    fun showInControlCentre(on: Boolean) {
        show = on
        store.show = on
        if (!on) {
            snapshotJob?.cancel()
            disconnect()
        }
    }

    /** Adds or removes a tile; false (and nothing changes) when Control Centre is full. */
    fun toggleTile(id: String): Boolean {
        val next = if (id in tiles) tiles - id else {
            if (tiles.size >= HaDefaults.MaxTiles) return false
            tiles + id
        }
        saveTiles(next)
        refollow()
        return true
    }

    fun toggleCamera(id: String): Boolean {
        val next = if (id in cameras) cameras - id else {
            if (cameras.size >= HaDefaults.MaxCameras) return false
            cameras + id
        }
        saveCameras(next)
        snapshots = snapshots.filterKeys { it in next }
        refollow()
        return true
    }

    private fun saveTiles(ids: List<String>) {
        tiles = ids
        store.tiles = ids
    }

    private fun saveCameras(ids: List<String>) {
        cameras = ids
        store.cameras = ids
    }

    private fun refollow() {
        val c = conn ?: return
        if (!c.connected) return
        scope.launch { runCatching { follow(c, (tiles + cameras).distinct()) } }
    }

    fun signOut() {
        val c = conn
        val creds = c?.credentials
        val b = base
        disconnect()
        conn = null
        store.signOut()
        status = Status.SignedOut
        problem = null
        name = ""
        base = ""
        show = true
        tiles = emptyList()
        cameras = emptyList()
        states = emptyMap()
        snapshots = emptyMap()
        catalogue = null
        if (creds != null) scope.launch(Dispatchers.IO) { HaAuth.revoke(b, creds) }
    }

    // ------------------------------------------------------------------ finding and signing in

    /** Looks for Home Assistant until [stopDiscovery] is given what this returned. */
    fun startDiscovery(): Any? {
        if (!::ctx.isInitialized) return null
        discovery?.stop()
        discovered = emptyList()
        return HaDiscovery(ctx) { discovered = it }.also {
            discovery = it
            it.start()
        }
    }

    fun stopDiscovery(handle: Any?) {
        if (handle == null || discovery !== handle) return
        discovery?.stop()
        discovery = null
    }

    /**
     * Shows the QR code for signing in to [server] (or to an address typed on the phone), until
     * [stopPairing] is given what this returned. Null when the TV has no network address to offer.
     */
    fun startPairing(server: HaServer?): Any? {
        if (!::ctx.isInitialized) return null
        stopPairing()
        val ip = lanAddress() ?: return null
        val s = HaPairServer(ip, server?.base, object : HaPairServer.Listener {
            override fun onPhoneOpened() {
                scope.launch { pairing = pairing?.copy(phoneOpened = true) }
            }
            override fun onSignedIn(base: String, credentials: HaCredentials, name: String?) {
                scope.launch { finishSignIn(base, credentials, name ?: server?.name) }
            }
        })
        return try {
            s.start()
            pairServer = s
            pairing = Pairing(server, s.url, HaQr.image(s.url))
            // Nobody needs the page for long; it closes by itself.
            scope.launch {
                delay(15 * 60_000L)
                if (pairServer === s) stopPairing()
            }
            s
        } catch (e: Exception) {
            Log.w(Tag, "Sign-in page couldn't start: $e")
            s.stop()
            null
        }
    }

    fun stopPairing(handle: Any?) {
        if (handle != null && pairServer === handle) stopPairing()
    }

    private fun stopPairing() {
        pairServer?.stop()
        pairServer = null
        pairing = null
    }

    private fun finishSignIn(newBase: String, creds: HaCredentials, newName: String?) {
        stopPairing()
        val old = conn
        disconnect()
        snapshotJob?.cancel()
        brightnessJob?.cancel()
        adjusting = null
        // Signed in again: the old sign-in goes from Home Assistant's list too.
        val oldCreds = old?.credentials
        if (oldCreds is HaCredentials.Login && (creds !is HaCredentials.Login || creds.refreshToken != oldCreds.refreshToken)) {
            val oldBase = old?.base ?: base
            scope.launch(Dispatchers.IO) { HaAuth.revoke(oldBase, oldCreds) }
        }
        store.base = newBase
        store.name = newName.orEmpty()
        store.credentials = creds
        // A different Home Assistant: start again with its own picks.
        if (newBase != base) {
            store.tiles = null
            store.cameras = null
            tiles = emptyList()
            cameras = emptyList()
            states = emptyMap()
            synchronized(live) { live.clear() }
            snapshots = emptyMap()
            catalogue = null
        }
        base = newBase
        name = newName.orEmpty()
        show = store.show
        conn = newConnection(newBase, creds)
        status = Status.Connecting
        problem = null
        subscription = null
        subscribedTo = emptyList()
        liveJob = null
        scope.launch {
            try {
                val c = conn ?: return@launch
                c.connect()
                status = Status.Connected
                chooseDefaults(c)
                if (ccOpen) goLive()
            } catch (e: HaAuthException) {
                if (e.invalid) signInAgain() else fail(e)
            } catch (e: Exception) {
                fail(e)
            }
        }
        onBanner?.invoke("Smart Home", I18n.f("Connected to %s. Your lights and cameras are in Control Centre.", name.ifEmpty { "Home Assistant" }))
        onSignedIn?.invoke()
    }

    /** Debug builds (CI screenshots): signed in to [base] with a long-lived token straight away. */
    fun debugSignIn(base: String, token: String) {
        if (!com.prismtv.launcher.BuildConfig.DEBUG || !::ctx.isInitialized || signedIn && this.base == base) return
        scope.launch {
            val name = withContext(Dispatchers.IO) { HaAuth.locationName(base, token) }
            finishSignIn(base, HaCredentials.LongLived(token), name)
        }
    }

    /** The TV's own address on the network (what the phone opens). */
    private fun lanAddress(): Inet4Address? {
        runCatching {
            val cm = ctx.getSystemService(ConnectivityManager::class.java)
            val lp = cm?.getLinkProperties(cm.activeNetwork)
            lp?.linkAddresses?.map { it.address }?.filterIsInstance<Inet4Address>()?.firstOrNull { !it.isLoopbackAddress && !it.isLinkLocalAddress }
        }.getOrNull()?.let { return it }
        return runCatching {
            NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .firstOrNull { it.isSiteLocalAddress }
        }.getOrNull()
    }

    /** `dumpsys activity com.prismtv.launcher/.MainActivity home`: what Smart Home is doing. */
    fun report(): List<String> {
        if (!::ctx.isInitialized) return listOf("not started")
        val c = conn
        return listOf(
            "status $status${problem?.let { " ($it)" } ?: ""}, Home Assistant ${c?.version?.ifEmpty { "?" } ?: "-"} at ${base.ifEmpty { "-" }}",
            "signed in with ${when (c?.credentials) { is HaCredentials.Login -> "Home Assistant sign-in"; is HaCredentials.LongLived -> "long-lived token"; null -> "nothing" }}, show $show, websocket ${if (c?.connected == true) "open" else "closed"}",
            "tiles $tiles",
            "cameras $cameras (pictures ${snapshots.keys})",
            "states " + states.values.joinToString { "${it.id}=${it.state}${it.brightnessPct?.let { b -> " $b%" } ?: ""}" },
            "pairing ${pairing?.url ?: "-"}, discovered ${discovered.joinToString { "${it.name} ${it.base}" }}",
        )
    }
}
