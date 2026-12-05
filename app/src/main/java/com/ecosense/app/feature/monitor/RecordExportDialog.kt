package com.ecosense.app.feature.monitor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ecosense.app.core.data.exchange.ExportFormat
import com.ecosense.app.core.model.MonitoringSession
import com.ecosense.app.core.model.displayTitle
import com.ecosense.app.core.model.sourceLabel
import com.ecosense.app.ui.shell.GlassDialog
import com.ecosense.app.ui.theme.EcoSenseRadii
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import com.ecosense.app.ui.theme.flatGlassControl

@Composable
internal fun RecordExportDialog(
    sessions: List<MonitoringSession>,
    locationName: String?,
    onDismiss: () -> Unit,
    onExport: (ExportFormat, List<String>, Boolean) -> Unit
) {
    val colors = EcoSenseTheme.colors
    val allIds = remember(sessions) { sessions.mapTo(linkedSetOf()) { it.id } }
    var selectedIds by rememberSaveable { mutableStateOf(ArrayList(allIds)) }
    val selection = selectedIds.toSet().intersect(allIds)
    var format by rememberSaveable { mutableStateOf(ExportFormat.EXCEL) }
    GlassDialog("导出监测记录", onDismiss) {
        Text("${locationName ?: "未归属地点"} · 已选 ${selection.size} 条",
            style = EcoSenseTypography.bodyMedium, color = colors.muted)
        ExportFormatPicker(listOf(ExportFormat.EXCEL, ExportFormat.CSV, ExportFormat.JSON), format) { format = it }
        if (sessions.isEmpty()) {
            Text("此地点暂无可导出的记录。", color = colors.muted)
        } else {
            TextButton(onClick = { selectedIds = if (selection == allIds) arrayListOf() else ArrayList(allIds) }) {
                Text(if (selection == allIds) "取消全选" else "全选")
            }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 220.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(sessions, key = { it.id }) { session ->
                    RecordSelectionRow(
                        title = session.displayTitle(),
                        details = "${session.pollutionType.labelZh} · ${session.sourceLabel()}",
                        checked = session.id in selection,
                        onCheckedChange = { checked ->
                            selectedIds = ArrayList(if (checked) selection + session.id else selection - session.id)
                        },
                        modifier = Modifier.testTag("export_record_${session.id}")
                    )
                }
            }
        }
        ExportActions("records", selection.isNotEmpty(), onDismiss) { share ->
            onExport(format, sessions.map { it.id }.filter(selection::contains), share)
        }
    }
}

@Composable
internal fun RecordSelectionRow(
    title: String,
    details: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    enabled: Boolean = true
) {
    val colors = EcoSenseTheme.colors
    val surface = if (compact) Modifier else Modifier.flatGlassControl(selected = checked, cornerRadius = EcoSenseRadii.MenuItem, onSheet = true)
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp)
            .then(surface)
            .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onCheckedChange)
            .padding(end = 10.dp, top = if (compact) 4.dp else 0.dp, bottom = if (compact) 4.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked, onCheckedChange = null, enabled = enabled, modifier = Modifier.padding(horizontal = 12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = EcoSenseTypography.bodyMedium, maxLines = if (compact) 2 else 1,
                overflow = TextOverflow.Ellipsis, color = colors.text)
            Text(details, style = EcoSenseTypography.labelXs, maxLines = 1,
                overflow = TextOverflow.Ellipsis, color = colors.muted)
        }
    }
}
