package app.foldcade.language

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
                StorageFact("add-to", "Includes update v2, DLC"), StorageFact("clock", "Never played")),
            storageFacts(local, "Never played"),
        )
        // An app's place is Android's to say; Foldcade's own files have no last play.
        assertEquals(listOf(StorageFact("android-games", "Android"), StorageFact("clock", "Played today")), storageFacts(app, "Played today"))
        assertEquals(listOf(StorageFact("folder", "Internal")), storageFacts(cache, "Never played"))
    }

    @Test fun anAppNeverLaunchedSaysOnlyWhatItIs() {
        val today = java.time.LocalDate.of(2026, 11, 28)
        val zone = java.time.ZoneOffset.UTC
        val plain = item("Files", StorageKind.App, null, StorageCost.AppInfo).copy(art = StorageArt.App("files"))
        assertEquals(emptyList<String>(), plain.subline(today, zone))
        assertEquals(listOf("Used today"), plain.copy(lastPlayedMillis = today.atStartOfDay(zone).toInstant().toEpochMilli()).subline(today, zone))
        assertEquals(listOf("Android", "Never played"), app.subline(today, zone))
    }

    @Test fun theFocusStaysOnTheLargestRowUntilThePlayerActs() {
        val small = game.copy(id = "small", sizeBytes = 10)
        val big = only.copy(sizeBytes = 20)
        val opened = StoragePage().measure(StorageTab.Games, listOf(small), complete = false)
        assertEquals("small", opened.focus)
        // A bigger item arrives above it: the focus moves with the top row.
        val grown = opened.measure(StorageTab.Games, listOf(small, big))
        assertEquals("only", grown.focus)
        // Once the player moves, the focus follows its item through a re-sort instead.
        val model = PickerModel(count = 0, rowsPerPage = 1).openStorage().let { it.copy(storage = it.storage!!.measure(StorageTab.Games, listOf(small, big))) }
        val moved = reduce(model, Meaning.MoveDown).first.storage!!
        assertEquals("small", moved.focus)
        assertEquals("small", moved.measure(StorageTab.Games, listOf(small.copy(sizeBytes = 30), big)).focus)
        // Checking acts on the row too; a new tab starts pinned again.
        val checked = reduce(model, Meaning.Activate).first.storage!!
        assertFalse(checked.pinned)
        assertTrue(moved.selectTab(StorageTab.Saves).pinned)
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
        assertEquals(StorageSegmentKind.entries.toSet() - StorageSegmentKind.Free, storageUnknownKinds(opened))
        // A tab that has reported only part of its rows is still unknown.
        assertTrue(StorageSegmentKind.Games in storageUnknownKinds(opened.measure(StorageTab.Games, listOf(game), complete = false)))
        val measured = opened.measure(StorageTab.Games, emptyList()).measure(StorageTab.Apps, listOf(app))
        assertEquals(setOf(StorageSegmentKind.Saves, StorageSegmentKind.Foldcade, StorageSegmentKind.Other), storageUnknownKinds(measured))
        val all = StorageTab.entries.fold(measured) { page, tab -> page.measure(tab, page.measured[tab].orEmpty()) }
        assertEquals(emptySet<StorageSegmentKind>(), storageUnknownKinds(all))
        assertTrue(StorageSegmentKind.Apps in storageUnknownKinds(measured.copy(usageAccessMissing = true)))
        assertTrue(StorageSegmentKind.Other in storageUnknownKinds(measured.copy(usageAccessMissing = true)))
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
        assertFalse(strip.nearlyEmpty)
        assertTrue(strip.copy(capacity = StorageCapacity(1_000_000, 999_900)).nearlyEmpty)
        assertEquals(60L, strip.usedBytes)
        assertEquals("60 B used", StorageLookCopy.used(strip))
        assertTrue(StorageTab.entries.all { StorageLookCopy.tabSymbol(it).isNotEmpty() })
        assertFalse(StorageKind.entries.any { StorageLookCopy.markSymbol(it).isEmpty() })
    }

    private fun item(id: String, kind: StorageKind, status: StorageStatus?, cost: StorageCost) =
        StorageItem(id, kind, id, 1_000, StorageVolume.Internal, StorageArt.Game(id), status = status, cost = cost)
}
