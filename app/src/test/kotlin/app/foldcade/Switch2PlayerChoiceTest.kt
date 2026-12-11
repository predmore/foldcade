package app.foldcade

import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.LibraryBackend
import app.foldcade.api.plugin.MemoryCredentialStore
import app.foldcade.api.plugin.PLUGIN_API_VERSION
import app.foldcade.api.plugin.PluginEntry
import app.foldcade.api.plugin.RomFileIdentity
import app.foldcade.host.PluginHost
import app.foldcade.language.homeGameId
import app.foldcade.localfolder.LocalFolderBackend
import app.foldcade.localfolder.LocalFolderEntry
import app.foldcade.plugins.hokkaido.HokkaidoEntry
import app.foldcade.plugins.hokkaido.HokkaidoPlayer
import app.foldcade.plugins.swap2native.Swap2NativeEntry
import app.foldcade.plugins.swap2native.Swap2NativePlayer
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.*
import org.junit.Test

/**
 * Hokkaido stays every Switch 2 game's player. Swap2-Native is offered beside it under Open with
 * for a `.nup` or a game folder, and opens one only when chosen for it.
 */
class Switch2PlayerChoiceTest {
    private val files = mapOf("nup" to "Foldcade Test.nup", "dump" to "main.npdm", "nsp" to "Foldcade Test.nsp", "xci" to "Foldcade Test.xci")
    private val library = object : LibraryBackend by LocalFolderBackend() {
        override val id = "switch2-library"
        override val instanceId = id
        override fun romFileIdentities(game: Game): List<RomFileIdentity> = listOfNotNull(files[game.remoteKey]?.let(::RomFileIdentity))
    }
    private val host = PluginHost(Dispatchers.Unconfined, MemoryCredentialStore()).apply {
        register(LocalFolderEntry())
        register(HokkaidoEntry())
        register(Swap2NativeEntry())
        register(object : PluginEntry {
            override val apiVersion = PLUGIN_API_VERSION
            override val libraries: List<LibraryBackend> = listOf(library)
        })
    }
    private val hokkaido = HokkaidoPlayer.ID
    private val swap2 = Swap2NativePlayer.ID

    private fun game(key: String) = Game(library.id, key, "nintendo-switch-2", Availability.LocalOnly, "Foldcade Test $key")
    private val nup = game("nup")
    private val dump = game("dump")
    private val packages = listOf(game("nsp"), game("xci"))

    private fun shell(vararg installed: String) = ShellController(SessionStore(MemoryPrefs()), host).apply {
        setInstalledApps(emptyList(), host.playerPackageNames(), installed.toSet())
        ingestLibrary(library.id, (listOf(nup, dump) + packages).map { GridEntry(it.remoteKey, it.label, "", it.platformId, null, false, it) },
            emptyList())
    }

    private fun ShellController.default(game: Game) =
        playerResolution(homeGameId(game.backendId, game.remoteKey), game.platformId, game = game).player?.id

    private fun ShellController.options(game: Game) =
        playerOptionsForGame(homeGameId(game.backendId, game.remoteKey), game.platformId, game).map { it.playerId }

    @Test fun hokkaidoStaysTheDefaultWithSwap2NativeBesideItForNupsAndGameFolders() {
        val shell = shell(HokkaidoPlayer.PACKAGE, Swap2NativePlayer.PACKAGE)
        for (game in listOf(nup, dump)) {
            assertEquals(game.label, hokkaido, shell.default(game))
            assertEquals(game.label, listOf(hokkaido, swap2), shell.options(game))
        }
        for (game in packages) {
            assertEquals(game.label, hokkaido, shell.default(game))
            assertEquals(game.label, listOf(hokkaido), shell.options(game))
        }
    }

    @Test fun swap2NativeAloneIsNeverTheDefault() {
        val shell = shell(Swap2NativePlayer.PACKAGE)
        for (game in listOf(nup, dump) + packages) {
            // Nothing opens it on its own: the missing-player dialog names Hokkaido.
            assertEquals(game.label, hokkaido, shell.default(game))
        }
        assertEquals(listOf(swap2), shell.options(nup))
        assertEquals(listOf(swap2), shell.options(dump))
        assertEquals(emptyList<String>(), shell.options(packages.first()))
    }

    @Test fun choosingSwap2NativeForAGameSticksForThatGameAlone() {
        val shell = shell(HokkaidoPlayer.PACKAGE, Swap2NativePlayer.PACKAGE)
        val id = homeGameId(nup.backendId, nup.remoteKey)
        shell.setGamePlayerChoice(id, PlayerChoice(swap2, label = "Swap2-Native"))
        val chosen = shell.playerResolution(id, nup.platformId, game = nup)
        assertEquals(swap2, chosen.player?.id)
        assertEquals(PlayerChoiceSource.Game, chosen.source)
        assertEquals(hokkaido, shell.default(dump))
        // Uninstalled, the choice gives way to Hokkaido and is kept.
        shell.setInstalledApps(emptyList(), host.playerPackageNames(), setOf(HokkaidoPlayer.PACKAGE))
        assertEquals(hokkaido, shell.playerResolution(id, nup.platformId, game = nup).player?.id)
    }

    @Test fun aChoiceOfSwap2NativeForAPackageIsNotHonored() {
        val shell = shell(HokkaidoPlayer.PACKAGE, Swap2NativePlayer.PACKAGE)
        val nsp = packages.first()
        val id = homeGameId(nsp.backendId, nsp.remoteKey)
        shell.setGamePlayerChoice(id, PlayerChoice(swap2, label = "Swap2-Native"))
        assertEquals(hokkaido, shell.playerResolution(id, nsp.platformId, game = nsp).player?.id)
    }
}
