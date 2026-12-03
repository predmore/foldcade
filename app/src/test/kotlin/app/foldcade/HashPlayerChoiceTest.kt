package app.foldcade

import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.LaunchRequest
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.api.plugin.LibraryBackend
import app.foldcade.api.plugin.MemoryCredentialStore
import app.foldcade.api.plugin.PLUGIN_API_VERSION
import app.foldcade.api.plugin.Player
import app.foldcade.api.plugin.PlayerIntent
import app.foldcade.api.plugin.PluginEntry
import app.foldcade.api.plugin.RomFileHashes
import app.foldcade.host.PluginHost
import app.foldcade.language.HostScreen
import app.foldcade.language.Meaning
import app.foldcade.language.Row
import app.foldcade.language.homeGameId
import app.foldcade.language.panelRows
import app.foldcade.localfolder.LocalFolderBackend
import app.foldcade.localfolder.LocalFolderEntry
import app.foldcade.plugins.melonds.MelonDsEntry
import app.foldcade.plugins.melonds.MelonDsPlayer
import app.foldcade.plugins.retroarch.RetroArchEntry
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.*
import org.junit.Test

class HashPlayerChoiceTest {
    private val prefs = MemoryPrefs()
    private val store = SessionStore(prefs)
    private val emulator = MelonDsPlayer()
    private val matchingSha1 = "a".repeat(40)
    private val claimChecks = mutableListOf<String>()
    private val claimant = object : Player by emulator {
        override val id = "hash-player"
        override val platformId = ""
        override val displayName = "Hash Player"
        override val packageNames = listOf("test.hash.player")
        override val occupiesBothDisplays = false

        override fun playsGame(game: Game, fileHashes: List<RomFileHashes>): Boolean {
            claimChecks += game.remoteKey
            return fileHashes.any { it.sha1 == matchingSha1 }
        }

        override fun launchIntent(request: LaunchRequest): PlayerIntent =
            PlayerIntent(request.resolvedPackage, "test.hash.player.GameActivity", "android.intent.action.VIEW")
    }
    private val library = object : LibraryBackend by LocalFolderBackend() {
        override val id = "hash-library"
        override val instanceId = id

        override fun romFileHashes(game: Game): List<RomFileHashes> = when (game.remoteKey) {
            "matching" -> listOf(RomFileHashes("game.nds", matchingSha1, null, null))
            "different" -> listOf(RomFileHashes("different.nds", "b".repeat(40), null, null))
            else -> listOf(RomFileHashes("unknown.nds", null, null, null))
        }
    }
    private val host = PluginHost(Dispatchers.Unconfined, MemoryCredentialStore()).apply {
        register(LocalFolderEntry())
        register(MelonDsEntry())
        register(object : PluginEntry {
            override val apiVersion = PLUGIN_API_VERSION
            override val players: List<Player> = listOf(claimant)
            override val libraries: List<LibraryBackend> = listOf(library)
        })
    }
    private val choice = PlayerChoice(claimant.id, label = claimant.displayName)
    private val matching = Game(library.id, "matching", emulator.platformId, Availability.RemoteOnly, "Matching ROM")
    private val different = matching.copy(remoteKey = "different", label = "Different ROM")
    private val unknown = matching.copy(remoteKey = "unknown", label = "Unknown ROM")
    private val id = homeGameId(matching.backendId, matching.remoteKey)
    private val shell = shell(store)

    private fun shell(session: SessionStore) = ShellController(session, host).apply {
        setInstalledApps(emptyList(), host.playerPackageNames(), host.playerPackageNames())
        ingestLibrary(library.id, listOf(cell(matching), cell(different), cell(unknown)), emptyList())
    }

    private fun cell(game: Game, fileName: String? = null) =
        GridEntry(game.remoteKey, game.label, "", game.platformId, null, false, game, fileName)

    @Test fun installedClaimantsAreOptionsOnlyForTheExactHashedGame() {
        fun optionIds(game: Game) = shell.playerOptionsForGame(homeGameId(game.backendId, game.remoteKey), game.platformId, game).map { it.playerId }
        assertEquals(listOf(emulator.id, claimant.id), optionIds(matching))
        assertEquals(listOf(emulator.id), optionIds(different))
        claimChecks.clear()
        assertEquals(listOf(emulator.id), optionIds(unknown))
        assertTrue(claimChecks.isEmpty())
        assertEquals(emulator.id, shell.playerResolution(id, matching.platformId, game = matching).player?.id)
        assertTrue(claimChecks.isEmpty())
    }

