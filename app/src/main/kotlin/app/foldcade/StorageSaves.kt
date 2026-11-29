package app.foldcade

import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.api.plugin.Player
import app.foldcade.language.OffDeviceFact
import app.foldcade.language.RepairState
import app.foldcade.language.SaveStatus
import app.foldcade.language.SaveIncident
import app.foldcade.language.StorageArt
import app.foldcade.language.StorageCopy
import app.foldcade.language.StorageCost
import app.foldcade.language.StorageItem
import app.foldcade.language.StorageKind
import app.foldcade.language.StorageStatus
import app.foldcade.language.StorageVolume
import app.foldcade.localfolder.LocalFolderBackend
import app.foldcade.plugins.armsx2.ArmsX2Player
import app.foldcade.plugins.dolphin.DolphinPlayer
import app.foldcade.plugins.duckstation.DuckStationPlayer
import app.foldcade.plugins.explus.ExPlusPlayer
import app.foldcade.plugins.ppsspp.PpssppPlayer
import app.foldcade.plugins.melonds.MelonDsPlayer
import app.foldcade.plugins.retroarch.RetroArchPlayer
import app.foldcade.plugins.romm.RommPlugins
import app.foldcade.plugins.romm.RommStorageSlot
import app.foldcade.plugins.romm.cachedRommSaveTarget
import app.foldcade.plugins.romm.removeRommStorageSaves
import app.foldcade.plugins.romm.rommStorageSaveSlots
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A receipt for one working file is never proof for the other held slots. */
internal fun storageSaveRefusal(
    health: SaveStatus,
    busy: StorageStatus?,
    pending: Boolean,
    slots: List<RommStorageSlot>,
    working: Map<String, String>,
): StorageStatus? = busy ?: storageSaveStatus(health).takeUnless {
    health is SaveStatus.Protected && !pending && slots.isNotEmpty() && slots.all { it.onRomm } &&
        slots.associate { it.slot to it.hash } == working &&
        readSaveReceipt(slots.associate { it.slot to null }, slots.associate { it.slot to it.hash }, working) is OffDeviceFact.OnRomm
}

private fun storageSaveStatus(health: SaveStatus): StorageStatus = when (health) {
    is SaveStatus.Waiting -> StorageStatus.NotOnRommYet
    is SaveStatus.Protected -> StorageStatus.StillSyncing
    else -> StorageStatus.SaveNeedsAttention
}

private fun storageSaveReason(health: SaveStatus): String =
    StorageCopy.saveProblem(health)?.reason ?: checkNotNull(storageSaveStatus(health).reason)

internal fun openStorageEmulator(player: Player?, busyPackages: Set<String>): String? =
    player?.takeIf { it.packageNames.any(busyPackages::contains) }?.displayName

internal class StorageSaves(private val app: FoldcadeApp, private val files: StorageFiles) {
    private val shell get() = app.shell

    private data class Subject(
        val route: GameRoute, val player: Player?, val health: SaveStatus, val platform: String,
        val lastPlayed: Long?, val busy: StorageStatus?, val openEmulator: String?,
    )


    suspend fun scan(report: suspend (List<StorageTarget>, Boolean) -> Unit) {
        val subjects = withContext(Dispatchers.Main.immediate) {
            val busyPlayers = app.storageBusyPlayers()
            shell.protectionRoutes().map { route ->
                val player = shell.savePlayer(route)
                Subject(route, player, shell.saveHealthOf(route.tileId), shell.storagePlatform(route.play), shell.storageLastPlayed(route.tileId),
                    shell.storageGameLock(route.tileId), openStorageEmulator(player, busyPlayers))
            }
        }
        val origin = RommPlugins.wiring?.origin
        val queued = app.playerSaves.queuedCopies()
        val rows = mutableListOf<StorageTarget>()
        val workingNames = hashMapOf<String, MutableSet<String>>()
        for (subject in subjects) {
            currentCoroutineContext().ensureActive()
            val row = readable { measure(subject, origin, queued, workingNames) }
            if (row != null) rows += row
            if (row != null && rows.size % 12 == 1) report(rows.map { StorageTarget(it.item.copy(measuring = true)) }, false)
        }
        report(lockSharedWorkingSaves(rows, workingNames.values), true)
    }

