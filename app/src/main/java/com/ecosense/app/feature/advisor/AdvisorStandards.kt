package com.ecosense.app.feature.advisor

import com.ecosense.app.core.data.repository.StandardsEvaluator
import com.ecosense.app.core.data.repository.matchingRule
import com.ecosense.app.core.model.DayPeriod
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.core.model.StandardRule
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
internal enum class AdvisorStandard(
    val factor: PollutionType,
    val code: String,
    val version: String,
    val sourceId: String
) {
    NOISE(PollutionType.NOISE, "gb3096", "2008", "noise-quality"),
    VIBRATION(PollutionType.VIBRATION, "gb10070", "1988", "vibration-quality"),
    LIGHT(PollutionType.LIGHT, "gbt35626", "2017", "light-obtrusive"),
    EMF(PollutionType.ELECTROMAGNETIC, "gb8702", "2014", "emf-limits"),
    INDOOR_TEMPERATURE(PollutionType.THERMAL, "gbt18883", "2022", "standard-indoor-temperature"),
    WBGT(PollutionType.THERMAL, "gbz2.2", "2007", "standard-wbgt")
}

@Serializable
@SerialName("standard")
internal data class AdvisorStandardState(
    val standard: AdvisorStandard? = null,
    val zone: String? = null,
    val periods: Set<DayPeriod> = emptySet(),
    val metric: String? = null,
    val frequencyHz: Double? = null,
    val grade: String? = null,
    val exposurePercent: Int? = null,
    val asksForEvaluation: Boolean = false,
    val waitingFor: String? = null
) : AdvisorContinuation

private val standardCode = Regex("""(gb\s*(?:/\s*t|z(?:\s*/\s*t)?)?\s*\d+(?:\.\d+)?)(?:\s*[-—–]\s*(\d{2,4}))?""")
private val noiseZone = Regex("""(?<![0-9])([0-3]|4[ab]|[零一二三])\s*类(?:区)?""")
private val lightZone = Regex("""(?<![a-z0-9])e[1-4](?![a-z0-9])""")
private val gradePattern = Regex("""(?<![a-z0-9])([1-4]|iv|iii|ii|i|[一二三四])\s*级""")
private val exposurePattern = Regex("""(?<![0-9])(100|75|50|25)\s*%""")
private val gradeZonePattern = Regex("""grade_(iv|iii|ii|i)_(100|75|50|25)(?![0-9])""")
private val daylight = Regex("""(?:昼间|白天|日间|昼夜|日夜|daytime)""")
private val nighttime = Regex("""(?:夜间|晚上|夜里|昼夜|日夜|nighttime)""")
private val preCurfew = Regex("""(?:熄灯时段前|熄灯前|pre_curfew)""")
private val curfew = Regex("""(?:熄灯时段(?!前)|熄灯后|(?<!pre_)curfew)""")

internal fun AdvisorQuestion.isStandardLookup(): Boolean =
    containsAny("限值", "标准值", "上限", "参考限值", "温度标准", "温度范围") ||
        standardCode.containsMatchIn(text) && containsAny("多少", "标准规定", "要求", "达标")

