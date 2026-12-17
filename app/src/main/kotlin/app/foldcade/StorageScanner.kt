package app.foldcade

import android.util.Log
import app.foldcade.api.plugin.Game
import app.foldcade.language.StorageArt
import app.foldcade.language.StorageCopy
import app.foldcade.language.StorageCost
import app.foldcade.language.StorageItem
import app.foldcade.language.StorageKind
import app.foldcade.language.StorageStatus
import app.foldcade.language.StorageTab
import app.foldcade.language.StorageVolume
import app.foldcade.language.androidHomeId
import app.foldcade.language.homeGameId
import app.foldcade.localfolder.LocalFolderBackend
import app.foldcade.plugins.romm.RommStorageDownload
import app.foldcade.plugins.romm.clearRommInterruptedDownload
import app.foldcade.plugins.romm.rommDownloadFiles
import app.foldcade.plugins.romm.rommStorageConfirmedKeys
import app.foldcade.plugins.romm.rommStorageDownloads
import app.foldcade.plugins.romm.rommStorageEstimate
import app.foldcade.plugins.romm.rommStorageListedKeys
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private typealias StorageReport = suspend (StorageTab, List<StorageTarget>, Boolean) -> Unit
private typealias StorageBatch = suspend (List<StorageTarget>, Boolean) -> Unit

/** Reads only files Foldcade already knows. Each finished measurement replaces its estimate by id. */
internal class StorageScanner(private val app: FoldcadeApp, private val files: StorageFiles) {
    private val shell get() = app.shell
    private val romm get() = app.plugins.library(RommCredentials.PLUGIN_ID)

    suspend fun scan(first: StorageTab, usageGranted: Boolean, knownGames: List<StorageItem>, report: StorageReport) = supervisorScope {
        val roots = async { app.storageRommRoots() }
        val android = async { androidRows(usageGranted) }
        scanStorageTabs(first, app::awaitPlugins,
            games = {
                scanStorageGames(
                    localGames = ::scanLocalGames,
                    otherGames = { publish ->
                        scanOtherGames(roots.await(), knownGames, { android.await().filter { it.kind == StorageKind.AndroidGame } },
                            usageGranted, publish)
                    },
                    report = { rows, complete -> report(StorageTab.Games, rows, complete) },
                )
            },
            apps = { scanApps(android.await().filter { it.kind == StorageKind.App }, usageGranted, report) },
            saves = { StorageSaves(app, files).scan { rows, complete -> report(StorageTab.Saves, rows, complete) } },
            foldcade = { scanCaches(roots.await(), report) },
            failed = { tab, error ->
                Log.w("Foldcade", "Storage measurement failed for $tab", error)
                withContext(Dispatchers.Main.immediate) { shell.updateStorage { it.copy(loading = it.loading - tab) } }
            },
        )
    }

    private fun libraryGame(game: Game): LibraryGame {
        val id = homeGameId(game.backendId, game.remoteKey)
        val tile = shell.tileOf(id)
        return LibraryGame(game, id, tile, shell.storagePlatform(game), shell.storageLastPlayed(tile), shell.storageGameLock(tile))
    }

    private suspend fun androidRows(granted: Boolean): List<StorageItem> {
        val (launchables, players) = app.scanInstalledApps()
        return withContext(Dispatchers.Main.immediate) {
            launchables.map { launchable ->
                val id = androidHomeId(launchable.packageName)
                val isGame = shell.storageAndroidGame(launchable, players)
                StorageItem(id, if (isGame) StorageKind.AndroidGame else StorageKind.App, launchable.label, 0,
                    StorageVolume.Internal, StorageArt.App(launchable.packageName), lastPlayedMillis = shell.storageLastPlayed(id),
                    cost = StorageCost.AppInfo, measuring = granted, sizeKnown = false)
            }
        }
    }

