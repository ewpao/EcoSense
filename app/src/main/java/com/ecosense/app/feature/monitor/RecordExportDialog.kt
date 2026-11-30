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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ecosense.app.core.model.MonitoringSession
import com.ecosense.app.core.model.displayTitle
import com.ecosense.app.core.model.sourceLabel
import com.ecosense.app.ui.shell.GlassDialog
import com.ecosense.app.ui.shell.GlassDialogButton
import com.ecosense.app.ui.theme.EcoSenseRadii
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import com.ecosense.app.ui.theme.glassCard

@Composable
internal fun RecordExportDialog(
    sessions: List<MonitoringSession>,
    locationName: String?,
    onDismiss: () -> Unit,
    onExport: (List<String>) -> Unit
) {
    val colors = EcoSenseTheme.colors
    val allIds = remember(sessions) { sessions.mapTo(linkedSetOf()) { it.id } }
    var selection by remember(allIds) { mutableStateOf<Set<String>>(allIds) }
    GlassDialog("导出 Excel", onDismiss) {
        Text("${locationName ?: "未归属地点"} · 已选 ${selection.size} 条",
            style = EcoSenseTypography.bodyMedium, color = colors.muted)
        if (sessions.isEmpty()) {
            Text("此地点暂无可导出的记录。", color = colors.muted)
        } else {
            TextButton(onClick = { selection = if (selection == allIds) emptySet() else allIds }) {
                Text(if (selection == allIds) "取消全选" else "全选")
            }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(sessions, key = { it.id }) { session ->
                    RecordSelectionRow(
                        title = session.displayTitle(),
                        details = "${session.pollutionType.labelZh} · ${session.sourceLabel()}",
                        checked = session.id in selection,
                        onCheckedChange = { checked ->
                            selection = if (checked) selection + session.id else selection - session.id
                        },
                        modifier = Modifier.testTag("export_record_${session.id}")
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            GlassDialogButton("取消", onDismiss)
            GlassDialogButton(
                "保存 .xlsx", { onExport(sessions.map { it.id }.filter(selection::contains)) },
                modifier = Modifier.testTag("export_excel_confirm"), enabled = selection.isNotEmpty(), primary = true
            )
        }
    }
}

@Composable
internal fun RecordSelectionRow(
    title: String,
    details: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = EcoSenseTheme.colors
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp)
            .glassCard(selected = checked, cornerRadius = EcoSenseRadii.MenuItem)
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onCheckedChange)
            .padding(end = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked, onCheckedChange = null, modifier = Modifier.padding(horizontal = 12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = EcoSenseTypography.bodyMedium, maxLines = 1,
                overflow = TextOverflow.Ellipsis, color = colors.text)
            Text(details, style = EcoSenseTypography.labelXs, maxLines = 1,
                overflow = TextOverflow.Ellipsis, color = colors.muted)
        }
    }
}
