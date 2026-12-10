package com.ecosense.app.core.physics

import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.MonitoringSession
import com.ecosense.app.core.model.PollutionType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.hypot

internal data class CampusCoordinate(val longitude: Double, val latitude: Double) {
    fun isInViewport() = longitude in CampusNoiseMap.WEST..CampusNoiseMap.EAST &&
        latitude in CampusNoiseMap.SOUTH..CampusNoiseMap.NORTH
}

internal object CampusNoiseMap {
    const val WEST = 117.2308
    const val EAST = 117.2429
    const val SOUTH = 29.3771
    const val NORTH = 29.38705
    // Regional equirectangular scale anchored at the campus latitude.
    private const val X_METERS = 96992.0
    private const val Y_METERS = 110860.0
    const val WIDTH_METERS = (EAST - WEST) * X_METERS
    const val HEIGHT_METERS = (NORTH - SOUTH) * Y_METERS
    private val campusZone = ZoneId.of("Asia/Shanghai")

    data class Position(val x: Double, val y: Double)
    data class Sample(val position: Position, val decibels: Double)
    data class HeatCell(val x: Double, val y: Double, val size: Double, val value: Double)

    enum class Period(val label: String) {
        ALL("全天"), DAY("06:00–21:59"), NIGHT("22:00–05:59");
        fun includes(hour: Int) = this == ALL || (hour in 6..21) == (this == DAY)
    }

    fun project(coordinate: CampusCoordinate) = Position(
        (coordinate.longitude - WEST) * X_METERS,
        (NORTH - coordinate.latitude) * Y_METERS
    )

    fun unproject(position: Position) = CampusCoordinate(
        WEST + position.x / X_METERS,
        NORTH - position.y / Y_METERS
    )

    fun day(session: MonitoringSession): LocalDate =
        Instant.ofEpochMilli(session.startTime).atZone(campusZone).toLocalDate()

    fun eligible(s: MonitoringSession) = s.pollutionType == PollutionType.NOISE &&
        s.pointId != null && s.source != DataSource.SIMULATION &&
        s.unit == "dB(A)" && s.durationSec > 0 &&
        !s.clippingDetected && s.leqValue?.let { it.isFinite() } == true

    fun latestByPoint(
        sessions: List<MonitoringSession>, date: LocalDate?, period: Period, source: DataSource
    ): Map<String, MonitoringSession> {
        return matching(sessions, date, period, source).groupBy { requireNotNull(it.pointId) }
            .mapValues { (_, group) -> group.maxWith(recordOrder) }
    }

    private val recordOrder = compareBy<MonitoringSession>({ it.startTime }, { it.id })

    private fun matching(
        sessions: List<MonitoringSession>, date: LocalDate?, period: Period, source: DataSource
    ): Sequence<MonitoringSession> = if (date == null) emptySequence() else sessions.asSequence().filter {
        eligible(it) && it.source == source && day(it) == date &&
            period.includes(Instant.ofEpochMilli(it.startTime).atZone(campusZone).hour)
    }

    fun comparableBaselines(
        sessions: List<MonitoringSession>, date: LocalDate?, period: Period,
        source: DataSource, after: Map<String, MonitoringSession>
    ): Map<String, MonitoringSession> = matching(sessions, date, period, source)
        .filter { candidate -> difference(candidate, after[candidate.pointId]) != null }
        .groupBy { requireNotNull(it.pointId) }
        .mapValues { (_, group) -> group.maxWith(recordOrder) }

    fun difference(before: MonitoringSession?, after: MonitoringSession?): Double? {
        if (before == null || after == null || !eligible(before) || !eligible(after) ||
            before.id == after.id || before.pointId != after.pointId || before.source != after.source ||
            before.durationSec != after.durationSec || before.calibrated != after.calibrated ||
            before.calibrationOffset != after.calibrationOffset || before.endTime > after.startTime
        ) return null
        return (requireNotNull(after.leqValue) - requireNotNull(before.leqValue)).takeIf { it.isFinite() }
    }

    fun inside(point: Position, polygon: List<Position>): Boolean {
        if (polygon.size < 3) return false
        var inside = false
        var previous = polygon.last()
        for (current in polygon) {
            if ((current.y > point.y) != (previous.y > point.y) &&
                point.x < (previous.x - current.x) * (point.y - current.y) /
                    (previous.y - current.y) + current.x
            ) inside = !inside
            previous = current
        }
        return inside
    }

    fun heat(samples: List<Sample>, boundary: List<Position>): List<HeatCell> {
        val valid = samples.filter { it.decibels.isFinite() && inside(it.position, boundary) }
        val points = valid.map { it.position }.distinct()
        if (points.size < 3) return emptyList()
        val hull = convexHull(points)
        if (hull.size < 3) return emptyList()
        val size = 14.0
        val xMin = points.minOf { it.x }
        val yMin = points.minOf { it.y }
        val xMax = points.maxOf { it.x }
        val yMax = points.maxOf { it.y }
        return buildList {
            var y = yMin + size / 2
            while (y < yMax) {
                var x = xMin + size / 2
                while (x < xMax) {
                    val q = Position(x, y)
                    if (inside(q, hull) && inside(q, boundary)) {
                        val near = valid.map { it to hypot(it.position.x - x, it.position.y - y) }
                            .filter { it.second <= 260 }.sortedBy { it.second }.take(12)
                        if (near.map { it.first.position }.distinct().size >= 3 && near.first().second <= 150) {
                            val locations = near.map { (s, _) ->
                                IdwInterpolator.SpatialPoint(s.position.x, s.position.y, s.decibels)
                            }
                            IdwInterpolator.interpolatePoint(x, y, locations, logEnergyMode = true)?.let {
                                add(HeatCell(x, y, size, it))
                            }
                        }
                    }
                    x += size
                }
                y += size
            }
        }
    }

    private fun convexHull(points: List<Position>): List<Position> {
        fun turn(a: Position, b: Position, c: Position) =
            (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)
        fun half(ordered: List<Position>): List<Position> = buildList {
            for (point in ordered) {
                while (size >= 2 && turn(this[size - 2], last(), point) <= 0.001) removeAt(lastIndex)
                add(point)
            }
        }
        val sorted = points.sortedWith(compareBy(Position::x, Position::y))
        return half(sorted).dropLast(1) + half(sorted.asReversed()).dropLast(1)
    }
}
