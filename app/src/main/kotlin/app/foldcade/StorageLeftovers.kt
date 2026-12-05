package app.foldcade

import app.foldcade.language.StorageArt
import app.foldcade.language.StorageCopy
import app.foldcade.language.StorageCost
import app.foldcade.language.StorageItem
import app.foldcade.language.StorageKind
import app.foldcade.language.StorageStatus
import app.foldcade.language.StorageVolume
import app.foldcade.localfolder.LocalFolderBackend
import app.foldcade.localfolder.LocalRemovalGroup
import app.foldcade.localfolder.LocalRemovalName
import app.foldcade.localfolder.localRemovalGroups

/**
 * The hidden files a local removal left in the game folders (see [app.foldcade.localfolder.LOCAL_REMOVAL_PREFIX]).
 * A removal that committed left files nothing uses: one Removal leftovers row deletes them. A removal that never
 * committed hid a game: its own row puts the names back and never deletes. Nothing here acts on its own.
 */
internal class StorageLeftovers(private val app: FoldcadeApp, private val files: StorageFiles) {
    suspend fun rows(): List<StorageTarget> {
        if (app.libraryTrees().isEmpty()) return emptyList()
        app.awaitStorageFolders()
        val backend = app.plugins.library(LocalFolderBackend.ID) as? LocalFolderBackend ?: return emptyList()
        val groups = localRemovalGroups(backend.mediaScan()?.removalLeftovers.orEmpty())
        val measured = groups.map { group ->
            group to group.files.map { (leftover, name) -> StorageLeftoverFile(files.document(leftover.entry.documentUri), name) }
        }
        val (done, hidden) = measured.partition { it.first.committed }
        return listOfNotNull(leftoversRow(done.map { it.second })) + hidden.map { (group, parts) -> hiddenRow(group, parts) }
    }

    private fun leftoversRow(groups: List<List<StorageLeftoverFile>>): StorageTarget? {
        val item = storageLeftoversItem(groups, files::volume) ?: return null
        return StorageTarget(item, remove = {
            app.withStorageFolders {
                deleteStorageLeftovers(groups, unchanged = { files.document(it.uri) == it }) { files.deleteDocument(it) }
            }
        })
    }

    private fun hiddenRow(group: LocalRemovalGroup, parts: List<StorageLeftoverFile>): StorageTarget =
        StorageTarget(storageHiddenGameItem(group.operation, group.title, group.folderName, parts, files::volume), restore = {
            app.withStorageFolders { restoreStorageLeftovers(parts, files::localNameFree, files::restoreLocalDocument) }
        })
}

/** One hidden file: what Storage could read of it, if anything, and what its name says. */
internal data class StorageLeftoverFile(val document: StorageDocument?, val name: LocalRemovalName)

internal const val STORAGE_LEFTOVERS_ID = "leftovers"

internal fun storageLeftoversItem(groups: List<List<StorageLeftoverFile>>, volume: (String) -> StorageVolume): StorageItem? {
    val documents = groups.flatten().mapNotNull { it.document }
    if (documents.isEmpty()) return null
    return StorageItem(STORAGE_LEFTOVERS_ID, StorageKind.Leftovers, StorageKind.Leftovers.label, 0, StorageVolume.Internal,
        StorageArt.Mark(StorageKind.Leftovers), cost = StorageCost.Leftovers,
        status = StorageStatus.ReadOnly.takeIf { documents.any { !it.canDelete } },
    ).measured(volumes(documents, volume), documents.any { it.size != null })
}

internal fun storageHiddenGameItem(
    operation: String, title: String, folder: String, parts: List<StorageLeftoverFile>, volume: (String) -> StorageVolume,
): StorageItem {
    val documents = parts.mapNotNull { it.document }
    return StorageItem("$STORAGE_LEFTOVERS_ID:$operation", StorageKind.HiddenGame, title, 0, StorageVolume.Internal,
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
 * Deletes committed leftovers. A removal's files go only while its done-named file is still there as measured,
 * which the player may have renamed back since. That file goes last, and only once everything else of that
 * removal is gone: while anything is left, it is what makes the rest safe to delete.
 */
internal fun deleteStorageLeftovers(
    groups: List<List<StorageLeftoverFile>>, unchanged: (StorageDocument) -> Boolean, delete: (StorageDocument) -> Boolean,
): StorageRemoval {
    var bytes = 0L
    var failed = false
    fun gone(file: StorageLeftoverFile): Boolean {
        val document = file.document ?: return false
        if (storageAttempt { delete(document) } != true) return false
        bytes += document.size ?: 0
        return true
    }
    for (group in groups) {
        val (markers, rest) = group.partition { it.name.committed }
        if (markers.none { file -> file.document?.let { storageAttempt { unchanged(it) } } == true }) { failed = true; continue }
        if (rest.count { !gone(it) } > 0) { failed = true; continue }
        if (markers.count { !gone(it) } > 0) failed = true
    }
    return if (failed) StorageRemoval.Refused(StorageCopy.deleteFailed, bytes) else StorageRemoval.Removed(bytes)
}

internal sealed interface StorageRestore {
    data class Restored(val files: Int) : StorageRestore
    data class Refused(val reason: String) : StorageRestore
}

/** Every name must be free before any file takes its name back, so a clash changes nothing. */
internal fun restoreStorageLeftovers(
    parts: List<StorageLeftoverFile>, free: (StorageDocument, String) -> Boolean, restore: (StorageDocument, String) -> Boolean,
): StorageRestore {
    val documents = parts.map { (it.document ?: return StorageRestore.Refused(StorageCopy.unknownFiles)) to it.name.original }
    if (documents.any { (document, name) -> storageAttempt { free(document, name) } != true }) return StorageRestore.Refused(StorageCopy.nameTaken)
    val failed = documents.count { (document, name) -> storageAttempt { restore(document, name) } != true }
    return if (failed == 0) StorageRestore.Restored(documents.size) else StorageRestore.Refused(StorageCopy.renameFailed)
}

/** A file call that throws is a call that failed. */
private inline fun <T> storageAttempt(block: () -> T): T? = try {
    block()
} catch (cancelled: kotlin.coroutines.cancellation.CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}
