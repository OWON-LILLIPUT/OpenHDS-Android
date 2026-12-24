package local.openhds.mobile

import androidx.compose.runtime.*
import kotlinx.coroutines.CancellationException
import kotlin.math.abs

internal enum class ScopeMetric(val label: String, val command: String, val unit: String? = null) {
    PEAK("峰峰值", "PKPK"),
    RMS("有效值", "RMS"),
    MAX("最大值", "MAX"),
    MIN("最小值", "MIN"),
    MEAN("平均值", "AVERage"),
    AMPLITUDE("幅值", "VAMP"),
    FREQUENCY("频率", "FREQuency", "Hz"),
    PERIOD("周期", "PERiod", "s"),
    RISE("上升时间", "RTime", "s"),
    FALL("下降时间", "FTime", "s"),
    POSITIVE("正脉宽", "PWIDth", "s"),
    NEGATIVE("负脉宽", "NWIDth", "s");

    fun format(reply: String, trace: Trace): String {
        val raw = reply.trim()
        val limit = raw.takeWhile { it == '<' || it == '>' }
        val number = raw.drop(limit.length).trim().toDoubleOrNull()
        if (limit.length > 1 || number == null || !number.isFinite()) return "不支持"
        // HDS272S serializes both an invalid measurement and a real zero as 0.0000e+00.
        if (number == 0.0 && limit.isEmpty()) return "—"
        if (number < 0 && this != MIN && this != MAX && this != MEAN) return "—"
        val suffix = unit ?: trace.unit.takeIf { trace.scale.trim().endsWith(it) } ?: return "单位未知"
        return limit + scopeValue(number, suffix)
    }
}

internal data class ScopePin(val channel: Int, val metric: ScopeMetric) {
    val command get() = ":MEASurement:CH${channel + 1}:${metric.command}?"
}

// A reference belongs only to its own input. Never write it into the live
// measurement replies, the captured samples or the cursor calculations.
private class ScopeFrequency {
    private var confirmed: Double? = null
    private var candidate: Double? = null
    private var settlingFrames = 0
    var reference by mutableStateOf<String?>(null)
        private set

    fun clear() {
        confirmed = null
        candidate = null
        settlingFrames = 0
        reference = null
    }

    fun update(frame: Screen, previous: Screen?, channel: Int, reply: String?) {
        val trace = frame.channels.getOrNull(channel)
        if (!frame.running || trace == null || trace.data.isEmpty()) return clear()
        val before = previous?.channels?.getOrNull(channel)
        if (previous == null || !previous.running || before == null || before.data.isEmpty() ||
            before.probe != trace.probe || before.scale != trace.scale || before.coupling != trace.coupling ||
            previous.source != frame.source || previous.edge != frame.edge || previous.level != frame.level) clear()

        val changed = previous != null && frame.timebase != previous.timebase
        val last = confirmed
        val measured = reply?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }
        val hz = measured ?: trace.frequency.takeIf { it.isFinite() && it > 0 }
        if (last != null && (changed || reference != null || hz == null)) {
            if (changed) {
                candidate = null
                settlingFrames = 0
            }
            // Only gate changes during a timebase transition. A new frequency
            // needs a second consistent observation, never a synthetic average.
            val pending = candidate
            val unsettled = (changed || reference != null) && hz != null &&
                settlingFrames < 3 && abs(hz - last) > last * .02 &&
                (pending == null || abs(hz - pending) > pending * .02)
            val span = (quantity(frame.timebase) ?: 0.0) * scopeColumns / codesPerDivision
            val shortWindow = span > 0 && span * last < 2.0
            if (unsettled || (hz == null && (changed || shortWindow))) {
                // A narrow view can land entirely on a plateau. Hide the reference
                // until an edge returns, but don't erase the confirmed counter.
                if (!trace.hasSignalSpan()) {
                    reference = null
                    candidate = null
                    return
                }
                reference = scopeValue(last, "Hz")
                candidate = hz
                if (hz != null) settlingFrames++
                return
            }
        }
        reference = null
        candidate = null
        settlingFrames = 0
        confirmed = hz
    }
}

private fun Trace.hasSignalSpan() = data.isNotEmpty() && data.max().toInt() - data.min().toInt() >= 8

// A lone transition cannot establish the period. Count only sustained rail
// changes, ignoring narrow noise and columns spanning both levels. Never
// extrapolate a frequency from a pulse width or assume a 50% duty cycle.
private fun Trace.hasSingleEdge(): Boolean {
    if (data.size != scopeColumns && data.size != 2 * scopeColumns) return false
    val low = data.min().toInt()
    val high = data.max().toInt()
    val margin = (high - low) / 4
    if (margin < 2) return false
    val stride = data.size / scopeColumns
    var rail = 0
    var consecutive = 0
    var confirmed = 0
    var edges = 0
    for (i in data.indices step stride) {
        val a = data[i].toInt()
        val b = data[i + stride - 1].toInt()
        val next = when {
            maxOf(a, b) <= low + margin -> -1
            minOf(a, b) >= high - margin -> 1
            else -> 0
        }
        consecutive = if (rail == next) consecutive + 1 else 1
        rail = next
        if (rail == 0 || consecutive < 3 || rail == confirmed) continue
        if (confirmed != 0) {
            edges++
            if (edges > 1) return false
        }
        confirmed = rail
    }
    return edges == 1
}

