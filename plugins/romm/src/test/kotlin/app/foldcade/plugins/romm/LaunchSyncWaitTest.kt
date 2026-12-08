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
        assertTrue(cancelled.isCompleted)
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
        assertTrue(cancelled.isCompleted)
        assertTrue(wait.stopped)
        assertEquals(listOf(true, false), seen)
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
