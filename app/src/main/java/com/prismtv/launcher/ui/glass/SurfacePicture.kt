package com.prismtv.launcher.ui.glass

import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.ByteBuffer
import kotlin.math.ceil

/**
 * Small pictures of a source for frosted glass on Android 8 to 11, drawn through one surface kept from picture to
 * picture ([PerfSwitches.frostSurfacePictures]).
 *
 * GraphicsLayer.toImageBitmap made Android set up a new surface for every picture, render into it and wait for
 * the GPU, all while the main thread waited: 15 to 22 ms on the SHIELD, a dropped frame or two each time Control
 * Centre opened. Here the surface (an ImageReader's) stays, the main thread only hands the drawing over (Android's
 * drawing thread renders it after the window's own frame), and the finished picture is read on a thread of its own.
 *
 * The source is drawn by reference, as toImageBitmap did, so its drawing is handed over right after a frame of the
 * window: changes the window hasn't drawn yet would otherwise be taken up here, and the window would not redraw them.
 */
internal class SurfacePicture {
    private val thread = HandlerThread("PrismFrost").apply { start() }
    private val reads = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())
    private val mutex = Mutex()
    private val scope = CanvasDrawScope()

    // Main thread only.
    private var reader: ImageReader? = null
    private var readerSize = IntSize.Zero
    private var released = false

    /** The picture being waited for (set on the main thread, completed on [thread]). */
    @Volatile
    private var pending: CompletableDeferred<Bitmap?>? = null

    /** How long the last picture held the main thread, in ms (for [FrostStats]). */
    var lastMainMs = 0L
        private set

    /**
     * [source] drawn at [scale] of its size, as a software bitmap, or null if it couldn't be made in time. Call on
     * the main thread.
     */
    suspend fun render(source: GraphicsLayer, scale: Float, density: Density): Bitmap? = mutex.withLock {
        val w = ceil(source.size.width * scale).toInt()
        val h = ceil(source.size.height * scale).toInt()
        if (w <= 0 || h <= 0 || released) return@withLock null
        val result = CompletableDeferred<Bitmap?>()
        pending = result
        val handedOver = CompletableDeferred<Boolean>()
        // In a frame's animation callbacks, a message put at the front of the queue runs as soon as that frame
        // (its drawing and its hand-over to Android's drawing thread) is done.
        Choreographer.getInstance().postFrameCallback {
            main.postAtFrontOfQueue {
                handedOver.complete(runCatching { draw(source, scale, IntSize(w, h), density) }.getOrDefault(false))
            }
        }
        var picture: Bitmap? = null
        try {
            val ok = withTimeoutOrNull(HandOverTimeoutMs) { handedOver.await() } ?: false
            if (ok) picture = withTimeoutOrNull(PictureTimeoutMs) { result.await() }
        } finally {
            pending = null
            // A late image mustn't be taken for the next picture's.
            if (picture == null) dropReader()
        }
        picture
    }

    private fun draw(source: GraphicsLayer, scale: Float, size: IntSize, density: Density): Boolean {
        if (released || source.isReleased) return false
        val started = SystemClock.uptimeMillis()
        var r = reader
        if (r == null || readerSize != size) {
            r?.close()
            r = ImageReader.newInstance(size.width, size.height, PixelFormat.RGBA_8888, 2)
            r.setOnImageAvailableListener({ onImage(it) }, reads)
            reader = r
            readerSize = size
        }
        val surface = r.surface
        val canvas = surface.lockHardwareCanvas()
        try {
            canvas.drawColor(0, PorterDuff.Mode.CLEAR)
            scope.draw(density, LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(canvas), Size(size.width.toFloat(), size.height.toFloat())) {
                withTransform({ scale(scale, scale, pivot = Offset.Zero) }) { drawLayer(source) }
            }
        } finally {
            surface.unlockCanvasAndPost(canvas)
        }
        lastMainMs = SystemClock.uptimeMillis() - started
        return true
    }

    private fun onImage(r: ImageReader) {
        val image = runCatching { r.acquireLatestImage() }.getOrNull() ?: return
        val bitmap = try {
            toBitmap(image)
        } catch (e: Throwable) {
            null
        } finally {
            image.close()
        }
        val waiting = pending
        if (waiting == null || !waiting.complete(bitmap)) bitmap?.recycle()
    }

    private fun toBitmap(image: Image): Bitmap {
        val plane = image.planes[0]
        val w = image.width
        val h = image.height
        val stride = plane.rowStride / plane.pixelStride
        val buffer = plane.buffer
        val whole = Bitmap.createBitmap(stride, h, Bitmap.Config.ARGB_8888)
        if (buffer.remaining() >= whole.byteCount) {
            whole.copyPixelsFromBuffer(buffer)
        } else {
            // The last row may stop at the image's width.
            val padded = ByteBuffer.allocate(whole.byteCount)
            padded.put(buffer)
            padded.rewind()
            whole.copyPixelsFromBuffer(padded)
        }
        if (stride == w) return whole
        return Bitmap.createBitmap(whole, 0, 0, w, h).also { whole.recycle() }
    }

    private fun dropReader() {
        reader?.close()
        reader = null
        readerSize = IntSize.Zero
    }

    /** Frees the surface and the thread (main thread). */
    fun release() {
        released = true
        dropReader()
        thread.quitSafely()
    }
}

/** How long a picture may wait for a frame of the window to follow. */
private const val HandOverTimeoutMs = 500L

/** How long Android's drawing thread may take to render a picture. */
private const val PictureTimeoutMs = 500L
