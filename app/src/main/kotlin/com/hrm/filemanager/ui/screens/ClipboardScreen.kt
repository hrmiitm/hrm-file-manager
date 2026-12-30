package com.hrm.filemanager.ui.screens

import android.app.StatusBarManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Save
import com.hrm.filemanager.R
import com.hrm.filemanager.data.ClipMedia
import com.hrm.filemanager.server.HrmHttpServer
import com.hrm.filemanager.data.model.ClipboardItem
import com.hrm.filemanager.data.model.ClipboardType
import com.hrm.filemanager.data.model.StorageVolumeInfo
import com.hrm.filemanager.data.repository.ClipboardRepository
import com.hrm.filemanager.ui.send.SendClipboardTile
import com.hrm.filemanager.ui.theme.AccentOrange
import com.hrm.filemanager.ui.theme.SuccessGreen
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClipboardScreen(
    clipboardRepository: ClipboardRepository,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val history by clipboardRepository.clipboardHistory.collectAsState()

    var inputText by remember { mutableStateOf("") }
    var pendingLargeClip by remember { mutableStateOf<ClipboardItem?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }

    fun addClipSafely(item: ClipboardItem) {
        if (item.isLarge) {
            pendingLargeClip = item
        } else {
            scope.launch {
                clipboardRepository.addItem(item)
                Toast.makeText(context, "Clip shared to LAN", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Clipboard Share", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    // Sync from Android system clipboard button
                    IconButton(onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val clip = cm.primaryClip
                        if (clip != null && clip.itemCount > 0) {
                            val text = clip.getItemAt(0).text?.toString() ?: ""
                            if (text.isNotBlank()) {
                                inputText = text
                                val newItem = ClipboardItem.fromDeviceText(text)
                                addClipSafely(newItem)
                            } else {
                                Toast.makeText(context, "System clipboard is empty", Toast.LENGTH_SHORT).show()
                            }
                        } else {
                            Toast.makeText(context, "System clipboard is empty", Toast.LENGTH_SHORT).show()
                        }
                    }) {
                        Icon(Icons.Default.ContentPaste, contentDescription = "Paste from System", tint = MaterialTheme.colorScheme.primary)
                    }

                    if (history.isNotEmpty()) {
                        IconButton(onClick = { showClearConfirm = true }) {
                            Icon(Icons.Default.Delete, contentDescription = "Clear History", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            // New Clip Input Card
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "Share Text to Web Browser",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        placeholder = { Text("Type or paste text to share across LAN...") },
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "${inputText.toByteArray(Charsets.UTF_8).size} bytes",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row {
                            if (inputText.isNotEmpty()) {
                                TextButton(onClick = { inputText = "" }) {
                                    Text("Clear")
                                }
                                Spacer(modifier = Modifier.width(4.dp))
                            }

                            Button(
                                onClick = {
                                    if (inputText.isNotBlank()) {
                                        val item = ClipboardItem.fromDeviceText(inputText)
                                        addClipSafely(item)
                                        inputText = ""
                                    }
                                },
                                enabled = inputText.isNotBlank()
                            ) {
                                Icon(Icons.Default.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Send to Web")
                            }
                        }
                    }
                    AddTileButton()
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // History Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Clipboard History (${history.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Auto-synced with Web Manager",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (history.isEmpty()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(56.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            "No clipboard items yet",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "Copy text or files on web browser or phone to see them here",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                        )
                    }
                }
            } else {
                // A new clip goes on top, which is out of view unless the list follows it.
                val listState = rememberLazyListState()
                LaunchedEffect(history.first().id) { listState.animateScrollToItem(0) }
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(history, key = { it.id }) { item ->
                        val isFromWeb = item.source.equals("web", ignoreCase = true)
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    // Source & Type Badge
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Surface(
                                            color = if (isFromWeb) MaterialTheme.colorScheme.primaryContainer else AccentOrange.copy(alpha = 0.15f),
                                            shape = RoundedCornerShape(6.dp),
                                            modifier = Modifier.padding(end = 6.dp)
                                        ) {
                                            Text(
                                                text = if (isFromWeb) "💻 Web Browser" else "📱 Android Device",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = if (isFromWeb) MaterialTheme.colorScheme.primary else AccentOrange,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }

                                        Surface(
                                            color = MaterialTheme.colorScheme.surfaceVariant,
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                text = item.type.name,
                                                style = MaterialTheme.typography.labelSmall,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }

                                    Text(
                                        text = "${item.formattedSize} • ${item.formattedDate}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                // Content preview
                                if (item.type == ClipboardType.IMAGE || item.type == ClipboardType.FILE) {
                                    val image = remember(item.id) {
                                        if (item.type == ClipboardType.IMAGE) ClipMedia.preview(item)?.asImageBitmap() else null
                                    }
                                    if (image != null) {
                                        Image(
                                            bitmap = image,
                                            contentDescription = item.fileName ?: "Shared image",
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(max = 180.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            if (item.type == ClipboardType.IMAGE) Icons.Default.Image else Icons.Default.Description,
                                            contentDescription = null,
                                            tint = SuccessGreen
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            item.fileName ?: if (item.type == ClipboardType.IMAGE) "Image" else "File",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                } else {
                                    Text(
                                        text = item.content,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontFamily = if (item.content.length > 50 && item.content.contains('\n')) FontFamily.Monospace else FontFamily.Default,
                                        maxLines = 6,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                // Action Buttons
                                Row(
                                    horizontalArrangement = Arrangement.End,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    // A clip with a path is already a file in the Download folder.
                                    if (item.path == null && (item.type == ClipboardType.IMAGE || item.type == ClipboardType.FILE)) {
                                        OutlinedButton(
                                            onClick = {
                                                val saved = try { ClipMedia.saveToDownloads(item) } catch (_: Exception) { null }
                                                Toast.makeText(
                                                    context,
                                                    if (saved != null) "Saved to Download/${saved.name}" else "Could not save this clip",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            },
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                        ) {
                                            Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Save")
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                    }

                                    if (item.type != ClipboardType.FILE) OutlinedButton(
                                        onClick = {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            // The label marks it as already shared, so it is not captured again.
                                            val label = HrmHttpServer.WEB_CLIP_LABEL
                                            val clip = if (item.type == ClipboardType.IMAGE) ClipMedia.imageClip(context, item, label)
                                            else ClipData.newPlainText(label, item.content)
                                            if (clip != null) cm.setPrimaryClip(clip)
                                            Toast.makeText(context, if (clip != null) "Copied to Android clipboard" else "Could not copy this clip", Toast.LENGTH_SHORT).show()
                                        },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Copy")
                                    }

                                    Spacer(modifier = Modifier.width(8.dp))

                                    IconButton(
                                        onClick = {
                                            scope.launch {
                                                clipboardRepository.deleteItem(item.id)
                                            }
                                        },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Large Size Confirmation Dialog
    pendingLargeClip?.let { largeItem ->
        AlertDialog(
            onDismissRequest = { pendingLargeClip = null },
            icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = AccentOrange) },
            title = { Text("Large Clip Detected") },
            text = {
                Text(
                    "The selected content is ${StorageVolumeInfo.formatSize(largeItem.sizeBytes)}.\n" +
                    "Large clips take more bandwidth to sync across local devices.\n\n" +
                    "Do you want to share this clip?"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val item = pendingLargeClip!!
                        pendingLargeClip = null
                        scope.launch {
                            clipboardRepository.addItem(item)
                            Toast.makeText(context, "Large clip shared", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Text("Confirm Share")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingLargeClip = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Clear History Confirmation Dialog
    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Clear Clipboard History?") },
            text = { Text("This will permanently remove all synced clipboard entries from the device.") },
            confirmButton = {
                Button(
                    onClick = {
                        showClearConfirm = false
                        scope.launch {
                            clipboardRepository.clearAll()
                            Toast.makeText(context, "Clipboard history cleared", Toast.LENGTH_SHORT).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Clear All")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

/** Offers the "Send clipboard" button for Quick Settings, on phones where an app may ask for that. */
@Composable
private fun AddTileButton() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("sharing", Context.MODE_PRIVATE) }
    var isAdded by remember { mutableStateOf(prefs.getBoolean("tile_added", false)) }
    if (isAdded) return
    TextButton(onClick = {
        context.getSystemService(StatusBarManager::class.java).requestAddTileService(
            ComponentName(context, SendClipboardTile::class.java),
            context.getString(R.string.send_clipboard),
            android.graphics.drawable.Icon.createWithResource(context, R.drawable.ic_send_clipboard),
            context.mainExecutor
        ) { result ->
            if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED || result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) {
                prefs.edit().putBoolean("tile_added", true).apply()
                isAdded = true
            }
        }
    }) {
        Text("Add \"Send clipboard\" to Quick Settings")
    }
}
