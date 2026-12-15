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
    private val prefs = MemoryPrefs()
    private var installResult: HokkaidoResult? = HokkaidoResult.READY
    private var stalled: String? = null
    private var switch2Failed = false

    private fun prepare() = runBlocking {
        val store = SessionStore(prefs)
        HokkaidoSetup(cache.root.resolve("stage"), { origin },
            {
                calls += "switch2"
                if (stalled == "switch2") kotlinx.coroutines.awaitCancellation()
                RommSwitchFirmware(origin!!, if (switch2Failed) emptyList() else primary, switch2Failed)
            },
            {
                calls += "switch"
                if (stalled == "switch") kotlinx.coroutines.awaitCancellation()
                RommSwitchFirmware(origin!!, fallback, false)
            },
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
                    installResult
                } else if (item in missing) HokkaidoResult.NEEDED else HokkaidoResult.READY
            },
            store::refusedHokkaidoFirmware, store::rememberRefusedHokkaidoFirmware,
        ).prepare { managed }
        assertFalse(cache.root.resolve("stage").exists())
    }

    @Test fun refusedArchiveIsSkippedAcrossLaunchesUntilItsIdentityChanges() {
        missing = setOf(HokkaidoFile.FIRMWARE)
        installResult = HokkaidoResult.REFUSED
        prepare()
        prepare()
        assertEquals(1, calls.count { it == "download 2" })
        assertTrue(SessionStore(prefs).refusedEdenFirmware().isEmpty())
        fallback = listOf(zip.copy(fileSizeBytes = 201))
        prepare()
        origin = "other"
        prepare()
        assertEquals(3, calls.count { it == "download 2" })
        fallback = listOf(zip.copy(id = 4, fileSizeBytes = 201))
        prepare()
        assertEquals("download 4", calls[calls.lastIndex - 1])
    }

    @Test fun refusedPrimaryAllowsFallbackAndTransientFailuresRetry() {
        missing = setOf(HokkaidoFile.FIRMWARE)
        primary = listOf(zip)
        fallback = listOf(zip.copy(id = 4))
        installResult = HokkaidoResult.REFUSED
        prepare()
        installResult = null
        prepare()
        prepare()
        assertEquals(listOf("download 2", "download 4", "download 4"), calls.filter { it.startsWith("download") })
    }

    @Test fun freshInstallIsQuietAndProbedAgainAfterFirstStart() {
        missing = emptySet()
        prepare()
        assertTrue(calls.isEmpty())
        missing = setOf(HokkaidoFile.KEYS)
        prepare()
        assertEquals("install KEYS", calls.last())
    }

    @Test(timeout = 9000) fun stalledPrimaryDoesNotBlockLaunch() {
        stalled = "switch2"
        prepare()
        assertEquals(listOf("switch2"), calls)
    }

    @Test(timeout = 9000) fun stalledFallbackDoesNotBlockLaunch() {
        stalled = "switch"
        prepare()
        // Switch 2's keys are still installed; only the firmware Switch would have supplied is skipped.
        assertEquals(listOf("switch2", "switch", "download 1", "install KEYS"), calls)
    }

    @Test fun aFailedOrMissingSwitch2SectionStillFallsBackToSwitch() {
        switch2Failed = true
        prepare()
        assertEquals(listOf("switch2", "switch", "download 3", "install KEYS", "download 2", "install FIRMWARE"), calls)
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
