package app.foldcade.localfolder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    private fun scan(root: Doc, listed: MutableList<String> = mutableListOf()): FolderScan {
        val byUri = HashMap<String, Doc>()
        fun entry(doc: Doc, uri: String): FolderEntry {
            byUri[uri] = doc
            return FolderEntry(uri, doc.name, if (doc.children != null) DOCUMENT_DIRECTORY_MIME else "application/octet-stream")
        }
        return scanFolderTree(entry(root, "content://t/document/root")) { parent ->
            listed += parent.documentUri
            byUri.getValue(parent.documentUri).children.orEmpty().map { child -> entry(child, "${parent.documentUri}%2F${child.name}") }
        }
    }

    private fun uri(vararg path: String) = "content://t/document/root" + path.joinToString("") { "%2F$it" }

    /** A game dumped as folders, with ROM-shaped files inside that are never games of their own. */
    private fun dump(name: String, exefs: String = "exefs", withRomfs: Boolean = true, start: String = "main.npdm", main: String = "main") = dir(name,
        dir("base",
            dir(exefs, file(start), file(main), file("sdk")),
            *listOfNotNull(if (withRomfs) dir("romfs", file("Inner.nsp"), file("Inner.gba"), dir("Data", file("x.bin"))) else null).toTypedArray(),
        ),
        dir("updates", dir("1.0.1", dir("exefs", file("main.npdm")), dir("romfs", file("Patch.xci")))),
    )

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
        // Compressed packages need a system folder.
        assertNull(resolvePlatform("nsz", null))
        assertEquals("nintendo-switch", resolvePlatform("nsz", switch)?.id)
        assertEquals("nintendo-switch", resolvePlatform("xcz", switch)?.id)
        assertEquals("nintendo-switch", resolvePlatform("nutshell", null)?.id)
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

    @Test
    fun aNupNeedsASwitchGenerationAndFrontendEntriesWorkInTheirOwnFolder() {
        assertEquals(NINTENDO_SWITCH_2_PLATFORM_ID, resolvePlatform("nup", platformFromFolderName("switch2"))?.id)
        assertEquals("nintendo-switch", resolvePlatform("nup", platformFromFolderName("switch"))?.id)
        assertNull(resolvePlatform("nup", null))
        val games = scan(dir("ROMs",
            dir("switch2", file("Foldcade Test Update.nup")),
            dir("switch", file("Foldcade Test Switch.nup")),
            file("Foldcade Test Loose.nup"),
            dir("Frontend", file("Example [0100000000010000].nutshell")),
        )).games
        assertEquals(mapOf(
            "Foldcade Test Update.nup" to NINTENDO_SWITCH_2_PLATFORM_ID,
            "Foldcade Test Switch.nup" to "nintendo-switch",
            "Example [0100000000010000].nutshell" to "nintendo-switch",
        ), games.associate { it.fileName to it.platformId })
    }

    @Test
    fun aDumpFolderIsOneGameStartedFromItsMainNpdm() {
        val listed = mutableListOf<String>()
        val scan = scan(dir("ROMs", dir("Switch 2",
            dump("Foldcade Test Dump (USA)"),
            dir("More", dump("Foldcade Test Nested Dump", exefs = "ExeFS")),
            file("Foldcade Test Card.xci"),
        )), listed)
        assertEquals(mapOf(
            "Foldcade Test Dump" to "Foldcade Test Dump (USA)/base/exefs/main.npdm",
            "Foldcade Test Nested Dump" to "More/Foldcade Test Nested Dump/base/ExeFS/main.npdm",
            "Foldcade Test Card" to "Foldcade Test Card.xci",
        ), scan.games.associate { it.title to it.relativePath })
        assertTrue(scan.games.all { it.platformId == NINTENDO_SWITCH_2_PLATFORM_ID })
        val game = scan.games.single { it.title == "Foldcade Test Dump" }
        assertEquals(uri("Switch 2", "Foldcade Test Dump (USA)", "base", "exefs", "main.npdm"), game.documentUri)
        assertEquals("main.npdm", game.fileName)
        assertEquals("Switch 2", game.folderName)
        assertEquals(uri("Switch 2"), game.systemUri)
        // Only base and exefs are opened to find it; its romfs and updates never are.
        val inside = listed.filter { it.startsWith(uri("Switch 2", "Foldcade Test Dump (USA)")) }
        assertEquals(listOf(uri("Switch 2", "Foldcade Test Dump (USA)", "base"), uri("Switch 2", "Foldcade Test Dump (USA)", "base", "exefs")),
            inside.filter { it != uri("Switch 2", "Foldcade Test Dump (USA)") })
        // A folder game's start file only starts it: Storage measures and removes none of it, and its name is no one game's.
        assertEquals(emptyList<String>(), scan.knownFiles[game.documentUri])
        assertFalse(game.documentUri in scan.removalFiles)
        assertTrue(isSwitch2DumpStart(NINTENDO_SWITCH_2_PLATFORM_ID, "Main.NPDM"))
        assertFalse(isSwitch2DumpStart("nintendo-switch", "main.npdm"))
    }

    @Test
    fun aFolderMissingPartOfADumpIsWalkedAsUsual() {
        val games = scan(dir("ROMs", dir("switch2",
            dump("Foldcade Test No Romfs", withRomfs = false),
            dump("Foldcade Test No Npdm", start = "main.bin"),
            // Hokkaido boots exefs/main, so a folder without it is no game, whatever else it has.
            dump("Foldcade Test No Main", main = "subsdk0"),
        ))).games
        // Each is walked, so whatever is in it lists as it would anywhere in a Switch 2 folder.
        assertEquals(listOf(
            "Foldcade Test No Main/base/romfs/Inner.gba" to "game-boy-advance",
            "Foldcade Test No Main/base/romfs/Inner.nsp" to NINTENDO_SWITCH_2_PLATFORM_ID,
            "Foldcade Test No Main/updates/1.0.1/romfs/Patch.xci" to NINTENDO_SWITCH_2_PLATFORM_ID,
            "Foldcade Test No Npdm/base/romfs/Inner.gba" to "game-boy-advance",
            "Foldcade Test No Npdm/base/romfs/Inner.nsp" to NINTENDO_SWITCH_2_PLATFORM_ID,
            "Foldcade Test No Npdm/updates/1.0.1/romfs/Patch.xci" to NINTENDO_SWITCH_2_PLATFORM_ID,
            "Foldcade Test No Romfs/updates/1.0.1/romfs/Patch.xci" to NINTENDO_SWITCH_2_PLATFORM_ID,
        ), games.map { it.relativePath to it.platformId }.sortedBy { it.first })
    }

    /**
     * One rule wherever a dump sits: its base and updates are never walked, so nothing in them is a game, and it is
     * one Switch 2 game only below a Switch 2 folder, never as that folder or the scan root itself.
     */
    @Test
    fun aDumpIsOneGameOnlyBelowASwitch2FolderAndNothingInItIsEverAnother() {
        fun with(dump: Doc, vararg more: Doc) = Doc(dump.name, dump.children!! + more.toList())
        val cases = listOf(
            // The scan root is switch2, a dump extracted straight into it, beside other games.
            "root is switch2" to (with(dump("switch2"), file("Foldcade Test Card.xci"), dump("Foldcade Test Dump")) to
                listOf("Foldcade Test Card.xci" to "Foldcade Test Card", "Foldcade Test Dump/base/exefs/main.npdm" to "Foldcade Test Dump")),
            // The scan root is the game folder itself: no Switch 2 folder says what it is, so it's no game, and nothing in it is.
            "root is the game folder" to (with(dump("Foldcade Test Dump"), file("Foldcade Test.gba")) to
                listOf("Foldcade Test.gba" to "Foldcade Test")),
            // A game folder whose name is another platform's stays a Switch 2 game below switch2.
            "switch2/DS" to (dir("ROMs", dir("switch2", dump("DS"), dump("Switch"), dump("nds"))) to
                listOf("switch2/DS/base/exefs/main.npdm" to "DS", "switch2/Switch/base/exefs/main.npdm" to "Switch",
                    "switch2/nds/base/exefs/main.npdm" to "nds")),
            "switch2/<game>" to (dir("ROMs", dir("switch2", dump("Foldcade Test Dump"))) to
                listOf("switch2/Foldcade Test Dump/base/exefs/main.npdm" to "Foldcade Test Dump")),
            // A switch2 folder holding a dump straight in it, below the scan root.
            "ROMs/switch2 holds base" to (dir("ROMs", with(dump("switch2"), file("Foldcade Test Other.nup"))) to
                listOf("switch2/Foldcade Test Other.nup" to "Foldcade Test Other")),
        )
        for ((name, case) in cases) {
            val (root, expected) = case
            val games = scan(root).games
            // Each game's place below the scan root, read from its document URI.
            val listed = games.map { it.documentUri.removePrefix(uri()).removePrefix("%2F").replace("%2F", "/") to it.title }
                .sortedBy { it.first }
            assertEquals(name, expected.sortedBy { it.first }, listed)
            assertTrue(name, listed.none { "romfs" in it.first || "updates" in it.first })
        }
    }

    @Test
    fun gamesBesideADumpsOwnFoldersAreStillListed() {
        val dump = dump("Foldcade Test Dump")
        val withSiblings = Doc(dump.name, dump.children!! + listOf(file("Foldcade Test Beside.nsp"),
            dir("Foldcade Test Inner", file("Foldcade Test Inner.xci"))))
        val games = scan(dir("ROMs", dir("switch2", withSiblings))).games
        assertEquals(mapOf(
            "Foldcade Test Dump/base/exefs/main.npdm" to "Foldcade Test Dump",
            "Foldcade Test Dump/Foldcade Test Beside.nsp" to "Foldcade Test Beside",
            "Foldcade Test Dump/Foldcade Test Inner/Foldcade Test Inner.xci" to "Foldcade Test Inner",
        ), games.associate { it.relativePath to it.title })
    }

    @Test
    fun aDumpOutsideASwitch2FolderIsNoGameAndNothingInItIsOne() {
        val games = scan(dir("ROMs",
            dump("Foldcade Test Loose Dump"),
            dir("switch", dump("Foldcade Test Switch Dump")),
            dir("gba", dump("Foldcade Test GBA Dump")),
            file("Foldcade Test.gba"),
        )).games
        assertEquals(listOf("Foldcade Test.gba"), games.map { it.fileName })
    }
}
