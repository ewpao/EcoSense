package com.ecosense.app.feature.campus

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.MonitoringPoint
import com.ecosense.app.core.model.MonitoringSession
import com.ecosense.app.core.physics.CampusCoordinate
import com.ecosense.app.core.physics.CampusNoiseMap
import com.ecosense.app.core.physics.CampusNoiseMap.Position
import com.ecosense.app.ui.shell.GlassDialogButton
import com.ecosense.app.ui.theme.EcoSenseRadii
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import com.ecosense.app.ui.theme.flatGlassControl
import com.ecosense.app.ui.theme.glassSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

private data class Layer(
    val type: String,
    val positions: List<Position>,
    val label: String,
    val holes: List<List<Position>> = emptyList(),
    val labelMinZoom: Float = 1f
)
private data class MapPin(val point: MonitoringPoint, val position: Position, val value: Double?)
private val supportedSources = listOf(DataSource.SENSOR, DataSource.MANUAL)

private fun org.json.JSONArray.positions() = List(length()) { index ->
    val pair = getJSONArray(index)
    CampusNoiseMap.project(CampusCoordinate(pair.getDouble(0), pair.getDouble(1)))
}

private fun readLayers(context: Context): List<Layer> = buildList {
    val osm = context.assets.open("maps/jdzu-osm.json").bufferedReader().use { JSONObject(it.readText()) }
    val features = osm.getJSONArray("features")
    repeat(features.length()) { index ->
        val feature = features.getJSONObject(index)
        add(Layer(
            feature.getString("layer"), feature.getJSONArray("coordinates").positions(), feature.optString("label"),
            labelMinZoom = feature.optDouble("labelMinZoom", 1.0).toFloat()
        ))
    }
    val buildings = context.assets.open("maps/jdzu-building-footprints.json").bufferedReader()
        .use { JSONObject(it.readText()).getJSONArray("features") }
    repeat(buildings.length()) { index ->
        val feature = buildings.getJSONObject(index)
        val rings = feature.getJSONArray("rings")
        val holes = (1 until rings.length()).map { rings.getJSONArray(it).positions() }
        add(Layer("building_detail", rings.getJSONArray(0).positions(), "", holes))
    }
}

