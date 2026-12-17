package app.foldcade.language

import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** The menu's immutable subject. Effects never look up the currently focused game. */
data class SavePickerTarget(val gameId: String, val libraryId: String, val remoteKey: String, val playerId: String?, val sessionId: Long = 0)

data class SavePickerSave(
    val id: String, val slot: String?, val emulator: String?, val source: String?,
    val updatedAtMillis: Long, val sizeBytes: Long, val playing: Boolean, val screenshotUri: String?,
    val backup: Boolean = false,
    val origin: SavePickerOrigin? = null,
    /** The emulator's own name, "melonDS" for RomM's "melonds". Only shown; [emulator] is what RomM keeps. */
    val emulatorLabel: String? = null,
    val folderLabel: String? = null,
    /** What this save is to the game: a slot's current save, an older version, or a kept copy. */
    val kind: SaveKind = if (backup) SaveKind.Backup else SaveKind.Current,
) {
    /** A copy kept for safety rather than one a slot plays: it rests quieter in the list. */
    val kept: Boolean get() = !playing && (kind == SaveKind.Older || kind == SaveKind.Backup || kind == SaveKind.KeptAfterConflict)

    /**
     * Only a save under Older saves and copies (an Older save, a Backup or a Kept copy) can be deleted.
     * The save played here, every slot's newest save and other apps' saves never offer it; the library checks again against a fresh listing before it deletes.
     */
    val deletable: Boolean get() = kept
}

/**
 * The plain kinds a save manager names. [Current] is a slot's newest save, [Older] a version under it,
 * [Backup] a copy Foldcade kept before replacing a save, [KeptAfterConflict] the copy it kept when two
 * saves differed, and [Unslotted] a save some other app put on RomM without a slot.
 */
enum class SaveKind { Current, Older, Backup, KeptAfterConflict, Unslotted }

/**
 * The page's order: the save being played, then each slot's current save and anyone's unslotted
 * save, newest first, then every copy kept for safety, newest first.
 */
fun managerOrder(saves: List<SavePickerSave>): List<SavePickerSave> = saves.sortedWith(
    compareBy<SavePickerSave> { if (it.playing) 0 else if (it.kept) 2 else 1 }
        .thenByDescending { it.updatedAtMillis },
)

/** Where the page's kept copies start, after the saves in use, or null when there are none or nothing comes before them. */
fun keptFrom(ordered: List<SavePickerSave>): Int? = ordered.indexOfFirst { it.kept }.takeIf { it > 0 }

data class SavePickerOrigin(val client: String?, val deviceName: String?, val thisDevice: Boolean)

data class SaveDestination(val slot: String, val emulator: String?, val source: String)

sealed interface SavePickerChoice {
    data class Play(val save: SavePickerSave) : SavePickerChoice
    data class Copy(val save: SavePickerSave, val destination: SaveDestination) : SavePickerChoice
    /** Delete an Older save, a Backup or a Kept copy from RomM for good, after a short window to undo. */
    data class Delete(val save: SavePickerSave) : SavePickerChoice
    data object Setup : SavePickerChoice
    data object ResumeStorageSync : SavePickerChoice
    /**
     * Turn the game's cleanup rule on at [keep], removing [remove] now. The page previewed exactly these.
     * [was] is the rule before it, null when it was off, so the confirm says whether it turns the rule on or changes it.
     */
    data class Cleanup(val keep: Int, val remove: List<SavePickerSave>, val was: Int? = null) : SavePickerChoice {
        val turnsOn: Boolean get() = was == null
        val changes: Boolean get() = was != null && was != keep
    }
    /** Play the game with an emulator Foldcade syncs. [from] is the one it leaves, when there is one. */
    data class UsePlayer(val choice: PlayerChoice, val from: String?, val playedHere: Boolean) : SavePickerChoice
}

data class SavePickerState(
    val target: SavePickerTarget,
    val gameLabel: String,
    val playerName: String,
    val health: SaveStatus,
    val ownSlots: List<String> = emptyList(),
    val saves: List<SavePickerSave> = emptyList(),
    /** This device's model as players call it, "Thor", for the Play confirmation. */
    val deviceName: String? = null,
    /** The status chip is 0; save rows start at 1. See [firstIndex]. */
    val index: Int = 0,
    val loading: Boolean = true,
    val error: Boolean = false,
    /** With [error]: the device has no working network, so A opens Android's Wi-Fi panel rather than trying again. */
    val offline: Boolean = false,
    val busy: Boolean = false,
    val copying: SavePickerSave? = null,
    val destinationIndex: Int = 0,
    val confirmation: SavePickerChoice? = null,
    val confirmIndex: Int = 1,
    val message: String? = null,
    val canPlay: Boolean = true,
    val restartsOpenGame: Boolean = false,
    /** How the saves can leave this device, when they can't reach RomM from here (§7.1). */
    val route: SaveRoute? = null,
    /** The game has a RomM copy. Without one there is no list to load: the card holds the route. */
    val onRomm: Boolean = true,
    val storagePickFailed: Boolean = false,
    /** A kept copy confirmed for deletion that can still be undone. RomM is not asked until the window passes. */
    val pendingDelete: SavePickerSave? = null,
    /** The undo window for [pendingDelete] has closed and RomM is being asked: it can no longer be taken back. */
    val deleteCommitted: Boolean = false,
    /** The game's cleanup rule: keep this many of Foldcade's newest Backups and Kept copies. Null is off, as every game starts. */
    val cleanupKeep: Int? = null,
    /** The last cleanup that removed copies of this game, or stopped part way. */
    val cleanupLast: SaveCleanupRun? = null,
    /** The Clean up panel, open with the rule it previews. */
    val cleanup: SaveCleanupPanel? = null,
    /** What the card says while [busy], when it's more than the usual sync: a cleanup removing copies. */
    val busyNote: String? = null,
    val pokeCloudSync: Boolean = false,
) {
    val focused: SavePickerSave? get() = copying ?: saves.getOrNull(index - 1)
    val needsRommSaveChoice: Boolean get() = (health as? SaveStatus.NotSyncing)?.needsRommSaveChoice == true
    val canResumeStorageSync: Boolean get() = needsRommSaveChoice && canPlay && ownSlots.isNotEmpty() && !loading && !error &&
        (health as? SaveStatus.NotSyncing)?.destination != NoDestinationWhy.SignedOut &&
        (!onRomm || saves.isEmpty() || storagePickFailed)
    /** The game has Backups or Kept copies a cleanup rule could keep in check. */
    val hasCleanableCopies: Boolean get() = saves.any { !it.playing && (it.kind == SaveKind.Backup || it.kind == SaveKind.KeptAfterConflict) }
    val resumeStorageSyncInCard: Boolean get() = canResumeStorageSync && (saves.isEmpty() || !onRomm)

    /**
     * Sync paused after a Storage restore, with RomM saves to choose from: focus starts on the newest of them and
     * the chip only reads, so the way back is said on the focused save's card, whichever row has focus.
     */
    val showsResumeOnCard: Boolean get() = needsRommSaveChoice && onRomm && saves.isNotEmpty() && !loading && !error

    /**
     * The status chip takes focus only while A does something there: setting up, or
     * syncing held progress. Otherwise the newest save is where the page starts, and
     * the chip is only read.
     */
    val statusActs: Boolean get() = when {
        canResumeStorageSync -> true
        routeInCard -> route?.action != null
        needsRommSaveChoice -> false
        // Device-only is said, not set up: the chip acts only when there is a way off the device.
        health is SaveStatus.DeviceOnly -> route?.action != null
        else -> health.needsAttention
    }

    /** A game RomM doesn't have: the card's centre is its route, and A presses that route's one button. */
    val routeInCard: Boolean get() = route != null && !onRomm && health !is SaveStatus.Problem

    /**
     * Nothing on RomM yet and the emulator needs setting up: the card's centre is the one way
     * on, Set up saves with A on its cap, so the head's chip only says how things are.
     */
    val setupInCard: Boolean get() = (health is SaveStatus.NotSyncing || health is SaveStatus.Problem) && saves.isEmpty() && !loading && !error && !busy && copying == null &&
        !routeInCard && !needsRommSaveChoice
    val firstIndex: Int get() = if (statusActs || saves.isEmpty()) 0 else 1

    /** [index] moved onto a row that can hold it, after the saves or the health change. */
    fun settled(): SavePickerState = copy(index = index.coerceIn(firstIndex, saves.size.coerceAtLeast(firstIndex)))
    fun destinations(): List<SaveDestination> {
        val source = copying ?: return emptyList()
        val latest = saves.sortedByDescending { it.updatedAtMillis }.filter { !it.slot.isNullOrBlank() }
            .distinctBy { it.slot }.filter { it.slot != source.slot }
            .map { SaveDestination(it.slot!!, it.emulator, SavePickerCopy.source(it)) }
        return latest + ownSlots.filter { slot -> slot != source.slot && latest.none { it.slot == slot } }
            .map { SaveDestination(it, target.playerId, playerName) }
    }
}

