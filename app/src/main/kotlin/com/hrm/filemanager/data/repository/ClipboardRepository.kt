package com.hrm.filemanager.data.repository

import android.content.Context
import com.hrm.filemanager.data.model.ClipboardItem
import com.hrm.filemanager.data.model.ClipboardType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

interface ClipboardRepository {
    val clipboardHistory: StateFlow<List<ClipboardItem>>
    suspend fun getHistory(): List<ClipboardItem>
    suspend fun addItem(item: ClipboardItem): ClipboardItem
    suspend fun deleteItem(id: String): Boolean
    suspend fun clearAll(): Boolean
}

class ClipboardRepositoryImpl(
    private val context: Context? = null,
    private val baseDir: File? = null
) : ClipboardRepository {

    companion object {
        private const val MAX_TOTAL_CHARS = 20L * 1024 * 1024
    }

    constructor(context: Context) : this(context = context, baseDir = null)

    private val mutex = Mutex()
    private val historyFile: File by lazy {
        File(baseDir ?: context?.filesDir ?: File("."), "clipboard_history.json")
    }

    private val _clipboardHistory = MutableStateFlow<List<ClipboardItem>>(emptyList())
    override val clipboardHistory: StateFlow<List<ClipboardItem>> = _clipboardHistory.asStateFlow()

    init {
        loadFromDisk()
    }

    private fun loadFromDisk() {
        try {
            if (historyFile.exists()) {
                val jsonStr = historyFile.readText(Charsets.UTF_8)
                val array = JSONArray(jsonStr)
                val list = mutableListOf<ClipboardItem>()
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    list.add(
                        ClipboardItem(
                            id = obj.getString("id"),
                            type = ClipboardType.valueOf(obj.optString("type", ClipboardType.TEXT.name)),
                            content = obj.getString("content"),
                            sizeBytes = obj.optLong("sizeBytes", 0L),
                            timestamp = obj.optLong("timestamp", System.currentTimeMillis()),
                            source = obj.optString("source", "device"),
                            fileName = if (obj.has("fileName") && !obj.isNull("fileName")) obj.getString("fileName") else null,
                            path = obj.optString("path").ifEmpty { null }
                        )
                    )
                }
                _clipboardHistory.value = list
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun saveToDiskLocked(list: List<ClipboardItem>) {
        try {
            val array = JSONArray()
            for (item in list) {
                val obj = JSONObject().apply {
                    put("id", item.id)
                    put("type", item.type.name)
                    put("content", item.content)
                    put("sizeBytes", item.sizeBytes)
                    put("timestamp", item.timestamp)
                    put("source", item.source)
                    put("fileName", item.fileName)
                    put("path", item.path)
                }
                array.put(obj)
            }
            val tmp = File(historyFile.parentFile ?: File("."), "clipboard_history.json.tmp")
            tmp.writeText(array.toString(2), Charsets.UTF_8)
            if (historyFile.exists()) historyFile.delete()
            tmp.renameTo(historyFile)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    override suspend fun getHistory(): List<ClipboardItem> = mutex.withLock {
        _clipboardHistory.value
    }

    override suspend fun addItem(item: ClipboardItem): ClipboardItem = mutex.withLock {
        withContext(Dispatchers.IO) {
            val current = _clipboardHistory.value.toMutableList()
            // Add new items at the top
            current.add(0, item)
            // Limit history to 100 entries, and drop the oldest when images and files pile up in memory
            var total = 0L
            val trimmed = current.take(100).filterIndexed { index, clip ->
                total += clip.content.length
                index == 0 || total <= MAX_TOTAL_CHARS
            }
            _clipboardHistory.value = trimmed
            saveToDiskLocked(trimmed)
            item
        }
    }

    override suspend fun deleteItem(id: String): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            val current = _clipboardHistory.value.toMutableList()
            val removed = current.removeAll { it.id == id }
            if (removed) {
                _clipboardHistory.value = current
                saveToDiskLocked(current)
            }
            removed
        }
    }

    override suspend fun clearAll(): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            _clipboardHistory.value = emptyList()
            if (historyFile.exists()) historyFile.delete()
            true
        }
    }
}
