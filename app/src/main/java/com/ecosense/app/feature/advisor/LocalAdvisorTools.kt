package com.ecosense.app.feature.advisor

import com.ecosense.app.core.data.repository.StandardsEvaluator
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.core.model.StandardRule
import kotlinx.serialization.Serializable

@Serializable
internal sealed interface AdvisorContinuation

internal data class LocalAdvisorReply(
    val text: String,
    val sourceIds: List<String> = emptyList(),
    val continuation: AdvisorContinuation? = null,
    val interpretedExperimentRefs: List<String> = emptyList()
)

internal class LocalAdvisorTools(
    private val references: ReferenceLibrary,
    private val evaluator: StandardsEvaluator,
    private val standards: suspend () -> List<StandardRule>,
    private val chooseFormula: suspend (String, List<AdvisorFormula>) -> AdvisorFormula?
) {
    suspend fun answer(request: AiChatRequest): LocalAdvisorReply? {
        val input = AdvisorQuestion(request.question)
        if (request.localReportAdvice) {
            return recordMeasurementAdvice(request.records.single(), references)
        }
        references.governanceForQuestion(request.question)?.let { entry ->
            return LocalAdvisorReply("${entry.title}\n\n${entry.summary}", listOf(entry.id))
        }

        val formula = input.explicitFormula()
        val isStandaloneCalculation = formula != null && input.readings.isNotEmpty() && !input.citesAttachments()
        if (!isStandaloneCalculation) {
            input.recordReply(request.records, references)?.let { return it }
            input.experimentReply(request.experiments)?.let { return it }
        }
        if (!input.isStandardLookup() && request.records.isEmpty() && request.experiments.isEmpty()) {
            if (recordAlias.containsMatchIn(input.text) || input.containsAny("最近两次", "最近两条", "这条记录", "我的监测记录")) {
                return LocalAdvisorReply("请先从加号添加要解读的监测记录，再发送这个问题。")
            }
            if (experimentAlias.containsMatchIn(input.text) || input.containsAny("这次实验", "这两个实验", "我的实验结果")) {
                return LocalAdvisorReply("请先从加号添加要解读的实验结果，再发送这个问题。")
            }
        }

        advisorUnitConversion(input.text, input.readings)?.let { return LocalAdvisorReply(it) }
        val previousStandard = request.localContinuation as? AdvisorStandardState
        if (input.isStandardLookup() || (
                previousStandard != null && formula == null
            )
        ) {
            val rules = standards()
            input.standardReply(previousStandard, rules, evaluator)?.let { return it }
        }
        references.experimentProtocolAnswer(request.question)?.let { (source, text) ->
            return LocalAdvisorReply(text, listOf(source.id))
        }

        val previousCalculation = request.localContinuation as? AdvisorCalculationState
        if (previousCalculation != null) {
            input.continueCalculation(previousCalculation)?.let { return calculationReply(it) }
            if (input.isRevision && formula == null) {
                return LocalAdvisorReply("请写明要修改的参数、新数值和单位。", continuation = previousCalculation)
            }
        }
        if (formula != null) return calculationReply(input.startCalculation(formula))
        if (input.isRevision) {
            return LocalAdvisorReply("请把原题或要修改的参数与单位写一下，我可以接着计算或查询。")
        }

        val candidates = input.suggestedFormulas().filter { references[it.sourceId] != null }
        if (candidates.isNotEmpty()) {
            val chosen = chooseFormula(request.question, candidates)
            if (chosen != null && chosen in candidates &&
                (chosen != AdvisorFormula.NOISE_SUM ||
                    input.containsAny("声源", "设备", "机器", "同时", "叠加", "相加", "总声级"))) {
                return calculationReply(input.startCalculation(chosen))
            }
            val choices = candidates.joinToString("、", transform = AdvisorFormula::title)
            return LocalAdvisorReply("请说明想算哪一项（$choices），并带上对应数值和单位。")
        }
        return null
    }
}

private val attachmentAlias = Regex("""(?<![a-z0-9])[re]\s*\d+(?![a-z0-9])""")
private fun AdvisorQuestion.citesAttachments() = attachmentAlias.containsMatchIn(text) ||
    containsAny("这条", "这组", "这两次", "这两项", "所选", "这份记录", "这次实验")

private val recordAlias = Regex("""(?<![a-z0-9])r\s*(\d+)(?![a-z0-9])""")
private val experimentAlias = Regex("""(?<![a-z0-9])e\s*(\d+)(?![a-z0-9])""")

