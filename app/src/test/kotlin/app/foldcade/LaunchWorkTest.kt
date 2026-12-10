package app.foldcade

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchWorkTest {
    @Test
    fun cancellationFromEitherDisplayStopsWorkAndInvalidatesLateResults() = runBlocking {
        val work = LaunchWork()
        val top = work.begin()
        val started = CompletableDeferred<Unit>()
        var delivered = false
        val download = launch {
            started.complete(Unit)
            CompletableDeferred<Unit>().await()
            delivered = true
        }
        work.job = download
        work.retroArchCore = PreparedRetroArchCore("com.retroarch.aarch64", app.foldcade.plugins.retroarch.Core("gambatte", "Gambatte"), java.io.File("core.so"))
        started.await()
        // The bottom activity uses this same coordinator when B or a shoulder is pressed.
        work.cancel()
        download.join()
        assertTrue(download.isCancelled)
        assertFalse(delivered)
        assertFalse(work.current(top))
        assertFalse(work.active)
        org.junit.Assert.assertNull(work.retroArchCore)

        val next = work.begin()
        work.job = launch { CompletableDeferred<Unit>().await() }
        val replacement = work.begin()
        assertFalse(work.current(next))
        assertTrue(work.current(replacement))
    }

    @Test
    fun destroyingTheStarterCancelsOnlyItsLaunch() = runBlocking {
        val work = LaunchWork()
        val first = work.begin()
        val second = work.begin()
        cancelLaunchIfOwned(work, first)
        assertTrue(work.current(second))

        val started = CompletableDeferred<Unit>()
        var delivered = false
        val download = launch {
            started.complete(Unit)
            CompletableDeferred<Unit>().await()
            delivered = true
        }
        work.job = download
        started.await()
        cancelLaunchIfOwned(work, second)
        download.join()
        assertFalse(delivered)
        assertTrue(download.isCancelled)
        assertFalse(work.current(second))
        assertFalse(work.active)
    }

    @Test
    fun aLaunchHandedOverByPlayIsPendingAtOnceSoAPressOnItsTileWaits() = runBlocking {
        // Play on a finished Fix page hands the held launch straight to launchBackendGame, which begins it for the tile
        // and sets its job before returning. From then on a press on that tile finds it pending and waits.
        val work = LaunchWork()
        assertFalse(work.pending("wiiu:65"))
        work.begin("wiiu:65")
        val launch = launch { CompletableDeferred<Unit>().await() }
        work.job = launch
        assertTrue(work.pending("wiiu:65"))
        assertFalse(work.pending("wiiu:66"))
        // Only its own cancel (B on the launch) ends it; then the tile starts afresh.
        work.cancel()
        launch.join()
        assertFalse(work.pending("wiiu:65"))
    }
}

