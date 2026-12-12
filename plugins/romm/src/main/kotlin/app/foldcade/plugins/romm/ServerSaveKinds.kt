package app.foldcade.plugins.romm

import app.foldcade.api.plugin.ServerSaveKind
import app.foldcade.romm.RommSave

/** Foldcade's own unslotted Backup, as `uploadArchive` names it. */
internal val KEPT_BACKUP_NAME = Regex("""foldcade-kept-[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\.(sav|zip)""")

/**
 * What each save of one ROM is, by ID. A slot's newest version, by update time and then ID as
 * every slot choice orders them, is its [ServerSaveKind.Current] save; the rest of the slot is
 * [ServerSaveKind.Older]. Unslotted saves are told apart by the names Foldcade gives its own copies.
 * An unslotted copy of bytes a slot still holds, as the Backup a save choice keeps of the head it
 * replaces while that head stays as an older version, is a [ServerSaveKind.Duplicate].
 */
internal fun serverSaveKinds(listed: List<RommSave>): Map<Long, ServerSaveKind> {
    val heads = listed.filter { it.slot != null }.groupBy { it.slot }
        .mapNotNull { (_, versions) -> versions.maxWithOrNull(compareBy<RommSave> { it.updatedAt }.thenBy { it.id })?.id }
        .toSet()
    val slotted = listed.filter { it.slot != null }.mapNotNullTo(HashSet()) { it.contentHash?.lowercase() }
    return listed.associate { save ->
        save.id to when {
            save.slot != null -> if (save.id in heads) ServerSaveKind.Current else ServerSaveKind.Older
            save.contentHash?.lowercase()?.let { it in slotted } == true -> ServerSaveKind.Duplicate
            save.fileName.matches(KEPT_BACKUP_NAME) -> ServerSaveKind.Backup
            app.foldcade.romm.isArchiveFileName(save.fileName) -> ServerSaveKind.KeptAfterConflict
            else -> ServerSaveKind.Unslotted
        }
    }
}
