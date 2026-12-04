// SPDX-License-Identifier: MIT

package app.foldcade

import app.foldcade.language.PluginCatalogStatus
import app.foldcade.plugins.recomp.RecompCatalog
import java.time.Duration
import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/**
 * The 48-hour hold protects against a brand-new release, not against every release: Foldcade offers
 * the newest one past its hold that passes every check, and only says when a newer one will be ready.
 */
class ReleaseHoldChoiceTest {
    private val spirit = RecompCatalog.entries.single { it.id == "spirit-tracks-recomp" }
    private val app = VerifiedApp(spirit.updateSource(), recomp = spirit)

    // Spirit Tracks' real cadence on Dec 2, 2026, and the moment Jon looked: Dec 3, 8:19 PM Pacific.
    private val v057 = "2026-12-02T19:01:23Z"
    private val v056 = "2026-12-02T18:05:00Z"
    private val v055 = "2026-12-02T04:11:00Z"
    private val v054 = "2026-12-01T18:36:00Z"
    private val reported = Instant.parse("2026-12-04T04:19:00Z").toEpochMilli()

    private fun release(tag: String, published: String, checksums: Boolean = true): JSONObject {
        val base = "https://github.com/${spirit.repository}/releases/download/$tag"
        return JSONObject().put("tag_name", tag).put("published_at", published).put("prerelease", false)
            .put("assets", JSONArray().apply {
                put(JSONObject().put("name", "SpiritTracks.apk").put("size", 77_401_022)
                    .put("browser_download_url", "$base/SpiritTracks.apk")
                    .put("digest", "sha256:" + if (tag == spirit.releaseTag) spirit.releaseSha256
                        else tag.hashCode().toUInt().toString(16).padStart(64, '0')))
                if (checksums) put(JSONObject().put("name", "SHA256SUMS.txt").put("size", 120)
                    .put("browser_download_url", "$base/SHA256SUMS.txt"))
            })
    }

    private fun page(vararg releases: JSONObject) = JSONArray().apply { releases.forEach(::put) }.toString()

    private fun spiritPage() = page(
        release("v0.5.7", v057), release("v0.5.6", v056), release("v0.5.5", v055), release("v0.5.4", v054),
    )

    @Test fun anOlderClearedReleaseIsOfferedWhileTheNewestWaits() {
        val found = parseVerifiedAppCandidates(spiritPage(), app)
        assertEquals(listOf("v0.5.7", "v0.5.6", "v0.5.5", "v0.5.4"), found.releases.map { it.tag })

        // An hour before v0.5.5 cleared, v0.5.4 had long been past its hold.
        val before = chooseVerifiedRelease(found.releases, Instant.parse("2026-12-04T03:11:00Z").toEpochMilli())
        assertEquals("v0.5.4", before.release?.tag)
        assertNull(verifiedReleaseHoldUntil(before.release!!, reported))
        assertEquals("v0.5.7", before.newerHeld?.tag)

        val atReport = chooseVerifiedRelease(found.releases, reported)
        assertEquals("v0.5.5", atReport.release?.tag)
        assertEquals("v0.5.7", atReport.newerHeld?.tag)
        assertEquals(Instant.parse(v057).plus(Duration.ofHours(48)).toEpochMilli(),
            verifiedReleaseHoldUntil(atReport.newerHeld!!, reported))
        // A first install is offered: the chosen release has cleared, so Install is allowed.
        assertEquals(PluginCatalogStatus.Ready, releaseStatus(atReport.release, null))
    }

    @Test fun theChoiceMovesUpAsEachHoldEndsWithoutAnotherCheck() {
        val found = parseVerifiedAppCandidates(spiritPage(), app).releases
        val v056Clears = Instant.parse(v056).plus(Duration.ofHours(48)).toEpochMilli()
        val v057Clears = Instant.parse(v057).plus(Duration.ofHours(48)).toEpochMilli()
        assertEquals("v0.5.5", chooseVerifiedRelease(found, v056Clears - 1).release?.tag)
        assertEquals("v0.5.6", chooseVerifiedRelease(found, v056Clears).release?.tag)
        assertEquals("v0.5.7", chooseVerifiedRelease(found, v056Clears).newerHeld?.tag)
        val cleared = chooseVerifiedRelease(found, v057Clears)
        assertEquals("v0.5.7", cleared.release?.tag)
        assertNull(cleared.newerHeld)
    }

