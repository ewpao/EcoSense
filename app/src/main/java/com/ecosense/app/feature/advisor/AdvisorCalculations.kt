package com.ecosense.app.feature.advisor

import com.ecosense.app.core.physics.AcousticsEngine
import com.ecosense.app.core.physics.NoiseControlModel
import com.ecosense.app.core.physics.StatisticsEngine
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

@Serializable
internal enum class AdvisorFormula(val sourceId: String, val title: String) {
    NOISE_SUM("calc-noise-sum", "独立声源叠加"),
    NOISE_LEQ("calc-noise-leq", "等效声级 Leq"),
    NOISE_DISTANCE("calc-noise-distance", "点声源距离衰减"),
    LIGHT("calc-light", "点光源照度"),
    AXES("calc-vibration-axes", "三轴合成加速度"),
    RMS("calc-vibration-axes", "单轴振动加速度 RMS"),
    ISOLATION("calc-vibration-isolation", "隔振传递率或固有频率"),
    THERMAL("calc-thermal", "稳态平壁导热"),
    EMF("calc-emf", "远场功率密度")
}

@Serializable
@SerialName("calculation")
internal data class AdvisorCalculationState(
    val formula: AdvisorFormula,
    val inputs: Map<String, AdvisorQuantity>,
    val waitingFor: String? = null,
    val useOptionalParameter: Boolean = false
) : AdvisorContinuation

internal fun ReferenceLibrary.calculationAnswer(question: String): Pair<ReferenceArticle, String>? {
    val input = AdvisorQuestion(question)
    val formula = input.explicitFormula() ?: return null
    val article = get(formula.sourceId) ?: return null
    return article to calculationReply(input.startCalculation(formula)).text
}

internal class AdvisorQuestion(question: String) {
    val text = normalizeAdvisorText(question)
    val readings = advisorQuantities(text)
    val isCalculation = containsAny(
        "计算", "求", "公式", "多少", "怎么算", "如何算", "等于", "多大", "换算", "代入", "几", "解题", "示例", "例题"
    )
    val isRevision = containsAny("改成", "改为", "换成", "调整为", "重新算", "再算", "增加到") ||
        Regex("""^第(?:\d+|[一二两三四五六七八九十]+)段""").containsMatchIn(text)

    fun containsAny(vararg terms: String) = terms.any(text::contains)

    fun explicitFormula(): AdvisorFormula? {
        if (!isCalculation && readings.isEmpty()) return null
        return when {
            containsAny("声级叠加", "噪声叠加", "声源叠加", "分贝相加", "声级相加", "总声级", "一共多少分贝") ->
                AdvisorFormula.NOISE_SUM
            containsAny("等效声级", "等效连续声级", "leq") ||
                (sounds().size >= 2 && readings.any { it.quantity.unit.dimension == AdvisorDimension.TIME }) ->
                AdvisorFormula.NOISE_LEQ
            containsAny("功率密度", "屏蔽效能", "天线增益", "屏蔽衰减", "远场") -> AdvisorFormula.EMF
            containsAny("插入损失", "点声源", "声级衰减", "距离衰减", "接收距离", "隔声屏障") &&
                !containsAny("发射功率", "dbi", "照度", "光强", "电磁") -> AdvisorFormula.NOISE_DISTANCE
            containsAny("三轴合成", "合成加速度", "ax", "a_x") -> AdvisorFormula.AXES
            containsAny("振动rms", "振动 rms", "加速度rms", "加速度 rms") ||
                readings.any { it.quantity.unit.dimension == AdvisorDimension.ACCELERATION } &&
                (containsAny("均方根", "rms") || containsAny("平方") && containsAny("平均", "均值") && containsAny("开方", "平方根")) ->
                AdvisorFormula.RMS
            containsAny("隔振", "力传递率", "固有频率", "阻尼比", "单自由度") -> AdvisorFormula.ISOLATION
            containsAny("导热", "热传导", "热流速率", "隔热计算") -> AdvisorFormula.THERMAL
            containsAny("照度", "点光源", "入射角") -> AdvisorFormula.LIGHT
            else -> null
        }
    }

