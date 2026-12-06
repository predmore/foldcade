package app.foldcade.plugins.xendroid

import app.foldcade.api.plugin.SaveFolderAccess
import java.util.Locale

internal sealed interface SaveConfig {
    data class Profile(val xuid: String) : SaveConfig
    data object Remapped : SaveConfig
    data object NoProfile : SaveConfig
    data object Unreadable : SaveConfig
}

internal fun readSaveConfig(folder: SaveFolderAccess): SaveConfig {
    val text = folder.read(XendroidPlayer.CONFIG, 64 * 1024)?.toString(Charsets.UTF_8) ?: return SaveConfig.Unreadable
    if ('\uFFFD' in text || '\u0000' in text) return SaveConfig.Unreadable
    var section: String? = null
    val seen = mutableSetOf<String>()
    var contentRoot: String? = null
    var storageRoot: String? = null
    var xuid: String? = null
    for (raw in text.removePrefix("\uFEFF").lineSequence()) {
        val line = raw.trim()
        if (line.isEmpty() || line.startsWith('#')) continue
        // The emulator writes single-line strings. Multiline values can hide apparent keys and tables.
        val assignment = line.substringBefore('=')
        val value = line.substringAfter('=', "").trimStart()
        if (value.startsWith("\"\"\"") || value.startsWith("'''")) return SaveConfig.Unreadable
        if (line.startsWith('[')) {
            section = table.matchEntire(line)?.groupValues?.get(1) ?: return SaveConfig.Unreadable
            if (!seen.add(section)) return SaveConfig.Unreadable
        } else {
            val key = assignment.trim().removeSurrounding("\"").removeSurrounding("'")
            when (section to key) {
                "Storage" to "content_root" -> {
                    if (contentRoot != null) return SaveConfig.Unreadable
                    contentRoot = stringValue(value) ?: return SaveConfig.Unreadable
                }
                "Storage" to "storage_root" -> {
                    if (storageRoot != null) return SaveConfig.Unreadable
                    storageRoot = stringValue(value) ?: return SaveConfig.Unreadable
                }
                "Profiles" to "logged_profile_slot_0_xuid" -> {
                    if (xuid != null) return SaveConfig.Unreadable
                    xuid = stringValue(value) ?: return SaveConfig.Unreadable
                }
            }
        }
    }
    if (contentRoot == null) return SaveConfig.Unreadable
    if (contentRoot.isNotEmpty() || !storageRoot.isNullOrEmpty()) return SaveConfig.Remapped
    val profile = xuid?.takeIf { profileId.matches(it) && it.any { char -> char != '0' } } ?: return SaveConfig.NoProfile
    return SaveConfig.Profile(profile.uppercase(Locale.ROOT))
}

private val table = Regex("""\[\s*([A-Za-z0-9_-]+)\s*]\s*(?:#.*)?""")
private val literal = Regex("""'([^']*)'\s*(?:#.*)?""")
private val basic = Regex(""""((?:[^"\\]|\\.)*)"\s*(?:#.*)?""")
private val profileId = Regex("[0-9A-Fa-f]{16}")

/** Escaped paths remain nonempty. Escaped profile IDs are outside the emulator's output. */
private fun stringValue(value: String): String? =
    (literal.matchEntire(value) ?: basic.matchEntire(value))?.groupValues?.get(1)
