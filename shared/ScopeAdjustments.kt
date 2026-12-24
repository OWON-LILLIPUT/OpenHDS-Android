package local.openhds.mobile

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign
import java.math.RoundingMode

internal enum class ScopeDeviceAxis(val prefix: String, val visibleCodes: Int, val channel: Int? = null) {
    TIME(":HORizontal", scopeColumns),
    CH1(":CH1", 8 * codesPerDivision, 0),
    CH2(":CH2", 8 * codesPerDivision, 1);

    val offsetPath get() = "$prefix:OFFSet"
    val scalePath get() = "$prefix:SCALe"

    fun position(frame: Screen): Int? =
        if (channel == null) frame.horizontalOffset else frame.channels.getOrNull(channel)?.offset

    fun scale(frame: Screen): String? =
        if (channel == null) frame.timebase else frame.channels.getOrNull(channel)?.scale
}

internal fun channelAxis(index: Int): ScopeDeviceAxis? = when (index) {
    0 -> ScopeDeviceAxis.CH1
    1 -> ScopeDeviceAxis.CH2
    else -> null
}

// OFFSET can be new while the packet still contains the previous acquisition.
// Compare the central part of the amplitude distribution, independent of phase.
internal fun Trace.followsOffset(previous: Trace): Boolean {
    val shift = (offset ?: return true) - (previous.offset ?: return true)
    if (scale != previous.scale || probe != previous.probe || coupling != previous.coupling ||
        data.isEmpty() || previous.data.isEmpty()) return true
    val before = previous.data.sortedArray()
    val after = data.sortedArray()
    val errors = (1..7).map { part ->
        val expected = (before[before.size * part / 8] + shift).coerceIn(-116, 116)
        abs(after[after.size * part / 8] - expected)
    }
    return errors.sorted()[3] <= 2
}

internal fun Trace.scaleChoices(): List<String> {
    val ratio = probe.removeSuffix("X").toDoubleOrNull()
    if (unit == "V" && ratio != null && ratio > 0)
        return voltageScales.take(10).map { number(requireNotNull(quantity(it)) * ratio) + "V" }
    return (voltageScales.map { it.removeSuffix("V") + unit } + scale)
        .distinctBy(::quantity).sortedBy { quantity(it) }
}

internal sealed interface ScopeAdjustment {
    val axis: ScopeDeviceAxis
    fun setting(frame: Screen): Setting?
    fun matches(frame: Screen, setting: Setting): Boolean

    data class Trigger(override val axis: ScopeDeviceAxis, val level: Double) : ScopeAdjustment {
        override fun setting(frame: Screen): Setting? {
            if (frame.source != axis.name || !level.isFinite()) return null
            val scale = axis.scale(frame)?.let(::quantity)?.takeIf { it > 0 } ?: return null
            val step = triggerStep(scale)
            val ticks = level.toBigDecimal().divide(step, 0, RoundingMode.HALF_UP)
            val target = ticks * step
            if (quantity(frame.level)?.let(::triggerReading) == target.toDouble()) return null

            // HDS272S truncates the offset-inclusive code towards zero. At a boundary
            // the firmware can lose one tick (160 mV -> 80 mV at 2 V/div).
            // Move only the USB argument 1% of a tick into the intended bin.
            val code = ticks + (axis.position(frame) ?: 0).toBigDecimal()
            val argument = if (ticks.signum() == 0 || code.abs() >= (axis.visibleCodes / 2).toBigDecimal())
                target else target + step.movePointLeft(2) * code.signum().toBigDecimal()
            return Setting(triggerLevelPath, argument.stripTrailingZeros().toPlainString() + "V")
        }

        override fun matches(frame: Screen, setting: Setting): Boolean {
            val scale = axis.scale(frame)?.let(::quantity) ?: return false
            val actual = quantity(frame.level) ?: return false
            return frame.source == axis.name && abs(actual - level) <= scale / codesPerDivision * .51
        }
    }

    data class Move(override val axis: ScopeDeviceAxis, val codes: Int, val center: Boolean = false) : ScopeAdjustment {
        fun target(position: Int) = (if (center) 0 else position) + codes

        // The scope may clamp the offset or reject a move beyond its travel.
        fun horizontalLimit(before: Screen, after: Screen): Boolean {
            if (axis != ScopeDeviceAxis.TIME || before.timebase != after.timebase ||
                before.depth != after.depth || before.rate != after.rate ||
                after.runStatus.equals("SCAN", true)) return false
            val start = before.horizontalOffset ?: return false
            val actual = after.horizontalOffset ?: return false
            val requested = target(start)
            return if (requested > start) actual >= start && actual < requested
                else actual <= start && actual > requested
        }

        override fun setting(frame: Screen): Setting? {
            val position = axis.position(frame) ?: return null
            val target = target(position)
            if (target == position) return null
            // The firmware truncates towards zero. Place the argument inside the target code's interval.
            val thousandths = (target * 1000L + target.sign * 100L) / codesPerDivision
            return Setting(axis.offsetPath, number(thousandths / 1000.0))
        }

        override fun matches(frame: Screen, setting: Setting): Boolean =
            axis.position(frame) == (requireNotNull(quantity(setting.value)) * codesPerDivision).roundToInt()
    }

