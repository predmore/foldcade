package app.foldcade.language

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchStatusTest {
    private val land = LaunchStatus("romm:7", "Super Mario 3D Land")

    @Test fun eachStepSaysWhatTheLaunchWaitsOnInPlainWords() {
        assertEquals("Starting · Getting game ready", launchLine(land))
        assertEquals("Starting · Saving your last game", launchLine(land.copy(step = LaunchStep.FinishingLastSave)))
        // The pill names the game first, so it drops the lead.
        assertEquals("Checking saves", launchLine(land.copy(step = LaunchStep.CheckingSaves), led = false))
        assertEquals("Starting · Checking saves", launchLine(land.copy(step = LaunchStep.CheckingSaves)))
        assertEquals("Starting · RomM is slow to answer", launchLine(land.copy(step = LaunchStep.CheckingSaves, slowSaves = true)))
        assertEquals("Opening Azahar", launchLine(land.copy(step = LaunchStep.Opening, playerName = "Azahar")))
        assertEquals("Opening", launchLine(land.copy(step = LaunchStep.Opening, playerName = " ")))
    }

    @Test fun aSkippedSaveCheckSaysTheSavesSyncLaterUntilThePlayerOpens() {
        val skipped = land.copy(step = LaunchStep.CheckingSaves, skipped = true)
        assertEquals("Starting · Saves will sync later", launchLine(skipped))
        assertEquals("Opening Azahar · Saves will sync later",
            launchLine(skipped.copy(step = LaunchStep.Opening, playerName = "Azahar")))
    }

    @Test fun aDownloadOnTheTileSaysItsOwnWordsAndPercent() {
        assertEquals("Starting · Downloading 42%", launchLine(land, TileActivity.Downloading(0.42f)))
        val large = TileActivity.Downloading(0.25f, totalBytes = 2_400_000_000)
        assertEquals("Downloading 25% · 600 MB of 2.4 GB", launchLine(land, large))
        assertEquals("Downloading 25%", launchLine(land, large, led = false))
        assertEquals("Checking download", launchLine(land, TileActivity.Checking))
        // A sync mark or a pause is not a transfer: the launch's own words stay.
        assertEquals("Starting · Checking saves", launchLine(land.copy(step = LaunchStep.CheckingSaves), TileActivity.Syncing))
    }

    @Test fun playNowIsOfferedOnlyWhileASlowSaveCheckIsTheWait() {
        assertFalse(land.offersPlayNow)
        assertFalse(land.copy(step = LaunchStep.CheckingSaves).offersPlayNow)
        assertTrue(land.copy(step = LaunchStep.CheckingSaves, slowSaves = true).offersPlayNow)
        assertFalse(land.copy(step = LaunchStep.CheckingSaves, slowSaves = true, skipped = true).offersPlayNow)
        // The last game's read-back can't be skipped: its save is still being handed over.
        assertFalse(land.copy(step = LaunchStep.FinishingLastSave, slowSaves = true).offersPlayNow)
    }

    @Test fun thePickerNamesCancelAndPlayNowOnlyWhenItWorks() {
        val faces = FaceMap.standard()
        assertEquals(listOf(HintKey(PromptKey.DpadUpDown, "Browse"), HintKey(PromptKey.FaceB, "Cancel")),
            launchHints(land, faces, browse = true))
        assertEquals(HintKey(PromptKey.FaceB, "Back to download"),
            launchHints(land, faces, browse = true, returnToDownload = true).last())
        assertEquals(listOf(HintKey(PromptKey.FaceB, "Cancel")), launchHints(land.copy(step = LaunchStep.CheckingSaves), faces))
        assertEquals(listOf(HintKey(PromptKey.FaceA, "Play now"), HintKey(PromptKey.FaceB, "Cancel")),
            launchHints(land.copy(step = LaunchStep.CheckingSaves, slowSaves = true), faces))
        assertEquals(emptyList<HintKey>(), launchHints(land.copy(step = LaunchStep.Opening), faces))
    }

    @Test fun aStallRetiresTheEstimateAndALateSlowdownChangesIt() {
        var timing = DownloadTiming(0, 0)
        fun estimate(now: Long) = TileActivity.Downloading(0.5f, totalBytes = 8_000_000_000, timing = timing)
            .downloadEstimate(now)
        for (i in 1L..100L) timing = timing.next(i * 30_000_000, i * 1000)
        assertTrue(estimate(100_000)!!.startsWith("30 MB/s"))
        for (i in 1L..20L) timing = timing.next(timing.bytes + 2_000_000, timing.at + 1000)
        assertTrue(timing.rate in 2_000_000.0..2_500_000.0)
        assertEquals("Waiting for data", estimate(125_000))
        timing = timing.next(timing.bytes + 500_000, 126_000)
        assertEquals(null, estimate(126_000))
    }

    @Test fun timeLeftUsesTheNextUnitInsteadOfSixty() {
        val sample = DownloadTiming(0, 0).next(4_000_000, 4_000)
        fun estimate(seconds: Long) = TileActivity.Downloading(0.5f,
            totalBytes = sample.bytes + seconds * 1_000_000, timing = sample).downloadEstimate()
        assertEquals("1 MB/s · About 1 min left", estimate(57))
        assertEquals("1 MB/s · About 1 hr left", estimate(3590))
        assertEquals("1 MB/s · About 1.5 hr left", estimate(5400))
    }

    @Test fun anOpeningPlayerTakesNoKeys() {
        val opening = land.copy(step = LaunchStep.Opening, playerName = "Azahar")
        assertTrue(opening.handedOver)
        assertEquals(emptyList<HintKey>(), launchHints(opening, FaceMap.standard()))
        // Every step before it can still be cancelled.
        LaunchStep.entries.filter { it != LaunchStep.Opening }.forEach { assertFalse(land.copy(step = it).handedOver) }
    }

    @Test fun aRommSaveAlreadyInPlaceIsSaidPlainly() {
        val applied = land.copy(step = LaunchStep.CheckingSaves, skipped = true, romSaveApplied = true)
        assertEquals("Starting · RomM’s save was already in place", launchLine(applied))
        assertFalse(applied.copy(skipped = false, slowSaves = true).offersPlayNow)
        assertFalse(launchLine(applied).contains("device"))
    }
}
