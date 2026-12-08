package app.foldcade.plugins.romm

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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
 * Null when it was cut short; a cut-short sync leaves files whole, since each write is a rename.
 */
internal suspend fun <T : Any> boundedLaunchSync(wait: LaunchSyncWait?, limitMs: Long, sync: suspend () -> T): T? {
    if (wait?.stopped == true) return null
    wait?.waiting(true)
    try {
        return withTimeoutOrNull(limitMs) {
            if (wait == null) return@withTimeoutOrNull sync()
            coroutineScope {
                val work = async { sync() }
                select<T?> {
                    work.onAwait { it }
                    wait.stopSignal.onAwait {
                        work.cancel()
                        null
                    }
                }
            }
        }
    } finally {
        wait?.waiting(false)
    }
}
