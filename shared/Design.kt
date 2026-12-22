package local.openhds.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val accent: Color @Composable get() = MaterialTheme.colors.primary
val muted: Color @Composable get() = MaterialTheme.colors.secondary
val ink: Color @Composable get() = MaterialTheme.colors.onSurface
internal val selectionFill: Color @Composable get() =
    if (MaterialTheme.colors.isLight) MaterialTheme.colors.surface else Color(0xff414147)
internal val segmentTrackColor: Color @Composable get() = ink.copy(alpha = .07f)
internal val segmentTrackShape = RoundedCornerShape(13.dp)
internal val segmentSelectionShape = RoundedCornerShape(10.dp)
val panelShape = RoundedCornerShape(22.dp)

@Composable
fun InstrumentTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = if (dark) darkColors(
        primary = Color(0xff79baff), secondary = Color(0xffb4b6bf), background = Color(0xff0c0c0e),
        surface = Color(0xff1c1c1e), onSurface = Color(0xfff5f5f7), onPrimary = Color(0xff091a32)
    ) else lightColors(
        primary = Color(0xff005fc9), secondary = Color(0xff5c606b), background = Color(0xfff2f2f7),
        surface = Color.White, onSurface = Color(0xff17181c), onPrimary = Color.White
    )
    MaterialTheme(colors, typography = Typography(
        body1 = androidx.compose.ui.text.TextStyle(fontSize = 16.sp),
        button = androidx.compose.ui.text.TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium)
    ), shapes = Shapes(small = RoundedCornerShape(14.dp), medium = panelShape)) {
        CompositionLocalProvider(LocalContentColor provides ink, content = content)
    }
}

@Composable
fun Header(page: Page, connected: Boolean, select: (Page) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxWidth.value < 248 * LocalDensity.current.fontScale
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(32.dp).background(Brush.linearGradient(listOf(Color(0xff359bff),
                Color(0xff0054c7))), RoundedCornerShape(9.dp)).padding(5.dp)) {
                val path = Path().apply {
                    moveTo(0f, center.y)
                    lineTo(size.width * .22f, center.y)
                    lineTo(size.width * .38f, size.height * .14f)
                    lineTo(size.width * .62f, size.height * .86f)
                    lineTo(size.width * .78f, center.y)
                    lineTo(size.width, center.y)
                }
                drawPath(path, Color.White, style = androidx.compose.ui.graphics.drawscope.Stroke(
                    2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            if (compact) Spacer(Modifier.weight(1f))
            else Text("OpenHDS", Modifier.padding(start = 9.dp).weight(1f), fontSize = 22.sp,
                fontWeight = FontWeight.Bold, letterSpacing = (-.7).sp)
            if (connected) Box(Modifier.size(8.dp).background(Color(0xff23b65e), RoundedCornerShape(50)))
            Text(if (connected) "  HDS272S · USB" else "未连接", color = muted, fontSize = 13.sp)
        }
    }
    val position by animateFloatAsState(page.ordinal.toFloat(), spring(.84f, 520f), label = "Instrument")
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    val capsule = RoundedCornerShape(50)
    Box(Modifier.fillMaxWidth().clip(capsule).background(ink.copy(alpha = .065f)).padding(3.dp)) {
        Box(Modifier.matchParentSize()) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(1f / Page.entries.size)
                .graphicsLayer { translationX = direction * size.width * position }
                .shadow(2.dp, capsule).background(selectionFill))
        }
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max).selectableGroup()) {
            for (tab in Page.entries) {
                val active = tab == page
                Box(Modifier.weight(1f).clip(capsule).selectable(active, enabled = connected,
                    role = Role.Tab) { select(tab) }.heightIn(min = 46.dp).fillMaxHeight().padding(vertical = 5.dp),
                    contentAlignment = Alignment.Center) {
                    Text(tab.label, color = if (active) accent else ink, fontSize = 15.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
    }
}

private val switchSlide = tween<Float>(550, easing = CubicBezierEasing(.5f, 1.4f, .5f, 1f))
private val switchSpread = tween<Float>(600, easing = CubicBezierEasing(.6f, 0f, .3f, 1f))

@Composable
fun InstrumentSwitch(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val target = if (checked) 1f else 0f
    val position by animateFloatAsState(target, switchSlide, label = "$label 滑块")
    val spread by animateFloatAsState(target, switchSpread, label = "$label 填充")
    val dot by animateFloatAsState(target, tween(500), label = "$label 圆点")
    val light = MaterialTheme.colors.isLight
    val off = if (light) Color(0xff686d78) else Color(0xff555862)
    val on = if (light) Color(0xff21834b) else Color(0xff269653)
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    Box(Modifier.size(72.dp, 48.dp).semantics { contentDescription = label }
        .toggleable(checked, interactionSource = interaction, indication = null,
            role = Role.Switch, onValueChange = change),
        contentAlignment = Alignment.CenterEnd) {
        Box(Modifier.size(66.dp, 30.dp).clip(CircleShape).background(off)
            .indication(interaction, LocalIndication.current),
            contentAlignment = Alignment.Center) {
            Canvas(Modifier.matchParentSize()) {
                val travel = (size.width - size.height) * direction
                val origin = center.copy(x = center.x + travel * (position - .5f))
                drawCircle(on, size.width * spread, origin)
                drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .18f), Color.Transparent),
                    endY = 5.dp.toPx()))
                drawCircle(Color.White.copy(alpha = .78f), 1.5.dp.toPx(),
                    center.copy(x = center.x + travel * (.5f - dot)))
            }
            Canvas(Modifier.size(24.dp).graphicsLayer {
                translationX = 36.dp.toPx() * direction * (position - .5f)
            }.shadow(2.dp, CircleShape).background(Color.White)) {
                drawCircle(lerp(off, on, spread), 4.dp.toPx())
            }
        }
    }
}

