package app.foldcade

import app.foldcade.plugins.gbads.DualScreenPlayer
import app.foldcade.plugins.emulators.FlycastPlayer
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.GameActivity
import app.foldcade.api.plugin.HostedSaveFolder
import app.foldcade.api.plugin.Player
import app.foldcade.api.plugin.SaveFolderHolder
import app.foldcade.api.plugin.SaveDeclaration
import app.foldcade.api.plugin.SaveSyncState
import app.foldcade.language.SaveStatus
import app.foldcade.language.SaveIssue
import app.foldcade.language.*
import app.foldcade.plugins.emulators.EmulatorPlayer
import app.foldcade.plugins.recomp.PeanutsRecompPlayer
import app.foldcade.plugins.retroarch.RetroArchPlayer
import kotlin.coroutines.cancellation.CancellationException

/** A bridge card declaration needs none of the hosted-folder setup. */
internal val Player.hostedSetup: HostedSaveFolder?
    get() = (this as? HostedSaveFolder)?.takeUnless {
        this is app.foldcade.plugins.duckstation.DuckStationPlayer && usesOwnCards
    }

/** Player-level setup, independent of the file format or a particular game's slots. */
internal fun playerSaveIssue(player: Player?, sync: SaveSyncState?, setup: String?): SaveIssue? = when {
    player?.hostedSetup?.hostedFolderInUse() == false -> SaveIssue.HostedFolder
    player is SaveFolderHolder && player !is HostedSaveFolder && !player.hasSaveFolder() -> SaveIssue.NoFolder
    player is PeanutsRecompPlayer && sync != SaveSyncState.Syncing -> SaveIssue.NeedsSetup
    sync is SaveSyncState.NeedsSetup || setup != null -> SaveIssue.NeedsSetup
    else -> null
}

internal data class GameSaveSupport(val declarations: List<SaveDeclaration>, val supportsSync: Boolean)

/** Pure plugin metadata, cached by the shell per player and game. */
internal fun readGameSaveSupport(game: Game, player: Player?): GameSaveSupport = try {
    GameSaveSupport(player?.saveDeclarations(game).orEmpty(), player?.supportsSaveSync(game) == true)
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    GameSaveSupport(emptyList(), player is SaveFolderHolder || player is HostedSaveFolder)
}

/**
 * What a game file's type alone says about its save, before Foldcade reads it: an Azahar `.zcci`
 * names no title, Dolphin syncs only ISO and GCM, and Xendroid+ syncs only a disc image: not a
 * compressed `.zar`, and not an extracted game or a package, which no RomM copy can match.
 * Fractal syncs only a `.wua`: a Wii U game folder is served by RomM as a zip, and a disc image
 * or a loose `.rpx` doesn't name its game without decrypting it.
 * Null when only the file's contents can tell.
 */
internal fun fileSpotIssue(player: Player, fileName: String?): SpotFact.Unresolved? {
    if (player is app.foldcade.plugins.fractal.FractalPlayer && fileName != null && !app.foldcade.plugins.fractal.FractalPlayer.syncsFile(fileName))
        return SpotFact.Unresolved(SpotIssue.UnsupportedImage, SaveRouteCopy.wiiUNotWua)
    if (player is app.foldcade.plugins.xendroid.XendroidPlayer && fileName != null && app.foldcade.localfolder.isXbox360FolderGameFile(fileName))
        return SpotFact.Unresolved(SpotIssue.UnsupportedImage, SaveRouteCopy.xbox360FolderGame)
    val extension = fileName?.substringAfterLast('.', "")?.lowercase(java.util.Locale.ROOT)?.takeIf { it.isNotEmpty() } ?: return null
    return when {
        player is FlycastPlayer && player.bridgeLinked && extension != "gdi" -> SpotFact.Unresolved(SpotIssue.UnsupportedImage,
            SaveProtectionCopy.unsupportedFormat(extension.uppercase(java.util.Locale.ROOT), "GDI"))
        player is app.foldcade.plugins.azahar.AzaharPlayer && extension == "zcci" -> SpotFact.Unresolved(SpotIssue.NoTitleId, SaveRouteCopy.zcci)
        player is app.foldcade.plugins.dolphin.DolphinPlayer && extension !in setOf("iso", "gcm") -> SpotFact.Unresolved(SpotIssue.UnsupportedImage,
            SaveProtectionCopy.unsupportedFormat(extension.uppercase(java.util.Locale.ROOT), "ISO and GCM"))
        player is app.foldcade.plugins.xendroid.XendroidPlayer && extension == "zar" -> SpotFact.Unresolved(SpotIssue.UnsupportedImage, SaveRouteCopy.zar)
        else -> null
    }
}

/** An emulator, synced or not, as opposed to a partner, a stream or an app that keeps its own saves. */
internal fun isSaveEmulator(player: Player, supportsSync: Boolean): Boolean =
    player.needsLocalFile || player is EmulatorPlayer || supportsSync

