// SPDX-License-Identifier: MIT

package app.foldcade

import java.time.Duration
import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/**
 * Fractal's GitHub releases, shaped as the API lists them on Dec 8 2026: every one is a
 * prerelease, a beta. Only Fractal's entry takes them; every other emulator stays on stable.
 */
class FractalCatalogTest {
    private val entry = VerifiedAppCatalog.emulators.single { it.id == "fractal" }
    private val app = VerifiedApp(entry.updateSource(), emulator = entry)

    private val v03 = "2026-12-06T17:14:31Z"
    private val v02 = "2026-11-22T12:53:56Z"
    private val v01 = "2026-11-15T02:48:37Z"
    private val digest03 = "cfc295c65803de9b051be38255c0000849f835737e2eab08c082b7c29bb58267"
    private val digest02 = "34845f16551dfbd018febe3e3d2f271b91134cbb0bdc1e68ce8927892856af31"
    private val digest01 = "aa21556163ed3d784163073b2c230f324d8b1322fa6ade811efba40b734a0698"

    private fun release(version: String, published: String, digest: String?, asset: String = "Fractal-v$version-beta.apk",
        prerelease: Boolean = true, draft: Boolean = false, repository: String = "dfdx047/Fractal"): JSONObject {
        val tag = "v$version-beta"
        return JSONObject().put("tag_name", tag).put("name", "Fractal $tag").put("draft", draft).put("prerelease", prerelease)
            .put("published_at", published)
            .put("assets", JSONArray().put(JSONObject().put("name", asset).put("size", 39_819_744)
                .put("browser_download_url", "https://github.com/$repository/releases/download/$tag/$asset")
                .put("digest", digest?.let { "sha256:$it" } ?: JSONObject.NULL)))
    }

    private fun page(newest: JSONObject = release("0.3", v03, digest03)) = JSONArray()
        .put(newest)
        .put(release("0.2", v02, digest02))
        .put(release("0.1", v01, digest01))
        .toString()

    private fun at(published: String, after: Duration) = Instant.parse(published).plus(after).toEpochMilli()

    @Test fun theEntryInstallsTheBetaApkWithItsPinnedV3Signer() {
        assertEquals("Fractal", entry.title)
        assertEquals("install", entry.mode)
        assertEquals("dev.dfd.fractal", entry.packageId)
        assertEquals("dfdx047/Fractal", entry.repository)
        assertEquals(VerifiedReleaseSource.GitHub, entry.releaseSource)
        // The v3 signer, CN=Fractal: not the debug certificate that signs its v1/v2 blocks and heads its rotation lineage.
        assertEquals("593ee4d4550d353c65e26956f694bc85aa50cb0efbe2d7bdd7b7fcc23c1e72da", entry.signerSha256)
        assertEquals(setOf(entry.signerSha256), entry.updateSource().signers)
        assertEquals(30, entry.minSdk)
        assertEquals(listOf("arm64-v8a"), entry.abis)
        assertEquals("Wii U", entry.systems)
        assertEquals("MPL-2.0", entry.license)
        assertTrue(entry.experimental)
        assertTrue(entry.allowPrereleases)
        assertTrue(app.allowPrereleases)
        assertNull(entry.maxApkMegabytes)
        assertEquals("https://api.github.com/repos/dfdx047/Fractal/releases?per_page=10", app.apiUrl())
        assertTrue("dev.dfd.fractal" in VerifiedAppCatalog.experimentalPackageIds)
    }

    @Test fun onlyTheV3SignerMatchesThePin() {
        val fractal = "593ee4d4550d353c65e26956f694bc85aa50cb0efbe2d7bdd7b7fcc23c1e72da"
        val debug = "1a7325cfc351e27b9edf2882ace9ae2f1891989834de506e545c1f1a3fa9f532"
        val source = entry.updateSource()
        // apkContentsSigners is the current signer alone on Android 9 and later, where the v3 block is read.
        assertTrue(signersMatch(source, setOf(fractal)))
        // The lineage's first certificate, the one a v2-only reader would see, is refused, alone or beside it.
        assertFalse(signersMatch(source, setOf(debug)))
        assertFalse(signersMatch(source, setOf(debug, fractal)))
        assertFalse(signersMatch(source, emptySet()))
    }

    @Test fun releaseNamesGiveTheBetaVersion() {
        assertEquals("0.3-beta", releaseNameVersion("Fractal v0.3-beta", "Fractal"))
        val newest = parseVerifiedAppCandidates(page(), app, sdk = 36).releases.first()
        assertEquals("0.3-beta", newest.name)
        assertEquals("Fractal-v0.3-beta.apk", newest.asset)
        assertEquals(digest03, newest.digest)
        assertTrue(newest.prerelease)
        assertEquals("https://github.com/dfdx047/Fractal/releases/download/v0.3-beta/Fractal-v0.3-beta.apk", newest.url)
    }

    @Test fun theAssetGlobMatchesOnlyTheApk() {
        assertTrue(entry.matchesAsset("Fractal-v0.3-beta.apk", 36))
        assertTrue(entry.matchesAsset("Fractal-v1.0.apk", 36))
        for (name in listOf("Fractal-v0.3-beta.apk.sha256", "Fractal-v0.3-beta.aab", "fractal-v0.3-beta.apk", "Fractal-v0.3-beta.zip",
                "Other-Fractal-v0.3-beta.apk", "Fractal v0.3.apk")) {
            assertFalse(name, entry.matchesAsset(name, 36))
        }
    }

