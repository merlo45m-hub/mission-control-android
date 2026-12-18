package com.merlo45m.missioncontrol.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.merlo45m.missioncontrol.MainActivity
import com.merlo45m.missioncontrol.R
import com.merlo45m.missioncontrol.model.AppSettings
import com.merlo45m.missioncontrol.model.MiniXcodeBuild
import com.merlo45m.missioncontrol.model.previewUrl
import com.merlo45m.missioncontrol.model.Workspace
import com.merlo45m.missioncontrol.model.WorkflowRun
import com.merlo45m.missioncontrol.network.CoderClient
import com.merlo45m.missioncontrol.network.GitHubClient
import com.merlo45m.missioncontrol.network.MiniXcodeClient
import com.merlo45m.missioncontrol.installer.DirectApkInstaller
import com.merlo45m.missioncontrol.worker.SyncPruneWorker
import com.merlo45m.missioncontrol.worker.StreamKeepAliveService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MissionControlScreen(
    settings: AppSettings,
    onSettingsChange: suspend (AppSettings) -> Unit,
    onNavigateToSettings: () -> Unit,
) {
    val viewModel: MissionControlViewModel = remember { MissionControlViewModel() }
    val context = LocalContext.current

    val isTerminalConnected by viewModel.isTerminalConnected.collectAsStateWithLifecycle()
    val workspaces by viewModel.workspaces.collectAsStateWithLifecycle()
    val workflowRuns by viewModel.workflowRuns.collectAsStateWithLifecycle()
    val currentWorkspace = workspaces.firstOrNull()
    val currentRun = workflowRuns.firstOrNull()

    // Tab state
    var selectedTab by remember { mutableStateOf(0) }
    val tabs = listOf(
        TabItem(R.string.tab_dashboard, painterResource(R.drawable.ic_tab_dashboard)),
        TabItem(R.string.tab_build, painterResource(R.drawable.ic_tab_build)),
        TabItem(R.string.tab_terminal, painterResource(R.drawable.ic_tab_terminal)),
        TabItem(R.string.tab_settings, painterResource(R.drawable.ic_tab_settings)),
    )

    // Keep the agent-stream foreground service alive while the terminal tab is active.
    LaunchedEffect(selectedTab, isTerminalConnected) {
        val activity = context as? MainActivity
        if (selectedTab == 2 && isTerminalConnected) {
            val diskMb = currentWorkspace?.diskUsedMb() ?: 0L
            val runStatus = currentRun?.conclusion ?: currentRun?.status ?: "running"
            activity?.startStreamKeepAliveService(
                currentWorkspace?.name ?: "Mission Control",
                "disk ${diskMb}MB | run ${runStatus}"
            )
        } else {
            activity?.stopStreamKeepAliveService()
        }
    }

    LaunchedEffect(settings) {
        viewModel.initialize(context, settings)
        viewModel.loadDashboard(settings)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(tabs[selectedTab].titleRes)) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { index, tab ->
                    NavigationBarItem(
                        icon = { Icon(painter = tab.icon, contentDescription = null) },
                        label = { Text(stringResource(tab.titleRes)) },
                        selected = selectedTab == index,
                        onClick = { selectedTab = index }
                    )
                }
            }
        }
    ) { padding ->
        when (selectedTab) {
            0 -> DashboardTab(
                modifier = Modifier.padding(padding),
                viewModel = viewModel,
                settings = settings,
                onSyncDestroyClick = { workspace ->
                    viewModel.syncAndDestroy(workspace)
                },
                onStreamInstallClick = { run ->
                    viewModel.streamInstallApk(run, context)
                }
            )
            1 -> MiniXcodeTab(
                modifier = Modifier.padding(padding),
                viewModel = viewModel,
                settings = settings,
            )
            2 -> LiveTerminalTab(
                modifier = Modifier.padding(padding),
                viewModel = viewModel,
                settings = settings,
            )
            3 -> SettingsTab(
                modifier = Modifier.padding(padding),
                settings = settings,
                onSettingsChange = onSettingsChange,
            )
        }
    }
}

