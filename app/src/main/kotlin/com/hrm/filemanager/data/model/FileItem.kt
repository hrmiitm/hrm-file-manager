package com.hrm.filemanager.data.model

import android.webkit.MimeTypeMap
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * High-level categories for categorizing storage files.
 */
enum class FileCategory {
    IMAGE,
    VIDEO,
    AUDIO,
    DOCUMENT,
    ARCHIVE,
    APK,
    CODE,
    OTHER,
    DIRECTORY
}

/**
 * Sorting options for file listing.
 */
enum class SortOption {
    NAME_ASC,
    NAME_DESC,
    DATE_ASC,
    DATE_DESC,
    SIZE_ASC,
    SIZE_DESC,
    TYPE_ASC,
    TYPE_DESC
}

/**
 * Information regarding a mounted storage volume (internal storage, SD card, OTG).
 */
data class StorageVolumeInfo(
    val name: String,
    val path: String,
    val totalBytes: Long,
    val freeBytes: Long,
    val usedBytes: Long,
    val isRemovable: Boolean = false,
    val isEmulated: Boolean = true
) {
    val usedPercentage: Float
        get() = if (totalBytes > 0) ((usedBytes.toDouble() / totalBytes.toDouble()) * 100.0).toFloat().coerceIn(0f, 100f) else 0f

    val formattedTotal: String
        get() = formatSize(totalBytes)

    val formattedFree: String
        get() = formatSize(freeBytes)

    val formattedUsed: String
        get() = formatSize(usedBytes)

    companion object {
        /**
         * Formats bytes into human-readable size strings (e.g. "12.4 MB", "1.5 GB").
         */
        fun formatSize(bytes: Long): String {
            if (bytes <= 0) return "0 B"
            val units = arrayOf("B", "KB", "MB", "GB", "TB", "PB")
            val digitGroups = (Math.log10(bytes.toDouble()) / Math.log10(1024.0)).toInt().coerceIn(0, units.size - 1)
            if (digitGroups == 0) return "$bytes B"
            val value = bytes / Math.pow(1024.0, digitGroups.toDouble())
            return String.format(Locale.US, "%.1f %s", value, units[digitGroups])
        }
    }
}

/**
 * Representation of a file or directory item.
 */
data class FileItem(
    val name: String,
    val path: String,
    val size: Long,
    val lastModified: Long,
    val isDirectory: Boolean,
    val mimeType: String? = null,
    val extension: String = "",
    val isHidden: Boolean = false,
    val canRead: Boolean = true,
    val canWrite: Boolean = true,
    val itemCount: Int = 0
) {
    val formattedSize: String
        get() = if (isDirectory) {
            if (itemCount == 1) "1 item" else "$itemCount items"
        } else {
            StorageVolumeInfo.formatSize(size)
        }

    val formattedDate: String
        get() {
            val df = SimpleDateFormat("MMM d, yyyy HH:mm", Locale.getDefault())
            return df.format(Date(lastModified))
        }

    val fileCategory: FileCategory
        get() = when {
            isDirectory -> FileCategory.DIRECTORY
            extension.lowercase(Locale.ROOT) in IMAGE_EXTENSIONS -> FileCategory.IMAGE
            extension.lowercase(Locale.ROOT) in VIDEO_EXTENSIONS -> FileCategory.VIDEO
            extension.lowercase(Locale.ROOT) in AUDIO_EXTENSIONS -> FileCategory.AUDIO
            extension.lowercase(Locale.ROOT) in DOCUMENT_EXTENSIONS -> FileCategory.DOCUMENT
            extension.lowercase(Locale.ROOT) in ARCHIVE_EXTENSIONS -> FileCategory.ARCHIVE
            extension.lowercase(Locale.ROOT) in APK_EXTENSIONS -> FileCategory.APK
            extension.lowercase(Locale.ROOT) in CODE_EXTENSIONS -> FileCategory.CODE
            else -> FileCategory.OTHER
        }

    companion object {
        val IMAGE_EXTENSIONS = setOf(
            "jpg", "jpeg", "png", "gif", "webp", "bmp", "svg", "heic", "heif", "ico", "tiff", "tif", "raw"
        )
        val VIDEO_EXTENSIONS = setOf(
            "mp4", "mkv", "avi", "mov", "webm", "flv", "3gp", "wmv", "m4v", "ts", "vob", "mpg", "mpeg"
        )
        val AUDIO_EXTENSIONS = setOf(
            "mp3", "wav", "flac", "ogg", "m4a", "aac", "wma", "opus", "mid", "midi", "amr", "aiff"
        )
        val DOCUMENT_EXTENSIONS = setOf(
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "rtf", "odt", "csv", "epub", "pages", "numbers", "key"
        )
        val ARCHIVE_EXTENSIONS = setOf(
            "zip", "rar", "7z", "tar", "gz", "bz2", "xz", "tgz", "tbz2", "iso", "cab"
        )
        val APK_EXTENSIONS = setOf(
            "apk", "xapk", "apks", "aab"
        )
        val CODE_EXTENSIONS = setOf(
            "kt", "kts", "java", "py", "js", "jsx", "ts", "tsx", "html", "htm", "css", "scss", "sass",
            "json", "xml", "c", "cpp", "cc", "cxx", "h", "hpp", "rs", "go", "sh", "bash", "zsh",
            "sql", "php", "rb", "swift", "dart", "yaml", "yml", "gradle", "properties", "md"
        )

        fun fromFile(file: File): FileItem {
            val isDir = file.isDirectory
            val itemsCount = if (isDir) (file.list()?.size ?: 0) else 0
            val ext = if (isDir) "" else file.extension.lowercase(Locale.ROOT)
            val mime = if (isDir) null else {
                if (ext.isNotEmpty()) {
                    try {
                        MimeTypeMap.getSingleton()?.getMimeTypeFromExtension(ext)
                    } catch (_: Throwable) {
                        null
                    }
                } else null
            }

            return FileItem(
                name = file.name,
                path = file.absolutePath,
                size = if (isDir) 0L else file.length(),
                lastModified = file.lastModified(),
                isDirectory = isDir,
                mimeType = mime,
                extension = ext,
                isHidden = file.name.startsWith(".") || (try { file.isHidden } catch (_: Throwable) { false }),
                canRead = file.canRead(),
                canWrite = file.canWrite(),
                itemCount = itemsCount
            )
        }
    }
}
