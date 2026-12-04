package app.foldcade.language

import java.time.Duration
import org.junit.Assert.*
import org.junit.Test

class EmulatorAppSettingsTest {
    private val azahar = EmulatorAppSetting("org.azahar_emu.azahar", "Azahar", systems = "Nintendo 3DS", repository = "azahar-emu/azahar")
    private val redream = EmulatorAppSetting("io.recompiled.redream", "Redream",
        linkOutUrl = "https://play.google.com/store/apps/details?id=io.recompiled.redream", storeListingAvailable = true)
    private val duck = EmulatorAppSetting("com.github.stenzek.duckstation", "DuckStation",
        linkOutUrl = "https://downloads.duckstation.org/android-testing/")
    private val page = SettingsInner.EmulatorApp(azahar.packageName)
    private val release = Row.EmulatorRelease(azahar.packageName)

    private fun model(vararg states: Pair<String, PluginCatalogSetting>) =
        PickerModel(count = 4, rowsPerPage = 1, emulatorApps = listOf(redream, azahar, duck), pluginCatalogs = states.toMap())

    private val verified = PluginCatalogSetting(PluginCatalogStatus.Current, installed = true, latest = "2125.1",
        installedVersion = "2125.1", installedSignerMatches = true)

    @Test fun verifiedEmulatorKeepsItsBadgeAndReleaseState() {
        fun listing(catalog: PluginCatalogSetting): PluginListing =
            pluginListing(page, model(azahar.packageName to catalog))!!

        val verifiedUnchecked = listing(verified.copy(status = PluginCatalogStatus.Unchecked))
        assertTrue(verifiedUnchecked.verified)
        assertNull(verifiedUnchecked.value)

        val verifiedCurrent = listing(verified)
        assertTrue(verifiedCurrent.verified)
        assertEquals("Up to date", verifiedCurrent.value)

        val update = listing(verified.copy(status = PluginCatalogStatus.UpdateAvailable))
        assertTrue(update.verified)
        assertEquals(ApkPluginCopy.updateAvailable, update.value)

        val unchecked = listing(PluginCatalogSetting())
        assertFalse(unchecked.verified)
        assertEquals("Check for release", unchecked.value)
        val current = listing(verified.copy(installedSignerMatches = null))
        assertFalse(current.verified)
        assertEquals("Up to date", current.value)
    }

    @Test fun theCatalogBringsEmulatorsAndListsCardsUnderTheShelf() {
        assertFalse(SettingsCategory.Players in settingsCategories(PickerModel(count = 4, rowsPerPage = 1)))
        val m = model()
        assertTrue(SettingsCategory.Players in settingsCategories(m))
        // A to Z, as cards, never shelf tiles.
        assertEquals(listOf(azahar, duck, redream).map { Row.SettingsTile(SettingsInner.EmulatorApp(it.packageName)) },
            settingsRows(SettingsCategory.Players, m))
        assertFalse(Row.SettingsTile(page).settingsTile())
        assertEquals("Azahar", settingsInnerTitle(page, m))
    }

    @Test fun openingAnInstallableEmulatorChecksItsReleaseAndLeadsWithIt() {
        val (opened, effect) = reduce(model().onSetting(Row.SettingsTile(page)), Meaning.Activate)
        assertEquals(Effect.CheckPluginRelease(azahar.packageName, onlyIfStale = true), effect)
        assertEquals(release, settingsFocus(opened))
        // Not installed: no update switch.
        assertEquals(listOf(release), settingsInnerRows(page, opened))
        assertEquals("Nintendo 3DS", settingsInnerDetail(page, opened))
    }

    @Test fun anIncompatibleBuildExplainsWhyThereIsNoInstallAction() {
        val reason = "This build doesn’t support this device’s processor."
        val m = model().copy(emulatorApps = listOf(azahar.copy(unavailableReason = reason)))
        assertEquals(reason, settingsInnerDetail(page, m))
        assertTrue(settingsInnerRows(page, m).isEmpty())
        assertNull(emulatorAppPageCheck(azahar.packageName, m))
        assertNull(activateEmulatorRelease(azahar.packageName, m, HostScreen.Bottom).second)
    }

