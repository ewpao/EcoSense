package com.ecosense.app.ui.shell

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.ecosense.app.core.model.MonitoringPoint
import com.ecosense.app.core.model.LIGHT_ZONE_LABELS
import com.ecosense.app.ui.theme.EcoSenseRadii
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import com.ecosense.app.ui.theme.frostedBackdrop
import com.ecosense.app.ui.theme.flatGlassControl
import com.ecosense.app.ui.theme.flatGlassButton
import com.ecosense.app.ui.theme.glassSheet
import com.ecosense.app.ui.theme.recordTileSurface

private data class LocationEditorRequest(val point: MonitoringPoint? = null)

internal data class ManagedLocationItem(
    val id: String, val title: String, val pointId: String?, val details: String, val experiment: Boolean = false
)

@Composable
internal fun EcoSenseDrawer(
    isOpen: Boolean,
    points: List<MonitoringPoint>,
    activeSiteId: String?,
    isDarkTheme: Boolean,
    isManagingLocations: Boolean,
    onDismiss: () -> Unit,
    onSelectSite: (MonitoringPoint) -> Unit,
    onSaveLocation: (id: String?, name: String, noiseZone: String, lightZone: String, onSaved: () -> Unit) -> Unit,
    onDeleteLocation: (String) -> Unit,
    onToggleTheme: () -> Unit,
    locationItems: List<ManagedLocationItem>,
    selectedRecordId: String?,
    selectedExperimentId: String?,
    onAddRecord: (String, Boolean) -> Unit,
    onSelectRecord: (ManagedLocationItem) -> Unit,
    onRenameRecord: (ManagedLocationItem, String, () -> Unit) -> Unit,
    onDeleteRecord: (ManagedLocationItem) -> Unit,
    onOpenBatchDelete: () -> Unit,
    onOpenSettings: () -> Unit,
    onAppreciation: () -> Unit,
    onOpenCampusMap: (() -> Unit)? = null
) {
    if (!isOpen) return
    BackHandler(onBack = onDismiss)

    val colors = EcoSenseTheme.colors
    val drawerShape = RoundedCornerShape(topEnd = EcoSenseRadii.OverlaySheet, bottomEnd = EcoSenseRadii.OverlaySheet)
    var editor by remember { mutableStateOf<LocationEditorRequest?>(null) }
    var deleting by remember { mutableStateOf<MonitoringPoint?>(null) }
    var renamingRecord by remember { mutableStateOf<ManagedLocationItem?>(null) }
    var deletingRecord by remember { mutableStateOf<ManagedLocationItem?>(null) }
    val unassigned = remember(locationItems, points) {
        val knownPoints = points.mapTo(hashSetOf()) { it.id }
        locationItems.filter { it.pointId !in knownPoints }
    }
    val grouped = remember(locationItems) { locationItems.groupBy { it.pointId } }

    Row(
        Modifier.fillMaxSize().zIndex(20f)
            .frostedBackdrop(editor != null || deleting != null || renamingRecord != null || deletingRecord != null, 18.dp)
            .background(colors.scrim)
    ) {
        Box(Modifier.fillMaxWidth(0.86f).widthIn(max = 340.dp).fillMaxHeight()
            .glassSheet(drawerShape)) {
            Box(
                Modifier.matchParentSize().clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
            )
            Column(
                Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 16.dp).testTag("drawer_panel")
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "EcoSense",
                        modifier = Modifier.weight(1f),
                        style = EcoSenseTypography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.text
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.testTag("drawer_close")) {
                        Icon(Icons.Outlined.Close, "关闭侧边栏", tint = colors.text)
                    }
                }

                Row(
                    Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Text(
                        "地点", Modifier.weight(1f), color = colors.text,
                        style = EcoSenseTypography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                    )
                    if (onOpenCampusMap != null) DrawerRoundButton(
                        Icons.Outlined.Map, "校园地图", "drawer_campus_map",
                        onClick = onOpenCampusMap, enabled = !isManagingLocations
                    )
                    DrawerRoundButton(
                        Icons.Outlined.Add, "添加地点", "drawer_add_location",
                        onClick = { editor = LocationEditorRequest() }, enabled = !isManagingLocations
                    )
                    DrawerRoundButton(
                        Icons.Outlined.DeleteSweep, "批量删除", "drawer_batch_delete",
                        onClick = onOpenBatchDelete, enabled = locationItems.isNotEmpty() && !isManagingLocations
                    )
                }

                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (points.isEmpty()) {
                        Text(
                            "添加地点后可保存监测记录和实验结果。",
                            modifier = Modifier.fillMaxWidth().flatGlassControl(cornerRadius = EcoSenseRadii.MenuItem, onSheet = true)
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                            color = colors.muted, style = EcoSenseTypography.labelXs
                        )
                    }
                    points.forEach { point ->
                        key(point.id) {
                            DrawerLocationGroup(
                                point = point,
                                records = grouped[point.id].orEmpty(),
                                selected = point.id == activeSiteId,
                                selectedRecordId = selectedRecordId,
                                selectedExperimentId = selectedExperimentId,
                                enabled = !isManagingLocations,
                                onSelect = { onSelectSite(point) },
                                onAdd = { experimental -> onAddRecord(point.id, experimental) },
                                onEdit = { editor = LocationEditorRequest(point) },
                                onDelete = { deleting = point },
                                onSelectRecord = onSelectRecord,
                                onEditRecord = { renamingRecord = it },
                                onDeleteRecord = { deletingRecord = it }
                            )
                        }
                    }
                    if (unassigned.isNotEmpty()) {
                        Column(
                            Modifier.fillMaxWidth().flatGlassControl(cornerRadius = EcoSenseRadii.MenuItem, onSheet = true).padding(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text("未归属地点", Modifier.padding(6.dp), style = EcoSenseTypography.bodyMedium, color = colors.text)
                            var experimental by rememberSaveable { mutableStateOf(unassigned.all(ManagedLocationItem::experiment)) }
                            LocationRecords("unassigned", unassigned, selectedRecordId, selectedExperimentId,
                                !isManagingLocations, onSelectRecord, { renamingRecord = it }, { deletingRecord = it },
                                experimental) { experimental = it }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = colors.divider)
                Row(
                    Modifier.fillMaxWidth().padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    DrawerRoundButton(Icons.Outlined.Settings, "设置", "drawer_settings", onOpenSettings)
                    DrawerRoundButton(Icons.Outlined.FavoriteBorder, "赞赏", "drawer_appreciation", onAppreciation)
                    Spacer(Modifier.weight(1f))
                    DrawerRoundButton(
                        if (isDarkTheme) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                        if (isDarkTheme) "切换到纯白" else "切换到纯黑",
                        "drawer_theme_toggle", onToggleTheme
                    )
                }
            }
        }
        Box(
            Modifier.weight(1f).fillMaxHeight().clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
        )
    }

    editor?.let { request ->
        LocationEditor(
            point = request.point,
            isSaving = isManagingLocations,
            isDuplicate = { name -> points.any { it.id != request.point?.id && it.name.equals(name, ignoreCase = true) } },
            onDismiss = { editor = null },
            onSave = { name, noise, light -> onSaveLocation(request.point?.id, name, noise, light) { editor = null } }
        )
    }
    deleting?.let { point ->
        GlassDialog(title = "删除地点？", onDismiss = { deleting = null }) {
            Text("删除「${point.name}」后，已有监测记录和实验会保留到「未归属地点」。")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                GlassDialogButton("取消", { deleting = null })
                GlassDialogButton(
                    label = "删除",
                    onClick = { onDeleteLocation(point.id); deleting = null },
                    enabled = !isManagingLocations,
                    primary = true,
                    modifier = Modifier.testTag("location_confirm_delete")
                )
            }
        }
    }
    renamingRecord?.let { record ->
        val itemName = if (record.experiment) "实验" else "记录"
        val itemTag = if (record.experiment) "experiment" else "record"
        var title by remember(record.id) { mutableStateOf(record.title) }
        GlassDialog(title = "编辑${itemName}名称", onDismiss = { if (!isManagingLocations) renamingRecord = null }) {
            OutlinedTextField(
                value = title, onValueChange = { if (it.length <= 60) title = it },
                label = { Text("${itemName}名称") }, enabled = !isManagingLocations, singleLine = true,
                shape = RoundedCornerShape(EcoSenseRadii.MenuItem),
                modifier = Modifier.fillMaxWidth().testTag("${itemTag}_title_input")
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                GlassDialogButton("取消", { renamingRecord = null }, enabled = !isManagingLocations)
                GlassDialogButton(
                    label = "保存", primary = true, enabled = title.isNotBlank() && !isManagingLocations,
                    modifier = Modifier.testTag("${itemTag}_title_save"),
                    onClick = { onRenameRecord(record, title) { renamingRecord = null } }
                )
            }
        }
    }
    deletingRecord?.let { record ->
        val itemName = if (record.experiment) "实验" else "记录"
        val itemTag = if (record.experiment) "experiment" else "record"
        GlassDialog(title = "删除这${if (record.experiment) "项" else "条"}$itemName？", onDismiss = { deletingRecord = null }) {
            Text("将删除「${record.title}」及其${if (record.experiment) "参数与结果" else "采集读数"}。")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                GlassDialogButton("取消", { deletingRecord = null })
                GlassDialogButton(
                    label = "删除", primary = true, enabled = !isManagingLocations,
                    modifier = Modifier.testTag("${itemTag}_confirm_delete"),
                    onClick = { onDeleteRecord(record); deletingRecord = null }
                )
            }
        }
    }
}

