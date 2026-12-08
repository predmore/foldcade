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
        val wait = LaunchSyncWait { seen += it }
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
        val wait = LaunchSyncWait { seen += it }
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
}
