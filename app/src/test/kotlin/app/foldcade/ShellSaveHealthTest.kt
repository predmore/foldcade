package app.foldcade

import app.foldcade.api.plugin.*
import app.foldcade.host.PluginHost
import app.foldcade.language.*
import app.foldcade.localfolder.LocalFolderEntry
import app.foldcade.plugins.emulators.EmulatorsEntry
import app.foldcade.plugins.emulators.FlycastPlayer
import app.foldcade.plugins.emulators.flycastSetup
import app.foldcade.plugins.fractal.FractalEntry
import app.foldcade.plugins.fractal.FractalPlayer
import app.foldcade.plugins.melonds.MelonDsEntry
import app.foldcade.plugins.retroarch.RetroArchEntry
import app.foldcade.plugins.armsx2.ArmsX2Entry
import app.foldcade.plugins.aps3e.Aps3eEntry
import app.foldcade.plugins.azahar.AzaharEntry
import app.foldcade.plugins.duckstation.DuckStationEntry
import app.foldcade.plugins.melonds.MelonDsPlayer
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.*
import org.junit.Test

class ShellSaveHealthTest {
    @Test fun onlyVerifiedGamePadSetupHidesBothFractalPrompts() {
        val plugins = PluginHost(Dispatchers.Unconfined, MemoryCredentialStore())
        plugins.register(FractalEntry())
        val player = plugins.player(FractalPlayer.ID)!!
        val pkg = FractalPlayer.PACKAGE
        val shell = ShellController(SessionStore(MemoryPrefs()), plugins)
        shell.setInstalledApps(emptyList(), setOf(pkg), setOf(pkg))
        fun prompts(shown: Boolean) {
            assertEquals(if (shown) player.firstPlayNote else null, player.firstPlayNote(shell.model))
            assertEquals(if (shown) player.bottomScreenHint else null, player.bottomScreenHint(shell.model))
        }
        prompts(true)
        shell.setDevice(parseDeviceState("thor", mapOf("root" to "granted", "device" to DEVICE_THOR,
            "capabilities" to arrayOf("settings"), "settingFixes" to arrayOf("fractal.gamepadScreen"))))
        assertTrue(Row.SaveSetting(pkg) in emulatorShelf(shell.model).single().rows)
        prompts(true)
        for (state in FixState.entries) {
            shell.setFixStatus(pkg, FixStatus(state, FixPhase.Kept, false))
            prompts(state != FixState.Right)
        }
        shell.setFixStatus(pkg, FixStatus(FixState.Right, FixPhase.Applied, true))
        prompts(false)
        shell.setDevice(null)
        prompts(true)
        assertFalse(Row.SaveSetting(pkg) in emulatorShelf(shell.model).single().rows)
    }

    @Test fun flycastHasOnlyTheBridgeSettingAndOffersItForFullyCoveredGateReasons() {
        val plugins = PluginHost(Dispatchers.Unconfined, MemoryCredentialStore())
        plugins.register(EmulatorsEntry())
        val player = plugins.player(FlycastPlayer.ID) as FlycastPlayer
        val pkg = FlycastPlayer.PACKAGE
        player.bindBridge("content://test/tree/data")
        val shell = ShellController(SessionStore(MemoryPrefs()), plugins)
        shell.setInstalledApps(emptyList(), setOf(pkg), setOf(pkg))
        assertTrue(emulatorShelf(shell.model).isEmpty())
        shell.setDevice(parseDeviceState("thor", mapOf("root" to "granted", "device" to DEVICE_THOR,
            "capabilities" to arrayOf("settings"), "settingFixes" to arrayOf("flycast.vmuPerGame"))))
        assertEquals(listOf(Row.SaveSetting(pkg)), emulatorShelf(shell.model).single().rows)
        val game = Game("romm", "12", player.platformId, Availability.Cached, "Dreamcast game")
        shell.ingestLibrary("romm", listOf(GridEntry(game.remoteKey, game.label, "", game.platformId, null, false, game)), emptyList())
        val id = homeGameId(game.backendId, game.remoteKey)
        val target = SavePickerTarget(id, game.backendId, game.remoteKey, player.id)
        shell.presentSavePicker(SavePickerState(target, game.label, player.displayName, shell.saveHealthOf(id)))
        fun check(config: String, state: FixState, covered: Boolean) {
            val reason = flycastSetup(("[config]\n" + config).toByteArray(), "TEST")!!
            shell.noteSaveReachable(game, player.id, false, SpotFact.Unresolved(SpotIssue.PlayerSetup, reason))
            shell.setFixStatus(pkg, FixStatus(state, FixPhase.None, false))
            val health = shell.model.savePicker!!.health as SaveStatus.NotSyncing
            assertEquals(if (covered) pkg else null, health.settingPackage)
            assertEquals(if (covered) SettingFix.Flycast.option else reason, health.detail)
            assertEquals(if (covered) Effect.ShowSaveSetting(pkg) else Effect.OpenPlayer(player.id), shell.savePickerFix(target))
        }
        val flags = listOf("PerGameVmu = no", "UsePhysicalVmuMemory = yes", "Dreamcast.AutoLoadState = yes")
        for (flag in flags) check(flag, FixState.Wrong, true)
        check(flags.joinToString("\n"), FixState.Wrong, true)
        check("Dreamcast.VMUPath = custom", FixState.Unknown, false)
        check("PerGameVmu = no\nDreamcast.VMUPath = custom", FixState.Wrong, false)
        check("PerGameVmu = no", FixState.Unknown, false)
        assertNotNull(shell.model.openSettingPlayer(pkg))
    }

