package com.hrm.filemanager.mcp

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import com.hrm.filemanager.control.IControlService
import com.hrm.filemanager.control.PhoneControl
import org.json.JSONObject

/** The real phone, through the app's accessibility service. */
class ControlPhone(private val context: Context) : PhoneController {

    private val link = PhoneControl.control(context)

    private fun service(): IControlService {
        when (PhoneControl.status(context)) {
            PhoneControl.Status.READY -> Unit
            PhoneControl.Status.OFF -> throw off()
            PhoneControl.Status.RESTRICTED -> throw PhoneException(
                "Android has not allowed phone control yet. The user has to open the app info of HRM File Manager, " +
                    "choose \"Allow restricted settings\" in its menu, and then switch the app on in the phone's Accessibility settings."
            )
        }
        return link.await() ?: throw off()
    }

    private fun off() = PhoneException("Phone control is off. The user has to switch on HRM File Manager in the phone's Accessibility settings.")

    private fun result(code: Int): PhoneResult = when (code) {
        IControlService.RESULT_OK -> PhoneResult.OK
        IControlService.RESULT_STALE -> PhoneResult.STALE
        IControlService.RESULT_UNSUPPORTED -> PhoneResult.UNSUPPORTED
        IControlService.RESULT_TIMEOUT -> PhoneResult.TIMEOUT
        IControlService.RESULT_NO_FOCUS -> PhoneResult.NO_FOCUS
        IControlService.RESULT_NOT_ENABLED -> throw off()
        IControlService.RESULT_LOCKED -> throw PhoneException("The phone is locked. Ask the user to unlock it.")
        else -> PhoneResult.FAILED
    }

    override fun state(): PhoneState {
        val state = service().state
        if (!state.getBoolean("enabled")) throw off()
        return PhoneState(
            locked = state.getBoolean("locked"),
            interactive = state.getBoolean("interactive"),
            app = state.getString("package").orEmpty(),
            changes = state.getInt("changes")
        )
    }

    override fun screen(): PhoneScreen {
        val pipe = service().readScreen() ?: throw off()
        return PhoneScreen.parse(JSONObject(String(PhoneControl.readAll(pipe))))
    }

    override fun screenshot(maxSide: Int): Screenshot {
        val info = Bundle()
        val pipe = service().takeScreenshot(maxSide, IControlService.FORMAT_JPEG, JPEG_QUALITY, info)
        if (pipe == null) {
            throw PhoneException(
                if (result(info.getInt("result")) == PhoneResult.UNSUPPORTED) "Pictures of the screen need Android 11 or newer. Use the text."
                else "Android did not give a picture of the screen. Some apps forbid it. Use the text."
            )
        }
        return Screenshot(PhoneControl.readAll(pipe), info.getInt("width"), info.getInt("height"))
    }

    override fun wake() = service().wakeUp()

    override fun act(node: Int, action: NodeAction, text: String?): PhoneResult = result(
        service().performNodeAction(
            node,
            when (action) {
                NodeAction.CLICK -> IControlService.NODE_CLICK
                NodeAction.LONG_CLICK -> IControlService.NODE_LONG_CLICK
                NodeAction.SET_TEXT -> IControlService.NODE_SET_TEXT
                NodeAction.SCROLL_FORWARD -> IControlService.NODE_SCROLL_FORWARD
                NodeAction.SCROLL_BACKWARD -> IControlService.NODE_SCROLL_BACKWARD
                NodeAction.FOCUS -> IControlService.NODE_FOCUS
            },
            text
        )
    )

    override fun gesture(type: Gesture, points: FloatArray, durationMs: Int): PhoneResult = result(
        service().performGesture(
            when (type) {
                Gesture.TAP -> IControlService.GESTURE_TAP
                Gesture.DOUBLE_TAP -> IControlService.GESTURE_DOUBLE_TAP
                Gesture.LONG_PRESS -> IControlService.GESTURE_LONG_PRESS
                Gesture.SWIPE -> IControlService.GESTURE_SWIPE
                Gesture.DRAG -> IControlService.GESTURE_DRAG
                Gesture.PINCH -> IControlService.GESTURE_PINCH
            },
            points, durationMs
        )
    )

    override fun typeText(text: String): PhoneResult = result(service().typeText(text))

    override fun press(key: PhoneKey): PhoneResult = result(
        when (key) {
            PhoneKey.BACK -> service().performGlobal(IControlService.GLOBAL_BACK)
            PhoneKey.HOME -> service().performGlobal(IControlService.GLOBAL_HOME)
            PhoneKey.RECENTS -> service().performGlobal(IControlService.GLOBAL_RECENTS)
            PhoneKey.ENTER -> service().pressKey(KeyEvent.KEYCODE_ENTER, 0)
            PhoneKey.TAB -> service().pressKey(KeyEvent.KEYCODE_TAB, 0)
            PhoneKey.DELETE -> service().pressKey(KeyEvent.KEYCODE_DEL, 0)
            PhoneKey.ESCAPE -> service().pressKey(KeyEvent.KEYCODE_ESCAPE, 0)
            PhoneKey.UP -> service().pressKey(KeyEvent.KEYCODE_DPAD_UP, 0)
            PhoneKey.DOWN -> service().pressKey(KeyEvent.KEYCODE_DPAD_DOWN, 0)
            PhoneKey.LEFT -> service().pressKey(KeyEvent.KEYCODE_DPAD_LEFT, 0)
            PhoneKey.RIGHT -> service().pressKey(KeyEvent.KEYCODE_DPAD_RIGHT, 0)
            PhoneKey.PAGE_UP -> service().pressKey(KeyEvent.KEYCODE_PAGE_UP, 0)
            PhoneKey.PAGE_DOWN -> service().pressKey(KeyEvent.KEYCODE_PAGE_DOWN, 0)
        }
    )

    override fun openApp(packageName: String): PhoneResult = result(service().openApp(packageName))
    override fun openUrl(url: String): PhoneResult = result(service().openIntent(Intent(Intent.ACTION_VIEW, Uri.parse(url))))
    override fun waitForChange(since: Int, timeoutMs: Int): PhoneResult = result(service().waitForChange(since, timeoutMs))
    override fun waitForIdle(quietMs: Int, timeoutMs: Int): PhoneResult = result(service().waitForIdle(quietMs, timeoutMs))

    override fun cancel() {
        link.service?.cancelAll()
    }

    override fun release() = link.close()

    override fun apps(): List<PhoneApp> {
        val packages = context.packageManager
        return packages.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { PhoneApp(it.activityInfo.packageName, it.loadLabel(packages).toString()) }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    /** Without what password managers and this app mark as secret. */
    override fun clipboard(): String? =
        clipboardManager.primaryClip?.takeIf { it.itemCount > 0 && it.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") != true }?.getItemAt(0)?.coerceToText(context)?.toString()

    override fun setClipboard(text: String) = clipboardManager.setPrimaryClip(ClipData.newPlainText("AI agent", text))

    private val clipboardManager get() = context.getSystemService(ClipboardManager::class.java)

    private companion object {
        const val JPEG_QUALITY = 70
    }
}
