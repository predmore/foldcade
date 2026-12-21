package app.foldcade

import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.LaunchRequest
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.api.plugin.ObservedSaves
import app.foldcade.api.plugin.PlacedSave
import app.foldcade.api.plugin.Player
import app.foldcade.api.plugin.PlayerIntent
import app.foldcade.api.plugin.SaveDeclaration
import app.foldcade.api.plugin.SaveFolderPart
import app.foldcade.api.plugin.SaveArchiveFilter
import app.foldcade.api.plugin.StartDisplay
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Saves a player keeps as folders, such as Azahar's, moved as one zip. */
class PlayerSaveFoldersTest {
    @Test fun nestedExBatterySlotsPlaceAndReadBackWithTheSameHash() {
        val player = app.foldcade.plugins.explus.ExPlusEntry().players.first { it.platformId == "snes" }
        (player as app.foldcade.api.plugin.SaveFolderHolder).bindSaveFolder(TREE)
        docs.names[ROM_URI] = "Game.zip"
        val rootDocs = object : SaveDocuments by docs {
            override fun list(folderUri: String, name: String) = if (name.isEmpty())
                docs.files.map { SaveEntry(it.key, "$TREE/${it.key}", false) } else docs.list(folderUri, name)
            override fun children(folderUri: String, path: String) = list(folderUri, path)?.map {
                SaveChild(it.path, it.uri, it.isFolder, docs.files[it.path]?.size?.toLong() ?: 0)
            }
        }
        val sync = PlayerSaves(rootDocs, marks, backups, handover)
        val spots = sync.spots(player, GAME, LaunchTarget.ContentUri(ROM_URI))
        val archive = zipOf("Game.srm" to "main", "Game.rtc" to "01234567890123456789", "Game/saves/run 2/auto.srm" to "named", "Game/saves/run 2/auto.rtc" to "98765432109876543210")
        docs.library[SERVER] = archive
        assertTrue(sync.canPlaceSave(spots, "battery", archive))
        assertFalse(sync.canPlaceSave(spots, "battery", "raw RetroArch SRAM".toByteArray()))
        assertFalse(sync.canPlaceSave(spots, "battery", zipOf("Other.srm" to "foreign")))
        docs.library[SERVER] = zipOf("Old.srm" to "old name")
        assertTrue(sync.hasIncompatibleSave(spots, listOf(PlacedSave("battery", SERVER, md5Hex(docs.library[SERVER]!!)))))
        assertFalse(sync.hasIncompatibleSave(spots, listOf(PlacedSave("battery", SERVER, "0".repeat(32)))))
        docs.library[SERVER] = archive
        assertTrue(sync.place("romm", GAME, player, spots, listOf(PlacedSave("battery", SERVER, md5Hex(archive)))))
        assertEquals("named", docs.text("Game/saves/run 2/auto.srm"))
        assertEquals("main", docs.text("Game.srm"))
        assertEquals("01234567890123456789", docs.text("Game.rtc"))
        assertEquals("98765432109876543210", docs.text("Game/saves/run 2/auto.rtc"))
        assertTrue(sync.changedSince("romm", GAME, player, spots).slots.isEmpty())
        // A second placement from Y › Saves stays successful too.
        assertTrue(sync.place("romm", GAME, player, spots, listOf(PlacedSave("battery", SERVER, md5Hex(archive)))))
    }
    @Test fun exBatteryAndClockAreOneDurableFilteredSave() {
        val player = app.foldcade.plugins.explus.ExPlusEntry().players.first { it.platformId == "game-boy-color" }
        (player as app.foldcade.api.plugin.SaveFolderHolder).bindSaveFolder(TREE)
        docs.names[ROM_URI] = "Pokemon.gbc"
        docs.folders += ""
        docs.files["Pokemon.sav"] = "old battery".toByteArray()
        docs.files["Pokemon.rtc"] = "old clock".toByteArray()
        docs.files["Other.sav"] = "precious".toByteArray()
        docs.files["Pokemon.0A.gqs"] = "state stays".toByteArray()
        // TreeDocuments models recursive entries. Empty root uses paths as-is.
        val rootDocs = object : SaveDocuments by docs {
            override fun list(folderUri: String, name: String): List<SaveEntry>? = if (name.isEmpty())
                docs.files.map { SaveEntry(it.key, "$TREE/${it.key}", false) } else docs.list(folderUri, name)
            override fun children(folderUri: String, path: String): List<SaveChild>? = list(folderUri, path)?.map {
                SaveChild(it.path, it.uri, it.isFolder, docs.files[it.path]?.size?.toLong() ?: 0)
            }
        }
        val sync = PlayerSaves(rootDocs, marks, backups, handover)
        val spots = sync.spots(player, GAME, LaunchTarget.ContentUri(ROM_URI))
        val observed = sync.changedSince("romm", GAME, player, spots)
        val bytes = Files.readAllBytes(Paths.get(URI(observed.slots.single().contentUri!!)))
        assertEquals(setOf("Pokemon.sav", "Pokemon.rtc"), saveEntries(bytes, setOf(""))!!.keys)
        sync.noteHandedOver("romm", GAME, player, spots, observed)
        docs.library[SERVER] = zipOf("Other.sav" to "foreign")
        assertFalse(sync.place("romm", GAME, player, spots, listOf(PlacedSave("battery", SERVER, md5Hex(docs.library[SERVER]!!)))))
        assertEquals(0, docs.writes)
        docs.library[SERVER] = zipOf("Pokemon.sav" to "new battery", "Pokemon.rtc" to "new clock")
        docs.dieWritingTo = "Pokemon.sav"
        assertThrows(AppDied::class.java) { sync.place("romm", GAME, player, spots, listOf(PlacedSave("battery", SERVER, md5Hex(docs.library[SERVER]!!)))) }
        val originals = Files.walk(backups).use { it.filter(Files::isRegularFile).toList() }.flatMap {
            saveEntries(Files.readAllBytes(it), setOf(""))!!.values.filterNotNull().map { data -> String(data) }
        }
        assertTrue(originals.containsAll(listOf("old battery", "old clock")))
        assertEquals("precious", docs.text("Other.sav"))
        assertEquals("state stays", docs.text("Pokemon.0A.gqs"))
        assertTrue(sync.changedSince("romm", GAME, player, spots).slots.isEmpty())
    }
    private lateinit var backups: Path
    private lateinit var handover: Path
    private val docs = TreeDocuments()
    private val marks = MemoryMarks()
    private lateinit var saves: PlayerSaves

