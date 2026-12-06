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
import app.foldcade.api.plugin.SaveSyncScope
import app.foldcade.api.plugin.SaveSyncState
import app.foldcade.api.plugin.StartDisplay

/**
 * Xbox 360 player for Xendroid+. The platform id is the local-folder catalog's
 * `xbox360`. This entry does not declare that platform again, and does not scan a folder.
 *
 * This bundled entry is licensed under MIT. Xendroid+ itself is AGPL-3.0; Foldcade
 * only starts the installed app by intent and reads the files it writes.
 */
class XendroidEntry : PluginEntry {
    override val apiVersion: Int = PLUGIN_API_VERSION
    override val apiMinor: Int = PLUGIN_API_MINOR

    val player: XendroidPlayer = XendroidPlayer()

    override val players: List<Player> = listOf(player)
}

/**
 * Xendroid+ (read from 0.4.0, `xendroid.compose.fork`).
 *
 * Verified on a device: the launch starts `xendroid.compose.EmulatorHostActivity`
 * with action `xendroid.intent.action.xendroid` and the game's absolute path as
 * the string extra `game_uri`. Xendroid+ reads the file by that path with its
 * All files access, so no URI is granted. It runs the game in its `:emu` process.
 * A file that isn't an Xbox 360 game leaves it on "Starting the game" with no
 * error, so the library only offers real layouts, and any other kind of file,
 * such as a zip from RomM, is refused here, see [opensFile].
 *
 * The flags are aPS3e's. [LaunchFlag.NewTask] with [LaunchFlag.ClearTask] and
 * [LaunchFlag.ClearTop] is meant to replace a game that is already running, and
 * [LaunchFlag.SameStartResumes] has the shell resume it by sending this start
 * again without the clears. EmulatorHostActivity is `singleTask`, so that resend
 * reaches the running instance. Assumed, not yet seen on a device: that the clears
 * start the new game cleanly in the same `:emu` process, and that the resend brings
 * the running game back rather than booting it again.
 *
 * Its data folder is `Android/data/xendroid.compose.fork/files/compose`, which
 * Xendroid+ publishes through its own documents provider, where the picker opens,
 * see [suggestedSaveFolder]. A game's saves are
 * `content/<player 1's XUID>/<title id>/00000001`, the saved-game content of the
 * profile signed in to slot 0, read from `xenia-canary.config.toml`. The title id
 * comes from the game itself, see [xbox360TitleId]. When either can't be read,
 * or the config moves content elsewhere, that game's saves are not synced.
 * Only a disc image syncs: an extracted game or a package is a folder that RomM
 * serves as a zip, so no RomM copy ever matches it, and a `.zar` is compressed.
 * Profiles, title updates and downloadable content are not part of the slot.
 *
 * Xendroid+ draws on one screen. The game opens on the screen the picker targets.
 */
class XendroidPlayer : Player, SaveFolderHolder {
    override val id: String = ID
    override val displayName: String = DISPLAY_NAME
    override val platformId: String = PLATFORM_ID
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

    /** Xendroid+'s own data folder, as a document the picker opens at. */
    override val suggestedSaveFolder: String = DATA_FOLDER

    /**
     * A fresh install's data folder holds `default_config.toml`. Once Xendroid+
     * has been opened it holds its config too.
     */
    override val saveFolderMarkers: Set<String> = setOf(DEFAULT_CONFIG, CONFIG)

    /** The game's save folder, once the data folder is picked. Found in [findSaveFolderParts]. */
    override fun saveDeclarations(game: Game): List<SaveDeclaration> =
        saveFolder?.let { listOf(SaveDeclaration(SLOT, it)) }.orEmpty()

    /**
     * The saved-game folder of player 1's profile for a disc image's title id, with its
     * files at the root of the zip. Xendroid+ makes the folder at the game's first save;
     * the shell makes it when it places one first. Null, so nothing is read or written,
     * unless the config is Xendroid+'s own, keeps content in the data folder, and names
     * a profile, and the game's title id can be read.
     */
    override fun findSaveFolderParts(slot: String, game: GameFileReader, folder: SaveFolderAccess): List<SaveFolderPart>? {
        if (slot != SLOT || game.fileName?.endsWith(".iso", ignoreCase = true) != true) return null
        val config = readSaveConfig(folder) as? SaveConfig.Profile ?: return null
        val titleId = xbox360TitleId(game) ?: return null
        return listOf(SaveFolderPart("", savePath(config.xuid, titleId)))
    }

    /** Its saves are folders of content, not a memory card. */
    override val saveSyncLabel: String = "Saves"

    /** Only a disc image's saves can be placed, see [findSaveFolderParts]. */
    override val saveSyncScope: SaveSyncScope = SaveSyncScope(
        caption = "Syncs .iso game saves",
        detail = "Only .iso games sync. Extracted games and packages don’t yet.",
        pendingCaption = "Syncs .iso saves after setup",
        pendingDetail = "Only .iso games sync. Finish Xendroid+’s setup to start.",
    )

