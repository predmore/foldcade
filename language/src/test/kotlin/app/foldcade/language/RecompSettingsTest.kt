package app.foldcade.language

import org.junit.Assert.*
import org.junit.Test

class RecompSettingsTest {
    private val dark = RecompSetting("perfect-dark", "Perfect Dark", "com.perfectdark.port", "n64",
        saves = "Clearing the app’s data or uninstalling it can erase your saves.",
        saveWarning = "Saves for this game won’t sync with RomM.",
        signerWarning = "Perfect Dark 2.0.0 uses a different signing key from 1.0. Back up your saves before switching versions.",
        saveRecovery = "The developer recommends copying eeprom.bin to a safe folder.")
    private val zelda = RecompSetting("zelda64-recompiled", "Zelda64 Recompiled", "io.github.zelda64recomp", "n64",
        saves = "Clearing the app’s data or uninstalling it can erase your saves.")
    private val page = SettingsInner.Recomp(dark.packageName)
    private val release = Row.RecompRelease(dark.packageName)

    private fun model(vararg states: Pair<String, PluginCatalogSetting>) =
        PickerModel(count = 4, rowsPerPage = 1, recomps = listOf(zelda, dark), pluginCatalogs = states.toMap())

    private val verified = PluginCatalogSetting(PluginCatalogStatus.Current, installed = true, latest = "2.0.0",
        installedVersion = "2.0.0", installedSignerMatches = true)

    @Test fun recompsIsACategoryOnlyWhileTheCatalogHasPorts() {
        assertFalse(SettingsCategory.Recomps in settingsCategories(PickerModel(count = 4, rowsPerPage = 1)))
        val installedFirst = model(dark.packageName to verified)
        assertEquals(listOf(Row.SettingsTile(page), Row.SettingsTile(SettingsInner.Recomp(zelda.packageName))),
            settingsRows(SettingsCategory.Recomps, installedFirst))
        // Cards, as plugins are, not shelf tiles.
        assertFalse(Row.SettingsTile(page).settingsTile())
        assertEquals("Recomps", settingsTitle(SettingsCategory.Recomps))
    }

    @Test fun openingAPortChecksItsReleaseAndLeadsWithIt() {
        val (opened, effect) = reduce(model().onSetting(Row.SettingsTile(page)), Meaning.Activate)
        assertEquals(Effect.CheckPluginRelease(dark.packageName, onlyIfStale = true), effect)
        assertEquals(release, settingsFocus(opened))
        // Not installed: no update switch, but its saves are always explained.
        assertEquals(listOf(release, Row.RecompSaves(dark.packageName)), settingsInnerRows(page, opened))
    }

    @Test fun aVerifiedInstallIsUpToDateAndCanUpdateItself() {
        val m = model(dark.packageName to verified)
        assertEquals(listOf(release, Row.RecompSaves(dark.packageName), Row.RecompAutoUpdate(dark.packageName)), settingsInnerRows(page, m))
        assertEquals(RowText("Check for updates", "Up to date"), rowText(release, m))
        assertEquals(listOf(PageChip("Verified", verified = true)), settingsInnerChips(page, m))
        assertEquals(PluginListing("Perfect Dark", "2.0.0", "Up to date", healthy = true, verified = true), pluginListing(page, m))
        val (on, effect) = reduce(m.onSetting(Row.RecompAutoUpdate(dark.packageName)), Meaning.Activate)
        assertEquals(Effect.SetRecompAutoUpdate(dark.packageName, true), effect)
        assertEquals(RowControl.Toggle(true), rowControl(Row.RecompAutoUpdate(dark.packageName), on))
        assertEquals("2.0.0 · Updates automatically", pluginListing(page, on)?.line)
    }

