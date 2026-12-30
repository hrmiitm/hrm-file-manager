package com.hrm.filemanager.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.PersistableBundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.hrm.filemanager.HrmApplication
import com.hrm.filemanager.control.PhoneControl
import com.hrm.filemanager.mcp.AgentAccess
import com.hrm.filemanager.mcp.AskMode
import com.hrm.filemanager.mcp.BlockedApps
import com.hrm.filemanager.mcp.FileAccess
import com.hrm.filemanager.mcp.McpEndpoint
import com.hrm.filemanager.mcp.PhoneApp
import com.hrm.filemanager.mcp.SetupLines
import com.hrm.filemanager.mcp.SetupPage
import com.hrm.filemanager.server.AccessMode
import com.hrm.filemanager.server.NetworkUtils
import com.hrm.filemanager.server.ShareForegroundService
import com.hrm.filemanager.server.ShareMode
import com.hrm.filemanager.server.ShareStatus
import com.hrm.filemanager.ui.components.clearSwitchColors
import com.hrm.filemanager.ui.theme.SuccessGreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.SecureRandom

private const val SHARE_PIN_LETTERS = "abcdefghjkmnpqrstuvwxyz23456789"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentAccessScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val access = HrmApplication.agentAccess
    val view = LocalView.current
    DisposableEffect(view) {
        // Another app must not cover this screen and have the user tap a switch unknowingly.
        view.filterTouchesWhenObscured = true
        onDispose { view.filterTouchesWhenObscured = false }
    }
    val share by ShareForegroundService.shareStatus.collectAsState()
    val settings by access.settings.collectAsState()
    val agents by access.agents.collectAsState()
    val isOn by access.isOn.collectAsState()
    val logs by HrmApplication.actionLogRepository.logs.collectAsState()
    val recent = remember(logs) { logs.filter { it.actionType == "AGENT" }.take(20) }

    val isServing = share.isRunning && share.mode == ShareMode.WEB_MANAGER
    var isStarting by remember { mutableStateOf(false) }
    var isAdding by remember { mutableStateOf(false) }
    var showApps by remember { mutableStateOf(false) }
    var added by remember { mutableStateOf<AgentAccess.NewAgent?>(null) }

    LaunchedEffect(isStarting, isServing) {
        if (isStarting && isServing) {
            access.start()
            isStarting = false
        }
    }
    val start = {
        isStarting = true
        if (!isServing) startShare(context, settings.files)
    }

    if (showApps) {
        BlockedAppsScreen(access) { showApps = false }
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("AI Agents", fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") } }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize().padding(innerPadding)
        ) {
            item {
                Section(
                    if (isOn) "On: agents can connect" else "Off",
                    if (isOn) SuccessGreen else MaterialTheme.colorScheme.onSurface
                ) {
                    Hint("Lets AI agents on your computer, such as Claude Code or Codex, see and use this phone over your Wi-Fi.")
                    if (isOn) {
                        SelectionContainer { Text(share.url + McpEndpoint.PATH, fontFamily = FontFamily.Monospace) }
                        Button(
                            onClick = { access.stop() },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Stop now") }
                        Hint("Your web share keeps running. Stop it on the home screen.")
                    } else {
                        Button(onClick = start, enabled = agents.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Text("Start") }
                        if (agents.isEmpty()) Hint("Add an agent below first.")
                        else if (share.isRunning && !isServing) Hint("This ends your running Quick Share.")
                        else if (!isServing) Hint("This also starts the Web Manager, locked with a random PIN.")
                    }
                }
            }

            item {
                Section("What agents may do") {
                    SwitchRow("See screen", "Read what is on the screen, take pictures of it", settings.seeScreen) { on ->
                        access.update { it.copy(seeScreen = on) }
                    }
                    SwitchRow("Control phone", "Tap, type, open apps", settings.controlPhone) { on ->
                        access.update { it.copy(controlPhone = on) }
                    }
                    if (settings.seeScreen) PhoneProblem()
                    Text("Files", style = MaterialTheme.typography.bodyLarge)
                    ChoiceRow("Off", settings.files == FileAccess.OFF) { access.update { it.copy(files = FileAccess.OFF) } }
                    ChoiceRow("Read", settings.files == FileAccess.READ) { access.update { it.copy(files = FileAccess.READ) } }
                    ChoiceRow("Read and change", settings.files == FileAccess.CHANGE) { access.update { it.copy(files = FileAccess.CHANGE) } }
                    if (settings.files == FileAccess.CHANGE && isServing && share.accessMode == AccessMode.READ_ONLY) {
                        Warning("The running share is read-only, so agents cannot change files. Stop the share and start again here.")
                    } else {
                        Hint("Deleted files go to the Recycle Bin. Nothing is replaced.")
                    }
                }
            }

            item {
                Section("Ask me on the phone") {
                    ChoiceRow("Never", settings.ask == AskMode.NEVER) { access.update { it.copy(ask = AskMode.NEVER) } }
                    ChoiceRow("Before deleting files and tapping words like Pay, Send or Delete", settings.ask == AskMode.RISKY) {
                        access.update { it.copy(ask = AskMode.RISKY) }
                    }
                    ChoiceRow("Before every action", settings.ask == AskMode.ALWAYS) { access.update { it.copy(ask = AskMode.ALWAYS) } }
                    Hint("The app recognises such words only in some languages, and neither buttons that are just a picture nor sending with the Enter key. To be sure, choose \"Before every action\".")
                }
            }

            item {
                Section("Agents") {
                    for (agent in agents) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(agent.name, style = MaterialTheme.typography.bodyLarge)
                                Hint(if (agent.viewOnly) "Can only look" else "Can do what is switched on above")
                            }
                            IconButton(onClick = { access.removeAgent(agent.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Remove ${agent.name}", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                    OutlinedButton(onClick = { isAdding = true }, modifier = Modifier.fillMaxWidth()) { Text("Add agent") }
                    Hint("Each agent gets its own token. To replace a token, remove the agent and add it again.")
                    Warning("The connection is not encrypted. Others on the same Wi-Fi could read it, so only use a network you trust.")
                }
            }

            item {
                Section("Blocked apps") {
                    Hint("Agents cannot see or use these. Banking apps, password managers and app installers are blocked when the app recognises them. Check the list yourself.")
                    OutlinedButton(onClick = { showApps = true }, modifier = Modifier.fillMaxWidth()) { Text("Choose apps") }
                }
            }

            item {
                Section("Recent agent actions") {
                    if (recent.isEmpty()) Hint("Nothing yet")
                    for (log in recent) {
                        Column {
                            Text(
                                log.description, style = MaterialTheme.typography.bodyMedium,
                                color = if (log.success) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error
                            )
                            Hint("${log.formattedDate}, ${log.details}")
                        }
                    }
                }
            }
        }
    }

    if (isAdding) {
        AddAgentDialog(
            onAdd = { name, viewOnly ->
                added = access.addAgent(name, viewOnly)
                isAdding = false
            },
            onDismiss = { isAdding = false }
        )
    }
    added?.let { new ->
        SetupDialog(new, share, isOn, onStart = start) {
            access.endSetup()
            added = null
        }
    }
}

/** The share gets a random PIN, so that starting agents never opens the web app to everyone on the Wi-Fi. */
private fun startShare(context: Context, files: FileAccess) {
    val random = SecureRandom()
    ShareForegroundService.start(
        context = context,
        mode = ShareMode.WEB_MANAGER,
        accessMode = if (files == FileAccess.CHANGE) AccessMode.FULL_ACCESS else AccessMode.READ_ONLY,
        rootPath = Environment.getExternalStorageDirectory().path,
        pin = String(CharArray(10) { SHARE_PIN_LETTERS[random.nextInt(SHARE_PIN_LETTERS.length)] })
    )
}

@Composable
private fun AddAgentDialog(onAdd: (String, Boolean) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var viewOnly by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add agent") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name, such as Claude on laptop") }, singleLine = true)
                SwitchRow("Can only look", "Never control the phone or change files", viewOnly) { viewOnly = it }
            }
        },
        confirmButton = { Button(onClick = { onAdd(name, viewOnly) }) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** Shows the new agent's token, which cannot be shown again later. */
@Composable
private fun SetupDialog(new: AgentAccess.NewAgent, share: ShareStatus, isOn: Boolean, onStart: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val ip = remember { NetworkUtils.getLocalIpAddress(context) }
    val port = if (share.isRunning && share.mode == ShareMode.WEB_MANAGER) share.port else 2027
    val server = "http://$ip:$port"
    val lines = remember(server) { SetupLines(server + McpEndpoint.PATH, new.token) }
    AlertDialog(
        onDismissRequest = {}, // A stray tap must not lose the token.
        title = { Text("Connect ${new.agent.name}") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    if (isOn) {
                        Text("Open this address on your computer and copy the line for your agent:")
                        SelectionContainer {
                            Text("$server${SetupPage.PATH}/${new.setupCode}", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                        }
                        Hint("It works for ${AgentAccess.SETUP_MINUTES} minutes, or until you tap Done.")
                    } else {
                        Text("Start agent access to open the setup page on your computer.")
                        Button(onClick = onStart) { Text("Start") }
                    }
                }
                item { Text("Or copy a line here. The token is shown only now.") }
                item { SetupLine("Claude Code", lines.claude) }
                item { SetupLine("Codex on Linux and Mac", lines.codex) }
                item { SetupLine("Other: address and token", "${lines.url}\n${new.token}") }
            }
        },
        confirmButton = { Button(onClick = onDone) { Text("Done") } }
    )
}

