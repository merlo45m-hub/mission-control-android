package com.merlo45m.missioncontrol.worker

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker.Result as WorkResult
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.merlo45m.missioncontrol.MissionControlApplication
import com.merlo45m.missioncontrol.model.AppSettings
import com.merlo45m.missioncontrol.model.SettingsStore
import com.merlo45m.missioncontrol.model.Workspace
import com.merlo45m.missioncontrol.network.CoderClient
import com.merlo45m.missioncontrol.network.GitHubClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

class SyncPruneWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    companion object {
        const val WORK_NAME = "SyncPruneWorker"
        const val TAG = "SyncPruneWorker"
        private const val SYNC_INTERVAL_MINUTES = 15L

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
                ExistingWorkPolicy.REPLACE,
                androidx.work.OneTimeWorkRequest.Builder(SyncPruneWorker::class.java).build()
            )
        }
    }

    private lateinit var currentSettings: AppSettings

    private val settingsStore by lazy {
        val app = applicationContext as MissionControlApplication
        SettingsStore(app.dataStore)
    }

    private val coderClient by lazy {
        CoderClient(currentSettings)
    }

    private val githubClient by lazy {
        GitHubClient(currentSettings)
    }

    private val syncDestroyCoordinator by lazy { SyncDestroyCoordinator(coderClient, githubClient) }

    override suspend fun doWork(): WorkResult = withContext(Dispatchers.IO) {
        currentSettings = settingsStore.getSettings()
        val settings = currentSettings
        if (!settings.isConfigured()) {
            Log.d(TAG, "Settings not configured, skipping sync")
            return@withContext WorkResult.success()
        }

        try {
            // 1. Local Cache Check
            checkLocalCache(settings)

            // 2. Fetch workspaces
            val workspacesResult = coderClient.getWorkspaces()
            if (workspacesResult.isFailure) {
                return@withContext WorkResult.retry()
            }

            val workspaces = workspacesResult.getOrNull() ?: emptyList()
            if (workspaces.isEmpty()) {
                Log.d(TAG, "No workspaces found")
                return@withContext WorkResult.success()
            }

            // Process each workspace
            for (workspace in workspaces) {
                val result = processWorkspace(workspace, settings)
                if (result !is WorkResult.Success) return@withContext result
            }

            WorkResult.success()
        } catch (e: Exception) {
            Log.e(TAG, "SyncPruneWorker failed", e)
            WorkResult.retry()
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

    private suspend fun processWorkspace(workspace: Workspace, settings: AppSettings): WorkResult {
        val workspaceId = workspace.id
        var diskUsedMb = workspace.diskUsedMb()
        var gitHeadSha = workspace.gitHeadSha()
        var dirtyCount = workspace.dirtyFilesCount()

        Log.d(TAG, "Workspace $workspaceId: disk=${diskUsedMb}MB, sha=$gitHeadSha, dirty=$dirtyCount")

        // Check threshold
        val shouldSync = diskUsedMb >= settings.workspaceDiskCapMb || dirtyCount > 0
        if (!shouldSync) {
            Log.d(TAG, "Workspace $workspaceId below thresholds, skipping")
            return WorkResult.success()
        }

        return when (val result = syncDestroyCoordinator.prepare(workspace, settings.githubBranch)) {
            is PrepareForDestroy.Ready -> {
                Log.i(TAG, "Gate passed for ${result.workspaceSha}; ${if (settings.destroyInsteadOfStop) "destroying" else "stopping"} workspace")
                val destroyed = if (settings.destroyInsteadOfStop) {
                    coderClient.destroyWorkspace(workspace.id)
                } else {
                    coderClient.stopWorkspace(workspace.id)
                }
                if (destroyed.isSuccess) {
                    WorkResult.success()
                } else {
                    Log.w(TAG, "Destroy/stop failed: ${destroyed.exceptionOrNull()?.message}")
                    WorkResult.retry()
                }
            }
            is PrepareForDestroy.Blocked -> {
                Log.w(TAG, "Refusing to destroy ${workspace.id}: ${result.reason} (dirty=${result.dirtyCount}, sha=${result.workspaceSha}, remote=${result.remoteSha})")
                notifyUncommittedChanges(workspaceId, result.workspaceSha.orEmpty(), result.remoteSha.orEmpty())
                WorkResult.retry()
            }
            is PrepareForDestroy.SyncFailed -> {
                Log.w(TAG, "Sync failed for ${workspace.id}: ${result.message}")
                notifyUncommittedChanges(workspaceId, "", "")
                WorkResult.retry()
            }
        }
    }

    private fun notifyUncommittedChanges(workspaceId: String, workspaceSha: String, githubSha: String) {
        // Could send a broadcast or notification here
        Log.w(TAG, "UNCOMMITTED: workspace=$workspaceId local=$workspaceSha remote=$githubSha")
    }
}

private fun AppSettings.isConfigured(): Boolean =
    coderUrl.isNotBlank() && coderSessionToken.isNotBlank() &&
        githubOwner.isNotBlank() && githubRepo.isNotBlank() && githubPat.isNotBlank()