package com.hrm.filemanager.ui.send

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import com.hrm.filemanager.HrmApplication
import com.hrm.filemanager.data.IncomingShare
import com.hrm.filemanager.data.model.ClipboardItem
import com.hrm.filemanager.data.model.ClipboardType
import com.hrm.filemanager.data.model.StorageVolumeInfo
import com.hrm.filemanager.server.EventHub
import com.hrm.filemanager.server.ShareForegroundService
import com.hrm.filemanager.server.ShareMode
import com.hrm.filemanager.ui.MainActivity
import com.hrm.filemanager.ui.theme.HRMTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** "Send to laptop" in the share menu of other apps. Only shows itself while copying or when it needs an answer. */
open class SendToLaptopActivity : ComponentActivity() {

    private sealed interface Dialog {
        data class Copying(val name: String, val done: Long, val total: Long) : Dialog
        data object NotSharing : Dialog
        data class Question(val title: String, val text: String, val yes: String, val onYes: () -> Unit) : Dialog
    }

    private var dialog by mutableStateOf<Dialog?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { HRMTheme { dialog?.let { ShowDialog(it) } } }
        if (savedInstanceState != null) finish() // Android ended the app in between, so the copy is gone too.
        else begin()
    }

    /** What to send: the shared content here, the clipboard in [SendClipboardActivity]. */
    protected open fun begin() {
        val files = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE ->
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty().filterNotNull()
            else -> emptyList()
        }
        send(files, intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString())
    }

    protected fun send(files: List<Uri>, text: String?) {
        if (files.isEmpty() && text.isNullOrBlank()) return finishWith("There is nothing to send")
        lifecycleScope.launch {
            try {
                val clips = withContext(Dispatchers.IO) {
                    val share = IncomingShare(this@SendToLaptopActivity)
                    var shownAt = 0L
                    val copied = share.receive(files) { name, done, total ->
                        val now = System.currentTimeMillis()
                        if (now - shownAt > 150) {
                            shownAt = now
                            runOnUiThread { dialog = Dialog.Copying(name, done, total) }
                        }
                        isActive
                    }
                    copied + listOfNotNull(text?.takeIf { it.isNotBlank() }?.let { share.textClip(it) })
                }
                clips.forEach { HrmApplication.clipboardRepository.addItem(it) }
                HrmApplication.actionLogRepository.logAction("CLIPBOARD_SYNC", "Sent to laptop", clips.joinToString { label(it) })
                finishSent()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                finishWith("Could not send: ${e.message}")
            }
        }
    }

    protected fun ask(title: String, text: String, yes: String, onYes: () -> Unit) {
        dialog = Dialog.Question(title, text, yes, onYes)
    }

    protected fun finishWith(message: String) {
        Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
        finish()
    }

    private fun finishSent() {
        val share = ShareForegroundService.shareStatus.value
        when {
            !share.isRunning || share.mode != ShareMode.WEB_MANAGER -> dialog = Dialog.NotSharing
            EventHub.listeners > 0 -> finishWith("Sent to the laptop")
            else -> finishWith("Saved. Open ${share.url} on the laptop to get it.")
        }
    }

    private fun label(clip: ClipboardItem) =
        if (clip.type == ClipboardType.TEXT || clip.type == ClipboardType.URL) clip.content.take(60) else clip.fileName ?: "File"

    @androidx.compose.runtime.Composable
    private fun ShowDialog(current: Dialog) {
        when (current) {
            is Dialog.Copying -> AlertDialog(
                onDismissRequest = {},
                title = { Text("Sending to laptop") },
                text = {
                    Column {
                        Text(current.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val bar = Modifier.fillMaxWidth().padding(vertical = 12.dp)
                        if (current.total > 0) {
                            LinearProgressIndicator(progress = { (current.done.toFloat() / current.total).coerceIn(0f, 1f) }, modifier = bar)
                        } else {
                            LinearProgressIndicator(modifier = bar)
                        }
                        Text(StorageVolumeInfo.formatSize(current.done))
                    }
                },
                confirmButton = { TextButton(onClick = { finish() }) { Text("Cancel") } }
            )
            Dialog.NotSharing -> AlertDialog(
                onDismissRequest = { finish() },
                title = { Text("Web Manager is off") },
                text = { Text("Your item is saved in Clipboard. Start Web Manager and open its address on the laptop to get it.") },
                confirmButton = {
                    Button(onClick = {
                        startActivity(
                            Intent(this, MainActivity::class.java)
                                .putExtra(MainActivity.EXTRA_START_SHARE, true)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        )
                        finish()
                    }) { Text("Start sharing") }
                },
                dismissButton = { TextButton(onClick = { finish() }) { Text("Not now") } }
            )
            is Dialog.Question -> AlertDialog(
                onDismissRequest = { finish() },
                title = { Text(current.title) },
                text = { Text(current.text) },
                confirmButton = { Button(onClick = { dialog = null; current.onYes() }) { Text(current.yes) } },
                dismissButton = { TextButton(onClick = { finish() }) { Text("Cancel") } }
            )
        }
    }
}
