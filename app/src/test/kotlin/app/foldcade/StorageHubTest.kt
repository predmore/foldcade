package app.foldcade

import app.foldcade.api.plugin.MemoryCredentialStore
import app.foldcade.host.PluginHost
import app.foldcade.language.Effect
import app.foldcade.language.HostScreen
import app.foldcade.language.Meaning
import app.foldcade.language.SaveStatus
import app.foldcade.language.StorageArt
import app.foldcade.language.StorageCopy
import app.foldcade.language.StorageCost
import app.foldcade.language.StorageItem
import app.foldcade.language.StorageKind
import app.foldcade.language.StorageStatus
import app.foldcade.language.StorageTab
import app.foldcade.language.StorageVolume
import app.foldcade.plugins.romm.RommStorageSlot
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageHubTest {
    @Test fun onlyACompletedHoldAuthorizesTheRowsFromThatTab() {
        var time = 0L
        val shell = ShellController(SessionStore(MemoryPrefs()), PluginHost(Dispatchers.Unconfined, MemoryCredentialStore()), nowMillis = { time })
        shell.openStoragePage(StorageTab.Games)
        shell.updateStorage { it.measure(StorageTab.Games, listOf(item("happy"))) }
        assertNull(shell.onMeaning(Meaning.ActivateBottom, HostScreen.Bottom))
        assertNotNull(shell.model.deleteHold)
        time = 300
        assertNull(shell.tickRecovery())
        assertTrue(shell.model.deleteProgress in 0.01f..0.99f)
        assertNull(shell.releaseMeaning(Meaning.ActivateBottom))
        assertEquals(1, shell.model.deleteShake)
        assertNull(shell.model.deleteHold)
        shell.onMeaning(Meaning.ActivateBottom, HostScreen.Bottom)
        time += 800L
        assertEquals(Effect.DeleteStorage(setOf("happy")), shell.tickRecovery())
        assertTrue(shell.model.storage!!.deleting)
        assertNull(shell.tickRecovery())
    }

    @Test fun refusalAndPartialProgressDoNotStopOtherRows() = runBlocking {
        val targets = listOf(
            StorageTarget(item("one")) { StorageRemoval.Removed(120) },
            StorageTarget(item("two")) { StorageRemoval.Refused(StorageCopy.playing, 20) },
            StorageTarget(item("three").copy(status = StorageStatus.ReadOnly)) { error("must never run") },
            StorageTarget(item("four")) { throw IOException() },
        ).associateBy { it.item.id }
        val result = deleteStorageRows(targets.keys, targets)
        assertEquals(setOf("one"), result.removed)
        assertEquals(setOf("two", "three", "four"), result.failures.keys)
        assertEquals(140L, result.bytes)
        assertEquals("Freed 140 B · Couldn’t delete 3: two is playing", result.message)
    }

    @Test fun anUnprotectedSaveCannotBeDeletedWithAValidWorkingHash() {
        val slots = listOf(RommStorageSlot("sav", "identical", 8, "player", true))
        val working = mapOf("sav" to "identical")
        val protected = SaveStatus.Protected(1, 2)
        for (status in listOf(SaveStatus.NothingYet, SaveStatus.Waiting(1), SaveStatus.NotSyncing())) {
            assertEquals(StorageStatus.NotOnRommYet, storageSaveRefusal(status, null, false, slots, working))
        }
        assertNull(storageSaveRefusal(protected, null, false, slots, working))
        assertEquals(StorageStatus.Playing, storageSaveRefusal(protected, StorageStatus.Playing, false, slots, working))
        assertEquals(StorageStatus.NotOnRommYet, storageSaveRefusal(protected, null, true, slots, working))
        assertEquals(StorageStatus.NotOnRommYet, storageSaveRefusal(protected, null, false, slots, mapOf("sav" to "changed")))
        assertEquals(StorageStatus.NotOnRommYet, storageSaveRefusal(protected, null, false,
            slots + RommStorageSlot("other", "missing", 8, "player", true), working))
    }

    @Test fun noSpaceSurvivesTheDownloadExceptionWrapper() {
        assertTrue(noSpace(IllegalStateException("download failed", IOException("write failed: No space left on device"))))
    }

    private fun item(id: String) = StorageItem(id, StorageKind.RommGame, id, 120, StorageVolume.Internal,
        StorageArt.Game(id), status = StorageStatus.OnRomm, cost = StorageCost.RommGame)
}
