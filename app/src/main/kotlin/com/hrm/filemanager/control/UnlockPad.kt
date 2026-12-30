package com.hrm.filemanager.control

import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Presses the keys of the phone's own PIN pad for the person at the laptop. Android blacks that screen
 * out in every picture, so it cannot be operated by sight. Digits are neither kept nor logged.
 */
class UnlockPad(private val service: HrmAccessibilityService) {

    fun describe(): Bundle = Bundle().apply {
        val nodes = systemNodes()
        val pattern = nodes.find { idOf(it) == "lockPatternView" }
        val kind = when {
            pattern != null -> "pattern"
            (0..9).all { digit -> nodes.any { isKey(it, digit) } } -> "pin"
            nodes.any { it.isPassword && it.isEditable } -> "password"
            else -> "none"
        }
        putString("kind", kind)
        if (pattern != null) {
            val bounds = Rect().also { pattern.getBoundsInScreen(it) }
            putInt("left", bounds.left)
            putInt("top", bounds.top)
            putInt("right", bounds.right)
            putInt("bottom", bounds.bottom)
        }
    }

    fun press(key: Int): Int {
        val node = systemNodes().find { isKey(it, key) } ?: return IControlService.RESULT_FAILED
        if (node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return IControlService.RESULT_OK
        val bounds = Rect().also { node.getBoundsInScreen(it) }
        return service.gestures.perform(
            IControlService.GESTURE_TAP, floatArrayOf(bounds.exactCenterX(), bounds.exactCenterY()), 0
        )
    }

    private fun isKey(node: AccessibilityNodeInfo, key: Int): Boolean {
        if (!node.isClickable) return false
        val id = idOf(node)
        return when (key) {
            in 0..9 -> id == "key$key" || (id == null && labelOf(node) == key.toString())
            ILiveControl.UNLOCK_DELETE -> id == "delete_button"
            ILiveControl.UNLOCK_ENTER -> id == "key_enter"
            else -> false
        }
    }

    private fun idOf(node: AccessibilityNodeInfo) = node.viewIdResourceName?.substringAfter(":id/")

    private fun labelOf(node: AccessibilityNodeInfo) = (node.text ?: node.contentDescription)?.toString()

    private fun systemNodes(): List<AccessibilityNodeInfo> {
        val found = ArrayList<AccessibilityNodeInfo>()
        fun collect(node: AccessibilityNodeInfo, depth: Int) {
            if (!node.isVisibleToUser || depth > 60) return
            found.add(node)
            for (i in 0 until node.childCount) node.getChild(i)?.let { collect(it, depth + 1) }
        }
        service.windows.mapNotNull { it.root }.filter { it.packageName == SYSTEM_UI }.forEach { collect(it, 0) }
        return found
    }

    private companion object {
        const val SYSTEM_UI = "com.android.systemui"
    }
}
