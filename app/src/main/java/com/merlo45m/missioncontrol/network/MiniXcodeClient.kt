package com.merlo45m.missioncontrol.network

import com.merlo45m.missioncontrol.model.AppSettings
import com.merlo45m.missioncontrol.model.MiniXcodeBuild
import com.merlo45m.missioncontrol.model.MiniXcodeBuildListResponse
import com.merlo45m.missioncontrol.model.MiniXcodeBuildLogsResponse
import com.merlo45m.missioncontrol.model.MiniXcodeTriggerRequest
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.contentType
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

class MiniXcodeClient(settings: AppSettings) {
    private val baseUrl = settings.miniXcodeUrl.trimEnd('/')
    private val client = HttpClient(CIO) {
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true })
        }
        expectSuccess = false
    }

    private fun requireConfigured(): String? {
        return if (baseUrl.isBlank()) {
            "Mini-Xcode URL is not configured. Add it in Settings."
        } else {
            null
        }
    }

    private fun failure(response: HttpResponse): Exception {
        val body = try {
            response.body<String>()
        } catch (_: Exception) {
            ""
        }
        val detail = body.ifBlank { response.status.toString() }
        return Exception("Mini-Xcode HTTP ${response.status}: $detail")
    }

    suspend fun triggerBuild(repo: String, branch: String): Result<MiniXcodeBuild> {
        val missing = requireConfigured()
        if (missing != null) return Result.failure(Exception(missing))
        return try {
            val response = client.post("$baseUrl/api/trigger-build") {
                contentType(ContentType.Application.Json)
                setBody(MiniXcodeTriggerRequest(repo = repo, branch = branch))
            }
            if (response.status == HttpStatusCode.OK || response.status == HttpStatusCode.Accepted) {
                Result.success(response.body<MiniXcodeBuild>())
            } else {
                Result.failure(failure(response))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun listBuilds(): Result<List<MiniXcodeBuild>> {
        val missing = requireConfigured()
        if (missing != null) return Result.failure(Exception(missing))
        return try {
            val response = client.get("$baseUrl/api/builds")
            if (response.status == HttpStatusCode.OK) {
                Result.success(response.body<MiniXcodeBuildListResponse>().builds)
            } else {
                Result.failure(failure(response))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun buildLogs(buildId: String): Result<String> {
        val missing = requireConfigured()
        if (missing != null) return Result.failure(Exception(missing))
        return try {
            val response = client.get("$baseUrl/api/builds/$buildId/logs")
            if (response.status == HttpStatusCode.OK) {
                Result.success(response.body<MiniXcodeBuildLogsResponse>().logs)
            } else {
                Result.failure(failure(response))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun close() {
        client.close()
    }
}