    fun suggestedFormulas(): List<AdvisorFormula> {
        if (!isCalculation || readings.isEmpty()) return emptyList()
        val dimensions = readings.map { it.quantity.unit.dimension }.toSet()
        return buildList {
            if (AdvisorDimension.SOUND_LEVEL in dimensions || AdvisorDimension.A_WEIGHTED_LEVEL in dimensions) {
                if (AdvisorDimension.TIME in dimensions) add(AdvisorFormula.NOISE_LEQ)
                if (AdvisorDimension.LENGTH in dimensions) add(AdvisorFormula.NOISE_DISTANCE)
                if (dimensions.all { it == AdvisorDimension.SOUND_LEVEL || it == AdvisorDimension.A_WEIGHTED_LEVEL }) {
                    add(AdvisorFormula.NOISE_SUM)
                    add(AdvisorFormula.NOISE_LEQ)
                }
            }
            if (AdvisorDimension.INTENSITY in dimensions) add(AdvisorFormula.LIGHT)
            if (AdvisorDimension.ACCELERATION in dimensions) {
                add(AdvisorFormula.AXES)
                add(AdvisorFormula.RMS)
            }
            if (AdvisorDimension.MASS in dimensions && AdvisorDimension.STIFFNESS in dimensions) {
                add(AdvisorFormula.ISOLATION)
            }
            if (AdvisorDimension.CONDUCTIVITY in dimensions) add(AdvisorFormula.THERMAL)
            if (AdvisorDimension.POWER in dimensions && AdvisorDimension.LENGTH in dimensions) add(AdvisorFormula.EMF)
        }.take(4)
    }

    fun startCalculation(formula: AdvisorFormula): AdvisorCalculationState {
        val parsed = parseCalculation(formula)
        val optional = when (formula) {
            AdvisorFormula.ISOLATION -> !containsAny("固有频率") || containsAny("传递率", "频率比")
            AdvisorFormula.EMF -> containsAny("屏蔽") || parsed.containsKey("loss")
            AdvisorFormula.NOISE_DISTANCE -> parsed.containsKey("loss") ||
                containsAny("屏障", "插入损失") && !containsAny("无屏障", "不加屏障", "没有屏障")
            else -> false
        }
        return AdvisorCalculationState(formula, parsed, useOptionalParameter = optional)
    }

    fun continueCalculation(previous: AdvisorCalculationState): AdvisorCalculationState? {
        val detected = explicitFormula()
        val slot = previous.waitingFor
        if (detected != null && detected != previous.formula) return null
        val unnamed = readings.singleOrNull()?.takeIf { item ->
            text.substring(0, item.range.first).trim()
                .matches(Regex("""(?:(?:是|为|补上|就是|为\s*|约)\s*)?""")) &&
                text.substring(item.range.last + 1).trim() in setOf("", "。", ".", "！", "!", "左右")
        }
        // A fresh complete question about the same formula starts with its own values.
        if (!isRevision && unnamed == null && (slot == null || isCalculation || detected != null)) return null
        val parsed = parseCalculation(previous.formula, revision = true)
        val updates = if (slot != null && unnamed != null) mapOf(slot to unnamed.quantity) else parsed
        if (updates.isEmpty()) {
            return previous.takeIf { text.trimEnd('。', '！', '!', '？', '?') in setOf("重新算", "再算一次", "重新算一次") }
        }
        return previous.copy(
            inputs = previous.inputs + updates,
            waitingFor = null,
            useOptionalParameter = previous.useOptionalParameter || "loss" in updates
        )
    }

