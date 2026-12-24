package local.openhds.mobile

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
internal fun BoxScope.ScopeMeasurementTray(frame: Screen, state: ScopeMeasurements, channel: Int, locked: Boolean,
                                          controls: Modifier) {
    val font = LocalDensity.current.fontScale
    val height = maxOf(56.dp, (48 * font + 8).dp)
    val (progress, gesture) = scopeSlide(!state.collapsed, Orientation.Vertical, height,
        !locked) { state.collapsed = !it }
    // When closed only the handle receives touches. The remaining plot still pans and zooms.
    Box(Modifier.align(Alignment.BottomStart).then(controls).height(height).clipToBounds().then(gesture)) {
        if (progress > 0f) {
            Row(Modifier.fillMaxSize().offset(y = height * (1f - progress))
                .background(Brush.verticalGradient(listOf(Color(0xfa202225), measurementSurface)))
                .padding(start = 48.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically) {
                val pins = state.pinsFor(channel)
                if (pins.isEmpty()) {
                    TextButton({
                        state.channel = channel
                        state.open = true
                    }, enabled = !locked, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("＋ 添加 CH${channel + 1} 测量项", fontSize = 15.sp, color = if (locked) muted else traceColors[channel])
                    }
                } else {
                    key(channel) { PinnedReadings(frame, state, pins, locked, font > 1.4f) }
                }
            }
        }
        val label = if (state.collapsed) "展开测量栏" else "收起测量栏"
        val interaction = remember { MutableInteractionSource() }
        val pressed by interaction.collectIsPressedAsState()
        val arrowScale by animateFloatAsState(if (pressed) .93f else 1f,
            tween(if (pressed) 75 else 155), label = "测量栏箭头按压")
        // Keep the full touch target, but draw feedback only inside the visible handle.
        Box(Modifier.align(Alignment.BottomStart).offset(y = -(height - 48.dp) * progress / 2)
            .size(48.dp).semantics { contentDescription = label }
            .clickable(interaction, indication = null, enabled = !locked, role = Role.Button) {
                state.collapsed = !state.collapsed
            }, contentAlignment = Alignment.CenterStart) {
            val color = if (locked) muted else traceColors[channel]
            if (font <= 1.4f && progress > 0f) {
                Text("CH${channel + 1}", Modifier.align(Alignment.TopCenter).padding(top = 4.dp)
                    .graphicsLayer { alpha = progress }, color = color, fontSize = 12.sp,
                    fontWeight = FontWeight.Bold)
            }
            Box(Modifier.offset(y = 13.dp * (1 - progress) + (if (font <= 1.4f) 10.dp else 0.dp) * progress).width(38.dp).height(22.dp)
                .clip(RoundedCornerShape(topEnd = 12.dp, bottomEnd = 12.dp * progress))
                .background(scopePanelBackground.copy(alpha = 1 - progress))
                .indication(interaction, LocalIndication.current),
                contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(12.dp, 6.dp).graphicsLayer {
                    translationX = 5.dp.toPx() * progress
                    rotationZ = 180 * progress
                    scaleX = arrowScale
                    scaleY = arrowScale
                }) {
                    val middle = Offset(center.x, 0f)
                    drawLine(color, Offset(0f, size.height), middle, 1.8.dp.toPx(), StrokeCap.Round)
                    drawLine(color, middle, Offset(size.width, size.height), 1.8.dp.toPx(), StrokeCap.Round)
                }
            }
        }
    }
}

