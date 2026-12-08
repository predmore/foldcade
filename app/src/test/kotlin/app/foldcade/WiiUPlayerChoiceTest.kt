package app.foldcade

import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.MemoryCredentialStore
import app.foldcade.host.PluginHost
import app.foldcade.language.HostScreen
import app.foldcade.language.Meaning
import app.foldcade.language.PlayerChoiceCopy
import app.foldcade.language.Row
import app.foldcade.language.homeGameId
import app.foldcade.language.panelRows
import app.foldcade.localfolder.LocalFolderBackend
import app.foldcade.localfolder.LocalFolderEntry
import app.foldcade.plugins.fractal.FractalEntry
import app.foldcade.plugins.fractal.FractalPlayer
import app.foldcade.plugins.recomp.RecompEntry
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.*
import org.junit.Test

/**
 * Wind Waker HD keeps its recomp as the default when it is installed, with Fractal beside it
 * under Open with; every other Wii U game opens in Fractal.
 */
class WiiUPlayerChoiceTest {
    private val host = PluginHost(Dispatchers.Unconfined, MemoryCredentialStore()).apply {
        register(LocalFolderEntry())
        register(FractalEntry())
        register(RecompEntry())
    }
    private val wwhd = "recomp.wwhd-recomp-android"
    private val wwhdPackage = "org.wwhdrecomp.app"
    private val fractal = FractalPlayer.ID

    private fun game(key: String, label: String) = Game(LocalFolderBackend.ID, key, "wiiu", Availability.LocalOnly, label)
    private val windWaker = game("ww", "The Legend of Zelda: The Wind Waker HD")
    private val other = game("other", "Foldcade Test Title")

    private fun shell(vararg installed: String) = ShellController(SessionStore(MemoryPrefs()), host).apply {
        setInstalledApps(emptyList(), host.playerPackageNames(), installed.toSet())
        ingestLibrary(LocalFolderBackend.ID, listOf(windWaker, other).map { GridEntry(it.remoteKey, it.label, "", it.platformId, null, false, it) },
            emptyList())
    }

    private fun ShellController.default(game: Game) =
        playerResolution(homeGameId(game.backendId, game.remoteKey), game.platformId, game = game).player?.id

    private fun ShellController.options(game: Game) =
        playerOptionsForGame(homeGameId(game.backendId, game.remoteKey), game.platformId, game).map { it.playerId }

    @Test fun theRecompStaysWindWakerHdsDefaultWithFractalBesideIt() {
        val shell = shell(wwhdPackage, FractalPlayer.PACKAGE)
        assertEquals(wwhd, shell.default(windWaker))
        assertEquals(listOf(wwhd, fractal), shell.options(windWaker))
        assertEquals(fractal, shell.default(other))
        assertEquals(listOf(fractal), shell.options(other))
    }

    @Test fun withoutTheRecompEveryWiiUGameOpensInFractal() {
        val shell = shell(FractalPlayer.PACKAGE)
        for (game in listOf(windWaker, other)) {
            assertEquals(game.label, fractal, shell.default(game))
            assertEquals(game.label, listOf(fractal), shell.options(game))
        }
    }

    @Test fun withoutFractalTheRecompStillOpensItsGame() {
        val shell = shell(wwhdPackage)
        assertEquals(wwhd, shell.default(windWaker))
        assertEquals(listOf(wwhd), shell.options(windWaker))
        // Nothing installed opens the other game: the missing-player dialog names Fractal.
        assertEquals(fractal, shell.default(other))
        assertEquals(emptyList<String>(), shell.options(other))
    }

    @Test fun choosingFractalForWindWakerHdSticks() {
        val shell = shell(wwhdPackage, FractalPlayer.PACKAGE)
        val id = homeGameId(windWaker.backendId, windWaker.remoteKey)
        shell.setGamePlayerChoice(id, PlayerChoice(fractal, label = "Fractal"))
        assertEquals(fractal, shell.playerResolution(id, windWaker.platformId, game = windWaker).player?.id)
        assertEquals(PlayerChoiceSource.Game, shell.playerResolution(id, windWaker.platformId, game = windWaker).source)
        // Another Wii U game is unaffected.
        assertEquals(fractal, shell.default(other))
    }

    @Test fun openWithListsTheRecompFirstAndFractalAsExperimental() {
        val shell = shell(wwhdPackage, FractalPlayer.PACKAGE)
        shell.showPlatforms(LocalFolderBackend.ID, emptyList())
        shell.showGames(listOf(GridEntry(windWaker.remoteKey, windWaker.label, "", windWaker.platformId, null, false, windWaker)))
        shell.onMeaning(Meaning.Options, HostScreen.Bottom)
        val panel = shell.model.panel!!
        walkPanelTo(shell, panelRows(panel, shell.model).indexOf(Row.OpenWith), panel.screen)
        shell.onMeaning(Meaning.Activate, panel.screen)
        val rows = panelRows(shell.model.panel!!, shell.model)
        val section = rows.indexOf(Row.LaunchSection(PlayerChoiceCopy.playsThisGame))
        assertTrue(rows.toString(), section >= 0)
        val choices = rows.drop(section + 1).takeWhile { it is Row.LaunchChoice }.map { it as Row.LaunchChoice }
        assertEquals(listOf(wwhd, fractal), choices.map { it.choice?.playerId })
        assertEquals(listOf(null, "Experimental"), choices.map { it.caption })
    }
}
