package com.ecosense.app.feature.monitor

import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ecosense.app.core.model.PollutionType
import com.ecosense.app.ui.theme.EcoSenseRadii
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.EcoSenseTypography
import com.ecosense.app.ui.theme.glassCard
import com.ecosense.app.ui.theme.flatGlassButton
import kotlinx.coroutines.isActive
import kotlin.math.roundToInt

private data class DemoDescription(
    val title: String,
    val parameter: String,
    val initialAmount: Float,
    val note: String,
    val signal: String,
    val secondarySignal: String? = null
)

private fun describeDemo(type: PollutionType) = when (type) {
    PollutionType.NOISE -> DemoDescription(
        "声波传播与衰减", "声源幅度", 0.66f,
        "波阵面向外扩展，随距离变弱。改变声源幅度，观察下方的测点波形。", "声波与测点声压"
    )
    PollutionType.LIGHT -> DemoDescription(
        "光束与窗面溢光", "遮光程度", 0.22f,
        "提高遮光程度会收窄光束。观察近处窗面和灯具上方的溢光。", "主光束", "溢光"
    )
    PollutionType.VIBRATION -> DemoDescription(
        "设备振动与地层传播", "振源幅度", 0.61f,
        "设备振动经支承传入地面。改变振源幅度，观察地层波动与远端测点。", "地层波动"
    )
    PollutionType.THERMAL -> DemoDescription(
        "热羽流与室内回流", "热源强度", 0.63f,
        "受热空气从热源上方升起，随后沿房间边缘回流。", "热羽流", "冷侧回流"
    )
    PollutionType.ELECTROMAGNETIC -> DemoDescription(
        "电磁场的正交传播", "场强幅度", 0.71f,
        "电场和磁场同相振荡。两个场的振动方向彼此垂直，也垂直于传播方向。", "电场 E", "磁场 H"
    )
}

@Composable
internal fun PollutionDemoPanel(type: PollutionType) {
    val colors = EcoSenseTheme.colors
    val description = remember(type) { describeDemo(type) }
    val palette = remember(type, colors.isDark) { demoPalette(type, colors.isDark) }
    val phase = rememberSaveable(type) { mutableFloatStateOf(0.24f) }
    val amount = rememberSaveable(type) { mutableFloatStateOf(description.initialAmount) }
    var playing by rememberSaveable(type) { mutableStateOf(false) }
    LaunchedEffect(type, playing) {
        if (!playing) return@LaunchedEffect
        var previous = withInfiniteAnimationFrameNanos { it }
        while (isActive) {
            val now = withInfiniteAnimationFrameNanos { it }
            val elapsed = (now - previous).coerceIn(0L, 50_000_000L)
            phase.floatValue = (phase.floatValue + elapsed / 4_800_000_000f) % 1f
            previous = now
        }
    }

    Column(
        Modifier.fillMaxWidth()
            .glassCard(cornerRadius = EcoSenseRadii.ControlCard)
            .padding(16.dp).testTag("pollution_demo_${type.name}"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("原理演示", style = EcoSenseTypography.labelXs, color = colors.muted)
                Text(
                    description.title,
                    style = EcoSenseTypography.bodyMedium.copy(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.text
                )
            }
            IconButton(
                onClick = { playing = !playing },
                modifier = Modifier.size(44.dp).flatGlassButton(CircleShape).testTag("pollution_demo_playback")
            ) {
                Icon(
                    if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                    if (playing) "暂停动画" else "播放动画",
                    Modifier.size(20.dp),
                    tint = colors.text
                )
            }
        }

        val onScrub: (Float) -> Unit = { value ->
            playing = false
            phase.floatValue = value
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth >= 560.dp) {
                val maxStageWidth = (LocalConfiguration.current.screenHeightDp.dp - 64.dp)
                    .coerceAtLeast(148.dp) * DEMO_ASPECT
                Row(
                    Modifier.fillMaxWidth().testTag("pollution_demo_layout_wide"),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                        DemoStage(type, description.title, palette, { phase.floatValue }, { amount.floatValue },
                            Modifier.widthIn(max = maxStageWidth))
                    }
                    DemoControls(
                        description, palette, { phase.floatValue }, onScrub,
                        { amount.floatValue }, { amount.floatValue = it }, Modifier.width(216.dp)
                    )
                }
            } else {
                Column(
                    Modifier.fillMaxWidth().testTag("pollution_demo_layout_compact"),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DemoStage(type, description.title, palette, { phase.floatValue }, { amount.floatValue })
                    DemoControls(
                        description, palette, { phase.floatValue }, onScrub,
                        { amount.floatValue }, { amount.floatValue = it }, Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun DemoStage(
    type: PollutionType,
    title: String,
    palette: DemoPalette,
    progress: () -> Float,
    amount: () -> Float,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier.fillMaxWidth().aspectRatio(DEMO_ASPECT)
            .clip(RoundedCornerShape(19.dp)).testTag("pollution_demo_canvas")
            .semantics { contentDescription = title }
    ) {
        drawPollutionDemo(type, progress(), amount(), palette)
    }
}

@Composable
private fun DemoControls(
    description: DemoDescription,
    palette: DemoPalette,
    progress: () -> Float,
    onScrub: (Float) -> Unit,
    amount: () -> Float,
    onAmountChange: (Float) -> Unit,
    modifier: Modifier
) {
    val colors = EcoSenseTheme.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DemoLegend(description.signal, palette.accent)
            description.secondarySignal?.let { DemoLegend(it, palette.secondary) }
        }
        Text(description.note, style = EcoSenseTypography.labelXs, color = colors.muted)
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(description.parameter, style = EcoSenseTypography.bodyMedium, color = colors.text)
            Text("${(amount() * 100f).roundToInt()}%", style = EcoSenseTypography.tabularXs, color = colors.muted)
        }
        Slider(
            value = amount(),
            onValueChange = onAmountChange,
            modifier = Modifier.fillMaxWidth().testTag("pollution_demo_parameter")
                .semantics { contentDescription = description.parameter },
            colors = SliderDefaults.colors(
                thumbColor = palette.accent, activeTrackColor = palette.accent, inactiveTrackColor = colors.track
            )
        )
        DemoProgress(progress, onScrub)
    }
}

@Composable
private fun DemoLegend(label: String, swatch: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).background(swatch, CircleShape))
        Text(label, style = EcoSenseTypography.labelXs, color = EcoSenseTheme.colors.text)
    }
}

@Composable
private fun DemoProgress(progress: () -> Float, onScrub: (Float) -> Unit) {
    val colors = EcoSenseTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("进度", style = EcoSenseTypography.labelXs, color = colors.muted)
        Slider(
            value = progress(),
            onValueChange = onScrub,
            modifier = Modifier.weight(1f).testTag("pollution_demo_progress")
                .semantics { contentDescription = "动画进度" },
            colors = SliderDefaults.colors(
                thumbColor = colors.inverseBg,
                activeTrackColor = colors.inverseBg,
                inactiveTrackColor = colors.track
            )
        )
    }
}