/**
 * The Clean up panel: which rule it shows. Its preview is [cleanupCandidates] of the page's saves at
 * [keep], so what the panel lists is exactly what a confirm removes.
 */
data class SaveCleanupPanel(val keep: Int)

/** A cleanup to run now: [saveIds] at [keep], the rule's own run when [auto]. */
data class SaveCleanupPlan(val keep: Int, val saveIds: List<String>, val auto: Boolean)

/**
 * When the cleanup rule may run in a Saves opening. By itself it runs at most once per opening, and never
 * in an opening where the player already confirmed a run or changed the rule: that run's reload, or a
 * reload after it stopped part way, must not remove copies the preview didn't list. Nothing runs while
 * the page waits for the player to choose a save, a delete can still be undone, or a game is open; a game
 * that was open when a run began doesn't use the opening up, and the run goes once the game closes.
 * Main thread only.
 */
class SaveCleanupOpenings {
    private val settled = mutableSetOf<SavePickerTarget>()
    /** Runs the player confirmed that stopped before any delete because a game was open. */
    private val confirmedWaiting = mutableMapOf<SavePickerTarget, SaveCleanupPlan>()

    /** The player confirmed a run or changed the rule in this opening: nothing runs by itself here after it. */
    fun settle(target: SavePickerTarget) {
        forgetOthers(target)
        settled += target
        confirmedWaiting.remove(target)
    }

    /**
     * What runs now on [page], if anything: a confirmed run that waited for a game to close, else the
     * rule's own run, once per opening.
     */
    fun next(page: SavePickerState, gameBusy: Boolean, deleting: Boolean): SaveCleanupPlan? {
        val target = page.target
        forgetOthers(target)
        if (gameBusy || deleting || page.needsRommSaveChoice || page.loading || page.busy || page.error || page.pendingDelete != null ||
            page.holdsCleanup) return null
        confirmedWaiting.remove(target)?.let { return it }
        val keep = page.cleanupKeep ?: return null
        if (!settled.add(target)) return null
        return cleanupCandidates(page.saves, keep).takeIf { it.isNotEmpty() }?.let { remove -> SaveCleanupPlan(keep, remove.map { it.id }, auto = true) }
    }

    /** [run] found a game open before it removed anything: it goes again once the game closes. */
    fun stoppedForGame(target: SavePickerTarget, run: SaveCleanupPlan) {
        forgetOthers(target)
        // The rule's own run gives the opening back; a confirmed run keeps exactly what the player confirmed.
        if (run.auto) settled.remove(target) else confirmedWaiting[target] = run
    }

    /** Earlier openings of the same game are over. */
    private fun forgetOthers(target: SavePickerTarget) {
        settled.removeAll { it.gameId == target.gameId && it != target }
        confirmedWaiting.keys.removeAll { it.gameId == target.gameId && it != target }
    }
}

/** A cleanup that removed [removed] copies at [at], or [partial]ly, stopping part way. */
data class SaveCleanupRun(val at: Long, val removed: Int, val partial: Boolean = false) {
    /** The log line: this run, then what it says in words after " | ". */
    fun logLine(said: String): String = "$at;$removed;${if (partial) 1 else 0} | $said"

    companion object {
        /** The run a [logLine] records, or null for a line this doesn't recognise. */
        fun parse(line: String): SaveCleanupRun? {
            val parts = line.substringBefore(" | ").split(';')
            if (parts.size != 3) return null
            val at = parts[0].toLongOrNull() ?: return null
            val removed = parts[1].toIntOrNull() ?: return null
            return SaveCleanupRun(at, removed, parts[2] == "1")
        }
    }
}

/** How many of a game's Backups and Kept copies the rule can keep. */
val SAVE_CLEANUP_CHOICES = listOf(3, 5, 10)
const val SAVE_CLEANUP_DEFAULT = 5

/**
 * What a cleanup rule keeping [keep] would remove from [saves]: Foldcade's own Backups and Kept
 * copies past the newest [keep], newest first. Nothing else is ever a candidate: not a save in use,
 * not the save played here, not an Older version (RomM keeps its own number of those, and some are
 * other devices' history), not another app's save, and not a copy hidden as a duplicate.
 */
fun cleanupCandidates(saves: List<SavePickerSave>, keep: Int): List<SavePickerSave> =
    saves.filter { !it.playing && (it.kind == SaveKind.Backup || it.kind == SaveKind.KeptAfterConflict) }
        // Ties go to the higher RomM id, compared as a number as RomM orders them: "100" is newer than "99".
        .sortedWith(compareByDescending<SavePickerSave> { it.updatedAtMillis }.thenByDescending { it.id.toLongOrNull() ?: Long.MIN_VALUE }
            .thenByDescending { it.id })
        .drop(keep.coerceAtLeast(1))

/**
 * The Clean up panel, a confirmation or Copy is open: the player is reading a list, maybe one that says
 * which copies stay, so no cleanup runs under it.
 */
val SavePickerState.holdsCleanup: Boolean get() = cleanup != null || confirmation != null || copying != null

fun applySavePicker(state: SavePickerState, meaning: Meaning): Pair<SavePickerState?, Effect?> {
    val (next, effect) = applySavePickerStep(state, meaning)
    // Closing such a screen with nothing else to do lets a cleanup held back under it go now.
    // Only a rule that is on can have a cleanup due; turning it off drops any run still waiting.
    val released = effect == null && state.holdsCleanup && next != null && !next.holdsCleanup && next.cleanupKeep != null
    return next to (effect ?: Effect.SaveCleanupDue(state.target).takeIf { released })
}

