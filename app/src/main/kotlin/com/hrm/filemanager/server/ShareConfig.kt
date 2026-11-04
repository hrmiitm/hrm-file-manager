package com.hrm.filemanager.server

enum class AccessMode {
    READ_ONLY,
    FULL_ACCESS
}

enum class ShareMode {
    QUICK_SHARE,   // Port 8080: Rapid direct directory browser & download
    WEB_MANAGER    // Port 8000: Full modern SPA browser file manager
}

data class ShareConfig(
    val mode: ShareMode = ShareMode.QUICK_SHARE,
    val accessMode: AccessMode = AccessMode.READ_ONLY,
    val rootPath: String,
    val port: Int = if (mode == ShareMode.QUICK_SHARE) 8080 else 8000,
    val pin: String? = null,
    val autoStopMinutes: Int = 0 // 0 = unlimited
)

data class ShareStatus(
    val isRunning: Boolean = false,
    val mode: ShareMode = ShareMode.QUICK_SHARE,
    val accessMode: AccessMode = AccessMode.READ_ONLY,
    val port: Int = 8080,
    val rootPath: String = "",
    val ipAddress: String = "127.0.0.1",
    val url: String = "http://127.0.0.1:8080",
    val pin: String? = null,
    val startTime: Long = 0L,
    val totalDownloads: Int = 0,
    val totalUploads: Int = 0
)

