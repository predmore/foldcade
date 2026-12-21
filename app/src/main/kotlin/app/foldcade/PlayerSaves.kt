package app.foldcade

import app.foldcade.plugins.gbads.DsApp
import app.foldcade.plugins.gbads.DualScreenPlayer
import app.foldcade.plugins.gbads.PokeDaisyPlayer
import app.foldcade.plugins.swap2native.Swap2NativePlayer
import app.foldcade.plugins.emulators.M64PlusPlayer
import app.foldcade.plugins.emulators.M64Location
import app.foldcade.plugins.emulators.M64Rom
import app.foldcade.plugins.emulators.m64Rom
import app.foldcade.plugins.emulators.FlycastPlayer
import app.foldcade.plugins.emulators.flycastCard
import app.foldcade.plugins.emulators.flycastSetup
import app.foldcade.plugins.hokkaido.HokkaidoPlayer
import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.core.net.toUri
import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.FirmwareBytes
import app.foldcade.api.plugin.FirmwareOffer
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.GameFileReader
import app.foldcade.api.plugin.HostedSaveFolder
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.api.plugin.LibraryBackend
import app.foldcade.api.plugin.ObservedSaves
import app.foldcade.api.plugin.ObservedSlot
import app.foldcade.api.plugin.PlacedSave
import app.foldcade.api.plugin.Player
import app.foldcade.api.plugin.SaveFolderAccess
import app.foldcade.api.plugin.SaveFolderEntry
import app.foldcade.api.plugin.SaveFolderHolder
import app.foldcade.api.plugin.SaveFolderPart
import app.foldcade.api.plugin.SaveFolderSearch
import app.foldcade.api.plugin.SaveArchiveFilter
import app.foldcade.language.SpotFact
import app.foldcade.language.SpotIssue
import app.foldcade.language.homeGameId
import app.foldcade.language.homeGameKey
import app.foldcade.plugins.dolphin.DolphinPlayer
import app.foldcade.plugins.duckstation.DuckStationPlayer
import app.foldcade.plugins.dolphin.DolphinCard
import app.foldcade.plugins.dolphin.gameCubeDisc
import app.foldcade.plugins.dolphin.readDolphinCard
import app.foldcade.plugins.aps3e.Aps3ePlayer
import app.foldcade.plugins.aps3e.readAps3eSavePath
import app.foldcade.plugins.fractal.FractalPlayer
import app.foldcade.plugins.xendroid.XendroidPlayer
import app.foldcade.plugins.eden.EdenPlayer
import app.foldcade.plugins.eden.EdenProfile
import app.foldcade.plugins.eden.switch2TitleId
import app.foldcade.plugins.eden.edenAccountSaves
import app.foldcade.language.HokkaidoCopy
import app.foldcade.plugins.eden.edenProgramSaves
import app.foldcade.plugins.eden.switchProgramIds
import app.foldcade.plugins.eden.switchProgramOwner
import kotlinx.serialization.json.Json
import app.foldcade.plugins.explus.ExPlusPlayer
import app.foldcade.plugins.melonds.MelonDsPlayer
import app.foldcade.plugins.recomp.PeanutsCatalog
import app.foldcade.plugins.recomp.PeanutsRecompPlayer
import app.foldcade.plugins.recomp.UnleashedRecompPlayer
import app.foldcade.plugins.romm.rommSyncedSave
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FileInputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.SortedMap
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.coroutines.cancellation.CancellationException

/**
 * One save file in a player's folder: the [slot] a library knows, the folder
 * the user picked for the player, and the file name the player uses there.
 * A player that keeps the slot as [folders] has them moved as one zip, which
 * [fileName] then names.
 */
internal data class SaveSpot(
    val slot: String,
    val folderUri: String,
    val fileName: String,
    val folders: List<SaveFolderPart> = emptyList(),
    /** Set when the folders are found by name at read time, rather than named up front. */
    val search: SaveFolderSearch? = null,
    val filter: SaveArchiveFilter? = null,
    /** Pending returns can remember that a filter was used, but cannot store the filter itself. */
    val requiresFilter: Boolean = filter != null,
    val m64Package: String? = null,
    /** The player verified absence after placement. Older records have no such proof. */
    val emptyAtLaunch: Boolean = false,
) {
    val missingFilter: Boolean get() = requiresFilter && filter == null
}

/** Check the actual destination before allowing a library to make this save its head. */
internal fun PlayerSaves.playerForPlacement(player: Player, spots: List<SaveSpot>): Player = object : Player by player {
    override fun canPlaceSave(slot: String, bytes: ByteArray): Boolean {
        val conflicts = linkedSetOf<String>()
        val accepted = player.canPlaceSave(slot, bytes) && this@playerForPlacement.canPlaceSave(spots, slot, bytes, conflicts)
        if (conflicts.isNotEmpty()) throw UnresolvedSaveNotPlaced(incompatible = true, programConflicts = conflicts)
        return accepted
    }
}

internal data class StagedSaveCopy(val game: Game, val playerKey: String, val playerId: String, val slot: ObservedSlot, val origin: String?,
    val notifyOutsideBackup: Boolean = false)

/**
 * Held while the shell checks a save file and writes it, and while a player
 * changes a file in a folder Foldcade hosts, see [HostedSavesProvider]. A
 * player's write then lands before the check, which sees it, or after the
 * write, and never between them.
 */
internal object SaveFileLock

/** A file or folder below a folder, at [path] below it, separated by `/`. */
internal data class SaveEntry(
    val path: String,
    val uri: String,
    val isFolder: Boolean,
    val size: Long = -1,
)

internal data class StorageSaveFile(val uri: String, val size: Long?)

/** One document directly inside a folder. [size] is -1 when the provider does not say. */
internal data class SaveChild(
    val name: String,
    val uri: String,
    val isFolder: Boolean,
    val size: Long,
    val modifiedMillis: Long = 0L,
)

/** Positioned reads from one open document, held only for the duration of a health check. */
internal interface SaveDocumentRead : java.io.Closeable {
    fun read(offset: Long, length: Int): ByteArray?
}

/** Content-resolver work [PlayerSaves] needs, so its decisions run on the JVM in tests. */
internal interface SaveDocuments {
    /** Size and modification time in nanoseconds, when the provider exposes a regular file. */
    fun fileVersion(uri: String): Pair<Long, Long>? = null

    /** Display name of the document at [uri], or null. */
    fun displayName(uri: String): String?

    /**
     * The document at [name] inside the tree [folderUri], or null. [name] may
     * hold folders separated by `/`.
     */
    fun find(folderUri: String, name: String): String?

    /**
     * A new empty document at exactly [name] inside [folderUri], or null.
     * A folder [name] holds is created when it is missing.
     */
    fun create(folderUri: String, name: String): String?

    fun read(uri: String): ByteArray?

    /** Hold Peanuts' SaveStore lock across a snapshot or placement. In-memory documents have no external writer. */
    fun lockPeanuts(folderUri: String, id: String): java.io.Closeable? = java.io.Closeable {}

    /** Path of a regular file opened by a provider, when the descriptor exposes it. */
    fun absolutePath(uri: String): String? = null

    /** Whole-file read within a caller's limit, including when the provider has no size. */
    fun readBounded(uri: String, limit: Int): ByteArray? = read(uri)?.takeIf { it.size <= limit }

    /** Replaces the whole document. */
    fun write(uri: String, bytes: ByteArray)

    /** True when the document is gone. A folder goes with all it holds. */
    fun delete(uri: String): Boolean

    /** Up to [size] bytes from the start of the document at [uri], or null. */
    fun head(uri: String, size: Int): ByteArray? = null

    /** MD5 of the document at [uri], or null when it cannot be read. */
    fun md5(uri: String): String? = read(uri)?.let(::md5Hex)

    /** Firmware hashing participates in the launch's interruptible worker. */
    fun firmwareMd5(uri: String): String? = md5(uri)

    /** Android publishes new files only. Older document adapters retain their marked-write contract. */
    val firmwareNewOnly: Boolean get() = false

