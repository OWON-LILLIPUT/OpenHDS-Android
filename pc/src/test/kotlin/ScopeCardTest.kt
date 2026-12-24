package local.openhds.mobile

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.*
import org.junit.Test

class ScopeCardTest {
    @Test fun hitAndCursorUseTheDisplayedFrameUntilReleased() {
        val frame = previewScreen(0.0)
        val view = ScopeInspection()
        val second = frame.channels[1]
        val y = 100f - second.data[20].toInt()
        assertEquals(1, view.hit(frame, Offset(10f, y), Size(300f, 200f), 3f, null))
        view.selected = 1
        view.start(frame, 40, 140)
        val next = previewScreen(1.5)
        assertSame(frame, view.displayed(next))
        view.place(Cursor.B, 240)
        assertEquals(.00016, view.measure!!.duration()!!, 1e-10)
        view.measure = null
        assertSame(next, view.displayed(next))
        view.time = view.time.transform(.2f, 2f)
        view.resetPosition(next, null)
        assertEquals(ScopeAxis(), view.time)
        assertEquals(1, view.channel(next))
    }

    @Test fun measurementsOnlyPollWhenVisibleAndLive() {
        val state = ScopeMeasurements(initiallyCollapsed = true)
        val header = ScopeHeader(previewScreen(0.0), listOf(true, true))
        assertTrue(state.requests(header).isEmpty())
        state.collapsed = false
        assertTrue(state.requests(header).isNotEmpty())
        state.inspecting = true
        assertTrue(state.requests(header).isEmpty())
        state.inspecting = false
        state.collapsed = true
        assertTrue(state.requests(header).isEmpty())
        state.open = true
        assertTrue(state.requests(header).isNotEmpty())
        state.selectChannel(1)
        assertTrue(state.requests(header).all { it.channel == 1 })
    }

    @Test fun trayAndPinsSurvivePageChangesAndReconnect() {
        val state = ScopeMeasurements(initiallyCollapsed = true)
        val pins = state.pins
        state.collapsed = false
        state.clearReadings()
        state.reconnect()
        assertFalse(state.collapsed)
        state.collapsed = true
        state.open = true
        state.open = false
        state.clearReadings()
        assertTrue(state.collapsed)
        assertEquals(pins, state.pins)
    }
}