    @Before
    fun setUp() {
        backups = Files.createTempDirectory("folder-save-backups")
        handover = Files.createTempDirectory("folder-save-handover")
        saves = PlayerSaves(docs, marks, backups, handover)
        docs.names[ROM_URI] = "Game (USA).cci"
        docs.heads[ROM_URI] = HEADER
    }

    @After
    fun tearDown() {
        backups.toFile().deleteRecursively()
        handover.toFile().deleteRecursively()
    }

    @Test
    fun flatFilteredCardsKeepOtherGamesAndUseArgosyZipNames() {
        val player = filteredCard()
        docs.put("card/a.gci", "GAME01-old")
        docs.put("card/other.gci", "OTHER2-precious")
        val spots = saves.spots(player, GAME, LaunchTarget.ContentUri(ROM_URI))
        val observed = saves.changedSince("romm", GAME, player, spots)
        val bytes = Files.readAllBytes(Paths.get(URI(observed.slots.single().contentUri!!)))
        assertEquals(setOf("a.gci"), saveEntries(bytes, setOf(""))!!.keys)
        saves.noteHandedOver("romm", GAME, player, spots, observed)
        docs.library[SERVER] = zipOf("b.gci" to "GAME01-new")
        assertTrue(saves.place("romm", GAME, player, spots, listOf(placed())))
        assertNull(docs.text("card/a.gci"))
        assertEquals("GAME01-new", docs.text("card/b.gci"))
        assertEquals("OTHER2-precious", docs.text("card/other.gci"))
        assertEquals(1L, Files.walk(backups).use { paths -> paths.filter(Files::isRegularFile).count() })
    }

