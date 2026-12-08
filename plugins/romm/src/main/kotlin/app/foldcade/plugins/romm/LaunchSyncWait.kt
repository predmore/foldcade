package app.foldcade.plugins.romm

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import app.foldcade.romm.SaveApplyFence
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
    /** The wait was cut after RomM's save had already replaced the slot. Called off the main thread. */
    private val onRomSaveApplied: () -> Unit = {},
    /** Play now was pressed, but the whole sync had already finished with no replace. Called off the main thread. */
    private val onSyncFinished: () -> Unit = {},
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

    /** Set when a cut came after RomM's save was already in the slot: the launch plays RomM's save, not the device's. */
    @Volatile var romSaveApplied = false
        private set

    /** The sync finished with no replace although the player had pressed Play now: nothing waits to sync. */
    fun noteSyncFinished() {
        onSyncFinished()
    }

    /** Called by the library when a cut came after RomM's save was already in the slot. */
    fun noteRomSaveApplied() {
        romSaveApplied = true
        onRomSaveApplied()
    }
}

/**
 * [sync] for a launch, at most [limitMs], or until [wait] says the player stopped waiting.
 * Null when it was cut short. The launch does not wait for a cut sync to wind down (a connect stuck
 * on a dead server only gives up at its own timeout, 15 s on the Thor), but it closes the sync's
 * [SaveApplyFence] first: from then on the sync changes no local save, ledger entry or trash copy,
 * so the saves the launch places next are the ones the player keeps. A change already under way
 * finishes before the fence closes; it is a local write, never a network wait.
 */
internal suspend fun <T : Any> boundedLaunchSync(wait: LaunchSyncWait?, limitMs: Long, sync: suspend () -> T): T? {
    if (wait?.stopped == true) return null
    wait?.waiting(true)
    val fence = SaveApplyFence()
    // Not a child of this launch, so cutting it short never waits for it to finish cancelling.
    val work = CoroutineScope(currentCoroutineContext().minusKey(Job) + fence).async { sync() }
    var finished = false
    try {
        var result = withTimeoutOrNull(limitMs) {
            if (wait == null) return@withTimeoutOrNull work.await()
            select<T?> {
                work.onAwait { it }
                wait.stopSignal.onAwait { null }
            }
        }
        // A stop that arrived with the sync already done: the whole sync stands, so the launch uses it.
        if (result == null && work.isCompleted && !work.isCancelled) result = runCatching { work.await() }.getOrNull()
        finished = result != null
        if (finished && wait?.stopped == true) {
            // Play now raced a sync that had already finished: the launch uses the whole sync, so it says
            // what that did. A replace means RomM's save is in place; otherwise the saves are simply synced.
            if (fence.replacedSave) wait.noteRomSaveApplied() else wait.noteSyncFinished()
        }
        return result
    } finally {
        if (!finished) {
            fence.close()
            work.cancel()
            // A replace that was already in when the wait was cut stays: the launch must not say it kept the device's save.
            if (fence.replacedSave) wait?.noteRomSaveApplied()
        }
        wait?.waiting(false)
    }
}
