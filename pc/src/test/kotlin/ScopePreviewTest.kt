package local.openhds.mobile

import org.junit.Assert.*
import org.junit.Test

class ScopePreviewTest {
    private val defaults = PreviewSettings()
    private val preview = ScopeMeasurements(preview = true)
    private val screen = previewScreen(0.0)

    @Test fun previewNeverSchedulesUsbQueriesOrConsumesDeviceReplies() {
        val header = ScopeHeader(screen, listOf(true, true))
        val real = ScopeMeasurements()
        preview.open = true
        for (channel in 0..1) {
            preview.channel = channel
            preview.selectChannel(channel)
            assertTrue(preview.requests(header).isEmpty())
        }
        val pin = ScopePin(0, ScopeMetric.PEAK)
        assertTrue(pin in real.requests(header))
        assertEquals("读取中", real.reading(screen, pin))
        real.accept(screen, null, listOf(pin), mapOf(pin to "9"))
        assertEquals("9 V", real.reading(screen, pin))
        assertEquals("2.88 V", preview.reading(screen, pin))
        assertEquals(defaults, defaults.apply(Setting(":MODe", "DMM")))
    }

    @Test fun pausedFrameAndScaleChangesAreLocal() {
        val paused = defaults.apply(Setting(":RUNNing", "STOP"))
        assertFalse(previewScreen(0.0, paused).running)
        val scaled = paused.apply(Setting(":CH1:SCALe", "2V"))
        val frame = previewScreen(0.0, scaled)
        assertArrayEquals(screen.channels[1].data, frame.channels[1].data)
        assertTrue(frame.channels[0].data.max() < screen.channels[0].data.max())
        val slow = scaled.apply(Setting(":HORizontal:SCALe", "1.0ms"))
        val next = previewScreen(0.0, slow)
        assertEquals("25 kSa/s", next.rate)
        assertTrue(next.channels.all { it.data.max() > it.data.min() })
        assertEquals(defaults, slow.apply(scopeAutoSet))
    }

    @Test fun measurementsMatchSourcesAndDisabledInputs() {
        fun read(i: Int, metric: ScopeMetric) = preview.reading(screen, ScopePin(i, metric))
        assertEquals("80 µs", read(0, ScopeMetric.PERIOD))
        assertEquals("1.018 V", read(0, ScopeMetric.RMS))
        assertEquals("0 V", read(0, ScopeMetric.MEAN))
        assertEquals("6.25 kHz", read(1, ScopeMetric.FREQUENCY))
        assertEquals("960 mV", read(1, ScopeMetric.PEAK))
        assertEquals("480 mV", read(1, ScopeMetric.RMS))
        assertEquals("不支持", read(1, ScopeMetric.RISE))
        val settings = defaults.apply(Setting(":CH1:DISPlay", "OFF"))
            .apply(Setting(":CH2:COUPling", "GND"))
        val frame = previewScreen(.3, settings)
        assertTrue(frame.channels[0].data.isEmpty())
        assertEquals(1, frame.channels[1].data.distinct().size)
        assertEquals("已关闭", preview.reading(frame, ScopePin(0, ScopeMetric.MAX)))
        assertEquals("无信号", preview.reading(frame, ScopePin(1, ScopeMetric.FREQUENCY)))
        assertEquals("0 V", preview.reading(frame, ScopePin(1, ScopeMetric.PEAK)))
    }
}
