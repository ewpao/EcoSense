package com.ecosense.app.feature.monitor

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ecosense.app.core.data.repository.SessionFilter
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.ui.shell.GlassDialogButton
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import com.ecosense.app.ui.theme.glassCard
import java.time.LocalDate
import java.time.ZoneId

internal fun historySessionFilter(
    factor: PollutionType, pointId: String?, fromDay: Long?, throughDay: Long?,
    zone: ZoneId = ZoneId.systemDefault()
): SessionFilter {
    require(fromDay == null || throughDay == null || fromDay <= throughDay)
    return SessionFilter(
        type = factor, pointId = pointId, unassignedOnly = pointId == null,
        fromMs = fromDay?.let { LocalDate.ofEpochDay(it).atStartOfDay(zone).toInstant().toEpochMilli() },
        toMs = throughDay?.let { LocalDate.ofEpochDay(it).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1 }
    )
}

internal fun SessionFilter.containsStart(time: Long): Boolean =
    (fromMs == null || time >= fromMs) && (toMs == null || time <= toMs)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RecordHistoryFilter(
    fromDay: Long?, throughDay: Long?, onChange: (Long?, Long?) -> Unit
) {
    val context = LocalContext.current
    val colors = EcoSenseTheme.colors
    val today = LocalDate.now()
    fun pick(current: Long?, minimum: Long?, maximum: Long?, change: (Long) -> Unit) {
        val first = (current ?: today.toEpochDay()).coerceIn(minimum ?: Long.MIN_VALUE, maximum ?: Long.MAX_VALUE)
        val initial = LocalDate.ofEpochDay(first)
        fun asMillis(day: Long) = LocalDate.ofEpochDay(day).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        DatePickerDialog(context, { _, year, month, day ->
            val picked = LocalDate.of(year, month + 1, day).toEpochDay()
            if ((minimum == null || picked >= minimum) && (maximum == null || picked <= maximum)) change(picked)
        }, initial.year, initial.monthValue - 1, initial.dayOfMonth).apply {
            minimum?.let { datePicker.minDate = asMillis(it) }
            maximum?.let { datePicker.maxDate = asMillis(it) }
        }.show()
    }
    Column(Modifier.fillMaxWidth().glassCard().padding(14.dp).testTag("analysis_date_filter"),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("记录日期 · 本机时区", color = colors.text, style = EcoSenseTypography.stationCapsule)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            GlassDialogButton(fromDay?.let { "自 ${LocalDate.ofEpochDay(it)}" } ?: "起始日期",
                { pick(fromDay, null, throughDay) { onChange(it, throughDay) } },
                modifier = Modifier.testTag("analysis_date_start"))
            GlassDialogButton(throughDay?.let { "至 ${LocalDate.ofEpochDay(it)}" } ?: "结束日期",
                { pick(throughDay, fromDay, null) { onChange(fromDay, it) } },
                modifier = Modifier.testTag("analysis_date_end"))
            if (fromDay != null || throughDay != null) GlassDialogButton("清除", { onChange(null, null) },
                modifier = Modifier.testTag("analysis_date_reset"))
        }
    }
}
