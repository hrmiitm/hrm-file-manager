package com.hrm.filemanager.data

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import android.system.Os
import android.webkit.MimeTypeMap
import com.hrm.filemanager.data.model.ClipboardItem
import com.hrm.filemanager.data.model.ClipboardType
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CancellationException

/** Takes in what other apps share with "Send to laptop". Files are streamed to disk, so any size works. */
class IncomingShare(private val context: Context) {

    /** Called with the file being copied, the bytes copied so far and its size (0 if unknown); return false to cancel. */
    fun interface Progress {
        fun report(name: String, done: Long, total: Long): Boolean
    }

    /** Copies the files to Download/HRM_Shared. Many files become one clip, which the laptop saves as a ZIP. */
    fun receive(uris: List<Uri>, progress: Progress): List<ClipboardItem> {
        val shared = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), FOLDER)
        val isMany = uris.size > MANY
        val folder = if (isMany) File(shared, "${uris.size} files").freeName() else shared
        val copied = copyAll(uris, folder) { copy(it, folder, progress) }
        if (!isMany) return copied.map { clipFor(it) }
        return listOf(
            ClipboardItem(
                type = ClipboardType.FILE, content = "", path = folder.path, fileName = "${uris.size} files",
                sizeBytes = folder.listFiles()?.sumOf { it.length() } ?: 0L
            )
        )
    }

    /** Text too long for the clipboard history is kept as a file. */
    fun textClip(text: String): ClipboardItem {
        val clip = ClipboardItem.fromDeviceText(text)
        if (!clip.isLarge) return clip
        val shared = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), FOLDER)
        return clipFor(save(text.byteInputStream(), shared, "Text.txt") { true })
    }

    private fun clipFor(file: File): ClipboardItem {
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase())
        return ClipboardItem(
            type = if (mime?.startsWith("image/") == true) ClipboardType.IMAGE else ClipboardType.FILE,
            content = "", path = file.path, fileName = file.name, sizeBytes = file.length()
        )
    }

    private fun copy(uri: Uri, folder: File, progress: Progress): File {
        val (name, size) = describe(uri)
        if (size > Environment.getExternalStorageDirectory().usableSpace) throw IOException("Not enough free space for $name")
        val descriptor = context.contentResolver.openAssetFileDescriptor(uri, "r") ?: throw IOException("Could not open $name")
        return descriptor.use {
            // Another app could name something here that only this app may read, and have it copied to a public folder.
            val source = try { Os.readlink("/proc/self/fd/${it.parcelFileDescriptor.fd}") } catch (_: Exception) { "" }
            val openedByUs = uri.scheme == ContentResolver.SCHEME_FILE ||
                uri.authority?.substringAfterLast('@') == "${context.packageName}.provider"
            if (isPrivate(source) || (openedByUs && !isSharedStorage(source))) throw IOException("This file cannot be shared")
            it.createInputStream().use { input ->
                save(input, folder, name) { done -> progress.report(name, done, size) }
            }
        }
    }

    private fun isPrivate(path: String): Boolean {
        val own = listOf(context.applicationInfo.dataDir, context.filesDir.parentFile?.canonicalPath, "/data/data/${context.packageName}")
        return own.any { it != null && path.startsWith("$it/") }
    }

    private fun describe(uri: Uri): Pair<String, Long> {
        var name = uri.lastPathSegment
        var size = 0L
        if (uri.scheme == ContentResolver.SCHEME_CONTENT) {
            try {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
                    if (it.moveToFirst()) {
                        name = it.getString(0) ?: name
                        size = it.getLong(1)
                    }
                }
            } catch (_: Exception) {
                // Some apps do not answer. The file itself may still be readable.
            }
        }
        val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(context.contentResolver.getType(uri))
        return safeName(name, extension) to size
    }

    companion object {
        const val FOLDER = "HRM_Shared"
        private const val MANY = 10

        /** Android allows 255 bytes. This leaves room for " (1)" and an extension. */
        private const val MAX_NAME_BYTES = 200

        /** Where the user's files are, unlike /data, /proc or /dev. */
        internal fun isSharedStorage(path: String) =
            listOf("/storage/", "/mnt/", "/data/media/").any { path.startsWith(it) }

        /** All or nothing: after a cancelled share, half of the files would stay behind with nothing pointing to them. */
        internal fun <T> copyAll(sources: List<T>, folder: File, copy: (T) -> File): List<File> {
            val copied = mutableListOf<File>()
            try {
                sources.forEach { copied.add(copy(it)) }
                return copied
            } catch (e: Exception) {
                copied.forEach { it.delete() }
                folder.delete() // Does nothing unless it is empty.
                throw e
            }
        }

        /** The name comes from another app, so keep only its last part and add a missing extension. */
        internal fun safeName(name: String?, extension: String?): String {
            val clean = name.orEmpty().replace('\\', '/').substringAfterLast('/')
                .map { if (it.code < 32 || it in ":*?\"<>|") '_' else it }.joinToString("").trim().trimStart('.')
            val full = clean.ifEmpty { "shared" }
            val end = full.substringAfterLast('.', "").let { if (it.isEmpty() || it.length > 10) "" else ".$it" }
            var stem = full.removeSuffix(end)
            while ((stem + end).toByteArray().size > MAX_NAME_BYTES) stem = stem.dropLast(if (stem.last().isLowSurrogate()) 2 else 1)
            val base = stem + end
            return if (extension != null && !base.contains('.')) "$base.$extension" else base
        }

        /** Writes under a hidden name first, so a cancelled copy never looks like a finished file. */
        internal fun save(input: InputStream, folder: File, name: String, onBytes: (Long) -> Boolean): File {
            if (!folder.mkdirs() && !folder.isDirectory) throw IOException("Could not write to ${folder.path}")
            val part = File.createTempFile(".incoming-", ".part", folder)
            try {
                part.outputStream().use { out ->
                    val buffer = ByteArray(256 * 1024)
                    var done = 0L
                    while (true) {
                        if (!onBytes(done)) throw CancellationException("Cancelled")
                        val read = input.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                        done += read
                    }
                }
                val target = File(folder, name).freeName()
                if (!part.renameTo(target)) throw IOException("Could not save $name")
                return target
            } finally {
                part.delete()
            }
        }
    }
}
