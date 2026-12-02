package com.ecosense.app.feature.advisor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.ui.shell.GlassDialog
import com.ecosense.app.ui.shell.GlassDialogButton
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography

@Composable
internal fun GovernanceGuideDialog(
    factor: PollutionType,
    library: ReferenceLibrary,
    canAsk: Boolean,
    onAsk: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = EcoSenseTheme.colors
    var keyword by rememberSaveable(factor) { mutableStateOf("") }
    var selectedId by rememberSaveable(factor) { mutableStateOf<String?>(null) }
    val matches = remember(factor, library, keyword) { library.governance(factor, keyword) }
    val entry = matches.firstOrNull { it.id == selectedId } ?: matches.firstOrNull()
    GlassDialog("${factor.labelZh}治理助手", onDismiss) {
        OutlinedTextField(keyword, { keyword = it.take(80) }, Modifier.fillMaxWidth().testTag("governance_query"),
            label = { Text("筛选场景关键词") }, singleLine = true)
        if (entry == null) {
            Text("本地知识库暂无此因子和场景的治理方案。", color = colors.muted,
                style = EcoSenseTypography.bodyMedium, modifier = Modifier.testTag("governance_no_match"))
        } else {
            Column(Modifier.fillMaxWidth().heightIn(max = 340.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (matches.size > 1) {
                    matches.forEach { candidate ->
                        GlassDialogButton(candidate.scenarioTag, { selectedId = candidate.id }, primary = entry.id == candidate.id)
                    }
                }
                Text(entry.scenarioTag, color = colors.text, style = EcoSenseTypography.stationCapsule)
                Text("来源 · 本地治理资料", color = colors.muted, style = EcoSenseTypography.labelXs)
                entry.governanceSections().forEachIndexed { index, (heading, body) ->
                    HorizontalDivider(color = colors.divider)
                    Text(heading, color = colors.text, style = EcoSenseTypography.stationCapsule,
                        modifier = Modifier.testTag("governance_section_$index"))
                    Text(body, color = colors.text, style = EcoSenseTypography.bodyMedium)
                }
                Text("参考 · ${entry.standardRefs}", color = colors.muted, style = EcoSenseTypography.labelXs)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassDialogButton("关闭", onDismiss)
            if (entry != null && canAsk) GlassDialogButton("用端侧 AI 解释", { onAsk(governanceQuestion(entry.id, entry.title)) },
                primary = true, modifier = Modifier.testTag("governance_ask"))
        }
    }
}
