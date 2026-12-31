package com.hrm.filemanager.server

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.MimeTypeMap
import android.widget.Toast
import com.hrm.filemanager.BuildConfig
import com.hrm.filemanager.HrmApplication
import com.hrm.filemanager.data.ClipMedia
import com.hrm.filemanager.data.ZipTools
import com.hrm.filemanager.data.freeName
import com.hrm.filemanager.data.model.ClipboardItem
import com.hrm.filemanager.data.model.ClipboardType
import com.hrm.filemanager.data.model.FileFacts
import com.hrm.filemanager.mcp.AgentAccess
import com.hrm.filemanager.mcp.McpEndpoint
import com.hrm.filemanager.remote.RemoteApi
import com.hrm.filemanager.remote.RemoteAvailability
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.net.InetAddress
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread

class HrmHttpServer(
    private val context: Context? = null,
    val config: ShareConfig,
    agentAccess: AgentAccess? = null,
    private val onActivityEvent: ((String) -> Unit)? = null
) : NanoHTTPD("0.0.0.0", config.port) {

    private val sessionTokens: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private val moveLock = Any()
    private val jobs = FileJobs()
    private val mcp = agentAccess?.takeIf { config.mode == ShareMode.WEB_MANAGER }?.let { McpEndpoint(it, this) }
    private val pinGuard = config.pin?.takeIf { it.isNotEmpty() }?.let { PinGuard(it) }
    private val uploadLog = UploadLog { description, details -> log("UPLOAD", description, details) }
    val rootCanonicalDir: File = File(config.rootPath).canonicalFile

    @Volatile
    var totalDownloads = 0
        private set
    @Volatile
    var totalUploads = 0
        private set

    companion object {
        /** Marks clips the server put on the device clipboard, so they are not captured a second time. */
        const val WEB_CLIP_LABEL = "HRM Web Clip"

        /** A clip of about 7 MB: base64 makes it a third larger. */
        private const val MAX_CLIP_REQUEST_BYTES = 10L * 1024 * 1024

        /** How long a stalled client may pause. NanoHTTPD's 5 seconds cuts off uploads on weak Wi-Fi. */
        const val SOCKET_TIMEOUT_MS = 60_000

        /** A PIN and little else, so nobody can fill the phone's storage before signing in. */
        private const val MAX_AUTH_REQUEST_BYTES = 4096L

        /** The length of a random UUID, longer than any PIN the app accepts. */
        private const val TOKEN_LENGTH = 36

        private val UNPROCESSABLE = object : Response.IStatus {
            override fun getRequestStatus() = 422
            override fun getDescription() = "422 Unprocessable Content"
        }

        private val INSUFFICIENT_STORAGE = object : Response.IStatus {
            override fun getRequestStatus() = 507
            override fun getDescription() = "507 Insufficient Storage"
        }

        private val IPV4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")

        /** Name endings used on home networks, which nobody can register as a public domain. */
        private val LOCAL_SUFFIXES = listOf(".local", ".lan", ".home", ".internal", ".localdomain", ".home.arpa", ".localhost")
    }

    override fun serve(session: IHTTPSession): Response {
        val response = route(session)
        // The body may still be unread. It must not run as the next request: it can be any file.
        if (hasBody(session) && response.status.requestStatus >= 400) response.closing()
        if (session.method == Method.HEAD) {
            // NanoHTTPD would send the whole body after the headers, and the browser would take it
            // for the start of the next reply.
            response.data?.close()
            response.data = ByteArrayInputStream(ByteArray(0))
        }
        return response
    }

    /** Compressing would break ranges, and hold events back until a whole block of them is full. */
    override fun useGzipWhenAccepted(r: Response): Boolean =
        r.getHeader("Accept-Ranges") == null && r.mimeType != "text/event-stream" && super.useGzipWhenAccepted(r)

    /**
     * NanoHTTPD asks DNS for the name of every client, which can hold up each new connection for
     * seconds on a home network. An address that already carries a name avoids that.
     */
    override fun createClientHandler(finalAccept: Socket, inputStream: InputStream): ClientHandler =
        object : ClientHandler(inputStream, finalAccept) {
            override fun run() {
                try {
                    finalAccept.tcpNoDelay = true
                    val ip = finalAccept.inetAddress
                    val client = InetAddress.getByAddress(ip.hostAddress, ip.address)
                    val session = HTTPSession(DefaultTempFileManager(), inputStream, finalAccept.getOutputStream(), client)
                    while (!finalAccept.isClosed) session.execute()
                } catch (_: SocketException) {
                    // The normal end of a connection.
                } catch (_: SocketTimeoutException) {
                    // An idle connection.
                } catch (e: Exception) {
                    e.printStackTrace()
                } finally {
                    close()
                    asyncRunner.closed(this)
                }
            }
        }

    private fun route(session: IHTTPSession): Response {
        val uri = session.uri
        val method = session.method
        assumeUtf8Body(session)

        if (!isFromOwnPage(session)) {
            // Close the connection: the refused body is still unread and would otherwise be
            // parsed as the next request.
            return forbiddenResponse("Requests from other websites are not allowed").apply {
                addHeader("Connection", "close")
            }
        }

        // AI agents sign in with their own token: the PIN does not open /mcp, and a token opens nothing else.
        if (mcp?.handles(uri) == true) return mcp.serve(session)

        // Check authentication if PIN is set
        if (!isPublic(session)) refuseWithoutPin(session)?.let { return it }

        try {
            return when {
                // PIN auth endpoint
                (uri == "/api/auth" || uri == "/auth") && method == Method.POST -> handleAuth(session)

                // Web Manager SPA Static Assets & API
                config.mode == ShareMode.WEB_MANAGER -> handleWebManager(session)

                // Quick Share Mode
                else -> handleQuickShare(session)
            }
        } catch (e: Exception) {
            e.printStackTrace()
            val errJson = JSONObject().put("error", e.message ?: "Internal Server Error")
            return newFixedLengthResponse(Response.Status.INTERNAL_ERROR, "application/json", errJson.toString()).closing()
        }
    }

    /** The page itself holds nothing private: it loads first and then asks for the PIN. */
    private fun isPublic(session: IHTTPSession): Boolean = when {
        session.uri == "/api/auth" || session.uri == "/auth" -> session.method == Method.POST
        config.mode == ShareMode.WEB_MANAGER -> session.uri == "/api/info" || !session.uri.startsWith("/api/")
        else -> false
    }

    /** NanoHTTPD decodes bodies as US-ASCII unless a charset is declared, which garbles non-English text. */
    private fun assumeUtf8Body(session: IHTTPSession) {
        val contentType = session.headers["content-type"] ?: return
        if (contentType.contains("charset", ignoreCase = true)) return
        (session.headers as? HashMap<String, String>)?.put("content-type", "$contentType; charset=UTF-8")
    }

    /**
     * Refuses requests made by other websites open in a browser on the same network. They could
     * otherwise read or change files whenever a share runs without a PIN.
     *
     * - `Origin` names the page that sent the request, so it must be this server.
     * - `Host` must be a local address, or a public domain could be pointed at the device
     *   (DNS rebinding) and count as "this server".
     */
    private fun isFromOwnPage(session: IHTTPSession): Boolean {
        val host = session.headers["host"]
        if (host != null && !isLocalHost(host)) return false
        val origin = session.headers["origin"] ?: return true
        return host != null && origin.substringAfter("://").equals(host, ignoreCase = true)
    }

    private fun isLocalHost(hostHeader: String): Boolean {
        if (hostHeader.startsWith("[")) return true // IPv6 literal
        val name = hostHeader.substringBefore(":").lowercase()
        return IPV4.matches(name) || !name.contains('.') || LOCAL_SUFFIXES.any { name.endsWith(it) }
    }

    private fun hasSession(session: IHTTPSession): Boolean {
        if (pinGuard == null) return true
        val bearer = bearerValue(session)
        if (bearer != null && bearer in sessionTokens) return true
        return session.headers["cookie"].orEmpty().split(";").any { it.trim().removePrefix("hrm_token=") in sessionTokens }
    }

    private fun bearerValue(session: IHTTPSession): String? =
        session.headers["authorization"]?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }?.substring(7)?.trim()

    /** Returns null when the request may go on: it belongs to a signed-in session or carries the PIN. */
    private fun refuseWithoutPin(session: IHTTPSession): Response? {
        val guard = pinGuard ?: return null
        if (hasSession(session)) return null
        // A token of an earlier share is an expired session, not a guess.
        val attempt = session.headers["x-pin"] ?: bearerValue(session)?.takeIf { it.length < TOKEN_LENGTH }
        val wait = if (attempt == null) 0 else {
            val result = guard.check(session.remoteIpAddress, attempt)
            if (result.accepted) return null
            result.waitSeconds
        }
        val refusal = when {
            config.mode == ShareMode.QUICK_SHARE && !session.uri.startsWith("/api/") -> servePinPage(waitSeconds = wait)
            wait > 0 -> tooManyTries(wait)
            else -> newFixedLengthResponse(
                Response.Status.UNAUTHORIZED, "application/json",
                JSONObject().put("error", "Unauthorized").put("pinRequired", true).toString()
            )
        }
        return if (hasBody(session)) refusal.closing() else refusal
    }

    private fun hasBody(session: IHTTPSession) =
        (session.headers["content-length"]?.toLongOrNull() ?: 0L) > 0L || session.headers.containsKey("transfer-encoding")

    private fun tooManyTries(waitSeconds: Int): Response {
        val message = "Too many wrong PINs. Try again in ${PinGuard.describeWait(waitSeconds)}."
        val json = JSONObject().put("success", false).put("error", message).put("pinRequired", true).put("retryAfter", waitSeconds)
        return newFixedLengthResponse(Response.Status.TOO_MANY_REQUESTS, "application/json", json.toString()).apply {
            addHeader("Retry-After", waitSeconds.toString())
        }
    }

    private fun handleAuth(session: IHTTPSession): Response {
        if ((session.headers["content-length"]?.toLongOrNull() ?: 0L) > MAX_AUTH_REQUEST_BYTES) {
            return jsonError(Response.Status.PAYLOAD_TOO_LARGE, "Request too large").closing()
        }
        val body = mutableMapOf<String, String>()
        session.parseBody(body)
        val sentPin = try { JSONObject(body["postData"] ?: "{}").optString("pin") } catch (_: org.json.JSONException) { "" }
        val pin = sentPin.ifEmpty { session.parameters["pin"]?.firstOrNull().orEmpty() }

        val isForm = session.uri == "/auth"
        val result = pinGuard?.check(session.remoteIpAddress, pin) ?: PinGuard.Result(true)
        if (!result.accepted) {
            return when {
                isForm -> servePinPage("Wrong PIN. Please try again.", result.waitSeconds)
                result.waitSeconds > 0 -> tooManyTries(result.waitSeconds)
                else -> newFixedLengthResponse(
                    Response.Status.FORBIDDEN, "application/json",
                    JSONObject().put("success", false).put("error", "Wrong PIN. Please try again.").toString()
                )
            }
        }

        val token = UUID.randomUUID().toString()
        sessionTokens.add(token)
        // The Quick Share PIN page is a plain HTML form, so send the browser on to the listing.
        val res = if (isForm) {
            newFixedLengthResponse(Response.Status.REDIRECT_SEE_OTHER, "text/html", "").apply { addHeader("Location", "/") }
        } else {
            newFixedLengthResponse(
                Response.Status.OK, "application/json", JSONObject().put("success", true).put("token", token).toString()
            )
        }
        res.addHeader("Set-Cookie", "hrm_token=$token; Path=/; HttpOnly; SameSite=Lax")
        return res
    }

    private fun handleWebManager(session: IHTTPSession): Response {
        val uri = session.uri
        val method = if (session.method == Method.HEAD) Method.GET else session.method

        if (uri.startsWith("/api/")) {
            return when {
                uri == "/api/info" && method == Method.GET -> handleApiInfo(session)
                uri == "/api/events" && method == Method.GET -> handleApiEvents(session)
                uri.startsWith("/api/remote/") && context != null -> RemoteApi(context).handle(session)
                uri == "/api/shared" && method == Method.GET -> handleApiShared(session)
                uri == "/api/ls" && method == Method.GET -> handleApiList(session)
                uri == "/api/download" && method == Method.GET -> handleApiDownload(session)
                uri == "/api/preview" && method == Method.GET -> handleApiPreview(session)
                uri == "/api/thumb" && method == Method.GET -> handleApiThumb(session)
                uri == "/api/zip" && method == Method.GET -> handleApiZip(session)
                uri == "/api/archive" && method == Method.GET -> handleApiArchiveList(session)
                uri == "/api/archive/file" && method == Method.GET -> handleApiArchiveFile(session)
                uri == "/api/job" && method == Method.GET -> handleApiJob(session, cancel = false)
                (uri == "/api/extract" || uri == "/api/compress" || uri == "/api/job") && config.accessMode == AccessMode.READ_ONLY ->
                    forbiddenResponse("Server is in Read-Only mode").closing()
                uri == "/api/extract" && method == Method.POST -> handleApiExtract(session)
                uri == "/api/compress" && method == Method.POST -> handleApiCompress(session)
                uri == "/api/job" && method == Method.DELETE -> handleApiJob(session, cancel = true)
                uri == "/api/upload" && method == Method.POST -> handleApiUpload(session)
                uri == "/api/mkdir" && method == Method.POST -> handleApiMkdir(session)
                uri == "/api/rename" && method == Method.POST -> handleApiRename(session)
                uri == "/api/delete" && (method == Method.DELETE || method == Method.POST) -> handleApiDelete(session)
                uri == "/api/clipboard" && method == Method.GET -> handleApiClipboardGet(session)
                uri == "/api/clipboard" && method == Method.POST -> handleApiClipboardPost(session)
                uri == "/api/clipboard" && method == Method.DELETE -> handleApiClipboardDelete(session)
                uri == "/api/activity" && method == Method.GET -> handleApiActivityGet()
                uri == "/api/activity" && method == Method.DELETE -> {
                    if (config.accessMode == AccessMode.READ_ONLY) return forbiddenResponse("Server is in Read-Only mode")
                    runBlocking { HrmApplication.actionLogRepository.clearLogs() }
                    newFixedLengthResponse(Response.Status.OK, "application/json", JSONObject().put("success", true).toString())
                }
                else -> newFixedLengthResponse(Response.Status.NOT_FOUND, "application/json", "{\"error\":\"Not Found\"}")
            }
        }

        // Serve Web App Static Assets from assets/webapp/
        var assetPath = if (uri == "/" || uri.isEmpty()) "index.html" else uri.removePrefix("/")
        return serveAsset("webapp/$assetPath")
    }

    private fun serveAsset(assetFilePath: String): Response {
        val ctx = context ?: return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Context not available")
        return try {
            val inputStream: InputStream = ctx.assets.open(assetFilePath)
            val mimeType = getMimeType(assetFilePath)
            newChunkedResponse(Response.Status.OK, mimeType, inputStream)
        } catch (e: Exception) {
            // If asset not found and not an API call, fallback to index.html (SPA routing)
            try {
                val inputStream: InputStream = ctx.assets.open("webapp/index.html")
                newChunkedResponse(Response.Status.OK, "text/html; charset=UTF-8", inputStream)
            } catch (fallbackEx: Exception) {
                newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Asset not found: $assetFilePath")
            }
        }
    }

    private fun handleApiInfo(session: IHTTPSession): Response {
        val totalSpace = rootCanonicalDir.totalSpace
        val freeSpace = rootCanonicalDir.freeSpace
        val usedSpace = (totalSpace - freeSpace).coerceAtLeast(0L)

        val storageObj = JSONObject().apply {
            put("total", totalSpace)
            put("free", freeSpace)
            put("used", usedSpace)
        }

        val deviceModel = try {
            android.os.Build.MODEL ?: "Android Device"
        } catch (_: Throwable) {
            "Android Device"
        }

        val isRo = config.accessMode == AccessMode.READ_ONLY
        val json = JSONObject().apply {
            put("appName", "HRM File Manager")
            put("version", BuildConfig.VERSION_NAME)
            put("rootPath", rootCanonicalDir.absolutePath)
            put("currentPath", rootCanonicalDir.absolutePath)
            put("deviceName", deviceModel)
            put("mode", config.mode.name)
            put("accessMode", config.accessMode.name)
            put("isReadOnly", isRo)
            put("readOnly", isRo)
            put("canWrite", !isRo)
            put("storage", storageObj)
            put("pinRequired", pinGuard != null)
            put("authenticated", hasSession(session))
            put("remoteAvailable", RemoteAvailability.enabled)
            put("totalDownloads", totalDownloads)
            put("totalUploads", totalUploads)
        }
        return newFixedLengthResponse(Response.Status.OK, "application/json", json.toString())
    }

    private fun handleApiEvents(session: IHTTPSession): Response {
        val since = (session.headers["last-event-id"] ?: session.parameters["since"]?.firstOrNull())?.toLongOrNull()
        if (session.parameters["poll"]?.firstOrNull() == "1") {
            return newFixedLengthResponse(Response.Status.OK, "application/json", EventHub.poll(since).toString())
        }
        val stream = EventHub.open(since, session.remoteIpAddress) ?: return jsonError(Response.Status.SERVICE_UNAVAILABLE, "Too many open pages")
        return newChunkedResponse(Response.Status.OK, "text/event-stream", stream).apply {
            addHeader("Cache-Control", "no-store")
        }
    }

    /** A screenshot or a file sent from another app, by its random id. It may lie outside the shared folder. */
    private fun handleApiShared(session: IHTTPSession): Response {
        val id = session.parameters["id"]?.firstOrNull() ?: return notFound()
        val file = OfferedFiles.find(id) ?: try {
            runBlocking { HrmApplication.clipboardRepository.getHistory() }.find { it.id == id }?.path?.let { File(it) }
        } catch (_: Exception) { null }
        if (file == null || !file.exists()) return notFound()
        if (file.isDirectory) return zipFolder(file)

        if (session.parameters["thumb"]?.firstOrNull() == "1") {
            context?.let { Thumbnails.get(it, file) }?.let { return serveThumb(it) }
        }
        val download = session.parameters["download"]?.firstOrNull() == "1"
        if (download && session.method == Method.GET && session.headers["range"] == null) {
            totalDownloads++
            log("DOWNLOAD", "Downloaded ${file.name}", file.path)
        }
        return serveFile(session, file, inline = !download)
    }

    private fun handleApiList(session: IHTTPSession): Response {
        val reqPath = session.parameters["path"]?.firstOrNull() ?: ""
        val targetFile = resolveSafeFile(reqPath) ?: return forbiddenResponse("Path traversal forbidden")

        if (!targetFile.exists()) {
            return newFixedLengthResponse(Response.Status.NOT_FOUND, "application/json", "{\"error\":\"Path not found\"}")
        }

        val isTargetRoot = targetFile.canonicalPath == rootCanonicalDir.canonicalPath
        val parentPath = if (isTargetRoot) null else targetFile.parentFile?.takeIf { isInsideRoot(it) }?.absolutePath
        val isRo = config.accessMode == AccessMode.READ_ONLY

        val items = JSONArray()
        if (targetFile.isDirectory) {
            val folder = getRelativePath(targetFile).trimEnd('/')
            for (facts in FileFacts.list(targetFile).orEmpty()) {
                val file = facts.file
                val isDir = facts.isDirectory
                val obj = JSONObject().apply {
                    put("name", file.name)
                    put("path", file.absolutePath)
                    put("relativePath", "$folder/${file.name}")
                    put("isDirectory", isDir)
                    put("size", facts.size)
                    put("modified", facts.modified)
                    put("mime", if (isDir) JSONObject.NULL else getMimeType(file.name))
                    put("ext", file.extension.lowercase())
                    put("itemCount", if (isDir) (file.list()?.size ?: 0) else 0)
                }
                items.put(obj)
            }
        }

        val result = JSONObject().apply {
            put("path", targetFile.absolutePath)
            put("absolutePath", targetFile.absolutePath)
            put("relativePath", getRelativePath(targetFile))
            put("parent", parentPath ?: JSONObject.NULL)
            put("isRoot", isTargetRoot)
            put("accessMode", config.accessMode.name)
            put("isReadOnly", isRo)
            put("readOnly", isRo)
            put("canWrite", !isRo)
            put("items", items)
            put("files", items)
        }
        return newFixedLengthResponse(Response.Status.OK, "application/json", result.toString())
    }

    private fun handleApiDownload(session: IHTTPSession): Response {
        val file = resolveSafeFile(session.parameters["path"]?.firstOrNull()) ?: return forbiddenResponse("Path forbidden")
        if (!file.isFile) return notFound()

        // A resumed download asks for the rest of the file, so only count it once.
        val range = session.headers["range"]
        if (session.method == Method.GET && (range == null || range.startsWith("bytes=0-"))) {
            totalDownloads++
            onActivityEvent?.invoke("Downloaded: ${file.name}")
            log("DOWNLOAD", "Downloaded ${file.name}", file.path)
        }
        return serveFile(session, file, inline = false)
    }

    private fun handleApiPreview(session: IHTTPSession): Response {
        val file = resolveSafeFile(session.parameters["path"]?.firstOrNull()) ?: return forbiddenResponse("Path forbidden")
        if (!file.isFile) return notFound()
        return serveFile(session, file, inline = true)
    }

    private fun handleApiThumb(session: IHTTPSession): Response {
        val file = resolveSafeFile(session.parameters["path"]?.firstOrNull()) ?: return forbiddenResponse("Path forbidden")
        val thumb = context?.takeIf { file.isFile }?.let { Thumbnails.get(it, file) } ?: return notFound()
        return serveThumb(thumb)
    }

    private fun serveThumb(thumb: File): Response =
        newFixedLengthResponse(Response.Status.OK, "image/webp", FileInputStream(thumb), thumb.length()).apply {
            addHeader("Cache-Control", "private, max-age=86400") // The URL changes when the file does.
        }

    /**
     * Streams a file straight from disk. Honours `Range`, so players can start at once and jump
     * around in multi-GB files, and interrupted downloads can resume.
     */
    internal fun serveFile(session: IHTTPSession, file: File, inline: Boolean): Response =
        serveContent(session, file.name, file.length(), file.lastModified(), inline) { start ->
            FileInputStream(file).apply { if (start > 0) channel.position(start) }
        }

    private fun serveContent(
        session: IHTTPSession,
        name: String,
        length: Long,
        modified: Long,
        inline: Boolean,
        open: (start: Long) -> InputStream
    ): Response {
        val etag = "\"${length.toString(16)}-${modified.toString(16)}\""
        if (inline && session.headers["if-none-match"] == etag) {
            return newFixedLengthResponse(Response.Status.NOT_MODIFIED, null, "").apply { addHeader("ETag", etag) }
        }

        // If the file changed since the client got its first part, it needs the whole file again.
        val ifRange = session.headers["if-range"]
        val range = session.headers["range"]?.takeIf { ifRange == null || ifRange == etag }?.let { parseRange(it, length) }
        if (range != null && range.isEmpty()) {
            return newFixedLengthResponse(Response.Status.RANGE_NOT_SATISFIABLE, "text/plain", "").apply {
                addHeader("Content-Range", "bytes */$length")
            }
        }

        val mime = getMimeType(name)
        val contentType = if (inline && mime.startsWith("text/")) "$mime; charset=UTF-8" else mime
        val start = range?.first ?: 0L
        val count = if (range != null) range.last - range.first + 1 else length
        val stream = open(start)

        val status = if (range != null) Response.Status.PARTIAL_CONTENT else Response.Status.OK
        return newFixedLengthResponse(status, contentType, stream, count).apply {
            addHeader("Accept-Ranges", "bytes")
            addHeader("ETag", etag)
            addHeader("Cache-Control", "no-cache")
            addHeader("X-Content-Type-Options", "nosniff")
            addHeader("Content-Disposition", contentDisposition(if (inline) "inline" else "attachment", name))
            if (range != null) addHeader("Content-Range", "bytes ${range.first}-${range.last}/$length")
            // A shared web page must not run scripts that could use this server's API.
            if (inline && (mime.contains("html") || mime.contains("xml"))) {
                addHeader("Content-Security-Policy", "sandbox")
            }
        }
    }

    // ---- ZIP archives: browse and play without extracting, extract, create ----

    private fun archiveFrom(path: String?): File? =
        resolveSafeFile(path)?.takeIf { it.isFile }

    private fun handleApiArchiveList(session: IHTTPSession): Response {
        val zip = archiveFrom(session.parameters["path"]?.firstOrNull()) ?: return notFound()
        val folder = session.parameters["folder"]?.firstOrNull() ?: ""
        val items = try {
            ZipTools.list(zip, folder)
        } catch (e: Exception) {
            return jsonError(UNPROCESSABLE, e.message ?: "Could not open this archive")
        }
        val array = JSONArray()
        for (item in items) {
            array.put(JSONObject().apply {
                put("name", item.name)
                put("path", item.path)
                put("isDirectory", item.isDirectory)
                put("size", item.size)
                put("modified", item.modified)
                put("mime", if (item.isDirectory) JSONObject.NULL else getMimeType(item.name))
                put("itemCount", item.itemCount)
                put("stored", item.isStored)
            })
        }
        return newFixedLengthResponse(Response.Status.OK, "application/json", JSONObject().put("items", array).toString())
    }

    private fun handleApiArchiveFile(session: IHTTPSession): Response {
        val zip = archiveFrom(session.parameters["path"]?.firstOrNull()) ?: return notFound()
        val entryPath = session.parameters["entry"]?.firstOrNull() ?: return notFound()
        val inline = session.parameters["download"]?.firstOrNull() != "1"
        return try {
            val entry = ZipTools.find(zip, entryPath) ?: return notFound()
            serveContent(session, entry.name, entry.size, zip.lastModified(), inline) { start ->
                // HEAD needs only the headers, so do not unpack anything for it.
                if (session.method == Method.HEAD) ByteArrayInputStream(ByteArray(0)) else ZipTools.openEntry(zip, entry.path, start)
            }
        } catch (e: Exception) {
            jsonError(UNPROCESSABLE, e.message ?: "Could not read this archive")
        }
    }

    private fun handleApiExtract(session: IHTTPSession): Response {
        val body = readJsonBody(session)
        val zip = archiveFrom(body.optString("path")) ?: return notFound()
        val target = zip.parentFile ?: return notFound()
        val entries = body.optJSONArray("entries")?.let { arr -> List(arr.length()) { arr.getString(it) } }
        val id = jobs.start(onDone = { log("ZIP", "Extracted ${it.name}", "From ${zip.name}") }) { progress ->
            ZipTools.extract(zip, target, entries, progress)
        }
        return newFixedLengthResponse(Response.Status.OK, "application/json", JSONObject().put("job", id).toString())
    }

    private fun handleApiCompress(session: IHTTPSession): Response {
        val body = readJsonBody(session)
        val paths = body.optJSONArray("paths")?.let { arr -> List(arr.length()) { arr.getString(it) } }.orEmpty()
        val sources = paths.map { resolveSafeFile(it) ?: return forbiddenResponse("Path forbidden") }.filter { it.exists() }
        if (sources.isEmpty()) return jsonError(Response.Status.BAD_REQUEST, "Nothing selected")
        val folder = sources.first().takeIf { it.path != rootCanonicalDir.path }?.parentFile ?: rootCanonicalDir
        val name = File(body.optString("name").trim()).name.removeSuffix(".zip").ifBlank { "archive" }
        val id = jobs.start(onDone = { log("ZIP", "Created ${it.name}", it.path) }) { progress ->
            listOf(ZipTools.compress(sources, File(folder, "$name.zip"), progress))
        }
        return newFixedLengthResponse(Response.Status.OK, "application/json", JSONObject().put("job", id).toString())
    }

    private fun handleApiJob(session: IHTTPSession, cancel: Boolean): Response {
        val id = session.parameters["id"]?.firstOrNull() ?: return notFound()
        if (cancel) jobs.cancel(id)
        val status = jobs.status(id) ?: return notFound()
        return newFixedLengthResponse(Response.Status.OK, "application/json", status.toString())
    }

    private fun readJsonBody(session: IHTTPSession): JSONObject {
        val body = mutableMapOf<String, String>()
        session.parseBody(body)
        return try { JSONObject(body["postData"] ?: "{}") } catch (_: org.json.JSONException) { JSONObject() }
    }

    override fun stop() {
        mcp?.close()
        jobs.shutdown()
        EventHub.closeAll()
        OfferedFiles.clear()
        super.stop()
        uploadLog.close()
    }

    /** Returns null when the header should be ignored, and an empty range when it cannot be satisfied. */
    internal fun parseRange(header: String, length: Long): LongRange? {
        val match = Regex("""bytes=(\d*)-(\d*)""").matchEntire(header.trim()) ?: return null
        val (from, to) = match.destructured
        return when {
            from.isNotEmpty() -> {
                val start = from.toLongOrNull() ?: return null
                val end = if (to.isEmpty()) length - 1 else minOf(to.toLongOrNull() ?: return null, length - 1)
                if (start >= length) LongRange.EMPTY else if (start > end) null else start..end
            }
            to.isNotEmpty() -> {
                val suffix = to.toLongOrNull() ?: return null
                if (suffix == 0L || length == 0L) LongRange.EMPTY else maxOf(0L, length - suffix) until length
            }
            else -> null
        }
    }

    private fun contentDisposition(type: String, name: String): String {
        val ascii = name.map { if (it.code in 32..126 && it != '"' && it != '\\') it else '_' }.joinToString("")
        val encoded = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
        return "$type; filename=\"$ascii\"; filename*=UTF-8''$encoded"
    }

    private fun notFound(): Response = jsonError(Response.Status.NOT_FOUND, "File not found")

    private fun jsonError(status: Response.IStatus, message: String): Response =
        newFixedLengthResponse(status, "application/json", JSONObject().put("error", message).toString())

    /** For replies sent before the request body was read: the rest must not be parsed as a new request. */
    private fun Response.closing(): Response = apply { addHeader("Connection", "close") }

    private fun log(type: String, description: String, details: String, success: Boolean = true) {
        try {
            runBlocking { HrmApplication.actionLogRepository.logAction(type, description, details, success) }
        } catch (_: Exception) {}
    }

    private fun handleApiZip(session: IHTTPSession): Response {
        val pathsParam = session.parameters["paths"]?.firstOrNull()
        val reqPath = session.parameters["path"]?.firstOrNull() ?: ""

        if (!pathsParam.isNullOrEmpty()) {
            val fileList = mutableListOf<File>()
            try {
                val jsonArr = JSONArray(pathsParam)
                for (i in 0 until jsonArr.length()) {
                    resolveSafeFile(jsonArr.getString(i))?.let { if (it.exists()) fileList.add(it) }
                }
            } catch (_: Exception) {
                pathsParam.split(",").map { it.trim() }.forEach { p ->
                    resolveSafeFile(p)?.let { if (it.exists()) fileList.add(it) }
                }
            }

            if (fileList.isEmpty()) {
                return newFixedLengthResponse(Response.Status.BAD_REQUEST, "text/plain", "No valid files specified")
            }

            val zipName = "selection_${System.currentTimeMillis()}.zip"
            val pipedIn = PipedInputStream()
            val pipedOut = PipedOutputStream(pipedIn)

            thread(name = "ZipSelectionStreamer") {
                try {
                    ZipOutputStream(pipedOut).use { zos ->
                        val buffer = ByteArray(8192)
                        for (file in fileList) {
                            if (file.isDirectory) {
                                zipDirectory(file.parentFile ?: file, file, zos)
                            } else {
                                val entry = ZipEntry(file.name)
                                zos.putNextEntry(entry)
                                FileInputStream(file).use { fis ->
                                    var len: Int
                                    while (fis.read(buffer).also { len = it } > 0) {
                                        zos.write(buffer, 0, len)
                                    }
                                }
                                zos.closeEntry()
                            }
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }

            totalDownloads++
            onActivityEvent?.invoke("Downloaded ZIP: $zipName")
            val response = newChunkedResponse(Response.Status.OK, "application/zip", pipedIn)
            response.addHeader("Content-Disposition", "attachment; filename=\"$zipName\"")
            return response
        }

        val dir = resolveSafeFile(reqPath) ?: return forbiddenResponse("Path forbidden")
        if (!dir.exists() || !dir.isDirectory) {
            return newFixedLengthResponse(Response.Status.BAD_REQUEST, "text/plain", "Path is not a directory")
        }

        return zipFolder(dir)
    }

    private fun zipFolder(dir: File): Response {
        val zipName = "${dir.name.ifEmpty { "files" }}.zip"
        val pipedIn = PipedInputStream()
        val pipedOut = PipedOutputStream(pipedIn)

        thread(name = "ZipStreamer") {
            try {
                ZipOutputStream(pipedOut).use { zos ->
                    zipDirectory(dir, dir, zos)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        totalDownloads++
        onActivityEvent?.invoke("Downloaded ZIP: $zipName")

        val response = newChunkedResponse(Response.Status.OK, "application/zip", pipedIn)
        response.addHeader("Content-Disposition", contentDisposition("attachment", zipName))
        return response
    }

    private fun zipDirectory(root: File, source: File, zos: ZipOutputStream) {
        val files = source.listFiles() ?: return
        val buffer = ByteArray(8192)
        for (file in files) {
            val relPath = file.relativeTo(root).path
            if (file.isDirectory) {
                val entry = ZipEntry("$relPath/")
                zos.putNextEntry(entry)
                zos.closeEntry()
                zipDirectory(root, file, zos)
            } else {
                val entry = ZipEntry(relPath)
                zos.putNextEntry(entry)
                FileInputStream(file).use { fis ->
                    var len: Int
                    while (fis.read(buffer).also { len = it } > 0) {
                        zos.write(buffer, 0, len)
                    }
                }
                zos.closeEntry()
            }
        }
    }

    private fun handleApiUpload(session: IHTTPSession): Response {
        if (config.accessMode == AccessMode.READ_ONLY) {
            return forbiddenResponse("Server is in Read-Only mode").closing()
        }

        val reqPath = session.parameters["path"]?.firstOrNull() ?: ""
        val targetDir = resolveSafeFile(reqPath) ?: return forbiddenResponse("Path forbidden")
        if (!targetDir.exists() || !targetDir.isDirectory) {
            return newFixedLengthResponse(Response.Status.BAD_REQUEST, "application/json", "{\"error\":\"Target directory not found\"}")
        }

        // The web app sends one file per request as the raw body: no size limit and no temporary copies.
        val rawName = session.parameters["name"]?.firstOrNull()
        if (rawName != null && session.headers["content-type"]?.startsWith("multipart/") != true) {
            return receiveRawUpload(session, targetDir, rawName)
        }

        val filesMap = mutableMapOf<String, String>()
        session.parseBody(filesMap)

        var count = 0
        for ((paramName, tempFilePath) in filesMap) {
            if (paramName.startsWith("file") || paramName == "upload") {
                val originalFileName = session.parameters[paramName]?.firstOrNull() ?: "uploaded_${System.currentTimeMillis()}"
                val destFile = uploadDestination(targetDir, originalFileName)

                val tempFile = File(tempFilePath)
                if (tempFile.exists()) {
                    destFile.parentFile?.mkdirs()
                    moveToFreeName(tempFile, destFile)
                    count++
                }
            }
        }

        totalUploads += count
        onActivityEvent?.invoke("Uploaded $count file(s) to ${targetDir.name}")
        try {
            runBlocking {
                HrmApplication.actionLogRepository.logAction("UPLOAD", "Uploaded $count file(s)", targetDir.path)
            }
        } catch (_: Exception) {}

        val res = JSONObject().apply {
            put("success", true)
            put("uploadedCount", count)
        }
        return newFixedLengthResponse(Response.Status.OK, "application/json", res.toString())
    }

    /** [mayGoOn] is asked again and again, so an upload can be ended from the phone. */
    internal fun receiveRawUpload(session: IHTTPSession, targetDir: File, name: String, mayGoOn: () -> Boolean = { true }): Response {
        val length = session.headers["content-length"]?.toLongOrNull()
            ?: return jsonError(Response.Status.LENGTH_REQUIRED, "Missing file size").closing()
        if (length > targetDir.usableSpace) {
            return jsonError(INSUFFICIENT_STORAGE, "Not enough free space on the device").closing()
        }
        val wanted = uploadDestination(targetDir, name)
        val folder = wanted.parentFile ?: targetDir
        // Several uploads may create the same folder at once, so what counts is that it exists afterwards.
        if (!folder.mkdirs() && !folder.isDirectory) {
            return jsonError(Response.Status.CONFLICT, "The folder \"${folder.name}\" could not be created on the phone").closing()
        }

        // Write under a hidden name first, so an interrupted upload never looks like a finished file.
        val part = File.createTempFile(".upload-", ".part", folder)
        val saved = try {
            part.outputStream().use { out ->
                val buffer = ByteArray(256 * 1024)
                var left = length
                while (left > 0) {
                    val read = session.inputStream.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                    if (read < 0) throw java.io.EOFException("Upload was interrupted")
                    if (!mayGoOn()) throw java.io.IOException("Stopped on the phone")
                    out.write(buffer, 0, read)
                    left -= read
                }
            }
            moveToFreeName(part, wanted)
        } catch (e: Exception) {
            part.delete()
            return jsonError(Response.Status.INTERNAL_ERROR, e.message ?: "Upload failed").closing()
        }

        totalUploads++
        onActivityEvent?.invoke("Uploaded: ${saved.name}")
        uploadLog.add(saved, targetDir)
        val json = JSONObject().put("success", true).put("uploadedCount", 1).put("name", saved.name).put("path", saved.path)
        return newFixedLengthResponse(Response.Status.OK, "application/json", json.toString())
    }

    /** Where an upload goes. Folder uploads carry a relative path, which must stay inside targetDir. */
    private fun uploadDestination(targetDir: File, name: String): File {
        val wanted = File(targetDir, name.replace('\\', '/').trimStart('/')).canonicalFile
        return if (wanted.path.startsWith(targetDir.canonicalPath + File.separator)) wanted
        else File(targetDir, File(name).name.ifEmpty { "upload" }.let { if (it == "..") "upload" else it })
    }

    /** Moves source to wanted, or to "name (1).ext" and so on, so an existing file is never replaced. */
    private fun moveToFreeName(source: File, wanted: File): File = synchronized(moveLock) {
        val dest = wanted.freeName()
        if (!source.renameTo(dest)) {
            source.copyTo(dest)
            source.delete()
        }
        dest
    }

    private fun handleApiMkdir(session: IHTTPSession): Response {
        if (config.accessMode == AccessMode.READ_ONLY) {
            return forbiddenResponse("Server is in Read-Only mode")
        }

        val body = mutableMapOf<String, String>()
        var postData = ""
        try {
            session.parseBody(body)
            postData = body["postData"] ?: ""
        } catch (_: Exception) {}

        var targetPath = ""
        var parentPath = ""
        var folderName = ""

        try {
            if (postData.isNotEmpty()) {
                val json = JSONObject(postData)
                targetPath = json.optString("path", "")
                parentPath = json.optString("parent", "")
                folderName = json.optString("name", "").trim()
            }
        } catch (_: Exception) {}

        if (targetPath.isEmpty()) {
            targetPath = session.parameters["path"]?.firstOrNull() ?: ""
        }
        if (parentPath.isEmpty()) {
            parentPath = session.parameters["parent"]?.firstOrNull() ?: ""
        }
        if (folderName.isEmpty()) {
            folderName = session.parameters["name"]?.firstOrNull() ?: ""
        }

        val newFolder: File = when {
            folderName.isNotEmpty() && parentPath.isNotEmpty() -> {
                val parentDir = resolveSafeFile(parentPath) ?: return forbiddenResponse("Path forbidden")
                File(parentDir, File(folderName).name).canonicalFile
            }
            folderName.isNotEmpty() && targetPath.isNotEmpty() -> {
                val resolvedTarget = resolveSafeFile(targetPath) ?: return forbiddenResponse("Path forbidden")
                if (resolvedTarget.exists() && resolvedTarget.isDirectory && resolvedTarget.name != folderName) {
                    File(resolvedTarget, File(folderName).name).canonicalFile
                } else {
                    val p = resolvedTarget.parentFile?.takeIf { isInsideRoot(it) } ?: rootCanonicalDir
                    File(p, File(folderName).name).canonicalFile
                }
            }
            folderName.isNotEmpty() -> {
                File(rootCanonicalDir, File(folderName).name).canonicalFile
            }
            targetPath.isNotEmpty() -> {
                resolveSafeFile(targetPath)?.canonicalFile ?: return forbiddenResponse("Path forbidden")
            }
            else -> {
                return newFixedLengthResponse(Response.Status.BAD_REQUEST, "application/json", "{\"error\":\"Missing directory name or path\"}")
            }
        }

        if (!isInsideRoot(newFolder)) {
            return forbiddenResponse("Path forbidden")
        }
        if (newFolder.canonicalPath == rootCanonicalDir.canonicalPath) {
            return forbiddenResponse("Cannot recreate root shared directory")
        }

        val created = newFolder.mkdirs() || newFolder.isDirectory
        if (!created) return jsonError(Response.Status.CONFLICT, "The folder \"${newFolder.name}\" could not be created")
        onActivityEvent?.invoke("Created folder: ${newFolder.name}")
        try {
            runBlocking {
                HrmApplication.actionLogRepository.logAction("MKDIR", "Created folder ${newFolder.name}", newFolder.path, created)
            }
        } catch (_: Exception) {}

        val res = JSONObject().apply {
            put("success", created)
            put("path", newFolder.absolutePath)
            put("name", newFolder.name)
        }
        return newFixedLengthResponse(Response.Status.OK, "application/json", res.toString())
    }

    private fun handleApiRename(session: IHTTPSession): Response {
        if (config.accessMode == AccessMode.READ_ONLY) {
            return forbiddenResponse("Server is in Read-Only mode")
        }

        val body = mutableMapOf<String, String>()
        var postData = ""
        try {
            session.parseBody(body)
            postData = body["postData"] ?: ""
        } catch (_: Exception) {}

        var sourcePath = ""
        var newName = ""
        var targetPath = ""

        try {
            if (postData.isNotEmpty()) {
                val json = JSONObject(postData)
                sourcePath = json.optString("path", "").ifEmpty { json.optString("from", "") }
                newName = json.optString("newName", "").trim()
                targetPath = json.optString("newPath", "").ifEmpty { json.optString("to", "") }
            }
        } catch (_: Exception) {}

        if (sourcePath.isEmpty()) {
            sourcePath = session.parameters["path"]?.firstOrNull() ?: session.parameters["from"]?.firstOrNull() ?: ""
        }
        if (newName.isEmpty()) {
            newName = session.parameters["newName"]?.firstOrNull() ?: ""
        }
        if (targetPath.isEmpty()) {
            targetPath = session.parameters["newPath"]?.firstOrNull() ?: session.parameters["to"]?.firstOrNull() ?: ""
        }

        val sourceFile = resolveSafeFile(sourcePath) ?: return forbiddenResponse("Path forbidden")
        if (!sourceFile.exists()) {
            return newFixedLengthResponse(Response.Status.NOT_FOUND, "application/json", "{\"error\":\"Source file not found\"}")
        }
        if (sourceFile.canonicalPath == rootCanonicalDir.canonicalPath) {
            return forbiddenResponse("Cannot rename root shared directory")
        }

        val destFile = if (newName.isNotEmpty()) {
            val cleanName = File(newName).name
            File(sourceFile.parentFile, cleanName).canonicalFile
        } else if (targetPath.isNotEmpty()) {
            resolveSafeFile(targetPath)?.canonicalFile ?: return forbiddenResponse("Destination path forbidden")
        } else {
            return newFixedLengthResponse(Response.Status.BAD_REQUEST, "application/json", "{\"error\":\"Missing new name or destination path\"}")
        }

        if (!isInsideRoot(destFile)) {
            return forbiddenResponse("Destination path forbidden")
        }
        if (destFile.canonicalPath == rootCanonicalDir.canonicalPath) {
            return forbiddenResponse("Cannot rename to root shared directory")
        }

        // Changing only upper/lower case can hit the same file on Android storage; that is fine.
        val sameFile = destFile.path.equals(sourceFile.path, ignoreCase = true)
        if (destFile.exists() && !sameFile) {
            return jsonError(Response.Status.CONFLICT, "\"${destFile.name}\" already exists")
        }

        val success = sourceFile.renameTo(destFile)
        onActivityEvent?.invoke("Renamed ${sourceFile.name} -> ${destFile.name}")
        try {
            runBlocking {
                HrmApplication.actionLogRepository.logAction("RENAME", "Renamed ${sourceFile.name} -> ${destFile.name}", destFile.path, success)
            }
        } catch (_: Exception) {}

        val res = JSONObject().apply {
            put("success", success)
            put("path", destFile.absolutePath)
            put("name", destFile.name)
        }
        return newFixedLengthResponse(Response.Status.OK, "application/json", res.toString())
    }

    private fun handleApiDelete(session: IHTTPSession): Response {
        if (config.accessMode == AccessMode.READ_ONLY) {
            return forbiddenResponse("Server is in Read-Only mode")
        }

        val targetPaths = mutableListOf<String>()
        session.parameters["path"]?.firstOrNull()?.let { targetPaths.add(it) }
        session.parameters["paths"]?.forEach { targetPaths.add(it) }

        val body = mutableMapOf<String, String>()
        try {
            session.parseBody(body)
            val postData = body["postData"] ?: ""
            if (postData.isNotEmpty()) {
                val json = JSONObject(postData)
                if (json.has("path")) {
                    val p = json.optString("path", "")
                    if (p.isNotEmpty() && !targetPaths.contains(p)) targetPaths.add(p)
                }
                if (json.has("paths")) {
                    val arr = json.getJSONArray("paths")
                    for (i in 0 until arr.length()) {
                        val p = arr.optString(i, "")
                        if (p.isNotEmpty() && !targetPaths.contains(p)) targetPaths.add(p)
                    }
                }
            }
        } catch (_: Exception) {}

        if (targetPaths.isEmpty()) {
            return newFixedLengthResponse(Response.Status.BAD_REQUEST, "application/json", "{\"error\":\"Missing path parameter\"}")
        }

        var deletedCount = 0
        var allSuccess = true

        for (reqPath in targetPaths) {
            val file = resolveSafeFile(reqPath) ?: return forbiddenResponse("Path forbidden")
            if (file.canonicalPath == rootCanonicalDir.canonicalPath) {
                return forbiddenResponse("Cannot delete root shared directory")
            }
            if (!file.exists()) {
                continue
            }
            val fileName = file.name
            val filePath = file.path
            val deleted = file.deleteRecursively()
            if (deleted) {
                deletedCount++
                onActivityEvent?.invoke("Deleted: $fileName")
                try {
                    runBlocking {
                        HrmApplication.actionLogRepository.logAction("DELETE", "Deleted $fileName", filePath, true)
                    }
                } catch (_: Exception) {}
            } else {
                allSuccess = false
                try {
                    runBlocking {
                        HrmApplication.actionLogRepository.logAction("DELETE", "Failed to delete $fileName", filePath, false)
                    }
                } catch (_: Exception) {}
            }
        }

        val res = JSONObject().apply {
            put("success", allSuccess && (deletedCount > 0 || targetPaths.all { resolveSafeFile(it)?.exists() == false }))
            put("deletedCount", deletedCount)
        }
        return newFixedLengthResponse(Response.Status.OK, "application/json", res.toString())
    }

    private fun handleApiClipboardGet(session: IHTTPSession): Response {
        val items = try {
            runBlocking { HrmApplication.clipboardRepository.getHistory() }
        } catch (_: Exception) { emptyList() }

        // Every open browser polls this, so do not resend a history that has not changed.
        val etag = "\"${items.size}-${items.map { it.id }.hashCode()}\""
        if (session.headers["if-none-match"] == etag) {
            return newFixedLengthResponse(Response.Status.NOT_MODIFIED, null, "").apply { addHeader("ETag", etag) }
        }

        val array = JSONArray()
        for (item in items) {
            val obj = JSONObject().apply {
                put("id", item.id)
                put("type", item.type.name)
                put("content", item.content)
                put("sizeBytes", item.sizeBytes)
                put("timestamp", item.timestamp)
                put("source", item.source)
                put("fileName", item.fileName)
                put("formattedSize", item.formattedSize)
                put("formattedDate", item.formattedDate)
                put("isLarge", item.isLarge)
                item.path?.let { path ->
                    put("fileUrl", "/api/shared?id=${item.id}")
                    put("isFolder", File(path).isDirectory)
                }
            }
            array.put(obj)
        }
        return newFixedLengthResponse(Response.Status.OK, "application/json", array.toString()).apply {
            addHeader("ETag", etag)
            addHeader("Cache-Control", "no-cache")
        }
    }

    private fun handleApiClipboardPost(session: IHTTPSession): Response {
        if (config.accessMode == AccessMode.READ_ONLY) {
            return forbiddenResponse("Server is in Read-Only mode").closing()
        }
        // Clips are held in memory on the device; larger files belong in an upload.
        val length = session.headers["content-length"]?.toLongOrNull() ?: 0L
        if (length > MAX_CLIP_REQUEST_BYTES) {
            return jsonError(Response.Status.PAYLOAD_TOO_LARGE, "Too large for the clipboard. Upload it as a file instead.").closing()
        }
        val body = mutableMapOf<String, String>()
        session.parseBody(body)
        val postData = body["postData"] ?: ""
        var content = ""
        var typeStr = "TEXT"
        var fileName: String? = null
        var sizeBytes = 0L

        try {
            if (postData.isNotEmpty()) {
                val json = JSONObject(postData)
                content = json.optString("content", "")
                typeStr = json.optString("type", "TEXT")
                fileName = if (json.has("fileName") && !json.isNull("fileName")) json.getString("fileName") else null
                sizeBytes = json.optLong("sizeBytes", content.toByteArray(Charsets.UTF_8).size.toLong())
            }
        } catch (_: Exception) {}

        if (content.isEmpty()) {
            content = session.parameters["content"]?.firstOrNull() ?: ""
            typeStr = session.parameters["type"]?.firstOrNull() ?: "TEXT"
            fileName = session.parameters["fileName"]?.firstOrNull()
            sizeBytes = content.toByteArray(Charsets.UTF_8).size.toLong()
        }

        if (content.isEmpty()) {
            return newFixedLengthResponse(Response.Status.BAD_REQUEST, "application/json", "{\"error\":\"Content cannot be empty\"}")
        }

        val type = try { ClipboardType.valueOf(typeStr) } catch (_: Exception) { ClipboardType.TEXT }
        val item = ClipboardItem(
            type = type,
            content = content,
            sizeBytes = if (sizeBytes > 0) sizeBytes else content.toByteArray(Charsets.UTF_8).size.toLong(),
            source = "web",
            fileName = fileName
        )

        try {
            runBlocking {
                HrmApplication.clipboardRepository.addItem(item)
                HrmApplication.actionLogRepository.logAction(
                    type = "CLIPBOARD_SYNC",
                    description = "Received ${type.name.lowercase()} from Web Browser",
                    details = if (type == ClipboardType.TEXT) content.take(60) else (fileName ?: "Media clip")
                )
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        context?.let { ctx ->
            Handler(Looper.getMainLooper()).post {
                try {
                    val message = if (item.type == ClipboardType.FILE) {
                        "Received ${item.fileName ?: "a file"}. Open Clipboard to save it."
                    } else {
                        val clip = if (item.type == ClipboardType.IMAGE) ClipMedia.imageClip(ctx, item, WEB_CLIP_LABEL)
                        else ClipData.newPlainText(WEB_CLIP_LABEL, item.content)
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        if (clip != null) cm?.setPrimaryClip(clip)
                        if (item.type == ClipboardType.IMAGE) "Image copied from web" else "Copied from web: ${item.content.take(30)}"
                    }
                    Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show()
                } catch (_: Exception) {}
            }
        }

        val res = JSONObject().apply {
            put("success", true)
            put("id", item.id)
            put("formattedSize", item.formattedSize)
        }
        return newFixedLengthResponse(Response.Status.OK, "application/json", res.toString())
    }

    private fun handleApiClipboardDelete(session: IHTTPSession): Response {
        if (config.accessMode == AccessMode.READ_ONLY) {
            return forbiddenResponse("Server is in Read-Only mode")
        }
        val id = session.parameters["id"]?.firstOrNull()
        val clearAll = session.parameters["all"]?.firstOrNull() == "true"

        val success = try {
            runBlocking {
                if (clearAll) {
                    HrmApplication.clipboardRepository.clearAll()
                } else if (!id.isNullOrEmpty()) {
                    HrmApplication.clipboardRepository.deleteItem(id)
                } else {
                    false
                }
            }
        } catch (_: Exception) { false }

        val res = JSONObject().put("success", success)
        return newFixedLengthResponse(Response.Status.OK, "application/json", res.toString())
    }

    private fun handleApiActivityGet(): Response {
        val logs = try {
            runBlocking { HrmApplication.actionLogRepository.getLogs() }
        } catch (_: Exception) { emptyList() }

        val array = JSONArray()
        for (l in logs) {
            val obj = JSONObject().apply {
                put("id", l.id)
                put("actionType", l.actionType)
                put("description", l.description)
                put("details", l.details)
                put("timestamp", l.timestamp)
                put("formattedDate", l.formattedDate)
                put("success", l.success)
            }
            array.put(obj)
        }
        return newFixedLengthResponse(Response.Status.OK, "application/json", array.toString())
    }

    // ==========================================
    // Quick Share Implementation (Mode A)
    // ==========================================
    private fun handleQuickShare(session: IHTTPSession): Response {
        val uri = session.uri
        val method = session.method

        if (uri == "/upload" && method == Method.POST) {
            if (config.accessMode == AccessMode.READ_ONLY) {
                return forbiddenResponse("Server is in Read-Only mode")
            }
            val filesMap = mutableMapOf<String, String>()
            session.parseBody(filesMap)
            val currentDir = session.parameters["dir"]?.firstOrNull() ?: ""
            val destDir = resolveSafeFile(currentDir) ?: rootCanonicalDir

            var count = 0
            for ((param, tmpPath) in filesMap) {
                val origName = session.parameters[param]?.firstOrNull() ?: "file_${System.currentTimeMillis()}"
                val safe = File(origName).name
                val dest = File(destDir, safe)
                val tmp = File(tmpPath)
                if (tmp.exists()) {
                    moveToFreeName(tmp, dest)
                    count++
                }
            }
            totalUploads += count
            val redirectUri = if (currentDir.isEmpty()) "/" else "/?dir=${URLEncoder.encode(currentDir, "UTF-8")}"
            val res = newFixedLengthResponse(Response.Status.REDIRECT, "text/html", "Redirecting...")
            res.addHeader("Location", redirectUri)
            return res
        }

        // Direct file download
        if (uri != "/" && uri.isNotEmpty()) {
            val file = resolveSafeFile(uri)
            if (file != null && file.exists() && file.isFile) {
                val inline = session.parameters.containsKey("view")
                if (!inline && session.headers["range"] == null) totalDownloads++
                return serveFile(session, file, inline)
            }
        }

        // Directory listing HTML
        val dirParam = session.parameters["dir"]?.firstOrNull() ?: ""
        val targetDir = resolveSafeFile(dirParam) ?: rootCanonicalDir
        if (!targetDir.exists() || !targetDir.isDirectory) {
            return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Directory not found")
        }

        return renderQuickShareHtml(targetDir)
    }

    private fun renderQuickShareHtml(dir: File): Response {
        val isRoot = dir.canonicalPath == rootCanonicalDir.canonicalPath
        val relPath = getRelativePath(dir)
        val files = FileFacts.list(dir).orEmpty().filter { !it.name.startsWith(".") }
        val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        val isFullAccess = config.accessMode == AccessMode.FULL_ACCESS

        val sb = StringBuilder()
        sb.append("""
            <!DOCTYPE html>
            <html lang="en">
            <head>
                <meta charset="UTF-8">
                <meta name="viewport" content="width=device-width, initial-scale=1.0">
                <title>HRM Quick Share - ${if (isRoot) "Shared files" else escapeHtml(dir.name)}</title>
                <style>
                    :root {
                        --bg: #121212; --surface: #1E1E1E; --border: #2C2C2E;
                        --primary: #90CAF9; --accent: #FF9E40; --text: #E0E0E0; --text-muted: #888;
                    }
                    @media (prefers-color-scheme: light) {
                        :root {
                            --bg: #F5F5F5; --surface: #FFFFFF; --border: #E0E0E0;
                            --primary: #1976D2; --accent: #FF6D00; --text: #212121; --text-muted: #666;
                        }
                    }
                    * { box-sizing: border-box; margin: 0; padding: 0; }
                    body { font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; background: var(--bg); color: var(--text); padding: 1.5rem; }
                    .container { max-width: 900px; margin: 0 auto; }
                    header { display: flex; justify-content: space-between; align-items: center; margin-bottom: 1.5rem; padding-bottom: 1rem; border-bottom: 1px solid var(--border); flex-wrap: wrap; gap: 0.5rem; }
                    h1 { font-size: 1.4rem; display: flex; align-items: center; gap: 0.5rem; }
                    .badge { font-size: 0.75rem; padding: 0.25rem 0.6rem; border-radius: 999px; font-weight: 600; }
                    .badge-readonly { background: rgba(33, 150, 243, 0.15); color: var(--primary); }
                    .badge-full { background: rgba(76, 175, 80, 0.15); color: #4CAF50; }
                    .breadcrumb { font-size: 0.9rem; color: var(--text-muted); margin-bottom: 1rem; }
                    .breadcrumb a { color: var(--primary); text-decoration: none; }
                    .card { background: var(--surface); border: 1px solid var(--border); border-radius: 12px; overflow: hidden; margin-bottom: 1.5rem; }
                    table { width: 100%; border-collapse: collapse; text-align: left; font-size: 0.9rem; }
                    th, td { padding: 0.75rem 1rem; border-bottom: 1px solid var(--border); }
                    th { background: rgba(0,0,0,0.05); font-weight: 600; color: var(--text-muted); }
                    tr:hover { background: rgba(255,255,255,0.03); }
                    a.file-link { color: var(--text); text-decoration: none; display: flex; align-items: center; gap: 0.5rem; }
                    a.file-link:hover { color: var(--primary); }
                    .btn-dl { background: var(--primary); color: #121212; padding: 0.35rem 0.75rem; border-radius: 6px; text-decoration: none; font-size: 0.8rem; font-weight: 600; }
                    .upload-card { background: var(--surface); border: 2px dashed var(--border); border-radius: 12px; padding: 1.5rem; text-align: center; margin-bottom: 1.5rem; }
                    .upload-card form { display: flex; justify-content: center; gap: 1rem; align-items: center; flex-wrap: wrap; margin-top: 1rem; }
                    input[type=file] { font-size: 0.85rem; }
                    input[type=submit] { background: var(--accent); color: #fff; border: none; padding: 0.5rem 1.2rem; border-radius: 6px; font-weight: 600; cursor: pointer; }
                    footer { text-align: center; font-size: 0.8rem; color: var(--text-muted); margin-top: 2rem; }
                </style>
            </head>
            <body>
                <div class="container">
                    <header>
                        <h1>📡 HRM Quick Share</h1>
                        <span class="badge ${if (isFullAccess) "badge-full" else "badge-readonly"}">
                            ${if (isFullAccess) "✏️ Full Access" else "🔒 Read-Only"}
                        </span>
                    </header>
                    <div class="breadcrumb">
                        📁 <a href="/">Root</a> ${if (relPath != "/") "/ ${escapeHtml(relPath.trimStart('/'))}" else ""}
                    </div>
        """.trimIndent())

        if (isFullAccess) {
            sb.append("""
                <div class="upload-card">
                    <h3>⬆️ Upload to this folder</h3>
                    <form action="/upload?dir=${URLEncoder.encode(relPath, "UTF-8")}" method="post" enctype="multipart/form-data">
                        <input type="file" name="file" multiple required />
                        <input type="submit" value="Upload Files" />
                    </form>
                </div>
            """.trimIndent())
        }

        sb.append("""
            <div class="card">
                <table>
                    <thead>
                        <tr>
                            <th>Name</th>
                            <th>Size</th>
                            <th>Modified</th>
                            <th>Action</th>
                        </tr>
                    </thead>
                    <tbody>
        """.trimIndent())

        if (!isRoot) {
            val parentFile = dir.parentFile?.takeIf { isInsideRoot(it) } ?: rootCanonicalDir
            val parentRel = getRelativePath(parentFile)
            val parentHref = if (parentRel == "/") "/" else "/?dir=${URLEncoder.encode(parentRel, "UTF-8")}"
            sb.append("""
                <tr>
                    <td colspan="4"><a class="file-link" href="$parentHref">📁 <strong>.. (Parent Directory)</strong></a></td>
                </tr>
            """.trimIndent())
        }

        for (facts in files) {
            val file = facts.file
            val fileRel = "${relPath.trimEnd('/')}/${file.name}"
            val isDir = facts.isDirectory
            val icon = if (isDir) "📁" else getFileEmoji(file.name)
            val sizeStr = if (isDir) "—" else formatFileSize(facts.size)
            val dateStr = dateFormat.format(Date(facts.modified))
            val href = if (isDir) "/?dir=${URLEncoder.encode(fileRel, "UTF-8")}" else "/${URLEncoder.encode(fileRel.trimStart('/'), "UTF-8")}"

            sb.append("""
                <tr>
                    <td><a class="file-link" href="$href${if (isDir) "" else "?view=1"}"${if (isDir) "" else " target=\"_blank\""}>$icon ${escapeHtml(file.name)}</a></td>
                    <td>$sizeStr</td>
                    <td>$dateStr</td>
                    <td><a class="btn-dl" href="$href" ${if (!isDir) "download" else ""}>${if (isDir) "Open" else "Download"}</a></td>
                </tr>
            """.trimIndent())
        }

        if (files.isEmpty()) {
            sb.append("""<tr><td colspan="4" style="text-align:center; color:var(--text-muted); padding:2rem;">Folder is empty</td></tr>""")
        }

        sb.append("""
                    </tbody>
                </table>
            </div>
            <footer>Powered by HRM File Manager for Android</footer>
        </div>
        </body>
        </html>
        """.trimIndent())

        return newFixedLengthResponse(Response.Status.OK, "text/html; charset=UTF-8", sb.toString())
    }

    private fun escapeHtml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    private fun servePinPage(error: String? = null, waitSeconds: Int = 0): Response {
        val message = if (waitSeconds > 0) "Too many wrong PINs. Try again in ${PinGuard.describeWait(waitSeconds)}." else error
        val html = """
            <!DOCTYPE html>
            <html>
            <head>
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <title>HRM File Manager - Enter PIN</title>
                <style>
                    body { font-family: sans-serif; background: #121212; color: #fff; display: flex; align-items: center; justify-content: center; height: 100vh; margin: 0; }
                    .box { background: #1E1E1E; padding: 2rem; border-radius: 12px; border: 1px solid #333; text-align: center; max-width: 320px; width: 100%; }
                    input[type=password] { width: 100%; box-sizing: border-box; padding: 0.8rem; margin: 1rem 0; font-size: 1.2rem; text-align: center; letter-spacing: 0.3rem; border: 1px solid #444; border-radius: 8px; background: #282828; color: #fff; }
                    button { width: 100%; padding: 0.8rem; background: #1976D2; color: #fff; border: none; border-radius: 8px; font-size: 1rem; font-weight: 600; cursor: pointer; }
                </style>
            </head>
            <body>
                <div class="box">
                    <h2>🔒 Protected Share</h2>
                    <p style="color:#aaa; font-size:0.85rem; margin-top:0.5rem;">Enter the PIN provided on the host device to continue</p>
                    ${if (message != null) "<p id=\"error\" style=\"color:#EF5350; font-size:0.85rem;\">$message</p>" else ""}
                    <form action="/auth" method="post">
                        <input type="password" name="pin" placeholder="••••" required autofocus maxlength="12" />
                        <button type="submit">Unlock Files</button>
                    </form>
                </div>
                ${if (waitSeconds > 0) waitScript(waitSeconds) else ""}
            </body>
            </html>
        """.trimIndent()
        val status = if (waitSeconds > 0) Response.Status.TOO_MANY_REQUESTS else Response.Status.OK
        return newFixedLengthResponse(status, "text/html; charset=UTF-8", html).apply {
            if (waitSeconds > 0) addHeader("Retry-After", waitSeconds.toString())
        }
    }

    /** Counts down on the PIN page and keeps the button off until the next try can work. */
    private fun waitScript(seconds: Int): String = """
        <script>
            const end = Date.now() + $seconds * 1000, button = document.querySelector('button'), error = document.getElementById('error');
            const tick = () => {
                const left = Math.ceil((end - Date.now()) / 1000);
                button.disabled = left > 0;
                error.textContent = left > 0
                    ? 'Too many wrong PINs. Try again in ' + (left < 60 ? left + ' s' : Math.ceil(left / 60) + ' min') + '.'
                    : 'You can try again now.';
                if (left > 0) setTimeout(tick, 500);
            };
            tick();
        </script>
    """.trimIndent()

    internal fun isInsideRoot(file: File): Boolean {
        return try {
            val rootPath = rootCanonicalDir.canonicalPath
            val filePath = file.canonicalPath
            filePath == rootPath || filePath.startsWith(if (rootPath == "/") "/" else rootPath + File.separator)
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Resolves a client path inside the shared root, or null if it escapes it.
     * NanoHTTPD has already URL-decoded the path. Decoding it again would turn "a+b" into "a b"
     * and act on the wrong file.
     */
    internal fun resolveSafeFile(rawPath: String?): File? {
        if (rawPath.isNullOrBlank() || rawPath == "/" || rawPath == ".") {
            return rootCanonicalDir
        }

        try {
            val directFile = File(rawPath).canonicalFile
            if (isInsideRoot(directFile)) {
                return directFile
            }
            if (directFile.isAbsolute && directFile.exists()) {
                return null
            }
        } catch (_: Exception) {}

        try {
            val cleanRel = rawPath.trimStart('/', '\\')
            val relativeFile = File(rootCanonicalDir, cleanRel).canonicalFile
            if (isInsideRoot(relativeFile)) {
                return relativeFile
            }
        } catch (_: Exception) {}

        return null
    }

    internal fun getRelativePath(file: File): String {
        return try {
            val canonical = file.canonicalFile
            if (canonical.canonicalPath == rootCanonicalDir.canonicalPath) {
                return "/"
            }
            val rel = canonical.relativeTo(rootCanonicalDir).path.replace('\\', '/').trimStart('/')
            if (rel.isEmpty() || rel == ".") "/" else "/$rel"
        } catch (_: Exception) {
            "/"
        }
    }

    private fun forbiddenResponse(msg: String): Response {
        val json = JSONObject().put("error", msg)
        return newFixedLengthResponse(Response.Status.FORBIDDEN, "application/json", json.toString())
    }

    internal fun getMimeType(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return try {
            MimeTypeMap.getSingleton()?.getMimeTypeFromExtension(ext)
        } catch (_: Throwable) {
            null
        } ?: when (ext) {
                "txt", "text", "log" -> "text/plain"
                "json" -> "application/json"
                "js" -> "application/javascript"
                "css" -> "text/css"
                "html", "htm" -> "text/html"
                "xml" -> "text/xml"
                "svg" -> "image/svg+xml"
                "png" -> "image/png"
                "jpg", "jpeg" -> "image/jpeg"
                "gif" -> "image/gif"
                "webp" -> "image/webp"
                "pdf" -> "application/pdf"
                "mp3" -> "audio/mpeg"
                "mp4" -> "video/mp4"
                "apk" -> "application/vnd.android.package-archive"
                "zip" -> "application/zip"
                "tar", "gz" -> "application/x-tar"
                else -> "application/octet-stream"
            }
    }

    private fun formatFileSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val exp = (Math.log(bytes.toDouble()) / Math.log(1024.0)).toInt()
        val pre = "KMGTPE"[exp - 1]
        return String.format(Locale.US, "%.1f %sB", bytes / Math.pow(1024.0, exp.toDouble()), pre)
    }

    private fun getFileEmoji(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "jpg", "jpeg", "png", "gif", "webp", "svg" -> "🖼️"
            "mp4", "mkv", "avi", "mov", "webm" -> "🎬"
            "mp3", "wav", "flac", "ogg", "m4a" -> "🎵"
            "pdf" -> "📕"
            "doc", "docx", "txt", "md" -> "📄"
            "zip", "rar", "7z", "tar", "gz" -> "📦"
            "apk" -> "📱"
            "html", "js", "css", "py", "kt", "json" -> "💻"
            else -> "📄"
        }
    }
}

