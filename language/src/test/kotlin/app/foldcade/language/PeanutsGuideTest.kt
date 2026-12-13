package app.foldcade.language

import org.junit.Assert.*
import org.junit.Test

class PeanutsGuideTest {
    @Test fun onlyExplicitPlayCanSkipTheSharedFolder() {
        val dialog = saveFolderDialog(HostScreen.Top, syncs = true, playerName = "Peanuts Native", peanuts = true)
        assertEquals(listOf(DialogButton.OpenPeanuts, DialogButton.ChooseSaveFolder, DialogButton.PlayWithoutPeanutsSync), dialog.buttons)
        assertEquals(BACK_CLOSES, dialog.safeIndex)
        val back = saveFolderDialog(HostScreen.Top, peanuts = true, returning = true)
        assertEquals(DialogButton.ChooseSaveFolder, back.buttons[back.index])
        assertEquals(BACK_CLOSES, back.safeIndex)
        assertTrue("Peanuts Saves" in back.body && "create an empty folder" in back.body)
        val wrong = saveFolderDialog(HostScreen.Top, peanuts = true, wrong = PEANUTS_WRONG_FOLDER)
        assertEquals("Choose Peanuts Saves", wrong.title)
        assertEquals(DialogButton.ChooseSaveFolder, wrong.buttons[wrong.index])
        val recover = peanutsRecoveryDialog(HostScreen.Bottom)
        assertEquals(DialogButton.OpenPeanuts, recover.buttons[recover.index])
        assertEquals(DialogButton.NotNow, recover.buttons[recover.safeIndex])
        assertTrue(PEANUTS_SAVE_STEPS in dialog.body)
        assertTrue("Eden" in dialog.body && "RomM" in dialog.body)
        assertTrue("first" in peanutsSaveNote(false, linked = true))
        assertTrue("on this device" in peanutsSaveNote(false, onServer = false))
    }

    @Test fun guideNamesSupportedVersionsAndKeepsDownloadsSeparateFromUpdates() {
        val folder = "Internal storage/Android/media/app.foldcade/roms/247"
        val first = dialogBodyParts(peanutsBuildGuide("Mario Kart 8 Deluxe", "4.0.0, 4.0.1", folder,
            firstSetup = true, downloaded = true, opened = false, optionsButton = "X"))
        assertEquals("Mario Kart 8 Deluxe · Needs game version 4.0.0 or 4.0.1", first.intro)
        assertTrue(first.steps.first().contains("prod.keys"))
        assertTrue(first.steps.any { folder in it })
        assertTrue(first.steps.any { "separate folder" in it })
        assertTrue(first.steps.last().contains(dialogButtonLabel(DialogButton.AlreadyBuilt)))
        assertTrue(first.steps.last().contains("press X"))
        assertTrue(first.steps.last().contains(PEANUTS_RETURN))
        assertTrue("RomM" in peanutsSaveNote(changePlayer = true))
    }

    @Test fun aPrivateFileGetsAnActionableFallbackAndNoInventedPath() {
        val returning = dialogBodyParts(peanutsBuildGuide("Hades", "1.0.38233", null,
            firstSetup = false, downloaded = false, opened = true, optionsButton = "Y"))
        assertTrue(returning.steps.first().contains("Open Peanuts"))
        assertTrue(returning.steps.any { "SD card" in it })
        assertTrue(returning.steps.none { "prod.keys" in it || "null" in it })
        assertTrue(returning.steps.any { "Build" in it })
    }

    @Test fun deepPathsKeepTheVolumeAndTheFolderToSelect() {
        val guide = dialogBodyParts(peanutsBuildGuide("Hades", "1.0.38233",
            "SD card/ROMs/" + "Folder/".repeat(45) + "Switch", firstSetup = true,
            downloaded = false, opened = false, optionsButton = "Y"))
        val step = guide.steps.single { "game folder" in it }
        assertTrue("SD card/ROMs/" in step && "/…/" in step && "/Switch" in step)
        assertTrue(step.length < 160)
    }

    @Test fun rommGuideNamesThePickerAndKeepsManualSetupAvailable() {
        val guide = dialogBodyParts(peanutsBuildGuide("Hades", "1.0.38233", "SD card/Switch", firstSetup = true,
            downloaded = false, opened = false, optionsButton = "X", romm = true))
        assertTrue(guide.steps.first().contains(dialogButtonLabel(DialogButton.PeanutsFromRomm)))
        assertTrue(guide.steps.first().contains(dialogButtonLabel(DialogButton.OpenPeanuts)))
        val files = dialogBodyParts(peanutsImportGuide("Firmware 23.0.1.zip"))
        assertTrue(files.steps[0].contains(PEANUTS_FILES) && files.steps[0].contains("prod.keys"))
        assertTrue(files.steps[1].contains(PEANUTS_FILES) && files.steps[1].contains("Firmware 23.0.1.zip"))
    }

    @Test fun rommFolderSearchAndSetupProgressSkipTheServerHashAndDefaultPlayer() {
        val step = peanutsFolderStep("Internal storage/Android/media/app.foldcade/romm/servers/12345678/roms/35/f35")
        assertTrue("search" in step && "35 › f35" in step && "Internal storage" in step)
        assertFalse("12345678" in step)
        val status = LaunchStatus("romm:35", "Game", step = LaunchStep.PeanutsSetup)
        assertEquals("Getting keys and firmware from RomM · 42%", launchLine(status, TileActivity.Downloading(.42f)))
        assertEquals("Checking files for Peanuts", launchLine(status, TileActivity.Checking))
    }

    @Test fun holdingConfirmCannotSkipTheGuideOrSelectTheOtherPlayer() {
        val dialog = recompSetupDialog(PEANUTS_BUILD, "Choose Build.",
            listOf(DialogButton.OpenPeanuts, DialogButton.AlreadyBuilt), HostScreen.Bottom, "guide").copy(index = 1)
        val model = PickerModel(count = 1, rowsPerPage = 1, dialog = dialog)
        val (held, effect) = reduce(model, Meaning.Activate, repeatCount = 1)
        assertEquals(dialog, held.dialog)
        assertNull(effect)
        assertEquals(DialogButton.NotNow, (reduce(model, Meaning.Back).second as Effect.DialogChoice).button)
        assertEquals(DialogButton.AlreadyBuilt, (reduce(model, Meaning.Activate).second as Effect.DialogChoice).button)
    }
}
