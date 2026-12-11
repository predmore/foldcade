package app.foldcade.localfolder

import java.io.ByteArrayOutputStream
import java.util.ArrayDeque
import java.util.Locale

/**
 * One document in a SAF tree.
 * [documentUri] is the document URI, [displayName] is DISPLAY_NAME,
 * and [mimeType] is MIME_TYPE.
 * [text] is a playlist body the caller already read. Other files leave it null.
 * [sizeBytes] and [lastModifiedMillis] reflect the provider's optional file metadata.
 */
data class FolderEntry(
    val documentUri: String,
    val displayName: String,
    val mimeType: String,
    val text: String? = null,
    /** A picked tree root, including roots below a synthetic forest. */
    val isScanRoot: Boolean = false,
    val sizeBytes: Long? = null,
    val lastModifiedMillis: Long? = null,
    val xbox360PackageHeader: Xbox360PackageHeader? = null,
)

/** `DocumentsContract.Document.MIME_TYPE_DIR`. */
const val DOCUMENT_DIRECTORY_MIME: String = "vnd.android.document/directory"

fun FolderEntry.isDirectory(): Boolean =
    mimeType == DOCUMENT_DIRECTORY_MIME || mimeType == "inode/directory"

/**
 * A game file found in the tree.
 * [documentUri] is the local-folder remote key.
 * [title] is the file name without its extension or its No-Intro tags.
 * [fileName] keeps the whole name, tags and extension included.
 * [folderName] is the display name of the directory that contains the file.
 * The hero uses it as the short text. A file with no containing directory has none.
 */
data class FolderGame(
    val documentUri: String,
    val fileName: String,
    val title: String,
    val platformId: String,
    val folderName: String = "",
    /** The name exactly as the folder lists it, spaces included, which a player names its save after. */
    val displayName: String = fileName,
    /** Path below the nearest system folder, including subdirectories and the ROM extension. */
    val relativePath: String = fileName,
    /** The actual system directory, never inferred from an opaque document id. */
    val systemUri: String = "",
    /** File version hints for caching loose N64 ROM digests. */
    val sizeBytes: Long? = null,
    val lastModifiedMillis: Long? = null,
)

data class FolderScan(
    val games: List<FolderGame>,
    val platforms: List<FolderPlatform>,
    val cancelled: Boolean = false,
    val steamShortcuts: List<SteamShortcut> = emptyList(),
    /** Media directories and gamelists to read after publishing the game list. */
    val mediaSources: List<FolderMediaSource> = emptyList(),
    val mediaSystems: List<FolderMediaSystem> = emptyList(),
    /** File sets proven by the scan. A missing set is never safe to remove. */
    val removalFiles: Map<String, List<String>> = emptyMap(),
    val knownFiles: Map<String, List<String>> = emptyMap(),
    /** Hidden files a removal left (see [LOCAL_REMOVAL_PREFIX]). They are never games. */
    val removalLeftovers: List<LocalRemovalLeftover> = emptyList(),
)

/**
 * A store export file (`.steam`, `.epic`, `.gog`, `.amazon`, `.pcgame`): the convention frontends such as Cocoon, Daijishou, and
 * ES-DE read, and GameNative and DroidDeck export. The body is the game id.
 * The file name is the game's name, with `_` where the store name had a `:`.
 * The shell plays these through GameNative, or Steam exports through DroidDeck.
 *
 * [gameId] is canonical decimal: a Steam app id, or the 64-bit id Steam gives a
 * game added outside Steam, which only DroidDeck writes. [fromDroidDeck] is true
 * when the file sits beside [DROIDDECK_INVENTORY], so DroidDeck's game-file sync wrote it.
 */
data class SteamShortcut(
    val documentUri: String,
    val title: String,
    val gameId: String,
    val fromDroidDeck: Boolean = false,
    val gameSource: String = "STEAM",
) {
    /** [gameId] as a Steam app id. Null for an id too large to be one. */
    val appId: Int? get() = gameId.toIntOrNull()
}

/**
 * The inventory DroidDeck's game-file sync keeps in the folder it writes,
 * from DroidDeck `GameFiles.INVENTORY`.
 */
const val DROIDDECK_INVENTORY: String = ".droiddeck-sync.json"

