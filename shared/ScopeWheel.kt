package local.openhds.mobile

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

@Composable
internal fun ScopeWheel(label: String, raw: String, unit: String, choices: List<String>, tint: Color,
                        enabled: Boolean, waiting: Boolean, positionMenu: (() -> Unit)?,
                        rowWheel: WheelVisibility? = null, select: (String) -> Unit) {
    val compact = rowWheel != null
    val canAdjust = enabled && rowWheel?.expanded != false
    val labels = remember(choices, unit, compact) {
        choices.map { choice ->
            when {
                unit == "X" -> choice.replace('X', '×')
                compact && choice == "1000s" -> "1000 s"
                else -> scopeValue(quantity(choice), unit) + if (compact) "" else "/格"
            }
        }
    }
    val actual = remember(raw, choices, unit) {
        if (unit == "X") return@remember choices.indexOf(raw).coerceAtLeast(0)
        val value = requireNotNull(quantity(raw))
        choices.indices.minBy { abs(requireNotNull(quantity(choices[it])) - value) }
    }
    var goal by remember { mutableStateOf<Int?>(null) }
    var sent by remember { mutableStateOf<Int?>(null) }
    val selected = goal ?: actual
    val latestSelect by rememberUpdatedState(select)
    // Portrait steps are absolute queue entries. Accumulate multiple inputs in
    // one frame, then use the parent target even if this row leaves composition.
    if (compact) {
        SideEffect { goal = null }
    } else LaunchedEffect(goal, actual, waiting, enabled) {
        if (waiting || !enabled) return@LaunchedEffect
        val destination = goal ?: return@LaunchedEffect
        if ((sent != null && sent != actual) || destination == actual) {
            goal = null
            sent = null
        } else {
            val next = actual + (destination - actual).sign
            sent = next
            latestSelect(choices[next])
        }
    }

    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var center by remember { mutableFloatStateOf(actual.toFloat()) }
    val pitch = (19 * LocalDensity.current.fontScale.coerceAtLeast(1f)).dp
    val fontSize = 15.sp
    val stepPx = with(LocalDensity.current) { pitch.toPx() }
    val latestActual by rememberUpdatedState(actual)
    val latestMenu by rememberUpdatedState(positionMenu)
    fun step(delta: Int): Boolean {
        if (!enabled) return false
        rowWheel?.let { it.activity++ }
        val current = goal ?: latestActual
        val next = (current + delta).coerceIn(choices.indices)
        if (next == current) return false
        goal = next
        if (compact) latestSelect(choices[next])
        return true
    }
    LaunchedEffect(selected, dragging) {
        if (!dragging && center != selected.toFloat()) {
            animate(center, selected.toFloat(), animationSpec = tween(210)) { value, _ ->
                if (!dragging) center = value
            }
        }
    }

    val control = Modifier.fillMaxWidth()
        .focusRequester(focus).onFocusChanged {
            if (focused && !it.isFocused) rowWheel?.expanded = false
            focused = it.isFocused
        }
        .onPreviewKeyEvent {
            if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (it.key) {
                Key.DirectionUp, Key.DirectionLeft -> step(-1)
                Key.DirectionDown, Key.DirectionRight -> step(1)
                Key.Enter, Key.Spacebar -> {
                    latestMenu?.invoke()
                    latestMenu != null
                }
                else -> false
            }
        }
        .focusable(enabled)
        .clearAndSetSemantics {
            contentDescription = label
            stateDescription = labels[selected]
            if (!enabled) disabled()
            if (canAdjust) {
                progressBarRangeInfo = ProgressBarRangeInfo(selected.toFloat(), 0f..choices.lastIndex.toFloat(),
                    (choices.size - 2).coerceAtLeast(0))
                setProgress { step(it.roundToInt() - selected) }
                customActions = listOf(
                    CustomAccessibilityAction("上一档") { step(-1) },
                    CustomAccessibilityAction("下一档") { step(1) })
            }
            if (enabled && rowWheel != null) {
                if (!canAdjust) role = Role.Button
                onClick(if (canAdjust) "收起${label}滚轮" else "展开${label}滚轮") { rowWheel.toggle(); true }
            } else if (positionMenu != null && enabled) onClick("微调位置") { positionMenu(); true }
        }
    val tap = if (!enabled) Modifier else Modifier.pointerInput(stepPx) {
        detectTapGestures { point ->
            focus.requestFocus()
            val offset = point.y - size.height / 2f
            when {
                rowWheel != null -> rowWheel.toggle()
                abs(offset) < stepPx / 2 -> latestMenu?.invoke()
                else -> step(offset.sign.toInt())
            }
        }
    }
    val scroll = if (!canAdjust) Modifier else Modifier
        .pointerInput(Unit) {
            awaitPointerEventScope {
                var remainder = 0f
                while (true) {
                    val event = awaitPointerEvent()
                    if (event.type != PointerEventType.Scroll) continue
                    val change = event.changes.first()
                    val dy = change.scrollDelta.y
                    if (dy == 0f || rowWheel?.expanded == false) continue
                    focus.requestFocus()
                    if (dy * remainder < 0) remainder = 0f
                    remainder += dy.coerceIn(-1f, 1f)
                    if (abs(remainder) >= 1f) {
                        step(remainder.sign.toInt())
                        remainder -= remainder.sign
                    }
                    change.consume()
                }
            }
        }

    if (rowWheel != null) {
        RangeStepper(label, labels, selected, control.then(tap).then(scroll), focused && canAdjust, ::step)
        return
    }
    val input = if (!canAdjust) Modifier else scroll
        .pointerInput(stepPx) {
            val velocity = VelocityTracker()
            try {
                detectVerticalDragGestures(
                    onDragStart = {
                        focus.requestFocus()
                        dragging = true
                        velocity.resetTracking()
                    },
                    onDragCancel = { dragging = false },
                    onDragEnd = {
                        val coast = (-velocity.calculateVelocity().y / stepPx * .035f).coerceIn(-.75f, .75f)
                        goal = (center + coast).roundToInt().coerceIn(choices.indices)
                        dragging = false
                    }
                ) { event, delta ->
                    event.consume()
                    velocity.addPosition(event.uptimeMillis, event.position)
                    center = (center - delta / stepPx).coerceIn(0f, choices.lastIndex.toFloat())
                    goal = center.roundToInt()
                }
            } finally {
                dragging = false
            }
        }
    val outline = with(LocalDensity.current) { Stroke(2.5.dp.toPx()) }
    val textStyle = scopeReadingStyle
    Column(control, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.height(18.dp * LocalDensity.current.fontScale), contentAlignment = Alignment.Center) {
            Text(label, color = tint.copy(alpha = if (focused) 1f else .82f), style = textStyle,
                fontSize = 12.sp, maxLines = 1, fontWeight = if (focused) FontWeight.Bold else FontWeight.Normal)
        }
        val height = pitch * 3
        Box(Modifier.fillMaxWidth().height(height).then(tap).then(input).wheelFade(),
            contentAlignment = Alignment.Center) {
            val middle = center.roundToInt()
            for (index in maxOf(0, middle - 2)..minOf(choices.lastIndex, middle + 2)) key(index) {
                val distance = index - center
                val fraction = abs(distance).coerceAtMost(1f)
                val weight = if (index == middle) FontWeight.SemiBold else FontWeight.Normal
                Box(Modifier.graphicsLayer {
                    translationY = distance * stepPx
                    scaleX = 1f - .2f * fraction
                    scaleY = scaleX
                    rotationX = -distance * 20f
                    cameraDistance = 10f * density
                    alpha = (1f - .7f * fraction) * (2f - abs(distance)).coerceIn(0f, 1f)
                }) {
                    if (index == middle) Text(labels[index], color = Color.Black,
                        style = textStyle.copy(drawStyle = outline), fontSize = fontSize,
                        maxLines = 1, softWrap = false, fontWeight = weight)
                    Text(labels[index], color = tint, style = textStyle, fontSize = fontSize,
                        maxLines = 1, softWrap = false, fontWeight = weight)
                }
            }
        }
    }
}

// Apply the mask only to the wheel's pixels, leaving the underlying surface untouched.
private fun Modifier.wheelFade() = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithCache {
        val mask = Brush.verticalGradient(0f to Color.Transparent, .16f to Color.Black,
            .84f to Color.Black, 1f to Color.Transparent)
        onDrawWithContent {
            drawContent()
            drawRect(mask, blendMode = BlendMode.DstIn)
        }
    }
