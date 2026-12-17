package app.foldcade

import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.GamePage
import app.foldcade.api.plugin.GameQuery
import app.foldcade.api.plugin.FirmwareBytes
import app.foldcade.api.plugin.LaunchRequest
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.api.plugin.LibraryBackend
import app.foldcade.api.plugin.ListedPlatform
import app.foldcade.api.plugin.MemoryCredentialStore
import app.foldcade.api.plugin.ObservedSaves
import app.foldcade.api.plugin.PLUGIN_API_MINOR
import app.foldcade.api.plugin.PLUGIN_API_VERSION
import app.foldcade.api.plugin.PlacedSave
import app.foldcade.api.plugin.Placement
import app.foldcade.api.plugin.Player
import app.foldcade.api.plugin.PlayerIntent
import app.foldcade.api.plugin.PluginException
import app.foldcade.api.plugin.PluginEntry
import app.foldcade.api.plugin.GameFileReader
import app.foldcade.api.plugin.SaveDeclaration
import app.foldcade.api.plugin.SaveFolderAccess
import app.foldcade.api.plugin.SaveFolderPart
import app.foldcade.api.plugin.SaveSet
import app.foldcade.api.plugin.SaveSlot
import app.foldcade.api.plugin.StartDisplay
import app.foldcade.api.plugin.SyncOutcome
import app.foldcade.api.plugin.SyncResult
import app.foldcade.host.PluginHost
import app.foldcade.language.*
import app.foldcade.plugins.duckstation.DuckStationCardSettings
import app.foldcade.plugins.duckstation.DuckStationPlayer
import app.foldcade.plugins.emulators.EmulatorsEntry
import app.foldcade.plugins.emulators.FlycastPlayer
import app.foldcade.plugins.explus.ExPlusEntry
import app.foldcade.plugins.melonds.MelonDsPlayer
import app.foldcade.plugins.retroarch.RetroArchEntry
import app.foldcade.plugins.retroarch.RetroArchPlayer
import app.foldcade.plugins.retroarch.SHARED_STORAGE
import app.foldcade.plugins.romm.RommStorageRestore
import app.foldcade.plugins.romm.RommRepairSave
import app.foldcade.plugins.romm.ROMM_LIBRARY_ID
import app.foldcade.plugins.recomp.PeanutsRecompPlayer
import app.foldcade.plugins.recomp.RecompEntry
import app.foldcade.plugins.eden.EdenPlayer
import app.foldcade.romm.rommSaveHash
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertArrayEquals
import org.junit.Test

/** A folder copy that plays keeps its saves on the server copy of the same file. */
class LaunchSavesTest {
    @Test fun dualScreenPlayAnywayDoesNotRegisterAReturnOverAnUnfinishedRead() = runTest {
        val launch = LaunchSaves(saves, plugins, awaitLoad = {})
        for (player in app.foldcade.plugins.gbads.GbaDsEntry().players + app.foldcade.plugins.gbads.RetroDsEntry().players) {
            val game = owner.copy(platformId = player.platformId)
            val unlinked = launch.prepare(GameRoute("gba", game, game), player, local)
            assertTrue(unlinked.skipSaveReturn && unlinked.spots.isEmpty() && unlinked.unprotectedSession)
            player.bindBridge(null)
            val prepared = launch.prepare(GameRoute("gba", game, game), player, local, syncing = false)
            assertTrue(prepared.skipSaveReturn)
            assertTrue(prepared.spots.isEmpty())
        }
    }

    @Test fun swap2RequiresAnExplicitBypassWhenTheLinkedBridgeIsUnavailable() = runTest {
        val player = app.foldcade.plugins.swap2native.Swap2NativePlayer()
        val game = owner.copy(platformId = "nintendo-switch-2")
        val route = GameRoute("swap", game, game)
        var linked = false
        val launch = LaunchSaves(saves, plugins, dataTreeLinked = { linked }, awaitLoad = {})
        assertTrue(launch.prepare(route, player, local).spots.isEmpty())
        linked = true
        val failure = runCatching { launch.prepare(route, player, local) }.exceptionOrNull()
        assertEquals(HokkaidoCopy.unavailable, (failure as UnresolvedSaveNotPlaced).detail)
        assertTrue(failure.incompatible)
        assertTrue(launch.prepare(route, player, local, syncing = false).skipSaveReturn)
    }

    @Test fun swap2OffersBypassForExcludedSavesButNeverForAnOpenGame() = runTest {
        val player = app.foldcade.plugins.swap2native.Swap2NativePlayer()
        player.bindBridge(folderDocumentUri(treeUri(DEBUG_SAVES, DATA_ID), SWAP2_HOME))
        val game = owner.copy(platformId = "nintendo-switch-2")
        val route = GameRoute("swap", game, game)
        docs.names[local.uri] = "Game [04007EF01F8AE000].nup"
        var reply = mapOf<String, Any?>("ok" to false, "error" to "unsupported")
        val bridge = SaveBridge(DeviceTransport { _, _, _, _ -> reply }) { true }
        val launch = LaunchSaves(PlayerSaves(docs, Marks(marks), backups, handover, bridge = bridge), plugins, awaitLoad = {})
        val excluded = runCatching { launch.prepare(route, player, local) }.exceptionOrNull()
        assertTrue(excluded is UnresolvedSaveNotPlaced && excluded.incompatible)
        assertTrue(launch.prepare(route, player, local, syncing = false).skipSaveReturn)
        reply = mapOf("ok" to true, "root" to "granted", "installed" to true, "game" to true,
            "open" to false, "journal" to false, "titleBusy" to false)
        assertTrue(runCatching { launch.prepare(route, player, local) }.exceptionOrNull() is HokkaidoNotPlaced)
    }

    @Test fun swap2WithAnUnknownTitleOffersOnlyTheDeviceOnlyBypass() = runTest {
        val player = app.foldcade.plugins.swap2native.Swap2NativePlayer()
        player.bindBridge(folderDocumentUri(treeUri(DEBUG_SAVES, DATA_ID), SWAP2_HOME))
        val game = owner.copy(platformId = "nintendo-switch-2")
        val route = GameRoute("swap", game, game)
        // No bracketed title id, and not a readable game file either.
        docs.names[local.uri] = "Game.nup"
        val bridge = SaveBridge(DeviceTransport { _, _, _, _ -> mapOf("ok" to true, "root" to "granted", "installed" to true,
            "game" to false, "open" to false, "journal" to false, "titleBusy" to false) }) { true }
        val launch = LaunchSaves(PlayerSaves(docs, Marks(marks), backups, handover, bridge = bridge), plugins, awaitLoad = {})
        val failure = runCatching { launch.prepare(route, player, local) }.exceptionOrNull()
        assertEquals(SWAP2_UNKNOWN_TITLE, (failure as UnresolvedSaveNotPlaced).detail)
        assertTrue(failure.incompatible)
        assertTrue(launch.prepare(route, player, local, syncing = false).skipSaveReturn)
    }

    @Test fun swap2KeepsTheLostReturnUntilItsBridgeIsBack() = runTest {
        val player = app.foldcade.plugins.swap2native.Swap2NativePlayer()
        val game = owner.copy(platformId = "nintendo-switch-2")
        val folder = folderDocumentUri(treeUri(DEBUG_SAVES, DATA_ID), SWAP2_HOME)
        val spot = SaveSpot("savedata", folder, "game.zip", listOf(SaveFolderPart("04007EF01F8AE000", "saves/04007EF01F8AE000")))
        val pending = LibraryReturn(game.backendId, game, player, listOf(spot), local.uri)
        val store = SessionStore(MemoryPrefs())
        suspend fun retry() = reconcilePendingSaveReturn(store, pending, unreachable = {}) {
            returnSpots(saves, it) == listOf(spot)
        }
        assertFalse(retry())
        assertNotNull(store.pendingSaveReturn("server\u000012"))
        player.bindBridge(folder)
        assertTrue(retry())
        assertNull(store.pendingSaveReturn("server\u000012"))
    }

    @Test
    fun pendingFlycastReturnSkipsVmuSetupAndContinuesLaunch() = runBlocking {
        val player = EmulatorsEntry().players.filterIsInstance<FlycastPlayer>().single()
        player.bindBridge("content://flycast/data")
        val game = Game("server", "12", "dreamcast", Availability.Cached, "Previous disc")
        val next = game.copy(remoteKey = "13", label = "Next disc")
        val launch = LaunchSaves(saves, plugins, awaitLoad = {})
        val store = SessionStore(MemoryPrefs())
        for (end in listOf(null, 123L)) {
            val record = LibraryReturn("romm", game, player, emptyList(), "content://previous", sessionEndedAtMillis = end).encode()
            store.rememberFlycastReturn("server\u000012", record)
            if (store.canAutoApplyFlycastVmu(running = false)) error("must not offer or switch cards")
            val prepared = launch.prepare(GameRoute("next", next, next), player, local)
            assertEquals(local, prepared.target)
            assertTrue(prepared.spots.isEmpty())
            assertEquals(listOf(record), store.pendingSaveReturns())
        }
    }

    @Test
    fun flycastSetupResumesWhenIdleEvenWithAnotherPlayersReturn() {
        val store = SessionStore(MemoryPrefs())
        assertFalse(store.canAutoApplyFlycastVmu(running = true))
        assertTrue(store.canAutoApplyFlycastVmu(running = false))
        store.setPendingSaveReturn("other", """{"player":"other"}""")
        assertTrue(store.canAutoApplyFlycastVmu(running = false))
    }

    @Test
    fun flycastSettingsRefusesSetupWithAPendingReturn() {
        val store = SessionStore(MemoryPrefs())
        val record = """{"player":"${FlycastPlayer.ID}"}"""
        store.rememberFlycastReturn("server\u000012", record)
        var message = ""
        val allowed = store.canChangeFlycastVmu(running = false, saveFlowLocked = false) { message = it }
        assertFalse(allowed)
        assertTrue(message.contains("Finish your last game"))
        assertEquals(listOf(record), store.pendingSaveReturns())
    }

    @Test
    fun finishedFlycastReturnAllowsIdleSettingsButDefersAutomaticSetup() {
        val store = SessionStore(MemoryPrefs())
        val record = """{"player":"${FlycastPlayer.ID}","sessionEndedAtMillis":123}"""
        store.rememberFlycastReturn("server\u000012", record)
        assertFalse(store.canAutoApplyFlycastVmu(running = false))
        assertFalse(store.canChangeFlycastVmu(running = true, saveFlowLocked = false) {})
        assertFalse(store.canChangeFlycastVmu(running = false, saveFlowLocked = true) {})
        assertTrue(store.canChangeFlycastVmu(running = false, saveFlowLocked = false) { error(it) })
        assertEquals(listOf(record), store.pendingSaveReturns())
    }

    @Test fun unpublishedSlotPlaysTheLocalGameWithoutCaptureOrAnUploadPromise() {
        val prepared = unavailableSlotLaunch(local, owner)
        assertEquals(local, prepared.target)
        assertTrue(prepared.spots.isEmpty())
        assertNull(prepared.baseline)
        assertTrue(prepared.skipSaveReturn)
        assertFalse(prepared.storageRestoreSkipped)
        val notice = slotUnavailableNotice(owner)
        assertTrue(notice.body.contains(owner.label))
        assertFalse(notice.body.contains(app.foldcade.language.Copy.offlineSaveBody))
    }

    @Test fun storageRestoresTheHeadBeforeLaunchEvenWhenOrdinaryNegotiationWouldDoNothing() = runBlocking {
        val route = GameRoute("folded", play, owner)
        val prefs = MemoryPrefs()
        val due = StorageRestoreDue.forRoute(route, "http://romm.test", Melon, "sav")
        SessionStore(prefs).apply { setRommOrigin(due.origin); markStorageSaveRestore(due) }
        val restarted = SessionStore(prefs)
        assertEquals(due, restarted.storageSaveRestore(GameRoute("separate", play, play)))
        assertTrue(restarted.storageSaveRestorePending(owner))
        server.toPlace = "newest from RomM"
        val working = "$SAVES/Tetris DS (USA).sav"
        docs.files[working] = "written outside Foldcade".toByteArray()
        var fetched = 0
        val launch = LaunchSaves(saves, plugins,
            firmwareAvailable = { _, _, _ -> false },
            storageRestoreDue = restarted::storageSaveRestore,
            clearStorageRestore = { restored ->
                assertEquals("newest from RomM", docs.files.getValue(working).decodeToString())
                assertEquals(due, restored)
                restarted.clearStorageSaveRestore(restored)
            },
            fetchStorageHead = { game, mark, _, place ->
                fetched++
                assertEquals(owner, game)
                assertEquals(due, mark)
                assertEquals(due, restarted.storageSaveRestore(route))
                assertTrue(place(PlacedSave("sav", "lib://server", md5Hex(server.toPlace!!.toByteArray()))))
                assertEquals(due, restarted.storageSaveRestore(route))
                RommStorageRestore.Restored
            },
            awaitLoad = { awaiting += it },
        )
        val prepared = launch.prepare(route, Melon, local)
        assertEquals(owner, prepared.owner)
        assertEquals(1, fetched)
        assertEquals(listOf(Melon.saveFolderId()), awaiting)
        assertTrue(server.calls.isEmpty())
        val backup = Files.walk(backups).use { stream -> stream.filter(Files::isRegularFile).toList().single() }
        assertEquals("written outside Foldcade", Files.readString(backup))
        assertNull(SessionStore(prefs).storageSaveRestore(route))
    }

