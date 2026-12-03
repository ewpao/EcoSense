package com.ecosense.app.feature.advisor

import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collect
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSource

internal class OpenAiCompatibleGateway(
    private val settings: ByokSettings,
    http: OkHttpClient = sharedClient
) : AiGateway {
    private val client = http.newBuilder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).build()
    override val configured = true
    override val host: String = settings.recipient

    override suspend fun status(token: String): AiAccess {
        val test = AiChatRequest("test", "只回复 OK。", emptyList(), emptyList())
        var hasReply = false
        stream(token, test, maxTokens = 16).collect { if (it is AiEvent.Delta && it.text.isNotBlank()) hasReply = true }
        if (!hasReply) throw AiFailure("empty_reply")
        return AiAccess(settings.model)
    }

    override fun chat(token: String, request: AiChatRequest): Flow<AiEvent> = stream(token, request, MAX_AI_REPLY_TOKENS)

    private fun stream(token: String, prompt: AiChatRequest, maxTokens: Int): Flow<AiEvent> = callbackFlow {
        if (!validApiKey(token)) throw AiFailure("api_key_format")
        val payload = encodeByokRequest(settings, prompt, maxTokens)
        if (payload.toByteArray(Charsets.UTF_8).size > MAX_AI_REQUEST_BYTES) throw AiFailure("request_too_large")
        val request = Request.Builder().url(settings.endpoint)
            .header("Authorization", "Bearer $token")
            .header("Accept", "text/event-stream")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        val call = client.newCall(request)
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { close(e.byokFailure()) }

            override fun onResponse(call: Call, response: Response) {
                try {
                    response.use {
                        if (!it.isSuccessful) throw byokHttpError(it.code)
                        if (!it.header("Content-Type").orEmpty().substringBefore(';').trim().equals("text/event-stream", true)) {
                            throw AiFailure("upstream_protocol")
                        }
                        val source = it.body?.source() ?: throw AiFailure("incomplete_reply")
                        if (trySendBlocking(AiEvent.Meta(AiAccess(settings.model))).isSuccess) {
                            readCompatibleEvents(source, prompt.webSearch) { event -> trySendBlocking(event).isSuccess }
                        }
                    }
                    close()
                } catch (error: Exception) {
                    close(error.byokFailure())
                }
            }
        })
        awaitClose { call.cancel() }
    }

    private companion object {
        val sharedClient = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(65, TimeUnit.SECONDS).callTimeout(90, TimeUnit.SECONDS).build()
    }
}

@Serializable
private data class CompatibleMessage(val role: String, val content: String)

@Serializable
private data class CompatibleThinking(val type: String)

@Serializable
private data class CompatibleTool(val type: String)

@Serializable
private data class CompatibleRequest(
    val model: String,
    val messages: List<CompatibleMessage>,
    val stream: Boolean,
    val max_tokens: Int,
    val thinking: CompatibleThinking? = null,
    val tools: List<CompatibleTool>? = null
)

internal fun encodeByokRequest(settings: ByokSettings, request: AiChatRequest, maxTokens: Int = MAX_AI_REPLY_TOKENS): String {
    if (request.experiments.isNotEmpty()) throw AiFailure("experiment_local_only")
    if (request.webSearch && !settings.supportsWebSearch) throw AiFailure("web_search_unavailable")
    val system = buildString {
        appendLine(advisorProductContext)
        append("请用中文解释测量方法和治理建议。")
        append("如果附带记录，按 R 编号引用本机提供的摘要，保留数值、单位和评价原因。缺少条件时说明缺项。")
        if (request.webSearch) {
            append("用户开启了网页搜索。需要外部资料时优先检索官方来源，搜索词使用公开主题和标准名称。")
        }
    }
    val question = if (request.records.isEmpty()) request.question else
        "${request.question}\n\n本轮授权的化名监测摘要（JSON）\n${aiJson.encodeToString(request.records)}"
    val messages = listOf(CompatibleMessage("system", system)) +
        request.history.takeLast(8).map { CompatibleMessage(it.role, it.text) } + CompatibleMessage("user", question)
    return aiJson.encodeToString(CompatibleRequest(
        model = settings.model,
        messages = messages,
        stream = true,
        max_tokens = maxTokens,
        thinking = CompatibleThinking("disabled").takeIf { settings.isOfficialDeepSeek },
        tools = listOf(CompatibleTool("deepseek_web_search")).takeIf { request.webSearch }
    ))
}

