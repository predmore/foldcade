// SPDX-License-Identifier: MIT

package app.foldcade

import android.os.Build
import app.foldcade.language.PluginCatalogStatus
import app.foldcade.language.PluginSource
import app.foldcade.language.requireValidRegistry
import app.foldcade.plugins.recomp.RecompCatalog
import app.foldcade.plugins.recomp.RecompCatalogEntry
import java.net.URI
import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.json.JSONObject

internal const val VERIFIED_APP_HOLD_MILLIS = 48 * 60 * 60_000L
internal const val MAX_VERIFIED_APP_APK_BYTES = 256L * 1024 * 1024
/** The most a catalog entry may opt in to with `maxApkMegabytes`, for one that ships a whole runtime. */
internal const val MAX_LARGE_VERIFIED_APP_APK_BYTES = 1024L * 1024 * 1024
/** Room left over after a download and Android's own copy of it, so an install never fills the device. */
internal const val VERIFIED_APP_SPARE_BYTES = 128L * 1024 * 1024
internal const val MAX_CHECKSUM_BYTES = 64 * 1024
internal const val VERIFIED_APK_SIGNER_MISMATCH =
    "The download uses a different signing key. Foldcade blocked the installation."

/** Catalog globs allow only a literal APK name and '*' wildcards. */
internal fun verifiedAssetPattern(glob: String): Regex {
    require(Regex("""[A-Za-z0-9][A-Za-z0-9._*-]*\.apk""").matches(glob))
    return Regex(glob.split('*').joinToString("[A-Za-z0-9._-]*") { Regex.escape(it) })
}

/**
 * The version in a GitHub release named for its app, as `Xendroid+ 0.4.0` names 0.4.0, for an
 * emulator whose tags say something else. Null for any other name: the tag is shown then.
 */
internal fun releaseNameVersion(releaseName: String, title: String): String? =
    releaseName.trim().removePrefix("$title ").takeIf { it.length < releaseName.trim().length }
        ?.removePrefix("v")?.takeIf { RELEASE_NAME_VERSION.matches(it) }

private val RELEASE_NAME_VERSION = Regex("""[0-9]+(\.[0-9]+)+([-+][0-9A-Za-z.]+)?""")

internal fun verifiedHoldUntil(published: Instant, nowMillis: Long): Long? =
    (published.toEpochMilli() + VERIFIED_APP_HOLD_MILLIS).takeIf { nowMillis < it }

internal fun verifiedReleaseHoldUntil(release: PluginRelease, nowMillis: Long): Long? =
    release.published?.let { verifiedHoldUntil(maxOf(it, release.assetUpdated ?: it), nowMillis) }

/**
 * What a verified app's release list offers at [nowMillis]. [release] is the newest candidate past its hold
 * that hasn't been [refused]. With none, it is the newest refused one past its hold, so the row says why
 * nothing is offered, or else the held candidate whose hold ends first. [newerHeld] is the newest candidate
 * still held that is newer than [release], for the note under the row.
 *
 * Candidates have already passed parsing: asset, checksum source, URL and digest checks. The signer and
 * checksum are checked again on the download itself, whichever release is chosen.
 */
internal data class VerifiedReleaseChoice(val release: PluginRelease?, val newerHeld: PluginRelease?)

internal fun chooseVerifiedRelease(
    candidates: List<PluginRelease>,
    nowMillis: Long,
    refused: (PluginRelease) -> Boolean = { false },
): VerifiedReleaseChoice {
    val newestFirst = candidates.sortedByDescending { it.published ?: Instant.MIN }
    val (held, cleared) = newestFirst.partition { verifiedReleaseHoldUntil(it, nowMillis) != null }
    val waiting = held.filterNot(refused)
    val release = cleared.firstOrNull { !refused(it) } ?: cleared.firstOrNull()
        ?: waiting.minByOrNull { checkNotNull(verifiedReleaseHoldUntil(it, nowMillis)) }
    return VerifiedReleaseChoice(release, release?.let { newerHeldRelease(waiting, it) })
}

