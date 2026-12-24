package local.openhds.mobile

import org.json.JSONObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlin.math.abs

enum class Page(val label: String) { OSC("示波器"), DMM("万用表"), AG("信号发生器") }

data class Trace(val name: String, val scale: String, val coupling: String, val probe: String,
                 val frequency: Double, val data: ByteArray, val offset: Int? = null)
data class Screen(val timebase: String, val rate: String, val running: Boolean,
                  val source: String, val edge: String, val sweep: String, val level: String,
                  val channels: List<Trace>, val horizontalOffset: Int? = null,
                  val runStatus: String = "", val depth: String = "", val triggerCoupling: String = "")

internal data class ScopeHeader(val settings: Screen, val enabled: List<Boolean>, val slowMove: Int? = null) {
    // In triggered mode the right edge is six divisions past the screen centre.
    // SLOWMOVE >= 0 denotes a rolling display, where partial updates are intentional.
    fun postTriggerMillis(): Long {
        if (slowMove != -1 || settings.runStatus != "TRIG" || enabled.count { it } != 1) return 0
        val seconds = quantity(settings.timebase) ?: return 0
        if (seconds < .1) return 0
        val right = (settings.horizontalOffset ?: return 0) + scopeColumns / 2
        return (right * seconds * 1000 / codesPerDivision).toLong().coerceAtLeast(0)
    }
}

// Frequency and samples change during a capture even when the instrument settings are stable.
internal fun Screen.sameSetup(other: Screen): Boolean =
    timebase == other.timebase && rate == other.rate && horizontalOffset == other.horizontalOffset &&
        source == other.source && edge == other.edge && sweep == other.sweep && level == other.level &&
        triggerCoupling == other.triggerCoupling && depth == other.depth &&
        channels.size == other.channels.size && channels.indices.all { index ->
            val a = channels[index]
            val b = other.channels[index]
            a.scale == b.scale && a.offset == b.offset && a.coupling == b.coupling && a.probe == b.probe &&
                a.data.isEmpty() == b.data.isEmpty()
        }

internal fun Wire.scopeHeader(): ScopeHeader {
    val head = JSONObject(String(wavePacket("HEAD"), Charsets.UTF_8))
    val timebase = head.getJSONObject("TIMEBASE")
    val trigger = head.getJSONObject("Trig").getJSONObject("Items")
    val inputs = (0..1).map { head.getJSONArray("CHANNEL").getJSONObject(it) }
    val channels = inputs.mapIndexed { i, ch ->
        Trace("CH${i + 1}", ch.getString("SCALE"), ch.getString("COUPLING"), ch.getString("PROBE"),
            ch.optDouble("FREQUENCE", 0.0), byteArrayOf(), ch.optString("OFFSET").toIntOrNull())
    }
    val settings = Screen(timebase.getString("SCALE"),
        head.getJSONObject("SAMPLE").getString("SAMPLERATE"), false,
        trigger.getString("Channel"), trigger.getString("Edge"), trigger.getString("Sweep"),
        trigger.getString("Level"), channels, timebase.optString("HOFFSET").toIntOrNull(),
        head.optString("RUNSTATUS"), head.getJSONObject("SAMPLE").optString("DEPMEM"),
        trigger.optString("Coupling"))
    return ScopeHeader(settings, inputs.map { it.getString("DISPLAY").equals("ON", true) },
        head.getJSONObject("SAMPLE").optString("SLOWMOVE").toIntOrNull())
}

