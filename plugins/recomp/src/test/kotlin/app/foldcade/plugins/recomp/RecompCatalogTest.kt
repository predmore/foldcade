// SPDX-License-Identifier: MIT

package app.foldcade.plugins.recomp

import java.time.LocalDate
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecompCatalogTest {
    @Test
    fun shippedCatalogConformsToSchema() {
        val source = checkNotNull(javaClass.getResourceAsStream("/recomp-catalog.json"))
            .bufferedReader().use { it.readText() }
        val catalog = JSONObject(source)
        assertEquals(1, catalog.getInt("schemaVersion"))
        LocalDate.parse(catalog.getString("verifiedOn"))
        assertTrue(catalog.getString("pickerLocation").contains("{location}"))
        val entries = catalog.getJSONArray("entries")
        assertTrue(entries.length() >= 8)

        val ids = mutableSetOf<String>()
        val packages = mutableSetOf<String>()
        for (index in 0 until entries.length()) {
            val entry = entries.getJSONObject(index)
            val id = entry.getString("id")
            assertTrue(id, id.matches(Regex("[a-z0-9]+(?:-[a-z0-9]+)*")) && ids.add(id))
            entry.requireText("title", "platform", "repository", "launchNotes", "upstreamAsk", "maintainerActivity")
            assertTrue(id, entry.getString("repository").matches(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")))
            assertTrue(id, entry.getString("confidence") in setOf("high", "medium", "low"))
            assertTrue(entry.get("thorTested") is Boolean)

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
            assertTrue(release.get("publisherChecksum") is Boolean)
            assertTrue(release.get("sameSignerAsPrevious") is Boolean)
            assertEquals(
                release.getString("signerSha256") == previous.getString("signerSha256"),
                release.getBoolean("sameSignerAsPrevious"),
            )

            val android = entry.getJSONObject("android")
            android.requireText("packageId", "mainActivity", "orientation", "versionName")
            val packageId = android.getString("packageId")
            assertTrue(id, packageId.matches(Regex("[a-zA-Z][a-zA-Z0-9_]*(?:\\.[a-zA-Z][a-zA-Z0-9_]*)+")))
            assertTrue(id, packages.add(packageId))
            val activityClass = android.getString("mainActivity").substringAfter('/', "")
            assertTrue(id, android.getString("mainActivity") == "$packageId/$activityClass")
            assertTrue(id, activityClass.matches(Regex("[a-zA-Z0-9_]+(?:\\.[a-zA-Z0-9_]+)+")))
            assertTrue(id, android.getInt("versionCode") > 0)
            val minSdk = android.getInt("minSdk")
            assertTrue(id, minSdk in 1..android.getInt("targetSdk"))
            assertTrue(android.get("romIntent") is Boolean)
            if (android.has("usesSecondaryDisplay")) {
                assertTrue(android.get("usesSecondaryDisplay") is Boolean)
            }

            val rom = entry.getJSONObject("rom")
            rom.requireText("details")
            val romRating = rom.getString("rating")
            assertTrue(id, romRating in setOf("AUTO", "FOLDER", "PICKER"))
            val hashes = rom.getJSONObject("hashes")
            for (algorithm in hashes.keys()) {
                val length = when (algorithm) {
                    "sha1" -> 40
                    "md5" -> 32
                    else -> error("$id has unknown hash algorithm $algorithm")
                }
                val values = hashes.getJSONArray(algorithm)
                assertTrue(values.length() > 0)
                val seen = mutableSetOf<String>()
                for (hashIndex in 0 until values.length()) {
                    val value = values.getString(hashIndex)
                    assertTrue(id, value.matches(Regex("[a-f0-9]{$length}")) && seen.add(value))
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
            } else {
                assertTrue(id, rom.getString("placementFolder").matches(Regex("[a-zA-Z0-9_.]+(?:/[a-zA-Z0-9_.]+)*")))
                guidance.requireText("romPlaced", "folderAccess", "placementFailure")
                assertTrue(id, guidance.getString("romPlaced").contains("{location}"))
            }
            if (saveRating == "SYNC") {
                assertEquals(JSONObject.NULL, guidance.get("saveWarning"))
            } else {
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
