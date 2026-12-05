package com.ecosense.app.feature.monitor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ecosense.app.core.data.exchange.ExcelAiPreview
import com.ecosense.app.core.data.exchange.ExcelImportLayout
import com.ecosense.app.ui.shell.GlassDialog
import com.ecosense.app.ui.shell.GlassDialogButton
import com.ecosense.app.ui.theme.EcoSenseRadii
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import com.ecosense.app.ui.theme.flatGlassControl

@Composable
internal fun ExcelAiImportDialog(
    state: ExcelAiImportState,
    saving: Boolean,
    onSelectSheet: (Int) -> Unit,
    onPreview: (ExcelImportLayout) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = EcoSenseTheme.colors
    val busy = state.working || saving
    GlassDialog("AI 分析导入", { if (!saving) onDismiss() }) {
        if (busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth().testTag("ai_excel_progress"), color = colors.text)
            Text(
                when {
                    saving -> "正在保存记录…"
                    state.workbook == null -> "正在读取工作簿并分析列格式…"
                    else -> "正在校验所选行和列…"
                },
                style = EcoSenseTypography.labelXs, color = colors.muted
            )
        }
        val workbook = state.workbook
        val layout = state.layout
        if (workbook == null || layout == null) {
            state.error?.let { Text(it, style = EcoSenseTypography.bodyMedium, color = colors.text) }
            GlassDialogButton("关闭", onDismiss, enabled = !saving)
            return@GlassDialog
        }

        val sheet = workbook.sheets.first { it.index == layout.sheet }
        var firstRow by rememberSaveable(layout) { mutableStateOf(layout.firstRow.toString()) }
        var lastRow by rememberSaveable(layout) { mutableStateOf(layout.lastRow.toString()) }
        var valueColumn by rememberSaveable(layout) { mutableStateOf(layout.valueColumn) }
        var timeColumn by rememberSaveable(layout) { mutableStateOf(layout.timeColumn) }
        val first = firstRow.toIntOrNull()
        val last = lastRow.toIntOrNull()
        val pending = if (first != null && last != null && first in 1..last && last <= 1_048_576 &&
            valueColumn != timeColumn) layout.copy(
            firstRow = first, lastRow = last, valueColumn = valueColumn, timeColumn = timeColumn
        ) else null
        val columnsLayout = layout.copy(firstRow = first ?: layout.firstRow)
        val columnChoices = remember(workbook, columnsLayout, sheet) {
            sheet.columns.map { it to workbook.columnLabel(columnsLayout, it) }
        }
        val currentPreview = state.preview.takeIf { pending == layout }
        state.guidance?.let { Text(it, style = EcoSenseTypography.labelXs, color = colors.muted) }

        ExcelMappingChoice(
            title = "工作表", selected = sheet.name, options = workbook.sheets.map { it.index to it.name },
            enabled = !busy, onSelect = onSelectSheet, tag = "ai_excel_sheet"
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ExcelRowField("数据起始行", firstRow, { firstRow = it }, !busy, Modifier.weight(1f), "ai_excel_first_row")
            ExcelRowField("数据结束行", lastRow, { lastRow = it }, !busy, Modifier.weight(1f), "ai_excel_last_row")
        }
        ExcelMappingChoice(
            title = "读数列", selected = workbook.columnLabel(columnsLayout, valueColumn),
            options = columnChoices, enabled = !busy, onSelect = { valueColumn = it }, tag = "ai_excel_value"
        )
        ExcelMappingChoice(
            title = "时间列", selected = timeColumn?.let { workbook.columnLabel(columnsLayout, it) } ?: "按行序",
            options = listOf(null to "按行序") + columnChoices,
            enabled = !busy, onSelect = { timeColumn = it }, tag = "ai_excel_time"
        )
        if (pending == null) Text("请输入有效行范围，并为读数和时间选择不同列。",
            style = EcoSenseTypography.labelXs, color = colors.muted)
        state.error?.takeIf { pending == layout }?.let {
            Text(it, style = EcoSenseTypography.labelXs, color = colors.text, modifier = Modifier.testTag("ai_excel_error"))
        }
        currentPreview?.let { ExcelPreviewCard(it) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GlassDialogButton("关闭", onDismiss, enabled = !saving)
            GlassDialogButton("检查映射", { pending?.let(onPreview) }, enabled = !busy && pending != null,
                modifier = Modifier.testTag("ai_excel_check"))
            GlassDialogButton("确认导入", onConfirm, enabled = !busy && currentPreview != null,
                modifier = Modifier.testTag("ai_excel_confirm"), primary = true)
        }
    }
}

@Composable
private fun <T> ExcelMappingChoice(
    title: String,
    selected: String,
    options: List<Pair<T, String>>,
    enabled: Boolean,
    onSelect: (T) -> Unit,
    tag: String
) {
    val colors = EcoSenseTheme.colors
    var expanded by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = EcoSenseTypography.labelXs, color = colors.muted)
        Box {
            GlassDialogButton(selected.take(32) + " ▾", { expanded = true }, enabled = enabled,
                modifier = Modifier.testTag(tag))
            DropdownMenu(
                expanded = expanded && enabled,
                onDismissRequest = { expanded = false },
                modifier = Modifier.heightIn(max = 240.dp),
                shape = RoundedCornerShape(EcoSenseRadii.MenuItem),
                containerColor = colors.bg
            ) {
                options.forEach { (key, label) ->
                    DropdownMenuItem(
                        text = { Text(label, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        onClick = { expanded = false; onSelect(key) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ExcelRowField(label: String, value: String, onChange: (String) -> Unit, enabled: Boolean, modifier: Modifier, tag: String) {
    OutlinedTextField(
        value = value, onValueChange = { onChange(it.filter(Char::isDigit).take(7)) },
        label = { Text(label) }, enabled = enabled, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        shape = RoundedCornerShape(EcoSenseRadii.MenuItem), modifier = modifier.testTag(tag)
    )
}

@Composable
private fun ExcelPreviewCard(preview: ExcelAiPreview) {
    val colors = EcoSenseTheme.colors
    val readingCount = preview.records.sumOf { it.rows.size }
    val factors = preview.records.map { it.session.pollutionType.labelZh }.distinct().joinToString("、")
    val units = preview.records.map { it.session.unit }.distinct().joinToString("、")
    Column(
        Modifier.fillMaxWidth().flatGlassControl(cornerRadius = EcoSenseRadii.MenuItem, onSheet = true).padding(12.dp)
            .testTag("ai_excel_preview"),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text("$factors · ${preview.records.size} 条记录 · $readingCount 行读数 · $units",
            style = EcoSenseTypography.bodyMedium, color = colors.text)
        preview.examples.forEach { row ->
            HorizontalDivider(color = colors.divider)
            Text(listOfNotNull("第 ${row.line} 行", row.value, row.time).joinToString(" · "),
                style = EcoSenseTypography.tabularXs, color = colors.muted)
        }
        if (preview.skippedRows > 0) {
            val lines = preview.skippedExamples.joinToString("、")
            Text("将跳过 ${preview.skippedRows} 行空值、无效数据或汇总行（如第 $lines 行）。",
                style = EcoSenseTypography.labelXs, color = colors.warn)
        }
    }
}
