package com.hrm.filemanager.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.hrm.filemanager.data.model.FileCategory
import com.hrm.filemanager.data.model.FileItem
import com.hrm.filemanager.data.repository.AppManagerRepository
import com.hrm.filemanager.data.repository.AppManagerRepositoryImpl
import com.hrm.filemanager.data.repository.ArchiveManager
import com.hrm.filemanager.data.repository.FileManagerRepository
import com.hrm.filemanager.data.repository.FileManagerRepositoryImpl
import com.hrm.filemanager.data.repository.RecycleBinManager
import com.hrm.filemanager.data.repository.StorageAnalyticsRepository
import com.hrm.filemanager.server.ShareConfig
import com.hrm.filemanager.server.ShareForegroundService
import com.hrm.filemanager.server.ShareMode
import com.hrm.filemanager.ui.components.ActiveShareSheet
import com.hrm.filemanager.ui.components.ShareBottomSheet
import com.hrm.filemanager.HrmApplication
import com.hrm.filemanager.ui.screens.ActionHistoryScreen
import com.hrm.filemanager.ui.screens.AgentAccessScreen
import com.hrm.filemanager.ui.screens.AppManagerScreen
import com.hrm.filemanager.ui.screens.ArchiveScreen
import com.hrm.filemanager.ui.screens.BrowserScreen
import com.hrm.filemanager.ui.screens.ClipboardScreen
import com.hrm.filemanager.ui.screens.HomeScreen
import com.hrm.filemanager.ui.screens.ImageViewerScreen
import com.hrm.filemanager.ui.screens.RecycleBinScreen
import com.hrm.filemanager.ui.screens.SearchScreen
import com.hrm.filemanager.ui.screens.RemoteControlScreen
import com.hrm.filemanager.ui.screens.RemoteRequestDialog
import com.hrm.filemanager.ui.screens.SftpShareScreen
import com.hrm.filemanager.ui.screens.StorageAnalyticsScreen
import com.hrm.filemanager.ui.screens.TextEditorScreen
import com.hrm.filemanager.ui.screens.isEditableText
import com.hrm.filemanager.ui.screens.openWithExternalApp
import com.hrm.filemanager.ui.theme.HRMTheme
import java.io.File

class MainActivity : ComponentActivity() {

    companion object {
        /** Opens the dialog that starts Web Manager. */
        const val EXTRA_START_SHARE = "start_share"
    }

    private var askedToShare by mutableStateOf(false)

    private val fileRepository: FileManagerRepository = FileManagerRepositoryImpl()
    private val archiveManager = ArchiveManager()
    private val analyticsRepository = StorageAnalyticsRepository()
    private val recycleBinManager = RecycleBinManager()
    private val appManagerRepository: AppManagerRepository = AppManagerRepositoryImpl()

