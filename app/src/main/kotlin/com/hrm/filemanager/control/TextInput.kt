package com.hrm.filemanager.control

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.InputMethod
import android.annotation.TargetApi
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.os.SystemClock
import android.text.InputType
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo

/** Typing and keys. Runs on the input thread. */
class TextInput(private val service: HrmAccessibilityService) {

    // Android hides the text of a password field, so remember what was typed into it to add to it.
    private var secretField: AccessibilityNodeInfo? = null
    private var secret = ""

    /** The last connection that did not answer although it is in use; not worth waiting for again. */
    private var silent: Any? = null

    fun type(text: String): Int {
        if (Build.VERSION.SDK_INT >= 33) {
            answeringConnection(isTyping = true)?.let {
                it.commitText(text, 1, null)
                return IControlService.RESULT_OK
            }
        }
        val field = focusedField() ?: return IControlService.RESULT_NO_FOCUS
        val result = edit(field) { it.insert(text) }
        return if (result == IControlService.RESULT_FAILED) paste(field, text) else result
    }

    /** For the few fields that refuse to be set. Marked like clips from the laptop, so it is not shared back. */
    private fun paste(field: AccessibilityNodeInfo, text: String): Int {
        val clip = ClipData.newPlainText("HRM Web Clip", text)
        clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        service.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
        return result(field.performAction(AccessibilityNodeInfo.ACTION_PASTE))
    }

