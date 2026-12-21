package app.foldcade

import android.content.ContentResolver
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import android.webkit.MimeTypeMap
import app.foldcade.api.plugin.PluginException
import app.foldcade.localfolder.DOCUMENT_DIRECTORY_MIME
import app.foldcade.localfolder.FolderEntry
import app.foldcade.localfolder.XBOX_360_PACKAGE_HEADER_BYTES
import app.foldcade.localfolder.Xbox360PackageHeader
import app.foldcade.localfolder.isXbox360PackageCandidate
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.charset.StandardCharsets

/**
 * Children of a folder the user picked with the system document-tree picker.
 * Document URIs only, except for the direct read below.
 * An .m3u body is read so the scan can hide the discs that playlist names,
 * store-export bodies for the app ids they hold, a Wii U game folder's
 * `meta/meta.xml` for its name and title id, and the first bytes of a
 * possible Xbox 360 package for its magic and name.
 *
 * Android's storage provider can list a full folder as empty instead of
 * failing (on the Thor, FileSystemProvider decides every folder is "hidden"
 * for minutes or hours at a time). With [shared], an empty listing in shared
 * storage is read again from the file system, and a folder that has documents
 * there is listed from it, under the same tree document URIs.
 */
internal class DocumentTree(
    private val resolver: ContentResolver,
    private val tree: Uri,
    private val shared: SharedStorage? = null,
) {
    fun root(): FolderEntry {
        val documentId = try {
            DocumentsContract.getTreeDocumentId(tree)
        } catch (failure: IllegalArgumentException) {
            throw PluginException.Unavailable("Couldn’t reach the library", failure)
        }
        val document = DocumentsContract.buildDocumentUriUsingTree(tree, documentId)
        val (name, mime) = read(document)
        return entry(document, name, mime.ifBlank { DOCUMENT_DIRECTORY_MIME }).copy(isScanRoot = true)
    }

    fun children(parent: FolderEntry): List<FolderEntry> {
        val parentId = try {
            DocumentsContract.getDocumentId(Uri.parse(parent.documentUri))
        } catch (failure: IllegalArgumentException) {
            throw PluginException.Unavailable("Couldn’t reach the library", failure)
        }
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val cursor = resolver.query(
            children,
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            ),
            null,
            null,
            null,
        ) ?: throw PluginException.Unavailable("Couldn’t reach the library")
        cursor.use { rows ->
            val idColumn = rows.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameColumn = rows.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeColumn = rows.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeColumn = rows.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            val modifiedColumn = rows.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            val listed = ArrayList<FolderEntry>()
            while (rows.moveToNext()) {
                val id = rows.getString(idColumn) ?: continue
                val document = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                listed += entry(
                    document,
                    rows.getString(nameColumn).orEmpty(),
                    rows.getString(mimeColumn).orEmpty(),
                    parentName = parent.displayName,
                    sizeBytes = rows.optionalLong(sizeColumn)?.takeIf { it >= 0L },
                    lastModifiedMillis = rows.optionalLong(modifiedColumn)?.takeIf { it > 0L },
                )
            }
            if (listed.isEmpty()) directChildren(parentId, parent.displayName)?.let { return it }
            return listed
        }
    }

    /** [parentId]'s documents read from the file system, or null when that read finds none either. */
    private fun directChildren(parentId: String, parentName: String): List<FolderEntry>? {
        val storage = shared ?: return null
        val found = try {
            storage.children(parentId)
        } catch (_: SecurityException) {
            null
        } catch (_: IOException) {
            null
        }
        if (found.isNullOrEmpty()) return null
        Log.w("Foldcade", "The storage provider listed a folder as empty; read ${found.size} documents directly")
        return found.map { (id, file) ->
            val directory = file.isDirectory
            entry(
                DocumentsContract.buildDocumentUriUsingTree(tree, id),
                file.name,
                if (directory) DOCUMENT_DIRECTORY_MIME else mimeTypeOf(file.name),
                parentName = parentName,
                sizeBytes = if (directory) null else file.length().takeIf { it >= 0L },
                lastModifiedMillis = file.lastModified().takeIf { it > 0L },
                file = file.takeUnless { directory },
            )
        }
    }

    /** Bounded UTF-8 text for a deferred gamelist read. Oversized or unreadable bodies have none. */
    fun readText(entry: FolderEntry, maxBytes: Int): String? = try {
        resolver.openInputStream(Uri.parse(entry.documentUri))?.use { stream ->
            readBoundedBytes(stream, maxBytes)?.toString(StandardCharsets.UTF_8)?.removePrefix("\uFEFF")
        }
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }

    /** [file] is the document read directly, when the provider's listing could not be trusted. */
    private fun entry(
        document: Uri,
        displayName: String,
        mimeType: String,
        parentName: String = "",
        sizeBytes: Long? = null,
        lastModifiedMillis: Long? = null,
        file: File? = null,
    ): FolderEntry {
        val open: () -> InputStream? = if (file != null) { { FileInputStream(file) } } else { { resolver.openInputStream(document) } }
        return FolderEntry(
            documentUri = document.toString(),
            displayName = displayName,
            mimeType = mimeType,
            text = bodyText(open, displayName, mimeType, parentName),
            sizeBytes = sizeBytes,
            lastModifiedMillis = lastModifiedMillis,
            xbox360PackageHeader = if (mimeType != DOCUMENT_DIRECTORY_MIME && mimeType != "inode/directory" &&
                isXbox360PackageCandidate(displayName.trim(), parentName)) packageHeader(open) else null,
        )
    }

    /** Only an extensionless file in a `00007000` or `000D0000` folder: its magic and display name. */
    private fun packageHeader(open: () -> InputStream?): Xbox360PackageHeader? = try {
        open()?.use { Xbox360PackageHeader(it.readNBytes(XBOX_360_PACKAGE_HEADER_BYTES)) }
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }

    /** A playlist, store-export or Wii U `meta.xml` body, or null for any other document or one that cannot be read. */
    private fun bodyText(open: () -> InputStream?, displayName: String, mimeType: String, parentName: String): String? {
        if (mimeType == DOCUMENT_DIRECTORY_MIME || mimeType == "inode/directory") return null
        val name = displayName.trim()
        if (name.isEmpty() || name.startsWith('.')) return null
        val limit = when {
            name.endsWith(".m3u", ignoreCase = true) || name.endsWith(".cue", ignoreCase = true) -> MAX_PLAYLIST_BYTES
            app.foldcade.localfolder.gameNativeExportSource(name.substringAfterLast('.')) != null -> MAX_STEAM_BYTES
            app.foldcade.localfolder.isWiiUMetaFile(name, parentName) -> app.foldcade.localfolder.WII_U_META_MAX_BYTES
            else -> return null
        }
        return try {
            open()?.use { stream ->
                val bytes = readBoundedBytes(stream, limit)
                if (bytes == null || bytes.isEmpty()) null else String(bytes, StandardCharsets.UTF_8)
            }
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    private fun read(document: Uri): Pair<String, String> {
        val cursor = resolver.query(
            document,
            arrayOf(
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
            ),
            null,
            null,
            null,
        ) ?: throw PluginException.Unavailable("Couldn’t reach the library")
        cursor.use { rows ->
            if (!rows.moveToFirst()) return "" to DOCUMENT_DIRECTORY_MIME
            val name = rows.getString(0).orEmpty()
            val mime = rows.getString(1).orEmpty()
            return name to mime
        }
    }
}

private fun Cursor.optionalLong(column: Int): Long? =
    if (column < 0 || isNull(column)) null else getLong(column)

private const val MAX_PLAYLIST_BYTES: Int = 256 * 1024
private const val MAX_STEAM_BYTES: Int = 256

/**
 * Several picked folders scanned as one tree. With more than one, a root that
 * is not a document holds each folder's root. Every other document belongs to
 * the tree its URI starts with.
 */
internal class FolderForest(resolver: ContentResolver, trees: List<Uri>, shared: SharedStorage? = null) {
    private val parts = trees.map { tree -> tree.toString() to DocumentTree(resolver, tree, shared) }
    val reportedTrees = mutableSetOf<String>()

    /** False once a scan found a saved folder it could not reach. */
    @Volatile
    var complete = true
        private set

    fun root(): FolderEntry = parts.singleOrNull()?.let { (uri, tree) -> tree.root().also { reportedTrees += uri } }
        ?: FolderEntry(documentUri = FOREST_ROOT, displayName = "", mimeType = DOCUMENT_DIRECTORY_MIME)

    fun children(parent: FolderEntry): List<FolderEntry> {
        if (parent.documentUri == FOREST_ROOT) {
            // A folder that is gone or no longer granted drops out. The rest still scan.
            val roots = parts.mapNotNull { (uri, tree) ->
                try {
                    tree.root().also { reportedTrees += uri }
                } catch (_: PluginException) {
                    null
                } catch (_: SecurityException) {
                    null
                }
            }
            complete = roots.size == parts.size
            return roots
        }
        val owner = parts.firstOrNull { (prefix, _) -> parent.documentUri.startsWith("$prefix/document/") }
            ?: throw PluginException.Unavailable("Couldn’t reach the library")
        return owner.second.children(parent)
    }

    /** A media read uses the same tree owner as a children query. */
    fun readText(entry: FolderEntry, maxBytes: Int): String? {
        val owner = parts.firstOrNull { (prefix, _) -> entry.documentUri.startsWith("$prefix/document/") }
            ?: return null
        return owner.second.readText(entry, maxBytes)
    }

    private companion object {
        const val FOREST_ROOT = "foldcade:folders"
    }
}

/** As FileSystemProvider names a file's type: by its extension, or octet-stream. */
private fun mimeTypeOf(name: String): String =
    name.substringAfterLast('.', "").lowercase().takeIf { it.isNotEmpty() }
        ?.let { MimeTypeMap.getSingleton().getMimeTypeFromExtension(it) } ?: "application/octet-stream"
