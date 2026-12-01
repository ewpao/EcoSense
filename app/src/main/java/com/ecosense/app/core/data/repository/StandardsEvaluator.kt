package com.ecosense.app.core.data.repository

import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.DayPeriod
import com.ecosense.app.core.model.EvaluationStatus
import com.ecosense.app.core.model.Measurement
import com.ecosense.app.core.model.MonitoringPoint
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.core.model.StandardRule
import kotlin.math.sqrt

data class EvaluationResult(
    val status: EvaluationStatus,
    val standardCode: String? = null,
    val standardId: String? = null,
    val limitMin: Double? = null,
    val limitMax: Double? = null,
    val margin: Double? = null,
    val reason: String,
    val caveat: String? = null
)

class StandardsEvaluator {

    fun evaluate(
        measurement: Measurement,
        point: MonitoringPoint?,
        standards: List<StandardRule>,
        lightZone: String? = point?.lightZoneCode
    ): EvaluationResult {
        if (!measurement.value.isFinite()) {
            return unable("监测数值非有限数（NaN/Infinity），暂无法评价")
        }

        return when (measurement.type) {
            PollutionType.NOISE -> evaluateNoise(measurement, point, standards)
            PollutionType.VIBRATION -> evaluateVibration(measurement, point, standards)
            PollutionType.ELECTROMAGNETIC -> evaluateEmf(measurement, standards)
            PollutionType.LIGHT -> evaluateLight(measurement, lightZone, standards)
            PollutionType.THERMAL -> evaluateThermal(measurement, standards)
        }
    }

    private fun evaluateNoise(
        m: Measurement,
        point: MonitoringPoint?,
        standards: List<StandardRule>
    ): EvaluationResult {
        if (m.unit != "dB(A)" || m.metricSubType == "SPL_RAW") {
            return unable("缺少 A 计权 dB(A) 指标或单位不匹配（当前 ${m.unit}），暂无法评价")
        }
        if (m.metricSubType.isNotEmpty() && m.metricSubType != "LAeq" && m.metricSubType != "Lmax_NIGHT_PEAK") {
            return unable("噪声评价仅支持等效连续A声级 LAeq 或夜间突发 Lmax，当前指标(${m.metricSubType})暂无法评价")
        }
        if (point == null || point.noiseZoneCode !in VALID_NOISE_ZONES) {
            return unable("缺少有效的 GB 3096—2008 声环境功能区（0/1/2/3/4a/4b），暂无法评价")
        }
        if (m.dayPeriod != DayPeriod.DAYTIME && m.dayPeriod != DayPeriod.NIGHTTIME) {
            return unable("缺少昼间/夜间时段上下文，暂无法按 GB 3096—2008 评价")
        }

        val targetSubType = if (m.isSuddenPeak && m.dayPeriod == DayPeriod.NIGHTTIME) {
            "Lmax_NIGHT_PEAK"
        } else {
            "LAeq"
        }

        val rule = standards.firstOrNull {
            it.pollutionType == PollutionType.NOISE &&
                it.zoneCode == point.noiseZoneCode &&
                it.dayPeriod == m.dayPeriod &&
                it.metricSubType == targetSubType
        } ?: return unable("未找到匹配的 GB 3096—2008 规则，暂无法评价")

        val limit = rule.limitMax ?: return unable("标准限值缺失，暂无法评价")
        val status = classifyUpperLimit(m.value, limit)
        val caveat = if (!m.calibrated) {
            "未校准传感器参考估测，仅用于教学实验（非计量检定结论）"
        } else {
            null
        }
        return EvaluationResult(
            status = status,
            standardCode = rule.standardCode,
            standardId = rule.id,
            limitMin = null,
            limitMax = limit,
            margin = limit - m.value,
            reason = "${rule.standardCode} ${point.noiseZoneCode}类 ${m.dayPeriod.labelZh}限值 ${formatNum(limit)} ${rule.unit}",
            caveat = caveat
        )
    }

