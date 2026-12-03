package app.foldcade

import java.io.ByteArrayOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecompRomPlacementTest {
    @Test
    fun `only the exact public directory is accepted`() {
        assertEquals("/storage/emulated/0/SOH", recompRomRootPath("primary:SOH", "SOH", allowRemovable = true))
        assertEquals("/storage/AB12-CD34/2S2H", recompRomRootPath("AB12-CD34:2S2H", "2S2H", allowRemovable = true))
        assertNull(recompRomRootPath("primary:", "SOH", allowRemovable = true))
        assertNull(recompRomRootPath("primary:Documents/SOH", "SOH", allowRemovable = true))
        assertNull(recompRomRootPath("primary:SOH/Save", "SOH", allowRemovable = true))
        assertNull(recompRomRootPath("home:SOH", "SOH", allowRemovable = true))

        val user = "com.maniscat2.sm64coopdx/user"
        assertEquals("/storage/emulated/0/$user", recompRomRootPath("primary:$user", user, allowRemovable = false))
        assertNull(recompRomRootPath("AB12-CD34:$user", user, allowRemovable = false))
        assertNull(recompRomRootPath("primary:${user.substringBefore('/')}", user, allowRemovable = false))
    }

    @Test
    fun `the copied bytes are the bytes checked against the catalog`() {
        val bytes = "8037124001020304".hexToByteArray()
        val output = ByteArrayOutputStream()
        val rom = requireNotNull(readRecompRom(bytes.inputStream(), {}, output))
        val sha1 = "523baa4180e9d11db008108d5d01991602ce11b9"
        val md5 = "fe3613018f8377b35378dbf62d641b57"

        assertArrayEquals(bytes, output.toByteArray())
        assertEquals(RecompRomBytes("z64", bytes.size.toLong(), sha1, md5), rom)
        assertTrue(rom.matches(setOf(sha1), setOf(md5)))
        assertTrue(rom.matches(setOf(sha1), emptySet()))
        assertFalse(rom.matches(setOf(sha1), setOf("wrong")))
        assertFalse(rom.matches(emptySet(), emptySet()))
    }

    @Test
    fun `byte order comes from the header and invalid input has no fingerprint`() {
        val swapped = "3780401202010403".hexToByteArray()
        val littleEndian = "4012378004030201".hexToByteArray()
        assertEquals("v64", readRecompRom(swapped.inputStream(), {})?.extension)
        assertEquals("n64", readRecompRom(littleEndian.inputStream(), {})?.extension)
        assertNull(readRecompRom("504b030401020304".hexToByteArray().inputStream(), {}))
        assertNull(readRecompRom("803712".hexToByteArray().inputStream(), {}))
        assertNotNull(readRecompRom(swapped.inputStream(), {}, limit = 8))
        assertNull(readRecompRom(swapped.inputStream(), {}, limit = 7))
    }
}
