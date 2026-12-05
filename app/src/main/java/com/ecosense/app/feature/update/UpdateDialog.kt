package com.ecosense.app.feature.update

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ecosense.app.ui.shell.GlassDialog
import com.ecosense.app.ui.shell.GlassDialogButton
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography

@Composable
internal fun UpdateDialog(updater: AppUpdates, state: UpdateState, onDismiss: () -> Unit) {
    val colors = EcoSenseTheme.colors
    val context = LocalContext.current
    val close = {
        when (state) {
            is UpdateState.Downloading -> Unit
            is UpdateState.Ready -> { updater.discardDownload(); onDismiss() }
            else -> { updater.dismiss(); onDismiss() }
        }
    }
    GlassDialog(if (state is UpdateState.Offer) "发现 EcoSense 新版本" else "EcoSense 应用更新", close) {
        when (state) {
            is UpdateState.Offer -> {
                Text("v${state.update.version} · ${(state.update.asset.size + 999_999) / 1_000_000} MB",
                    color = colors.text, style = EcoSenseTypography.bodyMedium)
                if (state.update.notes.isNotBlank())
                    Text(state.update.notes, color = colors.text, style = EcoSenseTypography.bodyMedium)
                if (state.confirmMetered) {
                    state.message?.let { Text(it, color = colors.muted, style = EcoSenseTypography.labelXs) }
                    Text("当前使用手机流量或按量计费的网络，继续将消耗流量。",
                        color = colors.muted, style = EcoSenseTypography.labelXs)
                } else {
                    Text(state.message ?: "下载后需在 Android 安装器确认更新。",
                        color = colors.muted, style = EcoSenseTypography.labelXs)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassDialogButton("稍后", close)
                    GlassDialogButton(
                        if (state.confirmMetered) "继续下载" else "下载更新",
                        { updater.startDownload(confirmedMetered = state.confirmMetered) },
                        primary = true,
                        modifier = Modifier.testTag(if (state.confirmMetered) "app_update_metered_confirm" else "app_update_download")
                    )
                }
                ReleasePageFallback(context)
            }
            is UpdateState.Downloading -> {
                Text("正在下载：${state.progress}%", color = colors.text, style = EcoSenseTypography.bodyMedium)
                LinearProgressIndicator(progress = { state.progress / 100f }, modifier = Modifier.fillMaxWidth())
                GlassDialogButton("取消下载", updater::cancelDownload)
            }
            is UpdateState.Ready -> {
                Text(state.message ?: "已校验 v${state.update.version}，请在 Android 安装器确认更新。",
                    color = colors.text, style = EcoSenseTypography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassDialogButton("取消", close)
                    GlassDialogButton("安装更新", { updater.install(context) }, primary = true,
                        modifier = Modifier.testTag("app_update_install"))
                }
                ReleasePageFallback(context)
            }
            UpdateState.Checking -> {
                Text("正在检查正式版本…", color = colors.muted)
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            is UpdateState.Message -> {
                Text(state.text, color = colors.text, style = EcoSenseTypography.bodyMedium)
                var cannotOpenBrowser by remember { mutableStateOf(false) }
                if (cannotOpenBrowser) Text("请在浏览器打开 github.com/$UPDATE_REPO/releases/latest。", color = colors.muted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassDialogButton("知道了", close)
                    if (state.showReleaseLink) GlassDialogButton("查看发布页", {
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW,
                                Uri.parse("https://github.com/$UPDATE_REPO/releases/latest")))
                        } catch (_: ActivityNotFoundException) {
                            cannotOpenBrowser = true
                        }
                    })
                }
            }
            UpdateState.Idle -> GlassDialogButton("返回", close)
        }
    }
}

@Composable
private fun ReleasePageFallback(context: Context) {
    var unavailable by remember { mutableStateOf(false) }
    GlassDialogButton("打开发布页手动安装", {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(UPDATE_RELEASE_PAGE)))
        } catch (_: ActivityNotFoundException) {
            unavailable = true
        }
    })
    if (unavailable) {
        Text("请在浏览器打开 github.com/$UPDATE_REPO/releases/latest。",
            color = EcoSenseTheme.colors.muted, style = EcoSenseTypography.labelXs)
    }
}
