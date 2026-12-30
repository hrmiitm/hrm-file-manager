package com.hrm.filemanager.control

import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.JsonWriter
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import java.io.ByteArrayOutputStream

/** Describes the screen as JSON and acts on the nodes it described. */
class ScreenReader(private val service: HrmAccessibilityService) {

    /** What a node showed when it was read, to notice when a list has reused it for something else. */
    private class Seen(val node: AccessibilityNodeInfo) {
        val text = node.text?.toString()
        val description = node.contentDescription?.toString()
    }

    private val lock = Any()
    private var lastId = 0

    /** The nodes of the last few reads, newest last, and by id. Two infos of the same view are equal. */
    private val reads = ArrayDeque<Map<AccessibilityNodeInfo, Int>>()
    private val nodes = HashMap<Int, Seen>()

    fun read(state: Bundle): ByteArray {
        val seen = LinkedHashMap<AccessibilityNodeInfo, Int>(512)
        val screen = Rect(0, 0, state.getInt("width"), state.getInt("height"))
        val bytes = ByteArrayOutputStream(32 * 1024)
        JsonWriter(bytes.writer()).use { json ->
            json.beginObject()
            for (key in listOf("package", "activity")) state.getString(key)?.let { json.name(key).value(it) }
            for (key in listOf("width", "height", "rotation", "changes")) json.name(key).value(state.getInt(key))
            for (key in listOf("locked", "interactive")) json.name(key).value(state.getBoolean(key))
            json.name("windows").beginArray()
            val windows = service.windows
            if (windows.isEmpty()) {
                service.rootInActiveWindow?.let { writeWindow(json, null, it, seen, screen) }
            } else {
                for (window in windows) {
                    if (window.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue
                    val root = if (Build.VERSION.SDK_INT >= 33) window.getRoot(PREFETCH) else window.root
                    // An app that cannot be read is listed too, without a package, so that nobody takes it for absent.
                    if (root != null || window.type == AccessibilityWindowInfo.TYPE_APPLICATION) writeWindow(json, window, root, seen, screen)
                }
            }
            json.endArray()
            if (seen.size >= MAX_NODES) json.name("truncated").value(true)
            json.endObject()
        }
        synchronized(lock) {
            reads.addLast(seen)
            if (reads.size > KEPT_READS) reads.removeFirst()
            for ((node, id) in seen) nodes[id] = Seen(node)
            nodes.keys.retainAll(reads.flatMap { it.values }.toSet())
        }
        return bytes.toByteArray()
    }

    private fun idOf(node: AccessibilityNodeInfo): Int = synchronized(lock) {
        reads.asReversed().firstNotNullOfOrNull { it[node] } ?: ++lastId
    }

    private fun writeWindow(
        json: JsonWriter, window: AccessibilityWindowInfo?, root: AccessibilityNodeInfo?,
        seen: MutableMap<AccessibilityNodeInfo, Int>, screen: Rect
    ) {
        val bounds = Rect()
        json.beginObject()
        json.name("type").value(
            when (window?.type) {
                AccessibilityWindowInfo.TYPE_INPUT_METHOD -> "keyboard"
                AccessibilityWindowInfo.TYPE_SYSTEM -> "system"
                AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER -> "divider"
                else -> "app"
            }
        )
        window?.title?.let { json.name("title").value(it.toString()) }
        root?.packageName?.let { json.name("package").value(it.toString()) }
        if (window == null || window.isActive) json.name("active").value(true)
        if (window == null || window.isFocused) json.name("focused").value(true)
        if (window != null) window.getBoundsInScreen(bounds) else root?.getBoundsInScreen(bounds)
        writeBounds(json, bounds)
        json.name("nodes").beginArray()
        if (root != null) writeNode(json, root, 0, seen, screen, 0)
        json.endArray()
        json.endObject()
    }

    private fun writeNode(
        json: JsonWriter, node: AccessibilityNodeInfo, parent: Int,
        seen: MutableMap<AccessibilityNodeInfo, Int>, screen: Rect, depth: Int
    ) {
        if (seen.size >= MAX_NODES || depth > MAX_DEPTH || !node.isVisibleToUser || node in seen) return
        var nearest = parent
        val flags = flagsOf(node)
        val hint = node.hintText
        val text = node.text.takeIf { !node.isPassword && !node.isShowingHintText }
        val says = flags.isNotEmpty() || !text.isNullOrEmpty() || !node.contentDescription.isNullOrEmpty() || !hint.isNullOrEmpty()
        // Web pages report nodes far outside the screen as visible.
        val bounds = Rect().also { node.getBoundsInScreen(it) }
        // Plain containers say nothing; their children are attached to the nearest node that does.
        if (says && !bounds.isEmpty && Rect.intersects(bounds, screen)) {
            nearest = idOf(node)
            seen[node] = nearest
            json.beginObject()
            json.name("id").value(nearest)
            if (parent > 0) json.name("parent").value(parent)
            json.name("class").value(node.className?.toString()?.substringAfterLast('.') ?: "View")
            writeText(json, "text", text)
            writeText(json, "desc", node.contentDescription)
            writeText(json, "hint", hint)
            if (Build.VERSION.SDK_INT >= 30) writeText(json, "state", node.stateDescription)
            writeText(json, "res", node.viewIdResourceName?.substringAfter(":id/"))
            writeBounds(json, bounds)
            if (flags.isNotEmpty()) {
                json.name("flags").beginArray()
                flags.forEach { json.value(it) }
                json.endArray()
            }
            json.endObject()
        }
        for (i in 0 until node.childCount) {
            val child = if (Build.VERSION.SDK_INT >= 33) node.getChild(i, PREFETCH) else node.getChild(i)
            if (child != null) writeNode(json, child, nearest, seen, screen, depth + 1)
        }
    }

    private fun flagsOf(node: AccessibilityNodeInfo): List<String> = buildList {
        if (node.isClickable) add("click")
        if (node.isLongClickable) add("longClick")
        if (node.isEditable) add("edit")
        if (node.isScrollable) add("scroll")
        if (node.isCheckable) add("checkable")
        if (node.isChecked) add("checked")
        if (node.isSelected) add("selected")
        if (node.isFocusable) add("focusable")
        if (node.isFocused) add("focused")
        if (!node.isEnabled) add("disabled")
        if (node.isPassword) add("password")
    }

    private fun writeText(json: JsonWriter, name: String, text: CharSequence?) {
        if (!text.isNullOrEmpty()) json.name(name).value(text.toString().take(MAX_TEXT))
    }

    private fun writeBounds(json: JsonWriter, bounds: Rect) {
        json.name("bounds").beginArray()
        json.value(bounds.left).value(bounds.top).value(bounds.right).value(bounds.bottom)
        json.endArray()
    }

    fun act(id: Int, action: Int, text: String?): Int {
        val seen = synchronized(lock) { nodes[id] } ?: return IControlService.RESULT_STALE
        val node = seen.node
        if (!node.refresh() || !node.isVisibleToUser) return IControlService.RESULT_STALE
        val sameText = node.isEditable || node.text?.toString() == seen.text
        if (!sameText || node.contentDescription?.toString() != seen.description) return IControlService.RESULT_STALE
        val done = when (action) {
            IControlService.NODE_CLICK -> return click(node)
            IControlService.NODE_LONG_CLICK ->
                if (node.isLongClickable) node.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)
                else return gesture(node, IControlService.GESTURE_LONG_PRESS)
            IControlService.NODE_SET_TEXT -> node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text.orEmpty())
            })
            IControlService.NODE_SCROLL_FORWARD -> node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            IControlService.NODE_SCROLL_BACKWARD -> node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
            IControlService.NODE_FOCUS -> node.isFocused || node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            else -> return IControlService.RESULT_UNSUPPORTED
        }
        return if (done) IControlService.RESULT_OK else IControlService.RESULT_FAILED
    }

    /** A label inside a button is not clickable itself, so click what contains it, or else tap on it. */
    private fun click(node: AccessibilityNodeInfo): Int {
        var target: AccessibilityNodeInfo? = node
        while (target != null) {
            if (target.isClickable && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return IControlService.RESULT_OK
            target = target.parent
        }
        return gesture(node, IControlService.GESTURE_TAP)
    }

    private fun gesture(node: AccessibilityNodeInfo, type: Int): Int {
        val bounds = Rect().also { node.getBoundsInScreen(it) }
        if (bounds.isEmpty) return IControlService.RESULT_FAILED
        return service.gestures.perform(type, floatArrayOf(bounds.exactCenterX(), bounds.exactCenterY()), 0)
    }

    fun forget() = synchronized(lock) {
        reads.clear()
        nodes.clear()
    }

    private companion object {
        const val MAX_NODES = 4000
        const val MAX_DEPTH = 100
        const val MAX_TEXT = 4000
        const val KEPT_READS = 6

        /** Fetches many nodes per call into the other app instead of one. */
        const val PREFETCH = AccessibilityNodeInfo.FLAG_PREFETCH_DESCENDANTS_DEPTH_FIRST
    }
}
