// SPDX-License-Identifier: MIT

package app.foldcade

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every emulator in the catalog wears Afterglow's object on its tile, hero, and notices, like its neighbours,
 * rather than falling back to its own launcher icon (docs/iconography.md, Apps).
 */
class EmulatorIconTest {
    @Test fun everyCatalogEmulatorPackageHasAnAppObject() {
        val manifest = listOf(File("../themes/afterglow/theme.json"), File("themes/afterglow/theme.json")).first { it.isFile }
        val icons = JSONObject(manifest.readText()).getJSONObject("icons")
        val missing = VerifiedAppCatalog.emulators
            .flatMap { listOf(it.packageId) + it.otherPackageIds }
            .filterNot { icons.has("app.$it") }
        assertTrue("Draw these in tools/art/apps_emulators.py: $missing", missing.isEmpty())
    }
}
