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
        assertTrue(text.value!!.startsWith("Update coming "))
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

    @Test fun aPlayOnlyEmulatorWithoutAStoreSaysSoAndOffersOnlyItsFacts() {
        val app = redream.copy(storeListingAvailable = false, availability = EmulatorAvailability.PlayOnly)
        val inner = SettingsInner.EmulatorApp(app.packageName)
        val tile = Row.SettingsTile(inner)
        val m = model().copy(emulatorApps = listOf(app)).onSetting(tile)
        val (opened, effect) = reduce(m, Meaning.Activate)

        assertNull(effect)
        assertEquals(inner, opened.settings?.inner)
        // Nowhere to send the player and nothing to offer instead: the page is its facts.
        assertEquals(emptyList<Row>(), settingsShown(opened.settings!!, opened).second)
        assertEquals(PluginListing("Redream", "Not installed", "Google Play only"), pluginListing(inner, m))
        assertEquals(
            listOf(
                PageFact("Get it from", "Google Play only"),
                PageFact("Package", app.packageName, wrap = true),
            ),
            pluginFacts(inner, m),
        )
        assertEquals(1, settingsHints(opened).size)
        assertEquals(opened to null, reduce(opened, Meaning.Activate))
        assertEquals(tile, settingsFocus(reduce(opened, Meaning.Back).first))
    }

    @Test fun aPlayOnlyEmulatorWithoutAStoreOpensTheDevelopersSiteNeverTheStore() {
        val app = redream.copy(storeListingAvailable = false, availability = EmulatorAvailability.PlayOnly,
            siteUrl = "https://redream.io/")
        val inner = SettingsInner.EmulatorApp(app.packageName)
        val row = Row.EmulatorRelease(app.packageName)
        val m = model().copy(emulatorApps = listOf(app)).onSetting(row)

        assertEquals("https://redream.io/", app.linkTarget)
        assertEquals(listOf(row), settingsInnerRows(inner, m))
        assertEquals(RowText("Visit site", "Google Play only"), rowText(row, m))
        assertEquals("Only on Google Play, which this device doesn’t have. " +
            "Opens the developer’s site.", settingsRowCaption(row, m))
        assertEquals(Effect.OpenEmulatorLink(app.packageName), reduce(m, Meaning.Activate).second)
        assertEquals(PluginListing("Redream", "Not installed", "Google Play only"), pluginListing(inner, m))
        assertTrue(PageFact("Developer site", "redream.io") in pluginFacts(inner, m))

        // With a store here, the same entry is its listing, as before.
        val listed = app.copy(storeListingAvailable = true)
        val withStore = model().copy(emulatorApps = listOf(listed)).onSetting(row)
        assertEquals(listed.linkOutUrl, listed.linkTarget)
        assertEquals(RowText("Get it", "App store"), rowText(row, withStore))
        assertEquals("Opens the store listing.", settingsRowCaption(row, withStore))
        assertEquals(PluginListing("Redream", "Not installed", "Get it"), pluginListing(inner, withStore))
    }

    @Test fun aPaidPlayOnlyEmulatorLeadsToTheFreeOneFoldcadeInstalls() {
        val ppsspp = EmulatorAppSetting("org.ppsspp.ppsspp", "PPSSPP", systems = "PSP", downloadHost = "www.ppsspp.org")
        val gold = EmulatorAppSetting("org.ppsspp.ppssppgold", "PPSSPP Gold", systems = "PSP",
            linkOutUrl = "https://play.google.com/store/apps/details?id=org.ppsspp.ppssppgold",
            availability = EmulatorAvailability.PlayOnly, siteUrl = "https://www.ppsspp.org/buygold/", paid = true,
            alternativePackage = ppsspp.packageName)
        val inner = SettingsInner.EmulatorApp(gold.packageName)
        val release = Row.EmulatorRelease(gold.packageName)
        val instead = Row.EmulatorAlternative(gold.packageName)
        val m = model().copy(emulatorApps = listOf(gold, ppsspp)).onSetting(release)

        assertEquals(listOf(instead, release), settingsInnerRows(inner, m))
        assertEquals("Sold only on Google Play, which this device doesn’t have. " +
            "Opens the developer’s site.", settingsRowCaption(release, m))
        assertEquals(RowText("Get PPSSPP instead"), rowText(instead, m))
        assertEquals("PPSSPP plays the same games, and Foldcade installs and updates it.", settingsRowCaption(instead, m))
        assertEquals(RowControl.Opens, rowControl(instead, m))
        // Installed from elsewhere, it says where its updates come from instead.
        val here = model().copy(emulatorApps = listOf(gold.copy(installed = true), ppsspp))
        assertEquals("Updates come only from Google Play, which this device doesn’t have. " +
            "Opens the developer’s site.", settingsRowCaption(release, here))
        assertEquals(
            listOf(
                PageFact("Get it from", "Google Play only"),
                PageFact("Price", "Paid"),
                PageFact("Developer site", "ppsspp.org"),
                PageFact("Package", gold.packageName, wrap = true),
            ),
            pluginFacts(inner, m),
        )

        // A on it opens PPSSPP's own page, which asks for its release, and Back returns to the shelf.
        val (opened, effect) = reduce(m.onSetting(instead), Meaning.Activate)
        assertEquals(SettingsInner.EmulatorApp(ppsspp.packageName), opened.settings?.inner)
        assertEquals(Effect.CheckPluginRelease(ppsspp.packageName, onlyIfStale = true), effect)
        assertEquals(Row.EmulatorRelease(ppsspp.packageName), settingsFocus(opened))

        // Once the paid one is here, or a store can sell it, nothing points away from it.
        for (other in listOf(gold.copy(installed = true), gold.copy(storeListingAvailable = true))) {
            val shown = model().copy(emulatorApps = listOf(other, ppsspp))
            assertNull(shown.emulatorAlternative(other))
            assertFalse(instead in settingsInnerRows(inner, shown))
        }
        // An alternative this device can't install isn't offered either.
        val blocked = model().copy(emulatorApps = listOf(gold, ppsspp.copy(unavailableReason = "No")))
        assertEquals(listOf(release), settingsInnerRows(inner, blocked))
    }

    @Test fun aPlayOnlyEmulatorWithNoSiteStillLeadsToItsAlternative() {
        val mupen = EmulatorAppSetting("org.mupen64plusae.v3.alpha", "Mupen64Plus AE", systems = "Nintendo 64", fdroidBuild = true)
        val fz = EmulatorAppSetting("org.mupen64plusae.v3.fzurita", "M64Plus FZ", systems = "Nintendo 64",
            linkOutUrl = "https://play.google.com/store/apps/details?id=org.mupen64plusae.v3.fzurita",
            availability = EmulatorAvailability.PlayOnly, alternativePackage = mupen.packageName)
        val inner = SettingsInner.EmulatorApp(fz.packageName)
        val m = model().copy(emulatorApps = listOf(fz, mupen))
        assertNull(fz.linkTarget)
        assertEquals(listOf(Row.EmulatorAlternative(fz.packageName)), settingsInnerRows(inner, m))
        assertEquals("M64Plus FZ is only on Google Play, which this device doesn’t have. " +
            "Mupen64Plus AE plays the same games, and Foldcade installs and updates it.",
            settingsRowCaption(Row.EmulatorAlternative(fz.packageName), m))
        assertNull(activateEmulatorRelease(fz.packageName, m, HostScreen.Bottom).second)
    }

    @Test fun aDeveloperPageSaysItsDeveloperAsksAppsToLinkThere() {
        val app = duck.copy(availability = EmulatorAvailability.DeveloperPage)
        val inner = SettingsInner.EmulatorApp(app.packageName)
        val row = Row.EmulatorRelease(app.packageName)
        val m = model().copy(emulatorApps = listOf(app)).onSetting(row)
        assertEquals(RowText("Get it", "Developer’s page"), rowText(row, m))
        assertEquals("Its developer asks that you download it from their page. Opens that page in your browser.",
            settingsRowCaption(row, m))
        assertEquals(Effect.OpenEmulatorLink(app.packageName), reduce(m, Meaning.Activate).second)
        assertTrue(PageFact("Get it from", "downloads.duckstation.org") in pluginFacts(inner, m))
        val installed = model().copy(emulatorApps = listOf(app.copy(installed = true, installedVersion = "0.1")))
        assertEquals("Opens the developer’s download page for updates.", settingsRowCaption(row, installed))
    }

    @Test fun aLargeDownloadShowsItsSizeOnlyWhileAWouldTakeIt() {
        val native = EmulatorAppSetting("app.gamenative", "GameNative", systems = "PC",
            repository = "utkarshdalal/GameNative", largeDownload = true)
        val row = Row.EmulatorRelease(native.packageName)
        val ready = PluginCatalogSetting(PluginCatalogStatus.Ready, latest = "1.4.1", downloadBytes = 575_657_987)
        fun caption(catalog: PluginCatalogSetting, app: EmulatorAppSetting = native) =
            settingsRowCaption(row, model().copy(emulatorApps = listOf(app), pluginCatalogs = mapOf(native.packageName to catalog)))

        assertEquals("Large download: 549 MB.", caption(ready))
        assertEquals("Large download: 549 MB.", caption(ready.copy(status = PluginCatalogStatus.UpdateAvailable, installed = true,
            installedVersion = "1.4.0", installedSignerMatches = true)))
        assertNull(caption(ready.copy(status = PluginCatalogStatus.Current, installed = true, installedVersion = "1.4.1",
            installedSignerMatches = true)))
        assertNull(caption(ready.copy(status = PluginCatalogStatus.Downloading, progress = 3)))
        assertNull(caption(ready.copy(downloadBytes = null)))
        assertNull(caption(ready, native.copy(largeDownload = false)))
        val failed = ready.copy(status = PluginCatalogStatus.Failed,
            detail = ApkPluginCopy.notEnoughSpace(formatDownloadSize(2L * 575_657_987 + 128L * 1024 * 1024)))
        assertEquals("Not enough space. It needs about 1.2 GB free. Free up some space and try again.", caption(failed))
    }

    @Test fun anInstalledLargeAppOffersItsNewReleaseWithItsSizeInsteadOfACheckThatDownloadsIt() {
        val native = EmulatorAppSetting("app.gamenative", "GameNative", systems = "PC",
            repository = "utkarshdalal/GameNative", largeDownload = true)
        val inner = SettingsInner.EmulatorApp(native.packageName)
        val row = Row.EmulatorRelease(native.packageName)
        // A new tag on GitHub: no version code until it is downloaded, so the release's version is unknown.
        val newer = PluginCatalogSetting(PluginCatalogStatus.Ready, installed = true, latest = "1.4.2", installedVersion = "1.4.1",
            installedSignerMatches = true, releaseVersionKnown = false, downloadBytes = 575_657_987)
        fun m(catalog: PluginCatalogSetting, app: EmulatorAppSetting = native) =
            model().copy(emulatorApps = listOf(app), pluginCatalogs = mapOf(native.packageName to catalog)).onSetting(row)

        assertEquals(RowText("Update", "Version 1.4.2"), rowText(row, m(newer)))
        assertEquals("Large download: 549 MB.", settingsRowCaption(row, m(newer)))
        assertEquals(Effect.InstallPlugin(native.packageName), reduce(m(newer), Meaning.Activate).second)
        assertEquals(ApkPluginCopy.updateAvailable, pluginListing(inner, m(newer))!!.value)
        // On mobile data the scheduler leaves it for Wi-Fi and says so; A still downloads it now.
        assertEquals("Large download: 549 MB. Downloads by itself on Wi-Fi.",
            settingsRowCaption(row, m(newer.copy(waitingForWifi = true))))
        assertEquals(Effect.InstallPlugin(native.packageName), reduce(m(newer.copy(waitingForWifi = true)), Meaning.Activate).second)
        // Any other app keeps the existing Check, and a large app whose release is known isn't changed.
        assertEquals(RowText("Check for updates", null), rowText(row, m(newer, native.copy(largeDownload = false))))
        assertEquals(Effect.CheckPluginRelease(native.packageName), reduce(m(newer, native.copy(largeDownload = false)), Meaning.Activate).second)
        val current = newer.copy(status = PluginCatalogStatus.Current, latest = "1.4.1", releaseVersionKnown = true)
        assertNull(settingsRowCaption(row, m(current.copy(waitingForWifi = true))))
        assertEquals("Up to date", rowText(row, m(current)).value)
    }

    @Test fun anotherBuildOfAnInstallableEmulatorCountsAsInstalledAndIsNotOfferedAgain() {
        val native = EmulatorAppSetting("app.gamenative", "GameNative", systems = "PC", repository = "utkarshdalal/GameNative",
            installed = true, installedVersion = "1.4.1-gold", installedPackage = "app.gamenative.gold")
        val inner = SettingsInner.EmulatorApp(native.packageName)
        val m = model().copy(emulatorApps = listOf(native), pluginCatalogs = mapOf(native.packageName to
            PluginCatalogSetting(PluginCatalogStatus.Ready, latest = "1.4.1")))
        assertTrue(m.emulatorInstalled(native.packageName))
        assertEquals("1.4.1-gold", m.emulatorVersion(native.packageName))
        assertEquals(PluginListing("GameNative", "1.4.1-gold", "Installed"), pluginListing(inner, m))
        // Its page shows that copy's facts and offers no second copy: no release row, no check, nothing on A.
        val tile = Row.SettingsTile(inner)
        val (opened, effect) = reduce(m.onSetting(tile), Meaning.Activate)
        assertNull(effect)
        assertEquals(inner, opened.settings?.inner)
        assertEquals(emptyList<Row>(), settingsShown(opened.settings!!, opened).second)
        assertEquals(listOf(PageFact("Version", "1.4.1-gold"), PageFact("Package", "app.gamenative.gold", wrap = true)),
            pluginFacts(inner, m))
        assertEquals("Another edition of GameNative is installed. Foldcade won’t add a second copy or update this one.", settingsInnerDetail(inner, m))
        assertNull(activateEmulatorRelease(native.packageName, m, HostScreen.Bottom).second)
        assertNull(emulatorAppPageCheck(native.packageName, m))
        // Foldcade's own copy, once there, is what the card reports.
        val both = m.copy(pluginCatalogs = mapOf(native.packageName to verified.copy(latest = "1.4.1", installedVersion = "1.4.1")))
        assertEquals("1.4.1", m.copy(pluginCatalogs = both.pluginCatalogs).emulatorVersion(native.packageName))
        assertTrue(pluginListing(inner, both)!!.verified)
    }

    @Test fun anFDroidBuildSaysF_DroidSignsIt() {
        val mupen = EmulatorAppSetting("org.mupen64plusae.v3.alpha", "Mupen64Plus AE", systems = "Nintendo 64",
            downloadHost = "f-droid.org", fdroidBuild = true)
        val inner = SettingsInner.EmulatorApp(mupen.packageName)
        val row = Row.EmulatorRelease(mupen.packageName)
        val ready = PluginCatalogSetting(PluginCatalogStatus.Ready, latest = "3.0.246 (beta)", downloadBytes = 19_120_004)
        val m = model().copy(emulatorApps = listOf(mupen), pluginCatalogs = mapOf(mupen.packageName to ready))
        assertEquals("F-Droid’s build, signed by F-Droid, not the developer.", settingsRowCaption(row, m))
        assertEquals(
            listOf(
                PageFact("Latest", "3.0.246 (beta)"),
                PageFact("Publisher", "f-droid.org"),
                PageFact("Signer", "F-Droid"),
            ),
            pluginFacts(inner, m),
        )
        val installed = model().copy(emulatorApps = listOf(mupen), pluginCatalogs = mapOf(mupen.packageName to
            PluginCatalogSetting(PluginCatalogStatus.Current, installed = true, latest = "3.0.246 (beta)",
                installedVersion = "3.0.246 (beta)", installedSignerMatches = true)))
        assertEquals(listOf("Version", "Publisher", "Signer"), pluginFacts(inner, installed).map { it.label })
        assertEquals(PageFact("Signer", "F-Droid", verified = true), pluginFacts(inner, installed).last())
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
        assertEquals("Version 2128.0 will be offered as an update ${releaseReadyAt(ready)}.", settingsRowCaption(release, m))
        assertEquals(ApkPluginCopy.install, pluginListing(page, m)!!.value)

        val update = model(azahar.packageName to verified.copy(status = PluginCatalogStatus.UpdateAvailable,
            latest = "2127.1", newerVersion = "2128.0", newerReadyMillis = ready))
        assertEquals("Version 2128.0 will be offered as an update ${releaseReadyAt(ready)}.", settingsRowCaption(release, update))
    }

    @Test fun aSourceWithOnlyItsNewestReleaseExplainsTheWait() {
        val ready = System.currentTimeMillis() + Duration.ofHours(40).toMillis()
        val held = PluginCatalogSetting(PluginCatalogStatus.Ready, latest = "1.22.2", holdUntilMillis = ready,
            onlyNewestRelease = true)
        val m = model(azahar.packageName to held)
        assertTrue(rowText(release, m).value!!.startsWith("Update coming "))
        assertEquals(Effect.CheckPluginRelease(azahar.packageName), reduce(m.onSetting(release), Meaning.Activate).second)
        assertEquals("Azahar only offers its newest version, and it’s less than 2 days old. " +
            "Foldcade waits 2 days in case a problem turns up.",
            settingsRowCaption(release, m))
        val github = model(azahar.packageName to held.copy(onlyNewestRelease = false))
        assertTrue(settingsRowCaption(release, github)!!.startsWith("All its releases so far are less than 2 days old."))
    }

    @Test fun anEmulatorThatNeedsYourOwnKeysSaysFoldcadeHasNone() {
        val hokkaido = EmulatorAppSetting("dev.lichii.android", "Hokkaido", systems = "Nintendo Switch 2",
            repository = "pavelgajdo/Hokkaido", experimental = true, needsOwnKeys = true)
        val model = PickerModel(count = 4, rowsPerPage = 1, emulatorApps = listOf(hokkaido, azahar))
        val switch2 = SettingsInner.EmulatorApp(hokkaido.packageName)
        // The title line stays one line; the release row's caption, which wraps, says what it needs.
        assertEquals("Many Nintendo Switch 2 games don’t run yet.", settingsInnerDetail(switch2, model))
        assertEquals("Nintendo Switch 2 · Experimental", pluginListing(switch2, model)!!.line)
        val offered = PluginCatalogSetting(PluginCatalogStatus.Ready, latest = "0.8.1")
        val caption = emulatorActionCaption(hokkaido, offered)!!
        assertTrue(caption, caption.endsWith("Needs your own keys and firmware, dumped from your console. Foldcade doesn’t provide them."))
        // Installed, its own note before the first game says it instead.
        val installed = offered.copy(status = PluginCatalogStatus.Current, installed = true, installedVersion = "0.8.1", installedSignerMatches = true)
        assertFalse(emulatorActionCaption(hokkaido, installed).orEmpty().contains("keys"))
        // Others never say it.
        assertFalse(emulatorActionCaption(hokkaido.copy(needsOwnKeys = false), offered).orEmpty().contains("keys"))
    }

    @Test fun anEmulatorThatPlaysOnlySomeGamesSaysWhichBeforeInstall() {
        val swap2 = EmulatorAppSetting("com.swap2native", "Swap2-Native", systems = "Nintendo Switch 2",
            repository = "mamcjr/Swap2-Native", experimental = true, beta = true, playsOnly = ".nup files and Switch 2 game folders")
        val offered = PluginCatalogSetting(PluginCatalogStatus.Ready, latest = "0.2.4.1-beta")
        val caption = emulatorActionCaption(swap2, offered)!!
        assertTrue(caption, caption.endsWith("Plays only .nup files and Switch 2 game folders, chosen under Open with."))
        // It shares the row's three lines with a release hold's note, about 70 characters, beside the version label.
        assertTrue(EmulatorAppCopy.playsOnly(".nup files and Switch 2 game folders").length <= 75)
        assertFalse(emulatorActionCaption(swap2.copy(playsOnly = null), offered).orEmpty().contains("Plays only"))
    }

    @Test fun aCopySignedWithAPublicKeyIsNeverCalledVerified() {
        val hokkaido = EmulatorAppSetting("dev.lichii.android", "Hokkaido", systems = "Nintendo Switch 2",
            repository = "pavelgajdo/Hokkaido", experimental = true, publicSigner = true)
        val installed = PluginCatalogSetting(PluginCatalogStatus.Current, installed = true, installedVersion = "0.8.1",
            installedSignerMatches = true, latest = "0.8.1")
        val model = PickerModel(count = 4, rowsPerPage = 1, emulatorApps = listOf(hokkaido), pluginCatalogs = mapOf(hokkaido.packageName to installed))
        assertEquals(listOf("Experimental"), emulatorAppChips(hokkaido.packageName, model).map { it.text })
        val signer = emulatorAppFacts(hokkaido.packageName, model).single { it.label == ApkPluginCopy.signer }
        assertEquals("Public key · unverified", signer.value)
        assertFalse(signer.verified)
        assertFalse(pluginListing(SettingsInner.EmulatorApp(hokkaido.packageName), model)!!.verified)
        // The same copy with a private pin is Verified.
        val pinned = model.copy(emulatorApps = listOf(hokkaido.copy(publicSigner = false)))
        assertTrue(emulatorAppChips(hokkaido.packageName, pinned).any { it.text == ApkPluginCopy.verified })
    }

    @Test fun theFirstPlayNoteHoldsTheLaunchAndOpensOnThePlayer() {
        val note = "Hokkaido is experimental.\n1. Open Hokkaido and add your keys and firmware.\n2. If games look wrong, try another GPU driver."
        val dialog = firstPlayDialog("Hokkaido", note, HostScreen.Top)
        assertEquals(DialogKind.FirstPlay, dialog.kind)
        assertEquals("Before your first Hokkaido game", dialog.title)
        assertEquals(listOf(DialogButton.OpenPlayer, DialogButton.PlayAnyway), dialog.buttons)
        assertEquals(listOf("Open Hokkaido", "Play anyway"), dialog.buttons.map { dialogButtonLabel(it, dialog.subject) })
        assertEquals(0, dialog.index)
        // Back never starts the game it holds: it cancels.
        assertTrue(dialog.holdsLaunch)
        assertEquals(BACK_CLOSES, dialog.safeIndex)
        assertEquals(Copy.cancelLaunch, dialogBackLabel(dialog))
        val body = dialogBodyParts(dialog.body)
        assertEquals("Hokkaido is experimental.", body.intro)
        assertEquals(2, body.steps.size)
    }

    @Test fun theGameFolderNoteHoldsTheLaunchAndOpensOnFileAccess() {
        val dialog = gameFolderAccessDialog("Hokkaido", HostScreen.Bottom)
        assertEquals(DialogKind.GameFolderAccess, dialog.kind)
        assertEquals("Hokkaido needs All files access", dialog.title)
        assertEquals("With it, Hokkaido opens games straight from Foldcade, so game folders and games set to Banana Native can start. Without it, those may not start.", dialog.body)
        assertEquals(listOf(DialogButton.AllowFiles, DialogButton.PlayAnyway), dialog.buttons)
        assertEquals(listOf("Allow file access", "Play anyway"), dialog.buttons.map { dialogButtonLabel(it, dialog.subject) })
        assertEquals(0, dialog.index)
        assertEquals(HostScreen.Bottom, dialog.screen)
        // Back never starts the game it holds: it cancels.
        assertTrue(dialog.holdsLaunch)
        assertEquals(BACK_CLOSES, dialog.safeIndex)
        assertEquals(Copy.cancelLaunch, dialogBackLabel(dialog))
        // One paragraph, no steps.
        assertTrue(dialogBodyParts(dialog.body).steps.isEmpty())
    }

    @Test fun aNoteDoneDuringAGameOffersOnlyPlay() {
        val note = "Fractal is in beta. Its GamePad screen is off until you turn it on:\n1. In a game, press Back to open Fractal’s Game menu.\n" +
            "2. Turn on Show GamePad screen to see it on the bottom screen."
        val dialog = firstPlayDialog("Fractal", note, HostScreen.Top, inGame = true)
        assertEquals(DialogKind.FirstPlay, dialog.kind)
        assertEquals("Before your first Fractal game", dialog.title)
        // Opening Fractal would cancel the start its steps need, so A starts the game.
        assertEquals(listOf(DialogButton.Play), dialog.buttons)
        assertEquals(listOf("Play"), dialog.buttons.map { dialogButtonLabel(it, dialog.subject) })
        assertEquals(0, dialog.index)
        // Back still cancels, as it does for every note.
        assertTrue(dialog.holdsLaunch)
        assertEquals(BACK_CLOSES, dialog.safeIndex)
        assertEquals(Copy.cancelLaunch, dialogBackLabel(dialog))
        assertEquals(2, dialogBodyParts(dialog.body).steps.size)
        // The default is the note done in the player, as Hokkaido's.
        assertEquals(firstPlayDialog("Fractal", note, HostScreen.Top).buttons, listOf(DialogButton.OpenPlayer, DialogButton.PlayAnyway))
    }

    @Test fun aBetaOnlyEmulatorSaysSoOnItsPage() {
        val fractal = EmulatorAppSetting("dev.dfd.fractal", "Fractal", systems = "Wii U", repository = "dfdx047/Fractal",
            experimental = true, beta = true)
        val model = PickerModel(count = 4, rowsPerPage = 1, emulatorApps = listOf(fractal, azahar))
        val wiiU = SettingsInner.EmulatorApp(fractal.packageName)
        assertEquals("Many Wii U games don’t run yet. Fractal is in beta.", settingsInnerDetail(wiiU, model))
        assertEquals("Wii U · Experimental", pluginListing(wiiU, model)!!.line)
        // Installed, its beta version stands beside Experimental.
        val installed = model.copy(pluginCatalogs = mapOf(fractal.packageName to PluginCatalogSetting(PluginCatalogStatus.Current, installed = true,
            installedVersion = "0.3-beta", installedSignerMatches = true, latest = "0.3-beta")))
        assertEquals("0.3-beta · Experimental", pluginListing(wiiU, installed)!!.line)
        assertEquals("Nintendo 3DS", settingsInnerDetail(page, model))
    }

    @Test fun anExperimentalEmulatorSaysSoOnItsCardAndPage() {
        val xendroid = EmulatorAppSetting("xendroid.compose.fork", "Xendroid+", systems = "Xbox 360",
            repository = "phforner0/Xendroid-Plus", experimental = true)
        val model = PickerModel(count = 4, rowsPerPage = 1, emulatorApps = listOf(xendroid, azahar))
        val xbox = SettingsInner.EmulatorApp(xendroid.packageName)
        assertEquals("Many Xbox 360 games don’t run yet.", settingsInnerDetail(xbox, model))
        assertEquals(PageChip("Experimental", attention = true), emulatorAppChips(xendroid.packageName, model).first())
        assertEquals("Xbox 360 · Experimental", pluginListing(xbox, model)!!.line)
        // Installed, it keeps saying so beside its version.
        val installed = model.copy(pluginCatalogs = mapOf(xendroid.packageName to PluginCatalogSetting(PluginCatalogStatus.Current, installed = true,
            installedVersion = "0.4.0", installedSignerMatches = true, latest = "0.4.0")))
        assertEquals("0.4.0 · Experimental", pluginListing(xbox, installed)!!.line)
        // Others say nothing of the kind.
        assertEquals("Nintendo 3DS", settingsInnerDetail(page, model))
        assertTrue(emulatorAppChips(azahar.packageName, model).none { it.text == "Experimental" })
    }
}
