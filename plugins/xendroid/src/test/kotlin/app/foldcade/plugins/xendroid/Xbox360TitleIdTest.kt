package app.foldcade.plugins.xendroid

import app.foldcade.api.plugin.GameFileReader
import app.foldcade.plugins.xendroid.Xbox360Fixtures.Entry
import app.foldcade.plugins.xendroid.Xbox360Fixtures.SECTOR
import app.foldcade.plugins.xendroid.Xbox360Fixtures.stfs
import app.foldcade.plugins.xendroid.Xbox360Fixtures.xex
import app.foldcade.plugins.xendroid.Xbox360Fixtures.xiso
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class Xbox360TitleIdTest {
    private fun id(bytes: ByteArray, name: String? = null) = xbox360TitleId(BytesReader(bytes, name))

    @Test
    fun anExtractedGamesExecutableNamesItsTitle() {
        assertEquals("46430001", id(xex(0x46430001), "default.xex"))
        assertEquals("0000ABCD", id(xex(0x0000ABCD)))
        assertEquals("FC000001", id(xex(0xFC000001.toInt())))
        // The execution info may sit anywhere past the header table.
        assertEquals("46430001", id(xex(0x46430001, execOffset = 0x3F0)))
    }

    @Test
    fun anExecutableWithoutAUsableTitleIsNotRead() {
        assertNull(id(xex(0)))
        assertNull(id(xex(-1)))
        val noInfo = xex(0x46430001).also { ByteBuffer.wrap(it, 0x18, 4).putInt(0x00010001) }
        assertNull(id(noInfo))
        val twice = xex(0x46430001).also { bytes ->
            ByteBuffer.wrap(bytes, 0x14, 12).putInt(2).putInt(0x00040006).putInt(0x100)
            ByteBuffer.wrap(bytes, 0x20, 8).putInt(0x00040006).putInt(0x180)
        }
        assertNull(id(twice))
        for (count in listOf(0, 4097, -1)) {
            assertNull(id(xex(0x46430001).also { ByteBuffer.wrap(it, 0x14, 4).putInt(count) }))
        }
        // The info inside the header table, or past the end of the file.
        assertNull(id(xex(0x46430001).also { ByteBuffer.wrap(it, 0x1C, 4).putInt(0x10) }))
        assertNull(id(xex(0x46430001).also { ByteBuffer.wrap(it, 0x1C, 4).putInt(0x3F8) }))
        assertNull(id(xex(0x46430001).also { ByteBuffer.wrap(it, 0x1C, 4).putInt(Int.MIN_VALUE) }))
        assertNull(id(xex(0x46430001).copyOf(0x10C)))
        assertNull(id(xex(0x46430001).copyOf(0x17)))
        assertNull(id("XEX1".toByteArray() + xex(0x46430001).copyOfRange(4, 0x400)))
    }

    @Test
    fun aGamesOnDemandOrArcadePackageNamesItsTitle() {
        assertEquals("46430003", id(stfs(0x46430003, "Foldcade Test GOD")))
        assertEquals("46430003", id(stfs(0x46430003, magic = "CON ")))
        assertEquals("46430003", id(stfs(0x46430003, magic = "PIRS", contentType = 0x000D0000)))
        // Only the header is read, so a package cut short after it still names its title.
        assertEquals("46430003", id(stfs(0x46430003).copyOf(0x364)))
    }

    @Test
    fun otherPackagesAreNotGames() {
        // Saved game, title update and downloadable content packages share the magic.
        for (type in listOf(0x00000001, 0x000B0000, 0x00000002, 0x00010000, 0)) {
            assertNull(type.toString(16), id(stfs(0x46430003, contentType = type)))
        }
        assertNull(id(stfs(0)))
        assertNull(id(stfs(-1)))
        assertNull(id(stfs(0x46430003).copyOf(0x363)))
        assertNull(id(stfs(0x46430003, magic = "LIV ")))
    }

    @Test
    fun aDiscImageNamesTheTitleOfItsRootExecutable() {
        assertEquals("46430002", id(xiso(0x46430002), "Foldcade Test Disc.iso"))
        assertEquals("46430002", id(xiso(0x46430002).also { image ->
            // Name case doesn't matter.
            "DEFAULT.XEX".toByteArray().copyInto(image, 33 * SECTOR + 14)
        }))
    }

    @Test
    fun theRootTreeIsWalkedOnBothSides() {
        // Root entry media/ at 0, default.xex at 20 to its left and zzz.bin at 48 to its right.
        val entries = listOf(
            Entry("media", 36, SECTOR, left = 5, right = 12, attributes = 0x10),
            Entry("default.xex", 34, 0x400),
            Entry("zzz.bin", 37, 4),
        )
        assertEquals("46430002", id(xiso(0x46430002, entries = entries)))
        // A tree some tool sorted another way still finds it on the right.
        val swapped = listOf(
            Entry("media", 36, SECTOR, left = 5, right = 11, attributes = 0x10),
            Entry("zzz.bin", 37, 4),
            Entry("default.xex", 34, 0x400),
        )
        assertEquals("46430002", id(xiso(0x46430002, entries = swapped)))
    }

    @Test
    fun aMissingChildIsFfffAsXdvdfsWritesIt() {
        // default.xex alone in the root: a leaf, 0xFFFF on both sides.
        assertEquals("46430002", id(xiso(0x46430002, entries = listOf(Entry("default.xex", 34, 0x400, left = 0xFFFF, right = 0xFFFF)))))
        // The root entry has a child on one side and 0xFFFF on the other; default.xex is either side's leaf.
        val leftOnly = listOf(
            Entry("media", 36, SECTOR, left = 5, right = 0xFFFF, attributes = 0x10),
            Entry("default.xex", 34, 0x400, left = 0xFFFF, right = 0xFFFF),
        )
        assertEquals("46430002", id(xiso(0x46430002, entries = leftOnly)))
        val rightOnly = listOf(
            Entry("audio", 36, SECTOR, left = 0xFFFF, right = 5, attributes = 0x10),
            Entry("default.xex", 34, 0x400, left = 0xFFFF, right = 0xFFFF),
        )
        assertEquals("46430002", id(xiso(0x46430002, entries = rightOnly)))
        // default.xex at the root with 0xFFFF on one side and a child on the other.
        val rootXex = listOf(
            Entry("default.xex", 34, 0x400, left = 0xFFFF, right = 7),
            Entry("zzz.bin", 37, 4, left = 0xFFFF, right = 0xFFFF),
        )
        assertEquals("46430002", id(xiso(0x46430002, entries = rootXex)))
        // 0 points back at the root entry, so it is never followed.
        assertEquals("46430002", id(xiso(0x46430002, entries = listOf(Entry("default.xex", 34, 0x400, left = 0, right = 0)))))
    }

    @Test
    fun xgdPartitionsAreFoundWhereXeniaLooks() {
        for (base in listOf(0x02080000L, 0x0FD90000L, 0x18300000L, 0xFB20L, 0x20600L)) {
            val partition = xiso(0x46430002)
            val reader = SparseReader(base + partition.size, mapOf(base to partition))
            assertEquals(base.toString(16), "46430002", xbox360TitleId(reader))
        }
        // A partition at another offset is not looked for.
        val partition = xiso(0x46430002)
        assertNull(xbox360TitleId(SparseReader(0x1000L + partition.size, mapOf(0x1000L to partition))))
    }

    @Test
    fun aDiscWithoutAUsableRootExecutableIsNotRead() {
        assertNull(id(xiso(0x46430002, xex = null)))
        assertNull(id(xiso(0x46430002, entries = listOf(Entry("default.xe", 34, 0x400)))))
        assertNull(id(xiso(0x46430002, entries = listOf(Entry("default.xex", 34, 0x400, attributes = 0x10)))))
        assertNull(id(xiso(0x46430002, entries = listOf(Entry("default.xex", 0, 0x400)))))
        assertNull(id(xiso(0x46430002, entries = listOf(Entry("default.xex", 34, 0x10)))))
        // The executable past the end of the image.
        assertNull(id(xiso(0x46430002, entries = listOf(Entry("default.xex", 4000, 0x400)))))
        // Two of them.
        assertNull(id(xiso(0x46430002, entries = listOf(Entry("default.xex", 34, 0x400, right = 7), Entry("default.xex", 34, 0x400)))))
        // A zero-filled .iso, as the one Xendroid+ waits on forever.
        assertNull(id(ByteArray(40 * SECTOR), "blank.iso"))
        assertNull(id(ByteArray(0)))
        assertNull(id(ByteArray(3)))
    }

    @Test
    fun aLoopingOrBrokenRootTreeEnds() {
        // The second entry, at 20, has itself as its right child.
        val loop = listOf(Entry("media", 36, SECTOR, left = 5, attributes = 0x10), Entry("other", 37, 4, right = 5))
        val image = xiso(0x46430002, entries = loop)
        assertNull(id(image))
        val outside = listOf(Entry("media", 36, SECTOR, left = 0x7FFF, attributes = 0x10))
        assertNull(id(xiso(0x46430002, entries = outside)))
        // A name that runs past the directory.
        val long = xiso(0x46430002).also { it[33 * SECTOR + 13] = 0xFF.toByte() }
        ByteBuffer.wrap(long, 32 * SECTOR + 24, 4).put(byteArrayOf(0x20, 0, 0, 0))
        assertNull(id(long))
        // A root size that no game has.
        val huge = xiso(0x46430002).also { ByteBuffer.wrap(it, 32 * SECTOR + 24, 4).put(byteArrayOf(0, 0, 0, 0x10)) }
        assertNull(id(huge))
        val padding = xiso(0x46430002).also { it.fill(0xFF.toByte(), 33 * SECTOR, 34 * SECTOR) }
        assertNull(id(padding))
    }

    @Test
    fun aCompressedArchiveIsNotRead() {
        val reader = BytesReader(xex(0x46430001), "Game.zar")
        assertNull(xbox360TitleId(reader))
        assertTrue(reader.reads.isEmpty())
        assertNull(id("FOLDCADE-TEST-NOT-A-REAL-ZAR\n".toByteArray(), "Game.ZAR"))
    }

    @Test
    fun aReaderThatFailsIsNoTitle() {
        val throwing = object : GameFileReader {
            override fun read(offset: Long, length: Int): ByteArray? = error("no")
        }
        val oom = object : GameFileReader {
            override fun read(offset: Long, length: Int): ByteArray? = throw OutOfMemoryError("no")
        }
        val unreadable = object : GameFileReader {
            override fun read(offset: Long, length: Int): ByteArray? = null
        }
        val cancelled = object : GameFileReader {
            override fun read(offset: Long, length: Int): ByteArray? = throw kotlin.coroutines.cancellation.CancellationException("stop")
        }
        assertThrows(kotlin.coroutines.cancellation.CancellationException::class.java) { xbox360TitleId(cancelled) }
        assertNull(xbox360TitleId(throwing))
        assertNull(xbox360TitleId(oom))
        assertNull(xbox360TitleId(unreadable))
    }

    @Test
    fun readsStayBounded() {
        val reader = BytesReader(xiso(0x46430002))
        assertEquals("46430002", xbox360TitleId(reader))
        assertTrue(reader.reads.toString(), reader.reads.all { it.second <= 256 * 1024 })
        assertTrue(reader.reads.size < 20)
    }
}
