package app.foldcade

import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.LibraryBackend
import app.foldcade.api.plugin.PluginException
import app.foldcade.language.GameFileCopy
import app.foldcade.language.GameVersion
import app.foldcade.language.DialogButton
import app.foldcade.language.DialogKind
import app.foldcade.language.DialogState
import app.foldcade.language.HostScreen
import app.foldcade.language.TileActions
import app.foldcade.language.dlcLabel
import app.foldcade.language.withDlc
import app.foldcade.plugins.romm.RommGameFile
import app.foldcade.plugins.romm.RommGameFiles
import app.foldcade.plugins.romm.chooseRommVersion
import app.foldcade.plugins.romm.rommGameFiles
import app.foldcade.plugins.romm.setRommDlc
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex

private fun RommGameFile.row(selected: Boolean? = null) =
    GameVersion(id, fileName, sizeBytes, selected ?: this.selected, downloaded, extraDownloadBytes, updateCount, lastOpened, downloadFailed, skipped, partialBytes)

/** Offer an offline way back only when the selected game and every required update are here. */
internal fun RommGameFiles.dlcRecovery(title: String, subject: String, screen: HostScreen, failure: Throwable? = null): DialogState? {
    if (!onlyDlcMissing) return null
    val missing = dlc.filter { it.selected && !it.downloaded }
    val single = missing.singleOrNull()
    val pack = single?.let {
        val tile = TileActions(versions = versions.map { it.row() }, dlc = dlc.map { it.row() })
        dlcLabel(tile, it.id).takeIf { name -> name.length in 1..70 }
    }
    val size = if (missing.all { it.sizeBytes > 0 }) " (${GameFileCopy.size(missing.sumOf { it.sizeBytes })})" else ""
    val what = pack ?: if (single != null) "One DLC pack" else "${missing.size} DLC packs"
    val skip = if (single != null) DialogButton.PlayWithoutPack else DialogButton.PlayWithoutPacks
    val verb = if (single != null) "is" else "are"
    val change = if (single != null) "this pack" else "these packs"
    val reason = when (val cause = generateSequence(failure) { it.cause }.filterIsInstance<app.foldcade.romm.RommException>().firstOrNull()) {
        is app.foldcade.romm.RommUnavailable -> if (cause.cause is java.net.SocketException ||
            cause.cause is java.net.UnknownHostException || cause.cause is java.net.SocketTimeoutException)
            "Couldn’t reach RomM. " else ""
        is app.foldcade.romm.RommHttpException -> when (cause.status) {
            404 -> "RomM couldn’t find the file. "
            401, 403 -> "RomM denied access. "
            in 500..599 -> "RomM returned a server error. "
            else -> ""
        }
        else -> ""
    }
    return DialogState(
        kind = DialogKind.MissingDlc,
        title = "Couldn’t download DLC for $title",
        body = "${reason}The game is downloaded. $what$size $verb missing. If you play now, only $change will be turned off. You can change this in the DLC menu.",
        buttons = listOf(DialogButton.TryAgain, skip, DialogButton.NotNow),
        index = 0, safeIndex = 2, screen = screen, subject = subject,
    )
}

/** A or X can be answered on either display, after the focused tile has moved. */
internal data class GameFileLaunch(
    val game: Game,
    val screen: Panel,
    val fresh: Boolean,
    // Building is a one-off launch choice. A retry must not fall back to the default player.
    val peanuts: PeanutsLaunch? = null,
)

/** Hold the library copy and file identities Y showed, even across a rescan or a change of focus. */
internal class RommGameMenu(
    val subject: String,
    val game: Game,
    private val library: LibraryBackend,
    private val opened: RommGameFiles,
) {
    var launch: GameFileLaunch? = null
    val writes = Mutex()
    class Edit(val ids: Set<Long>, val enabled: Boolean?, val launching: Boolean, val skipped: Set<Long>) {
        val result = CompletableDeferred<Game?>()
    }
    val pending = mutableListOf<Edit>()
    private val offered = (opened.versions + opened.dlc).associateByTo(mutableMapOf()) { it.id }
    fun missingPacks(): Set<Long> {
        if (library.rommGameFiles(game) != opened || !opened.onlyDlcMissing) {
            throw PluginException.Unavailable("The files for this game changed. Try playing again.")
        }
        return opened.dlc.filter { it.selected && !it.downloaded }.mapTo(mutableSetOf()) { it.id }
    }

    val needsChoice: Boolean get() = opened.versions.isNotEmpty() && opened.versions.none { it.selected }

    fun actions(tile: TileActions, refresh: Boolean): TileActions {
        val files = if (refresh || pending.isNotEmpty()) library.rommGameFiles(game) ?: return tile else opened
        val version = pending.lastOrNull { it.enabled == null }?.ids?.singleOrNull()
        fun row(file: RommGameFile, selected: Boolean?): GameVersion {
            offered.putIfAbsent(file.id, file)
            return file.row(selected)
        }
        val current = tile.copy(
            versions = files.versions.map { file -> row(file, version?.let { it == file.id }) },
            dlc = files.dlc.map { file -> row(file, null) },
        )
        return pending.fold(current) { actions, edit ->
            if (edit.enabled == null) actions else actions.withDlc(edit.ids, edit.enabled, edit.skipped)
        }
    }

    suspend fun change(edit: Edit, skipMissing: Boolean): Game {
        val ids = edit.ids
        val enabled = edit.enabled
        val current = library.rommGameFiles(game)
        val rows = (if (enabled == null) current?.versions else current?.dlc).orEmpty().associateBy { it.id }
        val valid = ids.isNotEmpty() && ids.all { id ->
            val before = offered[id]
            val now = rows[id]
            before != null && now != null && before.fileName == now.fileName && before.sizeBytes == now.sizeBytes
        }
        if (!valid || enabled == null && ids.size != 1) {
            throw PluginException.Unavailable("The files for this game changed. Open the menu again.")
        }
        return if (enabled == null) library.chooseRommVersion(game, ids.single())
        else library.setRommDlc(game, ids, enabled, skipMissing, edit.skipped)
    }
}
