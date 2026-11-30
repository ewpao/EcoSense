package com.ecosense.app.feature.advisor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.ecosense.app.core.model.MonitoringPoint
import com.ecosense.app.core.model.MonitoringSession
import com.ecosense.app.core.model.displayTitle
import com.ecosense.app.core.model.sourceLabel
import com.ecosense.app.feature.monitor.RecordSelectionRow
import com.ecosense.app.ui.shell.GlassDialog
import com.ecosense.app.ui.shell.GlassDialogButton
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val aiPreviewJson = Json(aiJson) { prettyPrint = true }

@Composable
internal fun AiConnectionDialog(
    state: AiAdvisorState,
    onSave: (String) -> Unit,
    onClear: () -> Unit,
    onTest: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = EcoSenseTheme.colors
    if (state.onDevice) {
        GlassDialog("端侧 AI 模型", onDismiss) {
            Text("$LOCAL_AI_MODEL · GGUF Q4_1", style = EcoSenseTypography.bodyMedium, color = colors.text)
            Text("问询与 AI 导入都在手机上运行。首次加载会准备约 192 MB 的模型文件。",
                style = EcoSenseTypography.labelXs, color = colors.muted)
            state.connectionMessage?.let {
                Text(it, style = EcoSenseTypography.labelXs, color = colors.muted,
                    modifier = Modifier.testTag("ai_connection_message"))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassDialogButton("完成", onDismiss)
                GlassDialogButton(
                    if (state.connectionBusy) "加载中" else "测试模型", onTest,
                    enabled = !state.connectionBusy && !state.busy, primary = true,
                    modifier = Modifier.testTag("ai_test_connection")
                )
            }
        }
        return
    }
    var input by remember { mutableStateOf("") }
    GlassDialog("AI 连接", onDismiss) {
        Text(state.serviceHost ?: "此安装包尚未配置 HTTPS 代理地址。",
            style = EcoSenseTypography.bodyMedium, color = if (state.configured) colors.text else colors.muted)
        state.access?.let {
            Text("${it.model} · 今日剩余 ${it.remaining}/${it.dailyLimit} 轮",
                style = EcoSenseTypography.bodyMedium, color = colors.text, modifier = Modifier.testTag("ai_allowance"))
            it.expiresAt?.let { expiry ->
                Text("凭证有效至 ${formatExpiry(expiry)}", style = EcoSenseTypography.labelXs, color = colors.muted)
            }
        }
        OutlinedTextField(
            value = input, onValueChange = { input = it.take(120) },
            label = { Text(if (state.hasCredential) "更换内测凭证" else "内测凭证") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            singleLine = true, modifier = Modifier.fillMaxWidth().testTag("ai_token_input")
        )
        state.connectionMessage?.let {
            Text(it, style = EcoSenseTypography.labelXs, color = colors.muted, modifier = Modifier.testTag("ai_connection_message"))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassDialogButton(
                "保存", {
                    val value = input
                    if (aiCredentialPattern.matches(value.trim())) input = ""
                    onSave(value)
                },
                modifier = Modifier.testTag("ai_save_token"), enabled = input.isNotBlank() && !state.connectionBusy,
                primary = true
            )
            GlassDialogButton("测试连接", onTest, modifier = Modifier.testTag("ai_test_connection"),
                enabled = state.configured && state.hasCredential && !state.connectionBusy && !state.busy)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            if (state.hasCredential) TextButton(onClick = onClear, enabled = !state.connectionBusy) { Text("清除凭证") }
            GlassDialogButton("完成", onDismiss)
        }
    }
}

@Composable
internal fun AiRecordPickerDialog(
    records: List<MonitoringSession>,
    points: List<MonitoringPoint>,
    initialIds: List<String>,
    onPick: (List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = EcoSenseTheme.colors
    var selected by remember(initialIds) { mutableStateOf(initialIds.filter { id -> records.any { it.id == id } }) }
    val placeById = remember(points) { points.associate { it.id to it.name } }
    GlassDialog("选择用于 AI 解读的记录", onDismiss) {
        Text("已选 ${selected.size}/3。多条比较需要相同的因子、指标和单位。",
            style = EcoSenseTypography.labelXs, color = colors.muted)
        if (records.isEmpty()) Text("尚无已保存记录。", style = EcoSenseTypography.bodyMedium, color = colors.muted)
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(records, key = { it.id }) { record ->
                RecordSelectionRow(
                    title = record.displayTitle(),
                    details = listOfNotNull(record.pointId?.let(placeById::get), record.pollutionType.labelZh, record.sourceLabel())
                        .joinToString(" · "),
                    checked = record.id in selected,
                    onCheckedChange = { checked ->
                        selected = if (checked && selected.size < 3) selected + record.id
                        else if (!checked) selected - record.id else selected
                    },
                    modifier = Modifier.testTag("ai_choose_${record.id}")
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassDialogButton("取消", onDismiss)
            GlassDialogButton("使用已选记录", { onPick(selected) }, modifier = Modifier.testTag("ai_use_records"),
                enabled = selected.isNotEmpty(), primary = true)
        }
    }
}

@Composable
internal fun AiSendPreviewDialog(
    preview: AiSendPreview,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    onDevice: Boolean = false
) {
    val colors = EcoSenseTheme.colors
    var showDetails by remember(preview) { mutableStateOf(false) }
    GlassDialog(if (onDevice) "确认本机 AI 解读" else "确认发送给通义千问", onDismiss) {
        Text("本轮问题", style = EcoSenseTypography.stationCapsule, color = colors.text)
        Text(preview.request.question, style = EcoSenseTypography.bodyMedium, color = colors.text)
        Text("化名摘要", style = EcoSenseTypography.stationCapsule, color = colors.text)
        preview.attachment.forEach { AiRecordFacts(it, showLocalName = false) }
        TextButton(onClick = { showDetails = !showDetails }) {
            val details = if (onDevice) "解读明细" else "发送明细"
            Text(if (showDetails) "收起$details" else "查看$details · 随附 ${preview.request.history.size} 条消息")
        }
        if (showDetails) {
            val raw = remember(preview) { aiPreviewJson.encodeToString(preview.request) }
            Text(raw, style = EcoSenseTypography.labelXs, color = colors.muted)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassDialogButton("返回", onDismiss)
            GlassDialogButton(if (onDevice) "确认解读" else "确认发送", onConfirm,
                modifier = Modifier.testTag("ai_confirm_send"), primary = true)
        }
    }
}

private fun formatExpiry(value: String): String = try {
    OffsetDateTime.parse(value).atZoneSameInstant(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
} catch (_: DateTimeParseException) {
    value
}
