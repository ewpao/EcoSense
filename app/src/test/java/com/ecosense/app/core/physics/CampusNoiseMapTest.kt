package com.ecosense.app.core.physics

import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.MonitoringSession
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.core.physics.CampusNoiseMap.Position
import com.ecosense.app.core.physics.CampusNoiseMap.Sample
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class CampusNoiseMapTest {
    private val boundary = listOf(Position(0.0, 0.0), Position(450.0, 0.0),
        Position(450.0, 450.0), Position(0.0, 450.0))
    private val triangle = listOf(
        Sample(Position(70.0, 60.0), 48.0),
        Sample(Position(220.0, 60.0), 70.0),
        Sample(Position(70.0, 200.0), 55.0)
    )

    @Test fun campusProjectionRoundTripsAndRejectsLegacyCoordinates() {
        val location = CampusCoordinate(117.237, 29.384)
        assertTrue(location.isInViewport())
        val actual = CampusNoiseMap.unproject(CampusNoiseMap.project(location))
        assertEquals(location.longitude, actual.longitude, 1e-9)
        assertEquals(location.latitude, actual.latitude, 1e-9)
        assertFalse(CampusCoordinate(0.5, 0.6).isInViewport())
        assertFalse(CampusCoordinate(Double.NaN, 29.383).isInViewport())
    }

    @Test fun heatDoesNotExtrapolateBeyondTheSampleTriangle() {
        val result = CampusNoiseMap.heat(triangle, boundary)
        assertTrue(result.isNotEmpty())
        assertTrue(result.all {
            CampusNoiseMap.inside(Position(it.x, it.y), triangle.map(Sample::position)) &&
                it.value >= 48.0 - 1e-8 && it.value <= 70.0 + 1e-8
        })
    }

    @Test fun missingDuplicateOrCollinearLocationsDoNotProduceHeat() {
        assertTrue(CampusNoiseMap.heat(triangle.take(2), boundary).isEmpty())
        assertTrue(CampusNoiseMap.heat(triangle.take(2) + triangle.first(), boundary).isEmpty())
        val line = (1..3).map { Sample(Position(it * 50.0, 60.0), 50.0) }
        assertTrue(CampusNoiseMap.heat(line, boundary).isEmpty())
    }

    @Test fun datesAndTimeFiltersUseCampusZoneAndDoNotMixSourcesOrIneligibleSessions() {
        val early = record("early", "2026-12-10T01:00:00Z")
        val late = record("late", "2026-12-10T16:10:00Z")
        val rejected = late.copy(id = "clipped", clippingDetected = true)
        val wrong = late.copy(id = "invalid", unit = "dB")
        val sim = late.copy(id = "sim", source = DataSource.SIMULATION)
        val manuallyEntered = late.copy(id = "manual", source = DataSource.MANUAL)
        val all = listOf(early, late, rejected, wrong, sim, manuallyEntered)
        val date = LocalDate.parse("2026-12-11")
        assertEquals(late, CampusNoiseMap.latestByPoint(all, date, CampusNoiseMap.Period.NIGHT, DataSource.SENSOR)["p"])
        assertEquals(manuallyEntered, CampusNoiseMap.latestByPoint(all, date, CampusNoiseMap.Period.ALL, DataSource.MANUAL)["p"])
        assertTrue(CampusNoiseMap.latestByPoint(all, date, CampusNoiseMap.Period.DAY, DataSource.SENSOR).isEmpty())
    }

    @Test fun comparesOnlyMatchingSessionsAndUsesAfterMinusBefore() {
        val before = record("x", "2026-12-10T01:00:00Z")
        val after = record("y", "2026-12-10T02:00:00Z").copy(leqValue = 52.0)
        assertEquals(-8.0, CampusNoiseMap.difference(before, after)!!, 1e-9)
        assertNull(CampusNoiseMap.difference(after, before))
        assertNull(CampusNoiseMap.difference(after, after))
        assertNull(CampusNoiseMap.difference(before, after.copy(pointId = "q")))
        assertNull(CampusNoiseMap.difference(before, after.copy(durationSec = 50)))
        assertNull(CampusNoiseMap.difference(before, after.copy(calibrated = true)))
        assertNull(CampusNoiseMap.difference(before, after.copy(source = DataSource.MANUAL)))
        val tooShort = before.copy(id = "short", durationSec = 15)
        assertEquals(before, CampusNoiseMap.comparableBaselines(
            listOf(before, after, tooShort), CampusNoiseMap.day(after), CampusNoiseMap.Period.DAY,
            DataSource.SENSOR, mapOf("p" to after)
        )["p"])
    }

    private fun record(id: String, at: String): MonitoringSession {
        val start = Instant.parse(at).toEpochMilli()
        return MonitoringSession(id, PollutionType.NOISE, DataSource.SENSOR, "p", start, start + 60000, 60,
            unit = "dB(A)", minValue = 50.0, maxValue = 70.0, avgValue = 55.0, leqValue = 60.0)
    }
}
