package com.ecosense.app.feature.monitor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ecosense.app.R
import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.EvaluationStatus
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.ui.shell.LightZoneSelector
import com.ecosense.app.ui.shell.NoiseZoneSelector
import com.ecosense.app.ui.theme.EcoSenseRadii
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import com.ecosense.app.ui.theme.flatGlassControl
import com.ecosense.app.ui.theme.glassCard
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MonitorScreen(
    uiState: MonitorUiState,
    contentPadding: PaddingValues,
    onToggleDayPeriod: () -> Unit,
    onSelectChartMode: (ChartMode) -> Unit,
    onStartOrStop: () -> Unit,
    onOpenManualInput: () -> Unit,
    onOpenCalibration: () -> Unit,
    onSetNoiseZone: (String, String) -> Unit,
    onSetLightZone: (String, String) -> Unit,
    modifier: Modifier = Modifier,
    vibrationWindow: com.ecosense.app.core.physics.VibrationWindow? = null,
    experimentContent: @Composable () -> Unit = {}
) {
    val colors = EcoSenseTheme.colors
    val statusColor = statusColorFor(uiState.heroEvaluation.status)

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding)
            .padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = uiState.activePoint?.let { "地点 · ${it.name}" } ?: "未选择地点",
            style = EcoSenseTypography.labelXs,
            color = colors.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 6.dp).testTag("monitor_location")
        )

        // Frosted Glass Hero & Live 24h Trend Panel
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glassCard(cornerRadius = EcoSenseRadii.HeroCard)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val stdLabel = uiState.heroEvaluation.standardCode ?: when (uiState.activeFactor) {
                        PollutionType.NOISE -> "GB 3096"
                        PollutionType.LIGHT -> "GB/T 35626"
                        PollutionType.VIBRATION -> "GB 10070"
                        PollutionType.THERMAL -> "GB/T 18883"
                        PollutionType.ELECTROMAGNETIC -> "GB 8702"
                    }
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.activeLens, CircleShape)
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                            .semantics(mergeDescendants = true) {}
                            .testTag("hero_status_badge"),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(statusColor, CircleShape)
                        )
                        Text(
                            text = "${uiState.activeFactor.labelZh} · $stdLabel · ${uiState.heroEvaluation.status.labelZh}",
                            style = EcoSenseTypography.labelXs.copy(fontWeight = FontWeight.SemiBold),
                            color = statusColor,
                            maxLines = 1
                        )
                    }

                    val provenanceText = when (uiState.activeSource) {
                        DataSource.SENSOR -> "实测 SENSOR"
                        DataSource.MANUAL -> "手动 MANUAL"
                        DataSource.SIMULATION -> "模拟 SIMULATION"
                        null -> "暂无数据"
                    }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.activeLens, CircleShape)
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                            .semantics(mergeDescendants = true) {}
                            .testTag("hero_provenance_badge")
                    ) {
                        Text(
                            text = provenanceText,
                            style = EcoSenseTypography.labelXs,
                            color = colors.muted,
                            maxLines = 1
                        )
                    }

                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.activeLens, CircleShape)
                            .clickable(role = Role.Button, onClick = onToggleDayPeriod)
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                            .testTag("btn_day_period_toggle")
                    ) {
                        Text(
                            text = uiState.dayPeriod.labelZh,
                            style = EcoSenseTypography.labelXs,
                            color = colors.text,
                            maxLines = 1
                        )
                    }
                }

                // Uncalibrated caveat banner
                val caveatText = uiState.heroEvaluation.caveat ?: if (
                    uiState.activeFactor == PollutionType.NOISE &&
                    uiState.currentValue != null &&
                    !uiState.currentCalibrated
                ) {
                    stringResource(R.string.uncalibrated_noise_disclaimer)
                } else {
                    null
                }
                if (caveatText != null) {
                    Text(
                        text = caveatText,
                        style = EcoSenseTypography.labelXs,
                        color = colors.warn,
                        modifier = Modifier.testTag("hero_calibration_caveat")
                    )
                }

                // Clipping / AGC Anomaly Warning Pill
                if (uiState.clippingDetected || uiState.agcAnomalyDetected) {
                    val anomalyMsg = uiState.anomalyMessage ?: if (uiState.clippingDetected) {
                        "检测到输入削波，峰值可能被截断"
                    } else {
                        "检测到疑似 AGC 自动增益跳变，读数仅供参考"
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.alert.copy(alpha = 0.12f))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .semantics(mergeDescendants = true) {}
                            .testTag("hero_anomaly_badge")
                    ) {
                        Text(
                            text = anomalyMsg,
                            style = EcoSenseTypography.labelXs,
                            color = colors.alert
                        )
                    }
                }

                // Giant 54sp Value Readout
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    val formattedHero = uiState.currentValue?.let { formatHeroVal(uiState.activeFactor, it) } ?: "--"
                    Text(
                        text = formattedHero,
                        style = EcoSenseTypography.heroValue,
                        color = colors.text,
                        modifier = Modifier.testTag("hero_value")
                    )
                    Text(
                        text = uiState.currentUnit,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Normal,
                        color = colors.muted,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }

                // Margin / Standard Subtext
                val margin = uiState.heroEvaluation.margin
                val value = uiState.currentValue
                val subtext = if (margin != null && value != null && uiState.heroEvaluation.status != EvaluationStatus.UNABLE_TO_EVALUATE) {
                    val difference = "${formatHeroVal(uiState.activeFactor, abs(margin))} ${uiState.currentUnit}"
                    when {
                        margin > 0 -> "距离当前限值 $difference"
                        margin < 0 -> "超出当前限值 $difference"
                        else -> "达到当前限值"
                    }
                } else {
                    uiState.heroEvaluation.reason
                }
                Text(
                    text = subtext,
                    style = EcoSenseTypography.labelXs,
                    color = colors.muted
                )

                // Graceful Fallback Banner when Permission Denied or Hardware Missing
                if (!uiState.fallbackBannerMessage.isNullOrBlank()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(colors.activeLens)
                            .padding(12.dp)
                            .testTag("fallback_banner"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = uiState.fallbackBannerMessage,
                            style = EcoSenseTypography.labelXs,
                            color = colors.text
                        )
                        Box {
                            ActionChip(
                                label = "手动录入",
                                active = false,
                                tag = "fallback_btn_manual",
                                onClick = onOpenManualInput
                            )
                        }
                    }
                }

                uiState.activePoint?.let { point ->
                    val enabled = !uiState.isMonitoring && !uiState.isManagingLocations
                    when (uiState.activeFactor) {
                        PollutionType.NOISE -> NoiseZoneSelector(
                            point.noiseZoneCode, { onSetNoiseZone(point.id, it) }, enabled = enabled, tag = "monitor_zone"
                        )
                        PollutionType.LIGHT -> LightZoneSelector(
                            point.lightZoneCode, { onSetLightZone(point.id, it) }, enabled = enabled, tag = "monitor_light_zone"
                        )
                        else -> Unit
                    }
                }
                Text(
                    if (uiState.targetDurationSec == 0) "连续采集 · 手动停止" else "定时采集 · ${uiState.targetDurationSec} 秒",
                    style = EcoSenseTypography.labelXs, color = colors.muted,
                    modifier = Modifier.testTag("monitor_capture_duration")
                )

                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ActionChip(
                        label = if (uiState.isMonitoring) "停止" else "开始采集",
                        active = uiState.isMonitoring,
                        tag = "btn_start_stop",
                        onClick = onStartOrStop
                    )
                    ActionChip(
                        label = "录入",
                        active = false,
                        tag = "btn_manual_input",
                        onClick = onOpenManualInput
                    )
                    if (uiState.activeFactor == PollutionType.NOISE) {
                        ActionChip(
                            label = "校准",
                            active = false,
                            tag = "btn_calibration",
                            onClick = onOpenCalibration
                        )
                    }
                }
            }

            HorizontalDivider(color = colors.divider)

            val isNoise = uiState.activeFactor == PollutionType.NOISE
            val evaluatedLimit = uiState.heroEvaluation.limitMax
            val chartLimitValue = evaluatedLimit ?: when {
                isNoise && uiState.currentUnit == "dB(A)" -> uiState.noiseWarningThresholdDb
                uiState.activeFactor == PollutionType.LIGHT && uiState.currentUnit == "lx" -> uiState.lightWarningThresholdLx
                else -> null
            }
            val limitLabel = chartLimitValue?.let {
                val label = if (evaluatedLimit != null) "限值" else "预警"
                "$label ${formatHeroVal(uiState.activeFactor, it)} ${uiState.currentUnit}"
            }

            NoiseChart(
                chartMode = uiState.chartMode,
                trendSeries = uiState.trendSeries,
                waveformPreview = uiState.waveformPreview,
                supportsWaveform = isNoise,
                isMonitoring = uiState.isMonitoring,
                limitValue = chartLimitValue,
                limitLabel = limitLabel,
                onSelectMode = onSelectChartMode
            )

            // Session Stats Row
            val average = if (isNoise) uiState.leqValue else uiState.avgValue
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                StatCell(
                    label = if (isNoise) "Lmax" else "最大",
                    value = uiState.maxValue?.let { formatHeroVal(uiState.activeFactor, it) } ?: "--"
                )
                StatCell(
                    label = if (isNoise) "Lmin" else "最小",
                    value = uiState.minValue?.let { formatHeroVal(uiState.activeFactor, it) } ?: "--"
                )
                StatCell(
                    label = if (isNoise) "Leq" else "均值",
                    value = average?.let { formatHeroVal(uiState.activeFactor, it) } ?: "--"
                )
                StatCell(
                    label = "时长",
                    value = formatElapsed(uiState.elapsedSec)
                )
            }
        }
        if (uiState.activeFactor == PollutionType.VIBRATION) {
            VibrationAnalysisCard(vibrationWindow, uiState.isMonitoring)
        }
        PollutionDemoPanel(type = uiState.activeFactor)
        experimentContent()
    }
}

