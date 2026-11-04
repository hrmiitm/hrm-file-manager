package com.hrm.filemanager

import android.app.Application
import com.hrm.filemanager.data.repository.ActionLogRepository
import com.hrm.filemanager.data.repository.ActionLogRepositoryImpl
import com.hrm.filemanager.data.repository.ClipboardRepository
import com.hrm.filemanager.data.repository.ClipboardRepositoryImpl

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
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
    }
}
