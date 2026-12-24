package local.openhds.mobile

import androidx.compose.ui.unit.*
import org.junit.Assert.assertEquals
import org.junit.Test

class TriggerMenuPositionTest {
    private fun place(x: Int, y: Int, width: Int = 156) =
        TriggerMenuPosition.calculatePosition(IntRect(x, y, x + 112, y + 48),
            IntSize(405, 805), LayoutDirection.Ltr, IntSize(width, 130))

    @Test fun centersAboveEachButton() {
        for (x in listOf(26, 146, 266)) {
            assertEquals(IntOffset(x + 56 - 78, 510), place(x, 640))
        }
    }

    @Test fun keepsLargeTextOnscreenAndFlipsBelowNearTop() {
        assertEquals(0, place(26, 640, 208).x)
        assertEquals(405 - 208, place(266, 640, 208).x)
        assertEquals(78, place(146, 30).y)
    }
}
