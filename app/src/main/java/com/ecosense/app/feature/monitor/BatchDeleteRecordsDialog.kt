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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ecosense.app.core.model.MonitoringPoint
import com.ecosense.app.core.model.MonitoringSession
import com.ecosense.app.core.model.displayTitle
import com.ecosense.app.core.model.sourceLabel
import com.ecosense.app.ui.shell.GlassDialog
import com.ecosense.app.ui.shell.GlassDialogButton
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography

@Composable
internal fun BatchDeleteRecordsDialog(
    sessions: List<MonitoringSession>,
    points: List<MonitoringPoint>,
    isDeleting: Boolean,
    onDismiss: () -> Unit,
    onDelete: (Set<String>) -> Unit
) {
    val colors = EcoSenseTheme.colors
    val locationNames = remember(points) { points.associate { it.id to it.name } }
    val allIds = remember(sessions) { sessions.mapTo(linkedSetOf()) { it.id } }
    var selection by remember { mutableStateOf(emptySet<String>()) }
    var confirming by remember { mutableStateOf(false) }
    val selectedIds = selection.intersect(allIds)
    val canDelete = selectedIds.isNotEmpty() && !isDeleting

    GlassDialog(
        title = if (confirming) "确认批量删除" else "批量删除记录",
        onDismiss = { if (!isDeleting) onDismiss() }
    ) {
        if (confirming) {
            Text(
                "将永久删除选中的 ${selectedIds.size} 条记录及对应的采样数据。",
                style = EcoSenseTypography.bodyMedium,
                color = colors.text
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                GlassDialogButton("返回", { confirming = false }, enabled = !isDeleting)
                GlassDialogButton(
                    if (isDeleting) "删除中…" else "确定删除",
                    { onDelete(selectedIds) },
                    modifier = Modifier.testTag("batch_delete_confirm"),
                    enabled = canDelete,
                    primary = true
                )
            }
        } else {
            if (sessions.isEmpty()) {
                Text("暂无可删除的记录。", style = EcoSenseTypography.bodyMedium, color = colors.muted)
            } else {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("已选 ${selectedIds.size} 条", style = EcoSenseTypography.bodyMedium, color = colors.muted)
                    TextButton(onClick = { selection = if (selectedIds == allIds) emptySet() else allIds }) {
                        Text(if (selectedIds == allIds) "取消全选" else "全选")
                    }
                }
                LazyColumn(
                    Modifier.fillMaxWidth().heightIn(max = 300.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(sessions, key = { it.id }) { session ->
                        val location = session.pointId?.let(locationNames::get) ?: "未归属地点"
                        RecordSelectionRow(
                            title = session.displayTitle(),
                            details = "$location · ${session.pollutionType.labelZh} · ${session.sourceLabel()}",
                            checked = session.id in selectedIds,
                            onCheckedChange = { checked ->
                                selection = if (checked) selection + session.id else selection - session.id
                            },
                            modifier = Modifier.testTag("batch_delete_record_${session.id}")
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                GlassDialogButton("取消", onDismiss)
                GlassDialogButton(
                    "删除 ${selectedIds.size} 条", { confirming = true },
                    modifier = Modifier.testTag("batch_delete_review"),
                    enabled = canDelete,
                    primary = true
                )
            }
        }
    }
}
