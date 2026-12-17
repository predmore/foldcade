package app.foldcade

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReturnSettleTest {
    private class Clock(var millis: Long) {
        val pauses = mutableListOf<Long>()
        suspend fun pause(ms: Long) { pauses += ms; millis += ms }
    }

    @Test
    fun aFlushAfterHomeResumesIsWaitedFor() = runBlocking {
        val clock = Clock(10_000)
        // GBC.emu writes its SRAM from onStop, a moment after Home is back.
        var sram = "ff"
        val settled = awaitReturnSavesSettled(10_000, {
            if (clock.millis >= 10_800) sram = "51a7"
            sram
        }, clock::millis, clock::pause, clock::millis)
        assertTrue(settled)
        assertEquals("51a7", sram)
        assertTrue(clock.millis - 10_000 >= CLOSE_SETTLE_MS)
    }

    @Test
    fun aWriteDuringTheWaitRestartsIt() = runBlocking {
        val clock = Clock(0)
        val readings = ArrayDeque(listOf("a", "b", "c", "c"))
        assertTrue(awaitReturnSavesSettled(0, { readings.removeFirst() }, clock::millis, clock::pause, clock::millis))
        assertTrue(readings.isEmpty())
        assertEquals(listOf(CLOSE_SETTLE_MS, RETURN_SETTLE_POLL_MS, RETURN_SETTLE_POLL_MS, RETURN_SETTLE_POLL_MS), clock.pauses)
    }

    @Test
    fun gameCubeNeedsAFullQuietWindowAfterTheLastChangeOrReadFailure() = runBlocking {
        val clock = Clock(0)
        val readings = ArrayDeque(listOf("a", "a", null, "a", "b"))
        assertTrue(awaitReturnSavesSettled(0, { if (readings.isEmpty()) "b" else readings.removeFirst() },
            clock::millis, clock::pause, clock::millis, BACKGROUND_WRITE_MS))
        assertEquals(CLOSE_SETTLE_MS + 4 * RETURN_SETTLE_POLL_MS + BACKGROUND_WRITE_MS, clock.millis)
        assertFalse(awaitReturnSavesSettled(clock.millis, { null }, clock::millis, clock::pause, clock::millis, BACKGROUND_WRITE_MS))
    }

    @Test
    fun aLongAgoReturnOnlyChecksOnce() = runBlocking {
        val clock = Clock(100_000)
        assertTrue(awaitReturnSavesSettled(1_000, { "same" }, clock::millis, clock::pause, clock::millis))
        assertEquals(listOf(RETURN_SETTLE_POLL_MS), clock.pauses)
    }

    @Test
    fun aWallClockJumpCannotStretchTheWait() = runBlocking {
        // Review #476: the cap runs on the monotonic clock; the wall clock only places the session's end.
        var wall = 0L
        var mono = 0L
        var n = 0
        assertFalse(awaitReturnSavesSettled(-60_000L, { "${n++}" }, { wall }, { wall -= 3_600_000; mono += it }, { mono }))
        assertTrue(mono <= RETURN_SETTLE_CAP_MS + RETURN_SETTLE_POLL_MS)
        // A session end in the "future" (clock set back) waits no longer than Close does.
        mono = 0
        assertTrue(awaitReturnSavesSettled(10_000_000L, { "same" }, { 0L }, { mono += it }, { mono }))
        assertEquals(CLOSE_SETTLE_MS + RETURN_SETTLE_POLL_MS, mono)
    }

    @Test
    fun aClosedGbaDsIsReadOnlyOnceItsProcessHasExited() = runBlocking {
        // On the Thor, Close GBA DS brought Home back about 600 ms before its process died. A read then
        // found it open and the tile said Saves not syncing until a later read.
        val clock = Clock(0)
        assertTrue(awaitReturnPlayerExit({ clock.millis < 600 }, clock::pause, clock::millis))
        assertEquals(listOf(250L, 250L, 250L), clock.pauses)
    }

    @Test
    fun anExitedOrUnknownPlayerIsReadAtOnce() = runBlocking {
        val clock = Clock(0)
        assertTrue(awaitReturnPlayerExit({ false }, clock::pause, clock::millis))
        assertTrue(awaitReturnPlayerExit({ null }, clock::pause, clock::millis))
        assertTrue(clock.pauses.isEmpty())
    }

    @Test
    fun aPlayerStillOpenIsReadAtTheCapSoItsRealStateShows() = runBlocking {
        val clock = Clock(0)
        assertFalse(awaitReturnPlayerExit({ true }, clock::pause, clock::millis))
        assertEquals(RETURN_EXIT_CAP_MS, clock.millis)
    }

    @Test
    fun onlyAFreshDualScreenReturnWaitsForItsPlayerToExit() {
        val gba = app.foldcade.plugins.gbads.GbaDsPlayer("game-boy-advance")
        val retro = app.foldcade.plugins.gbads.RetroDsPlayer("snes")
        assertTrue(waitsForPlayerExit(gba, freshReturn = true))
        assertTrue(waitsForPlayerExit(retro, freshReturn = true))
        // A recovered return, a launch finishing another game's return, setup or a closed-player sweep holds the
        // save flow: with GBA DS left open, each would wait out the cap. They read once and say it is still open.
        assertFalse(waitsForPlayerExit(gba, freshReturn = false))
        assertFalse(waitsForPlayerExit(retro, freshReturn = false))
    }

    @Test
    fun aPlayerThatNeverStopsWritingIsReadAtTheCap() = runBlocking {
        val clock = Clock(0)
        var n = 0
        assertFalse(awaitReturnSavesSettled(0, { "${n++}" }, clock::millis, clock::pause, clock::millis))
        assertTrue(clock.millis <= RETURN_SETTLE_CAP_MS + RETURN_SETTLE_POLL_MS)
    }

    @Test
    fun aCallOffEndsTheSettleWaitAtTheNextPause() = runBlocking {
        val clock = Clock(0)
        var calledOff = false
        val settled = awaitReturnSavesSettled(0, { if (clock.millis >= 2_000) calledOff = true; "${clock.millis}" },
            clock::millis, clock::pause, clock::millis, stopped = { calledOff })
        assertFalse(settled)
        assertTrue(clock.millis < RETURN_SETTLE_CAP_MS)
    }

    @Test
    fun aReadBackCanBeCalledOffOnlyBeforeItReads() {
        val waiting = ReturnReadBack("k", 100)
        assertTrue(waiting.callOff())
        assertTrue(waiting.wanted)
        assertFalse(waiting.beginReading())
        assertTrue(waiting.calledOff)
        // Already stopped: a later press claims it, so the first press withdrawing does not start a read under it.
        assertTrue(waiting.callOff())
        assertFalse(waiting.withdraw())
        assertTrue(waiting.withdraw())

        val reading = ReturnReadBack("k", 100)
        assertTrue(reading.mayStart())
        assertTrue(reading.beginReading())
        assertFalse(reading.callOff())
        assertFalse(reading.calledOff)

        val queued = ReturnReadBack("k", 100)
        assertTrue(queued.callOff())
        assertFalse(queued.mayStart())
        assertTrue(queued.calledOff)
        assertTrue(queued.withdraw())
    }

    @Test
    fun aWithdrawnCallOffLetsTheReadBackRead() {
        val readBack = ReturnReadBack("k", 100)
        assertTrue(readBack.callOff())
        // The press did not bring the game back before the read-back looked: nothing stopped, nothing to redo.
        assertFalse(readBack.withdraw())
        assertTrue(readBack.mayStart())
        assertTrue(readBack.beginReading())
        assertFalse(readBack.calledOff)
    }

    @Test
    fun aWaitThePressEndedStaysEndedIfThePressWithdraws() {
        val readBack = ReturnReadBack("k", 100)
        assertTrue(readBack.callOff())
        assertTrue(readBack.stopIfWanted())
        // The press went another way before the read-back reached its last check: the saves never settled.
        assertTrue(readBack.withdraw())
        assertFalse(readBack.beginReading())
        assertTrue(readBack.calledOff)
    }

    @Test
    fun aSecondPressKeepsTheCallOffWhenTheFirstIsReplaced() {
        val readBack = ReturnReadBack("k", 100)
        assertTrue(readBack.callOff())
        assertTrue(readBack.callOff())
        // The first press is cancelled by the second one and withdraws: the second still holds it off.
        assertFalse(readBack.withdraw())
        assertTrue(readBack.wanted)
        assertFalse(readBack.beginReading())
        assertTrue(readBack.calledOff)
    }

    @Test
    fun aPressThatReachesTheLockFirstStillContinuesTheSession() {
        val readBack = ReturnReadBack("k", 100)
        assertTrue(readBack.callOff())
        // The press holds the save flow before the read-back looked: its claim decides, and the read-back then stops.
        assertTrue(readBack.stopIfWanted())
        assertFalse(readBack.mayStart())
        assertTrue(readBack.calledOff)
    }

    @Test
    fun aCalledOffReadBackStaysListedForASecondPress() {
        val readBacks = java.util.concurrent.ConcurrentHashMap<String, ReturnReadBack>()
        val calledOff = ReturnReadBack("k", 100).also { readBacks["k"] = it }
        assertTrue(calledOff.callOff())
        assertFalse(calledOff.mayStart())
        releaseReturnReadBack(readBacks, "k", calledOff)
        // The double tap's second press finds it and claims it; the first press withdrawing then leaves it alone.
        val second = readBacks["k"]!!
        assertTrue(second.callOff())
        assertFalse(calledOff.withdraw())
        assertTrue(second.stopIfWanted())

        val read = ReturnReadBack("k", 100).also { readBacks["k"] = it }
        assertTrue(read.beginReading())
        releaseReturnReadBack(readBacks, "k", read)
        assertEquals(null, readBacks["k"])
    }

    @Test
    fun aCalledOffPauseReturnsEarly() = runBlocking {
        val readBack = ReturnReadBack("k", 100)
        readBack.callOff()
        val started = System.nanoTime()
        readBack.pause(5_000)
        assertTrue(System.nanoTime() - started < 1_000_000_000L)
        // The early end latched: a press withdrawing now must start a full read, not let this cut-short wait read.
        assertTrue(readBack.withdraw())
        assertFalse(readBack.beginReading())
    }
}

class ReturnSettleUnreadableTest {
    @Test
    fun unreadableReadingsNeverCountAsSettled() = kotlinx.coroutines.runBlocking {
        var t = 0L
        val readings = ArrayDeque(listOf<String?>(null, null, "51a7", "51a7"))
        val settled = awaitReturnSavesSettled(0, { readings.removeFirst() }, { t }, { t += it }, { t })
        org.junit.Assert.assertTrue(settled)
        org.junit.Assert.assertTrue(readings.isEmpty())
    }
}