    private suspend fun scanApps(apps: List<StorageItem>, granted: Boolean, report: StorageReport) {
        val rows = apps.map(::StorageTarget).toMutableList()
        report(StorageTab.Apps, rows.toList(), !granted)
        if (!granted) return
        apps.forEachIndexed { index, item ->
            currentCoroutineContext().ensureActive()
            rows[index] = StorageTarget(measureApp(item, granted))
            if ((index + 1) % REPORT_EVERY == 0) report(StorageTab.Apps, rows.toList(), false)
        }
        report(StorageTab.Apps, rows, true)
    }

    private suspend fun scanOtherGames(
        roots: List<Path>, knownGames: List<StorageItem>, android: suspend () -> List<StorageItem>, granted: Boolean,
        report: StorageBatch,
    ) {
        val rows = provisionalDownloads(roots, knownGames.associateBy { it.id }) { report(it, false) }
            .associateByTo(LinkedHashMap()) { it.item.id }
        if (rows.isNotEmpty()) report(rows.values.toList(), false)
        val gameApps = android()

        var measured = 0
        suspend fun update(id: String, row: StorageTarget?) {
            if (row == null) rows.remove(id) else rows[id] = row
            if (++measured % REPORT_EVERY == 0) report(rows.values.toList(), false)
        }
        for (item in gameApps) {
            currentCoroutineContext().ensureActive()
            update(item.id, StorageTarget(measureApp(item, granted)))
        }
        // Publish even a short batch of Android games before waiting on the RomM catalog.
        if (measured % REPORT_EVERY != 0) report(rows.values.toList(), false)

        // The disk estimates carry no deletion proof. Settle RomM with its own catalog,
        // without making either the first rows or finished downloads wait for save preparation.
        app.awaitStorageRomm()
        perfMark("storage-romm-ready")
        val scans = romm?.rommStorageDownloads().orEmpty()
        val downloads = withContext(Dispatchers.Main.immediate) {
            scans.map { it to libraryGame(it.game) }
        }
        val resolved = HashSet<String>()
        for ((download, game) in downloads) {
            currentCoroutineContext().ensureActive()
            val id = downloadId(download.root, download.game.remoteKey)
            resolved += id
            update(id, measureDownload(download, game))
        }
        val active = scans.firstOrNull()?.root
        for (row in inactiveDownloads(app.storageRommRoots().filter { it != active })) {
            resolved += row.item.id
            update(row.item.id, row)
        }
        rows.entries.removeAll { (id, target) -> target.item.kind == StorageKind.RommGame && id !in resolved }
        report(rows.values.toList(), true)
    }

    private suspend fun scanLocalGames(): List<StorageTarget> {
        app.awaitStorageFolders()
        perfMark("storage-local-folders-ready")
        val knownLocal = (app.plugins.library(LocalFolderBackend.ID) as? LocalFolderBackend)?.mediaScan()?.knownFiles.orEmpty()
        if (knownLocal.isEmpty()) return emptyList()
        // The linked-copy cost needs RomM's listed catalog, and the actual folder walk provides
        // the local file sets. Neither depends on save preparation or measuring downloaded games.
        val listed = if (app.store.rommOrigin() == null) emptySet() else {
            app.awaitStorageRommCatalog()
            perfMark("storage-romm-catalog-ready")
            romm?.rommStorageListedKeys().orEmpty()
        }
        val (local, linked) = withContext(Dispatchers.Main.immediate) {
            val games = shell.storageGames()
            val local = games.filter { it.backendId == LocalFolderBackend.ID && it.remoteKey in knownLocal }.map(::libraryGame)
            local to listedRommTiles(games.map { it to shell.tileOf(homeGameId(it.backendId, it.remoteKey)) }, listed)
        }
        perfMark("storage-local-measure-start")
        val rows = local.mapNotNull { game ->
            currentCoroutineContext().ensureActive()
            measureLocal(game, game.tile in linked)
        }
        perfMark("storage-local-measured rows=${rows.size}")
        return rows
    }

