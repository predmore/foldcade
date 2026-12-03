// SPDX-License-Identifier: MIT

package app.foldcade.plugins.recomp

import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.LaunchFlag
import app.foldcade.api.plugin.LaunchRequest
import app.foldcade.api.plugin.PLUGIN_API_MINOR
import app.foldcade.api.plugin.PLUGIN_API_VERSION
import app.foldcade.api.plugin.Player
import app.foldcade.api.plugin.PlayerIntent
import app.foldcade.api.plugin.PluginEntry
import app.foldcade.api.plugin.PluginException
import app.foldcade.api.plugin.RomFileHashes
import app.foldcade.api.plugin.SaveDeclaration
import app.foldcade.api.plugin.StartDisplay

/** The host checks package availability each time it offers a registered player. */
class RecompEntry : PluginEntry {
    override val apiVersion = PLUGIN_API_VERSION
    override val apiMinor = PLUGIN_API_MINOR
    override val players: List<Player> = RecompCatalog.entries.map(::RecompPlayer)
}

class RecompPlayer(val entry: RecompCatalogEntry) : Player {
    override val id = "recomp.${entry.id}"
    override val displayName = entry.title
    override val platformId = ""
    override val packageNames = listOf(entry.packageId)
    // The shell makes the ROM available for folder placement or manual pickup.
    override val needsLocalFile = true
    override val startDisplay = StartDisplay.Primary
    override val occupiesBothDisplays = false
    override val requiresImportedGame = false

    override fun playsGame(game: Game, fileHashes: List<RomFileHashes>): Boolean =
        game.platformId.recompPlatformId() == entry.platformId.recompPlatformId() && fileHashes.any(entry::matches)

    override fun saveDeclarations(game: Game): List<SaveDeclaration> = emptyList()

    override fun launchIntent(request: LaunchRequest): PlayerIntent {
        if (request.resolvedPackage != entry.packageId) {
            throw PluginException.NotFound("${entry.title} is not installed.")
        }
        return PlayerIntent(
            packageName = entry.packageId,
            componentClass = entry.mainActivity,
            action = "android.intent.action.MAIN",
            flags = setOf(LaunchFlag.NewTask),
        )
    }
}

/** Local folders and RomM with platform alignment use the host's canonical N64 id. */
private fun String.recompPlatformId(): String = when (val id = lowercase()) {
    "nintendo-64" -> "n64"
    else -> id
}
