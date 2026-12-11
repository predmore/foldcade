package app.foldcade.plugins.fractal

import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.GameFileReader
import app.foldcade.api.plugin.LaunchFlag
import app.foldcade.api.plugin.LaunchRequest
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.api.plugin.PluginEntry
import app.foldcade.api.plugin.PluginException
import app.foldcade.api.plugin.SaveDeclaration
import app.foldcade.api.plugin.SaveFolderAccess
import app.foldcade.api.plugin.SaveFolderEntry
import app.foldcade.api.plugin.SaveFolderPart
import app.foldcade.api.plugin.SaveSyncState
import app.foldcade.api.plugin.StartDisplay
import java.util.ServiceLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FractalPlayerTest {
    private val player = FractalPlayer()
    private val game = Game("local-folder", "1", "wiiu", Availability.LocalOnly, "Foldcade Test Title")
    private val tree = "content://com.android.externalstorage.documents/tree/primary%3ARoms/document/primary%3ARoms%2Fwiiu%2F"

    private class Folder(private val files: Map<String, String>) : SaveFolderAccess {
        override fun list(path: String): List<SaveFolderEntry>? = if (path.isNotEmpty()) null else
            files.keys.map { it.substringBefore('/') }.distinct().map { name -> SaveFolderEntry(name, files.keys.any { it.startsWith("$name/") }, 1) }
        override fun read(path: String, limit: Int): ByteArray? = files[path]?.toByteArray()?.takeIf { it.size <= limit }
        override fun read(path: String, offset: Long, length: Int): ByteArray? = null
        override fun write(path: String, bytes: ByteArray): Boolean = error("read only")
        override fun createFolder(path: String): Boolean = error("read only")
        override fun moveToBackup(path: String): Boolean = error("read only")
    }

    /** As Cemu writes its settings, trimmed to what Foldcade reads and some neighbours. */
    private fun settings(mlc: String = "<mlc_path></mlc_path>") = """
        |<?xml version="1.0" encoding="UTF-8"?>
        |<content>
        |    <logflag>0</logflag>
        |    $mlc
        |    <permanent_storage>true</permanent_storage>
        |    <language>1</language>
        |</content>
        |""".trimMargin()

    private fun opened(text: String = settings()) = Folder(mapOf(FractalPlayer.SETTINGS to text, "mlc01/sys/x" to "", "keys.txt" to ""))

    private fun launch(uri: String, packageName: String = FractalPlayer.PACKAGE) =
        player.launchIntent(LaunchRequest(game, LaunchTarget.ContentUri(uri), packageName))

    @Test
    fun serviceFileLoadsTheEntry() {
        val loaded = ServiceLoader.load(PluginEntry::class.java, FractalPlayerTest::class.java.classLoader)
            .filterIsInstance<FractalEntry>()
            .single()
        assertTrue(loaded.platforms.isEmpty())
        val player = loaded.players.single()
        assertEquals("fractal", player.id)
        assertEquals("Fractal", player.displayName)
        assertEquals("wiiu", player.platformId)
        assertEquals(listOf("dev.dfd.fractal"), player.packageNames)
        assertTrue(player.needsLocalFile)
        assertFalse(player.opensByPath)
        // The GamePad's screen is on the Thor's bottom display, once it is turned on in Fractal.
        assertEquals(StartDisplay.Primary, player.startDisplay)
        assertTrue(player.occupiesBothDisplays)
        assertEquals(FractalPlayer.FIRST_PLAY_NOTE, player.firstPlayNote)
        // Its steps happen during a game, so the note's only way on is Play.
        assertTrue(player.firstPlayNoteInGame)
    }

    @Test
    fun theBottomScreenHintRepeatsTheStepsInFractalsOwnWords() {
        val hint = checkNotNull(player.bottomScreenHint)
        assertEquals(FractalPlayer.BOTTOM_SCREEN_HINT, hint)
        val lines = hint.lines()
        // Broken at the comma, so the setting's name never wraps across lines.
        assertEquals(listOf("The GamePad screen is off.", "Press Back to open Fractal’s Game menu,", "then turn on Show GamePad screen."), lines)
        // Fractal's labels, exactly as the note names them.
        val note = checkNotNull(player.firstPlayNote)
        for (label in listOf("Back", "Game menu", "Show GamePad screen")) {
            assertTrue(label, label in hint)
            assertTrue(label, label in note)
        }
        // Short enough to read at a glance on the bottom screen during a game.
        assertTrue(hint, lines.all { it.length <= 80 })
        for (word in listOf("http", "Foldcade", "\"")) assertFalse(word, hint.contains(word, ignoreCase = true))
    }

    @Test
    fun theFirstPlayNoteSaysHowToTurnOnTheGamePadScreenInFractalsOwnWords() {
        val note = checkNotNull(player.firstPlayNote)
        val lines = note.lines()
        assertTrue(note, "beta" in lines[0])
        assertTrue(note, "GamePad screen is off until you turn it on:" in lines[0])
        // Steps the dialog numbers, after its lead, naming Fractal's own menu and switch.
        assertEquals(3, lines.size)
        assertTrue(lines[1].startsWith("1. "))
        assertTrue(lines[1], "press Back" in lines[1] && "Game menu" in lines[1])
        assertTrue(lines[2].startsWith("2. "))
        assertTrue(lines[2], "Turn on Show GamePad screen" in lines[2] && "bottom screen" in lines[2])
        // Foldcade doesn't change the setting for the user, and promises nothing about games.
        for (word in listOf("http", "official", "download", "compatib", "plays ", "works", "Foldcade")) {
            assertFalse(word, note.contains(word, ignoreCase = true))
        }
    }

    @Test
    fun aGameStartsByNamingTheEmulationActivityWithItsReadableUri() {
        for (name in listOf("Foldcade%20Test%20Title.wua", "Vol.%202%20Test.wux", "disc.WUD", "image.iso", "homebrew.wuhb", "app.elf",
                "Foldcade%20Test%20Title%2Fcode%2Ftest.rpx")) {
            val uri = tree + name
            val intent = launch(uri)
            assertEquals(name, "dev.dfd.fractal", intent.packageName)
            assertEquals("dev.dfd.fractal.emulation.EmulationActivity", intent.componentClass)
            assertEquals("android.intent.action.VIEW", intent.action)
            assertEquals(uri, intent.dataUri)
            assertTrue(intent.grantReadUri)
            assertNull(intent.mimeType)
            assertTrue(intent.extras.isEmpty())
            assertEquals(setOf(LaunchFlag.NewTask, LaunchFlag.ClearTop, LaunchFlag.ClearTask, LaunchFlag.SameStartResumes), intent.flags)
        }
    }

    @Test
    fun anyOtherFileOrTargetIsRefused() {
        for (name in listOf("Game.zip", "Game.7z", "Game.wua.part", "Game", "notes.txt")) {
            val refused = assertThrows(PluginException.NotFound::class.java) { launch(tree + name) }
            assertEquals(name, FractalPlayer.WRONG_FILE, refused.message)
        }
        assertThrows(PluginException.NotFound::class.java) { launch(tree + "Game.wua", packageName = "other.app") }
        assertThrows(PluginException.NotFound::class.java) {
            player.launchIntent(LaunchRequest(game, LaunchTarget.SharedFile("/storage/emulated/0/Roms/Game.wua", tree + "Game.wua"), FractalPlayer.PACKAGE))
        }
        assertThrows(PluginException.NotFound::class.java) { launch("file:///storage/emulated/0/Game.wua") }
    }

    @Test
    fun theSaveFolderIsFractalsOwnProviderRoot() {
        assertEquals("content://dev.dfd.fractal.provider/root/root", player.suggestedSaveFolder)
        assertEquals(setOf("settings.xml", "mlc01"), player.saveFolderMarkers)
        assertTrue(player.saveDeclarations(game).isEmpty())
        assertFalse(player.hasSaveFolder())
        player.bindSaveFolder("file:///storage/emulated/0/Android/data/dev.dfd.fractal/files")
        assertFalse(player.hasSaveFolder())
        val root = "content://dev.dfd.fractal.provider/tree/root"
        player.bindSaveFolder(root)
        assertEquals(listOf(SaveDeclaration("saves", root)), player.saveDeclarations(game))
        assertEquals("Saves", player.saveSyncLabel)
        assertEquals("Syncs .wua game saves", player.saveSyncScope.caption)
    }

    @Test
    fun aWuaGamesSaveIsItsTitlesSaveFolder() {
        val wua = Fixture("game-update-dlc.wua", "Foldcade Test Title.wua")
        assertEquals(listOf(SaveFolderPart("", "mlc01/usr/save/00050000/1f00d000")), player.findSaveFolderParts("saves", wua, opened()))
        // Before Fractal's first run there are no settings yet: its storage will be made in its folder.
        assertEquals(listOf(SaveFolderPart("", "mlc01/usr/save/00050000/1f00d000")), player.findSaveFolderParts("saves", wua, Folder(emptyMap())))
        assertNull(player.findSaveFolderParts("other", wua, opened()))
        // Two games, or an update alone, name no single game.
        assertNull(player.findSaveFolderParts("saves", Fixture("two-games.wua", "Two.wua"), opened()))
        assertNull(player.findSaveFolderParts("saves", Fixture("update-only.wua", "Update.wua"), opened()))
    }

    @Test
    fun onlyAWuaSyncs() {
        val bytes = Fixture("game-update-dlc.wua", "x").bytes
        for (name in listOf("Game.wud", "Game.wux", "Game.iso", "test.rpx", "Game.wuhb", null)) {
            assertNull(name, player.findSaveFolderParts("saves", Fixture(bytes, name), opened()))
        }
        assertTrue(FractalPlayer.syncsFile("Game.WUA"))
        assertFalse(FractalPlayer.syncsFile("Game.wux"))
    }

    @Test
    fun storageOutsideTheDataFolderStopsEverySave() {
        val wua = Fixture("game-update-dlc.wua", "Game.wua")
        assertEquals(SaveSyncState.Syncing, player.saveSyncState(opened()))
        assertEquals(SaveSyncState.Syncing, player.saveSyncState(Folder(emptyMap())))
        for (default in listOf("<mlc_path/>", "<mlc_path>/storage/emulated/0/Android/data/dev.dfd.fractal/files/mlc01</mlc_path>",
                "<mlc_path>/storage/emulated/10/Android/data/dev.dfd.fractal/files/mlc01/</mlc_path>")) {
            assertEquals(default, SaveSyncState.Syncing, player.saveSyncState(opened(settings(default))))
        }
        for (elsewhere in listOf("<mlc_path>/storage/emulated/0/Cemu/mlc01</mlc_path>",
                "<mlc_path>/storage/emulated/0/Android/data/dev.dfd.fractal/files/other</mlc_path>",
                "<mlc_path>/storage/emulated/0/Android/data/dev.dfd.fractal.other/files/mlc01</mlc_path>")) {
            val custom = opened(settings(elsewhere))
            assertEquals(elsewhere, SaveSyncState.NeedsSetup(FractalPlayer.MLC_ELSEWHERE), player.saveSyncState(custom))
            assertNull(player.findSaveFolderParts("saves", wua, custom))
        }
        // Read twice, the path could be either: never a guess.
        val twice = opened(settings("<mlc_path></mlc_path><mlc_path>/sdcard/mlc01</mlc_path>"))
        assertEquals(SaveSyncState.NeedsSetup(FractalPlayer.UNREADABLE), player.saveSyncState(twice))
        assertNull(player.findSaveFolderParts("saves", wua, twice))
        assertEquals(SaveSyncState.NeedsSetup(FractalPlayer.UNREADABLE), player.saveSyncState(opened("<content>\u0000</content>")))
        val huge = opened(settings() + " ".repeat(300 * 1024))
        assertEquals(SaveSyncState.NeedsSetup(FractalPlayer.UNREADABLE), player.saveSyncState(huge))
        // Fractal needs no setup in Foldcade's sense: a game can always start.
        assertNull(player.setupSteps(opened(settings("<mlc_path>/x/mlc01</mlc_path>"))))
        assertNull(player.setupSteps(null))
    }

    @Test
    fun aSavePathIsTheTitleIdSplitInTwo() {
        assertEquals("mlc01/usr/save/00050000/10143500", FractalPlayer.savePath("0005000010143500"))
        assertThrows(IllegalArgumentException::class.java) { FractalPlayer.savePath("0005000010143500/..") }
        assertThrows(IllegalArgumentException::class.java) { FractalPlayer.savePath("0005000010143A00") }
    }

    @Test
    fun aDocumentsNameIsItsIdsLastPart() {
        assertEquals("Game.wua", FractalPlayer.documentName(tree + "Game.wua"))
        assertEquals("test.rpx", FractalPlayer.documentName(tree + "Game%2Fcode%2Ftest.rpx"))
        assertEquals("Game.wua", FractalPlayer.documentName("content://app.foldcade.romm/tree/romm%2F1/document/romm%2F1%2FGame.wua"))
        assertEquals("a+b.iso", FractalPlayer.documentName(tree + "a+b.iso"))
    }
}

/** A synthetic `.wua`, made from made-up folders with the reference ZArchive tool, read as a game file. */
internal class Fixture(val bytes: ByteArray, override val fileName: String?) : GameFileReader {
    constructor(resource: String, fileName: String?) : this(load(resource), fileName)

    var reads = 0
        private set

    /** Each read's offset and length, in order. */
    val readRanges = ArrayList<Pair<Long, Int>>()

    override fun read(offset: Long, length: Int): ByteArray? {
        reads += 1
        readRanges += offset to length
        if (offset < 0 || length < 0) return null
        if (offset >= bytes.size) return ByteArray(0)
        return bytes.copyOfRange(offset.toInt(), minOf(bytes.size.toLong(), offset + length).toInt())
    }

    companion object {
        fun load(resource: String): ByteArray =
            checkNotNull(Fixture::class.java.getResourceAsStream("/wua/$resource")) { resource }.use { it.readBytes() }
    }
}