@Composable
private fun DrawerRoundButton(
    icon: ImageVector, label: String, tag: String, onClick: () -> Unit, enabled: Boolean = true
) {
    val colors = EcoSenseTheme.colors
    IconButton(onClick, enabled = enabled, modifier = Modifier.size(44.dp).flatGlassButton(onSheet = true).testTag(tag)) {
        Icon(icon, label, Modifier.size(18.dp), tint = if (enabled) colors.text else colors.muted)
    }
}

@Composable
private fun DrawerLocationGroup(
    point: MonitoringPoint,
    records: List<ManagedLocationItem>,
    selected: Boolean,
    selectedRecordId: String?,
    selectedExperimentId: String?,
    enabled: Boolean,
    onSelect: () -> Unit,
    onAdd: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onSelectRecord: (ManagedLocationItem) -> Unit,
    onEditRecord: (ManagedLocationItem) -> Unit,
    onDeleteRecord: (ManagedLocationItem) -> Unit
) {
    val colors = EcoSenseTheme.colors
    var expanded by rememberSaveable(point.id) { mutableStateOf(selected) }
    var experiments by rememberSaveable(point.id) {
        mutableStateOf(records.isNotEmpty() && records.all(ManagedLocationItem::experiment))
    }
    val experimentCount = records.count(ManagedLocationItem::experiment)
    val itemName = if (experiments) "实验" else "记录"
    val itemTag = if (experiments) "experiment" else "record"
    Column(
        Modifier.fillMaxWidth().flatGlassControl(selected = selected, cornerRadius = EcoSenseRadii.MenuItem, onSheet = true)
            .padding(horizontal = 5.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { expanded = !expanded }, modifier = Modifier.size(32.dp)
                .testTag("location_expand_${point.id}")) {
                Icon(
                    if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                    if (expanded) "折叠地点内容" else "展开地点内容",
                    Modifier.size(17.dp), tint = colors.muted
                )
            }
            Column(
                Modifier.weight(1f).heightIn(min = 42.dp).testTag("site_item_${point.id}")
                    .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect)
                    .padding(vertical = 5.dp),
                verticalArrangement = Arrangement.Center
            ) {
                Text(point.name, style = EcoSenseTypography.bodyMedium, color = colors.text,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${records.size - experimentCount} 条监测 · $experimentCount 项实验",
                    color = colors.muted, style = EcoSenseTypography.labelXs)
            }
            IconButton(onClick = { onAdd(experiments) }, enabled = enabled, modifier = Modifier.size(36.dp)
                .testTag("location_add_${itemTag}_${point.id}")) {
                Icon(Icons.Outlined.Add, "为 ${point.name} 新增$itemName", Modifier.size(17.dp), tint = colors.text)
            }
            IconButton(onClick = onEdit, enabled = enabled, modifier = Modifier.size(36.dp)
                .testTag("location_edit_${point.id}")) {
                Icon(Icons.Outlined.Edit, "编辑 ${point.name}", Modifier.size(17.dp), tint = colors.muted)
            }
            IconButton(onClick = onDelete, enabled = enabled, modifier = Modifier.size(36.dp)
                .testTag("location_delete_${point.id}")) {
                Icon(Icons.Outlined.Delete, "删除 ${point.name}", Modifier.size(17.dp), tint = colors.muted)
            }
        }
        if (expanded) {
            LocationRecords(point.id, records, selectedRecordId, selectedExperimentId, enabled,
                onSelectRecord, onEditRecord, onDeleteRecord, experiments) { experiments = it }
        }
    }
}

