package com.hrm.filemanager.server

import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.net.URLEncoder

/** Exercises the server over real HTTP, so NanoHTTPD's own parsing and decoding is covered too. */
class HrmHttpServerWireTest {

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var root: File
    private var server: HrmHttpServer? = null
    private var port = 0

    @Before
    fun setUp() {
        root = temp.newFolder("root").canonicalFile
    }

    @After
    fun tearDown() {
        server?.stop()
    }

    private fun start(mode: ShareMode, pin: String? = null) {
        port = ServerSocket(0).use { it.localPort }
        server = HrmHttpServer(
            config = ShareConfig(mode, AccessMode.FULL_ACCESS, root.path, port, pin)
        ).apply { start() }
    }

    private fun open(method: String, path: String): HttpURLConnection =
        (URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            instanceFollowRedirects = false
        }

    private fun HttpURLConnection.text(): String =
        (if (responseCode < 400) inputStream else errorStream).bufferedReader().readText()

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private fun upload(path: String, vararg files: Pair<String, String>): HttpURLConnection {
        val boundary = "----hrmtest"
        val body = files.joinToString("") { (name, content) ->
            "--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"$name\"\r\n" +
                "Content-Type: text/plain\r\n\r\n$content\r\n"
        } + "--$boundary--\r\n"
        return open("POST", path).apply {
            doOutput = true
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            outputStream.use { it.write(body.toByteArray()) }
        }
    }

    @Test
    fun downloadsFilesWhoseNamesContainPlusOrPercent() {
        start(ShareMode.WEB_MANAGER)
        for (name in listOf("a+b.txt", "100%25.txt", "50% off.txt", "plain name.txt")) {
            File(root, name).writeText("content of $name")
            val res = open("GET", "/api/download?path=" + enc(File(root, name).path))
            assertEquals(name, 200, res.responseCode)
            assertEquals("content of $name", res.text())
        }
    }

    @Test
    fun deletingAPlusNameNeverDeletesTheSpaceNamedSibling() {
        start(ShareMode.WEB_MANAGER)
        val plus = File(root, "a+b.txt").apply { writeText("plus") }
        val space = File(root, "a b.txt").apply { writeText("space") }
        open("DELETE", "/api/delete?path=" + enc(plus.path)).text()
        assertTrue("the other file must survive", space.exists())
        assertFalse(plus.exists())
    }

    @Test
    fun webUploadKeepsEveryFileName() {
        start(ShareMode.WEB_MANAGER)
        val res = upload("/api/upload?path=" + enc(root.path), "one.txt" to "1", "two.txt" to "2", "three.txt" to "3")
        assertEquals(3, JSONObject(res.text()).getInt("uploadedCount"))
        assertEquals(listOf("one.txt", "three.txt", "two.txt"), root.list()!!.sorted())
        assertEquals("2", File(root, "two.txt").readText())
    }

    @Test
    fun quickShareUploadKeepsEveryFileName() {
        start(ShareMode.QUICK_SHARE)
        upload("/upload?dir=%2F", "one.txt" to "1", "two.txt" to "2").responseCode
        assertEquals(listOf("one.txt", "two.txt"), root.list()!!.sorted())
    }

    @Test
    fun quickSharePinFormLeadsBackToTheListing() {
        start(ShareMode.QUICK_SHARE, pin = "4821")
        val res = open("POST", "/auth").apply {
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            outputStream.use { it.write("pin=4821".toByteArray()) }
        }
        assertTrue("expected a redirect, got ${res.responseCode}", res.responseCode in 301..303)
        assertEquals("/", res.getHeaderField("Location"))
        val cookie = res.getHeaderField("Set-Cookie").substringBefore(";")
        val listing = open("GET", "/").apply { setRequestProperty("Cookie", cookie) }.text()
        assertTrue(listing.contains("HRM Quick Share"))
    }

    @Test
    fun quickShareEscapesFileNames() {
        start(ShareMode.QUICK_SHARE)
        File(root, "<img src=x onerror=alert(1)>.txt").writeText("x")
        assertFalse(open("GET", "/").text().contains("<img src=x"))
    }

    @Test
    fun wrongPinIsRejected() {
        start(ShareMode.WEB_MANAGER, pin = "4821")
        assertEquals(401, open("GET", "/api/ls").responseCode)
        assertEquals(401, open("GET", "/api/ls?pin=0000").responseCode)
        assertEquals(200, open("GET", "/api/ls?pin=4821").responseCode)
    }

    @Test
    fun rangeRequestReturnsRequestedBytes() {
        start(ShareMode.WEB_MANAGER)
        val f = File(root, "clip.bin").apply { writeText("0123456789") }
        val res = open("GET", "/api/preview?path=" + enc(f.path)).apply { setRequestProperty("Range", "bytes=2-5") }
        assertEquals(206, res.responseCode)
        assertEquals("2345", res.text())
    }

    @Test
    fun zipOfSelectionContainsFiles() {
        start(ShareMode.WEB_MANAGER)
        val f = File(root, "z.txt").apply { writeText("zip me") }
        val res = open("GET", "/api/zip?paths=" + enc(JSONArray(listOf(f.path)).toString()))
        java.util.zip.ZipInputStream(res.inputStream).use { zis ->
            assertEquals("z.txt", zis.nextEntry.name)
            assertEquals("zip me", zis.readBytes().decodeToString())
        }
    }

    @Test
    fun nonEnglishFolderNamesSurvive() {
        start(ShareMode.WEB_MANAGER)
        val res = open("POST", "/api/mkdir").apply {
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            outputStream.use { it.write("{\"parent\":\"/\",\"name\":\"हिन्दी é\"}".toByteArray()) }
        }
        assertEquals("हिन्दी é", JSONObject(res.text()).getString("name"))
        assertTrue(File(root, "हिन्दी é").isDirectory)
        upload("/api/upload?path=%2F", "फ़ोटो.txt" to "नमस्ते").text()
        assertEquals("नमस्ते", File(root, "फ़ोटो.txt").readText())
    }

    @Test
    fun wrongPinOnQuickShareShowsThePinPageAgain() {
        start(ShareMode.QUICK_SHARE, pin = "4821")
        val res = open("POST", "/auth").apply {
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            outputStream.use { it.write("pin=1111".toByteArray()) }
        }
        assertTrue(res.text().contains("Wrong PIN"))
        assertEquals(null, res.getHeaderField("Set-Cookie"))
    }
}
