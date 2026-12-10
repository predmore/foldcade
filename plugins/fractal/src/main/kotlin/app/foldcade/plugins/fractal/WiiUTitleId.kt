package app.foldcade.plugins.fractal

import app.foldcade.api.plugin.GameFileReader
import com.github.luben.zstd.Zstd
import com.github.luben.zstd.ZstdException
import java.util.Locale

/**
 * The base game's title id in a Wii U `.wua` archive, as 16 lower-case hex digits such as
 * `0005000010101a00`, or null when it can't be read for certain.
 *
 * A `.wua` is a ZArchive: file data in 64 KiB blocks, each Zstandard-compressed or stored,
 * then the blocks' offsets, an uncompressed name table and file tree, and a 144-byte
 * big-endian footer. The footer's magic, version and total size must match, and every
 * section it names must lie inside the file.
 *
 * Each title in the archive is a folder at its root: the game, and often its update
 * (`0005000e…`) and downloadable content (`0005000c…`) beside it. Only a game title
 * (`00050000…`) counts, and there must be exactly one, so an archive of two games, or of
 * an update alone, names none.
 *
 * Cemu's converter names each folder `<title id>_v<version>`, and that name is trusted
 * when it holds a Wii U title id (`0005…`), with nothing decompressed. Some archives name
 * the folder `0000000000000000_v0`, or something else, and Cemu reads the id from the
 * title's `code/app.xml` instead, so for such a folder that is what's read: only the
 * block or two the file lies in are decompressed. A folder with no `code/app.xml` isn't
 * a title and is passed over; one whose file can't be read, or doesn't name a Wii U
 * title id, leaves the archive unread.
 */
fun wuaTitleId(game: GameFileReader): String? = try {
    Wua.open(game).gameTitleId()
} catch (_: UnreadableWua) {
    null
}

private class UnreadableWua : Exception() {
    override fun fillInStackTrace(): Throwable = this
}

private fun need(ok: Boolean) {
    if (!ok) throw UnreadableWua()
}

private class Entry(val isFile: Boolean, val nameField: Long, val word1: Long, val word2: Long, val word3: Long) {
    /** A folder's first child's index in the tree, and how many children it has. */
    val start: Long get() = word1
    val count: Long get() = word2

    /** A file's place in the uncompressed data, and its length. */
    val offset: Long get() = word1 or ((word3 and 0xFFFF) shl 32)
    val size: Long get() = word2 or ((word3 ushr 16) shl 32)
}

