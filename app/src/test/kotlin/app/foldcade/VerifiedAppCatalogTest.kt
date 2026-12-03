// SPDX-License-Identifier: MIT

package app.foldcade

import app.foldcade.language.PluginCatalogStatus
import java.io.File
import java.time.Instant
import javax.xml.parsers.DocumentBuilderFactory
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class VerifiedAppCatalogTest {
    private val entries = VerifiedAppCatalog.emulators.associateBy { it.id }

    private fun fixture(name: String) =
        checkNotNull(javaClass.getResource("/verified-apps/$name.json")).readText()

    @Test fun choosingAnInstalledAppLeavesVerifiedUpdateSourcesUnchanged() {
        val installable = VerifiedAppCatalog.installable
        val recomps = app.foldcade.plugins.recomp.RecompCatalog.entries.map { it.packageId }.toSet()
        val emulators = VerifiedAppCatalog.emulators.filter { it.mode == "install" }.map { it.packageId }.toSet()
        val outside = "com.example.viewer"
        val installed = (recomps + emulators + outside).map {
            app.foldcade.language.LaunchableApp(it, "Viewer", false)
        }
        val choices = appLaunchChoices(installed, VerifiedAppCatalog.packageIds, VerifiedAppCatalog.emulatorPackageIds + recomps)
        assertEquals("Unverified", choices.single { it.choice?.installedAppPackage() == outside }.detail)
        assertTrue(choices.filterNot { it.choice?.installedAppPackage() == outside }.all { it.detail == app.foldcade.language.PlayerChoiceCopy.directLaunch })
        assertEquals(emulators, choices.filter { it.otherEmulator }.mapNotNull { it.choice?.installedAppPackage() }.toSet())
        assertEquals(recomps, installable.filter { it.recomp != null }.map { it.source.packageName }.toSet())
        assertEquals(emulators, installable.filter { it.emulator != null }.map { it.source.packageName }.toSet())
        assertFalse(installable.any { it.source.packageName == outside })
    }

    @Test fun installerPreflightRequiresTheExactPinnedSignerOnTheStagedArchive() {
        val source = app.foldcade.language.PluginSource(
            packageName = "com.example.viewer", label = "Viewer", name = "Viewer", detail = "", mark = "",
            repository = "example/viewer", asset = "viewer.apk", signers = setOf("a".repeat(64)),
        )
        val archive = PluginArchive(source.packageName, 1, source.signers)
        assertNull(stagedArchiveRefusal(source, archive))
        assertEquals(VerifiedAppRefusal.Signer, stagedArchiveRefusal(source, archive.copy(signers = setOf("b".repeat(64)))))
        assertEquals(VerifiedAppRefusal.Signer, stagedArchiveRefusal(source, archive.copy(signers = emptySet())))
        assertEquals(VerifiedAppRefusal.Signer, stagedArchiveRefusal(source, archive.copy(signers = source.signers + "b".repeat(64))))
        assertEquals(VerifiedAppRefusal.Package, stagedArchiveRefusal(source, archive.copy(packageName = "com.example.other")))
        assertEquals(VerifiedAppRefusal.Unreadable, stagedArchiveRefusal(source, null))
    }

    @Test fun catalogPackagesAreVisibleAndOnlyInstallEntriesHaveDownloadPolicies() {
        val namespace = "http://schemas.android.com/apk/res/android"
        val document = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(File("src/main/AndroidManifest.xml"))
        val queries = document.getElementsByTagName("queries").item(0)
        val visible = (0 until queries.childNodes.length)
            .mapNotNull { queries.childNodes.item(it).attributes?.getNamedItemNS(namespace, "name")?.nodeValue }
            .toSet()
        val emulatorApps = VerifiedAppCatalog.installable.mapNotNull { it.emulator }
        assertEquals(9, emulatorApps.size)
        assertEquals(11, entries.values.count { it.mode == "link-out" })
        assertEquals(emulatorApps.toSet(), entries.values.filter { it.linkOutUrl == null }.toSet())
        assertTrue(entries.getValue("eden").installCandidate)
        for (entry in entries.values) {
            assertTrue(entry.packageId, entry.packageId in visible)
            assertTrue(entry.otherPackageIds.all(visible::contains))
        }
    }

    @Test fun catalogRejectsUnexpectedFieldsAndInvalidPinsOrModes() {
        val json = checkNotNull(javaClass.getResource("/emulator-catalog.json")).readText()
        for (field in listOf("bios", "firmware", "keys", "rom", "downloadUrl")) {
            val updated = json.replaceFirst("\"mode\": \"link-out\"", "\"mode\": \"link-out\", \"$field\": \"value\"")
            assertThrows(IllegalArgumentException::class.java) { parseEmulatorCatalog(updated) }
        }
        for (bad in listOf(
            json.replaceFirst("\"link-out\"", "\"skip\""),
            json.replaceFirst("\"melonds\"", "\"azahar\""),
            json.replaceFirst(entries.getValue("azahar").signerSha256!!, "abcd"),
            json.replaceFirst("https://eden-emu.dev/downloads", "https://eden-emu.dev/download.apk"),
            json.replaceFirst("\"mode\": \"link-out\"", "\"mode\": \"link-out\", \"source\": \"github-release\""),
        )) assertThrows(IllegalArgumentException::class.java) {
            parseEmulatorCatalog(bad)
        }
    }

    @Test fun githubSelectsTheVanillaAssetAndRequiresTheReleaseChecksum() {
        val azahar = entries.getValue("azahar")
        val source = azahar.updateSource()
        val policy = VerifiedApp(source, emulator = azahar)
        val root = JSONObject(fixture("azahar"))
        fun parse() = parseCatalogRelease(root, source, ReleaseChannel.Stable, policy, sdk = 33)
        val release = checkNotNull(parse())
        assertEquals("azahar-android-vanilla-2127.1.apk", release.asset)
        assertEquals("237e005c31f547b85d2483aa35ad63b789a222c0fc211ec8c93f2cb1c9eda600", release.digest)
        assertNull(release.versionCode)
        root.put("prerelease", true)
        assertNull(parse())
        root.put("prerelease", false)
        val asset = root.getJSONArray("assets").getJSONObject(0)
        asset.put("size", MAX_VERIFIED_APP_APK_BYTES + 1)
        assertThrows(IllegalArgumentException::class.java) { parse() }
        asset.put("size", MAX_VERIFIED_APP_APK_BYTES)
        asset.put("browser_download_url", release.url.replace("github.com", "example.org"))
        assertThrows(IllegalArgumentException::class.java) { parse() }
        asset.put("browser_download_url", release.url)
        asset.remove("digest")
        assertThrows(IllegalArgumentException::class.java) { parse() }
        val sidecar = "${release.asset}.sha256"
        root.getJSONArray("assets").put(JSONObject()
            .put("name", sidecar).put("size", 64)
            .put("browser_download_url", "${release.url}.sha256"))
        assertEquals("${release.url}.sha256", parse()?.checksumUrl)
    }

    @Test fun dolphinUsesNumberedReleases() {
        val entry = entries.getValue("dolphin")
        val app = VerifiedApp(entry.updateSource(), emulator = entry)
        assertEquals("https://dolphin-emu.org/update/latest/beta", app.apiUrl())
        assertEquals("2609b", parseSiteRelease(fixture("dolphin"), app.releaseSource)?.tag)
    }

    @Test fun githubPageFindsTheNewestStableReleaseWithAnUnambiguousMatchingAsset() {
        val entry = entries.getValue("azahar")
        val app = VerifiedApp(entry.updateSource(), emulator = entry)
        assertEquals("https://api.github.com/repos/azahar-emu/azahar/releases?per_page=10", app.apiUrl())
        val previous = JSONObject(fixture("azahar"))
        val newest = JSONObject(fixture("azahar"))
            .put("tag_name", "2128.0")
            .put("published_at", "2026-12-02T20:00:00Z")
        fun parse() = parseVerifiedAppReleases(JSONArray().put(previous).put(newest).toString(), app, sdk = 33)

        newest.put("draft", true)
        assertEquals("2127.1", parse()?.tag)
        newest.put("draft", false).put("prerelease", true)
        assertEquals("2127.1", parse()?.tag)
        newest.put("prerelease", false).put("tag_name", "nightly-release")
        assertEquals("2127.1", parse()?.tag)
        newest.put("tag_name", "2128.0").getJSONArray("assets").put(JSONObject().put("name", "azahar-android-vanilla-other.apk"))
        assertEquals("2127.1", parse()?.tag)

        newest.put("assets", JSONArray().put(JSONObject().put("name", "azahar-linux.zip")))
        assertEquals("2127.1", parse()?.tag)
        previous.put("assets", JSONArray())
        assertNull(parse())
        assertEquals(PluginCatalogStatus.NotPublished, releaseStatus(parse(), null))
    }

    @Test fun invalidNewestApkFallsBackToThePreviousValidRelease() {
        val entry = entries.getValue("azahar")
        val app = VerifiedApp(entry.updateSource(), emulator = entry)
        val previous = JSONObject(fixture("azahar"))
        val newest = JSONObject(fixture("azahar").replace("2127.1", "2128.0"))
            .put("published_at", "2026-12-02T20:00:00Z")
        val asset = newest.getJSONArray("assets").getJSONObject(0)
        val url = asset.getString("browser_download_url")
        val size = asset.getLong("size")
        fun parse() = parseVerifiedAppReleases(JSONArray().put(previous).put(newest).toString(), app, sdk = 33)

        assertEquals("2128.0", parse()?.tag)
        asset.put("size", MAX_VERIFIED_APP_APK_BYTES + 1)
        assertEquals("2127.1", parse()?.tag)
        asset.put("size", size).put("browser_download_url", url.replace("github.com", "example.org"))
        assertEquals("2127.1", parse()?.tag)
        asset.put("browser_download_url", "https://github.com/invalid URL")
        assertEquals("2127.1", parse()?.tag)
        asset.put("browser_download_url", url).put("digest", "sha256:invalid")
        assertEquals("2127.1", parse()?.tag)
        asset.remove("digest")
        assertEquals("2127.1", parse()?.tag)

        previous.getJSONArray("assets").getJSONObject(0).put("size", 0)
        assertEquals("Missing or ambiguous release checksum",
            assertThrows(EmulatorReleaseValidationException::class.java) { parse() }.detail)
    }

    @Test fun githubPageStopsAtTenReleasesEvenWhenTheEleventhHasAnApk() {
        val entry = entries.getValue("azahar")
        val app = VerifiedApp(entry.updateSource(), emulator = entry)
        val page = JSONArray()
        repeat(9) { index ->
            page.put(JSONObject().put("tag_name", "desktop-$index")
                .put("published_at", "2026-12-02T20:00:00Z").put("assets", JSONArray()))
        }
        val older = JSONObject(fixture("azahar"))
        assertEquals("2127.1", parseVerifiedAppReleases(page.put(older).toString(), app, sdk = 33)?.tag)

        page.put(9, JSONObject().put("tag_name", "desktop-tenth")
            .put("published_at", "2026-12-02T20:00:00Z").put("assets", JSONArray()))
        page.put(older)
        assertEquals(PluginCatalogStatus.NotPublished,
            releaseStatus(parseVerifiedAppReleases(page.toString(), app, sdk = 33), null))
    }

    @Test fun publisherSourcesGenerateCanonicalUrlsWithoutClaimingAChecksum() {
        val expected = mapOf(
            "dolphin" to "https://dl.dolphin-emu.org/releases/2609b/dolphin-2609b.apk",
            "ppsspp" to "https://www.ppsspp.org/files/1_20_4/ppsspp.apk",
            "retroarch" to "https://buildbot.libretro.com/stable/1.22.2/android/RetroArch_aarch64.apk",
        )
        expected.forEach { (id, url) ->
            val release = checkNotNull(parseSiteRelease(fixture(id), entries.getValue(id).releaseSource))
            assertEquals(url, release.url)
            assertNull(release.digest)
            assertNull(release.checksumUrl)
            assertNull(release.versionCode)
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseSiteRelease(fixture("dolphin").replace("dl.dolphin-emu.org", "evil.example"), VerifiedReleaseSource.Dolphin)
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseSiteRelease(fixture("ppsspp").replace("v1.20.4", "../1.20.4"), VerifiedReleaseSource.Ppsspp)
        }
        assertEquals("https://www.ppsspp.org/files/1_21/ppsspp.apk",
            parseSiteRelease(fixture("ppsspp").replace("v1.20.4", "v1.21"), VerifiedReleaseSource.Ppsspp)?.url)
        assertNull(parseSiteRelease(fixture("retroarch").replace("\"prerelease\":false", "\"prerelease\":true"), VerifiedReleaseSource.Libretro))
    }

    @Test fun githubMatchesTheCatalogAssetAndSelectsTheArmsx2BuildBySdk() {
        val releases = JSONObject(fixture("github"))
        fun checkAsset(id: String, sdk: Int, expected: String) {
            val entry = entries.getValue(id)
            val source = entry.updateSource()
            val release = checkNotNull(parseCatalogRelease(
                releases.getJSONObject(id), source, ReleaseChannel.Stable, VerifiedApp(source, emulator = entry), sdk,
            ))
            assertEquals(expected, release.asset)
            assertTrue(Regex("[a-f0-9]{64}").matches(checkNotNull(release.digest)))
        }
        val variants = mapOf(26 to "legacy-armv8.0-sdk26", 30 to "a11-armv8.2-sdk30", 33 to "a13-armv8.2-sdk33", 35 to "a15-armv8.2-sdk35")
        for ((sdk, variant) in variants) {
            for (deviceSdk in sdk..(variants.keys.firstOrNull { it > sdk }?.minus(1) ?: 40)) {
                checkAsset("armsx2", deviceSdk, "ARMSX2-3.0.1-$variant.apk")
            }
        }
        checkAsset("emucorex", 33, "EmuCoreX.v0.6.3.apk")
        checkAsset("melonds", 33, "app-gitHub-prod-release.apk")
        checkAsset("aps3e", 33, "2.43.apk")
        checkAsset("flycast", 33, "flycast-2.7.apk")
    }

    @Test fun holdSignerAndVersionAreIndependentGates() {
        val source = entries.getValue("retroarch").updateSource()
        val archive = PluginArchive(source.packageName, 1763607214, source.signers)
        assertEquals(PluginVerification.Verified, verifyPluginArchive(archive, 1763607213, source))
        assertEquals(PluginVerification.WrongPackage, verifyPluginArchive(archive.copy(packageName = "com.retroarch"), null, source))
        assertEquals(PluginVerification.WrongSigner, verifyPluginArchive(archive.copy(signers = setOf("a".repeat(64))), null, source))
        assertEquals(PluginVerification.NotNewer, verifyPluginArchive(archive, 1796238476, source))
        assertEquals(PluginVerification.NotNewer, verifyPluginArchive(archive, archive.versionCode, source))
        val release = checkNotNull(parseSiteRelease(fixture("retroarch"), VerifiedReleaseSource.Libretro))
        val until = Instant.parse("2025-11-22T02:54:53Z").toEpochMilli()
        assertEquals(until, verifiedReleaseHoldUntil(release, until - 1))
        assertNull(verifiedReleaseHoldUntil(release, until))
        assertFalse(mayAutoUpdateVerifiedApp(true, false, null))
    }
}
