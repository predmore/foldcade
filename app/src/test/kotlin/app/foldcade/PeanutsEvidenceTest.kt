package app.foldcade

import app.foldcade.plugins.recomp.PeanutsRecompPlayer
import app.foldcade.plugins.recomp.RecompEntry
import org.junit.Assert.*
import org.junit.Test

class PeanutsEvidenceTest {
    private val id = "0100755017EE0000"

    @Test fun directLaunchOnlyWarnsWhenARommGameWillSkipSync() {
        val player = RecompEntry().players.filterIsInstance<PeanutsRecompPlayer>().single()
        assertNull(player.saveNotice(false, false, null))
        assertTrue(player.saveSyncScope.pendingDetail in requireNotNull(player.saveNotice(true, false, null)))
        player.bindSaveFolder(treeUri(SharedPaths.EXTERNAL_STORAGE_AUTHORITY, "primary:Peanuts Saves"))
        assertNull(player.saveNotice(false, false, PeanutsRecompPlayer.WAITING))
        assertNull(player.saveNotice(true, true, null))
        assertTrue(PeanutsRecompPlayer.WAITING in requireNotNull(player.saveNotice(true, false, PeanutsRecompPlayer.WAITING)))
        assertEquals("Save sync was skipped for this launch.", player.saveNotice(true, false, null))
    }

    @Test fun onlyGameShortcutsCountAndReinstallClearsOldBuilds() {
        assertEquals(id, peanutsShortcutTitle("game-$id"))
        for (bad in listOf(id, "game-$id-extra", "game-", "game-0100FFFFFFFF0000", "other-$id"))
            assertNull(peanutsShortcutTitle(bad))
        val prefs = MemoryPrefs()
        assertEquals(setOf(id), SessionStore(prefs).rememberPeanutsBuilds(10, setOf(id)))
        val store = SessionStore(prefs)
        assertEquals(setOf(id), store.rememberPeanutsBuilds(10, emptySet()))
        assertEquals(setOf(id, "0100152000022000"), store.rememberPeanutsBuilds(10, setOf("0100152000022000")))
        assertTrue(store.rememberPeanutsBuilds(12, emptySet()).isEmpty())
    }

    @Test fun onlyNewerWorkingDirectoriesCountButOldJournalsStillBlock() {
        val work = SaveChild("$id.work", "uri", true, 0, modifiedMillis = 20)
        assertNull(work.peanutsEntry(25))
        assertNull(work.peanutsEntry(20))
        assertNotNull(work.peanutsEntry(10))
        assertNotNull(work.copy(name = "$id.pend1", isFolder = false).peanutsEntry(25))
    }
}