@Stable
internal class ScopeMeasurements(val preview: Boolean = false, initiallyCollapsed: Boolean = false) {
    var open by mutableStateOf(false)
    // The panel can edit a different channel without changing the underlined scope channel.
    var channel by mutableIntStateOf(0)
    var activeChannel by mutableIntStateOf(0)
        private set
    // Both layouts always keep the handle. Only the tray's expansion controls pinned reads.
    var collapsed by mutableStateOf(initiallyCollapsed)
    var pins by mutableStateOf(listOf(ScopeMetric.PEAK, ScopeMetric.RMS, ScopeMetric.MAX, ScopeMetric.MIN)
        .map { ScopePin(0, it) })
    var inspecting by mutableStateOf(false)
    // The insertion order is the polling queue, even when every value is unchanged.
    private var replies by mutableStateOf(emptyMap<ScopePin, String>(), referentialEqualityPolicy())
    private var unavailable by mutableStateOf(false)
    private val frequencies = List(2) { ScopeFrequency() }
    fun showingPrevious(channel: Int) = frequencies.getOrNull(channel)?.reference != null

    fun selectChannel(index: Int) {
        if (activeChannel == index) return
        activeChannel = index
        if (index >= 0) channel = index
    }

    fun pinsFor(index: Int) = pins.filter { it.channel == index }

    fun toggle(pin: ScopePin) {
        if (pin in pins) pins = pins - pin
        else {
            pins = pins + pin
            if (pin.channel == activeChannel) collapsed = false
        }
    }

    fun move(pin: ScopePin, destination: Int): Boolean {
        val slots = pins.indices.filter { pins[it].channel == pin.channel }
        val origin = slots.indexOfFirst { pins[it] == pin }
        if (origin < 0 || destination !in slots.indices || origin == destination) return false
        pins = pins.toMutableList().apply {
            removeAt(slots[origin])
            add(slots[destination], pin)
        }
        return true
    }

    fun reading(frame: Screen, pin: ScopePin): String {
        val trace = frame.channels.getOrNull(pin.channel) ?: return "不支持"
        if (trace.data.isEmpty()) return "已关闭"
        if (preview) return previewReading(trace, pin.metric)
        if (unavailable) return "读取失败"
        return replies[pin] ?: "读取中"
    }

    fun headerFrequency(frame: Screen, channel: Int): String {
        val trace = frame.channels.getOrNull(channel) ?: return "—"
        frequencies.getOrNull(channel)?.reference?.let { return it }
        val measured = replies[ScopePin(channel, ScopeMetric.FREQUENCY)]
        // Both FREQUENCE fields in a stopped HDS272S screen header can be the same cached counter.
        if (!frame.running && !preview) return measured ?: "—"
        if (measured != null && measured.endsWith("Hz")) return measured
        val hz = trace.frequency.takeIf { it.isFinite() && it > 0 }
            ?: return if (trace.hasSingleEdge()) "周期不足" else "未测得"
        return scopeValue(hz, "Hz")
    }

    fun clearReadings() {
        frequencies.forEach { it.clear() }
        clearReplies()
    }

    fun clearReplies() {
        replies = emptyMap()
    }

    fun reconnect() {
        clearReadings()
        unavailable = false
    }

    // Run on the existing wire owner, between screen capture and its final header check.
    // Query the oldest visible entries first. Never issue a second concurrent USB read.
    fun requests(header: ScopeHeader): List<ScopePin> {
        if (preview || inspecting || unavailable || (!open && collapsed)) return emptyList()
        val visible = if (collapsed) emptyList() else pinsFor(activeChannel)
        val panel = if (open) ScopeMetric.entries.map { ScopePin(channel, it) } else emptyList()
        val order = replies.keys.toList()
        return (visible + panel).distinct().filter {
            header.enabled.getOrNull(it.channel) == true
        }.sortedBy { order.indexOf(it) }
    }

    fun accept(frame: Screen, previous: Screen?, requested: List<ScopePin>, results: Map<ScopePin, String>?) {
        if (results == null) {
            unavailable = true
            clearReadings()
            return
        }
        if (!preview) frequencies.forEachIndexed { index, frequency ->
            frequency.update(frame, previous, index, results[ScopePin(index, ScopeMetric.FREQUENCY)])
        }
        if (requested.isEmpty()) {
            if (replies.isNotEmpty()) replies = emptyMap()
            return
        }
        val keep = previous != null && frame.running == previous.running && frame.sameSetup(previous)
        val next = if (keep) replies.filterKeys { it in requested && it !in results }.toMutableMap()
            else mutableMapOf()
        for ((pin, raw) in results) next[pin] = pin.metric.format(raw, frame.channels[pin.channel])
        replies = next
    }
}

internal fun Wire.readScopeMetrics(pins: List<ScopePin>, interrupted: () -> Boolean): Map<ScopePin, String>? {
    val results = mutableMapOf<ScopePin, String>()
    for (pin in pins) {
        if (interrupted()) break
        try {
            val reply = exchange(pin.command)
            if (reply.isBlank()) return null
            results[pin] = reply
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            // An optional query must not prevent the normal waveform poll from recovering.
            return null
        }
    }
    return results
}
