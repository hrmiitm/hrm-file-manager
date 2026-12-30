package com.hrm.filemanager.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.hrm.filemanager.data.model.FileCategory
import com.hrm.filemanager.data.model.FileItem
import com.hrm.filemanager.data.model.SortOption
import com.hrm.filemanager.data.freeName
import com.hrm.filemanager.data.model.OperationProgress
import com.hrm.filemanager.data.repository.ArchiveManager
import com.hrm.filemanager.data.repository.FileManagerRepository
import com.hrm.filemanager.data.repository.RecycleBinManager
import com.hrm.filemanager.server.ShareStatus
import com.hrm.filemanager.ui.components.BreadcrumbBar
import com.hrm.filemanager.ui.components.ConfirmDeleteDialog
import com.hrm.filemanager.ui.components.FileItemGrid
import com.hrm.filemanager.ui.components.FileItemRow
import com.hrm.filemanager.ui.components.FilePropertiesDialog
import com.hrm.filemanager.ui.components.NewFolderDialog
import com.hrm.filemanager.ui.components.RenameDialog
import com.hrm.filemanager.ui.theme.AccentOrange
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    initialPath: String,
    initialCategory: FileCategory? = null,
    repository: FileManagerRepository,
    archiveManager: ArchiveManager,
    recycleBinManager: RecycleBinManager,
    shareStatus: ShareStatus,
    onNavigateBack: () -> Unit,
    onViewImage: (String) -> Unit,
    onEditText: (String) -> Unit,
    onOpenArchive: (String) -> Unit,
    onRequestQuickShare: (String) -> Unit,
    onRequestWebManager: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Saved, so that coming back from a viewer or a ZIP returns to the same folder.
    var currentPath by rememberSaveable { mutableStateOf(initialPath) }
    var files by remember { mutableStateOf<List<FileItem>>(emptyList()) }
    var isGridView by remember { mutableStateOf(false) }
    var showHidden by remember { mutableStateOf(false) }
    var sortOption by remember { mutableStateOf(SortOption.NAME_ASC) }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var moreMenuExpanded by remember { mutableStateOf(false) }

    // Multi-Selection State
    val selectedPaths = remember { mutableStateListOf<String>() }
    val isSelectionMode = selectedPaths.isNotEmpty()

    // Dialog States
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<FileItem?>(null) }
    var propertiesTarget by remember { mutableStateOf<FileItem?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    // Clipboard for Copy / Cut
    var clipboardPaths by remember { mutableStateOf<List<String>>(emptyList()) }
    var isCutOperation by remember { mutableStateOf(false) }

    val loadFiles = {
        scope.launch {
            files = if (initialCategory != null) {
                repository.listCategory(currentPath, initialCategory, showHidden, sortOption)
            } else {
                repository.listFiles(path = currentPath, showHidden = showHidden, sortOption = sortOption)
            }
        }
    }

    LaunchedEffect(currentPath, showHidden, sortOption) {
        loadFiles()
    }

    // Hardware back navigation
    BackHandler {
        val currentFile = File(currentPath)
        val parent = currentFile.parentFile
        if (parent != null && parent.canRead() && currentPath != "/storage/emulated/0" && currentPath != "/") {
            currentPath = parent.absolutePath
        } else {
            onNavigateBack()
        }
    }

    Scaffold(
        topBar = {
            if (isSelectionMode) {
                // Multi-selection Top Bar
                TopAppBar(
                    title = { Text("${selectedPaths.size} selected", fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(onClick = { selectedPaths.clear() }) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "Clear Selection")
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            if (selectedPaths.size == files.size) {
                                selectedPaths.clear()
                            } else {
                                selectedPaths.clear()
                                selectedPaths.addAll(files.map { it.path })
                            }
                        }) {
                            Icon(Icons.Default.SelectAll, contentDescription = "Select All")
                        }
                        IconButton(onClick = {
                            clipboardPaths = selectedPaths.toList()
                            isCutOperation = false
                            selectedPaths.clear()
                            Toast.makeText(context, "Copied ${clipboardPaths.size} item(s)", Toast.LENGTH_SHORT).show()
                        }) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy")
                        }
                        IconButton(onClick = {
                            clipboardPaths = selectedPaths.toList()
                            isCutOperation = true
                            selectedPaths.clear()
                            Toast.makeText(context, "Cut ${clipboardPaths.size} item(s)", Toast.LENGTH_SHORT).show()
                        }) {
                            Icon(Icons.Default.ContentCut, contentDescription = "Cut")
                        }
                        IconButton(onClick = {
                            val zipPath = "$currentPath/archive_${System.currentTimeMillis()}.zip"
                            scope.launch {
                                var error: String? = null
                                archiveManager.createZip(selectedPaths.toList(), zipPath).collectLatest {
                                    if (it is OperationProgress.Error) error = it.message
                                }
                                selectedPaths.clear()
                                loadFiles()
                                Toast.makeText(context, error ?: "Archive created", Toast.LENGTH_SHORT).show()
                            }
                        }) {
                            Icon(Icons.Default.FolderZip, contentDescription = "Compress to ZIP")
                        }
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    )
                )
            } else {
                // Standard Top Bar
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = when {
                                    initialCategory != null -> categoryTitle(initialCategory)
                                    currentPath == "/storage/emulated/0" -> "Internal Storage"
                                    else -> File(currentPath).name.ifEmpty { "Files" }
                                },
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${files.size} items",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = {
                            val parent = File(currentPath).parentFile
                            if (parent != null && parent.canRead() && currentPath != "/storage/emulated/0") {
                                currentPath = parent.absolutePath
                            } else {
                                onNavigateBack()
                            }
                        }) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        // View mode toggle
                        IconButton(onClick = { isGridView = !isGridView }) {
                            Icon(
                                imageVector = if (isGridView) Icons.Default.ViewList else Icons.Default.GridView,
                                contentDescription = "Toggle Grid/List"
                            )
                        }

                        // Instant Quick Share on current folder
                        IconButton(onClick = { onRequestQuickShare(currentPath) }) {
                            Icon(Icons.Default.Share, contentDescription = "Quick Share", tint = MaterialTheme.colorScheme.primary)
                        }

                        // Web Manager on current folder
                        IconButton(onClick = { onRequestWebManager(currentPath) }) {
                            Icon(Icons.Default.Public, contentDescription = "Web Manager", tint = AccentOrange)
                        }

                        // Sort Menu
                        Box {
                            IconButton(onClick = { sortMenuExpanded = true }) {
                                Icon(Icons.Default.Sort, contentDescription = "Sort")
                            }
                            DropdownMenu(
                                expanded = sortMenuExpanded,
                                onDismissRequest = { sortMenuExpanded = false }
                            ) {
                                DropdownMenuItem(text = { Text("Name (A to Z)") }, onClick = { sortOption = SortOption.NAME_ASC; sortMenuExpanded = false })
                                DropdownMenuItem(text = { Text("Name (Z to A)") }, onClick = { sortOption = SortOption.NAME_DESC; sortMenuExpanded = false })
                                DropdownMenuItem(text = { Text("Date (Newest first)") }, onClick = { sortOption = SortOption.DATE_DESC; sortMenuExpanded = false })
                                DropdownMenuItem(text = { Text("Date (Oldest first)") }, onClick = { sortOption = SortOption.DATE_ASC; sortMenuExpanded = false })
                                DropdownMenuItem(text = { Text("Size (Largest first)") }, onClick = { sortOption = SortOption.SIZE_DESC; sortMenuExpanded = false })
                                DropdownMenuItem(text = { Text("Size (Smallest first)") }, onClick = { sortOption = SortOption.SIZE_ASC; sortMenuExpanded = false })
                            }
                        }

                        // More Menu (Hidden files, Refresh)
                        Box {
                            IconButton(onClick = { moreMenuExpanded = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "More")
                            }
                            DropdownMenu(
                                expanded = moreMenuExpanded,
                                onDismissRequest = { moreMenuExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text(if (showHidden) "Hide Hidden Files" else "Show Hidden Files") },
                                    leadingIcon = {
                                        Icon(if (showHidden) Icons.Default.VisibilityOff else Icons.Default.Visibility, contentDescription = null)
                                    },
                                    onClick = { showHidden = !showHidden; moreMenuExpanded = false }
                                )
                                DropdownMenuItem(
                                    text = { Text("Refresh") },
                                    leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null) },
                                    onClick = { loadFiles(); moreMenuExpanded = false }
                                )
                            }
                        }
                    }
                )
            }
        },
        floatingActionButton = {
            if (clipboardPaths.isNotEmpty()) {
                FloatingActionButton(
                    onClick = {
                        scope.launch {
                            if (isCutOperation) {
                                repository.moveFiles(clipboardPaths, currentPath).collectLatest {}
                            } else {
                                repository.copyFiles(clipboardPaths, currentPath).collectLatest {}
                            }
                            clipboardPaths = emptyList()
                            loadFiles()
                            Toast.makeText(context, "Pasted items successfully", Toast.LENGTH_SHORT).show()
                        }
                    },
                    containerColor = MaterialTheme.colorScheme.primary
                ) {
                    Row(modifier = Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Paste (${clipboardPaths.size})")
                    }
                }
            } else {
                FloatingActionButton(
                    onClick = { showNewFolderDialog = true },
                    containerColor = MaterialTheme.colorScheme.primary
                ) {
                    Icon(Icons.Default.CreateNewFolder, contentDescription = "New Folder")
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Interactive Breadcrumb Navigation Bar
            BreadcrumbBar(
                currentPath = currentPath,
                rootPath = "/storage/emulated/0",
                onNavigate = { currentPath = it }
            )

            if (files.isEmpty()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Text(
                        text = "This folder is empty",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else if (isGridView) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 100.dp),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(files) { item ->
                        val isSelected = selectedPaths.contains(item.path)
                        FileItemGrid(
                            item = item,
                            isSelected = isSelected,
                            isSelectionMode = isSelectionMode,
                            onClick = {
                                if (isSelectionMode) {
                                    if (isSelected) selectedPaths.remove(item.path) else selectedPaths.add(item.path)
                                } else {
                                    handleItemClick(item, onOpenDir = { currentPath = it.path }, onViewImage, onEditText, onOpenArchive, context)
                                }
                            },
                            onLongClick = {
                                if (!selectedPaths.contains(item.path)) selectedPaths.add(item.path)
                            }
                        )
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(files) { item ->
                        val isSelected = selectedPaths.contains(item.path)
                        FileItemRow(
                            item = item,
                            isSelected = isSelected,
                            isSelectionMode = isSelectionMode,
                            onClick = {
                                if (isSelectionMode) {
                                    if (isSelected) selectedPaths.remove(item.path) else selectedPaths.add(item.path)
                                } else {
                                    handleItemClick(item, onOpenDir = { currentPath = it.path }, onViewImage, onEditText, onOpenArchive, context)
                                }
                            },
                            onLongClick = {
                                if (!selectedPaths.contains(item.path)) selectedPaths.add(item.path)
                            },
                            onShare = { shareFileIntent(context, item.path) },
                            onRename = { renameTarget = item },
                            onDuplicate = {
                                scope.launch {
                                    repository.duplicate(item.path)
                                    loadFiles()
                                }
                            },
                            onDelete = {
                                scope.launch {
                                    recycleBinManager.moveToTrash(item.path)
                                    loadFiles()
                                    Toast.makeText(context, "Moved to Recycle Bin", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onProperties = { propertiesTarget = item },
                            onCompress = {
                                scope.launch {
                                    val zipDest = File("${item.path}.zip").freeName().path
                                    var error: String? = null
                                    archiveManager.createZip(listOf(item.path), zipDest).collectLatest {
                                        if (it is OperationProgress.Error) error = it.message
                                    }
                                    loadFiles()
                                    Toast.makeText(context, error ?: "Compressed to ZIP", Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    // Dialogs
    if (showNewFolderDialog) {
        NewFolderDialog(
            onConfirm = { name ->
                showNewFolderDialog = false
                scope.launch {
                    repository.createFolder(currentPath, name)
                    loadFiles()
                }
            },
            onDismiss = { showNewFolderDialog = false }
        )
    }

    renameTarget?.let { target ->
        RenameDialog(
            currentName = target.name,
            onConfirm = { newName ->
                renameTarget = null
                scope.launch {
                    repository.rename(target.path, newName)
                    loadFiles()
                }
            },
            onDismiss = { renameTarget = null }
        )
    }

    propertiesTarget?.let { target ->
        FilePropertiesDialog(
            item = target,
            repository = repository,
            onDismiss = { propertiesTarget = null }
        )
    }

    if (showDeleteConfirm) {
        ConfirmDeleteDialog(
            itemCount = selectedPaths.size,
            onConfirm = {
                showDeleteConfirm = false
                scope.launch {
                    for (p in selectedPaths) {
                        recycleBinManager.moveToTrash(p)
                    }
                    selectedPaths.clear()
                    loadFiles()
                    Toast.makeText(context, "Moved to Recycle Bin", Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { showDeleteConfirm = false }
        )
    }
}

private fun handleItemClick(
    item: FileItem,
    onOpenDir: (FileItem) -> Unit,
    onViewImage: (String) -> Unit,
    onEditText: (String) -> Unit,
    onOpenArchive: (String) -> Unit,
    context: Context
) {
    if (item.isDirectory) {
        onOpenDir(item)
    } else {
        when (item.fileCategory) {
            FileCategory.IMAGE -> onViewImage(item.path)
            FileCategory.ARCHIVE -> if (item.extension == "zip") onOpenArchive(item.path) else openWithExternalApp(context, item.path)
            FileCategory.CODE, FileCategory.DOCUMENT -> {
                if (isEditableText(item)) {
                    onEditText(item.path)
                } else {
                    openWithExternalApp(context, item.path)
                }
            }
            else -> openWithExternalApp(context, item.path)
        }
    }
}

/** Text formats the built-in editor can open and save without damaging them (unlike PDF or DOCX). */
internal fun isEditableText(item: FileItem): Boolean =
    item.extension in setOf(
        "txt", "log", "md", "csv", "json", "xml", "yaml", "yml", "ini", "conf", "properties", "srt",
        "kt", "kts", "java", "py", "js", "ts", "html", "css", "c", "cpp", "h", "sh", "sql", "php"
    )

internal fun openWithExternalApp(context: Context, path: String) {
    try {
        val file = File(path)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, context.contentResolver.getType(uri) ?: "*/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Open with"))
    } catch (e: Exception) {
        Toast.makeText(context, "Unable to open file: ${e.message}", Toast.LENGTH_SHORT).show()
    }
}

private fun shareFileIntent(context: Context, path: String) {
    try {
        val file = File(path)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = context.contentResolver.getType(uri) ?: "*/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share via"))
    } catch (e: Exception) {
        Toast.makeText(context, "Cannot share: ${e.message}", Toast.LENGTH_SHORT).show()
    }
}

private fun categoryTitle(category: FileCategory): String = when (category) {
    FileCategory.IMAGE -> "Images"
    FileCategory.VIDEO -> "Videos"
    FileCategory.AUDIO -> "Audio"
    FileCategory.DOCUMENT -> "Documents"
    FileCategory.ARCHIVE -> "Archives"
    FileCategory.APK -> "APKs"
    else -> category.name.lowercase().replaceFirstChar { it.uppercase() }
}
