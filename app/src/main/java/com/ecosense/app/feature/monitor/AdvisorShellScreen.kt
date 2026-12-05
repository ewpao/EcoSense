package com.ecosense.app.feature.monitor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.ecosense.app.ui.theme.EcoSenseRadii
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import com.ecosense.app.ui.theme.flatGlassControl
import com.ecosense.app.ui.theme.glassCard
import com.ecosense.app.ui.theme.glassPill

@Composable
fun AdvisorShellScreen(
    uiState: MonitorUiState,
    contentPadding: PaddingValues,
    onClickChip: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding)
            .padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("chat_stream"),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            uiState.chatMessages.forEach { message ->
                AdvisorChatBubble(message.text, message.isUser)
            }
        }
        AdvisorPromptChips(onClickChip = onClickChip)
    }
}

@Composable
internal fun AdvisorChatBubble(
    text: String,
    isUser: Boolean,
    modifier: Modifier = Modifier,
    status: String? = null
) {
    val colors = EcoSenseTheme.colors
    if (isUser) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp), horizontalArrangement = Arrangement.End) {
            Text(
                text, Modifier.widthIn(max = 580.dp)
                    .glassPill(RoundedCornerShape(EcoSenseRadii.UserBubble), surfaceOpacity = 0.96f)
                    .padding(horizontal = 16.dp, vertical = 10.dp).then(modifier),
                style = EcoSenseTypography.bodyChat, color = colors.text
            )
        }
    } else {
        Column(
            Modifier.fillMaxWidth()
                .glassCard(cornerRadius = EcoSenseRadii.AssistantBubble)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(text, modifier, style = EcoSenseTypography.bodyChat, color = colors.text)
            if (status != null) Text(status, style = EcoSenseTypography.labelXs, color = colors.muted)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AdvisorPromptChips(onClickChip: (String) -> Unit) {
    val colors = EcoSenseTheme.colors
    val chips = listOf(
        "GB 3096 声环境限值" to "GB 3096 中 1 类声环境昼间和夜间限值分别是多少？适用条件是什么？",
        "低频隔振控制方案" to "空调外机的低频噪声和结构传声应如何排查与治理？",
        "电磁屏蔽与安全距" to "如何评估电磁屏蔽效果和距离？应记录哪些工频电磁场测量条件？"
    )
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        chips.forEach { (label, prompt) ->
            Box(
                Modifier.flatGlassControl(cornerRadius = EcoSenseRadii.Pill)
                    .clickable(role = Role.Button) { onClickChip(prompt) }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text(label, style = EcoSenseTypography.labelXs, color = colors.text)
            }
        }
    }
}
