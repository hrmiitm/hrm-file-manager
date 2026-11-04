package com.hrm.filemanager.data.model

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class ClipboardType {
    TEXT,
    IMAGE,
    FILE,
    URL
}

data class ClipboardItem(
    val id: String = UUID.randomUUID().toString(),
    val type: ClipboardType = ClipboardType.TEXT,
    val content: String,
    val sizeBytes: Long = content.toByteArray(Charsets.UTF_8).size.toLong(),
    val timestamp: Long = System.currentTimeMillis(),
    val source: String = "device", // "device" or "web"
    val fileName: String? = null
) {
    val formattedSize: String
        get() = StorageVolumeInfo.formatSize(sizeBytes)

    val formattedDate: String
        get() = SimpleDateFormat("MMM d, HH:mm:ss", Locale.getDefault()).format(Date(timestamp))

    val isLarge: Boolean
        get() = sizeBytes > 500 * 1024L // > 500 KB

    companion object {
        const val LARGE_SIZE_THRESHOLD_BYTES = 500 * 1024L // 500 KB
    }
}

