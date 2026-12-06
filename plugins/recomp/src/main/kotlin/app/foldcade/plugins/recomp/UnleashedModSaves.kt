// SPDX-License-Identifier: MIT

package app.foldcade.plugins.recomp

import app.foldcade.api.plugin.SaveFolderAccess
import app.foldcade.api.plugin.SaveFolderEntry
import java.nio.file.Path
import java.nio.file.Paths

internal const val UNLEASHED_USER_PATH = ".config/UnleashedRecomp"
private const val CONFIG = "cpkredir.ini"
private const val GAME_XEX = "game/default.xex"
private const val INI_LIMIT = 256 * 1024
private const val UNVERIFIED =
    "Foldcade couldn’t check where Unleashed Recomp’s mods save. In Mod Manager, disable mods outside the game files folder or move them into it, then save the mod list."

/** Mirrors the port's mod loader for the settings that can change where it saves. */
internal fun unleashedSaveSetup(folder: SaveFolderAccess): String? {
    val root = folder.list("") ?: return UNVERIFIED
    val user = folder.list(UNLEASHED_USER_PATH)
    if (user == null && root.any { it.name == ".config" && it.isFolder }) {
        val configDir = folder.list(".config") ?: return UNVERIFIED
        if (configDir.any { it.name == "UnleashedRecomp" && it.isFolder }) return UNVERIFIED
    }
    val configPath = when {
        user.hasConfig() -> "$UNLEASHED_USER_PATH/$CONFIG"
        root.hasConfig() -> CONFIG
        else -> return null
    }
    val ini = folder.readIni(configPath) ?: return UNVERIFIED
    val config = ini["CPKREDIR"].orEmpty()
    if (!config["Enabled"].iniBool(default = true)) return null
    if (config["EnableSaveFileRedirection"].iniBool(default = false)) {
        return "Unleashed Recomp redirects its saves. In Mod Manager, choose Open Files and set EnableSaveFileRedirection=false in $configPath."
    }

    val database = config["ModsDbIni"].orEmpty().ifEmpty { return null }
    val gameRoot by lazy {
        (folder as? UnleashedRecompPlayer.GameFiles)?.absolutePath(GAME_XEX)
            ?.takeIf { it.endsWith("/$GAME_XEX") }?.removeSuffix("/$GAME_XEX")?.let { Paths.get(it) }
    }
    val databasePath = insideGameFiles(configPath, database) { gameRoot } ?: return UNVERIFIED
    val mods = folder.readIni(databasePath) ?: return UNVERIFIED
    val main = mods["Main"].orEmpty()
    val count = main["ActiveModCount"]?.takeWhile { it in '0'..'9' }?.toULongOrNull() ?: 0uL
    for ((key, id) in main) {
        if (!key.startsWith("ActiveMod") || id.isEmpty()) continue
        val index = key.removePrefix("ActiveMod").toULongOrNull() ?: continue
        if (index >= count || key != "ActiveMod$index") continue
        val file = mods["Mods"]?.get(id).orEmpty()
        if (file.isEmpty()) continue
        val path = insideGameFiles(databasePath, file) { gameRoot } ?: return UNVERIFIED
        val mod = folder.readIni(path) ?: return UNVERIFIED
        val save = if ("Details" in mod || "Filesystem" in mod) {
            mod["Details"]?.get("Save") ?: mod["Filesystem"]?.get("Save")
        } else {
            mod["Main"]?.get("SaveFile")
        }
        if (!save.isNullOrEmpty()) {
            return "An enabled mod uses its own save. In Unleashed Recomp’s Mod Manager, disable that mod and choose Save mod list."
        }
    }
    return null
}

private fun List<SaveFolderEntry>?.hasConfig(): Boolean = this?.any { it.name == CONFIG && !it.isFolder } == true

private fun insideGameFiles(owner: String, rawPath: String, gameRoot: () -> Path?): String? {
    val path = runCatching { Paths.get(rawPath.replace('\\', '/')) }.getOrNull() ?: return null
    val relative = if (path.isAbsolute) {
        val root = gameRoot() ?: return null
        val normalized = path.normalize()
        if (!normalized.startsWith(root)) return null
        root.relativize(normalized)
    } else {
        Paths.get(owner).resolveSibling(path).normalize()
    }
    return relative.toString().takeIf { it.isNotEmpty() && !relative.startsWith("..") }
}

// The loader's section and key names are case-sensitive. It accepts quoted paths and
// takes the first unquoted word as a value. An unfamiliar file should pause save sync.
private val INI_SECTION = Regex("""\[([^]]+)](?:[ \t]*;.*)?""")
private val INI_PROPERTY = Regex("""(?:"([^"]+)"|([^= \t]+))[ \t]*=[ \t]*(?:"([^"]*)"|([^" \t]*))(?:[ \t]*;.*)?""")

private fun SaveFolderAccess.readIni(path: String): Map<String, Map<String, String>>? {
    val source = read(path, INI_LIMIT)?.decodeToString() ?: return null
    val sections = mutableMapOf<String, MutableMap<String, String>>()
    var section: MutableMap<String, String>? = null
    for (raw in source.lineSequence()) {
        val line = raw.trim(' ', '\t')
        if (line.isEmpty() || line.startsWith(';')) continue
        val header = INI_SECTION.matchEntire(line)
        if (header != null) {
            section = sections.getOrPut(header.groupValues[1], ::mutableMapOf)
        } else {
            val (quotedKey, key, quotedValue, value) = INI_PROPERTY.matchEntire(line)?.destructured ?: return null
            (section ?: return null)[quotedKey.ifEmpty { key }] = quotedValue.ifEmpty { value }
        }
    }
    return sections
}

private fun String?.iniBool(default: Boolean): Boolean =
    this?.firstOrNull()?.let { it in "tTyY1" } ?: default