    private fun evaluateVibration(
        m: Measurement,
        point: MonitoringPoint?,
        standards: List<StandardRule>
    ): EvaluationResult {
        if (m.source == DataSource.SENSOR || m.unit != "dB" || m.metricSubType !in setOf("VLZ", "VLZ10")) {
            return unable("手机加速度计原始 m/s² 数据无法直接按 GB 10070—88 评价，暂无法评价")
        }
        val zone = point?.vibZoneCode
        if (zone.isNullOrBlank()) {
            return unable("缺少 GB 10070—88 振动功能区属性，暂无法评价")
        }
        if (m.dayPeriod != DayPeriod.DAYTIME && m.dayPeriod != DayPeriod.NIGHTTIME) {
            return unable("缺少昼间/夜间时段上下文，暂无法按 GB 10070—88 评价")
        }

        val rule = standards.firstOrNull {
            it.pollutionType == PollutionType.VIBRATION &&
                it.zoneCode == zone &&
                it.dayPeriod == m.dayPeriod &&
                it.metricSubType == "VLZ"
        } ?: return unable("所选功能区与监测时段未匹配到 GB 10070—88 规则，暂无法评价")

        val limit = rule.limitMax ?: return unable("标准限值缺失，暂无法评价")
        val status = classifyUpperLimit(m.value, limit)
        return EvaluationResult(
            status = status,
            standardCode = rule.standardCode,
            standardId = rule.id,
            limitMin = null,
            limitMax = limit,
            margin = limit - m.value,
            reason = "${rule.standardCode} ${rule.applicableScene} ${m.dayPeriod.labelZh}限值 ${formatNum(limit)} dB",
            caveat = "需按 GB 10071—88 铅垂 Z 计权及 VLz10 规范实施测量"
        )
    }

    private fun evaluateEmf(
        m: Measurement,
        standards: List<StandardRule>
    ): EvaluationResult {
        if (m.source == DataSource.SENSOR) {
            return unable("手机磁力计不可用于射频或工频电磁辐射评价，暂无法评价")
        }
        if (m.value < 0.0) {
            return unable("电磁辐射物理量数值不能为负，暂无法评价")
        }
        val expectedUnit = EMF_METRIC_UNIT[m.metricSubType]
            ?: return unable("缺少明确的电磁物理量类型（EMF_E/EMF_H/EMF_B/EMF_S_EQ），暂无法评价")
        if (m.unit != expectedUnit) {
            return unable("电磁辐射指标 ${m.metricSubType} 与单位 ${m.unit} 不匹配（应为 $expectedUnit），暂无法评价")
        }
        val freqHz = m.frequencyBandHz
        if (freqHz == null || !freqHz.isFinite() || freqHz < 1.0 || freqHz > 300_000_000_000.0) {
            return unable("缺少有效的电磁辐射频率信息（1 Hz – 300 GHz），暂无法按 GB 8702—2014 评价")
        }
        if (m.metricSubType == "EMF_S_EQ" && freqHz < 100_000.0) {
            return unable("GB 8702—2014 仅在 0.1 MHz 以上频段规定等效平面波功率密度 Seq 限值，暂无法评价")
        }

        val bandResult = resolveGb8702BandLimit(freqHz, m.metricSubType)
            ?: return unable("未匹配到 GB 8702—2014 频段限值，暂无法评价")

        val (zoneCode, limit) = bandResult
        val rule = standards.firstOrNull {
            it.pollutionType == PollutionType.ELECTROMAGNETIC &&
                it.zoneCode == zoneCode &&
                it.metricSubType == m.metricSubType
        }
        val status = classifyUpperLimit(m.value, limit)
        return EvaluationResult(
            status = status,
            standardCode = rule?.standardCode ?: "GB 8702—2014",
            standardId = rule?.id,
            limitMin = null,
            limitMax = limit,
            margin = limit - m.value,
            reason = "GB 8702—2014 [$zoneCode] ${m.metricSubType} 限值 ${formatNum(limit)} ${m.unit}",
            caveat = "各电磁物理量独立评价，严禁混加；0.1 MHz–300 GHz 按连续 6 分钟均方根值评价"
        )
    }

    private fun evaluateLight(
        m: Measurement,
        zone: String?,
        standards: List<StandardRule>
    ): EvaluationResult {
        if (m.metricSubType != "ILLUMINANCE_V" || m.unit != "lx" || m.isVerticalWindowPlane != true) {
            return unable("照度不能单独决定是否存在光污染，缺少居室窗外垂直面 Ev 测量语境，暂无法按 GB/T 35626—2017 评价")
        }
        if (zone !in VALID_LIGHT_ZONES) {
            return unable("缺少有效的光环境分区（E1–E4），暂无法评价")
        }
        if (m.dayPeriod != DayPeriod.PRE_CURFEW && m.dayPeriod != DayPeriod.CURFEW) {
            return unable("缺少熄灯时段前/熄灯时段上下文，暂无法按 GB/T 35626—2017 评价")
        }
        if (m.source != DataSource.MANUAL || !m.calibrated) {
            return unable("缺少已校准的外部照度仪器读数，暂无法按 GB/T 35626—2017 评价")
        }

        val rule = standards.firstOrNull {
            it.pollutionType == PollutionType.LIGHT &&
                it.zoneCode == zone &&
                it.dayPeriod == m.dayPeriod &&
                it.metricSubType == "ILLUMINANCE_V"
        } ?: return unable("未找到匹配的 GB/T 35626—2017 规则，暂无法评价")

        val limit = rule.limitMax ?: return unable("标准限值缺失，暂无法评价")
        if (m.value < 0.0) {
            return unable("照度数值不能为负，暂无法评价")
        }
        val status = classifyUpperLimit(m.value, limit)
        return EvaluationResult(
            status = status,
            standardCode = rule.standardCode,
            standardId = rule.id,
            limitMin = null,
            limitMax = limit,
            margin = limit - m.value,
            reason = "${rule.standardCode} $zone ${m.dayPeriod.labelZh}窗外垂直面照度限值 ${formatNum(limit)} lx",
            caveat = "光污染判定还需结合照射方向、眩光（UGR/GR）与受影响对象综合评估"
        )
    }

