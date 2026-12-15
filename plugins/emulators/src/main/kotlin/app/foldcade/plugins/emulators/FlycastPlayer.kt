package app.foldcade.plugins.emulators

import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.GameFileReader
import app.foldcade.api.plugin.SaveDeclaration

/** There is no picker for the live VMU folder. Losing the bridge restores launch-only behavior. */
class FlycastPlayer internal constructor(emulator: Emulator) : EmulatorPlayer(emulator, DREAMCAST) {
    companion object {
        const val ID = "flycast.dreamcast"
        const val PACKAGE = "com.flycast.emulator"
        const val SLOT = "vmu-a1"
        const val CARD_SIZE = 128 * 1024
    }

    @Volatile private var dataFolder: String? = null

    val bridgeLinked get() = dataFolder != null

    fun bindBridge(uri: String?): Boolean {
        if (dataFolder == uri) return false
        dataFolder = uri
        return true
    }

    override fun saveDeclarations(game: Game) = listOfNotNull(dataFolder?.let { SaveDeclaration(SLOT, it) })

    override fun canPlaceSave(slot: String, bytes: ByteArray) = slot == SLOT && bytes.size == CARD_SIZE
}

data class FlycastCard(val product: String, val fileName: String)

private const val INVALID = " /\\:*?|<>\""
private val track = Regex("""(\d+)\s+(\d+)\s+([04])\s+(2048|2352)\s+("[^"]+"|[^"\s]+)\s+(\d+)""")

/** Flycast gdi.cpp, convertSector and getVmuPath. Never guess from a missing or unreadable track. */
fun flycastCard(game: GameFileReader): FlycastCard? {
    val name = game.fileName?.takeIf { it.endsWith(".gdi", ignoreCase = true) } ?: return null
    val bytes = game.read(0, 16384)?.takeIf { it.size < 16384 } ?: return null
    val lines = bytes.decodeToString().lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
    val count = lines.firstOrNull()?.toIntOrNull() ?: return null
    if (count !in 3..99 || lines.size != count + 1) return null
    val tracks = lines.drop(1).mapIndexed { index, line ->
        val fields = track.matchEntire(line)?.groupValues ?: return null
        if (fields[1].toIntOrNull() != index + 1 || fields[6].toIntOrNull() == null) return null
        fields
    }
    val third = tracks[2]
    if (tracks[0][3] != "4" || tracks[1][3] != "0" || third[2].toIntOrNull() != 45000 || third[3] != "4") return null
    val file = third[5].removeSurrounding("\"")
    if (file in setOf(".", "..") || file.any { it == '/' || it == '\\' || it.isISOControl() || it == '\uFFFD' }) return null
    val size = third[4].toInt()
    val sector = game.sibling(file)?.read(third[6].toLong(), size)?.takeIf { it.size == size } ?: return null
    val start = if (size == 2048) 0 else when (sector[15].toInt()) {
        1 -> 16
        2 -> 24
        else -> return null
    }
    if (sector.decodeToString(start, start + 16) != "SEGA SEGAKATANA ") return null
    val product = sector.decodeToString(start + 0x40, start + 0x4a).trimEnd(' ', '\t', '\r', '\n').substringBefore('\u0000')
    if (product.any { it.isISOControl() || it == '\uFFFD' }) return null
    // get_game_save_prefix uses the full ROM filename. The bridge only accepts safe 1–10 byte prefixes.
    val prefix = if (product.isEmpty()) {
        if (name.toByteArray().size > 10 || name.any { it in INVALID || it.isISOControl() }) return null
        name
    } else product.map { if (it in INVALID) '_' else it }.joinToString("")
    return FlycastCard(product, "${prefix}_vmu_save_A1.bin")
}

/** Defaults and per-title overrides follow option.cpp and option.h. VMUPath is global only. */
fun flycastSetup(config: ByteArray?, product: String): String? {
    if (config == null) return "Open Flycast and close it so Foldcade can read its settings."
    val defaults = mutableMapOf<String, String>()
    val overrides = mutableMapOf<String, String>()
    var section = ""
    for (raw in config.decodeToString().lineSequence()) {
        val line = raw.trimStart()
        if (line.startsWith('[') && ']' in line) section = line.substringAfter('[').substringBefore(']')
        else if ('=' in line && !line.startsWith(';')) {
            val key = line.substringBefore('=').trim()
            val value = line.substringAfter('=').removePrefix(" ").removeSurrounding("\"")
            if (section == "config") defaults[key] = value
            if (product.isNotEmpty() && section == product && key.startsWith("config.")) overrides[key.removePrefix("config.")] = value
        }
    }
    fun enabled(key: String, default: Boolean = false) =
        (overrides[key] ?: defaults[key])?.let { it.lowercase() in setOf("yes", "true", "on", "1") } ?: default
    return buildList {
        if (!enabled("PerGameVmu", true)) add("Turn on Per Game VMU A1.")
        if (enabled("UsePhysicalVmuMemory")) add("Turn off Use Physical VMU Storage.")
        if (!defaults["Dreamcast.VMUPath"].isNullOrEmpty()) add("Use the default VMU folder.")
        if (enabled("Dreamcast.AutoLoadState")) add("Turn off Auto Load State.")
    }.joinToString(" ").ifEmpty { null }
}
