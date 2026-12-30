package com.hrm.filemanager.data

import com.hrm.filemanager.data.model.FileCategory
import com.hrm.filemanager.data.model.FileItem
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.apache.commons.compress.archivers.zip.ZipFile
import java.io.File
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CancellationException

/** This file, or "name (1).ext" and so on, so that writing to it never replaces anything. */
fun File.freeName(): File {
    if (!exists()) return this
    val ext = if (extension.isEmpty()) "" else ".$extension"
    return generateSequence(1) { it + 1 }
        .map { File(parentFile, "$nameWithoutExtension ($it)$ext") }
        .first { !it.exists() }
}

/** Reads, extracts and creates ZIP archives. Handles archives and entries over 4 GB (ZIP64). */
object ZipTools {

    /** One file or folder directly inside a folder of an archive. [path] is its full path in the archive. */
    data class Item(
        val name: String,
        val path: String,
        val isDirectory: Boolean,
        val size: Long = 0L,
        val modified: Long = 0L,
        /** Not compressed, so it can be read from any position at once. */
        val isStored: Boolean = false,
        val itemCount: Int = 0
    )

    /** Called with bytes done, total bytes and the current file; return false to cancel. */
    fun interface Progress {
        fun report(done: Long, total: Long, current: String): Boolean
    }

    private const val PASSWORD_MESSAGE = "This archive is password-protected or uses an unsupported format"

    private fun open(zip: File): ZipFile = try {
        ZipFile.builder().setFile(zip).get()
    } catch (e: IOException) {
        throw IOException("This is not a valid ZIP file", e)
    }

    private fun cleanPath(path: String) = path.replace('\\', '/').trim('/')

    /** Lists one folder of the archive ("" is the top), including folders that have no entry of their own. */
    fun list(zip: File, folder: String): List<Item> = open(zip).use { archive ->
        val prefix = cleanPath(folder).let { if (it.isEmpty()) "" else "$it/" }
        val files = mutableListOf<Item>()
        val folders = linkedMapOf<String, MutableSet<String>>()
        for (entry in archive.entries) {
            val path = cleanPath(entry.name)
            if (path.isEmpty() || !path.startsWith(prefix) || path.length == prefix.length) continue
            val rest = path.substring(prefix.length)
            val name = rest.substringBefore('/')
            if (rest.contains('/') || entry.isDirectory) {
                val children = folders.getOrPut(name) { mutableSetOf() }
                if (rest.contains('/')) children.add(rest.substringAfter('/').substringBefore('/'))
            } else {
                files += Item(
                    name, path, false, entry.size.coerceAtLeast(0L), entry.time.coerceAtLeast(0L),
                    isStored = entry.method == ZipArchiveEntry.STORED
                )
            }
        }
        val byName = compareBy<Item> { it.name.lowercase() }
        folders.map { (name, children) -> Item(name, prefix + name, true, itemCount = children.size) }.sortedWith(byName) +
            files.sortedWith(byName)
    }

    fun find(zip: File, path: String): Item? = open(zip).use { archive ->
        archive.entries.asSequence().firstOrNull { !it.isDirectory && cleanPath(it.name) == cleanPath(path) }?.let {
            Item(
                it.name.substringAfterLast('/'), cleanPath(it.name), false, it.size.coerceAtLeast(0L),
                it.time.coerceAtLeast(0L), it.method == ZipArchiveEntry.STORED
            )
        }
    }

    /** Opens a file inside the archive at [start]. A compressed file has to be unpacked up to that point first. */
    fun openEntry(zip: File, path: String, start: Long = 0L): InputStream {
        val archive = open(zip)
        try {
            val entry = archive.entries.asSequence().firstOrNull { !it.isDirectory && cleanPath(it.name) == cleanPath(path) }
                ?: throw IOException("Not found in this archive")
            if (!archive.canReadEntryData(entry)) throw IOException(PASSWORD_MESSAGE)
            if (entry.method == ZipArchiveEntry.STORED && entry.dataOffset > 0) {
                val offset = entry.dataOffset + start
                archive.close()
                return FileInputStream(zip).apply { channel.position(offset) }
            }
            val stream = archive.getInputStream(entry)
            val skipped = ByteArray(64 * 1024)
            var left = start
            while (left > 0) {
                val read = stream.read(skipped, 0, minOf(left, skipped.size.toLong()).toInt())
                if (read < 0) break
                left -= read
            }
            return object : FilterInputStream(stream) {
                override fun close() {
                    super.close()
                    archive.close()
                }
            }
        } catch (e: Exception) {
            archive.close()
            throw e
        }
    }

