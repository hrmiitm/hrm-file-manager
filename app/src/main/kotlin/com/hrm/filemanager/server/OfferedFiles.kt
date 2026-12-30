package com.hrm.filemanager.server

import java.io.File
import java.util.UUID

/** Files the phone sends to laptops, also from outside the shared folder. Each is known only by a random id. */
object OfferedFiles {
    private const val MAX_FILES = 50
    private val files = LinkedHashMap<String, File>()

    @Synchronized
    fun offer(file: File): String {
        val id = UUID.randomUUID().toString()
        files[id] = file
        if (files.size > MAX_FILES) files.remove(files.keys.first())
        return id
    }

    @Synchronized
    fun find(id: String): File? = files[id]

    @Synchronized
    fun clear() = files.clear()
}