    private fun parseCalculation(formula: AdvisorFormula, revision: Boolean = false): Map<String, AdvisorQuantity> =
        buildMap {
            fun putIf(key: String, value: AdvisorQuantity?) { if (value != null) put(key, value) }
            when (formula) {
                AdvisorFormula.NOISE_LEQ, AdvisorFormula.NOISE_SUM -> {
                    val locatedLevels = readingsWithSharedUnit(AdvisorUnit.DB, AdvisorUnit.DBA)
                    val levels = locatedLevels.map(LocatedAdvisorQuantity::quantity)
                    val locatedTimes = readings.filter { it.quantity.unit.dimension == AdvisorDimension.TIME }
                    val times = locatedTimes.map(LocatedAdvisorQuantity::quantity)
                    val index = segmentIndex.find(text)?.groupValues?.get(1)?.let(::parseSegmentIndex)
                    if (revision) {
                        if (index != null) {
                            putIf("level$index", levels.singleOrNull())
                            putIf("time$index", times.singleOrNull())
                        }
                    } else {
                        val copies = if (formula == AdvisorFormula.NOISE_SUM && levels.size == 1) {
                            sourceCount.find(text)?.groupValues?.get(1)?.let(::parseSegmentIndex)
                        } else null
                        val segmentLevels = if (copies != null && copies in 2..20) List(copies) { levels.single() } else levels
                        if (segmentLevels.size <= 20) {
                            segmentLevels.forEachIndexed { i, level -> put("level${i + 1}", level) }
                        }
                        if (formula == AdvisorFormula.NOISE_LEQ) {
                            val durations = when {
                                times.size == segmentLevels.size -> times
                                times.size == 1 && containsAny("各", "每段") -> List(segmentLevels.size) { times.single() }
                                times.isEmpty() && containsAny("等时", "相同时长", "相同时间") ->
                                    List(segmentLevels.size) { AdvisorQuantity(1.0, AdvisorUnit.SECOND) }
                                index != null && times.size == 1 -> {
                                    put("time$index", times.single())
                                    emptyList()
                                }
                                else -> emptyList()
                            }
                            if (durations.size <= 20) durations.forEachIndexed { i, time -> put("time${i + 1}", time) }
                            if (durations.isEmpty() && index == null && !containsAny("分别", "其中一段") &&
                                locatedLevels.size in 2..20) {
                                // A time written inside a segment can fill that segment even when later times are missing.
                                for (i in 0 until locatedLevels.lastIndex) {
                                    val start = locatedLevels[i].range.last
                                    val end = locatedLevels[i + 1].range.first
                                    val time = locatedTimes.singleOrNull { it.range.first > start && it.range.last < end }
                                    putIf("time${i + 1}", time?.quantity)
                                }
                            }
                        }
                    }
                }
                AdvisorFormula.NOISE_DISTANCE -> {
                    val loss = named(AdvisorDimension.SOUND_LEVEL, """插入损失|插损|屏障损失|il""")
                        ?: readings.singleOrNull { item ->
                            item.quantity.unit == AdvisorUnit.DB &&
                                Regex("""^\s*(?:的)?(?:隔声)?屏障""").containsMatchIn(text.substring(item.range.last + 1))
                        }?.quantity
                    val levels = sounds().toMutableList().apply { if (loss != null) remove(loss) }
                    val lengths = amounts(AdvisorDimension.LENGTH)
                    putIf("level", namedSound("""参考声级|初始声级|l0""") ?: levels.singleOrNull())
                    val ref = named(AdvisorDimension.LENGTH, """参考距离|初始距离|参考测距|r0""")
                    val target = named(AdvisorDimension.LENGTH, """接收距离|目标距离|接收点距离|(?<!参考)(?<!初始)距离|r""")
                    if (ref != null || target != null) {
                        fun remaining(value: AdvisorQuantity?) = if (!revision && lengths.size == 2) {
                            lengths.toMutableList().apply { remove(value) }.singleOrNull()
                        } else null
                        putIf("reference", ref ?: remaining(target))
                        putIf("distance", target ?: remaining(ref))
                    } else if (!revision && lengths.size == 2) {
                        put("reference", lengths[0])
                        put("distance", lengths[1])
                    }
                    putIf("loss", loss)
                }
                AdvisorFormula.LIGHT -> {
                    putIf("intensity", amount(AdvisorDimension.INTENSITY))
                    putIf("distance", amount(AdvisorDimension.LENGTH))
                    putIf("angle", amount(AdvisorDimension.ANGLE) ?: if (containsAny("垂直入射", "法向入射", "正入射")) {
                        AdvisorQuantity(0.0, AdvisorUnit.DEGREE)
                    } else null)
                }
                AdvisorFormula.AXES -> {
                    for (axis in listOf("x", "y", "z")) {
                        putIf(axis, named(AdvisorDimension.ACCELERATION, "a_?$axis|${axis}轴"))
                    }
                }
                AdvisorFormula.RMS -> {
                    val values = readingsWithSharedUnit(AdvisorUnit.ACCELERATION, AdvisorUnit.GRAVITY)
                        .map(LocatedAdvisorQuantity::quantity)
                    if (!revision && values.size <= 20) values.forEachIndexed { i, value -> put("sample${i + 1}", value) }
                    if (revision) segmentIndex.find(text)?.groupValues?.get(1)?.let(::parseSegmentIndex)
                        ?.let { putIf("sample$it", values.singleOrNull()) }
                }
                AdvisorFormula.ISOLATION -> {
                    putIf("mass", amount(AdvisorDimension.MASS))
                    putIf("stiffness", amount(AdvisorDimension.STIFFNESS))
                    putIf("damping", amount(AdvisorDimension.DAMPING))
                    putIf("frequency", amount(AdvisorDimension.FREQUENCY))
                }
                AdvisorFormula.THERMAL -> {
                    putIf("conductivity", amount(AdvisorDimension.CONDUCTIVITY))
                    putIf("area", amount(AdvisorDimension.AREA))
                    putIf("temperature", named(AdvisorDimension.TEMPERATURE, """温差|δt|deltat"""))
                    putIf("thickness", named(AdvisorDimension.LENGTH, """厚度|d""") ?: amount(AdvisorDimension.LENGTH))
                }
                AdvisorFormula.EMF -> {
                    putIf("power", amount(AdvisorDimension.POWER))
                    putIf("gain", amount(AdvisorDimension.ANTENNA_GAIN) ?: if (containsAny("各向同性")) {
                        AdvisorQuantity(0.0, AdvisorUnit.DBI)
                    } else null)
                    putIf("distance", amount(AdvisorDimension.LENGTH))
                    putIf("loss", amount(AdvisorDimension.SOUND_LEVEL))
                }
            }
        }

