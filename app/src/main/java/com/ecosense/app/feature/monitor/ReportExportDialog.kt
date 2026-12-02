package com.ecosense.app.feature.monitor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ecosense.app.core.data.exchange.ExportFormat
import com.ecosense.app.core.model.MonitoringSession
import com.ecosense.app.core.model.displayTitle
import com.ecosense.app.core.model.sourceLabel
import com.ecosense.app.ui.shell.GlassDialog
import com.ecosense.app.ui.shell.GlassDialogButton
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography

@Composable
internal fun ReportExportDialog(
    title: String,
    experiment: Boolean,
    background: List<MonitoringSession>,
    onDismiss: () -> Unit,
    onExport: (ExportFormat, List<String>, Boolean) -> Unit
) {
    val colors = EcoSenseTheme.colors
    var format by rememberSaveable { mutableStateOf(ExportFormat.PDF) }
    var selected by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    GlassDialog(if (experiment) "导出实验报告" else "导出监测分析", onDismiss) {
        Text(title, color = colors.text, style = EcoSenseTypography.stationCapsule)
        Text("文件格式", color = colors.muted, style = EcoSenseTypography.labelXs)
        ExportFormatPicker(listOf(ExportFormat.PDF, ExportFormat.JSON), format) { format = it }
        if (experiment) {
            Text("背景记录 · 可选", color = colors.muted, style = EcoSenseTypography.labelXs)
            if (background.isEmpty()) {
                Text("此地点暂无同因子的监测记录。", color = colors.muted, style = EcoSenseTypography.bodyMedium)
            } else {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 195.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(background, key = { it.id }) { session ->
                        RecordSelectionRow(session.displayTitle(), "${session.sourceLabel()} · ${session.unit}",
                            session.id in selected, { checked ->
                                selected = ArrayList(if (checked) selected + session.id else selected - session.id)
                            }, Modifier.testTag("export_background_${session.id}"))
                    }
                }
            }
        }
        ExportActions("analysis", true, onDismiss) { share ->
            onExport(format, background.map { it.id }.filter(selected::contains), share)
        }
    }
}

@Composable
internal fun ExportFormatPicker(choices: List<ExportFormat>, selected: ExportFormat, onSelect: (ExportFormat) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        choices.forEach { option ->
            GlassDialogButton(option.label, { onSelect(option) }, primary = selected == option,
                modifier = Modifier.weight(1f).testTag("export_format_${option.name}"))
        }
    }
}

@Composable
internal fun ExportActions(tag: String, enabled: Boolean, onDismiss: () -> Unit, onConfirm: (Boolean) -> Unit) {
    GlassDialogButton("保存到文件", { onConfirm(false) }, enabled = enabled, primary = true,
        modifier = Modifier.fillMaxWidth().testTag("export_${tag}_save"))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("取消") }
        TextButton(onClick = { onConfirm(true) }, enabled = enabled,
            modifier = Modifier.weight(1f).testTag("export_${tag}_share")) { Text("系统分享") }
    }
}
