package local.openhds.mobile

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val measurementSurface = Color(0xff111214)
private val hairline = Color.White.copy(alpha = .12f)

@Composable
internal fun ScopeMeasurementLayout(frame: Screen, state: ScopeMeasurements, controls: Modifier,
                                    modifier: Modifier, content: @Composable BoxWithConstraintsScope.() -> Unit) {
    BoxWithConstraints(modifier.fillMaxWidth().background(plotBackground).clipToBounds()) {
        val font = LocalDensity.current.fontScale
        val compact = maxHeight < (290 + 72 * font).dp
        val width = maxOf((310 * font).dp, maxWidth * .34f).coerceAtMost(minOf(420.dp, maxWidth))
        val short = maxHeight < (190 + 45 * font).dp
        // Measure the plot independently of both overlays, including during a drag.
        val (progress, swipe) = scopeSlide(state.open, Orientation.Horizontal, width, state.open) {
            state.open = it
        }
        content()
        if (state.open || progress > 0f) {
            Surface(Modifier.align(Alignment.CenterEnd).width(width).fillMaxHeight()
                .offset(x = width * (1f - progress)).then(swipe),
                shape = RoundedCornerShape(topStart = 18.dp, bottomStart = 18.dp),
                color = measurementSurface, elevation = 10.dp) {
                MeasurementPanel(frame, state, controls, compact, short)
            }
        }
    }
}