    private suspend fun provisionalDownloads(
        roots: List<Path>, known: Map<String, StorageItem>, report: suspend (List<StorageTarget>) -> Unit,
    ): List<StorageTarget> = buildList {
        for (root in roots) for (folder in directories(root.resolve("roms"))) {
            currentCoroutineContext().ensureActive()
            val id = folder.fileName.toString()
            val romId = id.toLongOrNull() ?: continue
            if (!hasDownloadFiles(folder)) continue
            val previous = known[downloadId(root, id)]
            val knownSize = previous?.takeIf { it.sizeKnown }?.sizeBytes
            val sidecar = if (knownSize == null) rommStorageEstimate(root, romId) else null
            add(StorageTarget(provisionalRommRow(root, id, previous?.name ?: sidecar?.label,
                knownSize ?: sidecar?.sizeBytes, files.volume(root.toFile()),
                (previous?.art as? StorageArt.Game)?.id, previous?.system, previous?.lastPlayedMillis)))
            if (size % REPORT_EVERY == 0) report(toList())
        }
    }

    private suspend fun inactiveDownloads(roots: List<Path>): List<StorageTarget> = buildList {
        for (root in roots) for (folder in directories(root.resolve("roms"))) {
            if (!hasDownloadFiles(folder)) continue
            val owned = rommFiles(folder)
            val bytes = files.diskFiles(folder) { it in owned && !isPartial(it) }.sumOf { it.size }
            if (bytes == 0L) continue
            val volume = files.volume(folder.toFile())
            add(StorageTarget(StorageItem(downloadId(root, folder.fileName.toString()), StorageKind.RommGame, StorageCopy.rommDownload(folder.fileName.toString()),
                bytes, volume, StorageArt.Mark(StorageKind.RommGame), status = StorageStatus.ServerUnavailable)))
        }
    }

    private data class LibraryGame(
        val game: Game, val id: String, val tile: String, val platform: String, val lastPlayed: Long?, val lock: StorageStatus?,
    )

    private fun measureApp(item: StorageItem, granted: Boolean): StorageItem {
        val measured = if (granted) files.appSize((item.art as StorageArt.App).packageName) else null
        val (volume, bytes) = measured ?: return item.copy(measuring = false)
        return item.copy(sizeBytes = bytes, volume = volume, bytesByVolume = mapOf(volume to bytes), measuring = false, sizeKnown = true)
    }

    private fun downloadRow(copy: RommStorageDownload, game: LibraryGame, keepsOtherFiles: Boolean): StorageItem {
        val onRomm = copy.onRomm
        return StorageItem(downloadId(copy.root, copy.game.remoteKey), StorageKind.RommGame, game.game.label,
            copy.game.sizeBytes ?: 0L, files.volume(copy.root.toFile()), StorageArt.Game(game.tile),
            system = game.platform.takeIf { it.isNotEmpty() }, includes = copy.includes, lastPlayedMillis = game.lastPlayed,
            status = game.lock ?: if (onRomm) StorageStatus.OnRomm else StorageStatus.OnlyCopy,
            cost = if (onRomm) StorageCost.RommGame else StorageCost.OnlyCopy, keepsOtherFiles = keepsOtherFiles)
    }

    private suspend fun downloadFiles(dir: Path): StorageDownloadFiles = storageDownloadFiles(dir) { files.diskFiles(it) }

    private suspend fun measureDownload(copy: RommStorageDownload, game: LibraryGame): StorageTarget? {
        val dir = copy.root.resolve("roms").resolve(copy.game.remoteKey)
        val measured = downloadFiles(dir)
        val data = measured.data
        // A transfer-only folder is tracked in Unfinished downloads, and one holding only other apps' files isn't RomM's to list.
        if (data.none { it.path.fileName.toString() != "rom.json" && !it.path.fileName.toString().endsWith(".verified") }) return null
        val row = downloadRow(copy, game, measured.others).measured(mapOf(files.volume(dir.toFile()) to data.sumOf { it.size }))
        return StorageTarget(row) {
            // The plugin deletes only RomM's files, named again under its lock, so what was measured is what goes.
            val current = downloadFiles(dir)
            if (current.data.toSet() != data.toSet()) return@StorageTarget StorageRemoval.Refused(StorageCopy.gameChanged)
            val bytes = current.data.sumOf { it.size } + current.partials.sumOf { it.size }
            when (val result = app.removeDownloadCopy(copy.game, copy)) {
                DownloadRemoval.Removed -> StorageRemoval.Removed(bytes)
                is DownloadRemoval.Refused -> StorageRemoval.Refused(result.status?.reason ?: StorageCopy.deleteFailed)
            }
        }
    }

