package com.hrm.filemanager.server

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ThumbnailUtils
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import com.hrm.filemanager.data.model.FileCategory
import com.hrm.filemanager.data.model.FileItem
import java.io.File
import java.util.UUID
import java.util.concurrent.Semaphore

/** Small previews of images and videos, cached on disk, so a folder of photos does not send every original. */
object Thumbnails {
    private const val SIZE = 320

    /** Decoding needs a lot of memory, and a grid asks for dozens of thumbnails at once. */
    private val slots = Semaphore(3)

    fun get(context: Context, file: File): File? {
        val dir = File(context.cacheDir, "thumbs").apply { mkdirs() }
        val key = UUID.nameUUIDFromBytes("${file.path}|${file.lastModified()}|${file.length()}".toByteArray())
        val cached = File(dir, "$key.webp")
        if (cached.exists()) return cached

        slots.acquire()
        try {
            val bitmap = decode(file) ?: return null
            val tmp = File.createTempFile("thumb", null, dir)
            @Suppress("DEPRECATION")
            tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.WEBP, 78, it) }
            bitmap.recycle()
            return if (tmp.renameTo(cached)) cached else null
        } catch (_: Exception) {
            return null // Unsupported or damaged file: the web app shows an icon instead.
        } finally {
            slots.release()
        }
    }

    private fun decode(file: File): Bitmap? = when (FileItem.fromFile(file).fileCategory) {
        FileCategory.IMAGE ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ThumbnailUtils.createImageThumbnail(file, Size(SIZE, SIZE), null)
            } else {
                decodeSampled(file)
            }
        FileCategory.VIDEO ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ThumbnailUtils.createVideoThumbnail(file, Size(SIZE, SIZE), null)
            } else {
                @Suppress("DEPRECATION")
                ThumbnailUtils.createVideoThumbnail(file.path, MediaStore.Images.Thumbnails.MINI_KIND)
            }
        else -> null
    }

    private fun decodeSampled(file: File): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        options.inSampleSize = maxOf(1, minOf(options.outWidth, options.outHeight) / SIZE)
        options.inJustDecodeBounds = false
        return BitmapFactory.decodeFile(file.path, options)
    }
}
