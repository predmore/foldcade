package app.foldcade

import app.foldcade.api.plugin.SaveFolderHolder
import app.foldcade.api.plugin.Player
import app.foldcade.plugins.duckstation.DuckStationPlayer
import app.foldcade.plugins.eden.EdenPlayer
import app.foldcade.plugins.fractal.FractalPlayer
import app.foldcade.plugins.ppsspp.PpssppPlayer

/** Both apps save their own settings alongside SAVEDATA. A tree can have only one owner. */
internal fun memoryStickOwner(player: Player?, uri: String, appPackage: String, stored: (String) -> String?): String? {
    if (player !is PpssppPlayer) return null
    val other = if (player.duo) PpssppPlayer.STOCK_ID else PpssppPlayer.DUO_ID
    val folder = stored(other) ?: return null
    return other.takeIf { storageIdentity(folder, appPackage).equals(storageIdentity(uri, appPackage), ignoreCase = true) }
}

internal fun savePlaceId(path: String) = if (':' in path.substringBefore('/')) path else "primary:$path"

internal data class SaveFolderGrant(val uri: String, val read: Boolean, val write: Boolean, val allFiles: Boolean = false,
    val bridgePackages: Set<String> = emptySet()) {
    val bridge get() = bridgePackages.isNotEmpty()
    fun serves(id: String) = containsFolder(folderTreeId(uri), id) && dataPackage(id) in bridgePackages
}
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
    /** A grant can stop working without disappearing from Android's list. Try every
     * held route to this exact location before asking for access again. */
    fun alternate(player: Player, holder: SaveFolderHolder, stored: String, lostGrant: Boolean = false): String? {
        // Fractal can point root at a custom folder. Only a reinstall resets it to the default.
        val id = if (lostGrant && player is FractalPlayer && providerSaveRootPackage(player, stored) != null)
            bridgePlace(player, FractalPlayer.PACKAGE) else saveLocation(player, stored)
        if (dataPackage(id) !in player.packageNames) return null
        return grants.asSequence().filter { it.read && it.write && !it.allFiles }
            .sortedBy { it.bridge }.mapNotNull { grant ->
                when {
                    grant.bridge && grant.serves(id) -> folderDocumentUri(grant.uri, id)
                    java.net.URI(grant.uri).authority == SharedPaths.EXTERNAL_STORAGE_AUTHORITY &&
                        containsFolder(folderTreeId(grant.uri), id) -> folderDocumentUri(grant.uri, id)
                    !grant.bridge && saveLocation(player, grant.uri) == id -> folderDocumentUri(grant.uri, folderTreeId(grant.uri))
                    else -> null
                }
            }.firstOrNull { it != stored && isDirectory(it) && fits(holder, it) }
    }

    // A broad SAF tree may hide Android/data. Require a real directory through either route.
    private fun existing(id: String): String? {
        val preferred = reachable(id)
        return preferred?.takeIf(isDirectory) ?: grants.firstOrNull {
            it.read && it.write && it.serves(id) && preferred?.let(::isDataBridge) != true
        }?.let { folderDocumentUri(it.uri, id) }?.takeIf(isDirectory)
    }

    /** The emulator identified one place, including its own files where it needs no SAF grant. */
    fun findActive(holder: SaveFolderHolder, location: ActiveSaveLocation): SaveFolderFind {
        val id = location.id ?: return SaveFolderFind(null, null, emptyList())
        val uri = existing(id)?.takeIf { fits(holder, it) }
        val start = storageFolderDocument(id)
        return SaveFolderFind(uri, start, listOfNotNull(uri), start)
    }

    fun find(holder: SaveFolderHolder, player: Player? = holder as? Player): SaveFolderFind {
        val places = holder.saveFolderPlaces.distinct().map { path ->
            val id = savePlaceId(path)
            val uri = existing(id)
            val exists = uri != null
            val inPlayer = !id.startsWith(APP_DATA_ID) && playerGrant(id)
            val onDisk = exists || id.startsWith("primary:") && placeExists(id.removePrefix("primary:"))
            Place(id, uri, onDisk, uri != null && fits(holder, uri) && (!holder.saveFolderPickedInPlayer || inPlayer), inPlayer)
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
                it.read && it.write && !it.bridge &&
                    (java.net.URI(it.uri).authority == java.net.URI(suggested).authority &&
                        folderTreeId(it.uri).trimEnd('/') == folderDocumentId(suggested).trimEnd('/') ||
                        player != null && player.checksProviderSaveRoot && providerSaveRootPackage(player, it.uri)?.let { pkg ->
                            grants.any { grant -> pkg in grant.bridgePackages }
                        } == true)
            }
                // Dolphin's picker returns root/ although its root hint is root.
                // Keep the actual granted id in the document URI.
                .map { folderDocumentUri(it.uri, folderTreeId(it.uri)) }
                .distinct().singleOrNull()?.takeIf { isDirectory(it) && fits(holder, it) }
        }
        // Provider roots are aliases of the same place. A working provider wins over
        // its bridge alias, but a different package or shared copy is still ambiguous.
        val bridged = if (player != null && (player.checksProviderSaveRoot || player is EdenPlayer)) {
            player.packageNames.mapNotNull { pkg ->
                val id = bridgePlace(player, pkg)
                if (player is EdenPlayer && id.removePrefix("primary:") !in holder.saveFolderPlaces ||
                    provider != null && saveLocation(player, provider) == id ||
                    player is FractalPlayer && grants.any { !it.bridge && providerSaveRootPackage(player, it.uri) == pkg } ||
                    counting.any { it.path == id }) return@mapNotNull null
                grants.firstOrNull { it.serves(id) && it.read && it.write }?.let { folderDocumentUri(it.uri, id) }
                    ?.takeIf { isDirectory(it) && fits(holder, it) }
            }
        } else emptyList()
        val selected = (counting.singleOrNull() ?: counting.filter { it.inPlayer }.singleOrNull())?.takeIf { playerHasOne }
        val candidates = (counting.mapNotNull { it.uri } + listOfNotNull(provider) + bridged).distinct()
        val chosen = when {
            bridged.isNotEmpty() -> candidates.singleOrNull()
            provider != null -> provider.takeIf { counting.isEmpty() }
            else -> selected?.uri
        }
        fun Place.pickerStart() = path.takeUnless { it.startsWith(APP_DATA_ID) }?.let(::storageFolderDocument)
        val start = (counting.firstOrNull() ?: places.firstOrNull { it.exists })?.pickerStart()
        return SaveFolderFind(
            chosen,
            start ?: holder.suggestedSaveFolder ?: places.firstOrNull()?.pickerStart(),
            candidates,
            start,
        )
    }

    fun reachable(documentId: String): String? = reachable(documentId, requireWrite = true)

    fun readable(documentId: String): String? = reachable(documentId, requireWrite = false)

    private fun reachable(documentId: String, requireWrite: Boolean): String? = grants.asSequence()
        .filter { it.read && (!requireWrite || it.write) && (!it.bridge || it.serves(documentId)) && containsFolder(folderTreeId(it.uri), documentId) }
        .minWithOrNull(compareBy<SaveFolderGrant> { it.allFiles }.thenBy { it.bridge }.thenByDescending { folderTreeId(it.uri).length })
        ?.let { if (folderTreeId(it.uri) == documentId) folderGrantUri(it.uri) else folderDocumentUri(it.uri, documentId) }

    fun fits(holder: SaveFolderHolder, uri: String): Boolean = holder.saveFolderMarkers.isEmpty() ||
        childNames(uri)?.any { name ->
            holder.saveFolderMarkers.any { it.equals(name, ignoreCase = true) } ||
                // Neither bios nor memcards has to exist before the first restore.
                holder is DuckStationPlayer && name == "settings.ini" && isDataBridge(uri) &&
                    folderDocumentId(uri) == folderDocumentId(DuckStationPlayer.DATA_FOLDER)
        } == true

    /** A broad pick can contain a known place or one unambiguous child with the player's markers. */
    fun narrow(holder: SaveFolderHolder, picked: String): String? {
        if (holder.saveFolderMarkers.isNotEmpty() && fits(holder, picked)) return picked
        val inside = SaveFolderFinder(listOf(SaveFolderGrant(picked, true, true)), isDirectory, childNames, playerGrant, placeExists)
        val contained = object : SaveFolderHolder by holder {
            override val saveFolderPlaces = holder.saveFolderPlaces.filter { containsFolder(folderDocumentId(picked), savePlaceId(it)) }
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

internal data class SaveBinding(val saved: SavedSaveFolder?, val active: String?)

/** Keep a valid choice when its temporary route conflicts. If only the route is usable,
 * record it as discovered so probes and the other player see the folder we bind. */
internal fun SaveBinding.checkMemoryStick(player: Player, previous: SavedSaveFolder?, appPackage: String,
    stored: (String) -> String?): SaveBinding {
    if (player !is PpssppPlayer) return this
    fun owned(uri: String) = memoryStickOwner(player, uri, appPackage, stored) != null
    val live = active?.takeUnless(::owned)
    if (saved == null || !owned(saved.uri)) return SaveBinding(saved, live)
    val replacement = previous?.takeUnless { owned(it.uri) } ?: live?.let { SavedSaveFolder(it, found = true) }
    return SaveBinding(replacement, live)
}

/** A momentary I/O failure can change the route for this operation, never the stored choice.
 * A lost grant can be healed permanently only to the same location on the bridge. */
internal fun SaveFolderFinder.binding(player: Player, holder: SaveFolderHolder, saved: SavedSaveFolder?,
    discover: () -> String?, held: (String) -> Boolean, reachable: (String) -> Boolean, heal: Boolean,
    active: ActiveSaveLocation? = null, appPackage: String? = null): SaveBinding {
    fun detected(): SaveBinding {
        val next = detectedSaveFolder(saved, discover)
        return SaveBinding(next, next?.uri)
    }
    if (saved == null) return detected()
    // Only full discovery can retire a found folder without a new configured location.
    if (saved.found && active != null && (heal || active.id != null) &&
        storageIdentity(saved.uri, appPackage) != active.identity) return detected()
    val granted = held(saved.uri)
    if (granted && reachable(saved.uri)) return SaveBinding(saved, saved.uri)
    val replacement = alternate(player, holder, saved.uri, lostGrant = heal && !granted)
    if (heal && saved.found && replacement == null) return detected()
    val next = if (heal && !granted && replacement != null && isDataBridge(replacement))
        SavedSaveFolder(replacement, true) else saved
    return SaveBinding(next, replacement ?: saved.uri.takeIf { granted })
}