    data class Scale(override val axis: ScopeDeviceAxis, val steps: Int, val selected: String? = null) : ScopeAdjustment {
        fun target(frame: Screen, current: Double): String? {
            val choices = axis.channel?.let { frame.channels[it].scaleChoices() } ?: timebases
            val origin = selected?.let(::quantity) ?: current
            val index = choices.indices.minByOrNull { abs(requireNotNull(quantity(choices[it])) - origin) }
                ?: return null
            return choices[(index + steps).coerceIn(choices.indices)]
        }

        override fun setting(frame: Screen): Setting? {
            val current = axis.scale(frame)?.let(::quantity) ?: return null
            val value = target(frame, current) ?: return null
            return if (quantity(value) == current) null else Setting(axis.scalePath, value)
        }

        override fun matches(frame: Screen, setting: Setting): Boolean {
            val wanted = requireNotNull(quantity(setting.value))
            val received = axis.scale(frame)?.let(::quantity) ?: return false
            return abs(received - wanted) <= abs(wanted) * 1e-6
        }
    }
}

// The USB poller is the only writer. Combine adjacent gestures while a write or frame is in flight.
@Stable
internal class ScopeAdjustments {
    private val verticalLimits = mutableMapOf<ScopeDeviceAxis, Int>()
    private var pending by mutableStateOf<List<ScopeAdjustment>>(emptyList())
    private var applying by mutableStateOf<ScopeAdjustment?>(null)
    var confirmed by mutableStateOf<Screen?>(null)
        private set
    val queued get() = pending.isNotEmpty()
    fun interruptsCapture(triggerFrame: Boolean) =
        if (triggerFrame) pending.any { it !is ScopeAdjustment.Trigger } else queued

    fun discardPendingTrigger() {
        pending = pending.filterNot { it is ScopeAdjustment.Trigger }
    }

    fun add(change: ScopeAdjustment) {
        val last = pending.lastOrNull()
        val combined = when {
            last?.axis != change.axis -> null
            last is ScopeAdjustment.Trigger && change is ScopeAdjustment.Trigger -> change
            last is ScopeAdjustment.Move && change is ScopeAdjustment.Move ->
                if (change.center) change else last.copy(codes = last.codes + change.codes)
            last is ScopeAdjustment.Scale && change is ScopeAdjustment.Scale ->
                if (change.selected != null) change else last.copy(steps = last.steps + change.steps)
            else -> null
        }
        pending = if (combined == null) pending + change else pending.dropLast(1) + combined
    }

    fun begin(): ScopeAdjustment? {
        val next = pending.firstOrNull() ?: return null
        pending = pending.drop(1)
        applying = next
        return next
    }

    fun complete(settings: Screen? = null) {
        confirmed = settings
        applying = null
    }

    fun clear() {
        verticalLimits.clear()
        pending = emptyList()
        confirmed = null
        complete()
    }

    fun awaiting(axis: ScopeDeviceAxis) = pending.any { it.axis == axis }

    fun changingScale(axis: ScopeDeviceAxis, frame: Screen): Boolean {
        fun matches(change: ScopeAdjustment?) = change is ScopeAdjustment.Scale && change.axis == axis
        return matches(applying) || pending.any(::matches) ||
            confirmed?.let { axis.scale(it) != axis.scale(frame) } == true
    }

    fun drag(frame: Screen, axis: ScopeDeviceAxis, codes: Int) {
        val position = projectedPosition(frame, axis)
        val destination = if (axis == ScopeDeviceAxis.TIME) position + codes else {
            // Preserve access to off-grid offsets already set on the instrument.
            // Discard overscroll immediately so reversing never has a dead zone.
            val limit = maxOf(verticalLimits[axis] ?: axis.visibleCodes / 2, abs(position))
            verticalLimits[axis] = limit
            (position + codes).coerceIn(-limit, limit)
        }
        if (destination != position) add(ScopeAdjustment.Move(axis, destination, center = true))
    }

    fun triggerLevel(frame: Screen): Double? {
        val target = pending.filterIsInstance<ScopeAdjustment.Trigger>().lastOrNull()
            ?: applying as? ScopeAdjustment.Trigger
        if (target?.axis?.name == frame.source) return target.level
        return quantity(confirmed?.takeIf { it.source == frame.source }?.level ?: frame.level)
    }

    fun projectedPosition(frame: Screen, axis: ScopeDeviceAxis): Int {
        var position = axis.position(confirmed ?: frame) ?: 0
        for (change in listOfNotNull(applying) + pending) {
            if (change is ScopeAdjustment.Move && change.axis == axis) position = change.target(position)
        }
        return position
    }

    fun displayedAxis(frame: Screen, axis: ScopeDeviceAxis): ScopeAxis {
        // Keep the last full window until samples captured at the new timebase arrive.
        if (axis == ScopeDeviceAxis.TIME && changingScale(axis, frame)) return ScopeAxis()
        val settings = confirmed ?: frame
        if (confirmed == null && applying == null && pending.isEmpty()) return ScopeAxis()
        val actual = axis.position(frame) ?: 0
        val target = projectedPosition(frame, axis)
        val originalScale = axis.scale(frame)?.let(::quantity)
        var scale = axis.scale(settings)?.let(::quantity)
        for (change in listOfNotNull(applying) + pending) {
            if (change.axis == axis && change is ScopeAdjustment.Scale && scale != null) {
                scale = change.target(settings, scale)?.let(::quantity) ?: scale
            }
        }
        val zoom = if (scale != null && scale > 0 && originalScale != null)
            (originalScale / scale).toFloat() else 1f
        return ScopeAxis(zoom, (actual * zoom - target) / axis.visibleCodes)
    }
}
