package app.foldcade

import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.MemoryCredentialStore
import app.foldcade.host.PluginHost
import app.foldcade.language.HostScreen
import app.foldcade.language.Meaning
import app.foldcade.language.PlayerChoiceCopy
import app.foldcade.language.Row
import app.foldcade.api.plugin.SaveSyncState
import app.foldcade.language.SaveStatus
import app.foldcade.language.UnconfirmedWhy
import app.foldcade.language.saveStatusLine
import app.foldcade.language.homeGameId
import app.foldcade.language.panelRows
import app.foldcade.localfolder.LocalFolderBackend
import app.foldcade.localfolder.LocalFolderEntry
import app.foldcade.plugins.recomp.RecompEntry
import app.foldcade.plugins.xendroid.XendroidEntry
import app.foldcade.plugins.xendroid.XendroidPlayer
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.*
import org.junit.Test

/**
 * Xbox 360 games with a port made for them keep it first, and Xendroid+ beside it; every
 * other Xbox 360 game opens in Xendroid+.
 */
class Xbox360PlayerChoiceTest {
    private val host = PluginHost(Dispatchers.Unconfined, MemoryCredentialStore()).apply {
        register(LocalFolderEntry())
        register(XendroidEntry())
        register(RecompEntry())
    }
    private val skatePort = "recomp.skate3-mobile"
    private val skatePackage = "chat.buku.skate3"
    // The player's own Sonic Unleashed app, which Foldcade never names.
    private val ownPort = "recomp.byo-xbox360-b"
    private val ownPackage = "com.sega.sonicunr"
    private val xendroid = XendroidPlayer.ID

    private fun game(key: String, label: String) = Game(LocalFolderBackend.ID, key, "xbox360", Availability.LocalOnly, label)
    private val skate = game("skate", "Skate 3")
    private val sonic = game("sonic", "Sonic Unleashed")
    private val halo = game("halo", "Halo 3")

    private fun shell(vararg installed: String, store: SessionStore = SessionStore(MemoryPrefs())) = ShellController(store, host).apply {
        setInstalledApps(emptyList(), host.playerPackageNames(), installed.toSet())
        ingestLibrary(LocalFolderBackend.ID, listOf(skate, sonic, halo).map { GridEntry(it.remoteKey, it.label, "", it.platformId, null, false, it) },
            emptyList())
    }

    private fun ShellController.default(game: Game) =
        playerResolution(homeGameId(game.backendId, game.remoteKey), game.platformId, game = game).player?.id

    private fun ShellController.options(game: Game) =
        playerOptionsForGame(homeGameId(game.backendId, game.remoteKey), game.platformId, game).map { it.playerId }

    @Test fun anInstalledPortStaysTheDefaultWithXendroidBesideIt() {
        val shell = shell(skatePackage, ownPackage, XendroidPlayer.PACKAGE)
        assertEquals(skatePort, shell.default(skate))
        assertEquals(listOf(skatePort, xendroid), shell.options(skate))
        assertEquals(ownPort, shell.default(sonic))
        assertEquals(listOf(ownPort, xendroid), shell.options(sonic))
        assertEquals(xendroid, shell.default(halo))
        assertEquals(listOf(xendroid), shell.options(halo))
    }

    @Test fun withoutItsPortAGameOpensInXendroid() {
        val shell = shell(XendroidPlayer.PACKAGE)
        for (game in listOf(skate, sonic, halo)) {
            assertEquals(game.label, xendroid, shell.default(game))
            assertEquals(game.label, listOf(xendroid), shell.options(game))
        }
    }

    @Test fun withoutXendroidThePortsStillOpenTheirGames() {
        val shell = shell(skatePackage, ownPackage)
        assertEquals(skatePort, shell.default(skate))
        assertEquals(ownPort, shell.default(sonic))
        assertEquals(listOf(skatePort), shell.options(skate))
        // Halo has nothing installed to open it; the missing-player dialog names Xendroid+.
        assertEquals(xendroid, shell.default(halo))
        assertEquals(emptyList<String>(), shell.options(halo))
    }

    @Test fun choosingXendroidForAPortsGameSticks() {
        val shell = shell(skatePackage, XendroidPlayer.PACKAGE)
        val id = homeGameId(skate.backendId, skate.remoteKey)
        shell.setGamePlayerChoice(id, PlayerChoice(xendroid, label = "Xendroid+"))
        assertEquals(xendroid, shell.playerResolution(id, skate.platformId, game = skate).player?.id)
        assertEquals(PlayerChoiceSource.Game, shell.playerResolution(id, skate.platformId, game = skate).source)
    }