private fun AdvisorQuestion.recordReply(
    records: List<AiRecordSummary>,
    references: ReferenceLibrary
): LocalAdvisorReply? {
    val asksForRecord = citesAttachments() || containsAny(
        "记录", "分析", "解读", "评价", "达标", "超限", "超标", "比较", "对比", "趋势", "变化", "差值",
        "均值", "平均", "最小", "最大", "范围", "leq", "时长", "校准", "补测", "复测", "这次监测",
        "第一个", "第二个", "第三个"
    )
    val asksForLimitTable = isStandardLookup() && !recordAlias.containsMatchIn(text) &&
        !containsAny("记录", "这次监测", "这次测量")
    if (records.isEmpty() || !asksForRecord || asksForLimitTable) return null
    val requested = requestedAliases(recordAlias, "R")
    if (experimentAlias.containsMatchIn(text) || requested.any { ref -> records.none { it.ref == ref } }) {
        return LocalAdvisorReply("本轮只可使用加号菜单中已添加的监测记录。请核对引用的 R 编号。")
    }
    val selected = if (requested.isEmpty()) records else records.filter { it.ref in requested }
    if (selected.size < 2 && containsAny("两次", "几条", "和上次", "相比", "相差", "两条", "第二条")) {
        return LocalAdvisorReply("目前本轮只选到一条符合条件的记录。请从加号再添加一条同指标同单位的记录。")
    }
    val sources = selected.mapNotNull { record -> references.sourceForStandard(record.evaluation.standard)?.id }.distinct()
    val advice = containsAny("补测", "复测", "下次", "怎样布点", "怎么布点")
    val reply = buildString {
        for ((index, record) in selected.withIndex()) {
            if (index > 0) appendLine("\n")
            append(analysisRecordFacts(record, record.ref))
        }
        if (selected.size > 1) {
            appendLine("\n")
            append(recordComparison(selected, recordStatistic(selected.first())))
        }
        if (advice) {
            appendLine("\n")
            append(recordMeasurementAdvice(selected.first(), references).text)
        }
    }
    return LocalAdvisorReply(reply, sources)
}

private fun AdvisorQuestion.requestedAliases(pattern: Regex, prefix: String): Set<String> {
    val refs = pattern.findAll(text).map { prefix + it.groupValues[1] }.toSet()
    if (refs.isNotEmpty()) return refs
    return buildSet {
        if (containsAny("第一条", "第一项", "第一个")) add("${prefix}1")
        if (containsAny("第二条", "第二项", "第二个")) add("${prefix}2")
        if (containsAny("第三条", "第三项", "第三个")) add("${prefix}3")
    }
}

private enum class RecordStatistic(val label: String, val reading: (AiRecordSummary) -> Double?) {
    MAXIMUM("最大值", AiRecordSummary::maximum),
    MINIMUM("最小值", AiRecordSummary::minimum),
    MEAN("算术均值", AiRecordSummary::mean),
    LEQ("Leq", AiRecordSummary::leq)
}

private fun AdvisorQuestion.recordStatistic(record: AiRecordSummary): RecordStatistic = when {
    containsAny("最大", "最高", "峰值", "lmax") -> RecordStatistic.MAXIMUM
    containsAny("最小", "最低", "lmin") -> RecordStatistic.MINIMUM
    containsAny("算术均值", "均值", "平均") -> RecordStatistic.MEAN
    record.metric == "LAeq" -> RecordStatistic.LEQ
    else -> RecordStatistic.MEAN
}

private fun recordComparison(records: List<AiRecordSummary>, statistic: RecordStatistic): String = buildString {
    appendLine("同指标对比")
    if (!aiRecordsAreCompatible(records)) {
        append("这些记录的污染因子、指标或单位不同，无法直接计算差值。")
        return@buildString
    }
    val first = records.first()
    val unit = if (first.unit == "dB(A)") "dB" else first.unit
    val baseline = statistic.reading(first)
    for (comparison in records.drop(1)) {
        val other = statistic.reading(comparison)
        val delta = if (baseline != null && other != null) (other - baseline).takeIf(Double::isFinite) else null
        val pair = "${comparison.ref} − ${first.ref}"
        val difference = if (delta != null) signedReading(delta, unit) else "缺少可比较的数值"
        appendLine("$pair ${statistic.label}：$difference。")
    }
    val limits = buildList {
        if (records.map(AiRecordSummary::period).distinct().size > 1) add("时段")
        if (records.map(AiRecordSummary::source).distinct().size > 1) add("数据来源")
        if (records.map(AiRecordSummary::calibrated).distinct().size > 1) add("校准状态")
        if (records.map(AiRecordSummary::durationSec).distinct().size > 1) add("采集时长")
    }
    if (limits.isNotEmpty()) append("条件差异涉及 ${limits.joinToString("、")}。以上差值仅表示所选记录本身的变化。")
    else if (records.any { !it.calibrated }) append("含未校准记录，请在相同条件下复测后再解释差值。")
}.trimEnd()

