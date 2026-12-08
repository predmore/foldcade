package app.foldcade.plugins.romm

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A launch waiting on RomM's save sync, carried in the launch's coroutine context. The library
 * says while it waits on the server ([onWaiting]); the player may stop waiting ([stopWaiting]),
 * which ends the wait exactly as its time limit does: the local saves are placed and stay
 * unsynced until RomM answers.
 */
class LaunchSyncWait(
    /** True while the launch waits on RomM, false once it stops. Called off the main thread. */
    private val onWaiting: (Boolean) -> Unit = {},
) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<LaunchSyncWait>

    private val stop = CompletableDeferred<Unit>()

    /** The player chose to start without waiting any longer. */
    fun stopWaiting() {
        stop.complete(Unit)
    }

    val stopped: Boolean get() = stop.isCompleted

    /** The library is waiting on its server for this launch ([now]), or no longer is. */
    fun waiting(now: Boolean) = onWaiting(now)

    internal val stopSignal: CompletableDeferred<Unit> get() = stop
}

/**
 * [sync] for a launch, at most [limitMs], or until [wait] says the player stopped waiting.
 * Null when it was cut short. The sync is cancelled then, as the time limit always did, but the
 * launch does not wait for it to wind down: a connect or token read stuck on a dead server only
 * notices at its own timeout, well past the limit (15 s measured on the Thor). A cut-short sync
 * leaves files whole, since each write is a rename, and holds the ROM's lock until it ends.
 */
internal suspend fun <T : Any> boundedLaunchSync(wait: LaunchSyncWait?, limitMs: Long, sync: suspend () -> T): T? {
    if (wait?.stopped == true) return null
    wait?.waiting(true)
    // Not a child of this launch, so cutting it short never waits for it to finish cancelling.
    val work = CoroutineScope(currentCoroutineContext().minusKey(Job)).async { sync() }
    try {
        return withTimeoutOrNull(limitMs) {
            if (wait == null) return@withTimeoutOrNull work.await()
            select<T?> {
                work.onAwait { it }
                wait.stopSignal.onAwait { null }
            }
        }
    } finally {
        if (!work.isCompleted) work.cancel()
        wait?.waiting(false)
    }
}
