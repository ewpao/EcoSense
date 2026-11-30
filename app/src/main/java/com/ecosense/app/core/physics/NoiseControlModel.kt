package com.ecosense.app.core.physics

object NoiseControlModel {

    const val MIN_L0_DB = 60.0
    const val MAX_L0_DB = 110.0
    const val DEFAULT_R0_M = 1.0
    const val MIN_R_M = 2.0
    const val MAX_R_M = 50.0
    const val MIN_IL_DB = 0.0
    const val MAX_IL_DB = 20.0

    const val DEFAULT_ASSUMPTIONS_NOTE =
        "假设条件：理想自由声场点声源几何发散（Lp = L0 - 20·lg(r/r0) - IL）与给定假设插入损失，不含声波绕射、地面/墙体反射、复杂建筑声学及环境背景噪声叠加。"

    data class NoiseControlParams(
        val l0Db: Double = 85.0,
        val r0Meters: Double = DEFAULT_R0_M,
        val rMeters: Double = 10.0,
        val barrierOn: Boolean = false,
        val insertionLossDb: Double = 10.0
    )

    data class NoiseCurvePoint(
        val distanceM: Double,
        val lpBeforeDb: Double,
        val lpAfterDb: Double
    )

    data class NoiseControlResult(
        val lpBeforeDb: Double,
        val lpAfterDb: Double,
        val reductionDb: Double,
        val deltaDb: Double,
        val attenuationDb: Double,
        val curve: List<NoiseCurvePoint>,
        val assumptionsNote: String
    )

    fun evaluate(params: NoiseControlParams): NoiseControlResult = evaluate(
        l0Db = params.l0Db,
        r0Meters = params.r0Meters,
        rMeters = params.rMeters,
        barrierOn = params.barrierOn,
        insertionLossDb = params.insertionLossDb
    )

    fun evaluate(
        l0Db: Double,
        r0Meters: Double = DEFAULT_R0_M,
        rMeters: Double,
        barrierOn: Boolean,
        insertionLossDb: Double,
        curveDistancesM: List<Double> = (2..50 step 2).map { it.toDouble() }
    ): NoiseControlResult {
        MathGuards.requireFinite(l0Db, "l0Db")
        MathGuards.requirePositive(r0Meters, "r0Meters")
        MathGuards.requirePositive(rMeters, "rMeters")
        MathGuards.requireNonNegative(insertionLossDb, "insertionLossDb")
        for (i in curveDistancesM.indices) {
            MathGuards.requirePositive(curveDistancesM[i], "curveDistancesM[$i]")
        }

        val attenuationDb = 20.0 * MathGuards.safeLog10(
            MathGuards.safeDivide(rMeters, r0Meters, "r0Meters"),
            name = "r/r0"
        )
        val lpBeforeDb = MathGuards.requireFinite(l0Db - attenuationDb, "lpBeforeDb")
        val effectiveIl = if (barrierOn) insertionLossDb else 0.0
        val lpAfterDb = MathGuards.requireFinite(lpBeforeDb - effectiveIl, "lpAfterDb")
        val reductionDb = MathGuards.requireFinite(lpBeforeDb - lpAfterDb, "reductionDb")
        val deltaDb = MathGuards.requireFinite(lpAfterDb - lpBeforeDb, "deltaDb")

        val curve = curveDistancesM.map { d ->
            val att = 20.0 * MathGuards.safeLog10(
                MathGuards.safeDivide(d, r0Meters, "r0Meters"),
                name = "curveDistance/r0"
            )
            val before = MathGuards.requireFinite(l0Db - att, "curve.lpBeforeDb")
            val after = MathGuards.requireFinite(before - effectiveIl, "curve.lpAfterDb")
            NoiseCurvePoint(
                distanceM = d,
                lpBeforeDb = before,
                lpAfterDb = after
            )
        }

        return NoiseControlResult(
            lpBeforeDb = lpBeforeDb,
            lpAfterDb = lpAfterDb,
            reductionDb = reductionDb,
            deltaDb = deltaDb,
            attenuationDb = attenuationDb,
            curve = curve,
            assumptionsNote = DEFAULT_ASSUMPTIONS_NOTE
        )
    }
}
