package local.openhds.mobile

import org.json.JSONObject
import java.util.Base64
import kotlin.math.abs

enum class Page(val label: String) { DMM("万用表"), OSC("示波器"), AG("信号发生器") }

data class Trace(val name: String, val scale: String, val coupling: String, val probe: String,
                 val frequency: Double, val data: ByteArray, val offset: Int? = null)
data class Screen(val timebase: String, val rate: String, val running: Boolean,
                  val source: String, val edge: String, val sweep: String, val level: String,
                  val channels: List<Trace>, val horizontalOffset: Int? = null,
                  val runStatus: String = "", val depth: String = "", val triggerCoupling: String = "")

private fun Wire.wavePacket(name: String): ByteArray =
    Base64.getDecoder().decode(exchange(":DATa:WAVe:SCReen:$name?"))

internal data class ScopeHeader(val settings: Screen, val enabled: List<Boolean>)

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
    return ScopeHeader(settings, inputs.map { it.getString("DISPLAY").equals("ON", true) })
}

internal fun Wire.readWaveform(header: ScopeHeader, interrupted: () -> Boolean): Screen? {
    val channels = header.settings.channels.mapIndexed { i, ch ->
        if (interrupted()) return null
        if (header.enabled[i]) {
            val data = wavePacket(ch.name)
            check(data.size == 300 || data.size == 600) { "波形长度异常" }
            ch.copy(data = data)
        } else ch
    }
    if (interrupted()) return null
    return header.settings.copy(channels = channels, running = exchange(":RUNNing?") == "RUN")
}

fun Wire.screen(): Screen = requireNotNull(readWaveform(scopeHeader()) { false })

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

fun Wire.switchPage(target: Page): Page {
    val before = Page.valueOf(exchange(":MODe?"))
    if (before == target) return before
    exchange(":MODe ${target.name}")
    Thread.sleep(if (before == Page.AG) 1200 else 550)
    return Page.valueOf(exchange(":MODe?"))
}

fun Wire.applySetting(setting: Setting): String? {
    val (path, value, expected) = setting
    if (expected != null && generator() != expected) return "发生器状态已变化，请重新确认"
    if (expected == null && path != ":CHANnel" && exchange(":MODe?") != "OSC")
        return "仪器已离开示波器模式"
    exchange("$path $value")
    Thread.sleep(180)
    val actual = exchange("$path?")
    val wanted = quantity(value)
    val got = quantity(actual)
    val match = actual.equals(value, true) || (wanted != null && got != null &&
        abs(got - wanted) <= maxOf(1e-13, abs(wanted) * 1e-6))
    return if (match) null else "仪器调整了设置，请核对当前值"
}
