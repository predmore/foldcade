package app.foldcade

import android.content.Intent
import app.foldcade.api.plugin.LaunchFlag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RunningGamesTest {
    @Test fun anExitDuringStopDoesNotCountAsAReplacement() {
        val asked = game("a", "player", 1)
        assertFalse(asked.replacedBy(null))
        assertFalse(asked.replacedBy(asked))
        assertTrue(asked.replacedBy(game("b", "player", 1)))
        assertTrue(asked.replacedBy(game("a", "player", 2)))
        assertTrue(CloseResult.Superseded.readBack)
        assertFalse(CloseResult.Superseded.canRestart)
    }

    @Test fun aClearedGameStillReturnsSavesWhenDolphinCannotStop() {
        assertTrue(CloseResult.RestartBlocked.readBack)
        assertFalse(CloseResult.RestartBlocked.canRestart)
        assertTrue(CloseResult.Closed.canRestart)
        for (result in listOf(CloseResult.Failed, CloseResult.Cancelled, CloseResult.Explained)) {
            assertFalse(result.readBack)
            assertFalse(result.canRestart)
        }
    }

    @Test fun onlyDeviceTaskClearsExtendReadBackForShutdownWrites() {
        assertEquals(RETURN_SETTLE_POLL_MS, null.readBackQuietMillis())
        assertEquals(RETURN_SETTLE_POLL_MS, ClosePolicy.StopProcess.readBackQuietMillis())
        assertEquals(BACKGROUND_WRITE_MS, ClosePolicy.ClearTask.readBackQuietMillis())
        assertEquals(BACKGROUND_WRITE_MS, ClosePolicy.Dolphin.readBackQuietMillis())
    }

    @Test
    fun azaharTracksOnlyItsGameActivityInBothDistributions() {
        val game = app.foldcade.plugins.azahar.EMULATION_ACTIVITY
        assertTrue(supportsGameActivityGrant("org.azahar_emu.azahar", game))
        assertTrue(supportsGameActivityGrant("io.github.lime3ds.android", game))
        assertFalse(supportsGameActivityGrant("org.azahar_emu.azahar", "org.citra.citra_emu.ui.main.MainActivity"))
        assertFalse(supportsGameActivityGrant("org.azahar_emu.azahar", null))
        assertFalse(supportsGameActivityGrant("com.github.stenzek.duckstation", game))
    }

    @Test
    fun marksOnlyTheVerifiedGameComponentsAcrossSupportedDistributions() {
        val arms = app.foldcade.plugins.armsx2.ArmsX2Player.Companion
        for (pkg in arms.PACKAGES) {
            assertTrue(supportsGameActivityGrant(pkg, arms.MAIN_ACTIVITY))
            assertFalse(supportsGameActivityGrant(pkg, "com.armsx2.BootSplashActivity"))
            assertFalse(supportsGameActivityGrant(pkg, "com.armsx2.Main"))
        }
        for (pkg in app.foldcade.plugins.eden.EDEN_PACKAGES) {
            assertTrue(supportsGameActivityGrant(pkg, app.foldcade.plugins.eden.EdenPlayer.EMULATION_ACTIVITY))
            assertFalse(supportsGameActivityGrant(pkg, "org.yuzu.yuzu_emu.activities.MainActivity"))
        }
        for (pkg in app.foldcade.plugins.melonds.MelonDsPlayer.PACKAGES) {
            assertTrue(supportsGameActivityGrant(pkg, app.foldcade.plugins.melonds.EMULATOR_ACTIVITY))
            assertFalse(supportsGameActivityGrant(pkg, "me.magnum.melonds.ui.launcher.LauncherActivity"))
        }
    }

    @Test
    fun aGameActivityNameAloneDoesNotOptAPlayerIn() {
        assertFalse(supportsGameActivityGrant("xyz.aethersx2.android", "xyz.aethersx2.android.EmulationActivity"))
        assertFalse(supportsGameActivityGrant("com.fastemulator.gba", "com.fastemulator.gba.EmulatorActivity"))
        assertFalse(supportsGameActivityGrant("org.ppsspp.ppsspp", "org.ppsspp.ppsspp.PpssppActivity"))
    }

    @Test
    fun confirmedClosureBeforeResumeAlwaysUsesTheGate() {
        for (warned in listOf(false, true)) {
            assertEquals(GameActivityResume.Launch, gameActivityResume(exited = false, hasActivityGrant = true, held = false, warned = warned))
        }
    }

    @Test
    fun aHeldGrantResumesDirectlyAndAnUnknownGrantCheckWarns() {
        assertEquals(GameActivityResume.Resume, gameActivityResume(exited = false, hasActivityGrant = true, held = true, warned = false))
        assertEquals(GameActivityResume.Warn, gameActivityResume(exited = false, hasActivityGrant = true, held = null, warned = false))
        assertEquals(GameActivityResume.Resume, gameActivityResume(exited = false, hasActivityGrant = true, held = null, warned = true))
    }

    @Test
    fun onlyAnObservedDifferentActivityWarnsAfterResume() {
        assertEquals(LauncherResumeResult.KeepRun, launcherResumeResult(true, true, listOf("Menu", "Game"), "Menu", "Game"))
        assertEquals(LauncherResumeResult.Warn, launcherResumeResult(true, true, listOf("Game", "Menu"), "Menu", "Game"))
        assertEquals(LauncherResumeResult.Warn, launcherResumeResult(true, true, listOf("Settings"), "Menu", "Game"))
        assertEquals(LauncherResumeResult.KeepRun, launcherResumeResult(true, true, emptyList(), "Menu", "Game"))
        assertEquals(LauncherResumeResult.KeepRun, launcherResumeResult(true, null, emptyList(), "Menu", "Game"))
    }

    @Test
    fun armsx2ResumeRecognizesTheAliasTargetReportedByAndroid() {
        val outcome = launcherResumeResult(
            hasActivityGrant = true,
            held = true,
            resumed = listOf("com.armsx2.Main"),
            frontDoor = "com.armsx2.BootSplashActivity",
            activity = "com.armsx2.MainActivity",
            targetActivity = "com.armsx2.Main",
        )
        assertEquals(LauncherResumeResult.KeepRun, outcome)
    }

    @Test
    fun anUnmarkedLauncherMenuWarnsAndKeepsThePossibleLiveRun() {
        assertEquals(LauncherResumeResult.Warn,
            launcherResumeResult(false, null, listOf("Splash", "Library"), "Splash", "Game"))
        assertEquals(LauncherResumeResult.KeepRun,
            launcherResumeResult(false, null, listOf("Splash", "Game"), "Splash", "Game"))
        assertEquals(LauncherResumeResult.KeepRun,
            launcherResumeResult(false, null, emptyList(), "Splash", "Game"))
    }

    @Test
    fun aGrantRevokedAfterDispatchClearsTheRunForTheNextPress() {
        assertEquals(LauncherResumeResult.ForgetRun,
            launcherResumeResult(true, false, listOf("Splash", "Library"), "Splash", "Game"))
        assertEquals(LauncherResumeResult.KeepRun,
            launcherResumeResult(true, true, listOf("Game"), "Splash", "Game"))
    }

    @Test
    fun aProcessExitAfterStartUsesTheGateEvenWhenTheGrantRemainsHeld() {
        val exited = playerDiedAfterStart(startedAtMillis = 1_000L, exitTimestamps = listOf(1_100L))
        assertEquals(GameActivityResume.Launch, gameActivityResume(exited, hasActivityGrant = true, held = true, warned = false))
        assertEquals(GameActivityResume.Launch, gameActivityResume(exited, hasActivityGrant = false, held = null, warned = false))
    }

    @Test
    fun aRunWithoutAConfirmedGrantUsesTheExistingReturnAndResumeHeuristics() {
        assertNull(gameActivityResume(exited = false, hasActivityGrant = false, held = null, warned = false))
        assertTrue(forgetsRunOnReturn(returned = true, homeRecalledOnThisDisplay = false, holdsHomeRole = true, hasActivityGrant = false))
        assertFalse(forgetsRunOnReturn(returned = true, homeRecalledOnThisDisplay = true, holdsHomeRole = true, hasActivityGrant = false))
        assertFalse(forgetsRunOnReturn(returned = true, homeRecalledOnThisDisplay = false, holdsHomeRole = true, hasActivityGrant = true))
    }

    @Test fun onlyConfirmedExitOfTheSameRunDropsResume() {
        val games = RunningGames()
        val first = game("first", "test.player", 1)
        games.note(first)
        assertFalse(games.confirmExit(first, null))
        assertFalse(games.confirmExit(first, true))
        val next = first.copy(startedAtMillis = 2)
        games.note(next)
        assertFalse(games.confirmExit(first, false))
        assertEquals(next, games.forTile("first"))
        assertTrue(games.confirmExit(next, false))
        assertNull(games.forTile("first"))
    }

    @Test fun dolphinRequiresExitOrAConfirmedStopAfterAQuietFolderCard() = kotlinx.coroutines.runBlocking {
        assertEquals(ClosePolicy.Dolphin, app.foldcade.plugins.dolphin.DolphinLaunchPlayer("wii").closePolicy())
        for (quiet in listOf(false, true)) {
            assertTrue(dolphinReady(false, quiet) { error("already gone") })
            assertFalse(dolphinReady(null, quiet) { error("unknown status") })
        }
        assertFalse(dolphinReady(true, false) { error("no verified quiet card") })
        assertFalse(dolphinReady(true, true) { false })
        assertTrue(dolphinReady(true, true) { true })
    }

    @Test fun anUnverifiableDolphinCardGetsOneGracePeriodBeforeTheFallbackStop() = kotlinx.coroutines.runBlocking {
        val events = mutableListOf<String>()
        val ready = dolphinShutdownWindow(false, { events += "wait $it" }) { error("no card") }
        assertTrue(dolphinReady(true, ready) { events += "stop"; true })
        assertEquals(listOf("wait 5000", "stop"), events)
        val busy = dolphinShutdownWindow(true, { error("never time out a folder card") }) { false }
        assertFalse(dolphinReady(true, busy) { error("still writing") })
    }

    @Test fun resumingOrLosingPermissionCancelsBeforeCallingClearOrStop() {
        val run = game("game", "player")
        assertTrue(run.canStillClose(run, paused = true, clearable = true))
        assertFalse(run.canStillClose(run, paused = false, clearable = true))
        assertFalse(run.canStillClose(run, paused = true, clearable = false))
        assertFalse(run.canStillClose(run.copy(startedAtMillis = 1), paused = true, clearable = true))
    }

    @Test fun exitDuringStopKeepsOnlyTheCompanionsStillPresentAtRevalidation() {
        val app = GameCompanion("app", "Notes", Panel.Top)
        val moved = app.copy(panel = Panel.Bottom)
        val asked = game("game", "player").copy(companions = listOf(app))
        val changed = asked.copy(companions = listOf(moved))
        assertEquals(listOf(app), asked.companionsToClose(asked, null))
        assertTrue(asked.companionsToClose(changed, null).isEmpty())
        assertTrue(asked.companionsToClose(asked, changed).isEmpty())
    }

    @Test fun onlyImmediateWritesAllowAProcessStop() {
        val flycast = app.foldcade.plugins.emulators.EmulatorsEntry().players
            .filterIsInstance<app.foldcade.plugins.emulators.FlycastPlayer>().single()
        assertEquals(ClosePolicy.CheckVmu, flycast.closePolicy())
        assertEquals(ClosePolicy.StopProcess, app.foldcade.plugins.ppsspp.PpssppPlayer().closePolicy())
        assertEquals(ClosePolicy.Dolphin, app.foldcade.plugins.dolphin.DolphinPlayer().closePolicy())
        assertEquals(ClosePolicy.WaitForWriter, app.foldcade.plugins.melonds.MelonDsPlayer().closePolicy())
        assertTrue(BACKGROUND_WRITE_MS > 2_000)
        for (player in listOf(
            app.foldcade.plugins.duckstation.DuckStationPlayer(),
            app.foldcade.plugins.azahar.AzaharPlayer(),
            app.foldcade.plugins.armsx2.ArmsX2Player(),
            app.foldcade.plugins.eden.EdenPlayer(),
            app.foldcade.plugins.explus.ExPlusEntry().players.first(),
            app.foldcade.plugins.hokkaido.HokkaidoPlayer(),
        )) assertEquals(player.id, ClosePolicy.ClearTask, player.closePolicy())
    }

    @Test fun onlyTheLaunchedEmulatorPackageGetsDeviceClose() {
        val player = app.foldcade.plugins.hokkaido.HokkaidoPlayer()
        val run = game("first", player.packageNames.first())
        assertFalse(run.deviceClosable())
        assertTrue(run.copy(player = player).deviceClosable())
        assertFalse(run.copy(player = player, packageName = "other.app").deviceClosable())
    }

    @Test
    fun aPlayerHoldsOneGameSoANewStartThereReplacesTheLast() {
        val games = RunningGames()
        val seen = mutableListOf<Set<String>>()
        games.onChange = { seen += it }
        games.note(game("mario", "azahar"))
        games.note(game("zelda", "melonds"))
        games.note(game("toad", "azahar"))
        assertNull(games.forTile("mario"))
        assertEquals("toad", games.forPackage("azahar")?.tileId)
        assertEquals(setOf("zelda", "toad"), seen.last())
        games.forget("melonds")
        assertEquals(setOf("toad"), seen.last())
    }

    @Test
    fun aGameFoldedIntoASharedTileIsStillFoundThere() {
        val games = RunningGames()
        games.note(game("lib:folder:mario", "azahar"))
        val folded = mapOf("lib:folder:mario" to "same:mario", "lib:romm:12" to "same:mario")
        val tileOf = { id: String -> folded[id] ?: id }
        assertEquals("lib:folder:mario", games.forTile("same:mario", tileOf)?.tileId)
        assertEquals("lib:folder:mario", games.forTile("lib:romm:12", tileOf)?.tileId)
        assertNull(games.forTile("same:zelda", tileOf))
    }

    @Test
    fun aGamesOwnStartSentAgainKeepsItsTask() {
        val start = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
            Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
        val again = resumeStartFlags(start)
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION, again)
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, resumeStartFlags(0))
    }

    @Test fun aStandardGameRootCanKeepItsTaskThroughHomeOnTheOtherDisplay() {
        val start = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
            Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED or
            Intent.FLAG_GRANT_READ_URI_PERMISSION, resumeStartFlags(start, setOf(LaunchFlag.MovesBetweenScreens)))
        // Players already using their own start retain the flags they resumed with before.
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION, resumeStartFlags(start))
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION,
            resumeStartFlags(start, setOf(LaunchFlag.SameStartResumes)))
    }

    @Test fun movingRequiresTheActivityToHandleBothPanelSizeChanges() {
        val size = android.content.pm.ActivityInfo.CONFIG_SCREEN_SIZE
        val layout = android.content.pm.ActivityInfo.CONFIG_SCREEN_LAYOUT
        assertTrue(handlesPanelSizeChange(size or layout))
        assertFalse(handlesPanelSizeChange(size))
        assertFalse(handlesPanelSizeChange(layout))
        assertFalse(handlesPanelSizeChange(0))
    }

    @Test fun retroArchNeverGetsAnExternalTaskClearEvenAsACompanion() {
        for (pkg in app.foldcade.plugins.retroarch.PACKAGES) assertFalse(canClearPlayerTask(pkg))
        for (pkg in listOf("org.azahar_emu.azahar", "com.github.stenzek.duckstation", "com.android.settings")) {
            assertTrue(canClearPlayerTask(pkg))
        }
    }

    @Test
    fun onlyAnUnpromptedReturnToDefaultHomeForgetsTheGame() {
        assertTrue("Close Game returns to default Home",
            forgetsRunOnReturn(returned = true, homeRecalledOnThisDisplay = false, holdsHomeRole = true))
        assertFalse("Android Home covers the running game",
            forgetsRunOnReturn(returned = true, homeRecalledOnThisDisplay = true, holdsHomeRole = true))
        assertFalse("Reopening non-default Foldcade can cover a running game",
            forgetsRunOnReturn(returned = true, homeRecalledOnThisDisplay = false, holdsHomeRole = false))
        assertFalse("An explicit Home recall keeps the game",
            forgetsRunOnReturn(returned = true, homeRecalledOnThisDisplay = true, holdsHomeRole = false))
        assertFalse("An explicit launcher reopen keeps the game even when Foldcade is default Home",
            forgetsRunOnReturn(returned = true, homeRecalledOnThisDisplay = false, holdsHomeRole = true, reopenedFromIntent = true))

        for (homeRecalled in listOf(false, true)) {
            for (holdsHomeRole in listOf(false, true)) {
                assertFalse(forgetsRunOnReturn(returned = false, homeRecalledOnThisDisplay = homeRecalled, holdsHomeRole = holdsHomeRole))
            }
        }
    }

    @Test
    fun aResumeFoundTheGameUnlessThePlayersMenuCameForward() {
        val game = "org.citra.citra_emu.activities.EmulationActivity"
        val menu = "org.citra.citra_emu.ui.main.MainActivity"
        assertEquals(true, resumeFound(listOf(game), menu, game))
        // The task was gone, so the player's front door opened its menu.
        assertEquals(false, resumeFound(listOf(menu), menu, game))
        // The menu, then the game it opened: the game is in front now.
        assertEquals(true, resumeFound(listOf(menu, game), menu, game))
        // A player whose start hands the game to another activity, as Dolphin's does.
        assertEquals(true, resumeFound(listOf("org.dolphinemu.dolphinemu.activities.EmulationActivity"),
            "org.dolphinemu.dolphinemu.ui.main.MainActivity", "org.dolphinemu.dolphinemu.ui.main.TvMainActivity"))
        // aPS3e: its front door hands on to its menu at once, and the game ran in EmulatorActivity.
        val quickStart = "aenu.aps3e.QuickStartActivity"
        assertEquals(false, resumeFound(listOf(quickStart, "aenu.aps3e.MainActivity"), quickStart, "aenu.aps3e.EmulatorActivity"))
        assertEquals(true, resumeFound(listOf("aenu.aps3e.EmulatorActivity"), quickStart, "aenu.aps3e.EmulatorActivity"))
        // A front door that is also where the game started can't tell the menu from the game.
        assertEquals(true, resumeFound(listOf(menu), menu, menu))
        // Nothing seen yet, or no usage access.
        assertNull(resumeFound(emptyList(), menu, game))
    }

    @Test fun aStartSentWhileNoFoldcadeScreenIsVisibleIsNotKeptForResume() {
        // A, then Home before the start went out: Android aborts a start from an app without a visible window.
        assertTrue(startSentFromBackground(foldcadeVisible = false, holdsHomeRole = false))
        // Any visible screen of Foldcade's lets it through: Home on either display, or a page over Home.
        assertFalse(startSentFromBackground(foldcadeVisible = true, holdsHomeRole = false))
        // Android lets the Home app start activities from the background, so that start went through.
        assertFalse(startSentFromBackground(foldcadeVisible = false, holdsHomeRole = true))
    }

    @Test fun aLikelyAbortedStartKeepsTheRunThePlayerAlreadyHeld() {
        val games = RunningGames()
        val paused = RunningGame("paused", "Paused Game", "nintendo-switch-2", "dev.lichii.android", null, Panel.Top, false, 1_000L, null)
        games.note(paused)
        val before = games.snapshot()
        // The start of another game in the same player let go of the paused one as replaced, then Android aborted it.
        games.forget("dev.lichii.android")
        games.guardBackgroundStart("dev.lichii.android", before["dev.lichii.android"])
        // The game still open there keeps its Resume, so the next A brings it back instead of replacing it.
        assertEquals(paused, games.forPackage("dev.lichii.android"))
        assertEquals(setOf("paused"), games.tiles())

        // A player with no run yet keeps only the guard: no Paused tile, and the next start replaces its task.
        games.guardBackgroundStart("com.swap2native", before["com.swap2native"])
        assertNull(games.forPackage("com.swap2native"))
        assertTrue(games.mayHold("com.swap2native"))
        assertFalse("com.swap2native" in games.holdingPackages())
    }

    @Test fun anyStartedFoldcadeActivityCountsAsVisible() {
        val visible = VisibleActivities()
        assertFalse(visible.any)
        // Home on top, then What's new over it: Home stops after the page starts.
        visible.started()
        visible.started()
        visible.stopped()
        assertTrue("What's new covers Home", visible.any)
        // A recreated page: the old one stops after the new one starts.
        visible.started()
        visible.stopped()
        assertTrue(visible.any)
        // The player comes to the front: the last page stops.
        visible.stopped()
        assertFalse(visible.any)
        // A stop with no start seen never makes it negative, so the next start still counts.
        visible.stopped()
        visible.started()
        assertTrue(visible.any)
    }

    @Test fun aPlayerThatQuitsRightAfterTheStartLeavesNothingToResume() {
        val start = 1_000_000L
        // Hokkaido without keys: its own toast, then back to Foldcade in about a second.
        assertTrue(quitRightAfterStart(start, start + 1_200))
        // Hokkaido's "Your ROM is encrypted" dialog, read and dismissed, then back to Foldcade.
        assertTrue(quitRightAfterStart(start, start + 45_000))
        assertTrue(quitRightAfterStart(start, start + QUICK_EXIT_MS - 1))
        assertFalse(quitRightAfterStart(start, start + QUICK_EXIT_MS))
        assertEquals(60_000L, QUICK_EXIT_MS)
        assertFalse("A game played for a while, resumed, then left", quitRightAfterStart(start, start + 45 * 60_000))
        assertFalse("A clock set back since the start", quitRightAfterStart(start, start - 5_000))

        for (holdsHome in listOf(false, true)) {
            fun forgets(homeRecalled: Boolean = false, reopened: Boolean = false, returned: Boolean = true, grant: Boolean = false) =
                forgetsRunOnReturn(returned, homeRecalled, holdsHome, reopenedFromIntent = reopened, hasActivityGrant = grant,
                    quitRightAfterStart = true)
            // Outside the Home role too: Foldcade came back by itself on the game's screen, so the game never ran.
            assertTrue(forgets())
            // A Home press, a launcher reopen or no return at all still keeps it, however soon.
            assertFalse(forgets(homeRecalled = true))
            assertFalse(forgets(reopened = true))
            assertFalse(forgets(returned = false))
            // A confirmed grant already says when the game's activity ends.
            assertFalse(forgets(grant = true))
        }
        // Later than that, outside the Home role, the existing rule keeps the run.
        assertFalse(forgetsRunOnReturn(returned = true, homeRecalledOnThisDisplay = false, holdsHomeRole = false))

        // What the shell then keeps: no Resume tile, but the next start still replaces the player's task,
        // and an update to that player isn't held back for it.
        val games = RunningGames()
        games.note(RunningGame("tile", "Game", "nintendo-switch-2", "dev.lichii.android", null, Panel.Top, false, start, null))
        games.noteHolding("dev.lichii.android", closed = true)
        assertTrue(games.tiles().isEmpty())
        assertTrue(games.mayHold("dev.lichii.android"))
        assertFalse("dev.lichii.android" in games.holdingPackages())
    }

    @Test fun aPlayerThatQuitsItselfIsGoneOnDirectReturnButKeepsItsRunThroughHomeOrTheLauncher() {
        for (holdsHome in listOf(false, true)) {
            fun forgets(homeRecalled: Boolean, reopened: Boolean, returned: Boolean = true) =
                forgetsRunOnReturn(returned, homeRecalled, holdsHome, replacesInPlayer = true, reopenedFromIntent = reopened)
            assertTrue(forgets(homeRecalled = false, reopened = false))
            assertFalse(forgets(homeRecalled = true, reopened = false))
            assertFalse(forgets(homeRecalled = false, reopened = true))
            assertFalse(forgets(homeRecalled = false, reopened = false, returned = false))
        }
    }

    @Test
    fun aResumeBringsThePlayersTaskBackAndHandsItNothing() {
        // No second task, nothing cleared, and no single-top delivery of a game to load.
        val flags = displayStartFlags(RESUME_FLAGS, multipleTask = false)
        assertEquals(RESUME_FLAGS, flags)
        assertEquals(0, flags and (Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or
            Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        assertTrue(flags and Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED != 0)
        assertTrue(flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test
    fun clearingATaskReusesItsSlotEvenWithoutARecordedRun() {
        val start = Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_GRANT_READ_URI_PERMISSION
        val flags = displayStartFlags(start, multipleTask = true)
        assertEquals(start or Intent.FLAG_ACTIVITY_NEW_TASK, flags)
        assertEquals(flags, displayStartFlags(start or Intent.FLAG_ACTIVITY_MULTIPLE_TASK, multipleTask = true))
    }

    @Test
    fun anIndependentStartCanStillOpenItsOwnTask() {
        val start = Intent.FLAG_GRANT_READ_URI_PERMISSION
        assertEquals(start or Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK,
            displayStartFlags(start, multipleTask = true))
    }

    @Test
    fun aReplacementClearsThePlayersTaskInsteadOfOpeningASecond() {
        val flags = replaceFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        assertEquals(0, flags and Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        assertTrue(flags and Intent.FLAG_ACTIVITY_CLEAR_TASK != 0)
        assertTrue(flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
    }

    @Test
    fun aPlayerAnEarlierProcessLeftAGameInStillHasItReplaced() {
        val games = RunningGames()
        val kept = mutableListOf<Set<String>>()
        games.onPlayersChange = { kept += it }
        games.restore(setOf("azahar"))
        // Nothing is known about that game, so no tile reads Paused, but a start there replaces it.
        assertTrue(games.mayHold("azahar"))
        assertEquals(emptySet<String>(), games.tiles())
        games.note(game("zelda", "melonds"))
        assertEquals(setOf("azahar", "melonds"), kept.last())
        games.note(game("mario", "azahar"))
        assertEquals("mario", games.forPackage("azahar")?.tileId)
        games.forget("azahar")
        assertFalse(games.mayHold("azahar"))
        assertEquals(setOf("melonds"), kept.last())
        assertFalse(games.mayHold(null))
    }

    @Test
    fun aPlayerWhoseFrontDoorRunsItsGamesOnlyHoldsOne() {
        val games = RunningGames()
        games.note(game("mario", "ppsspp"))
        games.noteHolding("ppsspp")
        assertNull(games.forTile("mario"))
        assertTrue(games.mayHold("ppsspp"))
        // Its launcher activity would stack a second copy over the game.
        assertFalse(resumable("org.ppsspp.ppsspp.PpssppActivity", "org.ppsspp.ppsspp.PpssppActivity"))
        assertTrue(resumable("org.citra.citra_emu.ui.main.MainActivity", "org.citra.citra_emu.activities.EmulationActivity"))
        assertFalse(resumable(null, "org.citra.citra_emu.activities.EmulationActivity"))
    }

    @Test fun anExplicitlyReusableStartDoesNotNeedASeparateLauncherActivity() {
        for (flags in listOf(setOf(LaunchFlag.SameStartResumes), setOf(LaunchFlag.MovesBetweenScreens))) {
            assertTrue(resumable("player.Main", "player.Main", flags))
            assertTrue(resumable(null, "player.Main", flags))
        }
        assertFalse(resumable("player.Main", "player.Main", setOf(LaunchFlag.NewTask)))
    }

    @Test fun closingRemovesPausedButKeepsTheReplacementGuard() {
        val games = RunningGames()
        games.note(game("sonic", "azahar"))
        games.noteHolding("azahar")
        assertTrue(games.tiles().isEmpty())
        assertTrue(games.mayHold("azahar"))
        assertEquals(0, CLOSE_FLAGS and Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        assertTrue(CLOSE_FLAGS and Intent.FLAG_ACTIVITY_CLEAR_TASK != 0)
        assertTrue(CLOSE_FLAGS and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(CLOSE_FLAGS and Intent.FLAG_ACTIVITY_NO_ANIMATION != 0)
    }

    @Test fun companionsBelongToThisRunAndAnAppOpenedAloneLeavesIt() {
        val games = RunningGames()
        games.note(game("sonic", "player").copy(occupiesBoth = false))
        val notes = GameCompanion("notes", "Notes", Panel.Bottom)
        games.noteApp(notes, "player", setOf("foldcade"))
        assertEquals(listOf(notes), games.forPackage("player")!!.companions)
        games.noteApp(notes, null, setOf("foldcade"))
        assertTrue(games.forPackage("player")!!.companions.isEmpty())
        games.noteApp(notes, "player", setOf("foldcade"))
        games.note(game("other", "player").copy(occupiesBoth = false))
        assertTrue(games.forPackage("player")!!.companions.isEmpty())
    }

    @Test fun ownAppsPlayersAndAppsOnTheSamePanelAreNeverCompanions() {
        val games = RunningGames()
        games.note(game("sonic", "player").copy(occupiesBoth = false))
        games.note(game("mario", "otherPlayer"))
        for ((pkg, panel) in listOf("foldcade" to Panel.Bottom, "player" to Panel.Bottom,
            "otherPlayer" to Panel.Bottom, "notes" to Panel.Top)) {
            games.noteApp(GameCompanion(pkg, pkg, panel), "player", setOf("foldcade"))
        }
        assertTrue(games.forPackage("player")!!.companions.isEmpty())
        games.noteApp(GameCompanion("notes", "Notes", Panel.Bottom), "player", emptySet())
        // A library game starting in that app releases its old companion association.
        games.note(game("new", "notes"))
        assertTrue(games.forPackage("player")!!.companions.isEmpty())
    }

    @Test fun movingOnlyUsesTheOtherFreePanelOfAOneScreenGame() {
        val game = game("sonic", "player").copy(occupiesBoth = false, movesBetweenScreens = true)
        assertEquals(Panel.Bottom, game.moveTarget(Session(), saveAwaitsLoad = false))
        assertEquals(Panel.Top, game.copy(panel = Panel.Bottom).moveTarget(Session(), saveAwaitsLoad = false))
        assertNull(game.copy(occupiesBoth = true).moveTarget(Session(), saveAwaitsLoad = false))
        assertNull(game.moveTarget(Session().place(Panel.Bottom, ExternalApp("notes", false)), saveAwaitsLoad = false))
        assertNull(game.copy(movesBetweenScreens = false).moveTarget(Session(), saveAwaitsLoad = false))
    }

    @Test fun aChosenSaveDisablesMoveUntilItHasBeenLoadedFresh() {
        val store = SessionStore(MemoryPrefs())
        val game = game("sonic", "duckstation").copy(occupiesBoth = false, movesBetweenScreens = true, saveFolderKey = "duckstation")
        fun target() = game.moveTarget(store.session, store.saveAwaitsLoad(game.saveFolderKey!!))
        assertEquals(Panel.Bottom, target())
        store.setSaveAwaitsLoad("duckstation", true)
        assertNull(target())
        store.setSaveAwaitsLoad("duckstation", false)
        assertEquals(Panel.Bottom, target())
    }

    @Test fun anExitedCompanionLeavesTheGameAndOtherCompanionsAlone() {
        val games = RunningGames()
        games.note(game("sonic", "player").copy(occupiesBoth = false))
        val notes = GameCompanion("notes", "Notes", Panel.Bottom)
        val music = GameCompanion("music", "Music", Panel.Bottom)
        games.noteApp(notes, "player", emptySet())
        games.noteApp(music, "player", emptySet())
        games.forgetCompanion("notes")
        assertEquals(listOf(music), games.forPackage("player")!!.companions)
        assertEquals(setOf("sonic"), games.tiles())
        assertTrue(games.mayHold("player"))
        games.forgetCompanion("notes")
        assertEquals(listOf(music), games.forPackage("player")!!.companions)
    }

    @Test fun aClosedPlayersAppCanBeOpenedBesideAnotherGame() {
        val games = RunningGames()
        games.note(game("old", "closed-player"))
        games.noteHolding("closed-player", closed = true)
        games.note(game("current", "player").copy(occupiesBoth = false))
        val app = GameCompanion("closed-player", "Emulator", Panel.Bottom)
        games.noteApp(app, "player", emptySet())
        // launchInstalled releases the replacement guard after opening the app itself.
        games.forget("closed-player")
        assertEquals(listOf(app), games.forPackage("player")!!.companions)
        assertFalse(games.mayHold("closed-player"))
    }

    @Test fun anUpdateWaitsForAHeldPlayerButNotOneClosedInThisProcess() {
        val games = RunningGames()
        games.restore(setOf("restored"))
        games.noteHolding("left-with-home")
        games.noteHolding("closed", closed = true)
        assertEquals(setOf("restored", "left-with-home"), games.holdingPackages())
        // Closing still counts as holding for launches; only updates may go ahead.
        assertTrue(games.mayHold("closed"))
    }

    @Test fun storageReleasesAFinishedActivityAfterItsWritesSettleAndKeepsEitherLiveDisplayLocked() {
        val games = RunningGames()
        val emulator = "com.explusalpha.GbcEmu"
        val grant = GameActivityGrant("content://foldcade/game-activity/gbc", 100)
        games.noteHolding(emulator, activityGrant = grant)
        var held: Boolean? = true
        val retries = mutableListOf<Long>()
        fun busy(now: Long, active: Set<String> = emptySet()) = games.storageHoldingPackages(active) { name ->
            games.storageActivityClosed(name, now, { marker ->
                assertEquals(grant, marker)
                held
            }, retries::add)
        }

        assertEquals(setOf(emulator), busy(10))
        held = false
        assertEquals(setOf(emulator), busy(20))
        assertEquals(listOf(CLOSE_SETTLE_MS), retries)
        assertEquals(emptySet<String>(), busy(20 + CLOSE_SETTLE_MS))
        assertTrue(games.mayHold(emulator))

        // A session present on either display overrides a stale closure observation.
        assertEquals(setOf(emulator, "bottom"), busy(2_000, setOf(emulator, "bottom")))
        assertEquals(setOf("top", emulator), busy(3_000, setOf("top", emulator)))
        assertEquals(setOf(emulator), busy(4_000))
        held = null
        assertEquals(setOf(emulator), busy(4_000 + CLOSE_SETTLE_MS))
    }

    @Test fun aPlayerThatMayStillHoldAnotherLibraryGameIsNotACompanion() {
        val games = RunningGames()
        games.note(game("current", "player").copy(occupiesBoth = false))
        games.noteHolding("other-player")
        games.noteApp(GameCompanion("other-player", "Other", Panel.Bottom), "player", emptySet())
        assertTrue(games.forPackage("player")!!.companions.isEmpty())
        games.noteHolding("other-player", closed = true)
        // A new library start in that player ends its closed state, including one without a Paused tile.
        games.noteHolding("other-player")
        games.noteApp(GameCompanion("other-player", "Other", Panel.Bottom), "player", emptySet())
        assertTrue(games.forPackage("player")!!.companions.isEmpty())
    }

    private fun game(tile: String, pkg: String, startedAt: Long = 0L) = RunningGame(
        tileId = tile,
        title = tile,
        platformId = "nintendo-3ds",
        packageName = pkg,
        activity = "org.citra.citra_emu.activities.EmulationActivity",
        panel = Panel.Top,
        occupiesBoth = true,
        startedAtMillis = startedAt,
        saves = null,
    )
}
