package app.foldcade

import app.foldcade.api.plugin.*
import app.foldcade.host.PluginHost
import app.foldcade.language.DialogButton
import app.foldcade.language.SaveDestination
import app.foldcade.language.SavePickerTarget
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class ServerSaveFlowTest {
    private val root = Files.createTempDirectory("server-save-flow")
    private val events = mutableListOf<String>()
    private val marks = mutableMapOf<String, String>()
    private val docs = Documents()
    private var restorePending: (Game) -> Boolean = { false }
    private var inspectBattery: (DsCheck) -> SaveSpot = { error("Unexpected GBA DS check") }
    private val saves = PlayerSaves(docs, object : SaveMarks {
        override fun mark(key: String) = marks[key]
        override fun setMark(key: String, hash: String) { marks[key] = hash }
        override fun clearMark(key: String) { marks.remove(key) }
    }, root.resolve("backups"), root.resolve("handover"), storageRestorePending = { restorePending(it) },
        dsSpot = { _, _, check -> inspectBattery(check) },
        dsIdle = { ds -> if (ds == app.foldcade.plugins.gbads.DsApp.Poke && pokeRunning) throw HokkaidoNotPlaced(POKE_STILL_OPEN) })
    private var pokeRunning = false
    private val library = Library()
    private val plugins = PluginHost(Dispatchers.Unconfined, MemoryCredentialStore()).apply {
        register(object : PluginEntry {
            override val apiVersion = PLUGIN_API_VERSION
            override val apiMinor = PLUGIN_API_MINOR
            override val libraries = listOf(library)
        })
    }
    private val player = object : Player {
        override val id = "melonds"
        override val displayName = "melonDS"
        override val platformId = "nintendo-ds"
        override val packageNames = emptyList<String>()
        override val needsLocalFile = true
        override val startDisplay = StartDisplay.Primary
        override val occupiesBothDisplays = true
        override val requiresImportedGame = false
        override fun saveDeclarations(game: Game) = listOf(SaveDeclaration("sav", "content://folder"))
        override fun saveFileName(slot: String, romFileName: String) = "Game.sav"
        override fun launchIntent(request: LaunchRequest): PlayerIntent = error("unused")
    }
    private val game = Game("server", "original", "nintendo-ds", Availability.Cached, "Original game")
    private val target = SavePickerTarget("original-tile", game.backendId, "original", player.id)
    private val request = SavePickerRequest(target, GameRoute("original-tile", game, game), game, player)
    private val rommRequest = game.copy(backendId = RommCredentials.PLUGIN_ID).let { owner ->
        request.copy(target = target.copy(libraryId = owner.backendId), route = request.route.copy(saves = owner, servers = listOf(owner)), owner = owner)
    }
    private val awaiting = mutableMapOf<String, Boolean>()
    private val flow = ServerSaveFlow(saves, plugins, { awaiting[it] == true }) { key, waiting ->
        awaiting[key] = waiting
        events += "await-load:$key:$waiting"
    }
    private var onChoose: () -> Unit = {}
    private var onSync: () -> Unit = {}
    private var onCommit: () -> Unit = {}
    private var onPrepareLaunch: (() -> Placement)? = null

    @After fun cleanup() { root.toFile().deleteRecursively() }

    @Test fun gbaDsSyncAndPlayInspectWithoutLaunchingAndKeepTheReasonForABlockedSave() = runBlocking {
        val gba = app.foldcade.plugins.gbads.GbaDsPlayer("game-boy-advance").apply { bindBridge(null) }
        val owner = game.copy(platformId = gba.platformId)
        val pick = SavePickerRequest(target.copy(playerId = gba.id), GameRoute("original-tile", owner, owner), owner, gba)
        val blocked = UnresolvedSaveNotPlaced(detail = "Separate battery save")
        inspectBattery = { check ->
            assertEquals(DsCheck.Inspect, check)
            throw blocked
        }
        for (id in listOf(null, "chosen-id")) {
            assertSame(blocked, runCatching { flow.perform(pick, id) }.exceptionOrNull())
        }
        assertEquals(listOf("local:original", "local:original"), events)

        inspectBattery = { check ->
            assertEquals(DsCheck.Inspect, check)
            SaveSpot(app.foldcade.plugins.gbads.GbaDsPlayer.SLOT, "content://folder/tree/primary%3ASaves", "Game.sav")
        }
        docs.current = "battery".toByteArray()
        flow.perform(pick, null)
        assertEquals(md5Hex("battery".toByteArray()), library.observed.single().contentHash)
        assertEquals("sync:original", events.last())
    }

    @Test fun pokeDaisyCapturesOnlyAfterExitAndRestoresItsOwnServerSlot() = runBlocking {
        val poke = app.foldcade.plugins.gbads.PokeDaisyPlayer(game.platformId).apply { bindBridge(null) }
        val pick = request.copy(target = target.copy(playerId = poke.id), player = poke)
        val spot = SaveSpot(poke.app.slot, "content://folder/tree/primary%3ASaves", "Game.sav")
        inspectBattery = { check -> assertEquals(DsCheck.Sync, check); spot }
        library.chosenSlot = poke.app.slot
        val progress = ByteArray(65536) { it.toByte() }
        docs.current = progress
        pokeRunning = true
        assertTrue(runCatching { flow.perform(pick, "chosen-id") }.isFailure)
        assertTrue(library.observed.isEmpty())
        assertFalse("commit" in events)
        assertArrayEquals(progress, docs.current)

        pokeRunning = false
        flow.perform(pick, "chosen-id")
        val captured = library.observed.single()
        assertEquals("pokedaisy", captured.slot)
        assertEquals(md5Hex(progress), captured.contentHash)
        assertArrayEquals("chosen".toByteArray(), docs.current)
        assertFalse(saves.canPlaceSave(listOf(spot), poke.app.slot, "#RZIPv1#".toByteArray()))
    }

    @Test fun capturesCurrentProgressAndMarksFreshLoadBeforeChoosingAndPlacing() = runBlocking {
        docs.current = "current progress".toByteArray()
        flow.perform(request, "chosen-id")
        assertEquals(listOf("local:original", "capture:original", "sync:original", "choose:original:chosen-id", "await-load:melonds:true", "commit", "place"), events)
        assertEquals("chosen", String(docs.current!!))
        assertEquals(md5Hex("current progress".toByteArray()), library.observed.single().contentHash)
        assertTrue(saves.changedSince(game.backendId, game, player, listOf(SaveSpot("sav", "content://folder", "Game.sav"))).slots.isEmpty())
        val backup = Files.walk(root.resolve("backups")).use { it.filter(Files::isRegularFile).toList() }
        assertEquals(listOf("current progress"), backup.map { Files.readString(it) })
    }

    @Test fun pickingAndSyncingKeepFencedOrPendingCopiesAsBackupsInsteadOfPromotingThem() = runBlocking {
        for (pending in listOf(false, true)) for (saveId in listOf(null, "chosen-id")) {
            events.clear(); marks.clear(); awaiting.clear(); library.observed.clear(); library.backups.clear()
            docs.current = "new-folder progress".toByteArray()
            val directory = root.resolve("protection-$pending-${saveId ?: "sync"}")
            val store = SaveProtectionStore(directory)
            if (pending) store.requireBackup(player.id, game) else store.rebound(player.id, 100)
            // No incident or process-local cached spots are needed by the recovery checks.
            val restored = SaveProtectionStore(directory)
            val copies = SaveIncidentCopies(saves, plugins, restored)
            val protected = ServerSaveFlow(saves, plugins, { awaiting[it] == true },
                preserveOutside = copies::preserveBeforeLaunch, onHeadPlaced = copies::headPlaced,
                awaitLoad = { key, waiting -> awaiting[key] = waiting })
            protected.perform(request, saveId)
            assertTrue(library.observed.isEmpty())
            assertFalse(events.any { it.startsWith("capture:") })
            assertEquals(listOf(md5Hex("new-folder progress".toByteArray())), library.backups.map { it.contentHash })
            assertEquals(if (saveId == null) "new-folder progress" else "chosen", String(docs.current!!))
            assertFalse(SaveProtectionStore(directory).needsBackup(player.id, game))
            assertTrue(saves.queuedCopies().isEmpty())
        }
    }

    @Test fun aVerifiedChoiceClearsTheFenceForAnInitiallyMissingSave() = runBlocking {
        val store = SaveProtectionStore(root.resolve("protection"))
        store.rebound(player.id, 100)
        val copies = SaveIncidentCopies(saves, plugins, store)
        val protected = ServerSaveFlow(saves, plugins, { awaiting[it] == true },
            preserveOutside = copies::preserveBeforeLaunch, onHeadPlaced = copies::headPlaced,
            awaitLoad = { key, waiting -> awaiting[key] = waiting })
        protected.perform(request, "chosen-id")
        assertFalse(store.needsBackup(player.id, game))
        docs.current = "later legitimate progress".toByteArray()
        protected.perform(request, null)
        assertEquals(listOf(md5Hex("later legitimate progress".toByteArray())), library.observed.map { it.contentHash })
        assertTrue(library.backups.isEmpty())
    }

    @Test fun anUnreadableSaveOrFolderRefusesBeforeAnyPromotion() = runBlocking {
        docs.current = "current progress".toByteArray()
        docs.readable = false
        assertTrue(runCatching { flow.perform(request, "chosen-id") }.exceptionOrNull() is SaveNotPlaced)
        assertEquals(listOf("local:original"), events)
        assertEquals("current progress", String(docs.current!!))
        docs.readable = true
        docs.folderReadable = false
        events.clear()
        assertTrue(runCatching { flow.perform(request, "chosen-id") }.exceptionOrNull() is SaveNotPlaced)
        assertEquals(listOf("local:original"), events)
    }

    @Test fun aVerifiedMissingSaveCanTakeItsFirstServerCopy() = runBlocking {
        assertNull(docs.current)
        flow.perform(request, "chosen-id")
        assertEquals("chosen", String(docs.current!!))
        assertFalse(events.any { it.startsWith("capture") })
    }

    @Test fun anExplicitSavePickerChoiceClearsTheRestoreOnlyAfterVerifiedPlacement() = runBlocking {
        val request = rommRequest
        val due = StorageRestoreDue.forRoute(request.route, "http://romm.test", player, "sav")
        val store = SessionStore(MemoryPrefs()).apply { setRommOrigin(due.origin); markStorageSaveRestore(due) }
        val flow = ServerSaveFlow(saves, plugins, { false },
            storageRestoreDue = store::storageSaveRestore,
            clearStorageRestore = {
                assertEquals("chosen", docs.current?.decodeToString())
                assertTrue(store.clearStorageSaveRestore(it))
            },
            pickStorageSave = { game, origin, player, id, commit ->
                assertEquals(due.origin, origin)
                library.playServerSave(game, player, id, commit)
            },
            awaitLoad = { _, _ -> })
        docs.current = "remaining working copy".toByteArray()
        assertTrue(runCatching { flow.perform(request, null) }.exceptionOrNull() is StorageRestoreStop)
        assertTrue(events.isEmpty())
        onCommit = { docs.readable = false }
        assertTrue(runCatching { flow.perform(request, "chosen-id") }.exceptionOrNull() is SaveNotPlaced)
        assertEquals(due, store.storageSaveRestore(request.route))
        assertEquals("remaining working copy", docs.current?.decodeToString())

        assertNull(store.answerStorageSaveRestore(StorageRestoreProblem.CannotPlace(due), DialogButton.PlayWithoutSaveSync))
        docs.readable = true
        onCommit = { assertEquals(due.copy(withoutSync = true), store.storageSaveRestore(request.route)) }
        flow.perform(request, "chosen-id")
        assertNull(store.storageSaveRestore(request.route))
        assertTrue(library.observed.isEmpty())
        val backup = Files.walk(root.resolve("backups")).use { stream -> stream.filter(Files::isRegularFile).toList().single() }
        assertEquals("remaining working copy", Files.readString(backup))
    }

    @Test fun aPausedRestoreCanRelinkToAnotherRommOwnerOnTheRoute() = runBlocking {
        val request = rommRequest
        val due = StorageRestoreDue.forRoute(request.route, "http://romm.test", player, "sav")
        val store = SessionStore(MemoryPrefs()).apply { setRommOrigin(due.origin); markStorageSaveRestore(due) }
        val replacement = request.owner.copy(remoteKey = "22")
        val other = request.owner.copy(remoteKey = "23")
        val route = request.route.copy(saves = other, servers = listOf(other, replacement))
        val current = request.copy(target = request.target.copy(remoteKey = replacement.remoteKey), route = route, owner = replacement)
        val flow = ServerSaveFlow(saves, plugins, { false }, storageRestoreDue = store::storageSaveRestore,
            clearStorageRestore = {
                assertEquals("chosen", docs.current?.decodeToString())
                val backup = Files.walk(root.resolve("backups")).use { files -> files.filter(Files::isRegularFile).toList().single() }
                assertEquals("played while sync was paused", Files.readString(backup))
                assertTrue(store.clearStorageSaveRestore(it))
            },
            pickStorageSave = { owner, origin, player, id, commit ->
                assertEquals(replacement, owner)
                assertEquals(due.origin, origin)
                library.playServerSave(owner, player, id, commit)
            },
            awaitLoad = { _, _ -> })
        docs.current = "played while sync was paused".toByteArray()
        assertTrue(runCatching { flow.perform(current, "chosen-id") }.exceptionOrNull() is StorageRestoreStop)
        assertNull(store.answerStorageSaveRestore(StorageRestoreProblem.MissingOwner(due), DialogButton.PlayWithoutSaveSync))
        assertTrue(runCatching { flow.perform(current.copy(owner = request.owner), "chosen-id") }.exceptionOrNull() is StorageRestoreStop)
        assertTrue(runCatching { flow.perform(current, null) }.exceptionOrNull() is StorageRestoreStop)
        assertTrue(events.isEmpty())
        assertTrue(store.storageSaveSyncPaused(route))
        flow.perform(current, "chosen-id")
        assertNull(store.storageSaveRestore(route))
        assertFalse(store.storageSaveSyncPaused(route))
        assertTrue(library.observed.isEmpty())
    }

    @Test fun aPausedRestoreUsesTheCurrentPlayersSlotEvenIfTheOldSlotIsStillHeld() = runBlocking {
        val due = StorageRestoreDue.forRoute(rommRequest.route, "http://romm.test", player, "sav")
        val store = SessionStore(MemoryPrefs()).apply { setRommOrigin(due.origin); markStorageSaveRestore(due) }
        val switched = object : Player by player {
            override val id = "new-player"
            override fun saveDeclarations(game: Game) = listOf(SaveDeclaration("battery", "content://folder"))
        }
        val current = rommRequest.copy(player = switched)
        val hash = md5Hex("chosen".toByteArray())
        val flow = ServerSaveFlow(saves, plugins, { false }, storageRestoreDue = store::storageSaveRestore,
            clearStorageRestore = { assertTrue(store.clearStorageSaveRestore(it)) },
            pickStorageSave = { _, _, placing, _, commit ->
                assertEquals(switched.id, placing.id)
                assertTrue(placing.canPlaceSave("battery", "chosen".toByteArray()))
                assertFalse(placing.canPlaceSave("sav", "chosen".toByteArray()))
                commit()
                listOf(PlacedSave("sav", "content://chosen", hash), PlacedSave("battery", "content://chosen", hash))
            },
            awaitLoad = { _, _ -> })

        assertTrue(runCatching { flow.perform(current, "chosen-id") }.exceptionOrNull() is StorageRestoreStop)
        assertNull(store.answerStorageSaveRestore(StorageRestoreProblem.CannotPlace(due), DialogButton.PlayWithoutSaveSync))
        docs.current = "progress in the new emulator".toByteArray()
        flow.perform(current, "chosen-id")
        assertEquals("chosen", docs.current?.decodeToString())
        assertNull(store.storageSaveRestore(rommRequest.route))
        assertTrue(library.observed.isEmpty())
        val backup = Files.walk(root.resolve("backups")).use { it.filter(Files::isRegularFile).toList().single() }
        assertEquals("progress in the new emulator", Files.readString(backup))
    }

    @Test fun onlyPlacementFailuresOfferThisDevicesSaveAfterARejectedPick() = runBlocking {
        val due = StorageRestoreDue.forRoute(rommRequest.route, "http://romm.test", player, "sav").copy(withoutSync = true)
        val store = SessionStore(MemoryPrefs()).apply { setRommOrigin(due.origin); markStorageSaveRestore(due) }
        var pickFailure: Exception? = null
        val flow = ServerSaveFlow(saves, plugins, { false }, storageRestoreDue = store::storageSaveRestore,
            clearStorageRestore = { error("Nothing placed") },
            pickStorageSave = { _, _, _, _, _ -> pickFailure?.let { throw it } ?: emptyList() },
            awaitLoad = { _, _ -> })
        for (error in listOf(
            PluginException.Unavailable("Offline"),
            PluginException.Unavailable("Save sync did not finish"),
            PluginException.NotFound("Save is no longer available"),
            PluginException.SaveChoiceRefused("Slot changed"),
            StorageRestoreStop(problem = StorageRestoreProblem.CannotPlace(due)),
            SaveNotPlaced(),
        )) {
            pickFailure = error
            val failed = runCatching { flow.perform(rommRequest, "chosen-id") }.exceptionOrNull()
            assertSame(error, failed)
            assertFalse(failed is StorageSavePickNotPlaced)
        }
        val badFormat = PluginException.SaveFormatMismatch()
        pickFailure = badFormat
        val incompatible = runCatching { flow.perform(rommRequest, "chosen-id") }.exceptionOrNull()
        assertTrue(incompatible is StorageSavePickNotPlaced && incompatible.incompatible)
        assertSame(badFormat, incompatible?.cause)
        assertEquals(app.foldcade.language.SavePickerCopy.incompatible, serverSaveFailure(checkNotNull(incompatible)))

        pickFailure = null
        assertTrue(runCatching { flow.perform(rommRequest, "chosen-id") }.exceptionOrNull() is StorageSavePickNotPlaced)
        assertEquals(due, store.storageSaveRestore(rommRequest.route))
    }

    @Test fun keepingThisDevicesSaveBacksUpTheTornBytesAndSyncsOnlyNewProgress() = runBlocking {
        val due = StorageRestoreDue.forRoute(request.route, "http://romm.test", player, "sav").copy(withoutSync = true)
        val store = SessionStore(MemoryPrefs()).apply { setRommOrigin(due.origin); markStorageSaveRestore(due) }
        restorePending = store::storageSaveRestorePending
        val fragment = "untouched fragment"
        docs.current = fragment.toByteArray()
        val spot = SaveSpot("sav", "content://folder", "Game.sav")
        val mark = PlayerSaves.key(game.backendId, game, player, spot)
        marks[mark] = "old base"
        marks["placing:$mark"] = "old pending placement"
        saves.noteStorageTorn(game, player, spot)
        val flow = ServerSaveFlow(saves, plugins, { false }, storageRestoreDue = store::storageSaveRestore,
            clearStorageRestore = {
                val backup = Files.walk(root.resolve("backups")).use { files -> files.filter(Files::isRegularFile).toList().single() }
                assertEquals(fragment, Files.readString(backup))
                assertTrue(store.clearStorageSaveRestore(it))
            },
            pickStorageSave = { _, _, _, _, _ -> error("Resuming must not pick or promote a RomM head") },
            awaitLoad = { _, _ -> error("Resuming must not place a save") })

        assertTrue(saves.changedSince(game.backendId, game, player, listOf(spot)).slots.isEmpty())
        docs.readable = false
        assertTrue(runCatching { flow.resumeStorageSync(request) }.exceptionOrNull() is SaveNotPlaced)
        assertEquals(due, store.storageSaveRestore(request.route))
        docs.readable = true
        events.clear()
        flow.resumeStorageSync(request)
        assertEquals(listOf("local:original"), events)
        assertEquals(fragment, docs.current?.decodeToString())
        assertNull(store.storageSaveRestore(request.route))
        assertNull(marks[mark])
        assertNull(marks["placing:$mark"])
        assertTrue(saves.storagePlacementPending(game, player, spot))

        val local = LaunchTarget.ContentUri("content://rom")
        val launch = LaunchSaves(saves, plugins, storageRestoreDue = store::storageSaveRestore,
            awaitLoad = { error("Nothing has been placed") })
        events.clear()
        onPrepareLaunch = { Placement(local) }
        launch.prepare(request.route, player, local)
        assertTrue(events.isEmpty())
        assertTrue(library.observed.isEmpty())
        assertEquals(fragment, docs.current?.decodeToString())

        val progress = "new progress"
        docs.current = progress.toByteArray()
        onPrepareLaunch = {
            assertEquals(listOf("capture:original"), events)
            assertEquals(md5Hex(progress.toByteArray()), library.observed.single().contentHash)
            Placement(local, sync = SyncResult(SyncOutcome.KeptBoth))
        }
        launch.prepare(request.route, player, local)
        assertEquals(progress, docs.current?.decodeToString())
    }

    @Test fun aPausedFolderGameCanBackUpAndResumeBeforeItHasARommOwner() = runBlocking {
        val local = game.copy(availability = Availability.LocalOnly)
        val current = request.copy(route = GameRoute(target.gameId, local, local), owner = local)
        val due = StorageRestoreDue.forRoute(rommRequest.route, "http://romm.test", player, "sav").copy(withoutSync = true)
        val store = SessionStore(MemoryPrefs()).apply { setRommOrigin(due.origin); markStorageSaveRestore(due) }
        docs.current = "folder save".toByteArray()
        val spot = SaveSpot("sav", "content://folder", "Game.sav")
        saves.noteStorageTorn(rommRequest.owner, player, spot)
        val flow = ServerSaveFlow(saves, plugins, { false }, storageRestoreDue = store::storageSaveRestore,
            clearStorageRestore = { assertTrue(store.clearStorageSaveRestore(it)) }, awaitLoad = { _, _ -> })
        flow.resumeStorageSync(current)
        assertNull(store.storageSaveRestore(current.route))
        assertEquals(listOf("local:original"), events)
        val backup = Files.walk(root.resolve("backups")).use { it.filter(Files::isRegularFile).toList().single() }
        assertEquals("folder save", Files.readString(backup))
        val relinked = rommRequest.owner.copy(remoteKey = "22")
        assertTrue(saves.changedSince(relinked.backendId, relinked, player, listOf(spot)).slots.isEmpty())
        docs.current = "progress after relink".toByteArray()
        assertEquals(1, saves.changedSince(relinked.backendId, relinked, player, listOf(spot)).slots.size)
    }

    @Test fun aFileThatChangesDuringTheNetworkRequestIsKeptAndTheLaunchRefuses() = runBlocking {
        docs.current = "current progress".toByteArray()
        onChoose = { docs.current = "newer outside progress".toByteArray() }
        assertTrue(runCatching { flow.perform(request, "chosen-id") }.exceptionOrNull() is SaveNotPlaced)
        assertEquals("newer outside progress", String(docs.current!!))
        assertTrue(events.contains("await-load:melonds:true"))
    }

    @Test fun offlineSyncAndChoiceValidationRefuseWithoutArmingFreshLoad() = runBlocking {
        docs.current = "current progress".toByteArray()
        onSync = { throw PluginException.Unavailable("offline") }
        assertNotNull(runCatching { flow.perform(request, "chosen-id") }.exceptionOrNull())
        assertTrue(awaiting.isEmpty())
        onSync = {}
        for (refusal in listOf(PluginException.Unavailable("hash mismatch"), PluginException.NotFound("slot changed"))) {
            onChoose = { throw refusal }
            assertNotNull(runCatching { flow.perform(request, "chosen-id") }.exceptionOrNull())
            assertTrue(awaiting.isEmpty())
        }
        assertEquals("current progress", String(docs.current!!))
        assertFalse(events.contains("place"))
    }

    @Test fun aDefinitiveCommitRefusalRestoresThePreviousFreshLoadMarker() = runBlocking {
        onCommit = { throw PluginException.SaveChoiceRefused("HTTP 409") }
        for (previous in listOf(false, true)) {
            awaiting["melonds"] = previous
            assertNotNull(runCatching { flow.perform(request, "chosen-id") }.exceptionOrNull())
            assertEquals(previous, awaiting["melonds"])
        }
        assertFalse(events.contains("place"))
    }

    @Test fun anUncertainUploadKeepsItsRecoveryMarker() = runBlocking {
        onCommit = { throw app.foldcade.romm.RommUnavailable("Response lost") }
        assertNotNull(runCatching { flow.perform(request, "chosen-id") }.exceptionOrNull())
        assertEquals(true, awaiting["melonds"])
    }

    @Test fun foreignCopiesCaptureProgressButDoNotReplaceThePlayerFileOrSetFreshLoad() = runBlocking {
        docs.current = "current progress".toByteArray()
        flow.perform(request, "chosen-id", SaveDestination("autosave", "argosy", "Steam Deck"))
        assertEquals(listOf("local:original", "capture:original", "sync:original", "copy:original:chosen-id:autosave:argosy"), events)
        assertEquals("current progress", String(docs.current!!))
    }

    @Test fun copyingIntoThePlayersOwnSlotAlsoPlacesAndMarksFreshLoad() = runBlocking {
        docs.current = "current progress".toByteArray()
        flow.perform(request, "chosen-id", SaveDestination("sav", "melonds", "This device"))
        assertEquals("chosen", String(docs.current!!))
        assertTrue(events.indexOf("await-load:melonds:true") < events.indexOf("commit"))
    }

    @Test fun archiveFormatsAreCheckedBeforePlayOrOwnSlotCopyCanCommit() = runBlocking {
        val archivePlayer = object : Player by player {
            override fun saveFolders(slot: String, romFileName: String, romHeader: ByteArray) = listOf(SaveFolderPart("", ""))
            override fun saveArchiveFilter(slot: String, game: GameFileReader) = object : SaveArchiveFilter {
                override val headerSize = 0
                override fun accepts(path: String, header: ByteArray) = path == "Game.sav"
            }
        }
        val archiveRequest = request.copy(player = archivePlayer)
        for (destination in listOf(null, SaveDestination("sav", "melonds", "This device"))) {
            events.clear()
            assertTrue(runCatching { flow.perform(archiveRequest, "raw-retroarch-save", destination) }
                .exceptionOrNull() is PluginException.SaveFormatMismatch)
            assertFalse(events.contains("commit"))
            assertFalse(events.contains("place"))
            assertTrue(awaiting.isEmpty())
            assertNull(docs.current)
        }
        // A server-to-server copy remains available without pretending it can load locally.
        events.clear()
        flow.perform(archiveRequest, "raw-retroarch-save", SaveDestination("autosave", "argosy", "Steam Deck"))
        assertTrue(events.any { it.startsWith("copy:") })
        assertTrue(awaiting.isEmpty())
    }

    @Test fun syncNowCapturesBeforeTheStrictSyncWithoutReplacingThePlayerFile() = runBlocking {
        docs.current = "current progress".toByteArray()
        flow.perform(request, null)
        assertEquals(listOf("local:original", "capture:original", "sync:original"), events)
        assertEquals("current progress", String(docs.current!!))
    }

    @Test fun heldProgressCanSyncAfterItsPlayerIsUninstalled() = runBlocking {
        flow.perform(request.copy(player = null), null)
        assertEquals(listOf("sync:original"), events)
        assertNull(docs.current)
    }

    @Test fun remotePlayAndOwnSlotCopyResolveByNameWithoutDownloadingOrCapturing() = runBlocking {
        val remoteGame = game.copy(availability = Availability.RemoteOnly)
        val remote = request.copy(route = GameRoute("original-tile", remoteGame, remoteGame), owner = remoteGame)
        flow.perform(remote, "chosen-id")
        assertEquals("chosen", String(docs.current!!))
        assertFalse(events.any { it.startsWith("local:") || it.startsWith("capture:") })
        assertTrue(events.contains("name:original"))
        events.clear()
        flow.perform(remote, "chosen-id", SaveDestination("sav", "melonds", "This device"))
        assertFalse(events.any { it.startsWith("local:") || it.startsWith("capture:") })
    }

    @Test fun remoteForeignCopiesAndWaitingSyncNeedNeitherTheRomNorItsFilename() = runBlocking {
        val remoteGame = game.copy(availability = Availability.RemoteOnly)
        val remote = request.copy(route = GameRoute("original-tile", remoteGame, remoteGame), owner = remoteGame)
        flow.perform(remote, "chosen-id", SaveDestination("autosave", "argosy", "Steam Deck"))
        flow.perform(remote, null)
        assertFalse(events.any { it.startsWith("local:") || it.startsWith("capture:") || it.startsWith("name:") })
        assertTrue(awaiting.isEmpty())
    }

    @Test fun aRemoteSaveThatNeedsRomContentsRefusesBeforeSyncOrPromotion() = runBlocking {
        val needsRom = object : Player by player {
            override fun saveFileName(slot: String, romFileName: String): String? = null
        }
        val remoteGame = game.copy(availability = Availability.RemoteOnly)
        val remote = request.copy(route = GameRoute("original-tile", remoteGame, remoteGame), owner = remoteGame, player = needsRom)
        assertTrue(runCatching { flow.perform(remote, "chosen-id") }.exceptionOrNull() is SaveNeedsDownload)
        assertEquals(listOf("name:original"), events)
        assertTrue(awaiting.isEmpty())
    }

    @Test fun edenSavesCanBeCopiedToAnotherSlotWithoutResolvingTheRemoteRom() = runBlocking {
        val eden = app.foldcade.plugins.eden.EdenPlayer().apply { bindSaveFolder("content://eden/tree/root") }
        val remoteGame = game.copy(platformId = eden.platformId, availability = Availability.RemoteOnly)
        val remote = request.copy(route = GameRoute("original-tile", remoteGame, remoteGame), owner = remoteGame, player = eden)
        flow.perform(remote, "chosen-id", SaveDestination("autosave", "argosy", "Steam Deck"))
        assertFalse(events.any { it.startsWith("local:") || it.startsWith("name:") })
        events.clear()
        assertTrue(runCatching { flow.perform(remote, "chosen-id", SaveDestination("savedata", "eden", "This device")) }.exceptionOrNull() is SaveNeedsDownload)
        assertEquals(listOf("name:original"), events)
    }

    private inner class Library : LibraryBackend {
        override val id = "server"
        override val displayName = "Server"
        var chosenSlot = "sav"
        val observed = mutableListOf<ObservedSlot>()
        val backups = mutableListOf<ObservedSlot>()
        override suspend fun connect() = Unit
        override suspend fun disconnect() = Unit
        override suspend fun listPlatforms(): List<ListedPlatform> = emptyList()
        override suspend fun listGames(platformId: String, query: GameQuery) = GamePage(emptyList(), null)
        override suspend fun fileName(game: Game): String { events += "name:${game.remoteKey}"; return "Game.nds" }
        override suspend fun ensureLocal(game: Game): LaunchTarget { events += "local:${game.remoteKey}"; return LaunchTarget.ContentUri("content://rom") }
        override suspend fun saves(game: Game) = SaveSet(id, emptyList())
        override suspend fun prepareLaunch(game: Game, player: Player) =
            onPrepareLaunch?.invoke() ?: error("Must not use launch sync to capture")
        override suspend fun reconcile(game: Game, player: Player, observed: ObservedSaves): SyncResult {
            events += "capture:${game.remoteKey}"; this.observed += observed.slots; return SyncResult(SyncOutcome.Queued)
        }
        override suspend fun keepAsBackups(game: Game, player: Player, observed: ObservedSaves): List<String> = observed.slots.map { slot ->
            assertEquals(slot.contentHash, md5Hex(Files.readAllBytes(java.nio.file.Paths.get(java.net.URI(slot.contentUri!!)))))
            backups += slot
            "backup-${backups.size}"
        }
        override suspend fun syncServerSaves(game: Game, player: Player?): SyncResult { events += "sync:${game.remoteKey}"; onSync(); return SyncResult(SyncOutcome.Unchanged) }
        override suspend fun playServerSave(game: Game, player: Player, saveId: String, beforeCommit: () -> Unit): List<PlacedSave> {
            events += "choose:${game.remoteKey}:$saveId"; onChoose(); if (!player.canPlaceSave(chosenSlot, "chosen".toByteArray())) throw PluginException.SaveFormatMismatch(); beforeCommit(); events += "commit"; onCommit(); return placed()
        }
        override suspend fun copyServerSave(game: Game, saveId: String, toSlot: String, toEmulator: String?, player: Player?, beforeCommit: () -> Unit): List<PlacedSave> {
            events += "copy:${game.remoteKey}:$saveId:$toSlot:$toEmulator"; onChoose()
            if (toSlot != "sav") return emptyList()
            if (player?.canPlaceSave(toSlot, "chosen".toByteArray()) == false) throw PluginException.SaveFormatMismatch()
            beforeCommit(); events += "commit"; onCommit(); return placed()
        }
        private fun placed() = listOf(PlacedSave(chosenSlot, "content://chosen", md5Hex("chosen".toByteArray())))
    }

    private inner class Documents : SaveDocuments {
        var current: ByteArray? = null
        var readable = true
        var folderReadable = true
        override fun displayName(uri: String) = "Game.nds"
        override fun find(folderUri: String, name: String) = "content://current".takeIf { current != null }
        override fun create(folderUri: String, name: String) = "content://current"
        override fun read(uri: String) = if (uri == "content://chosen") "chosen".toByteArray() else current.takeIf { readable }
        override fun write(uri: String, bytes: ByteArray) { events += "place"; current = bytes }
        override fun delete(uri: String): Boolean { current = null; return true }
        override fun list(folderUri: String, name: String) = children(folderUri, name)?.map { SaveEntry(it.name, it.uri, it.isFolder) }
        override fun children(folderUri: String, path: String): List<SaveChild>? = if (!folderReadable) null else if (current == null) emptyList() else listOf(SaveChild("Game.sav", "content://current", false, current!!.size.toLong()))
    }
}