    /**
     * Copies [sourceUri] onto [targetUri], replacing it. False when the source
     * cannot be read or the copy cannot be written.
     */
    fun copy(sourceUri: String, targetUri: String): Boolean {
        val bytes = read(sourceUri) ?: return false
        return try {
            write(targetUri, bytes)
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Length of the document at [uri], in bytes, or null when it is not known.
     * The default reads the document. A streaming implementation reports the
     * length without reading it, so a large file is not held to decide that.
     */
    /** Firmware copies flush their file descriptor before publication when the provider supports it. */
    fun copyFirmware(source: String, target: String): Boolean = copy(source, target)

    /** Renames a newly made document within its parent, or null. Firmware publication only. */
    fun renameFirmware(uri: String, leaf: String): String? = null

    /** Atomic publication of a new firmware file; null asks for the compatibility writer. */
    fun publishFirmware(folder: String, name: String, source: String, hash: String, header: ByteArray): Boolean? = null

    fun length(uri: String): Long? = read(uri)?.size?.toLong()

    /**
     * Up to [length] bytes at [offset], fewer at the end of the file, or null
     * when it cannot be read. The default reads nothing.
     */
    fun readAt(uri: String, offset: Long, length: Int): ByteArray? = null

    /** One open handle for several positioned reads. Implementations without handles keep their ordinary reads. */
    fun openRead(uri: String): SaveDocumentRead? = object : SaveDocumentRead {
        override fun read(offset: Long, length: Int) = readAt(uri, offset, length)
        override fun close() = Unit
    }

    /**
     * Everything below the folder at [name] inside [folderUri], or null when
     * there is no such folder. Throws when a folder cannot be listed, so a
     * folder that is there is never taken for one that is not.
     */
    fun list(folderUri: String, name: String): List<SaveEntry>? = null

    /** Makes the folder at exactly [name] inside [folderUri], and those it is in. False when it could not. */
    fun createFolder(folderUri: String, name: String): Boolean = false

    /** The names directly inside the tree [folderUri], or null when it cannot be listed. */
    fun childNames(folderUri: String): List<String>? = null

    /**
     * The documents directly inside [path], or the tree itself when [path] is empty.
     * Null when that folder is missing. Throws when it cannot be listed.
     */
    fun children(folderUri: String, path: String): List<SaveChild>? = null
}

/** What the shell last placed in, or read from, each save file. */
internal interface SaveMarks {
    fun mark(key: String): String?

    fun setMark(key: String, hash: String)

    fun clearMark(key: String)
}

internal class FlycastCardOpen : HokkaidoNotPlaced("Close the game in Flycast before syncing.")

internal enum class VmuStatus { Clear, Open, Unverified }

/**
 * Moves a library's saves into the player's save folder before a launch, and
 * reads them back after the player returns. The shell touches only the one
 * file [Player.saveFileName] names in the folder the player declares, or the
 * folders [Player.saveFolders] names there, which move as one zip. A player can
 * instead name those folders by a search, see [Player.findSaveFolders]. The
 * shell finds them when it reads or writes, and sets the card up only on a launch.
 *
 * Nothing in the player's folder is overwritten unseen:
 * - a file whose hash differs from the last one the shell placed or read was
 *   written outside Foldcade, or by a session whose return was missed. It is
 *   handed to the library through [changedSince] before anything is placed;
 * - [place] refuses a file that changed again after that, or one it cannot read;
 * - a file about to be replaced is copied to [backups] first;
 * - a placed file is read back and must match the library's hash. A write that
 *   fails puts the old bytes back.
 * Folders follow the same rules, with the hash of their zip.
 *
 * A placement is recorded as pending before it writes. A failed write is undone,
 * or its leftover bytes are recorded as torn: those bytes are not progress, so
 * [changedSince] does not hand them over and the next [place] replaces them.
 * Folders still pending when read stopped part way, as when the app died, and
 * are recorded as torn too.
 * Callers run one save flow at a time. A zip handed over waits in [handover]
 * until the library has kept it.
 */
internal class PlayerSaves(
    internal val docs: SaveDocuments,
    private val marks: SaveMarks,
    private val backups: Path,
    private val handover: Path,
    private val edenGrant: (String) -> String? = { null },
    private val edenReadsAllowed: (Player) -> Boolean = { true },
    private val sharedStorageAuthority: String? = null,
    private val storageRestorePending: (Game) -> Boolean = { false },
    private val edenRoot: () -> String? = { null },
    private val peanutsInstall: () -> Long? = { 0L },
    private val bridge: SaveBridge? = null,
    val dsSpot: (DualScreenPlayer, String, DsCheck) -> SaveSpot = { _, _, _ -> throw SaveNotPlaced() },
    private val dsIdle: (DsApp) -> Unit = { throw SaveNotPlaced() },
    private val m64Name: (String, M64Rom) -> String? = { _, _ -> null },
    private val m64Route: (String) -> Pair<M64Location, String>? = { null },
    private val gameFile: (String) -> GameFileReader = { _ -> UnreadableGameFile },
) {
    /**
     * False when [folderUri], just picked for [player], holds none of its
     * [SaveFolderHolder.saveFolderMarkers], so it is not the player's folder and no
     * save would move through it. A player with no markers, or a folder that cannot
     * be listed, passes.
     */
    fun looksLikeSaveFolder(player: Player?, folderUri: String): Boolean {
        val markers = (player as? SaveFolderHolder)?.saveFolderMarkers.orEmpty()
        if (markers.isEmpty()) return true
        val names = try {
            docs.childNames(folderUri)
        } catch (_: Exception) {
            null
        } ?: return true
        return names.any { name -> markers.any { it.equals(name, ignoreCase = true) } }
    }

    /**
     * [forLaunch] is true on the way into the player and false on the way back.
     * A card is created or rewritten only on the way in. A slot whose setup
     * changed the folder is added to [changed], the same list a placed save uses,
     * so the player starts fresh and reads what was just written.
     */
    fun spots(
        player: Player,
        game: Game,
        target: LaunchTarget,
        forLaunch: Boolean = false,
        changed: MutableList<String>? = null,
        eden: EdenSaveAccess? = null,
    ): List<SaveSpot> {
        val uri = when (target) {
            is LaunchTarget.ContentUri -> target.uri
            is LaunchTarget.SharedFile -> target.uri
            else -> return emptyList()
        }
        if (player is DualScreenPlayer) return try {
            listOf(dsSpot(player, uri, if (forLaunch) DsCheck.Launch else DsCheck.Inspect))
        } catch (failure: SaveNotPlaced) {
            if (forLaunch) throw failure
            emptyList()
        }
        val romName = docs.displayName(uri) ?: return emptyList()
        val header by lazy {
            if (player.romHeaderSize > 0) docs.head(uri, player.romHeaderSize) ?: ByteArray(0) else ByteArray(0)
        }
        return resolveSpots(player, game, romName, { header }, gameFile(uri), forLaunch, changed, eden, uri)
    }

    /**
     * The Switch 2 title ID of a game Hokkaido played from [uri], for Banana Native's shader status. Read from the
     * file, with Hokkaido's keys when the save bridge reaches them; a NUP or a tagged name needs none. Null when unsure.
     */
    fun hokkaidoTitle(player: HokkaidoPlayer, uri: String): String? = try {
        // Hokkaido is handed a plain path when it can read shared storage, and a content link otherwise.
        val file = if (uri.startsWith("/")) java.io.File(uri) else null
        val name = file?.name ?: docs.displayName(uri)
        if (name == null) null else {
            val reader = object : GameFileReader by (file?.let(::PathGameFile) ?: gameFile(uri)) {
                override val fileName: String = name
            }
            // Hokkaido's keys only help NSP and XCI headers. Without the bridge a NUP or a tagged name still has its ID.
            val folder = try {
                (player.linkedTree?.let { edenSaveAccess(player, it) } as? EdenSaveAccess.Ready)?.let { edenFolderAccess(player, it.dataUri) }
            } catch (cancelled: CancellationException) { throw cancelled }
              catch (_: Exception) { null }
            switch2TitleId(reader, folder ?: NoSaveFolder)
        }
    } catch (cancelled: CancellationException) { throw cancelled }
      catch (_: Exception) { null }

    /** Only a bound VMU needs verification. A failed check of that card must block teardown. */
    fun flycastCardStatus(spots: List<SaveSpot>): VmuStatus {
        val card = spots.firstOrNull { it.slot == FlycastPlayer.SLOT } ?: return VmuStatus.Clear
        return try {
            if (checkBridge(card, writing = false)?.open == true) VmuStatus.Open else VmuStatus.Clear
        } catch (_: FlycastCardOpen) {
            VmuStatus.Open
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            VmuStatus.Unverified
        }
    }

    fun hasFlycastCard(target: LaunchTarget): Boolean {
        val uri = (target as? LaunchTarget.ContentUri)?.uri ?: (target as? LaunchTarget.SharedFile)?.uri ?: return false
        return try { namedGameFile(uri)?.let(::flycastCard) != null }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { false }
    }

    private fun flycastIssue(folder: String, product: String): String? {
        if (!isDataBridge(folder) || folderDocumentId(folder) != "$FLYCAST_HOME/data" || bridge?.holds(folder) != true)
            return HokkaidoCopy.unavailable
        val config = docs.readBounded(folderDocumentUri(folder, "$FLYCAST_HOME/emu.cfg"), 1024 * 1024)
        return flycastSetup(config, product)
    }

    /** A reason backed by the file type and the adapter’s existing setup checks. */
    fun unresolvedSpot(player: Player, game: Game, target: LaunchTarget): app.foldcade.language.SpotFact.Unresolved {
        try {
            val uri = when (target) { is LaunchTarget.ContentUri -> target.uri; is LaunchTarget.SharedFile -> target.uri; else -> null }
            if (player is DualScreenPlayer && uri != null) {
                val detail = try {
                    dsSpot(player, uri, DsCheck.Diagnose)
                    null
                } catch (failure: UnresolvedSaveNotPlaced) { failure.detail }
                  catch (failure: HokkaidoNotPlaced) { failure.detail }
                return SpotFact.Unresolved(SpotIssue.PlayerSetup, detail)
            }
            val name = uri?.let(docs::displayName)
            if (name != null && player.usesSwitchAccounts) return unresolvedEdenSpot(player, game)
            var gameCardRead = false
            if (player is app.foldcade.plugins.retroarch.RetroArchPlayer) player.unsupportedSaveFormat(name.orEmpty())?.let { detail ->
                return app.foldcade.language.SpotFact.Unresolved(app.foldcade.language.SpotIssue.UnsupportedSaveFormat, detail)
            }
            if (name == null) return app.foldcade.language.SpotFact.Unresolved(app.foldcade.language.SpotIssue.Unreadable)
            val folder = player.saveDeclarations(game).firstOrNull()?.locationUri
            if (player is FlycastPlayer && folder != null) {
                fileSpotIssue(player, name)?.let { return it }
                val card = namedGameFile(uri)?.let(::flycastCard) ?: return SpotFact.Unresolved(SpotIssue.NoTitleId)
                flycastIssue(folder, card.product)?.let { return SpotFact.Unresolved(SpotIssue.PlayerSetup, it) }
            }
            if (player is Aps3ePlayer && folder != null) {
                val path = if (providerSaveRootPackage(player, folder) != null)
                    readAps3eSavePath(folderAccess(player, folder, allowWrite = false)) else null
                aps3eSaveConfigDetail(path)?.let { return SpotFact.Unresolved(SpotIssue.Unreadable, it) }
            }
            if (player is XendroidPlayer && folder != null) {
                if (providerSaveRootPackage(player, folder) == null)
                    return SpotFact.Unresolved(SpotIssue.Unreadable, app.foldcade.language.SaveProtectionCopy.xendroidOwnFolder)
                // A profile or content folder is Xendroid+'s for every game. Otherwise only this game's file is left.
                (saveSync(player, folder) as? app.foldcade.api.plugin.SaveSyncState.NeedsSetup)?.let {
                    return SpotFact.Unresolved(SpotIssue.PlayerSetup, it.steps)
                }
                fileSpotIssue(player, name)?.let { return it }
                return SpotFact.Unresolved(SpotIssue.NoTitleId, app.foldcade.language.SaveRouteCopy.noXbox360TitleId)
            }
            if (player is FractalPlayer && folder != null) {
                if (providerSaveRootPackage(player, folder) == null)
                    return SpotFact.Unresolved(SpotIssue.Unreadable, app.foldcade.language.SaveProtectionCopy.fractalOwnFolder)
                // Storage kept outside the data folder is Fractal's for every game. Otherwise only this game's file is left.
                (saveSync(player, folder) as? app.foldcade.api.plugin.SaveSyncState.NeedsSetup)?.let {
                    return SpotFact.Unresolved(SpotIssue.PlayerSetup, it.steps)
                }
                fileSpotIssue(player, name)?.let { return it }
                return SpotFact.Unresolved(SpotIssue.NoTitleId, app.foldcade.language.SaveRouteCopy.noWiiUTitleId)
            }
            if (folder != null && player is app.foldcade.plugins.armsx2.ArmsX2Player) {
                val config = player.cardConfig(folderAccess(player, folder, allowWrite = false))
                if (config.directory == null) return app.foldcade.language.SpotFact.Unresolved(app.foldcade.language.SpotIssue.Unreadable,
                    if (config.nativeReadable) app.foldcade.language.SaveProtectionCopy.armsX2CardOutside
                    else app.foldcade.language.SaveProtectionCopy.armsX2ConfigUnavailableDetail)
                val card = player.gameSaveState(folderAccess(player, folder, allowWrite = false), gameFile(uri))
                if (card is app.foldcade.api.plugin.SaveSyncState.NeedsSetup)
                    return app.foldcade.language.SpotFact.Unresolved(app.foldcade.language.SpotIssue.CardNotFolder, card.steps)
                // This game's card answered; the global card can't say more about it.
                gameCardRead = card != null
            }
            val extension = name.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT)
            if (player is DolphinPlayer && extension !in setOf("iso", "gcm")) return app.foldcade.language.SpotFact.Unresolved(app.foldcade.language.SpotIssue.UnsupportedImage,
                app.foldcade.language.SaveProtectionCopy.unsupportedFormat(extension.uppercase(java.util.Locale.ROOT).ifEmpty { "This file type" }, "ISO and GCM"))
            if (player is DolphinPlayer && folder != null) {
                val disc = gameCubeDisc(gameFile(uri)) ?: return app.foldcade.language.SpotFact.Unresolved(app.foldcade.language.SpotIssue.NoTitleId)
                when (readDolphinCard(folderAccess(player, folder, allowWrite = false), disc)) {
                    DolphinCard.Unknown -> return app.foldcade.language.SpotFact.Unresolved(app.foldcade.language.SpotIssue.Unreadable,
                        app.foldcade.language.SaveProtectionCopy.cantReadConfig)
                    DolphinCard.OtherDevice -> return SpotFact.Unresolved(SpotIssue.CardNotFolder, app.foldcade.language.Copy.dolphinFolderCard)
                    is DolphinCard.Custom -> return SpotFact.Unresolved(SpotIssue.CardNotFolder, app.foldcade.language.SaveProtectionCopy.dolphinCustomCardSteps)
                    DolphinCard.Default -> Unit
                }
            }
            val sync = if (gameCardRead) null else folder?.let { saveSync(player, it) }
            if (sync is app.foldcade.api.plugin.SaveSyncState.NeedsSetup) return app.foldcade.language.SpotFact.Unresolved(app.foldcade.language.SpotIssue.CardNotFolder, sync.steps)
            if (player is app.foldcade.plugins.explus.ExPlusPlayer && extension in setOf("zip", "7z")) return app.foldcade.language.SpotFact.Unresolved(app.foldcade.language.SpotIssue.ArchiveName)
            if (player.romHeaderSize > 0 && docs.head(uri!!, player.romHeaderSize) == null) return app.foldcade.language.SpotFact.Unresolved(app.foldcade.language.SpotIssue.Unreadable)
            return app.foldcade.language.SpotFact.Unresolved(app.foldcade.language.SpotIssue.NoTitleId)
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (_: Exception) { return app.foldcade.language.SpotFact.Unresolved(app.foldcade.language.SpotIssue.Unreadable) }
    }

    /** ARMSX2 needs the player to settle this game's card, so a card held at launch may not be the one it played on. */
    fun armsX2CardNeedsSetup(player: app.foldcade.plugins.armsx2.ArmsX2Player, game: Game, uri: String): Boolean =
        armsX2CardState(player, game, uri) is app.foldcade.api.plugin.SaveSyncState.NeedsSetup

    /** What this game's ARMSX2 card is now, or null when it can't be read. */
    fun armsX2CardState(player: app.foldcade.plugins.armsx2.ArmsX2Player, game: Game, uri: String): app.foldcade.api.plugin.SaveSyncState? = try {
        player.saveDeclarations(game).firstOrNull()?.locationUri?.let { folder ->
            player.gameSaveState(folderAccess(player, folder, allowWrite = false), gameFile(uri))
        }
    } catch (cancelled: CancellationException) { throw cancelled
    } catch (_: Exception) { null }

    fun romDisplayName(uri: String): String? = docs.displayName(uri)

    fun namedGameFile(uri: String): GameFileReader? {
        val name = romDisplayName(uri) ?: return null
        return object : GameFileReader by gameFile(uri) {
            override val fileName: String = name
        }
    }

    /** Resolve against another readable root without rebinding the installed player or writing it. */
    fun probeSpots(player: Player, game: Game, target: LaunchTarget, root: String): List<SaveSpot> =
        spots(playerAtSaveRoot(player, root), game, target, forLaunch = false)

    private class AtSaveRoot(val original: Player, private val root: String) : Player by original {
        override fun saveDeclarations(game: Game) = original.saveDeclarations(game).map { it.copy(locationUri = root) }
    }

    private fun playerAtSaveRoot(player: Player, root: String): Player =
        AtSaveRoot(player, root)

    /** Stable, durable bytes for incident recovery. Never handed to ordinary slot reconciliation. */
    fun stageLiveCopy(game: Game, player: Player, spot: SaveSpot): String? {
        val bytes = readSpot(spot, strict = true, limit = SAVE_ZIP_LIMIT)?.first ?: return null
        if (bytes.size > 256 * 1024 * 1024) throw SaveNotPlaced()
        return stageCopy(game, player, spot, bytes)
    }

    fun stageCopies(game: Game, player: Player, spots: List<SaveSpot>, origin: String? = null,
        notifyOutsideBackup: Boolean = false): ObservedSaves = ObservedSaves(spots.mapNotNull { spot ->
        val bytes = readSpot(spot, strict = true, limit = SAVE_ZIP_LIMIT)?.first ?: return@mapNotNull null
        ObservedSlot(spot.slot, md5Hex(bytes), player.id, stageCopy(game, player, spot, bytes, origin, notifyOutsideBackup = notifyOutsideBackup))
    })

    /** Sidecars are the queue; incidents are only presentation and may close at any time. */
    fun queuedCopies(contentUris: Set<String>? = null): List<StagedSaveCopy> {
        if (!Files.isDirectory(handover)) return emptyList()
        return Files.newDirectoryStream(handover, "live-*.save.json").use { paths ->
            paths.mapNotNull { sidecar ->
                try {
                    val file = sidecar.resolveSibling(sidecar.fileName.toString().removeSuffix(".json"))
                    val uri = file.toUri().toString()
                    if (contentUris != null && uri !in contentUris) return@mapNotNull null
                    if (!Files.isRegularFile(file)) return@mapNotNull null
                    val json = org.json.JSONObject(Files.readAllBytes(sidecar).toString(Charsets.UTF_8))
                    val game = Game(json.getString("library"), json.getString("game"), json.getString("platform"), Availability.Cached, json.getString("label"))
                    val hash = json.optString("hash").takeIf { it.isNotBlank() } ?: md5Hex(Files.readAllBytes(file))
                    StagedSaveCopy(game, json.getString("playerKey"), json.getString("player"),
                        ObservedSlot(json.getString("slot"), hash, json.getString("player"), uri),
                        json.optString("origin").takeIf { it.isNotBlank() }, json.optBoolean("notifyOutsideBackup"))
                } catch (cancelled: CancellationException) { throw cancelled
                } catch (_: Exception) { null } // An unreadable row cannot hide the rest of the queue.
            }.toList()
        }
    }

    fun removeQueuedCopy(copy: StagedSaveCopy) {
        val file = java.nio.file.Paths.get(java.net.URI(copy.slot.contentUri!!))
        require(file.toAbsolutePath().normalize().parent == handover.toAbsolutePath().normalize())
        // Both removals follow verification. A crash between them leaves only a skipped sidecar.
        Files.deleteIfExists(file)
        Files.deleteIfExists(file.resolveSibling("${file.fileName}.json"))
    }

    internal fun stageCopy(game: Game, player: Player, spot: SaveSpot, bytes: ByteArray, origin: String? = null, hash: String = md5Hex(bytes),
        notifyOutsideBackup: Boolean = false): String {
        val identity = listOfNotNull(game.backendId, game.remoteKey, player.saveFolderId(), spot.slot, storageIdentity(spot.folderUri), origin)
        val name = "live-${md5Hex(identity.joinToString(":").toByteArray())}-$hash.save"
        val file = handover.resolve(name)
        app.foldcade.romm.writeDurably(file, bytes)
        // Keep enough identity to recover a queued copy even after the guided incident closes.
        val metadata = org.json.JSONObject().put("library", game.backendId).put("game", game.remoteKey)
            .put("platform", game.platformId).put("label", game.label).put("player", player.id)
            .put("playerKey", player.saveFolderId()).put("slot", spot.slot).put("fileName", spot.fileName)
            .put("folderLabel", runCatching { folderPathLabel(spot.folderUri) }.getOrNull() ?: org.json.JSONObject.NULL)
            .put("folder", spot.folderUri).put("identity", storageIdentity(spot.folderUri)).put("hash", hash).put("origin", origin)
        if (notifyOutsideBackup) metadata.put("notifyOutsideBackup", true)
        app.foldcade.romm.writeDurably(file.resolveSibling("$name.json"), metadata.toString().toByteArray())
        return file.toUri().toString()
    }

    /** Resolve only what a filename proves. Header- or disc-based saves stay unresolved. */
    fun spotsForFileName(player: Player, game: Game, romName: String, eden: EdenSaveAccess? = null, root: String? = null): List<SaveSpot> =
        resolveSpots(root?.let { playerAtSaveRoot(player, it) } ?: player, game, romName, { ByteArray(0) }, UnreadableGameFile, false, null, eden)

    // Save flows are serialized. Keep only successful identities, never ROM bytes.
    private val m64Identities = LinkedHashMap<Triple<String, Long, Long>, M64Rom>(32, 0.75f, true)

    private fun m64Identity(uri: String, reader: GameFileReader): M64Rom? {
        val version = docs.fileVersion(uri) ?: return m64Rom(reader)
        val key = Triple(uri, version.first, version.second)
        m64Identities[key]?.let { return it }
        val rom = m64Rom(reader) ?: return null
        if (docs.fileVersion(uri) != version) return null
        if (m64Identities.size >= 32) m64Identities.remove(m64Identities.keys.first())
        m64Identities[key] = rom
        return rom
    }

    private fun resolveSpots(
        player: Player, game: Game, romName: String, header: () -> ByteArray, reader: GameFileReader,
        forLaunch: Boolean, changed: MutableList<String>?, eden: EdenSaveAccess? = null, romUri: String? = null,
    ): List<SaveSpot> {
        val namedReader = object : GameFileReader by reader {
            override val fileName: String = romName
        }
        if (player.usesSwitchAccounts) {
            val ready = (eden ?: edenSaveAccess(player, game)) as? EdenSaveAccess.Ready ?: return emptyList()
            val profile = ready.profile as? EdenProfile.User ?: return emptyList()
            val parts = try {
                if (player is HokkaidoPlayer) {
                    val folder = edenFolderAccess(player, ready.dataUri)
                    switch2TitleId(namedReader, folder)?.let { edenProgramSaves(it, folder, ready.save.prefix, profile) }
                } else edenAccountSaves(namedReader, edenFolderAccess(player, ready.dataUri), edenFolderAccess(player, ready.save.uri), ready.save.prefix, profile)
            } catch (cancelled: CancellationException) { throw cancelled }
              catch (_: Exception) { return emptyList() }
            val zipName = romName.substringBeforeLast('.').ifEmpty { romName } + ".zip"
            return parts?.let { listOf(SaveSpot(EdenPlayer.SLOT, ready.save.uri, zipName, it)) }.orEmpty()
        }
        val original = (player as? AtSaveRoot)?.original ?: player
        if (original is M64PlusPlayer) {
            val location = original.location ?: return emptyList()
            if (player.saveDeclarations(game).firstOrNull()?.locationUri != location.uri) return emptyList()
            if (m64Route(location.pkg)?.first != location) return emptyList()
            val rom = m64Identity(romUri ?: return emptyList(), namedReader) ?: return emptyList()
            val name = m64Name(location.pkg, rom) ?: return emptyList()
            return location.spots(rom, name) { path ->
                try {
                    readableChildren(location.uri, path)
                } catch (_: SaveNotPlaced) {
                    null
                }
            }
        }
        return player.saveDeclarations(game).mapNotNull { declaration ->
            val folder = declaration.locationUri ?: return@mapNotNull null
            if (original is Swap2NativePlayer) {
                if (!isDataBridge(folder) || folderDocumentId(folder) != SWAP2_HOME) return@mapNotNull null
                val title = switch2TitleId(namedReader, folderAccess(player, folder, allowWrite = false)) ?: return@mapNotNull null
                val zip = romName.substringBeforeLast('.').ifEmpty { romName } + ".zip"
                return@mapNotNull SaveSpot(declaration.slot, folder, zip, listOf(SaveFolderPart(title, "saves/$title")))
            }
            if (original is FlycastPlayer) {
                val card = flycastCard(namedReader) ?: return@mapNotNull null
                if (flycastIssue(folder, card.product) != null) return@mapNotNull null
                return@mapNotNull SaveSpot(declaration.slot, folder, card.fileName)
            }
            val peanuts = original as? PeanutsRecompPlayer
            if (peanuts != null) {
                if (!PeanutsRecompPlayer.isSaveRoot(folder)) return@mapNotNull null
                val title = peanuts.resolveGame(game)?.title ?: return@mapNotNull null
                val part = peanuts.accountSave(title, peanutsFolder(folder)) ?: return@mapNotNull null
                return@mapNotNull SaveSpot(declaration.slot, folder, "${title.titleId}.zip", listOf(part))
            }
            if (ownProviderOnly(player) && providerSaveRootPackage(player, folder) == null) return@mapNotNull null
            val access = folderAccess(player, folder, forLaunch)
            val filter = player.saveArchiveFilter(declaration.slot, namedReader)
            val layoutAccess = saveLayoutAccess(player, folder, folderAccess(player, folder, allowWrite = false))
            val resolved = player.findSaveFolderParts(declaration.slot, namedReader, layoutAccess)
            if (resolved != null) {
                if (!validFolders(resolved)) return@mapNotNull null
                val zipName = romName.substringBeforeLast('.').ifEmpty { romName } + ".zip"
                return@mapNotNull SaveSpot(declaration.slot, folder, zipName, resolved, filter = filter)
            }
            // A throw while setting a card up is a save that could not be placed. On the way back it is no spot.
            val search = try {
                player.findSaveFolders(declaration.slot, namedReader, access, forLaunch)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (forLaunch) throw SaveNotPlaced() else null
            }
            if (access.changed) changed?.add(declaration.slot)
            if (search != null && validSearch(search)) {
                val zipName = romName.substringBeforeLast('.').ifEmpty { romName } + ".zip"
                return@mapNotNull SaveSpot(declaration.slot, folder, zipName, search = search, filter = filter)
            }
            val folders = player.saveFolders(declaration.slot, romName, header())
            if (folders != null) {
                if (!validFolders(folders)) return@mapNotNull null
                val zipName = romName.substringBeforeLast('.').ifEmpty { romName } + ".zip"
                return@mapNotNull SaveSpot(declaration.slot, folder, zipName, folders, filter = filter)
            }
            val name = player.saveFileName(declaration.slot, romName) ?: return@mapNotNull null
            // Keep the data root so a first restore can create a missing memcards directory.
            val path = if (player.id == DuckStationPlayer.ID && isDataBridge(folder)) "${DuckStationPlayer.MEMCARDS}/$name" else name
            SaveSpot(declaration.slot, folder, path)
        }
    }

    /**
     * Saves in [spots] whose bytes differ from the last ones the shell placed or
     * read. A file that holds the bytes of a failed placement is not progress
     * and is left out. Any other bytes are handed over, even after a failed
     * placement, because the player may have run on its own since.
     */
    fun changedSince(libraryId: String, game: Game, player: Player, spots: List<SaveSpot>, strict: Boolean = false,
        stageSnapshot: Boolean = false,
        onChanged: ((SaveSpot, ObservedSlot, ByteArray) -> Unit)? = null): ObservedSaves {
        // A process can die after removing one file, before it can mark that fragment torn.
        if (storageRestorePending(game)) return ObservedSaves(emptyList())
        val changed = spots.mapNotNull { spot ->
            val snapshot = readSnapshot(spot, strict) ?: return@mapNotNull null
            val (bytes, uri) = snapshot
            val hash = snapshot.hash
            val key = key(libraryId, game, player, spot)
            val torn = marks.mark(tornKey(key))
            val storageTorn = marks.mark(storageTornKey(spot))
            val pending = marks.mark(pendingKey(key))
            when {
                // The last placement wrote its bytes but stopped before it was recorded.
                hash == pending -> {
                    settle(key, marks.mark(baselineKey(key)) ?: hash)
                    null
                }
                // A finished Peanuts write whose files now read under other programs: the placed zip
                // is what's synced, and the corrected split goes up as progress.
                pending != null && snapshot.physical != null && snapshot.fragment == marks.mark(placingImageKey(key)) -> {
                    settle(key, pending)
                    val capturedUri = if (stageSnapshot || uri == null || spot.m64Package != null) stage(key, bytes) else uri
                    ObservedSlot(spot.slot, hash, player.id, capturedUri).also { onChanged?.invoke(spot, it, bytes) }
                }
                hash == marks.mark(key) -> null
                snapshot.matchesTorn(torn) || snapshot.matchesTorn(storageTorn) -> null
                pending != null && (spot.folders.isNotEmpty() || spot.search != null) -> {
                    // A folder placement is many writes, and one still pending stopped part way, so
                    // these files are half the old save and half the new. Later changes are progress.
                    marks.setMark(tornKey(key), snapshot.fragment)
                    carryTornParts(key, snapshot.fragment)
                    marks.clearMark(pendingKey(key))
                    marks.clearMark(baselineKey(key))
                    null
                }
                else -> {
                    val capturedUri = if (stageSnapshot || uri == null || spot.m64Package != null) stage(key, bytes) else uri
                    ObservedSlot(spot.slot, hash, player.id, capturedUri).also { onChanged?.invoke(spot, it, bytes) }
                }
            }
        }
        return ObservedSaves(changed)
    }

    /**
     * What [spots] hold right now, only to tell whether a player is still writing them. Never stages or marks anything.
     * Null when a spot can't be read: a read that fails proves nothing has settled.
     */
    fun settleFingerprint(spots: List<SaveSpot>, strict: Boolean = false): String? = buildString {
        for (spot in spots) {
            val hash = try {
                // Settling compares physical bytes only. No program attribution or Eden calls.
                if (spot.peanutsAccountId() != null) {
                    val held = readFolders(spot, strict = true, limit = Long.MAX_VALUE, physical = true)
                    (held as? Held.Found)?.save?.entries?.let { md5Hex(saveZip(it)) } ?: "-"
                } else readSpot(spot, strict = strict)?.first?.let(::md5Hex) ?: "-"
            } catch (_: Exception) {
                return null
            }
            append(hash).append('|')
        }
    }

    fun handledHash(game: Game, player: Player, spot: SaveSpot): String? =
        marks.mark(key(game.backendId, game, player, spot))

    /** True once Foldcade has placed or read [spot] for [game] here, finished or not. */
    fun everHandled(libraryId: String, game: Game, player: Player, spot: SaveSpot): Boolean {
        val key = key(libraryId, game, player, spot)
        return marks.mark(key) != null || marks.mark(pendingKey(key)) != null || marks.mark(tornKey(key)) != null
    }

    /** Call once the library has kept [observed]. */
    fun noteHandedOver(libraryId: String, game: Game, player: Player, spots: List<SaveSpot>, observed: ObservedSaves) {
        for (slot in observed.slots) {
            val spot = spots.firstOrNull { it.slot == slot.slot } ?: continue
            val key = key(libraryId, game, player, spot)
            val staged = handover.resolve("$key.zip")
            val account = spot.peanutsAccountId()
            val hadLayout = account != null && marks.mark(layoutKey(spot)) != null
            if (account != null && (hadLayout || spot.hasMultiplePrograms(account)) && Files.isRegularFile(staged)) {
                val bytes = Files.readAllBytes(staged)
                if (md5Hex(bytes) == slot.contentHash) incomingFolderEntries(spot, bytes)?.let {
                    if (hadLayout || it.keys.any { name -> partOf(name) != account }) {
                        rememberPrograms(spot, it.keys)
                    }
                }
            }
            settle(key, slot.contentHash)
            Files.deleteIfExists(staged)
        }
    }

    /** The caller has verified a Backup of [previousHash]. Any other working bytes still refuse placement. */
    fun placeAfterBackup(game: Game, player: Player, spot: SaveSpot, placed: PlacedSave, previousHash: String?): Boolean {
        if (placed.slot != spot.slot) return false
        if (previousHash != null) {
            noteHandedOver(game.backendId, game, player, listOf(spot), ObservedSaves(listOf(ObservedSlot(spot.slot, previousHash, player.id, null))))
        }
        return place(game.backendId, game, player, listOf(spot), listOf(placed))
    }

    /**
     * Writes each of [placed] into its spot. False when a write could not be
     * finished and checked. The game must not start then, or it would play
     * from a save the library does not know. Each slot whose file got new
     * bytes is added to [changed], so a player still holding the game can be
     * started fresh.
     */
    fun place(
        libraryId: String,
        game: Game,
        player: Player,
        spots: List<SaveSpot>,
        placed: List<PlacedSave>,
        changed: MutableList<String>? = null,
    ): Boolean {
        // Keep the small N64 files together so a rejected later slot cannot leave a partial restore.
        val m64 = if (player is M64PlusPlayer) buildMap<String, ByteArray> {
            for (save in placed) {
                if (save.slot in this || spots.none { it.slot == save.slot }) return false
                val bytes = docs.readBounded(save.contentUri, 128 * 1024) ?: return false
                if (!player.canPlaceSave(save.slot, bytes) || md5Hex(bytes) != save.contentHash) return false
                put(save.slot, bytes)
            }
        } else null
        // A crash can strand some private working copies after others were exported. Check every
        // slot before writing the first, so a refusal never leaves shared storage half-updated.
        if (m64 != null) for (spot in spots) if (spot.slot in m64) checkBridge(spot, writing = true)
        for (spot in spots) {
            val save = placed.firstOrNull { it.slot == spot.slot } ?: continue
            val key = key(libraryId, game, player, spot)
            val bytes = m64?.getValue(spot.slot)
                ?: docs.read(save.contentUri)?.takeIf { md5Hex(it) == save.contentHash }
                ?: return false
            if (player is DualScreenPlayer && (spot.slot != player.app.slot || bytes.isEmpty())) return false
            if (player is FlycastPlayer && !player.canPlaceSave(spot.slot, bytes)) return false
            val eden = spot.peanutsAccountId()?.let { programMatches(spot, it) }.orEmpty()
            if (player is HokkaidoPlayer) {
                // A download or a conflict choice may have outlived the selected account.
                val access = edenSaveAccess(player, game) as? EdenSaveAccess.Ready ?: throw HokkaidoNotPlaced(HokkaidoCopy.location)
                val profile = access.profile as? EdenProfile.User ?: throw HokkaidoNotPlaced(HokkaidoCopy.profile)
                val folder = edenFolderAccess(player, access.dataUri)
                if (spot.folderUri != access.dataUri || spot.folders.isEmpty() ||
                    edenProgramSaves(spot.folders.first().name, folder, access.save.prefix, profile) != spot.folders)
                    throw HokkaidoNotPlaced(HokkaidoCopy.profile)
            }
            checkBridge(spot, writing = true)
            val outcome = synchronized(SaveFileLock) {
                when {
                    player.id == PEANUTS_PLAYER -> {
                        val id = spot.peanutsAccountId() ?: return false
                        val lock = docs.lockPeanuts(spot.folderUri, id) ?: return false
                        lock.use { placeFolders(key, player, spot, bytes, eden) }
                    }
                    spot.folders.isEmpty() && spot.search == null -> placeFile(key, player, spot, bytes)
                    else -> placeFolders(key, player, spot, bytes)
                }
            }
            when (outcome) {
                Placing.Failed -> return false
                Placing.Written -> changed?.add(spot.slot)
                Placing.AlreadyThere -> Unit
            }
        }
        return true
    }

    /**
     * Writes the firmware in [target] that [player] chooses, see [Player.chooseFirmware],
     * into [folder], the folder the user picked for it, or else the one its save
     * declarations for [game] name, unless that is a folder Foldcade hosts, which holds
     * saves alone. Each file [Player.firmwareFileName] names is offered with its first
     * [Player.firmwareHeaderSize] bytes and named by [Player.firmwareDestination].
     * Android stages, flushes, checks and renames each new file; an existing BIOS
     * always stays. The compatibility writer below retains the older marked-write
     * contract for document adapters without atomic publication. A player that no
     * longer needs firmware writes nothing. An exception from the player writes
     * nothing. Returns the names written; the launch coordinator checks requirements.
     */
    fun placeFirmware(player: Player, game: Game, target: LaunchTarget, folder: String? = null, onWrite: () -> Unit = {}): List<String> {
        val firmware = (target as? LaunchTarget.ContentUri)?.firmware.orEmpty()
        if (firmware.isEmpty()) return emptyList()
        val into = folder ?: if (player is HostedSaveFolder) return emptyList() else try {
            player.saveDeclarations(game).firstNotNullOfOrNull { it.locationUri }
        } catch (_: Exception) {
            null
        } ?: return emptyList()
        val needed = try {
            player.needsFirmware(folderAccess(player, into, allowWrite = false))
        } catch (_: Exception) {
            true
        }
        if (!needed) return emptyList()
        val named = try {
            firmware.filter { player.firmwareFileName(it.name) != null }
        } catch (_: Exception) {
            return emptyList()
        }
        if (named.isEmpty()) return emptyList()
        val headerSize = try {
            player.firmwareHeaderSize
        } catch (_: Exception) {
            return emptyList()
        }
        if (headerSize < 0) return emptyList()
        val offers = named.map { file ->
            val header = if (headerSize == 0) {
                ByteArray(0)
            } else {
                try {
                    docs.head(file.contentUri, headerSize) ?: ByteArray(0)
                } catch (_: Exception) {
                    ByteArray(0)
                }
            }
            FirmwareOffer(file.name, header)
        }
        val chosen = try {
            player.chooseFirmware(offers).toSet()
        } catch (_: Exception) {
            return emptyList()
        }
        return placeSelectedFirmware(player, into, named.zip(offers).filter { (_, offer) -> offer in chosen }, onWrite)
    }

    internal fun placeSelectedFirmware(
        player: Player,
        into: String,
        selected: List<Pair<FirmwareBytes, FirmwareOffer>>,
        onWrite: () -> Unit,
    ): List<String> {
        val destinations = try {
            selected.mapNotNull { (file, offer) ->
                player.firmwareDestination(offer)?.takeIf { savePathParts(it) != null }?.let { Triple(file, it, offer.header) }
            }.distinctBy { it.second }
        } catch (_: Exception) { return emptyList() }
        return destinations.mapNotNull { (file, name, header) ->
            try {
                if (synchronized(SaveFileLock) {
                    if (findFirmwareFile(docs, into, name) == null) onWrite()
                    if (player is DuckStationPlayer && isDataBridge(into)) {
                        if (bridge?.holds(into) != true) return@synchronized false
                        // DuckStation hashes the entire offer and requests one byte beyond
                        // the largest BIOS. Reject a source replaced since selection.
                        val image = docs.readBounded(file.contentUri, player.firmwareHeaderSize - 1) ?: return@synchronized false
                        if (!image.contentEquals(header)) return@synchronized false
                        publishDuckStationBios(docs, into, name, image)
                    } else placeFirmwareFile(into, name, file.contentUri, header)
                }) name else null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun placeFirmwareFile(folder: String, name: String, source: String, header: ByteArray): Boolean {
        val key = "firmware:$folder/$name"
        val existing = findFirmwareFile(docs, folder, name)
        if (existing != null && docs.firmwareNewOnly) return false
        val hash = docs.firmwareMd5(source) ?: return false
        docs.publishFirmware(folder, name, source, hash, header)?.let { return it }
        val currentHash = existing?.let(docs::md5)
        val mine = marks.mark(key)
        // Unreadable, or not the bytes the shell wrote or left: the user's own, which stays.
        if (existing != null && (currentHash == null || currentHash.let { it != hash && it != mine && mine != ANY_BYTES })) return false
        // Already there. Bytes the user put there stay theirs, so a later copy does not replace them.
        // Under the any-bytes mark they are the shell's own write, finished before it could be marked.
        if (currentHash != null && currentHash == hash) {
            if (mine == ANY_BYTES) marks.setMark(key, hash)
            return false
        }
        // Until the write is settled, whatever is there is the shell's, so one cut short, even by the
        // app dying as it makes the file, is replaced next time rather than kept as the user's.
        marks.setMark(key, ANY_BYTES)
        val written = existing ?: docs.create(folder, name) ?: run {
            // Nothing was written, so whatever the folder holds, once it can be reached again, keeps its mark.
            if (mine == null) marks.clearMark(key) else marks.setMark(key, mine)
            return false
        }
        // A small file can be put back. A large one, such as a firmware image, is not held in memory:
        // a failed check deletes a file the shell just created, and leaves one that was already there
        // under the any-bytes mark so the next launch replaces it.
        val previous = if (existing != null) restorableFirmware(existing) else null
        val checked = try {
            docs.copy(source, written) && docs.md5(written) == hash
        } catch (_: Exception) {
            false
        }
        if (checked) {
            marks.setMark(key, hash)
            return true
        }
        // Gone only when the shell's own delete says so: a file it cannot find may be in a folder it cannot reach.
        val gone = try {
            when {
                previous != null -> {
                    docs.write(written, previous)
                    false
                }
                existing == null -> docs.delete(written)
                else -> false
            }
        } catch (_: Exception) {
            false
        }
        if (gone) {
            marks.clearMark(key)
            return false
        }
        if (existing != null && previous == null) return false
        // What is there now is the shell's. Bytes it cannot find or read keep the mark they have, so they are replaced.
        try {
            val left = docs.find(folder, name)?.let(docs::md5) ?: return false
            marks.setMark(key, left)
        } catch (_: Exception) {
            Unit
        }
        return false
    }

    /** The file at [uri] when it is small enough to put back, or null. */
    private fun restorableFirmware(uri: String): ByteArray? {
        val known = try {
            docs.length(uri)
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
        if (known != null && known > FIRMWARE_RESTORE_LIMIT) return null
        val bytes = try {
            docs.read(uri)
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        } ?: return null
        return bytes.takeIf { it.size <= FIRMWARE_RESTORE_LIMIT }
    }

    private enum class Placing { Failed, AlreadyThere, Written }

    private fun placeFile(key: String, player: Player, spot: SaveSpot, bytes: ByteArray): Placing {
        if (spot.slot == PokeDaisyPlayer.SLOT) checkPokeBattery(bytes)
        val hash = md5Hex(bytes)
        val existing = docs.find(spot.folderUri, spot.fileName)
        val current = existing?.let(docs::read)
        // A file that is there and cannot be read is never written over blind.
        if (existing != null && current == null) return Placing.Failed
        val currentHash = current?.let(::md5Hex)
        if (currentHash == hash) {
            settle(key, hash)
            return Placing.AlreadyThere
        }
        // Bytes the library has not kept, such as a player still writing: hand them over first.
        if (currentHash != null && currentHash !in known(key)) return Placing.Failed
        val target = existing ?: createNewSave(docs, spot.folderUri, spot.fileName) ?: return Placing.Failed
        if (current != null) backup(player, spot.fileName, current)
        marks.setMark(pendingKey(key), hash)
        val written = try {
            docs.write(target, bytes)
            docs.read(target)
        } catch (_: Exception) {
            null
        }
        if (written == null || md5Hex(written) != hash) {
            undo(key, target, current)
            return Placing.Failed
        }
        settle(key, hash)
        return Placing.Written
    }

    /** Pure format check before a server save becomes this player's slot head. */
    fun canPlaceSave(spots: List<SaveSpot>, slot: String, bytes: ByteArray, conflicts: MutableSet<String>? = null): Boolean {
        val spot = spots.singleOrNull { it.slot == slot } ?: return false
        if (spot.missingFilter) return false
        if (slot == PokeDaisyPlayer.SLOT) return validPokeBattery(bytes)
        if (spot.m64Package != null) return M64PlusPlayer.validSize(slot, bytes.size)
        return if (spot.folders.isNotEmpty() || spot.search != null) incomingFolderEntries(spot, bytes, conflicts) != null else true
    }

    /** Verified bytes with no compatible mapping can offer a per-launch opt-out before any write. */
    fun hasIncompatibleSave(spots: List<SaveSpot>, placed: List<PlacedSave>, conflicts: MutableSet<String>? = null): Boolean = placed.any { save ->
        if (spots.none { it.slot == save.slot }) return@any false
        val bytes = docs.read(save.contentUri) ?: return@any false
        md5Hex(bytes) == save.contentHash && !canPlaceSave(spots, save.slot, bytes, conflicts)
    }

    internal fun incomingFolderEntries(spot: SaveSpot, zip: ByteArray, conflicts: MutableSet<String>? = null): java.util.SortedMap<String, ByteArray?>? {
        val allowed = spot.search?.let { search ->
            val roots = saveZipRoots(zip) ?: return null
            if (savePathParts(search.parent) == null || roots.isEmpty() ||
                roots.any { savePathParts(it)?.size != 1 || !saveFolderNameMatches(it, search.nameContains) }
            ) {
                return null
            }
            roots
        } ?: spot.peanutsAccountId()?.let { switchProgramIds(it).toSet() } ?: spot.folders.map { it.name }.toSet()
        val incoming = saveEntries(zip, allowed) ?: return null
        val account = spot.peanutsAccountId()
        if (account != null && mergePrograms(account, incoming, conflicts) == null) return null
        if (spot.filter?.let { filter -> incoming.any { (name, bytes) ->
                bytes != null && !filter.accepts(name, bytes.copyOf(minOf(bytes.size, filter.headerSize)))
            } } == true) return null
        // Filtered reads contain files only. Drop implicit ZIP directories too,
        // so read-back hashes match nested battery slots; create() makes parents.
        return if (spot.filter == null) incoming else incoming.filterValues { it != null }.toSortedMap()
    }

    /** Makes each folder in [zip] match it; other folders stay. Hashes the whole spot. */
    private fun placeFolders(key: String, player: Player, spot: SaveSpot, zip: ByteArray, eden: Map<String, String> = emptyMap()): Placing {
        val incoming = incomingFolderEntries(spot, zip) ?: return Placing.Failed
        val current = when (val held = readFoldersUnderLock(spot)) {
            Held.Unreadable -> return Placing.Failed
            Held.Missing -> FolderSave.EMPTY
            is Held.Found -> held.save
        }
        val account = spot.peanutsAccountId()
        val logical = if (account == null) current else splitPrograms(programLayout(spot), account, current, eden)
        fun part(name: String) = if (spot.folders.singleOrNull()?.name == "") "" else partOf(name)
        val parts = incoming.filterValues { it != null }.keys.map(::part).toSet()
        val wanted = sortedMapOf<String, ByteArray?>()
        if (account == null) logical.entries.filterKeys { part(it) !in parts }.let(wanted::putAll)
        incoming.filterKeys { part(it) in parts }.let(wanted::putAll)
        // An older build left a known program's file under another program (Sonic's gene_NX under C000).
        // Eden never reads that copy, so the owner's incoming copy replaces it. The backup below keeps it.
        val retired = if (account != null) emptyList() else wanted.keys.filter { name ->
            val program = partOf(name)
            val path = name.substringAfter('/', "")
            val owner = if (program.length == 16 && path.isNotEmpty()) switchProgramOwner(program.dropLast(1) + "0", path) else null
            owner != null && owner != program && "$owner/$path" in incoming
        }
        retired.forEach { wanted.remove(it) }
        // A filtered-out file may own an incoming name. Never replace another game's save.
        if (spot.filter != null && incoming.any { (name, bytes) ->
                bytes != null && name !in current.entries && docs.find(spot.folderUri, documentPath(spot, name)) != null
            }) return Placing.Failed
        val hash = md5Hex(saveZip(wanted))
        // Eden program folders the zip doesn't name stay on disk. RomM doesn't have them yet, so the mark
        // is the placed zip's: they still read as local progress and go up with the next sync.
        val synced = if (account == null && spot.isEdenSave && wanted.any { (name, bytes) -> bytes != null && part(name) !in parts }) {
            md5Hex(saveZip(incoming))
        } else hash
        val currentZip = logical.entries.takeIf { it.isNotEmpty() }?.let(::saveZip)
        val currentHash = currentZip?.let(::md5Hex)
        // A torn program folder must never be kept and then uploaded as progress. Programs the torn
        // placement never touched can stay; unknown torn programs (an older build's mark) can't.
        val torn = marks.mark(tornKey(key))
        if (synced != hash && torn != null && (torn == currentHash || torn == md5Hex(saveZip(current.entries)))) {
            val kept = wanted.filter { (name, bytes) -> bytes != null && part(name) !in parts }.keys.map(::part).toSet()
            // The parts record counts only when it was written for this torn mark.
            val tornParts = marks.mark(tornPartsKey(key))?.split('\n')?.takeIf { it.first() == torn }?.drop(1)?.toSet()
            if (tornParts == null || kept.any { it in tornParts }) return Placing.Failed
        }
        if (currentHash == hash) {
            if (account != null) rememberPrograms(spot, wanted.keys)
            settle(key, synced)
            return Placing.AlreadyThere
        }
        // Folders with no file in them hold no progress, so there is nothing to hand over or keep.
        val progress = current.entries.values.any { it != null }
        if (progress && currentHash !in known(key)) {
            if (account == null || torn == null || torn != md5Hex(saveZip(current.entries))) return Placing.Failed
        }
        val physical = if (account == null) wanted else mergePrograms(account, wanted) ?: return Placing.Failed
        if (progress && currentZip != null) backup(player, spot.fileName, currentZip)
        val previousLayout = account?.let { marks.mark(layoutKey(spot)) }
        // Peanuts' next read may file a path under a different program than this zip did. The merged
        // files on disk still say whether the write finished.
        if (account != null) marks.setMark(placingImageKey(key), md5Hex(saveZip(physical))) else marks.clearMark(placingImageKey(key))
        marks.setMark(pendingKey(key), hash)
        if (synced != hash) marks.setMark(baselineKey(key), synced) else marks.clearMark(baselineKey(key))
        // Retiring a stray copy alone doesn't put the rest of that program at risk.
        val touched = (current.entries.keys + wanted.keys).filter { name ->
            name !in retired && ((name in current.entries) != (name in wanted) || !bytesEqual(current.entries[name], wanted[name]))
        }.map(::part).toSet()
        marks.setMark(placingPartsKey(key), touched.joinToString("\n"))
        if (account != null) rememberPrograms(spot, wanted.keys)
        val created = mutableSetOf<String>()
        val placed = try {
            writeFolders(spot, current, physical, created)
            if (account == null) folderHash(spot) == hash else {
                // Verify the merged files directly. Capture may correct an older ZIP's program IDs.
                val readBack = (readFoldersUnderLock(spot) as? Held.Found)?.save?.entries ?: error("missing save")
                readBack.keys == physical.keys && physical.all { (name, bytes) -> bytes.contentEquals(readBack[name]) }
            }
        } catch (_: Exception) {
            false
        }
        if (!placed) {
            if (account != null) {
                if (previousLayout == null) marks.clearMark(layoutKey(spot)) else marks.setMark(layoutKey(spot), previousLayout)
            }
            undoFolders(key, spot, current, created)
            return Placing.Failed
        }
        settle(key, synced)
        return Placing.Written
    }

    /**
     * Turns what [from] holds into [to]: what is gone goes first, a folder's files before it.
     * Names this makes that [from] did not hold go into [created].
     */
    private fun writeFolders(spot: SaveSpot, from: FolderSave, to: SortedMap<String, ByteArray?>, created: MutableSet<String>? = null) {
        for (name in from.entries.keys.reversed()) {
            if (name in to) continue
            if (!docs.delete(from.uris.getValue(name))) error("save could not be removed")
        }
        for ((name, bytes) in to) {
            val path = documentPath(spot, name)
            if (bytes == null) {
                if (name !in from.entries) {
                    if (!docs.createFolder(spot.folderUri, path)) error("save folder could not be made")
                    created?.add(name)
                }
                continue
            }
            if (from.entries[name]?.contentEquals(bytes) == true) continue
            val uri = from.uris[name] ?: (createNewSave(docs, spot.folderUri, path)?.also { created?.add(name) }
                ?: error("save could not be made"))
            docs.write(uri, bytes)
        }
    }

    /**
     * After a failed write: puts [previous] back, or records what is left as torn. Only what the
     * write [created] can go. Anything else [previous] lacks was there all along, missed by a
     * listing that came back empty and then right again, so it stays, with the folders it is in.
     */
    private fun undoFolders(key: String, spot: SaveSpot, previous: FolderSave, created: Set<String>) {
        val undone = try {
            val now = when (val held = readFoldersUnderLock(spot)) {
                Held.Unreadable -> error("save could not be read")
                Held.Missing -> FolderSave.EMPTY
                is Held.Found -> held.save
            }
            val target = sortedMapOf<String, ByteArray?>().apply { putAll(previous.entries) }
            for ((name, bytes) in now.entries) if (name !in previous.entries && name !in created) target[name] = bytes
            // Removing a folder removes what is in it, so a folder holding anything kept stays.
            // A folder's entry name ends in '/'.
            for (name in target.keys.toList()) {
                var folder = name.removeSuffix("/").substringBeforeLast('/', "")
                while (folder.isNotEmpty()) {
                    if ("$folder/" in now.entries && "$folder/" !in target) target["$folder/"] = null
                    folder = folder.substringBeforeLast('/', "")
                }
            }
            writeFolders(spot, now, target)
            folderHash(spot) == target.takeIf { it.isNotEmpty() }?.let { md5Hex(saveZip(it)) }
        } catch (_: Exception) {
            false
        }
        if (undone) {
            marks.clearMark(pendingKey(key))
            marks.clearMark(placingPartsKey(key))
            return
        }
        val left = try {
            folderHash(spot)
        } catch (_: Exception) {
            null
        }
        if (left != null) {
            marks.setMark(tornKey(key), left)
            carryTornParts(key, left)
            // What is left is recorded, so a change after this is progress.
            marks.clearMark(pendingKey(key))
        }
    }

    /** The hash of [spot]'s zip, or null when it holds nothing. Throws when it cannot be read. */
    private fun folderHash(spot: SaveSpot): String? = when (val held = readFoldersUnderLock(spot)) {
        Held.Unreadable -> error("save could not be read")
        Held.Missing -> null
        is Held.Found -> md5Hex(saveZip(held.save.entries))
    }

    /** The hashes a file may hold and still be replaced: what was placed or read, or a placement that stopped. */
    private fun known(key: String): Set<String> =
        setOfNotNull(marks.mark(key), marks.mark(pendingKey(key)), marks.mark(tornKey(key)))

    /** What Settings shows for [player], read from [folderUri]. Never writes. */
    fun saveSync(player: Player, folderUri: String): app.foldcade.api.plugin.SaveSyncState? = try {
        if (player is PeanutsRecompPlayer) player.saveSyncState(peanutsFolder(folderUri))
        else DocumentSaveFolder(docs, folderUri, allowWrite = false, reuseReads = true, sharedStorageAuthority = sharedStorageAuthority, backup = { _, _ -> })
            .use { player.saveSyncState(saveLayoutAccess(player, folderUri, it)) }?.let { state ->
                if (state is app.foldcade.api.plugin.SaveSyncState.NeedsSetup && state.steps == DolphinPlayer.SETUP)
                    app.foldcade.api.plugin.SaveSyncState.NeedsSetup(app.foldcade.language.Copy.dolphinFolderCard) else state
            }
    } catch (_: Exception) {
        null
    }

    fun edenSaveAccess(player: Player, game: Game): EdenSaveAccess =
        player.saveDeclarations(game).singleOrNull()?.locationUri?.let { edenSaveAccess(player, it) } ?: EdenSaveAccess.Unknown

    /** Reuse the title identified by the launching Eden, even if the other Eden lacks its keys. */
    fun otherEdenSpot(player: EdenPlayer, ready: EdenSaveAccess.Ready, title: SaveSpot): SaveSpot? {
        val profile = when (val user = ready.profile) {
            EdenProfile.Missing -> return null
            EdenProfile.Unreadable -> throw otherEdenUnavailable(player, ready)
            is EdenProfile.User -> user
        }
        val program = title.folders.firstOrNull()?.name ?: throw SaveNotPlaced()
        val parts = edenProgramSaves(program, edenFolderAccess(player, ready.save.uri), ready.save.prefix, profile)
        return SaveSpot(EdenPlayer.SLOT, ready.save.uri, title.fileName, parts)
    }

    fun unresolvedEdenSpot(player: Player, game: Game, access: EdenSaveAccess = edenSaveAccess(player, game)): SpotFact.Unresolved {
        if (player is HokkaidoPlayer) return when {
            !player.hasSaveFolder() -> SpotFact.Unresolved(SpotIssue.PlayerSetup, HokkaidoCopy.unavailable)
            access !is EdenSaveAccess.Ready -> SpotFact.Unresolved(SpotIssue.PlayerSetup, hokkaidoSetupIssue(player))
            access.profile == EdenProfile.Missing -> SpotFact.Unresolved(SpotIssue.PlayerSetup, HokkaidoCopy.firstRun)
            access.profile !is EdenProfile.User -> SpotFact.Unresolved(SpotIssue.PlayerSetup, HokkaidoCopy.profile)
            else -> SpotFact.Unresolved(SpotIssue.NoTitleId, HokkaidoCopy.title)
        }
        return edenSpotIssue(player, access)
    }

    private fun hokkaidoSetupIssue(player: HokkaidoPlayer): String {
        val uri = player.linkedTree?.takeIf { bridge?.holds(it) == true } ?: return HokkaidoCopy.unavailable
        return try {
            val folder = edenFolderAccess(player, uri)
            when {
                app.foldcade.plugins.eden.readEdenStorageConfig(folder) != null -> HokkaidoCopy.location
                app.foldcade.plugins.eden.readEdenProfile(folder, "nand", 0) == EdenProfile.Missing -> HokkaidoCopy.firstRun
                else -> HokkaidoCopy.unavailable
            }
        } catch (cancelled: CancellationException) { throw cancelled }
          catch (_: Exception) { HokkaidoCopy.unavailable }
    }

    fun edenSaveAccess(player: Player, folderUri: String): EdenSaveAccess = try {
        if (player is HokkaidoPlayer) {
            if (bridge?.holds(folderUri) == true) resolveHokkaidoAccess(folderUri, edenFolderAccess(player, folderUri))
            else EdenSaveAccess.Unknown
        } else if (edenReadsAllowed(player)) resolveEdenSaveAccess(folderUri, { edenFolderAccess(player, it) }, edenGrant, player.packageNames) else EdenSaveAccess.Unknown
    } catch (cancelled: CancellationException) { throw cancelled }
      catch (_: Exception) { EdenSaveAccess.Unknown }

    /** A missing layout and an unreadable one must lead to different decisions. */
    private fun edenFolderAccess(player: Player, uri: String): app.foldcade.api.plugin.SaveFolderAccess =
        object : app.foldcade.api.plugin.SaveFolderAccess by folderAccess(player, uri, allowWrite = false) {
            override fun list(path: String) = readableChildren(uri, path)?.map { app.foldcade.api.plugin.SaveFolderEntry(it.name, it.isFolder, it.size) }
        }

    /**
     * What [player] needs once before it can start, read from [folderUri], or
     * asked with no folder when none is picked. Never writes. A throw means it
     * does not say, so the launch goes on.
     */
    fun firmwareFolder(player: Player, folderUri: String): app.foldcade.api.plugin.SaveFolderAccess {
        val access = folderAccess(player, folderUri, allowWrite = false)
        return object : app.foldcade.api.plugin.SaveFolderAccess by access {
            // One metadata snapshot per check. Publication gets a fresh access afterward.
            private val listings = HashMap<String, List<app.foldcade.api.plugin.SaveFolderEntry>?>()
            override fun list(path: String): List<app.foldcade.api.plugin.SaveFolderEntry>? {
                if (listings.containsKey(path)) return listings[path]
                return access.list(path).also { listings[path] = it }
            }
        }
    }

    fun missingFirmware(player: Player, game: Game, folderUri: String): List<String> =
        player.missingFirmware(game, folderAccess(player, folderUri, allowWrite = false))

    fun setupSteps(player: Player, folderUri: String?): String? = try {
        player.setupSteps(folderUri?.let { folderAccess(player, it, allowWrite = false) })
    } catch (_: Exception) {
        null
    }

    internal fun folderAccess(player: Player, folderUri: String, allowWrite: Boolean) =
        DocumentSaveFolder(docs, folderUri, allowWrite, sharedStorageAuthority = sharedStorageAuthority) { name, bytes -> backup(player, name, bytes) }

    /** Filter evidence at every use, including reads of persisted spots and checks under lock. */
    internal fun peanutsFolder(uri: String): SaveFolderAccess {
        val access = DocumentSaveFolder(docs, uri, allowWrite = false, sharedStorageAuthority = sharedStorageAuthority, backup = { _, _ -> })
        return object : SaveFolderAccess by access {
            override fun list(path: String): List<SaveFolderEntry>? {
                if (path.isNotEmpty()) return access.list(path)
                val installed = peanutsInstall() ?: return null
                return try {
                    docs.children(uri, "")?.mapNotNull { it.peanutsEntry(installed) }
                } catch (_: Exception) { null }
            }
        }
    }

    private fun saveLayoutAccess(player: Player, uri: String, access: SaveFolderAccess): SaveFolderAccess {
        if (player !is UnleashedRecompPlayer || !UnleashedRecompPlayer.isGameRoot(uri)) return access
        return object : UnleashedRecompPlayer.GameFiles, SaveFolderAccess by access {
            override fun absolutePath(path: String): String? = docs.find(uri, path)?.let(docs::absolutePath)
        }
    }

    internal fun probeSpotHash(player: Player, spot: SaveSpot, bound: Boolean, limit: Long): String? {
        val batteryProgressOnly = bound && player is ExPlusPlayer && player.initializesBlankBattery
        return readSpot(spot, strict = true, limit = limit, batteryProgressOnly = batteryProgressOnly)?.first
            ?.takeUnless { player is MelonDsPlayer && it.isEmpty() }?.let(::md5Hex)
    }

    /** The bytes [spot] holds and the document they are in, or null when it holds none or cannot be read. */
    internal fun readSpot(spot: SaveSpot, strict: Boolean = false, limit: Long = Long.MAX_VALUE,
        batteryProgressOnly: Boolean = false): Pair<ByteArray, String?>? =
        readSnapshot(spot, strict, limit, batteryProgressOnly)?.let { it.bytes to it.uri }

    // Keep the locked physical snapshot for torn checks. A change in ownership alone is not a write.
    private data class Snapshot(val bytes: ByteArray, val uri: String?, val physical: FolderSave? = null) {
        val hash by lazy { md5Hex(bytes) }
        val fragment by lazy { physical?.let { md5Hex(saveZip(it.entries)) } ?: hash }
        fun matchesTorn(mark: String?) = mark != null && (mark == hash || mark == fragment)
    }

    private fun readSnapshot(spot: SaveSpot, strict: Boolean, limit: Long = Long.MAX_VALUE,
        batteryProgressOnly: Boolean = false): Snapshot? {
        if (isDataBridge(spot.folderUri) && bridge?.holds(spot.folderUri) != true) throw HokkaidoNotPlaced(HokkaidoCopy.unavailable)
        if (strict) readableChildren(spot.folderUri, "")
        if (spot.folders.isNotEmpty() || spot.search != null) {
            val folders = readFolders(spot, strict, limit)
            if (folders == Held.Unreadable && isHokkaidoTree(spot.folderUri)) throw HokkaidoNotPlaced(HokkaidoCopy.unreadable)
            if (strict && folders == Held.Unreadable) throw SaveNotPlaced()
            val held = folders as? Held.Found ?: return null
            val entries = if (batteryProgressOnly) held.save.entries.filter { (name, bytes) ->
                // Clock files and initialized batteries carry no evidence of a progress write.
                name.endsWith(".sav") && bytes != null && bytes.isNotEmpty() && !bytes.isBlankBattery()
            } else held.save.entries
            // Folders with no file are no save, and a zip of them could never be placed.
            if (entries.values.none { it != null }) return null
            return Snapshot(saveZip(entries), null, held.physical)
        }
        if (isDataBridge(spot.folderUri) || spot.m64Package != null || DsApp.entries.any { it.slot == spot.slot }) {
            fun file() = readableChildren(spot.folderUri, spot.fileName.substringBeforeLast('/', ""))
                ?.singleOrNull { it.name == spot.fileName.substringAfterLast('/') }
            return guardedRead(spot, ::file) {
                val child = file() ?: return@guardedRead null
                if (child.isFolder) throw SaveNotPlaced()
                val bytes = readSave(child.uri, limit) ?: throw SaveNotPlaced()
                if ((child.size >= 0 || isDataBridge(spot.folderUri)) && bytes.size.toLong() != child.size) throw SaveNotPlaced()
                if (spot.m64Package != null && !M64PlusPlayer.validSize(spot.slot, bytes.size)) throw SaveNotPlaced()
                if (DsApp.entries.any { it.slot == spot.slot } && bytes.isEmpty()) throw SaveNotPlaced()
                if (spot.slot == PokeDaisyPlayer.SLOT) checkPokeBattery(bytes)
                if (spot.slot == FlycastPlayer.SLOT && bytes.size != FlycastPlayer.CARD_SIZE) throw SaveNotPlaced()
                Snapshot(bytes, child.uri)
            }
        }
        if (strict) {
            val parent = spot.fileName.substringBeforeLast('/', "")
            val name = spot.fileName.substringAfterLast('/')
            val listed = readableChildren(spot.folderUri, parent) ?: return null
            val file = listed.firstOrNull { it.name == name } ?: return null
            if (file.isFolder) throw SaveNotPlaced()
            return Snapshot(readSave(file.uri, limit) ?: throw SaveNotPlaced(), file.uri)
        }
        val uri = docs.find(spot.folderUri, spot.fileName) ?: return null
        return Snapshot(readSave(uri, limit) ?: return null, uri)
    }

    /** The same payload a receipt hashes, with the exact documents that contributed bytes. */
    internal fun storageWorking(spot: SaveSpot, limit: Long): Pair<String, Set<String>>? {
        if (spot.folders.isEmpty() && spot.search == null) {
            val (bytes, uri) = readSpot(spot, strict = true, limit = limit) ?: return null
            return md5Hex(bytes) to setOf(uri ?: return null)
        }
        val held = readFolders(spot, strict = true, limit = limit)
        if (held == Held.Unreadable) throw SaveNotPlaced()
        val save = (held as? Held.Found)?.save ?: return null
        val names = save.entries.filterValues { it != null }.keys
        if (names.isEmpty()) return null
        return md5Hex(saveZip(save.entries)) to names.mapTo(LinkedHashSet()) { save.uris.getValue(it) }
    }

    /** Measurement can use file lengths even when a slot cannot be read or proven safe to delete. */
    internal fun storageSaveFiles(spot: SaveSpot): List<StorageSaveFile> {
        if (spot.folders.isEmpty() && spot.search == null) {
            val parent = spot.fileName.substringBeforeLast('/', "")
            val name = spot.fileName.substringAfterLast('/')
            val file = storageRead { docs.children(spot.folderUri, parent) }
                ?.singleOrNull { !it.isFolder && it.name == name } ?: return emptyList()
            return listOf(storageSaveFile(file.uri, file.size))
        }
        val parts = storageRead { folderParts(spot) }.orEmpty()
        return buildList {
            for (part in parts) {
                for (file in storageRead { docs.list(spot.folderUri, part.path) }.orEmpty()) {
                    if (file.isFolder || storageRead { folderEntryAllowed(spot, part, file) } != true) continue
                    add(storageSaveFile(file.uri, file.size))
                }
            }
        }
    }

    private fun storageSaveFile(uri: String, listedSize: Long): StorageSaveFile =
        StorageSaveFile(uri, listedSize.takeIf { it >= 0 } ?: storageRead { docs.length(uri) }?.takeIf { it >= 0 })

    internal fun storagePlacementPending(game: Game, player: Player, spot: SaveSpot): Boolean {
        val key = key(game.backendId, game, player, spot)
        return marks.mark(pendingKey(key)) != null || marks.mark(tornKey(key)) != null
    }

    /** The portion left by a failed removal cannot be handed over as emulator progress. */
    internal fun noteStorageTorn(game: Game, player: Player, spot: SaveSpot) {
        val key = key(game.backendId, game, player, spot)
        val hash = readSnapshot(spot, strict = true)?.fragment
        if (hash == null) marks.clearMark(tornKey(key)) else marks.setMark(tornKey(key), hash)
        marks.clearMark(tornPartsKey(key))
    }

    internal fun backUpStorageSave(game: Game, player: Player, spot: SaveSpot, due: StorageRestoreDue) {
        val snapshot = readSnapshot(spot, strict = true) ?: return
        backup(player, "${spot.slot}-${spot.fileName}", snapshot.bytes)
        val current = key(game.backendId, game, player, spot)
        val library = RommCredentials.PLUGIN_ID
        val original = homeGameKey(due.ownerId)?.takeIf { homeGameId(library, it) == due.ownerId }
            ?.let { key(library, it, due.playerId, due.slot, markedFileName(due.playerId, spot)) }
        // Keep an identified fragment fenced if this working file later gets a new RomM owner.
        if (snapshot.matchesTorn(marks.mark(tornKey(current))) || snapshot.matchesTorn(original?.let { marks.mark(tornKey(it)) })) {
            marks.setMark(storageTornKey(spot), snapshot.fragment)
        }
    }

    internal fun clearStorageSaveMarks(game: Game, player: Player, spot: SaveSpot, keepTorn: Boolean = false) {
        val key = key(game.backendId, game, player, spot)
        marks.clearMark(key)
        marks.clearMark(pendingKey(key))
        if (!keepTorn) {
            marks.clearMark(tornKey(key))
            marks.clearMark(tornPartsKey(key))
            marks.clearMark(storageTornKey(spot))
        }
    }

    private fun storageTornKey(spot: SaveSpot): String {
        val folder = storageIdentity(spot.folderUri, sharedStorageAuthority?.removeSuffix(SharedStorageProvider.AUTHORITY_SUFFIX))
        return "storage-torn:${sha256("$folder\u0000${spot.fileName}")}"
    }

    private fun readSave(uri: String, limit: Long): ByteArray? =
        if (limit == Long.MAX_VALUE) docs.read(uri) else docs.readBounded(uri, minOf(limit, Int.MAX_VALUE.toLong()).toInt())

    /** Distinguish a verified missing folder from one that exists but cannot be listed. */
    private fun readableChildren(folder: String, path: String): List<SaveChild>? {
        var children = docs.children(folder, "") ?: throw SaveNotPlaced()
        var prefix = ""
        for (part in path.split('/').filter { it.isNotEmpty() }) {
            val child = children.firstOrNull { it.name == part } ?: return null
            if (!child.isFolder) throw SaveNotPlaced()
            prefix = if (prefix.isEmpty()) part else "$prefix/$part"
            children = docs.children(folder, prefix) ?: throw SaveNotPlaced()
        }
        return children
    }

    // Only Peanuts stores a savedata account directly at <title ID> under the grant.
    private fun SaveSpot.peanutsAccountId(): String? = folders.singleOrNull()?.takeIf {
        slot == PeanutsRecompPlayer.SLOT && it.name == it.path && PeanutsCatalog.hasTitleId(it.name)
    }?.name

    // The physical account outlives a process and can be reached by either kind of grant.
    private fun layoutKey(spot: SaveSpot) = "programs:" + sha256(markedFileName(PEANUTS_PLAYER, spot) + "\u0000" + spot.peanutsAccountId())

    /** Before the first placement here (including upgrades), use only a verified local RomM copy. */
    suspend fun seedSwitchLayout(library: LibraryBackend?, game: Game, player: Player, spots: List<SaveSpot>) {
        val spot = spots.singleOrNull() ?: return
        seedSwitchLayout(player, spot) { rommSyncedSave(library, game, spot.slot, SAVE_ZIP_LIMIT) }
    }

    internal suspend fun seedSwitchLayout(player: Player, spot: SaveSpot, synced: suspend () -> ByteArray?) {
        if (player !is PeanutsRecompPlayer || spot.peanutsAccountId() == null || marks.mark(layoutKey(spot)) != null) return
        val zip = synced() ?: return
        incomingFolderEntries(spot, zip)?.let { rememberPrograms(spot, it.keys) }
    }

    private fun rememberPrograms(spot: SaveSpot, paths: Collection<String>) {
        marks.setMark(layoutKey(spot), Json.encodeToString(paths.toList()))
    }

    private fun programLayout(spot: SaveSpot): List<String> =
        marks.mark(layoutKey(spot))?.let { Json.decodeFromString<List<String>>(it) }.orEmpty()

    // An earlier Eden read can reveal a sibling missing from the catalog. Cache only that
    // fact, never a profile's path assignments. A verified ZIP supplies it after restart.
    private val edenMultiProgram = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private fun SaveSpot.hasMultiplePrograms(account: String): Boolean =
        account in edenMultiProgram || switchProgramIds(account).drop(1).any(PeanutsCatalog::hasTitleId) ||
            programLayout(this).any { partOf(it) != account }

    // Storage operations can already hold the global lock. Use only local evidence in that case.
    private fun programMatches(spot: SaveSpot, account: String): Map<String, String> =
        if (!Thread.holdsLock(SaveFileLock) && spot.hasMultiplePrograms(account)) edenOwners(account) else emptyMap()

    private fun splitPrograms(
        layout: List<String>,
        account: String,
        physical: FolderSave,
        eden: Map<String, String>,
    ): FolderSave {
        // A lone application entry is indistinguishable from a Peanuts fallback, even in a
        // verified ZIP. Keep explicit secondary and shared owners, including in older layouts.
        val owners = layout.groupBy({ it.substringAfter('/') }, { partOf(it) })
            .filterValues { it.singleOrNull() != account }
        val entries = sortedMapOf<String, ByteArray?>()
        val uris = mutableMapOf<String, String>()
        for ((name, bytes) in physical.entries) {
            val path = name.substringAfter('/')
            val programs = switchProgramOwner(account, path)?.let { listOf(it) } ?: owners[path] ?: listOf(eden[path] ?: account)
            for (program in programs) {
                val target = "$program/$path"
                entries[target] = bytes
                uris[target] = physical.uris.getValue(name)
                // A new file can belong to a different program than its existing parent.
                var parent = path.removeSuffix("/").substringBeforeLast('/', "")
                while (parent.isNotEmpty()) {
                    val directory = "$program/$parent/"
                    entries[directory] = null
                    physical.uris["$account/$parent/"]?.let { uris[directory] = it }
                    parent = parent.substringBeforeLast('/', "")
                }
            }
        }
        return FolderSave(entries, uris)
    }

    /** Only names from the selected Eden profile, never its bytes. Ambiguous paths have no owner. */
    private fun edenOwners(account: String): Map<String, String> = try {
        readEdenOwners(account)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        emptyMap()
    }

    private fun readEdenOwners(account: String): Map<String, String> {
        val root = edenRoot() ?: return emptyMap()
        val player = EdenPlayer()
        val ready = edenSaveAccess(player, root) as? EdenSaveAccess.Ready ?: return emptyMap()
        val user = ready.profile as? EdenProfile.User ?: return emptyMap()
        val save = ready.save
        val programs = edenProgramSaves(account, edenFolderAccess(player, save.uri), save.prefix, user)
        return existingPrograms(save.uri, programs).flatMap { part ->
            val listed = docs.list(save.uri, part.path) ?: return emptyMap()
            listed.map { it.path + (if (it.isFolder) "/" else "") to part.name }
        }.groupBy({ it.first }, { it.second }).mapNotNull { (path, ids) -> ids.singleOrNull()?.let { path to it } }.toMap()
    }

    private fun readFolders(spot: SaveSpot, strict: Boolean, limit: Long, physical: Boolean = false): Held {
        val id = spot.peanutsAccountId()
        if (id == null) return readFolderContents(spot, strict || spot.isEdenSave, limit)
        val eden = if (physical) emptyMap() else programMatches(spot, id)
        // Serialize local readers and writers too. Closing a second descriptor for the same
        // file can release a process's POSIX lock while the first reader is still using it.
        val (held, layout) = synchronized(SaveFileLock) {
            val lock = docs.lockPeanuts(spot.folderUri, id) ?: throw SaveNotPlaced()
            val held = lock.use { readFoldersUnderLock(spot, limit) }
            if (physical || held !is Held.Found || !spot.hasMultiplePrograms(id)) return held
            held to programLayout(spot)
        }
        return Held.Found(splitPrograms(layout, id, held.save, eden), held.save)
    }

    // Placement already holds the lock through verification and rollback. Never reopen it there.
    private fun readFoldersUnderLock(spot: SaveSpot, limit: Long = Long.MAX_VALUE): Held {
        val account = spot.peanutsAccountId() ?: return readFolderContents(spot, strict = spot.isEdenSave, limit)
        val access = peanutsFolder(spot.folderUri)
        fun checkAccount() {
            if (!PeanutsRecompPlayer.accountReady(account, access)) throw SaveNotPlaced()
        }
        checkAccount()
        val held = readFolderContents(spot, strict = true, limit)
        checkAccount()
        if (held == Held.Unreadable) throw SaveNotPlaced()
        return held
    }

    private fun readFolderContents(spot: SaveSpot, strict: Boolean, limit: Long): Held {
        if (spot.missingFilter) return Held.Unreadable
        if (isHokkaidoTree(spot.folderUri)) return readHokkaido(spot, limit)
        if (isDataBridge(spot.folderUri)) return guardedRead(spot, { bridgeSnapshot(spot) }) {
            readEntries(spot, true, limit).also { if (it == Held.Unreadable) throw SaveNotPlaced() }
        }
        return readEntries(spot, strict, limit)
    }

    private fun readEntries(spot: SaveSpot, strict: Boolean, limit: Long): Held {
        val parts = try {
            folderParts(spot, strict)
        } catch (_: Exception) {
            return Held.Unreadable
        } ?: return Held.Unreadable
        if (parts.isEmpty()) return Held.Missing
        val entries = sortedMapOf<String, ByteArray?>()
        val uris = HashMap<String, String>()
        var remaining = limit
        try {
            for (part in parts) {
                if (strict && readableChildren(spot.folderUri, part.path) == null) continue
                val listed = docs.list(spot.folderUri, part.path) ?: if (strict) return Held.Unreadable else continue
                for (entry in listed) {
                    if (!(folderEntryAllowed(spot, part, entry) ?: return Held.Unreadable)) continue
                    val name = folderEntryName(part, entry)
                    entries[name] = if (entry.isFolder) null else {
                        val bytes = readSave(entry.uri, remaining) ?: return Held.Unreadable
                        if (isDataBridge(spot.folderUri) && entry.size >= 0 && entry.size != bytes.size.toLong()) return Held.Unreadable
                        if (limit != Long.MAX_VALUE) remaining -= bytes.size
                        bytes
                    }
                    uris[name] = entry.uri
                }
            }
        } catch (_: Exception) {
            return Held.Unreadable
        }
        if (spot.isEdenSave) {
            val application = spot.folders.first().name
            if (entries.keys.any { partOf(it) != application }) edenMultiProgram.add(application)
        }
        return if (entries.isEmpty()) Held.Missing else Held.Found(FolderSave(entries, uris))
    }

    private fun folderEntryName(part: SaveFolderPart, entry: SaveEntry): String =
        (if (part.name.isEmpty()) entry.path else "${part.name}/${entry.path}") + if (entry.isFolder) "/" else ""

    private fun folderEntryAllowed(spot: SaveSpot, part: SaveFolderPart, entry: SaveEntry): Boolean? {
        val filter = spot.filter ?: return true
        if (entry.isFolder) return false
        val head = if (filter.headerSize == 0) ByteArray(0) else docs.head(entry.uri, filter.headerSize) ?: return null
        return filter.accepts(folderEntryName(part, entry), head)
    }

    fun checkBridge(spot: SaveSpot, writing: Boolean): BridgeActivity? {
        DsApp.entries.firstOrNull { it.slot == spot.slot }?.let(dsIdle)
        if (spot.slot.startsWith("m64-") || isAppDataBridge(spot.folderUri)) {
            val pkg = spot.m64Package ?: throw SaveNotPlaced()
            val (location, plugin) = m64Route(pkg) ?: throw HokkaidoNotPlaced(HokkaidoCopy.unavailable)
            if (location.pkg != pkg || location.uri != spot.folderUri || !spot.fileName.startsWith(location.prefix) ||
                location.flat != ('/' !in spot.fileName.removePrefix(location.prefix)))
                throw HokkaidoNotPlaced("The emulator’s save folder changed. Check its settings.")
            if (!isAppDataBridge(spot.folderUri)) {
                val bridge = bridge ?: throw SaveNotPlaced()
                val activity = bridge.checkExternal(pkg, plugin)
                // A crash can strand the working copy. The next import skips existing files,
                // then shutdown exports them over any newer save in shared storage.
                val files = folderDocumentUri(treeUri("$plugin.saves", APP_DATA_ID), "$APP_DATA_ID$pkg/files")
                if (!bridge.holds(files)) throw HokkaidoNotPlaced(HokkaidoCopy.unavailable)
                val path = "GameData/" + spot.fileName.removePrefix(location.prefix)
                val privateFiles = readableChildren(files, path.substringBeforeLast('/'))
                if (privateFiles == null || privateFiles.any { it.name == path.substringAfterLast('/') }) {
                    val emulator = if (pkg == M64PlusPlayer.AE) "Mupen64Plus AE" else "M64Plus FZ"
                    throw HokkaidoNotPlaced("Open the game in $emulator and exit it from its menu to finish saving.")
                }
                return activity
            }
        }
        if (!isBridgeTree(spot.folderUri)) return null
        val bridge = bridge ?: throw BridgeUnavailable()
        if (isHokkaidoTree(spot.folderUri)) return bridge.check(spot, writing).also { hokkaidoPrograms(spot) }
        if (!bridge.holds(spot.folderUri)) throw BridgeUnavailable()
        // A search with no match yet, or a container spanning multiple units (GCI,
        // Xbox content, Wii U users), needs the provider's whole-package check.
        val unit = when {
            folderDocumentId(spot.folderUri) == SWAP2_HOME -> spot.folders.single().path
            spot.isEdenSave -> spot.folders.first().path
            spot.search != null -> folderParts(spot, strict = true)?.singleOrNull()?.path
            spot.folders.isEmpty() -> spot.fileName
            else -> null
        }
        return bridge.check(spot, writing, unit?.let { "${folderDocumentId(spot.folderUri)}/$it" })
    }

    private inline fun <S, T> guardedRead(spot: SaveSpot, snapshot: () -> S, read: () -> T): T {
        repeat(3) {
            val status = checkBridge(spot, writing = false)
            val before = snapshot()
            val value = read()
            if (before == snapshot() && status == checkBridge(spot, writing = false)) return value
        }
        throw HokkaidoNotPlaced("The save is changing. Close the game and try again.")
    }

    private fun bridgeSnapshot(spot: SaveSpot): Map<String, SaveChild> = buildMap {
        val pending = ArrayDeque<String>()
        for (part in folderParts(spot, strict = true) ?: throw SaveNotPlaced()) {
            val root = readableChildren(spot.folderUri, part.path.substringBeforeLast('/', ""))
                ?.singleOrNull { it.name == part.path.substringAfterLast('/') } ?: continue
            if (!root.isFolder) throw SaveNotPlaced()
            put(part.path, root)
            pending.add(part.path)
        }
        while (pending.isNotEmpty()) {
            val path = pending.removeFirst()
            for (child in docs.children(spot.folderUri, path) ?: throw SaveNotPlaced()) {
                val key = "$path/${child.name}"
                if (savePathParts(child.name)?.size != 1 || put(key, child) != null) throw SaveNotPlaced()
                if (child.isFolder) pending.add(key)
            }
        }
    }

    // Status covers the base title. Check siblings even when the committed folder is absent.
    private fun hokkaidoPrograms(spot: SaveSpot): Map<SaveFolderPart, SaveChild> = buildMap {
        val programs = spot.folders.map { it.name }
        for ((parent, parts) in spot.folders.groupBy { it.path.removeSuffix("/0").substringBeforeLast('/') }) {
            // readableChildren throws when a listing fails. Null means a folder on the way is missing,
            // as on a fresh install, and then no journal sibling can exist either.
            val children = readableChildren(spot.folderUri, parent).orEmpty().associateBy { it.name }
            if (hasHokkaidoJournal(children.keys, programs)) throw HokkaidoNotPlaced(HokkaidoCopy.journal)
            for (part in parts) {
                val child = children[part.name] ?: continue
                if (!child.isFolder) throw HokkaidoNotPlaced(HokkaidoCopy.unreadable)
                put(part, child)
            }
        }
    }

    // SaveChild equality includes size and modification time. Keep the program directories
    // in the comparison too, but only their contents belong in the ZIP.
    private fun hokkaidoSnapshot(spot: SaveSpot): Map<String, SaveChild> = buildMap {
        val pending = ArrayDeque<Pair<String, String>>()
        for ((part, root) in hokkaidoPrograms(spot)) {
            put(part.name, root)
            pending.add(part.name to part.path)
        }
        while (pending.isNotEmpty()) {
            val (name, path) = pending.removeFirst()
            val children = docs.children(spot.folderUri, path) ?: throw HokkaidoNotPlaced(HokkaidoCopy.unreadable)
            for (child in children) {
                val key = "$name/${child.name}"
                if (savePathParts(child.name)?.size != 1 || put(key, child) != null) throw HokkaidoNotPlaced(HokkaidoCopy.unreadable)
                if (child.isFolder) pending.add(key to "$path/${child.name}")
            }
        }
    }

    /** Neither engine guarantees a directory-wide atomic commit on shared storage. */
    private fun readHokkaido(spot: SaveSpot, limit: Long): Held {
        val bridge = bridge ?: throw HokkaidoNotPlaced(HokkaidoCopy.unavailable)
        repeat(3) { attempt ->
            try {
                val status = bridge.check(spot, writing = false)
                val before = hokkaidoSnapshot(spot)
                val entries = sortedMapOf<String, ByteArray?>()
                val uris = mutableMapOf<String, String>()
                var remaining = limit
                for ((path, child) in before) {
                    if ('/' !in path) continue
                    val name = if (child.isFolder) "$path/" else path
                    entries[name] = if (child.isFolder) null else {
                        val bytes = readSave(child.uri, remaining) ?: throw HokkaidoNotPlaced(HokkaidoCopy.unreadable)
                        if (child.size != bytes.size.toLong()) throw HokkaidoNotPlaced(HokkaidoCopy.unreadable)
                        remaining -= bytes.size
                        bytes
                    }
                    uris[name] = child.uri
                }
                val after = hokkaidoSnapshot(spot)
                if (bridge.check(spot, writing = false) == status && before == after) {
                    return if (entries.isEmpty()) Held.Missing else Held.Found(FolderSave(entries, uris))
                }
            } catch (cancelled: CancellationException) { throw cancelled }
              catch (failure: Exception) {
                if (attempt == 2) throw failure as? HokkaidoNotPlaced ?: HokkaidoNotPlaced(HokkaidoCopy.unreadable)
            }
        }
        throw HokkaidoNotPlaced(HokkaidoCopy.unreadable)
    }

    /** A snapshot kept until the library has accepted its exact bytes. */
    private fun stage(key: String, bytes: ByteArray): String {
        Files.createDirectories(handover)
        val file = handover.resolve("$key.zip")
        Files.write(file, bytes)
        return file.toUri().toString()
    }

    /** The folders [spot] moves. A search takes the matching children of its parent. */
    private fun folderParts(spot: SaveSpot, strict: Boolean = false): List<SaveFolderPart>? {
        if (spot.isEdenSave) return existingPrograms(spot.folderUri, spot.folders)
        val search = spot.search ?: return spot.folders
        if (savePathParts(search.parent) == null) return null
        val children = (if (strict) readableChildren(spot.folderUri, search.parent) else docs.children(spot.folderUri, search.parent)) ?: return emptyList()
        return children.mapNotNull { child ->
            if (!child.isFolder || savePathParts(child.name)?.size != 1) return@mapNotNull null
            if (!saveFolderNameMatches(child.name, search.nameContains)) return@mapNotNull null
            SaveFolderPart(child.name, "${search.parent}/${child.name}")
        }
    }

    private val SaveSpot.isEdenSave: Boolean
        get() = slot == EdenPlayer.SLOT && folders.size == 16 && folders.map { it.name } == switchProgramIds(folders.first().name)

    /** A program first played during this session may have created its account/…/0 directory. */
    fun onlyNewEdenPrograms(placed: SaveSpot, live: SaveSpot): Boolean {
        if (!live.isEdenSave || placed.folders.isEmpty()) return false
        // Eden creates account/<id>/0 the first time a program saves. Only an absent legacy directory may move there.
        fun same(before: SaveFolderPart, after: SaveFolderPart) = before == after ||
            (before.name == after.name && before.path.endsWith("/${before.name}") && after.path.endsWith("/${before.name}/0") &&
                readableChildren(placed.folderUri, before.path) == null)
        if (!same(placed.folders.first(), live.folders.first())) return false
        if (placed.folders.size == 1) return true // A return recorded before multi-program support.
        if (!placed.isEdenSave) return false
        return placed.folders.zip(live.folders).all { (before, after) -> same(before, after) }
    }

    // List the legacy user directory once instead of walking the provider for each absent program.
    private fun existingPrograms(root: String, programs: List<SaveFolderPart>): List<SaveFolderPart> {
        val legacy = programs.firstOrNull { it.path.endsWith("/${it.name}") } ?: return programs
        val parent = legacy.path.substringBeforeLast('/')
        val children = readableChildren(root, parent).orEmpty().associateBy { it.name }
        return programs.filter { part ->
            if (!part.path.startsWith("$parent/")) return@filter true
            val child = children[part.name] ?: return@filter false
            if (!child.isFolder) throw SaveNotPlaced()
            true
        }
    }

    /** Where the entry [name] of [spot]'s zip lives, below the player's folder. */
    private fun documentPath(spot: SaveSpot, name: String): String {
        spot.folders.singleOrNull()?.takeIf { it.name.isEmpty() }?.let {
            return (if (it.path.isEmpty()) "" else it.path + "/") + name.removeSuffix("/")
        }
        val partName = partOf(name)
        val base = spot.folders.firstOrNull { it.name == partName }?.path
            ?: spot.search?.takeIf { saveFolderNameMatches(partName, it.nameContains) }?.let { "${it.parent}/$partName" }
            ?: error("save could not be placed")
        return base + "/" + name.substringAfter('/').removeSuffix("/")
    }

    /** What a spot kept as folders holds. */
    private sealed interface Held {
        data object Missing : Held

        data object Unreadable : Held

        class Found(val save: FolderSave, val physical: FolderSave? = null) : Held
    }

    /** A spot's folders: zip entries and the document each is. */
    private class FolderSave(val entries: SortedMap<String, ByteArray?>, val uris: Map<String, String>) {
        companion object {
            val EMPTY = FolderSave(sortedMapOf(), emptyMap())
        }
    }

    /** Records [hash] as what the shell and the library agree the file holds. */
    private fun settle(key: String, hash: String) {
        marks.setMark(key, hash)
        marks.clearMark(pendingKey(key))
        marks.clearMark(placingImageKey(key))
        marks.clearMark(baselineKey(key))
        marks.clearMark(placingPartsKey(key))
        marks.clearMark(tornKey(key))
        marks.clearMark(tornPartsKey(key))
    }

    /** The programs a torn placement was writing, tied to its [torn] hash, so the others may stay beside it. */
    private fun carryTornParts(key: String, torn: String) {
        marks.mark(placingPartsKey(key))?.let { marks.setMark(tornPartsKey(key), "$torn\n$it") } ?: marks.clearMark(tornPartsKey(key))
        marks.clearMark(placingPartsKey(key))
    }

    private fun bytesEqual(a: ByteArray?, b: ByteArray?) = if (a == null || b == null) a == b else a.contentEquals(b)

    /**
     * After a failed write: puts [previous] back, or removes a file the write
     * created. When that does not work either, whatever the file now holds is
     * recorded as torn, so it is never handed over as progress.
     */
    private fun undo(key: String, target: String, previous: ByteArray?) {
        val undone = try {
            if (previous == null) {
                docs.delete(target)
            } else {
                docs.write(target, previous)
                docs.read(target)?.let { md5Hex(it) == md5Hex(previous) } ?: false
            }
        } catch (_: Exception) {
            false
        }
        if (undone) {
            marks.clearMark(pendingKey(key))
            return
        }
        val left = try {
            docs.read(target)
        } catch (_: Exception) {
            null
        }
        if (left != null) {
            marks.setMark(tornKey(key), md5Hex(left))
            marks.clearMark(tornPartsKey(key))
        }
    }

    /**
     * Keeps the newest [BACKUPS_KEPT] replaced files per player. The copy is read
     * back before this returns, so a caller can delete the original only once the
     * backup holds every byte.
     */
    private fun backup(player: Player, fileName: String, bytes: ByteArray) {
        val dir = backups.resolve(safeName(player.id))
        Files.createDirectories(dir)
        val stamp = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS").withZone(ZoneOffset.UTC).format(Instant.now())
        val file = dir.resolve("$stamp-${safeName(fileName)}")
        Files.write(file, bytes)
        if (!Files.readAllBytes(file).contentEquals(bytes)) error("backup did not match")
        val all = Files.list(dir).use { stream -> stream.collect(java.util.stream.Collectors.toList()) }
        all.sortedByDescending { it.fileName.toString() }.drop(BACKUPS_KEPT).forEach { Files.deleteIfExists(it) }
    }

    companion object {
        const val BACKUPS_KEPT = 20

        /** One mark per library, game, player, slot, and file. Hashed so any key fits a preference name. */
        fun key(libraryId: String, game: Game, player: Player, spot: SaveSpot): String =
            key(libraryId, game.remoteKey, player.id, spot.slot, markedFileName(player.id, spot))

        // A different Peanuts root may hold independent progress for the same game.
        private fun markedFileName(playerId: String, spot: SaveSpot) =
            when {
                playerId == PEANUTS_PLAYER -> "${peanutsFolderKey(spot.folderUri)}\u0000${spot.fileName}"
                DsApp.entries.any { it.slot == spot.slot } -> "${folderDocumentId(spot.folderUri)}\u0000${spot.fileName}"
                spot.m64Package != null -> "${spot.m64Package}\u0000${folderDocumentId(spot.folderUri)}\u0000${spot.fileName}"
                else -> spot.fileName
            }

        private fun key(libraryId: String, remoteKey: String, playerId: String, slot: String, fileName: String): String =
            sha256("$libraryId\u0000$remoteKey\u0000$playerId\u0000$slot\u0000$fileName")

        /**
         * A firmware mark that makes whatever is there the shell's: set while it writes,
         * and kept when what a failed write left cannot be read.
         */
        private const val ANY_BYTES = "any-bytes"

        private fun pendingKey(key: String): String = "placing:$key"

        private fun tornKey(key: String): String = "torn:$key"

        /** What a placement still pending should settle to, when program folders it kept aren't on RomM yet. */
        private fun baselineKey(key: String): String = "placing-baseline:$key"

        /** The programs (zip roots) a folder placement writes, carried to its torn mark if it fails. */
        private fun placingPartsKey(key: String): String = "placing-parts:$key"
        private fun tornPartsKey(key: String): String = "torn-parts:$key"

        /** The merged files a pending Peanuts placement writes, as the folder will hold them. */
        private fun placingImageKey(key: String): String = "placing-image:$key"

        private fun safeName(name: String): String =
            name.map { if (it.isLetterOrDigit() || it in "._-() ") it else '_' }.joinToString("").ifBlank { "save" }

        private fun sha256(text: String): String =
            MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}

/**
 * The folders and file name in a save name such as `mGBA/Game.srm`. Null for
 * an empty part, `.` or `..`, so a save never lands outside the folder the user picked.
 */
internal fun savePathParts(name: String): List<String>? {
    val parts = name.split('/')
    if (parts.any { it.isEmpty() || it == "." || it == ".." }) return null
    return parts
}

/** A search the shell can follow: a path inside the save folder, and a name to look for. */
private fun validSearch(search: SaveFolderSearch): Boolean =
    savePathParts(search.parent) != null && folderKey(search.nameContains).isNotEmpty()

/**
 * [name], upper-cased with `-` and `_` removed, contains [contains] written the same way.
 * How a PS2 folder card groups one game's saves, which share its serial.
 * A name that starts with `_` is never a match: PCSX2 keeps a deleted save as
 * `_pcsx2_deleted_<name>`, and a real save folder does not start with `_`.
 */
internal fun saveFolderNameMatches(name: String, contains: String): Boolean {
    if (name.startsWith("_")) return false
    val needle = folderKey(contains)
    return needle.isNotEmpty() && needle in folderKey(name)
}

private fun folderKey(name: String): String = buildString(name.length) {
    for (char in name) {
        if (char == '-' || char == '_') continue
        append(char.uppercaseChar())
    }
}

/** A game file this shell cannot read. A player that does not ask gets nothing, not a failure. */
private object UnreadableGameFile : GameFileReader {
    override fun read(offset: Long, length: Int): ByteArray? = null
}

/** Folders the shell can move: at least one, each name one distinct part and each path inside the player's folder. */
private fun validFolders(folders: List<SaveFolderPart>): Boolean =
    folders.isNotEmpty() &&
        folders.map { it.name }.distinct().size == folders.size &&
        folders.all { (savePathParts(it.name)?.size == 1 || (folders.size == 1 && it.name.isEmpty())) &&
            (savePathParts(it.path) != null || (folders.size == 1 && it.name.isEmpty() && it.path.isEmpty())) }

/** Peanuts maps every program to one DM_SAVE. A file cannot also be a directory. */
private fun mergePrograms(account: String, entries: Map<String, ByteArray?>, conflicts: MutableSet<String>? = null): SortedMap<String, ByteArray?>? {
    val merged = sortedMapOf<String, ByteArray?>()
    var compatible = true
    for ((name, bytes) in entries) {
        val target = "$account/${name.substringAfter('/')}"
        if ((target in merged && !merged[target].contentEquals(bytes)) ||
            (if (bytes == null) target.removeSuffix("/") in merged else "$target/" in merged)) {
            compatible = false
            conflicts?.add(target.substringAfter('/').removeSuffix("/"))
        }
        merged[target] = bytes
    }
    return merged.takeIf { compatible }
}

/** The part an entry of a save zip is in: its first folder. */
private fun partOf(name: String): String = name.substringBefore('/')

/** The largest a save zip may unpack to, so a broken or hostile one cannot fill memory. */
internal const val SAVE_ZIP_LIMIT = 256L * 1024 * 1024

/**
 * One fixed local date and time for every entry, so a zip's bytes depend only on
 * its entries. A zip keeps local time, converted in the zone in force when the
 * entry is made, so this is worked out then too: the zone can change while Foldcade runs.
 */
private fun saveZipTime(): Long =
    LocalDateTime.of(2000, 1, 1, 0, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

/** [entries] as a zip whose bytes depend only on them: in name order, with one fixed time. */
internal fun saveZip(entries: Map<String, ByteArray?>): ByteArray {
    val out = ByteArrayOutputStream()
    ZipOutputStream(out).use { zip ->
        for ((name, bytes) in entries.toSortedMap()) {
            zip.putNextEntry(ZipEntry(name).apply { time = saveZipTime() })
            if (bytes != null) zip.write(bytes)
            zip.closeEntry()
        }
    }
    return out.toByteArray()
}

/**
 * The first folder of each entry in [zip], or null when [zip] is not a whole zip.
 * Used to refuse a save that names a folder the search does not allow.
 */
internal fun saveZipRoots(zip: ByteArray): Set<String>? {
    val listed = zipEntryCount(zip) ?: return null
    val roots = linkedSetOf<String>()
    var read = 0
    try {
        ZipInputStream(ByteArrayInputStream(zip)).use { input ->
            while (true) {
                val entry = input.nextEntry ?: break
                read++
                val first = entry.name.removeSuffix("/").substringBefore('/')
                if (first.isEmpty()) return null
                roots += first
            }
        }
    } catch (_: Exception) {
        return null
    }
    if (read != listed) return null
    return roots
}

/**
 * The entries of a save zip, a folder's name ending in `/` with null bytes.
 * Every folder below a part is named, so two zips of the same files have the
 * same entries, whichever folders they list. Null when [zip] is not a whole
 * zip, holds no file, unpacks too large, or names anything outside [parts]: an
 * unknown first folder, an empty name, `.`, `..`, or one name twice.
 */
internal fun saveEntries(zip: ByteArray, parts: Set<String>): SortedMap<String, ByteArray?>? {
    // A zip cut short still reads as one with fewer files, which would remove the rest.
    val listed = zipEntryCount(zip) ?: return null
    val entries = sortedMapOf<String, ByteArray?>()
    var total = 0L
    var read = 0
    try {
        ZipInputStream(ByteArrayInputStream(zip)).use { input ->
            while (true) {
                val entry = input.nextEntry ?: break
                read++
                val isFolder = entry.name.endsWith("/")
                val segments = entry.name.removeSuffix("/").split('/')
                if ("" !in parts && segments.first() !in parts) return null
                if (segments.any { it.isEmpty() || it == "." || it == ".." || '\\' in it }) return null
                // A part's own folder is not an entry. A file cannot be one.
                if (segments.size == 1 && "" !in parts) {
                    if (isFolder) continue else return null
                }
                for (depth in 2 until segments.size) entries[segments.take(depth).joinToString("/") + "/"] = null
                val name = entry.name.removeSuffix("/") + if (isFolder) "/" else ""
                if (isFolder) {
                    entries[name] = null
                    continue
                }
                if (name in entries) return null
                val bytes = readCapped(input, SAVE_ZIP_LIMIT - total) ?: return null
                total += bytes.size
                entries[name] = bytes
            }
        }
    } catch (_: Exception) {
        return null
    }
    if (read != listed) return null
    // A name that is both a file and a folder cannot be written.
    if (entries.any { (name, bytes) -> bytes != null && "$name/" in entries }) return null
    return entries.takeIf { it.values.any { bytes -> bytes != null } }
}

/**
 * How many entries the zip's central directory lists, read from its end
 * record, or null when [zip] has none: it is cut short, or not a zip.
 */
internal fun zipEntryCount(zip: ByteArray): Int? {
    val earliest = maxOf(0, zip.size - ZIP_END_RECORD - 0xffff)
    for (at in zip.size - ZIP_END_RECORD downTo earliest) {
        if (zip[at] == 0x50.toByte() && zip[at + 1] == 0x4b.toByte() && zip[at + 2] == 0x05.toByte() && zip[at + 3] == 0x06.toByte()) {
            return (zip[at + 10].toInt() and 0xff) or ((zip[at + 11].toInt() and 0xff) shl 8)
        }
    }
    return null
}

private const val ZIP_END_RECORD = 22

/** All of [input], or null when it holds more than [limit] bytes. */
private fun readCapped(input: InputStream, limit: Long): ByteArray? {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    var read = 0L
    while (true) {
        val count = input.read(buffer)
        if (count < 0) return out.toByteArray()
        read += count
        if (read > limit) return null
        out.write(buffer, 0, count)
    }
}

internal fun md5Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }

internal fun digestHex(input: InputStream, interruptible: Boolean = false, limit: Long = Long.MAX_VALUE): String {
    val digest = MessageDigest.getInstance("MD5")
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    while (true) {
        if (interruptible) checkFirmwareCancellation()
        val count = input.read(buffer)
        if (count < 0) break
        total += count
        check(total <= limit) { "firmware exceeds size limit" }
        digest.update(buffer, 0, count)
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

internal fun checkFirmwareCancellation() {
    if (Thread.currentThread().isInterrupted) throw CancellationException("BIOS preparation cancelled")
}

/** Bounded chunks let B stop a local BIOS copy as well as a core download. */
internal fun copyFirmwareBytes(input: InputStream, output: java.io.OutputStream, limit: Long = MAX_FIRMWARE_BYTES) {
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    while (true) {
        checkFirmwareCancellation()
        val count = input.read(buffer)
        if (count < 0) break
        total += count
        check(total <= limit) { "firmware exceeds size limit" }
        checkFirmwareCancellation()
        output.write(buffer, 0, count)
    }
    checkFirmwareCancellation()
}

/** A firmware file at most this large is held so a failed write can put it back. */
private const val FIRMWARE_RESTORE_LIMIT = 16 * 1024 * 1024
internal const val MAX_FIRMWARE_BYTES = 512L * 1024 * 1024

/** Reads at most limit + 1 bytes, growing with the body rather than the caller's ceiling. */
internal fun readSaveStream(input: InputStream, limit: Int): ByteArray? {
    require(limit >= 0)
    val output = ByteArrayOutputStream(minOf(limit, 8192))
    val buffer = ByteArray(8192)
    var total = 0L
    while (total <= limit) {
        val count = input.read(buffer, 0, minOf(buffer.size.toLong(), limit.toLong() + 1 - total).toInt())
        if (count < 0) return output.toByteArray()
        if (count == 0) {
            val byte = input.read()
            if (byte < 0) return output.toByteArray()
            if (++total > limit) return null
            output.write(byte)
        } else {
            total += count
            if (total > limit) return null
            output.write(buffer, 0, count)
        }
    }
    return null
}

/** A fresh profile can be missing every directory below NAND. Always use the provider's
 * returned parent ID, including when it differs from the requested display name. */
internal fun ensureSaveDirectories(
    root: String, parts: List<String>, find: (String, String) -> String?, mkdir: (String, String) -> String?,
): String? {
    var parent = root
    for (part in parts) parent = find(parent, part) ?: mkdir(parent, part) ?: return null
    return parent
}

/**
 * [SaveDocuments] over a [ContentResolver] and the tree grants the user gave.
 * A listing Android's external storage provider answers as empty is read again from the
 * file system while [shared] allows (see [directTreeChildren]), so a full save folder never
 * looks empty or missing a file it holds.
 */
internal class AndroidSaveDocuments(
    private val resolver: ContentResolver,
    private val shared: () -> SharedStorage? = ::sharedStorageWithAccess,
) : SaveDocuments {
    override val firmwareNewOnly = true

    override fun lockPeanuts(folderUri: String, id: String): java.io.Closeable? {
        // Peanuts holds an exclusive FileChannel lock while a game, backup or restore is active.
        // The file persists when idle. Closing this stream also releases the shared lock.
        val name = "$id.lock"
        val uri = find(folderUri, name) ?: create(folderUri, name) ?: return null
        val fd = try { resolver.openFileDescriptor(uri.toUri(), "r") } catch (_: Exception) { null } ?: return null
        val stream = android.os.ParcelFileDescriptor.AutoCloseInputStream(fd)
        try {
            if (stream.channel.tryLock(0L, Long.MAX_VALUE, true) != null) return stream
        } catch (_: Exception) {
            // An unsupported provider or a competing lock must never allow an unguarded write.
        }
        stream.close()
        return null
    }

    override fun fileVersion(uri: String): Pair<Long, Long>? = try {
        resolver.openFileDescriptor(Uri.parse(uri), "r")?.use {
            val stat = android.system.Os.fstat(it.fileDescriptor)
            if (!android.system.OsConstants.S_ISREG(stat.st_mode) || stat.st_size <= 0 || stat.st_mtim.tv_sec <= 0) null
            else stat.st_size to stat.st_mtim.tv_sec * 1_000_000_000L + stat.st_mtim.tv_nsec
        }
    } catch (_: Exception) { null }

    override fun absolutePath(uri: String): String? = try {
        resolver.openFileDescriptor(uri.toUri(), "r")?.use {
            android.system.Os.readlink("/proc/self/fd/${it.fd}").takeIf { path -> path.startsWith('/') }
        }
    } catch (_: Exception) { null }

    override fun readBounded(uri: String, limit: Int): ByteArray? = try {
        if (limit < 0) null else resolver.openInputStream(Uri.parse(uri))?.use { readSaveStream(it, limit) }
    } catch (_: Exception) { null }
    override fun displayName(uri: String): String? = try {
        resolver.query(Uri.parse(uri), arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    } catch (_: Exception) {
        null
    }

    override fun find(folderUri: String, name: String): String? {
        val tree = Uri.parse(folderUri)
        val parts = savePathParts(name) ?: return null
        return try {
            var parent = folderDocumentId(tree.toString())
            for (part in parts.dropLast(1)) {
                parent = child(tree, parent, part, directory = true) ?: return null
            }
            child(tree, parent, parts.last(), directory = false)
                ?.let { DocumentsContract.buildDocumentUriUsingTree(tree, it).toString() }
        } catch (_: Exception) {
            null
        }
    }

    private fun ensureDirectories(tree: Uri, parts: List<String>) = ensureSaveDirectories(
        folderDocumentId(tree.toString()), parts,
        find = { parent, name -> child(tree, parent, name, directory = true) },
        mkdir = { parent, name -> createIn(tree, parent, DocumentsContract.Document.MIME_TYPE_DIR, name) },
    )

    override fun create(folderUri: String, name: String): String? {
        val tree = Uri.parse(folderUri)
        val parts = savePathParts(name) ?: return null
        val created = try {
            val parent = ensureDirectories(tree, parts.dropLast(1)) ?: return null
            val parentUri = DocumentsContract.buildDocumentUriUsingTree(tree, parent)
            DocumentsContract.createDocument(resolver, parentUri, "application/octet-stream", parts.last())
        } catch (_: Exception) {
            null
        } ?: return find(folderUri, name)
        // A provider that renamed the file would leave the player reading a different one.
        if (displayName(created.toString()) != parts.last()) {
            try {
                DocumentsContract.deleteDocument(resolver, created)
            } catch (_: Exception) {
                Unit
            }
            return null
        }
        return created.toString()
    }

    /** The id of the child of [parentId] named exactly [name], a folder or not as asked, or null. */
    private fun child(tree: Uri, parentId: String, name: String, directory: Boolean): String? {
        val columns = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        var listed = 0
        val found = resolver.query(children, columns, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                listed++
                val isDirectory = cursor.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR
                if (cursor.getString(1) == name && isDirectory == directory) return@use cursor.getString(0)
            }
            null
        }
        if (found != null || listed > 0) return found
        return directChildren(tree, parentId)?.firstOrNull { it.name == name && it.isFolder == directory }?.id
    }

    /** [parentId]'s children read from the file system, for a listing the provider answered as empty. */
    private fun directChildren(tree: Uri, parentId: String): List<Child>? =
        directTreeChildren(shared(), tree.authority, parentId)?.map { (id, file) ->
            Child(id, file.name, file.isDirectory, file.length(), file.lastModified())
        }

    /** A new folder named exactly [name] in [parentId], or null. */
    private fun createIn(tree: Uri, parentId: String, mime: String, name: String): String? {
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, parentId)
        val created = DocumentsContract.createDocument(resolver, parent, mime, name) ?: return null
        if (displayName(created.toString()) != name) {
            DocumentsContract.deleteDocument(resolver, created)
            return null
        }
        return DocumentsContract.getDocumentId(created)
    }

    override fun read(uri: String): ByteArray? = try {
        resolver.openInputStream(Uri.parse(uri))?.use { it.readBytes() }
    } catch (_: Exception) {
        null
    }

    override fun md5(uri: String): String? = try {
        resolver.openInputStream(Uri.parse(uri))?.use { input -> digestHex(input) }
    } catch (_: Exception) {
        null
    }

    override fun firmwareMd5(uri: String): String? = try {
        resolver.openInputStream(Uri.parse(uri))?.use { digestHex(it, interruptible = true, limit = MAX_FIRMWARE_BYTES) }
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (_: Exception) { checkFirmwareCancellation(); null }

    override fun copy(sourceUri: String, targetUri: String): Boolean = try {
        val source = resolver.openInputStream(Uri.parse(sourceUri)) ?: return false
        val target = resolver.openOutputStream(Uri.parse(targetUri), "wt") ?: run {
            source.close()
            return false
        }
        source.use { input ->
            target.use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                }
            }
        }
        true
    } catch (_: Exception) {
        false
    }

    override fun copyFirmware(source: String, target: String): Boolean = try {
        resolver.openInputStream(Uri.parse(source))?.use { input ->
            val descriptor = resolver.openFileDescriptor(Uri.parse(target), "wt") ?: return false
            android.os.ParcelFileDescriptor.AutoCloseOutputStream(descriptor).use { output ->
                copyFirmwareBytes(input, output)
                output.flush()
                output.fd.sync()
            }
        } != null
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (_: Exception) { checkFirmwareCancellation(); false }

    override fun renameFirmware(uri: String, leaf: String): String? =
        DocumentsContract.renameDocument(resolver, Uri.parse(uri), leaf)?.toString()

    override fun publishFirmware(folder: String, name: String, source: String, hash: String, header: ByteArray): Boolean =
        publishNewFirmware(this, folder, name, source, hash, header)

    override fun length(uri: String): Long? = try {
        val parsed = Uri.parse(uri)
        val reported = resolver.query(parsed, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
        }
        reported ?: resolver.openFileDescriptor(parsed, "r")?.use { descriptor ->
            descriptor.statSize.takeIf { it >= 0 }
        }
    } catch (_: Exception) {
        null
    }

    override fun readAt(uri: String, offset: Long, length: Int): ByteArray? = try {
        resolver.openFileDescriptor(Uri.parse(uri), "r")?.use { descriptor ->
            FileInputStream(descriptor.fileDescriptor).channel.use { channel ->
                val size = channel.size()
                if (offset in 0 until size) channel.position(offset)
                readSlice(size, offset, length) { channel.read(it) }
            }
        }
    } catch (_: Exception) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }

    override fun openRead(uri: String): SaveDocumentRead? {
        val descriptor = try {
            resolver.openFileDescriptor(Uri.parse(uri), "r")
        } catch (_: Exception) {
            null
        } ?: return null
        return try {
            val input = FileInputStream(descriptor.fileDescriptor)
            val channel = input.channel
            object : SaveDocumentRead {
                override fun read(offset: Long, length: Int): ByteArray? = try {
                    val size = channel.size()
                    if (offset in 0 until size) channel.position(offset)
                    readSlice(size, offset, length) { channel.read(it) }
                } catch (_: Exception) {
                    null
                } catch (_: OutOfMemoryError) {
                    null
                }

                override fun close() {
                    try { input.close() } finally { descriptor.close() }
                }
            }
        } catch (_: Exception) {
            descriptor.close()
            null
        }
    }

    override fun write(uri: String, bytes: ByteArray) {
        val out = resolver.openOutputStream(Uri.parse(uri), "wt") ?: error("save could not be opened for writing")
        out.use { it.write(bytes) }
        // A bridge descriptor can finish committing asynchronously after close. Do not advance to
        // another file (or start rollback) until the published bytes are visible.
        if (isBridgeTree(uri)) {
            val deadline = android.os.SystemClock.elapsedRealtime() + 5_000
            while (read(uri)?.contentEquals(bytes) != true) {
                if (android.os.SystemClock.elapsedRealtime() >= deadline) error("Save commit could not be verified")
                Thread.sleep(50)
            }
        }
    }

    override fun delete(uri: String): Boolean = try {
        DocumentsContract.deleteDocument(resolver, Uri.parse(uri))
    } catch (_: Exception) {
        false
    }

    override fun head(uri: String, size: Int): ByteArray? = try {
        resolver.openInputStream(Uri.parse(uri))?.use { input ->
            val bytes = ByteArray(size)
            var filled = 0
            while (filled < size) {
                val count = input.read(bytes, filled, size - filled)
                if (count < 0) break
                filled += count
            }
            bytes.copyOf(filled)
        }
    } catch (_: Exception) {
        null
    }

    override fun childNames(folderUri: String): List<String>? = try {
        val tree = Uri.parse(folderUri)
        listChildren(tree, folderDocumentId(tree.toString())).map { it.name }
    } catch (_: Exception) {
        null
    }

    override fun list(folderUri: String, name: String): List<SaveEntry>? {
        val tree = Uri.parse(folderUri)
        val parts = if (name.isEmpty()) emptyList() else savePathParts(name) ?: return null
        var folder = folderDocumentId(tree.toString())
        for (part in parts) {
            folder = listChildren(tree, folder).firstOrNull { it.name == part && it.isFolder }?.id ?: return null
        }
        val found = mutableListOf<SaveEntry>()
        val pending = ArrayDeque(listOf("" to folder))
        while (pending.isNotEmpty()) {
            val (path, id) = pending.removeFirst()
            for (child in listChildren(tree, id)) {
                val childPath = if (path.isEmpty()) child.name else "$path/${child.name}"
                val uri = DocumentsContract.buildDocumentUriUsingTree(tree, child.id).toString()
                found += SaveEntry(childPath, uri, child.isFolder, child.size)
                if (child.isFolder) pending += childPath to child.id
            }
        }
        return found
    }

    override fun createFolder(folderUri: String, name: String): Boolean {
        val tree = Uri.parse(folderUri)
        val parts = savePathParts(name) ?: return false
        return try {
            ensureDirectories(tree, parts) != null
        } catch (_: Exception) {
            false
        }
    }

    override fun children(folderUri: String, path: String): List<SaveChild>? {
        val tree = Uri.parse(folderUri)
        val parent = if (isHokkaidoTree(folderUri)) {
            // The bridge has stable path IDs. Avoid walking every ancestor on every strict listing.
            if (path.isNotEmpty() && savePathParts(path) == null) return null
            "hokkaido:$path"
        } else if (path.isEmpty()) {
            folderDocumentId(tree.toString())
        } else {
            val parts = savePathParts(path) ?: return null
            var folder = folderDocumentId(tree.toString())
            for (part in parts) {
                folder = listChildren(tree, folder).firstOrNull { it.name == part && it.isFolder }?.id ?: return null
            }
            folder
        }
        return listChildren(tree, parent).map { child ->
            SaveChild(
                child.name,
                DocumentsContract.buildDocumentUriUsingTree(tree, child.id).toString(),
                child.isFolder,
                child.size,
                child.modifiedMillis,
            )
        }
    }

    private class Child(val id: String, val name: String, val isFolder: Boolean, val size: Long, val modifiedMillis: Long)

    /** The children of [parentId]. Throws when the provider does not answer, unlike [child]. */
    private fun listChildren(tree: Uri, parentId: String): List<Child> {
        val columns = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val cursor = resolver.query(children, columns, null, null, null) ?: error("save folder could not be listed")
        val listed = cursor.use {
            buildList {
                while (it.moveToNext()) {
                    val size = if (it.isNull(3)) -1L else it.getLong(3)
                    val modified = if (it.isNull(4)) 0L else it.getLong(4)
                    add(Child(it.getString(0), it.getString(1), it.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR, size, modified))
                }
            }
        }
        return listed.ifEmpty { directChildren(tree, parentId) ?: listed }
    }
}

/**
 * [SaveDocuments.create] for a save the read found missing. A document that already holds bytes
 * is not new, so it is never written over unread: the read may have missed it (a listing can come
 * back empty), and create can hand back the file already there. Null when it holds bytes, read
 * or, when it can't be read, as its size.
 */
internal fun createNewSave(docs: SaveDocuments, folderUri: String, path: String): String? {
    val created = docs.create(folderUri, path) ?: return null
    // A document that can't be opened still says its size. A bridge's new document may say neither.
    val holdsBytes = docs.read(created)?.let { it.isNotEmpty() } ?: ((docs.length(created) ?: 0L) > 0L)
    return created.takeUnless { holdsBytes }
}

/** Shared-storage names ignore case. A provider spelling difference must never allow replacement. */
private fun findFirmwareFile(docs: SaveDocuments, folder: String, name: String): String? {
    docs.find(folder, name)?.let { return it }
    var current = folder
    for (part in name.split('/')) {
        current = docs.children(current, "")?.firstOrNull { it.name.equals(part, true) }?.uri ?: return null
    }
    return current
}

/** Thor stages the write and atomically creates the final name on close. No placeholder or rename. */
private fun publishDuckStationBios(docs: SaveDocuments, folder: String, name: String, image: ByteArray): Boolean {
    val root = folderDocumentId(DuckStationPlayer.DATA_FOLDER)
    if (!isDataBridge(folder) || folderDocumentId(folder) != root ||
        savePathParts(name)?.let { it.size == 2 && it.first() == DuckStationPlayer.BIOS } != true) return false
    if (findFirmwareFile(docs, folder, name) != null || image.isEmpty()) return false
    checkFirmwareCancellation()
    if (!docs.createFolder(folder, DuckStationPlayer.BIOS)) return false
    val target = folderDocumentUri(folder, "$root/$name")
    docs.write(target, image)
    return docs.read(target)?.contentEquals(image) == true
}

/** Publishes only a complete, checked new image. The player's existing image always wins. */
internal fun publishNewFirmware(docs: SaveDocuments, folder: String, name: String, source: String, hash: String, header: ByteArray = byteArrayOf()): Boolean {
    checkFirmwareCancellation()
    if (findFirmwareFile(docs, folder, name) != null) return false
    val parent = name.substringBeforeLast('/', "")
    val leaf = name.substringAfterLast('/')
    val tempName = listOf(parent, ".foldcade-${java.util.UUID.randomUUID()}.partial").filter { it.isNotEmpty() }.joinToString("/")
    val temp = docs.create(folder, tempName) ?: return false
    var published = false
    var renamed: String? = null
    try {
        if (!docs.copyFirmware(source, temp) || docs.firmwareMd5(temp) != hash) return false
        // A background RomM refresh can replace the source after selection.
        // Publish only the image whose bytes selected this core's destination.
        if (header.isNotEmpty() && docs.head(temp, header.size)?.contentEquals(header) != true) return false
        checkFirmwareCancellation()
        if (findFirmwareFile(docs, folder, name) != null) return false
        renamed = docs.renameFirmware(temp, leaf) ?: return false
        if (docs.displayName(renamed) != leaf || docs.firmwareMd5(renamed) != hash) return false
        published = true
        return true
    } finally {
        // Opaque ids may survive rename. Only clean up when publication did not finish.
        if (!published) runCatching { docs.delete(renamed ?: temp) }
    }
}

/** Use the failed reading itself, without starting the provider again to explain the failure. */
internal fun otherEdenUnavailable(other: EdenPlayer, access: EdenSaveAccess): UnresolvedSaveNotPlaced {
    val issue = edenSpotIssue(other, access)
    return UnresolvedSaveNotPlaced(detail = issue.detail ?: app.foldcade.language.SaveProtectionCopy.spot(issue.reason),
        incompatible = true)
}

private fun edenSpotIssue(player: Player, access: EdenSaveAccess): SpotFact.Unresolved {
    fun issue(kind: SpotIssue) = SpotFact.Unresolved(kind,
        if (player.id == "eden-duo") app.foldcade.language.SaveProtectionCopy.spot(kind, eden = player.displayName) else null)
    return when (access) {
        EdenSaveAccess.Unknown -> issue(SpotIssue.EdenLocation)
        EdenSaveAccess.Uninitialized -> issue(SpotIssue.NoProfile)
        is EdenSaveAccess.NeedsGrant -> issue(SpotIssue.EdenGrant)
        is EdenSaveAccess.Ready -> when (access.profile) {
            EdenProfile.Missing -> issue(SpotIssue.NoProfile)
            EdenProfile.Unreadable -> issue(SpotIssue.EdenProfile)
            is EdenProfile.User -> SpotFact.Unresolved(SpotIssue.NoTitleId, "Foldcade couldn’t find this Switch game’s save folder.")
        }
    }
}

/** A game file Foldcade reads by its shared-storage path, as Hokkaido was given it. */
private class PathGameFile(private val file: java.io.File) : GameFileReader {
    override fun read(offset: Long, length: Int): ByteArray? = try {
        if (offset < 0 || length < 0) null else java.io.RandomAccessFile(file, "r").use { raf ->
            val size = raf.length()
            if (offset >= size) ByteArray(0) else {
                val bytes = ByteArray(minOf(length.toLong(), size - offset).toInt())
                raf.seek(offset)
                raf.readFully(bytes)
                bytes
            }
        }
    } catch (_: Exception) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }
}

/** No folder to read: a title ID that needs Hokkaido's keys stays unknown. */
private object NoSaveFolder : app.foldcade.api.plugin.SaveFolderAccess {
    override fun list(path: String): List<SaveFolderEntry>? = null
    override fun read(path: String, limit: Int): ByteArray? = null
    override fun read(path: String, offset: Long, length: Int): ByteArray? = null
    override fun write(path: String, bytes: ByteArray): Boolean = false
    override fun createFolder(path: String): Boolean = false
    override fun moveToBackup(path: String): Boolean = false
}