@Composable
private fun LocationRecords(
    pointKey: String,
    items: List<ManagedLocationItem>,
    selectedRecordId: String?,
    selectedExperimentId: String?,
    enabled: Boolean,
    onSelect: (ManagedLocationItem) -> Unit,
    onEdit: (ManagedLocationItem) -> Unit,
    onDelete: (ManagedLocationItem) -> Unit,
    experiments: Boolean,
    onChangeMode: (Boolean) -> Unit
) {
    val visible = remember(items, experiments) { items.filter { it.experiment == experiments } }
    val colors = EcoSenseTheme.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        GlassDialogButton("监测记录", { onChangeMode(false) }, Modifier.weight(1f)
            .testTag("drawer_mode_records_$pointKey"), enabled = enabled, primary = !experiments)
        GlassDialogButton("实验结果", { onChangeMode(true) }, Modifier.weight(1f)
            .testTag("drawer_mode_experiments_$pointKey"), enabled = enabled, primary = experiments)
    }
    if (visible.isEmpty()) {
        Text(if (experiments) "暂无实验结果" else "暂无监测记录",
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            style = EcoSenseTypography.labelXs, color = colors.muted)
    } else key(experiments) {
        RecordChildren(visible, if (experiments) "实验" else "记录",
            if (experiments) "experiment" else "record", if (experiments) selectedExperimentId else selectedRecordId,
            enabled, onSelect, onEdit, onDelete)
    }
}

