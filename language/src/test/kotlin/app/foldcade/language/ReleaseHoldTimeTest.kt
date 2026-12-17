package app.foldcade.language

import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReleaseHoldTimeTest {
    private val now = Instant.parse("2026-12-03T23:00:00Z")
    private val zone = ZoneId.of("America/Los_Angeles")

    private fun format(end: String, style: DateStyle = DateStyle()): String? =
        releaseHoldTime(Instant.parse(end).toEpochMilli(), style, now, zone)

    @Test fun sameDaySaysToday() {
        assertEquals("today, 4:30 PM", format("2026-12-04T00:30:00Z"))
    }

    @Test fun holdsWithin48HoursUseTheDeviceTimeStyle() {
        val style = DateStyle(locale = Locale.FRANCE, is24Hour = true)
        assertEquals("tomorrow, 16:00", format("2026-12-05T00:00:00Z", style))
        assertEquals("Dec 5, 3:00 PM", format("2026-12-05T23:00:00Z"))
        assertEquals("Dec 5", format("2026-12-05T23:01:00Z"))
    }

    @Test fun elapsedHoldsHaveNoDeadlineToDisplay() {
        assertNull(format("2026-12-03T22:30:00Z"))
        assertNull(format("2026-12-03T23:00:00Z"))
    }
}
