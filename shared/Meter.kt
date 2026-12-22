package local.openhds.mobile

import java.io.Closeable

interface Wire : Closeable {
    fun exchange(command: String): String

    fun wavePacket(name: String): ByteArray =
        java.util.Base64.getDecoder().decode(exchange(":DATa:WAVe:SCReen:$name?"))
}

enum class Function(val title: String, val argument: String) {
    DCV("直流电压", ":VOLTage DC"), ACV("交流电压", ":VOLTage AC"),
    OHM("电阻", " RESistance"), CAP("电容", " CAPacitance"),
    CONT("通断", " CONTinuity"), DIODE("二极管", " DIODe"),
    DCA("直流电流", ":CURRent DC"), ACA("交流电流", ":CURRent AC");

    val current get() = this == DCA || this == ACA
    val voltage get() = this == DCV || this == ACV
}

data class Reading(
    val function: Function? = null, val value: String = "—", val unit: String = "",
    val range: String = "", val auto: Boolean = false, val hold: Boolean = false,
    val rel: Boolean = false, val input: String = "", val sequence: Long? = null
) {
    val adjustable get() = function == Function.OHM || input == "V"
    val relativeAllowed get() = !hold && function != Function.ACA && function != Function.ACV
    fun sameControls(other: Reading) = function == other.function && input == other.input &&
        hold == other.hold && rel == other.rel && auto == other.auto && (auto || range == other.range)
}

fun parseReading(reply: String): Reading {
    val line = reply.lineSequence().first()
    if (line.startsWith("# dmm off mode=")) return Reading()
    require(line.startsWith("# dmm ")) { "未收到 OpenHDS 万用表数据" }
    val fields = Regex("""(\w+)=(\S+)""").findAll(line).associate { it.groupValues[1] to it.groupValues[2] }
    fun flag(key: String) = when (fields[key]) {
        "1" -> true
        "0" -> false
        else -> error("仪表状态不完整，请重连")
    }
    fun label(key: String) = fields.getValue(key).replace("ohm", "Ω").replace("u", "µ").removeSuffix("-")
    val code = fields.getValue("fn")
    val fn = Function.valueOf(code.replace("m", "").replace("u", ""))
    val range = label("range")
    val input = when {
        fn.voltage -> if ("m" in code || range.endsWith("mV")) "mV" else "V"
        fn.current -> if ("m" in code || range.endsWith("mA")) "mA" else "A"
        else -> ""
    }
    val overload = flag("ol")
    return Reading(fn, if (overload) "OL" else fields.getValue("val").ifBlank { "—" },
        if (overload) "" else label("unit"), range, flag("auto"), flag("hold"), flag("rel"), input,
        fields["seq"]?.toLongOrNull())
}

data class MeterSample(val raw: Reading, val display: Reading, val nearZero: Boolean = false,
                       val stable: Boolean = false)

class ReadingFilter {
    private val window = ArrayDeque<Int>()
    private var last: MeterSample? = null
    private var shown = 0

    fun accept(raw: Reading): MeterSample {
        val previous = last?.raw
        // Stock firmware keeps streaming live values even while its display is held.
        if (raw.hold) {
            window.clear()
            val snapshot = last
            if (snapshot == null || snapshot.raw.function != raw.function || snapshot.raw.input != raw.input) {
                return MeterSample(raw, raw).also { last = it }
            }
            if (snapshot.raw.hold) return snapshot
            return snapshot.copy(raw = snapshot.raw.copy(hold = true),
                display = snapshot.display.copy(hold = true), stable = false).also { last = it }
        }
        val decimal = raw.value.toBigDecimalOrNull()
        if (decimal == null || raw.function == null) {
            window.clear()
            return MeterSample(raw, raw).also { last = it }
        }
        val counts = decimal.unscaledValue().toString().toIntOrNull()
        if (counts == null || counts !in -999999..999999 || decimal.scale() !in 0..9) {
            window.clear()
            return MeterSample(raw, raw).also { last = it }
        }
        if (previous == null || !raw.sameControls(previous) || previous.unit != raw.unit ||
            previous.range != raw.range || previous.value.toBigDecimalOrNull()?.scale() != decimal.scale()) {
            window.clear()
        } else if (raw.sequence != null && previous.sequence == raw.sequence && previous.value == raw.value) {
            return requireNotNull(last)
        }
        if (window.size == 5) window.removeFirst()
        window.addLast(counts)
        val recent = window.takeLast(3)
        val median = if (recent.size == 3) recent.sorted()[1] else counts
        // Only this DC range has a measured idle band. Keep other ranges and REL out of it.
        val nearZero = raw.function == Function.DCV && raw.range == "2V" && raw.unit == "V" &&
            !raw.rel && decimal.scale() == 4 && counts in -12..12
        val stable = !nearZero && window.size == 5 && window.max() - window.min() <= 2
        shown = when {
            nearZero -> 0
            window.size == 1 || last?.nearZero == true -> counts
            kotlin.math.abs(counts - shown) > 8 -> counts
            recent.size == 3 && recent.all { it == counts } -> counts
            kotlin.math.abs(median - shown) > 2 && kotlin.math.abs(median - counts) <= 2 -> median
            else -> shown
        }
        val digits = java.math.BigDecimal.valueOf(kotlin.math.abs(shown.toLong()), decimal.scale())
            .toPlainString().padStart(raw.value.removePrefix("-").length, '0')
        val value = if (shown < 0) "-$digits" else digits
        return MeterSample(raw, raw.copy(value = value), nearZero, stable).also { last = it }
    }
}

