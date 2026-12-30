package com.hrm.filemanager.ui.screens

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.hrm.filemanager.server.NetworkUtils
import com.hrm.filemanager.server.sftp.SftpServer
import com.hrm.filemanager.server.sftp.SftpSettings
import com.hrm.filemanager.server.sftp.SftpShareService
import com.hrm.filemanager.ui.components.clearSwitchColors
import com.hrm.filemanager.ui.theme.SuccessGreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SftpShareScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember { SftpShareService.settings(context) }
    val settings by store.settings.collectAsState()
    val status by SftpShareService.status.collectAsState()

    var fingerprint by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        fingerprint = withContext(Dispatchers.IO) { try { store.fingerprint } catch (_: IOException) { "" } }
    }

    var showPassword by rememberSaveable { mutableStateOf(false) }
    var confirmNewPassword by remember { mutableStateOf(false) }
    var portText by rememberSaveable { mutableStateOf(settings.port.toString()) }
    val port = portText.toIntOrNull()?.takeIf { it in 1024..65535 }
    var keysText by rememberSaveable { mutableStateOf(settings.authorizedKeys) }
    var keysError by remember { mutableStateOf<String?>(null) }

    fun save(change: (SftpSettings) -> SftpSettings): Boolean = try {
        store.update(change)
        true
    } catch (_: IOException) {
        Toast.makeText(context, "Could not save. The phone's storage may be full.", Toast.LENGTH_LONG).show()
        false
    }

    fun copy(label: String, text: String, secret: Boolean = false) {
        val clip = ClipData.newPlainText(label, text)
        if (secret) {
            // Hidden in the system's preview, and left out of the shared clipboard.
            val key = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) ClipDescription.EXTRA_IS_SENSITIVE
            else "android.content.extra.IS_SENSITIVE"
            clip.description.extras = PersistableBundle().apply { putBoolean(key, true) }
        }
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
        Toast.makeText(context, "$label copied", Toast.LENGTH_SHORT).show()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("SFTP Share", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(16.dp)
        ) {
            item {
                Section(if (status.isRunning) "Sharing is on" else "Open the phone as a folder on your computer") {
                    if (status.isRunning && status.hasNetwork) {
                        val qr = remember(status.url) {
                            try { NetworkUtils.generateQrCodeBitmap(status.url, 400) } catch (_: Exception) { null }
                        }
                        ValueRow("Address", status.url) { CopyButton { copy("Address", status.url) } }
                        if (qr != null) {
                            Surface(
                                color = Color.White,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.align(Alignment.CenterHorizontally)
                            ) {
                                Image(qr.asImageBitmap(), contentDescription = "QR code of the address", modifier = Modifier.padding(6.dp).size(170.dp))
                            }
                        }
                        Note(
                            if (status.connections == 0) "No computer is connected."
                            else "Connections: ${status.connections}. One computer can use several.",
                            if (status.connections == 0) MaterialTheme.colorScheme.onSurfaceVariant else SuccessGreen
                        )
                    } else if (status.isRunning) {
                        Note("Not connected to Wi-Fi. The address appears here as soon as the phone is in a network.")
                    } else {
                        Note("Browse, copy, rename and delete files in Dolphin or GNOME Files, and play videos without copying them first. Nothing to install on the computer; it only has to be in the same Wi-Fi.")
                    }
                    status.error?.let { Note(it, MaterialTheme.colorScheme.error) }

                    Button(
                        onClick = {
                            if (status.isRunning) {
                                SftpShareService.stop(context)
                            } else if (port == settings.port || save { it.copy(port = port ?: it.port) }) {
                                SftpShareService.start(context)
                            }
                        },
                        enabled = status.isRunning || port != null,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (status.isRunning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Icon(if (status.isRunning) Icons.Default.Stop else Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (status.isRunning) "Stop Sharing" else "Start Sharing", fontWeight = FontWeight.Bold)
                    }
                }
            }

            item {
                Section("Sign in") {
                    ValueRow("User name", SftpServer.USER) { CopyButton { copy("User name", SftpServer.USER) } }
                    ValueRow("Password", if (showPassword) settings.password else "••••-••••-••••") {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(
                                if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = if (showPassword) "Hide password" else "Show password"
                            )
                        }
                        CopyButton { copy("Password", settings.password, secret = true) }
                        IconButton(onClick = { confirmNewPassword = true }) {
                            Icon(Icons.Default.Refresh, contentDescription = "New password")
                        }
                    }
                    ValueRow("Fingerprint", fingerprint, small = true) { CopyButton { copy("Fingerprint", fingerprint) } }
                    Note("The computer shows this fingerprint the first time. If it is the same, it is really your phone.")
                }
            }

            item {
                Section("Access") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(if (settings.readOnly) "🔒 Read-Only" else "✏️ Full Access", style = MaterialTheme.typography.bodyLarge)
                            Note(
                                if (settings.readOnly) "Computers can look at files and copy them, but not change anything."
                                else "Computers can also change and delete files. Deleted files do not go to the Recycle Bin."
                            )
                        }
                        Switch(
                            checked = !settings.readOnly,
                            onCheckedChange = { full -> save { it.copy(readOnly = !full) } },
                            colors = clearSwitchColors()
                        )
                    }
                    OutlinedTextField(
                        value = portText,
                        onValueChange = { portText = it.filter(Char::isDigit).take(5) },
                        label = { Text("Port") },
                        enabled = !status.isRunning,
                        isError = port == null,
                        supportingText = if (port == null) ({ Text("1024 to 65535") }) else null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(140.dp)
                    )
                }
            }

            item {
                Section("How to connect") {
                    Note("Linux needs only the address and the password above.")
                    Text("Dolphin (KDE)", fontWeight = FontWeight.SemiBold)
                    Note("Press Ctrl+L, enter the address and sign in. Right-click the empty area and choose Add to Places to keep it. The phone also appears under Network.")
                    Text("GNOME Files", fontWeight = FontWeight.SemiBold)
                    Note("Open Network (or Other Locations), enter the address at the bottom and choose Connect.")
                    Text("Windows", fontWeight = FontWeight.SemiBold)
                    Note("Windows Explorer cannot open SFTP by itself. Use the Web Manager of this app in the browser instead; there is nothing to install.")
                    Note("Optional extras, if you want SFTP on Windows: WinSCP, or SSHFS-Win with WinFsp to get a drive in Explorer.")
                }
            }

            item {
                Section("Sign in without a password (optional)") {
                    Note("Paste the public key of your computer, for example the content of ~/.ssh/id_ed25519.pub. One key per line.")
                    OutlinedTextField(
                        value = keysText,
                        onValueChange = {
                            keysText = it
                            keysError = null
                        },
                        placeholder = { Text("ssh-ed25519 AAAA…") },
                        isError = keysError != null,
                        supportingText = keysError?.let { { Text(it) } },
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(
                        enabled = keysText.trim() != settings.authorizedKeys,
                        onClick = {
                            try {
                                SftpSettings.parseKeys(keysText)
                                if (save { it.copy(authorizedKeys = keysText.trim()) }) {
                                    Toast.makeText(context, "Keys saved", Toast.LENGTH_SHORT).show()
                                }
                            } catch (e: IllegalArgumentException) {
                                keysError = e.message
                            }
                        }
                    ) { Text("Save Keys") }
                }
            }
        }
    }

    if (confirmNewPassword) {
        AlertDialog(
            onDismissRequest = { confirmNewPassword = false },
            title = { Text("New password?") },
            text = { Text("The old password stops working and connected computers have to sign in again.") },
            confirmButton = {
                Button(onClick = {
                    confirmNewPassword = false
                    if (save { it.copy(password = SftpSettings.newPassword()) }) showPassword = true
                }) { Text("New Password") }
            },
            dismissButton = { TextButton(onClick = { confirmNewPassword = false }) { Text("Cancel") } }
        )
    }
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
private fun ValueRow(label: String, value: String, small: Boolean = false, actions: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                value,
                style = if (small) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyLarge,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold
            )
        }
        actions()
    }
}

@Composable
private fun CopyButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(Icons.Default.ContentCopy, contentDescription = "Copy", modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun Note(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = color)
}
