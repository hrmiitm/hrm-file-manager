package com.hrm.filemanager.remote

import android.content.Context
import android.os.Build
import com.hrm.filemanager.control.PhoneControl
import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoHTTPD.IHTTPSession
import fi.iki.elonen.NanoHTTPD.Method
import fi.iki.elonen.NanoHTTPD.Response
import fi.iki.elonen.NanoHTTPD.Response.Status
import org.json.JSONException
import org.json.JSONObject

/**
 * The web side of remote control, under /api/remote/. HrmHttpServer has already checked the PIN and
 * that the request comes from its own page. On top of that a browser needs the user's approval.
 */
class RemoteApi(private val context: Context) {

    fun handle(session: IHTTPSession): Response {
        val method = session.method
        return when (session.uri) {
            "/api/remote/state" -> if (method == Method.GET) state(session) else notAllowed()
            "/api/remote/pair" -> when (method) {
                Method.POST -> ask(session)
                Method.GET -> poll(session)
                else -> notAllowed()
            }
            "/api/remote/offer" -> if (method == Method.POST) offer(session) else notAllowed()
            else -> error(Status.NOT_FOUND, "Not Found")
        }
    }

    private fun state(session: IHTTPSession): Response = json(
        Status.OK,
        JSONObject()
            .put("on", RemoteService.engine() != null)
            .put("approved", browser(session) != null)
            .put("device", Build.MODEL)
            .put("input", PhoneControl.status(context).name)
    )

    private fun ask(session: IHTTPSession): Response {
        body(session)
        return when (val result = RemoteService.ask(session.remoteIpAddress, describe(session.headers["user-agent"].orEmpty()))) {
            is PairingGate.Result.Asked -> json(Status.OK, JSONObject().put("id", result.request.id).put("code", result.request.code))
            is PairingGate.Result.Refused ->
                error(Status.TOO_MANY_REQUESTS, result.message).apply { addHeader("Retry-After", result.waitSeconds.toString()) }
        }
    }

    private fun poll(session: IHTTPSession): Response {
        val (answer, request) = RemoteService.poll(session.parameters["id"]?.firstOrNull().orEmpty())
        val response = json(Status.OK, JSONObject().put("answer", answer.name))
        if (answer == PairingGate.Answer.ALLOWED && request != null) {
            val token = RemoteService.browsers(context).approve(request.name)
            response.addHeader("Set-Cookie", "$COOKIE=$token; Path=/api/remote; HttpOnly; SameSite=Strict; Max-Age=31536000")
        }
        return response
    }

    private fun offer(session: IHTTPSession): Response {
        val sdp = try {
            body(session)?.let { JSONObject(it).getString("sdp") }
        } catch (_: JSONException) {
            null
        } ?: return error(Status.BAD_REQUEST, "Bad request")
        val browser = browser(session) ?: return error(Status.FORBIDDEN, "This browser is not allowed yet")
        val engine = RemoteService.engine() ?: return error(Status.CONFLICT, "Remote control is off on the phone")
        return try {
            json(Status.OK, JSONObject().put("sdp", engine.connect(browser, sdp)))
        } catch (e: Exception) {
            error(Status.CONFLICT, e.message ?: "Could not connect")
        }
    }

    private fun browser(session: IHTTPSession): ApprovedBrowser? {
        val token = session.headers["cookie"].orEmpty().split(';').map { it.trim() }
            .find { it.startsWith("$COOKIE=") }?.substringAfter('=')
        return RemoteService.browsers(context).find(token)
    }

    /** Null when it is missing or far larger than anything the page sends. */
    private fun body(session: IHTTPSession): String? {
        val length = session.headers["content-length"]?.toLongOrNull() ?: return null
        if (length > MAX_BODY) return null
        val files = HashMap<String, String>()
        session.parseBody(files)
        return files["postData"]
    }

    private fun notAllowed() = error(Status.METHOD_NOT_ALLOWED, "Not allowed")

    private fun error(status: Response.IStatus, message: String) =
        json(status, JSONObject().put("error", message)).apply { addHeader("Connection", "close") }

    private fun json(status: Response.IStatus, content: JSONObject): Response =
        NanoHTTPD.newFixedLengthResponse(status, "application/json", content.toString()).apply {
            addHeader("Cache-Control", "no-store")
        }

    companion object {
        private const val COOKIE = "hrm_remote"
        private const val MAX_BODY = 256 * 1024L

        /** "Chrome on Linux": a short name the user recognises, made only of words from here. */
        fun describe(userAgent: String): String {
            val browser = when {
                "Edg/" in userAgent -> "Edge"
                "OPR/" in userAgent -> "Opera"
                "Firefox/" in userAgent -> "Firefox"
                "Chrome/" in userAgent -> "Chrome"
                "Safari/" in userAgent -> "Safari"
                else -> "A browser"
            }
            val system = when {
                "Android" in userAgent -> "Android"
                "iPhone" in userAgent || "iPad" in userAgent -> "iOS"
                "Windows" in userAgent -> "Windows"
                "CrOS" in userAgent -> "ChromeOS"
                "Mac OS" in userAgent -> "Mac"
                "Linux" in userAgent -> "Linux"
                else -> return browser
            }
            return "$browser on $system"
        }
    }
}
