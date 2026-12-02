package com.ecosense.app.core.physics

import com.ecosense.app.core.physics.MathGuards.requireFinite
import com.ecosense.app.core.physics.MathGuards.requireNonNegative
import com.ecosense.app.core.physics.MathGuards.requirePositive
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

internal object VibrationIsolationModel {
    const val RIGID_SUPPORT_RATIO = 1.0

    data class Support(val massKg: Double, val stiffnessNPerM: Double, val dampingNsPerM: Double) {
        init {
            requirePositive(massKg, "massKg")
            requirePositive(stiffnessNPerM, "stiffnessNPerM")
            requireNonNegative(dampingNsPerM, "dampingNsPerM")
        }

        private val naturalAngularFrequency = requirePositive(sqrt(stiffnessNPerM / massKg), "naturalAngularFrequency")
        val naturalFrequencyHz = naturalAngularFrequency / (2 * PI)
        val dampingRatio = requireNonNegative(dampingNsPerM / massKg / naturalAngularFrequency / 2, "dampingRatio")

        /** Null represents undamped resonance, which has no finite steady-state solution. */
        fun transmittedForceRatio(frequencyHz: Double): Double? {
            requireNonNegative(frequencyHz, "frequencyHz")
            val ratio = requireNonNegative(frequencyHz / naturalFrequencyHz, "frequencyRatio")
            if (dampingNsPerM == 0.0 && abs(ratio - 1.0) <= 1e-12) return null
            val dampingTerm = requireFinite(2 * dampingRatio * ratio, "dampingTerm")
            val stiffnessTerm = requireFinite((1 - ratio) * (1 + ratio), "stiffnessTerm")
            return requireFinite(hypot(1.0, dampingTerm) / hypot(stiffnessTerm, dampingTerm), "forceTransmissibility")
        }
    }
}
