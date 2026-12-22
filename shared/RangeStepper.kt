package local.openhds.mobile

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

private const val StepThresholdDp = 36f

@Composable
internal fun RangeStepper(label: String, labels: List<String>, selected: Int,
                          control: Modifier, focused: Boolean, step: (Int) -> Boolean) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val bounce = remember { Animatable(0f) }
    var drag by remember { mutableFloatStateOf(0f) }
    val pull = drag * .4f / (1f + abs(drag) / 62.5f)
    val direction = if (abs(drag) >= StepThresholdDp) drag.sign.toInt() else 0
    val latestStep by rememberUpdatedState(step)
    val offset by animateFloatAsState(pull, if (drag == 0f) spring(.62f, 280f) else snap(), label = "量程回弹")
    LaunchedEffect(direction) {
        if (direction == 0) return@LaunchedEffect
        // Give a short pull time to return to center before changing the instrument.
        delay(300)
        while (drag * direction >= StepThresholdDp && latestStep(direction)) {
            val interval = (480f - abs(drag)).coerceIn(240f, 440f)
            delay(interval.toLong())
        }
    }

    @Composable fun Side(delta: Int) {
        val interaction = remember { MutableInteractionSource() }
        val pressed by interaction.collectIsPressedAsState()
        val enabled = selected + delta in labels.indices
        val action = label + if (delta < 0) "减小一档" else "增大一档"
        val sizeFactor by animateFloatAsState(when {
            pressed -> .82f
            direction == delta -> 1.12f
            else -> 1f
        }, spring(.55f, 500f), label = "步进按压")
        val color = when {
            !enabled -> muted.copy(alpha = .4f)
            pressed || direction == delta -> accent
            else -> ink
        }
        Box(Modifier.width(48.dp).fillMaxHeight().semantics { contentDescription = action }
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button) {
                if (step(delta)) scope.launch {
                    bounce.animateTo(0f, spring(.42f, 320f), initialVelocity = delta * 120f)
                }
            }, contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(16.dp).graphicsLayer {
                val approach = (offset * delta - 8f).coerceAtLeast(0f)
                translationX = (delta * approach * .55f).dp.toPx()
                scaleX = sizeFactor
                scaleY = sizeFactor
            }) {
                val radius = size.width * .42f
                val horizontal = Offset(radius, 0f)
                val vertical = Offset(0f, radius)
                drawLine(color, center - horizontal, center + horizontal, 2.dp.toPx(), StrokeCap.Round)
                if (delta > 0) drawLine(color, center - vertical, center + vertical, 2.dp.toPx(), StrokeCap.Round)
            }
        }
    }

    val height = maxOf(48.dp, (22 * density.fontScale + 18).dp)
    val fill = selectionFill
    val tint = accent
    val measurer = rememberTextMeasurer()
    val style = scopeReadingStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    val widest = remember(labels, measurer, density) {
        labels.maxOf { measurer.measure(it, style, softWrap = false).size.width }
    }
    Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth().height(height - 6.dp).background(segmentTrackColor, CircleShape))
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Side(-1)
            BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().then(control).pointerInput(density) {
                try {
                    detectHorizontalDragGestures(
                        onDragEnd = { drag = 0f }, onDragCancel = { drag = 0f }
                    ) { change, amount ->
                        change.consume()
                        drag += amount / density.density
                    }
                } finally {
                    drag = 0f
                }
            }, contentAlignment = Alignment.Center) {
                val knobWidth = with(density) { maxOf(80.dp, widest.toDp() + 20.dp).coerceAtMost(maxWidth) }
                val available = with(density) { (knobWidth - 12.dp).toPx() }
                val fontSize = style.fontSize * (available / widest).coerceIn(.5f, 1f)
                Box(Modifier.width(knobWidth).height(height - 14.dp).graphicsLayer {
                    translationX = (offset + bounce.value).dp.toPx()
                }, contentAlignment = Alignment.Center) {
                    Box(Modifier.matchParentSize().graphicsLayer {
                        // Extend only the leading edge, keeping text at its natural scale.
                        val shift = offset + bounce.value
                        transformOrigin = TransformOrigin(if (shift > 0f) 0f else 1f, .5f)
                        scaleX = 1f + (abs(shift) * .5f).coerceAtMost(14f).dp.toPx() / size.width
                    }.shadow(2.dp, CircleShape).background(fill, CircleShape)
                        .then(if (focused) Modifier.border(1.dp, tint, CircleShape) else Modifier))
                    AnimatedContent(selected, modifier = Modifier.graphicsLayer {
                        translationX = ((offset + bounce.value) * .08f).dp.toPx()
                    }.clipToBounds(), transitionSpec = {
                        val sign = if (targetState > initialState) 1 else -1
                        val duration = if (direction == 0) 180 else 150
                        (slideInVertically(tween(duration)) { it * sign } togetherWith
                            slideOutVertically(tween(duration)) { -it * sign }).using(null)
                    }, contentAlignment = Alignment.Center, label = "档位读数") { index ->
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text(labels[index], color = tint, style = style, fontSize = fontSize,
                                maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
            Side(1)
        }
    }
}
