package com.ecosense.app.feature.monitor

import com.ecosense.app.core.model.Experiment
import com.ecosense.app.core.model.ExperimentParameter
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.core.physics.ElectromagneticShieldingModel
import com.ecosense.app.core.physics.LightShieldingModel
import com.ecosense.app.core.physics.ThermalConductionModel
import com.ecosense.app.core.physics.VibrationIsolationModel
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.tan

internal data class SimulationInput(
    val key: String,
    val label: String,
    val unit: String,
    val default: Double,
    val range: ClosedFloatingPointRange<Double>
) {
    fun parse(text: String): Double? = text.trim().replace('−', '-').replace('－', '-').replace('，', '.').replace(',', '.')
        .replace('．', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it in range }

    val rangeLabel: String get() = "${simulationNumber(range.start)}～${simulationNumber(range.endInclusive)} $unit"
}

internal data class SimulationSample(val x: Double, val before: Double, val after: Double? = null)
internal data class SimulationMarker(val x: Double, val y: Double, val after: Boolean)

internal data class SimulationCurve(
    val xLabel: String,
    val xUnit: String,
    val yLabel: String,
    val yUnit: String,
    val samples: List<SimulationSample>,
    val markers: List<SimulationMarker>,
    val paired: Boolean = true
) {
    val firstX get() = samples.first().x
    val lastX get() = samples.last().x
    val highY: Double = samples.maxOf { maxOf(it.before, it.after ?: 0.0) }.takeIf { it > 0.0 } ?: 1.0
}

internal sealed interface SimulationScene {
    data class Light(val heightM: Double, val targetM: Double, val strayM: Double) : SimulationScene
    data class Vibration(val transmission: Double?, val naturalFrequencyHz: Double) : SimulationScene
    data class Thermal(val thicknessBeforeCm: Double, val thicknessAfterCm: Double, val direction: Int) : SimulationScene
    data class Radio(val distanceM: Double, val shieldingDb: Double, val transmission: Double) : SimulationScene
}

internal data class SimulationResult(
    val before: Double,
    val after: Double?,
    val details: List<String>,
    val curve: SimulationCurve,
    val scene: SimulationScene
) {
    val evaluationNote: String get() = when {
        after == null -> "无阻尼共振，模型没有有限稳态解。请调节阻尼或激励频率。"
        before == after -> "当前参数下，该指标在治理前后相同。"
        before > after -> "当前参数下，方案降低了该指标。"
        else -> "当前参数下，该指标升高。请检查方案参数。"
    }
}

