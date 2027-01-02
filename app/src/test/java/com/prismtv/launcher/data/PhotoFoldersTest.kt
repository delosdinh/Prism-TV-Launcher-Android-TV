package com.prismtv.launcher.data

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.IntentFilter
import android.content.ComponentName
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.DocumentsContract
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A folder on a USB drive: chosen once, read each time, and quietly left out while the drive is away. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PhotoFoldersTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val authority = "com.android.externalstorage.documents"
    private val tree = DocumentsContract.buildTreeDocumentUri(authority, "1A2B-3C4D:Photos/Holiday")

    /** Android's own provider of drives, holding one made-up folder; [unplugged] answers as it does with the drive gone. */
    class Drive : ContentProvider() {
        companion object {
            var unplugged = false
            val inside = mapOf(
                "1A2B-3C4D:Photos/Holiday" to listOf(
                    "beach.jpg" to "image/jpeg", "._beach.jpg" to "image/jpeg", "notes.txt" to "text/plain",
                    "scan.tif" to "image/tiff", "clip.mp4" to "video/mp4", "Day 2" to DIR, "\$RECYCLE.BIN" to DIR,
                ),
                "1A2B-3C4D:Photos/Holiday/Day 2" to listOf("hill.PNG" to "image/png", "lake.heic" to "image/heic"),
                "1A2B-3C4D:Photos/Holiday/\$RECYCLE.BIN" to listOf("deleted.jpg" to "image/jpeg"),
            )
            const val DIR = DocumentsContract.Document.MIME_TYPE_DIR
        }

        override fun onCreate() = true
        override fun query(uri: Uri, p: Array<out String>?, where: String?, args: Array<out String>?, order: String?): Cursor {
            if (unplugged) throw IllegalArgumentException("No volume")
            val parent = DocumentsContract.getDocumentId(uri)
            val rows = MatrixCursor(arrayOf("document_id", "mime_type", "_display_name"))
            inside[parent].orEmpty().forEach { (name, type) -> rows.addRow(arrayOf<Any>("$parent/$name", type, name)) }
            return rows
        }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
        override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
    }

    @Before
    fun plugIn() {
        Drive.unplugged = false
        Robolectric.buildContentProvider(Drive::class.java).create(authority)
    }

    private fun names(uris: List<Uri>) = uris.map { DocumentsContract.getDocumentId(it).substringAfterLast('/') }.toSet()

    @Test
    fun picturesComeFromTheFolderAndTheOnesInsideIt() {
        assertEquals(setOf("beach.jpg", "hill.PNG", "lake.heic"), names(PhotoFolders.pictures(ctx, tree.toString())!!))
        val folder = PhotoFolders.look(ctx, tree.toString())
        assertEquals("Holiday" to 3, folder.name to folder.count)
        assertTrue(folder.here)
        assertEquals("beach.jpg", names(listOf(folder.cover!!)).single())
    }

    @Test
    fun anUnpluggedDriveIsLeftOut() {
        Drive.unplugged = true
        assertNull(PhotoFolders.pictures(ctx, tree.toString()))
        val folder = PhotoFolders.look(ctx, tree.toString())
        assertFalse(folder.here)
        assertEquals("Holiday", folder.name)
        assertTrue(PhotoLibrary.chosen(ctx, all = false, picks = setOf(PhotoLibrary.Folder + tree)).isEmpty())
    }

    @Test
    fun theScreensaverShowsAChosenFolder() {
        val picks = setOf(PhotoLibrary.Folder + tree)
        assertEquals(3, PhotoLibrary.chosen(ctx, all = false, picks = picks).size)
        // All Pictures takes in the folders chosen before, once Android has let Prism keep them.
        assertTrue(PhotoLibrary.chosen(ctx, all = true, picks = picks).isEmpty())
        assertTrue(PhotoFolders.keep(ctx, tree))
        assertEquals(listOf(tree.toString()), PhotoFolders.known(ctx))
        assertEquals(3, PhotoLibrary.chosen(ctx, all = true, picks = emptySet()).size)
    }

    @Test
    fun aWholeDriveHasANameToo() {
        assertEquals("USB Drive", PhotoFolders.name(DocumentsContract.buildTreeDocumentUri(authority, "1A2B-3C4D:").toString()))
        assertEquals("Photos", PhotoFolders.name(DocumentsContract.buildTreeDocumentUri(authority, "1A2B-3C4D:Photos").toString()))
    }

    private fun answersThePicker(pkg: String) {
        val page = ComponentName(pkg, "$pkg.Picker")
        shadowOf(ctx.packageManager).addActivityIfNotPresent(page)
        shadowOf(ctx.packageManager).addIntentFilterForActivity(
            page, IntentFilter(Intent.ACTION_OPEN_DOCUMENT_TREE).apply { addCategory(Intent.CATEGORY_DEFAULT) },
        )
    }

    @Test
    fun aTvWithoutThePickerSaysSo() {
        assertNull(PhotoFolders.picker(ctx))
        // Google TV's page that only says no app can do this.
        answersThePicker("com.google.android.tv.frameworkpackagestubs")
        assertNull(PhotoFolders.picker(ctx))
    }

    @Test
    fun aTvWithThePickerOpensIt() {
        answersThePicker("com.android.documentsui")
        val picker = PhotoFolders.picker(ctx)
        assertNotNull(picker)
        assertTrue(picker!!.flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION != 0)
    }
}
