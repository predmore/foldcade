package app.foldcade

import app.foldcade.language.StorageArt
import app.foldcade.language.StorageCopy
import app.foldcade.language.StorageCost
import app.foldcade.language.StorageItem
import app.foldcade.language.StorageKind
import app.foldcade.language.StorageStatus
import app.foldcade.language.StorageVolume
import android.annotation.SuppressLint
import android.content.SharedPreferences
import app.foldcade.localfolder.LOCAL_REMOVAL_PREFIX
import app.foldcade.localfolder.LocalFolderBackend
import app.foldcade.localfolder.LocalRemovalGroup
import app.foldcade.localfolder.LocalRemovalLeftover
import app.foldcade.localfolder.LocalRemovalName
import app.foldcade.localfolder.localRemovalName

/**
 * The hidden files a local removal left in the game folders (see [app.foldcade.localfolder.LOCAL_REMOVAL_PREFIX]).
 * Only files that a committed removal's record names exactly, by size, time, folder and current name, are leftovers: one
 * Removal leftovers row deletes them. Every other hidden file is a game whose names can only go back, one row
 * per removal and folder. Nothing here acts on its own.
 */
internal class StorageLeftovers(private val app: FoldcadeApp, private val files: StorageFiles) {
    suspend fun rows(): List<StorageTarget> {
        if (app.libraryTrees().isEmpty()) return emptyList()
        app.awaitStorageFolders()
        val backend = app.plugins.library(LocalFolderBackend.ID) as? LocalFolderBackend ?: return emptyList()
        val found = backend.mediaScan()?.removalLeftovers.orEmpty().map { it to files.document(it.entry.documentUri) }
        val (leftovers, hidden) = sortStorageLeftovers(found, files::place, app.localRemovals::entries)
        return listOfNotNull(leftoversRow(leftovers)) + hidden.map { (group, parts) -> hiddenRow(group, parts) }
    }

    private fun leftoversRow(leftovers: List<StorageLeftoverFile>): StorageTarget? {
        val item = storageLeftoversItem(leftovers, files::volume) ?: return null
        return StorageTarget(item, remove = {
            app.withStorageFolders {
                deleteStorageLeftovers(leftovers, { files.document(it.uri) }, files::place, app.localRemovals::entries,
                    files::deleteDocument) { operation, entry -> app.localRemovals.forget(operation, listOf(entry)) }
            }
        })
    }

    private fun hiddenRow(group: LocalRemovalGroup, parts: List<StorageLeftoverFile>): StorageTarget =
        StorageTarget(storageHiddenGameItem("${group.operation}:${group.folder}", group.title, group.folderName, parts, files::volume),
            restore = {
                app.withStorageFolders {
                    val renamed = ArrayList<String>()
                    restoreStorageLeftovers(parts, files::localNameFree, renamed = { file -> file.entry?.let(renamed::add) },
                        restore = files::restoreLocalDocument)
                        // Only files that got their names back leave the record; leftovers of the same removal elsewhere stay.
                        .also { app.localRemovals.forget(group.operation, renamed) }
                }
            })
}

/**
 * The record of committed removals: for each, the size, time, folder and exact holding name of every file it hid.
 * Every write uses commit(): a removal may delete only once its record is on disk.
 */
@SuppressLint("ApplySharedPref")
internal class LocalRemovalRecords(private val prefs: SharedPreferences) {
    fun entries(operation: String): Set<String> = prefs.getStringSet(KEY + operation, null).orEmpty().toSet()

    /** Written with commit(): a removal deletes only once this returns true. A failed write leaves nothing behind. */
    fun write(operation: String, entries: Collection<String>): Boolean {
        val written = try {
            prefs.edit().putStringSet(KEY + operation, entries.toHashSet()).commit()
        } catch (_: Exception) {
            false
        }
        if (!written) remove(operation)
        return written
    }

    /** Files that are gone leave the record; the record goes with its last file. */
    fun forget(operation: String, entries: Collection<String>) {
        if (entries.isEmpty()) return
        val left = entries(operation) - entries.toSet()
        if (left.isEmpty()) remove(operation) else prefs.edit().putStringSet(KEY + operation, left).commit()
    }

    fun remove(operation: String) {
        prefs.edit().remove(KEY + operation).commit()
    }

    companion object {
        const val PREFS_NAME = "local_removals"
        private const val KEY = "removal:"
    }
}

/** One hidden file as it is now: what Storage could read of it, what its current name says, and its recorded entry. */
internal data class StorageLeftoverFile(val document: StorageDocument?, val name: LocalRemovalName, val entry: String? = null)

/**
 * Splits hidden files into leftovers, which a committed removal's record names exactly by size, time, folder
 * and current name, and the rest, by removal and folder. A file whose current name is no longer a holding name is neither.
 */
