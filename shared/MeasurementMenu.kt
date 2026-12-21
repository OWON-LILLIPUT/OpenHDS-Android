package local.openhds.mobile

import androidx.compose.animation.*
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties

private val functions = listOf(
    Function.DCV, Function.ACV, Function.DCA, Function.ACA,
    Function.OHM, Function.CAP, Function.CONT, Function.DIODE
)

// Keep the shadow outside the translucent pane, including at fractional display scales.
private fun Modifier.menuShadow() = drawWithCache {
    val radius = CornerRadius(22.dp.toPx())
    val outline = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), radius)) }
    onDrawBehind {
        clipPath(outline, ClipOp.Difference) {
            for (step in 1..12) {
                val spread = step.dp.toPx() * .7f
                drawRoundRect(Color.Black.copy(alpha = .022f * (13 - step) / 12),
                    topLeft = Offset(-spread, 3.dp.toPx() - spread),
                    size = Size(size.width + spread * 2, size.height + spread * 2),
                    cornerRadius = CornerRadius(radius.x + spread))
            }
        }
    }
}

@Composable
fun MeasurementMenu(current: Function, width: Dp, enabled: Boolean, open: Boolean,
                    setOpen: (Boolean) -> Unit, select: (Function) -> Unit) {
    val visible = remember { MutableTransitionState(false) }
    visible.targetState = open && enabled
    Box {
        TextButton(onClick = { setOpen(true) }, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(current.title, fontSize = 16.sp)
            ChoiceIndicator()
        }
        if (visible.currentState || visible.targetState || !visible.isIdle) {
            val offset = with(LocalDensity.current) { IntOffset(-12.dp.roundToPx(), 32.dp.roundToPx()) }
            Popup(alignment = Alignment.TopStart, offset = offset, onDismissRequest = { setOpen(false) },
                properties = PopupProperties(focusable = true)) {
                val origin = TransformOrigin(.12f, 0f)
                AnimatedVisibility(visibleState = visible,
                    enter = fadeIn(tween(130)) + scaleIn(tween(190), .82f, origin),
                    exit = fadeOut(tween(105)) + scaleOut(tween(125), .88f, origin)) {
                    val columns = if (width.value < 234 * LocalDensity.current.fontScale) 1 else 2
                    val light = MaterialTheme.colors.isLight
                    val surface = MaterialTheme.colors.surface
                    val rim = Brush.linearGradient(listOf(
                        Color.White.copy(alpha = if (light) .98f else .55f),
                        ink.copy(alpha = .08f), Color.White.copy(alpha = .14f),
                        Color.White.copy(alpha = if (light) .92f else .35f)
                    ))
                    val frost = Brush.linearGradient(listOf(
                        Color.White.copy(alpha = if (light) .55f else .10f),
                        accent.copy(alpha = .045f), Color.Transparent,
                        accent.copy(alpha = .065f)
                    ))
                    Surface(Modifier.padding(12.dp).width(width.coerceAtMost(380.dp)).menuShadow(),
                        shape = panelShape,
                        color = surface.copy(alpha = if (columns == 1) .98f else .76f),
                        border = BorderStroke(1.4.dp, rim)) {
                        Column(Modifier.background(frost).verticalScroll(rememberScrollState())
                            .selectableGroup().padding(8.dp)) {
                            for ((index, row) in functions.chunked(columns).withIndex()) {
                                if (index > 0) Divider(color = ink.copy(alpha = .07f), thickness = .5.dp)
                                Row(Modifier.height(IntrinsicSize.Max)) {
                                    for (item in row) {
                                        if (item != row.first()) {
                                            Box(Modifier.width(.5.dp).fillMaxHeight().background(ink.copy(alpha = .07f)))
                                        }
                                        val selected = current == item
                                        val tint = if (selected) accent else ink
                                        Row(Modifier.weight(1f).selectable(selected, role = Role.RadioButton) {
                                            if (open && enabled) {
                                                setOpen(false)
                                                if (!selected) select(item)
                                            }
                                        }.heightIn(min = 49.dp).padding(horizontal = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                            MeasurementSymbol(item, tint)
                                            Text(item.title, color = tint, fontSize = 16.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MeasurementSymbol(item: Function, tint: Color) {
    Box(Modifier.size(32.dp, 32.dp), contentAlignment = Alignment.Center) {
        val symbolHeight = with(LocalDensity.current) { 24.dp.toSp() }
        if (item.voltage || item.current) {
            Text(if (item.voltage) "V" else "A", Modifier.align(Alignment.CenterStart), color = tint,
                lineHeight = symbolHeight, fontSize = with(LocalDensity.current) { 19.dp.toSp() })
        }
        if (item == Function.OHM) {
            Text("Ω", color = tint, lineHeight = symbolHeight, fontSize = with(LocalDensity.current) { 22.dp.toSp() })
        }
        Canvas(Modifier.size(32.dp, 24.dp)) {
            val stroke = 1.75.dp.toPx()
            fun point(x: Int, y: Int) = Offset(x.dp.toPx(), y.dp.toPx())
            fun line(x: Int, y: Int, endX: Int, endY: Int) {
                drawLine(tint, point(x, y), point(endX, endY), stroke, StrokeCap.Round)
            }
            when (item) {
                Function.DCV, Function.DCA -> {
                    line(15, 10, 29, 10)
                    for (x in 15..27 step 6) line(x, 15, x + 2, 15)
                }
                Function.ACV, Function.ACA -> {
                    val wave = Path().apply {
                        moveTo(15.dp.toPx(), center.y)
                        cubicTo(20.dp.toPx(), 2.dp.toPx(), 24.dp.toPx(), 22.dp.toPx(), 30.dp.toPx(), center.y)
                    }
                    drawPath(wave, tint, style = Stroke(stroke, cap = StrokeCap.Round))
                }
                Function.CAP -> {
                    line(2, 12, 13, 12)
                    line(13, 4, 13, 20)
                    line(19, 4, 19, 20)
                    line(19, 12, 30, 12)
                }
                Function.DIODE -> {
                    line(2, 12, 9, 12)
                    line(9, 4, 9, 20)
                    line(9, 4, 22, 12)
                    line(9, 20, 22, 12)
                    line(22, 4, 22, 20)
                    line(22, 12, 30, 12)
                }
                Function.CONT -> for (radius in 5..20 step 5) {
                    val r = radius.dp.toPx()
                    drawArc(tint, -33f, 66f, false, point(5, 12) - Offset(r, r),
                        Size(2*r, 2*r), style = Stroke(stroke, cap = StrokeCap.Round))
                }
                Function.OHM -> Unit
            }
        }
    }
}