    private suspend fun measure(
        subject: Subject,
        origin: String?,
        queued: List<StagedSaveCopy>,
        names: MutableMap<String, MutableSet<String>>,
    ): StorageTarget? {
        val route = subject.route
        val player = subject.player
        val owners = (listOf(route.saves) + route.servers).distinct()
        val held = owners.associateWith { owner ->
            readable { app.plugins.library(owner.backendId)?.rommStorageSaveSlots(owner).orEmpty() }.orEmpty()
        }
        val slots = held[route.saves].orEmpty()
        val spots = player?.let { readable { resolveSpots(route, it, slots.isNotEmpty(), subject.lastPlayed != null) } }.orEmpty()
        val named = spots.flatMap(app.playerSaves::storageSaveFiles)
            .groupBy { storageIdentity(it.uri, app.packageName) }
            .mapValues { (_, files) -> files.firstOrNull { it.size != null } ?: files.first() }
        val id = "save:${route.tileId}"
        for (key in named.keys) names.getOrPut(key) { linkedSetOf() }.add(id)

        val measured = named.values.map { files.volume(it.uri) to it.size }
        val heldParts = held.values.flatten().map { slot ->
            val volume = slot.file?.toFile()?.let(files::heldSaveVolume) ?: StorageVolume.Internal
            volume to slot.bytes
        }
        // DeviceOnly and folder-wide warnings apply even to games with no save files.
        val knownSave = when (val health = subject.health) {
            is SaveStatus.Protected, is SaveStatus.Waiting -> true
            is SaveStatus.Problem -> health.incident.gameIds.isNotEmpty()
            else -> false
        }
        if (heldParts.isEmpty() && measured.all { (_, bytes) -> bytes == 0L } && !knownSave &&
            queued.none { copy -> owners.any { it.sameKey(copy.game) } }) return null
        val volumes = storageSaveBytes(measured, heldParts)

        val shared = player is ArmsX2Player || player is DolphinPlayer || (player is RetroArchPlayer && route.play.platformId in SHARED_CORES)
        var working = emptyList<StorageWorking>()
        val status = when {
            subject.busy != null -> subject.busy
            subject.health is SaveStatus.Problem -> StorageStatus.SaveNeedsAttention
            subject.openEmulator != null -> StorageStatus.InUse
            subject.health !is SaveStatus.Protected && subject.health !is SaveStatus.Waiting -> StorageStatus.SaveNeedsAttention
            shared -> StorageStatus.SharedCard
            subject.health is SaveStatus.Waiting -> StorageStatus.NotOnRommYet
            origin == null || player == null || pending(route, player, queued) ||
                slots.isEmpty() || slots.any { !it.onRomm || it.emulator != player.id } -> storageSaveStatus(subject.health)
            else -> {
                working = spots.mapNotNull { readable { workingFile(it) } }
                if (!canRestore(route, player, spots, working, held.values.count { it.isNotEmpty() })) StorageStatus.UnknownFiles
                else storageSaveRefusal(subject.health, null, false, slots, working.associate { it.spot.slot to it.hash })
                    ?: StorageStatus.OnRomm
            }
        }
        val lockCopy = when (status) {
            StorageStatus.SaveNeedsAttention -> StorageCopy.saveProblem(subject.health)
            StorageStatus.InUse -> subject.openEmulator?.let(StorageCopy::emulatorOpen)
            else -> null
        }
        val item = StorageItem(id, StorageKind.Saves, route.play.label, 0, StorageVolume.Internal,
            StorageArt.Game(route.tileId), system = subject.platform, lastPlayedMillis = subject.lastPlayed,
            status = status, cost = StorageCost.Saves, lockCopy = lockCopy).measured(volumes, volumes.isNotEmpty())
        return StorageTarget(item) {
            remove(route, checkNotNull(player), checkNotNull(origin), working)
        }
    }

    private suspend fun resolveSpots(route: GameRoute, player: Player, held: Boolean, played: Boolean): List<SaveSpot> {
        val owner = route.saves
        val backend = app.plugins.library(owner.backendId)
        if (player.saveDeclarations(owner).none { it.locationUri != null }) return emptyList()
        val target = if (route.play.backendId == LocalFolderBackend.ID) {
            LaunchTarget.ContentUri(route.play.remoteKey)
        } else if (held || played) {
            cachedRommSaveTarget(backend, owner)
        } else null
        if (target != null) return app.playerSaves.spots(player, owner, target)
        val name = backend?.fileName(owner) ?: return emptyList()
        return app.playerSaves.spotsForFileName(player, owner, name)
    }

    private fun workingFile(spot: SaveSpot): StorageWorking? {
        val (hash, uris) = app.playerSaves.storageWorking(spot, MAX_DELETE_SAVE_BYTES) ?: return null
        val documents = uris.sorted().mapNotNull { files.document(it, library = false) }
        return StorageWorking(spot, hash, documents).takeIf { documents.size == uris.size }
    }

