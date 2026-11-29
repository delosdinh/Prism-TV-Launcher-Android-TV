package com.prismtv.launcher.home

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class HaCommandException(val code: String, message: String) : IOException(message)

/**
 * One signed-in Home Assistant: its access tokens (refreshed as they run out), its REST API and one
 * WebSocket connection for states, services and camera streams. [onCredentials] hears about new tokens
 * so they can be kept; [onClosed] hears when the WebSocket drops (not when it's [close]d).
 */
class HaConnection(
    val base: String,
    credentials: HaCredentials,
    private val onCredentials: (HaCredentials) -> Unit = {},
    private val onClosed: (Throwable?) -> Unit = {},
) {
    @Volatile var credentials: HaCredentials = credentials
        private set
    private val tokenLock = Mutex()
    private val connectLock = Mutex()
    @Volatile private var socket: HaWebSocket? = null
    @Volatile private var authOk = false
    private val nextId = AtomicInteger(1)
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<JSONObject>>()
    private val subscriptions = ConcurrentHashMap<Int, (JSONObject) -> Unit>()
    /** Home Assistant's version, from its WebSocket greeting. */
    @Volatile var version: String = ""
        private set

    val connected: Boolean get() = socket != null && authOk

    /** A current access token, refreshing it first if it's (nearly) out of date. */
    suspend fun accessToken(forceRefresh: Boolean = false): String = tokenLock.withLock {
        when (val c = credentials) {
            is HaCredentials.LongLived -> c.token
            is HaCredentials.Login -> {
                if (!forceRefresh && c.accessToken.isNotEmpty() && c.expiresAt - System.currentTimeMillis() > 60_000) c.accessToken
                else {
                    val fresh = withContext(Dispatchers.IO) { HaAuth.refresh(base, c) }
                    credentials = fresh
                    onCredentials(fresh)
                    fresh.accessToken
                }
            }
        }
    }

    /** A REST call with the access token; a token Home Assistant no longer takes is refreshed once. */
    suspend fun rest(method: String, path: String, json: JSONObject? = null, timeoutMs: Int = 10_000): HaResponse {
        var r = withContext(Dispatchers.IO) { HaAuth.request(method, base + path, bearer = accessToken(), json = json, timeoutMs = timeoutMs) }
        if (r.code == 401 && credentials is HaCredentials.Login) {
            val token = accessToken(forceRefresh = true)
            r = withContext(Dispatchers.IO) { HaAuth.request(method, base + path, bearer = token, json = json, timeoutMs = timeoutMs) }
        }
        return r
    }

    /** Opens the WebSocket and signs in on it, unless that's already done. */
    suspend fun connect() = connectLock.withLock {
        if (connected) return@withLock
        try {
            open(accessToken())
        } catch (e: HaAuthException) {
            // An access token that ran out a moment ago: once more with a fresh one.
            if (credentials !is HaCredentials.Login) throw e
            open(accessToken(forceRefresh = true))
        }
    }

    private suspend fun open(token: String) {
        close()
        val ready = CompletableDeferred<Unit>()
        lateinit var ws: HaWebSocket
        ws = HaWebSocket(HaAuth.websocketUrl(base), object : HaWebSocket.Listener {
            override fun onText(text: String) = onMessage(text, token, ready) { ws.send(it) }
            override fun onClosed(error: Throwable?) = closed(ws, error, ready)
        })
        try {
            withContext(Dispatchers.IO) { ws.connect() }
        } catch (e: Throwable) {
            ws.close() // connected just as the wait was cancelled
            throw e
        }
        socket = ws
        try {
            withTimeout(15_000) { ready.await() }
        } catch (e: Throwable) {
            if (socket === ws) socket = null
            ws.close()
            throw e
        }
    }

    private fun onMessage(text: String, token: String, ready: CompletableDeferred<Unit>, send: (String) -> Unit) {
        val o = runCatching { JSONObject(text) }.getOrNull() ?: return
        when (o.optString("type")) {
            "auth_required" -> {
                version = o.optString("ha_version")
                runCatching { send(JSONObject().put("type", "auth").put("access_token", token).toString()) }
                    .onFailure { ready.completeExceptionally(it) }
            }
            "auth_ok" -> {
                version = o.optString("ha_version", version)
                authOk = true
                ready.complete(Unit)
            }
            "auth_invalid" -> ready.completeExceptionally(
                HaAuthException(o.optString("message").ifBlank { "Home Assistant refused the sign-in." }, invalid = true)
            )
            "result" -> pending.remove(o.optInt("id"))?.complete(o)
            // One odd event mustn't end the connection (an exception here would end the reader thread).
            "event" -> o.optJSONObject("event")?.let { e -> runCatching { subscriptions[o.optInt("id")]?.invoke(e) } }
            "pong" -> pending.remove(o.optInt("id"))?.complete(o)
        }
    }

    private fun closed(ws: HaWebSocket, error: Throwable?, ready: CompletableDeferred<Unit>) {
        if (!ready.isCompleted) ready.completeExceptionally(error ?: IOException("Home Assistant closed the connection"))
        // Closed on purpose ([close]), or not yet (or no longer) the open one: nothing else to tell.
        if (socket !== ws) return
        socket = null
        authOk = false
        failAll(error ?: IOException("Home Assistant closed the connection"))
        onClosed(error)
    }

    private fun failAll(e: Throwable) {
        pending.values.forEach { it.completeExceptionally(e) }
        pending.clear()
        subscriptions.clear()
    }

    /** Sends a command and waits for its result (`result` on success; [HaCommandException] otherwise). */
    suspend fun command(msg: JSONObject, timeoutMs: Long = 15_000): JSONObject {
        connect()
        val id = nextId.getAndIncrement()
        val reply = CompletableDeferred<JSONObject>()
        pending[id] = reply
        try {
            val ws = socket ?: throw IOException("Not connected")
            withContext(Dispatchers.IO) { ws.send(msg.put("id", id).toString()) }
            val r = withTimeout(timeoutMs) { reply.await() }
            if (!r.optBoolean("success", true)) {
                val err = r.optJSONObject("error")
                throw HaCommandException(err?.optString("code").orEmpty(), err?.optString("message").orEmpty().ifBlank { "Home Assistant couldn't do that." })
            }
            return r
        } finally {
            pending.remove(id)
        }
    }

    /** Subscribes (subscribe_entities, subscribe_events…); [onEvent] runs on the reader thread. Returns the id. */
    suspend fun subscribe(msg: JSONObject, onEvent: (JSONObject) -> Unit): Int {
        connect()
        val id = nextId.getAndIncrement()
        subscriptions[id] = onEvent
        val reply = CompletableDeferred<JSONObject>()
        pending[id] = reply
        try {
            val ws = socket ?: throw IOException("Not connected")
            withContext(Dispatchers.IO) { ws.send(msg.put("id", id).toString()) }
            val r = withTimeout(15_000) { reply.await() }
            if (!r.optBoolean("success", true)) {
                subscriptions.remove(id)
                val err = r.optJSONObject("error")
                throw HaCommandException(err?.optString("code").orEmpty(), err?.optString("message").orEmpty())
            }
            return id
        } catch (e: Throwable) {
            subscriptions.remove(id)
            throw e
        } finally {
            pending.remove(id)
        }
    }

    suspend fun unsubscribe(id: Int) {
        if (subscriptions.remove(id) == null || !connected) return
        runCatching { command(JSONObject().put("type", "unsubscribe_events").put("subscription", id), 5_000) }
    }

    /** Calls a service, e.g. light.toggle on one entity. */
    suspend fun callService(domain: String, service: String, entityId: String, data: JSONObject? = null) {
        val msg = JSONObject()
            .put("type", "call_service")
            .put("domain", domain)
            .put("service", service)
            .put("target", JSONObject().put("entity_id", entityId))
        if (data != null) msg.put("service_data", data)
        command(msg)
    }

    /** Closes the WebSocket on purpose: waiting commands fail, and [onClosed] isn't called. */
    fun close() {
        val ws = socket
        socket = null
        authOk = false
        ws?.close()
        failAll(IOException("Connection closed"))
    }
}
