package com.ecosense.app.feature.advisor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.ecosense.app.ui.shell.GlassDialog
import com.ecosense.app.ui.shell.GlassDialogButton
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ByokConnectionDialog(
    state: AiAdvisorState,
    onSave: (String, String, String) -> Unit,
    onToggle: (Boolean) -> Unit,
    onClear: () -> Unit,
    onTest: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = EcoSenseTheme.colors
    val saved = state.byokSettings
    val initial = saved ?: ByokSettings.DeepSeek
    var configuring by rememberSaveable { mutableStateOf(false) }
    var address by rememberSaveable(saved) { mutableStateOf(initial.baseUrl) }
    var model by rememberSaveable(saved) { mutableStateOf(initial.model) }
    var key by remember(saved) { mutableStateOf("") }
    val canChange = !state.connectionBusy && !state.historyLoading
    GlassDialog("AI 连接", onDismiss) {
        Text(if (state.byokActive) "当前问询 · 自带 API Key" else "当前问询 · 端侧模型",
            color = colors.text, style = EcoSenseTypography.stationCapsule, modifier = Modifier.testTag("ai_connection_mode"))
        if (!state.byokActive) Text("$LOCAL_AI_MODEL · GGUF Q4_1", color = colors.muted, style = EcoSenseTypography.labelXs)
        if (saved != null) {
            Text("${saved.model} · ${saved.recipient}", color = colors.muted, style = EcoSenseTypography.bodyMedium)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (saved != null) {
                GlassDialogButton(if (state.byokActive) "切回端侧" else "启用已保存 API", { onToggle(!state.byokActive) },
                    enabled = canChange, modifier = Modifier.testTag("ai_byok_toggle"))
                GlassDialogButton("清除 Key", { key = ""; onClear() }, enabled = canChange,
                    modifier = Modifier.testTag("ai_byok_clear"))
            }
            GlassDialogButton(if (configuring) "收起配置" else "配置 API Key", {
                configuring = !configuring
                if (!configuring) key = ""
            }, enabled = canChange, modifier = Modifier.testTag("ai_byok_configure"))
        }
        if (configuring) {
            Text("可使用 DeepSeek 或填写其他兼容服务。API Key 由手机加密保存。",
                color = colors.muted, style = EcoSenseTypography.labelXs)
            if (address != ByokSettings.DeepSeek.baseUrl || model != ByokSettings.DeepSeek.model) {
                GlassDialogButton("填入 DeepSeek 默认值", {
                    address = ByokSettings.DeepSeek.baseUrl
                    model = ByokSettings.DeepSeek.model
                    key = ""
                }, enabled = canChange, modifier = Modifier.testTag("ai_byok_deepseek"))
            }
            OutlinedTextField(address, { address = it.take(512) }, Modifier.fillMaxWidth().testTag("ai_byok_base"),
                label = { Text("HTTPS Base URL") }, placeholder = { Text(ByokSettings.DeepSeek.baseUrl) },
                enabled = canChange, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
            OutlinedTextField(model, { model = it.take(160) }, Modifier.fillMaxWidth().testTag("ai_byok_model"),
                label = { Text("模型 ID") }, placeholder = { Text(ByokSettings.DeepSeek.model) }, enabled = canChange,
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii))
            OutlinedTextField(key, { key = it.take(512) }, Modifier.fillMaxWidth().testTag("ai_byok_key"),
                label = { Text("API Key") }, enabled = canChange, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            GlassDialogButton("保存并启用", {
                val value = key
                if (validApiKey(value.trim()) && runCatching { ByokSettings.parse(address, model) }.isSuccess) key = ""
                onSave(address, model, value)
            }, enabled = canChange && address.isNotBlank() && model.isNotBlank() && key.isNotBlank(), primary = true,
                modifier = Modifier.testTag("ai_byok_save"))
        }
        if (state.byokActive) Text("测试会发出一条短消息。API 用量由供应商计费。",
            color = colors.muted, style = EcoSenseTypography.labelXs)
        state.connectionMessage?.let {
            Text(it, color = colors.muted, style = EcoSenseTypography.labelXs, modifier = Modifier.testTag("ai_connection_message"))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            GlassDialogButton(if (state.byokActive) "测试 API" else "测试模型", onTest,
                enabled = canChange && !state.busy, modifier = Modifier.testTag("ai_test_connection"))
            GlassDialogButton("完成", onDismiss, primary = true)
        }
    }
}
