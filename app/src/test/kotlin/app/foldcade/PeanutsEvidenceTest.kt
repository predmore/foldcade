package app.foldcade

import org.junit.Assert.*
import org.junit.Test

class PeanutsEvidenceTest {
    private val id = "0100755017EE0000"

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

    @Test fun onlyPreexistingLinksNeedToExcludeUnattributedLocksFromBeforeTheUpgrade() {
        val prefs = MemoryPrefs()
        val store = SessionStore(prefs)
        assertEquals(0L, store.peanutsLocksSince)
        val uri = treeUri(SharedPaths.EXTERNAL_STORAGE_AUTHORITY, "primary:Peanuts Saves")
        store.setPlayerSaveFolder(PEANUTS_PLAYER, uri)
        assertEquals(0L, SessionStore(prefs).peanutsLocksSince)
        val old = MemoryPrefs()
        SessionStore(old).setPlayerSaveFolder(PEANUTS_PLAYER, uri)
        val since = SessionStore(old).peanutsLocksSince
        assertTrue(since > 0)
        assertEquals(since, SessionStore(old).peanutsLocksSince)
        val shared = folderDocumentUri(SharedStorageProvider.tree("app.foldcade"), "primary:Peanuts Saves")
        assertEquals(peanutsLockKey(uri, "$id.lock"), peanutsLockKey(shared, "$id.lock"))
    }

    @Test fun oldInstallsAndFoldcadesOwnLocksCannotQualifyTheFolderOrTheTitle() {
        val lock = SaveChild("$id.lock", "uri", false, 0, modifiedMillis = 20)
        val work = lock.copy(name = "$id.work", isFolder = true)
        assertNull(lock.peanutsEntry(10, 0, ownLock = true))
        assertNull(lock.peanutsEntry(10, 25, ownLock = false))
        assertNotNull(lock.peanutsEntry(10, 15, ownLock = false))
        assertNull(lock.peanutsEntry(25, 0, ownLock = false))
        assertNull(work.peanutsEntry(25, 0, ownLock = false))
        assertNotNull(work.peanutsEntry(10, 25, ownLock = false))
        assertNotNull(lock.copy(name = "$id.pend1").peanutsEntry(25, 0, ownLock = false))
    }
}
