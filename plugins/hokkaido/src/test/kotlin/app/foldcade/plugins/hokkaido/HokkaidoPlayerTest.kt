package app.foldcade.plugins.hokkaido

import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.LaunchFlag
import app.foldcade.api.plugin.LaunchRequest
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.api.plugin.PlayerExtra
import app.foldcade.api.plugin.PlayerIntent
import app.foldcade.api.plugin.PluginEntry
import app.foldcade.api.plugin.PluginException
import app.foldcade.api.plugin.StartDisplay
import java.util.ServiceLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HokkaidoPlayerTest {
    private val player = HokkaidoPlayer().apply { libraryAuthority = "app.foldcade.debug.library" }
    private val game = Game("local-folder", "1", "nintendo-switch-2", Availability.LocalOnly, "Foldcade Test Switch 2")
    private val uri = "content://com.android.externalstorage.documents/tree/primary%3AROMs/document/primary%3AROMs%2Fswitch2%2FFoldcade%20Test.nsp"

    @Test fun theServiceLoadsOneSwitch2Player() {
        val entry = ServiceLoader.load(PluginEntry::class.java).filterIsInstance<HokkaidoEntry>().single()
        assertEquals(listOf("hokkaido"), entry.players.map { it.id })
        assertEquals("Hokkaido", player.displayName)
        assertEquals("nintendo-switch-2", player.platformId)
        // The Lichii-era id, which Hokkaido keeps so installs update in place.
        assertEquals(listOf("dev.lichii.android"), player.packageNames)
        assertTrue(player.needsLocalFile)
        assertFalse(player.opensByPath)
        assertTrue(player.prefersSharedFile)
        assertFalse(player.requiresImportedGame)
        assertFalse(player.occupiesBothDisplays)
        assertEquals(StartDisplay.PickerChoice, player.startDisplay)
    }

    @Test fun aGameStartsInTheEmulationActivityByItsContentLink() {
        val intent = player.launchIntent(LaunchRequest(game, LaunchTarget.ContentUri(uri), "dev.lichii.android"))
        assertEquals(PlayerIntent(
            packageName = "dev.lichii.android",
            componentClass = "org.yuzu.yuzu_emu.activities.EmulationActivity",
            action = "android.intent.action.VIEW",
            dataUri = uri,
            mimeType = "application/octet-stream",
            grantReadUri = true,
            flags = setOf(LaunchFlag.NewTask, LaunchFlag.ClearTop, LaunchFlag.ClearTask),
        ), intent)
        // A second start with a file is a switch inside Hokkaido; sending it again would reload the game.
        assertFalse(LaunchFlag.SameStartResumes in intent.flags)
        assertFalse(LaunchFlag.GrantWriteUri in intent.flags)
    }

    @Test fun aNupFileStartsTheSameWay() {
        val nup = uri.replace(".nsp", ".nup")
        val intent = player.launchIntent(LaunchRequest(game, LaunchTarget.ContentUri(nup), "dev.lichii.android"))
        assertEquals(nup, intent.dataUri)
        assertEquals(emptyList<PlayerExtra>(), intent.extras)
        assertEquals(player.launchIntent(LaunchRequest(game, LaunchTarget.ContentUri(uri), "dev.lichii.android"))
            .copy(dataUri = nup), intent)
    }

    @Test fun aGameFolderStartsByItsPathInTheExefsPathExtra() {
        val start = "content://com.android.externalstorage.documents/tree/primary%3AROMs/document/" +
            "primary%3AROMs%2Fswitch2%2FFoldcade%20Test%20Dump%2Fbase%2Fexefs%2Fmain.npdm"
        val intent = player.launchIntent(LaunchRequest(game, LaunchTarget.ContentUri(start), "dev.lichii.android"))
        assertEquals(PlayerIntent(
            packageName = "dev.lichii.android",
            componentClass = "org.yuzu.yuzu_emu.activities.EmulationActivity",
            action = "android.intent.action.VIEW",
            dataUri = start,
            extras = listOf(PlayerExtra.Text("exefs_path", "/storage/emulated/0/ROMs/switch2/Foldcade Test Dump")),
            mimeType = "application/octet-stream",
            grantReadUri = true,
            flags = setOf(LaunchFlag.NewTask, LaunchFlag.ClearTop, LaunchFlag.ClearTask),
        ), intent)
        // Hokkaido hands a profiled game to Banana Native only for a VIEW start with no "game" extra
        // (activities/EmulationActivity.kt:274-285 @ android-0.8.1), so a folder start must stay exactly that.
        assertEquals("android.intent.action.VIEW", intent.action)
        assertTrue(intent.extras.none { it.key == "game" })

        val card = "content://com.android.externalstorage.documents/tree/1A2B-3C4D%3A/document/" +
            "1A2B-3C4D%3Aswitch2%2FFoldcade%20Test%2FBase%2FExeFS%2Fmain.npdm"
        assertEquals(listOf(PlayerExtra.Text("exefs_path", "/storage/1A2B-3C4D/switch2/Foldcade Test")),
            player.launchIntent(LaunchRequest(game, LaunchTarget.ContentUri(card), "dev.lichii.android")).extras)
    }

    @Test fun aSharedFileSendsThePlainPathWithoutAGrant() {
        val path = "/storage/emulated/0/ROMs/Game (Game + Update).nup"
        val link = "content://app.foldcade.romm.folders/tree/a/document/Game%20(Game%20+%20Update).nup"
        val content = player.launchIntent(LaunchRequest(game, LaunchTarget.ContentUri(link), HokkaidoPlayer.PACKAGE))
        val shared = player.launchIntent(LaunchRequest(game, LaunchTarget.SharedFile(path, link), HokkaidoPlayer.PACKAGE))
        assertEquals(content.copy(dataUri = path, grantReadUri = false), shared)
    }

    @Test fun aPathThatCannotRoundTripKeepsTheContentGrant() {
        val content = player.launchIntent(LaunchRequest(game, LaunchTarget.ContentUri(uri), HokkaidoPlayer.PACKAGE))
        for (path in listOf("relative.nsp", "/games/a%20b.nsp", "/games/a#b.nsp", "/games/a?b.nsp", "/games/A: B.nsp")) {
            val shared = LaunchTarget.SharedFile(path, uri)
            assertEquals(path, content, player.launchIntent(LaunchRequest(game, shared, HokkaidoPlayer.PACKAGE)))
        }
    }

    @Test fun aSharedDumpStillUsesItsContentLinkAndFolderExtra() {
        val found = "content://app.foldcade.debug.library/document/primary%3AROMs%2Fswitch2%2FDump%2Fbase%2Fexefs%2Fmain.npdm"
        val target = LaunchTarget.SharedFile("/storage/emulated/0/ROMs/switch2/Dump/base/exefs/main.npdm", found)
        val content = player.launchIntent(LaunchRequest(game, LaunchTarget.ContentUri(found), HokkaidoPlayer.PACKAGE))
        assertEquals(content, player.launchIntent(LaunchRequest(game, target, HokkaidoPlayer.PACKAGE)))
        // Another build's found-folders authority is no folder start: it may be any app's provider.
        assertThrows(PluginException.NotFound::class.java) {
            player.launchIntent(LaunchRequest(game, LaunchTarget.ContentUri(found.replace("app.foldcade.debug.library", "app.foldcade.library")),
                "dev.lichii.android"))
        }
    }

    @Test fun aGameFolderWithNoPathInSharedStorageIsRefused() {
        for (start in listOf(
            "content://app.foldcade.romm/document/switch2%2FFoldcade%20Test%2Fbase%2Fexefs%2Fmain.npdm",
            "content://com.android.externalstorage.documents/document/primary%3Abase%2Fexefs%2Fmain.npdm",
            "content://com.android.externalstorage.documents/document/primary%3AROMs%2F..%2Fbase%2Fexefs%2Fmain.npdm",
        )) {
            assertThrows(start, PluginException.NotFound::class.java) {
                player.launchIntent(LaunchRequest(game, LaunchTarget.ContentUri(start), "dev.lichii.android"))
            }
        }
    }

    @Test fun onlyADumpsStartFileIsAGameFolder() {
        assertTrue(isDumpStart("content://x/document/a%2Fbase%2Fexefs%2FMAIN.NPDM"))
        assertFalse(isDumpStart(uri))
        assertFalse(isDumpStart("content://x/document/a%2Fmain.npdm.nsp"))
        assertFalse(isDumpStart("content://x/document/msf%3A1234"))
        assertFalse(isDumpStart("content://x/document/a%2Fmain.npdm%2"))
    }

    @Test fun aDumpFolderPathIsReadOnlyFromExternalStorage() {
        val provider = "content://com.android.externalstorage.documents"
        assertEquals("/storage/emulated/0/ROMs/switch2/A",
            dumpFolderPath("$provider/document/primary%3AROMs%2Fswitch2%2FA%2Fbase%2Fexefs%2Fmain.npdm"))
        assertEquals("/storage/emulated/0/Documents/switch2/A",
            dumpFolderPath("$provider/tree/home%3A/document/home%3Aswitch2%2FA%2Fbase%2Fexefs%2Fmain.npdm"))
        assertEquals("/storage/ABCD-0123/A",
            dumpFolderPath("$provider/document/ABCD-0123%3AA%2Fbase%2Fexefs%2Fmain.npdm"))
        // Not the dump's start file, or no folder above base.
        assertNull(dumpFolderPath("$provider/document/primary%3AA%2Fbase%2Fromfs%2Fmain.npdm"))
        assertNull(dumpFolderPath("$provider/document/primary%3AA%2Fexefs%2Fmain.npdm"))
        // Volumes the provider doesn't name that way, and paths that would leave the folder.
        assertNull(dumpFolderPath("$provider/document/emulated%3AA%2Fbase%2Fexefs%2Fmain.npdm"))
        assertNull(dumpFolderPath("$provider/document/ABCD-01234%3AA%2Fbase%2Fexefs%2Fmain.npdm"))
        assertNull(dumpFolderPath("$provider/document/primary%3AA%2F..%2F..%2Fbase%2Fexefs%2Fmain.npdm"))
        assertNull(dumpFolderPath("$provider/document/primary%3AA%2F.%2Fbase%2Fexefs%2Fmain.npdm"))
        assertNull(dumpFolderPath("$provider/document/primary%3AA%00%2Fbase%2Fexefs%2Fmain.npdm"))
        assertNull(dumpFolderPath("$provider/document/primary%3AA%2Fbase%2Fexefs%2Fmain.npdm%G0"))
        // Another provider, or another shape of URI.
        assertNull(dumpFolderPath("content://com.android.externalstorage.documentsx/document/primary%3AA%2Fbase%2Fexefs%2Fmain.npdm"))
        assertNull(dumpFolderPath("content://com.android.providers.downloads.documents/document/primary%3AA%2Fbase%2Fexefs%2Fmain.npdm"))
        // The running Foldcade's own found-folders provider writes the same ids. Each build reads only its own:
        // on a release install another app could register the debug build's authority, and the other way round.
        val found = { shell: String -> "content://$shell.library/tree/primary%3AROMs/document/primary%3AROMs%2Fswitch2%2FA%2Fbase%2Fexefs%2Fmain.npdm" }
        for ((running, other) in listOf("app.foldcade" to "app.foldcade.debug", "app.foldcade.debug" to "app.foldcade")) {
            assertEquals("/storage/emulated/0/ROMs/switch2/A", dumpFolderPath(found(running), "$running.library"))
            assertNull(dumpFolderPath(found(other), "$running.library"))
            assertNull(dumpFolderPath(found("app.foldcade.evil"), "$running.library"))
            // Android's own provider is read in either build.
            assertEquals("/storage/emulated/0/ROMs/switch2/A", dumpFolderPath(
                "$provider/document/primary%3AROMs%2Fswitch2%2FA%2Fbase%2Fexefs%2Fmain.npdm", "$running.library"))
        }
        // Before the shell says which is its own, none is read.
        assertNull(dumpFolderPath(found("app.foldcade")))
        assertNull(dumpFolderPath(found("app.foldcade.debug")))
        assertNull(dumpFolderPath("content://app.foldcade.romm/document/primary%3AA%2Fbase%2Fexefs%2Fmain.npdm"))
        assertNull(dumpFolderPath("content://evil.app.foldcade.library/document/primary%3AA%2Fbase%2Fexefs%2Fmain.npdm"))
        assertNull(dumpFolderPath("content://app.foldcade.library.evil/document/primary%3AA%2Fbase%2Fexefs%2Fmain.npdm"))
        assertNull(dumpFolderPath("$provider/tree/primary%3AA/children"))
        assertNull(dumpFolderPath("file:///storage/emulated/0/A/base/exefs/main.npdm"))
    }

    @Test fun anythingButAContentLinkOrItsOwnPackageIsRefused() {
        assertThrows(PluginException.NotFound::class.java) {
            player.launchIntent(LaunchRequest(game, LaunchTarget.ContentUri(uri), "dev.eden.eden_emulator"))
        }
        assertThrows(PluginException.NotFound::class.java) {
            player.launchIntent(LaunchRequest(game, LaunchTarget.ContentUri("file:///sdcard/ROMs/switch2/Foldcade%20Test.nsp"), "dev.lichii.android"))
        }
        assertThrows(PluginException.NotFound::class.java) {
            player.launchIntent(LaunchRequest(game, LaunchTarget.SharedFile("/sdcard/ROMs/switch2/Foldcade Test.nsp", "file:///bad"), "dev.lichii.android"))
        }
    }

    @Test fun onlyTheTwoBridgeTreesEnableAccountSaves() {
        player.bindSaveFolder("content://other/tree/hokkaido")
        assertFalse(player.supportsSaveSync(game))
        assertEquals(emptyList<Any>(), player.saveDeclarations(game))
        for (tree in listOf(HokkaidoPlayer.RELEASE_TREE, HokkaidoPlayer.DEBUG_TREE)) {
            player.bindSaveFolder(tree)
            assertTrue(player.supportsSaveSync(game))
            assertEquals("savedata", player.saveDeclarations(game).single().slot)
            assertEquals(tree, player.saveDeclarations(game).single().locationUri)
        }
        player.bindSaveFolder("")
        assertFalse(player.hasSaveFolder())
    }

    @Test fun theFirstPlayNoteIsPlainAndPromisesNothing() {
        val note = checkNotNull(player.firstPlayNote)
        // Keys and firmware are set up on Hokkaido's own screens, so the note still opens it.
        assertFalse(player.firstPlayNoteInGame)
        // Nothing to say on the bottom screen under its games.
        assertNull(player.bottomScreenHint)
        assertTrue(note, "experimental" in note)
        assertTrue(note, "keys and firmware" in note)
        assertTrue(note, "your own console" in note)
        assertTrue(note, "If this is Hokkaido’s first start, close Hokkaido once it opens, then start the game again." in note)
        // Steps the dialog numbers, after its lead.
        assertTrue(note.lines()[1].startsWith("1. "))
        assertTrue(note.lines()[2].startsWith("2. "))
        assertTrue(note.lines()[3].startsWith("3. "))
        // Setup first: keys and firmware, then All files access for game folders, then a tip.
        assertTrue(note.lines()[1], "keys and firmware" in note.lines()[1])
        assertEquals("2. Give Hokkaido All files access in Android’s settings. Game folders and games set to Banana Native need it.", note.lines()[2])
        assertTrue(note.lines()[3], "graphics driver" in note.lines()[3])
        for (word in listOf("http", "official", "download", "compatib", "plays ", "works")) {
            assertFalse(word, note.contains(word, ignoreCase = true))
        }
    }
}
