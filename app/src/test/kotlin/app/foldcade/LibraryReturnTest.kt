package app.foldcade

import app.foldcade.plugins.gbads.DsApp
import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.LaunchRequest
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.api.plugin.MemoryCredentialStore
import app.foldcade.api.plugin.Player
import app.foldcade.api.plugin.PlayerIntent
import app.foldcade.api.plugin.SaveDeclaration
import app.foldcade.api.plugin.SaveFolderSearch
import app.foldcade.api.plugin.StartDisplay
import app.foldcade.host.PluginHost
import app.foldcade.language.Copy
import app.foldcade.language.Evidence
import app.foldcade.language.DialogButton
import app.foldcade.language.HostScreen
import app.foldcade.language.PEANUTS_SAVE_RECOVERY
import app.foldcade.language.EvidenceKind
import app.foldcade.language.FolderRef
import app.foldcade.language.LocationFact
import app.foldcade.language.OffDeviceFact
import app.foldcade.language.SavePickerCopy
import app.foldcade.language.SavePickerTarget
import app.foldcade.language.SaveStatus
import app.foldcade.language.SpotIssue
import app.foldcade.language.homeGameId
import app.foldcade.language.needsAttention
import app.foldcade.localfolder.LocalFolderEntry
import app.foldcade.plugins.explus.ExPlusPlayer
import app.foldcade.plugins.ppsspp.PpssppEntry
import app.foldcade.plugins.ppsspp.PpssppPlayer
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipFile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.assertSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.json.JSONObject
import org.junit.Test

class LibraryReturnTest {
    @Test fun unfinishedReturnWaitsForItsPlayerToExitBeforeReading() = runBlocking {
        val gba = app.foldcade.plugins.gbads.GbaDsEntry().players.first { it.platformId == "game-boy-advance" }
        val other = app.foldcade.plugins.explus.ExPlusEntry().players.first { it.platformId == gba.platformId }
        val game = Game("romm", "11", gba.platformId, Availability.Cached, "Game")
        for ((from, to) in listOf(other to gba, gba to other, gba to gba, other to other)) {
            val pending = LibraryReturn("romm", game, from, unprotectedSession = from == to)
            val store = SessionStore(MemoryPrefs())
            store.setPendingSaveReturn(pending.storeKey, pending.encode())
            val blocked = runCatching {
                finishPendingSwitchSave(to, pending, running = { it == from.packageNames.last() }) {
                    error("Read a live save")
                }
            }.exceptionOrNull() as PendingSaveRead
            val dialog = blocked.dialog(HostScreen.Bottom)
            assertEquals(if (from == gba) DsApp.Gba.stillOpen else "${from.displayName} is still open. Close ${from.displayName}, then try again.", dialog.body)
            assertEquals(from != to, DialogButton.PlayWithoutSyncing in dialog.buttons)
            assertEquals(DialogButton.NotNow, dialog.buttons[dialog.safeIndex])
            assertEquals(pending.encode(), store.pendingSaveReturn(pending.storeKey))
            var reads = 0
            finishPendingSwitchSave(to, pending, running = { false }) { reads++; true }
            finishPendingSwitchSave(to, pending.copy(sessionEndedAtMillis = 123L), running = { error("Already ended") }) {
                assertEquals(123L, it.sessionEndedAtMillis)
                reads++
                true
            }
            assertEquals(2, reads)
        }
    }

    @Test fun anOpenHokkaidoIsNeverBypassedFromSwap2() = runBlocking {
        val hokkaido = app.foldcade.plugins.hokkaido.HokkaidoEntry().players.first()
        val swap2 = app.foldcade.plugins.swap2native.Swap2NativeEntry().players.first()
        val game = Game("romm", "12", "switch-2", Availability.Cached, "Game")
        val pending = LibraryReturn("romm", game, hokkaido)
        val blocked = runCatching {
            finishPendingSwitchSave(swap2, pending, running = { it in hokkaido.packageNames }) { error("Read a live save") }
        }.exceptionOrNull() as PendingSaveRead
        assertEquals(false, DialogButton.PlayWithoutSyncing in blocked.dialog(HostScreen.Bottom).buttons)
    }

