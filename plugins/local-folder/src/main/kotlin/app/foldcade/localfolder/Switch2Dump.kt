package app.foldcade.localfolder

/**
 * A Switch 2 game dumped as folders, the layout Hokkaido's own library starts: `base/exefs`
 * holding `main` and `main.npdm`, with `base/romfs` beside it, and any updates in `updates/<version>`.
 * Hokkaido starts the whole folder, so it's one game, and nothing in it is another.
 * [start] is `base/exefs/main.npdm`, the document the game opens by. [base] and [exefs] hold it.
 */
internal class Switch2Dump(val base: FolderEntry, val exefs: FolderEntry, val start: FolderEntry)

/**
 * True for the file a Switch 2 dump starts from. Every dump starts from a `main.npdm`, so that
 * name is never one that makes two games one, as with a Wii U `.rpx` ([isWiiUSharedName]).
 */
fun isSwitch2DumpStart(platformId: String, fileName: String): Boolean =
    platformId == NINTENDO_SWITCH_2_PLATFORM_ID && fileName.trim().equals(MAIN_NPDM, ignoreCase = true)

/**
 * Reads [children] of one folder as a Switch 2 dump, or null when it isn't one and the scan
 * walks into it as usual. Lists `base` and `exefs` only when the folder has a `base`.
 */
internal fun switch2Dump(children: List<FolderEntry>, childrenOf: (FolderEntry) -> List<FolderEntry>): Switch2Dump? {
    fun List<FolderEntry>.folder(name: String) = firstOrNull { it.isDirectory() && it.displayName.trim().equals(name, ignoreCase = true) }
    val base = children.folder(BASE) ?: return null
    val inBase = childrenOf(base)
    val exefs = inBase.folder(EXEFS) ?: return null
    inBase.folder(ROMFS) ?: return null
    val inExefs = childrenOf(exefs)
    fun file(name: String) = inExefs.firstOrNull {
        !it.isDirectory() && it.documentUri.isNotBlank() && it.displayName.trim().equals(name, ignoreCase = true)
    }
    // Hokkaido boots a dump from exefs/main (utils/GameHelper.kt:354-370 @ android-0.8.1), so a folder without it
    // is never listed. main.npdm is the document Foldcade starts it by, and every dump has one beside main.
    file(MAIN) ?: return null
    val start = file(MAIN_NPDM) ?: return null
    return Switch2Dump(base, exefs, start)
}

/** A dump's own folders, lower case: the game itself, never walked for other games. */
internal val SWITCH_2_DUMP_PARTS: Set<String> = setOf("base", "updates")

private const val BASE = "base"
private const val EXEFS = "exefs"
private const val ROMFS = "romfs"
private const val MAIN = "main"
private const val MAIN_NPDM = "main.npdm"
