package com.ecosense.app.feature.advisor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.ecosense.app.core.model.MonitoringPoint
import com.ecosense.app.core.model.Experiment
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
    experiments: List<Experiment>,
    state: AiAdvisorState,
    onSetWebSearch: (Boolean) -> Unit,
    onPick: (List<String>, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = EcoSenseTheme.colors
    val allowExperiments = state.onDevice
    var showExperiments by rememberSaveable { mutableStateOf(state.selectedExperimentIds.isNotEmpty()) }
    var selectedRecords by rememberSaveable { mutableStateOf(ArrayList(state.selectedIds)) }
    var selectedExperiments by rememberSaveable { mutableStateOf(ArrayList(state.selectedExperimentIds)) }
    val placeById = remember(points) { points.associate { it.id to it.name } }
    data class Choice(val id: String, val title: String, val details: String)
    val choices = if (showExperiments) {
        experiments.map {
            Choice(it.id, it.title,
                "${it.pointId?.let(placeById::get) ?: "未归属地点"} · ${it.pollutionType.labelZh} · 教学模拟")
        }
    } else {
        records.map {
            Choice(it.id, it.displayTitle(), listOfNotNull(
                it.pointId?.let(placeById::get), it.pollutionType.labelZh, it.sourceLabel()
            ).joinToString(" · "))
        }
    }
    val selected = (if (showExperiments) selectedExperiments else selectedRecords)
        .filter { id -> choices.any { it.id == id } }
    GlassDialog("问询工具", onDismiss) {
        state.byokSettings?.takeIf { state.byokActive }?.let { settings ->
            Text("API 问询 · ${settings.recipient} · ${settings.model}",
                style = EcoSenseTypography.labelXs, color = colors.muted,
                modifier = Modifier.testTag("ai_chat_recipient"))
        }
        if (state.webSearchAvailable) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("网页搜索", Modifier.weight(1f), color = colors.text, style = EcoSenseTypography.bodyMedium)
                Switch(checked = state.webSearchEnabled, onCheckedChange = onSetWebSearch,
                    enabled = !state.busy && !state.connectionBusy && !state.historyLoading && state.preview == null,
                    modifier = Modifier.testTag("ai_web_search"))
            }
        }
        Text("关联资料", color = colors.text, style = EcoSenseTypography.stationCapsule)
        if (allowExperiments) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassDialogButton("监测记录", { showExperiments = false }, primary = !showExperiments,
                modifier = Modifier.weight(1f).testTag("ai_picker_records"))
            GlassDialogButton("实验结果", { showExperiments = true }, primary = showExperiments,
                modifier = Modifier.weight(1f).testTag("ai_picker_experiments"))
        }
        val hint = if (showExperiments) "使用实验的参数和模拟结果。"
            else "多条比较需要相同的因子、指标和单位。"
        Text("已选 ${selected.size}/3。$hint",
            style = EcoSenseTypography.labelXs, color = colors.muted)
        if (choices.isEmpty()) Text(
            if (showExperiments) "尚无已保存实验。可在监测页完成并保存实验。" else "尚无已保存记录。",
            style = EcoSenseTypography.bodyMedium, color = colors.muted
        )
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 300.dp).testTag("ai_picker_results"),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(choices, key = { it.id }) { choice ->
                RecordSelectionRow(
                    title = choice.title,
                    details = choice.details,
                    checked = choice.id in selected,
                    onCheckedChange = { checked ->
                        val next = if (checked && selected.size < 3) (selected + choice.id).distinct()
                            else if (!checked) selected - choice.id else selected
                        if (showExperiments) selectedExperiments = ArrayList(next)
                        else selectedRecords = ArrayList(next)
                    },
                    modifier = Modifier.testTag("ai_choose_${choice.id}")
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.hasAttachments) GlassDialogButton("解除关联", { onPick(emptyList(), false) },
                modifier = Modifier.testTag("ai_remove_attachment"))
            else GlassDialogButton("关闭", onDismiss)
            GlassDialogButton(if (showExperiments) "使用已选实验" else "使用已选记录",
                { onPick(selected, showExperiments) },
                modifier = Modifier.testTag(if (showExperiments) "ai_use_experiments" else "ai_use_records"),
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
    val byok = preview.byokSettings
    val title = when {
        byok != null -> "确认发送到 API"
        onDevice -> "确认本机 AI 解读"
        else -> "确认发送给通义千问"
    }
    GlassDialog(title, onDismiss) {
        if (byok != null) Text("接收方 · ${byok.recipient} · ${byok.model}", style = EcoSenseTypography.labelXs,
            color = colors.muted, modifier = Modifier.testTag("ai_preview_recipient"))
        if (preview.request.webSearch) Text("已开启网页搜索。DeepSeek 可以根据本轮内容生成搜索词。",
            style = EcoSenseTypography.labelXs, color = colors.muted)
        Text("本轮问题", style = EcoSenseTypography.stationCapsule, color = colors.text)
        Text(preview.request.question, style = EcoSenseTypography.bodyMedium, color = colors.text)
        val hasExperiments = preview.experimentAttachment.isNotEmpty()
        Text(if (hasExperiments) "实验摘要" else "化名摘要", style = EcoSenseTypography.stationCapsule, color = colors.text)
        preview.attachment.forEach { AiRecordFacts(it, showLocalName = false) }
        preview.experimentAttachment.forEach {
            Text(experimentFacts(it.summary), style = EcoSenseTypography.bodyMedium, color = colors.text)
        }
        TextButton(onClick = { showDetails = !showDetails }) {
            val details = if (onDevice) "解读明细" else "发送明细"
            Text(if (showDetails) "收起$details" else "查看$details · 随附 ${preview.request.history.size} 条消息")
        }
        if (showDetails) {
            val raw = remember(preview) {
                if (byok != null) aiPreviewJson.encodeToString(Json.parseToJsonElement(encodeByokRequest(byok, preview.request)))
                else if (hasExperiments) preview.request.history.joinToString("\n\n") { "${it.role}\n${it.text}" }
                    .ifEmpty { "本轮未带入历史对话。" }
                else aiPreviewJson.encodeToString(preview.request)
            }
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
