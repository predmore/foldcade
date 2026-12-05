package app.foldcade

import android.app.usage.StorageStatsManager
import android.net.Uri
import android.os.Environment
import android.os.Process
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import app.foldcade.language.StorageCapacity
import app.foldcade.language.StorageVolume
import app.foldcade.localfolder.LocalRemovalHold
import app.foldcade.localfolder.localRemovalHoldingName
import app.foldcade.localfolder.localRemovalNamesFit
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class StorageFiles(private val app: FoldcadeApp) {
    private val manager = app.getSystemService(StorageManager::class.java)
    private val stats = app.getSystemService(StorageStatsManager::class.java)
    private val removable = mountedVolumes(app).filter { it.id != PRIMARY_VOLUME }
    private val folders = app.libraryTrees().toSet()
    private val resolver = app.contentResolver

    fun capacity(): Map<StorageVolume, StorageCapacity> = buildMap {
        val internal = filesystemCapacity(Environment.getDataDirectory())
            ?: storageRead { uuidCapacity(StorageManager.UUID_DEFAULT) }
        internal?.let { put(StorageVolume.Internal, it) }
        val cards = removable.mapNotNull { card ->
            filesystemCapacity(card.dir) ?: storageRead { manager.getUuidForPath(card.dir) }
                ?.takeUnless { it == StorageManager.UUID_DEFAULT }
                ?.let { storageRead { uuidCapacity(it) } }
        }
        if (cards.isNotEmpty()) put(StorageVolume.SdCard, StorageCapacity(cards.sumOf { it.totalBytes }, cards.sumOf { it.freeBytes }))
    }

    private fun filesystemCapacity(dir: File): StorageCapacity? = storageRead {
        val fs = StatFs(dir.path)
        storageFilesystemCapacity(fs.totalBytes, fs.availableBytes)
    }

    private fun uuidCapacity(uuid: UUID): StorageCapacity {
        val total = stats.getTotalBytes(uuid)
        return StorageCapacity(total, stats.getFreeBytes(uuid).coerceIn(0, total))
    }

    fun appSize(packageName: String): Pair<StorageVolume, Long>? = storageRead {
        val uuid = app.packageManager.getApplicationInfo(packageName, 0).storageUuid ?: StorageManager.UUID_DEFAULT
        val size = stats.queryStatsForPackage(uuid, packageName, Process.myUserHandle())
        val volume = if (uuid == StorageManager.UUID_DEFAULT) StorageVolume.Internal else StorageVolume.SdCard
        // Android includes cacheBytes in dataBytes.
        volume to size.appBytes + size.dataBytes
    }

    private val diskRoots = listOf(app.cacheDir, app.noBackupFilesDir) + app.externalMediaDirs.filterNotNull()

    suspend fun diskFiles(root: Path, accept: (Path) -> Boolean = { true }): List<StorageDiskFile> {
        val anchor = diskRoots.map { it.toPath() }.firstOrNull { root.startsWith(it) } ?: return emptyList()
        return storageDiskFiles(root, anchor, accept)
    }

    fun volume(file: File): StorageVolume =
        if (removable.any { file.toPath().startsWith(it.dir.toPath()) }) StorageVolume.SdCard else StorageVolume.Internal

    fun heldSaveVolume(file: File): StorageVolume =
        if (storageRead { manager.getUuidForPath(file) }?.let { it != StorageManager.UUID_DEFAULT } == true)
            StorageVolume.SdCard else volume(file)

    fun volume(uri: String): StorageVolume =
        if (documentId(Uri.parse(uri))?.substringBefore(':') in removable.map { it.id }) StorageVolume.SdCard else StorageVolume.Internal

    fun document(key: String, library: Boolean = true): StorageDocument? = storageRead {
        val uri = Uri.parse(key)
        val tree = folderGrantUri(key)
        if (library && tree !in folders) return@storageRead null
        val vol = volume(key)
        if (uri.authority == app.packageName + LibraryFilesProvider.AUTHORITY_SUFFIX) {
            val id = documentId(uri) ?: return@storageRead null
            if (!library || !Environment.isExternalStorageManager() || app.foundRootIds().none { containsFolder(it, id) }) {
                return@storageRead null
            }
            val root = mountedVolumes(app).firstOrNull { it.id == id.substringBefore(':') } ?: return@storageRead null
            val file = SharedStorage(root.dir, root.id).fileOf(id)
            val details = StorageDiskFile.read(file.toPath()) ?: return@storageRead null
            val writable = file.canWrite() && file.parentFile?.canWrite() == true
            return@storageRead StorageDocument(key, vol, details.size, details.modified, writable, file.name, writable, details)
        }
        val grant = resolver.persistedUriPermissions.any { it.uri.toString() == tree && it.isWritePermission }
        val own = uri.authority in setOf(app.packageName + ".storage", app.hostedAuthority)
        resolver.query(uri, arrayOf(Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS,
            Document.COLUMN_MIME_TYPE, Document.COLUMN_DISPLAY_NAME),
            null, null, null)?.use { rows ->
            if (!rows.moveToFirst() || rows.getString(3) == Document.MIME_TYPE_DIR) return@use null
            val size = if (rows.isNull(0)) null else rows.getLong(0).takeIf { it >= 0 }
            val flags = rows.getInt(2)
            val name = rows.getString(4).orEmpty()
            val delete = (grant || own) && flags and Document.FLAG_SUPPORTS_DELETE != 0
            // ExternalStorageProvider keeps siblings but may rewrite the name on either rename.
            val rename = grant && uri.authority == SharedPaths.EXTERNAL_STORAGE_AUTHORITY &&
                flags and Document.FLAG_SUPPORTS_RENAME != 0 && storageSafRenameKeepsCharacters(name)
            StorageDocument(key, vol, size, rows.getLong(1), delete, name, rename)
        }
    }

    fun deleteDocument(expected: StorageDocument, library: Boolean = true): Boolean {
        val fresh = document(expected.uri, library) ?: return false
        if (fresh != expected || !fresh.canDelete) return false
        fresh.disk?.let { return it.delete() }
        return storageConfirmedDelete({ DocumentsContract.deleteDocument(resolver, Uri.parse(fresh.uri)) }) { present(fresh, library) }
    }

    /** Whether a provider's file is still there. The shared storage provider is asked for its folder's names. */
    private fun present(document: StorageDocument, library: Boolean): Boolean? {
        if (Uri.parse(document.uri).authority != SharedPaths.EXTERNAL_STORAGE_AUTHORITY) return document(document.uri, library) != null
        return siblingNames(document)?.let { !storageNameFree(it, document.name) }
    }

    /** Even an unverified rename keeps its new handle so the caller can put it back. */
    fun holdLocalDocument(expected: StorageDocument, operation: UUID): LocalRemovalHold? {
        val original = document(expected.uri) ?: return null
        if (original != expected || !canStage(original) || !original.canDelete) return null
        val holdingName = localRemovalHoldingName(operation, original.name)
        original.disk?.let { disk ->
            val held = disk.rename(holdingName) ?: return null
            return LocalRemovalHold(
                ready = { StorageDiskFile.read(held.path) == held },
                restore = { held.restoreTo(disk.path) },
                delete = held::delete,
            )
        }
        val heldUri = DocumentsContract.renameDocument(resolver, Uri.parse(original.uri), holdingName) ?: return null
        val held = original.copy(uri = heldUri.toString(), name = holdingName)
        return LocalRemovalHold(
            ready = { document(held.uri) == held },
            restore = {
                // The provider can choose a unique suffix if a new file has taken the old name.
                if (held.uri != original.uri && document(original.uri) != null) false
                else DocumentsContract.renameDocument(resolver, heldUri, original.name)?.toString() == original.uri
            },
            delete = { deleteDocument(held) },
        )
    }

    /** Whether a file of a game with several files can be hidden, and its holding name recorded. */
    fun canStage(document: StorageDocument): Boolean = storageCanStage(document) && place(document) != null

    /** Where a file is: its folder's path, or its folder's document id on the shared storage provider. */
    fun place(document: StorageDocument): String? {
        val uri = Uri.parse(document.uri)
        return storageLeftoverPlace(document.disk?.path?.parent?.toString(), uri.authority, documentId(uri))
    }

    /** Whether nothing beside a hidden file has [name] yet. Unknown counts as taken. */
    fun localNameFree(held: StorageDocument, name: String): Boolean {
        held.disk?.let { disk -> return storageRead { Files.notExists(disk.path.resolveSibling(name), NOFOLLOW_LINKS) } == true }
        return siblingNames(held)?.let { storageNameFree(it, name) } == true
    }

    /**
     * The names in a shared storage file's folder, or null when they can't be read. A tree grant refuses a query
     * for a child that doesn't exist, so whether a name is there is read from the folder's listing.
     */
    private fun siblingNames(document: StorageDocument): Sequence<String>? {
        val parsed = Uri.parse(document.uri)
        if (parsed.authority != SharedPaths.EXTERNAL_STORAGE_AUTHORITY) return null
        val folder = documentId(parsed)?.let(::storageSafParentId) ?: return null
        return storageRead {
            resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(parsed, folder), arrayOf(Document.COLUMN_DISPLAY_NAME),
                null, null, null)?.use { rows ->
                buildList { while (rows.moveToNext()) add(rows.getString(0).orEmpty()) }.asSequence()
            }
        }
    }

    /** Puts back the name a removal took from a file, never over another file. */
    fun restoreLocalDocument(expected: StorageDocument, name: String): Boolean {
        val held = document(expected.uri) ?: return false
        if (held != expected || !held.canRename || name.isBlank()) return false
        held.disk?.let { disk -> return disk.rename(name) != null }
        if (!storageSafRenameKeepsCharacters(name) || !localNameFree(held, name)) return false
        return storageRestoreRename(name,
            rename = { storageRead { DocumentsContract.renameDocument(resolver, Uri.parse(held.uri), it) }?.toString() },
            currentName = { renamed -> currentName(renamed, held, name) },
            rehide = { renamed -> storageRead { DocumentsContract.renameDocument(resolver, Uri.parse(renamed), held.name) } })
    }

    /**
     * The name a renamed file has now, read through the uri the provider returned, which need not be a tree uri,
     * or else from its folder's listing: [wanted] there, with the holding name gone.
     */
    private fun currentName(renamed: String, held: StorageDocument, wanted: String): String? {
        document(renamed)?.let { return it.name }
        storageRead {
            resolver.query(Uri.parse(renamed), arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        }?.let { return it }
        val names = siblingNames(held)?.toList() ?: return null
        return wanted.takeIf { it in names && held.name !in names }
    }

    private fun documentId(uri: Uri): String? = storageRead { DocumentsContract.getDocumentId(uri) }
}

