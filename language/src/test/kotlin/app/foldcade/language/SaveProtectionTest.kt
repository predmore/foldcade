package app.foldcade.language

import org.junit.Assert.*
import org.junit.Test

class SaveProtectionTest {
    @Test fun duoOffersPrivateStorageOnlyWithTheBridge() {
        val manual = requireNotNull(SaveProtectionCopy.locationSteps("ppsspp-duo.psp"))
        assertTrue("Duo/PSP" in manual && "Skip for now" !in manual)
        val automatic = requireNotNull(SaveProtectionCopy.locationSteps("ppsspp-duo.psp", privateStick = true))
        assertTrue("Skip for now" in automatic && "Use App Private Data" in automatic)
        assertEquals(SaveProtectionCopy.locationSteps("ppsspp.psp"), SaveProtectionCopy.locationSteps("ppsspp.psp", privateStick = true))
        assertEquals("PPSSPP already uses this folder. In PPSSPP Duo, choose a different Memory Stick folder, then choose that folder here.",
            SaveProtectionCopy.otherMemoryStick("PPSSPP", "PPSSPP Duo"))
    }

    @Test fun aFolderFoldcadeThorLinksHasNothingToChoose() {
        val duo = PlayerSaveSetting("ppsspp-duo.psp", "PPSSPP Duo", true, installed = true, thorLinked = true)
        val notice = requireNotNull(linkedFolderNotice(duo, HostScreen.Top))
        assertEquals("Save folder", notice.title)
        assertEquals("Foldcade Thor links PPSSPP Duo’s own save folder, so there’s nothing to choose.", notice.body)
        assertEquals(listOf(DialogButton.Ok), notice.buttons)
        // A folder the player chose keeps the picker, and a problem still opens its fix.
        assertNull(linkedFolderNotice(duo.copy(thorLinked = false), HostScreen.Top))
        assertNull(linkedFolderNotice(duo.copy(incident = incident), HostScreen.Top))
        // The row itself still reads as linked.
        val model = PickerModel(1, 1, playerSaves = listOf(duo))
        assertEquals("Linked by Foldcade Thor", settingsRowCaption(Row.PlayerSave(duo.playerId), model))
    }

    @Test fun contentSaveChecksAndTheGuidedFixDescribeOnlyTheObservedWrite() {
        for ((key, player, menu) in listOf(Triple("melonds", "melonDS", "Save next to ROM file: Off"),
            Triple("gbc-emu", "GBC.emu", "Options › File Paths › Saves › Select Folder"))) {
            val bound = FolderRef("primary:saves/QA", "saves/QA")
            val live = FolderRef("primary:ROMs/QA", "ROMs/QA")
            val incident = SaveIncident("WrongFolder:$key:game", IncidentKind.WrongFolder, key, player,
                listOf("game"), bound, live, Evidence(EvidenceKind.SessionWrite, "Game saved beside the ROM."), 100,
                besideGame = true)
            val page = SaveFixPage(incident.id, HostScreen.Bottom, SaveProtectionCopy.besideLocationSteps(incident), game = "Game", hasRommDestination = true)
            assertEquals(SaveProtectionCopy.savedBesideRom, saveCheckState(incident))
            assertTrue(saveProtectionDialog(incident, HostScreen.Bottom).body.contains("$player saved beside a ROM."))
            assertNull(saveFixTarget(incident))
            assertEquals(listOf(SaveFixAction.OpenEmulator, SaveFixAction.ChooseFolder), saveFixActions(incident, page))
            assertTrue(saveFixCard(incident, page).body.contains(menu))
            assertTrue(saveFixCard(incident, page).body.contains(bound.label))
            assertEquals("Choose saves/QA, then tap Use this folder › Allow.", saveFixCard(incident, page).detail)
            val done = incident.copy(repair = RepairState.Done, automaticDone = true, besideSource = BesideSaveSource.Progress)
            assertEquals(listOf(SaveFixAction.ChooseSave), saveFixActions(done, page))
            assertEquals("Your RomM save is back in saves/QA. The save from beside the ROM is in Y › Saves under Backups.", saveFixCard(done, page).body)
            assertEquals(saveFixCard(done, page).body, saveFixRestoredCopy(done, bound.label))
            assertEquals("Your RomM save is back in saves/QA.", saveFixCard(done.copy(besideSource = BesideSaveSource.Blank), page).body)
            val noHead = done.copy(automaticDone = false, kept = listOf("1"))
            assertEquals("Folder set. The save from beside the ROM is in Y › Saves under Backups.", saveFixCard(noHead, page).body)
            val localDone = done.copy(automaticDone = false, staged = listOf("file:///save"), besideSource = BesideSaveSource.Progress)
            val localPage = page.copy(hasRommDestination = false,
                stagedDestinations = mapOf(localDone.staged.single() to SaveFixCopyDestination.Device))
            assertEquals("Folder set. Your save beside the ROM is still there. Move it into saves/QA to keep playing it.", saveFixCard(localDone, localPage).body)
            assertEquals(SaveProtectionCopy.guidedDoneLocal, saveFixCard(localDone.copy(besideSource = BesideSaveSource.Missing), localPage).body)
            val setting = PlayerSaveSetting(key, player, chosen = true, location = LocationFact.Bound(bound, configUnavailable = true))
            val model = PickerModel(count = 0, rowsPerPage = 1, playerSaves = listOf(setting))
            assertEquals("Can’t read config", rowText(Row.SaveCheck(key), model).value)
        }
        val ask = saveFolderDialog(HostScreen.Bottom, syncs = true, playerName = "GBC.emu", inApp = SaveProtectionCopy.gbcPickInApp)
        assertEquals(SaveProtectionCopy.gbcPickInApp, ask.body)
    }

    @Test fun retroArchSettingsExplainsAnInaccessibleConfigUntilASaveWriteVerifiesTheFolder() {
        val id = "retroarch.game-boy-advance"
        val root = FolderRef("primary:RetroArch/saves", "RetroArch/saves")
        val setting = PlayerSaveSetting(id, "RetroArch", chosen = true, location = LocationFact.Bound(root, configUnavailable = true))
        val model = PickerModel(count = 0, rowsPerPage = 1, playerSaves = listOf(setting))
        assertEquals("Can’t read config", rowText(Row.SaveCheck(id), model).value)
        val checked = setting.copy(location = LocationFact.Verified(root, Evidence(EvidenceKind.SessionWrite, "Game saved there"), System.currentTimeMillis()))
        assertTrue(rowText(Row.SaveCheck(id), model.copy(playerSaves = listOf(checked))).value.orEmpty().startsWith("Checked "))
    }

    @Test fun settingsLetsBesideRepairsChangeTheWatchedFolderAndKeepsOtherRepairsGuided() {
        fun select(row: Row, problem: SaveIncident): Effect? {
            val setting = PlayerSaveSetting(problem.playerKey, problem.playerName, chosen = true, installed = true, incident = problem)
            val model = PickerModel(1, 1, playerSaves = listOf(setting), boardEmulators = setOf(setting.playerId))
            return reduce(model.onSetting(row), Meaning.Activate).second
        }
        for ((key, name) in listOf("melonds" to "melonDS", "nes-emu.nes" to "NES.emu")) {
            val beside = incident.copy(id = "WrongFolder:$key:game", playerKey = key, playerName = name, besideGame = true)
            assertEquals(Effect.ChoosePlayerSave(key), select(Row.PlayerSave(key), beside))
            assertEquals(Effect.OpenSaveFix(beside.id), select(Row.SaveCheck(key), beside))
            assertEquals(Effect.OpenSaveFix(beside.id), select(Row.PlayerSave(key), beside.copy(besideGame = false)))
        }
        assertEquals(Effect.OpenSaveFix(incident.id), select(Row.PlayerSave("azahar"), incident))
    }

