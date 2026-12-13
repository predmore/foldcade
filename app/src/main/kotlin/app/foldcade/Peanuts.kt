package app.foldcade

import app.foldcade.api.plugin.Game
import app.foldcade.host.PluginHost
import app.foldcade.plugins.recomp.PeanutsCatalog
import app.foldcade.plugins.recomp.PeanutsGame
import app.foldcade.plugins.recomp.PeanutsRecompPlayer
import app.foldcade.plugins.recomp.PeanutsTitle
import java.io.File
import java.io.IOException

internal enum class PeanutsLaunch { Guide, Play }

internal const val PEANUTS_PLAYER = "recomp.peanuts-native"

/** Read the original filename from the library. Grid labels often have their tags stripped. */
internal fun PluginHost.peanutsGame(game: Game): PeanutsGame? =
    if (game.platformId.isSwitch()) PeanutsCatalog.resolve(game, identities = fileIdentities(game)) else null

internal fun String.isSwitch() = equals("switch", true) || equals("nintendo-switch", true)

/** Opening setup doesn't say whether a build completed. Only a deliberate Play skips the guide next time. */
internal fun SessionStore.peanutsSetupOpened(title: PeanutsTitle) = firstPlayNoteSeen("$PEANUTS_PLAYER:setup:${title.titleId}")

internal fun SessionStore.peanutsPlayChosen(title: PeanutsTitle) = firstPlayNoteSeen("$PEANUTS_PLAYER:play:${title.titleId}")

internal fun SessionStore.notePeanutsHandoff(title: PeanutsTitle, play: Boolean) {
    setFirstPlayNoteSeen(PEANUTS_PLAYER)
    setFirstPlayNoteSeen("$PEANUTS_PLAYER:setup:${title.titleId}")
    if (play) setFirstPlayNoteSeen("$PEANUTS_PLAYER:play:${title.titleId}")
}

/** Only the dedicated shared folder can skip Android's picker. Never recreate it on confirmation. */
internal fun peanutsSaveRoot(root: File, packageName: String, granted: Boolean, create: Boolean): String? {
    if (!granted) return null
    val id = "primary:${PeanutsRecompPlayer.DEFAULT_FOLDER}"
    return try {
        val folder = SharedStorage(root).fileOf(id)
        if (create && !folder.exists()) folder.mkdir()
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