    /**
     * Extracts files into [targetDir]. With no [paths] everything goes into a new folder named after the
     * archive; otherwise each chosen file or folder is placed directly in [targetDir]. Nothing that exists
     * is replaced, and everything written so far is removed when it fails or is cancelled.
     *
     * Returns what was created: the new folder, or the chosen items.
     */
    fun extract(zip: File, targetDir: File, paths: List<String>? = null, progress: Progress): List<File> {
        val created = linkedMapOf<String, File>()
        open(zip).use { archive ->
            val chosen = paths?.map { cleanPath(it) }?.filter { it.isNotEmpty() }
            val wholeTarget = if (chosen == null) File(targetDir, zip.nameWithoutExtension).freeName() else null
            // Each entry with the chosen item it belongs to.
            val work = archive.entries.asSequence().mapNotNull { entry ->
                val path = cleanPath(entry.name)
                val owner = if (chosen == null) "" else chosen.firstOrNull { path == it || path.startsWith("$it/") }
                if (path.isEmpty() || owner == null) null else Triple(entry, path, owner)
            }.toList()
            if (work.isEmpty()) throw IOException("There is nothing to extract")
            if (work.any { !it.first.isDirectory && !archive.canReadEntryData(it.first) }) throw IOException(PASSWORD_MESSAGE)

            val total = work.sumOf { it.first.size.coerceAtLeast(0L) }
            if (total > targetDir.usableSpace) throw IOException("Not enough free space to extract this archive")

            try {
                var done = 0L
                val buffer = ByteArray(128 * 1024)
                for ((entry, path, owner) in work) {
                    val base = created.getOrPut(owner) {
                        (wholeTarget ?: File(targetDir, owner.substringAfterLast('/')).also { requireInside(targetDir, it) }.freeName())
                            .also { if (wholeTarget != null) it.mkdirs() }
                    }
                    val inner = if (chosen == null) path else path.removePrefix(owner).trimStart('/')
                    val dest = if (inner.isEmpty()) base else File(base, inner).also { requireInside(base, it) }
                    if (entry.isDirectory) {
                        dest.mkdirs()
                        continue
                    }
                    dest.parentFile?.mkdirs()
                    var written = 0L
                    archive.getInputStream(entry).use { input ->
                        dest.outputStream().use { out ->
                            while (true) {
                                if (!progress.report(done, total, dest.name)) throw CancellationException("Cancelled")
                                val read = input.read(buffer)
                                if (read < 0) break
                                written += read
                                // A "zip bomb" unpacks to far more than it declares.
                                if (entry.size >= 0 && written > entry.size) throw IOException("This archive is damaged")
                                out.write(buffer, 0, read)
                                done += read
                            }
                        }
                    }
                    if (entry.time > 0) dest.setLastModified(entry.time)
                }
                progress.report(total, total, "")
            } catch (e: Exception) {
                created.values.forEach { it.deleteRecursively() }
                throw e
            }
        }
        return created.values.toList()
    }

    /** Zip Slip defence: an entry such as "../../x" must not be written outside the target folder. */
    private fun requireInside(dir: File, file: File) {
        if (!file.canonicalPath.startsWith(dir.canonicalPath + File.separator)) {
            throw SecurityException("Blocked an unsafe path in this archive: ${file.name}")
        }
    }

    /** Puts [sources] into a new archive at [target], or next to it if that name is taken. Returns the archive. */
    fun compress(sources: List<File>, target: File, progress: Progress): File {
        val part = File.createTempFile(".zip-", ".part", target.parentFile)
        try {
            val work = sources.filter { it.exists() }.flatMap { source ->
                val base = source.parentFile ?: source
                source.walkTopDown().filter { it != part }.map { it to it.relativeTo(base).path.replace('\\', '/') }.toList()
            }
            if (work.isEmpty()) throw IOException("There is nothing to compress")
            val total = work.sumOf { if (it.first.isFile) it.first.length() else 0L }
            var done = 0L
            val buffer = ByteArray(128 * 1024)
            ZipArchiveOutputStream(part).use { out ->
                for ((file, name) in work) {
                    if (file.isDirectory) {
                        out.putArchiveEntry(ZipArchiveEntry("$name/").apply { time = file.lastModified() })
                        out.closeArchiveEntry()
                        continue
                    }
                    out.putArchiveEntry(ZipArchiveEntry(name).apply {
                        time = file.lastModified()
                        size = file.length()
                        method = if (isAlreadyCompressed(file)) ZipArchiveEntry.STORED else ZipArchiveEntry.DEFLATED
                    })
                    file.inputStream().use { input ->
                        while (true) {
                            if (!progress.report(done, total, file.name)) throw CancellationException("Cancelled")
                            val read = input.read(buffer)
                            if (read < 0) break
                            out.write(buffer, 0, read)
                            done += read
                        }
                    }
                    out.closeArchiveEntry()
                }
            }
            progress.report(total, total, "")
            val dest = target.freeName()
            if (!part.renameTo(dest)) throw IOException("Could not save ${dest.name}")
            return dest
        } catch (e: Exception) {
            part.delete()
            throw e
        }
    }

    /** Squeezing these again saves nothing, and storing them as they are lets videos in a ZIP be skipped through. */
    private fun isAlreadyCompressed(file: File): Boolean = when (FileItem.fromFile(file).fileCategory) {
        FileCategory.VIDEO, FileCategory.ARCHIVE, FileCategory.APK -> true
        FileCategory.IMAGE -> file.extension.lowercase() !in setOf("bmp", "svg", "tif", "tiff", "raw")
        FileCategory.AUDIO -> file.extension.lowercase() !in setOf("wav", "aiff", "mid", "midi")
        else -> false
    }
}
