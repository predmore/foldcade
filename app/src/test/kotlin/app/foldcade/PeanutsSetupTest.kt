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
    private var listings = 0
    private var server: String? = "one"
    private var elapsed = 0L
    private var built = false
    private val requested = mutableListOf<Long>()
    private var hook: (Long) -> Unit = {}
    private val setup by lazy {
        PeanutsSetup(scope, cache.root, { server }, { listings++; listing },
            { origin, file, target, _ ->
                assertEquals("one", origin)
                requested += file.id
                Files.write(target, ByteArray(file.fileSizeBytes.toInt()))
                hook(file.id)
                target
            }, { elapsed }, { built }, {})
    }

    @After fun close() = scope.cancel()

    @Test fun onlyVerifiedPeanutsGetsExistingPrimaryTreesAndTheStagedPair() = runBlocking {
        val files = requireNotNull(setup.prepare {})
        val root = cache.newFolder("storage")
        val rel = "Android/media/app.foldcade.debug/romm/servers/1234/roms"
        val games = root.resolve(rel)
        fun roots(verified: Boolean = true, linked: String? = null) =
            peanutsRoots(verified, root, games.path, files, linked)
        assertEquals(mapOf(files.id to "RomM keys & firmware"), roots())
        assertNull(peanutsSaveRoot(root, "app.foldcade.debug", granted = false))
        assertTrue(games.mkdirs())
        val uri = requireNotNull(peanutsSaveRoot(root, "app.foldcade.debug", granted = true))
        assertEquals("primary:Peanuts Saves", folderDocumentId(uri))
        assertEquals("content://app.foldcade.debug.storage/tree/primary%3A", folderGrantUri(uri))
        assertTrue(roots(false).isEmpty())
        assertEquals("Switch games (RomM)", roots()["primary:$rel"])
        assertEquals("Peanuts Saves", roots()["primary:Peanuts Saves"])
        assertNull(roots(linked = "ABCD-1234:Custom")["primary:Peanuts Saves"])
        assertTrue(peanutsRoots(true, root, cache.root.path, null, "primary:Custom").isEmpty())
        for (id in roots().keys) assertNull(files.file(id))
        val marker = root.resolve("Peanuts Saves/existing").apply { writeText("untouched") }
        assertEquals(uri, peanutsSaveRoot(root, "app.foldcade.debug", granted = true))
        assertEquals("untouched", marker.readText())
    }

    @Test fun onlyTheChosenPairIsVisibleUntilExpiryServerChangeOrFirstBuild() = runBlocking {
        cache.newFolder("interrupted")
        setup.clean()
        assertTrue(cache.root.list()!!.isEmpty())
        listing = listing.copy(files = listOf(keys, zip, zip.copy(id = 3, fileName = "older.9.0.zip"),
            keys.copy(id = 4, fileName = "title.keys")))
        val first = requireNotNull(setup.prepare {})
        assertEquals(listOf(1L, 2L), requested)
        assertEquals("Firmware 23.0.1.zip", first.firmware)
        assertTrue(first.checkKeys)
        assertTrue(first.file(first.keysId)!!.isFile && first.file(first.firmwareId)!!.isFile)
        assertNull(first.file(first.id + "/../prod.keys"))
        assertNull(first.file(first.keysId + ".verified"))
        elapsed += 24 * 60 * 60 * 1000L - 1
        assertSame(first, setup.current())
        elapsed++
        assertNull(setup.current())
        setup.clean()
        assertTrue(cache.root.list()!!.isEmpty())
        assertNotNull(setup.prepare {})
        server = "two"
        assertNull(setup.current())
        setup.clean()
        assertTrue(cache.root.list()!!.isEmpty())
        server = "one"
        assertNotNull(setup.prepare {})
        built = true
        assertNull(setup.current())
        requested.clear()
        assertNull(setup.prepare {})
        assertTrue(requested.isEmpty())
        assertTrue(cache.root.list()!!.isEmpty())
    }

    @Test fun noDownloadWhenSignedOutOfflineOrEitherFileIsMissing() = runBlocking {
        server = null
        assertNull(setup.prepare {})
        server = "one"
        var failures = 0
        listing = listing.copy(failed = true)
        assertNull(setup.prepare({ failures++ }) {})
        assertEquals(1, failures)
        listing = listing.copy(failed = false, files = listOf(zip, keys.copy(missingFromFs = true)))
        repeat(2) { assertNull(setup.prepare({ failures++ }) {}) }
        assertEquals(2, listings)
        server = "two"
        listing = listing.copy(origin = "two", files = listOf(keys, zip.copy(fileSizeBytes = 0)))
        assertNull(setup.prepare({ failures++ }) {})
        assertEquals(3, listings)
        assertEquals(1, failures)
        assertTrue(requested.isEmpty())
    }

    @Test fun retriesRefreshKeysAndReuseOnlyTheVerifiedZipBySizeAndMd5() = runBlocking {
        val hashed = zip.copy(md5Hash = "a".repeat(32))
        listing = listing.copy(files = listOf(keys, hashed))
        val first = requireNotNull(setup.prepare {})
        listing = listing.copy(files = listOf(keys, hashed.copy(id = 3)))
        assertEquals(first.id, setup.prepare {}?.id)
        assertFalse(first.directory.exists())
        assertEquals(listOf(1L, 2L, 1L), requested)
        listing = listing.copy(files = listOf(keys, hashed.copy(fileSizeBytes = 129)))
        assertNotNull(setup.prepare {})
        listing = listing.copy(files = listOf(keys, hashed.copy(fileSizeBytes = 129, md5Hash = "b".repeat(32))))
        assertNotNull(setup.prepare {})
        assertEquals(listOf(1L, 2L, 1L, 1L, 2L, 1L, 2L), requested)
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

    @Test fun changingServersOrLearningABuildDuringKeysSkipsTheLargeDownload() = runBlocking {
        hook = { server = "two" }
        assertNull(setup.prepare {})
        server = "one"
        hook = { built = true }
        assertNull(setup.prepare {})
        assertEquals(listOf(1L, 1L), requested)
        assertTrue(cache.root.list()!!.isEmpty())
    }

    @Test fun partialDownloadsAreNeverPublishedAndCancellationPropagates() = runBlocking {
        hook = { if (it == zip.id) throw IOException() }
        var failed = false
        assertNull(setup.prepare({ failed = true }) {})
        assertTrue(failed)
        assertTrue(cache.root.list()!!.isEmpty())
        hook = {}
        val pair = requireNotNull(setup.prepare {})
        hook = { throw IOException() }
        assertSame(pair, setup.prepare {} ?: setup.current())
        hook = { throw CancellationException() }
        try {
            setup.prepare {}
            fail()
        } catch (_: CancellationException) { }
        assertSame(pair, setup.current())
        assertEquals(setOf(pair.directory), cache.root.listFiles()!!.toSet())
        hook = { if (it == zip.id) server = "two" }
        assertNull(setup.prepare {})
        assertNull(setup.current())
        assertTrue(cache.root.list()!!.isEmpty())
    }
}
