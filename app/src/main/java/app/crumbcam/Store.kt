// SPDX-License-Identifier: LicenseRef-MITNC-1.0
package app.crumbcam

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.*
import android.net.Uri
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

data class Item(val uri: Uri, val id: Long, val type: String, val taken: Long, val name: String) {
    val isVideo get() = type.startsWith("video/")
    val isGif get() = type == "image/gif"
}

/** Everything is written straight to the phone's own gallery, in DCIM/Crumbcam. */
class Store(private val ctx: Context) {
    private val cr = ctx.contentResolver
    private val negatives = File(ctx.filesDir, "negatives").apply { mkdirs() }

    private fun create(type: String, ext: String, taken: Long): Uri {
        val v = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "Crumb_" + SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date(taken)) + "." + ext)
            put(MediaStore.MediaColumns.MIME_TYPE, type); put(MediaStore.MediaColumns.RELATIVE_PATH, FOLDER)
            put(MediaStore.MediaColumns.DATE_TAKEN, taken); put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val root = if (type.startsWith("video/")) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        return cr.insert(root, v) ?: error("The phone's gallery refused a new file")
    }

    private fun publish(u: Uri) { cr.update(u, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) }

    private fun <T> file(type: String, ext: String, taken: Long, write: (Uri) -> T): Uri {
        val u = create(type, ext, taken)
        try { write(u); publish(u); return u } catch (e: Throwable) { cr.delete(u, null, null); throw e }
    }

    fun photo(b: Bitmap, c: Camera, scale: Int, negative: Bitmap?, taken: Long = System.currentTimeMillis()): Uri {
        val u = file("image/jpeg", "jpg", taken) { u -> cr.openOutputStream(u)!!.use { enlarge(b, scale).compress(Bitmap.CompressFormat.JPEG, 95, it) }; tag(u, c, taken) }
        if (negative != null) File(negatives, "${ContentUris.parseId(u)}.jpg").outputStream().use { negative.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        return u
    }

    private fun tag(u: Uri, c: Camera, taken: Long) = cr.openFileDescriptor(u, "rw")!!.use {
        ExifInterface(it.fileDescriptor).apply {
            val d = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(Date(taken))
            setAttribute(ExifInterface.TAG_MAKE, "Crumbcam"); setAttribute(ExifInterface.TAG_MODEL, c.name)
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, d); setAttribute(ExifInterface.TAG_DATETIME, d)
            setAttribute(ExifInterface.TAG_SOFTWARE, "Crumbcam"); saveAttributes()
        }
    }

    fun gif(frames: List<Bitmap>, delayMs: Int): Uri = file("image/gif", "gif", System.currentTimeMillis()) { u ->
        val w = frames[0].width; val h = frames[0].height
        cr.openOutputStream(u)!!.buffered().use { o ->
            val g = Gif(o, w, h, delayMs); val px = IntArray(w * h)
            frames.forEach { it.getPixels(px, 0, w, 0, 0, w, h); g.frame(px) }
            g.finish()
        }
    }

    /** [write] gets an open file descriptor and says whether the result is usable. */
    fun video(taken: Long = System.currentTimeMillis(), write: (java.io.FileDescriptor) -> Boolean): Uri? =
        runCatching { file("video/mp4", "mp4", taken) { u -> cr.openFileDescriptor(u, "rw")!!.use { check(write(it.fileDescriptor)) { "Unfinished video" } } } }.getOrNull()

    /** For live recording, where the file stays open between two separate calls. */
    inner class OpenVideo {
        private val uri = create("video/mp4", "mp4", System.currentTimeMillis())
        private val pfd = cr.openFileDescriptor(uri, "rw")!!
        val fd: java.io.FileDescriptor get() = pfd.fileDescriptor
        fun close(ok: Boolean): Uri? { pfd.close(); return if (ok) { publish(uri); uri } else { cr.delete(uri, null, null); null } }
    }

    fun items(): List<Item> {
        val list = ArrayList<Item>()
        for (root in listOf(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)) {
            cr.query(root, arrayOf("_id", "mime_type", "datetaken", "date_added", "_display_name"), "relative_path LIKE ?", arrayOf("$FOLDER%"), null)?.use { q ->
                while (q.moveToNext()) {
                    val id = q.getLong(0)
                    list += Item(ContentUris.withAppendedId(root, id), id, q.getString(1) ?: "", q.getLong(2).takeIf { it > 0 } ?: (q.getLong(3) * 1000), q.getString(4) ?: "")
                }
            }
        }
        return list.sortedByDescending { it.taken }
    }

    fun delete(i: Item) { cr.delete(i.uri, null, null); if (!i.isVideo) negative(i)?.delete() }
    fun negative(i: Item): File? = File(negatives, "${i.id}.jpg").takeIf { !i.isVideo && it.exists() }
    fun negativeBytes() = negatives.listFiles()?.sumOf { it.length() } ?: 0L
    fun clearNegatives() { negatives.listFiles()?.forEach { it.delete() } }

    /** Upright bitmap no larger than [max] on its long side. */
    fun load(u: Uri, max: Int = 2048): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(cr, u)) { d, info, _ ->
        val k = max.toFloat() / maxOf(info.size.width, info.size.height)
        if (k < 1f) d.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1))
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }

    /** When the original was taken, so converted pictures sort next to it. */
    fun takenAt(u: Uri): Long? = runCatching {
        cr.openInputStream(u)!!.use { ExifInterface(it).getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) }?.let { SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).parse(it)?.time }
    }.getOrNull()

    companion object {
        const val FOLDER = "DCIM/Crumbcam"
        fun enlarge(b: Bitmap, k: Int) = if (k <= 1) b else Bitmap.createScaledBitmap(b, b.width * k, b.height * k, false)
    }
}