    @Test fun pickerPersistsTheClaimAndFallsBackWhenItIsUninstalled() {
        shell.showPlatforms(library.id, emptyList())
        shell.showGames(listOf(cell(matching)))
        shell.onMeaning(Meaning.Options, HostScreen.Bottom)
        val panel = shell.model.panel!!
        val row = panelRows(panel, shell.model).indexOf(Row.OpenWith)
        assertTrue(row >= 0)
        walkPanelTo(shell, row, panel.screen)
        shell.onMeaning(Meaning.Activate, panel.screen)
        val picker = shell.model.panel!!
        val claimantRow = panelRows(picker, shell.model).indexOfFirst { it is Row.LaunchChoice && it.choice == choice }
        walkPanelTo(shell, claimantRow, picker.screen)
        shell.onMeaning(Meaning.Activate, picker.screen)
        assertEquals(choice, SessionStore(prefs).gamePlayerChoice(id))

        val restarted = shell(SessionStore(prefs))
        val chosen = restarted.effectivePlayerResolution(id, matching.platformId, game = matching)
        assertSame(claimant, chosen.player)
        val target = LaunchTarget.ContentUri("content://test/game.nds")
        val launch = planPlayerLaunch(chosen.player!!, matching, target, host.playerPackageNames(), false, false) as PlayerLaunch.Ready
        assertEquals(claimant.packageNames.single(), launch.intent.packageName)

        restarted.setInstalledApps(emptyList(), host.playerPackageNames(), emulator.packageNames.toSet())
        val fallback = restarted.effectivePlayerResolution(id, matching.platformId, game = matching)
        assertEquals(emulator.id, fallback.player?.id)
        assertEquals(listOf(choice), fallback.skipped)
        assertEquals(choice, SessionStore(prefs).gamePlayerChoice(id))
        restarted.setInstalledApps(emptyList(), host.playerPackageNames(), host.playerPackageNames())
        assertSame(claimant, restarted.effectivePlayerResolution(id, matching.platformId, game = matching).player)
        restarted.setGamePlayerChoice(id, null)
        assertNull(SessionStore(prefs).gamePlayerChoice(id))
        assertEquals(emulator.id, restarted.effectivePlayerResolution(id, matching.platformId, game = matching).player?.id)
    }

    @Test fun defaultUsesALoneClaimantOnlyForAMatchingCopy() {
        shell.setInstalledApps(emptyList(), host.playerPackageNames(), claimant.packageNames.toSet())
        shell.showPlatforms(library.id, emptyList())
        shell.showGames(listOf(cell(matching)))
        assertNull(shell.model.tileActions?.openWith?.selected)
        assertSame(claimant, shell.effectivePlayerResolution(id, matching.platformId, game = matching).player)
        assertEquals(choice.label, shell.effectiveGamePlayerLabel(shell.focusedGame()!!, pressed = matching))
        assertNull(shell.effectiveGamePlayerLabel(shell.focusedGame()!!, pressed = different))
        assertNull(shell.effectiveGamePlayerLabel(shell.focusedGame()!!, pressed = unknown))
    }

    @Test fun soleRetroArchPlayerWithoutAKnownCoreListDoesNotOfferARedundantChoice() {
        val retroArch = RetroArchEntry()
        host.register(retroArch)
        shell.setInstalledApps(emptyList(), host.playerPackageNames(), retroArch.players.flatMap { it.packageNames }.toSet())
        shell.showPlatforms(library.id, emptyList())
        shell.showGames(listOf(cell(different)))
        assertEquals("RetroArch", shell.playerOptionsForGame(homeGameId(library.id, different.remoteKey),
            different.platformId, different).single().label)
        assertTrue(shell.effectiveGamePlayerLabel(shell.focusedGame()!!, pressed = different).orEmpty().endsWith("(RetroArch)"))
        assertNull(shell.model.tileActions?.openWith?.selected)
    }

    @Test fun labelTracksThePressedCopyAndThenTheRunningPlayer() {
        val local = matching.copy(backendId = LocalFolderBackend.ID, remoteKey = "local", availability = Availability.LocalOnly)
        shell.ingestLibrary(library.id, listOf(cell(matching, "game.nds")), emptyList())
        shell.ingestLibrary(local.backendId, listOf(cell(local, "game.nds")), emptyList())
        val tile = shell.tileOf(id)
        assertEquals(tile, shell.tileOf(homeGameId(local.backendId, local.remoteKey)))
        shell.setGamePlayerChoice(tile, choice)
        val home = ShelfGame(tile, matching.label, "", matching.platformId)
        val emulatorLabel = emulator.displayName
        assertEquals(emulatorLabel, shell.effectiveGamePlayerLabel(home))
        assertEquals(choice.label, shell.effectiveGamePlayerLabel(home, pressed = matching))
        shell.runningPlayer = { claimant.takeIf { _ -> it == tile } }
        assertEquals(choice.label, shell.effectiveGamePlayerLabel(home))
        shell.setInstalledApps(emptyList(), host.playerPackageNames(), emulator.packageNames.toSet())
        assertEquals(emulatorLabel, shell.effectiveGamePlayerLabel(home, pressed = matching))
    }
}
