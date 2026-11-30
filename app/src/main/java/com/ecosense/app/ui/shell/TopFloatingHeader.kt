package com.ecosense.app.ui.shell

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.ui.theme.BackdropBlurSurface
import com.ecosense.app.ui.theme.EcoSenseRadii
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import com.ecosense.app.ui.theme.glassPill
import com.ecosense.app.ui.theme.glassSheet

private val HeaderButtonSize = 44.dp

internal data class AdvisorHeaderActions(
    val expanded: Boolean,
    val onExpandedChange: (Boolean) -> Unit,
    val onManage: () -> Unit,
    val onLibrary: () -> Unit,
    val onNew: () -> Unit,
    val canStart: Boolean
)

@Composable
internal fun TopFloatingHeader(
    activeFactor: PollutionType,
    statusColor: Color,
    factorMenuOpen: Boolean,
    onFactorMenuOpenChange: (Boolean) -> Unit,
    onOpenDrawer: () -> Unit,
    onSelectFactor: (PollutionType) -> Unit,
    showMonitorMenu: Boolean,
    monitorMenuOpen: Boolean,
    onMonitorMenuOpenChange: (Boolean) -> Unit,
    onOpenSampling: () -> Unit,
    onOpenExport: () -> Unit,
    showFactorPicker: Boolean = true,
    modifier: Modifier = Modifier,
    advisorActions: AdvisorHeaderActions? = null,
    analysisExport: (() -> Unit)? = null,
    analysisExportEnabled: Boolean = false
) {
    val colors = EcoSenseTheme.colors
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .height(HeaderButtonSize)
    ) {
        HeaderIconButton(
            label = "打开菜单",
            tag = "btn_drawer",
            onClick = onOpenDrawer,
            modifier = Modifier.align(Alignment.CenterStart)
        ) {
            Canvas(modifier = Modifier.size(20.dp)) {
                val strokePx = 1.9.dp.toPx()
                val yTop = size.height * (9f / 24f)
                val yBottom = size.height * (15f / 24f)
                drawLine(
                    color = colors.text,
                    start = Offset(size.width * (4f / 24f), yTop),
                    end = Offset(size.width * (20f / 24f), yTop),
                    strokeWidth = strokePx,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = colors.text,
                    start = Offset(size.width * (4f / 24f), yBottom),
                    end = Offset(size.width * (13.5f / 24f), yBottom),
                    strokeWidth = strokePx,
                    cap = StrokeCap.Round
                )
            }
        }

        val leftGutter = HeaderButtonSize + 7.dp
        val rightGutter = if (advisorActions == null) leftGutter else HeaderButtonSize * 2 + 7.dp
        val centeredPickerWidth = (maxWidth - rightGutter * 2).coerceAtLeast(0.dp)
        val compactAdvisorHeader = advisorActions != null && centeredPickerWidth < 122.dp
        val pickerLayout = if (compactAdvisorHeader) {
            Modifier.fillMaxWidth().padding(start = leftGutter, end = rightGutter)
        } else {
            Modifier.widthIn(max = centeredPickerWidth)
        }
        if (showFactorPicker) Box(
            Modifier.align(Alignment.Center).then(pickerLayout), contentAlignment = Alignment.Center
        ) {
            BackdropBlurSurface(
                modifier = Modifier
                    .height(40.dp)
                    .glassPill(CircleShape)
                    .testTag("btn_factor_picker")
                    .semantics { contentDescription = "切换物理污染因子" }
                    .clickable(role = Role.Button) { onFactorMenuOpenChange(!factorMenuOpen) },
                shape = CircleShape,
                blurRadius = 10.dp
            ) {
                Row(
                    modifier = Modifier
                        .height(40.dp)
                        .padding(horizontal = if (compactAdvisorHeader) 10.dp else 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(statusColor, CircleShape)
                    )
                    Text(
                        text = activeFactor.labelZh,
                        style = EcoSenseTypography.stationCapsule,
                        color = colors.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("header_factor_name")
                    )
                    Icon(
                        imageVector = Icons.Outlined.KeyboardArrowDown,
                        contentDescription = null,
                        tint = colors.muted,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            PollutionFactorMenu(
                expanded = factorMenuOpen,
                selectedFactor = activeFactor,
                onDismiss = { onFactorMenuOpenChange(false) },
                onSelect = { factor ->
                    onFactorMenuOpenChange(false)
                    onSelectFactor(factor)
                }
            )
        }

        if (showMonitorMenu) {
            Box(Modifier.align(Alignment.CenterEnd)) {
                HeaderIconButton(
                    label = "监测菜单",
                    tag = "btn_monitor_menu",
                    onClick = { onMonitorMenuOpenChange(!monitorMenuOpen) }
                ) {
                    Icon(Icons.Outlined.MoreHoriz, null, Modifier.size(20.dp), tint = colors.text)
                }
                if (monitorMenuOpen) {
                    HeaderActionMenu(
                        onDismiss = { onMonitorMenuOpenChange(false) },
                        actions = listOf(
                            Triple("采样设置", "monitor_menu_sampling", onOpenSampling),
                            Triple("导出 Excel", "monitor_menu_export", onOpenExport)
                        )
                    )
                }
            }
        }
        if (advisorActions != null) {
            Box(Modifier.align(Alignment.CenterEnd)) {
                BackdropBlurSurface(Modifier.height(HeaderButtonSize).glassPill(CircleShape), shape = CircleShape) {
                    Row {
                        Box(
                            Modifier.size(HeaderButtonSize).clip(CircleShape).testTag("btn_advisor_new")
                                .semantics { contentDescription = "新建对话" }
                                .clickable(enabled = advisorActions.canStart, role = Role.Button, onClick = advisorActions.onNew),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Outlined.EditNote, null, Modifier.size(22.dp),
                                tint = if (advisorActions.canStart) colors.text else colors.muted)
                        }
                        Box(
                            Modifier.size(HeaderButtonSize).clip(CircleShape).testTag("btn_advisor_menu")
                                .semantics { contentDescription = "问询菜单" }
                                .clickable(role = Role.Button) { advisorActions.onExpandedChange(!advisorActions.expanded) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Outlined.MoreHoriz, null, Modifier.size(20.dp), tint = colors.text)
                        }
                    }
                }
                if (advisorActions.expanded) {
                    HeaderActionMenu(
                        onDismiss = { advisorActions.onExpandedChange(false) },
                        actions = listOf(
                            Triple("对话管理", "advisor_menu_conversations", advisorActions.onManage),
                            Triple("资料库", "advisor_menu_library", advisorActions.onLibrary)
                        )
                    )
                }
            }
        }
        if (analysisExport != null) {
            HeaderIconButton(
                "导出 PDF 分析报告", "btn_analysis_pdf", analysisExport,
                Modifier.align(Alignment.CenterEnd), enabled = analysisExportEnabled
            ) {
                Icon(Icons.Outlined.PictureAsPdf, null, Modifier.size(20.dp),
                    tint = if (analysisExportEnabled) colors.text else colors.muted)
            }
        }
    }
}

@Composable
private fun HeaderIconButton(
    label: String,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    BackdropBlurSurface(
        modifier = modifier.size(HeaderButtonSize).glassPill(CircleShape).testTag(tag)
            .semantics { contentDescription = label }.clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        shape = CircleShape,
        blurRadius = 10.dp
    ) {
        Box(Modifier.size(HeaderButtonSize), contentAlignment = Alignment.Center) {
            content()
        }
    }
}

@Composable
private fun HeaderActionMenu(
    onDismiss: () -> Unit,
    actions: List<Triple<String, String, () -> Unit>>
) {
    val colors = EcoSenseTheme.colors
    val offset = with(LocalDensity.current) { IntOffset(0, (HeaderButtonSize + 7.dp).roundToPx()) }
    Popup(
        alignment = Alignment.TopEnd,
        offset = offset,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true)
    ) {
        Column(
            Modifier.padding(horizontal = 8.dp, vertical = 3.dp).width(176.dp)
                .glassSheet(RoundedCornerShape(24.dp), surfaceOpacity = 0.94f).padding(7.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            for ((label, tag, action) in actions) {
                Box(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp)
                        .clip(RoundedCornerShape(EcoSenseRadii.MenuItem)).testTag(tag)
                        .clickable(role = Role.Button) {
                            onDismiss()
                            action()
                        }.padding(horizontal = 13.dp, vertical = 8.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(label, style = EcoSenseTypography.bodyMedium, color = colors.text)
                }
            }
        }
    }
}
