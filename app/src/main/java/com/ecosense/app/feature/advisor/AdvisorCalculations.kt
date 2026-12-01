package com.ecosense.app.feature.advisor

import com.ecosense.app.core.physics.AcousticsEngine
import com.ecosense.app.core.physics.NoiseControlModel
import com.ecosense.app.core.physics.StatisticsEngine
import java.text.Normalizer
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

internal fun ReferenceLibrary.calculationAnswer(question: String): Pair<ReferenceArticle, String>? {
    val text = Normalizer.normalize(question, Normalizer.Form.NFKC)
        .replace('−', '-').lowercase(Locale.ROOT)
    val mentionsCalculation = listOf("计算", "求", "公式", "多少", "怎么算", "如何算", "等于", "多大",
        "换算", "代入", "几", "解题", "示例", "例题").any(text::contains)
    if (!mentionsCalculation) return null
    val id = when {
        listOf("声级叠加", "噪声叠加", "声源叠加", "分贝相加", "声级相加", "总声级").any(text::contains) -> "calc-noise-sum"
        listOf("等效声级", "等效连续声级", "leq", "laeq").any(text::contains) -> "calc-noise-leq"
        listOf("功率密度", "屏蔽效能", "天线增益", "屏蔽衰减", "远场").any(text::contains) -> "calc-emf"
        listOf("插入损失", "点声源", "声级衰减", "距离衰减", "接收距离", "隔声屏障").any(text::contains) &&
            !listOf("发射功率", "dbi", "照度", "光强", "电磁").any(text::contains) ->
            "calc-noise-distance"
        listOf("三轴合成", "合成加速度", "振动rms", "振动 rms", "均方根").any(text::contains) -> "calc-vibration-axes"
        listOf("隔振", "力传递率", "固有频率", "阻尼比", "单自由度").any(text::contains) -> "calc-vibration-isolation"
        listOf("导热", "热传导", "热流速率", "隔热计算").any(text::contains) -> "calc-thermal"
        listOf("照度", "点光源", "入射角").any(text::contains) -> "calc-light"
        else -> return null
    }
    val article = get(id) ?: return null
    val answer = try {
        when (id) {
            "calc-noise-distance" -> distanceAnswer(text)
            "calc-noise-leq" -> leqAnswer(text, sum = false)
            "calc-noise-sum" -> leqAnswer(text, sum = true)
            "calc-light" -> lightAnswer(text)
            "calc-vibration-axes" -> axisAnswer(text)
            "calc-vibration-isolation" -> isolationAnswer(text)
            "calc-thermal" -> thermalAnswer(text)
            "calc-emf" -> emfAnswer(text)
            else -> null
        }
    } catch (_: IllegalArgumentException) {
        null
    }
    return article to (answer ?: "请补全题目的数值、单位或适用条件，再按下面的模板代入。\n\n${article.summary}")
}

private const val NUM = "([+-]?(?:\\d+(?:\\.\\d+)?|\\.\\d+)(?:e[+-]?\\d+)?)"
private const val DB = "db\\s*\\(\\s*a\\s*\\)|db(?![a-z(])"
private const val METERS = "m(?![a-z0-9/])|米"
private val levelsPattern = Regex("$NUM\\s*($DB)")
private val distancePattern = Regex("$NUM\\s*(?:$METERS)")
private val decibelsPattern = Regex("$NUM\\s*db(?![a-z(])")

private fun MatchResult.value(): Double? = groupValues[1].toDoubleOrNull()?.takeIf(Double::isFinite)
private fun Regex.values(text: String): List<Double> = findAll(text).mapNotNull { it.value() }.toList()
private fun quantity(text: String, units: String): Double? =
    Regex("$NUM\\s*(?:$units)").values(text).singleOrNull()

private fun named(text: String, keys: String, unit: String): Double? =
    Regex("(?:^|[^a-z0-9])(?:$keys)\\s*(?:[=:为是]\\s*)?$NUM\\s*(?:$unit)")
        .values(text).singleOrNull()

private fun n(value: Double): String = if (abs(value) in 1e-6..<0.1) {
    String.format(Locale.ROOT, "%.6f", value).trimEnd('0')
} else formatAiNumber(value, null)