internal fun AdvisorQuestion.standardReply(
    previous: AdvisorStandardState?,
    rules: List<StandardRule>,
    evaluator: StandardsEvaluator
): LocalAdvisorReply? {
    val codeMatches = standardCode.findAll(text).toList()
    val explicitLookup = isStandardLookup()
    val asksQualification = containsAny("达标", "超标", "合规")
    val recognized = codeMatches.mapNotNull { match ->
        val key = match.groupValues[1].replace(Regex("""[ /\s]"""), "")
        AdvisorStandard.entries.firstOrNull { it.code == key }
    }.distinct()
    if (codeMatches.size > 1 && explicitLookup) {
        return LocalAdvisorReply("请先指定一份标准，我可以逐份核对本地限值和适用条件。")
    }
    val explicit = recognized.singleOrNull()
    val version = codeMatches.singleOrNull()?.groupValues?.get(2).orEmpty()
    if (explicitLookup && codeMatches.isNotEmpty() &&
        (explicit == null || version.isNotEmpty() && !explicit.version.endsWith(version))) {
        return LocalAdvisorReply("本地没有这份标准或所问版本的结构化限值，请核对标准编号和版本。")
    }

    val named = explicit ?: standardForFactor()
    val followUp = previous != null && codeMatches.isEmpty() && named == null &&
        (isRevision || text.length <= 48 && hasStandardParameters(previous.standard))
    val sameStandard = previous?.takeIf {
        followUp || named != null && it.standard == named && (isRevision || it.waitingFor != null) ||
            it.standard == null && it.waitingFor == "standard" && named != null
    }
    if (!explicitLookup && !followUp && sameStandard == null) return null

    val selected = named ?: sameStandard?.standard
    if (selected == null) {
        return LocalAdvisorReply(
            "请补充污染因子或标准编号。热环境请说明查室内环境温度还是职业 WBGT。",
            continuation = AdvisorStandardState(waitingFor = "standard")
        )
    }
    val prior = sameStandard?.takeIf { it.standard == selected } ?: AdvisorStandardState(selected)
    val periods = if (selected == AdvisorStandard.LIGHT) lightPeriods() else dayPeriods()
    val rawGrade = gradeZonePattern.find(text)
    val typedGrade = gradePattern.find(text)?.groupValues?.get(1)?.let(::romanGrade)
    val grade = rawGrade?.groupValues?.get(1)?.uppercase() ?: typedGrade ?: prior.grade
    val exposure = rawGrade?.groupValues?.get(2)?.toIntOrNull()
        ?: exposurePattern.find(text)?.groupValues?.get(1)?.toIntOrNull() ?: prior.exposurePercent
    val zone = when (selected) {
        AdvisorStandard.NOISE -> noiseZone.findAll(text).map { it.groupValues[1] }
            .map { mapOf("零" to "0", "一" to "1", "二" to "2", "三" to "3")[it] ?: it }.distinct().singleOrNull()
        AdvisorStandard.VIBRATION -> vibrationZone()
        AdvisorStandard.LIGHT -> lightZone.findAll(text).map { it.value.uppercase() }.distinct().singleOrNull()
        AdvisorStandard.EMF -> null
        AdvisorStandard.INDOOR_TEMPERATURE -> when {
            containsAny("夏季", "夏天", "summer") && !containsAny("冬季", "冬天", "winter") -> "INDOOR_SUMMER"
            containsAny("冬季", "冬天", "winter") && !containsAny("夏季", "夏天", "summer") -> "INDOOR_WINTER"
            else -> null
        }
        AdvisorStandard.WBGT -> if (grade != null && exposure != null) "GRADE_${grade}_$exposure" else null
    }
    if (selected == AdvisorStandard.NOISE && noiseZone.findAll(text).map { it.groupValues[1] }.distinct().count() > 1 ||
        selected == AdvisorStandard.LIGHT && lightZone.findAll(text).map { it.value }.distinct().count() > 1 ||
        selected == AdvisorStandard.INDOOR_TEMPERATURE && containsAny("夏季", "夏天") && containsAny("冬季", "冬天")) {
        return LocalAdvisorReply("请先指定一个功能区或季节，我会按对应条件查询。", listOf(selected.sourceId), prior)
    }
    val metric = when (selected) {
        AdvisorStandard.NOISE -> when {
            containsAny("lmax", "突发噪声", "最大声级") -> "Lmax_NIGHT_PEAK"
            containsAny("laeq", "leq", "等效") -> "LAeq"
            else -> prior.metric ?: "LAeq"
        }
        AdvisorStandard.EMF -> emfMetric() ?: prior.metric
        AdvisorStandard.VIBRATION -> "VLZ"
        AdvisorStandard.LIGHT -> "ILLUMINANCE_V"
        AdvisorStandard.INDOOR_TEMPERATURE -> "AMBIENT_TEMP_INDOOR"
        AdvisorStandard.WBGT -> "WBGT"
    }
    val frequency = amount(AdvisorDimension.FREQUENCY)?.inUnit(AdvisorUnit.HERTZ)
    val state = prior.copy(
        zone = zone ?: prior.zone,
        periods = periods.ifEmpty { prior.periods },
        metric = metric,
        frequencyHz = frequency ?: prior.frequencyHz,
        grade = grade,
        exposurePercent = exposure,
        asksForEvaluation = asksQualification || prior.asksForEvaluation,
        waitingFor = null
    )
    return resolveStandard(state, rules, evaluator)
}

