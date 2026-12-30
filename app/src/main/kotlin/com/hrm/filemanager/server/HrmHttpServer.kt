package com.hrm.filemanager.server

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.MimeTypeMap
import android.widget.Toast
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
    private val onActivityEvent: ((String) -> Unit)? = null
) : NanoHTTPD("0.0.0.0", config.port) {

    private val sessionTokens = mutableSetOf<String>()
    val rootCanonicalDir: File = File(config.rootPath).canonicalFile
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

    var totalDownloads = 0
        private set
    var totalUploads = 0
        private set

    companion object {
        /** Marks clips the server put on the device clipboard, so they are not captured a second time. */
        const val WEB_CLIP_LABEL = "HRM Web Clip"
    }

    override fun serve(session: IHTTPSession): Response {
        val uri = session.uri
        val method = session.method
        assumeUtf8Body(session)

        // Handle CORS preflight
        if (method == Method.OPTIONS) {
            val response = newFixedLengthResponse(Response.Status.OK, "text/plain", "")
            addCorsHeaders(response)
            return response
        }

        // Check authentication if PIN is set
        if (!config.pin.isNullOrEmpty() && uri != "/api/info" && uri != "/api/auth" && uri != "/auth" && !isTokenValid(session)) {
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

    /** NanoHTTPD decodes bodies as US-ASCII unless a charset is declared, which garbles non-English text. */
    private fun assumeUtf8Body(session: IHTTPSession) {
        val contentType = session.headers["content-type"] ?: return
        if (contentType.contains("charset", ignoreCase = true)) return
        (session.headers as? HashMap<String, String>)?.put("content-type", "$contentType; charset=UTF-8")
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
            if (sessionTokens.contains(token) || token == config.pin) return true
        }

        // Check X-PIN header
        val xPin = session.headers["x-pin"] ?: session.headers["X-PIN"]
        if (xPin != null && xPin == config.pin) return true

        // Check query param pin
        val pinParam = session.parameters["pin"]?.firstOrNull()
        if (pinParam != null && pinParam == config.pin) return true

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
            // The Quick Share PIN page is a plain HTML form, so send the browser on to the listing.
            val res = if (session.uri == "/auth") {
                newFixedLengthResponse(Response.Status.REDIRECT_SEE_OTHER, "text/html", "").apply {
                    addHeader("Location", "/")
                }
            } else {
                newFixedLengthResponse(Response.Status.OK, "application/json", json.toString())
            }
            res.addHeader("Set-Cookie", "hrm_token=$token; Path=/; HttpOnly; SameSite=Lax")
            return res
        } else if (session.uri == "/auth") {
            return servePinPage(error = "Wrong PIN. Please try again.")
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

    private fun handleApiInfo(): Response {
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
            put("version", "1.0.0")
            put("rootPath", rootCanonicalDir.absolutePath)
            put("currentPath", rootCanonicalDir.absolutePath)
            put("deviceName", deviceModel)
            put("mode", config.mode.name)
            put("accessMode", config.accessMode.name)
            put("isReadOnly", isRo)
            put("readOnly", isRo)
            put("canWrite", !isRo)
            put("storage", storageObj)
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

        val isTargetRoot = targetFile.canonicalPath == rootCanonicalDir.canonicalPath
        val parentPath = if (isTargetRoot) null else targetFile.parentFile?.takeIf { isInsideRoot(it) }?.absolutePath
        val isRo = config.accessMode == AccessMode.READ_ONLY

        val items = JSONArray()
        if (targetFile.isDirectory) {
            val files = targetFile.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })) ?: emptyList()
            for (file in files) {
                val isDir = file.isDirectory
                val obj = JSONObject().apply {
                    put("name", file.name)
                    put("path", file.absolutePath)
                    put("relativePath", getRelativePath(file))
                    put("isDirectory", isDir)
                    put("size", if (isDir) 0L else file.length())
                    put("modified", file.lastModified())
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
                val cleanRel = originalFileName.replace('\\', '/').trimStart('/')
                val destCandidate = File(targetDir, cleanRel).canonicalFile
                val destFile = if (isInsideRoot(destCandidate) && (destCandidate.canonicalPath.startsWith(targetDir.canonicalPath + File.separator) || destCandidate.parentFile?.canonicalPath == targetDir.canonicalPath)) {
                    destCandidate
                } else {
                    File(targetDir, File(originalFileName).name)
                }

                val tempFile = File(tempFilePath)
                if (tempFile.exists()) {
                    destFile.parentFile?.mkdirs()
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

        val created = if (newFolder.exists()) true else newFolder.mkdirs()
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

        context?.let { ctx ->
            Handler(Looper.getMainLooper()).post {
                try {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    val clip = ClipData.newPlainText(WEB_CLIP_LABEL, item.content)
                    cm?.setPrimaryClip(clip)
                    Toast.makeText(ctx, "Copied from Web: ${item.content.take(30)}...", Toast.LENGTH_SHORT).show()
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
            val redirectUri = if (currentDir.isEmpty()) "/" else "/?dir=${URLEncoder.encode(currentDir, "UTF-8")}"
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
        val isRoot = dir.canonicalPath == rootCanonicalDir.canonicalPath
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
                <title>HRM Quick Share - ${escapeHtml(dir.name.ifEmpty { "Shared Folder" })}</title>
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

        for (file in files) {
            val fileRel = getRelativePath(file)
            val isDir = file.isDirectory
            val icon = if (isDir) "📁" else getFileEmoji(file.name)
            val sizeStr = if (isDir) "—" else formatFileSize(file.length())
            val dateStr = dateFormat.format(Date(file.lastModified()))
            val href = if (isDir) "/?dir=${URLEncoder.encode(fileRel, "UTF-8")}" else "/${URLEncoder.encode(fileRel.trimStart('/'), "UTF-8")}"

            sb.append("""
                <tr>
                    <td><a class="file-link" href="$href">$icon ${escapeHtml(file.name)}</a></td>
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

    private fun servePinPage(error: String? = null): Response {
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
                    ${if (error != null) "<p style=\"color:#EF5350; font-size:0.85rem;\">$error</p>" else ""}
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

    private fun getMimeType(fileName: String): String {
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