    /**
     * These routes restore the same per-game file or filtered bundle on a fresh
     * launch. Shared cards and unresolved profile/search formats stay locked.
     */
    private fun canRestore(route: GameRoute, player: Player, spots: List<SaveSpot>, working: List<StorageWorking>, heldOwners: Int): Boolean {
        if (player !is MelonDsPlayer && player !is RetroArchPlayer && player !is DuckStationPlayer &&
            player !is ExPlusPlayer && player !is PpssppPlayer) return false
        if (route.servers.size != 1 || !route.servers.single().sameKey(route.saves) || heldOwners != 1) return false
        if (spots.isEmpty() || spots.size != working.size || working.flatMap { it.documents }.any { !it.canDelete || it.size == null }) return false
        if (spots.any { app.playerSaves.storagePlacementPending(route.saves, player, it) }) return false
        return player.supportsSaveSync(route.saves) &&
            player.saveDeclarations(route.saves).singleOrNull()?.slot == spots.singleOrNull()?.slot && spots.size == 1
    }

    private fun pending(route: GameRoute, player: Player, queued: List<StagedSaveCopy>): Boolean {
        val games = listOf(route.play, route.saves) + route.servers
        return app.store.storageSaveRestore(route) != null || storageSavePending(
            games, player.saveFolderId(), app.saveProtection.incidents(), queued,
            app.store.pendingSaveReturns().map { decodeLibraryReturn(it, app.plugins::player)?.game },
            handover = games.any { app.saveProtection.hasPendingStorageHandover(it) || app.saveProtection.needsBackup(player.saveFolderId(), it) },
        )
    }

    private suspend fun remove(
        route: GameRoute, player: Player, origin: String, expected: List<StorageWorking>,
    ): StorageRemoval = app.saveFlow.withLock {
        val (proof, refusal) = withContext(Dispatchers.Main.immediate) {
            val current = shell.launchRoute(route.tileId)
            val health = shell.saveHealthOf(route.tileId)
            val busy = shell.storageGameLock(route.tileId)
            val openEmulator = openStorageEmulator(player, app.storageBusyPlayers())
            when {
                busy != null -> null to busy.reason
                health is SaveStatus.Problem -> null to storageSaveReason(health)
                openEmulator != null -> null to StorageCopy.emulatorOpen(openEmulator).reason
                app.launchWork.active || app.launchWork.waitingToLight -> null to StorageCopy.inUse
                current != route || shell.savePlayer(current)?.id != player.id -> null to StorageCopy.gameChanged
                health !is SaveStatus.Protected -> null to storageSaveReason(health)
                else -> SaveGuard(health, shell.storageSaveEpoch(), route.storageGameIds() + shell.storageAliases(route.tileId)) to null
            }
        }
        if (proof == null) return@withLock StorageRemoval.Refused(refusal ?: StorageCopy.openSavesToFix)
        val owner = route.saves
        val backend = app.plugins.library(owner.backendId) ?: return@withLock StorageRemoval.Refused(StorageCopy.stillSyncing)
        val fresh = resolveSpots(route, player, held = true, played = true)
        val working = fresh.mapNotNull(::workingFile)
        if (!sameStorageWorking(working, expected) || !canRestore(route, player, fresh, working, heldOwners = 1)) {
            return@withLock StorageRemoval.Refused(StorageCopy.unknownFiles)
        }
        var result: StorageRemoval = StorageRemoval.Refused(StorageCopy.stillSyncing)
        val total = readable {
            backend.removeRommStorageSaves(owner, origin, SaveFileLock) { slots ->
                val live = fresh.mapNotNull(::workingFile)
                result = recheckStorageSaveAndRemove(proof.health, proof.epoch, shell.storageSaveEpoch(),
                    player.id, slots, expected, live,
                    StorageStatus.Playing.takeIf { shell.running.any { it in proof.ids } },
                    pending(route, player, app.playerSaves.queuedCopies()) ||
                        !canRestore(route, player, fresh, live, heldOwners = 1),
                ) {
                    val due = StorageRestoreDue.forRoute(route, origin, player, working.single().spot.slot, proof.ids)
                    removeStorageWorking(app.playerSaves, owner, player, live,
                        markRestore = { app.store.markStorageSaveRestore(due) },
                        delete = { files.deleteDocument(it, library = false) })
                }
                (result as? StorageRemoval.Removed)?.bytes
            }
        }
        finishStorageSaveRemoval(total, result) {
            withContext(Dispatchers.Main.immediate) { shell.setSaveDestination(owner, OffDeviceFact.Unknown) }
        }
    }

    private data class SaveGuard(val health: SaveStatus.Protected, val epoch: Int, val ids: Set<String>)
}

internal data class StorageWorking(val spot: SaveSpot, val hash: String, val documents: List<StorageDocument>)

/**
 * The same files with the same bytes. A player builds a fresh [SaveSpot.filter] object each time it
 * resolves a spot, so the filter is compared by what it selected, which [StorageWorking.hash] and
 * [StorageWorking.documents] already record, never by identity.
 */
