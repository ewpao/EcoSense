package com.ecosense.app.core.physics

import kotlin.math.log10

object MathGuards {

    fun requireFinite(value: Double, name: String): Double {
        if (!value.isFinite()) {
            throw IllegalArgumentException("$name must be finite, got $value")
        }
        return value
    }

    fun requirePositive(value: Double, name: String): Double {
        requireFinite(value, name)
        if (value <= 0.0) {
            throw IllegalArgumentException("$name must be positive (> 0), got $value")
        }
        return value
    }

    fun requireNonNegative(value: Double, name: String): Double {
        requireFinite(value, name)
        if (value < 0.0) {
            throw IllegalArgumentException("$name must be non-negative (>= 0), got $value")
        }
        return value
    }

    fun requireInRange(value: Double, min: Double, max: Double, name: String): Double {
        requireFinite(value, name)
        requireFinite(min, "min")
        requireFinite(max, "max")
        if (value < min || value > max) {
            throw IllegalArgumentException("$name must be in [$min, $max], got $value")
        }
        return value
    }

    fun safeLog10(value: Double, minClamp: Double? = null, name: String = "value"): Double {
        val effective = if (minClamp != null) {
            requireFinite(value, name)
            requirePositive(minClamp, "minClamp")
            maxOf(value, minClamp)
        } else {
            requirePositive(value, name)
        }
        val result = log10(effective)
        return requireFinite(result, "log10($name)")
    }

    fun safeDivide(numerator: Double, denominator: Double, name: String = "denominator"): Double {
        requireFinite(numerator, "numerator")
        requireFinite(denominator, name)
        if (denominator == 0.0) {
            throw IllegalArgumentException("$name must not be zero")
        }
        val result = numerator / denominator
        return requireFinite(result, "division result")
    }
}
