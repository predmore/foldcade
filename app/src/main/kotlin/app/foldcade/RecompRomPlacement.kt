// SPDX-License-Identifier: MIT

package app.foldcade

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.plugins.recomp.RecompCatalog
import app.foldcade.plugins.recomp.RecompRomRating
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Copies the launch ROM through a persisted grant on the port's exact public data folder. */
internal class RecompRomPlacement(context: Context) {
    private val resolver = context.contentResolver
    private val choices = context.getSharedPreferences("recomp_rom_folders", Context.MODE_PRIVATE)

    sealed interface Result {
        data class Placed(val location: String) : Result
        data object NeedsFolder : Result
        data object IncompatibleRom : Result
        data object Unavailable : Result
    }

    fun usesGrant(uri: String): Boolean = choices.all.values.any { it == folderGrantUri(uri) }

    fun pickerInitialUri(playerId: String): Uri? {
        val destination = destination(playerId) ?: return null
        return chosenFolder(destination)?.document
            ?: Uri.parse(storageFolderDocument("primary:${destination.folder}"))
    }

    fun pickerIntent(playerId: String): Intent? = pickerInitialUri(playerId)?.let { initial ->
        Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            .addFlags(READ_WRITE or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
            .putExtra(DocumentsContract.EXTRA_INITIAL_URI, initial)
    }

    /** Keeps the previous choice if the picker returned a different folder or a read-only grant. */
    fun recordGrant(playerId: String, tree: Uri): Boolean {
        val destination = destination(playerId) ?: return false
        val folder = portFolder(destination, tree) ?: return false
        if (!canCreate(folder)) return false
        if (!upgradeTreeGrant { resolver.takePersistableUriPermission(tree, READ_WRITE) }) return false
        choices.edit().putString(destination.folder, tree.toString()).apply()
        return true
    }

    /** [sha1] and [md5] are the supported lowercase digests for this catalog entry. */
    suspend fun prepare(playerId: String, target: LaunchTarget, sha1: Set<String>, md5: Set<String>): Result =
        withContext(Dispatchers.IO) {
            placements.withLock {
                try {
                    val destination = destination(playerId) ?: return@withLock Result.Unavailable
                    val source = when (target) {
                        is LaunchTarget.ContentUri -> Uri.parse(target.uri)
                        is LaunchTarget.SharedFile -> Uri.parse(target.uri)
                        is LaunchTarget.AppRef -> return@withLock Result.Unavailable
                    }
                    if (source.scheme != ContentResolver.SCHEME_CONTENT && source.scheme != ContentResolver.SCHEME_FILE) {
                        return@withLock Result.Unavailable
                    }
                    val folder = grantedFolder(destination) ?: return@withLock Result.NeedsFolder
                    val checkCancellation = { coroutineContext.ensureActive() }
                    val rom = readRom(source, checkCancellation) ?: return@withLock Result.IncompatibleRom
                    if (!rom.matches(sha1, md5)) return@withLock Result.IncompatibleRom
                    if (destination.fixedName != null && rom.extension != "z64") return@withLock Result.IncompatibleRom
                    val name = destination.fixedName ?: "foldcade-${rom.sha1}.${rom.extension}"
                    val existing = findChild(folder, name)
                    if (existing != null) return@withLock reuse(folder, name, existing, rom, checkCancellation)
                    publish(folder, name, source, rom, checkCancellation)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    coroutineContext.ensureActive()
                    Result.Unavailable
                }
            }
        }

    private fun grantedFolder(destination: Destination): PortFolder? {
        val grants = resolver.persistedUriPermissions.filter { it.isReadPermission && it.isWritePermission }
        val chosen = chosenFolder(destination)
        if (chosen != null) return chosen.takeIf { folder -> grants.any { it.uri == folder.tree } && canCreate(folder) }
        return grants.mapNotNull { portFolder(destination, it.uri) }.filter(::canCreate).singleOrNull()?.also {
            choices.edit().putString(destination.folder, it.tree.toString()).apply()
        }
    }

    private fun chosenFolder(destination: Destination): PortFolder? = choices.getString(destination.folder, null)
        ?.let { portFolder(destination, Uri.parse(it)) }

    private fun canCreate(folder: PortFolder): Boolean = runCatching {
        resolver.query(folder.document, arrayOf(Document.COLUMN_MIME_TYPE, Document.COLUMN_FLAGS), null, null, null)?.use {
            it.moveToFirst() && it.getString(0) == Document.MIME_TYPE_DIR &&
                (it.getInt(1) and Document.FLAG_DIR_SUPPORTS_CREATE) != 0
        } == true
    }.getOrDefault(false)

    private fun portFolder(destination: Destination, tree: Uri): PortFolder? {
        if (tree.scheme != ContentResolver.SCHEME_CONTENT || tree.authority != SharedPaths.EXTERNAL_STORAGE_AUTHORITY) return null
        if (tree.pathSegments.size != 2 || !DocumentsContract.isTreeUri(tree) || tree.query != null || tree.fragment != null) return null
        val id = DocumentsContract.getTreeDocumentId(tree)
        val path = recompRomRootPath(id, destination.folder, destination.allowRemovable) ?: return null
        return PortFolder(tree, id, path)
    }

    /** A failed children query must never be treated as evidence that a name is available. */
    private fun findChild(folder: PortFolder, name: String): Uri? {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(folder.tree, folder.id)
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME)
        val cursor = resolver.query(children, columns, null, null, null)
            ?: throw IOException("Could not list the ROM folder")
        return cursor.use { rows ->
            while (rows.moveToNext()) {
                if (rows.getString(1)?.equals(name, ignoreCase = true) == true) {
                    return@use DocumentsContract.buildDocumentUriUsingTree(folder.tree, rows.getString(0))
                }
            }
            null
        }
    }

