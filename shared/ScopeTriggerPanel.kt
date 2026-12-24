package local.openhds.mobile

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.roundToInt

internal const val triggerLevelPath = ":TRIGger:EDGe:LEVel"
private const val sourcePath = ":TRIGger:SOURce"
private const val edgePath = ":TRIGger:EDGe"
private const val modePath = ":TRIGger:SWEep"
private val edges = mapOf("RISe" to "上升沿", "FALL" to "下降沿")
private val sources = mapOf("CH1" to "CH1", "CH2" to "CH2")

// Remove binary conversion noise before adding ticks, including when crossing zero.
private val triggerPrecision = MathContext(14)
internal fun triggerReading(volts: Double) = volts.toBigDecimal(triggerPrecision).toDouble()

private val decimalLevel = Regex("""[+-]?[0-9]*\.?[0-9]+""")

internal data class TriggerDisplay(val digits: String, val unit: String) {
    fun volts() = digits.takeIf(decimalLevel::matches)?.toDoubleOrNull()?.takeIf { it.isFinite() }?.let {
        if (unit == "mV") it.toBigDecimal().movePointLeft(3).toDouble() else it
    }?.takeIf { abs(it) <= 1e6 }
}

internal fun triggerDisplay(volts: Double): TriggerDisplay {
    val mv = volts != 0.0 && abs(volts) < 1.0
    val digits = volts.toBigDecimal().movePointRight(if (mv) 3 else 0)
        .setScale(2, RoundingMode.HALF_UP).toPlainString()
    return TriggerDisplay(digits, if (mv) "mV" else "V")
}

internal fun triggerStep(scale: Double) =
    scale.toBigDecimal(triggerPrecision).divide(codesPerDivision.toBigDecimal())

internal fun adjustedTrigger(base: Double, step: java.math.BigDecimal, ticks: Int) =
    (base.toBigDecimal() + step * ticks.toBigDecimal()).toDouble()

