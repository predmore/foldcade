package app.foldcade.language

import java.time.Duration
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

    @Test fun numberedSingleWordTitlesKeepTheirDigitsInTheirMonograms() {
        assertEquals("G1", recompMonogram("Game1Demo"))
        assertEquals("G2", recompMonogram("Game2Demo"))
        assertEquals("TD", recompMonogram("Two Doors (Android)"))
        assertEquals("SO", recompMonogram("Solo"))
        assertEquals("", recompMonogram(" "))
    }

    @Test fun recompsIsACategoryOnlyWhileTheCatalogHasPorts() {
        assertFalse(SettingsCategory.Recomps in settingsCategories(PickerModel(count = 4, rowsPerPage = 1)))
        val installedFirst = model(dark.packageName to verified)
        assertEquals(listOf(Row.SettingsTile(page), Row.SettingsTile(SettingsInner.Recomp(zelda.packageName))),
            settingsRows(SettingsCategory.Recomps, installedFirst))
        // Cards, as plugins are, not shelf tiles.
        assertFalse(Row.SettingsTile(page).settingsTile())
        assertEquals("Recomps", settingsTitle(SettingsCategory.Recomps))
    }

    @Test fun unavailableRecompOpensItsDetailsWithoutAnyActions() {
        val setting = zelda.copy(
            rom = "Pick a ROM.",
            unavailableReason = "This port is 32-bit. Your device only runs 64-bit apps.",
        )
        val m = model().copy(recomps = listOf(setting))
        val inner = SettingsInner.Recomp(setting.packageName)
        val (opened, effect) = reduce(m.onSetting(Row.SettingsTile(inner)), Meaning.Activate)
        val (shown, rows) = settingsShown(opened.settings!!, opened)
        assertEquals(inner, shown.inner)
        assertTrue(rows.isEmpty())
        assertTrue(settingsInnerDetail(inner, m)!!.startsWith("Unavailable"))
        assertNull(effect)
        assertEquals(Row.SettingsTile(inner), settingsFocus(reduce(opened, Meaning.Back).first))
    }

    @Test fun sourceFactDescribesTheCatalogRatherThanInstallProvenance() {
        val entry = dark.copy(repository = "example/project")
        val m = model().copy(recomps = listOf(entry))
        val source = PageFact("Source", "example/project releases", wrap = true)
        assertTrue(source in recompFacts(entry.packageName, m))
        val installed = m.copy(pluginCatalogs = mapOf(entry.packageName to verified))
        assertTrue(source in recompFacts(entry.packageName, installed))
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
        val deadline = System.currentTimeMillis() + Duration.ofDays(1).toMillis()
        val held = PluginCatalogSetting(PluginCatalogStatus.UpdateAvailable, installed = true, latest = "2.0.1",
            installedVersion = "2.0.0", installedSignerMatches = true, holdUntilMillis = deadline)
        val m = model(dark.packageName to held)
        val value = rowText(release, m).value!!
        assertTrue(value.startsWith("Update coming "))
        assertNotEquals("Ready now", value)
        assertEquals(Effect.CheckPluginRelease(dark.packageName), reduce(m.onSetting(release), Meaning.Activate).second)
        assertTrue(settingsRowCaption(release, m)!!.endsWith("Version 2.0.1 is next."))
        assertFalse(pluginListing(page, m)!!.fresh)
        val current = model(dark.packageName to verified.copy(holdUntilMillis = deadline))
        assertEquals(RowText("Check for updates", "Up to date"), rowText(release, current))
    }

    @Test fun aHeldReleaseKeepsItsCaptionWhileChecking() {
        val held = verified.copy(status = PluginCatalogStatus.UpdateAvailable, holdUntilMillis = 1L)
        val before = model(dark.packageName to held)
        val checking = held.copy(status = PluginCatalogStatus.Checking)
        val during = model(dark.packageName to checking)
        assertEquals(RowText("Check for updates", "Ready now"), rowText(release, before))
        assertEquals(RowText("Check for updates", "Checking…"), rowText(release, during))
        assertTrue(checking.showReleaseHold)
        assertEquals(settingsRowCaption(release, before), settingsRowCaption(release, during))
        assertEquals(Effect.CheckPluginRelease(dark.packageName), reduce(before.onSetting(release), Meaning.Activate).second)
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

    @Test fun recompsKeepsTheSettingsScreenAndRestoresFocusFromThePort() {
        for (screen in HostScreen.entries) {
            val start = model().openSettings(screen, SettingsCategory.Recomps)
            val entered = reduce(start, Meaning.Activate, screen.other()).first
            val selected = reduce(entered, Meaning.MoveDown, screen.other()).first
            val port = reduce(selected, Meaning.Activate, screen.other()).first
            assertEquals(screen, port.settings!!.screen)
            assertEquals(SettingsInner.Recomp(zelda.packageName), port.settings!!.inner)

            val back = reduce(port, Meaning.Back, screen.other()).first
            assertEquals(selected.settings, back.settings)
            assertEquals(start.settings, reduce(entered, Meaning.MoveLeft, screen.other()).first.settings)
            for (shoulder in listOf(Meaning.LeftPanel, Meaning.RightPanel)) {
                val closed = reduce(port, shoulder, screen.other()).first
                assertNull(closed.settings)
                assertNull(closed.panel)
                assertEquals(start.focus, closed.focus)
            }
        }
    }

    @Test fun warningsOpenOverSettingsEvenWhenInputComesFromTheCompanion() {
        val mismatched = verified.copy(installedSignerMatches = false)
        val m = model(dark.packageName to mismatched)
        for (screen in HostScreen.entries) {
            val start = m.onSetting(release).let { it.copy(settings = it.settings!!.copy(screen = screen)) }
            val warned = reduce(start, Meaning.Activate, screen.other()).first
            assertEquals(DialogKind.RecompKey, warned.dialog!!.kind)
            assertEquals(screen, warned.dialog!!.screen)
            assertEquals(start.settings, reduce(warned, Meaning.Back, screen.other()).first.settings)
        }
    }

    @Test fun anOlderClearedReleaseIsOfferedWithTheNewerOneAsANote() {
        val ready = System.currentTimeMillis() + Duration.ofHours(14).toMillis()
        val offer = PluginCatalogSetting(PluginCatalogStatus.Ready, latest = "0.5.5",
            newerVersion = "0.5.7", newerReadyMillis = ready)
        val m = model(dark.packageName to offer)
        assertEquals(RowText("Install", "0.5.5"), rowText(release, m))
        assertEquals(Effect.InstallPlugin(dark.packageName), reduce(m.onSetting(release), Meaning.Activate).second)
        assertEquals("Version 0.5.7 will be offered as an update ${releaseReadyAt(ready)}.", settingsRowCaption(release, m))
        assertTrue(pluginFacts(page, m).contains(PageFact("Latest", "0.5.7")))
        // The card keeps its usual offer, without the note.
        assertEquals("0.5.5", recompAction(offer).value)
    }

    @Test fun anUpdateOrAnUpToDateCopyStillMentionsTheNewerHeldRelease() {
        val ready = System.currentTimeMillis() + Duration.ofHours(30).toMillis()
        val update = verified.copy(status = PluginCatalogStatus.UpdateAvailable, latest = "2.0.1",
            newerVersion = "2.0.2", newerReadyMillis = ready)
        val m = model(dark.packageName to update)
        assertEquals(RowText("Update", "2.0.1"), rowText(release, m))
        assertEquals(Effect.InstallPlugin(dark.packageName), reduce(m.onSetting(release), Meaning.Activate).second)
        assertEquals("Version 2.0.2 will be offered as an update ${releaseReadyAt(ready)}.", settingsRowCaption(release, m))

        val current = model(dark.packageName to verified.copy(newerVersion = "2.0.2", newerReadyMillis = ready))
        assertEquals(RowText("Check for updates", "Up to date"), rowText(release, current))
        assertEquals("Version 2.0.2 will be ready ${releaseReadyAt(ready)}.", settingsRowCaption(release, current))

        // Once its time has passed the note goes, rather than promise a time already gone.
        assertNull(recompActionCaption(update, dark, now = ready))
        // A copy Foldcade can't update says only that.
        val other = verified.copy(installedSignerMatches = false, newerVersion = "2.0.2", newerReadyMillis = ready)
        assertEquals(RecompCopy.differentKeyCaption, recompActionCaption(other, dark))
    }

    @Test fun whenNoReleaseHasClearedTheRowSaysWhenTheFirstWillBeReady() {
        val ready = System.currentTimeMillis() + Duration.ofHours(9).toMillis()
        val held = PluginCatalogSetting(PluginCatalogStatus.Ready, latest = "0.5.6", holdUntilMillis = ready,
            newerVersion = "0.5.7", newerReadyMillis = ready + 60_000)
        val m = model(dark.packageName to held)
        assertTrue(rowText(release, m).value!!.startsWith("Update coming "))
        assertEquals(Effect.CheckPluginRelease(dark.packageName), reduce(m.onSetting(release), Meaning.Activate).second)
        assertEquals("All its releases so far are less than 2 days old. Foldcade waits 2 days in case a problem turns up. " +
            "Version 0.5.6 is next.", settingsRowCaption(release, m))
        // The newest version is the page's Latest, though an older one is what's offered.
        assertTrue(pluginFacts(page, m).contains(PageFact("Latest", "0.5.7")))
        val skipped = model(dark.packageName to held.copy(olderReleasesSkipped = true))
        assertTrue(settingsRowCaption(release, skipped)!!.startsWith("Older versions didn’t pass Foldcade’s safety checks"))
        // Past the time, before the row is refreshed, it asks for a check instead of naming a time.
        assertTrue(recompActionCaption(held, dark, now = ready)!!.endsWith("Check again for the latest release."))
    }

    @Test fun readyTimesAreLocalAndInFull() {
        val at = java.time.ZonedDateTime.of(2026, 12, 4, 10, 5, 0, 0, java.time.ZoneId.of("America/Los_Angeles"))
        val millis = at.toInstant().toEpochMilli()
        val evening = at.minusHours(14).toInstant()
        assertEquals("tomorrow at 10:05 AM", releaseReadyAt(millis, zone = at.zone, now = evening))
        assertEquals("tomorrow at 10:05", releaseReadyAt(millis, DateStyle(is24Hour = true), at.zone, evening))
        assertEquals("today at 10:05 AM", releaseReadyAt(millis, zone = at.zone, now = at.minusHours(2).toInstant()))
        assertEquals("on Dec 4 at 10:05 AM", releaseReadyAt(millis, zone = at.zone, now = at.minusDays(2).toInstant()))
    }
}
