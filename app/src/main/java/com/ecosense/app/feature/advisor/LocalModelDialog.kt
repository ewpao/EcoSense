package com.ecosense.app.feature.advisor

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ecosense.app.ui.shell.GlassDialog
import com.ecosense.app.ui.shell.GlassDialogButton
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import kotlinx.coroutines.launch

@Composable
internal fun LocalModelDialog(engine: PocketEngine, onDismiss: () -> Unit, canSwitch: Boolean) {
    val state by engine.models.state.collectAsStateWithLifecycle()
    val colors = EcoSenseTheme.colors
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf<String?>(null) }
    var importTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteTarget by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val model = LocalModelCatalog.byId(importTarget)
        importTarget = null
        if (uri != null && model != null) engine.models.import(model, uri)
    }
    val locked = loading != null || state.transfer != null
    fun dismiss() {
        if (loading == null) {
            engine.models.dismissMeteredConfirmation()
            onDismiss()
        }
    }
    val metered = LocalModelCatalog.byId(state.meteredModel)
    if (metered != null) {
        GlassDialog("使用流量下载？", engine.models::dismissMeteredConfirmation) {
            Text("${metered.name} · ${metered.sizeLabel}。当前是移动数据或其他计费网络，仅本次允许使用流量。",
                color = colors.text, style = EcoSenseTypography.bodyMedium,
                modifier = Modifier.testTag("local_model_metered_prompt"))
            state.message?.let { Text(it, color = colors.muted, style = EcoSenseTypography.labelXs) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassDialogButton("取消", engine.models::dismissMeteredConfirmation)
                GlassDialogButton("使用流量下载", { engine.models.download(metered, confirmedMetered = true) },
                    primary = true, modifier = Modifier.testTag("local_model_confirm_metered"))
            }
        }
        return
    }
    val pendingDelete = LocalModelCatalog.byId(deleteTarget)
    if (pendingDelete != null) {
        val cancel = { deleteTarget = null }
        GlassDialog("删除模型文件", cancel) {
            Text("删除 ${pendingDelete.name} 后可重新下载。测量记录和对话不会被删除。",
                color = colors.text, style = EcoSenseTypography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassDialogButton("取消", cancel)
                GlassDialogButton("删除", {
                    cancel()
                    scope.launch { engine.remove(pendingDelete) }
                }, primary = true)
            }
        }
        return
    }
    GlassDialog("配置端侧 AI", ::dismiss) {
        Text("当前模型：${LocalModelCatalog.byId(state.selected)?.name ?: "未启用"}",
            color = colors.text, style = EcoSenseTypography.bodyMedium, modifier = Modifier.testTag("local_model_selected"))
        Text("下载后点「使用」。下载大小不等于运行内存；下载过程中可返回本页查看。暂不支持断点续传。",
            color = colors.muted, style = EcoSenseTypography.labelXs)
        state.message?.let { Text(it, color = colors.text, style = EcoSenseTypography.labelXs,
            modifier = Modifier.testTag("local_model_message")) }
        LocalModelCatalog.models.forEach { model ->
            val installed = model.id in state.installed
            val selected = model.id == state.selected
            HorizontalDivider(color = colors.divider)
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(model.name, color = colors.text, style = EcoSenseTypography.bodyMedium)
                Text("${model.label} · ${model.sizeLabel}${if (selected) " · 使用中" else if (installed) " · 已下载" else ""}",
                    color = colors.muted, style = EcoSenseTypography.labelXs)
                if (state.transfer == model.id) {
                    LinearProgressIndicator(progress = { state.progress / 100f }, modifier = Modifier.fillMaxWidth())
                    Text("传输中 ${state.progress}%", color = colors.muted, style = EcoSenseTypography.labelXs)
                    TextButton(onClick = engine.models::cancel) { Text("取消传输") }
                } else if (!selected) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (installed) {
                            TextButton(enabled = !locked && canSwitch,
                                modifier = Modifier.testTag("local_model_use_${model.id}"), onClick = {
                                    loading = model.id
                                    scope.launch {
                                        try {
                                            engine.activate(model)
                                        } catch (failure: AiFailure) {
                                            engine.models.message(aiErrorMessage(failure.code))
                                        } finally {
                                            loading = null
                                        }
                                    }
                                }) { Text(if (loading == model.id) "加载中" else "使用") }
                            TextButton(onClick = { deleteTarget = model.id }, enabled = !locked && canSwitch) { Text("删除") }
                        } else {
                            TextButton(onClick = { engine.models.download(model) }, enabled = !locked,
                                modifier = Modifier.testTag("local_model_download_${model.id}")) { Text("下载") }
                            TextButton(onClick = {
                                importTarget = model.id
                                picker.launch(arrayOf("*/*"))
                            }, enabled = !locked) { Text("导入文件") }
                        }
                    }
                }
            }
        }
        GlassDialogButton("返回 AI 连接", ::dismiss, enabled = loading == null)
    }
}
