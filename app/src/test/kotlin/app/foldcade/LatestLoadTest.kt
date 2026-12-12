package app.foldcade

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LatestLoadTest {
    @Test fun anOverlappingLoadIsCancelledAndCanNoLongerPaint() = runBlocking {
        val loads = LatestLoad()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val painted = mutableListOf<String>()
        val firstListed = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var firstJob: Job? = null
        // The first load lists slowly, as a weak link would.
        val first = loads.start(scope) {
            firstJob = currentCoroutineContext()[Job]
            firstListed.complete(Unit)
            release.await()
            if (loads.isLatest(currentCoroutineContext()[Job])) synchronized(painted) { painted += "first" }
        }
        firstListed.await()
        // Try again, or the network coming back, starts a second load while the first still waits.
        val second = loads.start(scope) {
            if (loads.isLatest(currentCoroutineContext()[Job])) synchronized(painted) { painted += "second" }
        }
        second.join()
        release.complete(Unit)
        first.join()
        assertTrue(first.isCancelled)
        assertFalse(loads.isLatest(firstJob))
        assertTrue(loads.isLatest(second))
        assertEquals(listOf("second"), painted)
    }

    @Test fun nothingIsLatestBeforeALoadStarts() {
        assertFalse(LatestLoad().isLatest(null))
        assertFalse(LatestLoad().isLatest(Job()))
    }
}
