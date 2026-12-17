package app.foldcade.language

import org.junit.Assert.*
import org.junit.Test

class SettingFixesTest {
    private val pkg = "com.explusalpha.GbcEmu"
    private val fix = SettingFix.ExLaunch
    private val device = parseDeviceState("thor", mapOf("root" to "granted", "device" to DEVICE_THOR,
        "capabilities" to arrayOf("settings"), "settingFixes" to arrayOf(fix.id)))
    private val player = PlayerSaveSetting("gbc-emu.game-boy", "GBC.emu", true, installed = true, packages = listOf(pkg))

    @Test fun noticeOpensSharedEmulatorRowAndConsentControlsIt() {
        val notice = SettingFixCopy.notice(pkg, player.label, 1)
        assertEquals("GBC.emu set up for RomM saves", notice.title)
        assertEquals("Changed Launch Mode · Open to undo", notice.body)
        assertFalse(SettingFixCopy.stale(notice, device, device))
        assertTrue(SettingFixCopy.stale(notice, device, null))
        assertTrue(SettingFixCopy.stale(notice, device, device?.copy(packageName = "other")))
        assertTrue(SettingFixCopy.stale(notice, device, device?.copy(settingFixes = emptySet())))
        assertFalse(SettingFixCopy.stale(notice.copy(id = "other"), device, null))
        val base = PickerModel(count = 2, rowsPerPage = 2, device = device, notices = listOf(notice), playerSaves = listOf(player))
        val right = reduce(base, Meaning.RightPanel).first
        val focused = right.copy(panel = right.panel!!.copy(index = panelRows(right.panel!!, right).indexOf(Row.Notice(notice.id))))
        val (opened, effect) = reduce(focused, Meaning.Activate)
        assertEquals(Effect.ShowSaveSetting(pkg), effect)
        assertEquals(SettingsInner.Emulator(player.playerId), opened.settings!!.inner)
        assertEquals(player, opened.openSettingPlayer(pkg))
        assertEquals(Effect.ShowSaveSetting(pkg), reduce(opened, Meaning.Activate).second)
        assertFalse(Row.SaveSetting(pkg) in emulatorShelf(base.copy(device = null)).single().rows)
        assertNull(device.settingFix("com.explusalpha.GbcEmu.fake"))
        assertNull(device?.copy(settingFixes = emptySet()).settingFix(pkg))
        assertTrue(base.automaticLaunchMode(pkg))
        assertFalse(base.copy(fixStatuses = mapOf(pkg to FixStatus(FixState.Wrong, FixPhase.Restored, false))).automaticLaunchMode(pkg))
    }

    @Test fun gamePadSetupAndRestoreDescribeTheDisplay() {
        val fix = SettingFix.Fractal
        val pkg = fix.packages.single()
        val notice = SettingFixCopy.notice(pkg, "Fractal", 1)
        assertEquals("Fractal set up for the bottom screen", notice.title)
        assertTrue(notice.body.contains("Show GamePad screen"))
        val status = FixStatus(FixState.Right, FixPhase.Applied, true)
        val dialog = SettingFixCopy.dialog(pkg, "Fractal", fix, status, HostScreen.Top)
        assertEquals("GamePad screen", dialog.title)
        assertTrue(dialog.body.contains("GamePad on the second screen"))
        assertEquals(DialogButton.AskRestoreFix, dialog.buttons.first())
        assertTrue(SettingFixCopy.confirmRestore(pkg, "Fractal", HostScreen.Top).body.contains("GamePad"))
    }

    @Test fun backDismissesTheWarningWithoutChoosingNotNow() {
        val warning = SettingFixCopy.launchWarning("Dolphin", SettingFix.Dolphin, HostScreen.Top, "launch")
        val model = PickerModel(count = 2, rowsPerPage = 2, dialog = warning)
        fun answer(meaning: Meaning) = (reduce(model, meaning).second as Effect.DialogChoice).button
        assertEquals(DialogButton.Dismiss, answer(Meaning.Back))
        assertEquals(DialogButton.NotNow, answer(Meaning.Activate))
        assertEquals(listOf(DialogButton.ApplyFix, DialogButton.NotNow), warning.buttons)
    }

