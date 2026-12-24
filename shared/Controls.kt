package local.openhds.mobile

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.abs

private val choiceIndicatorWidth = 12.dp
private val choiceIndicatorSpacing = 7.dp
internal val scopeControlInset = 8.dp
internal val scopeValueInset = scopeControlInset + choiceIndicatorWidth + choiceIndicatorSpacing

@Composable
fun ChoiceIndicator() {
    val color = LocalContentColor.current.copy(alpha = LocalContentAlpha.current)
    Canvas(Modifier.padding(start = choiceIndicatorSpacing).size(choiceIndicatorWidth, 16.dp)) {
        for (sign in listOf(-1, 1)) {
            val tip = center + Offset(0f, sign * 6.dp.toPx())
            val dy = -sign * 3.5.dp.toPx()
            for (side in listOf(-1, 1)) {
                drawLine(color, tip, tip + Offset(side * 3.5.dp.toPx(), dy), 1.6.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}

@Composable
fun Choice(label: String, choices: List<String>, selected: String? = null, enabled: Boolean = true,
           alignEnd: Boolean = false, select: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val button = Modifier.heightIn(min = 48.dp)
    Box(if (alignEnd) Modifier.fillMaxWidth(.5f) else Modifier) {
        TextButton(onClick = { open = true }, enabled = enabled,
            modifier = if (alignEnd) button.fillMaxWidth() else button,
            contentPadding = if (alignEnd) PaddingValues(horizontal = scopeControlInset, vertical = 8.dp)
                else ButtonDefaults.TextButtonContentPadding) {
            Text(label, if (alignEnd) Modifier.weight(1f) else Modifier, textAlign = TextAlign.End)
            ChoiceIndicator()
        }
        DropdownMenu(expanded = open && enabled, onDismissRequest = { open = false }) {
            for (item in choices) {
                val active = item == (selected ?: label)
                DropdownMenuItem(onClick = {
                    open = false
                    select(item)
                }, modifier = Modifier.semantics { this.selected = active }) {
                    Text(item, color = if (active) accent else ink,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
    }
}

private val scopeChoiceHeight @Composable get() = maxOf(48.dp, (22 * LocalDensity.current.fontScale + 18).dp)

@Composable
internal fun Modifier.scopeChoiceThumb() = height(scopeChoiceHeight - 14.dp)
    .shadow(2.dp, CircleShape).background(selectionFill, CircleShape)

@Composable
internal fun ScopeChoiceRow(title: String, ruler: Boolean = false, control: @Composable () -> Unit) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val titleWidth = with(density) { measurer.measure(title, MaterialTheme.typography.body1).size.width.toDp() }
    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min = 50.dp).padding(end = scopeControlInset)) {
        val preferred = maxOf(198.dp, (96 + 80 * density.fontScale).dp)
        val minimum = (96 + 80 * density.fontScale).dp
        val width = (maxWidth - titleWidth - 8.dp).takeIf { it >= minimum }
            ?.coerceAtMost(preferred) ?: preferred.coerceAtMost(maxWidth)
        @Composable fun Control() {
            val height = scopeChoiceHeight
            Box(Modifier.width(width).height(if (ruler) height + 12.dp else height),
                contentAlignment = if (ruler) Alignment.TopCenter else Alignment.Center) {
                // The painted capsule is inset from the full touch target.
                Box(Modifier.fillMaxWidth().height(height).padding(vertical = 3.dp)
                    .background(if (ruler) Color(0xff090a0c) else segmentTrackColor, CircleShape)
                    .border(1.dp, panelLine, CircleShape))
                control()
            }
        }
        if (titleWidth + width + 8.dp <= maxWidth) {
            Row(Modifier.fillMaxWidth().heightIn(min = 50.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text(title)
                Control()
            }
        } else {
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalAlignment = Alignment.End) {
                Text(title, Modifier.align(Alignment.Start))
                Control()
            }
        }
    }
}

@Composable
private fun RangeRow(title: String, label: String, raw: String, unit: String, choices: List<String>,
                     waiting: Boolean, select: (String) -> Unit) {
    val wheel = remember { WheelVisibility() }
    val valid = if (unit == "X") raw in choices else quantity(raw) != null
    ScopeChoiceRow(title, ruler = true) {
        if (valid) key(choices) {
            WheelContent(wheel, waiting) {
                ScopeWheel(label, raw, unit, choices, accent, true, waiting,
                    wheel::toggle, rowWheel = wheel, select = select)
            }
        } else Text(raw, color = muted)
    }
}

@Composable
internal fun ScopeTraceReading(channel: Trace, tint: Color, axis: ScopeAxis, tight: Boolean) {
    val enabled = channel.data.isNotEmpty()
    val frequency = channel.frequency.takeIf { it.isFinite() && it > 0 }?.let { scopeValue(it, "Hz") }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(channel.name, color = if (enabled) tint else muted, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            if (enabled && frequency != null) Text(frequency, Modifier.weight(1f), style = scopeReadingStyle,
                color = muted, fontSize = 13.sp, textAlign = TextAlign.End)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(if (enabled) axis.division(channel.scale, channel.unit) else "已关闭", Modifier.weight(1f),
                style = scopeReadingStyle, color = if (enabled) ink else muted, fontSize = if (tight) 14.sp else 16.sp,
                fontWeight = FontWeight.SemiBold)
            if (enabled) Text(channel.probe.replace('X', '×'), color = muted, fontSize = 13.sp)
        }
    }
}

internal enum class ScopeSection(val label: String) {
    CAPTURE("采集"), CHANNELS("通道"), TRIGGER("触发")
}

// Keep the plot and section selector outside the settings scroll range.
// On short windows the plot can scroll independently to keep all tools reachable.
@Composable
private fun ScopeLayout(section: MutableState<ScopeSection>, display: @Composable () -> Unit,
                        settings: @Composable ColumnScope.() -> Unit) {
    val gap = 5.dp
    @Composable fun Controls(modifier: Modifier) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(gap)) {
            SectionTabs(ScopeSection.entries, section.value, true, ScopeSection::label) { section.value = it }
            key(section.value) {
                val fade = remember { androidx.compose.animation.core.Animatable(.65f) }
                LaunchedEffect(Unit) { fade.animateTo(1f, tween(135)) }
                Column(Modifier.weight(1f).fillMaxWidth().graphicsLayer { alpha = fade.value }
                    .verticalScroll(rememberScrollState()).padding(bottom = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp), content = settings)
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val plotScroll = rememberScrollState()
        if (maxWidth >= 720.dp) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(Modifier.weight(1.15f).verticalScroll(plotScroll)) { display() }
                Controls(Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            // Reserve space independently of the selected group's measured height.
            val plotLimit = maxOf(maxHeight * .45f, maxHeight - 212.dp)
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
                Column(Modifier.fillMaxWidth().heightIn(max = plotLimit).verticalScroll(plotScroll)) { display() }
                Controls(Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
}

private val probeOptions = listOf("1×", "10×", "100×", "1000×")

@Composable
private fun ChannelHeader(channels: List<Trace>, index: Int, enabled: Boolean, preview: Boolean,
                          choose: (Int) -> Unit, changeProbe: (String) -> Unit, toggle: (Boolean) -> Unit) {
    val channel = channels[index]
    val font = LocalDensity.current.fontScale
    val probe = channel.probe.replace('X', '×')
    @Composable fun Probe(compact: Boolean = false) {
        Choice(if (compact) probe else "探头 $probe", probeOptions, selected = probe) {
            if (it != probe) changeProbe(it.replace('×', 'X'))
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val showProbe = enabled && !preview
        val compact = maxWidth < (96 + 206 * font).dp
        val inline = maxWidth >= (96 + 162 * font).dp
        val selectorWidth = minOf((if (compact) 102 else 118).dp * font, (maxWidth - 78.dp).coerceAtLeast(0.dp))
        Column {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Row(Modifier.width(selectorWidth).height(IntrinsicSize.Max).selectableGroup()) {
                    channels.forEachIndexed { i, trace ->
                        ScopeTabLabel(trace.name, i == index, channelColor = traceColors[i]) { choose(i) }
                    }
                }
                if (showProbe && inline) key(index) { Probe(compact) }
                InstrumentSwitch("${channel.name} 显示", enabled, toggle)
            }
            if (showProbe && !inline) key(index) {
                Hairline()
                Box(Modifier.align(Alignment.End)) { Probe() }
            }
        }
    }
}

@Composable
internal fun ScopeView(screen: Screen, applySetting: (Setting) -> Unit, preview: Boolean = false, waiting: Boolean = false,
              measurements: ScopeMeasurements, section: MutableState<ScopeSection>,
              liveFrame: () -> Screen = { screen }, targets: Map<String, String> = emptyMap(),
              adjustments: ScopeAdjustments? = null, expand: () -> Unit) {
    val running = targets.runTarget(screen)
    val view = remember { ScopeInspection().apply { selected = measurements.activeChannel.coerceAtLeast(0) } }
    fun send(setting: Setting) {
        // Leave a frozen cursor frame before presenting a new capture or device range.
        view.measure = null
        when (setting.path) {
            scopeAutoSet.path -> view.reset()
            ScopeDeviceAxis.TIME.scalePath -> view.time = ScopeAxis()
            ScopeDeviceAxis.CH1.scalePath -> view.vertical[0] = ScopeAxis()
            ScopeDeviceAxis.CH2.scalePath -> view.vertical[1] = ScopeAxis()
        }
        applySetting(setting)
    }
    val trigger = if (section.value == ScopeSection.TRIGGER) {
        val index = screen.channels.indexOfFirst { it.name == screen.source }
        val trace = screen.channels.getOrNull(index)
        val axis = channelAxis(index)
        val device = adjustments.takeUnless { preview }
        val frame by rememberUpdatedState(screen)
        val localChange by rememberUpdatedState(::send)
        // Readbacks may arrive during the drag. Only a range or source change ends it.
        remember(screen.source, trace?.scale, trace?.probe, device) {
            TriggerMotion(
                level = { device?.triggerLevel(frame) ?: quantity(frame.level) },
                adjust = { volts ->
                    view.measure = null
                    if (device != null && axis != null) device.add(ScopeAdjustment.Trigger(axis, volts))
                    else if (preview) localChange(Setting(triggerLevelPath, number(volts) + "V"))
                }
            )
        }
    } else null
    ScopeLayout(section, display = {
        ScopeWaveformCard(liveFrame(), expand, targets.isNotEmpty(), view, measurements,
            trigger, waiting, targets[triggerLevelPath])
    }) {
        when (section.value) {
            ScopeSection.CAPTURE -> {
                Group(scopeSettingsShape) {
                    KeyValue("采集") {
                        TextButton(onClick = { send(scopeAutoSet) }, enabled = !waiting && scopeAutoSet.path !in targets,
                            modifier = Modifier.heightIn(min = 48.dp)
                                .semantics { contentDescription = if (preview) "恢复默认波形" else "AUTO 自动设置示波器" }) {
                            Text(if (preview) "重置" else "AUTO", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.width(8.dp))
                        TextButton(onClick = { send(Setting(":RUNNing", if (running) "STOP" else "RUN")) },
                            enabled = !waiting, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(if (running) "暂停" else "运行", Modifier.background(if (waiting) segmentTrackColor else signalGreen,
                                CircleShape).padding(horizontal = 18.dp, vertical = 7.dp), color = if (waiting) muted else MaterialTheme.colors.onPrimary, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Hairline()
                    RangeRow("时基 / 格", "时基", targets[":HORizontal:SCALe"] ?: screen.timebase, "s", timebases, waiting) {
                        send(Setting(":HORizontal:SCALe", it))
                    }
                }
            }
            ScopeSection.CHANNELS -> {
                // Follow the active trace on entry, but allow selecting an off channel to re-enable it.
                LaunchedEffect(Unit) {
                    view.channel(screen).takeIf { it >= 0 }?.let { view.selected = it }
                }
                val index = view.selected
                val trace = screen.channels.getOrNull(index) ?: return@ScopeLayout
                val ch = trace.copy(
                    scale = targets[":${trace.name}:SCALe"] ?: trace.scale,
                    probe = targets[":${trace.name}:PROBe"] ?: trace.probe,
                    coupling = targets[":${trace.name}:COUPling"] ?: trace.coupling)
                val on = targets.channelTarget(ch)
                fun setChannel(parameter: String, value: String) {
                    if (on) send(Setting(":${ch.name}:$parameter", value))
                }
                Group(scopeSettingsShape) {
                    ChannelHeader(screen.channels, index, on, preview,
                        choose = { view.selected = it },
                        changeProbe = { setChannel("PROBe", it) },
                        toggle = { send(Setting(":${ch.name}:DISPlay", if (it) "ON" else "OFF")) })
                    // Dispose old gestures and open menus before editing a different input.
                    key(ch.name) {
                        AnimatedVisibility(
                            visible = on,
                            enter = expandVertically(tween(195), expandFrom = Alignment.Top) + fadeIn(tween(135)),
                            exit = shrinkVertically(tween(165), shrinkTowards = Alignment.Top) + fadeOut(tween(110))
                        ) {
                            Column {
                                Hairline()
                                RangeRow("垂直档位", "${ch.name} 垂直档位", ch.scale, ch.unit, ch.scaleChoices(), waiting) {
                                    setChannel("SCALe", it)
                                }
                                Hairline()
                                ScopeSegmentedChoice("耦合", ch.coupling, listOf("AC", "DC", "GND"),
                                    groupLabel = "${ch.name} 耦合") {
                                    setChannel("COUPling", it)
                                }
                            }
                        }
                    }
                }
            }
            ScopeSection.TRIGGER -> TriggerPanel(screen, targets, preview, waiting, requireNotNull(trigger), ::send)
        }
    }
}

@Composable
private fun EditValue(label: String, actual: Double, error: (Double) -> String?,
                      apply: (Double) -> Unit) {
    var draft by remember(actual, label) { mutableStateOf<String?>(null) }
    val readback = number(actual)
    val text = draft ?: readback
    val value = text.toDoubleOrNull()?.takeIf { it.isFinite() }
    val issue = if (value == null) "请输入数字" else error(value)
    val focus = LocalFocusManager.current
    val submit: () -> Unit = submit@{
        val current = draft?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return@submit
        if (error(current) != null) return@submit
        apply(current)
        draft = null
        focus.clearFocus()
    }
    val field: @Composable (Modifier) -> Unit = { modifier ->
        TextField(text, { draft = it }, modifier.semantics { contentDescription = label },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            textStyle = LocalTextStyle.current.copy(color = accent, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End),
            isError = draft != null && issue != null,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
            colors = TextFieldDefaults.textFieldColors(backgroundColor = MaterialTheme.colors.background,
                unfocusedIndicatorColor = Color.Transparent, unfocusedLabelColor = muted))
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        val stacked = maxWidth.value < 265 * LocalDensity.current.fontScale
        Column {
            if (stacked) Text(label, Modifier.padding(bottom = 6.dp), color = muted)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!stacked) Text(label, Modifier.weight(.42f), color = muted)
                field(Modifier.weight(.58f))
            }
            if (draft != null) Row(Modifier.align(Alignment.End)) {
                TextButton(onClick = { draft = null; focus.clearFocus() }) { Text("取消") }
                TextButton(enabled = issue == null, onClick = submit) { Text("设置") }
            }
        }
    }
    if (draft != null && issue != null) Text(issue, color = MaterialTheme.colors.error, fontSize = 13.sp)
}

@Composable
private fun WavePreview(gen: Generator) {
    if (gen.shape !in listOf("SINe", "SQUare", "PULSe", "RAMP")) return
    val line = signalGreen
    val baseline = muted.copy(alpha = .2f)
    val ratio = ((gen.extra ?: 50.0) / 100.0).coerceIn(0.0, 1.0).toFloat()
    Canvas(Modifier.fillMaxWidth().height(88.dp).background(plotBackground, MaterialTheme.shapes.small)
        .padding(horizontal = 8.dp, vertical = 14.dp)) {
        for (i in 1..11) {
            val x = size.width * i / 12
            drawLine(baseline, Offset(x, 0f), Offset(x, size.height))
        }
        drawLine(baseline, Offset(0f, center.y), Offset(size.width, center.y), 1.dp.toPx())
        val period = size.width / 3
        val path = Path()
        if (gen.shape == "SINe") {
            path.moveTo(0f, center.y)
            for (step in 1..240) {
                val phase = step * Math.PI / 40
                path.lineTo(size.width * step / 240, center.y * (1f - kotlin.math.sin(phase).toFloat()))
            }
        } else {
            val ramp = gen.shape == "RAMP"
            path.moveTo(0f, if (ramp) size.height else 0f)
            repeat(3) { cycle ->
                val edge = (cycle + ratio) * period
                val end = (cycle + 1) * period
                path.lineTo(edge, 0f)
                if (!ramp) path.lineTo(edge, size.height)
                path.lineTo(end, size.height)
                if (!ramp && cycle < 2) path.lineTo(end, 0f)
            }
        }
        drawPath(path, line, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun GeneratorView(gen: Generator, send: (Setting) -> Unit) {
    InstrumentLayout(display = {
        InstrumentDisplay {
            KeyValue("信号输出", FontWeight.SemiBold) {
                StatusBadge(if (gen.enabled) "已开启" else "已关闭",
                    if (gen.enabled) Color(0xff77e6aa) else muted)
                InstrumentSwitch("信号输出", gen.enabled) {
                    send(if (it) Setting(":CHANnel", "ON", gen) else Setting(":CHANnel", "OFF"))
                }
            }
            Hairline()
            val (factor, unit) = when {
                gen.hz >= 1e6 -> 1e6 to "MHz"
                gen.hz >= 1e3 -> 1e3 to "kHz"
                else -> 1.0 to "Hz"
            }
            Column(Modifier.fillMaxWidth().padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${number(gen.hz / factor)} $unit", fontSize = 36.sp, fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center)
                Text("${number(gen.amplitude)} Vpp   ·   偏置 ${number(gen.offset)} V", color = muted, fontSize = 15.sp)
                WavePreview(gen)
            }
        }
    }) {
        Group {
            KeyValue(if (gen.enabled) "波形" else "波形 · 切换即开启输出") {
                Choice(waves[gen.shape] ?: gen.shape, waves.values.toList()) { label ->
                    val target = waves.entries.first { it.value == label }.key
                    if (target != gen.shape) send(Setting(":FUNCtion", target, gen))
                }
            }
            KeyValue("负载") { Text(if (gen.load == "INF") "高阻" else gen.load + " Ω", color = muted) }
        }
        Heading("信号参数")
        Group {
            val params = linkedMapOf("FREQuency" to ("频率 (Hz)" to gen.hz),
                "AMPLitude" to ("幅度 (Vpp)" to gen.amplitude), "OFFSet" to ("偏置 (V)" to gen.offset))
            if (gen.extra != null) {
                if (gen.shape == "RAMP") params["SYMMetry"] = "对称度 (%)" to gen.extra
                else params["DTYCycle"] = "占空比 (%)" to gen.extra
            }
            for ((key, param) in params) {
                val (label, actual) = param
                if (key != "FREQuency") Hairline()
                EditValue(label, actual, { gen.validate(key, it) }) { value ->
                    val format = if (key == "DTYCycle" || key == "SYMMetry") "%.1f" else "%.6e"
                    send(Setting(":FUNCtion:$key", String.format(Locale.US, format, value), gen))
                }
            }
        }
    }
}