    @Test
    fun filteredCardRefusesAnotherGamesBytesAndNameCollisionsBeforeWriting() {
        val player = filteredCard()
        val spots = saves.spots(player, GAME, LaunchTarget.ContentUri(ROM_URI))
        docs.put("card/collision.gci", "OTHER2-precious")
        for (zip in listOf(zipOf("foreign.gci" to "OTHER2-new"), zipOf("collision.gci" to "GAME01-new"), zipOf("../escape.gci" to "GAME01-new"))) {
            docs.library[SERVER] = zip
            assertFalse(saves.place("romm", GAME, player, spots, listOf(placed())))
        }
        assertEquals(0, docs.writes)
        assertEquals("OTHER2-precious", docs.text("card/collision.gci"))
    }

    @Test
    fun filteredCardKeepsBothCopiesAcrossDeathDuringReplacement() {
        val player = filteredCard()
        docs.put("card/a.gci", "GAME01-old")
        val spots = saves.spots(player, GAME, LaunchTarget.ContentUri(ROM_URI))
        saves.noteHandedOver("romm", GAME, player, spots, saves.changedSince("romm", GAME, player, spots))
        docs.library[SERVER] = zipOf("a.gci" to "GAME01-new", "b.gci" to "GAME01-new2")
        docs.dieWritingTo = "card/b.gci"
        assertThrows(AppDied::class.java) { saves.place("romm", GAME, player, spots, listOf(placed())) }
        assertTrue(saves.changedSince("romm", GAME, player, spots).slots.isEmpty())
        val backup = Files.walk(backups).use { paths -> paths.filter(Files::isRegularFile).findFirst().get() }
        assertArrayEquals("GAME01-old".toByteArray(), saveEntries(Files.readAllBytes(backup), setOf(""))!!["a.gci"])
        assertArrayEquals(zipOf("a.gci" to "GAME01-new", "b.gci" to "GAME01-new2"), docs.library[SERVER])
    }

    private fun filteredCard(): Player = object : Player by Folders(listOf(SaveFolderPart("", "card"))) {
        override fun saveArchiveFilter(slot: String, game: app.foldcade.api.plugin.GameFileReader) = object : SaveArchiveFilter {
            override val headerSize = 6
            override fun accepts(path: String, header: ByteArray) = '/' !in path && String(header) == "GAME01"
        }
    }

    @Test
    fun aSpotIsTheFoldersThePlayerNamesFromTheHeader() {
        val player = Folders()
        val spots = saves.spots(player, GAME, LaunchTarget.ContentUri(ROM_URI))
        assertEquals(listOf(SaveSpot("title", TREE, "Game (USA).zip", PARTS)), spots)
        assertArrayEquals(HEADER.copyOf(4), player.headerSeen)
        assertTrue(saves.spots(Folders(parts = listOf(SaveFolderPart("a/b", "x"))), GAME, LaunchTarget.ContentUri(ROM_URI)).isEmpty())
        assertTrue(saves.spots(Folders(parts = listOf(SaveFolderPart("a", "../x"))), GAME, LaunchTarget.ContentUri(ROM_URI)).isEmpty())
        assertTrue(saves.spots(Folders(parts = listOf(SaveFolderPart("a", "x"), SaveFolderPart("a", "y"))), GAME, LaunchTarget.ContentUri(ROM_URI)).isEmpty())
        assertTrue(saves.spots(Folders(parts = emptyList()), GAME, LaunchTarget.ContentUri(ROM_URI)).isEmpty())
    }

    @Test
    fun localFoldersAreHandedOverAsOneZipOnce() {
        docs.put("$DATA/00000001/00.SAV", "progress")
        docs.put("$DATA/00000001.metadata", "meta")
        docs.mkdirs("$EXTDATA/user")
        val spots = spots()
        val observed = saves.changedSince("romm", GAME, PLAYER, spots).slots.single()
        val staged = Files.readAllBytes(Paths.get(URI(observed.contentUri!!)))
        assertEquals(md5Hex(staged), observed.contentHash)
        assertEquals(
            listOf("data/00000001.metadata", "data/00000001/", "data/00000001/00.SAV", "extdata/user/"),
            saveEntries(staged, setOf("data", "extdata"))!!.keys.toList(),
        )
        saves.noteHandedOver("romm", GAME, PLAYER, spots, ObservedSaves(listOf(observed)))
        assertFalse(Files.list(handover).use { it.findAny().isPresent })
        assertTrue(saves.changedSince("romm", GAME, PLAYER, spots).slots.isEmpty())
        docs.put("$DATA/00000001/00.SAV", "more progress")
        assertEquals(1, saves.changedSince("romm", GAME, PLAYER, spots).slots.size)
    }