/**
 * The store export in [entry], or null when it has no supported store and game id.
 * The id is the first run of digits, without leading zeros, up to the largest unsigned 64-bit value.
 */
fun steamShortcutOf(entry: FolderEntry, fromDroidDeck: Boolean = false): SteamShortcut? {
    val name = entry.displayName.trim()
    val extension = fileExtension(name) ?: return null
    val source = gameNativeExportSource(extension) ?: return null
    if (source != "STEAM") {
        val id = entry.text?.trim()?.toIntOrNull()?.takeIf { it > 0 } ?: return null
        val title = titleFromFileName(name).replace("_ ", ": ").trim().ifEmpty { return null }
        return SteamShortcut(entry.documentUri, title, id.toString(), gameSource = source)
    }
    val digits = Regex("""\d+""").find(entry.text.orEmpty())?.value?.trimStart('0') ?: return null
    val gameId = digits.takeIf { it.isNotEmpty() && it.length <= 20 && it.toULongOrNull() != null } ?: return null
    val title = titleFromFileName(name).replace("_ ", ": ").trim().ifEmpty { return null }
    return SteamShortcut(documentUri = entry.documentUri, title = title, gameId = gameId, fromDroidDeck = fromDroidDeck)
}

/**
 * Upstream FrontendSyncManager.extensionFor + syncGame: decimal Int body, store in
 * extension. CUSTOM_GAME uses .pcgame. No path or executable belongs in these files.
 * https://github.com/utkarshdalal/GameNative/blob/a2a121bb477070026fed8f6ee66f8d3e8b350971/app/src/main/java/app/gamenative/sync/FrontendSyncManager.kt#L107-L114
 */
fun gameNativeExportSource(extension: String): String? = when (extension.lowercase(Locale.ROOT)) {
    "steam" -> "STEAM"
    "epic" -> "EPIC"
    "gog" -> "GOG"
    "amazon" -> "AMAZON"
    "pcgame" -> "CUSTOM_GAME"
    else -> null
}

/**
 * Walk a SAF-style document tree and classify game files.
 *
 * [childrenOf] lists the documents directly inside a directory, the same
 * shape as a SAF children query. [isCancelled] stops the walk before the
 * next document. Games already recorded stay in the result, and
 * [FolderScan.cancelled] is true.
 *
 * The nearest platform folder wins for extensions that folder accepts,
 * including zip and 7z. A unique extension still classifies a file that
 * was filed under a different platform. Identity is the document URI.
 * This function does not read a filesystem path.
 *
 * An .m3u whose folder accepts it is the game. Files named in
 * [FolderEntry.text] are left out. A missing body leaves those files in place.
 */