    private fun localRow(game: LibraryGame, onRomm: Boolean): StorageItem =
        StorageItem(game.id, StorageKind.LocalGame, game.game.label, 0, files.volume(game.game.remoteKey), StorageArt.Game(game.tile),
            system = game.platform, lastPlayedMillis = game.lastPlayed, status = game.lock ?: if (onRomm) StorageStatus.OnRomm else StorageStatus.OnlyCopy,
            cost = if (onRomm) StorageCost.OwnCopy else StorageCost.OnlyCopy)

    private fun documents(keys: List<String>): List<StorageDocument> = keys.mapNotNull { files.document(it) }

    private suspend fun measureLocal(game: LibraryGame, onRomm: Boolean): StorageTarget? {
        val backend = app.plugins.library(game.game.backendId) as? LocalFolderBackend ?: return null
        val scan = backend.mediaScan() ?: return null
        val keys = scan.knownFiles[game.game.remoteKey] ?: return null
        val documents = documents(keys)
        val measured = documents.any { it.size != null }
        val allowed = scan.removalFiles[game.game.remoteKey]
        val row = localRow(game, onRomm).copy(
            folder = backend.folderName(game.game.remoteKey).ifBlank { null },
            status = game.lock ?: when {
                allowed == null || documents.size != keys.size -> StorageStatus.UnknownFiles
                documents.any { !it.canDelete } -> StorageStatus.ReadOnly
                keys.size > 1 && documents.any { !files.canStage(it) } -> StorageStatus.UnsafeRemoval
                onRomm -> StorageStatus.OnRomm
                else -> StorageStatus.OnlyCopy
            },
        ).measured(documents.groupingBy { it.volume }.fold(0L) { total, doc -> total + (doc.size ?: 0) }, measured)
        return StorageTarget(row) {
            val listed = if (onRomm) {
                val linked = withContext(Dispatchers.Main.immediate) {
                    val tile = shell.tileOf(game.id)
                    shell.storageGames().filter {
                        it.backendId == RommCredentials.PLUGIN_ID && shell.tileOf(homeGameId(it.backendId, it.remoteKey)) == tile
                    }.mapTo(HashSet(), Game::remoteKey)
                }
                romm?.rommStorageConfirmedKeys(linked)
            } else romm?.rommStorageListedKeys().orEmpty()
            val refusal = withContext(Dispatchers.Main.immediate) {
                val current = shell.storageGames()
                val tile = shell.tileOf(game.id)
                val stillOnRomm = listed?.let {
                    tile in listedRommTiles(current.map { it to shell.tileOf(homeGameId(it.backendId, it.remoteKey)) }, it)
                }
                shell.storageGameLock(tile)?.reason ?: when {
                    app.launchWork.active || app.launchWork.waitingToLight -> StorageCopy.inUse
                    current.none { it.backendId == game.game.backendId && it.remoteKey == game.game.remoteKey } -> StorageCopy.gameChanged
                    else -> storageLocalCopyRefusal(onRomm, stillOnRomm)
                }
            }
            if (refusal != null) return@StorageTarget StorageRemoval.Refused(refusal)
            app.removeStorageLocal(backend, game.game, checkNotNull(allowed), documents)
        }
    }

