package app.foldcade

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchWorkTest {
    @Test fun savePromptsReleaseStoppedDownloadsAndOnlyResumeTheCurrentLaunch() = runBlocking {
        val work = LaunchWork()
        val ticket = work.begin()
        var ended = 0
        val launch = SaveLaunchContinuation.Launch("player")
        val cancel = SaveLaunchContinuation.Cancel
        assertEquals(launch, work.awaitSaveOffer(ticket, { ended++ }) { launch })
        assertEquals(0, ended)
        assertEquals(cancel, work.awaitSaveOffer(ticket, { ended++ }) { cancel })
        assertEquals(1, ended)
        assertEquals(cancel, work.awaitSaveOffer(ticket, { ended++ }) { work.begin(); launch })
        assertEquals(2, ended)
        assertEquals(cancel, work.awaitSaveOffer(ticket, { ended++ }) { error("stale prompt") })
        assertEquals(3, ended)
    }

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

    @Test
    fun aPressALibraryLaunchKeepsGoingThroughNeverRetargetsIt() = runBlocking {
        // A library launch for one game is working; it opens on the top screen.
        val work = LaunchWork()
        work.begin()
        val inFlight = launch { CompletableDeferred<Unit>().await() }
        work.job = inFlight
        var screen = "top"
        // X on a different game: it asks for the other screen. Its library path finds the launch working and keeps it.
        var seenByStart: String? = null
        val started = work.press(aim = {
            val before = screen
            screen = "bottom"
            ({ screen = before })
        }) {
            seenByStart = screen
            if (work.active) work.keepGoing()
        }
        assertFalse(started)
        assertEquals("bottom", seenByStart)
        // The launch in flight still opens where its own press asked.
        assertEquals("top", screen)
        assertTrue(work.active)
        inFlight.cancel()
    }

    @Test
    fun aPressThatTakesOverTheLaunchKeepsItsAim() = runBlocking {
        val work = LaunchWork()
        work.begin()
        work.job = launch { CompletableDeferred<Unit>().await() }
        var screen = "top"
        // A local game, a core or folder check, or anything else that begins its own launch takes over.
        val started = work.press(aim = {
            val before = screen
            screen = "bottom"
            ({ screen = before })
        }) {
            work.begin()
            work.job = launch { CompletableDeferred<Unit>().await() }
        }
        assertTrue(started)
        assertEquals("bottom", screen)
        work.cancel()
    }

    @Test
    fun aLaunchThatKeptGoingOutsideAPressDoesNotSwallowTheNextOne() = runBlocking {
        // A restart after a folder or core check comes back to the library path on its own, with no press,
        // while a launch is working.
        val work = LaunchWork()
        work.begin()
        val inFlight = launch { CompletableDeferred<Unit>().await() }
        work.job = inFlight
        work.keepGoing()
        var screen = "top"
        // The next press takes its own path, and nothing on it says the launch kept going.
        val started = work.press(aim = {
            screen = "bottom"
            ({ screen = "top" })
        }) {}
        assertTrue(started)
        assertEquals("bottom", screen)
        inFlight.cancel()
    }

    @Test
    fun aPressThatStartsNothingWithNoLaunchInFlightStillStands() {
        // A game being removed, say, starts nothing; with no launch working there is nothing to keep.
        val work = LaunchWork()
        var screen = "top"
        val started = work.press(aim = {
            screen = "bottom"
            ({ screen = "top" })
        }) { work.keepGoing() }
        assertTrue(started)
        assertEquals("bottom", screen)
    }

    @Test
    fun aPressThatBeganItsOwnLaunchIsNotKeptByIt() = runBlocking {
        val work = LaunchWork()
        work.begin()
        work.job = launch { CompletableDeferred<Unit>().await() }
        var screen = "top"
        val started = work.press(aim = {
            screen = "bottom"
            ({ screen = "top" })
        }) {
            work.begin()
            work.job = launch { CompletableDeferred<Unit>().await() }
            // Whatever this launch meets next is its own business, not the old launch's.
            work.keepGoing()
        }
        assertTrue(started)
        assertEquals("bottom", screen)
        work.cancel()
    }

    @Test
    fun homeAimsALaunchOnlyThroughAPressTheLaunchInFlightCanKeep() {
        val source = java.io.File("src/main/kotlin/app/foldcade/HomeActivity.kt").readText()
        val launch = source.substringAfter("is Effect.Launch ->").substringBefore("is Effect.OpenPlatform ->")
        val beforePress = launch.substringBefore("launchWork.press(")
        // Nothing points the launch at the new press before the launch in flight has had its say.
        for (field in listOf("launchScreen =", "launchSubject =", "bloomPress =")) {
            assertFalse("$field is set before the press is known to start", beforePress.contains(field))
        }
        // The ring moves only for a press that started.
        assertTrue(launch.substringAfter("if (!started) return").contains("armRestoreReveal"))
        assertFalse(launch.substringBefore("if (!started) return").contains("armRestoreReveal"))
        // Both places where a library launch keeps going say so.
        val shelf = source.substringAfter("private fun launchGame(").substringBefore("\n    private fun ")
        assertEquals(2, Regex("""launchWork\.active\) \{\s*foldcade\.launchWork\.keepGoing\(\)""").findAll(shelf).count())
        // So do the empty-shelf hint's returns, on the home grid and on the shelf.
        assertTrue(Regex("""emptyShelfHint\) \{\s*foldcade\.launchWork\.keepGoing\(\)""").containsMatchIn(shelf))
        val focused = source.substringAfter("private fun launchFocused(").substringBefore("\n    private fun ")
        assertTrue(focused.contains("takeUnless { it.emptyShelfHint } ?: return foldcade.launchWork.keepGoing()"))
        // Waiting for startup save preparation is not a return that starts nothing: it begins this press's own
        // launch (cancelling the one in flight), and its retry later reads this press's aim, so it must stand.
        val savePrep = source.substringAfter("private fun waitForSavePreparation(").substringBefore("\n    private fun ")
        assertTrue(savePrep.substringBefore("return true").contains("beginLaunch("))
        assertFalse(savePrep.contains("keepGoing"))
        assertTrue(savePrep.contains("if (foldcade.savePreparationReady) return false"))
        assertTrue(savePrep.substringBefore("then()").contains("foldcade.awaitSavePreparation()"))
        for (entry in listOf("launchGame", "playBackendGame", "launchBackendGame", "launchAndroid", "launchStandIn")) {
            val body = source.substringAfter("private fun $entry(").substringBefore("\n    private fun ")
            assertTrue(entry, body.contains("waitForSavePreparation"))
        }
        val picker = source.substringAfter("private fun changeServerSave(").substringBefore("foldcade.saveFlow.withLock")
        assertTrue(picker.contains("foldcade.awaitSavePreparation()"))
    }
}
