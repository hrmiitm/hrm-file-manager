package com.hrm.filemanager.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.SdCard
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hrm.filemanager.data.model.FileCategory
import com.hrm.filemanager.data.model.FileItem
import com.hrm.filemanager.data.model.StorageVolumeInfo
import com.hrm.filemanager.data.repository.FileManagerRepository
import com.hrm.filemanager.ui.components.FileCategoryIcons
import com.hrm.filemanager.server.ShareStatus
import com.hrm.filemanager.ui.theme.AccentOrange
import com.hrm.filemanager.ui.theme.CategoryApk
import com.hrm.filemanager.ui.theme.CategoryArchive
import com.hrm.filemanager.ui.theme.CategoryAudio
import com.hrm.filemanager.ui.theme.CategoryDoc
import com.hrm.filemanager.ui.theme.CategoryImage
import com.hrm.filemanager.ui.theme.CategoryVideo
import com.hrm.filemanager.ui.theme.SuccessGreen
import java.io.File

data class CategoryItem(
    val title: String,
    val category: FileCategory?,
    val icon: ImageVector,
    val color: Color
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    repository: FileManagerRepository,
    shareStatus: ShareStatus,
    onNavigateToBrowser: (path: String, category: FileCategory?) -> Unit,
    onNavigateToAnalytics: (path: String) -> Unit,
    onNavigateToAppManager: () -> Unit,
    onNavigateToRecycleBin: () -> Unit,
    onNavigateToSearch: () -> Unit,
    onNavigateToClipboard: () -> Unit = {},
    onNavigateToActionHistory: () -> Unit = {},
    onNavigateToAgents: () -> Unit = {},
    onNavigateToSftp: () -> Unit = {},
    onNavigateToRemote: () -> Unit = {},
    onRequestQuickShare: (path: String) -> Unit,
    onRequestWebManager: (path: String) -> Unit,
    onViewActiveShare: () -> Unit
) {
    val context = LocalContext.current
    var volumes by remember { mutableStateOf<List<StorageVolumeInfo>>(emptyList()) }
    var recentFiles by remember { mutableStateOf<List<FileItem>>(emptyList()) }

    LaunchedEffect(Unit) {
        volumes = repository.getStorageVolumes(context)
        val defaultRoot = volumes.firstOrNull()?.path ?: "/storage/emulated/0"
        recentFiles = repository.recentFiles(defaultRoot, limit = 10)
    }

    val defaultRoot = volumes.firstOrNull()?.path ?: "/storage/emulated/0"

    val categories = listOf(
        CategoryItem("Images", FileCategory.IMAGE, Icons.Default.Image, CategoryImage),
        CategoryItem("Videos", FileCategory.VIDEO, Icons.Default.VideoFile, CategoryVideo),
        CategoryItem("Audio", FileCategory.AUDIO, Icons.Default.AudioFile, CategoryAudio),
        CategoryItem("Docs", FileCategory.DOCUMENT, Icons.Default.Description, CategoryDoc),
        CategoryItem("Archives", FileCategory.ARCHIVE, Icons.Default.FolderZip, CategoryArchive),
        CategoryItem("APKs", FileCategory.APK, Icons.Default.Android, CategoryApk)
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.size(36.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Folder, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                            }
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text("HRM File Manager", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text("Fast • LAN Share • Modern", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onNavigateToSearch) {
                        Icon(Icons.Default.Search, contentDescription = "Search")
                    }
                    IconButton(onClick = { onRequestQuickShare(defaultRoot) }) {
                        Icon(Icons.Default.Share, contentDescription = "Quick Share", tint = MaterialTheme.colorScheme.primary)
                    }
                    IconButton(onClick = { onRequestWebManager(defaultRoot) }) {
                        Icon(Icons.Default.Public, contentDescription = "Web Manager", tint = AccentOrange)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Live Server Pill if active
            if (shareStatus.isRunning) {
                item {
                    Card(
                        onClick = onViewActiveShare,
                        colors = CardDefaults.cardColors(containerColor = SuccessGreen.copy(alpha = 0.15f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(SuccessGreen)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Active LAN Share: ${shareStatus.url}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = SuccessGreen
                                )
                                Text(
                                    text = "Tap to view QR code & access options",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // Storage Volumes Cards
            item {
                Text("Storage", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    volumes.forEach { volume ->
                        Card(
                            onClick = { onNavigateToBrowser(volume.path, null) },
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = if (volume.isRemovable) Icons.Default.SdCard else Icons.Default.PhoneAndroid,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(24.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(volume.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    }
                                    Text(
                                        "${volume.formattedFree} free / ${volume.formattedTotal}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(modifier = Modifier.height(12.dp))
                                LinearProgressIndicator(
                                    progress = { volume.usedPercentage / 100f },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(4.dp)),
                                    color = if (volume.usedPercentage > 90) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }

            // Fast LAN Sharing Quick Launch Banner
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Card(
                        onClick = { onRequestQuickShare(defaultRoot) },
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Icon(Icons.Default.Share, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("📡 Quick Share", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("Instant HTTP server on :2026", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    Card(
                        onClick = { onRequestWebManager(defaultRoot) },
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = AccentOrange.copy(alpha = 0.15f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Icon(Icons.Default.Public, contentDescription = null, tint = AccentOrange, modifier = Modifier.size(28.dp))
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("🌐 Web Manager", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("Full Web App on :2027", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            // Categories Grid
            item {
                Text("Categories", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.height(180.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(categories) { cat ->
                        Card(
                            onClick = { onNavigateToBrowser(defaultRoot, cat.category) },
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(12.dp)
                            ) {
                                Surface(
                                    color = cat.color.copy(alpha = 0.15f),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(cat.icon, contentDescription = null, tint = cat.color, modifier = Modifier.size(20.dp))
                                    }
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(cat.title, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            // Tools Section: Storage Analytics, App Manager, Recycle Bin
            item {
                Text("Tools & Management", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ToolButton(
                        title = "Analytics",
                        icon = Icons.Default.Analytics,
                        color = MaterialTheme.colorScheme.primary,
                        onClick = { onNavigateToAnalytics(defaultRoot) },
                        modifier = Modifier.weight(1f)
                    )
                    ToolButton(
                        title = "Apps",
                        icon = Icons.Default.Android,
                        color = CategoryApk,
                        onClick = onNavigateToAppManager,
                        modifier = Modifier.weight(1f)
                    )
                    ToolButton(
                        title = "Recycle Bin",
                        icon = Icons.Default.Delete,
                        color = MaterialTheme.colorScheme.error,
                        onClick = onNavigateToRecycleBin,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ToolButton(
                        title = "Clipboard",
                        icon = Icons.Default.ContentPaste,
                        color = AccentOrange,
                        onClick = onNavigateToClipboard,
                        modifier = Modifier.weight(1f)
                    )
                    ToolButton(
                        title = "Activity Log",
                        icon = Icons.Default.History,
                        color = MaterialTheme.colorScheme.primary,
                        onClick = onNavigateToActionHistory,
                        modifier = Modifier.weight(1f)
                    )
                    ToolButton(
                        title = "SFTP Share",
                        icon = Icons.Default.Computer,
                        color = SuccessGreen,
                        onClick = onNavigateToSftp,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ToolButton(
                        title = "AI Agents",
                        icon = Icons.Default.SmartToy,
                        color = CategoryVideo,
                        onClick = onNavigateToAgents,
                        modifier = Modifier.weight(1f)
                    )
                    ToolButton(
                        title = "Remote Control",
                        icon = Icons.Default.ScreenShare,
                        color = SuccessGreen,
                        onClick = onNavigateToRemote,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.weight(1f))
                }
            }

            // Recent Files
            item {
                Text("Recent Files", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
            }

            items(recentFiles) { file ->
                Card(
                    onClick = {
                        onNavigateToBrowser(File(file.path).parent ?: defaultRoot, null)
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(10.dp)
                    ) {
                        Surface(
                            color = FileCategoryIcons.getColor(file.fileCategory).copy(alpha = 0.15f),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.size(34.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    FileCategoryIcons.getIcon(file.fileCategory),
                                    contentDescription = null,
                                    tint = FileCategoryIcons.getColor(file.fileCategory),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(file.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1)
                            Text("${file.formattedSize} • ${file.formattedDate}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun ToolButton(
    title: String,
    icon: ImageVector,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = modifier
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
        ) {
            Surface(
                color = color.copy(alpha = 0.15f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.size(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(title, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
        }
    }
}
