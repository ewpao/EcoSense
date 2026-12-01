package com.ecosense.app.core.model

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class MonitoringRecord(
    val session: MonitoringSession,
    val measurements: List<Measurement>
) {
    val rows: List<Measurement>
        get() = measurements.filterNot { it.isSessionSummary }.ifEmpty { measurements }

    val summary: Measurement?
        get() = measurements.firstOrNull { it.isSessionSummary }
}

private val recordDateFormat = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")

fun MonitoringSession.displayTitle(): String = title.ifBlank {
    "${pollutionType.labelZh} · ${formatRecordTime(startTime)}"
}

fun formatRecordTime(timestamp: Long): String =
    recordDateFormat.format(Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()))

const val EXCEL_IMPORT_NOTE = "Excel 导入"
internal const val LIGHT_ZONE_NOTE = "录入时光环境分区 "

internal fun MonitoringSession.savedLightZone(): String? =
    notes.lineSequence().firstOrNull { it.startsWith(LIGHT_ZONE_NOTE) }
        ?.removePrefix(LIGHT_ZONE_NOTE)?.let { it.takeIf(LIGHT_ZONE_LABELS::containsKey).orEmpty() }

fun MonitoringSession.sourceLabel(): String =
    if (notes.startsWith(EXCEL_IMPORT_NOTE)) EXCEL_IMPORT_NOTE else source.labelZh

fun recordsAt(
    sessions: List<MonitoringSession>,
    pointId: String?,
    points: List<MonitoringPoint>
): List<MonitoringSession> {
    val visibleIds = if (pointId == null) points.mapTo(HashSet()) { it.id } else emptySet()
    return sessions.filter { if (pointId == null) it.pointId !in visibleIds else it.pointId == pointId }
}
