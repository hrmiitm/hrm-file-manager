package com.hrm.filemanager.remote

import com.hrm.filemanager.control.IControlService
import com.hrm.filemanager.control.ILiveControl
import org.json.JSONObject

/**
 * Turns the page's messages into live input. Presses, releases and keys arrive reliably and in order.
 * Moves come over a second channel that never resends: they can overtake a press, arrive late or get
 * lost, so each carries a growing number and old ones are dropped.
 */
class InputRouter(private val target: () -> ILiveControl?) {

    /** Newest number seen for each pointer that is down. */
    private val pressed = HashMap<Int, Long>()

    /** Handles an input message. False when it is none, so somebody else has to. */
    @Synchronized
    fun handle(message: JSONObject): Boolean {
        val live = target()
        when (message.optString("t")) {
            "down" -> {
                pressed[pointer(message)] = message.getLong("n")
                live?.touch(ILiveControl.TOUCH_DOWN, pointer(message), x(message), y(message))
            }
            "up" -> if (pressed.remove(pointer(message)) != null) {
                live?.touch(ILiveControl.TOUCH_UP, pointer(message), x(message), y(message))
            }
            "cancel" -> cancel()
            "wheel" -> live?.scroll(x(message), y(message), message.getDouble("dx").toFloat(), message.getDouble("dy").toFloat())
            "zoom" -> live?.zoom(x(message), y(message), message.getDouble("f").toFloat())
            "text" -> live?.text(message.getString("s"))
            "key" -> KEYS[message.getString("k")]?.let { live?.key(it, message.optInt("m") and ALLOWED_META) }
            "go" -> ACTIONS[message.getString("a")]?.let { live?.global(it) }
            else -> return false
        }
        return true
    }

    /** A move: "number pointer x y", with more "pointer x y" groups when several fingers move. */
    @Synchronized
    fun handleMove(message: String) {
        val parts = message.split(' ')
        if (parts.size < 4 || (parts.size - 1) % 3 != 0) return
        val number = parts[0].toLongOrNull() ?: return
        val live = target() ?: return
        for (i in 1 until parts.size step 3) {
            val pointer = parts[i].toIntOrNull() ?: return
            val x = parts[i + 1].toFloatOrNull() ?: return
            val y = parts[i + 2].toFloatOrNull() ?: return
            val newest = pressed[pointer] ?: continue
            if (number <= newest) continue
            pressed[pointer] = number
            live.touch(ILiveControl.TOUCH_MOVE, pointer, x, y)
        }
    }

    /** Lets go of everything, for example when the browser disappears in the middle of a drag. */
    @Synchronized
    fun cancel() {
        if (pressed.isEmpty()) return
        pressed.clear()
        target()?.touch(ILiveControl.TOUCH_CANCEL, 0, 0f, 0f)
    }

    private fun pointer(message: JSONObject) = message.getInt("i").coerceIn(0, 9)
    private fun x(message: JSONObject) = message.getDouble("x").toFloat()
    private fun y(message: JSONObject) = message.getDouble("y").toFloat()

    companion object {
        /** Shift and Ctrl of android.view.KeyEvent. */
        private const val ALLOWED_META = 0x1 or 0x1000

        /** Names from KeyboardEvent.key in the browser, codes from android.view.KeyEvent. */
        val KEYS = mapOf(
            "Enter" to 66, "Backspace" to 67, "Delete" to 112, "Tab" to 61, "Escape" to 111,
            "ArrowUp" to 19, "ArrowDown" to 20, "ArrowLeft" to 21, "ArrowRight" to 22,
            "Home" to 122, "End" to 123, "PageUp" to 92, "PageDown" to 93,
            "a" to 29, "c" to 31, "x" to 52, "z" to 54
        )

        val ACTIONS = mapOf(
            "back" to IControlService.GLOBAL_BACK,
            "home" to IControlService.GLOBAL_HOME,
            "recents" to IControlService.GLOBAL_RECENTS,
            "notifications" to IControlService.GLOBAL_NOTIFICATIONS,
            "settings" to IControlService.GLOBAL_QUICK_SETTINGS,
            "power" to IControlService.GLOBAL_POWER_DIALOG,
            "lock" to IControlService.GLOBAL_LOCK
        )
    }
}
