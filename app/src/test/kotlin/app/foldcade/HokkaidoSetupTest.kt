package app.foldcade

import app.foldcade.plugins.romm.RommSwitchFirmware
import app.foldcade.romm.FirmwareSummary
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HokkaidoSetupTest {
    @get:Rule val cache = TemporaryFolder()
    private val keys = FirmwareSummary(1, 55, "prod.keys", 10)
    private val zip = FirmwareSummary(2, 3, "Firmware.23.0.1.zip", 200)
    private var primary = listOf(keys)
    private var fallback = listOf(keys.copy(id = 3), zip)
    private var origin: String? = "server"
    private var managed = true
    private var missing = HokkaidoFile.entries.toSet()
    private var afterDownload: () -> Unit = {}
    private val calls = mutableListOf<String>()
    private fun prepare() = runBlocking {
        HokkaidoSetup(cache.root.resolve("stage"), { origin },
            { calls += "switch2"; RommSwitchFirmware("server", primary, false) },
            { calls += "switch"; RommSwitchFirmware("server", fallback, false) },
            { _, item, target, _ ->
                calls += "download ${item.id}"
                target.toFile().writeText("sample")
                afterDownload()
                target
            },
            { item, file ->
                if (file != null) {
                    assertEquals("sample", file.readText())
                    calls += "install $item"
                }
                item in missing
            },
        ).prepare { managed }
        assertFalse(cache.root.resolve("stage").exists())
    }

    @Test fun fallbackIsPerFileAndNeverOutranksSwitch2() {
        prepare()
        assertEquals(listOf("switch2", "switch", "download 1", "install KEYS", "download 2", "install FIRMWARE"), calls)
    }

    @Test fun onlyTheMissingFileIsRequestedAndVersionsAreNumeric() {
        missing = setOf(HokkaidoFile.FIRMWARE)
        primary = listOf(zip, zip.copy(id = 4, fileName = "22.9.zip"), zip.copy(id = 5, missingFromFs = true))
        prepare()
        assertEquals(listOf("switch2", "download 2", "install FIRMWARE"), calls)
    }

    @Test fun noLookupForUnmanagedOfflineOrAlreadyPresent() {
        managed = false
        prepare()
        managed = true
        origin = null
        prepare()
        origin = "server"
        missing = emptySet()
        prepare()
        assertTrue(calls.isEmpty())
    }

    @Test fun changedServerAndFailedVerificationNeverPublish() {
        afterDownload = { origin = "other" }
        prepare()
        origin = "server"
        afterDownload = { throw IOException() }
        prepare()
        assertFalse(calls.any { it.startsWith("install") })
    }

    @Test fun ignoreUnrelatedKeysAndOversizedDownloads() {
        primary = listOf(keys.copy(fileName = "title.keys"), keys.copy(fileSizeBytes = 2L shl 20))
        fallback = emptyList()
        prepare()
        assertEquals(listOf("switch2", "switch"), calls)
    }
}