private fun applySavePickerStep(state: SavePickerState, meaning: Meaning): Pair<SavePickerState?, Effect?> {
    if (state.busy) return state to null
    val confirm = state.confirmation
    if (confirm != null) {
        return when (meaning) {
            Meaning.Back -> state.copy(confirmation = null) to null
            Meaning.MoveUp, Meaning.MoveLeft, Meaning.MoveDown, Meaning.MoveRight -> state.copy(confirmIndex = 1 - state.confirmIndex) to null
            Meaning.Activate -> if (state.confirmIndex == 1) state.copy(confirmation = null) to null else when (confirm) {
                SavePickerChoice.Setup -> state.copy(confirmation = null) to Effect.FixSavePicker(state.target)
                SavePickerChoice.ResumeStorageSync -> if (state.canResumeStorageSync)
                    state.copy(confirmation = null, busy = true, message = null) to Effect.ResumeStorageSaveSync(state.target)
                else state.copy(confirmation = null) to null
                is SavePickerChoice.Play -> if (!state.canPlay) state.copy(confirmation = null, message = SavePickerCopy.installFirst) to null
                    else state.copy(confirmation = null, busy = true, message = null) to Effect.PlayPickedSave(state.target, confirm.save.id)
                is SavePickerChoice.Copy -> state.copy(confirmation = null, busy = true, message = null) to Effect.CopyPickedSave(state.target, confirm.save.id, confirm.destination)
                is SavePickerChoice.UsePlayer -> state.copy(confirmation = null, busy = true, message = null) to Effect.UseSavePlayer(state.target, confirm.choice)
                // Nothing leaves RomM yet: the row waits out its undo window first.
                is SavePickerChoice.Cleanup -> if (confirm.remove.isEmpty())
                    state.copy(confirmation = null, cleanup = null, cleanupKeep = confirm.keep, message = SavePickerCopy.cleanupRuleOn(confirm.keep)) to
                        Effect.SetSaveCleanup(state.target, confirm.keep)
                    // The rule is on from here, whatever this first run meets, so the panel never says it's off.
                    else state.copy(confirmation = null, cleanup = null, cleanupKeep = confirm.keep, busy = true,
                        busyNote = SavePickerCopy.removing(confirm.remove.size), message = null) to
                        Effect.CleanUpSaves(state.target, confirm.keep, confirm.remove.map { it.id })
                is SavePickerChoice.Delete -> if (state.pendingDelete != null || !confirm.save.deletable) state.copy(confirmation = null) to null
                    else state.copy(confirmation = null, pendingDelete = confirm.save, message = null) to Effect.DeletePickedSave(state.target, confirm.save.id)
            }
            else -> state to null
        }
    }
    val panel = state.cleanup
    if (panel != null) {
        val at = SAVE_CLEANUP_CHOICES.indexOf(panel.keep).coerceAtLeast(0)
        return when (meaning) {
            Meaning.Back, Meaning.Menu -> state.copy(cleanup = null) to null
            // Three numbers in a ring, so a touch on the hint can reach each of them.
            Meaning.MoveLeft, Meaning.MoveUp -> state.copy(cleanup = panel.copy(keep = SAVE_CLEANUP_CHOICES[(at - 1 + SAVE_CLEANUP_CHOICES.size) % SAVE_CLEANUP_CHOICES.size])) to null
            Meaning.MoveRight, Meaning.MoveDown -> state.copy(cleanup = panel.copy(keep = SAVE_CLEANUP_CHOICES[(at + 1) % SAVE_CLEANUP_CHOICES.size])) to null
            // A asks first, Cancel focused, whether it removes copies now, turns the rule on or changes its number.
            // The rule as it already stands, with nothing to remove, has nothing to ask.
            Meaning.Activate -> {
                val remove = cleanupCandidates(state.saves, panel.keep)
                if (remove.isEmpty() && state.cleanupKeep == panel.keep) state to null
                else state.copy(confirmation = SavePickerChoice.Cleanup(panel.keep, remove, was = state.cleanupKeep),
                    confirmIndex = 1) to null
            }
            // X turns a rule that is on back off. Nothing is removed.
            Meaning.ActivateBottom -> if (state.cleanupKeep == null) state to null
                else state.copy(cleanup = null, cleanupKeep = null, message = SavePickerCopy.cleanupRuleOff) to Effect.SetSaveCleanup(state.target, null)
            else -> state to null
        }
    }
    val copying = state.copying
    if (copying != null) {
        val targets = state.destinations()
        return when (meaning) {
            Meaning.Back -> state.copy(copying = null) to null
            Meaning.MoveUp -> state.copy(destinationIndex = (state.destinationIndex - 1).coerceAtLeast(0)) to null
            Meaning.MoveDown -> state.copy(destinationIndex = (state.destinationIndex + 1).coerceAtMost((targets.size - 1).coerceAtLeast(0))) to null
            Meaning.Activate -> state.copy(confirmation = targets.getOrNull(state.destinationIndex)?.let { SavePickerChoice.Copy(copying, it) }, confirmIndex = 1) to null
            else -> state to null
        }
    }
    // While a delete waits out its window, X takes it back, and so does B, which was Cancel a moment ago:
    // leaving never deletes behind the player's back. Once RomM is being asked, the page waits for its answer.
    val pending = state.pendingDelete
    if (pending != null && state.deleteCommitted) return state to null
    if (pending != null && (meaning == Meaning.ActivateBottom || meaning == Meaning.Back))
        return state.copy(pendingDelete = null, message = SavePickerCopy.deleteUndone) to Effect.UndoPickedSaveDelete(state.target, pending.id)
    if (meaning == Meaning.Back) return null to null
    if (state.loading) return state to null
    if (state.error) return when {
        meaning != Meaning.Activate -> state to null
        // Offline, trying again finds nothing: A goes where the network is fixed, and the page reloads when it is back.
        state.offline -> state to Effect.OpenAndroidSetting(AndroidSetting.Wifi)
        else -> state.copy(loading = true, error = false, offline = false, message = null) to Effect.LoadSavePicker(state.target)
    }
    return when (meaning) {
        Meaning.MoveUp -> state.copy(index = (state.index - 1).coerceAtLeast(state.firstIndex), message = null) to null
        Meaning.MoveDown -> state.copy(index = (state.index + 1).coerceAtMost(state.saves.size), message = null) to null
        Meaning.Activate -> if (pending != null) state to null else if (state.index == 0) when {
            state.canResumeStorageSync -> state.copy(confirmation = SavePickerChoice.ResumeStorageSync, confirmIndex = 1) to null
            state.routeInCard || state.health is SaveStatus.DeviceOnly -> routeActivate(state)
            state.health is SaveStatus.Problem || state.health is SaveStatus.NotSyncing && !state.needsRommSaveChoice ->
                state to Effect.FixSavePicker(state.target)
            state.health is SaveStatus.Waiting -> state.copy(busy = true, message = null) to Effect.SyncSavePicker(state.target)
            else -> state to null
        } else if (!state.canPlay) state.copy(message = SavePickerCopy.installFirst) to null
        // A first link or a paused Storage restore waits for the player to choose the save.
        else if (state.needsRommSaveChoice || (state.health as? SaveStatus.Problem)?.incident?.firstLink == true)
            state.copy(confirmation = state.focused?.let(SavePickerChoice::Play), confirmIndex = 1) to null
        else when (state.health) {
            // Set up loses nothing and is the only way on, so it is the one focused.
            is SaveStatus.Problem, is SaveStatus.NotSyncing -> state.copy(confirmation = SavePickerChoice.Setup, confirmIndex = 0) to null
            is SaveStatus.DeviceOnly -> state.copy(message = if (state.health.why == NoDestinationWhy.PlayerCantSync)
                SaveRouteCopy.cantLoad(state.playerName, (state.route?.action as? SaveRouteAction.UsePlayer)?.choice?.label) else SavePickerCopy.unsupported) to null
            else -> state.copy(confirmation = state.focused?.let(SavePickerChoice::Play), confirmIndex = 1) to null
        }
        Meaning.Options -> (if (state.needsRommSaveChoice || pending != null) state else state.copy(copying = state.focused, destinationIndex = 0)) to null
        // X asks to delete a kept copy; a save in use says why it stays.
        // Start opens Clean up, previewing the rule this game has, or the usual number.
        Meaning.Menu -> if (state.needsRommSaveChoice || pending != null || state.saves.isEmpty()) state to null
            else state.copy(cleanup = SaveCleanupPanel(state.cleanupKeep ?: SAVE_CLEANUP_DEFAULT), message = null) to null
        Meaning.ActivateBottom -> when {
            state.index == 0 || state.needsRommSaveChoice -> state to null
            state.focused?.deletable == true -> state.copy(confirmation = SavePickerChoice.Delete(state.focused!!), confirmIndex = 1, message = null) to null
            state.focused != null -> state.copy(message = SavePickerCopy.cantDeleteInUse) to null
            else -> state to null
        }
        else -> state to null
    }
}

