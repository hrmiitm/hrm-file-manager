package com.hrm.filemanager.mcp

import com.hrm.filemanager.server.AccessMode
import com.hrm.filemanager.server.HrmHttpServer
import fi.iki.elonen.NanoHTTPD.IHTTPSession
import fi.iki.elonen.NanoHTTPD.Method
import fi.iki.elonen.NanoHTTPD.Response
import fi.iki.elonen.NanoHTTPD.newFixedLengthResponse
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** Links that work once, for a few minutes, so files can go through curl instead of through the model. */
class TransferLinks(private val access: AgentAccess, private val server: HrmHttpServer) {

    companion object {
        const val PATH = "/mcp/file/"
        const val MINUTES = 10
    }

    /** For an upload, [file] is the folder and [name] the wanted name. */
    private class Link(val agentId: String, val file: File, val name: String, val isUpload: Boolean, val stops: Int) {
        val expires = System.nanoTime() + MINUTES * 60_000_000_000L
    }

    private val links = ConcurrentHashMap<String, Link>()

    fun create(agent: Agent, host: String, file: File, name: String, isUpload: Boolean): String {
        links.values.removeAll { it.expires < System.nanoTime() }
        if (links.size >= 100) throw ToolException("Too many open links. Use or wait out the ones you have.")
        val key = randomToken()
        links[key] = Link(agent.id, file, name, isUpload, access.stops)
        return "http://$host$PATH$key"
    }

    fun clear(agentId: String?) {
        links.values.removeAll { agentId == null || it.agentId == agentId }
    }

    /** False as soon as the user stops agents, removes this one or switches files off, also while a file is on its way. */
    private fun isAllowed(link: Link): Boolean {
        val files = access.settings.value.files
        return access.isOn.value && access.stops == link.stops && access.agents.value.any { it.id == link.agentId } &&
            (files == FileAccess.CHANGE || (files == FileAccess.READ && !link.isUpload))
    }

    fun serve(session: IHTTPSession): Response {
        val key = session.uri.removePrefix(PATH)
        val link = links[key]?.takeIf { it.expires > System.nanoTime() && access.isOn.value }
        val isRightMethod = if (link?.isUpload == true) session.method == Method.PUT || session.method == Method.POST
        else session.method == Method.GET
        // Only a real use spends the link; whoever removes it first may use it.
        if (link == null || !isRightMethod || !links.remove(key, link)) return refuse(Response.Status.NOT_FOUND, "This link does not exist, has expired or was already used")

        val files = access.settings.value.files
        return if (link.isUpload) {
            if (files != FileAccess.CHANGE || server.config.accessMode == AccessMode.READ_ONLY) return refuse(Response.Status.FORBIDDEN, "Changing files is switched off")
            server.receiveRawUpload(session, link.file, link.name) { isAllowed(link) }
        } else {
            if (files == FileAccess.OFF || !link.file.isFile) return refuse(Response.Status.NOT_FOUND, "File not found")
            server.serveFile(session, link.file, inline = false).apply {
                data = object : FilterInputStream(data) {
                    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                        if (!isAllowed(link)) throw IOException("Stopped on the phone")
                        return super.read(buffer, offset, length)
                    }
                }
                addHeader("Connection", "close") // Otherwise the computer waits for the rest of a stopped file.
            }
        }
    }

    private fun refuse(status: Response.Status, text: String): Response =
        newFixedLengthResponse(status, "text/plain", "$text\n").apply { addHeader("Connection", "close") }
}
