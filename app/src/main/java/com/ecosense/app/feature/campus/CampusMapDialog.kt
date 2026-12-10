package com.ecosense.app.feature.campus

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ecosense.app.core.model.DataSource
import com.ecosense.app.core.model.MonitoringPoint
import com.ecosense.app.core.model.MonitoringSession
import com.ecosense.app.core.physics.CampusCoordinate
import com.ecosense.app.core.physics.CampusNoiseMap
import com.ecosense.app.core.physics.CampusNoiseMap.Position
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

private data class Layer(val type: String, val positions: List<Position>, val label: String)
private data class MapPin(val point: MonitoringPoint, val position: Position, val value: Double?)
private val supportedSources = listOf(DataSource.SENSOR, DataSource.MANUAL)

private fun readLayers(context: Context): List<Layer> {
    val json = context.assets.open("maps/jdzu-osm.json").bufferedReader().use { JSONObject(it.readText()) }
    val features = json.getJSONArray("features")
    return List(features.length()) { i ->
        val feature = features.getJSONObject(i)
        val coordinates = feature.getJSONArray("coordinates")
        Layer(feature.getString("layer"), List(coordinates.length()) { j ->
            val pair = coordinates.getJSONArray(j)
            CampusNoiseMap.project(CampusCoordinate(pair.getDouble(0), pair.getDouble(1)))
        }, feature.optString("label"))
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
        Surface(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text("景德镇学院", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text("校园地图 · 浮梁大道 3 号", style = MaterialTheme.typography.bodyMedium)
                    }
                    TextButton(onClick = ::dismiss, enabled = !busy) { Text(if (placing) "取消落针" else "关闭") }
                }

                if (layers == null || boundary.isEmpty()) {
                    Text("离线底图不可用。仍可从侧栏选择自定义地点。")
                    return@Column
                }

                if (!placing) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(!comparing, { comparing = false }, { Text("噪声热力图") })
                        FilterChip(comparing, { comparing = true }, { Text("治理前后") })
                    }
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
                } else Text("点击地图放置「${name.ifBlank { "新地点" }}」", fontWeight = FontWeight.SemiBold)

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
                TextButton(onClick = { uriHandler.openUri("https://www.openstreetmap.org/copyright") },
                    modifier = Modifier.align(Alignment.End)) {
                    Text("© OpenStreetMap contributors · ODbL", style = MaterialTheme.typography.labelSmall)
                }
                if (placing) {
                    placementError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (placementId == null) OutlinedTextField(
                        value = name, onValueChange = { name = it.take(40) }, singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("campus_point_name"),
                        label = { Text("地点名称") }, enabled = !busy
                    )
                    Button(
                        onClick = {
                            val coordinate = target ?: return@Button
                            if (points.any { it.id != placementId && it.name.equals(name.trim(), true) }) {
                                placementError = "已有同名地点，请换一个名字。"
                            } else onPlacement(placementId, name.trim(), coordinate) {
                                if (placementId != null) selectedId = placementId
                                placing = false
                            }
                        },
                        enabled = !busy && target != null && name.isNotBlank(),
                        modifier = Modifier.testTag("campus_save_pin")
                    ) { Text(if (placementId == null) "保存新地点并切换" else "保存地图位置") }
                    if (placementId != null) Text("移动地点后，原有记录仍归属于同一地点。")
                } else {
                    Text(
                        if (comparing) "后减前：蓝色下降 · 灰色接近不变 · 橙色上升"
                        else "LAeq：蓝 35 → 绿 50 → 黄 65 → 红 80 dB(A)",
                        style = MaterialTheme.typography.labelMedium
                    )
                    val count = pins.count { it.value != null }
                    Text(
                        when {
                            comparing && count == 0 -> "暂无可比测点。需要同点、同来源、同采样时长及相同校准设置的两次记录。"
                            comparing -> "${count} 个可比点；请核对仪器和现场条件。差值不代表达标或因果判断。"
                            count == 0 -> "暂无符合筛选的 LAeq。标好地点并保存噪声记录后就会显示。"
                            heat.isEmpty() -> "${count} 个有效测点，覆盖不足，只显示测点。"
                            else -> "${count} 个有效测点。色块为覆盖内插值估算，不用于达标判断。"
                        }, style = MaterialTheme.typography.bodySmall
                    )
                    if (pins.isNotEmpty()) ChoiceRow("地图测点", pins.map { it.point }, selected?.point, MonitoringPoint::name) {
                        selectedId = it.id
                    }
                    if (selected != null) {
                        val point = selected.point
                        Text(point.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        selected.value?.let { Text(if (comparing) String.format(Locale.ROOT, "%+.1f dB", it)
                            else String.format(Locale.ROOT, "LAeq %.1f dB(A)", it)) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { onSelect(point) }, enabled = !busy) { Text("选择该地点") }
                            TextButton(onClick = { startPlacement(point, selected.position) }, enabled = !busy) {
                                Text("移动标点")
                            }
                        }
                        if (comparing) before[point.id]?.let { record ->
                            TextButton(onClick = { onRecord(record) }, enabled = !busy) { Text("打开治理前记录") }
                        }
                        after[point.id]?.let { record ->
                            TextButton(onClick = { onRecord(record) }, enabled = !busy) {
                                Text(if (comparing) "打开治理后记录" else "查看原始记录")
                            }
                        }
                    }
                    ChoiceRow("关联已有地点", points.filter { it.id !in mappedIds }, null, MonitoringPoint::name) {
                        startPlacement(existing = it)
                    }
                    TextButton(onClick = { startPlacement() }, enabled = !busy) { Text("在地图上新建地点") }
                    Text("校园示意图，数据覆盖可能不完整，请勿用于导航。", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun <T> ChoiceRow(label: String, options: List<T>, selected: T?, display: (T) -> String, choose: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Box {
            OutlinedButton({ expanded = true }, enabled = options.isNotEmpty()) {
                Text(selected?.let(display).orEmpty().ifBlank { if (options.isEmpty()) "暂无" else "请选择" }, maxLines = 1)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { option ->
                    DropdownMenuItem(text = { Text(display(option)) }, onClick = { expanded = false; choose(option) })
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
    Box(Modifier.fillMaxWidth().heightIn(max = 480.dp).aspectRatio(1.07f).clipToBounds()) {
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
            drawRect(Color(0xffe5e9e5))
            fun Layer.path(): Path = Path().apply {
                positions.forEachIndexed { index, point ->
                    val pixel = t.pixel(point)
                    if (index == 0) moveTo(pixel.x, pixel.y) else lineTo(pixel.x, pixel.y)
                }
                if (type != "road") close()
            }
            val campusPath = layers.first { it.type == "campus" }.path()
            drawPath(campusPath, Color(0xfff3f5e9))
            layers.filter { it.type == "road" }.forEach { layer ->
                drawPath(layer.path(), Color(0xffc3bbad), style = Stroke(3.dp.toPx()))
                drawPath(layer.path(), Color(0xfffaf6ed), style = Stroke(2.dp.toPx()))
            }
            layers.filter { it.type !in listOf("campus", "road") }.forEach { layer ->
                val layerColor = when (layer.type) {
                    "building" -> Color(0xffbeb6b2)
                    "water" -> Color(0xff88bfcd)
                    else -> Color(0xffa9c99c)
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
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 11.dp.toPx()
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            drawIntoCanvas { canvas ->
                layers.filter { it.label.isNotEmpty() }.forEach { layer ->
                    val loc = t.pixel(Position(
                        layer.positions.map { it.x }.average(), layer.positions.map { it.y }.average()
                    ))
                    textPaint.color = android.graphics.Color.WHITE
                    textPaint.style = Paint.Style.STROKE
                    textPaint.strokeWidth = 2.dp.toPx()
                    canvas.nativeCanvas.drawText(layer.label, loc.x, loc.y, textPaint)
                    textPaint.color = android.graphics.Color.rgb(38, 61, 49)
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
        Text("北 ↑", color = Color(0xff273b32), modifier = Modifier.align(Alignment.TopStart).padding(10.dp))
        pins.firstOrNull { it.point.id == selectedId }?.let { pin ->
            Text(pin.point.name, color = Color(0xff273b32), maxLines = 1, style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).widthIn(max = 180.dp)
                    .background(Color.White.copy(alpha = 0.93f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 5.dp))
        }
        Row(Modifier.align(Alignment.BottomEnd).padding(4.dp)) {
            FilledTonalButton(onClick = { zoom = (zoom * 1.35f).coerceAtMost(5f) }, enabled = zoom < 5f,
                contentPadding = PaddingValues(horizontal = 14.dp)) { Text("放大") }
            Spacer(Modifier.width(4.dp))
            FilledTonalButton(onClick = { zoom = 1f; pan = Offset.Zero }, enabled = zoom > 1f,
                contentPadding = PaddingValues(horizontal = 14.dp)) { Text("复位") }
        }
    }
}
