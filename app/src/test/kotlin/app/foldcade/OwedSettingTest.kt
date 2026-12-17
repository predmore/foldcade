package app.foldcade

import app.foldcade.language.FixPhase
import app.foldcade.language.FixState
import app.foldcade.language.FixStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** Eden Duo's documents provider keeps it running, so its update checks wait. Foldcade never stops it for them. */
class OwedSettingTest {
    private val wrong = FixStatus(FixState.Wrong, FixPhase.None, false)
    private val applied = FixStatus(FixState.Right, FixPhase.Applied, true)

    private fun retry(running: Boolean?, apply: FixStatus? = applied, events: MutableList<String>) = runBlocking {
        retryOwedSetting(
            running = { events += "running"; running },
            apply = { events += "apply"; apply },
            read = { events += "read"; wrong },
        )
    }

    @Test fun aRunningEmulatorIsNeverWrittenAndReadsAsStillWaiting() {
        val events = mutableListOf<String>()
        assertEquals(wrong.copy(busy = true), retry(running = true, events = events))
        assertEquals(listOf("running", "read"), events)
    }

    @Test fun anUnknownAnswerIsAPlainReadThatClaimsNothing() {
        val events = mutableListOf<String>()
        assertEquals(wrong, retry(running = null, events = events))
        assertEquals(listOf("running", "read"), events)
    }

    @Test fun onlyAClosedEmulatorIsAskedAgain() {
        val events = mutableListOf<String>()
        assertEquals(applied, retry(running = false, events = events))
        assertEquals(listOf("running", "apply"), events)
        events.clear()
        // Nothing to do for it (Foldcade doesn't update it): the setting is only read.
        assertEquals(wrong, retry(running = false, apply = null, events = events))
        assertEquals(listOf("running", "apply", "read"), events)
    }
}