    private suspend fun scanCaches(serverRoots: List<Path>, report: StorageReport) {
        val rows = mutableListOf<StorageTarget>()
        suspend fun add(row: StorageTarget?) {
            if (row == null) return
            rows += row
            report(StorageTab.Foldcade, rows.toList(), false)
        }
        add(measuredCache(StorageKind.Art, StorageCost.Browsing, app.storageArtRoots(), app.storageArtWork.busy) { records ->
            val result = app.storageArtWork.remove { deleteDiskRecords(records) }
            val freed = when (result) {
                is StorageRemoval.Removed -> result.bytes
                is StorageRemoval.Refused -> result.bytes
            }
            if (freed > 0) {
                val hosts = records.mapNotNull { file ->
                    file.path.parent.takeIf { it.parent.endsWith("moonlight/art") }?.fileName?.toString()
                }.distinct()
                withContext(Dispatchers.Main.immediate) { hosts.forEach(app::refreshMoonlightArt) }
            }
            result
        })

        val coreInUse = withContext(Dispatchers.Main.immediate) {
            app.launchWork.active || app.launchWork.retroArchCore != null
        }
        add(measuredCache(StorageKind.Cores, StorageCost.Playing, listOfNotNull(app.storageCoreRoot()), coreInUse || app.retroArchCoreDownload.storageBusy) { records ->
            val launching = withContext(Dispatchers.Main.immediate) { app.launchWork.active || app.launchWork.retroArchCore != null }
            if (launching) StorageRemoval.Refused(StorageCopy.inUse) else app.retroArchCoreDownload.clearStorage { deleteDiskRecords(records) }
        })

        val updates = app.apkPluginCatalogs.values.mapNotNull { catalog ->
            catalog.storageFile.takeIf { it.isFile }?.let { file ->
                val record = files.diskFiles(file.toPath()).singleOrNull() ?: return@let null
                catalog to record
            }
        }
        if (updates.isNotEmpty()) {
            val busy = withContext(Dispatchers.Main.immediate) { updates.any { it.first.storageBusy } }
            add(StorageTarget(cacheItem(StorageKind.Updates, StorageCost.Updates, updates.map { it.second }, busy)) {
                var freed = 0L
                var failed = false
                for ((catalog, record) in updates) {
                    if (catalog.clearStorage(record)) freed += record.size else failed = true
                }
                if (failed) StorageRemoval.Refused(StorageCopy.inUse, freed) else StorageRemoval.Removed(freed)
            })
        }
        add(partials(serverRoots))
        // Local folders can take a while to read; the rows above don't wait for them.
        StorageLeftovers(app, files).rows().forEach { add(it) }
        report(StorageTab.Foldcade, rows, true)
    }

    private suspend fun measuredCache(
        kind: StorageKind, cost: StorageCost, roots: List<Path>, busy: Boolean,
        delete: suspend (List<StorageDiskFile>) -> StorageRemoval,
    ): StorageTarget? {
        val records = roots.flatMap { files.diskFiles(it) }.distinctBy { it.path }
        if (records.isEmpty()) return null
        return StorageTarget(cacheItem(kind, cost, records, busy)) { delete(records) }
    }

    private fun cacheItem(kind: StorageKind, cost: StorageCost, records: List<StorageDiskFile>, busy: Boolean): StorageItem =
        StorageItem("cache:${kind.name}", kind, kind.label, 0, StorageVolume.Internal, StorageArt.Mark(kind), cost = cost,
            status = StorageStatus.InUse.takeIf { busy }).measured(records.groupingBy { files.volume(it.path.toFile()) }.fold(0L) { total, file -> total + file.size })

