package app.foldcade.language

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageLookTest {
    private val game = item("game", StorageKind.RommGame, StorageStatus.OnRomm, StorageCost.RommGame)
    private val only = item("only", StorageKind.LocalGame, StorageStatus.OnlyCopy, StorageCost.OnlyCopy)
    private val unsynced = item("unsynced", StorageKind.Saves, StorageStatus.NotOnRommYet, StorageCost.Saves)
    private val playing = item("playing", StorageKind.RommGame, StorageStatus.Playing, StorageCost.RommGame)
    private val app = item("app", StorageKind.AndroidGame, null, StorageCost.AppInfo).copy(art = StorageArt.App("app.example"))
    private val cache = item("cache", StorageKind.Art, null, StorageCost.Browsing).copy(name = "Art cache", art = StorageArt.Mark(StorageKind.Art))

    @Test fun onlyTheOnlyCopyAndUnsyncedSavesAskForAttention() {
        assertEquals(setOf(StorageStatus.OnlyCopy, StorageStatus.NotOnRommYet, StorageStatus.SaveNeedsAttention),
            StorageStatus.entries.filter { it.attention }.toSet())
        assertNull(game.exception)
        assertEquals(StorageStatus.Playing, playing.exception)
    }

    @Test fun theCostLineLeadsWithWhatHappensToTheItem() {
        assertEquals(StorageMark.Returns, game.mark)
        assertEquals(StorageMark.Returns, cache.mark)
        assertEquals(StorageMark.Gone, only.mark)
        assertEquals(StorageMark.Locked, unsynced.mark)
        assertEquals(StorageMark.Locked, playing.mark)
        assertEquals(StorageMark.AppInfo, app.mark)
    }

    @Test fun rowsWearACheckALockOrNothing() {
        assertEquals(StorageRowMark.Check, game.rowMark)
        assertEquals(StorageRowMark.Check, only.rowMark)
        assertEquals(StorageRowMark.Lock, playing.rowMark)
        assertEquals(StorageRowMark.None, app.rowMark)
    }

    @Test fun factsSayWhatWhereWhatItIncludesAndWhenPlayed() {
        val local = only.copy(system = "DS", folder = "Roms/DS", includes = listOf("update v2", "DLC"),
            bytesByVolume = mapOf(StorageVolume.SdCard to 1L))
        assertEquals(
            listOf(StorageFact("console", "DS"), StorageFact("folder", "SD card · Roms/DS"),
                StorageFact("clock", "Never played"), StorageFact("add-to", "Includes update v2, DLC")),
            storageFacts(local, "Never played"),
        )
        // An app's place is Android's to say; Foldcade's own files have no last play.
        assertEquals(listOf(StorageFact("android-games", "Android"), StorageFact("clock", "Played today")), storageFacts(app, "Played today"))
        // With nothing on an SD card, "Internal" on every card says nothing: only a folder of its own shows.
        assertEquals(emptyList<StorageFact>(), storageFacts(cache, "Never played"))
        assertEquals(listOf(StorageFact("folder", "Internal")), storageFacts(cache, "Never played", sdInUse = true))
        val moved = cache.copy(folder = "moved-nds")
        assertEquals(listOf(StorageFact("folder", "moved-nds")), storageFacts(moved, "Never played"))
        assertEquals(listOf(StorageFact("folder", "Internal · moved-nds")), storageFacts(moved, "Never played", sdInUse = true))
        // An app's card doesn't say "App": every row on Apps is one.
        val plain = app.copy(kind = StorageKind.App, system = null)
        assertTrue(storageFacts(plain, null).none { it.text == StorageKind.App.label })
    }

    @Test fun anAppNeverLaunchedSaysOnlyWhatItIs() {
        val today = java.time.LocalDate.of(2026, 11, 28)
        val zone = java.time.ZoneOffset.UTC
        val plain = item("Files", StorageKind.App, null, StorageCost.AppInfo).copy(art = StorageArt.App("files"))
        assertEquals(emptyList<String>(), plain.subline(today, zone))
        assertEquals(listOf("Used today"), plain.copy(lastPlayedMillis = today.atStartOfDay(zone).toInstant().toEpochMilli()).subline(today, zone))
        assertEquals(listOf("Android", "Never played"), app.subline(today, zone))
    }

    @Test fun appsAreClampedLastSoFoldcadesOwnFilesStillPreview() {
        val own = item("partials", StorageKind.Unfinished, null, StorageCost.Retries).copy(sizeBytes = 2_000, bytesByVolume = mapOf(StorageVolume.Internal to 2_000L))
        val apps = item("foldcade", StorageKind.App, null, StorageCost.AppInfo).copy(sizeBytes = 9_000, bytesByVolume = mapOf(StorageVolume.Internal to 9_000L), art = StorageArt.App("app.foldcade"))
        val page = StoragePage(tab = StorageTab.Foldcade, capacity = mapOf(StorageVolume.Internal to StorageCapacity(20_000, 10_000)))
            .measure(StorageTab.Apps, listOf(apps)).measure(StorageTab.Foldcade, listOf(own)).let { it.check(setOf("partials")) }
        val strip = storageSegments(page).single()
        assertEquals(StorageSegment(StorageSegmentKind.Foldcade, 2_000, 2_000), strip.segments.single { it.kind == StorageSegmentKind.Foldcade })
        assertEquals(8_000L, strip.segments.single { it.kind == StorageSegmentKind.Apps }.bytes)
        assertEquals("10 KB free → 12 KB", strip.label)
    }

    @Test fun aSmallPreviewOnALargeDiskSaysWhatItAdds() {
        assertEquals("→ 878 GB", StorageLookCopy.freeAfter(857_000_000_000, 21_300_000_000))
        assertEquals("+ 252 MB", StorageLookCopy.freeAfter(920_000_000_000, 252_000_000))
    }

    @Test fun aKindNotMeasuredYetIsUnknownRatherThanEmpty() {
        val opened = StoragePage()
        assertEquals(StorageSegmentKind.entries.filter { it.tab != null }.toSet(), storageUnknownKinds(opened))
        val unknownGame = opened.measure(StorageTab.Games, listOf(game.copy(sizeKnown = false)), complete = false)
        assertTrue(StorageSegmentKind.Games in storageUnknownKinds(unknownGame))
        val measured = opened.measure(StorageTab.Games, emptyList()).measure(StorageTab.Apps, listOf(app))
        assertEquals(setOf(StorageSegmentKind.Saves, StorageSegmentKind.Foldcade), storageUnknownKinds(measured))
        val all = StorageTab.entries.fold(measured) { page, tab -> page.measure(tab, page.measured[tab].orEmpty()) }
        assertEquals(emptySet<StorageSegmentKind>(), storageUnknownKinds(all))
        assertEquals(setOf(StorageSegmentKind.Apps), storageUnknownKinds(all.copy(usageAccessMissing = true)))
    }

    @Test fun firstMeasurementsGiveEveryTabAnEstimatedLegendSize() {
        val opened = StoragePage(capacity = mapOf(StorageVolume.Internal to StorageCapacity(20_000, 4_000)))
        val partial = opened.measure(StorageTab.Games, listOf(game.copy(measuring = true), only.copy(sizeKnown = false)), complete = false)
            .measure(StorageTab.Apps, listOf(app.copy(kind = StorageKind.App)), complete = false)
            .measure(StorageTab.Foldcade, listOf(cache), complete = false)
        val legend = storageLegend(storageSegments(partial).single(), storageUnknownKinds(partial)).associateBy { it.kind }
        for (kind in listOf(StorageSegmentKind.Games, StorageSegmentKind.Apps, StorageSegmentKind.Foldcade)) {
            assertFalse(kind in storageUnknownKinds(partial))
            val segment = legend.getValue(kind)
            assertEquals(1_000L, segment.bytes)
            assertEquals("≈ 1 KB", StorageLookCopy.segmentSize(segment, unknown = false))
        }
        val complete = partial.measure(StorageTab.Games, listOf(game, only))
        val games = storageSegments(complete).single().segments.single { it.kind == StorageSegmentKind.Games }
        assertFalse(games.measuring)
        assertEquals("2 KB", StorageLookCopy.segmentSize(games, unknown = false))
    }

    @Test fun revokedUsageAccessLeavesTheUncountedBytesInUsedSpace() {
        val measured = StoragePage(capacity = mapOf(StorageVolume.Internal to StorageCapacity(20_000, 4_000)))
            .measure(StorageTab.Games, listOf(game, app))
            .measure(StorageTab.Apps, listOf(app.copy(kind = StorageKind.App)))
        val denied = measured.copy(usageAccessMissing = true)
        val strip = storageSegments(denied).single()
        val segments = strip.segments.associateBy { it.kind }
        assertEquals(1_000L, segments.getValue(StorageSegmentKind.Games).bytes)
        assertEquals(0L, segments.getValue(StorageSegmentKind.Apps).bytes)
        assertEquals("—", StorageLookCopy.segmentSize(segments.getValue(StorageSegmentKind.Apps), unknown = true))
        assertEquals(15_000L, segments.getValue(StorageSegmentKind.Other).bytes)
        assertFalse(StorageSegmentKind.Other in storageUnknownKinds(denied))
        assertEquals("16 KB used", StorageLookCopy.used(strip))
        assertEquals(strip.usedBytes, strip.segments.filter { it.kind != StorageSegmentKind.Free }.sumOf { it.bytes })
    }

    @Test fun playedDatesAreRelativeWithinTheMonth() {
        val today = java.time.LocalDate.of(2026, 11, 28)
        val zone = java.time.ZoneOffset.UTC
        fun on(day: java.time.LocalDate) = StorageCopy.lastPlayed(day.atStartOfDay(zone).toInstant().toEpochMilli(), today, zone)
        assertEquals("Played today", on(today))
        assertEquals("Played yesterday", on(today.minusDays(1)))
        assertEquals("Played 3 days ago", on(today.minusDays(3)))
        assertEquals("Played in October", on(java.time.LocalDate.of(2026, 10, 30)))
        assertEquals("Played in March 2025", on(java.time.LocalDate.of(2025, 3, 2)))
        assertEquals("Never played", StorageCopy.lastPlayed(null, today, zone))
    }

    @Test fun appsWithoutUsageAccessHideTheirList() {
        val apps = StoragePage(tab = StorageTab.Apps, usageAccessMissing = true)
        assertTrue(apps.appsHidden)
        assertFalse(apps.copy(usageAccessMissing = false).appsHidden)
        assertFalse(apps.copy(tab = StorageTab.Games).appsHidden)
    }

    @Test fun aRescanKeepsTheLastCompleteTotalUntilItIsDone() {
        val saves = listOf(item("a", StorageKind.Saves, StorageStatus.OnRomm, StorageCost.Saves), item("b", StorageKind.Saves, StorageStatus.OnRomm, StorageCost.Saves))
        val page = StoragePage(capacity = mapOf(StorageVolume.Internal to StorageCapacity(1_000_000, 900_000)))
            .measure(StorageTab.Saves, saves)
        val total = { p: StoragePage -> storageSegments(p).single().segments.single { it.kind == StorageSegmentKind.Saves }.bytes }
        assertEquals(2_000L, total(page))
        // A refresh reports one row so far: the strip keeps the last complete total, and the kind isn't unknown.
        val partial = page.measure(StorageTab.Saves, saves.take(1), complete = false)
        assertEquals(2_000L, total(partial))
        assertFalse(StorageSegmentKind.Saves in storageUnknownKinds(partial.copy(loading = setOf(StorageTab.Saves))))
        assertEquals(1_000L, total(partial.measure(StorageTab.Saves, saves.take(1))))
        // The row it hasn't reached yet stays listed, still measuring, until the rescan is done.
        assertEquals(setOf("a", "b"), partial.measured.getValue(StorageTab.Saves).mapTo(HashSet()) { it.id })
        assertEquals(listOf("a"), partial.measure(StorageTab.Saves, saves.take(1)).measured.getValue(StorageTab.Saves).map { it.id })
    }

    @Test fun aCheckDoesNotSurviveARowBecomingTheOnlyCopy() {
        val page = StoragePage().measure(StorageTab.Games, listOf(game)).check(setOf("game"))
        val now = page.measure(StorageTab.Games, listOf(game.copy(status = StorageStatus.OnlyCopy, cost = StorageCost.OnlyCopy)), complete = false)
        assertTrue(now.checked.isEmpty())
        // A row that was already the only copy, checked one at a time, keeps its check.
        val kept = StoragePage().measure(StorageTab.Games, listOf(only)).check(setOf("only")).measure(StorageTab.Games, listOf(only))
        assertEquals(setOf("only"), kept.checked)
    }

    @Test fun onlyDeletableChecksAreHeldAndCounted() {
        val failed = game.copy(status = StorageStatus.UnknownFiles)
        val page = StoragePage().measure(StorageTab.Games, listOf(failed, only)).check(setOf("game"))
        // A check a failed delete left locked stays, but nothing is offered for deletion.
        assertEquals(setOf("game"), page.checked)
        assertTrue(storageDeleteIds(page).isEmpty())
        assertTrue(storageBasket(page).items.isEmpty())
        assertTrue(storageHints(page, PickerModel(count = 0, rowsPerPage = 1).faceMap).none { it.label.startsWith(StorageCopy.hold(0, 0)) })
        val mixed = page.check(setOf("game", "only"))
        assertEquals(setOf("only"), storageDeleteIds(mixed))
        assertEquals(listOf("only"), storageBasket(mixed).items.map { it.id })
    }

    @Test fun aSaveConflictOverStorageTakesTheKeysAndStopsTheHold() {
        val conflict = SaveConflictPrompt("1:auto", "romm", "Game", SaveConflictSide("Here", 1, 1), SaveConflictSide("There", 2, 1))
        val base = PickerModel(count = 0, rowsPerPage = 1).openStorage().let { it.copy(storage = it.storage!!.measure(StorageTab.Games, listOf(game))) }
        val covered = base.copy(saveConflict = conflict)
        assertTrue(storageCovered(covered))
        assertFalse(storageCovered(base))
        val (after, effect) = reduce(covered, Meaning.Activate)
        // The conflict answered: Storage's check didn't happen under it.
        assertTrue(effect is Effect.ResolveSaveConflict)
        assertTrue(after.storage!!.checked.isEmpty())
    }

    @Test fun appInfoKeepsThePageThePlayerActedOn() {
        val apps = PickerModel(count = 0, rowsPerPage = 1).openStorage(StorageTab.Apps).let { it.copy(storage = it.storage!!.measure(StorageTab.Apps, listOf(app))) }
        val (after, effect) = reduce(apps, Meaning.Activate)
        assertEquals(Effect.StorageAppInfo("app.example"), effect)
        assertEquals(app.id, after.storage!!.focus)
    }

    @Test fun aRescanThatDropsTheFocusedRowForAMomentGivesFocusBack() {
        val a = item("a", StorageKind.Saves, StorageStatus.InUse, StorageCost.Saves)
        val b = item("b", StorageKind.Saves, StorageStatus.OnRomm, StorageCost.Saves)
        val page = StoragePage(tab = StorageTab.Saves).measure(StorageTab.Saves, listOf(a, b)).copy(focus = "a", focusMoved = true)
        // A rescan that hasn't reached it yet keeps it where it was, focused, and still measuring.
        val partial = page.measure(StorageTab.Saves, listOf(b), complete = false)
        assertEquals("a", partial.focus)
        assertEquals(listOf("a", "b"), partial.rows.map { it.id }.sorted())
        assertTrue(partial.rows.single { it.id == "a" }.measuring)
        val gone = page.measure(StorageTab.Saves, listOf(b))
        assertEquals("b", gone.focus)
        // It comes back unlocked: focus returns to it.
        assertEquals("a", gone.measure(StorageTab.Saves, listOf(a.copy(status = StorageStatus.OnRomm), b)).focus)
        // A real delete moves on for good.
        val deleted = page.copy(deleting = true).measure(StorageTab.Saves, listOf(b))
        assertNull(deleted.returnTo)
        assertEquals("b", deleted.copy(deleting = false).measure(StorageTab.Saves, listOf(a, b)).focus)
    }

    @Test fun aPartialDeleteKeepsItsToastShortAndItsWayBackWhole() {
        val name = "The Legend of Zelda: Oracle of Seasons (USA, Europe) (Rev 1)"
        val message = StorageCopy.freed(2_600_000) + " · " + StorageCopy.failed(1, StorageCopy.itemFailed(name, StorageCopy.localRemovalLeftovers))
        val note = storageFailureNote(message)!!
        // The toast says what happened in one line; the name and where its leftovers are get their own room.
        assertEquals("Freed 2.6 MB · Couldn’t delete 1", note.summary)
        assertEquals(name, note.name)
        assertEquals(StorageCopy.localRemovalLeftovers, note.reason)
        // Both notes point at the rows that handle what's left, not at a file manager.
        for (reason in listOf(StorageCopy.localRemovalLeftovers, StorageCopy.localRemovalRollbackFailed)) {
            assertTrue(reason, reason.contains("Foldcade\u00A0tab"))
            assertFalse(reason, reason.contains(".foldcade-remove-"))
        }
        assertTrue(StorageCopy.localRemovalLeftovers.contains(StorageKind.Leftovers.label))
        assertEquals(StorageMessageKind.Failed, storageMessageKind(message))
        // A failure without a row's name keeps its whole reason; freed space and lock reasons are no failure.
        assertEquals(StorageFailureNote("Couldn’t delete 2", null, "The files could not be removed."),
            storageFailureNote(StorageCopy.failed(2, "The files could not be removed.")))
        assertNull(storageFailureNote(StorageCopy.freed(1_000)))
        assertNull(storageFailureNote("Azahar is still open. Close it, then come back."))
    }

    @Test fun aOnALockedRowNudgesItsLockEachTime() {
        val open = item("a", StorageKind.Saves, StorageStatus.InUse, StorageCost.Saves).copy(lockCopy = StorageCopy.emulatorOpen("GBC.emu"))
        val base = PickerModel(count = 0, rowsPerPage = 1).openStorage(StorageTab.Saves).let { it.copy(storage = it.storage!!.measure(StorageTab.Saves, listOf(open))) }
        val once = reduce(base, Meaning.Activate).first
        val twice = reduce(once, Meaning.Activate).first
        // The same reason both times, but the lock shakes for each press.
        assertEquals(once.storage!!.message, twice.storage!!.message)
        assertEquals(1, once.storage!!.lockNudge)
        assertEquals(2, twice.storage!!.lockNudge)
    }

    @Test fun aLockReasonGoesWhenTheRowUnlocks() {
        val open = item("a", StorageKind.Saves, StorageStatus.InUse, StorageCost.Saves).copy(lockCopy = StorageCopy.emulatorOpen("GBC.emu"))
        val page = StoragePage(tab = StorageTab.Saves).measure(StorageTab.Saves, listOf(open)).copy(focus = "a", message = open.lockedReason)
        assertEquals(open.lockedReason, page.measure(StorageTab.Saves, listOf(open)).message)
        val closed = open.copy(status = StorageStatus.OnRomm, lockCopy = null)
        assertNull(page.measure(StorageTab.Saves, listOf(closed)).message)
        // Other messages, as what a delete freed, stay.
        assertEquals("Freed 1 GB", page.copy(message = "Freed 1 GB").measure(StorageTab.Saves, listOf(closed)).message)
    }

    @Test fun messagesKnowWhatTheySay() {
        assertEquals(StorageMessageKind.Freed, storageMessageKind(StorageCopy.freed(1_300_000_000)))
        assertEquals(StorageMessageKind.Failed, storageMessageKind(StorageCopy.failed(1, "Fantasy Life is playing")))
        assertEquals(StorageMessageKind.Failed, storageMessageKind(StorageCopy.freed(2_600_000) + " · " + StorageCopy.failed(1, StorageCopy.localRemovalLeftovers)))
        assertEquals(StorageMessageKind.Reason, storageMessageKind("Azahar is still open. Close it, then come back."))
        assertEquals(StorageMessageKind.Freed, storageMessageKind(StorageCopy.restored("Crash Bandicoot", 2)))
        assertEquals(StorageMessageKind.Failed, storageMessageKind(StorageCopy.restoreFailed("Crash Bandicoot", StorageCopy.nameTaken)))
    }

    @Test fun aRestoreSaysOnlyWhatItRenamed() {
        assertEquals("Restored Fx448 Charlie · 3 files", StorageCopy.restored("Fx448 Charlie", 3))
        assertEquals("Restored Fx448 Charlie · 1 file", StorageCopy.restored("Fx448 Charlie", 1))
        assertEquals("2 of 3 files restored.", StorageCopy.partlyRestored(2, 3))
        assertEquals("Removing this game stopped partway. Restore brings back the files still here.", StorageCopy.hiddenGame)
        assertEquals("What’s left is in Removal leftovers on the Foldcade\u00A0tab.", StorageCopy.localRemovalLeftovers)
        assertEquals("Couldn’t delete 1 file: x", StorageCopy.failedFiles(1, "x"))
        assertEquals(StorageMessageKind.Failed, storageMessageKind("Freed 8.4 MB · " + StorageCopy.failedFiles(2, "x")))
        // An older removal could delete some of a hidden game's files, so nothing promises the game is whole.
        assertFalse(StorageCopy.hiddenGame.contains("Nothing was deleted"))
    }

    @Test fun aFailedRestoreNamesTheGameAndWhyOnItsOwnLine() {
        val note = storageFailureNote(StorageCopy.restoreFailed("Crash Bandicoot", StorageCopy.nameTaken))!!
        assertEquals(StorageFailureNote("Couldn’t restore", "Crash Bandicoot", StorageCopy.nameTaken), note)
        assertNull(storageFailureNote(StorageCopy.restored("Crash Bandicoot", 2)))
    }

    @Test fun leftoversDeleteOneAtATimeAndAHiddenGameOnlyRestores() {
        val leftovers = StorageItem("leftovers", StorageKind.Leftovers, StorageKind.Leftovers.label, 1_000, StorageVolume.Internal,
            StorageArt.Mark(StorageKind.Leftovers), cost = StorageCost.Leftovers)
        val hidden = StorageItem("leftovers:1", StorageKind.HiddenGame, "Crash Bandicoot", 2_000, StorageVolume.Internal,
            StorageArt.Mark(StorageKind.HiddenGame), folder = "psx", cost = StorageCost.Restore)
        val art = item("art", StorageKind.Art, null, StorageCost.Browsing).copy(art = StorageArt.Mark(StorageKind.Art))
        // Leftovers are deleted with a hold, as Foldcade's other files, but Y leaves them out: they don't come back.
        assertTrue(leftovers.deletable)
        assertFalse(leftovers.checkAll)
        assertTrue(art.checkAll)
        assertEquals(StorageMark.Info, leftovers.mark)
        assertEquals(StorageRowMark.Check, leftovers.rowMark)
        // A hidden game is never deletable or checkable; it has no check circle, and its line says what Restore does.
        assertFalse(hidden.deletable)
        assertFalse(hidden.checkAll)
        assertTrue(hidden.restorable)
        assertEquals(StorageRowMark.None, hidden.rowMark)
        assertEquals(StorageMark.Info, hidden.mark)
        assertEquals(StorageCopy.hiddenGame, hidden.costLine)
        assertEquals(listOf(StorageKind.HiddenGame.label), hidden.subline())
        // The row already says "Hidden files"; the top card doesn't repeat it.
        assertEquals(listOf(StorageFact("folder", "psx")), storageFacts(hidden, null))
        val locked = hidden.copy(status = StorageStatus.ReadOnly)
        assertFalse(locked.restorable)
        assertEquals(StorageRowMark.Lock, locked.rowMark)

        val faces = FaceMap.standard()
        val base = PickerModel(count = 0, rowsPerPage = 1).openStorage(StorageTab.Foldcade)
        val model = base.copy(storage = base.storage!!.measure(StorageTab.Foldcade, listOf(hidden, leftovers, art)).copy(focus = hidden.id))
        val page = model.storage!!
        assertEquals(listOf(StorageCopy.restore, StorageCopy.checkAll, StorageCopy.back), storageHints(page, faces).map { it.label })
        assertTrue(storageDeleteIds(page).isEmpty())
        // Y checks the art cache only.
        assertEquals(setOf(art.id), reduce(model, Meaning.Options).first.storage!!.checked)
        // A restores at once, and the page waits for it like a delete.
        val (restoring, effect) = reduce(model, Meaning.Activate)
        assertEquals(Effect.RestoreStorage(hidden.id), effect)
        assertTrue(restoring.storage!!.deleting)
        assertNull(reduce(restoring, Meaning.Activate).second)
        // A locked hidden game says why instead.
        val readOnly = base.copy(storage = base.storage!!.measure(StorageTab.Foldcade, listOf(locked)).copy(focus = locked.id))
        val (said, none) = reduce(readOnly, Meaning.Activate)
        assertNull(none)
        assertEquals(StorageCopy.readOnly, said.storage!!.message)
        assertFalse(said.storage!!.deleting)
    }

    @Test fun theStripColoursEachCountedKindAndKeepsTheRestNeutral() {
        val tints = StorageSegmentKind.entries.mapNotNull(::storageSegmentTint)
        assertEquals(4, tints.toSet().size)
        assertNull(storageSegmentTint(StorageSegmentKind.Other))
        assertNull(storageSegmentTint(StorageSegmentKind.Free))
        val strip = StorageStrip(StorageVolume.Internal, StorageCapacity(100, 40), listOf(
            StorageSegment(StorageSegmentKind.Games, 50), StorageSegment(StorageSegmentKind.Saves, 0),
            StorageSegment(StorageSegmentKind.Other, 10), StorageSegment(StorageSegmentKind.Free, 40),
        ))
        // Free space is said in words, not as a legend entry.
        // A kind with nothing in it steps out unless it is still unknown; with one screen, so does one under 1% of what is used.
        assertEquals(listOf(StorageSegmentKind.Games, StorageSegmentKind.Other), storageLegend(strip).map { it.kind })
        assertEquals(listOf(StorageSegmentKind.Games, StorageSegmentKind.Saves, StorageSegmentKind.Other), storageLegend(strip, setOf(StorageSegmentKind.Saves)).map { it.kind })
        assertEquals(listOf(StorageSegmentKind.Games), storageLegend(strip, minShare = 0.2f).map { it.kind })
        // Saves keep their entry however small a share they are: they're what a player looks for.
        val tinySaves = strip.copy(segments = strip.segments.map { if (it.kind == StorageSegmentKind.Saves) it.copy(bytes = 1) else it })
        assertEquals(listOf(StorageSegmentKind.Games, StorageSegmentKind.Saves), storageLegend(tinySaves, minShare = 0.2f).map { it.kind })
        // A small kind the player checked keeps its name: the bar lifts its slice, which must read as something.
        val checkedOther = strip.copy(segments = strip.segments.map { if (it.kind == StorageSegmentKind.Other) it.copy(checkedBytes = 5) else it })
        assertEquals(listOf(StorageSegmentKind.Games, StorageSegmentKind.Other), storageLegend(checkedOther, minShare = 0.2f).map { it.kind })
        // A legend kept to one line keeps the strict cut: anything more would fall off its end unseen.
        assertEquals(listOf(StorageSegmentKind.Games), storageLegend(checkedOther, minShare = 0.2f, keepNamed = false).map { it.kind })
        assertEquals(listOf(StorageSegmentKind.Games), storageLegend(tinySaves, minShare = 0.2f, keepNamed = false).map { it.kind })
        assertFalse(strip.nearlyEmpty)
        assertTrue(strip.copy(capacity = StorageCapacity(1_000_000, 999_900)).nearlyEmpty)
        assertEquals(60L, strip.usedBytes)
        assertEquals("60 B used", StorageLookCopy.used(strip))
        assertTrue(StorageTab.entries.all { StorageLookCopy.tabSymbol(it).isNotEmpty() })
        assertFalse(StorageKind.entries.any { StorageLookCopy.markSymbol(it).isEmpty() })
    }

    @Test fun aDownloadNotYetInTheCatalogNeverClaimsItWasNeverPlayed() {
        val today = java.time.LocalDate.of(2026, 11, 28)
        val zone = java.time.ZoneOffset.UTC
        // Found on disk before the catalog named it: still measuring, no system, no play date known.
        val found = StorageItem("romm:1", StorageKind.RommGame, "Castlevania (USA)", 1_000, StorageVolume.Internal,
            StorageArt.Mark(StorageKind.RommGame), measuring = true, sizeKnown = false)
        assertFalse(found.playedKnown)
        assertEquals(emptyList<String>(), found.subline(today, zone))
        // Once the catalog gives it a system, no date really means never played, measuring or not.
        val named = found.copy(system = "PlayStation")
        assertEquals(listOf("PlayStation", "Never played"), named.subline(today, zone))
        assertEquals(listOf("PlayStation", "Never played"), found.copy(measuring = false, system = "PlayStation").subline(today, zone))
        assertTrue(found.copy(measuring = false).playedKnown)
        // Saves is the tab whose wait is long, so it says what it waits on.
        assertNotEquals(StorageCopy.measuring, StorageLookCopy.measuring(StorageTab.Saves))
        assertEquals(StorageCopy.measuring, StorageLookCopy.measuring(StorageTab.Games))
    }

    private fun item(id: String, kind: StorageKind, status: StorageStatus?, cost: StorageCost) =
        StorageItem(id, kind, id, 1_000, StorageVolume.Internal, StorageArt.Game(id), status = status, cost = cost)
}
