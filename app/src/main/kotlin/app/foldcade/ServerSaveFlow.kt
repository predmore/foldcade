package app.foldcade

import app.foldcade.plugins.gbads.DualScreenPlayer
import app.foldcade.plugins.gbads.PokeDaisyPlayer
import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.api.plugin.Player
import app.foldcade.api.plugin.PlacedSave
import app.foldcade.api.plugin.ObservedSaves
import app.foldcade.api.plugin.PluginException
import app.foldcade.host.PluginHost
import app.foldcade.language.SaveDestination
import app.foldcade.language.SavePickerTarget
import app.foldcade.language.RepairState
import app.foldcade.plugins.recomp.PeanutsRecompPlayer
import app.foldcade.plugins.romm.placeRommRepairSave
import app.foldcade.plugins.romm.pickRommStorageSave

/** Captured when Y opens Saves, retained across activity recreation. */
internal data class SavePickerRequest(val target: SavePickerTarget, val route: GameRoute, val owner: Game, val player: Player?)

internal class SaveNeedsDownload : Exception()

/** The picked bytes or their destination failed a placement check. A failed request says nothing about fit. */
internal class StorageSavePickNotPlaced(val incompatible: Boolean = false) : SaveNotPlaced()

/** The caller owns saveFlow, so a return, launch or another choice cannot race capture/placement. */
internal class ServerSaveFlow(
    private val saves: PlayerSaves,
    private val plugins: PluginHost,
    private val awaitsLoad: (String) -> Boolean,
    private val preserveOutside: suspend (Game, Player, List<SaveSpot>, ObservedSaves) -> Boolean = { _, _, _, _ -> false },
    private val firstLink: FirstLinkCheck = { _, _, _, _, _, _, _ -> null },
    private val onHeadPlaced: suspend (Game, Player) -> Unit = { _, _ -> },
    private val protectionGate: suspend (Player, Game, LaunchTarget?) -> Unit = { _, _, _ -> },
    private val storageRestoreDue: (GameRoute) -> StorageRestoreDue? = { null },
    private val clearStorageRestore: suspend (StorageRestoreDue) -> Unit = {},
    private val pickStorageSave: suspend (Game, String, Player, String, () -> Unit) -> List<PlacedSave> =
        { game, origin, player, id, commit -> plugins.library(game.backendId).pickRommStorageSave(game, origin, player, id, commit) },
    private val awaitLoad: (String, Boolean) -> Unit,
) {
    /** Repair has already captured the working files. They must never reach ordinary reconcile. */
    suspend fun repair(owner: Game, player: Player, spots: List<SaveSpot>, origin: String,
        choice: RepairState.Placing, backedUpLiveHash: String?, beforeWrite: suspend () -> Unit) {
        val spot = spots.singleOrNull() ?: throw RepairFoldersUnavailable()
        saves.checkBridge(spot, writing = true)
        val placingPlayer = saves.playerForPlacement(player, listOf(spot))
        val placed = placeRommRepairSave(plugins.library(owner.backendId), owner, placingPlayer,
            choice.saveId, origin, choice.headHash, beforeWrite) { awaitLoad(player.saveFolderId(), true) }
        val selected = placed.singleOrNull()?.takeIf { it.slot == spot.slot } ?: throw SaveNotPlaced()
        beforeWrite()
        if (!saves.placeAfterBackup(owner, player, spot, selected, backedUpLiveHash)) throw SaveNotPlaced()
        onHeadPlaced(owner, player)
    }

    suspend fun perform(request: SavePickerRequest, saveId: String?, destination: SaveDestination? = null, eden: EdenSaveAccess? = null) {
        val player = request.player
        val owner = request.owner
        val due = storageRestoreDue(request.route)
        if (due != null) {
            val onRoute = owner.backendId == RommCredentials.PLUGIN_ID && (owner == request.route.saves || owner in request.route.servers)
            val allowedOwner = if (due.withoutSync) onRoute else due.owns(owner)
            if (saveId == null || destination != null || player == null || !allowedOwner ||
                !due.withoutSync && player.id != due.playerId) throw StorageRestoreStop()
        }
        val library = owner.backendId
        val remote = request.route.play.availability == Availability.RemoteOnly
        val declarations = player?.saveDeclarations(owner).orEmpty()
        val ownsDestination = destination == null || declarations.any { it.slot == destination.slot }
        val wantsPlacement = saveId != null && ownsDestination
        // Even a remote-only game can have a local Peanuts account. A manual Sync needs
        // the same evidence and first-link check as a pick before it can report success.
        val needsLocalSync = (player is PeanutsRecompPlayer || player is DualScreenPlayer) && saveId == null
        val (spots, local) = resolveSpots(request, wantsPlacement || needsLocalSync, eden)
        if (player is app.foldcade.plugins.hokkaido.HokkaidoPlayer && !remote && spots.isEmpty() && due == null) {
            throw UnresolvedSaveNotPlaced(detail = saves.unresolvedEdenSpot(player, owner).detail)
        }
        if (wantsPlacement && (player == null || !player.supportsSaveSync(owner) || declarations.isEmpty() || spots.size != declarations.size)) {
            if (due != null) throw StorageSavePickNotPlaced()
            throw SaveNotPlaced()
        }
        if (needsLocalSync && spots.isEmpty()) throw SaveNotPlaced()
        if (wantsPlacement) spots.forEach { saves.checkBridge(it, writing = true) }
        val restoreSpot = due?.let { mark ->
            spots.singleOrNull()?.takeIf { mark.withoutSync || it.slot == mark.slot } ?: throw StorageSavePickNotPlaced()
        }
        // A Switch player can have progress even when Foldcade no longer has a local ROM.
        // A filename alone cannot give repair a launch target. Refuse before any server promotion.
        val shared = player?.sharesSwitchSave(owner, spots) == true
        if (due == null && player != null && spots.isNotEmpty() && (!remote || shared)) {
            if (shared) saves.seedSwitchLayout(plugins.library(library), owner, player, spots)
            val observed = saves.changedSince(library, owner, player, spots, strict = true)
            if (remote && observed.slots.isNotEmpty()) throw SaveNeedsDownload()
            // Sync and Play in Y › Saves can reach reconcile without going through launch preparation.
            val session = (eden as? EdenSaveAccess.Ready)?.session()
            val link = if (shared || player is DualScreenPlayer) firstLink(request.route, owner, player, local, spots, observed, session) else null
            if (link is FirstLinkResult.Stop) {
                if (remote) throw SaveNeedsDownload()
                val stop = link.incident
                // Play can answer this player's stop, once the exact working copy is safely on RomM.
                if (saveId == null || destination != null || !stop.appliesTo(owner) || stop.quarantineBackupId == null ||
                    !stop.matchesFirstLinkDestination(player, spots, session)) throw SaveProtectionStop(stop)
                val bytes = saves.readSpot(spots.single(), strict = true, limit = SAVE_ZIP_LIMIT)?.first
                    ?: throw SaveProtectionStop(stop)
                if (app.foldcade.romm.rommSaveHash(bytes) != stop.quarantinedHash) throw SaveProtectionStop(stop)
            }
            if (link != null) saves.noteHandedOver(library, owner, player, spots, observed)
            else if (!remote) {
                val preserved = preserveOutside(owner, player, spots, observed)
                if (observed.slots.isNotEmpty() && !preserved) {
                    plugins.reconcile(library, owner, playerForSaveSpots(player, owner, spots), observed)
                    saves.noteHandedOver(library, owner, player, spots, observed)
                }
            }
        }
        val resolved = if (player is DualScreenPlayer) playerForSaveSpots(player, owner, spots) else player
        if (due == null) plugins.syncServerSaves(library, owner, resolved)
        if (saveId == null) return
        val key = player?.saveFolderId()
        val wasAwaiting = key?.let(awaitsLoad) == true
        var armed = false
        val beforeCommit: () -> Unit = {
            if (due != null && storageRestoreDue(request.route) != due) throw StorageRestoreStop()
            if (ownsDestination && key != null) {
                armed = true
                awaitLoad(key, true)
            }
        }
        val placingPlayer = resolved?.let { saves.playerForPlacement(it, spots) }
        val placed = try {
            when {
                due != null -> pickStorageSave(owner, due.origin, placingPlayer ?: throw SaveNotPlaced(), saveId, beforeCommit)
                destination == null -> plugins.playServerSave(library, owner, placingPlayer ?: throw SaveNotPlaced(), saveId, beforeCommit)
                else -> plugins.copyServerSave(library, owner, saveId, destination.slot, destination.emulator, placingPlayer, beforeCommit)
            }
        } catch (mismatch: PluginException.SaveFormatMismatch) {
            if (due != null) throw StorageSavePickNotPlaced(incompatible = true).apply { initCause(mismatch) }
            throw mismatch
        } catch (refused: PluginException.SaveChoiceRefused) {
            if (armed && key != null) awaitLoad(key, wasAwaiting)
            throw refused
        }
        // A failure after promotion keeps the marker: the new bytes must load on the next launch.
        if (due != null && restoreSpot != null) {
            if (storageRestoreDue(request.route) != due) throw StorageRestoreStop()
            val selected = placed.singleOrNull { it.slot == restoreSpot.slot } ?: throw StorageSavePickNotPlaced()
            val emulator = checkNotNull(player)
            synchronized(SaveFileLock) {
                saves.noteStorageTorn(owner, emulator, restoreSpot)
                if (!saves.place(library, owner, emulator, spots, listOf(selected))) throw StorageSavePickNotPlaced()
            }
            clearStorageRestore(due)
            onHeadPlaced(owner, emulator)
            return
        }
        if (placed.isNotEmpty()) {
            if (player == null || !saves.place(library, owner, player, spots, placed)) throw SaveNotPlaced()
            if (placed.all { save -> spots.any { it.slot == save.slot } }) onHeadPlaced(owner, player)
        }
    }

    /** Keep the working bytes and let the next launch negotiate normally, without choosing a RomM head here. */
    suspend fun resumeStorageSync(request: SavePickerRequest, eden: EdenSaveAccess? = null) {
        val due = storageRestoreDue(request.route)?.takeIf { it.withoutSync } ?: throw SaveNotPlaced()
        val player = request.player ?: throw SaveNotPlaced()
        val owner = request.owner
        if (owner != request.route.saves && owner !in request.route.servers) throw SaveNotPlaced()
        if (!player.supportsSaveSync(owner)) throw SaveNotPlaced()
        val slots = player.saveDeclarations(owner).map { it.slot }.toSet()
        val spots = resolveSpots(request, needsWorkingCopy = true, eden).spots
        if (spots.isEmpty() || spots.size != slots.size || spots.any { it.missingFilter } ||
            spots.map { it.slot }.toSet() != slots) throw SaveNotPlaced()
        synchronized(SaveFileLock) {
            if (storageRestoreDue(request.route) != due) throw SaveNotPlaced()
            spots.forEach { saves.backUpStorageSave(owner, player, it, due) }
            // A backup does not turn an untouched fragment into new progress.
            spots.forEach { saves.clearStorageSaveMarks(owner, player, it, keepTorn = true) }
        }
        if (storageRestoreDue(request.route) != due) throw SaveNotPlaced()
        clearStorageRestore(due)
    }

    private data class Resolved(val spots: List<SaveSpot> = emptyList(), val local: LaunchTarget? = null)

    private suspend fun resolveSpots(request: SavePickerRequest, needsWorkingCopy: Boolean, eden: EdenSaveAccess?): Resolved {
        val player = request.player ?: return Resolved()
        val owner = request.owner
        val play = request.route.play
        return if (play.availability == Availability.RemoteOnly) {
            if (!needsWorkingCopy) return Resolved()
            protectionGate(player, owner, null)
            val name = plugins.fileName(play.backendId, play) ?: throw SaveNeedsDownload()
            Resolved(saves.spotsForFileName(player, owner, name, eden).also {
                if (it.size != player.saveDeclarations(owner).size || it.isEmpty()) throw SaveNeedsDownload()
            })
        } else {
            if (!player.supportsSaveSync(owner)) return Resolved()
            val local = plugins.ensureLocal(play.backendId, play)
            protectionGate(player, owner, local)
            // Inspect without starting a game, and keep the reason if the battery is unavailable.
            val spots = if (player is DualScreenPlayer) {
                // An explicit sync may stop a cached PokeDaisy process. GBA DS and RetroDS only inspect.
                listOf(saves.dsSpot(player, local.saveReadUri() ?: throw SaveNotPlaced(),
                    if (player is PokeDaisyPlayer) DsCheck.Sync else DsCheck.Inspect))
            } else saves.spots(player, owner, local, eden = eden)
            Resolved(spots, local)
        }
    }
}