    fun key(keyCode: Int, meta: Int): Int {
        if (meta and KeyEvent.META_CTRL_ON != 0) return shortcut(keyCode)
        if (Build.VERSION.SDK_INT >= 33) answeringConnection()?.let { return keyToField(it, keyCode, meta) }
        val field = focusedField() ?: return keyWithoutField(keyCode)
        return when (keyCode) {
            KeyEvent.KEYCODE_DEL -> edit(field) { it.backspace() }
            KeyEvent.KEYCODE_FORWARD_DEL -> edit(field) { it.forwardDelete() }
            KeyEvent.KEYCODE_DPAD_LEFT -> edit(field) { it.left() }
            KeyEvent.KEYCODE_DPAD_RIGHT -> edit(field) { it.right() }
            KeyEvent.KEYCODE_MOVE_HOME -> edit(field) { it.home() }
            KeyEvent.KEYCODE_MOVE_END -> edit(field) { it.end() }
            KeyEvent.KEYCODE_ENTER -> when {
                field.isMultiLine -> edit(field) { it.insert("\n") }
                Build.VERSION.SDK_INT >= 30 ->
                    result(field.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id))
                else -> IControlService.RESULT_UNSUPPORTED
            }
            else -> keyWithoutField(keyCode)
        }
    }

    private fun shortcut(keyCode: Int): Int {
        val menuItem = when (keyCode) {
            KeyEvent.KEYCODE_A -> android.R.id.selectAll
            KeyEvent.KEYCODE_C -> android.R.id.copy
            KeyEvent.KEYCODE_X -> android.R.id.cut
            KeyEvent.KEYCODE_V -> android.R.id.paste
            KeyEvent.KEYCODE_Z -> android.R.id.undo
            else -> return IControlService.RESULT_UNSUPPORTED
        }
        if (Build.VERSION.SDK_INT >= 33) {
            answeringConnection()?.let {
                it.performContextMenuAction(menuItem)
                return IControlService.RESULT_OK
            }
        }
        val field = focusedField() ?: return IControlService.RESULT_NO_FOCUS
        return when (keyCode) {
            KeyEvent.KEYCODE_A -> edit(field) { it.all() }
            KeyEvent.KEYCODE_C -> result(field.performAction(AccessibilityNodeInfo.ACTION_COPY))
            KeyEvent.KEYCODE_X -> result(field.performAction(AccessibilityNodeInfo.ACTION_CUT))
            KeyEvent.KEYCODE_V -> result(field.performAction(AccessibilityNodeInfo.ACTION_PASTE))
            else -> IControlService.RESULT_UNSUPPORTED
        }
    }

    @TargetApi(33)
    private fun connection(): InputMethod.AccessibilityInputConnection? =
        service.inputMethod?.takeIf { it.currentInputStarted }?.currentInputConnection

    /**
     * The connection to the field that has the focus now. Just after the focus moved, Android still hands
     * out the one of the field before, and everything sent there is lost. Only a connection that is in use
     * answers questions, so ask it, and otherwise wait for the next one. Null: edit the field's node instead.
     */
    @TargetApi(33)
    private fun answeringConnection(isTyping: Boolean = false): InputMethod.AccessibilityInputConnection? {
        val first = connection()
        if (first != null && answers(first)) return first
        if (first != null && first === silent) return first.takeIf { focusedField() == null }
        if (first == null && !isTyping && focusedField() == null) return null

        val end = SystemClock.uptimeMillis() + FOCUS_WAIT_MS
        while (SystemClock.uptimeMillis() < end) {
            SystemClock.sleep(10)
            val next = connection()
            if (next != null && next !== first && answers(next)) return next
        }
        // It was not replaced, so this is a field that never answers. Terminals and games have such.
        return connection().also { silent = it }?.takeIf { focusedField() == null }
    }

    @TargetApi(33)
    private fun answers(field: InputMethod.AccessibilityInputConnection) = field.getSurroundingText(1, 0, 0) != null

    @TargetApi(33)
    private fun keyToField(field: InputMethod.AccessibilityInputConnection, keyCode: Int, meta: Int): Int {
        if (keyCode == KeyEvent.KEYCODE_ESCAPE) return keyWithoutField(keyCode)
        val info = service.inputMethod?.currentInputEditorInfo
        if (keyCode == KeyEvent.KEYCODE_ENTER && info != null && meta == 0) {
            val action = info.imeOptions and EditorInfo.IME_MASK_ACTION
            val newLine = info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0 ||
                info.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0
            if (!newLine && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
                field.performEditorAction(action)
                return IControlService.RESULT_OK
            }
        }
        val now = SystemClock.uptimeMillis()
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            // The same marks a keyboard app puts on its keys.
            val flags = KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE
            field.sendKeyEvent(KeyEvent(now, now, action, keyCode, 0, meta, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, flags))
        }
        return IControlService.RESULT_OK
    }

    private fun keyWithoutField(keyCode: Int): Int {
        if (keyCode == KeyEvent.KEYCODE_ESCAPE) return global(AccessibilityService.GLOBAL_ACTION_BACK)
        if (Build.VERSION.SDK_INT < 33) return IControlService.RESULT_NO_FOCUS
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> global(AccessibilityService.GLOBAL_ACTION_DPAD_UP)
            KeyEvent.KEYCODE_DPAD_DOWN -> global(AccessibilityService.GLOBAL_ACTION_DPAD_DOWN)
            KeyEvent.KEYCODE_DPAD_LEFT -> global(AccessibilityService.GLOBAL_ACTION_DPAD_LEFT)
            KeyEvent.KEYCODE_DPAD_RIGHT -> global(AccessibilityService.GLOBAL_ACTION_DPAD_RIGHT)
            KeyEvent.KEYCODE_ENTER -> global(AccessibilityService.GLOBAL_ACTION_DPAD_CENTER)
            else -> IControlService.RESULT_NO_FOCUS
        }
    }

    fun global(action: Int): Int = result(service.performGlobalAction(action))

    fun isEditing(): Boolean =
        (Build.VERSION.SDK_INT >= 33 && connection() != null) || focusedField() != null

    private fun focusedField(): AccessibilityNodeInfo? =
        service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable }

    private fun edit(field: AccessibilityNodeInfo, change: (TextEdit) -> TextEdit): Int {
        val shown = if (field.isShowingHintText) "" else field.text?.toString().orEmpty()
        val old = if (field.isPassword) {
            if (field != secretField || shown.length != secret.length) secret = ""
            secretField = field
            TextEdit.of(secret, secret.length, secret.length)
        } else {
            TextEdit.of(shown, field.textSelectionStart, field.textSelectionEnd)
        }
        val new = change(old)
        if (new.text != old.text) {
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, new.text)
            }
            if (!field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return IControlService.RESULT_FAILED
            if (field.isPassword) secret = new.text
        }
        val selection = Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, new.start)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, new.end)
        }
        field.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selection)
        return IControlService.RESULT_OK
    }

    fun forgetSecret() {
        secretField = null
        secret = ""
    }

    private fun result(done: Boolean) = if (done) IControlService.RESULT_OK else IControlService.RESULT_FAILED

    private companion object {
        /** How long an app may take to start the input of a field that got the focus. */
        const val FOCUS_WAIT_MS = 500L
    }
}
