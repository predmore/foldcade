// SPDX-License-Identifier: MIT

package app.foldcade

import java.time.Duration
import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Hokkaido's GitHub releases, shaped as the API lists them on Dec 6, 2026. */
class HokkaidoCatalogTest {
    private val entry = VerifiedAppCatalog.emulators.single { it.id == "hokkaido" }
    private val app = VerifiedApp(entry.updateSource(), emulator = entry)

    private val v081 = "2026-12-04T19:34:26Z"
    private val v080 = "2026-11-28T21:13:26Z"
    private val digest081 = "7e05702eb21a640518a313fb1af387cdd18aad90242bf828568b19b3f5c6df21"
    private val digest080 = "17971f1c9554201d555a19e25fd831e865834780db699f907f7ec969f88dedd8"
    private val asset = "app-mainline-release.apk"

    private fun release(tag: String, name: String, published: String, digest: String?, prerelease: Boolean = false, file: String = asset): JSONObject {
        val base = "https://github.com/pavelgajdo/Hokkaido/releases/download/$tag"
        return JSONObject().put("tag_name", tag).put("name", name).put("draft", false).put("prerelease", prerelease)
            .put("published_at", published)
            .put("assets", JSONArray().put(JSONObject().put("name", file).put("size", 66_453_099)
                .put("browser_download_url", "$base/$file").put("digest", digest?.let { "sha256:$it" } ?: JSONObject.NULL)))
    }

    private fun page(newest: JSONObject = release("android-0.8.1", "Hokkaido 0.8.1", v081, digest081), vararg more: JSONObject) = JSONArray()
        // The rolling test build reuses the stable asset name.
        .put(release("android-latest", "Hokkaido (latest)", "2026-12-06T08:00:00Z", "1".repeat(64), prerelease = true))
        .put(release("android-test-oot-movie-end", "Hokkaido test: oot-movie-end", "2026-12-05T21:33:42Z", "2".repeat(64), prerelease = true))
        .put(newest)
        .put(release("android-0.8.0", "Hokkaido 0.8.0", v080, digest080))
        .also { list -> more.forEach { list.put(it) } }
        .toString()

    private fun at(published: String, after: Duration) = Instant.parse(published).plus(after).toEpochMilli()

    @Test fun theEntryInstallsTheReleaseApkWithItsPinnedSigner() {
        assertEquals("Hokkaido", entry.title)
        assertEquals("install", entry.mode)
        // The Lichii-era id, kept upstream so installs update in place.
        assertEquals("dev.lichii.android", entry.packageId)
        assertEquals("pavelgajdo/Hokkaido", entry.repository)
        assertEquals(VerifiedReleaseSource.GitHub, entry.releaseSource)
        // CN=Android Debug: the public debug key its repository commits. It keeps updates in one line, nothing more.
        assertEquals("9d09b2001be0dde93ea0444c536b72270fab3eb1a2fccfd56e1a3c46cc0d7af1", entry.signerSha256)
        assertEquals(33, entry.minSdk)
        assertEquals(listOf("arm64-v8a"), entry.abis)
        assertEquals("Nintendo Switch 2", entry.systems)
        assertEquals("GPL-3.0", entry.license)
        assertTrue(entry.experimental)
        assertTrue(entry.needsOwnKeys)
        assertTrue(entry.publicSigner)
        assertNull(entry.maxApkMegabytes)
        assertEquals(setOf(entry.signerSha256), entry.updateSource().signers)
        assertEquals("https://api.github.com/repos/pavelgajdo/Hokkaido/releases?per_page=50", app.apiUrl())
        assertEquals(50, app.releasePageSize)
        assertEquals("dev.lichii.android" in VerifiedAppCatalog.experimentalPackageIds, true)
    }

    @Test fun onlyTheStableApkNameMatches() {
        assertTrue(entry.matchesAsset("app-mainline-release.apk", 36))
        for (name in listOf("app-mainline-relWithDebInfo.apk", "app-mainline-release.apk.sha256", "App-Mainline-Release.apk",
                "app-mainline-release.aab", "app-mainline-release-1.apk", "other-app-mainline-release.apk")) {
            assertFalse(name, entry.matchesAsset(name, 36))
        }
    }

    @Test fun onlyNumberedStableTagsAreReleases() {
        assertTrue(app.acceptsRelease("android-0.8.1", prerelease = false))
        assertTrue(app.acceptsRelease("android-0.10", prerelease = false))
        for (tag in listOf("android-latest", "android-test-oot-movie-end", "nx2", "v0.8.1", "android-0.8.1-rc1", "android-")) {
            assertFalse(tag, app.acceptsRelease(tag, prerelease = false))
        }
        assertFalse(app.acceptsRelease("android-0.8.1", prerelease = true))
    }

    @Test fun prereleasesAndTestBuildsAreNeverCandidates() {
        val found = parseVerifiedAppCandidates(page(), app, sdk = 36)
        assertEquals(listOf("android-0.8.1", "android-0.8.0"), found.releases.map { it.tag })
        val newest = found.releases.first()
        assertEquals(asset, newest.asset)
        assertEquals(digest081, newest.digest)
        // The page shows the version the release is named for, not its tag.
        assertEquals("0.8.1", newest.name)
        assertEquals("https://github.com/pavelgajdo/Hokkaido/releases/download/android-0.8.1/app-mainline-release.apk", newest.url)
        // A test build that loses its prerelease mark still isn't offered.
        val unmarked = parseVerifiedAppCandidates(page(release("android-latest", "Hokkaido (latest)", "2026-12-06T08:00:00Z", "3".repeat(64))), app, sdk = 36)
        assertEquals(listOf("android-0.8.0"), unmarked.releases.map { it.tag })
    }

