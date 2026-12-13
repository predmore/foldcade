// SPDX-License-Identifier: MIT

package app.foldcade.plugins.recomp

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

/** The host checks package availability each time it offers a registered player. */
class RecompEntry : PluginEntry {
    override val apiVersion = PLUGIN_API_VERSION
    override val apiMinor = PLUGIN_API_MINOR
    override val players: List<Player> = RecompCatalog.allEntries.map { entry ->
        when {
            entry.id == "peanuts-native" -> PeanutsRecompPlayer(entry)
            entry.ownApp && entry.packageId == UnleashedRecompPlayer.PACKAGE -> UnleashedRecompPlayer(entry)
            else -> RecompPlayer(entry)
        }
    }
}

open class RecompPlayer(val entry: RecompCatalogEntry) : GameIdentityPlayer {
    override val id = "recomp.${entry.id}"
    override val displayName: String get() = installedLabel ?: entry.title

    /**
     * The installed app's own label, which names an app the player installed themselves
     * ([RecompCatalogEntry.ownApp]). The host sets it each time it reads installed apps.
     */
    @Volatile
    var installedLabel: String? = null
    override val platformId = ""
    override val packageNames = listOf(entry.packageId)
    // The shell makes the ROM available for folder placement or manual pickup.
    override val needsLocalFile = true
    override val startDisplay = StartDisplay.Primary
    override val occupiesBothDisplays = false
    override val requiresImportedGame = false

    override fun playsGame(game: Game, fileHashes: List<RomFileHashes>): Boolean =
        entry.matches(game, fileHashes)

    override fun playsGame(game: Game, fileHashes: List<RomFileHashes>, fileIdentities: List<RomFileIdentity>): Boolean =
        entry.matches(game, fileHashes, fileIdentities)

    override fun saveDeclarations(game: Game): List<SaveDeclaration> = emptyList()

    override fun launchIntent(request: LaunchRequest): PlayerIntent = launchIntent(request, romSha1 = null)

    /**
     * Hands the game over the way the port takes it (see [RecompHandoff]). [romSha1] chooses the
     * game for a port that takes a link. Without what its handoff needs, the port opens at its main screen.
     */
    fun launchIntent(request: LaunchRequest, romSha1: String?): PlayerIntent {
        if (request.resolvedPackage != entry.packageId) {
            throw PluginException.NotFound("$displayName is not installed.")
        }
        val main = PlayerIntent(
            packageName = entry.packageId,
            componentClass = entry.mainActivity,
            action = "android.intent.action.MAIN",
            flags = setOf(LaunchFlag.NewTask),
        )
        val target = request.target
        return when (entry.handoff) {
            RecompHandoff.FILE_URI -> when (target) {
                is LaunchTarget.ContentUri -> target.uri
                is LaunchTarget.SharedFile -> target.uri
                else -> null
            }?.let { uri ->
                main.copy(
                    componentClass = entry.handoffActivity,
                    action = VIEW,
                    dataUri = uri,
                    grantReadUri = true,
                    mimeType = entry.handoffMimeType,
                )
            }
            RecompHandoff.GAME_URI -> entry.gameUri(romSha1)?.let { link ->
                main.copy(componentClass = entry.handoffActivity, action = VIEW, dataUri = link)
            }
            // Peanuts' .Launch reads prepared containers and frontend entries. Ordinary
            // Switch dumps have to be imported from its Library, even if they end in .nsp.
            RecompHandoff.FILE_PATH -> (target as? LaunchTarget.SharedFile)
                ?.takeIf { entry.id != "peanuts-native" || PeanutsCatalog.isNativeFile(it.path) }
                ?.let { file ->
                    main.copy(
                        componentClass = entry.handoffActivity,
                        extras = listOf(PlayerExtra.Text(requireNotNull(entry.handoffExtra), file.path)),
                    )
                }
            null -> null
        } ?: main
    }

    /** The public Peanuts launcher looks this ID up in its own library, even if the dump moved. */
    fun peanutsLaunch(request: LaunchRequest, title: PeanutsTitle): PlayerIntent {
        require(entry.id == "peanuts-native")
        return launchIntent(request).copy(
            componentClass = entry.handoffActivity,
            extras = listOf(PlayerExtra.Text("title_id", title.titleId)),
        )
    }

    private companion object {
        const val VIEW = "android.intent.action.VIEW"
    }
}
