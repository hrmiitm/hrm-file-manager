package com.hrm.filemanager.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hrm.filemanager.data.ZipTools
import com.hrm.filemanager.data.model.FileCategory
import com.hrm.filemanager.data.model.FileItem
import com.hrm.filemanager.data.model.StorageVolumeInfo
import com.hrm.filemanager.ui.components.FileCategoryIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Shows what is inside a ZIP, opens single files from it, and extracts one item or everything. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArchiveScreen(
    archivePath: String,
    onNavigateBack: () -> Unit,
    onOpenFile: (path: String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val archive = remember(archivePath) { File(archivePath) }

    var folder by remember { mutableStateOf("") }
    var items by remember { mutableStateOf<List<ZipTools.Item>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    var currentFile by remember { mutableStateOf("") }

    LaunchedEffect(archivePath, folder) {
        items = null
        try {
            items = withContext(Dispatchers.IO) { ZipTools.list(archive, folder) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Could not open this archive"
        }
    }

    fun goUp() {
        if (folder.isEmpty()) onNavigateBack() else folder = folder.substringBeforeLast('/', "")
    }
    BackHandler { goUp() }

    fun extract(target: File, paths: List<String>?, onDone: (List<File>) -> Unit) {
        progress = 0f
        currentFile = ""
        job = scope.launch {
            try {
                val created = withContext(Dispatchers.IO) {
                    ZipTools.extract(archive, target, paths) { done, total, current ->
                        progress = if (total > 0) done.toFloat() / total else 0f
                        currentFile = current
                        isActive
                    }
                }
                onDone(created)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, e.message ?: "Extraction failed", Toast.LENGTH_LONG).show()
            } finally {
                job = null
            }
        }
    }

    fun extractHere(paths: List<String>?) {
        val target = archive.parentFile ?: return
        extract(target, paths) { created ->
            Toast.makeText(context, "Extracted to ${created.first().name}", Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            if (folder.isEmpty()) archive.name else folder.substringAfterLast('/'),
                            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            items?.let { "${it.size} items in archive" } ?: "Archive",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { goUp() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        bottomBar = {
            if (error == null) {
                Button(
                    onClick = { extractHere(if (folder.isEmpty()) null else listOf(folder)) },
                    enabled = !items.isNullOrEmpty(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                        .height(52.dp)
                ) {
                    Icon(Icons.Default.Unarchive, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (folder.isEmpty()) "Extract all" else "Extract this folder")
                }
            }
        }
    ) { innerPadding ->
        val list = items
        if (error != null || list == null) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                if (error != null) Text(error!!) else CircularProgressIndicator()
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxSize().padding(innerPadding)
            ) {
                items(list, key = { it.path }) { item ->
                    ArchiveRow(
                        item = item,
                        onClick = {
                            if (item.isDirectory) {
                                folder = item.path
                            } else {
                                // Unpack only this file, to a temporary copy, and open that.
                                val temp = File(context.cacheDir, "opened").apply { deleteRecursively(); mkdirs() }
                                extract(temp, listOf(item.path)) { onOpenFile(it.first().path) }
                            }
                        },
                        onExtract = { extractHere(listOf(item.path)) }
                    )
                }
            }
        }
    }

    if (job != null) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Extracting…") },
            text = {
                Column {
                    Text(currentFile, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = { TextButton(onClick = { job?.cancel() }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun ArchiveRow(item: ZipTools.Item, onClick: () -> Unit, onExtract: () -> Unit) {
    val category = remember(item.path) {
        if (item.isDirectory) FileCategory.DIRECTORY else FileItem.fromFile(File(item.name)).fileCategory
    }
    Card(
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 14.dp)) {
            Icon(FileCategoryIcons.getIcon(category), contentDescription = null, tint = FileCategoryIcons.getColor(category))
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f).padding(vertical = 10.dp)) {
                Text(item.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (item.isDirectory) "${item.itemCount} items" else StorageVolumeInfo.formatSize(item.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onExtract) {
                Icon(Icons.Default.Unarchive, contentDescription = "Extract ${item.name}", tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}
