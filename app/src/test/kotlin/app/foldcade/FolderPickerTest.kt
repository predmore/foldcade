package app.foldcade

import app.foldcade.language.HostScreen
import app.foldcade.language.saveFolderDialog
import app.foldcade.plugins.aps3e.Aps3ePlayer
import app.foldcade.plugins.dolphin.DolphinPlayer
import org.junit.Assert.assertEquals
import org.junit.Test

class FolderPickerTest {
    @Test fun rejectedProviderPicksNameTheOwnFolderInBothPickerFlows() {
        val cases = listOf(
            Aps3ePlayer() to "Choose aPS3e’s own folder.",
            DolphinPlayer() to "Choose Dolphin’s own folder.",
            app.foldcade.plugins.xendroid.XendroidPlayer() to "Choose Xendroid+’s own folder.",
            app.foldcade.plugins.fractal.FractalPlayer() to "Choose Fractal’s own folder.",
        )
        for ((player, expected) in cases) {
            val reason = rejectedSaveFolderCopy(player)
            assertEquals(expected, reason)
            assertEquals(expected, rejectedSaveFolderCopy(player, inSetup = true))
            assertEquals(expected, saveFolderDialog(HostScreen.Top, wrong = reason, playerName = player.displayName).body)
        }
    }

    @Test fun aGuidedBesidePickKeepsItsIncidentAcrossRecreation() {
        val state = FolderPickerState(FolderPurpose.Settings, settingsPlayerId = "melonds", besideFixId = "WrongFolder:melonds:romm:7")
        assertEquals(state, decodeFolderPickerState(state.encode()))
        assertEquals(null, decodeFolderPickerState("Settings\n\nmelonds").besideFixId)
    }
    @Test fun aLivePickerGuideSurvivesRecreationAndOldStateDoesNotCreateOne() {
        val guide = app.foldcade.language.FolderGuide(app.foldcade.language.HostScreen.Top, "melonds", opensThere = false)
        val state = FolderPickerState(FolderPurpose.Settings, settingsPlayerId = "melonds", guide = guide)
        assertEquals(state, decodeFolderPickerState(state.encode()))
        assertEquals(null, decodeFolderPickerState("Settings\n\nmelonds").guide)
        assertEquals(null, decodeFolderPickerState("Library\n\n\ninvalid\n\ntrue").guide)
    }
    @Test fun aPendingLibraryTreeCanPrefillTheExistingPickerWithoutChangingItsPurpose() {
        val tree = "content://documents/tree/primary%3AROMs"
        assertEquals(tree, libraryFolderStart(tree))
        for (foreign in listOf("file:///private/file", "https://example.com", "not a URI")) assertEquals(null, libraryFolderStart(foreign))
        val state = decodeFolderPickerState(FolderPickerState(FolderPurpose.Library).encode())
        assertEquals(FolderPickResult.UseAsLibrary, folderPickResult(state, choseFolder = true))
        assertEquals(FolderPickResult.Ignore, folderPickResult(state, choseFolder = false))
    }

    @Test fun pickAgainKeepsTheSourceItReplacesAcrossRecreation() {
        val tree = "content://com.android.externalstorage.documents/tree/primary%3Aroms"
        val state = FolderPickerState(FolderPurpose.Library, replacing = tree)
        assertEquals(state, decodeFolderPickerState(state.encode()))
        // State saved before Pick again replaced anything reads as a plain pick.
        assertEquals(null, decodeFolderPickerState("Library\n\n\n\n\n").replacing)
    }

    @Test
    fun aRecreatedPickerKeepsTheReasonItWasOpened() {
        val save = FolderPickerState(FolderPurpose.LaunchOffer, pendingLaunch = 4)
        val cores = FolderPickerState(FolderPurpose.RetroArchCores, pendingLaunch = 2)
        val eden = FolderPickerState(FolderPurpose.EdenFolder, pendingLaunch = 6)
        val edenSave = FolderPickerState(FolderPurpose.EdenSaveOffer, pendingLaunch = 6)
        assertEquals(edenSave, decodeFolderPickerState(edenSave.encode()))
        assertEquals(FolderPickResult.UseEdenFolder, folderPickResult(edenSave, choseFolder = true))
        assertEquals(FolderPickResult.SkipSaveAndLaunch, folderPickResult(edenSave, choseFolder = false))
        val settings = FolderPickerState(FolderPurpose.Settings, settingsPlayerId = "azahar")
        assertEquals(save, decodeFolderPickerState(save.encode()))
        assertEquals(cores, decodeFolderPickerState(cores.encode()))
        assertEquals(eden, decodeFolderPickerState(eden.encode()))
        assertEquals(settings, decodeFolderPickerState(settings.encode()))
        assertEquals(FolderPickerState(), decodeFolderPickerState(null))
        assertEquals(FolderPickerState(), decodeFolderPickerState("not-a-purpose\n\n"))
    }

    @Test fun firmwarePickSurvivesRecreationWithoutRebindingSavesOrBecomingALibrary() {
        val state = FolderPickerState(FolderPurpose.Firmware, settingsPlayerId = "melonds")
        assertEquals(state, decodeFolderPickerState(state.encode()))
        assertEquals(FolderPickResult.UseFirmwareFolder, folderPickResult(state, true))
        assertEquals(FolderPickResult.Ignore, folderPickResult(state, false))
    }

    @Test
    fun aLostPurposeWouldScanTheChosenFolderAsALibrary() {
        val fresh = FolderPickerState()
        assertEquals(FolderPickResult.UseAsLibrary, folderPickResult(fresh, choseFolder = true))
        val save = FolderPickerState(FolderPurpose.LaunchOffer, pendingLaunch = 4)
        assertEquals(FolderPickResult.RememberSaveAndLaunch, folderPickResult(save, choseFolder = true))
        assertEquals(FolderPickResult.SkipSaveAndLaunch, folderPickResult(save, choseFolder = false))
        val cores = FolderPickerState(FolderPurpose.RetroArchCores)
        assertEquals(FolderPickResult.ImportCores, folderPickResult(cores, choseFolder = true))
        assertEquals(FolderPickResult.SettleCores, folderPickResult(cores, choseFolder = false))
        val eden = FolderPickerState(FolderPurpose.EdenFolder)
        assertEquals(FolderPickResult.UseEdenFolder, folderPickResult(eden, choseFolder = true))
        assertEquals(FolderPickResult.SettleEden, folderPickResult(eden, choseFolder = false))
        val edenSave = FolderPickerState(FolderPurpose.EdenSaveOffer, pendingLaunch = 6)
        assertEquals(edenSave, decodeFolderPickerState(edenSave.encode()))
        assertEquals(FolderPickResult.UseEdenFolder, folderPickResult(edenSave, choseFolder = true))
        assertEquals(FolderPickResult.SkipSaveAndLaunch, folderPickResult(edenSave, choseFolder = false))
        val settings = FolderPickerState(FolderPurpose.Settings, settingsPlayerId = "azahar")
        assertEquals(FolderPickResult.RememberSaveForPlayer, folderPickResult(settings, choseFolder = true))
        assertEquals(FolderPickResult.ClearSettingsPlayer, folderPickResult(settings, choseFolder = false))
        assertEquals(FolderPickResult.Ignore, folderPickResult(fresh, choseFolder = false))
    }
}
