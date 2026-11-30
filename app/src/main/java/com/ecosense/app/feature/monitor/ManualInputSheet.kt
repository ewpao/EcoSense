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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.ecosense.app.core.model.DayPeriod
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.ui.theme.EcoSenseRadii
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import com.ecosense.app.ui.theme.glassActiveLens
import com.ecosense.app.ui.theme.glassCard

@Composable
fun ManualInputSheet(
    isOpen: Boolean,
    initialType: PollutionType,
    initialDayPeriod: DayPeriod,
    isSubmitting: Boolean = false,
    onDismiss: () -> Unit,
    onImport: (PollutionType, String, String, String) -> Unit,
    onAiImport: (PollutionType, String, String, String) -> Unit,
    onSubmit: (
        type: PollutionType,
        rawValueText: String,
        unit: String,
        metricSubType: String,
        dayPeriod: DayPeriod,
        calibrated: Boolean,
        frequencyBandHz: Double?,
        isIndoor: Boolean?,
        season: String?,
        isVerticalWindowPlane: Boolean?,
        title: String
    ) -> Unit
) {
    if (!isOpen) return

    val colors = EcoSenseTheme.colors
    var selectedType by remember(isOpen, initialType) { mutableStateOf(initialType) }
    var valueText by remember(isOpen) { mutableStateOf("") }
    var recordTitle by remember(isOpen) { mutableStateOf("") }
    var selectedDayPeriod by remember(isOpen, initialDayPeriod) { mutableStateOf(initialDayPeriod) }
    var calibrated by remember(isOpen) { mutableStateOf(true) }
    var isVerticalWindow by remember(isOpen) { mutableStateOf(true) }
    var isIndoor by remember(isOpen) { mutableStateOf(true) }
    var season by remember(isOpen) { mutableStateOf("SUMMER") }
    var emfMetric by remember(isOpen) { mutableStateOf("EMF_E") }
    var emfFreqText by remember(isOpen) { mutableStateOf("50") }
    var validationError by remember(isOpen) { mutableStateOf<String?>(null) }
    var localSubmitting by remember(isOpen) { mutableStateOf(false) }
    val effectiveSubmitting = isSubmitting || localSubmitting

    val unitAndSubType: Pair<String, String> = when (selectedType) {
        PollutionType.NOISE -> "dB(A)" to "LAeq"
        PollutionType.LIGHT -> "lx" to if (isVerticalWindow) "ILLUMINANCE_V" else "ILLUMINANCE_H"
        PollutionType.VIBRATION -> "dB" to "VLZ"
        PollutionType.THERMAL -> "℃" to "AMBIENT_TEMP_INDOOR"
        PollutionType.ELECTROMAGNETIC -> when (emfMetric) {
            "EMF_H" -> "A/m" to "EMF_H"
            "EMF_B" -> "μT" to "EMF_B"
            "EMF_S_EQ" -> "W/m²" to "EMF_S_EQ"
            else -> "V/m" to "EMF_E"
        }
    }

    MonitorBottomSheet(
        tag = "manual_input_sheet",
        spacing = 12.dp,
        busy = effectiveSubmitting,
        onDismiss = onDismiss
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "录入数据",
                style = EcoSenseTypography.stationCapsule,
                color = colors.text
            )
            Box(
                modifier = Modifier
                    .glassCard(cornerRadius = EcoSenseRadii.Pill)
                    .clickable(role = Role.Button, onClick = onDismiss)
                    .padding(horizontal = 12.dp, vertical = 5.dp)
            ) {
                Text(text = "取消", style = EcoSenseTypography.labelXs, color = colors.muted)
            }
        }

        OutlinedTextField(
            value = recordTitle,
            onValueChange = { if (it.length <= 60) recordTitle = it },
            label = { Text("记录名称 · 选填") },
            singleLine = true, enabled = !effectiveSubmitting,
            shape = RoundedCornerShape(EcoSenseRadii.MenuItem),
            modifier = Modifier.fillMaxWidth().testTag("manual_record_title")
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(
                onClick = { onImport(selectedType, unitAndSubType.first, unitAndSubType.second, recordTitle) },
                enabled = !effectiveSubmitting,
                modifier = Modifier.glassCard(cornerRadius = EcoSenseRadii.Pill).testTag("manual_import_excel")
            ) { Text("导入 Excel") }
            TextButton(
                onClick = { onAiImport(selectedType, unitAndSubType.first, unitAndSubType.second, recordTitle) },
                enabled = !effectiveSubmitting,
                modifier = Modifier.glassCard(cornerRadius = EcoSenseRadii.Pill).testTag("manual_ai_import_excel")
            ) { Text("AI 分析导入") }
        }
        Text(
            "支持 .xlsx。标准导入识别「数值」列，表头或列位置不固定时可用 AI 分析导入。",
            style = EcoSenseTypography.labelXs, color = colors.muted
        )

        // PollutionType selector
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PollutionType.entries.forEach { t ->
                ManualChip(
                    label = t.labelZh,
                    selected = selectedType == t,
                    onClick = {
                        selectedType = t
                        if (t == PollutionType.LIGHT &&
                            selectedDayPeriod != DayPeriod.PRE_CURFEW &&
                            selectedDayPeriod != DayPeriod.CURFEW
                        ) {
                            selectedDayPeriod = DayPeriod.PRE_CURFEW
                        } else if ((t == PollutionType.NOISE || t == PollutionType.VIBRATION) &&
                            selectedDayPeriod != DayPeriod.DAYTIME &&
                            selectedDayPeriod != DayPeriod.NIGHTTIME
                        ) {
                            selectedDayPeriod = DayPeriod.DAYTIME
                        }
                    }
                )
            }
        }

        OutlinedTextField(
            value = valueText,
            onValueChange = {
                valueText = it
                validationError = null
            },
            label = { Text("实测/仪器数值 (${unitAndSubType.first})") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("manual_value_input")
        )

        // Context toggles per physical domain
        when (selectedType) {
            PollutionType.LIGHT -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "居室窗外垂直面照度 Ev (GB/T 35626)",
                        style = EcoSenseTypography.labelXs,
                        color = colors.text
                    )
                    Switch(checked = isVerticalWindow, onCheckedChange = { isVerticalWindow = it })
                }
            }
            PollutionType.THERMAL -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "室内环境 (GB/T 18883)",
                        style = EcoSenseTypography.labelXs,
                        color = colors.text
                    )
                    Switch(checked = isIndoor, onCheckedChange = { isIndoor = it })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ManualChip(label = "夏季工况", selected = season == "SUMMER", onClick = { season = "SUMMER" })
                    ManualChip(label = "冬季工况", selected = season == "WINTER", onClick = { season = "WINTER" })
                }
            }
            PollutionType.ELECTROMAGNETIC -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "EMF_E" to "E (V/m)",
                        "EMF_H" to "H (A/m)",
                        "EMF_B" to "B (μT)",
                        "EMF_S_EQ" to "Seq (W/m²)"
                    ).forEach { (key, label) ->
                        ManualChip(label = label, selected = emfMetric == key, onClick = { emfMetric = key })
                    }
                }
                OutlinedTextField(
                    value = emfFreqText,
                    onValueChange = {
                        emfFreqText = it
                        validationError = null
                    },
                    label = { Text("频率 (Hz，如 50 或 2400000000)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manual_emf_freq_input")
                )
            }
            else -> Unit
        }

        // DayPeriod selector
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(text = "评价时段", style = EcoSenseTypography.labelXs, color = colors.muted)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DayPeriod.entries.forEach { period ->
                    ManualChip(
                        label = period.labelZh,
                        selected = selectedDayPeriod == period,
                        onClick = { selectedDayPeriod = period }
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "已使用计量检定外部仪器校准",
                style = EcoSenseTypography.labelXs,
                color = colors.text
            )
            Switch(checked = calibrated, onCheckedChange = { calibrated = it })
        }

        if (validationError != null) {
            Text(
                text = validationError!!,
                style = EcoSenseTypography.labelXs,
                color = colors.alert,
                modifier = Modifier.testTag("manual_error_text")
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(CircleShape)
                .background(
                    if (effectiveSubmitting) colors.inverseBg.copy(alpha = 0.6f) else colors.inverseBg,
                    CircleShape
                )
                .clickable(enabled = !effectiveSubmitting, role = Role.Button) {
                    if (effectiveSubmitting) return@clickable
                    val parsedVal = valueText.trim().toDoubleOrNull()
                    if (parsedVal == null || !parsedVal.isFinite()) {
                        validationError = "请输入有效的有限实数"
                        return@clickable
                    }
                    if (selectedType != PollutionType.THERMAL && parsedVal < 0.0) {
                        validationError = "${selectedType.labelZh}物理量数值不能为负"
                        return@clickable
                    }
                    val parsedFreq = if (selectedType == PollutionType.ELECTROMAGNETIC) {
                        val freq = emfFreqText.trim().toDoubleOrNull()
                        if (freq == null || !freq.isFinite() || freq <= 0.0) {
                            validationError = "请输入有效的正数频率 (Hz)"
                            return@clickable
                        }
                        freq
                    } else {
                        null
                    }
                    validationError = null
                    localSubmitting = true
                    onSubmit(
                        selectedType,
                        valueText,
                        unitAndSubType.first,
                        unitAndSubType.second,
                        selectedDayPeriod,
                        calibrated,
                        parsedFreq,
                        if (selectedType == PollutionType.THERMAL) isIndoor else null,
                        if (selectedType == PollutionType.THERMAL) season else null,
                        if (selectedType == PollutionType.LIGHT) isVerticalWindow else null,
                        recordTitle
                    )
                }
                .padding(vertical = 12.dp)
                .testTag("manual_save_btn"),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (effectiveSubmitting) "保存中..." else "保存手动记录",
                style = EcoSenseTypography.bodyMedium,
                color = colors.inverseFg
            )
        }
    }
}

@Composable
private fun ManualChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = EcoSenseTheme.colors
    Box(
        modifier = Modifier
            .then(
                if (selected) Modifier.glassActiveLens(CircleShape)
                else Modifier.glassCard(cornerRadius = EcoSenseRadii.Pill)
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
