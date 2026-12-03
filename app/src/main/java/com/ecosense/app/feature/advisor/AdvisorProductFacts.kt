package com.ecosense.app.feature.advisor

import com.ecosense.app.core.model.PollutionType

private val productDescription =
    "EcoSense 用于《物理性污染控制》课程实践，覆盖" +
        PollutionType.entries.joinToString("、", transform = PollutionType::labelZh) +
        "。应用支持按地点管理采样、录入或导入的记录，查看趋势、模拟治理效果并导出报告。"

internal val advisorProductContext =
    "你是 EcoSense 的问询助手。$productDescription 介绍应用用途和功能时，以这些已实现的能力为准。"

private val introductionSeparators = Regex("[，,。.!！?？；;\\r\\n]+")
private val introductionSubject = Regex("^(?:ecosense(?:app|应用|软件)?|(?:这个|这款|该|本)(?:app|应用|软件)|问询助手|你)")
private val introductionRequests = setOf(
    "自我介绍", "介绍自己", "介绍一下自己", "介绍一下你自己", "介绍一下ecosense",
    "whoareyou", "whatisecosense", "whatcanyoudo"
)
private val introductionTopics = setOf(
    "是谁", "叫什么", "叫什么名字", "是什么", "是做什么的", "是干什么的", "是干嘛的", "是用来做什么的",
    "能做什么", "可以做什么", "能干什么", "能干嘛", "能帮我做什么", "有什么用", "有什么用途", "有哪些功能",
    "有什么功能", "的用途", "的用途是什么", "的功能是什么"
)

internal fun AiChatRequest.productIntroduction(onDevice: Boolean): String? {
    if (records.isNotEmpty() || experiments.isNotEmpty() || webSearch) return null
    val clauses = question.lowercase().split(introductionSeparators)
        .map { it.filterNot(Char::isWhitespace).removePrefix("请问").removePrefix("请").trimEnd('啊', '呀', '呢', '吗') }
        .filter(String::isNotEmpty)
    val isIntroduction = clauses.isNotEmpty() && clauses.all { clause ->
        val topic = introductionSubject.replaceFirst(clause, "")
        clause in introductionRequests || (topic != clause && topic in introductionTopics)
    }
    if (!isIntroduction) return null

    val help = if (onDevice) {
        "我可以解读已选监测记录和实验，解释测量方法、标准适用条件及治理资料。"
    } else {
        "我可以解读已选监测记录，解释测量方法、标准适用条件及治理建议。"
    }
    return "我是 EcoSense 的问询助手。$productDescription\n\n$help"
}