    private val manageStorageLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        checkPermissionsAndProceed()
    }

    private val runtimePermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        // Permissions granted
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        checkPermissionsAndProceed()
        askedToShare = savedInstanceState == null && intent.getBooleanExtra(EXTRA_START_SHARE, false)

        setContent {
            HRMTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MainAppContent()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        askedToShare = intent.getBooleanExtra(EXTRA_START_SHARE, false)
    }

    override fun onResume() {
        super.onResume()
        // With a sheet or dialog open, that window gets the focus and onWindowFocusChanged stays silent.
        // The clipboard is only readable once a window has focus, hence the short wait.
        window.decorView.postDelayed({ ShareForegroundService.onAppFocused() }, 700)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) ShareForegroundService.onAppFocused()
    }

    private fun checkPermissionsAndProceed() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (!Environment.isExternalStorageManager()) {
                try {
                    val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                        data = Uri.parse("package:$packageName")
                    }
                    manageStorageLauncher.launch(intent)
                } catch (_: Exception) {
                    val intent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                    manageStorageLauncher.launch(intent)
                }
            }
        } else {
            val permissions = mutableListOf(
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            )
            runtimePermissionLauncher.launch(permissions.toTypedArray())
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runtimePermissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
        }
    }

    @Composable
    private fun MainAppContent() {
        val navController = rememberNavController()
        val shareStatus by ShareForegroundService.shareStatus.collectAsState()

        // Share Setup Sheet State
        var shareSetupConfig by remember { mutableStateOf<Pair<String, ShareMode>?>(null) }
        var showActiveShareSheet by remember { mutableStateOf(false) }

        LaunchedEffect(askedToShare) {
            if (!askedToShare) return@LaunchedEffect
            askedToShare = false
            shareSetupConfig = Environment.getExternalStorageDirectory().path to ShareMode.WEB_MANAGER
        }

        RemoteRequestDialog()

        NavHost(navController = navController, startDestination = "home") {
            composable("home") {
                HomeScreen(
                    repository = fileRepository,
                    shareStatus = shareStatus,
                    onNavigateToBrowser = { path, category ->
                        val encodedPath = Uri.encode(path)
                        val catParam = category?.name ?: ""
                        navController.navigate("browser?path=$encodedPath&category=$catParam")
                    },
                    onNavigateToAnalytics = { path ->
                        val encoded = Uri.encode(path)
                        navController.navigate("analytics?path=$encoded")
                    },
                    onNavigateToAppManager = {
                        navController.navigate("app_manager")
                    },
                    onNavigateToRecycleBin = {
                        navController.navigate("recycle_bin")
                    },
                    onNavigateToSearch = {
                        val defaultRoot = fileRepository.getStorageVolumes(this@MainActivity).firstOrNull()?.path ?: "/storage/emulated/0"
                        val encoded = Uri.encode(defaultRoot)
                        navController.navigate("search?root=$encoded")
                    },
                    onNavigateToClipboard = {
                        navController.navigate("clipboard")
                    },
                    onNavigateToActionHistory = {
                        navController.navigate("action_history")
                    },
                    onNavigateToAgents = {
                        navController.navigate("agents")
                    },
                    onNavigateToSftp = {
                        navController.navigate("sftp")
                    },
                    onNavigateToRemote = {
                        navController.navigate("remote")
                    },
                    onRequestQuickShare = { path ->
                        shareSetupConfig = path to ShareMode.QUICK_SHARE
                    },
                    onRequestWebManager = { path ->
                        shareSetupConfig = path to ShareMode.WEB_MANAGER
                    },
                    onViewActiveShare = {
                        showActiveShareSheet = true
                    }
                )
            }

            composable(
                route = "browser?path={path}&category={category}",
                arguments = listOf(
                    navArgument("path") { type = NavType.StringType; defaultValue = "/storage/emulated/0" },
                    navArgument("category") { type = NavType.StringType; defaultValue = "" }
                )
            ) { backStackEntry ->
                val path = backStackEntry.arguments?.getString("path") ?: "/storage/emulated/0"
                val catStr = backStackEntry.arguments?.getString("category") ?: ""
                val category = if (catStr.isNotEmpty()) FileCategory.valueOf(catStr) else null

                BrowserScreen(
                    initialPath = path,
                    initialCategory = category,
                    repository = fileRepository,
                    archiveManager = archiveManager,
                    recycleBinManager = recycleBinManager,
                    shareStatus = shareStatus,
                    onNavigateBack = { navController.popBackStack() },
                    onViewImage = { imgPath ->
                        val encoded = Uri.encode(imgPath)
                        navController.navigate("image_viewer?path=$encoded")
                    },
                    onEditText = { txtPath ->
                        val encoded = Uri.encode(txtPath)
                        navController.navigate("text_editor?path=$encoded")
                    },
                    onOpenArchive = { zipPath -> navController.navigate("archive?path=${Uri.encode(zipPath)}") },
                    onRequestQuickShare = { targetPath ->
                        shareSetupConfig = targetPath to ShareMode.QUICK_SHARE
                    },
                    onRequestWebManager = { targetPath ->
                        shareSetupConfig = targetPath to ShareMode.WEB_MANAGER
                    }
                )
            }

            composable(
                route = "analytics?path={path}",
                arguments = listOf(navArgument("path") { type = NavType.StringType; defaultValue = "/storage/emulated/0" })
            ) { backStackEntry ->
                val path = backStackEntry.arguments?.getString("path") ?: "/storage/emulated/0"

                StorageAnalyticsScreen(
                    rootPath = path,
                    analyticsRepository = analyticsRepository,
                    fileRepository = fileRepository,
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            composable("app_manager") {
                AppManagerScreen(
                    appManagerRepository = appManagerRepository,
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            composable("recycle_bin") {
                RecycleBinScreen(
                    recycleBinManager = recycleBinManager,
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            composable(
                route = "image_viewer?path={path}",
                arguments = listOf(navArgument("path") { type = NavType.StringType })
            ) { backStackEntry ->
                val path = backStackEntry.arguments?.getString("path") ?: ""

                ImageViewerScreen(
                    filePath = path,
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            composable(
                route = "text_editor?path={path}&viewOnly={viewOnly}",
                arguments = listOf(
                    navArgument("path") { type = NavType.StringType },
                    navArgument("viewOnly") { type = NavType.BoolType; defaultValue = false }
                )
            ) { backStackEntry ->
                val path = backStackEntry.arguments?.getString("path") ?: ""

                TextEditorScreen(
                    filePath = path,
                    repository = fileRepository,
                    viewOnly = backStackEntry.arguments?.getBoolean("viewOnly") ?: false,
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            composable(
                route = "search?root={root}",
                arguments = listOf(navArgument("root") { type = NavType.StringType; defaultValue = "/storage/emulated/0" })
            ) { backStackEntry ->
                val root = backStackEntry.arguments?.getString("root") ?: "/storage/emulated/0"

                SearchScreen(
                    rootPath = root,
                    repository = fileRepository,
                    onNavigateBack = { navController.popBackStack() },
                    onFileSelected = { fileItem ->
                        if (fileItem.isDirectory) {
                            val encoded = Uri.encode(fileItem.path)
                            navController.navigate("browser?path=$encoded")
                        } else if (fileItem.fileCategory == FileCategory.IMAGE) {
                            val encoded = Uri.encode(fileItem.path)
                            navController.navigate("image_viewer?path=$encoded")
                        } else if (fileItem.extension == "zip") {
                            navController.navigate("archive?path=${Uri.encode(fileItem.path)}")
                        } else if (isEditableText(fileItem)) {
                            val encoded = Uri.encode(fileItem.path)
                            navController.navigate("text_editor?path=$encoded")
                        } else {
                            openWithExternalApp(this@MainActivity, fileItem.path)
                        }
                    }
                )
            }

            composable(
                route = "archive?path={path}",
                arguments = listOf(navArgument("path") { type = NavType.StringType })
            ) { backStackEntry ->
                ArchiveScreen(
                    archivePath = backStackEntry.arguments?.getString("path") ?: "",
                    onNavigateBack = { navController.popBackStack() },
                    onOpenFile = { path ->
                        val item = FileItem.fromFile(File(path))
                        when {
                            item.fileCategory == FileCategory.IMAGE -> navController.navigate("image_viewer?path=${Uri.encode(path)}")
                            isEditableText(item) -> navController.navigate("text_editor?path=${Uri.encode(path)}&viewOnly=true")
                            else -> openWithExternalApp(this@MainActivity, path)
                        }
                    }
                )
            }

            composable("sftp") {
                SftpShareScreen(onBack = { navController.popBackStack() })
            }

            composable("remote") {
                RemoteControlScreen(
                    onBack = { navController.popBackStack() },
                    onStartWebManager = { shareSetupConfig = Environment.getExternalStorageDirectory().path to ShareMode.WEB_MANAGER }
                )
            }

            composable("clipboard") {
                ClipboardScreen(
                    clipboardRepository = HrmApplication.clipboardRepository,
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            composable("agents") {
                AgentAccessScreen(onBack = { navController.popBackStack() })
            }

            composable("action_history") {
                ActionHistoryScreen(
                    actionLogRepository = HrmApplication.actionLogRepository,
                    onNavigateBack = { navController.popBackStack() }
                )
            }
        }

        // Setup Share Bottom Sheet
        shareSetupConfig?.let { (path, mode) ->
            ShareBottomSheet(
                targetPath = path,
                initialMode = mode,
                onStartShare = { config ->
                    shareSetupConfig = null
                    ShareForegroundService.start(
                        context = this@MainActivity,
                        mode = config.mode,
                        accessMode = config.accessMode,
                        rootPath = config.rootPath,
                        port = config.port,
                        pin = config.pin,
                        autoStopMinutes = config.autoStopMinutes
                    )
                    showActiveShareSheet = true
                },
                onDismiss = { shareSetupConfig = null }
            )
        }

        // Active Share Status Sheet (with QR code and controls)
        if (showActiveShareSheet && shareStatus.isRunning) {
            ActiveShareSheet(
                status = shareStatus,
                onStopShare = {
                    ShareForegroundService.stop(this@MainActivity)
                },
                onDismiss = { showActiveShareSheet = false }
            )
        }
    }
}
