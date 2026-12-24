package local.openhds.mobile

import androidx.compose.foundation.gestures.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

internal enum class Cursor { A, B }

@Stable
internal class ScopeInspection {
    var time by mutableStateOf(ScopeAxis())
    val vertical = mutableStateListOf(ScopeAxis(), ScopeAxis())
    var selected by mutableIntStateOf(0)
    var measure by mutableStateOf<ScopeMeasure?>(null)

    fun displayed(live: Screen) = measure?.frame ?: live

    fun channel(frame: Screen): Int =
        if (frame.channels.getOrNull(selected)?.data?.isNotEmpty() == true) selected
        else frame.channels.indexOfFirst { it.data.isNotEmpty() }

    fun axes(frame: Screen, adjustments: ScopeAdjustments?): Pair<ScopeAxis, List<ScopeAxis>> {
        if (measure != null || adjustments == null) return time to vertical
        return adjustments.displayedAxis(frame, ScopeDeviceAxis.TIME) to
            listOf(ScopeDeviceAxis.CH1, ScopeDeviceAxis.CH2).map { adjustments.displayedAxis(frame, it) }
    }

    fun hit(frame: Screen, point: Offset, size: Size, tolerance: Float, adjustments: ScopeAdjustments?): Int? {
        val (horizontal, channels) = axes(frame, adjustments)
        var best = tolerance
        var found: Int? = null
        frame.channels.forEachIndexed { index, trace ->
            val distance = trace.distanceTo(point, size, horizontal, channels[index])
            // At crossings, a few pixels of sample jitter must not switch the active channel.
            if (index == selected && distance <= tolerance / 3f) return index
            if (distance < best || (distance == best && index == selected)) {
                best = distance
                found = index
            }
        }
        return found
    }

    fun cursorAt(x: Float, width: Float, tolerance: Float): Cursor? {
        val span = measure ?: return null
        val da = abs(x - width * time.fractionAt(span.a))
        val db = abs(x - width * time.fractionAt(span.b))
        if (minOf(da, db) > tolerance) return null
        return if (da < db) Cursor.A else Cursor.B
    }

    fun place(cursor: Cursor, column: Int) {
        val span = measure ?: return
        measure = if (cursor == Cursor.A) span.copy(a = column) else span.copy(b = column)
    }

    fun start(frame: Screen, a: Int, b: Int) {
        if (channel(frame) >= 0) measure = ScopeMeasure(frame, a, b)
    }

    fun reset() {
        time = ScopeAxis()
        vertical.indices.forEach { vertical[it] = ScopeAxis() }
    }

    fun resetPosition(frame: Screen, adjustments: ScopeAdjustments?) {
        if (measure != null || adjustments == null) {
            reset()
            return
        }
        adjustments.add(ScopeAdjustment.Move(ScopeDeviceAxis.TIME, 0, center = true))
        channelAxis(channel(frame))?.let { adjustments.add(ScopeAdjustment.Move(it, 0, center = true)) }
    }
}

