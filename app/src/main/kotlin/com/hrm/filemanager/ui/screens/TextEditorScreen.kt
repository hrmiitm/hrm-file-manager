package com.hrm.filemanager.ui.screens

import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hrm.filemanager.data.repository.FileManagerRepository
import kotlinx.coroutines.launch
import java.io.File

private const val MAX_EDITABLE_CHARS = 100_000

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextEditorScreen(
    filePath: String,
    repository: FileManagerRepository,
    /** For temporary copies, such as a file opened from a ZIP, where edits would be lost. */
    viewOnly: Boolean = false,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val file = remember(filePath) { File(filePath) }

    var content by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(true) }
    // Only the first MAX_EDITABLE_CHARS are loaded, so saving a longer file would cut off the rest.
    val isTooLargeToEdit = remember(filePath) { file.length() > MAX_EDITABLE_CHARS }
    var isReadOnly by remember(filePath) { mutableStateOf(viewOnly || isTooLargeToEdit) }
    var isModified by remember { mutableStateOf(false) }

    LaunchedEffect(filePath) {
        isLoading = true
        content = repository.readFileText(filePath, MAX_EDITABLE_CHARS)
        isLoading = false
    }

    val verticalScroll = rememberScrollState()
    val horizontalScroll = rememberScrollState()

    val lineCount = remember(content) {
        content.count { it == '\n' } + 1
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(file.name + if (isModified) " *" else "", fontWeight = FontWeight.Bold)
                        Text(if (isTooLargeToEdit) "Preview only • too large to edit" else if (viewOnly) "Preview only • extract it to edit" else "$lineCount lines • ${file.length()} bytes", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { isReadOnly = !isReadOnly }, enabled = !viewOnly && !isTooLargeToEdit) {
                        Icon(if (isReadOnly) Icons.Default.Lock else Icons.Default.Edit, contentDescription = "Toggle Read-Only")
                    }
                    if (!isReadOnly) {
                        IconButton(onClick = {
                            scope.launch {
                                val res = repository.writeFileText(filePath, content)
                                res.onSuccess {
                                    isModified = false
                                    Toast.makeText(context, "Saved successfully", Toast.LENGTH_SHORT).show()
                                }.onFailure {
                                    Toast.makeText(context, "Save failed: ${it.message}", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }) {
                            Icon(Icons.Default.Save, contentDescription = "Save", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        if (isLoading) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                CircularProgressIndicator()
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                // Line numbers gutter
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxHeight()
                ) {
                    Column(
                        modifier = Modifier
                            .verticalScroll(verticalScroll)
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.End
                    ) {
                        // One Text for all numbers: separate ones are shorter than the lines beside them.
                        val numbers = remember(lineCount) { (1..lineCount).joinToString("\n") }
                        Text(
                            text = numbers,
                            style = TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                lineHeight = 20.sp,
                                textAlign = TextAlign.End
                            )
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                // Text Editor Area
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(verticalScroll)
                        .horizontalScroll(horizontalScroll)
                        .padding(vertical = 8.dp)
                ) {
                    BasicTextField(
                        value = content,
                        onValueChange = {
                            if (!isReadOnly) {
                                content = it
                                isModified = true
                            }
                        },
                        readOnly = isReadOnly,
                        textStyle = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onBackground,
                            lineHeight = 20.sp
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}