/** Reads only player declarations and the host's cached checks; never reads a card on a frame. */
internal fun gameSaveHealth(
    game: Game,
    player: Player?,
    onServer: Boolean,
    waiting: Boolean,
    sync: SaveSyncState? = null,
    setup: String? = null,
    reachable: Boolean? = null,
    saves: GameSaveSupport = readGameSaveSupport(game, player),
    location: LocationFact? = null,
    offDevice: OffDeviceFact? = null,
    incidents: List<SaveIncident> = emptyList(),
    playedHere: Boolean = false,
    waitingSinceMillis: Long? = null,
    spotIssue: SpotIssue? = null,
    spotDetail: String? = null,
    /** The game file's name as the catalog recorded it, for what its type alone says before any launch. */
    fileName: String? = null,
): SaveStatus {
    val (declarations, supportsSync) = saves
    val emulator = player != null && isSaveEmulator(player, supportsSync)
    val keeper = when {
        player == null -> SaveKeeper.NoPlayer
        emulator && supportsSync -> SaveKeeper.Emulator(player.displayName)
        emulator -> SaveKeeper.LaunchOnly(player.displayName)
        player.id.startsWith("droiddeck") -> SaveKeeper.Partner("DroidDeck", "Steam Cloud")
        player.id.startsWith("gamenative") -> SaveKeeper.Partner("GameNative", null)
        // A stream's adapter can come from an APK plugin with its own id: the game's backend says what it is.
        player.id.contains("moonlight") || game.backendId == "moonlight" || game.platformId == "moonlight" -> SaveKeeper.HostComputer
        else -> SaveKeeper.App
    }
    val issue = playerSaveIssue(player, sync, setup) ?: SaveIssue.NoSlot.takeIf {
        supportsSync && (declarations.isEmpty() || player !is DualScreenPlayer &&
            declarations.any { it.locationUri == null } || reachable == false)
    }
    val bound = declarations.firstOrNull()?.locationUri?.let { FolderRef(storageIdentity(it), runCatching { folderPathLabel(it) }.getOrDefault(it)) }
    val location = if (issue != null) LocationFact.Missing(issue) else location ?: when {
        bound != null -> LocationFact.Bound(bound)
        else -> LocationFact.NotApplicable
    }
    val coreIssue = (player as? RetroArchPlayer)?.unsupportedSaveFormat("")
    // A folder game has no catalog file name, so its document names the file it starts from.
    val file = fileName ?: game.takeIf {
        (player is app.foldcade.plugins.xendroid.XendroidPlayer || player is app.foldcade.plugins.fractal.FractalPlayer) &&
            it.backendId == app.foldcade.localfolder.LocalFolderBackend.ID
    }
        ?.let { app.foldcade.localfolder.LocalFolderBackend.fileNameOf(it.remoteKey) }
    val fileIssue = player?.let { fileSpotIssue(it, file) }
    val spot = when {
        coreIssue != null -> SpotFact.Unresolved(SpotIssue.UnsupportedSaveFormat, coreIssue)
        // A pending return needs recovery even if the linked folder has since lost its evidence.
        player is PeanutsRecompPlayer && reachable == false && spotIssue == SpotIssue.Unreadable ->
            SpotFact.Unresolved(spotIssue, spotDetail)
        // A held Eden save can trigger a receipt check before Peanuts has a folder.
        player is PeanutsRecompPlayer && supportsSync && sync != SaveSyncState.Syncing ->
            SpotFact.Unresolved(SpotIssue.PlayerSetup, (sync as? SaveSyncState.NeedsSetup)?.steps ?: player.saveSyncScope.pendingDetail)
        reachable == false -> SpotFact.Unresolved(spotIssue ?: fileIssue?.reason ?: SpotIssue.NoTitleId, spotDetail ?: fileIssue?.detail)
        // Known before the first launch: the file's type alone means its save has no place.
        reachable == null && fileIssue != null -> fileIssue
        reachable == true -> SpotFact.Resolved
        else -> SpotFact.Unchecked
    }
    // Where a save can go is structural first: a receipt read from a local library, or a signed-out
    // server, can't make a launch-only emulator sync or give a folder game a RomM copy (§7.1).
    val destination = when {
        !supportsSync && emulator -> OffDeviceFact.NoDestination(NoDestinationWhy.PlayerCantSync)
        !onServer && emulator -> OffDeviceFact.NoDestination(NoDestinationWhy.NotOnRomm)
        else -> offDevice ?: OffDeviceFact.Unknown
    }
    return deriveSaveStatus(SaveFacts(keeper, location, spot, destination,
        if (waiting) waitingSinceMillis ?: 0 else null, incidents, playedHere))
}

/** Read the ledger after work settles, rather than competing with an active sync's ROM lock. */
internal fun GameActivity.refreshesSaveHealth(): Boolean = this is GameActivity.Synced || this == GameActivity.Idle