/** A on the route's button: switching emulators is asked first; setup opens as the chip's Set up does. */
private fun routeActivate(state: SavePickerState): Pair<SavePickerState, Effect?> = when (val action = state.route?.action) {
    is SaveRouteAction.UsePlayer -> {
        val played = (state.health as? SaveStatus.DeviceOnly)?.playedHere == true
        // Progress made in the old emulator won't follow, so a played game opens on Cancel.
        state.copy(confirmation = SavePickerChoice.UsePlayer(action.choice, state.playerName.takeIf { state.target.playerId != null }, played),
            confirmIndex = if (played) 1 else 0) to null
    }
    SaveRouteAction.SetUp -> state to Effect.FixSavePicker(state.target)
    null -> state to null
}

/** All screen, confirmation and failure copy stays with the shared UI language. */
object SavePickerCopy {
    const val resumeStorageSync = "Pick a save from RomM to sync again."
    const val resumeDeviceSave = "Sync this device’s save"
    const val resumeDeviceDetail = "You can sync the save on this device."
    const val resumeNextPlay = "Save syncing resumes next time you play."
    const val resumeAfterLink = "Add this game to RomM to sync its save."
    const val title = "Saves"
    const val cancel = "Cancel"
    const val playing = "Playing"
    const val empty = "No saves on RomM yet"
    const val error = "Can’t reach RomM"
    /** The card's line with no network at all. A opens Wi-Fi. */
    const val offline = "No internet. Join Wi-Fi to see saves."
    const val wifi = "Wi-Fi"
    const val retry = "Try again"
    const val loading = "Loading saves…"
    const val working = "Keeping your saves…"
    /** A's word on a save and on the confirmation's button. */
    const val play = "Play"
    /** A on a RomM save while sync is paused after a Storage restore: playing it is what resumes sync. */
    const val playAndSync = "Play and sync"
    /** Y's word on a save, and the page's title while a slot is chosen. */
    const val copy = "Copy"
    /** The copy confirmation's button when the slot holds a save the copy replaces. */
    const val replace = "Replace"
    /** X's word on a kept copy, and the delete confirmation's button. */
    const val delete = "Delete"
    /** X's word while a delete can still be taken back. */
    const val undo = "Undo"
    const val deleted = "Save deleted"
    /** Start's word on the Saves page, and the Clean up panel's title. */
    const val cleanUp = "Clean up"
    /** The panel's A when the rule would remove saves now. */
    const val cleanUpNow = "Remove"
    /** The panel's A when nothing goes now and it only sets the rule, or changes its number. */
    const val change = "Change"
    const val turnOff = "Turn off"
    const val keepChoice = "Keep"
    /** The panel's choice row, before its number. */
    const val keepNewest = "Keep the newest backups and kept copies"
    /** The cleanup confirmation's buttons: what it removes now, and whether it turns the rule on or changes it. */
    const val remove = "Remove"
    const val turnOn = "Turn on"
    const val removeAndTurnOn = "Remove and turn on"
    const val removeAndChange = "Remove and change"
    /** Under the panel's choice while a rule is on, whatever number is shown. */
    fun cleanupOnNow(keep: Int) = "Cleanup is on, keeping the newest $keep."
    /** What the rule would remove now, for the top screen. The size never wraps between its number and unit. */
    fun cleanupWouldRemove(count: Int, size: String): String = "Removes ${oldCopies(count)} now, ${size.replace(' ', '\u00A0')}"
    fun oldCopies(count: Int): String = "$count old ${if (count == 1) "copy" else "copies"}"
    /** The card while a cleanup runs. */
    fun removing(count: Int): String = "Removing ${oldCopies(count)}…"
    const val cleanupNothing = "Nothing to remove now."
    const val cleanupRemoves = "These go"
    const val cleanupRuleOff = "Cleanup is off."
    /** The rule as the panel and the docs say it. Its number never wraps away from "newest". */
    fun cleanupRule(keep: Int) = "Keep the newest\u00A0$keep backups and kept copies"
    fun cleanupRuleOn(keep: Int) = "Cleanup is on, keeping the newest $keep."
    /** Beside the rule: what it never touches. When it runs is [cleanupStatus]'s to say. */
    const val cleanupScope = "Only backups and kept copies go. Saves in use and Older saves stay."
    /** What a cleanup confirm says it does. */
    fun cleanupBody(keep: Int, count: Int, standing: Boolean = false): String =
        (if (count == 0) "Nothing is removed now. " else if (count == 1) "It’s removed from RomM for good. " else "They’re removed from RomM for good. ") +
            (if (standing) "" else "From now on, each time you open Saves for this game, Foldcade keeps the newest $keep backups and kept copies and removes the rest. ") +
            "Saves in use and Older saves aren’t touched."
    /** What a cleanup that ran says, now or when the page opened. */
    fun cleanedUp(count: Int, keep: Int): String =
        (if (count == 0) "Nothing needed removing." else "Removed ${oldCopies(count)}.") + " Cleanup is on, keeping the newest $keep."
    const val cleanupFailed = "Couldn’t sync with RomM, so nothing was removed."
    const val cleanupIncomplete = "Couldn’t finish cleaning up. Look over the list and try again."
    const val cleanupBlockedPlaying = "A game is open, so nothing was removed yet. Cleanup goes ahead when you close it."
    /**
     * The top screen's line for the rule: off and when it would run, or on, when it runs and its last run.
     * The rule's number is said only when the panel shows another ([shown]): the title above says it otherwise.
     */
    fun cleanupStatus(keep: Int?, last: SaveCleanupRun?, now: Long, style: DateStyle = DateStyle(), shown: Int? = keep): String {
        if (keep == null) return "Cleanup is off. Once it’s on, it runs each time you open Saves for this game."
        val on = (if (shown == keep) "Cleanup is on." else "Cleanup is on, keeping the newest $keep.") + " It runs each time you open Saves."
        return when {
            last == null -> on
            last.partial -> "$on Last run stopped part way ${saidWhen(last.at, now, style)}."
            else -> "$on Last removed ${oldCopies(last.removed)} ${saidWhen(last.at, now, style)}."
        }
    }
    /** "today, 2:05 PM", or "on Dec 9, 2:05 PM", in the middle of a sentence. */
    private fun saidWhen(at: Long, now: Long, style: DateStyle): String {
        val said = saveWhen(at, now, style, inSentence = true)
        return if (said.first().isLowerCase()) said else "on $said"
    }