    private val root = FolderRef("primary:saves/Azahar", "saves/Azahar")
    private val live = FolderRef("primary:Azahar", "Azahar")
    private val evidence = Evidence(EvidenceKind.FreshLog, "Azahar’s log")
    private val incident = SaveIncident("WrongFolder:azahar", IncidentKind.WrongFolder, "azahar", "Azahar", emptyList(), root, live, evidence, 20)
    private val verified = LocationFact.Verified(root, evidence, 20)
    private val facts = SaveFacts(SaveKeeper.Emulator("Azahar"), verified, SpotFact.Resolved, OffDeviceFact.OnRomm(10), null, emptyList(), true)

    @Test fun fullPrecedenceTable() {
        assertEquals(SaveStatus.Problem(incident), deriveSaveStatus(facts.copy(incidents = listOf(incident), waitingSinceMillis = 1)))
        assertTrue(deriveSaveStatus(facts.copy(location = LocationFact.Mismatch(root, live, evidence, 20))) is SaveStatus.Problem)
        for (why in listOf(NoDestinationWhy.SignedOut, NoDestinationWhy.ServerTooOld)) {
            assertEquals(SaveStatus.NotSyncing(destination = why), deriveSaveStatus(facts.copy(location = LocationFact.Missing(SaveIssue.NoFolder), offDevice = OffDeviceFact.NoDestination(why))))
        }
        assertEquals(SaveStatus.NotSyncing(SaveIssue.LostAccess), deriveSaveStatus(facts.copy(location = LocationFact.Missing(SaveIssue.LostAccess), waitingSinceMillis = 1)))
        assertEquals(SaveStatus.NotSyncing(spot = SpotIssue.NoTitleId), deriveSaveStatus(facts.copy(spot = SpotFact.Unresolved(SpotIssue.NoTitleId))))
        assertEquals(SaveStatus.Waiting(1), deriveSaveStatus(facts.copy(waitingSinceMillis = 1)))
        for (why in listOf(NoDestinationWhy.NotOnRomm, NoDestinationWhy.PlayerCantSync)) {
            assertTrue(deriveSaveStatus(facts.copy(offDevice = OffDeviceFact.NoDestination(why))) is SaveStatus.DeviceOnly)
        }
        val keepers = listOf(SaveKeeper.Partner("DroidDeck", "Steam Cloud") to UnconfirmedWhy.PartnerCloud,
            SaveKeeper.HostComputer to UnconfirmedWhy.HostComputer, SaveKeeper.App to UnconfirmedWhy.AppKeepsSaves, SaveKeeper.NoPlayer to UnconfirmedWhy.NoPlayer)
        for ((keeper, why) in keepers) {
            assertEquals(why, (deriveSaveStatus(facts.copy(keeper = keeper)) as SaveStatus.Unconfirmed).why)
            assertEquals(SaveStatus.Waiting(1), deriveSaveStatus(facts.copy(keeper = keeper, waitingSinceMillis = 1)))
        }
        assertEquals(SaveStatus.Unconfirmed(UnconfirmedWhy.FolderNotChecked), deriveSaveStatus(facts.copy(location = LocationFact.Bound(root))))
        assertEquals(SaveStatus.Unconfirmed(UnconfirmedWhy.GameNotChecked), deriveSaveStatus(facts.copy(spot = SpotFact.Unchecked)))
        assertEquals(SaveStatus.Unconfirmed(UnconfirmedWhy.RommUnreachable, 10), deriveSaveStatus(facts.copy(offDevice = OffDeviceFact.Unreachable(10))))
        assertEquals(SaveStatus.NothingYet, deriveSaveStatus(facts.copy(offDevice = OffDeviceFact.NothingYet)))
        assertEquals(SaveStatus.Protected(10, 20), deriveSaveStatus(facts))
        assertEquals(SaveStatus.Protected(10, 20), deriveSaveStatus(facts.copy(incidents = listOf(incident.copy(repair = RepairState.Done)))))
        assertEquals(SaveStatus.Unconfirmed(UnconfirmedWhy.RommCopyUnconfirmed),
            deriveSaveStatus(facts.copy(offDevice = OffDeviceFact.Unknown)))
    }

    @Test fun noProtectedWithoutVerifiedAndOnRomm() {
        val locations = listOf(LocationFact.NotApplicable, LocationFact.Missing(SaveIssue.NoFolder), LocationFact.Bound(root), verified,
            LocationFact.Mismatch(root, live, evidence, 20))
        val destinations = listOf(OffDeviceFact.OnRomm(null), OffDeviceFact.OnRomm(10), OffDeviceFact.NothingYet,
            OffDeviceFact.NoDestination(NoDestinationWhy.NotOnRomm), OffDeviceFact.NoDestination(NoDestinationWhy.SignedOut),
            OffDeviceFact.Unreachable(null), OffDeviceFact.PartnerUnknown("Steam"), OffDeviceFact.Unknown)
        for (location in locations) for (destination in destinations) for (spot in listOf(SpotFact.Unchecked, SpotFact.Resolved, SpotFact.Unresolved(SpotIssue.Unreadable))) {
            val status = deriveSaveStatus(facts.copy(location = location, offDevice = destination, spot = spot))
            assertEquals(location is LocationFact.Verified && destination is OffDeviceFact.OnRomm && spot == SpotFact.Resolved, status is SaveStatus.Protected)
        }
    }

    @Test fun badgesAndCopyTellTheTruth() {
        assertFalse(SaveStatus.Unconfirmed(UnconfirmedWhy.FolderNotChecked).needsAttention)
        assertFalse(SaveStatus.DeviceOnly(NoDestinationWhy.NotOnRomm).needsAttention)
        assertTrue(SaveStatus.DeviceOnly(NoDestinationWhy.NotOnRomm, playedHere = true).needsAttention)
        assertEquals("Save folder not checked yet", saveStatusLine(SaveStatus.Unconfirmed(UnconfirmedWhy.FolderNotChecked)))
        assertEquals("Saves in Steam Cloud · not confirmed", saveStatusLine(SaveStatus.Unconfirmed(UnconfirmedWhy.PartnerCloud, keeper = SaveKeeper.Partner("DroidDeck", "Steam Cloud"))))
        assertEquals("Saved to RomM", saveStatusLine(SaveStatus.Protected(null, 20)))
        assertFalse(SaveProtectionCopy.body(incident).contains("safe"))
        assertTrue(SaveProtectionCopy.body(incident, hasVersions = true).contains("Your saves on RomM are safe."))
        assertEquals("Play anyway", dialogButtonLabel(DialogButton.PlayWithoutSyncing))
    }

    @Test fun attentionLeadsButTransferProgressStillShows() {
        val fault = SaveStatus.NotSyncing(SaveIssue.NoFolder)
        val waiting = SaveStatus.Waiting(1)
        assertTrue(saveHealthLeads(fault, TileActivity.Syncing))
        assertNull(heroActivityLine(fault, TileActivity.Syncing))
        assertFalse(saveHealthLeads(waiting, TileActivity.Syncing))
        assertEquals(Copy.syncingSaves, heroActivityLine(waiting, TileActivity.Syncing))
        assertTrue(saveHealthLeads(fault, TileActivity.Downloading(.5f)))
        assertTrue(saveHealthLeads(SaveStatus.Unconfirmed(UnconfirmedWhy.NoPlayer), null))
        val hero = HeroSubject.Item(HeroItem("game", "Game", "Nintendo 3DS"))
        val problem = SaveStatus.Problem(incident)
        val afterSync = heroFactText(hero, problem, TileActivity.Synced(SyncMark.Synced, 10_000)).text
        assertTrue(afterSync.startsWith(SaveProtectionCopy.title(incident)))
        assertFalse(afterSync.contains(Copy.savesSynced))
    }