    @Test fun dualScreenBypassesSurviveRestartWithoutClearingTheUnreadBattery() = runBlocking {
        val choices = app.foldcade.plugins.emulators.EmulatorsEntry().players +
            app.foldcade.plugins.retroarch.RetroArchEntry().players + app.foldcade.plugins.explus.ExPlusEntry().players +
            app.foldcade.plugins.duckstation.DuckStationEntry().players
        for (ds in app.foldcade.plugins.gbads.GbaDsEntry().players + app.foldcade.plugins.gbads.RetroDsEntry().players) {
            val owner = Game("romm", "11", ds.platformId, Availability.Cached, "Game")
            val prefs = MemoryPrefs()
            val store = SessionStore(prefs)
            val original = LibraryReturn("romm", owner, ds, sessionStartedAtMillis = 1L)
            assertEquals("romm\u000011", original.storeKey)
            store.setPendingSaveReturn(original.storeKey, original.encode())
            val players = choices.filter { it.platformId == owner.platformId }
            assertTrue(players.any { it.supportsSaveSync(owner) })
            if (ds.app == DsApp.Gba) assertTrue(players.any { !it.supportsSaveSync(owner) })
            for (next in players) {
                val syncCapable = next.supportsSaveSync(owner)
                assertTrue(next.independentReturn(owner, syncing = false))
                assertEquals(!syncCapable, next.independentReturn(owner, syncing = true))
                if (syncCapable) {
                    val blocked = runCatching { finishPendingSwitchSave(next, original, running = { false }) { false } }.exceptionOrNull()
                    assertTrue(blocked is PendingSaveRead && blocked.incompatible && ds.app.menu in blocked.detail.orEmpty())
                    val dialog = (blocked as PendingSaveRead).dialog(HostScreen.Bottom)
                    assertEquals("Finish syncing your save", dialog.title)
                    assertEquals(listOf(DialogButton.PlayWithoutSyncing, DialogButton.NotNow), dialog.buttons)
                    assertEquals(DialogButton.NotNow, dialog.buttons[dialog.safeIndex])
                    val reason = "${ds.displayName} is still open."
                    val busy = runCatching { finishPendingSwitchSave(next, original, running = { false }) { throw HokkaidoNotPlaced(reason) } }.exceptionOrNull()
                    assertEquals(reason, (busy as UnresolvedSaveNotPlaced).detail)
                }
                val link = FirstLinkSession("stop", "https://example.org")
                val bypass = LibraryReturn("romm", owner, next, unprotectedSession = syncCapable,
                    preserveAsBackup = syncCapable, firstLink = link.takeIf { syncCapable }, sessionStartedAtMillis = 2L)
                store.setPendingSaveReturn(bypass.storeKey, bypass.encode())
                assertEquals(2, store.pendingSaveReturns().size)
                val restarted = SessionStore(prefs)
                assertTrue(restarted.pendingBypassReturns("romm\u00001").isEmpty())
                val recovered = checkNotNull(decodeLibraryReturn(restarted.pendingBypassReturns(original.storeKey).single()) { next })
                assertEquals(bypass.storeKey, recovered.copy(sessionStartedAtMillis = 3L).storeKey)
                assertEquals(bypass.firstLink, recovered.firstLink)
                assertEquals(bypass.preserveAsBackup, recovered.preserveAsBackup)
                val unread = runCatching { finishPendingSwitchSave(next, recovered, running = { false }) { false } }.exceptionOrNull()
                assertTrue(unread is PendingSaveRead && unread.incompatible && "last ${next.displayName} save" in unread.detail.orEmpty())
                assertFalse(reconcilePendingSaveReturn(restarted, recovered, {}) { false })
                assertEquals(original.encode(), restarted.pendingSaveReturn(original.storeKey))
                assertTrue(reconcilePendingSaveReturn(restarted, recovered, {}) { true })
                assertEquals(listOf(original.encode()), restarted.pendingSaveReturns())
            }
            assertTrue(reconcilePendingSaveReturn(store, original, {}) { true })
            assertTrue(store.pendingSaveReturns().isEmpty())
        }
    }

    @Test fun legacyAndMissingBypassPlayersOnlyClearTheirOwnRecords() = runBlocking {
        val gbaDs = app.foldcade.plugins.gbads.GbaDsEntry().players.first()
        val owner = Game("romm", "11", gbaDs.platformId, Availability.Cached, "Game")
        val store = SessionStore(MemoryPrefs())
        val other = app.foldcade.plugins.explus.ExPlusEntry().players.first { it.platformId == owner.platformId }
        val bypass = LibraryReturn("romm", owner, other, unprotectedSession = true)
        val legacy = JSONObject(bypass.encode()).apply { remove("bypassId") }.toString()
        val primary = LibraryReturn("romm", owner, gbaDs)
        assertEquals(primary.storeKey, decodeLibraryReturn(legacy) { other }!!.storeKey)
        store.setPendingSaveReturn(primary.storeKey, primary.encode())
        store.setPendingSaveReturn(bypass.storeKey, bypass.encode())
        recoverLostReturns(store, { id -> gbaDs.takeIf { id == it.id } }) { _, _ -> null }
        assertEquals(listOf(primary.encode()), store.pendingSaveReturns())
    }

    @Test fun gbaDsRequiresTheSameLiveFileOnReturn() {
        val gba = app.foldcade.plugins.gbads.GbaDsEntry().players.first()
        val owner = Game("romm", "11", gba.platformId, Availability.Cached, "Test")
        val stored = SaveSpot("gbads", treeUri("test", "primary:Games"), "Test.sav")
        val pending = LibraryReturn("romm", owner, gba, listOf(stored), "content://roms/Test.gba")
        var live: SaveSpot? = stored
        var exists = true
        val docs = object : SaveDocuments by shelf().docs {
            override fun children(folderUri: String, path: String) =
                if (exists && folderUri == stored.folderUri) listOf(SaveChild(stored.fileName, "file", false, 1)) else emptyList()
            override fun read(uri: String) = byteArrayOf(1)
        }
        lateinit var saves: PlayerSaves
        saves = PlayerSaves(docs, Marks(), Files.createTempDirectory("return-backups"),
            Files.createTempDirectory("return-handover"), dsIdle = {}, dsSpot = { _, uri, check ->
                val original = (check as DsCheck.Return).original
                assertEquals(pending.targetUri, uri)
                val fresh = live ?: throw SaveNotPlaced()
                saves.dsSessionSave(original, folderDocumentId(fresh.folderUri), fresh.fileName) ?: fresh
            })
        assertEquals(listOf(stored), returnSpots(saves, pending))
        for (changed in listOf(stored.copy(folderUri = treeUri("test", "primary:New")), stored.copy(fileName = "Test.srm"))) {
            live = changed
            exists = true
            assertEquals(listOf(stored), returnSpots(saves, pending))
            exists = false
            val error = assertThrows(HokkaidoNotPlaced::class.java) { returnSpots(saves, pending) }
            assertTrue("Games" in error.detail && "Test.sav" in error.detail)
            val empty = stored.copy(emptyAtLaunch = true)
            val restarted = checkNotNull(decodeLibraryReturn(pending.copy(spots = listOf(empty)).encode()) { gba })
            assertEquals(listOf(empty), returnSpots(saves, restarted))
            assertNull(saves.readSpot(empty, strict = true))
            exists = true
            assertNotNull(saves.readSpot(returnSpots(saves, restarted).single(), strict = true))
        }
        live = null
        assertThrows(SaveNotPlaced::class.java) { returnSpots(saves, pending) }
    }

