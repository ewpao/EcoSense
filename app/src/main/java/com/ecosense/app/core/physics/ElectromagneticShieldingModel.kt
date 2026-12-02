package com.ecosense.app.core.physics

import com.ecosense.app.core.physics.MathGuards.requireFinite
import com.ecosense.app.core.physics.MathGuards.requireNonNegative
import com.ecosense.app.core.physics.MathGuards.requirePositive
import kotlin.math.PI
import kotlin.math.pow

internal object ElectromagneticShieldingModel {
    data class PowerDensity(val beforeWPerM2: Double, val afterWPerM2: Double)

    data class Transmitter(val powerW: Double, val gainDbi: Double, val shieldingDb: Double) {
        init {
            requireNonNegative(powerW, "powerW")
            requireFinite(gainDbi, "gainDbi")
            requireNonNegative(shieldingDb, "shieldingDb")
        }

        val gain = requirePositive(10.0.pow(gainDbi / 10), "linearGain")
        val transmission = 10.0.pow(-shieldingDb / 10)

        fun evaluateAt(distanceM: Double): PowerDensity {
            requirePositive(distanceM, "distanceM")
            val before = requireFinite(powerW * gain / (4 * PI) / distanceM / distanceM, "powerDensityWPerM2")
            return PowerDensity(before, before * transmission)
        }
    }
}
