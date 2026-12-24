package local.openhds.mobile

import androidx.compose.animation.core.*
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.abs

internal fun Modifier.scopeAction(enabled: Boolean, label: String? = null, action: () -> Unit) = composed {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val size by animateFloatAsState(if (pressed) .93f else 1f,
        tween(if (pressed) 75 else 155), label = "按压")
    graphicsLayer { scaleX = size; scaleY = size }
        .clickable(interaction, LocalIndication.current, enabled, label, Role.Button, action)
}

// The reveal fraction belongs to the overlay only. Never resize the trace during a drag.
@Composable
internal fun scopeSlide(open: Boolean, axis: Orientation, distance: Dp, enabled: Boolean,
                        change: (Boolean) -> Unit): Pair<Float, Modifier> {
    val density = LocalDensity.current
    val travel = with(density) { distance.toPx().coerceAtLeast(1f) }
    var drag by remember { mutableStateOf<Float?>(null) }
    val position by animateFloatAsState(drag ?: if (open) 1f else 0f,
        if (drag != null) snap() else tween(255, easing = FastOutSlowInEasing), label = "展开进度")
    val gesture = Modifier.draggable(rememberDraggableState { delta ->
        drag = ((drag ?: position) - delta / travel).coerceIn(0f, 1f)
    }, axis, enabled = enabled, onDragStopped = { velocity ->
        val at = drag ?: position
        drag = null
        if (enabled) change(if (abs(velocity) > 480 * density.density) velocity < 0 else at >= .5f)
    })
    LaunchedEffect(enabled, open) { drag = null }
    return (drag ?: position) to gesture
}

// Only the unused distance at a scroll boundary moves the content. Never stretch the trace.
internal fun Modifier.scopeScrollEdge(axis: Orientation) = composed {
    val limit = with(LocalDensity.current) { 12.dp.toPx() }
    var pull by remember { mutableFloatStateOf(0f) }
    val edge = remember(axis, limit) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val delta = if (axis == Orientation.Horizontal) available.x else available.y
                if (delta != 0f) pull = (pull + delta * .18f).coerceIn(-limit, limit)
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(pull) {
        if (pull != 0f) { delay(65); pull = 0f }
    }
    val offset by animateFloatAsState(pull, tween(if (pull == 0f) 180 else 55), label = "滚动边界")
    nestedScroll(edge).graphicsLayer {
        if (axis == Orientation.Horizontal) translationX = offset else translationY = offset
    }
}