    @Test fun syncCompletionCannotMakeAnEmptyOrUncheckedSlotLookSaved() {
        val hero = HeroSubject.Item(HeroItem("game", "Game", "PlayStation"))
        val synced = TileActivity.Synced(SyncMark.Synced, 10_000)
        assertTrue(heroFactText(hero, SaveStatus.NothingYet, synced).text.startsWith("No saves yet"))
        val unchecked = SaveStatus.Unconfirmed(UnconfirmedWhy.FolderNotChecked)
        assertTrue(heroFactText(hero, unchecked, synced).text.startsWith("Save folder not checked yet"))
        assertEquals(Copy.savesSynced, heroActivityLine(SaveStatus.Protected(now, now), synced))
    }

    @Test fun anUnknownLiveRootDescribesTheLastSessionWithoutClaimingAPermanentMove() {
        val bound = root.copy(identity = "primary:Azahar", label = "Azahar")
        val unknown = incident.copy(bound = bound, live = null)
        val opening = "Azahar didn’t use the folder Azahar last time you played."
        val action = "Fix it first, or this session’s progress isn’t protected."
        assertEquals("Azahar is saving somewhere else", SaveProtectionCopy.title(unknown))
        assertEquals("$opening $action", SaveProtectionCopy.body(unknown, stop = true))
        assertEquals("$opening ${SaveProtectionCopy.safeOnRomm(10, false)} $action", SaveProtectionCopy.body(unknown, 10, stop = true))
        assertEquals("$opening Your saves on RomM are safe. $action", SaveProtectionCopy.body(unknown, hasVersions = true, stop = true))
        assertEquals("$opening Fix it before you play.", SaveProtectionCopy.body(unknown))
        assertEquals("Azahar didn’t use this folder last time you played.", SaveProtectionCopy.unchangedLog("Azahar"))
        // An incident saved by the previous build gets the same Check/Fix detail without a migration.
        assertEquals("Azahar didn’t use this folder last time you played.",
            SaveProtectionCopy.incidentDetail(unknown.copy(evidence = evidence.copy(detail = "log/azahar_log.txt did not advance after launch"))))
        assertEquals(evidence.detail, SaveProtectionCopy.incidentDetail(incident))
    }

    @Test fun folderSetHasNoCheckAndAnIncidentReturnsToTheSetupCount() {
        val setting = PlayerSaveSetting("azahar", "Azahar", true, installed = true, location = LocationFact.Bound(root))
        val model = PickerModel(1, 1, playerSaves = listOf(setting), boardEmulators = setOf("azahar"))
        val tile = Row.SettingsTile(SettingsInner.Emulator("azahar"))
        assertNull(settingsTileStatus(tile, model))
        assertEquals(SetupStatus.FolderSet, setupStatus(saveSetupTiles(model, SaveSetupPage()).single(), SaveSetupPage()))
        val checked = model.copy(playerSaves = listOf(setting.copy(location = verified)))
        assertEquals(TileStatus.Fine, settingsTileStatus(tile, checked))
        val broken = checked.copy(playerSaves = listOf(setting.copy(location = verified, incident = incident)), saveIncidents = listOf(incident))
        assertEquals(TileStatus.Attention, settingsTileStatus(tile, broken))
        assertEquals(1, savesDue(broken).size)
        assertEquals(SetupStep.Fix(incident.id), savesDue(broken).single().step)
        // The folder row names the folder and the Check row what was found, so "Wrong folder" isn't said twice.
        assertEquals(root.label, rowText(Row.PlayerSave("azahar"), broken).value)
        assertEquals("Saving in ${incident.live!!.label}", rowText(Row.SaveCheck("azahar"), broken).value)
        val fix = broken.copy(saveFix = SaveFixPage(incident.id, HostScreen.Bottom, null))
        assertEquals(Effect.PickFixFolder(incident.id), reduce(fix, Meaning.Activate).second)
        assertNull(reduce(fix, Meaning.Activate, repeatCount = 1).second)
        assertEquals(Effect.CancelSaveFix, reduce(fix, Meaning.Back).second)
        assertNull(reduce(fix, Meaning.Options).second)
        val maybe = incident.copy(kind = IncidentKind.MaybeWrongFolder)
        assertEquals(Effect.ConfirmSaveLocation(incident.id), reduce(fix.copy(saveIncidents = listOf(maybe)), Meaning.Options).second)
    }

    private val zone = java.time.ZoneId.of("UTC")
    private val now = java.time.ZonedDateTime.of(2026, 11, 24, 15, 0, 0, 0, zone).toInstant().toEpochMilli()
    private fun at(day: Int, hour: Int, minute: Int, year: Int = 2026, month: Int = 11) =
        java.time.ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()
    private val clock24 = DateStyle(is24Hour = true)

    @Test fun oneDateFormatForEverySaveSurface() {
        assertEquals("Today, 13:37", saveWhen(at(24, 13, 37), now, clock24, zone))
        assertEquals("Yesterday, 13:37", saveWhen(at(23, 13, 37), now, clock24, zone))
        assertEquals("Nov 22, 13:37", saveWhen(at(22, 13, 37), now, clock24, zone))
        assertEquals("Dec 30, 2025, 13:37", saveWhen(at(30, 13, 37, 2025, 12), now, clock24, zone))
        assertEquals("today, 13:37", saveWhen(at(24, 13, 37), now, clock24, zone, inSentence = true))
    }

    @Test fun receiptLinesReadPlainly() {
        assertEquals("Saved to RomM today", saveStatusLine(SaveStatus.Protected(now - 60_000, 20), now))
        assertEquals("Saved to RomM yesterday", saveStatusLine(SaveStatus.Protected(now - 86_400_000, 20), now))
        assertEquals("Saved to RomM 3 days ago", saveStatusLine(SaveStatus.Protected(now - 3 * 86_400_000L, 20), now))
        assertEquals("Can’t reach RomM · last saved today", saveStatusLine(SaveStatus.Unconfirmed(UnconfirmedWhy.RommUnreachable, now - 60_000), now))
        assertEquals("Can’t reach RomM", saveStatusLine(SaveStatus.Unconfirmed(UnconfirmedWhy.RommUnreachable), now))
    }

    @Test fun aKnownLiveFolderIsCalledAFolderAndOnlyTheStopNamesTheCost() {
        val known = incident.copy(bound = live, live = FolderRef("primary:AzaharQA", "AzaharQA"))
        val opening = "Azahar now saves in AzaharQA instead of the Azahar folder."
        assertEquals("$opening Fix it first, or this session’s progress isn’t protected.", SaveProtectionCopy.body(known, stop = true))
        assertEquals("$opening Fix it before you play.", SaveProtectionCopy.body(known))
        val stop = saveProtectionDialog(known, HostScreen.Bottom, at(24, 13, 37), now = now, style = clock24)
        assertTrue(stop.body, stop.body.contains("Your save on RomM is safe, from ${saveWhen(at(24, 13, 37), now, clock24, inSentence = true)}."))
        assertTrue(stop.body.endsWith("this session’s progress isn’t protected."))
    }

    @Test fun r1IncidentBodiesLeadWithTheProblemAndKeepTheActionShort() {
        val known = incident.copy(bound = live, live = FolderRef("primary:AzaharQA", "AzaharQA"))
        val cases = listOf(
            known to "Saving in AzaharQA. Fix it before you play.",
            known.copy(live = null) to "Not saving in Azahar. Fix it before you play.",
            known.copy(kind = IncidentKind.LostAccess, live = null) to "Allow its folder again before you play.",
            known.copy(kind = IncidentKind.FolderEmptied, live = null) to "Its saves are gone. Put them back before you play.",
            known.copy(kind = IncidentKind.MaybeWrongFolder, live = null) to "May be saving elsewhere. Check before you play.",
            known.copy(kind = IncidentKind.MaybeNewSave) to "Two saves. Choose which to play.",
        )
        for ((problem, expected) in cases) {
            val body = SaveProtectionCopy.noticeBody(problem)
            assertEquals(expected, body)
            assertTrue(body, body.length <= 50)
            assertFalse(body.contains('\n'))
            assertFalse(body.contains("RomM")) // A folder-wide notice has no game receipt.
        }
    }

