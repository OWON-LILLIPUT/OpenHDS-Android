package local.openhds.mobile

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.material.DropdownMenu
import androidx.compose.ui.unit.IntOffset
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

internal data class HostStatus(val bluetooth: String = "—", val power: String = "—")
internal val triggerColor = Color(0xffffab40)

@Stable
internal class WheelVisibility {
    var expanded by mutableStateOf(false)
    var held by mutableStateOf(false)
    var menu by mutableStateOf(false)
    var activity by mutableIntStateOf(0)

    fun toggle() {
        expanded = !expanded
        activity++
    }
}

@Composable
internal fun WheelSlide(modifier: Modifier, state: WheelVisibility, left: Boolean,
                        locked: Boolean, waiting: Boolean, content: @Composable () -> Unit) {
    LaunchedEffect(state.expanded, state.held, state.menu, state.activity, waiting) {
        if (state.expanded && !state.held && !state.menu && !waiting) {
            delay(3000)
            state.expanded = false
        }
    }
    val direction = if (left) -1 else 1
    AnimatedVisibility(state.expanded && !locked, modifier,
        enter = slideInHorizontally(tween(220)) { direction * it } + fadeIn(tween(160)),
        exit = slideOutHorizontally(tween(220)) { direction * it } + fadeOut(tween(200))) {
        Box(Modifier.onPreviewKeyEvent { state.activity++; false }.pointerInput(state) {
            try {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        state.held = event.changes.any { it.pressed }
                        if (event.type == PointerEventType.Scroll) state.activity++
                    }
                }
            } finally {
                state.held = false
            }
        }) { content() }
    }
}

internal data class TriggerWindow(val center: Float, val width: Float, val secondsPerCode: Double) {
    // Pan the overview beyond its edges without changing the drag sensitivity.
    val span get() = width * 10f
    val origin: Float get() {
        val travel = (span - width) / 2
        return center - center.coerceIn(-travel, travel)
    }
    val interval: String get() {
        fun time(code: Float) = (if (code > 0f) "+" else "") + scopeValue(code * secondsPerCode, "s")
        return time(center - width / 2) + " … " + time(center + width / 2)
    }
}

@Composable
internal fun BoxWithConstraintsScope.TimeHandle(window: TriggerWindow, move: ((Int) -> Unit)?) {
    if (move == null) return
    val latest by rememberUpdatedState(move)
    val position by rememberUpdatedState(window.center)
    val width = constraints.maxWidth.toFloat()
    val touch = with(LocalDensity.current) { 48.dp.toPx() }
    val x = width * (.5f - window.center / window.width)
    val start = (x - touch / 2).coerceIn(0f, maxOf(0f, width - touch))
    Box(Modifier.offset { IntOffset(start.roundToInt(), 0) }.size(48.dp)
        .semantics { contentDescription = "水平触发位置"; stateDescription = window.interval }
        .pointerInput(width, window.width) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                var code = position
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    val dx = change.position.x - change.previousPosition.x
                    change.consume()
                    if (dx != 0f) {
                        code -= dx * window.width / width
                        latest(code.roundToInt())
                    }
                    if (!change.pressed) break
                }
            }
        })
}

@Composable
private fun TimeNavigator(window: TriggerWindow, move: ((Int) -> Unit)?) {
    val latest by rememberUpdatedState(move)
    val current by rememberUpdatedState(window)
    val input = if (move == null) Modifier else Modifier.pointerInput(window.width, window.secondsPerCode) {
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            val start = current
            val perPixel = start.span / size.width
            val at = start.origin + (down.position.x - size.width / 2f) * perPixel
            val onHandle = abs(at - start.center) <= maxOf(start.width / 2, 12.dp.toPx() * perPixel)
            var dragging = false
            var last = start.center.roundToInt()
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.singleOrNull { it.id == down.id } ?: break
                if (change.isConsumed || event.changes.size > 1) break
                change.consume()
                val dx = change.position.x - down.position.x
                if (abs(dx) >= (if (onHandle) 1f else viewConfiguration.touchSlop)) dragging = true
                val target = when {
                    dragging -> start.center + dx * perPixel
                    !change.pressed && !onHandle -> {
                        val travel = (start.span - start.width) / 2
                        at.coerceIn(start.origin - travel, start.origin + travel)
                    }
                    else -> start.center
                }
                val code = target.roundToInt()
                if (code != last) latest?.invoke(code)
                last = code
                if (!change.pressed) break
            }
        }
    }
    Canvas(Modifier.size(104.dp, 48.dp).semantics {
        contentDescription = "触发时间视窗"
        stateDescription = window.interval
    }.then(input)) {
        val pixels = size.width / window.span
        val w = window.width * pixels
        val x = (center.x + (window.center - window.origin) * pixels - w / 2).coerceIn(0f, size.width - w)
        val half = 6.dp.toPx()
        drawLine(cursorTint.copy(alpha = .45f), Offset(0f, center.y), Offset(size.width, center.y), 2.dp.toPx())
        val top = Offset(x, center.y - half)
        val box = Size(w, 2 * half)
        drawRect(Color(0xff79baff).copy(alpha = .36f), top, box)
        drawRect(Color(0xff79baff), top, box, style = Stroke(1.dp.toPx()))
        val zero = center.x - window.origin * pixels
        if (zero in 0f..size.width) {
            drawLine(triggerColor, Offset(zero, center.y - half * 1.5f),
                Offset(zero, center.y + half * 1.5f), 2.dp.toPx())
        } else {
            val tip = if (zero < 0f) 0f else size.width
            val base = if (zero < 0f) half else size.width - half
            drawPath(Path().apply {
                moveTo(tip, center.y)
                lineTo(base, center.y - half)
                lineTo(base, center.y + half)
                close()
            }, triggerColor)
        }
    }
}