fun scanFolderTree(
    root: FolderEntry,
    isCancelled: () -> Boolean = { false },
    childrenOf: (FolderEntry) -> List<FolderEntry>,
): FolderScan {
    val found = LinkedHashMap<String, FolderGame>()
    val folderGames = HashSet<String>()
    val steam = LinkedHashMap<String, SteamShortcut>()
    val playlists = LinkedHashMap<String, String>()
    val descriptors = LinkedHashMap<String, FolderEntry>()
    val parentOf = HashMap<String, String>()
    val childrenByParent = HashMap<String, List<ChildRef>>()
    val mediaSources = ArrayList<FolderMediaSource>()
    val mediaSystems = LinkedHashMap<Pair<String, String>, FolderMediaSystem>()
    val seen = HashSet<String>()
    val leftovers = LinkedHashMap<String, LocalRemovalLeftover>()
    val stack = ArrayDeque<Frame>()
    stack.addLast(Frame(root, folderPlatform = null, folderName = "", droidDeckFolder = false, parent = null, system = null, relativePath = ""))
    var cancelled = false

    while (stack.isNotEmpty()) {
        if (isCancelled()) {
            cancelled = true
            break
        }
        val frame = stack.removeLast()
        val uri = frame.entry.documentUri.trim()
        if (uri.isEmpty() || !seen.add(uri)) continue

        if (frame.entry.isDirectory()) {
            val name = frame.entry.displayName.lowercase(Locale.ROOT)
            val scanRoot = frame.parent == null || frame.entry.isScanRoot
            val sourceKind = when {
                name == "downloaded_media" -> MediaSourceKind.DownloadedMedia
                name == "gamelists" -> MediaSourceKind.Gamelists
                !scanRoot && name == "media" -> MediaSourceKind.Media
                !scanRoot && mediaRole(name) != null -> MediaSourceKind.Role
                else -> null
            }
            if (sourceKind != null) {
                mediaSources += FolderMediaSource(frame.entry, sourceKind, frame.folderPlatform?.id,
                    frame.system ?: frame.parent, frame.relativePath.substringBeforeLast('/', ""))
                continue
            }
            if (!scanRoot && (name in IGNORED_MEDIA_FOLDERS || isSkippedFolder(frame.entry.displayName))) continue
            // ES-DE's data directories can contain theme/demo ROM-shaped assets.
            if (frame.parent?.displayName.equals("ES-DE", ignoreCase = true) && name in ES_DE_DATA_FOLDERS) continue
            // A Switch 2 dump in a Switch 2 folder (see below) is read before the folder's name: there its own name never
            // makes it another platform's folder, and a game folder named DS is still a Switch 2 game.
            val inSwitch2 = frame.folderPlatform?.id == NINTENDO_SWITCH_2_PLATFORM_ID
            val listing = if (inSwitch2) childrenOf(frame.entry) else null
            val inSwitch2Dump = listing?.let { list -> switch2Dump(list.filterNot { it.displayName.startsWith(LOCAL_REMOVAL_PREFIX) }, childrenOf) }
            val detected = if (inSwitch2Dump != null) null else platformFromFolderName(frame.entry.displayName)
            val folderPlatform = detected ?: frame.folderPlatform
            val system = if (detected != null) frame.entry else frame.system
            val relative = if (detected != null) "" else frame.relativePath
            if (system != null && folderPlatform != null) {
                mediaSystems[folderPlatform.id to system.documentUri] = FolderMediaSystem(folderPlatform.id, system)
            }
            val xbox360 = folderPlatform?.id == XBOX_360 && system != null && relative.isNotEmpty()
            // A Games on Demand or arcade package's data folder belongs to the package beside it.
            if (xbox360 && name.endsWith(".data") && xbox360PackagePlace(relative) != null) continue
            // A failed cleanup or interrupted removal can leave hidden holding files behind. Storage lists them.
            val (held, all) = (listing ?: childrenOf(frame.entry)).partition { it.displayName.startsWith(LOCAL_REMOVAL_PREFIX) }
            var children = all
            // A Wii U game kept as folders is one game, started from its .rpx, wherever it is. Nothing in it is another game,
            // and an update or add-on dumped the same way is none. The scan root is a folder of games, never one itself.
            if (frame.parent != null && !frame.entry.isScanRoot) {
                when (val wiiU = wiiUFolder(children, childrenOf)) {
                    WiiUFolder.NotOne -> Unit
                    WiiUFolder.AddOn -> continue
                    is WiiUFolder.Game -> {
                        // Below the system folder, as a file's is; a game folder that is the system folder itself has none.
                        val base = when {
                            system == null -> "${frame.entry.displayName}/"
                            relative.isNotEmpty() -> "$relative/"
                            else -> ""
                        }
                        val game = FolderGame(wiiU.rpx.documentUri.trim(), wiiU.rpx.displayName.trim(),
                            wiiU.title ?: titleFromStem(frame.entry.displayName.trim()), WII_U, frame.folderName,
                            displayName = wiiU.rpx.displayName, relativePath = "$base${wiiU.code.displayName}/${wiiU.rpx.displayName}",
                            systemUri = (system ?: frame.parent).documentUri)
                        found.putIfAbsent(game.documentUri, game)
                        folderGames.add(game.documentUri)
                        mediaSystems.putIfAbsent(WII_U to game.systemUri, FolderMediaSystem(WII_U, system ?: frame.parent))
                        continue
                    }
                }
            }
            // A Switch 2 game dumped as folders, in any folder scanned, the scan root too: its base and updates are the
            // game, so nothing in them is another one, and anything beside them is walked as usual. It's one game, started
            // from its main.npdm, only inside a Switch 2 folder, since a Switch game's executable looks the same. The folder
            // that makes a Switch 2 folder, or the scan root, is never one game itself: it would hide every game beside it.
            val dump = inSwitch2Dump ?: if (inSwitch2) null else switch2Dump(children, childrenOf)
            if (dump != null) {
                if (inSwitch2 && system != null) {
                    val game = FolderGame(dump.start.documentUri.trim(), dump.start.displayName.trim(),
                        titleFromStem(frame.entry.displayName.trim()), NINTENDO_SWITCH_2_PLATFORM_ID, frame.folderName,
                        displayName = dump.start.displayName,
                        relativePath = "$relative/${dump.base.displayName}/${dump.exefs.displayName}/${dump.start.displayName}",
                        systemUri = system.documentUri)
                    found.putIfAbsent(game.documentUri, game)
                    folderGames.add(game.documentUri)
                }
                children = children.filterNot { it.isDirectory() && it.displayName.trim().lowercase(Locale.ROOT) in SWITCH_2_DUMP_PARTS }
            }
            if (xbox360 && system != null) {
                // An extracted game is its folder, started by its default.xex. Nothing in it is another game.
                val executable = children.firstOrNull {
                    !it.isDirectory() && it.documentUri.isNotBlank() && it.displayName.trim().equals("default.xex", ignoreCase = true)
                }
                if (executable != null) {
                    val game = xbox360FolderGame(executable, titleFromStem(frame.entry.displayName.trim()),
                        frame.folderName, "$relative/${executable.displayName}", system)
                    found.putIfAbsent(game.documentUri, game)
                    folderGames.add(game.documentUri)
                    continue
                }
            }
            for (file in held) {
                if (!file.isDirectory() && file.documentUri.isNotBlank()) {
                    leftovers.putIfAbsent(storageDocumentKey(file.documentUri.trim()),
                        LocalRemovalLeftover(file, frame.entry.displayName, storageDocumentKey(uri)))
                }
            }
            val listed = ArrayList<ChildRef>(children.size)
            for (child in children) {
                val childUri = child.documentUri.trim()
                if (childUri.isEmpty()) continue
                listed += ChildRef(childUri, child.displayName.trim(), child.isDirectory())
                parentOf.putIfAbsent(childUri, uri)
            }
            childrenByParent[uri] = listed
            val containing = frame.entry.displayName
            val droidDeck = listed.any { !it.directory && it.name == DROIDDECK_INVENTORY }
            for (index in children.lastIndex downTo 0) {
                val child = children[index]
                stack.addLast(Frame(child, folderPlatform, containing, droidDeck, frame.entry, system,
                    if (system == null || relative.isEmpty()) child.displayName else "$relative/${child.displayName}"))
            }
        } else {
            if (frame.folderPlatform?.id == XBOX_360 && frame.system != null &&
                isXbox360PackageCandidate(frame.entry.displayName.trim(), frame.folderName)) {
                // A Games on Demand or arcade game is its title's folder, started by its package's header file.
                val place = xbox360PackagePlace(frame.relativePath)
                val header = frame.entry.xbox360PackageHeader
                if (place != null && header?.hasPackageMagic() == true) {
                    val title = header.displayName() ?: place.above?.let { titleFromStem(it.trim()) }?.ifEmpty { null } ?: place.titleId
                    val parts = frame.relativePath.split('/')
                    // The folder that holds the game's own top folder, as a file's is the one that holds it.
                    val holder = parts.getOrNull(parts.size - if (place.above != null) 5 else 4) ?: frame.system.displayName
                    val game = xbox360FolderGame(frame.entry, title, holder, frame.relativePath, frame.system)
                    found.putIfAbsent(uri, game)
                    folderGames.add(uri)
                }
                continue
            }
            val shortcut = steamShortcutOf(frame.entry, frame.droidDeckFolder)
            if (shortcut != null) {
                steam.putIfAbsent(uri, shortcut)
                continue
            }
            if (frame.entry.displayName.equals("gamelist.xml", ignoreCase = true)) {
                mediaSources += FolderMediaSource(frame.entry, MediaSourceKind.Gamelist, frame.folderPlatform?.id,
                    frame.system ?: frame.parent, frame.relativePath.substringBeforeLast('/', ""))
                continue
            }
            val game = toGame(frame.entry, uri, frame.folderPlatform, frame.folderName)?.copy(
                relativePath = if (frame.system == null) frame.entry.displayName else frame.relativePath,
                systemUri = (frame.system ?: frame.parent)?.documentUri.orEmpty(),
            ) ?: continue
            val system = frame.system ?: frame.parent
            if (system != null) mediaSystems[game.platformId to system.documentUri] = FolderMediaSystem(game.platformId, system)
            if (found.putIfAbsent(game.documentUri, game) != null) continue
            if (fileExtension(game.fileName) in SHEETS) descriptors[uri] = frame.entry
            val body = frame.entry.text
            if (fileExtension(game.fileName) == "m3u" && !body.isNullOrBlank()) {
                playlists[game.documentUri] = body
            }
        }
    }

    val sets = if (cancelled) emptyMap() else removalSets(found.keys, descriptors, parentOf, childrenByParent)
    if (!cancelled) hideListedDiscs(found, playlists, parentOf, childrenByParent)
    val tracks = sets.filterKeys { fileExtension(descriptors[it]?.displayName.orEmpty()) == "cue" }
        .values.flatMapTo(HashSet()) { it.drop(1) }
    val rows = found.keys - tracks
    val shared = sets.filterKeys { it in rows }.values.flatten().groupingBy(::storageDocumentKey).eachCount()
    val unresolved = descriptors.keys - sets.keys
    val uncertainTrees = unresolved.mapTo(HashSet()) { it.substringBefore("/document/") }
    val removal = sets.filter { (uri, files) ->
        val disc = fileExtension(found[uri]?.fileName.orEmpty()) in DISC_FILES
        uri in rows && uri !in folderGames && files.none { shared.getValue(storageDocumentKey(it)) > 1 } &&
            !(uri.substringBefore("/document/") in uncertainTrees && (disc || files.size > 1))
    }
    return finish(found.values, cancelled).copy(
        steamShortcuts = steam.values.sortedBy { it.title.lowercase(Locale.ROOT) },
        mediaSources = mediaSources,
        mediaSystems = mediaSystems.values.toList(),
        removalFiles = removal,
        // A folder game's document only starts it. Its files are unknown, so Storage measures and removes none.
        knownFiles = rows.associateWith { if (it in folderGames) emptyList() else sets[it] ?: listOf(it) },
        removalLeftovers = leftovers.values.toList(),
    )
}

