package com.hrm.filemanager.data.repository

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import androidx.core.content.ContextCompat
import com.hrm.filemanager.data.model.FileCategory
import com.hrm.filemanager.data.model.FileItem
import com.hrm.filemanager.data.model.OperationProgress
import com.hrm.filemanager.data.model.SortOption
import com.hrm.filemanager.data.model.StorageVolumeInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.security.MessageDigest
import java.util.Locale

/**
 * Interface defining all file system and directory operations.
 */
interface FileManagerRepository {

    /**
     * Enumerates all mounted storage volumes (primary internal, SD cards, OTG drives).
     */
    fun getStorageVolumes(context: Context): List<StorageVolumeInfo>

    /**
     * Checks whether the application has MANAGE_EXTERNAL_STORAGE permission on Android 11+ (API 30+).
     */
    fun hasAllFilesAccess(): Boolean

    /**
     * Lists directory contents with optional hidden files, sorting, and category filters.
     */
    suspend fun listFiles(
        path: String,
        showHidden: Boolean = false,
        sortOption: SortOption = SortOption.NAME_ASC,
        categoryFilter: FileCategory? = null
    ): List<FileItem>

    /**
     * Lists the files of one category anywhere below rootPath, skipping hidden files and `Android/`.
     */
    suspend fun listCategory(
        rootPath: String,
        category: FileCategory,
        showHidden: Boolean = false,
        sortOption: SortOption = SortOption.DATE_DESC
    ): List<FileItem>

    /**
     * Returns the most recently modified files below rootPath, newest first.
     */
    suspend fun recentFiles(rootPath: String, limit: Int = 10): List<FileItem>

    /**
     * Copies files or directories with streaming I/O and real-time progress updates.
     */
    fun copyFiles(sourcePaths: List<String>, targetDir: String): Flow<OperationProgress>

    /**
     * Moves files or directories using fast atomic rename when possible, falling back to stream copy and delete.
     */
    fun moveFiles(sourcePaths: List<String>, targetDir: String): Flow<OperationProgress>

    /**
     * Deletes files or directories, optionally sending them to the hidden Recycle Bin (`.hrm_trash`).
     */
    fun deleteFiles(paths: List<String>, moveToRecycleBin: Boolean = true): Flow<OperationProgress>

    /**
     * Renames a file or folder at the given path.
     */
    suspend fun rename(path: String, newName: String): Result<FileItem>

    /**
     * Creates a new folder inside parentPath.
     */
    suspend fun createFolder(parentPath: String, name: String): Result<FileItem>

    /**
     * Creates a new file inside parentPath with optional initial content.
     */
    suspend fun createFile(parentPath: String, name: String, initialContent: String = ""): Result<FileItem>

    /**
     * Duplicates a file or directory, generating an incremented collision-free name ("file (1).txt").
     */
    suspend fun duplicate(path: String): Result<FileItem>

    /**
     * Searches for files or directories matching query within rootPath.
     */
    suspend fun search(rootPath: String, query: String, recursive: Boolean = true): List<FileItem>

    /**
     * Calculates streaming hash (MD5, SHA-1, SHA-256) of a file without OutOfMemoryError.
     */
    suspend fun getFileChecksum(path: String, algorithm: String = "MD5"): String

    /**
     * Reads up to [maxChars] characters from a text file safely.
     */
    suspend fun readFileText(path: String, maxChars: Int = 100000): String

    /**
     * Writes UTF-8 text content to the specified file path.
     */
    suspend fun writeFileText(path: String, content: String): Result<Unit>

    companion object {
        operator fun invoke(recycleBinManager: RecycleBinManager = RecycleBinManager()): FileManagerRepository =
            FileManagerRepositoryImpl(recycleBinManager)
    }
}

/**
 * Production implementation of [FileManagerRepository] handling NIO/streaming I/O,
 * progress tracking, scoped storage, and Recycle Bin delegation.
 */
