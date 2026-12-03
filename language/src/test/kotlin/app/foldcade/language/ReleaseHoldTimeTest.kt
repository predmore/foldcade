package app.foldcade.language

import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class ReleaseHoldTimeTest {
    private val now = Instant.parse("2026-12-03T23:00:00Z")
    private val zone = ZoneId.of("America/Los_Angeles")

    private fun format(end: String, showToday: Boolean = true, style: DateStyle = DateStyle()): String =
        releaseHoldTime(Instant.parse(end).toEpochMilli(), style, showToday, now, zone)

    @Test fun sameDayUsesLocalTimeInBothRows() {
        assertEquals("today 4:30 PM", format("2026-12-04T00:30:00Z"))
        assertEquals("4:30 PM", format("2026-12-04T00:30:00Z", showToday = false))
    }

    @Test fun nextDayUsesTheDeviceTimeStyleWithin24Hours() {
        val style = DateStyle(locale = Locale.FRANCE, is24Hour = true)
        assertEquals("tomorrow 15:00", format("2026-12-04T23:00:00Z", style = style))
        assertEquals("Dec 4", format("2026-12-04T23:01:00Z"))
    }

    @Test fun elapsedHoldsKeepTheirDate() {
        assertEquals("Dec 3", format("2026-12-03T22:30:00Z"))
        assertEquals("Dec 3", format("2026-12-03T23:00:00Z"))
    }
}
