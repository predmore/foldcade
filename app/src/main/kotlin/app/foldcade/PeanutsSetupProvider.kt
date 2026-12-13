package app.foldcade

import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import app.foldcade.language.PEANUTS_FILES
import app.foldcade.language.PEANUTS_GAMES
import app.foldcade.plugins.recomp.PeanutsRecompPlayer
import app.foldcade.plugins.recomp.RecompCatalog
import java.io.File
import java.io.FileNotFoundException

internal val peanutsEntry by lazy { RecompCatalog.entries.single { it.id == "peanuts-native" } }

internal fun Context.verifiedPeanuts() = try {
    packageManager.getPackageInfo(peanutsEntry.packageId, PackageManager.GET_SIGNING_CERTIFICATES)
        .takeIf { it.signerDigests() == setOf(peanutsEntry.signerSha256) }
} catch (_: PackageManager.NameNotFoundException) {
    null
}

/** Peanuts maps the selected document ID to a path, even for another provider's tree. */
internal fun peanutsRoots(verified: Boolean, storage: File, downloads: String?, files: PeanutsFiles?,
    linked: String?): Map<String, String> = buildMap {
    if (!verified) return@buildMap
    if (files != null) put(files.id, PEANUTS_FILES)
    val root = storage.toPath()
    val games = downloads?.let { File(it).toPath().normalize() }
    if (games != null && games != root && games.startsWith(root) && games.toFile().isDirectory) {
        put("primary:${root.relativize(games)}", PEANUTS_GAMES)
    }
    val name = PeanutsRecompPlayer.DEFAULT_FOLDER
    if ((linked == null || linked == "primary:$name") && storage.resolve(name).isDirectory) put("primary:$name", name)
}

/** The two tree roots are path selections only. Never expose their contents or accept writes. */
class PeanutsSetupProvider : DocumentsProvider() {
    override fun onCreate() = true

    private val app get() = context?.applicationContext as FoldcadeApp

    private fun roots(files: PeanutsFiles?): Map<String, String> = peanutsRoots(
        app.verifiedPeanuts() != null, Environment.getExternalStorageDirectory(), app.peanutsDownloads(), files,
        app.store.playerSaveFolder(PEANUTS_PLAYER)?.let(::folderDocumentId),
    )

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val cursor = MatrixCursor(projection ?: ROOT_COLUMNS)
        val files = app.peanutsSetup.current()
        for ((id, title) in roots(files)) {
            cursor.newRow()
                .add(Root.COLUMN_ROOT_ID, id)
                .add(Root.COLUMN_DOCUMENT_ID, id)
                .add(Root.COLUMN_TITLE, title)
                .add(Root.COLUMN_SUMMARY, "Foldcade")
                .add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
                .add(Root.COLUMN_FLAGS, Root.FLAG_LOCAL_ONLY or if (id == files?.id) 0 else Root.FLAG_SUPPORTS_IS_CHILD)
        }
        return cursor
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor =
        MatrixCursor(projection ?: DOCUMENT_COLUMNS).also { cursor ->
            val files = app.peanutsSetup.current()
            val roots = roots(files)
            val title = roots[documentId]
            if (title != null) {
                cursor.newRow().add(Document.COLUMN_DOCUMENT_ID, documentId).add(Document.COLUMN_DISPLAY_NAME, title)
                    .add(Document.COLUMN_MIME_TYPE, Document.MIME_TYPE_DIR)
                    .add(Document.COLUMN_FLAGS, if (documentId == files?.id) Document.FLAG_DIR_BLOCKS_OPEN_DOCUMENT_TREE else 0)
            } else if (files != null && files.id in roots) cursor.addFile(files, documentId)
            else throw FileNotFoundException()
        }

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor {
        val files = app.peanutsSetup.current()
        if (parentDocumentId !in roots(files)) throw FileNotFoundException()
        return MatrixCursor(projection ?: DOCUMENT_COLUMNS).also {
            if (files != null && parentDocumentId == files.id) {
                it.addFile(files, files.keysId)
                it.addFile(files, files.firmwareId)
            }
        }
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean {
        val files = app.peanutsSetup.current()
        if (parentDocumentId !in roots(files)) return false
        return parentDocumentId == documentId || files != null && parentDocumentId == files.id && files.file(documentId) != null
    }

    private fun MatrixCursor.addFile(files: PeanutsFiles, id: String) {
        val file = files.file(id)?.takeIf { it.isFile } ?: throw FileNotFoundException()
        val (label, mime) = if (id == files.keysId) "prod.keys" to "application/octet-stream"
            else files.firmware to "application/zip"
        newRow().add(Document.COLUMN_DOCUMENT_ID, id).add(Document.COLUMN_DISPLAY_NAME, label)
            .add(Document.COLUMN_MIME_TYPE, mime).add(Document.COLUMN_SIZE, file.length())
            .add(Document.COLUMN_FLAGS, 0)
    }

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        if (mode != "r" || callingPackage != peanutsEntry.packageId || context?.verifiedPeanuts() == null) {
            throw FileNotFoundException()
        }
        val file = app.peanutsSetup.current()?.file(documentId) ?: throw FileNotFoundException()
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private companion object {
        val ROOT_COLUMNS = arrayOf(Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE,
            Root.COLUMN_SUMMARY, Root.COLUMN_ICON, Root.COLUMN_FLAGS)
        val DOCUMENT_COLUMNS = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_FLAGS)
    }
}