class FileManagerRepositoryImpl(
    private val recycleBinManager: RecycleBinManager = RecycleBinManager()
) : FileManagerRepository {

    override fun hasAllFilesAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            true
        }
    }

    override fun getStorageVolumes(context: Context): List<StorageVolumeInfo> {
        val list = mutableListOf<StorageVolumeInfo>()
        val seenPaths = mutableSetOf<String>()

        try {
            // 1. Primary Internal Storage
            val primaryDir = Environment.getExternalStorageDirectory()
            val primaryPath = primaryDir.canonicalPath
            val primaryStats = getPathStats(primaryDir)

            list.add(
                StorageVolumeInfo(
                    name = "Internal Storage",
                    path = primaryDir.absolutePath,
                    totalBytes = primaryStats.first,
                    freeBytes = primaryStats.second,
                    usedBytes = (primaryStats.first - primaryStats.second).coerceAtLeast(0L),
                    isRemovable = false,
                    isEmulated = true
                )
            )
            seenPaths.add(primaryPath)

            // 2. StorageManager volumes (API 24+)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
                sm?.storageVolumes?.forEach { volume ->
                    val dir = getStorageVolumeDirectory(volume)
                    if (dir != null && dir.exists() && dir.canRead()) {
                        val canonical = dir.canonicalPath
                        if (!seenPaths.contains(canonical)) {
                            seenPaths.add(canonical)
                            val stats = getPathStats(dir)
                            val desc = volume.getDescription(context) ?: if (volume.isRemovable) "SD Card" else "Storage"
                            list.add(
                                StorageVolumeInfo(
                                    name = desc,
                                    path = dir.absolutePath,
                                    totalBytes = stats.first,
                                    freeBytes = stats.second,
                                    usedBytes = (stats.first - stats.second).coerceAtLeast(0L),
                                    isRemovable = volume.isRemovable,
                                    isEmulated = volume.isEmulated
                                )
                            )
                        }
                    }
                }
            }

            // 3. Fallback: ContextCompat.getExternalFilesDirs to discover removable media
            @Suppress("DEPRECATION")
            val externalDirs = ContextCompat.getExternalFilesDirs(context, null)
            for (f in externalDirs) {
                if (f != null) {
                    val root = extractRootVolumePath(f)
                    if (root != null && root.exists() && root.canRead()) {
                        val canonical = root.canonicalPath
                        if (!seenPaths.contains(canonical)) {
                            seenPaths.add(canonical)
                            val stats = getPathStats(root)
                            list.add(
                                StorageVolumeInfo(
                                    name = "Secondary Storage",
                                    path = root.absolutePath,
                                    totalBytes = stats.first,
                                    freeBytes = stats.second,
                                    usedBytes = (stats.first - stats.second).coerceAtLeast(0L),
                                    isRemovable = true,
                                    isEmulated = false
                                )
                            )
                        }
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
            if (list.isEmpty()) {
                val defaultPath = "/storage/emulated/0"
                val f = File(defaultPath)
                val stats = getPathStats(f)
                list.add(
                    StorageVolumeInfo(
                        name = "Internal Storage",
                        path = defaultPath,
                        totalBytes = stats.first,
                        freeBytes = stats.second,
                        usedBytes = (stats.first - stats.second).coerceAtLeast(0L)
                    )
                )
            }
        }
        return list
    }

    private fun getStorageVolumeDirectory(volume: StorageVolume): File? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                volume.directory
            } else {
                val method = volume.javaClass.getMethod("getPathFile")
                (method.invoke(volume) as? File) ?: run {
                    val getPathMethod = volume.javaClass.getMethod("getPath")
                    val pathStr = getPathMethod.invoke(volume) as? String
                    pathStr?.let { File(it) }
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun extractRootVolumePath(appDir: File): File? {
        var current: File? = appDir
        while (current != null) {
            if (current.parentFile?.name == "storage") {
                return current
            }
            val parent = current.parentFile
            if (parent != null && parent.name == "Android") {
                return parent.parentFile
            }
            current = parent
        }
        return null
    }

    private fun getPathStats(dir: File): Pair<Long, Long> {
        return try {
            if (dir.exists()) {
                val stat = StatFs(dir.absolutePath)
                val total = stat.blockCountLong * stat.blockSizeLong
                val free = stat.availableBlocksLong * stat.blockSizeLong
                Pair(total, free)
            } else {
                Pair(0L, 0L)
            }
        } catch (_: Throwable) {
            Pair(dir.totalSpace, dir.freeSpace)
        }
    }

    override suspend fun listFiles(
        path: String,
        showHidden: Boolean,
        sortOption: SortOption,
        categoryFilter: FileCategory?
    ): List<FileItem> = withContext(Dispatchers.IO) {
        val dir = File(path)
        if (!dir.exists() || !dir.isDirectory) return@withContext emptyList()

        val rawFiles = dir.listFiles() ?: return@withContext emptyList()

        var items = rawFiles
            .filter { showHidden || (!it.name.startsWith(".") && !it.isHidden) }
            .map { FileItem.fromFile(it) }

        if (categoryFilter != null) {
            items = items.filter { it.fileCategory == categoryFilter || it.isDirectory }
        }

        sortItems(items, sortOption)
    }

    override suspend fun listCategory(
        rootPath: String,
        category: FileCategory,
        showHidden: Boolean,
        sortOption: SortOption
    ): List<FileItem> = withContext(Dispatchers.IO) {
        val items = walkUserFiles(File(rootPath), showHidden)
            .map { FileItem.fromFile(it) }
            .filter { it.fileCategory == category }
            .toList()
        sortItems(items, sortOption)
    }

    override suspend fun recentFiles(rootPath: String, limit: Int): List<FileItem> = withContext(Dispatchers.IO) {
        // Read each timestamp once: a file changing mid-sort would otherwise break the comparator.
        walkUserFiles(File(rootPath), showHidden = false)
            .map { it to it.lastModified() }
            .sortedByDescending { it.second }
            .take(limit)
            .map { FileItem.fromFile(it.first) }
            .toList()
    }

    private fun walkUserFiles(root: File, showHidden: Boolean): Sequence<File> {
        val appData = File(root, "Android")
        return root.walkTopDown()
            .onEnter { it == root || (it != appData && it.name != ".hrm_trash" && (showHidden || !it.name.startsWith("."))) }
            .filter { it.isFile && (showHidden || !it.name.startsWith(".")) }
    }

    private fun sortItems(items: List<FileItem>, sortOption: SortOption): List<FileItem> =
        when (sortOption) {
            SortOption.NAME_ASC -> items.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase(Locale.ROOT) }))
            SortOption.NAME_DESC -> items.sortedWith(compareBy<FileItem> { !it.isDirectory }.thenByDescending { it.name.lowercase(Locale.ROOT) })
            SortOption.DATE_ASC -> items.sortedWith(compareBy({ !it.isDirectory }, { it.lastModified }))
            SortOption.DATE_DESC -> items.sortedWith(compareBy<FileItem> { !it.isDirectory }.thenByDescending { it.lastModified })
            SortOption.SIZE_ASC -> items.sortedWith(compareBy({ !it.isDirectory }, { it.size }))
            SortOption.SIZE_DESC -> items.sortedWith(compareBy<FileItem> { !it.isDirectory }.thenByDescending { it.size })
            SortOption.TYPE_ASC -> items.sortedWith(compareBy({ !it.isDirectory }, { it.extension.lowercase(Locale.ROOT) }, { it.name.lowercase(Locale.ROOT) }))
            SortOption.TYPE_DESC -> items.sortedWith(compareBy<FileItem> { !it.isDirectory }.thenByDescending { it.extension.lowercase(Locale.ROOT) }.thenBy { it.name.lowercase(Locale.ROOT) })
        }

    override fun copyFiles(sourcePaths: List<String>, targetDir: String): Flow<OperationProgress> = flow {
        emit(OperationProgress.Running("Preparing copy...", 0, sourcePaths.size, 0L, 0L, 0f))
        val destDir = File(targetDir)
        if (!destDir.exists()) destDir.mkdirs()

        // Calculate total files and bytes to copy
        var grandTotalBytes = 0L
        var grandTotalFiles = 0

        for (srcPath in sourcePaths) {
            val src = File(srcPath)
            if (src.exists()) {
                if (src.isDirectory) {
                    src.walkTopDown().forEach { f ->
                        grandTotalFiles++
                        if (f.isFile) grandTotalBytes += f.length()
                    }
                } else {
                    grandTotalFiles++
                    grandTotalBytes += src.length()
                }
            }
        }

        if (grandTotalFiles == 0) {
            emit(OperationProgress.Completed("Nothing to copy", 0))
            return@flow
        }

        var filesProcessed = 0
        var bytesProcessed = 0L
        val buffer = ByteArray(64 * 1024)

        for (srcPath in sourcePaths) {
            val src = File(srcPath)
            if (!src.exists()) continue

            val targetFile = resolveCollision(File(destDir, src.name))

            if (src.isDirectory) {
                targetFile.mkdirs()
                filesProcessed++

                val srcCanonical = src.canonicalPath
                src.walkTopDown().forEach { file ->
                    if (file == src) return@forEach

                    val rel = file.canonicalPath.removePrefix(srcCanonical).removePrefix(File.separator)
                    val targetChild = File(targetFile, rel)

                    if (file.isDirectory) {
                        targetChild.mkdirs()
                        filesProcessed++
                        emit(
                            OperationProgress.Running(
                                currentFile = file.name,
                                filesProcessed = filesProcessed,
                                totalFiles = grandTotalFiles,
                                bytesProcessed = bytesProcessed,
                                totalBytes = grandTotalBytes,
                                percentage = calculatePercentage(bytesProcessed, grandTotalBytes, filesProcessed, grandTotalFiles)
                            )
                        )
                    } else {
                        targetChild.parentFile?.mkdirs()
                        FileInputStream(file).use { input ->
                            FileOutputStream(targetChild).use { output ->
                                var len: Int
                                while (input.read(buffer).also { len = it } > 0) {
                                    output.write(buffer, 0, len)
                                    bytesProcessed += len
                                    emit(
                                        OperationProgress.Running(
                                            currentFile = file.name,
                                            filesProcessed = filesProcessed,
                                            totalFiles = grandTotalFiles,
                                            bytesProcessed = bytesProcessed,
                                            totalBytes = grandTotalBytes,
                                            percentage = calculatePercentage(bytesProcessed, grandTotalBytes, filesProcessed, grandTotalFiles)
                                        )
                                    )
                                }
                            }
                        }
                        targetChild.setLastModified(file.lastModified())
                        filesProcessed++
                    }
                }
            } else {
                FileInputStream(src).use { input ->
                    FileOutputStream(targetFile).use { output ->
                        var len: Int
                        while (input.read(buffer).also { len = it } > 0) {
                            output.write(buffer, 0, len)
                            bytesProcessed += len
                            emit(
                                OperationProgress.Running(
                                    currentFile = src.name,
                                    filesProcessed = filesProcessed,
                                    totalFiles = grandTotalFiles,
                                    bytesProcessed = bytesProcessed,
                                    totalBytes = grandTotalBytes,
                                    percentage = calculatePercentage(bytesProcessed, grandTotalBytes, filesProcessed, grandTotalFiles)
                                )
                            )
                        }
                    }
                }
                targetFile.setLastModified(src.lastModified())
                filesProcessed++
            }
        }

        emit(OperationProgress.Completed("Copied $filesProcessed item(s) successfully", filesProcessed))
    }.flowOn(Dispatchers.IO)

    override fun moveFiles(sourcePaths: List<String>, targetDir: String): Flow<OperationProgress> = flow {
        emit(OperationProgress.Running("Preparing move...", 0, sourcePaths.size, 0L, 0L, 0f))
        val destDir = File(targetDir)
        if (!destDir.exists()) destDir.mkdirs()

        var grandTotalBytes = 0L
        var grandTotalFiles = 0

        for (srcPath in sourcePaths) {
            val src = File(srcPath)
            if (src.exists()) {
                if (src.isDirectory) {
                    src.walkTopDown().forEach { f ->
                        grandTotalFiles++
                        if (f.isFile) grandTotalBytes += f.length()
                    }
                } else {
                    grandTotalFiles++
                    grandTotalBytes += src.length()
                }
            }
        }

        if (grandTotalFiles == 0) {
            emit(OperationProgress.Completed("Nothing to move", 0))
            return@flow
        }

        var filesProcessed = 0
        var bytesProcessed = 0L
        val buffer = ByteArray(64 * 1024)

        for (srcPath in sourcePaths) {
            val src = File(srcPath)
            if (!src.exists()) continue

            val targetFile = resolveCollision(File(destDir, src.name))

            // Fast path: atomic filesystem rename
            val renamed = src.renameTo(targetFile)
            if (renamed) {
                val movedFiles = if (targetFile.isDirectory) targetFile.walkTopDown().count() else 1
                val movedBytes = if (targetFile.isDirectory) targetFile.walkTopDown().filter { it.isFile }.map { it.length() }.sum() else targetFile.length()
                filesProcessed += movedFiles
                bytesProcessed += movedBytes
                emit(
                    OperationProgress.Running(
                        currentFile = src.name,
                        filesProcessed = filesProcessed,
                        totalFiles = grandTotalFiles,
                        bytesProcessed = bytesProcessed,
                        totalBytes = grandTotalBytes,
                        percentage = calculatePercentage(bytesProcessed, grandTotalBytes, filesProcessed, grandTotalFiles)
                    )
                )
                continue
            }

            // Fallback: cross-partition stream copy then delete
            if (src.isDirectory) {
                targetFile.mkdirs()
                filesProcessed++

                val srcCanonical = src.canonicalPath
                src.walkTopDown().forEach { file ->
                    if (file == src) return@forEach

                    val rel = file.canonicalPath.removePrefix(srcCanonical).removePrefix(File.separator)
                    val targetChild = File(targetFile, rel)

                    if (file.isDirectory) {
                        targetChild.mkdirs()
                        filesProcessed++
                    } else {
                        targetChild.parentFile?.mkdirs()
                        FileInputStream(file).use { input ->
                            FileOutputStream(targetChild).use { output ->
                                var len: Int
                                while (input.read(buffer).also { len = it } > 0) {
                                    output.write(buffer, 0, len)
                                    bytesProcessed += len
                                    emit(
                                        OperationProgress.Running(
                                            currentFile = file.name,
                                            filesProcessed = filesProcessed,
                                            totalFiles = grandTotalFiles,
                                            bytesProcessed = bytesProcessed,
                                            totalBytes = grandTotalBytes,
                                            percentage = calculatePercentage(bytesProcessed, grandTotalBytes, filesProcessed, grandTotalFiles)
                                        )
                                    )
                                }
                            }
                        }
                        targetChild.setLastModified(file.lastModified())
                        filesProcessed++
                    }
                }
                src.deleteRecursively()
            } else {
                FileInputStream(src).use { input ->
                    FileOutputStream(targetFile).use { output ->
                        var len: Int
                        while (input.read(buffer).also { len = it } > 0) {
                            output.write(buffer, 0, len)
                            bytesProcessed += len
                            emit(
                                OperationProgress.Running(
                                    currentFile = src.name,
                                    filesProcessed = filesProcessed,
                                    totalFiles = grandTotalFiles,
                                    bytesProcessed = bytesProcessed,
                                    totalBytes = grandTotalBytes,
                                    percentage = calculatePercentage(bytesProcessed, grandTotalBytes, filesProcessed, grandTotalFiles)
                                )
                            )
                        }
                    }
                }
                targetFile.setLastModified(src.lastModified())
                src.delete()
                filesProcessed++
            }
        }

        emit(OperationProgress.Completed("Moved $filesProcessed item(s) successfully", filesProcessed))
    }.flowOn(Dispatchers.IO)

    override fun deleteFiles(paths: List<String>, moveToRecycleBin: Boolean): Flow<OperationProgress> = flow {
        emit(OperationProgress.Running("Preparing deletion...", 0, paths.size, 0L, 0L, 0f))
        var processed = 0
        val total = paths.size

        for (path in paths) {
            val file = File(path)
            emit(
                OperationProgress.Running(
                    currentFile = file.name,
                    filesProcessed = processed,
                    totalFiles = total,
                    bytesProcessed = 0L,
                    totalBytes = 0L,
                    percentage = if (total > 0) processed.toFloat() / total.toFloat() else 0f
                )
            )

            if (file.exists()) {
                val success = if (moveToRecycleBin) {
                    recycleBinManager.moveToTrash(path)
                } else {
                    if (file.isDirectory) file.deleteRecursively() else file.delete()
                }
                if (success) processed++
            }
        }

        val actionDesc = if (moveToRecycleBin) "Moved to Recycle Bin" else "Permanently deleted"
        emit(OperationProgress.Completed("$actionDesc $processed item(s)", processed))
    }.flowOn(Dispatchers.IO)

    override suspend fun rename(path: String, newName: String): Result<FileItem> = withContext(Dispatchers.IO) {
        try {
            val file = File(path)
            if (!file.exists()) return@withContext Result.failure(IllegalArgumentException("File does not exist: $path"))

            val trimmed = newName.trim()
            if (trimmed.isEmpty()) return@withContext Result.failure(IllegalArgumentException("New file name cannot be empty"))

            if (trimmed.contains("/") || trimmed.contains("\\") || trimmed.contains(":") || trimmed.contains("*") || trimmed.contains("?") || trimmed.contains("\"") || trimmed.contains("<") || trimmed.contains(">") || trimmed.contains("|")) {
                return@withContext Result.failure(IllegalArgumentException("File name contains illegal characters"))
            }

            val parent = file.parentFile ?: return@withContext Result.failure(IllegalStateException("Cannot rename root"))
            val target = File(parent, trimmed)
            if (target.exists()) {
                return@withContext Result.failure(IllegalStateException("An item with the name '$trimmed' already exists"))
            }

            val success = file.renameTo(target)
            if (success) {
                Result.success(FileItem.fromFile(target))
            } else {
                Result.failure(Exception("Failed to rename file"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun createFolder(parentPath: String, name: String): Result<FileItem> = withContext(Dispatchers.IO) {
        try {
            val parent = File(parentPath)
            if (!parent.exists() || !parent.isDirectory) {
                return@withContext Result.failure(IllegalArgumentException("Parent directory does not exist: $parentPath"))
            }

            val trimmed = name.trim()
            if (trimmed.isEmpty()) return@withContext Result.failure(IllegalArgumentException("Folder name cannot be empty"))

            val newDir = File(parent, trimmed)
            if (newDir.exists()) {
                return@withContext Result.failure(IllegalStateException("Directory already exists"))
            }

            val created = newDir.mkdirs()
            if (created) {
                Result.success(FileItem.fromFile(newDir))
            } else {
                Result.failure(Exception("Could not create folder"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun createFile(parentPath: String, name: String, initialContent: String): Result<FileItem> = withContext(Dispatchers.IO) {
        try {
            val parent = File(parentPath)
            if (!parent.exists()) {
                parent.mkdirs()
            }

            val trimmed = name.trim()
            if (trimmed.isEmpty()) return@withContext Result.failure(IllegalArgumentException("File name cannot be empty"))

            val newFile = File(parent, trimmed)
            if (newFile.exists()) {
                return@withContext Result.failure(IllegalStateException("File already exists"))
            }

            newFile.writeText(initialContent, Charsets.UTF_8)
            Result.success(FileItem.fromFile(newFile))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun duplicate(path: String): Result<FileItem> = withContext(Dispatchers.IO) {
        try {
            val src = File(path)
            if (!src.exists()) return@withContext Result.failure(IllegalArgumentException("Source file does not exist"))

            val parent = src.parentFile ?: return@withContext Result.failure(IllegalStateException("No parent directory"))
            val baseName = src.nameWithoutExtension
            val ext = if (src.extension.isNotEmpty()) ".${src.extension}" else ""

            var counter = 1
            var dest = File(parent, "$baseName (1)$ext")
            while (dest.exists()) {
                counter++
                dest = File(parent, "$baseName ($counter)$ext")
            }

            if (src.isDirectory) {
                src.copyRecursively(dest, overwrite = false)
            } else {
                src.copyTo(dest, overwrite = false)
            }
            Result.success(FileItem.fromFile(dest))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun search(rootPath: String, query: String, recursive: Boolean): List<FileItem> = withContext(Dispatchers.IO) {
        val root = File(rootPath)
        if (!root.exists() || !root.isDirectory) return@withContext emptyList()

        val results = mutableListOf<FileItem>()
        val q = query.lowercase(Locale.ROOT).trim()
        if (q.isEmpty()) return@withContext emptyList()

        val visitedCanonicalPaths = mutableSetOf<String>()

        if (recursive) {
            root.walkTopDown().maxDepth(15).onEnter { dir ->
                val canonical = try { dir.canonicalPath } catch (_: Exception) { dir.absolutePath }
                visitedCanonicalPaths.add(canonical)
            }.forEach { file ->
                if (file.name.lowercase(Locale.ROOT).contains(q)) {
                    results.add(FileItem.fromFile(file))
                }
            }
        } else {
            root.listFiles()?.forEach { file ->
                if (file.name.lowercase(Locale.ROOT).contains(q)) {
                    results.add(FileItem.fromFile(file))
                }
            }
        }
        results
    }

    override suspend fun getFileChecksum(path: String, algorithm: String): String = withContext(Dispatchers.IO) {
        try {
            val file = File(path)
            if (!file.exists() || file.isDirectory) return@withContext ""

            val digest = MessageDigest.getInstance(algorithm)
            val buffer = ByteArray(64 * 1024)
            FileInputStream(file).use { fis ->
                var read: Int
                while (fis.read(buffer).also { read = it } > 0) {
                    digest.update(buffer, 0, read)
                }
            }
            val bytes = digest.digest()
            val sb = StringBuilder(bytes.size * 2)
            for (b in bytes) {
                sb.append(String.format("%02x", b))
            }
            sb.toString()
        } catch (e: Exception) {
            e.printStackTrace()
            "Error: ${e.message}"
        }
    }

    override suspend fun readFileText(path: String, maxChars: Int): String = withContext(Dispatchers.IO) {
        try {
            val file = File(path)
            if (!file.exists() || file.isDirectory) return@withContext ""

            val sb = StringBuilder()
            val charBuffer = CharArray(8192)
            InputStreamReader(FileInputStream(file), Charsets.UTF_8).use { reader ->
                var charsRead: Int
                var totalRead = 0
                while (reader.read(charBuffer).also { charsRead = it } != -1) {
                    val toAppend = if (totalRead + charsRead > maxChars) {
                        maxChars - totalRead
                    } else {
                        charsRead
                    }
                    if (toAppend > 0) {
                        sb.append(charBuffer, 0, toAppend)
                        totalRead += toAppend
                    }
                    if (totalRead >= maxChars) {
                        if (file.length() > maxChars || charsRead > toAppend || reader.read() != -1) {
                            sb.append("\n... [truncated]")
                        }
                        break
                    }
                }
            }
            sb.toString()
        } catch (e: Exception) {
            "Unable to read file: ${e.message}"
        }
    }

    override suspend fun writeFileText(path: String, content: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val file = File(path)
            file.parentFile?.mkdirs()
            file.writeText(content, Charsets.UTF_8)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun resolveCollision(file: File): File {
        if (!file.exists()) return file
        val parent = file.parentFile
        val baseName = file.nameWithoutExtension
        val ext = if (file.extension.isNotEmpty()) ".${file.extension}" else ""
        var count = 1
        var candidate = File(parent, "$baseName ($count)$ext")
        while (candidate.exists()) {
            count++
            candidate = File(parent, "$baseName ($count)$ext")
        }
        return candidate
    }

    private fun calculatePercentage(bytesDone: Long, totalBytes: Long, filesDone: Int, totalFiles: Int): Float {
        return if (totalBytes > 0) {
            (bytesDone.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
        } else if (totalFiles > 0) {
            (filesDone.toDouble() / totalFiles.toDouble()).toFloat().coerceIn(0f, 1f)
        } else {
            0f
        }
    }
}
