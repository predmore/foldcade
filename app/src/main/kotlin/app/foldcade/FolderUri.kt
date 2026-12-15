package app.foldcade

import app.foldcade.plugins.recomp.UnleashedRecompPlayer
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/** The tree grant a document uses, independent of its folder inside the tree. */
internal fun folderGrantUri(uri: String): String {
    val parsed = URI(uri)
    val parts = parsed.rawPath.orEmpty().split('/')
    val tree = parts.indexOf("tree")
    if (tree < 0 || tree + 1 >= parts.size) return uri
    return "${parsed.scheme}://${parsed.rawAuthority}/tree/${encodeDocumentId(decodeDocumentId(parts[tree + 1]))}"
}

/** A save folder roots at its document, or at its tree when no document is named. */
internal fun folderDocumentId(uri: String): String {
    val parts = URI(uri).rawPath.orEmpty().split('/')
    val document = parts.indexOf("document").takeIf { it >= 0 } ?: parts.indexOf("tree").takeIf { it >= 0 } ?: parts.indexOf("root")
    require(document >= 0 && document + 1 < parts.size)
    return decodeDocumentId(parts[document + 1])
}

internal fun folderTreeId(uri: String): String = folderDocumentId(folderGrantUri(uri))

internal fun folderDocumentUri(tree: String, documentId: String): String =
    "${folderGrantUri(tree)}/document/${encodeDocumentId(documentId)}"

/** A tree on [authority] rooted at [documentId], encoded as `DocumentsContract.buildTreeDocumentUri` encodes it. */
internal fun treeUri(authority: String, documentId: String): String = "content://$authority/tree/${encodeDocumentId(documentId)}"

/** How a folder reads to the user: its path on primary storage, `saves/Azahar`, or else its document id. */
internal fun folderPathLabel(uri: String): String = folderDocumentId(uri).let { id ->
    if (URI(uri).authority == "org.dolphinemu.dolphinemu.user" && id.trimEnd('/') == "root") app.foldcade.language.Copy.dolphinFiles
    else if (URI(uri).authority in setOf("aenu.aps3e.provider", "aenu.aps3e.premium.provider") && id.trimEnd('/').endsWith("/files/aps3e")) "aPS3e"
    else if (URI(uri).authority == "xendroid.compose.fork.DocumentsProvider" && id.trimEnd('/').endsWith("/files/compose")) "Xendroid+"
    else if (URI(uri).authority == app.foldcade.plugins.fractal.FractalPlayer.PROVIDER && id.trimEnd('/') == "root") "Fractal"
    else if (UnleashedRecompPlayer.isGameRoot(uri)) UnleashedRecompPlayer.GAME_FILES
    else if (isHokkaidoTree(uri)) app.foldcade.plugins.hokkaido.HokkaidoPlayer.DISPLAY_NAME
    else if (isDataBridge(uri)) bridgeLabel(dataPackage(id)) ?: id.removePrefix("primary:")
    else if (id.startsWith("primary:")) id.removePrefix("primary:").ifEmpty { "/" } else id
}

/** A folder on Android's own storage by its document id (`primary:ROMs`, `1A2B-3C4D:roms`), where a picker can open. */
internal fun storageFolderDocument(documentId: String): String =
    "content://${SharedPaths.EXTERNAL_STORAGE_AUTHORITY}/document/${encodeDocumentId(documentId)}"

internal fun primaryFolderDocument(path: String): String =
    "content://com.android.externalstorage.documents/document/${encodeDocumentId("primary:$path")}"

/** Document ids contain a volume and path segments; a name prefix alone is not an ancestor. */
internal fun containsFolder(parent: String, child: String): Boolean {
    if (parent.substringBefore(':') != child.substringBefore(':')) return false
    val path = parent.substringAfter(':', "").trimEnd('/')
    val below = child.substringAfter(':', "").trimEnd('/')
    return path.isEmpty() || below == path || below.startsWith("$path/")
}

private fun decodeDocumentId(value: String): String = URLDecoder.decode(value.replace("+", "%2B"), "UTF-8")
/** As Android's `Uri.encode`, which leaves `!'()*~` as they are, so a rebuilt tree URI matches the grant's. */
private fun encodeDocumentId(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    .replace("%21", "!").replace("%27", "'").replace("%28", "(").replace("%29", ")").replace("%7E", "~")

/**
 * How Android's picker meets a save folder: [suggested] in a provider other than shared storage
 * is the player's own files, which the picker shows alone, so only Allow is left. Otherwise
 * [opensThere] says the picker opens on the folder itself.
 */
internal fun saveFolderPickOf(suggested: String?, opensThere: Boolean): app.foldcade.language.FolderPick {
    val authority = suggested?.takeIf { it.startsWith("content://") }?.removePrefix("content://")?.substringBefore('/')
    return when {
        authority != null && authority != SharedPaths.EXTERNAL_STORAGE_AUTHORITY -> app.foldcade.language.FolderPick.OwnProvider
        opensThere -> app.foldcade.language.FolderPick.OpensThere
        else -> app.foldcade.language.FolderPick.Browse
    }
}

/** Canonical identity shared by SAF and Foldcade's all-files alias. */
internal fun storageIdentity(uri: String, packageName: String? = null): String = try {
    if (!uri.startsWith("content:")) {
        val path = uri.removePrefix("file://").removePrefix("/storage/emulated/0/").removePrefix("/sdcard/")
        if (path != uri) "primary:${path.trimEnd('/')}" else uri
    } else {
        val parsed = URI(uri)
        val id = folderDocumentId(uri).trimEnd('/')
        if (isDataBridge(uri) || parsed.authority == SharedPaths.EXTERNAL_STORAGE_AUTHORITY || packageName != null && parsed.authority == packageName + SharedStorageProvider.AUTHORITY_SUFFIX)
            id.substringBefore(':').lowercase(java.util.Locale.ROOT) + ":" + id.substringAfter(':', "")
        else "${parsed.authority}:$id"
    }
} catch (_: Exception) { uri }