    @Test fun r1CardMismatchNamesTheCardAndKeepsTheActionVisible() {
        val card = "SLUS-00067_1.mcd"
        val mismatch = incident.copy(kind = IncidentKind.MaybeNewSave, live = FolderRef("card", card),
            evidence = Evidence(EvidenceKind.HostedOpen, "DuckStation opened $card."))
        assertEquals("Using SLUS-00067_1.mcd. Check before you play.", SaveProtectionCopy.noticeBody(mismatch))
        val long = SaveProtectionCopy.noticeBody(mismatch.copy(live = FolderRef("card", "Castlevania - Symphony of the Night (USA)_1.mcd")))
        assertTrue(long, long.length <= 50)
        assertTrue(long, long.startsWith("Using Castlevania"))
        assertTrue(long, long.endsWith("… Check before you play."))
    }

    @Test fun duckStationSilenceExplainsTheFolderAndCanBeDismissed() {
        val silence = incident.copy(kind = IncidentKind.MaybeWrongFolder, playerName = "DuckStation", live = null,
            evidence = Evidence(EvidenceKind.HostedOpen, SaveProtectionCopy.noHostedCard))
        assertFalse(silence.blocksLaunch)
        assertEquals("DuckStation may be saving somewhere else", SaveProtectionCopy.title(silence))
        assertTrue(SaveProtectionCopy.body(silence).contains("didn’t open a memory card from Foldcade’s folder"))
        assertTrue(SaveProtectionCopy.body(silence).contains("Folders › Memory Cards and choose Foldcade"))
        val page = SaveFixPage(silence.id, HostScreen.Bottom, null, playerManagesFolder = true)
        val model = PickerModel(1, 1, saveIncidents = listOf(silence))
        assertEquals(Effect.ConfirmSaveLocation(silence.id), applySaveFix(model, page, Meaning.Options, 0).second)
    }

    @Test fun configAccessIsShownSeparatelyFromHostedProof() {
        val setting = PlayerSaveSetting("duckstation", "DuckStation", false, hostedInUse = true, installed = true,
            location = verified, saveConfigReadable = false)
        val model = PickerModel(1, 1, playerSaves = listOf(setting))
        val row = Row.SaveConfig("duckstation")
        assertTrue(row in emulatorShelf(model).single().rows)
        assertEquals("Can’t read config", rowText(row, model).value)
        assertTrue(rowText(Row.SaveCheck("duckstation"), model).value.orEmpty().startsWith("Checked"))
        assertEquals("Readable", rowText(row, model.copy(playerSaves = listOf(setting.copy(saveConfigReadable = true)))).value)
    }

    @Test fun checkDetailSaysTheEvidenceInWords() {
        val checked = at(24, 13, 27)
        val whenText = saveWhen(checked, now, clock24, inSentence = true)
        assertEquals("Azahar used this folder $whenText.",
            SaveProtectionCopy.checkDetail(LocationFact.Verified(live, Evidence(EvidenceKind.FreshLog, "log/azahar_log.txt in Azahar"), checked), "Azahar", now, clock24))
        assertEquals("Azahar saved here $whenText.",
            SaveProtectionCopy.checkDetail(LocationFact.Verified(live, Evidence(EvidenceKind.SessionWrite, "Picross saved there"), checked), "Azahar", now, clock24))
        assertEquals("Eden’s own folder.",
            SaveProtectionCopy.checkDetail(LocationFact.Verified(live, Evidence(EvidenceKind.OwnProvider, ""), checked), "Eden", now, clock24))
        // A setting that names the folder is no use of it, so the time Foldcade read it isn't shown as one.
        assertEquals("RetroArch is set to use this folder.",
            SaveProtectionCopy.checkDetail(LocationFact.Verified(live, Evidence(EvidenceKind.Config, "com.retroarch holds saves"), checked), "RetroArch", now, clock24))
        assertEquals("PPSSPP Duo is set to use this folder.",
            SaveProtectionCopy.checkDetail(LocationFact.Verified(live, Evidence(EvidenceKind.Config, "Memory Stick folder"), now), "PPSSPP Duo", now, clock24))
        assertEquals("DuckStation used this folder $whenText.",
            SaveProtectionCopy.checkDetail(LocationFact.Verified(live, Evidence(EvidenceKind.HostedOpen, "card.mcd"), checked), "DuckStation", now, clock24))
    }

    @Test fun settingsRowsDuringAnIncidentAndBeforeACheck() {
        val bound = FolderRef("primary:Azahar", "Azahar")
        val open = incident.copy(bound = bound, live = FolderRef("primary:AzaharQA", "AzaharQA"))
        val setting = PlayerSaveSetting("azahar", "Azahar", true, installed = true, location = LocationFact.Bound(bound), incident = open)
        val model = PickerModel(1, 1, playerSaves = listOf(setting), boardEmulators = setOf("azahar"))
        val folder = rowControl(Row.PlayerSave("azahar"), model) as RowControl.Value
        assertEquals("Azahar", folder.text)
        assertTrue(folder.attention)
        assertFalse(folder.healthy)
        val check = rowControl(Row.SaveCheck("azahar"), model) as RowControl.Value
        assertEquals("Saving in AzaharQA", check.text)
        assertTrue(check.attention)
        assertEquals("Not saving here", rowText(Row.SaveCheck("azahar"), model.copy(playerSaves = listOf(setting.copy(incident = open.copy(live = null))))).value)
        // Bound but unchecked: the folder's name, no check, and never "Folder set" on this page.
        val unchecked = model.copy(playerSaves = listOf(setting.copy(incident = null, location = LocationFact.Bound(FolderRef("primary:MD.emu", "MD.emu")))))
        val quiet = rowControl(Row.PlayerSave("azahar"), unchecked) as RowControl.Value
        assertEquals("MD.emu", quiet.text)
        assertFalse(quiet.healthy)
        assertFalse(quiet.attention)
    }

    @Test fun theCheckRowWaitsForABoundFolder() {
        fun rows(setting: PlayerSaveSetting) = emulatorShelf(PickerModel(1, 1, playerSaves = listOf(setting))).single().rows
        val unset = PlayerSaveSetting("armsx2", "ARMSX2", false, installed = true)
        assertFalse(rows(unset).contains(Row.SaveCheck("armsx2")))
        assertTrue(rows(unset.copy(chosen = true, location = LocationFact.Bound(root))).contains(Row.SaveCheck("armsx2")))
    }

    @Test fun r1SetupCountLeavesIncidentsToTheirOwnNotice() {
        val open = incident.copy(playerKey = "azahar")
        val broken = PlayerSaveSetting("azahar", "Azahar", true, installed = true, location = verified, incident = open)
        val unset = PlayerSaveSetting("melonds", "melonDS", false, installed = true)
        val model = PickerModel(1, 1, playerSaves = listOf(broken, unset), boardEmulators = setOf("azahar", "melonds"), saveIncidents = listOf(open))
        assertEquals(setOf("azahar", "melonds"), savesDue(model).map { it.key }.toSet())
        assertEquals(listOf("melonds"), savesDueNotice(model).map { it.key })
    }

