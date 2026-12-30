package com.hrm.filemanager.remote

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom

/** A browser the user allowed. Only a hash of its secret is kept, so this file opens nothing. */
data class ApprovedBrowser(val id: String, val name: String, val approvedAt: Long, internal val tokenHash: String)

class ApprovedBrowsers(private val file: File) {

    private val _browsers = MutableStateFlow(read())
    val browsers: StateFlow<List<ApprovedBrowser>> = _browsers.asStateFlow()

    /** Remembers a browser and returns the secret it has to show from now on. */
    @Synchronized
    fun approve(name: String, now: Long = System.currentTimeMillis()): String {
        val token = randomHex(32)
        save(_browsers.value + ApprovedBrowser(randomHex(8), name, now, hash(token)))
        return token
    }

    fun find(token: String?): ApprovedBrowser? {
        if (token.isNullOrEmpty()) return null
        val wanted = hash(token)
        return _browsers.value.find { MessageDigest.isEqual(it.tokenHash.toByteArray(), wanted.toByteArray()) }
    }

    @Synchronized
    fun remove(id: String) = save(_browsers.value.filter { it.id != id })

    private fun save(browsers: List<ApprovedBrowser>) {
        val json = JSONArray()
        for (browser in browsers) {
            json.put(
                JSONObject().put("id", browser.id).put("name", browser.name)
                    .put("approvedAt", browser.approvedAt).put("tokenHash", browser.tokenHash)
            )
        }
        val temp = File(file.path + ".tmp")
        temp.writeText(json.toString())
        file.delete()
        temp.renameTo(file)
        _browsers.value = browsers
    }

    private fun read(): List<ApprovedBrowser> = try {
        val json = JSONArray(file.readText())
        (0 until json.length()).map { json.getJSONObject(it) }.map {
            ApprovedBrowser(it.getString("id"), it.getString("name"), it.getLong("approvedAt"), it.getString("tokenHash"))
        }
    } catch (_: Exception) {
        emptyList() // First use, or an unreadable file: every browser asks again.
    }

    companion object {
        private val random = SecureRandom()

        fun randomHex(bytes: Int) = ByteArray(bytes).also { random.nextBytes(it) }.toHex()

        private fun hash(token: String) = MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).toHex()

        private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
    }
}
