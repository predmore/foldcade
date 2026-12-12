package app.foldcade

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * One load at a time for a page that reloads: [start] cancels the load before it, and only the
 * latest may still paint, so a slow earlier load never lands over a newer one.
 */
internal class LatestLoad {
    @Volatile private var current: Job? = null

    @Synchronized
    fun start(scope: CoroutineScope, block: suspend CoroutineScope.() -> Unit): Job {
        current?.cancel()
        return scope.launch(block = block).also { current = it }
    }

    /** True while [job] is the newest load. A replaced load may still be running; it must not paint. */
    fun isLatest(job: Job?): Boolean = job != null && job === current
}
