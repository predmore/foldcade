package app.foldcade

import app.foldcade.api.plugin.SaveFolderHolder
import app.foldcade.plugins.recomp.UnleashedRecompPlayer

internal data class SaveFolderGrant(val uri: String, val read: Boolean, val write: Boolean, val allFiles: Boolean = false)
/** [placeStart] is a place that is there; [startingFolder] falls back to hints that may not be. */
internal data class SaveFolderFind(val folder: String?, val startingFolder: String?, val candidates: List<String>, val placeStart: String? = null)
internal data class SavedSaveFolder(val uri: String, val found: Boolean)

/** A chosen folder stays chosen. A found folder must still be reachable and unambiguous. */
internal fun detectedSaveFolder(saved: SavedSaveFolder?, find: () -> String?): SavedSaveFolder? {
    if (saved != null && !saved.found) return saved
    return find()?.let { if (it == saved?.uri) saved else SavedSaveFolder(it, found = true) }
}

/** Finds one reachable save folder without choosing between plausible copies. */
internal class SaveFolderFinder(
    private val grants: List<SaveFolderGrant>,
    private val isDirectory: (String) -> Boolean,
    private val childNames: (String) -> List<String>?,
    private val playerGrant: (String) -> Boolean,
    private val placeExists: (String) -> Boolean,
) {
    fun find(holder: SaveFolderHolder): SaveFolderFind {
        val places = holder.saveFolderPlaces.distinct().map { path ->
            val id = "primary:$path"
            val uri = reachable(id)
            val exists = uri?.let(isDirectory) == true
            val inPlayer = playerGrant(id)
            Place(path, uri, exists || placeExists(path), exists && fits(holder, uri!!) && (!holder.saveFolderPickedInPlayer || inPlayer), inPlayer)
        }
        val counting = places.filter { it.counts }
        // A player given two of its places keeps one of them, and its grants cannot say which.
        val playerHasOne = !holder.saveFolderPickedInPlayer || places.count { it.inPlayer } <= 1
        // An emulator's own DocumentsProvider may expose otherwise private app data.
        // Reuse only an already-held grant for its exact suggested root.
        val provider = holder.suggestedSaveFolder?.takeIf {
            java.net.URI(it).authority != "com.android.externalstorage.documents"
        }?.let { suggested ->
            grants.filter {
                it.read && it.write && if (holder is UnleashedRecompPlayer) UnleashedRecompPlayer.isGameRoot(it.uri)
                else java.net.URI(it.uri).authority == java.net.URI(suggested).authority &&
                    folderTreeId(it.uri).trimEnd('/') == folderDocumentId(suggested).trimEnd('/')
            }
                // Dolphin's picker returns root/ although its root hint is root.
                // Keep the actual granted id in the document URI.
                .map { folderDocumentUri(it.uri, folderTreeId(it.uri)) }
                .distinct().singleOrNull()?.takeIf { isDirectory(it) && fits(holder, it) }
        }
        val selected = (counting.singleOrNull() ?: counting.filter { it.inPlayer }.singleOrNull())?.takeIf { playerHasOne }
        val candidates = (counting.mapNotNull { it.uri } + listOfNotNull(provider)).distinct()
        val chosen = if (provider != null) provider.takeIf { counting.isEmpty() } else selected?.uri
        val start = (counting.firstOrNull() ?: places.firstOrNull { it.exists })?.let { primaryFolderDocument(it.path) }
        return SaveFolderFind(
            chosen,
            start ?: holder.suggestedSaveFolder ?: places.firstOrNull()?.let { primaryFolderDocument(it.path) },
            candidates,
            start,
        )
    }

    fun reachable(documentId: String): String? = reachable(documentId, requireWrite = true)

    fun readable(documentId: String): String? = reachable(documentId, requireWrite = false)

    private fun reachable(documentId: String, requireWrite: Boolean): String? = grants.asSequence()
        .filter { it.read && (!requireWrite || it.write) && containsFolder(folderTreeId(it.uri), documentId) }
        .minWithOrNull(compareBy<SaveFolderGrant> { it.allFiles }.thenByDescending { folderTreeId(it.uri).length })
        ?.let { if (folderTreeId(it.uri) == documentId) folderGrantUri(it.uri) else folderDocumentUri(it.uri, documentId) }

    fun fits(holder: SaveFolderHolder, uri: String): Boolean = holder.saveFolderMarkers.isEmpty() ||
        childNames(uri)?.any { name -> holder.saveFolderMarkers.any { it.equals(name, ignoreCase = true) } } == true

    /** A broad pick can contain a known place or one unambiguous child with the player's markers. */
    fun narrow(holder: SaveFolderHolder, picked: String): String? {
        if (holder.saveFolderMarkers.isNotEmpty() && fits(holder, picked)) return picked
        val inside = SaveFolderFinder(listOf(SaveFolderGrant(picked, true, true)), isDirectory, childNames, playerGrant, placeExists)
        val contained = object : SaveFolderHolder by holder {
            override val saveFolderPlaces = holder.saveFolderPlaces.filter { containsFolder(folderDocumentId(picked), "primary:$it") }
        }
        val result = inside.find(contained)
        if (result.folder != null) return result.folder
        if (result.candidates.isNotEmpty()) return null
        if (holder.saveFolderMarkers.isNotEmpty()) {
            val id = folderDocumentId(picked)
            return childNames(picked).orEmpty().map { folderDocumentUri(picked, if (id.endsWith(':')) "$id$it" else "$id/$it") }
                .filter { isDirectory(it) && fits(holder, it) && (!holder.saveFolderPickedInPlayer || playerGrant(folderDocumentId(it))) }
                .singleOrNull()
        }
        return picked
    }

    private data class Place(val path: String, val uri: String?, val exists: Boolean, val counts: Boolean, val inPlayer: Boolean)
}
