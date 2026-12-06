package app.foldcade.localfolder

import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Synthetic layouts only. Title ids use the made-up prefix 4643 ("FC"). */
class Xbox360FolderScanTest {
    private class Doc(val name: String, val children: List<Doc>? = null, val bytes: ByteArray = ByteArray(0))

    private fun dir(name: String, vararg children: Doc) = Doc(name, children.toList())
    private fun file(name: String, bytes: ByteArray = ByteArray(16)) = Doc(name, bytes = bytes)

    private fun stfs(display: String = "", magic: String = "LIVE"): ByteArray {
        val bytes = ByteArray(0xB000)
        magic.toByteArray(Charsets.US_ASCII).copyInto(bytes)
        ByteBuffer.wrap(bytes, 0x344, 4).putInt(0x7000)
        ByteBuffer.wrap(bytes, 0x360, 4).putInt(0x46430003)
        display.toByteArray(Charsets.UTF_16BE).copyInto(bytes, 0x411)
        return bytes
    }

    /** Lists documents as the folder adapter does, reading a header only where it would. */
    private fun scan(root: Doc, listed: MutableList<String> = mutableListOf(), read: MutableList<String> = mutableListOf()): FolderScan {
        val byUri = HashMap<String, Pair<Doc, String>>()
        fun entry(doc: Doc, uri: String, parent: String): FolderEntry {
            byUri[uri] = doc to uri
            val header = if (doc.children == null && isXbox360PackageCandidate(doc.name, parent)) {
                read += uri
                Xbox360PackageHeader(doc.bytes.copyOf(minOf(doc.bytes.size, XBOX_360_PACKAGE_HEADER_BYTES)))
            } else null
            return FolderEntry(uri, doc.name, if (doc.children != null) DOCUMENT_DIRECTORY_MIME else "application/octet-stream",
                xbox360PackageHeader = header)
        }
        return scanFolderTree(entry(root, "content://t/document/root", "")) { parent ->
            listed += parent.documentUri
            val doc = byUri.getValue(parent.documentUri).first
            doc.children.orEmpty().map { child -> entry(child, "${parent.documentUri}%2F${child.name}", doc.name) }
        }
    }

    private fun uri(vararg path: String) = "content://t/document/root" + path.joinToString("") { "%2F$it" }

    private val godFile = "0123456789ABCDEF0123456789ABCDEF01234567"

    @Test
    fun theParentsFixtureLayoutListsTheFourGames() {
        val root = dir("ROMs", dir("Xbox 360",
            dir("Foldcade Test Extracted", file("default.xex"), dir("media", file("other.xex"))),
            file("Foldcade Test Disc.iso"),
            dir("Foldcade Test GOD", dir("46430003", dir("00007000",
                file(godFile, stfs("Foldcade Test GOD")),
                dir("$godFile.data", file("Data0000", ByteArray(4096))),
            ))),
            file("Foldcade Test Archive.zar"),
            dir("46430004", dir("00007000", file("TEST-no-magic", ByteArray(4096)))),
            file("TEST-loose-module.xex"),
            file("Packed.zip"),
        ))
        val listed = mutableListOf<String>()
        val read = mutableListOf<String>()
        val scan = scan(root, listed, read)
        val games = scan.games.associate { it.title to it.relativePath }
        assertEquals(mapOf(
            "Foldcade Test Archive" to "Foldcade Test Archive.zar",
            "Foldcade Test Disc" to "Foldcade Test Disc.iso",
            "Foldcade Test Extracted" to "Foldcade Test Extracted/default.xex",
            "Foldcade Test GOD" to "Foldcade Test GOD/46430003/00007000/$godFile",
        ), games)
        assertTrue(scan.games.all { it.platformId == "xbox360" })
        // Neither the extracted game's folder nor a package's data is walked.
        assertFalse(listed.any { it.endsWith("media") || it.endsWith(".data") })
        // Only the two extensionless files in a content type folder were read.
        assertEquals(listOf(uri("Xbox 360", "Foldcade Test GOD", "46430003", "00007000", godFile),
            uri("Xbox 360", "46430004", "00007000", "TEST-no-magic")).sorted(), read.sorted())
        val extracted = scan.games.single { it.title == "Foldcade Test Extracted" }
        assertEquals(uri("Xbox 360", "Foldcade Test Extracted", "default.xex"), extracted.documentUri)
        assertEquals("Xbox 360", extracted.folderName)
        assertEquals("Xbox 360", scan.games.single { it.title == "Foldcade Test GOD" }.folderName)
    }

    @Test
    fun folderGamesOfferNoFilesToRemove() {
        val root = dir("Xbox 360",
            dir("Halo", file("default.xex")),
            dir("46430003", dir("00007000", file(godFile, stfs()))),
            file("Disc.iso"),
        )
        val scan = scan(root)
        val extracted = uri("Halo", "default.xex")
        val god = uri("46430003", "00007000", godFile)
        val disc = uri("Disc.iso")
        assertEquals(setOf(extracted, god, disc), scan.games.map { it.documentUri }.toSet())
        assertEquals(mapOf(disc to listOf(disc)), scan.removalFiles)
        assertEquals(emptyList<String>(), scan.knownFiles[extracted])
        assertEquals(emptyList<String>(), scan.knownFiles[god])
        assertEquals(listOf(disc), scan.knownFiles[disc])
    }