    fun amount(dimension: AdvisorDimension) = amounts(dimension).singleOrNull()

    private fun amounts(dimension: AdvisorDimension) =
        readings.map { it.quantity }.filter { it.unit.dimension == dimension }

    private fun named(dimension: AdvisorDimension, pattern: String): AdvisorQuantity? {
        val before = Regex("""(?:^|[^a-z0-9])(?:$pattern)\s*(?:[=:为是]|改成|改为|换成|调整为)?\s*$""")
        return readings.singleOrNull { item ->
            item.quantity.unit.dimension == dimension && before.containsMatchIn(text.substring(0, item.range.first))
        }?.quantity
    }

    private fun namedSound(pattern: String) = named(AdvisorDimension.SOUND_LEVEL, pattern)
        ?: named(AdvisorDimension.A_WEIGHTED_LEVEL, pattern)

    private fun sounds() = readingsWithSharedUnit(AdvisorUnit.DB, AdvisorUnit.DBA).map(LocatedAdvisorQuantity::quantity)

    private fun readingsWithSharedUnit(vararg units: AdvisorUnit): List<LocatedAdvisorQuantity> = buildList {
        for (item in readings) {
            val reading = item.quantity
            if (reading.unit !in units) continue
            // “60 和 70 dB(A)” shares the final unit across the adjacent list.
            val prefix = sharedUnitPrefix.find(text.substring(0, item.range.first))
            if (prefix != null) {
                for (match in numberPattern.findAll(prefix.value)) {
                    val value = match.value.toDoubleOrNull()?.takeIf(Double::isFinite) ?: continue
                    val start = prefix.range.first + match.range.first
                    add(LocatedAdvisorQuantity(AdvisorQuantity(value, reading.unit), start until start + match.value.length))
                }
            }
            add(item)
        }
    }
}