/** The newest of [held] published after [release], if any. */
internal fun newerHeldRelease(held: List<PluginRelease>, release: PluginRelease): PluginRelease? {
    val published = release.published ?: return null
    return held.filter { it.published?.isAfter(published) == true }.maxByOrNull { checkNotNull(it.published) }
}

internal fun mayAutoUpdateVerifiedApp(
    enabled: Boolean,
    installedSignerMatches: Boolean?,
    holdUntil: Long?,
    largeDownloadOnMeteredNetwork: Boolean = false,
): Boolean = enabled && installedSignerMatches == true && holdUntil == null && !largeDownloadOnMeteredNetwork

/**
 * A large release whose metadata has no version code, read as the copy here when it plainly is that build:
 * its tag is the installed version name, the installed copy carries the pinned signer, and the asset hasn't
 * been replaced since that copy was installed. It then carries the installed version code, so its status is
 * Current and no check downloads hundreds of megabytes only to confirm it. A rebuild uploaded under the same
 * tag after the install doesn't match, so it is still downloaded and read as before.
 */
internal fun largeReleaseAsInstalled(
    latest: PluginRelease,
    installedCode: Long,
    installedName: String?,
    installedAtMillis: Long,
    signerMatches: Boolean,
): PluginRelease? {
    if (latest.versionCode != null || !signerMatches || installedName.isNullOrBlank()) return null
    if (latest.tag.removePrefix("v") != installedName.removePrefix("v")) return null
    val uploaded = latest.assetUpdated ?: latest.published ?: return null
    if (uploaded.toEpochMilli() > installedAtMillis) return null
    return latest.copy(versionCode = installedCode, versionName = installedName)
}

/**
 * A large app's row says its new release downloads by itself on Wi-Fi: it is installed, the release is on offer
 * and not yet downloaded, and the network now is metered, so the scheduler won't fetch it. Whatever asked for
 * the refresh, a page opening or the scheduler, the answer is the same.
 */
internal fun largeReleaseWaitsForWifi(status: PluginCatalogStatus, installed: Boolean, staged: Boolean, metered: Boolean): Boolean =
    installed && !staged && metered && status in setOf(PluginCatalogStatus.Ready, PluginCatalogStatus.UpdateAvailable)

/**
 * Free space a [bytes] download needs: the file Foldcade stages, Android's copy of it while it installs,
 * and some to spare. Null when the publisher gives no size, as the checks after the download still apply.
 */
internal fun verifiedAppSpaceNeeded(bytes: Long): Long? =
    bytes.takeIf { it > 0 }?.let { it * 2 + VERIFIED_APP_SPARE_BYTES }

internal fun publisherDigest(checksums: String, asset: String, allowBare: Boolean = false): String {
    val line = Regex("""([a-fA-F0-9]{64})[ \t]+\*?${Regex.escape(asset)}""")
    val bare = checksums.trim().takeIf { allowBare && Regex("[a-fA-F0-9]{64}").matches(it) }
    return bare?.lowercase() ?: checksums.lineSequence().mapNotNull {
        line.matchEntire(it.trim())?.groupValues?.get(1)?.lowercase()
    }.single()
}

internal const val EMULATOR_RELEASE_PAGE_SIZE = 10
/** The most releases one check may read, still in one request under [RELEASE_LIST_MAX_BYTES]. */
internal const val MAX_EMULATOR_RELEASE_PAGE_SIZE = 50

