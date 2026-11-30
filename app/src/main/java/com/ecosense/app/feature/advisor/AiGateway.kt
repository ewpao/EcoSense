package com.ecosense.app.feature.advisor

import java.io.BufferedReader
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

internal interface AiGateway {
    val configured: Boolean
    val host: String?
    val onDevice: Boolean get() = false
    suspend fun status(token: String): AiAccess
    fun chat(token: String, request: AiChatRequest): Flow<AiEvent>
}

internal class HttpsAiGateway(
    baseUrl: String,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(65, TimeUnit.SECONDS)
        .callTimeout(72, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()
) : AiGateway {
    private val base = baseUrl.trimEnd('/').toHttpUrlOrNull()?.takeIf {
        it.isHttps && it.username.isEmpty() && it.password.isEmpty() && it.query == null && it.fragment == null
    }
    override val configured: Boolean = base != null
    override val host: String? = base?.host

    override suspend fun status(token: String): AiAccess = suspendCancellableCoroutine { caller ->
        val call = client.newCall(request(token, "status").get().build())
        caller.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (caller.isActive) caller.resumeWithException(e.asAiFailure())
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    val access = response.use {
                        it.requireSuccess()
                        aiJson.decodeFromString<AiAccess>(it.smallBody()).also(::validateAccess)
                    }
                    if (caller.isActive) caller.resume(access)
                } catch (err: Exception) {
                    if (caller.isActive) caller.resumeWithException(err.asAiFailure())
                }
            }
        })
    }

    override fun chat(token: String, request: AiChatRequest): Flow<AiEvent> = callbackFlow {
        val wire = aiJson.encodeToString(request)
        if (wire.toByteArray(Charsets.UTF_8).size > MAX_AI_REQUEST_BYTES) throw AiFailure("request_too_large")
        val call = client.newCall(request(token, "chat")
            .header("Accept", "text/event-stream")
            .post(wire.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build())
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                close(e.asAiFailure())
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    response.use {
                        it.requireSuccess()
                        if (it.header("Content-Type")?.substringBefore(';') != "text/event-stream") {
                            throw AiFailure("upstream_protocol")
                        }
                        val reader = it.body?.charStream()?.buffered() ?: throw AiFailure("incomplete_reply")
                        readAiEvents(reader, request.requestId) { event -> trySendBlocking(event).isSuccess }
                    }
                    close()
                } catch (err: Exception) {
                    close(err.asAiFailure())
                }
            }
        })
        awaitClose { call.cancel() }
    }

    private fun request(token: String, path: String): Request.Builder {
        val url = base?.newBuilder()?.addPathSegments("v1/ai/$path")?.build()
            ?: throw AiFailure("unconfigured")
        if (!aiCredentialPattern.matches(token)) throw AiFailure("credential_format")
        return Request.Builder().url(url).header("Authorization", "Bearer $token")
    }
}

@Serializable
private data class MetaPacket(
    val requestId: String,
    val model: String,
    val remaining: Int,
    val dailyLimit: Int,
    val expiresAt: String
)

internal fun readAiEvents(reader: BufferedReader, requestId: String, emit: (AiEvent) -> Boolean) {
    var eventName = ""
    var seenMeta = false
    val data = StringBuilder()
    while (true) {
        val line = reader.readLine() ?: throw AiFailure("incomplete_reply")
        if (line.isEmpty()) {
            if (data.isNotEmpty()) {
                val event = when (eventName) {
                    "meta" -> {
                        val packet = aiJson.decodeFromString<MetaPacket>(data.toString())
                        if (seenMeta || packet.requestId != requestId) throw AiFailure("upstream_protocol")
                        seenMeta = true
                        AiEvent.Meta(AiAccess(packet.model, packet.remaining, packet.dailyLimit, packet.expiresAt)
                            .also(::validateAccess))
                    }
                    "delta" -> {
                        if (!seenMeta) throw AiFailure("upstream_protocol")
                        AiEvent.Delta(aiJson.decodeFromString<AiDelta>(data.toString()).text)
                    }
                    "done" -> {
                        if (!seenMeta) throw AiFailure("upstream_protocol")
                        AiEvent.Done
                    }
                    "error" -> throw AiFailure(aiJson.decodeFromString<AiError>(data.toString()).code)
                    else -> null
                }
                if (event != null && (!emit(event) || event == AiEvent.Done)) return
            }
            eventName = ""
            data.clear()
        } else if (line.startsWith("event:")) {
            eventName = line.removePrefix("event:").trimStart()
        } else if (line.startsWith("data:")) {
            if (data.isNotEmpty()) data.append('\n')
            data.append(line.removePrefix("data:").removePrefix(" "))
            if (data.length > MAX_AI_REQUEST_BYTES) throw AiFailure("upstream_protocol")
        }
    }
}

private fun validateAccess(access: AiAccess) {
    if (access.model.isBlank() || access.expiresAt.isNullOrBlank() || access.dailyLimit == null || access.remaining == null ||
        access.dailyLimit < 1 || access.remaining !in 0..access.dailyLimit) {
        throw AiFailure("upstream_protocol")
    }
}

private fun Response.requireSuccess() {
    if (isSuccessful) return
    val code = try { aiJson.decodeFromString<AiError>(smallBody()).code } catch (_: Exception) { null }
    throw AiFailure(code ?: when (this.code) {
        401, 403 -> "invalid_credential"
        429 -> "quota_exhausted"
        else -> "upstream_unavailable"
    })
}

private fun Response.smallBody(): String {
    val source = body?.source() ?: throw AiFailure("upstream_protocol")
    if (source.request(16_385L)) throw AiFailure("upstream_protocol")
    return source.readUtf8()
}

private fun Exception.asAiFailure(): AiFailure = when (this) {
    is AiFailure -> this
    is SocketTimeoutException -> AiFailure("timeout")
    is IOException -> AiFailure("network")
    is SerializationException -> AiFailure("upstream_protocol")
    else -> AiFailure("upstream_unavailable")
}