private val numberPattern = Regex(ADVISOR_NUMBER)
private val sharedUnitPrefix = Regex("""(?<![0-9.a-z])(?:$ADVISOR_NUMBER\s*(?:和|与|、|,))+\s*$""")
private val segmentIndex = Regex("""第(\d{1,2}|十[一二三四五六七八九]?|二十|[一二两三四五六七八九])\s*(?:段|项|个|次)""")
private val sourceCount = Regex("""(\d{1,2}|[一二两三四五六七八九十])\s*(?:个|台|处)""")
private fun parseSegmentIndex(value: String): Int? {
    val digit = "一二三四五六七八九".indexOf(value.last()) + 1
    return (value.toIntOrNull() ?: when (value) {
        "两" -> 2
        "十" -> 10
        "二十" -> 20
        else -> if (value.startsWith("十")) 10 + digit else digit
    }).takeIf { it in 1..20 }
}

private data class CalculationField(
    val key: String,
    val label: String,
    val unit: AdvisorUnit,
    val valid: (Double) -> Boolean = Double::isFinite
)

private fun field(key: String, label: String, unit: AdvisorUnit, valid: (Double) -> Boolean = Double::isFinite) =
    CalculationField(key, label, unit, valid)

private fun AdvisorCalculationState.requiredFields(): List<CalculationField> = when (formula) {
    AdvisorFormula.NOISE_SUM, AdvisorFormula.NOISE_LEQ -> buildList {
        val count = (1..20).lastOrNull { "level$it" in inputs }?.coerceAtLeast(2) ?: 2
        val unit = (inputs["level1"]?.unit ?: inputs["level2"]?.unit)
            ?.takeIf { it == AdvisorUnit.DB || it == AdvisorUnit.DBA } ?: AdvisorUnit.DBA
        for (i in 1..count) add(field("level$i", "第 ${i} 段声级", unit))
        if (formula == AdvisorFormula.NOISE_LEQ) {
            for (i in 1..count) add(field("time$i", "第 ${i} 段持续时间", AdvisorUnit.SECOND) { it > 0 })
        }
    }
    AdvisorFormula.NOISE_DISTANCE -> listOfNotNull(
        field("level", "参考声级", if (inputs["level"]?.unit == AdvisorUnit.DBA) AdvisorUnit.DBA else AdvisorUnit.DB),
        field("reference", "参考距离", AdvisorUnit.METRE) { it > 0 },
        field("distance", "接收距离", AdvisorUnit.METRE) { it > 0 },
        field("loss", "屏障插入损失", AdvisorUnit.DB) { it >= 0 }.takeIf { useOptionalParameter }
    )
    AdvisorFormula.LIGHT -> listOf(
        field("intensity", "光强", AdvisorUnit.CANDELA) { it >= 0 },
        field("distance", "接收距离", AdvisorUnit.METRE) { it > 0 },
        field("angle", "相对接收面法线的入射角", AdvisorUnit.DEGREE) { it in 0.0..180.0 }
    )
    AdvisorFormula.AXES -> listOf("x", "y", "z").map { field(it, "${it.uppercase()} 轴加速度", AdvisorUnit.ACCELERATION) }
    AdvisorFormula.RMS -> {
        val count = (1..20).lastOrNull { "sample$it" in inputs }?.coerceAtLeast(2) ?: 2
        (1..count).map { field("sample$it", "第 $it 个等间隔加速度读数", AdvisorUnit.ACCELERATION) }
    }
    AdvisorFormula.ISOLATION -> listOfNotNull(
        field("mass", "质量", AdvisorUnit.KILOGRAM) { it > 0 },
        field("stiffness", "刚度", AdvisorUnit.STIFFNESS) { it > 0 },
        field("damping", "阻尼系数", AdvisorUnit.DAMPING) { it >= 0 }.takeIf { useOptionalParameter },
        field("frequency", "激励频率", AdvisorUnit.HERTZ) { it >= 0 }.takeIf { useOptionalParameter }
    )
    AdvisorFormula.THERMAL -> listOf(
        field("conductivity", "导热系数", AdvisorUnit.WATT_CONDUCTIVITY) { it > 0 },
        field("area", "传热面积", AdvisorUnit.SQUARE_METRE) { it > 0 },
        field("temperature", "两侧温差", AdvisorUnit.KELVIN),
        field("thickness", "平壁厚度", AdvisorUnit.METRE) { it > 0 }
    )
    AdvisorFormula.EMF -> listOfNotNull(
        field("power", "发射功率", AdvisorUnit.WATT) { it >= 0 },
        field("gain", "天线增益", AdvisorUnit.DBI),
        field("distance", "接收距离", AdvisorUnit.METRE) { it > 0 },
        field("loss", "屏蔽效能", AdvisorUnit.DB) { it >= 0 }.takeIf { useOptionalParameter }
    )
}