    @Test fun repairUsesTheRawWorkingArchiveHashAfterKeepingTheLiveFolder() {
        val spot = spots().single()
        val file = "$DATA/00000001/00.SAV"
        docs.put(file, "live folder progress")
        val captured = saves.readSpot(spot)!!.first
        docs.library[SERVER] = zipOf("data/00000001/00.SAV" to "server head")
        assertFalse(saves.placeAfterBackup(GAME, PLAYER, spot, placed(), null))
        assertFalse(saves.placeAfterBackup(GAME, PLAYER, spot, placed(), app.foldcade.romm.rommSaveHash(captured)))
        assertEquals("live folder progress", docs.text(file))

        docs.put(file, "newer local write")
        assertFalse(saves.placeAfterBackup(GAME, PLAYER, spot, placed(), md5Hex(captured)))
        assertEquals("newer local write", docs.text(file))
        docs.put(file, "live folder progress")
        assertTrue(saves.placeAfterBackup(GAME, PLAYER, spot, placed(), md5Hex(captured)))
        assertEquals("server head", docs.text(file))
    }

    @Test
    fun anArgosyZipIsUnpackedIntoAnEmptyFolder() {
        // As Argosy uploads them: a folder entry for the part, other folders listed, its own times.
        docs.library[SERVER] = zipOf(
            "data/" to null,
            "data/00000001/" to null,
            "data/00000001/00.SAV" to "server",
            "data/00000001.metadata" to "meta",
            "extdata/" to null,
            "extdata/user/" to null,
            "extdata/icon" to "icon",
        )
        val spots = spots()
        assertTrue(saves.place("romm", GAME, PLAYER, spots, listOf(placed())))
        assertEquals("server", docs.text("$DATA/00000001/00.SAV"))
        assertEquals("meta", docs.text("$DATA/00000001.metadata"))
        assertEquals("icon", docs.text("$EXTDATA/icon"))
        assertTrue("$EXTDATA/user" in docs.folders)
        assertTrue(saves.changedSince("romm", GAME, PLAYER, spots).slots.isEmpty())
        val writes = docs.writes
        val changed = mutableListOf<String>()
        assertTrue(saves.place("romm", GAME, PLAYER, spots, listOf(placed()), changed))
        assertEquals(writes, docs.writes)
        assertTrue(changed.isEmpty())
    }

    @Test
    fun aKnownSaveIsBackedUpAndReplacedButAFolderTheZipLacksStays() {
        docs.put("$DATA/00000001/00.SAV", "old")
        docs.put("$DATA/00000001/03.SAV", "stale")
        docs.put("$EXTDATA/user/progress", "kept")
        val spots = spots()
        saves.noteHandedOver("romm", GAME, PLAYER, spots, saves.changedSince("romm", GAME, PLAYER, spots))
        docs.library[SERVER] = zipOf("data/00000001/00.SAV" to "new")
        val changed = mutableListOf<String>()
        assertTrue(saves.place("romm", GAME, PLAYER, spots, listOf(placed()), changed))
        assertEquals(listOf("title"), changed)
        assertEquals("new", docs.text("$DATA/00000001/00.SAV"))
        assertNull(docs.text("$DATA/00000001/03.SAV"))
        assertEquals("kept", docs.text("$EXTDATA/user/progress"))
        val kept = Files.walk(backups).use { stream -> stream.filter { Files.isRegularFile(it) }.toList() }.single()
        assertTrue(kept.fileName.toString().endsWith("Game (USA).zip"))
        val backedUp = saveEntries(Files.readAllBytes(kept), setOf("data", "extdata"))!!
        assertEquals("old", backedUp["data/00000001/00.SAV"]!!.toString(Charsets.UTF_8))
        assertEquals("stale", backedUp["data/00000001/03.SAV"]!!.toString(Charsets.UTF_8))
        assertTrue(saves.changedSince("romm", GAME, PLAYER, spots).slots.isEmpty())
    }

