// SPDX-License-Identifier: MIT

package app.foldcade.plugins.recomp

import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.GameFileReader
import app.foldcade.api.plugin.SaveDeclaration
import app.foldcade.api.plugin.SaveFolderAccess
import app.foldcade.api.plugin.SaveFolderHolder
import app.foldcade.api.plugin.SaveFolderPart
import app.foldcade.api.plugin.SaveSyncState
import java.net.URI

/** The app’s provider follows its active Game storage location. */
class UnleashedRecompPlayer internal constructor(entry: RecompCatalogEntry) : RecompPlayer(entry), SaveFolderHolder {
    @Volatile
    private var saveFolder: String? = null

    override val suggestedSaveFolder = "content://$PROVIDER/document/game%3A"
    // Listing the provider's roots creates the save directory and its .config parent, even before installation.
    override val saveFolderMarkers = setOf(".config")
    // Its saves are the game's own files, not a memory card.
    override val saveSyncLabel = "Save sync"

    override fun bindSaveFolder(contentUri: String) {
        saveFolder = contentUri.takeIf(::isGameRoot)
    }

    override fun hasSaveFolder(): Boolean = saveFolder != null

    override fun saveDeclarations(game: Game): List<SaveDeclaration> =
        saveFolder?.takeIf { playsGame(game, emptyList()) }?.let { listOf(SaveDeclaration(SLOT, it)) }.orEmpty()

    override fun findSaveFolderParts(slot: String, game: GameFileReader, folder: SaveFolderAccess): List<SaveFolderPart>? =
        if (slot == SLOT && unleashedSaveSetup(folder) == null) listOf(SaveFolderPart("", SAVE_PATH)) else null

    override fun setupSteps(folder: SaveFolderAccess?): String? = when {
        folder == null -> null // Users can open the launcher and install the game before granting save access.
        folder.list("") == null -> "Foldcade couldn’t read Unleashed Recomp’s game files. Open the app and check its Game storage setting."
        !hasGameFiles(folder) -> INSTALL_STEPS
        else -> null
    }

    override fun saveSyncState(folder: SaveFolderAccess): SaveSyncState? {
        if (!hasSaveFolder() || !hasGameFiles(folder)) return null
        return unleashedSaveSetup(folder)?.let { SaveSyncState.NeedsSetup(it) }
            ?: SaveSyncState.Syncing.takeIf { folder.list(SAVE_PATH) != null }
    }

    /** Physical path of a file opened through the game grant, when available. */
    interface GameFiles : SaveFolderAccess {
        fun absolutePath(path: String): String?
    }

    private fun hasGameFiles(folder: SaveFolderAccess): Boolean =
        hasFile(folder, "game", "default.xex") && hasFile(folder, "update", "default.xexp")

    // The Android launcher accepts a raw game and title update; native code creates patched/default.xex on boot.
    private fun hasFile(folder: SaveFolderAccess, path: String, name: String): Boolean =
        folder.list(path)?.any { it.name == name && !it.isFolder && it.size > 0 } == true

    companion object {
        const val PACKAGE = "com.sega.sonicunr"
        private const val PROVIDER = "$PACKAGE.documents"
        // DocumentsUI can open this provider's root directly. It cannot find a document's path.
        const val PICKER_ROOT = "content://$PROVIDER/root/game"
        private const val SLOT = "unleashed"
        private const val SAVE_PATH = "$UNLEASHED_USER_PATH/save"
        const val INSTALL_STEPS =
            "In Unleashed Recomp, open Install game / DLC › ISO / update / DLC packages. Select the game ISO, its title update, and any DLC files together. Then choose Launch game."
        const val GAME_FILES = "Unleashed Recomp game files"
        const val PICK_GAME_FILES = "Choose $GAME_FILES in the folder picker."

        fun isGameRoot(uri: String): Boolean = runCatching {
            val parsed = URI(uri)
            parsed.scheme == "content" && parsed.authority == PROVIDER &&
                (parsed.path == "/tree/game:" || parsed.path == "/tree/game:/document/game:")
        }.getOrDefault(false)
    }
}
