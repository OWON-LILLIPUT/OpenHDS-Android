package local.openhds.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.abs

@Composable
fun ChoiceIndicator() {
    val color = LocalContentColor.current.copy(alpha = LocalContentAlpha.current)
    Canvas(Modifier.padding(start = 7.dp).size(12.dp, 16.dp)) {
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
           select: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(label)
            ChoiceIndicator()
        }
        DropdownMenu(expanded = open && enabled, onDismissRequest = { open = false }) {
            for (item in choices) DropdownMenuItem(onClick = {
                open = false
                select(item)
            }) { Text(item, color = if (item == (selected ?: label)) accent else ink) }
        }
    }
}

fun DrawScope.scopeGrid() {
    for (i in 0..12) {
        val x = size.width * i / 12
        drawLine(Color.White.copy(alpha = if (i == 6) .38f else .13f), Offset(x,0f), Offset(x,size.height))
    }
    for (i in 0..8) {
        val y = size.height * i / 8
        drawLine(Color.White.copy(alpha = if (i == 4) .38f else .13f), Offset(0f,y), Offset(size.width,y))
    }
}

@Composable
fun ScopeView(screen: Screen, send: (Setting) -> Unit, preview: Boolean = false, expand: () -> Unit) {
    val colors = traceColors
    InstrumentLayout(display = {
        val background = Brush.verticalGradient(listOf(Color(0xff192739), Color(0xff0c121d)))
        Column(Modifier.fillMaxWidth().background(background, panelShape)
            .clickable(onClickLabel = "全屏查看波形", onClick = expand).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val compact = maxWidth.value < 305 * LocalDensity.current.fontScale
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${screen.timebase}/格", color = Color.White,
                            fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                        if (compact) Text(screen.rate, color = Color(0xffc3ccdb), fontSize = 13.sp)
                    }
                    if (!compact) Text(screen.rate, color = Color(0xffc3ccdb), fontSize = 13.sp)
                    Text(if (screen.running) "运行中" else "已暂停", Modifier.padding(start = 14.dp),
                        color = if (screen.running) Color(0xff77e6aa) else Color(0xffffd85e), fontSize = 13.sp)
                    Text("全屏", Modifier.padding(start = 14.dp), color = Color(0xff9bcaff), fontSize = 14.sp)
                }
            }
            Canvas(Modifier.fillMaxWidth().aspectRatio(1.5f)) {
                scopeGrid()
                drawTraces(screen)
            }
            screen.channels.forEachIndexed { i, ch ->
                val enabled = ch.data.isNotEmpty()
                val freq = if (enabled && ch.frequency > 0 && ch.frequency.isFinite()) "   ${number(ch.frequency)} Hz" else ""
                val tint = if (enabled) colors[i] else Color(0xffa3acbc)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(ch.name, color = tint, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("${ch.scale}/格   ${ch.probe}", Modifier.weight(1f).padding(start = 14.dp),
                        color = tint, fontSize = 13.sp)
                    Text(if (enabled) freq.trim() else "已关闭", color = tint, fontSize = 13.sp)
                }
            }
        }
    }) {
        Group {
            KeyValue("采集") {
                TextButton(onClick = { send(Setting(":RUNNing", if (screen.running) "STOP" else "RUN")) }) {
                    Text(if (screen.running) "暂停" else "运行")
                }
            }
            if (!preview) {
                Hairline()
                KeyValue("时基 / 格") { Choice(screen.timebase, timebases) { send(Setting(":HORizontal:SCALe", it)) } }
            }
        }
        if (preview) return@InstrumentLayout
        Group {
            for (ch in screen.channels) {
                if (ch.name == "CH2") Hairline()
                val on = ch.data.isNotEmpty()
                KeyValue(ch.name) {
                    InstrumentSwitch(ch.name, on) { send(Setting(":${ch.name}:DISPlay", if (it) "ON" else "OFF")) }
                }
                if (on) {
                    Hairline()
                    KeyValue("垂直档位 / 格") { Choice(ch.scale, voltageScales) { send(Setting(":${ch.name}:SCALe", it)) } }
                    Hairline()
                    KeyValue("耦合") { Choice(ch.coupling, listOf("AC","DC","GND")) { send(Setting(":${ch.name}:COUPling", it)) } }
                    Hairline()
                    KeyValue("探头倍率") { Choice(ch.probe, listOf("1X","10X","100X","1000X")) { send(Setting(":${ch.name}:PROBe", it)) } }
                }
            }
        }
        Heading("边沿触发")
        Group {
            KeyValue("触发源") { Choice(screen.source, listOf("CH1","CH2")) { send(Setting(":TRIGger:SOURce", it)) } }
            Hairline()
            KeyValue("方向") {
                Choice(if (screen.edge.equals("RISe", true)) "上升沿" else "下降沿", listOf("上升沿","下降沿")) {
                    send(Setting(":TRIGger:EDGe", if (it == "上升沿") "RISe" else "FALL"))
                }
            }
            Hairline()
            KeyValue("触发模式") {
                Choice(triggerModes[screen.sweep] ?: screen.sweep, triggerModes.values.toList()) { selected ->
                    send(Setting(":TRIGger:SWEep", triggerModes.entries.first { it.value == selected }.key))
                }
            }
            Hairline()
            EditValue("触发电平 (V)", quantity(screen.level) ?: 0.0, { if (abs(it) > 1e6) "电平超限" else null }) {
                send(Setting(":TRIGger:EDGe:LEVel", number(it) + "V"))
            }
        }
    }
}

@Composable
private fun EditValue(label: String, actual: Double, error: (Double) -> String?, apply: (Double) -> Unit) {
    var draft by remember(actual, label) { mutableStateOf<String?>(null) }
    val text = draft ?: number(actual)
    val value = text.toDoubleOrNull()?.takeIf { it.isFinite() }
    val issue = if (value == null) "请输入数字" else error(value)
    Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextField(text, { draft = it }, Modifier.weight(1f), singleLine = true,
            label = { Text(label) }, isError = draft != null && issue != null,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
            colors = TextFieldDefaults.textFieldColors(backgroundColor = MaterialTheme.colors.background,
                unfocusedIndicatorColor = Color.Transparent, unfocusedLabelColor = muted))
        if (draft != null) {
            TextButton(enabled = issue == null, onClick = {
                value?.let(apply)
                draft = null
            }) { Text("设置") }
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