    @Test fun saveFixPollAndRepairUseOnlyInstalledAlternatesIncludingSharedRows() {
        val plugins = PluginHost(Dispatchers.Unconfined, MemoryCredentialStore())
        plugins.register(MelonDsEntry())
        plugins.register(ArmsX2Entry())
        plugins.register(RetroArchEntry())
        val shell = ShellController(SessionStore(MemoryPrefs()), plugins)
        val installs = mapOf(SettingFix.Melon to "me.magnum.melonds.nightly",
            SettingFix.Arms to "com.armsx2.nightly", SettingFix.Retro to "com.retroarch.ra32")
        shell.setInstalledApps(emptyList(), plugins.playerPackageNames(), installs.values.toSet())
        shell.setDevice(parseDeviceState("thor", mapOf("root" to "granted", "device" to DEVICE_THOR,
            "capabilities" to arrayOf("settings"), "settingFixes" to installs.keys.map { it.id }.toTypedArray())))
        shell.refreshPlayerSaves()
        for ((fix, pkg) in installs) {
            val player = plugins.playerIds().mapNotNull(plugins::player).last { pkg in it.packageNames }
            assertNotEquals(pkg, player.packageNames.first())
            assertEquals(pkg, shell.settingPackage(player.id))
            val wrong = FixStatus(FixState.Wrong, FixPhase.None, false)
            shell.setFixStatus(pkg, wrong)
            if (fix == SettingFix.Arms) {
                assertEquals(pkg, shell.model.setupPackage(shell.settingPackage(player.id), fix))
                continue
            }
            val incident = SaveIncident("wrong:$pkg", IncidentKind.WrongFolder, player.saveFolderId(), player.displayName,
                emptyList(), null, null, Evidence(EvidenceKind.SessionWrite, "another folder"), 100, besideGame = fix == SettingFix.Melon)
            shell.setSaveProtection(emptyMap(), listOf(incident))
            assertEquals(pkg, shell.openSaveFix(incident, null, player.id).settingPackage)
            assertNotNull(shell.model.openSettingPlayer(pkg, shell::saveNoticePlayerId))
            shell.setFixStatus(pkg, wrong, busy = true)
            assertNull(shell.model.saveFix?.settingPackage)
            shell.setFixStatus(pkg, wrong)
            assertEquals(pkg, shell.model.saveFix?.settingPackage)
        }
    }

    @Test fun aPausedStorageRestoreShowsNotSyncingOnHomeAndInTheOpenSavesPage() {
        val prefs = MemoryPrefs()
        val store = SessionStore(prefs).apply { setRommOrigin("https://romm.example") }
        val plugins = PluginHost(Dispatchers.Unconfined, MemoryCredentialStore())
        plugins.register(LocalFolderEntry())
        plugins.register(MelonDsEntry())
        val player = plugins.playersFor("nintendo-ds").single()
        (player as SaveFolderHolder).bindSaveFolder("content://saves")
        val shell = ShellController(store, plugins)
        shell.setInstalledApps(emptyList(), plugins.playerPackageNames(), plugins.playerPackageNames())
        val game = Game("romm", "12", "nintendo-ds", Availability.Cached, "Tetris")
        shell.ingestLibrary("romm", listOf(GridEntry(game.remoteKey, game.label, "", game.platformId, null, false, game)), emptyList())
        val id = homeGameId(game.backendId, game.remoteKey)
        val route = shell.launchRoute(id)!!
        val target = SavePickerTarget(id, game.backendId, game.remoteKey, player.id)
        val before = shell.saveHealthOf(id)
        assertFalse(before.needsAttention)
        shell.presentSavePicker(SavePickerState(target, game.label, player.displayName, before, loading = false))

        val due = StorageRestoreDue.forRoute(route, store.rommOrigin()!!, player, "sav")
        store.markStorageSaveRestore(due)
        assertEquals(before, shell.saveHealthOf(id))
        assertNull(store.answerStorageSaveRestore(StorageRestoreProblem.CannotPlace(due), DialogButton.PlayWithoutSaveSync))
        shell.noteStorageSaveSyncChanged()

        val health = shell.saveHealthOf(id) as SaveStatus.NotSyncing
        assertTrue(health.needsAttention)
        assertTrue(health.needsRommSaveChoice)
        assertEquals(Copy.savesNotSyncing, saveStatusLine(health))
        assertEquals(health, shell.model.savePicker?.health)
        assertEquals("Pick a save from RomM to sync again.", SavePickerCopy.explanation(health))
        assertTrue(SessionStore(prefs).storageSaveSyncPaused(route))

        val incident = SaveIncident("WrongFolder:melonds", IncidentKind.WrongFolder, player.saveFolderId(), player.displayName,
            listOf(id), FolderRef("primary:saves", "saves"), null, Evidence(EvidenceKind.SessionWrite, "another folder"), 100)
        shell.setSaveProtection(emptyMap(), listOf(incident))
        assertEquals(SaveStatus.Problem(incident), shell.saveHealthOf(id))
        val problemPage = shell.model.savePicker!!
        assertEquals(SaveStatus.Problem(incident), problemPage.health)
        assertEquals(Effect.FixSavePicker(target), applySavePicker(problemPage, Meaning.Activate).second)
        shell.setSaveProtection(emptyMap(), emptyList())
        assertEquals(health, shell.model.savePicker?.health)

        store.setRommOrigin("https://different.example")
        assertEquals(before, shell.saveHealthOf(id))
        store.clearRommOrigin()
        assertEquals(health.copy(destination = NoDestinationWhy.SignedOut, detail = SaveRouteCopy.signedOut), shell.saveHealthOf(id))
        store.setRommOrigin(due.origin)
        assertTrue(store.clearStorageSaveRestore(due.copy(withoutSync = true)))
        shell.noteStorageSaveSyncChanged()
        assertEquals(before, shell.saveHealthOf(id))
        assertEquals(before, shell.model.savePicker?.health)
    }

