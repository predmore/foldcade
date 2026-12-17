package app.foldcade

import app.foldcade.plugins.swap2native.Swap2NativePlayer
import app.foldcade.plugins.emulators.FlycastPlayer
import app.foldcade.api.plugin.Player
import app.foldcade.language.DEVICE_THOR
import app.foldcade.language.DeviceCapability
import app.foldcade.language.DeviceRoot
import app.foldcade.language.DeviceState
import app.foldcade.language.HokkaidoCopy
import app.foldcade.plugins.aps3e.Aps3ePlayer
import app.foldcade.plugins.dolphin.DolphinPlayer
import app.foldcade.plugins.eden.ALL_EDEN_PACKAGES
import app.foldcade.plugins.eden.EdenPlayer
import app.foldcade.plugins.fractal.FractalPlayer
import app.foldcade.plugins.hokkaido.HokkaidoPlayer
import app.foldcade.plugins.xendroid.XendroidPlayer
import java.net.URI

internal const val RELEASE_SAVES = "app.foldcade.thor.saves"
internal const val DEBUG_SAVES = "app.foldcade.thor.debug.saves"
internal const val DATA_ROOT = "android-data"
internal const val APP_DATA_ROOT = "appdata"
internal const val APP_DATA_ID = "appdata:"
internal const val DATA_ID = "primary:Android/data"
private val saveAuthorities = setOf(RELEASE_SAVES, DEBUG_SAVES)
private val dataTrees = saveAuthorities.map { treeUri(it, DATA_ID) }
private val appDataTrees = saveAuthorities.map { treeUri(it, APP_DATA_ID) }

internal fun isAppDataBridge(uri: String) = uri.substringBefore("/document/") in appDataTrees
internal fun isDataBridge(uri: String) = uri.substringBefore("/document/") in dataTrees || isAppDataBridge(uri) && "/document/" in uri
internal fun isBridgeTree(uri: String) = isHokkaidoTree(uri.substringBefore("/document/")) || isDataBridge(uri) || uri in appDataTrees
internal fun dataPackage(id: String): String? = id.takeIf { it.startsWith("$DATA_ID/") || it.startsWith(APP_DATA_ID) }
    ?.removePrefix("$DATA_ID/")?.removePrefix(APP_DATA_ID)?.substringBefore('/')?.takeIf { it.isNotEmpty() }

internal fun offeredDataTree(state: DeviceState?, authorized: String?, root: String = DATA_ROOT): String? {
    if (state == null || state.packageName != authorized || state.device != DEVICE_THOR ||
        state.root != DeviceRoot.Granted || !state.has(DeviceCapability.Saves) || root !in state.saveRoots ||
        state.savePackages.none { it != HokkaidoPlayer.PACKAGE }) return null
    if ("$authorized.saves" !in saveAuthorities) return null
    return treeUri("$authorized.saves", if (root == APP_DATA_ROOT) APP_DATA_ID else DATA_ID)
}

internal fun acceptsSaveLink(expected: List<String>, offered: List<String>, data: String?, clip: List<String?>, flags: Int) =
    expected.isNotEmpty() && expected == offered && data == expected.first() && clip == expected && flags and LINK_FLAGS == LINK_FLAGS

internal fun bridgeStatus(reply: Map<String, Any?>?, title: Boolean = false): BridgeStatus = when {
    reply == null || reply["ok"] != true || reply["root"] != "granted" || reply["installed"] != true -> BridgeStatus.Unavailable
    reply["game"] !is Boolean || reply["open"] !is Boolean || reply["journal"] !is Boolean ||
        (title || "titleBusy" in reply) && reply["titleBusy"] !is Boolean -> BridgeStatus.Unavailable
    reply["journal"] == true -> BridgeStatus.Journal
    reply["game"] == true || reply["open"] == true || reply["titleBusy"] == true -> BridgeStatus.Busy
    else -> BridgeStatus.Ready
}

internal class BridgeUnavailable(detail: String = HokkaidoCopy.unavailable) : HokkaidoNotPlaced(detail)

internal const val SWAP2_UNKNOWN_TITLE = "Foldcade can’t find this game’s title ID, so it can’t sync its save. To sync, add the ID in brackets to the file name. Play anyway to save only on this device."
private const val SWAP2_UNSUPPORTED = "Foldcade syncs only Swap2-Native’s default save folder, and not games with a separate device save. Play anyway to save only on this device."
internal const val SWAP2_HOME = "$DATA_ID/${Swap2NativePlayer.PACKAGE}/files"

