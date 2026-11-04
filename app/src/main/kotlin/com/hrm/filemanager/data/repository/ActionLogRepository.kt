package com.hrm.filemanager.data.repository

import android.content.Context
import com.hrm.filemanager.data.model.ActionLogItem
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

interface ActionLogRepository {
    val logs: StateFlow<List<ActionLogItem>>
    suspend fun getLogs(): List<ActionLogItem>
    suspend fun logAction(type: String, description: String, details: String = "", success: Boolean = true)
    suspend fun clearLogs(): Boolean
}

class ActionLogRepositoryImpl(
    private val context: Context? = null,
    private val baseDir: File? = null
) : ActionLogRepository {

    constructor(context: Context) : this(context = context, baseDir = null)

    private val mutex = Mutex()
    private val logFile: File by lazy {
        File(baseDir ?: context?.filesDir ?: File("."), "action_history.json")
    }

    private val _logs = MutableStateFlow<List<ActionLogItem>>(emptyList())
    override val logs: StateFlow<List<ActionLogItem>> = _logs.asStateFlow()

    init {
        loadFromDisk()
    }

    private fun loadFromDisk() {
        try {
            if (logFile.exists()) {
                val jsonStr = logFile.readText(Charsets.UTF_8)
                val array = JSONArray(jsonStr)
                val list = mutableListOf<ActionLogItem>()
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    list.add(
                        ActionLogItem(
                            id = obj.getString("id"),
                            actionType = obj.getString("actionType"),
                            description = obj.getString("description"),
                            details = obj.optString("details", ""),
                            timestamp = obj.optLong("timestamp", System.currentTimeMillis()),
                            success = obj.optBoolean("success", true)
                        )
                    )
                }
                _logs.value = list
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun saveToDiskLocked(list: List<ActionLogItem>) {
        try {
            val array = JSONArray()
            for (item in list) {
                val obj = JSONObject().apply {
                    put("id", item.id)
                    put("actionType", item.actionType)
                    put("description", item.description)
                    put("details", item.details)
                    put("timestamp", item.timestamp)
                    put("success", item.success)
                }
                array.put(obj)
            }
            val tmp = File(logFile.parentFile ?: File("."), "action_history.json.tmp")
            tmp.writeText(array.toString(2), Charsets.UTF_8)
            if (logFile.exists()) logFile.delete()
            tmp.renameTo(logFile)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    override suspend fun getLogs(): List<ActionLogItem> = mutex.withLock {
        _logs.value
    }

    override suspend fun logAction(type: String, description: String, details: String, success: Boolean): Unit = mutex.withLock {
        withContext(Dispatchers.IO) {
            val item = ActionLogItem(
                actionType = type,
                description = description,
                details = details,
                timestamp = System.currentTimeMillis(),
                success = success
            )
            val current = _logs.value.toMutableList()
            current.add(0, item)
            val trimmed = current.take(200) // Keep latest 200 logs
            _logs.value = trimmed
            saveToDiskLocked(trimmed)
        }
    }

    override suspend fun clearLogs(): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            _logs.value = emptyList()
            if (logFile.exists()) logFile.delete()
            true
        }
    }
}
