package com.hrm.filemanager.data.repository

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import com.hrm.filemanager.data.model.StorageVolumeInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Metadata representation of an installed application on the device.
 */
data class InstalledAppInfo(
    val packageName: String,
    val appName: String,
    val versionName: String,
    val versionCode: Long,
    val apkPath: String,
    val apkSize: Long,
    val installTime: Long,
    val updateTime: Long,
    val isSystemApp: Boolean
) {
    val formattedSize: String
        get() = StorageVolumeInfo.formatSize(apkSize)

    val formattedInstallTime: String
        get() = SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(installTime))

    val formattedUpdateTime: String
        get() = SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(updateTime))
}

/**
 * Interface for application management, querying installed apps, and APK extraction/backups.
 */
interface AppManagerRepository {

    /**
     * Retrieves all installed applications (system and user installed) on the device.
     */
    suspend fun getInstalledApps(context: Context): List<InstalledAppInfo>

    /**
     * Backs up the base APK of an application into [targetDir].
     *
     * @return Result containing the absolute path of the backed-up APK file
     */
    suspend fun backupApk(context: Context, packageName: String, targetDir: String): Result<String>

    companion object {
        operator fun invoke(): AppManagerRepository = AppManagerRepositoryImpl()
    }
}

/**
 * Implementation of [AppManagerRepository] utilizing Android PackageManager and streaming I/O.
 */
class AppManagerRepositoryImpl : AppManagerRepository {

    override suspend fun getInstalledApps(context: Context): List<InstalledAppInfo> = withContext(Dispatchers.IO) {
        val list = mutableListOf<InstalledAppInfo>()
        val pm = context.packageManager

        try {
            val packages: List<PackageInfo> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledPackages(0)
            }

            for (pkg in packages) {
                val appInfo = pkg.applicationInfo ?: continue
                val name = appInfo.loadLabel(pm).toString().trim().ifEmpty { pkg.packageName }
                val apkFile = File(appInfo.sourceDir)
                val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0

                val vCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    pkg.longVersionCode
                } else {
                    @Suppress("DEPRECATION")
                    pkg.versionCode.toLong()
                }

                list.add(
                    InstalledAppInfo(
                        packageName = pkg.packageName,
                        appName = name,
                        versionName = pkg.versionName ?: "1.0",
                        versionCode = vCode,
                        apkPath = appInfo.sourceDir,
                        apkSize = if (apkFile.exists()) apkFile.length() else 0L,
                        installTime = pkg.firstInstallTime,
                        updateTime = pkg.lastUpdateTime,
                        isSystemApp = isSystem
                    )
                )
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        list.sortedWith(compareBy({ it.isSystemApp }, { it.appName.lowercase(Locale.ROOT) }))
    }

    override suspend fun backupApk(
        context: Context,
        packageName: String,
        targetDir: String
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val pm = context.packageManager
            val pkg = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }

            val appInfo = pkg.applicationInfo ?: return@withContext Result.failure(IllegalStateException("Application info not available"))
            val srcFile = File(appInfo.sourceDir)
            if (!srcFile.exists()) {
                return@withContext Result.failure(IllegalStateException("Source APK file not found at ${appInfo.sourceDir}"))
            }

            val appName = appInfo.loadLabel(pm).toString().trim().ifEmpty { packageName }
            val safeAppName = appName.replace(Regex("[^a-zA-Z0-9.-]"), "_")
            val versionName = pkg.versionName ?: "1.0"

            val targetFolder = File(targetDir)
            if (!targetFolder.exists()) {
                targetFolder.mkdirs()
            }

            val baseFileName = "${safeAppName}_v$versionName.apk"
            val destFile = resolveCollision(File(targetFolder, baseFileName))

            val buffer = ByteArray(64 * 1024)
            FileInputStream(srcFile).use { input ->
                FileOutputStream(destFile).use { output ->
                    var len: Int
                    while (input.read(buffer).also { len = it } > 0) {
                        output.write(buffer, 0, len)
                    }
                }
            }

            Result.success(destFile.absolutePath)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun resolveCollision(file: File): File {
        if (!file.exists()) return file
        val parent = file.parentFile
        val baseName = file.nameWithoutExtension
        val ext = if (file.extension.isNotEmpty()) ".${file.extension}" else ""
        var count = 1
        var candidate = File(parent, "$baseName ($count)$ext")
        while (candidate.exists()) {
            count++
            candidate = File(parent, "$baseName ($count)$ext")
        }
        return candidate
    }
}
