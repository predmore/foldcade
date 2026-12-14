package app.foldcade.plugins.romm

import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.LibraryBackend
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.api.plugin.PluginException
import app.foldcade.romm.RomFileSummary
import app.foldcade.romm.RomSummary
import app.foldcade.romm.RommClient
import app.foldcade.romm.writeDurably
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** One RomM file, identified by the server's file id, even when two add-ons have the same name. */
data class RommGameFile(
    val id: Long, val fileName: String, val sizeBytes: Long, val selected: Boolean, val downloaded: Boolean,
    /** Updates and enabled DLC unavailable in any version folder. Null means an unknown size. */
    val extraDownloadBytes: Long? = 0L,
    val updateCount: Int = 0,
    val lastOpened: Boolean = false,
    val downloadFailed: Boolean = false,
    val skipped: Boolean = false,
    val partialBytes: Long = 0L,
)

data class RommGameFiles(
    val versions: List<RommGameFile>, val dlc: List<RommGameFile>, val hasDownload: Boolean,
    /** Turning off the missing packs would leave a complete, verified game and its updates. */
    val onlyDlcMissing: Boolean,
)

/** Focus and player resolution only read a snapshot prepared during listing, selection or download. */
fun LibraryBackend.rommGameFiles(game: Game): RommGameFiles? = (this as? RommLibrary)?.gameFiles(game)

/** Record only a file actually handed to a player. A download or menu change is not a launch. */
suspend fun LibraryBackend.noteRommVersionOpened(game: Game, target: LaunchTarget?) {
    val wiring = (this as? RommLibrary)?.connection?.peek() ?: return
    val id = game.remoteKey.toLongOrNull() ?: return
    val versions = wiring.choices.view(id)?.versions?.takeIf { it.isNotEmpty() } ?: return
    val uri = (target as? LaunchTarget.ContentUri)?.uri ?: return
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        try {
            val path = wiring.contentUris.pathFor(uri) ?: return@withContext
            val file = versions.singleOrNull {
                RommClient.romCacheFile(wiring.romRoot, id, it.fileName, listOf(it.id)) == path
            } ?: return@withContext
            wiring.choices.opened(id, file)
        } catch (_: IOException) {
            // History is best effort. The player already has the game.
        }
    }
}

suspend fun LibraryBackend.chooseRommVersion(game: Game, fileId: Long): Game =
    (this as? RommLibrary ?: throw PluginException.Unavailable("RomM is unavailable."))
        .changeGameFiles(game, setOf(fileId), null)

suspend fun LibraryBackend.setRommDlc(
    game: Game, fileIds: Set<Long>, enabled: Boolean, skipMissing: Boolean = false, restoreSkipped: Set<Long> = emptySet(),
): Game =
    (this as? RommLibrary ?: throw PluginException.Unavailable("RomM is unavailable."))
        .changeGameFiles(game, fileIds, enabled, skipMissing, restoreSkipped)

@Serializable
internal data class FileChoice(
    val version: Long? = null,
    val disabled: Map<Long, String?> = emptyMap(),
    /** Only "Play without" warrants a reminder. A normal opt-out never does. */
    val skipped: Map<Long, String> = emptyMap(),
) {
    /** A rescan can renumber files. A unique name can recover an opt-out, never choose a game. */
    fun disabledIds(rom: RomSummary): Set<Long> {
        val dlc = rom.files.filter { it.category == "dlc" }
        return disabled.mapNotNullTo(mutableSetOf()) { (id, name) ->
            dlc.find { it.id == id }?.id ?: dlc.singleOrNull { it.fileName == name }?.id
        }
    }
}

/** Download choices live outside the download, under the same server key as the catalog. */
internal class RommFileChoices(private val root: Path, private val downloads: Path) {
    private val views = ConcurrentHashMap<Long, RommGameFiles>()

    fun view(id: Long): RommGameFiles? = views[id]

    private fun saved(id: Long): Path = root.resolve("$id.json")

    // History is independent of the selected version and of the lifetime of its download.
    private fun history(id: Long) = root.resolve("$id.opened")
    private fun RommGameFile.identity() = "$id/$sizeBytes/$fileName"

