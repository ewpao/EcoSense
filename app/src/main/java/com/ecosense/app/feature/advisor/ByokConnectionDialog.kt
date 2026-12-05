package com.ecosense.app.feature.advisor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ecosense.app.ui.shell.GlassDialog
import com.ecosense.app.ui.shell.GlassDialogButton
import com.ecosense.app.ui.theme.EcoSenseRadii
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import com.ecosense.app.ui.theme.flatGlassControl

@Composable
internal fun ByokConnectionDialog(
    state: AiAdvisorState,
    onSave: (String, String, String) -> Unit,
    onToggle: (Boolean) -> Unit,
    onClear: () -> Unit,
    onTest: () -> Unit,
    onDismiss: () -> Unit,
    onOpenLocalModels: (() -> Unit)? = null,
    localModelName: String? = null,
    hasLocalModel: Boolean = true
) {
    val colors = EcoSenseTheme.colors
    val saved = state.byokSettings
    val canChange = !state.connectionBusy && !state.historyLoading
    var configuring by rememberSaveable { mutableStateOf(false) }
    if (configuring) {
        key("configuration") {
            ByokConfigurationDialog(state, canChange, onSave, onClear, onBack = { configuring = false })
        }
        return
    }

    key("connection_modes") {
        GlassDialog("AI 连接", onDismiss) {
            Column(
                Modifier.fillMaxWidth().flatGlassControl(cornerRadius = EcoSenseRadii.MenuItem, onSheet = true)
                    .selectableGroup().testTag("ai_connection_mode")
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AiModeRow(
                        "端侧 AI", "本机离线 · ${localModelName ?: if (hasLocalModel) LOCAL_AI_MODEL else "未启用模型"}",
                        selected = !state.byokActive, enabled = canChange,
                        onSelect = { if (state.byokActive) onToggle(false) },
                        modifier = Modifier.weight(1f).testTag("ai_local_select")
                    )
                    if (onOpenLocalModels != null) {
                        AiModeConfigureButton(onOpenLocalModels, canChange, "ai_local_configure")
                    }
                }

                if (state.byokAvailable) {
                    HorizontalDivider(color = colors.divider)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AiModeRow(
                            "自带 API Key", saved?.let { "${it.model} · ${it.endpoint.host}" } ?: "选择后配置服务",
                            selected = state.byokActive, enabled = canChange,
                            onSelect = { if (saved == null) configuring = true else onToggle(true) },
                            modifier = Modifier.weight(1f).testTag(if (saved == null) "ai_byok_configure" else "ai_byok_toggle")
                        )
                        if (saved != null) {
                            AiModeConfigureButton({ configuring = true }, canChange, "ai_byok_configure")
                        }
                    }
                }
            }
            if (state.byokActive) {
                Text("测试会发送一条短消息，按服务商计费。", color = colors.muted, style = EcoSenseTypography.labelXs)
            }
            ConnectionMessage(state.connectionMessage)
            val testLabel = if (state.byokActive) "测试 API" else "测试模型"
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassDialogButton(testLabel, onTest, enabled = canChange && !state.busy && (state.byokActive || hasLocalModel),
                    modifier = Modifier.weight(1f).testTag("ai_test_connection"))
                GlassDialogButton("完成", onDismiss, Modifier.weight(1f), primary = true)
            }
        }
    }
}

@Composable
private fun AiModeConfigureButton(onClick: () -> Unit, enabled: Boolean, tag: String) {
    val colors = EcoSenseTheme.colors
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.padding(end = 3.dp).testTag(tag)) {
        Text("配置", color = if (enabled) colors.text else colors.muted, style = EcoSenseTypography.labelXs)
    }
}

@Composable
private fun AiModeRow(
    title: String,
    detail: String,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = EcoSenseTheme.colors
    Row(
        modifier.fillMaxWidth().heightIn(min = 58.dp)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled,
            colors = RadioButtonDefaults.colors(selectedColor = colors.text, unselectedColor = colors.muted))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = colors.text, style = EcoSenseTypography.stationCapsule)
            Text(detail, color = colors.muted, style = EcoSenseTypography.labelXs,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ByokConfigurationDialog(
    state: AiAdvisorState,
    canChange: Boolean,
    onSave: (String, String, String) -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit
) {
    val colors = EcoSenseTheme.colors
    val saved = state.byokSettings
    val defaults = ByokSettings.DeepSeek
    var address by rememberSaveable(saved?.baseUrl) { mutableStateOf(saved?.baseUrl ?: defaults.baseUrl) }
    var model by rememberSaveable(saved?.model) { mutableStateOf(saved?.model ?: defaults.model) }
    var apiKey by remember(saved) { mutableStateOf("") }
    var attempted by remember { mutableStateOf(false) }

    GlassDialog("配置 API 连接", onBack) {
        if (address != defaults.baseUrl || model != defaults.model) {
            TextButton(onClick = {
                address = defaults.baseUrl
                model = defaults.model
                apiKey = ""
            }, enabled = canChange, modifier = Modifier.align(Alignment.End).testTag("ai_byok_deepseek")) {
                Text("填入 DeepSeek 默认值", color = if (canChange) colors.text else colors.muted)
            }
        }
        OutlinedTextField(address, { address = it.take(512) }, Modifier.fillMaxWidth().testTag("ai_byok_base"),
            label = { Text("HTTPS Base URL") }, enabled = canChange, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
        OutlinedTextField(model, { model = it.take(160) }, Modifier.fillMaxWidth().testTag("ai_byok_model"),
            label = { Text("模型 ID") }, enabled = canChange, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii))
        OutlinedTextField(apiKey, { apiKey = it.take(512) }, Modifier.fillMaxWidth().testTag("ai_byok_key"),
            label = { Text("API Key") }, enabled = canChange, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false))
        if (attempted) ConnectionMessage(state.connectionMessage)
        if (saved != null) {
            TextButton(onClick = { attempted = true; apiKey = ""; onClear() }, enabled = canChange,
                modifier = Modifier.align(Alignment.End).testTag("ai_byok_clear")) {
                Text("清除配置", color = colors.muted, style = EcoSenseTypography.labelXs)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassDialogButton("返回", onBack, Modifier.weight(1f).testTag("ai_byok_back"))
            GlassDialogButton("保存并启用", {
                attempted = true
                val value = apiKey
                if (validApiKey(value.trim()) && runCatching { ByokSettings.parse(address, model) }.isSuccess) apiKey = ""
                onSave(address, model, value)
            }, enabled = canChange && address.isNotBlank() && model.isNotBlank() && apiKey.isNotBlank(), primary = true,
                modifier = Modifier.weight(1.35f).testTag("ai_byok_save"))
        }
    }
}

@Composable
private fun ConnectionMessage(message: String?) {
    if (message != null) {
        Text(message, color = EcoSenseTheme.colors.muted, style = EcoSenseTypography.labelXs,
            modifier = Modifier.testTag("ai_connection_message"))
    }
}