private const val XBOX_360 = "xbox360"
private const val WII_U = "wiiu"

/**
 * An Xbox 360 game that is a whole folder: an extracted game's `default.xex`, or a Games on
 * Demand or arcade package's header file. [entry] only starts it. Its other files are not
 * listed, so it has no file set to remove, see [FolderScan.removalFiles].
 */
private fun xbox360FolderGame(entry: FolderEntry, title: String, holder: String, relative: String, system: FolderEntry): FolderGame =
    FolderGame(entry.documentUri.trim(), entry.displayName.trim(), title, XBOX_360, holder,
        displayName = entry.displayName, relativePath = relative, systemUri = system.documentUri)

private class Frame(
    val entry: FolderEntry,
    val folderPlatform: FolderPlatform?,
    val folderName: String,
    /** The containing directory holds [DROIDDECK_INVENTORY]. */
    val droidDeckFolder: Boolean,
    val parent: FolderEntry?,
    val system: FolderEntry?,
    val relativePath: String,
)

private class ChildRef(
    val uri: String,
    val name: String,
    val directory: Boolean,
)

private val ES_DE_DATA_FOLDERS = setOf("themes", "custom_systems", "collections", "resources", "scripts", "screensavers", "settings")

private val SKIPPED_FOLDERS: Set<String> = setOf(
    "bios",
    "firmware",
    "saves",
    "save",
    "states",
    "state",
    "savestates",
    "save states",
    "cheats",
    "artwork",
    "covers",
    "media",
    "thumbnails",
)