class Action(val title: String, val command: String, val targetRange: String? = null,
             val matches: (Reading) -> Boolean)

fun Reading.manualRanges(): List<String> {
    if (auto || !adjustable || hold || rel) return emptyList()
    return when (function) {
        Function.DCV -> listOf("2V", "20V", "200V", "1000V")
        Function.ACV -> listOf("2V", "20V", "200V", "750V")
        Function.OHM -> listOf("200Ω", "2kΩ", "20kΩ", "200kΩ", "2MΩ", "20MΩ", "100MΩ")
        else -> emptyList()
    }
}

fun Reading.inputAction(): Action? {
    val target = when {
        function?.voltage == true -> if (input == "V") "mV" else "V"
        function?.current == true -> if (input == "A") "mA" else "A"
        else -> return null
    }
    return Action("切到 $target", ":DMM:RANGe ${target.uppercase()}") {
        it.function == function && it.input == target
    }
}

fun Reading.actions(): List<Action> = buildList {
    if (function == null) return@buildList
    fun switch(on: Boolean) = if (on) "OFF" else "ON"
    add(Action(if (hold) "继续测量" else "保持 HOLD", ":DMM:HOLD ${switch(hold)}") {
        it.function == function && it.hold != hold
    })
    if (hold) return@buildList
    if (relativeAllowed) add(Action(if (rel) "关闭 REL" else "相对 REL", ":DMM:REL ${switch(rel)}") {
        it.function == function && it.rel != rel
    })
    if (adjustable && !rel) {
        for (target in manualRanges()) {
            add(Action(target, ":DMM:RANGe ON", target) {
                it.function == function && it.input == input && !it.auto && it.range == target
            })
        }
        if (auto) {
            add(Action("手动换挡", ":DMM:RANGe ON") {
                it.function == function && it.input == input && !it.auto
            })
        } else {
            add(Action("自动换挡", ":DMM:AUTo ON") { it.function == function && it.auto })
        }
    }
    inputAction()?.let { add(it) }
    for (target in Function.entries) {
        if (target != function) add(Action(target.title, ":DMM:CONFigure${target.argument}") { it.function == target })
    }
}

class Meter(private val wire: Wire) {
    fun identify(): String {
        val identity = wire.exchange("*IDN?").trim().split(',')
        require(identity.getOrNull(0) == "OWON" && identity.getOrNull(1) == "HDS272S") { "请连接 OWON HDS272S" }
        return identity[1]
    }

    fun read(): Reading = parseReading(wire.exchange(":DECode? M"))

    fun execute(before: Reading, action: Action): Reading {
        var fresh = read()
        if (!before.sameControls(fresh) || fresh.actions().none {
                it.command == action.command && it.targetRange == action.targetRange
            }) return fresh
        if (action.targetRange != null) {
            // RANGE advances one position. Stop on a repeated range or an external mode change.
            val visited = mutableSetOf<String>()
            while (!action.matches(fresh) && fresh.function == before.function && fresh.input == before.input &&
                action.targetRange in fresh.manualRanges() && visited.add(fresh.range)) {
                wire.exchange(action.command)
                val previous = fresh
                for (attempt in 1..5) {
                    Thread.sleep(220)
                    fresh = read()
                    if (!previous.sameControls(fresh)) break
                }
                if (fresh.auto) break
            }
            return fresh
        }
        wire.exchange(action.command)
        Thread.sleep(if (action.command.startsWith(":DMM:HOLD")) 220 else 1050)
        return read()
    }
}
