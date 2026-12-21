package local.openhds.mobile

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs

data class CaptureResult(
    val captured: String,
    val unit: String,
    val min: String,
    val average: String,
    val max: String,
    val spread: String,
    val locked: Boolean = false
)

// Work in display counts, before smoothing. Each chip sequence contributes at most once.
class MeterCapture {
    private val window = ArrayDeque<Int>()
    private var previous: Reading? = null
    private var lastTime = 0L
    private var since = 0L
    private var good = 0
    private var anchor = 0
    private var minimum = 0
    private var maximum = 0
    private var sum = 0L
    private var count = 0L
    private var result: CaptureResult? = null

    private fun interrupt() {
        window.clear()
        good = 0
        result = result?.copy(locked = true)
    }

    fun accept(sample: MeterSample, now: Long = System.nanoTime() / 1_000_000): CaptureResult? {
        val raw = sample.raw
        val last = previous
        if (last?.function != raw.function) result = null
        if (result?.locked == true) return result
        val decimal = raw.value.toBigDecimalOrNull()
        val counts = decimal?.unscaledValue()?.toString()?.toIntOrNull()
        if (last == null || !raw.sameControls(last) || raw.range != last.range || raw.unit != last.unit ||
            decimal?.scale() != last.value.toBigDecimalOrNull()?.scale() || now - lastTime > 2000) {
            interrupt()
        }
        previous = raw
        if (raw.hold || raw.function == null || decimal == null || counts == null ||
            counts !in -999999..999999 || decimal.scale() !in 0..9) {
            interrupt()
            return result
        }
        if (result?.locked == true || (raw.sequence != null && last?.sequence == raw.sequence)) return result
        lastTime = now
        fun format(value: Long) = BigDecimal.valueOf(value, decimal.scale()).toPlainString()
        val current = result
        if (current == null) {
            if (window.size == 6) window.removeFirst()
            window.addLast(counts)
            if (window.size < 6) return null
            minimum = window.min()
            maximum = window.max()
            if (maximum - minimum > 2 || sample.nearZero ||
                (raw.function.voltage && minimum >= -8 && maximum <= 8)) {
                good = 0
                return null
            }
            if (good == 0) since = now
            good++
            if (good < 4 || now - since < 1300) return null
            anchor = counts
            sum = window.sum().toLong()
            count = window.size.toLong()
        } else {
            if (abs(counts - anchor) > 8) {
                interrupt()
                return result
            }
            minimum = minOf(minimum, counts)
            maximum = maxOf(maximum, counts)
            sum += counts
            count++
        }
        val average = BigDecimal.valueOf(sum, decimal.scale())
            .divide(BigDecimal.valueOf(count), decimal.scale(), RoundingMode.HALF_UP)
        result = CaptureResult(current?.captured ?: format(window.sorted()[2].toLong()), raw.unit,
            format(minimum.toLong()), average.toPlainString(), format(maximum.toLong()),
            format((maximum - minimum).toLong()))
        return result
    }
}
