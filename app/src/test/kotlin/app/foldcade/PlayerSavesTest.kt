package app.foldcade

import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.FirmwareBytes
import app.foldcade.api.plugin.FirmwareOffer
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.GameFileReader
import app.foldcade.plugins.emulators.EmulatorsEntry
import app.foldcade.plugins.emulators.FlycastPlayer
import app.foldcade.plugins.emulators.M64PlusPlayer
import app.foldcade.plugins.emulators.M64Location
import app.foldcade.api.plugin.LaunchRequest
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.api.plugin.PlacedSave
import app.foldcade.api.plugin.Player
import app.foldcade.api.plugin.PlayerIntent
import app.foldcade.api.plugin.SaveDeclaration
import app.foldcade.api.plugin.StartDisplay
import app.foldcade.language.FolderRef
import app.foldcade.language.RegressionContext
import app.foldcade.plugins.duckstation.DuckStationPlayer
import app.foldcade.plugins.duckstation.DuckStationCardSettings
import app.foldcade.plugins.recomp.RecompEntry
import app.foldcade.plugins.recomp.UnleashedRecompPlayer
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.Assert.assertArrayEquals
import kotlinx.coroutines.runBlocking

class PlayerSavesTest {
    private lateinit var backups: Path
    private val docs = FakeDocuments()
    private val marks = MemoryMarks()
    private lateinit var saves: PlayerSaves

    @Before
    fun setUp() {
        backups = Files.createTempDirectory("player-save-backups")
        saves = PlayerSaves(docs, marks, backups, backups.resolveSibling(backups.fileName.toString() + "-handover"))
        docs.names[ROM_URI] = "Mario Kart DS (USA).nds"
    }

    @After
    fun tearDown() {
        backups.toFile().deleteRecursively()
    }

    private val duckId = folderDocumentId(DuckStationPlayer.DATA_FOLDER)
    private val duckRoot = folderDocumentUri(treeUri(DEBUG_SAVES, DATA_ID), duckId)

    @Test fun onlyTheSameResolvedGameCubeFolderAllowsAStopAfterReadBack() {
        fun filter() = object : app.foldcade.api.plugin.SaveArchiveFilter {
            override val headerSize = 6
            override fun accepts(path: String, header: ByteArray) = true
        }
        val player = app.foldcade.plugins.dolphin.DolphinPlayer()
        val card = SaveSpot(app.foldcade.plugins.dolphin.DolphinPlayer.SLOT, "content://card", "game.zip",
            folders = listOf(app.foldcade.api.plugin.SaveFolderPart("A", "GC/JAP/Card A")), filter = filter())
        val pending = LibraryReturn("romm", GAME, player, listOf(card), ROM_URI)
        assertTrue(pending.hasGameCubeFolderCard(listOf(card.copy(filter = filter()))))
        val recovered = pending.copy(spots = listOf(card.copy(filter = null)))
        assertFalse(recovered.hasGameCubeFolderCard())
        assertTrue(recovered.hasGameCubeFolderCard(listOf(card.copy(filter = filter()))))
        assertFalse(pending.hasGameCubeFolderCard(listOf(card.copy(folderUri = "content://other"))))
        assertFalse(pending.hasGameCubeFolderCard(listOf(card.copy(filter = null))))
        assertFalse(pending.copy(spots = emptyList()).hasGameCubeFolderCard())
        assertFalse(pending.copy(spots = listOf(card.copy(folders = emptyList()))).hasGameCubeFolderCard())
        assertFalse(pending.copy(player = app.foldcade.plugins.dolphin.DolphinLaunchPlayer("wii")).hasGameCubeFolderCard())
    }

    @Test fun onlyConfirmedOwnCardDirectoriesUseTheBridge() {
        fun route(vararg paths: String?, root: String = duckRoot) = DuckStationSaveEvidence(
            paths.map { DuckStationCardSettings(it, "PerGameTitle", null, null) }, root, "app.foldcade"
        ).ownCardRoot()
        val hosted = "/android_content/app.foldcade.saves/tree@foldcade/duckstation"
        assertEquals(duckRoot, route(null))
        assertEquals(duckRoot, route("memcards", "./memcards/", "/storage/emulated/0/${duckId.removePrefix("primary:")}/memcards"))
        assertNull(route(hosted))
        assertNull(route("/sdcard/PS1/memcards"))
        assertNull(route(null, hosted))
        assertNull(route(null, root = DuckStationPlayer.DATA_FOLDER))
        assertNull(route(null, root = folderDocumentUri(duckRoot, "$DATA_ID/other/files")))
    }

    @Test fun bridgeRequiresTitleNamedSlotOneCardsIncludingGameOverrides() {
        fun route(vararg types: String) = DuckStationSaveEvidence(
            types.map { DuckStationCardSettings(null, it, null, null) }, duckRoot, "app.foldcade"
        ).ownCardRoot()

        assertEquals(duckRoot, route("PerGameTitle"))
        assertEquals(duckRoot, route("PerGameFileTitle"))
        assertEquals(duckRoot, route("PerGameTitle", "PerGameFileTitle"))
        for (type in listOf("Shared", "PerGame", "None", "NonPersistent")) {
            assertNull(route(type))
            assertNull(route("PerGameTitle", type))
        }
    }

    @Test fun failedConfigReadsCannotSwitchToAnOldHostedCard() {
        val player = DuckStationPlayer()
        val hosted = treeUri("app.foldcade.saves", "foldcade:duckstation")
        player.bindHostedFolder(hosted, true)
        val ini = "settings.ini"
        var modified = 1L
        var changing = false
        val documents = object : SaveDocuments by docs {
            override fun children(folderUri: String, path: String): List<SaveChild> {
                val file = docs.find(folderUri, ini) ?: return emptyList()
                return listOf(SaveChild(ini, file, false, docs.bytes(folderUri, ini)!!.size.toLong(), modified))
            }
            override fun readBounded(uri: String, limit: Int): ByteArray? {
                if (changing) modified++
                return docs.readBounded(uri, limit)
            }
        }
        val access = DocumentSaveFolder(documents, duckRoot, allowWrite = false) { _, _ -> error("No writes") }
        fun scan() {
            val config = readStableDuckStationConfig(access, duckRoot, "app.foldcade")
            player.updateCardRoot(true, config?.second)
        }
        fun folder() = saves.spotsForFileName(player, GAME, "Crash.chd").single().folderUri

        scan()
        assertNull(player.cardDataRoot)
        docs.put(duckRoot, ini, "[MemoryCards]\nCard1Type=PerGameTitle")
        scan()
        assertEquals(duckRoot, folder())
        docs.put(duckRoot, ini, "[MemoryCards]\nDirectory=$hosted")
        changing = true
        scan()
        assertEquals(duckRoot, folder())
        changing = false
        docs.unreadable.add("$duckRoot/$ini")
        scan()
        assertEquals(duckRoot, folder())
        docs.unreadable.clear()
        scan()
        assertEquals(hosted, folder())
        docs.put(duckRoot, ini, "[MemoryCards]")
        scan()
        assertEquals(duckRoot, folder())
        player.updateCardRoot(false, null)
        assertNull(player.cardDataRoot)
    }

    @Test fun bridgeAndHostedCardsShareSlotAndTitleButOnlyBridgeUsesMemcards() {
        val player = DuckStationPlayer()
        val hosted = treeUri("app.foldcade.saves", "foldcade:duckstation")
        val rom = "PS1/Final*Fantasy VII (USA).m3u"
        val card = "Final_Fantasy VII (USA)_1.mcd"
        fun spot() = saves.spotsForFileName(player, GAME, rom).single()
        player.cardDataRoot = duckRoot
        assertEquals(SaveSpot("card1", duckRoot, "memcards/$card"), spot())
        assertNull(playerSaveIssue(player, null, null))
        assertNull(saveLaunchOffer(player, true))
        player.bindHostedFolder(hosted, true)
        assertEquals(duckRoot, spot().folderUri)
        player.cardDataRoot = null
        assertEquals(SaveSpot("card1", hosted, card), spot())
        player.bindHostedFolder(hosted, false)
        assertTrue(saves.spotsForFileName(player, GAME, rom).isEmpty())
        assertTrue(saveLaunchOffer(player, true) is SaveLaunchOffer.Setup)
    }

    @Test fun retroDsRestoresAndReadsOnlyItsOwnFileWhileClosed() {
        val documents = object : SaveDocuments by docs {
            override fun children(folderUri: String, path: String) = docs.folders[folderUri].orEmpty().map { (name, bytes) ->
                SaveChild(name, "$folderUri/$name", false, bytes.size.toLong())
            }
        }
        var running = false
        val sync = PlayerSaves(documents, marks, backups, backups.resolve("handover"), dsIdle = {
            assertEquals(app.foldcade.plugins.gbads.DsApp.Retro, it)
            if (running) throw HokkaidoNotPlaced(it.stillOpen)
        })
        for (player in app.foldcade.plugins.gbads.RetroDsEntry().players) {
            player.bindBridge(null)
            val game = GAME.copy(platformId = player.platformId)
            val spot = SaveSpot("retrods", treeUri("test", "primary:${player.platformId}"), "Game.srm")
            val image = ByteArray(if (player.platformId == "snes") 8192 else 131072) { it.toByte() }
            docs.library["lib://retrods"] = image
            val placed = PlacedSave("retrods", "lib://retrods", md5Hex(image))
            assertTrue(sync.place("romm", game, player, listOf(spot), listOf(placed)))
            assertArrayEquals(image, sync.readSpot(spot, strict = true)!!.first)
            running = true
            org.junit.Assert.assertThrows(HokkaidoNotPlaced::class.java) { sync.readSpot(spot, strict = true) }
            running = false
            docs.putBytes(spot.folderUri, spot.fileName, image.reversedArray())
            assertArrayEquals(image.reversedArray(), sync.readSpot(spot, strict = true)!!.first)
        }
    }

