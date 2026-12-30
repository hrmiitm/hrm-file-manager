package com.hrm.filemanager.mcp

import com.hrm.filemanager.data.ZipTools
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class McpProtocolTest : McpTestBase() {

    private fun HttpURLConnection.errorCode() = message().getJSONObject("error").getInt("code")
    private fun screenCall() = toolParams("phone_screen", JSONObject())

    // ---- Revision 2026-07-28 ----

    @Test
    fun discoverTellsVersionsAndIdentity() {
        val result = modern("server/discover").message().getJSONObject("result")
        assertEquals("complete", result.getString("resultType"))
        assertEquals("2026-07-28", result.getJSONArray("supportedVersions").getString(0))
        assertTrue(result.getJSONObject("capabilities").has("tools"))
        assertEquals("private", result.getString("cacheScope"))
        assertEquals("hrm-phone", result.getJSONObject("_meta").getJSONObject("io.modelcontextprotocol/serverInfo").getString("name"))
        assertTrue("clients cut longer texts", result.getString("instructions").length < 4096)
    }

    @Test
    fun toolsAreCompleteAndShort() {
        val result = modern("tools/list").message().getJSONObject("result")
        val tools = result.getJSONArray("tools").objects()
        assertEquals(20, tools.size)
        assertEquals("the same order every time", tools.map { it.getString("name") },
            modern("tools/list").message().getJSONObject("result").getJSONArray("tools").objects().map { it.getString("name") })
        for (tool in tools) {
            assertTrue(tool.getString("name"), tool.getString("description").length in 20..500)
            assertEquals("object", tool.getJSONObject("inputSchema").getString("type"))
            assertTrue(tool.getJSONObject("annotations").has("readOnlyHint"))
        }
        val delete = tools.single { it.getString("name") == "files_delete" }.getJSONObject("annotations")
        assertTrue(delete.getBoolean("destructiveHint"))
        assertTrue(tools.single { it.getString("name") == "files_read" }.getJSONObject("annotations").getBoolean("readOnlyHint"))
    }

    @Test
    fun headersMustMatchTheBody() {
        for (headers in listOf(
            mapOf("Mcp-Name" to "files_delete"), mapOf("Mcp-Name" to null), mapOf("Mcp-Method" to "tools/list"),
            mapOf("Mcp-Method" to null), mapOf("MCP-Protocol-Version" to null), mapOf("MCP-Protocol-Version" to "2025-11-25")
        )) {
            val res = modern("tools/call", screenCall(), headers)
            assertEquals("$headers", 400, res.responseCode)
            assertEquals("$headers", -32020, res.errorCode())
        }
        val encoded = "=?base64?" + java.util.Base64.getEncoder().encodeToString("phone_screen".toByteArray()) + "?="
        assertEquals(200, modern("tools/call", screenCall(), mapOf("Mcp-Name" to encoded)).responseCode)
    }

    @Test
    fun unsupportedVersionListsTheSupportedOnes() {
        val meta = JSONObject().put("io.modelcontextprotocol/protocolVersion", "2099-01-01")
        val res = modern("tools/list", JSONObject().put("_meta", meta), mapOf("MCP-Protocol-Version" to "2099-01-01"))
        assertEquals(400, res.responseCode)
        val error = res.message().getJSONObject("error")
        assertEquals(-32022, error.getInt("code"))
        assertEquals("2099-01-01", error.getJSONObject("data").getString("requested"))
        assertTrue(error.getJSONObject("data").getJSONArray("supported").strings().contains("2026-07-28"))
    }

    @Test
    fun wrongRequestsGetTheRightErrors() {
        val unknown = modern("resources/list")
        assertEquals(404, unknown.responseCode)
        assertEquals(-32601, unknown.errorCode())
        assertEquals("removed in this revision", 404, modern("ping").responseCode)

        val tool = modern("tools/call", toolParams("nope", JSONObject()))
        assertEquals(400, tool.responseCode)
        assertEquals(-32602, tool.errorCode())

        val headers = mapOf("Authorization" to "Bearer $token")
        for ((body, code) in listOf("{nope" to -32700, "[]" to -32600, "{\"id\":1}" to -32600, "{\"jsonrpc\":\"2.0\",\"id\":null,\"method\":\"x\"}" to -32600, "[".repeat(50_000) to -32600)) {
            val res = open("POST", "/mcp", headers, body.toByteArray())
            assertEquals(body.take(50), 400, res.responseCode)
            assertEquals(body.take(50), code, res.errorCode())
        }
        assertEquals(413, open("POST", "/mcp", headers + ("Content-Length" to "99999999"), ByteArray(5_000_000)).let {
            try { it.responseCode } catch (_: java.io.IOException) { 413 } // Refused while still sending.
        })
        assertHas(fails("phone_tap", "reff" to "e1"), "Unknown argument \"reff\"", "ref")
        assertHas(fails("phone_scroll"), "Missing argument \"direction\"")
        assertHas(fails("phone_scroll", "direction" to "sideways"), "must be one of")
        assertHas(fails("files_read", "path" to 5), "must be of type string")
    }

    @Test
    fun subscriptionIsConfirmedAndEnded() {
        val res = modern("subscriptions/listen", JSONObject().put("notifications", JSONObject().put("toolsListChanged", true)), id = "sub")
        assertTrue(res.contentType.startsWith("text/event-stream"))
        val events = res.text().lines().filter { it.startsWith("data: ") }.map { JSONObject(it.removePrefix("data: ")) }
        assertEquals("notifications/subscriptions/acknowledged", events[0].getString("method"))
        assertEquals("sub", events[1].getString("id"))
        assertEquals("sub", events[1].getJSONObject("result").getJSONObject("_meta").getString("io.modelcontextprotocol/subscriptionId"))
    }

    // ---- Older revisions ----

    @Test
    fun olderClientsInitializeWithoutASession() {
        for ((asked, got) in listOf("2025-06-18" to "2025-06-18", "2025-11-25" to "2025-11-25", "1999-01-01" to "2025-11-25")) {
            val res = legacy("initialize", JSONObject().put("protocolVersion", asked).put("capabilities", JSONObject()), version = null)
            val result = res.message().getJSONObject("result")
            assertEquals(got, result.getString("protocolVersion"))
            assertEquals("hrm-phone", result.getJSONObject("serverInfo").getString("name"))
            assertNull(res.getHeaderField("Mcp-Session-Id"))
        }
        val initialized = legacy("notifications/initialized", id = null)
        assertEquals(202, initialized.responseCode)
        assertEquals("", initialized.text())
        assertEquals(0, legacy("ping").message().getJSONObject("result").length())
        assertEquals(20, legacy("tools/list", null, id = "x", version = "2025-06-18").message().getJSONObject("result").getJSONArray("tools").length())
        assertHas(legacy("tools/call", screenCall()).message().getJSONObject("result").body, "Anna")

        val unknown = legacy("resources/list")
        assertEquals("a 404 would mean that the session ended", 200, unknown.responseCode)
        assertEquals(-32601, unknown.errorCode())
        assertEquals("the version is unknown to this server", 400, legacy("tools/list", version = "2024-11-05").responseCode)
    }

    @Test
    fun onlyPostIsOffered() {
        for (method in listOf("GET", "DELETE")) {
            val res = open(method, "/mcp", mapOf("Authorization" to "Bearer $token"))
            assertEquals(405, res.responseCode)
            assertEquals("POST", res.getHeaderField("Allow"))
        }
    }

    // ---- Sign-in ----

    @Test
    fun wrongTokensAreRefusedAndLimited() {
        val none = open("POST", "/mcp", emptyMap(), "{}".toByteArray())
        assertEquals(401, none.responseCode)
        assertTrue(none.getHeaderField("WWW-Authenticate").startsWith("Bearer"))
        assertEquals("answered before looking for a sign-in service", 404, open("GET", "/.well-known/oauth-protected-resource/mcp").responseCode)

        repeat(AgentAccess.MAX_WRONG_TOKENS) { assertEquals(401, modern("tools/list", with = "wrong$it").responseCode) }
        assertEquals("locked out, even with the right token", 429, modern("tools/list").responseCode)
        now += AgentAccess.LOCK_OUT_MS + 1
        assertEquals(200, modern("tools/list").responseCode)
    }

    @Test
    fun pinAndTokenOpenOnlyTheirOwnDoor() {
        start(pin = "4821")
        assertEquals(401, modern("tools/list", with = "4821").responseCode)
        assertEquals(401, open("POST", "/mcp?pin=4821", mapOf("X-PIN" to "4821"), "{}".toByteArray()).responseCode)
        assertEquals(401, open("GET", "/api/ls", mapOf("Authorization" to "Bearer $token")).responseCode)
        assertEquals(200, open("GET", "/api/ls", mapOf("X-PIN" to "4821")).responseCode)
        assertEquals(200, modern("tools/list").responseCode)
    }

    @Test
    fun noSpellingOfThePathSkipsTheToken() {
        val body = """{"jsonrpc":"2.0","id":1,"method":"tools/list"}"""
        File(root, "marker.txt").createNewFile()
        for (pin in listOf(null, "4821")) {
            start(pin = pin)
            for (path in listOf(
                "/mcp", "/mcp/", "//mcp", "/MCP", "/%6dcp", "/mcp%2f", "/mcp%00", "/mcp;a=b", "/./mcp", "/x/../mcp", "/mcp?token=x", "/mcp/setup/../../mcp",
                "/mcp/file/../../mcp", "/mcp/../api/ls", "/mcp/%2e%2e/api/ls", "/mcp/file/..%2f..%2fapi/ls", "http://127.0.0.1:$port/mcp"
            )) for (method in listOf("POST", "GET")) Socket("127.0.0.1", port).use {
                it.getOutputStream().write("$method $path HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nConnection: close\r\nContent-Length: ${body.length}\r\n\r\n$body".toByteArray())
                val reply = it.getInputStream().bufferedReader().readText()
                assertFalse("$method $path: $reply", reply.contains("inputSchema") || reply.contains("marker"))
            }
        }
    }

    @Test
    fun otherWebsitesAreRefused() {
        val connection = Socket("127.0.0.1", port)
        connection.getOutputStream().write("POST /mcp HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nOrigin: http://evil.example\r\nAuthorization: Bearer $token\r\nContent-Length: 2\r\n\r\n{}".toByteArray())
        assertTrue(connection.getInputStream().bufferedReader().readLine().contains("403"))
        connection.close()
    }

    @Test
    fun everythingIsOffUntilTheUserStartsIt() {
        access.stop()
        assertEquals(403, modern("tools/list").responseCode)
        val again = newAccess()
        assertFalse("never on after a restart", again.isOn.value)
        assertTrue("but the settings stay", again.settings.value.controlPhone)
        assertFalse(File(dir, "agent_access.json").readText().contains(token))
        val fresh = AgentAccess(temp.newFolder(), phone, { true }) { _, _, _ -> }
        assertEquals(AgentSettings(), fresh.settings.value)
        assertFalse(fresh.settings.value.seeScreen)
    }

    @Test
    fun removedAgentLosesAccessAtOnce() {
        val other = access.addAgent("Other", viewOnly = false)
        assertNotEquals(token, other.token)
        assertEquals(200, modern("tools/list", with = other.token).responseCode)
        access.removeAgent(other.agent.id)
        assertEquals(401, modern("tools/list", with = other.token).responseCode)
        assertEquals(200, modern("tools/list").responseCode)
    }

    @Test
    fun switchesAndViewOnlyLimitTheTools() {
        fun names(with: String = token) = modern("tools/list", with = with).message().getJSONObject("result").getJSONArray("tools").objects().map { it.getString("name") }
        val viewer = access.addAgent("Viewer", viewOnly = true).token
        assertEquals(setOf("phone_screen", "phone_wait", "phone_apps", "files_list", "files_search", "files_info", "files_read", "files_download"), names(viewer).toSet())
        assertHas(fails("phone_tap", "ref" to "e1", with = viewer), "view-only")
        assertHas(fails("files_write", "path" to "a.txt", "content" to "x", with = viewer), "view-only")

        access.update { it.copy(files = FileAccess.OFF) }
        assertTrue(names().none { it.startsWith("files_") })
        assertHas(fails("files_list"), "switched off")
        access.update { it.copy(seeScreen = false) }
        assertFalse("control needs seeing", access.settings.value.controlPhone)
        assertEquals(emptyList<String>(), names())
        assertHas(fails("phone_screen"), "switched off")
        assertHas(modern("server/discover").message().getJSONObject("result").getString("instructions"), "Switched off by the user")
    }

    @Test
    fun setupPageShowsTheTokenOnlyWithTheCode() {
        val plain = open("GET", "/mcp/setup").text()
        assertHas(plain, "claude mcp add", "YOUR_TOKEN")
        val new = access.addAgent("Laptop", viewOnly = false)
        assertHas(open("GET", "/mcp/setup/${new.setupCode}").text(), new.token, "http://127.0.0.1:$port/mcp")
        assertLacks(open("GET", "/mcp/setup").text(), new.token)
        assertEquals(404, open("GET", "/mcp/setup/wrong").responseCode)
        access.endSetup()
        assertEquals(404, open("GET", "/mcp/setup/${new.setupCode}").responseCode)
        val later = access.addAgent("Later", viewOnly = false)
        now += AgentAccess.SETUP_MINUTES * 60_000L
        assertEquals(404, open("GET", "/mcp/setup/${later.setupCode}").responseCode)
    }

    // ---- Long, parallel, cancelled ----

    @Test
    fun slowCallIsStreamed() {
        val waiting = Executors.newSingleThreadExecutor().submit(Callable {
            modern("tools/call", toolParams("phone_wait", JSONObject().put("text", "Later").put("timeout_ms", 20_000))).let { it.contentType to it.message() }
        })
        Thread.sleep(1500)
        phone.show("com.example.chat") { phone.node(20, "TextView", 0, 0, 500, 100, text = "Later") }
        val (type, message) = waiting.get(5, TimeUnit.SECONDS)
        assertTrue(type.startsWith("text/event-stream"))
        assertHas(message.getJSONObject("result").body, "\"Later\" is there")
        assertEquals("complete", message.getJSONObject("result").getString("resultType"))
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 6000
        while (!condition()) {
            assertTrue(what, System.currentTimeMillis() < end)
            Thread.sleep(20)
        }
    }

    @Test
    fun closingTheConnectionCancels() {
        val body = JSONObject().put("jsonrpc", "2.0").put("id", 1).put("method", "tools/call").put(
            "params", toolParams("phone_wait", JSONObject().put("text", "Never").put("timeout_ms", 60_000)).put(
                "_meta", JSONObject().put("io.modelcontextprotocol/protocolVersion", "2026-07-28").put("io.modelcontextprotocol/clientCapabilities", JSONObject())
            )
        ).toString()
        Socket("127.0.0.1", port).use {
            it.getOutputStream().write(
                ("POST /mcp HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nAuthorization: Bearer $token\r\nAccept: application/json, text/event-stream\r\n" +
                    "MCP-Protocol-Version: 2026-07-28\r\nMcp-Method: tools/call\r\nMcp-Name: phone_wait\r\nContent-Length: ${body.length}\r\n\r\n$body").toByteArray()
            )
            assertTrue(it.getInputStream().bufferedReader().readLine().contains("200"))
        }
        waitUntil("the call has to end") { log.any { it.first.endsWith("(stopped)") } }
    }

    @Test
    fun olderClientsCancelWithANotification() {
        val waiting = Executors.newSingleThreadExecutor().submit(Callable {
            legacy("tools/call", toolParams("phone_wait", JSONObject().put("text", "Never").put("timeout_ms", 60_000)), id = 7).text()
        })
        Thread.sleep(1300)
        assertEquals(202, legacy("notifications/cancelled", JSONObject().put("requestId", 8), id = null).responseCode)
        assertFalse(waiting.isDone)
        assertEquals(202, legacy("notifications/cancelled", JSONObject().put("requestId", 7), id = null).responseCode)
        assertFalse("a cancelled request gets no answer", waiting.get(3, TimeUnit.SECONDS).contains("data:"))
        waitUntil("the call has to end") { log.any { it.first.endsWith("(stopped)") } }
    }

    @Test
    fun stopEndsRunningCallsAtOnce() {
        val waiting = Executors.newSingleThreadExecutor().submit(Callable { call("phone_wait", "text" to "Never", "timeout_ms" to 60_000) })
        Thread.sleep(500)
        access.stop()
        assertHas(waiting.get(2, TimeUnit.SECONDS).body, "stopped")
        assertEquals(403, modern("tools/list").responseCode)
    }

    @Test
    fun manyCallsAtOnceGetTheirOwnAnswers() {
        repeat(8) { File(root, "f$it.txt").writeText("content $it") }
        val pool = Executors.newFixedThreadPool(8)
        val results = (0 until 32).map { i ->
            pool.submit(Callable { modern("tools/call", toolParams("files_read", JSONObject().put("path", "f${i % 8}.txt")), id = i).message() })
        }
        results.forEachIndexed { i, result ->
            val message = result.get(10, TimeUnit.SECONDS)
            assertEquals(i, message.getInt("id"))
            assertHas(message.getJSONObject("result").body, "content ${i % 8}")
        }
        pool.shutdown()
    }

    @Test
    fun tooManyCallsAreSlowedDown() {
        val replies = (0 until 60).map { call("phone_apps", "query" to "Chat") }
        assertTrue(replies.any { it.getBoolean("isError") && it.body.contains("Too many calls") })
        assertFalse(replies.first().getBoolean("isError"))
        Thread.sleep(300)
        ok("phone_apps", "query" to "Chat")
    }

    @Test
    fun progressAndCancelWhileZipping() {
        val big = File(root, "big.bin")
        val random = java.util.Random(1)
        big.outputStream().use { out -> repeat(200) { out.write(ByteArray(1024 * 1024).also(random::nextBytes)) } }
        val params = toolParams("files_organize", JSONObject().put("action", "zip").put("paths", JSONArray(listOf("big.bin"))).put("to", "out.zip"))
        params.put("_meta", JSONObject().put("progressToken", "p1"))
        val res = modern("tools/call", params)
        val events = res.text().lines().filter { it.startsWith("data: ") }.map { JSONObject(it.removePrefix("data: ")) }
        val progress = events.dropLast(1).map { it.getJSONObject("params") }
        assertTrue("progress while it runs", progress.isNotEmpty() && progress.all { it.getString("progressToken") == "p1" })
        assertEquals("always growing", progress.map { it.getLong("progress") }.sorted().distinct(), progress.map { it.getLong("progress") })
        assertEquals(1, ZipTools.list(File(root, "out.zip"), "").size)

        val second = Executors.newSingleThreadExecutor().submit(Callable {
            legacy("tools/call", toolParams("files_organize", JSONObject().put("action", "zip").put("paths", JSONArray(listOf("big.bin"))).put("to", "second.zip")), id = "z").text()
        })
        Thread.sleep(400)
        legacy("notifications/cancelled", JSONObject().put("requestId", "z"), id = null).responseCode
        second.get(5, TimeUnit.SECONDS)
        waitUntil("nothing is left behind") { root.list()!!.toSet() == setOf("big.bin", "out.zip") }
    }
}