    @Test fun openWithListsThePortFirstUnderPlaysThisGame() {
        val shell = shell(skatePackage, XendroidPlayer.PACKAGE)
        shell.showPlatforms(LocalFolderBackend.ID, emptyList())
        shell.showGames(listOf(GridEntry(skate.remoteKey, skate.label, "", skate.platformId, null, false, skate)))
        shell.onMeaning(Meaning.Options, HostScreen.Bottom)
        val panel = shell.model.panel!!
        walkPanelTo(shell, panelRows(panel, shell.model).indexOf(Row.OpenWith), panel.screen)
        shell.onMeaning(Meaning.Activate, panel.screen)
        val rows = panelRows(shell.model.panel!!, shell.model)
        val section = rows.indexOf(Row.LaunchSection(PlayerChoiceCopy.playsThisGame))
        assertTrue(rows.toString(), section >= 0)
        val choices = rows.drop(section + 1).takeWhile { it is Row.LaunchChoice }.map { (it as Row.LaunchChoice).choice?.playerId }
        assertEquals(listOf(skatePort, xendroid), choices)
        // The emulator reads apart from the port made for the game.
        val captions = rows.drop(section + 1).takeWhile { it is Row.LaunchChoice }.map { (it as Row.LaunchChoice).caption }
        assertEquals(listOf(null, "Experimental"), captions)
        // Default names the port.
        assertEquals("Skate 3 Mobile", (rows.first() as Row.LaunchChoice).detail)
    }

    @Test fun backFromAPlayerOpenedForAGameHomeReturnsToThatGame() {
        val store = SessionStore(MemoryPrefs())
        val shell = shell(XendroidPlayer.PACKAGE, store = store)
        val id = homeGameId(halo.backendId, halo.remoteKey)
        shell.returnToAfter("android:${XendroidPlayer.PACKAGE}", id)
        assertEquals(shell.tileOf(id), shell.appReturnGame)
        // A return with no app named, as a Home recall, doesn't use it up.
        shell.noteHomeReturned(null)
        assertEquals(shell.tileOf(id), shell.appReturnGame)
        shell.noteHomeReturned("android:${XendroidPlayer.PACKAGE}")
        assertNull(shell.appReturnGame)
        // Any app's return forgets it: the player opened later on its own isn't sent to the game.
        shell.returnToAfter("android:${XendroidPlayer.PACKAGE}", id)
        shell.noteHomeReturned("android:other.app")
        assertNull(shell.appReturnGame)
    }

    @Test fun xendroidNeedsYouOnlyWhileARommGameOnHomeOpensInIt() {
        fun board(vararg installed: String): Set<String> {
            val shell = shell(*installed)
            // A copy that can reach RomM, as a RomM download is. Its library is one the claims can read.
            val romm = Game(LocalFolderBackend.ID, "s3", "xbox360", Availability.Cached, "Skate 3")
            shell.ingestLibrary(LocalFolderBackend.ID, listOf(skate, sonic, halo, romm).map { GridEntry(it.remoteKey, it.label, "", it.platformId, null, false, it) },
                emptyList())
            return shell.model.boardEmulators
        }
        // RomM's Skate 3 opens in Xendroid+, so its rows and tile say Not syncing until it syncs.
        assertTrue(xendroid in board(XendroidPlayer.PACKAGE))
        // With the port installed, RomM's Skate 3 opens there. A folder game's saves can't reach RomM,
        // so no game on Home needs Xendroid+: its rows read the quiet Not set up.
        assertFalse(xendroid in board(XendroidPlayer.PACKAGE, skatePackage))
    }

