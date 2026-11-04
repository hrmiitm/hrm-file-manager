package com.hrm.filemanager.data.repository

import android.os.StatFs
import com.hrm.filemanager.data.model.FileCategory
import com.hrm.filemanager.data.model.FileItem
import com.hrm.filemanager.data.model.StorageVolumeInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/**
 * Storage statistics for a specific category of files.
 */
data class StorageCategoryStat(
    val category: FileCategory,
    val totalBytes: Long,
    val fileCount: Int,
    val formattedTotalSize: String = StorageVolumeInfo.formatSize(totalBytes)
) {
    /**
     * Display name for the file category.
     */
    val title: String
        get() = when (category) {
            FileCategory.IMAGE -> "Images"
            FileCategory.VIDEO -> "Videos"
            FileCategory.AUDIO -> "Audio"
            FileCategory.DOCUMENT -> "Documents"
            FileCategory.ARCHIVE -> "Archives"
            FileCategory.APK -> "APKs & Apps"
            FileCategory.CODE -> "Code & Text"
            FileCategory.DIRECTORY -> "Folders"
            FileCategory.OTHER -> "Other Files"
        }

    /**
     * Backward-compatible alias for [formattedTotalSize].
     */
    val formattedSize: String
        get() = formattedTotalSize
}

/**
 * Complete analytics report for a storage volume.
 */
data class StorageAnalyticsReport(
    val totalStorageBytes: Long,
    val usedStorageBytes: Long,
    val freeStorageBytes: Long,
    val categories: List<StorageCategoryStat>,
    val largeFiles: List<FileItem>,
    val rootPath: String = ""
) {
    val totalBytes: Long
        get() = totalStorageBytes

    val usedBytes: Long
        get() = usedStorageBytes

    val freeBytes: Long
        get() = freeStorageBytes

    val usedPercentage: Float
        get() = if (totalStorageBytes > 0) ((usedStorageBytes.toDouble() / totalStorageBytes.toDouble()) * 100.0).toFloat().coerceIn(0f, 100f) else 0f
}

/**
 * Scans and aggregates storage consumption by category, finds large files (>100MB),
 * and detects exact duplicates by size and cryptographic hash.
 */
class StorageAnalyticsRepository {

    /**
     * Analyzes storage usage under [rootPath], categorizing all files and isolating large files (>100MB).
     */
    suspend fun analyzeStorage(rootPath: String): StorageAnalyticsReport = withContext(Dispatchers.IO) {
        val root = File(rootPath)

        // Calculate volume space
        val (totalBytes, freeBytes) = try {
            if (root.exists()) {
                val stat = StatFs(root.absolutePath)
                val total = stat.blockCountLong * stat.blockSizeLong
                val free = stat.availableBlocksLong * stat.blockSizeLong
                Pair(total, free)
            } else {
                Pair(0L, 0L)
            }
        } catch (_: Throwable) {
            Pair(root.totalSpace, root.freeSpace)
        }
        val usedBytes = (totalBytes - freeBytes).coerceAtLeast(0L)

        val categoryBytes = mutableMapOf<FileCategory, Long>()
        val categoryCounts = mutableMapOf<FileCategory, Int>()
        val largeFiles = mutableListOf<FileItem>()

        val threshold100MB = 100L * 1024L * 1024L // 100 MB threshold

        try {
            root.walkTopDown().maxDepth(15).filter { it.isFile }.forEach { file ->
                val len = file.length()
                val item = FileItem.fromFile(file)
                val cat = item.fileCategory

                categoryBytes[cat] = (categoryBytes[cat] ?: 0L) + len
                categoryCounts[cat] = (categoryCounts[cat] ?: 0) + 1

                if (len >= threshold100MB) {
                    largeFiles.add(item)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        val allCategories = listOf(
            FileCategory.IMAGE,
            FileCategory.VIDEO,
            FileCategory.AUDIO,
            FileCategory.DOCUMENT,
            FileCategory.ARCHIVE,
            FileCategory.APK,
            FileCategory.CODE,
            FileCategory.OTHER
        )

        val statList = allCategories.map { cat ->
            val bytes = categoryBytes[cat] ?: 0L
            val count = categoryCounts[cat] ?: 0
            StorageCategoryStat(
                category = cat,
                totalBytes = bytes,
                fileCount = count,
                formattedTotalSize = StorageVolumeInfo.formatSize(bytes)
            )
        }

        val sortedLargeFiles = largeFiles.sortedByDescending { it.size }

        StorageAnalyticsReport(
            totalStorageBytes = totalBytes,
            usedStorageBytes = usedBytes,
            freeStorageBytes = freeBytes,
            categories = statList,
            largeFiles = sortedLargeFiles,
            rootPath = rootPath
        )
    }

    /**
     * Identifies duplicate files under [rootPath].
     * Optimization: Filters by file size first, then calculates cryptographic streaming hashes
     * only for size candidates to prevent unnecessary I/O.
     */
    fun findDuplicates(rootPath: String): Flow<Map<String, List<FileItem>>> = flow {
        val root = File(rootPath)
        if (!root.exists() || !root.isDirectory) {
            emit(emptyMap())
            return@flow
        }

        // Step 1: Group files by byte size (> 0 B)
        val sizeMap = mutableMapOf<Long, MutableList<File>>()
        root.walkTopDown().maxDepth(12).filter { it.isFile && it.length() > 0L }.forEach { file ->
            val size = file.length()
            val list = sizeMap.getOrPut(size) { mutableListOf() }
            list.add(file)
        }

        // Filter only sizes with 2 or more files
        val candidateGroups = sizeMap.filter { it.value.size > 1 }

        // Step 2: Compute streaming hash for candidates
        val hashMap = mutableMapOf<String, MutableList<FileItem>>()
        val buffer = ByteArray(64 * 1024)

        for ((_, fileList) in candidateGroups) {
            for (file in fileList) {
                try {
                    val digest = MessageDigest.getInstance("SHA-256")
                    FileInputStream(file).use { fis ->
                        var read: Int
                        while (fis.read(buffer).also { read = it } > 0) {
                            digest.update(buffer, 0, read)
                        }
                    }
                    val hash = digest.digest().joinToString("") { "%02x".format(it) }
                    val group = hashMap.getOrPut(hash) { mutableListOf() }
                    group.add(FileItem.fromFile(file))
                } catch (_: Exception) {
                    // Ignore unreadable or locked files
                }
            }
        }

        // Filter groups that have actual duplicate items (size > 1)
        val actualDuplicates = hashMap.filter { it.value.size > 1 }
        emit(actualDuplicates)
    }.flowOn(Dispatchers.IO)
}
