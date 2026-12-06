package app.foldcade

import app.foldcade.api.plugin.Player
import app.foldcade.language.Evidence
import app.foldcade.language.EvidenceKind
import app.foldcade.language.IncidentKind
import app.foldcade.language.ProbeSnapshot
import app.foldcade.language.RootVerdict
import app.foldcade.language.SaveProtectionCopy
import app.foldcade.plugins.aps3e.Aps3ePlayer
import app.foldcade.plugins.aps3e.Aps3eSavePath
import app.foldcade.plugins.dolphin.DolphinPlayer
import app.foldcade.plugins.xendroid.XendroidPlayer
import java.net.URI

/** Saves Foldcade reaches only through the emulator's own DocumentsProvider root: its files are in `Android/data`. */
internal fun ownProviderOnly(player: Player?): Boolean = player is Aps3ePlayer || player is XendroidPlayer

/** A save folder Foldcade checks as the root of the emulator's own DocumentsProvider, and fences on reinstall. */
internal fun ownProviderSaves(player: Player?): Boolean = ownProviderOnly(player) || player is DolphinPlayer

/** A null mapping means the selected folder isn't the supported provider root. */
internal fun aps3eSaveConfigDetail(path: Aps3eSavePath?): String? = when (path) {
    null -> SaveProtectionCopy.aps3eOwnFolder
    Aps3eSavePath.Default -> null
    Aps3eSavePath.Remapped -> SaveProtectionCopy.aps3eVfsRemapped
    Aps3eSavePath.Unsupported -> SaveProtectionCopy.aps3eVfsUnsupported
    Aps3eSavePath.Unreadable -> SaveProtectionCopy.cantReadConfig
}

/** The supported providers use different document IDs. An authority or provider descendant alone
 * does not prove the data root. aPS3e publishes the exact path of getExternalFilesDir("aps3e"), and
 * Xendroid+ that of getExternalFilesDir("compose"). */
internal fun providerSaveRootPackage(player: Player, uri: String): String? = runCatching {
    val parsed = URI(uri)
    if (parsed.scheme != "content") return null
    val id = folderDocumentId(uri).trimEnd('/')
    when (player) {
        is Aps3ePlayer -> player.packageNames.firstOrNull { name ->
            parsed.authority == "$name.provider" &&
                Regex("/storage/emulated/[0-9]+/Android/data/${Regex.escape(name)}/files/aps3e").matches(id)
        }
        is DolphinPlayer -> player.packageNames.single().takeIf { parsed.authority == DolphinPlayer.PROVIDER && id == "root" }
        is XendroidPlayer -> XendroidPlayer.PACKAGE.takeIf { name ->
            parsed.authority == XendroidPlayer.PROVIDER &&
                Regex("/storage/emulated/[0-9]+/Android/data/${Regex.escape(name)}/files/compose").matches(id)
        }
        else -> null
    }
}.getOrNull()

/** Kept separate from config and session writes, so rechecking a root cannot erase a card incident. */
internal fun providerSaveRootVerdict(player: Player, snapshot: ProbeSnapshot, owner: String?,
    verifiedProviderPackage: String?, installChanged: Boolean): RootVerdict {
    val bound = snapshot.roots.single { it.bound }
    val evidence = Evidence(EvidenceKind.OwnProvider, "${player.displayName}’s own folder")
    return when {
        owner == null -> RootVerdict.NoNews
        installChanged || snapshot.installFirstMillis != null && snapshot.packageName != owner ->
            RootVerdict.Lost(IncidentKind.LostAccess, evidence.copy(detail = "Allow ${player.displayName}’s folder for this installation."))
        snapshot.installFirstMillis != null && verifiedProviderPackage == owner && bound.reachable && bound.markersPresent != null ->
            RootVerdict.Uses(bound.root, evidence, snapshot.atMillis)
        else -> RootVerdict.NoNews
    }
}
