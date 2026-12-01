package com.ecosense.app.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.ecosense.app.ui.theme.BackdropBlurSurface
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import com.ecosense.app.ui.theme.glassActiveLens
import com.ecosense.app.ui.theme.glassPill

enum class EcoSenseTab(val labelZh: String, val tag: String) {
    MONITOR("监测", "nav_monitor"),
    ANALYSIS("分析", "nav_analysis"),
    ADVISOR("问询", "nav_ask")
}

@Composable
fun BottomFloatingNav(
    activeTab: EcoSenseTab,
    onSelectTab: (EcoSenseTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = EcoSenseTheme.colors
    BackdropBlurSurface(
        modifier = modifier.fillMaxWidth().navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 16.dp).glassPill(CircleShape),
        shape = CircleShape
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(6.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            EcoSenseTab.entries.forEach { tab ->
                val selected = tab == activeTab
                val tint = if (selected) colors.text else colors.muted
                val interactions = remember { MutableInteractionSource() }
                val pressed by interactions.collectIsPressedAsState()
                Row(
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp)
                        .clip(CircleShape)
                        .then(if (selected) Modifier.glassActiveLens() else Modifier)
                        .background(if (pressed) colors.text.copy(alpha = 0.08f) else Color.Transparent, CircleShape)
                        .selectable(selected, interactionSource = interactions, indication = null, role = Role.Tab) {
                            onSelectTab(tab)
                        }.testTag(tab.tag),
                    horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        when (tab) {
                            EcoSenseTab.MONITOR -> Icons.Outlined.MonitorHeart
                            EcoSenseTab.ANALYSIS -> Icons.Outlined.Analytics
                            EcoSenseTab.ADVISOR -> Icons.Outlined.Forum
                        },
                        null, Modifier.size(18.dp), tint = tint
                    )
                    Text(tab.labelZh, style = EcoSenseTypography.bodyMedium, color = tint)
                }
            }
        }
    }
}