    private suspend fun partials(roots: List<Path>): StorageTarget? {
        val folders = roots.flatMap { root ->
            directories(root.resolve("roms")).mapNotNull { dir -> dir.fileName.toString().toLongOrNull()?.let { Triple(root, dir, it) } }
        }
        val active = withContext(Dispatchers.Main.immediate) {
            folders.map { it.third }.filter { shell.storageGameLock(homeGameId(RommCredentials.PLUGIN_ID, it.toString())) != null }.toSet()
        }
        val parts = folders.filter { it.third !in active }.mapNotNull { (root, dir, id) ->
            val owned = rommFiles(dir)
            val pending = files.diskFiles(dir) { it in owned && isPartial(it) }
            if (pending.isEmpty()) null else Triple(root, id, pending)
        }
        val records = parts.flatMap { it.third }
        if (records.isEmpty()) return null
        return StorageTarget(cacheItem(StorageKind.Unfinished, StorageCost.Retries, records, false)) {
            // Wait out the startup cache move before touching measured partials. The plugin's
            // download lock and the file identities are still checked immediately before unlinking.
            app.awaitStorageRomm()
            val library = romm ?: return@StorageTarget StorageRemoval.Refused(StorageCopy.inUse)
            var freed = 0L
            var failed = false
            for ((root, id, pending) in parts) {
                val busy = withContext(Dispatchers.Main.immediate) {
                    app.launchWork.active || shell.storageGameLock(homeGameId(RommCredentials.PLUGIN_ID, id.toString())) != null
                }
                if (busy) { failed = true; continue }
                val removed = library.clearRommInterruptedDownload(root, id) { dir ->
                    val real = storageRead { dir.toRealPath() } ?: return@clearRommInterruptedDownload 0
                    val files = pending.filter { it.path.startsWith(real) }
                    when (val result = deleteDiskRecords(files)) {
                        is StorageRemoval.Removed -> result.bytes
                        is StorageRemoval.Refused -> { failed = true; result.bytes }
                    }
                }
                if (removed == null) failed = true else freed += removed
            }
            if (failed) StorageRemoval.Refused(StorageCopy.inUse, freed) else StorageRemoval.Removed(freed)
        }
    }
}

/** Null membership means the cached RomM copy could not be checked against a live listing. */
internal fun storageLocalCopyRefusal(onRomm: Boolean, stillOnRomm: Boolean?): String? = when {
    onRomm && stillOnRomm == null -> StorageStatus.ServerUnavailable.reason
    onRomm != stillOnRomm -> StorageCopy.gameChanged
    else -> null
}