@Composable
fun DashboardTab(
    modifier: Modifier,
    viewModel: MissionControlViewModel,
    settings: AppSettings,
    onSyncDestroyClick: (Workspace) -> Unit,
    onStreamInstallClick: (WorkflowRun) -> Unit,
) {
    val workspaces by viewModel.workspaces.collectAsStateWithLifecycle()
    val workflowRuns by viewModel.workflowRuns.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()

    Column(modifier = modifier.fillMaxSize().padding(Tokens.screenPadding), verticalArrangement = Arrangement.spacedBy(Tokens.gapLg)) {
        // Workspaces Section
        Card(
            modifier = Modifier.fillMaxWidth(),
            elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
        ) {
            Column(modifier = Modifier.padding(Tokens.cardPadding)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "Active Coder Workspaces",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (isLoading) CircularProgressIndicator(modifier = Modifier.size(Tokens.indicatorSize))
                }

                if (workspaces.isEmpty()) {
                    Text(
                        stringResource(R.string.no_workspaces),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth().padding(vertical = Tokens.cardPadding),
                        textAlign = TextAlign.Center
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(Tokens.gapMd)
                    ) {
                        items(workspaces) { workspace ->
                            WorkspaceCard(
                                workspace = workspace,
                                onSyncDestroyClick = { onSyncDestroyClick(workspace) },
                                settings = settings
                            )
                        }
                    }
                }
            }
        }

        // GitHub Actions Section
        Card(
            modifier = Modifier.fillMaxWidth(),
            elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
        ) {
            Column(modifier = Modifier.padding(Tokens.cardPadding)) {
                Text(
                    "Recent GitHub Actions Runs",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )

                if (workflowRuns.isEmpty()) {
                    Text(
                        stringResource(R.string.no_runs),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth().padding(vertical = Tokens.cardPadding),
                        textAlign = TextAlign.Center
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(Tokens.gapSm)
                    ) {
                        items(workflowRuns) { run ->
                            WorkflowRunCard(
                                run = run,
                                onStreamInstallClick = { onStreamInstallClick(run) }
                            )
                        }
                    }
                }
            }
        }

        error?.let { msg ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer
                )
            ) {
                Text(
                    msg,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(Tokens.cardPadding)
                )
            }
        }
    }
}

@Composable
fun WorkspaceCard(
    workspace: Workspace,
    onSyncDestroyClick: () -> Unit,
    settings: AppSettings,
) {
    val diskUsed = workspace.diskUsedMb()
    val diskCap = settings.workspaceDiskCapMb.toLong()
    val progress = (diskUsed.toFloat() / diskCap).coerceIn(0f, 1f)
    val gitSha = workspace.gitHeadSha()
    val dirtyCount = workspace.dirtyFilesCount()

    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(Tokens.cardPadding)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    workspace.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    if (workspace.status == "running") stringResource(R.string.workspace_active) else stringResource(R.string.workspace_idle),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (workspace.status == "running") Color.Green else Color.Gray
                )
            }

            Spacer(modifier = Modifier.height(Tokens.gapSm))

            // Disk progress
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Tokens.gapXs)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        stringResource(R.string.disk_used, diskUsed, diskCap),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
                    )
                    Text(
                        "${(progress * 100).toInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                LinearProgressIndicator(
                    progress = progress,
                    modifier = Modifier.fillMaxWidth(),
                    color = if (progress > 0.9f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
            }

            Spacer(modifier = Modifier.height(Tokens.gapSm))

            // SHA & Dirty count
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Tokens.gapLg)
            ) {
                Text(
                    stringResource(R.string.git_sha, gitSha.take(8)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                    fontFamily = FontFamily.Monospace
                )
                if (dirtyCount > 0) {
                    Text(
                        stringResource(R.string.dirty_files, dirtyCount),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            Spacer(modifier = Modifier.height(Tokens.gapMd))

            Button(
                onClick = onSyncDestroyClick,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                )
            ) {
                Text(stringResource(R.string.sync_destroy))
            }
        }
    }
}

@Composable
fun WorkflowRunCard(
    run: WorkflowRun,
    onStreamInstallClick: () -> Unit,
) {
    val statusColor = when (run.conclusion) {
        "success" -> Color.Green
        "failure" -> Color.Red
        "cancelled" -> Color.Gray
        else -> MaterialTheme.colorScheme.tertiary
    }

    val statusText = run.conclusion?.let {
        when (it) {
            "success" -> stringResource(R.string.run_status_success)
            "failure" -> stringResource(R.string.run_status_failure)
            "cancelled" -> stringResource(R.string.run_status_cancelled)
            else -> stringResource(R.string.run_status_in_progress)
        }
    } ?: when (run.status) {
        "queued" -> stringResource(R.string.run_status_queued)
        "in_progress" -> stringResource(R.string.run_status_in_progress)
        else -> run.status
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(Tokens.cardPadding)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        run.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        "Branch: ${run.head_branch} • ${run.head_sha.take(8)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                        fontFamily = FontFamily.Monospace
                    )
                }
                Text(
                    statusText,
                    style = MaterialTheme.typography.labelMedium,
                    color = statusColor
                )
            }

            Spacer(modifier = Modifier.height(Tokens.gapMd))

            Button(
                onClick = onStreamInstallClick,
                modifier = Modifier.fillMaxWidth(),
                enabled = run.conclusion == "success",
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    disabledContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.5f)
                )
            ) {
                Text(stringResource(R.string.stream_install))
            }
        }
    }
}

