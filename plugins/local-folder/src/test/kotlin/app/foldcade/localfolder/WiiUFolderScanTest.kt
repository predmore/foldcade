package app.foldcade.localfolder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Synthetic layouts only. Title ids use the made-up `1f00d…` range; no game's files are here. */
class WiiUFolderScanTest {
    private class Doc(val name: String, val children: List<Doc>? = null, val text: String? = null)

    private fun dir(name: String, vararg children: Doc) = Doc(name, children.toList())
    private fun file(name: String, text: String? = null) = Doc(name, text = text)

    private fun meta(titleId: String, name: String? = "Foldcade Test\nTitle") = """
        |<?xml version="1.0" encoding="utf-8"?>
        |<menu type="complex" access="777">
        |  <title_id type="hexBinary" length="8">$titleId</title_id>
        |  ${name?.let { "<longname_en type=\"string\" length=\"512\">$it</longname_en>" }.orEmpty()}
        |  <shortname_en type="string" length="256">Short</shortname_en>
        |</menu>
        |""".trimMargin()

    /** A title dumped as folders: its code with an .rpx and a library, content, and meta. */
    private fun title(name: String, titleId: String, longName: String? = "Foldcade Test\nTitle", rpx: String = "test.rpx") = dir(name,
        dir("code", file("app.xml"), file("lib.rpl"), file(rpx)),
        dir("content", file("data.bin"), dir("Common", file("x.bin"))),
        dir("meta", file("iconTex.tga"), file("meta.xml", meta(titleId, longName))),
    )

    /** Lists documents as the folder adapter does: only `meta/meta.xml` comes with its text. */
    private fun scan(root: Doc, listed: MutableList<String> = mutableListOf()): FolderScan {
        val byUri = HashMap<String, Doc>()
        fun entry(doc: Doc, uri: String, parent: String): FolderEntry {
            byUri[uri] = doc
            return FolderEntry(uri, doc.name, if (doc.children != null) DOCUMENT_DIRECTORY_MIME else "application/octet-stream",
                text = doc.text?.takeIf { isWiiUMetaFile(doc.name, parent) })
        }
        return scanFolderTree(entry(root, "content://t/document/root", "")) { parent ->
            listed += parent.documentUri
            val doc = byUri.getValue(parent.documentUri)
            doc.children.orEmpty().map { child -> entry(child, "${parent.documentUri}%2F${child.name}", doc.name) }
        }
    }

    private fun uri(vararg path: String) = "content://t/document/root" + path.joinToString("") { "%2F$it" }

    @Test
    fun aGameFolderIsOneGameBesideItsFilesAndItsUpdateAndAddOnAreNone() {
        val root = dir("ROMs", dir("Wii U",
            title("Foldcade Test Title [000500001F00D000]", "000500001F00D000"),
            title("Foldcade Test Title Update", "0005000E1F00D000"),
            dir("Foldcade Test Title DLC", dir("content", file("a.bin")), dir("meta", file("meta.xml", meta("0005000C1F00D000")))),
            title("0005000010FFFF00", "000500001F00E000", longName = null, rpx = "Other.RPX"),
            file("Foldcade Test Archive.wua"),
            file("Foldcade Test Disc.wux"),
            file("Foldcade Test Image.iso"),
            file("Foldcade Homebrew.wuhb"),
            file("Packed.zip"),
            file("notes.txt"),
        ))
        val listed = mutableListOf<String>()
        val scan = scan(root, listed)
        val games = scan.games.associate { it.title to it.relativePath }
        assertEquals(mapOf(
            "Foldcade Test Title" to "Foldcade Test Title [000500001F00D000]/code/test.rpx",
            // With no long name, the folder names it.
            "0005000010FFFF00" to "0005000010FFFF00/code/Other.RPX",
            "Foldcade Test Archive" to "Foldcade Test Archive.wua",
            "Foldcade Test Disc" to "Foldcade Test Disc.wux",
            "Foldcade Test Image" to "Foldcade Test Image.iso",
            "Foldcade Homebrew" to "Foldcade Homebrew.wuhb",
        ), games)
        assertTrue(scan.games.all { it.platformId == "wiiu" })
        val folder = scan.games.single { it.title == "Foldcade Test Title" }
        assertEquals(uri("Wii U", "Foldcade Test Title [000500001F00D000]", "code", "test.rpx"), folder.documentUri)
        assertEquals("test.rpx", folder.fileName)
        assertEquals("Wii U", folder.folderName)
        assertEquals(uri("Wii U"), folder.systemUri)
        // Nothing inside a game folder is listed but its code and meta: not its content, and not its update's content.
        assertEquals(emptyList<String>(), listed.filter { it.contains("%5D%2Fcontent") || it.contains("]%2Fcontent") || it.contains("Update%2Fcontent") })
        assertTrue(uri("Wii U", "Foldcade Test Title [000500001F00D000]", "code") in listed)
        // A folder game's files aren't known, so Storage measures and removes none of them.
        assertEquals(emptyList<String>(), scan.knownFiles[folder.documentUri])
        assertNull(scan.removalFiles[folder.documentUri])
        assertEquals(listOf("wiiu"), scan.platforms.map { it.id })
    }