    @Test fun aRepairCloseDialogExpiresWithItsWaitingState() {
        val store = SessionStore(MemoryPrefs()).apply { setRommOrigin("https://romm.example") }
        val shell = ShellController(store, PluginHost(Dispatchers.Unconfined, MemoryCredentialStore()))
        val game = Game("romm", "12", "nintendo-ds", Availability.Cached, "Tetris")
        val root = FolderRef("primary:saves", "saves")
        val waiting = SaveIncident("WrongFolder:melonds", IncidentKind.WrongFolder, "melonds", "melonDS", emptyList(),
            root, null, Evidence(EvidenceKind.SessionWrite, "Saved beside the ROM"), 100, repair = RepairState.WaitingForClose())
        shell.setSaveProtection(emptyMap(), listOf(waiting))
        val page = shell.openSaveFix(waiting, null, "melonds", owner = game)
        assertNull(shell.touchSaveFix(0))
        val confirmation = shell.model.dialog!!
        assertEquals(waiting.id, confirmation.subject)
        assertTrue(DialogButton.ContinueFix in confirmation.buttons)
        shell.setSaveProtection(emptyMap(), listOf(waiting.copy(repair = RepairState.WaitingForClose(backupsKept = true))))
        assertEquals(confirmation, shell.model.dialog)

        val done = waiting.copy(repair = RepairState.Done, automaticDone = true)
        shell.setSaveProtection(emptyMap(), listOf(done))
        assertNull(shell.model.dialog)
        assertEquals(Effect.FinishSaveFix(waiting.id), shell.touchSaveFix(0))

        val manualClose = closeGameDialog(page.screen).copy(subject = waiting.id)
        shell.showDialog(manualClose)
        val shown = shell.model.dialog!!
        shell.setSaveProtection(emptyMap(), listOf(done))
        assertEquals(shown, shell.model.dialog)
    }

    @Test fun aSecondMelonDsGamesHeroUsesTheOriginalBesideRomIncident() {
        val plugins = PluginHost(Dispatchers.Unconfined, MemoryCredentialStore())
        plugins.register(LocalFolderEntry())
        val entry = MelonDsEntry()
        plugins.register(entry)
        val player = entry.player
        player.bindSaveFolder("content://com.android.externalstorage.documents/tree/primary%3Asaves")
        val shell = ShellController(SessionStore(MemoryPrefs()), plugins)
        shell.setInstalledApps(emptyList(), player.packageNames.toSet(), player.packageNames.toSet())
        val gameA = Game("romm", "12", player.platformId, Availability.Cached, "Game A")
        val gameB = gameA.copy(remoteKey = "13", label = "Game B")
        shell.ingestLibrary("romm", listOf(gameA, gameB).map {
            GridEntry(it.remoteKey, it.label, "", it.platformId, null, false, it)
        }, emptyList())
        val bound = FolderRef("primary:saves", "saves")
        val live = FolderRef("primary:ROMs", "ROMs")
        val evidence = Evidence(EvidenceKind.SessionWrite, "Game A saved beside the ROM")
        val gameAId = homeGameId(gameA.backendId, gameA.remoteKey)
        val incident = SaveIncident("WrongFolder:${player.saveFolderId()}:$gameAId", IncidentKind.WrongFolder, player.saveFolderId(),
            player.displayName, listOf(gameAId), bound, live, evidence, 500, besideGame = true)
        shell.setSaveProtection(mapOf(player.saveFolderId() to LocationFact.Mismatch(bound, null, evidence, 500)), listOf(incident))
        val health = shell.saveHealthOf(homeGameId(gameB.backendId, gameB.remoteKey))
        assertEquals(SaveStatus.Problem(incident), health)
        assertEquals("melonDS is saving somewhere else", saveStatusLine(health))
    }

    @Test fun anAndroidAppKeepsItsOwnSavesWithoutAPlayerRoute() {
        val shell = ShellController(SessionStore(MemoryPrefs()), PluginHost(Dispatchers.Unconfined, MemoryCredentialStore()))
        shell.setInstalledApps(listOf(LaunchableApp("example.game", "Android game", true)), emptySet())
        assertEquals(SaveStatus.Unconfirmed(UnconfirmedWhy.AppKeepsSaves), shell.saveHealthOf(androidHomeId("example.game")))
        assertFalse(shell.plainApp(androidHomeId("example.game")))
    }

    @Test fun aPlainAndroidAppIsNotAGameWithSaves() {
        val shell = ShellController(SessionStore(MemoryPrefs()), PluginHost(Dispatchers.Unconfined, MemoryCredentialStore()))
        shell.setInstalledApps(listOf(LaunchableApp("example.store", "App store", false)), emptySet())
        assertTrue(shell.plainApp(androidHomeId("example.store")))
    }

    @Test fun aRefreshThatCantSayWhyKeepsTheReasonALaunchFound() {
        val plugins = PluginHost(Dispatchers.Unconfined, MemoryCredentialStore())
        plugins.register(LocalFolderEntry())
        val entry = MelonDsEntry()
        plugins.register(entry)
        val player = entry.players.single()
        (player as SaveFolderHolder).bindSaveFolder("content://test/tree/saves")
        val shell = ShellController(SessionStore(MemoryPrefs()), plugins)
        shell.setInstalledApps(emptyList(), player.packageNames.toSet(), player.packageNames.toSet())
        val game = Game("romm", "12", player.platformId, Availability.Cached, "Tetris")
        shell.ingestLibrary("romm", listOf(GridEntry(game.remoteKey, game.label, "", game.platformId, null, false, game)), emptyList())
        val id = homeGameId(game.backendId, game.remoteKey)
        val unchecked = shell.saveHealthOf(id)
        val reason = SpotFact.Unresolved(SpotIssue.CardNotFolder, "Pick a folder card.")
        shell.noteSaveReachable(game, player.id, false, reason)
        val found = shell.saveHealthOf(id)
        assertNotEquals(unchecked, found)
        shell.noteSaveReachable(game, player.id, false, null, keepKnownSpot = true)
        assertEquals(found, shell.saveHealthOf(id))
        // A launch with no reason still replaces it.
        shell.noteSaveReachable(game, player.id, false, null)
        assertNotEquals(found, shell.saveHealthOf(id))
    }