@Composable
fun MiniXcodeTab(
    modifier: Modifier,
    viewModel: MissionControlViewModel,
    settings: AppSettings,
) {
    val builds by viewModel.builds.collectAsStateWithLifecycle()
    val selectedId by viewModel.selectedBuildId.collectAsStateWithLifecycle()
    val logs by viewModel.logs.collectAsStateWithLifecycle()
    val isLoading by viewModel.miniXcodeLoading.collectAsStateWithLifecycle()
    val error by viewModel.miniXcodeError.collectAsStateWithLifecycle()
    val message by viewModel.miniXcodeMessage.collectAsStateWithLifecycle()

    var repo by remember { mutableStateOf("") }
    var branch by remember { mutableStateOf("main") }

    val selected = builds.firstOrNull { it.id == selectedId }
    val context = LocalContext.current
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager

    LaunchedEffect(selectedId, settings.miniXcodeUrl) {
        if (settings.miniXcodeUrl.isBlank()) return@LaunchedEffect
        while (true) {
            viewModel.loadBuilds()
            val stillBusy = viewModel.builds.value.any { it.status == "building" || it.status == "queued" }
            if (!stillBusy) break
            kotlinx.coroutines.delay(4000)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Tokens.cardPadding),
        verticalArrangement = Arrangement.spacedBy(Tokens.gapMd)
    ) {
        if (settings.miniXcodeUrl.isBlank()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(Tokens.cardPadding), verticalArrangement = Arrangement.spacedBy(Tokens.gapSm)) {
                    Text("Add Mini-Xcode URL", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Set the dashboard base URL in Settings, for example http://10.9.0.1:8080.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(Tokens.cardPadding), verticalArrangement = Arrangement.spacedBy(Tokens.gapSm)) {
                Text("Build & Run", style = MaterialTheme.typography.titleMedium)
                Text("Triggers ios-preview.yml on the Mini-Xcode server.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = repo,
                    onValueChange = { repo = it },
                    label = { Text("GitHub repo (owner/repo)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = branch,
                    onValueChange = { branch = it },
                    label = { Text("Branch") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = { viewModel.triggerBuild(repo, branch) },
                    enabled = repo.isNotBlank() && !isLoading,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (isLoading) "Dispatching..." else "Build & Run")
                }
                message?.let {
                    Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                }
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(Tokens.cardPadding), verticalArrangement = Arrangement.spacedBy(Tokens.gapSm)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Recent builds", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { viewModel.loadBuilds() }, enabled = !isLoading) {
                        Text("Refresh")
                    }
                }
                if (isLoading && builds.isEmpty()) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                }
                if (builds.isEmpty()) {
                    Text("No builds yet.", style = MaterialTheme.typography.bodySmall)
                } else {
                    builds.take(30).forEach { build ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.selectBuild(build) }
                                .padding(vertical = Tokens.gapSm),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(build.repo, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                                Text(
                                    miniXcodeStatusLabel(build.status),
                                    color = miniXcodeStatusColor(build.status),
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                            Text("${build.branch} · ${miniXcodeDate(build.created_at)}", style = MaterialTheme.typography.bodySmall)
                            build.error?.let {
                                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                            }
                        }
                    }
                }
            }
        }

        if (selected != null) {
            val build = selected
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(Tokens.cardPadding), verticalArrangement = Arrangement.spacedBy(Tokens.gapSm)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Preview / Build log", style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { viewModel.loadLogs(build.id) }, enabled = !isLoading) {
                            Text("Refresh logs")
                        }
                    }
                    Text(
                        "${build.repo} · ${build.branch} · ${miniXcodeStatusLabel(build.status)}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (build.preview_key.isNullOrBlank()) {
                        Text("No Appetize preview yet.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        val url = build.previewUrl()
                        AndroidView(
                            factory = { context ->
                                val webview = WebView(context)
                                webview.settings.javaScriptEnabled = true
                                webview.settings.domStorageEnabled = true
                                webview.settings.mediaPlaybackRequiresUserGesture = false
                                webview.settings.loadWithOverviewMode = true
                                webview.settings.useWideViewPort = true
                                webview
                            },
                            update = { view -> (view as WebView).loadUrl(url) },
                            modifier = Modifier.fillMaxWidth().height(360.dp)
                        )
                    }
                    Text("Build log", style = MaterialTheme.typography.titleMedium)
                    Text(
                        logs.ifBlank { "(no logs yet)" }.take(30_000),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(Tokens.gapSm)) {
                        Button(onClick = { viewModel.loadLogs(build.id) }, enabled = !isLoading) {
                            Text("Refresh logs")
                        }
                        Button(
                            onClick = {
                                if (logs.isNotBlank()) {
                                    clipboard?.setPrimaryClip(ClipData.newPlainText("Mini-Xcode logs", logs))
                                }
                            },
                            enabled = logs.isNotBlank() && clipboard != null
                        ) {
                            Text("Copy logs")
                        }
                    }
                }
            }
        }
    }
}

