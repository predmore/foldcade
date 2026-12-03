package app.foldcade

import app.foldcade.language.PluginCatalogSetting
import app.foldcade.language.PluginCatalogStatus
import app.foldcade.plugins.recomp.RecompCatalog
import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RecompUpdatesTest {
    private val perfectDark = RecompCatalog.entries.single { it.id == "perfect-dark" }
    private val banjo = RecompCatalog.entries.single { it.id == "banjo-recompiled" }

    @Test fun perfectDarkRefusesThePreviousSignerEvenForTheSameVersionOrAMultiSignedApk() {
        val source = perfectDark.updateSource()
        val actual = PluginArchive(perfectDark.packageId, perfectDark.versionCode, source.signers)
        val oldSigner = "f5d3c6e640a78bda354bbaa8007e06cd0c8bf053ac8b65bfeac02c656e59bcff"
        assertFalse(signersMatch(source, setOf(oldSigner)))
        assertTrue(signersMatch(source, actual.signers))
        assertEquals(PluginVerification.Verified, verifyPluginArchive(actual, null, source))
        assertEquals(PluginVerification.WrongSigner,
            verifyPluginArchive(actual.copy(signers = setOf(oldSigner)), actual.versionCode, source))
        assertEquals(PluginVerification.WrongSigner,
            verifyPluginArchive(actual.copy(signers = source.signers + oldSigner), null, source))
        assertTrue(perfectDark.installedSignerWarning().contains("before uninstalling"))
    }

    @Test fun releaseIsHeldUntilExactly48HoursAfterPublication() {
        val published = Instant.parse("2026-11-15T20:00:00Z")
        val opens = Instant.parse("2026-11-17T20:00:00Z").toEpochMilli()
        assertEquals(opens, verifiedHoldUntil(published, opens - 1))
        assertNull(verifiedHoldUntil(published, opens))
        assertNull(verifiedHoldUntil(published, opens + 1))
    }

    @Test fun replacingTheApkOrChecksumRestartsTheHold() {
        val name = banjo.releaseAsset
        val original = release("v1", "2026-11-15", name, "$name.sha256")
        val assets = original.getJSONArray("assets")
        assets.getJSONObject(0).put("updated_at", "2026-11-18T00:00:00Z")
        assets.getJSONObject(1).put("updated_at", "2026-11-19T00:00:00Z")
        val parsed = parseRecompReleases(JSONArray().put(original).toString(), banjo.updateSource(), banjo)!!
        val opens = Instant.parse("2026-11-21T00:00:00Z").toEpochMilli()
        assertEquals(opens, verifiedReleaseHoldUntil(parsed, opens - 1))
        assertNull(verifiedReleaseHoldUntil(parsed, opens))
        assertFalse(mayReuseStagedRelease(parsed.copy(assetUpdated = null), parsed))
    }

    @Test fun autoUpdateRequiresOptInAnInstalledMatchingSignerAndAnExpiredHold() {
        assertFalse(mayAutoUpdateVerifiedApp(false, true, null))
        assertTrue(mayAutoUpdateVerifiedApp(true, true, null))
        assertFalse(mayAutoUpdateVerifiedApp(true, true, 1L))
        assertFalse(mayAutoUpdateVerifiedApp(true, false, null))
        assertFalse(mayAutoUpdateVerifiedApp(true, null, null))
    }

    @Test fun updatePreferencesDefaultToNotifyAndPersistIndependentlyPerApp() {
        val prefs = MemoryPrefs()
        val first = SessionStore(prefs)
        assertFalse(first.recompAutoUpdate(perfectDark.packageId))
        first.setRecompAutoUpdate(perfectDark.packageId, true)
        val reopened = SessionStore(prefs)
        assertTrue(reopened.recompAutoUpdate(perfectDark.packageId))
        assertFalse(reopened.recompAutoUpdate(banjo.packageId))
        reopened.setRecompAutoUpdate(perfectDark.packageId, false)
        assertFalse(first.recompAutoUpdate(perfectDark.packageId))
    }

    @Test fun usesTheLatestStableReleaseWithAMatchingApkAndKeepsItsChecksum() {
        val name = "BanjoRecompiled-v0.1.9-Android-ARM64.apk"
        val tag = "android-v0.1.9"
        val json = JSONArray()
            .put(release(tag, "2026-11-15", name, "$name.sha256"))
            .put(release("no-android", "2026-11-18", "source.zip"))
            .put(release("test", "2026-11-19", name, "$name.sha256").put("prerelease", true))
            .put(release("draft", "2026-11-20", name, "$name.sha256").put("draft", true))
            .put(release("older", "2026-11-14", name, "$name.sha256"))
        val parsed = parseRecompReleases(json.toString(), banjo.updateSource(), banjo)!!
        assertEquals(tag, parsed.tag)
        assertEquals(name, parsed.asset)
        assertEquals("https://github.com/${banjo.repository}/releases/download/$tag/$name.sha256", parsed.checksumUrl)
        assertEquals(Instant.parse("2026-11-15T00:00:00Z"), parsed.published)
    }

    @Test fun rejectsAmbiguousMatchesMissingChecksumsAndUrlsOutsideTheRepository() {
        val name = banjo.releaseAsset
        val ambiguous = release("v1", "2026-11-15", name, name, "$name.sha256")
        val noChecksum = release("v1", "2026-11-15", name)
        val otherRepo = release("v1", "2026-11-15", name, "$name.sha256").apply {
            getJSONArray("assets").getJSONObject(0).put("browser_download_url",
                "https://github.com/another/repo/releases/download/v1/$name")
        }
        for (bad in listOf(ambiguous, noChecksum, otherRepo)) {
            assertThrows(IllegalArgumentException::class.java) {
                parseRecompReleases(JSONArray().put(bad).toString(), banjo.updateSource(), banjo)
            }
        }
    }

    @Test fun checksumCoversOnlyTheNamedApkAndRefusesConflictingEntries() {
        val hash = "A".repeat(64)
        val name = banjo.releaseAsset
        assertEquals(hash.lowercase(), publisherDigest("$hash  another.apk\n$hash *$name\r\n", name))
        assertEquals(hash.lowercase(), publisherDigest(hash, name, allowBare = true))
        assertThrows(NoSuchElementException::class.java) { publisherDigest(hash, name) }
        assertThrows(NoSuchElementException::class.java) { publisherDigest("$hash  another.apk", name) }
        assertThrows(IllegalArgumentException::class.java) { publisherDigest("$hash  $name\n$hash  $name", name) }
    }

    @Test fun prereleaseOnlyAndStableChannelsUseTheCatalogPolicy() {
        val golden = RecompCatalog.entries.single { it.id == "gsrecomp" }
        assertTrue(golden.acceptsRelease("0.9.4", prerelease = true))
        val sonic = RecompCatalog.entries.single { it.id == "sonic3air" }
        assertFalse(sonic.acceptsRelease("v26.12.01.0-preview", prerelease = false))
        assertTrue(sonic.acceptsRelease("v26.12.01.0-stable", prerelease = false))
        val sunshine = RecompCatalog.entries.single { it.id == "mareshine" }
        assertFalse(sunshine.acceptsRelease("v2.3.0-rc.3", prerelease = false))
        val awakening = RecompCatalog.entries.single { it.id == "las-recomp" }
        assertFalse(awakening.acceptsRelease("nightly", prerelease = false))
    }

    @Test fun sonicVersionNamesOrderTheSameVersionCodeAndDowngradesAreRefused() {
        val sonic = RecompCatalog.entries.single { it.id == "sonic3air" }
        val source = sonic.updateSource()
        val archive = PluginArchive(sonic.packageId, 1, source.signers)
        assertTrue(sonicReleaseIsNewer("26.03.28.0", "24.02.02.0"))
        assertFalse(sonicReleaseIsNewer("26.03.28.0", "26.03.28.0"))
        assertTrue(sonicReleaseIsNewer("26.03.28.0", "26.03.28.0-preview"))
        assertFalse(sonicReleaseIsNewer("26.03.28.0", "26.10.09.0"))
        assertEquals(PluginVerification.Verified, verifyPluginArchive(archive, 1, source, allowSameCode = true))
        assertEquals(PluginVerification.NotNewer, verifyPluginArchive(archive, 2, source, allowSameCode = true))
    }

    @Test fun sameCodeUpdateSurvivesReturningFromInstallPermission() {
        val latest = PluginRelease("v26.03.28.0-stable", "", 1L, versionCode = 1L, versionName = "26.03.28.0")
        val state = PluginCatalogSetting(PluginCatalogStatus.NeedsPermission, installed = true)
        assertEquals(PluginCatalogStatus.UpdateAvailable, reassessedStatus(
            state, 1L, 1L, installsAllowed = true, release = latest,
            statusForRelease = { release, _ ->
                if (sonicReleaseIsNewer(release?.name, "24.02.02.0")) PluginCatalogStatus.UpdateAvailable
                else PluginCatalogStatus.Current
            },
        ))
    }

    private fun release(tag: String, day: String, vararg names: String): JSONObject =
        JSONObject().put("tag_name", tag).put("published_at", "${day}T00:00:00Z").put("assets", JSONArray().apply {
            for (name in names) {
                put(JSONObject().put("name", name).put("size", 120)
                    .put("browser_download_url", "https://github.com/${banjo.repository}/releases/download/$tag/$name"))
            }
        })
}