/** Saves waits for startup save preparation. The other tabs have their own data sources. */
internal suspend fun scanStorageTabs(
    first: StorageTab,
    awaitPlugins: suspend () -> Unit,
    games: suspend () -> Unit,
    apps: suspend () -> Unit,
    saves: suspend () -> Unit,
    foldcade: suspend () -> Unit,
    failed: suspend (StorageTab, Exception) -> Unit,
) = coroutineScope {
    for (tab in (listOf(first) + StorageTab.entries).distinct()) launch {
        try {
            when (tab) {
                StorageTab.Games -> games()
                StorageTab.Apps -> apps()
                StorageTab.Saves -> { awaitPlugins(); saves() }
                StorageTab.Foldcade -> foldcade()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            failed(tab, failure)
        }
    }
}

/** Local sizes arrive together, without waiting for the other Games rows to settle. */
internal suspend fun scanStorageGames(
    localGames: suspend () -> List<StorageTarget>,
    otherGames: suspend (StorageBatch) -> Unit,
    report: StorageBatch,
) = coroutineScope {
    val publish = Mutex()
    var local = emptyList<StorageTarget>()
    var other = emptyList<StorageTarget>()
    var localDone = false
    var otherDone = false
    launch {
        val measured = localGames()
        publish.withLock {
            local = measured
            localDone = true
            if (local.isNotEmpty() || otherDone) report(other + local, otherDone)
            if (local.isNotEmpty()) perfMark("storage-local-published rows=${local.size}")
        }
    }
    otherGames { rows, done ->
        publish.withLock {
            other = rows
            otherDone = done
            report(other + local, localDone && otherDone)
        }
    }
}

/** Use the same id when the catalog and measured bytes replace a disk estimate. */
private fun downloadId(root: Path, id: String): String = "romm:$root:$id"

internal fun provisionalRommRow(
    root: Path, id: String, name: String?, size: Long?, volume: StorageVolume,
    tile: String? = null, platform: String? = null, lastPlayed: Long? = null,
): StorageItem = StorageItem(
    downloadId(root, id), StorageKind.RommGame, name ?: StorageCopy.rommDownload(id), size ?: 0L, volume,
    tile?.let { StorageArt.Game(it) } ?: StorageArt.Mark(StorageKind.RommGame), system = platform?.takeIf { it.isNotEmpty() },
    lastPlayedMillis = lastPlayed, measuring = true, sizeKnown = size != null,
)

/**
 * Ignore transfer-only folders and their sidecars before taking the more expensive tree measurement, and
 * folders that hold only what other apps made, such as a battery save or a build.
 */
internal fun hasDownloadFiles(folder: Path): Boolean = rommFiles(folder).any { file ->
    val name = file.fileName.toString()
    name != "rom.json" && !name.endsWith(".verified") && !isPartial(file)
}

/**
 * What deleting the download in a folder takes: RomM's own files, [data], and the transfers among them, [partials].
 * Everything else there stays; [others] says whether any of it is another app's.
 */
internal class StorageDownloadFiles(val data: List<StorageDiskFile>, val partials: List<StorageDiskFile>, val others: Boolean)

internal suspend fun storageDownloadFiles(dir: Path, walk: suspend (Path) -> List<StorageDiskFile>): StorageDownloadFiles {
    val owned = rommFiles(dir)
    val (romm, others) = walk(dir).partition { it.path in owned }
    val (partials, data) = romm.partition { isPartial(it.path) }
    return StorageDownloadFiles(data, partials, others.any { isOtherAppFile(it.path) })
}

/** RomM's own files in a download folder, named as a walk of the real folder names them. */
private fun rommFiles(folder: Path): Set<Path> = storageRead { rommDownloadFiles(folder.toRealPath()) }.orEmpty()

/**
 * A file another app made in a download's folder that the row should say stays. A battery save is the
 * game's save, which Saves covers, and Android's `.nomedia` marker says nothing a player needs to know.
 */
private fun isOtherAppFile(file: Path): Boolean {
    val name = file.fileName.toString()
    return !name.endsWith(".sav", true) && !name.endsWith(".srm", true) && name != ".nomedia"
}

/** SameGames supplies the tile identity. Only a completed catalog listing proves the server copy. */
internal fun listedRommTiles(games: List<Pair<Game, String>>, listed: Set<String>): Set<String> =
    games.mapNotNullTo(HashSet()) { (game, tile) ->
        tile.takeIf { game.backendId == RommCredentials.PLUGIN_ID && game.remoteKey in listed }
    }

internal fun StorageItem.measured(bytes: Map<StorageVolume, Long>, known: Boolean = true): StorageItem =
    copy(sizeBytes = bytes.values.sum(), bytesByVolume = bytes, volume = bytes.keys.singleOrNull() ?: volume, sizeKnown = known, measuring = false)

internal fun directories(root: Path): List<Path> =
    if (!Files.isDirectory(root, NOFOLLOW_LINKS)) emptyList()
    else Files.list(root).use { paths -> paths.iterator().asSequence().filter { Files.isDirectory(it, NOFOLLOW_LINKS) }.sorted().toList() }

private fun isPartial(path: Path): Boolean {
    val name = path.fileName.toString()
    return name.endsWith(".partial") || name.endsWith(".partial.validator")
}

internal fun deleteDiskRecords(records: List<StorageDiskFile>): StorageRemoval {
    if (records.any { StorageDiskFile.read(it.path) != it }) return StorageRemoval.Refused(StorageCopy.inUse)
    var bytes = 0L
    for (record in records) {
        if (storageRead { record.delete() } != true) return StorageRemoval.Refused(StorageCopy.deleteFailed, bytes)
        bytes += record.size
    }
    return StorageRemoval.Removed(bytes)
}

private const val REPORT_EVERY = 8