    /** What a finished delete says, in the words its confirmation used. */
    fun deleted(kind: SaveKind?): String = when (kind) {
        SaveKind.Backup -> "Backup deleted"
        SaveKind.KeptAfterConflict -> "Kept copy deleted"
        SaveKind.Older -> "Older save deleted"
        else -> deleted
    }
    /** The row tag while its delete can still be undone. */
    const val deletingTag = "Deleting"
    const val deleteUndone = "Not deleted. Your save stays."
    const val undoTooLate = "Too late to undo. Deleting…"
    const val cantDeleteInUse = "Saves in use stay. Only older saves and copies can be deleted."
    const val deleteRefusedInUse = "That save is in use now, so it stays."
    const val deleteRefusedConflict = "Choose between this game’s two saves first. Nothing was deleted."
    const val deleteFailed = "Couldn’t reach RomM, so nothing was deleted. Try again."
    const val deleteIncomplete = "Couldn’t finish deleting. Look over the list and try again."
    const val deleteBlockedPlaying = "Close the game first. Nothing was deleted."
    /** The undo toast while a delete waits: "Deleting your save from Dec 4, 6:39 PM". */
    fun deleting(name: String, dated: Boolean): String = "Deleting ${if (dated) "your save from ${inSentence(name)}" else "your $name save"}"
    const val copyTo = "Copy to"
    const val syncNow = "Sync now"
    const val copied = "Save copied"
    const val synced = "Saves synced"
    const val noDestinations = "No other slots yet"
    const val unknown = "Unknown"
    const val thisDevice = "This device"
    const val backup = "Backup"
    /** A row's tag on the copy sync kept when two saves differed. */
    const val keptCopy = "Kept copy"
    /** A row's tag on an earlier version of a slot. */
    const val older = "Older"
    /** The quiet label over the page's kept copies. */
    const val keptSection = "Older saves and copies"
    /** The quiet label over the saves in use, when kept copies follow them. */
    const val inUseSection = "In use"
    const val downloadFirst = "Download the game first."
    const val restartOpen = "The open game restarts. Anything not saved is lost."
    const val unavailable = "Connect to RomM first. Your save on this device stays as it is."
    const val failed = "The choice could not finish. Both saves are kept. Try again."
    const val unreadable = "Your save on this device couldn’t be read. Check the save folder and try again."
    const val returnHome = "Return to Home before choosing a save."
    const val installFirst = "Install an emulator to play this save."
    const val unsupported = "This emulator can’t load saves through Foldcade."
    fun programConflict(paths: Set<String>) =
        "Your save for this game has two different copies of ${paths.joinToString(limit = 4)}, one for each game inside it. " +
            "Peanuts Native can use only one, so Foldcade won’t pick for you. Play without syncing, or choose another save."
    const val incompatible = "This save doesn’t match this game. Check the file name or choose another save."
    private fun fallbackSource(save: SavePickerSave): String =
        named(save.source, save) ?: named(save.emulator, save) ?: unknown

    /** [raw] as players read it: an emulator id wears the emulator's name. */
    private fun named(raw: String?, save: SavePickerSave): String? {
        val text = raw?.takeIf { it.isNotBlank() } ?: return null
        // Only the emulator's own id is renamed. A source that merely starts the same, as a
        // device "retroarch.desktop" beside "retroarch.snes", is a name of its own.
        val id = save.emulator ?: save.source
        return save.emulatorLabel?.takeIf { text.equals(id, ignoreCase = true) } ?: text
    }

