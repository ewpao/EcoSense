package com.ecosense.app.feature.monitor

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.ecosense.app.ui.theme.EcoSenseRadii
import com.ecosense.app.ui.theme.EcoSenseTheme
import com.ecosense.app.ui.theme.glassSheet
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
internal fun MonitorBottomSheet(
    tag: String,
    spacing: Dp,
    busy: Boolean,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = EcoSenseTheme.colors
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dismissDistance = with(density) { 90.dp.toPx() }
    val flingDistance = with(density) { 20.dp.toPx() }
    val dismissVelocity = with(density) { 650.dp.toPx() }
    var offset by remember { mutableFloatStateOf(0f) }
    var panelHeight by remember { mutableIntStateOf(0) }
    var settleJob by remember { mutableStateOf<Job?>(null) }
    val dragState = rememberDraggableState { delta ->
        val target = offset + delta
        offset = target.coerceAtLeast(0f)
        if (target < 0f) scrollState.dispatchRawDelta(-target)
    }
    val shape = RoundedCornerShape(
        topStart = EcoSenseRadii.OverlaySheet,
        topEnd = EcoSenseRadii.OverlaySheet
    )

    BackHandler { if (!busy) onDismiss() }
    Box(
        Modifier.fillMaxSize().zIndex(20f).clipToBounds().background(colors.scrim)
    ) {
        Box(
            Modifier.matchParentSize().clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { if (!busy) onDismiss() }
        )
        Box(
            Modifier.align(Alignment.BottomCenter)
                .statusBarsPadding()
                .imePadding()
                .offset { IntOffset(0, offset.roundToInt()) }
                .fillMaxWidth()
                .onSizeChanged { panelHeight = it.height }
                .glassSheet(shape)
        ) {
            Box(
                Modifier.matchParentSize().clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
            )
            Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
                Box(
                    Modifier.fillMaxWidth().height(36.dp)
                        .testTag("${tag}_handle")
                        .semantics { contentDescription = "面板拖动把手" }
                        .draggable(
                            state = dragState,
                            orientation = Orientation.Vertical,
                            enabled = !busy,
                            onDragStarted = { settleJob?.cancel() },
                            onDragStopped = { velocity ->
                                val draggedFar = offset >= minOf(dismissDistance, panelHeight * 0.30f)
                                val flungDown = offset >= flingDistance && velocity >= dismissVelocity
                                if (!busy && offset > 0f && (draggedFar || flungDown)) {
                                    onDismiss()
                                } else if (offset > 0f) {
                                    settleJob = scope.launch {
                                        animate(offset, 0f, animationSpec = tween(160)) { value, _ -> offset = value }
                                    }
                                }
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier.width(36.dp).height(4.dp)
                            .background(colors.text.copy(alpha = 0.30f), CircleShape)
                    )
                }
                Column(
                    modifier = Modifier.fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, bottom = 18.dp)
                        .verticalScroll(scrollState)
                        .testTag(tag),
                    verticalArrangement = Arrangement.spacedBy(spacing),
                    content = content
                )
            }
        }
    }
}
