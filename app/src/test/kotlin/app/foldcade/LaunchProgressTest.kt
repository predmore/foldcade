package app.foldcade

import app.foldcade.language.LaunchStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchProgressTest {
    private var clock = 0L
    private val later = mutableListOf<Pair<Long, () -> Unit>>()
    /** Posts held back until [flush], as the main thread queues them behind a press. */
    private val queued = mutableListOf<() -> Unit>()
    private var holdPosts = false
    private fun flush() { val due = queued.toList(); queued.clear(); due.forEach { it() } }
    private val progress = LaunchProgress(
        post = { if (holdPosts) queued += it else it() },
        postDelayed = { delay, work -> later += (clock + delay) to work },
        now = { clock },
    )

    private fun advance(ms: Long) {
        clock += ms
        while (true) {
            val due = later.filter { it.first <= clock }.takeIf { it.isNotEmpty() } ?: break
            later.removeAll(due)
            due.forEach { it.second() }
        }
    }

    @Test fun aQuickDirectLaunchStillSaysWhenSaveSyncIsOff() {
        progress.begin("romm:7", "Game")
        progress.step(LaunchStep.Opening, "Peanuts Native", syncOff = true)
        assertTrue(progress.visible(workRunning = false))
        assertEquals("Opening Peanuts Native · Save sync is off",
            app.foldcade.language.launchLine(requireNotNull(progress.status)))
    }

    @Test fun aQuickStartShowsNothing() {
        progress.begin("romm:7", "Super Mario 3D Land")
        assertFalse(progress.visible(workRunning = true))
        advance(LaunchProgress.SHOW_AFTER_MS)
        assertTrue(progress.visible(workRunning = true))
        // Nothing working, nothing said: a dialog or a failure took over.
        assertFalse(progress.visible(workRunning = false))
    }

    @Test fun playNowWaitsForTheLibraryToBeSlowThenStopsItsWait() {
        progress.begin("romm:7", "Super Mario 3D Land")
        progress.step(LaunchStep.CheckingSaves)
        val wait = progress.newSyncWait()
        assertFalse(progress.playNow())
        // RomM starts its sync. A quick double press of A must not skip it.
        signal(wait, true)
        advance(LaunchProgress.PLAY_NOW_AFTER_MS - 1)
        assertFalse(progress.status!!.offersPlayNow)
        advance(1)
        assertTrue(progress.status!!.offersPlayNow)
        assertTrue(progress.playNow())
        assertTrue(wait.stopped)
        assertTrue(progress.status!!.skipped)
        assertFalse(progress.playNow())
    }

    @Test fun aSyncThatAnswersWithdrawsPlayNow() {
        progress.begin("romm:7", "Super Mario 3D Land")
        progress.step(LaunchStep.CheckingSaves)
        val wait = progress.newSyncWait()
        signal(wait, true)
        advance(LaunchProgress.PLAY_NOW_AFTER_MS)
        assertTrue(progress.status!!.offersPlayNow)
        signal(wait, false)
        assertFalse(progress.status!!.offersPlayNow)
        assertFalse(wait.stopped)
    }

    @Test fun anOlderLaunchsLateSignalsChangeNothing() {
        progress.begin("romm:7", "Super Mario 3D Land")
        progress.step(LaunchStep.CheckingSaves)
        val old = progress.newSyncWait()
        signal(old, true)
        progress.begin("romm:9", "3D Sonic the Hedgehog 2")
        progress.step(LaunchStep.CheckingSaves)
        advance(LaunchProgress.PLAY_NOW_AFTER_MS)
        assertFalse(progress.status!!.offersPlayNow)
        // Only cancelling the old launch ends its wait; a new line never skips another game's sync.
        assertFalse(old.stopped)
        progress.step(LaunchStep.Opening, "Azahar", tileId = "romm:7")
        assertEquals(LaunchStep.CheckingSaves, progress.status!!.step)
    }

    @Test fun openingHoldsUntilThePlayerTakesTheScreenButNotForever() {
        progress.begin("romm:7", "Super Mario 3D Land")
        advance(LaunchProgress.SHOW_AFTER_MS)
        progress.step(LaunchStep.Opening, "Azahar")
        // The start itself has no work left running, and the card still says Opening.
        assertTrue(progress.visible(workRunning = false))
        advance(LaunchProgress.OPENING_HOLD_MS)
        assertNull(progress.status)
    }

    @Test fun aServerThatAnsweredNeverLeavesPlayNowBehind() {
        progress.begin("romm:7", "Super Mario 3D Land")
        progress.step(LaunchStep.CheckingSaves)
        val wait = progress.newSyncWait()
        signal(wait, true)
        advance(1_000)
        // RomM answered quickly; the launch is still placing saves, so the step is still Checking saves.
        signal(wait, false)
        advance(LaunchProgress.PLAY_NOW_AFTER_MS)
        assertFalse(progress.status!!.offersPlayNow)
        assertFalse(progress.playNow())
        assertFalse(progress.status!!.skipped)
    }

    @Test fun aSecondServerWaitStartsItsOwnClock() {
        progress.begin("romm:7", "Super Mario 3D Land")
        progress.step(LaunchStep.CheckingSaves)
        val wait = progress.newSyncWait()
        signal(wait, true)
        advance(2_000)
        signal(wait, false)
        signal(wait, true)
        // The first wait's timer fires now, but this wait has only run half a second.
        advance(500)
        assertFalse(progress.status!!.offersPlayNow)
        advance(LaunchProgress.PLAY_NOW_AFTER_MS)
        assertTrue(progress.status!!.offersPlayNow)
    }

    @Test fun aStartThatFailsNeverHoldsTheKeys() {
        progress.begin("romm:7", "Super Mario 3D Land")
        progress.step(LaunchStep.CheckingSaves)
        progress.step(LaunchStep.GettingReady)
        advance(LaunchProgress.SHOW_AFTER_MS)
        // The player could not be started (not found, refused, or no screen for it): Opening is never set.
        assertTrue(progress.visible(workRunning = true))
        assertFalse(progress.status!!.handedOver)
        // Its launch work ends with a dialog or nothing; the card goes at once and A and B are free again.
        assertFalse(progress.visible(workRunning = false))
        assertFalse(progress.status!!.handedOver)
    }

    @Test fun onlyAStartThatWentInSaysOpening() {
        progress.begin("romm:7", "Super Mario 3D Land")
        advance(LaunchProgress.SHOW_AFTER_MS)
        progress.step(LaunchStep.Opening, "Azahar")
        assertTrue(progress.status!!.handedOver)
        // Home pausing for the player ends it; so does the hold when Home stays in front on the other screen.
        progress.end()
        assertNull(progress.status)
        assertFalse(progress.visible(workRunning = false))
    }

    @Test fun theSameLaunchCarryingOnAfterItsOwnWaitKeepsItsLine() {
        progress.begin("romm:7", "Super Mario 3D Land")
        advance(LaunchProgress.SHOW_AFTER_MS)
        progress.step(LaunchStep.CheckingSaves)
        assertTrue(progress.visible(workRunning = true))
        // A folder or core check ends its job and calls the launch again for the same game.
        progress.carryOn("romm:7", "Super Mario 3D Land")
        assertTrue(progress.visible(workRunning = true))
        assertEquals(LaunchStep.CheckingSaves, progress.status!!.step)
    }

    @Test fun anotherGameOrARetryAfterPlayNowStartsAfresh() {
        progress.begin("romm:7", "Super Mario 3D Land")
        advance(LaunchProgress.SHOW_AFTER_MS)
        progress.carryOn("romm:9", "3D Sonic the Hedgehog 2")
        assertEquals("romm:9", progress.status!!.tileId)
        assertFalse(progress.visible(workRunning = true))

        progress.step(LaunchStep.CheckingSaves)
        val wait = progress.newSyncWait()
        signal(wait, true)
        advance(LaunchProgress.PLAY_NOW_AFTER_MS)
        assertTrue(progress.playNow())
        progress.carryOn("romm:9", "3D Sonic the Hedgehog 2")
        assertFalse(progress.status!!.skipped)
        assertEquals(LaunchStep.GettingReady, progress.status!!.step)
    }

    @Test fun aStepQueuedForALaunchThatEndedLeavesTheNewOneAlone() {
        progress.begin("romm:7", "Super Mario 3D Land")
        advance(LaunchProgress.SHOW_AFTER_MS)
        // The old launch reports from its own thread; the post waits behind the next press.
        holdPosts = true
        progress.step(LaunchStep.Opening, "Azahar")
        progress.step(LaunchStep.GettingReady)
        holdPosts = false
        progress.begin("romm:9", "3D Sonic the Hedgehog 2")
        progress.step(LaunchStep.CheckingSaves)
        flush()
        val now = progress.status!!
        assertEquals("romm:9", now.tileId)
        assertEquals(LaunchStep.CheckingSaves, now.step)
        assertFalse(now.handedOver)
        // No Opening hold was armed for the new launch either.
        advance(LaunchProgress.OPENING_HOLD_MS)
        assertEquals("romm:9", progress.status?.tileId)
    }

    @Test fun theScreenThatStaysUpKeepsIgnoringKeysUntilItPausesToo() {
        progress.homeResumed(1)
        progress.homeResumed(2)
        progress.begin("romm:7", "Super Mario 3D Land")
        advance(LaunchProgress.SHOW_AFTER_MS)
        progress.step(LaunchStep.Opening, "Azahar")
        // The player covers the top screen; the bottom Home is still in front.
        progress.homePaused(1)
        assertTrue(progress.status!!.handedOver)
        assertTrue(progress.visible(workRunning = false))
        progress.homePaused(2)
        assertNull(progress.status)
    }

    @Test fun theOpeningHoldStillEndsWhenTheOtherScreenNeverPauses() {
        progress.homeResumed(1)
        progress.homeResumed(2)
        progress.begin("romm:7", "Super Mario 3D Land")
        advance(LaunchProgress.SHOW_AFTER_MS)
        progress.step(LaunchStep.Opening, "Azahar")
        progress.homePaused(1)
        advance(LaunchProgress.OPENING_HOLD_MS)
        assertNull(progress.status)
    }

    @Test fun aCutAfterRommsSaveWentInNeverClaimsTheDevicesSave() {
        progress.begin("romm:7", "Super Mario 3D Land")
        progress.step(LaunchStep.CheckingSaves)
        val wait = progress.newSyncWait()
        signal(wait, true)
        advance(LaunchProgress.PLAY_NOW_AFTER_MS)
        assertTrue(progress.playNow())
        // The download had already replaced the slot inside the fence when the wait was cut.
        wait.noteRomSaveApplied()
        val now = progress.status!!
        assertTrue(now.romSaveApplied)
        assertFalse(now.offersPlayNow)
        assertEquals("Starting · RomM’s save was already in place", app.foldcade.language.launchLine(now))
        progress.step(LaunchStep.Opening, "Azahar")
        assertEquals("Opening Azahar · RomM’s save was already in place", app.foldcade.language.launchLine(progress.status!!))
    }

    @Test fun playNowRacingAFinishedSyncDoesNotSaySavesSyncLater() {
        progress.begin("romm:7", "Super Mario 3D Land")
        progress.step(LaunchStep.CheckingSaves)
        val wait = progress.newSyncWait()
        signal(wait, true)
        advance(LaunchProgress.PLAY_NOW_AFTER_MS)
        assertTrue(progress.playNow())
        wait.noteSyncFinished()
        assertFalse(progress.status!!.skipped)
        assertEquals("Starting · Checking saves", app.foldcade.language.launchLine(progress.status!!))
    }

    /** Stands in for RomM's sync starting and ending. */
    private fun signal(wait: app.foldcade.plugins.romm.LaunchSyncWait, waiting: Boolean) = wait.waiting(waiting)
}
