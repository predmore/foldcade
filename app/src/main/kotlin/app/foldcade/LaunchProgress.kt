package app.foldcade

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.foldcade.language.LaunchStatus
import app.foldcade.language.LaunchStep
import app.foldcade.plugins.romm.LaunchSyncWait

/**
 * What the launch under way is doing, for the hero and the picker's keys, from the press to the
 * player's start. Steps may be reported from any thread; the state changes on the main thread.
 * [visible] decides whether anything is shown: only a launch with work still running, and not
 * for a start fast enough that a card would only flash.
 */
internal class LaunchProgress(
    private val post: (() -> Unit) -> Unit,
    private val postDelayed: (Long, () -> Unit) -> Unit,
    private val now: () -> Long,
) {
    var status: LaunchStatus? by mutableStateOf(null)
        private set

    /** When the current launch began, for the short grace before anything shows. */
    private var startedAt = 0L

    /** The current launch's wait on the library's save sync, which A can end. */
    private var syncWait: LaunchSyncWait? = null

    /** Each begin or end bumps this, so a late step or delayed offer from an older launch is dropped. */
    @Volatile private var generation = 0

    /** Bumped when the grace passes, so [visible] reads again without polling. */
    private var graceTick by mutableStateOf(0)

    /** A launch of [tileId], named [title], starts now. Main thread. */
    fun begin(tileId: String, title: String) {
        generation += 1
        // An older launch's wait is not stopped here: cancelling that launch ends it, and only that.
        syncWait = null
        onServer = false
        serverWait += 1
        startedAt = now()
        status = LaunchStatus(tileId, title)
        val ticket = generation
        postDelayed(SHOW_AFTER_MS) { if (ticket == generation) graceTick += 1 }
    }

    /**
     * [begin], unless this is the same launch of [tileId] carrying on after a wait of its own (a folder
     * or core check, startup save preparation). Its line and grace then stand. A launch already handed
     * to its player, or one whose save check was skipped, starts afresh: that is a new start. Main thread.
     */
    fun carryOn(tileId: String, title: String) {
        val current = status
        if (current != null && current.tileId == tileId && !current.skipped && !current.romSaveApplied &&
            current.step != LaunchStep.Opening) return
        begin(tileId, title)
    }

    /** The Home screens now resumed, by identity. Both read and write this state. Main thread. */
    private val resumedHomes = mutableSetOf<Int>()

    fun homeResumed(home: Int) {
        resumedHomes += home
    }

    /**
     * A Home screen paused. An opening player has taken the screens only once no Home is still in
     * front: on two screens the other one stays up, and keeps ignoring A and B until it pauses too
     * or the opening hold ends. Main thread.
     */
    fun homePaused(home: Int) {
        resumedHomes -= home
        if (status?.step == LaunchStep.Opening && resumedHomes.isEmpty()) end()
    }

    /** Main thread. Nothing is shown for the launch any more: it started, failed, asked something or was cancelled. */
    fun end() {
        generation += 1
        syncWait = null
        status = null
    }

    /** [step] for the launch of [tileId], or the current one. Any thread. */
    fun step(step: LaunchStep, playerName: String? = null, tileId: String? = null, syncOff: Boolean = false) {
        // The launch this step belongs to: one that ended or was replaced before the post runs is left alone.
        val ticket = generation
        post {
            if (ticket != generation) return@post
            val current = status ?: return@post
            if (tileId != null && tileId != current.tileId) return@post
            // A save check that fell back to local saves stays said through Opening.
            status = current.copy(step = step, syncOff = syncOff, playerName = playerName ?: current.playerName,
                slowSaves = current.slowSaves && step == LaunchStep.CheckingSaves)
            if (step == LaunchStep.Opening) {
                // The player's window takes the screen within moments; if it never does, the card goes anyway.
                postDelayed(OPENING_HOLD_MS) { if (ticket == generation) end() }
            }
        }
    }

    /**
     * The wait a launch's save sync runs under. While the library waits on its server, a launch
     * that has waited [PLAY_NOW_AFTER_MS] offers A to start now. Any thread.
     */
    fun newSyncWait(): LaunchSyncWait {
        var wait: LaunchSyncWait? = null
        wait = LaunchSyncWait(onRomSaveApplied = {
            post {
                // Said only for this launch's own wait; the line then never claims the device's save.
                if (syncWait === wait) status?.let { status = it.copy(romSaveApplied = true, slowSaves = false) }
            }
        }, onSyncFinished = {
            post {
                // Play now raced a sync that had already finished: nothing is left to sync later.
                if (syncWait === wait) status?.let { status = it.copy(skipped = false, slowSaves = false) }
            }
        }, onWaiting = { waiting ->
            post {
                if (syncWait !== wait) return@post
                // Each start or end of a server wait ends the one before, so a timer armed for an
                // earlier wait never offers Play now once the server has answered.
                serverWait += 1
                onServer = waiting
                val current = status ?: return@post
                if (!waiting) {
                    if (current.slowSaves) status = current.copy(slowSaves = false)
                    return@post
                }
                val ticket = serverWait
                postDelayed(PLAY_NOW_AFTER_MS) {
                    val later = status ?: return@postDelayed
                    if (ticket == serverWait && onServer && syncWait === wait && wait?.stopped == false &&
                        later.step == LaunchStep.CheckingSaves) {
                        status = later.copy(slowSaves = true)
                    }
                }
            }
        })
        post {
            syncWait = wait
            serverWait += 1
            onServer = false
        }
        return wait
    }

    /** Counts the library's server waits, so only the current one's timer counts. Main thread. */
    private var serverWait = 0

    /** True while the library is waiting on its server for the current launch. Main thread. */
    private var onServer = false

    /** A while A is offered: stop waiting for the library and start with the saves on this device. Main thread. */
    fun playNow(): Boolean {
        val current = status ?: return false
        if (!current.offersPlayNow || !onServer) return false
        val wait = syncWait ?: return false
        wait.stopWaiting()
        status = current.copy(skipped = true, slowSaves = false)
        return true
    }

    /** True when the hero and the keys should say what the launch is doing. Read in composition. */
    fun visible(workRunning: Boolean): Boolean {
        graceTick
        val current = status ?: return false
        if (current.step == LaunchStep.Opening) return now() - startedAt >= SHOW_AFTER_MS || current.skipped || current.syncOff
        return workRunning && now() - startedAt >= SHOW_AFTER_MS
    }

    companion object {
        /** A start this quick shows nothing: the game's own art is already on the way. */
        const val SHOW_AFTER_MS = 350L

        /** How long the library may keep a launch waiting before A offers to start without it. */
        const val PLAY_NOW_AFTER_MS = 2_500L

        /** At most this long on Opening; the player's window normally pauses Home well before. */
        const val OPENING_HOLD_MS = 4_000L
    }
}
