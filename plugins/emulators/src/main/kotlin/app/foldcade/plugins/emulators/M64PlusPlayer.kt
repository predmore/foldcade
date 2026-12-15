package app.foldcade.plugins.emulators

import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.GameFileReader
import app.foldcade.api.plugin.SaveDeclaration
import java.security.MessageDigest

/** The emulator chooses the location. There is no independent folder choice in Foldcade. */
class M64PlusPlayer internal constructor(emulator: Emulator) : EmulatorPlayer(emulator, N64) {
    companion object {
        const val AE = "org.mupen64plusae.v3.alpha"
        val extensions = listOf("eep", "sra", "fla", "mpk")

        // The core stores four Controller Paks together and can truncate a small EEPROM.
        fun validSize(slot: String, size: Int) = when (slot) {
            "m64-eep" -> size == 512 || size == 2048
            "m64-sra" -> size == 32 * 1024
            "m64-fla", "m64-mpk" -> size == 128 * 1024
            else -> false
        }
    }

    val packageName = packageNames.single()

    @Volatile var location: M64Location? = null
        private set
    @Volatile var offered = false
        private set

    fun bind(next: M64Location?, available: Boolean): Boolean {
        require(next == null || next.pkg == packageName)
        if (location == next && offered == available) return false
        location = next
        offered = available
        return true
    }

    override fun canPlaceSave(slot: String, bytes: ByteArray) = validSize(slot, bytes.size)

    override fun saveDeclarations(game: Game) = location?.let { root ->
        extensions.map { SaveDeclaration("m64-$it", root.uri) }
    }.orEmpty()
}

data class M64Location(val pkg: String, val uri: String, val prefix: String, val flat: Boolean, val legacyAe: Boolean)

data class M64Rom(val header: String, val country: String, val md5: String, val crc: String) {
    fun directory(legacyAe: Boolean): String {
        val invalid = if (legacyAe) "/" else "/\\*?|<>\":"
        return "${header.filterNot { it in invalid }} ($country) $md5"
    }

    /** rom.c checks MD5, then an unambiguous CRC pair, then the header. */
    fun goodName(database: Sequence<String>): String? {
        var section = ""
        var name: String? = null
        val expectedCrc = crcPair(crc)
        var matchingCrc = false
        var byCrc: String? = null
        var count = 0
        var entries = 0
        fun finish() {
            if (matchingCrc) {
                count++
                byCrc = name
            }
        }
        for (raw in database) {
            val line = raw.trim()
            when {
                line.startsWith('[') -> {
                    finish()
                    section = line.removeSurrounding("[", "]").uppercase()
                    matchingCrc = false
                    name = null
                }
                line.startsWith("GoodName=") -> {
                    entries++
                    name = line.substringAfter('=').trim()
                    if (section == md5) return safeName(name)
                }
                line.startsWith("CRC=") -> matchingCrc = expectedCrc != null && crcPair(line.substringAfter('=')) == expectedCrc
            }
        }
        finish()
        if (entries == 0) return null
        return safeName(if (count == 1) byCrc ?: return null else "$header (unknown rom)")
    }

    private fun safeName(value: String) = value.takeIf { it.isNotBlank() && it.toByteArray().size <= 251 &&
        it.none { c -> c == '/' || c == '\\' || c.isISOControl() || c == '\uFFFD' } }
}

// The catalog omits leading zeroes. The core reads two unsigned hexadecimal words.
private val crcSeparator = Regex("""\s+""")
private fun crcPair(value: String): Pair<UInt, UInt>? {
    val parts = value.trim().split(crcSeparator, limit = 3)
    if (parts.size != 2) return null
    return (parts[0].toUIntOrNull(16) ?: return null) to (parts[1].toUIntOrNull(16) ?: return null)
}

private val countries = mapOf(0 to "Demo", 7 to "Beta", 0x41 to "JU", 0x44 to "G", 0x45 to "U",
    0x46 to "F", 0x49 to "I", 0x4a to "J", 0x4b to "K", 0x51 to "JK", 0x53 to "S",
    0x55 to "A", 0x59 to "A", 0x50 to "E", 0x58 to "E", 0x20 to "E", 0x21 to "E", 0x38 to "E", 0x70 to "E")

/** FileUtil hashes canonical big-endian words, regardless of extension. */
fun m64Rom(file: GameFileReader): M64Rom? {
    val digest = MessageDigest.getInstance("MD5")
    val chunk = 1024 * 1024
    var offset = 0L
    var swap = 0
    lateinit var header: ByteArray
    while (true) {
        val bytes = file.read(offset, chunk) ?: return null
        if (offset == 0L) {
            if (bytes.size < 64) return null
            swap = when (bytes[0].toInt() and 255) {
                0x80 -> 0
                0x37 -> 1
                0x40 -> 3
                else -> return null
            }
        }
        if (bytes.size % 4 != 0 || offset + bytes.size > 256L * chunk) return null
        if (swap != 0) for (i in bytes.indices) {
            val j = i xor swap
            if (i < j) {
                val temp = bytes[i]
                bytes[i] = bytes[j]
                bytes[j] = temp
            }
        }
        if (offset == 0L) {
            header = bytes.copyOf(64)
            if (header.hex(0, 4) != "80371240") return null
        }
        digest.update(bytes)
        offset += bytes.size
        if (bytes.size < chunk) break
    }
    val name = header.decodeToString(32, 52).trim { it <= ' ' }
    if (name.any { it.isISOControl() }) return null
    return M64Rom(name, countries[header[62].toInt()] ?: "Unknown", digest.digest().hex(0, 16),
        header.hex(16, 20) + " " + header.hex(20, 24))
}

private fun ByteArray.hex(start: Int, end: Int) = buildString {
    for (i in start until end) append((this@hex[i].toInt() and 255).toString(16).padStart(2, '0'))
}.uppercase()
