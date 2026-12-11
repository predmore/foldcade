// SPDX-License-Identifier: MIT

package app.foldcade

import java.time.Duration
import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/**
 * Swap2-Native's GitHub releases, shaped as the API lists them on Dec 10 2026: every one is a
 * prerelease, a beta, with the APK, a source zip and a checksum file beside it.
 */
class Swap2NativeCatalogTest {
    private val entry = VerifiedAppCatalog.emulators.single { it.id == "swap2-native" }
    private val app = VerifiedApp(entry.updateSource(), emulator = entry)

    private val v0241 = "2026-12-09T13:27:44Z"
    private val v024 = "2026-12-08T19:17:51Z"
    private val v023 = "2026-12-06T12:14:28Z"
    private val digest0241 = "a98148591e50893921ea98d1b121cab15f4eea6af0708e0bece2b00ded895668"
    private val digest024 = "93b80fbf168038390188ee176e340b66fd79fddb65bbb30f05d6e3139db3ffd1"
    private val digest023 = "36939ce9a1c7276b8bc059848f7ca222ab1413de4da09427d044d02b3fa774e9"

    private fun asset(tag: String, name: String, size: Long, digest: String?) = JSONObject().put("name", name).put("size", size)
        .put("browser_download_url", "https://github.com/mamcjr/Swap2-Native/releases/download/$tag/$name")
        .put("digest", digest?.let { "sha256:$it" } ?: JSONObject.NULL)

    /** The assets in the API's order: the checksum file and the source zip, which sort first, then the APK. */
    private fun release(version: String, published: String, digest: String?, apk: String = "swap2-native-$version.apk",
        prerelease: Boolean = true, draft: Boolean = false, tag: String = "v$version"): JSONObject =
        JSONObject().put("tag_name", tag).put("name", "Swap2-Native $version").put("draft", draft).put("prerelease", prerelease)
            .put("published_at", published)
            .put("assets", JSONArray()
                .put(asset(tag, "SHA256SUMS-$version.txt", 199, "1".repeat(64)))
                .put(asset(tag, "swap2-native-$version-source.zip", 204_555_075, "2".repeat(64)))
                .put(asset(tag, apk, 131_025_673, digest)))

    private fun page(newest: JSONObject = release("0.2.4.1-beta", v0241, digest0241)) = JSONArray()
        .put(newest)
        .put(release("0.2.4-beta", v024, digest024))
        .put(release("0.2.3-beta", v023, digest023))
        .toString()

    private fun at(published: String, after: Duration) = Instant.parse(published).plus(after).toEpochMilli()

    @Test fun theEntryInstallsTheBetaApkWithItsPinnedSigner() {
        assertEquals("Swap2-Native", entry.title)
        assertEquals("install", entry.mode)
        assertEquals("com.swap2native", entry.packageId)
        assertEquals("mamcjr/Swap2-Native", entry.repository)
        assertEquals(VerifiedReleaseSource.GitHub, entry.releaseSource)
        // CN=Swap2-Native, its own release key: not a public or debug one.
        assertEquals("9d6f1e98632da3def8699c908acf8a1387257a35ef58c46c25d7388f34c7c0f1", entry.signerSha256)
        assertFalse(entry.publicSigner)
        assertEquals(setOf(entry.signerSha256), entry.updateSource().signers)
        assertEquals(33, entry.minSdk)
        assertEquals(listOf("arm64-v8a"), entry.abis)
        assertEquals("Nintendo Switch 2", entry.systems)
        assertEquals("MIT", entry.license)
        assertTrue(entry.experimental)
        // It asks for no keys or firmware.
        assertFalse(entry.needsOwnKeys)
        // Its page says which games it plays, since it's never their default.
        assertEquals(".nup files and Switch 2 game folders", entry.playsOnly)
        assertTrue(entry.allowPrereleases)
        assertTrue(app.allowPrereleases)
        // About 131 MB, under the usual limit.
        assertNull(entry.maxApkMegabytes)
        assertEquals("https://api.github.com/repos/mamcjr/Swap2-Native/releases?per_page=10", app.apiUrl())
        assertTrue("com.swap2native" in VerifiedAppCatalog.experimentalPackageIds)
    }

