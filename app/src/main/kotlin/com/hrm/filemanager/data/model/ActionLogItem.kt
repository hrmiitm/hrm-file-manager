package com.hrm.filemanager.data.model

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class ActionLogItem(
    val id: String = UUID.randomUUID().toString(),
    val actionType: String, // "DOWNLOAD", "UPLOAD", "DELETE", "RENAME", "ZIP", "SHARE_START", "CLIPBOARD_SYNC"
    val description: String,
    val details: String = "",
    val timestamp: Long = System.currentTimeMillis(),
    val success: Boolean = true
) {
    val formattedDate: String
        get() = SimpleDateFormat("MMM d, HH:mm:ss", Locale.getDefault()).format(Date(timestamp))
}