private class Wua(
    private val game: GameFileReader,
    private val names: ByteArray,
    private val treeOffset: Long,
    private val treeEntries: Long,
    private val recordsOffset: Long,
    private val records: Long,
    private val dataOffset: Long,
    private val dataSize: Long,
) {
    fun gameTitleId(): String? {
        val root = entries(0, 1).single()
        // The root is a folder with no name.
        need(!root.isFile && name(root) == "")
        need(root.count in 1..MAX_ROOT_ENTRIES)
        val games = HashSet<String>()
        val unnamed = ArrayList<Entry>()
        for (title in entries(root.start, root.count)) {
            if (title.isFile) continue
            val id = TITLE_FOLDER.matchEntire(name(title))?.groupValues?.get(1)?.lowercase(Locale.ROOT)
            if (id != null && id.startsWith(WII_U_TITLE_HIGH)) {
                if (id.startsWith(GAME_TITLE_HIGH)) games += id
            } else {
                unnamed += title
            }
        }
        if (unnamed.size > MAX_UNNAMED_TITLES) return null
        for (title in unnamed) {
            val code = child(title, "code")?.takeIf { !it.isFile } ?: continue
            val appXml = child(code, "app.xml")?.takeIf { it.isFile } ?: continue
            val id = appXmlTitleId(readFile(appXml)) ?: return null
            if (id.startsWith(GAME_TITLE_HIGH)) games += id
        }
        return games.singleOrNull()
    }

    private fun read(offset: Long, length: Int): ByteArray =
        game.read(offset, length)?.takeIf { it.size == length } ?: throw UnreadableWua()

    private fun entries(start: Long, count: Long): List<Entry> {
        need(start >= 0 && count in 0..MAX_FOLDER_ENTRIES && start + count <= treeEntries)
        if (count == 0L) return emptyList()
        val bytes = read(treeOffset + start * ENTRY_BYTES, (count * ENTRY_BYTES).toInt())
        return (0 until count.toInt()).map { index ->
            val at = index * ENTRY_BYTES
            val nameField = u32(bytes, at)
            Entry(nameField and FILE_FLAG != 0L, nameField, u32(bytes, at + 4), u32(bytes, at + 8), u32(bytes, at + 12))
        }
    }

    private fun name(entry: Entry): String = name(names, entry.nameField) ?: throw UnreadableWua()

    /** The child of [folder] called [name], ignoring ASCII case as ZArchive does, or null when there is none. */
    private fun child(folder: Entry, name: String): Entry? =
        entries(folder.start, folder.count).firstOrNull { name(it).equals(name, ignoreCase = true) }

    /** A small file's bytes, decompressing only the blocks it lies in. */
    private fun readFile(file: Entry): ByteArray {
        val size = file.size
        need(size in 1..MAX_XML_BYTES)
        val bytes = ByteArray(size.toInt())
        var done = 0
        while (done < bytes.size) {
            val at = file.offset + done
            val block = block(at / BLOCK_BYTES)
            val from = (at % BLOCK_BYTES).toInt()
            val length = minOf(bytes.size - done, BLOCK_BYTES - from)
            System.arraycopy(block, from, bytes, done, length)
            done += length
        }
        return bytes
    }

    /**
     * Block [index] of the uncompressed data. Each offset record holds the compressed
     * offset of sixteen blocks, then each one's compressed size less one. A block whose
     * compressed size is a whole block is stored; any other is one Zstandard frame.
     */
    private fun block(index: Long): ByteArray {
        val record = index / BLOCKS_PER_RECORD
        val slot = (index % BLOCKS_PER_RECORD).toInt()
        need(record < records)
        val bytes = read(recordsOffset + record * RECORD_BYTES, RECORD_BYTES)
        val base = u64(bytes, 0)
        need(base in 0..dataSize)
        val offset = base + (0 until slot).sumOf { u16(bytes, 8 + it * 2) + 1 }
        val compressed = u16(bytes, 8 + slot * 2).toInt() + 1
        need(offset + compressed <= dataSize)
        val stored = read(dataOffset + offset, compressed)
        if (compressed == BLOCK_BYTES) return stored
        return decompressBlock(stored) ?: throw UnreadableWua()
    }

    companion object {
        fun open(game: GameFileReader): Wua {
            val size = fileSize(game) ?: throw UnreadableWua()
            need(size > FOOTER_BYTES)
            val footer = game.read(size - FOOTER_BYTES, FOOTER_BYTES)?.takeIf { it.size == FOOTER_BYTES } ?: throw UnreadableWua()
            need(u32(footer, 140) == MAGIC && u32(footer, 136) == VERSION_1 && u64(footer, 128) == size)
            val sections = (0 until 6).map { u64(footer, it * 16) to u64(footer, it * 16 + 8) }
            need(sections.none { (offset, length) -> offset < 0 || length < 0 || offset > size - length })
            val (dataOffset, dataSize) = sections[0]
            val (recordsOffset, recordsSize) = sections[1]
            val (namesOffset, namesSize) = sections[2]
            val (treeOffset, treeSize) = sections[3]
            need(namesSize <= MAX_NAME_TABLE_BYTES && treeSize >= ENTRY_BYTES)
            val names = game.read(namesOffset, namesSize.toInt())?.takeIf { it.size.toLong() == namesSize } ?: throw UnreadableWua()
            return Wua(game, names, treeOffset, treeSize / ENTRY_BYTES, recordsOffset, recordsSize / RECORD_BYTES, dataOffset, dataSize)
        }
    }
}

/**
 * A compressed block's 64 KiB, or null when [frame] doesn't decompress to exactly that.
 * zstd-jni runs the reference zstd library, which writes nothing past the buffer it's
 * given, so a damaged frame can't make it produce more than a block. The app supplies
 * zstd-jni's Android library; where it can't load, the block is unreadable like any other.
 */
private fun decompressBlock(frame: ByteArray): ByteArray? = try {
    val block = ByteArray(BLOCK_BYTES)
    val size = Zstd.decompressByteArray(block, 0, block.size, frame, 0, frame.size)
    block.takeIf { size == BLOCK_BYTES.toLong() }
} catch (_: ZstdException) {
    null
} catch (_: LinkageError) {
    null
}

/** The one Wii U title id an `app.xml` names in its `title_id`, or null when it names none, or more than one. */
private fun appXmlTitleId(xml: ByteArray): String? =
    XML_TITLE_ID.findAll(String(xml, Charsets.UTF_8))
        .map { it.groupValues[1].lowercase(Locale.ROOT) }
        .toSet()
        .singleOrNull()
        ?.takeIf { it.startsWith(WII_U_TITLE_HIGH) }