    @Test fun sharedPackageUsesTheOpenPlayersLabelOnEverySavePage() {
        val pkg = SettingFix.Dolphin.packages.single()
        val gc = player.copy(playerId = "gc", label = "GameCube", packages = listOf(pkg))
        val wii = gc.copy(playerId = "wii", label = "Wii")
        val base = PickerModel(count = 2, rowsPerPage = 2, playerSaves = listOf(gc, wii))
        val setup = base.copy(saveSetup = SaveSetupPage(focus = wii.playerId))
        val repair = base.copy(saveFix = SaveFixPage("incident", HostScreen.Top, null, playerId = wii.playerId))
        val picker = base.copy(savePicker = SavePickerState(SavePickerTarget("game", "romm", "1", wii.playerId),
            "Game", wii.label, SaveStatus.Unconfirmed(UnconfirmedWhy.FolderNotChecked)))
        for (page in listOf(setup, repair, picker)) {
            assertEquals(wii, page.openSettingPlayer(pkg))
            assertNull(page.openSettingPlayer("other"))
        }
        assertNull(base.openSettingPlayer(pkg))
    }

    @Test fun launchChecksOnlyUnsettledPackages() {
        val base = PickerModel(count = 2, rowsPerPage = 2, device = device)
        assertTrue(base.needsLaunchSettingCheck(pkg))
        for (phase in FixPhase.entries) {
            val cached = base.copy(fixStatuses = mapOf(pkg to FixStatus(FixState.Wrong, phase, false)))
            assertEquals(phase == FixPhase.None || phase == FixPhase.Failed, cached.needsLaunchSettingCheck(pkg))
            assertTrue(cached.needsLaunchSettingCheck("com.explusalpha.NesEmu"))
        }
    }

    @Test fun uncertainRowsAndRestoreExplainWhatToCheck() {
        val wrong = FixStatus(FixState.Wrong, FixPhase.None, false)
        for (status in listOf(wrong.copy(state = FixState.Unknown), wrong.copy(phase = FixPhase.Failed), wrong.copy(busy = true))) {
            assertEquals("Check in GBC.emu", status.label(player.label))
        }
        assertEquals("Put back GBC.emu’s original Launch Mode? It may load a save state instead of your RomM save. Foldcade won’t set it again.",
            SettingFixCopy.confirmRestore(pkg, player.label, HostScreen.Top).body)
    }

    @Test fun restoreAndCloseNeedFreshConfirmationAndReapplyIsExplicit() {
        fun dialog(status: FixStatus) = SettingFixCopy.dialog(pkg, player.label, fix, status, HostScreen.Top)
        val applied = FixStatus(FixState.Right, FixPhase.Applied, true)
        assertEquals("Done", applied.label(player.label))
        assertEquals(DialogButton.AskRestoreFix, dialog(applied).buttons.first())
        val restored = FixStatus(FixState.Wrong, FixPhase.Restored, false)
        assertEquals("Restored", restored.label(player.label))
        assertEquals(DialogButton.ReapplyFix, dialog(restored).buttons.first())
        assertEquals(DialogButton.ReapplyFix, dialog(applied.copy(state = FixState.Wrong)).buttons.first())
        for (ask in listOf(SettingFixCopy.confirmRestore(pkg, player.label, HostScreen.Top),
            SettingFixCopy.busy(pkg, player.label, false, HostScreen.Top), SettingFixCopy.busy(pkg, player.label, true, HostScreen.Top))) {
            assertEquals(DialogButton.NotNow, ask.buttons[ask.index])
            assertEquals(ask.index, ask.safeIndex)
        }
    }

