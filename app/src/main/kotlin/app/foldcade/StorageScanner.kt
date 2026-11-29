package app.foldcade

import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.LibraryBackend
import app.foldcade.language.LaunchableApp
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
import app.foldcade.plugins.romm.rommStorageDownloads
import app.foldcade.plugins.romm.rommStorageListedKeys
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private typealias StorageReport = suspend (StorageTab, List<StorageTarget>, Boolean) -> Unit

/** Reads only files Foldcade already knows. Each finished measurement replaces its estimate by id. */
internal class StorageScanner(private val app: FoldcadeApp, private val files: StorageFiles) {
    private val shell get() = app.shell
    private val romm get() = app.plugins.library(RommCredentials.PLUGIN_ID)

    suspend fun scan(first: StorageTab, usageGranted: Boolean, report: StorageReport) {
        val launchables = InstalledAppCatalog(app.packageManager, app.packageName).list()
        val (android, games) = withContext(Dispatchers.Main.immediate) {
            launchables.associateWith(shell::storageAndroidGame) to shell.storageGames().map { game ->
                val id = homeGameId(game.backendId, game.remoteKey)
                val tile = shell.tileOf(id)
                LibraryGame(game, id, tile, shell.storagePlatform(game), shell.storageLastPlayed(tile), shell.storageGameLock(tile))
            }
        }
        val androidRows = android.map { (launchable, isGame) -> androidRow(launchable, isGame, usageGranted) }
        val gameApps = androidRows.filter { it.kind == StorageKind.AndroidGame }
        val apps = androidRows.filter { it.kind == StorageKind.App }
        val folderGames = games.filter { it.game.backendId == LocalFolderBackend.ID }
        val knownLocal = (app.plugins.library(LocalFolderBackend.ID) as? LocalFolderBackend)?.mediaScan()?.knownFiles.orEmpty()
        val local = folderGames.filter { it.game.remoteKey in knownLocal }
        val linked = listedRommTiles(games.map { it.game to it.tile }, romm?.rommStorageListedKeys().orEmpty())
        val scans = romm?.rommStorageDownloads().orEmpty()
        val downloads = scans.map { download ->
            val game = games.firstOrNull { it.game.backendId == download.game.backendId && it.game.remoteKey == download.game.remoteKey }
            download to (game ?: withContext(Dispatchers.Main.immediate) {
                val id = homeGameId(download.game.backendId, download.game.remoteKey)
                LibraryGame(download.game, id, shell.tileOf(id), shell.storagePlatform(download.game),
                    shell.storageLastPlayed(id), shell.storageGameLock(id))
            })
        }
        val guesses = downloads.filter { (download, game) ->
            game.game.availability == Availability.Cached || download.game.availability == Availability.Cached
        }.map { (download, game) ->
            StorageTarget(downloadRow(download, game).copy(measuring = true, sizeKnown = download.game.sizeBytes != null))
        }
        val localGuesses = local.map { game ->
            StorageTarget(localRow(game, game.tile in linked).copy(measuring = true, sizeKnown = false))
        }
        report(StorageTab.Games, guesses + localGuesses + gameApps.map(::StorageTarget), false)
        report(StorageTab.Apps, apps.map(::StorageTarget), !usageGranted)

        val serverRoots = app.storageRommRoots()
        val tabs = (listOf(first) + StorageTab.entries).distinct()
        coroutineScope {
            for (tab in tabs) launch {
                when (tab) {
                    StorageTab.Games -> {
                        val rows = (guesses + localGuesses + gameApps.map(::StorageTarget)).associateByTo(LinkedHashMap()) { it.item.id }
                        var measured = 0
                        suspend fun update(id: String, row: StorageTarget?) {
                            if (row == null) rows.remove(id) else rows[id] = row
                            if (++measured % REPORT_EVERY == 0) report(tab, rows.values.toList(), false)
                        }
                        for ((download, game) in downloads) {
                            currentCoroutineContext().ensureActive()
                            update(downloadRow(download, game).id, measureDownload(download, game))
                        }
                        for (game in local) {
                            currentCoroutineContext().ensureActive()
                            update(game.id, measureLocal(game, game.tile in linked))
                        }
                        val active = scans.firstOrNull()?.root
                        for (row in inactiveDownloads(serverRoots.filter { it != active })) update(row.item.id, row)
                        for (item in gameApps) {
                            currentCoroutineContext().ensureActive()
                            update(item.id, StorageTarget(measureApp(item, usageGranted)))
                        }
                        report(tab, rows.values.toList(), true)
                    }
                    StorageTab.Apps -> {
                        val rows = apps.map(::StorageTarget).toMutableList()
                        apps.forEachIndexed { index, item ->
                            currentCoroutineContext().ensureActive()
                            rows[index] = StorageTarget(measureApp(item, usageGranted))
                            if ((index + 1) % REPORT_EVERY == 0) report(tab, rows.toList(), false)
                        }
                        report(tab, rows.toList(), true)
                    }
                    StorageTab.Saves -> StorageSaves(app, files).scan { rows, complete -> report(tab, rows, complete) }
                    StorageTab.Foldcade -> report(tab, cacheRows(serverRoots), true)
                }
            }
        }
    }

