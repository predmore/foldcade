// SPDX-License-Identifier: MIT

package app.foldcade.plugins.recomp

import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.SaveDeclaration
import app.foldcade.api.plugin.SaveFolderAccess
import app.foldcade.api.plugin.SaveFolderEntry
import app.foldcade.api.plugin.SaveFolderHolder
import app.foldcade.api.plugin.SaveFolderPart
import app.foldcade.api.plugin.SaveSyncScope
import app.foldcade.api.plugin.SaveSyncState
import java.net.URI
import java.net.URLDecoder

/** Peanuts Native's shared Saves folder, selected in Settings › Library. */
class PeanutsRecompPlayer internal constructor(entry: RecompCatalogEntry) : RecompPlayer(entry), SaveFolderHolder {
    // The host can resolve a shortened library label against the original base file and its title ID.
    @Volatile
    var resolveGame: (Game) -> PeanutsGame? = { PeanutsCatalog.resolve(it) }

    @Volatile
    private var saveFolder: String? = null

    override val saveSyncLabel = "Save sync"
    override val saveSyncScope = SaveSyncScope(
        caption = "Syncs the first user’s saves",
        detail = "Only the first user’s account saves for recognized games in the shared Saves folder sync.",
        pendingCaption = "Waiting for Peanuts to use its Saves folder",
        pendingDetail = "Allow All files access in Foldcade or choose the same shared Saves folder as Peanuts.",
    )

    override fun bindSaveFolder(contentUri: String) {
        saveFolder = contentUri.takeIf(::isSaveRoot)
    }

    override fun hasSaveFolder(): Boolean = saveFolder != null

    override fun supportsSaveSync(game: Game): Boolean =
        resolveGame(game)?.title?.titleId?.let(PeanutsCatalog::hasTitleId) == true

    override fun saveDeclarations(game: Game): List<SaveDeclaration> =
        saveFolder?.takeIf { supportsSaveSync(game) }?.let { listOf(SaveDeclaration(SLOT, it)) }.orEmpty()

    /**
     * SavesFolder.folderIn and UserSaveDirs put the first account directly under the title ID.
     * Eden uses that same ID in the ZIP. Peanuts refreshes .work from the committed folder at
     * mount (hle_fs.c, plat_update_tree). That sibling and all device and user siblings stay put.
     */
    fun accountSave(title: PeanutsTitle, folder: SaveFolderAccess): SaveFolderPart? {
        val id = title.titleId
        if (!accountReady(id, folder)) return null
        return SaveFolderPart(id, id)
    }

    override fun saveSyncState(folder: SaveFolderAccess) = saveSyncState(folder, null)

    /** A pending folder must still pass the launched account’s interrupted-commit and layout checks. */
    fun saveSyncState(folder: SaveFolderAccess, target: String?): SaveSyncState? {
        if (!hasSaveFolder()) return null
        val entries = saveEntries(folder, target) ?: return null
        return if (entries.any(::isEvidence)) SaveSyncState.Syncing
            else SaveSyncState.NeedsSetup(waitingFor(folder.storageDocumentId))
    }

