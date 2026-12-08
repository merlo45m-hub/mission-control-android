package com.merlo45m.missioncontrol.model

import kotlinx.serialization.Serializable

@Serializable
data class Workspace(
    val id: String,
    val name: String,
    val status: String,
    val latestBuild: Build? = null,
    val owner: Owner? = null,
) {
    @Serializable
    data class Build(
        val resources: List<Resource> = emptyList()
    )

    @Serializable
    data class Resource(
        val agents: List<Agent> = emptyList()
    )

    @Serializable
    data class Agent(
        val id: String,
        val name: String,
        val status: String,
        val metadata: Metadata? = null
    )

    @Serializable
    data class Metadata(
        val disk_used_mb: Long? = null,
        val git_head_sha: String? = null,
        val dirty_files_count: Int? = null
    )

    @Serializable
    data class Owner(
        val id: String,
        val name: String
    )

    fun diskUsedMb(): Long = latestBuild?.resources?.firstOrNull()?.agents?.firstOrNull()?.metadata?.disk_used_mb ?: 0L

    fun gitHeadSha(): String = latestBuild?.resources?.firstOrNull()?.agents?.firstOrNull()?.metadata?.git_head_sha ?: "none"

    fun dirtyFilesCount(): Int = latestBuild?.resources?.firstOrNull()?.agents?.firstOrNull()?.metadata?.dirty_files_count ?: 0

    fun primaryAgentId(): String? = latestBuild?.resources?.firstOrNull()?.agents?.firstOrNull()?.id
}