    @Synchronized
    fun opened(id: Long, file: RommGameFile) {
        val view = views[id] ?: return
        val key = file.identity()
        if (view.versions.none { it.identity() == key } || view.versions.any { it.lastOpened && it.identity() == key }) return
        writeDurably(history(id), key.toByteArray())
        views[id] = view.copy(versions = view.versions.map { it.copy(lastOpened = it.identity() == key) })
    }

    private fun read(id: Long): FileChoice = try {
        Json.decodeFromString<FileChoice>(String(Files.readAllBytes(saved(id)), Charsets.UTF_8))
    } catch (_: IOException) {
        FileChoice()
    } catch (_: IllegalArgumentException) {
        FileChoice()
    }

    /** Called on IO. A previous single-game download remains selected when a second version appears. */
    @Synchronized
    fun resolve(rom: RomSummary, failedPacks: Set<Long> = emptySet()): RomBytes? {
        val games = rom.selectableGames()
        if (games.isEmpty()) {
            views.remove(rom.id)
            return rom.bytes()
        }
        val choice = read(rom.id)
        val disabled = choice.disabledIds(rom)
        val last = if (games.size < 2) null else try {
            String(Files.readAllBytes(history(rom.id)), Charsets.UTF_8)
        } catch (_: IOException) { null }
        val previous = readRomSpec(downloads, rom.id)
        val available = rom.verifiedExtras(downloads, games, previous)
        val layouts = RomLayouts(downloads, rom.id, rom)
        val versions = games.map { file ->
            val path = RommClient.romCacheFile(downloads, rom.id, file.fileName, listOf(file.id))
            val verified = RommClient.isVerifiedRom(path, file.fileSizeBytes, file.downloadHash()) ||
                layouts.earlier(path, file.fileSizeBytes, file.downloadHash()) != null
            val row = file.row(false, verified)
            if (games.size == 1) return@map row
            val extras = rom.folderBytes(file).addOns.filterNot { it.category == "dlc" && it.id in disabled }
            val missing = extras.filterNot { it.id in available }
            row.copy(
                extraDownloadBytes = if (missing.any { it.size <= 0 }) null else missing.sumOf { it.size },
                updateCount = extras.count { it.category == "update" },
                lastOpened = row.identity() == last,
                partialBytes = if (verified) 0L else RommClient.resumableBytes(path, file.fileSizeBytes, file.downloadHash()),
            )
        }
        val selected = games.singleOrNull()?.id ?: choice.version ?: run {
            versions.singleOrNull { it.downloaded && previous?.fileIds == listOf(it.id) && previous.fileName == it.fileName }?.id
        }
        val boot = games.find { it.id == selected }
        val all = boot?.let { rom.folderBytes(it) }
        // A failed attempt follows that exact pack for this session, even after closing Y.
        // A fresh verified copy or a replacement file clears the failure.
        val failures = views[rom.id]?.dlc.orEmpty().filter { it.downloadFailed }.associateBy { it.id }
        val dlc = rom.files.filter { it.category == "dlc" }.map { file ->
            val row = file.row(file.id !in disabled, file.id in available)
            val failed = file.id in failedPacks || failures[file.id]?.identity() == row.identity()
            val skipped = !row.selected && choice.skipped[file.id] == row.identity()
            row.copy(downloadFailed = failed && !row.downloaded, skipped = skipped && !row.downloaded)
        }
        views[rom.id] = RommGameFiles(
            versions = if (games.size > 1) versions.map { it.copy(selected = it.id == selected) } else emptyList(),
            dlc = dlc,
            onlyDlcMissing = versions.any { it.id == selected && it.downloaded } &&
                dlc.any { it.selected && !it.downloaded } &&
                all?.addOns?.all { it.category == "dlc" || it.id in available } == true,
            // Also offer deletion for an obsolete version or the old whole-folder download.
            hasDownload = versions.any { it.downloaded || it.partialBytes > 0 } || previous != null && Files.isRegularFile(
                RommClient.romCacheFile(downloads, rom.id, previous.fileName, previous.fileIds), NOFOLLOW_LINKS,
            ),
        )
        return all?.copy(addOns = all.addOns.filterNot { it.category == "dlc" && it.id in disabled })
    }