    @Test fun firstRestoreCreatesTheCardAndReadsBackThroughTheSameUnit() {
        val player = DuckStationPlayer()
        val grant = SaveFolderGrant(folderGrantUri(duckRoot), true, true, bridgePackages = player.packageNames.toSet())
        val finder = SaveFolderFinder(listOf(grant), { true }, { listOf("settings.ini") }, { false }, { false })
        assertEquals(duckRoot, finder.find(player).folder)
        assertFalse(finder.fits(player, DuckStationPlayer.DATA_FOLDER))
        player.cardDataRoot = duckRoot
        val name = "Crash_1.mcd"
        val path = "memcards/$name"
        val card = folderDocumentUri(duckRoot, "$duckId/$path")
        val documents = object : SaveDocuments by docs {
            override fun children(folderUri: String, path: String): List<SaveChild> {
                val bytes = docs.read(card) ?: return emptyList()
                return if (path.isEmpty()) listOf(SaveChild("memcards", "", true, 0))
                    else listOf(SaveChild(name, card, false, bytes.size.toLong()))
            }
            override fun create(folderUri: String, name: String) = card.takeIf { folderUri == duckRoot && name == path }
        }
        val bridge = SaveBridge(DeviceTransport { _, _, pkg, extras ->
            assertEquals(DuckStationPlayer.PACKAGE, pkg)
            assertEquals("$duckId/$path", extras["document"])
            mapOf("ok" to true, "root" to "granted", "installed" to true, "game" to false, "open" to false, "journal" to false)
        }) { it == duckRoot }
        val sync = PlayerSaves(documents, marks, backups, backups.resolve("handover"), bridge = bridge)
        val spots = sync.spotsForFileName(player, GAME, "Crash.chd")
        assertNull(sync.readSpot(spots.single(), strict = true))
        val image = ByteArray(128 * 1024) { it.toByte() }
        docs.library["lib://card"] = image
        assertTrue(sync.place("romm", GAME, player, spots, listOf(PlacedSave("card1", "lib://card", md5Hex(image)))))
        assertArrayEquals(image, sync.readSpot(spots.single(), strict = true)!!.first)
    }

    @Test fun bridgeBiosPublishesTheSelectedBytesAtTheirFinalNameOnlyOnce() {
        val name = "bios/scph.bin"
        val image = ByteArray(512 * 1024) { it.toByte() }
        val target = folderDocumentUri(duckRoot, "$duckId/$name")
        val documents = object : SaveDocuments by docs {
            override fun createFolder(folderUri: String, name: String) = folderUri == duckRoot && name == "bios"
            override fun create(folderUri: String, name: String): String = error("No placeholder")
        }
        val player = DuckStationPlayer()
        val bridge = SaveBridge(DeviceTransport { _, _, _, _ -> error("Unexpected status call") }) { it == duckRoot }
        val sync = PlayerSaves(documents, marks, backups, backups.resolve("handover"), bridge = bridge)
        val file = FirmwareBytes("scph.bin", ROM_URI)
        // Stand in for a known BIOS after hash selection without shipping a BIOS fixture.
        fun publish(selected: ByteArray = image) = sync.placeSelectedFirmware(
            player, duckRoot, listOf(file to FirmwareOffer(file.name, selected)), {}
        )
        val oversized = ByteArray(player.firmwareHeaderSize)
        docs.library[ROM_URI] = oversized
        assertTrue(publish(oversized).isEmpty())
        docs.library[ROM_URI] = image.copyOf().apply { this[lastIndex]++ }
        assertTrue(publish().isEmpty())
        docs.library[ROM_URI] = image
        assertEquals(listOf(name), publish())
        assertArrayEquals(image, docs.read(target))
        docs.put(duckRoot, name, "existing")
        assertTrue(publish().isEmpty())
        assertEquals(1, docs.writes)
    }

    @Test fun m64ReusesOnlyAnUnchangedRomAtTheSameUri() {
        val player = EmulatorsEntry().players.filterIsInstance<M64PlusPlayer>().first()
        val pkg = player.packageNames.first()
        val location = M64Location(pkg, folderDocumentUri(treeUri(DEBUG_SAVES, APP_DATA_ID), "appdata:$pkg/files/GameData"), "", true, false)
        player.bind(location, true)
        var version: Pair<Long, Long>? = 64L to 1L
        var reads = 0
        val documents = object : SaveDocuments by docs {
            override fun displayName(uri: String) = "game.z64"
            override fun fileVersion(uri: String) = version
        }
        val reader = object : GameFileReader {
            override fun read(offset: Long, length: Int) = ByteArray(version?.first?.toInt() ?: 64).apply {
                reads++
                byteArrayOf(0x80.toByte(), 0x37, 0x12, 0x40).copyInto(this)
            }
        }
        val flow = PlayerSaves(documents, marks, backups, backups.resolve("handover"), gameFile = { reader },
            m64Name = { _, _ -> "Game" }, m64Route = { location to "app.foldcade.thor.debug" })
        val game = Game("romm", "12", "n64", Availability.Cached, "Test")
        fun resolve(uri: String = ROM_URI) = assertEquals(4, flow.spots(player, game, LaunchTarget.ContentUri(uri)).size)
        resolve()
        resolve()
        assertEquals(1, reads)
        resolve("$ROM_URI-2")
        version = 64L to 2L
        resolve()
        version = 68L to 2L
        resolve()
        assertEquals(4, reads)
        version = null
        resolve()
        resolve()
        assertEquals(6, reads)
    }

    @Test fun m64ChecksTheCurrentModeAndExitBeforeBothPlacementAndCapture() {
        val player = EmulatorsEntry().players.filterIsInstance<M64PlusPlayer>().single { M64PlusPlayer.AE in it.packageNames }
        val pkg = M64PlusPlayer.AE
        val game = Game("romm", "12", "n64", Availability.Cached, "Test")
        val target = LaunchTarget.ContentUri(ROM_URI)
        val reader = object : GameFileReader {
            override fun read(offset: Long, length: Int) = ByteArray(64).apply {
                byteArrayOf(0x80.toByte(), 0x37, 0x12, 0x40).copyInto(this)
                "GAME".toByteArray().copyInto(this, 32)
            }
        }
        val internal = folderDocumentUri(treeUri(DEBUG_SAVES, APP_DATA_ID), "appdata:$pkg/files/GameData")
        val external = treeUri(SharedPaths.EXTERNAL_STORAGE_AUTHORITY, "primary:M64Plus/GameData")
        var busy = false
        var unknown = false
        var core = false
        val bridge = SaveBridge(DeviceTransport { authority, method, arg, extras ->
            assertEquals(pkg, arg)
            if (method == "app.status") {
                assertEquals("app.foldcade.thor.debug.device", authority)
                if (unknown) null else mapOf("ok" to true, "running" to busy)
            } else {
                assertEquals("saves.status", method)
                assertEquals(DEBUG_SAVES, authority)
                if (player.location?.uri == internal)
                    assertTrue((extras["document"] as String).startsWith("appdata:$pkg/files/GameData/GAME."))
                else assertTrue(extras.isEmpty())
                mapOf("ok" to true, "root" to "granted", "installed" to true, "journal" to false, "game" to core, "open" to busy)
            }
        }) { it == internal || it == folderDocumentUri(treeUri(DEBUG_SAVES, APP_DATA_ID), "appdata:$pkg/files") }
        val files = folderDocumentUri(treeUri(DEBUG_SAVES, APP_DATA_ID), "appdata:$pkg/files")
        var stranded: String? = null
        var privateMissing = false
        var unreadable: String? = null
        val documents = object : SaveDocuments by docs {
            override fun children(folderUri: String, path: String): List<SaveChild>? {
                if (folderUri == unreadable) return null
                if (folderUri == files) {
                    if (privateMissing) return emptyList()
                    val relative = stranded ?: return if (path.isEmpty()) listOf(SaveChild("GameData", "", true, 0)) else emptyList()
                    val child = relative.removePrefix(if (path.isEmpty()) "" else "$path/")
                    return listOf(SaveChild(child.substringBefore('/'), "", '/' in child, 0))
                }
                return docs.folders[folderUri].orEmpty().map { (file, bytes) ->
                    SaveChild(file, "$folderUri/$file", false, bytes.size.toLong())
                }
            }
        }
        val flow = PlayerSaves(documents, marks, backups, backups.resolve("handover"), bridge = bridge, gameFile = { reader },
            m64Name = { _, rom -> rom.header }, m64Route = { player.location?.let { it to "app.foldcade.thor.debug" } })
        for ((folder, ext) in listOf(internal to "eep", external to "sra")) {
            player.bind(M64Location(pkg, folder, "GameData/", false, false), true)
            org.junit.Assert.assertThrows(UnresolvedSaveNotPlaced::class.java) {
                flow.spots(player, game, target, forLaunch = true)
            }
            unreadable = folder
            org.junit.Assert.assertThrows(UnresolvedSaveNotPlaced::class.java) {
                flow.spots(player, game, target, forLaunch = true)
            }
            unreadable = null
            player.bind(player.location!!.copy(prefix = ""), true)
            assertEquals(4, flow.spots(player, game, target).size)
            player.bind(player.location!!.copy(flat = true), true)
            val spots = flow.spots(player, game, target)
            val spot = spots.single { it.slot == "m64-$ext" }
            val bytes = ByteArray(if (ext == "eep") 2048 else 32768) { 1 }
            docs.library["incoming"] = bytes
            val placed = listOf(PlacedSave(spot.slot, "incoming", md5Hex(bytes)))
            busy = true
            org.junit.Assert.assertThrows(HokkaidoNotPlaced::class.java) { flow.place("romm", game, player, spots, placed) }
            assertNull(docs.bytes(folder, spot.fileName))
            busy = false
            if (folder == external) {
                privateMissing = true
                org.junit.Assert.assertThrows(HokkaidoNotPlaced::class.java) { flow.place("romm", game, player, spots, placed) }
                assertNull(docs.bytes(folder, spot.fileName))
                privateMissing = false
                unreadable = files
                org.junit.Assert.assertThrows(SaveNotPlaced::class.java) { flow.place("romm", game, player, spots, placed) }
                unreadable = null
                stranded = "GameData/GAME.sra"
                val blocked = org.junit.Assert.assertThrows(HokkaidoNotPlaced::class.java) {
                    flow.place("romm", game, player, spots, placed)
                }
                assertEquals("Open the game in Mupen64Plus AE and exit it from its menu to finish saving.", blocked.detail)
                assertNull(docs.bytes(folder, spot.fileName))
                // A stranded later slot refuses the whole restore before an earlier slot is written.
                val eepSpot = spots.single { it.slot == "m64-eep" }
                val eep = ByteArray(2048) { 5 }
                docs.library["eep"] = eep
                org.junit.Assert.assertThrows(HokkaidoNotPlaced::class.java) {
                    flow.place("romm", game, player, spots, listOf(PlacedSave(eepSpot.slot, "eep", md5Hex(eep))) + placed)
                }
                assertNull(docs.bytes(folder, eepSpot.fileName))
                stranded = null
            }
            assertTrue(flow.place("romm", game, player, spots, placed))
            assertArrayEquals(bytes, docs.bytes(folder, "GAME.$ext"))
            if (ext == "eep") {
                val replacement = ByteArray(512) { 3 }
                val truncated = ByteArray(12)
                docs.library["replacement"] = replacement
                docs.library["truncated"] = truncated
                for (later in listOf("sra", "fla", "mpk")) {
                    val batch = listOf(
                        PlacedSave(spot.slot, "replacement", md5Hex(replacement)),
                        PlacedSave("m64-$later", "truncated", md5Hex(truncated)),
                    )
                    val changed = mutableListOf<String>()
                    assertFalse(flow.place("romm", game, player, spots, batch, changed))
                    assertArrayEquals(bytes, docs.bytes(folder, spot.fileName))
                    assertNull(docs.bytes(folder, "GAME.$later"))
                    assertTrue(changed.isEmpty())
                }
            }
            val progress = bytes.clone().apply { this[1] = 2 }
            docs.putBytes(folder, spot.fileName, progress)
            busy = true
            org.junit.Assert.assertThrows(HokkaidoNotPlaced::class.java) { flow.changedSince("romm", game, player, spots) }
            busy = false
            assertEquals(md5Hex(progress), flow.changedSince("romm", game, player, spots).slots.single().contentHash)
            core = true
            org.junit.Assert.assertThrows(HokkaidoNotPlaced::class.java) { flow.readSpot(spot) }
            core = false
            if (folder == external) {
                stranded = "GameData/GAME.sra"
                org.junit.Assert.assertThrows(HokkaidoNotPlaced::class.java) { flow.changedSince("romm", game, player, spots) }
                player.bind(player.location!!.copy(flat = false, prefix = "GameData/"), true)
                stranded = "GameData/Title/SramData/GAME.sra"
                val nested = spot.copy(fileName = "GameData/Title/SramData/GAME.sra")
                org.junit.Assert.assertThrows(HokkaidoNotPlaced::class.java) { flow.checkBridge(nested, writing = false) }
                org.junit.Assert.assertThrows(HokkaidoNotPlaced::class.java) {
                    flow.checkBridge(nested.copy(fileName = "GameData/Other/SramData/GAME.sra"), writing = true)
                }
                flow.checkBridge(nested.copy(fileName = "GameData/Title/SramData/Other.sra"), writing = true)
                player.bind(player.location!!.copy(flat = true, prefix = ""), true)
                stranded = null
                privateMissing = true
                org.junit.Assert.assertThrows(HokkaidoNotPlaced::class.java) { flow.changedSince("romm", game, player, spots) }
                privateMissing = false
                unreadable = files
                org.junit.Assert.assertThrows(SaveNotPlaced::class.java) { flow.changedSince("romm", game, player, spots) }
                unreadable = null
                unknown = true
                org.junit.Assert.assertThrows(HokkaidoNotPlaced::class.java) { flow.readSpot(spot) }
                unknown = false
            }
            player.bind(player.location!!.copy(uri = if (folder == internal) external else internal), true)
            org.junit.Assert.assertThrows(HokkaidoNotPlaced::class.java) { flow.readSpot(spot) }
        }
    }

