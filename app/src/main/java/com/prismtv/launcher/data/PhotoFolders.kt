package com.prismtv.launcher.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.util.Log

/**
 * Folders of pictures on a USB drive, for the screensaver. Android keeps apps off USB drives: the one way in is
 * its own folder picker, where the user chooses a folder and the app may read that folder from then on (after a
 * restart too, and when the drive comes back). No permission is asked for. Some TVs leave the picker out.
 *
 * A folder is known by the address Android gives it (a "tree"). Pictures are read from the drive, never copied.
 */
object PhotoFolders {
    /** A folder as it is now. [count] is -1 until it has been looked through; not [here]: its drive is unplugged. */
    data class Folder(val tree: String, val name: String, val count: Int = -1, val cover: Uri? = null, val here: Boolean = true)

    private const val Tag = "PrismPhotos"

    /** Deep enough for year › month › day, and a stop for a whole drive chosen by mistake. */
    private const val Deepest = 5
    const val Most = 5000

    /** What both of Android's picture readers can open everywhere (TIFF and drawings can't be). */
    private val Shown = setOf(
        "image/jpeg", "image/jpg", "image/png", "image/webp", "image/gif", "image/bmp", "image/x-ms-bmp",
        "image/heic", "image/heif", "image/avif", "image/x-adobe-dng",
    )

    /** Android's folder picker, opened at the USB drive where Android says where that is. Null: this TV has none. */
    fun picker(ctx: Context): Intent? {
        val plain = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        val found = plain.resolveActivity(ctx.packageManager) ?: return null
        // Google TV answers for apps it left out with a page that only says "You don't have an app that can do this".
        if (found.packageName.endsWith("frameworkpackagestubs")) return null
        val atDrive = if (Build.VERSION.SDK_INT >= 29) {
            runCatching {
                ctx.getSystemService(StorageManager::class.java).storageVolumes.firstOrNull { it.isRemovable }?.createOpenDocumentTreeIntent()
            }.getOrNull()
        } else null
        return (atDrive ?: plain).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
    }

    /** Keeps the folder just chosen in the picker. False if Android wouldn't let it be kept. */
    fun keep(ctx: Context, tree: Uri): Boolean =
        runCatching { ctx.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            .onFailure { Log.w(Tag, "folder not kept: ${it.javaClass.simpleName}") }.isSuccess

    /** Every folder chosen so far that Prism may still read, oldest first. */
    fun known(ctx: Context): List<String> = runCatching {
        ctx.contentResolver.persistedUriPermissions
            .filter { it.isReadPermission && DocumentsContract.isTreeUri(it.uri) }
            .sortedBy { it.persistedTime }.map { it.uri.toString() }
    }.getOrDefault(emptyList())

    /** The folder's name from its address alone ("1A2B-3C4D:Photos/Holiday" is Holiday), for when its drive is away. */
    fun name(tree: String): String {
        val id = runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(tree)) }.getOrNull().orEmpty()
        return id.substringAfter(':', "").trimEnd('/').substringAfterLast('/').ifBlank { "USB Drive" }
    }

    /** Looks through [tree]: whether its drive is there, how many pictures it has, and one for its cover. Slow: off the main thread. */
    fun look(ctx: Context, tree: String): Folder {
        val found = pictures(ctx, tree) ?: return Folder(tree, name(tree), 0, here = false)
        return Folder(tree, name(tree), found.size, found.firstOrNull())
    }

    /**
     * The pictures in [tree] and in the folders inside it, or null when it can't be read (the drive is unplugged).
     * Stops at [Most] pictures, or after [millis] with what it has by then.
     */
    fun pictures(ctx: Context, tree: String, millis: Long = Long.MAX_VALUE): List<Uri>? {
        val root = Uri.parse(tree)
        val started = SystemClock.elapsedRealtime()
        val out = ArrayList<Uri>()
        val todo = ArrayDeque<Pair<String, Int>>()
        todo += (runCatching { DocumentsContract.getTreeDocumentId(root) }.getOrNull() ?: return null) to 0
        var read = false
        while (todo.isNotEmpty() && out.size < Most && SystemClock.elapsedRealtime() - started < millis) {
            val (folder, depth) = todo.removeFirst()
            runCatching {
                val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_MIME_TYPE, Document.COLUMN_DISPLAY_NAME)
                ctx.contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(root, folder), columns, null, null, null)?.use { c ->
                    read = true
                    while (c.moveToNext() && out.size < Most) {
                        val id = c.getString(0) ?: continue
                        val type = c.getString(1).orEmpty()
                        // A Mac's "._" twins of each photo, the recycle bin and other hidden things aren't pictures to show.
                        if (c.getString(2).orEmpty().let { it.startsWith(".") || it.startsWith("$") }) continue
                        if (type == Document.MIME_TYPE_DIR) {
                            if (depth < Deepest) todo += id to depth + 1
                        } else if (type.lowercase() in Shown) {
                            out += DocumentsContract.buildDocumentUriUsingTree(root, id)
                        }
                    }
                }
            }
        }
        return if (read) out else null
    }
}
