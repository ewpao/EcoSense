package com.ecosense.app.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.ui.theme.EcoSenseRadii
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import com.ecosense.app.ui.theme.glassSheet

@Composable
internal fun PollutionFactorMenu(
    expanded: Boolean,
    selectedFactor: PollutionType,
    onDismiss: () -> Unit,
    onSelect: (PollutionType) -> Unit
) {
    if (!expanded) return
    val colors = EcoSenseTheme.colors
    val viewportHeight = LocalConfiguration.current.screenHeightDp.dp
    val maxHeight = (viewportHeight - 68.dp).coerceIn(128.dp, 306.dp)
    val offset = with(LocalDensity.current) { IntOffset(0, 47.dp.roundToPx()) }
    Popup(
        alignment = Alignment.TopCenter,
        offset = offset,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true)
    ) {
        // Padding around the surface leaves room for its shadow inside the popup window.
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                .width(184.dp).heightIn(max = maxHeight)
                .glassSheet(RoundedCornerShape(24.dp), surfaceOpacity = 0.94f)
                .verticalScroll(rememberScrollState())
                .padding(7.dp).selectableGroup().testTag("factor_glass_menu"),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            PollutionType.entries.forEach { factor ->
                val selected = factor == selectedFactor
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
                        .clip(RoundedCornerShape(EcoSenseRadii.MenuItem))
                        .then(if (selected) Modifier.background(colors.activeLens) else Modifier)
                        .testTag("factor_menu_${factor.name}")
                        .selectable(selected = selected, role = Role.RadioButton) { onSelect(factor) }
                        .padding(horizontal = 13.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(factor.labelZh, Modifier.weight(1f), color = colors.text, style = EcoSenseTypography.bodyMedium)
                    if (selected) {
                        Icon(Icons.Outlined.Check, null, Modifier.size(16.dp), tint = colors.text)
                    }
                }
            }
        }
    }
}
