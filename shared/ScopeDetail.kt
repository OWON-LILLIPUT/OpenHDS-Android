package local.openhds.mobile

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

internal val traceColors = listOf(Color(0xffffd85e), Color(0xff64dcff))
internal val plotBackground = Color.Black
internal val scopePanelBackground = Color(0xff141516)
private val scopeBarInset = 8.dp
internal val cursorTint = Color(0xffd3e2ff)
internal val scopeReadingStyle = TextStyle(fontFeatureSettings = "tnum")

// Static graticule: cache paths by canvas size and density, independently of incoming frames.
private fun Modifier.scopeGrid() = drawWithCache {
    val face = Brush.radialGradient(listOf(Color(0xff14191c), plotBackground),
        radius = size.maxDimension.coerceAtLeast(1f) * .64f)
    val gridLight = Brush.radialGradient(
        0f to Color.White, .48f to Color.White.copy(alpha = .83f), 1f to Color.White.copy(alpha = .52f),
        radius = Offset(size.width / 2f, size.height / 2f).getDistance().coerceAtLeast(1f))
    val divisions = Path()
    val axes = Path()
    val ticks = Path()
    val stroke = .75.dp.toPx().roundToInt().coerceAtLeast(1).toFloat()
    val inset = stroke / 2f
    fun position(length: Float, step: Int, count: Int) =
        floor((length - stroke) * step / count) + inset
    fun marks(count: Int, length: Float, cross: Float, vertical: Boolean) {
        val mid = position(cross, 1, 2)
        val arm = minOf(2.5.dp.toPx(), cross / 80f)
        for (step in 0..count * 5) {
            val major = step % 5 == 0
            val path = when {
                !major -> ticks
                step == count * 5 / 2 -> axes
                else -> divisions
            }
            val at = position(length, step, count * 5)
            val from = if (major) 0f else mid - arm
            val to = if (major) cross else mid + arm
            if (vertical) {
                path.moveTo(at, from)
                path.lineTo(at, to)
            } else {
                path.moveTo(from, at)
                path.lineTo(to, at)
            }
        }
    }
    marks(12, size.width, size.height, true)
    marks(8, size.height, size.width, false)
    // A dark lower edge adds relief. Break both edges so neither can look like a pulse.
    val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx()))
    val line = Stroke(width = stroke, pathEffect = dash)
    val tick = Stroke(width = stroke)
    onDrawBehind {
        drawRect(face)
        translate(stroke, stroke) {
            drawPath(divisions, Color.Black, alpha = .48f, style = line)
            drawPath(axes, Color.Black, alpha = .58f, style = line)
        }
        drawPath(divisions, gridLight, alpha = .52f, style = line)
        drawPath(axes, gridLight, alpha = .76f, style = line)
        drawPath(ticks, gridLight, alpha = .92f, style = tick)
    }
}

// Coordinates are fractions of the plot. Preserve the sample under the fingers during zoom.
internal data class ScopeAxis(val zoom: Float = 1f, val shift: Float = 0f) {
    fun transform(delta: Float, factor: Float, pivot: Float = 0f): ScopeAxis {
        val next = (zoom * factor).coerceIn(.5f, 16f)
        val moved = pivot + (shift - pivot) * next / zoom + delta
        val limit = next / 2
        return ScopeAxis(next, moved.coerceIn(-limit, limit))
    }

    fun division(raw: String, unit: String) = scopeValue(quantity(raw)?.div(zoom.toDouble()), unit) + "/格"
}

// A repeated narrow min/max span looks like teeth when each column gets a round cap.
// Keep isolated excursions and steep edges at full brightness, even on a quiet trace.
private fun ByteArray.isNarrowColumn(column: Int): Boolean {
    val index = column * 2
    val high = maxOf(this[index], this[index + 1]).toInt()
    val low = minOf(this[index], this[index + 1]).toInt()
    if (high - low !in 1..4) return false
    val left = if (index > 0) index - 2 else index + 2
    val right = if (index + 2 < size) index + 2 else left
    val neighborHigh = maxOf(maxOf(this[left], this[left + 1]), maxOf(this[right], this[right + 1]))
    val neighborLow = minOf(minOf(this[left], this[left + 1]), minOf(this[right], this[right + 1]))
    return high <= neighborHigh + 1 && low >= neighborLow - 1
}