    @Test fun stableReleasesAreFoundBehindARunOfTestBuilds() {
        // GitHub lists releases newest created first, so a burst of test builds lands ahead of the stable ones.
        val tests = (1..20).map {
            release("android-test-build-$it", "Hokkaido test $it", "2026-12-0${5 + it / 10}T%02d:00:00Z".format(it % 10),
                "%064d".format(it), prerelease = true)
        }
        val list = JSONArray().apply { tests.forEach(::put) }
        JSONArray(page()).let { stable -> (0 until stable.length()).forEach { list.put(stable.get(it)) } }
        assertTrue(list.length() > EMULATOR_RELEASE_PAGE_SIZE)
        assertTrue(list.length() <= app.releasePageSize)
        val found = parseVerifiedAppCandidates(list.toString(), app, sdk = 36)
        assertEquals(listOf("android-0.8.1", "android-0.8.0"), found.releases.map { it.tag })
        // The default page size alone would have read only test builds and found nothing to install.
        val short = JSONArray().apply { (0 until EMULATOR_RELEASE_PAGE_SIZE).forEach { put(list.get(it)) } }
        assertTrue(parseVerifiedAppCandidates(short.toString(), app, sdk = 36).releases.isEmpty())
    }

    @Test fun aLongerReleaseListIsLimitedToGitHubEntriesAndOnePage() {
        val json = checkNotNull(javaClass.getResource("/emulator-catalog.json")).readText()
        assertEquals(50, parseEmulatorCatalog(json).single { it.id == "hokkaido" }.releasePageSize)
        for (bad in listOf("0", "10", "${MAX_EMULATOR_RELEASE_PAGE_SIZE + 1}", "100")) {
            assertThrows(bad, IllegalArgumentException::class.java) {
                parseEmulatorCatalog(json.replaceFirst("\"releasePageSize\": 50", "\"releasePageSize\": $bad"))
            }
        }
        // A linked emulator reads no releases, so it may not ask for more of them.
        assertThrows(IllegalArgumentException::class.java) {
            parseEmulatorCatalog(json.replaceFirst("\"mode\": \"link-out\"", "\"mode\": \"link-out\", \"releasePageSize\": 20"))
        }
        // Every other GitHub emulator keeps the short list.
        VerifiedAppCatalog.installable.mapNotNull { it.emulator }.filter { it.id != "hokkaido" }.forEach {
            assertNull(it.id, it.releasePageSize)
        }
    }

    @Test fun theNewestReleaseWaitsOutItsHoldWhileThePreviousOneIsOffered() {
        val found = parseVerifiedAppCandidates(page(), app, sdk = 36).releases
        val held = chooseVerifiedRelease(found, at(v081, Duration.ofHours(47)))
        assertEquals("android-0.8.0", held.release?.tag)
        assertEquals("android-0.8.1", held.newerHeld?.tag)
        val cleared = chooseVerifiedRelease(found, at(v081, Duration.ofHours(48)))
        assertEquals("android-0.8.1", cleared.release?.tag)
        assertNull(cleared.newerHeld)
    }

    @Test fun aNewestReleaseThatFailsItsChecksFallsBackToThePreviousOne() {
        for (broken in listOf(
            release("android-0.8.1", "Hokkaido 0.8.1", v081, null),
            release("android-0.8.1", "Hokkaido 0.8.1", v081, "nothex"),
            release("android-0.8.1", "Hokkaido 0.8.1", v081, digest081, file = "app-mainline-relWithDebInfo.apk"),
        )) {
            val found = parseVerifiedAppCandidates(page(broken), app, sdk = 36)
            assertEquals(listOf("android-0.8.0"), found.releases.map { it.tag })
            val choice = chooseVerifiedRelease(found.releases, at(v081, Duration.ofDays(3)))
            assertEquals(asset, choice.release?.asset)
            assertEquals(digest080, choice.release?.digest)
        }
    }

    @Test fun aDownloadIsTrustedOnlyByItsReleaseDigestNeverByItsSigner() {
        // Stand-in bytes: the real 66 MB APK isn't in the repository. The rule is the same for any bytes.
        val bytes = "Foldcade test APK bytes".toByteArray()
        val actual = apkSha256(bytes.inputStream())
        assertEquals(java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }, actual)
        // The API digest matches: accepted.
        assertTrue(apkMatchesReleaseDigests(listOf(actual), actual, required = true))
        // It differs, as a swapped asset signed with the same public debug key would: refused. No signer is consulted.
        assertFalse(apkMatchesReleaseDigests(listOf(digest081), actual, required = true))
        // One of two published checksums differs: refused.
        assertFalse(apkMatchesReleaseDigests(listOf(actual, digest080), actual, required = true))
        // A catalog emulator's download with no checksum at all is refused, whatever signs it.
        assertFalse(apkMatchesReleaseDigests(emptyList(), actual, required = true))
        // And a Hokkaido release with no API digest is never a candidate in the first place.
        val noDigest = parseVerifiedAppCandidates(page(release("android-0.8.1", "Hokkaido 0.8.1", v081, null)), app, sdk = 36)
        assertTrue(noDigest.releases.none { it.tag == "android-0.8.1" })
        assertTrue(noDigest.releases.all { it.digest != null && it.checksumUrl == null })
    }
}