internal fun swap2Folder(grant: SaveFolderGrant?): String? =
    grant?.takeIf { it.read && it.write && isDataBridge(it.uri) && it.serves(SWAP2_HOME) }
        ?.let { folderDocumentUri(it.uri, SWAP2_HOME) }

internal const val FLYCAST_HOME = "$DATA_ID/${FlycastPlayer.PACKAGE}/files"

internal fun flycastFolder(grant: SaveFolderGrant?): String? =
    grant?.takeIf { it.read && it.write && isDataBridge(it.uri) && it.serves(FLYCAST_HOME) }
        ?.let { folderDocumentUri(it.uri, "$FLYCAST_HOME/data") }

internal fun bridgeLabel(pkg: String?): String? = when (pkg) {
    in Aps3ePlayer.PACKAGES -> "aPS3e"
    XendroidPlayer.PACKAGE -> "Xendroid+"
    Swap2NativePlayer.PACKAGE -> "Swap2-Native"
    FlycastPlayer.PACKAGE -> "Flycast"
    "com.pokedaisy.app" -> "PokeDaisy"
    FractalPlayer.PACKAGE -> "Fractal"
    "org.dolphinemu.dolphinemu" -> "Dolphin"
    app.foldcade.plugins.eden.EDEN_DUO_PACKAGE -> "Eden Duo"
    in ALL_EDEN_PACKAGES -> "Eden"
    in app.foldcade.plugins.armsx2.ArmsX2Player.PACKAGES -> "ARMSX2"
    "com.github.stenzek.duckstation" -> "DuckStation"
    "org.ppsspp.ppssppduo" -> "PPSSPP Duo"
    "org.ppsspp.ppsspp", "org.ppsspp.ppssppgold" -> "PPSSPP"
    "me.magnum.melonds", "me.magnum.melonds.nightly" -> "melonDS"
    "com.explusalpha.GbaEmu" -> "GBA.emu"
    "com.explusalpha.GbcEmu" -> "GBC.emu"
    "com.explusalpha.NesEmu" -> "NES.emu"
    "com.explusalpha.Snes9xPlus" -> "Snes9x EX+"
    "com.explusalpha.MdEmu" -> "MD.emu"
    else -> null
}

internal fun bridgePlace(player: Player, pkg: String): String = "$DATA_ID/$pkg/files" + when (player) {
    is Aps3ePlayer -> "/aps3e"
    is XendroidPlayer -> "/compose"
    else -> ""
}

/** Only a known provider root has a second name on shared storage. */
internal fun saveLocation(player: Player, uri: String): String {
    if (isDataBridge(uri)) return folderDocumentId(uri)
    val pkg = when (player) {
        is EdenPlayer -> player.packageNames.firstOrNull { edenDataRoot(it, URI(uri).authority, folderDocumentId(uri)) }
        is Aps3ePlayer, is XendroidPlayer -> providerSaveRootPackage(player, uri)?.takeIf {
            folderDocumentId(uri).trimEnd('/') == "/storage/emulated/0/" + bridgePlace(player, it).removePrefix("primary:")
        }
        is DolphinPlayer -> providerSaveRootPackage(player, uri)
        else -> null
    }
    return pkg?.let { bridgePlace(player, it) } ?: storageIdentity(uri)
}

/** A documents provider can keep the process alive long after a folder read. Only Thor can
 * distinguish that from a live activity, open save or unfinished journal. Unknown stays busy.
 * Without [title], only the package's activities, open saves and journals are checked. */