    /** Move verified extras next to the requested game, never while changing menu settings.
     * Both versions can start offline with just one copy of a large pack. */
    @Synchronized
    fun prepareExtras(rom: RomSummary, spec: RomBytes) {
        if (view(rom.id) == null) return
        val games = rom.selectableGames()
        val game = games.singleOrNull { it.id == spec.fileIds.singleOrNull() } ?: return
        val boot = RommClient.romCacheFile(downloads, rom.id, spec.fileName, spec.fileIds)
        val available = rom.verifiedExtras(downloads, games)
        for (file in rom.folderBytes(game).addOns) {
            val active = RommClient.besideRom(boot, file.fileName)
            val enabled = file in spec.addOns
            if (enabled == file.verifiedAt(active)) continue
            val from = if (enabled) available[file.id] ?: continue else active
            val to = if (enabled) active else file.disabledPath(boot)
            if (Files.isSymbolicLink(to.parent)) throw IOException("Game folder moved")
            Files.createDirectories(to.parent)
            // Stage the marker first, without any stale bytes it might accidentally validate.
            // If interrupted on either side of the rename the complete file still has its marker.
            Files.deleteIfExists(to)
            Files.deleteIfExists(to.resolveSibling("${to.fileName}.partial"))
            Files.deleteIfExists(to.resolveSibling("${to.fileName}.partial.validator"))
            Files.copy(from.marker(), to.marker(), REPLACE_EXISTING)
            Files.move(from, to, REPLACE_EXISTING)
            Files.deleteIfExists(from.marker())
        }
    }

    @Synchronized
    fun change(
        rom: RomSummary, ids: Set<Long>, enabled: Boolean?, skipMissing: Boolean = false, restoreSkipped: Set<Long> = emptySet(),
    ) {
        val view = views[rom.id] ?: changedFiles()
        val games = rom.selectableGames()
        val old = read(rom.id)
        val rows = (if (enabled == null) view.versions else view.dlc).associateBy { it.id }
        val files = if (enabled == null) games else rom.files.filter { it.category == "dlc" }
        // Check the entire change before writing once, even when turning off dozens of packs.
        if (games.isEmpty() || ids.isEmpty() || enabled == null && ids.size != 1) changedFiles()
        val matched = files.count { file ->
            val row = rows[file.id]
            file.id in ids && row != null && file.fileName == row.fileName && file.fileSizeBytes == row.sizeBytes
        }
        if (matched != ids.size) changedFiles()
        if (skipMissing && (enabled != false || !view.onlyDlcMissing ||
                ids != view.dlc.filter { it.selected && !it.downloaded }.map { it.id }.toSet())) changedFiles()
        val next = if (enabled == null) old.copy(version = ids.single()) else {
            val disabled = old.disabledIds(rom)
            // Only remember a name if it identified one pack when the user made the choice.
            val counts = files.groupingBy { it.fileName }.eachCount()
            val off = files.filter { if (it.id in ids) !enabled else it.id in disabled }
            val skipped = view.dlc.filter { pack ->
                if (pack.id !in ids || pack.selected == enabled) pack.skipped
                else !enabled && !pack.downloaded && (skipMissing || pack.id in restoreSkipped)
            }
            old.copy(
                disabled = off.associate { file -> file.id to file.fileName.takeIf { counts[it] == 1 } },
                skipped = skipped.associate { it.id to it.identity() },
            )
        }
        writeDurably(saved(rom.id), Json.encodeToString(next).toByteArray())
    }

    private fun RomFileSummary.row(selected: Boolean, downloaded: Boolean) =
        RommGameFile(id, fileName, fileSizeBytes, selected, downloaded)
}

internal fun changedFiles(): Nothing = throw PluginException.Unavailable("The files for this game changed. Open the menu again.")

internal fun RomFileSummary.downloadHash() = md5Hash?.takeUnless { RommClient.isArchiveName(fileName) }

