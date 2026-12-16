package app.foldcade.plugins.romm

import app.foldcade.api.plugin.*
import app.foldcade.plugins.eden.EdenPlayer
import app.foldcade.plugins.recomp.PeanutsRecompPlayer
import app.foldcade.plugins.recomp.RecompEntry
import app.foldcade.romm.md5File
import app.foldcade.romm.rommSaveHash
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

/** Exercise the HTTP client too. A shared slot alone doesn't find an Eden save on a fresh device. */
class SwitchSaveSyncTest {
    private val server = TinyServer()
    private val root = Files.createTempDirectory("romm-switch")
    private var game = Game("romm", "1234", "nintendo-switch", Availability.Cached, "Super Mario Odyssey")
    private val eden = EdenPlayer().apply { bindSaveFolder("content://eden/tree/root") }
    private val peanuts = RecompEntry().players.filterIsInstance<PeanutsRecompPlayer>().single().apply {
        bindSaveFolder("content://com.android.externalstorage.documents/tree/primary%3APeanuts%20Saves")
    }
    private val libraries = mutableListOf<RommLibrary>()
    @Volatile private var head = zip("existing Eden save")
    @Volatile private var action = "download"
    @Volatile private var emulator = "eden"

    init {
        server.route("POST", "/api/devices") { e, _ -> json(e, 201, """{"device_id":"device-1"}""") }
        server.route("GET", "/openapi.json") { e, _ ->
            if (action == "offline") e.close() else json(e, 200, """{"info":{"version":"5.4.1"}}""")
        }
        server.route("POST", "/api/sync/negotiate") { e, _ ->
            json(e, 200, """
                {"session_id":42, "total_upload":0, "total_download":0, "total_conflict":0, "total_no_op":0, "total_delete":0,
                 "operations":[{"action":"$action", "rom_id":1234, "save_id":99, "file_name":"savedata.sav",
                    "slot":"savedata", "emulator":"$emulator", "reason":"test", "server_content_hash":"${rommSaveHash(head)}"}]}
            """.trimIndent())
        }
        server.route("GET", "/api/saves/99/content") { e, _ -> bytes(e, 200, head) }
        server.route("POST", "/api/saves/99/downloaded") { e, _ -> json(e, 200, """{"id":99}""") }
        server.route("POST", "/api/saves") { e, body ->
            if ("slot=savedata" in e.requestURI.rawQuery.split('&')) head = multipartBytes(body)
            json(e, 200, """{"id":100}""")
        }
        server.route("POST", "/api/sync/sessions/42/complete") { e, _ ->
            json(e, 200, """{"session":{"id":42,"status":"completed"}}""")
        }
    }

    @After fun close() {
        runBlocking { libraries.forEach { it.disconnect() } }
        server.close()
        root.toFile().deleteRecursively()
    }

    @Test fun duoContinuesEdenAndEdenCanReadDuosProgress() = runBlocking {
        val duo = EdenPlayer(duo = true).apply { bindSaveFolder("content://dev.igawa6.edenduo.user/tree/root") }
        val device = Device("thor")
        device.launch(duo, head, SyncOutcome.Downloaded)
        val next = zip("Eden Duo advanced")
        device.returnFrom(duo, next, "upload", SyncOutcome.Uploaded)
        assertArrayEquals(next, head)
        assertEquals(duo.id, device.library.saves(game).slots.single().lastPlayerId)
        action = "download"
        Device("other").launch(eden, next, SyncOutcome.Downloaded)
        checkWireTags()
    }

    @Test fun sharedWritersMatchOnlyOnTheirSharedSlot() {
        for ((a, b) in listOf("ppsspp.psp" to "ppsspp-duo.psp", "eden" to "eden-duo",
            "eden" to "recomp.peanuts-native", "eden-duo" to "recomp.peanuts-native", "hokkaido" to "swap2-native")) {
            assertTrue(sharesRommSlot(a, b, "savedata"))
            assertTrue(sharesRommSlot(b, a, "savedata"))
            assertFalse(sharesRommSlot(a, b, "state"))
            assertFalse(sharesRommSlot(a, a, "savedata"))
            assertFalse(sharesRommSlot(b, null, "savedata"))
        }
        assertFalse(sharesRommSlot("eden", "ppsspp-duo.psp", "savedata"))
    }

    @Test fun duoDownloadsStockProgressAndStockSeesDuosNextSave() = runBlocking {
        game = Game("romm", "1234", "psp", Availability.Cached, "PSP fixture")
        emulator = "ppsspp.psp"
        val duo = app.foldcade.plugins.ppsspp.PpssppPlayer(duo = true).apply { bindSaveFolder("content://duo/tree/PSP") }
        val stock = app.foldcade.plugins.ppsspp.PpssppPlayer().apply { bindSaveFolder("content://stock/tree/PSP") }
        head = zip("stock", "ULUS12345GAME/DATA.BIN")
        val device = Device("thor")
        device.launch(duo, head, SyncOutcome.Downloaded)
        val next = zip("duo", "ULUS12345GAME/DATA.BIN")
        device.returnFrom(duo, next, "upload", SyncOutcome.Uploaded)
        assertArrayEquals(next, head)
        action = "download"
        Device("second").launch(stock, next, SyncOutcome.Downloaded)
        assertEquals(1, uploads.size)
        checkWireTags()
    }

