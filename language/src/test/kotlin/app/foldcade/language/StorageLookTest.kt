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
        assertEquals(setOf(StorageStatus.OnlyCopy, StorageStatus.NotOnRommYet), StorageStatus.entries.filter { it.attention }.toSet())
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
        assertEquals(listOf("App"), storageSubline(plain, today, zone))
        assertEquals(listOf("Android", "Never played"), storageSubline(app, today, zone))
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

    @Test fun theStripColoursEachCountedKindAndKeepsTheRestNeutral() {
        val tints = StorageSegmentKind.entries.mapNotNull(::storageSegmentTint)
        assertEquals(4, tints.toSet().size)
        assertNull(storageSegmentTint(StorageSegmentKind.Other))
        assertNull(storageSegmentTint(StorageSegmentKind.Free))
        val strip = StorageStrip(StorageVolume.Internal, StorageCapacity(100, 40), listOf(
            StorageSegment(StorageSegmentKind.Games, 50), StorageSegment(StorageSegmentKind.Saves, 0),
            StorageSegment(StorageSegmentKind.Other, 10), StorageSegment(StorageSegmentKind.Free, 40),
        ))
        assertEquals(listOf(StorageSegmentKind.Games, StorageSegmentKind.Other), storageLegend(strip).map { it.kind })
        assertTrue(StorageTab.entries.all { StorageLookCopy.tabSymbol(it).isNotEmpty() })
        assertFalse(StorageKind.entries.any { StorageLookCopy.markSymbol(it).isEmpty() })
    }

    private fun item(id: String, kind: StorageKind, status: StorageStatus?, cost: StorageCost) =
        StorageItem(id, kind, id, 1_000, StorageVolume.Internal, StorageArt.Game(id), status = status, cost = cost)
}
