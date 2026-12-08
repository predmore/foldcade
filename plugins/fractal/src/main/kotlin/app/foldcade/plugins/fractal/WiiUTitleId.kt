package app.foldcade.plugins.fractal

import app.foldcade.api.plugin.GameFileReader
import java.util.Locale

/**
 * The base game's title id in a Wii U `.wua` archive, as 16 lower-case hex digits such as
 * `0005000010101a00`, or null when it can't be read for certain.
 *
 * A `.wua` is a ZArchive: compressed file data, then an uncompressed name table and file
 * tree, then a 144-byte big-endian footer. The footer's magic, version and total size
 * must match, and every section it names must lie inside the file. Each title in the
 * archive is a folder at its root named `<title id>_v<version>`, as Cemu's converter
 * writes it: the game, and often its update (`0005000e…`) and downloadable content
 * (`0005000c…`) beside it. Only a game title (`00050000…`) counts, and there must be
 * exactly one, so an archive of two games, or of an update alone, names none.
 *
 * Only the footer, the name table and the root's entries are read, never file data.
 */
fun wuaTitleId(game: GameFileReader): String? {
    val size = fileSize(game) ?: return null
    if (size <= FOOTER_BYTES) return null
    val footer = game.read(size - FOOTER_BYTES, FOOTER_BYTES)?.takeIf { it.size == FOOTER_BYTES } ?: return null
    if (u32(footer, 140) != MAGIC || u32(footer, 136) != VERSION_1 || u64(footer, 128) != size) return null
    val sections = (0 until 6).map { u64(footer, it * 16) to u64(footer, it * 16 + 8) }
    if (sections.any { (offset, length) -> offset < 0 || length < 0 || offset > size - length }) return null
    val (namesOffset, namesSize) = sections[2]
    val (treeOffset, treeSize) = sections[3]
    if (namesSize > MAX_NAME_TABLE_BYTES || treeSize < ENTRY_BYTES) return null
    val names = game.read(namesOffset, namesSize.toInt())?.takeIf { it.size.toLong() == namesSize } ?: return null
    val root = game.read(treeOffset, ENTRY_BYTES)?.takeIf { it.size == ENTRY_BYTES } ?: return null
    // The root is a folder with no name.
    if (u32(root, 0) and FILE_FLAG != 0L || name(names, u32(root, 0)) != "") return null
    val start = u32(root, 4)
    val count = u32(root, 8)
    if (count == 0L || count > MAX_ROOT_ENTRIES || (start + count) * ENTRY_BYTES > treeSize) return null
    val entries = game.read(treeOffset + start * ENTRY_BYTES, (count * ENTRY_BYTES).toInt())
        ?.takeIf { it.size.toLong() == count * ENTRY_BYTES } ?: return null
    val games = HashSet<String>()
    for (index in 0 until count.toInt()) {
        val nameField = u32(entries, index * ENTRY_BYTES)
        if (nameField and FILE_FLAG != 0L) continue
        val title = TITLE_FOLDER.matchEntire(name(names, nameField) ?: return null)?.groupValues?.get(1)?.lowercase(Locale.ROOT) ?: continue
        if (title.startsWith(GAME_TITLE_HIGH)) games += title
    }
    return games.singleOrNull()
}

/** `<16 hex digits>_v<version>`, the folder Cemu's converter names each title in a `.wua`. */
private val TITLE_FOLDER = Regex("""([0-9A-Fa-f]{16})_v[0-9]+""")

/** The high half of a game's title id. An update's is `0005000e`, downloadable content's `0005000c`. */
const val GAME_TITLE_HIGH: String = "00050000"

private const val FOOTER_BYTES = 144
private const val ENTRY_BYTES = 16
private const val MAGIC = 0x169f52d6L
private const val VERSION_1 = 0x61bf3a01L
private const val FILE_FLAG = 0x80000000L
/** A disc's titles, updates and add-ons are a handful of folders; anything far past that isn't one. */
private const val MAX_ROOT_ENTRIES = 4096L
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

private fun u64(bytes: ByteArray, at: Int): Long =
    (0 until 8).fold(0L) { value, index -> (value shl 8) or (bytes[at + index].toLong() and 0xFF) }
