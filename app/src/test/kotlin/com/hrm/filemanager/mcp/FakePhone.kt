package com.hrm.filemanager.mcp

import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArrayList

/** A phone with one simple app, in the format of IControlService.readScreen. */
class FakePhone : PhoneController {
    var locked = false
    var app = "com.example.chat"
    val nodes = CopyOnWriteArrayList<JSONObject>()
    val otherWindows = CopyOnWriteArrayList<JSONObject>()
    val done = CopyOnWriteArrayList<String>()
    var clip: String? = null
    var onAct: (node: Int, action: NodeAction, text: String?) -> PhoneResult = { _, _, _ -> PhoneResult.OK }

    /** What happens when an app is opened, or null for a link. */
    var onOpen: (packageName: String?) -> Unit = { app = it ?: "com.example.browser" }
    /** Text sent to the keyboard is lost while this is above zero. */
    @Volatile var lostTyping = 0
    /** The app ignores new values. */
    @Volatile var keepsValue = false
    @Volatile private var focused: Int? = null

    @Volatile private var changes = 0
    @Volatile private var cancelled = false
    private val monitor = Object()

    init {
        showChat()
    }

    fun showChat() = show("com.example.chat") {
        node(1, "RecyclerView", 0, 200, 1080, 2000, "scroll")
        node(2, "ViewGroup", 0, 200, 1080, 400, "click", "longClick", parent = 1)
        node(3, "TextView", 200, 220, 900, 280, text = "Anna", parent = 2)
        node(4, "TextView", 200, 300, 900, 380, text = "See you at 5", parent = 2)
        node(5, "ViewGroup", 0, 400, 1080, 600, "click", parent = 1)
        node(6, "TextView", 200, 420, 900, 480, text = "Ben", parent = 5)
        node(7, "EditText", 40, 2100, 900, 2200, "click", "edit", hint = "Message", res = "input")
        node(8, "ImageButton", 920, 2100, 1060, 2200, "click", desc = "Send")
        node(9, "Switch", 900, 100, 1060, 180, "click", "checkable", "checked", text = "Alerts")
    }

    fun show(app: String, build: () -> Unit) {
        this.app = app
        nodes.clear()
        build()
        changed()
    }

    fun node(
        id: Int, type: String, left: Int, top: Int, right: Int, bottom: Int, vararg flags: String,
        text: String = "", desc: String = "", hint: String = "", res: String = "", parent: Int? = null
    ) {
        nodes += nodeJson(id, type, left, top, right, bottom, *flags, text = text, desc = desc, hint = hint, res = res, parent = parent)
    }

    fun nodeJson(
        id: Int, type: String, left: Int, top: Int, right: Int, bottom: Int, vararg flags: String,
        text: String = "", desc: String = "", hint: String = "", res: String = "", parent: Int? = null
    ): JSONObject = JSONObject().put("id", id).put("class", type).put("text", text).put("desc", desc).put("hint", hint)
        .put("res", res).put("bounds", JSONArray(listOf(left, top, right, bottom))).put("flags", JSONArray(flags.toList())).putOpt("parent", parent)

    fun window(app: String, type: String, bounds: List<Int>, active: Boolean, nodes: List<JSONObject>): JSONObject =
        JSONObject().put("package", app).put("type", type).put("bounds", JSONArray(bounds)).put("active", active).put("nodes", JSONArray(nodes))

    fun changed() = synchronized(monitor) {
        changes++
        monitor.notifyAll()
    }

    override fun state() = PhoneState(locked, true, app, changes)

    override fun screen(): PhoneScreen {
        val windows = JSONArray(otherWindows.toList())
            .put(window(app, "app", listOf(0, 0, 1080, 2400), otherWindows.none { it.getBoolean("active") }, nodes.toList()).put("title", "Chats"))
        return PhoneScreen.parse(
            JSONObject().put("package", app).put("width", 1080).put("height", 2400).put("locked", locked)
                .put("changes", changes).put("windows", windows)
        )
    }

    var onScreenshot: () -> Unit = {}
    override fun screenshot(maxSide: Int) = Screenshot(byteArrayOf(1, 2, 3), 450, 1000).also { done += "screenshot"; onScreenshot() }
    override fun wake() = Unit

    override fun act(node: Int, action: NodeAction, text: String?): PhoneResult {
        done += "$action $node" + (text?.let { " $it" } ?: "")
        return onAct(node, action, text).also {
            if (it != PhoneResult.OK) return@also
            if (action == NodeAction.FOCUS) focused = node
            if (action == NodeAction.SET_TEXT && !keepsValue) nodes.first { n -> n.getInt("id") == node }.put("text", text)
            changed()
        }
    }

    override fun gesture(type: Gesture, points: FloatArray, durationMs: Int): PhoneResult {
        done += "$type ${points.joinToString(",") { it.toInt().toString() }}"
        changed()
        return PhoneResult.OK
    }

    override fun typeText(text: String): PhoneResult {
        done += "TYPE $text"
        if (lostTyping-- > 0) return PhoneResult.OK
        nodes.firstOrNull { it.getInt("id") == focused }?.let { it.put("text", it.getString("text") + text) }
        changed()
        return PhoneResult.OK
    }

    override fun press(key: PhoneKey): PhoneResult = PhoneResult.OK.also { done += "KEY $key"; changed() }
    override fun openApp(packageName: String): PhoneResult = PhoneResult.OK.also { done += "OPEN $packageName"; onOpen(packageName); changed() }
    override fun openUrl(url: String): PhoneResult = PhoneResult.OK.also { done += "URL $url"; onOpen(null); changed() }

    override fun waitForChange(since: Int, timeoutMs: Int): PhoneResult = synchronized(monitor) {
        cancelled = false
        val end = System.currentTimeMillis() + timeoutMs
        while (changes == since && !cancelled) {
            val left = end - System.currentTimeMillis()
            if (left <= 0) return PhoneResult.TIMEOUT
            monitor.wait(left)
        }
        if (cancelled) PhoneResult.TIMEOUT else PhoneResult.OK
    }

    override fun waitForIdle(quietMs: Int, timeoutMs: Int) = PhoneResult.OK

    override fun release() = Unit

    override fun cancel() = synchronized(monitor) {
        cancelled = true
        monitor.notifyAll()
    }

    override fun apps() = listOf(
        PhoneApp("com.example.chat", "Chat"), PhoneApp("com.example.mail", "Mail"), PhoneApp("com.example.mailer", "Mail Pro"),
        PhoneApp("com.mybank.app", "My Bank"), PhoneApp("com.android.settings", "Settings")
    )
    override fun clipboard() = clip
    override fun setClipboard(text: String) {
        clip = text
    }
}
