package com.hrm.filemanager.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import java.io.File
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hrm.filemanager.data.model.FileItem
import com.hrm.filemanager.data.repository.FileManagerRepository

@Composable
fun FilePropertiesDialog(
    item: FileItem,
    repository: FileManagerRepository,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var md5Hash by remember { mutableStateOf<String?>(null) }
    var sha256Hash by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(item.path) {
        if (!item.isDirectory) {
            md5Hash = repository.getFileChecksum(item.path, "MD5")
            sha256Hash = repository.getFileChecksum(item.path, "SHA-256")
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = "File Properties", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                PropertyRow("Name", item.name)
                PropertyRow("Path", item.path)
                PropertyRow("Size", "${item.formattedSize} (${item.size} bytes)")
                PropertyRow("Modified", item.formattedDate)
                val permissions = remember(item.path) {
                    val file = File(item.path)
                    "Read: ${if (file.canRead()) "Yes" else "No"} • Write: ${if (file.canWrite()) "Yes" else "No"}"
                }
                PropertyRow("Permissions", permissions)

                if (!item.isDirectory) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Checksums",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(4.dp))

                    ChecksumRow(
                        label = "MD5",
                        hash = md5Hash,
                        onCopy = { copyToClipboard(context, "MD5 Hash", it) }
                    )

                    ChecksumRow(
                        label = "SHA-256",
                        hash = sha256Hash,
                        onCopy = { copyToClipboard(context, "SHA-256 Hash", it) }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
        shape = RoundedCornerShape(16.dp)
    )
}

@Composable
private fun PropertyRow(label: String, value: String) {
    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun ChecksumRow(label: String, hash: String?, onCopy: (String) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (hash == null) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            } else {
                Text(
                    text = hash,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
        }
        if (hash != null) {
            IconButton(onClick = { onCopy(hash) }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.ContentCopy, contentDescription = "Copy", modifier = Modifier.size(14.dp))
            }
        }
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "$label copied", Toast.LENGTH_SHORT).show()
}