private fun isSkippedFolder(name: String): Boolean =
    normalizeFolderName(name) in SKIPPED_FOLDERS

private fun toGame(
    entry: FolderEntry,
    uri: String,
    folder: FolderPlatform?,
    folderName: String,
): FolderGame? {
    val name = entry.displayName.trim()
    if (name.isEmpty() || name.startsWith('.')) return null
    val extension = fileExtension(name) ?: return null
    if (extension == "md" && normalizeFolderName(fileStem(name)) in DOC_STEMS) {
        return null
    }
    val platform = resolvePlatform(extension, folder) ?: return null
    val hashable = supportsRomIdentity(platform.id, extension)
    return FolderGame(
        documentUri = uri,
        fileName = name,
        title = titleFromFileName(name),
        platformId = platform.id,
        folderName = folderName,
        displayName = entry.displayName,
        sizeBytes = entry.sizeBytes.takeIf { hashable },
        lastModifiedMillis = entry.lastModifiedMillis.takeIf { hashable },
    )
}

/** Two grants can name the same document. A file set must belong to a single row. */
private fun storageDocumentKey(uri: String): String =
    if ("/document/" in uri) uri.substringBefore("/tree/") + "/document/" + uri.substringAfter("/document/") else uri

private val CUE_FILE = Regex("""^FILE\s+(?:"([^"]+)"|([^"\s]+))\s+\S+\s*$""", RegexOption.IGNORE_CASE)
private val DISC_FILES = setOf("cue", "m3u", "bin", "chd", "iso", "cso", "pbp", "img", "gdi", "ccd", "mds", "nrg", "rvz", "gcm")
private val UNSUPPORTED_SHEETS = setOf("gdi", "ccd", "mds")
private val SHEETS = UNSUPPORTED_SHEETS + setOf("cue", "m3u")
private val PLAYLIST_DISCS = DISC_FILES - UNSUPPORTED_SHEETS - "m3u"

