package app.foldcade.plugins.hokkaido

import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.LaunchFlag
import app.foldcade.api.plugin.LaunchRequest
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.api.plugin.PlayerIntent
import app.foldcade.api.plugin.PluginEntry
import app.foldcade.api.plugin.PluginException
import app.foldcade.api.plugin.SaveFolderHolder
import app.foldcade.api.plugin.StartDisplay
import java.util.ServiceLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HokkaidoPlayerTest {
    private val player = HokkaidoPlayer()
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

    @Test fun anythingButAContentLinkOrItsOwnPackageIsRefused() {
        assertThrows(PluginException.NotFound::class.java) {
            player.launchIntent(LaunchRequest(game, LaunchTarget.ContentUri(uri), "dev.eden.eden_emulator"))
        }
        assertThrows(PluginException.NotFound::class.java) {
            player.launchIntent(LaunchRequest(game, LaunchTarget.ContentUri("file:///sdcard/ROMs/switch2/Foldcade%20Test.nsp"), "dev.lichii.android"))
        }
        assertThrows(PluginException.NotFound::class.java) {
            player.launchIntent(LaunchRequest(game, LaunchTarget.SharedFile("/sdcard/ROMs/switch2/Foldcade Test.nsp", uri), "dev.lichii.android"))
        }
    }

    @Test fun savesAreNotSyncedAndNoSlotIsGuessed() {
        assertFalse((player as Any) is SaveFolderHolder)
        assertFalse(player.supportsSaveSync(game))
        assertEquals(emptyList<Any>(), player.saveDeclarations(game))
        assertEquals(null, player.setupSteps(null))
    }

    @Test fun theFirstPlayNoteIsPlainAndPromisesNothing() {
        val note = checkNotNull(player.firstPlayNote)
        assertTrue(note, "experimental" in note)
        assertTrue(note, "keys and firmware" in note)
        assertTrue(note, "your own console" in note)
        assertTrue(note, "doesn’t provide" in note)
        // Steps the dialog numbers, after its lead.
        assertTrue(note.lines()[1].startsWith("1. "))
        assertTrue(note.lines()[2].startsWith("2. "))
        for (word in listOf("http", "official", "download", "compatib", "plays ", "works")) {
            assertFalse(word, note.contains(word, ignoreCase = true))
        }
    }
}
