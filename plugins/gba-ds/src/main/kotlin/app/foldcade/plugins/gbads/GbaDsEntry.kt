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
    override val firstPlayNote = "GBA DS shows a map or game details on the bottom screen in supported games.\n" +
        "1. Open GBA DS and allow All files access.\n" +
        "2. In GBA DS, turn off Settings › Games › Auto-load, so it doesn’t skip your synced save.\n" +
        "3. When you’re done, save in the game, press Select + Start and choose Close GBA DS. If sync is set up, Foldcade then syncs the save."

    // Only the host can verify the device grant and the GBA DS settings rule.
    @Volatile var bridgeSetup: String? = LOCAL
        private set

    fun bindBridge(setup: String?): Boolean {
        if (bridgeSetup == setup) return false
        bridgeSetup = setup
        return true
    }

    override fun supportsSaveSync(game: Game) = bridgeSetup == null

    // The host resolves the folder from the actual launch path and GBA DS settings for each game.
    override fun saveDeclarations(game: Game) =
        if (supportsSaveSync(game)) listOf(SaveDeclaration(SLOT, null)) else emptyList()

    override fun launchIntent(request: LaunchRequest): PlayerIntent {
        if (request.resolvedPackage != PACKAGE) throw PluginException.NotFound("GBA DS isn’t installed.")
        val path = (request.target as? LaunchTarget.SharedFile)?.path?.takeIf { it.startsWith('/') }
            ?: throw PluginException.NotFound("GBA DS can only open games stored on this device or its SD card.")
        return PlayerIntent(
            packageName = PACKAGE,
            componentClass = "$PACKAGE.LauncherActivity",
            action = "android.intent.action.MAIN",
            extras = listOf(PlayerExtra.Text("rom", path)),
            flags = setOf(LaunchFlag.NewTask, LaunchFlag.SameStartResumes),
        )
    }

    companion object {
        const val LOCAL = "GBA DS saves stay on this device. Sync needs Foldcade Thor on a rooted Thor."
        const val PACKAGE = "io.github.kyannon.gbads"
        const val SLOT = "gbads"
    }
}
