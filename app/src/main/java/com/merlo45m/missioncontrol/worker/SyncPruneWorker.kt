package com.merlo45m.missioncontrol.worker

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.WorkManager
import androidx.work.PeriodicWorkRequest
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.Result
import com.merlo45m.missioncontrol.model.AppSettings
import com.merlo45m.missioncontrol.model.SettingsStore
import com.merlo45m.missioncontrol.model.Workspace
import com.merlo45m.missioncontrol.network.CoderClient
import com.merlo45m.missioncontrol.network.GitHubClient
import com.merlo45m.missioncontrol.MissionControlApplication
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

class SyncPruneWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    companion object {
        const val WORK_NAME = "SyncPruneWorker"
        const val TAG = "SyncPruneWorker"
        private const val SYNC_INTERVAL_MINUTES = 15L
    }

    private val settingsStore by lazy {
        val app = applicationContext as MissionControlApplication
        SettingsStore(app.dataStore)
    }

    private val coderClient by lazy {
        CoderClient(settingsStore.getSettings())
    }

    private val githubClient by lazy {
        GitHubClient(settingsStore.getSettings())
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val settings = settingsStore.getSettings()
        if (!settings.isConfigured()) {
            Log.d(TAG, "Settings not configured, skipping sync")
            return@withContext Result.success()
        }

        try {
            // 1. Local Cache Check
            checkLocalCache(settings)

            // 2. Fetch workspaces
            val workspacesResult = coderClient.getWorkspaces()
            if (workspacesResult.isFailure) {
                return@withContext Result.retry()
            }

            val workspaces = workspacesResult.getOrNull() ?: emptyList()
            if (workspaces.isEmpty()) {
                Log.d(TAG, "No workspaces found")
                return@withContext Result.success()
            }

            // Process each workspace
            for (workspace in workspaces) {
                processWorkspace(workspace, settings)
            }

            Result.success()
        } catch (e: Exception) {
            Log.e(TAG, "SyncPruneWorker failed", e)
            Result.retry()
        }
    }

    private suspend fun checkLocalCache(settings: AppSettings) {
        val cacheDir = applicationContext.cacheDir
        val cacheSizeBytes = cacheDir.walkTopDown().sumOf { it.length() }
        val cacheSizeMb = cacheSizeBytes / (1024 * 1024)

        if (cacheSizeMb >= settings.localCacheCapMb) {
            Log.i(TAG, "Local cache ($cacheSizeMb MB) exceeds cap (${settings.localCacheCapMb} MB), cleaning")
            cacheDir.deleteRecursively()
        }
    }

    private suspend fun processWorkspace(workspace: Workspace, settings: AppSettings) {
        val workspaceId = workspace.id
        val diskUsedMb = workspace.diskUsedMb()
        val gitHeadSha = workspace.gitHeadSha()
        val dirtyCount = workspace.dirtyFilesCount()

        Log.d(TAG, "Workspace $workspaceId: disk=${diskUsedMb}MB, sha=$gitHeadSha, dirty=$dirtyCount")

        // Check threshold
        val shouldSync = diskUsedMb >= settings.workspaceDiskCapMb || dirtyCount > 0
        if (!shouldSync) {
            Log.d(TAG, "Workspace $workspaceId below thresholds, skipping")
            return
        }

        // Pre-sync step: if dirty files, run coder-threshold-sync
        if (dirtyCount > 0) {
            val agentId = workspace.primaryAgentId()
            if (agentId != null) {
                Log.i(TAG, "Dirty files detected ($dirtyCount), running coder-threshold-sync on agent $agentId")
                val syncResult = coderClient.execWorkspaceAgent(agentId, "/usr/local/bin/coder-threshold-sync")
                if (syncResult.isFailure) {
                    Log.w(TAG, "coder-threshold-sync failed: ${syncResult.exceptionOrNull()?.message}")
                    // Don't retry here - we'll check again next cycle
                    return
                }
                // Re-fetch telemetry after sync
                val refreshed = coderClient.getWorkspaceTelemetry(workspaceId)
                if (refreshed.isSuccess) {
                    // Use refreshed values
                }
            }
        }

        // Verification Gate: compare git_head_sha with GitHub
        if (gitHeadSha != "none") {
            val githubShaResult = githubClient.getLatestCommit(settings.githubBranch)
            if (githubShaResult.isFailure) {
                Log.w(TAG, "Failed to fetch GitHub SHA: ${githubShaResult.exceptionOrNull()?.message}")
                // VPN/Offline guard - don't wipe state, just retry
                return Result.retry()
            }

            val remoteSha = githubShaResult.getOrNull() ?: ""
            if (gitHeadSha == remoteSha) {
                Log.i(TAG, "SHA verified ($gitHeadSha), checking for GitHub Actions run...")
                // Verify GitHub Actions run exists for this SHA
                val runsResult = githubClient.getWorkflowRuns(5)
                if (runsResult.isSuccess) {
                    val hasRun = runsResult.getOrNull()?.any { it.head_sha == gitHeadSha } == true
                    if (hasRun) {
                        Log.i(TAG, "GitHub Actions run confirmed for $gitHeadSha, destroying workspace")
                        if (settings.destroyInsteadOfStop) {
                            coderClient.destroyWorkspace(workspaceId)
                        } else {
                            coderClient.stopWorkspace(workspaceId)
                        }
                    } else {
                        Log.w(TAG, "No GitHub Actions run found for $gitHeadSha, retrying later")
                        return Result.retry()
                    }
                }
            } else {
                Log.w(TAG, "SHA mismatch: workspace=$gitHeadSha, github=$remoteSha - uncommitted work exists")
                // Notify UI about uncommitted changes (via notification or broadcast)
                notifyUncommittedChanges(workspaceId, gitHeadSha, remoteSha)
                return Result.retry()
            }
        } else {
            Log.w(TAG, "Workspace $workspaceId has no git HEAD SHA")
        }
    }

    private fun notifyUncommittedChanges(workspaceId: String, workspaceSha: String, githubSha: String) {
        // Could send a broadcast or notification here
        Log.w(TAG, "UNCOMMITTED: workspace=$workspaceId local=$workspaceSha remote=$githubSha")
    }

    companion object {
        fun schedulePeriodic(context: Context) {
            val request = PeriodicWorkRequest.Builder(SyncPruneWorker::class.java, SYNC_INTERVAL_MINUTES, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }

        fun cancelAll(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        }

        fun triggerNow(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "SyncPruneWorker_OnDemand",
                ExistingPeriodicWorkPolicy.REPLACE,
                androidx.work.OneTimeWorkRequest.Builder(SyncPruneWorker::class.java).build()
            )
        }
    }
}

private fun AppSettings.isConfigured(): Boolean {
    return coderUrl.isNotBlank() && coderSessionToken.isNotBlank() &&
           githubOwner.isNotBlank() && githubRepo.isNotBlank() && githubPat.isNotBlank()
}

private fun File.walkTopDown(): Sequence<File> = sequence {
    if (isDirectory) {
        listFiles()?.forEach { it.walkTopDown().forEach { yield(it) } }
    }
    yield(this)
}