    private suspend fun inactiveDownloads(roots: List<Path>): List<StorageTarget> = buildList {
        for (root in roots) for (folder in directories(root.resolve("roms"))) {
            val bytes = files.diskFiles(folder) { !isPartial(it) }.sumOf { it.size }
            if (bytes == 0L) continue
            val volume = files.volume(folder.toFile())
            add(StorageTarget(StorageItem("romm:$folder", StorageKind.RommGame, StorageCopy.rommDownload(folder.fileName.toString()),
                bytes, volume, StorageArt.Mark(StorageKind.RommGame), status = StorageStatus.ServerUnavailable)))
        }
    }

    private data class LibraryGame(
        val game: Game, val id: String, val tile: String, val platform: String, val lastPlayed: Long?, val lock: StorageStatus?,
    )

    private suspend fun androidRow(launchable: LaunchableApp, isGame: Boolean, granted: Boolean): StorageItem {
        val id = androidHomeId(launchable.packageName)
        val played = if (isGame) withContext(Dispatchers.Main.immediate) { shell.storageLastPlayed(id) } else null
        return StorageItem(id, if (isGame) StorageKind.AndroidGame else StorageKind.App, launchable.label, 0,
            StorageVolume.Internal, StorageArt.App(launchable.packageName), lastPlayedMillis = played,
            cost = StorageCost.AppInfo, measuring = granted, sizeKnown = false)
    }

    private fun measureApp(item: StorageItem, granted: Boolean): StorageItem {
        val measured = if (granted) files.appSize((item.art as StorageArt.App).packageName) else null
        val (volume, bytes) = measured ?: return item.copy(measuring = false)
        return item.copy(sizeBytes = bytes, volume = volume, bytesByVolume = mapOf(volume to bytes), measuring = false, sizeKnown = true)
    }

    private fun downloadRow(copy: RommStorageDownload, game: LibraryGame): StorageItem {
        val onRomm = copy.onRomm
        return StorageItem("romm:${copy.root}:${copy.game.remoteKey}", StorageKind.RommGame, game.game.label,
            copy.game.sizeBytes ?: 0L, files.volume(copy.root.toFile()), StorageArt.Game(game.tile),
            system = game.platform.takeIf { it.isNotEmpty() }, includes = copy.includes, lastPlayedMillis = game.lastPlayed,
            status = game.lock ?: if (onRomm) StorageStatus.OnRomm else StorageStatus.OnlyCopy,
            cost = if (onRomm) StorageCost.RommGame else StorageCost.OnlyCopy)
    }

    private suspend fun measureDownload(copy: RommStorageDownload, game: LibraryGame): StorageTarget? {
        val dir = copy.root.resolve("roms").resolve(copy.game.remoteKey)
        val data = files.diskFiles(dir) { !isPartial(it) }
        // A transfer-only folder is tracked in Unfinished downloads.
        if (data.none { it.path.fileName.toString() != "rom.json" && !it.path.fileName.toString().endsWith(".verified") }) return null
        val row = downloadRow(copy, game).measured(mapOf(files.volume(dir.toFile()) to data.sumOf { it.size }))
        return StorageTarget(row) {
            val current = files.diskFiles(dir) { !isPartial(it) }
            if (current.toSet() != data.toSet()) return@StorageTarget StorageRemoval.Refused(StorageCopy.gameChanged)
            val bytes = current.sumOf { it.size } + files.diskFiles(dir, ::isPartial).sumOf { it.size }
            when (val result = app.removeDownloadCopy(copy.game, copy)) {
                DownloadRemoval.Removed -> StorageRemoval.Removed(bytes)
                is DownloadRemoval.Refused -> StorageRemoval.Refused(result.status?.reason ?: StorageCopy.deleteFailed)
            }
        }
    }

