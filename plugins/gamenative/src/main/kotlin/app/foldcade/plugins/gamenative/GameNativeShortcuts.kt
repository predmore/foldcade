package app.foldcade.plugins.gamenative

/**
 * Upstream a2a121bb, utils/ShortcutUtils.kt: requestPinShortcut uses game_<id>
 * for every store. Android hides intents from launchers, so retain the publisher
 * and launch the original shortcut rather than inventing a STEAM source.
 * https://github.com/utkarshdalal/GameNative/blob/a2a121bb477070026fed8f6ee66f8d3e8b350971/app/src/main/java/app/gamenative/utils/ShortcutUtils.kt#L88-L166
 */
fun gameNativeShortcutId(id: String): Int? = id.removePrefix("game_")
    .takeIf { id.startsWith("game_") && it.all { c -> c in '0'..'9' } }
    ?.toIntOrNull()?.takeIf { it > 0 }

fun gameNativeShortcut(packageName: String, id: String, label: String?, pinned: Boolean, enabled: Boolean): CatalogGame? {
    if (!pinned || !enabled) return null
    return CatalogGame(label.orEmpty(), gameNativeShortcutId(id) ?: return null, "SHORTCUT", packageName).accepted()
}

/**
 * An unambiguous pin/export match keeps the existing tile's identity, Steam art and Home
 * history while launching the pin's actual publisher. Never infer store from id alone.
 */
fun mergeGameNativeGames(
    pins: List<CatalogGame>,
    files: List<CatalogGame>,
    installed: List<CatalogGame> = emptyList(),
): List<CatalogGame> {
    val mergedPins = HashSet<String>()
    // Keep both names for matching a hidden-source pin even if the export was renamed.
    val games = (files + installed).groupBy { it.remoteKey }
    val matches = pins.associateWith { pin ->
        games.filterValues { aliases -> aliases.any { sameGame(pin, it) } }.keys.singleOrNull()
    }
    val exports = games.map { (key, aliases) ->
        val file = aliases.last()
        val pin = pins.singleOrNull { matches[it] == key }
        if (pin == null) file else {
            mergedPins += pin.remoteKey
            file.copy(title = pin.title, shortcutPackage = pin.shortcutPackage, stableKey = pin.stableKey)
        }
    }
    // New tiles are placed in this order, so pins, exports and installed games share one alphabetical list.
    return (pins.filter { it.remoteKey !in mergedPins } + exports).sortedBy { it.title.lowercase(java.util.Locale.ROOT) }
}

private fun sameGame(pin: CatalogGame, file: CatalogGame): Boolean =
    pin.appId == file.appId && (pin.gameSource == file.gameSource ||
        (pin.gameSource == "SHORTCUT" && exportTitleKey(pin.title) == exportTitleKey(file.title)))

/** A live pin keeps the identity and store previously learned for the same publisher, id and name. */
fun restoreGameNativePins(live: List<CatalogGame>?, stored: List<CatalogGame>): List<CatalogGame> =
    live?.map { pin ->
        val previous = stored.firstOrNull {
            it.shortcutPackage == pin.shortcutPackage && it.appId == pin.appId && exportTitleKey(it.title) == exportTitleKey(pin.title)
        }
        previous?.copy(title = pin.title, stableKey = previous.remoteKey) ?: pin
    } ?: stored

/** FrontendSyncManager.sanitizeFileName maps \/:*?"<>| to underscores. The folder
 * reader also restores colon/spaces; compare those substitutions equally, not fuzzily.
 * https://github.com/utkarshdalal/GameNative/blob/a2a121bb477070026fed8f6ee66f8d3e8b350971/app/src/main/java/app/gamenative/sync/FrontendSyncManager.kt#L243-L244
 */
private fun exportTitleKey(title: String): String = title.map { char ->
    if (char in "\\/:*?\"<>|_") ' ' else char
}.joinToString("").trim().replace(Regex("\\s+"), " ").lowercase(java.util.Locale.ROOT)