    @Test
    fun flycastOnlySyncsTheClosedPerGameCardThroughTheCurrentBridge() {
        val player = EmulatorsEntry().players.filterIsInstance<FlycastPlayer>().single()
        val game = Game("romm", "12", "dreamcast", Availability.Cached, "Test")
        val target = LaunchTarget.ContentUri(ROM_URI)
        val grant = SaveFolderGrant(treeUri(DEBUG_SAVES, DATA_ID), true, true, bridgePackages = setOf(FlycastPlayer.PACKAGE))
        assertFalse(player.supportsSaveSync(game))
        assertNull(flycastFolder(grant.copy(bridgePackages = setOf("other"))))
        assertNull(flycastFolder(grant.copy(uri = treeUri(SharedPaths.EXTERNAL_STORAGE_AUTHORITY, DATA_ID))))
        val folder = requireNotNull(flycastFolder(grant))
        player.bindBridge(folder)
        assertEquals("$FLYCAST_HOME/data", folderDocumentId(player.saveDeclarations(game).single().locationUri!!))
        val config = folderDocumentUri(folder, "$FLYCAST_HOME/emu.cfg")
        val name = "AB_123_vmu_save_A1.bin"
        docs.names[ROM_URI] = "game.gdi"
        val reader = object : GameFileReader {
            override fun read(offset: Long, length: Int) =
                "3\n1 0 4 2352 t1.bin 0\n2 400 0 2352 t2.raw 0\n3 45000 4 2048 t3.bin 0".toByteArray()
            override fun sibling(name: String) = object : GameFileReader {
                override fun read(offset: Long, length: Int) = ByteArray(2048).apply {
                    "SEGA SEGAKATANA ".toByteArray().copyInto(this)
                    "AB 123    ".toByteArray().copyInto(this, 64)
                }
            }.takeIf { name == "t3.bin" }
        }
        var open = false
        val bridge = SaveBridge(DeviceTransport { _, method, pkg, extras ->
            assertEquals("saves.status", method)
            assertEquals(FlycastPlayer.PACKAGE, pkg)
            assertEquals("$FLYCAST_HOME/data/$name", extras["document"])
            mapOf("ok" to true, "root" to "granted", "installed" to true, "journal" to false, "game" to false, "open" to open)
        }) { it == folder }
        val documents = object : SaveDocuments by docs {
            override fun children(folderUri: String, path: String) = docs.folders[folderUri].orEmpty().map { (file, bytes) ->
                SaveChild(file, "$folderUri/$file", false, bytes.size.toLong())
            }
        }
        val flow = PlayerSaves(documents, marks, backups, backups.resolve("handover"), bridge = bridge, gameFile = { reader })
        assertTrue(flow.hasFlycastCard(target))
        docs.names[ROM_URI] = "game.chd"
        assertFalse(flow.hasFlycastCard(target))
        docs.names[ROM_URI] = "game.gdi"
        assertTrue(flow.spots(player, game, target).isEmpty())
        docs.library[config] = "[AB 123]\nconfig.Dreamcast.AutoLoadState = yes".toByteArray()
        assertTrue(flow.spots(player, game, target, forLaunch = true).isEmpty())
        assertEquals("Turn off Auto Load State.", flow.unresolvedSpot(player, game, target).detail)
        docs.library[config] = byteArrayOf()
        val spots = flow.spots(player, game, target, forLaunch = true)
        assertEquals(listOf(SaveSpot(FlycastPlayer.SLOT, folder, name)), spots)
        val pending = LibraryReturn("romm", game, player, spots, ROM_URI)
        assertEquals(spots, returnSpots(flow, pending))
        docs.library[config] = "[config]\nPerGameVmu = no".toByteArray()
        org.junit.Assert.assertThrows(HokkaidoNotPlaced::class.java) { returnSpots(flow, pending) }
        docs.library[config] = byteArrayOf()
        val card = ByteArray(FlycastPlayer.CARD_SIZE) { 1 }
        docs.library["incoming"] = card
        val placed = listOf(PlacedSave(FlycastPlayer.SLOT, "incoming", md5Hex(card)))
        assertEquals(VmuStatus.Clear, flow.flycastCardStatus(emptyList()))
        assertEquals(VmuStatus.Clear, flow.flycastCardStatus(listOf(spots.single().copy(folderUri = "content://local/card"))))
        assertEquals(VmuStatus.Unverified, saves.flycastCardStatus(spots))
        val denied = SaveBridge(DeviceTransport { _, _, _, _ -> null }) { throw SecurityException() }
        assertEquals(VmuStatus.Unverified, PlayerSaves(documents, marks, backups, backups.resolve("handover"), bridge = denied).flycastCardStatus(spots))
        assertEquals(VmuStatus.Clear, flow.flycastCardStatus(spots))
        open = true
        assertEquals(VmuStatus.Open, flow.flycastCardStatus(spots))
        org.junit.Assert.assertThrows(HokkaidoNotPlaced::class.java) { flow.place("romm", game, player, spots, placed) }
        assertEquals(0, docs.writes)
        open = false
        assertTrue(flow.place("romm", game, player, spots, placed))
        assertArrayEquals(card, docs.bytes(folder, name))
        val progress = card.clone().apply { this[123] = 2 }
        docs.putBytes(folder, name, progress)
        open = true
        org.junit.Assert.assertThrows(HokkaidoNotPlaced::class.java) { flow.changedSince("romm", game, player, spots, strict = true) }
        open = false
        assertEquals(md5Hex(progress), flow.changedSince("romm", game, player, spots, strict = true).slots.single().contentHash)
        player.bindBridge(null)
        assertFalse(player.supportsSaveSync(game))
        assertTrue(flow.spots(player, game, target).isEmpty())
    }

    @Test
    fun aSpotIsTheFileThePlayerNamesInItsFolder() {
        val spots = saves.spots(Melon(FOLDER), GAME, LaunchTarget.ContentUri(ROM_URI))
        assertEquals(listOf(SaveSpot("sav", FOLDER, "Mario Kart DS (USA).sav")), spots)
        assertTrue(saves.spots(Melon(null), GAME, LaunchTarget.ContentUri(ROM_URI)).isEmpty())
        assertTrue(saves.spots(Melon(FOLDER), GAME, LaunchTarget.AppRef(mapOf("id" to "1"))).isEmpty())
        assertTrue(saves.spots(Melon(FOLDER, named = false), GAME, LaunchTarget.ContentUri(ROM_URI)).isEmpty())
    }