internal fun sameStorageWorking(a: List<StorageWorking>, b: List<StorageWorking>): Boolean =
    a.map { it.copy(spot = it.spot.copy(filter = null)) } == b.map { it.copy(spot = it.spot.copy(filter = null)) }

/** An unmeasurable working file never hides the bytes of held slots. */
internal fun storageSaveBytes(
    working: List<Pair<StorageVolume, Long?>>, held: List<Pair<StorageVolume, Long>>,
): Map<StorageVolume, Long> =
    (working.mapNotNull { (volume, bytes) -> bytes?.let { volume to it } } + held)
        .groupingBy { it.first }.fold(0L) { total, part -> total + part.second }

internal fun lockSharedWorkingSaves(rows: List<StorageTarget>, ownerGroups: Collection<Set<String>>): List<StorageTarget> {
    val shared = ownerGroups.filter { it.size > 1 }.flatten().toSet()
    return rows.map { row ->
        if (row.item.id in shared && row.item.deletable) StorageTarget(row.item.copy(status = StorageStatus.UnknownFiles)) else row
    }
}

internal fun storageSavePending(
    games: List<Game>, playerKey: String, incidents: List<SaveIncident>, queued: List<StagedSaveCopy>,
    returns: List<Game?>, handover: Boolean = false,
): Boolean = handover || incidents.any { incident ->
    games.any(incident::appliesTo) && (incident.gameIds.isNotEmpty() || incident.playerKey == playerKey) &&
        (incident.repair != RepairState.Done || incident.recoveryRequired)
} || queued.any { copy -> games.any { it.sameKey(copy.game) } } ||
    // A return Foldcade can no longer read names no game, so it cannot hold every save hostage. A save it
    // did cover still has to match RomM's receipt byte for byte before it can go.
    returns.any { game -> game != null && games.any { it.sameKey(game) } }

/** Run against live evidence while both the working-file and the held-save locks are held. */
internal fun recheckStorageSaveAndRemove(
    health: SaveStatus, measuredEpoch: Int, currentEpoch: Int, player: String, slots: List<RommStorageSlot>,
    expected: List<StorageWorking>, live: List<StorageWorking>, busy: StorageStatus?, pending: Boolean,
    remove: () -> StorageRemoval,
): StorageRemoval {
    if (busy != null) return StorageRemoval.Refused(busy.reason ?: StorageCopy.inUse)
    if (measuredEpoch != currentEpoch || slots.any { it.emulator != player }) return StorageRemoval.Refused(StorageCopy.gameChanged)
    if (!sameStorageWorking(live, expected)) return StorageRemoval.Refused(StorageCopy.unknownFiles)
    val refusal = storageSaveRefusal(health, null, pending, slots, live.associate { it.spot.slot to it.hash })
    return if (refusal == null) remove() else StorageRemoval.Refused(storageSaveReason(health))
}

/** A held-slot failure still changed the working destination and freed those bytes. */
internal suspend fun finishStorageSaveRemoval(
    total: Long?, working: StorageRemoval, clearDestination: suspend () -> Unit,
): StorageRemoval {
    val freed = when (working) {
        is StorageRemoval.Removed -> working.bytes
        is StorageRemoval.Refused -> working.bytes
    }
    if (total != null || working is StorageRemoval.Removed || freed > 0) clearDestination()
    return if (total != null) StorageRemoval.Removed(total)
    else working as? StorageRemoval.Refused ?: StorageRemoval.Refused(StorageCopy.deleteFailed, freed)
}

/** Journal first. Even a stop halfway through deletion must require a restore. */
internal fun removeStorageWorking(
    saves: PlayerSaves, game: Game, player: Player, live: List<StorageWorking>,
    markRestore: () -> Unit, delete: (StorageDocument) -> Boolean,
): StorageRemoval {
    markRestore()
    var freed = 0L
    for (slot in live) {
        for (file in slot.documents) {
            if (readable { delete(file) } != true) {
                // A provider can return failure after unlinking a document. Re-read that spot too.
                readable { saves.noteStorageTorn(game, player, slot.spot) }
                return StorageRemoval.Refused(StorageCopy.deleteFailed, freed)
            }
            freed += file.size ?: 0L
        }
        saves.clearStorageSaveMarks(game, player, slot.spot)
    }
    return StorageRemoval.Removed(freed)
}

private fun Game.sameKey(other: Game): Boolean = backendId == other.backendId && remoteKey == other.remoteKey

private inline fun <T> readable(block: () -> T): T? = try {
    block()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}

private const val MAX_DELETE_SAVE_BYTES = 32L * 1024 * 1024
private val SHARED_CORES = setOf("playstation", "playstation-2", "gamecube", "wii")
