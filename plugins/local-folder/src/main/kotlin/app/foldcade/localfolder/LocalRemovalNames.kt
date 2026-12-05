package app.foldcade.localfolder

import java.util.Locale
import java.util.UUID

/**
 * A multi-file removal hides every file under a holding name, `.foldcade-remove-<operation>-<name>`,
 * before it deletes any. The name alone never says the removal went through: the host keeps that
 * record itself (see `removeFiles`' commit). A hidden file the record doesn't name exactly is the
 * player's game, whose name can only go back.
 */
const val LOCAL_REMOVAL_PREFIX = ".foldcade-remove-"

private val OPERATION = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}-")

fun localRemovalHoldingName(operation: UUID, name: String): String = "$LOCAL_REMOVAL_PREFIX$operation-$name"

/**
 * Whether a file's holding name fits the 255-byte limit. Android's providers shorten a longer name
 * in the middle instead of refusing it, so the hidden file would no longer have the name Foldcade gave it.
 */
fun localRemovalNamesFit(name: String): Boolean =
    localRemovalHoldingName(UUID(0, 0), name).toByteArray(Charsets.UTF_8).size <= MAX_NAME_BYTES

private const val MAX_NAME_BYTES = 255

/** A holding name read back: its removal and the name it had. */
data class LocalRemovalName(val operation: String, val original: String)

fun localRemovalName(displayName: String): LocalRemovalName? {
    if (!displayName.startsWith(LOCAL_REMOVAL_PREFIX)) return null
    val rest = displayName.substring(LOCAL_REMOVAL_PREFIX.length)
    val operation = OPERATION.find(rest)?.value ?: return null
    val original = rest.substring(operation.length)
    if (original.isEmpty() || original == "." || original == ".." || '/' in original) return null
    return LocalRemovalName(operation.dropLast(1), original)
}

/** A hidden file the folder scan found, with the name and identity of the folder it is in. */
data class LocalRemovalLeftover(val entry: FolderEntry, val folderName: String, val folder: String = "")

/** The hidden files of one removal in one folder, read back from their names. */
data class LocalRemovalGroup(val operation: String, val folder: String, val files: List<Pair<LocalRemovalLeftover, LocalRemovalName>>) {
    /** The game's title, read from its playlist or cue sheet when one is here, as the library would show it. */
    val title: String get() = entry.second.original.let { titleFromFileName(it).trim().ifEmpty { it } }

    val folderName: String get() = entry.first.folderName

    private val entry: Pair<LocalRemovalLeftover, LocalRemovalName> get() =
        ENTRY_POINTS.firstNotNullOfOrNull { kind -> files.firstOrNull { fileExtension(it.second.original) == kind } }
            ?: files.minBy { it.second.original.lowercase(Locale.ROOT) }
}

/** Hidden files whose names Foldcade gave them, by removal and folder. Other names that share the prefix are left alone. */
fun localRemovalGroups(leftovers: List<Pair<LocalRemovalLeftover, LocalRemovalName>>): List<LocalRemovalGroup> =
    leftovers.groupBy { it.second.operation to it.first.folder }
        .map { (key, files) -> LocalRemovalGroup(key.first, key.second, files) }

/** A playlist names the game before its discs' cue sheets do. */
private val ENTRY_POINTS = listOf("m3u", "cue")