    @Test
    fun unleashedRecompReadBackZipsTheStandardSaveDirectory() {
        val game = Game("romm", "62", "xbox360", Availability.Cached, "Sonic Unleashed")
        val player = RecompEntry().players.filterIsInstance<UnleashedRecompPlayer>().single()
        val root = "content://com.sega.sonicunr.documents/tree/game%3A"
        player.bindSaveFolder(root)
        docs.names[ROM_URI] = "Sonic Unleashed.iso"
        val savesInApp = mapOf("SYS-DATA" to "profile", "ACH-DATA" to "achievements", "EXT-DATA" to "extra progress")
        val configPath = "cpkredir.ini"
        val configUri = "$root/$configPath"
        var redirect = false
        val documents = object : SaveDocuments by docs {
            override fun children(folderUri: String, path: String): List<SaveChild>? = if (folderUri == root) when (path) {
                "" -> if (redirect) listOf(SaveChild(configPath, configUri, false, 50)) else emptyList()
                else -> null
            } else null
            override fun find(folderUri: String, name: String): String? =
                if (folderUri == root && name == configPath && redirect) configUri else docs.find(folderUri, name)
            override fun list(folderUri: String, name: String): List<SaveEntry>? =
                if (folderUri == root && name == ".config/UnleashedRecomp/save") savesInApp.keys.map {
                    SaveEntry(it, "content://save/$it", false)
                } else null
        }
        docs.library[configUri] = "[CPKREDIR]\nEnableSaveFileRedirection=true".encodeToByteArray()
        for ((name, contents) in savesInApp) docs.library["content://save/$name"] = contents.toByteArray()
        val working = PlayerSaves(documents, marks, backups, backups.resolve("handover"))
        val spot = working.spots(player, game, LaunchTarget.ContentUri(ROM_URI)).single()
        val bytes = requireNotNull(working.readSpot(spot)).first
        val archive = ZipInputStream(bytes.inputStream()).use { zip ->
            generateSequence { zip.nextEntry }.associate { it.name to zip.readBytes().decodeToString() }
        }
        assertEquals(savesInApp, archive)
        redirect = true
        assertTrue(working.spots(player, game, LaunchTarget.ContentUri(ROM_URI), forLaunch = true).isEmpty())
        assertTrue(returnSpots(working, LibraryReturn("romm", game, player, listOf(spot), ROM_URI)).isEmpty())
    }

    @Test fun unresolvedReasonsComeFromTheFileAndExistingAdapterChecks() {
        val target = LaunchTarget.ContentUri(ROM_URI)
        docs.names[ROM_URI] = "Game.rvz"
        val unsupported = saves.unresolvedSpot(app.foldcade.plugins.dolphin.DolphinPlayer(), GAME, target)
        assertEquals(app.foldcade.language.SpotIssue.UnsupportedImage, unsupported.reason)
        assertEquals("RVZ doesn’t sync yet. ISO and GCM do.", unsupported.detail)
        docs.names[ROM_URI] = "Game.zcci"
        val azahar = app.foldcade.plugins.azahar.AzaharPlayer()
        assertEquals(app.foldcade.language.SpotIssue.Unreadable, saves.unresolvedSpot(azahar, GAME, target).reason)
        docs.library[ROM_URI] = ByteArray(512)
        assertEquals(app.foldcade.language.SpotIssue.NoTitleId, saves.unresolvedSpot(azahar, GAME, target).reason)
    }

    @Test fun uncappedSingleFilesAndMultiFileFoldersUsePlainReads() {
        val bytes = "save".toByteArray()
        val reading = object : SaveDocuments by docs {
            override fun readBounded(uri: String, limit: Int): ByteArray? = error("Uncapped saves use read")
            override fun read(uri: String): ByteArray = bytes
            override fun list(folderUri: String, name: String) = listOf(
                SaveEntry("a.sav", "content://a", false), SaveEntry("b.sav", "content://b", false))
        }
        val working = PlayerSaves(reading, marks, backups, backups.resolve("handover"))
        docs.put(FOLDER, SAVE_NAME, "save")
        assertArrayEquals(bytes, working.readSpot(SaveSpot("sav", FOLDER, SAVE_NAME))!!.first)
        val archive = working.readSpot(SaveSpot("sav", FOLDER, "save.zip", folders = listOf(app.foldcade.api.plugin.SaveFolderPart("", "game"))))!!.first
        assertTrue(archive.isNotEmpty())
    }

    @Test fun aLiveCopyIsDurableAndKeepsItsRecoveryIdentityWithoutChangingMarks() {
        docs.put(FOLDER, SAVE_NAME, "live progress")
        val spot = saves.spots(PLAYER, GAME, LaunchTarget.ContentUri(ROM_URI)).single()
        val readable = object : SaveDocuments by docs {
            override fun children(folderUri: String, path: String): List<SaveChild>? =
                if (folderUri == FOLDER && path.isEmpty()) listOf(SaveChild(SAVE_NAME, "$FOLDER/$SAVE_NAME", false, "live progress".length.toLong())) else null
        }
        val staging = PlayerSaves(readable, marks, backups, backups.resolve("live-handover"))
        val uri = staging.stageLiveCopy(GAME, PLAYER, spot)!!
        val file = java.nio.file.Paths.get(java.net.URI(uri))
        assertEquals("live progress", Files.readString(file))
        val metadata = org.json.JSONObject(Files.readString(file.resolveSibling("${file.fileName}.json")))
        assertEquals(GAME.remoteKey, metadata.getString("game"))
        assertEquals(spot.slot, metadata.getString("slot"))
        assertEquals(spot.folderUri, metadata.getString("folder"))
        assertEquals(uri, staging.stageLiveCopy(GAME, PLAYER, spot))
        assertTrue(saves.changedSince("romm", GAME, PLAYER, listOf(spot)).slots.isNotEmpty())
        assertEquals("live progress", docs.text(FOLDER, SAVE_NAME))
        assertEquals(0, docs.writes)
    }

    @Test
    fun aNewSaveIsWrittenCheckedAndMarked() {
        docs.library["lib://sav"] = "server".toByteArray()
        val spots = saves.spots(PLAYER, GAME, LaunchTarget.ContentUri(ROM_URI))
        assertTrue(saves.place("romm", GAME, PLAYER, spots, listOf(placed("server"))))
        assertEquals("server", docs.text(FOLDER, SAVE_NAME))
        assertTrue(saves.changedSince("romm", GAME, PLAYER, spots).slots.isEmpty())
        assertFalse(Files.list(backups).use { it.findAny().isPresent })
    }

    @Test
    fun aPlayerChangingAHostedFileWaitsWhileAPlacementChecksAndWritesIt() {
        docs.library["lib://sav"] = "server".toByteArray()
        val spots = saves.spots(PLAYER, GAME, LaunchTarget.ContentUri(ROM_URI))
        val playerWrote = CountDownLatch(1)
        var wroteDuringPlacement = true
        docs.onWrite = {
            docs.onWrite = null
            // What HostedSavesProvider does for a player's create, rename, delete, or write.
            Thread { synchronized(SaveFileLock) { playerWrote.countDown() } }.start()
            wroteDuringPlacement = playerWrote.await(200, TimeUnit.MILLISECONDS)
        }
        assertTrue(saves.place("romm", GAME, PLAYER, spots, listOf(placed("server"))))
        assertFalse(wroteDuringPlacement)
        // It goes ahead once the placement is done.
        assertTrue(playerWrote.await(5, TimeUnit.SECONDS))
    }

    @Test
    fun aFileTheLookupMissedIsNeverWrittenOverUnread() {
        docs.put(FOLDER, SAVE_NAME, "player progress")
        docs.library["lib://sav"] = "server".toByteArray()
        // The lookup misses the file, and create hands back the one already there.
        val hiding = object : SaveDocuments by docs {
            override fun find(folderUri: String, name: String): String? = null
            override fun create(folderUri: String, name: String): String = "$folderUri/$name"
        }
        val sync = PlayerSaves(hiding, marks, backups, backups.resolve("handover"))
        val spots = sync.spots(PLAYER, GAME, LaunchTarget.ContentUri(ROM_URI))
        assertFalse(sync.place("romm", GAME, PLAYER, spots, listOf(placed("server"))))
        assertEquals("player progress", docs.text(FOLDER, SAVE_NAME))
    }

    @Test
    fun aFileTheLookupMissedThatCannotBeReadIsNeverWrittenOverEither() {
        docs.put(FOLDER, SAVE_NAME, "player progress")
        docs.library["lib://sav"] = "server".toByteArray()
        val hiding = object : SaveDocuments by docs {
            override fun find(folderUri: String, name: String): String? = null
            override fun create(folderUri: String, name: String): String = "$folderUri/$name"
            // Opening it fails this time, but the provider still reports its size.
            override fun read(uri: String): ByteArray? = if (uri == "$FOLDER/$SAVE_NAME") null else docs.read(uri)
            override fun length(uri: String): Long? = docs.read(uri)?.size?.toLong()
        }
        val sync = PlayerSaves(hiding, marks, backups, backups.resolve("handover"))
        val spots = sync.spots(PLAYER, GAME, LaunchTarget.ContentUri(ROM_URI))
        assertFalse(sync.place("romm", GAME, PLAYER, spots, listOf(placed("server"))))
        assertEquals("player progress", docs.text(FOLDER, SAVE_NAME))
    }

    @Test
    fun aReplacedSaveIsBackedUpFirst() {
        docs.library["lib://sav"] = "server".toByteArray()
        docs.put(FOLDER, SAVE_NAME, "player")
        val spots = saves.spots(PLAYER, GAME, LaunchTarget.ContentUri(ROM_URI))
        // A file the library has not seen is refused until it is handed over.
        assertFalse(saves.place("romm", GAME, PLAYER, spots, listOf(placed("server"))))
        assertEquals("player", docs.text(FOLDER, SAVE_NAME))
        saves.noteHandedOver("romm", GAME, PLAYER, spots, saves.changedSince("romm", GAME, PLAYER, spots))
        assertTrue(saves.place("romm", GAME, PLAYER, spots, listOf(placed("server"))))
        assertEquals("server", docs.text(FOLDER, SAVE_NAME))
        val kept = Files.walk(backups).use { stream -> stream.filter { Files.isRegularFile(it) }.toList() }
        assertEquals(listOf("player"), kept.map { Files.readString(it) })
    }

    @Test
    fun theSameBytesAreNotWrittenAgain() {
        docs.library["lib://sav"] = "same".toByteArray()
        docs.put(FOLDER, SAVE_NAME, "same")
        val spots = saves.spots(PLAYER, GAME, LaunchTarget.ContentUri(ROM_URI))
        assertTrue(saves.place("romm", GAME, PLAYER, spots, listOf(placed("same"))))
        assertEquals(0, docs.writes)
        assertTrue(saves.changedSince("romm", GAME, PLAYER, spots).slots.isEmpty())
    }

    @Test
    fun aSaveChangedOutsideFoldcadeIsReportedBeforeAnythingIsPlaced() {
        docs.library["lib://sav"] = "server".toByteArray()
        val spots = saves.spots(PLAYER, GAME, LaunchTarget.ContentUri(ROM_URI))
        assertTrue(saves.place("romm", GAME, PLAYER, spots, listOf(placed("server"))))
        // The player ran on its own and saved.
        docs.put(FOLDER, SAVE_NAME, "played outside")
        val changed = saves.changedSince("romm", GAME, PLAYER, spots)
        assertEquals(listOf("sav"), changed.slots.map { it.slot })
        assertEquals(md5Hex("played outside".toByteArray()), changed.slots.single().contentHash)
        assertEquals("$FOLDER/$SAVE_NAME", changed.slots.single().contentUri)
        assertEquals("melonds", changed.slots.single().playerId)
        saves.noteHandedOver("romm", GAME, PLAYER, spots, changed)
        assertTrue(saves.changedSince("romm", GAME, PLAYER, spots).slots.isEmpty())
        // A file the shell has never seen counts as changed too.
        assertEquals(1, saves.changedSince("local-folder", GAME, PLAYER, spots).slots.size)
    }