    @Test fun aServiceRefreshClearsSignedOutStatusWithoutRestartingAndCanInvalidateAReceipt() {
        val plugins = PluginHost(Dispatchers.Unconfined, MemoryCredentialStore())
        plugins.register(LocalFolderEntry())
        val entry = MelonDsEntry()
        plugins.register(entry)
        val player = entry.players.single()
        (player as SaveFolderHolder).bindSaveFolder("content://test/tree/saves")
        val store = SessionStore(MemoryPrefs())
        val shell = ShellController(store, plugins)
        shell.setInstalledApps(emptyList(), player.packageNames.toSet(), player.packageNames.toSet())
        val game = Game("romm", "12", player.platformId, Availability.Cached, "Tetris")
        shell.ingestLibrary("romm", listOf(GridEntry(game.remoteKey, game.label, "", game.platformId, null, false, game)), emptyList())
        val id = homeGameId(game.backendId, game.remoteKey)
        val root = FolderRef("primary:saves", "saves")
        val checked = LocationFact.Verified(root, Evidence(EvidenceKind.SessionWrite, "saved here"), 100)
        shell.setSaveProtection(mapOf(player.saveFolderId() to checked), emptyList())
        shell.noteSaveReachable(game, player.id, true)
        shell.setSaveDestination(game, OffDeviceFact.OnRomm(200))
        shell.setSaveService("romm", SaveServiceState.SignedOut)
        assertEquals(SaveStatus.NotSyncing(destination = NoDestinationWhy.SignedOut), shell.saveHealthOf(id))
        shell.setSaveService("romm", SaveServiceState.Ready)
        assertEquals(SaveStatus.Protected(200, 100), shell.saveHealthOf(id))
        shell.setSaveDestination(game, OffDeviceFact.Unknown)
        assertFalse(shell.saveHealthOf(id) is SaveStatus.Protected)
        val incident = SaveIncident("WrongFolder:melonds", IncidentKind.WrongFolder, player.saveFolderId(), player.displayName,
            emptyList(), root, null, checked.evidence, 200)
        shell.setSaveProtection(mapOf(player.saveFolderId() to checked), listOf(incident))
        shell.openSaveFix(incident, "Choose the folder", player.id)
        shell.setSaveProtection(mapOf(player.saveFolderId() to checked), emptyList(), replace = false)
        assertEquals(RepairState.Done, shell.model.saveFix!!.resolved!!.repair)
        // Opened with no game to choose a save for, the finished page only closes.
        assertEquals(Effect.FinishSaveFix(incident.id, openSaves = false), reduce(shell.model, Meaning.Activate).second)
        assertFalse(shell.openSaveFix(incident, "Choose the folder", player.id, owner = game).hasRommDestination)
        assertFalse(shell.openSaveFix(incident, "Choose the folder", player.id).hasRommDestination)
        store.setRommOrigin("https://romm.example")
        assertFalse(shell.openSaveFix(incident, "Choose the folder", player.id, owner = game.copy(backendId = "local-folder")).hasRommDestination)
        assertTrue(shell.openSaveFix(incident, "Choose the folder", player.id, owner = game).hasRommDestination)
        // Opened from Settings or R1 with no game, an emulator-wide incident still belongs to RomM once it is set up.
        assertTrue(shell.openSaveFix(incident, "Choose the folder", player.id).hasRommDestination)
        assertTrue(shell.openSaveFix(incident, "Choose the folder", player.id, owner = game).hasRommDestination)
        shell.setSaveProtection(mapOf(player.saveFolderId() to checked), listOf(incident.copy(repair = RepairState.Done)))
        assertEquals(Effect.FinishSaveFix(incident.id), reduce(shell.model, Meaning.Activate).second)
    }

    @Test fun healthAndNoticesStayQuietUntilAnEmulatorIsKnownToBeInstalled() {
        val plugins = PluginHost(Dispatchers.Unconfined, MemoryCredentialStore())
        plugins.register(LocalFolderEntry())
        val retro = RetroArchEntry()
        val melon = MelonDsEntry()
        plugins.register(retro)
        plugins.register(melon)
        val notices = SaveSetupNotices()
        lateinit var shell: ShellController
        shell = ShellController(SessionStore(MemoryPrefs()), plugins, onSaveHealthChanged = { players ->
            notices.update(players)
            shell.setNotices(notices.notices(100))
        })
        val platforms = listOf("game-boy-advance", "snes", "nintendo-ds")
        val games = platforms.mapIndexed { index, platform -> Game("romm", index.toString(), platform, Availability.Cached, platform) }
        shell.ingestLibrary("romm", games.map { GridEntry(it.remoteKey, it.label, "", it.platformId, null, false, it) }, emptyList())
        fun assertQuiet(game: Game) {
            assertNull(shell.savePlayer(GameRoute(homeGameId(game.backendId, game.remoteKey), game, game)))
            assertEquals(SaveStatus.Unconfirmed(app.foldcade.language.UnconfirmedWhy.NoPlayer), shell.saveHealthOf(homeGameId(game.backendId, game.remoteKey)))
        }
        // The catalog may arrive before the first installed-app scan.
        games.forEach(::assertQuiet)
        assertTrue(shell.model.notices.isEmpty())
        assertTrue(shell.model.playerSaves.none { it.installed })
        shell.model.playerSaves.forEach { setting ->
            assertEquals(RowControl.Value(Copy.choose, opens = true), rowControl(Row.PlayerSave(setting.playerId), shell.model))
        }
        val packages = plugins.playerPackageNames()
        shell.setInstalledApps(emptyList(), packages, installedPlayers = emptySet())
        games.forEach(::assertQuiet)
        assertTrue(shell.model.notices.isEmpty())

        val melonPackage = melon.players.single().packageNames.first()
        shell.setInstalledApps(emptyList(), packages, installedPlayers = setOf(melonPackage))
        games.take(2).forEach(::assertQuiet)
        assertEquals("melonds", shell.model.notices.single().savePlayerId)
        assertEquals(SaveStatus.NotSyncing(SaveIssue.NoFolder), shell.saveHealthOf(homeGameId("romm", "2")))
        val retroSetting = shell.model.playerSaves.first { it.label == "RetroArch" }
        assertFalse(retroSetting.installed)
        assertEquals(RowControl.Value(Copy.choose, opens = true), rowControl(Row.PlayerSave(retroSetting.playerId), shell.model))

        val retroPackage = retro.players.first().packageNames.first()
        shell.setInstalledApps(emptyList(), packages, installedPlayers = setOf(melonPackage, retroPackage))
        games.forEach {
            assertEquals(SaveStatus.NotSyncing(SaveIssue.NoFolder), shell.saveHealthOf(homeGameId(it.backendId, it.remoteKey)))
        }
        assertEquals(Copy.savesNotSyncingEmulatorsBody(2), shell.model.notices.single().body)
        // Settings › Emulators and Set up saves count the same two the notice does.
        assertEquals(SaveSetupCopy.toGo(2), rowText(Row.SaveSetup, shell.model).value)
        assertEquals(2, savesDue(shell.model).size)
        assertTrue(shell.model.playerSaves.first { it.label == "RetroArch" }.installed)

        // An uninstall removes it from the merged notice and clears its cached tile health.
        shell.setInstalledApps(emptyList(), packages, installedPlayers = setOf(melonPackage))
        games.take(2).forEach(::assertQuiet)
        assertEquals("melonds", shell.model.notices.single().savePlayerId)
        shell.setInstalledApps(emptyList(), packages, installedPlayers = emptySet())
        games.forEach(::assertQuiet)
        assertTrue(shell.model.notices.isEmpty())
    }

