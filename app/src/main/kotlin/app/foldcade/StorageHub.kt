package app.foldcade

import android.util.Log
import app.foldcade.language.LaunchableApp
import app.foldcade.language.StorageArt
import app.foldcade.language.StorageCopy
import app.foldcade.language.StorageItem
import app.foldcade.language.StorageKind
import app.foldcade.language.StorageStatus
import app.foldcade.language.StorageTab
import app.foldcade.language.StorageVolume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class StorageTarget(
    val item: StorageItem,
    /** A hidden game's way back: its files take their names again. */
    val restore: (suspend () -> StorageRestore)? = null,
    val remove: suspend () -> StorageRemoval = { StorageRemoval.Refused(item.lockedReason ?: StorageCopy.deleteFailed) },
)

internal sealed interface StorageRemoval {
    data class Removed(val bytes: Long) : StorageRemoval
    /**
     * Nothing, or not everything, went. With [leftFiles], the item itself is gone, as a local game whose removal
     * committed, and that many of its files were left for Removal leftovers.
     */
    data class Refused(val reason: String, val bytes: Long = 0, val leftFiles: Int = 0) : StorageRemoval
}

/** [left] are rows that went but left files behind ([leftFiles] in all); they leave the list, as removed rows do. */
internal data class StorageDeletion(
    val removed: Set<String>, val failures: Map<String, String>, val bytes: Long,
    val left: Map<String, String> = emptyMap(), val leftFiles: Int = 0,
) {
    val message: String get() = listOfNotNull(
        StorageCopy.freed(bytes).takeIf { bytes > 0 || failures.isEmpty() && left.isEmpty() },
        failures.values.firstOrNull()?.let { StorageCopy.failed(failures.size, it) }
            ?: left.values.firstOrNull()?.let { StorageCopy.failedFiles(leftFiles, it) },
    ).joinToString(" · ")
}

/** A refused row stays in the basket. A failing provider does not stop other rows. */
internal suspend fun deleteStorageRows(ids: Set<String>, rows: Map<String, StorageTarget>): StorageDeletion {
    val removed = linkedSetOf<String>()
    val failures = linkedMapOf<String, String>()
    val left = linkedMapOf<String, String>()
    var leftFiles = 0
    var bytes = 0L
    for (id in ids) {
        val target = rows[id]
        val result = if (target?.item?.deletable != true) StorageRemoval.Refused(target?.item?.lockedReason ?: StorageCopy.deleteFailed)
        else try {
            target.remove()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            StorageRemoval.Refused(StorageCopy.deleteFailed)
        }
        when (result) {
            is StorageRemoval.Removed -> { removed += id; bytes += result.bytes }
            is StorageRemoval.Refused -> {
                val name = target?.item?.name
                val reason = if (name == null) result.reason else StorageCopy.itemFailed(name, result.reason)
                if (result.leftFiles > 0) {
                    removed += id
                    left[id] = reason
                    leftFiles += result.leftFiles
                } else failures[id] = reason
                bytes += result.bytes
            }
        }
    }
    return StorageDeletion(removed, failures, bytes, left, leftFiles)
}

/** What a restore says, and whether the row has gone back to the library. */
internal data class StorageRestoration(val restored: Boolean, val message: String)

internal suspend fun restoreStorageRow(target: StorageTarget?): StorageRestoration {
    val name = target?.item?.name.orEmpty()
    val action = target?.restore?.takeIf { target.item.restorable }
    val result = if (action == null) StorageRestore.Refused(target?.item?.lockedReason ?: StorageCopy.renameFailed) else try {
        action()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        StorageRestore.Refused(StorageCopy.renameFailed)
    }
    return when (result) {
        is StorageRestore.Restored -> StorageRestoration(true, StorageCopy.restored(name, result.files))
        is StorageRestore.Refused -> StorageRestoration(false, StorageCopy.restoreFailed(name, result.reason))
    }
}

/** Owns one page's measurements. Closing the page cancels reads, never a confirmed delete. */
internal class StorageHub(private val app: FoldcadeApp) {
    private var scan: Job? = null
    private var space: Job? = null
    private var deletion: Job? = null
    private val targets = mutableMapOf<StorageTab, List<StorageTarget>>()
    private val firstRows = mutableSetOf<StorageTab>()
    private var failed = emptySet<String>()

    fun visible(shown: Boolean) {
        if (shown) {
            perfMark("storage-open tab=${app.shell.model.storage?.tab}")
            refresh()
        } else {
            scan?.cancel()
            targets.clear()
            firstRows.clear()
            failed = emptySet()
        }
    }

    fun refreshCapacity() {
        if (space?.isActive == true || app.shell.model.storage != null) return
        space = app.scope.launch {
            val capacity = StorageFiles(app).capacity()[StorageVolume.Internal] ?: return@launch
            withContext(Dispatchers.Main.immediate) { app.shell.noteStorageCapacity(capacity) }
        }
    }