    @Test fun theFixPageAsksForOneThingAtATime() {
        val known = incident.copy(bound = live, live = FolderRef("primary:AzaharQA", "AzaharQA"))
        val page = SaveFixPage(known.id, HostScreen.Bottom, SaveProtectionCopy.locationSteps("azahar"), playerId = "azahar")
        // A known folder: one button, straight to the picker there. No emulator steps, no Auto-find.
        assertEquals(listOf(SaveFixAction.ChooseFolder), saveFixActions(known, page))
        assertEquals(SaveFixCard("Choose AzaharQA, then tap Use this folder › Allow.", null), saveFixCard(known, page))
        // Unknown: the emulator's own steps, and Open Azahar first.
        val unknown = known.copy(live = null)
        assertEquals(listOf(SaveFixAction.OpenEmulator, SaveFixAction.ChooseFolder), saveFixActions(unknown, page))
        assertTrue(saveFixCard(unknown, page).body.contains("Select User Folder"))
        assertEquals(SaveProtectionCopy.thenChoose, saveFixCard(unknown, page).detail)
        val model = PickerModel(1, 1, saveIncidents = listOf(unknown), saveFix = page)
        assertEquals(Effect.OpenPlayer("azahar"), applySaveFix(model, page, Meaning.Activate, 0).second)
        val right = applySaveFix(model, page, Meaning.MoveRight, 0).first.saveFix!!
        assertEquals(Effect.PickFixFolder(unknown.id), applySaveFix(model, right, Meaning.Activate, 0).second)
        assertEquals(1, applySaveFix(model, right, Meaning.MoveRight, 0).first.saveFix!!.index)
        // Lost access already knows its folder.
        val lost = known.copy(kind = IncidentKind.LostAccess, live = null)
        assertEquals(live, saveFixTarget(lost))
        assertEquals(listOf(SaveFixAction.ChooseFolder), saveFixActions(lost, page))
    }

    @Test fun theFinishedFixPageOpensSavesOnlyWhenItCan() {
        val done = incident.copy(repair = RepairState.Done)
        val online = SaveFixPage(done.id, HostScreen.Bottom, null, game = "Picross 3D: Round 2", hasRommDestination = true)
        assertEquals(listOf(SaveFixAction.ChooseSave), saveFixActions(done, online))
        assertEquals("Choose save", saveFixLabel(SaveFixAction.ChooseSave, done))
        assertEquals(SaveProtectionCopy.guidedDone, saveFixCard(done, online).body)
        val model = PickerModel(1, 1, saveIncidents = listOf(done), saveFix = online)
        assertEquals(Effect.FinishSaveFix(done.id), applySaveFix(model, online, Meaning.Activate, 0).second)
        val offline = online.copy(offline = true)
        assertEquals(listOf(SaveFixAction.Close), saveFixActions(done, offline))
        assertEquals("Folder set. Join Wi-Fi, then choose your save in Y › Saves.", saveFixCard(done, offline).body)
        assertEquals(Effect.FinishSaveFix(done.id, openSaves = false), applySaveFix(model, offline, Meaning.Activate, 0).second)
        assertEquals(listOf(SaveFixAction.Close), saveFixActions(done, online.copy(game = null)))
        // The top screen says what Foldcade watches now, from the player's setting.
        val watching = model.copy(playerSaves = listOf(PlayerSaveSetting("azahar", "Azahar", true, location = LocationFact.Bound(FolderRef("primary:AzaharQA", "AzaharQA")))))
        assertEquals("AzaharQA", saveFixWatching(watching, online.copy(playerId = "azahar"), done))
        assertEquals("Foldcade now watches AzaharQA.", SaveProtectionCopy.nowWatches("AzaharQA"))
    }

    @Test fun theFixChecklistFollowsTheIncident() {
        val page = SaveFixPage(incident.id, HostScreen.Bottom, null, game = "Picross 3D: Round 2", hasRommDestination = true,
            stagedDestinations = mapOf("file:///queued" to SaveFixCopyDestination.Romm))
        val waiting = incident.copy(staged = listOf("file:///queued"))
        assertEquals(listOf(SaveFixStepState.Now, SaveFixStepState.Now, SaveFixStepState.Later), saveFixSteps(waiting, page).map { it.state })
        assertEquals("Waiting for RomM", saveFixSteps(waiting, page).first().value)
        val kept = incident.copy(kept = listOf("131", "133"), repair = RepairState.Done)
        assertEquals(listOf(SaveFixStepState.Done, SaveFixStepState.Done, SaveFixStepState.Now), saveFixSteps(kept, page).map { it.state })
        assertEquals("2 kept", saveFixSteps(kept, page).first().value)
        assertEquals("Use the folder Azahar uses", saveFixSteps(incident, page)[1].title)
        assertEquals("Choose Azahar’s folder", saveFixSteps(incident.copy(live = null), page)[1].title)
        assertEquals(SaveFixStep("Keep every copy on RomM", SaveFixStepState.Later, "Not kept yet"), saveFixSteps(incident, page).first())
        // RomM holding some copy of the game doesn't mean this incident's copies are kept.
        assertEquals(SaveFixStep("Keep every copy on RomM", SaveFixStepState.Later, "Not kept yet"),
            saveFixSteps(incident, page.copy(safe = SaveFixSafe("Picross 3D: Round 2", 100L))).first())
    }

    @Test fun localGuidedFixShowsStagedCopiesAndFinishesWithoutASaveChoice() {
        val localRetroArch = incident.copy(playerKey = "retroarch", playerName = "RetroArch",
            gameIds = listOf("lib:local-folder:nes"), staged = listOf("file:///save-handover/copy.save"), repair = RepairState.Guided)
        val page = SaveFixPage(localRetroArch.id, HostScreen.Bottom, null, game = "NES game",
            stagedDestinations = mapOf(localRetroArch.staged.single() to SaveFixCopyDestination.Device))
        val done = localRetroArch.copy(repair = RepairState.Done)
        assertEquals(listOf(
            SaveFixStep("Keep a copy on this device", SaveFixStepState.Done, "1 kept"),
            SaveFixStep("Choose RetroArch’s folder", SaveFixStepState.Now),
        ), saveFixSteps(localRetroArch, page))
        assertEquals(listOf(SaveFixStepState.Done, SaveFixStepState.Done), saveFixSteps(done, page).map { it.state })
        for (offline in listOf(false, true)) {
            val current = page.copy(offline = offline)
            assertEquals("Folder set. A copy of your save is kept on this device.", saveFixCard(done, current).body)
            val model = PickerModel(1, 1, saveIncidents = listOf(done), saveFix = current)
            assertEquals(listOf(SaveFixAction.Close), saveFixActions(done, current))
            assertEquals(Effect.FinishSaveFix(done.id, openSaves = false), applySaveFix(model, current, Meaning.Activate, 0).second)
        }
    }

    @Test fun theFixWaitingCardStartsWithAnExplicitCloseConfirmation() {
        val waiting = incident.copy(repair = RepairState.WaitingForClose())
        val page = SaveFixPage(waiting.id, HostScreen.Bottom, null, game = "Picross 3D: Round 2", hasRommDestination = true)
        val model = PickerModel(1, 1, saveIncidents = listOf(waiting), saveFix = page)
        assertEquals(listOf(SaveFixAction.ConfirmClosed, SaveFixAction.OpenEmulator), saveFixActions(waiting, page))
        assertEquals("Confirm close", saveFixLabel(SaveFixAction.ConfirmClosed, waiting))
        assertTrue(saveFixCard(waiting, page).body.startsWith("Already quit Picross 3D: Round 2 in Azahar?"))
        val (asked, firstPress) = reduce(model, Meaning.Activate, page.screen)
        assertNull(firstPress)
        val dialog = asked.dialog!!
        assertEquals("Already quit?", dialog.title)
        assertEquals("Only continue if you’ve quit Picross 3D: Round 2 in Azahar. Foldcade can’t tell if it’s still open.", dialog.body)
        assertEquals(listOf(DialogButton.ContinueFix, DialogButton.NotNow), dialog.buttons)
        assertEquals(DialogButton.NotNow, dialog.buttons[dialog.index])
        assertEquals(DialogButton.NotNow, dialog.buttons[dialog.safeIndex])
        assertNull(reduce(asked, Meaning.Activate, page.screen, repeatCount = 1).second)
        assertEquals(Effect.DialogChoice(DialogButton.NotNow, DialogKind.CloseGame, waiting.id), reduce(asked, Meaning.Back, page.screen).second)
        val selected = reduce(asked, Meaning.MoveLeft, page.screen).first
        assertEquals(Effect.DialogChoice(DialogButton.ContinueFix, DialogKind.CloseGame, waiting.id), reduce(selected, Meaning.Activate, page.screen).second)
    }

