package com.hrm.filemanager.server

import fi.iki.elonen.NanoHTTPD
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream

class HrmHttpServerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var rootDir: File
    private lateinit var subDir: File
    private lateinit var sampleFile: File

    @Before
    fun setUp() {
        rootDir = tempFolder.newFolder("shared_root")
        subDir = File(rootDir, "Download").apply { mkdirs() }
        sampleFile = File(subDir, "test.txt").apply { writeText("Hello World!") }
    }

    @Test
    fun testDefaultPorts() {
        val quickConfig = ShareConfig(mode = ShareMode.QUICK_SHARE, rootPath = rootDir.absolutePath)
        assertEquals(2026, quickConfig.port)

        val webConfig = ShareConfig(mode = ShareMode.WEB_MANAGER, rootPath = rootDir.absolutePath)
        assertEquals(2027, webConfig.port)
    }

    @Test
    fun testResolveSafeFile_nullOrEmptyOrRoot() {
        val config = ShareConfig(rootPath = rootDir.absolutePath)
        val server = HrmHttpServer(config = config)

        assertEquals(rootDir.canonicalFile, server.resolveSafeFile(null))
        assertEquals(rootDir.canonicalFile, server.resolveSafeFile(""))
        assertEquals(rootDir.canonicalFile, server.resolveSafeFile("   "))
        assertEquals(rootDir.canonicalFile, server.resolveSafeFile("/"))
        assertEquals(rootDir.canonicalFile, server.resolveSafeFile("."))
    }

    @Test
    fun testResolveSafeFile_absoluteClientPath() {
        val config = ShareConfig(rootPath = rootDir.absolutePath)
        val server = HrmHttpServer(config = config)

        // Absolute path matching root
        assertEquals(rootDir.canonicalFile, server.resolveSafeFile(rootDir.absolutePath))

        // Absolute path to subfolder
        assertEquals(subDir.canonicalFile, server.resolveSafeFile(subDir.absolutePath))

        // Absolute path to file
        assertEquals(sampleFile.canonicalFile, server.resolveSafeFile(sampleFile.absolutePath))
    }

    @Test
    fun testResolveSafeFile_relativeClientPath() {
        val config = ShareConfig(rootPath = rootDir.absolutePath)
        val server = HrmHttpServer(config = config)

        // Starting with '/'
        assertEquals(subDir.canonicalFile, server.resolveSafeFile("/Download"))
        assertEquals(sampleFile.canonicalFile, server.resolveSafeFile("/Download/test.txt"))

        // Not starting with '/'
        assertEquals(subDir.canonicalFile, server.resolveSafeFile("Download"))
        assertEquals(sampleFile.canonicalFile, server.resolveSafeFile("Download/test.txt"))
    }

    @Test
    fun testResolveSafeFile_pathIsTakenLiterally() {
        val config = ShareConfig(rootPath = rootDir.absolutePath)
        val server = HrmHttpServer(config = config)

        val spaceDir = File(rootDir, "Space Dir").apply { mkdirs() }
        val spaceFile = File(spaceDir, "space file.txt").apply { writeText("space") }

        assertEquals(spaceFile.canonicalFile, server.resolveSafeFile("/Space Dir/space file.txt"))

        // NanoHTTPD has already decoded the path, so '+' and '%' here are part of the name.
        assertEquals("space+file.txt", server.resolveSafeFile("/Space Dir/space+file.txt")?.name)
        assertEquals("space%20file.txt", server.resolveSafeFile("/Space Dir/space%20file.txt")?.name)
    }

    @Test
    fun testResolveSafeFile_pathTraversalBlocked() {
        val config = ShareConfig(rootPath = rootDir.absolutePath)
        val server = HrmHttpServer(config = config)

        // Relative path traversal
        assertNull(server.resolveSafeFile("../secret.txt"))
        assertNull(server.resolveSafeFile("../../outside.txt"))

        // Absolute traversal outside root
        val escapedAbs = rootDir.parentFile?.absolutePath ?: "/"
        assertNull(server.resolveSafeFile(escapedAbs))

        val outsideFile = File(tempFolder.root, "outside.txt").apply { writeText("secret") }
        assertNull(server.resolveSafeFile(outsideFile.absolutePath))
    }

    @Test
    fun testGetRelativePath() {
        val config = ShareConfig(rootPath = rootDir.absolutePath)
        val server = HrmHttpServer(config = config)

        assertEquals("/", server.getRelativePath(rootDir))
        assertEquals("/Download", server.getRelativePath(subDir))
        assertEquals("/Download/test.txt", server.getRelativePath(sampleFile))
    }

    @Test
    fun testIsInsideRoot() {
        val config = ShareConfig(rootPath = rootDir.absolutePath)
        val server = HrmHttpServer(config = config)

        assertTrue(server.isInsideRoot(rootDir))
        assertTrue(server.isInsideRoot(subDir))
        assertTrue(server.isInsideRoot(sampleFile))

        val outside = File(tempFolder.root, "outside.txt")
        assertFalse(server.isInsideRoot(outside))
    }

    @Test
    fun testApiInfoAndListEndpoints() {
        val config = ShareConfig(
            mode = ShareMode.WEB_MANAGER,
            accessMode = AccessMode.FULL_ACCESS,
            rootPath = rootDir.absolutePath
        )
        val server = HrmHttpServer(config = config)

        // 1. Test /api/info
        val infoSession = MockSession("/api/info", NanoHTTPD.Method.GET)
        val infoResponse = server.serve(infoSession)
        assertEquals(NanoHTTPD.Response.Status.OK, infoResponse.status)
        assertEquals("application/json", infoResponse.mimeType)

        val infoJsonStr = readResponseData(infoResponse)
        val infoJson = JSONObject(infoJsonStr)

        assertEquals(rootDir.canonicalPath, File(infoJson.getString("rootPath")).canonicalPath)
        assertEquals(rootDir.canonicalPath, File(infoJson.getString("currentPath")).canonicalPath)
        assertNotNull(infoJson.getString("deviceName"))
        assertEquals("WEB_MANAGER", infoJson.getString("mode"))
        assertEquals("FULL_ACCESS", infoJson.getString("accessMode"))
        assertFalse(infoJson.getBoolean("isReadOnly"))
        assertFalse(infoJson.getBoolean("readOnly"))
        assertTrue(infoJson.getBoolean("canWrite"))
        assertTrue(infoJson.has("storage"))
        val storage = infoJson.getJSONObject("storage")
        assertTrue(storage.has("total"))
        assertTrue(storage.has("free"))
        assertTrue(storage.has("used"))
        assertFalse(infoJson.getBoolean("pinRequired"))
        assertEquals(0, infoJson.getInt("totalDownloads"))
        assertEquals(0, infoJson.getInt("totalUploads"))

        // 2. Test /api/ls on root
        val lsRootSession = MockSession("/api/ls", NanoHTTPD.Method.GET)
        val lsRootRes = server.serve(lsRootSession)
        assertEquals(NanoHTTPD.Response.Status.OK, lsRootRes.status)
        val lsRootJson = JSONObject(readResponseData(lsRootRes))

        assertEquals(rootDir.canonicalPath, File(lsRootJson.getString("path")).canonicalPath)
        assertEquals(rootDir.canonicalPath, File(lsRootJson.getString("absolutePath")).canonicalPath)
        assertEquals("/", lsRootJson.getString("relativePath"))
        assertTrue(lsRootJson.isNull("parent"))
        assertTrue(lsRootJson.getBoolean("isRoot"))
        assertEquals("FULL_ACCESS", lsRootJson.getString("accessMode"))
        assertFalse(lsRootJson.getBoolean("isReadOnly"))
        assertFalse(lsRootJson.getBoolean("readOnly"))
        assertTrue(lsRootJson.getBoolean("canWrite"))

        val items = lsRootJson.getJSONArray("items")
        assertEquals(1, items.length())
        val item0 = items.getJSONObject(0)
        assertEquals("Download", item0.getString("name"))
        assertEquals(subDir.canonicalPath, File(item0.getString("path")).canonicalPath)
        assertEquals("/Download", item0.getString("relativePath"))
        assertTrue(item0.getBoolean("isDirectory"))
        assertEquals(1, item0.getInt("itemCount"))

        // 3. Test /api/ls on subfolder using absolute path!
        val lsSubSession = MockSession(
            uri = "/api/ls",
            method = NanoHTTPD.Method.GET,
            parameters = mapOf("path" to listOf(subDir.absolutePath))
        )
        val lsSubRes = server.serve(lsSubSession)
        assertEquals(NanoHTTPD.Response.Status.OK, lsSubRes.status)
        val lsSubJson = JSONObject(readResponseData(lsSubRes))

        assertEquals(subDir.canonicalPath, File(lsSubJson.getString("path")).canonicalPath)
        assertEquals("/Download", lsSubJson.getString("relativePath"))
        assertFalse(lsSubJson.getBoolean("isRoot"))
        assertFalse(lsSubJson.isNull("parent"))
        assertEquals(rootDir.canonicalPath, File(lsSubJson.getString("parent")).canonicalPath)

        val subItems = lsSubJson.getJSONArray("items")
        assertEquals(1, subItems.length())
        val fileItem = subItems.getJSONObject(0)
        assertEquals("test.txt", fileItem.getString("name"))
        assertEquals(sampleFile.canonicalPath, File(fileItem.getString("path")).canonicalPath)
        assertEquals("/Download/test.txt", fileItem.getString("relativePath"))
        assertFalse(fileItem.getBoolean("isDirectory"))
        assertEquals("txt", fileItem.getString("ext"))
        assertEquals("text/plain", fileItem.getString("mime"))
        assertEquals(12L, fileItem.getLong("size"))
    }

    @Test
    fun testWriteEndpoints_permissionAndSafety() {
        // Read-only server
        val roConfig = ShareConfig(
            mode = ShareMode.WEB_MANAGER,
            accessMode = AccessMode.READ_ONLY,
            rootPath = rootDir.absolutePath
        )
        val roServer = HrmHttpServer(config = roConfig)

        // Delete should be 403 Forbidden
        val delSession = MockSession("/api/delete", NanoHTTPD.Method.DELETE, mapOf("path" to listOf(sampleFile.absolutePath)))
        val delRes = roServer.serve(delSession)
        assertEquals(NanoHTTPD.Response.Status.FORBIDDEN, delRes.status)

        // Full-access server
        val faConfig = ShareConfig(
            mode = ShareMode.WEB_MANAGER,
            accessMode = AccessMode.FULL_ACCESS,
            rootPath = rootDir.absolutePath
        )
        val faServer = HrmHttpServer(config = faConfig)

        // Forbid deleting root directory
        val delRootSession = MockSession("/api/delete", NanoHTTPD.Method.DELETE, mapOf("path" to listOf(rootDir.absolutePath)))
        val delRootRes = faServer.serve(delRootSession)
        assertEquals(NanoHTTPD.Response.Status.FORBIDDEN, delRootRes.status)
        val delRootJson = JSONObject(readResponseData(delRootRes))
        assertTrue(delRootJson.getString("error").contains("Cannot delete root"))
        assertTrue("Root must not be deleted", rootDir.exists())

        // Successfully delete a subfile
        val delFileSession = MockSession("/api/delete", NanoHTTPD.Method.DELETE, mapOf("path" to listOf(sampleFile.absolutePath)))
        val delFileRes = faServer.serve(delFileSession)
        assertEquals(NanoHTTPD.Response.Status.OK, delFileRes.status)
        assertFalse("Sample file should be deleted", sampleFile.exists())

        // Mkdir endpoint with absolute path
        val mkdirSession = MockSession(
            uri = "/api/mkdir",
            method = NanoHTTPD.Method.POST,
            bodyMap = mapOf("postData" to "{\"path\":\"${rootDir.absolutePath}/NewFolder\"}")
        )
        val mkdirRes = faServer.serve(mkdirSession)
        assertEquals(NanoHTTPD.Response.Status.OK, mkdirRes.status)
        assertTrue(File(rootDir, "NewFolder").exists())

        // Rename endpoint
        val renameSession = MockSession(
            uri = "/api/rename",
            method = NanoHTTPD.Method.POST,
            bodyMap = mapOf("postData" to "{\"path\":\"${rootDir.absolutePath}/NewFolder\",\"newName\":\"RenamedFolder\"}")
        )
        val renameRes = faServer.serve(renameSession)
        assertEquals(NanoHTTPD.Response.Status.OK, renameRes.status)
        assertTrue(File(rootDir, "RenamedFolder").exists())
        assertFalse(File(rootDir, "NewFolder").exists())
    }

    private fun readResponseData(response: NanoHTTPD.Response): String {
        val stream = response.data ?: return ""
        return stream.bufferedReader().use { it.readText() }
    }

    private class MockSession(
        private val uri: String,
        private val method: NanoHTTPD.Method,
        private val parameters: Map<String, List<String>> = emptyMap(),
        private val headers: Map<String, String> = emptyMap(),
        private val bodyMap: Map<String, String> = emptyMap()
    ) : NanoHTTPD.IHTTPSession {
        override fun execute() {}
        override fun getCookies(): NanoHTTPD.CookieHandler = throw UnsupportedOperationException("Cookies not used in mock session")
        override fun getHeaders(): Map<String, String> = headers
        override fun getInputStream(): InputStream = ByteArrayInputStream(ByteArray(0))
        override fun getMethod(): NanoHTTPD.Method = method
        override fun getParms(): Map<String, String> = parameters.mapValues { it.value.firstOrNull() ?: "" }
        override fun getParameters(): Map<String, List<String>> = parameters
        override fun getQueryParameterString(): String = ""
        override fun getUri(): String = uri
        override fun parseBody(files: MutableMap<String, String>) {
            files.putAll(bodyMap)
        }
        override fun getRemoteHostName(): String = "127.0.0.1"
        override fun getRemoteIpAddress(): String = "127.0.0.1"
    }
}