private fun removalSets(
    games: Set<String>,
    descriptors: Map<String, FolderEntry>,
    parents: Map<String, String>,
    children: Map<String, List<ChildRef>>,
): Map<String, List<String>> {
    val names = children.values.flatten().associate { it.uri to it.name }
    fun resolve(uri: String, file: String): String? {
        val raw = file.trim()
        if (raw.startsWith('/') || raw.startsWith('\\') || ':' in raw) return null
        val parts = raw.split('/', '\\')
        // Destructive actions use exact paths within the descriptor's directory tree.
        if (parts.any { it.isEmpty() || it == "." || it == ".." }) return null
        var parent = parents[uri] ?: return null
        for ((index, part) in parts.withIndex()) {
            val match = children[parent].orEmpty().singleOrNull {
                it.directory == (index != parts.lastIndex) && it.name == part
            } ?: return null
            parent = match.uri
        }
        return parent
    }
    fun cue(uri: String): List<String>? {
        val text = descriptors[uri]?.text ?: return null
        val tracks = text.lines().map { it.trim().removePrefix("\uFEFF") }
            .filter { it.substringBefore(' ').substringBefore('\t').equals("FILE", ignoreCase = true) }
            .map { line ->
                val match = CUE_FILE.matchEntire(line) ?: return null
                val track = resolve(uri, match.groupValues[1].ifEmpty { match.groupValues[2] }) ?: return null
                if (fileExtension(names[track].orEmpty()) != "bin") return null
                track
            }.toList()
        return tracks.takeIf { it.isNotEmpty() }?.let { listOf(uri) + it.distinct() }
    }
    fun playlist(uri: String): List<String>? {
        val text = descriptors[uri]?.text ?: return null
        val files = mutableListOf(uri)
        for (line in text.lineSequence().map { it.trim().removePrefix("\uFEFF") }) {
            if (line.isEmpty() || line.startsWith('#')) continue
            val disc = resolve(uri, line.removeSurrounding("\"")) ?: return null
            val extension = fileExtension(names[disc].orEmpty())
            if (extension !in PLAYLIST_DISCS) return null
            if (extension == "cue") files += cue(disc) ?: return null else files += disc
        }
        return files.distinct().takeIf { it.size > 1 }
    }
    return games.mapNotNull { uri ->
        val files = when (fileExtension(names[uri].orEmpty())) {
            "cue" -> cue(uri)
            "m3u" -> playlist(uri)
            in UNSUPPORTED_SHEETS -> null
            else -> listOf(uri)
        }
        files?.let { uri to it }
    }.toMap()
}

