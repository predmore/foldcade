// SPDX-License-Identifier: MIT

package app.foldcade.plugins.recomp

/**
 * A recomp app that isn't in the catalog. Foldcade doesn't list, link or install it. When the
 * player has installed it, and it carries [signerSha256], Foldcade offers it for games named
 * by one of [titles] on [platform]. It is named by its own label on the device.
 */
internal class OwnRecompApp(
    val id: String,
    val packageId: String,
    val signerSha256: String,
    val activity: String,
    val platform: String,
    val titles: List<String>,
)

/** These apps take the game in their own picker. */
internal val ownRecompApps = listOf(
    OwnRecompApp(
        id = "byo-xbox360-b",
        packageId = UnleashedRecompPlayer.PACKAGE,
        signerSha256 = "a7856dc08093f92e9187d0d3bcb88e8cdfc1d104ff137a42e9855b897fa70eb0",
        activity = "org.libsdl.app.LauncherActivity",
        platform = "xbox360",
        titles = listOf("sonic unleashed"),
    ),
)

/** The name used only until the host reads the installed app's own label. */
internal const val OWN_APP_FALLBACK_NAME = "Your recomp app"

internal fun OwnRecompApp.catalogEntry() = CatalogEntry(
    id = id,
    title = OWN_APP_FALLBACK_NAME,
    platform = platform,
    // Never offered for install or update, so there is no release to pin.
    repository = "",
    release = CatalogRelease(tag = "", asset = "", sha256 = "", assetGlob = "", signerSha256 = signerSha256),
    android = CatalogAndroid(packageId = packageId, versionCode = 0, versionName = "", mainActivity = "$packageId/$activity"),
    rom = CatalogRom(rating = RecompRomRating.PICKER, hashes = emptyMap()),
    guidance = if (packageId == UnleashedRecompPlayer.PACKAGE) CatalogGuidance(
        rom = UnleashedRecompPlayer.INSTALL_STEPS,
        saves = "To sync saves with RomM, allow Unleashed Recomp game files in Foldcade’s emulator settings.",
    ) else CatalogGuidance(
        rom = "Foldcade can’t hand this app the game. Pick it in the app the first time.",
        saves = "Clearing the app’s data or uninstalling it erases them.",
        saveWarning = "Saves stay in this app. Foldcade can’t sync or back them up.",
        saveRecoveryUnavailable = true,
    ),
    saves = CatalogSaves(if (packageId == UnleashedRecompPlayer.PACKAGE) "SYNC" else "UNREACHABLE"),
    system = "",
    platforms = listOf(platform),
    // After every catalog port, so a listed port that plays the same game is the default.
    rank = 1000,
    match = CatalogMatch("PLATFORM_TITLE"),
)
