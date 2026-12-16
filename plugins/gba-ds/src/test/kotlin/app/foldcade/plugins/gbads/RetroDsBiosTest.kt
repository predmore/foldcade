package app.foldcade.plugins.gbads

import app.foldcade.api.plugin.FirmwareOffer
import org.junit.Assert.*
import org.junit.Test

class RetroDsBiosTest {
    @Test fun swanStationRecognizesUsRevisionsByDigest() {
        val images = RetroDsPlayer.usImages
        assertEquals("SCPH-1001", images["924e392ed05558ffdb115408c263dccf"])
        assertEquals("SCPH-5501", images["490f666e1afb15b7362b406ed1cea246"])
        assertEquals("SCPH-7001", images["1e68c231d0896b7eadcad1d7d8e76129"])
        assertNull(images["8dd7d5296a650fac7319bce665a6a53c"]) // Japanese SCPH-5500
        val player = RetroDsPlayer("playstation")
        assertTrue(player.chooseFirmware(listOf(FirmwareOffer("scph5501.bin", ByteArray(524288)))).isEmpty())
        assertNull(RetroDsPlayer("snes").firmwareFileName("SCPH1001.BIN"))
    }
}
