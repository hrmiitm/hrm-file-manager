package com.hrm.filemanager.mcp

import fi.iki.elonen.NanoHTTPD.IHTTPSession
import fi.iki.elonen.NanoHTTPD.Method
import fi.iki.elonen.NanoHTTPD.Response
import fi.iki.elonen.NanoHTTPD.newFixedLengthResponse

/** The commands that connect an agent. Shown on the phone and on a small web page for the computer. */
class SetupLines(val url: String, val token: String) {
    val claude = "claude mcp add -s user -t http phone $url --header \"Authorization: Bearer $token\""

    /** Codex can only add a token from an environment variable by command, so this goes into its settings file. */
    val codexConfig = """
        [mcp_servers.phone]
        url = "$url"
        http_headers = { "Authorization" = "Bearer $token" }
        tool_timeout_sec = 120
    """.trimIndent()

    val codex = "codex mcp remove phone; mkdir -p ~/.codex; printf '%s\\n' '' ${codexConfig.lines().joinToString(" ") { "'$it'" }} >> ~/.codex/config.toml"
}

/**
 * /mcp/setup shows the commands with a placeholder. /mcp/setup/CODE has the real token, while the phone still
 * shows the code of an agent that was just added.
 */
class SetupPage(private val access: AgentAccess) {

    companion object {
        const val PATH = "/mcp/setup"
        private const val PLACEHOLDER = "YOUR_TOKEN"
    }

    fun serve(session: IHTTPSession, address: String): Response {
        if (session.method != Method.GET && session.method != Method.HEAD) return page(Response.Status.METHOD_NOT_ALLOWED, "<p>Not allowed.</p>").apply { addHeader("Connection", "close") }
        val code = session.uri.removePrefix(PATH).trim('/')
        val token = if (code.isEmpty()) null else access.setupToken(code, address)
            ?: return page(Response.Status.NOT_FOUND, "<p>This code is wrong or has expired. Add the agent again on the phone.</p>")
        val lines = SetupLines("http://${session.headers["host"]}${McpEndpoint.PATH}", token ?: PLACEHOLDER)
        val intro = if (token != null) "Run one of these on this computer. This page works only for a few minutes."
        else "Add an agent on the phone (HRM File Manager, AI Agents). It then shows an address that fills in the token here."
        return page(
            Response.Status.OK,
            "<p>$intro</p>" + block("Claude Code", lines.claude) + block("Codex on Linux and Mac", lines.codex) +
                block("Codex elsewhere: add this to .codex/config.toml in your user folder", lines.codexConfig) +
                block("Any other agent: address and token", "${lines.url}\n${lines.token}") +
                "<p>The connection is not encrypted. Only use it on a network you trust.</p>"
        )
    }

    private fun block(title: String, text: String) = "<h2>${escape(title)}</h2><pre>${escape(text)}</pre>"

    private fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun page(status: Response.Status, body: String): Response = newFixedLengthResponse(
        status, "text/html; charset=UTF-8",
        """<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width">
<title>Connect an AI agent</title><style>:root{color-scheme:light dark}body{font:16px/1.5 system-ui,sans-serif;max-width:48rem;margin:2rem auto;padding:0 1rem}
pre{white-space:pre-wrap;overflow-wrap:anywhere;user-select:all;padding:1rem;border:1px solid #8888;border-radius:8px}h2{font-size:1rem}</style>
<h1>Connect an AI agent to this phone</h1>$body</html>"""
    ).apply {
        addHeader("Cache-Control", "no-store")
        addHeader("Referrer-Policy", "no-referrer")
        addHeader("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; frame-ancestors 'none'")
    }
}
