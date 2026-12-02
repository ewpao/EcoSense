package com.ecosense.app.core.physics

import com.ecosense.app.core.physics.MathGuards.requireFinite
import com.ecosense.app.core.physics.MathGuards.requireInRange
import com.ecosense.app.core.physics.MathGuards.requireNonNegative
import com.ecosense.app.core.physics.MathGuards.requirePositive
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow

internal object LightShieldingModel {
    data class Beam(
        val intensityCd: Double,
        val heightM: Double,
        val tiltDegrees: Double,
        val fullBeamDegrees: Double,
        val cutoffDegrees: Double,
        val shieldTransmission: Double
    ) {
        init {
            requireNonNegative(intensityCd, "intensityCd")
            requirePositive(heightM, "heightM")
            requireInRange(tiltDegrees, -90.0, 90.0, "tiltDegrees")
            require(fullBeamDegrees.isFinite() && fullBeamDegrees > 0.0 && fullBeamDegrees < 180.0)
            requireInRange(cutoffDegrees, 0.0, 90.0, "cutoffDegrees")
            requireInRange(shieldTransmission, 0.0, 1.0, "shieldTransmission")
        }

        // The intensity at half of the specified full beam angle is half of the on-axis intensity.
        internal val cosineExponent = requirePositive(ln(0.5) / ln(cos(fullBeamDegrees * PI / 360.0)), "cosineExponent")
    }

    data class Illuminance(val beforeLx: Double, val afterLx: Double)

    fun horizontalIlluminance(beam: Beam, offsetM: Double): Illuminance {
        requireFinite(offsetM, "offsetM")
        val rayAngle = atan2(offsetM, beam.heightM)
        val offAxis = abs(rayAngle - beam.tiltDegrees * PI / 180.0)
        val intensity = if (offAxis < PI / 2) beam.intensityCd * cos(offAxis).pow(beam.cosineExponent) else 0.0
        val before = pointIlluminance(intensity, hypot(offsetM, beam.heightM), cos(rayAngle))
        val after = if (abs(rayAngle) > beam.cutoffDegrees * PI / 180.0) before * beam.shieldTransmission else before
        return Illuminance(before, after)
    }

    fun pointIlluminance(intensityCd: Double, distanceM: Double, incidenceCosine: Double): Double {
        requireNonNegative(intensityCd, "intensityCd")
        requirePositive(distanceM, "distanceM")
        requireInRange(incidenceCosine, 0.0, 1.0, "incidenceCosine")
        if (intensityCd == 0.0 || incidenceCosine == 0.0) return 0.0
        return requireFinite(intensityCd * incidenceCosine / distanceM / distanceM, "illuminanceLx")
    }
}
