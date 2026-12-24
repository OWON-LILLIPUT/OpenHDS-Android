package local.openhds.mobile

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

// Fractional ticks are visual only. Both controls share the same quantized target.
internal class TriggerMotion(private val level: () -> Double?, private val adjust: (Double) -> Unit) {
    val actual get() = level()?.let(::triggerReading)
    fun move(target: Double) {
        if (target != actual && target in -1e6..1e6) adjust(target)
    }
    val draft = mutableStateOf<TextFieldValue?>(null)
    var fraction by mutableStateOf<Float?>(null)

    @Composable
    fun position(volts: Double?, step: Double?): Float {
        val ticks = if (volts != null && step != null) (volts / step).toFloat() else 0f
        val target = ticks + (fraction ?: 0f)
        val eased by animateFloatAsState(target, if (fraction != null) snap() else tween(120))
        return if (fraction != null) target else eased
    }
}

@Composable
internal fun TriggerGuide(frame: Screen, view: ScopeInspection, motion: TriggerMotion,
                          enabled: Boolean, pending: String?) {
    val index = frame.channels.indexOfFirst { it.name == frame.source && it.data.isNotEmpty() }
    val trace = frame.channels.getOrNull(index) ?: return
    val axis = view.vertical[index]
    val step = triggerStep(quantity(trace.scale)?.takeIf { it > 0 } ?: return)
    val level = pending?.let(::quantity) ?: motion.actual ?: return
    val ticks = motion.position(level, step.toDouble())
    val current by rememberUpdatedState(level)
    val active = motion.fraction != null
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height = constraints.maxHeight.toFloat()
        val pitch = height * axis.zoom / (8 * codesPerDivision)
        if (pitch <= 0f) return@BoxWithConstraints
        val origin = height * (.5f + axis.shift) - (trace.offset ?: 0) * pitch
        val raw = origin - ticks * pitch
        val y = raw.coerceIn(0f, height)
        val touch = with(LocalDensity.current) { 48.dp.toPx() }
        Canvas(Modifier.fillMaxSize()) {
            val edge = 8.dp.toPx()
            if (raw in 0f..height) {
                drawLine(triggerColor.copy(alpha = if (active) .92f else .48f),
                    Offset(0f, y), Offset(size.width, y), 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())))
            }
            val anchor = y.coerceIn(edge, maxOf(edge, height - edge))
            drawPath(Path().apply {
                moveTo(size.width - 2 * edge, y)
                lineTo(size.width - edge, anchor - edge)
                lineTo(size.width, anchor - edge)
                lineTo(size.width, anchor + edge)
                lineTo(size.width - edge, anchor + edge)
                close()
            }, triggerColor)
        }
        if (enabled) {
            Box(Modifier.align(Alignment.TopEnd)
                .offset { IntOffset(0, (y - touch / 2).coerceIn(0f, maxOf(0f, height - touch)).roundToInt()) }
                .size(48.dp).semantics { contentDescription = "拖动调整触发电平" }
                .pointerInput(motion, pitch, step) {
                    var base = current
                    var distance = 0f
                    try {
                        detectVerticalDragGestures(
                            onDragStart = { motion.draft.value = null; base = current; distance = 0f },
                            onDragEnd = { motion.fraction = null },
                            onDragCancel = { motion.fraction = null }
                        ) { change, dy ->
                            change.consume()
                            distance -= dy
                            val travel = distance / pitch
                            val count = travel.roundToInt()
                            val target = adjustedTrigger(base, step, count)
                            if (target in -1e6..1e6) {
                                motion.fraction = travel - count
                                motion.move(target)
                            }
                        }
                    } finally { motion.fraction = null }
                })
        }
    }
}
