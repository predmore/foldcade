// SPDX-License-Identifier: MIT

package app.foldcade.localfolder

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every platform a folder can sort a game into has its own drawing in Afterglow, so its folder, tiles, and
 * hero never fall back to the plain controller (docs/iconography.md).
 */
class PlatformIconTest {
    /** The slots Afterglow's manifest names, read as its quoted keys. */
    private val slots: Set<String> by lazy {
        val manifest = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "themes/afterglow/theme.json") }.first { it.isFile }
        Regex("\"((?:mark|symbol)\\.[a-z0-9-]+)\"\\s*:").findAll(manifest.readText()).map { it.groupValues[1] }.toSet()
    }

    @Test fun everyFolderPlatformHasAMarkAndASymbol() {
        val missing = PlatformCatalog.specs.map { it.platform.id }
            .flatMap { id -> listOf("mark.$id", "symbol.$id") }
            .filterNot(slots::contains)
        assertTrue("Draw these in tools/art/marks.py: $missing", missing.isEmpty())
    }
}
