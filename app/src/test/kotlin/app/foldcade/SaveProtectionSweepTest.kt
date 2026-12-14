package app.foldcade

import app.foldcade.language.FolderRef
import app.foldcade.language.LocationFact
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SaveProtectionSweepTest {
    private val flow = ObservableMutex()
    private val sweep = SaveProtectionSweep(flow)
    private val old = LocationFact.Bound(FolderRef("old", "Before launch"))
    private val fresh = LocationFact.Bound(FolderRef("new", "At launch"))

    @Test fun queuedLaunchRunsAfterOneProbeAndItsReadingSurvivesFullPublication() = runBlocking {
        val events = mutableListOf<String>()
        val release = CompletableDeferred<Unit>()
        val home = launch(start = CoroutineStart.UNDISPATCHED) {
            sweep.refresh(
                players = { listOf("first", "second", "third").associateWith { it } },
                probe = {
                    events.add(it)
                    if (it == "first") release.await()
                    old
                },
                publish = {
                    assertEquals(mapOf("first" to fresh, "second" to old, "third" to old), it)
                    events.add("published")
                },
                receipts = {},
            )
        }
        val launch = launch(start = CoroutineStart.UNDISPATCHED) {
            flow.withLock {
                events.add("launch")
                sweep.published(mapOf("first" to fresh))
            }
        }
        assertFalse(launch.isCompleted)
        release.complete(Unit)
        home.join()
        launch.join()
        assertEquals(listOf("first", "launch", "second", "third", "published"), events)
    }

    @Test fun readBackFinishesBeforeLaunchAndAnInconclusiveProbeKeepsTheGate() = runBlocking {
        val events = mutableListOf<String>()
        val finishProbe = CompletableDeferred<Unit>()
        val finishReturn = CompletableDeferred<Unit>()
        val home = launch(start = CoroutineStart.UNDISPATCHED) {
            sweep.refresh(
                players = { mapOf("first" to "first", "game" to "game") },
                probe = {
                    events.add(it)
                    finishProbe.await()
                    if (it == "first") old else null
                },
                publish = { assertEquals(fresh, it["game"]) },
                receipts = {},
            )
        }
        val readBack = launch(start = CoroutineStart.UNDISPATCHED) {
            flow.withLock {
                finishReturn.await()
                events.add("read back")
                sweep.published(mapOf("game" to old))
            }
        }
        val launch = launch(start = CoroutineStart.UNDISPATCHED) {
            flow.withLock {
                events.add("launch")
                sweep.published(mapOf("game" to fresh))
            }
        }
        finishProbe.complete(Unit)
        finishReturn.complete(Unit)
        readBack.join()
        launch.join()
        home.join()
        assertEquals(listOf("first", "read back", "launch", "game"), events)
    }

    @Test fun cancelledPassCannotKeepAnUninstalledOrUnreadableLocationAlive() = runBlocking {
        val stop = CompletableDeferred<Unit>()
        val home = launch(start = CoroutineStart.UNDISPATCHED) {
            sweep.refresh(
                players = { mapOf("gone" to "gone", "bound" to "bound", "last" to "last") },
                probe = { if (it == "last") stop.await(); old },
                publish = { error("Cancelled sweep published") },
                receipts = {},
            )
        }
        home.cancelAndJoin()
        sweep.refresh(
            players = { mapOf("bound" to "bound") },
            probe = { null },
            publish = { assertEquals(emptyMap<String, LocationFact>(), it) },
            receipts = {},
        )
    }

    @Test fun aPassCountsAsRunningInTheGapsWhereTheSaveFlowIsFree() = runBlocking {
        val inGap = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        assertFalse(sweep.running)
        val home = launch(start = CoroutineStart.UNDISPATCHED) {
            sweep.refresh(
                players = { mapOf("first" to "first") },
                probe = { old },
                publish = {},
                // Receipts run after the last probe, with the save flow free.
                receipts = { inGap.complete(Unit); finish.await() },
            )
        }
        inGap.await()
        assertFalse(flow.isLocked)
        assertTrue(sweep.running)
        finish.complete(Unit)
        home.join()
        assertFalse(sweep.running)
    }
}
