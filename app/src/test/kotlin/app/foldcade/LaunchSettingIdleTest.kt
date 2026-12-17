package app.foldcade

import app.foldcade.language.FixPhase
import app.foldcade.language.FixState
import app.foldcade.language.FixStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Eden Duo's documents provider keeps it running after Foldcade reads its folder, so its update checks were never turned off. */
class LaunchSettingIdleTest {
    private val waiting = FixResult(FixStatus(FixState.Wrong, FixPhase.None, false), busy = true)
    private val applied = FixResult(FixStatus(FixState.Right, FixPhase.Applied, true), appliedNow = true)

    private fun run(first: FixResult, idle: Boolean, stops: Boolean, events: MutableList<String>) = runBlocking {
        var calls = 0
        applyClosingIdle(
            apply = { events += "apply"; if (calls++ == 0) first else applied },
            idle = { events += "idle"; idle },
            stop = { events += "stop"; stops },
        )
    }

    @Test fun anIdleEmulatorIsClosedAndTheSettingAppliedOnce() {
        val events = mutableListOf<String>()
        assertEquals(applied, run(waiting, idle = true, stops = true, events))
        assertEquals(listOf("apply", "idle", "stop", "apply"), events)
    }

    @Test fun aGameOrAnUnknownStateIsNeverClosed() {
        val events = mutableListOf<String>()
        assertEquals(waiting, run(waiting, idle = false, stops = true, events))
        assertEquals(listOf("apply", "idle"), events)
        events.clear()
        // A stop Foldcade Thor couldn't confirm leaves the setting waiting, never written to a live app.
        assertEquals(waiting, run(waiting, idle = true, stops = false, events))
        assertEquals(listOf("apply", "idle", "stop"), events)
    }

    @Test fun onlyARefusalForARunningEmulatorClosesAnything() {
        val events = mutableListOf<String>()
        for (first in listOf(applied, FixResult(), FixResult(FixStatus(FixState.Wrong, FixPhase.Failed, false)))) {
            events.clear()
            assertEquals(first, run(first, idle = true, stops = true, events))
            assertEquals(listOf("apply"), events)
        }
    }

    @Test fun thePackageCheckAsksForNoTitleAndNeedsEveryIdleSignal() {
        val idle = mapOf("ok" to true, "root" to "granted", "installed" to true, "running" to true, "game" to false,
            "activity" to false, "open" to false, "journal" to false)
        var status = idle
        val sent = mutableListOf<Map<String, Any?>>()
        val transport = DeviceTransport { _, method, name, extras ->
            assertEquals("saves.status", method)
            assertEquals("dev.igawa6.edenduo", name)
            sent += extras
            status
        }
        // The process is running (its documents provider), but nothing in it is open.
        assertTrue(transport.edenProviderOnly("app.foldcade.thor.saves", "dev.igawa6.edenduo", title = null))
        assertEquals(listOf(emptyMap<String, Any?>()), sent)
        for (flag in listOf("game", "activity", "open", "journal")) {
            status = idle + (flag to true)
            assertFalse(flag, transport.edenProviderOnly("app.foldcade.thor.saves", "dev.igawa6.edenduo", title = null))
        }
        for (missing in listOf("activity", "game", "open", "journal")) {
            status = idle - missing
            assertFalse(missing, transport.edenProviderOnly("app.foldcade.thor.saves", "dev.igawa6.edenduo", title = null))
        }
        status = idle + ("ok" to false)
        assertFalse(transport.edenProviderOnly("app.foldcade.thor.saves", "dev.igawa6.edenduo", title = null))
    }
}