    override fun saveSyncState(folder: SaveFolderAccess): SaveSyncState = when (readSaveConfig(folder)) {
        is SaveConfig.Profile -> SaveSyncState.Syncing
        SaveConfig.Remapped -> SaveSyncState.NeedsSetup(REMAPPED)
        SaveConfig.NoProfile -> SaveSyncState.NeedsSetup(NO_PROFILE)
        SaveConfig.Unreadable -> SaveSyncState.NeedsSetup(setupSteps(folder) ?: UNREADABLE)
    }

    /**
     * Xendroid+ needs its first run, where it asks for All files access, before it can
     * read a game by path. That run writes its config, so a picked folder without one
     * hasn't had it. With no folder picked, nothing is checked: saves that don't sync
     * never stop a game.
     */
    override fun setupSteps(folder: SaveFolderAccess?): String? =
        if (folder?.list("")?.none { it.name == CONFIG && !it.isFolder } == true) FIRST_RUN else null

    override fun launchIntent(request: LaunchRequest): PlayerIntent {
        if (request.resolvedPackage !in packageNames) throw PluginException.NotFound("$DISPLAY_NAME isn’t installed.")
        val path = (request.target as? LaunchTarget.SharedFile)?.path?.takeIf { it.startsWith('/') }
            ?: throw PluginException.NotFound("$DISPLAY_NAME opens games by their place in shared storage.")
        if (!opensFile(path.substringAfterLast('/'))) throw PluginException.NotFound(WRONG_FILE)
        return PlayerIntent(
            packageName = request.resolvedPackage,
            componentClass = EMULATOR_ACTIVITY,
            action = ACTION,
            extras = listOf(PlayerExtra.Text(GAME_EXTRA, path)),
            flags = setOf(LaunchFlag.NewTask, LaunchFlag.ClearTop, LaunchFlag.ClearTask, LaunchFlag.SameStartResumes),
        )
    }

    companion object {
        const val ID: String = "xendroid"
        const val DISPLAY_NAME: String = "Xendroid+"
        const val PLATFORM_ID: String = "xbox360"
        const val PACKAGE: String = "xendroid.compose.fork"

        const val EMULATOR_ACTIVITY: String = "xendroid.compose.EmulatorHostActivity"
        const val ACTION: String = "xendroid.intent.action.xendroid"
        const val GAME_EXTRA: String = "game_uri"

        /** Xendroid+'s documents provider. Its root document is the data folder, by its absolute path. */
        const val PROVIDER: String = "$PACKAGE.DocumentsProvider"
        const val DATA_FOLDER: String = "content://$PROVIDER/root/root"

        const val DEFAULT_CONFIG: String = "default_config.toml"
        const val CONFIG: String = "xenia-canary.config.toml"
        const val SLOT: String = "saves"

        /**
         * True for a file Xendroid+ starts: a disc image (`.iso`), a compressed one (`.zar`), an
         * extracted game's `default.xex`, or a package, whose file has no extension.
         */
        fun opensFile(name: String): Boolean = name.isNotBlank() && (
            name.endsWith(".iso", ignoreCase = true) || name.endsWith(".zar", ignoreCase = true) ||
                name.equals("default.xex", ignoreCase = true) || '.' !in name)

        /** Saved-game content (type 00000001) of [xuid] for [titleId], below the data folder. */
        fun savePath(xuid: String, titleId: String): String = "content/$xuid/$titleId/00000001"

        const val FIRST_RUN: String =
            "Open Xendroid+ once and finish its setup. Give it All files access so it can read your games. You can skip its game folder. Then come back to Foldcade to play."

        /** The same steps asked from Settings or a folder fix, where no game waits to be played. */
        const val FIRST_RUN_OUTSIDE_GAME: String =
            "Open Xendroid+ once and finish its setup. Give it All files access so it can read your games. You can skip its game folder. Then come back to Foldcade. Saves start syncing after that."

        /** [steps] as Settings or a fix shows them: no game waits, so the first run ends on its saves. */
        fun stepsOutsideGame(steps: String): String = if (steps == FIRST_RUN) FIRST_RUN_OUTSIDE_GAME else steps
        const val REMAPPED: String = "Xendroid+ keeps its content in another folder, so Foldcade can’t find its saves."
        const val NO_PROFILE: String = "Sign in a profile in Xendroid+, then come back to Foldcade."
        const val WRONG_FILE: String = "Xendroid+ opens Xbox 360 games as .iso, .zar, default.xex or a package."
        const val UNREADABLE: String = "Foldcade can’t read Xendroid+’s settings, so it can’t find its saves."
    }
}