/**
 * A restore's rename counts only when the file now has exactly [name]. A provider may return any uri for it, or
 * pick another name when one is taken; a file under any other name, or one that can't be read, gets its holding
 * name back, so it is never left in between, visible but not restored.
 */
internal fun storageRestoreRename(
    name: String, rename: (String) -> String?, currentName: (String) -> String?, rehide: (String) -> Unit,
): Boolean {
    val renamed = rename(name) ?: return false
    if (currentName(renamed) == name) return true
    rehide(renamed)
    return false
}

/**
 * A delete counts only once the file is gone. A provider can report success and leave the file, as for an
 * immutable one. When whether it is still [present] can't be read (null), the delete hasn't been shown to work.
 */
internal inline fun storageConfirmedDelete(delete: () -> Boolean, present: () -> Boolean?): Boolean = delete() && present() == false

/** A file of a game with several files can be hidden under a name Android keeps whole. */
internal fun storageCanStage(document: StorageDocument): Boolean =
    document.canRename && document.name.isNotBlank() && localRemovalNamesFit(document.name)

/**
 * A folder's identity that doesn't depend on the grant it was reached through: a path on disk, or the shared
 * storage provider's path-shaped document id, whose volume comes first. Other providers have none.
 */
internal fun storageLeftoverPlace(diskFolder: String?, authority: String?, documentId: String?): String? = when {
    diskFolder != null -> "file:$diskFolder"
    authority == SharedPaths.EXTERNAL_STORAGE_AUTHORITY && documentId != null -> storageSafParentId(documentId)?.let { "saf:$it" }
    else -> null
}

