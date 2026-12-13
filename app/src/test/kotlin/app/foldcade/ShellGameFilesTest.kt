package app.foldcade

import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.MemoryCredentialStore
import app.foldcade.api.plugin.PluginException
import app.foldcade.host.PluginHost
import app.foldcade.language.*
import app.foldcade.plugins.romm.RommEntry
import app.foldcade.plugins.romm.RommGameFile
import app.foldcade.plugins.romm.RommGameFiles
import app.foldcade.plugins.romm.RommPlugins
import app.foldcade.plugins.romm.RommTokenSource
import app.foldcade.plugins.romm.RommWiring
import app.foldcade.plugins.romm.refreshRommCatalog
import app.foldcade.romm.PlatformSummary
import app.foldcade.romm.RomFileSummary
import app.foldcade.romm.RomSummary
import app.foldcade.romm.RommClient
import java.nio.file.Files
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class ShellGameFilesTest {
    private val id = homeGameId("romm", "40")
    private val screen = HostScreen.Bottom

    @Test fun recoveryNamesOnlyMissingPacksAndRequiresAnOtherwisePlayableGame() {
        val version = RommGameFile(10, "Game (1.0).nup", 1024, true, true)
        val pack = RommGameFile(11, "Game - Extra.nsp", 2048, true, false)
        val other = pack.copy(id = 12, fileName = "Game - Bonus.nsp", downloaded = true)
        val files = RommGameFiles(listOf(version), listOf(pack, other), hasDownload = true, onlyDlcMissing = true)
        val recovery = files.dlcRecovery("Game", id, screen)!!
        assertTrue(recovery.body.contains("Extra (2 KB) is missing"))
        val offline = app.foldcade.romm.RommUnavailable("failed", java.net.ConnectException())
        assertTrue(files.dlcRecovery("Game", id, screen, PluginException.Unavailable("failed", offline))!!
            .body.contains("Couldn’t reach RomM"))
        assertFalse(files.dlcRecovery("Game", id, screen, java.io.IOException())!!.body.contains("reach RomM"))
        assertEquals(listOf("Try again", "Play without it", "Not now"), recovery.buttons.map { dialogButtonLabel(it) })
        assertNull(files.copy(onlyDlcMissing = false).dlcRecovery("Game", id, screen))
        val both = files.copy(dlc = listOf(pack, other.copy(downloaded = false)))
        assertTrue(both.dlcRecovery("Game", id, screen)!!.body.contains("2 DLC packs (4.1 KB) are missing"))
    }

    @Test fun missingDlcCanRetryCancelOrPlayWithoutOnlyTheMissingFiles() = fixture(downloaded = true) { game, _ ->
        openHomeAll()
        val launch = GameFileLaunch(game, Panel.Top, fresh = true, peanuts = PeanutsLaunch.Guide)
        fun prompt() {
            assertTrue(offerDlcRecovery("Adventure", launch))
            assertEquals(model.layout.gridScreen, model.dialog!!.screen)
            assertEquals(DialogKind.MissingDlc, model.dialog!!.kind)
        }
        suspend fun answer(meaning: Meaning): GameFileLaunch? {
            val choice = onMeaning(meaning, screen) as Effect.DialogChoice
            return recoverDlc(choice.subject, choice.button)
        }
        prompt()
        assertNull(answer(Meaning.Back))
        assertTrue(model.tileActions!!.dlc.single().selected)
        prompt()
        assertNull(reduce(model, Meaning.Activate, repeatCount = 1).second)
        assertEquals(launch, answer(Meaning.Activate))
        assertTrue(model.tileActions!!.dlc.single().selected)
        prompt()
        onMeaning(Meaning.MoveRight, screen)
        val result = answer(Meaning.Activate)!!
        assertTrue(result.fresh)
        assertEquals(PeanutsLaunch.Guide, result.peanuts)
        assertEquals(Panel.Top, result.screen)
        assertEquals(10L, result.game.sizeBytes)
        assertFalse(model.tileActions!!.dlc.single().selected)
        assertTrue(model.tileActions!!.dlc.single().skipped)
        assertFalse(offerDlcRecovery("Adventure", result))
    }

    @Test fun aRecoveryCannotChangeTheReplacementServer() = fixture(downloaded = true) { game, _ ->
        openHomeAll()
        assertTrue(offerDlcRecovery("Adventure", GameFileLaunch(game, Panel.Bottom, false)))
        noteServerChanged(game.backendId)
        assertTrue(runCatching { recoverDlc(id, DialogButton.PlayWithoutPack) }.exceptionOrNull() is PluginException.Unavailable)
    }

    @Test fun firstPlayCanBackOutOrLaunchTheChosenCopyOnTheRequestedScreen() = fixture { game, _ ->
        openHomeAll()
        assertEquals(id, model.tileActions?.game)
        assertTrue(holdForGameFiles(game, Panel.Bottom))
        assertEquals(PanelLevel.GameVersions, model.panel?.level)
        assertTrue(model.panel!!.forPlay)
        assertNull(onMeaning(Meaning.Back, screen))
        assertNull(model.panel)
        assertTrue(model.tileActions!!.versions.none { it.selected })

        assertTrue(holdForGameFiles(game, Panel.Bottom, peanuts = PeanutsLaunch.Guide))
        onMeaning(Meaning.MoveDown, screen)
        val effect = onMeaning(Meaning.Activate, screen) as Effect.ChooseVersion
        assertEquals(Effect.ChooseVersion(id, 12L, play = true), effect)
        assertNull(model.panel)
        val launch = changeGameFiles(effect.game, setOf(effect.fileId), null, launchPending = false)!!
        assertEquals(Panel.Bottom, launch.screen)
        assertEquals(PeanutsLaunch.Guide, launch.peanuts)
        assertEquals(launch.game, launchRoute(id)!!.play)
        assertEquals(23L, launch.game.sizeBytes)
        assertFalse(holdForGameFiles(launch.game, Panel.Top))
        assertEquals(12L, model.tileActions!!.versions.single { it.selected }.id)
    }

    @Test fun firstPlayQueuesTheVersionAfterDlcChangesAndKeepsItsLaunchScreen() = fixture { game, _ ->
        openHomeAll()
        assertTrue(holdForGameFiles(game, Panel.Bottom))
        onMeaning(Meaning.MoveDown, screen)
        onMeaning(Meaning.Options, screen)
        val toggle = onMeaning(Meaning.Activate, screen) as Effect.SetDlc
        coroutineScope {
            val write = async(start = CoroutineStart.UNDISPATCHED) {
                changeGameFiles(toggle.game, toggle.fileIds, toggle.enabled, launchPending = false)
            }
            onMeaning(Meaning.Back, screen)
            val choice = onMeaning(Meaning.Activate, screen) as Effect.ChooseVersion
            assertEquals(12L, choice.fileId)
            val launch = changeGameFiles(choice.game, setOf(choice.fileId), null, launchPending = false)!!
            assertNull(write.await())
            assertEquals(Panel.Bottom, launch.screen)
            assertEquals(20L, launch.game.sizeBytes)
            assertFalse(model.tileActions!!.dlc.single().selected)
        }
    }

    @Test fun reopeningDuringFirstPlayShowsThePendingVersionWithoutReplacingTheLaunch() = fixture { game, _ ->
        openHomeAll()
        assertTrue(holdForGameFiles(game, Panel.Bottom))
        val choice = choose(Row.VersionFile(12)) as Effect.ChooseVersion
        coroutineScope {
            val write = async(start = CoroutineStart.UNDISPATCHED) {
                changeGameFiles(choice.game, setOf(choice.fileId), null, launchPending = false)
            }
            onMeaning(Meaning.Options, screen)
            assertEquals(12L, model.tileActions!!.versions.single { it.selected }.id)
            val blocked = runCatching { changeGameFiles(choice.game, setOf(11L), null, launchPending = false) }
            assertTrue(blocked.exceptionOrNull() is PluginException.Unavailable)
            assertEquals(23L, write.await()!!.game.sizeBytes)
        }
        assertEquals(12L, model.tileActions!!.versions.single { it.selected }.id)
    }

    @Test fun theLibraryMenuUpdatesBothGridsAndAnOlderScanCannotUndoAnEdit() = fixture { game, cells ->
        val readAt = deviceMark()
        showPlatforms(game.backendId, emptyList())
        showGames(cells)
        onMeaning(Meaning.Options, screen)
        choose(Row.ChooseVersion)
        val choice = choose(Row.VersionFile(11)) as Effect.ChooseVersion
        assertFalse(choice.play)
        assertNull(changeGameFiles(choice.game, setOf(choice.fileId), null, launchPending = false))
        assertEquals(13L, entries.single().game!!.sizeBytes)
        assertEquals(13L, launchRoute(id)!!.play.sizeBytes)

        running = setOf(id)
        choose(Row.Dlc)
        val toggle = choose(Row.DlcFile(13)) as Effect.SetDlc
        assertFalse(toggle.enabled)
        assertNull(changeGameFiles(toggle.game, toggle.fileIds, toggle.enabled, launchPending = false))
        assertEquals(10L, entries.single().game!!.sizeBytes)
        assertFalse(model.tileActions!!.dlc.single().selected)
        assertTrue(isRunning(id))
        ingestLibrary("romm", cells, emptyList(), readAt = readAt)
        assertEquals(10L, launchRoute(id)!!.play.sizeBytes)
        closePanel()
        openHomeAll()
        assertEquals(11L, model.tileActions!!.versions.single { it.selected }.id)
        assertFalse(model.tileActions!!.dlc.single().selected)
    }

    @Test fun choosingARemoteVersionStillLetsMeRemoveThePreviousDownload() = fixture(downloaded = true) { game, _ ->
        openHomeAll()
        onMeaning(Meaning.Options, screen)
        choose(Row.ChooseVersion)
        val choice = choose(Row.VersionFile(12)) as Effect.ChooseVersion
        changeGameFiles(choice.game, setOf(choice.fileId), null, launchPending = false)
        closePanel()
        onMeaning(Meaning.Options, screen)
        assertTrue(model.tileActions!!.removeDownload)
        assertEquals(game.remoteKey, downloadFor(id)?.remoteKey)
        assertTrue(Row.RemoveDownload in panelRows(model.panel!!, model))
    }

    @Test fun turnAllOffAndReopenTheMenuDuringTheWriteToRestoreOnePack() = fixture(twoPacks = true) { _, _ ->
        openHomeAll()
        onMeaning(Meaning.Options, screen)
        choose(Row.Dlc)
        val all = onMeaning(Meaning.ActivateBottom, screen) as Effect.SetDlc
        assertEquals(setOf(13L, 14L), all.fileIds)
        assertFalse(all.enabled)
        coroutineScope {
            val write = async(start = CoroutineStart.UNDISPATCHED) {
                changeGameFiles(all.game, all.fileIds, all.enabled, launchPending = false)
            }
            closePanel()
            onMeaning(Meaning.Options, screen)
            choose(Row.Dlc)
            assertTrue(model.tileActions!!.dlc.none { it.selected })
            val one = choose(Row.DlcFile(13)) as Effect.SetDlc
            changeGameFiles(one.game, one.fileIds, one.enabled, launchPending = false)
            write.await()
        }
        closePanel()
        onMeaning(Meaning.Options, screen)
        assertEquals(13L, model.tileActions!!.dlc.single { it.selected }.id)
    }

    @Test fun quickDlcChangesKeepTheLastPressWhileEarlierWritesComplete() = fixture { game, _ ->
        openHomeAll()
        onMeaning(Meaning.Options, screen)
        choose(Row.Dlc)
        coroutineScope {
            val writes = listOf(false, true, false).map { enabled ->
                val toggle = choose(Row.DlcFile(13)) as Effect.SetDlc
                assertEquals(enabled, toggle.enabled)
                async(start = CoroutineStart.UNDISPATCHED) {
                    changeGameFiles(toggle.game, toggle.fileIds, toggle.enabled, launchPending = false)
                }
            }
            assertTrue(writingGameFiles(id))
            val result = pendingGameFileEdit(game)!!.await()
            assertEquals(game.remoteKey, result?.remoteKey)
            assertFalse(writingGameFiles(id))
            assertNull(pendingGameFileEdit(game))
            writes.forEach { assertNull(it.await()) }
        }
        closePanel()
        onMeaning(Meaning.Options, screen)
        assertFalse(model.tileActions!!.dlc.single().selected)
    }

    @Test fun findHoldsItsOwnGameAndBusyOrDisconnectedCopiesRejectChanges() = fixture { game, _ ->
        openFind()
        typeText("Adventure")
        onMeaning(Meaning.Done, screen)
        assertTrue(holdForGameFiles(game, Panel.Top, peanuts = PeanutsLaunch.Guide))
        closeFindAfterLaunch()
        assertEquals(id, find?.menuId)
        assertEquals(id, model.tileActions?.game)
        val choice = choose(Row.VersionFile(11)) as Effect.ChooseVersion
        assertTrue(beginDownload("romm", game.remoteKey))
        suspend fun refused() {
            val error = runCatching { changeGameFiles(choice.game, setOf(choice.fileId), null, launchPending = false) }.exceptionOrNull()
            assertTrue(error is PluginException.Unavailable)
        }
        refused()
        endDownload("romm", game.remoteKey)
        noteServerChanged("romm")
        refused()
        assertFalse(holdForGameFiles(game, Panel.Top))
        assertNull(launchRoute(id)!!.play.sizeBytes)
    }

    private fun ShellController.choose(row: Row): Effect? {
        val panel = model.panel!!
        val index = panelRows(panel, model).indexOf(row)
        assertTrue("Missing $row", index >= 0)
        walkPanelTo(this, index, panel.screen)
        return onMeaning(Meaning.Activate, panel.screen)
    }

    /** The real plugin reads a synthetic offline snapshot. No player, network or device storage is needed. */
    private fun fixture(downloaded: Boolean = false, twoPacks: Boolean = false, block: suspend ShellController.(Game, List<GridEntry>) -> Unit) = runBlocking {
        val previous = RommPlugins.wiring
        val root = Files.createTempDirectory("shell-versions")
        try {
            val origin = "https://library.example"
            val key = MessageDigest.getInstance("SHA-256").digest(RommClient.normalizeOrigin(origin).toByteArray())
                .take(8).joinToString("") { "%02x".format(it) }
            val catalog = root.resolve("servers/$key/catalog.json").toFile().apply { parentFile!!.mkdirs() }
            val platform = PlatformSummary(1, "Switch 2", "Switch 2", "switch-2", "switch-2", "", emptyList(), 1)
            val rom = RomSummary(40, "Adventure", "Adventure", "", 33, 1, "switch-2", "switch-2", "Switch 2",
                emptyList(), null, null, null, false, false, true, listOf(
                    RomFileSummary(11, "Adventure (1).nup", 10, category = "game", isTopLevel = true),
                    RomFileSummary(12, "Adventure (2).nup", 20, category = "game", isTopLevel = true),
                    RomFileSummary(13, "Pack.nsp", 3, category = "dlc", isTopLevel = false),
                ) + if (twoPacks) listOf(RomFileSummary(14, "Extras.nsp", 5, category = "dlc", isTopLevel = false)) else emptyList())
            catalog.writeText("""{"version":1,"platforms":[${Json.encodeToString(platform)}],"roms":[${Json.encodeToString(rom)}],"listings":{"1":["40"]}}""")
            RommPlugins.install(RommWiring(origin, RommTokenSource { "test" }, root.resolve("roms"), root))
            if (downloaded) {
                // A verified file by itself doesn't select a version. Seed the saved choice too.
                val choices = Files.createDirectories(root.resolve("servers/$key/game-files"))
                Files.writeString(choices.resolve("40.json"), """{"version":11}""")
                val path = RommClient.romCacheFile(root.resolve("roms/servers/$key"), 40, "Adventure (1).nup", listOf(11L))
                Files.createDirectories(path.parent)
                Files.write(path, ByteArray(10))
                assertTrue(RommClient.adoptLocalRom(path, 10L, null))
            }
            val host = PluginHost(Dispatchers.Unconfined, MemoryCredentialStore()).apply { register(RommEntry()) }
            val shell = ShellController(SessionStore(MemoryPrefs()), host)
            val games = mutableListOf<Game>()
            refreshRommCatalog(host.library("romm"), cached = { games += it.games }) {}
            val cells = gameEntries(host, "romm", games)
            shell.ingestLibrary("romm", cells, emptyList())
            shell.block(games.single(), cells)
        } finally {
            if (previous == null) RommPlugins.clearWiring() else RommPlugins.install(previous)
            root.toFile().deleteRecursively()
        }
    }
}
