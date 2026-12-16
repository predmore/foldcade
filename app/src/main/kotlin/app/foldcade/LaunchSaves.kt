package app.foldcade

import app.foldcade.language.HokkaidoCopy
import app.foldcade.plugins.emulators.M64PlusPlayer
import app.foldcade.plugins.hokkaido.HokkaidoPlayer
import app.foldcade.plugins.gbads.DualScreenPlayer
import app.foldcade.plugins.swap2native.Swap2NativePlayer
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.api.plugin.ObservedSaves
import app.foldcade.api.plugin.Placement
import app.foldcade.api.plugin.PlacedSave
import app.foldcade.api.plugin.Player
import app.foldcade.api.plugin.SaveSyncState
import app.foldcade.api.plugin.PluginException
import app.foldcade.plugins.recomp.PeanutsRecompPlayer
import app.foldcade.plugins.romm.RommStorageRestore
import app.foldcade.plugins.romm.restoreRommStorageSave
import app.foldcade.host.PluginHost
import app.foldcade.plugins.eden.EdenProfile
import app.foldcade.plugins.dolphin.DolphinPlayer
import app.foldcade.plugins.ppsspp.PpssppPlayer
import app.foldcade.plugins.explus.ExPlusPlayer
import app.foldcade.plugins.emulators.FlycastPlayer
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A launch's saves, before the player starts. The copy of the game that keeps them,
 * [GameRoute.saves], may be another library's than the copy that plays: a game in a folder
 * that a server also has keeps one save, on the server, whichever copy opens.
 */
