package com.hrm.filemanager.data.model

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import java.util.stream.Collectors

/**
 * What a file list shows of a file, read in a single request. On Android's shared storage every
 * File.isDirectory, length() or lastModified() is a request of its own, and a sort that asks for them
 * makes tens of thousands: a camera folder of 2,700 pictures then takes 15 seconds.
 */
class FileFacts private constructor(val file: File, val isDirectory: Boolean, val size: Long, val modified: Long) {
    val name: String get() = file.name

    companion object {
        /** A file that has just gone counts as an empty one, like java.io.File does. */
        fun of(file: File): FileFacts = try {
            val read = Files.readAttributes(file.toPath(), BasicFileAttributes::class.java)
            FileFacts(file, read.isDirectory, if (read.isDirectory) 0L else read.size(), read.lastModifiedTime().toMillis())
        } catch (_: IOException) {
            FileFacts(file, false, 0L, 0L)
        } catch (_: RuntimeException) { // A name Java has no path for, or no permission
            FileFacts(file, file.isDirectory, file.length(), file.lastModified())
        }

        /** Folders first. Null when Android does not let the app read the folder. */
        fun list(folder: File, order: Comparator<FileFacts> = compareBy { it.name.lowercase() }): List<FileFacts>? =
            folder.listFiles()?.let { ofAll(it.asList()) }?.sortedWith(compareBy<FileFacts> { !it.isDirectory }.then(order))

        /**
         * Everything below [root] that [keep] wants, going only into folders that [enter] allows.
         * [onProgress] is called often, and may throw to stop.
         */
        fun walk(root: File, enter: (File) -> Boolean, onProgress: () -> Unit, keep: (File) -> Boolean): List<FileFacts> {
            val kept = mutableListOf<FileFacts>()
            var folders = listOf(root)
            while (folders.isNotEmpty()) {
                val next = mutableListOf<File>()
                for (some in folders.chunked(200)) {
                    onProgress()
                    val files = some.parallelStream().map { it.listFiles().orEmpty() }.collect(Collectors.toList())
                    for (part in files.flatMap { it.asList() }.chunked(2000)) {
                        onProgress()
                        for (facts in ofAll(part)) {
                            if (keep(facts.file)) kept += facts
                            if (facts.isDirectory && enter(facts.file)) next += facts.file
                        }
                    }
                }
                folders = next
            }
            return kept
        }

        /** Android answers each request slowly, but several at the same time. */
        private fun ofAll(files: List<File>): List<FileFacts> =
            if (files.size < 100) files.map(::of) else files.parallelStream().map(::of).collect(Collectors.toList())
    }
}
