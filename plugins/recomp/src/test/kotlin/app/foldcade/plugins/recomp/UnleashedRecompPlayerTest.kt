// SPDX-License-Identifier: MIT

package app.foldcade.plugins.recomp

import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.SaveDeclaration
import app.foldcade.api.plugin.SaveFolderAccess
import app.foldcade.api.plugin.SaveFolderEntry
import app.foldcade.api.plugin.SaveFolderPart
import app.foldcade.api.plugin.SaveSyncState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UnleashedRecompPlayerTest {
    private val player = RecompEntry().players.filterIsInstance<UnleashedRecompPlayer>().single()
    private val game = Game("romm", "62", "xbox360", Availability.Cached, "Sonic Unleashed (USA)")
    private val tree = "content://com.sega.sonicunr.documents/tree/game%3A"
    private val savePath = ".config/UnleashedRecomp/save"
    private val installed = mapOf(
        "" to listOf(SaveFolderEntry(".config", true, 0)),
        "game" to listOf(SaveFolderEntry("default.xex", false, 1)),
        "update" to listOf(SaveFolderEntry("default.xexp", false, 1)),
        savePath to emptyList(),
    )

    @Test
    fun onlyTheProvidersActiveGameRootCanBind() {
        assertEquals("content://com.sega.sonicunr.documents/root/game", player.suggestedSaveFolder)
        assertTrue(player.supportsSaveSync(game))
        assertFalse(player.hasSaveFolder())
        for (uri in listOf(tree, "$tree/document/game%3A")) {
            player.bindSaveFolder(uri)
            assertTrue(player.hasSaveFolder())
            assertEquals(listOf(SaveDeclaration("unleashed", uri)), player.saveDeclarations(game))
        }
        assertTrue(player.saveDeclarations(game.copy(label = "Skate 3")).isEmpty())
        for (uri in listOf("", "$tree/document/game%3Ac2F2ZQ", tree.replace("game", "save"),
            tree.replace("game", "transfer"), tree.replace("sonicunr", "another"))) {
            player.bindSaveFolder(uri)
            assertFalse(player.hasSaveFolder())
            assertTrue(player.saveDeclarations(game).isEmpty())
        }
    }

    @Test
    fun allStandardSaveFilesShareOneFlatZipSlot() {
        assertEquals(listOf(SaveFolderPart("", savePath)), player.saveFolders("unleashed", "Game.iso", byteArrayOf()))
        assertNull(player.saveFolders("another-slot", "Game.iso", byteArrayOf()))
    }

    @Test
    fun firstInstallRequiresTheBaseGameAndItsTitleUpdate() {
        assertNull(player.setupSteps(null))
        for (folders in listOf(
            installed - "game" - "update",
            installed - "game",
            installed - "update",
            installed + ("update" to listOf(SaveFolderEntry("default.xexp", false, 0))),
            installed + ("game" to listOf(SaveFolderEntry("default.xex", true, 1))),
        )) {
            assertEquals(UnleashedRecompPlayer.INSTALL_STEPS, player.setupSteps(Folder(folders)))
        }
        assertTrue(player.setupSteps(Folder(emptyMap())).orEmpty().contains("couldn’t read"))
        assertNull(player.setupSteps(Folder(installed)))
    }

    @Test
    fun settingsNeedABoundRootWithAnInstallAndReadableSaves() {
        assertNull(player.saveSyncState(Folder(installed)))
        player.bindSaveFolder(tree)
        assertNull(player.saveSyncState(Folder(installed - "update")))
        assertNull(player.saveSyncState(Folder(installed - savePath)))
        assertEquals(SaveSyncState.Syncing, player.saveSyncState(Folder(installed)))
        player.bindSaveFolder("")
        assertNull(player.saveSyncState(Folder(installed)))
    }

    private class Folder(private val listings: Map<String, List<SaveFolderEntry>>) : SaveFolderAccess {
        override fun list(path: String) = listings[path]
        override fun read(path: String, limit: Int): ByteArray? = null
        override fun read(path: String, offset: Long, length: Int): ByteArray? = null
        override fun write(path: String, bytes: ByteArray) = error("Read-only")
        override fun createFolder(path: String) = error("Read-only")
        override fun moveToBackup(path: String) = error("Read-only")
    }
}
