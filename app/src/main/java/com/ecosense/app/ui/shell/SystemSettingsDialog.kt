package com.ecosense.app.ui.shell

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.ecosense.app.BuildConfig
import com.ecosense.app.ui.theme.EcoSenseRadii
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import com.ecosense.app.ui.theme.flatGlassControl

internal const val FEEDBACK_EMAIL = "ewpaoltf@gmail.com"

@Composable
internal fun SystemSettingsDialog(
    onDismiss: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenAiConnection: () -> Unit,
    aiOnDevice: Boolean = false,
    aiByokAvailable: Boolean = false,
    aiModeLabel: String? = null,
    onFeedback: () -> Unit = {},
    onCheckUpdate: (() -> Unit)? = null
) {
    val colors = EcoSenseTheme.colors
    GlassDialog("系统设置", onDismiss) {
        SettingsLink("应用权限", "在 Android 中管理麦克风权限", "system_settings_permissions", onOpenPermissions)
        SettingsLink(
            if (aiOnDevice && !aiByokAvailable) "端侧 AI" else "AI 连接",
            aiModeLabel ?: when {
                aiByokAvailable -> "端侧模型与自带 API Key"
                aiOnDevice -> "模型配置与加载测试"
                else -> "内测凭证、连接测试和剩余用量"
            },
            "system_settings_ai", onOpenAiConnection
        )
        if (onCheckUpdate != null)
            SettingsLink("检查更新", "检查 GitHub 正式版本", "system_settings_update", onCheckUpdate)
        SettingsLink("反馈邮箱", FEEDBACK_EMAIL, "system_settings_feedback", onFeedback, Icons.Outlined.ContentCopy)
        HorizontalDivider(color = colors.divider)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Text("开发者名单", style = EcoSenseTypography.bodyMedium, color = colors.text)
            Text("ewpao", style = EcoSenseTypography.bodyMedium, color = colors.muted)
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("EcoSense 版本", style = EcoSenseTypography.bodyMedium, color = colors.text)
            Text(BuildConfig.VERSION_NAME, style = EcoSenseTypography.tabularXs, color = colors.muted)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            GlassDialogButton("完成", onDismiss, modifier = Modifier.testTag("system_settings_done"))
        }
    }
}

@Composable
private fun SettingsLink(
    title: String, hint: String, tag: String, onClick: () -> Unit,
    icon: ImageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight
) {
    val colors = EcoSenseTheme.colors
    Row(
        Modifier.fillMaxWidth().flatGlassControl(cornerRadius = EcoSenseRadii.MenuItem, onSheet = true)
            .heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick)
            .testTag(tag).padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = EcoSenseTypography.bodyMedium, color = colors.text)
            Text(hint, style = EcoSenseTypography.labelXs, color = colors.muted)
        }
        Icon(icon, null, Modifier.size(18.dp), tint = colors.muted)
    }
}