    @Test
    fun anUnseenLocalSaveIsNeverReplaced() {
        docs.put("$DATA/00000001/00.SAV", "player")
        docs.library[SERVER] = zipOf("data/00000001/00.SAV" to "server")
        assertFalse(saves.place("romm", GAME, PLAYER, spots(), listOf(placed())))
        assertEquals("player", docs.text("$DATA/00000001/00.SAV"))
        assertEquals(0, docs.writes)
    }

    @Test
    fun aFolderThatCannotBeListedIsNeitherHandedOverNorWrittenOver() {
        docs.put("$DATA/00000001/00.SAV", "player")
        docs.unlistable = true
        val spots = spots()
        assertTrue(saves.changedSince("romm", GAME, PLAYER, spots).slots.isEmpty())
        docs.library[SERVER] = zipOf("data/00000001/00.SAV" to "server")
        assertFalse(saves.place("romm", GAME, PLAYER, spots, listOf(placed())))
        assertEquals(0, docs.writes)
    }

    @Test
    fun aZipThatReachesOutsideItsFoldersIsRefused() {
        val spots = spots()
        for (zip in listOf(
            zipOf("data/../../escape" to "x"),
            zipOf("other/file" to "x"),
            zipOf("data" to "x"),
            zipOf("data/" to null, "extdata/user/" to null),
            "not a zip".toByteArray(),
        )) {
            docs.library[SERVER] = zip
            assertFalse(saves.place("romm", GAME, PLAYER, spots, listOf(placed())))
        }
        assertTrue(docs.files.isEmpty())
    }

    @Test
    fun aZipCutShortIsRefusedRatherThanReadAsFewerFiles() {
        docs.put("$DATA/00000001/00.SAV", "old")
        docs.put("$DATA/00000001/01.SAV", "old one")
        val spots = spots()
        saves.noteHandedOver("romm", GAME, PLAYER, spots, saves.changedSince("romm", GAME, PLAYER, spots))
        val whole = zipOf("data/00000001/00.SAV" to "new", "data/00000001/01.SAV" to "new one")
        // Cut just before the second entry's header: what is left still reads as a zip of one file.
        val second = (4 until whole.size).first { at ->
            whole[at] == 0x50.toByte() && whole[at + 1] == 0x4b.toByte() && whole[at + 2] == 0x03.toByte() && whole[at + 3] == 0x04.toByte()
        }
        val cut = whole.copyOf(second)
        assertEquals(1, java.util.zip.ZipInputStream(cut.inputStream()).use { input -> generateSequence { input.nextEntry }.count() })
        assertNull(saveEntries(cut, setOf("data", "extdata")))
        docs.library[SERVER] = cut
        assertFalse(saves.place("romm", GAME, PLAYER, spots, listOf(placed())))
        assertEquals("old one", docs.text("$DATA/00000001/01.SAV"))
    }

    @Test
    fun aFailedWritePutsTheOldFilesBack() {
        docs.put("$DATA/00000001/00.SAV", "old")
        docs.put("$DATA/00000001/01.SAV", "old one")
        val spots = spots()
        saves.noteHandedOver("romm", GAME, PLAYER, spots, saves.changedSince("romm", GAME, PLAYER, spots))
        docs.library[SERVER] = zipOf("data/00000001/00.SAV" to "new", "data/00000001/02.SAV" to "new two")
        docs.failWritesTo = "$DATA/00000001/02.SAV"
        assertFalse(saves.place("romm", GAME, PLAYER, spots, listOf(placed())))
        assertEquals("old", docs.text("$DATA/00000001/00.SAV"))
        assertEquals("old one", docs.text("$DATA/00000001/01.SAV"))
        assertNull(docs.text("$DATA/00000001/02.SAV"))
        assertTrue(saves.changedSince("romm", GAME, PLAYER, spots).slots.isEmpty())
    }

