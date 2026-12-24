package local.openhds.mobile

import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay
import kotlin.math.*

internal data class PreviewInput(val scale: String, val enabled: Boolean = true, val coupling: String = "DC")

// Local settings only. No Wire, command queue, or fallback to a device.
internal data class PreviewSettings(
    val running: Boolean = true, val timebase: String = "20us", val trigger: String = "0V",
    val inputs: List<PreviewInput> = listOf(PreviewInput("1V"), PreviewInput("0.5V"))
) {
    fun apply(setting: Setting): PreviewSettings {
        val value = setting.value
        when (setting.path) {
            scopeAutoSet.path -> return PreviewSettings()
            ":RUNNing" -> return copy(running = value == "RUN")
            ":HORizontal:SCALe" -> return copy(timebase = value)
            ":TRIGger:EDGe:LEVel" -> return copy(trigger = value)
        }
        val updated = inputs.mapIndexed { i, input ->
            when (setting.path) {
                ":CH${i + 1}:SCALe" -> input.copy(scale = value)
                ":CH${i + 1}:DISPlay" -> input.copy(enabled = value == "ON")
                ":CH${i + 1}:COUPling" -> input.copy(coupling = value)
                else -> input
            }
        }
        return copy(inputs = updated)
    }
}

private enum class Signal(val hz: Double, val peak: Double, val offset: Int) {
    SINE(12500.0, 1.44, 30), SQUARE(6250.0, .48, -36);

    fun trace(input: PreviewInput, seconds: Double, phase: Double): Trace {
        val grounded = input.coupling == "GND"
        val gain = if (grounded) 0.0 else peak * codesPerDivision / requireNotNull(quantity(input.scale))
        fun code(level: Double) = (offset + gain * level).roundToInt().coerceIn(-128, 127).toByte()
        val step = seconds * hz
        // Preserve extrema instead of aliasing a slow sweep into a flat line.
        val pairs = this == SQUARE || step >= .125
        val columns = if (input.enabled) scopeColumns else 0
        val data = ByteArray(if (pairs) columns * 2 else columns)
        for (i in 0 until columns) {
            val x = i * step + phase * hz / (2 * PI * SINE.hz)
            val end = x + step
            if (!pairs) {
                data[i] = code(sin(2 * PI * x))
            } else if (this == SQUARE) {
                val edge = floor(2 * x) != floor(2 * end)
                val level = if (floor(2 * x).toLong() % 2 == 0L) 1.0 else -1.0
                data[2 * i] = code(if (edge) 1.0 else level)
                data[2 * i + 1] = code(if (edge) -1.0 else level)
            } else {
                val a = sin(2 * PI * x)
                val b = sin(2 * PI * end)
                data[2 * i] = code(if (ceil(x - .25) + .25 <= end) 1.0 else max(a, b))
                data[2 * i + 1] = code(if (ceil(x - .75) + .75 <= end) -1.0 else min(a, b))
            }
        }
        return Trace("CH${ordinal + 1}", input.scale, input.coupling, "1X",
            if (grounded || !input.enabled) 0.0 else hz, data, offset)
    }
}

internal fun previewScreen(phase: Double, settings: PreviewSettings = PreviewSettings()): Screen {
    val seconds = requireNotNull(quantity(settings.timebase)) / codesPerDivision
    return Screen(settings.timebase, scopeValue(1 / seconds, "Sa/s"), settings.running,
        "CH1", "RISe", "AUTo", settings.trigger,
        Signal.entries.mapIndexed { i, signal -> signal.trace(settings.inputs[i], seconds, phase) },
        horizontalOffset = 0, triggerCoupling = "DC")
}

// Full-cycle source values are independent of display gain, clipping and the visible interval.
internal fun previewReading(trace: Trace, metric: ScopeMetric): String {
    val signal = if (trace.name == "CH1") Signal.SINE else Signal.SQUARE
    if (trace.coupling == "GND") return if (metric.unit == null) "0 V" else "无信号"
    val sine = signal == Signal.SINE
    val value = when (metric) {
        ScopeMetric.PEAK, ScopeMetric.AMPLITUDE -> 2 * signal.peak
        ScopeMetric.MAX -> signal.peak
        ScopeMetric.MIN -> -signal.peak
        ScopeMetric.RMS -> if (sine) signal.peak / sqrt(2.0) else signal.peak
        ScopeMetric.MEAN -> 0.0
        ScopeMetric.FREQUENCY -> signal.hz
        ScopeMetric.PERIOD -> 1 / signal.hz
        ScopeMetric.POSITIVE, ScopeMetric.NEGATIVE -> .5 / signal.hz
        ScopeMetric.RISE, ScopeMetric.FALL -> if (sine) asin(.8) / (PI * signal.hz) else return "不支持"
    }
    return scopeValue(value, metric.unit ?: "V")
}

@Composable
internal fun ScopePreview(
    startExpanded: Boolean = false,
    contentModifier: Modifier = Modifier,
    controlModifier: Modifier = Modifier,
    scopeWindow: @Composable (() -> Unit) -> Unit,
    exitToUsb: () -> Unit
) {
    var phase by remember { mutableDoubleStateOf(0.0) }
    var settings by remember { mutableStateOf(PreviewSettings()) }
    var expanded by remember { mutableStateOf(startExpanded) }
    val measurements = remember { ScopeMeasurements(preview = true, initiallyCollapsed = true) }
    val section = remember { mutableStateOf(ScopeSection.CAPTURE) }
    val screen = remember(phase, settings) { previewScreen(phase, settings) }
    val change: (Setting) -> Unit = { settings = settings.apply(it) }
    LaunchedEffect(settings.running) {
        while (settings.running) {
            delay(80)
            phase = (phase + .06) % (4 * PI)
        }
    }
    InstrumentTheme {
        Surface(color = MaterialTheme.colors.background, contentColor = ink) {
            if (expanded) {
                scopeWindow { if (measurements.open) measurements.open = false else expanded = false }
                ScopeDetail(screen, false, { expanded = false }, controlModifier = controlModifier,
                    measurements = measurements, send = change)
            } else PreviewPanel(screen, contentModifier, exitToUsb, change, measurements, section) { expanded = true }
        }
    }
}

@Composable
internal fun PreviewPanel(screen: Screen, modifier: Modifier, exitToUsb: () -> Unit,
                          change: (Setting) -> Unit,
                          measurements: ScopeMeasurements = remember { ScopeMeasurements(preview = true, initiallyCollapsed = true) },
                          section: MutableState<ScopeSection> = remember { mutableStateOf(ScopeSection.CAPTURE) },
                          expand: () -> Unit) {
    InstrumentFrame(Page.OSC, connected = false, select = {}, modifier = modifier, exitPreview = exitToUsb) {
        ScopeView(screen, change, preview = true, measurements = measurements, section = section, expand = expand)
    }
}
