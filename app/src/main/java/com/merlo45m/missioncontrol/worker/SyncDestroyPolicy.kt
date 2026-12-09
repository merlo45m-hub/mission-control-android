package com.merlo45m.missioncontrol.worker

/**
 * Pure decision logic for the sync-verify-prune gate. Kept free of Android/Coder
 * dependencies so the "never delete with uncommitted work" rule can be unit tested
 * on the JVM.
 */
sealed interface SyncDestroyCheck {
    data class Ready(val workspaceSha: String, val remoteSha: String) : SyncDestroyCheck
    data class Dirty(val dirtyCount: Int, val workspaceSha: String?, val remoteSha: String?) : SyncDestroyCheck
    data class ShaMismatch(val workspaceSha: String, val remoteSha: String) : SyncDestroyCheck
    data class NoRun(val workspaceSha: String, val remoteSha: String) : SyncDestroyCheck
    data class UnknownSha(val workspaceSha: String?) : SyncDestroyCheck
}

object SyncDestroyPolicy {
    const val NO_SHA = "none"

    /**
     * Should the sync/execution step run before the gate? True when there is
     * uncommitted work, a missing/unusable SHA, or the workspace is behind remote.
     */
    fun needsPreSync(dirtyCount: Int, workspaceSha: String?, remoteSha: String?): Boolean =
        dirtyCount != 0 ||
            workspaceSha.isNullOrBlank() ||
            workspaceSha == NO_SHA ||
            remoteSha.isNullOrBlank() ||
            workspaceSha != remoteSha

    /**
     * The gate itself. Destroy is allowed only when the workspace is clean, its
     * HEAD equals GitHub's HEAD, and a matching workflow run exists.
     */
    fun evaluate(
        dirtyCount: Int,
        workspaceSha: String?,
        remoteSha: String?,
        workflowRunOk: Boolean
    ): SyncDestroyCheck {
        if (dirtyCount != 0) {
            return SyncDestroyCheck.Dirty(dirtyCount, workspaceSha, remoteSha)
        }
        val ws = workspaceSha?.takeIf { it.isNotBlank() && it != NO_SHA }
        if (ws == null) {
            return SyncDestroyCheck.UnknownSha(workspaceSha)
        }
        val remote = remoteSha?.takeIf { it.isNotBlank() && it != NO_SHA }
        if (remote == null) {
            return SyncDestroyCheck.ShaMismatch(ws, remoteSha.orEmpty())
        }
        if (ws != remote) {
            return SyncDestroyCheck.ShaMismatch(ws, remote)
        }
        if (!workflowRunOk) {
            return SyncDestroyCheck.NoRun(ws, remote)
        }
        return SyncDestroyCheck.Ready(ws, remote)
    }
}