    @Test fun aCopySignedWithAnotherKeyIsNeverUpdatedAndAsksForSavesFirst() {
        val other = verified.copy(status = PluginCatalogStatus.UpdateAvailable, installedVersion = "1.0", installedSignerMatches = false)
        val m = model(dark.packageName to other)
        assertEquals(RowText("Replace", "Can’t update"), rowText(release, m))
        assertFalse(Row.RecompAutoUpdate(dark.packageName) in settingsInnerRows(page, m))
        assertEquals(listOf(PageChip("Can’t update")), settingsInnerChips(page, m))
        assertTrue(pluginListing(page, m)!!.attention)
        assertEquals(RecompCopy.differentKeyCaption, settingsRowCaption(release, m))
        val (asked, effect) = reduce(m.onSetting(release), Meaning.Activate)
        assertNull(effect)
        val dialog = asked.dialog!!
        assertEquals(DialogKind.RecompKey, dialog.kind)
        assertEquals(listOf(DialogButton.AppInfo, DialogButton.NotNow), dialog.buttons)
        assertEquals(DialogButton.NotNow, dialog.buttons[dialog.index])
        // The save warning comes before the way to uninstall.
        assertTrue(dialog.body.indexOf("erase your saves") in 0 until dialog.body.indexOf("choose Uninstall"))
        assertTrue(dialog.body.indexOf("eeprom.bin") in 0 until dialog.body.indexOf("choose Uninstall"))
        assertNull(reduce(asked, Meaning.Activate).second)
        assertEquals(Effect.StorageAppInfo(dark.packageName), focusAndActivateDialog(asked, 0).second)
        val back = reduce(asked, Meaning.Back)
        assertNull(back.second)
        assertNull(back.first.dialog)
    }

    @Test fun replacementWithoutAnExportPathLeadsWithKeepingTheInstalledCopy() {
        val unreachable = zelda.copy(saveRecoveryUnavailable = true)
        val warning = recompKeyDialog(unreachable, HostScreen.Top)
        assertTrue(warning.body.contains("no verified way to export"))
        assertTrue(warning.body.contains("If you can’t keep a copy of your saves, choose Not now."))
        assertFalse(warning.body.contains("choose Uninstall"))
        assertEquals(DialogButton.NotNow, warning.buttons[warning.index])
    }

    @Test fun aNewReleaseWaitsOutItsHoldButAnInstalledOneNeverShowsIt() {
        val held = PluginCatalogSetting(PluginCatalogStatus.UpdateAvailable, installed = true, latest = "2.0.1",
            installedVersion = "2.0.0", installedSignerMatches = true, holdUntilMillis = 1_800_000_000_000)
        val m = model(dark.packageName to held)
        assertTrue(rowText(release, m).value!!.startsWith("Ready "))
        assertEquals(Effect.CheckPluginRelease(dark.packageName), reduce(m.onSetting(release), Meaning.Activate).second)
        assertTrue(settingsRowCaption(release, m)!!.contains("2.0.1 is ready on"))
        assertFalse(pluginListing(page, m)!!.fresh)
        val current = model(dark.packageName to verified.copy(holdUntilMillis = 1_800_000_000_000))
        assertEquals(RowText("Check for updates", "Up to date"), rowText(release, current))
    }

    @Test fun aBlockedDownloadIsToldApartFromTheVerifiedApp() {
        val blocked = verified.copy(status = PluginCatalogStatus.Failed, latest = "2.0.1", releaseSignerMatches = false)
        val m = model(dark.packageName to blocked)
        assertEquals(RowText("Check again", "Download blocked"), rowText(release, m))
        assertEquals(listOf(PageChip("Verified", verified = true)), settingsInnerChips(page, m))
        assertEquals(RecompCopy.downloadBlockedCaption("Perfect Dark"), settingsRowCaption(release, m))
        assertEquals(Effect.CheckPluginRelease(dark.packageName), reduce(m.onSetting(release), Meaning.Activate).second)
    }

    @Test fun aReleaseToTakeInstallsOnlyOnAPress() {
        val ready = PluginCatalogSetting(PluginCatalogStatus.Ready, latest = "2.0.0")
        val m = model(dark.packageName to ready)
        assertEquals(RowText("Install", "2.0.0"), rowText(release, m))
        assertEquals(Effect.InstallPlugin(dark.packageName), reduce(m.onSetting(release), Meaning.Activate).second)
        assertEquals(PluginListing("Perfect Dark", RecompCopy.notInstalled, null), pluginListing(page, m))
    }

    @Test fun savesSayWhereTheyLiveAndOpenThePortOnceInstalled() {
        val saves = Row.RecompSaves(dark.packageName)
        val dialog = reduce(model().onSetting(saves), Meaning.Activate).first.dialog!!
        assertEquals(listOf(DialogButton.Ok), dialog.buttons)
        assertTrue(dialog.body.startsWith(dark.saveWarning!!))
        val installed = reduce(model(dark.packageName to verified).onSetting(saves), Meaning.Activate).first.dialog!!
        assertEquals(listOf(DialogButton.Ok), installed.buttons)
        val exporter = dark.copy(openAppForSaves = true)
        assertEquals(listOf(DialogButton.OpenPlayer, DialogButton.Ok), recompSavesDialog(exporter, true, HostScreen.Top).buttons)
    }

