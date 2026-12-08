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
        assertEquals("Starting · Checking", launchLine(land, TileActivity.Checking))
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
        assertEquals(listOf(HintKey(PromptKey.FaceB, "Cancel")), launchHints(land.copy(step = LaunchStep.CheckingSaves), faces))
        assertEquals(listOf(HintKey(PromptKey.FaceA, "Play now"), HintKey(PromptKey.FaceB, "Cancel")),
            launchHints(land.copy(step = LaunchStep.CheckingSaves, slowSaves = true), faces))
        assertEquals(emptyList<HintKey>(), launchHints(land.copy(step = LaunchStep.Opening), faces))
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
