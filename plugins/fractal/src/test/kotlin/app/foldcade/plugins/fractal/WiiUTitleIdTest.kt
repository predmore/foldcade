package app.foldcade.plugins.fractal

import app.foldcade.api.plugin.GameFileReader
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The fixtures are synthetic: made-up title folders (`000500001f00d000_v0`, its update
 * `0005000e…` and add-on `0005000c…`, and another game `000500001f00e000_v0`) holding a few
 * bytes each, packed with the reference ZArchive tool. No game's files are in them.
 *
 * The `zeroed-*` fixtures name their title folders `0000000000000000_v<version>`, as a real
 * Yoshi's Woolly World `.wua` does, so the id is only in each title's `code/app.xml`. Its
 * files are XML written for these tests, shaped like a real title's, and made-up content:
 * `zeroed-title` is laid out like that real archive, `code/app.xml` first in a full 64 KiB
 * block compressed at ZArchive's level 6, then more blocks after it.
 */
class WiiUTitleIdTest {
    private val wua = Fixture.load("game-update-dlc.wua")

    @Test fun theGameBesideItsUpdateAndAddOnIsTheTitle() {
        assertEquals("000500001f00d000", wuaTitleId(Fixture(wua, "Game.wua")))
    }

    @Test fun twoGamesOrNoGameNameNone() {
        assertNull(wuaTitleId(Fixture("two-games.wua", "Two.wua")))
        assertNull(wuaTitleId(Fixture("update-only.wua", "Update.wua")))
    }

    @Test fun aFileThatIsntAWholeArchiveNamesNone() {
        // Cut short, padded, or with its magic, version or size changed, the footer doesn't match.
        assertNull(wuaTitleId(Fixture(wua.copyOf(wua.size - 1), "Game.wua")))
        assertNull(wuaTitleId(Fixture(wua + ByteArray(1), "Game.wua")))
        for (at in listOf(wua.size - 1, wua.size - 5, wua.size - 9)) {
            val changed = wua.copyOf().also { it[at] = (it[at].toInt() xor 1).toByte() }
            assertNull("byte $at", wuaTitleId(Fixture(changed, "Game.wua")))
        }
        // A section that runs past the end of the file.
        val names = wua.copyOf().also { it[wua.size - 144 + 2 * 16 + 8] = 0x7F }
        assertNull(wuaTitleId(Fixture(names, "Game.wua")))
        assertNull(wuaTitleId(Fixture(ByteArray(0), "Game.wua")))
        assertNull(wuaTitleId(Fixture(ByteArray(144), "Game.wua")))
        assertNull(wuaTitleId(Fixture(ByteArray(4096) { 0x5A }, "Game.wua")))
    }

    @Test fun aReadThatFailsNamesNone() {
        val failing = object : GameFileReader {
            override fun read(offset: Long, length: Int): ByteArray? = null
        }
        assertNull(wuaTitleId(failing))
        assertNull(fileSize(failing))
    }

    @Test fun theSizeIsFoundFromWhereReadsStop() {
        for (size in listOf(1, 2, 143, 144, 145, 922, 1 shl 20, (1 shl 20) - 1, (1 shl 20) + 1, 3_000_001)) {
            assertEquals(size.toLong(), fileSize(Fixture(ByteArray(size), "x")))
        }
        assertNull(fileSize(Fixture(ByteArray(0), "x")))
        // Only the end is read: a few dozen one-byte reads for the size, then the footer, names and root.
        val fixture = Fixture(wua, "Game.wua")
        wuaTitleId(fixture)
        assertTrue("${fixture.reads}", fixture.reads < 40)
    }

    @Test fun aZeroedFolderIsReadFromItsAppXml() {
        val fixture = Fixture("zeroed-title.wua", "Yoshi.wua")
        assertEquals("0005000010184d00", wuaTitleId(fixture))
        // Only block 0, where code/app.xml lies, is read from the data; never the block after it.
        val dataReads = fixture.readRanges.filter { (offset, length) -> length > 1 && offset < dataSize(fixture.bytes) }
        assertEquals(listOf(0L to compressedSize(fixture.bytes, 0)), dataReads)
        assertTrue(compressedSize(fixture.bytes, 0) < BLOCK)
    }

    @Test fun aNamedGameFolderIsReadWithoutDecompressing() {
        val fixture = Fixture(wua, "Game.wua")
        assertEquals("000500001f00d000", wuaTitleId(fixture))
        assertTrue(fixture.readRanges.none { (offset, length) -> length > 1 && offset < dataSize(wua) })
    }