    @Test fun aReleaseToTakeInstallsOnAAndShowsItsVersion() {
        val m = model(azahar.packageName to PluginCatalogSetting(PluginCatalogStatus.Ready, latest = "2125.1"))
        assertEquals(RowText("Install", "Version 2125.1"), rowText(release, m))
        val (_, effect) = reduce(m.onSetting(release), Meaning.Activate)
        assertEquals(Effect.InstallPlugin(azahar.packageName), effect)
        assertEquals(PluginListing("Azahar", "Nintendo 3DS", "Install", offer = true), pluginListing(page, m))
        assertEquals(listOf(HintKey(PromptKey.FaceA, "Install"), HintKey(PromptKey.FaceB, Copy.back)), settingsHints(m.onSetting(release)))
    }

    @Test fun aVerifiedInstallShowsItsVersionAndItsUpdateSwitchStartsOff() {
        val m = model(azahar.packageName to verified)
        assertEquals(listOf(release, Row.EmulatorAutoUpdate(azahar.packageName)), settingsInnerRows(page, m))
        assertEquals(RowControl.Toggle(false), rowControl(Row.EmulatorAutoUpdate(azahar.packageName), m))
        assertEquals(listOf(PageChip("Verified", verified = true)), settingsInnerChips(page, m))
        assertEquals(PageFact("Version", "2125.1"), pluginFacts(page, m).first())
        val (on, effect) = reduce(m.onSetting(Row.EmulatorAutoUpdate(azahar.packageName)), Meaning.Activate)
        assertEquals(Effect.SetEmulatorAutoUpdate(azahar.packageName, true), effect)
        assertEquals(RowControl.Toggle(true), rowControl(Row.EmulatorAutoUpdate(azahar.packageName), on))
    }

    @Test fun anUpdateShowsBothVersions() {
        val m = model(azahar.packageName to verified.copy(status = PluginCatalogStatus.UpdateAvailable, latest = "2126.0"))
        assertEquals(RowText("Update", "2126.0"), rowText(release, m))
        val facts = pluginFacts(page, m)
        assertEquals(PageFact("Version", "2125.1"), facts[0])
        assertEquals(PageFact("Latest", "2126.0"), facts[1])
        assertTrue(pluginListing(page, m)!!.fresh)
    }

    @Test fun officialSiteReleaseShowsTheTagAndSignerWithoutClaimingAChecksum() {
        val m = model(azahar.packageName to verified.copy(
            status = PluginCatalogStatus.Ready, latest = "2609b", releaseVersionKnown = false,
        )).copy(emulatorApps = listOf(azahar.copy(repository = "", downloadHost = "dl.dolphin-emu.org")))
        val facts = pluginFacts(page, m)
        assertTrue(facts.contains(PageFact("Latest", "2609b")))
        assertTrue(facts.contains(PageFact("Publisher", "dl.dolphin-emu.org")))
        assertTrue(facts.contains(PageFact("Signer", "Verified", verified = true)))
        assertFalse(facts.any { it.label.contains("checksum", ignoreCase = true) })
        assertEquals(RowText("Check for updates", null), rowText(release, m))
        assertEquals(Effect.CheckPluginRelease(azahar.packageName), reduce(m.onSetting(release), Meaning.Activate).second)
    }

    @Test fun aHeldReleaseSaysHeldUntilAndOffersOnlyACheck() {
        val until = System.currentTimeMillis() + 60_000
        val m = model(azahar.packageName to verified.copy(status = PluginCatalogStatus.UpdateAvailable, latest = "2126.0", holdUntilMillis = until))
        val text = rowText(release, m)
        assertEquals("Check for updates", text.label)
        assertTrue(text.value!!.startsWith("Held until "))
        val (_, effect) = reduce(m.onSetting(release), Meaning.Activate)
        assertEquals(Effect.CheckPluginRelease(azahar.packageName), effect)
    }

    @Test fun aHeldReleaseKeepsItsCaptionWhileChecking() {
        val held = verified.copy(status = PluginCatalogStatus.UpdateAvailable, holdUntilMillis = 1L)
        val before = model(azahar.packageName to held)
        val checking = held.copy(status = PluginCatalogStatus.Checking)
        val during = model(azahar.packageName to checking)
        assertEquals(RowText("Check for updates", "Ready now"), rowText(release, before))
        assertEquals(RowText("Check for updates", "Checking…"), rowText(release, during))
        assertTrue(checking.showReleaseHold)
        assertEquals(settingsRowCaption(release, before), settingsRowCaption(release, during))
        assertEquals(Effect.CheckPluginRelease(azahar.packageName), reduce(before.onSetting(release), Meaning.Activate).second)
    }