internal fun resolveStandard(
    state: AdvisorStandardState,
    rules: List<StandardRule>,
    evaluator: StandardsEvaluator
): LocalAdvisorReply {
    val standard = checkNotNull(state.standard)
    val sources = listOf(standard.sourceId)
    fun clarify(key: String, body: String) = LocalAdvisorReply(body, sources, state.copy(waitingFor = key))
    val applicable = rules.filter { it.pollutionType == standard.factor }
    if (standard == AdvisorStandard.EMF) {
        val frequency = state.frequencyHz?.takeIf { it in 1.0..300_000_000_000.0 }
            ?: return clarify("frequency", "请补充电磁场频率和单位，例如 50 Hz。内置规则覆盖 1 Hz 至 300 GHz。")
        val metric = state.metric ?: return clarify("metric", "请说明要查电场强度、磁场强度、磁感应强度还是等效平面波功率密度。")
        val (band, limit) = evaluator.resolveGb8702BandLimit(frequency, metric)
            ?: return clarify("metric", "这个频段没有该指标的内置限值。等效平面波功率密度的内置限值适用于 0.1 MHz 及以上频段。")
        val row = applicable.matchingRule(standard.factor, band, metric)
            ?: return LocalAdvisorReply("本地缺少这个频段和指标的规则。", sources, state)
        return LocalAdvisorReply(buildString {
            appendLine(row.standardCode)
            appendLine("${advisorCalculationNumber(frequency)} Hz 属于 $band。")
            appendLine("${row.metricName}限值是 ${advisorCalculationNumber(limit)} ${row.unit}。")
            appendLine("适用条件")
            append(row.conditions)
            if (state.asksForEvaluation) append("\n现场评价请使用同频段、同指标的有效监测记录。")
        }, sources, state)
    }

    val zone = state.zone ?: return when (standard) {
        AdvisorStandard.NOISE -> clarify("zone", "请补充声环境功能区（0、1、2、3、4a 或 4b 类）。")
        AdvisorStandard.VIBRATION -> clarify("zone", "请补充振动功能区，例如居民、文教区或铁路干线两侧。")
        AdvisorStandard.LIGHT -> clarify("zone", "请补充光环境分区（E1–E4）。这些限值适用于居室窗外垂直面照度。")
        AdvisorStandard.INDOOR_TEMPERATURE -> clarify("zone", "请说明是室内夏季空调工况还是冬季采暖工况。")
        AdvisorStandard.WBGT -> if (state.grade == null) clarify("grade", "请补充劳动强度等级（Ⅰ–Ⅳ级）。")
            else clarify("exposure", "请补充接触时间率（25%、50%、75% 或 100%）。")
        AdvisorStandard.EMF -> error("EMF uses frequency instead of a zone")
    }

    val defaultPeriods = when (standard) {
        AdvisorStandard.LIGHT -> setOf(DayPeriod.PRE_CURFEW, DayPeriod.CURFEW)
        AdvisorStandard.NOISE -> if (state.metric == "Lmax_NIGHT_PEAK") setOf(DayPeriod.NIGHTTIME)
            else setOf(DayPeriod.DAYTIME, DayPeriod.NIGHTTIME)
        AdvisorStandard.VIBRATION -> setOf(DayPeriod.DAYTIME, DayPeriod.NIGHTTIME)
        else -> setOf(DayPeriod.UNSPECIFIED)
    }
    if (state.asksForEvaluation && state.periods.isEmpty() && defaultPeriods.size > 1) {
        return clarify("period", "请补充实际时段（${defaultPeriods.joinToString("或") { it.labelZh }}）。")
    }
    val usedPeriods = state.periods.ifEmpty { defaultPeriods }.intersect(defaultPeriods)
    val metric = checkNotNull(state.metric)
    val rows = usedPeriods.mapNotNull {
        applicable.matchingRule(standard.factor, zone, metric, it)
    }.filter { it.limitMin != null || it.limitMax != null }
    if (rows.isEmpty()) return clarify("period", "这个分区、指标和时段未匹配到内置限值，请核对适用条件。")

    return LocalAdvisorReply(buildString {
        appendLine(rows.first().standardCode)
        appendLine("${rows.first().applicableScene} · ${rows.first().metricName}")
        for (row in rows) {
            val period = row.dayPeriod.takeUnless { it == DayPeriod.UNSPECIFIED }?.labelZh.orEmpty()
            val limit = when {
                row.limitMin != null && row.limitMax != null ->
                    "${advisorCalculationNumber(row.limitMin)}–${advisorCalculationNumber(row.limitMax)}"
                row.limitMin != null -> "≥ ${advisorCalculationNumber(row.limitMin)}"
                else -> advisorCalculationNumber(checkNotNull(row.limitMax))
            }
            appendLine("${period}限值是 $limit ${row.unit}。")
        }
        appendLine("适用条件")
        append(rows.map(StandardRule::conditions).filter(String::isNotBlank).distinct().joinToString("\n"))
        if (state.asksForEvaluation) append("\n已查到限值。现场评价请添加具备这些条件的监测记录。")
    }.trimEnd(), sources, state)
}

