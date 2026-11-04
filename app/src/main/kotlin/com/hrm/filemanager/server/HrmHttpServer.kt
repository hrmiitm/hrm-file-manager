package com.hrm.filemanager.server

import android.content.Context
import android.webkit.MimeTypeMap
import com.hrm.filemanager.HrmApplication
import com.hrm.filemanager.data.model.ClipboardItem
import com.hrm.filemanager.data.model.ClipboardType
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
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread

class HrmHttpServer(
    private val context: Context,
    val config: ShareConfig,
    private val onActivityEvent: ((String) -> Unit)? = null
) : NanoHTTPD("0.0.0.0", config.port) {

    private val sessionTokens = mutableSetOf<String>()
    private val rootCanonicalDir: File = File(config.rootPath).canonicalFile
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

    var totalDownloads = 0
        private set
    var totalUploads = 0
        private set

    init {
        // If PIN is enabled, generate an initial token requirement
    }

    override fun serve(session: IHTTPSession): Response {
        val uri = session.uri
        val method = session.method

        // Handle CORS preflight
        if (method == Method.OPTIONS) {
            val response = newFixedLengthResponse(Response.Status.OK, "text/plain", "")
            addCorsHeaders(response)
            return response
        }

        // Check authentication if PIN is set
        if (!config.pin.isNullOrEmpty() && uri != "/api/auth" && uri != "/auth" && !isTokenValid(session)) {
            if (uri.startsWith("/api/")) {
                val json = JSONObject().apply {
                    put("error", "Unauthorized")
                    put("pinRequired", true)
                }
                val res = newFixedLengthResponse(Response.Status.UNAUTHORIZED, "application/json", json.toString())
                addCorsHeaders(res)
                return res
            } else if (config.mode == ShareMode.QUICK_SHARE) {
                return servePinPage()
            }
        }

        try {
            val response = when {
                // PIN auth endpoint
                (uri == "/api/auth" || uri == "/auth") && method == Method.POST -> handleAuth(session)

                // Web Manager SPA Static Assets & API
                config.mode == ShareMode.WEB_MANAGER -> handleWebManager(session)

                // Quick Share Mode
                else -> handleQuickShare(session)
            }
            addCorsHeaders(response)
            return response
        } catch (e: Exception) {
            e.printStackTrace()
            val errJson = JSONObject().put("error", e.message ?: "Internal Server Error")
            val res = newFixedLengthResponse(Response.Status.INTERNAL_ERROR, "application/json", errJson.toString())
            addCorsHeaders(res)
            return res
        }
    }

    private fun addCorsHeaders(response: Response) {
        response.addHeader("Access-Control-Allow-Origin", "*")
        response.addHeader("Access-Control-Allow-Methods", "GET, POST, DELETE, PUT, OPTIONS")
        response.addHeader("Access-Control-Allow-Headers", "Origin, X-Requested-With, Content-Type, Accept, Authorization")
        response.addHeader("Access-Control-Max-Age", "86400")
    }

    private fun isTokenValid(session: IHTTPSession): Boolean {
        // Check Authorization header
        val authHeader = session.headers["authorization"] ?: session.headers["Authorization"]
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            val token = authHeader.substring(7).trim()
            if (sessionTokens.contains(token)) return true
        }

        // Check Cookie header
        val cookies = session.headers["cookie"] ?: session.headers["Cookie"]
        if (cookies != null) {
            for (cookie in cookies.split(";")) {
                val parts = cookie.trim().split("=")
                if (parts.size == 2 && parts[0].trim() == "hrm_token") {
                    if (sessionTokens.contains(parts[1].trim())) return true
                }
            }
        }
        return false
    }

    private fun handleAuth(session: IHTTPSession): Response {
        val body = mutableMapOf<String, String>()
        session.parseBody(body)
        val postData = body["postData"] ?: ""
        var pinProvided = ""

        try {
            if (postData.isNotEmpty()) {
                val json = JSONObject(postData)
                pinProvided = json.optString("pin", "")
            }
        } catch (_: Exception) {}

        if (pinProvided.isEmpty()) {
            val params = session.parameters
            pinProvided = params["pin"]?.firstOrNull() ?: ""
        }

        if (pinProvided == config.pin) {
            val token = UUID.randomUUID().toString()
            sessionTokens.add(token)
            val json = JSONObject().apply {
                put("success", true)
                put("token", token)
            }
            val res = newFixedLengthResponse(Response.Status.OK, "application/json", json.toString())
            res.addHeader("Set-Cookie", "hrm_token=$token; Path=/; HttpOnly; SameSite=Lax")
            return res
        } else {
            val json = JSONObject().apply {
                put("success", false)
                put("error", "Invalid PIN")
            }
            return newFixedLengthResponse(Response.Status.FORBIDDEN, "application/json", json.toString())
        }
    }

    private fun handleWebManager(session: IHTTPSession): Response {
        val uri = session.uri
        val method = session.method

        if (uri.startsWith("/api/")) {
            return when {
                uri == "/api/info" && method == Method.GET -> handleApiInfo()
                uri == "/api/ls" && method == Method.GET -> handleApiList(session)
                uri == "/api/download" && method == Method.GET -> handleApiDownload(session)
                uri == "/api/preview" && method == Method.GET -> handleApiPreview(session)
                uri == "/api/zip" && method == Method.GET -> handleApiZip(session)
                uri == "/api/upload" && method == Method.POST -> handleApiUpload(session)
                uri == "/api/mkdir" && method == Method.POST -> handleApiMkdir(session)
                uri == "/api/rename" && method == Method.POST -> handleApiRename(session)
                uri == "/api/delete" && (method == Method.DELETE || method == Method.POST) -> handleApiDelete(session)
                uri == "/api/clipboard" && method == Method.GET -> handleApiClipboardGet()
                uri == "/api/clipboard" && method == Method.POST -> handleApiClipboardPost(session)
                uri == "/api/clipboard" && method == Method.DELETE -> handleApiClipboardDelete(session)
                uri == "/api/activity" && method == Method.GET -> handleApiActivityGet()
                else -> newFixedLengthResponse(Response.Status.NOT_FOUND, "application/json", "{\"error\":\"Not Found\"}")
            }
        }

        // Serve Web App Static Assets from assets/webapp/
        var assetPath = if (uri == "/" || uri.isEmpty()) "index.html" else uri.removePrefix("/")
        return serveAsset("webapp/$assetPath")
    }

    private fun serveAsset(assetFilePath: String): Response {
        return try {
            val inputStream: InputStream = context.assets.open(assetFilePath)
            val mimeType = getMimeType(assetFilePath)
            newChunkedResponse(Response.Status.OK, mimeType, inputStream)
        } catch (e: Exception) {
            // If asset not found and not an API call, fallback to index.html (SPA routing)
            try {
                val inputStream: InputStream = context.assets.open("webapp/index.html")
                newChunkedResponse(Response.Status.OK, "text/html; charset=UTF-8", inputStream)
            } catch (fallbackEx: Exception) {
                newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Asset not found: $assetFilePath")
            }
        }
    }

    private fun handleApiInfo(): Response {
        val json = JSONObject().apply {
            put("appName", "HRM File Manager")
            put("version", "1.0.0")
            put("mode", config.mode.name)
            put("accessMode", config.accessMode.name)
            put("rootPath", config.rootPath)
            put("isReadOnly", config.accessMode == AccessMode.READ_ONLY)
            put("pinRequired", !config.pin.isNullOrEmpty())
            put("totalDownloads", totalDownloads)
            put("totalUploads", totalUploads)
        }
        return newFixedLengthResponse(Response.Status.OK, "application/json", json.toString())
    }

    private fun handleApiList(session: IHTTPSession): Response {
        val reqPath = session.parameters["path"]?.firstOrNull() ?: ""
        val targetFile = resolveSafeFile(reqPath) ?: return forbiddenResponse("Path traversal forbidden")

        if (!targetFile.exists()) {
            return newFixedLengthResponse(Response.Status.NOT_FOUND, "application/json", "{\"error\":\"Path not found\"}")
        }

        val items = JSONArray()
        if (targetFile.isDirectory) {
            val files = targetFile.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })) ?: emptyList()
            for (file in files) {
                val obj = JSONObject().apply {
                    put("name", file.name)
                    put("path", getRelativePath(file))
                    put("isDirectory", file.isDirectory)
                    put("size", if (file.isDirectory) 0L else file.length())
                    put("modified", file.lastModified())
                    put("mime", if (file.isDirectory) null else getMimeType(file.name))
                    put("ext", file.extension.lowercase())
                    if (file.isDirectory) {
                        put("itemCount", file.list()?.size ?: 0)
                    }
                }
                items.put(obj)
            }
        }

        val result = JSONObject().apply {
            put("path", getRelativePath(targetFile))
            put("absolutePath", targetFile.absolutePath)
            put("isRoot", targetFile == rootCanonicalDir)
            put("accessMode", config.accessMode.name)
            put("items", items)
        }
        return newFixedLengthResponse(Response.Status.OK, "application/json", result.toString())
    }

    private fun handleApiDownload(session: IHTTPSession): Response {
        val reqPath = session.parameters["path"]?.firstOrNull() ?: ""
        val file = resolveSafeFile(reqPath) ?: return forbiddenResponse("Path forbidden")
        if (!file.exists() || file.isDirectory) {
            return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "File not found")
        }

        totalDownloads++
        onActivityEvent?.invoke("Downloaded: ${file.name}")
        try {
            runBlocking {
                HrmApplication.actionLogRepository.logAction("DOWNLOAD", "Downloaded ${file.name}", file.path)
            }
        } catch (_: Exception) {}

        val mime = getMimeType(file.name)
        val response = newChunkedResponse(Response.Status.OK, mime, FileInputStream(file))
        response.addHeader("Content-Disposition", "attachment; filename=\"${file.name}\"")
        response.addHeader("Content-Length", file.length().toString())
        return response
    }

    private fun handleApiPreview(session: IHTTPSession): Response {
        val reqPath = session.parameters["path"]?.firstOrNull() ?: ""
        val file = resolveSafeFile(reqPath) ?: return forbiddenResponse("Path forbidden")
        if (!file.exists() || file.isDirectory) {
            return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "File not found")
        }

        val mime = getMimeType(file.name)
        val fileLength = file.length()
        val rangeHeader = session.headers["range"] ?: session.headers["Range"]

        if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
            // Support HTTP 206 Partial Content for video/audio seeking
            val rangeValue = rangeHeader.substring(6).trim()
            val parts = rangeValue.split("-")
            val start = parts[0].toLongOrNull() ?: 0L
            val end = if (parts.size > 1 && parts[1].isNotEmpty()) parts[1].toLongOrNull() ?: (fileLength - 1) else (fileLength - 1)
            val rangeLen = end - start + 1

            val fis = FileInputStream(file)
            fis.skip(start)

            val response = newFixedLengthResponse(Response.Status.PARTIAL_CONTENT, mime, fis, rangeLen)
            response.addHeader("Content-Range", "bytes $start-$end/$fileLength")
            response.addHeader("Content-Length", rangeLen.toString())
            response.addHeader("Accept-Ranges", "bytes")
            return response
        }

        val response = newChunkedResponse(Response.Status.OK, mime, FileInputStream(file))
        response.addHeader("Content-Length", fileLength.toString())
        response.addHeader("Accept-Ranges", "bytes")
        return response
    }

    private fun handleApiZip(session: IHTTPSession): Response {
        val reqPath = session.parameters["path"]?.firstOrNull() ?: ""
        val dir = resolveSafeFile(reqPath) ?: return forbiddenResponse("Path forbidden")
        if (!dir.exists() || !dir.isDirectory) {
            return newFixedLengthResponse(Response.Status.BAD_REQUEST, "text/plain", "Path is not a directory")
        }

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
        response.addHeader("Content-Disposition", "attachment; filename=\"$zipName\"")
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
            return forbiddenResponse("Server is in Read-Only mode")
        }

        val reqPath = session.parameters["path"]?.firstOrNull() ?: ""
        val targetDir = resolveSafeFile(reqPath) ?: return forbiddenResponse("Path forbidden")
        if (!targetDir.exists() || !targetDir.isDirectory) {
            return newFixedLengthResponse(Response.Status.BAD_REQUEST, "application/json", "{\"error\":\"Target directory not found\"}")
        }

        val filesMap = mutableMapOf<String, String>()
        session.parseBody(filesMap)

        var count = 0
        for ((paramName, tempFilePath) in filesMap) {
            if (paramName.startsWith("file") || paramName == "upload") {
                val originalFileName = session.parameters[paramName]?.firstOrNull() ?: "uploaded_${System.currentTimeMillis()}"
                val safeName = File(originalFileName).name
                val destFile = File(targetDir, safeName)
                val tempFile = File(tempFilePath)
                if (tempFile.exists()) {
                    tempFile.copyTo(destFile, overwrite = true)
                    tempFile.delete()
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

    private fun handleApiMkdir(session: IHTTPSession): Response {
        if (config.accessMode == AccessMode.READ_ONLY) {
            return forbiddenResponse("Server is in Read-Only mode")
        }

        val body = mutableMapOf<String, String>()
        session.parseBody(body)
        val postData = body["postData"] ?: ""
        var targetPath = ""
        var folderName = ""

        try {
            val json = JSONObject(postData)
            targetPath = json.optString("path", "")
            folderName = json.optString("name", "").trim()
        } catch (_: Exception) {}

        if (folderName.isEmpty()) {
            folderName = session.parameters["name"]?.firstOrNull() ?: ""
            targetPath = session.parameters["path"]?.firstOrNull() ?: ""
        }

        val parentDir = resolveSafeFile(targetPath) ?: return forbiddenResponse("Path forbidden")
        val cleanName = File(folderName).name
        val newFolder = File(parentDir, cleanName)

        val created = newFolder.mkdirs()
        onActivityEvent?.invoke("Created folder: $cleanName")

        val res = JSONObject().put("success", created)
        return newFixedLengthResponse(Response.Status.OK, "application/json", res.toString())
    }

    private fun handleApiRename(session: IHTTPSession): Response {
        if (config.accessMode == AccessMode.READ_ONLY) {
            return forbiddenResponse("Server is in Read-Only mode")
        }

        val body = mutableMapOf<String, String>()
        session.parseBody(body)
        val postData = body["postData"] ?: ""
        var sourcePath = ""
        var newName = ""

        try {
            val json = JSONObject(postData)
            sourcePath = json.optString("path", "")
            newName = json.optString("newName", "").trim()
        } catch (_: Exception) {}

        val sourceFile = resolveSafeFile(sourcePath) ?: return forbiddenResponse("Path forbidden")
        val cleanName = File(newName).name
        val destFile = File(sourceFile.parentFile, cleanName)

        val success = sourceFile.renameTo(destFile)
        onActivityEvent?.invoke("Renamed ${sourceFile.name} -> $cleanName")

        val res = JSONObject().put("success", success)
        return newFixedLengthResponse(Response.Status.OK, "application/json", res.toString())
    }

    private fun handleApiDelete(session: IHTTPSession): Response {
        if (config.accessMode == AccessMode.READ_ONLY) {
            return forbiddenResponse("Server is in Read-Only mode")
        }

        val reqPath = session.parameters["path"]?.firstOrNull() ?: ""
        val file = resolveSafeFile(reqPath) ?: return forbiddenResponse("Path forbidden")
        if (file == rootCanonicalDir) {
            return forbiddenResponse("Cannot delete root shared directory")
        }

        val deleted = file.deleteRecursively()
        onActivityEvent?.invoke("Deleted: ${file.name}")
        try {
            runBlocking {
                HrmApplication.actionLogRepository.logAction("DELETE", "Deleted ${file.name}", file.path, deleted)
            }
        } catch (_: Exception) {}

        val res = JSONObject().put("success", deleted)
        return newFixedLengthResponse(Response.Status.OK, "application/json", res.toString())
    }

    private fun handleApiClipboardGet(): Response {
        val items = try {
            runBlocking { HrmApplication.clipboardRepository.getHistory() }
        } catch (_: Exception) { emptyList() }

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
            }
            array.put(obj)
        }
        return newFixedLengthResponse(Response.Status.OK, "application/json", array.toString())
    }

    private fun handleApiClipboardPost(session: IHTTPSession): Response {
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

        val res = JSONObject().apply {
            put("success", true)
            put("id", item.id)
            put("formattedSize", item.formattedSize)
        }
        return newFixedLengthResponse(Response.Status.OK, "application/json", res.toString())
    }

    private fun handleApiClipboardDelete(session: IHTTPSession): Response {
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
                    tmp.copyTo(dest, overwrite = true)
                    tmp.delete()
                    count++
                }
            }
            totalUploads += count
            val redirectUri = if (currentDir.isEmpty()) "/" else "/?dir=${URLDecoder.decode(currentDir, "UTF-8")}"
            val res = newFixedLengthResponse(Response.Status.REDIRECT, "text/html", "Redirecting...")
            res.addHeader("Location", redirectUri)
            return res
        }

        // Direct file download
        if (uri != "/" && uri.isNotEmpty()) {
            val file = resolveSafeFile(uri)
            if (file != null && file.exists() && file.isFile) {
                totalDownloads++
                val mime = getMimeType(file.name)
                val res = newChunkedResponse(Response.Status.OK, mime, FileInputStream(file))
                res.addHeader("Content-Disposition", "attachment; filename=\"${file.name}\"")
                return res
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
        val isRoot = dir == rootCanonicalDir
        val relPath = getRelativePath(dir)
        val files = dir.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })) ?: emptyList()
        val isFullAccess = config.accessMode == AccessMode.FULL_ACCESS

        val sb = StringBuilder()
        sb.append("""
            <!DOCTYPE html>
            <html lang="en">
            <head>
                <meta charset="UTF-8">
                <meta name="viewport" content="width=device-width, initial-scale=1.0">
                <title>HRM Quick Share - ${dir.name.ifEmpty { "Shared Folder" }}</title>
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
                        📁 <a href="/">Root</a> ${if (relPath.isNotEmpty()) "/ $relPath" else ""}
                    </div>
        """.trimIndent())

        if (isFullAccess) {
            sb.append("""
                <div class="upload-card">
                    <h3>⬆️ Upload to this folder</h3>
                    <form action="/upload?dir=${java.net.URLEncoder.encode(relPath, "UTF-8")}" method="post" enctype="multipart/form-data">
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
            val parentRel = getRelativePath(dir.parentFile ?: rootCanonicalDir)
            val parentHref = if (parentRel.isEmpty()) "/" else "/?dir=${java.net.URLEncoder.encode(parentRel, "UTF-8")}"
            sb.append("""
                <tr>
                    <td colspan="4"><a class="file-link" href="$parentHref">📁 <strong>.. (Parent Directory)</strong></a></td>
                </tr>
            """.trimIndent())
        }

        for (file in files) {
            val fileRel = getRelativePath(file)
            val isDir = file.isDirectory
            val icon = if (isDir) "📁" else getFileEmoji(file.name)
            val sizeStr = if (isDir) "—" else formatFileSize(file.length())
            val dateStr = dateFormat.format(Date(file.lastModified()))
            val href = if (isDir) "/?dir=${java.net.URLEncoder.encode(fileRel, "UTF-8")}" else "/${java.net.URLEncoder.encode(fileRel, "UTF-8")}"

            sb.append("""
                <tr>
                    <td><a class="file-link" href="$href">$icon ${file.name}</a></td>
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

    private fun servePinPage(): Response {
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
                    <form action="/auth" method="post">
                        <input type="password" name="pin" placeholder="••••" required autofocus maxlength="12" />
                        <button type="submit">Unlock Files</button>
                    </form>
                </div>
            </body>
            </html>
        """.trimIndent()
        return newFixedLengthResponse(Response.Status.OK, "text/html; charset=UTF-8", html)
    }

    private fun resolveSafeFile(relPath: String): File? {
        val cleanRel = relPath.removePrefix("/").replace("\\", "/")
        val resolved = File(rootCanonicalDir, cleanRel).canonicalFile
        return if (resolved.startsWith(rootCanonicalDir)) resolved else null
    }

    private fun getRelativePath(file: File): String {
        return try {
            file.canonicalFile.relativeTo(rootCanonicalDir).path.replace("\\", "/")
        } catch (_: Exception) {
            ""
        }
    }

    private fun forbiddenResponse(msg: String): Response {
        val json = JSONObject().put("error", msg)
        return newFixedLengthResponse(Response.Status.FORBIDDEN, "application/json", json.toString())
    }

    private fun getMimeType(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: when (ext) {
                "json" -> "application/json"
                "js" -> "application/javascript"
                "css" -> "text/css"
                "html", "htm" -> "text/html"
                "svg" -> "image/svg+xml"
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

