package app.foldcade

import android.app.Activity
import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.annotation.MainThread
import app.foldcade.language.ApkPluginCopy
import app.foldcade.language.HostScreen
import app.foldcade.language.PluginCatalogSetting
import app.foldcade.language.PluginCatalogStatus
import app.foldcade.language.formatDownloadSize
import app.foldcade.language.held
import app.foldcade.language.showReleaseHold
import app.foldcade.language.PluginSource
import app.foldcade.language.PluginRegistry
import app.foldcade.net.PublicHttps
import app.foldcade.romm.writeDurably
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.URISyntaxException
import java.security.MessageDigest
import java.time.Instant
import app.foldcade.plugins.recomp.RecompCatalogEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal const val MAX_PLUGIN_APK_BYTES = 128L * 1024 * 1024
private const val MAX_REFUSED_RELEASES = 32
/** A hold's end is read a moment late, so the clock has certainly passed it. */
private const val HOLD_END_SLACK_MS = 1_000L
private const val HOLD_END_RETRY_MS = 30_000L
private const val DOLPHIN_CHECK_FRESH_MS = 30 * 60 * 1000L

internal const val RELEASE_LIST_MAX_BYTES = 4 * 1024 * 1024
internal const val RELEASE_LIST_PAGE_SIZE = 100
internal fun releaseListApi(source: PluginSource, page: Int = 1): String =
    "https://api.github.com/repos/${source.repository}/releases?per_page=$RELEASE_LIST_PAGE_SIZE" +
        if (page == 1) "" else "&page=$page"

internal fun latestReleaseApi(source: PluginSource): String = "https://api.github.com/repos/${source.repository}/releases/latest"

/** [versionCode] is the release's own claim, a hint for "Update available". The downloaded APK still decides. */
internal data class PluginRelease(
    val tag: String,
    val url: String,
    val bytes: Long,
    val versionCode: Long? = null,
    val body: String = "",
    val versionName: String? = null,
    val published: Instant? = null,
    val asset: String? = null,
    val digest: String? = null,
    val checksumUrl: String? = null,
    val assetUpdated: Instant? = null,
    val prerelease: Boolean = false,
    val computedSha256: String? = null,
) {
    val name: String? get() = versionName ?: tag.removePrefix("v").ifBlank { null }
}

/** Version hints may be absent or disagree with a replaced rolling asset. The asset identifies reuse. */
internal fun mayReuseStagedRelease(staged: PluginRelease?, latest: PluginRelease): Boolean =
    staged != null && staged.url == latest.url && staged.bytes == latest.bytes &&
        staged.digest == latest.digest && staged.checksumUrl == latest.checksumUrl &&
        staged.published == latest.published && staged.assetUpdated == latest.assetUpdated

internal fun restoredAutomaticSession(id: Int, automatic: Boolean): Int? = id.takeIf { automatic && it >= 0 }
internal fun shouldAbandonInstallSession(committed: Boolean?): Boolean = committed == false

private val VERSION_CODE_LINE = Regex("""versionCode:[ \t]*([1-9][0-9]{0,17})""")

/** A `versionCode: N` line in the release notes, as Foldcade's and its plugins' release scripts write it. */
internal fun releaseVersionCode(body: String): Long? =
    body.lineSequence().firstNotNullOfOrNull { VERSION_CODE_LINE.matchEntire(it.trim())?.groupValues?.get(1)?.toLongOrNull() }

/** A missing publication or asset is an ordinary empty catalog. Other malformed responses fail. */
internal enum class ReleaseChannel { Stable, Prerelease }

/** Stable wins a tie, including two releases without version hints. */
internal fun chooseRelease(stable: PluginRelease?, prerelease: PluginRelease?): PluginRelease? = when {
    stable == null -> prerelease
    prerelease == null -> stable
    (prerelease.versionCode ?: 0) > (stable.versionCode ?: 0) -> prerelease
    else -> stable
}

internal suspend fun findReleaseInPages(
    read: suspend (Int) -> String?,
    select: (String) -> PluginRelease?,
): PluginRelease? {
    var page = 1
    while (true) {
        val json = read(page) ?: return null
        select(json)?.let { return it }
        if (JSONArray(json).length() < RELEASE_LIST_PAGE_SIZE) return null
        page++
    }
}

internal fun parseFoldcadeReleaseList(json: String, source: PluginSource, includePrereleases: Boolean): PluginRelease? {
    val releases = JSONArray(json).objects().filterNot { it.optBoolean("draft") }
    val stable = releases.firstNotNullOfOrNull { parseCatalogRelease(it, source, ReleaseChannel.Stable, null) }
    if (!includePrereleases) return stable
    val prerelease = try {
        releases.firstNotNullOfOrNull { parseCatalogRelease(it, source, ReleaseChannel.Prerelease, null) }
    } catch (_: Exception) {
        null
    }
    return chooseRelease(stable, prerelease)
}

internal fun parsePluginRelease(
    json: String,
    source: PluginSource,
    channel: ReleaseChannel = ReleaseChannel.Stable,
    recomp: RecompCatalogEntry? = null,
): PluginRelease? = parseCatalogRelease(JSONObject(json), source, channel, recomp?.let { VerifiedApp(source, recomp = it) })

internal fun parseCatalogRelease(
    root: JSONObject,
    source: PluginSource,
    channel: ReleaseChannel,
    verifiedApp: VerifiedApp?,
    sdk: Int = android.os.Build.VERSION.SDK_INT,
): PluginRelease? {
    val recomp = verifiedApp?.recomp
    if (root.optBoolean("draft")) return null
    if (verifiedApp == null && channel == ReleaseChannel.Stable && root.optBoolean("prerelease")) return null
    if (channel == ReleaseChannel.Prerelease && (!root.optBoolean("prerelease") || root.optString("tag_name") != "pre-release")) return null
    val tag = root.optString("tag_name")
    if (verifiedApp != null && !verifiedApp.acceptsRelease(tag, root.optBoolean("prerelease"))) return null
    val assets = root.getJSONArray("assets").objects()
    val matches = assets.filter { asset ->
        val name = asset.optString("name")
        verifiedApp?.matchesAsset(name, sdk) ?: (name == source.asset)
    }
    if (matches.isEmpty() || (verifiedApp?.emulator != null && matches.size > 1)) return null
    require(matches.size == 1) { "Duplicate release asset" }
    val asset = matches.single()
    val assetName = asset.getString("name")
    val bytes = asset.getLong("size")
    require(bytes in 1..(verifiedApp?.maxApkBytes ?: MAX_PLUGIN_APK_BYTES)) { "Invalid asset size" }
    val url = releaseAssetUrl(asset, source, tag, verifiedApp != null)
    val digest = asset.optString("digest").takeIf { verifiedApp != null && it.startsWith("sha256:") }
        ?.removePrefix("sha256:")?.also { require(Regex("[a-f0-9]{64}").matches(it)) { "Invalid release digest" } }
    val checksum = if (recomp?.publisherChecksum == true) {
        requireNotNull(assets.singleOrNull {
            it.optString("name") in recomp.publisherChecksumNames(assetName)
        }) { "Missing or ambiguous publisher checksum" }
    } else if (verifiedApp?.emulator != null && digest == null) {
        requireNotNull(assets.singleOrNull { it.optString("name") == "$assetName.sha256" }) {
            "Missing or ambiguous release checksum"
        }
    } else null
    val checksumUrl = checksum?.let {
        require(it.getLong("size") in 1..MAX_CHECKSUM_BYTES) { "Invalid checksum file size" }
        releaseAssetUrl(it, source, tag, exactTag = true)
    }
    // The catalog's own tag is pinned to its exact asset and digest. A renamed asset there is refused.
    require(recomp == null || tag != recomp.releaseTag || assetName == recomp.releaseAsset) { "Pinned release asset changed" }
    val snapshot = recomp?.takeIf { tag == it.releaseTag && assetName == it.releaseAsset }
    require(snapshot == null || digest == null || digest == snapshot.releaseSha256) { "Pinned release digest changed" }
    // A verified app's download is always checked against a published or pinned checksum, never its signer alone.
    require(verifiedApp == null || snapshot != null || digest != null || checksumUrl != null) { "Missing release checksum" }
    val body = if (verifiedApp?.emulator != null || root.isNull("body")) "" else root.optString("body")
    val name = body.lineSequence().firstOrNull { it.startsWith("versionName:") }?.substringAfter(':')?.trim()?.ifBlank { null }
    return PluginRelease(
        tag, url, bytes, snapshot?.versionCode ?: releaseVersionCode(body).takeIf { recomp == null }, body,
        snapshot?.versionName ?: name ?: verifiedApp?.emulator?.let { releaseNameVersion(root.optString("name"), it.title) }
            ?: tag.removePrefix("v").removeSuffix("-stable").takeIf { recomp?.sameCodeRelease == true },
        published = verifiedApp?.let { Instant.parse(root.getString("published_at")) },
        asset = assetName, digest = snapshot?.releaseSha256 ?: digest, checksumUrl = checksumUrl,
        assetUpdated = verifiedApp?.let { listOfNotNull(asset.updatedAt(), checksum?.updatedAt()).maxOrNull() },
        prerelease = root.optBoolean("prerelease"),
    )
}

private fun JSONObject.updatedAt(): Instant? =
    optString("updated_at").takeUnless { it.isBlank() || it == "null" }?.let(Instant::parse)

private fun releaseAssetUrl(asset: JSONObject, source: PluginSource, tag: String, exactTag: Boolean): String {
    val url = asset.getString("browser_download_url")
    val uri = URI(url)
    val name = asset.getString("name")
    val base = "/${source.repository}/releases/download/"
    require(uri.scheme == "https" && uri.host == "github.com" && uri.port == -1 && uri.rawUserInfo == null &&
        uri.rawFragment == null && uri.rawQuery == null && uri.rawPath.startsWith(base) &&
        uri.rawPath.endsWith("/$name") && uri.rawPath.split('/').none { it == "." || it == ".." }) { "Unexpected release URL" }
    if (exactTag) {
        require(tag.isNotBlank() && uri.path == "$base$tag/$name" && uri.path.split('/').none { it in setOf(".", "..") }) {
            "Unexpected release tag in asset URL"
        }
    }
    return url
}