@Composable
internal fun MeasurementPanel(frame: Screen, state: ScopeMeasurements, controls: Modifier, compact: Boolean, short: Boolean) {
    val channel = state.channel
    val selected = state.pinsFor(channel)
    val tint by animateColorAsState(traceColors[channel], tween(180), label = "通道色")
    val trace = frame.channels.getOrNull(channel)
    val scroll = rememberScrollState()
    val scrolling = Modifier.clipToBounds().scopeScrollEdge(Orientation.Vertical).verticalScroll(scroll)
    Column(Modifier.fillMaxWidth().then(controls).padding(horizontal = 12.dp)
        .then(if (short) scrolling else Modifier)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("测量管理", Modifier.weight(1f).padding(start = 4.dp).semantics { heading() },
                color = ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            if (LocalDensity.current.fontScale <= 1.3f) {
                Text("已选 ${selected.size} 项", color = tint, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
            IconButton(onClick = { state.open = false },
                modifier = Modifier.size(48.dp).semantics { contentDescription = "关闭测量管理" }) {
                val color = muted
                Canvas(Modifier.size(30.dp).background(segmentTrackColor, RoundedCornerShape(50)).padding(9.dp)) {
                    drawLine(color, Offset.Zero, Offset(size.width, size.height), 2.dp.toPx(), StrokeCap.Round)
                    drawLine(color, Offset(size.width, 0f), Offset(0f, size.height), 2.dp.toPx(), StrokeCap.Round)
                }
            }
        }
        val slide by animateFloatAsState(channel.toFloat(), tween(215), label = "测量通道")
        Box(Modifier.fillMaxWidth().clip(segmentTrackShape).background(Color.Black)) {
            Box(Modifier.matchParentSize().padding(4.dp).wrapContentWidth(Alignment.Start)
                .fillMaxWidth(.5f).graphicsLayer { translationX = size.width * slide }
                .background(tint.copy(alpha = .17f), segmentSelectionShape)
                .border(1.dp, tint.copy(alpha = .32f), segmentSelectionShape))
            Row(Modifier.fillMaxWidth().selectableGroup()) {
                for (i in 0..1) {
                    val active = channel == i
                    val color by animateColorAsState(if (active) traceColors[i] else muted, tween(160), label = "通道文字")
                    Box(Modifier.weight(1f).heightIn(min = 48.dp).selectable(active, role = Role.Tab) {
                        state.channel = i
                    }, contentAlignment = Alignment.Center) {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            Box(Modifier.size(7.dp).background(traceColors[i], RoundedCornerShape(50)))
                            Text("CH${i + 1}", Modifier.padding(vertical = 7.dp),
                                color = color, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
        val reveal = remember { Animatable(1f) }
        LaunchedEffect(channel) {
            scroll.scrollTo(0)
            reveal.snapTo(0f)
            reveal.animateTo(1f, tween(175))
        }
        Column(Modifier.then(if (short) Modifier else Modifier.weight(1f, fill = !compact).clipToBounds().scopeScrollEdge(Orientation.Vertical)).graphicsLayer {
            alpha = .65f + reveal.value * .35f
            translationX = (1f - reveal.value) * (if (channel == 0) -10.dp else 10.dp).toPx()
        }.drawWithContent {
            drawContent()
            if (!short && scroll.maxValue > 0 && size.height > 0) {
                val length = (size.height * size.height / (size.height + scroll.maxValue))
                    .coerceIn(minOf(24.dp.toPx(), size.height), size.height)
                val y = (size.height - length) * scroll.value / scroll.maxValue
                val x = size.width - 1.dp.toPx()
                drawLine(Color.White.copy(alpha = .35f), Offset(x, y), Offset(x, y + length),
                    2.dp.toPx(), StrokeCap.Round)
            }
        }.then(if (short) Modifier else Modifier.verticalScroll(scroll))) {
            val split = ScopeMetric.FREQUENCY.ordinal
            val amplitude = if (trace?.unit == "A") "电流" else "电压"
            MeasurementGroup(amplitude, ScopeMetric.entries.take(split), frame, state, selected, tint)
            MeasurementGroup("时间与频率", ScopeMetric.entries.drop(split), frame, state, selected, tint)
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun MeasurementGroup(title: String, metrics: List<ScopeMetric>, frame: Screen,
                             state: ScopeMeasurements, selected: List<ScopePin>, tint: Color) {
    val font = LocalDensity.current.fontScale
    Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(Modifier.size(20.dp, 14.dp)) {
            val points = if (metrics.first() == ScopeMetric.PEAK)
                listOf(0f to .55f, .17f to .55f, .34f to .1f, .63f to .9f, .82f to .55f, 1f to .55f)
            else listOf(0f to .8f, .2f to .8f, .2f to .2f, .66f to .2f, .66f to .8f, 1f to .8f)
            points.zipWithNext { a, b ->
                drawLine(tint, Offset(size.width * a.first, size.height * a.second),
                    Offset(size.width * b.first, size.height * b.second), 1.5.dp.toPx(), StrokeCap.Round)
            }
        }
        Text(title, Modifier.semantics { heading() }, fontSize = 14.sp, color = ink, fontWeight = FontWeight.Medium)
        Divider(Modifier.weight(1f), color = hairline)
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(end = 4.dp)) {
        val columns = if (maxWidth.value >= 244 * font) 2 else 1
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (pair in metrics.chunked(columns)) {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (metric in pair) {
                        val pin = ScopePin(state.channel, metric)
                        key(pin) {
                            MeasurementTile(pin, frame, state, pin in selected, tint,
                                Modifier.weight(1f).fillMaxHeight()) { state.toggle(pin) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MeasurementTile(pin: ScopePin, frame: Screen, state: ScopeMeasurements, checked: Boolean, tint: Color,
                            modifier: Modifier, toggle: () -> Unit) {
    val mark by animateFloatAsState(if (checked) 1f else 0f, tween(150), label = "固定读数")
    val shape = RoundedCornerShape(13.dp)
    val value = state.reading(frame, pin)
    val suffix = pin.metric.unit ?: frame.channels.getOrNull(pin.channel)?.unit
    val numeric = suffix != null && value.endsWith(suffix)
    val ring = muted
    Column(modifier.heightIn(min = 62.dp).clip(shape)
        .background(Brush.verticalGradient(listOf(Color(0xff232528), Color(0xff1b1c1f))))
        .background(tint.copy(alpha = mark * .075f))
        .border(1.dp, if (checked) tint.copy(alpha = .52f) else panelLine, shape)
        .toggleable(checked, role = Role.Checkbox) { toggle() }
        .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(pin.metric.label, Modifier.weight(1f), color = if (checked) ink else muted, fontSize = 13.sp)
            Canvas(Modifier.size(16.dp)) {
                drawCircle(ring.copy(alpha = .58f * (1 - mark)), style =
                    androidx.compose.ui.graphics.drawscope.Stroke(1.2.dp.toPx()))
                val pen = plotBackground.copy(alpha = mark)
                val unit = size.width / 20f
                drawCircle(tint, radius = center.x * mark)
                drawLine(pen, Offset(5f, 10f) * unit, Offset(9f, 14f) * unit, 2 * unit, StrokeCap.Round)
                drawLine(pen, Offset(9f, 14f) * unit, Offset(15f, 7f) * unit, 2 * unit, StrokeCap.Round)
            }
        }
        Text(value, style = scopeReadingStyle, color = if (!numeric) muted else if (checked) tint else ink,
            fontSize = if (!numeric) 14.sp else if (value.length > 9) 16.sp else 19.sp,
            fontWeight = if (numeric) FontWeight.SemiBold else FontWeight.Normal)
    }
}
