package app.foldcade.plugins.xendroid

import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.GameFileReader
import app.foldcade.api.plugin.LaunchFlag
import app.foldcade.api.plugin.LaunchRequest
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.api.plugin.PLUGIN_API_MINOR
import app.foldcade.api.plugin.PLUGIN_API_VERSION
import app.foldcade.api.plugin.Player
import app.foldcade.api.plugin.PlayerExtra
import app.foldcade.api.plugin.PlayerIntent
import app.foldcade.api.plugin.PluginEntry
import app.foldcade.api.plugin.PluginException
import app.foldcade.api.plugin.SaveDeclaration
import app.foldcade.api.plugin.SaveFolderAccess
import app.foldcade.api.plugin.SaveFolderHolder
import app.foldcade.api.plugin.SaveFolderPart
import app.foldcade.api.plugin.SaveSyncState
import app.foldcade.api.plugin.StartDisplay

/** The bundled player for Xendroid+. The local-folder library declares Xbox 360. */
class XendroidEntry : PluginEntry {
    override val apiVersion: Int = PLUGIN_API_VERSION
    override val apiMinor: Int = PLUGIN_API_MINOR
    override val players: List<Player> = listOf(XendroidPlayer())
}

/**
 * Xendroid+ 0.4.0 reads the absolute path in `game_uri` in EmulatorHostActivity.
 * The explicit start uses the verified action and needs no URI grant.
 *
 * The host sends NewTask, ClearTop and ClearTask on a fresh start to replace the
 * emulator task, and removes the two clears when SameStartResumes replays the
 * same intent. Replace and resume behavior in Xendroid+ still needs device verification.
 */
class XendroidPlayer : Player, SaveFolderHolder {
    override val id: String = "xendroid"
    override val displayName: String = "Xendroid+"
    override val platformId: String = "xbox360"
    override val packageNames: List<String> = listOf(PACKAGE)
    override val needsLocalFile: Boolean = true
    override val opensByPath: Boolean = true
    override val startDisplay: StartDisplay = StartDisplay.PickerChoice
    override val occupiesBothDisplays: Boolean = false
    override val requiresImportedGame: Boolean = false

    @Volatile
    private var saveFolder: String? = null

    override fun bindSaveFolder(contentUri: String) {
        saveFolder = contentUri.takeIf { it.startsWith("content:") }
    }

    override fun hasSaveFolder(): Boolean = saveFolder != null

    override val suggestedSaveFolder: String = "content://$PROVIDER/root/root"
    override val saveFolderMarkers: Set<String> = setOf("default_config.toml", CONFIG, "content")

    override fun saveDeclarations(game: Game): List<SaveDeclaration> =
        saveFolder?.let { listOf(SaveDeclaration(SLOT, it)) }.orEmpty()

    override fun findSaveFolderParts(slot: String, game: GameFileReader, folder: SaveFolderAccess): List<SaveFolderPart>? {
        if (slot != SLOT) return null
        val config = readSaveConfig(folder) as? SaveConfig.Profile ?: return null
        val titleId = xbox360TitleId(game) ?: return null
        return listOf(SaveFolderPart("", "content/${config.xuid}/$titleId/00000001"))
    }

    override fun saveSyncState(folder: SaveFolderAccess): SaveSyncState = when (readSaveConfig(folder)) {
        is SaveConfig.Profile -> SaveSyncState.Syncing
        SaveConfig.Remapped -> SaveSyncState.NeedsSetup("Xendroid+ keeps its content in another folder, so Foldcade can’t find its saves.")
        SaveConfig.NoProfile -> SaveSyncState.NeedsSetup("Sign in a profile in Xendroid+, then start the game again.")
        SaveConfig.Unreadable -> SaveSyncState.NeedsSetup(setupSteps(folder) ?: "Foldcade can’t read Xendroid+’s save settings.")
    }

    override fun setupSteps(folder: SaveFolderAccess?): String? =
        if (folder?.list("")?.none { it.name == CONFIG && !it.isFolder } == true)
            "Open Xendroid+ once and finish its setup. It needs All Files Access to read your games. Then start the game again."
        else null

    override fun launchIntent(request: LaunchRequest): PlayerIntent {
        if (request.resolvedPackage !in packageNames) throw PluginException.NotFound("Xendroid+ isn’t installed.")
        val path = (request.target as? LaunchTarget.SharedFile)?.path?.takeIf { it.startsWith('/') }
            ?: throw PluginException.NotFound("Xendroid+ needs the game in shared storage.")
        return PlayerIntent(
            packageName = request.resolvedPackage,
            componentClass = "xendroid.compose.EmulatorHostActivity",
            action = "xendroid.intent.action.xendroid",
            extras = listOf(PlayerExtra.Text("game_uri", path)),
            flags = setOf(LaunchFlag.NewTask, LaunchFlag.ClearTop, LaunchFlag.ClearTask, LaunchFlag.SameStartResumes),
        )
    }

    companion object {
        const val PACKAGE = "xendroid.compose.fork"
        const val PROVIDER = "$PACKAGE.DocumentsProvider"

        internal const val CONFIG = "xenia-canary.config.toml"
        internal const val SLOT = "saves"
    }
}