    /** RomM can hold a device as "AYN AYN Thor", maker and model both naming the maker. */
    fun deviceName(name: String?): String? {
        val words = name?.trim()?.split(Regex("\\s+"))?.filter { it.isNotEmpty() } ?: return null
        return words.filterIndexed { i, word -> i == 0 || !word.equals(words[i - 1], ignoreCase = true) }
            .joinToString(" ").takeIf { it.isNotEmpty() }
    }
    fun source(save: SavePickerSave): String {
        // A Backup's row names the folder it was kept from beside a folder mark.
        save.folderLabel?.let { return it }
        val origin = save.origin ?: return fallbackSource(save)
        return when {
            origin.thisDevice -> thisDevice
            origin.client?.equals("foldcade", ignoreCase = true) == true -> deviceName(origin.deviceName) ?: fallbackSource(save)
            else -> clientName(origin.client) ?: fallbackSource(save)
        }
    }
    /** The detail page and confirmation keep the client, device and emulator together. */
    fun sourceDetail(save: SavePickerSave): String {
        save.folderLabel?.let { return fromFolder(it) }
        val client = clientName(save.origin?.client)
        val device = deviceName(save.origin?.deviceName)
        // Every Foldcade names its RomM device Foldcade, so the device is named once, not "Foldcade on Foldcade".
        val from = when {
            client != null && device != null && !device.equals(client, ignoreCase = true) -> "$client on $device"
            else -> client ?: device ?: fallbackSource(save)
        }
        return listOfNotNull(from, named(save.emulator, save)?.takeIf { !it.equals(from, ignoreCase = true) }).joinToString(" · ")
    }
    private fun clientName(client: String?): String? = when (val name = client?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }) {
        null -> null
        "argosy", "argosy-launcher" -> "Argosy"
        "grout" -> "Grout"
        "web" -> "RomM web"
        "foldcade" -> "Foldcade"
        "retroarch" -> "RetroArch"
        else -> name.split(Regex("[\\s_-]+")).joinToString(" ") { it.replaceFirstChar(Char::titlecase) }
    }
    fun fromFolder(folder: String) = "From the folder $folder"

    /** A row's tag: Playing, Backup, Kept copy or Older. A slot's other current saves and anyone's unslotted saves wear none. */
    fun tag(save: SavePickerSave): String? = when {
        save.playing -> playing
        save.kind == SaveKind.Backup -> backup
        save.kind == SaveKind.KeptAfterConflict -> keptCopy
        save.kind == SaveKind.Older -> older
        else -> null
    }

    /**
     * What the save is and why it is there, in a line for the top screen, or null when nothing needs saying:
     * "The save Foldcade loads on this Thor", "Your save from before another one replaced it", "This Thor’s save, set
     * aside so a sync couldn’t overwrite it", "An earlier version of Argosy’s save", "The save Argosy plays next", "A save Grout put on RomM".
     * The save's name already says when, and the line under it says where it came from.
     * [device] is this device's model, as "Thor".
     */
    fun kindLine(save: SavePickerSave, device: String? = null): String? = when {
        save.playing -> "The save Foldcade loads on ${device?.let { "this $it" } ?: "this device"}"
        save.kind == SaveKind.Backup -> playedBy(save, device)?.let { "${it.replaceFirstChar(Char::titlecase)}’s save from before another one replaced it" }
            ?: "Your save from before another one replaced it"
        save.kind == SaveKind.KeptAfterConflict -> playedBy(save, device)?.let { "${it.replaceFirstChar(Char::titlecase)}’s save, set aside so a sync couldn’t overwrite it" }
            ?: "A save set aside so a sync couldn’t overwrite it"
        save.kind == SaveKind.Older -> playedBy(save, device)?.let { "An earlier version of ${it}’s save" } ?: "An earlier version of this save"
        save.kind == SaveKind.Current -> playedBy(save, device)?.let { "The save $it plays next" } ?: "The newest save another device plays"
        else -> playedBy(save, device)?.let { "A save $it put on RomM" }
    }

    /** Who made a save, in one name, as the line under it gives the whole source: "Argosy", another Foldcade's "Retroid", "this Thor", or null. */
    private fun playedBy(save: SavePickerSave, device: String?): String? {
        val origin = save.origin ?: return null
        if (origin.thisDevice) return device?.let { "this $it" } ?: "this device"
        return clientName(origin.client)?.takeIf { !it.equals("Foldcade", ignoreCase = true) } ?: deviceName(origin.deviceName)
    }

    /** This device as a player names it: "Thor" for an AYN Thor, the maker left off. */
    fun thisDeviceName(manufacturer: String, model: String): String? =
        (if (model.startsWith(manufacturer, ignoreCase = true)) model.drop(manufacturer.length) else model).trim().takeIf { it.isNotEmpty() }
    /** A slot by name. One without a name is called by its time instead ([saveNames]), never "No slot". */
    fun slot(save: SavePickerSave): String = if (save.backup) backup else save.slot?.takeIf { it.isNotBlank() } ?: unknown
    const val today = "Today"
    const val yesterday = "Yesterday"
    const val emptySlot = "Empty slot"
    /** The save a named slot holds now, in "Its current save stays on RomM." */
    const val currentSave = "current"
    fun row(save: SavePickerSave): String = if (save.folderLabel != null) "$backup · ${sourceDetail(save)}" else "${source(save)} · ${slot(save)}"
    fun destination(destination: SaveDestination): String = "${destination.source} · ${destination.slot}"
    /** Under the game's name on the top screen, once the saves are known. */
    fun count(saves: Int): String = when (saves) {
        0 -> empty
        1 -> "1 save on RomM"
        else -> "$saves saves on RomM"
    }
    fun header(health: SaveStatus): String = saveStatusLine(health)
    fun explanation(health: SaveStatus, azahar: Boolean = false): String = when (health) {
        is SaveStatus.Problem -> SaveProtectionCopy.body(health.incident)
        is SaveStatus.NotSyncing -> health.detail ?: health.spot?.let { SaveProtectionCopy.spot(it, azahar) }
            ?: "Set up the emulator to keep this game’s saves on RomM."
        is SaveStatus.Waiting -> "Progress on this device is waiting to reach RomM."
        is SaveStatus.DeviceOnly -> if (health.why == NoDestinationWhy.PlayerCantSync) SaveRouteCopy.cantSync(health.emulator ?: "this emulator")
            else SaveRouteCopy.notOnRomm
        else -> saveStatusLine(health)
    }
    /**
     * The confirmation's title. A copy names where it lands: a slot someone named by its name, and
     * one named by its day by whose it is, "Copy to Argosy’s save?", as a date read like a change of date.
     * [destination] is the slot's name on the page, [generic] whether that name is only its day.
     */
    fun confirmationTitle(
        choice: SavePickerChoice,
        player: String,
        destination: String = (choice as? SavePickerChoice.Copy)?.destination?.slot.orEmpty(),
        generic: Boolean = false,
        /** The slot holds a save the copy replaces. */
        replaces: Boolean = true,
    ): String = when (choice) {
        is SavePickerChoice.Play -> "Play this save?"
        // A slot that holds a save has it replaced, and says so; an empty one is copied to.
        is SavePickerChoice.Copy -> owner(choice.destination)?.takeIf { generic }
            ?.let { if (replaces) "Replace ${possessive(it)} save?" else "Copy to ${possessive(it)} save?" } ?: "Copy to $destination?"
        SavePickerChoice.Setup -> "Set up $player first"
        SavePickerChoice.ResumeStorageSync -> "$resumeDeviceSave?"
        is SavePickerChoice.UsePlayer -> SaveRouteCopy.switchTitle(choice.choice.label)
        is SavePickerChoice.Cleanup -> when {
            choice.remove.isEmpty() -> if (choice.changes) "Keep the newest ${choice.keep} instead?" else "Turn on cleanup?"
            choice.turnsOn -> "Remove ${oldCopies(choice.remove.size)} and turn on cleanup?"
            choice.changes -> "Remove ${oldCopies(choice.remove.size)} and keep the newest ${choice.keep}?"
            else -> "Remove ${oldCopies(choice.remove.size)}?"
        }
        is SavePickerChoice.Delete -> when (choice.save.kind) {
            SaveKind.Backup -> "Delete this backup?"
            SaveKind.KeptAfterConflict -> "Delete this kept copy?"
            else -> "Delete this older save?"
        }
    }

    /** Whose slot [destination] is, as a player says it, or null when no one is known. */
    private fun owner(destination: SaveDestination): String? = destination.source.substringBefore(" · ").trim()
        .takeIf { it.isNotEmpty() && it != unknown }

    private fun possessive(owner: String): String = if (owner == thisDevice) "this device’s" else "$owner’s"

    /** A save's dated name inside a sentence: "today, 2:05 PM", as [saveWhen] says it there. Other names stay as they are. */
    fun inSentence(name: String): String = when {
        name.startsWith(today) || name.startsWith(yesterday) -> name.replaceFirstChar { it.lowercase(Locale.ROOT) }
        else -> name
    }

    /**
     * What a copy does, named by owner: "Next time, Argosy loads your save from today, 2:05 PM. Its save from Oct 8 stays on RomM."
     * [copied] is the copied save's name on the page, [copiedDated] whether that name is its day and time.
     * [current] is the save in that slot now, by its day, or [currentSave] for a slot someone named, or null for an empty slot.
     */
    fun copyBody(destination: SaveDestination, current: String?, copied: String? = null, copiedDated: Boolean = false): String {
        val owner = owner(destination)
        // The save being copied, by its name on the page, so "this save" is never read as the one behind the dialog.
        val what = copied?.let { if (copiedDated) "save from ${inSentence(it)}" else "$it save" }
        val next = owner?.let { "Next time, ${if (it == thisDevice) "this device" else it} loads ${what?.let { w -> "your $w" } ?: "this save"}." }
            ?: (what?.let { "Your $it becomes the save in that slot." } ?: "This becomes the save in that slot.")
        // [current] is a day for a generic slot, said mid-sentence as "save from yesterday, 9:30 PM".
        val held = current?.let { if (it == currentSave) "current save" else "save from ${inSentence(it)}" }
        val kept = when {
            held == null -> null
            owner != null -> "Its $held stays on RomM."
            else -> "The $held stays on RomM."
        }
        return listOfNotNull(next, kept).joinToString(" ")
    }

    /** Where a save to play came from: a Backup's folder, this device by its emulator, or another device by name. */
    fun playFrom(save: SavePickerSave, device: String?): String {
        save.folderLabel?.let { return fromFolder(it) }
        val emulator = named(save.emulator, save)
        if (save.origin?.thisDevice == true && emulator != null) return "From $emulator on ${device?.let { "this $it" } ?: "this device"}"
        val from = deviceName(save.origin?.deviceName)?.takeIf { save.origin?.client.equals("foldcade", ignoreCase = true) }
        if (emulator != null && from != null && !from.equals(emulator, ignoreCase = true)) return "From $emulator on $from"
        return "From ${sourceDetail(save)}"
    }

    fun confirmationBody(
        choice: SavePickerChoice,
        playerId: String?,
        player: String,
        style: DateStyle,
        restartsOpenGame: Boolean = false,
        ownSlots: List<String> = emptyList(),
        current: String? = null,
        /** This device's model, "Thor", so a save from here reads "From Azahar on this Thor". */
        device: String? = null,
        now: Long = System.currentTimeMillis(),
        restoresSync: Boolean = false,
        /** The copied save's name on the page, "Today, 2:05 PM", for a copy's body. */
        copied: String? = null,
        copiedDated: Boolean = false,
    ): String = when (choice) {
        // The save Foldcade already loads says so: playing it only starts the game from it.
        is SavePickerChoice.Play -> (if (choice.save.playing && !restoresSync) "Foldcade already loads this save. Play starts the game from it."
            else "${playFrom(choice.save, device)}, ${saveWhen(choice.save.updatedAtMillis, now, style, inSentence = true)}." +
                " Your other saves stay in Saves." + (if (restoresSync) " Progress on this device will be backed up." else "")) +
            (if (emulatorMismatch(choice.save.emulator, playerId)) " Made by ${named(choice.save.emulator, choice.save)}. It may not load in $player." else "") +
            (if (restartsOpenGame) " $restartOpen" else "")
        is SavePickerChoice.Copy -> copyBody(choice.destination, current, copied, copiedDated) +
            (if (restartsOpenGame && choice.destination.slot in ownSlots) " $restartOpen" else "")
        SavePickerChoice.Setup -> "Set up save syncing before playing a save from RomM."
        SavePickerChoice.ResumeStorageSync -> "Foldcade backs up your save here. Your progress may become the save other devices load. Your other saves stay in Saves."
        is SavePickerChoice.UsePlayer -> SaveRouteCopy.switchBody(choice.choice.label, choice.from, choice.playedHere)
        is SavePickerChoice.Cleanup -> cleanupBody(choice.keep, choice.remove.size, standing = !choice.turnsOn && !choice.changes)
        is SavePickerChoice.Delete -> deleteBody(choice.save, copied ?: saveWhen(choice.save.updatedAtMillis, now, style), copiedDated || copied == null, device)
    }

    /**
     * What a delete does, naming the save by its time and where it came from: "Your save from Dec 4, 6:39 PM will be
     * removed from RomM for good. It came from AYN Thor. Your saves in use aren’t touched." [name] is its name on the page.
     */
    fun deleteBody(save: SavePickerSave, name: String, dated: Boolean, device: String? = null): String {
        val what = if (dated) "Your save from ${inSentence(name)}" else "Your $name save"
        val from = playedBy(save, device)?.let { " It came from $it." } ?: ""
        // A copy a sync set aside may be the only copy of that run.
        val only = if (save.kind == SaveKind.KeptAfterConflict) " It may hold progress your other saves don’t." else ""
        return "$what will be removed from RomM for good.$only$from Your saves in use aren’t touched."
    }
}

