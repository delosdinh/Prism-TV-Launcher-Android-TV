package com.prismtv.launcher.data

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi

/**
 * Reads the user's own pictures the right way up. Phones and cameras save a photo as the sensor saw it and
 * note beside it how to turn it; BitmapFactory leaves that note out, so a photo taken upright lay on its side.
 * Android 9 and later turn it while decoding ([ImageDecoder], which also knows HEIC's own way of saying it);
 * before that it's turned here.
 */
object PhotoDecoder {
    /**
     * The picture at [uri], or null if it can't be read. [sample] gets its size as it will be seen (already
     * turned) and says how far to shrink it: 1, 2, 4… With [hardware] it lives in graphics memory only.
     */
    fun decode(resolver: ContentResolver, uri: Uri, hardware: Boolean = false, sample: (width: Int, height: Int) -> Int): Bitmap? {
        if (Build.VERSION.SDK_INT >= 28) {
            // Some apps' picture addresses only open as a plain stream: those go the older way below.
            runCatching { return modern(resolver, uri, hardware, sample) }
        }
        return runCatching { plain(resolver, uri, hardware, sample) }.getOrNull()
    }

    @RequiresApi(28)
    private fun modern(resolver: ContentResolver, uri: Uri, hardware: Boolean, sample: (Int, Int) -> Int): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            decoder.setTargetSampleSize(sample(info.size.width, info.size.height).coerceAtLeast(1))
            decoder.allocator = if (hardware) ImageDecoder.ALLOCATOR_HARDWARE else ImageDecoder.ALLOCATOR_SOFTWARE
            // A picture cut short (a copy that didn't finish) shows what there is of it, as BitmapFactory does.
            decoder.setOnPartialImageListener { true }
        }

    /** Without [ImageDecoder]: read as it was saved, then turned the way its note says. */
    internal fun plain(resolver: ContentResolver, uri: Uri, hardware: Boolean, sample: (Int, Int) -> Int): Bitmap? {
        val turn = runCatching {
            resolver.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0) }
        }.getOrNull() ?: 0
        val sideways = turn in ExifInterface.ORIENTATION_TRANSPOSE..ExifInterface.ORIENTATION_ROTATE_270
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val matrix = matrix(turn)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = if (sideways) sample(bounds.outHeight, bounds.outWidth) else sample(bounds.outWidth, bounds.outHeight)
            // A picture that still has to be turned is turned in the app's own memory first.
            if (hardware && matrix == null && Build.VERSION.SDK_INT >= 26) inPreferredConfig = Bitmap.Config.HARDWARE
        }
        val read = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        if (matrix == null) return read
        val turned = Bitmap.createBitmap(read, 0, 0, read.width, read.height, matrix, true)
        if (turned !== read) read.recycle()
        if (!hardware || Build.VERSION.SDK_INT < 26) return turned
        return turned.copy(Bitmap.Config.HARDWARE, false)?.also { turned.recycle() } ?: turned
    }

    /** How to turn (and for some, mirror) a picture noted as [orientation]; null when it's upright already. */
    private fun matrix(orientation: Int): Matrix? = when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> Matrix().apply { setScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_180 -> Matrix().apply { setRotate(180f) }
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> Matrix().apply { setScale(1f, -1f) }
        ExifInterface.ORIENTATION_TRANSPOSE -> Matrix().apply { setRotate(90f); postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_90 -> Matrix().apply { setRotate(90f) }
        ExifInterface.ORIENTATION_TRANSVERSE -> Matrix().apply { setRotate(-90f); postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_270 -> Matrix().apply { setRotate(270f) }
        else -> null
    }
}
