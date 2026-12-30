package com.hrm.filemanager.server.sftp

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.apache.sshd.common.config.keys.AuthorizedKeyEntry
import org.apache.sshd.common.config.keys.KeyUtils
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PublicKey
import java.security.SecureRandom
import java.security.interfaces.RSAPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

data class SftpSettings(
    val password: String,
    val readOnly: Boolean = false,
    val port: Int = SftpServer.DEFAULT_PORT,
    /** Public keys that may sign in without the password, one per line, as in ~/.ssh/id_ed25519.pub. */
    val authorizedKeys: String = ""
) {
    internal val keys: List<PublicKey> by lazy { parseKeys(authorizedKeys) }

    /** Dashes, spaces and capitals do not matter: people type this from one screen to another. */
    fun isPassword(entered: String): Boolean = MessageDigest.isEqual(digest(entered), digest(password))

    private fun digest(text: String) =
        MessageDigest.getInstance("SHA-256").digest(text.filter { it != '-' && it != ' ' }.lowercase().toByteArray())

    companion object {
        // Without i, l, o, 0 and 1, which look alike. 12 of these 31 characters make 59 bits.
        private const val LETTERS = "abcdefghjkmnpqrstuvwxyz23456789"

        fun newPassword(): String {
            val random = SecureRandom()
            return List(3) { String(CharArray(4) { LETTERS[random.nextInt(LETTERS.length)] }) }.joinToString("-")
        }

        /** @throws IllegalArgumentException with a message for the user if a line is not a usable key */
        fun parseKeys(text: String): List<PublicKey> {
            SftpServer.prepareLibrary()
            return text.lines().mapIndexedNotNull { index, line ->
                if (line.isBlank() || line.trim().startsWith("#")) return@mapIndexedNotNull null
                val key = try {
                    AuthorizedKeyEntry.parseAuthorizedKeyEntry(line.trim())
                        ?.takeIf { it.loginOptions.isNullOrEmpty() }
                        ?.resolvePublicKey(null, emptyMap(), null)
                } catch (_: Exception) {
                    null
                }
                val type = key?.let(KeyUtils::getKeyType)
                requireNotNull(key) { "Line ${index + 1} is not a public key" }
                require(type != null && (type == "ssh-ed25519" || type.startsWith("ecdsa-sha2-") || key is RSAPublicKey)) {
                    "Line ${index + 1}: this type of key is not supported"
                }
                require(key !is RSAPublicKey || key.modulus.bitLength() >= 2048) { "Line ${index + 1}: this RSA key is too short" }
                key
            }
        }
    }
}

/** Keeps the settings and the host key in [dir], which must be private to the app. */
class SftpSettingsStore(private val dir: File) {

    private val settingsFile = File(dir, "sftp_settings.json")
    private val hostKeyFile = File(dir, "sftp_host_key.json")

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<SftpSettings> = _settings.asStateFlow()

    /** Identifies the phone. Computers remember it and warn if it changes, so it is created only once. */
    val hostKey: KeyPair by lazy { loadHostKey() ?: createHostKey() }

    /** In the form that ssh prints: "SHA256:...". */
    val fingerprint: String by lazy {
        SftpServer.prepareLibrary()
        KeyUtils.getFingerPrint(hostKey.public)
    }

    @Synchronized
    fun update(change: (SftpSettings) -> SftpSettings) {
        val changed = change(_settings.value)
        save(changed)
        _settings.value = changed
    }

    private fun load(): SftpSettings {
        val saved = try {
            val json = JSONObject(settingsFile.readText())
            SftpSettings(
                password = json.getString("password"),
                readOnly = json.getBoolean("readOnly"),
                port = json.getInt("port"),
                authorizedKeys = json.getString("authorizedKeys")
            )
        } catch (_: Exception) {
            null
        }
        return saved ?: SftpSettings(SftpSettings.newPassword()).also {
            try {
                save(it)
            } catch (_: IOException) {
                // Storage is full: works until the app is closed.
            }
        }
    }

    private fun save(settings: SftpSettings) {
        writeAtomically(settingsFile, JSONObject().apply {
            put("password", settings.password)
            put("readOnly", settings.readOnly)
            put("port", settings.port)
            put("authorizedKeys", settings.authorizedKeys)
        })
    }

    private fun loadHostKey(): KeyPair? = try {
        val json = JSONObject(hostKeyFile.readText())
        val factory = KeyFactory.getInstance("EC")
        KeyPair(
            factory.generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(json.getString("public")))),
            factory.generatePrivate(PKCS8EncodedKeySpec(Base64.getDecoder().decode(json.getString("private"))))
        )
    } catch (_: Exception) {
        null
    }

    private fun createHostKey(): KeyPair {
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        writeAtomically(hostKeyFile, JSONObject().apply {
            put("public", Base64.getEncoder().encodeToString(pair.public.encoded))
            put("private", Base64.getEncoder().encodeToString(pair.private.encoded))
        })
        return pair
    }

    private fun writeAtomically(file: File, json: JSONObject) {
        val tmp = File(dir, "${file.name}.tmp")
        tmp.writeText(json.toString())
        if (file.exists()) file.delete()
        if (!tmp.renameTo(file)) throw IOException("Could not save ${file.name}")
    }
}
