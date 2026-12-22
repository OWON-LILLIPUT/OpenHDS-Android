package local.openhds.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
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
internal val plotBackground = Color(0xff0b0e14)
internal val scopePanelBackground = Color(0xff1e1e1e)
private val scopeBarInset = 8.dp
internal val cursorTint = Color(0xffd3e2ff)
internal val scopeReadingStyle = TextStyle(fontFeatureSettings = "tnum")

internal fun DrawScope.scopeGrid() {
    val grid = Color.White.copy(alpha = .14f)
    val centerLine = Color.White.copy(alpha = .34f)
    for (index in 0..12) {
        val x = floor((size.width - 1f) * index / 12f) + .5f
        drawLine(if (index == 6) centerLine else grid, Offset(x, 0f), Offset(x, size.height), 1f)
    }
    for (index in 0..8) {
        val y = floor((size.height - 1f) * index / 8f) + .5f
        drawLine(if (index == 4) centerLine else grid, Offset(0f, y), Offset(size.width, y), 1f)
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

private inline fun Trace.forEachColumn(size: Size, time: ScopeAxis, volts: ScopeAxis,
                                      draw: (Offset, Offset, Offset) -> Unit) {
    if (data.isEmpty()) return
    val stride = data.size / scopeColumns
    val baseline = size.height * (.5f + volts.shift)
    val gain = size.height * volts.zoom / 200f
    for (i in 0 until scopeColumns) {
        val x = size.width * time.fractionAt(i)
        val top = Offset(x, baseline - data[i * stride] * gain)
        val bottom = Offset(x, baseline - data[i * stride + stride - 1] * gain)
        draw(top, bottom, (top + bottom) / 2f)
    }
}

internal fun DrawScope.drawTraces(screen: Screen, time: ScopeAxis = ScopeAxis(),
                                  vertical: List<ScopeAxis> = emptyList(), width: Float = 1.5.dp.toPx()) {
    clipRect {
        screen.channels.forEachIndexed { index, channel ->
            val path = Path()
            var first = true
            channel.forEachColumn(size, time, vertical.getOrNull(index) ?: ScopeAxis()) { top, bottom, mid ->
                if (top != bottom) drawLine(traceColors[index], top, bottom, width)
                if (first) path.moveTo(mid.x, mid.y) else path.lineTo(mid.x, mid.y)
                first = false
            }
            drawPath(path, traceColors[index], style = Stroke(width, join = StrokeJoin.Round))
        }
    }
}

// Hit-test the same line segments and min/max pairs that drawTraces displays.
internal fun Trace.distanceTo(point: Offset, size: Size, time: ScopeAxis, volts: ScopeAxis): Float {
    var nearest = Float.POSITIVE_INFINITY
    fun measure(a: Offset, b: Offset) {
        val line = b - a
        val relative = point - a
        val dot = relative.x * line.x + relative.y * line.y
        val t = (dot / line.getDistanceSquared().coerceAtLeast(.0001f)).coerceIn(0f, 1f)
        nearest = minOf(nearest, (relative - line * t).getDistanceSquared())
    }
    var last: Offset? = null
    forEachColumn(size, time, volts) { first, second, mid ->
        if (first != second) measure(first, second)
        last?.let { measure(it, mid) }
        last = mid
    }
    return kotlin.math.sqrt(nearest)
}

@Composable
internal fun ScopeDetail(screen: Screen, busy: Boolean, exit: () -> Unit,
                         adjustments: ScopeAdjustments? = null,
                         controlModifier: Modifier = Modifier,
                         send: (Setting) -> Unit) {
    val view = remember { ScopeInspection() }
    val frame = view.displayed(screen)
    val index = view.channel(frame)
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
    fun toggleMeasure() {
        if (view.measure == null) view.start(frame, view.time.columnAt(.32f), view.time.columnAt(.68f))
        else view.measure = null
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
    InstrumentTheme(dark = true) {
        Column(Modifier.fillMaxSize().background(plotBackground)) {
            BoxWithConstraints(Modifier.fillMaxWidth().background(scopePanelBackground)
                .then(controlModifier).padding(horizontal = scopeBarInset)) {
                val font = LocalDensity.current.fontScale
                val autoWidth = (20 + 40 * font).coerceAtLeast(48f).dp
                val available = (maxWidth - autoWidth - 4.dp).value
                val inline = available >= 290 + 230 * font
                val showReset = available >= 286 + 78 * font
                val compactMeasure = available < 250 + 58 * font || font > 1.5f
                Column {
                    val toolbar = if (available < 256) Modifier.horizontalScroll(rememberScrollState()) else Modifier
                    Row(Modifier.fillMaxWidth().then(toolbar).padding(vertical = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        val accentColor = accent
                        ScopeButton("返回", ::backIcon, exit)
                        Box(Modifier.weight(1f)) {
                            if (inline) ScopeReadings(frame, channel, span, adjustments != null)
                        }
                        ScopeButton(if (locked) "解锁操作" else "锁定操作",
                            { canvas, tint -> lockIcon(canvas, if (locked) accentColor else tint, locked) }, {
                                locked = !locked
                                wheel.expanded = false
                                notice = if (locked) "操作已锁定" else "操作已解锁"
                            })
                        ScopeButton("保存截图", ::cameraIcon, ::save, enabled = !saving)
                        if (showReset) ScopeButton(resetLabel, ::resetIcon, reset, enabled = !locked)
                        val label = if (span == null) "测量" else if (screen.running) "返回实时" else "返回波形"
                        Row(Modifier.width(if (compactMeasure) 48.dp else (38 + 58 * font).dp).heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (span == null) accentColor.copy(alpha = .10f) else accentColor)
                            .semantics { if (compactMeasure) contentDescription = label }
                            .clickable(enabled = channel != null && !locked, role = Role.Button) { toggleMeasure() },
                            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                            val color = if (span == null) accentColor else MaterialTheme.colors.onPrimary
                            if (span == null || compactMeasure) {
                                Canvas(Modifier.size(20.dp)) {
                                    scale(size.width / 24f, pivot = Offset.Zero) { if (span == null) rulerIcon(this, color) else backIcon(this, color) }
                                }
                                if (!compactMeasure) Spacer(Modifier.width(5.dp))
                            }
                            if (!compactMeasure) Text(label, color = color, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                        val canAuto = !busy && !locked && span == null && adjustments?.queued != true
                        Box(Modifier.width(autoWidth).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                            .background(accentColor.copy(alpha = .10f))
                            .semantics { contentDescription = "AUTO 自动设置示波器" }
                            .clickable(enabled = canAuto, role = Role.Button) {
                                wheel.expanded = false
                                view.reset()
                                send(scopeAutoSet)
                            }, contentAlignment = Alignment.Center) {
                            Text("AUTO", color = if (canAuto) accentColor else muted, fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                        ScopeButton(if (screen.running) "暂停采集" else "运行采集",
                            if (screen.running) ::pauseIcon else ::playIcon,
                            { send(Setting(":RUNNing", if (screen.running) "STOP" else "RUN")) },
                            enabled = !busy && !locked)
                    }
                    if (!inline) {
                        ScopeReadings(frame, channel, span, adjustments != null)
                    }
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).background(plotBackground)) {
                ScopePlot(screen, view, adjustments, resetLabel, reset, locked || busy)
                if (channel == null) Text("双击下方 CH1 或 CH2 开启通道", Modifier.align(Alignment.Center),
                    color = Color.White, fontSize = 15.sp)
                Box(controlModifier) {
                    ScopeSideControls(frame, view, busy, adjustments, wheel, locked, send)
                }
                if (window != null) TimeHandle(window, move)
                Box(controlModifier) {
                    ScopeMarkers(frame, view, adjustments, locked || busy, wheel, send)
                }
                notice?.let { message ->
                    Surface(Modifier.align(Alignment.TopCenter).padding(6.dp),
                        color = MaterialTheme.colors.surface, shape = RoundedCornerShape(10.dp), elevation = 3.dp) {
                        Text(message, Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite }, color = ink, fontSize = 14.sp)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().background(scopePanelBackground)
                .then(controlModifier).padding(horizontal = scopeBarInset),
                verticalAlignment = Alignment.CenterVertically) {
                BoxWithConstraints(Modifier.weight(1f)) {
                    Row(Modifier.horizontalScroll(rememberScrollState()).widthIn(min = maxWidth),
                        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        ScopeScales(frame, view, locked, busy, wheel, send)
                        ScopeTriggerReading(frame, if (span == null) adjustments?.triggerLevel(frame) else null)
                    }
                }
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
                        textAlign = androidx.compose.ui.text.style.TextAlign.End)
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
private fun ScopeReadings(frame: Screen, channel: Trace?, span: ScopeMeasure?, usb: Boolean) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 3.dp),
        verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        @Composable fun Reading(label: String, value: String) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                Text(label, color = muted, fontSize = 12.sp, maxLines = 2)
                BoxWithConstraints {
                    val narrow = maxWidth.value < 100 * LocalDensity.current.fontScale
                    Text(if (narrow) value.replaceFirst(" ", "\n") else value,
                        color = ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                        style = scopeReadingStyle, maxLines = 2)
                }
            }
        }
        if (span != null) {
            Reading("定格 · Δt", scopeValue(span.duration(), "s"))
            Reading("${channel?.name.orEmpty()} 区间峰峰值",
                scopeValue(channel?.let(span::peakToPeak), channel?.unit ?: "V"))
        } else {
            Reading("${channel?.name.orEmpty()} 频率",
                scopeValue(channel?.frequency?.takeIf { it.isFinite() && it > 0 }, "Hz"))
            val state = "采样率"
            Reading((if (usb) "USB · " else "模拟 · ") + state, frame.rate)
        }
    }
}

@Composable
private fun ScopePlot(live: Screen, view: ScopeInspection, adjustments: ScopeAdjustments?, resetLabel: String,
                      reset: () -> Unit, locked: Boolean) {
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
    Canvas(Modifier.fillMaxSize().semantics {
        contentDescription = "波形"
        stateDescription = when {
            range != null -> "定格测量"
            adjustments != null -> "USB 示波器"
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
    }.then(if (locked) Modifier else Modifier.inspectWaveform(view, live, adjustments))) {
        scopeGrid()
        val (time, vertical) = view.axes(frame, adjustments)
        for (i in 1 until 60) {
            if (i % 5 == 0) continue
            val x = size.width * i / 60
            val tick = Color.White.copy(alpha = .32f)
            drawLine(tick, Offset(x, center.y - 2.dp.toPx()), Offset(x, center.y + 2.dp.toPx()))
            if (i < 40) {
                val y = size.height * i / 40
                drawLine(tick, Offset(center.x - 2.dp.toPx(), y), Offset(center.x + 2.dp.toPx(), y))
            }
        }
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
private fun ScopeButton(label: String, icon: (DrawScope, Color) -> Unit, action: () -> Unit,
                        enabled: Boolean = true) {
    val tint = if (enabled) ink else muted
    Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp))
        .clickable(enabled = enabled, role = Role.Button, onClick = action)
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

private fun rulerIcon(canvas: DrawScope, tint: Color) = with(canvas) {
    drawRoundRect(tint, Offset(2f, 6f), Size(20f, 12f),
        androidx.compose.ui.geometry.CornerRadius(2f), style = Stroke(1.8f))
    for (i in 1..4) {
        val x = 2f + i * 4f
        drawLine(tint, Offset(x, 6f), Offset(x, if (i % 2 == 0) 12f else 10f), 1.6f)
    }
}

private fun resetIcon(canvas: DrawScope, tint: Color) = with(canvas) {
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