internal fun parseRecompReleases(
    json: String,
    source: PluginSource,
    recomp: RecompCatalogEntry,
    eligible: (PluginRelease) -> Boolean = { true },
): PluginRelease? =
    parseVerifiedAppReleases(json, VerifiedApp(source, recomp = recomp), eligible = eligible)

/** The newest valid, [eligible] release on the page, whatever its hold. Throws when none qualifies and one failed parsing. */
internal fun parseVerifiedAppReleases(
    json: String,
    app: VerifiedApp,
    sdk: Int = android.os.Build.VERSION.SDK_INT,
    eligible: (PluginRelease) -> Boolean = { true },
): PluginRelease? {
    val found = parseVerifiedAppCandidates(json, app, sdk)
    return found.releases.firstOrNull(eligible) ?: found.failure?.let { throw it }
}

/** A page's releases that pass parsing, newest first, the first failure, and when each skipped one was published. */
internal class VerifiedReleaseCandidates(
    val releases: List<PluginRelease>,
    val failure: EmulatorReleaseValidationException?,
    val skippedPublished: List<Instant?> = emptyList(),
)

/**
 * Every release on the page a verified app could take, newest first. One that fails parsing (asset,
 * checksum file, URL or pinned digest) is skipped, never repaired: an older one may still qualify.
 */
internal fun parseVerifiedAppCandidates(
    json: String,
    app: VerifiedApp,
    sdk: Int = android.os.Build.VERSION.SDK_INT,
): VerifiedReleaseCandidates {
    val page = JSONArray(json).objects()
    val candidates = if (app.emulator == null) page else page.take(app.releasePageSize)
    val releases = candidates
        .filter { !it.optBoolean("draft") && app.acceptsRelease(it.optString("tag_name"), it.optBoolean("prerelease")) }
        // Newest first, so the failure reported is the newest one's. A bad timestamp sorts last and fails below.
        .sortedByDescending { runCatching { Instant.parse(it.getString("published_at")) }.getOrNull() ?: Instant.MIN }
    var firstFailure: EmulatorReleaseValidationException? = null
    val skipped = mutableListOf<Instant?>()
    val parsed = releases.mapNotNull { release ->
        try {
            parseCatalogRelease(release, app.source, ReleaseChannel.Stable, app, sdk)
        } catch (failure: Exception) {
            val detail = when (failure) {
                is IllegalArgumentException -> failure.message ?: ApkPluginCopy.verificationFailed
                is URISyntaxException -> "Unexpected release URL"
                is JSONException, is java.time.format.DateTimeParseException -> ApkPluginCopy.verificationFailed
                else -> throw failure
            }
            if (firstFailure == null) firstFailure = EmulatorReleaseValidationException(detail, failure)
            skipped += runCatching { Instant.parse(release.getString("published_at")) }.getOrNull()
            null
        }
    }
    return VerifiedReleaseCandidates(parsed, firstFailure, skipped)
}

/** No release of a verified app passed parsing. [detail] is for logs and tests; the row says it plainly. */
internal class EmulatorReleaseValidationException(val detail: String, cause: Exception) :
    IllegalArgumentException(detail, cause)

internal fun sonicReleaseIsNewer(candidate: String?, installed: String?): Boolean {
    fun parts(value: String?): List<Int>? {
        val version = value?.let { Regex("""^v?(\d+)\.(\d+)\.(\d+)\.(\d+)""").find(it) } ?: return null
        return version.groupValues.drop(1).map { it.toIntOrNull() ?: return null }
    }
    val next = parts(candidate) ?: return false
    val current = parts(installed) ?: return false
    val difference = next.zip(current).firstOrNull { it.first != it.second }
    if (difference != null) return difference.first > difference.second
    val preview = Regex("[-. ](?:preview|test|beta|rc)", RegexOption.IGNORE_CASE)
    return preview.containsMatchIn(installed.orEmpty()) && !preview.containsMatchIn(candidate.orEmpty())
}

internal fun pokeAlreadyInstalled(tag: String, installed: String?): Boolean {
    fun parts(version: String) = version.removePrefix("v").split('.').map { it.toIntOrNull() }
    val candidate = parts(tag)
    val current = parts(installed ?: return false)
    if (null in candidate || null in current) return false
    for (i in 0 until maxOf(candidate.size, current.size)) {
        val comparison = (current.getOrNull(i) ?: 0).compareTo(candidate.getOrNull(i) ?: 0)
        if (comparison != 0) return comparison > 0
    }
    return true
}

private fun mareshineWouldDowngrade(candidate: String?, installed: String?): Boolean {
    fun parts(value: String?): List<Int>? {
        val version = value?.let { Regex("""^v?(\d+)\.(\d+)\.(\d+)""").find(it) } ?: return null
        return version.groupValues.drop(1).map { it.toIntOrNull() ?: return null }
    }
    val next = parts(candidate) ?: return false
    val current = parts(installed) ?: return false
    return next.zip(current).firstOrNull { it.first != it.second }?.let { it.first < it.second } ?: false
}

/** What a check can say from release metadata alone. */
internal fun releaseStatus(release: PluginRelease?, installedCode: Long?): PluginCatalogStatus = when {
    release == null -> PluginCatalogStatus.NotPublished
    installedCode == null || release.versionCode == null -> PluginCatalogStatus.Ready
    release.versionCode > installedCode -> PluginCatalogStatus.UpdateAvailable
    else -> PluginCatalogStatus.Current
}

/**
 * What a status shown earlier should become now, or null to keep it. It changes only for news:
 * Android allowed installs while the row asked for that, or the installed version is no longer
 * the one the status was worked out against (installed, updated or removed some other way).
 * That keeps an install result and Not published. Installed stays while the plugin is there,
 * so discovery can still move on to its consent, however late Android reports the package.
 * A running check, download or install is never interrupted, except an install whose Android
 * session has gone without a word: Android does not always report a declined confirmation, so
 * the version installed then says whether it took. Declined, the release is offered again as before.
 */
internal fun reassessedStatus(
    current: PluginCatalogSetting,
    assessedCode: Long?,
    installedCode: Long?,
    installsAllowed: Boolean,
    release: PluginRelease?,
    sessionGone: Boolean = false,
    /**
     * An attempt was settled as declined because its session went quietly. Android may report
     * the new package a little after the session goes, so a version change seen later is that
     * install arriving, not an update made some other way.
     */
    quietAttempt: Boolean = false,
    statusForRelease: (PluginRelease?, Long?) -> PluginCatalogStatus = ::releaseStatus,
    installedVersionChanged: Boolean = installedCode != assessedCode,
): PluginCatalogStatus? = when {
    current.status == PluginCatalogStatus.Installing && sessionGone ->
        if (installedCode != null && installedVersionChanged) PluginCatalogStatus.Installed else statusForRelease(release, installedCode)
    current.busy -> null
    quietAttempt && installedCode != null && installedVersionChanged -> PluginCatalogStatus.Installed
    // Removed only once a version it was recorded with has gone; a first install Android has not reported yet is still Installed.
    current.status == PluginCatalogStatus.Installed -> when {
        installedCode == null && assessedCode != null -> statusForRelease(release, null)
        // Android has now reported the package: record its version, still Installed.
        installedCode != null && assessedCode == null -> PluginCatalogStatus.Installed
        else -> null
    }
    current.status == PluginCatalogStatus.NeedsPermission && installsAllowed -> statusForRelease(release, installedCode)
    release != null && installedVersionChanged -> statusForRelease(release, installedCode)
    else -> null
}

internal fun signersMatch(source: PluginSource, signers: Set<String>): Boolean =
    source.signers.isNotEmpty() && signers == source.signers

internal data class PluginArchive(val packageName: String, val versionCode: Long, val signers: Set<String>)
internal enum class PluginVerification { Verified, WrongPackage, NotNewer, WrongSigner }

internal enum class VerifiedAppRefusal(val message: String) {
    Unreadable(ApkPluginCopy.verificationFailed),
    Checksum("The download didn’t match the checksum Foldcade expects. Foldcade blocked the installation."),
    Package("This download belongs to a different app. Foldcade blocked the installation."),
    Signer(VERIFIED_APK_SIGNER_MISMATCH),
}

internal fun stagedArchiveRefusal(source: PluginSource, archive: PluginArchive?): VerifiedAppRefusal? = when {
    archive == null -> VerifiedAppRefusal.Unreadable
    archive.packageName != source.packageName -> VerifiedAppRefusal.Package
    !signersMatch(source, archive.signers) -> VerifiedAppRefusal.Signer
    else -> null
}

private class ReleaseChecksumMismatch : IOException()

/** The SHA-256 of a downloaded APK, as lowercase hex. */
internal fun apkSha256(input: java.io.InputStream): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        digest.update(buffer, 0, count)
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

/**
 * Only these three publisher sites omit APK checksums. Their canonical HTTPS downloads forbid
 * redirects and still require the two-day hold, size cap, package and private signing-key pin.
 * A public key (Hokkaido) can never substitute for a release checksum.
 */
private val VerifiedApp.publisherOmitsChecksum: Boolean
    get() = emulator != null && !emulator.publicSigner && when (releaseSource) {
        VerifiedReleaseSource.Dolphin -> id == "dolphin"
        VerifiedReleaseSource.Ppsspp -> id == "ppsspp"
        VerifiedReleaseSource.Libretro -> id == "retroarch"
        else -> false
    }

internal val VerifiedApp.requiresReleaseChecksum get() = emulator != null && !publisherOmitsChecksum

// Older builds persisted a checksum refusal even when the site published no checksum.
// Discard only that refusal so the same release can be downloaded and checked again.
internal fun VerifiedApp.keepSavedRefusal(reason: VerifiedAppRefusal): Boolean =
    reason != VerifiedAppRefusal.Checksum || !publisherOmitsChecksum

/**
 * Whether a downloaded APK whose SHA-256 is [actual] is the one its release names: it equals every checksum the
 * release publishes ([expected]: GitHub's asset digest and any checksum file). [required] refuses a download with
 * none, as for every catalog emulator but the three publisher-site ones. Its signer has no say here: a key anyone can use, such as a public debug key,
 * can sign any APK, so a matching signer never stands in for the checksum.
 */
internal fun apkMatchesReleaseDigests(expected: List<String>, actual: String, required: Boolean): Boolean =
    (expected.isNotEmpty() || !required) && expected.all { it.equals(actual, ignoreCase = true) }

