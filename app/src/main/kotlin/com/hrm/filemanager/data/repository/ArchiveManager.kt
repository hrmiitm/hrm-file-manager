package com.hrm.filemanager.data.repository

import com.hrm.filemanager.data.model.FileItem
import com.hrm.filemanager.data.model.OperationProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Handles ZIP archive creation, extraction with Zip Slip defense, and contents browsing.
 */
class ArchiveManager {

    /**
     * Creates a ZIP archive containing the provided source paths.
     * Preserves directory structures and emits real-time progress updates.
     *
     * @param sources List of file or directory paths to compress
     * @param targetZipPath Destination path of the generated .zip file
     */
    fun createZip(sources: List<String>, targetZipPath: String): Flow<OperationProgress> = flow {
        emit(OperationProgress.Running("Preparing compression...", 0, sources.size, 0L, 0L, 0f))

        val targetZip = File(targetZipPath)
        targetZip.parentFile?.mkdirs()

        // Discover all files and calculate total bytes and items
        val filesToCompress = mutableListOf<Pair<File, String>>() // Pair of (File, relativeZipEntryName)
        var grandTotalBytes = 0L

        for (srcPath in sources) {
            val src = File(srcPath)
            if (!src.exists()) continue

            if (src.isDirectory) {
                val parentDir = src.parentFile ?: src
                src.walkTopDown().forEach { file ->
                    val relativePath = file.relativeTo(parentDir).path.replace('\\', '/')
                    if (file.isDirectory) {
                        // Directory entry in ZIP must end with '/'
                        val dirEntryName = if (relativePath.endsWith("/")) relativePath else "$relativePath/"
                        filesToCompress.add(Pair(file, dirEntryName))
                    } else {
                        filesToCompress.add(Pair(file, relativePath))
                        grandTotalBytes += file.length()
                    }
                }
            } else {
                filesToCompress.add(Pair(src, src.name))
                grandTotalBytes += src.length()
            }
        }

        val totalItems = filesToCompress.size
        if (totalItems == 0) {
            emit(OperationProgress.Completed("No valid files to compress", 0))
            return@flow
        }

        var filesProcessed = 0
        var bytesProcessed = 0L
        val buffer = ByteArray(64 * 1024)

        try {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(targetZip))).use { zos ->
                zos.setLevel(ZipOutputStream.DEFLATED)

                for ((file, entryName) in filesToCompress) {
                    emit(
                        OperationProgress.Running(
                            currentFile = file.name,
                            filesProcessed = filesProcessed,
                            totalFiles = totalItems,
                            bytesProcessed = bytesProcessed,
                            totalBytes = grandTotalBytes,
                            percentage = calculatePercentage(bytesProcessed, grandTotalBytes, filesProcessed, totalItems)
                        )
                    )

                    if (file.isDirectory) {
                        val dirEntry = ZipEntry(entryName)
                        dirEntry.time = file.lastModified()
                        zos.putNextEntry(dirEntry)
                        zos.closeEntry()
                        filesProcessed++
                    } else {
                        val zipEntry = ZipEntry(entryName)
                        zipEntry.time = file.lastModified()
                        zos.putNextEntry(zipEntry)

                        BufferedInputStream(FileInputStream(file)).use { bis ->
                            var len: Int
                            while (bis.read(buffer).also { len = it } > 0) {
                                zos.write(buffer, 0, len)
                                bytesProcessed += len
                                emit(
                                    OperationProgress.Running(
                                        currentFile = file.name,
                                        filesProcessed = filesProcessed,
                                        totalFiles = totalItems,
                                        bytesProcessed = bytesProcessed,
                                        totalBytes = grandTotalBytes,
                                        percentage = calculatePercentage(bytesProcessed, grandTotalBytes, filesProcessed, totalItems)
                                    )
                                )
                            }
                        }
                        zos.closeEntry()
                        filesProcessed++
                    }
                }
            }