private fun distanceAnswer(text: String): String? {
    val allLevels = levelsPattern.findAll(text).toList()
    val distances = distancePattern.values(text)
    if (distances.size != 2 || allLevels.isEmpty() || allLevels.size > 2) return null
    val (r0, r) = distances
    val loss = named(text, "插入损失|il", "db(?![a-z(])")
        ?: Regex("$NUM\\s*db\\s*(?:的)?(?:隔声)?屏障").values(text).singleOrNull()
    if (loss == null && allLevels.size != 1 || loss != null && allLevels.size != 2) return null
    if (loss == null && ("屏障" in text || "插入损失" in text) && "无屏障" !in text && "不加屏障" !in text) return null
    val reference = allLevels.firstOrNull { it.value() != loss } ?: allLevels.first()
    val level = reference.value() ?: return null
    val unit = if ('a' in reference.groupValues[2]) "dB(A)" else "dB"
    val result = NoiseControlModel.evaluate(level, r0, r, loss != null, loss ?: 0.0, listOf(r))
    return buildString {
        appendLine("条件 · 理想自由声场点声源")
        appendLine("1. 距离衰减 20 lg(${n(r)}/${n(r0)}) = ${n(result.attenuationDb)} dB。")
        appendLine("2. 治理前声级 L₀ − 距离衰减 = ${n(result.lpBeforeDb)} $unit。")
        if (loss != null) append("3. 减去 ${n(loss)} dB 插入损失，治理后为 ${n(result.lpAfterDb)} $unit。")
    }.trim()
}

private fun leqAnswer(text: String, sum: Boolean): String? {
    val supplied = levelsPattern.findAll(text).toList()
    val count = if (sum && supplied.size == 1) {
        Regex("(\\d{1,2})\\s*(?:个|台|处)").find(text)?.groupValues?.get(1)?.toInt()
            ?: 2.takeIf { "两个" in text || "两台" in text }
    } else null
    val matches = if (count != null && count in 2..20) List(count) { supplied.single() } else supplied
    if (matches.size !in 2..20) return null
    val weighted = matches.map { 'a' in it.groupValues[2] }.distinct().singleOrNull() ?: return null
    val levels = matches.map { it.value() ?: return null }
    val duration = Regex("$NUM\\s*(?:秒|s(?![a-z]))").values(text)
    val weights = when {
        sum -> List(levels.size) { 1.0 }
        duration.size == levels.size && duration.all { it > 0 } -> duration
        duration.isEmpty() && listOf("等时", "相同时长", "相同时间").any(text::contains) -> List(levels.size) { 1.0 }
        duration.size == 1 && "各" in text && duration[0] > 0 -> List(levels.size) { duration[0] }
        else -> return null
    }
    val leq = AcousticsEngine.computeLeq(levels.zip(weights) { level, time -> AcousticsEngine.LeqSegment(level, time) })
    val unit = if (weighted) "dB(A)" else "dB"
    return if (sum) {
        "条件 · 同一测点、同一计权的独立非相干声源\n" +
            "各声级先转为相对能量 10^(L/10)，相加后取 10 lg。\n叠加声级约为 ${n(leq + 10 * log10(levels.size.toDouble()))} $unit。"
    } else {
        val terms = levels.zip(weights).joinToString("、") { (l, t) -> "${n(l)} $unit × ${n(t)} s" }
        "已知 $terms。\n先将每段声级转为 10^(L/10)，乘时长后求和，再除以总时长并取 10 lg。\nLeq ≈ ${n(leq)} $unit。"
    }
}

private fun lightAnswer(text: String): String? {
    val intensity = quantity(text, "cd|坎德拉")?.takeIf { it >= 0 } ?: return null
    val distance = quantity(text, METERS)?.takeIf { it > 0 } ?: return null
    val angle = quantity(text, "°(?!\\s*c)|度")
        ?: if ("垂直入射" in text || "法向入射" in text) 0.0 else return null
    if (angle !in 0.0..180.0) return null
    val reading = intensity * cos(Math.toRadians(angle)).coerceAtLeast(0.0) / distance.pow(2)
    if (!reading.isFinite()) return null
    return "入射角按接收面法线计。E = I × max(cos θ, 0) ÷ r²。\n代入 ${n(intensity)} cd、${n(angle)}° 和 ${n(distance)} m，照度约为 ${n(reading)} lx。"
}

private fun axisAnswer(text: String): String? {
    val unit = """m/s\s*(?:\^?2)|米每二次方秒"""
    val x = named(text, "ax|a_x", unit)
    val y = named(text, "ay|a_y", unit)
    val z = named(text, "az|a_z", unit)
    if (x != null && y != null && z != null) {
        val resultant = Math.hypot(Math.hypot(x, y), z)
        if (!resultant.isFinite()) return null
        return "同一时刻三轴读数统一为 m/s²。\na = √(ax² + ay² + az²) = √(${n(x)}² + ${n(y)}² + ${n(z)}²) ≈ ${n(resultant)} m/s²。"
    }
    if ("rms" !in text && "均方根" !in text) return null
    val readings = Regex("$NUM\\s*(?:$unit)").values(text)
    if (readings.size !in 2..20) return null
    return "条件 · 同一测量轴的等间隔读数\n每个读数平方，求平均后开方。振动加速度 RMS ≈ ${n(StatisticsEngine.rms(readings))} m/s²。"
}

