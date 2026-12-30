package com.hrm.filemanager.mcp

import org.json.JSONArray
import org.json.JSONObject

/** Why the phone cannot be seen or controlled right now, in words for the agent and its user. */
class PhoneException(message: String) : Exception(message)

data class PhoneApp(val packageName: String, val label: String)

data class PhoneState(
    val locked: Boolean,
    val interactive: Boolean,
    val app: String,
    /** Counts screen changes, for [PhoneController.waitForChange]. */
    val changes: Int
)

data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val centerX get() = (left + right) / 2
    val centerY get() = (top + bottom) / 2
    val isEmpty get() = right <= left || bottom <= top
    fun contains(x: Int, y: Int) = x in left until right && y in top until bottom
    fun within(other: Box) =
        Box(maxOf(left, other.left), maxOf(top, other.top), minOf(right, other.right), minOf(bottom, other.bottom))
}

class PhoneNode(
    /** Stays the same while the node is on screen, even when it shows something else. */
    val id: Int,
    val parent: Int?,
    val className: String,
    val text: String,
    val description: String,
    val hint: String,
    /** Such as "50 percent" on a slider. */
    val state: String,
    val resource: String,
    val bounds: Box,
    private val flags: Set<String>
) {
    val isPassword get() = "password" in flags
    val isEditable get() = "edit" in flags
    val isScrollable get() = "scroll" in flags
    val isClickable get() = "click" in flags
    val isLongClickable get() = "longClick" in flags
    val isCheckable get() = "checkable" in flags
    val isChecked get() = "checked" in flags
    val isSelected get() = "selected" in flags
    val isFocused get() = "focused" in flags
    val isDisabled get() = "disabled" in flags
    val isReadable get() = isClickable || isEditable || text.isNotBlank() || description.isNotBlank()
    val isInteractive get() = isClickable || isLongClickable || isEditable || isScrollable || isCheckable
}

class PhoneWindow(
    val type: String,
    val title: String,
    val app: String,
    val inFront: Boolean,
    val bounds: Box,
    val nodes: List<PhoneNode>
)

/** What is on screen. Windows are listed front to back; coordinates are real pixels. */
class PhoneScreen(
    val app: String,
    val width: Int,
    val height: Int,
    val locked: Boolean,
    val changes: Int,
    val windows: List<PhoneWindow>
) {
    companion object {
        /** Reads the format described at IControlService.readScreen. */
        fun parse(json: JSONObject): PhoneScreen = PhoneScreen(
            app = json.optString("package"),
            width = json.getInt("width"),
            height = json.getInt("height"),
            locked = json.optBoolean("locked"),
            changes = json.optInt("changes"),
            windows = json.optJSONArray("windows").objects().map { w ->
                PhoneWindow(
                    type = w.optString("type"),
                    title = w.optString("title"),
                    app = w.optString("package"),
                    inFront = w.optBoolean("active") || w.optBoolean("focused"),
                    bounds = box(w.optJSONArray("bounds")),
                    nodes = w.optJSONArray("nodes").objects().map { n ->
                        PhoneNode(
                            id = n.getInt("id"),
                            parent = if (n.has("parent")) n.getInt("parent") else null,
                            className = n.optString("class"),
                            text = n.optString("text"),
                            description = n.optString("desc"),
                            hint = n.optString("hint"),
                            state = n.optString("state"),
                            resource = n.optString("res"),
                            bounds = box(n.optJSONArray("bounds")),
                            flags = n.optJSONArray("flags").strings().toSet()
                        )
                    }
                )
            }
        )

        private fun box(a: JSONArray?) =
            if (a == null || a.length() < 4) Box(0, 0, 0, 0) else Box(a.getInt(0), a.getInt(1), a.getInt(2), a.getInt(3))
    }
}

/** A JPEG picture of the screen and its size in pixels. */
class Screenshot(val jpeg: ByteArray, val width: Int, val height: Int)

enum class PhoneResult { OK, FAILED, STALE, UNSUPPORTED, TIMEOUT, NO_FOCUS }

enum class NodeAction { CLICK, LONG_CLICK, SET_TEXT, SCROLL_FORWARD, SCROLL_BACKWARD, FOCUS }

/**
 * Points are x, y pairs. DRAG holds the first point before it moves. PINCH has its centre and the
 * distance between the fingers at the start and at the end.
 */
enum class Gesture { TAP, DOUBLE_TAP, LONG_PRESS, SWIPE, DRAG, PINCH }

enum class PhoneKey { BACK, HOME, RECENTS, ENTER, TAB, DELETE, ESCAPE, UP, DOWN, LEFT, RIGHT, PAGE_UP, PAGE_DOWN }

/**
 * The phone as the agent tools see it. Every call blocks, uses real screen pixels, and throws
 * [PhoneException] when the phone cannot be reached at all.
 */
interface PhoneController {
    fun state(): PhoneState
    fun screen(): PhoneScreen
    fun screenshot(maxSide: Int): Screenshot
    fun wake()

    /** Acts on a node of the latest screens; STALE when it is gone or shows something else than it did there. */
    fun act(node: Int, action: NodeAction, text: String? = null): PhoneResult
    fun gesture(type: Gesture, points: FloatArray, durationMs: Int = 0): PhoneResult
    /** Types at the cursor of the focused field. */
    fun typeText(text: String): PhoneResult
    fun press(key: PhoneKey): PhoneResult
    fun openApp(packageName: String): PhoneResult
    fun openUrl(url: String): PhoneResult

    fun waitForChange(since: Int, timeoutMs: Int): PhoneResult
    fun waitForIdle(quietMs: Int, timeoutMs: Int): PhoneResult

    /** Ends running gestures and waits at once. */
    fun cancel()

    /** Lets go of the phone until the next call. */
    fun release()

    fun apps(): List<PhoneApp>
    fun clipboard(): String?
    fun setClipboard(text: String)
}

internal fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else List(length()) { getString(it) }
internal fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else List(length()) { getJSONObject(it) }