    private fun evaluateThermal(
        m: Measurement,
        standards: List<StandardRule>
    ): EvaluationResult {
        if (m.unit != "℃") {
            return unable("热环境指标单位不匹配（当前 ${m.unit}），暂无法评价")
        }

        if (m.metricSubType == "WBGT") {
            if (m.source == DataSource.SENSOR) {
                return unable("手机传感器无法测定湿球黑球温度 WBGT，暂无法按 GBZ 2.2—2007 评价")
            }
            if (!m.calibrated) return unable("缺少已校准的专业 WBGT 仪器读数，暂无法评价")
            val gradeZone = m.season
            val rule = if (!gradeZone.isNullOrBlank()) {
                standards.firstOrNull {
                    it.pollutionType == PollutionType.THERMAL &&
                        it.metricSubType == "WBGT" &&
                        it.zoneCode == gradeZone
                }
            } else {
                null
            } ?: return unable("缺少 GBZ 2.2—2007 劳动强度与接触时间率分级（如 GRADE_I_100），暂无法评价")

            val limit = rule.limitMax ?: return unable("WBGT 限值缺失，暂无法评价")
            val status = classifyUpperLimit(m.value, limit)
            return EvaluationResult(
                status = status,
                standardCode = rule.standardCode,
                standardId = rule.id,
                limitMin = null,
                limitMax = limit,
                margin = limit - m.value,
                reason = "${rule.standardCode} ${rule.applicableScene} WBGT 限值 ${formatNum(limit)} ℃",
                caveat = "仅适用于专业 WBGT 湿球黑球温度测定"
            )
        }

        if (m.isIndoor != true) {
            return unable("室外热环境或未标明室内语境，缺少全国统一室外空气温度限值，暂无法评价")
        }
        val seasonKey = when (m.season?.uppercase()) {
            "SUMMER" -> "INDOOR_SUMMER"
            "WINTER" -> "INDOOR_WINTER"
            else -> return unable("缺少室内季节工况（SUMMER/WINTER），暂无法按 GB/T 18883—2022 评价")
        }
        if (m.metricSubType.isNotEmpty() && m.metricSubType != "AMBIENT_TEMP_INDOOR" && m.metricSubType != "AMBIENT_TEMP") {
            return unable("热环境指标 ${m.metricSubType} 不适用于 GB/T 18883—2022 室内温度评价，暂无法评价")
        }

        val rule = standards.firstOrNull {
            it.pollutionType == PollutionType.THERMAL &&
                it.zoneCode == seasonKey &&
                it.metricSubType == "AMBIENT_TEMP_INDOOR"
        } ?: return unable("未找到匹配的 GB/T 18883—2022 规则，暂无法评价")

        val minLimit = rule.limitMin ?: return unable("温度下限缺失，暂无法评价")
        val maxLimit = rule.limitMax ?: return unable("温度上限缺失，暂无法评价")
        val status = classifyRange(m.value, minLimit, maxLimit)
        val margin = minOf(m.value - minLimit, maxLimit - m.value)
        return EvaluationResult(
            status = status,
            standardCode = rule.standardCode,
            standardId = rule.id,
            limitMin = minLimit,
            limitMax = maxLimit,
            margin = margin,
            reason = "${rule.standardCode} ${rule.applicableScene} 温度范围 ${formatNum(minLimit)}–${formatNum(maxLimit)} ℃",
            caveat = "室内热舒适同时取决于相对湿度与风速；严禁以手机电池或 CPU 温度替代环境空气温度"
        )
    }