@Composable
fun InstrumentLayout(display: @Composable () -> Unit, controls: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val spacing = Arrangement.spacedBy(14.dp)
        if (maxWidth >= 720.dp) {
            Row(horizontalArrangement = spacing) {
                Column(Modifier.weight(1.15f).verticalScroll(rememberScrollState())) { display() }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), spacing, content = controls)
            }
        } else {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), spacing) {
                display()
                controls()
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}

@Composable
fun Group(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(panelShape).background(MaterialTheme.colors.surface)
        .padding(horizontal = 16.dp, vertical = 6.dp), content = content)
}

@Composable
fun Heading(text: String) {
    Text(text, Modifier.padding(start = 4.dp), fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
}

@Composable
fun KeyValue(label: String, labelWeight: FontWeight = FontWeight.Normal, control: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 50.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 16.sp, fontWeight = labelWeight)
        control()
    }
}

@Composable
fun Hairline() = Divider(color = ink.copy(alpha = .13f), thickness = .5.dp)

@Composable
private fun Placeholder(width: Int, height: Int = 14) {
    Box(Modifier.width(width.dp).height(height.dp).background(ink.copy(alpha = .09f), RoundedCornerShape(8.dp)))
}

@Composable
fun InstrumentSkeleton(page: Page) {
    InstrumentLayout(display = {
        when (page) {
            Page.OSC -> ScopeWaveformCard(null)
            Page.DMM -> Group {
                KeyValue("测量值") { Placeholder(40) }
                Box(Modifier.fillMaxWidth().height(70.dp), contentAlignment = Alignment.Center) {
                    Placeholder(166, 42)
                }
                Trend(emptyList())
                KeyValue("量程") { Placeholder(108, 30) }
            }
            Page.AG -> Group {
                KeyValue("信号输出") { Placeholder(50, 30) }
                Hairline()
                Box(Modifier.height(75.dp), contentAlignment = Alignment.CenterStart) { Placeholder(130, 36) }
                Spacer(Modifier.height(58.dp))
                Placeholder(184, 18)
                KeyValue("波形") { Placeholder(60) }
                KeyValue("负载") { Placeholder(52) }
            }
        }
    }) {
        when (page) {
            Page.DMM -> {
                Row(Modifier.fillMaxWidth().height(76.dp).background(MaterialTheme.colors.surface, panelShape),
                    horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically) {
                    repeat(4) { Placeholder(40, 30) }
                }
                Group { KeyValue("自动捕获") { Placeholder(40, 22) } }
            }
            Page.OSC -> {
                Group {
                    KeyValue("采集") { Placeholder(54) }
                    Hairline()
                    KeyValue("时基 / 格") { Placeholder(72) }
                }
                for (channel in listOf("CH1", "CH2")) {
                    Group { KeyValue(channel, labelWeight = FontWeight.SemiBold) { Placeholder(42, 22) } }
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Heading("边沿触发")
                    Group { KeyValue("触发源") { Placeholder(56) } }
                }
            }
            Page.AG -> {
                Heading("信号参数")
                Group {
                    for (label in listOf("频率 (Hz)", "幅度 (Vpp)", "偏置 (V)")) {
                        Row(Modifier.fillMaxWidth().height(68.dp), horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(label, color = muted)
                            Placeholder(90, 24)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MeterFooter(status: String, rawMode: Boolean, selectRaw: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(status, Modifier.weight(1f), color = muted, fontSize = 14.sp)
        val position by animateFloatAsState(
            targetValue = if (rawMode) 1f else 0f,
            animationSpec = spring(dampingRatio = .74f, stiffness = 520f),
            visibilityThreshold = .001f, label = "Meter mode"
        )
        Box(Modifier.clip(segmentTrackShape).background(segmentTrackColor)) {
            val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
            Box(Modifier.matchParentSize()) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(.5f).graphicsLayer {
                    translationX = direction * size.width * position
                    val progress = position.coerceIn(0f, 1f)
                    val stretch = 4f * progress * (1f - progress)
                    scaleX = 1f + .14f * stretch
                    scaleY = 1f - .04f * stretch
                }.padding(4.dp).shadow(1.dp, segmentSelectionShape)
                    .background(selectionFill))
            }
            Row(Modifier.selectableGroup().width(IntrinsicSize.Max)) {
                for (raw in listOf(false, true)) {
                    val emphasis = if (raw) position else 1f - position
                    Box(Modifier.weight(1f).selectable(rawMode == raw, role = Role.RadioButton) { selectRaw(raw) }
                        .sizeIn(minWidth = 66.dp, minHeight = 44.dp).padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center) {
                        Text(if (raw) "原始" else "防抖", color = lerp(muted, accent, emphasis.coerceIn(0f, 1f)),
                            fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

@Composable
fun MeterTrend(state: Reading, tick: Int, nearZero: Boolean) {
    if (nearZero || state.value.toBigDecimalOrNull() == null) {
        Trend(emptyList())
        return
    }
    key(state.unit, state.range) { LiveTrend(state, tick) }
}

@Composable
private fun LiveTrend(state: Reading, tick: Int) {
    val samples = remember { mutableStateListOf<Double>() }
    val progress = remember { Animatable(1f) }
    LaunchedEffect(tick) {
        val sample = state.value.toDoubleOrNull()
        if (sample == null || !sample.isFinite()) {
            samples.clear()
        } else if (!state.hold || samples.isEmpty()) {
            // Keep the departing sample until it has scrolled past the left edge.
            if (samples.size == 61) samples.removeAt(0)
            samples.add(sample)
            if (samples.size > 1) {
                progress.snapTo(0f)
                progress.animateTo(1f, tween(245, easing = LinearEasing))
            }
        }
    }
    val resolution = state.value.toBigDecimalOrNull()?.ulp()?.toDouble() ?: 1.0
    Trend(samples, resolution) { progress.value }
}

@Composable
fun Trend(values: List<Double>, resolution: Double = 1.0, progress: () -> Float = { 1f }) {
    val color = accent
    val line = muted.copy(alpha = .16f)
    Canvas(Modifier.fillMaxWidth().height(72.dp).padding(horizontal = 5.dp, vertical = 9.dp)) {
        for (index in 0..20) {
            val x = size.width * index / 20f
            val half = if (index % 5 == 0) 5.dp.toPx() else 2.dp.toPx()
            drawLine(line, Offset(x, center.y - half), Offset(x, center.y + half), 1.dp.toPx())
        }
        drawLine(line, Offset(0f, center.y), Offset(size.width, center.y), 1.dp.toPx())
        if (values.isEmpty()) return@Canvas
        val t = progress().toDouble()
        val before = values.dropLast(1).ifEmpty { values }
        val after = values.takeLast(60)
        val low = before.min() * (1 - t) + after.min() * t
        val high = before.max() * (1 - t) + after.max() * t
        val span = maxOf(10 * resolution, (high - low) * 1.2)
        val mid = (high + low) * .5
        val points = values.mapIndexed { index, v ->
            val newest = index == values.lastIndex && index > 0
            val level = if (newest) values[index - 1] * (1 - t) + v * t else v
            val y = (.5 - (level - mid) / span).coerceIn(0.0, 1.0)
            val distance = if (newest || values.size == 1) 0f else values.lastIndex - index - 1 + t.toFloat()
            Offset(size.width * (1f - distance / 59f), size.height * y.toFloat())
        }
        val path = Path().apply {
            moveTo(points.first().x, points.first().y)
            for (i in 1..points.lastIndex) {
                val a = points[i - 1]
                val b = points[i]
                val x = (a.x + b.x) * .5f
                cubicTo(x, a.y, x, b.y, b.x, b.y)
            }
        }
        drawPath(path, color, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx(), join = StrokeJoin.Round))
        path.lineTo(size.width, size.height)
        path.lineTo(points.first().x, size.height)
        path.close()
        drawPath(path, Brush.verticalGradient(listOf(color.copy(alpha = .18f), Color.Transparent)))
        drawCircle(color, 4.dp.toPx(), points.last())
    }
}
