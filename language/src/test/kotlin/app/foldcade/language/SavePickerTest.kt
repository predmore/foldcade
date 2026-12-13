package app.foldcade.language

import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class SavePickerTest {
    @Test fun backupDetailsAndRowsNameTheirSourceFolder() {
        val copy = SavePickerSave("99", null, "azahar", null, 1_000, 608, false, null,
            backup = true, origin = SavePickerOrigin("foldcade", "Foldcade", true), folderLabel = "AzaharQA")
        assertEquals("From the folder AzaharQA", SavePickerCopy.sourceDetail(copy))
        assertEquals("Backup · From the folder AzaharQA", SavePickerCopy.row(copy))
        assertEquals("AzaharQA", SavePickerCopy.source(copy))
        assertTrue(SavePickerCopy.confirmationBody(SavePickerChoice.Play(copy), "azahar", "Azahar", DateStyle()).startsWith("From the folder AzaharQA, "))
    }

    @Test fun backupsAreNamedByTheirTimeAndNeverNoSlot() {
        val zone = ZoneId.of("UTC")
        val now = Instant.parse("2026-11-24T15:00:00Z").toEpochMilli()
        val style = DateStyle(is24Hour = true)
        val head = SavePickerSave("130", "title", "azahar", null, Instant.parse("2026-11-24T13:37:00Z").toEpochMilli(), 569, true, null)
        val kept = SavePickerSave("133", null, "azahar", "AzaharQA", Instant.parse("2026-11-24T14:24:00Z").toEpochMilli(), 608, false, null,
            backup = true, folderLabel = "AzaharQA")
        val names = saveNames(listOf(kept, head), listOf("title"), style, now, zone)
        assertEquals("Today, 14:24", names["133"])
        assertEquals("Today, 13:37", names["130"])
        assertTrue(names.values.none { it == "No slot" || it == SavePickerCopy.backup })
        assertNotEquals("No slot", SavePickerCopy.slot(save.copy(slot = null)))
    }

    @Test fun aSaveFromThisDeviceNamesItsEmulatorAndTheDevice() {
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val made = java.time.ZonedDateTime.ofInstant(Instant.ofEpochMilli(now), zone).withHour(0).withMinute(5).toInstant().toEpochMilli()
        val here = SavePickerSave("130", "title", "azahar", null, made, 569, false, null,
            origin = SavePickerOrigin("foldcade", "Foldcade", true), emulatorLabel = "Azahar")
        val style = DateStyle(is24Hour = true)
        assertEquals("From Azahar on this Thor, today, 00:05. Your other saves stay in Saves.",
            SavePickerCopy.confirmationBody(SavePickerChoice.Play(here), "azahar", "Azahar", style, device = "Thor", now = now))
        assertTrue(SavePickerCopy.confirmationBody(SavePickerChoice.Play(here), "azahar", "Azahar", style, now = now).startsWith("From Azahar on this device, "))
        assertEquals("Thor", SavePickerCopy.thisDeviceName("AYN", "AYN Thor"))
        assertEquals("Thor", SavePickerCopy.thisDeviceName("AYN", "Thor"))
    }
    private val target = SavePickerTarget("original-game", "romm", "3", "melonds")
    private val save = SavePickerSave("17", "autosave", "melonds", "Steam Deck", 1_000, 32_768, false, null)
    private val state = SavePickerState(target, "Mario", "melonDS", SaveStatus.Unconfirmed(app.foldcade.language.UnconfirmedWhy.FolderNotChecked), listOf("sav"), listOf(save), index = 1, loading = false)

    @Test fun aPendingSharedFolderExplainsWhyPlayingAServerSaveWaits() {
        val waiting = "Waiting for Peanuts to use Peanuts Saves."
        val health = SaveStatus.NotSyncing(SaveIssue.NeedsSetup, SpotIssue.PlayerSetup, detail = waiting)
        val pending = state.copy(target = target.copy(playerId = PEANUTS_ID), health = health)
        assertEquals(Copy.savesNotSyncing, SavePickerCopy.header(health))
        assertEquals(waiting, SavePickerCopy.explanation(health))
        assertEquals(SavePickerChoice.Setup, applySavePicker(pending, Meaning.Activate).first?.confirmation)
    }

    @Test fun aPausedStorageRestoreOffersAnExplicitSaveWithABackupWarning() {
        val health = SaveStatus.NotSyncing(detail = SavePickerCopy.resumeStorageSync, needsRommSaveChoice = true)
        val paused = state.copy(health = health, index = 0).settled()
        assertFalse(paused.statusActs)
        assertEquals(save, paused.focused)
        assertEquals(listOf(HintKey(PromptKey.FaceA, SavePickerCopy.playAndSync)), savePickerHints(paused, FaceMap.standard()))
        assertNull(applySavePicker(paused, Meaning.Options).first?.copying)
        val asked = applySavePicker(paused, Meaning.Activate).first!!
        assertEquals(SavePickerChoice.Play(save), asked.confirmation)
        assertEquals(1, asked.confirmIndex)
        assertTrue(SavePickerCopy.confirmationBody(asked.confirmation!!, target.playerId, "melonDS", DateStyle(),
            restoresSync = paused.needsRommSaveChoice).contains("Progress on this device will be backed up."))
        assertEquals(Effect.PlayPickedSave(target, save.id), applySavePicker(asked.copy(confirmIndex = 0), Meaning.Activate).second)
        val empty = paused.copy(saves = emptyList(), index = 0)
        assertFalse(empty.setupInCard)
        assertTrue(empty.resumeStorageSyncInCard)
        assertTrue(savePickerHints(empty, FaceMap.standard()).isEmpty())
    }

    @Test fun aPausedRestoreSaysTheWayBackOnTheFocusedSave() {
        val health = SaveStatus.NotSyncing(detail = SavePickerCopy.resumeStorageSync, needsRommSaveChoice = true)
        // Focus starts on the newest RomM save and the chip only reads, so the card and A carry the way back.
        val paused = state.copy(health = health, index = 0).settled()
        assertEquals(1, paused.index)
        assertTrue(paused.showsResumeOnCard)
        assertEquals(SavePickerCopy.playAndSync, savePickerHints(paused, FaceMap.standard()).first().label)
        // Not while the page is still loading or can't reach RomM, nor with no RomM saves (the card's own button says it then).
        assertFalse(paused.copy(loading = true).showsResumeOnCard)
        assertFalse(paused.copy(error = true).showsResumeOnCard)
        assertFalse(paused.copy(saves = emptyList(), index = 0).showsResumeOnCard)
        // An ordinary page keeps Play.
        assertFalse(state.showsResumeOnCard)
        assertEquals(SavePickerCopy.play, savePickerHints(state, FaceMap.standard()).first().label)
        // After a failed placement the chip acts again and is where focus starts: Sync this device's save stays reachable,
        // and the RomM saves under it still say Play and sync.
        val failed = paused.copy(storagePickFailed = true, index = 0).settled()
        assertEquals(0, failed.index)
        assertEquals(listOf(HintKey(PromptKey.FaceA, "Sync this device’s save")), savePickerHints(failed, FaceMap.standard()))
        val below = applySavePicker(failed, Meaning.MoveDown).first!!
        assertTrue(below.showsResumeOnCard)
        assertEquals(SavePickerCopy.playAndSync, savePickerHints(below, FaceMap.standard()).first().label)
    }

    @Test fun noPlaceableSaveOffersOneConfirmedWayToSyncThisDevicesSave() {
        val health = SaveStatus.NotSyncing(detail = SavePickerCopy.resumeStorageSync, needsRommSaveChoice = true)
        val paused = state.copy(health = health, index = 0)
        val noSaves = paused.copy(saves = emptyList())
        val missingLink = noSaves.copy(onRomm = false)
        val failed = paused.copy(storagePickFailed = true)
        assertFalse(paused.canResumeStorageSync)
        assertFalse(noSaves.copy(loading = true).canResumeStorageSync)
        assertFalse(noSaves.copy(error = true).canResumeStorageSync)
        assertFalse(missingLink.copy(health = health.copy(destination = NoDestinationWhy.SignedOut)).canResumeStorageSync)
        assertEquals(listOf(HintKey(PromptKey.FaceA, "Sync this device’s save")), savePickerHints(failed, FaceMap.standard()))
        for (page in listOf(noSaves, missingLink, failed)) {
            val (asked, effect) = applySavePicker(page, Meaning.Activate)
            assertNull(effect)
            assertEquals(SavePickerChoice.ResumeStorageSync, asked!!.confirmation)
            assertEquals(1, asked.confirmIndex)
            assertNull(applySavePicker(asked, Meaning.Activate).second)
            val (busy, resume) = applySavePicker(asked.copy(confirmIndex = 0), Meaning.Activate)
            assertTrue(busy!!.busy)
            assertEquals(Effect.ResumeStorageSaveSync(target), resume)
        }
    }

    @Test fun syncingThisDevicesSaveWarnsItCanBecomeTheHead() {
        assertEquals("Foldcade backs up your save here. Your progress may become the save other devices load. Your other saves stay in Saves.",
            SavePickerCopy.confirmationBody(SavePickerChoice.ResumeStorageSync, target.playerId, "melonDS", DateStyle()))
    }

    @Test fun nothingOnRommAndNotSyncingPutsSetUpSavesInTheCardOnce() {
        val empty = state.copy(health = SaveStatus.NotSyncing(SaveIssue.NoFolder), saves = emptyList(), index = 0)
        assertTrue(empty.setupInCard)
        // The card's button carries A, so the footer and chip don't say Set up again.
        assertTrue(savePickerHints(empty, FaceMap.standard()).isEmpty())
        assertEquals(Copy.savesNotSyncing, SavePickerCopy.header(empty.health))
        assertEquals(Effect.FixSavePicker(target), applySavePicker(empty, Meaning.Activate).second)
        // With saves listed, the chip is the way in again, with A named once below.
        val listed = empty.copy(saves = listOf(save))
        assertFalse(listed.setupInCard)
        assertEquals(listOf(HintKey(PromptKey.FaceA, Copy.setUp)), savePickerHints(listed, FaceMap.standard()))
    }

    @Test fun offlineSendsAToWifiAndOnlineTriesAgain() {
        val offline = state.copy(error = true, offline = true, saves = emptyList(), index = 0)
        // The card's own Wi-Fi button carries A, so nothing below names it again (review-D S-C).
        assertTrue(savePickerHints(offline, FaceMap.standard()).isEmpty())
        assertEquals(offline to Effect.OpenAndroidSetting(AndroidSetting.Wifi), applySavePicker(offline, Meaning.Activate))
        val unreachable = offline.copy(offline = false)
        assertTrue(savePickerHints(unreachable, FaceMap.standard()).isEmpty())
        val (retrying, effect) = applySavePicker(unreachable, Meaning.Activate)
        assertEquals(Effect.LoadSavePicker(target), effect)
        assertTrue(retrying!!.loading)
        assertFalse(SavePickerCopy.error.contains('\''))
    }

    @Test fun menuOffersSavesNearRestartAndKeepsTheOriginalTarget() {
        val tile = TileActions(saves = true, restart = true, removeDownload = true, game = "original-game")
        assertEquals(listOf(Row.Saves, Row.RestartGame, Row.RemoveDownload), actionRows(tile))
        val model = PickerModel(20, 3, tileActions = tile, focus = GridFocus(cellIndex = 9),
            panel = SidePanel(Side.Left, HostScreen.Bottom, PanelLevel.Actions, 0, GridFocus()))
        assertEquals(Effect.OpenSaves("original-game"), reduce(model, Meaning.Activate).second)
        assertFalse(actionRows(TileActions()).contains(Row.Saves))
    }

    @Test fun confirmationStartsOnCancelAndBLeavesEverySaveAlone() {
        val (confirm, effect) = applySavePicker(state, Meaning.Activate)
        assertNull(effect)
        assertEquals(SavePickerChoice.Play(save), confirm!!.confirmation)
        assertEquals(1, confirm.confirmIndex)
        assertNull(applySavePicker(confirm, Meaning.Activate).second)
        assertNull(applySavePicker(confirm, Meaning.Back).first!!.confirmation)
        assertNull(applySavePicker(state, Meaning.Back).first)
    }

    @Test fun confirmedActionsRetainSaveAndGameIdsEvenIfTheListChanges() {
        val confirm = applySavePicker(state, Meaning.Activate).first!!
        val moved = confirm.copy(saves = listOf(save.copy(id = "new-save")), index = 0, confirmIndex = 0)
        val (busy, effect) = applySavePicker(moved, Meaning.Activate)
        assertEquals(Effect.PlayPickedSave(target, "17"), effect)
        assertTrue(busy!!.busy)
        assertEquals(busy to null, applySavePicker(busy, Meaning.Back))
    }

    @Test fun copyListsOtherSlotsNewestSourcesAndThePlayersMissingSlot() {
        val older = save.copy(id = "18", slot = "manual", source = "Old device", updatedAtMillis = 0)
        val newer = older.copy(id = "19", source = "New device", updatedAtMillis = 2_000)
        val choosing = applySavePicker(state.copy(saves = listOf(save, older, newer)), Meaning.Options).first!!
        assertEquals(listOf(SaveDestination("manual", "melonds", "New device"), SaveDestination("sav", "melonds", "melonDS")), choosing.destinations())
        val confirm = applySavePicker(choosing, Meaning.Activate).first!!.copy(confirmIndex = 0)
        assertEquals(Effect.CopyPickedSave(target, "17", SaveDestination("manual", "melonds", "New device")), applySavePicker(confirm, Meaning.Activate).second)
    }

    @Test fun headerReusesSetupAndSyncAndUnconfiguredSaveOffersSetup() {
        val setup = state.copy(health = SaveStatus.NotSyncing(SaveIssue.NoFolder), index = 0)
        assertEquals(Effect.FixSavePicker(target), applySavePicker(setup, Meaning.Activate).second)
        val confirm = applySavePicker(setup.copy(index = 1), Meaning.Activate).first!!
        assertEquals(SavePickerChoice.Setup, confirm.confirmation)
        assertEquals(Effect.FixSavePicker(target), applySavePicker(confirm.copy(confirmIndex = 0), Meaning.Activate).second)
        assertEquals(Effect.SyncSavePicker(target), applySavePicker(state.copy(health = SaveStatus.Waiting(0), index = 0), Meaning.Activate).second)
    }

    @Test fun loadingAndErrorsCannotLeakKeysToTheCoveredGrid() {
        for (meaning in listOf(Meaning.LeftPanel, Meaning.RightPanel, Meaning.Options, Meaning.ActivateBottom, Meaning.Menu, Meaning.View)) {
            val model = PickerModel(20, 3, savePicker = state)
            val (next, effect) = reduce(model, meaning)
            assertEquals(model.focus, next.focus)
            assertNull(next.panel)
            assertNull(effect)
        }
        val error = state.copy(error = true)
        assertEquals(Effect.LoadSavePicker(target), applySavePicker(error, Meaning.Activate).second)
        assertNull(applySavePicker(state.copy(loading = true), Meaning.Activate).second)
    }

    @Test fun anUninstalledPlayerCanSyncHeldProgressButCannotConfirmPlay() {
        val missing = state.copy(canPlay = false)
        val tapped = applySavePicker(missing, Meaning.Activate)
        assertNull(tapped.second)
        assertNull(tapped.first!!.confirmation)
        assertEquals(SavePickerCopy.installFirst, tapped.first!!.message)
        val confirm = state.copy(canPlay = false, confirmation = SavePickerChoice.Play(save), confirmIndex = 0)
        assertNull(applySavePicker(confirm, Meaning.Activate).second)
        assertEquals(Effect.SyncSavePicker(target), applySavePicker(missing.copy(index = 0, health = SaveStatus.Waiting(0)), Meaning.Activate).second)
    }

    @Test fun onlyOwnBackupMetadataChangesTheSlotLabel() {
        val archive = save.copy(slot = null)
        assertEquals("Steam Deck · Unknown", SavePickerCopy.row(archive))
        assertEquals("Steam Deck · Backup", SavePickerCopy.row(archive.copy(backup = true)))
        assertEquals("Steam Deck · autosave", SavePickerCopy.row(save))
    }

    @Test fun rowsNameTheOriginAppExceptForFoldcadeDevicesAndKeepFullDetailForConfirmation() {
        val sources = listOf(
            Triple(SavePickerOrigin("foldcade", "AYN AYN Thor", true), "This device", "Foldcade on AYN Thor · melonds"),
            Triple(SavePickerOrigin("foldcade", "Steam Deck", false), "Steam Deck", "Foldcade on Steam Deck · melonds"),
            Triple(SavePickerOrigin("argosy", "AYN AYN Thor", false), "Argosy", "Argosy on AYN Thor · melonds"),
            Triple(SavePickerOrigin("argosy-launcher", "Thor", false), "Argosy", "Argosy on Thor · melonds"),
            Triple(SavePickerOrigin("grout", null, false), "Grout", "Grout · melonds"),
            Triple(SavePickerOrigin("web", "Browser", false), "RomM web", "RomM web on Browser · melonds"),
            Triple(SavePickerOrigin("rom-ingest", "Server", false), "Rom Ingest", "Rom Ingest on Server · melonds"),
        )
        for ((origin, short, detail) in sources) {
            val from = save.copy(origin = origin)
            assertEquals("$short · autosave", SavePickerCopy.row(from))
            assertEquals(detail, SavePickerCopy.sourceDetail(from))
            // This device's own save names its emulator on this device; other devices keep their name.
            // Another Foldcade names its emulator on that device, with no middle dot inside the sentence.
            val from_ = when {
                origin.thisDevice -> "From melonds on this device"
                origin.client == "foldcade" -> "From melonds on Steam Deck"
                else -> "From $detail"
            }
            assertTrue(SavePickerCopy.confirmationBody(SavePickerChoice.Play(from), "melonds", "melonDS", DateStyle()).startsWith("$from_, "))
            val choosing = state.copy(saves = listOf(from.copy(slot = "manual")), copying = save)
            assertEquals(short, choosing.destinations().first().source)
        }
    }

    @Test fun unknownOriginsKeepDeviceThenEmulatorThenUnknownFallbacks() {
        assertEquals("Steam Deck", SavePickerCopy.source(save))
        assertEquals("melonds", SavePickerCopy.source(save.copy(source = null)))
        assertEquals("Unknown", SavePickerCopy.source(save.copy(source = "", emulator = null)))
        assertEquals("Steam Deck", SavePickerCopy.source(save.copy(origin = SavePickerOrigin(null, null, false))))
        assertEquals("Steam Deck · melonds", SavePickerCopy.sourceDetail(save))
        assertEquals("melonds", SavePickerCopy.sourceDetail(save.copy(source = null)))
    }

    @Test fun playWarnsThatAPausedGameRestartsAndLosesUnsavedProgress() {
        val body = SavePickerCopy.confirmationBody(SavePickerChoice.Play(save), "melonds", "melonDS", DateStyle(), restartsOpenGame = true)
        assertTrue(body.contains("The open game restarts."))
        assertTrue(body.contains(SavePickerCopy.restartOpen))
        assertFalse(SavePickerCopy.confirmationBody(SavePickerChoice.Play(save), "melonds", "melonDS", DateStyle()).contains(SavePickerCopy.restartOpen))
    }

    @Test fun copyWarnsAboutRestartOnlyForAnOpenGameAndItsOwnSlot() {
        for (open in listOf(false, true)) {
            for (slot in listOf("sav", "autosave")) {
                val page = state.copy(restartsOpenGame = open, ownSlots = listOf("sav"))
                val choice = SavePickerChoice.Copy(save, SaveDestination(slot, "melonds", "Device"))
                val body = SavePickerCopy.confirmationBody(choice, page.target.playerId, page.playerName, DateStyle(), page.restartsOpenGame, page.ownSlots)
                assertTrue(body.startsWith("Next time, Device loads"))
                assertEquals("open=$open slot=$slot", open && slot in page.ownSlots, body.contains(SavePickerCopy.restartOpen))
            }
        }
    }

    @Test fun aCopyNamesWhoseSlotItLandsInNotADate() {
        val argosy = SaveDestination("autosave", "azahar", "Argosy")
        val choice = SavePickerChoice.Copy(save, argosy)
        // A slot named by its day is named by its owner; the day is the save kept there.
        assertEquals("Replace Argosy’s save?", SavePickerCopy.confirmationTitle(choice, "Azahar", "Oct 8", generic = true))
        assertEquals("Next time, Argosy loads this save. Its save from Oct 8 stays on RomM.", SavePickerCopy.copyBody(argosy, "Oct 8"))
        // The copied save is named by its time, so it is never read as the slot's own save behind the dialog.
        // Dated names read mid-sentence, as the Play confirm says them.
        assertEquals("Next time, Argosy loads your save from today, 2:05 PM. Its save from yesterday, 9:30 PM stays on RomM.",
            SavePickerCopy.copyBody(argosy, "Yesterday, 9:30 PM", copied = "Today, 2:05 PM", copiedDated = true))
        assertEquals("Next time, Argosy loads your Chapter 3 save. Its save from Dec 9, 9:30 PM stays on RomM.",
            SavePickerCopy.copyBody(argosy, "Dec 9, 9:30 PM", copied = "Chapter 3"))
        assertEquals("Your save from today, 2:05 PM becomes the save in that slot.",
            SavePickerCopy.copyBody(SaveDestination("x", null, SavePickerCopy.unknown), null, "Today, 2:05 PM", copiedDated = true))
        // A slot someone named keeps its name.
        val named = SavePickerChoice.Copy(save, SaveDestination("Slot 2", "azahar", "Argosy"))
        assertEquals("Copy to Slot 2?", SavePickerCopy.confirmationTitle(named, "Azahar", "Slot 2", generic = false))
        assertEquals("Next time, Argosy loads this save. Its current save stays on RomM.", SavePickerCopy.copyBody(named.destination, SavePickerCopy.currentSave))
        // This device, an empty slot, and no known owner.
        val here = SaveDestination("sav", "azahar", SavePickerCopy.thisDevice)
        assertEquals("Copy to this device’s save?", SavePickerCopy.confirmationTitle(SavePickerChoice.Copy(save, here), "Azahar", "Empty slot", generic = true, replaces = false))
        assertEquals("Next time, this device loads this save.", SavePickerCopy.copyBody(here, null))
        val nobody = SaveDestination("sav", null, SavePickerCopy.unknown)
        assertEquals("Copy to Oct 8?", SavePickerCopy.confirmationTitle(SavePickerChoice.Copy(save, nobody), "Azahar", "Oct 8", generic = true))
        assertEquals("This becomes the save in that slot. The save from Oct 8 stays on RomM.", SavePickerCopy.copyBody(nobody, "Oct 8"))
    }

    @Test fun twoDevicesSharingASlotNameAreOneDestinationAndItsNewestSaveIsTheOneKept() {
        val zone = ZoneId.of("UTC")
        val day = { iso: String -> Instant.parse(iso).toEpochMilli() }
        // The same "sav" slot from two devices, and the save being copied in its own slot.
        val older = SavePickerSave("1", "sav", "melonds", "Steam Deck", day("2026-10-06T10:00:00Z"), 1, false, null)
        val newer = SavePickerSave("2", "sav", "melonds", "Argosy", day("2026-10-08T10:00:00Z"), 1, false, null)
        val source = SavePickerSave("3", "autosave", "melonds", "Grout", day("2026-10-09T10:00:00Z"), 1, false, null)
        val page = state.copy(saves = listOf(older, newer, source), ownSlots = listOf("sav", "title"), copying = source)
        val now = day("2026-10-25T10:00:00Z")
        val names = saveNames(page.saves, page.ownSlots, DateStyle(), now, zone)
        val destinations = page.destinations()
        // One "sav", owned by whoever wrote its newest save, and Foldcade's own empty "title".
        assertEquals(listOf("sav", "title"), destinations.map { it.slot })
        val sav = destinations.first()
        val shown = destinationName(sav, page.saves, names, page.ownSlots)
        assertEquals("Oct 8", shown)
        // RomM's copy writes over the newest save in that slot string, so that is the one named as kept.
        assertEquals("Oct 8", keptSave(sav, page.saves, shown, page.ownSlots))
        assertEquals("Next time, Argosy loads this save. Its save from Oct 8 stays on RomM.",
            SavePickerCopy.copyBody(sav, keptSave(sav, page.saves, shown, page.ownSlots)))
        // An own slot no device has used yet keeps nothing.
        val title = destinations.last()
        assertNull(keptSave(title, page.saves, destinationName(title, page.saves, names, page.ownSlots), page.ownSlots))
        // A slot someone named says its current save, not a day.
        val named = SaveDestination("Boss rush", "melonds", "Argosy")
        assertEquals(SavePickerCopy.currentSave, keptSave(named, listOf(newer.copy(slot = "Boss rush")), "Boss rush", page.ownSlots))
    }

    @Test fun emulatorFamiliesWarnOnlyWhenDifferentAndDatesAreLocal() {
        assertFalse(emulatorMismatch("retroarch.nes", "retroarch.snes"))
        assertFalse(emulatorMismatch("azahar", "azahar"))
        assertFalse(emulatorMismatch("eden", "recomp.peanuts-native"))
        assertFalse(emulatorMismatch("recomp.peanuts-native", "eden"))
        assertTrue(emulatorMismatch("recomp.peanuts-native", "recomp.other"))
        assertTrue(emulatorMismatch("azahar", "melonds"))
        val now = Instant.parse("2026-10-25T10:00:00Z").toEpochMilli()
        assertEquals("2h ago", relativeSaveWhen(now - 7_200_000, now, DateStyle(), ZoneId.of("UTC")))
        assertEquals("Oct 3", relativeSaveWhen(Instant.parse("2026-10-03T10:00:00Z").toEpochMilli(), now, DateStyle(), ZoneId.of("UTC")))
        val warning = SavePickerCopy.confirmationBody(SavePickerChoice.Play(save.copy(emulator = "azahar")), "melonds", "melonDS", DateStyle())
        assertTrue(warning.contains("Your other saves stay in Saves."))
        assertTrue(warning.contains("Made by azahar. It may not load in melonDS."))
    }

    @Test fun rowTimesAreShortTodayThenYesterdayThenTheDateWithAYearOnlyWhenItDiffers() {
        val now = Instant.parse("2026-10-25T10:00:00Z").toEpochMilli()
        val zone = ZoneId.of("UTC")
        assertEquals("Just now", relativeSaveWhen(now - 30_000, now, DateStyle(), zone))
        assertEquals("2m ago", relativeSaveWhen(now - 120_000, now, DateStyle(), zone))
        assertEquals("3h ago", relativeSaveWhen(now - 10_800_000, now, DateStyle(), zone))
        // A clock a little ahead of the server is still now, not the future.
        assertEquals("Just now", relativeSaveWhen(now + 5_000, now, DateStyle(), zone))
        val yesterday = Instant.parse("2026-10-24T23:59:00Z").toEpochMilli()
        assertEquals("Yesterday", relativeSaveWhen(yesterday, now, DateStyle(), zone))
        // It is still yesterday on the device, even though the UTC date has changed.
        assertEquals("10h ago", relativeSaveWhen(yesterday, now - 60_000, DateStyle(), ZoneId.of("Pacific/Honolulu")))
        assertEquals("Oct 23", relativeSaveWhen(Instant.parse("2026-10-23T08:00:00Z").toEpochMilli(), now, DateStyle(), zone))
        val old = Instant.parse("2025-09-30T22:25:00Z").toEpochMilli()
        assertEquals("Sep 30, 2025", relativeSaveWhen(old, now, DateStyle(), zone))
        val french = DateStyle(Locale.FRANCE, monthDayPattern = "d MMM", monthDayYearPattern = "d MMM y", is24Hour = true)
        assertEquals("30 sept. 2025", relativeSaveWhen(old, now, french, zone))
    }

    @Test fun theStatusChipHoldsFocusOnlyWhileItActsAndThePageOtherwiseStartsOnTheNewestSave() {
        val older = save.copy(id = "18", updatedAtMillis = 0)
        val opened = state.copy(index = 0, saves = listOf(save, older))
        // Syncing fine: the chip is only read, so focus starts on the newest save and stops there going up.
        assertEquals(1, opened.firstIndex)
        assertEquals(1, opened.settled().index)
        assertEquals(1, applySavePicker(opened.settled(), Meaning.MoveUp).first!!.index)
        assertEquals(1, opened.copy(health = SaveStatus.DeviceOnly(app.foldcade.language.NoDestinationWhy.NotOnRomm)).settled().index)
        // Not syncing or waiting: the chip is where setup starts, and it is reachable from the rows.
        for (health in listOf(SaveStatus.NotSyncing(SaveIssue.NoFolder), SaveStatus.Waiting(0))) {
            val needs = opened.copy(health = health)
            assertEquals(0, needs.settled().index)
            assertEquals(0, applySavePicker(needs.copy(index = 1), Meaning.MoveUp).first!!.index)
        }
        // A fixed setup moves focus off the chip that no longer acts; no saves keep it on the chip.
        assertEquals(1, opened.copy(index = 0).settled().index)
        assertEquals(0, opened.copy(saves = emptyList(), index = 2).settled().index)
        assertEquals(2, opened.copy(index = 5).settled().index)
    }

    @Test fun hintsNameOnlyTheKeysThatActOnWhatHasFocus() {
        val faces = FaceMap.standard()
        val a = promptKeyOf(faces.confirmKey)!!
        val y = actionFaces(faces).optionsGlyph
        assertEquals(listOf(HintKey(a, "Play"), HintKey(y, "Copy")), savePickerHints(state, faces))
        assertEquals(emptyList<HintKey>(), savePickerHints(state.copy(index = 0), faces))
        assertEquals(listOf(HintKey(a, "Set up")), savePickerHints(state.copy(index = 0, health = SaveStatus.NotSyncing(SaveIssue.NeedsSetup)), faces))
        assertEquals(listOf(HintKey(a, "Sync now")), savePickerHints(state.copy(index = 0, health = SaveStatus.Waiting(0)), faces))
        // The card's own Try again button carries A.
        assertEquals(emptyList<HintKey>(), savePickerHints(state.copy(error = true), faces))
        for (quiet in listOf(state.copy(loading = true), state.copy(busy = true), state.copy(confirmation = SavePickerChoice.Play(save)))) {
            assertEquals(emptyList<HintKey>(), savePickerHints(quiet, faces))
        }
        val choosing = state.copy(copying = save)
        assertEquals(listOf(HintKey(a, "Copy")), savePickerHints(choosing, faces))
        assertEquals(emptyList<HintKey>(), savePickerHints(choosing.copy(ownSlots = listOf("autosave")), faces))
    }

    @Test fun theTopScreenCountsTheSaves() {
        assertEquals("No saves on RomM yet", SavePickerCopy.count(0))
        assertEquals("1 save on RomM", SavePickerCopy.count(1))
        assertEquals("3 saves on RomM", SavePickerCopy.count(3))
    }

    @Test fun savesNameTheirEmulatorAndDeviceAsPlayersDo() {
        val save = SavePickerSave("1", "autosave", "melonds", null, 0L, 0L, false, null,
            origin = SavePickerOrigin("argosy", "AYN AYN Thor", thisDevice = false), emulatorLabel = "melonDS")
        assertEquals("Argosy on AYN Thor · melonDS", SavePickerCopy.sourceDetail(save))
        val bare = save.copy(origin = null, source = "melonds")
        assertEquals("melonDS", SavePickerCopy.source(bare))
        // Without a known name, RomM's id stays as it is.
        assertEquals("melonds", SavePickerCopy.source(bare.copy(emulatorLabel = null)))
        assertEquals("Retroid Pocket 5", SavePickerCopy.deviceName("Retroid  Pocket 5"))
    }

    @Test fun aDeviceThatSharesTheEmulatorsPrefixKeepsItsName() {
        val save = SavePickerSave("1", "slot", "retroarch.snes", "retroarch.desktop", 0L, 0L, false, null, emulatorLabel = "RetroArch")
        assertEquals("retroarch.desktop", SavePickerCopy.source(save))
        assertEquals("retroarch.desktop · RetroArch", SavePickerCopy.sourceDetail(save))
    }

    @Test fun aHeldAOpensOneConfirmationAndLeavesIt() {
        val save = SavePickerSave("1", "slot", "melonds", null, 0L, 0L, false, null)
        val state = SavePickerState(SavePickerTarget("g", "romm", "1", "melonds"), "Game", "melonDS",
            SaveStatus.Unconfirmed(app.foldcade.language.UnconfirmedWhy.FolderNotChecked), saves = listOf(save), index = 1, loading = false)
        val model = PickerModel(count = 1, rowsPerPage = 1, savePicker = state)
        val opened = reduce(model, Meaning.Activate, HostScreen.Bottom).first
        assertNotNull(opened.savePicker!!.confirmation)
        val held = reduce(opened, Meaning.Activate, HostScreen.Bottom, repeatCount = 1)
        assertEquals(opened, held.first)
        assertNull(held.second)
    }
}
