package app.foldcade.plugins.xendroid

import app.foldcade.api.plugin.GameFileReader
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException

/**
 * The game's title id as 8 upper-case hex digits, read from the game itself, or null when
 * it can't be read. Xendroid+ keeps a game's saves under this id, so a wrong one would put
 * them in another game's folder: anything that isn't plainly one of these layouts is null.
 *
 * - A XEX2 executable (`default.xex` of an extracted game): the title id in its execution info.
 * - An STFS package (`CON `, `LIVE` or `PIRS`) of a Games on Demand or arcade game: the title id in its header.
 * - An XGD disc image: `default.xex` in the root of its XDVDFS game partition, read as above.
 * - A `.zar` is compressed, so nothing in it is read.
 *
 * Every read is bounded and every offset checked. A reader that fails or throws is null.
 */
internal fun xbox360TitleId(game: GameFileReader): String? = try {
    if (game.fileName?.endsWith(".zar", ignoreCase = true) == true) null
    else when (game.readExact(0, 4)?.toString(Charsets.US_ASCII)) {
        "XEX2" -> xexTitleId(game, 0, Long.MAX_VALUE)
        "CON ", "LIVE", "PIRS" -> packageTitleId(game)
        null -> null
        else -> discTitleId(game)
    }
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
} catch (_: OutOfMemoryError) {
    null
}

/** XEX2: header count at 0x14, then (key, value) pairs from 0x18. */
private const val XEX_HEADERS = 0x18
private const val XEX_MAX_HEADERS = 4096

/** The execution info header. Its value is the file offset of a struct whose title id is at +0x0C. */
private const val XEX_EXECUTION_INFO = 0x00040006L
private const val EXECUTION_INFO_TITLE_ID = 0x0C

/** The title id of the XEX2 that starts at [start] and is [size] bytes long. */
private fun xexTitleId(game: GameFileReader, start: Long, size: Long): String? {
    if (size < XEX_HEADERS) return null
    val header = game.readExact(start, XEX_HEADERS) ?: return null
    if (header.copyOfRange(0, 4).toString(Charsets.US_ASCII) != "XEX2") return null
    val count = header.u32be(0x14)
    if (count !in 1L..XEX_MAX_HEADERS) return null
    val tableEnd = XEX_HEADERS + count * 8
    if (tableEnd > size) return null
    val entries = game.readExact(start + XEX_HEADERS, (count * 8).toInt()) ?: return null
    var offset: Long? = null
    for (entry in entries.indices step 8) {
        if (entries.u32be(entry) != XEX_EXECUTION_INFO) continue
        // Two answers is no answer.
        if (offset != null) return null
        offset = entries.u32be(entry + 4)
    }
    if (offset == null || offset < tableEnd || offset > size - (EXECUTION_INFO_TITLE_ID + 4)) return null
    return game.readExact(start + offset + EXECUTION_INFO_TITLE_ID, 4)?.u32be(0)?.titleId()
}

/** STFS metadata: content type at 0x344 and title id at 0x360. */
private const val STFS_CONTENT_TYPE = 0x344L
private const val STFS_TITLE_ID = 0x360 - 0x344

private fun packageTitleId(game: GameFileReader): String? {
    val metadata = game.readExact(STFS_CONTENT_TYPE, STFS_TITLE_ID + 4) ?: return null
    return when (metadata.u32be(0)) {
        GAMES_ON_DEMAND, ARCADE_TITLE -> metadata.u32be(STFS_TITLE_ID).titleId()
        else -> null
    }
}

private const val GAMES_ON_DEMAND = 0x00007000L
private const val ARCADE_TITLE = 0x000D0000L

/**
 * Where a disc image's game partition may start, in bytes: the ones Xenia tries (a rebuilt
 * image, two offsets some dump tools leave, XGD3 and XGD2), then an original Xbox XGD1 disc's.
 */
private val partitions = listOf<Long>(0, 0xFB20, 0x20600, 0x02080000, 0x0FD90000, 0x18300000)
private const val SECTOR = 2048L

/** The XDVDFS volume descriptor is sector 32 of the partition: magic, root sector and root size. */
private const val VOLUME_DESCRIPTOR = 32 * SECTOR
private const val DISC_MAGIC = "MICROSOFT*XBOX*MEDIA"