    @Test fun offlineStorageRestoreStopsEvenWithSyncDeclinedAndKeepsItsMark() = runBlocking {
        val route = GameRoute("folded", play, owner)
        val store = SessionStore(MemoryPrefs())
        val due = StorageRestoreDue.forRoute(route, "http://romm.test", Melon, "sav")
        store.setRommOrigin(due.origin)
        store.markStorageSaveRestore(due)
        val launch = LaunchSaves(saves, plugins, storageRestoreDue = store::storageSaveRestore,
            clearStorageRestore = { error("Cannot clear a failed restore") },
            fetchStorageHead = { _, _, _, _ -> throw PluginException.Unavailable("offline") },
            awaitLoad = { error("Nothing placed") })
        val result = runCatching { launch.prepare(route, Melon, local, syncing = false) }
        assertEquals(StorageRestoreProblem.Unavailable, (result.exceptionOrNull() as StorageRestoreStop).problem)
        assertEquals(due, store.storageSaveRestore(route))
        assertTrue(server.calls.isEmpty())
        assertTrue(docs.files.isEmpty())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun slowStorageRestoreCanFinishAfterThePlayerRetries() = runTest {
        val route = GameRoute("folded", play, owner)
        val due = StorageRestoreDue.forRoute(route, "http://romm.test", Melon, "sav")
        val store = SessionStore(MemoryPrefs()).apply { setRommOrigin(due.origin); markStorageSaveRestore(due) }
        val progress = mutableListOf<Boolean>()
        val working = "$SAVES/Tetris DS (USA).sav"
        server.toPlace = "newest from RomM"
        val launch = LaunchSaves(saves, plugins, firmwareAvailable = { _, _, _ -> false },
            storageRestoreDue = store::storageSaveRestore,
            storageRestoreProgress = { progress += it },
            clearStorageRestore = {
                assertEquals("newest from RomM", docs.files.getValue(working).decodeToString())
                store.clearStorageSaveRestore(it)
            },
            fetchStorageHead = { _, _, _, place ->
                assertTrue(progress.last())
                delay(90_000)
                assertEquals(due, store.storageSaveRestore(route))
                assertTrue(place(PlacedSave("sav", "lib://server", md5Hex(server.toPlace!!.toByteArray()))))
                RommStorageRestore.Restored
            },
            awaitLoad = { })

        val stopped = runCatching { launch.prepare(route, Melon, local) }.exceptionOrNull() as StorageRestoreStop
        assertEquals(StorageRestoreProblem.Unavailable, stopped.problem)
        assertEquals(20_000L, testScheduler.currentTime)
        assertEquals(due, store.storageSaveRestore(route))
        assertTrue(docs.files.isEmpty())

        val cancelled = withTimeoutOrNull(25_000) { launch.prepare(route, Melon, local, retryStorageRestore = true) }
        assertNull(cancelled)
        assertEquals(due, store.storageSaveRestore(route))
        assertTrue(docs.files.isEmpty())

        assertEquals(owner, launch.prepare(route, Melon, local, retryStorageRestore = true).owner)
        assertNull(store.storageSaveRestore(route))
        assertEquals(listOf(true, false, true, false, true, false), progress)
    }

    @Test fun serverFailuresPointToSignInOrTheMissingLink() = runBlocking {
        val route = GameRoute("folded", play, owner)
        val due = StorageRestoreDue.forRoute(route, "http://romm.test", Melon, "sav")
        val store = SessionStore(MemoryPrefs()).apply { setRommOrigin(due.origin); markStorageSaveRestore(due) }
        for ((error, expected) in listOf(
            PluginException.NotAuthenticated("Sign in") to StorageRestoreProblem.Unavailable,
            PluginException.ProtocolMismatch("6", "Unsupported RomM") to StorageRestoreProblem.Unavailable,
            PluginException.NotFound("ROM no longer exists") to StorageRestoreProblem.MissingOwner(due),
        )) {
            val launch = LaunchSaves(saves, plugins, storageRestoreDue = store::storageSaveRestore,
                clearStorageRestore = { error("Nothing was placed") },
                fetchStorageHead = { _, _, _, _ -> throw error },
                awaitLoad = { error("Nothing was placed") })
            val stopped = runCatching { launch.prepare(route, Melon, local) }.exceptionOrNull() as StorageRestoreStop
            assertEquals(expected, stopped.problem)
            assertEquals(due, store.storageSaveRestore(route))
        }
        assertTrue(docs.files.isEmpty())
    }

    @Test fun storageRestoreMarkSurvivesDownloadWithoutVerifiedPlacement() = runBlocking {
        val route = GameRoute("folded", play, owner)
        val store = SessionStore(MemoryPrefs())
        val due = StorageRestoreDue.forRoute(route, "http://romm.test", Melon, "sav")
        store.setRommOrigin(due.origin)
        store.markStorageSaveRestore(due)
        server.toPlace = "newest from RomM"
        docs.failWrites = true
        val launch = LaunchSaves(saves, plugins, storageRestoreDue = store::storageSaveRestore,
            clearStorageRestore = { error("Must verify placement first") },
            fetchStorageHead = { _, _, _, place ->
                assertFalse(place(PlacedSave("sav", "lib://server", md5Hex(server.toPlace!!.toByteArray()))))
                RommStorageRestore.Restored
            },
            awaitLoad = { error("Nothing placed") })
        val result = runCatching { launch.prepare(route, Melon, local) }
        assertEquals(StorageRestoreProblem.CannotPlace(due), (result.exceptionOrNull() as StorageRestoreStop).problem)
        assertEquals(due, store.storageSaveRestore(route))
        assertTrue(server.calls.isEmpty())
    }

    @Test fun aMissingStorageHeadClearsTheMarkOnlyAfterThePlayerConfirms() = runBlocking {
        val route = GameRoute("folded", play, owner)
        val due = StorageRestoreDue.forRoute(route, "http://romm.test", Melon, "sav")
        val store = SessionStore(MemoryPrefs()).apply { setRommOrigin(due.origin); markStorageSaveRestore(due) }
        val launch = LaunchSaves(saves, plugins, storageRestoreDue = store::storageSaveRestore,
            clearStorageRestore = { error("A missing head needs consent") },
            fetchStorageHead = { _, _, _, _ -> RommStorageRestore.NoHead },
            awaitLoad = { error("Nothing placed") })
        val stopped = runCatching { launch.prepare(route, Melon, local) }.exceptionOrNull() as StorageRestoreStop
        assertEquals(StorageRestoreProblem.NoHead(due), stopped.problem)
        assertEquals(due, store.storageSaveRestore(route))
        assertNotNull(store.answerStorageSaveRestore(stopped.problem, DialogButton.NotNow))
        assertEquals(due, store.storageSaveRestore(route))
        assertTrue(server.calls.isEmpty())
        assertNull(store.answerStorageSaveRestore(stopped.problem, DialogButton.StartWithoutIt))
        assertNull(store.storageSaveRestore(route))
        assertEquals(owner, launch.prepare(route, Melon, local).owner)
        assertEquals(listOf("prepareSaves:${owner.remoteKey}"), server.calls)
    }

    @Test fun aMissingOwnerCanBePassedOnlyByChoosingToPlayWithoutSync() = runBlocking {
        val original = GameRoute("folded", play, owner)
        val due = StorageRestoreDue.forRoute(original, "http://romm.test", Melon, "sav")
        val replacement = owner.copy(remoteKey = "replacement")
        val route = GameRoute("refolded", play, replacement)
        val prefs = MemoryPrefs()
        val store = SessionStore(prefs).apply { setRommOrigin(due.origin); markStorageSaveRestore(due) }
        val working = "$SAVES/Tetris DS (USA).sav"
        docs.files[working] = "remaining working copy".toByteArray()
        val launch = LaunchSaves(saves, plugins, storageRestoreDue = SessionStore(prefs)::storageSaveRestore,
            fetchStorageHead = { _, _, _, _ -> error("The new ROM id cannot restore the old save") },
            awaitLoad = { error("Nothing placed") })

        val stopped = runCatching { launch.prepare(route, Melon, local) }.exceptionOrNull() as StorageRestoreStop
        assertEquals(StorageRestoreProblem.MissingOwner(due), stopped.problem)
        assertNotNull(store.answerStorageSaveRestore(stopped.problem, DialogButton.NotNow))
        assertNotNull(store.answerStorageSaveRestore(stopped.problem, DialogButton.StartWithoutIt))
        assertEquals(due, store.storageSaveRestore(route))
        assertNull(store.answerStorageSaveRestore(stopped.problem, DialogButton.PlayWithoutSaveSync))
        assertEquals(due.copy(withoutSync = true), SessionStore(prefs).storageSaveRestore(route))
        assertTrue(launch.prepare(route, Melon, local).storageRestoreSkipped)
        assertTrue(launch.prepare(GameRoute("separate", play, play), Melon, local).storageRestoreSkipped)
        assertTrue(store.storageSaveRestorePending(play))
        assertEquals("remaining working copy", docs.files.getValue(working).decodeToString())
        assertTrue(server.calls.isEmpty())
    }

    @Test fun aServerSaveWithoutAFolderMappingStopsBeforePlacement() = runBlocking {
        val player = object : Player by Melon {
            override fun findSaveFolderParts(slot: String, game: GameFileReader, folder: SaveFolderAccess) =
                listOf(app.foldcade.api.plugin.SaveFolderPart("this-game-folder", "data"))
        }
        val route = GameRoute("folded", play, owner)
        val due = StorageRestoreDue.forRoute(route, "http://romm.test", player, "sav")
        val store = SessionStore(MemoryPrefs()).apply { setRommOrigin(due.origin); markStorageSaveRestore(due) }
        val mismatched = saveZip(mapOf("another-games-folder/save.dat" to byteArrayOf(1)))
        assertTrue(player.canPlaceSave(due.slot, mismatched))
        var queried = false
        val launch = LaunchSaves(saves, plugins, storageRestoreDue = store::storageSaveRestore,
            clearStorageRestore = { error("No verified placement") },
            fetchStorageHead = { _, _, placingPlayer, _ ->
                queried = true
                assertFalse(placingPlayer.canPlaceSave(due.slot, mismatched))
                throw PluginException.SaveFormatMismatch()
            },
            awaitLoad = { error("Nothing placed") })

        val stopped = try {
            launch.prepare(route, player, local)
            error("The incompatible save should have stopped the launch")
        } catch (failure: StorageRestoreStop) {
            failure
        }
        assertTrue(queried)
        assertEquals(StorageRestoreProblem.CannotPlace(due), stopped.problem)
        assertTrue(docs.files.isEmpty())
        assertEquals(due, store.storageSaveRestore(route))
        assertNull(store.answerStorageSaveRestore(stopped.problem, DialogButton.PlayWithoutSaveSync))
        assertTrue(launch.prepare(route, player, local).storageRestoreSkipped)
        assertTrue(store.storageSaveRestorePending(owner))
        assertTrue(server.calls.isEmpty())
    }

    @Test fun aStorageRestoreForAnotherPlayerStopsBeforeAnyPreparation() = runBlocking {
        val route = GameRoute("folded", play, owner)
        val due = StorageRestoreDue.forRoute(route, "http://romm.test", Melon, "sav")
        val store = SessionStore(MemoryPrefs()).apply { setRommOrigin(due.origin); markStorageSaveRestore(due) }
        val other = object : Player by Melon { override val id = "other" }
        val launch = LaunchSaves(saves, plugins, storageRestoreDue = store::storageSaveRestore,
            protectionGate = { _, _, _ -> error("Wrong player") },
            fetchStorageHead = { _, _, _, _ -> error("Wrong player") },
            awaitLoad = { error("Nothing placed") })
        val stopped = runCatching { launch.prepare(route, other, local) }.exceptionOrNull() as StorageRestoreStop
        assertEquals(StorageRestoreProblem.DifferentPlayer(due), stopped.problem)
        assertEquals(due, store.storageSaveRestore(route))
    }

    @Test fun signingOutFencesTheWorkingSaveAndAnotherServerCanReuseTheRomId() {
        val route = GameRoute("folded", play, owner)
        val due = StorageRestoreDue.forRoute(route, "http://first.test", Melon, "sav")
        val second = due.copy(origin = "http://second.test")
        val prefs = MemoryPrefs()
        val store = SessionStore(prefs)
        // An older build stored this under the ROM id alone.
        prefs.edit().putString("storage_save_restore:${due.ownerId}", due.encode()).commit()
        val playerSaves = PlayerSaves(docs, Marks(marks), backups, handover, storageRestorePending = store::storageSaveRestorePending)
        val spot = saves.spots(Melon, owner, local).single()
        val working = "$SAVES/Tetris DS (USA).sav"
        docs.files[working] = "remaining working copy".toByteArray()
        store.setRommOrigin(due.origin)
        store.clearRommOrigin()
        assertNull(store.storageSaveRestore(route))
        assertTrue(store.storageSaveRestorePending(owner))
        assertTrue(playerSaves.changedSince(owner.backendId, owner, Melon, listOf(spot)).slots.isEmpty())
        store.setRommOrigin(second.origin)
        assertNull(store.storageSaveRestore(route))
        assertFalse(store.storageSaveRestorePending(owner))
        assertFalse(store.storageSaveRestorePending(play))
        assertFalse(store.storageSaveRestorePending(owner.copy(remoteKey = "different-game")))
        assertEquals(1, playerSaves.changedSince(owner.backendId, owner, Melon, listOf(spot)).slots.size)
        assertNotNull(store.answerStorageSaveRestore(StorageRestoreProblem.NoHead(due), DialogButton.StartWithoutIt))
        store.markStorageSaveRestore(second)
        assertEquals(second, store.storageSaveRestore(route))
        store.setRommOrigin(due.origin)
        assertEquals(due, store.storageSaveRestore(route))
        assertTrue(playerSaves.changedSince(owner.backendId, owner, Melon, listOf(spot)).slots.isEmpty())
        assertNull(store.answerStorageSaveRestore(StorageRestoreProblem.NoHead(due), DialogButton.StartWithoutIt))
        store.setRommOrigin(second.origin)
        assertEquals(second, store.storageSaveRestore(route))
        assertTrue(store.storageSaveRestorePending(owner))
        assertEquals("remaining working copy", docs.files.getValue(working).decodeToString())
    }

    @Test fun aStaleChoiceAsksThePlayerToRetryWithoutChangingTheNewRestore() {
        val route = GameRoute("folded", play, owner)
        val due = StorageRestoreDue.forRoute(route, "http://romm.test", Melon, "sav")
        val store = SessionStore(MemoryPrefs()).apply { setRommOrigin(due.origin); markStorageSaveRestore(due) }
        val dialog = StorageRestoreProblem.MissingOwner(due)
        val current = due.copy(slot = "changed")
        store.markStorageSaveRestore(current)
        val stop = store.answerStorageSaveRestore(dialog, DialogButton.PlayWithoutSaveSync)
        assertEquals(StorageRestoreProblem.CannotPlace(), stop)
        assertEquals(current, store.storageSaveRestore(route))
        assertFalse(store.storageSaveSyncPaused(route))
    }

    @Test fun aCorruptStorageRecordDoesNotBreakRestoreOrCaptureChecks() {
        val route = GameRoute("folded", play, owner)
        val due = StorageRestoreDue.forRoute(route, "http://romm.test", Melon, "sav")
        val prefs = MemoryPrefs()
        val store = SessionStore(prefs).apply { setRommOrigin(due.origin) }
        prefs.edit().putString("storage_save_restore:broken", "garbage")
            .putInt("storage_save_restore:wrong-type", 7).commit()
        assertNull(store.storageSaveRestore(route))
        assertFalse(store.storageSaveRestorePending(owner))
        store.markStorageSaveRestore(due)
        assertEquals(due, store.storageSaveRestore(route))
        assertTrue(store.storageSaveRestorePending(owner))
    }

    @Test fun changingServersDuringTheFetchKeepsTheOldRecordAndWorkingFiles() = runBlocking {
        val route = GameRoute("folded", play, owner)
        val due = StorageRestoreDue.forRoute(route, "http://first.test", Melon, "sav")
        val store = SessionStore(MemoryPrefs()).apply { setRommOrigin(due.origin); markStorageSaveRestore(due) }
        server.toPlace = "original server"
        val stopped = LaunchSaves(saves, plugins, storageRestoreDue = store::storageSaveRestore,
            clearStorageRestore = { error("The original server no longer owns the launch") },
            fetchStorageHead = { _, _, _, place ->
                store.setRommOrigin("http://second.test")
                assertFalse(place(PlacedSave("sav", "lib://server", md5Hex(server.toPlace!!.toByteArray()))))
                RommStorageRestore.Restored
            },
            awaitLoad = { error("Nothing placed") })
        assertTrue(runCatching { stopped.prepare(route, Melon, local) }.exceptionOrNull() is StorageRestoreStop)
        assertTrue(docs.files.isEmpty())
        assertNull(store.storageSaveRestore(route))
        store.setRommOrigin(due.origin)
        assertEquals(due, store.storageSaveRestore(route))
    }

    @Test fun aStorageRestoreBacksUpFragmentsLeftByAnInterruptedFolderDeletion() = runBlocking {
        val route = GameRoute("folded", play, owner)
        val player = object : Player by Melon {
            override fun findSaveFolderParts(slot: String, game: GameFileReader, folder: SaveFolderAccess) =
                listOf(app.foldcade.api.plugin.SaveFolderPart("", "data"))
        }
        val slot = "sav"
        val due = StorageRestoreDue.forRoute(route, "http://romm.test", player, slot)
        val store = SessionStore(MemoryPrefs()).apply { setRommOrigin(due.origin); markStorageSaveRestore(due) }
        val folder = "$SAVES/data"
        docs.folders += folder
        val spot = saves.spots(player, owner, local).single()
        val original = mapOf("one" to byteArrayOf(1), "two" to byteArrayOf(2), "three" to byteArrayOf(3))
        val archive = saveZip(original)
        server.archiveToPlace = archive
        val placed = PlacedSave(slot, "lib://server", md5Hex(archive))
        assertTrue(saves.place(owner.backendId, owner, player, listOf(spot), listOf(placed)))
        val key = PlayerSaves.key(owner.backendId, owner, player, spot)
        assertEquals(mapOf(key to placed.contentHash), marks)
        assertTrue(docs.delete("$folder/one"))
        val leftovers = saveZip(original - "one")
        assertEquals(mapOf(key to placed.contentHash), marks)

        val launch = LaunchSaves(saves, plugins, firmwareAvailable = { _, _, _ -> false },
            storageRestoreDue = store::storageSaveRestore,
            clearStorageRestore = { store.clearStorageSaveRestore(it) },
            fetchStorageHead = { _, _, _, place ->
                assertTrue(place(placed))
                RommStorageRestore.Restored
            },
            awaitLoad = { awaiting += it })
        assertEquals(owner, launch.prepare(route, player, local).owner)
        assertArrayEquals(archive, saves.readSpot(spot, strict = true)?.first)
        val backup = Files.walk(backups).use { stream -> stream.filter(Files::isRegularFile).toList().single() }
        assertArrayEquals(leftovers, Files.readAllBytes(backup))
        assertNull(store.storageSaveRestore(route))
    }

    @Test fun aFirmwareFailureAfterRestoringDoesNotReportThatTheSaveIsStillDue() = runBlocking {
        val route = GameRoute("folded", play, owner)
        val due = StorageRestoreDue.forRoute(route, "http://romm.test", Melon, "sav")
        val store = SessionStore(MemoryPrefs()).apply { setRommOrigin(due.origin); markStorageSaveRestore(due) }
        val failure = java.io.IOException("firmware unavailable")
        server.toPlace = "restored"
        val launch = LaunchSaves(saves, plugins, firmwareAvailable = { _, _, _ -> throw failure },
            storageRestoreDue = store::storageSaveRestore,
            clearStorageRestore = { store.clearStorageSaveRestore(it) },
            fetchStorageHead = { _, _, _, place ->
                assertTrue(place(PlacedSave("sav", "lib://server", md5Hex(server.toPlace!!.toByteArray()))))
                RommStorageRestore.Restored
            },
            awaitLoad = { awaiting += it })
        assertEquals(failure, runCatching { launch.prepare(route, Melon, local) }.exceptionOrNull())
        assertNull(store.storageSaveRestore(route))
        assertEquals("restored", docs.files.getValue("$SAVES/Tetris DS (USA).sav").decodeToString())
    }

    @Test fun aPartiallyDeletedFolderNeverReadsBackAsNewProgress() {
        val spot = SaveSpot("sav", SAVES, "Tetris.zip", folders = listOf(app.foldcade.api.plugin.SaveFolderPart("", "")))
        val first = "$SAVES/first"
        val second = "$SAVES/second"
        docs.files[first] = byteArrayOf(1)
        docs.files[second] = byteArrayOf(2)
        val (hash, uris) = saves.storageWorking(spot, 16)!!
        val documents = uris.sorted().map {
            StorageDocument(it, StorageVolume.Internal, 1, 0, canDelete = true, name = it.substringAfterLast('/'), canRename = false)
        }
        val store = SessionStore(MemoryPrefs())
        val route = GameRoute("folded", play, owner)
        val due = StorageRestoreDue.forRoute(route, "http://romm.test", Melon, spot.slot)
        store.setRommOrigin(due.origin)
        val result = synchronized(SaveFileLock) {
            removeStorageWorking(saves, owner, Melon, listOf(StorageWorking(spot, hash, documents)),
                markRestore = { store.markStorageSaveRestore(due) },
                delete = {
                    assertEquals(due, store.storageSaveRestore(route))
                    if (it.uri == first) docs.delete(first) else false
                })
        }
        assertEquals(StorageRemoval.Refused(StorageCopy.deleteFailed, 1), result)
        assertNull(docs.files[first])
        assertArrayEquals(byteArrayOf(2), docs.files[second])
        assertTrue(saves.changedSince(owner.backendId, owner, Melon, listOf(spot)).slots.isEmpty())
    }

    @Test fun storageMeasuresNamedFilesEvenWhenTheyCannotBeHashed() {
        val direct = SaveSpot("sav", SAVES, "Tetris.sav")
        val file = "$SAVES/Tetris.sav"
        docs.files[file] = ByteArray(2048)
        docs.denied += file
        assertEquals(listOf(StorageSaveFile(file, 2048L)), saves.storageSaveFiles(direct))
        assertTrue(runCatching { saves.storageWorking(direct, 1024) }.isFailure)

        val first = "$SAVES/save/one.sav"
        val second = "$SAVES/save/two.sav"
        docs.folders += "$SAVES/save"
        docs.files[first] = ByteArray(10)
        docs.files[second] = ByteArray(20)
        docs.denied += second
        val bundle = SaveSpot("sav", SAVES, "Tetris.zip", listOf(app.foldcade.api.plugin.SaveFolderPart("", "save")))
        assertEquals(setOf(StorageSaveFile(first, 10), StorageSaveFile(second, 20)), saves.storageSaveFiles(bundle).toSet())
        assertTrue(runCatching { saves.storageWorking(bundle, 100) }.isFailure)
    }

    @Test fun aFreshProcessResolvesMatchedWorkingSavesWithoutLaunchingOrDownloading() = runBlocking {
        val file = "$SAVES/Tetris DS (USA).sav"
        docs.files[file] = "matched progress".toByteArray()
        val backend = object : LibraryBackend by server {
            override suspend fun saves(game: Game) = SaveSet(game.backendId, listOf(SaveSlot("sav", md5Hex("matched progress".toByteArray()), null)))
            override suspend fun saveReceipts(game: Game): Map<String, Long?> = mapOf("sav" to 123L)
        }
        val spots = resolveReceiptSpots(saves, backend, owner, Melon) { local }!!
        val receipt = readSaveReceipt(saves, backend, owner, spots)
        assertEquals(OffDeviceFact.OnRomm(123), receipt)
        val root = FolderRef("primary:saves", "saves")
        val facts = SaveFacts(SaveKeeper.Emulator(Melon.displayName), LocationFact.Verified(root, Evidence(EvidenceKind.SessionWrite, "saved"), 200),
            SpotFact.Resolved, receipt, null, emptyList(), true)
        assertTrue(deriveSaveStatus(facts) is SaveStatus.Protected)
        docs.files[file] = "played outside Foldcade".toByteArray()
        assertEquals(OffDeviceFact.Unknown, readSaveReceipt(saves, backend, owner, spots))
        assertTrue(server.calls.isEmpty())
    }

    @Test fun backgroundReceiptResolutionSkipsGamesWithoutHeldSavesAndMissingLocalRoms() = runBlocking {
        val untracked = object : Player by Melon {
            override fun saveDeclarations(game: Game): List<SaveDeclaration> = error("Do not resolve an untracked game without held saves")
        }
        assertEquals(null, resolveReceiptSpots(saves, server, owner, untracked) { error("Must not resolve a game without held saves") })
        server.held = listOf("sav")
        assertEquals(null, resolveReceiptSpots(saves, server, owner, Melon) { null })
        assertTrue(docs.files.isEmpty())
        assertTrue(server.calls.isEmpty())
    }

    @Test fun aTrackedGameWithoutHeldSavesKeepsNothingYetByRereadingItsWorkingSpots() = runBlocking {
        val spots = saves.spots(Melon, owner, local)
        val resolved = resolveReceiptSpots(saves, server, owner, Melon, cached = spots) {
            error("A known empty save needs no ROM lookup")
        }!!
        assertEquals(spots, resolved)
        val destination = readSaveReceipt(saves, server, owner, resolved)
        assertEquals(OffDeviceFact.NothingYet, destination)
        val root = FolderRef("primary:saves", "saves")
        assertEquals(SaveStatus.NothingYet, deriveSaveStatus(SaveFacts(SaveKeeper.Emulator(Melon.displayName),
            LocationFact.Verified(root, Evidence(EvidenceKind.SessionWrite, "saved"), 200), SpotFact.Resolved,
            destination, null, emptyList(), true)))
        val rebound = object : Player by Melon {
            override fun saveDeclarations(game: Game) = listOf(SaveDeclaration("sav", "content://another-folder"))
        }
        assertEquals(null, resolveReceiptSpots(saves, server, owner, rebound, cached = spots) { error("No held save") })
        assertTrue(server.calls.isEmpty())
    }

    @Test fun aVerifiedExistingBackupDrainsTheQueueWithoutAnExtraBackup() = runBlocking {
        docs.files["$SAVES/Tetris DS (USA).sav"] = "already on RomM".toByteArray()
        val store = SaveProtectionStore(Files.createTempDirectory("duplicate-copy"))
        val incident = incident(IncidentKind.WrongFolder)
        store.put(incident)
        val copies = SaveIncidentCopies(saves, plugins, store)
        copies.stage(owner, Melon, saves.spots(Melon, owner, local), incident, mark = true)
        server.existingVersionId = "backup-131"
        copies.keep(owner, Melon)
        assertTrue(saves.queuedCopies().isEmpty())
        assertTrue(store.incidents().single().staged.isEmpty())
        assertTrue(server.backups.isEmpty())
        assertTrue(server.calls.isEmpty())
    }

    @Test fun incidentCopiesUseTheLibraryAndOriginRecordedInEachSidecar() {
        val copies = SaveIncidentCopies(saves, plugins, SaveProtectionStore(Files.createTempDirectory("copy-destinations")))
        val spot = SaveSpot("sav", SAVES, "Tetris DS (USA).sav")
        val bytes = "working save".toByteArray()
        val device = saves.stageCopy(owner.copy(backendId = app.foldcade.localfolder.LocalFolderBackend.ID), Melon, spot, bytes)
        val romm = owner.copy(backendId = app.foldcade.plugins.romm.ROMM_LIBRARY_ID)
        val fromOldServer = saves.stageCopy(romm, Melon, spot, bytes, "https://old.romm.test")
        val legacy = saves.stageCopy(romm, Melon, spot, bytes)
        val unknown = saves.stageCopy(owner.copy(backendId = "another-plugin"), Melon, spot, bytes)
        assertEquals(mapOf(
            device to SaveFixCopyDestination.Device,
            fromOldServer to SaveFixCopyDestination.Romm,
            legacy to SaveFixCopyDestination.Romm,
        ), copies.destinations(listOf(device, fromOldServer, legacy, unknown, "file:///missing")))
        assertEquals(mapOf(device to SaveFixCopyDestination.Device), copies.destinations(listOf(device)))
    }

    @Test fun everyPreviouslyUnguardedAdapterStopsWhenAKnownSaveHasNoSpot() = runBlocking {
        val players = listOf(
            app.foldcade.plugins.azahar.AzaharPlayer(), app.foldcade.plugins.melonds.MelonDsPlayer(),
            app.foldcade.plugins.armsx2.ArmsX2Player(), app.foldcade.plugins.aps3e.Aps3ePlayer(),
            app.foldcade.plugins.duckstation.DuckStationPlayer(), app.foldcade.plugins.retroarch.RetroArchEntry().players.first(),
        )
        docs.names.remove("content://rf4") // unreadable ROM: none may guess an identity
        for (player in players) {
            (player as app.foldcade.api.plugin.SaveFolderHolder).bindSaveFolder(SAVES)
            (player as? app.foldcade.api.plugin.HostedSaveFolder)?.bindHostedFolder(SAVES, true)
            val game = owner.copy(platformId = player.platformId)
            server.held = player.saveDeclarations(game).map { it.slot }
            assertTrue(player.id, server.held.isNotEmpty())
            val failure = runCatching { LaunchSaves(saves, plugins) { awaiting += it }.prepare(GameRoute("tile", game, game), player, local) }.exceptionOrNull()
            assertTrue("${player.id}: $failure", failure is UnresolvedSaveNotPlaced)
            assertTrue(server.calls.isEmpty())
            assertTrue(awaiting.isEmpty())
        }
    }

    @Test fun positiveIncidentsStopBeforeAnyReconciliationButPlayAnywayIsOneLaunch() = runBlocking {
        val root = app.foldcade.language.FolderRef("primary:saves", "saves")
        for (kind in listOf(app.foldcade.language.IncidentKind.WrongFolder, app.foldcade.language.IncidentKind.FolderEmptied, app.foldcade.language.IncidentKind.LostAccess)) {
            val incident = app.foldcade.language.SaveIncident("${kind}:melonds", kind, "melonds", "melonDS", emptyList(), root, null,
                app.foldcade.language.Evidence(app.foldcade.language.EvidenceKind.FreshLog, "proof"), 1)
            val launch = LaunchSaves(saves, plugins, protectionGate = { _, _, _ -> throw SaveProtectionStop(incident) }) { awaiting += it }
            val failure = runCatching { launch.prepare(GameRoute("tile", owner, owner), Melon, local) }.exceptionOrNull()
            assertTrue(failure is SaveProtectionStop)
            assertTrue(failure is UnresolvedSaveNotPlaced)
            assertTrue(server.calls.isEmpty())
            val prepared = launch.prepare(GameRoute("tile", owner, owner), Melon, local, syncing = false)
            assertTrue(prepared.unprotectedSession)
            assertTrue(prepared.spots.isEmpty())
            val dialog = app.foldcade.language.saveProtectionDialog(incident, app.foldcade.language.HostScreen.Bottom)
            assertTrue(dialog.holdsLaunch)
            assertEquals(app.foldcade.language.BACK_CLOSES, dialog.safeIndex)
        }
    }

    @Test fun anOptionalProbeFailureWithoutPositiveEvidenceDoesNotStopLaunch() = runBlocking {
        val launch = LaunchSaves(saves, plugins, protectionGate = { _, _, _ -> throw java.io.IOException("evidence could not be recorded") }) { awaiting += it }
        launch.prepare(GameRoute("tile", owner, owner), Melon, local)
        assertEquals(listOf("prepareLaunch:12"), server.calls)
    }

    @Test fun guidedBindingKeepsLiveBytesAsABackupAndTheNextLaunchPlacesRommHeadWithoutPromotion() = runBlocking {
        docs.files["$SAVES/Tetris DS (USA).sav"] = "fresh live copy".toByteArray()
        server.toPlace = "RomM head"
        val store = SaveProtectionStore(Files.createTempDirectory("incident"))
        val incident = incident(IncidentKind.WrongFolder)
        store.put(incident)
        val copies = SaveIncidentCopies(saves, plugins, store)
        val spots = saves.spots(Melon, owner, local)
        copies.stage(owner, Melon, spots, incident, mark = true)
        copies.keep(owner, Melon)
        assertEquals(listOf(md5Hex("fresh live copy".toByteArray())), server.backups)
        assertTrue(store.incidents().single().staged.isEmpty())
        assertEquals(listOf("backup-1"), store.incidents().single().kept)
        assertTrue(saves.changedSince(owner.backendId, owner, Melon, spots).slots.isEmpty())
        LaunchSaves(saves, plugins) { awaiting += it }.prepare(GameRoute("tile", play, owner), Melon, local)
        assertEquals(listOf("prepareSaves:12"), server.calls)
        assertEquals("RomM head", docs.files.getValue("$SAVES/Tetris DS (USA).sav").toString(Charsets.UTF_8))
        assertTrue(server.observed.isEmpty())
    }

    @Test fun aRetroArchBesideRomCopyRetriesAsABackupWithoutReconcilingTheSlot() = runBlocking {
        val retroArch = app.foldcade.plugins.retroarch.RetroArchEntry().players.single { it.platformId == "game-boy-advance" }
        val gba = owner.copy(platformId = "game-boy-advance")
        val directory = Files.createTempDirectory("retroarch-backup")
        val store = SaveProtectionStore(directory)
        val live = FolderRef("primary:ROMs/GBA", "ROMs/GBA")
        val incident = incident(IncidentKind.WrongFolder).copy(playerKey = "retroarch", gameIds = listOf(homeGameId(gba.backendId, gba.remoteKey)), live = live)
        store.put(incident)
        val content = "progress beside the ROM".toByteArray()
        val candidate = RetroArchCandidate(live, SaveSpot("srm", storageFolderDocument(live.identity), "Game.srm"), FileReading.Bytes(content))
        val copies = SaveIncidentCopies(saves, plugins, store)
        server.backupsFail = true
        copies.stageCandidate(gba, retroArch, candidate, incident)
        copies.keep(gba, retroArch)
        assertEquals("srm", saves.queuedCopies().single().slot.slot)
        val restartedStore = SaveProtectionStore(directory)
        server.backupsFail = false
        SaveIncidentCopies(saves, plugins, restartedStore).keep(gba, retroArch)
        assertEquals(listOf(md5Hex(content)), server.backups)
        assertEquals(listOf("backup-1"), restartedStore.incidents().single().kept)
        assertTrue(saves.queuedCopies().isEmpty())
        assertTrue(server.calls.isEmpty())
        assertTrue(server.observed.isEmpty())
    }

    @Test fun contentWritesScopeOnlyBesideRomIncidentsToOneLibraryGame() = runBlocking {
        for (player in listOf(app.foldcade.plugins.melonds.MelonDsPlayer(),
            app.foldcade.plugins.explus.ExPlusEntry().players.single { it.id == "gbc-emu.game-boy-color" })) {
            val game = owner.copy(platformId = player.platformId)
            val key = player.saveFolderId()
            val directory = Files.createTempDirectory("scoped-content-write")
            val store = SaveProtectionStore(directory)
            val copies = SaveIncidentCopies(saves, plugins, store)
            val probes = SaveProbes(android.content.ContextWrapper(null), saves, store, { SAVES }, copies)
            val bound = RootReading(FolderRef("primary:saves", "saves"), true, emptyList(), "placed", true, null, null)
            val live = FolderRef("primary:ROMs", "ROMs")
            for (beside in listOf(false, true)) {
                val alternate = RootReading(live, false, emptyList(), null, true, null, null, besideGame = beside)
                val before = ProbeSnapshot(100, 1, player.packageNames.first(), listOf(bound, alternate))
                val after = before.copy(atMillis = 500, roots = listOf(bound, alternate.copy(spotHash = "session bytes")))
                probes.noteSession(player, game, before, after)
                val incident = SaveProtectionStore(directory).incidents().single()
                assertEquals(beside, incident.besideGame)
                assertTrue(incident.appliesTo(game))
                assertEquals(!beside, incident.appliesTo(game.copy(remoteKey = "another")))
                assertEquals(!beside, incident.appliesTo(game.copy(backendId = "other-library")))
                assertEquals(beside, store.pendingBackup(key, game))
                assertFalse(store.pendingBackup(key, game.copy(remoteKey = "another")))
                assertEquals(beside && player !is app.foldcade.plugins.melonds.MelonDsPlayer, probes.location(player, after) is LocationFact.Bound)
                store.close(incident.id)
            }
        }
    }

    @Test fun aWatchedMelonDsStartupFileCannotVerifyTheFolderOrMaskABesideWrite() {
        val player = MelonDsPlayer()
        val spot = saves.probeSpots(player, owner, local, SAVES).single()
        val path = "$SAVES/${spot.fileName}"
        val watched = RootReading(FolderRef("primary:saves", "saves"), true, emptyList(), null, true, null, null)
        val beside = RootReading(FolderRef("primary:roms", "roms"), false, emptyList(), null, true, null, null, besideGame = true)
        val before = ProbeSnapshot(100, 1, player.packageNames.first(), listOf(watched, beside), configUnavailable = true)
        docs.files[path] = ByteArray(0)
        val startup = watched.copy(spotHash = saves.probeSpotHash(player, spot, bound = true, limit = SAVE_ZIP_LIMIT))
        val returned = before.copy(atMillis = 200, roots = listOf(startup, beside))
        assertEquals(SessionVerdict.NoNews, judgeSession(before, returned, 100))
        assertEquals(SessionVerdict.WroteElsewhere(beside.root, besideGame = true), judgeSession(before,
            returned.copy(roots = listOf(startup, beside.copy(spotHash = "beside progress"))), 100))

        docs.files[path] = byteArrayOf(10, 20, 30)
        val progress = startup.copy(spotHash = saves.probeSpotHash(player, spot, bound = true, limit = SAVE_ZIP_LIMIT))
        assertEquals(SessionVerdict.Wrote(watched.root), judgeSession(returned, returned.copy(atMillis = 300, roots = listOf(progress, beside)), 100))
    }

    @Test fun exStartupBatteriesOnlyProveTheBesideLocationUntilTheWatchedBatteryHoldsProgress() {
        for ((id, ext) in listOf("gba-emu.game-boy-advance" to "gba", "gbc-emu.game-boy-color" to "gbc")) {
            val player = ExPlusEntry().players.single { it.id == id }
            val game = owner.copy(platformId = player.platformId)
            docs.names[local.uri] = "Counter.$ext"
            val spot = saves.probeSpots(player, game, local, SAVES).single()
            val watched = RootReading(FolderRef("primary:saves", "saves"), true, emptyList(), null, true, null, null)
            val besideRoot = FolderRef("primary:roms", "roms")
            val before = ProbeSnapshot(100, 1, player.packageNames.first(), listOf(watched,
                BesideGameCandidate(besideRoot, spot, FileReading.Missing).reading()), configUnavailable = true)
            for (fill in listOf(0.toByte(), (-1).toByte())) {
                val battery = ByteArray(8192) { fill }
                val entries = mutableMapOf("Counter.sav" to battery)
                if (ext == "gbc") entries["Counter.rtc"] = byteArrayOf(4, 3, 2, 1)
                for ((name, bytes) in entries) docs.files["$SAVES/$name"] = bytes
                val startup = watched.copy(spotHash = saves.probeSpotHash(player, spot, bound = true, limit = SAVE_ZIP_LIMIT))
                val returned = before.copy(atMillis = 200, roots = listOf(startup, before.roots.last()))
                assertEquals(SessionVerdict.NoNews, judgeSession(before, returned, 100))
                val blankBeside = BesideGameCandidate(besideRoot, spot, FileReading.Bytes(saveZip(entries)), blankBattery = true)
                assertEquals(SessionVerdict.WroteElsewhere(besideRoot, besideGame = true),
                    judgeSession(before, returned.copy(roots = listOf(startup, blankBeside.reading())), 100))
                battery[12] = 1
                val progress = watched.copy(spotHash = saves.probeSpotHash(player, spot, bound = true, limit = SAVE_ZIP_LIMIT))
                assertEquals(SessionVerdict.Wrote(watched.root), judgeSession(returned, returned.copy(atMillis = 300, roots = listOf(progress)), 100))
            }
        }
    }

    @Test fun melonDsBesideRomWriteGatesOtherGamesWhileExKeepsItsGatePerGame() = runBlocking {
        val ds = app.foldcade.plugins.melonds.MelonDsPlayer()
        val ex = app.foldcade.plugins.explus.ExPlusEntry().players.single { it.id == "gbc-emu.game-boy-color" }
        for ((player, global) in listOf(ds to true, ex to false)) {
            val gameA = owner.copy(platformId = player.platformId)
            val gameB = gameA.copy(remoteKey = "another")
            val store = SaveProtectionStore(Files.createTempDirectory("beside-launch-gate"))
            val copies = SaveIncidentCopies(saves, plugins, store)
            // No Android folder provider is needed to honor an incident already observed on return.
            val probes = SaveProbes(android.content.ContextWrapper(null), saves, store, { null }, copies)
            val bound = FolderRef("primary:saves", "saves")
            val live = FolderRef("primary:ROMs", "ROMs")
            val watched = RootReading(bound, true, emptyList(), "placed", true, null, null)
            val beside = RootReading(live, false, emptyList(), null, true, null, null, besideGame = true)
            val before = ProbeSnapshot(100, 1, player.packageNames.first(), listOf(watched, beside))
            val after = before.copy(atMillis = 500, roots = listOf(watched, beside.copy(spotHash = "session bytes")))
            probes.noteSession(player, gameA, before, after)
            val incident = store.incidents().single()
            assertFalse(incident.appliesTo(gameB))
            assertEquals(incident, (runCatching { probes.gate(player, gameA, local) }.exceptionOrNull() as SaveProtectionStop).incident)
            val gameBStop = runCatching { probes.gate(player, gameB, local) }.exceptionOrNull()
            if (global) {
                assertEquals(incident, (gameBStop as SaveProtectionStop).incident)
                assertEquals(LocationFact.Mismatch(bound, null, incident.evidence, 500), probes.location(player, after))
            } else {
                assertEquals(null, gameBStop)
                assertTrue(probes.location(player, after) is LocationFact.Bound)
            }
            assertEquals(global, copies.beginUnprotected(gameB, player))
            assertEquals(global, store.pendingBackup(player.saveFolderId(), gameB))
            assertEquals(incident, store.incidents().single())
            store.put(incident.copy(repair = RepairState.Done))
            probes.gate(player, gameB, local)
        }
    }

    @Test fun besideCopyKeepsItsExactBytesOnceAcrossFailureRestartAndRecapture() = runBlocking {
        val dir = Files.createTempDirectory("beside-copy-retry")
        val store = SaveProtectionStore(dir)
        val incident = incident(IncidentKind.WrongFolder).copy(besideGame = true, gameIds = listOf(homeGameId(owner.backendId, owner.remoteKey)))
        store.put(incident)
        val spot = SaveSpot("sav", primaryFolderDocument("ROMs/NDS"), "Tetris DS (USA).sav")
        val bytes = "progress beside the ROM".toByteArray()
        val copies = SaveIncidentCopies(saves, plugins, store)
        server.backupsFail = true
        repeat(2) {
            copies.stageBackup(owner, Melon, spot, bytes, incident)
            copies.keep(owner, Melon)
        }
        val staged = saves.queuedCopies().single()
        assertArrayEquals(bytes, Files.readAllBytes(java.nio.file.Paths.get(java.net.URI(staged.slot.contentUri!!))))
        val restarted = SaveProtectionStore(dir)
        val resumedCopies = SaveIncidentCopies(saves, plugins, restarted)
        server.backupsFail = false
        resumedCopies.keep(owner, Melon)
        resumedCopies.stageBackup(owner, Melon, spot, bytes, incident)
        resumedCopies.keep(owner, Melon)
        assertTrue(saves.queuedCopies().isEmpty())
        assertEquals(listOf(md5Hex(bytes)), server.backups)
        assertEquals(listOf("backup-1"), restarted.incident(incident.id)?.kept)
        assertTrue(server.calls.isEmpty())
        assertTrue(server.observed.isEmpty())
    }

    @Test fun captureContentReturnStagesProgressButUsesBlankBatteryOnlyAsEvidence() = runBlocking {
        val player = app.foldcade.plugins.explus.ExPlusEntry().players.single { it.id == "gbc-emu.game-boy-color" }
        val game = owner.copy(platformId = player.platformId)
        val store = SaveProtectionStore(Files.createTempDirectory("content-return"))
        val copies = SaveIncidentCopies(saves, plugins, store)
        val probes = SaveProbes(android.content.ContextWrapper(null), saves, store, { SAVES }, copies)
        val bound = RootReading(FolderRef("primary:saves/GBC.emu", "saves/GBC.emu"), true, emptyList(), "placed", true, null, null)
        val live = FolderRef("primary:ROMs", "ROMs")
        val spot = SaveSpot("battery", primaryFolderDocument("ROMs"), "Counter.zip")
        val blank = BesideGameCandidate(live, spot, FileReading.Bytes(byteArrayOf(0)), blankBattery = true)
        val progress = blank.copy(read = FileReading.Bytes(byteArrayOf(21, 42)), blankBattery = false)
        val before = ProbeSnapshot(100, 1, player.packageNames.single(), listOf(bound, blank.reading().copy(spotHash = null)))
        fun capture(candidate: BesideGameCandidate) {
            val after = before.copy(atMillis = 500, roots = listOf(bound, candidate.reading()))
            probes.noteSession(player, game, before, after)
            probes.captureContentReturn(player, game, local, before, after, backupOnly = false,
                readBeside = { candidate }, reachable = { error("Only the ROM folder changed") })
        }
        capture(blank)
        assertTrue(store.incidents().single().blocksLaunch)
        assertEquals(BesideSaveSource.Blank, store.incidents().single().besideSource)
        assertTrue(saves.queuedCopies().isEmpty())
        repeat(2) { capture(progress) }
        assertEquals(BesideSaveSource.Progress, store.incidents().single().besideSource)
        assertEquals(md5Hex(byteArrayOf(21, 42)), saves.queuedCopies().single().slot.contentHash)
        copies.keep(game, player)
        assertEquals(listOf(md5Hex(byteArrayOf(21, 42))), server.backups)
        assertTrue(server.observed.isEmpty())
    }

    @Test fun captureContentReturnKeepsIdenticalCandidateBytesSeparatelyForDifferentGames() = runBlocking {
        val player = app.foldcade.plugins.melonds.MelonDsPlayer()
        val store = SaveProtectionStore(Files.createTempDirectory("shared-content-return"))
        val copies = SaveIncidentCopies(saves, plugins, store)
        val probes = SaveProbes(android.content.ContextWrapper(null), saves, store, { SAVES }, copies)
        val bound = RootReading(FolderRef("primary:saves", "saves"), true, emptyList(), "placed", true, null, null)
        val live = FolderRef("primary:saves/melonDS", "saves/melonDS")
        val candidate = RootReading(live, false, emptyList(), null, true, null, null)
        val tree = treeUri(SharedPaths.EXTERNAL_STORAGE_AUTHORITY, live.identity)
        val before = ProbeSnapshot(100, 1, player.packageNames.first(), listOf(bound, candidate))
        val after = before.copy(atMillis = 500, roots = listOf(bound, candidate.copy(spotHash = "changed")))
        for (game in listOf(owner, owner.copy(remoteKey = "second"))) {
            val name = "Counter-${game.remoteKey}"
            docs.names[local.uri] = "$name.nds"
            docs.files["$tree/$name.sav"] = byteArrayOf(21, 42)
            probes.noteSession(player, game, before, after)
            probes.captureContentReturn(player, game, local, before, after, backupOnly = false,
                readBeside = { error("The ROM folder did not change") }, reachable = { tree })
            copies.keep(game, player)
        }
        assertTrue(store.incidents().single().gameIds.isEmpty())
        assertEquals(2, server.backups.size)
        assertTrue(server.observed.isEmpty())
    }

    @Test fun frozenRomNameStillResolvesTheWatchedSaveAfterTheRomDisappears() {
        val ds = app.foldcade.plugins.melonds.MelonDsPlayer()
        val nes = app.foldcade.plugins.explus.ExPlusEntry().players.single { it.id == "nes-emu.nes" }
        docs.names.remove(local.uri)
        for ((player, rom, file) in listOf(Triple(ds, "Counter.nds", "Counter.sav"), Triple(nes, "Counter.fds", "Counter.zip"))) {
            val game = owner.copy(platformId = player.platformId)
            assertTrue(saves.probeSpots(player, game, local, SAVES).isEmpty())
            val spot = saves.spotsForFileName(player, game, rom, root = SAVES).single()
            assertEquals(SAVES, spot.folderUri)
            assertEquals(file, spot.fileName)
            spot.filter?.let { assertTrue(it.accepts("Counter.fds.sav", ByteArray(0))) }
        }
    }

    @Test fun aLocalOnlyBesideCopyStaysOnTheDevice() = runBlocking {
        val dir = Files.createTempDirectory("local-beside-copy")
        val store = SaveProtectionStore(dir)
        val game = owner.copy(backendId = "unmatched-local", availability = Availability.LocalOnly)
        val incident = incident(IncidentKind.WrongFolder).copy(besideGame = true)
        val spot = SaveSpot("sav", primaryFolderDocument("ROMs/NDS"), "Counter.sav")
        val bytes = byteArrayOf(3, 2, 1)
        store.put(incident)
        SaveIncidentCopies(saves, plugins, store, rommOrigin = { "https://another-server.test" })
            .stageBackup(game, Melon, spot, bytes, incident)
        SaveIncidentCopies(saves, plugins, SaveProtectionStore(dir)).keep(game, Melon)
        val localCopy = saves.queuedCopies().single()
        assertEquals(game.backendId, localCopy.game.backendId)
        assertEquals(null, localCopy.origin)
        assertArrayEquals(bytes, Files.readAllBytes(java.nio.file.Paths.get(java.net.URI(localCopy.slot.contentUri!!))))
        assertTrue(server.backups.isEmpty())
        assertTrue(server.observed.isEmpty())
    }

    @Test fun removingARetroArchOverrideKeepsTheNewestAlternateBytesBeforePlacingRommHead() = runBlocking {
        val pkg = "com.retroarch.aarch64"
        val authority = SharedPaths.EXTERNAL_STORAGE_AUTHORITY
        val bound = treeUri(authority, "primary:RetroArch/saves")
        val overrides = treeUri(authority, "primary:RetroArch/config")
        val alternate = treeUri(authority, "primary:OtherSaves")
        val config = treeUri("$pkg.documents", "$SHARED_STORAGE/Android/data/$pkg/files")
        val target = LaunchTarget.SharedFile("$SHARED_STORAGE/ROMs/GBA/Game.v1.gba", "content://roms/opaque-id")
        docs.names[target.uri] = "Game.v1.gba"
        docs.folders += listOf("$bound/mGBA", "$overrides/mGBA")
        docs.files["$config/retroarch.cfg"] = """
            savefile_directory = "$SHARED_STORAGE/RetroArch/saves"
            rgui_config_directory = "$SHARED_STORAGE/RetroArch/config"
        """.trimIndent().toByteArray()
        val override = "$overrides/mGBA/Game.v1.cfg"
        docs.files[override] = """
            savefile_directory = "$SHARED_STORAGE/OtherSaves"
            sort_savefiles_enable = "false"
        """.trimIndent().toByteArray()
        val alternateFile = "$alternate/Game.v1.srm"
        val a1 = "A1".toByteArray()
        val a2 = "A2".toByteArray()
        docs.files[alternateFile] = a1
        val game = owner.copy(platformId = "game-boy-advance")
        val player = RetroArchEntry().players.filterIsInstance<RetroArchPlayer>().single { it.platformId == game.platformId }
        player.bindSaveFolder(bound)
        val files = RetroArchSaveFiles(listOf(bound, overrides, alternate, config).map { SaveFolderGrant(it, true, false) },
            "app.foldcade", pkg, docs, null)
        val root = RootReading(FolderRef("primary:RetroArch/saves", "RetroArch/saves"), true, emptyList(), null, true, null, null)
        val directory = Files.createTempDirectory("retroarch-config-incident")
        var store = SaveProtectionStore(directory)
        var copies = SaveIncidentCopies(saves, plugins, store)
        fun checkLaunch() {
            val reading = files.savePath(player, target, bound)
            assertEquals("$SHARED_STORAGE/RetroArch/saves/mGBA/Game.v1.srm", reading.expected)
            val probes = SaveProbes(android.content.ContextWrapper(null), saves, store, { bound }, copies)
            probes.checkRetroArchLaunch(player, game, ProbeSnapshot(100, 1, pkg, listOf(root), reading), files)
            store.incidents().firstOrNull { it.blocksLaunch }?.let { throw SaveProtectionStop(it) }
        }

        assertTrue(runCatching { checkLaunch() }.exceptionOrNull() is SaveProtectionStop)
        assertEquals("$SHARED_STORAGE/OtherSaves/Game.v1.srm", store.incidents().single().alternateSavePath)
        assertEquals(md5Hex(a1), saves.queuedCopies().single().slot.contentHash)
        copies.keep(game, player)
        assertEquals(listOf(md5Hex(a1)), server.backups)
        store = SaveProtectionStore(directory)
        copies = SaveIncidentCopies(saves, plugins, store)
        assertTrue(runCatching { checkLaunch() }.exceptionOrNull() is SaveProtectionStop)
        assertTrue(saves.queuedCopies().isEmpty()) // A1 already verified, including after restart.

        docs.files[alternateFile] = a2 // Played directly in RetroArch before removing the override.
        docs.files.remove(override)
        docs.denied += alternateFile
        assertTrue(runCatching { checkLaunch() }.exceptionOrNull() is SaveProtectionStop)
        docs.denied.clear()
        server.toPlace = "RomM head"
        server.placementSlot = "srm"
        val launch = LaunchSaves(saves, plugins, protectionGate = { _, _, _ ->
            checkLaunch()
            assertEquals(md5Hex(a2), saves.queuedCopies().single().slot.contentHash)
            assertTrue(server.calls.isEmpty())
        }, preserveOutside = copies::preserveBeforeLaunch) { awaiting += it }
        launch.prepare(GameRoute("tile", game, game), player, target)
        assertTrue(store.incidents().isEmpty())
        assertEquals(listOf(md5Hex(a1), md5Hex(a2)), server.backups)
        assertEquals("RomM head", docs.files.getValue("$bound/mGBA/Game.v1.srm").decodeToString())
        assertArrayEquals(a2, docs.files.getValue(alternateFile))
        assertTrue(server.observed.isEmpty())
    }

    @Test fun anOldRetroArchReturnKeepsAPreviouslyGuessedSaveFileOnlyAsABackup() = runBlocking {
        val ds = RetroArchEntry().players.filterIsInstance<RetroArchPlayer>().single { it.platformId == "nintendo-ds" }
        val oldSlot = SaveSpot("srm", SAVES, "melonDS/Tetris DS (USA).srm")
        val bytes = "older session's progress".toByteArray()
        docs.folders += "$SAVES/melonDS"
        docs.files["$SAVES/${oldSlot.fileName}"] = bytes
        val oldReturn = LibraryReturn(owner.backendId, owner, ds.withCore("melonds"), listOf(oldSlot), local.uri)
        val restored = decodeLibraryReturn(oldReturn.encode()) { ds }!!
        val store = SaveProtectionStore(Files.createTempDirectory("retroarch-legacy-return"))
        val copies = SaveIncidentCopies(saves, plugins, store)
        assertTrue(copies.preserveUnsupportedRetroArchReturn(restored))
        assertTrue(returnSpots(saves, restored).isEmpty())
        assertEquals(listOf(oldSlot), returnSpots(saves, restored.copy(player = ds.withCore("melondsds"))))
        copies.keep(owner, restored.player)
        assertEquals(listOf(md5Hex(bytes)), server.backups)
        assertTrue(server.calls.isEmpty())
        assertTrue(server.observed.isEmpty())
    }

    @Test fun bypassReturnsKeepEveryCopyWithoutReconciliationOrClearingTheAlarm() = runBlocking {
        for (kind in listOf(IncidentKind.WrongFolder, IncidentKind.FolderEmptied, IncidentKind.LostAccess)) {
            val store = SaveProtectionStore(Files.createTempDirectory("incident"))
            store.put(incident(kind))
            val copies = SaveIncidentCopies(saves, plugins, store)
            copies.beginUnprotected(owner, Melon)
            val spots = saves.spots(Melon, owner, local)
            for (progress in listOf("fresh", "more progress")) {
                docs.files["$SAVES/Tetris DS (USA).sav"] = progress.toByteArray()
                assertTrue(copies.preserveReturn(owner, Melon, spots, preserveAsBackup = true))
                assertTrue(saves.changedSince(owner.backendId, owner, Melon, spots).slots.isEmpty())
                val open = store.incidents().single()
                assertTrue(open.recoveryRequired)
                assertTrue(open.blocksLaunch)
                assertFalse(open.causeResolved(RootReading(open.bound!!, true, emptyList(), "fresh", true, true, true)))
            }
            assertTrue(server.calls.isEmpty())
            assertTrue(server.observed.isEmpty())
            assertEquals(2, store.incidents().single().kept.size)
        }
    }

    @Test fun failedBackupUploadKeepsDurableStagingAndMarksSoItCannotBecomeHead() = runBlocking {
        docs.files["$SAVES/Tetris DS (USA).sav"] = "live".toByteArray()
        server.backupsFail = true
        val store = SaveProtectionStore(Files.createTempDirectory("incident"))
        val incident = incident(IncidentKind.WrongFolder)
        store.put(incident)
        val copies = SaveIncidentCopies(saves, plugins, store)
        val spots = saves.spots(Melon, owner, local)
        assertTrue(copies.preserveReturn(owner, Melon, spots, preserveAsBackup = true))
        val staged = store.incidents().single().staged.single()
        assertEquals("live", Files.readString(java.nio.file.Paths.get(java.net.URI(staged))))
        assertTrue(saves.changedSince(owner.backendId, owner, Melon, spots).slots.isEmpty())
        assertTrue(server.calls.isEmpty())
        server.backupsFail = false
        copies.keep(owner, Melon)
        assertTrue(store.incidents().single().staged.isEmpty())
    }

    @Test fun ordinaryReturnsAndUngatedOptOutsUseNormalReconciliation() = runBlocking {
        val store = SaveProtectionStore(Files.createTempDirectory("incident"))
        val copies = SaveIncidentCopies(saves, plugins, store)
        val spots = saves.spots(Melon, owner, local)
        val ordinary = copies.beginUnprotected(owner, Melon)
        assertFalse(ordinary)
        assertFalse(copies.preserveReturn(owner, Melon, spots, preserveAsBackup = ordinary))
        store.put(incident(IncidentKind.WrongFolder))
        assertFalse(copies.preserveReturn(owner, Melon, spots, preserveAsBackup = false))
    }

    @Test fun existingRunsResumeAndKeepTheirProgressAsBackupsWhileFreshLaunchesStayGated() = runBlocking {
        val bytesKept = mutableListOf<String>()
        for (kind in listOf(IncidentKind.WrongFolder, IncidentKind.FolderEmptied, IncidentKind.LostAccess)) {
            val dir = Files.createTempDirectory("resume-save-protection")
            val store = SaveProtectionStore(dir)
            val warning = incident(kind)
            store.put(warning)
            val copies = SaveIncidentCopies(saves, plugins, store)
            val probes = SaveProbes(android.content.ContextWrapper(null), saves, store, { SAVES }, copies)
            var gateReads = 0
            val fresh = LaunchSaves(saves, plugins, protectionGate = { route, player, eden ->
                gateReads++
                probes.gate(player, route.saves, local, eden = eden)
            }) { awaiting += it }
            val route = GameRoute("tile", owner, owner)
            val pending = LibraryReturn(owner.backendId, owner, Melon, saves.spots(Melon, owner, local), local.uri)
            val running = RunningGame(route.tileId, owner.label, owner.platformId, "melon", null, Panel.Top, false, 100, pending)

            assertEquals(null, copies.resume(running) { false })
            assertFalse(store.pendingBackup(Melon.id, owner))
            var starts = 0
            val resumed = copies.resume(running) { starts++; true }!!
            assertEquals(1, starts)
            assertEquals(0, gateReads)
            val restored = decodeLibraryReturn(resumed.saves!!.encode()) { Melon }!!
            assertTrue(restored.preserveAsBackup)
            assertFalse(restored.startedByFoldcade)
            assertTrue(SaveProtectionStore(dir).incidents().single().recoveryRequired)

            val bytes = "resumed progress after $kind".toByteArray()
            docs.files["$SAVES/Tetris DS (USA).sav"] = bytes
            assertTrue(copies.preserveReturn(restored.game, restored.player, restored.spots, restored.preserveAsBackup))
            bytesKept += md5Hex(bytes)
            assertEquals(bytesKept, server.backups)
            assertTrue(server.observed.isEmpty())
            assertTrue(store.incidents().single().blocksLaunch)

            assertTrue(runCatching { fresh.prepare(route, Melon, local) }.exceptionOrNull() is SaveProtectionStop)
            assertEquals(1, gateReads)
            assertTrue(server.calls.isEmpty())
        }
    }

    @Test fun aResumedBackupLeavesTheExistingTwoSavesChoiceIntact() = runBlocking {
        val dir = Files.createTempDirectory("resume-save-regression")
        val store = SaveProtectionStore(dir)
        val copies = SaveIncidentCopies(saves, plugins, store)
        val warning = incident(IncidentKind.WrongFolder)
        store.put(warning)
        val reset = "quarantined reset".toByteArray()
        val subject = incidentGame(owner, Melon, local.uri, "https://romm.example", null)
        val quarantine = warning.copy(
            id = regressionIncidentId(owner, Melon), kind = IncidentKind.MaybeNewSave, gameIds = listOf(owner.remoteKey),
            subject = subject, quarantinedHash = md5Hex(reset), quarantineBackupId = "reset-id",
            repair = RepairState.Choosing("head-id", "reset-id", "head-hash", suspect = true),
        )
        store.put(quarantine)
        val pending = LibraryReturn(owner.backendId, owner, Melon, saves.spots(Melon, owner, local), local.uri)
        val running = RunningGame("tile", owner.label, owner.platformId, "melon", null, Panel.Top, false, 100, pending)
        val resumed = decodeLibraryReturn(copies.resume(running) { true }!!.saves!!.encode()) { Melon }!!
        assertTrue(resumed.preserveAsBackup)

        // A repair can finish before this session returns. Its record must still carry the latch.
        store.close(warning.id)
        store.handled(Melon.id, owner)
        assertFalse(store.pendingBackup(Melon.id, owner))
        val bytes = "later resumed progress".toByteArray()
        docs.files["$SAVES/Tetris DS (USA).sav"] = bytes
        assertTrue(copies.preserveReturn(resumed.game, resumed.player, resumed.spots, resumed.preserveAsBackup))
        assertEquals(listOf(md5Hex(bytes)), server.backups)
        assertTrue(server.observed.isEmpty())
        val regression = SaveRegression(saves, store, baseline = { _, _, _ -> error("Already preserved") })
        val (observed, returned) = regression.capture(owner.backendId, owner, Melon, resumed.spots)
        assertTrue(observed.slots.isEmpty())
        assertEquals(null, returned)
        assertEquals(quarantine, SaveProtectionStore(dir).incident(quarantine.id))
    }

    @Test fun duckStationCardMismatchKeepsChangedCopiesOutOfTheSlotAndIsScopedToTheGame() = runBlocking {
        with(DuckStationReturnFixture()) {
            val other = game.copy(remoteKey = "another game")
            val head = "existing head".toByteArray()
            docs.files["$hostedUri/$expected"] = head
            val placed = saves.changedSince(server.id, game, duck, spots)
            saves.noteHandedOver(server.id, game, duck, spots, placed)
            opened(alternate, 110, "r")
            judge()
            val incident = store.incidents().single()
            assertEquals(IncidentKind.MaybeNewSave, incident.kind)
            assertEquals(alternate, incident.live?.label)
            assertFalse(incident.blocksLaunch)
            assertTrue(copies.preserveReturn(game, duck, spots, preserveAsBackup = false))
            assertTrue(server.backups.isEmpty())
            assertFalse(copies.preserveReturn(other, duck, spots, preserveAsBackup = false))

            val live = "live card progress".toByteArray()
            docs.files["$hostedUri/$alternate"] = live
            probes.stageDuckStationReturn(duck, other, spots, 100, 200)
            probes.stageDuckStationReturn(duck, game, spots, 111, 200)
            assertTrue(saves.queuedCopies().isEmpty())
            probes.stageDuckStationReturn(duck, game, spots, 100, 200)
            assertEquals(md5Hex(live), saves.queuedCopies().single().slot.contentHash)

            val changed = "uncertain card progress".toByteArray()
            docs.files["$hostedUri/$expected"] = changed
            assertTrue(copies.preserveReturn(game, duck, spots, preserveAsBackup = false))
            assertEquals(setOf(md5Hex(live), md5Hex(changed)), server.backups.toSet())
            assertTrue(saves.changedSince(server.id, game, duck, spots).slots.isEmpty())
            assertTrue(server.observed.isEmpty())
            assertTrue(server.calls.isEmpty())
        }
    }

    @Test fun duckStationFlushFromPreviousGameCreatesNeitherIncidentNorBackup() = runBlocking {
        with(DuckStationReturnFixture()) {
            docs.files["$hostedUri/$alternate"] = "previous game's progress".toByteArray()
            opened(alternate, 120, "w")
            judge()
            probes.stageDuckStationReturn(duck, game, spots, 100, 200)
            assertFalse(copies.preserveReturn(game, duck, spots, preserveAsBackup = false))
            assertTrue(store.incidents().isEmpty())
            assertTrue(saves.queuedCopies().isEmpty())
            assertTrue(server.backups.isEmpty())
            assertEquals(LocationFact.Bound(bound), probes.location(duck, reading))
        }
    }

    @Test fun duckStationSameStartAfterClosingUsesTheSerialCardFromTheNewBoot() = runBlocking {
        val title = "Castlevania - Symphony of the Night (USA)_1.mcd"
        val serial = "SLUS-00067_1.mcd"
        with(DuckStationReturnFixture(expected = title)) {
            val serialBytes = ByteArray(128 * 1024) { 2 }
            docs.files["$hostedUri/$title"] = ByteArray(128 * 1024) { 1 }
            docs.files["$hostedUri/$serial"] = serialBytes
            saves.noteHandedOver(server.id, game, duck, spots, saves.changedSince(server.id, game, duck, spots))
            val first = LibraryReturn(game.backendId, game, duck, spots, baseline = reading.copy(atMillis = 90),
                sessionStartedAtMillis = 100, sessionEndedAtMillis = 200)
            opened(title, 110, "r", HostedCardClose.Detached)
            judge(start = first.sessionStartedAtMillis!!, end = first.sessionEndedAtMillis!!, startedByFoldcade = true)
            assertTrue(store.hostedCardChecked(duck.id, game))
            assertTrue(store.incidents().isEmpty())
            assertEquals(OffDeviceFact.Unknown, readSaveReceipt(saves, server, game, spots))

            // DuckStation was closed and changed to Serial in its own settings. Foldcade
            // still holds the run, so the same start boots it using the new card type.
            val running = RunningGame(homeGameId(game.backendId, game.remoteKey), game.label, game.platformId,
                duck.packageNames.single(), DuckStationPlayer.EMULATION_ACTIVITY, Panel.Bottom, false, 100, first)
            val resumed = copies.resume(running, sessionStartedAtMillis = 300) { true }!!.saves!!
            assertEquals(null, resumed.sessionEndedAtMillis)
            assertFalse(resumed.startedByFoldcade)
            opened(serial, 310, "r", HostedCardClose.Detached)
            val start = resumed.sessionStartedAtMillis!!
            val end = 400L
            judge(start = maxOf(start, resumed.baseline!!.atMillis), end = end, startedByFoldcade = resumed.startedByFoldcade)
            probes.stageDuckStationReturn(duck, game, spots, start, end, startedByFoldcade = resumed.startedByFoldcade)
            assertTrue(copies.preserveReturn(game, duck, spots, preserveAsBackup = false))
            copies.keep(game, duck)

            val incident = store.incidents().single()
            assertEquals(serial, incident.live?.label)
            assertEquals("Using SLUS-00067_1.mcd. Check before you play.", SaveProtectionCopy.noticeBody(incident))
            assertEquals(listOf(md5Hex(serialBytes)), server.backups)
            assertEquals(1, incident.kept.size)
            assertTrue(saves.queuedCopies().isEmpty())
            assertTrue(server.observed.isEmpty())
            assertTrue(server.calls.isEmpty())
        }
    }

    @Test fun aResumeThatCalledOffTheReadBackContinuesTheSameSession() = runBlocking {
        with(DuckStationReturnFixture()) {
            // Home ended the session at 200; its read-back was called off before it read anything.
            val returned = LibraryReturn(game.backendId, game, duck, spots, baseline = reading.copy(atMillis = 90),
                sessionStartedAtMillis = 100, sessionEndedAtMillis = 200)
            val running = RunningGame(homeGameId(game.backendId, game.remoteKey), game.label, game.platformId,
                duck.packageNames.single(), DuckStationPlayer.EMULATION_ACTIVITY, Panel.Bottom, false, 100, returned)
            val continued = copies.resume(running, sessionStartedAtMillis = 300, continueSession = true) { true }!!.saves!!
            assertEquals(100L, continued.sessionStartedAtMillis)
            assertEquals(null, continued.sessionEndedAtMillis)
            assertTrue(continued.startedByFoldcade)
            assertEquals(returned.baseline, continued.baseline)
            assertEquals(returned.firstLink, continued.firstLink)
            // An ordinary resume still starts a session of its own.
            val fresh = copies.resume(running, sessionStartedAtMillis = 300) { true }!!.saves!!
            assertEquals(300L, fresh.sessionStartedAtMillis)
            assertFalse(fresh.startedByFoldcade)
            // A Home holding the ended copy still holds the continued session; a fresh resume is another one.
            assertTrue(returned.isSessionOf(continued))
            assertFalse(fresh.isSessionOf(continued))
            assertFalse(null.isSessionOf(continued))
        }
    }

    @Test fun duckStationWarmResumeKeepsNewBytesFromThePreviouslyOpenedCardOnce() = runBlocking {
        with(DuckStationReturnFixture()) {
            val serial = "SLUS-00067_1.mcd"
            val initial = ByteArray(128 * 1024) { 1 }
            val changed = initial.copyOf().also { it[0] = 2 }
            val card = "$hostedUri/$serial"
            docs.files[card] = initial
            opened(serial, 110, "r", HostedCardClose.Detached)
            judge(start = 100, end = 200, startedByFoldcade = true)
            probes.stageDuckStationReturn(duck, game, spots, 100, 200)
            copies.keep(game, duck)
            assertEquals(listOf(md5Hex(initial)), server.backups)
            judge(start = 100, end = 200, startedByFoldcade = true)
            probes.stageDuckStationReturn(duck, game, spots, 100, 200)
            assertTrue(saves.queuedCopies().isEmpty())
            val incident = store.incidents().single()

            val first = LibraryReturn(game.backendId, game, duck, spots, sessionStartedAtMillis = 100, sessionEndedAtMillis = 200)
            val running = RunningGame(homeGameId(game.backendId, game.remoteKey), game.label, game.platformId,
                duck.packageNames.single(), DuckStationPlayer.EMULATION_ACTIVITY, Panel.Bottom, false, 100, first)
            val resumed = copies.resume(running, sessionStartedAtMillis = 300) { true }!!.saves!!
            val start = resumed.sessionStartedAtMillis!!
            // The activity is still running. Saving writes a temp file and publishes the same card.
            opened("card.tmp", 350, "w", HostedCardClose.Detached)
            published("card.tmp", serial, 352)
            docs.files[card] = changed
            judge(start = start, end = 400, startedByFoldcade = resumed.startedByFoldcade)
            assertEquals(incident, store.incidents().single())
            probes.stageDuckStationReturn(duck, game, spots, start, 400, startedByFoldcade = resumed.startedByFoldcade)
            assertEquals(listOf(md5Hex(changed)), saves.queuedCopies().map { it.slot.contentHash })
            assertTrue(copies.preserveReturn(game, duck, spots, preserveAsBackup = resumed.preserveAsBackup))
            copies.keep(game, duck)

            probes.stageDuckStationReturn(duck, game, spots, start, 400, startedByFoldcade = resumed.startedByFoldcade)
            assertTrue(saves.queuedCopies().isEmpty())
            assertEquals(listOf(md5Hex(initial), md5Hex(changed)), server.backups)
            assertTrue(server.observed.isEmpty())
        }
    }

    @Test fun confirmedBridgeDefaultClearsAnOlderHostedFolderStop() {
        with(DuckStationReturnFixture()) {
            check(130, "/sdcard/Scratch Cards")
            val id = folderDocumentId(DuckStationPlayer.DATA_FOLDER)
            val bridge = folderDocumentUri(treeUri(DEBUG_SAVES, DATA_ID), id)
            val root = FolderRef(id, duck.hostedFolderTitle)
            val snapshot = reading.copy(roots = listOf(reading.roots.single().copy(root = root)))
            val config = DuckStationSaveEvidence(
                listOf(DuckStationCardSettings(null, "PerGameTitle", null, null)), bridge, "app.foldcade"
            )
            probes.checkDuckStationConfig(duck, reading, 150L to config)
            assertTrue(store.incidents().single().blocksLaunch)
            duck.cardDataRoot = bridge
            probes.checkDuckStationConfig(duck, snapshot, 129L to config)
            assertTrue(store.incidents().single().blocksLaunch)
            probes.checkDuckStationConfig(duck, snapshot, 150L to config)
            assertTrue(store.incidents().isEmpty())
            assertEquals(LocationFact.Bound(root, 150), probes.location(duck, snapshot))
        }
    }

    @Test fun duckStationFolderStopRequiresNewerMatchingConfigBeforeAnOpenCanVerify() {
        with(DuckStationReturnFixture()) {
            opened(expected, 110, "r")
            judge(end = 115)
            assertTrue(store.hostedCardChecked(duck.id, game))
            assertEquals(RootVerdict.NoNews, check(100, "/sdcard/Old Cards"))

            val moved = check(130, "/sdcard/Scratch Cards")
            assertEquals(FolderRef("primary:Scratch Cards", "Scratch Cards"), (moved as RootVerdict.UsesOther).live)
            opened("tmp", 140, "w")
            published("tmp", expected, 141)
            judge(moved)
            assertTrue(probes.location(duck, reading) is LocationFact.Mismatch)
            assertFalse(store.hostedCardChecked(duck.id, game))

            assertEquals(RootVerdict.NoNews, check(130, hostedPath))
            judge() // A missing config reading must also leave the stored stop in place.
            assertEquals(130L, store.incidents().single().openedAtMillis)
            assertTrue(store.incidents().single().blocksLaunch)
            assertFalse(store.hostedCardChecked(duck.id, game))
            assertEquals(RootVerdict.NoNews, check(129, hostedPath))
            assertTrue(store.incidents().single().blocksLaunch)

            assertEquals(RootVerdict.NoNews, check(150, hostedPath))
            assertTrue(store.incidents().isEmpty())
            judge() // An open before the confirmed repair cannot verify the rebound folder.
            assertEquals(LocationFact.Bound(bound, 150), probes.location(duck, reading))
            assertEquals(RootVerdict.NoNews, check(145, "/sdcard/Scratch Cards"))
            assertEquals(RootVerdict.NoNews, check(150, "/sdcard/Scratch Cards"))
            assertTrue(store.incidents().isEmpty())

            opened(expected, 160, "r")
            judge(start = 151)
            assertEquals(LocationFact.Verified(bound, Evidence(EvidenceKind.HostedOpen, expected), 160), probes.location(duck, reading))
            assertTrue(store.hostedCardChecked(duck.id, game))
        }
    }

    @Test fun duckStationSilenceAfterAConfirmedLaunchIsDismissibleAndLaterProofClearsIt() = runBlocking {
        with(DuckStationReturnFixture()) {
            opened(expected, 110, "r")
            judge()
            assertTrue(store.hostedCardChecked(duck.id, game))

            judge(start = 1_000, end = 21_000, startedByFoldcade = true, gameReached = true)
            val incident = store.incidents().single()
            assertEquals(IncidentKind.MaybeWrongFolder, incident.kind)
            assertTrue(canConfirmSaveLocation(incident))
            assertFalse(incident.blocksLaunch)
            assertFalse(copies.preserveReturn(game, duck, spots, preserveAsBackup = false))
            assertFalse(store.hostedCardChecked(duck.id, game))
            assertEquals(LocationFact.Bound(bound, 110), probes.location(duck, reading))

            judge() // A retried read from the older game cannot clear a later warning.
            assertEquals(incident, store.incidents().single())
            opened(expected, 22_000, "r")
            judge(start = 22_000, end = 23_000)
            assertTrue(store.incidents().isEmpty())
            assertTrue(store.hostedCardChecked(duck.id, game))
        }
    }

    @Test fun duckStationSilenceSkipsShortResumedUnconfirmedAndDisabledSessions() {
        with(DuckStationReturnFixture()) {
            val start = 1_000L
            val end = 21_000L
            judge(start = start, end = end - 1, startedByFoldcade = true, gameReached = true)
            judge(start = start, end = end, gameReached = true)
            judge(start = start, end = end, startedByFoldcade = true)
            judge(start = start, end = end, startedByFoldcade = true, gameReached = true, hadExpectedCard = false)
            judge(start = start, end = end, startedByFoldcade = true, gameReached = true, config = config(hostedPath, "None"))
            assertTrue(store.incidents().isEmpty())
            // Card 2 counts as activity even though it cannot verify card 1.
            opened("Other slot_2.mcd", 2_000, "r")
            judge(start = start, end = end, startedByFoldcade = true, gameReached = true)
            assertTrue(store.incidents().isEmpty())
        }
        with(DuckStationReturnFixture(recordingSince = 2_000)) {
            judge(start = 1_000, end = 21_000, startedByFoldcade = true, gameReached = true)
            assertTrue(store.incidents().isEmpty())
        }
    }

    private inner class DuckStationReturnFixture(recordingSince: Long = 0, val expected: String = "RomM name_1.mcd") {
        private val appPackage = "app.foldcade"
        val duck = DuckStationPlayer()
        val game = owner.copy(platformId = duck.platformId)
        private val caller = HostedCardCaller(1443, DuckStationPlayer.PACKAGE)
        private val rootId = HostedFolders.rootId(duck.id)
        val hostedUri = treeUri("$appPackage.saves", rootId)
        val hostedPath = "/android_content/$appPackage.saves/tree@foldcade/${duck.id}"
        val bound = FolderRef(storageIdentity(hostedUri), duck.hostedFolderTitle)
        val reading = ProbeSnapshot(200, 10, caller.packageName, listOf(RootReading(bound, true, emptyList(), null, true, null, true)))
        val alternate = "DuckStation title_1.mcd"
        val spots = listOf(SaveSpot(DuckStationPlayer.CARD_SLOT, hostedUri, expected))
        val store = SaveProtectionStore(Files.createTempDirectory("duckstation-return"))
        private val opens = HostedCardOpens(recordingSinceMillis = recordingSince)
        val copies = SaveIncidentCopies(saves, plugins, store)
        private val context = object : android.content.ContextWrapper(null) {
            override fun getPackageName() = appPackage
        }
        val probes = SaveProbes(context, saves, store, { null }, copies, hostedCardOpens = opens)

        fun opened(name: String, at: Long, mode: String, closeStatus: HostedCardClose? = null) {
            val id = opens.opened(HostedCardOpen(caller, "$rootId/$name", mode, canRead = 'r' in mode, canWrite = 'w' in mode, openedAtMillis = at))
            if (closeStatus != null) opens.closed(id, at + 1, closeStatus)
        }

        fun published(from: String, to: String, at: Long) =
            opens.published(caller, "$rootId/$from", "$rootId/$to", at)

        fun config(directory: String, type: String = "PerGameTitle") =
            DuckStationSaveEvidence(listOf(DuckStationCardSettings(directory, type, null, null)), duck.suggestedSaveFolder, appPackage)

        fun check(at: Long, directory: String) = probes.checkDuckStationConfig(duck, reading, at to config(directory))

        fun judge(verdict: RootVerdict = RootVerdict.NoNews, start: Long = 100, end: Long = 200,
            startedByFoldcade: Boolean = false, gameReached: Boolean = false, config: DuckStationSaveEvidence? = null,
            hadExpectedCard: Boolean = true) =
            probes.judgeDuckStationReturn(duck, game, reading.copy(atMillis = end), config, verdict, caller, spots,
                start, end, startedByFoldcade, hadExpectedCard) { gameReached }
    }

    @Test fun offlineFixThenPlayAndIncidentClosureStillUploadsItsBackupAfterRestartAndReconnect() = runBlocking {
        val directory = Files.createTempDirectory("incident")
        val store = SaveProtectionStore(directory)
        val incident = incident(IncidentKind.WrongFolder)
        store.put(incident)
        val copies = SaveIncidentCopies(saves, plugins, store)
        val spots = saves.spots(Melon, owner, local)
        docs.files["$SAVES/Tetris DS (USA).sav"] = "live before Fix".toByteArray()
        server.backupsFail = true
        copies.stage(owner, Melon, spots, incident, mark = true)
        copies.keep(owner, Melon)
        val queued = saves.queuedCopies().single()
        val file = java.nio.file.Paths.get(java.net.URI(queued.slot.contentUri!!))
        val sidecar = file.resolveSibling("${file.fileName}.json")
        store.put(store.incidents().single().copy(repair = RepairState.Done))
        server.toPlace = "RomM head"
        LaunchSaves(saves, plugins, preserveOutside = copies::preserveBeforeLaunch) { awaiting += it }
            .prepare(GameRoute("tile", play, owner), Melon, local)
        assertEquals("RomM head", docs.files.getValue("$SAVES/Tetris DS (USA).sav").toString(Charsets.UTF_8))
        docs.files["$SAVES/Tetris DS (USA).sav"] = "normal progress".toByteArray()
        val observed = saves.changedSince(owner.backendId, owner, Melon, spots)
        plugins.reconcile(owner.backendId, owner, Melon, observed)
        saves.noteHandedOver(owner.backendId, owner, Melon, spots, observed)
        copies.keep(owner, Melon) // still offline
        val probes = SaveProbes(android.content.ContextWrapper(null), saves, store, { SAVES }, copies)
        val reading = RootReading(incident.bound!!, true, emptyList(), "normal", true, true, true)
        probes.apply(Melon, ProbeSnapshot(200, 1, "emulator", listOf(reading)), RootVerdict.Uses(reading.root, incident.evidence, 200))
        assertTrue(store.incidents().isEmpty())
        assertTrue(Files.exists(file))
        assertTrue(Files.exists(sidecar))
        val restartedSaves = PlayerSaves(docs, Marks(marks), Files.createTempDirectory("backups"), handover)
        val restarted = SaveIncidentCopies(restartedSaves, plugins, SaveProtectionStore(directory))
        server.backupsFail = false
        restarted.keepAll(owner.backendId)
        assertEquals(listOf(md5Hex("live before Fix".toByteArray())), server.backups)
        assertEquals(listOf(md5Hex("normal progress".toByteArray())), server.observed)
        assertTrue(restartedSaves.queuedCopies().isEmpty())
        assertFalse(Files.exists(file))
        assertFalse(Files.exists(sidecar))
    }

    @Test fun aReboundFenceBacksUpGameBFirstSeenAfterRestartInsteadOfPromotingIt() = runBlocking {
        val directory = Files.createTempDirectory("handover-fence")
        val store = SaveProtectionStore(directory)
        store.rebound(Melon.id, 100)
        store.handled(Melon.id, owner) // Fix only saw game A in the previous process.
        val gameB = owner.copy(remoteKey = "other", label = "Other")
        val target = LaunchTarget.ContentUri("content://other")
        docs.names[target.uri] = "Other.nds"
        docs.files["$SAVES/Other.sav"] = "live B".toByteArray()
        server.toPlace = "RomM B head"
        val restored = SaveProtectionStore(directory)
        val copies = SaveIncidentCopies(saves, plugins, restored)
        val launch = LaunchSaves(saves, plugins, preserveOutside = copies::preserveBeforeLaunch) { awaiting += it }
        launch.prepare(GameRoute("other-tile", gameB, gameB), Melon, target)
        assertEquals(listOf("prepareLaunch:other"), server.calls)
        assertTrue(server.observed.isEmpty())
        assertEquals(listOf(md5Hex("live B".toByteArray())), server.backups)
        assertEquals("RomM B head", docs.files.getValue("$SAVES/Other.sav").toString(Charsets.UTF_8))
        assertFalse(SaveProtectionStore(directory).needsBackup(Melon.id, gameB))
        launch.prepare(GameRoute("other-tile", gameB, gameB), Melon, target)
        assertEquals(1, server.backups.size)
    }

    @Test fun aVerifiedHeadPlacementClearsTheFenceForAnAbsentOrMatchingFirstCopy() = runBlocking {
        val file = "$SAVES/Tetris DS (USA).sav"
        for (matching in listOf(false, true)) {
            server.calls.clear(); server.observed.clear(); server.backups.clear()
            docs.files.remove(file)
            server.toPlace = "RomM head"
            val spots = saves.spots(Melon, owner, local)
            if (matching) {
                docs.files[file] = "RomM head".toByteArray()
                assertTrue(saves.place(owner.backendId, owner, Melon, spots, listOf(PlacedSave("sav", "lib://server", md5Hex("RomM head".toByteArray())))))
            }
            val directory = Files.createTempDirectory("placement-fence")
            val store = SaveProtectionStore(directory)
            store.rebound(Melon.id, 100)
            val copies = SaveIncidentCopies(saves, plugins, store)
            val launch = LaunchSaves(saves, plugins, preserveOutside = copies::preserveBeforeLaunch,
                onHeadPlaced = copies::headPlaced) { awaiting += it }
            launch.prepare(GameRoute("tile", play, owner), Melon, local)
            assertEquals("RomM head", String(docs.files.getValue(file)))
            assertFalse(SaveProtectionStore(directory).needsBackup(Melon.id, owner))
            docs.files[file] = "later legitimate progress".toByteArray()
            server.toPlace = "later legitimate progress"
            launch.prepare(GameRoute("tile", play, owner), Melon, local)
            assertEquals(listOf(md5Hex("later legitimate progress".toByteArray())), server.observed)
            assertTrue(server.backups.isEmpty())
        }
    }

    @Test fun failedNonStrictReadsAndFailedPlacementDoNotClearTheFence() = runBlocking {
        val store = SaveProtectionStore(Files.createTempDirectory("unreadable-fence"))
        store.rebound(Melon.id, 100)
        val copies = SaveIncidentCopies(saves, plugins, store)
        server.toPlace = "RomM head"
        docs.files["$SAVES/Tetris DS (USA).sav"] = "unreadable outside progress".toByteArray()
        docs.unreadable = true
        val launch = LaunchSaves(saves, plugins, preserveOutside = copies::preserveBeforeLaunch,
            onHeadPlaced = copies::headPlaced) { awaiting += it }
        assertTrue(runCatching { launch.prepare(GameRoute("tile", play, owner), Melon, local) }.exceptionOrNull() is SaveNotPlaced)
        assertTrue(store.needsBackup(Melon.id, owner))
        assertTrue(server.observed.isEmpty())
        assertEquals("unreadable outside progress", String(docs.files.getValue("$SAVES/Tetris DS (USA).sav")))
    }

    @Test fun anUnresolvableSpotKeepsItsPendingLatchWithoutInventingALaunchStop() = runBlocking {
        val unresolved = object : Player by Melon {
            override fun saveFileName(slot: String, romFileName: String): String? = null
        }
        val store = SaveProtectionStore(Files.createTempDirectory("unresolved-return"))
        store.requireBackup(unresolved.id, owner)
        val copies = SaveIncidentCopies(saves, plugins, store)
        val launch = LaunchSaves(saves, plugins, preserveOutside = copies::preserveBeforeLaunch,
            onHeadPlaced = copies::headPlaced) { awaiting += it }
        val prepared = launch.prepare(GameRoute("tile", owner, owner), unresolved, local)
        assertTrue(prepared.spots.isEmpty())
        assertTrue(store.pendingBackup(unresolved.id, owner))
        assertTrue(store.needsBackup(unresolved.id, owner))
        assertEquals(listOf("prepareLaunch:12"), server.calls)
        assertTrue(server.observed.isEmpty())
    }

    @Test fun aFencedOptOutLatchesWithoutAnIncidentAndKeepsItsReturnAsABackup() = runBlocking {
        val store = SaveProtectionStore(Files.createTempDirectory("fenced-opt-out"))
        store.rebound(Melon.id, 100)
        assertTrue(store.incidents().isEmpty())
        assertFalse(store.pendingBackup(Melon.id, owner))
        val copies = SaveIncidentCopies(saves, plugins, store)
        val backupOnly = copies.beginUnprotected(owner, Melon)
        assertTrue(backupOnly)
        assertTrue(store.pendingBackup(Melon.id, owner))
        docs.files["$SAVES/Tetris DS (USA).sav"] = "opt-out progress".toByteArray()
        assertTrue(copies.preserveReturn(owner, Melon, saves.spots(Melon, owner, local), backupOnly))
        assertEquals(listOf(md5Hex("opt-out progress".toByteArray())), server.backups)
        assertTrue(server.observed.isEmpty())
    }

    @Test fun aStartedBypassRemainsBackupOnlyIfFixClosesItsIncidentBeforeReturn() = runBlocking {
        val directory = Files.createTempDirectory("bypass-return")
        val store = SaveProtectionStore(directory)
        val incident = incident(IncidentKind.WrongFolder)
        store.put(incident)
        val copies = SaveIncidentCopies(saves, plugins, store)
        LaunchSaves(saves, plugins) { awaiting += it }.prepare(GameRoute("tile", owner, owner), Melon, local, syncing = false)
        // Preparation, cancelling, or a refused Android start cannot set this latch.
        assertFalse(store.incidents().single().recoveryRequired)
        assertFalse(store.pendingBackup(Melon.id, owner))
        val backupOnly = copies.beginUnprotected(owner, Melon) // actual successful start
        assertTrue(backupOnly)
        val pending = LibraryReturn(owner.backendId, owner, Melon, targetUri = local.uri, unprotectedSession = true, preserveAsBackup = backupOnly)
        store.close(incident.id) // guided Fix completed from R1 while the emulator remained open
        val restored = SaveProtectionStore(directory)
        val returned = decodeLibraryReturn(pending.encode()) { Melon }!!
        docs.files["$SAVES/Tetris DS (USA).sav"] = "bypass progress".toByteArray()
        val restarted = SaveIncidentCopies(saves, plugins, restored)
        assertTrue(restarted.preserveReturn(returned.game, returned.player, returnSpots(saves, returned), returned.preserveAsBackup))
        assertEquals(listOf(md5Hex("bypass progress".toByteArray())), server.backups)
        assertTrue(server.calls.isEmpty())
        assertTrue(server.observed.isEmpty())
        assertFalse(restored.pendingBackup(Melon.id, owner))
    }

    @Test fun aFailedStrictBypassReadKeepsItsLatchAndStopsTheNextPlacementUntilItCanStage() = runBlocking {
        val directory = Files.createTempDirectory("bypass-retry")
        val store = SaveProtectionStore(directory)
        store.put(incident(IncidentKind.WrongFolder))
        val copies = SaveIncidentCopies(saves, plugins, store)
        val backupOnly = copies.beginUnprotected(owner, Melon)
        val spots = saves.spots(Melon, owner, local)
        docs.files["$SAVES/Tetris DS (USA).sav"] = "unread progress".toByteArray()
        docs.unreadable = true
        assertTrue(runCatching { copies.preserveReturn(owner, Melon, spots, backupOnly) }.exceptionOrNull() is SaveNotPlaced)
        store.close(store.incidents().single().id)
        val restored = SaveProtectionStore(directory)
        val restarted = SaveIncidentCopies(saves, plugins, restored)
        server.toPlace = "RomM head"
        val launch = LaunchSaves(saves, plugins, preserveOutside = restarted::preserveBeforeLaunch) { awaiting += it }
        assertTrue(runCatching { launch.prepare(GameRoute("tile", play, owner), Melon, local) }.exceptionOrNull() is SaveNotPlaced)
        assertTrue(restored.pendingBackup(Melon.id, owner))
        assertTrue(server.calls.isEmpty())
        assertEquals("unread progress", docs.files.getValue("$SAVES/Tetris DS (USA).sav").toString(Charsets.UTF_8))
        docs.unreadable = false
        launch.prepare(GameRoute("tile", play, owner), Melon, local)
        assertEquals(listOf(md5Hex("unread progress".toByteArray())), server.backups)
        assertTrue(server.observed.isEmpty())
        assertFalse(restored.pendingBackup(Melon.id, owner))
    }

    @Test fun storedIncidentsStillGateWhenProbingThrowsButDoneDoesNot() {
        val store = SaveProtectionStore(Files.createTempDirectory("incident"))
        val copies = SaveIncidentCopies(saves, plugins, store)
        val player = object : Player by Melon, app.foldcade.api.plugin.SaveFolderHolder {
            override fun bindSaveFolder(contentUri: String) = Unit
            override fun hasSaveFolder() = true
        }
        val probes = SaveProbes(android.content.ContextWrapper(null), saves, store, { throw java.io.IOException("probe failed") }, copies)
        var publications = 0
        probes.gate(player, owner, local) { publications++; assertEquals(null, it) }
        assertEquals(1, publications)
        store.put(incident(IncidentKind.WrongFolder))
        assertTrue(runCatching { probes.gate(player, owner, local) }.exceptionOrNull() is SaveProtectionStop)
        store.put(incident(IncidentKind.WrongFolder).copy(repair = RepairState.Done))
        probes.gate(player, owner, local)
    }

    @Test fun aRetroArchOverrideOnlyGatesTheAffectedGameAndFencesItsBytes() {
        val store = SaveProtectionStore(Files.createTempDirectory("retroarch-gate"))
        val copies = SaveIncidentCopies(saves, plugins, store)
        val player = app.foldcade.plugins.retroarch.RetroArchEntry().players.single { it.platformId == "game-boy-advance" }
        val gba = owner.copy(platformId = player.platformId)
        val probes = SaveProbes(android.content.ContextWrapper(null), saves, store, { SAVES }, copies)
        val bound = FolderRef("primary:RetroArch/saves", "RetroArch/saves")
        val live = FolderRef("primary:ROMs/GBA", "ROMs/GBA")
        val config = ConfigSavePath("/saves/mGBA/Game.srm", "/ROMs/GBA/Game.srm", live, true)
        val snapshot = ProbeSnapshot(100, 1, "com.retroarch.aarch64",
            listOf(RootReading(bound, true, emptyList(), null, true, null, null)), config)
        assertTrue(probes.check(player, snapshot, gba) is RootVerdict.UsesOther)
        assertTrue(store.pendingBackup("retroarch", gba))
        assertTrue(runCatching { probes.gate(player, gba, local) }.exceptionOrNull() is SaveProtectionStop)
        val other = gba.copy(remoteKey = "other")
        probes.gate(player, other, local)
        assertFalse(store.pendingBackup("retroarch", other))
        assertFalse(probes.location(player, snapshot) is LocationFact.Mismatch)
    }

    @Test fun anUnknownEdenConfigClearsTheCheckedLocationAcrossRestart() {
        val directory = Files.createTempDirectory("eden-check")
        val store = SaveProtectionStore(directory)
        val player = app.foldcade.plugins.eden.EdenPlayer()
        val pkg = player.packageNames.first()
        val root = FolderRef("$pkg.user:root", "Eden")
        val snapshot = ProbeSnapshot(100, 1, pkg, listOf(RootReading(root, true, emptyList(), null, true, true, null)))
        val probes = SaveProbes(android.content.ContextWrapper(null), saves, store, { error("Eden resolution supplied") }, SaveIncidentCopies(saves, plugins, store))
        store.verified(player.id, root, Evidence(EvidenceKind.Config, "Eden's save folder"), 50, pkg, 1, true)
        assertTrue(probes.location(player, snapshot) is LocationFact.Verified)

        assertEquals(RootVerdict.NoNews, probes.check(player, snapshot, eden = EdenSaveAccess.Unknown))
        assertEquals(LocationFact.Bound(root, 100), probes.location(player, snapshot))
        assertEquals(LocationFact.Bound(root, 100), SaveProtectionStore(directory).location(player.id, root, pkg, 1))
        assertTrue(store.incidents().isEmpty())

        val nand = EdenSaveDirectory("primary:nand", "content://$pkg.user/tree/root", "nand")
        val recovered = EdenSaveAccess.Ready(nand.uri, nand, nand, app.foldcade.plugins.eden.EdenProfile.Missing, configured = false)
        assertEquals(RootVerdict.NoNews, probes.check(player, snapshot.copy(atMillis = 150), eden = recovered))
        probes.check(player, snapshot.copy(atMillis = 200), eden = recovered.copy(
            profile = app.foldcade.plugins.eden.EdenProfile.User("01" + "00".repeat(15))))
        assertEquals(LocationFact.Verified(root, Evidence(EvidenceKind.OwnProvider, "Eden’s own folder"), 200), probes.location(player, snapshot))
    }

    @Test fun rootRecoveryClosesItsCauseAndUsesClosesBindingAndDoneButBypassesNeverVerify() {
        val store = SaveProtectionStore(Files.createTempDirectory("incident"))
        val copies = SaveIncidentCopies(saves, plugins, store)
        val probes = SaveProbes(android.content.ContextWrapper(null), saves, store, { SAVES }, copies)
        val incident = incident(IncidentKind.WrongFolder)
        val reading = RootReading(incident.bound!!, true, emptyList(), null, true, true, true)
        val snapshot = ProbeSnapshot(100, 1, "emulator", listOf(reading))
        for (kind in listOf(IncidentKind.LostAccess, IncidentKind.FolderEmptied)) {
            store.put(incident(kind))
            probes.check(Melon, snapshot)
            assertTrue(store.incidents().isEmpty())
        }
        for (repair in listOf(RepairState.Binding, RepairState.Done)) {
            store.put(incident.copy(repair = repair))
            probes.apply(Melon, snapshot, RootVerdict.Uses(reading.root, incident.evidence, 100))
            assertTrue(store.incidents().isEmpty())
        }
        store.put(incident.copy(repair = RepairState.Done))
        probes.apply(Melon, snapshot, RootVerdict.UsesOther(null, incident.evidence, 200))
        assertTrue(store.incidents().single().blocksLaunch)
        assertEquals(RepairState.NotStarted, store.incidents().single().repair)
        store.bound(Melon.id, reading.root, "emulator", 1, 1)
        store.put(incident.copy(recoveryRequired = true))
        probes.apply(Melon, snapshot, RootVerdict.Uses(reading.root, incident.evidence, 100))
        assertTrue(store.incidents().isNotEmpty())
        assertTrue(store.location(Melon.id, reading.root, "emulator", 1) is LocationFact.Bound)
    }

    private fun incident(kind: IncidentKind) = SaveIncident("$kind:melonds", kind, "melonds", "melonDS", emptyList(),
        FolderRef("primary:saves", "saves"), null, Evidence(EvidenceKind.SessionWrite, "saved elsewhere"), 1)

    @Test fun anUnmovedLaunchLogOpensAWrongFolderIncidentImmediatelyButAResumeDoesNot() {
        val store = SaveProtectionStore(Files.createTempDirectory("silent-start"))
        val copies = SaveIncidentCopies(saves, plugins, store)
        val probes = SaveProbes(android.content.ContextWrapper(null), saves, store, { SAVES }, copies)
        val root = FolderRef("primary:Azahar", "Azahar")
        val signal = SignalReading("log/azahar_log.txt", root.identity, 50, true, true)
        val reading = RootReading(root, true, listOf(signal), "unchanged", true, true, true)
        val before = ProbeSnapshot(100, 1, "azahar", listOf(reading))
        val after = before.copy(atMillis = 30_100)
        probes.noteSession(Melon, owner, before, after, startedByFoldcade = false)
        assertTrue(store.incidents().isEmpty())
        probes.noteSession(Melon, owner, before, after, sessionMillis = 5_000)
        assertTrue(store.incidents().isEmpty()) // Preparation time does not count as time in the game.
        probes.noteSession(Melon, owner, before, after)
        val incident = store.incidents().single()
        assertEquals(IncidentKind.WrongFolder, incident.kind)
        assertTrue(incident.blocksLaunch)
        assertEquals(null, incident.live)
        assertEquals("${Melon.displayName} didn’t use this folder last time you played.", incident.evidence.detail)
        val location = probes.location(Melon, after)
        val facts = SaveFacts(SaveKeeper.Emulator("Azahar"), location, SpotFact.Resolved, OffDeviceFact.OnRomm(100), null, store.incidents(), true)
        val status = deriveSaveStatus(facts)
        assertTrue(status is SaveStatus.Problem)
        val hero = HeroSubject.Item(HeroItem("game", "Game", "Nintendo 3DS"))
        assertFalse(heroFactText(hero, status).text.contains("Saved to RomM"))
    }

    @Test fun aNewlyDiscoveredLiveRootIsKeptAsABackupWithoutChangingTheHead() = runBlocking {
        val store = SaveProtectionStore(Files.createTempDirectory("discovered-copy"))
        val copies = SaveIncidentCopies(saves, plugins, store)
        val probes = SaveProbes(android.content.ContextWrapper(null), saves, store, { SAVES }, copies)
        val bound = FolderRef("primary:Azahar", "Azahar")
        val live = FolderRef("primary:AzaharQA", "AzaharQA")
        val root = RootReading(bound, true, listOf(SignalReading("log", bound.identity, 50, true, true)), "old", true, true, true)
        val before = ProbeSnapshot(100, 1, "azahar", listOf(root))
        val after = before.copy(atMillis = 30_100, roots = listOf(root, root.copy(root = live, bound = false,
            signals = listOf(SignalReading("log", live.identity, 20_100, true, true)), spotHash = "live progress")))
        probes.noteSession(Melon, owner, before, after)
        assertEquals(live, store.incidents().single().live)
        val uri = "content://live"
        docs.files["$uri/Tetris DS (USA).sav"] = "live progress".toByteArray()
        val spot = SaveSpot("sav", uri, "Tetris DS (USA).sav")
        copies.stage(owner, Melon, listOf(spot), store.incidents().single(), mark = false)
        copies.keep(owner, Melon)
        assertEquals(listOf(md5Hex("live progress".toByteArray())), server.backups)
        assertTrue(server.calls.isEmpty())
        assertTrue(server.observed.isEmpty())
    }

    @Test fun baselineIsTakenAfterFoldcadesOwnPlacement() = runBlocking {
        server.toPlace = "placed"
        var snapshotted = false
        LaunchSaves(saves, plugins, baseline = { _, _, _, _ ->
            assertEquals("placed", docs.files["$SAVES/Tetris DS (USA).sav"]?.toString(Charsets.UTF_8))
            snapshotted = true
            null
        }) { awaiting += it }.prepare(GameRoute("tile", play, owner), Melon, local)
        assertTrue(snapshotted)
    }

    @Test fun unresolvedPspAndGameCubeSavesNeverAcknowledgeAnIncomingHead() = runBlocking {
        val players = listOf(app.foldcade.plugins.ppsspp.PpssppPlayer(), app.foldcade.plugins.dolphin.DolphinPlayer(), app.foldcade.plugins.explus.ExPlusEntry().players.first())
        for (player in players) {
            (player as app.foldcade.api.plugin.SaveFolderHolder).bindSaveFolder("content://test/tree/saves")
            server.held = player.saveDeclarations(owner).map { it.slot }
            server.listingFails = true
            val failure = runCatching { prepareFiles(GameRoute("tile", owner, owner), player) }.exceptionOrNull()
            assertTrue(failure is UnresolvedSaveNotPlaced)
            val pending = unresolvedSaveHold(failure as SaveNotPlaced) { PendingBackendLaunch("Game", player.platformId, GameRoute("tile", owner, owner), player.id, Panel.Bottom) }
            assertNotNull(pending)
            assertFalse((failure as UnresolvedSaveNotPlaced).needsEdenUser)
            assertTrue(server.calls.isEmpty())
            assertTrue(firmwarePasses.isEmpty())
        }
    }

    @Test fun unresolvedPspAndGameCubePlayOfflineWithoutNegotiationAndRemainUnreachable() = runBlocking {
        val players = listOf(app.foldcade.plugins.ppsspp.PpssppPlayer(), app.foldcade.plugins.dolphin.DolphinPlayer(), app.foldcade.plugins.explus.ExPlusEntry().players.first())
        for (player in players) {
            (player as app.foldcade.api.plugin.SaveFolderHolder).bindSaveFolder("content://test/tree/saves")
            server.listingFails = true
            var reported = false
            val listingCount = server.listings
            val passes = firmwarePasses.size
            val prepared = prepareFiles(GameRoute("tile", owner, owner), player, onSpots = { _, picked, spots ->
                assertEquals(player.id, picked.id)
                assertTrue(spots.isEmpty())
                reported = true
            })
            assertTrue(reported)
            assertEquals(local, prepared.target)
            assertTrue(prepared.spots.isEmpty())
            assertEquals(listingCount + 1, server.listings)
            assertTrue(server.calls.isEmpty())
            assertTrue(docs.files.isEmpty())
            assertTrue(marks.isEmpty())
            assertTrue(awaiting.isEmpty())
            assertEquals(passes + 1, firmwarePasses.size)
            assertEquals(local to owner.backendId, firmwarePasses.last())
        }
    }

    @Test fun anUnavailableFirstListingDoesNotHideAnIncomingSaveFromAnotherCopy() = runBlocking {
        val second = owner.copy(backendId = "folder", remoteKey = "other")
        val players = listOf(app.foldcade.plugins.ppsspp.PpssppPlayer(), app.foldcade.plugins.dolphin.DolphinPlayer(), app.foldcade.plugins.explus.ExPlusEntry().players.first())
        for (player in players) {
            (player as app.foldcade.api.plugin.SaveFolderHolder).bindSaveFolder("content://test/tree/saves")
            server.listingFails = true
            folder.remoteSlot = player.saveDeclarations(second).single().slot
            val listingCount = server.listings
            val secondListingCount = folder.listings
            val failure = runCatching {
                prepareFiles(GameRoute("tile", owner, owner, servers = listOf(owner, second)), player)
            }.exceptionOrNull()
            assertTrue(failure is UnresolvedSaveNotPlaced)
            assertEquals(listingCount + 1, server.listings)
            assertEquals(secondListingCount + 1, folder.listings)
            assertTrue(server.calls.isEmpty())
            assertTrue(folder.calls.isEmpty())
            assertTrue(docs.files.isEmpty())
            assertTrue(firmwarePasses.isEmpty())
        }
    }

    @Test fun unresolvedPspAndGameCubeWithAnIncomingSaveRequireTheExplicitPerLaunchChoice() = runBlocking {
        val players = listOf(app.foldcade.plugins.ppsspp.PpssppPlayer(), app.foldcade.plugins.dolphin.DolphinPlayer(), app.foldcade.plugins.explus.ExPlusEntry().players.first())
        for (player in players) {
            (player as app.foldcade.api.plugin.SaveFolderHolder).bindSaveFolder("content://test/tree/saves")
            server.remoteSlot = player.saveDeclarations(owner).single().slot
            val route = GameRoute("tile", owner, owner)
            val passes = firmwarePasses.size
            val failure = runCatching { prepareFiles(route, player) }.exceptionOrNull()
            assertTrue(failure is UnresolvedSaveNotPlaced)
            assertEquals(passes, firmwarePasses.size)
            val pending = unresolvedSaveHold(failure as SaveNotPlaced) { PendingBackendLaunch("Game", player.platformId, route, player.id, Panel.Bottom) }
            val prompt = app.foldcade.language.saveNotPlacedDialog("Game", app.foldcade.language.HostScreen.Bottom, playAnyway = pending != null)
            assertTrue(prompt.buttons.contains(app.foldcade.language.DialogButton.PlayWithoutSyncing))
            assertEquals(app.foldcade.language.Copy.saveUnresolved, prompt.body)
            var declinedFor: String? = null
            answerUnresolvedSaveHold(app.foldcade.language.DialogButton.PlayWithoutSyncing,
                cancel = { error("explicit play does not cancel") }, openPlayer = { error("explicit play does not open settings") },
                playWithoutSyncing = { declinedFor = player.id })
            assertFalse(saveSyncForLaunch(player, declinedFor))
            val listingCount = server.listings
            val prepared = prepareFiles(route, player, syncing = saveSyncForLaunch(player, declinedFor))
            assertEquals(local, prepared.target)
            assertTrue(prepared.spots.isEmpty())
            assertEquals(listingCount, server.listings)
            assertTrue(server.calls.isEmpty())
            assertTrue(docs.files.isEmpty())
            assertTrue(marks.isEmpty())
            assertTrue(awaiting.isEmpty())
            assertEquals(passes + 1, firmwarePasses.size)
            assertEquals(local to owner.backendId, firmwarePasses.last())
            assertTrue(saveSyncForLaunch(player, null))
            assertTrue(saveSyncForLaunch(player, "another-player"))
        }
    }
    @Test fun aRenamedExRomOffersOnlyAPerLaunchOptOutAndLeavesEveryCopyAlone() = runBlocking {
        val player = app.foldcade.plugins.explus.ExPlusEntry().players.first()
        (player as app.foldcade.api.plugin.SaveFolderHolder).bindSaveFolder(SAVES)
        docs.names["content://rf4"] = "New.gba"
        docs.files["$SAVES/Old.sav"] = "original local battery".toByteArray()
        server.placementSlot = "battery"
        server.archiveToPlace = java.io.ByteArrayOutputStream().also { out ->
            java.util.zip.ZipOutputStream(out).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry("Old.sav"))
                zip.write("original server battery".toByteArray())
                zip.closeEntry()
            }
        }.toByteArray()
        var reachable = true
        val route = GameRoute("tile", play, owner)
        suspend fun launch(syncing: Boolean = true) = prepareFiles(route, player, syncing,
            onSpots = { _, _, spots -> reachable = spots.isNotEmpty() })
        val before = docs.files.mapValues { it.value.copyOf() }
        repeat(2) {
            val passes = firmwarePasses.size
            val failure = runCatching { launch() }.exceptionOrNull()
            assertEquals(passes, firmwarePasses.size)
            assertTrue(failure is UnresolvedSaveNotPlaced)
            assertTrue((failure as UnresolvedSaveNotPlaced).incompatible)
            val dialog = app.foldcade.language.saveNotPlacedDialog("New", app.foldcade.language.HostScreen.Bottom,
                playAnyway = true, incompatible = failure.incompatible)
            assertEquals(app.foldcade.language.SavePickerCopy.incompatible, dialog.body)
            assertFalse(dialog.buttons.contains(app.foldcade.language.DialogButton.SetUpSaves))
            assertEquals(app.foldcade.language.DialogButton.NotNow, dialog.buttons[dialog.index])
            assertFalse(reachable)
            assertTrue(awaiting.isEmpty())
            assertTrue(marks.isEmpty())
            assertEquals(before.keys, docs.files.keys)
            assertTrue(docs.files["$SAVES/Old.sav"]!!.contentEquals(before.getValue("$SAVES/Old.sav")))
            assertEquals(local, launch(syncing = false).target)
            assertEquals(passes + 1, firmwarePasses.size)
        }
        // A compatible bundle whose write fails must still block, with no opt-out.
        docs.names["content://rf4"] = "Old.gba"
        docs.files.clear()
        docs.failWrites = true
        val passes = firmwarePasses.size
        val failure = runCatching { launch() }.exceptionOrNull()
        assertTrue(failure is SaveNotPlaced)
        assertFalse(failure is UnresolvedSaveNotPlaced)
        assertEquals(passes, firmwarePasses.size)
    }

    @Test fun aReachableExBatteryPlacesItsSaveThenPassesFirmwareExactlyOnce() = runBlocking {
        val player = app.foldcade.plugins.explus.ExPlusEntry().players.first()
        (player as app.foldcade.api.plugin.SaveFolderHolder).bindSaveFolder(SAVES)
        docs.names["content://rf4"] = "New.gba"
        server.placementSlot = "battery"
        val battery = "server battery".toByteArray()
        server.archiveToPlace = java.io.ByteArrayOutputStream().also { out ->
            java.util.zip.ZipOutputStream(out).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry("New.sav")); zip.write(battery); zip.closeEntry()
            }
        }.toByteArray()
        val prepared = prepareFiles(GameRoute("tile", play, owner), player, firmware = {
            assertArrayEquals(battery, docs.files["$SAVES/New.sav"])
        })
        assertEquals(listOf("prepareSaves:12"), server.calls)
        assertEquals(1, prepared.spots.size)
        assertEquals(local, prepared.target)
        assertEquals(listOf(local to owner.backendId), firmwarePasses)
        assertEquals(0, docs.firmwarePublications) // EX players request no BIOS.
        assertEquals(listOf(player.saveFolderId()), awaiting)
    }

    // First link (design §7.1): a folder copy's save meets a RomM copy that already holds a different one.
    private val linkedPlay get() = play.copy(backendId = app.foldcade.localfolder.LocalFolderBackend.ID)
    private val folderSave = "$SAVES/Tetris DS (USA).sav"
    /** Repair can only finish a choice for a folder-holding emulator, so the first-link tests use one. */
    private val folderMelon = object : Player by Melon, app.foldcade.api.plugin.SaveFolderHolder {
        override fun bindSaveFolder(contentUri: String) = Unit
        override fun hasSaveFolder() = true
    }
    private fun version(text: String, slot: String? = "sav", id: String = "head-1") =
        app.foldcade.plugins.romm.RommRepairSave(id, slot, app.foldcade.romm.rommSaveHash(text.toByteArray())!!, 1, 1)
    private var origin = "https://romm.test"
    private fun firstLinkCopies(store: SaveProtectionStore, heads: () -> List<app.foldcade.plugins.romm.RommRepairSave>) =
        SaveIncidentCopies(saves, plugins, store, { origin }, versions = { _, _ -> heads() })
    private fun firstLinkLaunch(copies: SaveIncidentCopies) = LaunchSaves(saves, plugins, firstLink = copies::holdFirstLink) { awaiting += it }
    private suspend fun launchStops(copies: SaveIncidentCopies, player: Player = folderMelon, route: GameRoute = GameRoute("tile", linkedPlay, owner)) =
        (runCatching { firstLinkLaunch(copies).prepare(route, player, local) }.exceptionOrNull() as? SaveProtectionStop)?.incident

    @Test fun aFirstLinkWithASaveRommNeverSawStopsBeforeEitherCopyIsPlacedOrHandedOver() = runBlocking {
        docs.files[folderSave] = "months in the folder".toByteArray()
        server.toPlace = "another device"
        val store = SaveProtectionStore(Files.createTempDirectory("first-link"))
        val copies = firstLinkCopies(store) { listOf(version("another device")) }
        val incident = launchStops(copies)!!
        assertTrue(incident.firstLink)
        assertEquals(IncidentKind.MaybeNewSave, incident.kind)
        assertEquals(RepairState.Keeping, incident.repair)
        assertEquals(firstLinkIncidentId(owner, folderMelon, origin), incident.id)
        assertEquals("content://rf4", incident.subject?.targetUri)
        assertEquals(origin, incident.subject?.origin)
        // Nothing reached RomM's sync, nothing was placed, and the folder's progress is untouched and queued for a Backup.
        assertTrue(server.calls.isEmpty())
        assertTrue(marks.isEmpty())
        assertEquals("months in the folder", String(docs.files.getValue(folderSave)))
        assertEquals(1, saves.queuedCopies().size)
        assertEquals(incident.quarantineSourceUri, incident.staged.single())
        assertTrue(awaiting.isEmpty())
        // Every launch stops again until a copy is chosen, without staging a second copy.
        assertEquals(incident.id, launchStops(copies)?.id)
        assertTrue(server.calls.isEmpty())
        assertEquals(1, saves.queuedCopies().size)
    }

    @Test fun aSaveRommAlreadyKnowsIsAnOldSyncedSaveEvenAfterAReinstall() = runBlocking {
        // A reinstall wiped marks and RomM's cache here: no local history says this slot was ever synced.
        docs.files[folderSave] = "synced last spring".toByteArray()
        for (known in listOf(
            version("synced last spring", id = "older-3"),           // an older version in the same slot
            version("synced last spring", slot = null, id = "kept-9"), // an unslotted Backup
            version("synced last spring", slot = "autosave", id = "argosy-2"), // another client's slot
        )) {
            server.calls.clear()
            marks.clear()
            val store = SaveProtectionStore(Files.createTempDirectory("first-link-known"))
            assertNull(launchStops(firstLinkCopies(store) { listOf(version("newer from the Deck"), known) }))
            // The ordinary sync places RomM's newer head; its existing policy keeps the local bytes.
            assertEquals(listOf("reconcile:12", "prepareSaves:12"), server.calls)
            assertTrue(store.incidents().isEmpty())
        }
    }

    @Test fun aFirstLinkWithTheSameNoOrAnUnverifiableRommHeadSyncsAsBefore() = runBlocking {
        val blankHead = app.foldcade.plugins.romm.RommRepairSave("head-1", "sav", "", 1, 1)
        for (heads in listOf(listOf(version("months in the folder")), emptyList(), listOf(blankHead))) {
            server.calls.clear()
            marks.clear()
            docs.files[folderSave] = "months in the folder".toByteArray()
            val store = SaveProtectionStore(Files.createTempDirectory("first-link-same"))
            assertNull(launchStops(firstLinkCopies(store) { heads }))
            assertEquals(listOf("reconcile:12", "prepareSaves:12"), server.calls)
            assertTrue(store.incidents().isEmpty())
        }
    }

    @Test fun anUnreadableRommOrAnEarlierLinkLeavesTheOrdinarySyncInCharge() = runBlocking {
        docs.files[folderSave] = "months in the folder".toByteArray()
        val store = SaveProtectionStore(Files.createTempDirectory("first-link-offline"))
        assertNull(launchStops(firstLinkCopies(store) { throw java.io.IOException("offline") }))
        assertTrue(store.incidents().isEmpty())
        // Linked before: the library holds this slot, so RomM's sync decides as it always has.
        server.calls.clear()
        server.held = listOf("sav")
        docs.files[folderSave] = "newer here".toByteArray()
        assertNull(launchStops(firstLinkCopies(store) { listOf(version("another device")) }))
        assertTrue(store.incidents().isEmpty())
        assertEquals(listOf("reconcile:12", "prepareSaves:12"), server.calls)
    }

    @Test fun onlyAnExplicitChoiceClosesAFirstLinkStop() = runBlocking {
        docs.files[folderSave] = "months in the folder".toByteArray()
        val store = SaveProtectionStore(Files.createTempDirectory("first-link-chosen"))
        val copies = firstLinkCopies(store) { listOf(version("another device")) }
        val incident = launchStops(copies)!!
        // Local history changing is not a choice: the library holding the slot, or marks, leave the stop open.
        server.held = listOf("sav")
        marks["anything"] = "x"
        assertEquals(incident.id, launchStops(copies)?.id)
        // A save played from Y › Saves, or a choice in the two-saves card, is.
        copies.firstLinkChosen(owner, folderMelon)
        assertTrue(store.incidents().isEmpty())
    }

    @Test fun playingAnywayKeepsTheSessionAsABackupAndTheStopOpenThroughReturnAndRelaunch() = runBlocking {
        docs.files[folderSave] = "months in the folder".toByteArray()
        val store = SaveProtectionStore(Files.createTempDirectory("first-link-anyway"))
        val copies = firstLinkCopies(store) { listOf(version("another device")) }
        val first = launchStops(copies)!!
        // Play anyway: the session is Backup-only from the start, and its return record names this stop and server.
        assertTrue(copies.beginUnprotected(owner, folderMelon))
        val session = copies.firstLinkSession(owner, folderMelon)!!
        assertEquals(FirstLinkSession(first.id, origin), session)
        docs.files[folderSave] = "an evening more".toByteArray()
        val spots = saves.spots(folderMelon, owner, local)
        // The return keeps the session as a Backup. Its marks are bookkeeping, not a choice.
        assertTrue(copies.preserveReturn(owner, folderMelon, spots, preserveAsBackup = true, firstLink = session))
        assertTrue(marks.isNotEmpty())
        val after = store.incident(first.id)!!
        assertTrue(after.firstLink)
        // This Thor in the choice is now the newer progress, kept and verified again before it is offered.
        assertEquals(app.foldcade.romm.rommSaveHash("an evening more".toByteArray()), after.quarantinedHash)
        assertEquals(RepairState.Keeping, after.repair)
        // The Backup is bound to the stop's server, queued until that server keeps it.
        assertTrue(saves.queuedCopies().any { it.origin == origin && it.slot.contentUri == after.quarantineSourceUri })
        // Relaunch: still stopped, nothing placed over the device's save.
        server.calls.clear()
        assertEquals(first.id, launchStops(copies)?.id)
        assertTrue(server.calls.isEmpty())
        assertEquals("an evening more", String(docs.files.getValue(folderSave)))
    }

    @Test fun launchingTheRommCopyMeetsTheOpenStopToo() = runBlocking {
        docs.files[folderSave] = "months in the folder".toByteArray()
        server.toPlace = "another device"
        val store = SaveProtectionStore(Files.createTempDirectory("first-link-romm-grid"))
        val copies = firstLinkCopies(store) { listOf(version("another device")) }
        val incident = launchStops(copies)!!
        // The RomM grid presses the RomM copy itself: the same stop, and nothing placed.
        server.calls.clear()
        assertEquals(incident.id, launchStops(copies, route = GameRoute("tile", owner, owner))?.id)
        assertTrue(server.calls.isEmpty())
        assertEquals("months in the folder", String(docs.files.getValue(folderSave)))
    }

    @Test fun aPlayAnywayBackupGoesOnlyToTheStopsOwnServer() = runBlocking {
        docs.files[folderSave] = "months in the folder".toByteArray()
        val store = SaveProtectionStore(Files.createTempDirectory("first-link-backup-origin"))
        val copies = firstLinkCopies(store) { listOf(version("another device")) }
        val first = launchStops(copies)!!
        assertTrue(copies.beginUnprotected(owner, folderMelon))
        val session = copies.firstLinkSession(owner, folderMelon)
        docs.files[folderSave] = "an evening more".toByteArray()
        // Returned offline on server A.
        server.backupsFail = true
        copies.preserveReturn(owner, folderMelon, saves.spots(folderMelon, owner, local), preserveAsBackup = true, firstLink = session)
        val serverA = origin
        val queued = saves.queuedCopies().filter { it.slot.contentUri == store.incident(first.id)!!.quarantineSourceUri }
        assertEquals(listOf(serverA), queued.map { it.origin })
        // Server B, with a ROM of the same id, is connected before the retry: it never receives that Backup.
        origin = "https://other.romm.test"
        server.backupsFail = false
        copies.keepAll(server.id)
        copies.keep(owner, folderMelon)
        assertTrue(md5Hex("an evening more".toByteArray()) !in server.backups)
        assertEquals(null, store.incident(first.id)!!.quarantineBackupId)
        // Nor does a choice on server B answer A's stop.
        copies.firstLinkChosen(owner, folderMelon)
        assertNotNull(store.incident(first.id))
    }

    @Test fun aGameFoldedFromTwoRommIdsKeepsTheOrdinarySync() = runBlocking {
        docs.files[folderSave] = "months in the folder".toByteArray()
        val store = SaveProtectionStore(Files.createTempDirectory("first-link-two-owners"))
        val second = owner.copy(remoteKey = "13")
        assertNull(launchStops(firstLinkCopies(store) { listOf(version("another device")) }, route = GameRoute("tile", linkedPlay, owner, servers = listOf(owner, second))))
        assertTrue(store.incidents().isEmpty())
    }

    @Test fun anOpenStopGatesEveryLaunchOfTheGameWhateverEmulatorOrCopy() = runBlocking {
        docs.files[folderSave] = "months in the folder".toByteArray()
        val store = SaveProtectionStore(Files.createTempDirectory("first-link-every-launch"))
        val copies = firstLinkCopies(store) { listOf(version("another device")) }
        val incident = launchStops(copies)!!
        val another = object : Player by folderMelon, app.foldcade.api.plugin.SaveFolderHolder by folderMelon {
            override val id = "melonds.other"
        }
        server.calls.clear()
        // Another emulator, and a route that names the game through its RomM copy alone, both meet it.
        assertEquals(incident.id, launchStops(copies, player = another)?.id)
        assertEquals(incident.id, launchStops(copies, player = another, route = GameRoute("tile", owner, owner, servers = listOf(owner)))?.id)
        assertTrue(server.calls.isEmpty())
    }

    @Test fun eachServerKeepsItsOwnStop() = runBlocking {
        docs.files[folderSave] = "months in the folder".toByteArray()
        val store = SaveProtectionStore(Files.createTempDirectory("first-link-two-servers"))
        val onA = launchStops(firstLinkCopies(store) { listOf(version("another device")) })!!
        val serverA = origin
        origin = "https://other.romm.test"
        val onB = launchStops(firstLinkCopies(store) { listOf(version("a third save")) })!!
        // B's stop never overwrites A's: both stay, each for its own server.
        assertNotEquals(onA.id, onB.id)
        assertEquals(setOf(serverA, origin), store.incidents().mapNotNull { it.subject?.origin }.toSet())
    }

    @Test fun aSessionOnAnotherServerNeverLatchesFollowsOrStagesForTheStop() = runBlocking {
        docs.files[folderSave] = "months in the folder".toByteArray()
        val store = SaveProtectionStore(Files.createTempDirectory("first-link-other-session"))
        val copies = firstLinkCopies(store) { listOf(version("another device")) }
        val onA = launchStops(copies)!!
        origin = "https://other.romm.test"
        // Playing on server B: A's stop is not this session's.
        assertFalse(copies.beginUnprotected(owner, folderMelon))
        assertNull(copies.firstLinkSession(owner, folderMelon))
        docs.files[folderSave] = "played on B".toByteArray()
        copies.preserveReturn(owner, folderMelon, saves.spots(folderMelon, owner, local), preserveAsBackup = true, firstLink = null)
        val after = store.incident(onA.id)!!
        assertEquals(onA.quarantinedHash, after.quarantinedHash)
        assertEquals(onA.staged, after.staged)
    }

    @Test fun theStopRecordsTheBuildThatLaunched() = runBlocking {
        docs.files[folderSave] = "months in the folder".toByteArray()
        val store = SaveProtectionStore(Files.createTempDirectory("first-link-package"))
        val copies = firstLinkCopies(store) { listOf(version("another device")) }
        val launch = LaunchSaves(saves, plugins, firstLink = { route, game, player, target, spots, outside, _ ->
            copies.holdFirstLink(route, game, player, target, spots, outside, packageName = "aenu.aps3e.premium", installFirstMillis = 42)
        }) { awaiting += it }
        val incident = (runCatching { launch.prepare(GameRoute("tile", linkedPlay, owner), folderMelon, local) }.exceptionOrNull() as SaveProtectionStop).incident
        assertEquals("aenu.aps3e.premium", incident.subject?.packageName)
        assertEquals(42L, incident.subject?.installFirstMillis)
    }

    @Test fun onlyAPlayedChosenSaveClosesTheStopWhenItsHeadIsPlaced() = runBlocking {
        docs.files[folderSave] = "months in the folder".toByteArray()
        val store = SaveProtectionStore(Files.createTempDirectory("first-link-head"))
        val copies = firstLinkCopies(store) { listOf(version("another device")) }
        val incident = launchStops(copies)!!
        // An ordinary head placement, or a copy into a slot, is not the choice.
        copies.headPlaced(owner, folderMelon)
        assertNotNull(store.incident(incident.id))
        // Y › Saves played the save the player picked.
        copies.headPlaced(owner, folderMelon, chosen = true)
        assertNull(store.incident(incident.id))
    }

    @Test fun aStopRaisedForAnotherServerDecidesAfresh() = runBlocking {
        docs.files[folderSave] = "months in the folder".toByteArray()
        val store = SaveProtectionStore(Files.createTempDirectory("first-link-origin"))
        val copies = firstLinkCopies(store) { listOf(version("another device")) }
        launchStops(copies)!!
        origin = "https://other.romm.test"
        val again = launchStops(firstLinkCopies(store) { listOf(version("months in the folder")) })
        assertNull(again)
    }

    @Test fun onlyAFolderCopyMeetingRommWithAnEmulatorRepairCanFinishIsAFirstLink() = runBlocking {
        docs.files[folderSave] = "months in the folder".toByteArray()
        val store = SaveProtectionStore(Files.createTempDirectory("first-link-scope"))
        val copies = firstLinkCopies(store) { listOf(version("another device")) }
        // A RomM game played on its own keeps today's policy: RomM's sync keeps both and asks after.
        assertNull(launchStops(copies, route = GameRoute("tile", owner, owner)))
        // Hosted cards and players without a save folder cannot finish a chosen placement.
        assertNull(launchStops(copies, player = Melon))
        val hosted = object : Player by Melon, app.foldcade.api.plugin.SaveFolderHolder, app.foldcade.api.plugin.HostedSaveFolder {
            override fun bindSaveFolder(contentUri: String) = Unit
            override fun hasSaveFolder() = true
            override val hostedFolderTitle = "cards"
            override val hostedFolderSteps = ""
            override fun bindHostedFolder(contentUri: String, inUse: Boolean) = Unit
            override fun hostedFolderInUse() = true
        }
        assertNull(launchStops(copies, player = hosted))
        assertTrue(store.incidents().isEmpty())
    }

    @Test fun firstLinkDiffersOnlyAgainstAVerifiableHeadAndNoKnownVersion() {
        val hash = app.foldcade.romm.rommSaveHash("mine".toByteArray())!!
        assertTrue(firstLinkDiffers(hash, "sav", listOf(version("theirs"))))
        assertFalse(firstLinkDiffers(hash, "sav", listOf(version("theirs"), version("mine", id = "old"))))
        assertFalse(firstLinkDiffers(hash.uppercase(), "sav", listOf(version("mine"))))
        assertFalse(firstLinkDiffers(hash, "sav", emptyList()))
        assertFalse(firstLinkDiffers(hash, "sav", listOf(version("theirs", slot = "other"))))
        assertFalse(firstLinkDiffers(hash, "sav", listOf(app.foldcade.plugins.romm.RommRepairSave("h", "sav", "", 1, 1))))
    }

    @Test fun edenAndPeanutsCanExchangeCommittedProgressWithoutTouchingSiblings() = runBlocking {
        exchangePeanutsProgress(treeUri("com.android.externalstorage.documents", "primary:Peanuts Saves"))
    }

    @Test fun allFilesPeanutsSavesUseTheSameProtectedRoundTrip() = runBlocking {
        exchangePeanutsProgress(folderDocumentUri(SharedStorageProvider.tree("app.foldcade"), "primary:Peanuts Saves"))
    }

    private suspend fun exchangePeanutsProgress(root: String) {
        val id = "0100755017EE0000"
        val name = "Fantasy Life i [$id].nsp"
        docs.names[local.uri] = name
        val game = owner.copy(label = name, platformId = "switch")
        val route = GameRoute("switch", game, game)
        val peanuts = app.foldcade.plugins.recomp.RecompEntry().players
            .filterIsInstance<app.foldcade.plugins.recomp.PeanutsRecompPlayer>().single()
        assertNull(saveLaunchOffer(peanuts, true))
        peanuts.bindSaveFolder(root)
        assertNull(saveLaunchOffer(peanuts, true))
        val eden = app.foldcade.plugins.eden.EdenPlayer()
        val nand = EdenSaveDirectory("eden", "content://eden/tree/root", "nand")
        val profile = app.foldcade.plugins.eden.EdenProfile.User("01" + "00".repeat(15))
        val access = EdenSaveAccess.Ready(nand.uri, nand, nand, profile, configured = false)
        val edenSpot = saves.spots(eden, game, local, eden = access).single()
        val edenFile = "${nand.uri}/${edenSpot.folders.first().path}/systemdata"
        docs.parents(edenFile, nand.uri)
        val sharedFile = "$root/$id/systemdata"
        docs.files[edenFile] = "Eden progress".toByteArray()
        val seed = saves.changedSince(game.backendId, game, eden, listOf(edenSpot))
        saves.noteHandedOver(game.backendId, game, eden, listOf(edenSpot), seed)
        server.archiveToPlace = saves.readSpot(edenSpot)!!.first
        server.placementSlot = "savedata"
        docs.folders += "$root/0100152000022000"
        docs.folders += "$root/$id.old"
        assertTrue(runCatching { prepareFiles(route, peanuts) }.exceptionOrNull() is UnresolvedSaveNotPlaced)
        docs.folders -= "$root/$id.old"
        val other = route.copy(saves = game.copy(label = "Other [0100152000022000].nsp"))
        assertTrue(runCatching { prepareFiles(other, peanuts) }.exceptionOrNull() is UnresolvedSaveNotPlaced)
        docs.folders -= "$root/0100152000022000"
        docs.folders += "$root/$id"
        val pendingLaunch = prepareFiles(route, peanuts)
        assertTrue(pendingLaunch.unprotectedSession)
        assertTrue(pendingLaunch.spots.isEmpty())
        assertTrue(server.calls.isEmpty())
        assertFalse(sharedFile in docs.files)
        assertTrue(awaiting.isEmpty())
        docs.files["$root/$id.lock"] = byteArrayOf()
        docs.folders += "$root/${id}_device"
        docs.files[sharedFile] = "unconfirmed device save".toByteArray()
        assertTrue(prepareFiles(route, peanuts).spots.isEmpty())
        assertEquals("unconfirmed device save", docs.files.remove(sharedFile)!!.decodeToString())
        assertTrue(server.calls.isEmpty())
        assertTrue(server.observed.isEmpty())
        docs.folders += "$root/$id.work"
        val first = prepareFiles(route, peanuts)
        assertEquals("Eden progress", docs.files.getValue(sharedFile).decodeToString())
        assertEquals(listOf(peanuts.id), awaiting)
        assertTrue(server.observed.isEmpty())
        val siblings = listOf("$id.work", "${id}_user_2", "${id}_device", "0100ABCDEF000000")
        for (dir in siblings) {
            docs.folders += "$root/$dir"
            docs.files["$root/$dir/systemdata"] = "private".toByteArray()
        }
        val pending = LibraryReturn(game.backendId, game, peanuts, first.spots, local.uri)
        val spots = returnSpots(saves, pending)
        docs.folders -= "$root/$id.work"
        docs.folders -= "$root/${id}_device"
        assertTrue(runCatching { returnSpots(saves, pending) }.exceptionOrNull() is SaveNotPlaced)
        assertTrue(runCatching { saves.changedSince(game.backendId, game, peanuts, spots) }.exceptionOrNull() is SaveNotPlaced)
        docs.folders += "$root/$id.work"
        docs.folders += "$root/${id}_device"
        assertEquals(spots, saves.probeSpots(peanuts, game, local, root))
        assertTrue(saves.changedSince(game.backendId, game, peanuts, spots).slots.isEmpty())
        docs.files[sharedFile] = "Peanuts progress".toByteArray()
        val observed = saves.changedSince(game.backendId, game, peanuts, spots, strict = true)
        val zip = Files.readAllBytes(java.nio.file.Paths.get(java.net.URI(observed.slots.single().contentUri!!)))
        assertArrayEquals(saveZip(mapOf("$id/systemdata" to "Peanuts progress".toByteArray())), zip)
        saves.noteHandedOver(game.backendId, game, peanuts, spots, observed)
        server.archiveToPlace = zip
        assertTrue(saves.place(game.backendId, game, eden, listOf(edenSpot), listOf(PlacedSave("savedata", "lib://server", md5Hex(zip)))))
        assertEquals("Peanuts progress", docs.files.getValue(edenFile).decodeToString())
        // A different game's ZIP, a lost grant or an unfinished Peanuts swap may never replace the account.
        server.archiveToPlace = saveZip(mapOf("0100ABCDEF000000/systemdata" to byteArrayOf(9)))
        assertTrue(runCatching { prepareFiles(route, peanuts) }.exceptionOrNull() is SaveNotPlaced)
        docs.folders += "$root/$id.pend1"
        assertTrue(runCatching { saves.changedSince(game.backendId, game, peanuts, spots) }.exceptionOrNull() is SaveNotPlaced)
        assertTrue(runCatching { returnSpots(saves, pending) }.exceptionOrNull() is SaveNotPlaced)
        assertTrue(runCatching { prepareFiles(route, peanuts) }.exceptionOrNull() is UnresolvedSaveNotPlaced)
        docs.folders -= "$root/$id.pend1"
        docs.unreadable = true
        assertTrue(runCatching { prepareFiles(route, peanuts) }.exceptionOrNull() is UnresolvedSaveNotPlaced)
        assertTrue(runCatching { returnSpots(saves, pending) }.exceptionOrNull() is SaveNotPlaced)
        assertEquals("Peanuts progress", docs.files.getValue(sharedFile).decodeToString())
        for (dir in siblings) assertEquals("private", docs.files.getValue("$root/$dir/systemdata").decodeToString())
    }

    /** Two working folders and one RomM slot, with real Eden account resolution and Peanuts title lookup. */
    private inner class SwitchGame(val titleId: String = "0100000000010000") {
        val game = Game(ROMM_LIBRARY_ID, "45", "nintendo-switch", Availability.Cached, "Game [$titleId]")
        val route = GameRoute("switch", game, game)
        val romm = RecordingLibrary("switch-test", instanceId = ROMM_LIBRARY_ID)
        val storeDir = Files.createTempDirectory("switch-first-link")
        val store = SaveProtectionStore(storeDir)
        val peanuts = RecompEntry().players.filterIsInstance<PeanutsRecompPlayer>().single()
        val eden = EdenPlayer()
        val root = treeUri("com.android.externalstorage.documents", "primary:Peanuts Saves")
        val edenRoot = "content://${eden.packageNames.first()}.user/tree/root"
        val profile = "$edenRoot/nand/system/save/8000000000000010/su/avators/profiles.dat"
        val uuid = "01" + "00".repeat(15)
        val peanutFile = "$root/$titleId/progress"
        val edenFile = "$edenRoot/nand/user/save/account/$uuid/$titleId/0/progress"

        init {
            plugins.register(object : PluginEntry {
                override val apiVersion = PLUGIN_API_VERSION
                override val apiMinor = PLUGIN_API_MINOR
                override val libraries: List<LibraryBackend> = listOf(romm)
                override val players: List<Player> = listOf(eden, peanuts)
            })
            docs.names[local.uri] = "${game.label}.nsp"
            peanuts.bindSaveFolder(root)
            docs.folders += "$root/$titleId.work"
            eden.bindSaveFolder(edenRoot)
            docs.files["$edenRoot/config/config.ini"] = "[System]".toByteArray()
            docs.files[profile] = ByteArray(0x650).apply { this[0x10] = 1 }
            for (path in listOf(profile, edenFile, "$edenRoot/config/config.ini", peanutFile)) {
                docs.parents(path, if (path == peanutFile) root else edenRoot)
            }
            romm.held = listOf(EdenPlayer.SLOT)
            romm.placementSlot = EdenPlayer.SLOT
            romm.archiveToPlace = archive("current")
        }

        fun archive(text: String) = saveZip(mapOf("$titleId/progress" to text.toByteArray()))
        fun version(text: String = "current", id: String = "1", slot: String? = EdenPlayer.SLOT) =
            RommRepairSave(id, slot, rommSaveHash(archive(text))!!, 1, 1)
        fun copies() = firstLinkCopies(store) { listOf(version()) }

        suspend fun stop(player: Player, copies: SaveIncidentCopies = copies()): SaveIncident {
            val failure = runCatching { firstLinkLaunch(copies).prepare(route, player, local) }.exceptionOrNull()
            assertTrue("Expected a save choice, got $failure", failure is SaveProtectionStop)
            return (failure as SaveProtectionStop).incident
        }
    }

    @Test fun outsideProgressFromAnotherSharedWriterBecomesABackup() = runBlocking {
        with(SwitchGame()) {
            docs.files[peanutFile] = "outside".toByteArray()
            val spots = saves.spots(peanuts, game, local)
            val outside = saves.changedSince(game.backendId, game, peanuts, spots)
            val notices = mutableListOf<String>()
            val copies = SaveIncidentCopies(saves, plugins, store, outsideBackup = { _, player -> notices += player.id })
            romm.writer = peanuts.id
            assertFalse(copies.preserveBeforeLaunch(game, peanuts, spots, outside))
            romm.writer = eden.id
            romm.backupsFail = true
            assertTrue(copies.preserveBeforeLaunch(game, peanuts, spots, outside))
            assertTrue(notices.isEmpty())
            romm.backupsFail = false
            val restarted = SaveIncidentCopies(saves, plugins, store, outsideBackup = { _, player -> notices += player.id })
            restarted.keep(game, peanuts)
            restarted.keep(game, peanuts)
            assertEquals(listOf(outside.slots.single().contentHash), romm.backups)
            assertEquals(listOf(peanuts.id), notices)
            assertTrue(romm.observed.isEmpty())
            assertTrue(saves.changedSince(game.backendId, game, peanuts, spots).slots.isEmpty())
        }
    }

    @Test fun sonicNewFileUsesItsProgramEvenBeforeEdenRuns() {
        with(SwitchGame("01005EA01C0FC000")) {
            docs.files["$root/$titleId/gene_NX"] = byteArrayOf(1)
            assertEquals(setOf("01005EA01C0FC001"), saveZipRoots(saves.readSpot(saves.spots(peanuts, game, local).single())!!.first))
        }
    }

    @Test fun edenKeepsBothProgramsAndBacksUpTheWholeTreeBeforeReplacement() {
        with(SwitchGame()) {
            val other = titleId.dropLast(1) + "1"
            val sibling = edenFile.replace(titleId, other)
            docs.parents(sibling, edenRoot)
            val spots = saves.spots(eden, game, local)
            fun place(zip: ByteArray) {
                romm.archiveToPlace = zip
                assertTrue(saves.place(game.backendId, game, eden, spots, listOf(PlacedSave("savedata", "lib://switch-test", md5Hex(zip)))))
            }
            place(archive("guess"))
            docs.files[sibling] = "live".toByteArray()
            val live = saves.readSpot(spots.single())!!.first
            assertArrayEquals(saveZip(mapOf("$titleId/progress" to "guess".toByteArray(), "$other/progress" to "live".toByteArray())), live)
            assertFalse(saves.canPlaceSave(saves.spots(peanuts, game, local), EdenPlayer.SLOT, live))
            saves.noteHandedOver(game.backendId, game, eden, spots, saves.changedSince(game.backendId, game, eden, spots))
            place(saveZip(mapOf("$other/progress" to "next".toByteArray())))
            assertEquals("next", docs.files.getValue(sibling).decodeToString())
            assertEquals("guess", docs.files.getValue(edenFile).decodeToString())
            assertTrue(Files.list(backups.resolve(eden.id)).use { files -> files.anyMatch {
                Files.readAllBytes(it).contentEquals(live)
            } })
            // The kept program folder isn't on RomM, so it still reads as progress to upload.
            val pending = saves.changedSince(game.backendId, game, eden, spots).slots.single()
            val zip = Files.readAllBytes(java.nio.file.Paths.get(java.net.URI(pending.contentUri!!)))
            assertEquals(setOf("$titleId/progress", "$other/progress"), saveEntries(zip, setOf(titleId, other))!!.filterValues { it != null }.keys)
        }
    }

    @Test fun partialEdenPlacementNeverKeepsATornFragmentAndRecoversItsBaseline() {
        with(SwitchGame()) {
            val other = titleId.dropLast(1) + "1"
            val sibling = edenFile.replace(titleId, other)
            docs.parents(sibling, edenRoot)
            val spots = saves.spots(eden, game, local)
            fun place(zip: ByteArray): Boolean {
                romm.archiveToPlace = zip
                return saves.place(game.backendId, game, eden, spots, listOf(PlacedSave("savedata", "lib://switch-test", md5Hex(zip))))
            }
            assertTrue(place(archive("guess")))
            docs.files[sibling] = "live".toByteArray()
            val live = saves.readSpot(spots.single())!!.first
            saves.noteHandedOver(game.backendId, game, eden, spots, saves.changedSince(game.backendId, game, eden, spots))
            val key = marks.entries.single { it.value == md5Hex(live) && ':' !in it.key }.key
            val partial = saveZip(mapOf("$other/progress" to "next".toByteArray()))

            // A torn tree is known, but a torn program folder is never kept beside a partial placement.
            marks["torn:$key"] = md5Hex(live)
            marks["torn-parts:$key"] = "${md5Hex(live)}\n$titleId"
            assertFalse(place(partial))
            assertEquals("live", docs.files.getValue(sibling).decodeToString())
            // An older build's torn mark doesn't say which programs it touched.
            marks.remove("torn-parts:$key")
            assertFalse(place(partial))
            // A parts record written for another torn mark doesn't count.
            marks["torn-parts:$key"] = "stale\n$other"
            assertFalse(place(partial))
            // When only the incoming program was torn, the untouched one stays and the retry goes through.
            marks["torn-parts:$key"] = "${md5Hex(live)}\n$other"
            assertTrue(place(partial))
            assertEquals("next", docs.files.getValue(sibling).decodeToString())
            assertEquals("guess", docs.files.getValue(edenFile).decodeToString())
            assertFalse(marks.keys.any { it.startsWith("torn") })

            // The process dies after writing, before settling: recovery keeps the kept folder unsynced.
            val combined = saves.readSpot(spots.single())!!.first
            marks[key] = md5Hex(live)
            marks["placing:$key"] = md5Hex(combined)
            marks["placing-baseline:$key"] = md5Hex(partial)
            assertTrue(saves.changedSince(game.backendId, game, eden, spots).slots.isEmpty())
            assertEquals(md5Hex(partial), marks[key])
            assertEquals(1, saves.changedSince(game.backendId, game, eden, spots).slots.size)
        }
    }

    @Test fun unseededPeanutsReturnNeverConsultsEdenOrFreezesAGuess() {
        with(SwitchGame()) {
            val spots = saves.spots(peanuts, game, local)
            docs.files[peanutFile] = "MainFile".toByteArray()
            var queries = 0
            val restarted = PlayerSaves(docs, Marks(marks), backups, handover, edenRoot = { queries++; edenRoot })
            val observed = restarted.changedSince(game.backendId, game, peanuts, spots)
            restarted.noteHandedOver(game.backendId, game, peanuts, spots, observed)
            assertEquals(0, queries)
            assertFalse(marks.keys.any { it.startsWith("programs:") })
        }
    }

    @Test fun edenReadRevealsAnUncataloguedSiblingBeforeFirstPeanutsCapture() {
        with(SwitchGame()) {
            val secondary = titleId.dropLast(1) + "1"
            val path = edenFile.replace(titleId, secondary)
            docs.parents(path, edenRoot)
            docs.files[path] = "old".toByteArray()
            docs.files[peanutFile] = "new".toByteArray()
            val withEden = PlayerSaves(docs, Marks(marks), backups, handover, edenRoot = { edenRoot })
            val edenSpot = saves.spots(eden, game, local).single()
            val peanutSpot = saves.spots(peanuts, game, local).single()
            assertEquals(setOf(secondary), saveZipRoots(withEden.readSpot(edenSpot)!!.first))
            assertArrayEquals(saveZip(mapOf("$secondary/progress" to "new".toByteArray())), withEden.readSpot(peanutSpot)!!.first)
        }
    }

    @Test fun firstPeanutsCaptureUsesUniqueEdenOwnerAndKeepsItAcrossLaunches() {
        with(SwitchGame("01005EA01C0FC000")) {
            val secondary = titleId.dropLast(1) + "1"
            val path = edenFile.replace(titleId, secondary)
            docs.parents(path, edenRoot)
            docs.files[path] = "old".toByteArray()
            docs.files[peanutFile] = "new".toByteArray()
            val spots = saves.spots(peanuts, game, local)
            val withEden = PlayerSaves(docs, Marks(marks), backups, handover, edenRoot = {
                assertFalse(Thread.holdsLock(SaveFileLock))
                assertFalse(docs.peanutsLocked)
                edenRoot
            })
            val expected = saveZip(mapOf("$secondary/progress" to "new".toByteArray()))
            val observed = withEden.changedSince(game.backendId, game, peanuts, spots)
            assertEquals(md5Hex(expected), observed.slots.single().contentHash)
            withEden.noteHandedOver(game.backendId, game, peanuts, spots, observed)
            val offline = PlayerSaves(docs, Marks(marks), backups, handover)
            assertArrayEquals(expected, offline.readSpot(spots.single())!!.first)
            assertTrue(offline.changedSince(game.backendId, game, peanuts, spots).slots.isEmpty())
        }
    }

    @Test fun edenOwnerMatchesANestedPathOnFirstCapture() {
        with(SwitchGame("01005EA01C0FC000")) {
            val spots = saves.spots(peanuts, game, local)
            val secondary = titleId.dropLast(1) + "1"
            val nested = "$root/$titleId/system/systemdata"
            docs.parents(nested, root)
            docs.files[nested] = "Peanuts".toByteArray()
            val edenNested = edenFile.replace(titleId, secondary).replace("progress", "system/systemdata")
            docs.parents(edenNested, edenRoot)
            docs.files[edenNested] = "Eden".toByteArray()
            val withEden = PlayerSaves(docs, Marks(marks), backups, handover, edenRoot = { edenRoot })
            val zip = withEden.readSpot(spots.single())!!.first
            assertEquals(setOf("$secondary/system/systemdata"), saveEntries(zip, setOf(titleId, secondary))!!.filterValues { it != null }.keys)
        }
    }

    @Test fun verifiedPeanutsFallbackYieldsToLaterEdenEvidenceEvenAfterPlacement() = runBlocking {
        with(SwitchGame("01005EA01C0FC000")) {
            val spots = saves.spots(peanuts, game, local)
            val spot = spots.single()
            docs.files[peanutFile] = "new".toByteArray()
            val observed = saves.changedSince(game.backendId, game, peanuts, spots)
            val fallback = archive("new")
            assertEquals(md5Hex(fallback), observed.slots.single().contentHash)
            saves.noteHandedOver(game.backendId, game, peanuts, spots, observed)
            saves.seedSwitchLayout(peanuts, spot) { fallback }
            val withEden = PlayerSaves(docs, Marks(marks), backups, handover, edenRoot = {
                assertFalse(Thread.holdsLock(SaveFileLock))
                assertFalse(docs.peanutsLocked)
                edenRoot
            })
            docs.files["head"] = fallback
            val head = PlacedSave(spot.slot, "head", md5Hex(fallback))
            assertTrue(withEden.place(game.backendId, game, peanuts, spots, listOf(head)))
            val secondary = titleId.dropLast(1) + "1"
            val path = edenFile.replace(titleId, secondary)
            docs.parents(path, edenRoot)
            docs.files[path] = "old".toByteArray()
            val corrected = saveZip(mapOf("$secondary/progress" to "new".toByteArray()))
            assertArrayEquals(corrected, withEden.readSpot(spot)!!.first)
            assertEquals(md5Hex(corrected), withEden.changedSince(game.backendId, game, peanuts, spots).slots.single().contentHash)
        }
    }

    @Test fun finishedPeanutsWriteWhoseSplitChangedUploadsInsteadOfFencing() {
        with(SwitchGame("01005EA01C0FC000")) {
            val spots = saves.spots(peanuts, game, local)
            val key = PlayerSaves.key(game.backendId, game, peanuts, spots.single())
            val shared = "$root/$titleId/gene_NX"
            docs.parents(shared, root)
            docs.files[shared] = "Peanuts".toByteArray()
            // An older zip named gene_NX under the application. The write finished; the process died before settling.
            val oldLayout = md5Hex(saveZip(mapOf("$titleId/gene_NX" to "Peanuts".toByteArray())))
            marks["placing:$key"] = oldLayout
            marks["placing-image:$key"] = saves.settleFingerprint(spots)!!.removeSuffix("|")
            val sonic = titleId.dropLast(1) + "1"
            val observed = saves.changedSince(game.backendId, game, peanuts, spots).slots.single()
            val zip = Files.readAllBytes(java.nio.file.Paths.get(java.net.URI(observed.contentUri!!)))
            assertEquals(setOf("$sonic/gene_NX"), saveEntries(zip, setOf(titleId, sonic))!!.filterValues { it != null }.keys)
            assertFalse(marks.keys.any { it.startsWith("torn") || it.startsWith("placing") })
            // Recovery wins even when the corrected split equals the save handed over before.
            marks[key] = md5Hex(zip)
            marks["placing:$key"] = oldLayout
            marks["placing-image:$key"] = saves.settleFingerprint(spots)!!.removeSuffix("|")
            assertEquals(1, saves.changedSince(game.backendId, game, peanuts, spots).slots.size)
            assertEquals(oldLayout, marks[key])
            assertFalse(marks.keys.any { it.startsWith("placing") })
            // An unfinished write is still fenced.
            marks["placing:$key"] = "incomplete"
            marks["placing-image:$key"] = "something else"
            docs.files[shared] = "partial".toByteArray()
            assertTrue(saves.changedSince(game.backendId, game, peanuts, spots).slots.isEmpty())
            assertTrue(marks.keys.any { it.startsWith("torn:") })
        }
    }

    @Test fun newlyAvailableEdenOwnerDoesNotTurnATornPeanutsSaveIntoProgress() {
        with(SwitchGame("01005EA01C0FC000")) {
            val spots = saves.spots(peanuts, game, local)
            val key = PlayerSaves.key(game.backendId, game, peanuts, spots.single())
            marks["placing:$key"] = "incomplete"
            docs.files[peanutFile] = "partial".toByteArray()
            assertTrue(saves.changedSince(game.backendId, game, peanuts, spots).slots.isEmpty())
            val path = edenFile.replace(titleId, titleId.dropLast(1) + "1")
            docs.parents(path, edenRoot)
            docs.files[path] = "old".toByteArray()
            val withEden = PlayerSaves(docs, Marks(marks), backups, handover, edenRoot = { edenRoot })
            assertTrue(withEden.changedSince(game.backendId, game, peanuts, spots).slots.isEmpty())
            docs.files[peanutFile] = "real progress".toByteArray()
            assertEquals(1, withEden.changedSince(game.backendId, game, peanuts, spots).slots.size)
        }
    }

    @Test fun sonicHintCorrectsVerifiedOldLayoutOnReturn() = runBlocking {
        with(SwitchGame("01005EA01C0FC000")) {
            val spots = saves.spots(peanuts, game, local)
            val old = saveZip(mapOf("$titleId/gene_NX" to "MainFile".toByteArray()))
            docs.files["$root/$titleId/gene_NX"] = "MainFile".toByteArray()
            saves.seedSwitchLayout(peanuts, spots.single()) { old }
            val regression = SaveRegression(saves, store, { _, _, _ -> null })
            val returned = regression.capture(game.backendId, game, peanuts, spots).second!!
            assertArrayEquals(saveZip(mapOf("01005EA01C0FC001/gene_NX" to "MainFile".toByteArray())), returned.bytes)
        }
    }

    @Test fun peanutsCanPlaceAnOldSonicSaveBeforeCorrectingItsOwnerOnCapture() = runBlocking {
        with(SwitchGame("01005EA01C0FC000")) {
            romm.archiveToPlace = saveZip(mapOf("$titleId/gene_NX" to "MainFile".toByteArray()))
            val spot = prepareFiles(route, peanuts).spots.single()
            assertArrayEquals(saveZip(mapOf("01005EA01C0FC001/gene_NX" to "MainFile".toByteArray())), saves.readSpot(spot)!!.first)
        }
    }

    @Test fun singleProgramNewFilesNeverStartEden() = runBlocking {
        with(SwitchGame()) {
            val spots = prepareFiles(route, peanuts).spots
            docs.files["$root/$titleId/new"] = byteArrayOf(1)
            val restarted = PlayerSaves(docs, Marks(marks), backups, handover, edenRoot = { throw AssertionError("Eden started") })
            assertArrayEquals(saveZip(sortedMapOf("$titleId/new" to byteArrayOf(1), "$titleId/progress" to "current".toByteArray())),
                restarted.readSpot(spots.single())!!.first)
        }
    }

    @Test fun optionalEdenLookupCannotBreakPeanutsOrRunDuringSettling() = runBlocking {
        with(SwitchGame("01005EA01C0FC000")) {
            val spots = prepareFiles(route, peanuts).spots
            docs.files["$root/$titleId/new"] = byteArrayOf(1)
            var queries = 0
            val restarted = PlayerSaves(docs, Marks(marks), backups, handover, edenRoot = { queries++; error("offline") })
            assertTrue(restarted.settleFingerprint(spots) != null)
            assertEquals(0, queries)
            assertEquals(1, restarted.changedSince(game.backendId, game, peanuts, spots).slots.size)
            assertEquals(1, queries)
            val cancelled = PlayerSaves(docs, Marks(marks), backups, handover, edenRoot = { throw kotlinx.coroutines.CancellationException() })
            assertTrue(runCatching { cancelled.changedSince(game.backendId, game, peanuts, spots) }.exceptionOrNull() is kotlinx.coroutines.CancellationException)
        }
    }

    @Test fun sameNamedPeanutsZipsCannotShareOwners() = runBlocking {
        with(SwitchGame("01005EA01C0FC000")) {
            romm.archiveToPlace = saveZip(mapOf("01005EA01C0FC001/progress" to byteArrayOf(1)))
            val spot = prepareFiles(route, peanuts).spots.single()
            val other = "0100000000010000"
            val second = spot.copy(folders = listOf(spot.folders.single().copy(name = other, path = other)))
            docs.files["$root/$other/progress"] = byteArrayOf(2)
            docs.parents("$root/$other/progress", root)
            assertEquals(setOf(other), saveZipRoots(saves.readSpot(second)!!.first))
        }
    }

    @Test fun programAccountDoesNotAcceptSiblingSaves() {
        with(SwitchGame("01005EA01C0FC001")) {
            val spot = saves.spots(peanuts, game, local).single()
            assertFalse(saves.canPlaceSave(listOf(spot), spot.slot, saveZip(mapOf("01005EA01C0FC000/file" to byteArrayOf(1)))))
            assertEquals(listOf(titleId), app.foldcade.plugins.eden.switchProgramIds(titleId))
        }
    }

    @Test fun preUpgradeReturnStillUsesTheSameEdenFolder() {
        with(SwitchGame()) {
            val access = saves.edenSaveAccess(eden, game) as EdenSaveAccess.Ready
            val spot = saves.spots(eden, game, local).single()
            val old = spot.copy(folders = spot.folders.take(1))
            val pending = LibraryReturn(game.backendId, game, eden, listOf(old), local.uri, edenSession = access.session())
            assertFalse(planEdenReturn(saves, pending, eden).backupOnly)
        }
    }

    @Test fun peanutsPlacementRecordsOwnersBeforeFirstWrite() = runBlocking {
        with(SwitchGame("01005EA01C0FC000")) {
            romm.archiveToPlace = saveZip(mapOf("01005EA01C0FC001/progress" to byteArrayOf(1)))
            docs.beforeWrite = {
                assertTrue(marks.keys.any { it.startsWith("placing:") })
                assertTrue(marks.any { it.key.startsWith("programs:") && "01005EA01C0FC001/progress" in it.value })
            }
            prepareFiles(route, peanuts)
            Unit
        }
    }

    @Test fun sonicProgressRoundTripsAcrossProgramsAndSurvivesAPeanutsRestart() = runBlocking {
        with(SwitchGame("01005EA01C0FC000")) {
            val sonic = titleId.dropLast(1) + "1"
            val sonicFile = edenFile.replace(titleId, sonic).replace("progress", "gene_NX")
            docs.parents(sonicFile, edenRoot)
            docs.files[edenFile] = "Shadow".toByteArray()
            docs.files[sonicFile] = "Sonic".toByteArray()
            val spots = saves.spots(eden, game, local)
            val seed = saves.changedSince(game.backendId, game, eden, spots, strict = true)
            saves.noteHandedOver(game.backendId, game, eden, spots, seed)
            romm.archiveToPlace = saves.readSpot(spots.single())!!.first
            assertEquals(setOf(titleId, sonic), saveZipRoots(romm.archiveToPlace!!))
            val launched = prepareFiles(route, peanuts)
            val shared = "$root/$titleId/gene_NX"
            assertEquals("Sonic", docs.files.getValue(shared).decodeToString())
            assertEquals("Shadow", docs.files.getValue(peanutFile).decodeToString())
            val restarted = PlayerSaves(docs, Marks(marks), backups, handover)
            assertTrue(restarted.changedSince(game.backendId, game, peanuts, launched.spots).slots.isEmpty())
            docs.files[shared] = "next level".toByteArray()
            val returned = restarted.changedSince(game.backendId, game, peanuts, launched.spots)
            val zip = Files.readAllBytes(java.nio.file.Paths.get(java.net.URI(returned.slots.single().contentUri!!)))
            assertEquals("next level", saveEntries(zip, setOf(titleId, sonic))!!.getValue("$sonic/gene_NX")!!.decodeToString())
            romm.archiveToPlace = zip
            assertTrue(saves.place(game.backendId, game, eden, spots, listOf(PlacedSave("savedata", "lib://switch-test", md5Hex(zip)))))
            assertEquals("next level", docs.files.getValue(sonicFile).decodeToString())
            assertFalse(edenFile.replace("progress", "gene_NX") in docs.files)
        }
    }

    @Test fun edenPlacementRetiresAnOlderBuildsSonicCopyUnderTheWrongProgram() = runBlocking {
        with(SwitchGame("01005EA01C0FC000")) {
            val sonic = titleId.dropLast(1) + "1"
            val stray = edenFile.replace("progress", "gene_NX")
            val sonicFile = edenFile.replace(titleId, sonic).replace("progress", "gene_NX")
            docs.files[edenFile] = "Shadow".toByteArray()
            docs.files[stray] = "old Peanuts".toByteArray()
            docs.parents(sonicFile, edenRoot)
            val spots = saves.spots(eden, game, local)
            saves.noteHandedOver(game.backendId, game, eden, spots, saves.changedSince(game.backendId, game, eden, spots))
            // Only program C001 arrives, so program C000's folder is otherwise kept as it is.
            val zip = saveZip(mapOf("$sonic/gene_NX" to "Peanuts".toByteArray()))
            romm.archiveToPlace = zip
            assertTrue(saves.place(game.backendId, game, eden, spots, listOf(PlacedSave("savedata", "lib://switch-test", md5Hex(zip)))))
            assertEquals("Peanuts", docs.files.getValue(sonicFile).decodeToString())
            assertFalse(stray in docs.files)
            assertEquals("Shadow", docs.files.getValue(edenFile).decodeToString())
        }
    }

    @Test fun edenCanCreateTheApplicationsOwnAccountDuringPlay() {
        with(SwitchGame("01005EA01C0FC000")) {
            // No save yet: the application program resolves to Eden's legacy directory at launch.
            val account = "$edenRoot/nand/user/save/account/$uuid/$titleId"
            docs.folders.removeAll { it == account || it.startsWith("$account/") }
            val access = saves.edenSaveAccess(eden, game) as EdenSaveAccess.Ready
            val pending = LibraryReturn(game.backendId, game, eden, saves.spots(eden, game, local), local.uri, edenSession = access.session())
            assertFalse(pending.spots.single().folders.first().path.endsWith("/0"))
            docs.parents(edenFile, edenRoot)
            docs.files[edenFile] = "first save".toByteArray()
            val plan = planEdenReturn(saves, pending, eden)
            assertFalse(plan.backupOnly)
            assertTrue(plan.spots.single().folders.first().path.endsWith("/$titleId/0"))
        }
    }

    @Test fun edenCanCreateAnotherProgramsAccountDuringPlay() {
        with(SwitchGame("01005EA01C0FC000")) {
            val access = saves.edenSaveAccess(eden, game) as EdenSaveAccess.Ready
            val pending = LibraryReturn(game.backendId, game, eden, saves.spots(eden, game, local), local.uri, edenSession = access.session())
            val sonic = titleId.dropLast(1) + "1"
            val sonicFile = edenFile.replace(titleId, sonic).replace("progress", "gene_NX")
            docs.parents(sonicFile, edenRoot)
            docs.files[sonicFile] = "first level".toByteArray()
            val plan = planEdenReturn(saves, pending, eden)
            assertFalse(plan.backupOnly)
            assertEquals(setOf(sonic), saveZipRoots(saves.readSpot(plan.spots.single())!!.first))
        }
    }

    @Test fun newlyDiscoveredEdenProgramAgainstANewerPeanutsHeadAsksBeforeEitherChanges() = runBlocking {
        with(SwitchGame("01005EA01C0FC000")) {
            val sonic = titleId.dropLast(1) + "1"
            docs.files[edenFile] = "Shadow".toByteArray()
            val spots = saves.spots(eden, game, local)
            saves.noteHandedOver(game.backendId, game, eden, spots, saves.changedSince(game.backendId, game, eden, spots))
            val sonicFile = edenFile.replace(titleId, sonic).replace("progress", "gene_NX")
            docs.parents(sonicFile, edenRoot)
            docs.files[sonicFile] = "Eden progress".toByteArray()
            val head = saveZip(mapOf("$titleId/gene_NX" to "Peanuts".toByteArray(), "$titleId/progress" to "Shadow".toByteArray()))
            romm.archiveToPlace = head
            romm.heldHash = md5Hex(head)
            val incident = stop(eden, firstLinkCopies(store) { listOf(version().copy(hash = rommSaveHash(head)!!)) })
            assertTrue(incident.firstLink)
            assertEquals(rommSaveHash(saveZip(mapOf("$titleId/progress" to "Shadow".toByteArray(), "$sonic/gene_NX" to "Eden progress".toByteArray()))), incident.quarantinedHash)
            assertEquals("Eden progress", docs.files.getValue(sonicFile).decodeToString())
            assertTrue(romm.calls.isEmpty())
            assertArrayEquals(head, romm.archiveToPlace)
        }
    }

    @Test fun peanutsRejectsConflictingPathsBeforeWritingAndPreservesIdenticalOwners() = runBlocking {
        with(SwitchGame("01005EA01C0FC000")) {
            val sonic = titleId.dropLast(1) + "1"
            fun bundle(other: String) = saveZip(mapOf("$titleId/progress" to "same".toByteArray(), "$sonic/progress" to other.toByteArray()))
            romm.archiveToPlace = bundle("different")
            val failure = runCatching { prepareFiles(route, peanuts) }.exceptionOrNull()
            assertTrue(failure is UnresolvedSaveNotPlaced && failure.incompatible)
            assertFalse(peanutFile in docs.files)
            val conflict = failure as UnresolvedSaveNotPlaced
            val message = serverSaveFailure(conflict)
            assertTrue("two different copies of progress" in message)
            val dialog = app.foldcade.language.saveNotPlacedDialog("Sonic", app.foldcade.language.HostScreen.Bottom,
                playAnyway = true, incompatible = conflict.incompatible, programConflicts = conflict.programConflicts)
            assertEquals(message, dialog.body)
            val spot = saves.spots(peanuts, game, local).single()
            val choice = runCatching { saves.playerForPlacement(peanuts, listOf(spot)).canPlaceSave(spot.slot, bundle("different")) }
            assertEquals(message, serverSaveFailure(choice.exceptionOrNull()!!))
            romm.archiveToPlace = bundle("same")
            val placed = prepareFiles(route, peanuts)
            docs.files[peanutFile] = "changed".toByteArray()
            val zip = saves.readSpot(placed.spots.single())!!.first
            val entries = saveEntries(zip, setOf(titleId, sonic))!!
            assertEquals("changed", entries.getValue("$titleId/progress")!!.decodeToString())
            assertEquals("changed", entries.getValue("$sonic/progress")!!.decodeToString())
        }
    }

    @Test fun peanutsUsesEdenForNewPathsThenFallsBackToTheApplication() = runBlocking {
        with(SwitchGame("01005EA01C0FC000")) {
            val sonic = titleId.dropLast(1) + "1"
            val sonicFile = edenFile.replace(titleId, sonic).replace("progress", "gene_NX")
            docs.parents(sonicFile, edenRoot)
            docs.files[sonicFile] = "Eden".toByteArray()
            docs.files[sonicFile.replace("gene_NX", "extra")] = byteArrayOf(3)
            // Both programs have progress, so Eden cannot assign it uniquely.
            docs.files[edenFile] = "current".toByteArray()
            docs.files[sonicFile.replace("gene_NX", "progress")] = "other".toByteArray()
            val placed = prepareFiles(route, peanuts)
            docs.files["$root/$titleId/gene_NX"] = "new".toByteArray()
            docs.files["$root/$titleId/unknown"] = "unknown".toByteArray()
            docs.files["$root/$titleId/extra"] = byteArrayOf(2)
            val withEden = PlayerSaves(docs, Marks(marks), backups, handover, edenRoot = { edenRoot })
            val zip = withEden.readSpot(placed.spots.single())!!.first
            assertEquals(setOf("$titleId/progress", "$sonic/gene_NX", "$sonic/extra", "$titleId/unknown"), saveEntries(zip, setOf(titleId, sonic))!!.keys)
        }
    }

    @Test fun firstPeanutsLaunchWithAnEdenCacheStillKeepsBothAndAsksBeforePlaying() = runBlocking {
        val switch = SwitchGame()
        with(switch) {
            docs.files[peanutFile] = "Peanuts progress".toByteArray()
            val stop = stop(peanuts)
            assertTrue(stop.firstLink)
            assertEquals(peanuts.id, stop.subject?.playerId)
            assertEquals(rommSaveHash(archive("Peanuts progress")), stop.quarantinedHash)
            assertEquals(origin, saves.queuedCopies().single().origin)
            assertEquals(stop, SaveProtectionStore(storeDir).incident(stop.id))
            assertEquals(stop, stop(eden))
            assertEquals("Peanuts progress", docs.files.getValue(peanutFile).decodeToString())
            assertTrue(romm.calls.isEmpty())
            assertTrue(marks.isEmpty())
        }
    }

    @Test fun firstEdenLaunchWithAPeanutsCacheBindsRepairAndPlayAnywayToTheOriginalAccount() = runBlocking {
        val switch = SwitchGame()
        with(switch) {
            docs.files[edenFile] = "Eden progress".toByteArray()
            val copies = copies()
            val stop = stop(eden, copies)
            val key = SaveProtectionStore(storeDir).incident(stop.id)!!.subject!!.edenContext
            val target = saves.edenRepairTarget(eden, game, local, key)!!
            assertEquals(uuid, target.session.user)
            val pending = LibraryReturn(game.backendId, game, eden, listOf(target.spot), local.uri, unprotectedSession = true,
                preserveAsBackup = true, edenSession = target.session, firstLink = copies.firstLinkSession(game, eden))
            docs.files[edenFile] = "more Eden progress".toByteArray()
            copies.preserveEdenReturn(pending, planEdenReturn(saves, pending, eden))
            val updated = store.incident(stop.id)!!
            assertEquals(rommSaveHash(archive("more Eden progress")), updated.quarantinedHash)
            assertTrue(saves.queuedCopies().all { it.origin == origin })
            docs.files.getValue(profile)[0x10] = 2
            assertNull(saves.edenRepairTarget(eden, game, local, key))
            assertTrue(romm.calls.isEmpty())
        }
    }

    @Test fun playingAnywayWithPeanutsPastAnEdenStopKeepsBothPlayersCopiesSeparate() = runBlocking {
        with(SwitchGame()) {
            docs.files[edenFile] = "Eden progress".toByteArray()
            val copies = copies()
            val original = stop(eden, copies)
            docs.folders -= "$root/$titleId.work"
            assertEquals(original, stop(peanuts, copies))
            docs.folders += "$root/$titleId.work"
            assertEquals(original, stop(peanuts, copies))
            val prepared = firstLinkLaunch(copies).prepare(route, peanuts, local, syncing = false)
            val session = copies.firstLinkSession(game, peanuts)
            assertEquals(FirstLinkSession(original.id, origin), session)
            assertTrue(copies.beginUnprotected(game, peanuts))
            val pending = LibraryReturn(game.backendId, game, peanuts, prepared.spots, local.uri,
                unprotectedSession = true, preserveAsBackup = true, firstLink = session)
            docs.files[peanutFile] = "new Peanuts progress".toByteArray()
            val spots = returnSpots(saves, pending)
            assertTrue(copies.preserveReturn(game, peanuts, spots, pending.preserveAsBackup, pending.firstLink))
            assertEquals(original, store.incident(original.id))
            assertEquals(setOf(peanuts.id, eden.id), saves.queuedCopies().map { it.playerId }.toSet())
            assertTrue(saves.queuedCopies().all { it.origin == origin })
            assertTrue(romm.calls.isEmpty())
        }
    }

    @Test fun aPickerRegrantOfTheSamePeanutsFolderKeepsTheOriginalReturnAndProtection() = runBlocking {
        with(SwitchGame()) {
            val shared = folderDocumentUri(SharedStorageProvider.tree("app.foldcade"), "primary:Peanuts Saves")
            peanuts.bindSaveFolder(shared)
            docs.folders += "$shared/$titleId.work"
            docs.folders += "$shared/$titleId"
            docs.files["$shared/$titleId/progress"] = "original".toByteArray()
            val incident = stop(peanuts)
            assertEquals("primary:Peanuts Saves", incident.bound?.identity)
            assertEquals(incident.bound?.identity, storageIdentity(shared, "app.foldcade"))
            assertEquals(incident.bound?.identity, storageIdentity(root, "app.foldcade"))
            val old = saves.spots(peanuts, game, local).single()
            val pending = LibraryReturn(game.backendId, game, peanuts, listOf(old), local.uri)
            val key = PlayerSaves.key(game.backendId, game, peanuts, old)
            marks["placing:$key"] = "incomplete"
            docs.files.remove("$shared/$titleId/progress")
            docs.folders.remove("$shared/$titleId")
            docs.denied += shared
            docs.files[peanutFile] = "partial".toByteArray()
            peanuts.bindSaveFolder(root)
            val restored = returnSpots(saves, pending)
            assertEquals(root, restored.single().folderUri)
            assertTrue(incident.matchesFirstLinkDestination(peanuts, restored))
            assertEquals(key, PlayerSaves.key(game.backendId, game, peanuts, restored.single()))
            assertTrue(saves.changedSince(game.backendId, game, peanuts, restored).slots.isEmpty())
            assertTrue(marks.containsKey("torn:$key"))
            val other = treeUri(SharedPaths.EXTERNAL_STORAGE_AUTHORITY, "primary:Other/Peanuts Saves")
            peanuts.bindSaveFolder(other)
            docs.folders += "$other/$titleId.work"
            val changed = saves.spots(peanuts, game, local)
            assertFalse(incident.matchesFirstLinkDestination(peanuts, changed))
            assertFalse(key == PlayerSaves.key(game.backendId, game, peanuts, changed.single()))
            assertTrue(runCatching { returnSpots(saves, pending) }.exceptionOrNull() is SaveNotPlaced)
            docs.denied.remove(shared)
            assertEquals(shared, returnSpots(saves, pending).single().folderUri)
        }
    }

    @Test fun aReboundPeanutsFolderCannotAnswerOrUpdateTheOriginalFoldersChoice() = runBlocking {
        with(SwitchGame()) {
            docs.files[peanutFile] = "original".toByteArray()
            val copies = copies()
            val original = stop(peanuts, copies).copy(quarantineBackupId = "verified")
            store.put(original)
            val other = treeUri("com.android.externalstorage.documents", "primary:Other/Peanuts Saves")
            peanuts.bindSaveFolder(other)
            val request = SavePickerRequest(SavePickerTarget("switch", game.backendId, game.remoteKey, peanuts.id), route, game, peanuts)
            val flow = ServerSaveFlow(saves, plugins, { false }, firstLink = copies::holdFirstLink) { _, _ -> }
            assertTrue(runCatching { flow.perform(request, "1") }.exceptionOrNull() is SaveNotPlaced)
            assertTrue(runCatching { flow.perform(request, null) }.exceptionOrNull() is SaveNotPlaced)
            docs.folders += "$other/$titleId.work"
            assertTrue(runCatching { flow.perform(request, "1") }.exceptionOrNull() is SaveProtectionStop)
            docs.folders += "$other/$titleId"
            docs.files["$other/$titleId/progress"] = "different".toByteArray()
            assertTrue(copies.beginUnprotected(game, peanuts))
            val spots = saves.spots(peanuts, game, local)
            assertTrue(copies.preserveReturn(game, peanuts, spots, preserveAsBackup = true, firstLink = copies.firstLinkSession(game, peanuts)))
            assertEquals(original, store.incident(original.id))
            assertEquals(2, saves.queuedCopies().size)
            assertTrue(romm.calls.isEmpty())
        }
    }

    @Test fun anOlderSwitchSaveIsReplacedWithoutReuploadingItEvenAfterMarksAreLost() = runBlocking {
        val switch = SwitchGame()
        with(switch) {
            for ((player, file) in listOf<Pair<Player, String>>(peanuts to peanutFile, eden to edenFile)) {
                docs.files[file] = "older".toByteArray()
                romm.calls.clear()
                val copies = firstLinkCopies(store) { listOf(version(), version("older", "old")) }
                firstLinkLaunch(copies).prepare(route, player, local)
                assertEquals(listOf("prepareLaunch:45"), romm.calls)
                assertEquals("current", docs.files.getValue(file).decodeToString())
                assertTrue(saves.changedSince(game.backendId, game, player, saves.spots(player, game, local)).slots.isEmpty())
            }
            assertTrue(romm.observed.isEmpty())
            assertTrue(store.incidents().isEmpty())
            assertTrue(saves.queuedCopies().isEmpty())
        }
    }

    @Test fun outsideProgressAfterTheOtherSwitchPlayerAdvancedStillNeedsAChoice() = runBlocking {
        val switch = SwitchGame()
        with(switch) {
            val spot = saves.spots(peanuts, game, local).single()
            marks[PlayerSaves.key(game.backendId, game, peanuts, spot)] = md5Hex(archive("previous"))
            docs.files[peanutFile] = "new outside progress".toByteArray()
            assertEquals(rommSaveHash(archive("new outside progress")), stop(peanuts).quarantinedHash)
            assertTrue(romm.calls.isEmpty())
        }
    }

    @Test fun busyPeanutsAccountCannotBeStagedOrSentToRommUntilTheWholeSaveIsAvailable() = runBlocking {
        with(SwitchGame()) {
            val spots = saves.spots(peanuts, game, local)
            docs.files[peanutFile] = "half written".toByteArray()
            docs.peanutsBusy = true
            assertNull(saves.settleFingerprint(spots))
            val read = runCatching { saves.changedSince(game.backendId, game, peanuts, spots) }
            assertTrue(read.exceptionOrNull() is SaveNotPlaced)
            val launch = runCatching { firstLinkLaunch(copies()).prepare(route, peanuts, local) }
            assertTrue(launch.exceptionOrNull() is SaveNotPlaced)
            assertTrue(romm.calls.isEmpty() && romm.observed.isEmpty())
            assertTrue(marks.isEmpty() && store.incidents().isEmpty())
            Files.list(handover).use { assertFalse(it.findAny().isPresent) }

            docs.files[peanutFile] = "complete".toByteArray()
            docs.peanutsBusy = false
            docs.requireLockFor = peanutFile
            val observed = saves.changedSince(game.backendId, game, peanuts, spots, strict = true)
            assertEquals(md5Hex(archive("complete")), observed.slots.single().contentHash)
            assertFalse(docs.peanutsLocked)
        }
    }

    @Test fun placementRefusesAnActivePeanutsGameAndKeepsTheSameMarkAcrossFileNames() {
        with(SwitchGame()) {
            val spot = saves.spots(peanuts, game, local).single()
            val renamed = saves.spotsForFileName(peanuts, game, "Different name.nsp").single()
            assertEquals(spot, renamed)
            val bytes = archive("current")
            docs.files["incoming"] = bytes
            val incoming = listOf(PlacedSave(spot.slot, "incoming", md5Hex(bytes)))
            docs.peanutsBusy = true
            assertFalse(saves.place(game.backendId, game, peanuts, listOf(spot), incoming))
            assertNull(docs.files[peanutFile])
            assertTrue(marks.isEmpty())
            docs.peanutsBusy = false
            docs.folders -= "$root/$titleId.work"
            assertTrue(runCatching { saves.place(game.backendId, game, peanuts, listOf(spot), incoming) }.exceptionOrNull() is SaveNotPlaced)
            assertNull(docs.files[peanutFile])
            assertTrue(marks.isEmpty())
            docs.folders += "$root/$titleId.work"
            docs.requireLockFor = peanutFile
            assertTrue(saves.place(game.backendId, game, peanuts, listOf(spot), incoming))
            assertFalse(docs.peanutsLocked)
            assertEquals("current", docs.files.getValue(peanutFile).decodeToString())
        }
    }

    @Test fun outsideSwitchProgressCanAdvanceItsOwnCachedBaselineOffline() = runBlocking {
        with(SwitchGame()) {
            romm.heldHash = md5Hex(archive("current"))
            romm.archiveToPlace = null
            val spot = saves.spots(peanuts, game, local).single()
            marks[PlayerSaves.key(game.backendId, game, peanuts, spot)] = romm.heldHash
            docs.files[peanutFile] = "new offline progress".toByteArray()
            val copies = firstLinkCopies(store) { throw java.io.IOException("offline") }
            firstLinkLaunch(copies).prepare(route, peanuts, local)
            assertTrue(romm.observed.isNotEmpty())
            assertTrue(store.incidents().isEmpty())
            assertEquals("new offline progress", docs.files.getValue(peanutFile).decodeToString())
        }
    }

    @Test fun failedSwitchHistoryChecksAndPendingUnsyncedCopiesCannotReplaceEitherPlayersProgress() = runBlocking {
        val switch = SwitchGame()
        with(switch) {
            docs.files[peanutFile] = "not verified".toByteArray()
            for (copies in listOf(firstLinkCopies(store) { throw java.io.IOException("offline") },
                firstLinkCopies(store) { emptyList() }, firstLinkCopies(store) { listOf(version().copy(hash = "")) })) {
                val failure = runCatching { firstLinkLaunch(copies).prepare(route, peanuts, local) }.exceptionOrNull()
                assertTrue(failure is SaveNotPlaced)
                assertTrue(romm.calls.isEmpty())
                assertEquals("not verified", docs.files.getValue(peanutFile).decodeToString())
                assertTrue(marks.isEmpty())
            }
        }
    }

    @Test fun theSavesPickerCannotReconcileASwitchConflictAheadOfTheChoice() = runBlocking {
        val switch = SwitchGame()
        with(switch) {
            docs.files[peanutFile] = "not verified".toByteArray()
            val request = SavePickerRequest(SavePickerTarget("switch", game.backendId, game.remoteKey, peanuts.id), route, game, peanuts)
            val flow = ServerSaveFlow(saves, plugins, { false }, firstLink = copies()::holdFirstLink) { _, _ -> }
            for (choice in listOf(null, "1")) {
                val failure = runCatching { flow.perform(request, choice) }.exceptionOrNull()
                assertTrue(failure is SaveProtectionStop)
                assertTrue(romm.calls.isEmpty())
                assertTrue(marks.isEmpty())
            }
            assertEquals(1, saves.queuedCopies().size)
        }
    }

    @Test fun remoteSwitchPicksNeedALocalTargetBeforePromotingOverOutsideProgressOrAnOpenStop() = runBlocking {
        with(SwitchGame()) {
            docs.files[peanutFile] = "unlinked".toByteArray()
            val remote = game.copy(availability = Availability.RemoteOnly)
            val request = SavePickerRequest(SavePickerTarget("switch", game.backendId, game.remoteKey, peanuts.id),
                GameRoute("switch", remote, remote), remote, peanuts)
            val copies = copies()
            val flow = ServerSaveFlow(saves, plugins, { false }, firstLink = copies::holdFirstLink) { _, _ -> }
            docs.folders -= "$root/$titleId.work"
            assertTrue(runCatching { flow.perform(request, null) }.exceptionOrNull() is SaveNeedsDownload)
            docs.folders += "$root/$titleId.work"
            assertTrue(runCatching { flow.perform(request, "1") }.exceptionOrNull() is SaveNeedsDownload)
            assertTrue(romm.calls.isEmpty())
            assertTrue(marks.isEmpty())
            stop(peanuts, copies)
            docs.files.remove(peanutFile)
            assertTrue(runCatching { flow.perform(request, "1") }.exceptionOrNull() is SaveNeedsDownload)
            assertTrue(romm.calls.isEmpty())
            assertTrue(marks.isEmpty())
        }
    }

    @Test fun freshDuoWithARommSaveOffersToOpenDuoBeforeNegotiating() = runBlocking {
        with(SwitchGame()) {
            val duo = EdenPlayer(duo = true)
            val root = folderDocumentUri(treeUri(RELEASE_SAVES, DATA_ID), bridgePlace(duo, duo.packageNames.first()))
            duo.bindSaveFolder(root)
            val before = docs.files.toMap()
            val access = saves.edenSaveAccess(duo, game)
            assertEquals(EdenSaveAccess.Uninitialized, access)
            assertEquals(app.foldcade.plugins.eden.EdenProfile.Missing, access.setupProfile)
            assertEquals(SpotIssue.NoProfile, saves.unresolvedEdenSpot(duo, game).reason)
            val stop = runCatching {
                LaunchSaves(saves, plugins) { error("Acknowledged an unplaced save") }.prepare(route, duo, local)
            }.exceptionOrNull() as UnresolvedSaveNotPlaced
            assertTrue(stop.needsEdenUser)
            val dialog = edenUserDialog(duo.displayName, HostScreen.Top)
            assertEquals("Add a user in Eden Duo", dialog.title)
            assertEquals(Copy.edenSaveNeedsUser("Eden Duo"), stop.detail)
            assertEquals(stop.detail, dialog.body)
            val button = dialog.buttons[dialog.index]
            assertEquals("Open Eden Duo", dialogButtonLabel(button, dialog.subject))
            val actions = mutableListOf<String>()
            answerUnresolvedSaveHold(button, { actions += "cancel" }, { actions += "open" }, { error("Played") })
            assertEquals(listOf("cancel", "open"), actions)
            assertEquals(DialogButton.NotNow, dialog.buttons[dialog.safeIndex])
            assertEquals(before, docs.files)
            assertTrue(marks.isEmpty())
            assertTrue(romm.calls.isEmpty())
        }
    }

    @Test fun otherEdenSettingsAndIdleChecksPrecedeProviderReadsEvenOnRetry() = runBlocking {
        with(SwitchGame()) {
            val duo = EdenPlayer(duo = true)
            val pkg = duo.packageNames.first()
            val root = "content://$pkg.user/tree/root"
            duo.bindSaveFolder(root)
            val title = saves.spots(eden, game, local).single()
            val events = mutableListOf<String>()
            var started = false
            var status = mapOf("ok" to true, "root" to "granted", "installed" to true, "game" to false,
                "activity" to false, "open" to false, "journal" to false, "titleBusy" to false)
            val transport = DeviceTransport { authority, method, name, extras ->
                assertEquals(RELEASE_SAVES, authority)
                assertEquals("saves.status", method)
                assertEquals(pkg, name)
                assertEquals(titleId, extras["title"])
                events += "status"
                status
            }
            docs.onList = { uri ->
                if (uri == root && events.lastOrNull() != "read") {
                    events += "read"
                    started = true
                }
            }
            suspend fun check(startsDuringSetup: Boolean = false) {
                checkOtherEdenIdle(duo, pkg, false, null, running = { events += "process"; started },
                    prepareUpdates = { events += "settings"; started = startsDuringSetup },
                    providerOnly = { transport.edenProviderOnly(RELEASE_SAVES, pkg, titleId) }, restartPending = { false })
                copies().checkOtherEden(route, game, duo, local, title, pkg, 1L)
            }
            check()
            assertEquals(listOf("process", "settings", "process", "read"), events)
            events.clear()
            check()
            assertEquals(listOf("process", "status", "read"), events)
            val idle = status
            events.clear()
            started = false
            status = idle + ("game" to true)
            assertTrue(runCatching { check(startsDuringSetup = true) }.exceptionOrNull() is EdenStillRunning)
            assertEquals(listOf("process", "settings", "process", "status"), events)
            for (flag in listOf("game", "activity", "open", "titleBusy", "journal")) {
                events.clear()
                status = idle + (flag to true)
                assertTrue(runCatching { check() }.exceptionOrNull() is EdenStillRunning)
                assertEquals(listOf("process", "status"), events)
            }
            status = idle - "activity"
            assertTrue(runCatching { check() }.exceptionOrNull() is EdenStillRunning)
        }
    }

    @Test fun aFreshDuoDoesNotBlockTheStockEdenSave() = runBlocking {
        with(SwitchGame()) {
            val duo = EdenPlayer(duo = true)
            val root = treeUri(RELEASE_SAVES, "primary:Android/data/${duo.packageNames.first()}/files")
            duo.bindSaveFolder(root)
            val copies = copies()
            val launch = LaunchSaves(saves, plugins, firstLink = { route, owner, _, target, spots, _, _ ->
                copies.checkOtherEden(route, owner, duo, requireNotNull(target), spots.single(), duo.packageNames.first(), 1L)
            }) { awaiting += it }
            assertEquals(EdenSaveAccess.Uninitialized, saves.edenSaveAccess(duo, game))
            launch.prepare(route, eden, local)
            assertEquals("current", docs.files.getValue(edenFile).decodeToString())
            assertFalse(docs.files.keys.any { it.startsWith(root) })
        }
    }

    @Test fun otherEdenRestartOffersPlayAnywayBeforeAccessingTheProvider() = runBlocking {
        for (other in listOf(EdenPlayer(), EdenPlayer(duo = true))) {
            val pkg = other.packageNames.first()
            val stop = runCatching {
                checkOtherEdenIdle(other, pkg, tracked = false, externalPackage = null,
                    running = { false }, restartPending = { it == pkg })
            }.exceptionOrNull() as UnresolvedSaveNotPlaced
            val dialog = saveNotPlacedDialog("Game", HostScreen.Top, playAnyway = true, incompatible = stop.incompatible, detail = stop.detail)
            assertEquals("${other.displayName} needs a restart before Foldcade can check its copy of this save. " +
                "Start any game in ${other.displayName} from Foldcade once, then try this game again.", dialog.body)
            assertEquals(listOf(DialogButton.PlayWithoutSyncing, DialogButton.NotNow), dialog.buttons)
            assertEquals(DialogButton.NotNow, dialog.buttons[dialog.safeIndex])
        }
    }

    @Test fun otherEdenOpenSignalsTakePriorityOverAPendingRestart() = runBlocking {
        val duo = EdenPlayer(duo = true)
        val pkg = duo.packageNames.first()
        suspend fun assertOpen(tracked: Boolean, external: String?, running: Boolean) {
            var restartChecked = false
            val stop = runCatching {
                checkOtherEdenIdle(duo, pkg, tracked, external, { it == pkg && running }) {
                    restartChecked = true
                    true
                }
            }.exceptionOrNull() as EdenStillRunning
            assertEquals("Eden Duo is still open. Close Eden Duo, then try again.", stop.detail)
            assertFalse(restartChecked)
        }
        assertOpen(true, null, false)
        assertOpen(false, pkg, false)
        assertOpen(false, null, true)
        checkOtherEdenIdle(duo, pkg, false, "other.app", running = { false }, restartPending = { false })
    }

    @Test fun anotherEdenThatIsBusyOrUnreadableStopsNegotiationWithItsOwnName() = runBlocking {
        with(SwitchGame()) {
            val duo = EdenPlayer(duo = true)
            val root = "content://${duo.packageNames.first()}.user/tree/root"
            duo.bindSaveFolder(root)
            val copies = copies()
            val launch = LaunchSaves(saves, plugins, firstLink = { route, owner, _, target, spots, _, _ ->
                copies.checkOtherEden(route, owner, duo, requireNotNull(target), spots.single(), duo.packageNames.first(), 1L)
            }) { awaiting += it }
            suspend fun blocked() = runCatching { launch.prepare(route, eden, local) }.exceptionOrNull()
            docs.denied += root
            val denied = blocked() as UnresolvedSaveNotPlaced
            docs.denied -= root
            assertTrue(denied.incompatible)
            assertEquals("Foldcade couldn’t check where Eden Duo keeps this save.", denied.detail)
            val config = "$root/config/config.ini"
            val user = profile.replace(edenRoot, root)
            docs.files[user] = ByteArray(0x650).apply { this[0x10] = 1 }
            docs.parents(user, root)
            // A reset config with an existing user is not a fresh install.
            assertTrue(blocked() is UnresolvedSaveNotPlaced)
            docs.files[config] = "[System]".toByteArray()
            docs.parents(config, root)
            val progress = edenFile.replace(edenRoot, root)
            docs.parents(progress, root)
            docs.files[progress] = "outside".toByteArray()
            docs.denied += progress
            assertTrue(blocked() is SaveNotPlaced)
            docs.denied -= progress
            docs.files[user] = byteArrayOf(1)
            val unreadable = blocked() as UnresolvedSaveNotPlaced
            assertTrue(unreadable.incompatible)
            assertEquals("Foldcade couldn’t read Eden Duo’s selected user. Check Eden Duo’s Profile Manager.", serverSaveFailure(unreadable))
            assertEquals("Allow access to Eden’s folder in Foldcade.",
                otherEdenUnavailable(eden, EdenSaveAccess.NeedsGrant("primary:Games")).detail)
            val busy = LaunchSaves(saves, plugins, firstLink = { _, _, _, _, _, _, _ -> throw EdenStillRunning(duo) }) { awaiting += it }
            val failure = runCatching { busy.prepare(route, eden, local) }.exceptionOrNull()
            assertTrue(failure is EdenStillRunning)
            assertEquals("Eden Duo is still open. Close Eden Duo, then try again.", serverSaveFailure(requireNotNull(failure)))
            assertTrue(romm.calls.isEmpty())
        }
    }

    @Test fun switchingEdensChecksTheOtherProfileBeforeLoadingTheSharedSave() = runBlocking {
        with(SwitchGame("0100000000098000")) {
            val duo = EdenPlayer(duo = true)
            val root = "content://${duo.packageNames.first()}.user/tree/root"
            duo.bindSaveFolder(root)
            val duoFile = edenFile.replace(edenRoot, root).replace(uuid, "02" + "00".repeat(15))
            val duoProfile = profile.replace(edenRoot, root)
            val config = "$root/config/config.ini"
            docs.files[config] = "[System]".toByteArray()
            docs.files[duoProfile] = ByteArray(0x650).apply { this[0x10] = 2 }
            for (path in listOf(duoFile, duoProfile, config)) docs.parents(path, root)
            for ((from, to, file) in listOf(Triple(eden, duo, edenFile), Triple(duo, eden, duoFile))) {
                val other = firstLinkCopies(SaveProtectionStore(Files.createTempDirectory("peer"))) { listOf(version()) }
                val title = saves.spots(to, game, local).single()
                suspend fun check() = other.checkOtherEden(route, game, from, local, title, from.packageNames.first(), 1L)
                docs.files[file] = "current".toByteArray()
                assertNull(check())
                docs.files[file] = "outside progress".toByteArray()
                val stop = requireNotNull(check())
                assertEquals(from.id, stop.incident.playerKey)
                assertEquals(rommSaveHash(archive("outside progress")), stop.incident.quarantinedHash)
                assertArrayEquals("outside progress".toByteArray(), docs.files[file])
            }
            assertTrue(romm.calls.isEmpty())
        }
    }

    @Test fun unseenEdenProgressOutsideThePeanutsCatalogWaitsForSharedHistory() = runBlocking {
        val switch = SwitchGame("0100000000098000")
        with(switch) {
            docs.files[edenFile] = "only Eden".toByteArray()
            val copies = firstLinkCopies(store) { error("offline") }
            assertTrue(runCatching { firstLinkLaunch(copies).prepare(route, eden, local) }.exceptionOrNull() is SaveNotPlaced)
            assertArrayEquals("only Eden".toByteArray(), docs.files[edenFile])
            assertTrue(romm.calls.isEmpty())
            assertTrue(store.incidents().isEmpty())
        }
    }

    private val libraries = HashMap<String, RecordingLibrary>()
    private val folder = RecordingLibrary("folder")
    private val server = RecordingLibrary("server")
    private val docs = Documents()
    private val marks = HashMap<String, String>()
    private val handover = Files.createTempDirectory("launch-handover")
    private val backups = Files.createTempDirectory("launch-saves")
    private val saves = PlayerSaves(docs, Marks(marks), backups, handover, sharedStorageAuthority = "app.foldcade.storage")
    private val awaiting = mutableListOf<String>()
    private val firmwarePasses = mutableListOf<Pair<LaunchTarget, String>>()
    private val plugins = PluginHost(Dispatchers.Unconfined, MemoryCredentialStore()).apply {
        register(object : PluginEntry {
            override val apiVersion = PLUGIN_API_VERSION
            override val apiMinor = PLUGIN_API_MINOR
            override val libraries: List<LibraryBackend> = listOf(folder, server)
            override val players: List<Player> = listOf(Melon)
        })
    }
    private val play = Game("folder", "content://rf4", "nintendo-ds", Availability.LocalOnly, "Tetris")
    private val owner = Game("server", "12", "nintendo-ds", Availability.RemoteOnly, "Tetris")
    private val local = LaunchTarget.ContentUri("content://rf4")

    init {
        docs.names["content://rf4"] = "Tetris DS (USA).nds"
    }

    /** The same post-save gate used by both Home launch paths. */
    private suspend fun prepareFiles(
        route: GameRoute,
        player: Player,
        syncing: Boolean = true,
        onSpots: suspend (Game, Player, List<SaveSpot>) -> Unit = { _, _, _ -> },
        firmware: (LaunchTarget) -> Unit = {},
    ): PreparedLaunch {
        val work = LaunchWork()
        return work.prepareFiles(work.begin(), route.play,
            saves = { LaunchSaves(saves, plugins, onSpots = onSpots) { awaiting += it }.prepare(route, player, local, syncing) },
            firmware = { target, backendId ->
                firmwarePasses += target to backendId
                firmware(target)
                true
            },
        ) ?: error("launch unexpectedly blocked")
    }

    @Test
    fun playingWithoutSyncingStillAsksForFirmwareWithoutOfferingSaveSlots() = runBlocking {
        val firmware = object : Player by Melon {
            override fun firmwareFileName(name: String) = "bios/$name"
        }
        val prepared = LaunchSaves(saves, plugins) { awaiting += it }
            .prepare(GameRoute("tile", play, owner), firmware, local, syncing = false)
        assertEquals(listOf("prepareSaves:12"), server.calls)
        assertEquals(local, prepared.target)
        assertTrue(prepared.spots.isEmpty())
        assertTrue(awaiting.isEmpty())
        assertTrue(docs.files.isEmpty())
    }

    @Test
    fun aMissingDataGrantDoesNotDownloadAnUnusedArchiveBeforePlaying() = runBlocking {
        val firmware = object : Player by Melon, app.foldcade.api.plugin.SaveFolderHolder {
            override fun bindSaveFolder(contentUri: String) = Unit
            override fun hasSaveFolder() = false
            override fun firmwareFileName(name: String) = "bios/$name"
        }
        val prepared = LaunchSaves(saves, plugins) { awaiting += it }
            .prepare(GameRoute("tile", play, owner), firmware, local, syncing = false)
        assertTrue(server.calls.isEmpty())
        assertEquals(local, prepared.target)
        assertEquals(null, playerForSaveSpots(firmware, owner, emptyList()).firmwareFileName("bios.zip"))
    }

    @Test
    fun aSaveTheFolderCopyMadeGoesToTheServerFirst() = runBlocking {
        docs.files["$SAVES/Tetris DS (USA).sav"] = "played in the folder".toByteArray()
        server.toPlace = "server copy"
        val prepared = LaunchSaves(saves, plugins) { awaiting += it }.prepare(GameRoute("tile", play, owner), Melon, local)
        assertEquals(listOf("reconcile:12", "prepareSaves:12"), server.calls)
        assertEquals(emptyList<String>(), folder.calls)
        assertEquals(md5Hex("played in the folder".toByteArray()), server.observed.single())
        // The library's copy, now one it has seen, is what the player opens.
        assertEquals("server copy", String(docs.files.getValue("$SAVES/Tetris DS (USA).sav")))
        assertEquals(local, prepared.target)
        assertEquals(listOf("melonds"), awaiting)
        // Read back later under the server copy, not the folder's.
        assertTrue(saves.changedSince("server", owner, Melon, prepared.spots).slots.isEmpty())
    }

    @Test
    fun aCopyThatAlreadyHoldsTheSaveKeepsItOnADeviceWithNone() = runBlocking {
        val other = RecordingLibrary("other")
        plugins.register(object : PluginEntry {
            override val apiVersion = PLUGIN_API_VERSION
            override val apiMinor = PLUGIN_API_MINOR
            override val libraries: List<LibraryBackend> = listOf(other)
        })
        val second = Game("other", "4", "nintendo-ds", Availability.Cached, "Tetris")
        other.held = listOf("sav")
        other.toPlace = "kept on the second copy"
        val route = GameRoute("tile", play, owner, servers = listOf(owner, second))
        val prepared = LaunchSaves(saves, plugins) { awaiting += it }.prepare(route, Melon, local)
        assertEquals(second, prepared.owner)
        assertEquals(listOf("prepareSaves:4"), other.calls)
        assertEquals(emptyList<String>(), server.calls)
    }

    @Test
    fun aSaveOnlyTheSecondCopyHasStillLoadsOnADeviceWithNone() = runBlocking {
        val other = RecordingLibrary("other")
        plugins.register(object : PluginEntry {
            override val apiVersion = PLUGIN_API_VERSION
            override val apiMinor = PLUGIN_API_MINOR
            override val libraries: List<LibraryBackend> = listOf(other)
        })
        val second = Game("other", "4", "nintendo-ds", Availability.Cached, "Tetris")
        // Neither keeps a save here yet. Only the second copy's sync brings one.
        other.toPlace = "from the second copy"
        server.toPlace = null
        val prepared = LaunchSaves(saves, plugins) { awaiting += it }
            .prepare(GameRoute("tile", play, owner, servers = listOf(owner, second)), Melon, local)
        assertEquals(second, prepared.owner)
        assertEquals(listOf("prepareSaves:12"), server.calls)
        assertEquals(listOf("prepareSaves:4"), other.calls)
        assertEquals("from the second copy", String(docs.files.getValue("$SAVES/Tetris DS (USA).sav")))
    }

    @Test
    fun cardSetupStartsThePlayerFreshEvenWhenNoSaveIsPlaced() = runBlocking {
        val player = object : Player by Melon {
            override val id = "armsx2"
            override fun saveDeclarations(game: Game) = listOf(SaveDeclaration("card1", SAVES))
            override fun saveFileName(slot: String, romFileName: String): String? = null
            override fun findSaveFolders(
                slot: String,
                game: GameFileReader,
                folder: SaveFolderAccess,
                forLaunch: Boolean,
            ): app.foldcade.api.plugin.SaveFolderSearch? {
                check(forLaunch)
                check(folder.write("memcards/card/note", byteArrayOf(7)))
                return null
            }
        }
        server.toPlace = null
        LaunchSaves(saves, plugins) { awaiting += it }.prepare(GameRoute("tile", owner, owner), player, local)
        assertEquals(listOf("armsx2"), awaiting)
        assertEquals(7, docs.files["$SAVES/memcards/card/note"]?.single()?.toInt())
    }

    @Test
    fun aSaveSearchThatThrowsStopsTheLaunch() = runBlocking {
        val player = object : Player by Melon {
            override fun findSaveFolders(
                slot: String,
                game: GameFileReader,
                folder: SaveFolderAccess,
                forLaunch: Boolean,
            ): app.foldcade.api.plugin.SaveFolderSearch? = error("card setup failed")
        }
        val failure = runCatching {
            LaunchSaves(saves, plugins) { awaiting += it }.prepare(GameRoute("tile", owner, owner), player, local)
        }.exceptionOrNull()
        assertTrue(failure is SaveNotPlaced)
        assertEquals(emptyList<String>(), server.calls)
        assertTrue(awaiting.isEmpty())
    }

    @Test
    fun aCopyThatKeepsItsOwnSavesLaunchesAsBefore() = runBlocking {
        LaunchSaves(saves, plugins) { awaiting += it }.prepare(GameRoute("tile", owner, owner), Melon, local)
        assertEquals(listOf("prepareLaunch:12"), server.calls)
    }

    @Test
    fun decliningDuckStationCardSetupStillPreparesAndPlacesItsBios() = runBlocking {
        val player = app.foldcade.plugins.duckstation.DuckStationPlayer().apply { bindSaveFolder(SAVES) }
        val game = owner.copy(platformId = player.platformId)
        assertTrue(saveLaunchOffer(player, onServer = true) is SaveLaunchOffer.Setup)
        val continuation = saveLaunchContinuation(player.id, SaveFolderAnswer.PlayWithoutSyncing, false) as SaveLaunchContinuation.Launch
        server.firmware = listOf(FirmwareBytes("SCPH1001.BIN", "content://firmware"))
        // No console dump is stored in tests. Substitute this generated image's
        // hash for the upstream database at the publication boundary only.
        val bytes = ByteArray(524288) { (it % 251).toByte() }
        docs.files["content://firmware"] = bytes
        val publisher = object : Player by player {
            override fun chooseFirmware(offered: List<app.foldcade.api.plugin.FirmwareOffer>) =
                offered.filter { md5Hex(it.header) == md5Hex(bytes) }
        }
        assertTrue(player.chooseFirmware(listOf(app.foldcade.api.plugin.FirmwareOffer("SCPH1001.BIN", bytes))).isEmpty())

        val prepared = prepareFiles(GameRoute("tile", game, game), player,
            syncing = saveSyncForLaunch(player, continuation.declinedFor),
            firmware = { target ->
                assertFalse(docs.files.containsKey("$SAVES/bios/SCPH1001.BIN")) // Saves only returned the offer.
                assertEquals(listOf("bios/SCPH1001.BIN"), saves.placeFirmware(publisher, game, target, SAVES))
            })

        assertEquals(listOf("prepareSaves:12"), server.calls)
        assertTrue(prepared.spots.isEmpty())
        assertEquals(emptyList<SaveDeclaration>(), server.declarationsSeen)
        assertArrayEquals(bytes, docs.files["$SAVES/bios/SCPH1001.BIN"])
        assertEquals(listOf(prepared.target to game.backendId), firmwarePasses)
        assertEquals(1, docs.firmwarePublications)
        assertTrue(docs.files.keys.none { it.endsWith(".partial") })
        assertTrue(awaiting.isEmpty())
    }

    @Test
    fun decliningArmsX2CardSetupStillPreparesItsLaunch() = runBlocking {
        val player = app.foldcade.plugins.armsx2.ArmsX2Player().apply { bindSaveFolder(SAVES) }
        val game = owner.copy(platformId = player.platformId)
        val continuation = saveLaunchContinuation(player.id, SaveFolderAnswer.PlayWithoutSyncing, false) as SaveLaunchContinuation.Launch

        val prepared = prepareFiles(GameRoute("tile", game, game), player,
            syncing = saveSyncForLaunch(player, continuation.declinedFor),
            firmware = { target -> assertTrue(saves.placeFirmware(player, game, target, SAVES).isEmpty()) })

        assertEquals(listOf("prepareSaves:12"), server.calls)
        assertEquals("content://rf4", (prepared.target as LaunchTarget.ContentUri).uri)
        assertTrue(prepared.spots.isEmpty())
        assertEquals(emptyList<SaveDeclaration>(), server.declarationsSeen)
        assertTrue(docs.files.isEmpty())
        assertTrue(awaiting.isEmpty())
        assertEquals(listOf(prepared.target to game.backendId), firmwarePasses)
        assertEquals(0, docs.firmwarePublications)
    }

    @Test
    fun decliningArmsX2CardSetupPlacesItsBiosOnceWithoutChangingTheCard() = runBlocking {
        val player = app.foldcade.plugins.armsx2.ArmsX2Player().apply { bindSaveFolder(SAVES) }
        val game = owner.copy(platformId = player.platformId)
        val continuation = saveLaunchContinuation(player.id, SaveFolderAnswer.PlayWithoutSyncing, false) as SaveLaunchContinuation.Launch
        // Generated ROM-directory structure, matching the plugin's parser tests.
        val bytes = ByteArray(144)
        fun entry(offset: Int, name: String, size: Int) {
            name.toByteArray().copyInto(bytes, offset)
            bytes[offset + 12] = size.toByte()
        }
        entry(64, "RESET", 64)
        entry(80, "ROMDIR", 64)
        entry(96, "ROMVER", 14)
        "0230AC20080220".toByteArray().copyInto(bytes, 128)
        server.firmware = listOf(FirmwareBytes("ps2.bin", "content://firmware"))
        docs.files["content://firmware"] = bytes
        val card = "$SAVES/memcards/Mcd001.ps2"
        val existing = "player's file card".toByteArray()
        docs.files[card] = existing

        val prepared = prepareFiles(GameRoute("tile", game, game), player,
            syncing = saveSyncForLaunch(player, continuation.declinedFor),
            firmware = { target ->
                assertFalse(docs.files.containsKey("$SAVES/bios/ps2.bin"))
                assertEquals(listOf("bios/ps2.bin"), saves.placeFirmware(player, game, target, SAVES))
            })

        assertEquals(listOf("prepareSaves:12"), server.calls)
        assertEquals(emptyList<SaveDeclaration>(), server.declarationsSeen)
        assertEquals(listOf(prepared.target to game.backendId), firmwarePasses)
        assertTrue(prepared.spots.isEmpty())
        assertArrayEquals(bytes, docs.files["$SAVES/bios/ps2.bin"])
        assertArrayEquals(existing, docs.files[card])
        assertEquals(1, docs.firmwarePublications)
        assertTrue(awaiting.isEmpty())
    }

    @Test
    fun aDeclaredFolderWithNoSpotForThisGameIsReportedUnreachableBeforeSync() = runBlocking {
        val player = object : Player by Melon {
            override val id = "armsx2"
            override fun saveDeclarations(game: Game) = listOf(SaveDeclaration("card1", SAVES))
            override fun saveFileName(slot: String, romFileName: String): String? = null
        }
        var reported = false
        LaunchSaves(saves, plugins, onSpots = { _, _, spots ->
            assertTrue(spots.isEmpty())
            assertTrue(server.calls.isEmpty())
            reported = true
        }) { awaiting += it }.prepare(GameRoute("tile", owner, owner), player, local)
        assertTrue(reported)
        assertEquals(listOf(SaveDeclaration("card1", null)), server.declarationsSeen)
        assertTrue(awaiting.isEmpty())
        assertTrue(docs.files.isEmpty())
    }

    private inner class RecordingLibrary(override val id: String, override val instanceId: String = id) : LibraryBackend {
        init {
            libraries[id] = this
        }

        override val displayName = id
        val calls = mutableListOf<String>()
        val observed = mutableListOf<String>()
        val backups = mutableListOf<String>()
        var backupsFail = false
        var existingVersionId: String? = null
        var toPlace: String? = null
        var archiveToPlace: ByteArray? = null
        var placementSlot = "sav"
        var held: List<String> = emptyList()
        var heldHash = "0".repeat(32)
        var writer: String? = null
        var declarationsSeen: List<SaveDeclaration> = emptyList()
        var listingFails = false
        var listings = 0
        var remoteSlot: String? = null
        var firmware: List<FirmwareBytes> = emptyList()

        override suspend fun connect() = Unit
        override suspend fun disconnect() = Unit
        override suspend fun listPlatforms(): List<ListedPlatform> = emptyList()
        override suspend fun listGames(platformId: String, query: GameQuery) = GamePage(emptyList(), null)
        override suspend fun ensureLocal(game: Game): LaunchTarget = if (instanceId == ROMM_LIBRARY_ID) local else error("no download")
        override suspend fun fileName(game: Game): String? = if (instanceId == ROMM_LIBRARY_ID) docs.names[local.uri] else null
        override suspend fun saves(game: Game) = SaveSet(id, held.map { SaveSlot(it, heldHash, writer) })

        override suspend fun serverSaves(game: Game, player: Player?): List<app.foldcade.api.plugin.ServerSave> {
            listings++
            if (listingFails) throw java.io.IOException("offline")
            return remoteSlot?.let { listOf(app.foldcade.api.plugin.ServerSave("1", it, player?.id, null, 0, 1, false, null)) }.orEmpty()
        }

        override suspend fun prepareLaunch(game: Game, player: Player): Placement {
            declarationsSeen = player.saveDeclarations(game)
            calls += "prepareLaunch:${game.remoteKey}"
            return Placement(LaunchTarget.ContentUri("content://own", firmware), placed())
        }

        override suspend fun prepareSaves(game: Game, player: Player, target: LaunchTarget): Placement {
            calls += "prepareSaves:${game.remoteKey}"
            declarationsSeen = player.saveDeclarations(game)
            val withFirmware = if (target is LaunchTarget.ContentUri) LaunchTarget.ContentUri(target.uri, firmware) else target
            return Placement(withFirmware, placed())
        }

        override suspend fun keepAsBackups(game: Game, player: Player, observed: ObservedSaves): List<String> {
            if (backupsFail) throw java.io.IOException("offline")
            return observed.slots.map { slot ->
                val bytes = Files.readAllBytes(java.nio.file.Paths.get(java.net.URI(slot.contentUri!!)))
                assertEquals(md5Hex(bytes), slot.contentHash)
                existingVersionId?.let { return@map it }
                backups += slot.contentHash
                "backup-${backups.size}"
            }
        }

        override suspend fun reconcile(game: Game, player: Player, observed: ObservedSaves): SyncResult {
            calls += "reconcile:${game.remoteKey}"
            this.observed += observed.slots.map { it.contentHash }
            return SyncResult(SyncOutcome.Queued)
        }

        private fun placed(): List<PlacedSave> =
            (archiveToPlace ?: toPlace?.toByteArray())?.let { listOf(PlacedSave(placementSlot, "lib://$id", md5Hex(it))) }.orEmpty()
    }

    private inner class Documents : SaveDocuments {
        val names = HashMap<String, String>()
        val files = HashMap<String, ByteArray>()
        val folders = HashSet<String>()
        val denied = HashSet<String>()
        var onList: (String) -> Unit = {}
        fun parents(file: String, root: String) {
            var parent = file.substringBeforeLast('/')
            while (parent != root) {
                folders += parent
                parent = parent.substringBeforeLast('/')
            }
        }
        var peanutsBusy = false
        var peanutsLocked = false
        var requireLockFor: String? = null
        override fun lockPeanuts(folderUri: String, id: String): java.io.Closeable? {
            if (peanutsBusy) return null
            assertFalse("Nested Peanuts lock", peanutsLocked)
            peanutsLocked = true
            return java.io.Closeable { peanutsLocked = false }
        }
        var firmwarePublications = 0
        var failWrites = false
        var unreadable = false
        override fun list(folderUri: String, name: String): List<SaveEntry> {
            val prefix = if (name.isEmpty()) "$folderUri/" else "$folderUri/$name/"
            return files.filterKeys { it.startsWith(prefix) }.map { (uri, bytes) ->
                SaveEntry(uri.removePrefix(prefix), uri, false, bytes.size.toLong())
            }
        }

        override fun displayName(uri: String): String? = names[uri] ?: uri.substringAfterLast('/').takeIf { uri in files }
        override fun find(folderUri: String, name: String): String? = "$folderUri/$name".takeIf { it in files }
        override fun create(folderUri: String, name: String): String = "$folderUri/$name".also { files[it] = ByteArray(0) }
        override fun read(uri: String): ByteArray? {
            if (uri == requireLockFor) assertTrue("Unlocked account read", peanutsLocked)
            return if (unreadable || uri in denied) null else if (uri.startsWith("lib://")) libraries[uri.removePrefix("lib://")]?.let { it.archiveToPlace ?: it.toPlace?.toByteArray() } else files[uri]
        }
        override fun head(uri: String, size: Int): ByteArray? = read(uri)?.take(size)?.toByteArray()
        override fun children(folderUri: String, path: String): List<SaveChild>? {
            onList(folderUri)
            if (unreadable || folderUri in denied) return null
            val prefix = folderUri + "/" + if (path.isEmpty()) "" else "$path/"
            return files.filterKeys { it.startsWith(prefix) && '/' !in it.removePrefix(prefix) }
                .map { (uri, bytes) -> SaveChild(uri.substringAfterLast('/'), uri, false, bytes.size.toLong()) } +
                folders.filter { it.startsWith(prefix) && '/' !in it.removePrefix(prefix) }
                    .map { uri -> SaveChild(uri.substringAfterLast('/'), uri, true, -1, modifiedMillis = 1L) }
        }
        override fun publishFirmware(folder: String, name: String, source: String, hash: String, header: ByteArray): Boolean =
            publishNewFirmware(this, folder, name, source, hash, header)
        override fun renameFirmware(uri: String, leaf: String): String {
            val target = uri.substringBeforeLast('/') + "/$leaf"
            check(target !in files)
            files[target] = files.remove(uri)!!
            firmwarePublications++
            return target
        }
        override fun delete(uri: String): Boolean = files.remove(uri) != null
        var beforeWrite: () -> Unit = {}
        override fun write(uri: String, bytes: ByteArray) {
            beforeWrite()
            if (failWrites) throw java.io.IOException("provider refused write")
            files[uri] = bytes
        }
    }

    private class Marks(private val stored: HashMap<String, String>) : SaveMarks {
        override fun mark(key: String): String? = stored[key]
        override fun setMark(key: String, hash: String) {
            stored[key] = hash
        }
        override fun clearMark(key: String) {
            stored.remove(key)
        }
    }

    private object Melon : Player {
        override val id = "melonds"
        override val displayName = "melonDS"
        override val platformId = "nintendo-ds"
        override val packageNames = emptyList<String>()
        override val needsLocalFile = true
        override val startDisplay = StartDisplay.Primary
        override val occupiesBothDisplays = true
        override val requiresImportedGame = false
        override fun saveDeclarations(game: Game) = listOf(SaveDeclaration("sav", SAVES))
        override fun saveFileName(slot: String, romFileName: String): String = romFileName.replaceAfterLast('.', "sav")
        override fun launchIntent(request: LaunchRequest): PlayerIntent = error("unused")
    }

    private companion object {
        const val SAVES = "content://tree/saves"
    }
}
