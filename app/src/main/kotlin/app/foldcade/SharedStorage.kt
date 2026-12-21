package app.foldcade

import android.os.Environment
import android.util.Log
import java.io.File
import java.io.IOException
import java.nio.file.Files

/** Shared storage stays private to Foldcade and needs Android's current all-files access. */
internal fun requireStorageAccess(callingUid: Int, ownUid: Int, granted: Boolean) {
    if (callingUid != ownUid || !granted) throw SecurityException("Shared storage is for Foldcade with all-files access")
}

/**
 * Document ids of one volume, `<volume>:<path>` as Android's external storage provider
 * writes them, stay on that volume, outside app data, without following links. [volume]
 * is `primary`, or a removable volume's id such as `1A2B-3C4D`.
 */
internal class SharedStorage(root: File, private val volume: String = PRIMARY) {
    private val root = root.canonicalFile
    private val prefix = "$volume:"

    fun fileOf(documentId: String): File {
        if (!documentId.startsWith(prefix)) throw SecurityException("Only $volume storage")
        val path = documentId.removePrefix(prefix)
        val parts = if (path.isEmpty()) emptyList() else path.split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." || it.any { char -> char == '\\' || char == '\u0000' } }) {
            throw SecurityException("A document stays on the volume")
        }
        if (parts.size >= 2 && parts[0].equals("Android", ignoreCase = true) &&
            (parts[1].equals("data", ignoreCase = true) || parts[1].equals("obb", ignoreCase = true))) {
            throw SecurityException("App data needs its own folder grant")
        }
        var file = root
        for (part in parts) {
            file = File(file, part)
            if (Files.isSymbolicLink(file.toPath())) throw SecurityException("A document cannot follow a link")
        }
        if (file.canonicalFile != file || !file.toPath().startsWith(root.toPath())) {
            throw SecurityException("A document stays on the volume")
        }
        return file
    }

    fun isChild(parentId: String, documentId: String): Boolean {
        val parent = fileOf(parentId).toPath()
        val child = fileOf(documentId).toPath()
        return child != parent && child.startsWith(parent)
    }

    fun childId(parentId: String, name: String): String {
        HostedSavesProvider.plainName(name)
        return (parentId.trimEnd('/') + if (parentId == prefix) "" else "/") + name
    }

    fun parentId(documentId: String): String = documentId.substringBeforeLast('/', prefix)

    /**
     * The documents directly inside [parentId], by id, read from the file system
     * rather than through Android's storage provider. Links, app data and names
     * a document id can't carry are left out. Null when the folder can't be read.
     */
    fun children(parentId: String): List<Pair<String, File>>? {
        val names = fileOf(parentId).list() ?: return null
        return names.sorted().mapNotNull { name ->
            try {
                val id = childId(parentId, name)
                id to fileOf(id)
            } catch (_: SecurityException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    }

    /** The volume and Android's app-data parent cannot be moved or removed. */
    fun requireMutable(documentId: String) {
        val file = fileOf(documentId)
        if (file == root || file.parentFile == root && file.name.equals("Android", ignoreCase = true)) {
            throw SecurityException("The storage root stays")
        }
    }
}

private const val PRIMARY = "primary"

/** Primary shared storage, read directly, while Foldcade holds all-files access. Null otherwise. */
internal fun sharedStorageWithAccess(): SharedStorage? =
    if (Environment.isExternalStorageManager()) SharedStorage(Environment.getExternalStorageDirectory()) else null

internal const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"

/**
 * The documents in [parentId] of a tree on Android's external storage provider, read from
 * the file system, for a listing that provider answered as empty. On the Thor it can list a
 * full folder as empty, not as an error, for minutes or hours ("Queried directory … is
 * hidden"). Null when [storage] is missing, the tree is another provider's or volume's,
 * or the direct read finds nothing either, so the provider's empty answer stands.
 */
internal fun directTreeChildren(storage: SharedStorage?, authority: String?, parentId: String): List<Pair<String, File>>? {
    if (storage == null || authority != EXTERNAL_STORAGE_AUTHORITY) return null
    val found = try {
        storage.children(parentId)
    } catch (_: SecurityException) {
        null
    } catch (_: IOException) {
        null
    }
    if (found.isNullOrEmpty()) return null
    Log.w("Foldcade", "The storage provider listed a folder as empty; read ${found.size} documents directly")
    return found
}