// A single recognizer owns a contact from down to up. Moving beyond touch slop
// pans immediately. The platform long-press timeout starts a cursor on a fixed frame.
@Composable
internal fun Modifier.inspectWaveform(view: ScopeInspection, screen: Screen, adjustments: ScopeAdjustments?, card: Boolean = false): Modifier {
    val latest = rememberUpdatedState(screen)
    val haptic = LocalHapticFeedback.current
    return pointerInput(view, haptic, adjustments) {
        var lastTapTime: Long? = null
        var lastTap = Offset.Zero
        val tolerance = 24.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val start = down.position
            val area = Size(size.width.toFloat(), size.height.toFloat())
            if (area.isEmpty()) return@awaitEachGesture
            val startFrame = view.displayed(latest.value)
            val target = view.hit(startFrame, start, area, tolerance, adjustments)
            val handle = view.cursorAt(start.x, area.width, tolerance)
            fun column(x: Float) = view.time.columnAt(x / area.width)

            var next = if (currentEvent.changes.count { it.pressed } >= 2) currentEvent
            else withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                var event: PointerEvent
                do {
                    event = awaitPointerEvent()
                    val primary = event.changes.firstOrNull { it.id == down.id }
                } while (primary != null && primary.pressed && !primary.isConsumed &&
                    event.changes.count { it.pressed } == 1 &&
                    (primary.position - start).getDistance() <= viewConfiguration.touchSlop)
                event
            }
            var cursor: Cursor? = null
            var dragged = false
            var pinchHorizontal: Boolean? = null
            var panAxis: ScopeDeviceAxis? = null
            var remainingCodes = 0f
            var remainingSteps = 0f
            fun moveDevice(axis: ScopeDeviceAxis, delta: Offset) {
                val fraction = if (axis == ScopeDeviceAxis.TIME) delta.x / area.width else delta.y / area.height
                remainingCodes -= fraction * axis.visibleCodes
                val codes = remainingCodes.roundToInt()
                if (codes != 0) {
                    remainingCodes -= codes
                    adjustments?.drag(latest.value, axis, codes)
                }
            }
            if (next == null) {
                val frame = view.displayed(latest.value)
                if (view.channel(frame) >= 0) {
                    if (handle == null) {
                        view.hit(frame, start, area, tolerance, adjustments)?.let { view.selected = it }
                        view.start(frame, column(start.x), column(start.x))
                    }
                    cursor = handle ?: Cursor.B
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                }
                dragged = true
            }
            while (true) {
                val event = next ?: awaitPointerEvent()
                next = null
                val fingers = event.changes.filter { it.pressed }
                val primary = event.changes.firstOrNull { it.id == down.id }
                if (event.changes.any { it.isConsumed }) break
                if (fingers.isEmpty()) {
                    if (cursor != null && primary != null) view.place(cursor, column(primary.position.x))
                    if (pinchHorizontal == null && panAxis != null && primary != null && view.measure == null)
                        moveDevice(panAxis, primary.position - primary.previousPosition)
                    if (!dragged && primary != null) {
                        val elapsed = lastTapTime?.let { primary.uptimeMillis - it }
                        if (elapsed != null && elapsed in 0..viewConfiguration.doubleTapTimeoutMillis &&
                            (start - lastTap).getDistance() <= tolerance) {
                            view.resetPosition(latest.value, adjustments)
                            lastTapTime = null
                        } else {
                            target?.let { view.selected = it }
                            lastTapTime = primary.uptimeMillis
                            lastTap = start
                        }
                    } else lastTapTime = null
                    break
                }
                if (fingers.size >= 2) {
                    val first = fingers[0]
                    val second = fingers[1]
                    if (pinchHorizontal == null) {
                        val spread = second.position - first.position
                        pinchHorizontal = abs(spread.x) >= abs(spread.y)
                    }
                    cursor = null
                    dragged = true
                    if (first.previousPressed && second.previousPressed) {
                        val pivot = event.calculateCentroid(useCurrent = false)
                        val pan = event.calculatePan()
                        val zoom = event.calculateZoom()
                        val channel = view.channel(view.displayed(latest.value))
                        if (view.measure == null && adjustments != null) {
                            val axis = if (pinchHorizontal) ScopeDeviceAxis.TIME else channelAxis(channel)
                            if (axis != null && zoom > 0f && zoom.isFinite()) {
                                remainingSteps -= ln(zoom) / ln(1.45f)
                                val steps = remainingSteps.toInt()
                                if (steps != 0) {
                                    adjustments.add(ScopeAdjustment.Scale(axis, steps))
                                    remainingSteps -= steps
                                }
                            }
                        } else if (pinchHorizontal) {
                            view.time = view.time.transform(pan.x / area.width, zoom, pivot.x / area.width - .5f)
                        } else if (channel >= 0) view.vertical[channel] = view.vertical[channel].transform(
                            pan.y / area.height, zoom, pivot.y / area.height - .5f)
                    }
                } else if (pinchHorizontal == null && primary != null && primary.pressed) {
                    val delta = primary.position - (if (dragged) primary.previousPosition else start)
                    if (!dragged) {
                        if (delta.getDistance() <= viewConfiguration.touchSlop) continue
                        // A vertical swipe starting on the grid belongs to the settings page.
                        if (card && target == null && handle == null && abs(delta.y) > abs(delta.x)) break
                        cursor = handle
                        if (cursor == null &&
                            (adjustments == null || view.measure != null || abs(delta.y) > abs(delta.x))) {
                            target?.let { view.selected = it }
                        }
                        dragged = true
                    }
                    if (cursor != null) view.place(cursor, column(primary.position.x))
                    else if (view.measure == null && adjustments != null) {
                        val axis = panAxis ?: if (abs(delta.x) >= abs(delta.y)) ScopeDeviceAxis.TIME
                            else channelAxis(view.channel(latest.value))
                        if (axis != null) {
                            panAxis = axis
                            moveDevice(axis, delta)
                        }
                    } else {
                        view.time = view.time.transform(delta.x / area.width, 1f)
                        val channel = view.channel(view.displayed(latest.value))
                        if (channel >= 0) view.vertical[channel] = view.vertical[channel].transform(delta.y / area.height, 1f)
                    }
                }
                fingers.forEach { it.consume() }
            }
        }
    }.then(if (card) Modifier else Modifier.pointerInput(view, adjustments) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                if (event.type != PointerEventType.Scroll) continue
                val wheel = event.changes.first()
                val amount = wheel.scrollDelta.let { if (it.y != 0f) it.y else it.x }
                if (amount == 0f) continue
                val factor = if (amount < 0f) 1.25f else .8f
                val channel = view.channel(view.displayed(latest.value))
                val horizontal = !event.keyboardModifiers.isShiftPressed
                if (view.measure == null && adjustments != null) {
                    val axis = if (horizontal) ScopeDeviceAxis.TIME else channelAxis(channel)
                    if (axis != null) adjustments.add(ScopeAdjustment.Scale(axis, if (amount < 0f) -1 else 1))
                } else if (horizontal)
                    view.time = view.time.transform(0f, factor, wheel.position.x / size.width - .5f)
                else if (channel >= 0)
                    view.vertical[channel] = view.vertical[channel].transform(0f, factor, wheel.position.y / size.height - .5f)
                wheel.consume()
            }
        }
    })
}