    @Test fun edenHasOneSettingsRowAndItsHeldGrantChangesSaveHealth() {
        val plugins = PluginHost(Dispatchers.Unconfined, MemoryCredentialStore())
        plugins.register(LocalFolderEntry())
        val entry = app.foldcade.plugins.eden.EdenEntry()
        plugins.register(entry)
        val shell = ShellController(SessionStore(MemoryPrefs()), plugins)
        val pkg = entry.player.packageNames.first()
        shell.setInstalledApps(emptyList(), setOf(pkg), setOf(pkg))
        shell.setSignedIn(listOf(SignedInBackend("romm", "RomM")))
        shell.setEden(mapOf("eden" to EdenSetting(false, pkg)))
        val game = Game("romm", "35", entry.player.platformId, Availability.Cached, "Fantasy Life i")
        shell.ingestLibrary("romm", listOf(GridEntry(game.remoteKey, game.label, "", game.platformId, null, false, game)), emptyList())
        val id = homeGameId(game.backendId, game.remoteKey)
        assertEquals(SaveStatus.NotSyncing(SaveIssue.NoFolder), shell.saveHealthOf(id))
        assertEquals(listOf("eden", "eden-duo"), shell.model.playerSaves.map { it.playerId })
        // No folder yet, so no Check row.
        assertEquals(listOf(Row.PlayerSave("eden"), Row.EdenFolder("eden")), emulatorShelf(shell.model).single().rows)
        entry.player.bindSaveFolder("content://eden/tree/root")
        shell.setEden(mapOf("eden" to EdenSetting(true, pkg)))
        assertEquals(SaveStatus.Unconfirmed(app.foldcade.language.UnconfirmedWhy.FolderNotChecked), shell.saveHealthOf(id))
        shell.noteSaveReachable(game, entry.player.id, true)
        assertEquals(SaveStatus.Unconfirmed(app.foldcade.language.UnconfirmedWhy.FolderNotChecked), shell.saveHealthOf(id))
        entry.player.bindSaveFolder("")
        shell.setEden(mapOf("eden" to EdenSetting(false, pkg)))
        assertEquals(SaveStatus.NotSyncing(SaveIssue.NoFolder), shell.saveHealthOf(id))
    }

    @Test fun hostedSetupIsTheOnlyStandingIssueWithoutADuckStationDataFolder() {
        val plugins = PluginHost(Dispatchers.Unconfined, MemoryCredentialStore())
        plugins.register(LocalFolderEntry())
        val duck = DuckStationEntry()
        plugins.register(duck)
        var setupPlayers = emptyMap<String, String>()
        val shell = ShellController(SessionStore(MemoryPrefs()), plugins, onSaveHealthChanged = { setupPlayers = it })
        shell.setInstalledApps(emptyList(), plugins.playerPackageNames(), plugins.playerPackageNames())
        val game = Game("romm", "42", "playstation", Availability.Cached, "Game")
        shell.ingestLibrary("romm", listOf(GridEntry(game.remoteKey, game.label, "", game.platformId, null, false, game)), emptyList())
        val id = homeGameId(game.backendId, game.remoteKey)
        assertEquals(SaveStatus.NotSyncing(SaveIssue.HostedFolder), shell.saveHealthOf(id))
        assertEquals(mapOf(duck.player.id to duck.player.displayName), setupPlayers)
        duck.player.bindHostedFolder("content://hosted", true)
        shell.refreshPlayerSaves()
        assertEquals(SaveStatus.Unconfirmed(app.foldcade.language.UnconfirmedWhy.FolderNotChecked), shell.saveHealthOf(id))
        assertTrue(setupPlayers.isEmpty())
        assertFalse(shell.model.playerSaves.single().chosen)
    }