    private fun reuse(folder: PortFolder, name: String, file: Uri, expected: RecompRomBytes, checkCancellation: () -> Unit): Result =
        if (DocumentsContract.getDocumentId(file) == "${folder.id}/$name" && readRom(file, checkCancellation) == expected) {
            Result.Placed("${folder.path}/$name")
        } else {
            Result.Unavailable
        }

    private fun publish(folder: PortFolder, name: String, source: Uri, expected: RecompRomBytes, checkCancellation: () -> Unit): Result {
        checkCancellation()
        val tempName = ".foldcade-${UUID.randomUUID()}.partial"
        var staged = DocumentsContract.createDocument(resolver, folder.document, "application/octet-stream", tempName)
            ?: return Result.Unavailable
        var published = false
        try {
            if (DocumentsContract.getDocumentId(staged) != "${folder.id}/$tempName") return Result.Unavailable
            openRom(source).use { input ->
                val descriptor = resolver.openFileDescriptor(staged, "wt") ?: return Result.Unavailable
                ParcelFileDescriptor.AutoCloseOutputStream(descriptor).use { output ->
                    if (readRecompRom(input, checkCancellation, output, expected.size) != expected) return Result.Unavailable
                    output.flush()
                    output.fd.sync()
                }
            }
            if (readRom(staged, checkCancellation) != expected) return Result.Unavailable
            val existing = findChild(folder, name)
            if (existing != null) return reuse(folder, name, existing, expected, checkCancellation)
            checkCancellation()
            // The system external storage provider uses a unique name if the requested one was taken.
            staged = DocumentsContract.renameDocument(resolver, staged, name) ?: return Result.Unavailable
            if (DocumentsContract.getDocumentId(staged) != "${folder.id}/$name") return Result.Unavailable
            published = true
            return Result.Placed("${folder.path}/$name")
        } finally {
            if (!published) runCatching { DocumentsContract.deleteDocument(resolver, staged) }
        }
    }

    private fun readRom(uri: Uri, checkCancellation: () -> Unit): RecompRomBytes? =
        openRom(uri).use { readRecompRom(it, checkCancellation) }

    private fun openRom(uri: Uri): InputStream = resolver.openInputStream(uri)?.buffered()
        ?: throw IOException("Could not open the ROM")

    private data class Destination(val folder: String, val fixedName: String?, val allowRemovable: Boolean)

    private data class PortFolder(val tree: Uri, val id: String, val path: String) {
        val document: Uri get() = DocumentsContract.buildDocumentUriUsingTree(tree, id)
    }

    private companion object {
        const val READ_WRITE = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val placements = Mutex()
        val destinations by lazy {
            RecompCatalog.entries.mapNotNull { entry ->
                val folder = entry.romFolder ?: return@mapNotNull null
                entry.id to Destination(folder, entry.romFileName, allowRemovable = entry.romRating == RecompRomRating.FOLDER)
            }.toMap()
        }

        fun destination(playerId: String): Destination? = destinations[playerId.removePrefix("recomp.")]
    }
}

internal fun recompRomRootPath(documentId: String, folder: String, allowRemovable: Boolean): String? {
    if (documentId.substringAfter(':', "") != folder) return null
    val volume = documentId.substringBefore(':')
    if (volume != "primary" && (!allowRemovable || volume == "home")) return null
    return SharedPaths.externalStoragePath(storageFolderDocument(documentId))
}

internal data class RecompRomBytes(val extension: String, val size: Long, val sha1: String, val md5: String) {
    fun matches(sha1: Set<String>, md5: Set<String>): Boolean =
        (sha1.isNotEmpty() || md5.isNotEmpty()) &&
            (sha1.isEmpty() || this.sha1 in sha1) && (md5.isEmpty() || this.md5 in md5)
}

/** The SHA-1 of a cartridge ROM of up to [limit] bytes, or null when it is larger or can't be read. */
internal fun recompRomSha1(resolver: ContentResolver, uri: Uri, limit: Long = 64L * 1024 * 1024): String? {
    val digest = MessageDigest.getInstance("SHA-1")
    var total = 0L
    resolver.openInputStream(uri)?.use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            if (total > limit) return null
            digest.update(buffer, 0, count)
        }
    } ?: return null
    return digest.digest().toHexString()
}

/** N64 ROMs are at most 64 MiB. Hash the exact bytes and name them by their actual byte order. */
internal fun readRecompRom(
    input: InputStream,
    checkCancellation: () -> Unit,
    output: OutputStream? = null,
    limit: Long = 64L * 1024 * 1024,
): RecompRomBytes? {
    checkCancellation()
    val header = ByteArray(4)
    if (input.readNBytes(header, 0, header.size) != header.size) return null
    val extension = when (header.toHexString()) {
        "80371240" -> "z64"
        "37804012" -> "v64"
        "40123780" -> "n64"
        else -> return null
    }
    val sha1 = MessageDigest.getInstance("SHA-1")
    val md5 = MessageDigest.getInstance("MD5")
    sha1.update(header)
    md5.update(header)
    var total = header.size.toLong()
    if (total > limit) return null
    output?.write(header)
    val buffer = ByteArray(64 * 1024)
    while (true) {
        checkCancellation()
        val count = input.read(buffer, 0, minOf(buffer.size.toLong(), limit - total + 1).toInt())
        if (count < 0) break
        total += count
        if (total > limit) return null
        sha1.update(buffer, 0, count)
        md5.update(buffer, 0, count)
        output?.write(buffer, 0, count)
    }
    return RecompRomBytes(extension, total, sha1.digest().toHexString(), md5.digest().toHexString())
}
