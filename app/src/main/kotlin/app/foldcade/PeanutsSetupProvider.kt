package app.foldcade

import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import app.foldcade.language.PEANUTS_FILES
import app.foldcade.plugins.recomp.RecompCatalog
import java.io.FileNotFoundException

internal val peanutsEntry by lazy { RecompCatalog.entries.single { it.id == "peanuts-native" } }

internal fun Context.verifiedPeanuts() = try {
    packageManager.getPackageInfo(peanutsEntry.packageId, PackageManager.GET_SIGNING_CERTIFICATES)
        .takeIf { it.signerDigests() == setOf(peanutsEntry.signerSha256) }
} catch (_: PackageManager.NameNotFoundException) {
    null
}

/** DocumentsUI can list the two setup documents. Only the signed Peanuts app can read them. */
class PeanutsSetupProvider : DocumentsProvider() {
    override fun onCreate() = true

    private fun current() = (context?.applicationContext as? FoldcadeApp)?.peanutsSetup?.current()

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val cursor = MatrixCursor(projection ?: ROOT_COLUMNS)
        val files = current() ?: return cursor
        cursor.newRow()
            .add(Root.COLUMN_ROOT_ID, files.id)
            .add(Root.COLUMN_DOCUMENT_ID, files.id)
            .add(Root.COLUMN_TITLE, PEANUTS_FILES)
            .add(Root.COLUMN_SUMMARY, "Peanuts Native")
            .add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
            .add(Root.COLUMN_FLAGS, Root.FLAG_LOCAL_ONLY)
        return cursor
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor =
        MatrixCursor(projection ?: DOCUMENT_COLUMNS).also {
            it.addDocument(current() ?: throw FileNotFoundException(), documentId)
        }

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor {
        val files = current()?.takeIf { it.id == parentDocumentId } ?: throw FileNotFoundException()
        return MatrixCursor(projection ?: DOCUMENT_COLUMNS).also {
            it.addDocument(files, files.keysId)
            it.addDocument(files, files.firmwareId)
        }
    }

    private fun MatrixCursor.addDocument(files: PeanutsFiles, id: String) {
        val file = files.file(id)
        if (id != files.id && file?.isFile != true) throw FileNotFoundException()
        val (label, mime) = when (id) {
            files.id -> PEANUTS_FILES to Document.MIME_TYPE_DIR
            files.keysId -> "prod.keys" to "application/octet-stream"
            else -> files.firmware to "application/zip"
        }
        newRow().add(Document.COLUMN_DOCUMENT_ID, id).add(Document.COLUMN_DISPLAY_NAME, label)
            .add(Document.COLUMN_MIME_TYPE, mime).add(Document.COLUMN_SIZE, file?.length())
            .add(Document.COLUMN_FLAGS, if (file == null) Document.FLAG_DIR_BLOCKS_OPEN_DOCUMENT_TREE else 0)
    }

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        if (mode != "r" || callingPackage != peanutsEntry.packageId || context?.verifiedPeanuts() == null) {
            throw FileNotFoundException()
        }
        val file = current()?.file(documentId) ?: throw FileNotFoundException()
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private companion object {
        val ROOT_COLUMNS = arrayOf(Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE,
            Root.COLUMN_SUMMARY, Root.COLUMN_ICON, Root.COLUMN_FLAGS)
        val DOCUMENT_COLUMNS = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_FLAGS)
    }
}
