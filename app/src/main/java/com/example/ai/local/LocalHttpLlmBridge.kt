package com.example.ai.local

import com.example.core.ai.agent.AgentPlanResponse
import com.example.core.ai.agent.AgentPlanningRequest
import com.example.core.ai.agent.AiModelBridge
import com.example.core.ai.agent.EmbeddedLocalAgentBridge
import com.example.core.ai.agent.LocalLlmBackendKind
import com.example.core.ai.agent.LocalLlmEndpointConfig
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/**
 * HTTP bridge targeting local/LAN LLM servers (Ollama `/api/chat` or llama.cpp OpenAI
 * `/v1/chat/completions`) with strict JSON tool calling schemas and automatic fallback to
 * [EmbeddedLocalAgentBridge]. Isolated inside `com.example.ai.local`.
 */
class LocalHttpLlmBridge(
  private val embeddedFallback: EmbeddedLocalAgentBridge = EmbeddedLocalAgentBridge(),
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
  workDispatcher: CoroutineDispatcher? = null,
) : AiModelBridge {

  @Suppress("UNUSED")
  private val plannerFallback: EmbeddedLocalAgentBridge =
    workDispatcher?.let { EmbeddedLocalAgentBridge(workDispatcher = it) } ?: embeddedFallback

  override suspend fun planToolCalls(
    request: AgentPlanningRequest,
    config: LocalLlmEndpointConfig,
  ): Result<AgentPlanResponse> {
    if (config.backendKind == LocalLlmBackendKind.EMBEDDED_HEURISTIC) {
      return plannerFallback.planToolCalls(request, config)
    }

    val remoteResult =
      withContext(ioDispatcher) {
        runCatching {
          val normalizedBase = config.baseUrl.trim().trimEnd('/')
          val (endpointUrl, requestBody) = buildPayload(normalizedBase, request, config)
          val conn = (URL(endpointUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = config.timeoutMs
            readTimeout = config.timeoutMs
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
          }
          try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
              writer.write(requestBody)
              writer.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val responseText =
              stream?.use { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).readText() }
                .orEmpty()
            if (code !in 200..299) {
              error("HTTP $code desde ${config.backendKind.name}: ${responseText.take(240)}")
            }
            AiModelBridge.parseStrictToolCallsJson(
              rawJson = responseText,
              backendUsed = config.backendKind,
            ).getOrThrow()
          } finally {
            conn.disconnect()
          }
        }
      }

    return remoteResult.fold(
      onSuccess = { Result.success(it) },
      onFailure = { err ->
        if (config.fallbackToEmbeddedOnError) {
          plannerFallback.planToolCalls(request, config).map { fallback ->
            fallback.copy(
              usedFallback = true,
              providerNote =
                "Servidor local no accesible (${err.message ?: "sin conexión"}); plan ejecutado con motor heurístico offline.",
            )
          }
        } else {
          Result.failure(err)
        }
      },
    )
  }

  private fun buildPayload(
    baseUrl: String,
    request: AgentPlanningRequest,
    config: LocalLlmEndpointConfig,
  ): Pair<String, String> {
    val systemPrompt =
      "Eres el copiloto de edición de FrameLine Studio. Devuelve únicamente tool calls JSON válidos usando " +
        "exactamente los nombres de herramienta: ritmo_y_cortes, encuadre_y_movimiento, efectos_visuales_y_color, subtitulos_y_audio. " +
        "Schema de herramientas:\n${AiModelBridge.toolSchemasJson()}"

    val userSummary =
      "Proyecto: ${request.projectName} | Duración: ${request.totalDurationMs}ms | Clips vídeo: ${request.videoClipCount} | " +
        "Audio: ${request.audioClipCount} | Subtítulos: ${request.subtitleClipCount} | Hardware: ${request.hardwareTierLabel}\n" +
        "Instrucción del usuario: ${request.userPrompt}"

    val toolsJson = JSONArray(AiModelBridge.toolSchemasJson())
    val messages =
      JSONArray().apply {
        put(JSONObject().put("role", "system").put("content", systemPrompt))
        put(JSONObject().put("role", "user").put("content", userSummary))
      }

    return when (config.backendKind) {
      LocalLlmBackendKind.OLLAMA_HTTP -> {
        val body =
          JSONObject().apply {
            put("model", config.modelName)
            put("stream", false)
            put("messages", messages)
            put("tools", toolsJson)
          }
        "$baseUrl/api/chat" to body.toString()
      }
      LocalLlmBackendKind.LLAMA_CPP_HTTP -> {
        val body =
          JSONObject().apply {
            put("model", config.modelName)
            put("temperature", 0.15)
            put("messages", messages)
            put("tools", toolsJson)
            put("tool_choice", "auto")
          }
        "$baseUrl/v1/chat/completions" to body.toString()
      }
      LocalLlmBackendKind.EMBEDDED_HEURISTIC -> error("Handled prior to network call")
    }
  }
}
