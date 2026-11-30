package com.ecosense.app.feature.monitor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ecosense.app.ui.theme.EcoSenseRadii
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import com.ecosense.app.ui.theme.glassCard
import java.util.Locale
import kotlin.math.abs

@Composable
fun ControlShellScreen(
    uiState: MonitorUiState,
    contentPadding: PaddingValues,
    onCommitThresholds: () -> Unit,
    onTogglePolicy: (id: String, enabled: Boolean) -> Unit,
    onUpdateDistance: (Double) -> Unit,
    modifier: Modifier = Modifier,
    onPreviewThresholds: (noiseDb: Double, lightLx: Double) -> Unit = { _, _ -> }
) {
    val colors = EcoSenseTheme.colors
    var noiseSlider by remember(uiState.noiseWarningThresholdDb) {
        mutableFloatStateOf(uiState.noiseWarningThresholdDb.toFloat().coerceIn(35f, 75f))
    }
    var lightSlider by remember(uiState.lightWarningThresholdLx) {
        mutableFloatStateOf(uiState.lightWarningThresholdLx.toFloat().coerceIn(5f, 60f))
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding)
            .padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 6.dp)) {
            Text(
                text = "控制与限值",
                style = EcoSenseTypography.pageTitle,
                color = colors.text
            )
            Text(
                text = "调节阈值将实时联动监测曲线与达标状态",
                style = EcoSenseTypography.labelXs,
                color = colors.muted,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        // Threshold Sliders Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glassCard(cornerRadius = EcoSenseRadii.ControlCard)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "噪声预警阈值 (GB 3096)",
                        style = EcoSenseTypography.labelXs,
                        color = colors.text
                    )
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.activeLens, CircleShape)
                            .padding(horizontal = 10.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = String.format(Locale.US, "%.0f dB(A)", noiseSlider),
                            style = EcoSenseTypography.tabularXs.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.text
                        )
                    }
                }
                Slider(
                    value = noiseSlider,
                    onValueChange = {
                        noiseSlider = it
                        onPreviewThresholds(it.toDouble(), lightSlider.toDouble())
                    },
                    onValueChangeFinished = onCommitThresholds,
                    valueRange = 35f..75f,
                    colors = SliderDefaults.colors(
                        thumbColor = colors.inverseBg,
                        activeTrackColor = colors.inverseBg,
                        inactiveTrackColor = colors.track
                    ),
                    modifier = Modifier.testTag("slider_noise_threshold")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("35 dB 夜间安静", style = EcoSenseTypography.tabularXs, color = colors.muted)
                    Text("75 dB 工业边界", style = EcoSenseTypography.tabularXs, color = colors.muted)
                }
            }

            HorizontalDivider(color = colors.divider)

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "干扰光照度限值 (GB/T 35626)",
                        style = EcoSenseTypography.labelXs,
                        color = colors.text
                    )
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.activeLens, CircleShape)
                            .padding(horizontal = 10.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = String.format(Locale.US, "%.0f lx", lightSlider),
                            style = EcoSenseTypography.tabularXs.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.text
                        )
                    }
                }
                Slider(
                    value = lightSlider,
                    onValueChange = {
                        lightSlider = it
                        onPreviewThresholds(noiseSlider.toDouble(), it.toDouble())
                    },
                    onValueChangeFinished = onCommitThresholds,
                    valueRange = 5f..60f,
                    colors = SliderDefaults.colors(
                        thumbColor = colors.inverseBg,
                        activeTrackColor = colors.inverseBg,
                        inactiveTrackColor = colors.track
                    ),
                    modifier = Modifier.testTag("slider_light_threshold")
                )
            }
        }

        // Strategy Toggles Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glassCard(cornerRadius = EcoSenseRadii.ControlCard)
                .padding(horizontal = 20.dp, vertical = 10.dp)
        ) {
            Text(
                text = "自动联动策略",
                style = EcoSenseTypography.labelXs,
                color = colors.muted,
                modifier = Modifier.padding(top = 6.dp, bottom = 4.dp)
            )
            uiState.strategyToggles.forEachIndexed { idx, item ->
                if (idx > 0) HorizontalDivider(color = colors.divider)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(text = item.title, style = EcoSenseTypography.bodyMedium, color = colors.text)
                        Text(text = item.description, style = EcoSenseTypography.labelXs, color = colors.muted)
                    }
                    Switch(
                        checked = item.enabled,
                        onCheckedChange = { onTogglePolicy(item.id, it) },
                        modifier = Modifier.testTag("policy_switch_${item.id}")
                    )
                }
            }
        }

        // Point-Source Attenuation Preview Card (evaluated in MonitorViewModel via NoiseControlModel)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glassCard(cornerRadius = EcoSenseRadii.ControlCard)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "点声源距离衰减速算",
                    style = EcoSenseTypography.labelXs,
                    color = colors.text
                )
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.activeLens, CircleShape)
                        .padding(horizontal = 10.dp, vertical = 3.dp)
                ) {
                    val displayAttenuation = if (abs(uiState.controlAttenuationDb) < 0.05) {
                        0.0
                    } else {
                        uiState.controlAttenuationDb
                    }
                    Text(
                        text = String.format(Locale.US, "%.1f dB", displayAttenuation),
                        style = EcoSenseTypography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.text,
                        modifier = Modifier.testTag("control_attenuation_value")
                    )
                }
            }
            Text(
                text = "参考 1 m 处声源，按理想自由声场公式 ΔL = -20·lg(r₂/r₁) 估算（完整五类治理实验室将在 M3/M4 开放）",
                style = EcoSenseTypography.labelXs,
                color = colors.muted
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Slider(
                    value = uiState.controlDistanceMeters.toFloat().coerceIn(1f, 50f),
                    onValueChange = { onUpdateDistance(it.toDouble()) },
                    valueRange = 1f..50f,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("slider_control_distance"),
                    colors = SliderDefaults.colors(
                        thumbColor = colors.inverseBg,
                        activeTrackColor = colors.inverseBg,
                        inactiveTrackColor = colors.track
                    )
                )
                Text(
                    text = String.format(Locale.US, "%.0f m", uiState.controlDistanceMeters),
                    style = EcoSenseTypography.tabularXs.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.text
                )
            }
        }
    }
}