    @Test fun pokeDaisyReadsTheLaunchFolderEvenIfTheNewFolderIsMissing() {
        val spot = SaveSpot("pokedaisy", treeUri("test", "primary:Games"), "Test.sav")
        var exists = true
        val docs = object : SaveDocuments by shelf().docs {
            override fun children(folderUri: String, path: String) =
                if (exists && folderUri == spot.folderUri) listOf(SaveChild(spot.fileName, "file", false, 1)) else emptyList()
            override fun read(uri: String) = byteArrayOf(1)
        }
        val saves = PlayerSaves(docs, Marks(), Files.createTempDirectory("old-backups"),
            Files.createTempDirectory("old-handover"), dsIdle = {})
        assertEquals(spot, saves.heldSessionSave(spot))
        exists = false
        val error = assertThrows(HokkaidoNotPlaced::class.java) { saves.heldSessionSave(spot) }
        assertTrue("PokeDaisy" in error.detail && "Settings › Library › Folders" in error.detail && "Test.sav" in error.detail)
        val empty = spot.copy(emptyAtLaunch = true)
        assertEquals(empty, saves.heldSessionSave(empty))
    }

    @Test fun emptyAtLaunchDoesNotExcuseAnUnreadableOriginalFolder() {
        val spot = SaveSpot("gbads", treeUri("test", "primary:Games"), "Test.sav", emptyAtLaunch = true)
        val docs = object : SaveDocuments by shelf().docs {
            override fun children(folderUri: String, path: String): List<SaveChild>? = null
        }
        val saves = PlayerSaves(docs, Marks(), Files.createTempDirectory("old-backups"),
            Files.createTempDirectory("old-handover"), dsIdle = {})
        assertThrows(HokkaidoNotPlaced::class.java) { saves.dsSessionSave(spot, "primary:New", "Test.sav") }
    }

    @Test fun unreadableReturnRetainsItsReasonForTheNextPlayer() = runBlocking {
        val pending = LibraryReturn("romm", game, player)
        val store = SessionStore(MemoryPrefs())
        var detail: String? = null
        val done = reconcilePendingSaveReturn(store, pending, { detail = it.detail }) {
            throw UnresolvedSaveNotPlaced(detail = "Unavailable folder")
        }
        assertFalse(done)
        assertEquals("Unavailable folder", detail)
        assertNotNull(store.pendingSaveReturn(pending.storeKey))
    }

    @Test fun switchingPlayersWaitsForTheOriginalSaveEvenIfItsFolderIsOffline() = runBlocking {
        val peanuts = app.foldcade.plugins.recomp.RecompEntry().players
            .filterIsInstance<app.foldcade.plugins.recomp.PeanutsRecompPlayer>().single()
        val eden = app.foldcade.plugins.eden.EdenPlayer()
        val owner = Game("romm", "35", "switch", Availability.Cached, "Fantasy Life i")
        val duo = app.foldcade.plugins.eden.EdenPlayer(duo = true)
        for ((from, to) in listOf<Pair<Player, Player>>(peanuts to eden, eden to peanuts, eden to duo, duo to eden)) {
            val previous = LibraryReturn("romm", owner, from)
            val error = runCatching { finishPendingSwitchSave(to, previous, running = { false }) { false } }.exceptionOrNull()
            assertTrue(error is UnresolvedSaveNotPlaced && error.incompatible)
            val dialog = (error as PendingSaveRead).dialog(HostScreen.Bottom)
            assertEquals(DialogButton.NotNow, dialog.buttons[dialog.safeIndex])
            assertTrue(DialogButton.PlayWithoutSyncing in dialog.buttons)
            if (from == peanuts) {
                assertEquals(PEANUTS_SAVE_RECOVERY, dialog.body)
                assertEquals(listOf(DialogButton.OpenPeanuts, DialogButton.PlayWithoutSyncing, DialogButton.NotNow), dialog.buttons)
            } else assertEquals("Open Fantasy Life i in ${from.displayName} and close it so Foldcade can finish its save.", dialog.body)
            assertTrue(to.independentReturn(owner, syncing = false))
            val store = SessionStore(MemoryPrefs())
            store.setPendingSaveReturn(previous.storeKey, previous.encode())
            val bypass = LibraryReturn("romm", owner, to, unprotectedSession = true, preserveAsBackup = true)
            store.setPendingSaveReturn(bypass.storeKey, bypass.encode())
            assertEquals(2, store.pendingSaveReturns().size)
            assertTrue(reconcilePendingSaveReturn(store, bypass, {}) { true })
            assertEquals(listOf(previous.encode()), store.pendingSaveReturns())
            var read = false
            finishPendingSwitchSave(to, previous, running = { false }) { read = it == previous; true }
            assertTrue(read)
        }
    }

    @Test fun switchingBetweenEdensNeverReadsAnOpenGame() = runBlocking {
        val eden = app.foldcade.plugins.eden.EdenPlayer()
        val duo = app.foldcade.plugins.eden.EdenPlayer(duo = true)
        val owner = Game("romm", "35", "switch", Availability.Cached, "Fantasy Life i")
        for ((from, to) in listOf(eden to duo, duo to eden)) {
            val pending = LibraryReturn("romm", owner, from)
            val blocked = runCatching {
                finishPendingSwitchSave(to, pending, running = { it in from.packageNames }) { error("Read a live save") }
            }.exceptionOrNull() as PendingSaveRead
            val dialog = blocked.dialog(HostScreen.Bottom)
            assertEquals("${from.displayName} is still open. Close ${from.displayName}, then try again.", dialog.body)
            assertEquals(listOf(DialogButton.PlayWithoutSyncing, DialogButton.NotNow), dialog.buttons)
            assertEquals(DialogButton.NotNow, dialog.buttons[dialog.safeIndex])
        }
    }

