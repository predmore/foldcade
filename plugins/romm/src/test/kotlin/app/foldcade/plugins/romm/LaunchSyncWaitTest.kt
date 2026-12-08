package app.foldcade.plugins.romm

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchSyncWaitTest {
    @Test fun aSyncThatAnswersIsReturned() = runBlocking {
        val seen = mutableListOf<Boolean>()
        val wait = LaunchSyncWait(onWaiting = { seen += it })
        assertEquals("synced", boundedLaunchSync(wait, 1_000) { "synced" })
        // The host hears the wait start and end, so it can offer and withdraw Play now.
        assertEquals(listOf(true, false), seen)
    }

    @Test fun theTimeLimitStillEndsAWaitNobodySkips() = runBlocking {
        val cancelled = CompletableDeferred<Unit>()
        val result = boundedLaunchSync(null, 50) {
            try { awaitCancellation() } finally { cancelled.complete(Unit) }
        }
        assertNull(result)
        // The sync itself is cut short, as the limit always did: each write is a rename, so files stay whole.
        kotlinx.coroutines.withTimeout(2_000) { cancelled.await() }
    }

    @Test fun playNowEndsTheWaitAtOnceAndCancelsTheSync() = runBlocking {
        val seen = mutableListOf<Boolean>()
        val wait = LaunchSyncWait(onWaiting = { seen += it })
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val launch = async {
            withContext(wait) {
                boundedLaunchSync(wait, 60_000) {
                    started.complete(Unit)
                    try { awaitCancellation() } finally { cancelled.complete(Unit) }
                }
            }
        }
        started.await()
        wait.stopWaiting()
        assertNull(launch.await())
        kotlinx.coroutines.withTimeout(2_000) { cancelled.await() }
        assertTrue(wait.stopped)
        assertEquals(listOf(true, false), seen)
    }

    @Test fun aSyncStuckWhereCancellingCannotReachItDoesNotHoldTheLaunchPastTheLimit() = runBlocking {
        // A blocking connect or token read only notices cancellation at its own timeout.
        val release = java.util.concurrent.CountDownLatch(1)
        val started = System.nanoTime()
        val result = boundedLaunchSync(null, 100) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable + kotlinx.coroutines.Dispatchers.IO) { release.await() }
            "late"
        }
        val waitedMs = (System.nanoTime() - started) / 1_000_000
        release.countDown()
        assertNull(result)
        assertTrue("waited $waitedMs ms", waitedMs < 2_000)
    }

    @Test fun aLaunchAlreadyToldToStartNowDoesNotWaitForALaterLibrary() = runBlocking {
        val wait = LaunchSyncWait()
        wait.stopWaiting()
        var ran = false
        assertNull(boundedLaunchSync(wait, 60_000) { ran = true; delay(10); "late" })
        yield()
        assertEquals(false, ran)
    }

    @Test fun aSyncThatReturnsAfterPlayNowWritesNothing() = runBlocking {
        val wait = LaunchSyncWait()
        val answered = CompletableDeferred<Unit>()
        val written = java.util.concurrent.atomic.AtomicInteger()
        val ended = CompletableDeferred<Throwable?>()
        val result = async {
            boundedLaunchSync(wait, 60_000) {
                try {
                    // RomM answers only after the player chose Play now; the call ignores cancellation, as a stuck connect does.
                    kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { answered.await() }
                    app.foldcade.romm.guardedSaveChange { written.incrementAndGet() }
                    "synced"
                } catch (failure: Throwable) {
                    ended.complete(failure)
                    throw failure
                }
            }
        }
        yield()
        wait.stopWaiting()
        assertNull(result.await())
        answered.complete(Unit)
        kotlinx.coroutines.withTimeout(2_000) { ended.await() }
        assertEquals(0, written.get())
    }

    @Test fun aSyncThatReturnsAfterTheLimitWritesNothing() = runBlocking {
        val answered = CompletableDeferred<Unit>()
        val written = java.util.concurrent.atomic.AtomicInteger()
        val ended = CompletableDeferred<Unit>()
        assertNull(boundedLaunchSync(null, 50) {
            try {
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { answered.await() }
                app.foldcade.romm.guardedSaveChange { written.incrementAndGet() }
                "synced"
            } finally {
                ended.complete(Unit)
            }
        })
        answered.complete(Unit)
        kotlinx.coroutines.withTimeout(2_000) { ended.await() }
        assertEquals(0, written.get())
    }

    @Test fun aCutAfterAReplaceWentInSaysSo() = runBlocking {
        val applied = java.util.concurrent.atomic.AtomicInteger()
        val wait = LaunchSyncWait(onRomSaveApplied = { applied.incrementAndGet() })
        val replaced = CompletableDeferred<Unit>()
        val result = async {
            boundedLaunchSync(wait, 60_000) {
                // RomM's save goes into the slot; the confirm then stalls.
                app.foldcade.romm.guardedSaveReplace { markReplaced -> markReplaced() }
                replaced.complete(Unit)
                awaitCancellation()
            }
        }
        replaced.await()
        wait.stopWaiting()
        assertNull(result.await())
        assertTrue(wait.romSaveApplied)
        assertEquals(1, applied.get())
    }

    @Test fun aCutBeforeAnyReplaceKeepsTheDevicesSave() = runBlocking {
        val wait = LaunchSyncWait()
        val started = CompletableDeferred<Unit>()
        val result = async {
            boundedLaunchSync(wait, 60_000) {
                // Only a trash copy and a ledger note went in; the slot still holds the device's save.
                app.foldcade.romm.guardedSaveChange { Unit }
                started.complete(Unit)
                awaitCancellation()
            }
        }
        started.await()
        wait.stopWaiting()
        assertNull(result.await())
        assertEquals(false, wait.romSaveApplied)
    }

    @Test fun playNowRacingAFinishedSyncThatReplacedSaysRommsSaveIsInPlace() = runBlocking {
        var applied = 0
        var finishedPlain = 0
        val wait = LaunchSyncWait(onRomSaveApplied = { applied++ }, onSyncFinished = { finishedPlain++ })
        val result = boundedLaunchSync(wait, 60_000) {
            app.foldcade.romm.guardedSaveReplace { markReplaced -> markReplaced() }
            // A is pressed just as the sync returns: both the result and the stop are ready.
            wait.stopWaiting()
            "synced"
        }
        assertEquals("synced", result)
        assertTrue(wait.romSaveApplied)
        assertEquals(1, applied)
        assertEquals(0, finishedPlain)
    }

    @Test fun playNowRacingAFinishedSyncWithNoReplaceLeavesNothingToSyncLater() = runBlocking {
        var applied = 0
        var finishedPlain = 0
        val wait = LaunchSyncWait(onRomSaveApplied = { applied++ }, onSyncFinished = { finishedPlain++ })
        val result = boundedLaunchSync(wait, 60_000) {
            wait.stopWaiting()
            "synced"
        }
        assertEquals("synced", result)
        assertEquals(false, wait.romSaveApplied)
        assertEquals(0, applied)
        assertEquals(1, finishedPlain)
    }
}