internal fun recordMeasurementAdvice(record: AiRecordSummary, references: ReferenceLibrary): LocalAdvisorReply {
    val factor = PollutionType.entries.firstOrNull { it.name == record.factor }
    val reason = record.evaluation.reason
    val advice = buildList {
        if ("缺少" in reason && "声环境功能区" in reason) add("在监测页设置测点的实际声环境功能区，再按对应时段复测。")
        if ("频率" in reason && "缺少" in reason) add("补记电磁场频率、测量指标和单位，用匹配的外部仪器复测。")
        if ("垂直面" in reason && "缺少" in reason) add("需要评价窗外光干扰时，记录窗外垂直面照度、光环境分区和熄灯时段。")
        if ("WBGT" in reason && "仪器" in reason) add("使用专业 WBGT 仪器，记录劳动强度和接触时间率。")
        if (!record.calibrated) add("按仪器说明核对校准状态，并记录仪器及设置。")
        if (record.sampleCount < 2) add("补采连续读数，同时记录时间和采集时长。")
        if (size < 3) add("固定测点、测量姿态和采集时长，复测时标明时段和现场条件。")
        if (size < 2) add("记录测量期间的背景变化，便于对照复测结果。")
    }.take(3)
    val sourceIds = listOfNotNull(references.sourceForStandard(record.evaluation.standard)?.id) +
        references.match(when (factor) {
            PollutionType.NOISE -> "HJ 640 噪声监测"
            PollutionType.LIGHT -> "GB/T 5700 照明测量"
            PollutionType.VIBRATION -> "GB/T 10071 振动测量"
            PollutionType.THERMAL -> if (record.metric == "WBGT") "GBZ/T 189.7 WBGT" else "室内热环境"
            PollutionType.ELECTROMAGNETIC -> "HJ 681 电磁监测"
            null -> ""
        }, factor).take(1).map(ReferenceArticle::id)
    return LocalAdvisorReply(advice.mapIndexed { index, item -> "${index + 1}. $item" }.joinToString("\n"),
        sourceIds.distinct())
}

private fun AdvisorQuestion.experimentReply(experiments: List<AiExperimentSummary>): LocalAdvisorReply? {
    val asksForExperiment = citesAttachments() || containsAny(
        "实验", "分析", "解读", "比较", "对比", "模拟", "变化", "结果", "基线", "降幅", "预测", "参数"
    )
    if (experiments.isEmpty() || !asksForExperiment || isStandardLookup()) return null
    val requested = requestedAliases(experimentAlias, "E")
    if (recordAlias.containsMatchIn(text) || requested.any { ref -> experiments.none { it.ref == ref } }) {
        return LocalAdvisorReply("本轮只可使用加号菜单中已添加的实验。请核对引用的 E 编号。")
    }
    val selected = if (requested.isEmpty()) experiments else experiments.filter { it.ref in requested }
    return LocalAdvisorReply(buildString {
        append(selected.joinToString("\n\n", transform = ::experimentFacts))
        if (selected.size > 1) {
            appendLine("\n")
            append(experimentComparison(selected))
        }
        append("\n\n现场评价请依据对应条件下的有效实测记录。")
    }, interpretedExperimentRefs = selected.map(AiExperimentSummary::ref))
}

private fun experimentComparison(experiments: List<AiExperimentSummary>): String = buildString {
    appendLine("实验对比")
    for (comparison in compareExperiments(experiments)) {
        val baseline = comparison.baseline
        val other = comparison.target
        if (!comparison.comparable) {
            appendLine(comparison.incompatibility)
            continue
        }
        val delta = comparison.reductionDifference?.let { signedReading(it, comparison.changeUnit) }
        appendLine("${other.ref} − ${baseline.ref} 的变化量差：${delta ?: "无法计算"}。")
        val differences = comparison.changedParameters.joinToString("、") { key ->
            "$key ${baseline.parameters[key] ?: "未记录"} → ${other.parameters[key] ?: "未记录"}"
        }
        if (differences.isNotBlank()) appendLine("参数差异：$differences。")
        if (comparison.conditionsDiffer) {
            appendLine(comparison.conditionsNote)
        }
    }
}.trimEnd()

private fun signedReading(value: Double, unit: String?): String =
    listOfNotNull((if (value > 0) "+" else "") + formatAiNumber(value, unit), unit).joinToString(" ")
