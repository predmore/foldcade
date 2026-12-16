package app.foldcade.plugins.swap2native

import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.GameIdentityPlayer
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
import app.foldcade.api.plugin.RomFileHashes
import app.foldcade.api.plugin.RomFileIdentity
import app.foldcade.api.plugin.SaveDeclaration
import app.foldcade.api.plugin.StartDisplay

/**
 * A second, experimental Nintendo Switch 2 player, Swap2-Native. Hokkaido stays the system's player.
 *
 * This bundled entry is licensed under MIT. Swap2-Native is MIT too; Foldcade only installs its
 * published release and starts it by intent, and shares none of its code.
 */
class Swap2NativeEntry : PluginEntry {
    override val apiVersion: Int = PLUGIN_API_VERSION
    override val apiMinor: Int = PLUGIN_API_MINOR

    val player: Swap2NativePlayer = Swap2NativePlayer()

    override val players: List<Player> = listOf(player)
}

/**
 * Swap2-Native (read from v0.2.4.1-beta, commit 9beee113; `J` is
 * android/app/src/main/java/dev/nxnative/android/, `M` its AndroidManifest.xml).
 *
 * It isn't a Switch 2 emulator for every game. It runs a game from a `.nup` file or a game folder
 * (`<game>/base/exefs`, `base/romfs`), and only titles it has a profile for. So it declares no
 * platform and claims a game through [playsGame]: a Switch 2 game whose file is a `.nup`, or a dump's
 * `main.npdm`, which is how the local folder lists a game folder (`Switch2Dump.kt`). A `.nsp`, `.xci`,
 * `.nsz` or `.xcz` is never offered to it. A claimed game is offered under Open with, and the shell
 * never chooses it for a game on its own, as it doesn't any experimental emulator that claims games:
 * Hokkaido stays the default. Every `.nup` and game folder is offered, and Swap2-Native says itself
 * when it has no profile for a title.
 *
 * The launch starts its exported alias `com.swap2native.Launch`, which has no intent filter, so any
 * explicit start reaches it (M:62-69). It reads `title_id`, then the intent's data, then the String
 * extra `game`, an absolute path to a file or folder it can read (J/FrontendLaunch.java:35-37, :44-46,
 * :74-75). The start sends `game` alone: the `.nup` itself, or the game folder that holds `base`, not
 * `base` (J/Pack.java:247-254). No `title_id`: with no card of that id on its Home, Swap2-Native says so
 * and ignores `game` (FrontendLaunch.java:111-121). It doesn't read the action, so it is MAIN, as for
 * other players that take their game in an extra.
 *
 * It opens the path itself (POSIX, not a content link), so [opensByPath], and it needs All files
 * access (M:3-4). Without it, it asks for that access and opens its Home without the game
 * (FrontendLaunch.java:30-33). A game it hasn't prepared, or can't, opens its Home with the game
 * added; the player taps Play there once to prepare it, and later starts go straight into the game
 * (FrontendLaunch.java:82-99, :131-136; MainActivity.java:1003-1009, :2220-2226). Foldcade can't
 * check either, so [firstPlayNote] says both.
 *
 * `.Launch` is a no-history trampoline in its own task. The game runs in a single-task GameActivity
 * in its `:game` process. The same start sent again for the game that runs brings it back
 * (GameActivity.java:694-697), so [LaunchFlag.SameStartResumes]. A different game while one runs gets
 * Swap2-Native's own "stop it first" message (GameActivity.java:698-701), so the start asks for no
 * clear-task of its own. The shell still adds one when the player may hold a game, but that reaches only
 * the trampoline's own empty task (`taskAffinity=""`), never the running game's.
 *
 * Only a linked Foldcade Thor bridge can bind the default save directory.
 */
class Swap2NativePlayer : GameIdentityPlayer {
    override val id: String = ID
    override val displayName: String = DISPLAY_NAME

    /** None: only the games [playsGame] claims, never the whole system. */
    override val platformId: String = ""
    override val packageNames: List<String> = listOf(PACKAGE)
    override val needsLocalFile: Boolean = true
    override val opensByPath: Boolean = true
    override val startDisplay: StartDisplay = StartDisplay.PickerChoice
    override val occupiesBothDisplays: Boolean = false
    override val requiresImportedGame: Boolean = false

    /** A hash says nothing about what kind of file a game is, so only a file's name claims one. */
    override fun playsGame(game: Game, fileHashes: List<RomFileHashes>): Boolean = false

