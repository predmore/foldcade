package app.foldcade

import app.foldcade.plugins.emulators.M64Location
import app.foldcade.plugins.emulators.M64PlusPlayer
import app.foldcade.plugins.emulators.M64Rom
import java.net.URI

/** AE 246 in the catalog defaults to internal. New AE writes its external default on startup. */
internal fun m64Storage(pkg: String, legacyAe: Boolean, xml: ByteArray, playerHolds: (String) -> Boolean): Pair<String, Boolean>? {
    val prefs = runCatching { preferences(xml) }.getOrNull() ?: return null
    val flat = prefs["useFlatGameDataPath"]?.let { it.toBooleanStrictOrNull() ?: return null } ?: false
    val mode = prefs["gameDataStorageType"] ?: if (pkg == M64PlusPlayer.AE && !legacyAe) "external" else "internal"
    if (mode == "internal") return "$APP_DATA_ID$pkg/files/GameData" to flat
    if (mode != "external") return null
    val value = prefs["gameDataStoragePath"] ?: return null
    val path = if (value.startsWith("file:")) {
        val uri = runCatching { URI(value) }.getOrNull() ?: return null
        if (uri.rawAuthority != null || uri.rawQuery != null || uri.rawFragment != null) return null
        uri.path ?: return null
    } else value
    val id = settingDocumentId(path) ?: return null
    if (id.substringAfter(':').substringBefore('/').equals("Android", true)) return null
    if (path.startsWith("content:")) {
        val tree = folderTreeId(path)
        if (!containsFolder(tree, folderDocumentId(path)) || !playerHolds(tree)) return null
    }
    return "$id/GameData" to flat
}

internal fun FoldcadeApp.m64Location(player: M64PlusPlayer, pkg: String): M64Location? {
    val tree = linkedAppData() ?: return null
    if (pkg !in deviceControl.state?.savePackages.orEmpty() || pkg != player.packageName || !playerPackageInstalled(pkg)) return null
    val legacy = pkg == M64PlusPlayer.AE && packageManager.getPackageInfo(pkg, 0).longVersionCode == 246L
    val android = AndroidSaveFolderFinder(this)
    val preferences = folderDocumentUri(tree, "$APP_DATA_ID$pkg/shared_prefs/${pkg}_preferences.xml")
    val bytes = playerSaves.docs.readBounded(preferences, 1024 * 1024) ?: return null
    val (id, flat) = m64Storage(pkg, legacy, bytes) { android.playerHolds(player, it) } ?: return null
    val grants = if (id.startsWith(APP_DATA_ID)) listOf(SaveFolderGrant(tree, true, true, bridgePackages = setOf(pkg)))
        else {
            if (!deviceControl.apps) return null
            android.grants(emptyList()).filter { it.allFiles || URI(it.uri).authority == SharedPaths.EXTERNAL_STORAGE_AUTHORITY }
        }
    val finder = android.finder(player, grants)
    // Flat saves can use the parent before GameData exists. Nested saves need a readable game listing.
    val parent = finder.reachable(id.substringBeforeLast('/'))?.takeIf(android::isDirectory)
    val root = parent ?: finder.reachable(id)?.takeIf(android::isDirectory) ?: return null
    return M64Location(pkg, root, if (parent == null) "" else "GameData/", flat, legacy)
}

internal fun M64Location.label() = if (isAppDataBridge(uri)) "Internal · GameData"
    else folderPathLabel(uri) + if (prefix.isEmpty()) "" else "/GameData"

internal fun M64Location.spots(rom: M64Rom, goodName: String, children: (String) -> List<SaveChild>?): List<SaveSpot> {
    val path = if (flat) prefix else {
        val games = children(prefix.trimEnd('/')) ?: throw UnresolvedSaveNotPlaced()
        val primary = rom.directory(legacyAe)
        if ('\\' in primary) return emptyList()
        val candidates = games.filter { it.name == primary || it.name == rom.md5 }
        if (candidates.size > 1 || candidates.any { !it.isFolder }) return emptyList()
        val game = candidates.singleOrNull()?.name ?: primary
        "$prefix$game/SramData/"
    }
    return M64PlusPlayer.extensions.map { ext ->
        SaveSpot("m64-$ext", uri, "$path$goodName.$ext", m64Package = pkg)
    }
}

/** Read the same ROM catalog that this installed build ships to its core. */
internal fun FoldcadeApp.m64Name(pkg: String, rom: M64Rom): String? = try {
    val assets = packageManager.getResourcesForApplication(pkg).assets
    assets.open("mupen64plus_data/mupen64plus.ini").bufferedReader().useLines(rom::goodName)
} catch (_: Exception) { null }
