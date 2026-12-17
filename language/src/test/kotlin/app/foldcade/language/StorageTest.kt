package app.foldcade.language

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageTest {
    @Test fun theStorageRestoreDialogsKeepTheirSafeChoices() {
        val missing = storageSaveMissingDialog(HostScreen.Bottom)
        assertEquals("No save on RomM", missing.title)
        assertEquals("RomM no longer has a save for this game.", missing.body)
        assertEquals(listOf(DialogButton.StartWithoutIt, DialogButton.NotNow), missing.buttons)
        assertEquals("Start without it", dialogButtonLabel(missing.buttons.first()))
        assertEquals(DialogButton.NotNow, missing.buttons[missing.safeIndex])
        assertEquals(DialogButton.NotNow, missing.buttons[missing.index])

        val player = storageSaveWrongPlayerDialog(HostScreen.Bottom, "melonDS")
        assertEquals("Your save is for melonDS", player.title)
        assertEquals("Switch this game back to melonDS to bring it back.", player.body)
        assertEquals(listOf(DialogButton.NotNow), player.buttons)
        assertEquals(DialogButton.NotNow, player.buttons[player.safeIndex])
    }

    private val game = item("game", StorageKind.RommGame, 14_200_000_000, StorageStatus.OnRomm, StorageCost.RommGame)
    private val only = item("only", StorageKind.LocalGame, 7_100_000_000, StorageStatus.OnlyCopy, StorageCost.OnlyCopy)
    private val save = item("save", StorageKind.Saves, 80_000, StorageStatus.OnRomm, StorageCost.Saves)
    private val locked = item("locked", StorageKind.Saves, 5_000, StorageStatus.SharedCard, StorageCost.Saves)
    private val app = item("app", StorageKind.App, 128_000, null, StorageCost.AppInfo).copy(art = StorageArt.App("app.example"))
    private val model = PickerModel(count = 0, rowsPerPage = 1).openStorage().let {
        it.copy(storage = it.storage!!.measure(StorageTab.Games, listOf(only, game))
            .measure(StorageTab.Saves, listOf(locked, save)).measure(StorageTab.Apps, listOf(app)))
    }

    @Test fun aFocusThePlayerMovedFollowsItsIdThroughMeasurement() {
        val page = press(press(model, Meaning.MoveDown).first, Meaning.MoveUp).first.storage!!
        assertEquals(listOf(game.id, only.id), page.rows.map { it.id })
        val updated = page.measure(StorageTab.Games, listOf(only, game.copy(sizeBytes = 10)))
        assertEquals("game", updated.focus)
        assertEquals("only", updated.rows.first().id)
        assertEquals("only", updated.measure(StorageTab.Games, listOf(only)).focus)
    }

    /**
     * Rows arrive in batches of folders read in name order, so the first batch's largest game took focus and the
     * list opened scrolled to it, hiding every larger download that sorted in above. A Thor showed 9 of 30 rows.
     */
    @Test fun untilThePlayerMovesFocusStaysOnTheLargestRow() {
        val small = game.copy(id = "29", name = "Fantasy Life", sizeBytes = 1_073_741_884)
        val large = game.copy(id = "64", name = "Sonic X Shadow Generations", sizeBytes = 15_169_610_688)
        val first = PickerModel(count = 0, rowsPerPage = 1).openStorage().storage!!.measure(StorageTab.Games, listOf(small), complete = false)
        assertEquals(small.id, first.focus)
        val more = first.measure(StorageTab.Games, listOf(small, large), complete = false)
        assertEquals(listOf(large.id, small.id), more.rows.map { it.id })
        assertEquals(large.id, more.focus)
        assertEquals(large.id, more.measure(StorageTab.Games, listOf(small, large)).focus)

        // A tab the player steps to starts on its largest row again.
        val model = PickerModel(count = 0, rowsPerPage = 1).let { it.copy(storage = more) }
        // Up on the top row moves nothing, so it chooses nothing: a larger arrival still takes focus.
        val nudged = press(model.copy(storage = first), Meaning.MoveUp).first.storage!!
        assertEquals(small.id, nudged.focus)
        assertEquals(large.id, nudged.measure(StorageTab.Games, listOf(small, large), complete = false).focus)
        val moved = press(model, Meaning.MoveDown).first.storage!!
        assertEquals(small.id, moved.measure(StorageTab.Games, listOf(small, large.copy(sizeBytes = 16_000_000_000))).focus)
        val back = moved.selectTab(StorageTab.Saves).selectTab(StorageTab.Games)
        assertEquals(small.id, back.measure(StorageTab.Games, listOf(small.copy(sizeBytes = 20_000_000_000), large)).focus)
    }

    @Test fun aNewGameWaitingForItsSizeDoesNotTakeAVisibleSlot() {
        val fan = only.copy(id = "fan", name = "Fan QA", sizeBytes = 0, sizeKnown = false, measuring = true)
        val tetris = only.copy(id = "tetris", name = "Tetris DS", sizeBytes = 16_800_000)
        val unreadable = only.copy(id = "unknown", name = "A game", sizeKnown = false)

        val first = StoragePage().measure(StorageTab.Games, listOf(fan, game, unreadable), complete = false)
        assertEquals(listOf(game.id, unreadable.id), first.rows.map { it.id })
        val earlier = first.measure(StorageTab.Games, listOf(tetris, game, unreadable)).copy(focus = tetris.id, focusMoved = true)
        val reopened = model.copy(storage = earlier).openStorage(StorageTab.Games).storage!!
        val sizingTetris = tetris.copy(sizeBytes = 0, sizeKnown = false, measuring = true)
        val partial = reopened.measure(StorageTab.Games, listOf(fan, sizingTetris, unreadable), complete = false)
        assertEquals(listOf(game.id, tetris.id, unreadable.id), partial.rows.map { it.id })
        assertEquals(tetris.id, partial.focus)
        assertEquals(tetris.sizeBytes, partial.focused?.sizeBytes)
        assertTrue(partial.focused!!.measuring)
        assertFalse(partial.focused!!.deletable)

        val sizedFan = fan.copy(sizeBytes = 24_600, sizeKnown = true, measuring = false)
        val complete = partial.measure(StorageTab.Games, listOf(unreadable, sizedFan, tetris, game))
        assertEquals(listOf(game.id, tetris.id, fan.id, unreadable.id), complete.rows.map { it.id })
        assertEquals(tetris.id, complete.focus)
    }

    @Test fun theFirstSavesListWaitsForEveryRowsProtectionStatus() {
        val checking = StoragePage(tab = StorageTab.Saves)
        val partial = checking.measure(StorageTab.Saves, listOf(locked.copy(measuring = true)), complete = false)
        assertTrue(partial.measuring)
        assertTrue(partial.rows.isEmpty())
        assertNull(partial.focus)
        assertTrue(storageHints(partial, model.faceMap).none { it.key == PromptKey.FaceA })

        val finished = partial.measure(StorageTab.Saves, listOf(locked, save))
        assertFalse(finished.measuring)
        assertEquals(listOf(save, locked), finished.rows)
        assertEquals(save.id, finished.focus)
    }

    @Test fun savesSortByKnownSizeThenName() {
        val missing = save.copy(id = "missing", name = "Aardvark", sizeBytes = Long.MAX_VALUE, sizeKnown = false)
        val zebra = save.copy(id = "zebra", name = "Zebra")
        val ant = save.copy(id = "ant", name = "ant")
        val zero = save.copy(id = "zero", name = "Zero", sizeBytes = 0)
        assertEquals(listOf(ant, zebra, zero, missing), storageSort(listOf(missing, zero, zebra, ant)))
    }

    @Test fun appInfoReturnCanUpdateTheSameRowOrRemoveAnUninstalledApp() {
        val apps = model.copy(storage = model.storage!!.selectTab(StorageTab.Apps))
        val (handoff, effect) = press(apps, Meaning.Activate)
        assertEquals(Effect.StorageAppInfo("app.example"), effect)
        val smaller = handoff.storage!!.measure(StorageTab.Apps, listOf(app.copy(sizeBytes = 12)))
        assertEquals(app.id, smaller.focus)
        assertEquals("12 B", smaller.focused?.sizeLabel)
        val uninstalled = smaller.measure(StorageTab.Apps, emptyList())
        assertTrue(uninstalled.rows.isEmpty())
        assertNull(uninstalled.focus)
    }

    @Test fun reopeningStorageKeepsCompletedTabsAndTheUsageAccessPrompt() {
        val settings = PickerModel(count = 0, rowsPerPage = 1).openSettings(HostScreen.Top, SettingsCategory.Screens)
        val opened = settings.openStorage()
        val measuring = opened.storage!!.copy(usageAccessMissing = true)
        val settled = measuring.measure(StorageTab.Apps, listOf(app.copy(sizeKnown = false)))
        val reopened = opened.copy(storage = settled).openStorage(StorageTab.Apps)
        val page = reopened.storage!!
        assertEquals(StorageTab.Apps, page.tab)
        assertEquals(app.id, page.focus)
        assertFalse(page.measuring)
        assertTrue(StorageTab.Saves in page.loading)
        assertEquals(Effect.StorageUsageAccess, press(reopened, Meaning.Activate).second)
        assertEquals(settings.settings, press(reopened, Meaning.Back).first.settings)
    }

    @Test fun deletingTheFocusAndAnEarlierRowMovesToTheNextSurvivor() {
        val items = listOf("A", "B", "C", "D").mapIndexed { index, id -> game.copy(id = id, sizeBytes = 4L - index) }
        val page = StoragePage().measure(StorageTab.Games, items).copy(focus = "B", focusMoved = true)
        assertEquals("C", page.measure(StorageTab.Games, items.drop(2)).focus)
    }

    @Test fun roundedSizesPromoteAtUnitBoundaries() {
        assertEquals("999 MB", StorageCopy.size(999_499_999))
        assertEquals("1.0 MB", StorageCopy.size(999_500))
        assertEquals("1.0 GB", StorageCopy.size(999_500_000))
        assertEquals("1.0 TB", StorageCopy.size(999_500_000_000))
    }

    @Test fun basketAndBackAreScopedToTheirTab() {
        val games = press(model, Meaning.Options).first
        assertEquals(setOf("game"), games.storage!!.checked)
        // Everything Y would check is checked: B says Clear checks, so Y's hint steps aside rather than say it twice.
        assertTrue(storageHints(games.storage!!, games.faceMap).none { it.key == PromptKey.FaceY })
        assertEquals("Clear checks", storageHints(games.storage!!, games.faceMap).single { it.key == PromptKey.FaceB }.label)
        val saves = press(games, Meaning.LetterForward).first
        assertEquals(StorageTab.Saves, saves.storage!!.tab)
        assertEquals(emptySet<String>(), saves.storage!!.checked)
        assertEquals(Effect.DeleteStorage(setOf("save")), press(saves, Meaning.ActivateBottom).second)
        val selection = press(saves, Meaning.Activate).first
        val cleared = press(selection, Meaning.Back).first
        assertTrue(cleared.storage!!.checked.isEmpty())
        assertEquals(setOf("game"), press(cleared, Meaning.MoveLeft).first.storage!!.checked)
        assertNull(press(cleared, Meaning.Back).first.storage)
    }

    @Test fun anOnlyCopyRequiresAnIndividualCheckAndTheBasketNamesTheCost() {
        val checked = press(press(press(model, Meaning.Options).first, Meaning.MoveDown).first, Meaning.Activate).first.storage!!
        assertEquals("2 to delete · 21.3 GB · 1 is the only copy", storageBasket(checked).summary)
        // Removal for good leads the costs, and its item leads the names.
        // Beside another item, "RomM keeps it." would not say which: the basket counts.
        assertEquals(listOf("1 has no other copy and is removed for good.", "RomM keeps 1 game. It downloads again over Wi-Fi."), storageBasket(checked).costs.map { it.second })
        assertEquals(listOf("only", "game"), storageBasket(checked).shown.map { it.id })
        assertTrue(storageHints(checked, model.faceMap).any { it.label == "Hold to delete 2 · 21.3 GB" })
        // Everything Y would check is checked: Y does nothing more, and B is what clears.
        assertEquals(checked.checked, press(model.copy(storage = checked), Meaning.Options).first.storage!!.checked)
        assertTrue(press(model.copy(storage = checked), Meaning.Back).first.storage!!.checked.isEmpty())
        // Alone, the card's own line is the basket's.
        assertEquals(listOf(StorageCopy.rommGame), storageBasket(checked.check(setOf("game"))).costs.map { it.second })
    }

    @Test fun aDownloadWhoseFolderHoldsAnotherAppsBuildSaysTheBuildStays() {
        // A Peanuts build beside a RomM download: RomM can't bring it back, so the delete leaves it and the row says so.
        val built = game.copy(id = "built", keepsOtherFiles = true)
        assertEquals("RomM keeps it. Downloads again over Wi-Fi. Files other apps made for it stay.", built.costLine)
        assertTrue(built.checkAll)
        assertEquals(StorageCopy.rommGame, game.costLine)
        // A lock says only why it is locked.
        assertEquals(StorageCopy.playing, built.copy(status = StorageStatus.Playing).costLine)
        // Alone, the basket says what the card does; beside others, once, after what the downloads cost.
        val alone = StoragePage().measure(StorageTab.Games, listOf(game, built)).check(setOf("built"))
        assertEquals(listOf(StorageCopy.rommGame, StorageCopy.otherFilesStay), storageBasket(alone).costs.map { it.second })
        val both = alone.check(setOf("game", "built"))
        assertEquals(listOf("RomM keeps 2 games. They download again over Wi-Fi.", "Files other apps made for these games stay."),
            storageBasket(both).costs.map { it.second })
    }

    @Test fun checkAllLeavesAPlayersOwnFileOutAndItsLineSaysWhy() {
        val own = item("own", StorageKind.LocalGame, 2_000_000_000, StorageStatus.OnRomm, StorageCost.OwnCopy)
        val page = StoragePage().measure(StorageTab.Games, listOf(game, own))
        val all = press(model.copy(storage = page), Meaning.Options).first.storage!!
        assertEquals(setOf("game"), all.checked)
        assertFalse(own.checkAll)
        assertEquals("Your own file, so Check all skips it. RomM has this\u00A0game\u00A0too.", own.costLine)
        // Its row says so quietly where a RomM download says when it was played.
        assertTrue(StorageCopy.ownFile in own.copy(lastPlayedMillis = 1L).subline())
        assertFalse(own.copy(lastPlayedMillis = 1L).subline().any { it.startsWith("Played") })
        val both = all.check(setOf("game", "own"))
        assertEquals(listOf(StorageCopy.rommGames(1), StorageCopy.ownCopies(1)), storageBasket(both).costs.map { it.second })
        assertEquals("1 is your own file. RomM has this\u00A0game\u00A0too.", StorageCopy.ownCopies(1))
        val owns = both.measure(StorageTab.Games, listOf(game, own, own.copy(id = "own2")))
            .check(setOf("own", "own2"))
        assertEquals(listOf("2 are your own files. RomM has these\u00A0games\u00A0too."), storageBasket(owns).costs.map { it.second })
    }

    @Test fun lockedSavesAndAppInfoHaveTheirOwnActions() {
        val saves = model.copy(storage = model.storage!!.selectTab(StorageTab.Saves).copy(focus = "locked", message = "Earlier notice"))
        // A shared card is removed in the emulator, not in Saves: A says so rather than open Saves.
        val (same, effect) = press(saves, Meaning.Activate)
        assertEquals(StorageCopy.sharedCard, same.storage!!.message)
        assertNull(effect)
        // A save that isn't on RomM yet is fixed in Saves, so A opens it.
        val unsynced = save.copy(id = "unsynced", status = StorageStatus.NotOnRommYet)
        val toSaves = model.copy(storage = StoragePage(tab = StorageTab.Saves).measure(StorageTab.Saves, listOf(unsynced)))
        assertEquals(Effect.OpenSaves("save"), press(toSaves, Meaning.Activate).second)
        assertNull(press(saves, Meaning.ActivateBottom).second)
        val apps = model.copy(storage = model.storage!!.selectTab(StorageTab.Apps))
        assertEquals(Effect.StorageAppInfo("app.example"), press(apps, Meaning.Activate).second)
        assertNull(press(apps, Meaning.ActivateBottom).second)
        assertEquals(Effect.StorageUsageAccess, press(apps.copy(storage = apps.storage!!.copy(usageAccessMissing = true)), Meaning.Activate).second)
    }

    @Test fun aPausedGameWithoutAnActionExplainsHowToCloseIt() {
        val locked = game.copy(status = StorageStatus.Paused)
        val page = model.storage!!.measure(StorageTab.Games, listOf(locked))
        val (after, effect) = press(model.copy(storage = page), Meaning.Activate)
        assertNull(effect)
        assertEquals("Paused. Close it from Home first.", after.storage!!.message)
        assertFalse(locked.deletable)
    }

    @Test fun problemSavesUseTheSavePickerHeadlineAndKeepTheirLock() {
        val incident = SaveIncident("gba-wrong-folder", IncidentKind.WrongFolder, "gba-emu", "GBA.emu",
            listOf("fixture"), null, null, Evidence(EvidenceKind.Config, "Changed folder"), 1)
        val problem = SaveStatus.Problem(incident)
        val row = save.copy(status = StorageStatus.SaveNeedsAttention, lockCopy = StorageCopy.saveProblem(problem))
        // The row's word is short and says where to go; the headline itself is the reason.
        assertEquals("Fix in Saves", row.statusLabel)
        // The row, the hint and the reason name one action; "Check" stays the page's verb for ticking a row.
        val fixPage = model.copy(storage = StoragePage(tab = StorageTab.Saves).measure(StorageTab.Saves, listOf(row)))
        assertTrue(storageHints(fixPage.storage!!, fixPage.faceMap).any { it.label == "Fix in Saves" })
        assertTrue(row.lockedReason!!.endsWith("Fix\u00A0it\u00A0in\u00A0Saves."))
        assertEquals("GBA.emu is saving somewhere else. ${StorageCopy.openSavesToFix}", row.lockedReason)
        assertTrue(row.opensSaves)
        assertEquals(row.lockedReason, row.costLine)
        assertFalse(row.deletable)
        assertEquals(StorageMark.Locked, row.mark)
        assertEquals(Effect.OpenSaves("save"), press(model.copy(storage = StoragePage(tab = StorageTab.Saves)
            .measure(StorageTab.Saves, listOf(row))), Meaning.Activate).second)
    }

    @Test fun onlyWaitingKeepsTheSyncAdviceAndAnOpenEmulatorIsNamed() {
        val waiting = save.copy(status = StorageStatus.NotOnRommYet, lockCopy = StorageCopy.saveProblem(SaveStatus.Waiting(1)))
        assertEquals(StorageCopy.notOnRomm, waiting.costLine)
        val unchecked = SaveStatus.Unconfirmed(UnconfirmedWhy.GameNotChecked)
        assertEquals("${SavePickerCopy.header(unchecked)}. ${StorageCopy.openSavesToFix}", StorageCopy.saveProblem(unchecked)?.reason)
        assertFalse(StorageCopy.openSavesToFix.contains(' '))
        assertNull(StorageCopy.saveProblem(SaveStatus.Protected(1, 2)))
        val open = save.copy(status = StorageStatus.InUse, lockCopy = StorageCopy.emulatorOpen("Eden"))
        assertTrue("Eden open" in open.subline())
        assertEquals("Eden is still open. Close it, then come back.", open.lockedReason)
        assertFalse(open.deletable)
        assertFalse(open.checkAll)
        // Closing the emulator is the fix, so A says why rather than open Saves, and its hint doesn't offer Saves.
        assertFalse(open.opensSaves)
        val page = model.copy(storage = StoragePage(tab = StorageTab.Saves).measure(StorageTab.Saves, listOf(open)))
        val (after, effect) = press(page, Meaning.Activate)
        assertNull(effect)
        assertEquals("Eden is still open. Close it, then come back.", after.storage!!.message)
        assertTrue(storageHints(page.storage!!, page.faceMap).none { it.label == StorageCopy.openSaves })
    }

    @Test fun capacityAccountsForVolumeAndPreviewsOnlyThisTabsChecks() {
        val page = model.storage!!.check(setOf("game", "only")).copy(capacity = mapOf(
            StorageVolume.Internal to StorageCapacity(942_000_000_000, 857_000_000_000),
            StorageVolume.SdCard to StorageCapacity(128_000_000_000, 120_000_000_000),
        ))
        val (internal, card) = storageSegments(page)
        assertEquals("857 GB free → 878 GB", internal.label)
        assertEquals("SD card · 120 GB free of 128 GB", card.label)
        assertEquals(StorageSegment(StorageSegmentKind.Games, 21_300_000_000, 21_300_000_000), internal.segments.first())
        assertEquals(942_000_000_000, internal.segments.sumOf { it.bytes })
        assertEquals(0L, storageSegments(page.selectTab(StorageTab.Saves)).first().previewBytes)
        assertEquals("857 GB free → 871 GB", storageSegments(page.check(emptySet()), holding = true).first().label)
    }

    @Test fun gamesLegendKeepsItsApproximationUntilTheRescanFinishes() {
        val page = model.storage!!.copy(
            capacity = mapOf(StorageVolume.Internal to StorageCapacity(40_000_000_000, 10_000_000_000)),
            loading = setOf(StorageTab.Games),
        )
        fun gamesSegment(current: StoragePage) =
            storageSegments(current).single().segments.single { it.kind == StorageSegmentKind.Games }
        val partial = page.measure(StorageTab.Games, listOf(game), complete = false)
        assertTrue(gamesSegment(partial).measuring)
        assertEquals(game.sizeBytes + only.sizeBytes, gamesSegment(partial).bytes)
        assertFalse(gamesSegment(partial.measure(StorageTab.Games, listOf(game))).measuring)
    }

    @Test fun copyUsesLastPlayedUnlessThereIsAnException() {
        val today = LocalDate.of(2026, 11, 28)
        val played = Instant.parse("2026-03-01T01:00:00Z").toEpochMilli()
        assertEquals(listOf("Played in March"), game.copy(lastPlayedMillis = played).subline(today, ZoneOffset.UTC))
        assertEquals(listOf("Only copy"), only.copy(lastPlayedMillis = played).subline(today, ZoneOffset.UTC))
        assertEquals("—", app.copy(sizeKnown = false).sizeLabel)
        assertTrue(StorageCapacity(1_000_000_000_000, 9_999_999_999).attention)
        assertFalse(StorageCapacity(1_000_000_000_000, 10_000_000_000).attention)
    }

    @Test fun settingsKeepsItsStorageRowAndMovesToTheUnoccupiedScreen() {
        val root = PickerModel(count = 0, rowsPerPage = 1).openSettings(HostScreen.Top, SettingsCategory.Screens)
        val row = settingsRows(SettingsCategory.Screens, root).indexOf(Row.Storage)
        val settings = root.settings!!.copy(onRows = true, row = row)
        val opened = press(root.copy(settings = settings), Meaning.Activate).first.onShownScreens { it == HostScreen.Bottom }
        assertEquals(HostScreen.Bottom, opened.storage!!.screen)
        assertEquals(settings, opened.storage!!.settings)
        assertEquals(settings, press(opened, Meaning.Back).first.settings)
    }

    private fun press(model: PickerModel, meaning: Meaning) = reduce(model, meaning)
    private fun item(id: String, kind: StorageKind, bytes: Long, status: StorageStatus?, cost: StorageCost) =
        StorageItem(id, kind, id, bytes, StorageVolume.Internal, StorageArt.Game(id), status = status, cost = cost)
}