@Serializable
private data class CompatibleChunk(val choices: List<CompatibleChoice> = emptyList(), val error: CompatibleError? = null)

@Serializable
private data class CompatibleChoice(val index: Int = 0, val delta: CompatibleDelta? = null, val finish_reason: String? = null)

@Serializable
private data class CompatibleDelta(val content: String? = null, val annotations: JsonElement? = null)

@Serializable
private data class CompatibleError(val message: String? = null)

internal fun readCompatibleEvents(source: BufferedSource, webSearch: Boolean = false, emit: (AiEvent) -> Boolean) {
    // DeepSeek includes the search results and citations together in its last chunk.
    val maxEventBytes = if (webSearch) 512 * 1_024 else MAX_AI_REQUEST_BYTES
    val data = StringBuilder()
    while (!source.exhausted()) {
        val line = try { source.readUtf8LineStrict(maxEventBytes.toLong()) }
            catch (_: java.io.EOFException) { throw AiFailure("incomplete_reply") }
        if (line.isEmpty() && data.isNotEmpty()) {
            val payload = data.toString().trim()
            data.clear()
            if (payload == "[DONE]") {
                emit(AiEvent.Done)
                return
            }
            val chunk = aiJson.decodeFromString<CompatibleChunk>(payload)
            if (chunk.error != null) throw AiFailure("api_upstream")
            val choice = chunk.choices.firstOrNull { it.index == 0 }
            if (choice?.finish_reason == "content_filter") throw AiFailure("api_filtered")
            val content = choice?.delta?.content
            if (!content.isNullOrEmpty() && !emit(AiEvent.Delta(content))) return
            if (webSearch) {
                val links = webCitations(choice?.delta?.annotations)
                if (links.isNotEmpty() && !emit(AiEvent.WebSources(links))) return
            }
        } else if (line.startsWith("data:")) {
            if (data.isNotEmpty()) data.append('\n')
            data.append(line.removePrefix("data:").removePrefix(" "))
            if (data.length > maxEventBytes) throw AiFailure("upstream_protocol")
        }
    }
    throw AiFailure("incomplete_reply")
}

private fun webCitations(annotations: JsonElement?): List<AiWebSource> =
    (annotations as? JsonArray).orEmpty().mapNotNull { item ->
        val annotation = item as? JsonObject ?: return@mapNotNull null
        if (annotation.string("type") != "url_citation") return@mapNotNull null
        val citation = annotation["url_citation"] as? JsonObject ?: return@mapNotNull null
        val url = citation.string("url")?.let(::webSourceUrl) ?: return@mapNotNull null
        val title = citation.string("title")?.trim()?.take(160).orEmpty().ifEmpty { url.host }
        AiWebSource(url.toString(), title)
    }.distinctBy(AiWebSource::url).take(16)

private fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

internal fun webSourceUrl(value: String): HttpUrl? = value
    .takeIf { it.length <= 2_048 && it.none(Char::isISOControl) }?.toHttpUrlOrNull()
    ?.takeIf { it.username.isEmpty() && it.password.isEmpty() }

private fun byokHttpError(code: Int) = AiFailure(when (code) {
    400, 404, 422 -> "api_configuration"
    401, 403 -> "api_auth"
    402 -> "api_billing"
    429 -> "api_rate"
    in 300..399 -> "api_redirect"
    else -> "api_upstream"
})

private fun Exception.byokFailure() = when (this) {
    is AiFailure -> this
    is SocketTimeoutException -> AiFailure("timeout")
    is IOException -> AiFailure("network")
    is SerializationException -> AiFailure("upstream_protocol")
    else -> AiFailure("api_upstream")
}
