package app.foldcade

import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.LibraryBackend
import app.foldcade.api.plugin.MemoryCredentialStore
import app.foldcade.api.plugin.PLUGIN_API_VERSION
import app.foldcade.api.plugin.PluginEntry
import app.foldcade.api.plugin.RomFileHashes
import app.foldcade.api.plugin.RomFileIdentity
import app.foldcade.host.PluginHost
import app.foldcade.language.HeroSubject
import app.foldcade.language.RecompSetting
import app.foldcade.language.homeGameId
import app.foldcade.localfolder.LocalFolderBackend
import app.foldcade.localfolder.LocalFolderEntry
import app.foldcade.plugins.eden.EdenEntry
import app.foldcade.plugins.recomp.RecompEntry
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.*
import org.junit.Test

class PeanutsPlayerChoiceTest {
    private val files = mapOf(
        "raw" to "Race [0100152000022000].xci",
        "other" to "Unknown [0100000000000000].nsp",
        "shortcut" to "Adventure [01007EF00011E000].nutshell",
        "prepared" to "Game.nup",
    )
    private val library = object : LibraryBackend by LocalFolderBackend() {
        override val id = "peanuts-library"
        override val instanceId = id
        override fun romFileIdentities(game: Game) = listOfNotNull(files[game.remoteKey]?.let { RomFileIdentity(it) })
        override fun romFileHashes(game: Game) = if (game.remoteKey == "legacy") {
            listOf(RomFileHashes("Race [0100152000022000].xci", "0".repeat(40), null, null))
        } else emptyList()
    }
    private val host = PluginHost(Dispatchers.Unconfined, MemoryCredentialStore()).apply {
        register(LocalFolderEntry())
        register(EdenEntry())
        register(RecompEntry())
        register(object : PluginEntry {
            override val apiVersion = PLUGIN_API_VERSION
            override val libraries = listOf(library)
        })
    }
    private val peanuts = requireNotNull(host.player(PEANUTS_PLAYER))
    private val pkg = peanuts.packageNames.single()
    private val store = SessionStore(MemoryPrefs())
    private fun game(key: String) = Game(library.id, key, "nintendo-switch",
        if (key == "legacy") Availability.RemoteOnly else Availability.LocalOnly, "Game $key")
    private fun id(key: String) = homeGameId(library.id, key)
    private fun shell(key: String, installed: Boolean = true) = ShellController(store, host).apply {
        val packages = host.playerPackageNames()
        setInstalledApps(emptyList(), packages, if (installed) packages else packages - pkg)
        setRecomps(listOf(RecompSetting("peanuts-native", "Peanuts Native", pkg, "switch", "Back up in Peanuts.")))
        val entry = GridEntry(key, key, "", "nintendo-switch", null, false, game(key))
        ingestLibrary(library.id, listOf(entry), emptyList())
        showPlatforms(library.id, emptyList())
        showGames(listOf(entry))
    }

    @Test fun openWithOffersPeanutsOnlyForRecognizedGamesWhenInstalled() {
        val shell = shell("raw")
        val hero = (shell.focusedHero() as HeroSubject.Item).item
        assertEquals("Eden Duo", hero.playerLabel)
        assertEquals("Peanuts Native available in Y › Open with", hero.recompLabel)
        val choices = requireNotNull(shell.model.tileActions?.openWith).options
        assertTrue(choices.any { it.playerId == "eden" })
        assertTrue(choices.any { it.playerId == "eden-duo" })
        val peanutsChoice = choices.single { it.playerId == PEANUTS_PLAYER }
        assertEquals("4.0.0, 4.0.1", host.peanutsGame(game("raw"))?.title?.updates)
        shell.setGamePlayerChoice(id("raw"), peanutsChoice)
        assertSame(peanuts, shell.playerResolution(id("raw"), "switch", game = game("raw")).player)
        assertNull((shell.focusedHero() as HeroSubject.Item).item.recompLabel)
        assertFalse(shell("other").playerOptionsForGame(id("other"), "switch", game("other")).any { it.playerId == PEANUTS_PLAYER })
        assertFalse(shell("raw", false).playerOptionsForGame(id("raw"), "switch", game("raw")).any { it.playerId == PEANUTS_PLAYER })
    }

    @Test fun remoteGameUsesTheOriginalFilenameForOpenWith() {
        val shell = shell("legacy")
        assertTrue(shell.playerOptionsForGame(id("legacy"), "switch", game("legacy")).any { it.playerId == PEANUTS_PLAYER })
        assertNull(store.gamePlayerChoice(id("legacy")))
    }

    @Test fun nativeFilesNeverGoToTheDefaultSwitchEmulatorOrAnotherPort() {
        store.setSystemPlayerChoice("nintendo-switch", PlayerChoice("eden", label = "Eden"))
        for (key in listOf("shortcut", "prepared")) {
            val shell = shell(key)
            assertEquals(listOf(PEANUTS_PLAYER), shell.playerOptionsForGame(id(key), "switch", game(key)).map { it.playerId })
            assertSame(peanuts, shell.playerResolution(id(key), "switch", game = game(key)).player)
            assertNull(shell(key, installed = false).playerResolution(id(key), "switch", game = game(key)).player)
        }
    }
}