private fun AdvisorQuestion.standardForFactor(): AdvisorStandard? = when {
    containsAny("室外气温", "室外空气温度") -> null
    containsAny("wbgt", "湿球黑球", "高温作业", "劳动强度") -> AdvisorStandard.WBGT
    containsAny("室内温度", "室内空气温度", "室内气温", "室内环境温度") -> AdvisorStandard.INDOOR_TEMPERATURE
    containsAny("电磁", "射频", "工频", "磁感应强度", "平面波", "电场强度", "磁场强度", "emf_") -> AdvisorStandard.EMF
    containsAny("振动", "vlz", "铅垂") -> AdvisorStandard.VIBRATION
    containsAny("声环境", "噪声", "声级", "laeq", "lmax") -> AdvisorStandard.NOISE
    containsAny("光环境", "光污染", "照度", "窗外", "熄灯") -> AdvisorStandard.LIGHT
    else -> null
}

private fun AdvisorQuestion.hasStandardParameters(family: AdvisorStandard?): Boolean = when (family) {
    AdvisorStandard.NOISE -> noiseZone.containsMatchIn(text) || dayPeriods().isNotEmpty()
    AdvisorStandard.VIBRATION -> vibrationZone() != null || dayPeriods().isNotEmpty()
    AdvisorStandard.LIGHT -> lightZone.containsMatchIn(text) || lightPeriods().isNotEmpty()
    AdvisorStandard.EMF -> amount(AdvisorDimension.FREQUENCY) != null || emfMetric() != null
    AdvisorStandard.INDOOR_TEMPERATURE -> containsAny("夏季", "夏天", "冬季", "冬天", "summer", "winter")
    AdvisorStandard.WBGT -> gradePattern.containsMatchIn(text) || exposurePattern.containsMatchIn(text) ||
        gradeZonePattern.containsMatchIn(text)
    null -> false
}

private fun AdvisorQuestion.dayPeriods(): Set<DayPeriod> = buildSet {
    if (daylight.containsMatchIn(text)) add(DayPeriod.DAYTIME)
    if (nighttime.containsMatchIn(text)) add(DayPeriod.NIGHTTIME)
}

private fun AdvisorQuestion.lightPeriods(): Set<DayPeriod> = buildSet {
    if (preCurfew.containsMatchIn(text)) add(DayPeriod.PRE_CURFEW)
    if (curfew.containsMatchIn(text)) add(DayPeriod.CURFEW)
}

private fun AdvisorQuestion.vibrationZone(): String? = when {
    containsAny("special_residential", "特殊住宅") -> "SPECIAL_RESIDENTIAL"
    containsAny("residential_edu", "居民、文教", "居民文教", "文教区", "居民区") -> "RESIDENTIAL_EDU"
    containsAny("mixed_commercial", "混合区", "商业中心") -> "MIXED_COMMERCIAL"
    containsAny("industrial", "工业集中") -> "INDUSTRIAL"
    containsAny("arterial_road", "交通干线", "道路两侧") -> "ARTERIAL_ROAD"
    containsAny("railway", "铁路干线", "铁路两侧") -> "RAILWAY"
    else -> null
}

private fun AdvisorQuestion.emfMetric(): String? {
    val matches = buildList {
        if (containsAny("等效平面波功率密度", "功率密度", "emf_s_eq", "seq", "w/m2")) add("EMF_S_EQ")
        if (containsAny("磁感应强度", "磁通密度", "emf_b", "μt")) add("EMF_B")
        if (containsAny("磁场强度", "emf_h", "a/m")) add("EMF_H")
        if (containsAny("电场强度", "emf_e", "v/m")) add("EMF_E")
    }
    return matches.singleOrNull()
}

private fun romanGrade(raw: String): String? = when (raw) {
    "1", "一", "i" -> "I"
    "2", "二", "ii" -> "II"
    "3", "三", "iii" -> "III"
    "4", "四", "iv" -> "IV"
    else -> null
}