    @Test
    fun aGameFolderIsFoundByItsShapeOutsideAWiiUFolderToo() {
        val scan = scan(dir("Games", dir("Mixed", title("Foldcade Test Title", "000500001f00d000"))))
        val game = scan.games.single()
        assertEquals("wiiu", game.platformId)
        assertEquals("Foldcade Test Title", game.title)
        assertEquals("Mixed", game.folderName)
        assertEquals(uri("Mixed"), game.systemUri)
        // Outside a system folder a path is from the folder that holds the game, as a loose file's is its own name.
        assertEquals("Foldcade Test Title/code/test.rpx", game.relativePath)
        val loose = scan(dir("Games", dir("Mixed", file("Loose.wua")))).games.single()
        assertEquals("Loose.wua", loose.relativePath)
        assertEquals(uri("Mixed"), loose.systemUri)
    }

    @Test
    fun aFolderMissingAnyPartIsNotAGame() {
        val noRpx = dir("No Rpx", dir("code", file("app.xml")), dir("content"), dir("meta", file("meta.xml", meta("000500001f00d000"))))
        val noContent = dir("No Content", dir("code", file("test.rpx")), dir("meta", file("meta.xml", meta("000500001f00d000"))))
        val noMeta = dir("No Meta", dir("code", file("test.rpx")), dir("content"), dir("meta", file("other.xml")))
        val scan = scan(dir("ROMs", dir("wiiu", noRpx, noContent, noMeta)))
        // Each walks on as folders: an .rpx alone is still a Wii U file, named by itself.
        assertEquals(listOf("test", "test"), scan.games.map { it.title })
        assertTrue(scan.games.all { it.fileName == "test.rpx" && it.platformId == "wiiu" })
    }

    @Test
    fun aGameFolderThatIsTheWiiUFolderItselfIsPathedBelowIt() {
        val game = scan(dir("ROMs", Doc("wiiu", title("x", "000500001f00d000").children))).games.single()
        assertEquals("code/test.rpx", game.relativePath)
        assertEquals(uri("wiiu"), game.systemUri)
    }

    @Test
    fun aGameWithSeveralRpxStartsFromTheOneCosXmlNames() {
        val cos = """<app type="complex"><argstr type="string" length="4096">Zeta.rpx</argstr></app>"""
        fun game(vararg code: Doc) = dir("Foldcade Test Title", dir("code", *code), dir("content"),
            dir("meta", file("meta.xml", meta("000500001f00d000"))))
        val named = scan(dir("ROMs", dir("wiiu", game(file("Alpha.rpx"), file("Zeta.rpx"), file("cos.xml", cos))))).games.single()
        assertEquals("Zeta.rpx", named.fileName)
        // Unreadable or naming none that is there, the first by name is the start.
        assertEquals("Alpha.rpx", scan(dir("ROMs", dir("wiiu", game(file("Alpha.rpx"), file("Zeta.rpx"), file("cos.xml"))))).games.single().fileName)
        assertEquals("Alpha.rpx", scan(dir("ROMs", dir("wiiu", game(file("Alpha.rpx"), file("Beta.rpx"), file("cos.xml", cos))))).games.single().fileName)
        assertEquals("Zeta.rpx", wiiUExecutableOf(cos))
        assertNull(wiiUExecutableOf("<argstr>../x.rpx</argstr>"))
        assertNull(wiiUExecutableOf("<argstr>a.rpx</argstr><argstr>b.rpx</argstr>"))
        assertTrue(isWiiUMetaFile("cos.xml", "code"))
        assertFalse(isWiiUMetaFile("cos.xml", "meta"))
    }

    @Test
    fun anUnreadableMetaStillMakesTheFolderOneGame() {
        val unread = dir("Foldcade Test Title", dir("code", file("test.rpx")), dir("content"), dir("meta", file("meta.xml")))
        assertEquals(listOf("Foldcade Test Title"), scan(dir("ROMs", dir("wiiu", unread))).games.map { it.title })
    }

    @Test
    fun anIsoOutsideAWiiUFolderIsntOneAndNoArchiveIs() {
        assertNull(resolvePlatform("iso", null))
        assertEquals("wiiu", resolvePlatform("iso", platformFromFolderName("wiiu"))?.id)
        assertEquals("wiiu", resolvePlatform("rpx", null)?.id)
        assertEquals("wiiu", resolvePlatform("wuhb", null)?.id)
        assertNull(resolvePlatform("zip", platformFromFolderName("wiiu")))
        assertNull(resolvePlatform("7z", platformFromFolderName("Wii U")))
        // A Wii folder is still the Wii's.
        assertEquals("wii", resolvePlatform("iso", platformFromFolderName("wii"))?.id)
    }

    @Test
    fun metaXmlGivesTheTitleAndItsId() {
        val text = meta("0005000010143500", "Foldcade &amp; Test\r\n Title")
        assertEquals("0005000010143500", wiiUTitleIdOf(text))
        assertEquals("Foldcade & Test Title", wiiUTitleOf(text))
        assertNull(wiiUTitleOf(meta("0005000010143500", name = null)))
        assertNull(wiiUTitleOf(meta("0005000010143500", name = "   ")))
        assertNull(wiiUTitleIdOf("<title_id>00050000101435</title_id>"))
        // Two different ids could be either.
        assertNull(wiiUTitleIdOf(meta("0005000010143500") + meta("0005000010143600")))
        assertTrue(isWiiUMetaFile("meta.xml", "META"))
        assertFalse(isWiiUMetaFile("meta.xml", "Wii U"))
    }
}
