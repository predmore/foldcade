package app.foldcade.plugins.xendroid

import app.foldcade.api.plugin.GameFileReader
import java.util.Locale

/** A title ID from a game header, independent of the name a library gives the file. */
internal fun xbox360TitleId(game: GameFileReader): String? {
    if (game.fileName?.endsWith(".zar", ignoreCase = true) == true) return null
    return when (game.readExact(0, 4)?.toString(Charsets.US_ASCII)) {
        "XEX2" -> xexTitleId(game)
        "CON ", "LIVE", "PIRS" -> packageTitleId(game)
        null -> null
        else -> discTitleId(game)
    }
}

private fun xexTitleId(game: GameFileReader, start: Long = 0, size: Long = Long.MAX_VALUE): String? {
    if (size < 0x18) return null
    val header = game.readExact(start, 0x18) ?: return null
    if (header.copyOfRange(0, 4).toString(Charsets.US_ASCII) != "XEX2") return null
    val count = header.u32be(0x14)
    if (count !in 1..4096) return null
    val tableSize = count.toInt() * 8
    val tableEnd = 0x18L + tableSize
    if (tableEnd > size) return null
    val entries = game.readExact(start + 0x18, tableSize) ?: return null
    var offset: Long? = null
    for (entry in entries.indices step 8) {
        if (entries.u32be(entry) != 0x00040006L) continue
        if (offset != null) return null
        offset = entries.u32be(entry + 4)
    }
    if (offset == null || offset < tableEnd || offset > size - 0x10) return null
    return game.readExact(start + offset + 0x0C, 4)?.u32be(0)?.titleId()
}

private fun packageTitleId(game: GameFileReader): String? {
    val metadata = game.readExact(0x344, 0x20) ?: return null
    return when (metadata.u32be(0)) {
        0x00007000L, 0x000D0000L -> metadata.u32be(0x1C).titleId()
        else -> null
    }
}

private val partitions = longArrayOf(0, 0x0FD90000, 0x02080000, 0x18300000)
private const val SECTOR = 2048L
private const val ENTRY_HEADER = 14
private const val DISC_MAGIC = "MICROSOFT*XBOX*MEDIA"

private fun discTitleId(game: GameFileReader): String? =
    partitions.firstNotNullOfOrNull { base ->
        val volume = game.readExact(base + 0x10000, 0x1C) ?: return@firstNotNullOfOrNull null
        if (volume.copyOfRange(0, DISC_MAGIC.length).toString(Charsets.US_ASCII) != DISC_MAGIC) return@firstNotNullOfOrNull null
        val sector = volume.u32le(0x14)
        val size = volume.u32le(0x18)
        if (sector == 0L) return@firstNotNullOfOrNull null
        rootTitleId(game, base, base + sector * SECTOR, size)
    }

/** Trace the root directory's search tree. Child indexes are in 4-byte units from its start. */
private fun rootTitleId(game: GameFileReader, base: Long, root: Long, size: Long): String? {
    var offset = 0L
    var cachedSector = -1L
    var directory = ByteArray(0)
    val visited = mutableSetOf<Long>()
    repeat(128) {
        if (offset > size - ENTRY_HEADER || !visited.add(offset)) return null
        val sector = offset / SECTOR * SECTOR
        if (sector != cachedSector) {
            directory = game.readExact(root + sector, minOf(SECTOR, size - sector).toInt()) ?: return null
            cachedSector = sector
        }
        val at = (offset - sector).toInt()
        if (at > directory.size - ENTRY_HEADER) return null
        val left = directory.u16le(at)
        val right = directory.u16le(at + 2)
        if (left == 0xFFFF || right == 0xFFFF) return null
        val length = directory.unsigned(at + 13)
        if (length == 0 || length > directory.size - at - ENTRY_HEADER) return null
        val name = String(directory, at + ENTRY_HEADER, length, Charsets.ISO_8859_1)
        val comparison = "default.xex".compareTo(name, ignoreCase = true)
        if (comparison == 0) {
            val fileSector = directory.u32le(at + 4)
            if (directory.unsigned(at + 12) and 0x10 != 0 || fileSector == 0L) return null
            return xexTitleId(game, base + fileSector * SECTOR, directory.u32le(at + 8))
        }
        val child = if (comparison < 0) left else right
        if (child == 0) return null
        offset = child * 4L
    }
    return null
}

private fun GameFileReader.readExact(offset: Long, length: Int): ByteArray? =
    read(offset, length)?.takeIf { it.size == length }

private fun ByteArray.unsigned(at: Int): Int = this[at].toInt() and 0xFF
private fun ByteArray.u16le(at: Int): Int = unsigned(at) or (unsigned(at + 1) shl 8)
private fun ByteArray.u32le(at: Int): Long = u16le(at).toLong() or (u16le(at + 2).toLong() shl 16)
private fun ByteArray.u32be(at: Int): Long =
    (unsigned(at).toLong() shl 24) or (unsigned(at + 1).toLong() shl 16) or
        (unsigned(at + 2).toLong() shl 8) or unsigned(at + 3).toLong()

private fun Long.titleId(): String? =
    takeUnless { it == 0L || it == 0xFFFFFFFFL }?.toString(16)?.uppercase(Locale.ROOT)?.padStart(8, '0')