    @Test fun checkedHostedCardWithoutRomMReceiptShowsTheSameStatusInHeroAndSaves() {
        val plugins = PluginHost(Dispatchers.Unconfined, MemoryCredentialStore())
        plugins.register(LocalFolderEntry())
        val duck = DuckStationEntry().also(plugins::register).player
        val folder = treeUri("app.foldcade.saves", HostedFolders.rootId(duck.id))
        duck.bindHostedFolder(folder, true)
        val protection = SaveProtectionStore(Files.createTempDirectory("hosted-health"))
        val key = duck.saveFolderId()
        val shell = ShellController(SessionStore(MemoryPrefs()), plugins)
        shell.hostedCardChecked = { player, game -> protection.hostedCardChecked(player.saveFolderId(), game) }
        shell.setInstalledApps(emptyList(), duck.packageNames.toSet(), duck.packageNames.toSet())
        val game = Game("romm", "36", duck.platformId, Availability.Cached, "Castlevania")
        val other = game.copy(remoteKey = "37", label = "Other game")
        shell.ingestLibrary("romm", listOf(game, other).map {
            GridEntry(it.remoteKey, it.label, "", it.platformId, null, true, it)
        }, emptyList())
        val id = homeGameId(game.backendId, game.remoteKey)
        val target = SavePickerTarget(id, game.backendId, game.remoteKey, duck.id, 1)
        val root = FolderRef(storageIdentity(folder), duck.hostedFolderTitle)
        val evidence = Evidence(EvidenceKind.HostedOpen, "Castlevania_1.mcd")
        shell.setSaveProtection(mapOf(key to LocationFact.Bound(root)), emptyList())
        assertEquals(SaveStatus.Unconfirmed(UnconfirmedWhy.FolderNotChecked), shell.saveHealthOf(id))

        protection.verified(key, root, evidence, 100, duck.packageNames.single(), 1, null, hostedGame = game)
        shell.setSaveProtection(mapOf(key to LocationFact.Verified(root, evidence, 100)), emptyList())
        shell.setSaveDestination(game, OffDeviceFact.Unknown)
        val status = SaveStatus.Unconfirmed(UnconfirmedWhy.RommCopyUnconfirmed)
        assertEquals(status, shell.saveHealthOf(id))
        assertEquals(status, shell.savePickerHealth(target))
        val hero = HeroSubject.Item(HeroItem(id, game.label, "PlayStation"))
        val checked = "Save checked · No RomM copy confirmed"
        assertTrue(heroFactText(hero, shell.saveHealthOf(id), TileActivity.Synced(SyncMark.Synced, 200)).text.startsWith(checked))
        assertEquals(checked, SavePickerCopy.header(shell.savePickerHealth(target)))
        assertEquals(SaveStatus.Unconfirmed(UnconfirmedWhy.GameNotChecked),
            shell.saveHealthOf(homeGameId(other.backendId, other.remoteKey)))

        // Thor #447 UX: after Storage removed the save, the hero must not say RomM has no copy beside "Your save is on RomM".
        val store = SessionStore(MemoryPrefs())
        val restoring = ShellController(store, plugins).apply {
            hostedCardChecked = shell.hostedCardChecked
            setInstalledApps(emptyList(), duck.packageNames.toSet(), duck.packageNames.toSet())
            ingestLibrary("romm", listOf(game).map { GridEntry(it.remoteKey, it.label, "", it.platformId, null, true, it) }, emptyList())
            setSaveProtection(mapOf(key to LocationFact.Verified(root, evidence, 100)), emptyList())
            setSaveDestination(game, OffDeviceFact.Unknown)
        }
        store.setRommOrigin("http://romm.test")
        store.markStorageSaveRestore(StorageRestoreDue.forRoute(GameRoute(id, game, game), "http://romm.test", duck, "memcard"))
        restoring.noteStorageSaveSyncChanged()
        val due = restoring.saveHealthOf(id)
        assertEquals(SaveStatus.Unconfirmed(UnconfirmedWhy.RestoreDue), due)
        assertEquals("Save on RomM · comes back when you play", saveStatusLine(due))

        shell.noteSaveReachable(game, duck.id, true)
        assertEquals(status, shell.saveHealthOf(id))
        shell.setSaveDestination(game, OffDeviceFact.NothingYet)
        assertEquals(SaveStatus.NothingYet, shell.savePickerHealth(target))
        shell.setSaveDestination(game, OffDeviceFact.OnRomm(200))
        assertEquals(SaveStatus.Protected(200, 100), shell.saveHealthOf(id))
        shell.noteSaveReachable(game, duck.id, false)
        assertEquals(SaveStatus.NotSyncing(SaveIssue.NoSlot, SpotIssue.NoTitleId), shell.saveHealthOf(id))
    }

    @Test fun aLargeCatalogChecksPlayerSetupOncePerPlatformAndSkipsUnchangedResumeRefreshes() {
        val player = CountingSavePlayer()
        val plugins = countingPlugins(player)
        var scans = 0
        var setupPlayers = emptyMap<String, String>()
        val shell = ShellController(SessionStore(MemoryPrefs()), plugins, onSaveHealthChanged = {
            scans += 1
            setupPlayers = it
        })
        shell.setInstalledApps(emptyList(), plugins.playerPackageNames(), plugins.playerPackageNames())
        shell.refreshPlayerSaves()
        player.folderChecks = 0
        val games = List(2_000) { Game("romm", it.toString(), player.platformId, Availability.Cached, "Game $it") }
        shell.ingestLibrary("romm", games.map {
            GridEntry(it.remoteKey, it.label, "", it.platformId, null, true, it)
        }, emptyList())
        assertEquals(mapOf(player.id to player.displayName), setupPlayers)
        assertTrue("Setup checks must not grow with the catalog: ${player.folderChecks}", player.folderChecks <= 4)
        assertEquals(0, player.declarationReads) // Standing notices never ask for per-game slots.
        val scanned = scans
        repeat(4) { shell.refreshPlayerSaves() }
        assertEquals(scanned, scans)
        shell.setUnsyncedSaves("romm", setOf("0"))
        shell.noteSaveReachable(games.first(), player.id, false)
        assertEquals(scanned, scans) // Waiting and NoSlot only change game state.
    }