    @Test
    fun anUndoNeverRemovesASaveTheFirstReadMissed() {
        docs.put("$DATA/00000001/00.SAV", "synced")
        saves.noteHandedOver("romm", GAME, PLAYER, spots(), saves.changedSince("romm", GAME, PLAYER, spots()))
        // Android's storage provider lists the folder as empty, then right again by the undo.
        var hidden = true
        val flaky = object : SaveDocuments by docs {
            override fun list(folderUri: String, name: String) = if (hidden) null else docs.list(folderUri, name)
            override fun find(folderUri: String, name: String) = if (hidden) null else docs.find(folderUri, name)
            override fun createFolder(folderUri: String, name: String): Boolean { hidden = false; return false }
            override fun create(folderUri: String, name: String): String? { hidden = false; return null }
        }
        val sync = PlayerSaves(flaky, marks, backups, handover)
        val spots = sync.spots(PLAYER, GAME, LaunchTarget.ContentUri(ROM_URI))
        docs.library[SERVER] = zipOf("data/00000001/00.SAV" to "server")
        assertFalse(sync.place("romm", GAME, PLAYER, spots, listOf(placed())))
        assertEquals("synced", docs.text("$DATA/00000001/00.SAV"))
        assertTrue(sync.changedSince("romm", GAME, PLAYER, spots).slots.isEmpty())
    }

    @Test
    fun anUndoKeepsAFolderOfSavesTheFirstReadMissedEvenAfterFindingIt() {
        docs.put("$DATA/00000001/00.SAV", "synced")
        docs.put("$DATA/00000001/01.SAV", "other")
        saves.noteHandedOver("romm", GAME, PLAYER, spots(), saves.changedSince("romm", GAME, PLAYER, spots()))
        // The first read is empty. Making the folder finds the one already there, as Android does,
        // and a file that is already there can't be made again.
        var hidden = true
        val flaky = object : SaveDocuments by docs {
            override fun list(folderUri: String, name: String) = if (hidden) null else docs.list(folderUri, name)
            override fun find(folderUri: String, name: String) = if (hidden) null else docs.find(folderUri, name)
            override fun createFolder(folderUri: String, name: String): Boolean { hidden = false; return docs.createFolder(folderUri, name) }
            override fun create(folderUri: String, name: String): String? =
                if (docs.find(folderUri, name) != null) null else docs.create(folderUri, name)
        }
        val sync = PlayerSaves(flaky, marks, backups, handover)
        val spots = sync.spots(PLAYER, GAME, LaunchTarget.ContentUri(ROM_URI))
        docs.library[SERVER] = zipOf("data/00000001/" to null, "data/00000001/00.SAV" to "server")
        assertFalse(sync.place("romm", GAME, PLAYER, spots, listOf(placed())))
        assertEquals("synced", docs.text("$DATA/00000001/00.SAV"))
        assertEquals("other", docs.text("$DATA/00000001/01.SAV"))
    }

    @Test
    fun aPlacementTheAppDiedInIsNotHandedOverAsProgress() {
        docs.put("$DATA/00000001/00.SAV", "old")
        docs.put("$DATA/00000001/01.SAV", "old one")
        val spots = spots()
        saves.noteHandedOver("romm", GAME, PLAYER, spots, saves.changedSince("romm", GAME, PLAYER, spots))
        docs.library[SERVER] = zipOf("data/00000001/00.SAV" to "new", "data/00000001/02.SAV" to "new two")
        // The app dies creating the second file, after 01.SAV went and 00.SAV was written.
        docs.dieWritingTo = "$DATA/00000001/02.SAV"
        assertThrows(AppDied::class.java) { saves.place("romm", GAME, PLAYER, spots, listOf(placed())) }
        assertEquals("new", docs.text("$DATA/00000001/00.SAV"))
        assertNull(docs.text("$DATA/00000001/01.SAV"))
        docs.dieWritingTo = null
        assertTrue(saves.changedSince("romm", GAME, PLAYER, spots).slots.isEmpty())
        // The next placement replaces the torn files.
        assertTrue(saves.place("romm", GAME, PLAYER, spots, listOf(placed())))
        assertEquals("new two", docs.text("$DATA/00000001/02.SAV"))
        assertTrue(saves.changedSince("romm", GAME, PLAYER, spots).slots.isEmpty())
        // Play after that is progress again.
        docs.put("$DATA/00000001/00.SAV", "played")
        assertEquals(1, saves.changedSince("romm", GAME, PLAYER, spots).slots.size)
    }

