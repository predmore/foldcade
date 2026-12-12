package app.foldcade

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LatestLoadTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Test fun theLatestLoadPaintsFromInsideAnotherContextAsThePageDoes() = runBlocking {
        val loads = LatestLoad()
        val painted = CompletableDeferred<Boolean>()
        // The Saves page paints from withContext(Main), whose job is not the load's own.
        loads.start(scope) { stillLatest -> painted.complete(withContext(Dispatchers.IO) { stillLatest() }) }.join()
        assertTrue(painted.await())
    }

    @Test fun anOverlappingLoadIsCancelledAndCanNoLongerPaint() = runBlocking {
        val loads = LatestLoad()
        val painted = mutableListOf<String>()
        val firstListed = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        // The first load lists slowly, as a weak link would.
        val first = loads.start(scope) { stillLatest ->
            firstListed.complete(Unit)
            try { release.await() } finally {
                if (withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { stillLatest() }) synchronized(painted) { painted += "first" }
            }
        }
        firstListed.await()
        // Try again, or the network coming back, starts a second load while the first still waits.
        val second = loads.start(scope) { stillLatest ->
            if (withContext(Dispatchers.IO) { stillLatest() }) synchronized(painted) { painted += "second" }
        }
        second.join()
        release.complete(Unit)
        first.join()
        assertTrue(first.isCancelled)
        assertFalse(loads.isLatest(first))
        assertTrue(loads.isLatest(second))
        assertEquals(listOf("second"), painted)
    }

    @Test fun nothingIsLatestBeforeALoadStarts() {
        assertFalse(LatestLoad().isLatest(null))
        assertFalse(LatestLoad().isLatest(Job()))
    }
}
