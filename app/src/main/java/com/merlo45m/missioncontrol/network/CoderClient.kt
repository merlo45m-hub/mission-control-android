package com.merlo45m.missioncontrol.network

import com.merlo45m.missioncontrol.model.AppSettings
import com.merlo45m.missioncontrol.model.Workspace
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.engine.cio.*
import io.ktor.client.plugins.websocket.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.plugins.auth.*
import io.ktor.client.plugins.auth.providers.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.websocket.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

class CoderClient(private val settings: AppSettings) {
    private val client = HttpClient(CIO) {
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true })
        }
        install(WebSockets)
        install(Auth) {
            bearer {
                loadTokens { BearerTokens(settings.coderSessionToken, "") }
            }
        }
        defaultRequest {
            header("Coder-Session-Token", settings.coderSessionToken)
        }
        expectSuccess = false
    }

    private val baseUrl = settings.coderUrl.removeTrailingSlash()

    @Serializable
    private data class WorkspacesResponse(
        val workspaces: List<Workspace>
    )

    @Serializable
    private data class WorkspaceDetailResponse(
        val workspace: Workspace
    )

    @Serializable
    private data class ExecRequest(
        val command: String,
        val agent_id: String
    )

    @Serializable
    private data class ExecResponse(
        val success: Boolean,
        val output: String?
    )

    @Serializable
    private data class DestroyRequest(
        val transition: String
    )

    suspend fun getWorkspaces(): Result<List<Workspace>> = try {
        val response = client.get("$baseUrl/api/v2/workspaces") {
            parameter("q", "owner:me")
        }
        if (response.status == HttpStatusCode.OK) {
            val body = response.body<WorkspacesResponse>()
            Result.success(body.workspaces)
        } else {
            Result.failure(Exception("Failed to fetch workspaces: ${response.status}"))
        }
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun getWorkspaceTelemetry(workspaceId: String): Result<Workspace> = try {
        val response = client.get("$baseUrl/api/v2/workspaces/$workspaceId")
        if (response.status == HttpStatusCode.OK) {
            val body = response.body<WorkspaceDetailResponse>()
            Result.success(body.workspace)
        } else {
            Result.failure(Exception("Failed to fetch workspace telemetry: ${response.status}"))
        }
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun execWorkspaceAgent(agentId: String, command: String): Result<String> = try {
        val response = client.post("$baseUrl/api/v2/workspaceagents/$agentId/exec") {
            contentType(ContentType.Application.Json)
            setBody(ExecRequest(command = command, agent_id = agentId))
        }
        if (response.status == HttpStatusCode.OK) {
            val body = response.body<ExecResponse>()
            if (body.success) {
                Result.success(body.output ?: "")
            } else {
                Result.failure(Exception("Exec failed: ${body.output}"))
            }
        } else {
            Result.failure(Exception("Exec request failed: ${response.status}"))
        }
    } catch (e: Exception) {
        Result.failure(e)
    }

    fun streamAgentTerminal(agentId: String): Flow<List<String>> = callbackFlow {
        val buffer = ArrayDeque<String>(500)
        var job: Job? = null

        try {
            job = launch {
                client.webSocket(
                    method = HttpMethod.Get,
                    host = baseUrl.removePrefix("https://").removePrefix("http://"),
                    port = if (baseUrl.startsWith("https://")) 443 else 80,
                    path = "/api/v2/workspaceagents/$agentId/pty?reconnect=true"
                ) {
                    incoming.consumeEach { frame ->
                        when (frame) {
                            is Frame.Text -> {
                                buffer.add(frame.readText())
                                if (buffer.size > 500) buffer.removeFirst()
                                trySend(buffer.toList())
                            }
                            is Frame.Binary -> { }
                            is Frame.Ping, is Frame.Pong -> { }
                            is Frame.Close -> {
                                close()
                            }
                        }
                    }
                }
            }
            job.join()
        } catch (e: Exception) {
            close(e)
        } finally {
            job?.cancel()
        }
        awaitClose { job?.cancel() }
    }

    suspend fun destroyWorkspace(workspaceId: String): Result<Unit> = try {
        val response = client.post("$baseUrl/api/v2/workspaces/$workspaceId/builds") {
            contentType(ContentType.Application.Json)
            setBody(DestroyRequest(transition = "delete"))
        }
        if (response.status == HttpStatusCode.OK || response.status == HttpStatusCode.Accepted) {
            Result.success(Unit)
        } else {
            Result.failure(Exception("Failed to destroy workspace: ${response.status}"))
        }
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun stopWorkspace(workspaceId: String): Result<Unit> = try {
        val response = client.post("$baseUrl/api/v2/workspaces/$workspaceId/builds") {
            contentType(ContentType.Application.Json)
            setBody(DestroyRequest(transition = "stop"))
        }
        if (response.status == HttpStatusCode.OK || response.status == HttpStatusCode.Accepted) {
            Result.success(Unit)
        } else {
            Result.failure(Exception("Failed to stop workspace: ${response.status}"))
        }
    } catch (e: Exception) {
        Result.failure(e)
    }

    fun close() {
        client.close()
    }
}

private fun String.removeTrailingSlash(): String = if (endsWith("/")) substring(0, length - 1) else this