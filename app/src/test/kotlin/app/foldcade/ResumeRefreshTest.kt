package app.foldcade

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ResumeRefreshTest {
    @Test fun onlyAPassStartedAfterTheSwitchCanPublishTheSlot() = runBlocking {
        val old = CompletableDeferred<Unit>()
        val fresh = CompletableDeferred<Unit>()
        var reads = 0
        val refreshes = SaveRefreshes(this, {}) { _, _ ->
            if (++reads == 1) old.await() else fresh.await()
        }
        refreshes.request(false)
        yield()
        refreshes.slotChanged("duck")
        val launch = async(start = CoroutineStart.UNDISPATCHED) { refreshes.awaitSlot("duck") }
        old.complete(Unit)
        yield()
        assertEquals(2, reads)
        assertFalse(launch.isCompleted)
        fresh.complete(Unit)
        assertTrue(launch.await())
        assertTrue(refreshes.awaitSlot("duck"))
        assertEquals(2, reads)
    }

    @Test fun failureCancellationAndTimeoutLeaveTheSlotPendingForAnotherLaunch() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val blocked = CompletableDeferred<Unit>()
        var reads = 0
        val refreshes = SaveRefreshes(scope, {}) { _, _ ->
            when (++reads) {
                1 -> error("unavailable")
                2 -> throw CancellationException("read cancelled")
                3 -> blocked.await()
            }
        }
        refreshes.slotChanged("arms")
        assertTrue(refreshes.awaitSlot("another build"))
        assertFalse(refreshes.awaitSlot("arms"))
        assertFalse(refreshes.awaitSlot("arms"))
        assertFalse(refreshes.awaitSlot("arms", timeoutMillis = 100))
        refreshes.slotChanged("arms")
        val retry = async(start = CoroutineStart.UNDISPATCHED) { refreshes.awaitSlot("arms") }
        blocked.complete(Unit)
        assertTrue(retry.await())
        assertEquals(4, reads)
    }


    @Test
    fun aCompanionResumeCannotConsumeTheGamesActualSaveCheck() {
        val returns = HomeSaveReturns()
        assertFalse(returns.needsRefresh(returnedFromGame = false)) // Startup already checks.
        returns.notePaused()
        assertTrue(returns.needsRefresh(returnedFromGame = false)) // Lid/Move while still playing.
        assertFalse(returns.needsRefresh(returnedFromGame = false)) // Other panel shares it.
        assertTrue(returns.needsRefresh(returnedFromGame = true)) // Actual game return still checks.
        assertFalse(returns.needsRefresh(returnedFromGame = false))
    }

    @Test
    fun bothPanelsShareTheRunningAndRecentWalkButReloadBypassesTheInterval() = runBlocking {
        var now = 0L
        var walks = 0
        val refreshes = FolderRefreshes(this, 5_000) { now }
        fun walk() = Job().also { walks++ }
        val first = refreshes.quietly(start = ::walk)
        now = 10_000
        assertSame(first, refreshes.quietly(start = ::walk)) // Still running, even after the interval.
        (first as kotlinx.coroutines.CompletableJob).complete()
        val second = refreshes.quietly(start = ::walk)
        (second as kotlinx.coroutines.CompletableJob).complete()
        now += 1
        assertSame(second, refreshes.quietly(start = ::walk))
        val explicit = refreshes.quietly(force = true, start = ::walk)
        (explicit as kotlinx.coroutines.CompletableJob).complete()
        val reload = refreshes.record(walk())
        assertSame(reload, refreshes.quietly(start = ::walk))
        assertEquals(4, walks)
    }

    @Test
    fun forcesDuringAWalkShareOneFreshPassAndWaitForIt() = runBlocking {
        var now = 0L
        val passes = mutableListOf<kotlinx.coroutines.CompletableJob>()
        val refreshes = FolderRefreshes(this, 5_000) { now }
        fun walk() = Job().also { passes += it }
        val first = refreshes.quietly(start = ::walk)
        val forced = refreshes.quietly(force = true, start = ::walk)
        assertSame(forced, refreshes.quietly(force = true, start = ::walk))
        assertSame(forced, refreshes.quietly(start = ::walk))
        yield()
        assertEquals(1, passes.size)
        now = 10_000
        passes[0].complete()
        first.join()
        yield()
        assertEquals(2, passes.size)
        assertFalse(forced.isCompleted)
        passes[1].complete()
        forced.join()
        now += 1
        assertSame(passes[1], refreshes.quietly(start = ::walk)) // Window starts at the fresh pass.
        assertEquals(2, passes.size)
    }

    @Test
    fun aQueuedForceWaitsForAReplacementReloadAndAnotherForceCanFollowItsPass() = runBlocking {
        val passes = mutableListOf<kotlinx.coroutines.CompletableJob>()
        val refreshes = FolderRefreshes(this, 5_000) { 0 }
        fun walk() = Job().also { passes += it }
        refreshes.quietly(start = ::walk)
        val forced = refreshes.quietly(force = true, start = ::walk)
        yield()
        refreshes.record(walk()) // An explicit reload supersedes the first scan.
        passes[0].complete()
        yield()
        assertEquals(2, passes.size)
        assertFalse(forced.isCompleted)
        passes[1].complete()
        yield()
        assertEquals(3, passes.size)
        val laterForce = refreshes.quietly(force = true, start = ::walk)
        yield()
        assertEquals(3, passes.size)
        passes[2].complete()
        forced.join()
        yield()
        assertEquals(4, passes.size)
        passes[3].complete()
        laterForce.join()
    }

    @Test
    fun theCurrentFolderReportIsReadyBeforeShortcutRoutingFinishes() = runBlocking {
        val refreshes = FolderRefreshes(this, 5_000) { 0 }
        val first = Job()
        val firstReport = CompletableDeferred<Unit>()
        refreshes.record(first, firstReport)
        val waiting = async(start = CoroutineStart.UNDISPATCHED) { refreshes.awaitReport() }
        val reload = Job()
        val reloadReport = CompletableDeferred<Unit>()
        refreshes.record(reload, reloadReport)
        firstReport.complete(Unit)
        yield()
        assertFalse(waiting.isCompleted)

        reloadReport.complete(Unit)
        waiting.await()
        assertTrue(reload.isActive)
        first.complete()
        assertTrue(reload.complete())
    }

    @Test
    fun initialDiscoveryAndBothPanelResumesReadHealthOnce() = runBlocking {
        val entries = CompletableDeferred<Unit>()
        val reads = mutableListOf<Boolean>()
        val checking = mutableListOf<Boolean>()
        val refreshes = SaveRefreshes(this, { checking += it }) { discover, _ ->
            entries.await()
            reads += discover
        }
        val startup = refreshes.request(discover = true, changed = false)
        yield()
        assertSame(startup, refreshes.request(discover = true, changed = false))
        assertSame(startup, refreshes.request(discover = false, changed = false))
        assertEquals(listOf(true), checking)
        entries.complete(Unit)
        startup.await()
        assertEquals(listOf(true), reads)
        assertEquals(listOf(true, false), checking)
    }

    @Test
    fun aGrantChangedDuringDiscoveryGetsAFreshPassBeforeCheckingEnds() = runBlocking {
        val release = CompletableDeferred<Unit>()
        val reads = mutableListOf<Boolean>()
        val checking = mutableListOf<Boolean>()
        val refreshes = SaveRefreshes(this, { checking += it }) { discover, _ ->
            reads += discover
            if (reads.size == 1) release.await()
        }
        val first = refreshes.request(discover = true)
        yield()
        refreshes.request(discover = false)
        refreshes.request(discover = true)
        refreshes.request(discover = true, changed = false)
        release.complete(Unit)
        first.await()
        assertEquals(listOf(true, true), reads)
        assertEquals(listOf(true, false), checking)
    }

    @Test
    fun discoveryRequestedDuringHealthRunsAfterItAndLaterReturnsStillRead() = runBlocking {
        val release = CompletableDeferred<Unit>()
        val reads = mutableListOf<Boolean>()
        val refreshes = SaveRefreshes(this, {}) { discover, _ ->
            reads += discover
            if (reads.size == 1) release.await()
        }
        val health = refreshes.request(discover = false)
        yield()
        refreshes.request(discover = true, changed = false)
        release.complete(Unit)
        health.await()
        refreshes.request(discover = true).await()
        assertEquals(listOf(false, true, true), reads)
    }

    @Test
    fun cancellationEndsCheckingAndDoesNotPreventTheNextRead() = runBlocking {
        val release = CompletableDeferred<Unit>()
        val checking = mutableListOf<Boolean>()
        var reads = 0
        val refreshes = SaveRefreshes(this, { checking += it }) { _, _ ->
            if (++reads == 1) release.await()
        }
        val first = refreshes.request(discover = true)
        yield()
        first.cancel()
        first.join()
        refreshes.request(discover = true).await()
        assertEquals(2, reads)
        assertEquals(listOf(true, false, true, false), checking)
    }

    @Test
    fun onlyTheLastPassOfAReturnIsToldNoOtherFollows() = runBlocking {
        val release = CompletableDeferred<Unit>()
        val passes = mutableListOf<Pair<Boolean, Boolean>>()
        val refreshes = SaveRefreshes(this, {}) { discover, followed ->
            if (passes.isEmpty()) release.await()
            passes += discover to followed()
        }
        // A return asks for the bound folders' notes, then for discovery.
        val notes = refreshes.request(discover = false)
        yield()
        refreshes.request(discover = true)
        release.complete(Unit)
        notes.await()
        assertEquals(listOf(false to true, true to false), passes)
        // Alone, a pass is the last one.
        refreshes.request(discover = false).await()
        assertEquals(false to false, passes.last())
    }
}