internal fun sortStorageLeftovers(
    found: List<Pair<LocalRemovalLeftover, StorageDocument?>>,
    place: (StorageDocument) -> String?,
    recorded: (String) -> Set<String>,
): Pair<List<StorageLeftoverFile>, List<Pair<LocalRemovalGroup, List<StorageLeftoverFile>>>> {
    val leftovers = ArrayList<StorageLeftoverFile>()
    val hidden = ArrayList<Pair<LocalRemovalLeftover, StorageLeftoverFile>>()
    for ((leftover, document) in found) {
        val name = localRemovalName(document?.name ?: leftover.entry.displayName) ?: continue
        val entry = document?.let { doc -> place(doc)?.let { storageLeftoverEntry(it, doc.name, doc.size, doc.modified) } }
        val file = StorageLeftoverFile(document, name, entry)
        if (entry != null && entry in recorded(name.operation)) leftovers += file else hidden += leftover to file
    }
    val groups = hidden.groupBy { (leftover, file) -> file.name.operation to leftover.folder }.map { (key, members) ->
        LocalRemovalGroup(key.first, key.second, members.map { (leftover, file) -> leftover to file.name }) to members.map { it.second }
    }
    return leftovers to groups
}

internal const val STORAGE_LEFTOVERS_ID = "leftovers"

internal fun storageLeftoversItem(leftovers: List<StorageLeftoverFile>, volume: (String) -> StorageVolume): StorageItem? {
    val documents = leftovers.mapNotNull { it.document }
    if (documents.isEmpty()) return null
    return StorageItem(STORAGE_LEFTOVERS_ID, StorageKind.Leftovers, StorageKind.Leftovers.label, 0, StorageVolume.Internal,
        StorageArt.Mark(StorageKind.Leftovers), cost = StorageCost.Leftovers,
        status = StorageStatus.ReadOnly.takeIf { documents.any { !it.canDelete } },
    ).measured(volumes(documents, volume), documents.any { it.size != null })
}

internal fun storageHiddenGameItem(
    key: String, title: String, folder: String, parts: List<StorageLeftoverFile>, volume: (String) -> StorageVolume,
): StorageItem {
    val documents = parts.mapNotNull { it.document }
    return StorageItem("$STORAGE_LEFTOVERS_ID:$key", StorageKind.HiddenGame, title, 0, StorageVolume.Internal,
        StorageArt.Mark(StorageKind.HiddenGame), folder = folder.ifBlank { null }, cost = StorageCost.Restore,
        status = when {
            documents.size != parts.size -> StorageStatus.UnknownFiles
            documents.any { !it.canRename } -> StorageStatus.ReadOnly
            else -> null
        },
    ).measured(volumes(documents, volume), documents.any { it.size != null })
}

private fun volumes(documents: List<StorageDocument>, volume: (String) -> StorageVolume): Map<StorageVolume, Long> =
    documents.groupingBy { volume(it.uri) }.fold(0L) { total, doc -> total + (doc.size ?: 0) }

/**
 * Deletes leftovers. Each file is read again first and goes only if it is unchanged since it was measured,
 * still has the exact holding name, size and time the record names in the same folder, and the record still names it.
 * Anything else stays; the player may have renamed it back.
 */
internal fun deleteStorageLeftovers(
    leftovers: List<StorageLeftoverFile>,
    current: (StorageDocument) -> StorageDocument?,
    place: (StorageDocument) -> String?,
    recorded: (String) -> Set<String>,
    delete: (StorageDocument) -> Boolean,
    forget: (operation: String, entry: String) -> Unit,
): StorageRemoval {
    var bytes = 0L
    var failed = false
    for (file in leftovers) {
        val expected = file.document
        val now = expected?.let { storageAttempt { current(it) } }
        if (now == null || now != expected) {
            failed = true
            continue
        }
        val entry = now.takeIf { it.name.startsWith(LOCAL_REMOVAL_PREFIX) }
            ?.let { doc -> storageAttempt { place(doc) }?.let { storageLeftoverEntry(it, doc.name, doc.size, doc.modified) } }
        // A reported delete counts only if the file is gone when read again.
        if (entry == null || entry != file.entry || entry !in recorded(file.name.operation) || storageAttempt { delete(now) } != true ||
            storageAttempt { current(now) } != null) {
            failed = true
            continue
        }
        bytes += now.size ?: 0
        forget(file.name.operation, entry)
    }
    return if (failed) StorageRemoval.Refused(StorageCopy.deleteFailed, bytes) else StorageRemoval.Removed(bytes)
}

internal sealed interface StorageRestore {
    data class Restored(val files: Int) : StorageRestore
    data class Refused(val reason: String) : StorageRestore
}

/** Every name must be free before any file takes its name back, so a clash changes nothing. */
internal fun restoreStorageLeftovers(
    parts: List<StorageLeftoverFile>,
    free: (StorageDocument, String) -> Boolean,
    renamed: (StorageLeftoverFile) -> Unit = {},
    restore: (StorageDocument, String) -> Boolean,
): StorageRestore {
    if (parts.any { it.document == null }) return StorageRestore.Refused(StorageCopy.unknownFiles)
    if (parts.any { storageAttempt { free(it.document!!, it.name.original) } != true }) return StorageRestore.Refused(StorageCopy.nameTaken)
    val failed = parts.count { part ->
        (storageAttempt { restore(part.document!!, part.name.original) } == true).also { if (it) renamed(part) }.not()
    }
    return when {
        failed == 0 -> StorageRestore.Restored(parts.size)
        failed < parts.size -> StorageRestore.Refused(StorageCopy.partlyRestored(parts.size - failed, parts.size))
        else -> StorageRestore.Refused(StorageCopy.renameFailed)
    }
}

/** A file call that throws is a call that failed. */
private inline fun <T> storageAttempt(block: () -> T): T? = try {
    block()
} catch (cancelled: kotlin.coroutines.cancellation.CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}