    @Test
    fun aPackageIsTitledByItsHeaderThenItsFolderThenItsTitleId() {
        fun title(vararg layout: Doc) = scan(dir("Xbox 360", *layout)).games.single().title
        assertEquals("Header Name", title(dir("Folder (USA)", dir("46430003", dir("00007000", file(godFile, stfs("Header Name")))))))
        assertEquals("Folder", title(dir("Folder (USA)", dir("46430003", dir("00007000", file(godFile, stfs("  ")))))))
        assertEquals("46430003", title(dir("46430003", dir("00007000", file(godFile, stfs())))))
        assertEquals("46430003", title(dir("46430003", dir("000D0000", file(godFile, stfs(magic = "PIRS"))))))
        // A header cut short has no name to give.
        assertEquals("Folder", title(dir("Folder", dir("46430003", dir("00007000", file(godFile, stfs("Name").copyOf(0x400)))))))
    }

    @Test
    fun onlyRealPackagesInTheirPlaceAreGames() {
        fun games(vararg layout: Doc) = scan(dir("Xbox 360", *layout)).games
        // No magic, the data beside a package, the wrong folders, or a file with an extension.
        assertTrue(games(dir("46430003", dir("00007000", file("x", ByteArray(0x491))))).isEmpty())
        assertTrue(games(dir("46430003", dir("00007000", file("x", stfs(magic = "XEX2"))))).isEmpty())
        assertTrue(games(dir("46430003", dir("00000001", file("x", stfs())))).isEmpty())
        assertTrue(games(dir("4643000G", dir("00007000", file("x", stfs())))).isEmpty())
        assertTrue(games(dir("Halo", dir("00007000", file("x", stfs())))).isEmpty())
        assertTrue(games(dir("00007000", file("x", stfs()))).isEmpty())
        assertTrue(games(dir("46430003", dir("00007000", file("x.bin", stfs())))).isEmpty())
        assertTrue(games(file("loose", stfs())).isEmpty())
        // Outside an Xbox 360 folder the same layout is nothing.
        assertTrue(scan(dir("roms", dir("46430003", dir("00007000", file(godFile, stfs()))))).games.isEmpty())
    }

    @Test
    fun anExtractedGameIsAFolderHoldingDefaultXex() {
        fun games(vararg layout: Doc) = scan(dir("Xbox 360", *layout)).games
        assertEquals(listOf("Halo 3"), games(dir("Halo 3 (USA) (En,Fr)", file("DEFAULT.XEX"))).map { it.title })
        // Deeper folders, and a folder name with dots, keep the whole name.
        assertEquals(listOf("Mr. Game v1.0"), games(dir("Extracted", dir("Mr. Game v1.0", file("default.xex")))).map { it.title })
        // A default.xex right in the system folder, a loose module, or a default.xex in a folder of its own name is not.
        assertTrue(games(file("default.xex")).isEmpty())
        assertTrue(games(dir("Halo", file("halo.xex"))).isEmpty())
        assertTrue(games(dir("Halo", dir("default.xex"))).isEmpty())
        // Other games beside it still list.
        assertEquals(setOf("Halo", "Disc"), games(dir("Halo", file("default.xex"), file("Disc.iso")), file("Disc.iso"))
            .map { it.title }.toSet())
    }

    @Test
    fun packageHeadersCompareByTheirBytes() {
        val a = FolderEntry("u", "n", "m", xbox360PackageHeader = Xbox360PackageHeader(stfs("A")))
        assertEquals(a, a.copy(xbox360PackageHeader = Xbox360PackageHeader(stfs("A"))))
        assertFalse(a == a.copy(xbox360PackageHeader = Xbox360PackageHeader(stfs("B"))))
        assertEquals(a.hashCode(), a.copy(xbox360PackageHeader = Xbox360PackageHeader(stfs("A"))).hashCode())
        assertNull(Xbox360PackageHeader(stfs("Bad\u0001")).displayName())
    }

    @Test
    fun theReadCandidateIsNarrow() {
        assertTrue(isXbox360PackageCandidate(godFile, "00007000"))
        assertTrue(isXbox360PackageCandidate(godFile, "000d0000"))
        assertFalse(isXbox360PackageCandidate("$godFile.data", "00007000"))
        assertFalse(isXbox360PackageCandidate("Game.iso", "00007000"))
        assertFalse(isXbox360PackageCandidate(godFile, "00000001"))
        assertFalse(isXbox360PackageCandidate(" ", "00007000"))
    }

    @Test
    fun onlyAnIsoOrZarFileIsAGameInTheXbox360Folder() {
        val xbox = platformFromFolderName("Xbox 360")
        assertEquals("xbox360", resolvePlatform("zar", xbox)?.id)
        assertEquals("xbox360", resolvePlatform("iso", xbox)?.id)
        assertNull(resolvePlatform("zip", xbox))
        assertNull(resolvePlatform("7z", xbox))
        assertNull(resolvePlatform("xex", xbox))
        assertNull(resolvePlatform("zar", null))
        assertEquals("nintendo-ds", resolvePlatform("zip", platformFromFolderName("nds"))?.id)
    }

    @Test
    fun aFolderGamesStartingFileNamesNoGame() {
        // Every extracted game starts from a default.xex, so that name can't fold copies into one.
        assertTrue(isXbox360FolderGameFile("default.xex"))
        assertTrue(isXbox360FolderGameFile("DEFAULT.XEX"))
        assertTrue(isXbox360FolderGameFile(godFile))
        assertFalse(isXbox360FolderGameFile("Halo 3.iso"))
        assertFalse(isXbox360FolderGameFile("Halo 3.zar"))
    }
}
