package com.hrm.filemanager.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.hrm.filemanager.server.AccessMode
import com.hrm.filemanager.server.ScreenshotSync

/** Material draws an off switch in the outline colour, which is a pale line here and looks disabled. */
@Composable
fun clearSwitchColors(): SwitchColors = SwitchDefaults.colors(
    uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
    uncheckedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant
)

/** Shown both before and during sharing, because the switch is on by default with full access. */
@Composable
fun ScreenshotSwitch(accessMode: AccessMode, rootPath: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var isOn by remember(accessMode, rootPath) { mutableStateOf(ScreenshotSync.isOn(context, accessMode, rootPath)) }
    OptionRow("Send new screenshots to connected laptops", "They appear on the open Web Manager page at once.", modifier) {
        Switch(
            checked = isOn,
            colors = clearSwitchColors(),
            onCheckedChange = {
                isOn = it
                ScreenshotSync.setOn(context, it)
            }
        )
    }
}

/** Android pauses apps when the phone lies still with the screen off, which also stops the network. */
@SuppressLint("BatteryLife") // Sharing is the purpose of this app, and the user has to tap to be asked.
@Composable
fun BatteryExemption(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val power = remember { context.getSystemService(Context.POWER_SERVICE) as PowerManager }
    var isExempt by remember { mutableStateOf(power.isIgnoringBatteryOptimizations(context.packageName)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        isExempt = power.isIgnoringBatteryOptimizations(context.packageName)
    }
    if (isExempt) return
    OptionRow("Keep sharing while the phone sleeps", "Android may cut the connection after a while with the screen off.", modifier) {
        TextButton(onClick = {
            val ask = Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
            try {
                launcher.launch(ask)
            } catch (_: Exception) {
                launcher.launch(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }) { Text("Allow") }
    }
}

@Composable
private fun OptionRow(title: String, description: String, modifier: Modifier, action: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(description, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        action()
    }
}