    @Test fun androidsInstallAskNamesThePort() {
        val m = model(dark.packageName to PluginCatalogSetting(PluginCatalogStatus.Installing, asking = HostScreen.Top))
        assertEquals("Install Perfect Dark?", InstallAskCopy.title(m.installAsk()!!))
    }

    private val four = listOf(
        RecompSetting("a", "A", "port.a", "n64", saves = ""), RecompSetting("b", "B", "port.b", "n64", saves = ""),
        RecompSetting("c", "C", "port.c", "n64", saves = ""), RecompSetting("d", "D", "port.d", "n64", saves = ""),
    )

    /** Settings › Recomps entered, on the port at [row]. */
    private fun ports(row: Int = 0): PickerModel {
        val m = PickerModel(count = 4, rowsPerPage = 1, recomps = four)
        return m.copy(settings = SettingsPage(HostScreen.Top, settingsCategories(m).indexOf(SettingsCategory.Recomps), row, onRows = true))
    }

    @Test fun theGridStepsTwoToALineAndStopsAtItsEdges() {
        assertEquals(1, recompGridStep(8, 0, Meaning.MoveRight))
        assertEquals(1, recompGridStep(8, 1, Meaning.MoveRight))
        assertEquals(2, recompGridStep(8, 0, Meaning.MoveDown))
        assertEquals(0, recompGridStep(8, 0, Meaning.MoveLeft))
        assertEquals(0, recompGridStep(8, 0, Meaning.MoveUp))
        assertEquals(7, recompGridStep(8, 7, Meaning.MoveDown))
        // A short last line: down from over its gap lands on its last port.
        assertEquals(2, recompGridStep(3, 1, Meaning.MoveDown))
        assertNull(recompGridStep(8, 0, Meaning.Activate))
    }

    @Test fun splitThePortsAreAGridWithOneScreenTheyStayAList() {
        assertTrue(recompPageEntered(ports().settings!!, ports()))
        assertEquals(1, reduce(ports(), Meaning.MoveRight, split = true).first.settings!!.row)
        assertEquals(2, reduce(ports(), Meaning.MoveDown, split = true).first.settings!!.row)
        // Left at the grid's edge stays on the ports: the categories aren't beside them. B goes back to them.
        assertTrue(reduce(ports(), Meaning.MoveLeft, split = true).first.settings!!.onRows)
        assertFalse(reduce(ports(), Meaning.Back, split = true).first.settings!!.onRows)
        // One screen: the list Settings always had.
        assertEquals(1, reduce(ports(), Meaning.MoveDown).first.settings!!.row)
        assertFalse(reduce(ports(), Meaning.MoveLeft).first.settings!!.onRows)
        // A on a card opens its rows either way.
        assertEquals(SettingsInner.Recomp("port.c"), reduce(ports(2), Meaning.Activate, split = true).first.settings!!.inner)
    }

    @Test fun splitL1OpensItsIslandOverThePageAndClosingItReturnsThere() {
        val start = ports(3)
        val (open, _) = reduce(start, Meaning.LeftPanel, HostScreen.Bottom, split = true)
        assertEquals(Side.Left, open.panel!!.side)
        // Over the showcase, on the page's screen, whatever screen the key came from.
        assertEquals(HostScreen.Top, open.panel!!.screen)
        assertEquals(start.settings, open.settings)
        // The island takes the D-pad; the page keeps its place under it.
        val moved = reduce(open, Meaning.MoveDown, split = true).first
        assertEquals(1, moved.panel!!.index)
        assertEquals(start.settings, moved.settings)
        for (close in listOf(Meaning.Back, Meaning.LeftPanel)) {
            val back = reduce(open, close, split = true).first
            assertNull(back.panel)
            assertEquals(start.settings, back.settings)
        }
        // A row that goes elsewhere leaves Settings too, as it leaves the grid.
        val played = reduce(open.copy(panel = open.panel!!.copy(index = leftRows().indexOf(Row.PlayActivity))), Meaning.Activate, split = true).first
        assertNull(played.settings)
        assertNotNull(played.playActivity)
        // With one screen, L1 closes Settings, as it always has.
        assertNull(reduce(start, Meaning.LeftPanel).first.settings)
        // On the categories, Recomps is Settings as ever, split or not.
        val categories = start.copy(settings = start.settings!!.copy(onRows = false))
        assertNull(reduce(categories, Meaning.LeftPanel, split = true).first.settings)
    }
}
