package local.openhds.mobile

import org.junit.Assert.*
import org.junit.Test

class ScopeMeasurementsTest {
    private val trace = Trace("CH1", "500mV", "DC", "10X", 1000.0, ByteArray(600), 0)
    private val frame = Screen("200us", "1.25MSa/s", true, "CH1", "RISe", "AUTo", "0V",
        listOf(trace, trace.copy(name = "CH2", scale = "1mA")))
    private val header = ScopeHeader(frame, listOf(true, true))
    private val peak = ScopePin(0, ScopeMetric.PEAK)
    private val second = ScopePin(1, ScopeMetric.PEAK)

    @Test fun reorderingMovesOnlyTheRequestedPinAndKeepsItsReading() {
        val state = ScopeMeasurements()
        val rms1 = ScopePin(0, ScopeMetric.RMS)
        val rms2 = ScopePin(1, ScopeMetric.RMS)
        state.pins = listOf(peak, second, rms1, rms2)
        state.accept(frame, null, state.pins, mapOf(peak to "3.2", second to "0.002"))
        assertTrue(state.move(second, 1))
        assertEquals(listOf(rms2, second), state.pinsFor(1))
        assertEquals(listOf(peak, rms1), state.pinsFor(0))
        assertEquals("2 mA", state.reading(frame, second))
        assertEquals("3.2 V", state.reading(frame, peak))
        assertFalse(state.move(second, -1))
        assertFalse(state.move(second, 2))
        assertTrue(state.move(second, 0))
        assertEquals(listOf(second, rms2), state.pinsFor(1))
        assertEquals(listOf(peak, rms1), state.pinsFor(0))
    }

    @Test fun trayFollowsTheUnderlinedChannelEvenAfterFallbackOrLateReplies() {
        val state = ScopeMeasurements()
        val view = ScopeInspection()
        val first = state.pins
        state.selectChannel(view.channel(frame))
        state.channel = 1
        assertEquals(first, state.requests(header))
        view.selected = 1
        state.selectChannel(view.channel(frame))
        assertTrue(state.requests(header).isEmpty())
        state.toggle(second)
        state.accept(frame, frame, first, mapOf(peak to "3.2"))
        assertEquals("读取中", state.reading(frame, second))
        assertEquals(listOf(second), state.requests(header))
        val off = trace.copy(data = byteArrayOf())
        state.selectChannel(view.channel(frame.copy(channels = listOf(trace, off))))
        assertEquals(0, state.channel)
        assertEquals(first.toSet(), state.requests(header).toSet())
        state.selectChannel(view.channel(frame.copy(channels = listOf(off, off))))
        assertTrue(state.requests(header).isEmpty())
        state.selectChannel(view.channel(frame))
        assertEquals(listOf(second), state.requests(header))
    }

    @Test fun instrumentUnitsLimitsAndAmbiguousZeros() {
        assertEquals("3.2 V", ScopeMetric.PEAK.format("3.2000e+00", trace))
        assertEquals("<-40 mV", ScopeMetric.MIN.format("<-4.0000e-02", trace))
        assertEquals(">1 mA", ScopeMetric.MAX.format(">1e-3", frame.channels.last()))
        assertEquals("2.14 µs", ScopeMetric.RISE.format("2.1400e-06", trace))
        assertEquals("—", ScopeMetric.PERIOD.format("0.0000e+00", trace))
        assertEquals("—", ScopeMetric.MIN.format("0", trace))
        assertEquals("—", ScopeMetric.PEAK.format("0.0000e+00", trace))
        assertEquals("—", ScopeMetric.PEAK.format("-0.1", trace))
        assertEquals("200 mV", ScopeMetric.RMS.format("0.2", trace))
        for (raw in listOf("NaN", "Infinity", "?", "ERR", "1e500")) {
            assertEquals("不支持", ScopeMetric.RMS.format(raw, trace))
        }
    }

    @Test fun channelSelectionAndPollingRemainIndependent() {
        val state = ScopeMeasurements()
        state.toggle(second)
        state.toggle(peak)
        assertTrue(second in state.pins && peak !in state.pins)
        state.collapsed = true
        assertTrue(state.requests(header).isEmpty())
        state.open = true
        state.channel = 1
        state.toggle(ScopePin(1, ScopeMetric.RMS))
        assertTrue(state.collapsed)
        assertTrue(state.requests(header).all { it.channel == 1 })
        assertTrue(state.requests(header.copy(enabled = listOf(true, false))).isEmpty())
        assertEquals("已关闭", state.reading(frame.copy(channels = listOf(trace, trace.copy(data = byteArrayOf()))), second))
        state.toggle(peak)
        assertFalse(state.collapsed)
        state.inspecting = true
        assertTrue(state.requests(header).isEmpty())
    }