    fun refresh() {
        val page = app.shell.model.storage ?: return
        if (deletion?.isActive == true || page.deleting) return
        if (scan?.isActive == true && page.measured.isEmpty()) return
        val previous = scan
        previous?.cancel()
        val allTabs = StorageTab.entries.toSet()
        if (page.measured.isNotEmpty()) {
            app.shell.updateStorage { current ->
                current.copy(loading = allTabs, measured = current.measured.mapValues { (_, rows) ->
                    rows.map { it.copy(measuring = true) }
                })
            }
            targets.replaceAll { _, rows -> rows.map { StorageTarget(it.item.copy(measuring = true)) } }
        }
        scan = app.scope.launch {
            previous?.cancelAndJoin()
            try {
                val files = StorageFiles(app)
                val granted = UsageAccess(app).granted()
                coroutineScope {
                    launch {
                        withContext(Dispatchers.Main.immediate) {
                            app.shell.updateStorage { it.copy(usageAccessMissing = !granted) }
                        }
                        val capacity = files.capacity()
                        withContext(Dispatchers.Main.immediate) { app.shell.updateStorage { it.copy(capacity = capacity) } }
                    }
                    StorageScanner(app, files).scan(page.tab, granted, page.settled[StorageTab.Games].orEmpty(), ::report)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w("Foldcade", "Storage measurement failed", failure)
                withContext(Dispatchers.Main.immediate) {
                    app.shell.updateStorage { it.copy(loading = emptySet()) }
                }
            }
        }
    }

    /** A package change can give an already measured app a different Home category. */
    fun refreshAppKinds(apps: List<LaunchableApp>) {
        val page = app.shell.model.storage ?: return
        val rows = (page.measured[StorageTab.Games].orEmpty() + page.measured[StorageTab.Apps].orEmpty())
            .mapNotNull { row -> (row.art as? StorageArt.App)?.let { it.packageName to (row.kind == StorageKind.AndroidGame) } }
        if (rows.isEmpty()) return
        val androidGames = apps.filter(app.shell::storageAndroidGame).mapTo(HashSet()) { it.packageName }
        if (rows.any { (packageName, isGame) -> (packageName in androidGames) != isGame }) refresh()
    }

    private suspend fun report(tab: StorageTab, rows: List<StorageTarget>, complete: Boolean) = withContext(Dispatchers.Main.immediate) {
        val page = app.shell.model.storage ?: return@withContext
        val present = rows.mapTo(HashSet()) { it.item.id }
        // A provider can fail after removing part of a game. Preserve that check until the player clears it.
        val retry = targets[tab].orEmpty().filter { it.item.id in failed && it.item.id in page.checks[tab].orEmpty() && it.item.id !in present }
            .map { StorageTarget(it.item.copy(status = StorageStatus.UnknownFiles, measuring = false, sizeKnown = false, bytesByVolume = emptyMap())) }
        val shown = rows + retry
        val updated = page.measure(tab, shown.map(StorageTarget::item), complete)
        if (updated === page) return@withContext
        targets[tab] = shown
        app.shell.updateStorage { updated }
        val visibleCount = updated.measured[tab].orEmpty().size
        if (visibleCount > 0 && firstRows.add(tab)) perfMark("storage-first tab=$tab rows=$visibleCount")
        if (complete) perfMark("storage-settled tab=$tab rows=$visibleCount")
    }

    fun delete(ids: Set<String>) {
        val page = app.shell.model.storage ?: return
        if (!page.deleting || deletion?.isActive == true || ids.isEmpty()) return
        val previous = scan
        val rows = targets[page.tab].orEmpty().associateBy { it.item.id }
        deletion = app.scope.launch {
            previous?.cancelAndJoin()
            withContext(NonCancellable) {
                val result = deleteStorageRows(ids, rows)
                if (ids.any { rows[it]?.item?.kind == StorageKind.LocalGame || rows[it]?.item?.kind == StorageKind.Leftovers }) {
                    // A rescan that fails must not leave the page deleting, deaf to every key.
                    runCatching { app.refreshStorageFolders() }
                }
                withContext(Dispatchers.Main.immediate) {
                    failed = failed - result.removed + result.failures.keys
                    val remaining = targets[page.tab].orEmpty().filterNot { it.item.id in result.removed }
                    targets[page.tab] = remaining
                    app.shell.updateStorage {
                        val measured = it.measure(page.tab, remaining.map(StorageTarget::item))
                        measured.check(measured.checked + result.failures.keys).copy(deleting = false, message = result.message)
                    }
                    deletion = null
                    refresh()
                }
            }
        }
    }

    /** Puts a hidden game's names back, then reads the folders again so it returns to the library. */
    fun restore(id: String) {
        val page = app.shell.model.storage ?: return
        if (!page.deleting || deletion?.isActive == true) return
        val previous = scan
        val target = targets[page.tab].orEmpty().firstOrNull { it.item.id == id }
        deletion = app.scope.launch {
            previous?.cancelAndJoin()
            withContext(NonCancellable) {
                val result = restoreStorageRow(target)
                // Even a partial restore can bring files back, and a rescan that fails must not leave the page waiting.
                runCatching { app.refreshStorageFolders() }
                withContext(Dispatchers.Main.immediate) {
                    val remaining = targets[page.tab].orEmpty().filterNot { result.restored && it.item.id == id }
                    targets[page.tab] = remaining
                    app.shell.updateStorage {
                        it.measure(page.tab, remaining.map(StorageTarget::item)).copy(deleting = false, message = result.message)
                    }
                    deletion = null
                    refresh()
                }
            }
        }
    }
}

internal sealed interface DownloadRemoval {
    data object Removed : DownloadRemoval
    data class Refused(val status: StorageStatus? = null) : DownloadRemoval
}
