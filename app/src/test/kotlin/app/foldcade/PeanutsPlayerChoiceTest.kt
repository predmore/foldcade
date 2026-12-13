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
import app.foldcade.language.Effect
import app.foldcade.language.HeroSubject
import app.foldcade.language.HostScreen
import app.foldcade.language.Meaning
import app.foldcade.language.RecompSetting
import app.foldcade.language.Row
import app.foldcade.language.SettingsInner
import app.foldcade.language.homeGameId
import app.foldcade.language.panelRows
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

    private fun ShellController.activatePeanuts(): Effect? {
        onMeaning(Meaning.Options, HostScreen.Bottom)
        val panel = requireNotNull(model.panel)
        val row = panelRows(panel, model).indexOf(Row.Peanuts)
        assertTrue(row >= 0)
        walkPanelTo(this, row, panel.screen)
        return onMeaning(Meaning.Activate, panel.screen)
    }

    @Test fun uninstalledOpensTheVerifiedPageAndChecksTheRelease() {
        val shell = shell("raw", installed = false)
        assertEquals("Y › Get Peanuts Native", (shell.focusedHero() as HeroSubject.Item).item.recompLabel)
        assertEquals(Effect.CheckPluginRelease(pkg, onlyIfStale = true), shell.activatePeanuts())
        assertEquals(SettingsInner.Recomp(pkg), shell.model.settings?.inner)
        assertNull(store.gamePlayerChoice(id("raw")))
    }

    @Test fun buildAsksForThePressedGameWithoutChangingThePlayerInAdvance() {
        val shell = shell("raw")
        val hero = (shell.focusedHero() as HeroSubject.Item).item
        assertEquals("Eden", hero.playerLabel)
        assertEquals("Y › Build in Peanuts", hero.recompLabel)
        assertEquals("eden", shell.playerResolution(id("raw"), "switch", game = game("raw")).player?.id)
        assertEquals(Effect.BuildInPeanuts(id("raw")), shell.activatePeanuts())
        assertNull(store.gamePlayerChoice(id("raw")))
        assertNull(shell.model.panel)
        assertEquals("4.0.0, 4.0.1", host.peanutsGame(game("raw"))?.title?.updates)
        assertNull(shell("other").model.tileActions?.peanuts)
    }

    @Test fun openingSetupDoesNotClaimTheGameIsBuiltOrReplaceItsPlayer() {
        val title = requireNotNull(host.peanutsGame(game("raw"))?.title)
        val eden = PlayerChoice("eden", label = "Eden")
        store.setGamePlayerChoice(id("raw"), eden)
        store.notePeanutsHandoff(title, play = false)
        assertTrue(store.peanutsSetupOpened(title))
        assertFalse(store.peanutsPlayChosen(title))
        assertEquals(eden, store.gamePlayerChoice(id("raw")))
        assertTrue(shell("raw").model.tileActions?.peanuts?.opened == true)
        store.notePeanutsHandoff(title, play = true)
        assertTrue(store.peanutsPlayChosen(title))
        assertFalse(store.peanutsPlayChosen(title.copy(titleId = "0100000000010000")))
    }

    @Test fun remoteGameUsesTheSameFilenameForTheDownloadActionAndThePlayerClaim() {
        val shell = shell("legacy")
        assertEquals("Download for Peanuts", shell.model.tileActions?.peanuts?.label)
        assertTrue(shell.playerOptionsForGame(id("legacy"), "switch", game("legacy")).any { it.playerId == PEANUTS_PLAYER })
        assertEquals(Effect.BuildInPeanuts(id("legacy")), shell.activatePeanuts())
        assertNull(store.gamePlayerChoice(id("legacy")))
    }

    @Test fun playingWithPeanutsAsTheDefaultRetiresOnlyTheHint() {
        val shell = shell("raw")
        shell.setInstalledApps(emptyList(), host.playerPackageNames(), setOf(pkg))
        fun hero() = (shell.focusedHero() as HeroSubject.Item).item
        assertEquals("Peanuts Native", hero().playerLabel)
        assertEquals("Y › Build in Peanuts", hero().recompLabel)
        val title = requireNotNull(host.peanutsGame(game("raw"))?.title)
        store.notePeanutsHandoff(title, play = false)
        assertEquals("Y › Build or play in Peanuts", hero().recompLabel)
        store.notePeanutsHandoff(title, play = true)
        assertNull(store.gamePlayerChoice(id("raw")))
        assertNull(hero().recompLabel)
        assertEquals(Effect.BuildInPeanuts(id("raw")), shell.activatePeanuts())
    }

    @Test fun nativeFilesNeverGoToTheDefaultSwitchEmulatorOrAnotherPort() {
        store.setSystemPlayerChoice("nintendo-switch", PlayerChoice("eden", label = "Eden"))
        for (key in listOf("shortcut", "prepared")) {
            val shell = shell(key)
            assertNull(shell.model.tileActions?.peanuts)
            assertEquals(listOf(PEANUTS_PLAYER), shell.playerOptionsForGame(id(key), "switch", game(key)).map { it.playerId })
            assertSame(peanuts, shell.playerResolution(id(key), "switch", game = game(key)).player)
            assertNull(shell(key, installed = false).playerResolution(id(key), "switch", game = game(key)).player)
        }
    }
}
