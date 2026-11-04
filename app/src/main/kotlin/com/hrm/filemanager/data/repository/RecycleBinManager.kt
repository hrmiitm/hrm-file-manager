package com.hrm.filemanager.data.repository

import android.os.Environment
import com.hrm.filemanager.data.model.StorageVolumeInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Metadata record for an item in the Recycle Bin.
 */
data class TrashItem(
    val id: String,
    val originalPath: String,
    val trashPath: String,
    val fileName: String,
    val deletedTimestamp: Long,
    val fileSize: Long,
    val isDirectory: Boolean = false
) {
    /**
     * Backward-compatible property alias for the file name inside the trash directory.
     */
    val trashFileName: String
        get() = File(trashPath).name

    val formattedSize: String
        get() = StorageVolumeInfo.formatSize(fileSize)

    val formattedDate: String
        get() = SimpleDateFormat("MMM d, yyyy HH:mm", Locale.getDefault()).format(Date(deletedTimestamp))
}

/**
 * Manages soft deletion and restoration of files using a dedicated `.hrm_trash`
 * directory and a persistent `manifest.json` metadata index.
 */
class RecycleBinManager(
    private val baseTrashDir: File? = null
) {
    private val mutex = Mutex()

    /**
     * Root directory of the trash store.
     */
    val trashDir: File by lazy {
        val root = baseTrashDir ?: try {
            File(Environment.getExternalStorageDirectory(), ".hrm_trash")
        } catch (_: Throwable) {
            File(System.getProperty("java.io.tmpdir", "/tmp"), ".hrm_trash")
        }
        if (!root.exists()) {
            root.mkdirs()
        }
        val filesDir = File(root, "files")
        if (!filesDir.exists()) {
            filesDir.mkdirs()
        }
        root
    }

    private val trashFilesDir: File
        get() = File(trashDir, "files").apply { if (!exists()) mkdirs() }

    private val manifestFile: File
        get() = File(trashDir, "manifest.json")

    /**
     * Reads all recorded trash entries from the JSON manifest file.
     * Must be called within [mutex].
     */
    private fun readManifestLocked(): MutableList<TrashItem> {
        val list = mutableListOf<TrashItem>()
        if (!manifestFile.exists()) return list
        return try {
            val jsonString = manifestFile.readText(Charsets.UTF_8)
            val jsonArray = JSONArray(jsonString)
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val id = obj.getString("id")
                val originalPath = obj.getString("originalPath")
                val trashPath = if (obj.has("trashPath")) {
                    obj.getString("trashPath")
                } else if (obj.has("trashFileName")) {
                    File(trashFilesDir, obj.getString("trashFileName")).absolutePath
                } else {
                    File(trashFilesDir, id).absolutePath
                }
                val fileName = obj.optString("fileName", File(originalPath).name)
                val deletedTimestamp = obj.getLong("deletedTimestamp")
                val fileSize = obj.getLong("fileSize")
                val isDirectory = obj.optBoolean("isDirectory", false)

                list.add(
                    TrashItem(
                        id = id,
                        originalPath = originalPath,
                        trashPath = trashPath,
                        fileName = fileName,
                        deletedTimestamp = deletedTimestamp,
                        fileSize = fileSize,
                        isDirectory = isDirectory
                    )
                )
            }
            list
        } catch (e: Exception) {
            e.printStackTrace()
            list
        }
    }

    /**
     * Writes the given items to the manifest JSON atomically.
     * Must be called within [mutex].
     */
    private fun saveManifestLocked(items: List<TrashItem>) {
        try {
            val jsonArray = JSONArray()
            for (item in items) {
                val obj = JSONObject().apply {
                    put("id", item.id)
                    put("originalPath", item.originalPath)
                    put("trashPath", item.trashPath)
                    put("trashFileName", File(item.trashPath).name)
                    put("fileName", item.fileName)
                    put("deletedTimestamp", item.deletedTimestamp)
                    put("fileSize", item.fileSize)
                    put("isDirectory", item.isDirectory)
                }
                jsonArray.put(obj)
            }
            val tempManifest = File(trashDir, "manifest.json.tmp")
            tempManifest.writeText(jsonArray.toString(2), Charsets.UTF_8)
            if (manifestFile.exists()) {
                manifestFile.delete()
            }
            tempManifest.renameTo(manifestFile)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /**
     * Lists all active trash items, verified against physical storage existence.
     */
    suspend fun listTrashItems(): List<TrashItem> = mutex.withLock {
        withContext(Dispatchers.IO) {
            val items = readManifestLocked()
            val validItems = items.filter { File(it.trashPath).exists() }
            if (validItems.size != items.size) {
                // Synchronize manifest if some items were purged externally
                saveManifestLocked(validItems)
            }
            validItems.sortedByDescending { it.deletedTimestamp }
        }
    }

    /**
     * Backward-compatible alias for [listTrashItems].
     */
    suspend fun listTrash(): List<TrashItem> = listTrashItems()

    /**
     * Moves a file or directory into the trash folder and logs it in the manifest.
     *
     * @param path Full absolute path of the file or directory to delete
     * @return true if successfully moved to trash, false otherwise
     */
    suspend fun moveToTrash(path: String): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            val sourceFile = File(path)
            if (!sourceFile.exists()) return@withContext false

            val id = UUID.randomUUID().toString()
            val safeTrashName = "${id}_${sourceFile.name}"
            val destFile = File(trashFilesDir, safeTrashName)

            // Calculate total size before moving
            val isDir = sourceFile.isDirectory
            val size = if (isDir) {
                sourceFile.walkTopDown().filter { it.isFile }.map { it.length() }.sum()
            } else {
                sourceFile.length()
            }

            // Try fast atomic filesystem rename
            val moved = sourceFile.renameTo(destFile)
            val success = if (moved) {
                true
            } else {
                // Fallback: cross-partition copy and delete
                try {
                    if (isDir) {
                        sourceFile.copyRecursively(destFile, overwrite = true)
                        sourceFile.deleteRecursively()
                    } else {
                        sourceFile.copyTo(destFile, overwrite = true)
                        sourceFile.delete()
                    }
                    destFile.exists()
                } catch (e: Exception) {
                    e.printStackTrace()
                    false
                }
            }

            if (success) {
                val items = readManifestLocked()
                items.add(
                    TrashItem(
                        id = id,
                        originalPath = sourceFile.absolutePath,
                        trashPath = destFile.absolutePath,
                        fileName = sourceFile.name,
                        deletedTimestamp = System.currentTimeMillis(),
                        fileSize = size,
                        isDirectory = isDir
                    )
                )
                saveManifestLocked(items)
                true
            } else {
                false
            }
        }
    }

    /**
     * Restores an item from the trash back to its original location.
     * If a file already exists at the destination, a collision-free filename is used.
     *
     * @param id The unique ID of the trash item
     * @return true if successfully restored, false otherwise
     */
    suspend fun restoreFromTrash(id: String): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            val items = readManifestLocked()
            val item = items.find { it.id == id } ?: return@withContext false
            val trashFile = File(item.trashPath)
            if (!trashFile.exists()) {
                items.remove(item)
                saveManifestLocked(items)
                return@withContext false
            }

            val targetFile = resolveCollision(File(item.originalPath))
            targetFile.parentFile?.mkdirs()

            val moved = trashFile.renameTo(targetFile)
            val success = if (moved) {
                true
            } else {
                try {
                    if (trashFile.isDirectory) {
                        trashFile.copyRecursively(targetFile, overwrite = true)
                        trashFile.deleteRecursively()
                    } else {
                        trashFile.copyTo(targetFile, overwrite = true)
                        trashFile.delete()
                    }
                    targetFile.exists()
                } catch (e: Exception) {
                    e.printStackTrace()
                    false
                }
            }

            if (success) {
                items.remove(item)
                saveManifestLocked(items)
                true
            } else {
                false
            }
        }
    }

    /**
     * Backward-compatible alias for [restoreFromTrash].
     */
    suspend fun restore(id: String): Boolean = restoreFromTrash(id)

    /**
     * Permanently deletes a single item from the trash storage.
     *
     * @param id The unique ID of the trash item
     * @return true if deleted from disk and manifest, false otherwise
     */
    suspend fun permanentlyDelete(id: String): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            val items = readManifestLocked()
            val item = items.find { it.id == id } ?: return@withContext false
            val trashFile = File(item.trashPath)
            val deleted = if (trashFile.exists()) {
                if (trashFile.isDirectory) trashFile.deleteRecursively() else trashFile.delete()
            } else {
                true
            }
            items.remove(item)
            saveManifestLocked(items)
            deleted
        }
    }

    /**
     * Backward-compatible alias for [permanentlyDelete].
     */
    suspend fun deletePermanently(id: String): Boolean = permanentlyDelete(id)

    /**
     * Empties the entire trash bin, removing all files and the manifest.
     *
     * @return true when finished
     */
    suspend fun emptyTrash(): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            val items = readManifestLocked()
            for (item in items) {
                val f = File(item.trashPath)
                if (f.exists()) {
                    if (f.isDirectory) f.deleteRecursively() else f.delete()
                }
            }
            trashFilesDir.listFiles()?.forEach {
                if (it.isDirectory) it.deleteRecursively() else it.delete()
            }
            if (manifestFile.exists()) {
                manifestFile.delete()
            }
            true
        }
    }

    /**
     * Resolves a file name collision by generating an incremented filename (e.g. "file (1).txt").
     */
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
}
