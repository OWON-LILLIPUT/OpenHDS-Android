package local.openhds.mobile

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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

@Composable
private fun RangeRow(title: String, label: String, raw: String, unit: String, choices: List<String>,
                     waiting: Boolean, select: (String) -> Unit) {
    val wheel = remember { WheelVisibility() }
    val valid = if (unit == "X") raw in choices else quantity(raw) != null
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val titleWidth = with(density) { measurer.measure(title, MaterialTheme.typography.body1).size.width.toDp() }
    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min = 50.dp).padding(end = scopeControlInset)) {
        val width = maxOf(198.dp, (96 + 80 * density.fontScale).dp).coerceAtMost(maxWidth)
        @Composable fun Control() {
            Box(Modifier.width(width), contentAlignment = Alignment.CenterEnd) {
                if (valid) key(choices) {
                    WheelContent(wheel, waiting) {
                        ScopeWheel(label, raw, unit, choices, accent, true, waiting,
                            wheel::toggle, rowWheel = wheel, select = select)
                    }
                } else Text(raw, Modifier.padding(end = scopeValueInset), color = muted)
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
internal fun ScopeWaveformCard(screen: Screen?, expand: (() -> Unit)? = null) {
    InstrumentTheme(dark = true) {
        val action = if (expand == null) Modifier else Modifier.clickable(
            onClickLabel = "全屏查看波形", role = Role.Button, onClick = expand)
        Column(Modifier.fillMaxWidth().clip(panelShape).background(scopePanelBackground)
            .then(action).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 26.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    val timebase = screen?.let {
                        val value = quantity(it.timebase)?.let { seconds -> scopeValue(seconds, "s") } ?: it.timebase
                        "$value/格"
                    } ?: "波形"
                    Text(timebase, Modifier.weight(1f), style = scopeReadingStyle,
                        color = ink, fontWeight = FontWeight.SemiBold, fontSize = 19.sp)
                    if (expand != null) {
                        Text("全屏", Modifier.background(accent.copy(alpha = .13f), MaterialTheme.shapes.small)
                            .padding(horizontal = 10.dp, vertical = 4.dp), color = accent,
                            fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                }
                if (screen == null) {
                    Spacer(Modifier.height((16 * LocalDensity.current.fontScale).dp))
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(screen.rate, Modifier.weight(1f).alignByBaseline(), style = scopeReadingStyle,
                            color = muted, fontSize = 13.sp)
                        Text(if (screen.running) "运行中" else "已暂停", Modifier.alignByBaseline(),
                            color = if (screen.running) Color(0xff77e6aa) else traceColors.first(), fontSize = 13.sp)
                    }
                }
            }
            Box(Modifier.fillMaxWidth().aspectRatio(1.5f).clip(MaterialTheme.shapes.small)
                .background(plotBackground), contentAlignment = Alignment.Center) {
                Canvas(Modifier.matchParentSize().semantics { contentDescription = "波形图" }) {
                    scopeGrid()
                    if (screen != null) drawTraces(screen)
                }
                if (screen == null || screen.channels.none { it.data.isNotEmpty() }) {
                    Text(if (screen == null) "正在读取波形" else "开启通道以查看波形",
                        Modifier.padding(12.dp), color = muted, fontSize = 14.sp, textAlign = TextAlign.Center)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (screen == null) {
                    for (channel in listOf("CH1", "CH2")) Text(channel, color = muted, fontSize = 14.sp)
                } else screen.channels.forEachIndexed { index, channel ->
                    ScopeTraceReading(channel, traceColors[index])
                }
            }
        }
    }
}

@Composable
private fun ScopeTraceReading(channel: Trace, tint: Color) {
    val enabled = channel.data.isNotEmpty()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val font = LocalDensity.current.fontScale
        val compact = maxWidth.value < 290 * font
        val scale = (quantity(channel.scale)?.let { scopeValue(it, channel.unit) } ?: channel.scale) + "/格"
        val probe = channel.probe.replace('X', '×')
        val frequency = channel.frequency.takeIf { it.isFinite() && it > 0 }?.let { scopeValue(it, "Hz") }
        Row(Modifier.animateContentSize(tween(260)), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(channel.name, Modifier.width((42 * font).dp).alignByBaseline(),
                color = if (enabled) tint else muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            when {
                !enabled -> Text("已关闭", Modifier.alignByBaseline(), color = muted, fontSize = 14.sp)
                compact -> Column(Modifier.weight(1f).alignByBaseline()) {
                    Text(scale, style = scopeReadingStyle, color = ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text(listOfNotNull(probe, frequency).joinToString(" · "), style = scopeReadingStyle,
                        color = muted, fontSize = 13.sp)
                }
                else -> {
                    Text(scale, Modifier.weight(1f).alignByBaseline(), style = scopeReadingStyle,
                        color = ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text(probe, Modifier.width((50 * font).dp).alignByBaseline(), style = scopeReadingStyle,
                        color = muted, fontSize = 13.sp, textAlign = TextAlign.End)
                    Text(frequency.orEmpty(), Modifier.width((76 * font).dp).alignByBaseline(), style = scopeReadingStyle,
                        color = muted, fontSize = 13.sp, textAlign = TextAlign.End)
                }
            }
        }
    }
}

@Composable
fun ScopeView(screen: Screen, send: (Setting) -> Unit, preview: Boolean = false, waiting: Boolean = false,
              liveFrame: () -> Screen = { screen }, expand: () -> Unit) {
    InstrumentLayout(display = { ScopeWaveformCard(liveFrame(), expand) }) {
        Group {
            KeyValue("采集") {
                TextButton(onClick = { send(Setting(":RUNNing", if (screen.running) "STOP" else "RUN")) },
                    modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (screen.running) "暂停" else "运行")
                }
            }
            if (!preview) {
                Hairline()
                RangeRow("时基 / 格", "时基", screen.timebase, "s", timebases, waiting) {
                    send(Setting(":HORizontal:SCALe", it))
                }
            }
        }
        if (preview) return@InstrumentLayout
        for (ch in screen.channels) {
            Group {
                val on = ch.data.isNotEmpty()
                KeyValue(ch.name, labelWeight = FontWeight.SemiBold) {
                    InstrumentSwitch("${ch.name} 显示", on) { send(Setting(":${ch.name}:DISPlay", if (it) "ON" else "OFF")) }
                }
                AnimatedVisibility(
                    visible = on,
                    enter = expandVertically(tween(320), expandFrom = Alignment.Top) + fadeIn(tween(200, 60)),
                    exit = shrinkVertically(tween(260), shrinkTowards = Alignment.Top) + fadeOut(tween(170))
                ) {
                    // The controls remain composed during exit, after the instrument has disabled the channel.
                    fun setChannel(parameter: String, value: String) {
                        if (on) send(Setting(":${ch.name}:$parameter", value))
                    }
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
                        Hairline()
                        RangeRow("探头倍率", "${ch.name} 探头倍率", ch.probe, "X", listOf("1X","10X","100X","1000X"), waiting) {
                            setChannel("PROBe", it)
                        }
                    }
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Heading("边沿触发")
            Group {
                ScopeSegmentedChoice("触发源", screen.source, listOf("CH1", "CH2")) {
                    send(Setting(":TRIGger:SOURce", it))
                }
                Hairline()
                val edge = if (screen.edge.equals("RISe", true)) "上升沿" else "下降沿"
                ScopeSegmentedChoice("方向", edge, listOf("上升沿", "下降沿")) {
                    send(Setting(":TRIGger:EDGe", if (it == "上升沿") "RISe" else "FALL"))
                }
                Hairline()
                val mode = triggerModes[screen.sweep] ?: screen.sweep
                ScopeSegmentedChoice("触发模式", mode, triggerModes.values.toList()) { selected ->
                    send(Setting(":TRIGger:SWEep", triggerModes.entries.first { it.value == selected }.key))
                }
                Hairline()
                EditValue("触发电平 (V)", quantity(screen.level) ?: 0.0,
                    { if (abs(it) > 1e6) "电平超限" else null }, alignEnd = true) {
                    send(Setting(":TRIGger:EDGe:LEVel", number(it) + "V"))
                }
            }
        }
    }
}

@Composable
private fun EditValue(label: String, actual: Double, error: (Double) -> String?,
                      alignEnd: Boolean = false, apply: (Double) -> Unit) {
    var draft by remember(actual, label) { mutableStateOf<String?>(null) }
    val readback = number(actual)
    val text = draft ?: readback
    val value = text.toDoubleOrNull()?.takeIf { it.isFinite() }
    val issue = if (value == null) "请输入数字" else error(value)
    val focus = LocalFocusManager.current
    fun submit() {
        if (draft == null || value == null || issue != null) return
        apply(value)
        draft = null
        if (alignEnd) focus.clearFocus()
    }
    val fieldStyle = if (alignEnd) LocalTextStyle.current.merge(scopeReadingStyle).copy(textAlign = TextAlign.End)
        else LocalTextStyle.current
    val field: @Composable (Modifier) -> Unit = { modifier ->
        TextField(text, { draft = it },
            if (alignEnd) modifier.semantics { contentDescription = label } else modifier,
            singleLine = true,
            keyboardOptions = if (alignEnd) KeyboardOptions(imeAction = ImeAction.Done) else KeyboardOptions.Default,
            keyboardActions = if (alignEnd) KeyboardActions(onDone = { submit() }) else KeyboardActions.Default,
            trailingIcon = if (alignEnd && draft != null) {
                {
                    IconButton(onClick = ::submit, enabled = issue == null, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.Check, contentDescription = "确认触发电平",
                            tint = if (issue == null) accent else muted.copy(alpha = .4f))
                    }
                }
            } else null,
            label = if (alignEnd) null else { { Text(label) } },
            textStyle = fieldStyle,
            isError = draft != null && issue != null,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
            colors = TextFieldDefaults.textFieldColors(backgroundColor = MaterialTheme.colors.background,
                unfocusedIndicatorColor = Color.Transparent, unfocusedLabelColor = muted))
    }
    if (alignEnd) {
        val labelStyle = LocalTextStyle.current.copy(fontSize = 16.sp, fontWeight = FontWeight.Normal)
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val labelWidth = with(density) { measurer.measure(label, labelStyle).size.width.toDp() }
        val readbackWidth = with(density) { measurer.measure(readback, fieldStyle).size.width.toDp() }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(end = scopeControlInset)) {
            val halfWidth = (maxWidth - scopeControlInset) / 2
            val inputWidth = maxOf(halfWidth, readbackWidth + 80.dp, 198.dp.coerceAtMost(maxWidth - labelWidth - 8.dp))
                .coerceAtMost(maxWidth)
            val input = Modifier.width(inputWidth).padding(vertical = 6.dp)
            if (labelWidth + 8.dp + inputWidth <= maxWidth) {
                KeyValue(label) { field(input) }
            } else {
                Column(Modifier.fillMaxWidth()) {
                    Text(label, Modifier.padding(top = 6.dp), style = labelStyle)
                    field(Modifier.align(Alignment.End).then(input))
                }
            }
        }
    } else {
        Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            field(Modifier.weight(1f))
            if (draft != null) TextButton(enabled = issue == null, onClick = ::submit) { Text("设置") }
        }
    }
    if (draft != null && issue != null) Text(issue, color = MaterialTheme.colors.error, fontSize = 13.sp)
}

@Composable
private fun WavePreview(gen: Generator) {
    if (gen.shape !in listOf("SINe", "SQUare", "PULSe", "RAMP")) return
    val line = accent
    val baseline = muted.copy(alpha = .2f)
    val ratio = ((gen.extra ?: 50.0) / 100.0).coerceIn(0.0, 1.0).toFloat()
    Canvas(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 4.dp, vertical = 7.dp)) {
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
        Group {
            KeyValue("信号输出") {
                Text(if (gen.enabled) "已开启" else "已关闭", color = muted, fontSize = 14.sp)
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
                Text("${number(gen.hz / factor)} $unit", fontSize = 36.sp, fontWeight = FontWeight.SemiBold)
                Text("${number(gen.amplitude)} Vpp   ·   偏置 ${number(gen.offset)} V", color = muted, fontSize = 15.sp)
                WavePreview(gen)
            }
            Hairline()
            KeyValue("波形") {
                Choice(waves[gen.shape] ?: gen.shape, waves.values.toList()) { label ->
                    val target = waves.entries.first { it.value == label }.key
                    if (target != gen.shape) send(Setting(":FUNCtion", target, gen))
                }
            }
            if (!gen.enabled) Text("更换波形会立即开启输出", color = muted, fontSize = 14.sp)
            KeyValue("负载") { Text(if (gen.load == "INF") "高阻" else gen.load + " Ω", color = muted) }
        }
    }) {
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