@Composable
private fun ActionChip(
    label: String,
    active: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    val colors = EcoSenseTheme.colors
    Box(
        modifier = Modifier
            .then(
                if (active) {
                    Modifier
                        .clip(CircleShape)
                        .background(colors.inverseBg, CircleShape)
                } else {
                    Modifier.flatGlassControl(cornerRadius = EcoSenseRadii.Pill)
                }
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .testTag(tag)
    ) {
        Text(
            text = label,
            style = EcoSenseTypography.labelXs.copy(fontWeight = FontWeight.SemiBold),
            color = if (active) colors.inverseFg else colors.text,
            maxLines = 1
        )
    }
}

@Composable
private fun StatCell(label: String, value: String) {
    val colors = EcoSenseTheme.colors
    Column(horizontalAlignment = Alignment.Start) {
        Text(text = label, style = EcoSenseTypography.labelXs, color = colors.muted)
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = EcoSenseTypography.tabularXs.copy(fontWeight = FontWeight.SemiBold),
            color = colors.text
        )
    }
}

@Composable
private fun statusColorFor(status: EvaluationStatus): Color {
    val colors = EcoSenseTheme.colors
    return when (status) {
        EvaluationStatus.COMPLIANT -> colors.ok
        EvaluationStatus.WARNING -> colors.warn
        EvaluationStatus.EXCEEDED -> colors.alert
        EvaluationStatus.UNABLE_TO_EVALUATE -> colors.unable
    }
}

private fun formatHeroVal(type: PollutionType, value: Double): String {
    return when (type) {
        PollutionType.NOISE -> String.format(Locale.US, "%.1f", value)
        PollutionType.LIGHT -> String.format(Locale.US, "%.0f", value)
        PollutionType.VIBRATION -> String.format(Locale.US, "%.2f", value)
        PollutionType.THERMAL -> String.format(Locale.US, "%.1f", value)
        PollutionType.ELECTROMAGNETIC -> String.format(Locale.US, "%.2f", value)
    }
}

private fun formatElapsed(sec: Int): String {
    val safe = sec.coerceAtLeast(0)
    val m = safe / 60
    val s = safe % 60
    return String.format(Locale.US, "%02d:%02d", m, s)
}