internal enum class VerifiedReleaseSource(val downloadHosts: Set<String>) {
    GitHub(setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")),
    PokeDaisy(setOf("dl.pokedaisy.com")),
    Dolphin(setOf("dl.dolphin-emu.org")),
    Ppsspp(setOf("www.ppsspp.org")),
    Libretro(setOf("buildbot.libretro.com")),
    /** One F-Droid build the catalog pins by checksum. Nothing is asked of F-Droid but the APK itself. */
    FDroidPinned(setOf("f-droid.org"));

    val apiHost: String get() = when (this) {
        Dolphin -> "dolphin-emu.org"
        PokeDaisy -> "pokedaisy.com"
        else -> "api.github.com"
    }
}

internal object VerifiedAppCatalog {
    val emulators by lazy {
        val input = checkNotNull(javaClass.getResourceAsStream("/emulator-catalog.json"))
        parseEmulatorCatalog(input.bufferedReader().use { it.readText() })
    }

    val emulatorPackageIds by lazy {
        emulators.flatMap { listOf(it.packageId) + it.otherPackageIds }.toSet()
    }

    val packageIds by lazy { emulatorPackageIds + RecompCatalog.entries.map { it.packageId } }

    /** Emulators the catalog marks experimental: many of their system's games don't run yet. */
    val experimentalPackageIds by lazy {
        emulators.filter { it.experimental }.flatMap { listOf(it.packageId) + it.otherPackageIds }.toSet()
    }