    @Test fun switchingPspPlayersReadsTheOriginalReturnBeforeReusingTheSharedSlot() = runBlocking {
        val players = PpssppEntry().players.associateBy { it.id }
        val stock = players.getValue(PpssppPlayer.STOCK_ID)
        val duo = players.getValue(PpssppPlayer.DUO_ID)
        val game = Game("romm", "49", "psp", Availability.Cached, "PSP game")
        for ((from, to) in listOf(stock to duo, duo to stock)) {
            val store = SessionStore(MemoryPrefs())
            val original = LibraryReturn("romm", game, from)
            store.setPendingSaveReturn(original.storeKey, original.encode())
            val pending = requireNotNull(decodeReturnForLaunch(original.encode(), to, players::get))
            assertEquals(from.id, pending.player.id)
            val open = runCatching {
                finishPendingSwitchSave(to, pending, running = { it in from.packageNames }) { error("Read a live save") }
            }.exceptionOrNull() as PendingSaveRead
            assertEquals("${from.displayName} is still open. Close ${from.displayName}, then try again.", open.detail)
            val offline = runCatching {
                finishPendingSwitchSave(to, pending, running = { false }) { false }
            }.exceptionOrNull() as PendingSaveRead
            val dialog = offline.dialog(HostScreen.Bottom)
            assertEquals(listOf(DialogButton.PlayWithoutSyncing, DialogButton.NotNow), dialog.buttons)
            assertEquals(DialogButton.NotNow, dialog.buttons[dialog.safeIndex])
            assertTrue(to.independentReturn(game, syncing = false))
            val bypass = LibraryReturn("romm", game, to, unprotectedSession = true, preserveAsBackup = true)
            store.setPendingSaveReturn(bypass.storeKey, bypass.encode())
            assertTrue(reconcilePendingSaveReturn(store, bypass, {}) { true })
            assertEquals(listOf(original.encode()), store.pendingSaveReturns())
            finishPendingSwitchSave(to, pending, running = { false }) { previous ->
                reconcilePendingSaveReturn(store, previous, {}) { it.player.id == from.id }
            }
            assertTrue(store.pendingSaveReturns().isEmpty())
        }
    }

    @Test fun unreadableReturnsOnlyBlockPlayersThatRequireThePreviousSave() {
        val psp = PpssppEntry().players.single { it.id == PpssppPlayer.STOCK_ID }
        val game = Game("romm", "49", psp.platformId, Availability.Cached, "PSP game")
        val stored = LibraryReturn("romm", game, psp).encode()
        assertEquals(psp.id, decodeReturnForLaunch(stored, psp) { psp }?.player?.id)
        assertNull(decodeReturnForLaunch(stored, psp) { null })
        assertNull(decodeReturnForLaunch("broken", psp) { psp })

        val guarded = listOf(
            app.foldcade.plugins.eden.EdenPlayer(), app.foldcade.plugins.eden.EdenPlayer(duo = true),
            app.foldcade.plugins.hokkaido.HokkaidoPlayer(), app.foldcade.plugins.swap2native.Swap2NativePlayer(),
            app.foldcade.plugins.gbads.GbaDsEntry().players.first(),
            app.foldcade.plugins.recomp.RecompEntry().players.filterIsInstance<app.foldcade.plugins.recomp.PeanutsRecompPlayer>().single(),
        )
        for (player in guarded) {
            assertTrue(player.id, runCatching { decodeReturnForLaunch(stored, player) { null } }.exceptionOrNull() is SaveNotPlaced)
            assertTrue(player.id, runCatching { decodeReturnForLaunch("broken", player) { player } }.exceptionOrNull() is SaveNotPlaced)
        }
    }

    @Test fun differentPlayersSharingAPs2CardMustFinishTheStoredReturnBeforeSwitching() = runBlocking {
        fun emulator(name: String) = object : Player by player {
            override val id = name
            override val displayName = name
            override val packageNames = listOf("test.$name")
            override fun saveDeclarations(game: Game) = listOf(SaveDeclaration("card1", "content://$name"))
        }
        val first = emulator("first")
        val second = emulator("second")
        val store = SessionStore(MemoryPrefs())
        val key = "${game.backendId}\u0000${game.remoteKey}"
        for ((from, to) in listOf(first to second, second to first)) {
            val pending = LibraryReturn(game.backendId, game, from)
            store.setPendingSaveReturn(key, pending.encode())
            val record = requireNotNull(store.pendingSaveReturn(key))
            val previous = requireNotNull(decodeLibraryReturn(record) { id -> from.takeIf { it.id == id } })
            finishPendingSwitchSave(emulator(from.id), previous, running = { false }) { error("An ordinary same-player launch can continue") }
            val failure = runCatching { finishPendingSwitchSave(to, previous, running = { false }) { false } }.exceptionOrNull()
            val dialog = (failure as PendingSaveRead).dialog(HostScreen.Bottom)
            assertEquals("Open ${game.label} in ${from.displayName} and close it so Foldcade can finish its save.", dialog.body)
            assertEquals(listOf(DialogButton.PlayWithoutSyncing, DialogButton.NotNow), dialog.buttons)
            assertTrue(to.independentReturn(game, syncing = false))
            val bypass = LibraryReturn(game.backendId, game, to, unprotectedSession = true, preserveAsBackup = true)
            store.setPendingSaveReturn(bypass.storeKey, bypass.encode())
            assertEquals(2, store.pendingSaveReturns().size)
            assertTrue(reconcilePendingSaveReturn(store, bypass, {}) { true })
            assertEquals(record, store.pendingSaveReturn(key))
            var read = false
            finishPendingSwitchSave(to, previous, running = { false }) { read = it.player === from; true }
            assertTrue(read)
        }
    }

    @Test fun hokkaidoAndSwap2FinishEachOthersPendingReturnFirst() = runBlocking {
        // They share one RomM slot, so a return either left behind must be read before the other plays.
        val hokkaido = app.foldcade.plugins.hokkaido.HokkaidoPlayer()
        val swap2 = app.foldcade.plugins.swap2native.Swap2NativePlayer()
        val owner = Game("romm", "66", "switch-2", Availability.Cached, "Fire Emblem")
        for ((from, to) in listOf<Pair<Player, Player>>(hokkaido to swap2, swap2 to hokkaido)) {
            val previous = LibraryReturn("romm", owner, from)
            val failure = runCatching { finishPendingSwitchSave(to, previous, running = { false }) { false } }.exceptionOrNull()
            assertTrue(failure is UnresolvedSaveNotPlaced && failure.incompatible)
            if (to == swap2) {
                assertEquals(app.foldcade.language.HokkaidoCopy.unavailable, serverSaveFailure(failure!!))
                val busy = HokkaidoNotPlaced("Close the game before syncing saves.")
                assertSame(busy, runCatching { finishPendingSwitchSave(to, previous, running = { false }) { throw busy } }.exceptionOrNull())
            }
            var read = false
            finishPendingSwitchSave(to, previous, running = { false }) { read = it == previous; true }
            assertTrue(read)
        }
    }

