package app.foldcade.localfolder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Nintendo Switch 2 is its own platform. Its games share the Switch's containers, so the folder
 * decides: the same .nsp is a Switch game in a Switch folder and loose, and a Switch 2 game only
 * in a Switch 2 folder. Synthetic, empty files only.
 */
class Switch2FolderScanTest {
    private class Doc(val name: String, val children: List<Doc>? = null)

    private fun dir(name: String, vararg children: Doc) = Doc(name, children.toList())
    private fun file(name: String) = Doc(name)

    private fun scan(root: Doc): FolderScan {
        val byUri = HashMap<String, Doc>()
        fun entry(doc: Doc, uri: String): FolderEntry {
            byUri[uri] = doc
            return FolderEntry(uri, doc.name, if (doc.children != null) DOCUMENT_DIRECTORY_MIME else "application/octet-stream")
        }
        return scanFolderTree(entry(root, "content://t/document/root")) { parent ->
            byUri.getValue(parent.documentUri).children.orEmpty().map { child -> entry(child, "${parent.documentUri}%2F${child.name}") }
        }
    }

    @Test
    fun switch2FoldersAreTheirOwnPlatform() {
        for (name in listOf("switch2", "Switch 2", "SWITCH2", "Nintendo Switch 2", "nsw2", "Switch 2 ROMs", "switch-2", "Switch_2")) {
            assertEquals(name, NINTENDO_SWITCH_2_PLATFORM_ID, platformFromFolderName(name)?.id)
        }
        // The Switch's own folders stay the Switch's: "switch" never swallows "switch 2", nor the other way.
        for (name in listOf("switch", "Switch", "Nintendo Switch", "nsw", "Switch ROMs")) {
            assertEquals(name, "nintendo-switch", platformFromFolderName(name)?.id)
        }
        assertNull(platformFromFolderName("Switch 3"))
        assertNull(platformFromFolderName("Switch 22"))
        assertEquals("Nintendo Switch 2", PlatformCatalog.byId.getValue(NINTENDO_SWITCH_2_PLATFORM_ID).platform.name)
    }

    @Test
    fun theFolderDecidesWhichSwitchAGameIsFor() {
        val switch2 = platformFromFolderName("switch2")
        val switch = platformFromFolderName("switch")
        assertEquals(NINTENDO_SWITCH_2_PLATFORM_ID, resolvePlatform("nsp", switch2)?.id)
        assertEquals(NINTENDO_SWITCH_2_PLATFORM_ID, resolvePlatform("XCI", switch2)?.id)
        assertEquals(NINTENDO_SWITCH_2_PLATFORM_ID, resolvePlatform("nsz", switch2)?.id)
        assertEquals(NINTENDO_SWITCH_2_PLATFORM_ID, resolvePlatform("xcz", switch2)?.id)
        // Outside a Switch 2 folder the containers are the Switch's.
        assertEquals("nintendo-switch", resolvePlatform("nsp", switch)?.id)
        assertEquals("nintendo-switch", resolvePlatform("xci", null)?.id)
        assertEquals("nintendo-switch", platformFromExtension("nsp")?.id)
        // Compressed packages need the Switch 2 folder; the Switch's list doesn't take them.
        assertNull(resolvePlatform("nsz", null))
        assertNull(resolvePlatform("nsz", switch))
        // Hokkaido opens neither archives nor loose parts as a game.
        for (ext in listOf("zip", "7z", "nca", "nso", "nro", "bin", "txt")) assertNull(ext, resolvePlatform(ext, switch2))
        // The platform claims no extension of its own: no loose file is ever read as Switch 2.
        assertEquals(emptySet<String>(), PlatformCatalog.byId.getValue(NINTENDO_SWITCH_2_PLATFORM_ID).extensions)
    }

    @Test
    fun aLibraryWithBothSwitchFoldersListsEachUnderItsOwn() {
        val root = dir("ROMs",
            dir("switch", file("Foldcade Test Switch.nsp"), file("Foldcade Test Switch Card.xci")),
            dir("switch2",
                file("Foldcade Test Switch 2.nsp"),
                file("Foldcade Test Switch 2 Card.xci"),
                file("Foldcade Test Packed.nsz"),
                file("TEST-not-a-game.zip"),
                file("TEST-part.nca"),
                dir("Foldcade Test Nested", file("Foldcade Test Nested.xci")),
            ),
            file("Foldcade Test Loose.nsp"),
        )
        val games = scan(root).games.associate { it.fileName to it.platformId }
        assertEquals(mapOf(
            "Foldcade Test Switch.nsp" to "nintendo-switch",
            "Foldcade Test Switch Card.xci" to "nintendo-switch",
            "Foldcade Test Switch 2.nsp" to NINTENDO_SWITCH_2_PLATFORM_ID,
            "Foldcade Test Switch 2 Card.xci" to NINTENDO_SWITCH_2_PLATFORM_ID,
            "Foldcade Test Packed.nsz" to NINTENDO_SWITCH_2_PLATFORM_ID,
            "Foldcade Test Nested.xci" to NINTENDO_SWITCH_2_PLATFORM_ID,
            "Foldcade Test Loose.nsp" to "nintendo-switch",
        ), games)
    }
}
