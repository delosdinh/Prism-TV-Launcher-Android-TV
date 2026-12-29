package com.prismtv.launcher.home

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import com.prismtv.launcher.R
import com.prismtv.launcher.i18n.I18n
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * A Home Assistant camera full screen, from Control Centre. Cameras that stream play live video
 * (Home Assistant's HLS stream); others show their motion-JPEG feed, or a fresh picture every couple
 * of seconds. Left and Right go through the cameras in Control Centre; Back (or OK) closes.
 */
class CameraActivity : ComponentActivity() {
    private lateinit var root: FrameLayout
    private lateinit var surface: SurfaceView
    private lateinit var picture: ImageView
    private lateinit var caption: LinearLayout
    private lateinit var title: TextView
    private lateinit var detail: TextView
    private var player: ExoPlayer? = null
    private var feed: Job? = null
    /** The motion-JPEG feed being read, so leaving the camera ends it at once, not at its next picture. */
    @Volatile private var stream: HttpURLConnection? = null
    private var captionJob: Job? = null
    private var ids: List<String> = emptyList()
    private var index = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        ids = intent.getStringArrayExtra(EXTRA_IDS)?.toList().orEmpty()
        index = intent.getIntExtra(EXTRA_INDEX, 0).coerceIn(0, (ids.size - 1).coerceAtLeast(0))
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        surface = SurfaceView(this)
        root.addView(surface, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        picture = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        root.addView(picture, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        val inter = runCatching { ResourcesCompat.getFont(this, R.font.inter_semibold) }.getOrNull() ?: Typeface.DEFAULT_BOLD
        val interRegular = runCatching { ResourcesCompat.getFont(this, R.font.inter_regular) }.getOrNull() ?: Typeface.DEFAULT
        title = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 26f)
            typeface = inter
            setShadowLayer(8f, 0f, 1f, 0x99000000.toInt())
        }
        detail = TextView(this).apply {
            setTextColor(0xD9FFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
            typeface = interRegular
            setShadowLayer(6f, 0f, 1f, 0x99000000.toInt())
        }
        caption = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dp(28)
            setPadding(pad, dp(22), pad, dp(40))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x99000000.toInt(), 0x00000000))
            addView(title)
            addView(detail)
        }
        root.addView(caption, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        setContentView(root)
        if (ids.isEmpty()) finish()
    }

    override fun onStart() {
        super.onStart()
        show(index)
    }

    override fun onStop() {
        stopFeed()
        super.onStop()
        if (!isChangingConfigurations) finish()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun show(i: Int) {
        index = i
        stopFeed()
        val id = ids.getOrNull(i) ?: return
        val e = SmartHome.states[id]
        title.text = e?.name ?: HaEntity.prettyId(id)
        status(I18n.tr("Connecting…"), keep = true)
        picture.setImageDrawable(null)
        val c = SmartHome.connection()
        if (c == null) {
            status(I18n.tr("Sign in to Home Assistant in Settings › Smart Home."), keep = true)
            return
        }
        feed = lifecycleScope.launch {
            // Video first, where the camera streams; then motion JPEG; then pictures.
            // (A camera left with the arrows stops here, so nothing it says lands on the next one.)
            if (e == null || e.canStream) {
                val url = try {
                    c.command(JSONObject().put("type", "camera/stream").put("entity_id", id).put("format", "hls"), 20_000)
                        .getJSONObject("result").getString("url")
                } catch (x: CancellationException) {
                    throw x
                } catch (x: Exception) {
                    Log.i(Tag, "No stream for $id: $x")
                    null
                }
                if (url != null && play(c.base + url)) return@launch
            }
            ensureActive()
            if (mjpeg(c, id)) return@launch
            ensureActive()
            pictures(c, id)
        }
    }

    /** Plays Home Assistant's HLS stream; false if it can't start (the caller falls back to pictures). */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private suspend fun play(url: String): Boolean {
        val result = kotlinx.coroutines.CompletableDeferred<Boolean>()
        val p = ExoPlayer.Builder(this).build()
        player = p
        p.setVideoSurfaceView(surface)
        p.volume = 0f
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) {
                    picture.setImageDrawable(null)
                    picture.visibility = View.GONE
                    status(liveText())
                    result.complete(true)
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                Log.i(Tag, "Stream stopped: ${error.errorCodeName}")
                if (!result.isCompleted) result.complete(false)
                else status(streamStopped, keep = true)
            }
            override fun onVideoSizeChanged(videoSize: VideoSize) = fit(videoSize)
        })
        val source = HlsMediaSource.Factory(DefaultHttpDataSource.Factory().setUserAgent("PrismTV"))
            .createMediaSource(MediaItem.fromUri(url))
        p.setMediaSource(source)
        p.playWhenReady = true
        p.prepare()
        val ok = kotlinx.coroutines.withTimeoutOrNull(20_000) { result.await() } ?: false
        if (!ok) {
            p.release()
            if (player === p) player = null
        }
        return ok
    }

    /** Keeps the camera's own shape, letterboxed on the TV. */
    private fun fit(v: VideoSize) {
        if (v.width <= 0 || v.height <= 0) return
        val w = root.width.takeIf { it > 0 } ?: return
        val h = root.height.takeIf { it > 0 } ?: return
        val aspect = v.width * v.pixelWidthHeightRatio / v.height
        val (sw, sh) = if (w.toFloat() / h > aspect) (h * aspect).toInt() to h else w to (w / aspect).toInt()
        surface.layoutParams = FrameLayout.LayoutParams(sw, sh, Gravity.CENTER)
    }

    /** The camera's motion-JPEG feed; false if Home Assistant doesn't give one. */
    private suspend fun mjpeg(c: HaConnection, id: String): Boolean = withContext(Dispatchers.IO) {
        val conn = runCatching {
            (URL("${c.base}/api/camera_proxy_stream/$id").openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 20_000
                setRequestProperty("Authorization", "Bearer ${c.accessToken()}")
                setRequestProperty("User-Agent", "PrismTV")
            }
        }.getOrNull() ?: return@withContext false
        stream = conn
        try {
            ensureActive()
            if (conn.responseCode != 200 || conn.contentType?.contains("multipart", ignoreCase = true) != true) return@withContext false
            val reader = MjpegReader(conn.inputStream)
            var frames = 0
            var shownAt = 0L
            while (isActive) {
                val bytes = reader.next() ?: break
                // Several pictures a second from a big camera are more than a TV needs to decode: at most ~12.
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - shownAt < 80) continue
                shownAt = now
                val bmp = decode(bytes) ?: continue
                frames++
                withContext(Dispatchers.Main) {
                    picture.visibility = View.VISIBLE
                    picture.setImageBitmap(bmp)
                    if (frames == 1) status(liveText())
                }
            }
            frames > 0
        } catch (e: Exception) {
            ensureActive()
            Log.i(Tag, "Motion JPEG ended: $e")
            false
        } finally {
            if (stream === conn) stream = null
            conn.disconnect()
        }
    }

    /** Last resort: a new picture every couple of seconds. */
    private suspend fun pictures(c: HaConnection, id: String) {
        var shown = false
        while (true) {
            val r = try {
                c.rest("GET", "/api/camera_proxy/$id", timeoutMs = 10_000)
            } catch (x: CancellationException) {
                throw x
            } catch (x: Exception) {
                null
            }
            val bmp = if (r != null && r.code == 200) withContext(Dispatchers.Default) { decode(r.body) } else null
            if (bmp != null) {
                picture.visibility = View.VISIBLE
                picture.setImageBitmap(bmp)
                if (!shown) status(I18n.tr("A new picture every few seconds"))
                shown = true
            } else if (!shown) {
                status(I18n.tr("Home Assistant can't show this camera right now."), keep = true)
            }
            delay(2_000)
        }
    }

    private fun decode(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val target = resources.displayMetrics.widthPixels.coerceAtLeast(1280)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= target) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun liveText(): String = I18n.tr("Live") + if (ids.size > 1) "  ·  ◀ ▶ " + I18n.tr("Other Cameras") else ""

    private val streamStopped: String get() = I18n.tr("The stream stopped. Press OK to try again.")

    /** The caption at the top; it fades after a few seconds unless it's something to act on. */
    private fun status(text: String, keep: Boolean = false) {
        detail.text = text
        caption.animate().cancel()
        caption.alpha = 1f
        captionJob?.cancel()
        if (!keep) captionJob = lifecycleScope.launch {
            delay(4_000)
            caption.animate().alpha(0f).setDuration(600).start()
        }
    }

    private fun stopFeed() {
        feed?.cancel()
        feed = null
        stream?.let { s ->
            stream = null
            Thread { runCatching { s.disconnect() } }.start()
        }
        player?.release()
        player = null
        surface.layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER)
        picture.visibility = View.VISIBLE
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE -> return super.onKeyDown(keyCode, event)
            KeyEvent.KEYCODE_DPAD_LEFT -> if (ids.size > 1) show((index - 1 + ids.size) % ids.size)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (ids.size > 1) show((index + 1) % ids.size)
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> status(detail.text.toString())
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                // OK on a stream that stopped: try again; otherwise, back to Control Centre.
                if (detail.text.toString() == streamStopped) show(index) else finish()
            }
            else -> finish()
        }
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE -> super.onKeyUp(keyCode, event)
        else -> true
    }

    companion object {
        const val EXTRA_IDS = "ids"
        const val EXTRA_INDEX = "index"
        private const val Tag = "PrismHome"
    }
}
