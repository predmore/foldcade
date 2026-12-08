package app.foldcade

/**
 * Timings for one launch, from the press to the player's start, written to logcat under
 * `FoldcadeLaunch` so a slow start can be split into Foldcade's own work and the player's boot.
 * Pure Kotlin: the app installs the Android log as [sink]; tests leave it quiet.
 */
internal object LaunchTrace {
    @Volatile var sink: ((String) -> Unit)? = null
    @Volatile var clock: () -> Long = { System.nanoTime() / 1_000_000L }

    @Volatile private var startedAt = 0L
    @Volatile private var label = ""

    fun begin(what: String) {
        startedAt = clock()
        label = what
        sink?.invoke("+0ms press $what")
    }

    fun mark(step: String) {
        val sink = sink ?: return
        if (startedAt == 0L) return
        sink("+${clock() - startedAt}ms $step [$label]")
    }

    /** Times [block] as [step], with its start and end marked. */
    suspend fun <T> span(step: String, block: suspend () -> T): T {
        if (sink == null || startedAt == 0L) return block()
        val from = clock()
        mark("$step start")
        try {
            return block()
        } finally {
            mark("$step end (${clock() - from}ms)")
        }
    }
}
