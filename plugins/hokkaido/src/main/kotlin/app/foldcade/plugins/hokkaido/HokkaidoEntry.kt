package app.foldcade.plugins.hokkaido

import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.LaunchFlag
import app.foldcade.api.plugin.LaunchRequest
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.api.plugin.PLUGIN_API_MINOR
import app.foldcade.api.plugin.PLUGIN_API_VERSION
import app.foldcade.api.plugin.Player
import app.foldcade.api.plugin.PlayerIntent
import app.foldcade.api.plugin.PluginEntry
import app.foldcade.api.plugin.PluginException
import app.foldcade.api.plugin.SaveDeclaration
import app.foldcade.api.plugin.StartDisplay

/**
 * Nintendo Switch 2 player for Hokkaido. The platform id is the local-folder catalog's
 * `nintendo-switch-2`. This entry does not declare that platform again, and does not scan a folder.
 *
 * This bundled entry is licensed under MIT. Hokkaido itself is GPL-3.0; Foldcade only
 * installs its published release and starts it by intent.
 */
class HokkaidoEntry : PluginEntry {
    override val apiVersion: Int = PLUGIN_API_VERSION
    override val apiMinor: Int = PLUGIN_API_MINOR

    val player: HokkaidoPlayer = HokkaidoPlayer()

    override val players: List<Player> = listOf(player)
}

/**
 * Hokkaido (read from 0.8.1). It keeps the application id `dev.lichii.android` from its
 * earlier name, so installs update in place.
 *
 * The launch starts its exported `EmulationActivity` with `VIEW`, the game's content URI as
 * `application/octet-stream`, and a read grant, the same filter that frontends use. Hokkaido
 * reads no file path. It then starts the game on the engine chosen for it in Hokkaido, its own
 * or Banana Native, handing the start on to its home screen for the latter. Foldcade doesn't
 * choose the engine.
 *
 * The activity is single-top, and any start that carries a file while a game runs is taken as
 * a switch to that file. So the flags clear its task: a new game replaces the running one the
 * way Xendroid+'s does. The start isn't sent again to resume ([LaunchFlag.SameStartResumes]),
 * since that would load the game over itself; the shell resumes through Hokkaido's launcher,
 * which is a different activity.
 *
 * Saves aren't synced. Both engines keep them under Hokkaido's own data folder, by title id,
 * but a Switch 2 game file doesn't name its title, and reading it from the file needs the
 * console's keys. Foldcade doesn't guess which save is whose, so this player declares none and
 * the shell shows the game as played on this device only.
 *
 * Hokkaido needs the player's own keys and firmware, set up in Hokkaido, before any game starts.
 * Foldcade can't check that, so [firstPlayNote] says it once.
 */
class HokkaidoPlayer : Player {
    override val id: String = ID
    override val displayName: String = DISPLAY_NAME
    override val platformId: String = PLATFORM_ID
    override val packageNames: List<String> = listOf(PACKAGE)
    override val needsLocalFile: Boolean = true
    override val startDisplay: StartDisplay = StartDisplay.PickerChoice
    override val occupiesBothDisplays: Boolean = false
    override val requiresImportedGame: Boolean = false

    override fun saveDeclarations(game: Game): List<SaveDeclaration> = emptyList()

    override fun supportsSaveSync(game: Game): Boolean = false

    override val firstPlayNote: String = FIRST_PLAY_NOTE

    override fun launchIntent(request: LaunchRequest): PlayerIntent {
        if (request.resolvedPackage !in packageNames) throw PluginException.NotFound("$DISPLAY_NAME isn’t installed.")
        val uri = (request.target as? LaunchTarget.ContentUri)?.uri?.takeIf { it.startsWith("content:") }
            ?: throw PluginException.NotFound("$DISPLAY_NAME opens games from a content link.")
        return PlayerIntent(
            packageName = request.resolvedPackage,
            componentClass = EMULATION_ACTIVITY,
            action = ACTION_VIEW,
            dataUri = uri,
            mimeType = MIME_TYPE,
            grantReadUri = true,
            flags = setOf(LaunchFlag.NewTask, LaunchFlag.ClearTop, LaunchFlag.ClearTask),
        )
    }

    companion object {
        const val ID: String = "hokkaido"
        const val DISPLAY_NAME: String = "Hokkaido"
        const val PLATFORM_ID: String = "nintendo-switch-2"
        const val PACKAGE: String = "dev.lichii.android"

        const val EMULATION_ACTIVITY: String = "org.yuzu.yuzu_emu.activities.EmulationActivity"
        const val ACTION_VIEW: String = "android.intent.action.VIEW"
        const val MIME_TYPE: String = "application/octet-stream"

        const val FIRST_PLAY_NOTE: String =
            "Hokkaido is experimental, and its authors haven’t tested it on the AYN Thor. It needs Android 13 and Vulkan 1.3. " +
                "A game’s first start can take a while.\n" +
                "1. Open Hokkaido and add your keys and firmware. Dump them from your own console. Foldcade doesn’t provide them.\n" +
                "2. If games look wrong, try another GPU driver in Hokkaido’s settings."
    }
}
