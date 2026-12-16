package app.foldcade.plugins.swap2native

import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.GameIdentityPlayer
import app.foldcade.api.plugin.LaunchFlag
import app.foldcade.api.plugin.LaunchRequest
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.api.plugin.PlayerExtra
import app.foldcade.api.plugin.PlayerIntent
import app.foldcade.api.plugin.PluginEntry
import app.foldcade.api.plugin.PluginException
import app.foldcade.api.plugin.RomFileHashes
import app.foldcade.api.plugin.RomFileIdentity
import app.foldcade.api.plugin.SaveFolderHolder
import app.foldcade.api.plugin.StartDisplay
import java.util.ServiceLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class Swap2NativePlayerTest {
    private val player = Swap2NativePlayer()
    private val game = Game("local-folder", "1", "nintendo-switch-2", Availability.LocalOnly, "Foldcade Test Switch 2")
    private val nupUri = "content://com.android.externalstorage.documents/tree/primary%3AROMs/document/primary%3AROMs%2Fswitch2%2FFoldcade%20Test.nup"

    private fun start(path: String, uri: String = nupUri) =
        player.launchIntent(LaunchRequest(game, LaunchTarget.SharedFile(path, uri), "com.swap2native"))

    private fun claims(vararg names: String, platform: String = "nintendo-switch-2") =
        player.playsGame(game.copy(platformId = platform), emptyList(), names.map { RomFileIdentity(it) })

    @Test fun theServiceLoadsOnePlayerThatClaimsGamesAndHasNoSystem() {
        val entry = ServiceLoader.load(PluginEntry::class.java).filterIsInstance<Swap2NativeEntry>().single()
        assertEquals(listOf("swap2-native"), entry.players.map { it.id })
        assertTrue(player is GameIdentityPlayer)
        assertEquals("Swap2-Native", player.displayName)
        // No system: it's never Switch 2's player, only one a game is opened with under Open with.
        assertEquals("", player.platformId)
        assertEquals(listOf("com.swap2native"), player.packageNames)
        assertTrue(player.needsLocalFile)
        assertTrue(player.opensByPath)
        assertFalse(player.requiresImportedGame)
        assertFalse(player.occupiesBothDisplays)
        assertEquals(StartDisplay.PickerChoice, player.startDisplay)
    }

    @Test fun itClaimsOnlySwitch2NupFilesAndGameFolders() {
        assertTrue(claims("Foldcade Test.nup"))
        assertTrue(claims("Foldcade Test.NUP"))
        // How the local folder lists a game folder: by its start file.
        assertTrue(claims("main.npdm"))
        assertTrue(claims("MAIN.NPDM"))
        for (name in listOf("Foldcade Test.nsp", "Foldcade Test.xci", "Foldcade Test.nsz", "Foldcade Test.xcz", "Foldcade Test.zip",
                "Foldcade Test.nup.zip", ".nup", "main.npdm.nsp", "")) {
            assertFalse(name, claims(name))
        }
        // Never a Switch game, or any other system's.
        assertFalse(claims("Foldcade Test.nup", platform = "nintendo-switch"))
        assertFalse(claims("main.npdm", platform = "nintendo-switch"))
        // Nothing known about the file, or several files as a server lists a game folder.
        assertFalse(claims())
        assertFalse(claims("main.npdm", "main", "Foldcade Test.nup"))
        // A hash alone never claims a game.
        assertFalse(player.playsGame(game, listOf(RomFileHashes("Foldcade Test.nup", "a".repeat(40), null, null))))
    }

    @Test fun aNupStartsTheLaunchAliasWithItsPathInTheGameExtra() {
        val intent = start("/storage/emulated/0/ROMs/switch2/Foldcade Test.nup")
        assertEquals(PlayerIntent(
            packageName = "com.swap2native",
            componentClass = "com.swap2native.Launch",
            action = "android.intent.action.MAIN",
            extras = listOf(PlayerExtra.Text("game", "/storage/emulated/0/ROMs/switch2/Foldcade Test.nup")),
            flags = setOf(LaunchFlag.NewTask, LaunchFlag.SameStartResumes),
        ), intent)
        // By path: no content link, no grant, and never a title id, which Swap2-Native would read first.
        assertNull(intent.dataUri)
        assertFalse(intent.grantReadUri)
        assertTrue(intent.extras.none { it.key == "title_id" })
        // The same start again brings the running game back; a new game isn't forced over it.
        assertFalse(LaunchFlag.ClearTask in intent.flags)
        assertFalse(LaunchFlag.ClearTop in intent.flags)
    }

    @Test fun aGameFolderStartsByTheFolderThatHoldsBase() {
        val intent = start("/storage/emulated/0/ROMs/switch2/Foldcade Test Dump/base/exefs/main.npdm")
        assertEquals(listOf(PlayerExtra.Text("game", "/storage/emulated/0/ROMs/switch2/Foldcade Test Dump")), intent.extras)
        assertEquals("com.swap2native.Launch", intent.componentClass)
        assertEquals(listOf(PlayerExtra.Text("game", "/storage/1A2B-3C4D/switch2/Foldcade Test")),
            start("/storage/1A2B-3C4D/switch2/Foldcade Test/Base/ExeFS/MAIN.NPDM").extras)
    }

    @Test fun anythingElseIsRefused() {
        for (path in listOf(
            "/storage/emulated/0/ROMs/switch2/Foldcade Test.nsp",
            "/storage/emulated/0/ROMs/switch2/Foldcade Test.xci",
            "/storage/emulated/0/ROMs/switch2/Foldcade Test.zip",
            // A main.npdm that isn't a dump's start file, or one with no game folder above base.
            "/storage/emulated/0/ROMs/switch2/Foldcade Test/exefs/main.npdm",
            "/storage/emulated/0/ROMs/switch2/Foldcade Test/base/romfs/main.npdm",
            "/base/exefs/main.npdm",
            "/storage/emulated/0/ROMs/../switch2/Foldcade Test.nup",
        )) {
            assertThrows(path, PluginException.NotFound::class.java) { start(path) }
        }
        // Not by path: a content link alone, as from a provider with no shared path, or a relative path.
        assertThrows(PluginException.NotFound::class.java) {
            player.launchIntent(LaunchRequest(game, LaunchTarget.ContentUri(nupUri), "com.swap2native"))
        }
        assertThrows(PluginException.NotFound::class.java) { start("ROMs/switch2/Foldcade Test.nup") }
        assertThrows(PluginException.NotFound::class.java) {
            player.launchIntent(LaunchRequest(game, LaunchTarget.SharedFile("/storage/emulated/0/a.nup", nupUri), "dev.lichii.android"))
        }
    }

    @Test fun aGamePathIsTheNupOrTheDumpsFolder() {
        assertEquals("/a/b.nup", gamePath("/a/b.nup"))
        assertEquals("/a/b.nup", gamePath("//a//b.nup"))
        assertEquals("/a/Game", gamePath("/a/Game/base/exefs/main.npdm"))
        assertNull(gamePath("/a/.nup"))
        assertNull(gamePath("/a/Game/base/exefs/main.npdm.nup.x"))
        assertNull(gamePath("/a/Game/base/exefs/other.npdm"))
        assertNull(gamePath("/a/./Game/base/exefs/main.npdm"))
        assertNull(gamePath("/a/Ga\u0000me.nup"))
        assertNull(gamePath("/"))
    }

    @Test fun onlyTheBridgeEnablesSaves() {
        assertFalse((player as Any) is SaveFolderHolder)
        assertFalse(player.supportsSaveSync(game))
        assertEquals(emptyList<Any>(), player.saveDeclarations(game))
        assertEquals(null, player.setupSteps(null))
        assertTrue(player.bindBridge("content://bridge"))
        assertTrue(player.supportsSaveSync(game))
        assertEquals("savedata", player.saveDeclarations(game).single().slot)
        assertTrue(player.bindBridge(null))
        assertTrue(player.saveDeclarations(game).isEmpty())
    }

    @Test fun theFirstPlayNoteSaysWhatSwap2NativeNeedsAndPromisesNothing() {
        val note = player.firstPlayNote
        assertTrue(note, "experimental" in note)
        assertTrue(note, "only some Switch 2 games" in note)
        assertTrue(note, "All files access" in note)
        // Swap2-Native asks for it on its own Home: the note's Open goes there, not to Android's settings.
        assertTrue(note, "Open Swap2-Native and tap Allow" in note)
        assertTrue(note, "Tap Play there once" in note)
        assertTrue(note.lines()[1].startsWith("1. "))
        assertTrue(note.lines()[2].startsWith("2. "))
        assertEquals(3, note.lines().size)
        assertFalse("'" in note)
        // No keys or firmware: Swap2-Native asks for neither.
        for (word in listOf("http", "key", "firmware", "bios", "official", "download", "compatib", "works")) {
            assertFalse(word, note.contains(word, ignoreCase = true))
        }
    }
}