internal fun calculationReply(state: AdvisorCalculationState): LocalAdvisorReply {
    val fields = state.requiredFields()
    val values = mutableMapOf<String, Double>()
    for (spec in fields) {
        val input = state.inputs[spec.key]
        val value = when {
            spec.key == "temperature" && input?.unit?.dimension == AdvisorDimension.TEMPERATURE -> input.value
            spec.key == "level" && input?.unit in setOf(AdvisorUnit.DB, AdvisorUnit.DBA) -> input?.value
            spec.key.startsWith("level") && state.inputs["level1"] == null &&
                input?.unit in setOf(AdvisorUnit.DB, AdvisorUnit.DBA) -> input?.value
            else -> input?.inUnit(spec.unit)
        }
        if (value == null || !value.isFinite() || !spec.valid(value)) {
            val unit = if (spec.key == "level" || spec.key == "level1" && state.inputs.isEmpty()) "dB 或 dB(A)" else spec.unit.symbol
            return LocalAdvisorReply(
                "请补全或核对${spec.label}（$unit）。${if (spec.key.startsWith("level")) "各声级需使用相同计权。" else ""}",
                listOf(state.formula.sourceId), state.copy(waitingFor = spec.key)
            )
        }
        values[spec.key] = value
    }
    val answer = try {
        solve(state, values)
    } catch (_: IllegalArgumentException) {
        null
    }
    return LocalAdvisorReply(
        answer ?: "这组输入无法得到有限的计算结果。请核对参数量级或适用条件。",
        listOf(state.formula.sourceId), state.copy(waitingFor = null)
    )
}