    @Test fun anOlderPluginWithoutSwap2DoesNotBlockItsLaunches() {
        fun state(vararg saves: String) = app.foldcade.language.parseDeviceState("app.foldcade.thor", mapOf("ok" to true,
            "root" to "granted", "device" to "ayn-thor", "capabilities" to arrayOf("saves"), "saveRoots" to arrayOf("android-data"), "savePackages" to arrayOf(*saves)))
        assertFalse(swap2BridgeExpected(false, null))
        // Not answered yet: wait for it, as Hokkaido does.
        assertTrue(swap2BridgeExpected(true, null))
        assertTrue(swap2BridgeExpected(true, state("com.swap2native", "com.flycast.emulator")))
        // Foldcade Thor 0.16 links the data tree for Flycast but doesn't offer Swap2-Native: play as unlinked.
        assertFalse(swap2BridgeExpected(true, state("com.flycast.emulator")))
        // Root denied hides every package; that must still block rather than play unsynced.
        assertTrue(swap2BridgeExpected(true, app.foldcade.language.parseDeviceState("app.foldcade.thor",
            mapOf("ok" to true, "root" to "denied", "device" to "ayn-thor"))))
    }

    private val game = Game("romm", "37", "playstation-2", Availability.Cached, "NFSU2")
    private val player = object : Player {
        override val id = "armsx2"
        override val displayName = "ARMSX2"
        override val platformId = "playstation-2"
        override val packageNames = emptyList<String>()
        override val needsLocalFile = true
        override val startDisplay = StartDisplay.PickerChoice
        override val occupiesBothDisplays = false
        override val requiresImportedGame = false
        override fun saveDeclarations(game: Game) = emptyList<SaveDeclaration>()
        override fun launchIntent(request: LaunchRequest): PlayerIntent = error("unused")
    }

    @Test(timeout = 10_000) fun startupLaunchWaitsForThePreviousProcessReadBack() = runBlocking {
        val prefs = MemoryPrefs()
        val key = "romm\u000037"
        val pending = LibraryReturn("romm", game, player, sessionStartedAtMillis = 123L)
        SessionStore(prefs).setPendingSaveReturn(key, pending.encode())
        val store = SessionStore(prefs)
        val bindings = CompletableDeferred<Unit>()
        val preparation = SavePreparationReadiness(bindings)
        val cached = preparation.beginReport()
        val reading = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val launch = async {
            preparation.await()
            assertTrue(store.pendingSaveReturns().isEmpty())
        }
        preparation.startRecovery(this) {
            recoverLostReturns(store, { player }) { lost, stored ->
                assertEquals(pending.encode(), stored)
                launch {
                    reconcilePendingSaveReturn(store, lost, { error("unexpected spot failure") }) {
                        assertEquals(123L, it.sessionStartedAtMillis)
                        reading.complete(Unit)
                        finish.await()
                        true
                    }
                }
            }
        }
        bindings.complete(Unit)
        reading.await()
        cached.complete(Unit)
        yield()
        assertFalse(preparation.ready)
        assertFalse(launch.isCompleted)
        finish.complete(Unit)
        launch.await()
    }

    @Test(timeout = 10_000) fun failedStartupReadBackLeavesTheRecordWithoutBlockingLaunch() = runBlocking {
        val store = SessionStore(MemoryPrefs())
        val key = "romm\u000037"
        store.setPendingSaveReturn(key, LibraryReturn("romm", game, player).encode())
        val preparation = SavePreparationReadiness(CompletableDeferred(Unit))
        preparation.startRecovery(this) {
            recoverLostReturns(store, { player }) { lost, _ ->
                launch {
                    reconcilePendingSaveReturn(store, lost, { error("unexpected spot failure") }) { false }
                }
            }
        }
        preparation.await()
        val retained = checkNotNull(decodeLibraryReturn(checkNotNull(store.pendingSaveReturn(key))) { player })
        assertTrue(retained.sessionEndedAtMillis != null)
    }