    @Test fun aRunningRetroArchGameMustQuitInTheEmulator() {
        val waiting = incident.copy(playerKey = "retroarch", playerName = "RetroArch", repair = RepairState.WaitingForClose())
        val page = SaveFixPage(waiting.id, HostScreen.Bottom, null, game = "NES game", hasRommDestination = true, mustQuitInEmulator = true)
        assertEquals(listOf(SaveFixAction.OpenEmulator), saveFixActions(waiting, page))
        assertEquals("Open RetroArch", saveFixLabel(SaveFixAction.OpenEmulator, waiting))
        assertEquals("Quit NES game in RetroArch, then come back.", saveFixCard(waiting, page).body)
        val model = PickerModel(1, 1, saveIncidents = listOf(waiting), saveFix = page)
        assertEquals(Effect.OpenPlayer("retroarch"), reduce(model, Meaning.Activate, page.screen).second)
    }

    @Test fun emulatorWideFixCountsLocalCopiesEvenWithRommSetUp() {
        val staged = incident.copy(subject = null, staged = listOf("file:///local-1", "file:///local-2"), repair = RepairState.Guided)
        val page = SaveFixPage(staged.id, HostScreen.Bottom, null, hasRommDestination = true,
            stagedDestinations = staged.staged.associateWith { SaveFixCopyDestination.Device })
        val steps = saveFixSteps(staged, page)
        assertEquals(SaveFixStep(SaveProtectionCopy.stepKeepLocal, SaveFixStepState.Done, "2 kept"), steps.first())
        assertTrue(steps.none { it.value == SaveProtectionCopy.stepWaiting || it.title == SaveProtectionCopy.stepKeep })
        assertEquals(SaveProtectionCopy.guidedDoneLocal, saveFixCard(staged.copy(repair = RepairState.Done), page).body)
    }

    @Test fun mixedIncidentReportsRommAndDeviceCopiesIndependently() {
        val mixed = incident.copy(subject = null, staged = listOf("file:///device", "file:///romm"), repair = RepairState.Guided)
        val page = SaveFixPage(mixed.id, HostScreen.Bottom, null, hasRommDestination = true,
            stagedDestinations = mapOf("file:///device" to SaveFixCopyDestination.Device, "file:///romm" to SaveFixCopyDestination.Romm))
        val device = SaveFixStep(SaveProtectionCopy.stepKeepLocal, SaveFixStepState.Done, "1 kept")
        assertEquals(listOf(SaveFixStep(SaveProtectionCopy.stepKeepRomm, SaveFixStepState.Now, SaveProtectionCopy.stepWaiting), device),
            saveFixSteps(mixed, page).take(2))
        assertEquals(listOf(SaveFixStep(SaveProtectionCopy.stepKeepRomm, SaveFixStepState.Done, "1 kept"), device),
            saveFixSteps(mixed.copy(staged = listOf("file:///device"), kept = listOf("backup")), page).take(2))
    }

    @Test fun aMissingSidecarDoesNotClaimWhereTheCopyWasKept() {
        val unchecked = incident.copy(staged = listOf("file:///unknown"), repair = RepairState.Guided)
        val page = SaveFixPage(unchecked.id, HostScreen.Bottom, null, hasRommDestination = true, stagedDestinations = emptyMap())
        assertEquals(SaveFixStep(SaveProtectionCopy.stepCopiesUnchecked, SaveFixStepState.Later), saveFixSteps(unchecked, page).first())
    }

    @Test fun theFixPageHidesCopyStatusWhileReadingSidecars() {
        val staged = incident.copy(staged = listOf("file:///unknown"), repair = RepairState.Done)
        val page = SaveFixPage(staged.id, HostScreen.Bottom, null)
        assertEquals(listOf(SaveFixStep("Use the folder Azahar uses", SaveFixStepState.Done)), saveFixSteps(staged, page))
        assertEquals("Folder set.", saveFixCard(staged, page).body)
        val waiting = staged.copy(repair = RepairState.WaitingForRomm())
        assertEquals(listOf("Use the folder Azahar uses", "Put your save back"),
            saveFixSteps(waiting, page.copy(hasRommDestination = true)).map { it.title })
    }

    @Test fun aFolderFixFromSettingsHasNoSaveToChoose() {
        val lost = incident.copy(kind = IncidentKind.LostAccess, repair = RepairState.Done,
            evidence = Evidence(EvidenceKind.OwnProvider, SaveProtectionCopy.lostProviderFolder("Azahar")))
        val settings = SaveFixPage(lost.id, HostScreen.Bottom, null, hasRommDestination = true, stagedDestinations = emptyMap())
        assertEquals("Folder set. Foldcade can see Azahar’s saves now.", saveFixCard(lost, settings).body)
        assertTrue(saveFixSteps(lost, settings).none { it.title == SaveProtectionCopy.stepChoose })
        // Nor any copy step, before the folder is set or after: nothing was kept, and no game is in hand.
        assertEquals(listOf(SaveFixStep("Use the folder Azahar uses", SaveFixStepState.Done)), saveFixSteps(lost, settings))
        assertEquals(listOf(SaveFixStep("Use the folder Azahar uses", SaveFixStepState.Now)),
            saveFixSteps(lost.copy(repair = RepairState.Guided), settings))
        // Copies already kept on RomM still say so.
        assertEquals(SaveProtectionCopy.stepKeep, saveFixSteps(lost.copy(kept = listOf("131")), settings).first().title)
        assertEquals("Folder set. Foldcade can see Azahar’s saves now.", saveFixCard(lost, settings.copy(stagedDestinations = null)).body)
        // With a game in hand, the save to play is still the next step.
        val game = settings.copy(game = "Puzzle")
        assertEquals(SaveProtectionCopy.guidedDone, saveFixCard(lost, game).body)
        assertEquals(SaveProtectionCopy.stepChoose, saveFixSteps(lost, game).last().title)
        assertTrue(lostProviderFolder(lost))
        assertFalse(lostProviderFolder(lost.copy(evidence = Evidence(EvidenceKind.Config, "The emulator no longer holds this folder"))))
        assertEquals("Foldcade lost access to Xendroid+’s folder.", SaveProtectionCopy.lostProviderFolder("Xendroid+"))
        // With no RomM to keep copies on, the same: the folder is set, and no copy step stands under it.
        val local = settings.copy(hasRommDestination = false)
        assertEquals("Folder set. Foldcade can see Azahar’s saves now.", saveFixCard(lost, local).body)
        assertEquals(listOf(SaveFixStep("Use the folder Azahar uses", SaveFixStepState.Done)), saveFixSteps(lost, local))
        // A game's own fix still says no copy is kept on this device yet.
        assertEquals(SaveProtectionCopy.guidedDoneWithoutLocalCopy, saveFixCard(lost, local.copy(game = "Puzzle")).body)
    }

