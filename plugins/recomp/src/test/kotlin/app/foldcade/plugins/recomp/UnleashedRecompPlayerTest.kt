// SPDX-License-Identifier: MIT

package app.foldcade.plugins.recomp

import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.GameFileReader
import app.foldcade.api.plugin.SaveDeclaration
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
    private val userPath = ".config/UnleashedRecomp"
    private val savePath = "$userPath/save"
    private val reader = object : GameFileReader {
        override fun read(offset: Long, length: Int): ByteArray? = null
    }
    private val installed = mapOf(
        "" to listOf(SaveFolderEntry(".config", true, 0)),
        userPath to listOf(SaveFolderEntry("save", true, 0)),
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
        val folder = Folder(installed)
        assertEquals(listOf(SaveFolderPart("", savePath)), player.findSaveFolderParts("unleashed", reader, folder))
        assertNull(player.findSaveFolderParts("another-slot", reader, folder))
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

    @Test
    fun disabledModLoaderIgnoresRedirectionAndTakesPrecedenceOverTheGameRoot() {
        val files = mapOf(
            "$userPath/cpkredir.ini" to "[CPKREDIR]\nEnabled=false\nEnableSaveFileRedirection=true",
            "cpkredir.ini" to "[CPKREDIR]\nEnableSaveFileRedirection=true",
        )
        assertSyncs(Folder(installed, files))
    }

    @Test
    fun globalRedirectionInTheGameRootPausesSyncWithoutBlockingPlay() {
        assertNeedsSetup(Folder(installed, mapOf("cpkredir.ini" to "[CPKREDIR]\nEnableSaveFileRedirection=true")),
            "EnableSaveFileRedirection=false")
    }

    @Test
    fun activeUmmAndHmmModsCanRedirectSaves() {
        for (mod in listOf("[Details]\nSave=alternate.dat", "[Filesystem]\nSave=alternate.dat", "[Main]\nSaveFile=alt")) {
            assertNeedsSetup(Folder(installed, modFiles(mod)), "disable that mod")
        }
    }

    @Test
    fun cosmeticModsFromTheAndroidManagerKeepSyncing() {
        val root = "/storage/emulated/0/Android/media/com.sega.sonicunr/UnleashedRecomp"
        assertSyncs(Folder(installed, modFiles("[Details]\nMerge=true", root), root))
        assertSyncs(Folder(installed, modFiles("[Main]\nIncludeDirCount=1"), root))
    }

    @Test
    fun activeModPathsOutsideTheGrantPauseSync() {
        val files = modFiles("[Details]\nMerge=true") +
            ("$userPath/android_mods_db.ini" to "[Main]\nActiveModCount=1\nActiveMod0=mod0\n[Mods]\nmod0=../../../mods/mod.ini")
        assertNeedsSetup(Folder(installed, files), "mods outside the game files folder")
        val root = "/storage/emulated/0/Android/media/com.sega.sonicunr/UnleashedRecomp"
        assertNeedsSetup(Folder(installed, modFiles("[Details]\nMerge=true", "$root-old"), root), "mods outside the game files folder")
    }

    private fun modFiles(mod: String, root: String? = null): Map<String, String> {
        val db = root?.let { "$it/$userPath/android_mods_db.ini" } ?: "android_mods_db.ini"
        val modPath = root?.let { "$it/mods/Fancy textures/mod.ini" } ?: "../../mods/Fancy textures/mod.ini"
        return mapOf(
            "$userPath/cpkredir.ini" to "; Android Mod Manager\n[CPKREDIR]\nModsDbIni=\"$db\"",
            "$userPath/android_mods_db.ini" to """
                [Main]
                ActiveMod0=mod0
                ActiveModCount=1

                [Mods]
                mod0="$modPath"
                mod1="../../mods/inactive/mod.ini"
            """.trimIndent(),
            "mods/Fancy textures/mod.ini" to mod,
            "mods/inactive/mod.ini" to "[Details]\nSave=alt.dat",
        )
    }

    private fun assertSyncs(folder: Folder) {
        player.bindSaveFolder(tree)
        assertEquals(SaveSyncState.Syncing, player.saveSyncState(folder))
        assertEquals(listOf(SaveFolderPart("", savePath)), player.findSaveFolderParts("unleashed", reader, folder))
    }

    private fun assertNeedsSetup(folder: Folder, expected: String) {
        player.bindSaveFolder(tree)
        val state = player.saveSyncState(folder) as SaveSyncState.NeedsSetup
        assertTrue(state.steps.contains(expected))
        assertNull(player.findSaveFolderParts("unleashed", reader, folder))
        assertNull(player.setupSteps(folder))
    }

    private class Folder(
        private val listings: Map<String, List<SaveFolderEntry>>,
        private val files: Map<String, String> = emptyMap(),
        private val root: String? = null,
    ) : UnleashedRecompPlayer.GameFiles {
        override fun list(path: String): List<SaveFolderEntry>? {
            val extra = files.filterKeys { it.substringBeforeLast('/', "") == path }.map { (name, text) ->
                SaveFolderEntry(name.substringAfterLast('/'), false, text.encodeToByteArray().size.toLong())
            }
            return listings[path]?.plus(extra) ?: extra.takeIf { it.isNotEmpty() }
        }
        override fun absolutePath(path: String): String? = root?.let { "$it/$path" }
        override fun read(path: String, limit: Int): ByteArray? = files[path]?.encodeToByteArray()?.takeIf { it.size <= limit }
        override fun read(path: String, offset: Long, length: Int): ByteArray? = null
        override fun write(path: String, bytes: ByteArray) = error("Read-only")
        override fun createFolder(path: String) = error("Read-only")
        override fun moveToBackup(path: String) = error("Read-only")
    }
}