    private fun localRow(game: LibraryGame, onRomm: Boolean): StorageItem =
        StorageItem(game.id, StorageKind.LocalGame, game.game.label, 0, files.volume(game.game.remoteKey), StorageArt.Game(game.tile),
            system = game.platform, lastPlayedMillis = game.lastPlayed, status = game.lock ?: if (onRomm) StorageStatus.OnRomm else StorageStatus.OnlyCopy,
            cost = if (onRomm) StorageCost.RommGame else StorageCost.OnlyCopy)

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
                onRomm -> StorageStatus.OnRomm
                else -> StorageStatus.OnlyCopy
            },
        ).measured(documents.groupingBy { it.volume }.fold(0L) { total, doc -> total + (doc.size ?: 0) }, measured)
        return StorageTarget(row) {
            val listed = romm?.rommStorageListedKeys().orEmpty()
            val refusal = withContext(Dispatchers.Main.immediate) {
                val current = shell.storageGames()
                val tile = shell.tileOf(game.id)
                val stillOnRomm = tile in listedRommTiles(current.map { it to shell.tileOf(homeGameId(it.backendId, it.remoteKey)) }, listed)
                shell.storageGameLock(tile)?.reason ?: when {
                    app.launchWork.active || app.launchWork.waitingToLight -> StorageCopy.inUse
                    onRomm != stillOnRomm || current.none { it.backendId == game.game.backendId && it.remoteKey == game.game.remoteKey } -> StorageCopy.gameChanged
                    else -> null
                }
            }
            if (refusal != null) return@StorageTarget StorageRemoval.Refused(refusal)
            app.removeStorageLocal(backend, game.game, checkNotNull(allowed), documents)
        }
    }

    private suspend fun cacheRows(serverRoots: List<Path>): List<StorageTarget> = buildList {
        measuredCache(StorageKind.Art, StorageCost.Browsing, app.storageArtRoots(), app.storageArtWork.busy) { records ->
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
        }?.let(::add)

        val coreInUse = withContext(Dispatchers.Main.immediate) {
            app.launchWork.active || app.launchWork.retroArchCore != null
        }
        measuredCache(StorageKind.Cores, StorageCost.Playing, listOfNotNull(app.storageCoreRoot()), coreInUse || app.retroArchCoreDownload.storageBusy) { records ->
            val launching = withContext(Dispatchers.Main.immediate) { app.launchWork.active || app.launchWork.retroArchCore != null }
            if (launching) StorageRemoval.Refused(StorageCopy.inUse) else app.retroArchCoreDownload.clearStorage { deleteDiskRecords(records) }
        }?.let(::add)

        partials(serverRoots, romm)?.let(::add)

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

    private suspend fun partials(roots: List<Path>, library: LibraryBackend?): StorageTarget? {
        if (library == null) return null
        val folders = roots.flatMap { root ->
            directories(root.resolve("roms")).mapNotNull { dir -> dir.fileName.toString().toLongOrNull()?.let { Triple(root, dir, it) } }
        }
        val active = withContext(Dispatchers.Main.immediate) {
            folders.map { it.third }.filter { shell.storageGameLock(homeGameId(RommCredentials.PLUGIN_ID, it.toString())) != null }.toSet()
        }
        val parts = folders.filter { it.third !in active }.mapNotNull { (root, dir, id) ->
            val pending = files.diskFiles(dir, ::isPartial)
            if (pending.isEmpty()) null else Triple(root, id, pending)
        }
        val records = parts.flatMap { it.third }
        if (records.isEmpty()) return null
        return StorageTarget(cacheItem(StorageKind.Unfinished, StorageCost.Retries, records, false)) {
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