    @Test(timeout = 10_000) fun aStartupReadBackThatThrowsKeepsTheRecordAndDoesNotBlockLaunch() = runBlocking {
        val store = SessionStore(MemoryPrefs())
        val key = "romm\u000037"
        val stored = LibraryReturn("romm", game, player).encode()
        store.setPendingSaveReturn(key, stored)
        val preparation = SavePreparationReadiness(CompletableDeferred(Unit))
        // A documents provider or disk failure inside the read-back, not a false result.
        preparation.startRecovery(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Unconfined)) {
            error("provider failed")
        }
        preparation.await()
        assertEquals(stored, store.pendingSaveReturn(key))
    }

    @Test
    fun aReturnUsesAFreshLookAndKeepsTheStoredOneWhenThatLookFindsNothing() {
        val docs = object : SaveDocuments {
            override fun displayName(uri: String) = "game.iso"
            override fun find(folderUri: String, name: String): String? = null
            override fun create(folderUri: String, name: String): String? = null
            override fun read(uri: String): ByteArray? = null
            override fun write(uri: String, bytes: ByteArray) = Unit
            override fun delete(uri: String) = false
        }
        val saves = PlayerSaves(docs, Marks(), Files.createTempDirectory("return-backups"), Files.createTempDirectory("return-handover"))
        val stored = SaveSpot("card1", "content://tree", "game.zip", search = SaveFolderSearch("memcards/card", "SLUS-21065"))
        val pending = LibraryReturn("romm", game, player, listOf(stored), "content://roms/game.iso")
        assertEquals(listOf(stored), returnSpots(saves, pending))
        val finding = object : Player by player {
            override fun saveDeclarations(game: Game) = listOf(SaveDeclaration("card1", "content://tree"))
            override fun findSaveFolders(
                slot: String,
                game: app.foldcade.api.plugin.GameFileReader,
                folder: app.foldcade.api.plugin.SaveFolderAccess,
                forLaunch: Boolean,
            ): SaveFolderSearch? {
                check(!forLaunch)
                check(folder.write("memcards/card/note", byteArrayOf(1)).not())
                return SaveFolderSearch("memcards/mcd001.ps2", "SLUS-21065")
            }
        }
        val fresh = returnSpots(saves, pending.copy(player = finding))
        assertEquals("memcards/mcd001.ps2", fresh.single().search?.parent)
    }

    @Test
    fun aPlayerWithoutASearchKeepsTheSpotsStoredAtLaunch() {
        var asked = false
        val plain = object : Player by player {
            override fun saveDeclarations(game: Game): List<SaveDeclaration> {
                asked = true
                return listOf(SaveDeclaration("sav", "content://other"))
            }

            override fun saveFileName(slot: String, romFileName: String) = "changed.sav"
        }
        val stored = SaveSpot("sav", "content://tree", "Tetris.sav")
        val pending = LibraryReturn("romm", game, plain, listOf(stored), "content://roms/game.nds")
        assertEquals(listOf(stored), returnSpots(shelf(), pending))
        assertFalse(asked)
    }

    @Test
    fun anEmptyLaunchForOtherPlayersDoesNotDiscoverNewSpotsOnReturn() {
        val plain = object : Player by player {
            override fun saveDeclarations(game: Game): List<SaveDeclaration> = error("must keep the empty launch spots")
        }
        val pending = LibraryReturn("romm", game, plain, emptyList(), "content://roms/game.nds")
        assertEquals(emptyList<SaveSpot>(), returnSpots(shelf(), pending))
    }

    @Test
    fun aThrowOnTheWayBackKeepsTheSpotsStoredAtLaunch() {
        val throwing = object : Player by player {
            override fun saveDeclarations(game: Game) = listOf(SaveDeclaration("card1", "content://tree"))
            override fun findSaveFolders(
                slot: String,
                game: app.foldcade.api.plugin.GameFileReader,
                folder: app.foldcade.api.plugin.SaveFolderAccess,
                forLaunch: Boolean,
            ): SaveFolderSearch? = error("no card")
        }
        val stored = SaveSpot("card1", "content://tree", "game.zip", search = SaveFolderSearch("memcards/card", "SLUS-21065"))
        val pending = LibraryReturn("romm", game, throwing, listOf(stored), "content://roms/game.iso")
        assertEquals(listOf(stored), returnSpots(shelf(), pending))
    }

    @Test fun baselineAndUnprotectedChoiceSurviveProcessDeath() {
        val root = app.foldcade.language.FolderRef("primary:saves", "saves")
        val baseline = app.foldcade.language.ProbeSnapshot(100, 1, "emulator", listOf(app.foldcade.language.RootReading(root, true, emptyList(), "hash", true, true, null)))
        val pending = LibraryReturn("romm", game, player, emptyList(), "content://roms/game.iso", baseline, true, preserveAsBackup = true,
            sessionStartedAtMillis = 150, sessionEndedAtMillis = 5_150)
        val restored = decodeLibraryReturn(pending.encode()) { player }!!
        assertEquals(baseline, restored.baseline)
        assertEquals(true, restored.unprotectedSession)
        assertEquals(true, restored.preserveAsBackup)
        assertEquals(true, restored.startedByFoldcade)
        assertEquals(150L, restored.sessionStartedAtMillis)
        assertEquals(5_150L, restored.sessionEndedAtMillis)
        assertFalse(decodeLibraryReturn(pending.copy(startedByFoldcade = false).encode()) { player }!!.startedByFoldcade)
        assertEquals(pending.targetUri, restored.targetUri)
        val old = org.json.JSONObject(pending.encode()).apply { remove("baseline"); remove("unprotectedSession"); remove("preserveAsBackup"); remove("startedByFoldcade"); remove("sessionStartedAtMillis"); remove("sessionEndedAtMillis") }
        val legacy = decodeLibraryReturn(old.toString()) { player }!!
        val corrupt = org.json.JSONObject(pending.encode()).put("baseline", org.json.JSONObject().put("atMillis", 50))
        assertEquals(null, decodeLibraryReturn(corrupt.toString()) { player }!!.baseline)
        assertEquals(null, legacy.baseline)
        assertFalse(legacy.unprotectedSession)
        assertFalse(legacy.preserveAsBackup)
        assertFalse(legacy.startedByFoldcade)
        val oldOptOut = org.json.JSONObject(pending.encode()).apply { remove("preserveAsBackup") }
        assertEquals(true, decodeLibraryReturn(oldOptOut.toString()) { player }!!.preserveAsBackup)
    }

    @Test fun sharedFilesRetainTheReadableUriInsteadOfTheLaunchPath() {
        val shared = LaunchTarget.SharedFile("/sdcard/roms/game.iso", "content://readable/game.iso")
        assertEquals("content://readable/game.iso", shared.saveReadUri())
        assertEquals("content://readable/game.iso", LaunchTarget.ContentUri(shared.saveReadUri()!!).saveReadUri())
    }

    @Test fun anOptedOutSessionStillReadsReachableSpotsOnReturn() {
        val plain = object : Player by player {
            override fun saveDeclarations(game: Game) = listOf(SaveDeclaration("sav", "content://saves"))
            override fun saveFileName(slot: String, romFileName: String) = "game.sav"
        }
        val pending = LibraryReturn("romm", game, plain, emptyList(), "content://roms/game.iso", unprotectedSession = true)
        assertEquals("game.sav", returnSpots(shelf(), pending).single().fileName)
    }

    @Test fun aPersistedBatteryReturnHandsOverTheSaveAndClockWithoutSaveStates() {
        val returning = BatteryReturn("game.sav", "game.rtc", "game.0A.gqs")

        assertTrue(JSONObject(returning.encoded).getJSONArray("spots").getJSONObject(0).getBoolean("requiresFilter"))
        assertEquals(setOf("game.sav", "game.rtc"), returning.archiveEntries(returning.encoded))
    }

    @Test fun anOlderBatteryReturnDoesNotHandOverAnotherGamesFilesFromTheSameFolder() {
        val returning = BatteryReturn("game.sav", "other.sav", "other.rtc", "other/saves/work/auto.sav")
        val old = JSONObject(returning.encoded).apply {
            getJSONArray("spots").getJSONObject(0).remove("requiresFilter")
        }.toString()

        assertEquals(setOf("game.sav"), returning.archiveEntries(old))
    }

    @Test fun aBatteryReturnWithNoFilterToRestoreRefusesToReadTheFolderAndCanRetry() {
        val returning = BatteryReturn("game.sav", "other.sav")
        val restored = returning.decode(returning.encoded)

        returning.romName = null
        assertThrows(SaveNotPlaced::class.java) { returnSpots(returning.saves, restored) }
        assertTrue(returning.saves.changedSince(restored.libraryId, restored.game, restored.player, restored.spots).slots.isEmpty())
        assertTrue(returning.read.isEmpty())

        returning.romName = "other.gbc"
        assertThrows(SaveNotPlaced::class.java) { returnSpots(returning.saves, restored) }
        returning.romName = "game.gbc"
        assertEquals(setOf("game.sav"), returning.archiveEntries(restored.encode()))
    }

    @Test fun aRecoveredPspReturnWithAnUnreadableGameKeepsItsRecordAndShowsTheProblem() = runBlocking {
        val store = SessionStore(MemoryPrefs())
        val host = PluginHost(Dispatchers.Unconfined, MemoryCredentialStore()).apply { register(LocalFolderEntry()) }
        val ppsspp = PpssppEntry().also(host::register).players.single { it.id == "ppsspp.psp" } as PpssppPlayer
        val folder = "content://psp/tree/saves"
        ppsspp.bindSaveFolder(folder)
        val shell = ShellController(store, host)
        shell.setInstalledApps(emptyList(), ppsspp.packageNames.toSet(), ppsspp.packageNames.toSet())
        val game = Game("romm", "49", ppsspp.platformId, Availability.Cached, "PSP game")
        shell.ingestLibrary("romm", listOf(GridEntry(game.remoteKey, game.label, "", game.platformId, null, true, game)), emptyList())
        val id = homeGameId(game.backendId, game.remoteKey)
        val root = FolderRef("primary:PSP", "PSP")
        shell.setSaveProtection(mapOf(ppsspp.saveFolderId() to LocationFact.Verified(root, Evidence(EvidenceKind.SessionWrite, "saved here"), 50)), emptyList())
        shell.noteSaveReachable(game, ppsspp.id, true)
        shell.setSaveDestination(game, OffDeviceFact.OnRomm(100))
        assertEquals(SaveStatus.Protected(100, 50), shell.saveHealthOf(id))

        val saves = shelf()
        val spot = SaveSpot(PpssppPlayer.SLOT, folder, "game.zip", search = SaveFolderSearch("SAVEDATA", "ULUS12345"))
        val pending = LibraryReturn("romm", game, ppsspp, listOf(spot), "content://sd/game.iso", sessionEndedAtMillis = 200)
        val key = "romm\u000049"
        val encoded = pending.encode()
        store.setPendingSaveReturn(key, encoded)
        val restored = checkNotNull(decodeLibraryReturn(store.pendingSaveReturns().single(), host::player))
        assertTrue(restored.spots.single().missingFilter)
        assertFalse(reconcilePendingSaveReturn(store, restored, unreachable = {
            shell.noteSaveReachable(restored.game, restored.player.id, false, it)
        }) {
            returnSpots(saves, it)
            error("An unreadable return must stop before handing over files")
        })

        assertEquals(200L, decodeLibraryReturn(store.pendingSaveReturns().single(), host::player)?.sessionEndedAtMillis)
        val health = shell.saveHealthOf(id)
        assertTrue(health.needsAttention)
        assertEquals(SpotIssue.Unreadable, (health as SaveStatus.NotSyncing).spot)
        val picker = shell.savePickerHealth(SavePickerTarget(id, game.backendId, game.remoteKey, ppsspp.id, 1))
        assertEquals(health, picker)
        assertEquals(Copy.savesNotSyncing, SavePickerCopy.header(picker))
        assertTrue(SavePickerCopy.explanation(picker).contains("original game file"))
    }

    @Test fun closingARecoveredExPlusTaskHandsOverOnlyItsGamesBatteryFiles() = runBlocking {
        val store = SessionStore(MemoryPrefs())
        val returning = BatteryReturn("game.sav", "game.rtc", "game.0A.gqs", "other.sav")
        store.setPendingSaveReturn("romm\u000038", returning.encoded)
        reconcileClosedPlayerReturns("unrelated", store, returning::playerById) {
            error("Close must only reconcile the closed player's returns")
        }
        assertEquals(listOf(returning.encoded), store.pendingSaveReturns())
        var archive = emptySet<String>()
        reconcileClosedPlayerReturns("com.explusalpha.GbcEmu", store, returning::playerById) { pending ->
            assertTrue(pending.spots.single().missingFilter)
            reconcilePendingSaveReturn(store, pending, unreachable = { error("The game is reachable") }) {
                archive = returning.archiveEntries(it)
                true
            }
        }
        assertEquals(setOf("game.sav", "game.rtc"), archive)
        assertTrue(store.pendingSaveReturns().isEmpty())
    }

    @Test fun busyFolderCardStaysPendingUntilTheNextQuietRead() = runBlocking {
        val store = SessionStore(MemoryPrefs())
        val game = Game("romm", "37", "gamecube", Availability.Cached, "Card test")
        val pending = LibraryReturn("romm", game, app.foldcade.plugins.dolphin.DolphinPlayer())
        var published = 0
        suspend fun read(settled: Boolean) = reconcilePendingSaveReturn(store, pending, { error("reachable") }) {
            if (returnSettlement(strict = true, settled) == ReturnSettlement.BusyCard) return@reconcilePendingSaveReturn false
            published++
            true
        }
        assertFalse(read(false))
        assertEquals(0, published)
        assertEquals(1, store.pendingSaveReturns().size)
        assertTrue(read(true))
        assertEquals(1, published)
        assertTrue(store.pendingSaveReturns().isEmpty())
        assertEquals(ReturnSettlement.BestEffort, returnSettlement(strict = false, settled = false))
    }

    @Test fun anOlderReturnThatWaitedForTheLockLeavesANewerLaunchsRecord() = runBlocking {
        val store = SessionStore(MemoryPrefs())
        val returning = BatteryReturn("game.sav")
        val old = decodeLibraryReturn(returning.encoded, returning::playerById)!!.copy(sessionStartedAtMillis = 1_000L)
        val newer = old.copy(sessionStartedAtMillis = 9_000L)
        // The newer launch stored its record before the older return got saveFlow.
        store.setPendingSaveReturn("romm\u000038", newer.encode())
        assertFalse(reconcilePendingSaveReturn(store, old, unreachable = { error("The game is reachable") }) {
            error("The older return must not read back over the newer session")
        })
        assertEquals(listOf(newer.encode()), store.pendingSaveReturns())
    }

    @Test fun aReadBackKeepsTheRecordOfALaunchThatStartedMeanwhile() = runBlocking {
        val store = SessionStore(MemoryPrefs())
        val returning = BatteryReturn("game.sav")
        val old = decodeLibraryReturn(returning.encoded, returning::playerById)!!.copy(sessionStartedAtMillis = 1_000L)
        store.setPendingSaveReturn("romm\u000038", old.encode())
        val newer = old.copy(sessionStartedAtMillis = 9_000L, sessionEndedAtMillis = null)
        assertTrue(reconcilePendingSaveReturn(store, old, unreachable = { error("The game is reachable") }) {
            // The same game launches again while this return is still being read.
            store.setPendingSaveReturn("romm\u000038", newer.encode())
            true
        })
        assertEquals(listOf(newer.encode()), store.pendingSaveReturns())
        // Its own record, rewritten during the read-back (as Eden's backup-only path does), still clears.
        assertTrue(reconcilePendingSaveReturn(store, newer, unreachable = { error("The game is reachable") }) {
            store.setPendingSaveReturn("romm\u000038", it.copy(preserveAsBackup = true).encode())
            true
        })
        assertTrue(store.pendingSaveReturns().isEmpty())
    }

    private inner class BatteryReturn(vararg names: String) {
        private val root = "content://shared-saves"
        private val target = LaunchTarget.ContentUri("content://roms/game.gbc")
        private val player = ExPlusPlayer("gbc-emu", "GBC.emu", "com.explusalpha.GbcEmu", "GB", "game-boy-color").apply {
            bindSaveFolder(root)
        }
        private val game = Game("romm", "38", player.platformId, Availability.Cached, "Game")
        private val files = names.mapIndexed { index, name -> "$root/$name" to byteArrayOf((index + 1).toByte()) }.toMap()
        var romName: String? = "game.gbc"
        val read = mutableListOf<String>()
        val saves = shelf(object : SaveDocuments {
            override fun displayName(uri: String) = romName.takeIf { uri == target.uri }
            override fun find(folderUri: String, name: String) = error("Save names come from the folder listing")
            override fun create(folderUri: String, name: String) = error("Return must only read")
            override fun write(uri: String, bytes: ByteArray) = error("Return must only read")
            override fun delete(uri: String) = error("Return must only read")
            override fun read(uri: String): ByteArray? {
                read += uri
                return files[uri]
            }
            override fun children(folderUri: String, path: String): List<SaveChild>? =
                list(folderUri, path)?.filter { '/' !in it.path }?.map { SaveChild(it.path, it.uri, false, it.size) }
            override fun list(folderUri: String, name: String): List<SaveEntry>? =
                if (folderUri != root || name.isNotEmpty()) null
                else files.map { (uri, bytes) -> SaveEntry(uri.removePrefix("$root/"), uri, false, bytes.size.toLong()) }
        })
        val encoded = LibraryReturn("romm", game, player, saves.spots(player, game, target), target.uri).encode()

        fun playerById(id: String) = player.takeIf { it.id == id }

        fun decode(text: String) = checkNotNull(decodeLibraryReturn(text, ::playerById))

        fun archiveEntries(text: String): Set<String> = archiveEntries(decode(text))

        fun archiveEntries(pending: LibraryReturn): Set<String> {
            val spots = returnSpots(saves, pending)
            val observed = saves.changedSince(pending.libraryId, pending.game, pending.player, spots)
            val file = Path.of(URI(checkNotNull(observed.slots.single().contentUri))).toFile()
            return ZipFile(file).use { archive -> archive.entries().asSequence().map { it.name }.toSet() }
        }
    }

    private fun shelf(docs: SaveDocuments = object : SaveDocuments {
        override fun displayName(uri: String) = "game.iso"
        override fun find(folderUri: String, name: String): String? = null
        override fun create(folderUri: String, name: String): String? = null
        override fun read(uri: String): ByteArray? = null
        override fun write(uri: String, bytes: ByteArray) = Unit
        override fun delete(uri: String) = false
    }) = PlayerSaves(docs, Marks(), Files.createTempDirectory("return-backups"), Files.createTempDirectory("return-handover"))

    private class Marks : SaveMarks {
        override fun mark(key: String): String? = null
        override fun setMark(key: String, hash: String) = Unit
        override fun clearMark(key: String) = Unit
    }
}