internal class LaunchSaves(
    private val saves: PlayerSaves,
    private val plugins: PluginHost,
    private val firmwareAvailable: (Player, Game, LaunchTarget) -> Boolean = { player, game, _ -> firmwareRequired(player, game) && canPrepareFirmware(player) },
    private val onSpots: suspend (Game, Player, List<SaveSpot>) -> Unit = { _, _, _ -> },
    private val protectionGate: suspend (GameRoute, Player, EdenSaveAccess?) -> Unit = { _, _, _ -> },
    private val baseline: (Player, Game, LaunchTarget, List<SaveSpot>) -> app.foldcade.language.ProbeSnapshot? = { _, _, _, _ -> null },
    private val preserveOutside: suspend (Game, Player, List<SaveSpot>, app.foldcade.api.plugin.ObservedSaves) -> Boolean = { _, _, _, _ -> false },
    private val onHeadPlaced: suspend (Game, Player) -> Unit = { _, _ -> },
    private val firstLink: FirstLinkCheck = { _, _, _, _, _, _, _ -> null },
    private val storageRestoreDue: (GameRoute) -> StorageRestoreDue? = { null },
    private val clearStorageRestore: (StorageRestoreDue) -> Unit = {},
    private val storageRestoreProgress: suspend (Boolean) -> Unit = {},
    private val fetchStorageHead: suspend (Game, StorageRestoreDue, Player, (PlacedSave) -> Boolean) -> RommStorageRestore =
        { game, due, player, place ->
            val library = plugins.library(game.backendId)
                ?: throw StorageRestoreStop(problem = StorageRestoreProblem.MissingOwner(due))
            library.restoreRommStorageSave(game, due.origin, player, due.slot, place)
        },
    private val dataTreeLinked: () -> Boolean = { false },
    /** A save was written for the player with this save folder key, which must load it. */
    private val awaitLoad: (String) -> Unit,
) {
    /**
     * Hands the library any save the player changed outside Foldcade, lets the
     * library sync, then writes its saves into the player's folder.
     * Throws [SaveNotPlaced] when the player has a save folder and any step
     * fails: the game must not start from a save the library does not know.
     * The caller runs one save flow at a time.
     */
    suspend fun prepare(
        route: GameRoute, player: Player, local: LaunchTarget, syncing: Boolean = true, retryStorageRestore: Boolean = false,
    ): PreparedLaunch {
        val due = try {
            storageRestoreDue(route)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            throw StorageRestoreStop(failure, StorageRestoreProblem.CannotPlace())
        }
        if (due != null && !due.withoutSync) {
            try {
                storageRestoreProgress(true)
                return restoreFromStorage(due, route, player, local, retryStorageRestore)
            } finally {
                withContext(NonCancellable) { storageRestoreProgress(false) }
            }
        }
        val storageRestoreSkipped = due?.withoutSync == true
        val localOnly = player is DualScreenPlayer && (!syncing || storageRestoreSkipped || !player.supportsSaveSync(route.saves))
        if (player is Swap2NativePlayer && (!syncing || storageRestoreSkipped || !player.supportsSaveSync(route.saves))) {
            if (syncing && !storageRestoreSkipped && dataTreeLinked())
                throw UnresolvedSaveNotPlaced(detail = HokkaidoCopy.unavailable, incompatible = true)
            return PreparedLaunch(local, emptyList(), route.saves, unprotectedSession = true, skipSaveReturn = true)
        }
        if (player is HokkaidoPlayer && !player.supportsSaveSync(route.saves))
            return PreparedLaunch(local, emptyList(), route.saves)
        if (localOnly || !syncing || storageRestoreSkipped) {
            if (player is PeanutsRecompPlayer) {
                val title = player.resolveGame(route.play)?.title?.titleId
                val spots = if (title != null && title == player.resolveGame(route.saves)?.title?.titleId)
                    saves.spots(player, route.saves, local) else emptyList()
                return PreparedLaunch(local, spots, route.saves, unprotectedSession = true, storageRestoreSkipped = storageRestoreSkipped)
            }
            if (player.usesSwitchAccounts) {
                val eden = saves.edenSaveAccess(player, route.saves)
                val spots = saves.spots(player, route.saves, local, eden = eden)
                return PreparedLaunch(local, spots, route.saves, unprotectedSession = true,
                    edenSession = (eden as? EdenSaveAccess.Ready)?.session(), storageRestoreSkipped = storageRestoreSkipped)
            }
            val firmware = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                player.firmwareFileName("bios.bin") != null || player.firmwareFileName("PS3UPDAT.PUP") != null
            }
            val available = firmware && kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { firmwareAvailable(player, route.saves, local) }
            // Firmware is independent of save sync. Ask the library with no save slots.
            val firmwareOnly = object : Player by player {
                override fun supportsSaveSync(game: Game) = false
                override fun saveDeclarations(game: Game) = emptyList<app.foldcade.api.plugin.SaveDeclaration>()
            }
            val target = if (available) plugins.prepareSaves(route.saves.backendId, route.saves, firmwareOnly, local).target else local
            if (localOnly) return PreparedLaunch(target, emptyList(), route.saves, unprotectedSession = true, skipSaveReturn = true)
            return PreparedLaunch(target, emptyList(), route.saves, baseline(player, route.saves, local, emptyList()),
                unprotectedSession = true, storageRestoreSkipped = storageRestoreSkipped)
        }
        val eden = player.takeIf { it.usesSwitchAccounts }?.let { saves.edenSaveAccess(it, route.saves) }
        try {
            protectionGate(route, player, eden)
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (stopped: SaveNotPlaced) { throw stopped
        } catch (failure: Exception) {
            if (player is PeanutsRecompPlayer) throw SaveNotPlaced().apply { initCause(failure) }
        }
        if (player is PeanutsRecompPlayer) {
            // No negotiation or return read-back until Peanuts itself uses this folder.
            // The first protected launch must compare both copies before acknowledging either.
            val launchId = player.resolveGame(route.play)?.title?.titleId
            if (launchId == null || launchId != player.resolveGame(route.saves)?.title?.titleId) throw UnresolvedSaveNotPlaced()
            val folder = player.saveDeclarations(route.play).singleOrNull()?.locationUri
            if (folder == null || player.saveSyncState(saves.peanutsFolder(folder), launchId) is SaveSyncState.NeedsSetup) {
                // An open choice on another copy (including Eden) still owns this game.
                val link = firstLink(route, route.saves, player, local, emptyList(), ObservedSaves(emptyList()), null)
                if (link is FirstLinkResult.Stop) throw SaveProtectionStop(link.incident)
                return PreparedLaunch(local, emptyList(), route.saves, unprotectedSession = true)
            }
        }
        val candidates = candidates(route)
        val setup = mutableListOf<String>()
        val edenSession = (eden as? EdenSaveAccess.Ready)?.session()
        val resolvedSpots = try {
            saves.spots(player, route.saves, local, forLaunch = true, changed = setup, eden = eden)
        } catch (failure: SaveNotPlaced) {
            if (player is DualScreenPlayer) onSpots(route.saves, player, emptyList())
            throw failure
        }
        if (player is DualScreenPlayer && resolvedSpots.isEmpty()) throw UnresolvedSaveNotPlaced()
        // The plugin can disappear while the protection gate is reading the game.
        if (player is Swap2NativePlayer && !player.supportsSaveSync(route.saves))
            throw UnresolvedSaveNotPlaced(detail = HokkaidoCopy.unavailable, incompatible = true)
        // No title id from the file name or the game itself: its save can't be found, so never play "synced" without one.
        if (player is Swap2NativePlayer && resolvedSpots.isEmpty())
            throw UnresolvedSaveNotPlaced(detail = SWAP2_UNKNOWN_TITLE, incompatible = true)
        try {
            resolvedSpots.forEach { saves.checkBridge(it, writing = true) }
        } catch (blocked: BridgeUnavailable) {
            // Only this preflight is safe to bypass. A failed write must still stop the launch.
            if (player is Swap2NativePlayer)
                throw UnresolvedSaveNotPlaced(detail = blocked.detail, incompatible = true)
            throw blocked
        }
        // A profile or a content-derived game id can be unresolved. Do not let
        // negotiation acknowledge a save this device cannot place.
        val unresolvedSlots = player.saveDeclarations(route.saves).map { it.slot }.toSet() - resolvedSpots.map { it.slot }.toSet()
        if (unresolvedSlots.isNotEmpty()) {
            onSpots(route.saves, player, resolvedSpots)
            if (player is PeanutsRecompPlayer) throw UnresolvedSaveNotPlaced()
            if (player.supportsSaveSync(route.saves)) {
                try {
                    val slots = unresolvedSlots
                    for (owner in candidates) {
                        val held = plugins.saves(owner.backendId, owner).slots.any { it.slot in slots }
                        val incoming = held || try {
                            plugins.serverSaves(owner.backendId, owner, player).any { it.slot in slots }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            if (player.usesSwitchAccounts || player is Swap2NativePlayer) throw failure
                            // Unsupported PSP/GC images still play offline. No destination means
                            // no negotiation, writes or acknowledgement; the unsynced signal stays.
                            false
                        }
                        if (incoming) {
                            if (player is HokkaidoPlayer) throw UnresolvedSaveNotPlaced(detail = saves.unresolvedEdenSpot(player, route.saves).detail)
                            if (eden?.setupProfile == EdenProfile.Missing) throw UnresolvedSaveNotPlaced(
                                needsEdenUser = true, detail = app.foldcade.language.Copy.edenSaveNeedsUser(player.displayName))
                            if (player.id == "eden-duo") throw UnresolvedSaveNotPlaced(detail = saves.unresolvedEdenSpot(player, route.saves).detail)
                            throw UnresolvedSaveNotPlaced()
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: SaveNotPlaced) {
                    throw failure
                } catch (_: Exception) {
                    // Failed local reads, and an unresolved Eden profile's remote check,
                    // cannot prove there is no incoming save.
                    throw UnresolvedSaveNotPlaced()
                }
            }
            // No known incoming save: allow first-run setup or unsupported-image offline play.
            // Return discovery can hand over a resolved save without a baseline from this launch.
            if (resolvedSpots.isEmpty() && (player.usesSwitchAccounts || player is Swap2NativePlayer || player is PpssppPlayer || player is DolphinPlayer ||
                    player is ExPlusPlayer || player is FlycastPlayer || player is M64PlusPlayer))
                return PreparedLaunch(local, emptyList(), route.saves, edenSession = edenSession)
        }
        var chosen: Negotiated? = null
        for (owner in candidates) {
            val negotiated = try {
                negotiate(route, owner, player, local, setup, resolvedSpots, edenSession)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                // A second look is optional, but a choice about this game's progress gates every copy.
                if (chosen == null || failure is SaveProtectionStop) throw failure else continue
            }
            if (chosen == null) chosen = negotiated
            // A device with no save of its own takes the first server copy that has one.
            if (negotiated.placement.savesToPlace.isNotEmpty() || negotiated.spots.isEmpty()) {
                chosen = negotiated
                break
            }
        }
        val (owner, spots, placement) = chosen ?: negotiate(route, route.saves, player, local, setup, resolvedSpots, edenSession)
        try {
            // An EX rename or conflicting Switch program files can leave a valid ZIP with
            // no compatible destination. Preserve it and offer the per-launch opt-out.
            val conflicts = linkedSetOf<String>()
            if ((player is ExPlusPlayer || player is PeanutsRecompPlayer) && saves.hasIncompatibleSave(spots, placement.savesToPlace, conflicts)) {
                onSpots(owner, player, emptyList())
                throw UnresolvedSaveNotPlaced(incompatible = true, programConflicts = conflicts)
            }
            val written = mutableListOf<String>()
            val placed = saves.place(owner.backendId, owner, player, spots, placement.savesToPlace, written)
            // Kept until the player starts, so a launch cancelled now still starts it fresh next time.
            // Card setup counts as a change too: a running player would still be holding the old card.
            if (written.isNotEmpty() || setup.isNotEmpty()) awaitLoad(player.saveFolderId())
            if (!placed) throw SaveNotPlaced()
            if (placement.savesToPlace.isNotEmpty() && placement.savesToPlace.all { save -> spots.any { it.slot == save.slot } })
                onHeadPlaced(owner, player)
            val sessionSpots = if (player is DualScreenPlayer && placement.savesToPlace.isEmpty())
                spots.map { it.copy(emptyAtLaunch = saves.readSpot(it, strict = true) == null) }
            else spots
            return PreparedLaunch(placement.target, sessionSpots, owner, baseline(player, owner, local, spots), edenSession = edenSession)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (spots.isNotEmpty() && failure !is SaveNotPlaced) throw SaveNotPlaced() else throw failure
        }
    }

    /**
     * A restore due owns this launch before the ordinary sync or its opt-out. It
     * never hands a partial working copy over, and needs verified placement even
     * when the same RomM device would otherwise negotiate no download.
     */
    private suspend fun restoreFromStorage(
        due: StorageRestoreDue, route: GameRoute, player: Player, local: LaunchTarget, retry: Boolean,
    ): PreparedLaunch {
        val owner = (listOf(route.saves) + route.servers).firstOrNull(due::owns)
            ?: throw StorageRestoreStop(problem = StorageRestoreProblem.MissingOwner(due))
        if (player.id != due.playerId) throw StorageRestoreStop(problem = StorageRestoreProblem.DifferentPlayer(due))
        val cannotPlace = StorageRestoreProblem.CannotPlace(due)
        val bridgeAccess = if (player is HokkaidoPlayer) saves.edenSaveAccess(player, owner) else null
        val spots = try {
            if (!player.supportsSaveSync(owner)) throw StorageRestoreStop(problem = cannotPlace)
            protectionGate(route.copy(saves = owner), player, bridgeAccess)
            val spots = saves.spots(player, owner, local, forLaunch = true, eden = bridgeAccess)
            val spot = spots.singleOrNull { it.slot == due.slot } ?: throw StorageRestoreStop(problem = cannotPlace)
            saves.checkBridge(spot, writing = true)
            onSpots(owner, player, spots)
            var placed = false
            val syncingPlayer = saves.playerForPlacement(playerForSaveSpots(player, owner, spots, allowFirmware = false), listOf(spot))
            suspend fun fetch() = fetchStorageHead(owner, due, syncingPlayer) { save ->
                if (storageRestoreDue(route) != due || save.slot != spot.slot) return@fetchStorageHead false
                // A crash can leave fragments with no torn mark; placement backs up those bytes.
                placed = synchronized(SaveFileLock) {
                    saves.noteStorageTorn(owner, player, spot)
                    saves.place(owner.backendId, owner, player, listOf(spot), listOf(save))
                }
                if (placed) awaitLoad(player.saveFolderId())
                placed
            }
            // A retry can keep a slow transfer running. RomM's client still times out stalled reads.
            val downloaded = if (retry) fetch()
                else withTimeoutOrNull(STORAGE_RESTORE_TIMEOUT_MS) { fetch() } ?: throw StorageRestoreStop()
            if (downloaded == RommStorageRestore.NoHead) throw StorageRestoreStop(problem = StorageRestoreProblem.NoHead(due))
            if (downloaded != RommStorageRestore.Restored || !placed) throw StorageRestoreStop(problem = cannotPlace)
            clearStorageRestore(due)
            spots
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (stop: HokkaidoNotPlaced) {
            throw stop
        } catch (stop: StorageRestoreStop) {
            throw stop
        } catch (stop: SaveProtectionStop) {
            throw stop
        } catch (failure: Exception) {
            val problem = when (failure) {
                is PluginException.Unavailable, is PluginException.NotAuthenticated, is PluginException.ProtocolMismatch ->
                    StorageRestoreProblem.Unavailable
                is PluginException.NotFound -> StorageRestoreProblem.MissingOwner(due)
                else -> cannotPlace
            }
            throw StorageRestoreStop(failure, problem)
        }
        onHeadPlaced(owner, player)
        // A later firmware failure belongs to launch preparation once the save is verified.
        val firmware = if (firmwareAvailable(player, owner, local)) {
            val firmwarePlayer = object : Player by player {
                override fun supportsSaveSync(game: Game) = false
                override fun saveDeclarations(game: Game) = emptyList<app.foldcade.api.plugin.SaveDeclaration>()
            }
            plugins.prepareSaves(owner.backendId, owner, firmwarePlayer, local).target
        } else local
        return PreparedLaunch(firmware, spots, owner, baseline(player, owner, local, spots),
            edenSession = (bridgeAccess as? EdenSaveAccess.Ready)?.session())
    }

    /** [owner]'s saves for this launch: any outside change handed to it first, then its sync. */
    private suspend fun negotiate(
        route: GameRoute,
        owner: Game,
        player: Player,
        local: LaunchTarget,
        setup: MutableList<String>,
        resolvedSpots: List<SaveSpot>?,
        edenSession: EdenSaveSession?,
    ): Negotiated {
        val libraryId = owner.backendId
        // Saves are named after the file that opens, which a folded copy shares by definition.
        // forLaunch: the card may be created here, and must not be on the way back.
        val spots = resolvedSpots ?: saves.spots(player, owner, local, forLaunch = true, changed = setup)
        onSpots(owner, player, spots)
        // A declared folder is not necessarily a reachable slot for this game
        // (for example an ARMSX2 file card). Tell the library what the shell can
        // actually place, so its activity cannot claim an unreachable save synced.
        val available = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { firmwareAvailable(player, owner, local) }
        val syncingPlayer = playerForSaveSpots(player, owner, spots, allowFirmware = available)
        try {
            if (player is PeanutsRecompPlayer && spots.isNotEmpty()) {
                val spot = spots.single()
                if (player.resolveGame(owner)?.title?.titleId != spot.folders.single().name) throw SaveNotPlaced()
            }
            if (player is PeanutsRecompPlayer || player.usesSwitchAccounts) {
                saves.seedSwitchLayout(plugins.library(libraryId), owner, player, spots)
            }
            val outside = saves.changedSince(libraryId, owner, player, spots, strict = player is DualScreenPlayer || player is PeanutsRecompPlayer || player.sharesSwitchSave(owner, spots))
            // Before anything is preserved, handed over or negotiated: both copies must still be as they were.
            when (val link = firstLink(route, owner, player, local, spots, outside, edenSession)) {
                is FirstLinkResult.Stop -> throw SaveProtectionStop(link.incident)
                FirstLinkResult.Known -> saves.noteHandedOver(libraryId, owner, player, spots, outside)
                null -> {
                    val preserved = preserveOutside(owner, player, spots, outside)
                    if (outside.slots.isNotEmpty() && !preserved) {
                        plugins.reconcile(libraryId, owner, syncingPlayer, outside)
                        saves.noteHandedOver(libraryId, owner, player, spots, outside)
                    }
                }
            }
            val placement = if (owner == route.play) {
                LaunchTrace.span("library sync $libraryId") { plugins.prepareLaunch(libraryId, owner, syncingPlayer) }
            } else {
                LaunchTrace.span("library sync $libraryId") { plugins.prepareSaves(libraryId, owner, syncingPlayer, local) }
            }
            return Negotiated(owner, spots, placement)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (stop: EdenStillRunning) {
            throw stop
        } catch (stop: UnresolvedSaveNotPlaced) {
            throw stop
        } catch (stop: HokkaidoNotPlaced) {
            throw stop
        } catch (failure: Exception) {
            // With a save folder in play, any failure here would start the game from a save the library does not know.
            if (spots.isNotEmpty()) throw SaveNotPlaced() else throw failure
        }
    }

    /**
     * The copies that may keep the saves, [GameRoute.saves] first. RomM can list one file under
     * two platforms that fold into one tile. A copy that already keeps a save here goes first,
     * and each after it is asked in turn when the one before had nothing, so a device with no
     * save loads the progress either copy has.
     */
    private suspend fun candidates(route: GameRoute): List<Game> {
        if (route.servers.size < 2) return listOf(route.saves)
        val all = (listOf(route.saves) + route.servers).distinct()
        val held = all.filter { holdsSaves(it) }
        return held + (all - held.toSet())
    }

    private suspend fun holdsSaves(game: Game): Boolean = try {
        plugins.saves(game.backendId, game).slots.isNotEmpty()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }

    private data class Negotiated(val owner: Game, val spots: List<SaveSpot>, val placement: Placement)
}

/** Keep play and firmware available, with neither a placement nor a return capture. */
internal fun unavailableSlotLaunch(local: LaunchTarget, owner: Game) =
    PreparedLaunch(local, emptyList(), owner, skipSaveReturn = true)

/** [owner] is the copy whose library kept the saves, which the read-back returns them to. */
internal class PreparedLaunch(
    val target: LaunchTarget, val spots: List<SaveSpot>, val owner: Game? = null,
    val baseline: app.foldcade.language.ProbeSnapshot? = null,
    val unprotectedSession: Boolean = false,
    val edenSession: EdenSaveSession? = null,
    val storageRestoreSkipped: Boolean = false,
    val skipSaveReturn: Boolean = storageRestoreSkipped,
)

/** A library save could not be written into the player's folder and checked. */
internal open class SaveNotPlaced : Exception("save could not be placed")

/** No compatible destination, before any write; an explicit per-launch opt-out is safe. */
internal open class UnresolvedSaveNotPlaced(
    val needsEdenUser: Boolean = false,
    val detail: String? = null,
    val incompatible: Boolean = false,
    val programConflicts: Set<String> = emptySet(),
) : SaveNotPlaced()

internal sealed interface StorageRestoreProblem {
    data object Unavailable : StorageRestoreProblem
    data class NoHead(val due: StorageRestoreDue) : StorageRestoreProblem
    data class DifferentPlayer(val due: StorageRestoreDue) : StorageRestoreProblem
    data class MissingOwner(val due: StorageRestoreDue) : StorageRestoreProblem
    data class CannotPlace(val due: StorageRestoreDue? = null) : StorageRestoreProblem
}

internal class StorageRestoreStop(cause: Throwable? = null, val problem: StorageRestoreProblem = StorageRestoreProblem.Unavailable) : UnresolvedSaveNotPlaced() {
    init { if (cause != null) initCause(cause) }
}

private const val STORAGE_RESTORE_TIMEOUT_MS = 20_000L

internal class SaveProtectionStop(val incident: app.foldcade.language.SaveIncident) : UnresolvedSaveNotPlaced()

/** A library sees only slots the shell can reach; all other player behavior delegates unchanged. */
internal fun playerForSaveSpots(player: Player, game: Game, spots: List<SaveSpot>, allowFirmware: Boolean = true): Player {
    val supportsSync = player.supportsSaveSync(game)
    val reachable = spots.map { it.slot }.toSet()
    val declarations = player.saveDeclarations(game).map { slot ->
        if (player is DualScreenPlayer) slot.copy(locationUri = spots.singleOrNull { it.slot == slot.slot }?.folderUri)
        else if (slot.slot in reachable) slot else slot.copy(locationUri = null)
    }
    return object : Player by player {
        override fun supportsSaveSync(game: Game) = supportsSync
        override fun firmwareFileName(name: String): String? =
            if (allowFirmware && canPrepareFirmware(player)) player.firmwareFileName(name) else null
        override fun saveDeclarations(game: Game) = declarations
    }
}

/** Do not fetch large BIOS archives until a standalone player's data folder is reachable. */
internal fun canPrepareFirmware(player: Player): Boolean = player !is app.foldcade.api.plugin.SaveFolderHolder ||
    player.hasSaveFolder() || player is app.foldcade.plugins.retroarch.RetroArchPlayer
