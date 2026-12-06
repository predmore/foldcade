package app.foldcade

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import app.foldcade.api.plugin.Player
import app.foldcade.plugins.recomp.RecompCatalog
import app.foldcade.plugins.recomp.RecompPlayer

private val ownRecompSigners by lazy { RecompCatalog.ownApps.associate { it.packageId to it.signerSha256 } }

/**
 * An app the player installed themselves counts as its recomp only with exactly its expected
 * signer. [testSigners] are a debug build's own, so a stub signed like Foldcade stands in for it.
 */
internal fun ownRecompSignerAccepted(expected: String, signers: Set<String>, testSigners: Set<String> = emptySet()): Boolean =
    signers == setOf(expected) || (testSigners.isNotEmpty() && signers == testSigners)

@Volatile
private var debugSigners: Set<String>? = null

private fun Context.testSigners(): Set<String> {
    if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return emptySet()
    return debugSigners ?: packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        .signerDigests().also { debugSigners = it }
}

/** Whether a player's package is installed. An app the player installed themselves also needs its signer. */
internal fun Context.playerPackageInstalled(name: String): Boolean {
    val expected = ownRecompSigners[name]
    return try {
        val info = packageManager.getPackageInfo(name, if (expected == null) 0 else PackageManager.GET_SIGNING_CERTIFICATES)
        expected == null || ownRecompSignerAccepted(expected, info.signerDigests(), testSigners())
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }
}

/** Names each installed app the player installed themselves by its own label, as Android shows it. */
internal fun Context.nameOwnRecompApps(players: List<Player>, installed: Set<String>) {
    for (player in players) {
        if (player !is RecompPlayer || !player.entry.ownApp) continue
        player.installedLabel = player.entry.packageId.takeIf(installed::contains)?.let { name ->
            runCatching { packageManager.getApplicationInfo(name, 0).loadLabel(packageManager).toString() }.getOrNull()
        }?.takeIf(String::isNotBlank)
    }
}