/**
 * Slot names that are a file's or Foldcade's own, not a name anyone chose: Azahar's "title",
 * melonDS's "sav", RetroArch's "srm". Those saves go by when they were made instead.
 */
private val MACHINE_SLOTS = setOf("title", "sav", "srm", "savedata", "card1", "gci", "battery", "archive", "default", "save",
    // Argosy's standard slot for every game (rommapp/argosy-launcher SaveSyncApiClient.AUTOSAVE_SLOT_NAME).
    "autosave")

/** True when [slot] says nothing to a player, so its saves are named by date. */
fun genericSlot(slot: String?, ownSlots: List<String>): Boolean =
    slot.isNullOrBlank() || slot.lowercase(Locale.ROOT) in MACHINE_SLOTS || slot in ownSlots

/**
 * What each save is called on the page, by [SavePickerSave.id]. A slot someone named keeps its
 * name, and a Backup says so. A generic slot is named by its day, "Today", "Yesterday",
 * "Oct 25", with the time once two of them share a day: "Oct 25, 8:47 PM".
 */
fun saveNames(
    saves: List<SavePickerSave>, ownSlots: List<String>, style: DateStyle, now: Long, zone: ZoneId = ZoneId.systemDefault(),
    /** Every dated name carries its time, as a long history needs so its rows line up. */
    withTime: Boolean = false,
): Map<String, String> {
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    fun day(save: SavePickerSave): String {
        val at = Instant.ofEpochMilli(save.updatedAtMillis).atZone(zone)
        val date = at.toLocalDate()
        return when {
            !date.isBefore(today) -> SavePickerCopy.today
            date == today.minusDays(1) -> SavePickerCopy.yesterday
            date.year == today.year -> style.monthDay(at)
            else -> style.monthDayYear(at)
        }
    }
    // A Backup is named by its time like any other dated save; its chip says it is a Backup.
    val dated = saves.filter { datedName(it, ownSlots) }
    val days = dated.groupBy(::day)
    return saves.associate { save ->
        save.id to when {
            save !in dated -> SavePickerCopy.slot(save)
            else -> {
                val name = day(save)
                if (withTime || (days[name]?.size ?: 0) > 1) "$name, ${style.time(Instant.ofEpochMilli(save.updatedAtMillis).atZone(zone))}" else name
            }
        }
    }
}

/** True when the page names [save] by its day and time rather than by a slot someone named. */
fun datedName(save: SavePickerSave, ownSlots: List<String>): Boolean = save.backup || save.kind != SaveKind.Current || genericSlot(save.slot, ownSlots)

/** True when a save's [name] already ends with its time, so the page does not say the date twice. */
fun saveNameSaysTime(name: String, millis: Long, style: DateStyle, zone: ZoneId = ZoneId.systemDefault()): Boolean =
    name.endsWith(", " + style.time(Instant.ofEpochMilli(millis).atZone(zone)))

/** A slot to copy into, by name: its own, the newest save in it when it is generic, or an empty slot. */
/**
 * A slot to copy into, as its row's quiet second half: "Has Dec 9, 9:30 PM" for the save there now, a name
 * someone gave the slot, or "Empty slot". The row leads with whose slot it is.
 */