private inline fun Trace.forEachSegment(size: Size, time: ScopeAxis, volts: ScopeAxis,
                                        envelope: Path? = null,
                                        segment: (Offset, Offset) -> Unit) {
    if (data.isEmpty()) return
    val stride = data.size / scopeColumns
    val baseline = size.height * (.5f + volts.shift)
    val gain = size.height * volts.zoom / 200f
    var previousTop = Offset.Zero
    var previousBottom = Offset.Zero
    var bandTop = Offset.Zero
    var bandBottom = Offset.Zero
    var inBand = false
    var candidate = stride == 2 && data.isNarrowColumn(0)
    for (i in 0 until scopeColumns) {
        val x = size.width * time.fractionAt(i)
        val first = baseline - data[i * stride] * gain
        val last = baseline - data[(i + 1) * stride - 1] * gain
        var top = Offset(x, minOf(first, last))
        var bottom = Offset(x, maxOf(first, last))
        // Only consecutive columns can form a band. A lone span stays a full stroke.
        val next = stride == 2 && i + 1 < scopeColumns && data.isNarrowColumn(i + 1)
        val narrow = candidate && (inBand || next)
        candidate = next
        if (narrow) {
            if (envelope == null) {
                // Hit testing also includes the extrema of the translucent band.
                segment(top, bottom)
            } else if (inBand) {
                envelope.moveTo(bandTop.x, bandTop.y)
                envelope.lineTo(x, top.y)
                envelope.lineTo(x, bottom.y)
                envelope.lineTo(bandBottom.x, bandBottom.y)
                envelope.close()
            }
            bandTop = top
            bandBottom = bottom
            top = (top + bottom) / 2f
            bottom = top
        }
        inBand = narrow
        if (i > 0) {
            // Join at a shared level when the ranges overlap, or at their nearest ends.
            // A path through column midpoints would draw a second edge across a min/max span.
            val join = (maxOf(previousTop.y, top.y) + minOf(previousBottom.y, bottom.y)) / 2f
            segment(Offset(previousTop.x, join.coerceIn(previousTop.y, previousBottom.y)),
                Offset(x, join.coerceIn(top.y, bottom.y)))
        }
        if (top != bottom) segment(top, bottom)
        previousTop = top
        previousBottom = bottom
    }
}

