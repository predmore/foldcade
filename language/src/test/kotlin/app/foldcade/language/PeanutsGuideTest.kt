package app.foldcade.language

import org.junit.Assert.*
import org.junit.Test

class PeanutsGuideTest {
    @Test fun onlyExplicitPlayCanSkipTheSharedFolder() {
        val dialog = peanutsSavesDialog(HostScreen.Top, beforeLaunch = true)
        assertEquals(listOf(DialogButton.OpenPeanuts, DialogButton.ChooseSaveFolder, DialogButton.PlayWithoutPeanutsSync), dialog.buttons)
        assertTrue(dialog.holdsLaunch)
        assertEquals(BACK_CLOSES, dialog.safeIndex)
        val back = peanutsSavesDialog(HostScreen.Top, beforeLaunch = true, returning = true)
        assertEquals(DialogButton.ChooseSaveFolder, back.buttons[back.index])
        assertEquals(BACK_CLOSES, back.safeIndex)
        assertTrue("Saves folder" in back.body && "Add folder › Saves" in back.body)
        val wrong = peanutsSavesDialog(HostScreen.Top, beforeLaunch = true, wrong = true)
        assertTrue("single game" in wrong.body)
        assertEquals(DialogButton.ChooseSaveFolder, wrong.buttons[wrong.index])
        val recover = peanutsRecoveryDialog(HostScreen.Bottom)
        assertEquals(DialogButton.OpenPeanuts, recover.buttons[recover.index])
        assertEquals(DialogButton.NotNow, recover.buttons[recover.safeIndex])
        assertTrue("Settings › Library" in dialog.body && "Saves folder" in dialog.body && "Add folder › Saves" in dialog.body)
        assertTrue("Eden" in dialog.body && "RomM" in dialog.body)
        assertTrue("first" in peanutsSaveNote(false, linked = true))
        assertTrue("on this device" in peanutsSaveNote(false, onServer = false))
    }

    @Test fun preparedFolderNeedsFreshConfirmationAndSettingsCannotLaunch() {
        val path = "/storage/emulated/10/Peanuts Saves"
        for (launch in listOf(true, false)) {
            val dialog = peanutsSavesDialog(HostScreen.Bottom, launch, returning = true, preparedPath = path)
            assertEquals(DialogButton.ChooseSaveFolder, dialog.buttons[dialog.index])
            assertTrue(DialogButton.OpenPeanuts in dialog.buttons)
            assertEquals(DialogButton.UsePeanutsSaves, dialog.buttons[dialog.index + 1])
            assertTrue(path in dialog.body)
            assertEquals(launch, dialog.holdsLaunch)
            assertEquals(launch, DialogButton.PlayWithoutPeanutsSync in dialog.buttons)
            assertTrue(DialogButton.ChooseSaveFolder in dialog.buttons)
            val model = PickerModel(count = 1, rowsPerPage = 1, dialog = dialog)
            assertEquals(model, reduce(model, Meaning.Activate, repeatCount = 1).first)
            assertEquals(Effect.DialogChoice(DialogButton.Dismiss, DialogKind.PeanutsSaves), reduce(model, Meaning.Back).second)
            for (other in listOf(
                peanutsSavesDialog(HostScreen.Top, launch, preparedPath = path),
                peanutsSavesDialog(HostScreen.Top, launch, returning = true),
                peanutsSavesDialog(HostScreen.Top, launch, returning = true, preparedPath = path, linked = "Existing"),
                peanutsSavesDialog(HostScreen.Top, launch, returning = true, preparedPath = path, wrong = true),
            )) assertFalse(DialogButton.UsePeanutsSaves in other.buttons)
        }
    }

    @Test fun bothSettingsPagesLeadToTheSameGamesAndSavesSetup() {
        val port = RecompSetting("peanuts-native", "Peanuts Native", "peanuts.app", "switch", "Saves", rom = "Game folder")
        val setting = PlayerSaveSetting(port.playerId, port.title, chosen = false, installed = true, packages = listOf(port.packageName))
        val model = PickerModel(count = 1, rowsPerPage = 1, playerSaves = listOf(setting), recomps = listOf(port))
        val emulator = SettingsInner.Emulator(setting.playerId)
        val recomp = SettingsInner.Recomp(port.packageName)
        val games = Row.RecompSetup(port.packageName)
        val saves = Row.PlayerSave(port.playerId)
        assertEquals(listOf(saves, games), settingsInnerRows(emulator, model))
        assertEquals("Shared saves", rowText(saves, model).label)
        for ((category, page) in listOf(SettingsCategory.Players to emulator, SettingsCategory.Recomps to recomp)) {
            val opened = model.openSettings(HostScreen.Top, category)
            fun activate(row: Row): Effect? {
                val index = settingsInnerRows(page, opened).indexOf(row)
                assertTrue(index >= 0)
                return reduce(opened.copy(settings = opened.settings!!.copy(inner = page, onRows = true, row = index)), Meaning.Activate).second
            }
            assertEquals(Effect.ShowPeanutsGames, activate(games))
            assertEquals(Effect.ChoosePlayerSave(port.playerId), activate(if (page == emulator) saves else Row.RecompSaves(port.packageName)))
        }
        assertEquals(1, setupSteps(emulatorShelf(model).single(), model).size)
        assertTrue("Existing" in peanutsSavesDialog(HostScreen.Top, false, linked = "Existing").body)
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

    @Test fun rommUsesOneGamesFolderPerServerAndKeepsOtherFoldersIntact() {
        val root = "Internal storage/Android/media/app.foldcade/romm/servers/12345678/roms"
        val step = peanutsFolderStep("$root/35/f35")
        assertTrue(root in step && "f35" !in step)
        assertEquals(step, peanutsFolderStep("$root/41/f263"))
        assertEquals(step, peanutsFolderStep("$root/35"))
        assertEquals(step, peanutsFolderStep("$root/35/f35-36"))
        assertTrue("SD card/Switch/35/f35" in peanutsFolderStep("SD card/Switch/35/f35"))
        assertTrue("$root/35/f35/deeper" in peanutsFolderStep("$root/35/f35/deeper"))
        assertTrue(root in peanutsGamesDialog(HostScreen.Top, root, "Y").body)
        assertTrue("download a game" in peanutsGamesDialog(HostScreen.Top, null, "Y").body)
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
