package app.foldcade

import app.foldcade.api.plugin.Player
import app.foldcade.api.plugin.SaveFolderAccess
import app.foldcade.language.DEVICE_THOR
import app.foldcade.language.DeviceCapability
import app.foldcade.language.DeviceRoot
import app.foldcade.language.DeviceState
import app.foldcade.language.HokkaidoCopy
import app.foldcade.plugins.eden.EdenPlayer
import app.foldcade.plugins.eden.readEdenProfile
import app.foldcade.plugins.eden.readEdenStorageConfig
import app.foldcade.plugins.hokkaido.HokkaidoPlayer
import java.net.URI

/** These players share the account resolver, frozen session, repair and ZIP layout. */
internal val Player.usesSwitchAccounts: Boolean get() = this is EdenPlayer || this is HokkaidoPlayer

internal fun hokkaidoTree(state: DeviceState?, authorized: String?, installed: Boolean): String? {
    if (!installed || state == null || state.packageName != authorized || state.device != DEVICE_THOR ||
        state.root != DeviceRoot.Granted || !state.has(DeviceCapability.Saves) || HokkaidoPlayer.ID !in state.saveRoots) return null
    return when (authorized) {
        "app.foldcade.thor" -> HokkaidoPlayer.RELEASE_TREE
        "app.foldcade.thor.debug" -> HokkaidoPlayer.DEBUG_TREE
        else -> null
    }
}

internal fun acceptsHokkaidoLink(expected: String, offered: String?, received: String?, flags: Int): Boolean =
    expected == offered && expected == received && flags and LINK_FLAGS == LINK_FLAGS

internal const val LINK_ACCESS = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
private const val LINK_FLAGS = LINK_ACCESS or android.content.Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
    android.content.Intent.FLAG_GRANT_PREFIX_URI_PERMISSION

internal enum class HokkaidoStatus { Ready, Busy, Journal, Unavailable }

internal fun hokkaidoStatus(reply: Map<String, Any?>?): HokkaidoStatus = when {
    reply == null || reply["ok"] != true || reply["root"] != "granted" || reply["installed"] != true -> HokkaidoStatus.Unavailable
    reply["journal"] !is Boolean || reply["running"] !is Boolean || reply["titleBusy"] !is Boolean -> HokkaidoStatus.Unavailable
    reply["journal"] == true -> HokkaidoStatus.Journal
    reply["running"] == true || reply["titleBusy"] == true -> HokkaidoStatus.Busy
    else -> HokkaidoStatus.Ready
}

internal class HokkaidoNotPlaced(val detail: String) : SaveNotPlaced()

internal data class HokkaidoActivity(val running: Boolean, val runningTitle: String?, val titleBusy: Boolean)

internal class HokkaidoBridge(private val transport: DeviceTransport, private val linked: () -> String?) {
    fun holds(uri: String) = uri == linked()

    fun check(spot: SaveSpot, writing: Boolean): HokkaidoActivity {
        if (!holds(spot.folderUri)) throw HokkaidoNotPlaced(HokkaidoCopy.unavailable)
        val title = spot.folders.firstOrNull()?.name ?: throw HokkaidoNotPlaced(HokkaidoCopy.title)
        val reply = try {
            transport.call(URI(spot.folderUri).authority, "saves.status", HokkaidoPlayer.ID, mapOf("title" to title))
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
          catch (_: Exception) { null } ?: throw HokkaidoNotPlaced(HokkaidoCopy.unavailable)
        when (hokkaidoStatus(reply)) {
            HokkaidoStatus.Ready -> Unit
            HokkaidoStatus.Busy -> if (writing) throw HokkaidoNotPlaced(HokkaidoCopy.busy)
            HokkaidoStatus.Journal -> throw HokkaidoNotPlaced(HokkaidoCopy.journal)
            HokkaidoStatus.Unavailable -> throw HokkaidoNotPlaced(
                if (reply["root"] in setOf("denied", "absent") || reply["error"] == "no_root") HokkaidoCopy.root
                else HokkaidoCopy.unavailable)
        }
        return HokkaidoActivity(reply["running"] == true, reply["runningTitle"] as? String, reply["titleBusy"] == true)
    }
}

internal fun isHokkaidoTree(uri: String) = uri == HokkaidoPlayer.RELEASE_TREE || uri == HokkaidoPlayer.DEBUG_TREE

/** Never infer the live NAND from the presence of old save folders. */
internal fun resolveHokkaidoAccess(uri: String, folder: SaveFolderAccess): EdenSaveAccess {
    if (!isHokkaidoTree(uri)) return EdenSaveAccess.Unknown
    val id = "primary:Android/data/${HokkaidoPlayer.PACKAGE}/files/nand"
    val config = readEdenStorageConfig(folder) ?: return EdenSaveAccess.Unknown
    if (config.nandDirectory?.let(::edenStorageDocumentId) != id ||
        config.saveDirectory?.let { edenStorageDocumentId(it) != id } == true) return EdenSaveAccess.Unknown
    val nand = EdenSaveDirectory(id, uri, "nand")
    return EdenSaveAccess.Ready(uri, nand, nand, readEdenProfile(folder, nand.prefix, config.currentUser), false)
}

private val journals = setOf(".new", ".re", ".restore", ".pend1", ".pend2", ".restore-set", ".old")

/** A journal can survive even when the committed title itself has disappeared. */
internal fun hasHokkaidoJournal(children: Collection<String>, programs: Collection<String>): Boolean =
    children.any { name -> name.take(16).uppercase() in programs && name.drop(16).lowercase() in journals }