    @Test fun aCopyFromAnotherSourceWarnsBeforeAndroidUninstallsIt() {
        val other = verified.copy(installedSignerMatches = false)
        val m = model(azahar.packageName to other)
        // No update switch: Foldcade can't update it.
        assertEquals(listOf(release), settingsInnerRows(page, m))
        assertEquals(RowText("Replace", null), rowText(release, m))
        assertEquals(EmulatorAppCopy.otherSourceCaption, settingsRowCaption(release, m))
        assertTrue(pluginListing(page, m)!!.attention)
        val (warned, none) = reduce(m.onSetting(release), Meaning.Activate)
        assertNull(none)
        val dialog = warned.dialog!!
        assertEquals(DialogKind.EmulatorReplace, dialog.kind)
        assertEquals(listOf(DialogButton.Uninstall, DialogButton.NotNow), dialog.buttons)
        // It opens on Not now, which Back presses too.
        assertEquals(1, dialog.index)
        assertEquals(1, dialog.safeIndex)
        assertTrue("uninstall" in dialog.body)
        assertTrue("Back up first" in dialog.body)
        assertTrue("may erase saves" in dialog.body)
        // Back only closes it.
        val (backed, backEffect) = reduce(warned, Meaning.Back)
        assertNull(backed.dialog)
        assertNull(backEffect)
        // Uninstall opens Android's own, and nothing else.
        val (_, uninstall) = reduce(warned.copy(dialog = dialog.copy(index = 0)), Meaning.Activate)
        assertEquals(Effect.UninstallApp(azahar.packageName), uninstall)
    }

    @Test fun aStoreListingWithACompatibleHandlerCanOpen() {
        val inner = SettingsInner.EmulatorApp(redream.packageName)
        val row = Row.EmulatorRelease(redream.packageName)
        val m = model()
        val (opened, check) = reduce(m.onSetting(Row.SettingsTile(inner)), Meaning.Activate)
        assertNull(check)
        assertEquals(listOf(row), settingsInnerRows(inner, opened))
        assertEquals(RowText("Get it", "App store"), rowText(row, m))
        assertEquals(RowControl.Value("App store", opens = true), rowControl(row, m))
        val (_, effect) = reduce(m.onSetting(row), Meaning.Activate)
        assertEquals(Effect.OpenEmulatorLink(redream.packageName), effect)
        assertEquals(PluginListing("Redream", "Not installed", "Get it"), pluginListing(inner, m))
        assertTrue(settingsInnerChips(inner, m).isEmpty())
    }

    @Test fun aPlayListingWithoutTheStoreShowsThePackageAndStaysInSettings() {
        val app = redream.copy(storeListingAvailable = false)
        val inner = SettingsInner.EmulatorApp(app.packageName)
        val tile = Row.SettingsTile(inner)
        val m = model().copy(emulatorApps = listOf(app)).onSetting(tile)
        val (opened, effect) = reduce(m, Meaning.Activate)

        assertNull(effect)
        assertEquals(inner, opened.settings?.inner)
        assertEquals(emptyList<Row>(), settingsShown(opened.settings!!, opened).second)
        assertEquals(PluginListing("Redream", "Not installed", "Store needed"), pluginListing(inner, m))
        assertEquals(
            listOf(
                PageFact("No compatible store", "Look up this package in another store.", wrap = true),
                PageFact("Package", app.packageName, wrap = true),
            ),
            pluginFacts(inner, m),
        )
        assertEquals(1, settingsHints(opened).size)
        assertEquals(opened to null, reduce(opened, Meaning.Activate))
        assertEquals(tile, settingsFocus(reduce(opened, Meaning.Back).first))
    }

    @Test fun aProjectPageStillOpensWithoutGooglePlay() {
        val row = Row.EmulatorRelease(duck.packageName)
        val m = model().onSetting(row)
        assertEquals(RowText("Get it", "Project page"), rowText(row, m))
        assertEquals(Effect.OpenEmulatorLink(duck.packageName), reduce(m, Meaning.Activate).second)
    }

    @Test fun aLinkedEmulatorOnThisDeviceSaysWhereItUpdates() {
        val installed = redream.copy(installed = true, installedVersion = "1.5.0")
        val m = model().copy(emulatorApps = listOf(installed, azahar))
        val inner = SettingsInner.EmulatorApp(redream.packageName)
        val row = Row.EmulatorRelease(redream.packageName)
        assertEquals(RowText("Get it", "App store"), rowText(row, m))
        assertEquals("Opens the store listing for updates.", settingsRowCaption(row, m))
        assertEquals(PluginListing("Redream", "1.5.0", null), pluginListing(inner, m))
        assertEquals(PageFact("Version", "1.5.0"), pluginFacts(inner, m).first())
    }

