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
import java.net.Socket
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

    private fun start(mode: ShareMode, pin: String? = null, access: AccessMode = AccessMode.FULL_ACCESS) {
        port = ServerSocket(0).use { it.localPort }
        server = HrmHttpServer(
            config = ShareConfig(mode, access, root.path, port, pin)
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
        assertEquals(401, listWithPin("0000").responseCode)
        assertEquals(200, listWithPin("4821").responseCode)
        assertEquals("a PIN in an address ends up in histories and logs", 401, open("GET", "/api/ls?pin=4821").responseCode)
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

    /** Raw request, because HttpURLConnection does not let us set Host or Origin. Returns all bytes received. */
    private fun raw(requestLine: String, host: String, origin: String? = null, body: String = ""): String =
        Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 700
            val head = listOfNotNull(
                "$requestLine HTTP/1.1", "Host: $host", origin?.let { "Origin: $it" },
                "Content-Type: text/plain", "Content-Length: ${body.toByteArray().size}"
            ).joinToString("\r\n")
            socket.getOutputStream().apply { write("$head\r\n\r\n$body".toByteArray()); flush() }
            val received = java.io.ByteArrayOutputStream()
            try {
                socket.getInputStream().copyTo(received)
            } catch (_: java.io.IOException) {
                // Keep-alive connections stay open, so stop at the timeout.
            }
            received.toString("UTF-8")
        }

    private fun status(response: String) = response.substringAfter("HTTP/1.1 ").take(3)

    @Test
    fun otherWebsitesCannotReadFiles() {
        start(ShareMode.WEB_MANAGER)
        File(root, "private.txt").writeText("x")
        val res = raw("GET /api/ls", "127.0.0.1:$port", origin = "https://evil.example")
        assertEquals("403", status(res))
        assertFalse(res.contains("private.txt"))
        // Not even a same-origin answer may invite other sites to read it.
        assertFalse(raw("GET /api/ls", "127.0.0.1:$port").contains("Access-Control-Allow-Origin", ignoreCase = true))
    }

    @Test
    fun otherWebsitesCannotDeleteFiles() {
        start(ShareMode.WEB_MANAGER)
        val f = File(root, "keep.txt").apply { writeText("x") }
        for (origin in listOf("https://evil.example", "null", "http://127.0.0.1:1")) {
            assertEquals("403", status(raw("POST /api/delete", "127.0.0.1:$port", origin, "{\"path\":\"${f.path}\"}")))
        }
        assertTrue(f.exists())
    }

    @Test
    fun rejectedBodyIsNotRunAsAnotherRequest() {
        start(ShareMode.WEB_MANAGER)
        val f = File(root, "keep.txt").apply { writeText("x") }
        val hidden = "DELETE /api/delete?path=${enc(f.path)} HTTP/1.1\r\nHost: 127.0.0.1:$port\r\n\r\n"
        raw("POST /api/upload", "127.0.0.1:$port", "https://evil.example", hidden)
        assertTrue("the body of a refused request was executed", f.exists())
    }

    @Test
    fun publicDomainPointedAtThePhoneIsRefused() {
        for (mode in ShareMode.entries) {
            start(mode)
            assertEquals("403", status(raw("GET /", "evil.example:$port")))
            assertEquals("403", status(raw("GET /", "evil.example:$port", origin = "http://evil.example:$port")))
            server?.stop()
        }
    }

    @Test
    fun ownPageAndLocalNamesStillWork() {
        start(ShareMode.WEB_MANAGER)
        val f = File(root, "bye.txt").apply { writeText("x") }
        for (host in listOf("127.0.0.1", "192.168.1.20", "localhost", "[::1]", "my-phone", "phone.local", "phone.lan")) {
            assertEquals(host, "200", status(raw("GET /api/info", "$host:$port")))
            assertEquals(host, "200", status(raw("GET /api/info", "$host:$port", origin = "http://$host:$port")))
        }
        raw("POST /api/delete", "192.168.1.20:$port", "http://192.168.1.20:$port", "{\"path\":\"${f.path}\"}")
        assertFalse(f.exists())
    }

    private fun send(method: String, path: String, body: ByteArray, type: String = "application/octet-stream") =
        open(method, path).apply {
            doOutput = true
            setRequestProperty("Content-Type", type)
            outputStream.use { it.write(body) }
        }

    private fun json(path: String, body: JSONObject) = send("POST", path, body.toString().toByteArray(), "application/json")

    private fun waitForJob(start: HttpURLConnection): JSONObject {
        val id = JSONObject(start.text()).getString("job")
        repeat(200) {
            val status = JSONObject(open("GET", "/api/job?id=$id").text())
            if (status.getString("state") != "running") return status
            Thread.sleep(25)
        }
        throw AssertionError("job did not finish")
    }

    @Test
    fun rangesWorkForPreviewsAndDownloads() {
        start(ShareMode.WEB_MANAGER)
        val f = File(root, "clip.mp4").apply { writeText("0123456789") }
        for (api in listOf("preview", "download")) {
            fun get(range: String) = open("GET", "/api/$api?path=" + enc(f.path)).apply { setRequestProperty("Range", range) }
            assertEquals("2345", get("bytes=2-5").text())
            assertEquals("bytes 2-5/10", get("bytes=2-5").getHeaderField("Content-Range"))
            assertEquals("89", get("bytes=8-").text())
            assertEquals("789", get("bytes=-3").text())
            assertEquals("89", get("bytes=8-999").text())
            assertEquals(416, get("bytes=10-").responseCode)
            assertEquals(200, get("bytes=nonsense").responseCode)
        }
    }

    @Test
    fun jumpsStraightToTheEndOfAFileOver2Gb() {
        start(ShareMode.WEB_MANAGER)
        val size = 5L * 1024 * 1024 * 1024
        val f = File(root, "huge.mp4") // Sparse, so it takes no real space.
        java.io.RandomAccessFile(f, "rw").use { it.setLength(size); it.seek(size - 4); it.write("tail".toByteArray()) }
        val head = open("HEAD", "/api/preview?path=" + enc(f.path))
        assertEquals(200, head.responseCode)
        assertEquals(size.toString(), head.getHeaderField("Content-Length"))
        val tail = open("GET", "/api/preview?path=" + enc(f.path)).apply { setRequestProperty("Range", "bytes=${size - 4}-") }
        assertEquals("tail", tail.text())
    }

    @Test
    fun filesAreSentUncompressedWithOneLength() {
        start(ShareMode.WEB_MANAGER)
        val f = File(root, "a.txt").apply { writeText("hello ".repeat(1000)) }
        val res = open("GET", "/api/preview?path=" + enc(f.path)).apply { setRequestProperty("Accept-Encoding", "gzip") }
        assertEquals(null, res.contentEncoding)
        assertEquals(listOf("6000"), res.headerFields["Content-Length"])
    }

    @Test
    fun changedFileIsNotResumedFromTheOldPosition() {
        start(ShareMode.WEB_MANAGER)
        val f = File(root, "a.bin").apply { writeText("first") }
        val etag = open("GET", "/api/download?path=" + enc(f.path)).getHeaderField("ETag")
        f.writeText("second version")
        val res = open("GET", "/api/download?path=" + enc(f.path)).apply {
            setRequestProperty("Range", "bytes=3-")
            setRequestProperty("If-Range", etag)
        }
        assertEquals("second version", res.text())
    }

    @Test
    fun sharedWebPagesCannotRunScripts() {
        start(ShareMode.WEB_MANAGER)
        val f = File(root, "page.html").apply { writeText("<script>1</script>") }
        assertEquals("sandbox", open("GET", "/api/preview?path=" + enc(f.path)).getHeaderField("Content-Security-Policy"))
    }

    @Test
    fun rawUploadStoresTheFileAndNeverReplacesOne() {
        start(ShareMode.WEB_MANAGER)
        val data = ByteArray(700_000) { (it % 251).toByte() }
        val url = "/api/upload?path=%2F&name=" + enc("sub/फ़ोटो a+b.bin")
        assertEquals(200, send("POST", url, data).responseCode)
        assertEquals("फ़ोटो a+b (1).bin", JSONObject(send("POST", url, "new".toByteArray()).text()).getString("name"))
        assertTrue(data.contentEquals(File(root, "sub/फ़ोटो a+b.bin").readBytes()))
        assertEquals("new", File(root, "sub/फ़ोटो a+b (1).bin").readText())
    }

    @Test
    fun rawUploadCannotLeaveTheFolder() {
        start(ShareMode.WEB_MANAGER)
        send("POST", "/api/upload?path=%2F&name=" + enc("../../escaped.txt"), "x".toByteArray()).responseCode
        assertFalse(File(root.parentFile, "escaped.txt").exists())
        assertFalse(File(root.parentFile.parentFile, "escaped.txt").exists())
    }

    @Test
    fun interruptedUploadLeavesNothingBehind() {
        start(ShareMode.WEB_MANAGER)
        Socket("127.0.0.1", port).use {
            it.getOutputStream().write("POST /api/upload?path=%2F&name=cut.bin HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: 1000\r\n\r\nabc".toByteArray())
        }
        Thread.sleep(400)
        assertEquals(emptyList<String>(), root.list()!!.toList())
    }

    @Test
    fun renameNeverReplacesAnotherFile() {
        start(ShareMode.WEB_MANAGER)
        val a = File(root, "a.txt").apply { writeText("a") }
        val b = File(root, "b.txt").apply { writeText("b") }
        assertEquals(409, json("/api/rename", JSONObject().put("path", a.path).put("newName", "b.txt")).responseCode)
        assertEquals("b", b.readText())
        assertTrue(a.exists())
    }

    @Test
    fun readOnlyShareRefusesEveryChange() {
        start(ShareMode.WEB_MANAGER, access = AccessMode.READ_ONLY)
        val f = File(root, "a.txt").apply { writeText("a") }
        assertEquals(403, send("POST", "/api/upload?path=%2F&name=x", "x".toByteArray()).responseCode)
        assertEquals(403, json("/api/clipboard", JSONObject().put("content", "hi")).responseCode)
        assertEquals(403, open("DELETE", "/api/clipboard?all=true").responseCode)
        assertEquals(403, json("/api/compress", JSONObject().put("paths", JSONArray(listOf(f.path)))).responseCode)
        assertEquals(403, json("/api/extract", JSONObject().put("path", f.path)).responseCode)
        assertEquals(listOf("a.txt"), root.list()!!.toList())
    }

    @Test
    fun zipCanBeCreatedBrowsedPlayedAndExtracted() {
        start(ShareMode.WEB_MANAGER)
        val trip = File(root, "Trip/day 1").apply { mkdirs() }
        File(trip, "नोट.txt").writeText("hello ".repeat(5000))
        File(trip, "movie.mp4").writeText("0123456789")
        val made = waitForJob(json("/api/compress", JSONObject().put("paths", JSONArray(listOf(File(root, "Trip").path))).put("name", "My trip")))
        assertEquals("done", made.getString("state"))
        val zip = enc(File(root, "My trip.zip").path)

        val top = JSONObject(open("GET", "/api/archive?path=$zip").text()).getJSONArray("items")
        assertEquals("Trip", top.getJSONObject(0).getString("name"))
        val inner = JSONObject(open("GET", "/api/archive?path=$zip&folder=" + enc("Trip/day 1")).text()).getJSONArray("items")
        val byName = List(inner.length()) { inner.getJSONObject(it) }.associateBy { it.getString("name") }
        assertEquals(setOf("नोट.txt", "movie.mp4"), byName.keys)
        assertTrue("videos are stored uncompressed", byName["movie.mp4"]!!.getBoolean("stored"))
        assertFalse(byName["नोट.txt"]!!.getBoolean("stored"))

        for ((name, expected) in listOf("movie.mp4" to "456", "नोट.txt" to "o h")) {
            val part = open("GET", "/api/archive/file?path=$zip&entry=" + enc("Trip/day 1/$name")).apply { setRequestProperty("Range", "bytes=4-6") }
            assertEquals(206, part.responseCode)
            assertEquals(name, expected, part.text())
        }

        val one = waitForJob(json("/api/extract", JSONObject().put("path", File(root, "My trip.zip").path).put("entries", JSONArray(listOf("Trip/day 1/movie.mp4")))))
        assertEquals("done", one.getString("state"))
        assertEquals("0123456789", File(root, "movie.mp4").readText())
        waitForJob(json("/api/extract", JSONObject().put("path", File(root, "My trip.zip").path)))
        assertEquals("hello ".repeat(5000), File(root, "My trip/Trip/day 1/नोट.txt").readText())
    }

    private fun listWithPin(pin: String) = open("GET", "/api/ls").apply { setRequestProperty("X-PIN", pin) }

    private fun signIn(pin: String) = json("/api/auth", JSONObject().put("pin", pin))

    @Test
    fun guessingThePinIsStoppedButASignedInBrowserStaysIn() {
        start(ShareMode.WEB_MANAGER, pin = "4821")
        val cookie = signIn("4821").getHeaderField("Set-Cookie").substringBefore(";")
        fun listSignedIn() = open("GET", "/api/ls").apply { setRequestProperty("Cookie", cookie) }.responseCode

        // Every way of sending a PIN counts against the same limit.
        assertEquals(403, signIn("0001").responseCode)
        assertEquals(401, listWithPin("0002").responseCode)
        assertEquals(401, open("GET", "/api/ls").apply { setRequestProperty("Authorization", "Bearer 0003") }.responseCode)
        assertEquals(403, open("POST", "/api/auth?pin=0004").apply { doOutput = true; outputStream.close() }.responseCode)
        val fifth = open("POST", "/auth").apply { doOutput = true; outputStream.use { it.write("pin=0005".toByteArray()) } }
        assertEquals(429, fifth.responseCode)
        assertTrue(fifth.getHeaderField("Retry-After").toInt() in 25..30)

        val right = signIn("4821")
        assertEquals("even the right PIN has to wait", 429, right.responseCode)
        assertTrue(JSONObject(right.text()).getInt("retryAfter") in 25..30)
        assertEquals(429, listWithPin("4821").responseCode)
        assertEquals(200, listSignedIn())
        assertEquals("no PIN is not a guess", 401, open("GET", "/api/ls").responseCode)
    }

    @Test
    fun quickSharePinPageCannotBeWalkedAround() {
        start(ShareMode.QUICK_SHARE, pin = "4821")
        File(root, "private.txt").writeText("x")
        for (path in listOf("/", "/auth?dir=%2F", "/api/info?dir=%2F", "/api/auth?dir=%2F", "/private.txt")) {
            assertFalse(path, open("GET", path).text().contains("private.txt"))
        }
    }

    /** One page's event stream, read line by line. */
    private fun events(query: String = "") = open("GET", "/api/events$query").apply {
        setRequestProperty("Accept-Encoding", "gzip") // Browsers always offer it, and compressing would delay events.
        readTimeout = 5000
    }

    private fun java.io.BufferedReader.next(type: String): String {
        while (true) if ((readLine() ?: throw AssertionError("stream ended")) == "event: $type") return readLine().removePrefix("data: ")
    }

    private fun waitForListeners(count: Int) {
        repeat(100) { if (EventHub.listeners == count) return else Thread.sleep(20) }
        assertEquals(count, EventHub.listeners)
    }

    @Test
    fun newsArrivesAtOnceAndOtherRequestsStillWork() {
        start(ShareMode.WEB_MANAGER)
        val connection = events()
        assertEquals("text/event-stream", connection.contentType)
        assertEquals(null, connection.contentEncoding)
        val stream = connection.inputStream.bufferedReader()
        stream.next("hello")
        val sent = System.nanoTime()
        EventHub.publish("screenshot", JSONObject().put("name", "नोट\n1.png"))
        assertEquals("नोट\n1.png", JSONObject(stream.next("screenshot")).getString("name"))
        assertTrue((System.nanoTime() - sent) / 1_000_000 < 1000)
        assertEquals(200, open("GET", "/api/ls").responseCode)
    }

    @Test
    fun aPageThatComesBackGetsWhatItMissed() {
        start(ShareMode.WEB_MANAGER)
        val since = JSONObject(open("GET", "/api/events?poll=1").text()).getLong("last")
        EventHub.publish("screenshot", JSONObject().put("name", "missed.png"))
        assertTrue(events("?since=$since").inputStream.bufferedReader().next("screenshot").contains("missed.png"))
        val polled = JSONObject(open("GET", "/api/events?poll=1&since=$since").text())
        assertEquals("screenshot", polled.getJSONArray("events").getJSONObject(0).getString("type"))
        assertEquals(0, JSONObject(open("GET", "/api/events?poll=1&since=${polled.getLong("last")}").text()).getJSONArray("events").length())
    }

    @Test
    fun openStreamsAreLimitedAndEndWithTheShare() {
        start(ShareMode.WEB_MANAGER)
        val streams = List(EventHub.MAX_STREAMS_PER_CLIENT) { events().inputStream.bufferedReader() }
        assertEquals(503, events().responseCode)
        val others = List(EventHub.MAX_STREAMS - streams.size) { EventHub.open(null, "10.0.0.$it") }
        assertTrue(others.all { it != null })
        assertEquals(null, EventHub.open(null, "one too many"))
        assertEquals("ordinary requests still work", 200, open("GET", "/api/ls").responseCode)
        server?.stop()
        for (stream in streams) {
            try { while (stream.readLine() != null) Unit } catch (_: java.net.SocketTimeoutException) { throw AssertionError("still open") } catch (_: java.io.IOException) {}
        }
        waitForListeners(0)
    }

    @Test
    fun oneBrowserKeepsConnectionsForOtherRequests() {
        start(ShareMode.WEB_MANAGER)
        val pages = List(EventHub.MAX_STREAMS_PER_CLIENT) { events() }
        assertTrue(pages.all { it.responseCode == 200 })
        assertEquals(503, events().responseCode)
        assertEquals("the page asks instead", 200, open("GET", "/api/events?poll=1").responseCode)
        // Pages that are gone give their places back while the refused one keeps trying.
        pages.forEach { it.disconnect() }
        for (i in 1..20) if (events().responseCode == 200) return else Thread.sleep(100)
        throw AssertionError("still ${EventHub.listeners} streams")
    }

    @Test
    fun aRefusedFileIsNotRunAsAnotherRequest() {
        start(ShareMode.WEB_MANAGER)
        val kept = File(root, "kept.txt").apply { writeText("x") }
        val file = "DELETE /api/delete?path=%2Fkept.txt HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n"
        for (path in listOf("/api/upload?path=%2Fgone&name=a.bin", "/api/nothing", "/api/info")) {
            raw("POST $path", "127.0.0.1", body = file)
            assertTrue(path, kept.exists())
        }
    }

    @Test
    fun aStreamNeedsThePin() {
        start(ShareMode.WEB_MANAGER, pin = "4821")
        assertEquals(401, events().responseCode)
        assertEquals(0, EventHub.listeners)
    }

    @Test
    fun sentFilesAreFoundOnlyByTheirId() {
        start(ShareMode.WEB_MANAGER)
        val outside = temp.newFile("shot.png").apply { writeText("picture") }
        val id = OfferedFiles.offer(outside)
        assertEquals("picture", open("GET", "/api/shared?id=$id").text())
        assertEquals("picture", open("GET", "/api/shared?id=$id&thumb=1").text())
        assertTrue(open("GET", "/api/shared?id=$id&download=1").getHeaderField("Content-Disposition").startsWith("attachment"))
        assertEquals(404, open("GET", "/api/shared?id=" + enc(outside.path)).responseCode)
        server?.stop()
        assertEquals(null, OfferedFiles.find(id))
    }

    @Test
    fun folderUploadMergesAndKeepsEverything() {
        start(ShareMode.WEB_MANAGER)
        val old = File(root, "Trip/a.txt").apply { parentFile!!.mkdirs(); writeText("old") }
        // Several files of a new folder arrive at the same moment.
        val codes = (1..40).toList().parallelStream().map {
            send("POST", "/api/upload?path=%2F&name=" + enc("Trip/new/deep/$it.txt"), "$it".toByteArray()).responseCode
        }.toList()
        assertEquals(List(40) { 200 }, codes)
        assertEquals((1..40).map { "$it.txt" }.sorted(), File(root, "Trip/new/deep").list()!!.sorted())
        send("POST", "/api/upload?path=%2F&name=" + enc("Trip/a.txt"), "new".toByteArray()).responseCode
        assertEquals("old", old.readText())
        assertEquals("new", File(root, "Trip/a (1).txt").readText())

        assertEquals(200, json("/api/mkdir", JSONObject().put("path", "${root.path}/Trip/x/empty")).responseCode)
        assertTrue(File(root, "Trip/x/empty").isDirectory)
        // A file is in the way of a folder.
        assertEquals(409, send("POST", "/api/upload?path=%2F&name=" + enc("Trip/a.txt/b.txt"), "x".toByteArray()).responseCode)
        assertEquals(409, json("/api/mkdir", JSONObject().put("path", old.path)).responseCode)
    }
}
