// SPDX-License-Identifier: MIT

package app.foldcade.plugins.recomp

import java.time.LocalDate
import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecompCatalogTest {
    @Test
    fun unleashedRecompIsTheOnlyOwnAppWithSaveSync() {
        val supported = ownRecompApps.map { it.catalogEntry() }.filter { it.saves?.rating == "SYNC" }
        assertEquals(listOf(UnleashedRecompPlayer.PACKAGE), supported.map { it.android.packageId })
        assertEquals(listOf("dev.nxnative.android.peanuts", UnleashedRecompPlayer.PACKAGE), RecompEntry().players
            .filterIsInstance<app.foldcade.api.plugin.SaveFolderHolder>()
            .map { (it as RecompPlayer).entry.packageId })
    }

    @Test
    fun shippedCatalogConformsToSchema() {
        val source = checkNotNull(javaClass.getResourceAsStream("/recomp-catalog.json"))
            .bufferedReader().use { it.readText() }
        val catalog = JSONObject(source)
        assertEquals(3, catalog.getInt("schemaVersion"))
        LocalDate.parse(catalog.getString("verifiedOn"))
        assertTrue(catalog.getString("pickerLocation").contains("{location}"))
        val entries = catalog.getJSONArray("entries")
        assertEquals(28, entries.length())

        val ids = mutableSetOf<String>()
        val packages = mutableSetOf<String>()
        for (index in 0 until entries.length()) {
            val entry = entries.getJSONObject(index)
            val id = entry.getString("id")
            assertTrue(id, id.matches(Regex("[a-z0-9]+(?:-[a-z0-9]+)*")) && ids.add(id))
            val legacy = !entry.has("match")
            entry.requireText("title", "platform", "repository")
            if (legacy) entry.requireText("launchNotes", "upstreamAsk", "maintainerActivity")
            else entry.requireText("system", "tier", "kind")
            assertTrue(id, entry.getString("repository").matches(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")))
            entry.requireText("confidence")
            assertTrue(entry.get("thorTested") is Boolean)
            // Recompiled code may ship; original game assets or verbatim original code keep a port out.
            assertTrue(id, entry.get("shipsRecompiledCode") is Boolean)
            assertEquals(id, false, entry.get("shipsOriginalAssetsOrCode"))
            assertFalse(id, entry.has("shipsGameCodeOrAssets"))

            val release = entry.getJSONObject("release")
            val previous = release.getJSONObject("previous")
            for (artifact in listOf(release, previous)) {
                artifact.requireText("tag", "asset")
                assertTrue(id, artifact.getString("asset").matches(Regex("[^/]+\\.apk")))
                artifact.requireDigest("sha256", 64)
                artifact.requireDigest("signerSha256", 64)
            }
            assertFalse(release.getString("tag") == previous.getString("tag"))
            val assetGlob = release.getString("assetGlob")
            val assetPattern = assetGlob.split('*').joinToString(".*", transform = Regex::escape)
            assertTrue(id, release.getString("asset").matches(Regex(assetPattern)))
            assertTrue(release.get("publisherChecksum") is Boolean || release.get("publisherChecksum") in
                setOf("<asset>.sha256", "sha256sums.txt", "SHA256SUMS.txt"))
            assertTrue(release.get("sameSignerAsPrevious") is Boolean)
            assertEquals(
                release.getString("signerSha256") == previous.getString("signerSha256"),
                release.getBoolean("sameSignerAsPrevious"),
            )

            val android = entry.getJSONObject("android")
            android.requireText("packageId", "mainActivity", "versionName")
            if (legacy) android.requireText("orientation")
            val packageId = android.getString("packageId")
            assertTrue(id, packageId.matches(Regex("[a-zA-Z][a-zA-Z0-9_]*(?:\\.[a-zA-Z][a-zA-Z0-9_]*)+")))
            assertTrue(id, packages.add(packageId))
            val activityClass = android.getString("mainActivity").substringAfter('/', "")
            assertTrue(id, android.getString("mainActivity") == "$packageId/$activityClass")
            assertTrue(id, activityClass.matches(Regex("[a-zA-Z0-9_]+(?:\\.[a-zA-Z0-9_]+)+")))
            assertTrue(id, android.getInt("versionCode") > 0)
            val minSdk = android.getInt("minSdk")
            assertTrue(id, minSdk in 1..android.getInt("targetSdk"))
            if (legacy) assertTrue(android.get("romIntent") is Boolean)
            if (android.has("usesSecondaryDisplay")) {
                assertTrue(android.get("usesSecondaryDisplay") is Boolean)
            }
            if (android.has("launch")) {
                val launch = android.getJSONObject("launch")
                assertTrue(id, launch.getString("handoff") in setOf("FILE_URI", "GAME_URI", "FILE_PATH"))
                if (launch.has("activity")) assertTrue(id, launch.getString("activity").matches(Regex("[a-zA-Z0-9_]+(?:\\.[a-zA-Z0-9_]+)+")))
                if (launch.has("games")) {
                    // A game link is only chosen for a ROM the port claims.
                    val claimed = entry.getJSONObject("rom").getJSONObject("hashes").let { hashes ->
                        hashes.keys().asSequence().flatMap { key -> hashes.getJSONArray(key).let { list -> (0 until list.length()).map(list::getString) } }.toSet()
                    }
                    val games = launch.getJSONObject("games")
                    for (game in games.keys()) {
                        val digests = games.getJSONArray(game)
                        for (i in 0 until digests.length()) assertTrue("$id $game", digests.getString(i) in claimed)
                    }
                }
            }

            val rom = entry.getJSONObject("rom")
            rom.requireText("details")
            val romRating = rom.getString("rating")
            assertTrue(id, romRating in setOf("AUTO", "FOLDER", "PICKER"))
            val hashes = rom.getJSONObject("hashes")
            for (algorithm in hashes.keys()) {
                val length = when (algorithm) {
                    "sha1", "gb", "gbc", "gba", "nds" -> 40
                    "md5", "xxh3_128" -> 32
                    "crc32" -> 8
                    "titleId" -> 16
                    "gameId" -> 6
                    else -> error("$id has unknown hash algorithm $algorithm")
                }
                val bucket = hashes.get(algorithm)
                val arrays = if (bucket is JSONObject) bucket.keys().asSequence().map(bucket::getJSONArray).toList()
                    else listOf(bucket as JSONArray)
                val seen = mutableSetOf<String>()
                for (values in arrays) {
                    assertTrue(values.length() > 0)
                    for (hashIndex in 0 until values.length()) {
                        val value = values.getString(hashIndex)
                        val chars = if (algorithm == "gameId") "[a-z0-9]" else "[a-f0-9]"
                        assertTrue(id, value.lowercase().matches(Regex("$chars{$length}")) && seen.add(value))
                    }
                }
            }

            val saves = entry.getJSONObject("saves")
            saves.requireText("details")
            val saveRating = saves.getString("rating")
            assertTrue(id, saveRating in setOf("SYNC", "BACKUP-ONLY", "UNREACHABLE"))
            val guidance = entry.getJSONObject("guidance")
            guidance.requireText("rom", "saves")
            if (romRating == "PICKER") {
                assertFalse(id, rom.has("placementFolder"))
            } else if (legacy) {
                assertTrue(id, rom.getString("placementFolder").matches(Regex("[a-zA-Z0-9_.]+(?:/[a-zA-Z0-9_.]+)*")))
                guidance.requireText("romPlaced", "folderAccess", "placementFailure")
                assertTrue(id, guidance.getString("romPlaced").contains("{location}"))
            }
            if (legacy && saveRating == "SYNC") {
                assertEquals(JSONObject.NULL, guidance.get("saveWarning"))
            } else if (saveRating != "SYNC") {
                guidance.requireText("saveWarning")
            }
            if (!release.getBoolean("sameSignerAsPrevious")) {
                guidance.requireText("signerWarning")
            }
        }
    }

    private fun JSONObject.requireText(vararg fields: String) {
        for (field in fields) {
            assertTrue(field, getString(field).isNotBlank())
        }
    }

    private fun JSONObject.requireDigest(field: String, length: Int) {
        assertTrue(field, getString(field).matches(Regex("[a-f0-9]{$length}")))
    }
}
