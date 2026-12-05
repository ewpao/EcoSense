package com.ecosense.app.feature.advisor

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json

internal const val MAX_AI_QUESTION_LENGTH = 2_000
internal const val MAX_AI_REQUEST_BYTES = 65_536
internal const val MAX_AI_REPLY_TOKENS = 1_024
internal val aiCredentialPattern = Regex("eco_[A-Za-z0-9_-]{43}")
internal val aiJson = Json { ignoreUnknownKeys = true }

@Serializable
internal data class AiHistoryMessage(val role: String, val text: String)

@Serializable
internal data class AiEvaluation(
    val status: String,
    val standard: String? = null,
    val reason: String,
    val caveat: String? = null
)

@Serializable
internal data class AiTrendSummary(val ordering: String, val firstToLast: Double)

@Serializable
internal data class AiRecordSummary(
    val ref: String,
    val factor: String,
    val metric: String? = null,
    val unit: String? = null,
    val source: String,
    val durationSec: Int? = null,
    val period: String? = null,
    val calibrated: Boolean,
    val sampleCount: Int,
    val minimum: Double? = null,
    val maximum: Double? = null,
    val mean: Double? = null,
    val leq: Double? = null,
    val trend: AiTrendSummary? = null,
    val evaluation: AiEvaluation
)

@Serializable
internal data class AiChatRequest(
    val requestId: String,
    val question: String,
    val history: List<AiHistoryMessage>,
    val records: List<AiRecordSummary>,
    @Transient val experiments: List<AiExperimentSummary> = emptyList(),
    @Transient val webSearch: Boolean = false,
    @Transient val localContinuation: AdvisorContinuation? = null,
    @Transient val localReportAdvice: Boolean = false
)

@Serializable
internal data class AiAccess(
    val model: String,
    val remaining: Int? = null,
    val dailyLimit: Int? = null,
    val expiresAt: String? = null
)

@Serializable
internal data class AiDelta(val text: String)

@Serializable
internal data class AiError(val code: String)

@Serializable
internal data class AiWebSource(val url: String, val title: String)

internal sealed interface AiEvent {
    data class Meta(val access: AiAccess) : AiEvent
    data class Sources(val ids: List<String>) : AiEvent
    data class WebSources(val links: List<AiWebSource>) : AiEvent
    data class Delta(val text: String) : AiEvent
    data class Continuation(val state: AdvisorContinuation) : AiEvent
    data class ExperimentInterpretation(val refs: List<String>) : AiEvent
    data object Done : AiEvent
}

internal class AiFailure(val code: String) : Exception(code)

internal fun aiErrorMessage(code: String): String = when (code) {
    "unconfigured" -> "这个安装包尚未配置 AI 服务地址。"
    "credential_required" -> "请先在「AI 连接」录入内测凭证。"
    "invalid_credential" -> "内测凭证无效或已撤销。"
    "expired_credential" -> "内测凭证已过期，请领取新凭证。"
    "credential_format" -> "请输入完整的 EcoSense 内测凭证。"
    "credential_storage" -> "未能读取或保存凭证，请重新录入。"
    "api_address" -> "请输入 HTTPS API Base URL，地址中请省略账号、查询参数和片段。"
    "api_model" -> "请输入供应商提供的模型 ID。"
    "api_key_format" -> "请输入有效的 API Key。"
    "api_storage" -> "未能读取或加密保存 API Key，请重新录入。"
    "api_configuration" -> "服务拒绝了请求，请核对 Base URL、模型 ID 和模型的流式接口。"
    "api_auth" -> "供应商拒绝了 API Key，请检查密钥、地域或模型权限。"
    "api_billing" -> "供应商返回计费错误，请检查账号余额或额度。"
    "api_rate" -> "供应商限流或额度不足，请稍后重试或查看服务控制台。"
    "api_redirect" -> "API 地址返回重定向，请填写供应商的最终 HTTPS 接入地址。"
    "api_upstream" -> "供应商暂未返回有效回复，可以手动重试。"
    "api_filtered" -> "服务商过滤了本轮回复，请调整问题后重试。"
    "web_search_unavailable" -> "网页搜索需要启用 DeepSeek 官方的 deepseek-flash 连接。"
    "quota_exhausted" -> "今日 AI 额度已用完，次日按北京时间重置。"
    "ai_disabled" -> "内测 AI 服务暂时暂停。"
    "upstream_limit" -> "百炼当前限流，请稍后重试。"
    "upstream_config", "upstream_auth" -> "百炼连接配置需要服务端检查。"
    "timeout" -> "连接超时，请检查网络后重试。"
    "network" -> "连接失败，请检查网络后重试。"
    "records_missing" -> "所选记录已不可用，请重新选择。"
    "records_incompatible" -> "比较多条记录需要相同的因子、指标和单位。"
    "record_read" -> "读取所选记录失败，请重试。"
    "experiments_missing" -> "所选实验已不可用，请重新选择。"
    "experiment_read" -> "读取所选实验失败，请重试。"
    "experiment_local_only" -> "实验解读仅支持端侧模型。"
    "local_unsupported" -> "这台设备无法加载端侧推理组件。"
    "local_model_missing" -> "尚未启用端侧模型。请在「系统设置 → AI 连接 → 端侧 AI 的配置」中下载并使用模型。"
    "local_model_invalid" -> "无法加载该端侧模型。请确认文件完整且设备有足够可用内存。"
    "local_storage" -> "无法准备端侧模型，请检查手机可用存储空间。"
    "local_generation" -> "本机生成未完成，可以手动重试。"
    "request_too_large" -> "本轮内容过长，请缩短问题或新建对话。"
    "incomplete_reply", "empty_reply", "upstream_protocol" -> "回复传输未完成，可以手动重试。"
    "duplicate_request" -> "该请求已经提交，可以手动发起新一轮。"
    else -> "AI 服务暂时不可用，请稍后重试。"
}
