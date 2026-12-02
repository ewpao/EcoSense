package com.ecosense.app.feature.advisor

import android.content.Context
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal data class ByokSettings(val baseUrl: String, val model: String) {
    val endpoint: HttpUrl get() = checkNotNull(baseUrl.toHttpUrlOrNull())
        .newBuilder().addPathSegments("chat/completions").build()
    val recipient: String get() = baseUrl.removePrefix("https://")
    val isOfficialDeepSeek: Boolean get() = endpoint.let { it.isHttps && it.host == "api.deepseek.com" && it.port == 443 }
    val supportsWebSearch: Boolean get() = isOfficialDeepSeek && model == DeepSeek.model &&
        endpoint.encodedPath in setOf("/chat/completions", "/v1/chat/completions")

    companion object {
        val DeepSeek = ByokSettings("https://api.deepseek.com", "deepseek-flash")
        private val modelPattern = Regex("[A-Za-z0-9][A-Za-z0-9._:/-]{0,159}")

        fun parse(address: String, model: String): ByokSettings {
            val input = address.trim()
            val authority = input.substringAfter("://", "").substringBefore('/')
            if (!input.startsWith("https://", ignoreCase = true) || input.length > 512 ||
                input.any { it <= ' ' || it == '\u007f' || it == '\\' } ||
                authority.isBlank() || '@' in authority) throw AiFailure("api_address")
            val url = input.toHttpUrlOrNull()?.takeIf {
                it.isHttps && it.username.isEmpty() && it.password.isEmpty() && it.query == null && it.fragment == null
            } ?: throw AiFailure("api_address")
            // Accept the provider's Base URL or its complete Chat Completions URL.
            val base = url.toString().trimEnd('/').removeSuffix("/chat/completions")
            val cleanedModel = model.trim().takeIf(modelPattern::matches) ?: throw AiFailure("api_model")
            return ByokSettings(base, cleanedModel)
        }
    }
}

internal fun validApiKey(key: String): Boolean = key.length in 1..512 && key.all { it in '!'..'~' }

@Serializable
internal class ByokProfile(
    val id: String,
    val baseUrl: String,
    val model: String,
    val key: String,
    val enabled: Boolean
) {
    fun settings(): ByokSettings = ByokSettings.parse(baseUrl, model)
    fun enabled(value: Boolean) = ByokProfile(id, baseUrl, model, key, value)

    companion object {
        fun create(settings: ByokSettings, key: String) =
            ByokProfile(UUID.randomUUID().toString(), settings.baseUrl, settings.model, key, true)
    }
}

internal interface ByokConfigStore {
    suspend fun read(): ByokProfile?
    suspend fun save(profile: ByokProfile)
    suspend fun clear()
}

internal class KeystoreByokConfigStore(context: Context) : ByokConfigStore {
    private val vault = EncryptedAiFile(context, "eco-ai-byok.v1", "ecosense-ai-byok", maxPlainBytes = 4_096)

    override suspend fun read(): ByokProfile? = vault.read()?.let { bytes ->
        aiJson.decodeFromString<ByokProfile>(bytes.toString(Charsets.UTF_8)).also {
            UUID.fromString(it.id)
            it.settings()
            check(validApiKey(it.key))
        }
    }

    override suspend fun save(profile: ByokProfile) = vault.save(aiJson.encodeToString(profile).toByteArray(Charsets.UTF_8))
    override suspend fun clear() = vault.clear()
}
