package app.foldcade

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class StartupReadinessTest {
    @Test(timeout = 10_000) fun startupFailureBeforeCatalogSchedulingReleasesLaunches() = runBlocking {
        val bindings = CompletableDeferred<Unit>()
        val preparation = SavePreparationReadiness(bindings).also { it.startRecovery(this) {} }
        prepareStartup(bindings, onFailure = {}) { error("plugin load failed") }
        preparation.await()
        assertTrue(preparation.ready)
    }

    @Test(timeout = 10_000) fun laterCatalogRefreshesOnlyHoldStorage() = runBlocking {
        val bindings = CompletableDeferred<Unit>()
        val preparation = SavePreparationReadiness(bindings).also { it.startRecovery(this) {} }
        val obsolete = preparation.beginReport()
        bindings.complete(Unit)
        yield()
        assertTrue(preparation.recoveryDone)
        val startup = preparation.beginReport()
        obsolete.complete(Unit)
        assertFalse(preparation.ready)
        startup.complete(Unit)
        preparation.await()
        val reconnect = preparation.beginReport()
        assertTrue(preparation.ready)
        preparation.await()
        val storage = async { preparation.awaitStorage() }
        yield()
        assertFalse(storage.isCompleted)
        reconnect.complete(Unit)
        storage.await()
    }

    @Test(timeout = 10_000)
    fun launchWaitsForBindingsLibrariesAndRecoveryButNotHomeReceipts() = runBlocking {
        val folders = CompletableDeferred<Unit>()
        val publishing = CompletableDeferred<Unit>()
        val published = CompletableDeferred<Unit>()
        val launchReady = CompletableDeferred<Unit>()
        val receipts = CompletableDeferred<Unit>()
        val fullStartup = async {
            prepareStartupSaves(folders, launchReady, receipts,
                prepareLibraries = { publishing.complete(Unit); published.await() },
                refreshHealth = { check(launchReady.isCompleted) },
            )
        }
        val preparation = SavePreparationReadiness(launchReady)
        val launch = async { preparation.await() }
        yield()
        assertFalse(publishing.isCompleted)
        assertFalse(launch.isCompleted)
        folders.complete(Unit)
        publishing.await()
        assertFalse(launch.isCompleted)
        published.complete(Unit)
        yield()
        assertTrue(launchReady.isCompleted)
        // No Home yet. Storage can proceed, but launch needs the first Home's recovery.
        preparation.awaitStorage()
        assertFalse(launch.isCompleted)
        val recovered = CompletableDeferred<Unit>()
        preparation.startRecovery(this) { recovered.await() }
        preparation.startRecovery(this) { error("second Home duplicated recovery") }
        yield()
        assertFalse(launch.isCompleted)
        assertFalse(preparation.ready)
        recovered.complete(Unit)
        launch.await()
        assertTrue(preparation.ready)
        assertFalse(fullStartup.isCompleted)
        receipts.complete(Unit)
        fullStartup.await()
    }

    @Test
    fun aFailedPreparationReleasesWaitingLaunchesAndLaterSyncsNormally() = runBlocking {
        val entries = CompletableDeferred<Unit>()
        val romm = CompletableDeferred<Unit>()
        val saves = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val failure = IllegalStateException("save provider unavailable")
        val logged = mutableListOf<Exception>()
        val preparation = async {
            prepareStartup(entries, romm, saves, onFailure = { logged += it }) {
                entries.complete(Unit)
                release.await()
                throw failure
            }
        }
        val waitingLaunch = async { saves.await(); "launch" }
        yield()
        entries.await()
        assertFalse(waitingLaunch.isCompleted)
        assertFalse(romm.isCompleted)
        release.complete(Unit)
        preparation.await()
        assertEquals("launch", waitingLaunch.await())
        assertSame(failure, logged.single())
        // Later sync and launch requests also await normally; no gate is exceptional.
        listOf(entries, romm, saves).forEach { it.await(); assertFalse(it.isCancelled) }
    }

    @Test
    fun cancellationPropagatesAndStillReleasesTheStartupGates() = runBlocking {
        val ready = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        var logged = false
        var continued = false
        val preparation = launch {
            prepareStartup(ready, onFailure = { logged = true }) {
                started.complete(Unit)
                CompletableDeferred<Unit>().await()
            }
            continued = true
        }
        started.await()
        preparation.cancelAndJoin()
        assertTrue(preparation.isCancelled)
        ready.await()
        assertFalse(logged)
        assertFalse(continued)
    }
}
