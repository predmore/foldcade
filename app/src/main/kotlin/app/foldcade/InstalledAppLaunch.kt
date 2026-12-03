// SPDX-License-Identifier: MIT

package app.foldcade

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.language.LaunchableApp
import app.foldcade.language.PlayerChoiceCopy
import app.foldcade.language.Row

private const val INSTALLED_APP_CHOICE = "installed-app:"

internal fun PlayerChoice.installedAppPackage(): String? =
    playerId.takeIf { it.startsWith(INSTALLED_APP_CHOICE) }?.removePrefix(INSTALLED_APP_CHOICE)

internal fun appLaunchChoices(
    apps: List<LaunchableApp>,
    catalogPackages: Set<String>,
    emulatorPackages: Set<String>,
): List<Row.LaunchChoice> =
    apps.sortedWith(compareBy<LaunchableApp> { it.label.lowercase() }.thenBy { it.packageName }).map { app ->
        val choice = PlayerChoice(INSTALLED_APP_CHOICE + app.packageName, label = app.label)
        Row.LaunchChoice(
            choice, app.label,
            if (app.packageName in catalogPackages) PlayerChoiceCopy.directLaunch else PlayerChoiceCopy.unverified,
            otherEmulator = app.packageName in emulatorPackages && app.packageName !in VerifiedAppCatalog.recompPackageIds,
        )
    }

internal fun Context.romViewIntent(packageName: String, target: LaunchTarget?, downloadAuthority: String): Intent? {
    val source = when (target) {
        is LaunchTarget.ContentUri -> target.uri
        is LaunchTarget.SharedFile -> target.uri
        else -> return null
    }
    val uri = Uri.parse(source).takeIf { it.scheme == "content" } ?: return null
    val extension = uri.lastPathSegment?.substringAfterLast('.', "")?.lowercase()
    val mime = runCatching { contentResolver.getType(uri) }.getOrNull()?.takeUnless { it == "application/octet-stream" }
        ?: extension?.let { MimeTypeMap.getSingleton().getMimeTypeFromExtension(it) }
        ?: "application/octet-stream"
    val intent = Intent(Intent.ACTION_VIEW).setPackage(packageName).setDataAndType(uri, mime).apply {
        clipData = ClipData.newRawUri("Game file", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // A private download folder only contains this game’s related files. A SAF tree can
        // contain the player’s entire library, so only the file is shared from picked folders.
        if (folderTreeOf(source, downloadAuthority) != null) grantFolderTree(source, downloadAuthority)
    }
    val activity = intent.resolveActivity(packageManager) ?: return null
    return intent.setComponent(activity)
}
