package app.foldcade.romm

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Lets a sync be cut short with a guarantee: once [close] returns, the sync carrying this fence in
 * its coroutine context changes no local save, trash copy, ledger entry or conflict record. A launch
 * that stopped waiting for RomM may already have placed the saves on the device, so a late write
 * would put the store ahead of what the player is using.
 *
 * Every local change a sync makes goes through [guarded]. [close] waits only for a change already
 * under way, a local file write, never for the network.
 */
class SaveApplyFence internal constructor(
    /** Runs after each change, outside the lock. Tests close the fence here to cut a sync between two changes. */
    private val afterChange: (SaveApplyFence) -> Unit,
) : AbstractCoroutineContextElement(Key) {
    constructor() : this({})

    companion object Key : CoroutineContext.Key<SaveApplyFence>

    private val lock = Any()
    private var closed = false
    private var replaced = false

    /** True once a change that replaced or removed a save in its slot went in. Read after [close]. */
    val replacedSave: Boolean get() = synchronized(lock) { replaced }

    /** No change starts after this returns, and none is still running. */
    fun close() {
        synchronized(lock) { closed = true }
    }

    val isClosed: Boolean get() = synchronized(lock) { closed }

    internal fun <T> guard(replacesSave: Boolean, change: () -> T): T = synchronized(lock) {
        if (closed) throw kotlinx.coroutines.CancellationException("The sync was cut short; nothing more is written")
        change().also { if (replacesSave) replaced = true }
    }.also { afterChange(this) }
}

/**
 * Runs [change], a local write of a sync, only while the sync is still wanted: not cancelled, and
 * its [SaveApplyFence], when it has one, not closed. Throws [kotlinx.coroutines.CancellationException] otherwise.
 */
suspend fun <T> guardedSaveChange(replacesSave: Boolean = false, change: () -> T): T {
    val context = currentCoroutineContext()
    context.ensureActive()
    val fence = context[SaveApplyFence] ?: return change()
    return fence.guard(replacesSave, change)
}