    @Test fun theUninstallGuideNamesTheSystemButtonAndDisplay() {
        val ask = InstallAsk(
            PluginSource(azahar.packageName, azahar.title, azahar.title, "", "", "", "", emptySet()),
            update = false, screen = HostScreen.Bottom, uninstall = true,
        )
        assertEquals(ask, model().copy(uninstallAsk = ask).installAsk())
        assertEquals("Uninstall Azahar?", InstallAskCopy.title(ask))
        assertEquals("OK", InstallAskCopy.confirm(ask))
        assertTrue(InstallAskCopy.where(ask.screen).contains("bottom screen"))
    }

    @Test fun playLinksOpenTheStoreAppFirst() {
        assertEquals("market://details?id=io.recompiled.redream", marketLink(redream.linkOutUrl!!))
        assertNull(marketLink(duck.linkOutUrl!!))
        assertEquals("downloads.duckstation.org", emulatorStoreName(duck.linkOutUrl!!))
    }

    @Test fun androidsInstallAskNamesACatalogEmulator() {
        val m = model(azahar.packageName to PluginCatalogSetting(PluginCatalogStatus.Installing, asking = HostScreen.Top))
        assertEquals("Azahar", m.installAsk()!!.source.label)
    }

    @Test fun theSetUpShelfStillLeadsAndTheCardsFollowItsRows() {
        val player = PlayerSaveSetting(playerId = "azahar", label = "Azahar", chosen = false, packages = listOf(azahar.packageName), installed = true)
        val m = model(azahar.packageName to verified).copy(playerSaves = listOf(player))
        val rows = settingsRows(SettingsCategory.Players, m)
        assertEquals(Row.SettingsTile(SettingsInner.Emulator("azahar")), rows.first())
        assertTrue(rows.indexOf(Row.SaveSetup) < rows.indexOf(Row.SettingsTile(page)))
    }

    @Test fun anOlderClearedEmulatorReleaseIsOfferedWithTheNewerOneAsANote() {
        val ready = System.currentTimeMillis() + Duration.ofHours(20).toMillis()
        val offer = PluginCatalogSetting(PluginCatalogStatus.Ready, latest = "2127.1",
            newerVersion = "2128.0", newerReadyMillis = ready)
        val m = model(azahar.packageName to offer)
        assertEquals(RowText("Install", "Version 2127.1"), rowText(release, m))
        assertEquals(Effect.InstallPlugin(azahar.packageName), reduce(m.onSetting(release), Meaning.Activate).second)
        assertEquals("Version 2128.0 will be ready ${releaseReadyAt(ready)}.", settingsRowCaption(release, m))
        assertEquals(ApkPluginCopy.install, pluginListing(page, m)!!.value)

        val update = model(azahar.packageName to verified.copy(status = PluginCatalogStatus.UpdateAvailable,
            latest = "2127.1", newerVersion = "2128.0", newerReadyMillis = ready))
        assertEquals("Version 2128.0 will be ready ${releaseReadyAt(ready)}.", settingsRowCaption(release, update))
    }

    @Test fun aSourceWithOnlyItsNewestReleaseExplainsTheWait() {
        val ready = System.currentTimeMillis() + Duration.ofHours(40).toMillis()
        val held = PluginCatalogSetting(PluginCatalogStatus.Ready, latest = "1.22.2", holdUntilMillis = ready,
            onlyNewestRelease = true)
        val m = model(azahar.packageName to held)
        assertTrue(rowText(release, m).value!!.startsWith("Held until "))
        assertEquals(Effect.CheckPluginRelease(azahar.packageName), reduce(m.onSetting(release), Meaning.Activate).second)
        assertEquals("This source only offers its newest version, and it’s less than 2 days old. " +
            "Foldcade waits 2 days in case a problem turns up. It will be ready ${releaseReadyAt(ready)}.",
            settingsRowCaption(release, m))
        val github = model(azahar.packageName to held.copy(onlyNewestRelease = false))
        assertTrue(settingsRowCaption(release, github)!!.startsWith("Every version is less than 2 days old."))
    }
}
