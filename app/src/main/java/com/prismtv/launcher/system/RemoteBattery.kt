package com.prismtv.launcher.system

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.input.InputManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import kotlin.math.roundToInt

/**
 * The remote's battery, for Control Centre's Bluetooth tile and a banner when it runs low.
 *
 * Android has no public "battery of this Bluetooth device" call for apps, and many TVs never learn it
 * themselves (measured 2026-11-27: neither the SHIELD, Android 11, nor the Ugoos AM9, Android 14, knows
 * its remote's level). So Prism TV asks in turn, cheapest first, and remembers the answer:
 *  1. Android 11 and older: [BluetoothDevice]'s own last-known level (a hidden call those versions allow).
 *  2. Android 12+: the input driver's battery ([InputDevice.getBatteryState]), for remotes that report one.
 *  3. Android's Bluetooth battery broadcast, kept when it arrives (TVs whose Bluetooth reads the remote).
 *  4. The remote's own Battery Service: a Bluetooth LE remote (HID over GATT, which most are) carries the
 *     standard Battery Level (0x180F / 0x2A19). Prism TV joins the remote's existing connection for a
 *     moment, reads one byte and leaves; the remote stays connected to the TV throughout.
 * A remote that reports nothing (infrared, most 2.4 GHz dongles) simply shows no level.
 *
 * Reads happen only while a remote is connected (it's an input device), at most every few minutes, and
 * never start a connection to a remote that's asleep. Needs Bluetooth access: on Android 12+ that's the
 * Nearby Devices permission (BLUETOOTH_CONNECT), asked for only when you turn this on; older Androids
 * grant it at install. No scanning, so no location permission.
 */
object RemoteBattery {
    private const val Tag = "PrismBattery"
    private val BatteryService: UUID = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")
    private val BatteryLevel: UUID = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")
    /** Hidden but sent to every app with Bluetooth access (BluetoothDevice.ACTION_BATTERY_LEVEL_CHANGED). */
    private const val ActionLevelChanged = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
    private const val ExtraLevel = "android.bluetooth.device.extra.BATTERY_LEVEL"

    /** How long a level counts as current, so opening Control Centre doesn't read it every time. */
    const val FreshMs = 10L * 60_000
    /** A level older than this isn't shown (the remote was probably put away or changed). */
    private const val ShowForMs = 7L * 24 * 60 * 60_000
    /** A remote without a Battery Service is asked again after this long (or when Prism restarts). */
    private const val NoServiceRetryMs = 24L * 60 * 60_000
    private const val GattTimeoutMs = 8_000L

    /** A remote (or other Bluetooth input device) and its last known charge. */
    data class Reading(
        val name: String,
        val address: String,
        /** 0–100. */
        val percent: Int,
        /** Where it came from: android, input, broadcast or gatt. */
        val source: String,
        /** Wall-clock time of the reading. */
        val at: Long,
        /** Connected now (an input device). */
        val connected: Boolean,
    )

    /** What's known, connected remotes first. */
    private val _readings = MutableStateFlow<List<Reading>>(emptyList())
    val readings: StateFlow<List<Reading>> = _readings

    /** Connected remotes that were asked and don't report a level (by name), for Control Centre's caption. */
    private val _silent = MutableStateFlow<List<String>>(emptyList())
    val silent: StateFlow<List<String>> = _silent

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val gattLock = Mutex()
    private var app: Context? = null
    private var started = false
    /** Remote Battery is on (Settings › Remote Buttons); off, nothing is read. */
    @Volatile private var enabled = false
    /** address → elapsedRealtime of the last time Prism asked it (any source). */
    private val lastAsked = HashMap<String, Long>()
    /** address → elapsedRealtime it was found to have no Battery Service. */
    private val noService = HashMap<String, Long>()
    /** Diagnostics for `dumpsys activity com.prismtv.launcher/.MainActivity remote`. */
    private val log = ArrayDeque<String>()

    /** At or under this a remote counts as low (Control Centre colours it, and a banner says so). */
    const val LowPercent = 20
    const val VeryLowPercent = 10

