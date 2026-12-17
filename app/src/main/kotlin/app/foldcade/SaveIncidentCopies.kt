package app.foldcade

import app.foldcade.plugins.gbads.DualScreenPlayer
import app.foldcade.plugins.hokkaido.HokkaidoPlayer
import app.foldcade.plugins.swap2native.Swap2NativePlayer
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.Player
import app.foldcade.api.plugin.PluginException
import app.foldcade.api.plugin.ObservedSaves
import app.foldcade.host.PluginHost
import app.foldcade.language.SaveIncident
import app.foldcade.language.FolderRef
import app.foldcade.language.RepairState
import app.foldcade.language.SaveProtectionCopy
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.romm.rommSaveHash
import app.foldcade.api.plugin.HostedSaveFolder
import app.foldcade.api.plugin.SaveFolderHolder
import app.foldcade.plugins.eden.EdenPlayer
import app.foldcade.plugins.recomp.PeanutsRecompPlayer
import app.foldcade.plugins.romm.rommSyncedSave
import app.foldcade.language.Evidence
import app.foldcade.language.EvidenceKind
import app.foldcade.language.IncidentKind
import app.foldcade.language.SaveFixCopyDestination
import app.foldcade.language.blocksLaunch
import app.foldcade.localfolder.LocalFolderBackend
import app.foldcade.plugins.romm.ROMM_LIBRARY_ID
import app.foldcade.plugins.romm.keepRommRepairBackup
import app.foldcade.language.hostedCardMismatch
import app.foldcade.plugins.duckstation.DuckStationPlayer
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class EdenStillRunning(other: EdenPlayer) : SaveNotPlaced() {
    val detail = "${other.displayName} is still open. Close ${other.displayName}, then try again."
}

/** Check before starting a documents provider or preparing the other package's settings. */
internal suspend fun checkOtherEdenIdle(other: EdenPlayer, pkg: String, tracked: Boolean, externalPackage: String?,
    running: suspend (String) -> Boolean, prepareUpdates: (suspend () -> Unit)? = null,
    providerOnly: suspend () -> Boolean = { false }, restartPending: (String) -> Boolean) {
    if (tracked || externalPackage == pkg) throw EdenStillRunning(other)
    val started = running(pkg)
    if (started && !providerOnly()) throw EdenStillRunning(other)
    if (restartPending(pkg)) throw UnresolvedSaveNotPlaced(
        detail = "${other.displayName} needs a restart before Foldcade can check its copy of this save. " +
            "Start any game in ${other.displayName} from Foldcade once, then try this game again.", incompatible = true)
    if (!started && prepareUpdates != null) {
        prepareUpdates()
        if (running(pkg) && !providerOnly()) throw EdenStillRunning(other)
    }
}