    @Test fun flycastNeedsALinkedBridgeAndOnlyGetsASaveTileForAnActionableSetting() {
        val flycast = SettingFix.Flycast
        val app = flycast.packages.single()
        val saves = PlayerSaveSetting("flycast", "Flycast", chosen = true, installed = true,
            packages = listOf(app), settingOnly = true)
        val wrong = FixStatus(FixState.Wrong, FixPhase.None, false)
        val linked = PickerModel(count = 1, rowsPerPage = 1, device = device?.copy(settingFixes = setOf(flycast.id)),
            playerSaves = listOf(saves), boardEmulators = setOf(saves.playerId), fixStatuses = mapOf(app to wrong))
        val unlinked = linked.copy(playerSaves = listOf(saves.copy(chosen = false)))
        assertTrue(emulatorShelf(unlinked).isEmpty())
        assertTrue(saveSetupTiles(unlinked, SaveSetupPage()).isEmpty())
        assertTrue(savesDueNotice(unlinked).isEmpty())

        val tile = savesDueNotice(linked).single()
        assertEquals(saves.playerId, tile.key)
        assertEquals(SetupStep.InApp(saves.playerId, InAppStep.Setup, flycast.option, false, app), tile.step)
        for (status in listOf(null, wrong.copy(busy = true), wrong.copy(state = FixState.Unknown),
            wrong.copy(state = FixState.Shadowed), wrong.copy(state = FixState.Missing), wrong.copy(state = FixState.Right))) {
            val model = linked.copy(fixStatuses = status?.let { mapOf(app to it) }.orEmpty())
            assertEquals(listOf(Row.SaveSetting(app)), emulatorShelf(model).single().rows)
            assertTrue(saveSetupTiles(model, SaveSetupPage()).isEmpty())
        }
    }

    @Test fun onlyKnownInstalledContainersOfferSetupAndDecliningLastsOneInstall() {
        for (container in SettingFix.entries.filter { it.container }) {
            val app = container.packages.first()
            val status = FixStatus(FixState.Wrong, FixPhase.None, false, stranded = true)
            val model = PickerModel(count = 1, rowsPerPage = 1, device = device?.copy(settingFixes = setOf(container.id)),
                fixStatuses = mapOf(app to status), playerSaves = listOf(player.copy(packages = listOf(app))))
            assertTrue(Row.SaveSetting(app) in emulatorShelf(model).single().rows)
            assertEquals(app, model.setupPackage(app, container))
            assertNull(model.copy(device = device).setupPackage(app, container))
            assertNull(model.copy(device = null).setupPackage(app, container))
            assertNull(model.copy(fixStatuses = mapOf(app to status.copy(busy = true))).setupPackage(app, container))
            val dialog = SettingFixCopy.dialog(app, "Emulator", container, status, HostScreen.Top)
            assertTrue(dialog.body.startsWith("Games in Emulator will stop seeing any progress ${container.oldSlot}."))
            assertTrue(dialog.body.contains("Restore original in Settings brings it back."))
            val later = SettingFixCopy.launchOffer("Emulator", container, HostScreen.Top)
            assertEquals(listOf(DialogButton.SetUpSaves, DialogButton.PlayWithoutSyncing), later.buttons)
            assertEquals(BACK_CLOSES, later.safeIndex)
            assertTrue(later.body.contains(container.option))
            assertEquals(listOf(DialogButton.ApplyFix, DialogButton.NotNow), dialog.buttons)
            assertEquals(DialogButton.NotNow, dialog.buttons[dialog.index])
            assertTrue(container.declinedFor(101, 101))
            assertFalse(container.declinedFor(102, 101))
        }
    }

    @Test fun aRightSettingDoesNotGiveAnUnfinishedPageAGreenCheck() {
        val base = PickerModel(count = 1, rowsPerPage = 1, device = device,
            fixStatuses = mapOf(pkg to FixStatus(FixState.Right, FixPhase.Kept, false)))
        fun healthy(entry: PlayerSaveSetting) = (rowControl(Row.SaveSetting(pkg),
            base.copy(playerSaves = listOf(entry))) as RowControl.Value).healthy
        assertFalse(healthy(player.copy(saveSyncSteps = "Choose a folder")))
        assertTrue(healthy(player.copy(location = LocationFact.Verified(FolderRef("root", "Saves"), Evidence(EvidenceKind.Config, "folder"), 1))))
    }

