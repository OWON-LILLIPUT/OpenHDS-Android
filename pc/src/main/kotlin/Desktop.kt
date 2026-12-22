package local.openhds.mobile

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.runtime.*
import androidx.compose.ui.window.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

class DesktopWire : Wire {
    private val process = ProcessBuilder("py", "-3.12", "-u", "pc/bridge.py")
        .redirectError(ProcessBuilder.Redirect.INHERIT).start()
    private val input = process.inputStream.bufferedReader()
    private val output = process.outputStream.bufferedWriter()

    override fun exchange(command: String): String {
        output.write(command)
        output.newLine()
        output.flush()
        return input.readLine() ?: error("USB 连接失败，请检查接线及其他程序是否占用仪表")
    }

    override fun close() {
        process.outputStream.close()
        process.destroy()
    }
}

fun main(args: Array<String>) = application {
    val startExpanded = "--scope-detail" in args
    val previewAvailable = "--scope-preview" in args
    val edition = remember { args.firstOrNull { it.startsWith("--acceptance=") }?.substringAfter('=') }
    var preview by remember { mutableStateOf(previewAvailable) }
    var status by remember { mutableStateOf("三合一验收") }
    val title = if (preview) "示波器 · 模拟" else status
    val state = rememberWindowState(size = if (startExpanded) DpSize(840.dp, 420.dp) else DpSize(420.dp, 840.dp),
        position = if (startExpanded) WindowPosition(Alignment.Center) else WindowPosition.PlatformDefault)
    Window(onCloseRequest = ::exitApplication, title = listOfNotNull("OpenHDS Mobile", title, edition).joinToString(" · "),
        state = state) {
        CompositionLocalProvider(LocalScopeWindow provides window) {
            if (preview) ScopePreview(state, startExpanded) { preview = false }
            else MeterPanel(onRead = { status = it }, scopeWindow = { LandscapeWindow(state) },
                returnToPreview = if (previewAvailable) ({ preview = true }) else null,
                startScopeDetail = startExpanded, connect = ::DesktopWire)
        }
    }
}

@Composable
internal fun LandscapeWindow(state: WindowState) {
    DisposableEffect(state) {
        val original = state.size
        val position = state.position
        val portrait = original.width < original.height && state.placement == WindowPlacement.Floating
        if (portrait) {
            state.size = DpSize(original.height, original.width)
            state.position = WindowPosition(Alignment.Center)
        }
        onDispose {
            state.placement = WindowPlacement.Floating
            state.size = if (portrait) original else DpSize(420.dp, 840.dp)
            state.position = if (portrait) position else WindowPosition(Alignment.Center)
        }
    }
}

// An opt-in desktop preview lets a second window run while the first owns USB.
internal data class PreviewSettings(val running: Boolean = true, val timebase: String = "20us",
                                    val trigger: String = "0V", val ch1: String = "1V", val ch2: String = "0.5V",
                                    val showCH1: Boolean = true, val showCH2: Boolean = true) {
    fun apply(setting: Setting): PreviewSettings = when (setting.path) {
        scopeAutoSet.path -> PreviewSettings()
        ":TRIGger:EDGe:LEVel" -> copy(trigger = setting.value)
        ":RUNNing" -> copy(running = setting.value == "RUN")
        ":HORizontal:SCALe" -> copy(timebase = setting.value)
        ":CH1:DISPlay" -> copy(showCH1 = setting.value == "ON")
        ":CH2:DISPlay" -> copy(showCH2 = setting.value == "ON")
        ":CH1:SCALe" -> copy(ch1 = setting.value)
        ":CH2:SCALe" -> copy(ch2 = setting.value)
        else -> this
    }
}

internal fun previewScreen(phase: Double, settings: PreviewSettings = PreviewSettings()): Screen {
    val secondsPerColumn = requireNotNull(quantity(settings.timebase)) / codesPerDivision
    val ch1Gain = codesPerDivision / requireNotNull(quantity(settings.ch1))
    val ch2Gain = codesPerDivision / requireNotNull(quantity(settings.ch2))
    fun code(value: Double) = value.roundToInt().coerceIn(-128, 127).toByte()
    val sine = ByteArray(scopeColumns) { column ->
        val angle = column * secondsPerColumn * 12500 * 2 * PI + phase
        code(30 + 1.44 * sin(angle) * ch1Gain)
    }
    val square = ByteArray(scopeColumns * 2)
    for (column in 0 until scopeColumns) {
        val halfCycle = column * secondsPerColumn * 6250 * 2 + phase / (2 * PI)
        val halfIndex = floor(halfCycle).toLong()
        val edge = floor(halfCycle + secondsPerColumn * 6250 * 2).toLong() != halfIndex
        val level = if (halfIndex % 2 == 0L) .48 else -.48
        square[2 * column] = code(-36 + (if (edge) .48 else level) * ch2Gain)
        square[2 * column + 1] = code(-36 + (if (edge) -.48 else level) * ch2Gain)
    }
    return Screen(settings.timebase, scopeValue(1 / secondsPerColumn, "Sa/s"), settings.running,
        "CH1", "RISe", "AUTo", settings.trigger, listOf(
            Trace("CH1", settings.ch1, "DC", "1X", 12500.0, if (settings.showCH1) sine else byteArrayOf(), 30),
            Trace("CH2", settings.ch2, "DC", "1X", 6250.0, if (settings.showCH2) square else byteArrayOf(), -36)),
        horizontalOffset = 0, triggerCoupling = "DC")
}

@Composable
private fun ScopePreview(state: WindowState, startExpanded: Boolean, connect: () -> Unit) {
    var phase by remember { mutableDoubleStateOf(0.0) }
    var settings by remember { mutableStateOf(PreviewSettings()) }
    var expanded by remember { mutableStateOf(startExpanded) }
    val screen = remember(phase, settings) { previewScreen(phase, settings) }
    val change: (Setting) -> Unit = { settings = settings.apply(it) }
    LaunchedEffect(settings.running) {
        while (settings.running) {
            kotlinx.coroutines.delay(80)
            phase += .06
        }
    }
    InstrumentTheme {
        Surface(color = MaterialTheme.colors.background, contentColor = ink) {
            if (expanded) {
                LandscapeWindow(state)
                ScopeDetail(screen, false, {
                    expanded = false
                }, send = change)
            } else Column(Modifier.fillMaxSize().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("示波器 · 模拟波形", Modifier.weight(1f))
                    TextButton(onClick = connect) { Text("连接 USB") }
                }
                ScopeView(screen, change, preview = true) { expanded = true }
            }
        }
    }
}
