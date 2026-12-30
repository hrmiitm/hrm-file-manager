package com.hrm.filemanager.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hrm.filemanager.server.AccessMode
import com.hrm.filemanager.server.ShareConfig
import com.hrm.filemanager.server.ShareMode
import com.hrm.filemanager.ui.theme.AccentOrange

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareBottomSheet(
    targetPath: String,
    initialMode: ShareMode = ShareMode.QUICK_SHARE,
    onStartShare: (ShareConfig) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var selectedMode by remember { mutableStateOf(initialMode) }
    var selectedAccessMode by remember { mutableStateOf(AccessMode.READ_ONLY) }
    var portText by remember { mutableStateOf(if (initialMode == ShareMode.QUICK_SHARE) "2026" else "2027") }
    var enablePin by remember { mutableStateOf(false) }
    var pinText by remember { mutableStateOf("") }
    var autoStopMinutes by remember { mutableIntStateOf(0) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 16.dp)
        ) {
            Text(
                text = "Share Over Local Wi-Fi",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )

            Text(
                text = "Folder: $targetPath",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 16.dp)
            )

            // Mode Selector
            Text(
                text = "Sharing Protocol Mode",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(8.dp))

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = selectedMode == ShareMode.QUICK_SHARE,
                    onClick = {
                        selectedMode = ShareMode.QUICK_SHARE
                        portText = "2026"
                    },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                ) {
                    Icon(imageVector = Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("📡 Quick Share")
                }
                SegmentedButton(
                    selected = selectedMode == ShareMode.WEB_MANAGER,
                    onClick = {
                        selectedMode = ShareMode.WEB_MANAGER
                        portText = "2027"
                    },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                ) {
                    Icon(imageVector = Icons.Default.Public, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("🌐 Web Manager")
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Permission / Access Mode
            Text(
                text = "Access Permissions",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(8.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = selectedAccessMode == AccessMode.READ_ONLY,
                    onClick = { selectedAccessMode = AccessMode.READ_ONLY },
                    label = { Text("🔒 Read-Only") },
                    leadingIcon = {
                        if (selectedAccessMode == AccessMode.READ_ONLY) {
                            Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    }
                )
                FilterChip(
                    selected = selectedAccessMode == AccessMode.FULL_ACCESS,
                    onClick = { selectedAccessMode = AccessMode.FULL_ACCESS },
                    label = { Text("✏️ Full Access") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = AccentOrange.copy(alpha = 0.2f),
                        selectedLabelColor = AccentOrange
                    )
                )
            }

            if (selectedMode == ShareMode.WEB_MANAGER) {
                ScreenshotSwitch(selectedAccessMode, targetPath, Modifier.padding(top = 12.dp))
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Port & PIN
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = portText,
                    onValueChange = { portText = it.filter { ch -> ch.isDigit() }.take(5) },
                    label = { Text("Port") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.width(110.dp)
                )

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Require PIN", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = enablePin, onCheckedChange = { enablePin = it }, colors = clearSwitchColors())
                    }
                    if (enablePin) {
                        OutlinedTextField(
                            value = pinText,
                            onValueChange = { pinText = it.take(8) },
                            placeholder = { Text("Enter 4-8 digit PIN") },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Auto-stop Timer
            Text("Auto-Stop Timer", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to "Never", 15 to "15m", 30 to "30m", 60 to "1h").forEach { (mins, label) ->
                    FilterChip(
                        selected = autoStopMinutes == mins,
                        onClick = { autoStopMinutes = mins },
                        label = { Text(label) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Action Button
            Button(
                // Never start unprotected when the user asked for a PIN but has not typed one yet.
                enabled = !enablePin || pinText.length >= 4,
                onClick = {
                    val port = portText.toIntOrNull() ?: if (selectedMode == ShareMode.QUICK_SHARE) 2026 else 2027
                    val pin = if (enablePin && pinText.isNotEmpty()) pinText else null
                    onStartShare(
                        ShareConfig(
                            mode = selectedMode,
                            accessMode = selectedAccessMode,
                            rootPath = targetPath,
                            port = port,
                            pin = pin,
                            autoStopMinutes = autoStopMinutes
                        )
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary
                )
            ) {
                Text(
                    text = if (selectedMode == ShareMode.QUICK_SHARE) "Start Quick Share (:$portText)" else "Launch Web Manager (:$portText)",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

