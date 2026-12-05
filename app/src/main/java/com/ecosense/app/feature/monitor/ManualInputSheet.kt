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
import com.ecosense.app.core.model.LIGHT_ZONE_LABELS
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.ui.theme.EcoSenseRadii
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import com.ecosense.app.ui.theme.glassActiveLens
import com.ecosense.app.ui.theme.flatGlassControl

@Composable
fun ManualInputSheet(
    isOpen: Boolean,
    initialType: PollutionType,
    initialDayPeriod: DayPeriod,
    isSubmitting: Boolean = false,
    lightZone: String? = null,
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
        title: String,
        instrument: String,
        measurementSetup: String
    ) -> Unit
) {
    if (!isOpen) return

    val colors = EcoSenseTheme.colors
    var selectedType by remember(isOpen, initialType) { mutableStateOf(initialType) }
    var valueText by remember(isOpen) { mutableStateOf("") }
    var recordTitle by remember(isOpen) { mutableStateOf("") }
    var selectedDayPeriod by remember(isOpen, initialDayPeriod) {
        mutableStateOf(if (initialType == PollutionType.LIGHT && initialDayPeriod !in lightPeriods)
            DayPeriod.UNSPECIFIED else initialDayPeriod)
    }
    var calibrated by remember(isOpen) { mutableStateOf(true) }
    var isVerticalWindow by remember(isOpen) { mutableStateOf(false) }
    var isIndoor by remember(isOpen) { mutableStateOf(true) }
    var season by remember(isOpen) { mutableStateOf<String?>(null) }
    var wbgt by remember(isOpen) { mutableStateOf(false) }
    var calibratedExternal by remember(selectedType, wbgt) { mutableStateOf(false) }
    var workload by remember(isOpen) { mutableStateOf<String?>(null) }
    var contact by remember(isOpen) { mutableStateOf<Int?>(null) }
    var instrument by remember(isOpen) { mutableStateOf("") }
    var measurementSetup by remember(isOpen) { mutableStateOf("") }
    var emfMetric by remember(isOpen) { mutableStateOf("EMF_E") }
    var emfFreqText by remember(isOpen) { mutableStateOf("50") }
    var validationError by remember(isOpen) { mutableStateOf<String?>(null) }
    var localSubmitting by remember(isOpen) { mutableStateOf(false) }
    val effectiveSubmitting = isSubmitting || localSubmitting

    val unitAndSubType: Pair<String, String> = when (selectedType) {
        PollutionType.NOISE -> "dB(A)" to "LAeq"
        PollutionType.LIGHT -> "lx" to if (isVerticalWindow) "ILLUMINANCE_V" else "ILLUMINANCE_H"
        PollutionType.VIBRATION -> "dB" to "VLZ"
        PollutionType.THERMAL -> "℃" to when {
            wbgt -> "WBGT"
            isIndoor -> "AMBIENT_TEMP_INDOOR"
            else -> "AMBIENT_TEMP"
        }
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
                    .flatGlassControl(cornerRadius = EcoSenseRadii.Pill, onSheet = true)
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
                modifier = Modifier.flatGlassControl(cornerRadius = EcoSenseRadii.Pill, onSheet = true).testTag("manual_import_excel")
            ) { Text("导入 Excel") }
            TextButton(
                onClick = { onAiImport(selectedType, unitAndSubType.first, unitAndSubType.second, recordTitle) },
                enabled = !effectiveSubmitting,
                modifier = Modifier.flatGlassControl(cornerRadius = EcoSenseRadii.Pill, onSheet = true).testTag("manual_ai_import_excel")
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
                        if (t == PollutionType.LIGHT && selectedDayPeriod !in lightPeriods) {
                            selectedDayPeriod = DayPeriod.UNSPECIFIED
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
                Text("地点光环境分区 · ${LIGHT_ZONE_LABELS[lightZone] ?: "未指定"}",
                    style = EcoSenseTypography.labelXs, color = colors.muted)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isVerticalWindow) "居室窗外垂直面 Ev" else "水平照度 Eh",
                        style = EcoSenseTypography.labelXs,
                        color = colors.text
                    )
                    Switch(checked = isVerticalWindow, onCheckedChange = { isVerticalWindow = it },
                        modifier = Modifier.testTag("manual_light_vertical"))
                }
            }
            PollutionType.THERMAL -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ManualChip("环境气温", !wbgt, { wbgt = false })
                    ManualChip("仪器 WBGT", wbgt, { wbgt = true }, Modifier.testTag("manual_thermal_wbgt"))
                }
                if (wbgt) {
                    Text("录入专业仪器的 WBGT 读数。可补充已确定的劳动强度与接触时间率。",
                        style = EcoSenseTypography.labelXs, color = colors.muted)
                    Text("劳动强度", style = EcoSenseTypography.labelXs, color = colors.muted)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (grade in listOf("I", "II", "III", "IV")) {
                            ManualChip("$grade 级", workload == grade, { workload = grade.takeUnless { it == workload } })
                        }
                    }
                    Text("接触时间率", style = EcoSenseTypography.labelXs, color = colors.muted)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (percent in listOf(25, 50, 75, 100)) {
                            ManualChip("$percent%", contact == percent, { contact = percent.takeUnless { it == contact } })
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("室内环境 (GB/T 18883)", style = EcoSenseTypography.labelXs, color = colors.text)
                        Switch(checked = isIndoor, onCheckedChange = { isIndoor = it })
                    }
                    if (isIndoor) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ManualChip("夏季工况", season == "SUMMER", { season = "SUMMER".takeUnless { it == season } })
                        ManualChip("冬季工况", season == "WINTER", { season = "WINTER".takeUnless { it == season } })
                    }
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
        if (selectedType != PollutionType.THERMAL) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(text = "评价时段", style = EcoSenseTypography.labelXs, color = colors.muted)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                (if (selectedType == PollutionType.LIGHT) lightPeriods else DayPeriod.entries).forEach { period ->
                    ManualChip(
                        label = period.labelZh,
                        selected = selectedDayPeriod == period,
                        onClick = { selectedDayPeriod = period }
                    )
                }
            }
        }

        val needsInstrument = selectedType == PollutionType.LIGHT || (selectedType == PollutionType.THERMAL && wbgt)
        if (selectedType == PollutionType.LIGHT || selectedType == PollutionType.THERMAL) {
            OutlinedTextField(instrument, { instrument = it.take(60) }, Modifier.fillMaxWidth(),
                label = { Text("仪器名称或型号 · 选填") }, singleLine = true, enabled = !effectiveSubmitting)
            OutlinedTextField(measurementSetup, { measurementSetup = it.take(120) }, Modifier.fillMaxWidth(),
                label = { Text("测点与测量条件 · 选填") }, singleLine = false, maxLines = 3, enabled = !effectiveSubmitting)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (needsInstrument) "读数来自已校准的专业仪器" else "已使用计量检定外部仪器校准",
                style = EcoSenseTypography.labelXs,
                color = colors.text
            )
            Switch(checked = if (needsInstrument) calibratedExternal else calibrated,
                onCheckedChange = { if (needsInstrument) calibratedExternal = it else calibrated = it },
                modifier = Modifier.testTag("manual_calibrated"))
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
                        if (selectedType == PollutionType.THERMAL) DayPeriod.UNSPECIFIED else selectedDayPeriod,
                        if (needsInstrument) calibratedExternal else calibrated,
                        parsedFreq,
                        if (selectedType == PollutionType.THERMAL && !wbgt) isIndoor else null,
                        if (selectedType != PollutionType.THERMAL) null
                        else if (!wbgt) season.takeIf { isIndoor }
                        else if (workload != null && contact != null) "GRADE_${workload}_${contact}" else null,
                        if (selectedType == PollutionType.LIGHT) isVerticalWindow else null,
                        recordTitle,
                        instrument.takeIf { selectedType == PollutionType.LIGHT || selectedType == PollutionType.THERMAL }.orEmpty(),
                        measurementSetup.takeIf { selectedType == PollutionType.LIGHT || selectedType == PollutionType.THERMAL }
                            .orEmpty().lineSequence().map(String::trim).filter(String::isNotEmpty).joinToString(" ")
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
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = EcoSenseTheme.colors
    Box(
        modifier = modifier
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

private val lightPeriods = listOf(DayPeriod.UNSPECIFIED, DayPeriod.PRE_CURFEW, DayPeriod.CURFEW)
