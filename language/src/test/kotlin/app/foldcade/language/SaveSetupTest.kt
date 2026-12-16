package app.foldcade.language

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SaveSetupTest {
    private val retroArch = PlayerSaveSetting("retroarch.nes", "RetroArch", chosen = false, installed = true,
        packages = listOf("com.retroarch.aarch64"), pick = FolderPick.OpensThere, findable = true)
    private val duck = PlayerSaveSetting("duckstation", "DuckStation", chosen = false, hostedTitle = "DuckStation memory cards",
        hostedSteps = "Point Memory Cards at Foldcade.", installed = true)
    private val arms = PlayerSaveSetting("armsx2", "ARMSX2", chosen = true, saveSyncSteps = "Make a folder card.", installed = true,
        pick = FolderPick.OpensThere)
    private val aps3e = PlayerSaveSetting("aps3e", "aPS3e", chosen = false, installed = true, pick = FolderPick.OwnProvider)
    private val melon = PlayerSaveSetting("melonds", "melonDS", chosen = false, installed = true, pick = FolderPick.OpensThere, findable = true)

    private val model = PickerModel(
        count = 4,
        rowsPerPage = 1,
        focus = GridFocus(cellIndex = 3, lastColumn = 1),
        playerSaves = listOf(retroArch, duck, arms, aps3e, melon),
        retroArch = RetroArchSetting(cores = null, packageName = "com.retroarch.aarch64"),
        eden = mapOf("eden" to EdenSetting(fromRomm = false, packageName = "dev.eden.eden_emulator")),
        signedIn = listOf(SignedInBackend("romm", "RomM")),
    )

    private fun PickerModel.page() = saveSetup!!
    private fun PickerModel.tiles() = saveSetupTiles(this, page())
    private fun PickerModel.tile(key: String) = tiles().first { it.key == key }
    private fun PickerModel.press(meaning: Meaning, repeatCount: Int = 0) = reduce(this, meaning, HostScreen.Bottom, repeatCount)
    private fun PickerModel.on(key: String?) = copy(saveSetup = page().copy(focus = key))
    private fun PickerModel.settle(change: (PickerModel) -> PickerModel) = retainSaveSetup(this, change(this))
    private fun PickerModel.saves(id: String, change: (PlayerSaveSetting) -> PlayerSaveSetting) =
        copy(playerSaves = playerSaves.map { if (it.playerId == id) change(it) else it })

    @Test fun unverifiedHomeEmulatorsNeverClaimTheGamesSync() {
        assertEquals(SaveProtectionCopy.folderSet, SaveSetupCopy.head(0, 2, unverified = true))
        assertEquals(SaveProtectionCopy.folderSet, SaveSetupCopy.head(0, 0, unverified = true))
        assertEquals(SaveSetupCopy.toGo(1), SaveSetupCopy.head(1, 2, unverified = true))
    }

    @Test fun exLaunchModeIsVisibleBeforeAndAfterPickingItsFolder() {
        for (key in listOf("gba-emu.game-boy-advance", "gbc-emu.game-boy", "nes-emu.nes", "snes9x-ex.snes", "md-emu.genesis")) {
            for (done in listOf(false, true)) {
                val tile = SetupTile(key, "EX app", null, listOf(SetupStep.Folder(key, FolderPick.Browse, true, done)))
                assertTrue(SaveSetupCopy.stepBody(tile)!!.contains(SaveSetupCopy.exLaunchModeStep))
            }
        }
        assertNull(SaveSetupCopy.stepBody(SetupTile("melonds", "melonDS", null, emptyList())))
    }

    @Test fun aFolderFoundWithoutAskingSaysWhereOnThePageAndInSettings() {
        val found = model.saves("melonds") { it.copy(chosen = true, foundIn = "saves/nds") }
        // The emulator page names the folder, checked or not; "Folder set" is Set up saves' word alone.
        assertEquals("saves/nds", rowText(Row.PlayerSave("melonds"), found).value)
        assertEquals(Copy.playerSavesSet, rowText(Row.PlayerSave("melonds"), model.saves("melonds") { it.copy(chosen = true) }).value)
        val tile = found.openSaveSetup(HostScreen.Top).tile("melonds")
        assertEquals("saves/nds", tile.foundIn)
        assertTrue(tile.done)
        assertEquals("Found in saves/nds.", SaveSetupCopy.stepBody(tile))
        // The status chip already says Syncing, so the step has no title of its own.
        assertNull(SaveSetupCopy.stepTitle(tile.step))
        assertNull(SaveSetupCopy.stepBody(found.saves("melonds") { it.copy(foundIn = null) }.openSaveSetup(HostScreen.Top).tile("melonds")))
    }

    @Test fun edenWithoutAUserIsOneInEmulatorStep() {
        val ready = model.copy(eden = mapOf("eden" to EdenSetting(fromRomm = true, packageName = "dev.eden.eden_emulator", setupSteps = Copy.edenUserSteps)))
        val eden = ready.openSaveSetup(HostScreen.Top).tile(EDEN_SHELF_KEY)
        val step = eden.step as SetupStep.InApp
        assertEquals(InAppStep.User, step.kind)
        assertEquals(Copy.edenUserSteps, step.steps)
        assertEquals("Add a user in Eden", SaveSetupCopy.stepTitle(step))
        assertEquals("Make a user profile, then come back.", SaveSetupCopy.stepBody(eden))
        assertEquals(EDEN_SHELF_KEY, step.playerId)
        val settled = ready.copy(eden = ready.eden.mapValues { it.value.copy(setupSteps = null) }).openSaveSetup(HostScreen.Top).tile(EDEN_SHELF_KEY)
        assertTrue(settled.done)
        // Without Eden's folder, the folder comes first and no user step shows.
        val noFolder = model.copy(eden = mapOf("eden" to EdenSetting(fromRomm = false, packageName = "dev.eden.eden_emulator", setupSteps = Copy.edenUserSteps)))
        assertTrue(noFolder.openSaveSetup(HostScreen.Top).tile(EDEN_SHELF_KEY).steps.single() is SetupStep.EdenFolder)
    }

    @Test fun duoWithAReadableFolderHasOneUserStepEvenWithoutAKeysGrant() {
        for (linked in listOf(true, false)) {
            val duo = PlayerSaveSetting("eden-duo", "Eden Duo", chosen = true, installed = true,
                setupSteps = Copy.edenUserSteps, thorLinked = linked)
            val ready = model.copy(playerSaves = listOf(duo), eden = mapOf(duo.playerId to
                EdenSetting(fromRomm = !linked, packageName = "dev.igawa6.edenduo", setupSteps = Copy.edenUserSteps)))
            val tile = ready.openSaveSetup(HostScreen.Top).tile(duo.playerId)
            val step = tile.steps.filterIsInstance<SetupStep.InApp>().single()
            assertEquals(InAppStep.User, step.kind)
            assertEquals("Add a user in Eden Duo", SaveSetupCopy.stepTitle(step))
            assertEquals(Copy.edenUserSteps, step.steps)
            assertFalse(step.done)
        }
    }

    @Test fun aPageBackAfterProcessDeathReturnsToItsTileOnceItLoads() {
        val empty = model.copy(playerSaves = emptyList(), retroArch = null, eden = emptyMap())
        val restored = empty.openSaveSetup(HostScreen.Top, target = "melonds")
        // Some emulators load first: the focus waits elsewhere, and the restored tile is still wanted.
        val partial = restored.settle { it.copy(playerSaves = listOf(retroArch)) }
        assertEquals(FIND_SAVES_TILE, partial.page().focus)
        assertEquals("melonds", partial.page().restoring)
        // The pick made behind the picker landed: its check lands, then the focus glides on.
        val loaded = partial.settle { model.copy(saveSetup = it.saveSetup).saves("melonds") { s -> s.copy(chosen = true) } }
        assertEquals("melonds", loaded.page().focus)
        assertEquals("melonds", loaded.page().celebrating)
        assertNull(loaded.page().restoring)
        // Everything landing in one update, with the stand-in focus gone, keeps the restored tile.
        val atOnce = partial.settle { model.copy(saveSetup = it.saveSetup, allFilesGranted = true)
            .saves("melonds") { s -> s.copy(chosen = true) }.saves("retroarch.nes") { s -> s.copy(chosen = true) } }
        assertEquals("melonds", atOnce.page().focus)
        assertEquals("melonds", atOnce.page().celebrating)
        // A move before then wins over the restore.
        val moved = partial.press(Meaning.MoveRight).first
        assertNull(moved.page().restoring)
    }

    @Test fun theStripIsFindSavesThenEveryEmulatorOnSettingsAToZ() {
        val opened = model.openSaveSetup(HostScreen.Top)
        assertEquals(
            listOf(FIND_SAVES_TILE, "aps3e", "armsx2", "duckstation", "eden", "melonds", "retroarch.nes"),
            opened.tiles().map { it.key },
        )
        assertEquals(emulatorShelf(model).map { it.key }, opened.tiles().drop(1).map { it.key })
        // Find saves leads, so the page opens on it.
        assertEquals(FIND_SAVES_TILE, opened.page().focus)
        assertNull(opened.panel)
        assertNull(opened.settings)
    }

    @Test fun eachEmulatorsStepsComeFromItsOwnSettingsRows() {
        val tiles = model.openSaveSetup(HostScreen.Top).tiles().associateBy { it.key }
        assertEquals(
            listOf(SetupStep.Folder("retroarch.nes", FolderPick.OpensThere, findable = true, done = false), SetupStep.Cores(done = false)),
            tiles.getValue("retroarch.nes").steps,
        )
        // Saves in the folder Foldcade hosts: nothing to pick, one thing to do in DuckStation.
        assertEquals(
            listOf(SetupStep.InApp("duckstation", InAppStep.HostedFolder, "Point Memory Cards at Foldcade.", done = false)),
            tiles.getValue("duckstation").steps,
        )
        val armsSteps = tiles.getValue("armsx2").steps
        assertEquals(2, armsSteps.size)
        assertTrue(armsSteps[0].done)
        assertEquals(SetupStep.InApp("armsx2", InAppStep.MemoryCard, "Make a folder card.", done = false), tiles.getValue("armsx2").step)
        assertEquals(listOf(SetupStep.Folder("aps3e", FolderPick.OwnProvider, findable = false, done = false)), tiles.getValue("aps3e").steps)
        assertEquals(listOf(SetupStep.EdenFolder(done = false, playerId = "eden")), tiles.getValue("eden").steps)
        // Every trip through Android's picker has one title, one verb, and says what to tap.
        for (key in listOf("aps3e", "eden", "melonds")) {
            assertEquals(SaveSetupCopy.seeSaves, SaveSetupCopy.stepTitle(tiles.getValue(key).step))
            assertEquals(SaveSetupCopy.allow, SaveSetupCopy.action(tiles.getValue(key)))
            assertEquals(SaveSetupCopy.useThisFolder, SaveSetupCopy.stepBody(tiles.getValue(key)))
        }
        // RetroArch's cores are their own step, named for what Foldcade gets to see.
        val cores = tiles.getValue("retroarch.nes").let { it.copy(steps = it.steps.drop(1)) }
        assertEquals(SaveSetupCopy.seeRetroArch, SaveSetupCopy.stepTitle(cores.step))
        assertEquals(SaveSetupCopy.allow, SaveSetupCopy.action(cores))
        assertEquals("Point Memory Cards at Foldcade.", SaveSetupCopy.stepBody(tiles.getValue("duckstation")))
        assertEquals("Open DuckStation", SaveSetupCopy.action(tiles.getValue("duckstation")))
    }

    @Test fun aStepIsDoneExactlyWhenItsSettingsRowStopsNeedingYou() {
        val ready = model.copy(
            playerSaves = listOf(retroArch.copy(chosen = true), duck.copy(hostedInUse = true), arms.copy(saveSyncing = true, saveSyncSteps = null),
                aps3e.copy(chosen = true, setupSteps = "Install firmware in aPS3e."), melon.copy(chosen = true)),
            retroArch = RetroArchSetting(cores = 12, packageName = "com.retroarch.aarch64"),
            eden = mapOf("eden" to EdenSetting(fromRomm = true, packageName = "dev.eden.eden_emulator")),
        )
        val tiles = ready.openSaveSetup(HostScreen.Top).tiles()
        // With a game on Home for each, a tile wears the cloud exactly while its step waits.
        val played = ready.copy(boardEmulators = tiles.map { it.key }.toSet())
        for (tile in tiles) {
            val row = Row.SettingsTile(SettingsInner.Emulator(tile.key))
            val attention = settingsTileStatus(row, played) == TileStatus.Attention
            assertEquals(tile.key, attention, !tile.done)
            // With none, one still waiting wears nothing: no saves are at stake yet.
            assertEquals(tile.key, null, settingsTileStatus(row, ready))
        }
        val aps = tiles.first { it.key == "aps3e" }
        assertEquals(SetupStep.InApp("aps3e", InAppStep.Setup, "Install firmware in aPS3e.", done = false), aps.step)
        assertEquals(SaveSetupCopy.finishSetup, SaveSetupCopy.stepTitle(aps.step))
    }

    @Test fun findSavesShowsOnlyWhileItCouldFindAFolderSomeoneNeedsAndStaysOnceAllowed() {
        assertTrue(model.openSaveSetup(HostScreen.Top).tiles().first().findSaves)
        // ARMSX2, DuckStation and aPS3e keep theirs where all-files access never reaches.
        val onlyAppData = model.copy(playerSaves = listOf(duck, arms, aps3e), retroArch = null)
        assertTrue(onlyAppData.openSaveSetup(HostScreen.Top).tiles().none { it.findSaves })
        assertTrue(model.copy(allFilesGranted = true).openSaveSetup(HostScreen.Top).tiles().none { it.findSaves })

        val opened = model.openSaveSetup(HostScreen.Top)
        assertTrue(opened.page().offeredFind)
        val allowed = opened.settle { it.copy(allFilesGranted = true) }
        val find = allowed.tiles().first()
        assertTrue(find.findSaves)
        assertTrue(find.done)
        assertEquals(SettingsCopy.accessAllowed, SaveSetupCopy.status(find, allowed.page()))
        // It was on Find saves, which just turned on: it celebrates, then the focus goes on.
        assertEquals(FIND_SAVES_TILE, allowed.page().celebrating)
        assertEquals("aps3e", allowed.advanceSaveSetup(FIND_SAVES_TILE).page().focus)
    }

    @Test fun findSavesAsksForAccessThenSaysWhatItFoundAndHoldsTheFocusWhileTheyLand() {
        val opened = model.openSaveSetup(HostScreen.Top)
        val ask = opened.tile(FIND_SAVES_TILE)
        assertEquals("Foldcade finds the folders", SaveSetupCopy.stepTitle(ask.step))
        assertEquals("Turn on Allow access, then come back.", SaveSetupCopy.stepBody(ask))
        val motion = MotionStyle()
        assertEquals(motion.durationSetupPause, saveSetupPause(ask, motion))

        val allowed = opened.settle { it.copy(allFilesGranted = true) }
        // While the find runs it says so, rather than that nothing was found.
        assertEquals(SaveSetupCopy.looking, SaveSetupCopy.stepBody(allowed.tile(FIND_SAVES_TILE), checking = true))
        assertEquals("Nothing new found.", SaveSetupCopy.stepBody(allowed.tile(FIND_SAVES_TILE)))
        assertEquals(motion.durationSetupPause, saveSetupPause(allowed.tile(FIND_SAVES_TILE), motion))

        val found = allowed.settle { m ->
            m.saves("melonds") { it.copy(chosen = true, foundIn = "saves/nds") }
                .saves("retroarch.nes") { it.copy(chosen = true, foundIn = "RetroArch/saves") }
                .copy(retroArch = RetroArchSetting(cores = 12, packageName = "com.retroarch.aarch64"))
        }
        val find = found.tile(FIND_SAVES_TILE)
        assertEquals(listOf("melonDS", "RetroArch"), find.found)
        // RetroArch's folder was found even while its cores are still to show.
        val coresLeft = found.copy(retroArch = RetroArchSetting(cores = null, packageName = "com.retroarch.aarch64"))
        assertEquals(listOf("melonDS", "RetroArch"), coresLeft.tile(FIND_SAVES_TILE).found)
        assertEquals("Found melonDS and RetroArch.", SaveSetupCopy.stepBody(find, checking = true))
        assertNull(SaveSetupCopy.stepTitle(find.step))
        // One stagger more for each, so the flips are seen before the focus moves.
        assertEquals(motion.durationSetupPause + 2 * motion.durationSetupStagger, saveSetupPause(find, motion))
        // An emulator's own check pauses the same as ever.
        assertEquals(motion.durationSetupPause, saveSetupPause(found.tile("melonds"), motion))
        assertEquals("Found melonDS.", SaveSetupCopy.found(listOf("melonDS")))
        assertEquals("Found aPS3e, melonDS and RetroArch.", SaveSetupCopy.found(listOf("aPS3e", "melonDS", "RetroArch")))
    }

    @Test fun confirmDoesTheStepWithTheHandlingSettingsAlreadyUses() {
        val opened = model.openSaveSetup(HostScreen.Top)
        val expected = mapOf(
            FIND_SAVES_TILE to Effect.OpenAllFilesAccess,
            "aps3e" to Effect.ChoosePlayerSave("aps3e"),
            "armsx2" to Effect.OpenPlayer("armsx2"),
            "duckstation" to Effect.OpenPlayer("duckstation"),
            "eden" to Effect.ShowEdenFolder("eden"),
            "melonds" to Effect.ChoosePlayerSave("melonds"),
            "retroarch.nes" to Effect.ChoosePlayerSave("retroarch.nes"),
        )
        for ((key, effect) in expected) {
            val (after, sent) = opened.on(key).press(Meaning.Activate)
            assertEquals(key, effect, sent)
            // The page stays: Android's picker or the emulator comes back to it.
            assertEquals(key, after.page().focus)
        }
        val cores = opened.settle { it.saves("retroarch.nes") { s -> s.copy(chosen = true) } }.on("retroarch.nes")
        assertEquals(Effect.ShowRetroArchCores, cores.press(Meaning.Activate).second)
    }

    @Test fun leftAndRightWalkTheStripAndStopAtItsEnds() {
        val opened = model.openSaveSetup(HostScreen.Top)
        val keys = opened.tiles().map { it.key }
        var at = opened
        for (key in keys.drop(1)) {
            at = at.press(Meaning.MoveRight).first
            assertEquals(key, at.page().focus)
        }
        assertEquals(keys.last(), at.press(Meaning.MoveRight).first.page().focus)
        // A held D-pad glides.
        assertEquals(keys[keys.size - 2], at.press(Meaning.MoveLeft, repeatCount = 3).first.page().focus)
        assertEquals(keys.first(), opened.press(Meaning.MoveLeft).first.page().focus)
        for (meaning in listOf(Meaning.MoveUp, Meaning.LeftPanel, Meaning.RightPanel, Meaning.Menu, Meaning.Options)) {
            assertEquals(meaning.name, opened to null, opened.press(meaning))
        }
    }

    @Test fun upAndDownMoveALineOfFourAndLandOnTheLastTileOfAShortLine() {
        val opened = model.openSaveSetup(HostScreen.Top)
        val keys = opened.tiles().map { it.key }
        assertTrue("the fixture has a second, shorter line", keys.size in (SAVE_SETUP_COLUMNS + 1) until SAVE_SETUP_COLUMNS * 2)
        val first = opened.on(keys.first())
        assertEquals(keys[SAVE_SETUP_COLUMNS], first.press(Meaning.MoveDown).first.page().focus)
        // Down from the end of the first line lands on the shorter line's last tile.
        val end = opened.on(keys[SAVE_SETUP_COLUMNS - 1])
        assertEquals(keys.last(), end.press(Meaning.MoveDown).first.page().focus)
        val below = opened.on(keys.last())
        assertEquals(below to null, below.press(Meaning.MoveDown))
        assertEquals(keys[keys.lastIndex - SAVE_SETUP_COLUMNS], below.press(Meaning.MoveUp).first.page().focus)
        // A held D-pad glides here too.
        assertEquals(keys[SAVE_SETUP_COLUMNS], first.press(Meaning.MoveDown, repeatCount = 2).first.page().focus)
    }

    @Test fun skippingMarksItForThisRunAndGlidesToTheNextThatNeedsYou() {
        val opened = model.openSaveSetup(HostScreen.Top).on("melonds")
        val (skipped, effect) = opened.press(Meaning.ActivateBottom)
        assertNull(effect)
        assertEquals(setOf("melonds"), skipped.page().skipped)
        assertEquals("retroarch.nes", skipped.page().focus)
        assertEquals(SetupStatus.Skipped, setupStatus(skipped.tile("melonds"), skipped.page()))
        // It wraps round to the first that still needs you.
        assertEquals(FIND_SAVES_TILE, skipped.press(Meaning.Dismiss).first.page().focus)
        // A held X skips one.
        assertEquals(opened to null, opened.press(Meaning.ActivateBottom, repeatCount = 1))
        // Confirm on a skipped tile does its step after all.
        val (back, pick) = skipped.on("melonds").press(Meaning.Activate)
        assertEquals(Effect.ChoosePlayerSave("melonds"), pick)
        assertFalse("melonds" in back.page().skipped)
        // A fresh run asks again.
        assertTrue(skipped.press(Meaning.Back).first.openSaveSetup(HostScreen.Top).page().skipped.isEmpty())
    }

    @Test fun theEmulatorsHomesGamesPlayOnComeFirstAndAreTheOnesCounted() {
        val board = model.copy(boardEmulators = setOf("melonds", "retroarch.nes"))
        val opened = board.openSaveSetup(HostScreen.Top)
        assertEquals(
            listOf(FIND_SAVES_TILE, "melonds", "retroarch.nes", "aps3e", "armsx2", "duckstation", "eden"),
            opened.tiles().map { it.key },
        )
        // R1, the Settings row and the page's head all read this one list.
        assertEquals(listOf("melonds", "retroarch.nes"), savesDue(board).map { it.key })
        assertEquals("2 to go", SaveSetupCopy.head(savesDue(board).size, savesRest(opened.tiles()).size))
        // A skip is for this run alone: the count holds.
        val skipped = opened.on("melonds").press(Meaning.ActivateBottom).first
        assertEquals(2, savesDue(skipped, skipped.tiles()).size)
        // Once Home's games all sync, the head says so while the rest still wear their own marks.
        val synced = board.saves("melonds") { it.copy(chosen = true) }.saves("retroarch.nes") { it.copy(chosen = true) }
            .copy(retroArch = board.retroArch!!.copy(cores = 3))
        assertTrue(savesDue(synced).isEmpty())
        val rest = savesRest(saveSetupTiles(synced, SaveSetupPage())).size
        assertEquals(SaveSetupCopy.gamesSync, SaveSetupCopy.head(0, rest))
        assertEquals(SaveSetupCopy.doneForNow, SaveSetupCopy.endTitle(0, rest))
        assertEquals("Your games sync. Finish any time in Settings › Emulators.", SaveSetupCopy.endBody(0, rest))
        assertNull(rowText(Row.SaveSetup, synced).value)
    }

    @Test fun exStepsAreNumberedWhileTheFolderWaits() {
        val tile = SetupTile("gba-emu.game-boy-advance", "GBA.emu", null, listOf(SetupStep.Folder("gba-emu.game-boy-advance", FolderPick.Browse, true, false)))
        // The title already names GBA.emu, so its step starts at the menu, and "(No State)." never wraps alone.
        assertEquals(listOf(SaveSetupCopy.browse("GBA.emu"), SaveSetupCopy.exLaunchModeStep), numberedSteps(SaveSetupCopy.stepBody(tile)))
        assertTrue(SaveSetupCopy.exLaunchModeStep.endsWith("Main\u00A0Slot\u00A0(No\u00A0State)."))
    }

    @Test fun aSkippedFindSavesIsNotASkippedEmulator() {
        val one = PickerModel(count = 1, rowsPerPage = 1, playerSaves = listOf(melon))
        val opened = one.openSaveSetup(HostScreen.Top)
        assertEquals(FIND_SAVES_TILE, opened.page().focus)
        val passed = opened.press(Meaning.ActivateBottom).first
        assertEquals("1 to go", SaveSetupCopy.head(1, 0))
        // melonDS's folder picked: everything that saves syncs, so All set, Find saves skipped or not.
        val picked = passed.settle { it.saves("melonds") { s -> s.copy(chosen = true) } }.on(null)
        assertTrue(saveSetupFinished(picked.tiles(), picked.page()))
        assertEquals("All set", SaveSetupCopy.endTitle(savesDue(picked, picked.tiles()).size, savesRest(picked.tiles()).size))
    }

    @Test fun skippingNeverQuietsTheSettingsBadgeOrTheNotice() {
        val skipped = model.copy(boardEmulators = setOf("melonds")).openSaveSetup(HostScreen.Top).on("melonds").press(Meaning.ActivateBottom).first
        assertEquals(TileStatus.Attention, settingsTileStatus(Row.SettingsTile(SettingsInner.Emulator("melonds")), skipped))
        assertEquals(model.playerSaves, skipped.playerSaves)
        assertEquals(model.notices, skipped.notices)
        assertEquals(SaveSetupCopy.skipped, SaveSetupCopy.status(skipped.tile("melonds"), skipped.page()))
        assertTrue(saveSetupWanted(skipped))
    }

    @Test fun skippingTheLastOneEndsOnDoneForNowNotAllSetAndConfirmCloses() {
        val one = PickerModel(count = 1, rowsPerPage = 1, playerSaves = listOf(arms, duck.copy(hostedInUse = true)), boardEmulators = setOf("armsx2"))
        val opened = one.openSaveSetup(HostScreen.Top)
        assertEquals("armsx2", opened.page().focus)
        assertEquals("1 to go", SaveSetupCopy.head(savesDue(opened, opened.tiles()).size, savesRest(opened.tiles()).size))
        val done = opened.press(Meaning.ActivateBottom).first
        assertNull(done.page().focus)
        assertTrue(saveSetupFinished(done.tiles(), done.page()))
        // A skipped emulator still does not sync: it still counts, and the page never calls it All set.
        val due = savesDue(done, done.tiles()).size
        assertEquals(1, due)
        assertEquals("1 to go", SaveSetupCopy.head(due, 0))
        assertEquals("Done for now", SaveSetupCopy.endTitle(due, 0))
        // It names where to finish later.
        assertEquals("1 still not syncing. Finish any time in Settings › Emulators.", SaveSetupCopy.endBody(due, 0))
        assertEquals(listOf(HintKey(PromptKey.FaceA, SaveSetupCopy.done)), saveSetupActions(done, done.page()))
        assertNull(done.press(Meaning.Activate).first.saveSetup)
        // The ring rests on the skipped one, and any D-pad press reopens it.
        assertEquals("armsx2", saveSetupResting(done.tiles(), done.page()))
        for (move in listOf(Meaning.MoveLeft, Meaning.MoveRight, Meaning.MoveUp, Meaning.MoveDown)) {
            assertEquals(move.name, "armsx2", done.press(move).first.page().focus)
        }
    }

    @Test fun aPageOpenedBeforeHomesGamesLoadedRanksAgainWhenTheyDo() {
        // Right after a sign-in the page opens before Home names its emulators: none is due yet.
        val early = model.copy(allFilesGranted = true).saves("duckstation") { it.copy(hostedInUse = true) }.openSaveSetup(HostScreen.Top)
        assertEquals("duckstation", early.tiles().first().key)
        val loaded = retainSaveSetup(early, early.copy(boardEmulators = setOf("melonds", "armsx2")))
        assertEquals(listOf("armsx2", "melonds", "duckstation"), loaded.tiles().take(3).map { it.key })
        // The focus stays where it was.
        assertEquals(early.page().focus, loaded.page().focus)
    }

    @Test fun fromAllSetTheDpadStillReachesTheEnds() {
        val one = PickerModel(count = 1, rowsPerPage = 1, playerSaves = listOf(arms.copy(saveSyncing = true, saveSyncSteps = null), duck.copy(hostedInUse = true)))
        val end = one.openSaveSetup(HostScreen.Top)
        assertNull(end.page().focus)
        assertNull(saveSetupResting(end.tiles(), end.page()))
        assertEquals(end.tiles().last().key, end.press(Meaning.MoveLeft).first.page().focus)
        assertEquals(end.tiles().first().key, end.press(Meaning.MoveRight).first.page().focus)
    }

    @Test fun dueFirstThenSyncingThenNotSetUpAndTheOrderHoldsWhileTheWalkGoesOn() {
        // melonDS and ARMSX2 have games on Home; DuckStation syncs; aPS3e and Eden have none.
        val board = model.copy(boardEmulators = setOf("melonds", "armsx2", "duckstation"), allFilesGranted = true)
            .saves("duckstation") { it.copy(hostedInUse = true) }
        val opened = board.openSaveSetup(HostScreen.Top)
        val keys = opened.tiles().map { it.key }
        assertEquals(listOf("armsx2", "melonds"), keys.take(2))
        val synced = opened.tiles().indexOfFirst { it.done }
        val quiet = opened.tiles().indexOfFirst { !it.done && !it.onHome }
        assertTrue("$keys", synced in 2 until quiet)
        assertTrue("$keys", opened.tiles().drop(quiet).all { !it.onHome && !it.done })
        // A not-set-up one reads so, quietly; a due one needs you.
        assertEquals(SaveSetupCopy.notSetUp, SaveSetupCopy.status(opened.tile("aps3e"), opened.page()))
        assertEquals(SaveSetupCopy.needsYou, SaveSetupCopy.status(opened.tile("melonds"), opened.page()))
        // melonDS starting to sync keeps its place, so the strip never shuffles under the focus.
        val picked = opened.settle { it.saves("melonds") { s -> s.copy(chosen = true) } }
        assertTrue(picked.tile("melonds").done)
        assertEquals(keys, picked.tiles().map { it.key })
        // The next run puts it with the ones that sync.
        val again = picked.press(Meaning.Back).first.openSaveSetup(HostScreen.Top)
        assertEquals("armsx2", again.tiles().first().key)
        assertTrue(again.tiles().indexOfFirst { it.key == "melonds" } > 0)
    }

    @Test fun nothingLeftOpensOnAllSetAndASyncingTileOpensItsSettingsPage() {
        val fine = PickerModel(count = 1, rowsPerPage = 1, playerSaves = listOf(melon.copy(chosen = true)), allFilesGranted = true)
        val opened = fine.openSaveSetup(HostScreen.Top)
        assertNull(opened.page().focus)
        assertTrue(savesDue(opened, opened.tiles()).isEmpty())
        assertEquals("All set", SaveSetupCopy.head(0, 0))
        assertEquals("All set", SaveSetupCopy.endTitle(0, 0))
        assertNull(SaveSetupCopy.endBody(0, 0))
        assertFalse(saveSetupWanted(fine))
        val (settings, effect) = opened.on("melonds").press(Meaning.Activate)
        assertNull(effect)
        assertNull(settings.saveSetup)
        assertEquals(SettingsInner.Emulator("melonds"), settings.settings!!.inner)
        assertTrue(settings.settings!!.onRows)
        assertEquals(SettingsCategory.Players, settingsCategories(settings)[settings.settings!!.category])
        assertEquals(SettingsCopy.title, SaveSetupCopy.action(opened.tile("melonds")))
    }

    @Test fun backClosesToTheGridOrToTheSettingsRowThatOpenedIt() {
        val closed = model.openSaveSetup(HostScreen.Top).press(Meaning.Back).first
        assertNull(closed.saveSetup)
        assertEquals(model.focus, closed.focus)

        var settings = model.openSettings(HostScreen.Top, SettingsCategory.Players)
        settings = settings.copy(settings = settings.settings!!.copy(onRows = true, row = settingsRows(SettingsCategory.Players, model).indexOf(Row.SaveSetup)))
        // The row says how many Home's games still wait on, in the attention colour, and opens the page.
        assertEquals(RowText(SaveSetupCopy.title), rowText(Row.SaveSetup, model))
        val board = model.copy(boardEmulators = setOf("melonds", "aps3e"))
        assertEquals(RowText(SaveSetupCopy.title, SaveSetupCopy.toGo(2)), rowText(Row.SaveSetup, board))
        assertEquals(RowControl.Value(SaveSetupCopy.toGo(2), attention = true, opens = true), rowControl(Row.SaveSetup, board))
        // The A held from the row before does not open it.
        assertEquals(settings.settings, settings.press(Meaning.Activate, repeatCount = 2).first.settings)
        val opened = settings.press(Meaning.Activate).first
        assertNull(opened.settings)
        assertEquals(settings.settings, opened.page().settings)
        val back = opened.press(Meaning.Back).first
        assertNull(back.saveSetup)
        assertEquals(settings.settings, back.settings)
    }

    @Test fun aHeldKeyFromBeforeActsOnceOnlyTheDPadRepeats() {
        val opened = model.openSaveSetup(HostScreen.Top)
        for (meaning in listOf(Meaning.Activate, Meaning.ActivateBottom, Meaning.Dismiss, Meaning.Back)) {
            assertEquals(meaning.name, opened to null, opened.press(meaning, repeatCount = 1))
        }
        // A dialog over the page, as a Try again, takes the keys first.
        val asked = opened.copy(dialog = edenWrongFolderDialog(HostScreen.Bottom))
        val (answered, choice) = asked.press(Meaning.Activate)
        assertEquals(Effect.DialogChoice(DialogButton.TryAgain, DialogKind.EdenWrongFolder), choice)
        assertEquals(opened.saveSetup, answered.saveSetup)
    }

    @Test fun theButtonsWearTheUsersOwnKeys() {
        val swapped = model.copy(faceMap = faceMapWithConfirm(FaceMap.standard(), PromptKey.FaceB)).openSaveSetup(HostScreen.Top).on("melonds")
        val actions = saveSetupActions(swapped, swapped.page())
        assertEquals(listOf(HintKey(PromptKey.FaceB, SaveSetupCopy.allow), HintKey(actionFaces(swapped.faceMap).bottomGlyph, SaveSetupCopy.skip)), actions)
        assertNotEquals(actions[0].key, actions[1].key)
        // Skip leaves once nothing is left to skip.
        val synced = swapped.settle { it.saves("melonds") { s -> s.copy(chosen = true) } }.on("melonds")
        assertEquals(listOf(HintKey(PromptKey.FaceB, SettingsCopy.title)), saveSetupActions(synced, synced.page()))
        // Calibrated so X confirms, skip moves off X with the bottom role.
        val xConfirms = model.copy(faceMap = faceMapWithConfirm(FaceMap.standard(), PromptKey.FaceX)).openSaveSetup(HostScreen.Top).on("melonds")
        val keys = saveSetupActions(xConfirms, xConfirms.page()).map { it.key }
        assertEquals(PromptKey.FaceX, keys[0])
        assertNotEquals(PromptKey.FaceX, keys[1])
        assertEquals(Meaning.ActivateBottom, meaningOf(keyOfPrompt(keys[1]), faces = xConfirms.faceMap))
    }

    @Test fun aStepDoneBehindAndroidsPickerChecksThenGlidesOnUnlessTheFocusMoved() {
        val opened = model.openSaveSetup(HostScreen.Top).on("melonds")
        val picked = opened.settle { it.saves("melonds") { s -> s.copy(chosen = true) } }
        assertEquals("melonds", picked.page().celebrating)
        assertEquals("melonds", picked.page().focus)
        val glided = picked.advanceSaveSetup("melonds")
        assertNull(glided.page().celebrating)
        assertEquals("retroarch.nes", glided.page().focus)
        // Moved away first: the focus stays where the user put it.
        val moved = picked.press(Meaning.MoveLeft).first
        assertNull(moved.page().celebrating)
        assertEquals(moved, moved.advanceSaveSetup("melonds"))
        // Confirm while the check lands goes on at once.
        assertEquals("retroarch.nes", picked.press(Meaning.Activate).first.page().focus)
        // A tile with a second step shows it, without a celebration.
        val folder = model.copy(playerSaves = listOf(arms.copy(chosen = false))).openSaveSetup(HostScreen.Top).on("armsx2")
        val next = folder.settle { it.saves("armsx2") { s -> s.copy(chosen = true) } }
        assertNull(next.page().celebrating)
        assertEquals(InAppStep.MemoryCard, (next.tile("armsx2").step as SetupStep.InApp).kind)
    }

    @Test fun theFocusWaitsWhileTheNewFolderIsStillBeingRead() {
        val opened = model.openSaveSetup(HostScreen.Top).on("melonds")
        val picked = opened.settle { it.saves("melonds") { s -> s.copy(chosen = true) }.copy(checkingSaves = true) }
        assertEquals("melonds", picked.page().celebrating)
        assertEquals(picked, picked.advanceSaveSetup("melonds"))
        assertEquals("melonds", picked.press(Meaning.Activate).first.page().focus)
        val read = picked.copy(checkingSaves = false)
        assertEquals("retroarch.nes", read.advanceSaveSetup("melonds").page().focus)
    }

    @Test fun aStepThatShowsUpOnlyAfterTheFolderCallsTheCelebrationOff() {
        val folder = model.copy(playerSaves = listOf(aps3e)).openSaveSetup(HostScreen.Top).on("aps3e")
        // The folder lands first; aPS3e's own setup is read a moment later, from that folder.
        val picked = folder.settle { it.saves("aps3e") { s -> s.copy(chosen = true) } }
        assertEquals("aps3e", picked.page().celebrating)
        val read = picked.settle { it.saves("aps3e") { s -> s.copy(setupSteps = "Install firmware in aPS3e.") } }
        assertNull(read.page().celebrating)
        assertEquals("aps3e", read.page().focus)
        // Read after the pause began: the focus still stays on it.
        val late = picked.copy(playerSaves = read.playerSaves).advanceSaveSetup("aps3e")
        assertEquals("aps3e", late.page().focus)
        assertNull(late.page().celebrating)
    }

    @Test fun anInAppStepDoneInTheEmulatorChecksOnReturn() {
        val opened = model.openSaveSetup(HostScreen.Top).on("duckstation")
        assertEquals(Effect.OpenPlayer("duckstation"), opened.press(Meaning.Activate).second)
        val back = opened.settle { it.saves("duckstation") { s -> s.copy(hostedInUse = true) } }
        assertTrue(back.tile("duckstation").done)
        assertEquals("duckstation", back.page().celebrating)
        // Not done there: the same step waits.
        val notYet = opened.settle { it.copy(shelfEpoch = it.shelfEpoch + 1) }
        assertEquals(opened.page(), notYet.page())
    }

    @Test fun allSetNeverStandsWhileSomethingNeedsYouAgain() {
        val fine = PickerModel(count = 1, rowsPerPage = 1, playerSaves = listOf(melon.copy(chosen = true)), allFilesGranted = true)
        val opened = fine.openSaveSetup(HostScreen.Top)
        assertNull(opened.page().focus)
        val lost = opened.settle { it.saves("melonds") { s -> s.copy(chosen = false) } }
        assertEquals("melonds", lost.page().focus)
    }

    @Test fun aTileThatLeavesHandsTheFocusOn() {
        val opened = model.openSaveSetup(HostScreen.Top).on("duckstation")
        val gone = opened.settle { it.copy(playerSaves = it.playerSaves.filter { s -> s.playerId != "duckstation" }) }
        assertEquals(FIND_SAVES_TILE, gone.page().focus)
        // While nothing has loaded yet, a page brought back keeps its tile.
        val restored = PickerModel(count = 0, rowsPerPage = 1).openSaveSetup(HostScreen.Top, target = "melonds")
        assertEquals("melonds", restored.page().focus)
        assertEquals("melonds", restored.settle { it.copy(shelfEpoch = 1) }.page().focus)
        assertEquals("melonds", restored.settle { it.copy(playerSaves = listOf(melon)) }.page().focus)
    }

    @Test fun aPickThatWasNotItsFolderSaysWhyUnderTheStepUntilTheStepChanges() {
        val opened = model.openSaveSetup(HostScreen.Top).on("melonds")
        val text = SaveSetupCopy.wrongFolder("Azahar", listOf("sdmc", "config"))
        assertEquals("Not Azahar’s folder. Look for one with config or sdmc.", text)
        assertEquals("Not Azahar’s folder. Look for one with config, nand or sdmc.", SaveSetupCopy.wrongFolder("Azahar", listOf("sdmc", "config", "nand")))
        assertEquals("That isn’t melonDS’s folder. Try another.", SaveSetupCopy.wrongFolder("melonDS", emptyList()))
        assertNull(opened.noteSaveSetup("azahar", text))
        val noted = opened.noteSaveSetup("melonds", text)!!
        assertEquals(SetupNote("melonds", text), noted.page().note)
        // Unrelated changes keep it; moving or the step finishing drops it.
        assertEquals(noted.page().note, noted.settle { it.copy(shelfEpoch = 1) }.page().note)
        assertNull(noted.press(Meaning.MoveRight).first.page().note)
        assertNull(noted.settle { it.saves("melonds") { s -> s.copy(chosen = true) } }.page().note)
        assertNull(noted.press(Meaning.Activate).first.page().note)
    }

    @Test fun aRommSignInWantsThePageOnlyWhileAnEmulatorNeedsAStep() {
        assertTrue(saveSetupWanted(model))
        val ready = model.copy(
            playerSaves = listOf(melon.copy(chosen = true)),
            retroArch = null,
            eden = emptyMap(),
        )
        assertFalse(saveSetupWanted(ready))
        // Find saves alone is optional, never a reason to open the page.
        assertFalse(saveSetupWanted(ready.copy(playerSaves = listOf(melon.copy(chosen = true)))))
    }

    @Test fun keysThatOpenThePageStayKeys() {
        // The bottom button reaches the page as ActivateBottom, as on a grid.
        assertEquals(Meaning.ActivateBottom, meaningOf(KeyEvent.KEYCODE_BUTTON_X))
        assertNull(meaningOf(KeyEvent.KEYCODE_BUTTON_B, repeatCount = 1))
    }
}