@Composable
internal fun TriggerPanel(frame: Screen, targets: Map<String, String>, preview: Boolean,
                          waiting: Boolean, motion: TriggerMotion, send: (Setting) -> Unit) {
    val source = targets[sourcePath] ?: frame.source
    val trace = frame.channels.firstOrNull { it.name.equals(source, true) }
    val scale = trace?.let { quantity(targets[":${it.name}:SCALe"] ?: it.scale) }
    val actual = motion.actual
    val step = scale?.takeIf { it.isFinite() && it > 0 }?.let(::triggerStep)
    val label = if (preview) "标记电平" else "触发电平"
    val focus = LocalFocusManager.current
    key(motion) {
        var draft by motion.draft
        val pending = targets[triggerLevelPath]
        val busy = waiting || targets.isNotEmpty()
        val reading = (pending?.let(::quantity) ?: actual)?.let(::triggerDisplay) ?: TriggerDisplay("", "V")
        // A late USB readback must not turn a millivolt entry into volts.
        var entry by remember { mutableStateOf(reading) }
        val display = if (draft == null) reading else entry
        val editing = draft != null
        val requester = remember { FocusRequester() }
        val begin = {
            entry = reading
            draft = TextFieldValue(display.digits, TextRange(0, display.digits.length))
        }
        fun reset() {
            draft = null
            focus.clearFocus()
        }
        Group(scopeSettingsShape) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val available = maxWidth.value / LocalDensity.current.fontScale
                val narrow = available < 308
                val stacked = available < 242
                val side = when {
                    stacked -> (40 * LocalDensity.current.fontScale).dp.coerceAtLeast(48.dp)
                    narrow -> 48.dp
                    else -> 68.dp
                }
                val invalid = draft?.let { entry.copy(digits = it.text).volts() == null } ?: false
                val tint = if (invalid) MaterialTheme.colors.error else triggerColor
                val style = scopeReadingStyle.copy(color = tint, fontWeight = FontWeight.SemiBold,
                    fontSize = if (narrow) 21.sp else 25.sp)
                @Composable fun Reading(modifier: Modifier) {
                    val input = draft
                    if (input == null) {
                        TriggerButton("编辑$label ${display.digits} ${display.unit}", modifier, !busy, begin) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(display.digits.ifEmpty { "—" }, style = style)
                                Text(display.unit, Modifier.padding(start = 5.dp), color = tint, fontSize = 16.sp)
                            }
                        }
                    } else {
                        Row(modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center) {
                            var hadFocus by remember { mutableStateOf(false) }
                            BasicTextField(input, { next ->
                                if (!busy && draft != null) {
                                    draft = next
                                    if (next.composition == null &&
                                        (input.text != next.text || input.composition != null)) {
                                        entry.copy(digits = next.text).volts()?.let(motion::move)
                                    }
                                }
                            }, Modifier.weight(1f, fill = false)
                                .width(IntrinsicSize.Min).widthIn(min = 48.dp).focusRequester(requester)
                                .onFocusChanged {
                                    if (it.isFocused) hadFocus = true else if (hadFocus) draft = null
                                }
                                .semantics { contentDescription = "$label（${display.unit}）" },
                                singleLine = true, cursorBrush = SolidColor(tint),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = { reset() }),
                                textStyle = style.copy(textAlign = TextAlign.End))
                            Text(display.unit, Modifier.padding(start = 5.dp), color = tint, fontSize = 16.sp)
                        }
                        LaunchedEffect(Unit) { requester.requestFocus() }
                    }
                }
                Column {
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (narrow && !stacked) "电平" else label,
                            if (stacked) Modifier.weight(1f) else Modifier.width(side),
                            color = muted, fontSize = 15.sp, textAlign = TextAlign.Center)
                        if (!stacked) Reading(Modifier.weight(1f))
                        Box(Modifier.width(side), contentAlignment = Alignment.Center) {
                            when {
                                pending != null -> CircularProgressIndicator(Modifier.size(18.dp), triggerColor, 2.dp)
                                else -> TriggerButton(if (editing) "收起键盘" else "输入$label",
                                    Modifier.size(48.dp), !busy, { if (editing) reset() else begin() }) {
                                    Icon(Icons.Default.Edit, null, Modifier.size(19.dp),
                                        tint = if (editing) triggerColor else if (it == ink) muted else it)
                                }
                            }
                        }
                    }
                    if (stacked) Reading(Modifier.fillMaxWidth())
                }
            }
            TriggerRuler(actual, step, motion, !busy && actual != null && step != null) {
                if (draft != null) reset()
                motion.move(it)
            }
            if (!preview) {
                Hairline()
                val enabled = !busy
                val edge = targets[edgePath] ?: frame.edge
                val mode = targets[modePath] ?: frame.sweep
                BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    val stacked = maxWidth.value < 260 * LocalDensity.current.fontScale
                    @Composable fun Items(item: Modifier) {
                        TriggerMenu("触发源", source, sources, item, enabled, sourcePath, send)
                        TriggerMenu("触发方向", edge, edges, item, enabled, edgePath, send)
                        TriggerMenu("触发模式", mode, triggerModes, item, enabled, modePath, send)
                    }
                    if (stacked) Column { Items(Modifier.fillMaxWidth()) }
                    else Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) { Items(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun TriggerButton(label: String, modifier: Modifier, enabled: Boolean, click: () -> Unit,
                          content: @Composable (Color) -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val hover by interaction.collectIsHoveredAsState()
    Box(modifier.heightIn(min = 48.dp).semantics { contentDescription = label }
        .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = click)
        .graphicsLayer { scaleX = if (pressed) .94f else 1f; scaleY = scaleX },
        contentAlignment = Alignment.Center) {
        content(when {
            !enabled -> muted.copy(alpha = .6f)
            focused || hover || pressed -> triggerColor
            else -> ink
        })
    }
}

@Composable
private fun TriggerRuler(value: Double?, step: java.math.BigDecimal?, motion: TriggerMotion,
                         enabled: Boolean, update: (Double) -> Unit) {
    val current by rememberUpdatedState(value)
    val onChange by rememberUpdatedState(update)
    fun adjust(base: Double?, ticks: Int) {
        if (base == null || step == null || !enabled) return
        val target = adjustedTrigger(base, step, ticks)
        if (abs(target) <= 1e6) onChange(target)
    }
    @Composable fun Side(delta: Int) {
        TriggerButton(if (delta < 0) "降低电平" else "提高电平", Modifier.width(48.dp), enabled,
            { adjust(value, delta) }) { tint ->
            Canvas(Modifier.size(32.dp).background(segmentTrackColor, RoundedCornerShape(50)).padding(9.dp)) {
                drawLine(tint, Offset(0f, center.y), Offset(size.width, center.y), 2.dp.toPx(), StrokeCap.Round)
                if (delta > 0) drawLine(tint, Offset(center.x, 0f), Offset(center.x, size.height), 2.dp.toPx(), StrokeCap.Round)
            }
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Side(-1)
        val tickColor = muted
        val offset = motion.position(value, step?.toDouble()) % 5
        Canvas(Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(10.dp))
            .pointerInput(motion, step, enabled) {
                if (!enabled) return@pointerInput
                var start: Double? = null
                var distance = 0f
                try {
                    detectHorizontalDragGestures(
                        onDragStart = { start = current; distance = 0f },
                        onDragEnd = { motion.fraction = null },
                        onDragCancel = { motion.fraction = null }
                    ) { change, dx ->
                        change.consume()
                        distance += dx
                        val travel = distance / 8.dp.toPx()
                        val ticks = travel.roundToInt()
                        motion.fraction = travel - ticks
                        adjust(start, ticks)
                    }
                } finally { motion.fraction = null }
            }) {
            val pitch = 8.dp.toPx()
            val limit = (center.x / pitch).toInt() + 6
            for (i in -limit..limit) {
                val x = center.x + (i + offset) * pitch
                val major = i % 5 == 0
                val half = if (major) 11.dp.toPx() else 5.dp.toPx()
                val alpha = (1f - abs(x - center.x) / center.x).coerceIn(0f, 1f)
                drawLine(tickColor.copy(alpha = alpha * if (major) .98f else .62f),
                    Offset(x, center.y - half), Offset(x, center.y + half), 1.3.dp.toPx(), StrokeCap.Round)
            }
            val tint = if (enabled) triggerColor else tickColor
            drawLine(tint, center - Offset(0f, 13.dp.toPx()), center + Offset(0f, 13.dp.toPx()), 2.dp.toPx())
            drawPath(Path().apply {
                moveTo(center.x - 4.dp.toPx(), 6.dp.toPx())
                lineTo(center.x + 4.dp.toPx(), 6.dp.toPx())
                lineTo(center.x, 12.dp.toPx())
                close()
            }, tint)
        }
        Side(1)
    }
}

@Composable
private fun TriggerMenu(label: String, raw: String, options: Map<String, String>, modifier: Modifier,
                        enabled: Boolean, path: String, send: (Setting) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val selected = options.keys.firstOrNull { it.equals(raw, true) }
    val title = options[selected] ?: raw
    val tint = when (selected) {
        "CH1" -> traceColors[0]
        "CH2" -> traceColors[1]
        else -> null
    }
    val shape = segmentSelectionShape
    val expanded = open && enabled
    val accent = tint ?: triggerColor
    val angle by animateFloatAsState(if (expanded) 180f else 0f, tween(150))
    Box(modifier) {
        TriggerButton("$label $title", Modifier.fillMaxWidth(), enabled, { open = true }) { color ->
            val highlighted = expanded || color == triggerColor
            val wash = when {
                expanded -> .16f
                tint != null -> .085f
                else -> 0f
            }
            val top = accent.copy(alpha = wash).compositeOver(Color(0xff34373d))
            val bottom = accent.copy(alpha = wash).compositeOver(Color(0xff202226))
            val stroke = when {
                highlighted -> accent.copy(alpha = .85f)
                tint != null -> tint.copy(alpha = .38f)
                else -> Color(0xff56595f)
            }
            val foreground = tint ?: if (highlighted) accent else ink
            Row(Modifier.fillMaxWidth().heightIn(min = 39.dp)
                .graphicsLayer { alpha = if (enabled) 1f else .59f }
                .shadow(if (expanded) 0.dp else 2.dp, shape)
                .background(Brush.verticalGradient(if (expanded) listOf(bottom, top) else listOf(top, bottom)), shape)
                .border(1.dp, Brush.verticalGradient(listOf(stroke,
                    if (highlighted) stroke else stroke.copy(alpha = .32f))), shape)
                .padding(horizontal = 4.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = foreground, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                val arrow = if (highlighted) accent else tint ?: muted
                Canvas(Modifier.padding(start = 7.dp).size(9.dp).graphicsLayer { rotationZ = angle }) {
                    val tip = Offset(center.x, size.height * .7f)
                    for (x in listOf(0f, size.width)) drawLine(arrow,
                        Offset(x, size.height * .25f), tip, 1.6.dp.toPx(), StrokeCap.Round)
                }
            }
        }
        val visible = remember { MutableTransitionState(false) }
        visible.targetState = expanded
        if (visible.currentState || visible.targetState || !visible.isIdle) {
            Popup(popupPositionProvider = TriggerMenuPosition, onDismissRequest = { open = false },
                properties = PopupProperties(focusable = true)) {
                val origin = TransformOrigin(.5f, 1f)
                AnimatedVisibility(visibleState = visible,
                    enter = fadeIn(tween(130)) + scaleIn(tween(190), .88f, origin),
                    exit = fadeOut(tween(105)) + scaleOut(tween(125), .92f, origin)) {
                    val width = (88 + 52 * LocalDensity.current.fontScale).dp
                    InstrumentMenuPane(Modifier.padding(8.dp).width(width), .94f) {
                        options.entries.forEachIndexed { index, (key, name) ->
                            if (index > 0) Divider(color = ink.copy(alpha = .07f), thickness = .5.dp)
                            val chosen = key == selected
                            val itemTint = when (key) {
                                "CH1" -> traceColors[0]
                                "CH2" -> traceColors[1]
                                else -> triggerColor
                            }
                            TriggerButton(name, Modifier.fillMaxWidth().semantics { this.selected = chosen },
                                expanded, {
                                    open = false
                                    if (!chosen) send(Setting(path, key))
                                }) { feedback ->
                                TriggerMenuRow(key, name, chosen, feedback == triggerColor, itemTint)
                            }
                        }
                    }
                }
            }
        }
    }
}

internal object TriggerMenuPosition : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
                                   layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = anchorBounds.center.x - popupContentSize.width / 2
        val above = anchorBounds.top - popupContentSize.height
        val below = anchorBounds.bottom
        val y = if (above < 0 && below + popupContentSize.height <= windowSize.height) below else above
        return IntOffset(x.coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width)),
            y.coerceIn(0, maxOf(0, windowSize.height - popupContentSize.height)))
    }
}

