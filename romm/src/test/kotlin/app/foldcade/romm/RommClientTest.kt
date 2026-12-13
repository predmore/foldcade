package app.foldcade.romm

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class RommClientTest {
    private lateinit var server: MockRomm
    private lateinit var dir: java.nio.file.Path

    @Before
    fun setUp() {
        server = MockRomm()
        dir = Files.createTempDirectory("romm-client")
    }

    @After
    fun tearDown() {
        server.assertKnownPaths()
        server.close()
        dir.toFile().deleteRecursively()
    }

    @Test fun connectionProbesAndSignInNeverBackOff() {
        server.route("GET", "/api/heartbeat") { exchange, _ -> json(exchange, 503, "{}") }
        server.route("GET", "/openapi.json") { exchange, _ -> json(exchange, 503, "{}") }
        server.route("GET", "/api/platforms") { exchange, _ -> json(exchange, 503, "{}") }
        runClient(token = { "rmm_test" }) { client ->
            assertTrue(suspendCatching { client.heartbeat() }.exceptionOrNull() is RommHttpException)
            assertNull(client.redirectHint())
            assertTrue(suspendCatching { client.openApiInfo() }.exceptionOrNull() is RommProtocolUnreadable)
            assertTrue(client.confirmSignIn() is RommSignInResult.StayOnForm)
        }
        assertEquals(3, server.recorded.count { it.path == "/api/heartbeat" })
        assertEquals(1, server.recorded.count { it.path == "/openapi.json" })
        assertEquals(1, server.recorded.count { it.path == "/api/platforms" })
    }

    @Test fun anOfflineSavePreparationProbeDoesNotDelayTheCachedGameForBackoff() {
        server.route("GET", "/openapi.json") { exchange, _ -> exchange.close() }
        val save = localSave("local-progress")
        val started = System.nanoTime()
        runClient(token = { "rmm_test" }) { client ->
            assertTrue(suspendCatching { client.negotiate("device-1", listOf(save)) }.exceptionOrNull() is RommUnavailable)
        }
        assertTrue("The offline protocol probe must not back off", (System.nanoTime() - started) / 1_000_000 < 2_000)
        assertFalse(server.recorded.any { it.path == "/api/sync/negotiate" || it.path == "/api/saves" })
        assertEquals("local-progress", Files.readString(save.file))
    }

    @Test fun conversion202KeepsThePartialAndHonorsItsHeaderBeforeResuming() {
        val cache = dir.resolve("cache")
        val partial = cache.resolve("roms/1234/mario.cci.partial")
        Files.createDirectories(partial.parent)
        Files.writeString(partial, "hello")
        Files.writeString(partial.resolveSibling("mario.cci.partial.validator"), "\"v1\"")
        var requests = 0
        server.route("GET", "/api/roms/1234/content/mario.cci") { exchange, _ ->
            if (requests++ == 0) {
                exchange.responseHeaders.add("Retry-After", "9")
                exchange.sendResponseHeaders(202, -1)
                exchange.close()
            } else {
                exchange.responseHeaders.add("Content-Range", "bytes 5-8/9")
                bytes(exchange, 206, "-rom".toByteArray())
            }
        }
        val waits = mutableListOf<Long>()
        runClient(token = { "rmm_test" }) { client ->
            val target = RommReadRetry(pause = {
                waits += it
                assertEquals("hello", Files.readString(partial))
            }).run(allowConversion = true) {
                client.downloadRom(1234, "mario.cci", cache, expectedSize = 9, expectedMd5 = md5Hex("hello-rom".toByteArray()))
            }
            assertEquals("hello-rom", Files.readString(target))
        }
        assertEquals(listOf(9_000L), waits)
        assertEquals(listOf("bytes=5-", "bytes=5-"), server.recorded.map { header(it, "Range") })
        assertTrue(server.recorded.all { !it.query.orEmpty().contains("format=") })
    }

    @Test fun aDroppedRomStreamRetriesFromItsValidatedPartial() {
        var requests = 0
        server.route("GET", "/api/roms/1234/content/mario.cci") { exchange, _ ->
            if (requests++ == 0) {
                exchange.responseHeaders.add("ETag", "\"v1\"")
                exchange.sendResponseHeaders(200, 9)
                exchange.responseBody.write("hello".toByteArray())
                exchange.responseBody.flush()
                exchange.close()
            } else {
                assertEquals("bytes=5-", header(exchange))
                exchange.responseHeaders.add("Content-Range", "bytes 5-8/9")
                bytes(exchange, 206, "-rom".toByteArray())
            }
        }
        val waits = mutableListOf<Long>()
        runClient(token = { "rmm_test" }, readTimeout = Duration.ofMillis(500)) { client ->
            val target = RommReadRetry(pause = { waits += it }).run {
                client.downloadRom(1234, "mario.cci", dir.resolve("cache"), expectedSize = 9, expectedMd5 = md5Hex("hello-rom".toByteArray()))
            }
            assertEquals("hello-rom", Files.readString(target))
        }
        assertEquals(listOf(1_000L), waits)
        assertEquals(2, requests)
    }

    @Test fun transientSaveDownloadRetriesWithoutReplacingTheExistingCopyEarly() {
        val destination = dir.resolve("save.srm")
        Files.writeString(destination, "local-progress")
        var requests = 0
        server.route("GET", "/api/saves/17/content") { exchange, _ ->
            assertEquals("local-progress", Files.readString(destination))
            if (requests++ == 0) json(exchange, 503, "{}") else bytes(exchange, 200, "server-save".toByteArray())
        }
        runClient(token = { "rmm_test" }) { client ->
            client.downloadSave(17, "device-1", null, destination, md5Hex("server-save".toByteArray()))
        }
        assertEquals(2, requests)
        assertEquals("server-save", Files.readString(destination))
    }

    @Test fun failedSaveUploadIsNeverAutomaticallyRepeated() {
        syncRoutes(operation("upload", saveId = null, serverHash = null))
        server.route("POST", "/api/saves") { exchange, _ -> json(exchange, 503, "{}") }
        val save = localSave("local-progress")
        val ledger = SaveLedger(dir.resolve("ledger.json"))
        runClient(token = { "rmm_test" }) { client ->
            val report = client.syncSaves("device-1", listOf(save), destination = { save.file }, ledger = ledger)
            assertTrue(report.failed.isNotEmpty())
        }
        assertEquals(1, server.recorded.count { it.path == "/api/saves" })
        assertEquals("local-progress", Files.readString(save.file))
        assertTrue(ledger.unsynced("autosave", md5Hex("local-progress".toByteArray())))
    }

    @Test
    fun parsesThePinnedSpecVersion() {
        val version = RommVersion.parse("5.4.0-alpha.2")
        assertEquals(5, version?.major)
        assertEquals(4, version?.minor)
        assertEquals(0, version?.patch)
        assertTrue(version!!.isAtLeast(5, 0, 0))
        assertTrue(version.isAtLeast(5, 4, 0))
        assertFalse(RommVersion.parse("5.3.1")!!.isAtLeast(5, 4, 0))
        assertFalse(RommVersion.parse("4.9.9")!!.isAtLeast(5, 0, 0))
        assertEquals(RommContract.TESTED_MAJOR, 5)
        assertEquals(RommContract.TESTED_SPEC, "5.4.0")
        assertNull(RommVersion.parse("v5.4.0"))
    }

    @Test
    fun compiledClassesDoNotReferenceJavaNetHttp() {
        val root = java.nio.file.Paths.get(RommClient::class.java.protectionDomain.codeSource.location.toURI())
        val banned = listOf(
            "java/net/http".toByteArray(Charsets.US_ASCII),
            "java.net.http".toByteArray(Charsets.US_ASCII),
        )
        val hits = mutableListOf<String>()
        Files.walk(root).use { stream ->
            stream.filter { Files.isRegularFile(it) && it.toString().endsWith(".class") }.forEach { path ->
                val bytes = Files.readAllBytes(path)
                if (banned.any { needle -> indexOf(bytes, needle) >= 0 }) hits += path.toString()
            }
        }
        assertTrue("compiled classes reference java.net.http, which Android does not provide: $hits", hits.isEmpty())
    }

    @Test
    fun deviceAuthAsksForFoldcadeScopesAndNotAPassword() {
        server.route("GET", "/api/heartbeat") { exchange, _ ->
            json(exchange, 200, fixture("heartbeat-5.4.0.json"))
        }
        server.route("POST", "/api/auth/device/init") { exchange, _ ->
            json(exchange, 201, fixture("device-auth-init.json"))
        }
        runClient(token = { "rmm_should_not_be_sent" }) { client ->
            val challenge = client.beginDeviceAuth("device-1", "Thor", "0.1.0")
            assertEquals("WDJB-MJHT", challenge.userCode)
            assertEquals(5, challenge.intervalSeconds)
            assertEquals(
                "${server.origin}/pair/device?user_code=WDJB-MJHT",
                client.verificationUrl(challenge),
            )
        }
        val init = server.recorded.first { it.path == "/api/auth/device/init" }
        assertNull(header(init, "Authorization"))
        val body = Json.parseToJsonElement(init.body.toString(Charsets.UTF_8)).jsonObject
        assertEquals("foldcade", body.req("client"))
        assertEquals("android", body.req("platform"))
        assertEquals("0.1.0", body.req("client_version"))
        assertEquals(
            RommContract.DEVICE_AUTH_SCOPES,
            body.getValue("requested_scopes").jsonArray.map { it.jsonPrimitive.content },
        )
        assertFalse(RommContract.DEVICE_AUTH_SCOPES.contains("tasks.run"))
        assertFalse(init.body.toString(Charsets.UTF_8).contains("password"))
    }

    @Test
    fun deviceAuthRefusesAServerOlderThan5() {
        server.route("GET", "/api/heartbeat") { exchange, _ ->
            json(exchange, 200, """{"SYSTEM":{"VERSION":"4.9.0","GIT_BRANCH":null,"SHOW_SETUP_WIZARD":false}}""")
        }
        runClient { client ->
            val error = suspendCatching { client.beginDeviceAuth("device-1", "Thor", "0.1.0") }
            assertTrue(error.exceptionOrNull() is RommUnsupportedServer)
        }
        assertEquals(listOf("/api/heartbeat"), server.recorded.map { it.path })
    }

    @Test
    fun pollsUntilTheServerIssuesOrDeniesTheToken() {
        server.route("POST", "/api/auth/device/token") { exchange, body ->
            val code = Json.parseToJsonElement(body.toString(Charsets.UTF_8)).jsonObject.req("device_code")
            when (code) {
                "wait" -> json(exchange, 400, """{"detail":"authorization_pending"}""")
                "slow" -> json(exchange, 400, """{"detail":"slow_down"}""")
                "no" -> json(exchange, 400, """{"detail":"access_denied"}""")
                "old" -> json(exchange, 400, """{"detail":"expired_token"}""")
                else -> json(exchange, 200, fixture("device-token.json"))
            }
        }
        runClient { client ->
            assertEquals(DeviceTokenPoll.Pending, client.pollDeviceToken("wait"))
            assertEquals(DeviceTokenPoll.SlowDown, client.pollDeviceToken("slow"))
            assertEquals(DeviceTokenPoll.Denied, client.pollDeviceToken("no"))
            assertEquals(DeviceTokenPoll.Expired, client.pollDeviceToken("old"))
            val approved = client.pollDeviceToken("yes") as DeviceTokenPoll.Approved
            assertEquals("rmm_issued", approved.accessToken)
            assertEquals("3f1c2b9e-8a4d-4c7e-9f21-6d0b5a7e1c34", approved.deviceId)
        }
    }

    @Test
    fun listsPlatformsAndRomsWithTheDocumentedQuery() {
        server.route("GET", "/api/platforms") { exchange, _ ->
            json(exchange, 200, fixture("platforms.json"))
        }
        server.route("GET", "/api/roms") { exchange, _ ->
            json(exchange, 200, fixture("roms.json"))
        }
        runClient(token = { "rmm_test" }) { client ->
            val platforms = client.platforms()
            assertEquals("3DS", platforms.single().abbreviation)
            assertEquals("3ds", platforms.single().fsSlug)
            val page = client.roms(RomQuery(platformIds = listOf(3), searchTerm = "mario"))
            val rom = page.items.single()
            assertEquals(1234L, rom.id)
            val file = rom.files.single()
            assertEquals("mario.cci", file.fileName)
            assertEquals("0123456789abcdef0123456789abcdef01234567", file.sha1Hash)
            assertEquals("0123456789abcdef0123456789abcdef", file.md5Hash)
            assertEquals("0123abcd", file.crcHash)
            assertEquals("/assets/cover/large.jpg", rom.pathCoverLarge)
            assertNull(rom.urlCover)
        }
        val roms = server.recorded.first { it.path == "/api/roms" }
        assertEquals("Bearer rmm_test", header(roms, "Authorization"))
        val query = roms.query.orEmpty()
        assertTrue(query.contains("platform_ids=3"))
        assertTrue(query.contains("search_term=mario"))
        assertTrue(query.contains("with_files=true"))
        assertTrue(query.contains("order_by="))
        assertFalse(query.contains("format="))
        assertFalse(query.contains("rmm_test"))
    }

    @Test
    fun readsOneRomById() {
        server.route("GET", "/api/roms/1234/simple") { exchange, _ ->
            json(exchange, 200, fixture("rom-simple.json"))
        }
        runClient(token = { "rmm_test" }) { client ->
            val rom = client.rom(1234)
            assertEquals(1234L, rom.id)
            assertEquals("Super Mario", rom.name)
            assertEquals("/assets/cover/large.jpg", rom.pathCoverLarge)
        }
        val hit = server.recorded.single { it.path == "/api/roms/1234/simple" }
        assertEquals("Bearer rmm_test", header(hit, "Authorization"))
        assertEquals("GET", hit.method)
    }

    @Test
    fun listsAStable531PlatformThatOmitsAbbreviation() {
        server.route("GET", "/api/platforms") { exchange, _ ->
            json(exchange, 200, fixture("platforms-5.3.1.json"))
        }
        runClient(token = { "rmm_test" }) { client ->
            val platform = client.platforms().single()
            assertEquals("3ds", platform.slug)
            assertEquals("3ds", platform.abbreviation)
            assertTrue(platform.alternativeNames.isEmpty())
            assertEquals("Nintendo 3DS", platform.displayName)
        }
        assertEquals(listOf("/api/platforms"), server.recorded.map { it.path })
    }

    @Test
    fun saveSyncRefuses531WithoutOpeningASession() {
        server.route("GET", "/openapi.json") { exchange, _ ->
            json(exchange, 200, fixture("openapi-5.3.1.json"))
        }
        val save = localSave("local")
        runClient(token = { "rmm_test" }) { client ->
            val error = suspendCatching {
                client.syncSaves("device-1", listOf(save), destination = { save.file })
            }.exceptionOrNull()
            val unsupported = error as RommUnsupportedServer
            assertEquals("5.3.1", unsupported.serverVersion)
            assertTrue(unsupported.message!!.contains("server too old for save sync"))
        }
        assertEquals(listOf("/openapi.json"), server.recorded.map { it.path })
        assertEquals("local", Files.readString(save.file))
    }

    @Test
    fun downloadsWithPurposePlayAndResumesAPartialOnlyWithItsValidator() {
        val rom = "hello-rom".toByteArray()
        server.route("GET", "/api/roms/1234/content/mario.cci") { exchange, _ ->
            val range = header(exchange)
            val start = range?.removePrefix("bytes=")?.substringBefore('-')?.toInt() ?: 0
            exchange.responseHeaders.add("ETag", "\"v1\"")
            if (range != null) exchange.responseHeaders.add("Content-Range", "bytes $start-${rom.size - 1}/${rom.size}")
            bytes(exchange, if (range == null) 200 else 206, rom.copyOfRange(start, rom.size))
        }
        val cache = dir.resolve("cache")
        val partial = cache.resolve("roms/1234/mario.cci.partial")
        Files.createDirectories(partial.parent)
        Files.write(partial, "hello".toByteArray())
        val target = partial.resolveSibling("mario.cci")
        assertEquals(0L, RommClient.resumableBytes(target, 9L))
        Files.writeString(cache.resolve("roms/1234/mario.cci.partial.validator"), "\"v1\"")
        assertEquals(5L, RommClient.resumableBytes(target, 9L))
        assertEquals(5L, RommClient.resumableBytes(target, 5L))
        assertEquals(0L, RommClient.resumableBytes(target, 4L))
        runClient(token = { "rmm_test" }) { client ->
            val file = client.downloadRom(1234, "mario.cci", cache, expectedSize = rom.size.toLong(), expectedMd5 = md5Hex(rom))
            assertEquals("hello-rom", Files.readString(file))
            val again = client.downloadRom(1234, "mario.cci", cache, expectedSize = rom.size.toLong(), expectedMd5 = md5Hex(rom))
            assertEquals(file, again)
        }
        assertEquals(0L, RommClient.resumableBytes(target, 9L))
        val hits = server.recorded.filter { it.path.contains("/content/") }
        assertEquals(1, hits.size)
        assertEquals("bytes=5-", header(hits.single(), "Range"))
        assertEquals("\"v1\"", header(hits.single(), "If-Range"))
        assertTrue(hits.single().query.orEmpty().contains("purpose=play"))
        assertFalse(hits.single().query.orEmpty().contains("format"))
        assertFalse(Files.exists(cache.resolve("roms/1234/mario.cci.partial.validator")))
    }

    @Test
    fun cancellingDuringCheckingKeepsTheWholeFileForLocalVerification() {
        val rom = "hello-rom".toByteArray()
        val hash = md5Hex(rom)
        server.route("GET", "/api/roms/1234/content/mario.cci") { exchange, _ -> bytes(exchange, 200, rom) }
        val cache = dir.resolve("cache")
        val target = cache.resolve("roms/1234/mario.cci")
        runClient(token = { "rmm_test" }) { client ->
            val stopped = runCatching {
                client.downloadRom(1234, "mario.cci", cache, expectedSize = 9, expectedMd5 = hash, progress = {
                    if (it == RomProgress.Checking) throw CancellationException("Stopped during checking")
                })
            }
            assertTrue(stopped.exceptionOrNull() is CancellationException)
            assertFalse(Files.exists(target))
            assertEquals(0L, RommClient.resumableBytes(target, 9))
            assertEquals(9L, RommClient.resumableBytes(target, 9, hash))
            assertEquals(target, client.downloadRom(1234, "mario.cci", cache, expectedSize = 9, expectedMd5 = hash))
        }
        assertEquals(1, server.recorded.size)
        assertTrue(RommClient.isVerifiedRom(target, 9, hash))
        assertFalse(Files.exists(RommClient.partialOf(target)))
    }

    @Test
    fun aFullPartialWithTheWrongHashIsReplacedInsteadOfAdopted() {
        val rom = "fresh-rom".toByteArray()
        server.route("GET", "/api/roms/1234/content/mario.cci") { exchange, _ -> bytes(exchange, 200, rom) }
        val cache = dir.resolve("cache")
        val target = cache.resolve("roms/1234/mario.cci")
        Files.createDirectories(target.parent)
        Files.writeString(RommClient.partialOf(target), "stale-rom")
        Files.writeString(target.resolveSibling("mario.cci.partial.validator"), "\"old\"")
        runClient(token = { "rmm_test" }) { client ->
            client.downloadRom(1234, "mario.cci", cache, expectedSize = 9, expectedMd5 = md5Hex(rom))
        }
        assertNull(header(server.recorded.single(), "Range"))
        assertArrayEquals(rom, Files.readAllBytes(target))
    }

    @Test
    fun aFullPartialWithoutAHashRevalidatesTheLastByteOrAcceptsAReplacement() {
        val cache = dir.resolve("cache")
        val target = cache.resolve("roms/1234/mario.cci")
        Files.createDirectories(target.parent)
        server.route("GET", "/api/roms/1234/content/mario.cci") { exchange, _ ->
            if (exchange.requestHeaders.getFirst("If-Range") == "\"v1\"") {
                exchange.responseHeaders.add("Content-Range", "bytes 8-8/9")
                bytes(exchange, 206, "m".toByteArray())
            } else {
                bytes(exchange, 200, "fresh-rom".toByteArray())
            }
        }
        runClient(token = { "rmm_test" }) { client ->
            for (tag in listOf("v1", "old")) {
                Files.writeString(RommClient.partialOf(target), "hello-ro?")
                Files.writeString(target.resolveSibling("mario.cci.partial.validator"), "\"$tag\"")
                client.downloadRom(1234, "mario.cci", cache, expectedSize = 9)
                assertEquals(if (tag == "v1") "hello-rom" else "fresh-rom", Files.readString(target))
                assertFalse(Files.exists(target.resolveSibling("mario.cci.partial.validator")))
            }
        }
        assertEquals(listOf("bytes=8-", "bytes=8-"), server.recorded.map { header(it, "Range") })
        assertEquals(listOf("\"v1\"", "\"old\""), server.recorded.map { header(it, "If-Range") })
    }

    @Test
    fun aPartialWithoutAValidatorStartsOver() {
        server.route("GET", "/api/roms/1234/content/mario.cci") { exchange, _ ->
            bytes(exchange, 200, "fresh-rom".toByteArray())
        }
        val cache = dir.resolve("cache")
        val partial = cache.resolve("roms/1234/mario.cci.partial")
        Files.createDirectories(partial.parent)
        Files.write(partial, "stale".toByteArray())
        runClient(token = { "rmm_test" }) { client ->
            assertEquals("fresh-rom", Files.readString(client.downloadRom(1234, "mario.cci", cache)))
        }
        assertNull(header(server.recorded.single(), "Range"))
    }

    @Test
    fun aResumeAtTheWrongOffsetStartsOver() {
        val rom = "hello-rom".toByteArray()
        server.route("GET", "/api/roms/1234/content/mario.cci") { exchange, _ ->
            if (header(exchange) != null) {
                exchange.responseHeaders.add("Content-Range", "bytes 0-${rom.size - 1}/${rom.size}")
                bytes(exchange, 206, rom)
            } else {
                bytes(exchange, 200, rom)
            }
        }
        val cache = dir.resolve("cache")
        val partial = cache.resolve("roms/1234/mario.cci.partial")
        Files.createDirectories(partial.parent)
        Files.write(partial, "hello".toByteArray())
        Files.writeString(cache.resolve("roms/1234/mario.cci.partial.validator"), "\"v1\"")
        runClient(token = { "rmm_test" }) { client ->
            assertEquals("hello-rom", Files.readString(client.downloadRom(1234, "mario.cci", cache)))
        }
        assertEquals(listOf("bytes=5-", null), server.recorded.map { header(it, "Range") })
    }

    @Test
    fun aRomThatDoesNotMatchItsHashIsNotKept() {
        server.route("GET", "/api/roms/1234/content/mario.cci") { exchange, _ ->
            bytes(exchange, 200, "truncated".toByteArray())
        }
        val cache = dir.resolve("cache")
        runClient(token = { "rmm_test" }) { client ->
            val error = suspendCatching {
                client.downloadRom(1234, "mario.cci", cache, expectedMd5 = md5Hex("the-real-rom".toByteArray()))
            }.exceptionOrNull()
            assertTrue(error is RommResponseException)
        }
        assertFalse(Files.exists(cache.resolve("roms/1234/mario.cci")))
        assertFalse(Files.exists(cache.resolve("roms/1234/mario.cci.partial")))
    }

    @Test
    fun listsFirmwareForOnePlatform() {
        server.route("GET", "/api/firmware") { exchange, _ ->
            json(
                exchange,
                200,
                """
                [
                  {"id":4,"platform_id":18,"file_name":"prod.keys","file_size_bytes":12,"md5_hash":"ABCDEF0123456789ABCDEF0123456789","crc_hash":"ignored","sha1_hash":"ignored"},
                  {"id":9,"platform_id":18,"file_name":"Firmware.23.0.1.zip","file_size_bytes":340,"md5_hash":"short"}
                ]
                """.trimIndent(),
            )
        }
        runClient(token = { "rmm_test" }) { client ->
            val files = client.firmware(18)
            assertEquals(
                FirmwareSummary(4, 18, "prod.keys", 12, "abcdef0123456789abcdef0123456789"),
                files[0],
            )
            assertEquals(FirmwareSummary(9, 18, "Firmware.23.0.1.zip", 340, null), files[1])
        }
        val hit = server.recorded.single()
        assertEquals("GET", hit.method)
        assertEquals("/api/firmware", hit.path)
        assertEquals("Bearer rmm_test", header(hit, "Authorization"))
        assertTrue(hit.query.orEmpty().contains("platform_id=18"))
    }

    @Test
    fun firmwareMissingFromDiskIsSkipped() {
        server.route("GET", "/api/firmware") { exchange, _ ->
            json(
                exchange,
                200,
                """
                [
                  {"id":4,"platform_id":18,"file_name":"gone.zip","file_size_bytes":10,"missing_from_fs":true},
                  {"id":9,"platform_id":18,"file_name":"Firmware.23.0.1.zip","file_size_bytes":340,"missing_from_fs":false}
                ]
                """.trimIndent(),
            )
        }
        runClient(token = { "rmm_test" }) { client ->
            assertEquals(
                listOf(FirmwareSummary(9, 18, "Firmware.23.0.1.zip", 340, null, missingFromFs = false)),
                client.firmware(18),
            )
        }
        val hit = server.recorded.single()
        assertEquals("GET", hit.method)
        assertEquals("/api/firmware", hit.path)
        val query = hit.query.orEmpty()
        assertTrue(query.contains("platform_id=18"))
        assertFalse(query.contains("missing"))
    }

    @Test
    fun aFirmwareFileThatDoesNotMatchItsHashIsNotKept() {
        val body = "not-the-keys".toByteArray()
        server.route("GET", "/api/firmware/4/content/prod.keys") { exchange, _ ->
            bytes(exchange, 200, body)
        }
        val target = dir.resolve("fw/prod.keys")
        val listed = FirmwareSummary(4, 18, "prod.keys", body.size.toLong(), md5Hex("real-keys".toByteArray()))
        runClient(token = { "rmm_test" }) { client ->
            val error = suspendCatching { client.downloadFirmware(listed, target) }.exceptionOrNull()
            assertTrue(error is RommFirmwareMismatch)
        }
        assertEquals("/api/firmware/4/content/prod.keys", server.recorded.single().path)
        assertFalse(Files.exists(target))
        assertFalse(Files.exists(RommClient.partialOf(target)))
    }

    @Test
    fun aFirmwareDownloadKeepsTheFileAndReportsItsTotal() {
        val body = "prod-keys".toByteArray()
        server.route("GET", "/api/firmware/4/content/prod.keys") { exchange, _ ->
            bytes(exchange, 200, body)
        }
        val target = dir.resolve("fw/prod.keys")
        val steps = mutableListOf<RomProgress>()
        runClient(token = { "rmm_test" }) { client ->
            val listed = FirmwareSummary(4, 18, "prod.keys", body.size.toLong(), md5Hex(body))
            val file = client.downloadFirmware(listed, target, progress = { steps += it })
            assertEquals(target, file)
            assertTrue(body.contentEquals(Files.readAllBytes(file)))
        }
        assertFalse(Files.exists(RommClient.partialOf(target)))
        val receiving = steps.filterIsInstance<RomProgress.Receiving>()
        assertTrue(receiving.isNotEmpty())
        assertTrue(receiving.all { it.total == body.size.toLong() })
        assertEquals(body.size.toLong(), receiving.last().bytes)
        assertEquals(RomProgress.Checking, steps.last())
        assertEquals("/api/firmware/4/content/prod.keys", server.recorded.single().path)
    }

    @Test
    fun cancelStopsAFirmwareDownloadAndRemovesThePartial() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        server.route("GET", "/api/firmware/4/content/slow.zip") { exchange, _ ->
            exchange.responseHeaders.add("Content-Type", "application/octet-stream")
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.write(byteArrayOf(1))
            exchange.responseBody.flush()
            started.countDown()
            release.await(30, TimeUnit.SECONDS)
            exchange.close()
        }
        val target = dir.resolve("fw/slow.zip")
        val client = RommClient(server.origin, { "rmm_test" })
        try {
            runBlocking {
                val job = launch(Dispatchers.IO) {
                    client.downloadFirmware(FirmwareSummary(4, 18, "slow.zip", 1_000_000), target)
                }
                assertTrue(withContext(Dispatchers.IO) { started.await(5, TimeUnit.SECONDS) })
                val cancelStarted = System.nanoTime()
                job.cancel()
                job.join()
                val cancelMs = (System.nanoTime() - cancelStarted) / 1_000_000
                assertTrue(job.isCancelled)
                assertTrue(
                    "download cancel took ${cancelMs}ms; the OkHttp call stayed open until the read timeout",
                    cancelMs < 2_000,
                )
            }
        } finally {
            release.countDown()
            client.close()
        }
        assertFalse(Files.exists(target))
        assertFalse(Files.exists(RommClient.partialOf(target)))
    }

    @Test
    fun aCachedRomIsCheckedOnceAndReplacedWhenRommHasANewOne() {
        val cache = dir.resolve("cache")
        val target = RommClient.romCacheFile(cache, 1234, "mario.cci", emptyList())
        Files.createDirectories(target.parent)
        Files.writeString(target, "old-rom")
        server.route("GET", "/api/roms/1234/content/mario.cci") { exchange, _ ->
            bytes(exchange, 200, "new-rom".toByteArray())
        }
        runClient(token = { "rmm_test" }) { client ->
            // A file from before verification markers is hashed and kept when it still matches.
            client.downloadRom(1234, "mario.cci", cache, expectedMd5 = md5Hex("old-rom".toByteArray()))
            assertTrue(RommClient.isVerifiedRom(target, 7, md5Hex("old-rom".toByteArray())))
            assertTrue(server.recorded.isEmpty())
            client.downloadRom(1234, "mario.cci", cache, expectedMd5 = md5Hex("new-rom".toByteArray()))
        }
        assertEquals("new-rom", Files.readString(target))
        assertEquals(1, server.recorded.size)
        assertTrue(RommClient.isVerifiedRom(target, null, md5Hex("new-rom".toByteArray())))
        assertFalse(RommClient.isVerifiedRom(target, null, md5Hex("old-rom".toByteArray())))
    }

    @Test
    fun twoDownloadsOfOneRomTakeTurns() {
        val rom = ByteArray(256 * 1024) { (it % 251).toByte() }
        server.route("GET", "/api/roms/1234/content/big.bin") { exchange, _ ->
            Thread.sleep(50)
            bytes(exchange, 200, rom)
        }
        val cache = dir.resolve("cache")
        runClient(token = { "rmm_test" }) { client ->
            kotlinx.coroutines.coroutineScope {
                val first = async(Dispatchers.IO) { client.downloadRom(1234, "big.bin", cache, expectedMd5 = md5Hex(rom)) }
                val second = async(Dispatchers.IO) { client.downloadRom(1234, "big.bin", cache, expectedMd5 = md5Hex(rom)) }
                assertEquals(first.await(), second.await())
            }
        }
        assertEquals(1, server.recorded.size)
        assertTrue(rom.contentEquals(Files.readAllBytes(RommClient.romCacheFile(cache, 1234, "big.bin", emptyList()))))
    }

    @Test
    fun multiFileDownloadPassesFileIdsAndDoesNotConvert() {
        server.route("GET", "/api/roms/1234/content/game.zip") { exchange, _ ->
            bytes(exchange, 200, "zip".toByteArray())
        }
        val cache = dir.resolve("cache")
        runClient(token = { "rmm_test" }) { client ->
            val error = suspendCatching {
                client.downloadRom(1234, "game.zip", cache, fileIds = listOf(7, 8))
            }.exceptionOrNull()
            assertTrue(error is RommResponseException)
        }
        val target = RommClient.romCacheFile(cache, 1234, "game.zip", listOf(7, 8))
        assertFalse(Files.exists(target))
        assertTrue(Files.exists(RommClient.partialOf(target)))
        assertFalse(RommClient.isVerifiedRom(target, null, null))
        assertFalse(RommClient.canCheckRom(listOf(7L, 8L), null, null))
        assertTrue(RommClient.canCheckRom(listOf(7L), 9L, null))
        assertTrue(RommClient.canCheckRom(emptyList(), null, null))
        val query = server.recorded.single().query.orEmpty()
        assertTrue(query.contains("file_ids=7%2C8") || query.contains("file_ids=7,8"))
        assertTrue(query.contains("purpose=play"))
        assertFalse(query.contains("format"))
    }

    @Test
    fun aPlatformsFirmwareIsListedAndDownloadedOnceChecked() {
        val bios = "playstation-bios".toByteArray()
        server.route("GET", "/api/firmware") { exchange, _ ->
            json(
                exchange,
                200,
                """[{"id":1,"platform_id":46,"file_name":"SCPH1001.BIN","file_size_bytes":${bios.size},""" +
                    """"md5_hash":"${md5Hex(bios).uppercase()}","file_path":"bios/psx"}]""",
            )
        }
        server.route("GET", "/api/firmware/1/content/SCPH1001.BIN") { exchange, _ -> bytes(exchange, 200, bios) }
        val target = dir.resolve("firmware/46/SCPH1001.BIN")
        val steps = mutableListOf<RomProgress>()
        runClient(token = { "rmm_test" }) { client ->
            val listed = client.firmware(46).single()
            assertEquals(FirmwareSummary(1, 46, "SCPH1001.BIN", bios.size.toLong(), md5Hex(bios)), listed)
            assertEquals(target, client.downloadFirmware(listed, target) { steps += it })
            // A verified copy is reused without the network, and without progress.
            assertEquals(target, client.downloadFirmware(listed, target) { error("checked firmware is not downloaded again") })
        }
        assertEquals(RomProgress.Receiving(0L, bios.size.toLong()), steps.first())
        assertEquals(RomProgress.Receiving(bios.size.toLong(), bios.size.toLong()), steps.last { it is RomProgress.Receiving })
        assertEquals(RomProgress.Checking, steps.last())
        assertArrayEquals(bios, Files.readAllBytes(target))
        assertTrue(RommClient.isVerifiedRom(target, bios.size.toLong(), md5Hex(bios)))
        assertEquals("platform_id=46", server.recorded.first().query)
        assertEquals(1, server.recorded.count { it.path.contains("/content/") })
    }

    @Test
    fun firmwareThatDoesNotMatchItsHashIsNotKept() {
        server.route("GET", "/api/firmware/1/content/SCPH1001.BIN") { exchange, _ ->
            bytes(exchange, 200, "not-the-bios".toByteArray())
        }
        val wanted = FirmwareSummary(1, 46, "SCPH1001.BIN", 12, md5Hex("the-real-bio".toByteArray()))
        val target = dir.resolve("firmware/46/SCPH1001.BIN")
        runClient(token = { "rmm_test" }) { client ->
            assertTrue(suspendCatching { client.downloadFirmware(wanted, target) }.exceptionOrNull() is RommResponseException)
        }
        assertFalse(Files.exists(target))
        assertFalse(Files.exists(RommClient.partialOf(target)))
    }

    @Test
    fun skipsRegistrationWhenTheStoredClientVersionMatches() {
        runClient(origin = "http://127.0.0.1:9", token = { "rmm_test" }) { client ->
            val stored = RegisteredDevice("device-1", "0.1.0")
            assertEquals(stored, client.registerDevice(stored, "Thor", "0.1.0"))
        }
        assertTrue(server.recorded.isEmpty())
    }

    @Test
    fun updatesADeviceWhenTheClientVersionChanged() {
        server.route("PUT", "/api/devices/device-1") { exchange, _ ->
            json(exchange, 200, """{"id":"device-1","user_id":1,"sync_enabled":true}""")
        }
        runClient(token = { "rmm_test" }) { client ->
            val updated = client.registerDevice(RegisteredDevice("device-1", "0.1.0"), "Thor", "0.2.0")
            assertEquals("0.2.0", updated.clientVersion)
            assertEquals("device-1", updated.deviceId)
        }
        val body = Json.parseToJsonElement(server.recorded.single().body.toString(Charsets.UTF_8)).jsonObject
        assertEquals("foldcade", body.req("client"))
        assertEquals("android", body.req("platform"))
        assertEquals("api", body.req("sync_mode"))
        assertEquals("0.2.0", body.req("client_version"))
        assertFalse(body.containsKey("capabilities"))
    }

    @Test
    fun postsADeviceWhenTheStoredIdIsGone() {
        server.route("PUT", "/api/devices/gone") { exchange, _ ->
            json(exchange, 404, """{"detail":"Device with ID gone not found"}""")
        }
        server.route("POST", "/api/devices") { exchange, _ ->
            json(
                exchange,
                201,
                """{"device_id":"3f1c2b9e-8a4d-4c7e-9f21-6d0b5a7e1c34","name":"Thor","created_at":"2026-04-18T09:00:00Z"}""",
            )
        }
        runClient(token = { "rmm_test" }) { client ->
            val created = client.registerDevice(RegisteredDevice("gone", "0.1.0"), "Thor", "0.2.0")
            assertEquals("3f1c2b9e-8a4d-4c7e-9f21-6d0b5a7e1c34", created.deviceId)
        }
        assertEquals(listOf("PUT", "POST"), server.recorded.map { it.method })
        val created = Json.parseToJsonElement(server.recorded.last().body.toString(Charsets.UTF_8)).jsonObject
        assertEquals(true, created.getValue("allow_existing").jsonPrimitive.content.toBoolean())
    }

    @Test
    fun aDeviceExistsConflictReusesTheReturnedId() {
        server.route("POST", "/api/devices") { exchange, _ ->
            json(
                exchange,
                409,
                """{"detail":{"error":"device_exists","message":"A device with this fingerprint already exists","device_id":"3f1c2b9e-8a4d-4c7e-9f21-6d0b5a7e1c34"}}""",
            )
        }
        runClient(token = { "rmm_test" }) { client ->
            val existing = client.registerDevice(null, "Thor", "0.2.0")
            assertEquals("3f1c2b9e-8a4d-4c7e-9f21-6d0b5a7e1c34", existing.deviceId)
            assertEquals("0.2.0", existing.clientVersion)
        }
        assertEquals(listOf("POST"), server.recorded.map { it.method })
    }

    @Test
    fun aConflictThatIsNotDeviceExistsStillFails() {
        server.route("POST", "/api/devices") { exchange, _ ->
            json(exchange, 409, """{"detail":"something else"}""")
        }
        runClient(token = { "rmm_test" }) { client ->
            val error = suspendCatching { client.registerDevice(null, "Thor", "0.2.0") }.exceptionOrNull()
            val http = error as RommHttpException
            assertEquals(409, http.status)
        }
    }

    @Test
    fun refusesToNegotiateWhenTheOpenApiMajorIsNewer() {
        server.route("GET", "/openapi.json") { exchange, _ ->
            json(exchange, 200, fixture("openapi-6.0.0.json"))
        }
        val save = localSave("local")
        runClient(token = { "rmm_test" }) { client ->
            val error = suspendCatching {
                client.negotiate("device-1", listOf(save), romIds = listOf(1234), emulators = listOf("azahar"))
            }.exceptionOrNull()
            val mismatch = error as RommProtocolMismatch
            assertEquals("6.0.0", mismatch.serverVersion)
            assertEquals(5, mismatch.testedMajor)
            assertTrue(mismatch.message!!.contains("6.0.0"))
            assertTrue(mismatch.message!!.contains("tested with RomM 5"))
        }
        assertEquals(listOf("/openapi.json"), server.recorded.map { it.path })
        assertEquals("local", Files.readString(save.file))
    }

    @Test
    fun negotiatesANewerMinorOfThePinnedMajor() {
        server.route("GET", "/openapi.json") { exchange, _ ->
            json(exchange, 200, """{"openapi":"3.1.0","info":{"title":"RomM API","version":"5.9.0"}}""")
        }
        server.route("POST", "/api/sync/negotiate") { exchange, _ ->
            json(exchange, 200, fixture("negotiate-download.json"))
        }
        val save = localSave("local")
        runClient(token = { "rmm_test" }) { client ->
            val result = client.negotiate(
                "3f1c2b9e-8a4d-4c7e-9f21-6d0b5a7e1c34",
                listOf(save),
                romIds = listOf(1234),
                emulators = listOf("azahar"),
            )
            assertEquals(42L, result.sessionId)
            assertEquals("download", result.operations.single().action)
            assertEquals(0, result.totalDelete)
        }
        val body = Json.parseToJsonElement(
            server.recorded.first { it.path == "/api/sync/negotiate" }.body.toString(Charsets.UTF_8),
        ).jsonObject
        val sent = body.getValue("saves").jsonArray.single().jsonObject
        assertEquals(1234L, sent.getValue("rom_id").jsonPrimitive.long)
        assertEquals("autosave", sent.req("slot"))
        assertEquals("azahar", sent.req("emulator"))
        assertEquals(md5Hex("local".toByteArray()), sent.req("content_hash"))
        assertEquals(5L, sent.getValue("file_size_bytes").jsonPrimitive.long)
        assertEquals(listOf("azahar"), body.getValue("emulators").jsonArray.map { it.jsonPrimitive.content })
        assertEquals(listOf(1234L), body.getValue("rom_ids").jsonArray.map { it.jsonPrimitive.long })
        assertEquals(false, body.getValue("restore_unlisted").jsonPrimitive.content.toBoolean())
    }

    @Test
    fun archiveNamesStayUniqueForTheSameSave() {
        assertEquals(
            "mario [2026-04-18_09-42-01-abcd1234].srm",
            archiveFileName("mario.srm", "2026-04-18_09-42-01-abcd1234"),
        )
        assertEquals("mario [stamp]", archiveFileName("mario", "stamp"))
        assertFalse(archiveStamp() == archiveStamp())
    }

    @Test
    fun theSaveManagerKnowsAConflictCopyByTheNameSyncGivesIt() {
        assertTrue(isArchiveFileName(archiveFileName("Pokemon - Black (USA).sav", archiveStamp())))
        assertTrue(isArchiveFileName(archiveFileName("save", archiveStamp())))
        assertTrue(isArchiveFileName(archiveFileName("Tetris DS (USA).zip", archiveStamp())))
        assertFalse(isArchiveFileName("Pokemon [Rev 1].sav"))
        assertFalse(isArchiveFileName("mario.srm"))
        assertFalse(isArchiveFileName("foldcade-kept-12345678-1234-1234-1234-123456789abc.sav"))
    }

    @Test
    fun deleteMatchesFileNameAndEmulatorAndMovesTheFileToTrash() {
        server.route("GET", "/openapi.json") { exchange, _ ->
            json(exchange, 200, fixture("openapi-5.4.0.json"))
        }
        server.route("POST", "/api/sync/negotiate") { exchange, _ ->
            json(
                exchange,
                200,
                """
                {
                  "session_id": 42,
                  "operations": [{
                    "action": "delete",
                    "rom_id": 1234,
                    "save_id": null,
                    "file_name": "mario.srm",
                    "slot": "autosave",
                    "emulator": "azahar",
                    "reason": "deleted on server"
                  }],
                  "total_upload": 0,
                  "total_download": 0,
                  "total_conflict": 0,
                  "total_no_op": 0,
                  "total_delete": 1
                }
                """.trimIndent(),
            )
        }
        server.route("POST", "/api/sync/sessions/42/complete") { exchange, _ ->
            json(exchange, 200, fixture("sync-complete.json"))
        }
        val slot = dir.resolve("saves")
        Files.createDirectories(slot)
        val mario = slot.resolve("mario.srm")
        val otherName = slot.resolve("other.srm")
        val otherEmulator = slot.resolve("mario-melonds.srm")
        Files.writeString(mario, "drop")
        Files.writeString(otherName, "keep-name")
        Files.writeString(otherEmulator, "keep-emulator")
        val saves = listOf(
            localSave("drop").copy(file = otherEmulator, emulator = "melonds"),
            localSave("keep-name").copy(fileName = "other.srm", file = otherName),
            localSave("drop").copy(file = mario),
        )
        val ledger = SaveLedger(dir.resolve("ledger.json"))
        ledger.markSynced("autosave", md5Hex("drop".toByteArray()), "azahar")
        runClient(token = { "rmm_test" }) { client ->
            val report = client.syncSaves(
                "device-1",
                saves,
                destination = { slot.resolve("unused.srm") },
                ledger = ledger,
            )
            assertEquals(listOf(mario), report.deleted)
            assertTrue(report.completedSession)
        }
        assertFalse(Files.exists(mario))
        assertEquals("keep-name", Files.readString(otherName))
        assertEquals("keep-emulator", Files.readString(otherEmulator))
        val trashed = Files.list(slot.resolve(".trash")).use { stream -> stream.toList() }
        assertEquals(1, trashed.size)
        assertEquals("drop", Files.readString(trashed.single()))
        assertTrue(trashed.single().fileName.toString().endsWith("-mario.srm"))
        assertFalse(server.recorded.any { it.path == "/api/saves" })
        assertNull(ledger.slot("autosave"))
    }

    @Test
    fun aServerDeleteKeepsUnsyncedProgressOnTheServerFirst() {
        syncRoutes(operation("delete", saveId = null, serverHash = null))
        server.route("POST", "/api/saves") { exchange, _ ->
            json(exchange, 200, """{"id":60,"rom_id":1234,"file_name":"mario.srm"}""")
        }
        val save = localSave("progress")
        val ledger = SaveLedger(dir.resolve("ledger.json"))
        ledger.markSynced("autosave", md5Hex("older".toByteArray()), "azahar")
        runClient(token = { "rmm_test" }) { client ->
            val report = client.syncSaves("device-1", listOf(save), destination = { save.file }, ledger = ledger)
            assertEquals(listOf(save.file), report.deleted)
        }
        val upload = server.recorded.single { it.path == "/api/saves" }
        assertFalse(upload.query.orEmpty().contains("slot="))
        assertTrue(upload.body.toString(Charsets.ISO_8859_1).contains("progress"))
        assertEquals(listOf("progress"), trashed())
    }

    @Test
    fun aServerDeleteThatCannotKeepUnsyncedProgressLeavesTheFile() {
        syncRoutes(operation("delete", saveId = null, serverHash = null))
        server.route("POST", "/api/saves") { exchange, _ -> exchange.close() }
        val save = localSave("progress")
        runClient(token = { "rmm_test" }) { client ->
            val report = client.syncSaves("device-1", listOf(save), destination = { save.file }, ledger = SaveLedger(dir.resolve("ledger.json")))
            assertTrue(report.deleted.isEmpty())
            assertEquals(listOf("mario.srm"), report.queued)
        }
        assertEquals("progress", Files.readString(save.file))
    }

    @Test
    fun aRefusedNoOpUploadKeepsBothInsteadOfLooping() {
        syncRoutes(operation("no_op", saveId = 99, serverHash = md5Hex(SERVER_SAVE.toByteArray())))
        server.route("POST", "/api/saves") { exchange, _ ->
            if (exchange.requestURI.rawQuery.orEmpty().contains("slot=")) {
                json(exchange, 409, """{"detail":"Slot has a newer save since your last sync"}""")
            } else {
                json(exchange, 200, """{"id":61,"rom_id":1234,"file_name":"mario.srm"}""")
            }
        }
        server.route("GET", "/api/saves/99/content") { exchange, _ ->
            bytes(exchange, 200, SERVER_SAVE.toByteArray())
        }
        val save = localSave("progress")
        val ledger = SaveLedger(dir.resolve("ledger.json"))
        ledger.markSynced("autosave", md5Hex("older".toByteArray()), "azahar")
        runClient(token = { "rmm_test" }) { client ->
            val report = client.syncSaves("device-1", listOf(save), destination = { save.file }, ledger = ledger)
            assertEquals(61L, report.keptBoth.single().archivedSaveId)
        }
        assertEquals(SERVER_SAVE, Files.readString(save.file))
    }

    @Test
    fun aRefusedUploadOfNewerBytesKeepsBothInsteadOfLooping() {
        // RomM 5.4 says "Client save is newer (no sync history)" with the head's id, then refuses the slot upload.
        syncRoutes(operation("upload", saveId = 99, serverHash = md5Hex(SERVER_SAVE.toByteArray())))
        server.route("POST", "/api/saves") { exchange, _ ->
            if (exchange.requestURI.rawQuery.orEmpty().contains("slot=")) {
                json(exchange, 409, """{"detail":"Slot has a newer save since your last sync"}""")
            } else {
                json(exchange, 200, """{"id":61,"rom_id":1234,"file_name":"mario.srm"}""")
            }
        }
        server.route("GET", "/api/saves/99/content") { exchange, _ ->
            bytes(exchange, 200, SERVER_SAVE.toByteArray())
        }
        val save = localSave("progress")
        val ledger = SaveLedger(dir.resolve("ledger.json"))
        ledger.markSynced("autosave", md5Hex("older".toByteArray()), "azahar")
        runClient(token = { "rmm_test" }) { client ->
            val report = client.syncSaves("device-1", listOf(save), destination = { save.file }, ledger = ledger)
            val kept = report.keptBoth.single()
            assertEquals(61L, kept.archivedSaveId)
            assertEquals("progress", Files.readString(kept.localCopy!!))
            assertTrue(report.failed.isEmpty())
        }
        assertEquals(SERVER_SAVE, Files.readString(save.file))
        val uploads = server.recorded.filter { it.method == "POST" && it.path == "/api/saves" }
        assertEquals(2, uploads.size)
        assertTrue(uploads.first().query.orEmpty().contains("slot=autosave"))
        assertFalse(uploads.last().query.orEmpty().contains("slot="))
        assertTrue(uploads.all { it.query.orEmpty().contains("overwrite=false") })
    }

    @Test
    fun anUploadOfBytesAlreadyAgreedTakesTheServerCopyInstead() {
        syncRoutes(operation("upload", saveId = 99, serverHash = md5Hex(SERVER_SAVE.toByteArray())))
        server.route("GET", "/api/saves/99/content") { exchange, _ ->
            bytes(exchange, 200, SERVER_SAVE.toByteArray())
        }
        val save = localSave("agreed")
        val ledger = SaveLedger(dir.resolve("ledger.json"))
        ledger.markSynced("autosave", md5Hex("agreed".toByteArray()), "azahar")
        runClient(token = { "rmm_test" }) { client ->
            client.syncSaves("device-1", listOf(save), destination = { save.file }, ledger = ledger)
        }
        assertFalse(server.recorded.any { it.path == "/api/saves" })
        assertEquals(SERVER_SAVE, Files.readString(save.file))
    }

    @Test
    fun anUploadOfTheHeadsOwnBytesSendsNothingAndRecordsTheSlotSynced() {
        // FP-36: unchanged bytes never become a new RomM version, even with no sync history here.
        syncRoutes(operation("upload", saveId = 99, serverHash = md5Hex(SERVER_SAVE.toByteArray())))
        val save = localSave(SERVER_SAVE)
        val ledger = SaveLedger(dir.resolve("ledger.json"))
        runClient(token = { "rmm_test" }) { client ->
            val report = client.syncSaves("device-1", listOf(save), destination = { save.file }, ledger = ledger)
            assertTrue(report.uploadedSaveIds.isEmpty())
            assertTrue(report.failed.isEmpty())
        }
        assertFalse(server.recorded.any { it.method == "POST" && it.path == "/api/saves" })
        assertEquals(md5Hex(SERVER_SAVE.toByteArray()), ledger.slot("autosave")?.syncedHash)
    }

    @Test
    fun aNoOpOverTheHeadsOwnBytesSendsNothingEvenWhenTheLedgerKnowsNothing() {
        syncRoutes(operation("no_op", saveId = 99, serverHash = md5Hex(SERVER_SAVE.toByteArray())))
        val save = localSave(SERVER_SAVE)
        val ledger = SaveLedger(dir.resolve("ledger.json"))
        runClient(token = { "rmm_test" }) { client ->
            client.syncSaves("device-1", listOf(save), destination = { save.file }, ledger = ledger)
        }
        assertFalse(server.recorded.any { it.method == "POST" && it.path == "/api/saves" })
        assertEquals(md5Hex(SERVER_SAVE.toByteArray()), ledger.slot("autosave")?.syncedHash)
    }

    @Test
    fun changedBytesStillUploadIntoTheirSlot() {
        syncRoutes(operation("upload", saveId = 99, serverHash = md5Hex(SERVER_SAVE.toByteArray())))
        server.route("POST", "/api/saves") { exchange, _ ->
            json(exchange, 200, """{"id":61,"rom_id":1234,"file_name":"mario.srm"}""")
        }
        val save = localSave("new progress")
        val ledger = SaveLedger(dir.resolve("ledger.json"))
        ledger.markSynced("autosave", md5Hex("older".toByteArray()), "azahar")
        runClient(token = { "rmm_test" }) { client ->
            assertEquals(listOf(61L), client.syncSaves("device-1", listOf(save), destination = { save.file }, ledger = ledger).uploadedSaveIds)
        }
        val upload = server.recorded.single { it.method == "POST" && it.path == "/api/saves" }
        assertTrue(upload.query.orEmpty().contains("slot=autosave"))
        assertEquals(md5Hex("new progress".toByteArray()), ledger.slot("autosave")?.syncedHash)
    }

    @Test
    fun anArchiveIsCheckedBySizeOnlyBecauseRommHashesItsMembers() {
        server.route("GET", "/api/roms/1234/content/game.zip") { exchange, _ ->
            bytes(exchange, 200, "zip-bytes".toByteArray())
        }
        runClient(token = { "rmm_test" }) { client ->
            val file = client.downloadRom(1234, "game.zip", dir.resolve("cache"), expectedSize = 9, expectedMd5 = "0".repeat(32))
            assertEquals("zip-bytes", Files.readString(file))
        }
    }

    @Test
    fun aCorruptLedgerIsSetAsideAndEverySlotCountsAsUnsynced() {
        val file = dir.resolve("ledger.json")
        Files.writeString(file, "{not json")
        val ledger = SaveLedger(file)
        assertTrue(ledger.unsynced("autosave", "abc"))
        ledger.markSynced("autosave", "abc", null)
        assertFalse(ledger.unsynced("autosave", "abc"))
        assertEquals(1L, Files.list(dir).use { s -> s.filter { it.fileName.toString().startsWith("ledger.json.unreadable-") }.count() })
    }

    @Test
    fun conflictArchivesTheLocalBytesAndWritesTheServerCopy() {
        server.route("GET", "/openapi.json") { exchange, _ ->
            json(exchange, 200, fixture("openapi-5.4.0.json"))
        }
        server.route("POST", "/api/sync/negotiate") { exchange, _ ->
            json(
                exchange,
                200,
                fixture("negotiate-download.json").replace(""""action": "download"""", """"action": "conflict""""),
            )
        }
        server.route("POST", "/api/saves") { exchange, _ ->
            json(exchange, 200, """{"id":50,"rom_id":1234,"file_name":"mario.srm"}""")
        }
        server.route("GET", "/api/saves/99/content") { exchange, _ ->
            bytes(exchange, 200, SERVER_SAVE.toByteArray())
        }
        server.route("POST", "/api/saves/99/downloaded") { exchange, _ ->
            json(exchange, 200, """{"id":99}""")
        }
        server.route("POST", "/api/sync/sessions/42/complete") { exchange, _ ->
            json(exchange, 200, fixture("sync-complete.json"))
        }
        val save = localSave("local")
        runClient(token = { "rmm_test" }) { client ->
            repeat(2) {
                Files.writeString(save.file, "local")
                val report = client.syncSaves(
                    deviceId = "3f1c2b9e-8a4d-4c7e-9f21-6d0b5a7e1c34",
                    saves = listOf(save),
                    romIds = listOf(1234),
                    emulators = listOf("azahar"),
                    destination = { save.file },
                )
                assertEquals(1, report.keptBoth.size)
                assertEquals(50L, report.keptBoth.single().archivedSaveId)
                assertTrue(report.completedSession)
                assertEquals(SERVER_SAVE, Files.readString(save.file))
            }
        }
        assertEquals("local", Files.readString(dir.resolve(".kept").resolve("local.sav")))
        assertEquals(SERVER_SAVE, Files.readString(dir.resolve(".kept").resolve("remote.sav")))
        val uploads = server.recorded.filter { it.method == "POST" && it.path == "/api/saves" }
        assertEquals(2, uploads.size)
        val names = uploads.map { upload ->
            assertFalse(upload.query.orEmpty().contains("slot="))
            assertFalse(upload.query.orEmpty().contains("overwrite=true"))
            assertTrue(upload.query.orEmpty().contains("overwrite=false"))
            val uploaded = upload.body.toString(Charsets.ISO_8859_1)
            assertTrue(uploaded.contains("local"))
            val archivedName = Regex("""filename="([^"]+)"""").find(uploaded)!!.groupValues[1]
            assertTrue(archivedName.startsWith("mario ["))
            assertTrue(archivedName.endsWith("].srm"))
            assertFalse(archivedName == "mario.srm")
            archivedName
        }
        assertFalse(names[0] == names[1])
        val download = server.recorded.first { it.path == "/api/saves/99/content" }
        assertTrue(download.query.orEmpty().contains("optimistic=false"))
        val confirm = server.recorded.first { it.path == "/api/saves/99/downloaded" }
        assertTrue(confirm.body.toString(Charsets.UTF_8).contains(md5Hex(SERVER_SAVE.toByteArray())))
        val complete = server.recorded.first { it.path == "/api/sync/sessions/42/complete" }
        assertFalse(complete.body.toString(Charsets.UTF_8).contains("play_sessions"))
    }

    @Test
    fun aDownloadOverUnsyncedProgressKeepsBoth() {
        syncRoutes(fixture("negotiate-download.json"))
        server.route("POST", "/api/saves") { exchange, _ ->
            json(exchange, 200, """{"id":50,"rom_id":1234,"file_name":"mario.srm"}""")
        }
        server.route("GET", "/api/saves/99/content") { exchange, _ ->
            bytes(exchange, 200, SERVER_SAVE.toByteArray())
        }
        val save = localSave("local")
        val ledger = SaveLedger(dir.resolve("ledger.json"))
        runClient(token = { "rmm_test" }) { client ->
            val report = client.syncSaves("device-1", listOf(save), destination = { save.file }, ledger = ledger)
            assertEquals(50L, report.keptBoth.single().archivedSaveId)
        }
        assertEquals(SERVER_SAVE, Files.readString(save.file))
        val upload = server.recorded.single { it.path == "/api/saves" }
        assertFalse(upload.query.orEmpty().contains("slot="))
        assertTrue(upload.body.toString(Charsets.ISO_8859_1).contains("local"))
        assertEquals(listOf("local"), trashed())
        assertEquals(md5Hex(SERVER_SAVE.toByteArray()), ledger.slot("autosave")!!.syncedHash)
        assertEquals(md5Hex("local".toByteArray()), ledger.slot("autosave")!!.archivedHash)
    }

    @Test
    fun aDownloadOverASyncedSaveReplacesItAndKeepsTheOldCopyInTrash() {
        syncRoutes(fixture("negotiate-download.json"))
        server.route("GET", "/api/saves/99/content") { exchange, _ ->
            bytes(exchange, 200, SERVER_SAVE.toByteArray())
        }
        val save = localSave("local")
        val ledger = SaveLedger(dir.resolve("ledger.json"))
        ledger.markSynced("autosave", md5Hex("local".toByteArray()), "azahar")
        runClient(token = { "rmm_test" }) { client ->
            val report = client.syncSaves("device-1", listOf(save), destination = { save.file }, ledger = ledger)
            assertTrue(report.keptBoth.isEmpty())
            assertEquals(listOf(save.file), report.downloaded)
        }
        assertEquals(SERVER_SAVE, Files.readString(save.file))
        assertFalse(server.recorded.any { it.path == "/api/saves" })
        assertEquals(listOf("local"), trashed())
        val confirm = server.recorded.single { it.path == "/api/saves/99/downloaded" }
        assertTrue(confirm.body.toString(Charsets.UTF_8).contains(md5Hex(SERVER_SAVE.toByteArray())))
    }

    @Test
    fun aZipSaveIsCheckedByRommsHashOfItsFilesWhateverItIsNamed() {
        // Foldcade keeps every slot as `<slot>.sav`, and a 3DS save there is a zip.
        val zip = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { zip ->
                zip.putNextEntry(ZipEntry("data/00000001/00.SAV"))
                zip.write(SERVER_SAVE.toByteArray())
                zip.closeEntry()
            }
        }.toByteArray()
        val serverHash = rommSaveHash(zip)!!
        assertNotEquals(md5Hex(zip), serverHash)
        syncRoutes(operation("download", saveId = 99, serverHash = serverHash))
        server.route("GET", "/api/saves/99/content") { exchange, _ ->
            bytes(exchange, 200, zip)
        }
        val save = localSave("local")
        val ledger = SaveLedger(dir.resolve("ledger.json"))
        ledger.markSynced("autosave", md5Hex("local".toByteArray()), "azahar")
        runClient(token = { "rmm_test" }) { client ->
            val report = client.syncSaves("device-1", listOf(save), destination = { save.file }, ledger = ledger)
            assertEquals(listOf(save.file), report.downloaded)
        }
        assertArrayEquals(zip, Files.readAllBytes(save.file))
        assertEquals(md5Hex(zip), ledger.slot("autosave")!!.syncedHash)
        val confirm = server.recorded.single { it.path == "/api/saves/99/downloaded" }
        assertTrue(confirm.body.toString(Charsets.UTF_8).contains(serverHash))
    }

    @Test
    fun aSyncCutShortWritesNothingWhenItsDownloadArrivesLate() {
        // A launch stopped waiting (Play now, or its time limit) while RomM was still sending a newer save.
        val serverSave = "newer from another device".toByteArray()
        syncRoutes(operation("download", saveId = 99, serverHash = rommSaveHash(serverSave)))
        val asked = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        server.route("GET", "/api/saves/99/content") { exchange, _ ->
            asked.countDown()
            release.await(10, java.util.concurrent.TimeUnit.SECONDS)
            bytes(exchange, 200, serverSave)
        }
        val save = localSave("local")
        val ledger = SaveLedger(dir.resolve("ledger.json"))
        ledger.markSynced("autosave", md5Hex("local".toByteArray()), "azahar")
        val ledgerBefore = Files.readAllBytes(dir.resolve("ledger.json"))
        val fence = SaveApplyFence()
        runClient(token = { "rmm_test" }) { client ->
            val sync = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO + fence).async {
                runCatching { client.syncSaves("device-1", listOf(save), destination = { save.file }, ledger = ledger) }
            }
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { assertTrue(asked.await(10, java.util.concurrent.TimeUnit.SECONDS)) }
            // The launch moves on: the fence closes before it places the saves on the device. The sync is not cancelled
            // here, as a connect stuck past cancellation would not be, so only the fence stands between it and the files.
            fence.close()
            release.countDown()
            val outcome = sync.await()
            assertTrue(outcome.exceptionOrNull() is kotlinx.coroutines.CancellationException)
        }
        assertEquals("local", Files.readString(save.file))
        assertArrayEquals(ledgerBefore, Files.readAllBytes(dir.resolve("ledger.json")))
        // The copy to trash before a replace may already have run; it only ever keeps the local bytes.
        assertTrue(trashed().all { it == "local" })
        assertTrue(server.recorded.none { it.path == "/api/saves/99/downloaded" })
    }

    /** A cut after [changes] local changes, at whatever point in a sync that lands. */
    private fun cutAfter(changes: Int): SaveApplyFence {
        var seen = 0
        return SaveApplyFence { fence -> if (++seen >= changes) fence.close() }
    }

    @Test
    fun aDownloadCutAtAnyChangeLeavesTheSlotAndLedgerAgreeing() {
        val serverSave = "newer from another device".toByteArray()
        for (cut in 1..4) {
            server.recorded.clear()
            syncRoutes(operation("download", saveId = 99, serverHash = rommSaveHash(serverSave)))
            server.route("GET", "/api/saves/99/content") { exchange, _ -> bytes(exchange, 200, serverSave) }
            val save = localSave("local")
            Files.deleteIfExists(dir.resolve("ledger.json"))
            val ledger = SaveLedger(dir.resolve("ledger.json"))
            ledger.markSynced("autosave", md5Hex("local".toByteArray()), "azahar")
            runClient(token = { "rmm_test" }) { client ->
                runCatching {
                    withContext(cutAfter(cut)) {
                        client.syncSaves("device-1", listOf(save), destination = { save.file }, ledger = ledger)
                    }
                }
            }
            // Whatever the slot holds, the ledger says it is what was last agreed with RomM.
            val held = Files.readAllBytes(save.file)
            assertEquals("cut after $cut", md5Hex(held), SaveLedger(dir.resolve("ledger.json")).slot("autosave")!!.syncedHash)
        }
    }

    @Test
    fun aKeepBothCutAtAnyChangeNeverLeavesCopiesWithoutTheirConflict() {
        for (cut in 1..6) {
            server.recorded.clear()
            server.route("GET", "/openapi.json") { exchange, _ -> json(exchange, 200, fixture("openapi-5.4.0.json")) }
            server.route("POST", "/api/sync/negotiate") { exchange, _ ->
                json(exchange, 200, fixture("negotiate-download.json").replace(""""action": "download"""", """"action": "conflict""""))
            }
            server.route("POST", "/api/saves") { exchange, _ -> json(exchange, 200, """{"id":50,"rom_id":1234,"file_name":"mario.srm"}""") }
            server.route("GET", "/api/saves/99/content") { exchange, _ -> bytes(exchange, 200, SERVER_SAVE.toByteArray()) }
            server.route("POST", "/api/saves/99/downloaded") { exchange, _ -> json(exchange, 200, """{"id":99}""") }
            server.route("POST", "/api/sync/sessions/42/complete") { exchange, _ -> json(exchange, 200, fixture("sync-complete.json")) }
            dir.resolve(".kept").toFile().deleteRecursively()
            val save = localSave("local")
            val recorded = mutableListOf<KeptBoth>()
            runClient(token = { "rmm_test" }) { client ->
                runCatching {
                    withContext(cutAfter(cut)) {
                        client.syncSaves(
                            deviceId = "3f1c2b9e-8a4d-4c7e-9f21-6d0b5a7e1c34", saves = listOf(save), romIds = listOf(1234),
                            emulators = listOf("azahar"), destination = { save.file }, keptBoth = { recorded += it },
                        )
                    }
                }
            }
            // Either the device save is still in the slot, or RomM's is and the choice between them is recorded.
            if (Files.readString(save.file) == SERVER_SAVE) {
                val kept = recorded.single()
                assertEquals("cut after $cut", "local", Files.readString(kept.localCopy!!))
                assertEquals("cut after $cut", SERVER_SAVE, Files.readString(kept.remoteCopy!!))
            } else {
                assertEquals("cut after $cut", "local", Files.readString(save.file))
                assertTrue("cut after $cut", recorded.isEmpty())
            }
        }
    }

    @Test
    fun aKeepBothCutWhileRommSendsItNeverReplacesAnEarlierConflictsCopies() {
        // An earlier conflict the player has not chosen yet: its two copies sit in .kept.
        val keptDir = dir.resolve(".kept")
        keptDir.toFile().deleteRecursively()
        Files.createDirectories(keptDir)
        Files.writeString(keptDir.resolve("local.sav"), "earlier local")
        Files.writeString(keptDir.resolve("remote.sav"), "earlier remote")
        server.route("GET", "/openapi.json") { exchange, _ -> json(exchange, 200, fixture("openapi-5.4.0.json")) }
        server.route("POST", "/api/sync/negotiate") { exchange, _ ->
            json(exchange, 200, fixture("negotiate-download.json").replace(""""action": "download"""", """"action": "conflict""""))
        }
        server.route("POST", "/api/saves") { exchange, _ -> json(exchange, 200, """{"id":50,"rom_id":1234,"file_name":"mario.srm"}""") }
        val fence = SaveApplyFence()
        // Play now, or the 10 s cap, lands while RomM is still sending the server copy: it then arrives in full.
        server.route("GET", "/api/saves/99/content") { exchange, _ ->
            fence.close()
            bytes(exchange, 200, SERVER_SAVE.toByteArray())
        }
        val save = localSave("local")
        val recorded = mutableListOf<KeptBoth>()
        runClient(token = { "rmm_test" }) { client ->
            val outcome = runCatching {
                withContext(fence) {
                    client.syncSaves(
                        deviceId = "3f1c2b9e-8a4d-4c7e-9f21-6d0b5a7e1c34", saves = listOf(save), romIds = listOf(1234),
                        emulators = listOf("azahar"), destination = { save.file }, keptBoth = { recorded += it },
                    )
                }
            }
            assertTrue(outcome.exceptionOrNull() is kotlinx.coroutines.CancellationException)
        }
        assertEquals("local", Files.readString(save.file))
        assertTrue(recorded.isEmpty())
        // The earlier choice still matches its files.
        assertEquals("earlier remote", Files.readString(keptDir.resolve("remote.sav")))
        assertEquals("earlier local", Files.readString(keptDir.resolve("local.sav")))
    }

    private fun conflictRoutes(onContent: () -> Unit = {}) {
        server.route("GET", "/openapi.json") { exchange, _ -> json(exchange, 200, fixture("openapi-5.4.0.json")) }
        server.route("POST", "/api/sync/negotiate") { exchange, _ ->
            json(exchange, 200, fixture("negotiate-download.json").replace(""""action": "download"""", """"action": "conflict""""))
        }
        server.route("POST", "/api/saves") { exchange, _ -> json(exchange, 200, """{"id":50,"rom_id":1234,"file_name":"mario.srm"}""") }
        server.route("GET", "/api/saves/99/content") { exchange, _ ->
            onContent()
            bytes(exchange, 200, SERVER_SAVE.toByteArray())
        }
        server.route("POST", "/api/saves/99/downloaded") { exchange, _ -> json(exchange, 200, """{"id":99}""") }
        server.route("POST", "/api/sync/sessions/42/complete") { exchange, _ -> json(exchange, 200, fixture("sync-complete.json")) }
    }

    @Test
    fun aKeepBothThatFailsAfterTheReplaceStillKeepsTheDevicesSave() {
        // The ledger cannot be written once RomM's copy is in the slot. Nothing puts the slot back,
        // so this device's save must already be beside it.
        val ledgerFile = dir.resolve("ledger.json")
        val ledger = SaveLedger(ledgerFile)
        ledger.markSynced("autosave", md5Hex("synced before".toByteArray()), "azahar")
        conflictRoutes(onContent = {
            Files.delete(ledgerFile)
            Files.createDirectories(ledgerFile.resolve("in-the-way"))
        })
        dir.resolve(".kept").toFile().deleteRecursively()
        val save = localSave("local")
        val recorded = mutableListOf<KeptBoth>()
        runClient(token = { "rmm_test" }) { client ->
            runCatching {
                client.syncSaves(
                    deviceId = "3f1c2b9e-8a4d-4c7e-9f21-6d0b5a7e1c34", saves = listOf(save), romIds = listOf(1234),
                    emulators = listOf("azahar"), destination = { save.file }, ledger = ledger, keptBoth = { recorded += it },
                )
            }
        }
        // The ledger write failed after the replace, so no conflict was recorded; the copies are what is left.
        assertTrue(recorded.isEmpty())
        assertEquals(SERVER_SAVE, Files.readString(save.file))
        assertEquals("local", Files.readString(dir.resolve(".kept").resolve("local.sav")))
        assertEquals(SERVER_SAVE, Files.readString(dir.resolve(".kept").resolve("remote.sav")))
        Files.list(dir.resolve(".kept")).use { files -> assertTrue(files.noneMatch { it.fileName.toString().endsWith(".pending") }) }
    }

    @Test
    fun aKeepBothThatCannotKeepItsCopiesLeavesTheSlotAndRecordsNothing() {
        // `.kept` is a file, so no copy can be written beside the slot.
        dir.resolve(".kept").toFile().deleteRecursively()
        Files.writeString(dir.resolve(".kept"), "in the way")
        conflictRoutes()
        val save = localSave("local")
        val recorded = mutableListOf<KeptBoth>()
        runClient(token = { "rmm_test" }) { client ->
            runCatching {
                client.syncSaves(
                    deviceId = "3f1c2b9e-8a4d-4c7e-9f21-6d0b5a7e1c34", saves = listOf(save), romIds = listOf(1234),
                    emulators = listOf("azahar"), destination = { save.file }, keptBoth = { recorded += it },
                )
            }
        }
        assertEquals("local", Files.readString(save.file))
        assertTrue(recorded.isEmpty())
        assertTrue(server.recorded.none { it.path == "/api/saves/99/downloaded" })
        Files.delete(dir.resolve(".kept"))
    }

    @Test
    fun theFencedReplaceIsOnlyTheRenameAndItsRecords() {
        // A cut waits only for the step already inside the fence. Hashing runs before it.
        val serverSave = "newer from another device".toByteArray()
        syncRoutes(operation("download", saveId = 99, serverHash = rommSaveHash(serverSave)))
        server.route("GET", "/api/saves/99/content") { exchange, _ -> bytes(exchange, 200, serverSave) }
        val save = localSave("local")
        val ledger = SaveLedger(dir.resolve("ledger.json"))
        ledger.markSynced("autosave", md5Hex("local".toByteArray()), "azahar")
        runClient(token = { "rmm_test" }) { client ->
            client.downloadSave(99, "device-1", null, save.file, rommSaveHash(serverSave)) { placed, md5 ->
                // Inside the fenced step: the hash was taken from the checked partial before it.
                assertEquals(md5Hex(serverSave), md5)
                assertArrayEquals(serverSave, Files.readAllBytes(placed))
            }
        }
    }

    @Test
    fun aReplaceStaysMarkedWhenARecordAfterItFails() = runBlocking {
        val fence = SaveApplyFence()
        withContext(fence) {
            runCatching {
                guardedSaveReplace { markReplaced ->
                    markReplaced()
                    error("the ledger could not be written")
                }
            }
        }
        assertTrue(fence.replacedSave)
        // A change that never reached the slot leaves the mark off.
        val untouched = SaveApplyFence()
        withContext(untouched) { runCatching { guardedSaveReplace<Unit> { error("the move failed") } } }
        assertFalse(untouched.replacedSave)
    }

    @Test
    fun aServerDeleteCutAfterItLandsTakesTheLedgerEntryWithIt() {
        syncRoutes(operation("delete", saveId = null, serverHash = null))
        val save = localSave("progress")
        val ledger = SaveLedger(dir.resolve("ledger.json"))
        ledger.markSynced("autosave", md5Hex("progress".toByteArray()), "azahar")
        runClient(token = { "rmm_test" }) { client ->
            runCatching {
                withContext(cutAfter(1)) {
                    client.syncSaves("device-1", listOf(save), destination = { save.file }, ledger = ledger)
                }
            }
        }
        assertFalse(Files.exists(save.file))
        assertNull(SaveLedger(dir.resolve("ledger.json")).slot("autosave"))
    }

    @Test
    fun aSyncWhoseFenceStaysOpenStillDownloads() {
        val serverSave = "newer from another device".toByteArray()
        syncRoutes(operation("download", saveId = 99, serverHash = rommSaveHash(serverSave)))
        server.route("GET", "/api/saves/99/content") { exchange, _ -> bytes(exchange, 200, serverSave) }
        val save = localSave("local")
        val ledger = SaveLedger(dir.resolve("ledger.json"))
        ledger.markSynced("autosave", md5Hex("local".toByteArray()), "azahar")
        runClient(token = { "rmm_test" }) { client ->
            kotlinx.coroutines.withContext(SaveApplyFence()) {
                client.syncSaves("device-1", listOf(save), destination = { save.file }, ledger = ledger)
            }
        }
        assertArrayEquals(serverSave, Files.readAllBytes(save.file))
    }

    @Test
    fun aDownloadThatDoesNotMatchItsHashLeavesTheSaveAlone() {
        syncRoutes(fixture("negotiate-download.json"))
        server.route("GET", "/api/saves/99/content") { exchange, _ ->
            bytes(exchange, 200, "torn".toByteArray())
        }
        val save = localSave("local")
        val ledger = SaveLedger(dir.resolve("ledger.json"))
        ledger.markSynced("autosave", md5Hex("local".toByteArray()), "azahar")
        runClient(token = { "rmm_test" }) { client ->
            val report = client.syncSaves("device-1", listOf(save), destination = { save.file }, ledger = ledger)
            assertTrue(report.downloaded.isEmpty())
            assertEquals(1, report.failed.size)
        }
        assertEquals("local", Files.readString(save.file))
        assertFalse(Files.exists(dir.resolve("mario.srm.partial")))
        assertFalse(server.recorded.any { it.path == "/api/saves/99/downloaded" })
        assertEquals(md5Hex("local".toByteArray()), ledger.slot("autosave")!!.syncedHash)
    }

    @Test
    fun aNoOpThatWouldLeaveNewerLocalBytesBehindUploadsThem() {
        syncRoutes(operation("no_op", saveId = 99, serverHash = md5Hex("older".toByteArray())))
        server.route("POST", "/api/saves") { exchange, _ ->
            json(exchange, 200, """{"id":51,"rom_id":1234,"file_name":"mario.srm"}""")
        }
        val save = localSave("local")
        val ledger = SaveLedger(dir.resolve("ledger.json"))
        ledger.markSynced("autosave", md5Hex("older".toByteArray()), "azahar")
        runClient(token = { "rmm_test" }) { client ->
            val report = client.syncSaves("device-1", listOf(save), destination = { save.file }, ledger = ledger)
            assertEquals(listOf(51L), report.uploadedSaveIds)
        }
        assertTrue(server.recorded.single { it.path == "/api/saves" }.query.orEmpty().contains("slot=autosave"))
        assertEquals(md5Hex("local".toByteArray()), ledger.slot("autosave")!!.syncedHash)
    }

    @Test
    fun aMatchingNoOpRecordsTheSlotAsSynced() {
        syncRoutes(operation("no_op", saveId = 99, serverHash = md5Hex("local".toByteArray())))
        val save = localSave("local")
        val ledger = SaveLedger(dir.resolve("ledger.json"))
        runClient(token = { "rmm_test" }) { client ->
            client.syncSaves("device-1", listOf(save), destination = { save.file }, ledger = ledger)
        }
        assertFalse(server.recorded.any { it.path == "/api/saves" })
        assertEquals(md5Hex("local".toByteArray()), ledger.slot("autosave")!!.syncedHash)
    }

    @Test
    fun anUnreachableUploadStaysUnsyncedForTheNextNegotiate() {
        syncRoutes(operation("upload", saveId = null, serverHash = null))
        server.route("POST", "/api/saves") { exchange, _ ->
            exchange.close()
        }
        val save = localSave("local")
        val ledger = SaveLedger(dir.resolve("ledger.json"))
        runClient(token = { "rmm_test" }) { client ->
            val report = client.syncSaves("device-1", listOf(save), destination = { save.file }, ledger = ledger)
            assertEquals(listOf("mario.srm"), report.queued)
            assertTrue(report.uploadedSaveIds.isEmpty())
        }
        assertNull(ledger.slot("autosave"))
        assertTrue(ledger.unsynced("autosave", md5Hex("local".toByteArray())))
        assertEquals("local", Files.readString(save.file))
    }

    @Test
    fun aRetriedConflictDoesNotArchiveTheSameBytesTwice() {
        syncRoutes(fixture("negotiate-download.json").replace(""""action": "download"""", """"action": "conflict""""))
        server.route("POST", "/api/saves") { exchange, _ ->
            json(exchange, 200, """{"id":50,"rom_id":1234,"file_name":"mario.srm"}""")
        }
        var downloads = 0
        server.route("GET", "/api/saves/99/content") { exchange, _ ->
            downloads += 1
            if (downloads <= 4) json(exchange, 503, """{"detail":"down"}""") else bytes(exchange, 200, SERVER_SAVE.toByteArray())
        }
        val save = localSave("local")
        val ledger = SaveLedger(dir.resolve("ledger.json"))
        runClient(token = { "rmm_test" }) { client ->
            val first = client.syncSaves("device-1", listOf(save), destination = { save.file }, ledger = ledger)
            assertEquals(1, first.failed.size)
            assertEquals("local", Files.readString(save.file))
            val second = client.syncSaves("device-1", listOf(save), destination = { save.file }, ledger = ledger)
            assertNull(second.keptBoth.single().archivedSaveId)
        }
        assertEquals(1, server.recorded.count { it.path == "/api/saves" })
        assertEquals(SERVER_SAVE, Files.readString(save.file))
    }

    @Test
    fun theTrashKeepsOnlyTheNewestCopies() {
        val file = dir.resolve("slot/sav.sav")
        Files.createDirectories(file.parent)
        repeat(SAVE_TRASH_KEEP + 3) { index ->
            Files.writeString(file, "v$index")
            copySaveToTrash(file)
            Thread.sleep(2)
        }
        val kept = Files.list(file.parent.resolve(TRASH_DIR)).use { it.toList() }
        assertEquals(SAVE_TRASH_KEEP, kept.size)
        assertTrue(kept.any { Files.readString(it) == "v${SAVE_TRASH_KEEP + 2}" })
        assertFalse(kept.any { Files.readString(it) == "v0" })
    }

    @Test
    fun aMovedSlotIsNotOverwritten() {
        server.route("GET", "/openapi.json") { exchange, _ ->
            json(exchange, 200, fixture("openapi-5.4.0.json"))
        }
        server.route("POST", "/api/sync/negotiate") { exchange, _ ->
            json(
                exchange,
                200,
                """
                {
                  "session_id": 42,
                  "operations": [{
                    "action": "upload",
                    "rom_id": 1234,
                    "save_id": null,
                    "file_name": "mario.srm",
                    "slot": "autosave",
                    "emulator": "azahar",
                    "reason": "client is newer"
                  }],
                  "total_upload": 1,
                  "total_download": 0,
                  "total_conflict": 0,
                  "total_no_op": 0,
                  "total_delete": 0
                }
                """.trimIndent(),
            )
        }
        server.route("POST", "/api/saves") { exchange, _ ->
            json(exchange, 409, """{"detail":"slot changed"}""")
        }
        server.route("POST", "/api/sync/sessions/42/complete") { exchange, _ ->
            json(exchange, 200, fixture("sync-complete.json"))
        }
        val save = localSave("local")
        runClient(token = { "rmm_test" }) { client ->
            val report = client.syncSaves(
                "device-1",
                listOf(save),
                romIds = listOf(1234),
                emulators = listOf("azahar"),
                destination = { save.file },
            )
            assertTrue(report.failed.single().contains("slot changed"))
            assertTrue(report.uploadedSaveIds.isEmpty())
        }
        assertEquals("local", Files.readString(save.file))
        assertEquals(1, server.recorded.count { it.path == "/api/saves" })
        assertFalse(server.recorded.any { it.query.orEmpty().contains("overwrite=true") })
    }

    @Test
    fun aMajorFiveResponseMissingTheTestedFieldsIsNotApplied() {
        server.route("GET", "/openapi.json") { exchange, _ ->
            json(exchange, 200, fixture("openapi-5.4.0.json"))
        }
        server.route("POST", "/api/sync/negotiate") { exchange, _ ->
            json(
                exchange,
                200,
                """{"session_id":1,"operations":[],"total_upload":0,"total_download":0,"total_conflict":0,"total_no_op":0}""",
            )
        }
        val save = localSave("local")
        runClient(token = { "rmm_test" }) { client ->
            val error = suspendCatching {
                client.syncSaves("device-1", listOf(save), destination = { save.file })
            }.exceptionOrNull()
            assertTrue(error is RommResponseException)
            assertTrue(error!!.message!!.contains("total_delete"))
        }
        assertEquals("local", Files.readString(save.file))
        assertFalse(server.recorded.any { it.path.contains("/complete") })
    }

    @Test
    fun anUnreadableOpenApiVersionDoesNotNegotiate() {
        server.route("GET", "/openapi.json") { exchange, _ ->
            json(exchange, 200, """{"openapi":"3.1.0","info":{"title":"RomM API"}}""")
        }
        val save = localSave("local")
        runClient(token = { "rmm_test" }) { client ->
            assertTrue(suspendCatching { client.negotiate("device-1", listOf(save)) }.exceptionOrNull() is RommProtocolUnreadable)
        }
        assertEquals(listOf("/openapi.json"), server.recorded.map { it.path })
    }

    @Test
    fun httpStatusesStayOnTheException() {
        var count = 0
        server.route("GET", "/api/heartbeat") { exchange, _ ->
            count += 1
            when (count) {
                1 -> json(exchange, 401, """{"detail":"unauthorized"}""")
                2 -> json(exchange, 404, """{"detail":"missing"}""")
                else -> json(exchange, 503, """{"detail":"down"}""")
            }
        }
        runClient { client ->
            val unauthorized = suspendCatching { client.heartbeat() }.exceptionOrNull()
            assertTrue(unauthorized is RommUnauthorized)
            assertEquals(401, (unauthorized as RommHttpException).status)
            val missing = suspendCatching { client.heartbeat() }.exceptionOrNull()
            assertTrue(missing is RommHttpException)
            assertFalse(missing is RommUnauthorized || missing is RommForbidden)
            assertEquals(404, (missing as RommHttpException).status)
            val down = suspendCatching { client.heartbeat() }.exceptionOrNull() as RommHttpException
            assertEquals(503, down.status)
        }
        server.route("GET", "/api/platforms") { exchange, _ ->
            json(exchange, 403, """{"detail":"forbidden"}""")
        }
        runClient(token = { "rmm_test" }) { client ->
            val forbidden = suspendCatching { client.platforms() }.exceptionOrNull()
            assertTrue(forbidden is RommForbidden)
            assertEquals(403, (forbidden as RommHttpException).status)
        }
    }

    @Test
    fun readTimeoutsAndBackoffRemainBounded() {
        val release = CountDownLatch(1)
        server.route("GET", "/api/platforms") { exchange, _ ->
            release.await(30, TimeUnit.SECONDS)
            exchange.close()
        }
        val started = System.nanoTime()
        try {
            val error = runClient(token = { "rmm_test" }, readTimeout = Duration.ofMillis(400)) { client ->
                suspendCatching { client.platforms() }.exceptionOrNull()
            }
            val elapsedMs = (System.nanoTime() - started) / 1_000_000
            assertTrue(error is RommUnavailable)
            assertTrue("timed out too slowly: ${elapsedMs}ms", elapsedMs < 12_000)
        } finally {
            release.countDown()
        }
    }

    @Test
    fun cancelStopsARomDownloadBeforeItIsFinalized() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        server.route("GET", "/api/roms/1234/content/slow.bin") { exchange, _ ->
            exchange.responseHeaders.add("Content-Type", "application/octet-stream")
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.write(byteArrayOf(1))
            exchange.responseBody.flush()
            started.countDown()
            release.await(30, TimeUnit.SECONDS)
            exchange.close()
        }
        val cache = dir.resolve("cache")
        val client = RommClient(server.origin, { "rmm_test" })
        try {
            runBlocking {
                val job = launch(Dispatchers.IO) {
                    client.downloadRom(1234, "slow.bin", cache)
                }
                assertTrue(withContext(Dispatchers.IO) { started.await(5, TimeUnit.SECONDS) })
                val cancelStarted = System.nanoTime()
                job.cancel()
                job.join()
                val cancelMs = (System.nanoTime() - cancelStarted) / 1_000_000
                assertTrue(job.isCancelled)
                assertTrue(
                    "download cancel took ${cancelMs}ms; the OkHttp call stayed open until the read timeout",
                    cancelMs < 2_000,
                )
            }
        } finally {
            release.countDown()
            client.close()
        }
        assertFalse(Files.exists(cache.resolve("roms/1234/slow.bin")))
    }

    @Test
    fun cancelDuringUploadDoesNotMarkTheSaveSyncedOrCompleteTheSession() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        server.route("GET", "/openapi.json") { exchange, _ ->
            json(exchange, 200, fixture("openapi-5.4.0.json"))
        }
        server.route("POST", "/api/sync/negotiate") { exchange, _ ->
            json(
                exchange,
                200,
                """
                {
                  "session_id": 42,
                  "operations": [{
                    "action": "upload",
                    "rom_id": 1234,
                    "save_id": null,
                    "file_name": "mario.srm",
                    "slot": "autosave",
                    "emulator": "azahar",
                    "reason": "client is newer"
                  }],
                  "total_upload": 1,
                  "total_download": 0,
                  "total_conflict": 0,
                  "total_no_op": 0,
                  "total_delete": 0
                }
                """.trimIndent(),
            )
        }
        server.route("POST", "/api/saves") { exchange, _ ->
            started.countDown()
            release.await(30, TimeUnit.SECONDS)
            exchange.close()
        }
        val save = localSave("local")
        val ledger = SaveLedger(dir.resolve("ledger.json"))
        val client = RommClient(server.origin, { "rmm_test" })
        try {
            runBlocking {
                val job = launch(Dispatchers.IO) {
                    client.syncSaves(
                        deviceId = "device-1",
                        saves = listOf(save),
                        romIds = listOf(1234),
                        emulators = listOf("azahar"),
                        destination = { save.file },
                        ledger = ledger,
                    )
                }
                assertTrue(withContext(Dispatchers.IO) { started.await(5, TimeUnit.SECONDS) })
                job.cancel()
                job.join()
                assertTrue(job.isCancelled)
            }
        } finally {
            release.countDown()
            client.close()
        }
        assertNull(ledger.slot("autosave"))
        assertFalse(server.recorded.any { it.path.contains("/complete") })
        assertEquals("local", Files.readString(save.file))
    }

    @Test
    fun normalizeOriginFoldsSchemeAndHostCase() {
        assertEquals("https://romm.example", RommClient.normalizeOrigin("HTTPS://Romm.Example"))
        assertEquals("http://192.168.1.20:8080", RommClient.normalizeOrigin("HTTP://192.168.1.20:8080/api"))
        assertEquals("http://romm.local/Games", RommClient.normalizeOrigin("http://Romm.Local/Games/"))
        assertEquals("https://romm.example", RommClient.normalizeOrigin("HTTPS://Romm.Example/API"))
        assertEquals("http://romm.local/Games", RommClient.normalizeOrigin("http://romm.local/Games/Api"))
        assertEquals("http://[::1]", RommClient.normalizeOrigin("HTTP://[::1]/api"))
        val userinfo = runCatching { RommClient.normalizeOrigin("HTTP://User:s3cret-token@Romm.Example/API") }
        val userinfoError = userinfo.exceptionOrNull()
        assertTrue(userinfoError is IllegalArgumentException)
        assertTrue(userinfoError?.message?.contains("password") == true)
        assertFalse(userinfoError?.message?.contains("s3cret-token") == true)
        assertEquals(null, normalizeSetupOrigin("http://User:s3cret-token@romm.example"))
        assertEquals(null, normalizeSetupOrigin("http://User:s3cret-token@192.168.1.20"))
        val rejected = runCatching { RommClient.normalizeOrigin("FTP://romm.example") }
        assertTrue(rejected.exceptionOrNull() is IllegalArgumentException)
        assertEquals(
            "http://192.168.1.20",
            normalizeSetupOrigin("  HTTP://192.168.1.20/api/  "),
        )
        assertEquals(null, normalizeSetupOrigin("  HTTP://Romm.Example/api/  "))
    }

    @Test
    fun cleartextHttpIsOnlyALanAddress() {
        assertEquals("http://10.1.2.3", RommClient.normalizeOrigin("http://10.1.2.3"))
        assertEquals("http://127.0.0.1", RommClient.normalizeOrigin("http://127.0.0.1"))
        assertEquals("http://172.16.0.1", RommClient.normalizeOrigin("http://172.16.0.1"))
        assertEquals("http://172.31.255.255", RommClient.normalizeOrigin("http://172.31.255.255"))
        assertEquals("http://169.254.1.1", RommClient.normalizeOrigin("http://169.254.1.1"))
        assertEquals("http://nas.home.arpa", RommClient.normalizeOrigin("http://NAS.Home.Arpa"))
        assertEquals("http://printer.localhost", RommClient.normalizeOrigin("http://printer.localhost"))
        assertEquals("http://[fe80::1]", RommClient.normalizeOrigin("http://[fe80::1]"))
        assertEquals("http://[fd00::1]", RommClient.normalizeOrigin("http://[FD00::1]"))
        assertEquals("http://[::ffff:192.168.1.20]", RommClient.normalizeOrigin("http://[::ffff:192.168.1.20]"))
        assertEquals("http://100.64.0.1:8080", RommClient.normalizeOrigin("http://100.64.0.1:8080"))
        assertEquals("http://100.127.255.255", RommClient.normalizeOrigin("http://100.127.255.255"))
        assertEquals("http://nas.tail1234.ts.net", RommClient.normalizeOrigin("http://NAS.tail1234.ts.net"))
        assertEquals("http://[fd7a:115c:a1e0::1]", RommClient.normalizeOrigin("http://[fd7a:115c:a1e0::1]"))
        listOf(
            "http://romm.example",
            "http://8.8.8.8",
            "http://172.15.0.1",
            "http://172.32.0.1",
            "http://[2001:db8::1]",
            "http://evil.local.example",
            "http://100.63.255.255",
            "http://100.128.0.1",
            "http://ts.net",
            "http://nas.ts.net.example",
        ).forEach { raw ->
            val failed = runCatching { RommClient.normalizeOrigin(raw) }.exceptionOrNull()
            assertTrue(raw, failed is IllegalArgumentException)
            assertTrue(failed?.message?.contains("LAN") == true)
            assertEquals(null, normalizeSetupOrigin(raw))
            assertEquals(CLEARTEXT_LAN_ONLY, cleartextCredentialWarning(raw))
        }
        assertEquals(CLEARTEXT_CREDENTIAL_WARNING, cleartextCredentialWarning("http://User:s3cret-token@192.168.1.20"))
        assertFalse(
            cleartextCredentialWarning("http://User:s3cret-token@romm.example").orEmpty().contains("s3cret"),
        )
        assertFalse(httpCleartextAllowed("http://romm.example", "http://romm.example/api/heartbeat"))
        assertTrue(httpCleartextAllowed("http://nas.local", "http://nas.local/api/heartbeat"))
    }

    @Test
    fun cleartextGuardRejectsAnotherHttpHostAndStillHintsHttps() {
        assertTrue(httpCleartextAllowed("http://192.168.1.20:8080", "http://192.168.1.20:8080/api/heartbeat"))
        assertTrue(httpCleartextAllowed("http://192.168.1.20", "http://192.168.1.20:80/api/heartbeat"))
        assertFalse(httpCleartextAllowed("http://192.168.1.20:8080", "http://evil.example/api/heartbeat"))
        assertFalse(httpCleartextAllowed("http://192.168.1.20:8080", "http://192.168.1.20:9090/api/heartbeat"))
        assertTrue(httpCleartextAllowed("http://192.168.1.20:8080", "https://192.168.1.20/api/heartbeat"))
        assertFalse(sameSchemeRedirectLeavesOrigin("https://romm.example", "https://romm.example/api/roms"))
        assertFalse(sameSchemeRedirectLeavesOrigin("https://romm.example", "https://romm.example:443/api/roms"))
        assertTrue(sameSchemeRedirectLeavesOrigin("https://romm.example", "https://evil.example/api/roms"))
        assertTrue(sameSchemeRedirectLeavesOrigin("https://romm.example", "https://romm.example:8443/api/roms"))
        assertFalse(sameSchemeRedirectLeavesOrigin("http://romm.example", "https://evil.example/api/roms"))
        assertFalse(sameSchemeRedirectLeavesOrigin("https://romm.example", "http://evil.example/api/roms"))

        server.route("GET", "/api/heartbeat") { exchange, _ ->
            exchange.responseHeaders.add("Location", "http://127.0.0.1:9/api/heartbeat")
            exchange.sendResponseHeaders(302, -1)
            exchange.responseBody.close()
        }
        val rejected = runCatching { runClient { it.heartbeat() } }.exceptionOrNull()
        assertTrue(rejected is RommUnavailable)
        assertTrue(rejected?.message?.contains("Cleartext") == true)

        server.route("GET", "/api/heartbeat") { exchange, _ ->
            exchange.responseHeaders.add("Location", "https://romm.example/api/heartbeat")
            exchange.sendResponseHeaders(301, -1)
            exchange.responseBody.close()
        }
        runClient { client ->
            assertEquals(TRY_HTTPS_HINT, client.redirectHint())
        }
    }

    @Test
    fun bearerStaysOnTheConfiguredOrigin() {
        val other = MockRomm()
        try {
            other.route("GET", "/api/platforms") { exchange, _ ->
                json(exchange, 200, fixture("platforms.json"))
            }
            server.route("GET", "/api/platforms") { exchange, _ ->
                exchange.responseHeaders.add("Location", "${other.origin}/api/platforms")
                exchange.sendResponseHeaders(302, -1)
                exchange.responseBody.close()
            }
            val rejected = runCatching {
                runClient(token = { "rmm_secret" }) { it.platforms() }
            }.exceptionOrNull()
            assertTrue(rejected is RommUnavailable)
            assertTrue(rejected?.message?.contains("Cleartext") == true)
            assertTrue(other.recorded.isEmpty())
            assertEquals("Bearer rmm_secret", header(server.recorded.single(), "Authorization"))
        } finally {
            other.close()
        }

        var hops = 0
        server.route("GET", "/api/roms") { exchange, _ ->
            hops += 1
            if (hops == 1) {
                exchange.responseHeaders.add("Location", "${server.origin}/api/roms?landed=1")
                exchange.sendResponseHeaders(302, -1)
                exchange.responseBody.close()
            } else {
                json(exchange, 200, fixture("roms.json"))
            }
        }
        runClient(token = { "rmm_secret" }) { client ->
            client.roms()
        }
        val followed = server.recorded.filter { it.path == "/api/roms" }
        assertTrue(followed.size >= 2)
        assertTrue(followed.all { header(it, "Authorization") == "Bearer rmm_secret" })
        assertTrue(followed.last().query.orEmpty().contains("landed=1"))
    }

    @Test
    fun confirmSignInStaysOpenOn401OrUnreachable() {
        server.route("GET", "/api/heartbeat") { exchange, _ ->
            json(exchange, 200, fixture("heartbeat-5.4.0.json"))
        }
        server.route("GET", "/api/platforms") { exchange, _ ->
            json(exchange, 401, """{"detail":"unauthorized"}""")
        }
        runClient(token = { "rmm_test" }) { client ->
            val denied = client.confirmSignIn()
            assertTrue(denied is RommSignInResult.StayOnForm)
            assertTrue(denied.hint!!.contains("rejected this token"))
        }
        val unreachable = runBlocking {
            RommClient(
                origin = "http://127.0.0.1:1",
                accessToken = { "rmm_test" },
                connectTimeout = Duration.ofMillis(400),
                readTimeout = Duration.ofMillis(400),
            ).use { it.confirmSignIn() }
        }
        assertTrue(unreachable is RommSignInResult.StayOnForm)
        assertTrue(unreachable.hint!!.contains("Could not reach RomM"))

        server.route("GET", "/api/platforms") { exchange, _ ->
            json(exchange, 200, "[]")
        }
        runClient(token = { "rmm_test" }) { client ->
            val accepted = client.confirmSignIn()
            assertTrue(accepted is RommSignInResult.Accepted)
        }
    }

    @Test
    fun logsAndToStringHideTheTokenAndHttpRedirectsHintHttps() {
        val logs = mutableListOf<String>()
        server.route("GET", "/api/platforms") { exchange, _ ->
            json(exchange, 200, "[]")
        }
        runClient(token = { "rmm_supersecret" }, httpLog = { logs += it }) { client ->
            client.platforms()
        }
        val text = logs.joinToString("\n")
        assertFalse(text.contains("rmm_supersecret"))
        assertTrue(text.contains("Authorization: ***"))
        assertEquals(
            "Authorization: ***\nBearer ***",
            redactSensitive("Authorization: Bearer rmm_supersecret\nBearer rmm_supersecret"),
        )

        val approved = DeviceTokenPoll.Approved(
            accessToken = "rmm_supersecret",
            deviceId = "device-1",
            scopes = listOf("roms.read"),
            expiresAt = null,
        )
        assertFalse(approved.toString().contains("rmm_supersecret"))
        assertTrue(approved.toString().contains("***"))
        val challenge = DeviceAuthChallenge(
            deviceCode = "device-secret",
            userCode = "ABCD-EFGH",
            verificationPath = "/auth/device",
            verificationPathComplete = "/auth/device?user_code=ABCD-EFGH",
            expiresInSeconds = 600,
            intervalSeconds = 5,
        )
        assertFalse(challenge.toString().contains("device-secret"))
        assertTrue(challenge.toString().contains("ABCD-EFGH"))

        server.route("GET", "/api/heartbeat") { exchange, _ ->
            exchange.responseHeaders.add("Location", "https://romm.example/api/heartbeat")
            exchange.sendResponseHeaders(301, -1)
            exchange.responseBody.close()
        }
        runClient { client ->
            assertEquals(TRY_HTTPS_HINT, client.redirectHint())
            assertEquals(CLEARTEXT_CREDENTIAL_WARNING, cleartextCredentialWarning(client.origin))
            assertEquals(CLEARTEXT_CREDENTIAL_WARNING, cleartextCredentialWarning("  HTTP://192.168.1.20:8080"))
            assertEquals(null, cleartextCredentialWarning("https://romm.example"))
            assertEquals(null, httpsRedirectHint(200, "https://romm.example"))
        }
        assertTrue(server.recorded.none { it.path == "/api/heartbeat" && it.headers.keys.any { name -> name.equals("Authorization", true) } })
    }

    private suspend fun <T> suspendCatching(block: suspend () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }

    @Test
    fun listsDevicesWithAuthenticatedGetAndAcceptsNullableNamesAndClients() {
        server.route("GET", "/api/devices") { exchange, _ -> json(exchange, 200, """[
            {"id":"thor","name":"AYN AYN Thor","client":"argosy","client_version":"1.0"},
            {"id":"deck","name":"Steam Deck","client":"foldcade"},
            {"id":"unknown","name":null,"client":null}
        ]""") }
        val devices = runClient(token = { "rmm_test" }) { it.devices() }
        assertEquals(listOf(
            RommDevice("thor", "AYN AYN Thor", "argosy"),
            RommDevice("deck", "Steam Deck", "foldcade"),
            RommDevice("unknown", null, null),
        ), devices)
        assertEquals("Bearer rmm_test", header(server.recorded.single(), "Authorization"))
    }

    @Test
    fun listsThe541SchemaAcrossAllSlotsWithNullableFieldsAndScreenshotMetadata() {
        server.route("GET", "/api/saves") { exchange, _ -> json(exchange, 200, """[
            {"id":17,"rom_id":3,"file_name":"save.zip","slot":"autosave","emulator":"azahar",
             "content_hash":"abc","updated_at":"2026-10-25T09:10:00+00:00","file_size_bytes":5736,
             "origin_device_id":"deck","device_syncs":[{"device_id":"deck","device_name":"Steam Deck","is_current":true}],
             "screenshot":{"id":9,"download_path":"/api/screenshots/9/content"}},
            {"id":18,"rom_id":3,"file_name":"archive.sav","slot":null,"emulator":null,"content_hash":null,
             "updated_at":"2026-10-24T09:10:00Z","file_size_bytes":12,"origin_device_id":null,"screenshot":null}
        ]""") }
        val saves = runClient(token = { "rmm_test" }) { it.listSaves(3, "device-1") }
        assertEquals(listOf("autosave", null), saves.map { it.slot })
        assertEquals("Steam Deck", saves.first().deviceSyncs.single().deviceName)
        assertEquals(9L, saves.first().screenshotId)
        assertNull(saves.last().contentHash)
        assertTrue(server.recorded.single().query!!.contains("rom_id=3"))
        assertTrue(server.recorded.single().query!!.contains("device_id=device-1"))
        assertEquals("Bearer rmm_test", header(server.recorded.single(), "Authorization"))
    }

    @Test
    fun deletingSendsOneIdAndTreatsAMissingSaveAsAlreadyGone() {
        val bodies = mutableListOf<String>()
        server.route("POST", "/api/saves/delete") { exchange, body ->
            val text = body.toString(Charsets.UTF_8)
            bodies += text
            if (text.contains("404")) json(exchange, 404, """{"detail":"Save with ID 404 not found"}""")
            else json(exchange, 200, text.substringAfter("[").substringBefore("]").let { "[$it]" })
        }
        runClient(token = { "rmm_test" }) { client ->
            assertTrue(client.deleteSave(17))
            assertFalse(client.deleteSave(404))
        }
        assertEquals(listOf("""{"saves":[17]}""", """{"saves":[404]}"""), bodies)
        assertTrue(server.recorded.all { it.method == "POST" && header(it, "Authorization") == "Bearer rmm_test" })
    }

    @Test
    fun aDeleteRomMDoesNotConfirmIsAFailureNotASuccess() {
        server.route("POST", "/api/saves/delete") { exchange, _ -> json(exchange, 200, "[18]") }
        val failed = runCatching { runClient(token = { "rmm_test" }) { it.deleteSave(17) } }.exceptionOrNull()
        assertTrue(failed.toString(), failed is RommResponseException)
        server.route("POST", "/api/saves/delete") { exchange, _ -> json(exchange, 500, "{}") }
        assertTrue(runCatching { runClient(token = { "rmm_test" }) { it.deleteSave(17) } }.exceptionOrNull() is RommException)
    }

    @Test
    fun onlyAnExplicitUploadOverwritesAndNeitherUploadRequestsAutocleanup() {
        server.route("POST", "/api/saves") { exchange, _ -> json(exchange, 200, """{"id":19}""") }
        runClient(token = { "rmm_test" }) { client ->
            client.uploadSave(3, "save.sav", "sav", "melonds", "device-1", null, md5Hex(byteArrayOf(1)), byteArrayOf(1))
            client.uploadSave(3, "save.sav", "sav", "melonds", "device-1", null, md5Hex(byteArrayOf(2)), byteArrayOf(2), overwrite = true)
        }
        assertTrue(server.recorded[0].query!!.contains("overwrite=false"))
        assertTrue(server.recorded[1].query!!.contains("overwrite=true"))
        assertTrue(server.recorded.all { it.method == "POST" && !it.query!!.contains("autocleanup") })
    }

    @Test
    fun selectionDownloadsVerifySizeAndDoNotMarkTheSourceSyncedOrOpenASession() {
        server.route("GET", "/api/saves/17/content") { exchange, _ -> bytes(exchange, 200, "choice".toByteArray()) }
        val destination = dir.resolve("selected.sav")
        Files.writeString(destination, "current")
        runClient(token = { "rmm_test" }) { client ->
            val failed = runCatching { client.downloadSave(17, "device-1", null, destination, md5Hex("choice".toByteArray()), 999) }.exceptionOrNull()
            assertTrue(failed is RommResponseException)
            assertEquals("current", Files.readString(destination))
            client.downloadSave(17, "device-1", null, destination, md5Hex("choice".toByteArray()), 6)
        }
        assertEquals("choice", Files.readString(destination))
        assertTrue(server.recorded.all { it.method == "GET" && it.query!!.contains("optimistic=false") && !it.query!!.contains("session_id") })
    }

    @Test
    fun saveScreenshotsUseTheProtectedContentPathAndReceiveTheToken() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)
        server.route("GET", "/api/screenshots/9/content") { exchange, _ -> bytes(exchange, 200, png) }
        runClient(token = { "rmm_test" }) { client -> assertArrayEquals(png, client.artwork("${server.origin}/api/screenshots/9/content")) }
        assertEquals("Bearer rmm_test", header(server.recorded.single(), "Authorization"))
    }

    @Test
    fun artworkLoadsFromTheOriginWithoutTheToken() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)
        server.route("GET", "/assets/romm/resources/roms/1/7/cover/big.png") { exchange, _ ->
            bytes(exchange, 200, png)
        }
        val loaded = runClient(token = { "rmm_should_not_be_sent" }) { client ->
            client.artwork("${server.origin}/assets/romm/resources/roms/1/7/cover/big.png")
        }
        assertTrue(png.contentEquals(loaded))
        val sent = server.recorded.single()
        assertNull(sent.headers.entries.firstOrNull { it.key.equals("Authorization", ignoreCase = true) })
    }

    @Test
    fun artworkOnAnotherOriginIsRefusedBeforeAnyRequest() {
        val refused = runClient { client ->
            runCatching { client.artwork("https://cdn.example/cover.jpg") }.exceptionOrNull()
        }
        assertTrue(refused is RommResponseException)
        assertTrue(server.recorded.isEmpty())
    }

    @Test
    fun artworkOverTheLimitIsRefused() {
        server.route("GET", "/assets/romm/resources/roms/1/7/cover/big.png") { exchange, _ ->
            bytes(exchange, 200, ByteArray(32))
        }
        val refused = runClient { client ->
            runCatching {
                client.artwork("${server.origin}/assets/romm/resources/roms/1/7/cover/big.png", maxBytes = 16)
            }.exceptionOrNull()
        }
        assertTrue(refused is RommResponseException)
    }

    private fun <T> runClient(
        origin: String = server.origin,
        token: () -> String? = { null },
        readTimeout: Duration = Duration.ofSeconds(30),
        httpLog: ((String) -> Unit)? = null,
        block: suspend (RommClient) -> T,
    ): T = runBlocking {
        RommClient(
            origin = origin,
            accessToken = token,
            readTimeout = readTimeout,
            writeTimeout = readTimeout,
            httpLog = httpLog,
        ).use { block(it) }
    }

    private fun syncRoutes(negotiate: String) {
        server.route("GET", "/openapi.json") { exchange, _ ->
            json(exchange, 200, fixture("openapi-5.4.0.json"))
        }
        server.route("POST", "/api/sync/negotiate") { exchange, _ ->
            json(exchange, 200, negotiate)
        }
        server.route("POST", "/api/saves/99/downloaded") { exchange, _ ->
            json(exchange, 200, """{"id":99}""")
        }
        server.route("POST", "/api/sync/sessions/42/complete") { exchange, _ ->
            json(exchange, 200, fixture("sync-complete.json"))
        }
    }

    private fun operation(action: String, saveId: Long?, serverHash: String?): String = """
        {
          "session_id": 42,
          "operations": [{
            "action": "$action",
            "rom_id": 1234,
            "save_id": ${saveId ?: "null"},
            "file_name": "mario.srm",
            "slot": "autosave",
            "emulator": "azahar",
            "reason": "test",
            "server_content_hash": ${serverHash?.let { "\"$it\"" } ?: "null"}
          }],
          "total_upload": 0,
          "total_download": 0,
          "total_conflict": 0,
          "total_no_op": 0,
          "total_delete": 0
        }
    """.trimIndent()

    private fun trashed(): List<String> {
        val trash = dir.resolve(TRASH_DIR)
        if (!Files.isDirectory(trash)) return emptyList()
        return Files.list(trash).use { stream -> stream.toList() }.map { Files.readString(it) }
    }

    private fun localSave(text: String): LocalSave {
        val file = dir.resolve("mario.srm")
        Files.writeString(file, text)
        return LocalSave(
            romId = 1234,
            fileName = "mario.srm",
            slot = "autosave",
            emulator = "azahar",
            updatedAt = Instant.parse("2026-04-18T09:42:01Z"),
            file = file,
        )
    }

    private fun fixture(name: String): String =
        javaClass.classLoader.getResource("fixtures/$name")!!.readText()

    private fun header(recorded: Recorded, name: String): String? =
        recorded.headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.firstOrNull()

    private fun header(exchange: com.sun.net.httpserver.HttpExchange): String? =
        exchange.requestHeaders.getFirst("Range")

    private fun indexOf(haystack: ByteArray, needle: ByteArray): Int {
        if (needle.isEmpty() || haystack.size < needle.size) return -1
        for (i in 0..haystack.size - needle.size) {
            var matched = true
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) {
                    matched = false
                    break
                }
            }
            if (matched) return i
        }
        return -1
    }
}

/** Bytes whose MD5 is the hash `negotiate-download.json` names. */
private const val SERVER_SAVE = "The quick brown fox jumps over the lazy dog."

private fun kotlinx.serialization.json.JsonObject.req(name: String): String =
    getValue(name).jsonPrimitive.content
