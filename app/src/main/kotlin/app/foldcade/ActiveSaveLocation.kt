package app.foldcade

import app.foldcade.api.plugin.Player
import app.foldcade.plugins.armsx2.ArmsX2Player
import app.foldcade.plugins.azahar.AzaharPlayer
import app.foldcade.plugins.explus.ExPlusPlayer
import app.foldcade.plugins.melonds.MelonDsPlayer
import app.foldcade.plugins.ppsspp.PpssppPlayer
import app.foldcade.plugins.retroarch.RetroArchPlayer
import app.foldcade.plugins.retroarch.SHARED_STORAGE
import app.foldcade.plugins.retroarch.absoluteRetroArchPath
import app.foldcade.plugins.retroarch.retroArchSaveDirectory
import java.io.StringReader
import java.net.URI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.xml.sax.InputSource

/** A known layout without a fixed, supported folder must not fall back to an old copy. */
internal data class ActiveSaveLocation(val id: String?) {
    val identity = id?.let { storageIdentity(storageFolderDocument(it)) }
}

internal fun activeSaveLocation(
    player: Player, pkg: String, appData: String?, data: SaveFolderGrant?,
    playerHolds: (String) -> Boolean = { true }, read: (String) -> ByteArray?,
): ActiveSaveLocation? {
    if (pkg !in player.packageNames) return null
    val file = when (player) {
        is AzaharPlayer, is MelonDsPlayer -> "shared_prefs/${pkg}_preferences.xml"
        is ArmsX2Player -> "shared_prefs/ARMSX2.xml"
        is PpssppPlayer -> "files/memstick_dir.txt"
        is ExPlusPlayer -> "files/config"
        is RetroArchPlayer -> "files/retroarch.cfg"
        else -> return null
    }
    val uri = if (player is RetroArchPlayer) {
        val id = "$DATA_ID/$pkg/$file"
        folderDocumentUri(data?.takeIf { it.read && it.serves(id) }?.uri ?: return null, id)
    } else folderDocumentUri(appData ?: return null, "$APP_DATA_ID$pkg/$file")
    val bytes = read(uri) ?: return null
    val own = "$DATA_ID/$pkg/files"
    val path = try {
        when (player) {
            is ExPlusPlayer -> when (val value = exSavePath(bytes) ?: return null) {
                ":DEFAULT:" -> {
                    val folder = player.saveFolderPlaces.single { it.startsWith("Android/data/") }
                    return ActiveSaveLocation("primary:$folder")
                }
                else -> value
            }
            is PpssppPlayer -> bytes.decodeToString(throwOnInvalidSequence = true).trimEnd('\r', '\n')
            is RetroArchPlayer -> {
                val directory = retroArchSaveDirectory(bytes.decodeToString(throwOnInvalidSequence = true)) ?: return null
                directory.path ?: return ActiveSaveLocation(null)
            }
            else -> {
                val prefs = preferences(bytes)
                when (player) {
                    is AzaharPlayer -> prefs["CITRA_DIRECTORY"]
                    is ArmsX2Player -> prefs["systemDir"]
                    else -> {
                        if (prefs["use_rom_dir"] != "false") return ActiveSaveLocation(null)
                        prefs["sram_dir"] ?: return ActiveSaveLocation(null)
                    }
                }
            }
        }
    } catch (_: Exception) { return null } ?: return null
    val id = settingDocumentId(path) ?: return ActiveSaveLocation(null)
    val privateFiles = containsFolder(own, id)
    if (!privateFiles && id.substringAfter(':').startsWith("Android/data/", true)) return ActiveSaveLocation(null)
    // A surviving preference cannot replace a revoked picker grant. An app owns its files directly.
    if (!privateFiles && path.startsWith("content:")) {
        val tree = folderTreeId(path)
        if (!containsFolder(tree, folderDocumentId(path)) || !playerHolds(tree)) return ActiveSaveLocation(null)
    }
    // PPSSPP accepts either PSP itself or the parent of PSP as its Memory Stick.
    return ActiveSaveLocation(if (player is PpssppPlayer && !id.substringAfterLast('/').substringAfter(':').equals("PSP", true))
        "$id/PSP" else id)
}

internal fun settingDocumentId(value: String): String? {
    val path = if (value.startsWith("content:")) {
        val uri = runCatching { URI(value) }.getOrNull() ?: return null
        if (uri.rawAuthority != SharedPaths.EXTERNAL_STORAGE_AUTHORITY || uri.rawQuery != null || uri.rawFragment != null ||
            !uri.rawPath.startsWith("/tree/")) return null
        val document = if (uri.rawPath.matches(Regex("/tree/[^/]+"))) value.replace("/tree/", "/document/") else value
        SharedPaths.externalStoragePath(document) ?: return null
    } else value
    val absolute = absoluteRetroArchPath(path) ?: return null
    if (absolute.startsWith("$SHARED_STORAGE/")) return "primary:" + absolute.removePrefix("$SHARED_STORAGE/")
    val volume = Regex("/storage/([0-9A-Fa-f]{4}-[0-9A-Fa-f]{4})/(.+)").matchEntire(absolute) ?: return null
    return "${volume.groupValues[1]}:${volume.groupValues[2]}"
}

internal fun preferences(bytes: ByteArray): Map<String, String> {
    val text = bytes.decodeToString(throwOnInvalidSequence = true)
    require("<!DOCTYPE" !in text)
    val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(InputSource(StringReader(text))).documentElement
    require(root.tagName == "map")
    return buildMap {
        for (i in 0 until root.childNodes.length) {
            val element = root.childNodes.item(i) as? Element ?: continue
            val key = element.getAttribute("name")
            if (key !in setOf("CITRA_DIRECTORY", "systemDir", "sram_dir", "use_rom_dir",
                    "gameDataStorageType", "gameDataStoragePath", "useFlatGameDataPath", "saves_dir_override", "extra_save_dirs", "cloud_sync_saves") && !key.startsWith("romsavedir_")) continue
            val value = when (element.tagName) {
                "boolean" -> element.getAttribute("value")
                "string" -> element.textContent
                "set" -> {
                    val entries = element.getElementsByTagName("string")
                    require(entries.length == 1 || key == "sram_dir" && entries.length == 0)
                    entries.item(0)?.textContent.orEmpty()
                }
                else -> error("Unsupported preference")
            }
            require(put(key, value) == null)
        }
    }
}

// EmuFramework/src/configFile.ccm and include/emuframework/EmuOptions.hh (1c12fac5): CFGKEY_SAVE_PATH = 57.
private fun exSavePath(bytes: ByteArray): String? {
    if (bytes.size < 4) return null
    val input = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    if (input.get().toInt() != 2) return null
    var path: String? = null
    while (input.hasRemaining()) {
        val size = input.short.toInt() and 0xffff
        if (size !in 2..input.remaining()) return null
        val end = input.position() + size
        if (input.short.toInt() == 57) {
            if (path != null) return null
            path = bytes.decodeToString(input.position(), end, throwOnInvalidSequence = true)
        }
        input.position(end)
    }
    // With no save-path record EX uses the ROM directory or a per-game fallback.
    return path.orEmpty()
}