    @Test
    fun aWriteThatDoesNotReadBackStopsTheLaunchAndPutsTheOldBytesBack() {
        docs.library["lib://sav"] = "server".toByteArray()
        docs.put(FOLDER, SAVE_NAME, "player")
        val spots = saves.spots(PLAYER, GAME, LaunchTarget.ContentUri(ROM_URI))
        saves.noteHandedOver("romm", GAME, PLAYER, spots, saves.changedSince("romm", GAME, PLAYER, spots))
        docs.tearNextWrite = true
        assertFalse(saves.place("romm", GAME, PLAYER, spots, listOf(placed("server"))))
        assertEquals("player", docs.text(FOLDER, SAVE_NAME))
        assertTrue(saves.changedSince("romm", GAME, PLAYER, spots).slots.isEmpty())
    }

    @Test
    fun tornBytesFromAFailedPlacementAreNotHandedOverAsProgress() {
        docs.library["lib://sav"] = "server".toByteArray()
        docs.put(FOLDER, SAVE_NAME, "player")
        val spots = saves.spots(PLAYER, GAME, LaunchTarget.ContentUri(ROM_URI))
        saves.noteHandedOver("romm", GAME, PLAYER, spots, saves.changedSince("romm", GAME, PLAYER, spots))
        docs.tearWrites = true
        // The write and the undo both tear.
        assertFalse(saves.place("romm", GAME, PLAYER, spots, listOf(placed("server"))))
        assertTrue(saves.changedSince("romm", GAME, PLAYER, spots).slots.isEmpty())
        docs.tearWrites = false
        assertTrue(saves.place("romm", GAME, PLAYER, spots, listOf(placed("server"))))
        assertEquals("server", docs.text(FOLDER, SAVE_NAME))
        assertTrue(saves.changedSince("romm", GAME, PLAYER, spots).slots.isEmpty())
    }

    @Test
    fun playAfterAFailedPlacementIsStillHandedOver() {
        docs.library["lib://sav"] = "server".toByteArray()
        docs.put(FOLDER, SAVE_NAME, "player")
        val spots = saves.spots(PLAYER, GAME, LaunchTarget.ContentUri(ROM_URI))
        saves.noteHandedOver("romm", GAME, PLAYER, spots, saves.changedSince("romm", GAME, PLAYER, spots))
        docs.tearWrites = true
        assertFalse(saves.place("romm", GAME, PLAYER, spots, listOf(placed("server"))))
        docs.tearWrites = false
        // The user then played in the player directly, for hours.
        docs.put(FOLDER, SAVE_NAME, "hours of play")
        assertEquals(listOf(md5Hex("hours of play".toByteArray())), saves.changedSince("romm", GAME, PLAYER, spots).slots.map { it.contentHash })
        assertFalse(saves.place("romm", GAME, PLAYER, spots, listOf(placed("server"))))
        assertEquals("hours of play", docs.text(FOLDER, SAVE_NAME))
    }

    @Test
    fun aNewFileFromAFailedPlacementIsRemoved() {
        docs.library["lib://sav"] = "server".toByteArray()
        docs.tearNextWrite = true
        val spots = saves.spots(PLAYER, GAME, LaunchTarget.ContentUri(ROM_URI))
        assertFalse(saves.place("romm", GAME, PLAYER, spots, listOf(placed("server"))))
        assertEquals(null, docs.text(FOLDER, SAVE_NAME))
        assertTrue(saves.place("romm", GAME, PLAYER, spots, listOf(placed("server"))))
        assertEquals("server", docs.text(FOLDER, SAVE_NAME))
    }

    @Test
    fun aFileChangedAfterItWasHandedOverIsNotOverwritten() {
        docs.library["lib://sav"] = "server".toByteArray()
        docs.put(FOLDER, SAVE_NAME, "player")
        val spots = saves.spots(PLAYER, GAME, LaunchTarget.ContentUri(ROM_URI))
        saves.noteHandedOver("romm", GAME, PLAYER, spots, saves.changedSince("romm", GAME, PLAYER, spots))
        docs.put(FOLDER, SAVE_NAME, "still playing")
        assertFalse(saves.place("romm", GAME, PLAYER, spots, listOf(placed("server"))))
        assertEquals("still playing", docs.text(FOLDER, SAVE_NAME))
    }

    @Test
    fun aFileThatCannotBeReadIsNotOverwritten() {
        docs.library["lib://sav"] = "server".toByteArray()
        docs.put(FOLDER, SAVE_NAME, "player")
        docs.unreadable += "$FOLDER/$SAVE_NAME"
        val spots = saves.spots(PLAYER, GAME, LaunchTarget.ContentUri(ROM_URI))
        assertFalse(saves.place("romm", GAME, PLAYER, spots, listOf(placed("server"))))
        assertEquals(0, docs.writes)
    }

    @Test
    fun libraryBytesThatDoNotMatchTheirHashAreNotPlaced() {
        docs.library["lib://sav"] = "torn".toByteArray()
        val spots = saves.spots(PLAYER, GAME, LaunchTarget.ContentUri(ROM_URI))
        assertFalse(saves.place("romm", GAME, PLAYER, spots, listOf(placed("server"))))
        assertEquals(0, docs.writes)
    }

    @Test
    fun onlyNewBytesCountAsAChangedSave() {
        docs.library["lib://sav"] = "server".toByteArray()
        val spots = saves.spots(PLAYER, GAME, LaunchTarget.ContentUri(ROM_URI))
        val first = mutableListOf<String>()
        assertTrue(saves.place("romm", GAME, PLAYER, spots, listOf(placed("server")), first))
        assertEquals(listOf("sav"), first)
        val again = mutableListOf<String>()
        assertTrue(saves.place("romm", GAME, PLAYER, spots, listOf(placed("server")), again))
        assertTrue(again.isEmpty())
    }

    @Test
    fun retroArchSavesUnderItsCoreFolderForAGameOpenedByPath() {
        val entry = app.foldcade.plugins.retroarch.RetroArchEntry()
        entry.cores.update(mapOf("com.retroarch.aarch64" to setOf("melondsds_libretro_android.so")))
        val player = entry.players.single { it.platformId == "nintendo-ds" }
        player as app.foldcade.api.plugin.SaveFolderHolder
        player.bindSaveFolder(FOLDER)
        val target = LaunchTarget.SharedFile("/storage/emulated/0/Android/media/app.foldcade/romm/1.nds", ROM_URI)
        assertEquals(
            listOf(SaveSpot("srm", FOLDER, "melonDS DS/Mario Kart DS (USA).srm")),
            saves.spots(player, GAME, target),
        )
    }

    @Test
    fun firmwareThePlayerAsksForIsWrittenBesideItsSavesOnce() {
        docs.library["lib://bios"] = "bios".toByteArray()
        docs.library["lib://other"] = "other".toByteArray()
        val target = LaunchTarget.ContentUri(
            ROM_URI,
            firmware = listOf(FirmwareBytes("SCPH1001.BIN", "lib://bios"), FirmwareBytes("other.bin", "lib://other")),
        )
        val player = Melon(FOLDER, firmware = setOf("SCPH1001.BIN"))
        assertEquals(listOf("SCPH1001.BIN"), saves.placeFirmware(player, GAME, target))
        assertEquals("bios", docs.text(FOLDER, "SCPH1001.BIN"))
        assertEquals(null, docs.text(FOLDER, "other.bin"))
        // A file there already is never replaced: it may be the user's own.
        docs.put(FOLDER, "SCPH1001.BIN", "the user's own")
        assertTrue(saves.placeFirmware(player, GAME, target).isEmpty())
        assertEquals("the user's own", docs.text(FOLDER, "SCPH1001.BIN"))
        // With no folder chosen there is nowhere to put it.
        assertTrue(saves.placeFirmware(Melon(null, firmware = setOf("SCPH1001.BIN")), GAME, target).isEmpty())
    }

    @Test
    fun firmwareTheShellWroteFollowsTheLibrarysNewCopy() {
        docs.library["lib://bios"] = "bios v1".toByteArray()
        val player = Melon(FOLDER, firmware = setOf("SCPH1001.BIN"))
        fun target() = LaunchTarget.ContentUri(ROM_URI, firmware = listOf(FirmwareBytes("SCPH1001.BIN", "lib://bios")))
        assertEquals(listOf("SCPH1001.BIN"), saves.placeFirmware(player, GAME, target()))
        // The same bytes are not written again.
        val writes = docs.writes
        assertTrue(saves.placeFirmware(player, GAME, target()).isEmpty())
        assertEquals(writes, docs.writes)
        // RomM's copy changed, and the file still holds what the shell wrote: it follows.
        docs.library["lib://bios"] = "bios v2".toByteArray()
        assertEquals(listOf("SCPH1001.BIN"), saves.placeFirmware(player, GAME, target()))
        assertEquals("bios v2", docs.text(FOLDER, "SCPH1001.BIN"))
        // The user put their own there since: it stays, whatever RomM has.
        docs.put(FOLDER, "SCPH1001.BIN", "the user's own")
        docs.library["lib://bios"] = "bios v3".toByteArray()
        assertTrue(saves.placeFirmware(player, GAME, target()).isEmpty())
        assertEquals("the user's own", docs.text(FOLDER, "SCPH1001.BIN"))
    }

    @Test
    fun firmwareAnUpdateLeftBrokenIsReplacedNextTime() {
        docs.library["lib://bios"] = "bios v1".toByteArray()
        val player = Melon(FOLDER, firmware = setOf("SCPH1001.BIN"))
        fun target() = LaunchTarget.ContentUri(ROM_URI, firmware = listOf(FirmwareBytes("SCPH1001.BIN", "lib://bios")))
        assertEquals(listOf("SCPH1001.BIN"), saves.placeFirmware(player, GAME, target()))
        // The update and the putting back both tear.
        docs.library["lib://bios"] = "bios v2".toByteArray()
        docs.tearWrites = true
        assertTrue(saves.placeFirmware(player, GAME, target()).isEmpty())
        docs.tearWrites = false
        // What was left is the shell's, not the user's, so the next launch replaces it.
        assertEquals(listOf("SCPH1001.BIN"), saves.placeFirmware(player, GAME, target()))
        assertEquals("bios v2", docs.text(FOLDER, "SCPH1001.BIN"))
    }

