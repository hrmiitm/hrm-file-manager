package com.hrm.filemanager

import android.app.Application
import com.hrm.filemanager.data.repository.ActionLogRepository
import com.hrm.filemanager.data.repository.ActionLogRepositoryImpl
import com.hrm.filemanager.data.repository.ClipboardRepository
import com.hrm.filemanager.data.repository.ClipboardRepositoryImpl
import com.hrm.filemanager.mcp.AgentAccess
import com.hrm.filemanager.mcp.AgentNotifications
import com.hrm.filemanager.mcp.ControlPhone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

class HrmApplication : Application() {

    companion object {
        lateinit var instance: HrmApplication
            private set

        val clipboardRepository: ClipboardRepository by lazy {
            ClipboardRepositoryImpl(instance)
        }

        val actionLogRepository: ActionLogRepository by lazy {
            ActionLogRepositoryImpl(instance)
        }

        val agentAccess: AgentAccess by lazy {
            val notifications = AgentNotifications(instance)
            // Kept out of backups: the settings and token hashes belong to this phone only.
            AgentAccess(instance.noBackupFilesDir, ControlPhone(instance), notifications) { description, details, success ->
                runBlocking { actionLogRepository.logAction("AGENT", description, details, success) }
            }.also { notifications.follow(it, CoroutineScope(Dispatchers.Default)) }
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
    }
}