@Composable
private fun TriggerMenuRow(key: String, name: String, chosen: Boolean, focused: Boolean, tint: Color) {
    val fg = if (chosen || focused) tint else ink
    Row(Modifier.fillMaxWidth().heightIn(min = 49.dp).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (key in edges || key in sources) {
            val iconColor = if (key in sources) tint else if (chosen || focused) fg else muted
            Canvas(Modifier.size(18.dp)) {
                if (key in sources) {
                    drawCircle(iconColor.copy(alpha = .16f), radius = size.width * .45f)
                    drawCircle(iconColor, radius = size.width * .25f)
                } else {
                    val w = size.width
                    val dy = if (key == "RISe") -w * .36f else w * .36f
                    drawPath(Path().apply {
                        moveTo(w * .06f, center.y - dy)
                        lineTo(center.x, center.y - dy)
                        lineTo(center.x, center.y + dy)
                        lineTo(w * .94f, center.y + dy)
                        moveTo(w * .32f, center.y - dy * .23f)
                        lineTo(center.x, center.y + dy * .27f)
                        lineTo(w * .68f, center.y - dy * .23f)
                    }, iconColor, style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        } else Spacer(Modifier.width(18.dp))
        Text(name, Modifier.weight(1f), textAlign = TextAlign.Center, color = fg,
            fontSize = 16.sp, fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Medium)
        Spacer(Modifier.width(18.dp))
    }
}