    @Test
    fun firmwareAnUpdateLeftUnreadableIsReplacedOnceItReadsAgain() {
        docs.library["lib://bios"] = "bios v1".toByteArray()
        val player = Melon(FOLDER, firmware = setOf("SCPH1001.BIN"))
        fun target() = LaunchTarget.ContentUri(ROM_URI, firmware = listOf(FirmwareBytes("SCPH1001.BIN", "lib://bios")))
        assertEquals(listOf("SCPH1001.BIN"), saves.placeFirmware(player, GAME, target()))
        val bios = docs.find(FOLDER, "SCPH1001.BIN")!!
        // The update tears, and from then on the file cannot be read, so what is left is never known.
        docs.library["lib://bios"] = "bios v2".toByteArray()
        docs.tearWrites = true
        docs.onWrite = { docs.unreadable += bios }
        assertTrue(saves.placeFirmware(player, GAME, target()).isEmpty())
        docs.onWrite = null
        docs.tearWrites = false
        docs.unreadable -= bios
        // Whatever is there is the shell's, so the next launch replaces it.
        assertEquals(listOf("SCPH1001.BIN"), saves.placeFirmware(player, GAME, target()))
        assertEquals("bios v2", docs.text(FOLDER, "SCPH1001.BIN"))
    }

    @Test
    fun firmwareCutShortByTheAppDyingIsReplacedNextTime() {
        docs.library["lib://bios"] = "bios v1".toByteArray()
        val player = Melon(FOLDER, firmware = setOf("SCPH1001.BIN"))
        fun target() = LaunchTarget.ContentUri(ROM_URI, firmware = listOf(FirmwareBytes("SCPH1001.BIN", "lib://bios")))
        assertEquals(listOf("SCPH1001.BIN"), saves.placeFirmware(player, GAME, target()))
        // The update tears and the app goes before it can check or mark anything.
        docs.library["lib://bios"] = "bios v2".toByteArray()
        docs.onWrite = {
            docs.onWrite = null
            docs.put(FOLDER, "SCPH1001.BIN", "bios")
            throw AppDied()
        }
        assertTrue(runCatching { saves.placeFirmware(player, GAME, target()) }.exceptionOrNull() is AppDied)
        assertEquals("bios", docs.text(FOLDER, "SCPH1001.BIN"))
        // Torn bytes it never marked: still the shell's, so the next launch replaces them.
        assertEquals(listOf("SCPH1001.BIN"), saves.placeFirmware(player, GAME, target()))
        assertEquals("bios v2", docs.text(FOLDER, "SCPH1001.BIN"))
    }

    @Test
    fun firmwareWhoseFileTheAppDiedMakingIsWrittenNextTime() {
        docs.library["lib://bios"] = "bios".toByteArray()
        val player = Melon(FOLDER, firmware = setOf("SCPH1001.BIN"))
        val target = LaunchTarget.ContentUri(ROM_URI, firmware = listOf(FirmwareBytes("SCPH1001.BIN", "lib://bios")))
        docs.onCreate = {
            docs.onCreate = null
            throw AppDied()
        }
        assertTrue(runCatching { saves.placeFirmware(player, GAME, target) }.exceptionOrNull() is AppDied)
        assertEquals("", docs.text(FOLDER, "SCPH1001.BIN"))
        // The empty file is the shell's, not the user's.
        assertEquals(listOf("SCPH1001.BIN"), saves.placeFirmware(player, GAME, target))
        assertEquals("bios", docs.text(FOLDER, "SCPH1001.BIN"))
    }

    @Test
    fun firmwareTheAppWroteWholeButDiedBeforeMarkingIsStillTheShells() {
        docs.library["lib://bios"] = "bios v1".toByteArray()
        val player = Melon(FOLDER, firmware = setOf("SCPH1001.BIN"))
        fun target() = LaunchTarget.ContentUri(ROM_URI, firmware = listOf(FirmwareBytes("SCPH1001.BIN", "lib://bios")))
        // The write lands whole, and the app goes before it marks it.
        docs.onWrite = {
            docs.onWrite = null
            docs.put(FOLDER, "SCPH1001.BIN", "bios v1")
            throw AppDied()
        }
        assertTrue(runCatching { saves.placeFirmware(player, GAME, target()) }.exceptionOrNull() is AppDied)
        // The next launch finds it there and settles it as the shell's v1.
        assertTrue(saves.placeFirmware(player, GAME, target()).isEmpty())
        // So a BIOS the user puts there later stays theirs.
        docs.put(FOLDER, "SCPH1001.BIN", "the user's own")
        docs.library["lib://bios"] = "bios v2".toByteArray()
        assertTrue(saves.placeFirmware(player, GAME, target()).isEmpty())
        assertEquals("the user's own", docs.text(FOLDER, "SCPH1001.BIN"))
    }

    @Test
    fun firmwareTheShellWroteStaysItsWhileTheFolderCannotBeReached() {
        docs.library["lib://bios"] = "bios v1".toByteArray()
        val player = Melon(FOLDER, firmware = setOf("SCPH1001.BIN"))
        fun target() = LaunchTarget.ContentUri(ROM_URI, firmware = listOf(FirmwareBytes("SCPH1001.BIN", "lib://bios")))
        assertEquals(listOf("SCPH1001.BIN"), saves.placeFirmware(player, GAME, target()))
        // RomM has a new copy while the folder's grant is gone: nothing is found or made.
        docs.library["lib://bios"] = "bios v2".toByteArray()
        docs.unreachable += FOLDER
        assertTrue(saves.placeFirmware(player, GAME, target()).isEmpty())
        // With the folder back, v1 is still the shell's, so v2 replaces it.
        docs.unreachable -= FOLDER
        assertEquals(listOf("SCPH1001.BIN"), saves.placeFirmware(player, GAME, target()))
        assertEquals("bios v2", docs.text(FOLDER, "SCPH1001.BIN"))
    }

    @Test
    fun firmwareTornAsItsFolderGoesIsStillTheShellsWhenItComesBack() {
        docs.library["lib://bios"] = "bios v1".toByteArray()
        val player = Melon(FOLDER, firmware = setOf("SCPH1001.BIN"))
        fun target() = LaunchTarget.ContentUri(ROM_URI, firmware = listOf(FirmwareBytes("SCPH1001.BIN", "lib://bios")))
        assertEquals(listOf("SCPH1001.BIN"), saves.placeFirmware(player, GAME, target()))
        // The update tears, and the folder goes before the old copy can be put back or the file found.
        docs.library["lib://bios"] = "bios v2".toByteArray()
        docs.tearWrites = true
        docs.onWrite = { docs.onWrite = { docs.unreachable += FOLDER } }
        assertTrue(saves.placeFirmware(player, GAME, target()).isEmpty())
        docs.onWrite = null
        docs.tearWrites = false
        docs.unreachable -= FOLDER
        // Back again, the torn bytes are still the shell's, so v2 replaces them.
        assertEquals(listOf("SCPH1001.BIN"), saves.placeFirmware(player, GAME, target()))
        assertEquals("bios v2", docs.text(FOLDER, "SCPH1001.BIN"))
    }

    @Test
    fun firmwareNeverGoesIntoAFolderFoldcadeHosts() {
        docs.library["lib://bios"] = "bios".toByteArray()
        val hosted = object : Player by Melon(FOLDER, firmware = setOf("SCPH1001.BIN")), app.foldcade.api.plugin.HostedSaveFolder {
            override val hostedFolderTitle = "cards"
            override val hostedFolderSteps = "steps"
            override fun bindHostedFolder(contentUri: String, inUse: Boolean) = Unit
            override fun hostedFolderInUse() = true
        }
        val target = LaunchTarget.ContentUri(ROM_URI, firmware = listOf(FirmwareBytes("SCPH1001.BIN", "lib://bios")))
        // Its save declarations name the hosted folder, which is not where it looks for firmware.
        assertTrue(saves.placeFirmware(hosted, GAME, target).isEmpty())
        assertEquals(null, docs.text(FOLDER, "SCPH1001.BIN"))
        // The folder the user picked for it is.
        assertEquals(listOf("SCPH1001.BIN"), saves.placeFirmware(hosted, GAME, target, folder = "content://tree/data"))
        assertEquals("bios", docs.text("content://tree/data", "SCPH1001.BIN"))
    }

    @Test
    fun firmwareTheUserPutThereStaysEvenWhenItMatchedTheLibrarys() {
        docs.library["lib://bios"] = "bios v1".toByteArray()
        docs.put(FOLDER, "SCPH1001.BIN", "bios v1")
        val player = Melon(FOLDER, firmware = setOf("SCPH1001.BIN"))
        fun target() = LaunchTarget.ContentUri(ROM_URI, firmware = listOf(FirmwareBytes("SCPH1001.BIN", "lib://bios")))
        assertTrue(saves.placeFirmware(player, GAME, target()).isEmpty())
        // The shell never wrote it, so RomM's next copy does not replace it.
        docs.library["lib://bios"] = "bios v2".toByteArray()
        assertTrue(saves.placeFirmware(player, GAME, target()).isEmpty())
        assertEquals("bios v1", docs.text(FOLDER, "SCPH1001.BIN"))
    }

    @Test
    fun onlyTheFirmwareThePlayerChoosesIsWritten() {
        docs.library["lib://a"] = "AAAA".toByteArray()
        docs.library["lib://b"] = "BBBB".toByteArray()
        val target = LaunchTarget.ContentUri(
            ROM_URI,
            firmware = listOf(FirmwareBytes("a.bin", "lib://a"), FirmwareBytes("b.bin", "lib://b")),
        )
        val player = object : Player by Melon(FOLDER, firmware = setOf("a.bin", "b.bin")) {
            override val firmwareHeaderSize = 1
            override fun chooseFirmware(offered: List<app.foldcade.api.plugin.FirmwareOffer>) =
                offered.filter { it.header.firstOrNull() == 'B'.code.toByte() }
        }
        assertEquals(listOf("b.bin"), saves.placeFirmware(player, GAME, target))
        assertEquals(null, docs.text(FOLDER, "a.bin"))
        assertEquals("BBBB", docs.text(FOLDER, "b.bin"))
    }

