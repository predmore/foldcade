package app.foldcade.plugins.fractal

import java.security.MessageDigest
import java.util.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The fixtures are made-up text: XML-like lines, word salad, short random runs and long
 * repeats, compressed with the zstd 1.5.7 command-line tool. `text-*` are 64 KiB, the size
 * of a `.wua` block, at levels 1, 6 (ZArchive's) and 19, with no checksum. `long-*` are
 * 150,000 bytes, so several blocks share tables and repeat offsets: one at `--ultra -22`
 * with a checksum, one at level 3 with no content size, which takes a window descriptor.
 */
class ZstdTest {
    private fun load(name: String): ByteArray =
        checkNotNull(ZstdTest::class.java.getResourceAsStream("/zstd/$name")) { name }.use { it.readBytes() }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private val fixtures = mapOf(
        "text-level1.zst" to (65_536 to TEXT),
        "text-level6.zst" to (65_536 to TEXT),
        "text-level19.zst" to (65_536 to TEXT),
        "long-ultra22-checksum.zst" to (150_000 to LONG),
        "long-level3-no-size.zst" to (150_000 to LONG),
    )

    @Test fun framesFromTheReferenceToolDecodeExactly() {
        for ((name, expected) in fixtures) {
            val (size, hash) = expected
            val out = Zstd.decompress(load(name), size)
            assertNotNull(name, out)
            assertEquals(name, hash, sha256(out!!))
        }
    }

    @Test fun theWrongSizeDecodesToNothing() {
        for ((name, expected) in fixtures) {
            val src = load(name)
            assertNull(name, Zstd.decompress(src, expected.first - 1))
            assertNull(name, Zstd.decompress(src, expected.first + 1))
        }
        assertNull(Zstd.decompress(load("text-level6.zst"), -1))
    }

    @Test fun storedAndRepeatedBlocks() {
        // One stored block: single segment, a one-byte content size, then "hello".
        assertArrayEquals("hello".toByteArray(), Zstd.decompress(frame(0x20, 5) + block(last = true, type = 0, 5) + "hello".toByteArray(), 5))
        // One repeated byte.
        assertArrayEquals("xxxxxx".toByteArray(), Zstd.decompress(frame(0x20, 6) + block(last = true, type = 1, 6) + "x".toByteArray(), 6))
        // Both, with a window descriptor instead of a content size, and a checksum after.
        val both = frame(0x04, 0) + block(last = false, type = 0, 2) + "ab".toByteArray() +
            block(last = true, type = 1, 3) + "c".toByteArray() + ByteArray(4)
        assertArrayEquals("abccc".toByteArray(), Zstd.decompress(both, 5))
    }

    @Test fun framesItCantReadForCertainDecodeToNothing() {
        val hello = frame(0x20, 5) + block(last = true, type = 0, 5) + "hello".toByteArray()
        // A dictionary.
        assertNull(Zstd.decompress(byteArrayOf(0x28, 0xB5.toByte(), 0x2F, 0xFD.toByte(), 0x21, 0x01, 5) + hello.copyOfRange(6, hello.size), 5))
        // The reserved bit, the reserved block type, the wrong magic.
        assertNull(Zstd.decompress(hello.copyOf().also { it[4] = 0x28 }, 5))
        assertNull(Zstd.decompress(frame(0x20, 5) + block(last = true, type = 3, 5) + "hello".toByteArray(), 5))
        assertNull(Zstd.decompress(hello.copyOf().also { it[0] = 0x29 }, 5))
        // Cut short, or with bytes after the frame.
        assertNull(Zstd.decompress(hello.copyOf(hello.size - 1), 5))
        assertNull(Zstd.decompress(hello + ByteArray(1), 5))
        // A stored block that runs past the content size.
        assertNull(Zstd.decompress(frame(0x00, 0) + block(last = true, type = 0, 5) + "hello".toByteArray(), 4))
        assertNull(Zstd.decompress(ByteArray(0), 0))
    }

    @Test fun aDamagedFrameDecodesToNothingOrToItsSizeAndNeverThrows() {
        val random = Random(26)
        for ((name, expected) in fixtures.filterKeys { it.startsWith("text") }) {
            val src = load(name)
            repeat(1500) {
                val damaged = when (random.nextInt(3)) {
                    0 -> src.copyOf().also { it[random.nextInt(it.size)] = random.nextInt(256).toByte() }
                    1 -> src.copyOf().also { repeat(8) { _ -> it[random.nextInt(it.size)] = random.nextInt(256).toByte() } }
                    else -> src.copyOf(random.nextInt(src.size))
                }
                val out = Zstd.decompress(damaged, expected.first)
                assertTrue(name, out == null || out.size == expected.first)
            }
        }
    }

    /** A frame header: the magic, [descriptor], then a window descriptor or a one-byte content size. */
    private fun frame(descriptor: Int, sizeOrWindow: Int): ByteArray =
        byteArrayOf(0x28, 0xB5.toByte(), 0x2F, 0xFD.toByte(), descriptor.toByte(), sizeOrWindow.toByte())

    private fun block(last: Boolean, type: Int, size: Int): ByteArray {
        val header = (size shl 3) or (type shl 1) or (if (last) 1 else 0)
        return byteArrayOf(header.toByte(), (header shr 8).toByte(), (header shr 16).toByte())
    }

    private companion object {
        const val TEXT = "0e75e2098b1fe0a47f16026d5676ab921168aa55dfd1b3304b62e88c1746c543"
        const val LONG = "68485f9468b472b5a213e1d1c474f104544447d4f2ea16daa129a32c998f45cf"
    }
}