    @Test fun manualGuidanceSurvivesUnrelatedFoldersOverridesAndUnknowns() {
        val dolphin = SettingFix.Dolphin
        val app = dolphin.packages.single()
        fun model(state: FixState) = PickerModel(count = 1, rowsPerPage = 1,
            device = device?.copy(settingFixes = setOf(dolphin.id)),
            fixStatuses = mapOf(app to FixStatus(state, FixPhase.None, false)))
        val manual = SaveStatus.NotSyncing(spot = SpotIssue.CardNotFolder, detail = Copy.dolphinFolderCard)
        val shadow = model(FixState.Shadowed).settingGuidance(manual, app, null) as SaveStatus.NotSyncing
        assertTrue(shadow.detail!!.startsWith("A game has its own setting"))
        assertTrue(shadow.detail!!.contains(Copy.dolphinFolderCard))
        assertNull(shadow.settingPackage)
        assertEquals(manual, model(FixState.Unknown).settingGuidance(manual, app, null))
        val setup = model(FixState.Wrong).settingGuidance(manual, app, null) as SaveStatus.NotSyncing
        assertEquals(app, setup.settingPackage)
        assertEquals(dolphin.option, setup.detail)
        assertNull(SettingFixes.forCause(SaveProtectionCopy.dolphinCustomCardSteps))
        assertNull(SettingFixes.forCause("Choose a folder card for Slot 1"))
        assertEquals(SettingFix.Arms, SettingFixes.forCause("ARMSX2 may save this game to SLUS-12345.ps2"))
        val incident = SaveIncident("problem", IncidentKind.WrongFolder, "melonds", "melonDS", emptyList(),
            null, null, Evidence(EvidenceKind.Config, "test"), 0)
        assertNull(SettingFixes.forCause(incident))
        val page = SaveFixPage(incident.id, HostScreen.Top, null, settingPackage = SettingFix.Melon.packages.first())
        assertEquals("Foldcade can change this in melonDS for you:\n${SettingFix.Melon.option}",
            saveFixCard(incident.copy(besideGame = true), page).body)
        assertEquals(SettingFix.Melon, SettingFixes.forCause(incident.copy(besideGame = true)))
        assertEquals(SettingFix.Retro, SettingFixes.forCause(incident.copy(playerKey = "retroarch")))
        assertNull(SettingFixes.forCause(incident.copy(playerKey = "retroarch", kind = IncidentKind.LostAccess)))
    }

    @Test fun launchSettingsAreAdvertisedSeparatelyFromSaveSetup() {
        for (fix in SettingFix.entries.filter { it.launch }) {
            val pkg = fix.packages.single()
            assertEquals(emptyList<SettingFix>(), device.launchFixes(pkg))
            val ids = setOf(fix.id, SettingFix.Dolphin.id)
            val active = device!!.copy(settingFixes = ids)
            assertEquals(listOf(fix), active.launchFixes(pkg))
            assertEquals(if (fix == SettingFix.Analytics) SettingFix.Dolphin else null, active.settingFix(pkg))
            val status = FixStatus(FixState.Right, FixPhase.Applied, true)
            val model = PickerModel(count = 1, rowsPerPage = 4, device = active,
                fixStatuses = mapOf(fix.id to status),
                emulatorApps = listOf(EmulatorAppSetting(pkg, "Player")),
                pluginCatalogs = mapOf(pkg to PluginCatalogSetting(installed = true)))
            val row = Row.SaveSetting(pkg, fix)
            assertTrue(row in emulatorAppPageRows(pkg, model))
            assertFalse(row in emulatorAppPageRows(pkg, model.copy(device = device)))
            assertFalse(row in emulatorAppPageRows(pkg, model.copy(fixStatuses = emptyMap())))
            assertEquals(DialogButton.AskRestoreFix, LaunchFixCopy.dialog(pkg, "Player", fix, status, HostScreen.Top).buttons.first())
            assertFalse(DialogButton.AskRestoreFix in LaunchFixCopy.dialog(pkg, "Player", fix,
                status.copy(state = FixState.Wrong), HostScreen.Top).buttons)
            // The row names the emulator and shows a state, never an instruction.
            assertEquals(when (fix) {
                SettingFix.Analytics -> RowText("Player’s usage statistics", "Declined")
                SettingFix.HokkaidoDriver -> RowText("Player’s graphics driver", "Turnip")
                else -> RowText("Player’s update checks", "Off")
            }, rowText(row, model))
            assertEquals(fix to pkg, LaunchFixCopy.parse(LaunchFixCopy.subject(fix, pkg)))
            assertEquals("Restored", LaunchFixCopy.value(fix, status.copy(phase = FixPhase.Restored, canRestore = false)))
            assertEquals("Foldcade put back Player’s original setting and won’t change it again.",
                LaunchFixCopy.dialog(pkg, "Player", fix, status.copy(phase = FixPhase.Restored, canRestore = false), HostScreen.Top).body)
        }
    }