    @Test fun tileAndHeroReuseGameDeclarationsUntilSaveConfigurationChanges() {
        val player = CountingSavePlayer()
        player.bindSaveFolder("content://first")
        val store = SessionStore(MemoryPrefs()).apply { setPlayerSaveFolder(player.id, "content://first") }
        val plugins = countingPlugins(player)
        val shell = ShellController(store, plugins)
        shell.setInstalledApps(emptyList(), plugins.playerPackageNames(), plugins.playerPackageNames())
        shell.refreshPlayerSaves()
        val games = List(2) { Game("romm", it.toString(), player.platformId, Availability.Cached, "Game $it") }
        shell.ingestLibrary("romm", games.map {
            GridEntry(it.remoteKey, it.label, "", it.platformId, null, true, it)
        }, emptyList())
        val game = games.first()
        val id = homeGameId(game.backendId, game.remoteKey)
        val shown = ShelfGame(id, game.label, "", platformId = game.platformId)
        assertEquals(SaveStatus.Unconfirmed(app.foldcade.language.UnconfirmedWhy.FolderNotChecked), shell.saveHealthAt(0, shown))
        val reads = player.declarationReads
        assertTrue(reads > 0)
        repeat(100) {
            assertEquals(SaveStatus.Unconfirmed(app.foldcade.language.UnconfirmedWhy.FolderNotChecked), shell.saveHealthAt(0, shown))
            assertEquals(SaveStatus.Unconfirmed(app.foldcade.language.UnconfirmedWhy.FolderNotChecked), shell.saveHealthOf(id))
        }
        assertEquals(reads, player.declarationReads)
        shell.saveHealthOf(homeGameId("romm", "1"))
        assertTrue(player.declarationReads > reads)
        shell.noteSaveReachable(game, player.id, false)
        assertEquals(SaveStatus.NotSyncing(SaveIssue.NoSlot, app.foldcade.language.SpotIssue.NoTitleId), shell.saveHealthOf(id))
        player.bindSaveFolder("content://second")
        store.setPlayerSaveFolder(player.id, "content://second")
        shell.refreshPlayerSaves() // Folder changed even though the row still reads Folder set.
        assertEquals(SaveStatus.Unconfirmed(app.foldcade.language.UnconfirmedWhy.FolderNotChecked), shell.saveHealthOf(id))
        shell.setSaveSync(emptyMap(), mapOf(player.id to "Finish setup"))
        assertEquals(SaveStatus.NotSyncing(SaveIssue.NeedsSetup), shell.saveHealthOf(id))
        shell.setSaveSync(emptyMap(), emptyMap())
        assertEquals(SaveStatus.Unconfirmed(app.foldcade.language.UnconfirmedWhy.FolderNotChecked), shell.saveHealthOf(id))
    }

    private class CountingSavePlayer(private val delegate: MelonDsPlayer = MelonDsPlayer()) :
        Player by delegate, SaveFolderHolder by delegate {
        var declarationReads = 0
        var folderChecks = 0
        override fun saveDeclarations(game: Game): List<SaveDeclaration> {
            declarationReads += 1
            return delegate.saveDeclarations(game)
        }
        override fun hasSaveFolder(): Boolean {
            folderChecks += 1
            return delegate.hasSaveFolder()
        }
    }

    private fun countingPlugins(player: Player) = PluginHost(Dispatchers.Unconfined, MemoryCredentialStore()).apply {
        register(LocalFolderEntry())
        register(object : PluginEntry {
            override val apiVersion = PLUGIN_API_VERSION
            override val apiMinor = PLUGIN_API_MINOR
            override val players = listOf(player)
        })
    }

    @Test fun unavailableGameSlotsKeepTheirBadgeWithoutAnEmulatorSetupNotice() {
        val plugins = PluginHost(Dispatchers.Unconfined, MemoryCredentialStore())
        plugins.register(LocalFolderEntry())
        plugins.register(ArmsX2Entry())
        plugins.register(Aps3eEntry())
        plugins.register(AzaharEntry())
        var setupPlayers = emptyMap<String, String>()
        val shell = ShellController(SessionStore(MemoryPrefs()), plugins, onSaveHealthChanged = { setupPlayers = it })
        shell.setInstalledApps(emptyList(), plugins.playerPackageNames(), plugins.playerPackageNames())
        val games = plugins.playerIds().mapIndexed { index, id ->
            val player = plugins.player(id)!!
            (player as SaveFolderHolder).bindSaveFolder("content://$id")
            Game("romm", index.toString(), player.platformId, Availability.Cached, "Game $index")
        }
        // A folder bound in the plugin reaches Settings once its owner refreshes, as every pick does.
        shell.refreshPlayerSaves()
        shell.ingestLibrary("romm", games.map { game ->
            GridEntry(game.remoteKey, game.label, "", game.platformId, null, false, game)
        }, emptyList())
        for (game in games) {
            val player = shell.savePlayer(GameRoute(homeGameId(game.backendId, game.remoteKey), game, game))!!
            shell.noteSaveReachable(game, player.id, false)
            val health = shell.saveHealthOf(homeGameId(game.backendId, game.remoteKey))
            assertEquals(SaveStatus.NotSyncing(SaveIssue.NoSlot, app.foldcade.language.SpotIssue.NoTitleId), health)
            assertTrue(health.needsAttention)
            assertEquals(Copy.savesNotSyncing, saveHealthLine(health))
            assertTrue(setupPlayers.isEmpty())
        }
        val arms = shell.savePlayer(games.first { it.platformId == "playstation-2" }.let { GameRoute(homeGameId(it.backendId, it.remoteKey), it, it) })!!
        shell.setSaveSync(mapOf(arms.id to SaveSyncState.NeedsSetup("Choose a folder card")))
        assertEquals(mapOf(arms.id to arms.displayName), setupPlayers)
    }

    @Test fun addingAnUnconfiguredServerGameToHomeKeepsItsFreshSetupNotice() {
        val plugins = PluginHost(Dispatchers.Unconfined, MemoryCredentialStore())
        plugins.register(LocalFolderEntry())
        plugins.register(MelonDsEntry())
        val notices = SaveSetupNotices()
        lateinit var shell: ShellController
        shell = ShellController(SessionStore(MemoryPrefs()), plugins, onSaveHealthChanged = { players ->
            notices.update(players)
            shell.setNotices(notices.notices(100))
        })
        shell.setInstalledApps(emptyList(), plugins.playerPackageNames(), plugins.playerPackageNames())
        shell.applyHomeAddNew(false)
        val game = Game("romm", "42", "nintendo-ds", Availability.Cached, "New game")
        shell.ingestLibrary("romm", listOf(GridEntry(game.remoteKey, game.label, "", game.platformId, null, true, game)), emptyList())
        assertTrue(shell.model.notices.isEmpty())
        shell.openHomeAll()
        val index = (0 until shell.model.count).single { shell.homeFace(it)?.title == game.label }
        shell.touchCell(index, HostScreen.Bottom)
        shell.onMeaning(Meaning.Options, HostScreen.Bottom)
        fun activate(row: Row) {
            val panel = shell.model.panel!!
            val rowIndex = panelRows(panel, shell.model).indexOf(row)
            assertTrue(rowIndex >= 0)
            if (panel.index != rowIndex) shell.touchPanel(rowIndex, HostScreen.Bottom)
            shell.onMeaning(Meaning.Activate, HostScreen.Bottom)
        }
        activate(Row.AddToCollection)
        val home = Row.Collection(HOME_ROOT, Copy.home)
        activate(home)
        assertEquals("melonds", shell.model.notices.single().savePlayerId)
    }

