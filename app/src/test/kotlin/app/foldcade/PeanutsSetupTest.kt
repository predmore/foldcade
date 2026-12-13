package app.foldcade

import app.foldcade.plugins.romm.RommSwitchFirmware
import app.foldcade.romm.FirmwareSummary
import java.io.IOException
import java.nio.file.Files
import java.util.UUID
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

    @Test fun preparingTheSharedFolderRequiresAccessAndConfirmationNeverRecreatesIt() {
        val root = cache.newFolder("storage")
        fun folder(create: Boolean, granted: Boolean = true) = peanutsSaveRoot(root, "app.foldcade.debug", granted, create)
        assertNull(folder(create = true, granted = false))
        assertNull(folder(create = false))
        val uri = requireNotNull(folder(create = true))
        assertEquals("primary:Peanuts Saves", folderDocumentId(uri))
        assertEquals("content://app.foldcade.debug.storage/tree/primary%3A", folderGrantUri(uri))
        assertTrue(app.foldcade.plugins.recomp.PeanutsRecompPlayer.isSaveRoot(uri))
        val dir = root.resolve("Peanuts Saves")
        val marker = dir.resolve("existing").apply { writeText("untouched") }
        assertEquals(uri, folder(create = true))
        assertEquals(uri, folder(create = false))
        assertNull(folder(create = false, granted = false))
        assertEquals("untouched", marker.readText())
        assertTrue(dir.renameTo(root.resolve("moved")))
        assertNull(folder(create = false))
        assertFalse(dir.exists())
        dir.writeText("unrelated")
        assertNull(folder(create = true))
        assertEquals("unrelated", dir.readText())
    }

    private suspend fun open(id: String = UUID.randomUUID().toString()) {
        assertNull(setup.prepare(id, { true }) {})
        setup.finish(id, opened = true)
    }

    @Test fun onlyTheChosenPairIsVisibleAndOldGrantsNeverCarryOver() = runBlocking {
        listing = listing.copy(files = listOf(keys, zip, zip.copy(id = 3, fileName = "older.9.0.zip"),
            keys.copy(id = 4, fileName = "title.keys")))
        open()
        assertEquals(listOf(1L, 2L), requested)
        val first = requireNotNull(setup.current())
        assertEquals("Firmware 23.0.1.zip", first.firmware)
        assertTrue(first.file(first.keysId)!!.isFile)
        assertTrue(first.file(first.firmwareId)!!.isFile)
        assertNull(first.file(first.id + "/../prod.keys"))
        assertNull(first.file(first.keysId + ".verified"))
        open()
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
        open()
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
        open("first")
        assertTrue(setup.recentlyPrepared())
        elapsed += 5 * 60_000
        assertFalse(setup.recentlyPrepared())
        open("second")
        setup.finish("first", opened = false)
        assertEquals("second", setup.current()?.id)
        assertEquals(listOf(1L, 2L, 1L), requested)
        listing = listing.copy(files = listOf(keys, hashed.copy(md5Hash = "b".repeat(32))))
        open("third")
        assertEquals(listOf(1L, 2L, 1L, 1L, 2L), requested)
        assertEquals("third", setup.current()?.id)
    }

    @Test fun anUnsuccessfulRetryKeepsBothDocumentsAndTheirOriginalExpiry() = runBlocking {
        val original = listing.copy(files = listOf(keys, zip.copy(md5Hash = "a".repeat(32))))
        listing = original
        open("active")
        val first = requireNotNull(setup.current())
        fun checkOriginal() {
            assertSame(first, setup.current())
            assertTrue(first.file(first.keysId)!!.isFile)
            assertTrue(first.file(first.firmwareId)!!.isFile)
            assertEquals(setOf(first.directory), cache.root.listFiles()!!.toSet())
        }
        listing = original.copy(failed = true)
        assertEquals(PeanutsProblem.Unavailable, setup.prepare(confirmMismatch = { true }) {})
        checkOriginal()
        listing = original.copy(files = listOf(keys))
        assertEquals(PeanutsProblem.MissingFirmware, setup.prepare(confirmMismatch = { true }) {})
        checkOriginal()
        listing = original.copy(files = listOf(zip))
        assertEquals(PeanutsProblem.MissingKeys, setup.prepare(confirmMismatch = { true }) {})
        checkOriginal()
        listing = original.copy(files = listOf(keys, zip))
        hook = { if (it == zip.id) throw IOException() }
        assertEquals(PeanutsProblem.Download, setup.prepare(confirmMismatch = { true }) {})
        checkOriginal()
        hook = { throw CancellationException() }
        try {
            setup.prepare(confirmMismatch = { true }) {}
            fail()
        } catch (_: CancellationException) { }
        checkOriginal()
        hook = {}
        listing = original
        requested.clear()
        assertEquals(PeanutsProblem.Cancelled, setup.prepare("cancelled", { false }) {})
        checkOriginal()
        assertNull(setup.prepare("retry", { true }) {})
        assertSame(first, setup.current())
        assertNotNull(setup.prepared("retry"))
        setup.finish("retry", opened = false)
        checkOriginal()
        open("replacement")
        assertEquals(listOf(1L, 1L, 1L), requested)
        assertEquals("replacement", setup.current()?.id)
        assertFalse(first.directory.exists())
    }

    @Test fun expiredOrDisconnectedFilesCannotReturnAfterAFailedRetry() = runBlocking {
        open()
        hook = { server = null }
        assertEquals(PeanutsProblem.Unavailable, setup.prepare(confirmMismatch = { true }) {})
        server = "one"
        assertNull(setup.current())
        assertTrue(cache.root.list()!!.isEmpty())
        hook = {}
        open()
        assertNull(setup.prepare("waiting", { true }) {})
        elapsed += 20 * 60 * 1000L
        setup.finish("waiting", opened = true)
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