@Composable
private fun PinnedReadings(frame: Screen, state: ScopeMeasurements, pins: List<ScopePin>,
                           locked: Boolean, showChannel: Boolean) {
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val latestPins by rememberUpdatedState(pins)
    var previous by remember { mutableStateOf(pins) }
    val added = pins.size > previous.size
    SideEffect { previous = pins }
    LaunchedEffect(pins.size) {
        if (added) {
            withFrameNanos { }
            scroll.animateScrollTo(scroll.maxValue)
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val minimum = ((if (showChannel) 120 else 106) * density.fontScale.coerceAtLeast(1f)).dp
        val overflow = maxWidth < minimum * pins.size
        val next = overflow && maxWidth >= minimum + 48.dp
        val available = if (next) maxWidth - 48.dp else maxWidth
        val perPage = (available / minimum).toInt().coerceIn(1, pins.size)
        val count by animateFloatAsState(perPage.toFloat(), tween(210), label = "测量项间距")
        val slot = (available / count).coerceIn(minimum, minimum * 1.8f)
        val step = with(density) { slot.toPx() }
        var held by remember { mutableStateOf<ScopePin?>(null) }
        var center by remember { mutableFloatStateOf(0f) }
        val latestStep by rememberUpdatedState(step)
        fun updateOrder() {
            val target = ((center + scroll.value) / latestStep).toInt().coerceIn(latestPins.indices)
            held?.let { state.move(it, target) }
        }
        // Work in viewport coordinates so the item stays under the finger during edge scrolling.
        LaunchedEffect(held) {
            if (held == null) return@LaunchedEffect
            val edge = with(density) { 36.dp.toPx() }
            while (true) {
                withFrameNanos { }
                val delta = when {
                    center < edge -> center - edge
                    center > scroll.viewportSize - edge -> center - scroll.viewportSize + edge
                    else -> 0f
                }
                if (delta != 0f && scroll.scrollBy(delta.coerceIn(-edge, edge) * .18f) != 0f) updateOrder()
            }
        }
        val reorder = if (locked || pins.size < 2) Modifier else Modifier.pointerInput(state, pins.size) {
            try {
                detectDragGesturesAfterLongPress(
                    onDragStart = { point ->
                        val index = ((point.x + scroll.value) / latestStep).toInt()
                        held = latestPins.getOrNull(index)
                        center = (index + .5f) * latestStep - scroll.value
                        if (held != null) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    },
                    onDragEnd = { held = null }, onDragCancel = { held = null }
                ) { _, distance ->
                    center += distance.x
                    updateOrder()
                }
            } finally { held = null }
        }
        Box(Modifier.width(available).fillMaxHeight().clipToBounds().then(reorder)
            .scopeScrollEdge(Orientation.Horizontal).horizontalScroll(scroll, enabled = held == null)
            .width(slot * pins.size)) {
            pins.forEachIndexed { index, pin -> key(pin) {
                val dragging = held == pin
                val tint = traceColors[pin.channel]
                val position by animateFloatAsState(
                    if (dragging) (center + scroll.value) / step - .5f else index.toFloat(),
                    if (dragging) snap() else tween(200), label = "测量项位置")
                val lift by animateFloatAsState(if (dragging) 1f else 0f, tween(125), label = "拖动测量项")
                val flash = remember { Animatable(if (added) 1f else 0f) }
                LaunchedEffect(pin) { if (flash.value > 0) flash.animateTo(0f, tween(530)) }
                Column(Modifier.offset { IntOffset((position * step).roundToInt(), 0) }
                    .width(slot).fillMaxHeight().zIndex(if (dragging) 1f else 0f)
                    .graphicsLayer {
                        alpha = 1f - .72f * flash.value
                        scaleX = 1f + .035f * lift
                        scaleY = scaleX
                    }.padding(horizontal = 2.dp, vertical = 4.dp)
                    .background(Color.Black.copy(alpha = .33f), RoundedCornerShape(10.dp))
                    .background(tint.copy(alpha = .18f * lift + .15f * flash.value), RoundedCornerShape(10.dp))
                    .semantics(mergeDescendants = true) {
                        if (!showChannel) contentDescription = "CH${pin.channel + 1}"
                        if (!locked) customActions = buildList {
                            if (index > 0) add(CustomAccessibilityAction("左移") { state.move(pin, index - 1) })
                            if (index < pins.lastIndex) add(CustomAccessibilityAction("右移") { state.move(pin, index + 1) })
                        }
                    }.padding(horizontal = 6.dp), verticalArrangement = Arrangement.Center) {
                    val label = if (showChannel) "CH${pin.channel + 1}  ${pin.metric.label}" else pin.metric.label
                    Text(label, color = muted, fontSize = 12.sp, maxLines = 1)
                    val value = state.reading(frame, pin)
                    val unit = pin.metric.unit ?: frame.channels.getOrNull(pin.channel)?.unit
                    Text(value, color = if (unit != null && value.endsWith(unit)) tint else muted,
                        style = scopeReadingStyle, maxLines = 1, fontWeight = FontWeight.SemiBold,
                        fontSize = if (value.length > 9) 14.sp else 17.sp)
                }
            } }
        }
        if (next) {
            val forward = scroll.canScrollForward
            IconButton(onClick = {
                scope.launch {
                    scroll.animateScrollTo(if (forward) (scroll.value + scroll.viewportSize).coerceAtMost(scroll.maxValue) else 0)
                }
            }, modifier = Modifier.align(Alignment.CenterEnd).size(48.dp).semantics {
                contentDescription = if (forward) "更多测量项" else "返回首项"
            }) { Canvas(Modifier.size(28.dp).background(segmentTrackColor, RoundedCornerShape(50)).padding(9.dp)) {
                val sign = if (forward) 1f else -1f
                val tip = this.center + Offset(sign * this.center.x * .55f, 0f)
                for (dy in listOf(-this.center.y, this.center.y)) {
                    drawLine(traceColors[pins.first().channel], tip,
                        this.center + Offset(-sign * this.center.x * .55f, dy), 1.7.dp.toPx(), StrokeCap.Round)
                }
            } }
        }
    }
}