    @Test fun swap2DownloadsAndUploadsAsHokkaidoButKeepsItsLocalWriter() = runBlocking {
        emulator = "hokkaido"
        val player = app.foldcade.plugins.swap2native.Swap2NativePlayer().apply { bindBridge("content://bridge") }
        val device = Device("thor")
        device.launch(player, head, SyncOutcome.Downloaded)
        val next = zip("Swap2 advanced")
        device.returnFrom(player, next, "upload", SyncOutcome.Uploaded)
        assertArrayEquals(next, head)
        assertEquals(1, uploads.size)
        checkWireTags()
    }

    @Test fun eitherPlayerCanStartFreshAndAnUnchangedSwitchCannotUndoTheOtherDevicesProgress() = runBlocking {
        val first = Device("first")
        first.launch(peanuts, head, SyncOutcome.Downloaded)
        val native = zip("Peanuts advanced")
        first.returnFrom(peanuts, native, "upload", SyncOutcome.Uploaded)
        assertArrayEquals(native, head)
        action = "no_op"
        first.launch(eden, native, SyncOutcome.Unchanged)
        assertEquals(peanuts.id, first.library.saves(game).slots.single().lastPlayerId)

        val second = Device("second")
        action = "download"
        second.launch(eden, native, SyncOutcome.Downloaded)
        val advanced = zip("Eden advanced")
        second.returnFrom(eden, advanced, "upload", SyncOutcome.Uploaded)
        assertArrayEquals(advanced, head)
        // A clock skew suggests uploading the first device's older bytes. Its ledger proves they are unchanged.
        action = "upload"
        first.launch(peanuts, advanced, SyncOutcome.Downloaded)
        assertEquals(2, uploads.size)
        assertTrue(uploads.all { "slot=savedata" in it.query.orEmpty().split('&') })
        checkWireTags()
    }

    @Test fun offlinePeanutsProgressAndAnEdenChangeAreBothKeptOnAPlayerlessRetry() = runBlocking {
        val device = Device("first")
        device.launch(peanuts, head, SyncOutcome.Downloaded)
        val local = zip("Peanuts offline")
        device.returnFrom(peanuts, local, "offline", SyncOutcome.Queued)
        device.library.disconnect()
        val remote = zip("Eden on another device")
        head = remote
        action = "download"
        val reopened = Device("first")
        reopened.library.syncPending()
        val conflict = reopened.library.pendingSaveConflicts().single()
        assertEquals("1234:savedata", conflict.id)
        assertTrue(conflict.local.source.contains(peanuts.id))
        assertFalse(uploads.single().query.orEmpty().contains("slot="))
        assertArrayEquals(local, multipartBytes(uploads.single().body))
        assertArrayEquals(remote, head)
        val kept = SaveConflictLog(reopened.wiring.data.conflictsFile()).pending().single()
        assertArrayEquals(local, Files.readAllBytes(Path.of(kept.localCopy)))
        assertArrayEquals(remote, Files.readAllBytes(Path.of(kept.remoteCopy)))
        checkWireTags()
    }

    private inner class Device(name: String) {
        val wiring = RommWiring(server.origin, RommTokenSource { "rmm_test" }, root.resolve("$name/cache"), root.resolve("$name/data"))
        val library = RommLibrary(RommGate { wiring }).also { libraries += it }

        suspend fun launch(player: Player, expected: ByteArray, outcome: SyncOutcome) {
            val placed = library.prepareSaves(game, player, LaunchTarget.ContentUri("content://games/odyssey.nsp"))
            assertEquals(placed.sync.note, outcome, placed.sync.outcome)
            val save = placed.savesToPlace.single()
            assertEquals("savedata", save.slot)
            assertArrayEquals(expected, Files.readAllBytes(wiring.contentUris.pathFor(save.contentUri)!!))
        }

        suspend fun returnFrom(player: Player, content: ByteArray, operation: String, outcome: SyncOutcome) {
            action = operation
            val file = wiring.dataRoot.resolve("observed.zip")
            Files.write(file, content)
            val observed = ObservedSlot(player.saveDeclarations(game).single().slot, md5File(file), player.id, wiring.contentUris.uriFor(file))
            val done = CompletableDeferred<SyncResult>()
            library.observeActivity { _, activity -> if (activity is GameActivity.Synced) done.complete(activity.result) }
            library.reconcile(game, player, ObservedSaves(listOf(observed)))
            val result = withTimeout(5_000) { done.await() }
            assertEquals(result.note, outcome, result.outcome)
            assertEquals(player.id, library.saves(game).slots.single().lastPlayerId)
        }
    }

    private val uploads get() = server.recorded.filter { it.path == "/api/saves" }

    private fun checkWireTags() {
        for (hit in server.recorded.filter { it.path == "/api/sync/negotiate" }) {
            val request = Json.parseToJsonElement(hit.body.decodeToString()).jsonObject
            assertEquals(listOf(JsonPrimitive(emulator)), request.getValue("emulators").jsonArray)
            for (save in request.getValue("saves").jsonArray) {
                assertEquals(JsonPrimitive(emulator), save.jsonObject["emulator"])
                assertEquals(JsonPrimitive("savedata"), save.jsonObject["slot"])
            }
        }
        for (upload in uploads) {
            assertTrue("emulator=$emulator" in upload.query.orEmpty().split('&'))
            assertTrue("overwrite=false" in upload.query.orEmpty().split('&'))
        }
    }

    private fun multipartBytes(body: ByteArray) = body.toString(Charsets.ISO_8859_1)
        .substringAfter("\r\n\r\n").substringBeforeLast("\r\n--").toByteArray(Charsets.ISO_8859_1)

    private fun zip(progress: String, path: String = "0100000000010000/systemdata"): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use {
            it.putNextEntry(ZipEntry(path))
            it.write(progress.toByteArray())
            it.closeEntry()
        }
    }.toByteArray()
}
