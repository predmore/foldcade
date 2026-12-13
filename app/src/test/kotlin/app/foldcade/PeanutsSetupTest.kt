package app.foldcade

import app.foldcade.plugins.romm.RommSwitchFirmware
import app.foldcade.romm.FirmwareSummary
import java.io.IOException
import java.nio.file.Files
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PeanutsSetupTest {
    @get:Rule val cache = TemporaryFolder()
    private val scope = CoroutineScope(Dispatchers.Default)
    private val keys = FirmwareSummary(1, 1, "PROD.keys", 32)
    private val zip = FirmwareSummary(2, 1, "Firmware.23.0.1.zip", 128)
    private var listing = RommSwitchFirmware("one", listOf(keys, zip), false)
    private var server: String? = "one"
    private var elapsed = 0L
    private val requested = mutableListOf<Long>()
    private var hook: (Long) -> Unit = {}
    private val setup by lazy {
        PeanutsSetup(scope, cache.root, { server }, { listing },
            { origin, file, target, _ ->
                assertEquals("one", origin)
                requested += file.id
                Files.write(target, ByteArray(file.fileSizeBytes.toInt()))
                hook(file.id)
                target
            }, { elapsed }, {})
    }

    @After fun close() = scope.cancel()

    @Test fun onlyTheChosenPairIsVisibleAndOldGrantsNeverCarryOver() = runBlocking {
        listing = listing.copy(files = listOf(keys, zip, zip.copy(id = 3, fileName = "older.9.0.zip"),
            keys.copy(id = 4, fileName = "title.keys")))
        assertNull(setup.prepare(confirmMismatch = { true }) {})
        assertEquals(listOf(1L, 2L), requested)
        val first = requireNotNull(setup.current())
        assertEquals("Firmware 23.0.1.zip", first.firmware)
        assertTrue(first.file(first.keysId)!!.isFile)
        assertTrue(first.file(first.firmwareId)!!.isFile)
        assertNull(first.file(first.id + "/../prod.keys"))
        assertNull(first.file(first.keysId + ".verified"))
        assertNull(setup.prepare(confirmMismatch = { true }) {})
        assertNull(setup.current()!!.file(first.keysId))
        assertFalse(first.directory.exists())
        server = null
        assertNull(setup.current())
        setup.clean()
        assertTrue(cache.root.list()!!.isEmpty())
    }

    @Test fun expiryAndRestartSweepPrivateCopies() = runBlocking {
        cache.newFolder("interrupted")
        setup.clean()
        assertTrue(cache.root.list()!!.isEmpty())
        assertNull(setup.prepare(confirmMismatch = { true }) {})
        elapsed += 20 * 60 * 1000L
        assertNull(setup.current())
        setup.clean()
        assertTrue(cache.root.list()!!.isEmpty())
    }

    @Test fun noDownloadWhenOfflineOrEitherFileIsMissing() = runBlocking {
        listing = listing.copy(failed = true)
        assertEquals(PeanutsProblem.Unavailable, setup.prepare(confirmMismatch = { true }) {})
        listing = listing.copy(failed = false, files = listOf(zip, keys.copy(missingFromFs = true)))
        assertEquals(PeanutsProblem.MissingKeys, setup.prepare(confirmMismatch = { true }) {})
        listing = listing.copy(files = listOf(keys, zip.copy(fileSizeBytes = 0)))
        assertEquals(PeanutsProblem.MissingFirmware, setup.prepare(confirmMismatch = { true }) {})
        assertTrue(requested.isEmpty())
    }

    @Test fun repeatsRefreshKeysAndOnlyReuseTheIdenticalVerifiedZip() = runBlocking {
        val hashed = zip.copy(md5Hash = "a".repeat(32))
        listing = listing.copy(files = listOf(keys, hashed))
        assertNull(setup.prepare("first", { true }) {})
        assertTrue(setup.recentlyPrepared())
        elapsed += 5 * 60_000
        assertFalse(setup.recentlyPrepared())
        assertNull(setup.prepare("second", { true }) {})
        setup.discard("first")
        assertEquals("second", setup.current()?.id)
        assertEquals(listOf(1L, 2L, 1L), requested)
        listing = listing.copy(files = listOf(keys, hashed.copy(md5Hash = "b".repeat(32))))
        assertNull(setup.prepare("third", { true }) {})
        assertEquals(listOf(1L, 2L, 1L, 1L, 2L), requested)
        setup.discard("third")
        assertNull(setup.current())
        assertTrue(cache.root.list()!!.isEmpty())
    }

    @Test fun onlyWarnForTheObservedFirmwareAndRespectBothKeyNames() {
        val file = cache.newFile("test.keys")
        file.writeText("master_key_15 = placeholder\n# master_key_16 = comment")
        assertTrue(checkPeanutsKeys(file, listOf(23, 0, 1)))
        assertFalse(checkPeanutsKeys(file, null))
        assertFalse(checkPeanutsKeys(file, listOf(23, 0, 2)))
        for (name in listOf("master_key_16", "key_area_key_application_16")) {
            file.writeText("  $name = placeholder")
            assertFalse(checkPeanutsKeys(file, listOf(23, 0, 1)))
        }
    }

    @Test fun switchingServersDuringKeysSkipsTheLargeDownload() = runBlocking {
        hook = { server = "two" }
        assertEquals(PeanutsProblem.Unavailable, setup.prepare(confirmMismatch = { true }) {})
        assertEquals(listOf(1L), requested)
        assertTrue(cache.root.list()!!.isEmpty())
    }

    @Test fun decliningAMismatchSkipsTheZipAndDeletesTheKeys() = runBlocking {
        assertEquals(PeanutsProblem.Cancelled, setup.prepare(confirmMismatch = { false }) {})
        assertEquals(listOf(1L), requested)
        assertNull(setup.current())
        assertTrue(cache.root.list()!!.isEmpty())
    }

    @Test fun partialDownloadsAreNeverPublished() = runBlocking {
        hook = { if (it == zip.id) throw IOException() }
        assertEquals(PeanutsProblem.Download, setup.prepare(confirmMismatch = { true }) {})
        assertTrue(cache.root.list()!!.isEmpty())
        hook = { throw CancellationException() }
        try {
            setup.prepare(confirmMismatch = { true }) {}
            fail()
        } catch (_: CancellationException) { }
        assertTrue(cache.root.list()!!.isEmpty())
        hook = { if (it == zip.id) server = "two" }
        assertEquals(PeanutsProblem.Unavailable, setup.prepare(confirmMismatch = { true }) {})
        assertNull(setup.current())
        assertTrue(cache.root.list()!!.isEmpty())
    }
}
