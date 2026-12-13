package app.foldcade

import app.foldcade.language.PluginSource
import app.foldcade.language.RecompSetting
import app.foldcade.plugins.recomp.RecompCatalogEntry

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

internal fun RecompCatalogEntry.installedSignerWarning(): String {
    val signer = guidance().signerWarning ?: "The installed app uses a different signing key."
    val backup = "$signer Foldcade blocked the update. Recover or back up your saves before uninstalling."
    return if (id == "peanuts-native") backup else "$backup Foldcade doesn’t sync these saves."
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