    @Test fun theAssetGlobMatchesOnlyTheApk() {
        assertTrue(entry.matchesAsset("swap2-native-0.2.4.1-beta.apk", 36))
        assertTrue(entry.matchesAsset("swap2-native-1.0.0.apk", 36))
        for (name in listOf("swap2-native-0.2.4.1-beta-source.zip", "SHA256SUMS-0.2.4.1-beta.txt", "swap2-native-0.2.4.1-beta.apk.sha256",
                "Swap2-Native-0.2.4.1-beta.apk", "swap2-native-0.2.4.1-beta.aab", "other-swap2-native-0.2.4.1-beta.apk",
                "swap2-native 0.2.4.1-beta.apk", "swap2-native-0.2.4.1-beta.apk.zip")) {
            assertFalse(name, entry.matchesAsset(name, 36))
        }
    }

    @Test fun onlyItsBetaTagsAreTaken() {
        for (tag in listOf("v0.2.4.1-beta", "v0.2.4-beta", "v1.0-beta")) {
            assertTrue(tag, app.acceptsRelease(tag, prerelease = true))
        }
        // Its first tag, before it published APKs, and any other shape.
        for (tag in listOf("v0.1.0-beta1", "v0.2.4.1", "0.2.4.1-beta", "v0.2.4.1-beta-test", "nightly-release", "v0.2.4.1-alpha")) {
            assertFalse(tag, app.acceptsRelease(tag, prerelease = true))
        }
    }

    @Test fun releaseNamesGiveTheBetaVersionAndTheApkIsChosen() {
        assertEquals("0.2.4.1-beta", releaseNameVersion("Swap2-Native 0.2.4.1-beta", "Swap2-Native"))
        val newest = parseVerifiedAppCandidates(page(), app, sdk = 36).releases.first()
        assertEquals("v0.2.4.1-beta", newest.tag)
        assertEquals("0.2.4.1-beta", newest.name)
        assertEquals("swap2-native-0.2.4.1-beta.apk", newest.asset)
        assertEquals(digest0241, newest.digest)
        assertTrue(newest.prerelease)
        assertEquals("https://github.com/mamcjr/Swap2-Native/releases/download/v0.2.4.1-beta/swap2-native-0.2.4.1-beta.apk", newest.url)
    }

    @Test fun itsBetasAreCandidatesButNotDraftsOrReleasesWithoutADigest() {
        val found = parseVerifiedAppCandidates(page(), app, sdk = 36)
        assertEquals(listOf("v0.2.4.1-beta", "v0.2.4-beta", "v0.2.3-beta"), found.releases.map { it.tag })
        assertNull(found.failure)
        for (broken in listOf(
            release("0.2.4.1-beta", v0241, digest0241, draft = true),
            release("0.2.4.1-beta", v0241, null),
            release("0.2.4.1-beta", v0241, "nothex"),
            // A release with only its source and checksums.
            release("0.2.4.1-beta", v0241, digest0241, apk = "swap2-native-0.2.4.1-beta.aab"),
            release("0.2.4.1-beta", v0241, digest0241, tag = "v0.2.4.1-beta-test"),
        )) {
            val candidates = parseVerifiedAppCandidates(page(broken), app, sdk = 36)
            assertEquals(listOf("v0.2.4-beta", "v0.2.3-beta"), candidates.releases.map { it.tag })
        }
    }

    @Test fun theNewestBetaWaitsOutItsHoldWhileThePreviousOneIsOffered() {
        val found = parseVerifiedAppCandidates(page(), app, sdk = 36).releases
        val held = chooseVerifiedRelease(found, at(v0241, Duration.ofHours(47)))
        assertEquals("v0.2.4-beta", held.release?.tag)
        assertEquals(digest024, held.release?.digest)
        assertEquals("v0.2.4.1-beta", held.newerHeld?.tag)
        val cleared = chooseVerifiedRelease(found, at(v0241, Duration.ofHours(48)))
        assertEquals("v0.2.4.1-beta", cleared.release?.tag)
        assertNull(cleared.newerHeld)
    }

    @Test fun aDownloadIsTrustedOnlyByItsReleaseDigest() {
        assertTrue(apkMatchesReleaseDigests(listOf(digest0241), digest0241, required = true))
        assertFalse(apkMatchesReleaseDigests(listOf(digest0241), digest024, required = true))
        assertFalse(apkMatchesReleaseDigests(emptyList(), digest0241, required = true))
    }
}