    @Test fun anEmulatorListsEachOfItsLaunchSettings() {
        val pkg = "dev.lichii.android"
        val fixes = listOf(SettingFix.HokkaidoUpdates, SettingFix.HokkaidoDriver)
        val active = device!!.copy(settingFixes = fixes.mapTo(mutableSetOf()) { it.id })
        assertEquals(fixes, active.launchFixes(pkg))
        assertNull(active.settingFix(pkg))
        val applied = FixStatus(FixState.Right, FixPhase.Applied, true)
        val model = PickerModel(count = 1, rowsPerPage = 4, device = active,
            fixStatuses = fixes.associate { it.id to applied },
            emulatorApps = listOf(EmulatorAppSetting(pkg, "Hokkaido")),
            pluginCatalogs = mapOf(pkg to PluginCatalogSetting(installed = true)))
        val rows = emulatorAppPageRows(pkg, model).filterIsInstance<Row.SaveSetting>()
        assertEquals(fixes, rows.map { it.launchFix })
        // A driver the player chose is never shown as Foldcade's: no row until Foldcade set it.
        val chosen = model.copy(fixStatuses = model.fixStatuses + (SettingFix.HokkaidoDriver.id to
            FixStatus(FixState.Shadowed, FixPhase.None, false)))
        assertEquals(listOf(SettingFix.HokkaidoUpdates),
            emulatorAppPageRows(pkg, chosen).filterIsInstance<Row.SaveSetting>().map { it.launchFix })
        // A deleted driver is never shown as Turnip. After Foldcade puts the setting back, the row reads Restored.
        val removed = FixStatus(FixState.Removed, FixPhase.Applied, true)
        assertFalse(removed.restore)
        assertEquals("", LaunchFixCopy.value(SettingFix.HokkaidoDriver, removed))
        assertEquals(listOf(SettingFix.HokkaidoUpdates), emulatorAppPageRows(pkg, model.copy(fixStatuses =
            model.fixStatuses + (SettingFix.HokkaidoDriver.id to removed))).filterIsInstance<Row.SaveSetting>().map { it.launchFix })
        val restored = FixStatus(FixState.Wrong, FixPhase.Restored, false)
        assertEquals("Restored", LaunchFixCopy.value(SettingFix.HokkaidoDriver, restored))
        assertEquals("Foldcade put back Hokkaido’s original setting and won’t change it again.",
            LaunchFixCopy.dialog(pkg, "Hokkaido", SettingFix.HokkaidoDriver, restored, HostScreen.Top).body)
        val dialog = LaunchFixCopy.dialog(pkg, "Hokkaido", SettingFix.HokkaidoDriver, applied, HostScreen.Top)
        assertEquals("Hokkaido’s graphics driver", dialog.title)
        assertEquals("Foldcade set Hokkaido to Turnip, a graphics driver Switch 2 games need on the Thor.",
            dialog.body)
        assertEquals("launch:hokkaido.gpuDriver/dev.lichii.android", dialog.subject)
        assertEquals("Put Hokkaido back on the Thor’s own driver? Switch 2 games may crash. Foldcade won’t change it again.",
            LaunchFixCopy.confirm(pkg, "Hokkaido", SettingFix.HokkaidoDriver, HostScreen.Top).body)
        assertNull(LaunchFixCopy.parse("launch:hokkaido.gpuDriver/dev.eden.eden_emulator"))
        assertNull(LaunchFixCopy.parse("launch:melonds.saveNotBesideRom/me.magnum.melonds"))
        assertNull(LaunchFixCopy.parse("launch:hokkaido.gpuDriver"))
    }