private fun miniXcodeStatusLabel(status: String): String = when (status) {
    "building" -> "Building..."
    "queued" -> "Queued"
    "ready" -> "Ready"
    "failed" -> "Failed"
    else -> status
}

@Composable
private fun miniXcodeStatusColor(status: String): Color = when (status) {
    "ready" -> Color.Green
    "failed" -> Color.Red
    "building", "queued" -> MaterialTheme.colorScheme.primary
    else -> Color.Gray
}

private fun miniXcodeDate(value: String): String = try {
    val instant = java.time.Instant.parse(value)
    val formatter = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
    formatter.format(instant.atZone(java.time.ZoneId.systemDefault()))
} catch (e: Exception) {
    value
}

@Composable
fun LiveTerminalTab(
    modifier: Modifier,
    viewModel: MissionControlViewModel,
    settings: AppSettings,
) {
    val workspaces by viewModel.workspaces.collectAsStateWithLifecycle()
    val terminalLines by viewModel.terminalLines.collectAsStateWithLifecycle()
    val isConnected by viewModel.isTerminalConnected.collectAsStateWithLifecycle()
    var autoScroll by remember { mutableStateOf(true) }
    val scrollState = rememberScrollState()
    var selectedWorkspace by remember { mutableStateOf(workspaces.firstOrNull()) }

    Column(modifier = modifier.fillMaxSize().padding(Tokens.cardPadding), verticalArrangement = Arrangement.spacedBy(Tokens.gapMd)) {
        // Workspace selector
        if (workspaces.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Tokens.gapSm)
            ) {
                Text("Workspace:", style = MaterialTheme.typography.labelMedium)
                DropdownMenu(
                    expanded = true,
                    onDismissRequest = {},
                    modifier = Modifier.weight(1f)
                ) {
                    workspaces.forEach { ws ->
                        DropdownMenuItem(
                            text = { Text(ws.name) },
                            onClick = {
                                selectedWorkspace = ws
                                viewModel.connectTerminal(ws)
                            }
                        )
                    }
                }
            }
        }

        // Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Tokens.gapSm)
        ) {
            Button(
                onClick = { viewModel.toggleTerminal() },
                enabled = selectedWorkspace != null,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isConnected) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
            ) {
                Text(if (isConnected) stringResource(R.string.disconnect) else stringResource(R.string.connect))
            }

            Row(horizontalArrangement = Arrangement.spacedBy(Tokens.gapSm)) {
                IconButton(onClick = { autoScroll = !autoScroll }) {
                    Icon(
                        painter = painterResource(if (autoScroll) R.drawable.ic_keyboard_arrow_down else R.drawable.ic_tab_pause),
                        contentDescription = stringResource(R.string.auto_scroll)
                    )
                }
                Text(if (autoScroll) stringResource(R.string.auto_scroll) else "Paused")
            }

            Spacer(modifier = Modifier.weight(1f))

            Button(onClick = { viewModel.clearTerminal() }) {
                Text(stringResource(R.string.clear))
            }
        }

        // Terminal output
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .height(0.dp),
            colors = CardDefaults.cardColors(
                containerColor = Color(0xFF0D0D0D)
            )
        ) {
            Text(
                text = buildAnnotatedString {
                    terminalLines.forEach { line ->
                        append(line + "\n")
                    }
                },
                style = androidx.compose.ui.text.TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = Color(0xFFE0E0E0),
                    lineHeight = 18.sp
                ),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(Tokens.gapMd)
                    .verticalScroll(scrollState),
                textAlign = TextAlign.Start
            )
        }

        // Auto-scroll logic
        LaunchedEffect(autoScroll, terminalLines.size) {
            if (autoScroll && terminalLines.isNotEmpty()) {
                scrollState.animateScrollTo(scrollState.maxValue)
            }
        }
    }
}

