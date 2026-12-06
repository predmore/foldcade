package app.foldcade.plugins.xendroid

import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.LaunchFlag
import app.foldcade.api.plugin.LaunchRequest
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.api.plugin.PlayerExtra
import app.foldcade.api.plugin.PlayerIntent
import app.foldcade.api.plugin.PluginEntry
import app.foldcade.api.plugin.PluginException
import app.foldcade.api.plugin.SaveDeclaration
import app.foldcade.api.plugin.SaveFolderAccess
import app.foldcade.api.plugin.SaveFolderEntry
import app.foldcade.api.plugin.SaveFolderPart
import app.foldcade.api.plugin.SaveSyncState
import app.foldcade.api.plugin.StartDisplay
import app.foldcade.plugins.xendroid.Xbox360Fixtures.stfs
import app.foldcade.plugins.xendroid.Xbox360Fixtures.xex
import app.foldcade.plugins.xendroid.Xbox360Fixtures.xiso
import java.util.ServiceLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class XendroidPlayerTest {
    private val player = XendroidPlayer()
    private val game = Game("local-folder", "1", "xbox360", Availability.LocalOnly, "Foldcade Test Disc")
    private val xuid = "E03000003CA53EC0"

    /** As Xendroid+ 0.4.0 writes it after its first run, with the profile it makes. */
    private fun config(slot0: String = "'$xuid'", contentRoot: String = "''", storageRoot: String = "''") = """
        |[Content]
        |license_mask = 0                                # Set license mask for activated content.
        |
        |[Profiles]
        |logged_profile_slot_0_xuid = $slot0
        |logged_profile_slot_1_xuid = ''
        |logged_profile_slot_2_xuid = ''
        |logged_profile_slot_3_xuid = ''
        |
        |[Storage]
        |cache_root = ''                                 # Root path for files used to speed up certain parts of the emulator or the game. These files may be persistent, but they can be deleted without major side effects such as progress loss. If empty, the cache folder under the storage root, or, if available, the cache directory preferred for the OS, will be used.
        |content_root = $contentRoot                     # Root path for guest content storage (saves, etc.), or empty to use the content folder under the storage root.
        |storage_root = $storageRoot                     # Root path for persistent internal data storage (config, etc.), or empty to use the path preferred for the OS, such as the documents folder, or the emulator executable directory if portable.txt is present in it.
        |""".trimMargin()

    private class Folder(private val files: Map<String, String>) : SaveFolderAccess {
        val reads = mutableListOf<String>()
        override fun list(path: String): List<SaveFolderEntry>? = if (path.isNotEmpty()) null else
            files.keys.map { it.substringBefore('/') }.distinct().map { name -> SaveFolderEntry(name, files.keys.any { it.startsWith("$name/") }, 1) }
        override fun read(path: String, limit: Int): ByteArray? {
            reads += path
            return files[path]?.toByteArray()?.takeIf { it.size <= limit }
        }
        override fun read(path: String, offset: Long, length: Int): ByteArray? = null
        override fun write(path: String, bytes: ByteArray): Boolean = error("read only")
        override fun createFolder(path: String): Boolean = error("read only")
        override fun moveToBackup(path: String): Boolean = error("read only")
    }

    private fun used(text: String = config()) = Folder(mapOf(
        XendroidPlayer.DEFAULT_CONFIG to "", XendroidPlayer.CONFIG to text, "content/$xuid/FFFE07D1/00010000/$xuid/Account" to "",
    ))

    private val fresh = Folder(mapOf(XendroidPlayer.DEFAULT_CONFIG to "", "cache/x" to "", "cache0/x" to "", "cache1/x" to ""))

    private fun launch(target: LaunchTarget, packageName: String = XendroidPlayer.PACKAGE): PlayerIntent =
        player.launchIntent(LaunchRequest(game, target, packageName))

    @Test
    fun serviceFileLoadsTheEntry() {
        val loaded = ServiceLoader.load(PluginEntry::class.java, XendroidPlayerTest::class.java.classLoader)
            .filterIsInstance<XendroidEntry>()
            .single()
        assertTrue(loaded.platforms.isEmpty())
        val player = loaded.players.single()
        assertEquals("xendroid", player.id)
        assertEquals("Xendroid+", player.displayName)
        assertEquals("xbox360", player.platformId)
        assertEquals(listOf("xendroid.compose.fork"), player.packageNames)
        assertEquals(StartDisplay.PickerChoice, player.startDisplay)
        assertTrue(player.needsLocalFile)
        assertTrue(player.opensByPath)
        assertFalse(player.occupiesBothDisplays)
        assertFalse(player.requiresImportedGame)
        assertEquals("Saves", player.saveSyncLabel)
        assertEquals("Syncs .iso game saves", player.saveSyncScope?.caption)
        assertEquals("Only .iso games sync. Extracted games and packages don’t yet.", player.saveSyncScope?.detail)
        assertEquals("Syncs .iso saves after setup", player.saveSyncScope?.pendingCaption)
        assertEquals("Only .iso games sync. Finish Xendroid+’s setup to start.", player.saveSyncScope?.pendingDetail)
        assertEquals("Open Xendroid+ once and finish its setup. Give it All files access so it can read your games. You can skip its game folder. " +
            "Then come back to Foldcade. Saves start syncing after that.", XendroidPlayer.stepsOutsideGame(XendroidPlayer.FIRST_RUN))
        assertEquals(XendroidPlayer.NO_PROFILE, XendroidPlayer.stepsOutsideGame(XendroidPlayer.NO_PROFILE))
    }

    @Test
    fun theGameStartsByItsPathInSharedStorage() {
        val path = "/storage/emulated/0/ROMs/Xbox 360/Foldcade Test Disc.iso"
        val intent = launch(LaunchTarget.SharedFile(path, "content://com.android.externalstorage.documents/document/x"))
        assertEquals(
            PlayerIntent(
                packageName = "xendroid.compose.fork",
                componentClass = "xendroid.compose.EmulatorHostActivity",
                action = "xendroid.intent.action.xendroid",
                extras = listOf(PlayerExtra.Text("game_uri", path)),
                flags = setOf(LaunchFlag.NewTask, LaunchFlag.ClearTop, LaunchFlag.ClearTask, LaunchFlag.SameStartResumes),
            ),
            intent,
        )
        assertNull(intent.dataUri)
        assertFalse(intent.grantReadUri)
    }

    @Test
    fun anythingButAnInstalledCopyAndAPathIsRefused() {
        val file = LaunchTarget.SharedFile("/storage/emulated/0/x.iso", "content://x")
        assertThrows(PluginException.NotFound::class.java) { launch(file, "xendroid.compose") }
        assertThrows(PluginException.NotFound::class.java) { launch(LaunchTarget.ContentUri("content://x/x.iso")) }
        assertThrows(PluginException.NotFound::class.java) { launch(LaunchTarget.AppRef(mapOf("a" to "b"))) }
        assertThrows(PluginException.NotFound::class.java) { launch(LaunchTarget.SharedFile("storage/x.iso", "content://x")) }
    }

    @Test
    fun onlyXbox360GameFilesAreStarted() {
        for (name in listOf("Halo 3.iso", "Halo 3.ISO", "Halo 3.zar", "default.xex", "DEFAULT.XEX", "0123456789ABCDEF0123456789ABCDEF01234567")) {
            val path = "/storage/emulated/0/ROMs/Xbox 360/Game/$name"
            assertEquals(name, path, (launch(LaunchTarget.SharedFile(path, "content://x")).extras.single() as PlayerExtra.Text).value)
        }
        // A zip RomM hands over as it is, a loose module, or anything else would leave Xendroid+ starting forever.
        for (name in listOf("Halo 3.zip", "Halo 3.7z", "halo.xex", "Halo 3.iso.part", "notes.txt", "Halo 3.chd")) {
            val failure = assertThrows(name, PluginException.NotFound::class.java) {
                launch(LaunchTarget.SharedFile("/storage/emulated/0/Xbox 360/$name", "content://x"))
            }
            assertEquals("Xendroid+ opens Xbox 360 games as .iso, .zar, default.xex or a package.", failure.message)
        }
    }

    @Test
    fun theFolderPromptOpensOnXendroidsOwnProvider() {
        assertEquals(emptyList<SaveDeclaration>(), player.saveDeclarations(game))
        assertFalse(player.hasSaveFolder())
        player.bindSaveFolder("/storage/emulated/0/Android/data/xendroid.compose.fork/files/compose")
        assertFalse(player.hasSaveFolder())
        val tree = "content://xendroid.compose.fork.DocumentsProvider/tree/%2Fstorage%2Femulated%2F0%2FAndroid%2Fdata%2Fxendroid.compose.fork%2Ffiles%2Fcompose"
        player.bindSaveFolder(tree)
        assertTrue(player.hasSaveFolder())
        assertEquals(listOf(SaveDeclaration("saves", tree)), player.saveDeclarations(game))
        assertEquals("content://xendroid.compose.fork.DocumentsProvider/root/root", player.suggestedSaveFolder)
    }

    @Test
    fun aFreshAndAUsedDataFolderBothHoldAMarker() {
        for (folder in listOf(fresh, used())) {
            val names = folder.list("").orEmpty().map { it.name }
            assertTrue(names.toString(), names.any { it in player.saveFolderMarkers })
        }
    }

    @Test
    fun aGamesSavesArePlayerOnesSavedGamesForItsTitle() {
        val expected = listOf(SaveFolderPart("", "content/$xuid/46430002/00000001"))
        assertEquals(expected, player.findSaveFolderParts("saves", BytesReader(xiso(0x46430002), "Game.iso"), used()))
        assertEquals(expected, player.findSaveFolderParts("saves", BytesReader(xiso(0x46430002), "GAME.ISO"), used()))
        // A lower-case id in the config is the same profile, written as Xendroid+ names its folder.
        assertEquals(expected, player.findSaveFolderParts("saves", BytesReader(xiso(0x46430002), "Game.iso"),
            used(config(slot0 = "\"e03000003ca53ec0\""))))
        assertNull(player.findSaveFolderParts("other", BytesReader(xiso(0x46430002), "Game.iso"), used()))
    }

    @Test
    fun onlyADiscImagesSavesSync() {
        // An extracted game or a package can't match a RomM copy, which RomM serves as a zip.
        assertNull(player.findSaveFolderParts("saves", BytesReader(xex(0x46430001), "default.xex"), used()))
        assertNull(player.findSaveFolderParts("saves", BytesReader(stfs(0x46430003), "0123456789ABCDEF"), used()))
        assertNull(player.findSaveFolderParts("saves", BytesReader(xiso(0x46430002)), used()))
    }

    @Test
    fun aGameWhoseSavesCantBeAttributedHasNoPart() {
        val disc = BytesReader(xiso(0x46430002), "Game.iso")
        val cases = mapOf(
            "fresh install" to fresh,
            "no profile" to used(config(slot0 = "''")),
            "machine xuid" to used(config(slot0 = "'0000000000000000'")),
            "short xuid" to used(config(slot0 = "'E03000003CA53EC'")),
            "non-hex xuid" to used(config(slot0 = "'E03000003CA53EZ0'")),
            "moved content" to used(config(contentRoot = "'/storage/emulated/0/Xenia'")),
            "moved storage" to used(config(storageRoot = "'/storage/emulated/0/Xenia'")),
            "no content_root" to used(config().lines().filterNot { it.startsWith("content_root") }.joinToString("\n")),
            "garbage" to used("\u0000\u0001binary"),
        )
        for ((case, folder) in cases) {
            assertNull(case, player.findSaveFolderParts("saves", disc, folder))
        }
        assertNull(player.findSaveFolderParts("saves", BytesReader(ByteArray(40 * 2048), "blank.iso"), used()))
        assertNull(player.findSaveFolderParts("saves", BytesReader(xex(0x46430001), "Game.zar"), used()))
    }

    @Test
    fun syncStateSaysWhyNoGameSyncs() {
        assertEquals(SaveSyncState.Syncing, player.saveSyncState(used()))
        assertEquals(SaveSyncState.NeedsSetup(XendroidPlayer.NO_PROFILE), player.saveSyncState(used(config(slot0 = "''"))))
        assertEquals(SaveSyncState.NeedsSetup(XendroidPlayer.REMAPPED),
            player.saveSyncState(used(config(contentRoot = "'/storage/emulated/0/Xenia'"))))
        assertEquals(SaveSyncState.NeedsSetup(XendroidPlayer.FIRST_RUN), player.saveSyncState(fresh))
        assertEquals(SaveSyncState.NeedsSetup(XendroidPlayer.UNREADABLE), player.saveSyncState(used("[Storage]\ncontent_root = 1")))
        assertEquals("Xendroid+ keeps its content in another folder, so Foldcade can’t find its saves.", XendroidPlayer.REMAPPED)
        assertEquals("Sign in a profile in Xendroid+, then come back to Foldcade.", XendroidPlayer.NO_PROFILE)
    }

    @Test
    fun setupAsksForTheFirstRunOnlyWhenTheFolderIsPicked() {
        assertNull(player.setupSteps(null))
        assertEquals(
            "Open Xendroid+ once and finish its setup. Give it All files access so it can read your games. You can skip its game folder. Then come back to Foldcade to play.",
            player.setupSteps(fresh),
        )
        assertNull(player.setupSteps(used()))
        assertNull(player.setupSteps(used(config(slot0 = "''"))))
        // A folder that can't be listed says nothing, rather than stop the game.
        val unlisted = object : SaveFolderAccess by fresh {
            override fun list(path: String): List<SaveFolderEntry>? = null
        }
        assertNull(player.setupSteps(unlisted))
    }
}