@Composable
internal fun ScopeStatus(frame: Screen, level: String, modifier: Modifier,
                         window: TriggerWindow?, move: ((Int) -> Unit)?) {
    val state = if (!frame.running) "STOP" else when (frame.runStatus.uppercase()) {
        "TRIG" -> "Trig"
        "READY" -> "Ready"
        "AUTO" -> "Auto"
        "SCAN" -> "Scan"
        else -> "Run"
    }
    val edge = if (frame.edge.equals("RISe", true)) "↗" else "↘"
    val coupling = frame.triggerCoupling.takeIf { it.isNotBlank() }?.let { " $it" }.orEmpty()
    Row(modifier.background(plotBackground).horizontalScroll(rememberScrollState())
        .padding(horizontal = 10.dp, vertical = 0.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(state, color = if (frame.running) Color(0xff73e3a3) else triggerColor, fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold)
        if (window != null) {
            TimeNavigator(window, move)
            Text(window.interval, color = Color.White, fontSize = 12.sp, maxLines = 1)
        }
        Text("${frame.source}$coupling $edge $level", color = triggerColor, fontSize = 13.sp)
    }
}

@Composable
internal fun ScopeDetails(frame: Screen, window: TriggerWindow?) {
    var details by remember { mutableStateOf(false) }
    Box {
        Text("详情 ▾", Modifier.clickable { details = true }.padding(horizontal = 12.dp, vertical = 15.dp),
            color = cursorTint, fontSize = 13.sp)
        DropdownMenu(expanded = details, onDismissRequest = { details = false }) {
            val host = hostStatus()
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (window != null) Text("中心偏移  ${scopeValue(window.center * window.secondsPerCode, "s")}",
                    color = cursorTint, fontSize = 12.sp)
                if (frame.depth.isNotBlank()) Text("存储深度  ${frame.depth} 点", color = cursorTint, fontSize = 12.sp)
                Text("本机蓝牙 ${host.bluetooth}", color = cursorTint, fontSize = 12.sp)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Canvas(Modifier.size(18.dp, 10.dp).semantics { contentDescription = "本机电量" }) {
                        val body = size.width - 2.dp.toPx()
                        drawRoundRect(cursorTint, size = Size(body, size.height),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()), style = Stroke(1.dp.toPx()))
                        drawLine(cursorTint, Offset(size.width, center.y / 2), Offset(size.width, 1.5f * center.y), 1.dp.toPx())
                        val percent = host.power.filter { it.isDigit() }.toIntOrNull()
                        if (percent != null) {
                            val inset = 1.5.dp.toPx()
                            drawRect(cursorTint, Offset(inset, inset), Size((body - 2 * inset) * percent / 100, size.height - 2 * inset))
                        }
                    }
                    Text(host.power, color = cursorTint, fontSize = 12.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ScopeScales(modifier: Modifier, frame: Screen, view: ScopeInspection, locked: Boolean,
                        busy: Boolean, left: WheelVisibility, right: WheelVisibility, send: (Setting) -> Unit) {
    val font = LocalDensity.current.fontScale
    Row(modifier.horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        @Composable fun value(text: String, tint: Color, action: String, enabled: Boolean, click: () -> Unit) {
            Box(Modifier.heightIn(min = 48.dp).clickable(enabled = enabled && !locked,
                role = Role.Button, onClickLabel = action, onClick = click).padding(horizontal = 7.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center) {
                Text(text, color = tint, fontSize = minOf(13f, 19f / font).sp, fontWeight = FontWeight.SemiBold,
                    style = TextStyle(shadow = Shadow(Color.Black, blurRadius = 4f)), maxLines = 1)
            }
        }
        value("M  " + view.time.division(frame.timebase, "s"), Color.White,
            if (left.expanded) "收起时基" else "展开时基", true) { left.toggle() }
        frame.channels.forEachIndexed { i, ch ->
            val on = ch.data.isNotEmpty()
            val active = view.channel(frame) == i
            val tint = if (on) traceColors[i] else Color(0xff9299a6)
            val canToggle = !locked && !busy && view.measure == null
            val action = (if (on) "关闭" else "开启") + ch.name
            val toggle = {
                right.expanded = false
                if (!on) view.selected = i
                send(Setting(":${ch.name}:DISPlay", if (on) "OFF" else "ON"))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp)
                    .semantics {
                        selected = active
                        if (canToggle) customActions = listOf(CustomAccessibilityAction(action) {
                            toggle()
                            true
                        })
                    }
                    .combinedClickable(enabled = !locked && (on || canToggle), role = Role.Button,
                        onClickLabel = "选择${ch.name}",
                        onDoubleClick = if (canToggle) toggle else null,
                        onClick = {
                            if (on) {
                                view.selected = i
                                right.expanded = false
                            }
                        }).padding(horizontal = 5.dp), contentAlignment = Alignment.Center) {
                    Text("${ch.name}  " + if (on) ch.coupling else "关闭",
                        color = tint, fontSize = minOf(13f, 19f / font).sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1)
                    if (active) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp)
                        .size(18.dp, 2.dp).background(tint))
                }
                if (on) value(view.vertical[i].division(ch.scale, ch.unit), tint, "切换${ch.name}档位滚轮", true) {
                    if (active) right.toggle() else {
                        view.selected = i
                        right.expanded = true
                        right.activity++
                    }
                }
            }
        }
    }
}

@Composable
internal fun ScopeMarkers(frame: Screen, view: ScopeInspection, device: ScopeAdjustments?, locked: Boolean,
                          left: WheelVisibility, right: WheelVisibility, send: (Setting) -> Unit) {
    val axes = view.axes(frame, device).second
    val live = view.measure == null
    val latest by rememberUpdatedState(frame)
    val transmit by rememberUpdatedState(send)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height = constraints.maxHeight.toFloat()
        if (height <= 0f) return@BoxWithConstraints
        val density = LocalDensity.current
        val edge = with(density) { 9.dp.toPx() }
        val touch = with(density) { 48.dp.toPx() }
        val origins = frame.channels.mapIndexed { i, channel ->
            val axis = axes[i]
            height * (.5f + axis.shift - (channel.offset ?: 0) * axis.zoom / (8 * codesPerDivision))
        }
        frame.channels.forEachIndexed { index, trace ->
            if (trace.data.isEmpty()) return@forEachIndexed
            val axis = channelAxis(index) ?: return@forEachIndexed
            val scale = quantity(trace.scale)?.takeIf { it > 0 } ?: return@forEachIndexed
            val transform = axes[index]
            val origin = origins[index]
            val pixels = height * transform.zoom / axis.visibleCodes
            val enabled = !locked && live && device?.changingScale(axis, frame) != true
            for (trigger in listOf(false, true)) {
                if (trigger && frame.source != trace.name) continue
                val level = if (!trigger) 0.0 else
                    (if (live) device?.triggerLevel(frame) else null) ?: quantity(frame.level) ?: continue
                val raw = origin - (level * codesPerDivision / scale).toFloat() * pixels
                val y = raw.coerceIn(edge, maxOf(edge, height - edge))
                val other = 1 - index
                val nearby = !trigger && frame.channels.getOrNull(other)?.data?.isNotEmpty() == true &&
                    abs(origins[other].coerceIn(edge, maxOf(edge, height - edge)) - y) < touch
                // Keep adjacent labels directly draggable even when their padded targets overlap.
                val hitHeight = if (nearby) edge * 2 else touch
                val tint = if (trigger) triggerColor else traceColors[index]
                val label = if (trigger) "触发电平" else "${trace.name} 偏置"
                val top = (y - hitHeight / 2).coerceIn(0f, maxOf(0f, height - hitHeight)).roundToInt()
                var dragging by remember(index, trigger) { mutableStateOf(false) }
                val position = if (live && device != null) device.projectedPosition(frame, axis)
                    else ((.5f - origin / height) * axis.visibleCodes).roundToInt()
                val value = scopeValue(if (trigger) level else position * scale / codesPerDivision, trace.unit)
                if (dragging) {
                    Canvas(Modifier.fillMaxSize()) {
                        drawLine(tint.copy(alpha = .75f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                    }
                    Text("$label  $value", Modifier.align(Alignment.TopCenter).background(plotBackground)
                        .padding(6.dp), color = tint, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
                val currentY by rememberUpdatedState(y)
                val currentOrigin by rememberUpdatedState(origin)
                val drag = if (!enabled) Modifier else Modifier.pointerInput(axis, trigger, height, scale, pixels, device) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        var target = currentY
                        var last = target
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (change.isConsumed || event.changes.size > 1) break
                                val dy = change.position.y - change.previousPosition.y
                                change.consume()
                                target = (target + dy).coerceIn(0f, height)
                                if (abs(target - last) >= pixels * .5f) {
                                    dragging = true
                                    left.expanded = false
                                    right.expanded = false
                                    if (trigger) {
                                        val codes = ((currentOrigin - target) / pixels).roundToInt()
                                        val volts = codes * scale / codesPerDivision
                                        if (device == null) {
                                            transmit(Setting(":TRIGger:EDGe:LEVel", number(volts) + "V"))
                                        } else if (device.triggerLevel(latest) != volts) {
                                            device.add(ScopeAdjustment.Trigger(axis, volts))
                                        }
                                    } else {
                                        view.selected = index
                                        if (device != null) {
                                            val codes = ((.5f - target / height) * axis.visibleCodes).roundToInt()
                                            device.drag(latest, axis, codes - device.projectedPosition(latest, axis))
                                        } else {
                                            view.vertical[index] = view.vertical[index].transform((target - last) / height, 1f)
                                        }
                                    }
                                    last = target
                                }
                                if (!change.pressed) break
                            }
                        } finally {
                            dragging = false
                        }
                    }
                }
                Box(Modifier.align(if (trigger) Alignment.TopEnd else Alignment.TopStart)
                    .zIndex(if (!trigger && view.channel(frame) == index) 1f else 0f)
                    .offset { IntOffset(0, top) }
                    .size(48.dp, with(density) { hitHeight.toDp() }).semantics { contentDescription = label; stateDescription = value }.then(drag)) {
                    val inset = with(density) { (y - top - edge).toDp() }
                    Box(Modifier.align(if (trigger) Alignment.TopEnd else Alignment.TopStart)
                        .offset(y = inset).size(22.dp, 18.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            val start = if (trigger) size.width else 0f
                            val tip = size.width - start
                            val body = start + (tip - start) * .72f
                            drawPath(Path().apply {
                                moveTo(start, 0f)
                                lineTo(body, 0f)
                                lineTo(tip, center.y)
                                lineTo(body, size.height)
                                lineTo(start, size.height)
                                close()
                            }, tint)
                        }
                        Text(if (trigger) "T" else (index + 1).toString(),
                            Modifier.offset(x = if (trigger) 2.dp else (-2).dp),
                            color = plotBackground, fontSize = with(density) { 11.dp.toSp() }, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

internal fun cameraIcon(canvas: DrawScope, color: Color) = with(canvas) {
    drawRoundRect(color, Offset(2f, 6f), Size(20f, 14f),
        androidx.compose.ui.geometry.CornerRadius(3f), style = Stroke(1.7f))
    drawLine(color, Offset(8f, 3.5f), Offset(16f, 3.5f), 1.8f)
    drawCircle(color, 4f, Offset(12f, 13f), style = Stroke(1.7f))
}

internal fun lockIcon(canvas: DrawScope, color: Color, locked: Boolean) = with(canvas) {
    drawRoundRect(color, Offset(4f, 10f), Size(16f, 12f),
        androidx.compose.ui.geometry.CornerRadius(2f), style = Stroke(1.8f))
    drawArc(color, 180f, if (locked) 180f else 155f, false, Offset(7f, 2f), Size(10f, 12f), style = Stroke(1.8f))
    drawLine(color, Offset(7f, 8f), Offset(7f, 10f), 1.8f)
    if (locked) drawLine(color, Offset(17f, 8f), Offset(17f, 10f), 1.8f)
    drawLine(color, Offset(12f, 14f), Offset(12f, 18f), 2f)
}
