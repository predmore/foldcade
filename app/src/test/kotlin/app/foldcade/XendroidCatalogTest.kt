// SPDX-License-Identifier: MIT

package app.foldcade

import java.time.Duration
import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Xendroid+'s GitHub releases, shaped as the API lists them on Dec 2026. */
class XendroidCatalogTest {
    private val entry = VerifiedAppCatalog.emulators.single { it.id == "xendroid" }
    private val app = VerifiedApp(entry.updateSource(), emulator = entry)

    private val preview = "2026-11-30T03:37:20Z"
    private val v183 = "2026-11-28T14:32:49Z"
    private val v173 = "2026-11-19T19:34:27Z"
    private val digest183 = "2261b834b3897f13898ff2e384dacde854e041b840b53b368a78d676f4d37107"
    private val digest173 = "cec68443e4865bedd3d22bba9aa1653295805527ac7c56a5c9e94fed9218e3a9"

    private fun release(tag: String, published: String, asset: String, digest: String?, prerelease: Boolean = false): JSONObject {
        val base = "https://github.com/phforner0/Xendroid-Plus/releases/download/$tag"
        return JSONObject().put("tag_name", tag).put("name", "Xendroid+ " + tag.substringAfter("-v").substringBefore('-').let { "0.4.$it" }).put("draft", false).put("prerelease", prerelease)
            .put("published_at", published)
            .put("assets", JSONArray().put(JSONObject().put("name", asset).put("size", 45_489_841)
                .put("browser_download_url", "$base/$asset").put("digest", digest?.let { "sha256:$it" } ?: JSONObject.NULL)))
    }

    private fun page(newest: JSONObject = release("XenDroid-v183-37d0c53f", v183, "XenDroid_Release_37d0c53f.apk", digest183)) = JSONArray()
        .put(release("XenDroid-v185-c21c84bb", preview, "XenDroid_Release_c21c84bb.apk", "1".repeat(64), prerelease = true))
        .put(newest)
        .put(release("XenDroid-v173-20c4aabb", v173, "XenDroid_Release_20c4aabb.apk", digest173))
        .toString()

    private fun at(published: String, after: Duration) = Instant.parse(published).plus(after).toEpochMilli()

    @Test fun theEntryInstallsTheReleaseApkWithItsPinnedSigner() {
        assertEquals("Xendroid+", entry.title)
        assertEquals("install", entry.mode)
        assertEquals("xendroid.compose.fork", entry.packageId)
        assertEquals("phforner0/Xendroid-Plus", entry.repository)
        assertEquals(VerifiedReleaseSource.GitHub, entry.releaseSource)
        assertEquals("244a056f07aa5412c65544ab94048f560a4a95f8ac2ff6f0934d93cd43ae0ee9", entry.signerSha256)
        assertEquals(29, entry.minSdk)
        assertEquals(listOf("arm64-v8a"), entry.abis)
        assertEquals("Xbox 360", entry.systems)
        assertEquals("AGPL-3.0", entry.license)
        assertTrue(entry.experimental)
        assertEquals(setOf(entry.signerSha256), entry.updateSource().signers)
        assertEquals("https://api.github.com/repos/phforner0/Xendroid-Plus/releases?per_page=10", app.apiUrl())
        // Only the experimental entries say so, and Eden Duo also names its license.
        assertEquals(listOf("xendroid", "hokkaido", "fractal", "swap2-native"), VerifiedAppCatalog.emulators.filter { it.experimental }.map { it.id })
        assertEquals(listOf("xendroid", "hokkaido", "fractal", "swap2-native", "eden-duo"), VerifiedAppCatalog.emulators.filter { it.license != null }.map { it.id })
    }

    @Test fun aReleaseNamedForItsAppGivesItsVersion() {
        assertEquals("0.4.0", releaseNameVersion("Xendroid+ 0.4.0", "Xendroid+"))
        assertEquals("0.5.0-preview.185", releaseNameVersion("Xendroid+ v0.5.0-preview.185", "Xendroid+"))
        for (name in listOf("0.4.0", "XenDroid-v183-37d0c53f", "Xendroid+ build 183", "Xendroid+", "Xendroid+ 0", "Other 0.4.0", "Xendroid+ 0.4.0 hotfix", "")) {
            assertNull(name, releaseNameVersion(name, "Xendroid+"))
        }
    }

    @Test fun theReleaseAssetGlobMatchesOnlyTheReleaseApk() {
        assertTrue(entry.matchesAsset("XenDroid_Release_37d0c53f.apk", 36))
        assertTrue(entry.matchesAsset("XenDroid_Release_20c4aabb.apk", 29))
        for (name in listOf("XenDroid_Debug_37d0c53f.apk", "xendroid_release_37d0c53f.apk", "XenDroid_Release_37d0c53f.apk.sha256",
                "XenDroid_Release_37d0c53f.aab", "XenDroid_Release_37d0c53f.zip", "Other_XenDroid_Release_37d0c53f.apk")) {
            assertFalse(name, entry.matchesAsset(name, 36))
        }
    }

    @Test fun aPrereleaseIsNeverACandidate() {
        val found = parseVerifiedAppCandidates(page(), app, sdk = 36)
        assertEquals(listOf("XenDroid-v183-37d0c53f", "XenDroid-v173-20c4aabb"), found.releases.map { it.tag })
        val newest = found.releases.first()
        assertEquals("XenDroid_Release_37d0c53f.apk", newest.asset)
        assertEquals(digest183, newest.digest)
        // The page shows the version the release is named for, not its tag.
        assertEquals("0.4.183", newest.name)
        assertEquals("https://github.com/phforner0/Xendroid-Plus/releases/download/XenDroid-v183-37d0c53f/XenDroid_Release_37d0c53f.apk", newest.url)
    }

    @Test fun theNewestReleaseWaitsOutItsHoldWhileThePreviousOneIsOffered() {
        val found = parseVerifiedAppCandidates(page(), app, sdk = 36).releases
        val held = chooseVerifiedRelease(found, at(v183, Duration.ofHours(47)))
        assertEquals("XenDroid-v173-20c4aabb", held.release?.tag)
        assertEquals("XenDroid-v183-37d0c53f", held.newerHeld?.tag)
        assertEquals(at(v183, Duration.ofHours(48)), verifiedReleaseHoldUntil(held.newerHeld!!, at(v183, Duration.ofHours(47))))

        val cleared = chooseVerifiedRelease(found, at(v183, Duration.ofHours(48)))
        assertEquals("XenDroid-v183-37d0c53f", cleared.release?.tag)
        assertNull(cleared.newerHeld)
    }

    @Test fun aNewestReleaseThatFailsItsChecksFallsBackToThePreviousOne() {
        for (broken in listOf(
            release("XenDroid-v183-37d0c53f", v183, "XenDroid_Release_37d0c53f.apk", null),
            release("XenDroid-v183-37d0c53f", v183, "XenDroid_Release_37d0c53f.apk", "nothex"),
            release("XenDroid-v183-37d0c53f", v183, "XenDroid_Debug_37d0c53f.apk", digest183),
        )) {
            val found = parseVerifiedAppCandidates(page(broken), app, sdk = 36)
            assertEquals(listOf("XenDroid-v173-20c4aabb"), found.releases.map { it.tag })
            val choice = chooseVerifiedRelease(found.releases, at(v183, Duration.ofDays(3)))
            assertEquals("XenDroid_Release_20c4aabb.apk", choice.release?.asset)
            assertEquals(digest173, choice.release?.digest)
        }
    }
}