private fun hideListedDiscs(
    found: MutableMap<String, FolderGame>,
    playlists: Map<String, String>,
    parentOf: Map<String, String>,
    childrenByParent: Map<String, List<ChildRef>>,
) {
    if (playlists.isEmpty()) return
    val hidden = HashSet<String>()
    for ((uri, text) in playlists) {
        val start = parentOf[uri] ?: continue
        for (segments in playlistPaths(text)) {
            val target = listedUri(start, segments, parentOf, childrenByParent) ?: continue
            if (target != uri) hidden += target
        }
    }
    for (uri in hidden) found.remove(uri)
}

/** Playlist lines, as path segments. Comments, blanks, and remote URLs are skipped. */
private fun playlistPaths(text: String): List<List<String>> {
    var body = text
    if (body.startsWith("\uFEFF")) body = body.substring(1)
    val paths = ArrayList<List<String>>()
    for (raw in body.lineSequence()) {
        val line = raw.trim()
        if (line.isEmpty() || line.startsWith("#")) continue
        val decoded = percentDecode(line.removeSurrounding("\"").removeSurrounding("'"))
        if ("://" in decoded) continue
        val segments = decoded.split('/', '\\')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "." }
        if (segments.isNotEmpty()) paths += segments
    }
    return paths
}

private fun percentDecode(raw: String): String {
    if ('%' !in raw) return raw
    val buffer = ByteArrayOutputStream(raw.length)
    var index = 0
    while (index < raw.length) {
        val current = raw[index]
        if (
            current == '%' &&
            index + 2 < raw.length &&
            isHex(raw[index + 1]) &&
            isHex(raw[index + 2])
        ) {
            buffer.write(raw.substring(index + 1, index + 3).toInt(16))
            index += 3
        } else {
            buffer.write(current.toString().toByteArray(Charsets.UTF_8))
            index += 1
        }
    }
    return buffer.toString(Charsets.UTF_8)
}

private fun isHex(char: Char): Boolean =
    char in '0'..'9' || char in 'a'..'f' || char in 'A'..'F'

/**
 * Document named by one playlist line, starting at the playlist's directory.
 * A relative walk wins. A line that leaves the tree through `..` matches nothing.
 * A line whose first folder is not a child matches the file name in that directory,
 * which covers a dumped absolute path.
 */
private fun listedUri(
    start: String,
    segments: List<String>,
    parentOf: Map<String, String>,
    childrenByParent: Map<String, List<ChildRef>>,
): String? {
    walkPlaylist(start, segments, parentOf, childrenByParent)?.let { return it }
    if (segments.any { it == ".." }) return null
    val children = childrenByParent[start].orEmpty()
    if (segments.size > 1 && matchChild(children, segments.first(), directory = true) != null) {
        return null
    }
    return matchChild(children, segments.last(), directory = false)?.uri
}

private fun walkPlaylist(
    start: String,
    segments: List<String>,
    parentOf: Map<String, String>,
    childrenByParent: Map<String, List<ChildRef>>,
): String? {
    var dir = start
    for (index in segments.indices) {
        val segment = segments[index]
        val last = index == segments.lastIndex
        if (segment == "..") {
            if (last) return null
            dir = parentOf[dir] ?: return null
            continue
        }
        val children = childrenByParent[dir].orEmpty()
        if (last) return matchChild(children, segment, directory = false)?.uri
        dir = matchChild(children, segment, directory = true)?.uri ?: return null
    }
    return null
}

private fun matchChild(children: List<ChildRef>, name: String, directory: Boolean): ChildRef? {
    val sameKind = children.filter { it.directory == directory }
    return sameKind.firstOrNull { it.name == name }
        ?: sameKind.firstOrNull { it.name.equals(name, ignoreCase = true) }
}

private fun finish(games: Collection<FolderGame>, cancelled: Boolean): FolderScan {
    val names = PlatformCatalog.byId.mapValues { (_, spec) -> spec.platform.name }
    val sorted = games.sortedWith(
        compareBy(
            { names.getValue(it.platformId).lowercase(Locale.ROOT) },
            { it.title.lowercase(Locale.ROOT) },
            { it.documentUri },
        ),
    )
    val platforms = sorted
        .map { it.platformId }
        .distinct()
        .map { PlatformCatalog.byId.getValue(it).platform }
        .sortedWith(compareBy({ it.name.lowercase(Locale.ROOT) }, { it.id }))
    return FolderScan(
        games = sorted,
        platforms = platforms,
        cancelled = cancelled,
    )
}
