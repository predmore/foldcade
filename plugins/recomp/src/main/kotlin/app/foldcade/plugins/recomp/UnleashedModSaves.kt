// SPDX-License-Identifier: MIT

package app.foldcade.plugins.recomp

import app.foldcade.api.plugin.SaveFolderAccess
import app.foldcade.api.plugin.SaveFolderEntry
import java.nio.charset.CharacterCodingException
import java.nio.file.Path
import java.nio.file.Paths

internal const val UNLEASHED_USER_PATH = ".config/UnleashedRecomp"
private const val CONFIG = "cpkredir.ini"
private const val GAME_XEX = "game/default.xex"
private const val INI_LIMIT = 256 * 1024

/** Mirrors the port's mod loader for the settings that can change where it saves. */
internal fun unleashedSaveSetup(folder: SaveFolderAccess): String? {
    val gameRoot by lazy {
        (folder as? UnleashedRecompPlayer.GameFiles)?.absolutePath(GAME_XEX)
            ?.takeIf { it.endsWith("/$GAME_XEX") }?.removeSuffix("/$GAME_XEX")?.let { Paths.get(it) }
    }
    val caseInsensitive by lazy {
        gameRoot?.toString()?.let { "/Android/media/" in it || "/Android/data/" in it }
    }
    fun List<SaveFolderEntry>.iniName(name: String): String? {
        if (any { it.name == name }) return name
        val alternate = firstOrNull { it.name.equals(name, ignoreCase = true) } ?: return null
        return when (caseInsensitive) {
            true -> alternate.name
            false -> null
            null -> name // Try the requested name and pause if we can't read it.
        }
    }

    val root = folder.list("") ?: return unreadable(UnleashedRecompPlayer.GAME_FILES)
    val user = folder.list(UNLEASHED_USER_PATH)
    if (user == null && root.any { it.name == ".config" && it.isFolder }) {
        val configDir = folder.list(".config") ?: return unreadable(".config")
        if (configDir.any { it.name == "UnleashedRecomp" && it.isFolder }) return unreadable(UNLEASHED_USER_PATH)
    }
    val userConfig = user?.iniName(CONFIG)?.let { "$UNLEASHED_USER_PATH/$it" }
    val configPath = userConfig ?: root.iniName(CONFIG) ?: return null
    val ini = folder.readIni(configPath) ?: return unreadable(configPath)
    val config = ini["CPKREDIR"].orEmpty()
    if (!config["Enabled"].iniBool(default = true)) return null
    if (config["EnableSaveFileRedirection"].iniBool(default = false)) {
        return "Unleashed Recomp redirects its saves. In Unleashed Recomp, open Mods, choose Open Files, and set EnableSaveFileRedirection=false in $configPath."
    }

    val database = config["ModsDbIni"].orEmpty().ifEmpty { return null }
    val databasePath = insideGameFiles(configPath, database) { gameRoot } ?: return unreadable(database)
    val databaseDir = databasePath.substringBeforeLast('/', "")
    val databaseName = folder.list(databaseDir)?.iniName(databasePath.substringAfterLast('/')) ?: return unreadable(databasePath)
    val mods = folder.readIni(inFolder(databaseDir, databaseName)) ?: return unreadable(databasePath)
    val main = mods["Main"].orEmpty()
    val count = main["ActiveModCount"]?.takeWhile { it in '0'..'9' }?.toULongOrNull() ?: 0uL
    for ((key, id) in main) {
        if (!key.startsWith("ActiveMod") || id.isEmpty()) continue
        val index = key.removePrefix("ActiveMod").toULongOrNull() ?: continue
        if (index >= count || key != "ActiveMod$index") continue
        val file = mods["Mods"]?.get(id).orEmpty()
        if (file.isEmpty()) continue
        val path = insideGameFiles(databasePath, file) { gameRoot } ?: return unreadable(file)
        val parent = path.substringBeforeLast('/', "")
        val children = folder.list(parent) ?: return unreadable(path)
        val name = children.iniName(path.substringAfterLast('/')) ?: continue
        val modPath = inFolder(parent, name)
        val mod = folder.readIni(modPath) ?: return unreadable(modPath)
        val save = if ("Details" in mod || "Filesystem" in mod) {
            mod["Details"]?.get("Save") ?: mod["Filesystem"]?.get("Save")
        } else {
            mod["Main"]?.get("SaveFile")
        }
        if (!save.isNullOrEmpty()) {
            val title = sequenceOf("Desc", "Details", "Main").mapNotNull { mod[it]?.get("Title")?.takeIf(String::isNotBlank) }
                .firstOrNull() ?: parent.substringAfterLast('/').ifEmpty { name }
            return "The enabled mod $title uses its own save. In Unleashed Recomp, open Mods, disable it, and choose Save mod list."
        }
    }
    return null
}

