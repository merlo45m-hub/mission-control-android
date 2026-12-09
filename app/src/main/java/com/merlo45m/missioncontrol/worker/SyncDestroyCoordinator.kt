package com.merlo45m.missioncontrol.worker

import com.merlo45m.missioncontrol.model.Workspace
import com.merlo45m.missioncontrol.network.CoderClient
import com.merlo45m.missioncontrol.network.GitHubClient

sealed interface PrepareForDestroy {
    data class Ready(val workspace: Workspace, val workspaceSha: String, val remoteSha: String) : PrepareForDestroy
    data class Blocked(
        val reason: String,
        val dirtyCount: Int,
        val workspaceSha: String?,
        val remoteSha: String?
    ) : PrepareForDestroy
    data class SyncFailed(val message: String) : PrepareForDestroy
}

class SyncDestroyCoordinator(
    private val coder: CoderClient,
    private val github: GitHubClient
) {
    suspend fun prepare(workspace: Workspace, branch: String): PrepareForDestroy {
        val initial = coder.getWorkspaceTelemetry(workspace.id).getOrNull()
            ?: return PrepareForDestroy.Blocked("could not refresh workspace telemetry", 0, null, null)

        val initialSha = initial.gitHeadSha()
        if (initialSha.isNullOrBlank() || initialSha == SyncDestroyPolicy.NO_SHA) {
            return PrepareForDestroy.Blocked("workspace has no git HEAD SHA", 0, initialSha, null)
        }

        val remote = github.getLatestCommit(branch).getOrNull()
            ?: return PrepareForDestroy.Blocked(
                "could not fetch GitHub HEAD",
                initial.dirtyFilesCount(),
                initialSha,
                null
            )

        if (SyncDestroyPolicy.needsPreSync(initial.dirtyFilesCount(), initialSha, remote)) {
            val agentId = initial.primaryAgentId()
            if (agentId == null) {
                return PrepareForDestroy.Blocked("no primary agent to sync", initial.dirtyFilesCount(), initialSha, remote)
            }
            val sync = coder.execWorkspaceAgent(agentId, "/usr/local/bin/coder-threshold-sync")
            if (sync.isFailure) {
                return PrepareForDestroy.SyncFailed(sync.exceptionOrNull()?.message ?: "coder-threshold-sync failed")
            }

            val refreshed = coder.getWorkspaceTelemetry(workspace.id).getOrNull()
                ?: return PrepareForDestroy.Blocked(
                    "could not refresh workspace telemetry after sync",
                    initial.dirtyFilesCount(),
                    initialSha,
                    remote
                )
            val remoteAfter = github.getLatestCommit(branch).getOrNull()
                ?: return PrepareForDestroy.Blocked(
                    "could not re-fetch GitHub HEAD after sync",
                    refreshed.dirtyFilesCount(),
                    refreshed.gitHeadSha(),
                    remote
                )
            val check = SyncDestroyPolicy.evaluate(
                refreshed.dirtyFilesCount(),
                refreshed.gitHeadSha(),
                remoteAfter,
                hasRunFor(refreshed.gitHeadSha())
            )
            return toResult(check, refreshed)
        }

        val check = SyncDestroyPolicy.evaluate(
            initial.dirtyFilesCount(),
            initialSha,
            remote,
            hasRunFor(initialSha)
        )
        return toResult(check, initial)
    }

    private suspend fun hasRunFor(sha: String): Boolean {
        val runs = github.getWorkflowRuns(5)
        return runs.isSuccess && runs.getOrNull()?.any { it.head_sha == sha } == true
    }

    private fun toResult(check: SyncDestroyCheck, workspace: Workspace): PrepareForDestroy = when (check) {
        is SyncDestroyCheck.Ready -> PrepareForDestroy.Ready(workspace, check.workspaceSha, check.remoteSha)
        is SyncDestroyCheck.Dirty -> PrepareForDestroy.Blocked(
            "uncommitted changes (${check.dirtyCount}); sync them first",
            check.dirtyCount,
            check.workspaceSha,
            check.remoteSha
        )
        is SyncDestroyCheck.ShaMismatch -> PrepareForDestroy.Blocked(
            "SHA mismatch: workspace=${check.workspaceSha}, github=${check.remoteSha}",
            workspace.dirtyFilesCount(),
            check.workspaceSha,
            check.remoteSha
        )
        is SyncDestroyCheck.NoRun -> PrepareForDestroy.Blocked(
            "no matching GitHub Actions run for ${check.workspaceSha}",
            workspace.dirtyFilesCount(),
            check.workspaceSha,
            check.remoteSha
        )
        is SyncDestroyCheck.UnknownSha -> PrepareForDestroy.Blocked(
            "workspace has no git HEAD SHA",
            workspace.dirtyFilesCount(),
            check.workspaceSha,
            remoteSha = null
        )
    }
}