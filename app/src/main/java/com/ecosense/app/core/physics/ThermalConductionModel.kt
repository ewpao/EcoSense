package com.ecosense.app.core.physics

import com.ecosense.app.core.physics.MathGuards.requireFinite
import com.ecosense.app.core.physics.MathGuards.requirePositive

internal object ThermalConductionModel {
    data class Slab(val conductivityWPerMK: Double, val areaM2: Double, val faceAToBTemperatureDifferenceK: Double) {
        init {
            requirePositive(conductivityWPerMK, "conductivityWPerMK")
            requirePositive(areaM2, "areaM2")
            requireFinite(faceAToBTemperatureDifferenceK, "faceAToBTemperatureDifferenceK")
        }

        /** Positive values denote heat flow from face A to face B. */
        fun heatRateW(thicknessM: Double): Double {
            requirePositive(thicknessM, "thicknessM")
            if (faceAToBTemperatureDifferenceK == 0.0) return 0.0
            return requireFinite(
                conductivityWPerMK * areaM2 * faceAToBTemperatureDifferenceK / thicknessM,
                "heatRateW"
            )
        }
    }
}