            emit(OperationProgress.Completed("Compressed $filesProcessed item(s) into ${targetZip.name}", filesProcessed))
        } catch (e: Exception) {
            emit(OperationProgress.Error("Compression failed: ${e.message}", e))
        }
    }.flowOn(Dispatchers.IO)

    /**
     * Extracts a ZIP archive safely into the destination directory.
     * Prevents Zip Slip directory traversal vulnerabilities.
     *
     * @param zipPath Absolute path of the ZIP file to extract
     * @param targetDirPath Target directory where contents will be extracted
     */
    fun extractZip(zipPath: String, targetDirPath: String): Flow<OperationProgress> = flow {
        emit(OperationProgress.Running("Preparing extraction...", 0, 1, 0L, 0L, 0f))

        val targetDir = File(targetDirPath).canonicalFile
        if (!targetDir.exists()) {
            targetDir.mkdirs()
        }

        val zipFile = File(zipPath)
        if (!zipFile.exists() || !zipFile.isFile) {
            emit(OperationProgress.Error("Archive file not found: $zipPath"))
            return@flow
        }

        // Pre-scan archive to calculate total entries and uncompressed bytes
        var totalEntries = 0
        var totalUncompressedBytes = 0L
        try {
            ZipFile(zipFile).use { zf ->
                totalEntries = zf.size()
                val entries = zf.entries()
                while (entries.hasMoreElements()) {
                    val e = entries.nextElement()
                    if (!e.isDirectory && e.size > 0) {
                        totalUncompressedBytes += e.size
                    }
                }
            }
        } catch (_: Exception) {
            totalEntries = 0
        }

        var entriesProcessed = 0
        var bytesProcessed = 0L
        val buffer = ByteArray(64 * 1024)
        val targetCanonicalPath = targetDir.canonicalPath

        try {
            ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
                var entry: ZipEntry? = zis.nextEntry
                while (entry != null) {
                    val entryName = entry.name

                    // Security check: Zip Slip path traversal mitigation
                    val destFile = File(targetDir, entryName).canonicalFile
                    val destCanonicalPath = destFile.canonicalPath
                    if (!destCanonicalPath.startsWith(targetCanonicalPath + File.separator) && destCanonicalPath != targetCanonicalPath) {
                        emit(OperationProgress.Error("Security Exception: Zip Slip attack detected with entry '$entryName'"))
                        return@flow
                    }

                    emit(
                        OperationProgress.Running(
                            currentFile = destFile.name,
                            filesProcessed = entriesProcessed,
                            totalFiles = totalEntries,
                            bytesProcessed = bytesProcessed,
                            totalBytes = totalUncompressedBytes,
                            percentage = calculatePercentage(bytesProcessed, totalUncompressedBytes, entriesProcessed, totalEntries)
                        )
                    )

                    if (entry.isDirectory) {
                        destFile.mkdirs()
                    } else {
                        destFile.parentFile?.mkdirs()
                        BufferedOutputStream(FileOutputStream(destFile)).use { fos ->
                            var len: Int
                            while (zis.read(buffer).also { len = it } > 0) {
                                fos.write(buffer, 0, len)
                                bytesProcessed += len
                                emit(
                                    OperationProgress.Running(
                                        currentFile = destFile.name,
                                        filesProcessed = entriesProcessed,
                                        totalFiles = totalEntries,
                                        bytesProcessed = bytesProcessed,
                                        totalBytes = totalUncompressedBytes,
                                        percentage = calculatePercentage(bytesProcessed, totalUncompressedBytes, entriesProcessed, totalEntries)
                                    )
                                )
                            }
                        }
                        if (entry.time > 0) {
                            destFile.setLastModified(entry.time)
                        }
                    }

                    entriesProcessed++
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }

            emit(OperationProgress.Completed("Extracted $entriesProcessed item(s) into ${targetDir.name}", entriesProcessed))
        } catch (e: Exception) {
            emit(OperationProgress.Error("Extraction failed: ${e.message}", e))
        }
    }.flowOn(Dispatchers.IO)

    /**
     * Lists all entries inside a ZIP archive without extracting them.
     */
    suspend fun listZipEntries(zipPath: String): List<FileItem> = withContext(Dispatchers.IO) {
        val list = mutableListOf<FileItem>()
        val file = File(zipPath)
        if (!file.exists() || !file.isFile) return@withContext emptyList()

        try {
            ZipFile(file).use { zf ->
                val entries = zf.entries()
                while (entries.hasMoreElements()) {
                    val e = entries.nextElement()
                    val isDir = e.isDirectory
                    val cleanName = File(e.name).name
                    val ext = if (isDir) "" else File(e.name).extension.lowercase()

                    list.add(
                        FileItem(
                            name = if (cleanName.isEmpty()) e.name else cleanName,
                            path = e.name,
                            size = if (isDir) 0L else e.size.coerceAtLeast(0L),
                            lastModified = if (e.time > 0) e.time else System.currentTimeMillis(),
                            isDirectory = isDir,
                            extension = ext,
                            isHidden = cleanName.startsWith("."),
                            canRead = true,
                            canWrite = false,
                            itemCount = 0
                        )
                    )
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        list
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
