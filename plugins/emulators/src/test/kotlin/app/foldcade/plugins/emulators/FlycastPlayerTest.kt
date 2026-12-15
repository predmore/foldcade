package app.foldcade.plugins.emulators

import app.foldcade.api.plugin.GameFileReader
import org.junit.Assert.*
import org.junit.Test

class FlycastPlayerTest {
    private class File(override val fileName: String, val bytes: ByteArray, val track: File? = null) : GameFileReader {
        override fun read(offset: Long, length: Int) =
            bytes.copyOfRange(offset.toInt(), minOf(bytes.size, offset.toInt() + length))
        override fun sibling(name: String) = track?.takeIf { it.fileName == name }
    }

    private fun disc(product: String = "T-123", mode: Int = 0, name: String = "game.gdi",
        third: String = "3 45000 4 ${if (mode == 0) 2048 else 2352} \"track 03.bin\" 32"): File {
        val gdi = "3\r\n1 0 4 2352 one.bin 0\r\n2 450 0 2352 two.raw 0\r\n$third\r\n"
        val track = ByteArray(32 + if (mode == 0) 2048 else 2352)
        if (mode != 0) track[32 + 15] = mode.toByte()
        val start = 32 + when (mode) { 0 -> 0; 1 -> 16; else -> 24 }
        "SEGA SEGAKATANA ".toByteArray().copyInto(track, start)
        product.padEnd(10).toByteArray().copyInto(track, start + 64)
        return File(name, gdi.toByteArray(), File("track 03.bin", track))
    }

    @Test fun readsOnlyTrackThreeAtItsByteOffsetAndUsesTheTenByteProduct() {
        for (mode in 0..2) {
            assertEquals(FlycastCard("T-123", "T-123_vmu_save_A1.bin"), flycastCard(disc(mode = mode)))
            assertEquals("ABCDEFGHIJ_vmu_save_A1.bin", flycastCard(disc("ABCDEFGHIJK", mode))?.fileName)
        }
        assertEquals("AB_vmu_save_A1.bin", flycastCard(disc("AB\u0000garbage"))?.fileName)
        assertEquals("___________vmu_save_A1.bin", flycastCard(disc(" /\\:*?|<>\""))?.fileName)
        assertEquals("AB__vmu_save_A1.bin", flycastCard(disc("AB \u0000xx"))?.fileName)
    }

    @Test fun trimsSpaceAndNulPaddingBeforeChoosingTheCardAndSettingsSection() {
        val card = requireNotNull(flycastCard(disc("AB \u0000\u0000")))
        assertEquals(FlycastCard("AB", "AB_vmu_save_A1.bin"), card)
        assertEquals("Turn on Per Game VMU A1.", flycastSetup("[AB]\nconfig.PerGameVmu = no".toByteArray(), card.product))
        assertEquals(FlycastCard("", "game.gdi_vmu_save_A1.bin"), flycastCard(disc("  \u0000\u0000")))
        for (control in listOf('\t', '\r', '\n')) assertNull(flycastCard(disc("AB$control")))
    }

    @Test fun onlyAnEmptyFieldInAValidHeaderCanUseTheActualShortRomName() {
        assertEquals("game.gdi_vmu_save_A1.bin", flycastCard(disc(""))?.fileName)
        assertNull(flycastCard(disc("", name = "verylongname.gdi")))
        assertNull(flycastCard(disc("", name = "a b.gdi")))
        assertNull(flycastCard(disc(name = "game.chd")))
        assertNull(flycastCard(disc(mode = 3)))
        assertNull(flycastCard(disc().apply { track!!.bytes[32] = 0 }))
        assertNull(flycastCard(File("test.gdi", disc().bytes)))
        assertNull(flycastCard(File("test.gdi", disc().bytes, File("track 03.bin", ByteArray(120)))))
        for (row in listOf("3 45000 0 2048 one.bin 0", "3 0 4 2048 one.bin 0", "3 45000 4 2048 ../one.bin 0",
            "3 45000 4 2048 one.bin -1", "3 45000 4 2048 one.bin 2147483648")) {
            assertNull(flycastCard(disc(third = row)))
        }
    }

    @Test fun usesFlycastDefaultsAndTheUnsanitizedGameSection() {
        assertNull(flycastSetup(byteArrayOf(), "T-123"))
        assertNotNull(flycastSetup(null, "T-123"))
        val config = """
            [config]
            PerGameVmu = no
            UsePhysicalVmuMemory = on
            Dreamcast.AutoLoadState = 1
            Dreamcast.VMUPath = /custom
            [A B]
            config.PerGameVmu = YES
            config.UsePhysicalVmuMemory = false
            config.Dreamcast.AutoLoadState = 0
            config.Dreamcast.VMUPath = ""
        """.trimIndent()
        assertEquals("Turn on Per Game VMU A1. Turn off Use Physical VMU Storage. Use the default VMU folder. Turn off Auto Load State.",
            flycastSetup(config.toByteArray(), "A_B"))
        assertEquals("Use the default VMU folder.", flycastSetup(config.toByteArray(), "A B"))
        assertNull(flycastSetup(config.replace("/custom", "\"\"").toByteArray(), "A B"))
    }
}
