package com.ecosense.app.feature.advisor

internal enum class LocalPromptFormat { POCKET, CHAT_ML, GEMMA }

internal data class LocalModel(
    val id: String,
    val name: String,
    val label: String,
    val sizeLabel: String,
    val repository: String,
    val revision: String,
    val filename: String,
    val bytes: Long,
    val sha256: String,
    val format: LocalPromptFormat
) {
    val downloadUrl get() = "https://huggingface.co/$repository/resolve/$revision/$filename"
}

internal object LocalModelCatalog {
    val legacy = LocalModel("pocket", LOCAL_AI_MODEL, "省空间 · Q4_1", "192 MB",
        "taobao-mnn/MNN-Pocket-0.3B-GGUF", "791b7e92fa790a5ca5bbd7604feb1ce1d2429d14",
        "MNN-Pocket-0.3B-Instruct-Q4_1.gguf", 191_896_672L,
        "a281c127e388b16537fd3f5d31ab32d3f87739e6dc514ac1093c80d9eac8d097", LocalPromptFormat.POCKET)

    val models = listOf(
        LocalModel("minicpm5-2b", "MiniCPM5-2B", "推荐 · Q4_K_M", "1.56 GB",
            "openbmb/MiniCPM5-2B-GGUF", "8ad02b786ab81e33d465e1c80562640c55ab2877",
            "MiniCPM5-2B-Q4_K_M.gguf", 1_561_318_368L,
            "ec2d5801640099e97d8d7e8003ad4d81f336e757811f03a26173dddf386602fd", LocalPromptFormat.CHAT_ML),
        LocalModel("minicpm5-1b", "MiniCPM5-1B", "轻量 · Q4_K_M", "688 MB",
            "openbmb/MiniCPM5-1B-GGUF", "5385560dd3e232bcc3577fd9442c332cad2facbd",
            "MiniCPM5-1B-Q4_K_M.gguf", 688_065_920L,
            "81b64d05a23b17b34c475f42b3e72fbde62d4b92cc34541f7a8031d0752deafa", LocalPromptFormat.CHAT_ML),
        LocalModel("qwen35-2b", "Qwen3.5-2B", "均衡 · Q4_K_M", "1.28 GB",
            "unsloth/Qwen3.5-2B-GGUF", "f6d5376be1edb4d416d56da11e5397a961aca8ae",
            "Qwen3.5-2B-Q4_K_M.gguf", 1_280_835_840L,
            "aaf42c8b7c3cab2bf3d69c355048d4a0ee9973d48f16c731c0520ee914699223", LocalPromptFormat.CHAT_ML),
        LocalModel("qwen35-4b", "Qwen3.5-4B", "高内存设备 · Q4_K_M", "2.74 GB",
            "unsloth/Qwen3.5-4B-GGUF", "e87f176479d0855a907a41277aca2f8ee7a09523",
            "Qwen3.5-4B-Q4_K_M.gguf", 2_740_937_888L,
            "00fe7986ff5f6b463e62455821146049db6f9313603938a70800d1fb69ef11a4", LocalPromptFormat.CHAT_ML),
        LocalModel("gemma4-e2b", "Gemma 4 E2B IT", "高内存设备 · Q4_0", "3.35 GB",
            "google/gemma-4-E2B-it-qat-q4_0-gguf", "675cff42a74c774d6cb76f76d8eacb49b48c9b93",
            "gemma-4-E2B_q4_0-it.gguf", 3_349_516_256L,
            "fa401b55b07ee70a54c6dae3903c783a6e65064312529ea57175cb5f8dec6634", LocalPromptFormat.GEMMA),
        legacy
    )

    fun byId(id: String?) = models.firstOrNull { it.id == id }
}

internal fun localModelPrompt(
    format: LocalPromptFormat,
    system: String,
    messages: List<AiHistoryMessage>
): String = buildString {
    fun appendMessage(role: String, text: String) {
        val clean = text.replace("<|", "‹|").replace("<turn|>", "‹turn|>")
            .replace("<channel|>", "‹channel|>").replace("<think>", "‹think>").replace("</think>", "‹/think>")
        if (format == LocalPromptFormat.GEMMA) {
            append("<|turn>").append(if (role == "assistant") "model" else role).append('\n')
            append(clean.trim()).append("<turn|>\n")
        } else {
            append("<|im_start|>").append(role).append('\n')
            append(clean).append("<|im_end|>\n")
        }
    }
    appendMessage("system", system)
    messages.filter { it.role == "user" || it.role == "assistant" }
        .forEach { appendMessage(it.role, it.text) }
    when (format) {
        LocalPromptFormat.POCKET -> append("<|im_start|>assistant\n")
        LocalPromptFormat.CHAT_ML -> append("<|im_start|>assistant\n<think>\n\n</think>\n\n")
        LocalPromptFormat.GEMMA -> append("<|turn>model\n<|channel>thought\n<channel|>")
    }
}
