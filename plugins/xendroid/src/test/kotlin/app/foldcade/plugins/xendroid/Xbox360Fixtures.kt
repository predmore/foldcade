package app.foldcade.plugins.xendroid

import app.foldcade.api.plugin.GameFileReader
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Synthetic Xbox 360-shaped files. No retail data: title ids use the made-up prefix 0x4643 ("FC"). */
internal object Xbox360Fixtures {
    const val SECTOR = 2048

    /** A XEX2 with one optional header, the execution info at [execOffset], and [titleId] in it. */
    fun xex(titleId: Int, execOffset: Int = 0x100, size: Int = 0x400): ByteArray {
        val bytes = ByteArray(size)
        val head = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        head.put("XEX2".toByteArray()).putInt(0).putInt(0x2000).putInt(0).putInt(0x200).putInt(1)
        head.putInt(0x00040006).putInt(execOffset)
        ByteBuffer.wrap(bytes, execOffset + 0x0C, 4).order(ByteOrder.BIG_ENDIAN).putInt(titleId)
        return bytes
    }

    /** An STFS package header with [magic], [contentType], [titleId] and a UTF-16BE [display] name. */
    fun stfs(titleId: Int, display: String = "", magic: String = "LIVE", contentType: Int = 0x7000, size: Int = 0xB000): ByteArray {
        val bytes = ByteArray(size)
        magic.toByteArray(Charsets.US_ASCII).copyInto(bytes)
        ByteBuffer.wrap(bytes, 0x344, 4).putInt(contentType)
        ByteBuffer.wrap(bytes, 0x360, 4).putInt(titleId)
        display.toByteArray(Charsets.UTF_16BE).take(0x7E).toByteArray().copyInto(bytes, 0x411)
        return bytes
    }

    /**
     * A missing child, as the images Xendroid+ plays write it: its reader (Xenia's) follows any
     * non-zero link, and on the Thor it couldn't find default.xex behind a 0xFFFF one. Foldcade
     * also takes 0xFFFF as none, see aMissingChildMayAlsoBeFfff.
     */
    const val NO_CHILD = 0

    class Entry(val name: String, val sector: Int, val size: Int, val left: Int = NO_CHILD, val right: Int = NO_CHILD, val attributes: Int = 0x20)

    /**
     * An XDVDFS image whose game partition starts at [base], with root entries at the
     * byte offsets given by their order in [entries]: each is placed at the next 4-byte
     * boundary. `default.xex` is written at [xexSector] when [xex] is given.
     */
    fun xiso(
        titleId: Int,
        base: Int = 0,
        entries: List<Entry>? = null,
        xex: ByteArray? = xex(titleId),
        rootSector: Int = 33,
        xexSector: Int = 34,
        sectors: Int = 40,
    ): ByteArray {
        val image = ByteArray(base + SECTOR * sectors)
        val volume = base + 32 * SECTOR
        "MICROSOFT*XBOX*MEDIA".toByteArray().copyInto(image, volume)
        ByteBuffer.wrap(image, volume + 20, 8).order(ByteOrder.LITTLE_ENDIAN).putInt(rootSector).putInt(SECTOR)
        val root = base + rootSector * SECTOR
        image.fill(0xFF.toByte(), root, root + SECTOR)
        var at = root
        for (entry in entries ?: listOf(Entry("default.xex", xexSector, xex?.size ?: 0))) {
            val name = entry.name.toByteArray(Charsets.ISO_8859_1)
            ByteBuffer.wrap(image, at, 14).order(ByteOrder.LITTLE_ENDIAN)
                .putShort(entry.left.toShort()).putShort(entry.right.toShort())
                .putInt(entry.sector).putInt(entry.size).put(entry.attributes.toByte()).put(name.size.toByte())
            name.copyInto(image, at + 14)
            at += (14 + name.size + 3) / 4 * 4
        }
        xex?.copyInto(image, base + xexSector * SECTOR)
        return image
    }
}

/** Reads [bytes] as the game file, as the shell's reader does: fewer bytes at the end, none past it. */
internal class BytesReader(private val bytes: ByteArray, override val fileName: String? = null) : GameFileReader {
    val reads = mutableListOf<Pair<Long, Int>>()

    override fun read(offset: Long, length: Int): ByteArray? {
        reads += offset to length
        if (offset < 0 || offset > bytes.size) return null
        return bytes.copyOfRange(offset.toInt(), minOf(bytes.size.toLong(), offset + length).toInt())
    }
}

/**
 * A sparse file: [parts] at their offsets, zeros elsewhere, [size] long. For a disc image
 * whose partition starts hundreds of megabytes in.
 */
internal class SparseReader(private val size: Long, private val parts: Map<Long, ByteArray>) : GameFileReader {
    override fun read(offset: Long, length: Int): ByteArray? {
        if (offset < 0 || offset > size) return null
        val out = ByteArray(minOf(size - offset, length.toLong()).toInt())
        for ((start, part) in parts) {
            val from = maxOf(start, offset)
            val to = minOf(start + part.size, offset + out.size)
            if (from < to) part.copyInto(out, (from - offset).toInt(), (from - start).toInt(), (to - start).toInt())
        }
        return out
    }
}
