package app.foldcade.plugins.gbads

import app.foldcade.api.plugin.*

enum class DsApp(val id: String, val title: String, val pkg: String, val slot: String, val version: String,
                val config: String, val extension: String, val menu: String, val activity: String = "LauncherActivity") {
    Gba("gba-ds", "GBA DS", GbaDsPlayer.PACKAGE, GbaDsPlayer.SLOT, "0.18.0", "gba-ds.cfg", "sav", "Select + Start"),
    Retro("retrods", "RetroDS", "io.github.iosue_iulianus.retrods", "retrods", "0.20.0", "retrods.cfg", "srm", "L3"),
    // PokeDaisy keeps its folders in shared preferences and closes from a menu, so it has no config file or button combo.
    Poke("pokedaisy", "PokeDaisy", PokeDaisyPlayer.PACKAGE, PokeDaisyPlayer.SLOT, "0.22.0", "", "sav", "", "LaunchActivity");

    val local get() = "$title saves stay on this device. Sync needs Foldcade Thor on a rooted Thor."
}

/** Each launcher can copy content URIs into private storage, stranding the save. */
sealed class DualScreenPlayer(final override val platformId: String, val app: DsApp) : Player {
    override val id = "${app.id}.$platformId"
    override val displayName = app.title
    override val packageNames = listOf(app.pkg)
    open fun validatePath(path: String) = Unit

    override val needsLocalFile = true
    override val opensByPath = true
    override val startDisplay = StartDisplay.Primary
    override val occupiesBothDisplays = true
    override val requiresImportedGame = false
    // Only the host can verify the device grant and the emulator settings rule.
    @Volatile var bridgeSetup: String? = app.local
        private set

    fun bindBridge(setup: String?): Boolean {
        if (bridgeSetup == setup) return false
        bridgeSetup = setup
        return true
    }

    override fun supportsSaveSync(game: Game) = bridgeSetup == null

    // The host resolves the folder from the actual launch path and emulator settings for each game.
    override fun saveDeclarations(game: Game) =
        if (supportsSaveSync(game)) listOf(SaveDeclaration(app.slot, null)) else emptyList()

    override fun launchIntent(request: LaunchRequest): PlayerIntent {
        if (request.resolvedPackage != app.pkg) throw PluginException.NotFound("$displayName isn’t installed.")
        val path = (request.target as? LaunchTarget.SharedFile)?.path?.takeIf { it.startsWith('/') }
            ?: throw PluginException.NotFound("$displayName can only open games stored on this device or its SD card.")
        validatePath(path)
        return PlayerIntent(
            packageName = app.pkg,
            componentClass = "${app.pkg}.${app.activity}",
            action = "android.intent.action.MAIN",
            extras = listOf(PlayerExtra.Text("rom", path)),
            flags = setOf(LaunchFlag.NewTask, LaunchFlag.SameStartResumes),
        )
    }

}
