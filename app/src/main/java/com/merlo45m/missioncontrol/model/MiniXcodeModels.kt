package com.merlo45m.missioncontrol.model

import kotlinx.serialization.Serializable

@Serializable
data class MiniXcodeBuild(
    val id: String,
    val repo: String,
    val branch: String,
    val workflow: String = "ios-preview.yml",
    val status: String,
    val commit_sha: String? = null,
    val preview_key: String? = null,
    val preview_url: String? = null,
    val artifact_url: String? = null,
    val logs: String? = null,
    val error: String? = null,
    val created_at: String,
    val updated_at: String? = null,
)

@Serializable
data class MiniXcodeBuildListResponse(val builds: List<MiniXcodeBuild>)

@Serializable
data class MiniXcodeBuildLogsResponse(
    val build_id: String,
    val logs: String,
)

@Serializable
data class MiniXcodeTriggerRequest(
    val repo: String,
    val branch: String,
)

fun MiniXcodeBuild.previewUrl(): String =
    preview_url
        ?: preview_key
            ?.let { "https://appetize.io/embed/$it?device=iphone15pro&scale=75&autoplay=true" }
        .orEmpty()