    @Test fun zeroedFoldersFollowTheOneGameRule() {
        // A zeroed game beside its zeroed update.
        assertEquals("0005000010184d00", wuaTitleId(Fixture("zeroed-game-update.wua", "x.wua")))
        // Two games, one zeroed and one named, or an update alone.
        assertNull(wuaTitleId(Fixture("zeroed-and-named-games.wua", "x.wua")))
        assertNull(wuaTitleId(Fixture("zeroed-update-only.wua", "x.wua")))
    }

    @Test fun aDamagedBlockOrOffsetNamesNone() {
        val zeroed = Fixture.load("zeroed-title.wua")
        val records = section(zeroed, 1).first.toInt()
        val appXml = (section(zeroed, 3).first + 5 * 16).toInt() // code/app.xml is the tree's sixth entry
        fun damaged(change: (ByteArray) -> Unit) = wuaTitleId(Fixture(zeroed.copyOf().also(change), "x.wua"))
        // As read, it names the game, so each change below is what makes it name none.
        assertEquals("0005000010184d00", damaged {})
        // Block 0's frame: its magic, and its stored size one byte off either way.
        assertNull(damaged { it[0] = 0 })
        assertNull(damaged { put16(it, records + 8, compressedSize(zeroed, 0) - 2) })
        assertNull(damaged { put16(it, records + 8, compressedSize(zeroed, 0)) })
        // A block 0 that says it's stored, and so runs past the data.
        assertNull(damaged { put16(it, records + 8, BLOCK - 1) })
        // The record's base offset past the data.
        assertNull(damaged { ByteBuffer.wrap(it).putLong(records, dataSize(zeroed) + 1) })
        // code/app.xml empty, longer than a block, or past the last block.
        assertNull(damaged { ByteBuffer.wrap(it).putInt(appXml + 8, 0) })
        assertNull(damaged { ByteBuffer.wrap(it).putInt(appXml + 8, BLOCK + 1) })
        assertNull(damaged { ByteBuffer.wrap(it).putInt(appXml + 4, 16 * BLOCK) })
        assertNull(damaged { ByteBuffer.wrap(it).putShort(appXml + 14, 1) })
    }

    @Test fun aFrameCutShortNamesNone() {
        val zeroed = Fixture.load("zeroed-title.wua")
        val records = section(zeroed, 1).first.toInt()
        for (length in 1 until compressedSize(zeroed, 0)) {
            assertNull("$length", wuaTitleId(Fixture(zeroed.copyOf().also { put16(it, records + 8, length - 1) }, "x.wua")))
        }
    }

    /**
     * ZArchive keeps no checksum per block, so a flipped bit in an `app.xml`'s literals can
     * decode to a neighbouring id, as it can in a stored block. Cemu would read that same id.
     * What's checked here is that nothing a damaged frame does escapes as an exception, and
     * that what's named is still a game's id.
     */
    @Test fun aFrameWithBitsFlippedNamesNoneOrAGameAndNeverThrows() {
        val zeroed = Fixture.load("zeroed-title.wua")
        val frameBytes = compressedSize(zeroed, 0)
        val random = Random(26)
        var named = 0
        repeat(3000) {
            val damaged = zeroed.copyOf()
            repeat(1 + random.nextInt(8)) {
                val at = random.nextInt(frameBytes)
                damaged[at] = (damaged[at].toInt() xor (1 shl random.nextInt(8))).toByte()
            }
            val id = wuaTitleId(Fixture(damaged, "x.wua")) ?: return@repeat
            assertTrue(id, GAME_ID.matches(id))
            named += 1
        }
        // Most flips leave the frame unreadable; some land where they change nothing read.
        assertTrue("$named", named in 1 until 3000)
    }

    @Test fun aStoredBlockIsReadAsIs() {
        // ZArchive stores a block whose compressed size would be a whole block or more.
        val game = storedWua("0000000000000000_v0/code/app.xml" to appXml("0005000010184D00"))
        assertEquals("0005000010184d00", wuaTitleId(Fixture(game, "x.wua")))
        // Said to be compressed into fewer bytes, those bytes aren't a frame.
        val records = section(game, 1).first.toInt()
        assertNull(wuaTitleId(Fixture(game.copyOf().also { put16(it, records + 8, 999) }, "x.wua")))
    }