@Composable
internal fun CampusMapDialog(
    points: List<MonitoringPoint>,
    records: List<MonitoringSession>,
    activePointId: String?,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSelect: (MonitoringPoint) -> Unit,
    onRecord: (MonitoringSession) -> Unit,
    onPlacement: (String?, String, CampusCoordinate, () -> Unit) -> Unit
) {
    val colors = EcoSenseTheme.colors
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val layers = remember(context) { runCatching { readLayers(context) }.getOrNull() }
    val boundary = layers?.firstOrNull { it.type == "campus" }?.positions.orEmpty()
    val mapped = remember(points, boundary) {
        points.mapNotNull { point ->
            val coordinate = CampusCoordinate(point.mapX, point.mapY)
            val position = CampusNoiseMap.project(coordinate)
            if (coordinate.isInViewport() && CampusNoiseMap.inside(position, boundary)) point to position else null
        }
    }
    val mappedIds = remember(mapped) { mapped.map { it.first.id }.toSet() }
    val eligible = remember(records, mappedIds) {
        records.filter { it.pointId in mappedIds && CampusNoiseMap.eligible(it) }
    }
    var source by rememberSaveable { mutableStateOf(DataSource.SENSOR) }
    var period by rememberSaveable { mutableStateOf(CampusNoiseMap.Period.ALL) }
    var afterDate by rememberSaveable { mutableStateOf<String?>(null) }
    var beforeDate by rememberSaveable { mutableStateOf<String?>(null) }
    var comparing by rememberSaveable { mutableStateOf(false) }
    val dates = remember(eligible, source) {
        eligible.filter { it.source == source }.map(CampusNoiseMap::day).distinct().sortedDescending()
    }
    val selectedAfter = dates.firstOrNull { it.toString() == afterDate } ?: dates.firstOrNull()
    val beforeDates = remember(dates, selectedAfter) { dates.filter { selectedAfter != null && it <= selectedAfter } }
    val selectedBefore = beforeDates.firstOrNull { it.toString() == beforeDate }
        ?: beforeDates.firstOrNull { it != selectedAfter } ?: beforeDates.firstOrNull()
    val after = remember(eligible, source, period, selectedAfter) {
        CampusNoiseMap.latestByPoint(eligible, selectedAfter, period, source)
    }
    val before = remember(eligible, source, period, selectedBefore, after) {
        CampusNoiseMap.comparableBaselines(eligible, selectedBefore, period, source, after)
    }
    val pins = remember(mapped, before, after, comparing) {
        mapped.map { (point, position) ->
            val value = if (comparing) CampusNoiseMap.difference(before[point.id], after[point.id])
                else after[point.id]?.leqValue
            MapPin(point, position, value)
        }
    }
    val samples = remember(pins, comparing) {
        if (comparing) emptyList() else pins.mapNotNull { pin ->
            pin.value?.let { CampusNoiseMap.Sample(pin.position, it) }
        }
    }
    val heat by produceState<List<CampusNoiseMap.HeatCell>>(emptyList(), samples, boundary) {
        value = emptyList()
        value = withContext(Dispatchers.Default) { CampusNoiseMap.heat(samples, boundary) }
    }

    var selectedId by rememberSaveable { mutableStateOf(activePointId) }
    val selected = pins.firstOrNull { it.point.id == selectedId }
    var placing by rememberSaveable { mutableStateOf(false) }
    var placementId by rememberSaveable { mutableStateOf<String?>(null) }
    var targetLongitude by rememberSaveable { mutableStateOf<Double?>(null) }
    var targetLatitude by rememberSaveable { mutableStateOf<Double?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    var placementError by rememberSaveable { mutableStateOf<String?>(null) }
    val target = targetLongitude?.let { lon -> targetLatitude?.let { CampusCoordinate(lon, it) } }

    fun startPlacement(existing: MonitoringPoint? = null, position: Position? = null) {
        val coordinate = position?.let(CampusNoiseMap::unproject)
        targetLongitude = coordinate?.longitude
        targetLatitude = coordinate?.latitude
        placementId = existing?.id
        name = existing?.name.orEmpty()
        placementError = null
        placing = true
    }
    fun pick(position: Position) {
        if (!CampusNoiseMap.inside(position, boundary)) {
            placementError = "请在校园边界内落针。"
            return
        }
        val coordinate = CampusNoiseMap.unproject(position)
        targetLongitude = coordinate.longitude
        targetLatitude = coordinate.latitude
        placementError = null
    }
    fun dismiss() {
        if (!busy) {
            if (placing) { placing = false; placementError = null }
            else onDismiss()
        }
    }

    Dialog(onDismissRequest = ::dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier.fillMaxSize().systemBarsPadding().imePadding().padding(horizontal = 12.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                Modifier.widthIn(max = 620.dp).fillMaxWidth().fillMaxHeight()
                    .glassSheet(RoundedCornerShape(EcoSenseRadii.OverlaySheet)).padding(16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("校园地图", style = EcoSenseTypography.pageTitle, color = colors.text)
                        Text("景德镇学院 · 浮梁大道 3 号", style = EcoSenseTypography.labelXs, color = colors.muted)
                    }
                    GlassDialogButton(if (placing) "取消" else "关闭", ::dismiss, enabled = !busy)
                }
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) mapContent@{
                    if (layers == null || boundary.isEmpty()) {
                        Text("离线底图不可用。仍可从侧栏选择自定义地点。", style = EcoSenseTypography.bodyMedium, color = colors.text)
                        return@mapContent
                    }

                    if (!placing) {
                        Row(
                            Modifier.fillMaxWidth().flatGlassControl(cornerRadius = EcoSenseRadii.ControlCard, onSheet = true)
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            MapMode("噪声热力图", !comparing, Modifier.weight(1f)) { comparing = false }
                            MapMode("治理前后", comparing, Modifier.weight(1f)) { comparing = true }
                        }
                    } else Text("点击地图放置「${name.ifBlank { "新地点" }}」",
                        style = EcoSenseTypography.stationCapsule, color = colors.text)

                    CampusCanvas(
                        layers = layers,
                        pins = pins,
                        cells = if (placing || comparing) emptyList() else heat,
                        pending = target?.takeIf { placing }?.let(CampusNoiseMap::project),
                        selectedId = selectedId,
                        comparing = comparing,
                        onTap = { position, hit ->
                            if (placing) pick(position)
                            else if (hit != null) { selectedId = hit; placementError = null }
                            else if (CampusNoiseMap.inside(position, boundary)) startPlacement(position = position)
                        },
                        onLongPress = { position ->
                            if (placing) pick(position)
                            else if (CampusNoiseMap.inside(position, boundary)) startPlacement(position = position)
                        }
                    )
                    Column(Modifier.align(Alignment.End), horizontalAlignment = Alignment.End) {
                        Text(
                            "© OpenStreetMap contributors · ODbL",
                            modifier = Modifier.clickable(role = Role.Button) {
                                uriHandler.openUri("https://www.openstreetmap.org/copyright")
                            }.padding(vertical = 3.dp),
                            style = EcoSenseTypography.labelXs, color = colors.muted
                        )
                        Text(
                            "新增楼栋轮廓：Qian Shi 等 · CC BY 4.0",
                            modifier = Modifier.clickable(role = Role.Button) {
                                uriHandler.openUri("https://doi.org/10.5281/zenodo.8174931")
                            }.padding(vertical = 3.dp),
                            style = EcoSenseTypography.labelXs, color = colors.muted
                        )
                        Text(
                            "查看校园导览参考",
                            modifier = Modifier.clickable(role = Role.Button) {
                                uriHandler.openUri("https://www.thepaper.cn/newsDetail_forward_27483255")
                            }.padding(vertical = 3.dp),
                            style = EcoSenseTypography.labelXs, color = colors.text
                        )
                    }
                    if (placing) {
                        placementError?.let { Text(it, style = EcoSenseTypography.labelXs, color = colors.alert) }
                        if (placementId == null) OutlinedTextField(
                            value = name, onValueChange = { name = it.take(40) }, singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("campus_point_name"),
                            label = { Text("地点名称", style = EcoSenseTypography.labelXs) },
                            textStyle = EcoSenseTypography.bodyMedium,
                            shape = RoundedCornerShape(EcoSenseRadii.MenuItem),
                            enabled = !busy
                        )
                        GlassDialogButton(
                            label = if (placementId == null) "保存新地点并切换" else "保存地图位置",
                            primary = true,
                            onClick = {
                                val coordinate = target ?: return@GlassDialogButton
                                if (points.any { it.id != placementId && it.name.equals(name.trim(), true) }) {
                                    placementError = "已有同名地点，请换一个名字。"
                                } else onPlacement(placementId, name.trim(), coordinate) {
                                    if (placementId != null) selectedId = placementId
                                    placing = false
                                }
                            },
                            enabled = !busy && target != null && name.isNotBlank(),
                            modifier = Modifier.testTag("campus_save_pin")
                        )
                        if (placementId != null) Text("移动地点后，原有记录仍归属于同一地点。",
                            style = EcoSenseTypography.labelXs, color = colors.muted)
                    } else {
                        Text(
                            if (comparing) "后减前：蓝色下降 · 灰色接近不变 · 橙色上升"
                            else "LAeq：蓝 35 → 绿 50 → 黄 65 → 红 80 dB(A)",
                            style = EcoSenseTypography.labelXs, color = colors.muted
                        )
                        val count = pins.count { it.value != null }
                        Text(
                            when {
                                comparing && count == 0 -> "暂无可比测点。需要同点、同来源、同采样时长及相同校准设置的两次记录。"
                                comparing -> "${count} 个可比点；请核对仪器和现场条件。差值不代表达标或因果判断。"
                                count == 0 -> "暂无符合筛选的 LAeq。标好地点并保存噪声记录后就会显示。"
                                heat.isEmpty() -> "${count} 个有效测点，覆盖不足，只显示测点。"
                                else -> "${count} 个有效测点。色块为覆盖内插值估算，不用于达标判断。"
                            }, style = EcoSenseTypography.labelXs, color = colors.muted
                        )
                        Column(
                            Modifier.fillMaxWidth().flatGlassControl(cornerRadius = EcoSenseRadii.Tile, onSheet = true).padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("筛选记录", style = EcoSenseTypography.stationCapsule, color = colors.text)
                            ChoiceRow("来源", supportedSources, source, { if (it == DataSource.SENSOR) "手机测量" else "录入／导入" }) {
                                source = it
                            }
                            ChoiceRow("时段", CampusNoiseMap.Period.entries, period, { it.label }) { period = it }
                            ChoiceRow(if (comparing) "治理后" else "日期", dates, selectedAfter, LocalDate::toString) {
                                afterDate = it.toString()
                            }
                            if (comparing) ChoiceRow("治理前", beforeDates, selectedBefore, LocalDate::toString) {
                                beforeDate = it.toString()
                            }
                        }
                        if (pins.isNotEmpty()) ChoiceRow("地图测点", pins.map { it.point }, selected?.point, MonitoringPoint::name) {
                            selectedId = it.id
                        }
                        if (selected != null) {
                            val point = selected.point
                            Text(point.name, style = EcoSenseTypography.stationCapsule, color = colors.text)
                            selected.value?.let { Text(if (comparing) String.format(Locale.ROOT, "%+.1f dB", it)
                                else String.format(Locale.ROOT, "LAeq %.1f dB(A)", it), style = EcoSenseTypography.tabularXs, color = colors.text) }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                GlassDialogButton("选择该地点", { onSelect(point) }, enabled = !busy, primary = true)
                                GlassDialogButton("移动标点", { startPlacement(point, selected.position) }, enabled = !busy)
                            }
                            if (comparing) before[point.id]?.let { record ->
                                GlassDialogButton("打开治理前记录", { onRecord(record) }, enabled = !busy)
                            }
                            after[point.id]?.let { record ->
                                GlassDialogButton(if (comparing) "打开治理后记录" else "查看原始记录",
                                    { onRecord(record) }, enabled = !busy)
                            }
                        }
                        ChoiceRow("关联已有地点", points.filter { it.id !in mappedIds }, null, MonitoringPoint::name) {
                            startPlacement(existing = it)
                        }
                        GlassDialogButton("在地图上新建地点", { startPlacement() }, enabled = !busy)
                        Text("校园示意图，数据覆盖可能不完整，请勿用于导航。", style = EcoSenseTypography.labelXs, color = colors.muted)
                    }
                }
            }
        }
    }
}

