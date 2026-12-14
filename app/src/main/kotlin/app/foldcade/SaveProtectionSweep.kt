package app.foldcade

import app.foldcade.language.LocationFact
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Home passes run one at a time. A launch queued during a probe gets the save flow before the next probe. */
internal class SaveProtectionSweep(private val saveFlow: Mutex) {
    private val sweeps = Mutex()
    private val readings = mutableMapOf<String, LocationFact>()

    /** True for a whole pass, including the gaps where the save flow is free. */
    val running: Boolean get() = sweeps.isLocked

    /** Caller holds saveFlow. A gate or repair supersedes any reading already staged for Home. */
    fun published(locations: Map<String, LocationFact>) {
        readings.putAll(locations)
    }

    suspend fun <T> refresh(
        players: suspend () -> Map<String, T>,
        probe: suspend (T) -> LocationFact?,
        publish: suspend (Map<String, LocationFact>) -> Unit,
        receipts: suspend () -> Unit,
    ) = sweeps.withLock {
        // Start empty even after cancellation. A full pass drops uninstalled and unreadable locations.
        saveFlow.withLock { readings.clear() }
        for ((key, player) in players()) {
            saveFlow.withLock {
                // A gate checks one game. Home still needs to consider known saves for the entire folder.
                probe(player)?.let { readings[key] = it }
            }
        }
        saveFlow.withLock { publish(readings.toMap()) }
        receipts()
    }
}