internal fun DrawScope.drawTraces(screen: Screen, time: ScopeAxis = ScopeAxis(),
                                  vertical: List<ScopeAxis> = emptyList(), width: Float = 1.5.dp.toPx()) {
    clipRect {
        screen.channels.forEachIndexed { index, channel ->
            if (channel.data.isEmpty()) return@forEachIndexed
            val path = Path()
            val envelope = if (channel.data.size == 2 * scopeColumns) Path() else null
            var end: Offset? = null
            channel.forEachSegment(size, time, vertical.getOrNull(index) ?: ScopeAxis(), envelope) { from, to ->
                if (end != from) path.moveTo(from.x, from.y)
                path.lineTo(to.x, to.y)
                end = to
            }
            if (envelope != null) drawPath(envelope, traceColors[index], alpha = .32f)
            drawPath(path, traceColors[index], style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

// Hit-test the same line segments and min/max pairs that drawTraces displays.
internal fun Trace.distanceTo(point: Offset, size: Size, time: ScopeAxis, volts: ScopeAxis): Float {
    var nearest = Float.POSITIVE_INFINITY
    forEachSegment(size, time, volts) { a, b ->
        val line = b - a
        val relative = point - a
        val dot = relative.x * line.x + relative.y * line.y
        val t = (dot / line.getDistanceSquared().coerceAtLeast(.0001f)).coerceIn(0f, 1f)
        nearest = minOf(nearest, (relative - line * t).getDistanceSquared())
    }
    return kotlin.math.sqrt(nearest)
}

@Composable
internal fun ScopeDetail(screen: Screen, busy: Boolean, exit: () -> Unit,
                         adjustments: ScopeAdjustments? = null,
                         controlModifier: Modifier = Modifier,
                         measurements: ScopeMeasurements = remember { ScopeMeasurements(preview = adjustments == null, initiallyCollapsed = true) },
                         targets: Map<String, String> = emptyMap(),
                         send: (Setting) -> Unit) {
    val view = remember { ScopeInspection().apply { selected = measurements.activeChannel.coerceAtLeast(0) } }
    val frame = view.displayed(screen)
    val running = targets.runTarget(screen)
    val canSwitch = !busy || targets.isNotEmpty()
    val index = view.channel(frame)
    SideEffect { measurements.selectChannel(index) }
    val channel = frame.channels.getOrNull(index)
    val span = view.measure
    var locked by remember { mutableStateOf(false) }
    val wheel = remember { WheelVisibility() }
    val capture = rememberScopeCapture()
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(notice) {
        if (notice != null) {
            delay(2800)
            notice = null
        }
    }
    fun save() {
        if (saving) return
        saving = true
        scope.launch {
            try {
                notice = "已保存 " + capture()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                notice = "截图失败，请检查存储空间"
            } finally {
                saving = false
            }
        }
    }
    val resetLabel = if (adjustments != null && span == null) "水平和当前通道位置归零" else "复位视图"
    val reset = { view.resetPosition(frame, adjustments) }
    DisposableEffect(measurements) {
        onDispose {
            measurements.open = false
            measurements.inspecting = false
            measurements.clearReplies()
        }
    }
    LaunchedEffect(span != null) {
        measurements.inspecting = span != null
        if (span != null) measurements.open = false
    }
    fun toggleMeasurements() {
        wheel.expanded = false
        if (span != null) view.measure = null
        else {
            if (!measurements.open) measurements.channel = index.coerceAtLeast(0)
            measurements.open = !measurements.open
        }
    }

    val time = view.axes(frame, adjustments).first
    val window = frame.horizontalOffset?.let { offset ->
        val width = scopeColumns / time.zoom
        TriggerWindow(offset - time.shift * width, width, (quantity(frame.timebase) ?: return@let null) / codesPerDivision)
    }
    val move: ((Int) -> Unit)? = when {
        busy || locked || span != null || window == null || frame.runStatus.equals("SCAN", true) -> null
        adjustments == null -> { target ->
            view.time = view.time.transform((window.center - target) / window.width, 1f)
        }
        adjustments.changingScale(ScopeDeviceAxis.TIME, frame) -> null
        else -> { target ->
            val delta = target - adjustments.projectedPosition(frame, ScopeDeviceAxis.TIME)
            if (delta != 0) adjustments.drag(frame, ScopeDeviceAxis.TIME, delta)
        }
    }
    InstrumentTheme {
        Column(Modifier.fillMaxSize().background(plotBackground)) {
            BoxWithConstraints(Modifier.fillMaxWidth().background(scopePanelBackground)
                .then(controlModifier).padding(horizontal = scopeBarInset)) {
                val font = LocalDensity.current.fontScale
                val autoWidth = (20 + 40 * font).coerceAtLeast(48f).dp
                val timebase = view.time.division(frame.timebase, "s")
                // Reserve space for the timebase even when the toolbar switches to icons.
                val available = (maxWidth - autoWidth - (20 + 100 * font).dp).value
                val inline = available >= 342 + 230 * font
                val showReset = available >= 338 + 78 * font
                val compactMeasure = available < 302 + 58 * font || font > 1.5f
                val tight = available < 312
                val toolbar = if (tight) Modifier.horizontalScroll(rememberScrollState()).widthIn(min = maxWidth) else Modifier
                Column {
                    Row(Modifier.fillMaxWidth().then(toolbar).padding(vertical = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(if (tight) 1.dp else 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        val accentColor = accent
                        ScopeButton("返回", ::backIcon, {
                            if (measurements.open) measurements.open = false else exit()
                        })
                        ScopeTimebase(timebase, wheel, locked)
                        Box(Modifier.weight(1f)) {
                            if (inline && span != null) ScopeCursorReadings(channel, span)
                            else if (targets.isNotEmpty()) Text("同步中", color = muted, fontSize = 12.sp, maxLines = 1)
                        }
                        ScopeButton(if (span == null) "开启游标" else "关闭游标",
                            { canvas, tint -> cursorIcon(canvas, if (span != null && !locked) accentColor else tint) }, {
                                wheel.expanded = false
                                measurements.open = false
                                if (span == null) view.start(frame, view.time.columnAt(.32f), view.time.columnAt(.68f))
                                else view.measure = null
                            }, enabled = !locked && (span != null || (channel != null && !busy)))
                        ScopeButton(if (locked) "解锁操作" else "锁定操作",
                            { canvas, tint -> lockIcon(canvas, if (locked) accentColor else tint, locked) }, {
                                locked = !locked
                                measurements.open = false
                                wheel.expanded = false
                                notice = if (locked) "操作已锁定" else "操作已解锁"
                            })
                        ScopeButton("保存截图", ::cameraIcon, ::save, enabled = !saving)
                        if (showReset) ScopeButton(resetLabel, ::resetIcon, reset, enabled = !locked)
                        val label = if (span == null) "测量" else if (running) "返回实时" else "返回波形"
                        val active = span != null || measurements.open
                        val fill by animateColorAsState(accentColor.copy(alpha = if (active) .23f else .09f),
                            tween(190), label = "测量入口")
                        Row(Modifier.width(if (compactMeasure) 48.dp else (38 + 58 * font).dp).heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .semantics {
                                if (compactMeasure) contentDescription = label
                                if (span == null) stateDescription = if (measurements.open) "已展开" else "已收起"
                            }
                            .scopeAction(!locked) { toggleMeasurements() }.background(fill, RoundedCornerShape(16.dp)),
                            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                            val color = if (locked) muted else accentColor
                            if (span == null || compactMeasure) {
                                Canvas(Modifier.size(20.dp)) {
                                    scale(size.width / 24f, pivot = Offset.Zero) { if (span == null) rulerIcon(this, color) else backIcon(this, color) }
                                }
                                if (!compactMeasure) Spacer(Modifier.width(5.dp))
                            }
                            if (!compactMeasure) Text(label, color = color, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                        val canAuto = canSwitch && scopeAutoSet.path !in targets && !locked &&
                            span == null && adjustments?.queued != true
                        Box(Modifier.width(autoWidth).heightIn(min = 48.dp).clip(RoundedCornerShape(16.dp))
                            .semantics { contentDescription = if (measurements.preview) "恢复默认波形" else "AUTO 自动设置示波器" }
                            .scopeAction(canAuto) {
                                wheel.expanded = false
                                view.reset()
                                send(scopeAutoSet)
                            }, contentAlignment = Alignment.Center) {
                            Text(if (measurements.preview) "重置" else "AUTO", color = if (canAuto) accentColor else muted, fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                        ScopeButton(if (running) "暂停采集" else "运行采集",
                            if (running) ::pauseIcon else ::playIcon,
                            { send(Setting(":RUNNing", if (running) "STOP" else "RUN")) },
                            enabled = !locked && canSwitch)
                    }
                    if (!inline && span != null) ScopeCursorReadings(channel, span)
                }
            }
            ScopeMeasurementLayout(frame, measurements, controlModifier, Modifier.weight(1f)) {
                ScopePlot(screen, view, adjustments, resetLabel, reset, locked || busy)
                if (channel != null && span == null) {
                    ScopePlotFrequency(channel.name, index, measurements.headerFrequency(frame, index),
                        measurements.showingPrevious(index), window, controlModifier)
                }
                if (channel == null) Text("通道已关闭", Modifier.align(Alignment.Center),
                    color = Color.White, fontSize = 15.sp)
                Box(controlModifier) {
                    ScopeSideControls(frame, view, busy, adjustments, wheel, locked, send)
                }
                if (window != null) TimeHandle(window, move)
                Box(controlModifier) {
                    ScopeMarkers(frame, view, adjustments, locked || busy, wheel, send)
                }
                if (span == null && index >= 0) ScopeMeasurementTray(frame, measurements, index, locked, controlModifier)
                notice?.let { message ->
                    Surface(Modifier.align(Alignment.TopCenter).padding(6.dp),
                        color = MaterialTheme.colors.surface, shape = RoundedCornerShape(10.dp), elevation = 3.dp) {
                        Text(message, Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite }, color = ink, fontSize = 14.sp)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().background(scopePanelBackground).then(controlModifier)
                .padding(horizontal = scopeBarInset), verticalAlignment = Alignment.CenterVertically) {
                BoxWithConstraints(Modifier.weight(1f)) {
                    val compactRate = maxWidth.value < 530 * LocalDensity.current.fontScale
                    Row(Modifier.horizontalScroll(rememberScrollState()).widthIn(min = maxWidth),
                        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        ScopeScales(frame, view, locked, !canSwitch, wheel, targets, send)
                        Text(if (compactRate) frame.rate else "采样率  ${frame.rate}",
                            Modifier.padding(horizontal = 12.dp).clearAndSetSemantics { contentDescription = "采样率 ${frame.rate}" },
                            color = cursorTint, style = scopeReadingStyle, fontSize = 13.sp, maxLines = 1)
                        ScopeTriggerReading(frame, if (span == null) adjustments?.triggerLevel(frame) else null)
                    }
                }
                if (measurements.preview) Text("模拟", color = accent, fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 6.dp))
                ScopeDetails(frame, window)
            }
        }
    }
}

@Composable
private fun ScopeDetails(frame: Screen, window: TriggerWindow?) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
            contentPadding = PaddingValues(horizontal = 4.dp)) {
            Text("详情 ▾", color = cursorTint, style = scopeReadingStyle, fontSize = 13.sp, maxLines = 1)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false },
            modifier = Modifier.width(268.dp)) {
            @Composable fun reading(label: String, value: String) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(label, color = muted, fontSize = 14.sp)
                    Text(value, Modifier.weight(1f), color = ink, style = scopeReadingStyle, fontSize = 14.sp,
                        textAlign = TextAlign.End)
                }
            }
            reading("采样率", frame.rate)
            reading("存储深度", frame.depth.ifBlank { "—" })
            reading("中心偏移", scopeValue(window?.let { it.center * it.secondsPerCode }, "s"))
            reading("时间区间", window?.interval ?: "—")
        }
    }
}

@Composable
private fun ScopeTimebase(value: String, wheel: WheelVisibility, locked: Boolean) {
    val expanded = wheel.expanded && wheel.axis == ScopeDeviceAxis.TIME
    val interaction = remember { MutableInteractionSource() }
    Box(Modifier.heightIn(min = 48.dp).semantics { contentDescription = "时基 $value" }
        .clickable(interaction, indication = null, enabled = !locked,
            onClickLabel = if (expanded) "收起时基" else "展开时基", role = Role.Button) {
            wheel.toggle(ScopeDeviceAxis.TIME)
        }, contentAlignment = Alignment.Center) {
        Text("M  $value", Modifier.clip(RoundedCornerShape(8.dp)).indication(interaction, LocalIndication.current)
            .padding(horizontal = 6.dp, vertical = 4.dp), color = if (expanded) accent else ink,
            style = scopeReadingStyle, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun ScopePlotFrequency(name: String, index: Int, frequency: String, previous: Boolean,
                               window: TriggerWindow?, controls: Modifier) {
    val density = LocalDensity.current
    val style = scopeReadingStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        shadow = Shadow(Color.Black, Offset.Zero, with(density) { 3.dp.toPx() }))
    BoxWithConstraints(Modifier.fillMaxWidth().then(controls)) {
        val inset = 24.dp
        val label = if (previous) "$name 上次" else "$name 频率"
        val labelStyle = style.copy(fontSize = 12.sp)
        val measurer = rememberTextMeasurer()
        // Reserve both columns, including a limit sign and four significant digits.
        // The live reading must not change the trigger clearance or the channel position.
        val labelWidth = remember(measurer, labelStyle) {
            val px = listOf("CH1 频率", "CH2 频率", "CH1 上次", "CH2 上次").maxOf {
                measurer.measure(it, labelStyle, softWrap = false).size.width
            }
            with(density) { px.toDp() }
        }
        val valueWidth = remember(measurer, style) {
            val px = measurer.measure(">888.8 MHz", style, softWrap = false).size.width
            with(density) { px.toDp() }
        }
        val gap = 6.dp
        val width = labelWidth + gap + valueWidth
        val triggerFromRight = window?.let { maxWidth * (.5f + it.center / it.width) }
        val top = if (triggerFromRight != null && triggerFromRight in (inset - 8.dp)..(inset + width + 8.dp))
            19.dp else 2.dp
        val description = if (previous) "$name 上次测得频率 $frequency，当前未确认" else "$name 频率 $frequency"
        Row(Modifier.align(Alignment.TopEnd).padding(top = top, end = inset)
            .width(width).clearAndSetSemantics { contentDescription = description },
            horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.width(labelWidth), color = traceColors[index], style = labelStyle, maxLines = 1)
            Text(frequency, Modifier.weight(1f), color = if (previous) muted else ink,
                style = style, maxLines = 1, textAlign = TextAlign.End)
        }
    }
}

@Composable
internal fun ScopeCursorReadings(channel: Trace?, span: ScopeMeasure) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 3.dp),
        verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        @Composable fun Reading(label: String, value: String) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                Text(label, color = muted, fontSize = 12.sp, maxLines = 2)
                BoxWithConstraints {
                    val narrow = maxWidth.value < 100 * LocalDensity.current.fontScale
                    val status = value == "—" || value.firstOrNull()?.isLetter() == true
                    Text(if (narrow) value.replaceFirst(" ", "\n") else value,
                        color = if (status) muted else ink, fontSize = if (status) 14.sp else 17.sp,
                        lineHeight = 21.sp, fontWeight = if (status) FontWeight.Normal else FontWeight.SemiBold,
                        style = scopeReadingStyle, maxLines = 2)
                }
            }
        }
        Reading("定格 · Δt", scopeValue(span.duration(), "s"))
        Reading("${channel?.name.orEmpty()} 区间峰峰值",
            scopeValue(channel?.let(span::peakToPeak), channel?.unit ?: "V"))
    }
}

