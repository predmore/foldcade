package app.foldcade.plugins.xendroid

import app.foldcade.api.plugin.SaveFolderAccess
import java.util.Locale

/** What Xendroid+'s config says about where a game's saves go. */
internal sealed interface SaveConfig {
    /** Content sits in `content/` of the data folder, and [xuid] is signed in as player 1. */
    data class Profile(val xuid: String) : SaveConfig

    /** `content_root` or `storage_root` points somewhere else, which Foldcade can't follow. */
    data object Remapped : SaveConfig

    /** No profile is signed in as player 1. */
    data object NoProfile : SaveConfig

    /** The config is missing, too large, or not what Xendroid+ writes. */
    data object Unreadable : SaveConfig
}

/** Xenia's config, with every setting and its comment, is tens of kilobytes. */
private const val CONFIG_LIMIT = 512 * 1024

/**
 * Reads only `[Storage] content_root`, `[Storage] storage_root` and
 * `[Profiles] logged_profile_slot_0_xuid` from Xendroid+'s TOML config. A key
 * given twice, a missing `content_root`, or a line that hides what follows is
 * [SaveConfig.Unreadable], never a guess.
 */
internal fun readSaveConfig(folder: SaveFolderAccess): SaveConfig {
    val text = folder.read(XendroidPlayer.CONFIG, CONFIG_LIMIT)?.toString(Charsets.UTF_8) ?: return SaveConfig.Unreadable
    if ('\uFFFD' in text || '\u0000' in text) return SaveConfig.Unreadable
    var section: String? = null
    val seen = HashSet<String>()
    var contentRoot: String? = null
    var storageRoot: String? = null
    var xuid: String? = null
    // Inside a multi-line string, which ends at this delimiter.
    var openString: String? = null
    for (raw in text.removePrefix("\uFEFF").lineSequence()) {
        val line = raw.trim()
        openString?.let { delimiter ->
            if (line.contains(delimiter)) openString = null
            continue
        }
        if (line.isEmpty() || line.startsWith('#')) continue
        if (line.startsWith('[')) {
            section = table.matchEntire(line)?.groupValues?.get(1) ?: return SaveConfig.Unreadable
            if (!seen.add(section)) return SaveConfig.Unreadable
            continue
        }
        if ('=' !in line) continue
        val key = line.substringBefore('=').trim().removeSurrounding("\"").removeSurrounding("'")
        val value = line.substringAfter('=').trim()
        for (delimiter in listOf("\"\"\"", "'''")) {
            // Its other lines are text, not keys or tables. One that closes on its own line is a plain value.
            if (value.startsWith(delimiter) && !value.substring(3).contains(delimiter)) openString = delimiter
        }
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
    if (openString != null || contentRoot == null) return SaveConfig.Unreadable
    // An empty content_root is <storage_root>/content, so a moved storage_root moves the saves too.
    if (contentRoot.isNotEmpty() || !storageRoot.isNullOrEmpty()) return SaveConfig.Remapped
    val profile = xuid?.takeIf { profileId.matches(it) && it.any { char -> char != '0' } } ?: return SaveConfig.NoProfile
    return SaveConfig.Profile(profile.uppercase(Locale.ROOT))
}

/** `[Name]`, with an optional comment after it. Other tables are read past. */
private val table = Regex("""\[\s*([^\[\]#]+?)\s*]\s*(?:#.*)?""")
private val literal = Regex("""'([^']*)'\s*(?:#.*)?""")
private val basic = Regex(""""((?:[^"\\]|\\.)*)"\s*(?:#.*)?""")
private val profileId = Regex("[0-9A-Fa-f]{16}")

/**
 * A one-line string. Escapes are left as written: an escaped path is still not empty,
 * and an escaped profile id doesn't read as one.
 */
private fun stringValue(value: String): String? =
    (literal.matchEntire(value) ?: basic.matchEntire(value))?.groupValues?.get(1)
