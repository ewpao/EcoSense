package com.ecosense.app.feature.advisor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.ui.shell.GlassDialog
import com.ecosense.app.ui.shell.GlassDialogButton
import com.ecosense.app.ui.theme.EcoSenseRadii
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import com.ecosense.app.ui.theme.flatGlassControl
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun ConversationManagerDialog(
    state: AiAdvisorState,
    onOpen: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = EcoSenseTheme.colors
    var renaming by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var title by rememberSaveable { mutableStateOf("") }
    val renameItem = state.conversations.firstOrNull { it.id == renaming }
    val deleteItem = state.conversations.firstOrNull { it.id == deleting }
    when {
        renameItem != null -> GlassDialog("重命名对话", { renaming = null }) {
            OutlinedTextField(
                title, { title = it.take(60) }, label = { Text("对话名称") }, singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("advisor_conversation_name")
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassDialogButton("取消", { renaming = null })
                GlassDialogButton("保存", { onRename(renameItem.id, title); renaming = null },
                    enabled = title.isNotBlank(), primary = true)
            }
        }
        deleteItem != null -> GlassDialog("删除对话", { deleting = null }) {
            Text("删除「${deleteItem.title}」及其历史消息？", style = EcoSenseTypography.bodyMedium, color = colors.text)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassDialogButton("取消", { deleting = null })
                GlassDialogButton("删除", { onDelete(deleteItem.id); deleting = null },
                    primary = true, modifier = Modifier.testTag("advisor_confirm_delete_conversation"))
            }
        }
        else -> GlassDialog("对话管理", onDismiss) {
            if (state.historyLoading) {
                Text("正在读取历史对话…", style = EcoSenseTypography.bodyMedium, color = colors.muted)
            } else {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 330.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(state.conversations, key = AdvisorConversation::id) { item ->
                        val current = item.id == state.activeConversation
                        Row(
                            Modifier.fillMaxWidth().flatGlassControl(cornerRadius = EcoSenseRadii.MenuItem, selected = current, onSheet = true)
                                .padding(start = 12.dp, end = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                Modifier.weight(1f).clickable(role = Role.Button) { onOpen(item.id) }
                                    .padding(vertical = 10.dp).testTag("advisor_conversation_${item.id}")
                            ) {
                                Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = EcoSenseTypography.bodyMedium, color = colors.text)
                                val details = listOfNotNull(
                                    "当前".takeIf { current }, "${item.turns.size} 轮",
                                    item.updatedAt.takeIf { it > 0 }?.let(::conversationDate)
                                ).joinToString(" · ")
                                Text(details, style = EcoSenseTypography.labelXs, color = colors.muted)
                            }
                            IconButton(onClick = { title = item.title; renaming = item.id }, Modifier.size(42.dp)) {
                                Icon(Icons.Outlined.Edit, "重命名对话", tint = colors.text, modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = { deleting = item.id }, Modifier.size(42.dp)) {
                                Icon(Icons.Outlined.DeleteOutline, "删除对话", tint = colors.text, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
            GlassDialogButton("完成", onDismiss)
        }
    }
}

@Composable
internal fun ReferenceLibraryDialog(
    library: ReferenceLibrary,
    selectedArticle: String?,
    onSelect: (String?) -> Unit,
    onOpenOriginal: (String) -> Unit,
    onAsk: (ReferenceArticle) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = EcoSenseTheme.colors
    var factor by rememberSaveable { mutableStateOf<PollutionType?>(null) }
    val article = selectedArticle?.let { library[it] }
    if (article != null) {
        GlassDialog(article.title, onDismiss) {
            Text("${article.code} · ${article.publisher}", style = EcoSenseTypography.labelXs, color = colors.muted)
            Text(article.summary, style = EcoSenseTypography.bodyChat, color = colors.text,
                modifier = Modifier.testTag("advisor_article_content"))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassDialogButton("返回资料库", { onSelect(null) })
                if (article.url.isNotBlank()) GlassDialogButton("打开原文", { onOpenOriginal(article.url) })
            }
            GlassDialogButton("就这份资料提问", { onAsk(article) }, primary = true)
        }
        return
    }
    GlassDialog("资料库", onDismiss) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (choice in listOf<PollutionType?>(null) + PollutionType.entries) {
                Text(
                    choice?.labelZh ?: "全部",
                    Modifier.flatGlassControl(selected = choice == factor, cornerRadius = EcoSenseRadii.Pill, onSheet = true)
                        .clickable(role = Role.Button) { factor = choice }.padding(horizontal = 12.dp, vertical = 8.dp),
                    color = colors.text, style = EcoSenseTypography.labelXs
                )
            }
        }
        val articles = library.articles.filter { factor == null || it.factor == factor }
        if (articles.isEmpty()) Text("当前没有资料。", style = EcoSenseTypography.bodyMedium, color = colors.muted)
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 350.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            items(articles, key = ReferenceArticle::id) { item ->
                Column(
                    Modifier.fillMaxWidth().flatGlassControl(cornerRadius = EcoSenseRadii.MenuItem, onSheet = true)
                        .clickable(role = Role.Button) { onSelect(item.id) }
                        .testTag("advisor_reference_${item.id}").padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(item.title, style = EcoSenseTypography.bodyMedium, color = colors.text)
                    Text("${item.code} · ${item.publisher}", style = EcoSenseTypography.labelXs, color = colors.muted)
                }
            }
        }
        GlassDialogButton("完成", onDismiss)
    }
}

private fun conversationDate(time: Long): String = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault())
    .format(DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.ROOT))