    @Test fun equalRepliesStillRotateAndSetupChangesInvalidateOldReadings() {
        val state = ScopeMeasurements()
        val rms = ScopePin(0, ScopeMetric.RMS)
        state.pins = listOf(peak, rms)
        repeat(8) { index ->
            val requests = state.requests(header)
            assertEquals(state.pins[index % 2], requests.first())
            state.accept(frame, frame, requests, mapOf(requests.first() to "0.002"))
        }
        assertEquals("2 mV", state.reading(frame, peak))
        assertEquals("2 mV", state.reading(frame, rms))
        state.accept(frame, frame.copy(timebase = "1ms"), state.pins, mapOf(peak to "3"))
        assertEquals("读取中", state.reading(frame, rms))
        assertEquals("3 V", state.reading(frame, peak))
        state.accept(frame, frame, state.pins, null)
        assertEquals("读取失败", state.reading(frame, peak))
        assertTrue(state.requests(header).isEmpty())
        state.reconnect()
        assertEquals("读取中", state.reading(frame, peak))
    }

    @Test fun readOnlyQueueStopsForControlInput() {
        var commands = 0
        val wire = object : Wire {
            override fun close() = Unit
            override fun exchange(command: String): String {
                assertEquals(":MEASurement:CH2:PKPK?", command)
                commands++
                return "0.01"
            }
        }
        assertEquals(mapOf(second to "0.01"), wire.readScopeMetrics(listOf(second, peak)) { commands > 0 })
        val state = ScopeMeasurements()
        state.open = true
        assertEquals(12, state.requests(header).size)
    }

    @Test fun stoppedChannelsDoNotShareTheHeaderCounter() {
        val state = ScopeMeasurements()
        val stopped = frame.copy(running = false)
        assertEquals("—", state.headerFrequency(stopped, 1))
        val keys = listOf(ScopePin(0, ScopeMetric.FREQUENCY), ScopePin(1, ScopeMetric.FREQUENCY))
        state.accept(stopped, frame, keys, mapOf(keys[0] to "1e3", keys[1] to "2e3"))
        assertEquals("1 kHz", state.headerFrequency(stopped, 0))
        assertEquals("2 kHz", state.headerFrequency(stopped, 1))
    }

    private fun signal(timebase: String, hz: Double) = frame.copy(timebase = timebase,
        channels = listOf(trace.copy(frequency = hz, data = ByteArray(600) { if (it in 112..361) 42 else -39 }),
            trace.copy(name = "CH2", frequency = 0.0)))

    @Test fun waveformUsesTheCounterFromTheFinalVerifiedHeader() {
        val start = ScopeHeader(frame.copy(timebase = "500us", rate = "500KSa/s", channels = listOf(
            trace.copy(frequency = 400.0, data = byteArrayOf()), trace.copy(name = "CH2", data = byteArrayOf()))),
            listOf(true, false))
        val wire = object : Wire {
            override fun close() = Unit
            override fun exchange(command: String): String {
                assertEquals(":RUNNing?", command)
                return "RUN"
            }
            override fun wavePacket(name: String) = when (name) {
                "CH1" -> ByteArray(600)
                "HEAD" -> """
                    {"TIMEBASE":{"SCALE":"500us"}, "SAMPLE":{"SAMPLERATE":"500KSa/s"},
                     "Trig":{"Items":{"Channel":"CH1","Edge":"RISe","Sweep":"AUTo","Level":"0V"}},
                     "CHANNEL":[
                       {"DISPLAY":"ON","SCALE":"500mV","COUPLING":"DC","PROBE":"10X","OFFSET":0,"FREQUENCE":1000},
                       {"DISPLAY":"OFF","SCALE":"500mV","COUPLING":"DC","PROBE":"10X","OFFSET":0,"FREQUENCE":0}]}
                """.trimIndent().toByteArray()
                else -> error(name)
            }
        }
        val captured = requireNotNull(wire.readWaveform(start) { false })
        assertEquals(1000.0, captured.channels[0].frequency, 0.0)
        assertNull(wire.readWaveform(start.copy(settings = start.settings.copy(timebase = "200us"))) { false })
    }

    @Test fun shortWindowKeepsALabelledReferenceWithoutFillingLiveMeasurements() {
        val state = ScopeMeasurements()
        val wide = signal("200us", 1000.0)
        val narrow = signal("100us", 0.0)
        val pin = ScopePin(0, ScopeMetric.FREQUENCY)
        state.accept(wide, null, emptyList(), emptyMap())
        state.accept(narrow, wide, emptyList(), emptyMap())
        repeat(10) {
            state.accept(narrow, narrow, listOf(pin), mapOf(pin to "0.0000e+00"))
            assertTrue(state.showingPrevious(0))
            assertEquals("1 kHz", state.headerFrequency(narrow, 0))
            assertEquals("—", state.reading(narrow, pin))
        }
        state.accept(wide, narrow, emptyList(), emptyMap())
        assertFalse(state.showingPrevious(0))
        assertEquals("1 kHz", state.headerFrequency(wide, 0))
    }