    /**
     * A Switch 2 game listed as one file it starts from. A listing of several files, as a server's game
     * folder, isn't claimed: it arrives as an archive, which Swap2-Native doesn't open.
     */
    override fun playsGame(game: Game, fileHashes: List<RomFileHashes>, fileIdentities: List<RomFileIdentity>): Boolean =
        game.platformId == SWITCH_2_PLATFORM_ID && fileIdentities.singleOrNull()?.let { opensFile(it.fileName.substringAfterLast('/')) } == true

    @Volatile private var bridge: String? = null

    fun bindBridge(uri: String?): Boolean {
        if (bridge == uri) return false
        bridge = uri
        return true
    }

    override fun saveDeclarations(game: Game): List<SaveDeclaration> =
        listOfNotNull(bridge?.let { SaveDeclaration("savedata", it) })

    override fun supportsSaveSync(game: Game): Boolean = bridge != null

    override val firstPlayNote: String = FIRST_PLAY_NOTE

    override fun launchIntent(request: LaunchRequest): PlayerIntent {
        if (request.resolvedPackage !in packageNames) throw PluginException.NotFound("$DISPLAY_NAME isn’t installed.")
        val path = (request.target as? LaunchTarget.SharedFile)?.path?.takeIf { it.startsWith('/') }
            ?: throw PluginException.NotFound("$DISPLAY_NAME opens games by their place in shared storage.")
        return PlayerIntent(
            packageName = request.resolvedPackage,
            componentClass = LAUNCH_ALIAS,
            action = ACTION_MAIN,
            extras = listOf(PlayerExtra.Text(EXTRA_GAME, gamePath(path) ?: throw PluginException.NotFound(WRONG_FILE))),
            flags = setOf(LaunchFlag.NewTask, LaunchFlag.SameStartResumes),
        )
    }

    companion object {
        const val ID: String = "swap2-native"
        const val DISPLAY_NAME: String = "Swap2-Native"
        const val PACKAGE: String = "com.swap2native"

        /** The local-folder catalog's Switch 2 platform, the only one whose games it claims. */
        const val SWITCH_2_PLATFORM_ID: String = "nintendo-switch-2"

        /** The exported alias for frontends, `${applicationId}.Launch` (M:62-69). */
        const val LAUNCH_ALIAS: String = "$PACKAGE.Launch"
        const val ACTION_MAIN: String = "android.intent.action.MAIN"

        /** The game's absolute path (J/FrontendLaunch.java:74-75). */
        const val EXTRA_GAME: String = "game"

        const val WRONG_FILE: String = "$DISPLAY_NAME opens only .nup files and Switch 2 game folders."

        const val FIRST_PLAY_NOTE: String =
            "Swap2-Native is experimental. It runs only some Switch 2 games, and says so when it can’t run one.\n" +
                "1. Open Swap2-Native and tap Allow to give it All files access. Without it, no game starts.\n" +
                "2. The first time you play a game, Swap2-Native opens with the game added. Tap Play there once to prepare it. " +
                "After that, the game starts straight from Foldcade."
    }
}

/** True for a file Swap2-Native starts a game from: a `.nup`, or a game folder's `main.npdm`. */
internal fun opensFile(name: String): Boolean {
    val trimmed = name.trim()
    return trimmed.endsWith(NUP, ignoreCase = true) && trimmed.length > NUP.length || trimmed.equals(MAIN_NPDM, ignoreCase = true)
}

/**
 * What Swap2-Native's `game` extra takes for the file at [path]: a `.nup` as it is, or for a dump's
 * `<game>/base/exefs/main.npdm`, `<game>`. Null for anything else, or a dump with no folder above `base`.
 */
internal fun gamePath(path: String): String? {
    val parts = path.split('/').filter { it.isNotEmpty() }
    if (parts.isEmpty() || parts.any { it == "." || it == ".." || '\u0000' in it }) return null
    val name = parts.last()
    if (name.endsWith(NUP, ignoreCase = true) && name.length > NUP.length) return "/" + parts.joinToString("/")
    if (parts.size < 4) return null
    val (base, exefs, start) = parts.takeLast(3)
    if (!base.equals("base", ignoreCase = true) || !exefs.equals("exefs", ignoreCase = true) ||
        !start.equals(MAIN_NPDM, ignoreCase = true)) return null
    return "/" + parts.dropLast(3).joinToString("/")
}

private const val NUP = ".nup"
private const val MAIN_NPDM = "main.npdm"
