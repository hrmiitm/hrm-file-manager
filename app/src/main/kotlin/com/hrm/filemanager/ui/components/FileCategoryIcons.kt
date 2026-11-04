package com.hrm.filemanager.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.hrm.filemanager.data.model.FileCategory
import com.hrm.filemanager.ui.theme.AccentOrange
import com.hrm.filemanager.ui.theme.CategoryApk
import com.hrm.filemanager.ui.theme.CategoryArchive
import com.hrm.filemanager.ui.theme.CategoryAudio
import com.hrm.filemanager.ui.theme.CategoryCode
import com.hrm.filemanager.ui.theme.CategoryDoc
import com.hrm.filemanager.ui.theme.CategoryImage
import com.hrm.filemanager.ui.theme.CategoryVideo

object FileCategoryIcons {
    fun getIcon(category: FileCategory): ImageVector = when (category) {
        FileCategory.DIRECTORY -> Icons.Default.Folder
        FileCategory.IMAGE -> Icons.Default.Image
        FileCategory.VIDEO -> Icons.Default.VideoFile
        FileCategory.AUDIO -> Icons.Default.AudioFile
        FileCategory.DOCUMENT -> Icons.Default.Description
        FileCategory.ARCHIVE -> Icons.Default.FolderZip
        FileCategory.APK -> Icons.Default.Android
        FileCategory.CODE -> Icons.Default.Code
        FileCategory.OTHER -> Icons.Default.InsertDriveFile
    }

    fun getColor(category: FileCategory): Color = when (category) {
        FileCategory.DIRECTORY -> AccentOrange
        FileCategory.IMAGE -> CategoryImage
        FileCategory.VIDEO -> CategoryVideo
        FileCategory.AUDIO -> CategoryAudio
        FileCategory.DOCUMENT -> CategoryDoc
        FileCategory.ARCHIVE -> CategoryArchive
        FileCategory.APK -> CategoryApk
        FileCategory.CODE -> CategoryCode
        FileCategory.OTHER -> Color(0xFF78909C)
    }
}

