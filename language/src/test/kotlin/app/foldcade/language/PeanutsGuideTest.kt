package app.foldcade.language

import org.junit.Assert.*
import org.junit.Test

class PeanutsGuideTest {
    @Test fun settingsUseTheSameSaveStatusAndTheStandardRecompInstaller() {
        val port = RecompSetting("peanuts-native", "Peanuts Native", "peanuts.app", "switch", "Saves", rom = "Game folder")
        val waiting = "Waiting for Peanuts to use Peanuts Saves."
        val setting = PlayerSaveSetting(port.playerId, port.title, chosen = true, installed = true,
            packages = listOf(port.packageName), saveSyncSteps = waiting)
        val model = PickerModel(count = 1, rowsPerPage = 1, playerSaves = listOf(setting), recomps = listOf(port))
        val saves = Row.PlayerSave(port.playerId)
        val release = Row.RecompRelease(port.packageName)
        assertEquals(listOf(release), recompPageRows(port.packageName, model.copy(playerSaves = emptyList())))
        assertEquals(Effect.CheckPluginRelease(port.packageName), activateRecompRelease(port.packageName, model, HostScreen.Top).second)
        for (page in listOf(SettingsInner.Emulator(port.playerId), SettingsInner.Recomp(port.packageName))) {
            val rows = settingsInnerRows(page, model)
            assertTrue(saves in rows)
            assertFalse(Row.RecompSetup(port.packageName) in rows)
            assertFalse(Row.RecompSaves(port.packageName) in rows)
        }
        assertEquals("Shared saves", rowText(saves, model).label)
        assertEquals(Copy.notSyncing, rowText(saves, model).value)
        assertEquals(waiting, settingsRowCaption(saves, model))
        val step = setupSteps(emulatorShelf(model).single(), model).single() as SetupStep.InApp
        assertFalse(step.done)
        assertEquals(waiting, step.steps)
    }

    @Test fun guidanceNamesOnlyAvailablePickerEntriesAndTheSupportedVersions() {
        val guide = peanutsHomeGuide("Game", "4.0.0, 4.0.1", true, "unused", "Firmware 23.0.1.zip", false)
        for (label in listOf("find Game under Build needed", "4.0.0 or 4.0.1", "Play", "A starts", PEANUTS_FILES,
            "prod.keys", "Firmware 23.0.1.zip", PEANUTS_GAMES)) assertTrue(label, label in guide)
        assertFalse("unused" in guide)
        assertTrue("game version 4.0.0 or 4.0.1" in guide)
        assertFalse("Settings › Library › Add folder › Games" in guide)
        assertTrue(guide.indexOf(PEANUTS_FILES) < guide.indexOf(PEANUTS_GAMES))
        assertTrue(guide.indexOf(PEANUTS_GAMES) < guide.indexOf("find Game under Build needed"))
        val local = peanutsHomeGuide("Game", "1.0", false, "SD card/Games", null, true)
        assertTrue("SD card/Games" in local)
        assertTrue("couldn’t get" in local)
        assertFalse(PEANUTS_FILES in local || PEANUTS_GAMES in local)
        val setUp = peanutsHomeGuide("Game", "1.0", true, null, "Firmware 23.0.1.zip", true, setUp = true)
        assertTrue(setUp.startsWith("In Peanuts, find Game under Build needed"))
        assertTrue("isn’t listed, open Settings › Library › Add folder › Games and choose $PEANUTS_GAMES" in setUp)
        assertFalse(PEANUTS_FILES in setUp || "couldn’t get" in setUp)
        val manual = peanutsHomeGuide("Game", "1.0", false, null, null, false)
        assertTrue("SD card" in manual)
        assertFalse("RomM" in manual)
    }

    @Test fun stagingUsesTheTileAndRecoveryStillAsksBeforeOpeningPeanuts() {
        val status = LaunchStatus("romm:35", "Game", step = LaunchStep.PeanutsSetup)
        assertEquals("Getting keys and firmware from RomM · 42%", launchLine(status, TileActivity.Downloading(.42f)))
        assertEquals("Checking files for Peanuts", launchLine(status, TileActivity.Checking))
        val dialog = peanutsRecoveryDialog(HostScreen.Top)
        assertEquals(PEANUTS_SAVE_RECOVERY, dialog.body)
        assertEquals(listOf(DialogButton.OpenPeanuts, DialogButton.NotNow), dialog.buttons)
        assertEquals(DialogButton.NotNow, dialog.buttons[dialog.safeIndex])
    }
}
