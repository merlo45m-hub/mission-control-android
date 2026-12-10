package com.merlo45m.missioncontrol

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.merlo45m.missioncontrol.model.AppSettings
import com.merlo45m.missioncontrol.model.SettingsStore
import com.merlo45m.missioncontrol.ui.MissionControlScreen
import com.merlo45m.missioncontrol.ui.MissionControlTheme
import com.merlo45m.missioncontrol.worker.StreamKeepAliveService
import com.merlo45m.missioncontrol.worker.SyncPruneWorker
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private val settingsStore by lazy {
        val app = application as MissionControlApplication
        SettingsStore(app.dataStore)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val settings = viewModel.settings.collectAsStateWithLifecycle().value
            MissionControlTheme {
                Surface(
                    modifier = androidx.compose.ui.Modifier.fillMaxSize(),
                    color = androidx.compose.material3.MaterialTheme.colorScheme.background
                ) {
                    MissionControlScreen(
                        settings = settings,
                        onSettingsChange = { newSettings ->
                            viewModel.updateSettings(newSettings)
                            lifecycleScope.launch { settingsStore.saveSettings(newSettings) }
                            // Re-initialize clients with new settings
                            viewModel.initializeClients(newSettings)
                            // Reschedule sync worker
                            SyncPruneWorker.Companion.schedulePeriodic(this@MainActivity)
                        },
                        onNavigateToSettings = {}
                    )
                }
            }
        }

        // Initialize viewmodel
        lifecycleScope.launch {
            val settings = settingsStore.getSettings()
            viewModel.initialize(settings)
        }

        // Schedule periodic sync worker
        SyncPruneWorker.Companion.schedulePeriodic(this)
    }

    override fun onDestroy() {
        super.onDestroy()
        // Don't cancel worker here - it should run periodically
    }

    fun startStreamKeepAliveService(workspaceName: String, githubStatus: String) {
        val intent = Intent(this, StreamKeepAliveService::class.java).apply {
            action = StreamKeepAliveService.ACTION_START
            putExtra(StreamKeepAliveService.EXTRA_WORKSPACE_NAME, workspaceName)
            putExtra(StreamKeepAliveService.EXTRA_GITHUB_STATUS, githubStatus)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
    }

    fun stopStreamKeepAliveService() {
        val intent = Intent(this, StreamKeepAliveService::class.java).apply {
            action = StreamKeepAliveService.ACTION_STOP
        }
        stopService(intent)
    }
}