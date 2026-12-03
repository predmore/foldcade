package app.foldcade

import org.junit.Assert.assertEquals
import org.junit.Test

class NoticeScrollTest {
    @Test fun dpadStepIsFortyPercentOfTheViewport() {
        assertEquals(0, noticeScrollStep(0))
        assertEquals(48, noticeScrollStep(120))
        assertEquals(360, noticeScrollStep(900))
    }

    @Test fun stickHasADeadZoneAndProportionalSpeedInBothDirections() {
        assertEquals(0f, noticeStickRate(-0.15f), 0.0001f)
        assertEquals(0f, noticeStickRate(0.1f), 0.0001f)
        assertEquals(0.9f, noticeStickRate(0.575f), 0.0001f)
        assertEquals(-0.9f, noticeStickRate(-0.575f), 0.0001f)
        assertEquals(1.8f, noticeStickRate(1f), 0.0001f)
    }
}