/** The registry's pinned signers decide trust, exactly: one extra or missing signer refuses the APK. */
internal fun verifyPluginArchive(
    archive: PluginArchive,
    installedCode: Long?,
    source: PluginSource,
    allowSameCode: Boolean = false,
): PluginVerification = when {
    archive.packageName != source.packageName -> PluginVerification.WrongPackage
    !signersMatch(source, archive.signers) -> PluginVerification.WrongSigner
    archive.versionCode <= 0 || (installedCode != null && (archive.versionCode < installedCode || archive.versionCode == installedCode && !allowSameCode)) -> PluginVerification.NotNewer
    else -> PluginVerification.Verified
}

/**
 * One [PluginSource]’s releases: checks, verified staging, and installs. One job runs at a time.
 * Catalog downloads are public HTTPS. APK contents, rather than a release tag, decide update and trust.
 */
internal class ApkPluginCatalog(
    private val context: Context,
    private val scope: CoroutineScope,
    val source: PluginSource,
    private val github: GitHubReleaseChecks,
    val verifiedApp: VerifiedApp? = null,
    private val autoUpdateEnabled: () -> Boolean = { false },
    private val includePrereleases: () -> Boolean = { false },
    private val onRelease: suspend (PluginRelease) -> Unit = {},
    private val onStaged: () -> Unit = {},
    private val automaticAllowed: () -> Boolean = { false },
    private val publish: (PluginCatalogSetting) -> Unit,
) {
    private val device get() = (context.applicationContext as? FoldcadeApp)?.deviceControl
    val canInstallViaDevice: Boolean get() = device?.canInstall(source.packageName) == true

    val usesGitHubReleaseChecks = verifiedApp?.releaseSource !in setOf(VerifiedReleaseSource.Dolphin, VerifiedReleaseSource.PokeDaisy, VerifiedReleaseSource.FDroidPinned)

    /** A cached first page is enough to let the scheduler continue an incomplete search. */
    @Volatile var hasReadRecompReleaseList = false
        private set

    @Volatile private var work: Job? = null
    /**
     * Self-update waits for plugin downloads, staging, automatic commits and their Android results. A manual
     * confirmation the player left open does not hold it: that can wait for weeks, and the installed version
     * settles it after a restart anyway.
     */
    val installInFlight: Boolean get() = work?.isActive == true || (verifiedApp == null && session != null && automaticSession)
    // The catalog covers verification before dispatch. The worker may outlive the catalog timeout.
    val deviceInstallInFlight: Boolean get() = device?.installing(source.packageName) == true ||
        (work?.isActive == true && state.status == PluginCatalogStatus.Installing && canInstallViaDevice)
    /**
     * Nothing of the last attempt still runs or waits on an answer, so its status is its outcome. A device
     * plugin's worker can outlive its timeout and still install; [DeviceControl] reports when it ends.
     */
    val attemptSettled: Boolean get() = work?.isActive != true && session == null && !state.busy &&
        device?.installing(source.packageName) != true
    val confirmationInFlight: Boolean get() = state.asking != null || openingAutomaticConfirmation
    @Volatile private var openingAutomaticConfirmation = false
    private var release: PluginRelease? = null
    private var stagedRelease: PluginRelease? = null
    private var verifiedRelease: PluginRelease? = null
    private var refusedRelease: Pair<PluginRelease, VerifiedAppRefusal>? = null
    /** Releases whose download failed verification. The choice skips them, so an older one can stand in. */
    private val refusedReleases = mutableListOf<Pair<PluginRelease, VerifiedAppRefusal>>()
    /**
     * A verified app's releases from the last check that passed parsing, newest first. [release] is chosen
     * from them by [rechoose], again whenever a hold ends, so that needs no request.
     */
    @Volatile private var candidates: List<PluginRelease> = emptyList()
    @Volatile private var skippedPublished: List<Instant?> = emptyList()
    /** The newest candidate newer than [release] still in its first two days. */
    @Volatile private var newerHeld: PluginRelease? = null
    private var holdTimer: Job? = null
    private var holdTimerAt: Long? = null
    private var state = PluginCatalogSetting()
    private var publishedState = false
    private var statusDetail: String? = null
    /** When the last check read GitHub's answer, in [SystemClock.elapsedRealtime] time. */
    @Volatile private var checkedAt: Long? = null
    @Volatile private var dolphinCheckedAt: Long? = null
    /** The installed versionCode [state] was worked out against. */
    private var assessedCode: Long? = null
    private var assessedName: String? = null
    /** The Android install session waiting on the player's confirmation, until it reports or goes. */
    @Volatile private var session: Int? = null

    /** The last attempt's session went without a report; see [reassessedStatus]'s quietAttempt. */
    private var quietAttempt = false
    private val stagedFile = File(context.noBackupFilesDir, "updates/${source.packageName}.apk")
    private val stagedInfo = File(context.noBackupFilesDir, "updates/${source.packageName}.json")
    private val verifiedInfo = File(context.noBackupFilesDir, "updates/${source.packageName}.verified.json")
    internal val storageFile: File get() = stagedFile
    @Volatile private var storageClearing = false
    internal val storageBusy: Boolean get() = storageClearing || work?.isActive == true || session != null

    internal suspend fun clearStorage(file: StorageDiskFile): Boolean {
        val reserved = withContext(Dispatchers.Main.immediate) {
            if (storageBusy) false else { storageClearing = true; true }
        }
        if (!reserved) return false
        try {
            val removed = withContext(Dispatchers.IO) { storageRead { file.delete() } == true }
            if (!removed) return false
            withContext(Dispatchers.IO) { stagedInfo.delete() }
            withContext(Dispatchers.Main.immediate) { clearStagedInfo() }
            return true
        } finally {
            withContext(Dispatchers.Main.immediate) {
                storageClearing = false
                onStaged()
            }
        }
    }

    var stagedCode: Long? = null
        private set
    var stagedName: String? = null
        private set
    var stagedAt: Long = 0
        private set
    var needsConfirmation: Boolean = false
        private set
    private var automaticSession = false
    private var attemptedAutomatically = false
    private val awake by lazy { DownloadAwake(context) }

    init {
        if (verifiedApp != null) {
            try {
                val saved = JSONObject(verifiedInfo.readText())
                check(saved.getString("signer") == verifiedApp.signerSha256)
                // Older metadata recorded only pre-releases refused for their signer.
                saved.optJSONArray("refusedPrereleases")?.objects()?.mapNotNullTo(refusedReleases) { refused ->
                    val reason = runCatching { VerifiedAppRefusal.valueOf(refused.getString("refusal")) }
                        .getOrDefault(VerifiedAppRefusal.Signer)
                    if (!verifiedApp.keepSavedRefusal(reason)) return@mapNotNullTo null
                    runCatching { parseSavedRelease(refused, ReleaseChannel.Stable) }.getOrNull()?.let { it to reason }
                }
                val prior = parseSavedRelease(JSONObject(saved.getString("release")), ReleaseChannel.Stable)
                if (prior != null) {
                    if (saved.has("refusal")) {
                        val reason = VerifiedAppRefusal.valueOf(saved.getString("refusal"))
                        if (verifiedApp.keepSavedRefusal(reason)) refusedRelease = prior to reason
                    } else verifiedRelease = prior.copy(versionCode = saved.getLong("code"), versionName = saved.getString("name"),
                        computedSha256 = saved.optString("computedSha256").takeIf(String::isNotEmpty))
                }
            } catch (_: Exception) { }
        }
        try {
            val saved = JSONObject(stagedInfo.readText())
            if (stagedFile.isFile) {
                if (verifiedApp != null) check(saved.getString("signer") == verifiedApp.signerSha256)
                release = parseSavedRelease(JSONObject(saved.getString("release")),
                    if (verifiedApp == null && saved.optBoolean("prerelease")) ReleaseChannel.Prerelease else ReleaseChannel.Stable)
                stagedCode = saved.getLong("code")
                stagedName = saved.getString("name")
                release = release?.copy(versionCode = stagedCode, versionName = stagedName,
                    computedSha256 = saved.optString("computedSha256").takeIf(String::isNotEmpty))
                stagedRelease = release
                verifiedRelease = release
                stagedAt = saved.optLong("atMillis", System.currentTimeMillis())
                needsConfirmation = saved.optBoolean("confirmation")
                automaticSession = saved.optBoolean("automatic")
                val previousSession = saved.optInt("session", -1)
                session = restoredAutomaticSession(previousSession, automaticSession || verifiedApp != null)
                assessedName = saved.optString("assessedName").takeIf(String::isNotEmpty)
                assessedCode = if (saved.has("assessedCode") && !saved.isNull("assessedCode")) saved.getLong("assessedCode") else null
                // Forget manual confirmations from older metadata; they are reassessed by installed version.
                if (verifiedApp == null && !automaticSession && previousSession >= 0) saveStaged()
                abandonUncommittedSession()
                session?.takeIf { verifiedApp != null }?.let { id ->
                    if (context.packageManager.packageInstaller.getSessionInfo(id)?.isActive != true) {
                        // A confirmation belonging to an earlier launch stays available as a notice.
                        abandonConfirmation(id)
                        saveStaged()
                    }
                }
                if (session != null) state = PluginCatalogSetting(PluginCatalogStatus.Installing, installed = assessedCode != null)
                else state = PluginCatalogSetting(observedReleaseStatus(release, assessedCode), installed = assessedCode != null)
            }
        } catch (_: Exception) { clearStaged() }
    }

    private fun parseSavedRelease(root: JSONObject, channel: ReleaseChannel): PluginRelease? {
        val policy = verifiedApp
        if (policy?.releaseSource == VerifiedReleaseSource.FDroidPinned) {
            // Metadata from an earlier pin describes another build: it must not lend this one its version or refusal.
            val pinned = checkNotNull(policy.emulator).pinnedRelease()
            require(root.getJSONArray("assets").getJSONObject(0).optString("name") == pinned.asset) { "Saved build isn't the pinned one" }
            return pinned
        }
        if (policy?.releaseSource == VerifiedReleaseSource.PokeDaisy) {
            val expected = siteRelease(policy.releaseSource, root.getString("tag_name"), Instant.parse(root.getString("published_at")))
            val asset = root.getJSONArray("assets").getJSONObject(0)
            require(asset.getString("name") == expected.asset && asset.getString("browser_download_url") == expected.url)
            return expected.copy(bytes = asset.getLong("size").also { require(it in 1..MAX_VERIFIED_APP_APK_BYTES) })
        }
        if (policy != null && policy.releaseSource != VerifiedReleaseSource.GitHub) {
            return siteRelease(policy.releaseSource, root.getString("tag_name"), Instant.parse(root.getString("published_at")))
        }
        return parseCatalogRelease(root, source, channel, policy)
    }

    private fun releaseMetadata(latest: PluginRelease): JSONObject {
        val asset = latest.asset ?: source.asset
        val prerelease = latest.prerelease || (verifiedApp == null && latest.tag == "pre-release")
        val assets = JSONArray().put(JSONObject()
            .put("name", asset).put("size", latest.bytes).put("browser_download_url", latest.url)
            .put("digest", latest.digest?.let { "sha256:$it" })
            .put("updated_at", latest.assetUpdated?.toString()))
        latest.checksumUrl?.let { url ->
            assets.put(JSONObject().put("name", url.substringAfterLast('/')).put("size", MAX_CHECKSUM_BYTES)
                .put("browser_download_url", url))
        }
        return JSONObject().put("tag_name", latest.tag).put("body", latest.body)
            .put("published_at", latest.published?.toString())
            .put("prerelease", prerelease).put("assets", assets)
    }

    private fun rememberVerified(latest: PluginRelease) {
        if (verifiedApp == null) return
        val previous = verifiedRelease
        verifiedRelease = latest
        release = latest
        val wasRefused = refusedRelease != null
        refusedRelease = null
        if (!wasRefused && previous == latest) return
        val saved = JSONObject().put("release", releaseMetadata(latest).toString())
            .put("code", latest.versionCode).put("name", latest.name ?: latest.tag).put("signer", verifiedApp.signerSha256)
            .put("computedSha256", latest.computedSha256)
        writeVerifiedInfo(saved)
    }

    private fun writeVerifiedInfo(saved: JSONObject) {
        if (refusedReleases.isNotEmpty()) {
            val refused = JSONArray()
            refusedReleases.forEach { (release, reason) -> refused.put(releaseMetadata(release).put("refusal", reason.name)) }
            saved.put("refusedPrereleases", refused)
        }
        writeReleaseInfo(verifiedInfo, saved)
    }

    private suspend fun refuseAndRemember(tried: MutableList<PluginRelease>, latest: PluginRelease, reason: VerifiedAppRefusal) {
        tried += latest
        refuse(latest, reason)
    }

    private suspend fun refuse(latest: PluginRelease, reason: VerifiedAppRefusal) {
        if (verifiedApp != null) {
            refusedRelease = latest to reason
            if (refusedReleases.none { mayReuseStagedRelease(it.first, latest) }) {
                refusedReleases.add(latest to reason)
                while (refusedReleases.size > MAX_REFUSED_RELEASES) refusedReleases.removeAt(0)
            }
            if (mayReuseStagedRelease(verifiedRelease, latest)) verifiedRelease = null
            val saved = JSONObject().put("release", releaseMetadata(latest).toString())
                .put("refusal", reason.name).put("signer", verifiedApp.signerSha256)
            writeVerifiedInfo(saved)
        }
        clearStaged()
        show(PluginCatalogStatus.Failed, detail = if (verifiedApp == null) ApkPluginCopy.verificationFailed else reason.message)
    }

    private fun refusalFor(latest: PluginRelease): VerifiedAppRefusal? =
        refusedRelease?.takeIf { mayReuseStagedRelease(it.first, latest) }?.second
            ?: refusedReleases.firstOrNull { mayReuseStagedRelease(it.first, latest) }?.second

    /** Remembers a check's candidates and chooses among them. */
    private fun choose(found: List<PluginRelease>, skipped: List<Instant?>): PluginRelease? {
        candidates = found
        skippedPublished = skipped
        return rechoose()
    }

    /** The newest candidate past its hold and not refused, at this moment. See [chooseVerifiedRelease]. */
    private fun rechoose(alsoRefused: List<PluginRelease> = emptyList()): PluginRelease? {
        val choice = chooseVerifiedRelease(candidates, System.currentTimeMillis()) { candidate ->
            refusalFor(candidate) != null || alsoRefused.any { mayReuseStagedRelease(it, candidate) }
        }
        newerHeld = choice.newerHeld
        return choice.release
    }

    /** A release this app already downloaded and verified keeps the version that download read. */
    private fun withVerifiedVersion(latest: PluginRelease): PluginRelease =
        listOfNotNull(verifiedRelease, stagedRelease).firstOrNull { verifiedApp != null && mayReuseStagedRelease(it, latest) }
            ?.let { latest.copy(versionCode = it.versionCode, versionName = it.versionName) }
            ?: installedLargeRelease(latest) ?: latest

    /** See [largeReleaseAsInstalled]. Only for an entry that opted in to a large download. */
    private fun installedLargeRelease(latest: PluginRelease): PluginRelease? {
        if (verifiedApp?.largeDownload != true) return null
        val info = installedInfo() ?: return null
        return largeReleaseAsInstalled(latest, info.longVersionCode, info.versionName, info.lastUpdateTime,
            signersMatch(source, info.signerDigests()))
    }

    private fun saveStaged() {
        val latest = stagedRelease ?: return
        val root = releaseMetadata(latest)
        val saved = JSONObject().put("release", root.toString()).put("prerelease", root.optBoolean("prerelease"))
            .put("code", stagedCode).put("name", stagedName).put("confirmation", needsConfirmation)
            .put("signer", verifiedApp?.signerSha256).put("computedSha256", latest.computedSha256)
            .put("atMillis", stagedAt).put("session", session.takeIf { automaticSession || verifiedApp != null } ?: -1)
            .put("automatic", automaticSession).put("assessedCode", assessedCode).put("assessedName", assessedName)
        writeReleaseInfo(stagedInfo, saved)
    }

    private fun writeReleaseInfo(file: File, saved: JSONObject) {
        file.parentFile?.mkdirs()
        try { writeDurably(file.toPath(), saved.toString().toByteArray()) }
        catch (failure: IOException) { Log.w("FoldcadeUpdates", "Release metadata not saved: ${source.packageName}", failure) }
    }

    /** A process can die after copying a session but before commit. Keep the APK and retry later. */
    private fun abandonUncommittedSession(): Boolean {
        if (verifiedApp == null && !automaticSession) return false
        val id = session ?: return false
        val installer = context.packageManager.packageInstaller
        val info = installer.getSessionInfo(id)
        if (!shouldAbandonInstallSession(info?.isCommitted)) return false
        try { installer.abandonSession(id) } catch (failure: RuntimeException) {
            Log.w("FoldcadeUpdates", "Could not abandon stale install session", failure)
        }
        session = null
        automaticSession = false
        attemptedAutomatically = false
        saveStaged()
        return true
    }

    private fun clearStagedInfo() {
        stagedCode = null
        stagedRelease = null
        stagedAt = 0
        stagedName = null
        needsConfirmation = false
    }

    private fun clearStaged() {
        clearStagedInfo()
        stagedFile.delete()
        stagedInfo.delete()
    }

    /**
     * The scheduler owns retries. A gate change never retries the same failed install. [scheduled] marks the
     * scheduler's own pass: only it may download a large release just to read its version, and only on Wi-Fi.
     */
    suspend fun automaticCheck(
        automatic: Boolean,
        onlyIfStale: Boolean = false,
        cacheOnly: Boolean = false,
        searchOlderReleases: Boolean = false,
        scheduled: Boolean = false,
    ): Boolean {
        withContext(Dispatchers.Main.immediate) {
            attemptedAutomatically = false
            startReleaseCheck(onlyIfStale, cacheOnly, scope, searchOlderReleases)
        }
        work?.join()
        if (checkedAt == null) return false
        if (!cacheOnly && (automatic || verifiedApp != null) && installedCode() != null) {
            withContext(Dispatchers.Main.immediate) {
                val latest = release ?: return@withContext
                val staged = verifiedApp != null && mayReuseStagedRelease(stagedRelease, latest)
                val wouldStage = !staged && state.status in setOf(PluginCatalogStatus.Ready, PluginCatalogStatus.UpdateAvailable) &&
                    state.holdUntilMillis == null && state.installedSignerMatches != false && state.releaseSignerMatches != false
                // A large release is downloaded only to read its version by the scheduler, and only on Wi-Fi. Opening its
                // page or pressing A never starts one unasked; the row offers the download with its size instead.
                val large = verifiedApp?.largeDownload == true
                val metered = large && scheduled && onMeteredNetwork()
                if (wouldStage && (!large || scheduled && !metered)) {
                    install(automatic = true, stageOnly = true, searchOlderReleases = searchOlderReleases)
                } else if (large) showFor(state.status, assessedCode, state.progress, statusDetail)
            }
            work?.join()
        }
        return true
    }

    /** A channel change during a download takes effect as soon as that work has finished. */
    fun channelChanged() {
        scope.launch {
            work?.join()
            withContext(Dispatchers.Main.immediate) { checkRelease() }
            work?.join()
            withContext(Dispatchers.Main.immediate) { onStaged() }
        }
    }

    /** Main thread, only after the coordinator has opened the quiet-moment gate. */
    fun installAutomatically() {
        if (stagedCode == null || needsConfirmation || attemptedAutomatically || state.busy || work?.isActive == true) return
        if (verifiedApp == null && stagedRelease?.tag == "pre-release" && !includePrereleases()) return
        // A check since staging (About opening, a channel change) may have found a newer release: take that one.
        // The gate is read again just before commit, so the download it needs first cannot catch a game.
        val latest = release
        if (verifiedApp != null) {
            if (latest == null || !canOfferStagedApp(latest)) return
            if (!mayAutoUpdateVerifiedApp(autoUpdateEnabled(), installedSignerMatches(), latest.holdUntil())) return
        }
        attemptedAutomatically = true
        install(automatic = true, useStaged = latest == null || mayReuseStagedRelease(stagedRelease, latest))
    }

    /** Automatic confirmation is reported by a receiver, so no activity can cover a game. */
    fun pendingConfirmation(sessionId: Int) {
        if (session != sessionId || !automaticSession) return
        deferConfirmation(sessionId)
    }

    private fun deferConfirmation(sessionId: Int) {
        abandonConfirmation(sessionId)
        saveStaged()
        val code = installedCode()
        showFor(if (verifiedApp == null) PluginCatalogStatus.UpdateAvailable else observedReleaseStatus(release, code), code)
        onStaged()
    }

    private fun abandonConfirmation(sessionId: Int) {
        session = null
        try { context.packageManager.packageInstaller.abandonSession(sessionId) } catch (_: RuntimeException) { }
        needsConfirmation = true
    }

    /** A deferred or stale install callback must not open a verified app confirmation. */
    fun acceptVerifiedAppConfirmation(sessionId: Int): Boolean {
        if (verifiedApp == null) return true
        if (session != sessionId) return false
        if (release?.let { verifiedAppInstallAllowed(it, automaticSession, automaticSession || assessedCode != null) } != true) {
            deferConfirmation(sessionId)
            return false
        }
        return true
    }

    private fun installedInfo(): android.content.pm.PackageInfo? = try {
        context.packageManager.getPackageInfo(source.packageName, if (verifiedApp == null) 0 else PackageManager.GET_SIGNING_CERTIFICATES)
    } catch (_: PackageManager.NameNotFoundException) { null }

    private fun installedCode(): Long? = installedInfo()?.longVersionCode

    private fun observedReleaseStatus(latest: PluginRelease?, code: Long?): PluginCatalogStatus {
        if (latest == null || code == null) return releaseStatus(latest, code)
        if (verifiedApp?.id == "mareshine" && mareshineWouldDowngrade(latest.name, installedInfo()?.versionName)) {
            return PluginCatalogStatus.Current
        }
        if (verifiedApp?.sameCodeRelease != true) return releaseStatus(latest, code)
        if (latest.versionCode?.let { it < code } == true) return PluginCatalogStatus.Current
        return if (sonicReleaseIsNewer(latest.name, installedInfo()?.versionName)) PluginCatalogStatus.UpdateAvailable
        else PluginCatalogStatus.Current
    }

    private fun installedIsCurrent(code: Long, candidateCode: Long, candidateName: String?): Boolean =
        code > candidateCode || (code == candidateCode &&
            !(verifiedApp?.sameCodeRelease == true && sonicReleaseIsNewer(candidateName, installedInfo()?.versionName))) ||
            (verifiedApp?.id == "mareshine" && mareshineWouldDowngrade(candidateName, installedInfo()?.versionName))

    private fun installedSignerMatches(): Boolean? = installedInfo()?.let { signersMatch(source, it.signerDigests()) }

    fun managesEmulatorUpdates() = verifiedApp?.emulator != null && autoUpdateEnabled() && installedSignerMatches() == true

    /** The catalog's own build of this emulator: its pinned signer, whoever installed it. */
    fun installedFromCatalog() = verifiedApp?.emulator != null && installedSignerMatches() == true

    fun canReplaceEmulator(): Boolean = verifiedApp?.emulator != null && installedSignerMatches() == false

    private fun PluginRelease.holdUntil(): Long? = verifiedReleaseHoldUntil(this, System.currentTimeMillis())

    /**
     * Main thread. Reads the policy again, and once a hold has ended, chooses again from the last check's
     * releases, so a newer release that has just cleared is offered without a request or a restart.
     */
    fun refreshPolicy() {
        if (verifiedApp == null) return
        if (!state.busy && work?.isActive != true && candidates.isNotEmpty()) {
            val chosen = rechoose()?.let(::withVerifiedVersion)
            val current = release
            if (chosen != null && (current == null || !mayReuseStagedRelease(current, chosen))) {
                release = chosen
                val code = installedCode()
                val refusal = refusalFor(chosen)
                if (refusal != null) showFor(PluginCatalogStatus.Failed, code, detail = refusal.message)
                else showFor(observedReleaseStatus(chosen, code), code)
                onStaged()
                return
            }
        }
        showFor(state.status, installedCode(), state.progress, statusDetail)
    }

    fun canNotify(): Boolean {
        val latest = release ?: return false
        val code = stagedCode ?: return false
        if (verifiedApp == null || work?.isActive == true || deviceInstallInFlight || session != null ||
            openingAutomaticConfirmation || latest.holdUntil() != null ||
            !canOfferStagedApp(latest)) return false
        val installed = installedInfo() ?: return false
        return !installedIsCurrent(installed.longVersionCode, code, stagedName) && signersMatch(source, installed.signerDigests())
    }

    private fun canOfferStagedApp(latest: PluginRelease): Boolean =
        refusalFor(latest) == null && mayReuseStagedRelease(stagedRelease, latest)

    private suspend fun show(status: PluginCatalogStatus, progress: Int? = null, detail: String? = null) = withContext(Dispatchers.Main.immediate) {
        showFor(status, installedCode(), progress, detail)
    }

    /** A status chosen from the installed version [code], recorded with that same reading. */
    private suspend fun showChosen(status: PluginCatalogStatus, code: Long?) = withContext(Dispatchers.Main.immediate) {
        showFor(status, code)
    }

    /** Main thread only. [code] is the installed version [status] was worked out against. */
    private fun showFor(status: PluginCatalogStatus, code: Long?, progress: Int? = null, detail: String? = null) {
        assessedCode = code
        statusDetail = detail
        val info = verifiedApp?.let { installedInfo() }
        assessedName = info?.versionName
        val signerMatches = info?.let { signersMatch(source, it.signerDigests()) }
        val latest = release
        val releaseSignerMatches = latest?.let {
            when {
                refusalFor(it) == VerifiedAppRefusal.Signer -> false
                mayReuseStagedRelease(verifiedRelease, it) -> true
                else -> null
            }
        }
        val held = newerHeld?.takeUnless {
            verifiedApp?.releaseSource == VerifiedReleaseSource.PokeDaisy && pokeAlreadyInstalled(it.tag, info?.versionName)
        }
        val next = PluginCatalogSetting(status, (info?.longVersionCode ?: code) != null, progress,
            if (signerMatches == false) checkNotNull(verifiedApp).installedSignerWarning() else detail, latest?.name,
            asking = state.asking.takeIf { status == PluginCatalogStatus.Installing },
            askOrder = state.askOrder,
            installedVersion = info?.let { it.versionName ?: it.longVersionCode.toString() },
            installedSignerMatches = signerMatches,
            releaseSignerMatches = releaseSignerMatches,
            // Keep the previous deadline while Checking owns the row, even if it just elapsed.
            holdUntilMillis = if (status == PluginCatalogStatus.Checking) state.holdUntilMillis.takeIf { state.showReleaseHold }
                else latest?.holdUntil(),
            autoUpdate = verifiedApp != null && autoUpdateEnabled(),
            releaseVersionKnown = verifiedApp == null || latest?.versionCode != null || verifiedApp.sameCodeRelease,
            newerVersion = held?.let { it.name ?: it.tag },
            newerReadyMillis = held?.holdUntil(),
            onlyNewestRelease = verifiedApp != null && verifiedApp.releaseSource !in setOf(VerifiedReleaseSource.GitHub, VerifiedReleaseSource.PokeDaisy),
            downloadBytes = latest?.bytes?.takeIf { verifiedApp != null && it > 0 },
            // Read from the network now, on every refresh, so opening the page never hides it.
            waitingForWifi = verifiedApp?.largeDownload == true && largeReleaseWaitsForWifi(status, installed = info != null,
                staged = latest != null && mayReuseStagedRelease(stagedRelease, latest), metered = onMeteredNetwork()),
            olderReleasesSkipped = System.currentTimeMillis().let { now ->
                skippedPublished.any { it != null && verifiedHoldUntil(it, now) == null }
            },
        )
        if (!publishedState || next != state) {
            publishedState = true
            state = next
            publish(state)
        }
        // The earliest hold among every release that could be offered, not just the ones the row names:
        // with 0.5.5 offered and 0.5.7 noted, 0.5.6 clearing first still moves the offer up.
        scheduleHoldEnd((candidates.filter { refusalFor(it) == null }.mapNotNull { it.holdUntil() } +
            listOfNotNull(next.holdUntilMillis, next.newerReadyMillis)).minOrNull())
    }

    /** When the next hold ends, choose again, so the row changes then rather than on the next visit. */
    private fun scheduleHoldEnd(at: Long?) {
        if (at == holdTimerAt && holdTimer?.isActive == true) return
        // A hold has already ended and its refresh is waiting for work to settle: keep it.
        if (holdTimer?.isActive == true && holdTimerAt?.let { it <= System.currentTimeMillis() } == true) return
        holdTimer?.cancel()
        holdTimerAt = at
        holdTimer = at?.let {
            scope.launch(Dispatchers.Main.immediate) {
                delay((it - System.currentTimeMillis()).coerceAtLeast(0) + HOLD_END_SLACK_MS)
                // A download or install under way keeps its release; choose again once it settles.
                while (state.busy || work?.isActive == true) delay(HOLD_END_RETRY_MS)
                holdTimerAt = null
                refreshPolicy()
            }
        }
    }

    /** A resumed viewport can arrive while a cache-only read is finishing. */
    suspend fun checkVisibleRelease(cacheOnly: Boolean, canSend: () -> Boolean) = coroutineScope {
        work?.join()
        if (canSend()) startReleaseCheck(onlyIfStale = true, cacheOnly = cacheOnly, checkScope = this, canSend = canSend)
    }

    /** [onlyIfStale] keeps a recent answer, so reopening a page does not ask GitHub again. */
    fun checkRelease(onlyIfStale: Boolean = false, cacheOnly: Boolean = false) =
        startReleaseCheck(onlyIfStale, cacheOnly, scope)

    private fun startReleaseCheck(
        onlyIfStale: Boolean,
        cacheOnly: Boolean,
        checkScope: CoroutineScope,
        searchOlderReleases: Boolean = false,
        canSend: () -> Boolean = { true },
    ) {
        if (verifiedApp?.unavailableReason() != null || storageClearing || work?.isActive == true) return
        if (session != null && state.status == PluginCatalogStatus.Installing) { reassess(); if (session != null) return }
        val now = SystemClock.elapsedRealtime()
        val last = dolphinCheckedAt
        if (onlyIfStale && last != null && now - last < DOLPHIN_CHECK_FRESH_MS) { reassess(); return }
        val previous = state
        quietAttempt = false
        val checkingHeldRelease = !onlyIfStale && state.held
        work = checkScope.launch(Dispatchers.IO) {
            val showProgress = checkScope === scope && (!onlyIfStale || previous.status == PluginCatalogStatus.Unchecked)
            if (showProgress && !cacheOnly && (!usesGitHubReleaseChecks || github.pausedUntil.value == 0L)) {
                show(PluginCatalogStatus.Checking)
            }
            // A fast result can otherwise replace Checking before the row has drawn.
            if (checkingHeldRelease) delay(500)
            try {
                release = fetchRelease(revalidate = !onlyIfStale, cacheOnly = cacheOnly,
                    searchOlderReleases = searchOlderReleases, canSend = canSend)?.let(::withVerifiedVersion)
                if (verifiedApp == null && stagedRelease?.tag == "pre-release" && !includePrereleases() && session == null) clearStaged()
                checkedAt = SystemClock.elapsedRealtime()
                if (!usesGitHubReleaseChecks) dolphinCheckedAt = now
                val code = installedCode()
                val refusal = release?.let(::refusalFor)
                if (refusal != null) {
                    show(PluginCatalogStatus.Failed, detail = refusal.message)
                } else {
                    showChosen(observedReleaseStatus(release, code), code)
                }
                if (verifiedApp != null) withContext(Dispatchers.Main.immediate) { onStaged() }
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (failure: Exception) {
                if (failure is GitHubChecksPaused || failure is GitHubReleaseNotCached) {
                    show(previous.status, previous.progress, previous.detail)
                } else {
                    release = null
                    // An authoritative answer: nothing from an earlier check may come back on a hold's end.
                    candidates = emptyList()
                    skippedPublished = emptyList()
                    newerHeld = null
                    checkedAt = null
                    if (!usesGitHubReleaseChecks) dolphinCheckedAt = now
                    if (failure is EmulatorReleaseValidationException) show(PluginCatalogStatus.Failed, detail = ApkPluginCopy.noVerifiedRelease)
                    else show(PluginCatalogStatus.Unavailable)
                }
            }
        }
    }

    /**
     * Called on the main thread on return to Home and after discovery. See [reassessedStatus].
     * It reads the installed version once and records that same read, so two returns close
     * together cannot leave a status worked out from an older version.
     */
    @MainThread
    fun reassess() {
        if (work?.isActive == true) return
        val code = installedCode()
        if (abandonUncommittedSession()) showFor(observedReleaseStatus(release, code), code)
        if (stagedCode?.let { code == null || installedIsCurrent(code, it, stagedName) } == true) {
            clearStaged()
            onStaged()
        }
        val pending = session
        val gone = state.status == PluginCatalogStatus.Installing && pending != null &&
            context.packageManager.packageInstaller.getSessionInfo(pending) == null
        val versionChanged = code != assessedCode || (verifiedApp?.sameCodeRelease == true && installedInfo()?.versionName != assessedName)
        reassessedStatus(
            state, assessedCode, code, context.packageManager.canRequestPackageInstalls(),
            release, gone, quietAttempt, ::observedReleaseStatus, versionChanged,
        )?.let {
            if (gone) session = null
            // Settled as declined: a version change still to come is this install's. Anything else ends the attempt.
            quietAttempt = gone && it != PluginCatalogStatus.Installed
            if (quietAttempt && verifiedApp != null) needsConfirmation = true
            if (gone && stagedCode != null) saveStaged()
            showFor(it, code)
        } ?: run {
            if (verifiedApp != null && !state.busy) refreshPolicy()
        }
    }

    /** Main thread. A press on a notice waits out a check already under way, which [install] would drop it for. */
    suspend fun installChosen() {
        work?.join()
        install(useStaged = true)
    }

    fun install(
        automatic: Boolean = false,
        stageOnly: Boolean = false,
        useStaged: Boolean = false,
        searchOlderReleases: Boolean = false,
    ) {
        if (storageClearing || work?.isActive == true || deviceInstallInFlight ||
            (session != null && state.status == PluginCatalogStatus.Installing)) return
        quietAttempt = false
        val previous = state
        openingAutomaticConfirmation = verifiedApp != null && automatic && !stageOnly
        // A new attempt: only the session it commits is waiting on the player.
        session = null
        work = scope.launch {
            val staged = stagedFile
            var failureMessage = ApkPluginCopy.downloadFailed
            try {
                withContext(Dispatchers.Main.immediate) { awake.hold(true) }
                show(PluginCatalogStatus.Checking)
                val cached = if (useStaged && verifiedApp == null) stagedRelease else release
                var candidate = cached ?: fetchRelease()
                // Releases refused during this attempt, so it can't come back to one.
                val tried = mutableListOf<PluginRelease>()
                if (candidate == null) { show(PluginCatalogStatus.NotPublished); return@launch }
                while (true) {
                    val latest = checkNotNull(candidate)
                    release = latest
                    val requiresInstalledApp = automatic || stageOnly || useStaged
                    if (verifiedApp != null && !verifiedAppInstallAllowed(latest, automatic && !stageOnly, requiresInstalledApp)) {
                        val code = installedCode()
                        showChosen(observedReleaseStatus(latest, code), code)
                        return@launch
                    }
                    // A player's own press on a large update installs once its download proves it newer, so the
                    // hundreds of megabytes aren't fetched only to ask again. Older or equal builds still settle as Current.
                    val verifyOnly = stageOnly || verifiedApp != null && installedCode() != null &&
                        latest.versionCode == null && !verifiedApp.sameCodeRelease && !(verifiedApp.largeDownload && !automatic)
                    if (!verifyOnly && (!automatic || verifiedApp != null) &&
                        !context.packageManager.canRequestPackageInstalls() && !canInstallViaDevice) {
                        show(PluginCatalogStatus.NeedsPermission)
                        return@launch
                    }
                    failureMessage = ApkPluginCopy.downloadFailed
                    staged.parentFile?.mkdirs()
                    if (stagedCode == null || !staged.isFile || !mayReuseStagedRelease(stagedRelease, latest)) {
                        clearStaged()
                        // The network can change between the check and here: a large download waits for Wi-Fi by itself.
                        if (automatic && verifiedApp?.largeDownload == true && onMeteredNetwork()) {
                            val code = installedCode()
                            showChosen(observedReleaseStatus(latest, code), code)
                            return@launch
                        }
                        if (verifiedApp != null) {
                            val needed = verifiedAppSpaceNeeded(latest.bytes)
                            if (needed != null && (staged.parentFile?.usableSpace ?: 0L) < needed) {
                                failureMessage = ApkPluginCopy.notEnoughSpace(formatDownloadSize(needed))
                                error("Not enough free space")
                            }
                        }
                        show(PluginCatalogStatus.Downloading)
                        // Each whole percent fills the row a little more; the release's own size stands in for a missing length.
                        var shown = -1
                        downloadClient().use { http ->
                            http.download(latest.url, staged, verifiedApp?.maxApkBytes ?: MAX_PLUGIN_APK_BYTES) { read, total ->
                                val size = total ?: latest.bytes
                                val percent = if (size > 0) (read * 100 / size).toInt().coerceIn(0, 100) else return@download
                                if (percent != shown) {
                                    shown = percent
                                    scope.launch(Dispatchers.Main.immediate) {
                                        if (state.status == PluginCatalogStatus.Downloading) {
                                            state = state.copy(progress = percent)
                                            publish(state)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (staged.length() !in 1..(verifiedApp?.maxApkBytes ?: MAX_PLUGIN_APK_BYTES) ||
                        (latest.bytes > 0 && staged.length() != latest.bytes)) { clearStaged(); error("Incomplete release asset") }
                    failureMessage = ApkPluginCopy.verificationFailed
                    var computedSha256: String? = null
                    if (verifiedApp != null) {
                        try { computedSha256 = verifyChecksums(latest, staged) }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: ReleaseChecksumMismatch) {
                            refuseAndRemember(tried, latest, VerifiedAppRefusal.Checksum)
                            candidate = nextCandidateAfterRefusal(automatic, searchOlderReleases, tried) ?: return@launch
                            continue
                        } catch (failure: Exception) {
                            clearStaged()
                            throw failure
                        }
                    }
                    stagedRelease?.computedSha256?.let { recorded ->
                        if (recorded != computedSha256) {
                            clearStaged()
                            error("Staged download changed")
                        }
                    }
                    val pm = context.packageManager
                    // Android collects the current content signers, including v3 and v3.1 on supported devices.
                    val info = pm.getPackageArchiveInfo(staged.path, PackageManager.GET_SIGNING_CERTIFICATES)
                    val archive = info?.let { PluginArchive(it.packageName, it.longVersionCode, it.signerDigests()) }
                    if (archive == null) {
                        refuseAndRemember(tried, latest, VerifiedAppRefusal.Unreadable)
                        if (verifiedApp == null) return@launch
                        candidate = nextCandidateAfterRefusal(automatic, searchOlderReleases, tried) ?: return@launch
                        continue
                    }
                    val code = installedCode()
                    val verified = latest.copy(versionCode = archive.versionCode, versionName = info.versionName ?: latest.name.orEmpty(),
                        computedSha256 = computedSha256)
                    when (verifyPluginArchive(archive, code, source,
                        allowSameCode = verifiedApp?.sameCodeRelease == true && sonicReleaseIsNewer(info.versionName, installedInfo()?.versionName))) {
                        PluginVerification.NotNewer -> {
                            rememberVerified(verified)
                            clearStaged()
                            showChosen(PluginCatalogStatus.Current, code)
                            return@launch
                        }
                        PluginVerification.Verified -> Unit
                        PluginVerification.WrongSigner -> {
                            refuseAndRemember(tried, latest, VerifiedAppRefusal.Signer)
                            if (verifiedApp == null) return@launch
                            candidate = nextCandidateAfterRefusal(automatic, searchOlderReleases, tried) ?: return@launch
                            continue
                        }
                        PluginVerification.WrongPackage -> {
                            refuseAndRemember(tried, latest, VerifiedAppRefusal.Package)
                            if (verifiedApp == null) return@launch
                            candidate = nextCandidateAfterRefusal(automatic, searchOlderReleases, tried) ?: return@launch
                            continue
                        }
                    }
                    java.io.RandomAccessFile(staged, "rw").use { it.fd.sync() }
                    rememberVerified(verified)
                    stagedRelease = verified
                    if (stagedCode != archive.versionCode) stagedAt = System.currentTimeMillis()
                    stagedCode = archive.versionCode
                    stagedName = info.versionName ?: latest.name.orEmpty()
                    saveStaged()
                    onRelease(verified)
                    if (verifyOnly) {
                        showChosen(PluginCatalogStatus.UpdateAvailable, code)
                        return@launch
                    }
                    // Removed since it was staged: an automatic update installs nothing new, and the row offers it again.
                    if (automatic && installedCode() == null) { clearStaged(); showChosen(observedReleaseStatus(latest, null), null); return@launch }
                    show(PluginCatalogStatus.Installing)
                    failureMessage = ApkPluginCopy.installFailed
                    stageInstall(staged, automatic, latest, requiresInstalledApp, verified)
                    return@launch
                }
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (_: GitHubChecksPaused) {
                show(previous.status, previous.progress, previous.detail)
            } catch (_: SecurityException) {
                if (automatic) attemptedAutomatically = true
                show(PluginCatalogStatus.NeedsPermission)
            } catch (failure: Exception) {
                if (automatic) attemptedAutomatically = true
                show(PluginCatalogStatus.Failed, detail = if (failure is EmulatorReleaseValidationException) ApkPluginCopy.noVerifiedRelease else failureMessage)
            } finally {
                openingAutomaticConfirmation = false
                withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main.immediate) { awake.hold(false) }
                if (stagedCode == null) staged.delete()
                scope.launch(Dispatchers.Main.immediate) {
                    work?.join()
                    onStaged()
                }
            }
        }
    }

    /**
     * Main thread, from [ApkPluginInstallActivity]. [sessionId] is the attempt Android reports on:
     * only the session still waiting on the player counts, so a late report on an older attempt,
     * or on one already settled as quietly declined, changes nothing. The status is written here
     * at once, so no later attempt can start in between.
     */
    @MainThread
    fun completed(status: Int, sessionId: Int) {
        if (session != sessionId) return
        session = null
        quietAttempt = false
        val code = installedCode()
        when (status) {
            PackageInstaller.STATUS_SUCCESS -> { clearStaged(); showFor(PluginCatalogStatus.Installed, code) }
            // Declined in Android's dialog: the player said no to the dialog, not to the release, so it is offered again.
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                if (verifiedApp != null) needsConfirmation = true
                showFor(observedReleaseStatus(release, code), code)
            }
            else -> showFor(PluginCatalogStatus.Failed, code)
        }
        if (stagedCode != null) saveStaged()
        onStaged()
    }

    /**
     * Main thread. Android's confirmation for [sessionId] is now open on [screen], so the other screen
     * shows how to answer it. Any later status ends that, as does [closeAsk].
     */
    @MainThread
    fun asking(sessionId: Int, screen: HostScreen) {
        if (session != sessionId || state.status != PluginCatalogStatus.Installing) return
        state = state.copy(asking = screen, askOrder = ++asks)
        publish(state)
    }

    /**
     * Main thread. Foldcade is in front on [screen] again, so Android's confirmation there has gone,
     * answered or not. Android does not always report a decline; [reassess] settles the session.
     */
    @MainThread
    fun closeAsk(screen: HostScreen) {
        if (state.asking != screen) return
        state = state.copy(asking = null)
        publish(state)
    }

    @MainThread
    fun leaveVerifiedAppPrompt(screen: HostScreen) {
        if (verifiedApp == null || state.asking != screen) return
        session?.let(::deferConfirmation)
    }

    /**
     * After a download failed verification: the next release to try, never one already refused or still
     * held. The last check's releases come first, without a request. A recomp can also search older
     * pages: a manual Check stays within its one-request budget, while an Install
     * the player chose or a scheduled pass can read further.
     */
    private suspend fun nextCandidateAfterRefusal(
        automatic: Boolean,
        searchOlderReleases: Boolean,
        tried: List<PluginRelease>,
    ): PluginRelease? {
        val app = verifiedApp ?: return null
        // [tried] holds this attempt's refusals too, in case the saved list has let one go.
        fun fresh(it: PluginRelease) = refusalFor(it) == null && tried.none { old -> mayReuseStagedRelease(old, it) } && it.holdUntil() == null
        val cached = withContext(Dispatchers.Main.immediate) { rechoose(tried) }
        if (cached != null && fresh(cached)) return cached
        if (app.recomp == null) return null
        val canFetchOlder = !automatic || searchOlderReleases
        return try {
            fetchRelease(revalidate = false, cacheOnly = !canFetchOlder, searchOlderReleases = canFetchOlder)
        } catch (_: GitHubReleaseNotCached) {
            null
        }?.takeIf(::fresh)
    }

    private suspend fun fetchRelease(
        revalidate: Boolean = true,
        cacheOnly: Boolean = false,
        searchOlderReleases: Boolean = false,
        canSend: () -> Boolean = { true },
    ): PluginRelease? {
        val policy = verifiedApp
        // The catalog is the whole answer for a pinned build, so it needs no request and no cache.
        if (policy?.releaseSource == VerifiedReleaseSource.FDroidPinned) {
            return choose(listOf(checkNotNull(policy.emulator).pinnedRelease()), emptyList())
        }
        if (cacheOnly && !usesGitHubReleaseChecks) throw GitHubReleaseNotCached()
        if (policy?.emulator != null) {
            val response = if (!usesGitHubReleaseChecks) {
                if (!canSend()) throw GitHubReleaseNotCached()
                PublicHttps(setOf(policy.releaseSource.apiHost), followRedirects = false).use { http ->
                    http.get(policy.apiUrl(), headers = mapOf("User-Agent" to "Mozilla/5.0 (Linux; Android) Foldcade"),
                        maxBytes = if (policy.releaseSource == VerifiedReleaseSource.PokeDaisy) RELEASE_LIST_MAX_BYTES else 1024 * 1024)
                }
            } else {
                // A longer release list ([VerifiedApp.releasePageSize]) with long notes can pass 1 MB.
                github.githubReleaseResponse(policy.apiUrl(), maxBytes = RELEASE_LIST_MAX_BYTES, revalidate = revalidate,
                    followRedirects = false, cacheOnly = cacheOnly, canSend = canSend)
            }
            if (response.status == 404) return choose(emptyList(), emptyList())
            check(response.status == 200) { "Release unavailable" }
            val json = response.body.decodeToString()
            if (policy.releaseSource == VerifiedReleaseSource.PokeDaisy) return choose(pokeReleases(json), emptyList())
            if (policy.releaseSource != VerifiedReleaseSource.GitHub) {
                // These publishers name only their newest release, so nothing older can stand in while it waits.
                return choose(listOfNotNull(parseSiteRelease(json, policy.releaseSource)), emptyList())
            }
            val found = parseVerifiedAppCandidates(json, policy)
            if (found.releases.isEmpty()) found.failure?.let { throw it }
            return choose(found.releases, found.skippedPublished)
        }
        return fetchGitHubRelease(revalidate, cacheOnly, searchOlderReleases, canSend)
    }

    private suspend fun fetchGitHubRelease(
        revalidate: Boolean,
        cacheOnly: Boolean,
        searchOlderReleases: Boolean,
        canSend: () -> Boolean,
    ): PluginRelease? {
        var requestAvailable = true
        suspend fun read(url: String, maxBytes: Int, first: Boolean = true): String? {
            val response = github.githubReleaseResponse(url, maxBytes = maxBytes,
                revalidate = revalidate && first, followRedirects = !revalidate,
                cacheOnly = cacheOnly, canSend = canSend, takeRequest = {
                    val allowed = requestAvailable || searchOlderReleases
                    requestAvailable = false
                    allowed
                })
            if (response.status == 404) return null
            check(response.status == 200) { "Release unavailable" }
            return response.body.decodeToString()
        }

        val app = verifiedApp
        if (app != null) {
            // Catalog browsing and explicit checks spend at most one request per row. The
            // installed-app scheduler can fill several older pages in one pass. A browse
            // can continue an incomplete search once the preceding pages are cached.
            // The walk stops at the first page with a release past its hold that wasn't refused;
            // the newest releases, still held, come along as the note under the row.
            val found = mutableListOf<PluginRelease>()
            val skipped = mutableListOf<Instant?>()
            var failure: EmulatorReleaseValidationException? = null
            var page = 1
            while (true) {
                val json = try {
                    read(releaseListApi(source, page), RELEASE_LIST_MAX_BYTES, first = page == 1)
                } catch (unread: IOException) {
                    // An older page out of this check's budget: decide from the pages already read.
                    if (page == 1 || (unread !is GitHubReleaseNotCached && unread !is GitHubChecksPaused)) throw unread
                    null
                } ?: break
                if (page == 1) hasReadRecompReleaseList = true
                val parsed = parseVerifiedAppCandidates(json, app)
                found += parsed.releases
                skipped += parsed.skippedPublished
                if (failure == null) failure = parsed.failure
                val now = System.currentTimeMillis()
                if (found.any { verifiedReleaseHoldUntil(it, now) == null && refusalFor(it) == null }) break
                if (JSONArray(json).length() < RELEASE_LIST_PAGE_SIZE) break
                page++
            }
            if (found.isEmpty()) failure?.let { throw it }
            return choose(found, skipped)
        }
        if (source != PluginRegistry.foldcade || !includePrereleases()) {
            return read(latestReleaseApi(source), 1024 * 1024)?.let { parsePluginRelease(it, source) }
        }

        val json = read(releaseListApi(source), RELEASE_LIST_MAX_BYTES) ?: return null
        val stable = parseFoldcadeReleaseList(json, source, includePrereleases = false)
        val preferred = parseFoldcadeReleaseList(json, source, includePrereleases = true)
        if (stable != null) return preferred
        // A page of pre-releases can omit stable entirely. Consult its dedicated endpoint
        // within the same request budget. The scheduler can refresh both endpoints in one pass.
        val latestStable = try {
            read(latestReleaseApi(source), 1024 * 1024, first = false)?.let { parsePluginRelease(it, source) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (preferred == null) throw failure
            null
        }
        return chooseRelease(latestStable, preferred)
    }

    private fun verifiedAppInstallAllowed(latest: PluginRelease, automatic: Boolean, requiresInstalledApp: Boolean): Boolean {
        if (verifiedApp?.unavailableReason() != null) return false
        if (verifiedApp?.id == "mareshine" && mareshineWouldDowngrade(latest.name, installedInfo()?.versionName)) return false
        if (installedCode()?.let { code -> latest.versionCode?.let { installedIsCurrent(code, it, latest.name) } } == true) return false
        val signerMatches = installedSignerMatches()
        val hold = latest.holdUntil()
        return if (automatic) mayAutoUpdateVerifiedApp(autoUpdateEnabled(), signerMatches, hold,
            largeDownloadOnMeteredNetwork = verifiedApp?.largeDownload == true && onMeteredNetwork())
        else signerMatches != false && (!requiresInstalledApp || signerMatches == true) && hold == null
    }

    private suspend fun verifyChecksums(latest: PluginRelease, file: File): String? {
        val expected = mutableListOf<String>()
        latest.digest?.let(expected::add)
        latest.checksumUrl?.let { url ->
            val response = downloadClient().use { it.get(url, maxBytes = MAX_CHECKSUM_BYTES) }
            // A checksum the release names but no longer publishes can't vouch for it: refuse it, so an older one can.
            if (response.status == 404 || response.status == 410) throw ReleaseChecksumMismatch()
            check(response.status == 200)
            val asset = checkNotNull(latest.asset)
            val digest = runCatching {
                publisherDigest(response.body.decodeToString(), asset, allowBare = url.substringAfterLast('/') == "$asset.sha256")
            }.getOrElse { throw ReleaseChecksumMismatch() }
            expected += digest
        }
        if (expected.isEmpty() && verifiedApp?.emulator == null) return null
        val actual = file.inputStream().use(::apkSha256)
        if (!apkMatchesReleaseDigests(expected, actual, required = verifiedApp?.requiresReleaseChecksum == true)) throw ReleaseChecksumMismatch()
        return actual
    }

    private suspend fun stageInstall(
        file: File, automatic: Boolean, latest: PluginRelease, requiresInstalledApp: Boolean, verified: PluginRelease,
    ) {
        if (verifiedApp != null && !verifiedAppInstallAllowed(latest, automatic, requiresInstalledApp)) {
            val code = installedCode()
            showChosen(observedReleaseStatus(release, code), code)
            return
        }
        if (verifiedApp != null) {
            val info = context.packageManager.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES)
            val refusal = stagedArchiveRefusal(source, info?.let {
                PluginArchive(it.packageName, it.longVersionCode, it.signerDigests())
            })
            if (refusal != null) {
                refuse(latest, refusal)
                return
            }
        }
        if (canInstallViaDevice) {
            val version = checkNotNull(verified.versionCode)
            val result = device?.install(source.packageName, file, verified) {
                (!automatic || (installedCode() != null && automaticAllowed())) &&
                    (verifiedApp == null || verifiedAppInstallAllowed(latest, automatic, requiresInstalledApp)) &&
                    installedCode()?.let { installedIsCurrent(it, version, stagedName) } != true
            } ?: DeviceInstallResult.Refused
            // A timeout or failed read-back can follow a successful install. Avoid a second prompt.
            val current = try {
                context.packageManager.getPackageInfo(source.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            } catch (_: PackageManager.NameNotFoundException) { null }
            if (result == DeviceInstallResult.Installed || (current != null && installedIsCurrent(current.longVersionCode, version, stagedName) &&
                    signersMatch(source, current.signerDigests()))) {
                clearStaged()
                showChosen(PluginCatalogStatus.Installed, current?.longVersionCode ?: version)
                return
            }
            if (result == DeviceInstallResult.Unknown) {
                // Android may still be replacing this package. Keep the verified file for the next check.
                attemptedAutomatically = true
                show(PluginCatalogStatus.Failed, detail = ApkPluginCopy.installFailed)
                return
            }
            if (verifiedApp != null && !verifiedAppInstallAllowed(latest, automatic, requiresInstalledApp)) {
                val code = installedCode()
                showChosen(observedReleaseStatus(release, code), code)
                return
            }
        }
        if ((!automatic || verifiedApp != null) && !context.packageManager.canRequestPackageInstalls()) {
            show(PluginCatalogStatus.NeedsPermission)
            return
        }
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(source.packageName)
            setSize(file.length())
            // A manual install is the player's own choice, made in Foldcade with the controller. Android's
            // confirmation shows no controller focus, so it opens only when Android insists: a first install,
            // or an update Foldcade is neither installer of record for nor making to itself.
            setRequireUserAction(if (verifiedApp != null) PackageInstaller.SessionParams.USER_ACTION_REQUIRED
                else PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite(latest.asset ?: source.asset, 0, file.length()).use { output ->
                    file.inputStream().use { it.copyTo(output) }
                    session.fsync(output)
                }
                val silent = automatic && verifiedApp == null
                val callback = Intent(context, if (silent) ApkPluginInstallReceiver::class.java else ApkPluginInstallActivity::class.java).apply {
                    action = context.packageName + ".PLUGIN_INSTALL_RESULT"
                    putExtra("session", id)
                    putExtra("automatic", automatic)
                    putExtra(EXTRA_PLUGIN_PACKAGE, source.packageName)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                val result = if (silent) {
                    // This receiver never opens Android's confirmation, so it needs no activity-start grant.
                    PendingIntent.getBroadcast(context, id, callback, flags)
                } else {
                    @Suppress("DEPRECATION") // ALLOW_ALWAYS replaces ALLOWED on API 36+.
                    val options = if (Build.VERSION.SDK_INT >= 35) ActivityOptions.makeBasic().apply {
                        // PackageInstaller does not donate its own BAL rights. The manual path is
                        // opened from Home, and the callback immediately opens Android's confirmation.
                        // Its final result must also arrive while that confirmation covers Home.
                        setPendingIntentCreatorBackgroundActivityStartMode(
                            if (Build.VERSION.SDK_INT >= 36) ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
                            else ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED,
                        )
                    }.toBundle() else null
                    PendingIntent.getActivity(context, id, callback, flags, options)
                }
                this.session = id
                automaticSession = automatic
                saveStaged()
                val self = (context.applicationContext as? FoldcadeApp)?.takeIf { source == PluginRegistry.foldcade }
                if (self != null) {
                    self.componentUpdates.flush()
                    // Blocking preference IO finishes before the final Main-thread gate reading.
                    withContext(Dispatchers.IO) { self.store.flush() }
                }
                withContext(Dispatchers.Main.immediate) {
                    // Staging can take time. Read the gate again on the same main-thread turn as commit.
                    // Android replaces Foldcade without asking, so a self update the player chose also waits
                    // for any save, download, backup, launch, plugin work or game started meanwhile, and stays on offer.
                    val verifiedAppBlocked = verifiedApp != null && (!verifiedAppInstallAllowed(latest, automatic, requiresInstalledApp) ||
                        installedCode()?.let { installedIsCurrent(it, checkNotNull(stagedCode), stagedName) } == true)
                    if (verifiedAppBlocked || (automatic && !automaticAllowed()) || self?.componentUpdates?.mayUpdateSelfNow() == false) {
                        this@ApkPluginCatalog.session = null
                        attemptedAutomatically = false
                        installer.abandonSession(id)
                        saveStaged()
                        showFor(PluginCatalogStatus.UpdateAvailable, installedCode(),
                            detail = ApkPluginCopy.selfUpdateBusy.takeIf { self != null && !automatic })
                    } else {
                        session.commit(result.intentSender)
                    }
                }
            }
        } catch (failure: Exception) {
            // Abandoned: its late report must not count as the attempt still waiting.
            session = null
            automaticSession = false
            saveStaged()
            try { installer.abandonSession(id) } catch (_: RuntimeException) { }
            throw failure
        }
    }

    /** A large download waits for Wi-Fi or another unmetered network before it starts by itself. */
    private fun onMeteredNetwork(): Boolean =
        context.getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered != false

    private fun downloadClient(): PublicHttps = verifiedApp?.emulator?.releaseSource?.let {
        PublicHttps(it.downloadHosts, followRedirects = it == VerifiedReleaseSource.GitHub)
    } ?: publicClient()

    private fun publicClient(): PublicHttps = PublicHttps(setOf(
        "api.github.com", "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com",
    ))
}

internal const val EXTRA_PLUGIN_PACKAGE = "plugin_package"

/** Counts confirmations opened, across every catalog, so the newest is the one the other screen explains. Main thread. */
private var asks = 0L

/** PackageInstaller alone can fill this explicit PendingIntent; the activity is not exported. */
class ApkPluginInstallActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val catalog = (application as FoldcadeApp).apkPluginCatalogs[intent.getStringExtra(EXTRA_PLUGIN_PACKAGE)]
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val sessionId = intent.getIntExtra("session", -1)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            if (catalog?.acceptVerifiedAppConfirmation(sessionId) == false) {
                finish()
                return
            }
            val confirmation = intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            if (confirmation != null) {
                // Android would open it on whichever screen last had input. It opens over Settings, where the
                // player chose Install, else on this activity's screen, so the other screen can say where it is.
                val foldcade = application as FoldcadeApp
                val assignment = Displays(this).assignment(foldcade.store.session.defaultDisplayIsTop)
                val here = display?.displayId ?: android.view.Display.DEFAULT_DISPLAY
                val screen = foldcade.shell.model.settings?.screen ?: assignment.panelFor(here)?.screen() ?: HostScreen.Top
                val displayId = (if (screen == HostScreen.Top) assignment.topDisplayId else assignment.bottomDisplayId) ?: here
                try {
                    startActivity(confirmation, ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle())
                    catalog?.asking(sessionId, screen)
                } catch (_: RuntimeException) {
                    catalog?.completed(PackageInstaller.STATUS_FAILURE, sessionId)
                }
            } else catalog?.completed(PackageInstaller.STATUS_FAILURE, sessionId)
        } else {
            catalog?.completed(status, sessionId)
        }
        finish()
    }
}

/** Silent attempts report here even with Home covered. Android's confirmation intent is never opened. */
class ApkPluginInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val catalog = (context.applicationContext as FoldcadeApp).apkPluginCatalogs[intent.getStringExtra(EXTRA_PLUGIN_PACKAGE)] ?: return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val id = intent.getIntExtra("session", -1)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) catalog.pendingConfirmation(id) else catalog.completed(status, id)
    }
}
