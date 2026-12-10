package com.ecosense.app.ui.shell

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.ecosense.app.core.model.LIGHT_ZONE_LABELS
import com.ecosense.app.core.model.NOISE_ZONE_CODES
import com.ecosense.app.ui.theme.EcoSenseRadii
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import com.ecosense.app.ui.theme.flatGlassControl

private val noiseZoneLabels = (listOf("") + NOISE_ZONE_CODES).associateWith {
    if (it.isEmpty()) "未指定" else "$it 类"
}

@Composable
internal fun NoiseZoneSelector(
    code: String, onChoose: (String) -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, tag: String = "noise_zone"
) = EnvironmentZoneSelector("声环境功能区", noiseZoneLabels, code, onChoose, modifier, enabled, tag)

@Composable
internal fun LightZoneSelector(
    code: String, onChoose: (String) -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, tag: String = "light_zone"
) = EnvironmentZoneSelector("光环境分区", LIGHT_ZONE_LABELS, code, onChoose, modifier, enabled, tag)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EnvironmentZoneSelector(
    title: String, options: Map<String, String>, code: String, onChoose: (String) -> Unit,
    modifier: Modifier, enabled: Boolean, tag: String
) {
    val colors = EcoSenseTheme.colors
    var open by remember { mutableStateOf(false) }
    BackHandler(enabled = open) { open = false }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier.fillMaxWidth().flatGlassControl(cornerRadius = EcoSenseRadii.MenuItem, onSheet = true)
                .clickable(enabled = enabled, role = Role.Button) { open = !open }
                .testTag("${tag}_picker").padding(horizontal = 11.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, Modifier.weight(1f), color = colors.muted, style = EcoSenseTypography.labelXs)
            Text(options[code] ?: "未指定", color = colors.text, style = EcoSenseTypography.bodyMedium)
            Icon(
                if (open) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                null, Modifier.size(16.dp), tint = colors.muted
            )
        }
        if (open && enabled) {
            FlowRow(
                Modifier.fillMaxWidth().selectableGroup().testTag("${tag}_choices"),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                options.forEach { (option, label) ->
                    val selected = option == code
                    Text(
                        label,
                        modifier = Modifier.flatGlassControl(selected = selected, cornerRadius = EcoSenseRadii.Pill, onSheet = true)
                            .testTag("${tag}_${option.ifEmpty { "unset" }}")
                            .selectable(selected, role = Role.RadioButton) { open = false; onChoose(option) }
                            .padding(horizontal = 11.dp, vertical = 9.dp),
                        style = EcoSenseTypography.bodyMedium, color = colors.text
                    )
                }
            }
        }
    }
}