    val installable by lazy {
        RecompCatalog.entries.map { VerifiedApp(it.updateSource(), recomp = it) } +
            emulators.filter { it.mode == "install" }.map { VerifiedApp(it.updateSource(), emulator = it) }
    }
}

/** Download policy shared by the two libraries. Recomp-specific release exceptions stay in the recomp adapter. */
internal class VerifiedApp(
    val source: PluginSource,
    val recomp: RecompCatalogEntry? = null,
    val emulator: EmulatorCatalogEntry? = null,
) {
    val signerSha256 get() = source.signers.single()
    val releaseSource get() = emulator?.releaseSource ?: VerifiedReleaseSource.GitHub
    val sameCodeRelease get() = recomp?.sameCodeRelease == true
    /** The largest download this app's release may be. */
    val maxApkBytes get() = emulator?.maxApkBytes ?: MAX_VERIFIED_APP_APK_BYTES
    /** A catalog entry that opted in to a download over [MAX_VERIFIED_APP_APK_BYTES]. */
    val largeDownload get() = maxApkBytes > MAX_VERIFIED_APP_APK_BYTES
    val allowPrereleases get() = recomp?.allowPrereleases ?: (emulator?.allowPrereleases == true)
    /** How many of the newest GitHub releases one check reads. */
    val releasePageSize get() = emulator?.releasePageSize ?: EMULATOR_RELEASE_PAGE_SIZE
    val id get() = recomp?.id ?: checkNotNull(emulator).id

    /**
     * Stable releases only, unless the catalog entry itself allows prereleases, as for an
     * emulator that only publishes betas. Never a nightly. A draft is refused before this.
     */
    fun acceptsRelease(tag: String, prerelease: Boolean): Boolean =
        recomp?.acceptsRelease(tag, prerelease) ?: ((!prerelease || allowPrereleases) && !tag.equals("nightly-release", ignoreCase = true) &&
            emulator?.releaseTagPattern?.let { Regex(it).matches(tag) } != false)

    fun matchesAsset(name: String, sdk: Int): Boolean =
        recomp?.let { verifiedAssetPattern(it.assetGlob).matches(name) } ?: checkNotNull(emulator).matchesAsset(name, sdk)

    fun unavailableReason(): String? = recomp?.unavailableReason() ?: emulator?.unavailableReason()

    fun installedSignerWarning(): String = recomp?.installedSignerWarning() ?:
        "Installed from another source. Back up your saves and settings before replacing this copy."

    fun apiUrl(): String = when (releaseSource) {
        VerifiedReleaseSource.PokeDaisy -> "https://pokedaisy.com/api/releases/v1/releases.json"
        // Dolphin calls the numbered releases on its downloads page "beta" in the updater API.
        // Its development builds use /dev. The API has no /stable channel.
        VerifiedReleaseSource.Dolphin -> "https://dolphin-emu.org/update/latest/beta"
        // One bounded request per emulator check, including when the newest tag has no APK.
        VerifiedReleaseSource.GitHub -> "https://api.github.com/repos/${source.repository}/releases?per_page=$releasePageSize"
        VerifiedReleaseSource.Ppsspp, VerifiedReleaseSource.Libretro -> latestReleaseApi(source)
        VerifiedReleaseSource.FDroidPinned -> error("A pinned F-Droid build has no release API")
    }
}

/** One F-Droid build, as F-Droid's signed index lists it, pinned by the catalog so nothing about it is read online. */
@Serializable
internal data class FDroidBuild(
    val versionCode: Long,
    val versionName: String,
    val sha256: String,
    val bytes: Long,
    /** When F-Droid added it, which its hold counts from. */
    val added: String,
)

@Serializable
internal data class EmulatorCatalogEntry(
    val id: String,
    val title: String,
    val packageId: String,
    val mode: String,
    val systems: String,
    val linkOutUrl: String? = null,
    val otherPackageIds: List<String> = emptyList(),
    val installCandidate: Boolean = false,
    val source: String? = null,
    val repository: String? = null,
    val assetGlob: String? = null,
    val signerSha256: String? = null,
    val minSdk: Int = 1,
    val abis: List<String> = emptyList(),
    val license: String? = null,
    val experimental: Boolean = false,
    /**
     * The tags its stable releases carry, as a regex over the whole tag. Others are skipped even when not
     * marked prerelease, such as a test build that a publisher reuses one tag for. Null takes any tag.
     */
    val releaseTagPattern: String? = null,
    /** Its games need the player's own keys and firmware, dumped from their console: its page says so. */
    val needsOwnKeys: Boolean = false,
    /**
     * The only games of its system it plays, in words for its page, each chosen for it under Open with, and
     * never their default: Swap2-Native's ".nup files and Switch 2 game folders". Its page says so before install.
     */
    val playsOnly: String? = null,
    /**
     * [signerSha256] is a key anyone can sign with, such as a debug key published with the source. The pin still
     * keeps updates in one line of builds, but the copy here is never called Verified for it.
     */
    val publicSigner: Boolean = false,
    /**
     * Takes GitHub releases marked prerelease too, for this entry alone: one whose every release
     * is a beta, as Fractal's. The signer pin, checksum and hold still apply. Every other entry
     * stays on stable releases.
     */
    val allowPrereleases: Boolean = false,
    /** Opts in to a download larger than [MAX_VERIFIED_APP_APK_BYTES], up to [MAX_LARGE_VERIFIED_APP_APK_BYTES]. */
    val maxApkMegabytes: Int? = null,
    /**
     * How many of its newest GitHub releases one check reads, when [EMULATOR_RELEASE_PAGE_SIZE] is too few:
     * a publisher whose test builds and rolling tags can fill a short list and hide its stable releases.
     */
    val releasePageSize: Int? = null,
    val fdroidBuild: FDroidBuild? = null,
    /** How a linked one can be had: "developer-page" or "play-only". Absent for one whose link is the way. */
    val availability: String? = null,
    /** A linked one's own site, opened where no app can open its store listing. */
    val siteUrl: String? = null,
    val paid: Boolean = false,
    /** The id of an installable entry that plays the same games, offered where this one can't be had. */
    val alternativeId: String? = null,
) {
    val releaseSource get() = when (source) {
        "github-release" -> VerifiedReleaseSource.GitHub
        "pokedaisy-site" -> VerifiedReleaseSource.PokeDaisy
        "dolphin-update-json" -> VerifiedReleaseSource.Dolphin
        "ppsspp-site" -> VerifiedReleaseSource.Ppsspp
        "libretro-buildbot" -> VerifiedReleaseSource.Libretro
        "fdroid-pinned" -> VerifiedReleaseSource.FDroidPinned
        else -> error("Unknown release source for $id")
    }

    val maxApkBytes: Long get() = maxApkMegabytes?.let { it * 1024L * 1024 } ?: MAX_VERIFIED_APP_APK_BYTES

    /** The pinned F-Droid build as a release: F-Droid's own URL for it, its size, and its checksum. */
    fun pinnedRelease(): PluginRelease {
        val build = checkNotNull(fdroidBuild)
        val asset = "${packageId}_${build.versionCode}.apk"
        return PluginRelease(
            tag = build.versionName, url = "https://f-droid.org/repo/$asset", bytes = build.bytes,
            versionCode = build.versionCode, versionName = build.versionName,
            published = Instant.parse(build.added), asset = asset, digest = build.sha256,
        )
    }

    fun unavailableReason(): String? = when {
        Build.VERSION.SDK_INT < minSdk -> "This build needs a newer version of Android."
        abis.isNotEmpty() && abis.none(Build.SUPPORTED_ABIS::contains) ->
            "This build doesn’t support this device’s processor."
        else -> null
    }

    fun updateSource() = PluginSource(
        packageName = packageId, label = title, name = title, detail = "", mark = "",
        repository = repository ?: "dolphin-emu/dolphin",
        asset = checkNotNull(assetGlob).replace("*", "0"),
        signers = setOf(checkNotNull(signerSha256)),
    )

    fun matchesAsset(name: String, sdk: Int): Boolean {
        val glob = checkNotNull(assetGlob)
        return when (id) {
            "aps3e" -> Regex("""[0-9]+\.[0-9]+\.apk""").matches(name)
            "armsx2" -> verifiedAssetPattern(glob).matches(name) && name.endsWith("-${armsx2Variant(sdk)}.apk")
            "emucorex" -> verifiedAssetPattern(glob).matches(name) && !name.contains("-parallel-", ignoreCase = true)
            // The phone build only: its XR builds for headsets share the tag.
            "gamenative" -> Regex("""gamenative-v[0-9]+\.[0-9]+\.[0-9]+(-hotfix)?\.apk""").matches(name)
            else -> verifiedAssetPattern(glob).matches(name)
        }
    }
}

internal fun armsx2Variant(sdk: Int): String = when {
    sdk >= 35 -> "a15-armv8.2-sdk35"
    sdk >= 33 -> "a13-armv8.2-sdk33"
    sdk >= 30 -> "a11-armv8.2-sdk30"
    else -> "legacy-armv8.0-sdk26"
}

@Serializable
private data class EmulatorCatalogFile(val schemaVersion: Int, val entries: List<EmulatorCatalogEntry>)

internal fun parseEmulatorCatalog(json: String): List<EmulatorCatalogEntry> {
    val catalog = Json.decodeFromString<EmulatorCatalogFile>(json)
    require(catalog.schemaVersion == 1)
    val entries = catalog.entries
    require(entries.map { it.id }.distinct().size == entries.size)
    val packages = entries.flatMap { listOf(it.packageId) + it.otherPackageIds }
    require(packages.distinct().size == packages.size)
    require(packages.all { Regex("""[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+""").matches(it) })
    requireValidRegistry(entries.filter { it.mode == "install" }.map { it.updateSource() })
    entries.forEach { entry ->
        require(Regex("[a-z0-9-]+").matches(entry.id) && entry.title.isNotBlank())
        when (entry.mode) {
            "install" -> {
                // Other packages of an installed entry are only recognised as this emulator, never installed or updated.
                require(entry.linkOutUrl == null && !entry.installCandidate)
                require(entry.availability == null && entry.siteUrl == null && !entry.paid && entry.alternativeId == null)
                require(entry.releaseSource in setOf(VerifiedReleaseSource.Dolphin, VerifiedReleaseSource.FDroidPinned) ||
                    entry.repository != null)
                if (entry.id != "aps3e") verifiedAssetPattern(checkNotNull(entry.assetGlob))
                // A broken tag rule fails here, not in a release check on a device.
                entry.releaseTagPattern?.let(::Regex)
                entry.maxApkMegabytes?.let { megabytes ->
                    // Only a GitHub release says its size and checksum before the download, so only it may opt in.
                    require(entry.releaseSource == VerifiedReleaseSource.GitHub)
                    require(megabytes * 1024L * 1024 in (MAX_VERIFIED_APP_APK_BYTES + 1)..MAX_LARGE_VERIFIED_APP_APK_BYTES)
                }
                require((entry.releaseSource == VerifiedReleaseSource.FDroidPinned) == (entry.fdroidBuild != null))
                // Still one page of one request, and only GitHub lists more than its newest release.
                entry.releasePageSize?.let { size ->
                    require(entry.releaseSource == VerifiedReleaseSource.GitHub)
                    require(size in (EMULATOR_RELEASE_PAGE_SIZE + 1)..MAX_EMULATOR_RELEASE_PAGE_SIZE)
                }
                // Only a GitHub release says it is a prerelease; the other sources have no betas to allow.
                require(!entry.allowPrereleases || entry.releaseSource == VerifiedReleaseSource.GitHub)
                entry.fdroidBuild?.let { build ->
                    require(build.versionCode > 0 && build.versionName.isNotBlank())
                    require(Regex("[a-f0-9]{64}").matches(build.sha256))
                    require(build.bytes in 1..MAX_VERIFIED_APP_APK_BYTES)
                    Instant.parse(build.added)
                    val release = entry.pinnedRelease()
                    require(verifiedAssetPattern(checkNotNull(entry.assetGlob)).matches(checkNotNull(release.asset)))
                }
            }
            "link-out" -> {
                require(entry.source == null && entry.repository == null && entry.assetGlob == null && entry.signerSha256 == null)
                require(entry.maxApkMegabytes == null && entry.fdroidBuild == null && !entry.allowPrereleases &&
                    entry.releasePageSize == null)
                requirePageUrl(checkNotNull(entry.linkOutUrl))
                entry.siteUrl?.let(::requirePageUrl)
                when (entry.availability) {
                    null -> require(entry.siteUrl == null && entry.alternativeId == null)
                    "developer-page" -> require(entry.siteUrl == null && entry.alternativeId == null &&
                        URI(entry.linkOutUrl).host != "play.google.com")
                    // Only a store listing can be Play-only, and the site stands in for it where no store is.
                    "play-only" -> require(URI(entry.linkOutUrl).host == "play.google.com" &&
                        entry.siteUrl?.let { URI(it).host != "play.google.com" } != false)
                    else -> throw IllegalArgumentException("Unknown availability for ${entry.id}")
                }
                entry.alternativeId?.let { id ->
                    require(entries.any { it.id == id && it.mode == "install" }) { "Unknown alternative for ${entry.id}" }
                }
            }
            else -> throw IllegalArgumentException("Unknown emulator mode for ${entry.id}")
        }
    }
    return entries
}

/** A page Foldcade opens in a store or browser: plain HTTPS, never an APK it would hand the player directly. */
private fun requirePageUrl(link: String) {
    val url = URI(link)
    require(url.scheme == "https" && url.host != null && url.port == -1 &&
        url.rawUserInfo == null && url.rawFragment == null &&
        !url.path.endsWith(".apk", ignoreCase = true))
}

// v1.7.1 AppUpdater uses a GitHub-shaped array on the publisher’s own host.
internal fun pokeReleases(json: String): List<PluginRelease> {
    val index = org.json.JSONArray(json)
    return (0 until index.length()).mapNotNull { i ->
        val row = index.getJSONObject(i)
        val tag = row.getString("tag_name")
        if (tag !in pokeDigests || row.getBoolean("draft") || row.getBoolean("prerelease")) return@mapNotNull null
        val expected = siteRelease(VerifiedReleaseSource.PokeDaisy, tag, Instant.parse(row.getString("published_at")))
        val assets = row.getJSONArray("assets")
        val apk = (0 until assets.length()).map(assets::getJSONObject).singleOrNull { it.getString("name").endsWith(".apk") }
            ?: return@mapNotNull null
        val bytes = apk.getLong("size")
        if (apk.getString("name") != expected.asset || apk.getString("browser_download_url") != "https://pokedaisy.com/dl/$tag/${expected.asset}" ||
            bytes !in 1..MAX_VERIFIED_APP_APK_BYTES) return@mapNotNull null
        expected.copy(bytes = bytes)
    }.sortedByDescending { it.published }
}

// No upstream digest. Keep the installer's checksum requirement, including on cached releases.
// Measured from the two publisher-signed Android packages, 2026-12-16.
private val pokeDigests = mapOf(
    "v1.7.1" to "a4af0f80b1b6ec8f50e63ef66b0bd050794af250c2176ff06d4647c49fa3406d",
    "v1.7.0" to "0917f9b1fc91aab13533a41a63abcef38e3b379116674c8b44e1dc6c434c9c63",
)

// The two-day hold counts from these, as the index listed them on 2026-12-16. Its own
// published_at is ignored, so a backdated index can't end the hold early.
private val pokePublished = mapOf(
    "v1.7.1" to Instant.parse("2026-12-15T15:45:00Z"),
    "v1.7.0" to Instant.parse("2026-12-03T18:00:00Z"),
)

internal fun parseSiteRelease(json: String, source: VerifiedReleaseSource): PluginRelease? {
    val root = JSONObject(json)
    if (source == VerifiedReleaseSource.Dolphin) {
        val tag = root.getString("shortrev")
        val expected = siteRelease(source, tag, Instant.parse(root.getString("date")))
        val artifacts = root.getJSONArray("artifacts")
        val urls = (0 until artifacts.length()).map(artifacts::getJSONObject)
            .filter { it.optString("system") == "Android" }
            .map { it.getString("url") }
        require(urls.singleOrNull() == expected.url) { "Unexpected Dolphin asset" }
        return expected
    }
    if (root.optBoolean("draft") || root.optBoolean("prerelease")) return null
    return siteRelease(source, root.getString("tag_name"), Instant.parse(root.getString("published_at")))
}

internal fun siteRelease(source: VerifiedReleaseSource, tag: String, published: Instant): PluginRelease {
    val url = when (source) {
        VerifiedReleaseSource.PokeDaisy -> {
            require(tag in pokeDigests)
            // The index URL redirects here. Contact only this host, with redirects disabled.
            "https://dl.pokedaisy.com/$tag/PokeDaisy-${tag.removePrefix("v")}.apk"
        }
        VerifiedReleaseSource.Dolphin -> {
            require(Regex("[0-9]{4}[a-z]?").matches(tag))
            "https://dl.dolphin-emu.org/releases/$tag/dolphin-$tag.apk"
        }
        VerifiedReleaseSource.Ppsspp -> {
            require(Regex("""v?[0-9]+\.[0-9]+(?:\.[0-9]+)?""").matches(tag))
            val version = tag.removePrefix("v").replace('.', '_')
            "https://www.ppsspp.org/files/$version/ppsspp.apk"
        }
        VerifiedReleaseSource.Libretro -> {
            require(Regex("""v?[0-9]+\.[0-9]+\.[0-9]+""").matches(tag))
            "https://buildbot.libretro.com/stable/${tag.removePrefix("v")}/android/RetroArch_aarch64.apk"
        }
        VerifiedReleaseSource.GitHub -> error("GitHub assets come from release metadata")
        VerifiedReleaseSource.FDroidPinned -> error("A pinned F-Droid build comes from the catalog")
    }
    val poke = source == VerifiedReleaseSource.PokeDaisy
    return PluginRelease(tag, url, bytes = 0, published = if (poke) pokePublished.getValue(tag) else published,
        asset = url.substringAfterLast('/'), digest = if (poke) pokeDigests.getValue(tag) else null)
}