@Composable
fun SettingsTab(
    modifier: Modifier,
    settings: AppSettings,
    onSettingsChange: suspend (AppSettings) -> Unit,
) {
    var coderUrl by remember { mutableStateOf(settings.coderUrl) }
    var coderToken by remember { mutableStateOf(settings.coderSessionToken) }
    var githubOwner by remember { mutableStateOf(settings.githubOwner) }
    var githubRepo by remember { mutableStateOf(settings.githubRepo) }
    var githubPat by remember { mutableStateOf(settings.githubPat) }
    var githubBranch by remember { mutableStateOf(settings.githubBranch) }
    var localCacheCap by remember { mutableStateOf(settings.localCacheCapMb) }
    var workspaceDiskCap by remember { mutableStateOf(settings.workspaceDiskCapMb) }
    var destroyInsteadOfStop by remember { mutableStateOf(settings.destroyInsteadOfStop) }
    var miniXcodeUrl by remember { mutableStateOf(settings.miniXcodeUrl) }
    var formError by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf(false) }

    LaunchedEffect(saved) {
        if (saved) {
            delay(3000)
            saved = false
        }
    }

    val scope = rememberCoroutineScope()

    suspend fun save() {
        val missing = when {
            coderUrl.isBlank() -> "Enter the Coder URL"
            coderToken.isBlank() -> "Enter the Coder session token"
            githubOwner.isBlank() -> "Enter the GitHub owner"
            githubRepo.isBlank() -> "Enter the GitHub repo"
            githubPat.isBlank() -> "Enter a GitHub PAT"
            else -> null
        }
        formError = missing
        if (missing != null) {
            saved = false
            return
        }
        try {
            onSettingsChange(
                AppSettings(
                    coderUrl = coderUrl,
                    coderSessionToken = coderToken,
                    githubOwner = githubOwner,
                    githubRepo = githubRepo,
                    githubPat = githubPat,
                    githubBranch = githubBranch.ifBlank { "main" },
                    localCacheCapMb = localCacheCap,
                    workspaceDiskCapMb = workspaceDiskCap,
                    destroyInsteadOfStop = destroyInsteadOfStop,
                    miniXcodeUrl = miniXcodeUrl,
                )
            )
            saved = true
        } catch (e: Exception) {
            formError = "Could not save: ${e.message}"
            saved = false
        }
    }

    suspend fun saveMiniXcodeUrl() {
        if (miniXcodeUrl.isBlank()) {
            formError = "Enter the Mini-Xcode URL"
            saved = false
            return
        }
        try {
            onSettingsChange(
                AppSettings(
                    coderUrl = coderUrl,
                    coderSessionToken = coderToken,
                    githubOwner = githubOwner,
                    githubRepo = githubRepo,
                    githubPat = githubPat,
                    githubBranch = githubBranch.ifBlank { "main" },
                    localCacheCapMb = localCacheCap,
                    workspaceDiskCapMb = workspaceDiskCap,
                    destroyInsteadOfStop = destroyInsteadOfStop,
                    miniXcodeUrl = miniXcodeUrl,
                )
            )
            saved = true
        } catch (e: Exception) {
            formError = "Could not save: ${e.message}"
            saved = false
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(Tokens.cardPadding)
            .imePadding()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Tokens.gapLg)
    ) {
        Button(
            onClick = { scope.launch { save() } },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
        ) {
            Text("Save settings")
        }
        if (formError != null) {
            Text(
                text = formError!!,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }
        if (saved) {
            Text(
                text = "Settings saved",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall
            )
        }

        // Mini-Xcode Section
        Card(modifier = Modifier.fillMaxWidth(), elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)) {
            Column(modifier = Modifier.padding(Tokens.cardPadding)) {
                Text("Mini-Xcode Configuration", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(Tokens.gapLg))

                OutlinedTextField(
                    value = miniXcodeUrl,
                    onValueChange = { miniXcodeUrl = it },
                    label = { Text("Mini-Xcode URL") },
                    placeholder = { Text("http://10.9.0.1:8080") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions.Default.copy(keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri)
                )
                Spacer(modifier = Modifier.height(Tokens.gapSm))
                Text(
                    "Base URL of the Mini-Xcode dashboard, without /api. Leave blank to hide the build tab.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                )
                Spacer(modifier = Modifier.height(Tokens.gapSm))
                Button(
                    onClick = { scope.launch { saveMiniXcodeUrl() } },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Save Mini-Xcode URL")
                }
            }
        }

        // Coder Section
        Card(modifier = Modifier.fillMaxWidth(), elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)) {
            Column(modifier = Modifier.padding(Tokens.cardPadding)) {
                Text("Coder Configuration", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(Tokens.gapLg))

                OutlinedTextField(
                    value = coderUrl,
                    onValueChange = { coderUrl = it },
                    label = { Text(stringResource(R.string.coder_url_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions.Default.copy(keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri)
                )
                Spacer(modifier = Modifier.height(Tokens.gapMd))

                OutlinedTextField(
                    value = coderToken,
                    onValueChange = { coderToken = it },
                    label = { Text(stringResource(R.string.coder_token_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation()
                )
            }
        }

        // GitHub Section
        Card(modifier = Modifier.fillMaxWidth(), elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)) {
            Column(modifier = Modifier.padding(Tokens.cardPadding)) {
                Text("GitHub Configuration", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(Tokens.gapLg))

                OutlinedTextField(
                    value = githubOwner,
                    onValueChange = { githubOwner = it },
                    label = { Text("Owner") },
                    modifier = Modifier.fillMaxWidth().weight(1f)
                )
                Spacer(modifier = Modifier.height(Tokens.gapMd))

                OutlinedTextField(
                    value = githubRepo,
                    onValueChange = { githubRepo = it },
                    label = { Text("Repo") },
                    modifier = Modifier.fillMaxWidth().weight(1f)
                )
                Spacer(modifier = Modifier.height(Tokens.gapMd))

                OutlinedTextField(
                    value = githubBranch,
                    onValueChange = { githubBranch = it },
                    label = { Text(stringResource(R.string.branch_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Spacer(modifier = Modifier.height(Tokens.gapMd))

                OutlinedTextField(
                    value = githubPat,
                    onValueChange = { githubPat = it },
                    label = { Text(stringResource(R.string.github_pat_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation()
                )
            }
        }

        // Thresholds Section
        Card(modifier = Modifier.fillMaxWidth(), elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)) {
            Column(modifier = Modifier.padding(Tokens.cardPadding)) {
                Text("Threshold Rules", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(Tokens.gapLg))

                // Local Cache Cap Slider
                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Tokens.gapSm)) {
                    Text(stringResource(R.string.local_cache_cap))
                    Text("${localCacheCap} MB", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    Slider(
                        value = localCacheCap.toFloat(),
                        onValueChange = { localCacheCap = it.roundToInt() },
                        valueRange = AppSettings.MIN_LOCAL_CACHE_CAP_MB.toFloat()..AppSettings.MAX_LOCAL_CACHE_CAP_MB.toFloat(),
                        steps = (AppSettings.MAX_LOCAL_CACHE_CAP_MB - AppSettings.MIN_LOCAL_CACHE_CAP_MB) / 10,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(modifier = Modifier.height(Tokens.gapLg))

                // Workspace Disk Cap Slider
                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Tokens.gapSm)) {
                    Text(stringResource(R.string.workspace_disk_cap))
                    Text("${workspaceDiskCap / 1024} GB", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    Slider(
                        value = (workspaceDiskCap / 1024).toFloat(),
                        onValueChange = { workspaceDiskCap = (it * 1024).roundToInt() },
                        valueRange = (AppSettings.MIN_WORKSPACE_DISK_CAP_MB / 1024).toFloat()..(AppSettings.MAX_WORKSPACE_DISK_CAP_MB / 1024).toFloat(),
                        steps = (AppSettings.MAX_WORKSPACE_DISK_CAP_MB / 1024 - AppSettings.MIN_WORKSPACE_DISK_CAP_MB / 1024),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(modifier = Modifier.height(Tokens.gapLg))

                // Destroy vs Stop toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(stringResource(R.string.destroy_vs_stop))
                    Switch(
                        checked = destroyInsteadOfStop,
                        onCheckedChange = { destroyInsteadOfStop = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MaterialTheme.colorScheme.primary,
                            checkedTrackColor = MaterialTheme.colorScheme.primaryContainer
                        )
                    )
                }
            }
        }

        // Save Button
        Button(
            onClick = { scope.launch { save() } },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
        ) {
            Text(stringResource(R.string.save))
        }
    }
}

private data class TabItem(
    val titleRes: Int,
    val icon: Painter
)

class MissionControlViewModel : androidx.lifecycle.ViewModel() {
    private val _workspaces = MutableStateFlow<List<Workspace>>(emptyList())
    val workspaces = _workspaces.asStateFlow()

    private val _workflowRuns = MutableStateFlow<List<WorkflowRun>>(emptyList())
    val workflowRuns = _workflowRuns.asStateFlow()

    private val _terminalLines = MutableStateFlow<List<String>>(emptyList())
    val terminalLines = _terminalLines.asStateFlow()

    private val _isTerminalConnected = MutableStateFlow(false)
    val isTerminalConnected = _isTerminalConnected.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading = _isLoading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()

    private val _builds = MutableStateFlow<List<MiniXcodeBuild>>(emptyList())
    val builds = _builds.asStateFlow()

    private val _selectedBuildId = MutableStateFlow<String?>(null)
    val selectedBuildId = _selectedBuildId.asStateFlow()

    private val _logs = MutableStateFlow("")
    val logs = _logs.asStateFlow()

    private val _miniXcodeLoading = MutableStateFlow(false)
    val miniXcodeLoading = _miniXcodeLoading.asStateFlow()

    private val _miniXcodeError = MutableStateFlow<String?>(null)
    val miniXcodeError = _miniXcodeError.asStateFlow()

    private val _miniXcodeMessage = MutableStateFlow<String?>(null)
    val miniXcodeMessage = _miniXcodeMessage.asStateFlow()

    private var coderClient: CoderClient? = null
    private var githubClient: GitHubClient? = null
    private var miniXcodeClient: MiniXcodeClient? = null
    private var apkInstaller: DirectApkInstaller? = null
    private var terminalJob: Job? = null
    private var currentSettings: AppSettings = AppSettings()

    fun initialize(context: Context, settings: AppSettings) {
        currentSettings = settings
        coderClient = CoderClient(settings)
        githubClient = GitHubClient(settings)
        miniXcodeClient = MiniXcodeClient(settings)
        apkInstaller = DirectApkInstaller(context)
    }

    fun loadDashboard(settings: AppSettings) {
        _isLoading.value = true
        _error.value = null

        viewModelScope.launch {
            try {
                coderClient?.getWorkspaces()?.let { result ->
                    if (result.isSuccess) {
                        _workspaces.value = result.getOrNull() ?: emptyList()
                    } else {
                        _error.value = "Failed to load workspaces: ${result.exceptionOrNull()?.message}"
                    }
                }
                githubClient?.getWorkflowRuns()?.let { result ->
                    if (result.isSuccess) {
                        _workflowRuns.value = result.getOrNull() ?: emptyList()
                    } else {
                        _error.value = "Failed to load runs: ${result.exceptionOrNull()?.message}"
                    }
                }
            } catch (e: Exception) {
                _error.value = e.message
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun connectTerminal(workspace: Workspace) {
        val agentId = workspace.primaryAgentId() ?: return
        terminalJob?.cancel()
        _terminalLines.value = emptyList()
        _isTerminalConnected.value = true

        terminalJob = viewModelScope.launch {
            coderClient?.streamAgentTerminal(agentId)?.collect { lines ->
                _terminalLines.value = lines
            }
        }
    }

    fun toggleTerminal() {
        if (_isTerminalConnected.value) {
            terminalJob?.cancel()
            _isTerminalConnected.value = false
        } else {
            _workspaces.value.firstOrNull()?.let { connectTerminal(it) }
        }
    }

    fun clearTerminal() {
        _terminalLines.value = emptyList()
    }

    fun syncAndDestroy(workspace: Workspace) {
        viewModelScope.launch {
            val client = coderClient
            val gh = githubClient
            if (client == null || gh == null) {
                _error.value = "Clients are not initialized"
                return@launch
            }
            val refreshed = client.getWorkspaceTelemetry(workspace.id)
            val fresh = refreshed.getOrNull()
            if (fresh == null) {
                _error.value = "Could not refresh workspace telemetry: ${refreshed.exceptionOrNull()?.message}"
                return@launch
            }
            val sha = fresh.gitHeadSha()
            if (sha == "none") {
                _error.value = "Workspace has no commit; refusing to destroy"
                return@launch
            }
            val remoteResult = gh.getLatestCommit(currentSettings.githubBranch)
            if (remoteResult.isFailure) {
                _error.value = "Could not verify GitHub HEAD: ${remoteResult.exceptionOrNull()?.message}"
                return@launch
            }
            val remoteSha = remoteResult.getOrNull()
            if (remoteSha != sha) {
                _error.value = "SHA mismatch: workspace=$sha, github=$remoteSha - refusing to destroy"
                return@launch
            }
            val runsResult = gh.getWorkflowRuns(5)
            if (runsResult.isFailure || runsResult.getOrNull()?.any { it.head_sha == sha } != true) {
                _error.value = "No GitHub Actions run found for $sha"
                return@launch
            }
            val destroyed = client.destroyWorkspace(workspace.id)
            _error.value = if (destroyed.isSuccess) {
                "Workspace destroyed after SHA verification"
            } else {
                "Destroy failed: ${destroyed.exceptionOrNull()?.message}"
            }
            loadDashboard(currentSettings)
        }
    }

    fun streamInstallApk(run: WorkflowRun, context: Context) {
        _error.value = null
        viewModelScope.launch {
            val activity = context as? Activity
            if (activity == null) {
                _error.value = "Unable to resolve the app activity"
                return@launch
            }
            githubClient?.getLatestApkArtifactUrl(run.id)?.let { result ->
                if (result.isSuccess) {
                    val url = result.getOrNull() ?: return@launch
                    githubClient?.downloadApkStream(url)?.let { streamResult ->
                        if (streamResult.isSuccess) {
                            val channel = streamResult.getOrNull() ?: return@launch
                            apkInstaller?.installApkFromStream(channel, activity)?.let { installResult ->
                                when (installResult) {
                                    is DirectApkInstaller.InstallResult.Success -> {
                                        _error.value = "APK installed successfully!"
                                    }
                                    is DirectApkInstaller.InstallResult.Failure -> {
                                        _error.value = "Install failed: ${installResult.error}"
                                    }
                                    is DirectApkInstaller.InstallResult.PendingUserAction -> {
                                        // User needs to allow unknown sources
                                        _error.value = "Allow installation from this source in settings"
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    fun loadBuilds() {
        val client = miniXcodeClient
        if (client == null) {
            _miniXcodeError.value = "Mini-Xcode client is not initialized"
            return
        }
        _miniXcodeLoading.value = true
        _miniXcodeError.value = null
        viewModelScope.launch {
            client.listBuilds().fold(
                onSuccess = { builds ->
                    _builds.value = builds
                    val selected = builds.firstOrNull { it.id == _selectedBuildId.value } ?: builds.firstOrNull()
                    _selectedBuildId.value = selected?.id
                },
                onFailure = { error ->
                    _miniXcodeError.value = error.message ?: "Failed to load Mini-Xcode builds"
                }
            )
            _miniXcodeLoading.value = false
        }
    }

    fun selectBuild(build: MiniXcodeBuild) {
        _selectedBuildId.value = build.id
        _miniXcodeMessage.value = null
        loadLogs(build.id)
    }

    fun triggerBuild(repo: String, branch: String) {
        val client = miniXcodeClient
        if (client == null) {
            _miniXcodeError.value = "Mini-Xcode client is not initialized"
            return
        }
        _miniXcodeLoading.value = true
        _miniXcodeError.value = null
        _miniXcodeMessage.value = null
        viewModelScope.launch {
            client.triggerBuild(repo, branch).fold(
                onSuccess = { build ->
                    _builds.value = (_builds.value.filterNot { it.id == build.id } + build)
                        .sortedByDescending { it.created_at }
                    _selectedBuildId.value = build.id
                    _logs.value = ""
                    _miniXcodeMessage.value = "Build dispatched"
                    loadLogs(build.id)
                },
                onFailure = { error ->
                    _miniXcodeError.value = error.message ?: "Failed to dispatch build"
                }
            )
            _miniXcodeLoading.value = false
        }
    }

    fun loadLogs(buildId: String) {
        val client = miniXcodeClient
        if (client == null) {
            _miniXcodeError.value = "Mini-Xcode client is not initialized"
            return
        }
        _miniXcodeLoading.value = true
        _miniXcodeError.value = null
        viewModelScope.launch {
            client.buildLogs(buildId).fold(
                onSuccess = { logs ->
                    _logs.value = logs
                    _selectedBuildId.value = buildId
                },
                onFailure = { error ->
                    _miniXcodeError.value = error.message ?: "Failed to load Mini-Xcode logs"
                }
            )
            _miniXcodeLoading.value = false
        }
    }

    override fun onCleared() {
        super.onCleared()
        terminalJob?.cancel()
        coderClient?.close()
        githubClient?.close()
        miniXcodeClient?.close()
    }
}