    @Test
    fun aPlayerRunAfterAnInterruptedPlacementIsProgressOnceTheTornFilesAreRecorded() {
        docs.put("$DATA/00000001/00.SAV", "old")
        val spots = spots()
        saves.noteHandedOver("romm", GAME, PLAYER, spots, saves.changedSince("romm", GAME, PLAYER, spots))
        docs.library[SERVER] = zipOf("data/00000001/00.SAV" to "new", "data/00000001/02.SAV" to "new two")
        docs.dieWritingTo = "$DATA/00000001/02.SAV"
        assertThrows(AppDied::class.java) { saves.place("romm", GAME, PLAYER, spots, listOf(placed())) }
        docs.dieWritingTo = null
        assertTrue(saves.changedSince("romm", GAME, PLAYER, spots).slots.isEmpty())
        docs.put("$DATA/00000001/00.SAV", "played on its own")
        assertEquals(1, saves.changedSince("romm", GAME, PLAYER, spots).slots.size)
    }

    @Test
    fun playAfterAnUndoThatFailedIsProgress() {
        docs.put("$DATA/00000001/00.SAV", "old")
        val spots = spots()
        saves.noteHandedOver("romm", GAME, PLAYER, spots, saves.changedSince("romm", GAME, PLAYER, spots))
        docs.library[SERVER] = zipOf("data/00000001/00.SAV" to "new")
        // The write tears, and so does putting the old bytes back.
        docs.failWritesTo = "$DATA/00000001/00.SAV"
        assertFalse(saves.place("romm", GAME, PLAYER, spots, listOf(placed())))
        docs.failWritesTo = null
        assertTrue(saves.changedSince("romm", GAME, PLAYER, spots).slots.isEmpty())
        docs.put("$DATA/00000001/00.SAV", "played on its own")
        assertEquals(1, saves.changedSince("romm", GAME, PLAYER, spots).slots.size)
    }