    /** QA's repro: A on a Wii U game after Fractal was reinstalled, Allow, then the folder picked. The launch still waits. */
    @Test fun aFolderFixThatHeldALaunchFinishesOnPlay() {
        val lost = incident.copy(kind = IncidentKind.LostAccess, playerName = "Fractal", repair = RepairState.Done,
            evidence = Evidence(EvidenceKind.OwnProvider, SaveProtectionCopy.lostProviderFolder("Fractal")))
        val held = SaveFixPage(lost.id, HostScreen.Bottom, null, game = "Wii U game", hasRommDestination = true,
            stagedDestinations = emptyMap(), heldGame = "Wii U game")
        // Play first, Choose save beside it; the card and the checklist point at Play.
        assertEquals(listOf(SaveFixAction.Play, SaveFixAction.ChooseSave), saveFixActions(lost, held))
        assertEquals("Play", saveFixLabel(SaveFixAction.Play, lost))
        assertEquals("Folder set. Press Play to start Wii U game.", saveFixCard(lost, held).body)
        assertEquals(SaveFixStep("Play Wii U game", SaveFixStepState.Now), saveFixSteps(lost, held).last())
        val model = PickerModel(1, 1, saveIncidents = listOf(lost), saveFix = held)
        assertEquals(Effect.FinishSaveFix(lost.id, openSaves = false, play = true), applySaveFix(model, held, Meaning.Activate, 0).second)
        val second = applySaveFix(model, held, Meaning.MoveRight, 0).first.saveFix!!
        assertEquals(Effect.FinishSaveFix(lost.id), applySaveFix(model, second, Meaning.Activate, 0).second)
        // B closes, and the launch with it.
        assertEquals(Effect.FinishSaveFix(lost.id, openSaves = false), applySaveFix(model, held, Meaning.Back, 0).second)

        // Copies the fix kept may be other progress: choosing is the real step, and Play waits beside it.
        val kept = lost.copy(kept = listOf("131"))
        assertEquals(listOf(SaveFixAction.ChooseSave, SaveFixAction.Play), saveFixActions(kept, held))
        assertEquals("Folder set. Choose a save first, or play now.", saveFixCard(kept, held).body)
        assertEquals(SaveProtectionCopy.stepChoose, saveFixSteps(kept, held).last().title)
        assertEquals(listOf(SaveFixAction.ChooseSave, SaveFixAction.Play), saveFixActions(lost.copy(staged = listOf("file:///q")), held))
        // An automatic repair put RomM's save back already: nothing left to choose first.
        assertEquals(listOf(SaveFixAction.Play, SaveFixAction.ChooseSave), saveFixActions(kept.copy(automaticDone = true), held))

        // No RomM to choose from: Play alone.
        val local = held.copy(hasRommDestination = false, stagedDestinations = null)
        assertEquals(listOf(SaveFixAction.Play), saveFixActions(lost, local))
        assertEquals("Folder set. Press Play to start Wii U game.", saveFixCard(lost, local).body)
        // Still so once the page has read the staged copies' destinations, even when there are none.
        assertEquals("Folder set. Press Play to start Wii U game.", saveFixCard(lost, local.copy(stagedDestinations = emptyMap())).body)
        assertEquals(SaveProtectionCopy.guidedDoneWithoutLocalCopy, saveFixCard(lost, local.copy(stagedDestinations = emptyMap(), heldGame = null)).body)

        // A save beside the ROM to move into the folder first, with no RomM: Close, as before, not Play.
        val beside = lost.copy(besideGame = true, besideSource = BesideSaveSource.Progress, bound = lost.bound ?: FolderRef("primary:roms/wiiu", "wiiu"))
        assertEquals(listOf(SaveFixAction.Close), saveFixActions(beside, local))
        assertEquals(SaveProtectionCopy.besideDoneLocal(beside.bound!!.label), saveFixCard(beside, local).body)

        // Offline, with setup left, from Settings, or with no launch held: today's single button.
        assertEquals(listOf(SaveFixAction.Close), saveFixActions(lost, held.copy(offline = true)))
        assertEquals(listOf(SaveFixAction.SetUp), saveFixActions(lost, held.copy(setupPending = true, fromSettings = true)))
        assertEquals(listOf(SaveFixAction.Close), saveFixActions(lost, held.copy(fromSettings = true)))
        assertEquals(listOf(SaveFixAction.ChooseSave), saveFixActions(lost, held.copy(heldGame = null)))
        assertEquals(SaveProtectionCopy.guidedDone, saveFixCard(lost, held.copy(heldGame = null)).body)
        // Before the folder is set, the held launch changes nothing.
        assertEquals(listOf(SaveFixAction.ChooseFolder), saveFixActions(lost.copy(repair = RepairState.Guided), held))
    }

    @Test fun aFinishedFixsButtonsAndSentenceNeverDisagreeAboutPlay() {
        val base = incident.copy(kind = IncidentKind.LostAccess, playerName = "Fractal", repair = RepairState.Done,
            evidence = Evidence(EvidenceKind.OwnProvider, SaveProtectionCopy.lostProviderFolder("Fractal")))
        val folder = FolderRef("primary:roms/wiiu", "wiiu")
        val playSentence = SaveProtectionCopy.guidedDonePlay("Wii U game")
        var cases = 0
        for (romm in listOf(true, false)) for (staged in listOf(emptyList(), listOf("file:///q"))) for (kept in listOf(emptyList(), listOf("131")))
        for (beside in listOf(false, true)) for (held in listOf(null, "Wii U game")) for (offline in listOf(false, true))
        for (destinations in listOf(null, emptyMap(), mapOf("file:///q" to SaveFixCopyDestination.Device), mapOf("file:///q" to SaveFixCopyDestination.Romm))) {
            val fix = base.copy(staged = staged, kept = kept, bound = if (beside) folder else base.bound,
                besideGame = beside, besideSource = if (beside) BesideSaveSource.Progress else base.besideSource)
            val page = SaveFixPage(fix.id, HostScreen.Bottom, null, game = "Wii U game", hasRommDestination = romm,
                stagedDestinations = destinations, heldGame = held, offline = offline)
            val actions = saveFixActions(fix, page)
            val body = saveFixCard(fix, page).body
            val play = saveFixPlay(fix, page)
            val where = "romm=$romm staged=$staged kept=$kept beside=$beside held=$held offline=$offline destinations=$destinations"
            // The buttons and the sentence read the same decision.
            assertEquals(where, play != SaveFixPlay.None, SaveFixAction.Play in actions)
            assertEquals(where, play == SaveFixPlay.Leads, actions.firstOrNull() == SaveFixAction.Play)
            assertEquals(where, play == SaveFixPlay.Leads, body == playSentence)
            assertEquals(where, play == SaveFixPlay.Beside, body == SaveProtectionCopy.guidedDoneChooseOrPlay)
            // Play only with a launch held, online; never while a copy or a save beside the ROM still needs attention without RomM.
            if (play != SaveFixPlay.None) assertTrue(where, held != null && !offline)
            if (!romm && (staged.isNotEmpty() || kept.isNotEmpty() || beside)) assertEquals(where, SaveFixPlay.None, play)
            cases++
        }
        assertEquals(256, cases)
    }

    @Test fun aFolderFixFromSettingsIsTheFolderAloneEvenWhenTheIncidentRemembersAGame() {
        // QA's repro: Xendroid+ set up and the Disc launched once, then reinstalled, then fixed from Settings › Xendroid+ › Saves.
        val lost = incident.copy(kind = IncidentKind.LostAccess, playerName = "Xendroid+",
            evidence = Evidence(EvidenceKind.OwnProvider, SaveProtectionCopy.lostProviderFolder("Xendroid+")), repair = RepairState.Guided)
        val settings = SaveFixPage(lost.id, HostScreen.Bottom, null, game = "Foldcade Test Disc", stagedDestinations = emptyMap(), fromSettings = true)
        assertTrue(settings.folderOnly)
        // Before the pick: the folder step alone, with no copy step and no save to choose.
        assertEquals(listOf(SaveFixStepState.Now), saveFixSteps(lost, settings).map { it.state })
        assertTrue(saveFixSteps(lost, settings).none { it.title == SaveProtectionCopy.stepKeepLocal || it.title == SaveProtectionCopy.stepChoose })
        val done = lost.copy(repair = RepairState.Done)
        assertEquals("Folder set. Foldcade can see Xendroid+’s saves now.", saveFixCard(done, settings).body)
        assertEquals(1, saveFixSteps(done, settings).size)
        assertEquals(listOf(SaveFixAction.Close), saveFixActions(done, settings))
        // With RomM set up, the same: no copy to keep and no save to choose from Settings.
        val romm = settings.copy(hasRommDestination = true)
        assertEquals("Folder set. Foldcade can see Xendroid+’s saves now.", saveFixCard(done, romm).body)
        assertEquals(1, saveFixSteps(done, romm).size)
        assertEquals(listOf(SaveFixAction.Close), saveFixActions(done, romm))
        // Started from the game, today's wording stays.
        val game = settings.copy(fromSettings = false)
        assertEquals(SaveProtectionCopy.guidedDoneWithoutLocalCopy, saveFixCard(done, game).body)
        assertEquals(SaveProtectionCopy.stepKeepLocal, saveFixSteps(lost, game).first().title)
    }