@Composable
internal fun ScopePlot(live: Screen, view: ScopeInspection, adjustments: ScopeAdjustments?, resetLabel: String,
                      reset: () -> Unit, locked: Boolean, card: Boolean = false, preview: Boolean = adjustments == null) {
    val frame = view.displayed(live)
    val range = view.measure
    val text = rememberTextMeasurer()
    val labelStyle = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold, color = plotBackground)
    val tagA = remember(text, labelStyle) { text.measure("A", labelStyle) }
    val tagB = remember(text, labelStyle) { text.measure("B", labelStyle) }
    val density = LocalDensity.current
    val triggerTag = remember(text, density) {
        val style = labelStyle.copy(fontSize = with(density) { 10.dp.toSp() })
        text.measure("T", style)
    }
    Canvas(Modifier.fillMaxSize().scopeGrid().semantics {
        contentDescription = "波形"
        stateDescription = when {
            range != null -> "定格测量"
            !preview -> "USB 示波器"
            else -> "模拟波形"
        }
        if (locked) return@semantics
        onLongClick(label = "测量区间") {
            view.start(frame, view.time.columnAt(.32f), view.time.columnAt(.68f))
            true
        }
        customActions = buildList {
            add(CustomAccessibilityAction(resetLabel) {
                reset()
                true
            })
            if (range != null) for (cursor in Cursor.entries) for (step in listOf(-1, 1)) {
                add(CustomAccessibilityAction("游标 $cursor" + if (step < 0) " 左移一列" else " 右移一列") {
                    val current = if (cursor == Cursor.A) range.a else range.b
                    view.place(cursor, (current + step).coerceIn(0, scopeColumns - 1))
                    true
                })
            }
        }
    }.then(if (locked) Modifier else Modifier.inspectWaveform(view, live, adjustments, card))) {
        val (time, vertical) = view.axes(frame, adjustments)
        if (range != null) {
            val left = size.width * view.time.fractionAt(minOf(range.a, range.b))
            val right = size.width * view.time.fractionAt(maxOf(range.a, range.b))
            drawRect(cursorTint.copy(alpha = .10f), Offset(left, 0f), Size(right - left, size.height))
        }
        drawTraces(frame, time, vertical)
        frame.horizontalOffset?.let { offset ->
            val x = size.width * time.fractionAt(scopeColumns / 2 - offset)
            val edge = 6.dp.toPx()
            val anchor = x.coerceIn(edge, maxOf(edge, size.width - edge))
            val marker = Path().apply {
                moveTo(anchor - edge, 0f)
                lineTo(anchor + edge, 0f)
                lineTo(anchor + edge, edge * 2)
                lineTo(x.coerceIn(0f, size.width), edge * 2.7f)
                lineTo(anchor - edge, edge * 2)
                close()
            }
            drawPath(marker, triggerColor)
            drawText(triggerTag, topLeft = Offset(anchor - triggerTag.size.width / 2f, 0f))
        }
        if (range != null) clipRect {
            val channel = view.channel(frame)
            val pad = 4.dp.toPx()
            val dashed = PathEffect.dashPathEffect(floatArrayOf(pad, pad))
            for (cursor in Cursor.entries) {
                val col = if (cursor == Cursor.A) range.a else range.b
                val x = size.width * view.time.fractionAt(col)
                if (x < 0 || x > size.width) continue
                drawLine(cursorTint, Offset(x, 0f), Offset(x, size.height), 1.5.dp.toPx(),
                    pathEffect = if (cursor == Cursor.B) dashed else null)
                if (channel >= 0) {
                    val data = frame.channels[channel].data
                    val stride = data.size / scopeColumns
                    val code = (data[col * stride] + data[(col + 1) * stride - 1]) / 2f
                    val axis = view.vertical[channel]
                    val y = size.height * (.5f + axis.shift - code * axis.zoom / 200f)
                    drawCircle(plotBackground, 4.dp.toPx(), Offset(x, y))
                    drawCircle(traceColors[channel], 4.dp.toPx(), Offset(x, y), style = Stroke(2.dp.toPx()))
                }
                val tag = if (cursor == Cursor.A) tagA else tagB
                val w = tag.size.width + 2 * pad
                val tagX = (if (cursor == Cursor.A) x - w else x).coerceIn(0f, (size.width - w).coerceAtLeast(0f))
                drawRoundRect(cursorTint, Offset(tagX, pad), Size(w, tag.size.height + pad),
                    androidx.compose.ui.geometry.CornerRadius(pad))
                drawText(tag, topLeft = Offset(tagX + pad, pad * 1.5f))
            }
        }
    }
}