private val XML_TITLE_ID = Regex("""<title_id(?:\s[^>]*)?>\s*([0-9A-Fa-f]{16})\s*</title_id>""")

/** `<16 hex digits>_v<version>`, the folder Cemu's converter names each title in a `.wua`. */
private val TITLE_FOLDER = Regex("""([0-9A-Fa-f]{16})_v[0-9]+""")

/** The high half of a game's title id. An update's is `0005000e`, downloadable content's `0005000c`. */
const val GAME_TITLE_HIGH: String = "00050000"

/** How every Wii U title id starts. */
private const val WII_U_TITLE_HIGH = "0005"

private const val FOOTER_BYTES = 144
private const val ENTRY_BYTES = 16
private const val RECORD_BYTES = 40
private const val BLOCKS_PER_RECORD = 16
private const val BLOCK_BYTES = 64 * 1024
private const val MAGIC = 0x169f52d6L
private const val VERSION_1 = 0x61bf3a01L
private const val FILE_FLAG = 0x80000000L
/** A disc's titles, updates and add-ons are a handful of folders; anything far past that isn't one. */
private const val MAX_ROOT_ENTRIES = 4096L
/** A title folder or its `code` folder holds a handful of entries; this is far past that. */
private const val MAX_FOLDER_ENTRIES = 4096L
/** A disc holds a game, its update and add-ons; past this, an archive isn't one worth decompressing for. */
private const val MAX_UNNAMED_TITLES = 8
/** An `app.xml` is under a kilobyte; one block is far past that. */
private const val MAX_XML_BYTES = 64L * 1024
/** Every file name in a game, which is tens of thousands of short names at most. */
private const val MAX_NAME_TABLE_BYTES = 16L * 1024 * 1024
/** Larger than any Wii U disc image or archive. */
private const val MAX_FILE_BYTES = 1L shl 40

/**
 * The name at [field]'s offset in the name table: a one-byte length, then the bytes. The
 * root's offset is all ones, for no name. A name whose length takes two bytes is longer
 * than any title folder's, and one that isn't printable ASCII isn't a title folder's
 * either: both read as [OTHER_NAME]. Null when the offset or length runs past the table.
 */
private fun name(table: ByteArray, field: Long): String? {
    val offset = field and 0x7FFFFFFFL
    if (offset == 0x7FFFFFFFL) return ""
    if (offset >= table.size) return null
    val at = offset.toInt()
    val length = table[at].toInt() and 0xFF
    if (length and 0x80 != 0) return OTHER_NAME
    if (at + 1 + length > table.size) return null
    val bytes = table.copyOfRange(at + 1, at + 1 + length)
    if (bytes.any { it < 0x20 || it > 0x7E }) return OTHER_NAME
    return String(bytes, Charsets.US_ASCII)
}

/** A name that can't be a title folder's. */
private const val OTHER_NAME = "\u0000"

/**
 * The file's length, found from where reads stop returning bytes: [GameFileReader.read]
 * returns fewer bytes at the end of the file and none past it. Null when a read fails.
 */
internal fun fileSize(game: GameFileReader): Long? {
    fun has(offset: Long): Boolean? = game.read(offset, 1)?.isNotEmpty()
    if (has(0) != true) return null
    var low = 0L // a byte exists here
    var high = 1L shl 20
    while (true) {
        when (has(high - 1)) {
            null -> return null
            true -> { low = high - 1; high = high shl 1 }
            false -> break
        }
        if (high > MAX_FILE_BYTES) return null
    }
    // The last byte is at or after low, and before high - 1.
    var end = high - 1
    while (end - low > 1) {
        val middle = low + (end - low) / 2
        when (has(middle)) {
            null -> return null
            true -> low = middle
            false -> end = middle
        }
    }
    return low + 1
}

private fun u32(bytes: ByteArray, at: Int): Long =
    (0 until 4).fold(0L) { value, index -> (value shl 8) or (bytes[at + index].toLong() and 0xFF) }

private fun u16(bytes: ByteArray, at: Int): Long =
    ((bytes[at].toLong() and 0xFF) shl 8) or (bytes[at + 1].toLong() and 0xFF)

private fun u64(bytes: ByteArray, at: Int): Long =
    (0 until 8).fold(0L) { value, index -> (value shl 8) or (bytes[at + index].toLong() and 0xFF) }