private fun unreadable(path: String): String =
    "Foldcade couldn’t read $path to check where Unleashed Recomp saves. In Unleashed Recomp, open Mods and check the files in the mod list."

private fun inFolder(parent: String, name: String): String = if (parent.isEmpty()) name else "$parent/$name"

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

private fun SaveFolderAccess.readIni(path: String): Map<String, Map<String, String>>? {
    val bytes = read(path, INI_LIMIT) ?: return null
    val source = try { bytes.decodeToString(throwOnInvalidSequence = true) }
    catch (_: CharacterCodingException) { return null }
    return parseIni(source)
}

// Port of IniFile::read. It scans tokens across a line and treats only space and tab as whitespace.
private fun parseIni(source: String): Map<String, Map<String, String>>? {
    val sections = mutableMapOf<String, MutableMap<String, String>>()
    var section: MutableMap<String, String>? = null
    var cursor = 0
    fun at(index: Int): Char = source.getOrElse(index) { '\u0000' }
    fun scanUntil(stop: (Char) -> Boolean): Int {
        var end = cursor
        while (at(end) != '\u0000' && !at(end).isIniNewline() && !stop(at(end))) end++
        return end
    }
    while (cursor < source.length) {
        when (at(cursor)) {
            ' ', '\t', '\r', '\n' -> cursor++
            ';' -> cursor = scanUntil { false }
            '[' -> {
                cursor++
                val end = scanUntil { it == ']' }
                if (at(end) != ']') return null
                section = sections.getOrPut(source.substring(cursor, end), ::mutableMapOf)
                cursor = end + 1
            }
            else -> {
                val properties = section ?: return null
                val quotedKey = at(cursor) == '"'
                if (quotedKey) cursor++
                val keyEnd = if (quotedKey) scanUntil { it == '"' } else scanUntil { it.isIniSpace() || it == '=' }
                if (quotedKey && at(keyEnd) != '"' || !quotedKey && at(keyEnd) == '\u0000') return null
                val key = source.substring(cursor, keyEnd)
                properties.putIfAbsent(key, "")
                cursor = keyEnd

                // A key without '=' keeps its previous value, or the empty value it just acquired.
                cursor = scanUntil { it == '=' }
                if (at(cursor) != '=') continue
                cursor++
                while (at(cursor).isIniSpace()) cursor++
                val quotedValue = at(cursor) == '"'
                if (quotedValue) cursor++
                val valueEnd = if (quotedValue) scanUntil { it == '"' } else scanUntil(Char::isIniSpace)
                if (quotedValue && at(valueEnd) != '"') return null
                properties[key] = source.substring(cursor, valueEnd)
                cursor = valueEnd + 1
            }
        }
    }
    return sections
}

private fun Char.isIniSpace(): Boolean = this == ' ' || this == '\t'
private fun Char.isIniNewline(): Boolean = this == '\r' || this == '\n'

private fun String?.iniBool(default: Boolean): Boolean =
    this?.firstOrNull()?.let { it in "tTyY1" } ?: default
