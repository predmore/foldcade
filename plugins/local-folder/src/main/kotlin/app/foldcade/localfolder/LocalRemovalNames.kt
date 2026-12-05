package app.foldcade.localfolder

import java.util.Locale
import java.util.UUID

/**
 * A multi-file removal hides every file under a holding name before it deletes any:
 * `.foldcade-remove-<operation>-<name>`. Once every file is hidden, it renames the
 * entry point once more, to `.foldcade-remove-done-<operation>-<name>`, and only then
 * deletes. The entry point goes last, so while any file of the removal is left its
 * done name says the removal went through.
 *
 * Without a done name in its operation, a hidden file belongs to a removal that never
 * committed: a rollback that failed, an interrupted removal, or a build from before
 * the marker, whose cases can't be told apart. Those files are the player's game.
 */
const val LOCAL_REMOVAL_PREFIX = ".foldcade-remove-"

private const val DONE = "done-"
private val OPERATION = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}-")

fun localRemovalHoldingName(operation: UUID, name: String): String = "$LOCAL_REMOVAL_PREFIX$operation-$name"

fun localRemovalDoneName(operation: UUID, name: String): String = "$LOCAL_REMOVAL_PREFIX$DONE$operation-$name"

/** A holding name read back: its removal, the name it had, and whether the removal had committed. */
data class LocalRemovalName(val operation: String, val original: String, val committed: Boolean)

fun localRemovalName(displayName: String): LocalRemovalName? {
    if (!displayName.startsWith(LOCAL_REMOVAL_PREFIX)) return null
    val rest = displayName.substring(LOCAL_REMOVAL_PREFIX.length)
    val committed = rest.startsWith(DONE)
    val marked = if (committed) rest.substring(DONE.length) else rest
    val operation = OPERATION.find(marked)?.value ?: return null
    val original = marked.substring(operation.length)
    if (original.isEmpty() || original == "." || original == ".." || '/' in original) return null
    return LocalRemovalName(operation.dropLast(1), original, committed)
}

/** A hidden file the folder scan found, with the name of the folder it is in. */
data class LocalRemovalLeftover(val entry: FolderEntry, val folderName: String)

/** The hidden files of one removal. */
data class LocalRemovalGroup(val operation: String, val files: List<Pair<LocalRemovalLeftover, LocalRemovalName>>) {
    /** Some file still carries the done name, so every file of this removal is safe to delete. */
    val committed: Boolean get() = files.any { it.second.committed }

    /** The game's title, read from its playlist or cue sheet when one is here, as the library would show it. */
    val title: String get() = entry.second.original.let { titleFromFileName(it).trim().ifEmpty { it } }

    /** The folder the game's entry point is in. */
    val folderName: String get() = entry.first.folderName

    private val entry: Pair<LocalRemovalLeftover, LocalRemovalName> get() =
        ENTRY_POINTS.firstNotNullOfOrNull { kind -> files.firstOrNull { fileExtension(it.second.original) == kind } }
            ?: files.minBy { it.second.original.lowercase(Locale.ROOT) }
}

/** Hidden files whose names Foldcade gave them, by removal. Other names that share the prefix are left alone. */
fun localRemovalGroups(leftovers: List<LocalRemovalLeftover>): List<LocalRemovalGroup> =
    leftovers.mapNotNull { leftover -> localRemovalName(leftover.entry.displayName)?.let { leftover to it } }
        .groupBy { it.second.operation }
        .map { (operation, files) -> LocalRemovalGroup(operation, files) }

/** A playlist names the game before its discs' cue sheets do. */
private val ENTRY_POINTS = listOf("m3u", "cue")