@Composable
private fun MapMode(label: String, selected: Boolean, modifier: Modifier, select: () -> Unit) {
    val colors = EcoSenseTheme.colors
    Box(
        modifier.flatGlassControl(selected = selected, cornerRadius = EcoSenseRadii.MenuItem, onSheet = true)
            .selectable(selected = selected, role = Role.Tab, onClick = select)
            .heightIn(min = 44.dp).padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, style = EcoSenseTypography.bodyMedium, color = if (selected) colors.text else colors.muted)
    }
}

@Composable
private fun <T> ChoiceRow(label: String, options: List<T>, selected: T?, display: (T) -> String, choose: (T) -> Unit) {
    val colors = EcoSenseTheme.colors
    var expanded by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1f), style = EcoSenseTypography.bodyMedium, color = colors.text)
        Box(Modifier.widthIn(max = 220.dp)) {
            val optionsAvailable = options.isNotEmpty()
            Text(
                selected?.let(display).orEmpty().ifBlank { if (optionsAvailable) "请选择" else "暂无" },
                modifier = Modifier.flatGlassControl(cornerRadius = EcoSenseRadii.MenuItem, onSheet = true)
                    .clickable(enabled = optionsAvailable, role = Role.Button) { expanded = true }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                style = EcoSenseTypography.bodyMedium, color = if (optionsAvailable) colors.text else colors.muted,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, containerColor = colors.glassSheetBg) {
                options.forEach { option ->
                    DropdownMenuItem(text = { Text(display(option), style = EcoSenseTypography.bodyMedium, color = colors.text) },
                        onClick = { expanded = false; choose(option) })
                }
            }
        }
    }
}