    @Test fun updateChecksStillOnBecauseTheEmulatorWasRunningSaySoOnItsPage() {
        val pkg = "dev.igawa6.edenduo"
        val fix = SettingFix.EdenDuoUpdates
        val active = device!!.copy(settingFixes = setOf(fix.id))
        val waiting = FixStatus(FixState.Wrong, FixPhase.None, false, busy = true)
        val model = PickerModel(count = 1, rowsPerPage = 4, device = active,
            fixStatuses = mapOf(fix.id to waiting),
            emulatorApps = listOf(EmulatorAppSetting(pkg, "Eden Duo")),
            pluginCatalogs = mapOf(pkg to PluginCatalogSetting(installed = true)))
        val row = Row.SaveSetting(pkg, fix)
        // The switch above would otherwise imply the checks are off.
        assertTrue(row in emulatorAppPageRows(pkg, model))
        assertEquals(RowText("Eden Duo’s update checks", "On"), rowText(row, model))
        val notice = LaunchFixCopy.dialog(pkg, "Eden Duo", fix, waiting, HostScreen.Top)
        assertEquals("Eden Duo is still running, so its update checks are still on. Foldcade turns them off the next time it finds Eden Duo closed.", notice.body)
        assertEquals(listOf(DialogButton.Ok), notice.buttons)
        // Not yet tried, or done: no claim either way, and no row until Foldcade changed something.
        for (status in listOf(waiting.copy(busy = false), FixStatus(FixState.Right, FixPhase.Kept, false, busy = true))) {
            assertFalse(LaunchFixCopy.waiting(fix, status))
            assertFalse(row in emulatorAppPageRows(pkg, model.copy(fixStatuses = mapOf(fix.id to status))))
        }
        // A setting the player put back, or one already right, is never owed again, even with a stale busy flag.
        val restored = FixStatus(FixState.Wrong, FixPhase.Restored, false, busy = true)
        assertFalse(LaunchFixCopy.waiting(fix, restored))
        assertFalse(LaunchFixCopy.owed(fix, restored, restored, autoUpdate = true))
        assertFalse(LaunchFixCopy.owed(fix, FixStatus(FixState.Right, FixPhase.Applied, true), waiting, autoUpdate = true))
        assertFalse(LaunchFixCopy.owed(fix, FixStatus(FixState.Unknown, FixPhase.None, false), waiting, autoUpdate = true))
        // Still waiting, or never set while Foldcade updates it: owed.
        val fresh = waiting.copy(busy = false)
        assertTrue(LaunchFixCopy.owed(fix, fresh, waiting, autoUpdate = false))
        assertTrue(LaunchFixCopy.owed(fix, fresh, null, autoUpdate = true))
        assertFalse(LaunchFixCopy.owed(fix, fresh, null, autoUpdate = false))
        assertFalse(LaunchFixCopy.owed(fix, fresh.copy(phase = FixPhase.Kept), null, autoUpdate = true))
        assertFalse(LaunchFixCopy.owed(SettingFix.HokkaidoDriver, fresh, waiting, autoUpdate = true))
        // Only update checks wait like this.
        assertFalse(LaunchFixCopy.waiting(SettingFix.Analytics, waiting))
        assertFalse(LaunchFixCopy.waiting(SettingFix.HokkaidoDriver, waiting))
        assertEquals(listOf(SettingFix.EdenDuoUpdates, SettingFix.EdenUpdates, SettingFix.HokkaidoUpdates, SettingFix.PspUpdates),
            SettingFix.entries.filter { it.updates })
    }
}