internal enum class TeachingSimulation(
    val factor: PollutionType,
    val title: String,
    val modelName: String,
    val metric: String,
    val unit: String,
    val beforeLabel: String,
    val afterLabel: String,
    val assumptions: String,
    val setupFields: List<SimulationInput>,
    val treatmentFields: List<SimulationInput>
) {
    LIGHT(
        PollutionType.LIGHT, "灯具遮光", "点光源余弦配光与遮光", "非目标点照度", "lx", "未遮光", "加装遮光",
        "单点光源照射水平面。距离是灯具到测点的斜距。光束角为半强度全角，朝向以竖直向下为 0°，正值向右。遮光以竖直方向为基准，对截止角以外的光按透光率衰减。仅计算直射光。",
        listOf(
            SimulationInput("intensity_cd", "轴向光强", "cd", 1200.0, 1.0..50_000.0),
            SimulationInput("height_m", "灯高", "m", 4.0, 0.5..20.0),
            SimulationInput("tilt_deg", "朝向", "°", 15.0, -75.0..75.0),
            SimulationInput("beam_deg", "光束角", "°", 100.0, 10.0..170.0),
            SimulationInput("target_m", "目标点位置", "m", 3.0, -30.0..30.0),
            SimulationInput("stray_m", "非目标点位置", "m", 8.0, -30.0..30.0)
        ),
        listOf(
            SimulationInput("cutoff_deg", "遮光截止角", "°", 60.0, 0.0..90.0),
            SimulationInput("transmission_pct", "遮光区透光率", "%", 10.0, 0.0..100.0)
        )
    ),
    VIBRATION(
        PollutionType.VIBRATION, "弹性支承隔振", "单自由度稳态力传递", "力传递率", "倍", "刚性连接", "弹性支承",
        "用刚性连接的力传递率 1 作为基线。弹性支承采用线性弹簧与黏性阻尼，受单频简谐力激励。图中的模型结果描述传给基础的力幅值与激励力幅值之比。",
        listOf(
            SimulationInput("mass_kg", "设备质量", "kg", 50.0, 0.1..2000.0),
            SimulationInput("frequency_hz", "激励频率", "Hz", 20.0, 0.0..500.0)
        ),
        listOf(
            SimulationInput("stiffness_n_m", "支承总刚度", "N/m", 50_000.0, 100.0..10_000_000.0),
            SimulationInput("damping_ns_m", "黏性阻尼", "N·s/m", 150.0, 0.0..20_000.0)
        )
    ),
    THERMAL(
        PollutionType.THERMAL, "平板隔热", "均质平板一维稳态导热", "导热速率幅值", "W", "原厚度", "方案厚度",
        "均质平板，两侧表面温度固定，仅计算沿厚度方向的稳态导热。温差为 A 面温度减 B 面温度，正值表示热量从 A 面流向 B 面。计算忽略对流、辐射和热桥。",
        listOf(
            SimulationInput("conductivity_w_mk", "导热系数", "W/(m·K)", 0.04, 0.001..500.0),
            SimulationInput("area_m2", "受热面积", "m²", 2.0, 0.01..500.0),
            SimulationInput("temperature_difference_k", "两侧温差", "K", 20.0, -300.0..300.0),
            SimulationInput("thickness_before_cm", "原厚度", "cm", 2.0, 0.1..200.0)
        ),
        listOf(SimulationInput("thickness_after_cm", "方案厚度", "cm", 4.0, 0.1..200.0))
    ),
    ELECTROMAGNETIC(
        PollutionType.ELECTROMAGNETIC, "射频屏蔽", "远场自由空间功率密度", "测点功率密度", "W/m²", "无遮蔽", "理想屏蔽",
        "按测点方向的天线增益和自由空间远场求值。使用前需确认测距位于该天线的远场。屏蔽效能按功率衰减计算，忽略反射、缝隙和绕射。适用指标为射频功率密度。",
        listOf(
            SimulationInput("power_w", "发射功率", "W", 10.0, 0.0..10_000.0),
            SimulationInput("gain_dbi", "天线增益", "dBi", 6.0, -20.0..60.0),
            SimulationInput("distance_m", "测点距离", "m", 10.0, 0.1..500.0)
        ),
        listOf(SimulationInput("shielding_db", "屏蔽效能", "dB", 10.0, 0.0..120.0))
    );

    val fields = setupFields + treatmentFields

    fun defaults(): Map<String, String> = fields.associate { it.key to simulationNumber(it.default) }

    fun parse(fieldsText: Map<String, String>): Map<String, Double>? {
        return fields.associate { it.key to (it.parse(fieldsText[it.key].orEmpty()) ?: return null) }
    }

    fun evaluate(values: Map<String, Double>): SimulationResult {
        require(fields.all { field -> values[field.key]?.let { it.isFinite() && it in field.range } == true })
        return when (this) {
            LIGHT -> lightResult(values)
            VIBRATION -> vibrationResult(values)
            THERMAL -> thermalResult(values)
            ELECTROMAGNETIC -> radioResult(values)
        }
    }

    fun createExperiment(id: String, pointId: String?, createdAt: Long, values: Map<String, Double>): Experiment? {
        val result = evaluate(values)
        val after = result.after ?: return null
        return Experiment(
            id = id,
            pollutionType = factor,
            title = "${factor.labelZh} · $title",
            modelName = modelName,
            beforeValue = result.before,
            afterValue = after,
            deltaValue = result.before - after,
            unit = unit,
            summaryText = (listOf("对比指标为$metric。") + result.details).joinToString(" "),
            assumptionsNote = assumptions,
            createdAt = createdAt,
            parameters = fields.map { ExperimentParameter(experimentId = id, paramKey = it.key,
                paramLabel = it.label, paramValue = values.getValue(it.key), unit = it.unit) },
            pointId = pointId
        )
    }

    fun restore(experiment: Experiment): SimulationResult? {
        if (experiment.modelName != modelName || experiment.pollutionType != factor || experiment.unit != unit) return null
        if (!experiment.beforeValue.isFinite() || !experiment.afterValue.isFinite()) return null
        val saved = experiment.parameters.associate { it.paramKey to it.paramValue }
        if (saved.size != fields.size || saved.size != experiment.parameters.size) return null
        return try {
            evaluate(saved).takeIf { it.after != null }
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    companion object {
        fun forFactor(factor: PollutionType): TeachingSimulation? = entries.firstOrNull { it.factor == factor }
        // A saved model name and its parameter keys identify the formula version used in the report.
        fun forExperiment(experiment: Experiment): TeachingSimulation? = forFactor(experiment.pollutionType)
            ?.takeIf { it.modelName == experiment.modelName && it.unit == experiment.unit }
    }
}

private fun lightResult(values: Map<String, Double>): SimulationResult {
    val beam = LightShieldingModel.Beam(
        values.getValue("intensity_cd"), values.getValue("height_m"), values.getValue("tilt_deg"),
        values.getValue("beam_deg"), values.getValue("cutoff_deg"), values.getValue("transmission_pct") / 100
    )
    val targetM = values.getValue("target_m")
    val strayM = values.getValue("stray_m")
    val target = LightShieldingModel.horizontalIlluminance(beam, targetM)
    val stray = LightShieldingModel.horizontalIlluminance(beam, strayM)
    val extent = maxOf(8.0, abs(targetM) * 1.3, abs(strayM) * 1.3, beam.heightM * 1.6)
    val cutoff = beam.heightM * tan(Math.toRadians(beam.cutoffDegrees))
    val edgeStep = extent / 4096
    val edges = if (cutoff < extent) listOf(-cutoff - edgeStep, -cutoff, cutoff, cutoff + edgeStep) else emptyList()
    val samples = sampleAxis(-extent, extent, edges + listOf(0.0, targetM, strayM)).map { offset ->
        val light = LightShieldingModel.horizontalIlluminance(beam, offset)
        SimulationSample(offset, light.beforeLx, light.afterLx)
    }
    return SimulationResult(
        stray.beforeLx, stray.afterLx,
        listOf("目标点照度 ${simulationNumber(target.beforeLx)} → ${simulationNumber(target.afterLx)} lx。",
            "地面位置以灯下为 0 m，负值在左，正值在右。"),
        SimulationCurve("地面横向距离", "m", "水平照度", "lx", samples,
            listOf(SimulationMarker(strayM, stray.beforeLx, false), SimulationMarker(strayM, stray.afterLx, true))),
        SimulationScene.Light(beam.heightM, targetM, strayM)
    )
}

private fun vibrationResult(values: Map<String, Double>): SimulationResult {
    val support = VibrationIsolationModel.Support(values.getValue("mass_kg"), values.getValue("stiffness_n_m"),
        values.getValue("damping_ns_m"))
    val frequency = values.getValue("frequency_hz")
    val natural = support.naturalFrequencyHz
    val rigid = VibrationIsolationModel.RIGID_SUPPORT_RATIO
    val transmission = support.transmittedForceRatio(frequency)
    val end = maxOf(natural * 2.4, frequency * 1.3)
    val samples = sampleAxis(0.0, end, listOf(natural, frequency)).map { hz ->
        SimulationSample(hz, rigid, support.transmittedForceRatio(hz))
    }
    val markers = listOf(SimulationMarker(frequency, rigid, false)) +
        listOfNotNull(transmission?.let { SimulationMarker(frequency, it, true) })
    return SimulationResult(
        rigid, transmission,
        listOf("固有频率 ${simulationNumber(natural)} Hz · 阻尼比 ${simulationNumber(support.dampingRatio)}。"),
        SimulationCurve("激励频率", "Hz", "力传递率", "倍", samples, markers), SimulationScene.Vibration(transmission, natural)
    )
}

private fun thermalResult(values: Map<String, Double>): SimulationResult {
    val slab = ThermalConductionModel.Slab(values.getValue("conductivity_w_mk"), values.getValue("area_m2"),
        values.getValue("temperature_difference_k"))
    val beforeCm = values.getValue("thickness_before_cm")
    val afterCm = values.getValue("thickness_after_cm")
    val signedBefore = slab.heatRateW(beforeCm / 100)
    val before = abs(signedBefore)
    val after = abs(slab.heatRateW(afterCm / 100))
    val direction = signedBefore.compareTo(0.0)
    val heatDirection = when {
        direction > 0 -> "热流方向 A 面 → B 面。"
        direction < 0 -> "热流方向 B 面 → A 面。"
        else -> "两侧等温，无净导热。"
    }
    val samples = sampleAxis(minOf(beforeCm, afterCm) * 0.6, maxOf(beforeCm, afterCm) * 1.5,
        listOf(beforeCm, afterCm)).map { thickness -> SimulationSample(thickness, abs(slab.heatRateW(thickness / 100))) }
    return SimulationResult(
        before, after, listOf(heatDirection),
        SimulationCurve("材料厚度", "cm", "导热速率幅值", "W", samples,
            listOf(SimulationMarker(beforeCm, before, false), SimulationMarker(afterCm, after, true)), paired = false),
        SimulationScene.Thermal(beforeCm, afterCm, direction)
    )
}

private fun radioResult(values: Map<String, Double>): SimulationResult {
    val transmitter = ElectromagneticShieldingModel.Transmitter(values.getValue("power_w"), values.getValue("gain_dbi"),
        values.getValue("shielding_db"))
    val distance = values.getValue("distance_m")
    val atReceiver = transmitter.evaluateAt(distance)
    val samples = sampleAxis(distance * 0.5, distance * 2.5, listOf(distance)).map { radius ->
        val density = transmitter.evaluateAt(radius)
        SimulationSample(radius, density.beforeWPerM2, density.afterWPerM2)
    }
    return SimulationResult(
        atReceiver.beforeWPerM2, atReceiver.afterWPerM2,
        listOf("方向增益 ${simulationNumber(transmitter.gain)} 倍 · 透射功率比例 ${simulationNumber(transmitter.transmission * 100)}%。"),
        SimulationCurve("测点距离", "m", "功率密度", "W/m²", samples,
            listOf(SimulationMarker(distance, atReceiver.beforeWPerM2, false), SimulationMarker(distance, atReceiver.afterWPerM2, true))),
        SimulationScene.Radio(distance, transmitter.shieldingDb, transmitter.transmission)
    )
}

private fun sampleAxis(start: Double, end: Double, extra: List<Double>): List<Double> {
    val evenlySpaced = (0..72).map { start + (end - start) * it / 72 }
    return (evenlySpaced + extra.filter { it in start..end })
        .map { if (it == 0.0) 0.0 else it }
        .distinct()
        .sorted()
}

internal fun simulationNumber(value: Double): String {
    if (!value.isFinite()) return "—"
    val magnitude = abs(value)
    val decimal = BigDecimal.valueOf(value).round(MathContext(5, RoundingMode.HALF_UP)).stripTrailingZeros()
    return if ((magnitude > 0.0 && magnitude < 0.001) || magnitude >= 1_000_000) decimal.toString() else decimal.toPlainString()
}
