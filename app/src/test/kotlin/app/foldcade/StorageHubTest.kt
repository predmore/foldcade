package app.foldcade

import app.foldcade.api.plugin.MemoryCredentialStore
import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.ObservedSlot
import app.foldcade.host.PluginHost
import app.foldcade.language.Effect
import app.foldcade.language.FaceMap
import app.foldcade.language.HostScreen
import app.foldcade.language.LaunchableApp
import app.foldcade.language.Meaning
import app.foldcade.language.SaveStatus
import app.foldcade.language.SaveIncident
import app.foldcade.language.Evidence
import app.foldcade.language.EvidenceKind
import app.foldcade.language.IncidentKind
import app.foldcade.language.StorageArt
import app.foldcade.language.StorageCopy
import app.foldcade.language.StorageCost
import app.foldcade.language.StorageItem
import app.foldcade.language.StorageKind
import app.foldcade.language.StoragePage
import app.foldcade.language.StorageSegmentKind
import app.foldcade.language.StorageStatus
import app.foldcade.language.StorageTab
import app.foldcade.language.StorageVolume
import app.foldcade.language.storageDeleteIds
import app.foldcade.language.storageHints
import app.foldcade.language.storageSegments
import app.foldcade.language.usedBytes
import app.foldcade.plugins.romm.RommStorageSlot
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageHubTest {
    @Test fun aDiscoveredPlayerIsAnAppBeforeAndAfterHomePublishesItsCatalog() {
        val shell = ShellController(SessionStore(MemoryPrefs()), PluginHost(Dispatchers.Unconfined, MemoryCredentialStore()))
        val moonlight = LaunchableApp("app.foldcade.moonlight.debug", "Foldcade Moonlight (Debug)", systemGame = true)
        val game = LaunchableApp("test.game", "A game", systemGame = true)
        val players = setOf(moonlight.packageName)
        assertFalse(shell.storageAndroidGame(moonlight, players))
        assertTrue(shell.storageAndroidGame(game, players))
        shell.setInstalledApps(listOf(moonlight, game), players)
        assertFalse(shell.storageAndroidGame(moonlight))
        assertTrue(shell.storageAndroidGame(game))
    }

    @Test fun localSizesArriveTogetherBeforeDownloadsAndSavePreparationFinish() = runBlocking {
        val savesReady = CompletableDeferred<Unit>()
        val foldersReady = CompletableDeferred<Unit>()
        val downloadsReady = CompletableDeferred<Unit>()
        val estimatesVisible = CompletableDeferred<Unit>()
        val localVisible = CompletableDeferred<Unit>()
        val gamesSettled = CompletableDeferred<Unit>()
        val appsSettled = CompletableDeferred<Unit>()
        val foldcadeSettled = CompletableDeferred<Unit>()
        val estimate = provisionalRommRow(Path.of("/cache"), "32", "Romm", 800, StorageVolume.Internal)
        val local = listOf("local-1", "local-2").map { item(it).copy(kind = StorageKind.LocalGame) }
        var page = StoragePage()
        val scan = launch {
            scanStorageTabs(StorageTab.Foldcade, { savesReady.await() },
                games = {
                    scanStorageGames(
                        localGames = { foldersReady.await(); local.map(::StorageTarget) },
                        otherGames = { report ->
                            report(listOf(StorageTarget(estimate)), false)
                            downloadsReady.await()
                            report(listOf(StorageTarget(estimate.copy(measuring = false))), true)
                        },
                        report = { targets, complete ->
                            page = page.measure(StorageTab.Games, targets.map(StorageTarget::item), complete)
                            if (page.rows.any { it.kind == StorageKind.LocalGame }) localVisible.complete(Unit)
                            else estimatesVisible.complete(Unit)
                            if (complete) gamesSettled.complete(Unit)
                        },
                    )
                },
                apps = {
                    page = page.measure(StorageTab.Apps, emptyList())
                    appsSettled.complete(Unit)
                },
                saves = { page = page.measure(StorageTab.Saves, emptyList()) },
                foldcade = {
                    page = page.measure(StorageTab.Foldcade, emptyList())
                    foldcadeSettled.complete(Unit)
                },
                failed = { _, failure -> throw failure },
            )
        }
        withTimeout(2_000) {
            estimatesVisible.await()
            appsSettled.await()
            foldcadeSettled.await()
            assertEquals(setOf(StorageTab.Games, StorageTab.Saves), page.loading)
            assertTrue(page.rows.single().measuring)
            foldersReady.complete(Unit)
            localVisible.await()
            assertEquals(listOf(estimate) + local, page.rows)
            assertTrue(page.measuring)
            downloadsReady.complete(Unit)
            gamesSettled.await()
            assertEquals(setOf(StorageTab.Saves), page.loading)
            savesReady.complete(Unit)
            scan.join()
        }
        assertTrue(page.loading.isEmpty())
    }

    @Test fun firstFramePutsUnknownSizesLastAndNeverOffersToCheckAnEstimate() = runBlocking {
        val root = Path.of("/cache")
        val unknown = provisionalRommRow(root, "1", "A unknown", null, StorageVolume.Internal)
        val zero = provisionalRommRow(root, "2", "B known", 0, StorageVolume.Internal)
        val large = provisionalRommRow(root, "3", "C known", 500, StorageVolume.Internal)
        val page = StoragePage().measure(StorageTab.Games, listOf(unknown, zero, large), complete = false)
        assertEquals(listOf(large, zero), page.rows)
        val unreadable = unknown.copy(measuring = false)
        assertEquals(listOf(large, zero, unreadable), page.measure(StorageTab.Games, listOf(unreadable, zero, large)).rows)
        assertTrue(page.rows.none { it.deletable || it.checkAll })
        assertTrue(storageDeleteIds(page).isEmpty())
        assertTrue(storageHints(page, FaceMap.standard()).none { it.label == StorageCopy.check || it.label == StorageCopy.checkAll })
        val attempt = deleteStorageRows(setOf(large.id), mapOf(large.id to StorageTarget(large) { throw AssertionError("Unsettled") }))
        assertEquals(setOf(large.id), attempt.failures.keys)
    }

    @Test fun aDiskEstimatePreservesOnlyTheOnlyCopyChecksThatWereAlreadyConfirmed() {
        val estimate = provisionalRommRow(Path.of("/cache"), "4", "Game", 500, StorageVolume.Internal)
        val confirmed = estimate.copy(measuring = false, status = StorageStatus.OnlyCopy, cost = StorageCost.OnlyCopy)
        val onRomm = confirmed.copy(status = StorageStatus.OnRomm, cost = StorageCost.RommGame)
        fun rescan(row: StorageItem): StoragePage = StoragePage()
            .measure(StorageTab.Games, listOf(row)).check(setOf(row.id))
            .measure(StorageTab.Games, listOf(estimate), complete = false)
            .measure(StorageTab.Games, listOf(confirmed))
        assertEquals(setOf(confirmed.id), rescan(confirmed).checked)
        assertTrue(rescan(onRomm).checked.isEmpty())
        val partial = StoragePage().measure(StorageTab.Games, listOf(confirmed))
            .measure(StorageTab.Games, listOf(onRomm), complete = false).check(setOf(onRomm.id))
            .measure(StorageTab.Games, listOf(estimate), complete = false)
        assertNull(partial.focused?.costLine)
        assertTrue(partial.measure(StorageTab.Games, listOf(confirmed)).checked.isEmpty())
    }

    @Test fun filesystemCapacityLeavesRoomForUncategorizedFilesOnTheThor() {
        // On the test Thor, Android reported a rounded 1 TB and the same available bytes.
        val capacity = storageFilesystemCapacity(1_011_219_808_256, 920_453_324_800)!!
        val apps = StorageItem("android:apps", StorageKind.App, "Apps", 73_217_669_120, StorageVolume.Internal, StorageArt.App("test.apps"))
        val games = item("games").copy(sizeBytes = 7_552_882_055, bytesByVolume = mapOf(StorageVolume.Internal to 7_552_882_055))
        val page = StoragePage(capacity = mapOf(StorageVolume.Internal to capacity))
            .measure(StorageTab.Apps, listOf(apps)).measure(StorageTab.Games, listOf(games))
        val strip = storageSegments(page).single()
        assertEquals(90_766_483_456L, strip.usedBytes)
        assertEquals(apps.sizeBytes, strip.segments.single { it.kind == StorageSegmentKind.Apps }.bytes)
        assertEquals(9_995_932_281L, strip.segments.single { it.kind == StorageSegmentKind.Other }.bytes)
        assertNull(storageFilesystemCapacity(0, 0))
    }

    @Test fun storageGameLocksDistinguishPlayingFromPaused() {
        val store = SessionStore(MemoryPrefs())
        val shell = ShellController(store, PluginHost(Dispatchers.Unconfined, MemoryCredentialStore()))
        val game = "lib:romm:123"
        assertNull(shell.storageGameLock(game))
        shell.running = setOf(game)
        store.place(Panel.Top, ExternalApp(game))
        assertEquals(StorageStatus.Playing, shell.storageGameLock(game))
        store.update { it.home(Panel.Top) }
        assertEquals(StorageStatus.Paused, shell.storageGameLock(game))
    }

    @Test fun touchHoldWorksOnThePanelWithoutControllerFocus() {
        var time = 0L
        val shell = ShellController(SessionStore(MemoryPrefs()), PluginHost(Dispatchers.Unconfined, MemoryCredentialStore()), nowMillis = { time })
        shell.openStoragePage(StorageTab.Games)
        shell.updateStorage { it.measure(StorageTab.Games, listOf(item("happy"))) }
        shell.registerInputWindow(HostScreen.Bottom, "bottom")
        shell.inputFocus("bottom", false)
        assertNull(shell.onMeaning(Meaning.ActivateBottom, HostScreen.Bottom))
        assertNull(shell.model.deleteHold)
        shell.touchStorageDelete(true, HostScreen.Bottom)
        assertTrue(shell.model.deleteHold!!.touch)
        time = 400L
        assertNull(shell.tickRecovery())
        assertTrue(shell.model.deleteProgress in 0.01f..0.99f)
        shell.touchStorageDelete(false, HostScreen.Bottom, canceled = true)
        assertNull(shell.model.deleteHold)
        assertEquals(1, shell.model.deleteShake)

        shell.touchStorageDelete(true, HostScreen.Bottom)
        assertNull(shell.releaseMeaning(Meaning.ActivateBottom, "bottom"))
        time += 800L
        assertEquals(Effect.DeleteStorage(setOf("happy")), shell.tickRecovery())
        assertNull(shell.touchStorageDelete(false, HostScreen.Bottom))
    }

    @Test fun onlyACompletedHoldAuthorizesTheRowsFromThatTab() {
        var time = 0L
        val shell = ShellController(SessionStore(MemoryPrefs()), PluginHost(Dispatchers.Unconfined, MemoryCredentialStore()), nowMillis = { time })
        shell.openStoragePage(StorageTab.Games)
        shell.updateStorage { it.measure(StorageTab.Games, listOf(item("happy"))) }
        assertNull(shell.onMeaning(Meaning.ActivateBottom, HostScreen.Bottom))
        assertNotNull(shell.model.deleteHold)
        time = 300
        assertNull(shell.tickRecovery())
        assertTrue(shell.model.deleteProgress in 0.01f..0.99f)
        assertNull(shell.releaseMeaning(Meaning.ActivateBottom))
        assertEquals(1, shell.model.deleteShake)
        assertNull(shell.model.deleteHold)
        shell.onMeaning(Meaning.ActivateBottom, HostScreen.Bottom)
        time += 800L
        assertEquals(Effect.DeleteStorage(setOf("happy")), shell.tickRecovery())
        assertTrue(shell.model.storage!!.deleting)
        assertNull(shell.tickRecovery())
    }

    @Test fun refusalAndPartialProgressDoNotStopOtherRows() = runBlocking {
        val targets = listOf(
            StorageTarget(item("one")) { StorageRemoval.Removed(120) },
            StorageTarget(item("two")) { StorageRemoval.Refused(StorageCopy.playing, 20) },
            StorageTarget(item("three").copy(status = StorageStatus.ReadOnly)) { error("must never run") },
            StorageTarget(item("four")) { throw IOException() },
        ).associateBy { it.item.id }
        val result = deleteStorageRows(targets.keys, targets)
        assertEquals(setOf("one"), result.removed)
        assertEquals(setOf("two", "three", "four"), result.failures.keys)
        assertEquals(140L, result.bytes)
        assertEquals("Freed 140 B · Couldn’t delete 3: two is playing", result.message)
    }

    @Test fun aCommittedRemovalThatLeftFilesLeavesTheListAndCountsTheFiles() = runBlocking {
        val beta = item("Fx448 Beta").copy(kind = StorageKind.LocalGame)
        val next = item("next")
        val targets = listOf(
            StorageTarget(beta) { StorageRemoval.Refused(StorageCopy.localRemovalLeftovers, 8_400_000, leftFiles = 1) },
            StorageTarget(next),
        ).associateBy { it.item.id }
        val result = deleteStorageRows(setOf(beta.id), targets)
        // The game is gone: it leaves the list, isn't checked again, and its remaining file is a Removal leftover.
        assertEquals(setOf(beta.id), result.removed)
        assertTrue(result.failures.isEmpty())
        assertEquals("Freed 8.4 MB · Couldn’t delete 1 file: Fx448 Beta · What’s left is in Removal leftovers on the Foldcade\u00A0tab.",
            result.message)
        assertEquals("Freed 8.4 MB · Couldn’t delete 2 files: Fx448 Beta · x",
            deleteStorageRows(setOf(beta.id), mapOf(beta.id to StorageTarget(beta) { StorageRemoval.Refused("x", 8_400_000, leftFiles = 2) })).message)

        // As after a full delete, focus moves on to the next row.
        val page = StoragePage(tab = StorageTab.Games).measure(StorageTab.Games, listOf(beta, next)).copy(focus = beta.id).check(setOf(beta.id))
        val after = page.copy(deleting = true).measure(StorageTab.Games, listOf(next)).let { it.check(it.checked + result.failures.keys) }
        assertEquals(next.id, after.focus)
        assertTrue(after.checked.isEmpty())
    }

    @Test fun anUnprotectedSaveCannotBeDeletedWithAValidWorkingHash() {
        val slots = listOf(RommStorageSlot("sav", "identical", 8, "player", true))
        val working = mapOf("sav" to "identical")
        val protected = SaveStatus.Protected(1, 2)
        for (status in listOf(SaveStatus.NothingYet, SaveStatus.NotSyncing())) {
            assertEquals(StorageStatus.SaveNeedsAttention, storageSaveRefusal(status, null, false, slots, working))
        }
        assertEquals(StorageStatus.NotOnRommYet, storageSaveRefusal(SaveStatus.Waiting(1), null, false, slots, working))
        assertNull(storageSaveRefusal(protected, null, false, slots, working))
        assertEquals(StorageStatus.Playing, storageSaveRefusal(protected, StorageStatus.Playing, false, slots, working))
        assertEquals(StorageStatus.StillSyncing, storageSaveRefusal(protected, null, false, slots, mapOf("sav" to "changed")))
        assertEquals(StorageStatus.StillSyncing, storageSaveRefusal(protected, null, false,
            slots + RommStorageSlot("other", "missing", 8, "player", true), working))
    }

    @Test fun aProtectedSaveWithAPendingReturnAsksThePlayerToWait() {
        val game = Game("romm", "4", "nintendo-ds", Availability.Cached, "Mario")
        val pending = storageSavePending(listOf(game), "melonDS", emptyList(), emptyList(), listOf(game))
        val slots = listOf(RommStorageSlot("sav", "identical", 8, "player", true))
        val status = storageSaveRefusal(SaveStatus.Protected(1, 2), null, pending, slots, mapOf("sav" to "identical"))
        val item = item("save").copy(kind = StorageKind.Saves, status = status, cost = StorageCost.Saves)
        assertEquals(StorageStatus.StillSyncing, status)
        assertEquals(StorageCopy.stillSyncing, item.lockedReason)
        assertFalse(item.opensSaves)
        assertFalse(item.deletable)
    }

    @Test fun theOpenEmulatorIsTheOneSelectedForTheGame() {
        val melon = app.foldcade.plugins.melonds.MelonDsPlayer()
        val duck = app.foldcade.plugins.duckstation.DuckStationPlayer()
        val packages = (melon.packageNames + duck.packageNames).toSet()
        assertEquals("melonDS", openStorageEmulator(melon, packages))
        assertEquals("DuckStation", openStorageEmulator(duck, packages))
        assertNull(openStorageEmulator(melon, duck.packageNames.toSet()))
    }

    @Test fun liveDeleteGuardsRefuseChangesBeforeAnyFileIsTouched() {
        val game = Game("romm", "4", "nintendo-ds", Availability.Cached, "Mario")
        val spot = SaveSpot("sav", "content://saves", "Mario.sav")
        val result = StorageWorking(spot, "same", emptyList())
        val slots = listOf(RommStorageSlot("sav", "same", 8, "player", true))
        val incident = SaveIncident("wrong-folder", IncidentKind.WrongFolder, "folder", "player", emptyList(),
            bound = null, live = null, evidence = Evidence(EvidenceKind.Config, "changed"), openedAtMillis = 1)
        val queued = StagedSaveCopy(game, "folder", "player", ObservedSlot("sav", "same", "player", "file:///staged"), null)

        fun refuse(pending: Boolean = false, epoch: Int = 1, live: StorageWorking = result, held: List<RommStorageSlot> = slots,
            reason: String = StorageCopy.stillSyncing,
        ) {
            val refusal = recheckStorageSaveAndRemove(SaveStatus.Protected(1, 2), 1, epoch, "player",
                held, listOf(result), listOf(live), null, pending) { error("Must refuse before touching files") }
            assertEquals(StorageRemoval.Refused(reason), refusal)
        }
        assertFalse(storageSavePending(listOf(game), "folder", emptyList(), emptyList(), emptyList()))
        refuse(pending = storageSavePending(listOf(game), "folder", listOf(incident), emptyList(), emptyList()))
        refuse(pending = storageSavePending(listOf(game), "folder", emptyList(), listOf(queued), emptyList()))
        refuse(pending = storageSavePending(listOf(game), "folder", emptyList(), emptyList(), listOf(game)))
        // An unreadable return names no game, so it does not block this one.
        assertFalse(storageSavePending(listOf(game), "folder", emptyList(), emptyList(), listOf(null)))
        refuse(epoch = 2, reason = StorageCopy.gameChanged)
        refuse(live = result.copy(hash = "changed"), reason = StorageCopy.unknownFiles)
        refuse(held = slots.map { it.copy(emulator = "other") }, reason = StorageCopy.gameChanged)
    }

    @Test fun aFreshFilterObjectForTheSameFilesStillDeletes() {
        // EX players build a new filter object every time a spot resolves; the files and bytes decide.
        fun filter() = object : app.foldcade.api.plugin.SaveArchiveFilter {
            override val headerSize = 0
            override fun accepts(path: String, header: ByteArray) = path.endsWith(".srm")
        }
        val measured = StorageWorking(SaveSpot("sav", "content://saves", "Pair.srm", filter = filter()), "same", emptyList())
        val live = measured.copy(spot = measured.spot.copy(filter = filter()))
        assertTrue(measured != live)
        val slots = listOf(RommStorageSlot("sav", "same", 8, "player", true))
        val result = recheckStorageSaveAndRemove(SaveStatus.Protected(1, 2), 1, 1, "player",
            slots, listOf(measured), listOf(live), null, pending = false) { StorageRemoval.Removed(8) }
        assertEquals(StorageRemoval.Removed(8), result)
        assertFalse(sameStorageWorking(listOf(measured), listOf(live.copy(hash = "changed"))))
    }

    @Test fun aFoldedLocalGameRequiresACompletedRommListingToHaveAnotherCopy() {
        val local = Game("local-folder", "content://folder/Mario", "nintendo-ds", Availability.LocalOnly, "Mario")
        val romm = local.copy(backendId = "romm", remoteKey = "8", availability = Availability.RemoteOnly)
        val games = listOf(local to "same:mario", romm to "same:mario")
        assertTrue(listedRommTiles(games, emptySet()).isEmpty())
        assertTrue(listedRommTiles(games, setOf("9")).isEmpty())
        assertEquals(setOf("same:mario"), listedRommTiles(games, setOf("8")))
    }

    @Test fun deletingAnOwnCopyRequiresItsRommMatchToStillBeListed() {
        assertEquals(StorageStatus.ServerUnavailable.reason, storageLocalCopyRefusal(onRomm = true, stillOnRomm = null))
        assertEquals(StorageCopy.gameChanged, storageLocalCopyRefusal(onRomm = true, stillOnRomm = false))
        assertNull(storageLocalCopyRefusal(onRomm = true, stillOnRomm = true))
        assertNull(storageLocalCopyRefusal(onRomm = false, stillOnRomm = false))
        assertEquals(StorageCopy.gameChanged, storageLocalCopyRefusal(onRomm = false, stillOnRomm = true))
    }

    @Test fun heldDeleteFailureStillInvalidatesTheWorkingSaveAndReportsFreedBytes() = runBlocking {
        var destinationInvalidated = false
        val result = finishStorageSaveRemoval(null, StorageRemoval.Removed(48)) { destinationInvalidated = true }
        assertTrue(destinationInvalidated)
        assertEquals(StorageRemoval.Refused(StorageCopy.deleteFailed, 48), result)
    }

    @Test fun sharedWorkingDocumentsLockEveryRowThatNamesThem() {
        val rows = listOf("one", "two", "three").map {
            StorageTarget(item(it).copy(kind = StorageKind.Saves, cost = StorageCost.Saves))
        }
        val locked = lockSharedWorkingSaves(rows, listOf(setOf("one", "two"), setOf("three")))
        assertEquals(listOf(false, false, true), locked.map { it.item.deletable })
    }

    @Test fun storageCountsKnownSavePartsEvenWhenOtherWorkingFilesAreUnreadable() {
        val internal = StorageVolume.Internal
        val sd = StorageVolume.SdCard
        assertEquals(mapOf(sd to 18L), storageSaveBytes(listOf(internal to null), listOf(sd to 18L)))
        assertEquals(mapOf(internal to 40L, sd to 18L), storageSaveBytes(listOf(internal to 40L, sd to null), listOf(sd to 18L)))
        assertEquals(emptyMap<StorageVolume, Long>(), storageSaveBytes(listOf(sd to null), emptyList()))
    }

    @Test fun stoppedRestoredPlayerHoldsDoNotLockSavesWhileLiveAndUnconfirmedHoldsDo() {
        val running = RunningGames()
        running.restore(setOf("stopped", "uncertain", "closed"), closed = setOf("closed"))
        running.note(RunningGame("mario", "Mario", "nes", "live", null, Panel.Top, false, 100, null))
        assertEquals(setOf("live", "uncertain"), running.storageHoldingPackages { it in setOf("stopped", "live") })
        assertTrue(running.mayHold("stopped"))
        assertEquals(setOf("live", "uncertain", "stopped"), running.storageHoldingPackages { false })
    }

    /**
     * As on the Thor: Fantasy Life's download folder also holds a Peanuts build. The row's size is what a delete
     * frees, RomM's files, and the row knows another app's files stay.
     */
    @Test fun aDownloadsSizeCountsOnlyRommsFilesAndNotesAnotherAppsBuild() = runBlocking {
        val root = Files.createTempDirectory("storage-builds").toRealPath()
        try {
            val dir = Files.createDirectories(root.resolve("roms/35"))
            val version = Files.createDirectories(dir.resolve("f35"))
            Files.writeString(dir.resolve("rom.json"), """{"file_name":"Game.nsp","file_ids":[35]}""")
            Files.write(version.resolve("Game.nsp"), ByteArray(1_000))
            Files.writeString(version.resolve("Game.nsp.verified"), "{}")
            Files.write(version.resolve("Update.nsp.partial"), ByteArray(300))
            Files.write(version.resolve("Game.sav"), ByteArray(64))
            val build = Files.createDirectories(version.resolve("FANTASY LIFE i"))
            Files.write(build.resolve("FANTASY LIFE i.nup"), ByteArray(50_000))
            val walk: suspend (Path) -> List<StorageDiskFile> = { storageDiskFiles(it, root) }

            val files = storageDownloadFiles(dir, walk)
            assertEquals(setOf("rom.json", "Game.nsp", "Game.nsp.verified"), files.data.map { it.path.fileName.toString() }.toSet())
            assertEquals(listOf("Update.nsp.partial"), files.partials.map { it.path.fileName.toString() })
            assertTrue(files.others)
            assertTrue(hasDownloadFiles(dir))

            // A battery save is the game's own, which Saves covers: alone it isn't another app's file to mention.
            Files.walk(build).use { it.sorted(Comparator.reverseOrder()).forEach(Files::delete) }
            Files.writeString(dir.resolve(".nomedia"), "")
            assertFalse(storageDownloadFiles(dir, walk).others)

            // A folder holding only another app's build isn't a download.
            val leftover = Files.createDirectories(root.resolve("roms/36/f36/Build"))
            Files.write(leftover.resolve("Game.nup"), ByteArray(10))
            assertFalse(hasDownloadFiles(root.resolve("roms/36")))
            assertTrue(storageDownloadFiles(root.resolve("roms/36"), walk).data.isEmpty())
        } finally {
            Files.walk(root).use { it.sorted(Comparator.reverseOrder()).forEach(Files::delete) }
        }
    }

    @Test fun diskReadAndWalkRefuseSymlinkedRomFoldersAndParents() = runBlocking {
        val root = Files.createTempDirectory("storage-links").toRealPath()
        try {
            val actual = Files.createDirectories(root.resolve("actual/1"))
            val bytes = Files.writeString(actual.resolve("rom.bin"), "keep")
            val roms = Files.createDirectory(root.resolve("roms"))
            val linked = Files.createSymbolicLink(roms.resolve("1"), actual)
            assertNull(StorageDiskFile.read(linked.resolve("rom.bin")))
            assertTrue(storageDiskFiles(linked, root).isEmpty())
            Files.delete(linked)
            Files.delete(roms)
            Files.createSymbolicLink(roms, actual.parent)
            val throughParent = roms.resolve("1")
            assertNull(StorageDiskFile.read(throughParent.resolve("rom.bin")))
            assertTrue(storageDiskFiles(throughParent, root).isEmpty())
            assertEquals("keep", Files.readString(bytes))
        } finally {
            Files.walk(root).use { it.sorted(Comparator.reverseOrder()).forEach(Files::delete) }
        }
    }

    @Test fun safStagingRejectsNamesAndroidWouldRewrite() {
        assertTrue(storageSafRenameKeepsCharacters("Game – 日本語 (Disc 2).cue"))
        for (character in "\"*/:<>?\\|" + (0..31).map(Int::toChar).joinToString("") + '\u007f') {
            assertFalse("FAT-invalid character " + character.code, storageSafRenameKeepsCharacters("Game$character X.cue"))
        }
        assertFalse(storageSafRenameKeepsCharacters("."))
        assertFalse(storageSafRenameKeepsCharacters(".."))
        assertFalse(storageSafRenameKeepsCharacters(""))
    }

    @Test fun holdingRenameRefusesOccupiedNamesAndRestoresChangedFiles() {
        val folder = Files.createTempDirectory("storage-hold").toRealPath()
        try {
            val original = Files.writeString(folder.resolve("Game.cue"), "original")
            val occupied = Files.writeString(folder.resolve("occupied"), "other")
            val disk = checkNotNull(StorageDiskFile.read(original))
            assertNull(disk.rename(occupied.fileName.toString()))
            assertEquals("original", Files.readString(original))
            assertEquals("other", Files.readString(occupied))

            val held = checkNotNull(disk.rename(".foldcade-remove-test-Game.cue"))
            assertFalse(Files.exists(original))
            Files.writeString(original, "replacement")
            assertFalse(held.restoreTo(original))
            assertEquals("replacement", Files.readString(original))
            assertEquals("original", Files.readString(held.path))

            Files.delete(original)
            Files.writeString(held.path, "changed while staged")
            assertFalse(StorageDiskFile.read(held.path) == held)
            assertTrue(held.restoreTo(original))
            assertEquals("changed while staged", Files.readString(original))
            assertFalse(Files.exists(held.path))
        } finally {
            Files.walk(folder).use { it.sorted(Comparator.reverseOrder()).forEach(Files::delete) }
        }
    }

    @Test fun noSpaceSurvivesTheDownloadExceptionWrapper() {
        assertTrue(noSpace(IllegalStateException("download failed", IOException("write failed: No space left on device"))))
    }

    private fun item(id: String) = StorageItem(id, StorageKind.RommGame, id, 120, StorageVolume.Internal,
        StorageArt.Game(id), status = StorageStatus.OnRomm, cost = StorageCost.RommGame)
}
