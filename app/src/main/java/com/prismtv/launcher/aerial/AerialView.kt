package com.prismtv.launcher.aerial

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.SurfaceView
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.prismtv.launcher.R
import com.prismtv.launcher.data.AerialSource
import com.prismtv.launcher.data.LauncherPrefs
import com.prismtv.launcher.data.PhotoDecoder
import com.prismtv.launcher.data.PrefsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The aerial screensaver surface, shared by [AerialActivity] (Show Screensaver) and
 * [AerialDreamService] (the system screensaver). Plays Apple TV aerials full screen with a soft dip to
 * black between shots and the location shown briefly at the start of each one, like the Kodi Aerial
 * add-on. With no network (or "Prism Scenes" chosen) it pans slowly across Prism's own scenes instead.
 * "Your Pictures" is the same slow pan-and-zoom slideshow over your own photos, and "Shuffle" (like tvOS
 * 27.2) plays an aerial, then a few of your pictures and Prism's scenes, then the next aerial.
 */
class AerialView(context: Context) : FrameLayout(context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private val prefs: LauncherPrefs = PrefsStore(context).load()

    private val surface = SurfaceView(context)
    private val sceneA = sceneImage()
    private val sceneB = sceneImage()
    /** The stills, on black: a picture shown whole has nothing but black beside it. */
    private val stage = FrameLayout(context).apply {
        setBackgroundColor(Color.BLACK)
        visibility = GONE
        addView(sceneB, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(sceneA, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }
    private val curtain = View(context).apply { setBackgroundColor(Color.BLACK) }
    private val location = TextView(context).apply {
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
        typeface = ResourcesCompat.getFont(context, R.font.inter_semibold)
        letterSpacing = -0.01f
        setShadowLayer(dp(5f), 0f, dp(1f), 0x77000000)
        alpha = 0f
    }
    /** The clock, weather and Now Playing (Settings › Screensaver); the Pro ones only with Pro. */
    private val info = AerialInfoLayer(
        context,
        if (com.prismtv.launcher.data.Pro.active(context)) prefs else com.prismtv.launcher.data.Pro.freeOnly(prefs),
    )

    private var player: ExoPlayer? = null
    private var videos: List<AerialVideo> = emptyList()
    private var useHttp = AerialNet.preferHttp(context)
    private var errors = 0
    private var fadedOut = false
    private var started = false
    private var stillIndex = 0
    private var frontIsA = true

    // Watchdog (see [fadeWatcher]): a shot that stops moving, or a curtain that stays down, moves on.
    private var lastIndex = -1
    private var lastPosition = -1L
    private var lastFrames = -1
    private var movedAt = 0L
    private var framesAt = 0L
    private var blackSince = 0L
    private var stalls = 0
    /** The shot whose length looked wrong: no dip to black for it (it plays out, then the next one). */
    private var noDipIndex = -1

    /** A still for the slideshows: one of Prism's scenes or one of your pictures. */
    private data class Still(val res: Int = 0, val uri: Uri? = null, val label: String = "")

    private var stills: List<Still> = emptyList()
    /** Shuffle: aerials take turns with short runs of stills. */
    private var shuffle = false
    private var showingStills = false
    private var stillsLeft = 0

    init {
        setBackgroundColor(Color.BLACK)
        addView(surface, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(stage, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(curtain, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(
            location,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).apply {
                leftMargin = dp(64f).toInt()
                bottomMargin = dp(52f).toInt()
            },
        )
        addView(info, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        keepScreenOn = true
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun start() {
        if (started) return
        started = true
        info.start()
        val source = prefs.aerialSource
        if (source == AerialSource.Prism) {
            startStills(sceneStills())
            return
        }
        scope.launch {
            val photos = if (source == AerialSource.Pictures || source == AerialSource.Shuffle) {
                withContext(Dispatchers.IO) { photoStills() }
            } else emptyList()
            if (!started) return@launch
            if (source == AerialSource.Pictures) {
                startStills(photos.ifEmpty { sceneStills() })
                return@launch
            }
            val list = AerialCatalog.load(context, prefs.aerialQuality, prefs.aerialRange).shuffled().take(40)
            // Home's saved aerials (Save on This TV): a shot it has saved plays from the TV here too.
            val saved = if (prefs.aerialSave != com.prismtv.launcher.data.AerialSaving.Off) {
                withContext(Dispatchers.IO) { AerialStore.reader(context) }
            } else null
            if (!started) return@launch
            shuffle = source == AerialSource.Shuffle
            val mixed = (photos + sceneStills()).shuffled()
            when {
                list.isEmpty() -> startStills(if (shuffle) mixed else sceneStills())
                else -> {
                    stills = mixed
                    startVideos(list, saved)
                }
            }
        }
    }

    fun stop() {
        val was = started
        started = false
        info.stop()
        player?.let { logFrames(it, "screensaver closed") }
        scope.cancel()
        handler.removeCallbacksAndMessages(null)
        player?.release()
        player = null
        sceneA.animate().cancel()
        sceneB.animate().cancel()
        if (was) AerialBuffer.released()
    }

    // ------------------------------------------------------------------------------------ videos

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun startVideos(list: List<AerialVideo>, saved: androidx.media3.datasource.DataSource.Factory?) {
        videos = list
        stage.visibility = GONE
        val p = ExoPlayer.Builder(context)
            .setLoadControl(AerialBuffer.screensaver())
            .setMediaSourceFactory(androidx.media3.exoplayer.source.DefaultMediaSourceFactory(saved ?: AerialNet.dataSource(context)))
            .build()
        player = p
        p.setVideoSurfaceView(surface)
        p.volume = 0f
        // Silent anyway; without an audio track the clock follows the video, so a stuck decoder stops
        // the position instead of the muted audio carrying it on over a frozen or black picture.
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_AUDIO, true)
            .build()
        p.repeatMode = Player.REPEAT_MODE_ALL
        // Shuffle pauses at the end of each aerial for a run of stills.
        p.pauseAtEndOfMediaItems = shuffle && stills.isNotEmpty()
        p.addListener(object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) interlude()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                logFrames(p, "shot ended")
                onNewShot(mediaItem)
            }

            override fun onRenderedFirstFrame() {
                reveal()
            }

            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                if (videoSize.width > 0) Log.i("PrismAerial", "Screensaver: playing ${videoSize.width}×${videoSize.height}")
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.w("PrismAerial", "Playback error", error)
                recover(error)
            }
        })
        p.setMediaItems(items(), 0, 0L)
        p.prepare()
        p.playWhenReady = true
        onNewShot(p.currentMediaItem)
        resetWatchdog()
        handler.post(fadeWatcher)
    }

    // How smoothly each shot played (logcat PrismAerial): frames shown and dropped since the last line.
    private var loggedRendered = 0
    private var loggedDropped = 0

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun logFrames(p: ExoPlayer, why: String) {
        val c = p.videoDecoderCounters ?: return
        c.ensureUpdated()
        val rendered = c.renderedOutputBufferCount
        val dropped = c.droppedBufferCount
        // A new decoder counts from zero again.
        if (rendered < loggedRendered || dropped < loggedDropped) {
            loggedRendered = 0
            loggedDropped = 0
        }
        val shown = rendered - loggedRendered
        val lost = dropped - loggedDropped
        loggedRendered = rendered
        loggedDropped = dropped
        if (shown <= 0 && lost <= 0) return
        Log.i(
            "PrismAerial",
            "Screensaver: $why, $shown frames shown, $lost dropped (longest run ${c.maxConsecutiveDroppedBufferCount}); ${info.summary}",
        )
    }

    private fun items(): List<MediaItem> = videos.map { v ->
        MediaItem.Builder()
            .setMediaId(v.id)
            .setUri(if (useHttp) v.fallbackUrl else v.url)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(v.label).build())
            .build()
    }

    /** First failure: retry everything over HTTP (some TV trust stores reject Apple's CDN). Then skip. */
    private fun recover(error: Throwable? = null) {
        val p = player ?: return
        errors++
        if (errors > 6) {
            toStills()
            return
        }
        val index = p.currentMediaItemIndex.coerceAtLeast(0)
        if (!useHttp) {
            useHttp = true
            AerialNet.fellBack(context, error)
            p.setMediaItems(items(), index, 0L)
        } else if (p.mediaItemCount > 1) {
            dropShot(p, index)
        } else {
            toStills()
            return
        }
        p.prepare()
        p.playWhenReady = true
        resetWatchdog()
    }

    private fun dropShot(p: ExoPlayer, index: Int) {
        p.removeMediaItem(index)
        videos = videos.filterIndexed { i, _ -> i != index }
    }

    /** No aerial will play: Prism's scenes (or, in Shuffle, the stills) instead of a black screen. */
    private fun toStills() {
        Log.w("PrismAerial", "Screensaver: aerials won't play, showing pictures instead")
        handler.removeCallbacks(fadeWatcher)
        handler.removeCallbacks(nextStill)
        showingStills = false
        player?.release()
        player = null
        curtain.animate().cancel()
        curtain.bringToFront()
        location.bringToFront()
        info.bringToFront()
        startStills(if (shuffle) stills.ifEmpty { sceneStills() } else sceneStills())
    }

    /** A shot that stopped moving (a stalled download raises no error): skip it, or give up on video. */
    private fun stalled(p: ExoPlayer, why: String) {
        stalls++
        Log.w("PrismAerial", "Screensaver: $why, skipping the shot ($stalls in a row)")
        if (stalls >= 3 || p.mediaItemCount <= 1) {
            toStills()
            return
        }
        dropShot(p, p.currentMediaItemIndex.coerceAtLeast(0))
        p.prepare()
        p.playWhenReady = true
        resetWatchdog()
    }

    private fun resetWatchdog() {
        val now = android.os.SystemClock.uptimeMillis()
        lastIndex = -1
        lastPosition = -1L
        lastFrames = -1
        movedAt = now
        framesAt = now
        blackSince = 0L
    }

    private fun onNewShot(item: MediaItem?) {
        fadedOut = false
        noDipIndex = -1
        showLocation(item?.mediaMetadata?.title?.toString().orEmpty())
        // Between shots the curtain is already down; lift it once the new shot is moving.
        handler.postDelayed({ reveal() }, 350)
    }

    private fun reveal() {
        if (fadedOut) return
        curtain.animate().alpha(0f).setDuration(1400).setStartDelay(0).start()
    }

    /**
     * Dips to black just before each shot ends, like the Apple TV screensaver. It also watches that the
     * shot is actually moving: a download can stall without an error, and on the AM9 the screensaver once
     * sat on black with only the clock for most of an hour. A shot that hasn't moved for [STALL_MS], or
     * whose decoder hasn't put out a frame for that long, is skipped (three in a row: pictures instead);
     * a curtain that has been down for [CURTAIN_MS] is lifted, or the shot behind it skipped.
     */
    private val fadeWatcher = object : Runnable {
        override fun run() {
            val p = player ?: return
            if (!started) return
            handler.postDelayed(this, 300)
            if (!watchdog(p)) return
            val duration = p.duration
            if (duration > 0 && !fadedOut && p.currentMediaItemIndex != noDipIndex && duration - p.currentPosition < 1500) {
                fadedOut = true
                curtain.animate().alpha(1f).setDuration(1100).setStartDelay(0).start()
                location.animate().cancel()
                location.animate().alpha(0f).setStartDelay(0).setDuration(600).start()
            }
        }
    }

    /** False when it moved on (the player may have gone). */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun watchdog(p: ExoPlayer): Boolean {
        val now = android.os.SystemClock.uptimeMillis()
        // Shuffle's stills, or paused at the end of a shot for them: nothing should be moving.
        if (showingStills || !p.playWhenReady) {
            resetWatchdog()
            return true
        }
        val index = p.currentMediaItemIndex
        val position = p.currentPosition
        val moving = index != lastIndex || position > lastPosition + 200
        if (index != lastIndex || position < lastPosition) {
            lastIndex = index
            lastPosition = position
            movedAt = now
        } else if (moving) {
            lastPosition = position
            movedAt = now
            // Two seconds of real progress: whatever stalled before has recovered.
            if (position > 2_000) stalls = 0
        }
        val frames = p.videoDecoderCounters?.let { it.ensureUpdated(); it.renderedOutputBufferCount } ?: -1
        if (frames != lastFrames || p.playbackState != Player.STATE_READY) {
            lastFrames = frames
            framesAt = now
        }
        // A shot that hasn't started yet gets longer to load (a 4K aerial on a slow connection).
        val limit = if (lastPosition <= 0L) FIRST_LOAD_MS else STALL_MS
        when {
            now - movedAt > limit -> {
                stalled(p, "no progress for ${limit / 1000} s (state ${p.playbackState})")
                return false
            }
            now - framesAt > STALL_MS -> {
                stalled(p, "playing but no new video frames for ${STALL_MS / 1000} s")
                return false
            }
        }
        // The curtain: down (or most of the way) for too long.
        if (curtain.alpha > 0.9f) {
            if (blackSince == 0L) blackSince = now
            // Over a shot that is still playing (well past where its length said it would end, or its
            // first frame was missed): lift it and let the shot play out with no dip. Over a shot that
            // isn't moving, the stall check above moves on.
            if (now - blackSince > CURTAIN_MS && now - movedAt < 1_000 && now - framesAt < 1_000) {
                blackSince = 0L
                Log.w("PrismAerial", "Screensaver: curtain down for ${CURTAIN_MS / 1000} s over a moving shot, lifting it")
                noDipIndex = index
                fadedOut = false
                curtain.animate().cancel()
                curtain.animate().alpha(0f).setStartDelay(0).setDuration(900).start()
            }
        } else blackSince = 0L
        return true
    }

    private fun showLocation(text: String) {
        if (!prefs.aerialShowLocation || text.isBlank()) {
            location.alpha = 0f
            return
        }
        location.animate().cancel()
        location.alpha = 0f
        location.text = text
        location.animate().alpha(1f).setStartDelay(1600).setDuration(900).withEndAction {
            location.animate().alpha(0f).setStartDelay(14_000).setDuration(900).start()
        }.start()
    }

    // ------------------------------------------------------------------------------------ stills

    private val scenes = listOf(
        R.drawable.hero_glacier to "Glacier Bay",
        R.drawable.hero_aurora to "Northern Lights",
        R.drawable.hero_ocean to "Open Ocean",
        R.drawable.hero_dunes to "Desert Dunes",
        R.drawable.hero_nebula to "Nebula",
    )

    private fun sceneStills(): List<Still> = scenes.map { (res, label) -> Still(res = res, label = label) }.shuffled()

    /** Your pictures: all of them, or the albums and pictures chosen in Settings › Screensaver › Pictures. */
    private fun photoStills(): List<Still> =
        com.prismtv.launcher.data.PhotoLibrary.chosen(context, prefs.screensaverAllPictures, prefs.screensaverPictures)
            .map { Still(uri = it) }

    /** A slideshow of [list] (Prism Scenes, Your Pictures, or Shuffle without a network). */
    private fun startStills(list: List<Still>) {
        stills = list.ifEmpty { sceneStills() }
        shuffle = false
        surface.visibility = GONE
        stage.visibility = VISIBLE
        sceneB.alpha = 0f
        sceneA.alpha = 1f
        stillIndex = (stills.indices).random()
        showStill(sceneA) { curtain.animate().alpha(0f).setStartDelay(0).setDuration(1400).start() }
        handler.postDelayed(nextStill, SCENE_MS)
    }

    /** Shuffle: an aerial has ended, so show a few stills before the next one. */
    private fun interlude() {
        val p = player ?: return
        if (!started) return
        if (stills.isEmpty()) {
            p.seekToNextMediaItem()
            p.play()
            return
        }
        showingStills = true
        stillsLeft = STILLS_PER_RUN
        stage.visibility = VISIBLE
        sceneB.alpha = 0f
        sceneA.alpha = 1f
        frontIsA = true
        sceneA.bringToFront()
        stage.bringToFront()
        curtain.bringToFront()
        location.bringToFront()
        info.bringToFront()
        stillIndex = (stillIndex + 1) % stills.size
        showStill(sceneA) { curtain.animate().alpha(0f).setStartDelay(0).setDuration(1400).start() }
        handler.postDelayed(nextStill, SCENE_MS)
    }

    /** Shuffle: back from the stills to the next aerial, through black. */
    private fun backToVideo() {
        val p = player ?: return
        curtain.bringToFront()
        location.bringToFront()
        info.bringToFront()
        location.animate().cancel()
        location.animate().alpha(0f).setStartDelay(0).setDuration(500).start()
        curtain.animate().alpha(1f).setStartDelay(0).setDuration(1000).withEndAction {
            showingStills = false
            sceneA.animate().cancel()
            sceneB.animate().cancel()
            stage.visibility = GONE
            p.seekToNextMediaItem()
            p.play()
        }.start()
    }

    private val nextStill = object : Runnable {
        override fun run() {
            if (!started) return
            if (player != null && showingStills && --stillsLeft <= 0) {
                backToVideo()
                return
            }
            stillIndex = (stillIndex + 1) % stills.size
            val incoming = if (frontIsA) sceneB else sceneA
            val outgoing = if (frontIsA) sceneA else sceneB
            frontIsA = !frontIsA
            incoming.bringToFront()
            incoming.alpha = 0f
            showStill(incoming) {
                // A picture shown whole doesn't cover the one before it, so that one fades away as it comes.
                val uncovered = incoming.scaleType == ImageView.ScaleType.FIT_CENTER
                if (uncovered) outgoing.animate().alpha(0f).setDuration(1800).start()
                incoming.animate().alpha(1f).setDuration(1800).withEndAction {
                    outgoing.animate().cancel()
                    if (uncovered) outgoing.alpha = 0f
                }.start()
            }
            handler.postDelayed(this, SCENE_MS)
        }
    }

    /**
     * Puts the current still on [view] (pictures load in the background) with a slow Ken Burns drift. A tall
     * or very wide picture, which filling the screen would cut to a strip, is shown whole instead ([StillFit]):
     * it comes a little closer but never past the screen's edges.
     */
    private fun showStill(view: ImageView, ready: () -> Unit) {
        val still = stills.getOrNull(stillIndex) ?: return
        val index = stillIndex
        fun drift(picture: Bitmap? = null) {
            view.animate().cancel()
            val whole = picture != null && StillFit.whole(picture.width, picture.height, screenWidth, screenHeight)
            // A panorama reaches both sides already: no room to move sideways.
            val aside = if (whole && picture!!.width > picture.height) 0f else dp(28f)
            view.scaleType = if (whole) ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.CENTER_CROP
            val dir = if (index % 2 == 0) 1f else -1f
            // Filling the screen, it starts far enough in that the move aside never uncovers an edge.
            val from = if (whole) 0.92f else 1.06f
            val to = if (whole) 1f else 1.16f
            view.scaleX = from
            view.scaleY = from
            view.translationX = -dir * aside
            view.animate()
                .scaleX(to).scaleY(to)
                .translationX(dir * aside)
                .setDuration(SCENE_MS + 2500)
                .setInterpolator(LinearInterpolator())
                .start()
            showLocation(still.label)
            ready()
        }
        val uri = still.uri
        if (uri == null) {
            view.setImageResource(still.res)
            drift()
            return
        }
        scope.launch {
            val bitmap = withContext(Dispatchers.IO) { decode(uri) }
            if (!started) return@launch
            if (bitmap != null) view.setImageBitmap(bitmap) else view.setImageResource(scenes[index % scenes.size].first)
            drift(bitmap)
        }
    }

    /** A picture at about screen size (never the full camera resolution), straight into graphics memory. */
    private fun decode(uri: Uri): Bitmap? =
        PhotoDecoder.decode(context.contentResolver, uri, hardware = true) { w, h -> StillFit.sample(w, h, screenWidth, screenHeight) }

    private val screenWidth: Int get() = maxOf(resources.displayMetrics.widthPixels, 1280)
    private val screenHeight: Int get() = screenWidth * 9 / 16

    private fun sceneImage() = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
    }

    private fun dp(v: Float): Float = v * resources.displayMetrics.density

    private companion object {
        const val SCENE_MS = 14_000L
        /** A shot that hasn't moved (or shown a new frame) for this long is skipped. */
        const val STALL_MS = 15_000L
        /** The same before a shot's first frame. */
        const val FIRST_LOAD_MS = 30_000L
        /** Longest the dip to black (or the curtain before a shot's first frame) may stay down. */
        const val CURTAIN_MS = 9_000L
        /** Shuffle: stills between two aerials. */
        const val STILLS_PER_RUN = 3
    }
}
