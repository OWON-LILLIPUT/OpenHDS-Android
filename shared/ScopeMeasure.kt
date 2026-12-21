package local.openhds.mobile

import java.math.MathContext
import kotlin.math.abs
import kotlin.math.roundToInt

// Screen packets contain 300 horizontal columns, 25 columns or ADC codes per division.
// A 600-byte packet carries a min/max pair for each column.
internal const val scopeColumns = 300
internal const val codesPerDivision = 25

internal fun scopeValue(value: Double?, unit: String): String {
    if (value == null || !value.isFinite()) return "—"
    val magnitude = abs(value)
    val (factor, prefix) = when {
        magnitude == 0.0 -> 1.0 to ""
        magnitude < 1e-9 -> 1e-12 to "p"
        magnitude < 1e-6 -> 1e-9 to "n"
        magnitude < .001 -> 1e-6 to "µ"
        magnitude < 1 -> .001 to "m"
        magnitude >= 1e9 -> 1e9 to "G"
        magnitude >= 1e6 -> 1e6 to "M"
        magnitude >= 1e3 -> 1e3 to "k"
        else -> 1.0 to ""
    }
    val digits = (value / factor).toBigDecimal().round(MathContext(4)).stripTrailingZeros().toPlainString()
    return "$digits $prefix$unit"
}

internal val Trace.unit: String get() = if (scale.trim().endsWith("A")) "A" else "V"

internal data class ScopeMeasure(val frame: Screen, val a: Int, val b: Int) {
    fun duration(): Double? = quantity(frame.timebase)?.times(abs(b - a).toDouble() / codesPerDivision)

    fun peakToPeak(channel: Trace): Double? {
        if (channel.data.size != scopeColumns && channel.data.size != 2 * scopeColumns) return null
        val stride = channel.data.size / scopeColumns
        val from = minOf(a, b) * stride
        val end = (maxOf(a, b) + 1) * stride
        var low = 127
        var high = -128
        for (i in from until end) {
            val code = channel.data[i].toInt()
            low = minOf(low, code)
            high = maxOf(high, code)
        }
        return quantity(channel.scale)?.times((high - low).toDouble() / codesPerDivision)
    }
}

internal fun ScopeAxis.columnAt(fraction: Float): Int =
    (((fraction - .5f - shift) / zoom + .5f) * scopeColumns).roundToInt().coerceIn(0, scopeColumns - 1)

internal fun ScopeAxis.fractionAt(column: Int): Float =
    .5f + shift + (column.toFloat() / scopeColumns - .5f) * zoom