    @Test fun anAppXmlPast4GiBIsReadWithTheHighHalvesInZArchivesOrder() {
        // zarchivecommon.h: the entry's last word extends the size with its upper 16 bits and the offset with
        // its lower 16. Here the offset's high half is 1 and the size's 0: read the other way round, app.xml
        // would look gigabytes long and name nothing.
        val game = storedWua("0000000000000000_v0/code/app.xml" to appXml("0005000010184D00"),
            farFile = "0000000000000000_v0/code/app.xml")
        assertEquals("0005000010184d00", wuaTitleId(Fixture(game, "x.wua")))
    }

    @Test fun anAppXmlInThePaddedLastBlockIsRead() {
        // ZArchiveWriter.Finalize pads the last block with zeros to a full 64 KiB before compressing it, so even
        // a tail of a few bytes is a frame that decodes to exactly one block, as the reader requires.
        val game = storedWua(
            "0000000000000000_v0/code/a.rpx" to ByteArray(70_000) { (it * 31 % 251).toByte() },
            "0000000000000000_v0/code/app.xml" to appXml("0005000010184D00"),
            compress = true,
        )
        val records = section(game, 1).first.toInt()
        // The tail block holds app.xml and the padding, compressed to far less than a block.
        assertTrue(ByteBuffer.wrap(game).getShort(records + 10).toInt() and 0xFFFF < BLOCK - 1)
        assertEquals("0005000010184d00", wuaTitleId(Fixture(game, "x.wua")))
    }

    @Test fun anAppXmlAcrossTwoStoredBlocksIsRead() {
        val game = storedWua(
            "0000000000000000_v0/code/a.rpx" to ByteArray(BLOCK - 100) { 0x5A },
            "0000000000000000_v0/code/app.xml" to appXml("0005000010184D00"),
        )
        assertEquals("0005000010184d00", wuaTitleId(Fixture(game, "x.wua")))
    }

    @Test fun aFolderThatIsntATitleIsPassedOver() {
        val named = "000500001f00d000_v0/code/app.xml" to appXml("000500001F00D000")
        assertEquals("000500001f00d000", wuaTitleId(Fixture(storedWua(named, "extras/readme.txt" to "hi".toByteArray()), "x.wua")))
        assertEquals("000500001f00d000", wuaTitleId(Fixture(storedWua(named, "Foldcade/code/notes.txt" to "hi".toByteArray()), "x.wua")))
        // A folder named for something that isn't a Wii U title is read like a zeroed one.
        assertEquals("0005000010184d00", wuaTitleId(Fixture(storedWua("0001000012345678_v0/code/app.xml" to appXml("0005000010184D00")), "x.wua")))
    }

    @Test fun anAppXmlThatDoesntNameOneWiiUTitleNamesNone() {
        val named = "000500001f00d000_v0/code/app.xml" to appXml("000500001F00D000")
        for (xml in listOf(
            "<app></app>".toByteArray(),
            appXml("10184D00"),
            appXml("0001000010184D00"),
            appXml("0005000010184D00") + appXml("0005000010184E00"),
        )) {
            assertNull(xml.decodeToString(), wuaTitleId(Fixture(storedWua(named, "0000000000000000_v0/code/app.xml" to xml), "x.wua")))
        }
        // The same file naming the game once more is still one title.
        val twice = appXml("0005000010184D00") + appXml("0005000010184d00")
        assertEquals("0005000010184d00", wuaTitleId(Fixture(storedWua("0000000000000000_v0/code/app.xml" to twice), "x.wua")))
    }

    @Test fun tooManyFoldersToReadNamesNone() {
        val titles = (0 until 9).map { "0000000000000000_v$it/code/app.xml" to appXml("0005000E10184D00") }
        val game = "000500001f00d000_v0/code/app.xml" to appXml("000500001F00D000")
        assertNull(wuaTitleId(Fixture(storedWua(game, *titles.toTypedArray()), "x.wua")))
        assertEquals("000500001f00d000", wuaTitleId(Fixture(storedWua(game, *titles.drop(1).toTypedArray()), "x.wua")))
    }

    private fun appXml(titleId: String): ByteArray = """
        |<?xml version="1.0" encoding="utf-8"?>
        |<app type="complex" access="777">
        |  <title_id type="hexBinary" length="8">$titleId</title_id>
        |  <title_version type="hexBinary" length="2">0011</title_version>
        |</app>
        |""".trimMargin().toByteArray()

