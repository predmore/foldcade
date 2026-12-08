package app.foldcade.plugins.fractal

import app.foldcade.api.plugin.GameFileReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The fixtures are synthetic: made-up title folders (`000500001f00d000_v0`, its update
 * `0005000e…` and add-on `0005000c…`, and another game `000500001f00e000_v0`) holding a few
 * bytes each, packed with the reference ZArchive tool. No game's files are in them.
 */
class WiiUTitleIdTest {
    private val wua = Fixture.load("game-update-dlc.wua")

    @Test fun theGameBesideItsUpdateAndAddOnIsTheTitle() {
        assertEquals("000500001f00d000", wuaTitleId(Fixture(wua, "Game.wua")))
    }

    @Test fun twoGamesOrNoGameNameNone() {
        assertNull(wuaTitleId(Fixture("two-games.wua", "Two.wua")))
        assertNull(wuaTitleId(Fixture("update-only.wua", "Update.wua")))
    }

    @Test fun aFileThatIsntAWholeArchiveNamesNone() {
        // Cut short, padded, or with its magic, version or size changed, the footer doesn't match.
        assertNull(wuaTitleId(Fixture(wua.copyOf(wua.size - 1), "Game.wua")))
        assertNull(wuaTitleId(Fixture(wua + ByteArray(1), "Game.wua")))
        for (at in listOf(wua.size - 1, wua.size - 5, wua.size - 9)) {
            val changed = wua.copyOf().also { it[at] = (it[at].toInt() xor 1).toByte() }
            assertNull("byte $at", wuaTitleId(Fixture(changed, "Game.wua")))
        }
        // A section that runs past the end of the file.
        val names = wua.copyOf().also { it[wua.size - 144 + 2 * 16 + 8] = 0x7F }
        assertNull(wuaTitleId(Fixture(names, "Game.wua")))
        assertNull(wuaTitleId(Fixture(ByteArray(0), "Game.wua")))
        assertNull(wuaTitleId(Fixture(ByteArray(144), "Game.wua")))
        assertNull(wuaTitleId(Fixture(ByteArray(4096) { 0x5A }, "Game.wua")))
    }

    @Test fun aReadThatFailsNamesNone() {
        val failing = object : GameFileReader {
            override fun read(offset: Long, length: Int): ByteArray? = null
        }
        assertNull(wuaTitleId(failing))
        assertNull(fileSize(failing))
    }

    @Test fun theSizeIsFoundFromWhereReadsStop() {
        for (size in listOf(1, 2, 143, 144, 145, 922, 1 shl 20, (1 shl 20) - 1, (1 shl 20) + 1, 3_000_001)) {
            assertEquals(size.toLong(), fileSize(Fixture(ByteArray(size), "x")))
        }
        assertNull(fileSize(Fixture(ByteArray(0), "x")))
        // Only the end is read: a few dozen one-byte reads for the size, then the footer, names and root.
        val fixture = Fixture(wua, "Game.wua")
        wuaTitleId(fixture)
        assertTrue("${fixture.reads}", fixture.reads < 40)
    }
}
