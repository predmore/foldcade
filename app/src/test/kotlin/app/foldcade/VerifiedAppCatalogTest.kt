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
        val choices = appLaunchChoices(installed, VerifiedAppCatalog.packageIds, VerifiedAppCatalog.emulatorPackageIds)
        assertEquals("Unverified", choices.single { it.choice?.installedAppPackage() == outside }.detail)
        assertTrue(choices.filterNot { it.choice?.installedAppPackage() == outside }.all { it.detail == null })
        assertEquals(emulators, choices.filter { it.otherEmulator }.mapNotNull { it.choice?.installedAppPackage() }.toSet())
        assertEquals(recomps, installable.filter { it.recomp != null }.map { it.source.packageName }.toSet())
        assertEquals(emulators, installable.filter { it.emulator != null }.map { it.source.packageName }.toSet())
        assertFalse(installable.any { it.source.packageName == outside })
    }

    @Test fun edenDuoInstallsStableArm64ReleasesWhileStockStaysALink() {
        val entry = entries.getValue("eden-duo")
        val app = VerifiedApp(entry.updateSource(), emulator = entry)
        assertEquals("dev.igawa6.edenduo", entry.packageId)
        assertEquals("igawa6/eden-duo", entry.repository)
        assertEquals("91e91c79fa67c0e0a372106e599b49910b2237f194f5285d11b796e49d3bf4d1", entry.signerSha256)
        assertEquals(33, entry.minSdk)
        assertEquals(listOf("arm64-v8a"), entry.abis)
        assertTrue(app.acceptsRelease("v1.4.1", prerelease = false))
        assertFalse(app.acceptsRelease("v1.4.1", prerelease = true))
        assertTrue(app.matchesAsset("EdenDuo-1.4.1.apk", 33))
        assertFalse(app.matchesAsset("Eden-1.4.1.apk", 33))
        assertEquals("link-out", entries.getValue("eden").mode)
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
        assertEquals(18, emulatorApps.size)
        assertEquals(10, entries.values.count { it.mode == "link-out" })
        assertEquals(emulatorApps.toSet(), entries.values.filter { it.linkOutUrl == null }.toSet())
        val duo = entries.getValue("ppsspp-duo")
        assertEquals("https://github.com/mkaflowski/PPSSPP-Duo/releases/latest", duo.linkOutUrl)
        assertFalse(duo.installCandidate)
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

    @Test fun allOtherEmulatorsRequireChecksumsAndKeepChecksumRefusals() {
        for (app in VerifiedAppCatalog.installable.filter { it.emulator != null }) {
            if (app.id in setOf("dolphin", "ppsspp", "retroarch")) continue
            assertTrue(app.id, app.requiresReleaseChecksum)
            assertTrue(app.id, app.keepSavedRefusal(VerifiedAppRefusal.Checksum))
        }
    }

    @Test fun publisherSourcesGenerateCanonicalUrlsWithoutClaimingAChecksum() {
        val expected = mapOf(
            "dolphin" to "https://dl.dolphin-emu.org/releases/2609b/dolphin-2609b.apk",
            "ppsspp" to "https://www.ppsspp.org/files/1_20_4/ppsspp.apk",
            "retroarch" to "https://buildbot.libretro.com/stable/1.22.2/android/RetroArch_aarch64.apk",
        )
        expected.forEach { (id, url) ->
            val entry = entries.getValue(id)
            val release = checkNotNull(parseSiteRelease(fixture(id), entry.releaseSource))
            val app = VerifiedApp(entry.updateSource(), emulator = entry)
            assertTrue(id, apkMatchesReleaseDigests(listOfNotNull(release.digest), "a".repeat(64), app.requiresReleaseChecksum))
            assertFalse(apkMatchesReleaseDigests(listOf("b".repeat(64)), "a".repeat(64), app.requiresReleaseChecksum))
            assertFalse(app.keepSavedRefusal(VerifiedAppRefusal.Checksum))
            assertTrue(app.keepSavedRefusal(VerifiedAppRefusal.Signer))
            assertTrue(VerifiedApp(app.source, emulator = entry.copy(publicSigner = true)).requiresReleaseChecksum)
            assertTrue(VerifiedApp(app.source, emulator = entry.copy(id = "another")).requiresReleaseChecksum)
            assertTrue(VerifiedApp(app.source, emulator = entry.copy(source = "github-release")).requiresReleaseChecksum)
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

    private fun gameNativeRelease(asset: String, size: Long = 575_657_987, digest: String? = "sha256:" + "4".repeat(64)) =
        JSONObject().put("tag_name", "v1.4.1").put("prerelease", false).put("published_at", "2026-11-25T13:26:32Z")
            .put("assets", JSONArray().put(JSONObject().put("name", asset).put("size", size)
                .put("browser_download_url", "https://github.com/utkarshdalal/GameNative/releases/download/v1.4.1/$asset")
                .apply { digest?.let { put("digest", it) } }))

    @Test fun gameNativeOptsInToALargeDownloadOfItsPhoneBuildOnly() {
        val entry = entries.getValue("gamenative")
        val source = entry.updateSource()
        val app = VerifiedApp(source, emulator = entry)
        assertEquals("install", entry.mode)
        assertEquals(setOf("84f18931feba0334b66e5d1fc94a3f396a77f2b384c4a5da90ec76c59cb629de"), source.signers)
        // Its APK carries the developer's key only from Android 13; older devices would see the rotated-from key.
        assertEquals(33, entry.minSdk)
        assertEquals(1024L * 1024 * 1024, app.maxApkBytes)
        assertTrue(app.largeDownload)
        assertEquals("https://api.github.com/repos/utkarshdalal/GameNative/releases?per_page=10", app.apiUrl())
        // Recognised, never installed: the paid build isn't on GitHub.
        assertEquals(listOf("app.gamenative.gold"), entry.otherPackageIds)
        assertTrue("app.gamenative.gold" in VerifiedAppCatalog.emulatorPackageIds)

        fun parse(root: JSONObject) = parseCatalogRelease(root, source, ReleaseChannel.Stable, app, sdk = 36)
        val release = checkNotNull(parse(gameNativeRelease("gamenative-v1.4.1.apk")))
        assertEquals("4".repeat(64), release.digest)
        assertEquals(575_657_987, release.bytes)
        assertNotNull(parse(gameNativeRelease("gamenative-v0.8.0-hotfix.apk")))
        for (other in listOf("gamenative-v1.4.1-legacy-xr.apk", "gamenative-v1.1.0-xr.apk",
            "gamenative-v1.4.2-prerelease.apk", "gamenative-v1.0.0-prerelease-modern.apk")) {
            assertNull(other, parse(gameNativeRelease(other)))
        }
        assertNull(parse(gameNativeRelease("gamenative-v1.4.1.apk").put("prerelease", true)))
        // The GitHub digest is the checksum; without one it isn't offered.
        assertThrows(IllegalArgumentException::class.java) { parse(gameNativeRelease("gamenative-v1.4.1.apk", digest = null)) }
        assertThrows(IllegalArgumentException::class.java) {
            parse(gameNativeRelease("gamenative-v1.4.1.apk", size = 1024L * 1024 * 1024 + 1))
        }
        // Every other entry keeps the usual cap.
        val azahar = VerifiedApp(entries.getValue("azahar").updateSource(), emulator = entries.getValue("azahar"))
        assertEquals(MAX_VERIFIED_APP_APK_BYTES, azahar.maxApkBytes)
        assertFalse(azahar.largeDownload)
        assertTrue(VerifiedAppCatalog.installable.filter { it.largeDownload }.map { it.id } == listOf("gamenative"))
    }

    @Test fun aLargeDownloadNeedsRoomAndWaitsForAnUnmeteredNetworkToUpdateByItself() {
        assertEquals(2 * 575_657_987L + VERIFIED_APP_SPARE_BYTES, verifiedAppSpaceNeeded(575_657_987))
        assertNull(verifiedAppSpaceNeeded(0))
        assertTrue(mayAutoUpdateVerifiedApp(true, true, null))
        assertFalse(mayAutoUpdateVerifiedApp(true, true, null, largeDownloadOnMeteredNetwork = true))
        assertFalse(mayAutoUpdateVerifiedApp(true, true, 1L))
    }

    @Test fun theWiFiWaitIsReadFromTheNetworkOnEveryRefreshNotFromWhoAsked() {
        val ready = PluginCatalogStatus.Ready
        // On mobile data an installed large app's new release waits, on the scheduler's pass and on opening the page alike.
        assertTrue(largeReleaseWaitsForWifi(ready, installed = true, staged = false, metered = true))
        assertTrue(largeReleaseWaitsForWifi(PluginCatalogStatus.UpdateAvailable, installed = true, staged = false, metered = true))
        assertFalse(largeReleaseWaitsForWifi(ready, installed = true, staged = false, metered = false))
        assertFalse(largeReleaseWaitsForWifi(ready, installed = true, staged = true, metered = true))
        assertFalse(largeReleaseWaitsForWifi(ready, installed = false, staged = false, metered = true))
        for (status in listOf(PluginCatalogStatus.Current, PluginCatalogStatus.Checking, PluginCatalogStatus.Downloading)) {
            assertFalse(largeReleaseWaitsForWifi(status, installed = true, staged = false, metered = true))
        }
    }

    @Test fun aLargeReleaseThatIsTheInstalledBuildSettlesAsCurrentWithoutADownload() {
        val entry = entries.getValue("gamenative")
        val source = entry.updateSource()
        val app = VerifiedApp(source, emulator = entry)
        val latest = checkNotNull(parseCatalogRelease(gameNativeRelease("gamenative-v1.4.1.apk"), source,
            ReleaseChannel.Stable, app, sdk = 36))
        // GitHub says no version code, so on its own the row could only check, or download 549 MB to learn it.
        assertNull(latest.versionCode)
        assertEquals(PluginCatalogStatus.Ready, releaseStatus(latest, 28))
        val installedAt = Instant.parse("2026-11-29T21:32:17Z").toEpochMilli()
        fun asInstalled(release: PluginRelease = latest, name: String? = "1.4.1", at: Long = installedAt, signer: Boolean = true) =
            largeReleaseAsInstalled(release, 28, name, at, signer)

        val current = checkNotNull(asInstalled())
        assertEquals(28L, current.versionCode)
        assertEquals("1.4.1", current.name)
        assertEquals(PluginCatalogStatus.Current, releaseStatus(current, 28))
        // A newer release is a different tag, so it is still offered, and downloaded to read its version.
        val newer = latest.copy(tag = "v1.4.2", published = Instant.parse("2026-12-05T00:00:00Z"), assetUpdated = null)
        assertNull(asInstalled(newer))
        assertEquals(PluginCatalogStatus.Ready, releaseStatus(newer, 28))
        // A rebuild uploaded under the same tag after this install isn't assumed to be it.
        assertNull(asInstalled(latest.copy(assetUpdated = Instant.parse("2026-11-30T00:00:00Z"))))
        // Nor is a copy from another source, a copy with no name, or one whose name merely resembles the title.
        assertNull(asInstalled(signer = false))
        assertNull(asInstalled(name = null))
        assertNull(asInstalled(name = "GameNative 1.4.1"))
        // A release whose version is already known is left as it is.
        assertNull(asInstalled(latest.copy(versionCode = 29)))
        // The tag decides, not a display name the release may carry.
        assertNotNull(asInstalled(latest.copy(versionName = "GameNative Spring Update")))
    }

    @Test fun onlyAGitHubInstallEntryMayOptInToALargeDownloadWithinTheCap() {
        val json = checkNotNull(javaClass.getResource("/emulator-catalog.json")).readText()
        assertTrue(json.contains("\"maxApkMegabytes\": 1024"))
        for (bad in listOf(
            json.replace("\"maxApkMegabytes\": 1024", "\"maxApkMegabytes\": 1025"),
            json.replace("\"maxApkMegabytes\": 1024", "\"maxApkMegabytes\": 256"),
            json.replace("\"systems\": \"Dreamcast\",", "\"systems\": \"Dreamcast\", \"maxApkMegabytes\": 512,"),
            json.replace("\"source\": \"dolphin-update-json\",", "\"source\": \"dolphin-update-json\", \"maxApkMegabytes\": 512,"),
        )) {
            assertNotEquals(json, bad)
            assertThrows(IllegalArgumentException::class.java) { parseEmulatorCatalog(bad) }
        }
    }

    @Test fun mupenInstallsF_DroidsPinnedBuildFromF_DroidOnly() {
        val entry = entries.getValue("mupen64plus-ae")
        val app = VerifiedApp(entry.updateSource(), emulator = entry)
        assertEquals(VerifiedReleaseSource.FDroidPinned, app.releaseSource)
        assertEquals(setOf("f-droid.org"), app.releaseSource.downloadHosts)
        // F-Droid builds and signs it: the pin is F-Droid's key for this app, from its index.
        assertEquals(setOf("9bfb670556f10106701e9b627f1a174cd38461d19a99f46777537bc496199044"), app.source.signers)
        val release = entry.pinnedRelease()
        assertEquals("https://f-droid.org/repo/org.mupen64plusae.v3.alpha_246.apk", release.url)
        assertEquals("735117dc6590f8f6beb8ba153f194ee49cba3cb935bafbd9c49c661e7d6c14d5", release.digest)
        assertEquals(246L, release.versionCode)
        assertEquals("3.0.246 (beta)", release.name)
        assertEquals(19_120_004L, release.bytes)
        assertNull(release.checksumUrl)
        assertNull(verifiedReleaseHoldUntil(release, Instant.parse("2026-12-04T00:00:00Z").toEpochMilli()))
        assertThrows(IllegalStateException::class.java) { app.apiUrl() }

        val json = checkNotNull(javaClass.getResource("/emulator-catalog.json")).readText()
        for (bad in listOf(
            json.replace("735117dc6590f8f6beb8ba153f194ee49cba3cb935bafbd9c49c661e7d6c14d5", "abcd"),
            json.replace("\"source\": \"fdroid-pinned\",", "\"source\": \"github-release\", \"repository\": \"a/b\","),
            json.replace("\"assetGlob\": \"org.mupen64plusae.v3.alpha_*.apk\"", "\"assetGlob\": \"other_*.apk\""),
            json.replace("\"bytes\": 19120004", "\"bytes\": 0"),
        )) {
            assertNotEquals(json, bad)
            assertThrows(Exception::class.java) { parseEmulatorCatalog(bad) }
        }
    }

    @Test fun linkedEntriesSayHowTheyCanBeHadAndNeverSendAPlayLessDeviceToTheStore() {
        val playOnly = entries.values.filter { it.availability == "play-only" }.map { it.id }.toSet()
        assertEquals(setOf("redream", "ppsspp-gold", "m64plus-fz", "yaba-sanshiro-2", "my-boy", "pizza-boy"), playOnly)
        for (id in playOnly) {
            val entry = entries.getValue(id)
            assertTrue(id, entry.linkOutUrl!!.startsWith("https://play.google.com/store/apps/details?id="))
            entry.siteUrl?.let { assertFalse(id, it.contains("play.google.com")) }
        }
        // No Play link is left without a reason, so no row shows a bare store dead end.
        assertTrue(entries.values.filter { it.linkOutUrl?.contains("play.google.com") == true }.all { it.availability == "play-only" })
        assertEquals(setOf("ppsspp-gold", "my-boy"), entries.values.filter { it.paid }.map { it.id }.toSet())
        // Its developer also posts nightly builds on GitHub, so it isn't Play-only: its link is the project.
        assertNull(entries.getValue("explus").availability)
        assertEquals("https://github.com/Rakashazi/emu-ex-plus-alpha", entries.getValue("explus").linkOutUrl)
        assertEquals("ppsspp", entries.getValue("ppsspp-gold").alternativeId)
        assertEquals("mupen64plus-ae", entries.getValue("m64plus-fz").alternativeId)
        val duck = entries.getValue("duckstation")
        assertEquals("developer-page", duck.availability)
        assertEquals("https://downloads.duckstation.org/android-testing/", duck.linkOutUrl)

        val json = checkNotNull(javaClass.getResource("/emulator-catalog.json")).readText()
        for (bad in listOf(
            json.replace("\"alternativeId\": \"ppsspp\"", "\"alternativeId\": \"redream\""),
            json.replace("\"alternativeId\": \"ppsspp\"", "\"alternativeId\": \"missing\""),
            json.replace("\"availability\": \"developer-page\"", "\"availability\": \"play-only\""),
            json.replace("\"availability\": \"developer-page\"", "\"availability\": \"somewhere\""),
            json.replace("\"siteUrl\": \"https://redream.io/\"", "\"siteUrl\": \"http://redream.io/\""),
            json.replace("\"siteUrl\": \"https://redream.io/\"", "\"siteUrl\": \"https://redream.io/redream.apk\""),
            json.replace("\"siteUrl\": \"https://redream.io/\"",
                "\"siteUrl\": \"https://play.google.com/store/apps/details?id=io.recompiled.redream\""),
        )) {
            assertNotEquals(json, bad)
            assertThrows(IllegalArgumentException::class.java) { parseEmulatorCatalog(bad) }
        }
    }

    @Test fun noPinIsADebugOrTestKey() {
        val known = setOf(
            // AOSP's public platform test key.
            "c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8",
            // The debug key GameNative's APK rotates from for Android 12 and older.
            "3f746fa67737b2dc30cbc99c6ab67560e28bd17d21265e820610d61edf4671c6",
        )
        // The yuzu-family debug key (CN=Android Debug), whose keystore and password are public in Hokkaido's
        // repository. Hokkaido signs every release with it, so its pin only keeps updates in one line of builds;
        // the checksum and the two-day hold are what protect it. No other entry may pin it.
        val publicButPinned = mapOf("9d09b2001be0dde93ea0444c536b72270fab3eb1a2fccfd56e1a3c46cc0d7af1" to "hokkaido")
        val pins = entries.values.mapNotNull { entry -> entry.signerSha256?.let { it to entry.id } }
        assertEquals(18, pins.size)
        assertTrue(pins.none { (pin, _) -> pin in known })
        assertEquals(publicButPinned.toList(), pins.filter { (pin, _) -> pin in publicButPinned })
        // ...and says so: its copy is never shown as Verified.
        assertEquals(publicButPinned.values.toSet(), entries.values.filter { it.publicSigner }.map { it.id }.toSet())
    }
}
