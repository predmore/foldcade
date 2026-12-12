package app.foldcade

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * One load at a time for a page that reloads: [start] cancels the load before it, and only the
 * latest may still paint, so a slow earlier load never lands over a newer one.
 */
internal class LatestLoad {
    @Volatile private var current: Job? = null

    /**
     * Starts [block], cancelling the load before it. [block] gets `stillLatest`, which is true while
     * this load is the newest. Ask it, not the coroutine context: a `withContext` inside [block] runs
     * under a job of its own, which is never the load's.
     */
    @Synchronized
    fun start(scope: CoroutineScope, block: suspend CoroutineScope.(stillLatest: () -> Boolean) -> Unit): Job {
        current?.cancel()
        lateinit var job: Job
        job = scope.launch(start = CoroutineStart.LAZY) { block { job === current } }
        current = job
        job.start()
        return job
    }

    /** True while [job] is the newest load. A replaced load may still be running; it must not paint. */
    fun isLatest(job: Job?): Boolean = job != null && job === current
}
