package com.ecosense.app.feature.monitor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.ecosense.app.core.data.preferences.MAX_CAPTURE_DURATION_SEC
import com.ecosense.app.ui.theme.EcoSenseRadii
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import com.ecosense.app.ui.theme.glassActiveLens
import com.ecosense.app.ui.theme.flatGlassControl
import java.util.Locale

private val durationPresets = listOf(0, 10, 30, 60, 300, 1800)

@Composable
fun CalibrationSheet(
    isOpen: Boolean,
    includeNoiseSettings: Boolean,
    initialOffsetDb: Double,
    initialIsCalibrated: Boolean,
    initialAWeighting: Boolean,
    initialSampleRateHz: Int,
    initialDurationSec: Int,
    currentDbfs: Double?,
    isSaving: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (offsetDb: Double, isCalibrated: Boolean, aWeighting: Boolean, sampleRateHz: Int, durationSec: Int) -> Unit
) {
    if (!isOpen) return

    val colors = EcoSenseTheme.colors
    var offsetFloat by remember(isOpen, initialOffsetDb) {
        mutableFloatStateOf(initialOffsetDb.toFloat().coerceIn(60f, 120f))
    }
    var calibrated by remember(isOpen, initialIsCalibrated) { mutableStateOf(initialIsCalibrated) }
    var aWeighting by remember(isOpen, initialAWeighting) { mutableStateOf(initialAWeighting) }
    var sampleRateHz by remember(isOpen, initialSampleRateHz) { mutableIntStateOf(initialSampleRateHz) }
    var durationSec by remember(isOpen, initialDurationSec) { mutableIntStateOf(initialDurationSec) }
    var customDuration by remember(isOpen, initialDurationSec) { mutableStateOf(initialDurationSec !in durationPresets) }
    var customSeconds by remember(isOpen, initialDurationSec) {
        mutableStateOf(initialDurationSec.takeIf { it > 0 }?.toString().orEmpty())
    }
    var localSaving by remember(isOpen) { mutableStateOf(false) }
    val effectiveSaving = isSaving || localSaving
    val chosenDuration = if (customDuration) customSeconds.toIntOrNull()?.takeIf { it in 1..MAX_CAPTURE_DURATION_SEC } else durationSec

    MonitorBottomSheet(
        tag = "calibration_sheet",
        spacing = 14.dp,
        busy = effectiveSaving,
        onDismiss = onDismiss
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (includeNoiseSettings) "声级校准与采样设置" else "采样设置",
                style = EcoSenseTypography.stationCapsule,
                color = colors.text
            )
            Box(
                modifier = Modifier
                    .flatGlassControl(cornerRadius = EcoSenseRadii.Pill, onSheet = true)
                    .clickable(role = Role.Button, onClick = onDismiss)
                    .padding(horizontal = 12.dp, vertical = 5.dp)
            ) {
                Text(text = "取消", style = EcoSenseTypography.labelXs, color = colors.muted)
            }
        }

        if (includeNoiseSettings) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "校准偏移量 CalibrationOffset",
                        style = EcoSenseTypography.labelXs,
                        color = colors.text
                    )
                    Text(
                        text = String.format(Locale.US, "+%.1f dB", offsetFloat),
                        style = EcoSenseTypography.tabularXs.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.text
                    )
                }
                Slider(
                    value = offsetFloat,
                    onValueChange = { offsetFloat = it },
                    valueRange = 60f..120f,
                    colors = SliderDefaults.colors(
                        thumbColor = colors.inverseBg,
                        activeTrackColor = colors.inverseBg,
                        inactiveTrackColor = colors.track
                    ),
                    modifier = Modifier.testTag("calibration_offset_slider")
                )
                if (currentDbfs != null && currentDbfs.isFinite()) {
                    Text(
                        text = String.format(
                            Locale.US,
                            "当前实时 dBFS：%.1f dBFS → 估测声级 %.1f dB",
                            currentDbfs,
                            currentDbfs + offsetFloat.toDouble()
                        ),
                        style = EcoSenseTypography.tabularXs,
                        color = colors.muted
                    )
                }
            }

            HorizontalDivider(color = colors.divider)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "已完成声级计对比校准", style = EcoSenseTypography.bodyMedium, color = colors.text)
                    Text(
                        text = "未开启时将持续标注“未校准传感器参考估测”",
                        style = EcoSenseTypography.labelXs,
                        color = colors.muted
                    )
                }
                Switch(
                    checked = calibrated,
                    onCheckedChange = { calibrated = it },
                    modifier = Modifier.testTag("calibration_is_calibrated_switch")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "A 计权数字滤波 dB(A)", style = EcoSenseTypography.bodyMedium, color = colors.text)
                    Text(
                        text = "关闭后输出未计权声压级 dB（按国标将返回暂无法评价）",
                        style = EcoSenseTypography.labelXs,
                        color = colors.muted
                    )
                }
                Switch(
                    checked = aWeighting,
                    onCheckedChange = { aWeighting = it },
                    modifier = Modifier.testTag("calibration_a_weighting_switch")
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text = "采样率", style = EcoSenseTypography.labelXs, color = colors.muted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(16000, 44100, 48000).forEach { rate ->
                        SelectableChip(
                            label = "$rate Hz",
                            selected = sampleRateHz == rate,
                            onClick = { sampleRateHz = rate }
                        )
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = "采集时长", style = EcoSenseTypography.labelXs, color = colors.muted)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                durationPresets.forEach { sec ->
                    SelectableChip(
                        label = when {
                            sec == 0 -> "连续"
                            sec >= 300 -> "${sec / 60} 分钟"
                            else -> "${sec}s"
                        },
                        selected = !customDuration && durationSec == sec,
                        onClick = { customDuration = false; durationSec = sec }
                    )
                }
                SelectableChip("自定义", customDuration) { customDuration = true }
            }
            if (customDuration) {
                OutlinedTextField(
                    value = customSeconds,
                    onValueChange = { if (it.length <= 5 && it.all(Char::isDigit)) customSeconds = it },
                    label = { Text("秒数 1–86400") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth().testTag("capture_custom_duration")
                )
            } else if (durationSec == 0) {
                Text("连续采集可手动停止。离开应用时会结束并保存记录。",
                    style = EcoSenseTypography.labelXs, color = colors.muted)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(CircleShape)
                .background(
                    if (effectiveSaving) colors.inverseBg.copy(alpha = 0.6f) else colors.inverseBg,
                    CircleShape
                )
                .clickable(enabled = !effectiveSaving && chosenDuration != null, role = Role.Button) {
                    val seconds = chosenDuration ?: return@clickable
                    localSaving = true
                    onSave(
                        if (includeNoiseSettings) offsetFloat.toDouble() else initialOffsetDb,
                        calibrated,
                        aWeighting,
                        sampleRateHz,
                        seconds
                    )
                }
                .padding(vertical = 12.dp)
                .testTag("calibration_save_btn"),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = when {
                    effectiveSaving -> "保存中..."
                    includeNoiseSettings -> "保存校准与采样配置"
                    else -> "保存采样设置"
                },
                style = EcoSenseTypography.bodyMedium,
                color = colors.inverseFg
            )
        }
    }
}

@Composable
private fun SelectableChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = EcoSenseTheme.colors
    Box(
        modifier = Modifier
            .then(
                if (selected) Modifier.glassActiveLens(CircleShape)
                else Modifier.flatGlassControl(cornerRadius = EcoSenseRadii.Pill, onSheet = true)
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            style = EcoSenseTypography.labelXs,
            color = if (selected) colors.text else colors.muted
        )
    }
}
