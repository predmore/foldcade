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
            return@storageRead StorageDocument(key, vol, details.size, details.modified, file.canWrite() && file.parentFile?.canWrite() == true, details)
        }
        val grant = resolver.persistedUriPermissions.any { it.uri.toString() == tree && it.isWritePermission }
        val own = uri.authority in setOf(app.packageName + ".storage", app.hostedAuthority)
        resolver.query(uri, arrayOf(Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS, Document.COLUMN_MIME_TYPE),
            null, null, null)?.use { rows ->
            if (!rows.moveToFirst() || rows.getString(3) == Document.MIME_TYPE_DIR) return@use null
            val size = if (rows.isNull(0)) null else rows.getLong(0).takeIf { it >= 0 }
            val delete = (grant || own) && rows.getInt(2) and Document.FLAG_SUPPORTS_DELETE != 0
            StorageDocument(key, vol, size, rows.getLong(1), delete)
        }
    }

    fun deleteDocument(expected: StorageDocument, library: Boolean = true): Boolean {
        val fresh = document(expected.uri, library) ?: return false
        if (fresh != expected || !fresh.canDelete) return false
        return fresh.disk?.delete() ?: DocumentsContract.deleteDocument(resolver, Uri.parse(fresh.uri))
    }

    private fun documentId(uri: Uri): String? = storageRead { DocumentsContract.getDocumentId(uri) }
}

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
    val disk: StorageDiskFile? = null,
)

internal data class StorageDiskFile(val path: Path, val size: Long, val modified: Long, val key: Any?) {
    fun delete(): Boolean {
        if (read(path) != this) return false
        Files.delete(path)
        return true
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