    companion object {
        const val SLOT = "savedata"
        const val DEFAULT_FOLDER = "Peanuts Saves"
        const val WAITING = "Waiting for Peanuts to use Peanuts Saves. In Peanuts, choose Settings › Library › Add folder › Saves › Peanuts Saves."

        private fun waitingFor(id: String?): String {
            if (id == "primary:$DEFAULT_FOLDER") return WAITING
            return "Waiting for Peanuts to use the linked folder. In Peanuts, choose Settings › Library › Add folder › Saves and select ${id?.substringAfter(':')}."
        }

        private const val EXTERNAL_STORAGE = "com.android.externalstorage.documents"
        private val foldcadeStorage = setOf("app.foldcade.storage", "app.foldcade.debug.storage", "app.foldcade.benchmark.storage")
        private val treePath = Regex("/tree/([^/]+)(?:/document/([^/]+))?")
        private val volume = Regex("primary|home|[0-9a-fA-F]{4}-[0-9a-fA-F]{4}")
        private val gameOrProfile = Regex("""(?i)\.?[a-f0-9]{16}(?:[a-f0-9]{16}|[._].*)?""")

        /** A shared-storage grant, possibly a document inside a wider tree. Peanuts opens it by path. */
        fun isSaveRoot(uri: String): Boolean = runCatching {
            val parsed = URI(uri)
            if (parsed.scheme != "content" || parsed.rawQuery != null || parsed.rawFragment != null) return false
            if (parsed.rawAuthority != EXTERNAL_STORAGE && parsed.rawAuthority !in foldcadeStorage) return false
            val path = treePath.matchEntire(parsed.rawPath) ?: return false
            fun decode(value: String) = URLDecoder.decode(value.replace("+", "%2B"), "UTF-8")
            val tree = decode(path.groupValues[1])
            val id = path.groups[2]?.value?.let(::decode) ?: tree
            if (parsed.rawAuthority in foldcadeStorage && !id.startsWith("primary:")) return false
            val prefix = if (tree.endsWith(':')) tree else "$tree/"
            (id == tree || id.startsWith(prefix)) && isSharedFolder(id)
        }.getOrDefault(false)

        private fun isSharedFolder(id: String): Boolean {
            if (!volume.matches(id.substringBefore(':'))) return false
            val parts = id.substringAfter(':', "").split('/')
            if (parts.any { it.isBlank() || it == "." || it == ".." || '\\' in it || ':' in it || '\u0000' in it }) return false
            if (parts.first().equals("Android", true) && parts.getOrNull(1)?.lowercase() in setOf(null, "data", "obb")) return false
            // Prefs.backupsDir also stores folders by title ID. Reject that tree, individual game
            // folders, their siblings and Eden's per-user save roots.
            return parts.none { it.equals("save-backups", true) || gameOrProfile.matches(it) }
        }

        // A dedicated empty folder can be linked, but cannot receive or publish saves yet.
        fun isSaveFolder(folder: SaveFolderAccess): Boolean = saveEntries(folder) != null

        fun accountReady(id: String, folder: SaveFolderAccess): Boolean =
            PeanutsCatalog.hasTitleId(id) && saveEntries(folder, id)?.any(::isEvidence) == true

        private fun saveEntries(folder: SaveFolderAccess, target: String? = null): List<SaveFolderEntry>? {
            val id = folder.storageDocumentId?.takeIf(::isSharedFolder) ?: return null
            val entries = folder.list("") ?: return null
            val name = id.substringAfter(':').substringAfterLast('/')
            if (entries.isEmpty()) return entries.takeIf { name.equals(DEFAULT_FOLDER, ignoreCase = true) }
            if (target != null) {
                if (pending(target, entries)) return null
                // Legacy swap recovery restores .old only if the destination does not yet exist.
                if (entries.none { it.name == target } && entries.any { it.name.equals("$target.old", true) }) return null
                // An existing account must itself be safe. A missing one needs another account as evidence.
                if (entries.any { it.name.equals(target, true) }) return entries.takeIf { isAccount(target, entries, folder) }
            }
            // Before the first commit Peanuts may have created only a lock and working
            // directories. Never infer a save root from those names outside the dedicated folder.
            if (name.equals(DEFAULT_FOLDER, ignoreCase = true) && entries.all(::isWorkingEntry)) return entries
            return entries.takeIf {
                entries.any { entry ->
                    entry.isFolder && PeanutsCatalog.hasTitleId(entry.name) &&
                        !pending(entry.name, entries) && isAccount(entry.name, entries, folder)
                }
            }
        }

        /** A bare account may be Foldcade’s own restore. Its locks are filtered by the host. */
        fun builtTitle(entry: SaveFolderEntry): String? {
            val suffix = if (entry.isFolder) ".work" else ".lock"
            return entry.name.removeSuffix(suffix).takeIf { it != entry.name && PeanutsCatalog.hasTitleId(it) }
        }

        private fun isEvidence(entry: SaveFolderEntry): Boolean {
            if (builtTitle(entry) != null) return true
            if (!PeanutsCatalog.hasTitleId(entry.name.take(16))) return false
            val suffix = entry.name.drop(16)
            return if (entry.isFolder) suffix == "_device" else suffix in journals
        }

        private val otherUser = Regex("_user_[0-9a-fA-F]{32}")

        private fun isWorkingEntry(entry: SaveFolderEntry): Boolean {
            if (!PeanutsCatalog.hasTitleId(entry.name.take(16))) return false
            val suffix = entry.name.drop(16)
            return if (entry.isFolder) suffix == ".work" || suffix == "_device" || otherUser.matches(suffix)
                else suffix == ".lock"
        }

        // SaveStore.pending: a stopped swap can leave a mix of old and new files until Peanuts recovers it.
        private val journals = setOf(".pend1", ".pend2", "_device.pend1", "_device.pend2", ".restore-set")

        private fun pending(id: String, entries: List<SaveFolderEntry>): Boolean =
            entries.any { it.name.startsWith(id, true) && it.name.drop(id.length).lowercase() in journals }

        // PeanutsPrefs.buildGameDir also uses <TITLE ID>, with the prepared game and its pack inside.
        private val modPack = Regex("mod-[a-f0-9]+")

        private fun isAccount(id: String, entries: List<SaveFolderEntry>, folder: SaveFolderAccess): Boolean {
            val account = entries.singleOrNull { it.name.equals(id, true) } ?: return false
            if (!account.isFolder || account.name != id) return false
            val files = folder.list(id) ?: return false
            return files.none {
                val name = it.name.lowercase()
                if (it.isFolder) name == "pack" || modPack.matches(name)
                else name == "pack.tsv" || name.endsWith(".manifest.tsv") || PeanutsCatalog.hasGameExtension(name)
            }
        }
    }
}
