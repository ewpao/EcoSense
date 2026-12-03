package com.ecosense.app.feature.advisor

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenAiCompatibleGatewayTest {
    private val config = ByokSettings.parse("https://api.example.com/custom/v1/chat/completions/", "qwen-plus")

    @Test
    fun validatesHttpsAndKeepsTheProviderPath() {
        assertEquals("https://api.example.com/custom/v1", config.baseUrl)
        assertEquals("https://api.example.com/custom/v1/chat/completions", config.endpoint.toString())
        assertEquals("https://host.example/v1/chat/completions", ByokSettings.parse("HTTPS://host.example/v1/", "qwen-plus").endpoint.toString())
        listOf("http://api.example.com", "https:///api.example.com", "https://user:key@api.example.com/v1",
            "https://api.example.com/v1?key=bad", "https://api.example.com/v1#x").forEach { address ->
            assertEquals("api_address", assertThrows(AiFailure::class.java) { ByokSettings.parse(address, "qwen-plus") }.code)
        }
        assertFalse(validApiKey("Bearer abc"))
    }

    @Test
    fun deepSeekPresetUsesOfficialFlashAndDisablesThinkingOnlyOnTheOfficialHost() {
        val preset = ByokSettings.DeepSeek
        val request = AiChatRequest("test", "只回复 OK。", emptyList(), emptyList())
        assertEquals("https://api.deepseek.com/chat/completions", preset.endpoint.toString())
        val payload = Json.parseToJsonElement(encodeByokRequest(preset, request, maxTokens = 16)).jsonObject
        assertEquals("deepseek-flash", payload.getValue("model").jsonPrimitive.content)
        assertEquals("disabled", payload.getValue("thinking").jsonObject.getValue("type").jsonPrimitive.content)
        assertEquals(16, payload.getValue("max_tokens").jsonPrimitive.int)
        for (other in listOf(config, ByokSettings.parse("https://api.deepseek.com.example/v1", preset.model))) {
            val compatible = Json.parseToJsonElement(encodeByokRequest(other, request)).jsonObject
            assertFalse("thinking" in compatible)
        }
    }

    @Test
    fun sendsTheKeyInTheHeaderAndStreamsReplyWithoutReasoningFields(): Unit = runBlocking {
        val requests = mutableListOf<Request>()
        val client = client { request -> requests.add(request); response(request, 200, sse) }
        val gateway = OpenAiCompatibleGateway(config, client)
        val testAccess = gateway.status("synthetic-test-key")
        assertEquals("qwen-plus", testAccess.model)
        val events = gateway.chat("synthetic-test-key", AiChatRequest("q", "二类声环境条件？", emptyList(), emptyList())).toList()
        assertEquals(listOf(AiEvent.Meta(AiAccess("qwen-plus")), AiEvent.Delta("答复"), AiEvent.Done), events)
        assertEquals(2, requests.size)
        for ((index, request) in requests.withIndex()) {
            val raw = Buffer().apply { request.body!!.writeTo(this) }.readUtf8()
            assertEquals("Bearer synthetic-test-key", request.header("Authorization"))
            assertEquals("text/event-stream", request.header("Accept"))
            assertEquals(config.endpoint, request.url)
            assertFalse(raw.contains("synthetic-test-key"))
            val json = Json.parseToJsonElement(raw).jsonObject
            val systemMessage = json.getValue("messages").jsonArray.first().jsonObject.getValue("content").jsonPrimitive.content
            assertTrue(systemMessage.startsWith(advisorProductContext))
            assertEquals(if (index == 0) 16 else 1_024, json.getValue("max_tokens").jsonPrimitive.int)
            assertFalse("tools" in json)
        }
    }

    @Test
    fun deepSeekSearchStreamsTheAnswerAndSafeWebCitations(): Unit = runBlocking {
        val requests = mutableListOf<Request>()
        val citationChunk = """{"choices":[{"index":0,"delta":{"annotations":[
            {"type":"url_citation","url_citation":{"url":"https://www.example.org/standard","title":"标准原文"}},
            {"type":"url_citation","url_citation":{"url":"https://www.example.org/standard","title":"重复来源"}},
            {"type":"url_citation","url_citation":{"url":"http://example.org/notice","title":null}},
            {"type":"url_citation","url_citation":{"url":"intent://example.org","title":"无效协议"}},
            {"type":"url_citation","url_citation":{"url":"https://user@example.org","title":"无效地址"}},
            {"type":"another_annotation","url_citation":{"url":"https://example.org/other"}}
        ]},"finish_reason":"stop"}]}""".replace("\n", "")
        val searchStream = sse.substringBefore("data: [DONE]") + "data: $citationChunk\n\ndata: [DONE]\n\n"
        val preset = ByokSettings.DeepSeek
        val request = AiChatRequest("web", "请查标准的官方来源。", emptyList(), emptyList(), webSearch = true)
        val gateway = OpenAiCompatibleGateway(preset, client {
            requests.add(it)
            response(it, 200, searchStream)
        })
        val events = gateway.chat("synthetic-test-key", request).toList()
        assertEquals(listOf(AiEvent.Meta(AiAccess("deepseek-flash")), AiEvent.Delta("答复"), AiEvent.WebSources(listOf(
            AiWebSource("https://www.example.org/standard", "标准原文"),
            AiWebSource("http://example.org/notice", "example.org")
        )), AiEvent.Done), events)
        val sent = requests.single()
        assertEquals(preset.endpoint, sent.url)
        val raw = Buffer().apply { sent.body!!.writeTo(this) }.readUtf8()
        assertEquals(encodeByokRequest(preset, request), raw)
        val json = Json.parseToJsonElement(raw).jsonObject
        assertEquals(1_024, json.getValue("max_tokens").jsonPrimitive.int)
        val tool = json.getValue("tools").jsonArray.single().jsonObject
        assertEquals("deepseek_web_search", tool.getValue("type").jsonPrimitive.content)
        assertEquals("disabled", json.getValue("thinking").jsonObject.getValue("type").jsonPrimitive.content)
        assertFalse("tools" in Json.parseToJsonElement(encodeByokRequest(preset, request.copy(webSearch = false))).jsonObject)
        assertFalse("webSearch" in Json.parseToJsonElement(aiJson.encodeToString(AiChatRequest.serializer(), request)).jsonObject)
    }

    @Test
    fun onlyOfficialDeepSeekFlashCanSendTheSearchTool() {
        val model = ByokSettings.DeepSeek.model
        val request = AiChatRequest("web", "请搜索资料。", emptyList(), emptyList(), webSearch = true)
        assertTrue(ByokSettings.parse("https://api.deepseek.com/v1/chat/completions", model).supportsWebSearch)
        val unsupported = listOf(config,
            ByokSettings.parse("https://api.deepseek.com.example/v1", model),
            ByokSettings.parse("https://api.deepseek.com:8443", model),
            ByokSettings.parse("https://api.deepseek.com/custom", model),
            ByokSettings.parse("https://api.deepseek.com", "deepseek-v4-pro"))
        for (settings in unsupported) {
            assertFalse(settings.supportsWebSearch)
            assertEquals("web_search_unavailable", assertThrows(AiFailure::class.java) {
                encodeByokRequest(settings, request)
            }.code)
        }
    }

    @Test
    fun detectsTruncationAndMapsProviderErrorsWithoutTheirBody(): Unit = runBlocking {
        val incomplete = assertThrows(AiFailure::class.java) {
            readCompatibleEvents(Buffer().writeUtf8(sse.substringBefore("data: [DONE]"))) { true }
        }
        assertEquals("incomplete_reply", incomplete.code)
        val scenarios = mapOf(302 to "api_redirect", 401 to "api_auth", 429 to "api_rate")
        for ((status, expected) in scenarios) {
            val gateway = OpenAiCompatibleGateway(config, client { response(it, status, "internal server message") })
            val error = runCatching { gateway.status("synthetic-test-key") }.exceptionOrNull()
            assertTrue(error is AiFailure)
            assertEquals(expected, (error as AiFailure).code)
        }
    }

    private fun client(reply: (Request) -> Response) = OkHttpClient.Builder().addInterceptor { reply(it.request()) }.build()

    private fun response(request: Request, status: Int, body: String) = Response.Builder().request(request)
        .protocol(Protocol.HTTP_1_1).code(status).message("test")
        .header("Content-Type", "text/event-stream; charset=utf-8")
        .body(body.toResponseBody("text/event-stream".toMediaType())).build()

    private val sse = """
        : keepalive

        data: {"choices":[{"index":0,"delta":{"reasoning_content":"internal"}}]}

        data: {"choices":[{"index":0,"delta":{"content":"答复"}}]}

        data: {"choices":[{"index":0,"delta":{},"finish_reason":"stop"}]}

        data: [DONE]
    """.trimIndent() + "\n\n"
}