internal fun DeviceTransport.edenProviderOnly(authority: String, pkg: String, title: String?): Boolean {
    val status = try {
        call(authority, "saves.status", pkg, if (title == null) emptyMap() else mapOf("title" to title))
    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
      catch (_: Exception) { return false }
    return status?.get("activity") == false && bridgeStatus(status, title = title != null) == BridgeStatus.Ready
}

internal data class BridgeActivity(val running: Boolean, val runningTitle: String?, val titleBusy: Boolean, val open: Boolean = false)

internal class SaveBridge(private val transport: DeviceTransport, private val linked: (String) -> Boolean) {
    fun holds(uri: String) = linked(uri)

    fun checkExternal(pkg: String, plugin: String): BridgeActivity {
        val reply = try {
            transport.call(plugin + DevicePluginProtocol.AUTHORITY_SUFFIX, "app.status", pkg, emptyMap())
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
          catch (_: Exception) { null }
        if (reply?.get("ok") != true || reply["running"] !is Boolean) throw HokkaidoNotPlaced(HokkaidoCopy.unavailable)
        if (reply["running"] == true) throw HokkaidoNotPlaced("Close the emulator before syncing saves.")
        // AE 246 runs its core under a shared process name that app.status cannot identify.
        // Ask for package activity separately from the private working copy check.
        val activity = try {
            transport.call("$plugin.saves", "saves.status", pkg, emptyMap())
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
          catch (_: Exception) { null }
        when (bridgeStatus(activity)) {
            BridgeStatus.Ready -> return BridgeActivity(false, null, false)
            BridgeStatus.Busy -> throw HokkaidoNotPlaced("Close the emulator before syncing saves.")
            else -> throw HokkaidoNotPlaced(HokkaidoCopy.unavailable)
        }
    }

    fun check(spot: SaveSpot, writing: Boolean, document: String? = null): BridgeActivity {
        if (isDataBridge(spot.folderUri)) {
            if (!holds(spot.folderUri)) throw BridgeUnavailable()
            val pkg = dataPackage(folderDocumentId(spot.folderUri)) ?: throw SaveNotPlaced()
            val extras = buildMap {
                if (document != null) put("document", document)
                if (pkg in ALL_EDEN_PACKAGES) spot.folders.firstOrNull()?.let { put("title", it.name) }
            }
            val reply = try {
                transport.call(URI(spot.folderUri).authority, "saves.status", pkg, extras)
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
              catch (_: Exception) { null }
            if (pkg == Swap2NativePlayer.PACKAGE && reply?.get("ok") == false && reply["error"] == "unsupported")
                throw BridgeUnavailable(SWAP2_UNSUPPORTED)
            when (bridgeStatus(reply, "title" in extras || pkg == Swap2NativePlayer.PACKAGE)) {
                BridgeStatus.Ready -> Unit
                BridgeStatus.Busy -> {
                    if (pkg == Swap2NativePlayer.PACKAGE || isAppDataBridge(spot.folderUri)) throw HokkaidoNotPlaced("Close the game before syncing saves.")
                    if (pkg == FlycastPlayer.PACKAGE && reply?.get("open") == true)
                        throw FlycastCardOpen()
                    if (writing) throw HokkaidoNotPlaced("Close the game in the emulator before restoring this save.")
                }
                BridgeStatus.Journal -> throw HokkaidoNotPlaced("Open the game and close it normally before syncing.")
                BridgeStatus.Unavailable -> throw BridgeUnavailable()
            }
            return BridgeActivity(reply?.get("game") == true, reply?.get("runningTitle") as? String,
                reply?.get("titleBusy") == true, reply?.get("open") == true)
        }
        if (!holds(spot.folderUri)) throw HokkaidoNotPlaced(HokkaidoCopy.unavailable)
        val title = spot.folders.firstOrNull()?.name ?: throw HokkaidoNotPlaced(HokkaidoCopy.title)
        val reply = try {
            transport.call(URI(spot.folderUri).authority, "saves.status", HokkaidoPlayer.ID, mapOf("title" to title))
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
          catch (_: Exception) { null } ?: throw HokkaidoNotPlaced(HokkaidoCopy.unavailable)
        when (hokkaidoStatus(reply)) {
            BridgeStatus.Ready -> Unit
            BridgeStatus.Busy -> if (writing) throw HokkaidoNotPlaced(HokkaidoCopy.busy)
            BridgeStatus.Journal -> throw HokkaidoNotPlaced(HokkaidoCopy.journal)
            BridgeStatus.Unavailable -> throw HokkaidoNotPlaced(
                if (reply["root"] in setOf("denied", "absent") || reply["error"] == "no_root") HokkaidoCopy.root
                else HokkaidoCopy.unavailable)
        }
        return BridgeActivity(reply["running"] == true, reply["runningTitle"] as? String, reply["titleBusy"] == true)
    }
}
