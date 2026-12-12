package app.foldcade

import androidx.compose.ui.unit.dp
import app.foldcade.language.DateStyle
import app.foldcade.language.SaveCleanupRun
import app.foldcade.language.SavePickerCopy
import app.foldcade.ui.SAVES_TOP_GAP
import app.foldcade.ui.SAVES_TOP_TEXT_MIN
import app.foldcade.ui.topArtMax
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Saves hero screen's words wrap whole, with no line limit, so they must fit the narrower
 * screen it can sit on: the Thor's lower one, 1240 × 1080 px at 320 dpi, 620 × 540 dp.
 * Jon's v0.1.27 pass found the cleanup rule cut to "backups and kep…" there (FP-36).
 */
class SavePickerTopFitTest {
    // The row inside the hero screen's 40 dp side margins.
    private val lowerRow = (620 - 2 * 40).dp
    private val topRow = (960 - 2 * 40).dp

    @Test fun onTheLowerScreenTheArtGivesWaySoTheWordsKeepTheirWidth() {
        val art = topArtMax(lowerRow, .5f)
        assertEquals(SAVES_TOP_TEXT_MIN, lowerRow - SAVES_TOP_GAP - art)
        // On the top screen the art keeps its half, as before.
        assertEquals(topRow * .5f, topArtMax(topRow, .5f))
        // Never a negative art width, however narrow.
        assertEquals(0.dp, topArtMax(200.dp, .5f))
    }

    @Test fun everyCleanupLineFitsTheLowerScreenWhole() {
        val text = lowerRow - SAVES_TOP_GAP - topArtMax(lowerRow, .5f)
        // A fact's words sit after a 24 dp symbol and a 12 dp gap.
        val factWidth = text.value - 24 - 12
        // Conservative character widths for Nunito: 18 sp facts average under 9.5 dp a character, the 28 sp bold title under 16.5.
        val factChars = (factWidth / 10.5f).toInt()
        val titleChars = (text.value / 17.5f).toInt()
        val zone = java.time.ZoneId.systemDefault()
        val now = java.time.LocalDate.of(2026, 12, 12).atTime(15, 0).atZone(zone).toInstant().toEpochMilli()
        val longAgo = now - 40 * 86_400_000L
        val statuses = listOf(
            SavePickerCopy.cleanupStatus(null, null, now),
            SavePickerCopy.cleanupStatus(10, null, now),
            SavePickerCopy.cleanupStatus(10, SaveCleanupRun(longAgo, 10), now, DateStyle()),
            SavePickerCopy.cleanupStatus(10, SaveCleanupRun(longAgo, 10, partial = true), now, DateStyle()),
            SavePickerCopy.cleanupStatus(10, SaveCleanupRun(longAgo, 10, partial = true), now, DateStyle(), shown = 3),
        )
        val removes = listOf(SavePickerCopy.cleanupNothing, SavePickerCopy.cleanupWouldRemove(10, "999.9 KB"))
        // The row's height on the lower screen: 540 dp less the 24 dp margins, the game's name line and the art's top pad.
        val room = 540f - 2 * 24 - 26 - 12
        for (status in statuses) for (remove in removes) {
            val title = lines(SavePickerCopy.cleanupRule(10), titleChars)
            val facts = lines(remove, factChars) + lines(SavePickerCopy.cleanupScope, factChars) + lines(status, factChars)
            // Line heights of 1.4 em, and the column's three 14 dp gaps.
            val height = title * 28 * 1.4f + facts * 18 * 1.4f + 3 * 14
            assertTrue("$status / $remove needs ${height}dp of $room", height <= room)
        }
    }

    /** How many lines [text] takes wrapped at [width] characters, breaking between words. */
    private fun lines(text: String, width: Int): Int {
        var lines = 1
        var used = 0
        for (word in text.split(' ')) {
            val need = if (used == 0) word.length else used + 1 + word.length
            if (need <= width) used = need else { lines++; used = word.length }
        }
        return lines
    }
}
