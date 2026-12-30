package com.hrm.filemanager.ui.send

import android.content.ClipboardManager
import android.content.Context
import com.hrm.filemanager.server.ShareForegroundService

/** Sends the phone's clipboard. Android only lets a focused app read it, so this opens for a moment. */
class SendClipboardActivity : SendToLaptopActivity() {
    private var hasRead = false

    override fun begin() {
        // The clipboard cannot be read before the window has focus.
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || hasRead || isFinishing) return
        hasRead = true

        val clip = (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip
        val item = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0) ?: return finishWith("The clipboard is empty")
        val text = item.text?.toString()
        val sendIt = {
            if (text != null) ShareForegroundService.markCaptured(text)
            send(if (text == null) listOfNotNull(item.uri) else emptyList(), text)
        }
        // Password managers mark what they copy.
        if (clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true) {
            ask(
                "Send private text?",
                "The copied text is marked as private, for example a password. Everyone who can open the Web Manager will see it.",
                "Send", sendIt
            )
        } else {
            sendIt()
        }
    }
}