@Composable
private fun ScopeSideControls(frame: Screen, view: ScopeInspection, busy: Boolean,
                              adjustments: ScopeAdjustments?, wheel: WheelVisibility,
                              locked: Boolean, send: (Setting) -> Unit) {
    val target = wheel.axis
    val index = target.channel
    val channel = index?.let { frame.channels.getOrNull(it) }
    if (index != null && (channel == null || channel.data.isEmpty())) {
        LaunchedEffect(target) { wheel.expanded = false }
        return
    }
    val live = view.measure == null
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val font = minOf(density.fontScale, maxWidth.value / 320f, (maxHeight.value - 20) / 80f).coerceAtLeast(1f)
        CompositionLocalProvider(LocalDensity provides Density(density.density, font)) {
            WheelSlide(Modifier.align(Alignment.CenterStart).offset(x = 42.dp), wheel, locked,
                adjustments?.changingScale(target, frame) == true && live) {
                val panel = Modifier.width((96 * font).dp + 12.dp)
                    .background(scopePanelBackground, RoundedCornerShape(12.dp))
                    .padding(horizontal = 6.dp, vertical = 8.dp)
                if (channel == null || index == null) {
                    ScaleControl(panel, wheel, "时基", frame.timebase, "s", timebases,
                        view.time, target, frame, adjustments, live, !busy && !locked, { view.time = it }) {
                        send(Setting(target.scalePath, it))
                    }
                } else {
                    ScaleControl(panel, wheel, "${channel.name} 档位", channel.scale, channel.unit,
                        remember(channel.scale, channel.probe) { channel.scaleChoices() },
                        view.vertical[index], target, frame, adjustments, live, !busy && !locked, { view.vertical[index] = it }) {
                        send(Setting(target.scalePath, it))
                    }
                }
            }
        }
    }
}

