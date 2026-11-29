package app.foldcade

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
import app.foldcade.plugins.romm.placeRommRepairSave
import app.foldcade.plugins.romm.pickRommStorageSave

/** Captured when Y opens Saves, retained across activity recreation. */
internal data class SavePickerRequest(val target: SavePickerTarget, val route: GameRoute, val owner: Game, val player: Player?)

internal class SaveNeedsDownload : Exception()

/** The caller owns saveFlow, so a return, launch or another choice cannot race capture/placement. */
internal class ServerSaveFlow(
    private val saves: PlayerSaves,
    private val plugins: PluginHost,
    private val awaitsLoad: (String) -> Boolean,
    private val preserveOutside: suspend (Game, Player, List<SaveSpot>, ObservedSaves) -> Boolean = { _, _, _, _ -> false },
    private val onHeadPlaced: suspend (Game, Player) -> Unit = { _, _ -> },
    private val protectionGate: suspend (Player, Game, LaunchTarget?) -> Unit = { _, _, _ -> },
    private val storageRestoreDue: (GameRoute) -> StorageRestoreDue? = { null },
    private val clearStorageRestore: (StorageRestoreDue) -> Unit = {},
    private val pickStorageSave: suspend (Game, String, Player, String, () -> Unit) -> List<PlacedSave> =
        { game, origin, player, id, commit -> plugins.library(game.backendId).pickRommStorageSave(game, origin, player, id, commit) },
    private val awaitLoad: (String, Boolean) -> Unit,
) {
    /** Repair has already captured the working files. They must never reach ordinary reconcile. */
    suspend fun repair(owner: Game, player: Player, spots: List<SaveSpot>, origin: String,
        choice: RepairState.Placing, backedUpLiveHash: String?, beforeWrite: suspend () -> Unit) {
        val spot = spots.singleOrNull() ?: throw RepairFoldersUnavailable()
        val placingPlayer = object : Player by player {
            override fun canPlaceSave(slot: String, bytes: ByteArray) =
                player.canPlaceSave(slot, bytes) && saves.canPlaceSave(listOf(spot), slot, bytes)
        }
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
        if (due != null && (saveId == null || destination != null || player?.id != due.playerId || !due.owns(owner))) throw StorageRestoreStop()
        val library = owner.backendId
        val remote = request.route.play.availability == Availability.RemoteOnly
        val declarations = player?.saveDeclarations(owner).orEmpty()
        val ownsDestination = destination == null || declarations.any { it.slot == destination.slot }
        val wantsPlacement = saveId != null && ownsDestination
        val spots = if (remote) {
            if (wantsPlacement && player != null) {
                protectionGate(player, owner, null)
                val name = plugins.fileName(request.route.play.backendId, request.route.play) ?: throw SaveNeedsDownload()
                saves.spotsForFileName(player, owner, name, eden).also {
                    if (it.size != declarations.size || it.isEmpty()) throw SaveNeedsDownload()
                }
            } else emptyList()
        } else {
            val local = player?.takeIf { it.supportsSaveSync(owner) }?.let { plugins.ensureLocal(request.route.play.backendId, request.route.play) }
            if (local != null) {
                protectionGate(player, owner, local)
                saves.spots(player, owner, local, eden = eden)
            } else emptyList()
        }
        if (wantsPlacement && (player == null || !player.supportsSaveSync(owner) || declarations.isEmpty() || spots.size != declarations.size)) throw SaveNotPlaced()
        if (due != null && spots.singleOrNull()?.slot != due.slot) throw StorageRestoreStop()
        // A server-only ROM has no new emulator progress to capture. Reading its file is unnecessary.
        if (due == null && !remote && player != null && spots.isNotEmpty()) {
            val observed = saves.changedSince(library, owner, player, spots, strict = true)
            val preserved = preserveOutside(owner, player, spots, observed)
            if (observed.slots.isNotEmpty() && !preserved) {
                plugins.reconcile(library, owner, playerForSaveSpots(player, owner, spots), observed)
                saves.noteHandedOver(library, owner, player, spots, observed)
            }
        }
        if (due == null) plugins.syncServerSaves(library, owner, player)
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
        val placingPlayer = player?.let { original ->
            object : Player by original {
                override fun canPlaceSave(slot: String, bytes: ByteArray) =
                    original.canPlaceSave(slot, bytes) && saves.canPlaceSave(spots, slot, bytes)
            }
        }
        val placed = try {
            when {
                due != null -> pickStorageSave(owner, due.origin, placingPlayer ?: throw SaveNotPlaced(), saveId, beforeCommit)
                destination == null -> plugins.playServerSave(library, owner, placingPlayer ?: throw SaveNotPlaced(), saveId, beforeCommit)
                else -> plugins.copyServerSave(library, owner, saveId, destination.slot, destination.emulator, placingPlayer, beforeCommit)
            }
        } catch (refused: PluginException.SaveChoiceRefused) {
            if (armed && key != null) awaitLoad(key, wasAwaiting)
            throw refused
        }
        // A failure after promotion keeps the marker: the new bytes must load on the next launch.
        if (due != null) {
            if (storageRestoreDue(request.route) != due) throw StorageRestoreStop()
            val selected = placed.singleOrNull()?.takeIf { it.slot == due.slot } ?: throw StorageRestoreStop()
            val emulator = checkNotNull(player)
            synchronized(SaveFileLock) {
                saves.noteStorageTorn(owner, emulator, spots.single())
                if (!saves.place(library, owner, emulator, spots, listOf(selected))) throw SaveNotPlaced()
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
}