fun destinationDetail(destination: SaveDestination, saves: List<SavePickerSave>, names: Map<String, String>, ownSlots: List<String>): String {
    val name = destinationName(destination, saves, names, ownSlots)
    return if (genericSlot(destination.slot, ownSlots) && name != SavePickerCopy.emptySlot) "Has $name" else name
}

fun destinationName(destination: SaveDestination, saves: List<SavePickerSave>, names: Map<String, String>, ownSlots: List<String>): String {
    if (!genericSlot(destination.slot, ownSlots)) return destination.slot
    val newest = saves.filter { !it.backup && it.slot == destination.slot }.maxByOrNull { it.updatedAtMillis }
    return newest?.let { names[it.id] } ?: SavePickerCopy.emptySlot
}

/**
 * The save a copy into [destination] keeps, as its confirmation names it: [name] (the slot's
 * name on the page, its day for a generic slot), [SavePickerCopy.currentSave] for a slot someone
 * named, or null when the slot is empty. A slot is one slot string across devices and emulators:
 * [destinations] lists it once, and RomM's copy writes the new head over the newest save in that
 * slot string, whichever device made it, so that newest save is the one kept.
 */
fun keptSave(destination: SaveDestination, saves: List<SavePickerSave>, name: String, ownSlots: List<String>): String? {
    if (saves.none { !it.backup && it.slot == destination.slot }) return null
    return if (genericSlot(destination.slot, ownSlots)) name else SavePickerCopy.currentSave
}

fun emulatorMismatch(emulator: String?, player: String?): Boolean = !emulator.isNullOrBlank() && !player.isNullOrBlank() &&
    saveFamily(emulator) != saveFamily(player)

private fun saveFamily(id: String) = if (id.equals("eden-duo", ignoreCase = true) || id.equals("recomp.peanuts-native", ignoreCase = true)) "eden"
    else if (id.equals("swap2-native", ignoreCase = true)) "hokkaido"
    else id.substringBefore('.').lowercase()

/**
 * When a save was made, the one way save surfaces say it: "Today, 13:37", "Yesterday, 13:37",
 * "Nov 24, 13:37", with the year only once it is not this one. [inSentence] lowers Today and
 * Yesterday for the middle of a sentence: "Azahar saved here today, 13:37."
 */
fun saveWhen(millis: Long, now: Long, style: DateStyle = DateStyle(), zone: ZoneId = ZoneId.systemDefault(), inSentence: Boolean = false): String {
    val at = Instant.ofEpochMilli(millis).atZone(zone)
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val day = at.toLocalDate()
    val date = when {
        day == today -> SavePickerCopy.today
        day == today.minusDays(1) -> SavePickerCopy.yesterday
        day.year == today.year -> style.monthDay(at)
        else -> style.monthDayYear(at)
    }
    val said = if (inSentence && (day == today || day == today.minusDays(1))) date.lowercase(Locale.ROOT) else date
    return "$said, ${style.time(at)}"
}

/**
 * A save row's time, short enough to sit beside its slot: "Just now", "5m ago" and
 * "2h ago" today, then "Yesterday", then the date, with the year once it is not this
 * one. The top screen shows the focused save's full date and time.
 */
fun relativeSaveWhen(millis: Long, now: Long, style: DateStyle, zone: ZoneId = ZoneId.systemDefault()): String {
    val at = Instant.ofEpochMilli(millis).atZone(zone)
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val day = at.toLocalDate()
    if (day == today || day.isAfter(today)) {
        val seconds = ((now - millis).coerceAtLeast(0) / 1000)
        return when {
            seconds < 60 -> "Just now"
            seconds < 3600 -> "${seconds / 60}m ago"
            else -> "${seconds / 3600}h ago"
        }
    }
    return when {
        day == today.minusDays(1) -> "Yesterday"
        day.year == today.year -> style.monthDay(at)
        else -> style.monthDayYear(at)
    }
}

/**
 * The keys under the Saves page, for what has focus now. B is the header's own glyph,
 * as on Settings and Play activity, so it is not named again here. Nothing while the
 * page loads or works, and nothing under a confirmation, which shows its own buttons.
 */
fun savePickerHints(state: SavePickerState, faces: FaceMap): List<HintKey> {
    if (state.loading || state.busy || state.confirmation != null) return emptyList()
    val confirm = promptKeyOf(faces.confirmKey) ?: PromptKey.FaceA
    // The card's own button carries A: Wi-Fi or Try again, or Set up saves.
    if (state.error || state.setupInCard || state.routeInCard || state.resumeStorageSyncInCard) return emptyList()
    if (state.copying != null) return if (state.destinations().isEmpty()) emptyList() else listOf(HintKey(confirm, SavePickerCopy.copy))
    val cleanupPanel = state.cleanup
    if (cleanupPanel != null) return listOfNotNull(
        HintKey(PromptKey.DpadSides, SavePickerCopy.keepChoice),
        when {
            cleanupCandidates(state.saves, cleanupPanel.keep).isNotEmpty() -> HintKey(confirm, SavePickerCopy.cleanUpNow)
            state.cleanupKeep == null -> HintKey(confirm, SavePickerCopy.turnOn)
            state.cleanupKeep != cleanupPanel.keep -> HintKey(confirm, SavePickerCopy.change)
            else -> null
        },
        HintKey(actionFaces(faces).bottomGlyph, SavePickerCopy.turnOff).takeIf { state.cleanupKeep != null },
    )
    // A delete waiting out its window: X takes it back, and nothing else acts until it's done.
    if (state.pendingDelete != null) return if (state.deleteCommitted) emptyList() else listOf(HintKey(actionFaces(faces).bottomGlyph, SavePickerCopy.undo))
    // Picking a RomM save is what syncs the game again, so A says so rather than only Play.
    if (state.focused != null) return listOfNotNull(HintKey(confirm, if (state.showsResumeOnCard && state.copying == null) SavePickerCopy.playAndSync else SavePickerCopy.play),
        HintKey(actionFaces(faces).optionsGlyph, SavePickerCopy.copy).takeUnless { state.needsRommSaveChoice },
        HintKey(actionFaces(faces).bottomGlyph, SavePickerCopy.delete).takeIf { state.focused?.deletable == true && !state.needsRommSaveChoice },
        // Start is named only when there are copies a rule could keep in check, or a rule is on.
        HintKey(PromptKey.Start, SavePickerCopy.cleanUp).takeIf { !state.needsRommSaveChoice && (state.cleanupKeep != null || state.hasCleanableCopies) })
    if (state.needsRommSaveChoice) return if (state.canResumeStorageSync) listOf(HintKey(confirm, SavePickerCopy.resumeDeviceSave)) else emptyList()
    return when (state.health) {
        is SaveStatus.Problem, is SaveStatus.NotSyncing -> listOf(HintKey(confirm, Copy.setUp))
        is SaveStatus.Waiting -> listOf(HintKey(confirm, SavePickerCopy.syncNow))
        is SaveStatus.DeviceOnly -> (state.route?.action as? SaveRouteAction.UsePlayer)?.let { listOf(HintKey(confirm, SaveRouteCopy.use(it.choice.label))) }.orEmpty()
        else -> emptyList()
    }
}
