package app.foldcade

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/** A companion resume may consume a pause while a game is still open; its actual return always checks saves. */
internal class HomeSaveReturns {
    private var paused = false

    fun notePaused() { paused = true }

    fun needsRefresh(returnedFromGame: Boolean): Boolean {
        val refresh = paused || returnedFromGame
        paused = false
        return refresh
    }
}

/** Shares a recent or running folder walk between both Home activities. Reload bypasses the limit. */
internal class FolderRefreshes(
    private val scope: CoroutineScope,
    private val intervalMillis: Long,
    private val now: () -> Long,
) {
    private var lastStarted: Long? = null
    private var running: Job? = null
    private var reporting: Job? = null
    private var followUp: Job? = null

    @Synchronized
    fun quietly(force: Boolean = false, start: () -> Job): Job {
        followUp?.takeIf { !it.isCompleted }?.let { return it }
        running?.let { job ->
            if (!job.isCompleted) {
                if (!force) return job
                // Several forces during this walk share one pass after it. If a reload
                // replaces it meanwhile, wait for that walk too before starting ours.
                return scope.launch(start = CoroutineStart.LAZY) {
                    while (true) {
                        val (pass, started) = synchronized(this@FolderRefreshes) {
                            running?.takeIf { !it.isCompleted }?.let { it to false } ?: run {
                                followUp = null
                                record(start()) to true
                            }
                        }
                        pass.join()
                        if (started) break
                    }
                }.also { followUp = it; it.start() }
            }
            if (!force && now() - (lastStarted ?: 0) < intervalMillis) return job
        }
        return record(start())
    }

    @Synchronized
    fun record(job: Job, report: Job? = null): Job {
        lastStarted = now()
        running = job
        // A quiet walk keeps the published catalog available while it looks for changes.
        if (report != null) reporting = report
        return job
    }

    /** Wait for the current folder catalog, even if a reload superseded the one we joined. */
    suspend fun awaitReport() = awaitCurrentReport { synchronized(this) { reporting } }
}

/** A superseded read can finish without publishing. Wait for its replacement as well. */
internal suspend fun awaitCurrentReport(current: () -> Job?) {
    while (true) {
        val report = current() ?: return
        report.join()
        if (current() === report) return
    }
}

/**
 * One discovery and health read for both screens. Main thread only. A changed grant or
 * configuration requests another pass after the current one; ordinary duplicate resumes join it.
 * Checking stays true through the last pass, including while plugin entries are still loading.
 * [read]'s `followed` says whether another pass is already due after this one, so work that pass
 * repeats can wait for it. It is false in the last pass.
 */
internal class SaveRefreshes(
    private val scope: CoroutineScope,
    private val checking: (Boolean) -> Unit,
    private val read: suspend (discover: Boolean, followed: () -> Boolean) -> Unit,
) {
    private var running: Deferred<Unit>? = null
    private var pending = false
    private var discovery = false
    private var discovering = false

    // The device worker records each write even if the launch waiting for its reply was cancelled.
    // Only a pass that started with that exact generation can acknowledge it.
    private val changedSlots = ConcurrentHashMap<String, Any>()

    fun slotChanged(pkg: String) { changedSlots[pkg] = Any() }

    suspend fun awaitSlot(pkg: String?, timeoutMillis: Long = 2_000): Boolean {
        if (pkg == null || !changedSlots.containsKey(pkg)) return true
        try {
            withTimeoutOrNull(timeoutMillis) { request(discover = false).await() }
        } catch (_: Exception) {
            // A failed or independently cancelled read leaves the slot pending. Respect launch cancellation.
            currentCoroutineContext().ensureActive()
        }
        return !changedSlots.containsKey(pkg)
    }

    fun request(discover: Boolean, changed: Boolean = true): Deferred<Unit> {
        val current = running?.takeIf { it.isActive }
        if (current != null) {
            if (changed || (discover && !discovering)) {
                pending = true
                discovery = discovery || discover
            }
            return current
        }
        discovery = discover
        checking(true)
        return scope.async(start = CoroutineStart.LAZY) {
            try {
                do {
                    pending = false
                    discovering = discovery
                    discovery = false
                    val slots = HashMap(changedSlots)
                    read(discovering) { pending }
                    slots.forEach { (pkg, generation) -> changedSlots.remove(pkg, generation) }
                } while (pending)
            } finally {
                checking(false)
            }
        }.also { running = it; it.start() }
    }
}
