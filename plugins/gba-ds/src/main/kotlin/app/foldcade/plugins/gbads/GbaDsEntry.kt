package app.foldcade.plugins.gbads

import app.foldcade.api.plugin.*

/** MIT. Launches the separately installed GPL-3.0 emulator. */
class GbaDsEntry : PluginEntry {
    override val apiVersion = PLUGIN_API_VERSION
    override val apiMinor = PLUGIN_API_MINOR
    override val players = listOf("game-boy-advance", "game-boy", "game-boy-color").map(::GbaDsPlayer)
}

/** v1.9.2 LauncherActivity. A content URI can make a private copy with its own battery save. */
class GbaDsPlayer(override val platformId: String) : Player {
    override val id = "gba-ds.$platformId"
    override val displayName = "GBA DS"
    override val packageNames = listOf(PACKAGE)
    override val needsLocalFile = true
    override val opensByPath = true
    override val startDisplay = StartDisplay.Primary
    override val occupiesBothDisplays = true
    override val requiresImportedGame = false
    override val firstPlayNote = "Give GBA DS All files access. Turn off Settings › Games › Auto-load in GBA DS. Save in the game, then choose Close GBA DS to sync."

    // The host resolves the folder from the actual launch path and GBA DS settings for each game.
    override fun saveDeclarations(game: Game) = listOf(SaveDeclaration(SLOT, null))

    override fun launchIntent(request: LaunchRequest): PlayerIntent {
        if (request.resolvedPackage != PACKAGE) throw PluginException.NotFound("GBA DS isn’t installed.")
        val path = (request.target as? LaunchTarget.SharedFile)?.path?.takeIf { it.startsWith('/') }
            ?: throw PluginException.NotFound("GBA DS opens games by their place in shared storage.")
        return PlayerIntent(
            packageName = PACKAGE,
            componentClass = "$PACKAGE.LauncherActivity",
            action = "android.intent.action.MAIN",
            extras = listOf(PlayerExtra.Text("rom", path)),
            flags = setOf(LaunchFlag.NewTask, LaunchFlag.SameStartResumes),
        )
    }

    companion object {
        const val PACKAGE = "io.github.kyannon.gbads"
        const val SLOT = "gbads"
    }
}