    @Test fun itsBetasAreCandidatesButNotDraftsOrOtherAssets() {
        val found = parseVerifiedAppCandidates(page(), app, sdk = 36)
        assertEquals(listOf("v0.3-beta", "v0.2-beta", "v0.1-beta"), found.releases.map { it.tag })
        assertNull(found.failure)
        for (broken in listOf(
            release("0.3", v03, digest03, draft = true),
            release("0.3", v03, digest03, asset = "Fractal-v0.3-beta.aab"),
            release("0.3", v03, null),
            release("0.3", v03, "nothex"),
        )) {
            val candidates = parseVerifiedAppCandidates(page(broken), app, sdk = 36)
            assertEquals(listOf("v0.2-beta", "v0.1-beta"), candidates.releases.map { it.tag })
        }
        // A tag named for nightlies is refused even here.
        assertFalse(app.acceptsRelease("nightly-release", prerelease = true))
        // A stable release, should one come, is taken as before.
        assertEquals(listOf("v0.3-beta", "v0.2-beta", "v0.1-beta"),
            parseVerifiedAppCandidates(page(release("0.3", v03, digest03, prerelease = false)), app, sdk = 36).releases.map { it.tag })
    }

    @Test fun theNewestBetaWaitsOutItsHoldWhileThePreviousOneIsOffered() {
        val found = parseVerifiedAppCandidates(page(), app, sdk = 36).releases
        val held = chooseVerifiedRelease(found, at(v03, Duration.ofHours(47)))
        assertEquals("v0.2-beta", held.release?.tag)
        assertEquals(digest02, held.release?.digest)
        assertEquals("v0.3-beta", held.newerHeld?.tag)
        val cleared = chooseVerifiedRelease(found, at(v03, Duration.ofHours(48)))
        assertEquals("v0.3-beta", cleared.release?.tag)
        assertNull(cleared.newerHeld)
    }

    @Test fun everyOtherEmulatorStillRefusesPrereleases() {
        val others = VerifiedAppCatalog.installable.mapNotNull { it.emulator }.filter { it.id !in setOf("fractal", "swap2-native") }
        assertTrue(others.size >= 10)
        for (other in others) {
            assertFalse(other.id, other.allowPrereleases)
            val verified = VerifiedApp(other.updateSource(), emulator = other)
            assertFalse(other.id, verified.allowPrereleases)
            // A tag of the shape the entry takes, as Hokkaido's android-<version>.
            val tag = when (other.id) {
                "hokkaido" -> "android-9.9"
                "retrods" -> "v9.9.0"
                else -> "v9.9"
            }
            assertFalse(other.id, verified.acceptsRelease(tag, prerelease = true))
            assertTrue(other.id, verified.acceptsRelease(tag, prerelease = false))
        }
        assertEquals(listOf("fractal", "swap2-native"), VerifiedAppCatalog.emulators.filter { it.allowPrereleases }.map { it.id })
        // Xendroid+'s preview, marked prerelease, is still skipped beside its stable releases.
        val xendroid = VerifiedAppCatalog.emulators.single { it.id == "xendroid" }
        val xendroidApp = VerifiedApp(xendroid.updateSource(), emulator = xendroid)
        val preview = JSONArray().put(JSONObject().put("tag_name", "XenDroid-v185-c21c84bb").put("name", "Xendroid+ 0.5.0").put("draft", false)
            .put("prerelease", true).put("published_at", v03)
            .put("assets", JSONArray().put(JSONObject().put("name", "XenDroid_Release_c21c84bb.apk").put("size", 45_489_841)
                .put("browser_download_url", "https://github.com/phforner0/Xendroid-Plus/releases/download/XenDroid-v185-c21c84bb/XenDroid_Release_c21c84bb.apk")
                .put("digest", "sha256:" + "1".repeat(64)))))
        assertTrue(parseVerifiedAppCandidates(preview.toString(), xendroidApp, sdk = 36).releases.isEmpty())
    }

    @Test fun onlyAGitHubInstallEntryMayAllowPrereleases() {
        fun catalog(extra: String) = """{"schemaVersion":1,"entries":[$extra]}"""
        val github = """{"id":"beta","title":"Beta","mode":"install","packageId":"com.example.beta","source":"github-release",
            |"repository":"example/beta","assetGlob":"Beta-*.apk","signerSha256":"${"a".repeat(64)}","systems":"Test","allowPrereleases":true}""".trimMargin()
        assertTrue(parseEmulatorCatalog(catalog(github)).single().allowPrereleases)
        val linked = """{"id":"linked","title":"Linked","mode":"link-out","packageId":"com.example.linked","linkOutUrl":"https://example.com/",
            |"systems":"Test","allowPrereleases":true}""".trimMargin()
        assertThrows(IllegalArgumentException::class.java) { parseEmulatorCatalog(catalog(linked)) }
        val dolphin = """{"id":"site","title":"Site","mode":"install","packageId":"com.example.site","source":"dolphin-update-json",
            |"assetGlob":"site-*.apk","signerSha256":"${"b".repeat(64)}","systems":"Test","allowPrereleases":true}""".trimMargin()
        assertThrows(IllegalArgumentException::class.java) { parseEmulatorCatalog(catalog(dolphin)) }
    }
}
