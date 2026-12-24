package local.openhds.mobile

import org.junit.Assert.*
import org.junit.Test

class ScopeSettingQueueTest {
    private val queue = ScopeSettingQueue()
    private val frame = previewScreen(0.0)
    private val dc = Setting(":CH1:COUPling", "DC")
    private val ac = dc.copy(value = "AC")
    private val off = Setting(":CH2:DISPlay", "OFF")
    private val stop = Setting(":RUNNing", "STOP")

    @Test fun slowRepliesNeverOverwriteLaterTapsOrSamples() {
        val taps = listOf(ac, off, dc, stop, ac.copy(value = "GND"), off.copy(value = "ON"))
        val original = frame.channels[1].data.copyOf()
        queue.enqueue(taps.first())
        val writing = queue.next
        taps.drop(1).forEach(queue::enqueue)
        assertSame(taps.first(), writing)
        for (tap in taps) {
            queue.confirmFrame()
            assertEquals("GND", queue.targets[ac.path])
            assertTrue(queue.targets.channelTarget(frame.channels[1]))
            assertFalse(queue.targets.runTarget(frame))
            assertSame(tap, queue.next)
            queue.complete(tap, rejected = false)
        }
        assertFalse(queue.queued)
        assertEquals("GND", queue.targets[ac.path])
        assertTrue(frame.running)
        assertArrayEquals(original, frame.channels[1].data)
        queue.confirmFrame()
        assertTrue(queue.targets.isEmpty())
    }

    @Test fun refusalOnlyRevertsTheLatestAffectedControl() {
        listOf(ac, off, dc).forEach(queue::enqueue)
        queue.complete(ac, rejected = true)
        assertEquals("DC", queue.targets[dc.path])
        assertFalse(queue.targets.channelTarget(frame.channels[1]))
        queue.complete(off, rejected = true)
        assertTrue(queue.targets.channelTarget(frame.channels[1]))
        assertEquals("DC", queue.targets[dc.path])
        assertSame(dc, queue.next)
    }

    @Test fun refusalUsesLastReadbackInsteadOfTheFrameBeforeTheBurst() {
        val ground = dc.copy(value = "GND")
        listOf(ac, ground, stop).forEach(queue::enqueue)
        queue.complete(ac, false)
        queue.complete(ground, true)
        assertEquals("AC", queue.targets[dc.path])
        assertFalse(queue.targets.runTarget(frame))
        queue.complete(stop, false)
        queue.confirmFrame()
        queue.enqueue(ground)
        queue.complete(ground, true)
        assertTrue(queue.targets.isEmpty())
    }

    @Test fun autoKeepsLaterInputsAndPageExitCancelsOldWrites() {
        listOf(off, scopeAutoSet, stop).forEach(queue::enqueue)
        queue.complete(off, false)
        queue.complete(scopeAutoSet, false)
        queue.confirmFrame()
        assertEquals(mapOf(stop.path to stop.value), queue.targets)
        queue.clear()
        assertNull(queue.next)
        assertTrue(queue.targets.isEmpty())
        queue.enqueue(ac)
        queue.complete(stop, false)
        assertSame(ac, queue.next)
    }
}