    /**
     * The low-battery warning a level calls for: [LowPercent] or [VeryLowPercent], or null when none is
     * due. [warnedStep] is the warning already given for this remote (101: none), so each shows once.
     */
    fun warningDue(percent: Int, warnedStep: Int): Int? {
        val step = when {
            percent <= VeryLowPercent -> VeryLowPercent
            percent <= LowPercent -> LowPercent
            else -> return null
        }
        return if (warnedStep <= step) null else step
    }

    /** New batteries (or a charge): earlier warnings are forgotten, so the next drop warns again. */
    fun rearms(percent: Int): Boolean = percent >= 50

    /** The permission Bluetooth access needs on this Android. */
    val permission: String
        get() = if (Build.VERSION.SDK_INT >= 31) android.Manifest.permission.BLUETOOTH_CONNECT else android.Manifest.permission.BLUETOOTH

    /** Android asks you for it (12+); older Androids grant it at install. */
    val needsAsking: Boolean get() = Build.VERSION.SDK_INT >= 31

    fun allowed(ctx: Context): Boolean =
        ContextCompat.checkSelfPermission(ctx, permission) == PackageManager.PERMISSION_GRANTED

    fun hasBluetooth(ctx: Context): Boolean =
        ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH)

    /** Starts listening (once per process) and reads what's connected. Main thread. */
    fun start(ctx: Context) {
        val c = ctx.applicationContext
        app = c
        enabled = true
        if (!started) {
            started = true
            loadSaved(c)
            runCatching {
                ContextCompat.registerReceiver(c, levelReceiver, IntentFilter(ActionLevelChanged), ContextCompat.RECEIVER_EXPORTED)
            }.onFailure { note("broadcast: not registered (${it.javaClass.simpleName})") }
            runCatching {
                (c.getSystemService(Context.INPUT_SERVICE) as InputManager).registerInputDeviceListener(inputListener, main)
            }
            // The first read waits until Home has settled after Prism TV starts.
            publishSoon(c)
            main.postDelayed({ refresh(c, "start") }, 8_000)
            return
        }
        refresh(c, "start")
    }

    /** Remote Battery turned off: no more reads, and nothing shown. */
    fun stop() {
        enabled = false
        _readings.value = emptyList()
        _silent.value = emptyList()
    }

    private fun publishSoon(c: Context) {
        scope.launch { publish(c) }
    }

    /**
     * Reads connected remotes whose level is older than [maxAgeMs] (0: read now). Cheap when nothing's
     * due. Any thread.
     */
    fun refresh(ctx: Context, reason: String, maxAgeMs: Long = FreshMs) {
        val c = ctx.applicationContext
        scope.launch { refreshNow(c, reason, maxAgeMs) }
    }

    @SuppressLint("MissingPermission")
    private suspend fun refreshNow(ctx: Context, reason: String, maxAgeMs: Long) {
        if (!enabled) return
        if (!allowed(ctx)) {
            publish(ctx)
            return
        }
        val adapter = adapter(ctx)
        if (adapter == null || !runCatching { adapter.isEnabled }.getOrDefault(false)) {
            publish(ctx)
            return
        }
        val remotes = connectedRemotes(ctx, adapter)
        for ((device, inputs) in remotes) {
            val address = device.address ?: continue
            val now = SystemClock.elapsedRealtime()
            val asked = synchronized(lastAsked) { lastAsked[address] }
            if (asked != null && now - asked < maxAgeMs) continue
            synchronized(lastAsked) { lastAsked[address] = now }
            val name = runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: inputs.first().name
            readOne(ctx, device, address, name, inputs, reason)
        }
        publish(ctx)
    }

    @SuppressLint("MissingPermission")
    private suspend fun readOne(ctx: Context, device: BluetoothDevice, address: String, name: String, inputs: List<InputDevice>, reason: String) {
        // 1. Android 11 and older keep a level for devices whose Bluetooth reports one (hidden, allowed there).
        if (Build.VERSION.SDK_INT <= 30) {
            val level = runCatching { device.javaClass.getMethod("getBatteryLevel").invoke(device) as Int }.getOrNull()
            if (level != null && level in 0..100) {
                save(ctx, address, name, level, "android")
                note("$name: $level% from Android ($reason)")
                return
            }
        }
        // 2. The input driver's battery (Android 12+).
        if (Build.VERSION.SDK_INT >= 31) {
            for (input in inputs) {
                val st = runCatching { input.batteryState }.getOrNull() ?: continue
                if (!st.isPresent) continue
                val cap = st.capacity
                if (!cap.isNaN() && cap in 0f..1f) {
                    val level = (cap * 100f).roundToInt()
                    save(ctx, address, name, level, "input")
                    note("$name: $level% from its input driver ($reason)")
                    return
                }
            }
        }
        // 3. A broadcast already told us recently: nothing more to do.
        val known = savedFor(ctx, address)
        if (known != null && known.source == "broadcast" && System.currentTimeMillis() - known.at < FreshMs) return
        // 4. The remote's own Battery Service, over its existing Bluetooth LE connection.
        val type = runCatching { device.type }.getOrDefault(BluetoothDevice.DEVICE_TYPE_UNKNOWN)
        if (type != BluetoothDevice.DEVICE_TYPE_LE && type != BluetoothDevice.DEVICE_TYPE_DUAL) {
            note("$name: no level (Bluetooth Classic, type $type)")
            markSilent(name, true)
            return
        }
        val since = synchronized(noService) { noService[address] }
        if (since != null && SystemClock.elapsedRealtime() - since < NoServiceRetryMs) {
            markSilent(name, true)
            return
        }
        val started = SystemClock.elapsedRealtime()
        when (val r = gattRead(ctx, device)) {
            is Gatt.Level -> {
                save(ctx, address, name, r.percent, "gatt")
                note("$name: ${r.percent}% from its Battery Service in ${SystemClock.elapsedRealtime() - started} ms ($reason)")
            }
            is Gatt.NoService -> {
                synchronized(noService) { noService[address] = SystemClock.elapsedRealtime() }
                markSilent(name, true)
                note("$name: no Battery Service (services: ${r.services}) in ${SystemClock.elapsedRealtime() - started} ms")
            }
            is Gatt.Failed -> {
                // Try again next time (a failure isn't an answer), but not straight away.
                note("$name: battery read failed: ${r.why} after ${SystemClock.elapsedRealtime() - started} ms ($reason)")
            }
        }
    }

    private sealed class Gatt {
        data class Level(val percent: Int) : Gatt()
        data class NoService(val services: String) : Gatt()
        data class Failed(val why: String) : Gatt()
    }

    /**
     * Joins the remote's existing LE connection as one more GATT client, reads Battery Level and closes.
     * Closing only removes Prism TV's client; the TV's own HID connection (and any other app's) stays, so
     * the remote never disconnects. One read at a time.
     */
    @SuppressLint("MissingPermission")
    private suspend fun gattRead(ctx: Context, device: BluetoothDevice): Gatt = gattLock.withLock {
        val done = CompletableDeferred<Gatt>()
        var gatt: BluetoothGatt? = null
        val cb = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                when (newState) {
                    BluetoothProfile.STATE_CONNECTED ->
                        if (!runCatching { g.discoverServices() }.getOrDefault(false)) done.complete(Gatt.Failed("discovery refused"))
                    BluetoothProfile.STATE_DISCONNECTED -> done.complete(Gatt.Failed("disconnected (status $status)"))
                }
            }

            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    done.complete(Gatt.Failed("discovery status $status"))
                    return
                }
                val ch = g.getService(BatteryService)?.getCharacteristic(BatteryLevel)
                if (ch == null) {
                    done.complete(Gatt.NoService(g.services.joinToString(",") { shortUuid(it.uuid) }))
                    return
                }
                if (!runCatching { g.readCharacteristic(ch) }.getOrDefault(false)) done.complete(Gatt.Failed("read refused"))
            }

            @Deprecated("Android 12 and older")
            override fun onCharacteristicRead(g: BluetoothGatt, ch: BluetoothGattCharacteristic, status: Int) {
                @Suppress("DEPRECATION")
                finish(ch.value, status)
            }

            override fun onCharacteristicRead(g: BluetoothGatt, ch: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
                finish(value, status)
            }

            private fun finish(value: ByteArray?, status: Int) {
                val level = value?.firstOrNull()?.toInt()?.and(0xFF)
                done.complete(
                    when {
                        status != BluetoothGatt.GATT_SUCCESS -> Gatt.Failed("read status $status")
                        level == null || level > 100 -> Gatt.Failed("value ${value?.joinToString { it.toString() }}")
                        else -> Gatt.Level(level)
                    }
                )
            }
        }
        try {
            gatt = runCatching { device.connectGatt(ctx, false, cb, BluetoothDevice.TRANSPORT_LE) }
                .onFailure { done.complete(Gatt.Failed("connectGatt: ${it.javaClass.simpleName}")) }
                .getOrNull()
            if (gatt == null && !done.isCompleted) done.complete(Gatt.Failed("connectGatt returned null"))
            withTimeoutOrNull(GattTimeoutMs) { done.await() } ?: Gatt.Failed("timed out")
        } finally {
            // close() alone: it ends only Prism TV's client. (disconnect() first would do the same here.)
            runCatching { gatt?.close() }
        }
    }

    private fun shortUuid(u: UUID): String {
        val s = u.toString()
        return if (s.endsWith("-0000-1000-8000-00805f9b34fb")) s.substring(4, 8) else s
    }

    /**
     * Bonded Bluetooth devices that are connected as input devices now (a remote's input device has its
     * Bluetooth name, sometimes with " Keyboard" / " Mouse" after it).
     */
    @SuppressLint("MissingPermission")
    private fun connectedRemotes(ctx: Context, adapter: BluetoothAdapter): List<Pair<BluetoothDevice, List<InputDevice>>> {
        val inputs = InputDevice.getDeviceIds().toList().mapNotNull { InputDevice.getDevice(it) }
            .filter { !it.isVirtual && (Build.VERSION.SDK_INT < 29 || it.isExternal) }
        if (inputs.isEmpty()) return emptyList()
        val bonded = runCatching { adapter.bondedDevices?.toList() }.getOrNull().orEmpty()
        return bonded.mapNotNull { d ->
            val name = runCatching { d.name }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val mine = inputs.filter { val n = it.name.trim(); n == name || n.startsWith("$name ") }
            if (mine.isEmpty()) null else d to mine
        }
    }

    private fun adapter(ctx: Context): BluetoothAdapter? =
        runCatching { (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter }.getOrNull()

    private val levelReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != ActionLevelChanged) return
            val level = intent.getIntExtra(ExtraLevel, -1)
            @Suppress("DEPRECATION")
            val device = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
            if (level !in 0..100) return
            val c = context.applicationContext
            scope.launch {
                if (!enabled) return@launch
                // Remotes only (headphones report their battery this way too).
                val a = adapter(c) ?: return@launch
                if (runCatching { connectedRemotes(c, a) }.getOrNull().orEmpty().none { it.first.address == device.address }) return@launch
                val name = runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: device.address
                save(c, device.address, name, level, "broadcast")
                note("$name: $level% from Android's Bluetooth broadcast")
                publish(c)
            }
        }
    }

    private val inputListener = object : InputManager.InputDeviceListener {
        // A remote connecting (it woke up, or was just paired): read it once its connection settles.
        override fun onInputDeviceAdded(deviceId: Int) {
            val c = app ?: return
            main.postDelayed({ refresh(c, "connected") }, 4_000)
        }

        override fun onInputDeviceRemoved(deviceId: Int) {
            val c = app ?: return
            scope.launch { publish(c) }
        }

        override fun onInputDeviceChanged(deviceId: Int) = Unit
    }

    // ------------------------------------------------------------------ saved levels

    private fun sp(ctx: Context) = ctx.getSharedPreferences("prism_battery", Context.MODE_PRIVATE)

    private fun loadSaved(ctx: Context) {
        // Nothing to warm up: [publish] reads the saved levels each time. Old entries go.
        val sp = sp(ctx)
        val now = System.currentTimeMillis()
        val stale = sp.all.keys.filter { k -> savedFor(ctx, k)?.let { now - it.at > 30L * 24 * 60 * 60_000 } ?: true }
        if (stale.isNotEmpty()) sp.edit().apply { stale.forEach { remove(it) } }.apply()
    }

    private fun savedFor(ctx: Context, address: String): Reading? {
        val s = sp(ctx).getString(address, null) ?: return null
        val parts = s.split('|', limit = 4)
        if (parts.size < 4) return null
        val percent = parts[0].toIntOrNull() ?: return null
        val at = parts[1].toLongOrNull() ?: return null
        return Reading(parts[3], address, percent, parts[2], at, connected = false)
    }

    private fun save(ctx: Context, address: String, name: String, percent: Int, source: String) {
        sp(ctx).edit().putString(address, "$percent|${System.currentTimeMillis()}|$source|${name.replace('|', ' ')}").apply()
        markSilent(name, false)
    }

    private fun markSilent(name: String, silent: Boolean) {
        _silent.update { now -> if (silent) (now + name).distinct() else now - name }
    }

    /** Publishes the saved levels of bonded remotes, connected ones first. */
    @SuppressLint("MissingPermission")
    private fun publish(ctx: Context) {
        if (!enabled || !allowed(ctx)) {
            _readings.value = emptyList()
            _silent.value = emptyList()
            return
        }
        val adapter = adapter(ctx)
        val connected = adapter?.let { a -> runCatching { connectedRemotes(ctx, a) }.getOrNull() }.orEmpty()
            .mapNotNull { it.first.address }.toSet()
        val now = System.currentTimeMillis()
        val list = sp(ctx).all.keys.mapNotNull { savedFor(ctx, it) }
            .filter { now - it.at < ShowForMs }
            .map { it.copy(connected = it.address in connected) }
            .sortedWith(compareByDescending<Reading> { it.connected }.thenByDescending { it.at })
        _readings.value = list
    }

    private fun note(line: String) {
        Log.i(Tag, line)
        synchronized(log) {
            log.addLast("${java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())} $line")
            while (log.size > 40) log.removeFirst()
        }
    }

    /** `dumpsys activity com.prismtv.launcher/.MainActivity remote [read]`: what Prism TV knows, and how it found out. */
    @SuppressLint("MissingPermission")
    fun report(ctx: Context, readNow: Boolean): List<String> {
        val out = mutableListOf<String>()
        if (readNow) {
            synchronized(lastAsked) { lastAsked.clear() }
            synchronized(noService) { noService.clear() }
            refresh(ctx, "dumpsys", 0)
            out += "Reading now; run again in a few seconds for the result."
        }
        out += "Android ${Build.VERSION.SDK_INT}, Bluetooth ${if (hasBluetooth(ctx)) "yes" else "no"}, access ${if (allowed(ctx)) "allowed" else "not allowed"} ($permission)"
        val adapter = adapter(ctx)
        if (adapter != null && allowed(ctx)) {
            val remotes = runCatching { connectedRemotes(ctx, adapter) }.getOrElse { out += "remotes: ${it.javaClass.simpleName}"; emptyList() }
            remotes.forEach { (d, inputs) ->
                out += "connected: ${runCatching { d.name }.getOrNull()} ${d.address} type ${runCatching { d.type }.getOrNull()} inputs ${inputs.joinToString { "${it.id}:${it.name}" }}"
            }
            if (remotes.isEmpty()) out += "connected: no Bluetooth remote matched an input device"
        }
        _readings.value.forEach { r ->
            val ago = (System.currentTimeMillis() - r.at) / 1000
            out += "level: ${r.name} ${r.percent}% from ${r.source}, ${ago}s ago${if (r.connected) ", connected" else ""}"
        }
        if (_silent.value.isNotEmpty()) out += "no level: ${_silent.value.joinToString()}"
        synchronized(log) { log.forEach { out += "log: $it" } }
        return out
    }
}