@Composable
private fun ScaleControl(modifier: Modifier, visibility: WheelVisibility, label: String, raw: String, unit: String, choices: List<String>,
                         axis: ScopeAxis, target: ScopeDeviceAxis, frame: Screen, adjustments: ScopeAdjustments?,
                         live: Boolean, enabled: Boolean,
                         move: (ScopeAxis) -> Unit, send: (String) -> Unit) {
    var open by remember(label, live) { mutableStateOf(false) }
    DisposableEffect(open, visibility) {
        visibility.menu = open
        onDispose { visibility.menu = false }
    }
    val device = adjustments?.takeIf { live }
    val horizontal = target == ScopeDeviceAxis.TIME
    val position = target.position(frame)
    val tint = target.channel?.let { traceColors[it] } ?: Color.White
    val canAdjust = device == null || position != null
    Box(modifier) {
        if (live && quantity(raw) != null && choices.isNotEmpty()) {
            key(target, choices) {
                ScopeWheel(label, raw, unit, choices, tint, enabled,
                    device?.changingScale(target, frame) == true,
                    if (canAdjust) ({ open = true }) else null) { value ->
                    if (device != null) device.add(ScopeAdjustment.Scale(target, 0, value)) else send(value)
                }
            }
        } else {
            Column(Modifier.fillMaxWidth().heightIn(min = 54.dp)
                .clickable(enabled = canAdjust, role = Role.Button) { open = true }.padding(horizontal = 5.dp),
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(label, color = tint, fontSize = 12.sp)
                Text(axis.division(raw, unit), color = tint, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        if (open) DropdownMenu(expanded = true, onDismissRequest = { open = false }, modifier = Modifier.width(296.dp)) {
            if (device != null && position != null) {
                Text("$label · 位置  ${number(position.toDouble() / codesPerDivision)} 格",
                    Modifier.padding(start = 12.dp, top = 8.dp), color = muted, fontSize = 13.sp)
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                    val directions = if (horizontal) listOf("左移", "右移") else listOf("上移", "下移")
                    for ((index, direction) in directions.withIndex()) {
                        val codes = if (index == 0) 5 else -5
                        TextButton(modifier = Modifier.weight(1f).heightIn(min = 48.dp), enabled = enabled,
                            onClick = { device.add(ScopeAdjustment.Move(target, codes)) }) {
                            Text("$direction 0.2 格")
                        }
                    }
                }
            } else AxisControls(Modifier.fillMaxWidth(), "显示微调", axis.division(raw, unit), axis, horizontal, move)
        }
    }
}

@Composable
internal fun ScopeButton(label: String, icon: (DrawScope, Color) -> Unit, action: () -> Unit,
                        enabled: Boolean = true) {
    val tint = if (enabled) ink else muted
    Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp))
        .scopeAction(enabled, action = action)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(24.dp)) {
            scale(size.width / 24f, pivot = Offset.Zero) { icon(this, tint) }
        }
    }
}

