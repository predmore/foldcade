package app.foldcade

import app.foldcade.host.backup.BackupDisposition
import app.foldcade.host.backup.BackupSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GameFolderNoteTest {
    @Test fun theGameFolderNoteIsSeenPerPlayerApartFromTheFirstPlayNote() {
        val prefs = MemoryPrefs()
        val store = SessionStore(prefs)
        // A player who answered the first-play note before it named game folders still sees this one.
        store.setFirstPlayNoteSeen("hokkaido")
        assertFalse(store.gameFolderNoteSeen("hokkaido"))
        store.setGameFolderNoteSeen("hokkaido")
        assertTrue(store.gameFolderNoteSeen("hokkaido"))
        assertFalse(store.gameFolderNoteSeen("eden"))
        assertTrue(SessionStore(prefs).gameFolderNoteSeen("hokkaido"))
    }

    @Test fun itStaysOnThisDevice() {
        // It's about the player's access on this device, which a restore doesn't bring.
        assertEquals(BackupDisposition.DeviceOnly, BackupSettings.classify("game_folder_note_seen:hokkaido")?.disposition)
    }
}