/**
 * Only complete, independent games can be alternatives. RomM calls every track of a disc a
 * "game" too. Leave playlists, sheets, whole-disc sets and loose folder dumps to their own readers.
 */
internal fun RomSummary.selectableGames(): List<RomFileSummary> {
    if (hasSimpleSingleFile || files.size < 2) return emptyList()
    val games = files.filter { it.isTopLevel == true && (it.category == "game" || it.category == null) }
    if (games.isEmpty() || games.size == 1 && files.none { it.category == "dlc" }) return emptyList()
    if (files.any { it.id <= 0 || it.fileSizeBytes < 0 || !isPlainFileName(it.fileName) || it.fileName != it.fileName.trim() } ||
        files.distinctBy { it.id }.size != files.size) return emptyList()
    if (files.any { it !in games && (it.category == null || it.category == "game" || it.isTopLevel != false) }) return emptyList()
    if (games.size > 1 && games.any {
            it.category != "game" || it.fileSizeBytes == 0L || DISC_TAG.containsMatchIn(it.fileName) ||
                it.fileName.substringAfterLast('.', "").lowercase() !in STANDALONE_GAMES
        }) return emptyList()
    return games
}

private val STANDALONE_GAMES = setOf(
    "nup", "nsp", "xci", "nsz", "xcz", "wua", "wux", "wud", "wuhb", "wbfs", "rvz", "gcm",
    "3ds", "cci", "zcci", "cia", "nds", "dsi", "gba", "gb", "gbc", "nes", "fds", "sfc", "smc",
    "n64", "v64", "z64", "md", "gen", "sms", "gg", "pce", "a26", "a78", "ngp", "ngc", "ws", "wsc",
    "pbp", "cso", "zar", "zip", "7z",
)

/** Outside the directory granted to the player, but still covered by Delete download. */
private fun AddOn.disabledPath(boot: Path): Path =
    boot.parent.resolveSibling("disabled").resolve(id.toString())

private fun Path.marker(): Path = resolveSibling("$fileName.verified")

private fun AddOn.verifiedAt(path: Path): Boolean =
    Files.isRegularFile(path, NOFOLLOW_LINKS) && !Files.isSymbolicLink(path.parent) &&
        Files.isRegularFile(path.marker(), NOFOLLOW_LINKS) &&
        RommClient.isVerifiedRom(path, size, md5)

/** Only search this ROM's known version folders. Derive each local name independently because
 * the game file in one folder can collide with an add-on's original name. */
internal fun RomSummary.verifiedExtras(
    root: Path, games: List<RomFileSummary> = selectableGames(), previous: RomBytes? = null,
): Map<Long, Path> {
    if (games.isEmpty()) return emptyMap()
    val available = mutableMapOf<Long, Path>()
    val layouts = RomLayouts(root, id, this)
    for (game in games) {
        val boot = RommClient.romCacheFile(root, id, game.fileName, listOf(game.id))
        for (file in folderBytes(game).addOns) {
            if (file.id in available) continue
            val active = RommClient.besideRom(boot, file.fileName)
            if (file.verifiedAt(active)) available[file.id] = active
            else if (file.category == "dlc") {
                val stored = file.disabledPath(boot)
                if (file.verifiedAt(stored)) available[file.id] = stored
            }
            if (file.id !in available) layouts.earlier(active, file.size, file.md5)?.let { available[file.id] = it }
        }
    }
    // A rescan can remove the version we last opened while keeping its packs. Its download
    // record names the exact files, including any collision prefixes reserved in that folder.
    val current = folderBytes(games.first()).addOns
    if (available.size == current.size) return available
    val last = previous ?: readRomSpec(root, id) ?: return available
    val priorId = last.fileIds.singleOrNull() ?: return available
    if (games.any { it.id == priorId }) return available
    val priorBoot = RommClient.romCacheFile(root, id, last.fileName, last.fileIds)
    for (file in current) {
        if (file.id in available) continue
        val prior = last.addOns.singleOrNull { it.id == file.id && it.category == file.category } ?: continue
        val path = RommClient.besideRom(priorBoot, prior.fileName)
        if (path != priorBoot && file.verifiedAt(path)) available[file.id] = path
    }
    return available
}