@Composable
internal fun RecordChildren(
    records: List<ManagedLocationItem>,
    itemName: String,
    itemTag: String,
    selectedRecordId: String?,
    enabled: Boolean,
    onSelect: (ManagedLocationItem) -> Unit,
    onEdit: (ManagedLocationItem) -> Unit,
    onDelete: (ManagedLocationItem) -> Unit
) {
    val colors = EcoSenseTheme.colors
    var visibleCount by rememberSaveable { mutableStateOf(20) }
    val visible = records.take(visibleCount)
    visible.forEach { record ->
        key(record.id) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp)
                    .recordTileSurface(selected = record.id == selectedRecordId)
                    .testTag("drawer_${itemTag}_surface_${record.id}"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    Modifier.weight(1f).clickable(enabled = enabled, role = Role.Button) { onSelect(record) }
                        .testTag("drawer_${itemTag}_${record.id}").padding(start = 9.dp, top = 8.dp, bottom = 8.dp)
                ) {
                    Text(record.title, style = EcoSenseTypography.bodyMedium, color = colors.text,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(record.details,
                        style = EcoSenseTypography.labelXs, color = colors.muted)
                }
                IconButton({ onEdit(record) }, Modifier.size(36.dp).testTag("${itemTag}_edit_${record.id}"), enabled) {
                    Icon(Icons.Outlined.Edit, "改名 ${record.title}", Modifier.size(16.dp), tint = colors.muted)
                }
                IconButton({ onDelete(record) }, Modifier.size(36.dp).testTag("${itemTag}_delete_${record.id}"), enabled) {
                    Icon(Icons.Outlined.Delete, "删除 ${record.title}", Modifier.size(16.dp), tint = colors.muted)
                }
            }
        }
    }
    if (records.size > visibleCount) {
        TextButton(onClick = { visibleCount += 20 }, modifier = Modifier.padding(start = 17.dp)) {
            Text("显示更多$itemName")
        }
    }
}

