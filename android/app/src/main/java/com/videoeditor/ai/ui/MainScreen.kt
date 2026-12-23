package com.videoeditor.ai.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

@Composable
fun MainScreen(viewModel: EditorViewModel) {
    val state by viewModel.uiState.collectAsState()
    var tab by remember { mutableIntStateOf(0) }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(state.bannerMessage) {
        val msg = state.bannerMessage ?: return@LaunchedEffect
        snackbar.showSnackbar(msg)
        viewModel.clearBanner()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    icon = { Icon(Icons.Filled.AddCircle, contentDescription = "Create") },
                    label = { Text("Create") }
                )
                NavigationBarItem(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    icon = { Icon(Icons.AutoMirrored.Filled.List, contentDescription = "Jobs") },
                    label = { Text("Jobs") }
                )
                NavigationBarItem(
                    selected = tab == 2,
                    onClick = { tab = 2 },
                    icon = { Icon(Icons.Filled.DesktopWindows, contentDescription = "Desktop") },
                    label = { Text("Desktop") }
                )
                NavigationBarItem(
                    selected = tab == 3,
                    onClick = { tab = 3 },
                    icon = { Icon(Icons.Filled.Settings, contentDescription = "Settings") },
                    label = { Text("Settings") }
                )
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding)) {
            when (tab) {
                0 -> CreateScreen(
                    isBusy = state.isBusy,
                    engine = state.settings.engine,
                    onLaunch = { req ->
                        viewModel.submitEdit(req) {
                            tab = 1
                        }
                    }
                )
                1 -> JobsScreen(
                    jobs = state.jobs,
                    lastDownloadedPath = state.lastDownloadedPath,
                    activeLogTitle = state.activeLogTitle,
                    activeLogText = state.activeLogText,
                    isBusy = state.isBusy,
                    onSyncCloud = viewModel::syncJobsFromCloud,
                    onRefresh = viewModel::pollJob,
                    onViewLog = viewModel::viewWorkerLog,
                    onDismissLog = viewModel::dismissLog,
                    onDownload = viewModel::downloadJobVideo
                )
                2 -> DesktopScreen(
                    stream = state.desktopStream,
                    shellOutput = state.shellOutput,
                    isBusy = state.isBusy,
                    shellBusy = state.shellBusy,
                    onConnect = viewModel::connectDesktop,
                    onDisconnect = viewModel::disconnectDesktop,
                    onRunShell = viewModel::runShellCommand
                )
                else -> SettingsScreen(
                    settings = state.settings,
                    machines = state.machines,
                    setupStatus = state.setupStatus,
                    isBusy = state.isBusy,
                    onSave = viewModel::saveSettings,
                    onRefreshMachines = viewModel::refreshMachines,
                    onTestConnection = viewModel::testConnection,
                    onSetupCloudBox = viewModel::setupCloudBox
                )
            }
        }
    }
}