/** A directory entry: left and right child (u16, in 4-byte units), sector, size, attributes, name length, name. */
private const val ENTRY_HEADER = 14
private const val NO_CHILD = 0xFFFF
private const val DIRECTORY_ATTRIBUTE = 0x10

/** A game's root directory takes a sector or two. A larger one is not read. */
private const val MAX_ROOT_BYTES = 256 * 1024

/** More entries than a root directory this size can hold is a loop or garbage. */
private const val MAX_ENTRIES = MAX_ROOT_BYTES / 16

private fun discTitleId(game: GameFileReader): String? =
    partitions.firstNotNullOfOrNull { base ->
        val volume = game.readExact(base + VOLUME_DESCRIPTOR, DISC_MAGIC.length + 8) ?: return@firstNotNullOfOrNull null
        if (volume.copyOfRange(0, DISC_MAGIC.length).toString(Charsets.US_ASCII) != DISC_MAGIC) return@firstNotNullOfOrNull null
        val sector = volume.u32le(DISC_MAGIC.length)
        val size = volume.u32le(DISC_MAGIC.length + 4)
        if (sector == 0L || size !in ENTRY_HEADER.toLong()..MAX_ROOT_BYTES) return@firstNotNullOfOrNull null
        val root = game.readExact(base + sector * SECTOR, size.toInt()) ?: return@firstNotNullOfOrNull null
        rootTitleId(game, base, root)
    }

/**
 * The title id of `default.xex` in the root directory [root]. Every entry of its search tree is
 * visited, left and right, as Xenia lists a directory, so the order names sort in doesn't matter.
 * A loop, an entry that runs off the directory, or two `default.xex` is no answer.
 */
private fun rootTitleId(game: GameFileReader, base: Long, root: ByteArray): String? {
    val pending = ArrayDeque(listOf(0))
    val visited = HashSet<Int>()
    var found: Int? = null
    while (pending.isNotEmpty()) {
        val at = pending.removeLast()
        if (!visited.add(at) || visited.size > MAX_ENTRIES) return null
        if (at > root.size - ENTRY_HEADER) return null
        val left = root.u16le(at)
        val right = root.u16le(at + 2)
        val length = root.unsigned(at + 13)
        if (length == 0 || length > root.size - at - ENTRY_HEADER) return null
        val name = String(root, at + ENTRY_HEADER, length, Charsets.ISO_8859_1)
        if (name.equals("default.xex", ignoreCase = true)) {
            if (found != null) return null
            found = at
        }
        // A missing child is 0 in the images Xendroid+ plays (its reader follows any other link).
        // 0xFFFF, the padding value, is taken as none too, so a tool that writes it still reads.
        // Only entries reached through the tree are read, so a sector's padding never is.
        if (left != 0 && left != NO_CHILD) pending.addLast(left * 4)
        if (right != 0 && right != NO_CHILD) pending.addLast(right * 4)
    }
    val entry = found ?: return null
    val fileSector = root.u32le(entry + 4)
    if (root.unsigned(entry + 12) and DIRECTORY_ATTRIBUTE != 0 || fileSector == 0L) return null
    return xexTitleId(game, base + fileSector * SECTOR, root.u32le(entry + 8))
}

private fun GameFileReader.readExact(offset: Long, length: Int): ByteArray? =
    read(offset, length)?.takeIf { it.size == length }

private fun ByteArray.unsigned(at: Int): Int = this[at].toInt() and 0xFF
private fun ByteArray.u16le(at: Int): Int = unsigned(at) or (unsigned(at + 1) shl 8)
private fun ByteArray.u32le(at: Int): Long = u16le(at).toLong() or (u16le(at + 2).toLong() shl 16)
private fun ByteArray.u32be(at: Int): Long =
    (unsigned(at).toLong() shl 24) or (unsigned(at + 1).toLong() shl 16) or
        (unsigned(at + 2).toLong() shl 8) or unsigned(at + 3).toLong()

/** 00000000 and FFFFFFFF are no title. */
private fun Long.titleId(): String? =
    takeUnless { it == 0L || it == 0xFFFFFFFFL }?.toString(16)?.uppercase(Locale.ROOT)?.padStart(8, '0')