    @Test
    fun aZipIsTheSameBytesInAnyTimeZone() {
        val entries = saveEntries(zipOf("data/a" to "x"), setOf("data"))!!
        val zone = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
            val west = saveZip(entries)
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"))
            assertArrayEquals(west, saveZip(entries))
        } finally {
            TimeZone.setDefault(zone)
        }
    }

    @Test
    fun foldersWithNoFileAreNoSaveAndAreReplacedWhenOneIsPlaced() {
        docs.mkdirs("$DATA/00000001")
        docs.mkdirs("$DATA/00000002")
        val spots = spots()
        assertTrue(saves.changedSince("romm", GAME, PLAYER, spots).slots.isEmpty())
        docs.library[SERVER] = zipOf("data/00000001/00.SAV" to "server")
        assertTrue(saves.place("romm", GAME, PLAYER, spots, listOf(placed())))
        assertEquals("server", docs.text("$DATA/00000001/00.SAV"))
        assertFalse("$DATA/00000002" in docs.folders)
        assertFalse(Files.list(backups).use { it.findAny().isPresent })
        assertTrue(saves.changedSince("romm", GAME, PLAYER, spots).slots.isEmpty())
    }

    @Test
    fun twoZipsOfTheSameFilesHaveTheSameEntriesAndBytes() {
        val listed = saveEntries(zipOf("data/" to null, "data/a/" to null, "data/a/b" to "x"), setOf("data"))!!
        val bare = saveEntries(zipOf("data/a/b" to "x"), setOf("data"))!!
        assertEquals(listed.keys, bare.keys)
        assertArrayEquals(saveZip(listed), saveZip(bare))
        assertNull(saveEntries(zipOf("data/a" to "x", "data/a/b" to "y"), setOf("data")))
    }

    private fun spots(): List<SaveSpot> = saves.spots(PLAYER, GAME, LaunchTarget.ContentUri(ROM_URI))

    private fun placed(): PlacedSave = PlacedSave("title", SERVER, md5Hex(docs.library.getValue(SERVER)))

    /** A zip as other tools write it: entries as given, with a time of their own. */
    private fun zipOf(vararg entries: Pair<String, String?>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, text) in entries) {
                zip.putNextEntry(ZipEntry(name).apply { time = 1_760_000_000_000 })
                if (text != null) zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private class Folders(private val parts: List<SaveFolderPart> = PARTS) : Player {
        var headerSeen: ByteArray? = null
        override val id = "azahar"
        override val displayName = "Azahar"
        override val platformId = "nintendo-3ds"
        override val packageNames = emptyList<String>()
        override val needsLocalFile = true
        override val startDisplay = StartDisplay.Primary
        override val occupiesBothDisplays = true
        override val requiresImportedGame = false
        override val romHeaderSize = 4
        override fun saveDeclarations(game: Game) = listOf(SaveDeclaration("title", TREE))
        override fun saveFolders(slot: String, romFileName: String, romHeader: ByteArray): List<SaveFolderPart> {
            headerSeen = romHeader
            return parts
        }
        override fun launchIntent(request: LaunchRequest): PlayerIntent = error("unused")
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

    /** A document tree: files and folders by path below [TREE]. */
    private class TreeDocuments : SaveDocuments {
        val names = mutableMapOf<String, String>()
        val heads = mutableMapOf<String, ByteArray>()
        val library = mutableMapOf<String, ByteArray>()
        val files = sortedMapOf<String, ByteArray>()
        val folders = sortedSetOf<String>()
        var writes = 0
        var unlistable = false
        var failWritesTo: String? = null
        var dieWritingTo: String? = null

        fun mkdirs(path: String) {
            var folder = path
            while (folder.isNotEmpty()) {
                folders += folder
                folder = folder.substringBeforeLast('/', "")
            }
        }

        fun put(path: String, text: String) {
            mkdirs(path.substringBeforeLast('/'))
            files[path] = text.toByteArray()
        }

        fun text(path: String): String? = files[path]?.toString(Charsets.UTF_8)

        private fun uri(path: String) = "$TREE/$path"

        private fun path(uri: String) = uri.removePrefix("$TREE/")

        override fun displayName(uri: String): String? = names[uri]

        override fun head(uri: String, size: Int): ByteArray? = (heads[uri] ?: read(uri))?.let { it.copyOf(minOf(size, it.size)) }

        override fun find(folderUri: String, name: String): String? = uri(name).takeIf { name in files }

        override fun create(folderUri: String, name: String): String {
            if (name == dieWritingTo) throw AppDied()
            mkdirs(name.substringBeforeLast('/', ""))
            files[name] = ByteArray(0)
            return uri(name)
        }

        override fun read(uri: String): ByteArray? = library[uri] ?: files[path(uri)]

        override fun write(uri: String, bytes: ByteArray) {
            val path = path(uri)
            if (path == dieWritingTo) throw AppDied()
            if (path == failWritesTo) {
                files[path] = bytes.copyOf(1)
                throw IOException("disk full")
            }
            writes++
            files[path] = bytes
        }

        override fun delete(uri: String): Boolean {
            val path = path(uri)
            files.remove(path)
            files.keys.removeIf { it.startsWith("$path/") }
            folders.removeIf { it == path || it.startsWith("$path/") }
            return true
        }

        override fun list(folderUri: String, name: String): List<SaveEntry>? {
            if (unlistable) throw IOException("provider did not answer")
            if (name !in folders) return null
            val below = "$name/"
            return folders.filter { it.startsWith(below) }.map { SaveEntry(it.removePrefix(below), uri(it), isFolder = true) } +
                files.keys.filter { it.startsWith(below) }.map { SaveEntry(it.removePrefix(below), uri(it), isFolder = false) }
        }

        override fun createFolder(folderUri: String, name: String): Boolean {
            mkdirs(name)
            return true
        }
    }

    /** The process going away: not an [Exception], so nothing in the save code catches it. */
    private class AppDied : Error("app died")

    private companion object {
        const val TREE = "content://tree/azahar"
        const val ROM_URI = "content://roms/game.cci"
        const val SERVER = "lib://title"
        const val DATA = "sdmc/title/00040000/00030100/data"
        const val EXTDATA = "sdmc/extdata/00000000/00000301"
        val PARTS = listOf(SaveFolderPart("data", DATA), SaveFolderPart("extdata", EXTDATA))
        val HEADER = byteArrayOf(1, 2, 3, 4, 5, 6)
        val PLAYER = Folders()
        val GAME = Game(
            backendId = "romm",
            remoteKey = "29",
            platformId = "nintendo-3ds",
            availability = Availability.Cached,
            label = "Game (USA)",
        )
    }
}
