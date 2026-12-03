package app.foldcade.localfolder

import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.GameQuery
import app.foldcade.api.plugin.RomFileHashes
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalRomHashesTest {
    private val root = FolderEntry("content://roms", "n64", DOCUMENT_DIRECTORY_MIME)
    private val cart = FolderEntry("content://roms/game", " Game.Z64 ", "application/octet-stream", sizeBytes = 3, lastModifiedMillis = 1)
    private val game = Game(LocalFolderBackend.ID, cart.documentUri, NINTENDO_64_PLATFORM_ID, Availability.LocalOnly, "Game")
    private val expected = RomFileHashes(
        cart.displayName,
        "a9993e364706816aba3e25717850c26c9cd0d89d",
        "900150983cd24fb0d6963f7d28e17f72",
        "352441c2",
    )

    @Test
    fun enumerationHashesSupportedLooseRomsAndProvidesACachedLookup() = runBlocking {
        val caller = Thread.currentThread()
        val opened = mutableListOf<String>()
        val entries = listOf(
            cart,
            cart.copy(documentUri = "archive", displayName = "Other.zip"),
            cart.copy(documentUri = "nds", displayName = "Cart.nds"),
        )
        val backend = LocalFolderBackend()
        backend.bindTree(root, { entries }) { uri ->
            assertNotEquals(caller, Thread.currentThread())
            opened += uri
            "abc".byteInputStream()
        }

        assertTrue(backend.romFileHashes(game).isEmpty())
        val listed = backend.listGames(NINTENDO_64_PLATFORM_ID, GameQuery()).games
        assertEquals(2, listed.size)
        assertEquals(listOf(expected), backend.romFileHashes(listed.single { it.remoteKey == game.remoteKey }))
        assertTrue(backend.romFileHashes(game.copy(backendId = "romm")).isEmpty())
        assertTrue(backend.romFileHashes(game.copy(remoteKey = "archive")).isEmpty())

        val scan = backend.mediaScan()
        assertEquals(FolderRescan.Unchanged, backend.rescan())
        assertSame(scan, backend.mediaScan())
        assertEquals(listOf(game.remoteKey, "nds").sorted(), opened.sorted())
    }

    @Test
    fun rebindReusesUnchangedDigestsAndRescanReplacesChangedOrRemovedRomDigests() = runBlocking {
        var entries = listOf(cart)
        var bytes = "abc"
        var opens = 0
        val backend = LocalFolderBackend()
        val childrenOf: (FolderEntry) -> List<FolderEntry> = { entries }
        val openRom: (String) -> InputStream = {
            opens++
            bytes.byteInputStream()
        }
        backend.bindTree(root, childrenOf, openRom)
        backend.connect()
        assertEquals(listOf(expected), backend.romFileHashes(game))

        backend.bindTree(root, childrenOf, openRom)
        assertTrue(backend.romFileHashes(game).isEmpty())
        backend.connect()
        assertEquals(1, opens)
        assertEquals(listOf(expected), backend.romFileHashes(game))

        bytes = "xyz"
        entries = listOf(cart.copy(lastModifiedMillis = 2))
        assertEquals(FolderRescan.Changed, backend.rescan())
        assertEquals(2, opens)
        assertNotEquals(expected.sha1, backend.romFileHashes(game).single().sha1)

        bytes = "abcd"
        entries = listOf(cart.copy(sizeBytes = 4, lastModifiedMillis = 2))
        assertEquals(FolderRescan.Changed, backend.rescan())
        assertEquals(3, opens)

        entries = emptyList()
        assertEquals(FolderRescan.Changed, backend.rescan())
        assertTrue(backend.romFileHashes(game).isEmpty())
        assertEquals(3, opens)
    }

    @Test
    fun unreadableAndShortReadsCanRecoverOnAnUnchangedListing() = runBlocking {
        var opens = 0
        val backend = LocalFolderBackend()
        backend.bindTree(root, { listOf(cart) }) {
            when (++opens) {
                1 -> throw IOException("Gone")
                2 -> "ab".byteInputStream()
                else -> "abc".byteInputStream()
            }
        }
        backend.connect()
        assertTrue(backend.romFileHashes(game).isEmpty())
        assertEquals(FolderRescan.Unchanged, backend.rescan())
        assertTrue(backend.romFileHashes(game).isEmpty())
        assertEquals(FolderRescan.Changed, backend.rescan())
        assertEquals(listOf(expected), backend.romFileHashes(game))
    }

    @Test
    fun aProviderWithoutVersionMetadataCanStillDetectAnEditedRom() = runBlocking {
        var bytes = "abc"
        val backend = LocalFolderBackend()
        backend.bindTree(root, { listOf(cart.copy(sizeBytes = null, lastModifiedMillis = null)) }) {
            bytes.byteInputStream()
        }
        backend.connect()
        assertEquals(listOf(expected), backend.romFileHashes(game))

        bytes = "xyz"
        assertEquals(FolderRescan.Changed, backend.rescan())
        assertNotEquals(expected.sha1, backend.romFileHashes(game).single().sha1)
    }
}