@Composable
private fun SetupLine(title: String, text: String) {
    val context = LocalContext.current
    Column {
        Text(title, style = MaterialTheme.typography.titleSmall)
        SelectionContainer { Text(text, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
        Row {
            TextButton(onClick = { copySecret(context, text) }) { Text("Copy") }
            TextButton(onClick = {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                context.startActivity(Intent.createChooser(send, null))
            }) { Text("Send") }
        }
    }
}

/** Marked as sensitive, so the shared clipboard does not pass the token on to every open browser. */
private fun copySecret(context: Context, text: String) {
    val clip = ClipData.newPlainText("HRM agent setup", text)
    clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
}

/** Seeing and controlling the phone needs the app's accessibility service, which only the user can switch on. */
@Composable
private fun PhoneProblem() {
    val context = LocalContext.current
    var status by remember { mutableStateOf(PhoneControl.status(context)) }
    LifecycleResumeEffect(Unit) {
        status = PhoneControl.status(context)
        onPauseOrDispose {}
    }
    if (status == PhoneControl.Status.READY) return
    if (status == PhoneControl.Status.RESTRICTED) {
        Warning("First open the app info, tap the menu at the top right and choose \"Allow restricted settings\".")
        OutlinedButton(
            onClick = {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Open app info") }
    }
    Warning("Switch on HRM File Manager in the Accessibility settings. Until then agents can only use files.")
    OutlinedButton(
        onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
        modifier = Modifier.fillMaxWidth()
    ) { Text("Open Accessibility settings") }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BlockedAppsScreen(access: AgentAccess, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val settings by access.settings.collectAsState()
    var query by remember { mutableStateOf("") }
    val apps by produceState<List<PhoneApp>>(emptyList()) {
        value = withContext(Dispatchers.IO) {
            access.phone.apps().filter { !BlockedApps.isAlwaysBlocked(it.packageName) }
                .sortedWith(compareBy({ !access.isBlocked(it.packageName, it.label) }, { it.label.lowercase() }))
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Blocked apps", fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") } }
            )
        }
    ) { innerPadding ->
        LazyColumn(contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Hint("Ticked apps are blocked for agents. This app, the system settings, the lock screen and notifications are always blocked.")
                    OutlinedTextField(query, { query = it }, label = { Text("Search") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            }
            items(apps.filter { it.label.contains(query.trim(), ignoreCase = true) }, key = { it.packageName }) { app ->
                val isBlocked = remember(settings) { access.isBlocked(app.packageName, app.label) }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable { access.setBlocked(app.packageName, !isBlocked) }
                ) {
                    Checkbox(isBlocked, onCheckedChange = { access.setBlocked(app.packageName, it) })
                    Column {
                        Text(app.label, style = MaterialTheme.typography.bodyLarge)
                        Hint(app.packageName)
                    }
                }
            }
        }
    }
}

@Composable
private fun Section(title: String, titleColor: Color = MaterialTheme.colorScheme.onSurface, content: @Composable ColumnScope.() -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = titleColor)
            content()
        }
    }
}

@Composable
private fun SwitchRow(title: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Hint(hint)
        }
        Switch(checked, onChange, colors = clearSwitchColors())
    }
}

@Composable
private fun ChoiceRow(title: String, selected: Boolean, onSelect: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable(onClick = onSelect)) {
        RadioButton(selected, onSelect)
        Text(title, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Hint(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Warning(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
