package com.ecosense.app.core.data

import com.ecosense.app.core.data.repository.StandardsEvaluator
import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.DayPeriod
import com.ecosense.app.core.model.EvaluationStatus
import com.ecosense.app.core.model.Measurement
import com.ecosense.app.core.model.MonitoringPoint
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.core.model.StandardRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StandardsEvaluatorTest {

    private val evaluator = StandardsEvaluator()

    private val testStandards: List<StandardRule> = listOf(
        noiseRule("0", DayPeriod.DAYTIME, "LAeq", 50.0),
        noiseRule("0", DayPeriod.NIGHTTIME, "LAeq", 40.0),
        noiseRule("0", DayPeriod.NIGHTTIME, "Lmax_NIGHT_PEAK", 55.0),
        noiseRule("1", DayPeriod.DAYTIME, "LAeq", 55.0),
        noiseRule("1", DayPeriod.NIGHTTIME, "LAeq", 45.0),
        noiseRule("1", DayPeriod.NIGHTTIME, "Lmax_NIGHT_PEAK", 60.0),
        noiseRule("2", DayPeriod.DAYTIME, "LAeq", 60.0),
        noiseRule("2", DayPeriod.NIGHTTIME, "LAeq", 50.0),
        noiseRule("3", DayPeriod.DAYTIME, "LAeq", 65.0),
        noiseRule("3", DayPeriod.NIGHTTIME, "LAeq", 55.0),
        noiseRule("4a", DayPeriod.DAYTIME, "LAeq", 70.0),
        noiseRule("4a", DayPeriod.NIGHTTIME, "LAeq", 55.0),
        noiseRule("4b", DayPeriod.DAYTIME, "LAeq", 70.0),
        noiseRule("4b", DayPeriod.NIGHTTIME, "LAeq", 60.0),
        StandardRule(
            id = "GB10070-88_RESEDU_DAY",
            standardName = "城市区域环境振动标准",
            standardCode = "GB 10070—88",
            standardVersion = "1988",
            sourceAuthority = "国家环境保护局",
            pollutionType = PollutionType.VIBRATION,
            applicableScene = "居民、文教区",
            zoneCode = "RESIDENTIAL_EDU",
            metricName = "铅垂向Z振级",
            metricSubType = "VLZ",
            unit = "dB",
            limitMax = 70.0,
            dayPeriod = DayPeriod.DAYTIME,
            conditions = "GB 10071—88"
        ),
        StandardRule(
            id = "GB8702-2014_B3_E",
            standardName = "电磁环境控制限值",
            standardCode = "GB 8702—2014",
            standardVersion = "2014",
            sourceAuthority = "环境保护部",
            pollutionType = PollutionType.ELECTROMAGNETIC,
            applicableScene = "0.025 kHz - 1.2 kHz",
            zoneCode = "0.025kHz-1.2kHz",
            metricName = "电场强度 E",
            metricSubType = "EMF_E",
            unit = "V/m",
            limitMax = 4000.0,
            limitFormula = "200/f",
            dayPeriod = DayPeriod.UNSPECIFIED,
            conditions = "50 Hz"
        ),
        StandardRule(
            id = "GBT35626-2017_E3_PRE",
            standardName = "室外照明干扰光限制规范",
            standardCode = "GB/T 35626—2017",
            standardVersion = "2017",
            sourceAuthority = "国家标准委",
            pollutionType = PollutionType.LIGHT,
            applicableScene = "E3 中等亮度环境区",
            zoneCode = "E3",
            metricName = "居室窗外垂直面照度 Ev",
            metricSubType = "ILLUMINANCE_V",
            unit = "lx",
            limitMax = 10.0,
            dayPeriod = DayPeriod.PRE_CURFEW,
            conditions = "Ev"
        ),
        StandardRule(
            id = "GBT18883-2022_SUMMER",
            standardName = "室内空气质量标准",
            standardCode = "GB/T 18883—2022",
            standardVersion = "2022",
            sourceAuthority = "国家卫健委",
            pollutionType = PollutionType.THERMAL,
            applicableScene = "室内夏季空调工况",
            zoneCode = "INDOOR_SUMMER",
            metricName = "室内空气温度",
            metricSubType = "AMBIENT_TEMP_INDOOR",
            unit = "℃",
            limitMin = 22.0,
            limitMax = 28.0,
            dayPeriod = DayPeriod.UNSPECIFIED,
            conditions = "室内夏季"
        ),
        StandardRule(
            id = "GBZ2.2-2007_I_100",
            standardName = "工作场所有害因素职业接触限值 第2部分：物理因素",
            standardCode = "GBZ 2.2—2007",
            standardVersion = "2007",
            sourceAuthority = "卫生部",
            pollutionType = PollutionType.THERMAL,
            applicableScene = "体力劳动强度 I 级 · 接触时间率 100%",
            zoneCode = "GRADE_I_100",
            metricName = "湿球黑球温度 WBGT",
            metricSubType = "WBGT",
            unit = "℃",
            limitMax = 30.0,
            dayPeriod = DayPeriod.UNSPECIFIED,
            conditions = "职业接触 WBGT"
        )
    )

    private fun testPoint(noiseZone: String = "1") = MonitoringPoint(
        id = "p1",
        name = "测试点",
        zoneCategory = "教学楼",
        noiseZoneCode = noiseZone,
        lightZoneCode = "E3",
        vibZoneCode = "RESIDENTIAL_EDU",
        mapX = 0.5,
        mapY = 0.5,
        createdAt = 0L
    )

    private fun noiseRule(zone: String, period: DayPeriod, subType: String, limit: Double) = StandardRule(
        id = "GB3096_${zone}_${period.name}_$subType",
        standardName = "声环境质量标准",
        standardCode = "GB 3096—2008",
        standardVersion = "2008",
        sourceAuthority = "生态环境部",
        pollutionType = PollutionType.NOISE,
        applicableScene = "${zone}类区",
        zoneCode = zone,
        metricName = "LAeq",
        metricSubType = subType,
        unit = "dB(A)",
        limitMax = limit,
        dayPeriod = period,
        conditions = "GB 3096"
    )

    @Test
    fun gb3096_allZones_dayAndNight_compliantWarningExceededAndSuddenPeak() {
        val compliant = evaluator.evaluate(
            Measurement("m1", PollutionType.NOISE, 42.0, "dB(A)", 1L, DataSource.SENSOR, true, "p1", metricSubType = "LAeq", dayPeriod = DayPeriod.DAYTIME),
            testPoint("1"),
            testStandards
        )
        assertEquals(EvaluationStatus.COMPLIANT, compliant.status)
        assertEquals(55.0, compliant.limitMax!!, 1e-6)

        val warning = evaluator.evaluate(
            Measurement("m2", PollutionType.NOISE, 47.0, "dB(A)", 1L, DataSource.SENSOR, true, "p1", metricSubType = "LAeq", dayPeriod = DayPeriod.DAYTIME),
            testPoint("1"),
            testStandards
        )
        assertEquals(EvaluationStatus.WARNING, warning.status)

        val exceeded = evaluator.evaluate(
            Measurement("m3", PollutionType.NOISE, 58.0, "dB(A)", 1L, DataSource.SENSOR, true, "p1", metricSubType = "LAeq", dayPeriod = DayPeriod.NIGHTTIME),
            testPoint("4a"),
            testStandards
        )
        assertEquals(EvaluationStatus.EXCEEDED, exceeded.status)

        val suddenNightWarning = evaluator.evaluate(
            Measurement("m4", PollutionType.NOISE, 59.0, "dB(A)", 1L, DataSource.SENSOR, true, "p1", metricSubType = "Lmax_NIGHT_PEAK", dayPeriod = DayPeriod.NIGHTTIME, isSuddenPeak = true),
            testPoint("1"),
            testStandards
        )
        assertEquals(EvaluationStatus.WARNING, suddenNightWarning.status)
    }

    @Test
    fun gb3096_nightSuddenPeak_60LimitBoundary() {
        val withinPeak = evaluator.evaluate(
            Measurement("m4", PollutionType.NOISE, 50.0, "dB(A)", 1L, DataSource.SENSOR, true, "p1", metricSubType = "Lmax_NIGHT_PEAK", dayPeriod = DayPeriod.NIGHTTIME, isSuddenPeak = true),
            testPoint("1"),
            testStandards
        )
        assertEquals(EvaluationStatus.COMPLIANT, withinPeak.status)
        assertEquals(60.0, withinPeak.limitMax!!, 1e-6)

        val overPeak = evaluator.evaluate(
            Measurement("m5", PollutionType.NOISE, 61.0, "dB(A)", 1L, DataSource.SENSOR, true, "p1", metricSubType = "Lmax_NIGHT_PEAK", dayPeriod = DayPeriod.NIGHTTIME, isSuddenPeak = true),
            testPoint("1"),
            testStandards
        )
        assertEquals(EvaluationStatus.EXCEEDED, overPeak.status)
    }

    @Test
    fun uncalibratedNoise_keepsReferenceCaveat_andSplRawUnableToEvaluate() {
        val uncal = evaluator.evaluate(
            Measurement("m1", PollutionType.NOISE, 46.0, "dB(A)", 1L, DataSource.SENSOR, false, "p1", metricSubType = "LAeq", dayPeriod = DayPeriod.DAYTIME),
            testPoint("1"),
            testStandards
        )
        assertEquals(EvaluationStatus.COMPLIANT, uncal.status)
        assertNotNull(uncal.caveat)
        assertTrue(uncal.caveat!!.contains("未校准"))

        val rawSpl = evaluator.evaluate(
            Measurement("m2", PollutionType.NOISE, 50.0, "dB", 1L, DataSource.SENSOR, false, "p1", metricSubType = "SPL_RAW", dayPeriod = DayPeriod.DAYTIME),
            testPoint("1"),
            testStandards
        )
        assertEquals(EvaluationStatus.UNABLE_TO_EVALUATE, rawSpl.status)
        assertEquals("暂无法评价", rawSpl.status.labelZh)
    }

    @Test
    fun vibration_rawSensorMps2_unableToEvaluate_manualVlzEvaluatesGb10070() {
        val rawSensor = evaluator.evaluate(
            Measurement("v1", PollutionType.VIBRATION, 0.05, "m/s²", 1L, DataSource.SENSOR, false, "p1", metricSubType = "ACCEL_RMS", dayPeriod = DayPeriod.DAYTIME),
            testPoint(),
            testStandards
        )
        assertEquals(EvaluationStatus.UNABLE_TO_EVALUATE, rawSensor.status)

        val legacyZone = "课程内部采样点"
        val unknownZone = evaluator.evaluate(
            Measurement("v2", PollutionType.VIBRATION, 68.0, "dB", 1L, DataSource.MANUAL, true, "p1", metricSubType = "VLZ", dayPeriod = DayPeriod.DAYTIME),
            testPoint().copy(vibZoneCode = legacyZone),
            testStandards
        )
        assertEquals(EvaluationStatus.UNABLE_TO_EVALUATE, unknownZone.status)
        assertTrue("评价说明不能包含历史地点原文", legacyZone !in unknownZone.reason)

        val manualVlz = evaluator.evaluate(
            Measurement("v2", PollutionType.VIBRATION, 68.0, "dB", 1L, DataSource.MANUAL, true, "p1", metricSubType = "VLZ", dayPeriod = DayPeriod.DAYTIME),
            testPoint(),
            testStandards
        )
        assertEquals(EvaluationStatus.WARNING, manualVlz.status)
        assertEquals("GB 10070—88", manualVlz.standardCode)
    }

    @Test
    fun electromagnetic_sensorBlocked_manual50HzEvaluates4000Vm_missingBandUnable() {
        val sensorMag = evaluator.evaluate(
            Measurement("e1", PollutionType.ELECTROMAGNETIC, 45.0, "μT", 1L, DataSource.SENSOR, false, "p1", metricSubType = "EMF_B", frequencyBandHz = 50.0),
            testPoint(),
            testStandards
        )
        assertEquals(EvaluationStatus.UNABLE_TO_EVALUATE, sensorMag.status)

        val manual50HzOk = evaluator.evaluate(
            Measurement("e2", PollutionType.ELECTROMAGNETIC, 300.0, "V/m", 1L, DataSource.MANUAL, true, "p1", metricSubType = "EMF_E", frequencyBandHz = 50.0),
            testPoint(),
            testStandards
        )
        assertEquals(EvaluationStatus.COMPLIANT, manual50HzOk.status)
        assertEquals(4000.0, manual50HzOk.limitMax!!, 1e-6)

        val missingBand = evaluator.evaluate(
            Measurement("e3", PollutionType.ELECTROMAGNETIC, 50.0, "V/m", 1L, DataSource.MANUAL, true, "p1", metricSubType = "EMF_E", frequencyBandHz = null),
            testPoint(),
            testStandards
        )
        assertEquals(EvaluationStatus.UNABLE_TO_EVALUATE, missingBand.status)
    }

    @Test
    fun light_horizontalUnable_verticalE3PreCurfewEvaluatesGbT35626() {
        val horizontal = evaluator.evaluate(
            Measurement("l1", PollutionType.LIGHT, 15.0, "lx", 1L, DataSource.SENSOR, true, "p1", metricSubType = "ILLUMINANCE_H", dayPeriod = DayPeriod.PRE_CURFEW, isVerticalWindowPlane = false),
            testPoint(),
            testStandards
        )
        assertEquals(EvaluationStatus.UNABLE_TO_EVALUATE, horizontal.status)

        val vertical = evaluator.evaluate(
            Measurement("l2", PollutionType.LIGHT, 8.0, "lx", 1L, DataSource.MANUAL, true, "p1", metricSubType = "ILLUMINANCE_V", dayPeriod = DayPeriod.PRE_CURFEW, isVerticalWindowPlane = true),
            testPoint(),
            testStandards
        )
        assertEquals(EvaluationStatus.COMPLIANT, vertical.status)
        assertEquals("GB/T 35626—2017", vertical.standardCode)
    }

    @Test
    fun thermal_outdoorUnable_indoorSummerEvaluatesGbT18883() {
        val outdoor = evaluator.evaluate(
            Measurement("t1", PollutionType.THERMAL, 31.0, "℃", 1L, DataSource.MANUAL, true, "p1", metricSubType = "AMBIENT_TEMP", isIndoor = false, season = "SUMMER"),
            testPoint(),
            testStandards
        )
        assertEquals(EvaluationStatus.UNABLE_TO_EVALUATE, outdoor.status)

        val indoorSummer = evaluator.evaluate(
            Measurement("t2", PollutionType.THERMAL, 25.0, "℃", 1L, DataSource.MANUAL, true, "p1", metricSubType = "AMBIENT_TEMP_INDOOR", isIndoor = true, season = "SUMMER"),
            testPoint(),
            testStandards
        )
        assertEquals(EvaluationStatus.COMPLIANT, indoorSummer.status)
        assertEquals("GB/T 18883—2022", indoorSummer.standardCode)
    }

    @Test
    fun electromagnetic_negativeValue_unableToEvaluate() {
        val negativeEmf = evaluator.evaluate(
            Measurement("e_neg", PollutionType.ELECTROMAGNETIC, -5.0, "V/m", 1L, DataSource.MANUAL, true, "p1", metricSubType = "EMF_E", frequencyBandHz = 50.0),
            testPoint(),
            testStandards
        )
        assertEquals(EvaluationStatus.UNABLE_TO_EVALUATE, negativeEmf.status)
        assertEquals("暂无法评价", negativeEmf.status.labelZh)
        assertTrue(negativeEmf.reason.contains("不能为负"))
    }

    @Test
    fun thermal_sensorWbgt_unableToEvaluate_manualWbgtEvaluatesGbz2_2() {
        val sensorWbgt = evaluator.evaluate(
            Measurement("t_wbgt_sensor", PollutionType.THERMAL, 29.0, "℃", 1L, DataSource.SENSOR, true, "p1", metricSubType = "WBGT", season = "GRADE_I_100"),
            testPoint(),
            testStandards
        )
        assertEquals(EvaluationStatus.UNABLE_TO_EVALUATE, sensorWbgt.status)
        assertEquals("暂无法评价", sensorWbgt.status.labelZh)
        assertTrue(sensorWbgt.reason.contains("WBGT"))

        val manualWbgt = evaluator.evaluate(
            Measurement("t_wbgt_manual", PollutionType.THERMAL, 29.0, "℃", 1L, DataSource.MANUAL, true, "p1", metricSubType = "WBGT", season = "GRADE_I_100"),
            testPoint(),
            testStandards
        )
        assertEquals(EvaluationStatus.WARNING, manualWbgt.status)
        assertEquals("GBZ 2.2—2007", manualWbgt.standardCode)
    }

    @Test
    fun noise_unsupportedMetricSubType_unableToEvaluate() {
        val unsupportedNoise = evaluator.evaluate(
            Measurement("n_bad_sub", PollutionType.NOISE, 45.0, "dB(A)", 1L, DataSource.MANUAL, true, "p1", metricSubType = "L90", dayPeriod = DayPeriod.DAYTIME),
            testPoint("1"),
            testStandards
        )
        assertEquals(EvaluationStatus.UNABLE_TO_EVALUATE, unsupportedNoise.status)
        assertEquals("暂无法评价", unsupportedNoise.status.labelZh)
        assertTrue(unsupportedNoise.reason.contains("L90"))
    }
}