internal fun Wire.readWaveform(header: ScopeHeader, readMetrics: () -> Unit = {},
                               interrupted: () -> Boolean): Screen? {
    val slowCapture = header.postTriggerMillis() >= 1000
    var timedOut = false
    val channels = header.settings.channels.mapIndexed { i, ch ->
        if (interrupted()) return null
        if (header.enabled[i]) {
            val started = System.nanoTime()
            val data = wavePacket(ch.name)
            // HDS272S can return a full-length, unfinished envelope at its 1 s
            // wait limit. Never infer completion from signal amplitude or shape.
            timedOut = slowCapture && data.size == 600 && System.nanoTime() - started >= 970_000_000L
            check(data.size == 300 || data.size == 600) { "波形长度异常" }
            ch.copy(data = data)
        } else ch
    }
    if (interrupted()) return null
    if (!timedOut) readMetrics()
    if (interrupted()) return null
    val running = exchange(":RUNNing?")
    check(running.isNotEmpty()) { "采集状态回读异常" }
    if (interrupted()) return null
    val after = scopeHeader()
    if (after.enabled != header.enabled || !header.settings.sameSetup(after.settings) ||
        (after.slowMove == -1) != (header.slowMove == -1)) return null
    if (running == "RUN" && timedOut) return null
    // A new timebase can be visible one header before its counter settles.
    // Use the counter from the final, setup-checked header of this acquisition.
    val captured = channels.mapIndexed { index, trace ->
        trace.copy(frequency = after.settings.channels[index].frequency)
    }
    return header.settings.copy(channels = captured, running = running == "RUN")
}

fun Wire.screen(): Screen {
    repeat(3) { readWaveform(scopeHeader()) { false }?.let { return it } }
    error("示波器设置正在变化")
}

// Front-panel AUTO can interrupt any poll. Resynchronize using reads only.
internal suspend fun Wire.awaitScopeFrame(): Screen? {
    val deadline = System.nanoTime() + 12_000_000_000L
    while (true) {
        try {
            val mode = exchange(":MODe?")
            if (mode == "DMM" || mode == "AG") return null
            check(mode == "OSC") { "等待示波器模式" }
            val header = scopeHeader()
            readWaveform(header) { false }?.let { return it }
            // USB has recovered even if the next slow acquisition is still pending.
            if (header.postTriggerMillis() >= 1000) return null
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            if (System.nanoTime() >= deadline) throw failure
        }
        check(System.nanoTime() < deadline) { "等待稳定波形超时" }
        delay(250)
    }
}

val waves = linkedMapOf("SINe" to "正弦", "SQUare" to "方波", "RAMP" to "斜坡", "PULSe" to "脉冲",
    "AMPalt" to "增幅", "ATTalt" to "衰减", "STairD" to "下阶梯", "STairUD" to "双阶梯",
    "STairUp" to "上阶梯", "BESSelJ" to "贝塞尔 J", "BESSelY" to "贝塞尔 Y", "SINC" to "Sinc")

data class Generator(val shape: String, val enabled: Boolean, val hz: Double, val amplitude: Double,
                     val offset: Double, val load: String, val extra: Double?) {
    val description get() = "${waves[shape] ?: shape} · ${number(hz)} Hz · ${number(amplitude)} Vpp · 偏置 ${number(offset)} V"

    fun validate(key: String, value: Double): String? {
        val resistance = load.toDoubleOrNull()
        val factor = if (resistance != null && resistance > 0) resistance / (resistance + 50) else 1.0
        val maximum = when (shape) {
            "SINe" -> 25e6
            "RAMP" -> 1e6
            else -> 5e6
        }
        val volts = if (key == "AMPLitude") value else amplitude
        val bias = if (key == "OFFSet") value else offset
        return when {
            !value.isFinite() -> "请输入有效数值"
            key == "FREQuency" && value !in 0.1..maximum -> "频率范围 0.1 至 ${number(maximum)} Hz"
            key == "DTYCycle" && (value !in 0.1..99.9 || (hz >= 1e6 && value != 50.0)) ->
                "占空比范围 0.1–99.9%，1 MHz 起限 50%"
            key == "SYMMetry" && value !in 0.0..100.0 -> "对称度范围 0–100%"
            key in listOf("AMPLitude", "OFFSet") &&
                (volts < maxOf(0.01, 0.02 * factor) || volts + 2 * abs(bias) > 5 * factor + 1e-9) ->
                "请检查幅度与偏置，当前负载下峰值上限为 ${number(2.5 * factor)} V"
            else -> null
        }
    }
}

