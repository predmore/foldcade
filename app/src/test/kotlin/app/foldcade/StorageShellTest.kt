package app.foldcade

import app.foldcade.api.plugin.MemoryCredentialStore
import app.foldcade.host.PluginHost
import app.foldcade.language.HostScreen
import app.foldcade.language.Meaning
import app.foldcade.language.StorageArt
import app.foldcade.language.StorageCost
import app.foldcade.language.StorageItem
import app.foldcade.language.StorageKind
import app.foldcade.language.StorageStatus
import app.foldcade.language.StorageTab
import app.foldcade.language.StorageVolume
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** How Storage's page takes touch, keys and holds through the shell, apart from the measuring hub. */
class StorageShellTest {
    private fun shell(time: () -> Long = { 0L }, store: SessionStore = SessionStore(MemoryPrefs())) =
        ShellController(store, PluginHost(Dispatchers.Unconfined, MemoryCredentialStore()), nowMillis = time)

    private fun game(id: String) = StorageItem(id, StorageKind.RommGame, id, 1_000, StorageVolume.Internal, StorageArt.Game(id),
        status = StorageStatus.OnRomm, cost = StorageCost.RommGame)

    @Test fun aTouchScrollMovesFocusWithoutCheckingAnything() {
        val shell = shell()
        shell.openStoragePage(StorageTab.Games)
        shell.updateStorage { it.measure(StorageTab.Games, listOf(game("a"), game("b"), game("c"))) }
        shell.focusStorageRow("c")
        assertEquals("c", shell.model.storage!!.focus)
        assertTrue(shell.model.storage!!.checked.isEmpty())
        // Not while a hold is filling: what it would delete must not change under it.
        shell.onMeaning(Meaning.ActivateBottom, HostScreen.Bottom)
        assertNotNull(shell.model.deleteHold)
        shell.focusStorageRow("a")
        assertEquals("c", shell.model.storage!!.focus)
    }

    @Test fun aPageStillWaitingUnseenTakesNoKeysOrTaps() {
        val shell = shell()
        shell.openStoragePage(StorageTab.Games)
        shell.updateStorage { it.measure(StorageTab.Games, listOf(game("a"), game("b"))) }
        shell.storageVeiled = 1
        shell.onMeaning(Meaning.Activate, HostScreen.Bottom)
        assertNull(shell.touchStorageItem("b", HostScreen.Bottom))
        shell.touchStorageDelete(true, HostScreen.Bottom)
        assertTrue(shell.model.storage!!.checked.isEmpty())
        assertNull(shell.model.deleteHold)
        // Once it shows, the same press checks the row.
        shell.storageVeiled = 0
        shell.onMeaning(Meaning.Activate, HostScreen.Bottom)
        assertEquals(setOf(shell.model.storage!!.focus), shell.model.storage!!.checked)
    }

    @Test fun holdingXOnTheFirstRowKeepsItThroughALargerArrival() {
        val shell = shell()
        shell.openStoragePage(StorageTab.Games)
        shell.updateStorage { it.measure(StorageTab.Games, listOf(game("a"), game("b"))) }
        assertEquals("a", shell.model.storage!!.focus)
        shell.onMeaning(Meaning.ActivateBottom, HostScreen.Bottom)
        assertNotNull(shell.model.deleteHold)
        // A bigger game sorts in above while X is held: the row the player held stays focused, so the hold goes on.
        val big = game("z").copy(sizeBytes = 9_000)
        shell.updateStorage { it.measure(StorageTab.Games, listOf(big, game("a"), game("b"))) }
        assertEquals("a", shell.model.storage!!.focus)
        assertNotNull(shell.model.deleteHold)
    }

    @Test fun aHoldStopsWhenItsPageMovesToTheOtherScreen() {
        val store = SessionStore(MemoryPrefs())
        val shell = shell(store = store)
        shell.openStoragePage(StorageTab.Games)
        shell.updateStorage { it.measure(StorageTab.Games, listOf(game("a"))) }
        val before = shell.model.storage!!.screen
        shell.onMeaning(Meaning.ActivateBottom, HostScreen.Bottom)
        assertNotNull(shell.model.deleteHold)
        // A game takes the page's screen: the page moves to the other one, and the hold must not carry on there.
        store.place(before.panel(), ExternalApp("lib:romm:1"))
        shell.updateStorage { it }
        assertNotEquals(before, shell.model.storage!!.screen)
        assertNull(shell.model.deleteHold)
    }
}
