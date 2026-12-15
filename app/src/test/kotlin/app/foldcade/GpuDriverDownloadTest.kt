package app.foldcade

import app.foldcade.language.FixPhase
import app.foldcade.language.FixState
import app.foldcade.language.FixStatus
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GpuDriverDownloadTest {
    @get:Rule val temp = TemporaryFolder()

    private val bytes = "driver".toByteArray()
    private val driver = PinnedDriver("test.driver", "dev.test", "https://github.com/x/y/releases/download/t/d.zip",
        bytes.size.toLong(), MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })

    @Test fun aDeletedDriverIsRestoredOnlyWhenFoldcadeSetItAndNeverPlacedAgain() {
        fun step(state: FixState, phase: FixPhase, canRestore: Boolean = phase == FixPhase.Applied) =
            DriverStep.of(FixStatus(state, phase, canRestore))
        assertEquals(DriverStep.Place, step(FixState.Wrong, FixPhase.None))
        assertEquals(DriverStep.Place, step(FixState.Wrong, FixPhase.Failed))
        assertEquals(DriverStep.Launch, step(FixState.Right, FixPhase.None))
        assertEquals(DriverStep.Restore, step(FixState.Removed, FixPhase.Applied))
        // Not Foldcade's to undo, or already undone: nothing, and no new download.
        assertEquals(DriverStep.None, step(FixState.Removed, FixPhase.Applied, canRestore = false))
        assertEquals(DriverStep.None, step(FixState.Removed, FixPhase.Kept))
        assertEquals(DriverStep.None, step(FixState.Removed, FixPhase.None))
        for (phase in listOf(FixPhase.Applied, FixPhase.Restored, FixPhase.Kept))
            assertEquals(DriverStep.None, step(FixState.Wrong, phase))
        // The player's driver, seen now or remembered by the plugin, is never touched.
        for (state in listOf(FixState.Shadowed, FixState.Unknown, FixState.Missing))
            assertEquals(DriverStep.None, step(state, FixPhase.None))
    }

    @Test fun theCatalogPinsOneExactGitHubAssetForHokkaido() {
        val pin = GpuDriverCatalog.hokkaidoTurnip
        assertEquals(pin, GpuDriverCatalog.forPackage("dev.lichii.android"))
        assertNull(GpuDriverCatalog.forPackage("dev.eden.eden_emulator"))
        assertTrue(Regex("[0-9a-f]{64}").matches(pin.sha256))
        assertTrue(pin.url.startsWith("https://github.com/The412Banner/Banners-Turnip/releases/download/v27.0.0-20261212/"))
        assertTrue(app.foldcade.net.PublicHttps(VerifiedReleaseSource.GitHub.downloadHosts).use { it.allows(pin.url) })
    }

    @Test fun onlyTheExactPinnedBytesAreKept() = runBlocking {
        var fetched = 0
        var served = bytes
        val download = GpuDriverDownload({ temp.root }) { _, file -> fetched++; file.writeBytes(served) }
        val file = download.verified(driver)
        assertArrayEquals(bytes, file.readBytes())
        // A kept copy is checked again, never fetched again.
        assertEquals(file, download.verified(driver))
        assertEquals(1, fetched)
        // A copy changed on disk is discarded and fetched again.
        file.writeBytes("drivex".toByteArray())
        assertArrayEquals(bytes, download.verified(driver).readBytes())
        assertEquals(2, fetched)
        // A download that doesn't match its pin is never kept.
        file.delete()
        for (wrong in listOf("drivex", "driver!", "").map(String::toByteArray)) {
            served = wrong
            assertThrows(IOException::class.java) { runBlocking { download.verified(driver) } }
            assertFalse(File(temp.root, "${driver.sha256}.zip").exists())
        }
        assertEquals(listOf<String>(), temp.root.list()!!.toList())
    }
}
