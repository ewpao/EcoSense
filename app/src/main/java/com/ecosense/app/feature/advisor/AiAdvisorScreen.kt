package com.ecosense.app.feature.advisor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ecosense.app.core.model.DayPeriod
import com.ecosense.app.core.model.EvaluationStatus
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.feature.monitor.AdvisorChatBubble
import com.ecosense.app.ui.theme.EcoSenseRadii
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import com.ecosense.app.ui.theme.glassCard
import com.ecosense.app.ui.theme.glassPill

@Composable
internal fun AiAdvisorScreen(
    state: AiAdvisorState,
    padding: PaddingValues,
    references: ReferenceLibrary,
    onReference: (String) -> Unit,
    onPickRecords: () -> Unit,
    onEdit: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit
) {
    val colors = EcoSenseTheme.colors
    val focus = LocalFocusManager.current
    val turns = state.turns + listOfNotNull(state.active ?: state.partial)
    val listState = key(state.activeConversation) { rememberLazyListState() }
    LaunchedEffect(state.activeConversation, turns.size) {
        listState.scrollToItem(if (turns.isEmpty()) 0 else turns.lastIndex)
    }

    val direction = LocalLayoutDirection.current
    val start = padding.calculateStartPadding(direction)
    val end = padding.calculateEndPadding(direction)
    val bottomGap = padding.calculateBottomPadding()
    var composerHeightPx by remember { mutableIntStateOf(0) }
    val composerHeight = with(LocalDensity.current) { composerHeightPx.toDp() }.coerceAtLeast(46.dp)
    Box(
        Modifier.fillMaxSize().imePadding()
            .testTag("ai_advisor_screen")
    ) {
        LazyColumn(
            Modifier.fillMaxSize().testTag("chat_stream"),
            state = listState, verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(start = start, end = end, top = padding.calculateTopPadding() + 4.dp,
                bottom = composerHeight + bottomGap + 12.dp)
        ) {
            if (turns.isEmpty() && !state.historyLoading && (!state.configured || (!state.onDevice && !state.hasCredential))) item {
                val hint = if (!state.configured) "AI 模型暂不可用。" else "请在系统设置中配置 AI 连接。"
                Text(hint, Modifier.padding(horizontal = 6.dp), color = colors.muted, style = EcoSenseTypography.labelXs)
            }
            itemsIndexed(turns) { index, turn ->
                val pending = state.active === turn && index == turns.lastIndex
                val interrupted = state.partial === turn && index == turns.lastIndex
                AiConversationTurn(turn, pending, interrupted, references, onReference)
            }
        }

        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(composerHeight + bottomGap + 26.dp)
                .background(Brush.verticalGradient(
                    0f to Color.Transparent, 0.6f to colors.bg.copy(alpha = 0.67f), 1f to colors.bg
                ))
        )

        Column(
            Modifier.align(Alignment.BottomCenter).padding(start = start, end = end, bottom = bottomGap)
                .fillMaxWidth().onSizeChanged { composerHeightPx = it.height }.testTag("advisor_composer"),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (!state.conversationMatchesConnection) {
                Text("此对话属于另一 AI 连接。切回对应连接或新建对话继续。",
                    Modifier.padding(horizontal = 6.dp).testTag("ai_conversation_connection"),
                    style = EcoSenseTypography.labelXs, color = colors.muted)
            }
            state.message?.let {
                Text(it, Modifier.testTag("ai_turn_message").padding(horizontal = 6.dp),
                    style = EcoSenseTypography.labelXs, color = colors.muted)
            }

            val canEdit = !state.busy && !state.historyLoading && state.conversationMatchesConnection
            val canSend = state.draft.isNotBlank() && !state.connectionBusy && !state.historyLoading && state.conversationMatchesConnection
            Row(
                Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                ChatIcon(Icons.Outlined.Add,
                    if (state.hasAttachments || state.webSearchEnabled) "问询工具，已有设置" else "问询工具",
                    "ai_pick_records", canEdit, { focus.clearFocus(); onPickRecords() }, size = 46, solid = false,
                    marked = state.hasAttachments || state.webSearchEnabled)
                Row(
                    Modifier.weight(1f).heightIn(min = 46.dp).glassPill(RoundedCornerShape(24.dp), surfaceOpacity = 0.90f)
                        .padding(start = 15.dp, end = 5.dp, top = 4.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val textStyle = EcoSenseTypography.bodyChat.copy(color = colors.text)
                    BasicTextField(
                        value = state.draft, onValueChange = onEdit, enabled = canEdit,
                        textStyle = textStyle, cursorBrush = SolidColor(colors.text), maxLines = 4,
                        modifier = Modifier.weight(1f).testTag("ai_question"),
                        decorationBox = { field ->
                            Box(Modifier.padding(vertical = 5.dp)) {
                                if (state.draft.isEmpty()) Text(
                                    when {
                                        state.selectedExperimentIds.isNotEmpty() -> "询问所选实验"
                                        state.selectedIds.isNotEmpty() -> "询问所选记录"
                                        else -> "询问国标限值或降控建议"
                                    }, style = textStyle.copy(color = colors.muted),
                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                                field()
                            }
                        }
                    )
                    if (state.busy) ChatIcon(Icons.Outlined.Stop, "停止生成", "ai_stop", true, onStop)
                    else ChatIcon(
                        Icons.Outlined.ArrowUpward,
                        when {
                            state.retryable -> "重试"
                            !state.onDevice && state.selectedIds.isNotEmpty() -> "预览发送"
                            else -> "发送"
                        },
                        "ai_send", canSend, { focus.clearFocus(); onSend() }
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatIcon(
    icon: ImageVector, label: String, tag: String, enabled: Boolean, onClick: () -> Unit,
    size: Int = 36, solid: Boolean = true, marked: Boolean = false
) {
    val colors = EcoSenseTheme.colors
    val surface = if (solid) Modifier.background(colors.text.copy(alpha = if (enabled) 1f else 0.23f), CircleShape)
        else Modifier.glassPill(CircleShape, surfaceOpacity = 0.90f)
    Box(
        Modifier.size(size.dp).then(surface).testTag(tag)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, label, Modifier.size(21.dp), tint = if (solid) colors.bg else colors.text)
        if (marked) Box(Modifier.align(Alignment.TopEnd).padding(top = 7.dp, end = 7.dp)
            .size(6.dp).background(colors.text, CircleShape))
    }
}

@Composable
private fun AiConversationTurn(
    turn: AiTurn, pending: Boolean, interrupted: Boolean, references: ReferenceLibrary, onReference: (String) -> Unit
) {
    val colors = EcoSenseTheme.colors
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        AdvisorChatBubble(turn.question, isUser = true)
        if (turn.attachment.isNotEmpty()) {
            Column(Modifier.fillMaxWidth()
                .glassCard(cornerRadius = EcoSenseRadii.AssistantBubble).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("本机记录与评价", style = EcoSenseTypography.stationCapsule, color = colors.text)
                turn.attachment.forEach { AiRecordFacts(it, showLocalName = true) }
            }
        }
        if (turn.experimentAttachment.isNotEmpty()) {
            Column(Modifier.fillMaxWidth()
                .glassCard(cornerRadius = EcoSenseRadii.AssistantBubble).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("本机实验结果", style = EcoSenseTypography.stationCapsule, color = colors.text)
                turn.experimentAttachment.forEach {
                    Text(it.localTitle, style = EcoSenseTypography.bodyMedium, color = colors.text)
                    Text(experimentFacts(it.summary), style = EcoSenseTypography.labelXs, color = colors.muted)
                }
            }
        }
        AdvisorChatBubble(
            text = turn.reply.ifEmpty { if (turn.webSearch) "正在等待联网回复…" else "正在生成…" },
            isUser = false, modifier = Modifier.testTag("ai_reply"),
            status = if (interrupted) "未完成" else "生成中".takeIf { pending && turn.reply.isNotEmpty() }
        )
        if (turn.sourceIds.isNotEmpty()) AdvisorReferences(turn.sourceIds, references, onReference)
        if (turn.webSources.isNotEmpty()) AdvisorWebSources(turn.webSources)
        else if (turn.webSearch && !pending && !interrupted) {
            Text("本轮未返回网页引用", Modifier.padding(horizontal = 6.dp),
                style = EcoSenseTypography.labelXs, color = colors.muted)
        }
    }
}

@Composable
private fun AdvisorWebSources(links: List<AiWebSource>) {
    val colors = EcoSenseTheme.colors
    val uriHandler = LocalUriHandler.current
    var openFailed by remember(links) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp).testTag("ai_web_sources")) {
        Text("网页来源", style = EcoSenseTypography.stationCapsule, color = colors.text)
        for (link in links) {
            val url = webSourceUrl(link.url) ?: continue
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button) {
                openFailed = try {
                    uriHandler.openUri(url.toString())
                    false
                } catch (_: IllegalArgumentException) {
                    true
                }
            }.heightIn(min = 48.dp).padding(vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(link.title, style = EcoSenseTypography.bodyMedium, color = colors.text,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(url.host, style = EcoSenseTypography.labelXs, color = colors.muted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(16.dp), tint = colors.muted)
            }
        }
        if (openFailed) Text("无法打开网页。", style = EcoSenseTypography.labelXs, color = colors.muted)
    }
}

@Composable
internal fun AdvisorReferences(ids: List<String>, library: ReferenceLibrary, onOpen: (String) -> Unit) {
    val colors = EcoSenseTheme.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        ids.mapNotNull { library[it] }.forEach { article ->
            Text(
                "参考 · ${article.code} ${article.title}",
                Modifier.clickable(role = Role.Button) { onOpen(article.id) }.padding(vertical = 5.dp),
                style = EcoSenseTypography.labelXs, color = colors.muted
            )
        }
    }
}

@Composable
internal fun AiRecordFacts(attachment: AiAttachment, showLocalName: Boolean) {
    val colors = EcoSenseTheme.colors
    val record = attachment.summary
    val eval = record.evaluation
    val factor = PollutionType.entries.firstOrNull { it.name == record.factor }?.labelZh ?: record.factor
    val source = when (record.source) {
        "SENSOR" -> "传感器"
        "MANUAL" -> "手动录入"
        "EXCEL" -> "Excel 导入"
        else -> record.source
    }
    val period = DayPeriod.entries.firstOrNull { it.name == record.period }?.labelZh
    val status = EvaluationStatus.entries.firstOrNull { it.name == eval.status }?.labelZh ?: eval.status
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            if (showLocalName) listOfNotNull(record.ref, attachment.localTitle, attachment.localPlace).joinToString(" · ")
            else record.ref,
            style = EcoSenseTypography.bodyMedium, color = colors.text
        )
        Text(listOfNotNull(factor, record.metric, record.unit, source).joinToString(" · "),
            style = EcoSenseTypography.labelXs, color = colors.muted)
        Text(listOfNotNull("${record.sampleCount} 个读数", period, record.durationSec?.let { "${it} 秒" },
            if (record.calibrated) "已校准" else "未校准").joinToString(" · "),
            style = EcoSenseTypography.labelXs, color = colors.muted)
        val values = listOfNotNull(
            record.minimum?.let { "最小 ${formatAiNumber(it, record.unit)}" },
            record.maximum?.let { "最大 ${formatAiNumber(it, record.unit)}" },
            record.mean?.let { "均值 ${formatAiNumber(it, record.unit)}" },
            record.leq?.let { "等效声级 ${formatAiNumber(it, record.unit)}" }
        )
        if (values.isNotEmpty()) Text(values.joinToString(" · "), style = EcoSenseTypography.bodyMedium, color = colors.text)
        record.trend?.let { trend ->
            val ordering = if (trend.ordering == "sample_order") "按录入顺序" else "按记录时间"
            Text("${ordering}首末差 ${formatAiNumber(trend.firstToLast, record.unit)}",
                style = EcoSenseTypography.labelXs, color = colors.muted)
        }
        Text(listOfNotNull(status, eval.standard).joinToString(" · "), style = EcoSenseTypography.bodyMedium, color = colors.text)
        Text(eval.reason, style = EcoSenseTypography.labelXs, color = colors.muted)
        eval.caveat?.let { Text(it, style = EcoSenseTypography.labelXs, color = colors.muted) }
    }
}