/**
 * One recorded file: its size, its last-modified time, its folder and its exact holding name. Size and time keep
 * a different file later put at the same path, as from a backup or a cloned card, from matching. No size, no entry.
 */
internal fun storageLeftoverEntry(place: String, name: String, size: Long?, modified: Long): String? =
    size?.let { "$it $modified $place/$name" }

/** ExternalStorageProvider's folder id for a path id: `primary:Roms/psx/x.cue` is in `primary:Roms/psx`, `primary:x.cue` in `primary:`. */
internal fun storageSafParentId(id: String): String? {
    val root = id.indexOf(':').takeIf { it > 0 } ?: return null
    val slash = id.lastIndexOf('/')
    return if (slash > root) id.substring(0, slash) else id.substring(0, root + 1)
}

/** Shared storage ignores case, so a name differing only in case is taken too. */
internal fun storageNameFree(names: Sequence<String>, name: String): Boolean = names.none { it.equals(name, ignoreCase = true) }

/** ExternalStorageProvider uses FileUtils.buildValidFatFilename, including on rollback. */
internal fun storageSafRenameKeepsCharacters(name: String): Boolean =
    name.isNotBlank() && name != "." && name != ".." &&
        name.none { it <= '\u001f' || it == '\u007f' || it in "\"*/:<>?\\|" }

