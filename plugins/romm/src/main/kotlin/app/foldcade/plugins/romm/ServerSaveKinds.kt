package app.foldcade.plugins.romm

import app.foldcade.api.plugin.ServerSaveKind
import app.foldcade.romm.RommSave

/** Foldcade's own unslotted Backup, as `uploadArchive` names it. */
internal val KEPT_BACKUP_NAME = Regex("""foldcade-kept-[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\.(sav|zip)""")

/** Foldcade's own unslotted copy: a Backup or a copy kept after a conflict, by the names Foldcade gives them. */
internal fun isFoldcadeCopy(save: RommSave): Boolean =
    save.slot == null && (save.fileName.matches(KEPT_BACKUP_NAME) || app.foldcade.romm.isArchiveFileName(save.fileName))

/**
 * What each save of one ROM is, by ID. A slot's newest version, by update time and then ID as
 * every slot choice orders them, is its [ServerSaveKind.Current] save; the rest of the slot is
 * [ServerSaveKind.Older]. Unslotted saves are told apart by the names Foldcade gives its own copies.
 * Foldcade's own copy of bytes a slot still holds, as the Backup a save choice keeps of the head it
 * replaces while that head stays as an older version, is a [ServerSaveKind.Duplicate]. Another
 * app's unslotted save is never a duplicate: it stays listed as its own save.
 */
internal fun serverSaveKinds(listed: List<RommSave>): Map<Long, ServerSaveKind> {
    val heads = listed.filter { it.slot != null }.groupBy { it.slot }
        .mapNotNull { (_, versions) -> versions.maxWithOrNull(compareBy<RommSave> { it.updatedAt }.thenBy { it.id })?.id }
        .toSet()
    val slotted = listed.filter { it.slot != null }.mapNotNullTo(HashSet()) { it.contentHash?.lowercase() }
    return listed.associate { save ->
        save.id to when {
            save.slot != null -> if (save.id in heads) ServerSaveKind.Current else ServerSaveKind.Older
            isFoldcadeCopy(save) && save.contentHash?.lowercase()?.let { it in slotted } == true -> ServerSaveKind.Duplicate
            save.fileName.matches(KEPT_BACKUP_NAME) -> ServerSaveKind.Backup
            app.foldcade.romm.isArchiveFileName(save.fileName) -> ServerSaveKind.KeptAfterConflict
            else -> ServerSaveKind.Unslotted
        }
    }
}

/**
 * What deleting [saveId] removes from [listed]: that save, and Foldcade's own unslotted copies of its
 * bytes so a hidden twin never takes its place in the list. Only a kept copy can go: an older slot
 * version or one of Foldcade's Backups and conflict copies. A save in use refuses: each slot's newest
 * save (by update time, and by ID in case a clock is off), a save in [playing], and another app's
 * unslotted save. An older version whose bytes a save in use also holds goes alone, since nothing is
 * lost; Foldcade's copies of those bytes stay. An id RomM no longer lists deletes nothing.
 */
internal fun deletableSaves(listed: List<RommSave>, saveId: String, playing: Set<Long>): List<RommSave> {
    val target = listed.singleOrNull { it.id.toString() == saveId } ?: return emptyList()
    val kinds = serverSaveKinds(listed)
    val highestIds = listed.filter { it.slot != null }.groupBy { it.slot }.mapNotNullTo(HashSet()) { (_, versions) -> versions.maxOfOrNull { it.id } }
    val inUse = listed.filter { it.id in playing || it.id in highestIds || kinds[it.id] == ServerSaveKind.Current }
    fun refuse(): Nothing = throw app.foldcade.api.plugin.PluginException.SaveDeleteRefused(app.foldcade.api.plugin.SaveDeleteRefusal.InUse)
    if (target in inUse) refuse()
    if (target.slot == null && !isFoldcadeCopy(target)) refuse()
    val hash = target.contentHash?.lowercase()
    if (hash != null && inUse.any { it.contentHash?.lowercase() == hash }) {
        // An unslotted copy of bytes in use is that save's fallback, and the page never offers it.
        if (target.slot == null) refuse()
        return listOf(target)
    }
    val twins = if (hash == null) emptyList() else listed.filter { it.id != target.id && isFoldcadeCopy(it) && it.contentHash?.lowercase() == hash }
    // The twins go first: if a call fails part way, the save the player chose is still listed, not a stray copy of it.
    return twins + target
}

/**
 * Which of [saveIds] a cleanup rule may remove from [listed], in the order asked: only Foldcade's own
 * Backups and Kept copies that are listed on their own (not a duplicate of a slot version), each passing
 * every [deletableSaves] check. Unlike a single delete it removes no twins: it takes only what the
 * player's preview named. An ID that fails any check, or that RomM no longer lists, is skipped.
 */
internal fun cleanupDeletable(listed: List<RommSave>, saveIds: List<String>, playing: Set<Long>): List<RommSave> {
    val kinds = serverSaveKinds(listed)
    return saveIds.distinct().mapNotNull { id ->
        val save = listed.singleOrNull { it.id.toString() == id } ?: return@mapNotNull null
        if (kinds[save.id] != ServerSaveKind.Backup && kinds[save.id] != ServerSaveKind.KeptAfterConflict) return@mapNotNull null
        val allowed = try {
            deletableSaves(listed, id, playing)
        } catch (_: app.foldcade.api.plugin.PluginException.SaveDeleteRefused) {
            emptyList()
        }
        save.takeIf { allowed.any { it.id == save.id } }
    // Oldest first: a run RomM cuts short leaves the newer copies, the ones the rule keeps longest.
    }.sortedWith(compareBy<RommSave> { it.updatedAt }.thenBy { it.id })
}
