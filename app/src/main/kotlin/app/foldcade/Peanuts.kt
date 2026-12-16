package app.foldcade

import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.LauncherApps.ShortcutQuery
import android.os.Process
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.SaveFolderEntry
import app.foldcade.host.PluginHost
import app.foldcade.plugins.recomp.PeanutsCatalog
import app.foldcade.plugins.recomp.PeanutsGame
import app.foldcade.plugins.recomp.PeanutsRecompPlayer
import java.io.File
import java.io.IOException

internal const val PEANUTS_PLAYER = "recomp.peanuts-native"

// The ledger tracks the current local slot, not the writer of each version in RomM.
internal fun saveEmulatorLabel(playerId: String?, emulator: String?, client: String?, name: String?): String? =
    if (playerId in setOf("eden", "eden-duo", PEANUTS_PLAYER) && emulator.equals("eden", true) && client.equals("foldcade", true))
        "Nintendo Switch" else name

/** A built game needs a Play prompt only when its RomM save will not sync. */
internal fun PeanutsRecompPlayer.saveNotice(onServer: Boolean, syncing: Boolean, setup: String?, guided: Boolean = false): String? = when {
    !onServer || syncing -> null
    setup != null -> if (guided) "Saves won’t sync this time." else setup
    !hasSaveFolder() -> "Save sync is off. ${saveSyncScope.pendingDetail}"
    else -> "Save sync was skipped for this launch."
}

/** Read the original filename from the library. Grid labels often have their tags stripped. */
internal fun PluginHost.peanutsGame(game: Game): PeanutsGame? =
    if (game.platformId.isSwitch()) PeanutsCatalog.resolve(game, identities = fileIdentities(game)) else null

internal fun String.isSwitch() = equals("switch", true) || equals("nintendo-switch", true)

/** Only the dedicated shared folder can skip Android's picker. */
internal fun peanutsSaveRoot(root: File, packageName: String, granted: Boolean): String? {
    if (!granted) return null
    val id = "primary:${PeanutsRecompPlayer.DEFAULT_FOLDER}"
    return try {
        val folder = SharedStorage(root).fileOf(id)
        if (!folder.exists()) folder.mkdir()
        if (folder.isDirectory && folder.canWrite()) folderDocumentUri(SharedStorageProvider.tree(packageName), id)
        else null
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }
}

/** Keep the original picker key across a change of access to the same directory. Never use this URI for I/O. */
internal fun peanutsFolderKey(uri: String): String {
    if (!PeanutsRecompPlayer.isSaveRoot(uri)) return uri
    return treeUri(SharedPaths.EXTERNAL_STORAGE_AUTHORITY, folderDocumentId(uri))
}

internal fun peanutsShortcutTitle(id: String): String? =
    id.removePrefix("game-").takeIf { it != id && PeanutsCatalog.hasTitleId(it) }

internal fun Context.peanutsShortcuts(): Set<String> = try {
    val launcher = getSystemService(LauncherApps::class.java)
    if (launcher?.hasShortcutHostPermission() != true) emptySet() else {
        val query = ShortcutQuery().setPackage(peanutsEntry.packageId).setQueryFlags(
            ShortcutQuery.FLAG_MATCH_DYNAMIC or ShortcutQuery.FLAG_MATCH_PINNED or ShortcutQuery.FLAG_MATCH_MANIFEST,
        )
        launcher.getShortcuts(query, Process.myUserHandle()).orEmpty()
            .filter { it.isEnabled && it.`package` == peanutsEntry.packageId }
            .mapNotNullTo(mutableSetOf()) { peanutsShortcutTitle(it.id) }
    }
} catch (_: RuntimeException) {
    // Launcher role changed or the user is locked. Keep earlier observations for this install.
    emptySet()
}

/** Only a working directory created or updated since installation can prove use. */
internal fun SaveChild.peanutsEntry(installed: Long): SaveFolderEntry? {
    if (isFolder && name.endsWith(".work") && modifiedMillis <= installed) return null
    return SaveFolderEntry(name, isFolder, size)
}