private val noiseStops = listOf(Color(0xff2862bd), Color(0xff22957c), Color(0xffd2a631), Color(0xffd44738))

private fun noiseColor(value: Double): Color {
    val scaled = ((value - 35.0) / 15.0).coerceIn(0.0, 3.0)
    val i = scaled.toInt().coerceAtMost(2)
    return androidx.compose.ui.graphics.lerp(noiseStops[i], noiseStops[i + 1], (scaled - i).toFloat())
}

private fun differenceColor(value: Double): Color =
    if (abs(value) < 0.5) Color(0xff6a737b)
    else if (value < 0) Color(0xff245fc2) else Color(0xffbc5c1d)

private data class MapTransform(val center: Offset, val scale: Float) {
    fun pixel(pos: Position) = center + Offset(
        ((pos.x - CampusNoiseMap.WIDTH_METERS / 2) * scale).toFloat(),
        ((pos.y - CampusNoiseMap.HEIGHT_METERS / 2) * scale).toFloat()
    )
    fun position(pixel: Offset) = Position(
        (pixel.x - center.x) / scale + CampusNoiseMap.WIDTH_METERS / 2,
        (pixel.y - center.y) / scale + CampusNoiseMap.HEIGHT_METERS / 2
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CampusCanvas(
    layers: List<Layer>,
    pins: List<MapPin>,
    cells: List<CampusNoiseMap.HeatCell>,
    pending: Position?,
    selectedId: String?,
    comparing: Boolean,
    onTap: (Position, String?) -> Unit,
    onLongPress: (Position) -> Unit
) {
    val colors = EcoSenseTheme.colors
    val dark = colors.isDark
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val transformable = rememberTransformableState { change, shift, _ ->
        zoom = (zoom * change).coerceIn(1f, 5f)
        pan = if (zoom > 1f) pan + shift else Offset.Zero
    }
    val currentTap by rememberUpdatedState(onTap)
    val currentLongPress by rememberUpdatedState(onLongPress)
    val currentPins by rememberUpdatedState(pins)
    val currentZoom by rememberUpdatedState(zoom)
    val currentPan by rememberUpdatedState(pan)
    fun transform(w: Float, h: Float, z: Float, p: Offset): MapTransform {
        val scale = min(w / CampusNoiseMap.WIDTH_METERS, h / CampusNoiseMap.HEIGHT_METERS).toFloat() * 0.98f * z
        val xLimit = (w * (z - 1f) / 2f).coerceAtLeast(0f)
        val yLimit = (h * (z - 1f) / 2f).coerceAtLeast(0f)
        return MapTransform(Offset(w / 2 + p.x.coerceIn(-xLimit, xLimit), h / 2 + p.y.coerceIn(-yLimit, yLimit)), scale)
    }
    Box(Modifier.fillMaxWidth().heightIn(max = 480.dp).aspectRatio(1.07f).clip(RoundedCornerShape(EcoSenseRadii.Tile))) {
        Canvas(Modifier.fillMaxSize().testTag("campus_map_canvas").semantics { contentDescription = "景德镇学院校园地图" }
            .transformable(transformable, canPan = { zoom > 1f })
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { tap ->
                        if (size.width == 0 || size.height == 0) return@detectTapGestures
                        val t = transform(size.width.toFloat(), size.height.toFloat(), currentZoom, currentPan)
                        val hit = currentPins.minByOrNull { (t.pixel(it.position) - tap).getDistance() }
                            ?.takeIf { (t.pixel(it.position) - tap).getDistance() <= 19.dp.toPx() }
                        currentTap(t.position(tap), hit?.point?.id)
                    },
                    onLongPress = { tap ->
                        val t = transform(size.width.toFloat(), size.height.toFloat(), currentZoom, currentPan)
                        if (t.scale > 0) currentLongPress(t.position(tap))
                    }
                )
            }
        ) {
            val t = transform(size.width, size.height, zoom, pan)
            drawRect(if (dark) Color(0xff16191c) else Color(0xffedf0ed))
            fun Layer.path(): Path = Path().apply {
                fillType = PathFillType.EvenOdd
                (listOf(positions) + holes).forEach { ring ->
                    ring.forEachIndexed { index, point ->
                        val pixel = t.pixel(point)
                        if (index == 0) moveTo(pixel.x, pixel.y) else lineTo(pixel.x, pixel.y)
                    }
                    if (type != "road") close()
                }
            }
            val campusPath = layers.first { it.type == "campus" }.path()
            drawPath(campusPath, if (dark) Color(0xff242b29) else Color(0xfff4f6ef))
            layers.filter { it.type == "road" }.forEach { layer ->
                drawPath(layer.path(), if (dark) Color(0xff4f5657) else Color(0xffc3bbad), style = Stroke(3.dp.toPx()))
                drawPath(layer.path(), if (dark) Color(0xff686f71) else Color(0xfffaf6ed), style = Stroke(2.dp.toPx()))
            }
            layers.filter { it.type != "campus" && it.type != "road" }
                .sortedBy { it.type != "building_detail" }.forEach { layer ->
                val layerColor = when (layer.type) {
                    "building" -> if (dark) Color(0xff55535a) else Color(0xffbdb5b5)
                    "building_detail" -> if (dark) Color(0xff424249) else Color(0xffd1caca)
                    "water" -> if (dark) Color(0xff305968) else Color(0xff88bfcd)
                    else -> if (dark) Color(0xff3e5b49) else Color(0xffa9c99c)
                }
                drawPath(layer.path(), layerColor)
                drawPath(layer.path(), layerColor.copy(alpha = 0.85f), style = Stroke(0.75.dp.toPx()))
            }
            clipPath(campusPath) {
                cells.forEach { cell ->
                    val pixel = t.pixel(Position(cell.x - cell.size / 2, cell.y - cell.size / 2))
                    val side = (cell.size * t.scale).toFloat()
                    drawRect(noiseColor(cell.value).copy(alpha = 0.42f), pixel, Size(side + 0.5f, side + 0.5f))
                }
            }
            drawPath(campusPath, Color(0xff61886d), style = Stroke(1.7.dp.toPx()))
            val scaleMeters = if (zoom >= 2.5f) 50 else 100
            val tickLength = scaleMeters * t.scale
            val tickX = 12.dp.toPx()
            val tickY = size.height - 14.dp.toPx()
            drawLine(colors.text, Offset(tickX, tickY), Offset(tickX + tickLength, tickY), 1.dp.toPx())
            drawLine(colors.text, Offset(tickX, tickY - 3.dp.toPx()), Offset(tickX, tickY + 3.dp.toPx()), 1.dp.toPx())
            drawLine(colors.text, Offset(tickX + tickLength, tickY - 3.dp.toPx()),
                Offset(tickX + tickLength, tickY + 3.dp.toPx()), 1.dp.toPx())
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 11.dp.toPx()
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            drawIntoCanvas { canvas ->
                textPaint.color = colors.text.toArgb()
                canvas.nativeCanvas.drawText("$scaleMeters m", tickX + tickLength / 2,
                    tickY - 5.dp.toPx(), textPaint)
                layers.filter { it.label.isNotEmpty() && zoom >= it.labelMinZoom }.forEach { layer ->
                    val loc = t.pixel(Position(
                        layer.positions.map { it.x }.average(), layer.positions.map { it.y }.average()
                    ))
                    textPaint.color = if (dark) android.graphics.Color.rgb(20, 31, 25) else android.graphics.Color.WHITE
                    textPaint.style = Paint.Style.STROKE
                    textPaint.strokeWidth = 2.dp.toPx()
                    canvas.nativeCanvas.drawText(layer.label, loc.x, loc.y, textPaint)
                    textPaint.color = if (dark) android.graphics.Color.rgb(216, 231, 223) else android.graphics.Color.rgb(38, 61, 49)
                    textPaint.style = Paint.Style.FILL
                    canvas.nativeCanvas.drawText(layer.label, loc.x, loc.y, textPaint)
                }
            }
            pins.sortedBy { it.point.id == selectedId }.forEach { pin ->
                val center = t.pixel(pin.position)
                val radius = if (pin.point.id == selectedId) 10.dp.toPx() else 7.dp.toPx()
                val color = pin.value?.let { if (comparing) differenceColor(it) else noiseColor(it) } ?: Color(0xff687d82)
                drawCircle(Color.White, radius + 2.dp.toPx(), center)
                drawCircle(color, radius, center)
            }
            pending?.let {
                val center = t.pixel(it)
                drawCircle(Color.White, 12.dp.toPx(), center)
                drawCircle(Color(0xff6236aa), 9.dp.toPx(), center, style = Stroke(3.dp.toPx()))
            }
        }
        Text("北 ↑", style = EcoSenseTypography.labelXs, color = colors.text, modifier = Modifier.align(Alignment.TopStart).padding(10.dp))
        pins.firstOrNull { it.point.id == selectedId }?.let { pin ->
            Text(pin.point.name, color = colors.text, maxLines = 1, style = EcoSenseTypography.labelXs,
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).widthIn(max = 180.dp)
                    .flatGlassControl(cornerRadius = EcoSenseRadii.MenuItem, onSheet = true)
                    .padding(horizontal = 10.dp, vertical = 5.dp))
        }
        Row(Modifier.align(Alignment.BottomEnd).padding(4.dp)) {
            GlassDialogButton("放大", { zoom = (zoom * 1.35f).coerceAtMost(5f) }, enabled = zoom < 5f)
            Spacer(Modifier.width(4.dp))
            GlassDialogButton("复位", { zoom = 1f; pan = Offset.Zero }, enabled = zoom > 1f)
        }
    }
}