private fun solve(state: AdvisorCalculationState, values: Map<String, Double>): String? {
    fun v(key: String) = values.getValue(key)
    fun n(value: Double) = advisorCalculationNumber(value)
    return when (state.formula) {
        AdvisorFormula.NOISE_SUM, AdvisorFormula.NOISE_LEQ -> {
            val levels = values.filterKeys { it.startsWith("level") }.values.toList()
            val unit = state.inputs.getValue("level1").unit.symbol
            val sum = state.formula == AdvisorFormula.NOISE_SUM
            val parts = levels.mapIndexed { i, level ->
                AcousticsEngine.LeqSegment(level, if (sum) 1.0 else v("time${i + 1}"))
            }
            val leq = AcousticsEngine.computeLeq(parts)
            if (!leq.isFinite()) return null
            if (sum) {
                val result = leq + 10 * log10(levels.size.toDouble())
                "条件 · 同一测点、同一计权的独立非相干声源\n" +
                    "代入 ${levels.joinToString("、") { "${n(it)} $unit" }}。\n" +
                    "L = 10 lg(Σ10^(Lᵢ/10)) ≈ ${n(result)} $unit。"
            } else {
                val terms = levels.mapIndexed { i, level -> "${n(level)} $unit × ${n(v("time${i + 1}"))} s" }
                "已知 ${terms.joinToString("、")}。\n" +
                    "Leq = 10 lg(Σtᵢ·10^(Lᵢ/10) ÷ Σtᵢ) ≈ ${n(leq)} $unit。"
            }
        }
        AdvisorFormula.NOISE_DISTANCE -> {
            val unit = state.inputs.getValue("level").unit.symbol
            val loss = values["loss"] ?: 0.0
            val result = NoiseControlModel.evaluate(
                v("level"), v("reference"), v("distance"), state.useOptionalParameter, loss, listOf(v("distance"))
            )
            if (!result.lpAfterDb.isFinite() || !result.lpBeforeDb.isFinite()) return null
            buildString {
                appendLine("条件 · 理想自由声场点声源")
                appendLine("距离衰减 20 lg(${n(v("distance"))}/${n(v("reference"))}) = ${n(result.attenuationDb)} dB。")
                append("参考声级 ${n(v("level"))} $unit，治理前 ${n(result.lpBeforeDb)} $unit。")
                if (state.useOptionalParameter) append("\n减去 ${n(loss)} dB 插入损失，治理后 ${n(result.lpAfterDb)} $unit。")
            }
        }
        AdvisorFormula.LIGHT -> {
            val result = v("intensity") * cos(Math.toRadians(v("angle"))).coerceAtLeast(0.0) / v("distance").pow(2)
            if (!result.isFinite()) return null
            "入射角按接收面法线计。E = I × max(cos θ, 0) ÷ r²。\n" +
                "代入 ${n(v("intensity"))} cd、${n(v("angle"))}° 和 ${n(v("distance"))} m，照度约为 ${n(result)} lx。"
        }
        AdvisorFormula.AXES -> {
            val result = Math.hypot(Math.hypot(v("x"), v("y")), v("z"))
            if (!result.isFinite()) return null
            "同一时刻三轴读数统一为 m/s²。\n" +
                "a = √(ax² + ay² + az²) = √(${n(v("x"))}² + ${n(v("y"))}² + ${n(v("z"))}²) ≈ ${n(result)} m/s²。"
        }
        AdvisorFormula.RMS -> {
            val samples = values.values.toList()
            val result = StatisticsEngine.rms(samples)
            if (!result.isFinite()) return null
            "条件 · 同一测量轴的等间隔读数\n" +
                "代入 ${samples.joinToString("、", transform = ::n)} m/s²，RMS = √(Σaᵢ²/n) ≈ ${n(result)} m/s²。"
        }
        AdvisorFormula.ISOLATION -> {
            val natural = sqrt(v("stiffness") / v("mass")) / (2 * PI)
            if (!natural.isFinite() || natural <= 0) return null
            val start = "fₙ = √(${n(v("stiffness"))}/${n(v("mass"))})/(2π) ≈ ${n(natural)} Hz。"
            if (!state.useOptionalParameter) return start
            val ratio = v("frequency") / natural
            val damping = v("damping") / (2 * sqrt(v("stiffness")) * sqrt(v("mass")))
            if (v("damping") == 0.0 && abs(ratio - 1.0) < 1e-9) {
                return "$start 理想无阻尼且激励频率等于固有频率，模型无有限稳态解。"
            }
            val force = 2 * damping * ratio
            val transmission = Math.hypot(1.0, force) / Math.hypot(1.0 - ratio * ratio, force)
            if (!transmission.isFinite()) return null
            "$start 阻尼比 ζ ≈ ${n(damping)}，频率比 r ≈ ${n(ratio)}。\n" +
                "T = √(1 + (2ζr)²) ÷ √((1 − r²)² + (2ζr)²)，T ≈ ${n(transmission)}。"
        }
        AdvisorFormula.THERMAL -> {
            val watts = v("conductivity") * v("area") * abs(v("temperature")) / v("thickness")
            if (!watts.isFinite()) return null
            "条件 · 一维稳态平壁导热\n" +
                "Q = λA|ΔT|/d = ${n(v("conductivity"))} × ${n(v("area"))} × ${n(abs(v("temperature")))} ÷ ${n(v("thickness"))} ≈ ${n(watts)} W。"
        }
        AdvisorFormula.EMF -> {
            val gain = 10.0.pow(v("gain") / 10)
            val level = v("power") * gain / (4 * PI * v("distance").pow(2))
            if (!gain.isFinite() || !level.isFinite()) return null
            val start = "条件 · 远场自由空间\n线性增益 G = 10^(${n(v("gain"))}/10) ≈ ${n(gain)}。\n" +
                "S = PtG/(4πr²) = ${n(v("power"))} × ${n(gain)} ÷ (4π × ${n(v("distance"))}²) ≈ ${n(level)} W/m²。"
            if (!state.useOptionalParameter) start else {
                val loss = v("loss")
                "$start\n屏蔽后乘以 10^(−${n(loss)}/10)，得到 ${n(level * 10.0.pow(-loss / 10))} W/m²。"
            }
        }
    }
}