fun number(value: Double) = value.toBigDecimal().stripTrailingZeros().toPlainString()

fun Wire.generator(): Generator {
    val shape = exchange(":FUNCtion?")
    fun param(key: String) = exchange(":FUNCtion:$key?").toDouble()
    val extra = when (shape) {
        "PULSe" -> param("DTYCycle")
        "RAMP" -> param("SYMMetry")
        else -> null
    }
    val hz = param("FREQuency")
    val amplitude = param("AMPLitude")
    val offset = param("OFFSet")
    val load = exchange(":FUNCtion:LOAD?")
    val output = exchange(":CHANnel?")
    require(output in listOf("ON", "OFF")) { "无法确认输出状态" }
    return Generator(shape, output == "ON", hz, amplitude, offset, load, extra)
}

val voltageScales = listOf("0.01V", "0.02V", "0.05V", "0.1V", "0.2V", "0.5V", "1V", "2V",
    "5V", "10V", "20V", "50V", "100V", "200V", "500V", "1000V")
val triggerModes = mapOf("AUTo" to "自动", "NORMal" to "正常", "SINGle" to "单次")

val timebases = listOf("ns", "us", "ms", "s").flatMap { unit ->
    listOf("1.0", "2.0", "5.0", "10", "20", "50", "100", "200", "500").map { it + unit }
}.drop(2) + "1000s"

fun quantity(text: String): Double? {
    val raw = text.trim().replace(" ", "").removeSuffix("Hz").removeSuffix("V").removeSuffix("A").removeSuffix("s")
    val factor = when (raw.lastOrNull()) {
        'p' -> 1e-12
        'n' -> 1e-9
        'u', 'µ', 'μ' -> 1e-6
        'm' -> 1e-3
        'k' -> 1e3
        'M' -> 1e6
        'G' -> 1e9
        else -> return raw.toDoubleOrNull()?.takeIf { it.isFinite() }
    }
    return raw.dropLast(1).toDoubleOrNull()?.times(factor)?.takeIf { it.isFinite() }
}

data class Setting(val path: String, val value: String, val expected: Generator? = null)

// The scope requires a dummy argument for this write-only action.
internal val scopeAutoSet = Setting(":AUToseton", "1")

fun Wire.switchPage(target: Page): Page {
    val before = Page.valueOf(exchange(":MODe?"))
    if (before == target) return before
    exchange(":MODe ${target.name}")
    Thread.sleep(if (before == Page.AG) 1200 else 550)
    return Page.valueOf(exchange(":MODe?"))
}

private val scaleWriteFactor = "0.999".toBigDecimal()

internal fun Wire.writeSetting(setting: Setting) {
    val (path, value) = setting
    val volts = if ((path == ":CH1:SCALe" || path == ":CH2:SCALe") && value.endsWith("V"))
        value.dropLast(1).toBigDecimalOrNull()?.takeIf { it.signum() > 0 } else null
    // Voltage ranges round up. An exact boundary can be rejected (100 V at 10X on HDS272S).
    val argument = volts?.multiply(scaleWriteFactor)?.stripTrailingZeros()?.toPlainString()?.plus("V") ?: value
    exchange("$path $argument")
}

fun Wire.applySetting(setting: Setting): String? {
    val (path, value, expected) = setting
    if (expected != null && generator() != expected) return "发生器状态已变化，请重新确认"
    if (expected == null && path != ":CHANnel" && exchange(":MODe?") != "OSC")
        return "仪器已离开示波器模式"
    writeSetting(setting)
    if (setting == scopeAutoSet) return null
    Thread.sleep(180)
    val actual = exchange("$path?")
    val wanted = quantity(value)
    val got = quantity(actual)
    val match = actual.equals(value, true) || (wanted != null && got != null &&
        abs(got - wanted) <= maxOf(1e-13, abs(wanted) * 1e-6))
    return if (match) null else "仪器未采用所选值，请核对当前值"
}