private fun isolationAnswer(text: String): String? {
    val m = named(text, "质量|m", "kg")?.takeIf { it > 0 } ?: return null
    val k = named(text, "刚度|k", "n/m")?.takeIf { it > 0 } ?: return null
    val fn = sqrt(k / m) / (2 * PI)
    if (!fn.isFinite() || fn <= 0) return null
    val start = "fₙ = √(k/m)/(2π) ≈ ${n(fn)} Hz。"
    val c = named(text, "阻尼|c", "n\\s*[·*⋅]?\\s*s/m")?.takeIf { it >= 0 }
    val f = named(text, "激励频率|f", "hz")?.takeIf { it >= 0 }
    if (c == null || f == null) {
        return if ("固有频率" in text && "传递率" !in text && "频率比" !in text) start else null
    }
    val ratio = f / fn
    val damping = c / (2 * sqrt(k) * sqrt(m))
    if (c == 0.0 && abs(ratio - 1.0) < 1e-9) {
        return "$start 理想无阻尼且激励频率等于固有频率，模型无有限稳态解。"
    }
    val force = 2 * damping * ratio
    val transmission = Math.hypot(1.0, force) / Math.hypot(1.0 - ratio * ratio, force)
    if (!transmission.isFinite()) return null
    return "$start 阻尼比 ζ ≈ ${n(damping)}，频率比 r = f/fₙ ≈ ${n(ratio)}。\n代入单自由度谐波力传递率公式，T ≈ ${n(transmission)}。"
}

private fun thermalAnswer(text: String): String? {
    val lambda = named(text, "导热系数|λ|lambda", "w/\\s*\\(m\\s*[·*⋅]?\\s*k\\)")?.takeIf { it > 0 } ?: return null
    val area = quantity(text, "m\\s*\\^?2(?!\\d)|平方米")?.takeIf { it > 0 } ?: return null
    val temperature = named(text, "温差|δt|deltat", "k|°\\s*c|摄氏度") ?: return null
    val thickness = Regex("(?:厚度|\\bd)\\s*(?:[=:为是]\\s*)?$NUM\\s*(mm|cm|m(?![a-z0-9/])|毫米|厘米|米)")
        .findAll(text).singleOrNull() ?: return null
    val scale = when (thickness.groupValues[2]) { "mm", "毫米" -> 1e-3; "cm", "厘米" -> 1e-2; else -> 1.0 }
    val meters = thickness.value()?.times(scale)?.takeIf { it > 0 } ?: return null
    val watts = lambda * area * abs(temperature) / meters
    if (!watts.isFinite()) return null
    return "条件 · 一维稳态平壁导热。先将厚度统一为 ${n(meters)} m。\nQ = λA|ΔT|/d，代入题目数据后 Q ≈ ${n(watts)} W。"
}

private fun emfAnswer(text: String): String? {
    val power = quantity(text, "w(?![a-z/])|瓦")?.takeIf { it >= 0 } ?: return null
    val gain = quantity(text, "dbi") ?: if ("各向同性" in text) 0.0 else return null
    val distance = quantity(text, METERS)?.takeIf { it > 0 } ?: return null
    val shielding = decibelsPattern.values(text)
    if (shielding.size > 1 || (shielding.isEmpty() && "屏蔽效能" in text)) return null
    val linearGain = 10.0.pow(gain / 10)
    val level = power * linearGain / (4 * PI * distance * distance)
    if (!level.isFinite() || !linearGain.isFinite()) return null
    val reduction = shielding.singleOrNull()?.takeIf { it >= 0 }
    if (shielding.isNotEmpty() && reduction == null) return null
    val start = "条件 · 远场自由空间。线性增益 G = 10^(${n(gain)}/10) ≈ ${n(linearGain)}。\n" +
        "S = PtG/(4πr²) ≈ ${n(level)} W/m²。"
    return if (reduction == null) start else
        "$start\n屏蔽后乘以 10^(−${n(reduction)}/10)，得到 ${n(level * 10.0.pow(-reduction / 10))} W/m²。"
}
