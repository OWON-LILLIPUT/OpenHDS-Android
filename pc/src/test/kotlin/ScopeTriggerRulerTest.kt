package local.openhds.mobile

import org.junit.Assert.assertEquals
import org.junit.Test

class ScopeTriggerRulerTest {
    @Test fun typingAppliesOnlyCompleteVoltagesInTheEntryUnit() {
        val writes = mutableListOf<Double>()
        val motion = TriggerMotion({ writes.lastOrNull() ?: 0.0 }, { writes.add(it) })
        fun input(text: String) = TriggerDisplay(text, "mV").volts()?.let(motion::move)
        for (partial in listOf("", "-", "+", ".", "-.", "2.", "NaN", "1e3", "1000000001")) input(partial)
        assertEquals(emptyList<Double>(), writes)
        for (text in listOf("-2", "-2.", "-2.5", "-2.50", "0", "640")) input(text)
        assertEquals(listOf(-.002, -.0025, 0.0, .64), writes)
    }

    @Test fun newerTriggerTargetsReplacePendingWritesAndRespectSource() {
        val frame = previewScreen(0.0).copy(source = "CH1", level = "0V")
        val queue = ScopeAdjustments()
        val first = ScopeAdjustment.Trigger(ScopeDeviceAxis.CH1, .08)
        queue.add(first)
        assertEquals(first, queue.begin())
        for (i in 2..8) queue.add(first.copy(level = adjustedTrigger(0.0, triggerStep(2.0), i)))
        assertEquals(false, queue.interruptsCapture(true))
        assertEquals(true, queue.interruptsCapture(false))
        queue.complete(frame.copy(level = "80mV"))
        assertEquals(.64, queue.triggerLevel(frame))
        val last = requireNotNull(queue.begin())
        assertEquals(Setting(triggerLevelPath, "0.6404V"), last.setting(frame))
        assertEquals(null, last.setting(frame.copy(source = "CH2")))
        assertEquals(null, last.setting(frame.copy(level = "640mV")))
        queue.complete(frame.copy(level = "640mV"))
        assertEquals(null, queue.begin())
        assertEquals(.64, queue.triggerLevel(frame))
        queue.add(first)
        queue.discardPendingTrigger()
        assertEquals(false, queue.queued)
    }

    @Test fun hardwareArgumentRespectsOffsetAndReadbackUsesNominalVoltage() {
        val screen = previewScreen(0.0)
        fun frame(scale: String, offset: Int) = screen.copy(source = "CH1", level = "80.0mV",
            channels = listOf(screen.channels.first().copy(scale = scale, offset = offset)))
        fun checkTarget(input: Screen, level: Double, argument: String) {
            val change = ScopeAdjustment.Trigger(ScopeDeviceAxis.CH1, level)
            val setting = requireNotNull(change.setting(input))
            assertEquals(Setting(triggerLevelPath, argument), setting)
            assertEquals(true, change.matches(input.copy(level = number(level) + "V"), setting))
            assertEquals(false, change.matches(input, setting))
        }
        val ch1 = frame("2.00 V", 0)
        checkTarget(ch1, .16, "0.1608V")
        checkTarget(ch1, .64, "0.6408V")
        checkTarget(ch1, -.08, "-0.0808V")
        checkTarget(ch1, 0.0, "0V")
        val shifted = frame("200mV", 15)
        checkTarget(shifted, .288, "0.28808V")
        checkTarget(shifted, -.008, "-0.00792V")
        checkTarget(shifted, -.12, "-0.12V")
        checkTarget(shifted, -.128, "-0.12808V")
        checkTarget(frame("10mV", 0), .0004, "0.000404V")
    }

    @Test fun engineeringUnitsAndInput() {
        assertEquals(TriggerDisplay("0.00", "V"), triggerDisplay(0.0))
        assertEquals(TriggerDisplay("288.00", "mV"), triggerDisplay(.288))
        assertEquals(TriggerDisplay("500.00", "mV"), triggerDisplay(.5))
        assertEquals(TriggerDisplay("1.60", "V"), triggerDisplay(1.6))
        assertEquals(TriggerDisplay("-8.00", "mV"), triggerDisplay(-.008))
        assertEquals(TriggerDisplay("1.00", "V"), triggerDisplay(1.0))
        assertEquals(.288, TriggerDisplay("288.00", "mV").volts())
        assertEquals(.00008, triggerDisplay(.00008).volts())
    }

    @Test fun ch2ReadbackAndRepeatedStepsStayShort() {
        val step = triggerStep(requireNotNull(quantity("200mV")))
        var level = triggerReading(0.2880000000000001)
        assertEquals("0.288", number(level))
        repeat(36) { level = adjustedTrigger(level, step, -1) }
        assertEquals("0", number(level))
        repeat(36) { level = adjustedTrigger(level, step, 1) }
        assertEquals("0.288", number(level))
        assertEquals("-0.288", number(adjustedTrigger(0.0, step, -36)))
    }

    @Test fun fineStepsPreserveManualOffset() {
        val step = triggerStep(0.002)
        assertEquals("0.00008", number(adjustedTrigger(0.0, step, 1)))
        assertEquals("0.000081", number(adjustedTrigger(0.000001, step, 1)))
    }
}
