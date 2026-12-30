package com.hrm.filemanager.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.DateUtils
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.hrm.filemanager.control.PhoneControl
import com.hrm.filemanager.remote.Quality
import com.hrm.filemanager.remote.RemoteService
import com.hrm.filemanager.server.ShareForegroundService
import com.hrm.filemanager.server.ShareMode
import com.hrm.filemanager.ui.components.clearSwitchColors
import com.hrm.filemanager.ui.theme.SuccessGreen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemoteControlScreen(onBack: () -> Unit, onStartWebManager: () -> Unit) {
    val context = LocalContext.current
    val share by ShareForegroundService.shareStatus.collectAsState()
    val state by RemoteService.state.collectAsState()
    val browsers by remember { RemoteService.browsers(context) }.browsers.collectAsState()
    val settings = remember { RemoteService.settings(context) }
    var quality by remember { mutableStateOf(settings.quality) }
    var dim by remember { mutableStateOf(settings.dim) }
    var input by remember { mutableStateOf(PhoneControl.status(context)) }

    // The user comes back here from Android's settings, or the laptop changed something.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        input = PhoneControl.status(context)
        quality = settings.quality
        dim = settings.dim
    }

    val webManagerOn = share.isRunning && share.mode == ShareMode.WEB_MANAGER

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Remote Control", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(16.dp)
        ) {
            item {
                Section(if (state.on) "Remote control is on" else "See and use this phone on your laptop") {
                    when {
                        !webManagerOn -> {
                            Note("The laptop needs only a browser. It opens the phone through the Web Manager, so start that first.")
                            Button(onClick = onStartWebManager, modifier = Modifier.fillMaxWidth()) { Text("Start Web Manager") }
                        }
                        !state.on -> Note("Android asks you to confirm that the whole screen may be shown. Browsers you have not allowed before must be allowed here.")
                        else -> {
                            Note("Open this address on the laptop:")
                            Text("${share.url}/remote.html", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
                            when {
                                state.capturing && state.viewers.isEmpty() -> Note("Ready. No browser is connected.")
                                state.capturing -> Note("Connected: ${state.viewers.joinToString { it.name + if (it.controls) "" else " (only watching)" }}", SuccessGreen)
                                else -> {
                                    Note("Android does not allow the live picture at the moment.", MaterialTheme.colorScheme.error)
                                    if (state.viewers.isNotEmpty() && input == PhoneControl.Status.READY && Build.VERSION.SDK_INT >= 30) {
                                        Note("Connected browsers still see single pictures of the screen: ${state.viewers.joinToString { it.name }}")
                                    }
                                    OutlinedButton(onClick = { RemoteService.turnOn(context) }) { Text("Ask Again") }
                                }
                            }
                        }
                    }
                    if (webManagerOn || state.on) {
                        Button(
                            onClick = { if (state.on) RemoteService.turnOff(context) else RemoteService.turnOn(context) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (state.on) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Icon(if (state.on) Icons.Default.Stop else Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (state.on) "Turn Off" else "Turn On", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            item {
                Section("Mouse and keyboard") {
                    if (input == PhoneControl.Status.READY) {
                        Note("Ready. The laptop can tap, scroll and type.", SuccessGreen)
                        TextButton(onClick = { context.openAccessibilitySettings() }) { Text("Accessibility Settings") }
                    } else {
                        Note("Watching works without this. To tap and type from the laptop, Android needs your permission for this app as an accessibility service.")
                        if (Build.VERSION.SDK_INT >= 33) {
                            Step(1, "Allow restricted settings", "Android blocks the switch for apps that do not come from a store. Open the app info, tap the three dots at the top right and choose \"Allow restricted settings\". Is it not in the menu? Try step 2 first: Android offers it only after it has blocked the switch once.")
                            OutlinedButton(onClick = { context.openAppInfo() }) { Text("Open App Info") }
                        }
                        Step(if (Build.VERSION.SDK_INT >= 33) 2 else 1, "Switch on HRM File Manager", "Find it in the list, often under \"Downloaded apps\" or \"Installed apps\".")
                        OutlinedButton(onClick = { context.openAccessibilitySettings() }) { Text("Open Accessibility Settings") }
                        if (Build.VERSION.SDK_INT >= 36) {
                            Note("Android's Advanced Protection can block this. Then you can only watch, unless you switch it off yourself.")
                        }
                    }
                }
            }

            item {
                Section("Allowed browsers") {
                    if (browsers.isEmpty()) Note("None yet. A new browser shows a code, and you compare it here.")
                    for (browser in browsers) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(browser.name, fontWeight = FontWeight.SemiBold)
                                val connected = state.viewers.any { it.browserId == browser.id }
                                Note(
                                    if (connected) "Connected now" else "Allowed ${DateUtils.getRelativeTimeSpanString(browser.approvedAt)}",
                                    if (connected) SuccessGreen else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = { RemoteService.removeBrowser(context, browser.id) }) { Text("Remove") }
                        }
                    }
                }
            }

            item {
                Section("Picture") {
                    for (choice in Quality.entries) {
                        val choose = {
                            quality = choice
                            settings.quality = choice
                            RemoteService.engine()?.applySettings()
                            Unit
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().selectable(quality == choice, role = Role.RadioButton, onClick = choose)
                        ) {
                            RadioButton(selected = quality == choice, onClick = null, modifier = Modifier.padding(8.dp))
                            Column {
                                Text(choice.label)
                                Note(choice.explanation)
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Dim this phone's screen")
                            Note("Saves battery while a browser is connected. The laptop still gets a bright picture.")
                        }
                        Switch(checked = dim, colors = clearSwitchColors(), onCheckedChange = {
                            dim = it
                            settings.dim = it
                            RemoteService.engine()?.applySettings()
                        })
                    }
                }
            }

            item {
                Section("Good to know") {
                    Note("The screen stays on while a browser is connected. When the phone locks, newer Android versions stop the live picture; unlock it and allow it again.")
                    Note("Some screens, such as banking apps and the PIN screen, are black on the laptop. Android hides them.")
                    Note("Everything stays in your own network. Use it only in a Wi-Fi you trust.")
                }
            }
        }
    }
}

/** Asks about a new browser, whatever screen of the app is open. */
@Composable
fun RemoteRequestDialog() {
    val state by RemoteService.state.collectAsState()
    val request = state.request ?: return
    AlertDialog(
        onDismissRequest = {}, // Needs a clear answer.
        title = { Text("Allow ${request.name}?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("It will see this phone's screen and can control it, now and later, until you remove it.")
                Text(request.code, style = MaterialTheme.typography.displaySmall, fontFamily = FontFamily.Monospace)
                Note("Allow it only if your laptop shows the same code. Address: ${request.address}")
            }
        },
        confirmButton = { Button(onClick = { RemoteService.answer(request.id, true) }) { Text("Allow") } },
        dismissButton = { TextButton(onClick = { RemoteService.answer(request.id, false) }) { Text("Deny") } }
    )
}

private fun Context.openAccessibilitySettings() = open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))

private fun Context.openAppInfo() =
    open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))

private fun Context.open(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, "Open it in the phone's settings", Toast.LENGTH_LONG).show()
    }
}

@Composable
private fun Step(number: Int, title: String, text: String) {
    Text("$number. $title", fontWeight = FontWeight.SemiBold)
    Note(text)
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
private fun Note(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = color)
}