/** Suspect bytes never enter the library's held slot. Caller holds saveFlow. */
internal class SaveIncidentCopies(
    private val saves: PlayerSaves,
    private val plugins: PluginHost,
    private val store: SaveProtectionStore,
    private val rommOrigin: () -> String? = { null },
    /** RomM's versions of a game, as repair lists them. Tests supply their own. */
    private val versions: (suspend (Game, String) -> List<app.foldcade.plugins.romm.RommRepairSave>)? = null,
    /**
     * Where a Backup upload runs off the caller. Null uploads inline, as tests expect.
     * A launch or a return must never wait on the network for a copy that is already staged on disk.
     */
    private val background: BackgroundUploads? = null,
    private val outsideBackup: (Game, Player) -> Unit = { _, _ -> },
) {
    /** One background upload per game and emulator at a time; a later one uploads whatever is still queued. */
    private val uploads = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()
    /** Outside play in the other Eden must reach the shared slot or a choice before this launch. */
    suspend fun checkOtherEden(route: GameRoute, owner: Game, other: EdenPlayer, local: LaunchTarget,
        title: SaveSpot, pkg: String, installed: Long?): FirstLinkResult.Stop? {
        if (!other.hasSaveFolder()) return null
        val access = saves.edenSaveAccess(other, owner)
        if (access == EdenSaveAccess.Uninitialized) return null
        if (access !is EdenSaveAccess.Ready) throw otherEdenUnavailable(other, access)
        val spot = saves.otherEdenSpot(other, access, title) ?: return null
        val spots = listOf(spot)
        val library = owner.backendId
        // Only the Thor bridge can answer here. Its game flag tracks EmulationActivity,
        // not a documents provider process. Keep guarding the title and open save files.
        saves.checkBridge(spot, writing = false)?.let {
            if (it.running || it.titleBusy || it.open) throw EdenStillRunning(other)
        }
        val outside = saves.changedSince(library, owner, other, spots, strict = true)
        if (outside.slots.isEmpty()) return null
        when (val link = holdFirstLink(route, owner, other, local, spots, outside, access.session(), pkg, installed)) {
            is FirstLinkResult.Stop -> return link
            FirstLinkResult.Known -> Unit
            null -> {
                if (preserveBeforeLaunch(owner, other, spots, outside)) return null
                plugins.reconcile(library, owner, playerForSaveSpots(other, owner, spots), outside)
            }
        }
        saves.noteHandedOver(library, owner, other, spots, outside)
        return null
    }

    /**
     * A first link stops before reconcile can replace either copy (§7.1). Players can share
     * a RomM slot while keeping independent working folders. A cache hit, even on a direct RomM launch,
     * says nothing about whether the newly selected player's progress has been kept.
     */
    suspend fun holdFirstLink(route: GameRoute, owner: Game, player: Player, local: LaunchTarget?, spots: List<SaveSpot>,
        outside: ObservedSaves, edenSession: EdenSaveSession? = null, packageName: String? = null,
        installFirstMillis: Long? = null): FirstLinkResult? {
        val shared = player.sharesSwitchSave(owner, spots) ||
            player is DualScreenPlayer && owner.backendId == ROMM_LIBRARY_ID
        val origin = rommOrigin() ?: if (shared && outside.slots.isNotEmpty()) throw SaveNotPlaced() else return null
        // An existing stop gates every copy and player on this server until a choice succeeds.
        openFirstLinkFor(route, origin)?.let { return FirstLinkResult.Stop(it) }
        if (!shared) {
            if (route.play.backendId != LocalFolderBackend.ID || owner.backendId == LocalFolderBackend.ID) return null
            if (route.servers.distinctBy { it.backendId to it.remoteKey }.size != 1) return null
            if (player !is SaveFolderHolder || player is HostedSaveFolder || player.usesSwitchAccounts) return null
        }
        val spot = spots.singleOrNull() ?: return null
        val observed = outside.slots.singleOrNull { it.slot == spot.slot } ?: return null
        if (player.saveDeclarations(owner).singleOrNull()?.slot != spot.slot) return null
        if (!shared) {
            val linked = try {
                saves.everHandled(owner.backendId, owner, player, spot) || plugins.saves(owner.backendId, owner).slots.any { it.slot == spot.slot }
            } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { true }
            if (linked) return null
        }
        val target = when (local) {
            is LaunchTarget.ContentUri -> local.uri
            is LaunchTarget.SharedFile -> if (shared) local.uri else return null
            else -> if (shared) throw SaveNotPlaced() else return null
        }
        val bytes = withContext(Dispatchers.IO) { saves.readSpot(spot, strict = true, limit = SAVE_ZIP_LIMIT)?.first }
            ?: if (shared) throw SaveNotPlaced() else return null
        if (shared && md5Hex(bytes) != observed.contentHash) throw SaveNotPlaced()
        val hash = rommSaveHash(bytes) ?: if (shared) throw SaveNotPlaced() else return null
        val held = if (shared) plugins.saves(owner.backendId, owner).slots.singleOrNull { it.slot == spot.slot } else null
        if (held?.contentHash == observed.contentHash) return FirstLinkResult.Known
        // If the held bytes are exactly this folder's last handoff, outside play can advance
        // them through the normal offline queue. Never displace the other player's pending save.
        val mark = if (held != null && !store.needsBackup(player.saveFolderId(), owner))
            saves.handledHash(owner, player, spot) else null
        val synced = if (mark != null) rommSyncedSave(plugins.library(owner.backendId), owner, spot.slot, SAVE_ZIP_LIMIT)
            ?.takeIf { md5Hex(it) == held?.contentHash } else null
        // Other clients can package the same files differently. Compare with the ZIP Foldcade
        // would have recorded on placement, but only from a verified, unchanged cache.
        val ownBaseline = mark != null && (mark == held?.contentHash || player !is DualScreenPlayer && synced != null &&
            saves.incomingFolderEntries(spot, synced)?.let { md5Hex(saveZip(it)) } == mark)
        val listed = try { (versions ?: ::rommVersions)(owner, origin) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                // Offline negotiation can still place the other player's cache. Do not offer these
                // bytes as new progress or allow a placement until their history can be checked.
                if (shared && !ownBaseline) throw SaveNotPlaced().apply { initCause(failure) }
                return null
            }
        if (shared) {
            val head = listed.firstOrNull { it.slot == spot.slot }
            if (head == null) {
                // A held save with no server version can be a queued return from the other player.
                if (held != null && !ownBaseline) throw SaveNotPlaced()
                return null
            }
            if (head.hash.isBlank()) throw SaveNotPlaced()
            if (!firstLinkDiffers(hash, spot.slot, listed)) return FirstLinkResult.Known
            // Ordinary outside play from the current head still syncs, provided neither the
            // library nor the server has moved on and the account/folder hasn't been rebound.
            if (ownBaseline && synced != null && rommSaveHash(synced) == head.hash) return null
        } else if (!firstLinkDiffers(hash, spot.slot, listed)) return null
        val edenContext = if (player.usesSwitchAccounts) edenSession?.repairKey() ?: throw SaveNotPlaced() else null
        val id = firstLinkIncidentId(owner, player, origin)
        val uri = withContext(Dispatchers.IO) { saves.stageCopy(owner, player, spot, bytes, origin) }
        val folder = FolderRef(player.firstLinkFolderIdentity(spot.folderUri), runCatching { folderPathLabel(spot.folderUri) }.getOrDefault(spot.folderUri))
        store.put(SaveIncident(id, IncidentKind.MaybeNewSave, player.saveFolderId(), player.displayName, listOf(owner.remoteKey), folder, null,
            Evidence(EvidenceKind.SessionWrite, SaveProtectionCopy.firstLinkDetail), System.currentTimeMillis(),
            staged = listOf(uri), repair = RepairState.Keeping,
            subject = incidentGame(owner, player, target, origin, null).copy(packageName = packageName,
                installFirstMillis = installFirstMillis, edenContext = edenContext),
            quarantinedHash = hash, quarantineSourceUri = uri, firstLink = true))
        keepSoon(owner, player)
        return FirstLinkResult.Stop(store.incident(id) ?: throw SaveNotPlaced())
    }

    /**
     * A Play anyway session past a first-link stop made newer progress here. The stop stays open, and
     * "This Thor" in its choice becomes those bytes, kept and verified again before it is offered.
     */
    private fun followFirstLink(open: SaveIncident, observed: ObservedSaves) {
        val slot = observed.slots.singleOrNull() ?: return
        val uri = slot.contentUri ?: return
        val bytes = runCatching { java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(java.net.URI(uri))) }.getOrNull() ?: return
        val hash = rommSaveHash(bytes) ?: return
        if (hash == open.quarantinedHash) return
        store.put(open.copy(quarantinedHash = hash, quarantineSourceUri = uri, quarantineBackupId = null,
            staged = (open.staged + uri).distinct(), repair = RepairState.Keeping))
    }

    /** An explicit choice placed a save for [game] (This Thor, RomM, or Y › Saves): its first-link stop has done its job. */
    fun firstLinkChosen(game: Game, player: Player) {
        // Only a choice made on the stop's own server answers it.
        val origin = rommOrigin() ?: return
        openFirstLink(game, player, origin)?.let { store.close(it.id) }
    }

    /** The open first-link stop a session of [game] on the current server would answer to: its id and origin, for the return record. */
    fun firstLinkSession(game: Game, player: Player): FirstLinkSession? {
        val origin = rommOrigin() ?: return null
        val incident = openFirstLink(game, player, origin) ?: if (game.backendId == ROMM_LIBRARY_ID &&
            (player is PeanutsRecompPlayer || player is Swap2NativePlayer || player.usesSwitchAccounts)) {
            // Another player can bypass this game's stop too. Its return is a Backup on the same
            // server, but only the original player and account may update the pending choice.
            store.incidents().firstOrNull { it.isOpenFirstLink(origin) && it.appliesTo(game) }
        } else null
        return incident?.let { FirstLinkSession(it.id, origin) }
    }

    /** [game]'s open first-link stop on this player, raised for [origin]. */
    private fun openFirstLink(game: Game, player: Player, origin: String): SaveIncident? =
        store.incident(firstLinkIncidentId(game, player, origin))?.takeIf { it.isOpenFirstLink(origin) }

    /** Any open stop raised on [origin] for a copy of [route]'s game, by any emulator. */
    private fun openFirstLinkFor(route: GameRoute, origin: String): SaveIncident? {
        val copies = (listOf(route.play, route.saves) + route.servers).map { it.backendId to it.remoteKey }.toSet()
        return store.incidents().firstOrNull { incident ->
            incident.isOpenFirstLink(origin) && incident.subject?.let { (it.libraryId to it.gameId) in copies } == true
        }
    }

    private fun SaveIncident.isOpenFirstLink(origin: String) = firstLink && repair != RepairState.Done && subject?.origin == origin

    private suspend fun rommVersions(game: Game, origin: String): List<app.foldcade.plugins.romm.RommRepairSave> {
        val library = plugins.library(game.backendId)
        if (!app.foldcade.plugins.romm.supportsRommRepair(library)) throw PluginException.Unavailable("No RomM saves")
        return app.foldcade.plugins.romm.rommRepairSaves(library, game, origin)
    }

    fun stage(game: Game, player: Player, spots: List<SaveSpot>, incident: SaveIncident? = null, mark: Boolean, origin: String? = null): ObservedSaves {
        val observed = saves.stageCopies(game, player, spots, origin)
        incident?.let { record(it.id, observed.slots.mapNotNull { slot -> slot.contentUri }) }
        // Sidecars are durable before marks advance. Their queue survives every incident close path.
        if (mark) saves.noteHandedOver(game.backendId, game, player, spots, observed)
        return observed
    }

    fun record(id: String, uris: List<String>) {
        val current = store.incident(id) ?: return
        val staged = (current.staged + uris).distinct()
        if (current.staged != staged) store.put(current.copy(staged = staged))
    }

    fun destinations(staged: List<String>): Map<String, SaveFixCopyDestination> {
        if (staged.isEmpty()) return emptyMap()
        val queued = try { saves.queuedCopies(staged.toSet()) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { return emptyMap() } // Fix can still proceed if its checklist cannot read the queue.
        return queued.mapNotNull { copy ->
            val destination = when {
                copy.origin != null || copy.game.backendId == ROMM_LIBRARY_ID -> SaveFixCopyDestination.Romm
                copy.game.backendId == LocalFolderBackend.ID -> SaveFixCopyDestination.Device
                else -> return@mapNotNull null
            }
            copy.slot.contentUri?.let { it to destination }
        }.toMap()
    }

    /** A pre-update session can still carry bytes from the slot it launched with. */
    fun preserveUnsupportedRetroArchReturn(pending: LibraryReturn): Boolean {
        if (!unsupportedRetroArchReturn(saves, pending)) return false
        stage(pending.game, pending.player, pending.spots, mark = false)
        return true
    }

    fun stageCandidate(game: Game, player: Player, candidate: RetroArchCandidate, incident: SaveIncident?) {
        val bytes = (candidate.read as? FileReading.Bytes)?.bytes ?: return
        stageBackup(game, player, candidate.spot, bytes, incident)
    }

    fun stageBackup(game: Game, player: Player, spot: SaveSpot, bytes: ByteArray, incident: SaveIncident?) {
        val origin = rommOrigin().takeIf { app.foldcade.plugins.romm.supportsRommRepair(plugins.library(game.backendId)) }
        if (incident != null && incident.gameIds.isEmpty()) {
            // Identical bytes in two games sharing an emulator still belong in separate RomM histories.
            record(incident.id, listOf(saves.stageCopy(game, player, spot, bytes, origin)))
            return
        }
        stageAlternate(game, player, spot, bytes, incident, origin)
    }

    fun stageAlternate(game: Game, player: Player, spot: SaveSpot, bytes: ByteArray, incident: SaveIncident?, origin: String? = null) {
        val hash = md5Hex(bytes)
        val current = incident?.let { store.incident(it.id) }
        if (current != null && (hash in current.capturedAlternateHashes || current.staged.any { it.endsWith("-$hash.save") })) return
        val uri = saves.stageCopy(game, player, spot, bytes, origin, hash)
        if (current != null) store.put(current.copy(staged = (current.staged + uri).distinct(),
            capturedAlternateHashes = current.capturedAlternateHashes + hash))
    }

    /** Called only after a successful external start, before its return record is saved. */
    suspend fun beginUnprotected(game: Game, player: Player): Boolean = withContext(NonCancellable + Dispatchers.IO) {
        val key = player.saveFolderId()
        val incidents = store.incidents().filter { it.gatesLaunch(player, game) }
        // Play anyway past a first-link stop on this server plays this device's save: a Backup, never a slot head.
        // Another server's stop doesn't latch a session here.
        val firstLink = firstLinkSession(game, player) != null
        if (incidents.isEmpty() && !firstLink && !store.needsBackup(key, game)) return@withContext false
        store.requireBackup(key, game)
        incidents.filter { it.appliesTo(game) }.forEach { store.put(it.copy(recoveryRequired = true)) }
        true
    }

    /**
     * Bring an existing run forward without save preparation, then latch any open incident. [continueSession]: the
     * return's read-back was called off before it read anything (ReturnReadBack), so the resumed run is the same
     * session as before Home. It keeps its start and its launch's facts, and has no end yet.
     */
    suspend fun resume(running: RunningGame, sessionStartedAtMillis: Long? = null, continueSession: Boolean = false,
        start: () -> Boolean): RunningGame? {
        if (!start()) return null
        val saves = running.saves?.let { pending ->
            pending.copy(preserveAsBackup = beginUnprotected(pending.game, pending.player) || pending.preserveAsBackup,
                // A continued session stays with the server it was playing past when it started.
                firstLink = if (continueSession) pending.firstLink else firstLinkSession(pending.game, pending.player) ?: pending.firstLink,
                startedByFoldcade = continueSession && pending.startedByFoldcade,
                sessionStartedAtMillis = if (continueSession) pending.sessionStartedAtMillis else sessionStartedAtMillis ?: pending.sessionStartedAtMillis,
                sessionEndedAtMillis = if (continueSession || sessionStartedAtMillis != null) null else pending.sessionEndedAtMillis)
        }
        return running.copy(saves = saves)
    }

    /**
     * A checked head in the working folder ends the rebound fence, even without an outside copy.
     * [chosen] when the player picked that save, as from Y › Saves: the explicit choice a first-link stop waits for.
     */
    suspend fun headPlaced(game: Game, player: Player, chosen: Boolean = false) = withContext(Dispatchers.IO) {
        val key = player.saveFolderId()
        if (store.needsBackup(key, game)) store.handled(key, game)
        if (chosen) firstLinkChosen(game, player)
    }

    /** The launch's persisted decision wins even if a guided fix closed the incident meanwhile. */
    suspend fun preserveReturn(game: Game, player: Player, spots: List<SaveSpot>, preserveAsBackup: Boolean,
        firstLink: FirstLinkSession? = null): Boolean {
        val key = player.saveFolderId()
        val incident = backupIncident(game, player)
        if (!preserveAsBackup && firstLink == null && !store.pendingBackup(key, game)) {
            if (player !is DuckStationPlayer || incident == null) return false
            if (spots.isEmpty()) return true
            store.requireBackup(key, game)
            // A stale card must not announce a sync. An unchanged card needs no new archive.
            val outside = saves.changedSince(game.backendId, game, player, spots, strict = true)
            if (outside.slots.isEmpty()) store.handled(key, game) else preserveChanged(game, player, spots, outside, incident)
            return true
        }
        // Retained through strict-read failures and later launches until durable staging succeeds.
        store.requireBackup(key, game)
        if (spots.isEmpty()) throw SaveNotPlaced()
        // A session past a first-link stop is that server's progress, as its return record says: its Backup
        // goes to that server alone, even if another is connected by the time it uploads, and only that
        // stop follows it. Nothing else decides which stop a session belongs to.
        val observed = stage(game, player, spots, incident, mark = true, origin = firstLink?.origin)
        firstLink?.let { session ->
            val open = store.incident(session.incidentId)
            if (open != null && open.isOpenFirstLink(session.origin) && open.matchesFirstLinkDestination(player, spots))
                followFirstLink(open, observed)
        }
        store.handled(key, game)
        keepSoon(game, player)
        return true
    }

    /** Read only the frozen account when its identity can no longer be attributed to this session. */
    suspend fun preserveEdenReturn(pending: LibraryReturn, plan: EdenReturnPlan) {
        val player = pending.player
        val key = player.saveFolderId()
        val game = pending.game
        val incident = plan.change?.let { change ->
            val id = "${IncidentKind.MaybeNewSave.name}:$key"
            val old = store.incidents().firstOrNull { it.id == id }
            SaveIncident(id, IncidentKind.MaybeNewSave, key, player.displayName, listOf(game.remoteKey), null, null,
                Evidence(EvidenceKind.Config, change), old?.openedAtMillis ?: System.currentTimeMillis(), old?.kept.orEmpty(), old?.staged.orEmpty())
                .also(store::put)
        } ?: store.incidents().firstOrNull { it.playerKey == key && it.blocksLaunch && it.appliesTo(game) }
        if (plan.change != null || pending.edenSession != null && !pending.unprotectedSession && plan.spots.isNotEmpty()) store.rebound(key)
        // The active account's outside bytes will still be fenced at the next launch or save selection.
        val firstLink = pending.firstLink
        val observed = stage(game, player, plan.spots, incident, mark = false, origin = firstLink?.origin)
        if (firstLink != null) {
            val open = store.incident(firstLink.incidentId)
            if (open != null && open.isOpenFirstLink(firstLink.origin) &&
                open.matchesFirstLinkDestination(player, plan.spots, pending.edenSession)) followFirstLink(open, observed)
        }
        keepSoon(game, player)
    }

    /** First outside bytes after a rebind (or an unfinished bypass) never reach ordinary reconcile. */
    suspend fun preserveBeforeLaunch(game: Game, player: Player, spots: List<SaveSpot>, outside: ObservedSaves): Boolean {
        val key = player.saveFolderId()
        // A first-link stop on this server keeps outside bytes out of reconcile too, as when a save is played from Y › Saves.
        val quarantine = store.incident(regressionIncidentId(game, player)) ?: rommOrigin()?.let { openFirstLink(game, player, it) }
        val blocked = store.incidents().firstOrNull { it.gatesLaunch(player, game) }
        // Another game's melonDS beside incident can gate this launch; copies are recorded on this game's own incident.
        val incident = store.incidents().firstOrNull { it.gatesLaunch(player, game) && it.appliesTo(game) }
            ?: if (player is DuckStationPlayer) backupIncident(game, player) else null
        if (!store.needsBackup(key, game) && quarantine == null && incident == null) {
            // A different emulator may have advanced this shared slot since this folder was last used.
            // Never upload an outside edit over that progress. An edit based on the held save is safe.
            if (game.backendId != ROMM_LIBRARY_ID) return false
            val spot = spots.singleOrNull()?.takeIf { it.slot == "savedata" } ?: return false
            val changed = outside.slots.singleOrNull { it.slot == spot.slot } ?: return false
            val held = plugins.saves(game.backendId, game).slots.singleOrNull { it.slot == spot.slot } ?: return false
            if (!app.foldcade.plugins.romm.sharesRommSlot(player.id, held.lastPlayerId, spot.slot) ||
                held.contentHash == changed.contentHash || held.contentHash == saves.handledHash(game, player, spot)) return false
            preserveChanged(game, player, spots, outside, null, completeHandover = blocked == null, notifyOutsideBackup = true)
            return true
        }
        if (spots.isEmpty()) return false // No bytes can be reconciled or overwritten; retain the latch.
        if (outside.slots.isEmpty() && !store.pendingBackup(key, game)) return false
        preserveChanged(game, player, spots, outside, incident, completeHandover = blocked == null)
        return true
    }

    private suspend fun preserveChanged(game: Game, player: Player, spots: List<SaveSpot>, outside: ObservedSaves,
        incident: SaveIncident?, completeHandover: Boolean = true, notifyOutsideBackup: Boolean = false) {
        val observed = if (notifyOutsideBackup) saves.stageCopies(game, player, spots, rommOrigin(), notifyOutsideBackup = true)
            else stage(game, player, spots, incident, mark = false)
        if (outside.slots.any { slot -> observed.slots.none { it.slot == slot.slot } }) throw SaveNotPlaced()
        saves.noteHandedOver(game.backendId, game, player, spots, observed)
        if (completeHandover) store.handled(player.saveFolderId(), game)
        keepSoon(game, player)
    }

    private fun backupIncident(game: Game, player: Player): SaveIncident? =
        store.incidents().firstOrNull {
            it.playerKey == player.saveFolderId() && it.appliesTo(game) && (it.blocksLaunch || it.hostedCardMismatch)
        }

    suspend fun keep(game: Game, player: Player) {
        for (copy in queued(game, player)) keepCopy(copy, player)
    }

    /**
     * [keep], without waiting for it when the app gave a background: the copies are staged
     * and durable already, and stay queued until RomM verifies them, so only the upload moves.
     */
    suspend fun keepSoon(game: Game, player: Player) {
        val background = background ?: return keep(game, player)
        if (queued(game, player).isEmpty()) return
        val key = "${game.backendId}\u0000${game.remoteKey}\u0000${player.saveFolderId()}"
        background.launch {
            uploads.computeIfAbsent(key) { kotlinx.coroutines.sync.Mutex() }.withLock {
                // The upload runs with the save flow free; what it proved is written under it, as every record is.
                val copies = background.locked { queued(game, player) }
                for (copy in copies) if (uploadClaimed(copy, player, background)) background.recorded()
            }
        }
    }

    /**
     * [keepAll] for a caller not holding the save flow: each upload runs without it, and only reading
     * the queue and recording a verified copy hold it. Without a background, [keepAll] under [withSaveFlow].
     */
    suspend fun keepAllQueued(libraryId: String, withSaveFlow: suspend (suspend () -> Unit) -> Unit) {
        val background = background ?: return withSaveFlow { keepAll(libraryId) }
        val copies = background.locked { saves.queuedCopies().filter { it.game.backendId == libraryId && belongsToCurrentServer(it) } }
        for (copy in copies) {
            val player = plugins.player(copy.playerId) ?: plugins.playerIds().mapNotNull(plugins::player).firstOrNull { it.saveFolderId() == copy.playerKey }
                ?: continue
            uploadClaimed(copy, player, background)
        }
    }

    /** Copies being uploaded off the save flow. Any other upload of the same copy skips it, so RomM gets one Backup. */
    private val uploading = java.util.concurrent.ConcurrentHashMap.newKeySet<StagedSaveCopy>()

    /**
     * Uploads [copy] once, and records it under the save flow. False when another upload has it,
     * it left the queue meanwhile, or RomM did not verify it.
     */
    private suspend fun uploadClaimed(copy: StagedSaveCopy, player: Player, background: BackgroundUploads): Boolean {
        if (!uploading.add(copy)) return false
        try {
            if (!background.locked { copy in saves.queuedCopies() }) return false
            val kept = upload(copy, player) ?: return false
            return background.locked { (copy in saves.queuedCopies()).also { if (it) record(copy, kept, player) } }
        } finally {
            uploading.remove(copy)
        }
    }

    fun hasQueued(game: Game, player: Player): Boolean = queued(game, player).isNotEmpty()

    private fun queued(game: Game, player: Player) = saves.queuedCopies().filter {
        it.game.backendId == game.backendId && it.game.remoteKey == game.remoteKey && it.playerKey == player.saveFolderId() && belongsToCurrentServer(it)
    }

    /** A successful connection retries every queued game, including incidents closed in an older process. */
    suspend fun keepAll(libraryId: String) {
        for (copy in saves.queuedCopies().filter { it.game.backendId == libraryId && belongsToCurrentServer(it) }) {
            val player = plugins.player(copy.playerId) ?: plugins.playerIds().mapNotNull(plugins::player).firstOrNull { it.saveFolderId() == copy.playerKey }
            if (player != null) keepCopy(copy, player)
        }
    }

    private fun belongsToCurrentServer(copy: StagedSaveCopy) = copy.origin == null || copy.origin == rommOrigin()

    private suspend fun keepCopy(copy: StagedSaveCopy, player: Player) {
        // A background upload of this copy records it when it verifies; a second one would add a duplicate.
        if (copy in uploading) return
        val kept = upload(copy, player) ?: return
        record(copy, kept, player)
    }

    /** The verified Backup ids for [copy], or null: offline, unsupported backends and uncertain uploads leave it queued. */
    private suspend fun upload(copy: StagedSaveCopy, player: Player): List<String>? = try {
        val library = plugins.library(copy.game.backendId) ?: throw PluginException.Unavailable("No save backend")
        val observed = ObservedSaves(listOf(copy.slot))
        val kept = if (copy.origin != null) keepRommRepairBackup(library, copy.game, player, observed, copy.origin)
            else library.keepAsBackups(copy.game, player, observed)
        if (kept.size != 1 || kept.single().isBlank()) throw PluginException.Unavailable("Backup did not verify")
        kept
    } catch (cancelled: CancellationException) { throw cancelled
    } catch (_: Exception) { null }

    /** Notes a verified Backup on the incidents that staged it, then drops it from the queue. Caller holds saveFlow. */
    private fun record(copy: StagedSaveCopy, kept: List<String>, player: Player) {
        try {
            // A first-link stop takes only copies kept on its own server as its candidate.
            store.incidents().filter { it.playerKey == copy.playerKey && copy.slot.contentUri in it.staged &&
                (!it.firstLink || it.subject?.origin == copy.origin) }.forEach { current ->
                val candidate = if (current.quarantineSourceUri == copy.slot.contentUri) kept.single() else current.quarantineBackupId
                store.put(current.copy(kept = (current.kept + kept).distinct(),
                    staged = current.staged.filterNot { it == copy.slot.contentUri }, quarantineBackupId = candidate))
            }
            saves.removeQueuedCopy(copy)
            if (copy.notifyOutsideBackup) outsideBackup(copy.game, player)
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (_: Exception) {
            // The copy stays queued; the next keep finds it verified on RomM by its hash and records it then.
        }
    }
}

/** How [SaveIncidentCopies] uploads Backups without holding up a launch or a return. */
internal class BackgroundUploads(
    /** Starts [work] on the app's scope. */
    val launch: (suspend () -> Unit) -> Unit,
    /** Runs its work holding the save flow, as every incident record is written. */
    private val withSaveFlow: suspend (suspend () -> Unit) -> Unit,
    /** A verified copy was recorded: a repair waiting for RomM to hold it may go on. Called without the save flow. */
    val recorded: () -> Unit = {},
) {
    suspend fun <T> locked(work: suspend () -> T): T {
        var result: T? = null
        var done = false
        withSaveFlow {
            result = work()
            done = true
        }
        check(done)
        @Suppress("UNCHECKED_CAST")
        return result as T
    }
}

/**
 * Whether the device's [hash] is progress RomM has never seen, against a slot head it can verify.
 * Every version RomM lists for the game counts as seen: the slot's head and older versions, other
 * slots, and unslotted Backups, from any device. A head without a hash can't be compared, so it
 * never raises the stop.
 */
internal fun firstLinkDiffers(hash: String, slot: String, versions: List<app.foldcade.plugins.romm.RommRepairSave>): Boolean {
    val head = versions.firstOrNull { it.slot == slot } ?: return false
    if (head.hash.isBlank()) return false
    return versions.none { it.hash.isNotBlank() && it.hash.equals(hash, ignoreCase = true) }
}

internal fun Player.sharesSwitchSave(game: Game, spots: List<SaveSpot>) =
    game.backendId == ROMM_LIBRARY_ID && (this is PeanutsRecompPlayer || this is HokkaidoPlayer || this is Swap2NativePlayer || this is EdenPlayer &&
        spots.singleOrNull()?.slot == EdenPlayer.SLOT)

private fun Player.firstLinkFolderIdentity(uri: String) =
    storageIdentity(if (this is PeanutsRecompPlayer) peanutsFolderKey(uri) else uri)

/** A bypassed session can belong to the other player or to a different account or save root. */
internal fun SaveIncident.matchesFirstLinkDestination(player: Player, spots: List<SaveSpot>, session: EdenSaveSession? = null): Boolean {
    if (subject?.playerId != player.id || playerKey != player.saveFolderId()) return false
    if (!player.usesSwitchAccounts && player !is PeanutsRecompPlayer && player !is Swap2NativePlayer &&
        player !is DualScreenPlayer) return true
    val spot = spots.singleOrNull() ?: return false
    if (bound?.identity != player.firstLinkFolderIdentity(spot.folderUri)) return false
    return !player.usesSwitchAccounts || session?.repairKey()?.let { it == subject?.edenContext } == true
}

/** Null leaves ordinary reconciliation in charge. Known progress can be replaced without uploading it again. */
internal sealed interface FirstLinkResult {
    data class Stop(val incident: SaveIncident) : FirstLinkResult
    data object Known : FirstLinkResult
}

internal typealias FirstLinkCheck = suspend (GameRoute, Game, Player, LaunchTarget?, List<SaveSpot>, ObservedSaves, EdenSaveSession?) -> FirstLinkResult?

/** The first-link stop a Play anyway session answers to, persisted in its return record. */
internal data class FirstLinkSession(val incidentId: String, val origin: String)

/** First-link stops are keyed by server, so one server's stop never overwrites another's. */
internal fun firstLinkIncidentId(game: Game, player: Player, origin: String) =
    "${regressionIncidentId(game, player)}:firstLink:${md5Hex(origin.toByteArray())}"