    @Test fun whenEveryReleaseIsHeldTheOneReadyFirstIsNamed() {
        val found = parseVerifiedAppCandidates(page(release("v0.5.7", v057), release("v0.5.6", v056)), app).releases
        val choice = chooseVerifiedRelease(found, reported)
        assertEquals("v0.5.6", choice.release?.tag)
        assertEquals(Instant.parse(v056).plus(Duration.ofHours(48)).toEpochMilli(),
            verifiedReleaseHoldUntil(choice.release!!, reported))
        assertFalse(mayAutoUpdateVerifiedApp(true, true, verifiedReleaseHoldUntil(choice.release!!, reported)))
        assertNull(chooseVerifiedRelease(emptyList(), reported).release)
    }

    @Test fun anOlderReleaseThatFailsParsingIsSkippedNeverRepaired() {
        // v0.5.5 lost its publisher checksum file: it is skipped, and v0.5.4 stands in.
        val found = parseVerifiedAppCandidates(page(
            release("v0.5.7", v057), release("v0.5.5", v055, checksums = false), release("v0.5.4", v054),
        ), app)
        assertEquals(listOf("v0.5.7", "v0.5.4"), found.releases.map { it.tag })
        assertEquals(listOf(Instant.parse(v055)), found.skippedPublished)
        assertEquals("v0.5.4", chooseVerifiedRelease(found.releases, reported).release?.tag)
        assertNotNull(found.releases.single { it.tag == "v0.5.4" }.checksumUrl)

        // With no valid release at all, the check fails closed rather than offering anything.
        val none = page(release("v0.5.5", v055, checksums = false))
        assertTrue(parseVerifiedAppCandidates(none, app).releases.isEmpty())
        assertThrows(EmulatorReleaseValidationException::class.java) { parseVerifiedAppReleases(none, app) }

        // The pinned release's digest still binds: a changed digest for v0.5.7 is skipped, not trusted.
        val tampered = release(spirit.releaseTag, v057)
        tampered.getJSONArray("assets").getJSONObject(0).put("digest", "sha256:" + "0".repeat(64))
        assertEquals(listOf("v0.5.4"), parseVerifiedAppCandidates(page(tampered, release("v0.5.4", v054)), app).releases.map { it.tag })
    }

    @Test fun aReleaseRefusedAtDownloadIsPassedOverForTheNextClearedOne() {
        val found = parseVerifiedAppCandidates(spiritPage(), app).releases
        val v055Release = found.single { it.tag == "v0.5.5" }
        val choice = chooseVerifiedRelease(found, reported) { mayReuseStagedRelease(v055Release, it) }
        assertEquals("v0.5.4", choice.release?.tag)

        // Every cleared release refused: the newest of them stays chosen, so the row says why it is blocked.
        val allRefused = chooseVerifiedRelease(found, reported) { it.tag in setOf("v0.5.5", "v0.5.4") }
        assertEquals("v0.5.5", allRefused.release?.tag)
    }

    @Test fun anInstalledCopyNewerThanEveryClearedReleaseIsNeverDowngraded() {
        val source = spirit.updateSource()
        val found = parseVerifiedAppCandidates(spiritPage(), app).releases
        val chosen = chooseVerifiedRelease(found, reported).release!!
        // Installed v0.5.7 (the catalog's pinned versionCode); v0.5.5 is older.
        val installed = spirit.versionCode
        assertEquals(PluginCatalogStatus.Current, releaseStatus(chosen.copy(versionCode = installed - 1), installed))
        assertEquals(PluginCatalogStatus.Current, releaseStatus(chosen.copy(versionCode = installed), installed))
        assertEquals(PluginVerification.NotNewer,
            verifyPluginArchive(PluginArchive(spirit.packageId, installed - 1, source.signers), installed, source))
        assertEquals(PluginVerification.NotNewer,
            verifyPluginArchive(PluginArchive(spirit.packageId, installed, source.signers), installed, source))
        assertEquals(PluginCatalogStatus.UpdateAvailable, releaseStatus(chosen.copy(versionCode = installed + 1), installed))
    }

    @Test fun anOlderClearedReleaseIsStillVerifiedAgainstThePinnedSigner() {
        val source = spirit.updateSource()
        assertEquals(setOf(spirit.signerSha256), source.signers)
        val archive = PluginArchive(spirit.packageId, 483_000, setOf("a".repeat(64)))
        assertEquals(PluginVerification.WrongSigner, verifyPluginArchive(archive, null, source))
        assertEquals(VerifiedAppRefusal.Signer, stagedArchiveRefusal(source, archive))
    }