    @Test
    fun choosingALocalOfferNeverInstallsRejectedRommBytesWithTheSameName() {
        docs.library["lib://bad-romm"] = byteArrayOf(2)
        docs.library["lib://good-local"] = byteArrayOf(1)
        val target = LaunchTarget.ContentUri(ROM_URI, listOf(
            FirmwareBytes("SCPH1001.BIN", "lib://bad-romm"), FirmwareBytes("SCPH1001.BIN", "lib://good-local")))
        val player = object : Player by Melon(FOLDER, firmware = setOf("SCPH1001.BIN")) {
            override val firmwareHeaderSize = 1
            override fun chooseFirmware(offered: List<app.foldcade.api.plugin.FirmwareOffer>) =
                offered.filter { it.header.contentEquals(byteArrayOf(1)) }
        }
        assertEquals(listOf("SCPH1001.BIN"), saves.placeFirmware(player, GAME, target))
        assertArrayEquals(byteArrayOf(1), docs.bytes(FOLDER, "SCPH1001.BIN"))
    }

    @Test
    fun newOnlyFirmwarePublicationChecksExistenceBeforeHashingALargeSource() {
        docs.firmwareNewOnly = true
        docs.put(FOLDER, "PS3UPDAT.PUP", "player firmware")
        val target = LaunchTarget.ContentUri(ROM_URI, listOf(FirmwareBytes("PS3UPDAT.PUP", "lib://absent-source")))
        val player = Melon(FOLDER, firmware = setOf("PS3UPDAT.PUP"))
        assertTrue(saves.placeFirmware(player, GAME, target).isEmpty())
        assertEquals(0, docs.firmwareHashes)
        assertEquals("player firmware", docs.text(FOLDER, "PS3UPDAT.PUP"))
    }

    @Test
    fun aPlayerThatThrowsWritesNoFirmware() {
        docs.library["lib://bios"] = "bios".toByteArray()
        val target = LaunchTarget.ContentUri(ROM_URI, firmware = listOf(FirmwareBytes("SCPH1001.BIN", "lib://bios")))
        val choosing = object : Player by Melon(FOLDER, firmware = setOf("SCPH1001.BIN")) {
            override fun chooseFirmware(offered: List<app.foldcade.api.plugin.FirmwareOffer>): Nothing = error("no")
        }
        assertTrue(saves.placeFirmware(choosing, GAME, target).isEmpty())
        assertEquals(null, docs.text(FOLDER, "SCPH1001.BIN"))
        val sizing = object : Player by Melon(FOLDER, firmware = setOf("SCPH1001.BIN")) {
            override val firmwareHeaderSize: Int get() = error("no")
        }
        assertTrue(saves.placeFirmware(sizing, GAME, target).isEmpty())
        assertEquals(null, docs.text(FOLDER, "SCPH1001.BIN"))
        // A throw while the offers are being named drops every file, not only the one that threw.
        docs.library["lib://a"] = "AAAA".toByteArray()
        docs.library["lib://b"] = "BBBB".toByteArray()
        val both = LaunchTarget.ContentUri(
            ROM_URI,
            firmware = listOf(FirmwareBytes("a.bin", "lib://a"), FirmwareBytes("b.bin", "lib://b")),
        )
        val naming = object : Player by Melon(FOLDER, firmware = setOf("a.bin", "b.bin")) {
            override fun firmwareFileName(name: String): String? = if (name == "b.bin") error("no") else name
        }
        assertTrue(saves.placeFirmware(naming, GAME, both).isEmpty())
        assertEquals(null, docs.text(FOLDER, "a.bin"))
        assertEquals(null, docs.text(FOLDER, "b.bin"))
    }

    @Test
    fun aPickedFolderWithNoneOfWhatThePlayersHoldsIsNotIt() {
        val duck = object : Player by Melon(FOLDER), app.foldcade.api.plugin.SaveFolderHolder {
            override fun bindSaveFolder(contentUri: String) = Unit
            override fun hasSaveFolder() = true
            override val saveFolderMarkers = setOf("memcards", "bios")
        }
        docs.put("content://tree/wrong", "Tetris DS (USA).sav", "save")
        assertFalse(saves.looksLikeSaveFolder(duck, "content://tree/wrong"))
        docs.put("content://tree/duckstation", "memcards/Game_1.mcd", "card")
        assertTrue(saves.looksLikeSaveFolder(duck, "content://tree/duckstation"))
        docs.put("content://tree/bios-only", "BIOS/SCPH1001.BIN", "bios")
        assertTrue(saves.looksLikeSaveFolder(duck, "content://tree/bios-only"))
        // A folder that cannot be listed, or a player with no markers, passes.
        assertTrue(saves.looksLikeSaveFolder(duck, "content://tree/unlisted"))
        assertTrue(saves.looksLikeSaveFolder(PLAYER, "content://tree/wrong"))
    }

    @Test
    fun firmwareThatDoesNotReadBackIsRemoved() {
        docs.library["lib://bios"] = "bios".toByteArray()
        docs.tearNextWrite = true
        val target = LaunchTarget.ContentUri(ROM_URI, firmware = listOf(FirmwareBytes("SCPH1001.BIN", "lib://bios")))
        val player = Melon(FOLDER, firmware = setOf("SCPH1001.BIN"))
        assertTrue(saves.placeFirmware(player, GAME, target).isEmpty())
        assertEquals(null, docs.text(FOLDER, "SCPH1001.BIN"))
        // The next launch tries again.
        assertEquals(listOf("SCPH1001.BIN"), saves.placeFirmware(player, GAME, target))
        assertEquals("bios", docs.text(FOLDER, "SCPH1001.BIN"))
    }

    @Test
    fun firmwareThePlayerAlreadyInstalledIsNotWritten() {
        docs.library["lib://bios"] = "bios".toByteArray()
        val target = LaunchTarget.ContentUri(ROM_URI, firmware = listOf(FirmwareBytes("SCPH1001.BIN", "lib://bios")))
        val installed = object : Player by Melon(FOLDER, firmware = setOf("SCPH1001.BIN")) {
            override fun needsFirmware(folder: app.foldcade.api.plugin.SaveFolderAccess) = false
        }
        assertTrue(saves.placeFirmware(installed, GAME, target).isEmpty())
        assertEquals(null, docs.text(FOLDER, "SCPH1001.BIN"))
        // A player that cannot say still gets the file.
        val unsure = object : Player by Melon(FOLDER, firmware = setOf("SCPH1001.BIN")) {
            override fun needsFirmware(folder: app.foldcade.api.plugin.SaveFolderAccess): Boolean = error("no")
        }
        assertEquals(listOf("SCPH1001.BIN"), saves.placeFirmware(unsure, GAME, target))
    }

    @Test
    fun aLargeFirmwareFileIsNotHeldToPutBack() {
        val big = ByteArray(16 * 1024 * 1024 + 1) { 7 }
        docs.putBytes(FOLDER, "PS3UPDAT.PUP", big)
        // The shell wrote this one, so a newer library copy may replace it.
        marks.setMark("firmware:$FOLDER/PS3UPDAT.PUP", md5Hex(big))
        docs.library["lib://pup"] = "new pup".toByteArray()
        docs.tearNextWrite = true
        val target = LaunchTarget.ContentUri(ROM_URI, firmware = listOf(FirmwareBytes("PS3UPDAT.PUP", "lib://pup")))
        val player = Melon(FOLDER, firmware = setOf("PS3UPDAT.PUP"))
        assertTrue(saves.placeFirmware(player, GAME, target).isEmpty())
        val left = docs.bytes(FOLDER, "PS3UPDAT.PUP")
        assertEquals(3, left?.size)
        assertFalse(left!!.contentEquals(big))
        docs.tearNextWrite = false
        assertEquals(listOf("PS3UPDAT.PUP"), saves.placeFirmware(player, GAME, target))
        assertEquals("new pup", docs.text(FOLDER, "PS3UPDAT.PUP"))
    }

    @Test
    fun aNewLargeFirmwareFileThatDoesNotCheckIsRemoved() {
        docs.library["lib://pup"] = ByteArray(16 * 1024 * 1024 + 1) { 3 }
        docs.tearNextWrite = true
        val target = LaunchTarget.ContentUri(ROM_URI, firmware = listOf(FirmwareBytes("PS3UPDAT.PUP", "lib://pup")))
        assertTrue(saves.placeFirmware(Melon(FOLDER, firmware = setOf("PS3UPDAT.PUP")), GAME, target).isEmpty())
        assertEquals(null, docs.bytes(FOLDER, "PS3UPDAT.PUP"))
    }

    @Test
    fun setupStepsComeFromThePlayerAndAThrowDoesNotBlock() {
        val asking = object : Player by Melon(FOLDER) {
            override fun setupSteps(folder: app.foldcade.api.plugin.SaveFolderAccess?) = if (folder == null) "Pick a folder." else "Finish setup."
        }
        assertEquals("Finish setup.", saves.setupSteps(asking, FOLDER))
        assertEquals("Pick a folder.", saves.setupSteps(asking, null))
        val broken = object : Player by Melon(FOLDER) {
            override fun setupSteps(folder: app.foldcade.api.plugin.SaveFolderAccess?): String = error("no")
        }
        assertEquals(null, saves.setupSteps(broken, FOLDER))
    }

    @Test
    fun aSaveNameStaysInsideThePickedFolder() {
        assertEquals(listOf("mGBA", "Game.srm"), savePathParts("mGBA/Game.srm"))
        assertEquals(listOf("Game.sav"), savePathParts("Game.sav"))
        for (name in listOf("", "/Game.srm", "mGBA//Game.srm", "../Game.srm", "mGBA/./Game.srm", "mGBA/")) {
            assertEquals(name, null, savePathParts(name))
        }
    }

    private fun placed(text: String) = PlacedSave("sav", "lib://sav", md5Hex(text.toByteArray()))

    @Test fun repairCanReplaceAnExistingLiveSaveOnlyAfterAcceptingItsExactBackupHash() {
        val spot = SaveSpot("sav", FOLDER, "game.sav")
        docs.put(FOLDER, spot.fileName, "live progress")
        docs.library["lib://sav"] = "Romm head".toByteArray()
        val choice = placed("Romm head")
        assertFalse(saves.placeAfterBackup(GAME, PLAYER, spot, choice, null))
        assertFalse(saves.placeAfterBackup(GAME, PLAYER, spot, choice, md5Hex("different progress".toByteArray())))
        assertEquals("live progress", docs.text(FOLDER, spot.fileName))
        val rawHash = saves.readSpot(spot)!!.first.let(::md5Hex)
        assertTrue(saves.placeAfterBackup(GAME, PLAYER, spot, choice, rawHash))
        assertEquals("Romm head", docs.text(FOLDER, spot.fileName))
    }

