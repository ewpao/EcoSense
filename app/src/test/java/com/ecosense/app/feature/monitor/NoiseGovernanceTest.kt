package com.ecosense.app.feature.monitor

import com.ecosense.app.core.physics.NoiseControlModel.NoiseControlParams
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class NoiseGovernanceTest {
    @Test
    fun measuredBaselineIsAnchoredAtOriginalReceiver() {
        val parameters = NoiseControlParams(l0Db = 66.0, r0Meters = 5.0, rMeters = 10.0,
            barrierOn = true, insertionLossDb = 8.0)
        val sameReceiver = estimateNoiseFromRecord(parameters, useDistance = false)
        assertThat(sameReceiver.lpBeforeDb).isEqualTo(66.0)
        assertThat(sameReceiver.lpAfterDb).isEqualTo(58.0)
        assertThat(sameReceiver.curve).isEmpty()
        val moved = estimateNoiseFromRecord(parameters, useDistance = true)
        assertThat(moved.lpBeforeDb).isEqualTo(66.0)
        assertThat(moved.lpAfterDb).isWithin(0.001).of(51.9794)
        assertThat(moved.reductionDb).isWithin(0.001).of(14.0206)
        assertThat(moved.curve.single { it.distanceM == 10.0 }.lpAfterDb).isEqualTo(moved.lpAfterDb)
    }
}
