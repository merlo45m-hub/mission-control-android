package com.merlo45m.missioncontrol.model

import kotlinx.serialization.Serializable

@Serializable
data class GitHubCommit(
    val sha: String,
    val commit: CommitInfo
) {
    @Serializable
    data class CommitInfo(
        val author: Author,
        val message: String
    )
    @Serializable
    data class Author(
        val name: String,
        val email: String,
        val date: String
    )
}

@Serializable
data class WorkflowRun(
    val id: Long,
    val name: String,
    val head_branch: String,
    val head_sha: String,
    val status: String,           // queued, in_progress, completed
    val conclusion: String?,      // success, failure, cancelled, skipped
    val html_url: String,
    val created_at: String,
    val updated_at: String
)

@Serializable
data class WorkflowRunsResponse(
    val total_count: Int,
    val workflow_runs: List<WorkflowRun>
)

@Serializable
data class Artifact(
    val id: Long,
    val name: String,
    val size_in_bytes: Long,
    val archive_download_url: String,
    val expired: Boolean
)

@Serializable
data class ArtifactsResponse(
    val total_count: Int,
    val artifacts: List<Artifact>
)