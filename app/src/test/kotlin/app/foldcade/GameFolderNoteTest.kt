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
        // Answering the first-play note, or an earlier release's game-folder note, doesn't decline this one.
        store.setFirstPlayNoteSeen("hokkaido")
        prefs.edit().putBoolean("game_folder_note_seen:hokkaido", true).apply()
        assertFalse(store.allFilesNoteDeclined("hokkaido"))
        store.setAllFilesNoteDeclined("hokkaido")
        assertTrue(store.allFilesNoteDeclined("hokkaido"))
        assertFalse(store.allFilesNoteDeclined("eden"))
        assertTrue(SessionStore(prefs).allFilesNoteDeclined("hokkaido"))
    }

    @Test fun itStaysOnThisDevice() {
        // It's about the player's access on this device, which a restore doesn't bring.
        assertEquals(BackupDisposition.DeviceOnly, BackupSettings.classify("all_files_note_declined:hokkaido")?.disposition)
        // The old key earlier releases wrote stays device-only, and is no longer read.
        assertEquals(BackupDisposition.DeviceOnly, BackupSettings.classify("game_folder_note_seen:hokkaido")?.disposition)
    }
}