    @Test fun retroArchSystemsShareOneStandingNoticeAndItsSettingsFix() {
        val plugins = PluginHost(Dispatchers.Unconfined, MemoryCredentialStore())
        plugins.register(LocalFolderEntry())
        val retro = RetroArchEntry()
        plugins.register(retro)
        var setupPlayers = emptyMap<String, String>()
        val shell = ShellController(SessionStore(MemoryPrefs()), plugins, onSaveHealthChanged = { setupPlayers = it })
        shell.setInstalledApps(emptyList(), plugins.playerPackageNames(), plugins.playerPackageNames())
        val players = retro.players.take(2)
        val entries = players.mapIndexed { index, player ->
            val game = Game("romm", index.toString(), player.platformId, Availability.RemoteOnly, "Game $index")
            GridEntry(game.remoteKey, game.label, "", game.platformId, null, false, game, "game$index.rom")
        }
        shell.ingestLibrary("romm", entries, emptyList())
        val setting = shell.model.playerSaves.single()
        assertEquals(mapOf(setting.playerId to setting.label), setupPlayers)
        for (player in players) assertEquals(setting.playerId, shell.saveNoticePlayerId(player.id))
    }

    @Test fun healthFollowsFoldedCopiesAndSurvivesTransientMarksThenClearsOnUpload() {
        val plugins = PluginHost(Dispatchers.Unconfined, MemoryCredentialStore())
        plugins.register(LocalFolderEntry())
        val melon = MelonDsEntry()
        plugins.register(melon)
        var setupPlayers = emptyMap<String, String>()
        val shell = ShellController(SessionStore(MemoryPrefs()), plugins, onSaveHealthChanged = { setupPlayers = it })
        shell.setInstalledApps(emptyList(), plugins.playerPackageNames(), plugins.playerPackageNames())
        val player = plugins.playersFor("nintendo-ds").first()
        val server = Game("romm", "42", "nintendo-ds", Availability.Cached, "Tetris")
        val other = server.copy(remoteKey = "43", label = "Puzzle")
        val local = server.copy(backendId = "local-folder", remoteKey = "tree", availability = Availability.LocalOnly)
        fun entry(game: Game, file: String) = GridEntry(game.remoteKey, game.label, "", game.platformId, null, true, game, file)
        shell.ingestLibrary("romm", listOf(entry(server, "Tetris.nds"), entry(other, "Puzzle.nds")), emptyList())
        shell.ingestLibrary("local-folder", listOf(entry(local, "Tetris.nds")), emptyList())
        val id = homeGameId("local-folder", "tree")
        assertEquals(SaveStatus.NotSyncing(SaveIssue.NoFolder), shell.saveHealthOf(id))
        assertEquals(mapOf(player.id to player.displayName), setupPlayers) // Two server games, one player notice.
        shell.noteSaveReachable(server, player.id, false)
        (player as SaveFolderHolder).bindSaveFolder("content://saves")
        shell.refreshPlayerSaves()
        assertEquals(SaveStatus.Unconfirmed(app.foldcade.language.UnconfirmedWhy.FolderNotChecked), shell.saveHealthOf(id))
        assertTrue(setupPlayers.isEmpty())
        shell.setUnsyncedSaves("romm", setOf("42"))
        assertEquals(SaveStatus.Waiting(0), shell.saveHealthOf(id))
        val until = shell.noteActivity("romm", "42", GameActivity.Synced(SyncResult(SyncOutcome.Queued)), 100)!!
        assertEquals(SaveStatus.Waiting(0), shell.saveHealthOf(id))
        shell.expireActivity("romm", "42", until)
        assertEquals(SaveStatus.Waiting(0), shell.saveHealthOf(id))
        shell.setUnsyncedSaves("romm", emptySet())
        assertEquals(SaveStatus.Unconfirmed(app.foldcade.language.UnconfirmedWhy.FolderNotChecked), shell.saveHealthOf(id))
        shell.noteSaveReachable(server, player.id, false)
        assertEquals(SaveStatus.NotSyncing(SaveIssue.NoSlot, app.foldcade.language.SpotIssue.NoTitleId), shell.saveHealthOf(id))
        shell.noteSaveReachable(server, player.id, true)
        assertEquals(SaveStatus.Unconfirmed(app.foldcade.language.UnconfirmedWhy.FolderNotChecked), shell.saveHealthOf(id))
    }

    @Test fun aSaveWaitingForTheServerStaysVisibleAfterItsEmulatorIsUninstalled() {
        val plugins = PluginHost(Dispatchers.Unconfined, MemoryCredentialStore())
        plugins.register(LocalFolderEntry())
        plugins.register(MelonDsEntry())
        val shell = ShellController(SessionStore(MemoryPrefs()), plugins)
        shell.setInstalledApps(emptyList(), plugins.playerPackageNames(), plugins.playerPackageNames())
        val game = Game("romm", "42", "nintendo-ds", Availability.Cached, "Tetris")
        shell.ingestLibrary("romm", listOf(GridEntry(game.remoteKey, game.label, "", game.platformId, null, false, game)), emptyList())
        val id = homeGameId("romm", "42")
        shell.setUnsyncedSaves("romm", setOf("42"))
        shell.setInstalledApps(emptyList(), plugins.playerPackageNames(), installedPlayers = emptySet())
        assertNull(shell.savePlayer(GameRoute(homeGameId(game.backendId, game.remoteKey), game, game)))
        assertEquals(SaveStatus.Waiting(0), shell.saveHealthOf(id))
        shell.setUnsyncedSaves("romm", emptySet())
        assertEquals(SaveStatus.Unconfirmed(app.foldcade.language.UnconfirmedWhy.NoPlayer), shell.saveHealthOf(id))
    }
}
