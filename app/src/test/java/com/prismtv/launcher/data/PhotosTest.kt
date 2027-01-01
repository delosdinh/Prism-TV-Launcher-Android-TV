package com.prismtv.launcher.data

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Your pictures: read the right way up, and the screensaver's choice from all of them. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class PhotosTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()

    /** A 400 × 300 photo whose left half is red and right half blue, noted as [orientation]. */
    private fun photo(orientation: Int): Uri {
        val b = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply { color = Color.RED }
        Canvas(b).apply { drawColor(Color.BLUE); drawRect(0f, 0f, 200f, 300f, paint) }
        val f = File(ctx.cacheDir, "photo$orientation.jpg")
        f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        ExifInterface(f.path).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
            saveAttributes()
        }
        return Uri.fromFile(f)
    }

    private fun isRed(c: Int) = Color.red(c) > 200 && Color.blue(c) < 60
    private fun isBlue(c: Int) = Color.blue(c) > 200 && Color.red(c) < 60

    private fun upright(seen: (Int) -> Bitmap) {
        val plain = seen(ExifInterface.ORIENTATION_NORMAL)
        assertEquals(400 to 300, plain.width to plain.height)
        assertTrue(isRed(plain.getPixel(40, 150)) && isBlue(plain.getPixel(360, 150)))

        // A phone held upright: the sensor's left is the photo's top.
        val turned = seen(ExifInterface.ORIENTATION_ROTATE_90)
        assertEquals(300 to 400, turned.width to turned.height)
        assertTrue(isRed(turned.getPixel(150, 40)) && isBlue(turned.getPixel(150, 360)))

        val other = seen(ExifInterface.ORIENTATION_ROTATE_270)
        assertEquals(300 to 400, other.width to other.height)
        assertTrue(isBlue(other.getPixel(150, 40)) && isRed(other.getPixel(150, 360)))

        val upsideDown = seen(ExifInterface.ORIENTATION_ROTATE_180)
        assertTrue(isBlue(upsideDown.getPixel(40, 150)) && isRed(upsideDown.getPixel(360, 150)))
    }

    @Test
    fun aPhotoIsReadTheRightWayUp() = upright { PhotoDecoder.decode(ctx.contentResolver, photo(it)) { _, _ -> 1 }!! }

    /** The way without ImageDecoder (only Android 14's and 15's jars are here to run it on). */
    @Test
    fun beforeAndroid9Too() = upright { PhotoDecoder.plain(ctx.contentResolver, photo(it), hardware = false) { _, _ -> 1 }!! }

    @Test
    fun theSizeItIsAskedAboutIsTheTurnedOne() {
        var asked = 0 to 0
        val b = PhotoDecoder.decode(ctx.contentResolver, photo(ExifInterface.ORIENTATION_ROTATE_90)) { w, h -> asked = w to h; 2 }!!
        assertEquals(300 to 400, asked)
        assertEquals(150 to 200, b.width to b.height)
        assertNull(PhotoDecoder.decode(ctx.contentResolver, Uri.fromFile(File(ctx.cacheDir, "none.jpg"))) { _, _ -> 1 })
    }

    /** A folder of 5,000 pictures, newest first, as Android's picture library lists them. */
    class Library : ContentProvider() {
        private val pictures = 5000L
        override fun onCreate() = true
        override fun query(uri: Uri, p: Array<out String>?, where: String?, args: Array<out String>?, order: String?): Cursor =
            MatrixCursor(arrayOf(MediaStore.Images.Media._ID)).apply { for (id in pictures downTo 1) addRow(arrayOf<Any>(id)) }
        override fun getType(uri: Uri) = "image/jpeg"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
        override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? = null
    }

    @Test
    fun aBigFolderShowsItsOldPicturesToo() {
        Robolectric.buildContentProvider(Library::class.java).create(MediaStore.AUTHORITY)
        val first = PhotoLibrary.chosen(ctx, all = false, picks = setOf("album:1"), limit = 200).map { ContentUris.parseId(it) }
        assertEquals(200, first.toSet().size)
        assertTrue("only the newest", first.min() < 4000)
        assertNotEquals(first, PhotoLibrary.chosen(ctx, all = false, picks = setOf("album:1"), limit = 200).map { ContentUris.parseId(it) })
        assertEquals(5000, PhotoLibrary.chosen(ctx, all = true, picks = emptySet(), limit = 9999).size)
        assertTrue(PhotoLibrary.chosen(ctx, all = false, picks = emptySet()).isEmpty())
    }
}
