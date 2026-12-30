package com.hrm.filemanager.mcp

import com.hrm.filemanager.data.repository.RecycleBinManager
import com.hrm.filemanager.server.AccessMode
import com.hrm.filemanager.server.HrmHttpServer
import com.hrm.filemanager.server.ShareConfig
import com.hrm.filemanager.server.ShareMode
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList

/** A running server on 127.0.0.1 with a [FakePhone]; everything goes over real HTTP. */
abstract class McpTestBase {

    @get:Rule
    val temp = TemporaryFolder()

    protected lateinit var root: File
    protected lateinit var dir: File
    protected lateinit var access: AgentAccess
    protected lateinit var token: String
    protected val phone = FakePhone()
    protected val log = CopyOnWriteArrayList<Triple<String, String, Boolean>>()
    protected val questions = CopyOnWriteArrayList<String>()
    @Volatile protected var answer: (String) -> Boolean = { true }
    protected var now = 1_000_000L
    protected var port = 0
    private var server: HrmHttpServer? = null

    @Before
    fun setUp() {
        root = temp.newFolder("root").canonicalFile
        dir = temp.newFolder("private")
        access = newAccess()
        access.update { AgentSettings(seeScreen = true, controlPhone = true, files = FileAccess.CHANGE) }
        token = access.addAgent("Tester", viewOnly = false).token
        start()
    }

    protected fun newAccess() = AgentAccess(
        dir, phone, { questions += it; answer(it) }, RecycleBinManager(File(root, ".hrm_trash")), { now }
    ) { description, details, success -> log += Triple(description, details, success) }

    protected fun start(pin: String? = null, mode: AccessMode = AccessMode.FULL_ACCESS) {
        server?.stop()
        port = ServerSocket(0).use { it.localPort }
        server = HrmHttpServer(config = ShareConfig(ShareMode.WEB_MANAGER, mode, root.path, port, pin), agentAccess = access).apply { start() }
        access.start()
    }

    @After
    fun tearDown() {
        server?.stop()
    }

    protected fun open(method: String, path: String, headers: Map<String, String> = emptyMap(), body: ByteArray? = null): HttpURLConnection =
        (URL(if (path.startsWith("http")) path else "http://127.0.0.1:$port$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            headers.forEach { (name, value) -> setRequestProperty(name, value) }
            if (body != null) {
                doOutput = true
                setFixedLengthStreamingMode(body.size)
                outputStream.use { it.write(body) }
            }
        }

    protected fun HttpURLConnection.text(): String =
        ((if (responseCode < 400) inputStream else errorStream)?.bufferedReader()?.readText()).orEmpty()

    /** A request of the current revision, as its clients send it. */
    protected fun modern(
        method: String, params: JSONObject = JSONObject(), headers: Map<String, String?> = emptyMap(), id: Any = 1, with: String = token
    ): HttpURLConnection {
        val meta = params.optJSONObject("_meta") ?: JSONObject()
        if (!meta.has("io.modelcontextprotocol/protocolVersion")) meta.put("io.modelcontextprotocol/protocolVersion", "2026-07-28")
        if (!meta.has("io.modelcontextprotocol/clientCapabilities")) meta.put("io.modelcontextprotocol/clientCapabilities", JSONObject())
        params.put("_meta", meta)
        val all = linkedMapOf<String, String?>(
            "Authorization" to "Bearer $with", "Content-Type" to "application/json", "Accept" to "application/json, text/event-stream",
            "MCP-Protocol-Version" to "2026-07-28", "Mcp-Method" to method,
            "Mcp-Name" to params.optString("name").ifEmpty { null }
        ) + headers
        return open(
            "POST", "/mcp", all.filterValues { it != null }.mapValues { it.value!! },
            JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", method).put("params", params).toString().toByteArray()
        )
    }

    protected fun legacy(
        method: String, params: JSONObject? = JSONObject(), id: Any? = 1, version: String? = "2025-11-25", with: String = token
    ): HttpURLConnection {
        val headers = mutableMapOf("Authorization" to "Bearer $with", "Content-Type" to "application/json", "Accept" to "application/json, text/event-stream")
        if (version != null) headers["MCP-Protocol-Version"] = version
        val body = JSONObject().put("jsonrpc", "2.0").put("method", method).putOpt("params", params).putOpt("id", id)
        return open("POST", "/mcp", headers, body.toString().toByteArray())
    }

    protected fun toolParams(name: String, args: JSONObject): JSONObject = JSONObject().put("name", name).put("arguments", args)

    /** The final message of a reply, whether it came plain or as a stream. */
    protected fun HttpURLConnection.message(): JSONObject {
        val text = text()
        return if (contentType.startsWith("text/event-stream")) {
            JSONObject(text.lines().last { it.startsWith("data: ") }.removePrefix("data: "))
        } else JSONObject(text)
    }

    protected fun call(name: String, vararg args: Pair<String, Any>, with: String = token): JSONObject {
        val res = modern("tools/call", toolParams(name, JSONObject(args.toMap())), with = with)
        assertEquals(200, res.responseCode)
        return res.message().getJSONObject("result")
    }

    protected val JSONObject.body: String get() = getJSONArray("content").getJSONObject(0).getString("text")

    protected fun ok(name: String, vararg args: Pair<String, Any>, with: String = token): String =
        call(name, *args, with = with).also { assertFalse(it.body, it.getBoolean("isError")) }.body

    protected fun fails(name: String, vararg args: Pair<String, Any>, with: String = token): String =
        call(name, *args, with = with).also { assertTrue(it.body, it.getBoolean("isError")) }.body

    protected fun list(vararg items: Any) = JSONArray(items.toList())

    protected fun assertHas(text: String, vararg parts: String) =
        parts.forEach { assertTrue("\"$it\" is missing in:\n$text", text.contains(it)) }

    protected fun assertLacks(text: String, vararg parts: String) =
        parts.forEach { assertFalse("\"$it\" must not be in:\n$text", text.contains(it)) }
}