    @Test fun aSettingsFolderFixLeadsIntoThePlayersOwnSetup() {
        val lost = incident.copy(kind = IncidentKind.LostAccess, playerName = "Xendroid+",
            evidence = Evidence(EvidenceKind.OwnProvider, SaveProtectionCopy.lostProviderFolder("Xendroid+")), repair = RepairState.Guided)
        val page = SaveFixPage(lost.id, HostScreen.Bottom, null, playerId = "xendroid", fromSettings = true, pickerOpensThere = true)
        // The picker opens inside Xendroid+'s folder: nothing to find there.
        assertEquals("Tap Use this folder, then Allow.", saveFixCard(lost, page).body)
        assertEquals("Choose Azahar, then tap Use this folder › Allow.", saveFixCard(incident.copy(kind = IncidentKind.LostAccess, repair = RepairState.Guided),
            SaveFixPage(incident.id, HostScreen.Bottom, null)).body)
        val done = lost.copy(repair = RepairState.Done)
        val next = page.copy(setupPending = true)
        assertEquals("Folder set. Next, finish Xendroid+’s setup.", saveFixCard(done, next).body)
        // The top screen doesn't look finished: the setup is its next, unticked step, and the line says what starts the saves.
        assertEquals(listOf(SaveFixStep("Use the folder Xendroid+ uses", SaveFixStepState.Done), SaveFixStep("Finish Xendroid+’s setup", SaveFixStepState.Now)),
            saveFixSteps(done, next))
        val shown = PickerModel(count = 1, rowsPerPage = 1)
        assertEquals("Saves start after Xendroid+’s setup.", saveFixDoneLine(shown, next, done))
        assertEquals("Foldcade now watches Azahar.", saveFixDoneLine(shown, page, done))
        assertEquals(listOf(SaveFixAction.SetUp), saveFixActions(done, next))
        assertEquals("Set up", saveFixLabel(SaveFixAction.SetUp, done))
        val model = PickerModel(count = 1, rowsPerPage = 1, saveIncidents = listOf(done), saveFix = next)
        assertEquals(Effect.FinishSaveFix(done.id, openSaves = false, setUp = true), applySaveFix(model, next, Meaning.Activate, 0).second)
        // With no setup left, Done, and B on a finished card closes it as Done does.
        assertEquals("Folder set. Foldcade can see Xendroid+’s saves now.", saveFixCard(done, page).body)
        assertEquals(listOf(SaveFixAction.Close), saveFixActions(done, page))
        assertEquals(Effect.FinishSaveFix(done.id, openSaves = false), applySaveFix(model, next, Meaning.Back, 0).second)
        // An unfinished card's B still puts it off.
        assertEquals(Effect.CancelSaveFix, applySaveFix(model.copy(saveIncidents = listOf(lost)), page, Meaning.Back, 0).second)
    }

    @Test fun emulatorWideFixWithoutADestinationReportsMissingLocalCopies() {
        val page = SaveFixPage(incident.id, HostScreen.Bottom, null, game = "Local game", stagedDestinations = emptyMap())
        // An earlier repair can still be recorded after its RomM origin goes away.
        val waiting = incident.copy(repair = RepairState.WaitingForRomm())
        assertEquals(SaveFixStep("Keep a copy on this device", SaveFixStepState.Later, "Not kept yet"),
            saveFixSteps(waiting, page).first())
        assertEquals(SaveFixCard("Choose Live, then tap Use this folder › Allow.", null), saveFixCard(waiting.copy(live = FolderRef("primary:Live", "Live")), page))
        val done = incident.copy(repair = RepairState.Done)
        assertEquals("Folder set. No copy is kept on this device yet.", saveFixCard(done, page).body)
        assertEquals(listOf(SaveFixAction.Close), saveFixActions(done, page))
        // Copies kept on RomM before its destination went away still count as kept.
        val keptOnRomm = done.copy(kept = listOf("131"))
        assertEquals(SaveFixStep("Keep every copy on RomM", SaveFixStepState.Done, "1 kept"), saveFixSteps(keptOnRomm, page).first())
        assertEquals("Folder set. Your copies are kept on RomM.", saveFixCard(keptOnRomm, page).body)
    }

    @Test fun theFixChecklistShowsEdenSessionGuidanceForAnAccountChange() {
        val eden = SaveIncident("MaybeNewSave:eden", IncidentKind.MaybeNewSave, "eden", "Eden", listOf("game"),
            null, null, Evidence(EvidenceKind.Config, SaveProtectionCopy.edenUserChanged), 20, kept = listOf("backup"))
        val page = SaveFixPage(eden.id, HostScreen.Bottom, null, hasRommDestination = true, stagedDestinations = emptyMap())
        assertEquals(listOf(
            SaveFixStep(SaveProtectionCopy.stepKeep, SaveFixStepState.Done, SaveProtectionCopy.stepKept(1)),
            SaveFixStep("Check your Eden user", SaveFixStepState.Now),
            SaveFixStep(SaveProtectionCopy.stepChoose, SaveFixStepState.Later),
        ), saveFixSteps(eden, page))
        val reset = eden.copy(evidence = Evidence(EvidenceKind.SessionWrite, SaveProtectionCopy.mayBeNewGame))
        assertTrue(saveFixSteps(reset, page).isEmpty())
    }

    @Test fun hostedCardFixOnlyOffersRommStepsWithADestination() {
        val mismatch = incident.copy(kind = IncidentKind.MaybeNewSave, playerKey = "duckstation", playerName = "DuckStation",
            evidence = Evidence(EvidenceKind.HostedOpen, "SLUS-00067_1.mcd"))
        val local = SaveFixPage(mismatch.id, HostScreen.Bottom, SaveProtectionCopy.hostedCardSteps, game = "Castlevania",
            playerManagesFolder = true, stagedDestinations = emptyMap())
        val romm = local.copy(hasRommDestination = true, safe = SaveFixSafe("Castlevania", 100))
        assertEquals(listOf(SaveFixAction.OpenEmulator), saveFixActions(mismatch, local))
        assertEquals(listOf(SaveFixAction.OpenEmulator), saveFixActions(mismatch, romm))
        assertEquals(SaveProtectionCopy.hostedCardSteps, saveFixCard(mismatch, romm).body)
        assertEquals(listOf(SaveFixStep(SaveProtectionCopy.stepKeepLocal, SaveFixStepState.Later, SaveProtectionCopy.stepNotKeptYet)),
            saveFixSteps(mismatch, local))
        assertEquals(listOf(
            SaveFixStep(SaveProtectionCopy.stepKeep, SaveFixStepState.Later, SaveProtectionCopy.stepNotKeptYet),
            SaveFixStep(SaveProtectionCopy.stepChoose, SaveFixStepState.Later),
        ), saveFixSteps(mismatch, romm))
        val quarantine = mismatch.copy(repair = RepairState.Guided, evidence = Evidence(EvidenceKind.SessionWrite, "May be a new game"),
            subject = SaveIncidentGame("romm", "36", "playstation", "Castlevania", "duckstation", null, "https://romm.test", null, null))
        assertFalse(SaveFixAction.OpenSaves in saveFixActions(quarantine, local.copy(playerManagesFolder = false)))
        assertNotEquals(SaveProtectionCopy.chooseInSaves, saveFixCard(quarantine, local.copy(playerManagesFolder = false)).body)
        assertEquals(listOf(SaveFixAction.OpenSaves), saveFixActions(quarantine, romm.copy(playerManagesFolder = false)))
        assertEquals(SaveProtectionCopy.chooseInSaves, saveFixCard(quarantine, romm.copy(playerManagesFolder = false)).body)
    }
}
