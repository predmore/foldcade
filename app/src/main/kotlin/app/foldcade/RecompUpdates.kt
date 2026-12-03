package app.foldcade

import app.foldcade.language.PluginSource
import app.foldcade.language.RecompSetting
import app.foldcade.plugins.recomp.RecompCatalogEntry
import java.time.Instant

internal const val RECOMP_HOLD_MILLIS = 48 * 60 * 60_000L
internal const val MAX_RECOMP_APK_BYTES = 256L * 1024 * 1024
internal const val MAX_CHECKSUM_BYTES = 64 * 1024
internal const val RECOMP_APK_SIGNER_MISMATCH =
    "The download uses a different signing key. Foldcade blocked the installation."

internal fun RecompCatalogEntry.updateSource() = PluginSource(
    packageName = packageId,
    label = title,
    name = title,
    detail = "",
    mark = "",
    repository = repository,
    asset = releaseAsset,
    signers = setOf(signerSha256),
)

/** Catalog globs allow only a literal APK name and '*' wildcards. */
internal fun recompAssetPattern(glob: String): Regex {
    require(Regex("""[A-Za-z0-9][A-Za-z0-9._*-]*\.apk""").matches(glob))
    return Regex(glob.split('*').joinToString("[A-Za-z0-9._-]*") { Regex.escape(it) })
}

internal fun recompHoldUntil(published: Instant, nowMillis: Long): Long? =
    (published.toEpochMilli() + RECOMP_HOLD_MILLIS).takeIf { nowMillis < it }

internal fun recompReleaseHoldUntil(release: PluginRelease, nowMillis: Long): Long? =
    release.published?.let { recompHoldUntil(maxOf(it, release.assetUpdated ?: it), nowMillis) }

internal fun mayAutoUpdateRecomp(enabled: Boolean, installedSignerMatches: Boolean?, holdUntil: Long?): Boolean =
    enabled && installedSignerMatches == true && holdUntil == null

internal fun publisherDigest(checksums: String, asset: String, allowBare: Boolean = false): String {
    val line = Regex("""([a-fA-F0-9]{64})[ \t]+\*?${Regex.escape(asset)}""")
    val bare = checksums.trim().takeIf { allowBare && Regex("[a-fA-F0-9]{64}").matches(it) }
    return bare?.lowercase() ?: checksums.lineSequence().mapNotNull {
        line.matchEntire(it.trim())?.groupValues?.get(1)?.lowercase()
    }.single()
}

internal fun RecompCatalogEntry.installedSignerWarning(): String {
    val signer = guidance().signerWarning ?: "The installed app uses a different signing key."
    return "$signer Foldcade blocked the update. Recover or back up your saves before uninstalling. Foldcade doesn’t sync these saves."
}

internal fun RecompCatalogEntry.setting(): RecompSetting {
    val guidance = guidance()
    return RecompSetting(
        id = id,
        title = title,
        packageName = packageId,
        platform = platformId,
        saves = guidance.saves,
        saveWarning = guidance.saveWarning,
        signerWarning = guidance.signerWarning,
        saveRecovery = saveRecovery,
        saveRecoveryUnavailable = saveRecoveryUnavailable,
        openAppForSaves = openAppForSaves,
        system = system,
        rank = rank,
        experimental = experimental,
        rom = guidance.rom.substringBefore("\n"),
        setupNotes = setupNotes + listOfNotNull(
            "Red, Blue, Yellow, Gold, Silver and Crystal are supported. The Game Boy Advance games are experimental."
                .takeIf { id == "gen1recomp" },
        ),
        repository = repository,
        unavailableReason = unavailableReason(),
        shortTitle = when (id) {
            "gen1recomp" -> "Gen1Recomp"
            "gen2recomped" -> "Gen2Recomped"
            "pokeemerald-dualscreen" -> "Pokémon Emerald Dual Screen"
            "snap64recomp" -> "Pokémon Snap Recomp"
            "dk64-recomp-android" -> "Donkey Kong 64 Recompiled"
            "cbfd-recompiled-android" -> "Conker’s Bad Fur Day"
            "dusklight" -> "Dusklight (Twilight Princess)"
            "mareshine" -> "Mareshine (Mario Sunshine)"
            "las-recomp" -> "Link’s Awakening Recomp"
            "botw-recomp-android" -> "Breath of the Wild Recomp"
            "totk-native" -> "TotK Native"
            "peanuts-native" -> "Peanuts Native"
            "wwhd-recomp-android" -> "Wind Waker HD Recomp"
            "unleashed-recomp-android" -> "Unleashed Recompiled"
            "precursor" -> "Precursor (Jak and Daxter)"
            else -> title
        },
    )
}

internal fun RecompCatalogEntry.unavailableReason(): String? = when {
    needs32Bit && android.os.Build.SUPPORTED_32_BIT_ABIS.isEmpty() ->
        "This port is 32-bit. Your device only runs 64-bit apps."
    abis.isNotEmpty() && abis.none(android.os.Build.SUPPORTED_ABIS::contains) ->
        "This build doesn’t support this device’s processor."
    else -> null
}
