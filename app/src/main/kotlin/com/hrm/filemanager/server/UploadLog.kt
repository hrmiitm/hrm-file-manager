package com.hrm.filemanager.server

import java.io.File
import java.util.Timer
import java.util.TimerTask

/** Reports a burst of uploads once. Line by line, one big folder would push out the whole history. */
class UploadLog(private val report: (description: String, details: String) -> Unit) {
    private val timer = Timer("HrmUploadLog", true)
    private var pending: TimerTask? = null
    private var count = 0
    private var last: File? = null
    private var folder: File? = null

    @Synchronized
    fun add(file: File, targetDir: File) {
        if (folder != targetDir) flush()
        count++
        last = file
        folder = targetDir
        pending?.cancel()
        pending = object : TimerTask() {
            override fun run() = flush()
        }.also {
            try { timer.schedule(it, 1500) } catch (_: IllegalStateException) { flush() } // Already closed
        }
    }

    @Synchronized
    private fun flush() {
        val file = last ?: return
        if (count == 1) report("Uploaded ${file.name}", file.path)
        else report("Uploaded $count files", folder?.path.orEmpty())
        count = 0
        last = null
    }

    fun close() {
        timer.cancel()
        flush()
    }
}