    @Test fun aReleaseWithABadTimestampIsSkippedWithoutHidingTheRest() {
        val missing = release("v0.5.6", v056).apply { remove("published_at") }
        val malformed = release("v0.5.5", "yesterday")
        val found = parseVerifiedAppCandidates(page(missing, malformed, release("v0.5.4", v054)), app)
        assertEquals(listOf("v0.5.4"), found.releases.map { it.tag })
        assertEquals(listOf<Instant?>(null, null), found.skippedPublished)
        assertEquals("v0.5.4", chooseVerifiedRelease(found.releases, reported).release?.tag)
    }

    @Test fun theCatalogTagKeepsItsExactAssetAndEveryReleaseNeedsAChecksum() {
        // An entry whose publisher has no checksum file relies on GitHub's digest; without one, a release is skipped.
        val zelda = RecompCatalog.entries.single { it.id == "zelda64-recompiled" }
        val zeldaApp = VerifiedApp(zelda.updateSource(), recomp = zelda)
        fun zeldaRelease(tag: String, digest: Boolean) = JSONObject().put("tag_name", tag).put("published_at", v054)
            .put("assets", JSONArray().put(JSONObject().put("name", "Zelda64-Recompiled-Android-$tag.apk").put("size", 1000)
                .put("browser_download_url", "https://github.com/${zelda.repository}/releases/download/$tag/Zelda64-Recompiled-Android-$tag.apk")
                .apply { if (digest) put("digest", "sha256:" + "b".repeat(64)) }))
        val found = parseVerifiedAppCandidates(page(zeldaRelease("0.9", digest = false), zeldaRelease("0.8", digest = true)), zeldaApp)
        assertEquals(listOf("0.8"), found.releases.map { it.tag })
        assertEquals(1, found.skippedPublished.size)

        // On the catalog's own tag, an asset with another name that still matches the glob is refused.
        val renamed = zeldaRelease(zelda.releaseTag, digest = true)
        renamed.getJSONArray("assets").getJSONObject(0).put("name", "Zelda64-Recompiled-Android-other.apk")
            .put("browser_download_url", "https://github.com/${zelda.repository}/releases/download/${zelda.releaseTag}/Zelda64-Recompiled-Android-other.apk")
        assertTrue(parseVerifiedAppCandidates(page(renamed), zeldaApp).releases.isEmpty())
    }

    @Test fun singleReleaseSourcesHaveNothingOlderToOffer() {
        val retroarch = VerifiedAppCatalog.emulators.single { it.id == "retroarch" }
        val published = Instant.ofEpochMilli(reported).minus(Duration.ofHours(3))
        val newest = siteRelease(retroarch.releaseSource, "v1.22.2", published)
        val choice = chooseVerifiedRelease(listOf(newest), reported)
        assertEquals(newest, choice.release)
        assertNull(choice.newerHeld)
        assertEquals(published.plus(Duration.ofHours(48)).toEpochMilli(), verifiedReleaseHoldUntil(newest, reported))
    }

    @Test fun automaticUpdatesKeepTheirConditions() {
        val found = parseVerifiedAppCandidates(spiritPage(), app).releases
        val hold = verifiedReleaseHoldUntil(chooseVerifiedRelease(found, reported).release!!, reported)
        assertNull(hold)
        assertTrue(mayAutoUpdateVerifiedApp(true, true, hold))
        assertFalse(mayAutoUpdateVerifiedApp(false, true, hold))
        assertFalse(mayAutoUpdateVerifiedApp(true, false, hold))
        assertFalse(mayAutoUpdateVerifiedApp(true, null, hold))
        assertFalse(mayAutoUpdateVerifiedApp(true, true, reported + 1))
    }

    @Test fun emulatorPagesChooseTheSameWay() {
        val azahar = VerifiedAppCatalog.emulators.single { it.id == "azahar" }
        val emulator = VerifiedApp(azahar.updateSource(), emulator = azahar)
        val fixture = checkNotNull(javaClass.getResource("/verified-apps/azahar.json")).readText()
        val previous = JSONObject(fixture).put("published_at", "2026-11-20T00:00:00Z")
        val newest = JSONObject(fixture.replace("2127.1", "2128.0")).put("published_at", "2026-12-03T20:00:00Z")
        val found = parseVerifiedAppCandidates(page(newest, previous), emulator, sdk = 33).releases
        val choice = chooseVerifiedRelease(found, reported)
        assertEquals("2127.1", choice.release?.tag)
        assertEquals("2128.0", choice.newerHeld?.tag)
        // The existing single-release reader still returns the newest valid release, hold or not.
        assertEquals("2128.0", parseVerifiedAppReleases(page(newest, previous), emulator, sdk = 33)?.tag)
    }
}