private fun backIcon(canvas: DrawScope, tint: Color) = with(canvas) {
    val arrow = Path().apply {
        moveTo(15f, 4f)
        lineTo(7f, 12f)
        lineTo(15f, 20f)
    }
    drawPath(arrow, tint, style = Stroke(2.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

internal fun cursorIcon(canvas: DrawScope, tint: Color) = with(canvas) {
    for (x in listOf(3f, 21f)) {
        drawLine(tint, Offset(x, 3f), Offset(x, 21f), 1.8f, StrokeCap.Round)
    }
    val span = Path().apply {
        moveTo(9f, 9f)
        lineTo(6f, 12f)
        lineTo(9f, 15f)
        moveTo(6f, 12f)
        lineTo(18f, 12f)
        moveTo(15f, 9f)
        lineTo(18f, 12f)
        lineTo(15f, 15f)
    }
    drawPath(span, tint, style = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun rulerIcon(canvas: DrawScope, tint: Color) = with(canvas) {
    drawRoundRect(tint, Offset(2f, 6f), Size(20f, 12f),
        androidx.compose.ui.geometry.CornerRadius(2f), style = Stroke(1.8f))
    for (i in 1..4) {
        val x = 2f + i * 4f
        drawLine(tint, Offset(x, 6f), Offset(x, if (i % 2 == 0) 12f else 10f), 1.6f)
    }
}

internal fun resetIcon(canvas: DrawScope, tint: Color) = with(canvas) {
    drawArc(tint, -135f, 315f, false, Offset(3.5f, 3.5f), Size(17f, 17f),
        style = Stroke(2f, cap = StrokeCap.Round))
    val head = Path().apply {
        moveTo(5f, 1.5f)
        lineTo(5f, 7f)
        lineTo(10.5f, 7f)
    }
    drawPath(head, tint, style = Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun pauseIcon(canvas: DrawScope, tint: Color) = with(canvas) {
    for (x in listOf(8f, 16f)) drawLine(tint, Offset(x, 5.5f), Offset(x, 18.5f), 4f, StrokeCap.Round)
}

private fun playIcon(canvas: DrawScope, tint: Color) = with(canvas) {
    val triangle = Path().apply {
        moveTo(6f, 3f)
        lineTo(21f, 12f)
        lineTo(6f, 21f)
        close()
    }
    drawPath(triangle, tint)
}

@Composable
private fun AxisControls(modifier: Modifier, label: String, scale: String, axis: ScopeAxis, horizontal: Boolean,
                         change: (ScopeAxis) -> Unit) {
    Row(modifier.padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            Text(label, color = muted, fontSize = 12.sp)
            Text(scale, Modifier.horizontalScroll(rememberScrollState()), color = ink, fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        // One tenth of a division on the 12 × 8 graticule.
        val step = if (horizontal) 1f / 120 else 1f / 80
        @Composable fun key(symbol: String, description: String, target: ScopeAxis) {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp))
                .clickable(enabled = axis != target, role = Role.Button) { change(target) }
                .semantics { contentDescription = "$label$description" }, contentAlignment = Alignment.Center) {
                Text(symbol, color = if (axis == target) muted else accent, fontSize = 22.sp,
                    modifier = Modifier.clearAndSetSemantics {})
            }
        }
        key(if (horizontal) "←" else "↑", if (horizontal) "左移" else "上移", axis.transform(-step, 1f))
        key(if (horizontal) "→" else "↓", if (horizontal) "右移" else "下移", axis.transform(step, 1f))
        key("−", "缩小", axis.transform(0f, 1f / 1.05f))
        key("+", "放大", axis.transform(0f, 1.05f))
    }
}