    @Test fun continuousZoomCanCrossAPlateauAndReturnToOneFallingEdge() {
        val state = ScopeMeasurements()
        val wide = signal("200us", 1000.0)
        val narrow = signal("100us", 0.0)
        val edge = narrow.copy(timebase = "50us", horizontalOffset = 182,
            channels = listOf(trace.copy(frequency = 0.0, data = ByteArray(600) { if (it < 430) 43 else -39 })))
        val plateau = edge.copy(timebase = "5.0us",
            channels = listOf(trace.copy(frequency = 0.0, data = ByteArray(600) { (42 + it % 3).toByte() })))
        state.accept(wide, null, emptyList(), emptyMap())
        state.accept(narrow, wide, emptyList(), emptyMap())
        state.accept(plateau, narrow, emptyList(), emptyMap())
        repeat(6) { state.accept(plateau, plateau, emptyList(), emptyMap()) }
        assertFalse(state.showingPrevious(0))
        assertEquals("未测得", state.headerFrequency(plateau, 0))
        state.clearReplies()
        state.accept(edge, plateau, emptyList(), emptyMap())
        assertTrue(state.showingPrevious(0))
        assertEquals("1 kHz", state.headerFrequency(edge, 0))
        state.reconnect()
        state.accept(edge, null, emptyList(), emptyMap())
        assertEquals("周期不足", state.headerFrequency(edge, 0))
        assertFalse(state.showingPrevious(0))
    }

    @Test fun referencesAreTrackedPerEnabledChannelEvenWhenNotSelected() {
        val state = ScopeMeasurements()
        val ch1 = signal("200us", 1000.0).channels.first()
        val ch2 = ch1.copy(name = "CH2", frequency = 2000.0)
        val wide = frame.copy(channels = listOf(ch1, ch2))
        val edge = wide.copy(timebase = "50us", channels = wide.channels.map {
            it.copy(frequency = 0.0, data = ByteArray(300) { i -> if (i < 215) 43 else -39 })
        })
        state.accept(wide, null, emptyList(), emptyMap())
        state.selectChannel(1)
        state.accept(edge, wide, emptyList(), emptyMap())
        assertEquals("2 kHz", state.headerFrequency(edge, 1))
        state.selectChannel(0)
        assertEquals("1 kHz", state.headerFrequency(edge, 0))
        val off = edge.copy(channels = listOf(ch1.copy(data = byteArrayOf()), edge.channels[1]))
        state.accept(off, edge, emptyList(), emptyMap())
        state.accept(edge, off, emptyList(), emptyMap())
        assertFalse(state.showingPrevious(0))
        assertEquals("周期不足", state.headerFrequency(edge, 0))
        assertEquals("2 kHz", state.headerFrequency(edge, 1))
    }

    @Test fun aTimebaseSpikeNeedsConfirmationButOrdinarySignalChangesPassThrough() {
        val state = ScopeMeasurements()
        val initial = signal("200us", 1000.0)
        val spike = signal("500us", 400.0)
        val back = signal("500us", 1000.0)
        state.accept(initial, null, emptyList(), emptyMap())
        state.accept(spike, initial, emptyList(), emptyMap())
        assertEquals("1 kHz", state.headerFrequency(spike, 0))
        assertTrue(state.showingPrevious(0))
        state.accept(back, spike, emptyList(), emptyMap())
        assertFalse(state.showingPrevious(0))
        val next = signal("200us", 2000.0)
        state.accept(next, back, emptyList(), emptyMap())
        state.accept(next, next, emptyList(), emptyMap())
        assertEquals("2 kHz", state.headerFrequency(next, 0))
        assertFalse(state.showingPrevious(0))
        state.accept(initial, next, emptyList(), emptyMap())
        assertEquals("1 kHz", state.headerFrequency(initial, 0))
    }

    @Test fun noReferenceForColdStartFlatInputOrDifferentChannelOrSession() {
        val state = ScopeMeasurements()
        val signal = signal("100us", 0.0)
        val wide = signal("200us", 1000.0)
        state.accept(signal, null, emptyList(), emptyMap())
        assertEquals("未测得", state.headerFrequency(signal, 0))
        fun zoom() {
            state.accept(wide, null, emptyList(), emptyMap())
            state.accept(signal, wide, emptyList(), emptyMap())
            assertTrue(state.showingPrevious(0))
        }
        zoom()
        val flat = signal.copy(channels = listOf(trace.copy(frequency = 0.0)))
        state.accept(flat, signal, emptyList(), emptyMap())
        assertEquals("未测得", state.headerFrequency(flat, 0))
        zoom()
        state.selectChannel(1)
        assertEquals("未测得", state.headerFrequency(signal, 1))
        assertFalse(state.showingPrevious(1))
        state.selectChannel(0)
        assertTrue(state.showingPrevious(0))
        assertEquals("1 kHz", state.headerFrequency(signal, 0))
        zoom()
        state.reconnect()
        assertFalse(state.showingPrevious(0))
        zoom()
        state.accept(signal.copy(running = false), signal, emptyList(), emptyMap())
        assertFalse(state.showingPrevious(0))
    }
}
