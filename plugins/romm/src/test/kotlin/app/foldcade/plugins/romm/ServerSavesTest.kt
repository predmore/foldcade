package app.foldcade.plugins.romm

import app.foldcade.api.plugin.*
import app.foldcade.romm.*
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class ServerSavesTest {
    @Test fun incompatiblePlayerFormatsRefuseBeforeArchivesPromotionAndCommitMarkers() = runBlocking {
        val old = add("old".toByteArray(), "sav", "melonds", at = 1)
        val chosen = add("raw other format".toByteArray(), "autosave", "retroarch", at = 2)
        val rejecting = object : Player by player {
            override fun canPlaceSave(slot: String, bytes: ByteArray): Boolean {
                assertEquals("sav", slot)
                assertArrayEquals("raw other format".toByteArray(), bytes)
                return false
            }
        }
        val library = library()
        assertTrue(runCatching { library.playServerSave(GAME, rejecting, chosen.id.toString()) { error("must not commit") } }
            .exceptionOrNull() is PluginException.SaveFormatMismatch)
        assertEquals(listOf("sync", "download:${chosen.id}"), events)
        assertEquals(listOf(old.id, chosen.id), server.map { it.id })
        events.clear()
        assertTrue(runCatching { library.copyServerSave(GAME, chosen.id.toString(), "sav", "melonds", rejecting) { error("must not commit") } }
            .exceptionOrNull() is PluginException.SaveFormatMismatch)
        assertEquals(listOf("sync", "download:${chosen.id}"), events)
        assertFalse(Files.exists(data.slotFile(ROM, "sav")))
    }
    private val root = Files.createTempDirectory("server-save-picker")
    private val data = RommData(root.resolve("data"), ORIGIN)
    private val ops = ScriptedOps()
    private val events = mutableListOf<String>()
    private val server = mutableListOf<RommSave>()
    private val bytes = mutableMapOf<Long, ByteArray>()
    private var nextId = 10L
    private var failAfterUpload = false
    private var pruneSlot = false
    private var token: String? = "rmm_test"
    private val player = object : Player {
        override val id = "melonds"
        override val displayName = "melonDS"
        override val platformId = "nintendo-ds"
        override val packageNames = emptyList<String>()
        override val needsLocalFile = true
        override val startDisplay = StartDisplay.Primary
        override val occupiesBothDisplays = true
        override val requiresImportedGame = false
        override fun saveDeclarations(game: Game) = listOf(SaveDeclaration("sav", "content://saves"))
        override fun launchIntent(request: LaunchRequest): PlayerIntent = error("unused")
    }

    init {
        ops.onListSaves = { rom, device -> assertEquals(ROM, rom); assertNotNull(device); server.toList() }
        ops.onDownloadSave = { save, _, path -> events += "download:${save.id}"; writeDurably(path, bytes.getValue(save.id)) }
        ops.onArchive = { save, _, hash, content ->
            assertEquals(rommSaveHash(content), hash)
            events += "archive:${save.id}"
            val kept = add(content, null, save.emulator, at = 0)
            server[server.indexOf(kept)] = kept.copy(fileName = "foldcade-kept-${java.util.UUID.randomUUID()}.${if (save.fileName.endsWith(".zip")) "zip" else "sav"}")
            kept.id
        }
        ops.onUploadSave = { rom, _, slot, emulator, _, hash, content ->
            assertEquals(ROM, rom)
            assertEquals(rommSaveHash(content), hash)
            events += "upload:$slot:$emulator"
            if (pruneSlot) server.removeAll { it.slot == slot }
            val save = add(content, slot, emulator, id = nextId++, at = 100 + nextId)
            if (failAfterUpload) throw RommUnavailable("Response was lost")
            save.id
        }
        syncNormally()
    }

    @After fun cleanup() { root.toFile().deleteRecursively() }

    @Test fun incidentCopiesAreVerifiedBackupsAndNeverChangeHeldBytesLedgerOrSlotHeads() = runBlocking {
        hold("RomM head")
        val ledger = data.ledger(ROM).slots()
        val heads = server.filter { it.slot != null }
        val library = library()
        for (body in listOf("live copy".toByteArray(), zip())) {
            val file = root.resolve("live.save")
            writeDurably(file, body)
            val observed = ObservedSaves(listOf(ObservedSlot("sav", md5File(file), player.id, file.toUri().toString())))
            val ids = library.keepAsBackups(GAME, player, observed)
            assertEquals(1, ids.size)
            val kept = server.single { it.id.toString() == ids.single() }
            assertNull(kept.slot)
            assertArrayEquals(body, bytes.getValue(kept.id))
            assertEquals(ids, library.keepAsBackups(GAME, player, observed))
            assertEquals(heads, server.filter { it.slot != null })
            assertEquals("RomM head", Files.readString(data.slotFile(ROM, "sav")))
            assertEquals(ledger, data.ledger(ROM).slots())
            assertEquals(emptyList<String>(), events.filter { it == "sync" || it.startsWith("upload:") })
            library.serverSaves(GAME, player)
            assertTrue(ids.single() in library.serverSaveBackups(GAME))
        }
        assertEquals(2, events.count { it.startsWith("archive:") })
    }

    @Test fun backupResponseLossRetriesWithoutDuplicatesAndUnverifiedIdsAreRefused() = runBlocking {
        hold("RomM head")
        val file = root.resolve("live.save")
        writeDurably(file, "live".toByteArray())
        val observed = ObservedSaves(listOf(ObservedSlot("sav", md5File(file), player.id, file.toUri().toString())))
        val archive = ops.onArchive
        ops.onArchive = { save, device, hash, content -> archive(save, device, hash, content); throw RommUnavailable("lost response") }
        val library = library()
        assertNotNull(runCatching { library.keepAsBackups(GAME, player, observed) }.exceptionOrNull())
        ops.onArchive = { _, _, _, _ -> error("Must reuse verified archive") }
        assertEquals(1, library.keepAsBackups(GAME, player, observed).size)
        assertEquals(1, server.count { it.slot == null })
        writeDurably(file, "different".toByteArray())
        val other = ObservedSaves(listOf(ObservedSlot("sav", md5File(file), player.id, file.toUri().toString())))
        ops.onArchive = { _, _, _, _ -> 99999 }
        assertNotNull(runCatching { library.keepAsBackups(GAME, player, other) }.exceptionOrNull())
        assertEquals("RomM head", Files.readString(data.slotFile(ROM, "sav")))
    }

    @Test fun restoringTheCurrentHeadVerifiesAndPlacesItWithoutCreatingAVersion() = runBlocking {
        hold("RomM head")
        val head = server.single()
        val library = library()
        val placed = library.placeRepairSave(GAME, player, head.id.toString(), ORIGIN, head.contentHash!!,
            beforeWrite = { events += "checked" }, beforeCommit = { events += "fresh-load" })
        assertEquals(head.contentHash, placed.single().contentHash)
        assertEquals(listOf(head), server)
        assertEquals(listOf("sync", "download:${head.id}", "checked", "fresh-load"), events)
        assertArrayEquals("RomM head".toByteArray(), library.syncedSave(GAME, "sav", 1024))
    }

    @Test fun aRepairBackupStaysUnslottedAndAnUncertainExplicitChoiceIsNotPromotedTwice() = runBlocking {
        hold("RomM head")
        val head = server.single()
        val library = library()
        val file = root.resolve("live.save")
        writeDurably(file, "live".toByteArray())
        val observed = ObservedSaves(listOf(ObservedSlot("sav", md5File(file), player.id, file.toUri().toString())))
        val backup = library.keepAsBackups(GAME, player, observed).single()
        assertEquals(head, server.single { it.slot == "sav" })
        assertNull(server.single { it.id.toString() == backup }.slot)
        failAfterUpload = true
        assertNotNull(runCatching {
            library.placeRepairSave(GAME, player, backup, ORIGIN, head.contentHash!!, {}, {})
        }.exceptionOrNull())
        failAfterUpload = false
        val restored = library().placeRepairSave(GAME, player, backup, ORIGIN, head.contentHash!!, {}, {})
        assertEquals(md5File(file), restored.single().contentHash)
        assertNull(server.single { it.id.toString() == backup }.slot)
        assertEquals(1, events.count { it.startsWith("upload:") })
        assertTrue(server.any { it.slot == null && it.contentHash == head.contentHash })
    }

    @Test fun aRepairRefusesIfTheKeepsakesOrHeadChangeBeforePromotion() = runBlocking {
        hold("RomM head")
        val head = server.single()
        val backup = add("live".toByteArray(), null, player.id)
        val library = library()
        val download = ops.onDownloadSave
        ops.onDownloadSave = { save, device, path ->
            download(save, device, path)
            if (save == backup) add("new remote progress".toByteArray(), "sav", player.id, at = 400)
        }
        assertTrue(runCatching {
            library.placeRepairSave(GAME, player, backup.id.toString(), ORIGIN, head.contentHash!!, {}, {})
        }.exceptionOrNull() is RommRepairHeadChanged)
        assertFalse(events.any { it.startsWith("upload:") })
        hold("local progress", synced = false)
        events.clear()
        assertTrue(runCatching {
            library.placeRepairSave(GAME, player, backup.id.toString(), ORIGIN, head.contentHash!!, {}, {})
        }.exceptionOrNull() is RommRepairWaitingForSync)
        assertTrue(events.isEmpty())
    }

    @Test fun preservationArchivesSlotMatchesAndOnlyReusesUnslottedMemberAwareCopies() = runBlocking {
        hold("RomM head")
        val head = server.single()
        val zipped = add(zip(), "sav", player.id, at = -1)
        val sameMembers = zip(level = 0)
        assertFalse(bytes.getValue(zipped.id).contentEquals(sameMembers))
        assertNotEquals(zipped.sizeBytes, sameMembers.size.toLong())
        assertEquals(zipped.contentHash, rommSaveHash(sameMembers))
        val before = server.toList()
        val ledger = data.ledger(ROM).slots()
        val archiveIds = mutableListOf<Long>()
        val library = library()
        for ((body, expected) in listOf("RomM head".toByteArray() to head, sameMembers to zipped)) {
            val file = root.resolve("live.save")
            writeDurably(file, body)
            val ids = library.keepAsBackups(GAME, player,
                ObservedSaves(listOf(ObservedSlot("sav", md5File(file), player.id, file.toUri().toString()))))
            val kept = server.single { it.id.toString() == ids.single() }
            assertNull(kept.slot)
            assertNotEquals(expected.id, kept.id)
            assertEquals(expected.contentHash, kept.contentHash)
            archiveIds += kept.id
        }
        assertEquals(before, server.filter { it.slot != null })
        assertEquals(2, events.count { it.startsWith("archive:") })
        // Slot retention can remove both matches without losing either preserved copy.
        server.removeAll { it.slot != null }
        assertTrue(server.map { it.id }.containsAll(archiveIds))
        val file = root.resolve("live.save")
        writeDurably(file, zip())
        assertEquals(listOf(archiveIds.last().toString()), library.keepAsBackups(GAME, player,
            ObservedSaves(listOf(ObservedSlot("sav", md5File(file), player.id, file.toUri().toString())))))
        assertEquals(2, events.count { it.startsWith("archive:") })
        assertEquals(ledger, data.ledger(ROM).slots())
        assertFalse(events.any { it.startsWith("upload:") || it == "sync" })
    }

    @Test fun aBackupRemembersItsFolderAcrossRestartAndKeepsOtherServersAndRomsSeparate() = runBlocking {
        hold("RomM head")
        val file = root.resolve("live.save")
        writeDurably(file, "live progress".toByteArray())
        Files.writeString(file.resolveSibling("${file.fileName}.json"), "{\"folderLabel\":\"AzaharQA\"}")
        val id = library().keepAsBackups(GAME, player,
            ObservedSaves(listOf(ObservedSlot("sav", md5File(file), player.id, file.toUri().toString())))).single()
        val restored = library()
        val listed = restored.serverSaves(GAME, player)
        assertEquals("AzaharQA", listed.single { it.id == id }.source)
        assertTrue(id in restored.serverSaveBackups(GAME))
        // A reused Backup retains its original folder instead of inheriting a later copy's origin.
        Files.writeString(file.resolveSibling("${file.fileName}.json"), "{\"identity\":\"primary:Elsewhere\"}")
        assertEquals(listOf(id), restored.keepAsBackups(GAME, player,
            ObservedSaves(listOf(ObservedSlot("sav", md5File(file), player.id, file.toUri().toString())))))
        assertEquals(mapOf(id to "AzaharQA"), RommData(root.resolve("data"), ORIGIN).backupFolders(ROM))
        assertTrue(RommData(root.resolve("data"), "https://other.example").backupFolders(ROM).isEmpty())
        assertTrue(data.backupFolders(ROM + 1).isEmpty())
        // A still-unlabelled legacy queue entry can fill the origin from storage identity.
        writeDurably(file, "legacy copy".toByteArray())
        val legacy = restored.keepAsBackups(GAME, player,
            ObservedSaves(listOf(ObservedSlot("sav", md5File(file), player.id, file.toUri().toString())))).single()
        assertEquals("Elsewhere", data.backupFolders(ROM)[legacy])
    }

    @Test fun listsEverySlotAndUsesTheOriginsDeviceNameAndTheHeldHash() = runBlocking {
        val old = add("current".toByteArray(), "sav", "melonds", at = 1)
        add("newer".toByteArray(), "sav", "melonds", at = 2)
        val argosy = add("elsewhere".toByteArray(), "autosave", "azahar", at = 3)
        server[server.indexOf(argosy)] = argosy.copy(originDeviceId = "deck", deviceSyncs = listOf(SaveDeviceSync("other", "Other"), SaveDeviceSync("deck", "Steam Deck")), screenshotId = 17)
        hold("current")
        val listed = library().serverSaves(GAME, player)
        assertEquals(listOf("autosave", "sav", "sav"), listed.map { it.slot })
        assertEquals(old.id.toString(), listed.single { it.playing }.id)
        assertEquals("Steam Deck", listed.first().source)
        assertEquals("$ORIGIN/api/screenshots/17/content", listed.first().screenshotUri)
    }

    @Test fun zipPlayingUsesTheContentHashRatherThanTheContainersMd5() = runBlocking {
        val zipped = zip()
        val save = add(zipped, "sav", "melonds")
        writeDurably(data.slotFile(ROM, "sav"), zipped)
        data.ledger(ROM).markSynced("sav", md5File(data.slotFile(ROM, "sav")), "melonds")
        assertNotEquals(save.contentHash, md5File(data.slotFile(ROM, "sav")))
        assertTrue(library().serverSaves(GAME, player).single().playing)
    }

    @Test fun aNamelessOriginFallsBackToTheEmulator() = runBlocking {
        val save = add("progress".toByteArray(), "sav", "melonds")
        server[0] = save.copy(originDeviceId = "nameless", deviceSyncs = listOf(SaveDeviceSync("nameless", null)))
        assertEquals("melonds", library().serverSaves(GAME, player).single().source)
    }

    @Test fun resolvesOriginsOncePerListingAndCachesThemByGameWithoutChangingSaveSources() = runBlocking {
        var calls = 0
        ops.onDevices = {
            calls++
            listOf(RommDevice("device-1", "Thor", "foldcade"), RommDevice("argosy", "AYN AYN Thor", "argosy"))
        }
        val own = add("own".toByteArray(), "sav", "melonds")
        val other = add("other".toByteArray(), "autosave", "azahar")
        server[0] = own.copy(originDeviceId = "device-1", deviceSyncs = listOf(SaveDeviceSync("device-1", "Old name")))
        server[1] = other.copy(originDeviceId = "argosy", deviceSyncs = listOf(SaveDeviceSync("argosy", "Old name")))
        val unknown = add("unknown".toByteArray(), null, null)
        val library = library()
        val saves = library.serverSaves(GAME, player)
        assertEquals(1, calls)
        assertEquals("Old name", saves.first { it.id == own.id.toString() }.source)
        val origins = mapOf(
            own.id.toString() to ServerSaveOrigin("foldcade", "Thor", true),
            other.id.toString() to ServerSaveOrigin("argosy", "AYN AYN Thor", false),
        )
        assertEquals(origins, library.serverSaveOrigins(GAME))
        assertEquals(origins, library.serverSaveOrigins(GAME))
        assertFalse(library.serverSaveOrigins(GAME).containsKey(unknown.id.toString()))
        assertTrue(library.serverSaveOrigins(GAME.copy(remoteKey = "99")).isEmpty())
        assertEquals(1, calls)
        library.serverSaves(GAME, player)
        assertEquals(2, calls)
    }

    @Test fun failedDeviceLookupQuietlyKeepsFallbacksAndDoesNotReuseStaleOrigins() = runBlocking {
        val save = add("progress".toByteArray(), "sav", "melonds")
        server[0] = save.copy(originDeviceId = "argosy", deviceSyncs = listOf(SaveDeviceSync("argosy", "Thor")))
        ops.onDevices = { listOf(RommDevice("argosy", "Thor", "argosy")) }
        val library = library()
        library.serverSaves(GAME, player)
        assertFalse(library.serverSaveOrigins(GAME).isEmpty())
        ops.onDevices = { throw RommForbidden("no devices.read") }
        assertEquals("Thor", library.serverSaves(GAME, player).single().source)
        assertTrue(library.serverSaveOrigins(GAME).isEmpty())
        server[0] = save.copy(originDeviceId = null, deviceSyncs = listOf(SaveDeviceSync("missing", null), SaveDeviceSync("named", "Steam Deck")))
        // A device that only synced the save did not make it: an unknown origin falls back to the emulator.
        assertEquals(save.emulator, library.serverSaves(GAME, player).single().source)
    }

    @Test fun deviceLookupCancellationStillCancelsTheScreenLoad() = runBlocking {
        add("progress".toByteArray(), "sav", "melonds")
        ops.onDevices = { throw kotlinx.coroutines.CancellationException("closed") }
        assertTrue(runCatching { library().serverSaves(GAME, player) }.exceptionOrNull() is kotlinx.coroutines.CancellationException)
    }

    @Test fun aForeignCopyKeepsTheDestinationsFileNameAndExtension() = runBlocking {
        hold("current")
        val source = add("choice".toByteArray(), "srm", "retroarch")
        val destination = add("destination".toByteArray(), "autosave", "melonds")
        server[server.indexOf(destination)] = destination.copy(fileName = "Kid Icarus [old].sav")
        val upload = ops.onUploadSave
        var name: String? = null
        ops.onUploadSave = { rom, file, slot, emulator, device, hash, content ->
            name = file
            upload(rom, file, slot, emulator, device, hash, content)
        }
        library().copyServerSave(GAME, source.id.toString(), "autosave", "melonds", player)
        assertEquals("Kid Icarus [old].sav", name)
    }

    @Test fun theCommitHookRunsOnlyAfterValidationAndBeforePromotion() = runBlocking {
        hold("current")
        val source = add("choice".toByteArray(), "autosave", "melonds")
        library().playServerSave(GAME, player, source.id.toString()) { events += "commit-hook" }
        assertTrue(events.indexOfFirst { it.startsWith("archive:") } < events.indexOf("commit-hook"))
        assertTrue(events.indexOf("commit-hook") < events.indexOfFirst { it.startsWith("upload:") })
        events.clear()
        val corrupt = source.copy(contentHash = "0".repeat(32))
        server[server.indexOfFirst { it.id == source.id }] = corrupt
        assertNotNull(runCatching { library().playServerSave(GAME, player, source.id.toString()) { events += "commit-hook" } }.exceptionOrNull())
        assertFalse(events.contains("commit-hook"))
    }

    @Test fun aDefinitiveUploadRefusalAbandonsItsIntent() = runBlocking {
        hold("current")
        val source = add("choice".toByteArray(), "autosave", "melonds")
        ops.onUploadSave = { _, _, _, _, _, _, _ -> throw RommHttpException(409, "Refused") }
        val failure = runCatching { library().playServerSave(GAME, player, source.id.toString()) { events += "commit-hook" } }.exceptionOrNull()
        assertTrue(failure is PluginException.SaveChoiceRefused)
        assertFalse(SaveSelection(data.romSaves(ROM)).pending())
        assertEquals("current", Files.readString(data.slotFile(ROM, "sav")))
        assertTrue(events.contains("commit-hook"))
    }

    @Test fun aSlotMovedRefusalAlsoAbandonsTheIntent() = runBlocking {
        hold("current")
        val source = add("choice".toByteArray(), "autosave", "melonds")
        ops.onUploadSave = { _, _, _, _, _, _, _ -> throw RommSlotMoved("Slot changed") }
        assertTrue(runCatching { library().playServerSave(GAME, player, source.id.toString()) }.exceptionOrNull() is PluginException.SaveChoiceRefused)
        assertFalse(SaveSelection(data.romSaves(ROM)).pending())
        assertEquals("current", Files.readString(data.slotFile(ROM, "sav")))
    }

    @Test fun aConflictFromStrictSyncRefusesBeforeTheCommitHook() = runBlocking {
        hold("current")
        val source = add("choice".toByteArray(), "autosave", "melonds")
        ops.onSync = { _, _, _, _ -> report().copy(keptBoth = listOf(KeptBoth(ROM, "sav", null, source.id, data.slotFile(ROM, "sav")))) }
        assertNotNull(runCatching { library().playServerSave(GAME, player, source.id.toString()) { events += "commit-hook" } }.exceptionOrNull())
        assertFalse(events.contains("commit-hook"))
        assertFalse(events.any { it.startsWith("upload:") })
        assertEquals("current", Files.readString(data.slotFile(ROM, "sav")))
    }

    @Test fun anUnresolvedStrictSyncConflictTellsRepairToUseGuidedRecovery() = runBlocking {
        hold("current")
        val head = server.single()
        val source = add("choice".toByteArray(), null, player.id)
        ops.onSync = { _, _, _, _ -> report().copy(keptBoth = listOf(KeptBoth(ROM, "sav", null, source.id, data.slotFile(ROM, "sav")))) }
        val failure = runCatching {
            library().placeRepairSave(GAME, player, source.id.toString(), ORIGIN, head.contentHash!!, {}, { error("Must not commit") })
        }.exceptionOrNull()
        assertTrue(failure is RommRepairNeedsSync)
        assertEquals(listOf("current", "choice"), server.map { String(bytes.getValue(it.id)) })
        assertFalse(events.any { it.startsWith("upload:") })
    }

    @Test fun ownUnslottedArchivesAreIdentifiedWithoutInventingASlot() = runBlocking {
        val backup = add("progress".toByteArray(), null, "azahar")
        server[0] = backup.copy(fileName = "foldcade-kept-12345678-1234-1234-1234-123456789abc.zip")
        add("other client".toByteArray(), null, "azahar")
        val library = library()
        val saves = library.serverSaves(GAME, player)
        assertTrue(saves.all { it.slot == null })
        assertEquals(setOf(backup.id.toString()), library.serverSaveBackups(GAME))
    }

    @Test fun everySaveIsNamedByWhatItIsToTheGame() = runBlocking {
        val first = add("v1".toByteArray(), "sav", "melonds", at = 1)
        val head = add("v2".toByteArray(), "sav", "melonds", at = 3)
        // Same time: the higher ID is the newer version, as every slot choice orders them.
        val tieLow = add("a1".toByteArray(), "autosave", "melonds", at = 5)
        val tieHigh = add("a2".toByteArray(), "autosave", "melonds", at = 5)
        val backup = add("kept".toByteArray(), null, "melonds", at = 2)
        server[server.indexOf(backup)] = backup.copy(fileName = "foldcade-kept-12345678-1234-1234-1234-123456789abc.sav")
        val conflict = add("conflict".toByteArray(), null, "melonds", at = 4)
        server[server.indexOf(conflict)] = conflict.copy(fileName = "Tetris DS (USA) [2026-12-09_21-14-03-1a2b3c4d].sav")
        val loose = add("web".toByteArray(), null, "melonds", at = 6)
        server[server.indexOf(loose)] = loose.copy(fileName = "Tetris DS (USA) [backup].sav")
        // A slotted save is a slot version whatever its name says.
        val slottedStamp = add("named".toByteArray(), "slot2", "melonds", at = 7)
        server[server.indexOf(slottedStamp)] = slottedStamp.copy(fileName = "foldcade-kept-12345678-1234-1234-1234-123456789abc.sav")
        // The Backup a save choice keeps of the head it replaced, while that head stays as an older version.
        val twin = add("v1".toByteArray(), null, "melonds", at = 8)
        server[server.indexOf(twin)] = twin.copy(fileName = "foldcade-kept-87654321-1234-1234-1234-123456789abc.sav")
        val library = library()
        val kinds = library.serverSaveListing(GAME, player).kinds
        assertEquals(ServerSaveKind.Duplicate, kinds[twin.id.toString()])
        assertEquals(ServerSaveKind.Older, kinds[first.id.toString()])
        assertEquals(ServerSaveKind.Current, kinds[head.id.toString()])
        assertEquals(ServerSaveKind.Older, kinds[tieLow.id.toString()])
        assertEquals(ServerSaveKind.Current, kinds[tieHigh.id.toString()])
        assertEquals(ServerSaveKind.Backup, kinds[backup.id.toString()])
        assertEquals(ServerSaveKind.KeptAfterConflict, kinds[conflict.id.toString()])
        assertEquals(ServerSaveKind.Unslotted, kinds[loose.id.toString()])
        assertEquals(ServerSaveKind.Current, kinds[slottedStamp.id.toString()])
        // Backups stay known by name, whether or not the page shows them.
        assertEquals(setOf(backup.id.toString(), twin.id.toString()), library.serverSaveBackups(GAME))
    }

    @Test fun aListingKeepsItsOwnKindsWhenAnotherListingLandsAfterIt() = runBlocking {
        val first = add("v1".toByteArray(), "sav", "melonds", at = 1)
        val library = library()
        val before = library.serverSaveListing(GAME, player)
        // Another listing, as an overlapping load or a launch check makes, after a newer head landed.
        val newer = add("v2".toByteArray(), "sav", "melonds", at = 2)
        val after = library.serverSaveListing(GAME, player)
        assertEquals(ServerSaveKind.Current, before.kinds[first.id.toString()])
        assertEquals(setOf(first.id.toString()), before.kinds.keys)
        assertEquals(before.saves.map { it.id }.toSet(), before.kinds.keys)
        assertEquals(ServerSaveKind.Older, after.kinds[first.id.toString()])
        assertEquals(ServerSaveKind.Current, after.kinds[newer.id.toString()])
        // A plain listing still lists every version.
        assertEquals(listOf(newer.id.toString(), first.id.toString()), library.serverSaves(GAME, player).map { it.id })
    }

    // ---- Delete: every safety rule ----

    private fun deleteRecorder(): MutableList<Long> {
        val deleted = mutableListOf<Long>()
        ops.onDeleteSave = { id ->
            events += "delete:$id"
            deleted += id
            server.removeAll { it.id == id }
        }
        return deleted
    }

    private suspend fun refusal(saveId: Long): PluginException? =
        runCatching { library().deleteServerSave(GAME, saveId.toString(), player) }.exceptionOrNull() as? PluginException

    @Test fun anOlderVersionIsDeletedByItsIdAfterASyncAndNothingElseGoes() = runBlocking {
        val older = add("v1".toByteArray(), "sav", "melonds", at = 1)
        val head = add("v2".toByteArray(), "sav", "melonds", at = 2)
        val other = add("other".toByteArray(), "autosave", "azahar", at = 3)
        hold("v2")
        val deleted = deleteRecorder()
        library().deleteServerSave(GAME, older.id.toString(), player)
        assertEquals(listOf(older.id), deleted)
        assertEquals(listOf("sync", "delete:${older.id}"), events)
        assertEquals(listOf(head.id, other.id), server.map { it.id })
    }

    @Test fun aSlotsNewestSaveIsNeverDeleted() = runBlocking {
        add("v1".toByteArray(), "sav", "melonds", at = 1)
        val head = add("v2".toByteArray(), "sav", "melonds", at = 2)
        val argosy = add("argosy".toByteArray(), "autosave", "azahar", at = 3)
        val deleted = deleteRecorder()
        for (id in listOf(head.id, argosy.id)) {
            val refused = refusal(id)
            assertTrue("$id $refused", refused is PluginException.SaveDeleteRefused && refused.why == SaveDeleteRefusal.InUse)
        }
        assertTrue(deleted.isEmpty())
    }

    @Test fun theSaveThisDeviceLoadsIsNeverDeletedEvenWhenItIsAnOlderVersion() = runBlocking {
        val held = add("held".toByteArray(), "sav", "melonds", at = 1)
        add("newer elsewhere".toByteArray(), "sav", "melonds", at = 2)
        hold("held")
        val deleted = deleteRecorder()
        val refused = refusal(held.id)
        assertTrue("$refused", refused is PluginException.SaveDeleteRefused && refused.why == SaveDeleteRefusal.InUse)
        assertTrue(deleted.isEmpty())
    }

    @Test fun anotherAppsUnslottedSaveIsNeverDeleted() = runBlocking {
        val loose = add("grout".toByteArray(), null, "melonds", at = 1)
        server[server.indexOf(loose)] = loose.copy(fileName = "tetris.sav")
        val deleted = deleteRecorder()
        val refused = refusal(loose.id)
        assertTrue("$refused", refused is PluginException.SaveDeleteRefused && refused.why == SaveDeleteRefusal.InUse)
        assertTrue(deleted.isEmpty())
    }

    @Test fun aCopyHoldingTheBytesOfASaveInUseIsNeverDeleted() = runBlocking {
        add("head".toByteArray(), "sav", "melonds", at = 2)
        val backup = add("head".toByteArray(), null, "melonds", at = 1)
        server[server.indexOf(backup)] = backup.copy(fileName = "foldcade-kept-12345678-1234-1234-1234-123456789abc.sav")
        val deleted = deleteRecorder()
        assertTrue(refusal(backup.id) is PluginException.SaveDeleteRefused)
        assertTrue(deleted.isEmpty())
    }

    @Test fun deletingAnOlderVersionAlsoDeletesItsHiddenTwinsOneIdPerCallTwinsFirst() = runBlocking {
        val older = add("v1".toByteArray(), "sav", "melonds", at = 1)
        add("v2".toByteArray(), "sav", "melonds", at = 3)
        val twin = add("v1".toByteArray(), null, "melonds", at = 2)
        server[server.indexOf(twin)] = twin.copy(fileName = "foldcade-kept-12345678-1234-1234-1234-123456789abc.sav")
        // Another device's older version with the same bytes is its own history and stays.
        val otherSlot = add("v1".toByteArray(), "autosave", "melonds", at = 0)
        add("argosy head".toByteArray(), "autosave", "melonds", at = 4)
        val deleted = deleteRecorder()
        library().deleteServerSave(GAME, older.id.toString(), player)
        assertEquals(listOf(twin.id, older.id), deleted)
        assertTrue(server.any { it.id == otherSlot.id })
    }

    @Test fun backupsAndConflictCopiesCanBeDeleted() = runBlocking {
        add("head".toByteArray(), "sav", "melonds", at = 3)
        val backup = add("b".toByteArray(), null, "melonds", at = 1)
        server[server.indexOf(backup)] = backup.copy(fileName = "foldcade-kept-12345678-1234-1234-1234-123456789abc.sav")
        val kept = add("k".toByteArray(), null, "melonds", at = 2)
        server[server.indexOf(kept)] = kept.copy(fileName = "Tetris DS (USA) [2026-12-09_21-14-03-1a2b3c4d].sav")
        val deleted = deleteRecorder()
        library().deleteServerSave(GAME, backup.id.toString(), player)
        library().deleteServerSave(GAME, kept.id.toString(), player)
        assertEquals(listOf(backup.id, kept.id), deleted)
    }

    @Test fun progressOnlyOnThisDeviceRefusesTheDeleteBeforeAnythingGoes() = runBlocking {
        val older = add("v1".toByteArray(), "sav", "melonds", at = 1)
        add("v2".toByteArray(), "sav", "melonds", at = 2)
        // The sync can't reach RomM, so held progress is not on RomM yet.
        ops.onSync = { _, _, _, _ -> events += "sync"; throw RommUnavailable("offline") }
        hold("new progress", synced = false)
        val deleted = deleteRecorder()
        assertNotNull(runCatching { library().deleteServerSave(GAME, older.id.toString(), player) }.exceptionOrNull())
        assertTrue(deleted.isEmpty())
        // The sync reached RomM but the upload is still waiting: still refused.
        ops.onSync = { _, _, _, _ -> events += "sync"; SaveSyncReport(1, "5.4.1", emptyList(), emptyList(), emptyList(), emptyList(), listOf("save.sav"), emptyList(), true) }
        val refused = runCatching { library().deleteServerSave(GAME, older.id.toString(), player) }.exceptionOrNull()
        assertTrue("$refused", refused is PluginException.Unavailable)
        assertTrue(deleted.isEmpty())
    }

    @Test fun aSaveConflictWaitingForAChoiceRefusesEveryDeleteForThatGame() = runBlocking {
        val older = add("v1".toByteArray(), "sav", "melonds", at = 1)
        add("v2".toByteArray(), "sav", "melonds", at = 2)
        val local = root.resolve("local.sav").also { writeDurably(it, "l".toByteArray()) }
        val remote = root.resolve("remote.sav").also { writeDurably(it, "r".toByteArray()) }
        SaveConflictLog(data.conflictsFile()).record(ConflictEntry("$ROM:sav", ROM, "sav", "Tetris", "This device", 1, 1, md5File(local),
            "RomM", 2, 1, md5File(remote), local.toString(), remote.toString(), data.slotFile(ROM, "sav").toString(), ConflictStatus.Open, null))
        val deleted = deleteRecorder()
        val refused = refusal(older.id)
        assertTrue("$refused", refused is PluginException.SaveDeleteRefused && refused.why == SaveDeleteRefusal.ConflictWaiting)
        assertTrue(deleted.isEmpty())
    }

    @Test fun aSaveRomMNoLongerListsDeletesNothingAndIsNotAnError() = runBlocking {
        add("v2".toByteArray(), "sav", "melonds", at = 2)
        val deleted = deleteRecorder()
        library().deleteServerSave(GAME, "999", player)
        assertTrue(deleted.isEmpty())
    }

    @Test fun theIdIsMatchedExactlyNeverByNameOrPrefix() {
        val a = RommSave(1, ROM, "save.sav", "sav", "melonds", "a", Instant.ofEpochSecond(1), 1, null, emptyList(), null)
        val b = a.copy(id = 11, slot = null, fileName = "foldcade-kept-12345678-1234-1234-1234-123456789abc.sav", contentHash = "b")
        val head = a.copy(id = 12, contentHash = "h", updatedAt = Instant.ofEpochSecond(5))
        val listed = listOf(head, b, a)
        assertEquals(listOf(11L), deletableSaves(listed, "11", emptySet()).map { it.id })
        assertTrue(deletableSaves(listed, "1 ", emptySet()).isEmpty())
        assertTrue(deletableSaves(listed, "011", emptySet()).isEmpty())
        assertTrue(deletableSaves(listed, "save.sav", emptySet()).isEmpty())
    }

    @Test fun aDeleteThatFailsPartWayLeavesTheChosenSaveListed() = runBlocking {
        val older = add("v1".toByteArray(), "sav", "melonds", at = 1)
        add("v2".toByteArray(), "sav", "melonds", at = 3)
        val twin = add("v1".toByteArray(), null, "melonds", at = 2)
        server[server.indexOf(twin)] = twin.copy(fileName = "foldcade-kept-12345678-1234-1234-1234-123456789abc.sav")
        hold("v2")
        data.ledger(ROM).update("sav") { it.copy(archivedHash = "0123456789abcdef0123456789abcdef") }
        ops.onDeleteSave = { id -> if (id == older.id) throw RommUnavailable("dropped") else { server.removeAll { it.id == id }; true } }
        val failure = runCatching { library().deleteServerSave(GAME, older.id.toString(), player) }.exceptionOrNull()
        // Something may already be gone, so the player is told to look again rather than "nothing was deleted".
        assertTrue("$failure", failure is PluginException.SaveDeleteIncomplete)
        assertTrue(server.any { it.id == older.id })
        assertTrue(server.none { it.id == twin.id })
        // The twin is gone, so the ledger no longer trusts it as the kept copy of those bytes.
        assertNull(data.ledger(ROM).slot("sav")?.archivedHash)
    }

    @Test fun anotherAppsSaveWithTheSameBytesIsNeitherHiddenNorDeletedWithAnOlderVersion() = runBlocking {
        // A web upload chosen for play becomes the slot's head, then an older version, with the same bytes.
        val web = add("from the web".toByteArray(), null, null, at = 1)
        server[server.indexOf(web)] = web.copy(fileName = "tetris.sav")
        val older = add("from the web".toByteArray(), "sav", "melonds", at = 2)
        add("later".toByteArray(), "sav", "melonds", at = 3)
        val listing = library().serverSaveListing(GAME, player)
        assertEquals(ServerSaveKind.Unslotted, listing.kinds[web.id.toString()])
        val deleted = deleteRecorder()
        library().deleteServerSave(GAME, older.id.toString(), player)
        assertEquals(listOf(older.id), deleted)
        assertTrue(server.any { it.id == web.id })
    }

    @Test fun anOlderVersionWhoseBytesASaveInUseHoldsGoesAloneAndItsCopiesStay() = runBlocking {
        // Playing an older version uploads its bytes as the new head.
        val older = add("v1".toByteArray(), "sav", "melonds", at = 1)
        add("v2".toByteArray(), "sav", "melonds", at = 2)
        add("v1".toByteArray(), "sav", "melonds", at = 3)
        val backup = add("v1".toByteArray(), null, "melonds", at = 0)
        server[server.indexOf(backup)] = backup.copy(fileName = "foldcade-kept-12345678-1234-1234-1234-123456789abc.sav")
        hold("v1")
        val deleted = deleteRecorder()
        library().deleteServerSave(GAME, older.id.toString(), player)
        assertEquals(listOf(older.id), deleted)
        assertTrue(server.any { it.id == backup.id })
    }

    @Test fun aSlotsHighestIdIsProtectedEvenWhenAClockMadeItLookOlder() = runBlocking {
        add("v1".toByteArray(), "sav", "melonds", id = 50, at = 9)
        // The newest upload, by ID, from a device whose clock ran behind.
        val skewed = add("v2".toByteArray(), "sav", "melonds", id = 60, at = 5)
        val deleted = deleteRecorder()
        assertTrue(refusal(skewed.id) is PluginException.SaveDeleteRefused)
        assertTrue(deleted.isEmpty())
    }

    @Test fun deletingAKeptCopyForgetsTheLedgersArchivedShortcut() = runBlocking {
        add("v2".toByteArray(), "sav", "melonds", at = 2)
        val kept = add("conflict bytes".toByteArray(), null, "melonds", at = 1)
        server[server.indexOf(kept)] = kept.copy(fileName = "Tetris DS (USA) [2026-12-09_21-14-03-1a2b3c4d].sav")
        hold("v2")
        data.ledger(ROM).update("sav") { it.copy(archivedHash = "0123456789abcdef0123456789abcdef") }
        deleteRecorder()
        library().deleteServerSave(GAME, kept.id.toString(), player)
        assertNull(data.ledger(ROM).slot("sav")?.archivedHash)
        assertNotNull(data.ledger(ROM).slot("sav")?.syncedHash)
    }

    // ---- Cleanup rule: only Foldcade's own copies, only what the preview named ----

    private fun kept(bytes: String, at: Long, conflict: Boolean = false): RommSave {
        val save = add(bytes.toByteArray(), null, "melonds", at = at)
        val name = if (conflict) "Tetris DS (USA) [2026-12-09_21-14-03-1a2b3c4d].sav" else "foldcade-kept-${java.util.UUID.randomUUID()}.sav"
        return save.copy(fileName = name).also { server[server.indexOf(save)] = it }
    }

    @Test fun cleanupRemovesTheBackupsAndKeptCopiesItWasGivenOneIdPerCallAfterOneSync() = runBlocking {
        add("head".toByteArray(), "sav", "melonds", at = 9)
        val a = kept("a", at = 1)
        val b = kept("b", at = 2, conflict = true)
        val c = kept("c", at = 3)
        hold("head")
        val deleted = deleteRecorder()
        val removed = library().cleanUpServerSaves(GAME, listOf(a.id.toString(), b.id.toString()), player)
        assertEquals(listOf(a.id.toString(), b.id.toString()), removed)
        assertEquals(listOf(a.id, b.id), deleted)
        assertEquals(listOf("sync", "delete:${a.id}", "delete:${b.id}"), events)
        assertTrue(server.any { it.id == c.id })
    }

    @Test fun cleanupNeverRemovesASlotVersionTheSaveInUseOrAnotherAppsSave() = runBlocking {
        val older = add("v1".toByteArray(), "sav", "melonds", at = 1)
        val head = add("v2".toByteArray(), "sav", "melonds", at = 5)
        val argosy = add("argosy".toByteArray(), "autosave", "azahar", at = 6)
        val web = add("web".toByteArray(), null, null, at = 2)
        server[server.indexOf(web)] = web.copy(fileName = "tetris.sav")
        hold("v2")
        val deleted = deleteRecorder()
        val ids = listOf(older, head, argosy, web).map { it.id.toString() }
        assertTrue(library().cleanUpServerSaves(GAME, ids, player).isEmpty())
        assertTrue(deleted.isEmpty())
    }

    @Test fun cleanupSkipsACopyOfASlotVersionsBytesAndAnIdRomMNoLongerLists() = runBlocking {
        add("v1".toByteArray(), "sav", "melonds", at = 1)
        add("v2".toByteArray(), "sav", "melonds", at = 5)
        val twin = kept("v1", at = 2)
        val real = kept("other", at = 3)
        val deleted = deleteRecorder()
        val removed = library().cleanUpServerSaves(GAME, listOf(twin.id.toString(), "999", real.id.toString()), player)
        assertEquals(listOf(real.id.toString()), removed)
        assertEquals(listOf(real.id), deleted)
    }

    @Test fun cleanupRefusesWhenHeldProgressCantSyncOrAConflictWaits() = runBlocking {
        add("v2".toByteArray(), "sav", "melonds", at = 5)
        val a = kept("a", at = 1)
        val deleted = deleteRecorder()
        ops.onSync = { _, _, _, _ -> events += "sync"; throw RommUnavailable("offline") }
        hold("new progress", synced = false)
        assertNotNull(runCatching { library().cleanUpServerSaves(GAME, listOf(a.id.toString()), player) }.exceptionOrNull())
        assertTrue(deleted.isEmpty())
        syncNormally()
        hold("v2")
        val local = root.resolve("l.sav").also { writeDurably(it, "l".toByteArray()) }
        val remote = root.resolve("r.sav").also { writeDurably(it, "r".toByteArray()) }
        SaveConflictLog(data.conflictsFile()).record(ConflictEntry("$ROM:sav", ROM, "sav", "Tetris", "This device", 1, 1, md5File(local),
            "RomM", 2, 1, md5File(remote), local.toString(), remote.toString(), data.slotFile(ROM, "sav").toString(), ConflictStatus.Open, null))
        val refused = runCatching { library().cleanUpServerSaves(GAME, listOf(a.id.toString()), player) }.exceptionOrNull()
        assertTrue("$refused", refused is PluginException.SaveDeleteRefused && refused.why == SaveDeleteRefusal.ConflictWaiting)
        assertTrue(deleted.isEmpty())
    }

    @Test fun cleanupThatStopsPartWaySaysSoAndForgetsTheArchivedShortcut() = runBlocking {
        add("v2".toByteArray(), "sav", "melonds", at = 5)
        val a = kept("a", at = 1)
        val b = kept("b", at = 2)
        hold("v2")
        data.ledger(ROM).update("sav") { it.copy(archivedHash = "0123456789abcdef0123456789abcdef") }
        ops.onDeleteSave = { id -> if (id == b.id) throw RommUnavailable("dropped") else { server.removeAll { it.id == id }; true } }
        val failure = runCatching { library().cleanUpServerSaves(GAME, listOf(a.id.toString(), b.id.toString()), player) }.exceptionOrNull()
        assertTrue("$failure", failure is PluginException.SaveDeleteIncomplete)
        assertNull(data.ledger(ROM).slot("sav")?.archivedHash)
    }

    @Test fun cleanupRemovesTheOldestFirstSoACutShortRunKeepsTheNewer() = runBlocking {
        add("v2".toByteArray(), "sav", "melonds", at = 5)
        val oldest = kept("a", at = 1)
        val middle = kept("b", at = 2, conflict = true)
        val newer = kept("c", at = 3)
        hold("v2")
        val deleted = deleteRecorder()
        // The page sends its preview newest first; RomM is still asked oldest first.
        library().cleanUpServerSaves(GAME, listOf(newer, middle, oldest).map { it.id.toString() }, player)
        assertEquals(listOf(oldest.id, middle.id, newer.id), deleted)
    }

    @Test fun aLedgerThatCantBeClearedAfterRemovalsStillSaysTheCleanupDidntFinish() = runBlocking {
        add("v2".toByteArray(), "sav", "melonds", at = 5)
        val a = kept("a", at = 1)
        hold("v2")
        val folder = data.romSaves(ROM)
        val writable = Files.getPosixFilePermissions(folder)
        ops.onDeleteSave = { id ->
            server.removeAll { it.id == id }
            // The ledger can no longer be written once RomM has removed the copy.
            Files.setPosixFilePermissions(folder, java.nio.file.attribute.PosixFilePermissions.fromString("r-xr-xr-x"))
            true
        }
        val failure = try {
            runCatching { library().cleanUpServerSaves(GAME, listOf(a.id.toString()), player) }.exceptionOrNull()
        } finally {
            Files.setPosixFilePermissions(folder, writable)
        }
        assertTrue("$failure", failure is PluginException.SaveDeleteIncomplete)
        assertTrue(server.none { it.id == a.id })
    }

    @Test fun syncNowUploadsHeldProgressWithoutAnInstalledPlayer() = runBlocking {
        hold("waiting progress", synced = false)
        library().syncServerSaves(GAME, null)
        assertEquals(listOf("sync"), events)
        assertEquals("waiting progress", Files.readString(data.slotFile(ROM, "sav")))
        assertTrue(library().unsyncedSaves().isEmpty())
        assertTrue(server.any { bytes[it.id]?.contentEquals("waiting progress".toByteArray()) == true })
    }

    @Test fun choosingFirstSyncsThenDownloadsThenUploadsAndPlacesExactlyThoseBytes() = runBlocking {
        hold("current", synced = false)
        val source = add("choice".toByteArray(), "autosave", "melonds")
        val library = library()
        val activity = mutableListOf<GameActivity>()
        library.observeActivity { _, a -> activity += a }
        val placed = library.playServerSave(GAME, player, source.id.toString())
        assertEquals("sync", events.first())
        assertTrue(events.indexOf("download:${source.id}") < events.indexOfFirst { it.startsWith("archive") })
        assertTrue(events.indexOfFirst { it.startsWith("archive") } < events.indexOf("upload:sav:melonds"))
        assertEquals("choice", Files.readString(data.slotFile(ROM, "sav")))
        assertEquals(md5File(data.slotFile(ROM, "sav")), data.ledger(ROM).slot("sav")?.syncedHash)
        assertEquals("sav", placed.single().slot)
        assertTrue(server.any { bytes[it.id]?.contentEquals("current".toByteArray()) == true })
        assertTrue(server.any { it.id == source.id })
        assertEquals(GameActivity.SyncingSaves, activity.first())
        assertTrue(activity.last() is GameActivity.Synced)
    }

    // FP-36: on the Thor, Play on the save marked Playing uploaded its unchanged bytes, RomM made a twin version, and the
    // save in use moved to Older. Playing or copying the bytes a slot already holds must leave RomM as it was.
    @Test fun playingTheSaveAlreadyInUseAddsNoVersionAndStillPlacesIt() = runBlocking {
        hold("current")
        val head = server.single()
        val placed = library().playServerSave(GAME, player, head.id.toString()) { events += "commit-hook" }
        assertEquals(listOf("sync", "download:${head.id}", "commit-hook"), events)
        assertEquals(listOf(head), server)
        assertEquals("current", Files.readString(data.slotFile(ROM, "sav")))
        assertEquals(md5File(data.slotFile(ROM, "sav")), data.ledger(ROM).slot("sav")?.syncedHash)
        assertEquals("sav", placed.single().slot)
        assertTrue(library().unsyncedSaves().isEmpty())
        assertFalse(SaveSelection(data.romSaves(ROM)).pending())
    }

    @Test fun playingABackupThatHoldsTheHeadsBytesAddsNoVersion() = runBlocking {
        hold("current")
        val copy = add("current".toByteArray(), null, "melonds")
        val before = server.toList()
        library().playServerSave(GAME, player, copy.id.toString())
        assertFalse(events.any { it.startsWith("upload") || it.startsWith("archive") })
        assertEquals(before, server)
        assertEquals("current", Files.readString(data.slotFile(ROM, "sav")))
    }

    @Test fun playingDifferentBytesStillUploadsThemOnceAsTheNewHead() = runBlocking {
        hold("current")
        val older = add("older".toByteArray(), "sav", "melonds", at = -10)
        library().playServerSave(GAME, player, older.id.toString())
        assertEquals(1, events.count { it == "upload:sav:melonds" })
        val head = server.filter { it.slot == "sav" }.maxBy { it.updatedAt }
        assertArrayEquals("older".toByteArray(), bytes[head.id])
        assertEquals("older", Files.readString(data.slotFile(ROM, "sav")))
    }

    @Test fun theHeadsBytesUnderAnotherPlayerStillUploadSoTheSlotFollowsThisPlayer() = runBlocking {
        hold("current")
        val foreign = add("choice".toByteArray(), "sav", "drastic", at = 50)
        library().playServerSave(GAME, player, foreign.id.toString())
        assertEquals(1, events.count { it == "upload:sav:melonds" })
        assertEquals("choice", Files.readString(data.slotFile(ROM, "sav")))
    }

    @Test fun copyingTheBytesADestinationAlreadyHoldsAddsNoVersion() = runBlocking {
        hold("current")
        add("target".toByteArray(), "autosave", "argosy")
        val source = add("target".toByteArray(), null, "argosy")
        val before = server.toList()
        assertTrue(library().copyServerSave(GAME, source.id.toString(), "autosave", "argosy", player).isEmpty())
        assertFalse(events.any { it.startsWith("upload") || it.startsWith("archive") })
        assertEquals(before, server)
    }

    @Test fun everyIncompleteSyncRefusesBeforeDownloadingOrChangingLocalBytes() = runBlocking {
        val chosen = add("choice".toByteArray(), "autosave", "melonds")
        for (result in listOf(report().copy(queued = listOf("sav")), report().copy(failed = listOf("bad")), report().copy(completedSession = false), report())) {
            hold("unsynced", synced = false)
            ops.onSync = { _, _, _, _ -> result }
            events.clear()
            assertNotNull(runCatching { library().playServerSave(GAME, player, chosen.id.toString()) }.exceptionOrNull())
            assertEquals("unsynced", Files.readString(data.slotFile(ROM, "sav")))
            assertTrue(events.isEmpty())
        }
    }

    @Test fun offlineWithAnAlreadySyncedLocalSaveStillRefusesAndClearsActivity() = runBlocking {
        hold("current")
        val chosen = add("choice".toByteArray(), "autosave", "melonds")
        ops.onSync = { _, _, _, _ -> throw RommUnavailable("offline") }
        val activity = mutableListOf<GameActivity>()
        val library = library().also { it.observeActivity { _, a -> activity += a } }
        assertNotNull(runCatching { library.playServerSave(GAME, player, chosen.id.toString()) }.exceptionOrNull())
        assertEquals("current", Files.readString(data.slotFile(ROM, "sav")))
        assertTrue(events.isEmpty())
        assertEquals(GameActivity.Idle, activity.last())
        token = null
        assertNotNull(runCatching { library().playServerSave(GAME, player, chosen.id.toString()) }.exceptionOrNull())
    }

    @Test fun corruptHashOrSizeOrAnUnknownSaveNeverReachesAnUpload() = runBlocking {
        hold("current")
        val chosen = add("choice".toByteArray(), "autosave", "melonds")
        for (corrupt in listOf(chosen.copy(contentHash = "0".repeat(32)), chosen.copy(sizeBytes = 999), chosen.copy(contentHash = null), chosen.copy(romId = 9))) {
            server[server.indexOfFirst { it.id == chosen.id }] = corrupt
            events.clear()
            assertNotNull(runCatching { library().playServerSave(GAME, player, chosen.id.toString()) }.exceptionOrNull())
            assertFalse(events.any { it.startsWith("upload") })
            assertEquals("current", Files.readString(data.slotFile(ROM, "sav")))
        }
    }

    @Test fun aLostUploadResponseRecoversOnReconnectEvenThoughTheOldSlotIsSynced() = runBlocking {
        hold("current")
        val chosen = add("choice".toByteArray(), "autosave", "melonds")
        failAfterUpload = true
        assertNotNull(runCatching { library().playServerSave(GAME, player, chosen.id.toString()) }.exceptionOrNull())
        assertEquals("current", Files.readString(data.slotFile(ROM, "sav")))
        assertTrue(SaveSelection(data.romSaves(ROM)).pending())
        failAfterUpload = false
        events.clear()
        library().syncPending()
        assertEquals("choice", Files.readString(data.slotFile(ROM, "sav")))
        assertEquals(md5File(data.slotFile(ROM, "sav")), data.ledger(ROM).slot("sav")?.syncedHash)
        assertFalse(SaveSelection(data.romSaves(ROM)).pending())
        assertEquals(listOf("sync"), events) // Recovery never repeats overwrite.
        assertTrue(server.any { bytes[it.id]?.contentEquals("current".toByteArray()) == true })
        assertTrue(server.any { it.id == chosen.id })
    }

    @Test fun ledgerWriteFailureAfterPromotionRetainsTheIntentAndRecovers() = runBlocking {
        hold("current")
        val chosen = add("choice".toByteArray(), "autosave", "melonds")
        val upload = ops.onUploadSave
        val ledger = data.romSaves(ROM).resolve(SaveLedger.FILE_NAME)
        val before = ledger.resolveSibling("before-ledger.json")
        ops.onUploadSave = { rom, name, slot, emulator, device, hash, content ->
            val id = upload(rom, name, slot, emulator, device, hash, content)
            Files.move(ledger, before)
            Files.createDirectory(ledger)
            id
        }
        assertNotNull(runCatching { library().playServerSave(GAME, player, chosen.id.toString()) }.exceptionOrNull())
        assertEquals("choice", Files.readString(data.slotFile(ROM, "sav")))
        assertTrue(SaveSelection(data.romSaves(ROM)).pending())
        Files.delete(ledger)
        Files.move(before, ledger)
        ops.onUploadSave = upload
        library().syncPending()
        assertFalse(SaveSelection(data.romSaves(ROM)).pending())
        assertEquals(md5File(data.slotFile(ROM, "sav")), data.ledger(ROM).slot("sav")?.syncedHash)
        assertTrue(server.any { bytes[it.id]?.contentEquals("current".toByteArray()) == true })
        assertTrue(server.any { it.id == chosen.id })
    }

    @Test fun deathAfterInstallingTheSlotButBeforeWritingItsLedgerIsRepeatable() = runBlocking {
        hold("current")
        val selected = staged("choice")
        add("choice".toByteArray(), "sav", "melonds", at = 100)
        writeDurably(data.slotFile(ROM, "sav"), "choice".toByteArray())
        library().syncPending()
        assertFalse(selected.pending())
        assertEquals("choice", Files.readString(data.slotFile(ROM, "sav")))
        assertEquals(md5File(data.slotFile(ROM, "sav")), data.ledger(ROM).slot("sav")?.syncedHash)
    }

    @Test fun deathBeforeUploadingDoesNotReplayTheOverwrite() = runBlocking {
        hold("current")
        staged("choice")
        events.clear()
        library().syncPending()
        assertEquals("current", Files.readString(data.slotFile(ROM, "sav")))
        assertEquals(listOf("sync"), events)
        assertFalse(SaveSelection(data.romSaves(ROM)).pending())
    }

    @Test fun aNewerServerHeadAfterAnAmbiguousUploadWinsWithoutReplay() = runBlocking {
        hold("current")
        staged("choice")
        add("choice".toByteArray(), "sav", "melonds", at = 100)
        add("other device advanced".toByteArray(), "sav", "melonds", at = 200)
        library().syncPending()
        assertFalse(events.any { it.startsWith("upload") })
        assertEquals("current", Files.readString(data.slotFile(ROM, "sav"))) // Normal sync owns the next negotiation.
        assertTrue(server.any { bytes[it.id]?.contentEquals("choice".toByteArray()) == true })
        assertTrue(server.any { bytes[it.id]?.contentEquals("current".toByteArray()) == true })
    }

    @Test fun localProgressAfterAnInterruptedChoiceIsNeverReplacedByRecovery() = runBlocking {
        hold("current")
        staged("choice")
        add("choice".toByteArray(), "sav", "melonds", at = 100)
        writeDurably(data.slotFile(ROM, "sav"), "new progress".toByteArray())
        library().syncPending()
        assertEquals("new progress", Files.readString(data.slotFile(ROM, "sav")))
        assertFalse(events.any { it.startsWith("upload") })
        assertTrue(server.any { bytes[it.id]?.contentEquals("new progress".toByteArray()) == true })
    }

    @Test fun aServerRetentionCapCannotPruneTheCurrentSaveDuringPlayOrCopy() = runBlocking {
        hold("current")
        val source = add("choice".toByteArray(), "autosave", "melonds")
        pruneSlot = true
        library().playServerSave(GAME, player, source.id.toString())
        assertTrue(server.any { it.slot == null && bytes[it.id]?.contentEquals("current".toByteArray()) == true })
        assertTrue(server.any { it.slot == "sav" && bytes[it.id]?.contentEquals("choice".toByteArray()) == true })
        add("destination progress".toByteArray(), "other-slot", "argosy")
        library().copyServerSave(GAME, source.id.toString(), "other-slot", "argosy", player)
        assertTrue(server.any { it.slot == null && bytes[it.id]?.contentEquals("destination progress".toByteArray()) == true })
        assertTrue(server.any { it.id == source.id })
    }

    @Test fun aFailedArchiveRefusesPromotionAndARetryReusesAnAcknowledgedArchive() = runBlocking {
        hold("current")
        val source = add("choice".toByteArray(), "autosave", "melonds")
        val archive = ops.onArchive
        ops.onArchive = { save, device, hash, content ->
            archive(save, device, hash, content)
            throw RommUnavailable("Archive response lost")
        }
        assertNotNull(runCatching { library().playServerSave(GAME, player, source.id.toString()) }.exceptionOrNull())
        assertEquals("current", Files.readString(data.slotFile(ROM, "sav")))
        assertFalse(events.any { it.startsWith("upload") })
        ops.onArchive = { _, _, _, _ -> error("Must reuse the existing archive") }
        library().playServerSave(GAME, player, source.id.toString())
        assertEquals("choice", Files.readString(data.slotFile(ROM, "sav")))
        assertEquals(1, events.count { it.startsWith("archive") })
    }

    @Test fun foreignSlotCopyUsesItsLatestEmulatorAndLeavesLocalFilesAndLedgerAlone() = runBlocking {
        hold("current")
        val source = add("choice".toByteArray(), "sav", "melonds")
        val destination = add("old target".toByteArray(), "autosave", "argosy")
        val ledger = data.ledger(ROM).slots()
        assertTrue(library().copyServerSave(GAME, source.id.toString(), "autosave", "argosy", player).isEmpty())
        assertTrue(events.contains("upload:autosave:argosy"))
        assertEquals("current", Files.readString(data.slotFile(ROM, "sav")))
        val after = data.ledger(ROM).slots()
        assertEquals(ledger.mapValues { it.value.copy(syncedAtMillis = null) }, after.mapValues { it.value.copy(syncedAtMillis = null) })
        assertTrue(after.getValue("sav").syncedAtMillis!! >= ledger.getValue("sav").syncedAtMillis!!)
        assertTrue(server.any { it.id == source.id })
        assertTrue(server.any { it.id == destination.id })
    }

    @Test fun copyIntoThePlayersOwnSlotAlsoCommitsLocalBytesAndLedger() = runBlocking {
        hold("current")
        val source = add("choice".toByteArray(), "autosave", "melonds")
        assertEquals("sav", library().copyServerSave(GAME, source.id.toString(), "sav", "melonds", player).single().slot)
        assertEquals("choice", Files.readString(data.slotFile(ROM, "sav")))
        assertEquals(md5File(data.slotFile(ROM, "sav")), data.ledger(ROM).slot("sav")?.syncedHash)
    }

    @Test fun changedDestinationOrUnconfiguredPlayerRefusesWithoutUpload() = runBlocking {
        hold("current")
        val source = add("choice".toByteArray(), "sav", "melonds")
        add("old target".toByteArray(), "autosave", "new-emulator")
        assertNotNull(runCatching { library().copyServerSave(GAME, source.id.toString(), "autosave", "old-emulator", player) }.exceptionOrNull())
        val missing = object : Player by player { override fun saveDeclarations(game: Game) = listOf(SaveDeclaration("sav", null)) }
        assertNotNull(runCatching { library().playServerSave(GAME, missing, source.id.toString()) }.exceptionOrNull())
        assertFalse(events.any { it.startsWith("upload") })
    }

    @Test fun edenSavedataListsAndCopiesWithTheSameTitleRoot() = runBlocking {
        val eden = app.foldcade.plugins.eden.EdenPlayer().apply { bindSaveFolder("content://eden/tree/root") }
        val game = GAME.copy(platformId = eden.platformId)
        val content = edenZip("other device")
        val source = add(content, "savedata", "eden")
        val library = library()
        assertEquals(source.id.toString(), library.serverSaves(game, eden).single().id)
        val placed = library.copyServerSave(game, source.id.toString(), "savedata", "eden", eden)
        assertEquals("savedata", placed.single().slot)
        assertArrayEquals(content, Files.readAllBytes(data.slotFile(ROM, "savedata")))
        assertEquals("eden", data.ledger(ROM).slot("savedata")!!.emulator)
        assertTrue(server.any { it.id == source.id })
    }

    @Test fun peanutsUsesAnExistingEdenHeadWithoutRewritingItAndPromotesAnOlderSaveIntoThatSameSlot() = runBlocking {
        val peanuts = app.foldcade.plugins.recomp.RecompEntry().players
            .filterIsInstance<app.foldcade.plugins.recomp.PeanutsRecompPlayer>().single().apply {
                bindSaveFolder("content://com.android.externalstorage.documents/tree/primary%3APeanuts%20Saves")
            }
        val game = GAME.copy(platformId = "nintendo-switch", label = "Super Mario Odyssey")
        val old = add(edenZip("old", "0100000000010000"), "savedata", "eden")
        val head = add(edenZip("newer", "0100000000010000"), "savedata", "eden")
        val library = library()
        library.playServerSave(game, peanuts, head.id.toString())
        assertEquals(listOf(old, head), server)
        assertEquals(peanuts.id, library.saves(game).slots.single().lastPlayerId)
        library.copyServerSave(game, old.id.toString(), "savedata", peanuts.id, peanuts)
        assertEquals(listOf("upload:savedata:eden"), events.filter { it.startsWith("upload:") })
        assertEquals(old.contentHash, server.last().contentHash)
        assertTrue(server.any { it.slot == null && it.contentHash == head.contentHash })
        assertEquals(peanuts.id, library.saves(game).slots.single().lastPlayerId)
    }

    @Test fun twoEdenDevicesChangedShowsTheExistingConflictAndBackKeepsBothZips() = runBlocking {
        val eden = app.foldcade.plugins.eden.EdenPlayer().apply { bindSaveFolder("content://eden/tree/root") }
        val game = GAME.copy(platformId = eden.platformId)
        val local = edenZip("local device advanced")
        val remote = edenZip("other device advanced")
        val slot = data.slotFile(ROM, "savedata")
        writeDurably(slot, local)
        val source = add(remote, "savedata", "eden")
        val localCopy = root.resolve("local-eden.zip")
        val remoteCopy = root.resolve("remote-eden.zip")
        ops.onSync = { _, _, _, _ ->
            writeDurably(localCopy, local)
            writeDurably(remoteCopy, remote)
            writeDurably(slot, remote)
            report().copy(keptBoth = listOf(KeptBoth(ROM, "savedata", null, source.id, slot,
                localEmulator = "eden", remoteEmulator = "eden", localCopy = localCopy, remoteCopy = remoteCopy)))
        }
        val library = library()
        assertNotNull(runCatching { library.playServerSave(game, eden, source.id.toString()) { events += "commit-hook" } }.exceptionOrNull())
        assertFalse(events.contains("commit-hook"))
        val conflict = library.pendingSaveConflicts().single()
        assertEquals("$ROM:savedata", conflict.id)
        // The shell maps Back to DecideLater; it leaves the two copies and reopens next launch.
        library.resolveSaveConflict(conflict.id, SaveConflictChoice.DecideLater)
        assertTrue(library.pendingSaveConflicts().isEmpty())
        assertArrayEquals(local, Files.readAllBytes(localCopy))
        assertArrayEquals(remote, Files.readAllBytes(remoteCopy))
        assertArrayEquals(remote, Files.readAllBytes(slot))
        library.reopenDeferredSaveConflicts()
        assertEquals(conflict.id, library.pendingSaveConflicts().single().id)
    }

    private fun edenZip(text: String, titleId: String = "0100755017EE0000"): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use {
            it.putNextEntry(ZipEntry("$titleId/systemdata"))
            it.write(text.toByteArray())
            it.closeEntry()
        }
    }.toByteArray()

    private fun library(): RommLibrary {
        val wiring = RommWiring(ORIGIN, RommTokenSource { token }, root.resolve("cache"), root.resolve("data"),
            saveBytes = SaveBytes { Files.readAllBytes(java.nio.file.Paths.get(java.net.URI(it))) })
        wiring.open = { _, _ -> ops }
        return RommLibrary(RommGate { wiring })
    }

    private fun staged(text: String): SaveSelection {
        val selection = SaveSelection(data.romSaves(ROM))
        writeDurably(selection.staged, text.toByteArray())
        selection.begin("sav", "melonds", md5File(selection.staged), rommSaveHash(text.toByteArray())!!, md5File(data.slotFile(ROM, "sav")))
        return selection
    }

    private fun hold(text: String, synced: Boolean = true) {
        writeDurably(data.slotFile(ROM, "sav"), text.toByteArray())
        if (synced) {
            data.ledger(ROM).markSynced("sav", md5File(data.slotFile(ROM, "sav")), "melonds")
            if (server.none { bytes[it.id]?.contentEquals(text.toByteArray()) == true }) add(text.toByteArray(), "sav", "melonds", at = 0)
        } else data.ledger(ROM).update("sav") { null }
    }

    private fun syncNormally() {
        ops.onSync = { _, held, _, _ ->
            events += "sync"
            held.forEach { save ->
                val content = Files.readAllBytes(save.file)
                if (server.none { bytes[it.id]?.contentEquals(content) == true }) add(content, save.slot, save.emulator, at = 0)
                data.ledger(ROM).markSynced(save.slot!!, md5File(save.file), save.emulator)
            }
            report()
        }
    }

    private fun add(content: ByteArray, slot: String?, emulator: String?, id: Long = nextId++, at: Long = id): RommSave {
        val save = RommSave(id, ROM, "save.sav", slot, emulator, rommSaveHash(content), Instant.ofEpochSecond(at), content.size.toLong(), null, emptyList(), null)
        server += save
        bytes[id] = content
        return save
    }

    private fun report() = SaveSyncReport(1, "5.4.1", emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), true)
    private fun zip(level: Int = 6): ByteArray = ByteArrayOutputStream().also { out -> ZipOutputStream(out).use { it.setLevel(level); it.putNextEntry(ZipEntry("sdmc/save.bin").apply { time = 0 }); it.write("progress".toByteArray()); it.closeEntry() } }.toByteArray()
    companion object {
        const val ROM = 1234L
        const val ORIGIN = "https://romm.example"
        val GAME = Game("romm", ROM.toString(), "nintendo-ds", Availability.Cached, "Mario")
    }
}