    private fun resolveGb8702BandLimit(freqHz: Double, metricSubType: String): Pair<String, Double>? {
        return when {
            freqHz < 8.0 -> "1Hz-8Hz" to when (metricSubType) {
                "EMF_E" -> 8000.0
                "EMF_H" -> 32000.0 / (freqHz * freqHz)
                "EMF_B" -> 40000.0 / (freqHz * freqHz)
                else -> return null
            }
            freqHz < 25.0 -> "8Hz-25Hz" to when (metricSubType) {
                "EMF_E" -> 8000.0
                "EMF_H" -> 4000.0 / freqHz
                "EMF_B" -> 5000.0 / freqHz
                else -> return null
            }
            freqHz < 1200.0 -> {
                val fKhz = freqHz / 1000.0
                "0.025kHz-1.2kHz" to when (metricSubType) {
                    "EMF_E" -> 200.0 / fKhz
                    "EMF_H" -> 4.0 / fKhz
                    "EMF_B" -> 5.0 / fKhz
                    else -> return null
                }
            }
            freqHz < 2900.0 -> {
                val fKhz = freqHz / 1000.0
                "1.2kHz-2.9kHz" to when (metricSubType) {
                    "EMF_E" -> 200.0 / fKhz
                    "EMF_H" -> 3.3
                    "EMF_B" -> 4.1
                    else -> return null
                }
            }
            freqHz < 57_000.0 -> {
                val fKhz = freqHz / 1000.0
                "2.9kHz-57kHz" to when (metricSubType) {
                    "EMF_E" -> 70.0
                    "EMF_H" -> 10.0 / fKhz
                    "EMF_B" -> 12.0 / fKhz
                    else -> return null
                }
            }
            freqHz < 100_000.0 -> {
                val fKhz = freqHz / 1000.0
                "57kHz-100kHz" to when (metricSubType) {
                    "EMF_E" -> 4000.0 / fKhz
                    "EMF_H" -> 10.0 / fKhz
                    "EMF_B" -> 12.0 / fKhz
                    else -> return null
                }
            }
            freqHz < 3_000_000.0 -> "0.1MHz-3MHz" to when (metricSubType) {
                "EMF_E" -> 40.0
                "EMF_H" -> 0.1
                "EMF_B" -> 0.12
                "EMF_S_EQ" -> 4.0
                else -> return null
            }
            freqHz < 30_000_000.0 -> {
                val fMhz = freqHz / 1_000_000.0
                "3MHz-30MHz" to when (metricSubType) {
                    "EMF_E" -> 67.0 / sqrt(fMhz)
                    "EMF_H" -> 0.17 / sqrt(fMhz)
                    "EMF_B" -> 0.21 / sqrt(fMhz)
                    "EMF_S_EQ" -> 12.0 / fMhz
                    else -> return null
                }
            }
            freqHz < 3_000_000_000.0 -> "30MHz-3000MHz" to when (metricSubType) {
                "EMF_E" -> 12.0
                "EMF_H" -> 0.032
                "EMF_B" -> 0.04
                "EMF_S_EQ" -> 0.4
                else -> return null
            }
            freqHz < 15_000_000_000.0 -> {
                val fMhz = freqHz / 1_000_000.0
                "3000MHz-15000MHz" to when (metricSubType) {
                    "EMF_E" -> 0.22 * sqrt(fMhz)
                    "EMF_H" -> 0.00059 * sqrt(fMhz)
                    "EMF_B" -> 0.00074 * sqrt(fMhz)
                    "EMF_S_EQ" -> fMhz / 7500.0
                    else -> return null
                }
            }
            else -> "15GHz-300GHz" to when (metricSubType) {
                "EMF_E" -> 27.0
                "EMF_H" -> 0.073
                "EMF_B" -> 0.092
                "EMF_S_EQ" -> 2.0
                else -> return null
            }
        }
    }

    private fun classifyUpperLimit(value: Double, limit: Double): EvaluationStatus {
        if (limit == 0.0) {
            return if (value > 0.0) EvaluationStatus.EXCEEDED else EvaluationStatus.COMPLIANT
        }
        return when {
            value > limit -> EvaluationStatus.EXCEEDED
            value >= 0.85 * limit -> EvaluationStatus.WARNING
            else -> EvaluationStatus.COMPLIANT
        }
    }

    private fun classifyRange(value: Double, minLimit: Double, maxLimit: Double): EvaluationStatus {
        return when {
            value < minLimit || value > maxLimit -> EvaluationStatus.EXCEEDED
            value < minLimit + 1.0 || value > maxLimit - 1.0 -> EvaluationStatus.WARNING
            else -> EvaluationStatus.COMPLIANT
        }
    }

    private fun unable(reason: String): EvaluationResult = EvaluationResult(
        status = EvaluationStatus.UNABLE_TO_EVALUATE,
        reason = reason
    )

    private fun formatNum(value: Double): String {
        return if (value == value.toLong().toDouble()) {
            value.toLong().toString()
        } else {
            String.format(java.util.Locale.US, "%.3f", value).trimEnd('0').trimEnd('.')
        }
    }

    companion object {
        private val VALID_NOISE_ZONES = setOf("0", "1", "2", "3", "4a", "4b")
        private val VALID_LIGHT_ZONES = setOf("E1", "E2", "E3", "E4")
        private val EMF_METRIC_UNIT = mapOf(
            "EMF_E" to "V/m",
            "EMF_H" to "A/m",
            "EMF_B" to "μT",
            "EMF_S_EQ" to "W/m²"
        )
    }
}
