package com.ecosense.app.feature.monitor

import com.ecosense.app.core.physics.ElectromagneticShieldingModel
import com.ecosense.app.core.physics.LightShieldingModel
import com.ecosense.app.core.physics.ThermalConductionModel
import com.ecosense.app.core.physics.VibrationIsolationModel
import com.ecosense.app.feature.advisor.experimentFacts
import com.ecosense.app.feature.advisor.summaryForAi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TeachingSimulationTest {
    @Test
    fun pointIlluminanceUsesIncidenceAndInverseSquare() {
        val near = LightShieldingModel.pointIlluminance(800.0, 4.0, 0.8)
        val far = LightShieldingModel.pointIlluminance(800.0, 8.0, 0.8)
        assertEquals(40.0, near, 1e-9)
        assertEquals(near / 4, far, 1e-9)
        val beam = LightShieldingModel.Beam(800.0, 4.0, 0.0, 90.0, 30.0, 0.1)
        val onAxis = LightShieldingModel.horizontalIlluminance(beam, 0.0)
        assertEquals(onAxis.beforeLx, onAxis.afterLx, 0.0)
        val atHalfAngle = LightShieldingModel.horizontalIlluminance(beam, 4.0)
        assertEquals(400.0 / (32 * sqrt(2.0)), atHalfAngle.beforeLx, 1e-9)
        assertEquals(atHalfAngle.beforeLx / 10, atHalfAngle.afterLx, 1e-9)
        val tilted = beam.copy(tiltDegrees = 25.0)
        assertTrue(LightShieldingModel.horizontalIlluminance(tilted, 4.0).beforeLx >
            LightShieldingModel.horizontalIlluminance(tilted, -4.0).beforeLx)
    }

    @Test
    fun vibrationAtZeroThresholdAndResonanceUsesForceNotDisplacement() {
        val undamped = VibrationIsolationModel.Support(50.0, 50_000.0, 0.0)
        val damped = undamped.copy(dampingNsPerM = 150.0)
        val naturalHz = sqrt(1000.0) / (2 * PI)
        assertEquals(naturalHz, undamped.naturalFrequencyHz, 1e-9)
        assertEquals(1.0, requireNotNull(undamped.transmittedForceRatio(0.0)), 0.0)
        assertNull(undamped.transmittedForceRatio(naturalHz))
        assertEquals(1.0 / 3, requireNotNull(undamped.transmittedForceRatio(2 * naturalHz)), 1e-9)
        assertEquals(1.0, requireNotNull(damped.transmittedForceRatio(sqrt(2.0) * naturalHz)), 1e-9)
        assertTrue(requireNotNull(damped.transmittedForceRatio(naturalHz)) > 1.0)

        val lab = TeachingSimulation.VIBRATION
        val input = requireNotNull(lab.parse(lab.defaults())) + mapOf("damping_ns_m" to 0.0, "frequency_hz" to naturalHz)
        val result = lab.evaluate(input)
        assertNull(result.after)
        assertTrue(result.evaluationNote.contains("无阻尼共振"))
        assertNull(result.curve.samples.single { it.x == naturalHz }.after)
        assertNull(lab.createExperiment("vibration", null, 42L, input))
    }

    @Test
    fun heatRateUsesCentimeterConversionInTheLabAndKeepsHeatDirection() {
        val lab = TeachingSimulation.THERMAL
        val values = requireNotNull(lab.parse(lab.defaults()))
        val result = lab.evaluate(values)
        assertEquals(80.0, result.before, 1e-9)
        assertEquals(40.0, requireNotNull(result.after), 1e-9)
        assertFalse(result.curve.paired)
        assertEquals(listOf(2.0, 4.0), result.curve.markers.map { it.x })
        val reversed = lab.evaluate(values + ("temperature_difference_k" to -20.0))
        assertEquals(result.before, reversed.before, 1e-9)
        assertTrue(reversed.details.single().contains("B 面 → A 面"))
        assertEquals(0, (lab.evaluate(values + ("temperature_difference_k" to 0.0)).scene as SimulationScene.Thermal).direction)
    }

    @Test
    fun radioConvertsDbiAndPowerAttenuationSeparately() {
        val transmitter = ElectromagneticShieldingModel.Transmitter(10.0, 10 * log10(2.0), 10.0)
        val near = transmitter.evaluateAt(4.0)
        val far = transmitter.evaluateAt(8.0)
        assertEquals(20.0 / (4 * PI * 16), near.beforeWPerM2, 1e-12)
        assertEquals(near.beforeWPerM2 / 4, far.beforeWPerM2, 1e-12)
        assertEquals(far.beforeWPerM2 / 10, far.afterWPerM2, 1e-12)
        assertEquals(near.beforeWPerM2, transmitter.copy(shieldingDb = 0.0).evaluateAt(4.0).afterWPerM2, 0.0)
    }

    @Test
    fun invalidInputsHaveNoSnapshotAndExtremeValidInputsHaveFiniteCharts() {
        assertThrows(IllegalArgumentException::class.java) { LightShieldingModel.pointIlluminance(1.0, 0.0, 1.0) }
        assertThrows(IllegalArgumentException::class.java) { VibrationIsolationModel.Support(0.0, 10.0, 0.0) }
        assertThrows(IllegalArgumentException::class.java) { ThermalConductionModel.Slab(1.0, 1.0, 1.0).heatRateW(0.0) }
        assertThrows(IllegalArgumentException::class.java) { ElectromagneticShieldingModel.Transmitter(1.0, 0.0, 1.0).evaluateAt(0.0) }
        for (lab in TeachingSimulation.entries) {
            assertNull(lab.parse(lab.defaults() + (lab.fields.first().key to "NaN")))
            for (useUpperBound in listOf(false, true)) {
                val values = lab.fields.associate { it.key to if (useUpperBound) it.range.endInclusive else it.range.start }
                val result = lab.evaluate(values)
                assertTrue(result.before.isFinite())
                assertTrue(requireNotNull(result.after).isFinite())
                assertTrue(result.curve.highY.isFinite() && result.curve.highY > 0.0)
                assertTrue("${lab.name} curve must have distinct, increasing x positions",
                    result.curve.samples.zipWithNext().all { (left, right) -> left.x < right.x })
            }
        }
    }

    @Test
    fun savedPlansRecreatePlotsAndProvideUnitsToTheAdvisor() {
        for (lab in TeachingSimulation.entries) {
            val values = requireNotNull(lab.parse(lab.defaults()))
            val plan = requireNotNull(lab.createExperiment("new-plan", "loc", 42L, values))
            val restored = requireNotNull(lab.restore(plan.copy(parameters = plan.parameters.reversed())))
            assertEquals(plan.beforeValue, restored.before, 0.0)
            assertEquals(plan.afterValue, requireNotNull(restored.after), 0.0)
            assertEquals(plan.deltaValue, plan.beforeValue - plan.afterValue, 0.0)
            assertEquals("loc", plan.pointId)
            assertNotNull(TeachingSimulation.forExperiment(plan))
            assertNull(lab.restore(plan.copy(parameters = plan.parameters.dropLast(1))))
            val summary = plan.summaryForAi("E1")
            assertEquals(lab.unit, summary.unit)
            val facts = experimentFacts(summary)
            assertTrue(facts.contains(lab.modelName))
            assertTrue(facts.contains("教学模拟"))
            assertTrue(facts.contains("${simulationNumber(plan.afterValue)} ${lab.unit}"))
            assertFalse(facts.contains(plan.id))
            assertFalse(facts.contains(plan.title))
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun savingAtOneLocationDoesNotOverwriteTheNextLocationsDraft() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val gate = CompletableDeferred<Unit>()
            val recorded = mutableListOf<String?>()
            val viewModel = SimulationLabViewModel { plan ->
                gate.await()
                recorded += plan.pointId
            }
            val initial = SimulationScope(TeachingSimulation.LIGHT, "first")
            val next = SimulationScope(TeachingSimulation.ELECTROMAGNETIC, "second")
            viewModel.start(initial)
            viewModel.save(initial)
            viewModel.save(initial)
            runCurrent()
            assertTrue(viewModel.state.value.saving)
            viewModel.changeScope(next)
            viewModel.start(next)
            viewModel.edit(next, "shielding_db", "25")
            gate.complete(Unit)
            advanceUntilIdle()
            assertEquals(listOf("first"), recorded)
            assertEquals(next, viewModel.state.value.scope)
            assertEquals("25", viewModel.state.value.inputs?.get("shielding_db"))
            assertNull(viewModel.state.value.saved)
        } finally {
            Dispatchers.resetMain()
        }
    }
}