/**
 * The capacity strip accounts for bytes on the mounted filesystem. Android's advertised device
 * size is rounded, and its free figure can already include cache that still occupies blocks.
 */
internal fun storageFilesystemCapacity(total: Long, available: Long): StorageCapacity? =
    total.takeIf { it > 0 }?.let { StorageCapacity(it, available.coerceIn(0, it)) }

/** Art fetches can run together. Cache removal starts only when they have all finished. */
internal class StorageArtWork {
    private val gate = Mutex()
    private val readers = AtomicInteger()
    val busy: Boolean get() = readers.get() != 0 || gate.isLocked

    suspend fun <T> read(block: suspend () -> T): T {
        gate.withLock { readers.incrementAndGet() }
        try { return block() } finally { readers.decrementAndGet() }
    }

    fun remove(block: () -> StorageRemoval): StorageRemoval {
        if (!gate.tryLock()) return StorageRemoval.Refused(app.foldcade.language.StorageCopy.inUse)
        try {
            return if (readers.get() == 0) block() else StorageRemoval.Refused(app.foldcade.language.StorageCopy.inUse)
        } finally {
            gate.unlock()
        }
    }
}

internal data class StorageDocument(
    val uri: String,
    val volume: StorageVolume,
    val size: Long?,
    val modified: Long,
    val canDelete: Boolean,
    val name: String,
    val canRename: Boolean,
    val disk: StorageDiskFile? = null,
)

internal data class StorageDiskFile(val path: Path, val size: Long, val modified: Long, val key: Any?) {
    fun rename(name: String): StorageDiskFile? = storageRead {
        if (read(path) != this) return@storageRead null
        // The destination is a sibling and Files.move refuses an occupied name.
        copy(path = Files.move(path, path.resolveSibling(name)))
    }

    /** A failed staging check must still put the holding file back if the name is free. */
    fun restoreTo(original: Path): Boolean = storageRead { Files.move(path, original) } != null

    fun delete(): Boolean {
        if (read(path) != this) return false
        return storageConfirmedDelete({ Files.delete(path); true }) { storageRead { !Files.notExists(path, NOFOLLOW_LINKS) } }
    }

    companion object {
        fun read(path: Path): StorageDiskFile? = storageRead {
            if (path.toRealPath() != path.toAbsolutePath().normalize()) return@storageRead null
            val attributes = Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
            if (attributes.isRegularFile) StorageDiskFile(path, attributes.size(), attributes.lastModifiedTime().toMillis(), attributes.fileKey()) else null
        }
    }
}

/** Cache walks are bounded by their known roots and never follow a symbolic link. */
internal suspend fun storageDiskFiles(root: Path, anchor: Path, accept: (Path) -> Boolean = { true }): List<StorageDiskFile> {
    if (!root.startsWith(anchor) || !Files.exists(root, NOFOLLOW_LINKS) || Files.isSymbolicLink(anchor) || Files.isSymbolicLink(root)) return emptyList()
    val real = root.toRealPath()
    // Android may alias its app data mount. Trust the supplied mount only, never links underneath it.
    if (real != anchor.toRealPath().resolve(anchor.relativize(root))) return emptyList()
    val context = currentCoroutineContext()
    return Files.walk(real).use { paths ->
        paths.iterator().asSequence().onEach { context.ensureActive() }.filter(accept).mapNotNull(StorageDiskFile::read).toList()
    }
}

internal inline fun <T> storageRead(block: () -> T): T? = try {
    block()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: IOException) {
    null
} catch (_: SecurityException) {
    null
} catch (_: IllegalArgumentException) {
    null
} catch (_: android.content.pm.PackageManager.NameNotFoundException) {
    null
}


internal fun noSpace(failure: Throwable): Boolean =
    generateSequence(failure) { it.cause?.takeUnless { cause -> cause === it } }.any {
        it is android.system.ErrnoException && it.errno == android.system.OsConstants.ENOSPC ||
            it is IOException && it.message?.contains("No space left", ignoreCase = true) == true
    }
