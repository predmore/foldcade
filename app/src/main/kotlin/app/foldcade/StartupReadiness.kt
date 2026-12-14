package app.foldcade

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** A failed startup attempt must not poison later launch, sync or recovery requests. */
internal suspend fun prepareStartup(
    vararg ready: CompletableDeferred<Unit>,
    onFailure: (Exception) -> Unit,
    prepare: suspend () -> Unit,
) {
    try {
        prepare()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        onFailure(failure)
    } finally {
        ready.forEach { it.complete(Unit) }
    }
}

/** RomM itself awaits the bindings before it can publish the saved catalog. Only consumers
 * that need the joined games wait for both, independently of Home's receipt pass. */
internal class SavePreparationReadiness(private val bindings: Deferred<Unit>) {
    private val startupCatalog = CompletableDeferred<Unit>()
    @Volatile private var current: Job? = null

    init {
        // Startup can fail before scheduling a catalog read.
        bindings.invokeOnCompletion { if (current == null) startupCatalog.complete(Unit) }
    }

    /** Register before cancelling the preceding sync, whose completion may run immediately. */
    fun beginReport(): CompletableDeferred<Unit> {
        val report = CompletableDeferred<Unit>()
        current = report
        report.invokeOnCompletion { if (current === report) startupCatalog.complete(Unit) }
        return report
    }

    private val recovered = CompletableDeferred<Unit>()
    private var recoveryStarted = false

    /** Called on Main by both Homes. A cancelled launch or destroyed Home must not cancel recovery. */
    fun startRecovery(scope: CoroutineScope, recover: suspend () -> Unit) {
        if (recoveryStarted) return
        recoveryStarted = true
        scope.launch {
            bindings.await()
            // Stored returns already identify their library and game. Only launches need the catalog join.
            perfMark("save-recovery-start")
            try {
                recover()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                // A read-back that throws leaves its pending record as it was, for the next start or launch;
                // it must not stop every game from starting, nor crash Foldcade at each start.
                android.util.Log.w("Foldcade", "startup save recovery failed", failure)
            } finally {
                perfMark("save-recovery-end")
                recovered.complete(Unit)
            }
        }
    }

    val recoveryDone: Boolean get() = recovered.isCompleted
    val ready: Boolean get() = recoveryDone && startupCatalog.isCompleted

    suspend fun await() {
        bindings.await()
        startupCatalog.await()
        recovered.await()
    }

    suspend fun awaitStorage() {
        bindings.await()
        awaitCurrentReport { current }
    }
}

internal suspend fun prepareStartupSaves(
    folders: Deferred<Unit>,
    launchReady: CompletableDeferred<Unit>,
    initialSaveRefresh: Deferred<Unit>,
    prepareLibraries: suspend () -> Unit,
    refreshHealth: () -> Unit,
) {
    perfMark("save-prepare-start")
    folders.await()
    perfMark("save-folders-ready")
    prepareLibraries()
    launchReady.complete(Unit)
    perfMark("save-launch-ready")
    refreshHealth()
    perfMark("save-health-scheduled")
    initialSaveRefresh.await()
    perfMark("save-prepare-end")
}