    @Test fun anEmulatorWhoseSavesFoldcadeSyncsSaysSoOnItsTile() {
        val apps = listOf(app.foldcade.language.LaunchableApp(XendroidPlayer.PACKAGE, "Xendroid+", false),
            app.foldcade.language.LaunchableApp("com.example.viewer", "Viewer", false))
        fun shell() = ShellController(SessionStore(MemoryPrefs()), host).apply {
            setInstalledApps(apps, host.playerPackageNames(), setOf(XendroidPlayer.PACKAGE))
        }
        // Until its folder is set, Foldcade doesn't sync its saves, so the tile doesn't claim it.
        assertEquals(SaveStatus.Unconfirmed(UnconfirmedWhy.AppKeepsSaves), shell().saveHealthOf("android:${XendroidPlayer.PACKAGE}"))
        (host.player(xendroid) as app.foldcade.api.plugin.SaveFolderHolder).bindSaveFolder(XendroidPlayer.DATA_FOLDER)
        val shell = shell()
        val syncing = SaveStatus.Unconfirmed(UnconfirmedWhy.EmulatorSyncs, scope = "Syncs .iso game saves")
        assertEquals(syncing, shell.saveHealthOf("android:${XendroidPlayer.PACKAGE}"))
        // Only its .iso games sync, so the tile says so rather than every game.
        assertEquals("Syncs .iso game saves", saveStatusLine(syncing))
        // A player that syncs all its games keeps the plain claim.
        assertEquals("Foldcade syncs its saves", saveStatusLine(SaveStatus.Unconfirmed(UnconfirmedWhy.EmulatorSyncs)))
        // With the folder set but Xendroid+ never opened, its page says Saves · After setup and Setup · Not done: the tile says when they start.
        shell.setSaveSync(mapOf(xendroid to SaveSyncState.NeedsSetup(XendroidPlayer.FIRST_RUN)), mapOf(xendroid to XendroidPlayer.FIRST_RUN))
        val pending = SaveStatus.Unconfirmed(UnconfirmedWhy.EmulatorSyncs, scope = "Syncs .iso saves after setup")
        assertEquals(pending, shell.saveHealthOf("android:${XendroidPlayer.PACKAGE}"))
        assertEquals("Syncs .iso saves after setup", saveStatusLine(pending))
        // Not yet able to read its config, as with no profile: it keeps its own saves until it can say.
        shell.setSaveSync(mapOf(xendroid to SaveSyncState.NeedsSetup(XendroidPlayer.NO_PROFILE)), emptyMap())
        assertEquals(SaveStatus.Unconfirmed(UnconfirmedWhy.AppKeepsSaves), shell.saveHealthOf("android:${XendroidPlayer.PACKAGE}"))
        shell.setSaveSync(mapOf(xendroid to SaveSyncState.Syncing), emptyMap())
        assertEquals(syncing, shell.saveHealthOf("android:${XendroidPlayer.PACKAGE}"))
        // Any other app still keeps its own.
        assertEquals(SaveStatus.Unconfirmed(UnconfirmedWhy.AppKeepsSaves), shell.saveHealthOf("android:com.example.viewer"))
    }

    @Test fun aSetupMessageRemembersTheGameItWasShownFor() {
        // Launch-time setup: no launch waits on the answer, but the game it was for is still the way back.
        assertEquals("lib:local-folder:halo", setupReturnTile(HostedAsk(xendroid, null, returnTo = "lib:local-folder:halo")))
        // A launch that waits on the answer names its own game.
        val route = GameRoute("lib:local-folder:skate", skate, skate)
        assertEquals("lib:local-folder:skate", setupReturnTile(HostedAsk(xendroid, PendingBackendLaunch("Skate 3", "xbox360", route, xendroid, Panel.Top))))
        // From Settings, there is no game to go back to.
        assertNull(setupReturnTile(HostedAsk(xendroid, null)))
        assertNull(setupReturnTile(null))
    }

    @Test fun aGamesLabelWaitsNeutralWhileItsPlayersSetupIsReadAgain() {
        val shell = shell(XendroidPlayer.PACKAGE)
        (host.player(xendroid) as app.foldcade.api.plugin.SaveFolderHolder).bindSaveFolder(XendroidPlayer.DATA_FOLDER)
        shell.setSaveSync(mapOf(xendroid to SaveSyncState.NeedsSetup(XendroidPlayer.FIRST_RUN)), mapOf(xendroid to XendroidPlayer.FIRST_RUN))
        val disc = homeGameId(halo.backendId, halo.remoteKey)
        assertTrue(shell.saveHealthOf(disc) is SaveStatus.NotSyncing)
        // Opened for its setup: the label can't say Not syncing before the read after it comes back.
        shell.noteAwaitingCheck(xendroid)
        assertEquals(SaveStatus.Unconfirmed(UnconfirmedWhy.GameNotChecked), shell.saveHealthOf(disc))
        assertEquals(listOf(xendroid), shell.awaitingCheck())
        // The read lands: the label says what it found again, whatever that is.
        shell.notePlayerNotes(xendroid, SaveSyncState.NeedsSetup(XendroidPlayer.FIRST_RUN), XendroidPlayer.FIRST_RUN)
        assertTrue(shell.awaitingCheck().isEmpty())
        assertTrue(shell.saveHealthOf(disc) is SaveStatus.NotSyncing)
    }
}