    private companion object {
        const val BLOCK = 65_536
        val GAME_ID = Regex("00050000[0-9a-f]{8}")

        fun section(wua: ByteArray, index: Int): Pair<Long, Long> {
            val footer = ByteBuffer.wrap(wua, wua.size - 144, 144).slice()
            return footer.getLong(index * 16) to footer.getLong(index * 16 + 8)
        }

        fun dataSize(wua: ByteArray): Long = section(wua, 0).second

        /** The compressed size of [block], from its offset record. */
        fun compressedSize(wua: ByteArray, block: Int): Int {
            val records = section(wua, 1).first.toInt() + block / 16 * 40
            return (ByteBuffer.wrap(wua).getShort(records + 8 + block % 16 * 2).toInt() and 0xFFFF) + 1
        }

        fun put16(bytes: ByteArray, at: Int, value: Int) {
            ByteBuffer.wrap(bytes).putShort(at, value.toShort())
        }

        /**
         * A `.wua` laid out as ZArchive writes one, from paths to file bytes in data order, with
         * every block stored rather than compressed, as ZArchive does when compressing doesn't help.
         */
        /**
         * [farFile], when given, is placed 4 GiB further on: its entry's last word holds 1 in the offset's
         * high half (the low 16 bits, as zarchivecommon.h has it) and 0 in the size's. Offset records reach
         * that far, each past the data pointing back at its start.
         */
        fun storedWua(vararg files: Pair<String, ByteArray>, farFile: String? = null, compress: Boolean = false): ByteArray {
            class Node(val name: String, val bytes: ByteArray? = null) {
                val children = LinkedHashMap<String, Node>()
                var offset = 0L
                var path = ""
            }
            val root = Node("")
            val data = ByteArrayOutputStream()
            for ((path, bytes) in files) {
                val parts = path.split('/')
                var folder = root
                for (part in parts.dropLast(1)) folder = folder.children.getOrPut(part) { Node(part) }
                folder.children[parts.last()] = Node(parts.last(), bytes).also { it.offset = data.size().toLong(); it.path = path }
                data.write(bytes)
            }
            data.write(ByteArray((BLOCK - data.size() % BLOCK) % BLOCK))
            // Breadth first, so each folder's children lie together.
            val order = mutableListOf(root)
            var next = 0
            while (next < order.size) order += order[next++].children.values
            val names = ByteArrayOutputStream()
            val tree = ByteBuffer.allocate(order.size * 16)
            var firstChild = 1
            for (node in order) {
                val nameOffset = if (node === root) 0x7FFFFFFF else names.size().also {
                    names.write(node.name.length)
                    names.write(node.name.toByteArray())
                }
                val file = node.bytes
                if (file != null) {
                    tree.putInt(nameOffset or Int.MIN_VALUE).putInt(node.offset.toInt()).putInt(file.size).putInt(if (node.path == farFile) 1 else 0)
                } else {
                    tree.putInt(nameOffset).putInt(firstChild).putInt(node.children.size).putInt(0)
                    firstChild += node.children.size
                }
            }
            val blocks = data.size() / BLOCK
            // As ZArchiveWriter: each 64 KiB block, the zero-padded last one too, compressed unless that doesn't save a byte.
            val raw = data.toByteArray()
            val stored = (0 until blocks).map { raw.copyOfRange(it * BLOCK, (it + 1) * BLOCK) }
                .map { block -> if (compress) com.github.luben.zstd.Zstd.compress(block, 6).takeIf { it.size < BLOCK } ?: block else block }
            val dataRecords = (blocks + 15) / 16
            // 4 GiB on is block 65,536, in record 4,096.
            val recordCount = if (farFile != null) maxOf(dataRecords, (1L shl 32).div(BLOCK).toInt() / 16 + 1) else dataRecords
            val records = ByteBuffer.allocate(recordCount * 40)
            for (record in 0 until recordCount) {
                records.putLong(if (record < dataRecords) stored.take(record * 16).sumOf { it.size.toLong() } else 0L)
                repeat(16) { records.putShort(((stored.getOrNull(record * 16 + it)?.size ?: BLOCK) - 1).toShort()) }
            }
            val sections = listOf(stored.fold(ByteArray(0)) { all, block -> all + block }, records.array(), names.toByteArray(), tree.array())
            val out = ByteArrayOutputStream()
            val footer = ByteBuffer.allocate(144)
            for (section in sections) {
                footer.putLong(out.size().toLong()).putLong(section.size.toLong())
                out.write(section)
            }
            repeat(2) { footer.putLong(out.size().toLong()).putLong(0) }
            footer.put(ByteArray(32)).putLong(out.size() + 144L).putInt(0x61bf3a01).putInt(0x169f52d6)
            out.write(footer.array())
            return out.toByteArray()
        }
    }
}
