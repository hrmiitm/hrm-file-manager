package com.hrm.filemanager.data

import android.content.ClipData
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Environment
import android.util.Base64
import androidx.core.content.FileProvider
import com.hrm.filemanager.data.model.ClipboardItem
import java.io.File

/** Image and file clips travel as base64 data URLs; this turns them back into something Android can use. */
object ClipMedia {

    fun bytes(item: ClipboardItem): ByteArray? {
        if (!item.content.startsWith("data:")) return null
        return try {
            Base64.decode(item.content.substringAfter(','), Base64.DEFAULT)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    /** A clip that pastes as a picture, not as base64 text. */
    fun imageClip(context: Context, item: ClipboardItem, label: String): ClipData? {
        if (item.path != null) {
            val shared = File(item.path).takeIf { it.isFile } ?: return null
            return ClipData.newUri(context.contentResolver, label, FileProvider.getUriForFile(context, "${context.packageName}.provider", shared))
        }
        val data = bytes(item) ?: return null
        val dir = File(context.cacheDir, "clips").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() } // Only the current clip can be pasted.
        val file = File(dir, safeName(item, "png"))
        file.writeBytes(data)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
        return ClipData.newUri(context.contentResolver, label, uri)
    }

    fun preview(item: ClipboardItem, maxSize: Int = 480): Bitmap? {
        val data = if (item.path == null) bytes(item) ?: return null else null
        fun decode(options: BitmapFactory.Options): Bitmap? =
            if (data != null) BitmapFactory.decodeByteArray(data, 0, data.size, options) else BitmapFactory.decodeFile(item.path, options)

        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        decode(options)
        options.inSampleSize = maxOf(1, maxOf(options.outWidth, options.outHeight) / maxSize)
        options.inJustDecodeBounds = false
        return decode(options)
    }

    /** Saves the clip to the Download folder without replacing anything. Returns null if it has no data. */
    fun saveToDownloads(item: ClipboardItem): File? {
        val data = bytes(item) ?: return null
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).apply { mkdirs() }
        val target = File(dir, safeName(item, "bin")).freeName()
        target.writeBytes(data)
        return target
    }

    /** The name comes from a browser on the network, so keep only its last part. */
    private fun safeName(item: ClipboardItem, defaultExt: String): String {
        val name = File(item.fileName.orEmpty().replace('\\', '/')).name
        return if (name.isBlank() || name == "." || name == "..") "clip_${item.timestamp}.$defaultExt" else name
    }
}
