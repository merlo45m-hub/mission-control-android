package com.merlo45m.missioncontrol.network

import com.merlo45m.missioncontrol.model.AppSettings
import com.merlo45m.missioncontrol.model.GitHubCommit
import com.merlo45m.missioncontrol.model.WorkflowRun
import com.merlo45m.missioncontrol.model.WorkflowRunsResponse
import com.merlo45m.missioncontrol.model.Artifact
import com.merlo45m.missioncontrol.model.ArtifactsResponse
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.engine.cio.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.plugins.auth.*
import io.ktor.client.plugins.auth.providers.*
import io.ktor.client.plugins.HttpRequestHeaders
import io.ktor.client.plugins.HttpRequestHeaders.Companion.install
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

class GitHubClient(private val settings: AppSettings) {
    private val client = HttpClient(CIO) {
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true })
        }
        install(Auth) {
            bearer {
                loadTokens { BearerTokens(settings.githubPat, "") }
            }
        }
        defaultRequest {
            header(HttpHeaders.Accept, "application/vnd.github+json")
            header(HttpHeaders.UserAgent, "MissionControl-Android/1.0")
        }
        expectSuccess = false
    }

    private val baseUrl = "https://api.github.com"
    private val owner = settings.githubOwner
    private val repo = settings.githubRepo

    suspend fun getLatestCommit(branch: String = settings.githubBranch): Result<String> = try {
        val response = client.get("$baseUrl/repos/$owner/$repo/commits/$branch")
        if (response.status == HttpStatusCode.OK) {
            val commit = response.body<GitHubCommit>()
            Result.success(commit.sha)
        } else {
            Result.failure(Exception("Failed to fetch latest commit: ${response.status}"))
        }
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun getWorkflowRuns(perPage: Int = 10): Result<List<WorkflowRun>> = try {
        val response = client.get("$baseUrl/repos/$owner/$repo/actions/runs") {
            parameter("per_page", perPage.toString())
        }
        if (response.status == HttpStatusCode.OK) {
            val body = response.body<WorkflowRunsResponse>()
            Result.success(body.workflow_runs)
        } else {
            Result.failure(Exception("Failed to fetch workflow runs: ${response.status}"))
        }
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun getLatestApkArtifactUrl(runId: Long): Result<String> = try {
        val response = client.get("$baseUrl/repos/$owner/$repo/actions/runs/$runId/artifacts")
        if (response.status == HttpStatusCode.OK) {
            val body = response.body<ArtifactsResponse>()
            val apkArtifact = body.artifacts.find { it.name == "app-release" }
            if (apkArtifact != null) {
                Result.success(apkArtifact.archive_download_url)
            } else {
                Result.failure(Exception("No app-release artifact found"))
            }
        } else {
            Result.failure(Exception("Failed to fetch artifacts: ${response.status}"))
        }
    } catch (e: Exception) {
        Result.failure(e)
    }

    fun downloadApkStream(url: String): Result<io.ktor.utils.io.ByteReadChannel> = try {
        val response = client.prepareGet(url).execute()
        if (response.status == HttpStatusCode.OK) {
            Result.success(response.bodyAsChannel())
        } else {
            Result.failure(Exception("Failed to download APK: ${response.status}"))
        }
    } catch (e: Exception) {
        Result.failure(e)
    }

    fun close() {
        client.close()
    }
}