    @Test fun laterProgressPlayedFromTheRestoredHeadReconcilesDuringAnOpenQuarantine() = runBlocking {
        val store = SaveProtectionStore(backups.resolve("protection"))
        val root = FolderRef("primary:live", "live")
        val origin = "https://romm.example"
        val subject = incidentGame(GAME, PLAYER, ROM_URI, origin, null)
        val spot = SaveSpot("sav", FOLDER, "game.sav")
        val head = ByteArray(4096) { 1 }
        val reset = ByteArray(256) { 2 }
        val regression = SaveRegression(saves, store, baseline = { _, _, _ -> inspectSave(head, folder = false) })
        docs.putBytes(FOLDER, spot.fileName, reset)
        val first = regression.capture(GAME.backendId, GAME, PLAYER, listOf(spot)).second!!
        assertTrue(regression.quarantine(subject, PLAYER, first, root, emptySet()))
        val initial = store.incidents().single()
        docs.library["lib://sav"] = head
        assertTrue(saves.place(GAME.backendId, GAME, PLAYER, listOf(spot), listOf(PlacedSave("sav", "lib://sav", md5Hex(head)))))

        val laterProgress = ByteArray(4600) { 3 }
        docs.putBytes(FOLDER, spot.fileName, laterProgress)
        val (observed, later) = regression.capture(GAME.backendId, GAME, PLAYER, listOf(spot))
        assertFalse(regression.quarantine(subject, PLAYER, later!!, root, emptySet()))
        assertEquals(md5Hex(laterProgress), observed.slots.single().contentHash)
        assertEquals(md5Hex(head), marks.mark(PlayerSaves.key(GAME.backendId, GAME, PLAYER, spot)))
        assertEquals(initial.quarantinedHash, store.incidents().single().quarantinedHash)
        assertEquals(initial.quarantineSourceUri, store.incidents().single().quarantineSourceUri)
        assertEquals(setOf(md5Hex(reset), md5Hex(laterProgress)), saves.queuedCopies().map { it.slot.contentHash }.toSet())
    }

    @Test fun inspectionFailureUsesTheOriginalCaptureAndOnlyQuarantinesWithContext() = runBlocking {
        val store = SaveProtectionStore(backups.resolve("protection"))
        val subject = incidentGame(GAME, PLAYER, ROM_URI, "https://romm.example", null)
        val spot = SaveSpot("sav", FOLDER, "game.sav")
        val regression = SaveRegression(saves, store,
            baseline = { _, _, _ -> inspectSave(ByteArray(4096), folder = false) },
            inspect = { _, _ -> throw IOException("inspection failed") })
        docs.put(FOLDER, spot.fileName, "captured before inspection")
        val returned = regression.capture(GAME.backendId, GAME, PLAYER, listOf(spot)).second!!
        docs.unreadable += "$FOLDER/${spot.fileName}"

        assertFalse(regression.quarantine(subject, PLAYER, returned, null, emptySet()))
        assertTrue(saves.queuedCopies().isEmpty())
        assertTrue(regression.quarantine(subject, PLAYER, returned, null, setOf(RegressionContext.Reinstalled)))
        val staged = saves.queuedCopies().single().slot
        assertEquals(returned.slot.contentHash, staged.contentHash)
        assertEquals("captured before inspection", Files.readString(java.nio.file.Paths.get(java.net.URI(staged.contentUri!!))))
        assertNull(store.incidents().single().quarantinedHash)
        assertEquals(staged.contentUri, store.incidents().single().quarantineSourceUri)
    }

    @Test fun knownBaselineWithNoShapeStillQuarantinesAChangedProfile() = runBlocking {
        val store = SaveProtectionStore(backups.resolve("protection"))
        val subject = incidentGame(GAME, PLAYER, ROM_URI, "https://romm.example", null)
        val spot = SaveSpot("sav", FOLDER, "game.sav")
        val regression = SaveRegression(saves, store, baseline = { _, _, _ -> SaveInspection("head", null) },
            inspect = { _, _ -> SaveInspection("new-copy", null) })
        docs.put(FOLDER, spot.fileName, "new profile")
        val returned = regression.capture(GAME.backendId, GAME, PLAYER, listOf(spot)).second!!
        assertFalse(regression.quarantine(subject, PLAYER, returned, null, emptySet()))
        assertTrue(regression.quarantine(subject, PLAYER, returned, null, setOf(RegressionContext.NewProfile)))
        assertEquals("new-copy", store.incidents().single().quarantinedHash)
        assertEquals(returned.slot.contentHash, saves.queuedCopies().single().slot.contentHash)
    }

    @Test fun aSingleFileReturnHandsRommTheInspectedBytesEvenIfThePlayerWritesAgain() = runBlocking {
        val store = SaveProtectionStore(backups.resolve("protection"))
        val spot = SaveSpot("sav", FOLDER, "game.sav")
        val regression = SaveRegression(saves, store, baseline = { _, _, _ -> inspectSave("previous progress".toByteArray(), folder = false) })
        val subject = incidentGame(GAME, PLAYER, ROM_URI, "https://romm.example", null)
        docs.put(FOLDER, spot.fileName, "captured progress")
        val (observed, returned) = regression.capture(GAME.backendId, GAME, PLAYER, listOf(spot))
        docs.put(FOLDER, spot.fileName, "newer progress")

        assertFalse(regression.quarantine(subject, PLAYER, returned!!, null, emptySet()))
        val slot = observed.slots.single()
        val snapshot = java.nio.file.Paths.get(java.net.URI(slot.contentUri!!))
        assertEquals(returned.slot, slot)
        assertEquals("captured progress", Files.readString(snapshot))
        assertEquals(slot.contentHash, md5Hex(Files.readAllBytes(snapshot)))
        saves.noteHandedOver(GAME.backendId, GAME, PLAYER, listOf(spot), observed)
        assertFalse(Files.exists(snapshot))
        assertEquals(md5Hex("newer progress".toByteArray()), saves.changedSince(GAME.backendId, GAME, PLAYER, listOf(spot)).slots.single().contentHash)
    }

    private class FakeDocuments : SaveDocuments {
        override var firmwareNewOnly = false
        var firmwareHashes = 0
        override fun firmwareMd5(uri: String): String? { firmwareHashes++; return md5(uri) }
        val names = mutableMapOf<String, String>()
        val folders = mutableMapOf<String, MutableMap<String, ByteArray>>()
        val library = mutableMapOf<String, ByteArray>()
        var writes = 0
        var tearWrites = false
        var tearNextWrite = false
        var onWrite: (() -> Unit)? = null
        val unreadable = mutableSetOf<String>()

        fun put(folder: String, name: String, text: String) {
            putBytes(folder, name, text.toByteArray())
        }

        fun putBytes(folder: String, name: String, bytes: ByteArray) {
            folders.getOrPut(folder) { mutableMapOf() }[name] = bytes
        }

        fun bytes(folder: String, name: String): ByteArray? = folders[folder]?.get(name)

        fun text(folder: String, name: String): String? = folders[folder]?.get(name)?.toString(Charsets.UTF_8)

        override fun displayName(uri: String): String? = names[uri]

        override fun find(folderUri: String, name: String): String? =
            if (folderUri !in unreachable && folders[folderUri]?.containsKey(name) == true) "$folderUri/$name" else null

        var onCreate: (() -> Unit)? = null
        /** Folders that cannot be reached, as when their grant is gone: nothing found or made there. */
        val unreachable = mutableSetOf<String>()

        override fun create(folderUri: String, name: String): String? {
            if (folderUri in unreachable) return null
            folders.getOrPut(folderUri) { mutableMapOf() }[name] = ByteArray(0)
            onCreate?.invoke()
            return "$folderUri/$name"
        }

        override fun read(uri: String): ByteArray? {
            library[uri]?.let { return it }
            if (uri in unreadable) return null
            val folder = uri.substringBeforeLast('/')
            return folders[folder]?.get(uri.substringAfterLast('/'))
        }

        override fun head(uri: String, size: Int): ByteArray? {
            val bytes = read(uri) ?: return null
            return bytes.copyOf(minOf(size, bytes.size))
        }

        var deletes = true

        override fun delete(uri: String): Boolean {
            if (!deletes) return false
            folders[uri.substringBeforeLast('/')]?.remove(uri.substringAfterLast('/'))
            return true
        }

        override fun childNames(folderUri: String): List<String>? =
            folders[folderUri]?.keys?.map { it.substringBefore('/') }?.distinct()

        override fun write(uri: String, bytes: ByteArray) {
            writes += 1
            onWrite?.invoke()
            val folder = uri.substringBeforeLast('/')
            val torn = tearWrites || tearNextWrite
            tearNextWrite = false
            val stored = if (torn) bytes.copyOf(bytes.size / 2) else bytes
            folders.getOrPut(folder) { mutableMapOf() }[uri.substringAfterLast('/')] = stored
        }
    }

    private class MemoryMarks : SaveMarks {
        private val stored = mutableMapOf<String, String>()
        override fun mark(key: String): String? = stored[key]
        override fun setMark(key: String, hash: String) {
            stored[key] = hash
        }
        override fun clearMark(key: String) {
            stored.remove(key)
        }
    }

    private class Melon(
        private val folder: String?,
        private val named: Boolean = true,
        private val firmware: Set<String> = emptySet(),
    ) : Player {
        override val id = "melonds"
        override val displayName = "melonDS"
        override val platformId = "nintendo-ds"
        override val packageNames = emptyList<String>()
        override val needsLocalFile = true
        override val startDisplay = StartDisplay.Primary
        override val occupiesBothDisplays = true
        override val requiresImportedGame = false
        override fun saveDeclarations(game: Game) = listOf(SaveDeclaration("sav", folder))
        override fun saveFileName(slot: String, romFileName: String): String? =
            if (named) romFileName.replaceAfterLast('.', "sav") else null
        override fun firmwareFileName(name: String): String? = name.takeIf { it in firmware }
        override fun launchIntent(request: LaunchRequest): PlayerIntent = error("unused")
    }

    private companion object {
        const val FOLDER = "content://tree/saves"
        const val ROM_URI = "content://app.foldcade.romm.cache/romm/roms/1/Mario%20Kart%20DS%20(USA).nds"
        const val SAVE_NAME = "Mario Kart DS (USA).sav"
        val GAME = Game("romm", "1", "nintendo-ds", Availability.Cached, "Mario Kart DS")
        val PLAYER: Player = Melon(FOLDER)
    }
}

/** Stands for the app dying part way: no `catch (Exception)` stops it. */
private class AppDied : Error()