@Composable
private fun LocationEditor(
    point: MonitoringPoint?,
    isSaving: Boolean,
    isDuplicate: (String) -> Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String, String) -> Unit
) {
    val colors = EcoSenseTheme.colors
    var name by remember(point?.id) { mutableStateOf(point?.name.orEmpty()) }
    var lightZone by remember(point?.id) { mutableStateOf(point?.lightZoneCode.orEmpty()) }
    var showLightZones by remember { mutableStateOf(false) }
    val cleanName = name.trim()
    val duplicate = cleanName.isNotEmpty() && isDuplicate(cleanName)
    GlassDialog(
        title = if (point == null) "添加地点" else "编辑地点",
        onDismiss = { if (!isSaving) onDismiss() }
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = { if (it.length <= 40) name = it },
            label = { Text("地点名称") },
            singleLine = true,
            enabled = !isSaving,
            isError = duplicate,
            shape = RoundedCornerShape(EcoSenseRadii.MenuItem),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = colors.glassCardBgActive,
                unfocusedContainerColor = colors.glassCardBg,
                focusedBorderColor = colors.glassCardBorderActive,
                unfocusedBorderColor = colors.glassCardBorder
            ),
            supportingText = if (duplicate) ({ Text("已有同名地点") }) else null,
            modifier = Modifier.fillMaxWidth().testTag("location_name_input")
        )
        GlassDialogButton("光环境分区 · ${LIGHT_ZONE_LABELS[lightZone] ?: "未指定"}",
            { showLightZones = !showLightZones }, enabled = !isSaving,
            modifier = Modifier.fillMaxWidth().testTag("location_light_zone_picker"))
        if (showLightZones) {
            for ((code, label) in LIGHT_ZONE_LABELS) {
                GlassDialogButton(label, { lightZone = code; showLightZones = false }, primary = lightZone == code,
                    enabled = !isSaving, modifier = Modifier.fillMaxWidth().testTag("location_light_zone_${code.ifEmpty { "unset" }}"))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            GlassDialogButton("取消", onDismiss, enabled = !isSaving)
            GlassDialogButton(
                label = if (isSaving) "保存中…" else "保存",
                onClick = { onSave(cleanName, point?.noiseZoneCode.orEmpty(), lightZone) },
                enabled = cleanName.isNotEmpty() && !duplicate && !isSaving,
                primary = true,
                modifier = Modifier.testTag("location_save")
            )
        }
    }
}

@Composable
internal fun GlassDialogButton(
    label: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, primary: Boolean = false
) {
    val colors = EcoSenseTheme.colors
    val surface = if (primary) {
        Modifier.clip(CircleShape).background(if (enabled) colors.inverseBg else colors.track)
    } else {
        Modifier.flatGlassButton(CircleShape, onSheet = true)
    }
    Box(
        modifier.then(surface).heightIn(min = 44.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        val textColor = when {
            !enabled -> colors.muted
            primary -> colors.inverseFg
            else -> colors.text
        }
        Text(label, style = EcoSenseTypography.bodyMedium, color = textColor)
    }
}

@Composable
internal fun GlassDialog(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val colors = EcoSenseTheme.colors
    BackHandler(onBack = onDismiss)
    Box(Modifier.fillMaxSize().zIndex(21f)) {
        Box(
            Modifier.matchParentSize().background(colors.scrim).clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
        )
        Box(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().padding(20.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier.widthIn(max = 360.dp).fillMaxWidth()
                    .glassSheet(RoundedCornerShape(24.dp))
            ) {
                Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { } })
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(title, style = EcoSenseTypography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = colors.text)
                    content()
                }
            }
        }
    }
}

