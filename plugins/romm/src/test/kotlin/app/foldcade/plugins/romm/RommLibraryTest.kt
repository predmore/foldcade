package app.foldcade.plugins.romm

import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.DeviceCodePoll
import app.foldcade.api.plugin.FirmwareOffer
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.Setup
import app.foldcade.api.plugin.GameActivity
import app.foldcade.api.plugin.GameQuery
import app.foldcade.api.plugin.RomFileHashes
import app.foldcade.api.plugin.RomFileIdentity
import app.foldcade.api.plugin.ArtworkRole
import app.foldcade.api.plugin.Artwork
import app.foldcade.api.plugin.LaunchRequest
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.api.plugin.Platform
import app.foldcade.api.plugin.Player
import app.foldcade.api.plugin.PlayerIntent
import app.foldcade.api.plugin.PluginException
import app.foldcade.api.plugin.SaveDeclaration
import app.foldcade.api.plugin.StartDisplay
import app.foldcade.api.plugin.SyncOutcome
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import app.foldcade.romm.DeviceAuthChallenge
import app.foldcade.romm.FirmwareSummary
import app.foldcade.romm.DeviceTokenPoll
import app.foldcade.romm.Heartbeat
import app.foldcade.romm.KeptBoth
import app.foldcade.romm.LocalSave
import app.foldcade.romm.RomProgress
import app.foldcade.romm.PlatformSummary
import app.foldcade.romm.RegisteredDevice
import app.foldcade.romm.RomFileSummary
import app.foldcade.romm.RomPage
import app.foldcade.romm.RomQuery
import app.foldcade.romm.RomSummary
import app.foldcade.romm.RommReadRetry
import app.foldcade.romm.RommConversionPending
import app.foldcade.romm.RommClient
import app.foldcade.romm.RommException
import app.foldcade.romm.RommForbidden
import app.foldcade.romm.RommHttpException
import app.foldcade.romm.RommUnauthorized
import app.foldcade.romm.RommProtocolMismatch
import app.foldcade.romm.RommUnauthenticated
import app.foldcade.romm.RommUnavailable
import app.foldcade.romm.RommUnsupportedServer
import app.foldcade.romm.RommUser
import app.foldcade.romm.RaAchievement
import app.foldcade.romm.RaGameProgress
import app.foldcade.romm.SaveSyncReport
import app.foldcade.romm.SaveLedger
import app.foldcade.romm.SyncOperation
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RommLibraryTest {
    @Test fun failedVerifiedBootRenameLeavesBothBatteriesWithTheOldRom() {
        val root = Files.createTempDirectory("battery-rename")
        try {
            val dir = Files.createDirectories(root.resolve("roms/11"))
            val boot = Files.writeString(dir.resolve("Game.gba"), "game")
            val next = Files.createDirectories(dir.resolve("f2")).resolve(boot.fileName)
            val spec = RomBytes("Game.gba", listOf(2), 4)
            val layouts = RomLayouts(root, 11, null)
            assertTrue(RommClient.adoptLocalRom(boot, 4, null))
            val saves = listOf("Game.sav", "Game.srm")
            for (name in saves) Files.writeString(dir.resolve(name), name)
            org.junit.Assert.assertThrows(java.nio.file.AtomicMoveNotSupportedException::class.java) {
                layouts.restore(next, spec) { from, to ->
                    throw java.nio.file.AtomicMoveNotSupportedException(from.toString(), to.toString(), "unsupported")
                }
            }
            assertEquals("game", Files.readString(boot))
            assertFalse(Files.exists(next))
            for (name in saves) {
                assertEquals(name, Files.readString(dir.resolve(name)))
                assertFalse(Files.exists(next.resolveSibling(name)))
            }
            layouts.restore(next, spec)
            assertEquals("game", Files.readString(next))
            for (name in saves) assertEquals(name, Files.readString(next.resolveSibling(name)))
        } finally { root.toFile().deleteRecursively() }
    }

    @Test fun failedSecondBatteryRenameReturnsTheFirstToItsOriginalFolder() {
        val root = Files.createTempDirectory("battery-rollback")
        try {
            val dir = Files.createDirectories(root.resolve("roms/11"))
            val boot = Files.writeString(dir.resolve("Game.gba"), "game")
            val next = Files.createDirectories(dir.resolve("f2")).resolve(boot.fileName)
            assertTrue(RommClient.adoptLocalRom(boot, 4, null))
            val saves = listOf("Game.sav", "Game.srm")
            for (name in saves) Files.writeString(dir.resolve(name), name)
            val failure = java.io.IOException("second rename failed")
            val thrown = org.junit.Assert.assertThrows(java.io.IOException::class.java) {
                RomLayouts(root, 11, null).restore(next, RomBytes("Game.gba", listOf(2), 4), moveBattery = { from, to ->
                    if (from.fileName.toString() == "Game.srm") {
                        assertEquals("Game.sav", Files.readString(next.resolveSibling("Game.sav")))
                        throw failure
                    }
                    Files.move(from, to)
                })
            }
            assertEquals(failure, thrown)
            assertEquals("game", Files.readString(next))
            for (name in saves) {
                assertEquals(name, Files.readString(dir.resolve(name)))
                assertFalse(Files.exists(next.resolveSibling(name)))
            }
        } finally { root.toFile().deleteRecursively() }
    }

    @Test fun verifiedBootMovesItsBatteryWithoutReplacingExistingSaves() {
        for (ext in listOf("sav", "srm")) for (occupied in listOf(false, true)) {
            val root = Files.createTempDirectory("battery-layout")
            try {
                val dir = Files.createDirectories(root.resolve("roms/11"))
                val boot = Files.writeString(dir.resolve("Game.v2.gba"), "game")
                val old = Files.writeString(dir.resolve("Game.v2.$ext"), "offline")
                assertTrue(RommClient.adoptLocalRom(boot, 4, null))
                val next = Files.createDirectories(dir.resolve("f2"))
                val battery = next.resolve(old.fileName)
                if (occupied) Files.writeString(battery, "current")
                RomLayouts(root, 11, null).restore(next.resolve(boot.fileName), RomBytes("Game.v2.gba", listOf(2), 4))
                assertEquals(if (occupied) "current" else "offline", Files.readString(battery))
                assertEquals(occupied, Files.exists(old))
                if (occupied) assertEquals("offline", Files.readString(old))
            } finally { root.toFile().deleteRecursively() }
        }
    }

    @Test fun aRescanFindsTheVerifiedGameBeforeLaunchAndMovesItWithoutDownloading() = runBlocking {
        val ops = ScriptedOps()
        val listed = rom("3ds", 3).copy(
            id = 66, hasSimpleSingleFile = false, hasNestedSingleFile = true,
            files = listOf(RomFileSummary(297, "Game.nup", 9)),
        )
        ops.onPlatforms = { listOf(platform(3, "3ds")) }
        ops.onRoms = { page(listed) }
        ops.onDownload = { _, _, _, _, _, _ -> error("The verified game is already on disk") }
        val harness = harness(ops)
        val root = harness.wiring.romRoot
        try {
            val dir = Files.createDirectories(root.resolve("roms/66"))
            val old = Files.writeString(dir.resolve("Game.nup"), "hello-rom")
            assertTrue(RommClient.adoptLocalRom(old, 9, null))
            val marker = Files.readString(dir.resolve("Game.nup.verified"))
            writeRomSpec(root, 66, RomBytes("Game.nup", emptyList(), 9))
            val stale = Files.createDirectories(dir.resolve("f297-303"))
            val partial = Files.writeString(stale.resolve("Game.nup.partial"), "hello")
            val validator = Files.writeString(stale.resolve("Game.nup.partial.validator"), "v1")
            val unrelated = Files.writeString(stale.resolve("notes"), "keep")
            val disabled = Files.writeString(Files.createDirectories(dir.resolve("disabled")).resolve("42"), "keep")
            assertTrue(RommClient.adoptLocalRom(disabled, 4, null))

            val game = harness.library.listGames("3ds", GameQuery()).games.single()
            assertEquals(Availability.Cached, game.availability)
            assertEquals(old, verifiedRom(root, 66, listed.bytes()))
            assertTrue(Files.exists(partial))
            val launch = harness.library.ensureLocal(game) as LaunchTarget.ContentUri
            val target = dir.resolve("f297/Game.nup")
            assertEquals(target, harness.wiring.contentUris.pathFor(launch.uri))
            assertEquals("hello-rom", Files.readString(target))
            assertEquals(marker, Files.readString(dir.resolve("f297/Game.nup.verified")))
            assertEquals(listed.bytes(), readRomSpec(root, 66))
            assertEquals(Availability.Cached, cacheAvailability(root, listed, verifyBytes = false))
            for (file in listOf(old, dir.resolve("Game.nup.verified"), partial, validator)) assertFalse(Files.exists(file))
            assertTrue(Files.exists(unrelated))
            assertTrue(Files.exists(disabled))

            // An earlier client already downloaded the game a second time.
            Files.writeString(old, "hello-rom")
            assertTrue(RommClient.adoptLocalRom(old, 9, null))
            harness.library.ensureLocal(game)
            assertFalse(Files.exists(old))
            assertFalse(Files.exists(dir.resolve("Game.nup.verified")))
            assertTrue(RommClient.isVerifiedRom(target, 9, null))
        } finally {
            harness.wiring.cacheRoot.toFile().deleteRecursively()
            harness.wiring.dataRoot.toFile().deleteRecursively()
        }
    }

    @Test fun aDifferentSizeHashOrRomAndUnfinishedDownloadsCannotSupplyAMissingFile() {
        val root = Files.createTempDirectory("rom-layout")
        try {
            val dir = Files.createDirectories(root.resolve("roms/66"))
            val old = Files.writeString(dir.resolve("Game.nup"), "game")
            assertTrue(RommClient.adoptLocalRom(old, 4, null))
            val spec = RomBytes("Game.nup", listOf(297), 4)
            assertNull(adoptCachedRom(root, 67, spec))
            assertNull(adoptCachedRom(root, 66, spec.copy(expectedSize = 5)))
            assertNull(adoptCachedRom(root, 66, spec.copy(expectedSize = null)))
            assertNull(adoptCachedRom(root, 66, spec.copy(md5 = "0".repeat(32))))
            val partial = Files.writeString(dir.resolve("Game.nup.partial"), "ga")
            assertNull(adoptCachedRom(root, 66, spec))
            Files.delete(partial)
            Files.delete(dir.resolve("Game.nup.verified"))
            assertNull(adoptCachedRom(root, 66, spec))
            assertTrue(Files.exists(old))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test fun cleanupRespectsOtherVersionsAndDoesNotFollowLinksToAnotherGame() {
        val root = Files.createTempDirectory("rom-layout")
        try {
            val first = RomFileSummary(1, "Game.nup", 4, category = "game", isTopLevel = true)
            val second = first.copy(id = 2, fileName = "Other.nup")
            val listed = rom("3ds", 3).copy(hasSimpleSingleFile = false, files = listOf(first, second))
            val dir = Files.createDirectories(root.resolve("roms/1234"))
            val active = Files.writeString(Files.createDirectories(dir.resolve("f1")).resolve("Game.nup"), "game")
            val other = Files.writeString(Files.createDirectories(dir.resolve("f2")).resolve("Other.nup"), "next")
            val foreign = Files.writeString(Files.createDirectories(root.resolve("roms/1235")).resolve("Game.nup"), "game")
            for (file in listOf(active, other, foreign)) assertTrue(RommClient.adoptLocalRom(file, 4, null))
            val resume = Files.writeString(other.resolveSibling("Pack.nsp.partial"), "d")
            Files.createSymbolicLink(dir.resolve("f3"), foreign.parent)
            val layouts = RomLayouts(root, listed.id, listed)
            layouts.prune(active, RomBytes("Game.nup", listOf(1), 4))
            for (file in listOf(active, other, foreign)) assertTrue(RommClient.isVerifiedRom(file, 4, null))
            assertTrue(Files.exists(resume))
            Files.delete(active)
            assertNull(layouts.earlier(active, 4, null))
        } finally {
            Files.walk(root).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach { Files.delete(it) } }
        }
    }

    @Test fun aRescanThatRenumbersVersionsNeverDeletesTheOtherVersion() {
        val root = Files.createTempDirectory("rom-layout")
        try {
            // Both versions were downloaded as ids 1 and 2; RomM's rescan made them 11 and 12.
            val first = RomFileSummary(11, "A.nsp", 4, category = "game", isTopLevel = true)
            val second = first.copy(id = 12, fileName = "B.nsp")
            val listed = rom("3ds", 3).copy(hasSimpleSingleFile = false, files = listOf(first, second))
            val dir = Files.createDirectories(root.resolve("roms/1234"))
            val a = Files.writeString(Files.createDirectories(dir.resolve("f1")).resolve("A.nsp"), "aaaa")
            val b = Files.writeString(Files.createDirectories(dir.resolve("f2")).resolve("B.nsp"), "bbbb")
            val update = Files.writeString(dir.resolve("f2/B-update.nsp"), "up")
            for (file in listOf(a, b)) assertTrue(RommClient.adoptLocalRom(file, 4, null))
            assertTrue(RommClient.adoptLocalRom(update, 2, null))
            val spec = RomBytes("A.nsp", listOf(11), 4)
            val layouts = RomLayouts(root, listed.id, listed)
            val target = dir.resolve("f11/A.nsp")
            Files.createDirectories(target.parent)
            layouts.restore(target, spec)
            layouts.prune(target, spec)
            assertTrue(RommClient.isVerifiedRom(target, 4, null))
            assertTrue(RommClient.isVerifiedRom(b, 4, null))
            assertTrue(RommClient.isVerifiedRom(update, 2, null))
            // A's old folder is empty now and goes; B's stays with everything in it.
            assertFalse(Files.exists(dir.resolve("f1")))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test fun anOldFileThatOnlySharesItsNameWithAPlacedFileStays() {
        val root = Files.createTempDirectory("rom-layout")
        try {
            val first = RomFileSummary(11, "A.nsp", 4, category = "game", isTopLevel = true)
            val listed = rom("3ds", 3).copy(hasSimpleSingleFile = false, files = listOf(first, first.copy(id = 12, fileName = "B.nsp")))
            val dir = Files.createDirectories(root.resolve("roms/1234"))
            val target = Files.writeString(Files.createDirectories(dir.resolve("f11")).resolve("A.nsp"), "aaaa")
            // Another version's pack, in its pre-rescan folder, named like this version's game but other bytes.
            val pack = Files.writeString(Files.createDirectories(dir.resolve("f2")).resolve("A.nsp"), "pack")
            val duplicate = Files.writeString(Files.createDirectories(dir.resolve("f1")).resolve("A.nsp"), "aaaa")
            for (file in listOf(target, pack, duplicate)) assertTrue(RommClient.adoptLocalRom(file, 4, null))
            RomLayouts(root, listed.id, listed).prune(target, RomBytes("A.nsp", listOf(11), 4))
            assertTrue(RommClient.isVerifiedRom(pack, 4, null))
            assertFalse(Files.exists(duplicate))
            assertTrue(RommClient.isVerifiedRom(target, 4, null))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test fun twoOldCopiesWithTheSameNameAndSizeButNoHashAreAmbiguousAndNeitherIsTaken() {
        val root = Files.createTempDirectory("rom-layout")
        try {
            val dir = Files.createDirectories(root.resolve("roms/66"))
            val first = Files.writeString(Files.createDirectories(dir.resolve("f1")).resolve("Game.zip"), "aaaa")
            val second = Files.writeString(Files.createDirectories(dir.resolve("f2")).resolve("Game.zip"), "bbbb")
            for (file in listOf(first, second)) assertTrue(RommClient.adoptLocalRom(file, 4, null))
            // An archive's RomM hash isn't the file's, so only the name and size can match.
            val spec = RomBytes("Game.zip", listOf(297), 4, md5 = "0".repeat(32))
            assertNull(adoptCachedRom(root, 66, spec))
            assertTrue(RommClient.isVerifiedRom(first, 4, null))
            assertTrue(RommClient.isVerifiedRom(second, 4, null))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test fun aHashlessAddOnComesFromTheGamesOwnOldFolderFirst() {
        val root = Files.createTempDirectory("rom-layout")
        try {
            val dir = Files.createDirectories(root.resolve("roms/66"))
            val boot = Files.writeString(Files.createDirectories(dir.resolve("f1")).resolve("Game.nup"), "game")
            val own = Files.writeString(dir.resolve("f1/Update.zip"), "own")
            val other = Files.writeString(Files.createDirectories(dir.resolve("f2")).resolve("Update.zip"), "oth")
            assertTrue(RommClient.adoptLocalRom(boot, 4, null))
            assertTrue(RommClient.adoptLocalRom(own, 3, null))
            assertTrue(RommClient.adoptLocalRom(other, 3, null))
            val spec = RomBytes("Game.nup", listOf(297), 4, addOns = listOf(AddOn(303, "Update.zip", 3, "0".repeat(32))))
            assertEquals(dir.resolve("f297/Game.nup"), adoptCachedRom(root, 66, spec)?.first)
            assertEquals("own", Files.readString(dir.resolve("f297/Update.zip")))
            assertEquals("oth", Files.readString(other))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test fun aLaunchReplacesALeftoverRestartedDownloadWithTheVerifiedEarlierCopy() {
        val root = Files.createTempDirectory("rom-layout")
        try {
            val dir = Files.createDirectories(root.resolve("roms/66"))
            val old = Files.writeString(dir.resolve("Game.nup"), "game")
            assertTrue(RommClient.adoptLocalRom(old, 4, null))
            // Before this fix, Play downloaded the game again into the new layout and the user cancelled it.
            val restarted = Files.createDirectories(dir.resolve("f297")).resolve("Game.nup.partial")
            Files.writeString(restarted, "ga")
            Files.writeString(restarted.resolveSibling("Game.nup.partial.validator"), "v1")
            val spec = RomBytes("Game.nup", listOf(297), 4)
            val target = dir.resolve("f297/Game.nup")
            // A listing leaves a partial alone, since a download may still be writing it.
            assertNull(RomLayouts(root, 66, null).earlier(target, 4, null))
            assertEquals(target, adoptCachedRom(root, 66, spec)?.first)
            assertEquals("game", Files.readString(target))
            assertFalse(Files.exists(restarted))
            assertFalse(Files.exists(restarted.resolveSibling("Game.nup.partial.validator")))
            assertFalse(Files.exists(old))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test fun liveListingChecksLargeFilesByMarkerEvenWhenTheServerPublishesAHash() {
        val root = Files.createTempDirectory("rom-layout")
        try {
            val size = 2L * 1024 * 1024
            val hash = "0".repeat(32)
            val listed = rom("3ds", 3).copy(files = listOf(RomFileSummary(7, "game.cci", size, md5Hash = hash)))
            val dir = Files.createDirectories(root.resolve("roms/1234"))
            Files.write(dir.resolve("game.cci"), ByteArray(size.toInt()))
            // Deliberately different from the hash of the bytes on disk.
            Files.writeString(dir.resolve("game.cci.verified"), """{"size":$size,"md5":"$hash"}""")
            assertEquals(Availability.Cached, cacheAvailability(root, listed))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test fun aGameAndAnArchivedExtraCanComeFromSeparateOldFolders() {
        val root = Files.createTempDirectory("rom-layout")
        try {
            val dir = Files.createDirectories(root.resolve("roms/66"))
            val boot = Files.writeString(Files.createDirectories(dir.resolve("f1")).resolve("Game.nup"), "game")
            val extra = Files.writeString(Files.createDirectories(dir.resolve("f2")).resolve("Extra.zip"), "zip")
            assertTrue(RommClient.adoptLocalRom(boot, 4, null))
            assertTrue(RommClient.adoptLocalRom(extra, 3, null))
            val spec = RomBytes("Game.nup", listOf(297), 4, addOns = listOf(AddOn(303, "Extra.zip", 3, "0".repeat(32))))
            assertEquals(dir.resolve("f297/Game.nup"), adoptCachedRom(root, 66, spec)?.first)
            assertTrue(RommClient.isVerifiedRom(dir.resolve("f297/Extra.zip"), 3, null))
            assertFalse(Files.exists(boot))
            assertFalse(Files.exists(extra))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test fun versionChoiceDownloadsOneGameWithItsEnabledAddOnsAndSurvivesOffline() = runBlocking {
        val cache = Files.createTempDirectory("romm-versions")
        val data = Files.createTempDirectory("romm-choices")
        val server = TinyServer()
        try {
            val listing = """
                {"items":[{"id":35,"name":"Adventure","fs_name":"Adventure (2.0.1)","fs_extension":"",
                "fs_size_bytes":20,"platform_id":3,"platform_slug":"switch-2","platform_fs_slug":"switch-2",
                "platform_display_name":"Nintendo Switch 2","alternative_names":[],"has_simple_single_file":false,
                "has_nested_single_file":false,"has_multiple_files":true,"files":[
                {"id":4,"file_name":"Extra.nsp","file_size_bytes":3,"category":"dlc","is_top_level":false},
                {"id":3,"file_name":"Ádventure (3.0.0).nup","file_size_bytes":5,"category":"game","is_top_level":true},
                {"id":2,"file_name":"Ádventure [v655360].nup","file_size_bytes":4,"category":"game","is_top_level":true},
                {"id":5,"file_name":"Patch.nsp","file_size_bytes":2,"category":"update","is_top_level":false},
                {"id":6,"file_name":"Pack.nsp","file_size_bytes":6,"category":"dlc","is_top_level":false}
                ]}],"total":1,"limit":50,"offset":0}
            """
            server.route("GET", "/api/platforms") { exchange, _ ->
                json(exchange, 200, """[{"id":3,"slug":"switch-2","fs_slug":"switch-2","rom_count":1,"name":"Nintendo Switch 2"}]""")
            }
            server.route("GET", "/api/roms") { exchange, _ -> json(exchange, 200, listing) }
            for ((name, body) in mapOf("Extra.nsp" to "dlc", "Pack.nsp" to "extras", "Patch.nsp" to "up",
                    "Ádventure (3.0.0).nup" to "three", "Ádventure [v655360].nup" to "prev")) {
                server.route("GET", "/api/roms/35/content/$name") { exchange, _ -> bytes(exchange, 200, body.toByteArray()) }
            }
            fun wiring() = RommWiring(server.origin, RommTokenSource { "rmm_test" }, cache, data)
            val current = wiring()
            val library = RommLibrary(RommGate { current })
            val game = library.listGames("switch-2", GameQuery()).games.single()
            assertNull(game.sizeBytes)
            assertTrue(library.rommGameFiles(game)!!.versions.none { it.selected })
            assertTrue(library.rommGameFiles(game)!!.versions.all { it.extraDownloadBytes == 11L && it.updateCount == 1 })
            assertTrue(library.rommGameFiles(game)!!.dlc.all { it.selected })
            assertTrue(runCatching { library.ensureLocal(game) }.exceptionOrNull() is PluginException.Unavailable)
            assertTrue(runCatching { library.chooseRommVersion(game, 4) }.exceptionOrNull() is PluginException.Unavailable)
            assertTrue(runCatching { library.setRommDlc(game, setOf(3L), false) }.exceptionOrNull() is PluginException.Unavailable)
            assertTrue(runCatching { library.setRommDlc(game, setOf(4L, 99L), false) }.exceptionOrNull() is PluginException.Unavailable)
            assertTrue(library.rommGameFiles(game)!!.dlc.all { it.selected })
            library.setRommDlc(game, setOf(4L, 6L), false)
            assertTrue(library.rommGameFiles(game)!!.dlc.none { it.selected })
            library.setRommDlc(game, setOf(4L, 6L), true)
            assertTrue(library.rommGameFiles(game)!!.dlc.all { it.selected })
            library.setRommDlc(game, setOf(6L), false)
            assertTrue(library.rommGameFiles(game)!!.versions.all { it.extraDownloadBytes == 5L })
            val selected = library.chooseRommVersion(game, 3)
            assertEquals(10L, selected.sizeBytes)
            assertEquals(game.remoteKey, selected.remoteKey)
            assertEquals("Ádventure (3.0.0).nup", library.romFileIdentities(game).single().fileName)
            val target = library.ensureLocal(game) as LaunchTarget.ContentUri
            val boot = current.contentUris.pathFor(target.uri)!!
            assertTrue(library.rommGameFiles(game)!!.versions.none { it.lastOpened })
            library.noteRommVersionOpened(game, target)
            assertEquals(3L, library.rommGameFiles(game)!!.versions.single { it.lastOpened }.id)
            assertEquals("three", Files.readString(boot))
            assertEquals("up", Files.readString(boot.resolveSibling("Patch.nsp")))
            assertEquals("dlc", Files.readString(boot.resolveSibling("Extra.nsp")))
            assertFalse(Files.exists(boot.resolveSibling("Pack.nsp")))
            assertEquals(listOf("3", "5", "4"), server.recorded.filter { "/content/" in it.path }
                .map { it.query!!.substringAfter("file_ids=") })
            assertTrue(library.rommGameFiles(game)!!.versions.single { it.selected }.downloaded)
            assertEquals(0L, library.rommGameFiles(game)!!.versions.single { it.selected }.extraDownloadBytes)
            assertEquals(0L, library.rommGameFiles(game)!!.versions.single { !it.selected }.extraDownloadBytes)
            assertEquals(Availability.RemoteOnly, library.chooseRommVersion(game, 2).availability)
            assertTrue(library.rommGameFiles(game)!!.hasDownload)
            val other = library.ensureLocal(game) as LaunchTarget.ContentUri
            val otherBoot = current.contentUris.pathFor(other.uri)!!
            assertEquals("prev", Files.readString(otherBoot))
            assertEquals("dlc", Files.readString(otherBoot.resolveSibling("Extra.nsp")))
            assertEquals("up", Files.readString(otherBoot.resolveSibling("Patch.nsp")))
            assertFalse(Files.exists(boot.resolveSibling("Extra.nsp")))
            assertFalse(Files.exists(boot.resolveSibling("Patch.nsp")))
            assertEquals(listOf("3", "5", "4", "2"), server.recorded.filter { "/content/" in it.path }
                .map { it.query!!.substringAfter("file_ids=") })
            assertEquals(3L, library.rommGameFiles(game)!!.versions.single { it.lastOpened }.id)
            library.noteRommVersionOpened(game, other)
            assertEquals("three", Files.readString(boot))
            assertEquals(Availability.Cached, library.chooseRommVersion(game, 3).availability)
            assertEquals(target, cachedRommSaveTarget(library, game))
            assertFalse(Files.exists(boot.resolveSibling("Extra.nsp")))
            val requests = server.recorded.size
            val offline = wiring().apply { open = { _, _ -> error("no network") } }
            val restored = RommLibrary(RommGate { offline })
            assertEquals(target, restored.ensureLocal(game))
            assertEquals(3L, restored.rommGameFiles(game)!!.versions.single { it.selected }.id)
            assertEquals(2L, restored.rommGameFiles(game)!!.versions.single { it.lastOpened }.id)
            assertEquals(4L, restored.rommGameFiles(game)!!.dlc.single { it.selected }.id)
            restored.setRommDlc(game, setOf(4L), false)
            assertEquals(target, restored.ensureLocal(game))
            assertFalse(Files.exists(boot.resolveSibling("Extra.nsp")))
            assertTrue(Files.exists(boot.resolveSibling("Patch.nsp")))
            assertTrue(restored.rommGameFiles(game)!!.dlc.single { it.id == 4L }.downloaded)
            // Even a disabled pack parked beside the other version is reusable without a connection.
            assertEquals(Availability.Cached, restored.chooseRommVersion(game, 2).availability)
            assertEquals(Availability.Cached, restored.setRommDlc(game, setOf(4L), true).availability)
            assertEquals(other, restored.ensureLocal(game))
            assertEquals("dlc", Files.readString(otherBoot.resolveSibling("Extra.nsp")))
            assertEquals("up", Files.readString(otherBoot.resolveSibling("Patch.nsp")))
            assertEquals(Availability.Cached, restored.chooseRommVersion(game, 3).availability)
            assertEquals(0L, restored.rommGameFiles(game)!!.versions.single { it.selected }.extraDownloadBytes)
            assertEquals(target, restored.ensureLocal(game))
            assertEquals("dlc", Files.readString(boot.resolveSibling("Extra.nsp")))
            restored.setRommDlc(game, setOf(4L), false)
            assertEquals(requests, server.recorded.size)
            restored.removeLocal(game)
            assertFalse(Files.exists(boot))
            assertTrue(restored.rommGameFiles(game)!!.versions.none { it.downloaded })
            assertFalse(restored.rommGameFiles(game)!!.hasDownload)
            assertTrue(restored.rommGameFiles(game)!!.dlc.none { it.selected })
        } finally {
            server.close()
            cache.toFile().deleteRecursively()
            data.toFile().deleteRecursively()
        }
    }

    @Test fun aResumableVersionIsDeletableButNeverReportedAsPlayable() = runBlocking {
        val ops = ScriptedOps()
        val h = harness(ops)
        try {
            val files = listOf(
                RomFileSummary(9, "Game (2.0).nup", 100, category = "game", isTopLevel = true),
                RomFileSummary(8, "Game (1.0).nup", 90, category = "game", isTopLevel = true),
            )
            ops.onPlatforms = { listOf(platform(3, "switch-2")) }
            ops.onRoms = { page(rom("switch-2", 3).copy(hasSimpleSingleFile = false, hasMultipleFiles = true, files = files)) }
            val game = h.library.listGames("switch-2", GameQuery()).games.single()
            val path = RommClient.romCacheFile(h.wiring.romRoot, 1234, files.first().fileName, listOf(9L))
            Files.createDirectories(path.parent)
            Files.write(path.resolveSibling("${path.fileName}.partial"), ByteArray(25))
            Files.writeString(path.resolveSibling("${path.fileName}.partial.validator"), "etag")
            assertEquals(Availability.RemoteOnly, h.library.chooseRommVersion(game, 9).availability)
            val view = h.library.rommGameFiles(game)!!
            assertTrue(view.hasDownload)
            assertTrue(view.versions.none { it.downloaded })
            assertEquals(listOf(25L, 0L), view.versions.map { it.partialBytes })
            h.library.removeLocal(game)
            assertFalse(h.library.rommGameFiles(game)!!.hasDownload)
            assertEquals(0L, h.library.rommGameFiles(game)!!.versions.single { it.selected }.partialBytes)
        } finally {
            h.wiring.cacheRoot.toFile().deleteRecursively()
            h.wiring.dataRoot.toFile().deleteRecursively()
        }
    }

    @Test fun brokenDlcDoesNotBlockRequiredUpdatesOrHealthyPacks() = runBlocking {
        val ops = ScriptedOps()
        val h = harness(ops)
        try {
            val boot = RomFileSummary(9, "Game.nsp", 4, category = "game", isTopLevel = true)
            val pack = RomFileSummary(4, "Extra.nsp", 3, category = "dlc", isTopLevel = false)
            val files = listOf(boot, pack, pack.copy(id = 5, fileName = "Patch.nsp", category = "update"),
                pack.copy(id = 6, fileName = "Bonus.nsp"), pack.copy(id = 7, fileName = "Pack.nsp"))
            ops.onPlatforms = { listOf(platform(3, "switch")) }
            ops.onRoms = { page(rom("switch", 3).copy(hasSimpleSingleFile = false, hasMultipleFiles = true, files = files)) }
            val requested = mutableListOf<Long>()
            val broken = setOf(4L, 7L)
            ops.onDownload = { id, name, root, ids, size, _ ->
                requested += ids.single()
                if (ids.single() in broken) throw RommHttpException(404, "missing")
                val base = RommClient.romCacheFile(root, id, boot.fileName, listOf(boot.id))
                Files.createDirectories(base.parent)
                base.resolveSibling(name).also {
                    Files.write(it, ByteArray(size!!.toInt()))
                    assertTrue(RommClient.adoptLocalRom(it, size, null))
                }
            }
            val game = h.library.listGames("switch", GameQuery()).games.single()
            assertTrue(runCatching { h.library.ensureLocal(game) }.exceptionOrNull() is PluginException)
            assertEquals(listOf(9L, 5L, 4L, 6L, 7L), requested)
            val recovered = h.library.rommGameFiles(game)!!
            assertTrue(recovered.onlyDlcMissing)
            assertEquals(broken, recovered.dlc.filter { it.downloadFailed }.map { it.id }.toSet())
            assertEquals(6L, recovered.dlc.single { it.downloaded }.id)
            ops.onDownload = { _, _, _, _, _, _ -> error("Should already be playable offline") }
            h.library.setRommDlc(game, broken, false, skipMissing = true)
            val restarted = RommFileChoices(h.wiring.data.catalogFile().resolveSibling("game-files"), h.wiring.romRoot)
            val summary = rom("switch", 3).copy(hasSimpleSingleFile = false, hasMultipleFiles = true, files = files)
            restarted.resolve(summary)
            assertEquals(broken, restarted.view(summary.id)!!.dlc.filter { it.skipped }.map { it.id }.toSet())
            restarted.change(summary, setOf(4L), true)
            restarted.resolve(summary)
            assertEquals(7L, restarted.view(summary.id)!!.dlc.single { it.skipped }.id)
            restarted.change(summary, setOf(4L), false)
            restarted.resolve(summary)
            assertFalse(restarted.view(summary.id)!!.dlc.single { it.id == 4L }.skipped)
            restarted.change(summary, setOf(4L, 6L, 7L), false)
            restarted.resolve(summary)
            assertTrue(restarted.view(summary.id)!!.dlc.single { it.id == 7L }.skipped)
            restarted.change(summary, setOf(4L, 6L, 7L), true)
            restarted.resolve(summary)
            restarted.change(summary, broken, false, restoreSkipped = setOf(7L))
            restarted.resolve(summary)
            assertEquals(7L, restarted.view(summary.id)!!.dlc.single { it.skipped }.id)
            assertTrue(h.library.ensureLocal(game) is LaunchTarget.ContentUri)
            assertEquals(6L, h.library.rommGameFiles(game)!!.dlc.single { it.selected }.id)
        } finally {
            h.wiring.cacheRoot.toFile().deleteRecursively()
            h.wiring.dataRoot.toFile().deleteRecursively()
        }
    }

    @Test fun aFailedPackKeepsTheVerifiedBaseAvailableWithoutARescan() = runBlocking {
        val ops = ScriptedOps()
        val h = harness(ops)
        try {
            val boot = RomFileSummary(9, "Game.nsp", 4, category = "game", isTopLevel = true)
            val pack = RomFileSummary(4, "Extra.nsp", 3, category = "dlc", isTopLevel = false)
            var files = listOf(boot, pack)
            ops.onPlatforms = { listOf(platform(3, "switch")) }
            ops.onRoms = { page(rom("switch", 3).copy(hasSimpleSingleFile = false, hasMultipleFiles = true, files = files)) }
            ops.onDownload = { id, name, root, ids, _, _ ->
                if (name == pack.fileName) throw RommHttpException(404, "missing")
                RommClient.romCacheFile(root, id, name, ids).also {
                    Files.createDirectories(it.parent)
                    Files.writeString(it, "game")
                    assertTrue(RommClient.adoptLocalRom(it, 4L, null))
                }
            }
            val game = h.library.listGames("switch", GameQuery()).games.single()
            assertFalse(h.library.rommGameFiles(game)!!.onlyDlcMissing)
            assertTrue(runCatching { h.library.ensureLocal(game) }.exceptionOrNull() is PluginException)
            val failed = h.library.rommGameFiles(game)!!
            assertTrue(failed.hasDownload)
            assertTrue(failed.onlyDlcMissing)
            assertTrue(failed.dlc.single().selected)
            assertTrue(failed.dlc.single().downloadFailed)
            h.library.listGames("switch", GameQuery())
            assertTrue(h.library.rommGameFiles(game)!!.dlc.single().downloadFailed)
            ops.onDownload = { _, _, _, _, _, _ -> error("No download after opting out") }
            assertEquals(Availability.Cached, h.library.setRommDlc(game, setOf(pack.id), false).availability)
            assertFalse(h.library.rommGameFiles(game)!!.onlyDlcMissing)
            assertTrue(h.library.ensureLocal(game) is LaunchTarget.ContentUri)
            val local = RommClient.romCacheFile(h.wiring.romRoot, 1234, boot.fileName, listOf(boot.id))
                .resolveSibling(pack.fileName)
            Files.writeString(local, "dlc")
            assertTrue(RommClient.adoptLocalRom(local, 3L, null))
            h.library.listGames("switch", GameQuery())
            assertFalse(h.library.rommGameFiles(game)!!.dlc.single().downloadFailed)
            Files.delete(local)
            files += pack.copy(id = 5, fileName = "Patch.nsp", category = "update")
            h.library.listGames("switch", GameQuery())
            h.library.setRommDlc(game, setOf(pack.id), true)
            assertFalse(h.library.rommGameFiles(game)!!.onlyDlcMissing)
        } finally {
            h.wiring.cacheRoot.toFile().deleteRecursively()
            h.wiring.dataRoot.toFile().deleteRecursively()
        }
    }

    @Test fun aSecondVersionKeepsTheVerifiedGameAndAStaleChoiceNeverPicksADifferentFile() = runBlocking {
        val ops = ScriptedOps()
        val h = harness(ops)
        try {
            val old = RomFileSummary(9, "Game.nsp", 4, category = "game", isTopLevel = true)
            val newer = old.copy(id = 17, fileName = "Game (v2).nsp", fileSizeBytes = 8_204_325_541)
            val extra = RomFileSummary(4, "Extra.nsp", 3, category = "dlc", isTopLevel = false)
            var files = listOf(extra, old)
            ops.onPlatforms = { listOf(platform(3, "switch")) }
            ops.onRoms = { page(rom("switch", 3).copy(hasSimpleSingleFile = false, hasMultipleFiles = true, files = files)) }
            suspend fun listed() = h.library.listGames("switch", GameQuery()).games.single()
            val game = listed()
            assertTrue(h.library.rommGameFiles(game)!!.versions.isEmpty())
            h.library.setRommDlc(game, setOf(extra.id), false)
            val boot = RommClient.romCacheFile(h.wiring.romRoot, 1234, old.fileName, listOf(old.id))
            Files.createDirectories(boot.parent)
            Files.writeString(boot, "game")
            h.library.ensureLocal(game)
            files = listOf(extra.copy(id = 24), newer, old)
            assertEquals(Availability.Cached, listed().availability)
            assertFalse(h.library.rommGameFiles(game)!!.dlc.single().selected)
            assertEquals(old.id, h.library.rommGameFiles(game)!!.versions.single { it.selected }.id)
            assertEquals(newer.fileSizeBytes, h.library.chooseRommVersion(game, newer.id).sizeBytes)
            files = files.reversed()
            assertEquals(newer.fileSizeBytes, listed().sizeBytes)
            files = listOf(extra, old, newer.copy(id = 21))
            assertNull(listed().sizeBytes)
            assertTrue(h.library.rommGameFiles(game)!!.versions.none { it.selected })
            assertEquals(listOf(old.fileName, newer.fileName), h.library.romFileIdentities(game).map { it.fileName })
            assertTrue(runCatching { h.library.ensureLocal(game) }.exceptionOrNull() is PluginException.Unavailable)
            assertTrue(Files.exists(boot))
            // Two different packs can share a filename. Removing one must not turn off its twin.
            files = listOf(old, extra, extra.copy(id = 25))
            listed()
            h.library.setRommDlc(game, setOf(extra.id), false)
            files = listOf(old, extra.copy(id = 25))
            listed()
            assertTrue(h.library.rommGameFiles(game)!!.dlc.single().selected)
            files = listOf(old, extra.copy(category = "update"))
            listed()
            assertNull(h.library.rommGameFiles(game))
            assertEquals(old.fileName, h.library.romFileIdentities(game).single().fileName)
        } finally {
            h.wiring.cacheRoot.toFile().deleteRecursively()
            h.wiring.dataRoot.toFile().deleteRecursively()
        }
    }

    @Test fun remoteGameFileHashesComeFromTheListing() = runBlocking {
        val ops = ScriptedOps()
        ops.onPlatforms = { listOf(platform(3, "3ds")) }
        val sha1 = "a".repeat(40)
        val md5 = "b".repeat(32)
        val crc = "c".repeat(8)
        ops.onRoms = { page(rom("3ds", 3).copy(files = listOf(
            RomFileSummary(1, "mario.cci", 10, md5Hash = md5, sha1Hash = sha1, crcHash = crc),
            RomFileSummary(2, "readme.txt", 10),
            RomFileSummary(3, "update.cia", 10, md5Hash = md5),
        ))) }
        val h = harness(ops)
        try {
            h.library.listPlatforms()
            val game = h.library.listGames("3ds", GameQuery()).games.single()
            assertEquals(Availability.RemoteOnly, game.availability)
            val expected = listOf(
                RomFileHashes("mario.cci", sha1, md5, crc),
                RomFileHashes("update.cia", null, md5, null),
            )
            assertEquals(expected, h.library.romFileHashes(game))
            assertTrue(h.library.romFileHashes(game.copy(remoteKey = "missing")).isEmpty())
            val coldGate = RommGate { h.wiring }
            coldGate.restoreCatalog()
            assertEquals(expected, RommLibrary(coldGate).romFileHashes(game))
        } finally {
            h.wiring.cacheRoot.toFile().deleteRecursively()
            h.wiring.dataRoot.toFile().deleteRecursively()
        }
    }

    @Test fun storageEstimatesReadASidecarWithoutAConnectedLibrary() {
        val root = Files.createTempDirectory("romm-storage-estimate")
        writeRomSpec(root, 12, RomBytes("Game.chd", emptyList(), 200, addOns = listOf(AddOn(1, "update.cia", 23))))
        val game = rommStorageEstimate(root, 12)!!
        assertEquals("12", game.remoteKey)
        assertEquals("Game", game.label)
        assertEquals(223L, game.sizeBytes)
        writeRomSpec(root, 13, RomBytes("Unknown.zip", emptyList(), null))
        assertNull(rommStorageEstimate(root, 13)?.sizeBytes)
        assertNull(rommStorageEstimate(root, 14))
    }

    @Test fun storageIncludesOnlyDownloadedUpdatesAndDlcAcrossCatalogRestarts() = runBlocking {
        val h = harness(ScriptedOps())
        val game = rom("psx", 3).copy(files = listOf(
            RomFileSummary(10, "Game.cue", 1, isTopLevel = true),
            RomFileSummary(11, "Game (Track 1).bin", 1, isTopLevel = true),
            RomFileSummary(12, "Game Update v2.2.0.bin", 1, category = "update", isTopLevel = true),
            RomFileSummary(13, "Expansion.bin", 1, category = "dlc", isTopLevel = true),
            RomFileSummary(14, "Missing.bin", 1, category = "update", isTopLevel = true),
        ), hasSimpleSingleFile = false, hasMultipleFiles = true)
        val spec = game.bytes()
        val boot = RommClient.romCacheFile(h.wiring.romRoot, game.id, spec.fileName, spec.fileIds)
        Files.createDirectories(boot.parent)
        Files.write(boot, byteArrayOf(1))
        spec.addOns.filter { it.id != 14L }.forEach {
            Files.write(RommClient.besideRom(boot, it.fileName), byteArrayOf(1))
        }
        val gate = RommGate { h.wiring }
        gate.restoreCatalog().rememberRoms(listOf(game))
        writeRomSpec(h.wiring.romRoot, game.id, spec.copy(addOns = spec.addOns.map { it.copy(category = null) }))
        assertEquals(listOf("Update v2.2.0", "DLC"), RommLibrary(gate).storageDownloads().single().includes)

        val unlisted = rom("psx", 3).id + 1
        val offlineBoot = RommClient.romCacheFile(h.wiring.romRoot, unlisted, spec.fileName, spec.fileIds)
        Files.createDirectories(offlineBoot.parent)
        Files.write(offlineBoot, byteArrayOf(1))
        Files.write(RommClient.besideRom(offlineBoot, "Expansion.bin"), byteArrayOf(1))
        writeRomSpec(h.wiring.romRoot, unlisted, spec)
        val copy = RommLibrary(RommGate { h.wiring }).storageDownloads().single { it.game.remoteKey == unlisted.toString() }
        assertFalse(copy.onRomm)
        assertEquals(listOf("DLC"), copy.includes)
    }

    @Test fun storageRemovalUsesTheDownloadFolderAndRefusesAChangedRecoveryCost() = runBlocking {
        val ops = ScriptedOps()
        val platform = platform(3, "3ds")
        val summary = rom("3ds", 3)
        ops.onPlatforms = { listOf(platform) }
        ops.onRoms = { page(summary) }
        val h = harness(ops)
        val root = h.wiring.romRoot.resolve("roms/${summary.id}")
        Files.createDirectories(root)
        Files.writeString(root.resolve(summary.fsName), "rom")
        Files.writeString(root.resolve("${summary.fsName}.verified"), "{}")
        Files.writeString(root.resolve("update.bin"), "update")
        Files.writeString(root.resolve("update.bin.verified"), "{}")
        val held = h.wiring.data.slotFile(summary.id, "title")
        Files.createDirectories(held.parent)
        Files.writeString(held, "working progress")
        h.library.listPlatforms()
        h.library.listGames("3ds", GameQuery())
        val confirmed = h.library.storageDownloads().single()
        assertTrue(confirmed.onRomm)
        ops.onRoms = { RomPage(emptyList(), total = 0, limit = 50, offset = 0) }
        h.library.listGames("3ds", GameQuery())
        assertFalse(h.library.storageDownloads().single().onRomm)
        val restored = RommLibrary(RommGate { h.wiring })
        assertFalse(restored.storageDownloads().single().onRomm)
        val refused = try {
            h.library.removeRommStorageDownload(confirmed)
            false
        } catch (_: PluginException.Unavailable) { true }
        assertTrue(refused)
        assertTrue(Files.isRegularFile(root.resolve("update.bin")))
        h.library.removeRommStorageDownload(h.library.storageDownloads().single())
        assertFalse(Files.exists(root))
        assertEquals("working progress", Files.readString(held))
    }

    @Test fun removingProtectedSlotsClearsTheLedgerAndExplicitRestoreWorksEvenWithoutANegotiatedDownload() = runBlocking {
        val ops = ScriptedOps()
        val h = harness(ops)
        val game = Game("romm", "1234", "nintendo-3ds", Availability.Cached, "Mario")
        val player = NamedPlayer("player")
        val slot = h.wiring.data.slotFile(1234, "title")
        Files.createDirectories(slot.parent)
        Files.writeString(slot, "last synced")
        val ledger = h.wiring.data.ledger(1234)
        ledger.markSynced("title", app.foldcade.romm.md5File(slot), player.id)
        val lock = Any()
        val origin = h.wiring.origin
        assertNull(h.library.removeRommStorageSaves(game, "http://different.example", lock) { error("Wrong server") })
        assertNull(h.library.removeRommStorageSaves(game, origin, lock) { null })
        assertTrue(Files.exists(slot))
        Files.writeString(slot, "local progress")
        assertNull(h.library.removeRommStorageSaves(game, origin, lock) { error("Unsynced") })
        ledger.markSynced("title", app.foldcade.romm.md5File(slot), player.id)
        val freed = h.library.removeRommStorageSaves(game, origin, lock) { known ->
            assertTrue(Thread.holdsLock(lock))
            assertTrue(known.single().onRomm)
            7L
        }
        assertEquals(21L, freed)
        assertFalse(Files.exists(slot))
        assertTrue(ledger.slots().isEmpty())
        val newest = "newer save from RomM".toByteArray()
        var negotiated = 0
        ops.onSync = { _, held, ids, emulators ->
            negotiated++
            assertTrue(held.isEmpty())
            assertEquals(listOf(1234L), ids)
            assertEquals(listOf(player.id), emulators)
            assertTrue(ledger.slots().isEmpty())
            SaveSyncReport(1, "5.4.1", emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), true)
        }
        val ordinary = h.library.prepareSaves(game, player, LaunchTarget.ContentUri("content://games/mario"))
        assertTrue(ordinary.savesToPlace.isEmpty())
        assertEquals(1, negotiated)
        val hash = app.foldcade.romm.rommSaveHash(newest)!!
        val head = app.foldcade.romm.RommSave(2, 1234L, "save.sav", "title", player.id, hash,
            java.time.Instant.ofEpochMilli(200), newest.size.toLong(), null, emptyList(), null)
        val old = head.copy(id = 1, updatedAt = java.time.Instant.ofEpochMilli(100))
        val archive = head.copy(id = 3, slot = null, updatedAt = java.time.Instant.ofEpochMilli(300))
        val foreign = head.copy(id = 4, emulator = "another-player", updatedAt = java.time.Instant.ofEpochMilli(400))
        ops.onListSaves = { id, _ -> assertEquals(1234L, id); listOf(old, archive, head, foreign) }
        ops.onDownloadSave = { choice, _, path ->
            assertEquals(head.id, choice.id)
            Files.write(path, newest)
        }
        var placed = false
        val confirmed = mutableListOf<Long>()
        ops.onConfirmSaveDownloaded = { id, _, downloaded ->
            assertTrue(placed)
            assertEquals(hash, downloaded)
            confirmed += id
        }
        val restored = h.library.restoreStorageSave(game, origin, player, "title") { save ->
            assertEquals("title", save.slot)
            val staged = h.wiring.contentUris.pathFor(save.contentUri)!!
            assertEquals(app.foldcade.romm.md5File(staged), save.contentHash)
            assertArrayEquals(newest, Files.readAllBytes(staged))
            placed = true
            true
        }
        assertEquals(RommStorageRestore.Restored, restored)
        assertEquals(listOf(head.id), confirmed)
        assertEquals(1, negotiated)
        assertArrayEquals(newest, Files.readAllBytes(slot))
        assertEquals(app.foldcade.romm.md5File(slot), ledger.slot("title")?.syncedHash)
    }

    @Test fun noStorageHeadIsDistinctFromAnUnavailableServer() = runBlocking {
        val ops = ScriptedOps()
        val h = harness(ops)
        val game = Game("romm", "1234", "nintendo-3ds", Availability.Cached, "Mario")
        val player = NamedPlayer("player")
        ops.onListSaves = { _, _ -> emptyList() }
        assertEquals(RommStorageRestore.NoHead, h.library.restoreStorageSave(game, h.wiring.origin, player, "title") {
            error("There is no save to place")
        })
        ops.onListSaves = { _, _ -> throw RommUnavailable("offline") }
        assertTrue(runCatching {
            h.library.restoreStorageSave(game, h.wiring.origin, player, "title") { error("No listing") }
        }.isFailure)
    }

    @Test fun aStorageHeadWithNoUsableHashOrDestinationIsNeverConfirmed() = runBlocking {
        val ops = ScriptedOps()
        val h = harness(ops)
        val game = Game("romm", "1234", "nintendo-3ds", Availability.Cached, "Mario")
        val player = NamedPlayer("player")
        val bytes = "save".toByteArray()
        val hash = app.foldcade.romm.rommSaveHash(bytes)!!
        val head = app.foldcade.romm.RommSave(1, 1234L, "save.sav", "title", player.id, hash,
            java.time.Instant.ofEpochMilli(100), bytes.size.toLong(), null, emptyList(), null)
        val slot = h.wiring.data.slotFile(1234L, "title")
        Files.createDirectories(slot.parent)
        ops.onConfirmSaveDownloaded = { _, _, _ -> error("Nothing was placed") }
        for (badHash in listOf(null, "not-a-hash")) {
            ops.onListSaves = { _, _ -> listOf(head.copy(contentHash = badHash)) }
            assertEquals(PluginException.SaveFormatMismatch::class.java, runCatching {
                h.library.restoreStorageSave(game, h.wiring.origin, player, "title") { error("Unverified bytes") }
            }.exceptionOrNull()?.javaClass)
        }
        ops.onListSaves = { _, _ -> listOf(head) }
        ops.onDownloadSave = { _, _, _ -> throw app.foldcade.romm.RommResponseException("The download hash is wrong") }
        assertEquals(PluginException.SaveFormatMismatch::class.java, runCatching {
            h.library.restoreStorageSave(game, h.wiring.origin, player, "title") { error("Unverified bytes") }
        }.exceptionOrNull()?.javaClass)
        ops.onDownloadSave = { _, _, path -> Files.write(path, bytes) }
        val unmapped = object : Player by player {
            override fun canPlaceSave(slot: String, bytes: ByteArray) = false
        }
        assertEquals(PluginException.SaveFormatMismatch::class.java, runCatching {
            h.library.restoreStorageSave(game, h.wiring.origin, unmapped, "title") { error("Unmapped save") }
        }.exceptionOrNull()?.javaClass)
        assertEquals(RommStorageRestore.NotPlaced, h.library.restoreStorageSave(game, h.wiring.origin, player, "title") { false })
        assertFalse(Files.exists(slot))
        assertTrue(h.wiring.data.ledger(1234L).slots().isEmpty())
    }

    @Test fun storageOnlyConfirmsListedCopiesThatStillExistOnRomm() = runBlocking {
        val ops = ScriptedOps()
        val listed = rom("3ds", 3)
        val key = listed.id.toString()
        ops.onPlatforms = { listOf(platform(3, "3ds")) }
        ops.onRoms = { page(listed) }
        val h = harness(ops)
        try {
            h.library.listPlatforms()
            h.library.listGames("3ds", GameQuery())
            assertEquals(setOf(key), h.library.storageListedKeys())
            assertNull(h.library.storageConfirmedKeys(setOf(key)))

            h.library.connect()
            ops.onRom = { id -> assertEquals(listed.id, id); listed }
            assertEquals(setOf(key), h.library.storageConfirmedKeys(setOf(key, "999")))
            ops.onRom = { throw RommUnavailable("offline after the last scan") }
            assertNull(h.library.storageConfirmedKeys(setOf(key)))
            ops.onRom = { throw app.foldcade.romm.RommHttpException(404, "") }
            assertEquals(emptySet<String>(), h.library.storageConfirmedKeys(setOf(key)))
            assertEquals(setOf(key), h.library.storageListedKeys())
        } finally {
            h.library.disconnect()
            h.wiring.cacheRoot.toFile().deleteRecursively()
            h.wiring.dataRoot.toFile().deleteRecursively()
        }
    }

    @Test fun anExplicitStorageChoiceRefusesAnotherOriginBeforeSyncOrPromotion() = runBlocking {
        val ops = ScriptedOps()
        val h = harness(ops)
        ops.onRegister = { _, _, _ -> error("This server does not own the restore") }
        val game = Game("romm", "1234", "nintendo-3ds", Availability.Cached, "Mario")
        assertTrue(runCatching {
            h.library.pickRommStorageSave(game, "https://different.example", NamedPlayer("player"), "1") {
                error("There is no save to place")
            }
        }.exceptionOrNull() is PluginException.Unavailable)
    }

    @Test fun aRestoredCatalogWithMetadataButNoCompletedPlatformListingIsOnlyCopy() = runBlocking {
        val h = harness(ScriptedOps())
        val gate = RommGate { h.wiring }
        val catalog = gate.restoreCatalog()
        val game = rom("3ds", 3)
        catalog.rememberPlatforms(listOf(platform(3, "3ds")))
        catalog.rememberRoms(listOf(game))
        val dir = Files.createDirectories(h.wiring.romRoot.resolve("roms/${game.id}"))
        Files.writeString(dir.resolve(game.fsName), "cached game")
        val copy = RommLibrary(RommGate { h.wiring }).storageDownloads().single()
        assertEquals(game.name, copy.game.label)
        assertFalse(copy.onRomm)
    }

    @Test fun heldSaveRemovalRefusesASelectionAConflictAnArchiveOrALinkBeforeWorkingDeletion() = runBlocking {
        val h = harness(ScriptedOps())
        val game = Game("romm", "1234", "nintendo-3ds", Availability.Cached, "Mario")
        val data = h.wiring.data
        val dir = data.romSaves(1234)
        val file = data.slotFile(1234, "title")
        Files.createDirectories(file.parent)
        Files.writeString(file, "protected")
        val hash = app.foldcade.romm.md5File(file)
        val ledger = data.ledger(1234)
        ledger.markSynced("title", hash, "player")
        val lock = Any()
        suspend fun refused() {
            assertNull(h.library.removeRommStorageSaves(game, h.wiring.origin, lock) { error("Must never touch working saves") })
            assertEquals("protected", Files.readString(file))
        }

        val selection = SaveSelection(dir)
        selection.begin("title", "player", hash, hash, hash)
        refused()
        selection.abandon()

        val conflicts = SaveConflictLog(data.conflictsFile())
        conflicts.record(ConflictEntry("conflict", 1234, "title", "Mario", "This device", 1, 9, hash,
            "RomM", 2, 9, "different", "", "", file.toString(), ConflictStatus.Open, null))
        refused()
        Files.delete(data.conflictsFile())

        val archive = data.slotFile(1234, ARCHIVE_SLOT)
        Files.createDirectories(archive.parent)
        Files.writeString(archive, "protected")
        ledger.markSynced(ARCHIVE_SLOT, hash, "player")
        refused()
        assertTrue(Files.exists(archive))
        Files.delete(archive)

        val outside = Files.writeString(dir.resolve("elsewhere"), "protected")
        Files.delete(file)
        Files.createSymbolicLink(file, outside)
        refused()
        assertTrue(Files.isSymbolicLink(file))
        assertEquals("protected", Files.readString(outside))
    }

    @Test fun aLedgerRemovalFailureLeavesTheRestoreRequestInPlace() = runBlocking {
        val h = harness(ScriptedOps())
        val game = Game("romm", "1234", "nintendo-3ds", Availability.Cached, "Mario")
        val data = h.wiring.data
        val file = data.slotFile(1234, "title")
        Files.createDirectories(file.parent)
        Files.writeString(file, "protected")
        data.ledger(1234).markSynced("title", app.foldcade.romm.md5File(file), "player")
        val ledger = data.romSaves(1234).resolve(SaveLedger.FILE_NAME)
        val restoreRequest = data.root.resolve("restore-due")
        val failure = runCatching {
            h.library.removeRommStorageSaves(game, h.wiring.origin, Any()) {
                // The shell has journaled before removing working files. Simulate the last delete failing.
                Files.writeString(restoreRequest, "title")
                Files.delete(ledger)
                Files.createDirectory(ledger)
                Files.writeString(ledger.resolve("hold"), "inaccessible ledger")
                1L
            }
        }.exceptionOrNull()
        assertTrue(failure is java.io.IOException)
        assertEquals("title", Files.readString(restoreRequest))
        assertFalse(Files.exists(file))
    }

    @Test fun removingADownloadKeepsBesideGameBatterySaves() {
        val root = Files.createTempDirectory("remove-rom")
        val dir = Files.createDirectories(root.resolve("roms/11"))
        val rom = Files.writeString(dir.resolve("Game.gba"), "rom")
        Files.writeString(dir.resolve("Game.gba.verified"), """{"size":3,"md5":"x"}""")
        val sav = Files.writeString(dir.resolve("Game.sav"), "progress")
        val srm = Files.writeString(dir.resolve("Game.srm"), "earlier")
        dropRom(root, 11)
        assertFalse(Files.exists(rom))
        assertFalse(Files.exists(dir.resolve("Game.gba.verified")))
        assertEquals("progress", Files.readString(sav))
        assertEquals("earlier", Files.readString(srm))
    }

    /**
     * As on the Thor: Peanuts wrote a 6.7 GB build and its work folder inside Fantasy Life's download, and
     * Hokkaido keeps Banana Native's work folders beside Fire Emblem's `.nup`. RomM can't bring those back.
     */
    @Test fun removingADownloadDeletesOnlyWhatRommPutThereAndKeepsPlayerBuilds() {
        val root = Files.createTempDirectory("remove-rom-builds")
        val dir = Files.createDirectories(root.resolve("roms/35"))
        val version = Files.createDirectories(dir.resolve("f35"))
        fun marked(file: Path) = listOf(Files.writeString(file, "rom"), Files.writeString(file.resolveSibling("${file.fileName}.verified"), "{}"))
        writeRomSpec(root, 35, RomBytes("Game.nsp", listOf(35), 3, addOns = listOf(AddOn(7, "Update.nsp", 3))))
        val romm = listOf(dir.resolve("rom.json")) +
            marked(dir.resolve("Game (old layout).nsp")) + marked(version.resolve("Update.nsp")) +
            listOf(
                // A finished file whose marker a crash never wrote: the file list names it.
                Files.writeString(version.resolve("Game.nsp"), "rom"),
                // A download under way: the old copy beside its transfer, which RomM resumes.
                Files.writeString(version.resolve("DLC.nsp"), "old"), Files.writeString(version.resolve("DLC.nsp.partial"), "ne"),
                Files.writeString(version.resolve("DLC.nsp.partial.validator"), "etag"),
            ) + marked(Files.createDirectories(dir.resolve("disabled")).resolve("9"))
        val build = Files.createDirectories(version.resolve("FANTASY LIFE i"))
        val player = listOf(
            Files.writeString(build.resolve("FANTASY LIFE i.nup"), "build"),
            Files.writeString(Files.createDirectories(build.resolve("0100755017EE0000-work/ondevice")).resolve("job.json"), "{}"),
            Files.writeString(Files.createDirectories(version.resolve("Work/04007EF01F8AE000")).resolve("state"), "prepared"),
            // Beside RomM's files but unmarked and unnamed by the file list: not RomM's either.
            Files.writeString(version.resolve("Imported.nup"), "build"),
            Files.writeString(dir.resolve(".nomedia"), ""),
        )
        val empty = Files.createDirectories(build.resolve("0100755017EE0000-work/android-nro"))
        val linked = Files.createSymbolicLink(dir.resolve("f36"), build)

        assertEquals(romm.toSet(), rommDownloadFiles(dir))
        dropRom(root, 35)

        romm.forEach { assertFalse("$it", Files.exists(it)) }
        player.forEach { assertTrue("$it", Files.exists(it)) }
        assertEquals("build", Files.readString(build.resolve("FANTASY LIFE i.nup")))
        assertTrue(Files.isDirectory(empty))
        assertTrue(Files.isSymbolicLink(linked))
        // Folders RomM made go once nothing is left in them; ones still holding a build stay.
        assertFalse(Files.exists(dir.resolve("disabled")))
        assertTrue(Files.isDirectory(version))
        assertEquals(emptySet<Path>(), rommDownloadFiles(dir))
    }

    @Test fun aBatterySaveRommDownloadedStaysWithTheDownloadRemoved() {
        val root = Files.createTempDirectory("remove-rom-save")
        val dir = Files.createDirectories(root.resolve("roms/40"))
        writeRomSpec(root, 40, RomBytes("Game.cue", emptyList(), 3, addOns = listOf(AddOn(8, "Game.srm", 3))))
        for (name in listOf("Game.cue", "Game.srm", "Game.SAV")) {
            Files.writeString(dir.resolve(name), "data")
            Files.writeString(dir.resolve("$name.verified"), "{}")
        }
        // A core that saves beside the game writes the player's progress into the file RomM put there.
        assertFalse(rommDownloadFiles(dir).any { it.fileName.toString() in setOf("Game.srm", "Game.SAV") })
        dropRom(root, 40)
        assertEquals("data", Files.readString(dir.resolve("Game.srm")))
        assertEquals("data", Files.readString(dir.resolve("Game.SAV")))
        assertFalse(Files.exists(dir.resolve("Game.cue")))
    }

    @Test fun aFolderRommLeftEmptyGoesWithTheDownload() {
        val root = Files.createTempDirectory("remove-rom-empty")
        val version = Files.createDirectories(root.resolve("roms/12/f3"))
        Files.writeString(version.resolve("Game.nsp"), "rom")
        Files.writeString(version.resolve("Game.nsp.verified"), "{}")
        dropRom(root, 12)
        assertFalse(Files.exists(root.resolve("roms/12")))
    }

    @Test fun dropRomRefusesALinkedGameDirectoryOrParent() {
        val root = Files.createTempDirectory("storage-rom-links")
        val actual = Files.createDirectories(root.resolve("actual/1234"))
        val file = Files.writeString(actual.resolve("game"), "keep")
        val parent = Files.createDirectory(root.resolve("roms"))
        val linked = Files.createSymbolicLink(parent.resolve("1234"), actual)
        assertTrue(runCatching { dropRom(root, 1234) }.exceptionOrNull() is java.io.IOException)
        assertTrue(Files.isSymbolicLink(linked))
        Files.delete(linked)
        Files.delete(parent)
        Files.createSymbolicLink(parent, actual.parent)
        assertTrue(runCatching { dropRom(root, 1234) }.exceptionOrNull() is java.io.IOException)
        assertEquals("keep", Files.readString(file))
    }

    @Test fun conversionAndNetworkBlipsStayOnTheSameLaunchAndReportTheirWaits() = runBlocking {
        val ops = ScriptedOps()
        ops.onPlatforms = { listOf(platform(3, "3ds")) }
        ops.onRoms = { page(rom("3ds", 3)) }
        val waits = mutableListOf<Long>()
        val harness = harness(ops, retry = RommReadRetry(pause = { waits += it }))
        var attempts = 0
        ops.onDownload = { _, name, root, ids, _, _ ->
            when (attempts++) {
                0 -> throw RommConversionPending(6)
                1 -> throw RommUnavailable("connection dropped")
                2 -> throw RommHttpException(503, "busy")
                else -> RommClient.romCacheFile(root, 1234, name, ids).also {
                    Files.createDirectories(it.parent)
                    Files.writeString(it, "hello-rom")
                }
            }
        }
        val activities = mutableListOf<GameActivity>()
        harness.library.observeActivity { _, activity -> activities += activity }
        try {
            val game = harness.library.listGames("3ds", GameQuery()).games.single()
            assertTrue(harness.library.ensureLocal(game) is LaunchTarget.ContentUri)
            assertEquals(4, attempts)
            assertEquals(listOf(6_000L, 1_000L, 2_000L), waits)
            assertTrue(GameActivity.PreparingOnServer in activities)
            assertEquals(2, activities.count { it == GameActivity.Retrying })
            assertFalse(GameActivity.Idle in activities)
        } finally {
            harness.library.disconnect()
            harness.wiring.cacheRoot.toFile().deleteRecursively()
            harness.wiring.dataRoot.toFile().deleteRecursively()
        }
    }

    @Test fun aLargeDownloadThatKeepsMovingResumesPastEveryStall() = runBlocking {
        val ops = ScriptedOps()
        ops.onPlatforms = { listOf(platform(3, "3ds")) }
        ops.onRoms = { page(rom("3ds", 3)) }
        val waits = mutableListOf<Long>()
        val harness = harness(ops, retry = RommReadRetry(pause = { waits += it }))
        var attempts = 0
        // Each try picks up where its partial file ended, gets a little further, then stalls.
        ops.downloadSteps = listOf(RomProgress.Receiving(100L, 1_000L))
        ops.onDownload = { _, name, root, ids, _, _ ->
            if (attempts++ < 8) {
                ops.downloadSteps = listOf(RomProgress.Receiving((attempts + 1) * 100L, 1_000L))
                throw RommUnavailable("timeout", java.net.SocketTimeoutException())
            }
            RommClient.romCacheFile(root, 1234, name, ids).also {
                Files.createDirectories(it.parent)
                Files.writeString(it, "hello-rom")
            }
        }
        try {
            val game = harness.library.listGames("3ds", GameQuery()).games.single()
            assertTrue(harness.library.ensureLocal(game) is LaunchTarget.ContentUri)
            assertEquals(9, attempts)
            assertTrue(waits.all { it == 1_000L })
        } finally {
            harness.library.disconnect()
            harness.wiring.cacheRoot.toFile().deleteRecursively()
            harness.wiring.dataRoot.toFile().deleteRecursively()
        }
    }

    @Test fun anAddOnCountsItsOwnProgressAfterAGameThatOverranItsSize() = runBlocking {
        val ops = ScriptedOps()
        ops.onPlatforms = { listOf(platform(3, "switch")) }
        ops.onRoms = { page(rom("switch", 3).copy(hasSimpleSingleFile = false, hasMultipleFiles = true, files = listOf(
            RomFileSummary(35, "game.nsp", 9, category = "game", isTopLevel = true),
            RomFileSummary(36, "update.nsp", 3_000, category = "update", isTopLevel = false),
        ))) }
        val waits = mutableListOf<Long>()
        val harness = harness(ops, retry = RommReadRetry(pause = { waits += it }))
        var addOnTries = 0
        // The game reports more than its listed size, so the shared bar runs ahead of the add-on.
        ops.downloadSteps = listOf(RomProgress.Receiving(5_000L, null))
        ops.onDownload = { _, name, root, ids, _, _ ->
            if (name == "update.nsp") {
                if (addOnTries++ < 8) {
                    ops.downloadSteps = listOf(RomProgress.Receiving((addOnTries + 1) * 100L, 3_000L))
                    throw RommUnavailable("timeout", java.net.SocketTimeoutException())
                }
            } else {
                ops.downloadSteps = listOf(RomProgress.Receiving(100L, 3_000L))
            }
            RommClient.romCacheFile(root, 1234, name, ids).also {
                Files.createDirectories(it.parent)
                Files.writeString(it, "x")
            }
        }
        try {
            val game = harness.library.listGames("switch", GameQuery()).games.single()
            // The fake files need not boot. Every add-on try that moved must have been retried.
            runCatching { harness.library.ensureLocal(game) }
            assertEquals(9, addOnTries)
            assertTrue(waits.all { it == 1_000L })
        } finally {
            harness.library.disconnect()
            harness.wiring.cacheRoot.toFile().deleteRecursively()
            harness.wiring.dataRoot.toFile().deleteRecursively()
        }
    }

    @Test fun cancellingServerPreparationDropsTheWaitAndClearsItsTile() = runBlocking {
        val ops = ScriptedOps()
        ops.onPlatforms = { listOf(platform(3, "3ds")) }
        ops.onRoms = { page(rom("3ds", 3)) }
        var attempts = 0
        ops.onDownload = { _, _, _, _, _, _ -> attempts++; throw RommConversionPending(20) }
        val waiting = CompletableDeferred<Unit>()
        val harness = harness(ops, retry = RommReadRetry(pause = { waiting.complete(Unit); CompletableDeferred<Unit>().await() }))
        val activities = mutableListOf<GameActivity>()
        harness.library.observeActivity { _, activity -> activities += activity }
        try {
            val game = harness.library.listGames("3ds", GameQuery()).games.single()
            var delivered = false
            val job = launch { harness.library.ensureLocal(game); delivered = true }
            waiting.await()
            assertEquals(GameActivity.PreparingOnServer, activities.last())
            job.cancelAndJoin()
            assertEquals(1, attempts)
            assertFalse(delivered)
            assertEquals(GameActivity.Idle, activities.last())
        } finally {
            harness.library.disconnect()
            harness.wiring.cacheRoot.toFile().deleteRecursively()
            harness.wiring.dataRoot.toFile().deleteRecursively()
        }
    }

    @Test fun detailsUseExplicitRolesAndAggregateMillisecondsThenStayCached() = runBlocking {
        val ops = ScriptedOps()
        var reads = 0
        val listed = rom("3ds", 3).copy(summary = " An adventure. ", genres = listOf("Platform", "Platform"),
            firstReleaseDate = 1437436800000, developers = listOf("M2"), publishers = listOf("Sega Games"), playerCount = "1-2")
        ops.onRom = { reads++; listed }
        val harness = harness(ops)
        val game = Game(ROMM_LIBRARY_ID, "1234", "nintendo-3ds", Availability.RemoteOnly, "Game")
        try {
            assertNull(harness.metadata.cachedDetails(game))
            harness.metadata.fetch(game) // The existing artwork path populates catalog facts.
            val details = harness.metadata.details(game)!!
            assertEquals(2015, details.releaseYear)
            assertEquals("M2", details.developer)
            assertEquals("Sega Games", details.publisher)
            assertEquals(listOf("Platform"), details.genres)
            assertEquals("1-2", details.players)
            assertEquals(details, harness.metadata.cachedDetails(game))
            assertEquals(details, harness.metadata.details(game))
            assertEquals(1, reads)
            assertNull(harness.metadata.details(game.copy(backendId = "local-folder")))
            val companies = listed.copy(developers = listOf("Sega Enterprises, Ltd.", " ", "Sega Enterprises, Ltd."),
                publishers = listOf("NEC Avenue, Ltd.", "Sega Enterprises, Ltd.")).toDetails()!!
            assertEquals("Sega Enterprises, Ltd.", companies.developer)
            assertEquals("NEC Avenue, Ltd. / Sega Enterprises, Ltd.", companies.publisher)
            assertNull(listed.copy(summary = null, genres = emptyList(), firstReleaseDate = Long.MAX_VALUE,
                developers = emptyList(), publishers = emptyList(), playerCount = "1").toDetails())
        } finally {
            harness.wiring.cacheRoot.toFile().deleteRecursively()
            harness.wiring.dataRoot.toFile().deleteRecursively()
        }
    }

    @Test fun cancellingDetailsDoesNotTurnCancellationIntoAMiss() = runBlocking {
        val ops = ScriptedOps()
        val harness = harness(ops)
        var returned = false
        try {
            val job = launch {
                coroutineContext.cancel()
                harness.metadata.details(Game(ROMM_LIBRARY_ID, "1234", "nintendo-3ds", Availability.RemoteOnly, "Game"))
                returned = true
            }
            job.join()
            assertTrue(job.isCancelled)
            assertFalse("Details must propagate cancellation instead of returning a miss", returned)
        } finally {
            harness.wiring.cacheRoot.toFile().deleteRecursively()
            harness.wiring.dataRoot.toFile().deleteRecursively()
        }
    }

    @Test fun detailsRestoreOfflineAndMissingCatalogEntriesNeverUseTheNetwork() = runBlocking {
        val ops = ScriptedOps()
        val harness = harness(ops)
        val game = Game(ROMM_LIBRARY_ID, "1234", "nintendo-3ds", Availability.RemoteOnly, "Game")
        var reads = 0
        ops.onRom = { reads++; throw RommUnavailable("offline") }
        try {
            RommCatalog(harness.wiring.data.catalogFile(), harness.wiring.origin)
                .rememberRoms(listOf(rom("3ds", 3).copy(summary = "Offline facts")))
            assertNull(harness.metadata.cachedDetails(game))
            assertEquals("Offline facts", harness.metadata.details(game)?.summary)
            val offline = RommWiring(harness.wiring.origin, RommTokenSource { error("Offline details must not read a token") },
                harness.wiring.cacheRoot, harness.wiring.dataRoot)
            offline.open = { _, _ -> error("Offline details must not open a client") }
            var current: RommWiring? = null
            val reconnecting = RommMetadata(RommGate { current })
            assertTrue(runCatching { reconnecting.details(game) }.exceptionOrNull() is PluginException.NotAuthenticated)
            current = offline
            assertEquals("Offline facts", reconnecting.details(game)?.summary)
            repeat(3) { assertNull(harness.metadata.details(game.copy(remoteKey = "5678"))) }
            assertEquals(0, reads)
            val gate = RommGate { harness.wiring }
            val catalog = gate.restoreCatalog()
            val fresh = RommMetadata(gate)
            catalog.rememberRoms(listOf(rom("3ds", 3))) // An upgraded catalog has no facts yet.
            assertNull(fresh.details(game))
            catalog.rememberRoms(listOf(rom("3ds", 3).copy(summary = "Refreshed facts")))
            assertEquals("Refreshed facts", fresh.details(game)?.summary)
        } finally {
            harness.wiring.cacheRoot.toFile().deleteRecursively()
            harness.wiring.dataRoot.toFile().deleteRecursively()
        }
    }

    @Test
    fun catalogSnapshotStripsArtworkCredentialsAndCorruptSnapshotsCanRefresh() = runBlocking {
        val ops = ScriptedOps()
        ops.onPlatforms = { listOf(platform(3, "3ds")) }
        ops.onRoms = { page(rom("3ds", 3).copy(
            pathCoverLarge = "/cover.png?token=rmm_secret&ts=1",
            screenshots = listOf("https://user:rmm_secret@romm.example/scene.png?api_key=rmm_secret"),
        )) }
        val harness = harness(ops)
        try {
            harness.library.listPlatforms()
            harness.library.listGames("3ds", GameQuery())
            assertFalse(cacheContains(harness.wiring.dataRoot, "rmm_secret"))
            val file = harness.wiring.data.catalogFile()
            Files.writeString(file, "{broken")
            val fresh = RommLibrary(RommGate { harness.wiring })
            fresh.listPlatforms()
            assertEquals("Super Mario", fresh.listGames("3ds", GameQuery()).games.single().label)
            ops.onHeartbeat = { throw RommUnavailable("offline") }
            val cold = RommLibrary(RommGate { harness.wiring })
            cold.connect()
            assertEquals("Super Mario", cold.listGames("3ds", GameQuery()).games.single().label)
        } finally {
            harness.wiring.cacheRoot.toFile().deleteRecursively()
            harness.wiring.dataRoot.toFile().deleteRecursively()
        }
    }

    @Test
    fun cachedGamesPublishBeforeSlowHeartbeatAndRegistrationWithoutStartingSaveSync() = runBlocking {
        val ops = ScriptedOps()
        ops.onPlatforms = { listOf(platform(3, "3ds")) }
        ops.onRoms = { page(rom("3ds", 3)) }
        val harness = harness(ops)
        val heartbeat = CompletableDeferred<Unit>()
        val allowHeartbeat = CompletableDeferred<Unit>()
        val registering = CompletableDeferred<Unit>()
        val allowRegister = CompletableDeferred<Unit>()
        val synced = CompletableDeferred<Unit>()
        val cold = RommLibrary(RommGate { harness.wiring })
        try {
            harness.library.listPlatforms()
            harness.library.listGames("3ds", GameQuery())
            val save = harness.wiring.data.slotFile(1234, "main")
            Files.createDirectories(save.parent)
            Files.write(save, byteArrayOf(1, 2, 3))
            ops.onHeartbeat = { heartbeat.complete(Unit); allowHeartbeat.await(); Heartbeat("5.4.0") }
            ops.onRegister = { _, _, version ->
                registering.complete(Unit)
                allowRegister.await()
                RegisteredDevice("device-1", version)
            }
            ops.onSync = { _, _, _, _ -> synced.complete(Unit); error("Test ends at the sync boundary") }
            ops.onRoms = { page(rom("3ds", 3).copy(name = "Refreshed online")) }
            val publications = mutableListOf<String>()
            val job = launch {
                refreshRommCatalog(cold, cached = {
                    assertFalse(rommCatalogLive(cold))
                    publications += it.games.single().label
                }) {
                    cold.connect()
                    cold.listPlatforms()
                    publications += cold.listGames("3ds", GameQuery()).games.single().label
                }
            }
            withTimeout(2_000) { heartbeat.await() }
            assertEquals(listOf("Super Mario"), publications)
            assertFalse(job.isCompleted)
            assertFalse(synced.isCompleted)
            allowHeartbeat.complete(Unit)
            withTimeout(2_000) { registering.await() }
            assertFalse(synced.isCompleted)
            assertEquals(listOf("Super Mario"), publications)
            allowRegister.complete(Unit)
            withTimeout(2_000) { job.join(); synced.await() }
            assertEquals(listOf("Super Mario", "Refreshed online"), publications)
            assertTrue(rommCatalogLive(cold))
        } finally {
            cold.disconnect()
            harness.wiring.cacheRoot.toFile().deleteRecursively()
            harness.wiring.dataRoot.toFile().deleteRecursively()
        }
    }

    @Test
    fun unavailableServerUsesTheAlreadyPublishedSnapshotAndMissingCredentialsNeverPublishIt() = runBlocking {
        val ops = ScriptedOps()
        ops.onPlatforms = { listOf(platform(3, "3ds")) }
        ops.onRoms = { page(rom("3ds", 3)) }
        val harness = harness(ops)
        try {
            harness.library.listPlatforms()
            harness.library.listGames("3ds", GameQuery())
            var published = false
            ops.onHeartbeat = { assertTrue(published); throw RommUnavailable("unreachable") }
            val cold = RommLibrary(RommGate { harness.wiring })
            refreshRommCatalog(cold, cached = { published = true }) {
                cold.connect()
                assertEquals("Super Mario", cold.listGames("3ds", GameQuery()).games.single().label)
                assertFalse(rommCatalogLive(cold))
            }
            val signedOut = RommWiring(harness.wiring.origin, RommTokenSource { null }, harness.wiring.cacheRoot, harness.wiring.dataRoot)
            signedOut.open = { _, _ -> error("A missing token cannot open a session") }
            val failure = runCatching {
                refreshRommCatalog(RommLibrary(RommGate { signedOut }), cached = { error("Signed out must not publish") }) {
                    error("Signed out must not refresh")
                }
            }.exceptionOrNull()
            assertTrue(failure is PluginException.NotAuthenticated)
            ops.onHeartbeat = { throw RommUnauthorized("expired") }
            val refused = RommLibrary(RommGate { harness.wiring })
            assertTrue(runCatching {
                refreshRommCatalog(refused, cached = {}) { refused.connect() }
            }.exceptionOrNull() is PluginException.NotAuthenticated)
            assertFalse(rommCatalogLive(refused))
        } finally {
            harness.wiring.cacheRoot.toFile().deleteRecursively()
            harness.wiring.dataRoot.toFile().deleteRecursively()
        }
    }

    @Test
    fun cancellingARefreshFlushesItsMetadataWithoutReplacingAnIncompleteListing() = runBlocking {
        val ops = ScriptedOps()
        ops.onPlatforms = { listOf(platform(3, "3ds").copy(romCount = 2)) }
        val first = rom("3ds", 3)
        val second = first.copy(id = 5678, name = "Luigi")
        ops.onRoms = { RomPage(listOf(first, second), 2, 50, 0) }
        val harness = harness(ops)
        try {
            harness.library.listPlatforms()
            harness.library.listGames("3ds", GameQuery())
            val read = CompletableDeferred<Unit>()
            ops.onRoms = { RomPage(listOf(first.copy(name = "Renamed")), 2, 1, 0) }
            val job = launch {
                refreshRommCatalog(harness.library, cached = {}) {
                    harness.library.listGames("3ds", GameQuery(limit = 1))
                    read.complete(Unit)
                    CompletableDeferred<Unit>().await()
                }
            }
            withTimeout(2_000) { read.await() }
            job.cancelAndJoin()
            val cold = RommCatalog(harness.wiring.data.catalogFile(), harness.wiring.origin).also { it.restore() }
            assertEquals(listOf(1234L, 5678L), cold.listing(3)!!.map { it.id })
            assertEquals("Renamed", cold.rom("1234")!!.name)
        } finally {
            harness.wiring.cacheRoot.toFile().deleteRecursively()
            harness.wiring.dataRoot.toFile().deleteRecursively()
        }
    }

    @Test
    fun aRealStalledHttpHeartbeatDoesNotDelayCachedPublicationAndCancelsCleanly() = runBlocking {
        val server = TinyServer(concurrent = true)
        val root = Files.createTempDirectory("romm-stalled-start")
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val wiring = RommWiring(server.origin, RommTokenSource { "rmm_test" }, root.resolve("cache"), root.resolve("data"))
        val library = RommLibrary(RommGate { wiring })
        var job: kotlinx.coroutines.Job? = null
        try {
            val catalog = RommCatalog(wiring.data.catalogFile(), wiring.origin)
            catalog.beginRefresh()
            catalog.rememberPlatforms(listOf(platform(3, "3ds")))
            catalog.rememberPage(3, RomQuery(), page(rom("3ds", 3)), true)
            catalog.finishRefresh()
            server.route("GET", "/api/heartbeat") { exchange, _ ->
                entered.countDown()
                release.await(5, TimeUnit.SECONDS)
                json(exchange, 200, """{"SYSTEM":{"VERSION":"5.4.0"}}""")
            }
            val published = CompletableDeferred<RommCatalogSnapshot>()
            job = launch {
                refreshRommCatalog(library, cached = { published.complete(it) }) { library.connect() }
            }
            val saved = withTimeout(2_000) { published.await() }
            assertEquals("Super Mario", saved.games.single().label)
            assertTrue(kotlinx.coroutines.runInterruptible(kotlinx.coroutines.Dispatchers.IO) { entered.await(2, TimeUnit.SECONDS) })
            assertFalse(job.isCompleted)
            assertFalse(rommCatalogLive(library))
            withTimeout(2_000) { job.cancelAndJoin() }
            assertEquals(listOf("/api/heartbeat"), server.recorded.map { it.path })
            // The same persisted snapshot also works when the TCP connection is refused.
            release.countDown()
            server.close()
            val refused = RommLibrary(RommGate { wiring })
            refreshRommCatalog(refused, cached = { assertEquals(saved.games, it.games) }) {
                refused.connect()
                assertEquals("Super Mario", refused.listGames("3ds", GameQuery()).games.single().label)
            }
            refused.disconnect()
        } finally {
            release.countDown()
            job?.cancelAndJoin()
            library.disconnect()
            server.close()
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun anInterruptedNewSystemDoesNotHidePreviouslySavedSystemsAtStartup() = runBlocking {
        val ops = ScriptedOps()
        val harness = harness(ops)
        try {
            val catalog = RommCatalog(harness.wiring.data.catalogFile(), harness.wiring.origin)
            catalog.beginRefresh()
            catalog.rememberPlatforms(listOf(platform(3, "3ds"), platform(4, "snes")))
            catalog.rememberPage(3, RomQuery(), page(rom("3ds", 3)), true)
            catalog.rememberPage(4, RomQuery(limit = 1), RomPage(listOf(rom("snes", 4).copy(id = 9)), 2, 1, 0), false)
            catalog.finishRefresh()
            var published = false
            ops.onHeartbeat = { assertTrue(published); throw RommUnavailable("offline") }
            refreshRommCatalog(harness.library, cached = {
                assertEquals(listOf("1234"), it.games.map { game -> game.remoteKey })
                assertFalse(rommCatalogLive(harness.library))
                published = true
            }) { harness.library.connect() }
            assertTrue(published)
        } finally {
            harness.wiring.cacheRoot.toFile().deleteRecursively()
            harness.wiring.dataRoot.toFile().deleteRecursively()
        }
    }

    @Test
    fun cachedSnapshotUsesVerifiedMarkersWithoutRehashingRomBytes() = runBlocking {
        val ops = ScriptedOps()
        val harness = harness(ops)
        try {
            val listed = rom("3ds", 3).copy(files = listOf(RomFileSummary(7, "mario.cci", 9, md5Hash = "0".repeat(32))))
            val catalog = RommCatalog(harness.wiring.data.catalogFile(), harness.wiring.origin)
            catalog.beginRefresh()
            catalog.rememberPlatforms(listOf(platform(3, "3ds")))
            catalog.rememberPage(3, RomQuery(), page(listed), true)
            catalog.finishRefresh()
            val spec = listed.bytes()
            val target = RommClient.romCacheFile(harness.wiring.romRoot, listed.id, spec.fileName, spec.fileIds)
            Files.createDirectories(target.parent)
            Files.write(target, ByteArray(9))
            val marker = target.resolveSibling(target.fileName.toString() + ".verified")
            // A deliberately stale marker proves the early pass does not read/hash the ROM.
            // The live listing must still detect the bytes' mismatch.
            Files.writeString(marker, """{"size":9,"md5":"${spec.md5}"}""")
            var published = false
            ops.onHeartbeat = { assertTrue(published); Heartbeat("5.4.0") }
            ops.onPlatforms = { listOf(platform(3, "3ds")) }
            ops.onRoms = { page(listed) }
            refreshRommCatalog(harness.library, cached = {
                assertEquals(Availability.Cached, it.games.single().availability)
                published = true
            }) {
                harness.library.connect()
                harness.library.listPlatforms()
                assertEquals(Availability.RemoteOnly, harness.library.listGames("3ds", GameQuery()).games.single().availability)
            }
            Files.delete(marker)
            assertEquals(Availability.RemoteOnly, cacheAvailability(harness.wiring.romRoot, listed, verifyBytes = false))
            Files.writeString(marker, """{"size":9,"md5":"${spec.md5}"}""")
            Files.write(target.resolveSibling(target.fileName.toString() + ".partial"), byteArrayOf(1))
            assertEquals(Availability.RemoteOnly, cacheAvailability(harness.wiring.romRoot, listed, verifyBytes = false))
            Files.delete(target.resolveSibling(target.fileName.toString() + ".partial"))
            Files.write(target, ByteArray(4))
            assertEquals(Availability.RemoteOnly, cacheAvailability(harness.wiring.romRoot, listed, verifyBytes = false))
        } finally {
            harness.library.disconnect()
            harness.wiring.cacheRoot.toFile().deleteRecursively()
            harness.wiring.dataRoot.toFile().deleteRecursively()
        }
    }

    @Test fun backgroundSaveChecksOnlyReturnVerifiedLocalRomsWithoutNetworkOrAdoption() = runBlocking {
        val ops = ScriptedOps()
        ops.onHeartbeat = { error("No network for a receipt check") }
        ops.onDownload = { _, _, _, _, _, _ -> error("No download for a receipt check") }
        val harness = harness(ops)
        try {
            val game = Game(ROMM_LIBRARY_ID, "1234", "nintendo-3ds", Availability.Cached, "Game")
            val spec = RomBytes("game.cci", emptyList(), 9, "0".repeat(32))
            writeRomSpec(harness.wiring.romRoot, 1234, spec)
            assertNull(cachedRommSaveTarget(harness.library, game))
            val file = RommClient.romCacheFile(harness.wiring.romRoot, 1234, spec.fileName, spec.fileIds)
            Files.createDirectories(file.parent)
            Files.write(file, ByteArray(9))
            val marker = file.resolveSibling("${file.fileName}.verified")
            Files.writeString(marker, "{\"size\":9,\"md5\":\"${spec.md5}\"}")
            assertTrue(cachedRommSaveTarget(harness.library, game) is LaunchTarget.ContentUri)
            Files.delete(marker)
            assertNull(cachedRommSaveTarget(harness.library, game))
            assertFalse(Files.exists(marker))
        } finally {
            harness.wiring.cacheRoot.toFile().deleteRecursively()
            harness.wiring.dataRoot.toFile().deleteRecursively()
        }
    }

    @Test fun backgroundSaveChecksSkipAnActiveRomDownloadInsteadOfWaitingForItsLock() = runBlocking {
        val ops = ScriptedOps()
        ops.onPlatforms = { listOf(platform(3, "3ds")) }
        ops.onRoms = { page(rom("3ds", 3)) }
        val started = CompletableDeferred<Unit>()
        ops.onDownload = { _, _, _, _, _, _ -> started.complete(Unit); CompletableDeferred<Path>().await() }
        val harness = harness(ops)
        val game = harness.library.listGames("3ds", GameQuery()).games.single()
        val dir = Files.createDirectories(harness.wiring.romRoot.resolve("roms/1234/f297-303"))
        val partial = Files.writeString(dir.resolve("mario.cci.partial"), "pending")
        val download = launch { harness.library.ensureLocal(game) }
        try {
            withTimeout(2_000) { started.await() }
            assertNull(withTimeout(2_000) { cachedRommSaveTarget(harness.library, game) })
            assertEquals(Availability.RemoteOnly, cacheAvailability(harness.wiring.romRoot, rom("3ds", 3)))
            assertEquals("pending", Files.readString(partial))
            assertTrue(download.isActive)
            download.cancelAndJoin()
            assertNull(withTimeout(2_000) { cachedRommSaveTarget(harness.library, game) })
        } finally {
            download.cancelAndJoin()
            harness.wiring.cacheRoot.toFile().deleteRecursively()
            harness.wiring.dataRoot.toFile().deleteRecursively()
        }
    }

    @Test
    fun systemsLastReportedEmptyDoNotResurrectOldCachedGames() = runBlocking {
        val ops = ScriptedOps()
        val harness = harness(ops)
        try {
            val catalog = RommCatalog(harness.wiring.data.catalogFile(), harness.wiring.origin)
            catalog.beginRefresh()
            catalog.rememberPlatforms(listOf(platform(3, "3ds")))
            catalog.rememberPage(3, RomQuery(), page(rom("3ds", 3)), true)
            catalog.finishRefresh()
            // The host skips a live zero-count system, so its previous listing remains on disk.
            catalog.rememberPlatforms(listOf(platform(3, "3ds").copy(romCount = 0), platform(4, "snes")))
            var published = false
            ops.onHeartbeat = { assertTrue(published); throw RommUnavailable("offline") }
            refreshRommCatalog(harness.library, cached = {
                assertTrue(it.games.isEmpty())
                published = true
            }) { harness.library.connect() }
            assertTrue(published)
        } finally {
            harness.wiring.cacheRoot.toFile().deleteRecursively()
            harness.wiring.dataRoot.toFile().deleteRecursively()
        }
    }

    @Test
    fun cancellingDownloadClearsItsActivityAndDoesNotProduceATarget() = runBlocking {
        val ops = ScriptedOps()
        ops.onPlatforms = { listOf(platform(3, "3ds")) }
        ops.onRoms = { page(rom("3ds", 3)) }
        val started = CompletableDeferred<Unit>()
        val finished = CompletableDeferred<Unit>()
        ops.onDownload = { _, _, _, _, _, _ ->
            started.complete(Unit)
            try { CompletableDeferred<Path>().await() } finally { finished.complete(Unit) }
        }
        val harness = harness(ops)
        try {
            val game = harness.library.listGames("3ds", GameQuery()).games.single()
            val activities = mutableListOf<GameActivity>()
            harness.library.observeActivity { _, activity -> activities += activity }
            var delivered = false
            val job = launch {
                harness.library.ensureLocal(game)
                delivered = true
            }
            withTimeout(2_000) { started.await() }
            job.cancelAndJoin()
            assertTrue(finished.isCompleted)
            assertFalse(delivered)
            assertEquals(GameActivity.Idle, activities.last())
        } finally {
            harness.wiring.cacheRoot.toFile().deleteRecursively()
            harness.wiring.dataRoot.toFile().deleteRecursively()
        }
    }

    @Test
    fun coldOfflineCatalogRetainsTitlesArtAndVerifiedLaunchesThenRefreshes() = runBlocking {
        val ops = ScriptedOps()
        val listed = rom("3ds", 3).copy(pathCoverLarge = "/assets/cover.jpg")
        ops.onPlatforms = { listOf(platform(3, "3ds")) }
        ops.onRoms = { page(listed) }
        val harness = harness(ops)
        try {
            harness.library.listPlatforms()
            val game = harness.library.listGames("3ds", GameQuery()).games.single()
            val spec = listed.bytes()
            val target = RommClient.romCacheFile(harness.wiring.romRoot, listed.id, spec.fileName, spec.fileIds)
            Files.createDirectories(target.parent)
            Files.write(target, ByteArray(9))
            Files.writeString(target.resolveSibling(target.fileName.toString() + ".verified"),
                """{"size":9,"md5":"${app.foldcade.romm.md5File(target)}"}""")
            writeRomSpec(harness.wiring.romRoot, listed.id, spec)
            ops.onHeartbeat = { throw RommUnavailable("offline") }
            ops.onPlatforms = { error("offline listing must use disk") }
            ops.onRoms = { error("offline listing must use disk") }
            // A new gate simulates a new process using the same data roots.
            val gate = RommGate { harness.wiring }
            val cold = RommLibrary(gate)
            cold.connect()
            assertEquals("3ds", cold.listPlatforms().single().platformId)
            val cached = cold.listGames("3ds", GameQuery()).games.single()
            assertFalse("A cold offline cache is not a live report", rommCatalogLive(cold))
            assertEquals(game.label, cached.label)
            assertEquals(Availability.Cached, cached.availability)
            assertEquals("Super Mario", RommMetadata(gate).cached(cached)?.title)
            assertTrue(RommMetadata(gate).cached(cached)!!.artwork.isNotEmpty())
            assertTrue(cold.ensureLocal(cached) is LaunchTarget.ContentUri)

            ops.onHeartbeat = { Heartbeat("5.4.0") }
            ops.onPlatforms = { listOf(platform(3, "3ds")) }
            ops.onRoms = { page(listed.copy(name = "Renamed online")) }
            cold.connect()
            cold.listPlatforms()
            assertEquals("Renamed online", cold.listGames("3ds", GameQuery()).games.single().label)
            assertTrue(rommCatalogLive(cold))
            // Even with live platforms, one cached game page leaves the whole report incomplete.
            ops.onRoms = { throw RommUnavailable("went offline while listing") }
            cold.listGames("3ds", GameQuery())
            assertFalse(rommCatalogLive(cold))
        } finally {
            harness.library.disconnect()
            harness.wiring.cacheRoot.toFile().deleteRecursively()
            harness.wiring.dataRoot.toFile().deleteRecursively()
        }
    }

    @Test
    fun aFinishedRomWithoutItsMarkerStillLaunchesOffline() = runBlocking {
        val ops = ScriptedOps()
        val listed = rom("3ds", 3)
        ops.onPlatforms = { listOf(platform(3, "3ds")) }
        ops.onRoms = { page(listed) }
        val harness = harness(ops)
        try {
            harness.library.listPlatforms()
            val game = harness.library.listGames("3ds", GameQuery()).games.single()
            val spec = listed.bytes()
            val target = RommClient.romCacheFile(harness.wiring.romRoot, listed.id, spec.fileName, spec.fileIds)
            Files.createDirectories(target.parent)
            Files.write(target, ByteArray(9))
            writeRomSpec(harness.wiring.romRoot, listed.id, spec)
            ops.onHeartbeat = { throw RommUnavailable("offline") }
            ops.onDownload = { _, _, _, _, _, _ -> error("offline launch must not download") }
            val cold = RommLibrary(RommGate { harness.wiring })
            cold.connect()
            assertTrue(cold.ensureLocal(game) is LaunchTarget.ContentUri)
            assertTrue(RommClient.isVerifiedRom(target, spec.expectedSize, spec.md5))

            Files.write(target, ByteArray(4))
            Files.deleteIfExists(target.resolveSibling(target.fileName.toString() + ".verified"))
            assertTrue(runCatching { cold.ensureLocal(game) }.isFailure)
            assertFalse(RommClient.isVerifiedRom(target, spec.expectedSize, spec.md5))
        } finally {
            harness.library.disconnect()
            harness.wiring.cacheRoot.toFile().deleteRecursively()
            harness.wiring.dataRoot.toFile().deleteRecursively()
        }
    }

    @Test
    fun aMismatchedFileDoesNotShowAsOnDevice() {
        val root = Files.createTempDirectory("rom-badge")
        try {
            val listed = rom("3ds", 3)
            val spec = listed.bytes()
            val target = RommClient.romCacheFile(root, listed.id, spec.fileName, spec.fileIds)
            Files.createDirectories(target.parent)
            Files.write(target, ByteArray(4))
            assertEquals(Availability.RemoteOnly, cacheAvailability(root, listed))
            Files.write(target, ByteArray(9))
            assertEquals(Availability.Cached, cacheAvailability(root, listed))
            val wrongHash = listed.copy(files = listOf(RomFileSummary(7, "mario.cci", 9, md5Hash = "0".repeat(32))))
            assertEquals(Availability.RemoteOnly, cacheAvailability(root, wrongHash))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun aListedGameCarriesRommsSizeForItsDownload() {
        val root = Files.createTempDirectory("rom-size")
        try {
            val listed = rom("3ds", 3).copy(fsSizeBytes = 512L * 1024 * 1024)
            assertEquals(512L * 1024 * 1024, listed.toGame(root, emptyList()).sizeBytes)
            // RomM reports nothing for a ROM it has not sized; the hero then shows no size.
            assertEquals(null, listed.copy(fsSizeBytes = 0).toGame(root, emptyList()).sizeBytes)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun removingADownloadPutsTheGameBackOnTheServerAndKeepsItsSaves() = runBlocking {
        val ops = ScriptedOps()
        val listed = rom("3ds", 3)
        ops.onPlatforms = { listOf(platform(3, "3ds")) }
        ops.onRoms = { page(listed) }
        val harness = harness(ops)
        try {
            harness.library.listPlatforms()
            val spec = listed.bytes()
            val target = RommClient.romCacheFile(harness.wiring.romRoot, listed.id, spec.fileName, spec.fileIds)
            Files.createDirectories(target.parent)
            Files.write(target, ByteArray(9))
            writeRomSpec(harness.wiring.romRoot, listed.id, spec)
            val save = harness.wiring.data.slotFile(listed.id, "main")
            Files.createDirectories(save.parent)
            Files.write(save, "progress".toByteArray())
            val game = harness.library.listGames("3ds", GameQuery()).games.single()
            assertEquals(Availability.Cached, game.availability)

            harness.library.removeLocal(game)

            assertFalse(Files.exists(target.parent))
            assertNull(readRomSpec(harness.wiring.romRoot, listed.id))
            assertEquals("progress", String(Files.readAllBytes(save)))
            assertEquals(Availability.RemoteOnly, harness.library.listGames("3ds", GameQuery()).games.single().availability)
            // Nothing left to delete is not a failure.
            harness.library.removeLocal(game)
        } finally {
            harness.library.disconnect()
            harness.wiring.cacheRoot.toFile().deleteRecursively()
            harness.wiring.dataRoot.toFile().deleteRecursively()
        }
    }

    @Test
    fun aDeleteWaitsForTheDownloadUnderWay() = runBlocking {
        val ops = ScriptedOps()
        val listed = rom("3ds", 3)
        ops.onPlatforms = { listOf(platform(3, "3ds")) }
        ops.onRoms = { page(listed) }
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        ops.onDownload = { _, fileName, root, ids, _, _ ->
            started.complete(Unit)
            release.await()
            RommClient.romCacheFile(root, listed.id, fileName, ids).also {
                Files.createDirectories(it.parent)
                Files.write(it, ByteArray(9))
            }
        }
        val harness = harness(ops)
        try {
            harness.library.listPlatforms()
            val game = harness.library.listGames("3ds", GameQuery()).games.single()
            val download = launch { harness.library.ensureLocal(game) }
            withTimeout(2_000) { started.await() }
            var deleted = false
            val delete = launch {
                harness.library.removeLocal(game)
                deleted = true
            }
            yield()
            assertFalse(deleted)
            release.complete(Unit)
            withTimeout(2_000) { download.join(); delete.join() }
            assertTrue(deleted)
            assertEquals(Availability.RemoteOnly, harness.library.listGames("3ds", GameQuery()).games.single().availability)
        } finally {
            harness.library.disconnect()
            harness.wiring.cacheRoot.toFile().deleteRecursively()
            harness.wiring.dataRoot.toFile().deleteRecursively()
        }
    }

    @Test
    fun offlineFallbackDoesNotHideAuthenticationFailureOrMixServers() = runBlocking {
        val ops = ScriptedOps()
        ops.onPlatforms = { listOf(platform(3, "3ds")) }
        ops.onRoms = { page(rom("3ds", 3)) }
        val harness = harness(ops)
        try {
            harness.library.listPlatforms()
            harness.library.listGames("3ds", GameQuery())
            ops.onHeartbeat = { throw RommUnauthorized("expired") }
            assertTrue(runCatching { RommLibrary(RommGate { harness.wiring }).connect() }.exceptionOrNull() is PluginException.NotAuthenticated)
            val other = RommWiring("https://different.example", RommTokenSource { "rmm_other" }, harness.wiring.cacheRoot, harness.wiring.dataRoot)
            other.open = { _, _ -> ops }
            ops.onHeartbeat = { throw RommUnavailable("offline") }
            assertTrue(runCatching { RommLibrary(RommGate { other }).connect() }.exceptionOrNull() is PluginException.Unavailable)
        } finally {
            harness.wiring.cacheRoot.toFile().deleteRecursively()
            harness.wiring.dataRoot.toFile().deleteRecursively()
        }
    }

    @Test
    fun searchesAndInterruptedPaginationKeepThePreviousCompleteOfflineListing() = runBlocking {
        val ops = ScriptedOps()
        val first = rom("3ds", 3)
        val second = first.copy(id = 5678, name = "Luigi")
        ops.onPlatforms = { listOf(platform(3, "3ds").copy(romCount = 2)) }
        ops.onRoms = { RomPage(listOf(first, second), 2, 50, 0) }
        val harness = harness(ops)
        try {
            harness.library.listPlatforms()
            harness.library.listGames("3ds", GameQuery())
            ops.onRoms = { page(first) }
            harness.library.listGames("3ds", GameQuery(text = "Mario"))
            ops.onRoms = { RomPage(listOf(first), 2, 1, 0) }
            harness.library.listGames("3ds", GameQuery(limit = 1))
            ops.onHeartbeat = { throw RommUnavailable("offline") }
            val cold = RommLibrary(RommGate { harness.wiring })
            cold.connect()
            val page1 = cold.listGames("3ds", GameQuery(limit = 1))
            assertEquals(listOf("1234"), page1.games.map { it.remoteKey })
            assertEquals(1, page1.nextOffset)
            assertEquals(2, page1.total)
            assertEquals("5678", cold.listGames("3ds", GameQuery(offset = 1)).games.single().remoteKey)
            assertEquals("Luigi", cold.listGames("3ds", GameQuery(text = "luigi")).games.single().label)
        } finally {
            harness.wiring.cacheRoot.toFile().deleteRecursively()
            harness.wiring.dataRoot.toFile().deleteRecursively()
        }
    }

    @Test
    fun slugsStayPutUnlessABuiltInAliasAlreadyClaimsThem() = runBlocking {
        val ops = ScriptedOps()
        ops.onPlatforms = { listOf(platform(3, "3ds"), platform(4, "snes"), platform(5, "nes")) }
        ops.onRoms = { query ->
            val slug = when (query.platformIds.single()) {
                3L -> "3ds"
                4L -> "snes"
                else -> "nes"
            }
            page(rom(slug, query.platformIds.single()))
        }
        val definitions = listOf(aliasPlatform("nintendo-3ds", setOf("3ds", "n3ds")))
        val harness = harness(ops, definitions)
        val listed = harness.library.listPlatforms().map { it.platformId }
        assertEquals(listOf("nintendo-3ds", "snes", "nes"), listed)
        assertEquals("nintendo-3ds", harness.library.listGames("nintendo-3ds", GameQuery()).games.single().platformId)
        assertEquals("snes", harness.library.listGames("snes", GameQuery()).games.single().platformId)
        assertEquals("nes", harness.library.listGames("nes", GameQuery()).games.single().platformId)
        assertTrue(harness.library.listGames("super-nintendo", GameQuery()).games.isEmpty())
    }

    @Test
    fun metadataComesFromTheListedRomAndNotFromAnotherBackend() = runBlocking {
        val ops = ScriptedOps()
        val mario = rom("3ds", 3).copy(
            pathCoverLarge = "/assets/cover/large.jpg",
            pathCoverSmall = "/assets/cover/small.jpg",
        )
        ops.onPlatforms = { listOf(platform(3, "3ds")) }
        ops.onRoms = { page(mario) }
        val harness = harness(ops)
        val game = harness.library.listGames("3ds", GameQuery(text = "mario")).games.single()
        assertEquals("1234", game.remoteKey)
        val meta = harness.metadata.cached(game)
        assertEquals("Super Mario", meta?.title)
        assertEquals(
            "http://romm.example/assets/cover/large.jpg",
            meta?.artwork?.first()?.uri,
        )
        assertFalse(meta!!.artwork.any { it.uri.contains("rmm_") })
        assertEquals(
            "https://cdn.example/cover.jpg?w=200",
            absoluteHttp(
                "http://192.168.1.20",
                "https://user:s3cret-token@cdn.example/cover.jpg?access_token=s3cret-token&w=200",
            ),
        )
        assertEquals(
            "http://192.168.1.20/assets/cover.jpg",
            absoluteHttp("http://192.168.1.20", "/assets/cover.jpg?token=rmm_secret"),
        )
        // RomM 5.3.1 stamps covers with an unencoded date and time.
        assertEquals(
            "https://romm.example/assets/romm/resources/roms/1/9/cover/big.png?ts=2026-10-03%2004:20:36",
            absoluteHttp("https://romm.example", "/assets/romm/resources/roms/1/9/cover/big.png?ts=2026-10-03 04:20:36"),
        )
        assertEquals(
            "http://192.168.1.20/assets/Pok%C3%A9mon%20Blue.png?a=%2Fb&c=d%25",
            absoluteHttp("http://192.168.1.20", "/assets/Pokémon%20Blue.png?a=%2Fb&c=d%"),
        )
        // The server's own cover wins over its scraper's address on another host.
        val stamped = rom("3ds", 3).copy(
            pathCoverLarge = "/assets/cover/big.png?ts=2026-10-03 04:20:36",
            urlCover = "https://images.igdb.com/igdb/image/upload/t_1080p/co1xpx.jpg",
        ).toMeta("https://romm.example")
        assertEquals(
            "https://romm.example/assets/cover/big.png?ts=2026-10-03%2004:20:36",
            stamped.artwork.single { it.role == ArtworkRole.Cover }.uri,
        )
        val stripped = rom("3ds", 3).copy(
            pathCoverLarge = null,
            urlCover = "https://cdn.example/cover.jpg?token=rmm_secret",
        ).toMeta("http://192.168.1.20")
        assertEquals("https://cdn.example/cover.jpg", stripped.artwork.single().uri)
        assertFalse(stripped.artwork.single().uri.contains("rmm_"))
        assertFalse(stripped.artwork.single().uri.contains("s3cret"))
        val shot = rom("3ds", 3).copy(screenshots = listOf("/assets/shots/1.jpg", "/assets/shots/2.jpg"))
            .toMeta("http://192.168.1.20")
        assertEquals(
            listOf(Artwork(ArtworkRole.Screenshot, "http://192.168.1.20/assets/shots/1.jpg")),
            shot.artwork.filter { it.role == ArtworkRole.Screenshot },
        )
        val other = game.copy(backendId = "local-folder")
        assertNull(harness.metadata.cached(other))
        assertNull(harness.metadata.fetch(other))
        val moonlight = game.copy(backendId = "moonlight")
        assertNull(harness.metadata.cached(moonlight))
        assertNull(harness.metadata.fetch(moonlight))
    }

    @Test
    fun achievementsJoinTheUsersProgressOnTheBadgeId() = runBlocking {
        val ops = ScriptedOps()
        ops.onRom = { rom("genesis", 2).copy(raId = 120, achievements = twoAchievements) }
        ops.onMe = {
            RommUser(
                raUsername = "player",
                progress = listOf(RaGameProgress(120, 2, 1, 1, earnedBadgeIds = setOf("25175"))),
            )
        }
        val game = Game(ROMM_LIBRARY_ID, "1234", "genesis", Availability.LocalOnly, "Gunstar")
        val found = harness(ops).metadata.achievements(game)!!
        assertTrue(found.progressKnown)
        assertEquals(listOf("Stage One", "Stage Two"), found.achievements.map { it.title })
        assertEquals(listOf(true, false), found.achievements.map { it.earned })
        // Earned badges in colour, the rest locked, both from the RomM server.
        assertEquals("http://romm.example/badges/25175.png", found.achievements[0].badge)
        assertEquals("http://romm.example/badges/25176_lock.png", found.achievements[1].badge)
    }

    @Test
    fun achievementsWithoutProgressStillListAndNeverAskForASignIn() = runBlocking {
        val ops = ScriptedOps()
        ops.onRom = { rom("genesis", 2).copy(raId = 120, achievements = twoAchievements) }
        val game = Game(ROMM_LIBRARY_ID, "1234", "genesis", Availability.LocalOnly, "Gunstar")
        // The default fake refuses /api/users/me the way a token without me.read is refused.
        val refused = harness(ops).metadata.achievements(game)!!
        assertFalse(refused.progressKnown)
        assertEquals(2, refused.achievements.size)
        assertFalse(refused.achievements.any { it.earned })
        assertEquals("http://romm.example/badges/25176.png", refused.achievements[1].badge)

        ops.onMe = { RommUser(raUsername = null, progress = emptyList()) }
        assertFalse(harness(ops).metadata.achievements(game)!!.progressKnown)

        // Linked, with nothing earned on this game yet, is known progress.
        ops.onMe = { RommUser(raUsername = "player", progress = emptyList()) }
        val none = harness(ops).metadata.achievements(game)!!
        assertTrue(none.progressKnown)
        assertFalse(none.achievements.any { it.earned })
    }

    @Test
    fun aRomWithoutAchievementsAndAnotherLibrarysGameHaveNone() = runBlocking {
        val ops = ScriptedOps()
        ops.onRom = { rom("3ds", 3) }
        val harness = harness(ops)
        assertNull(harness.metadata.achievements(Game(ROMM_LIBRARY_ID, "1234", "3ds", Availability.LocalOnly, "Mario")))
        assertNull(harness.metadata.achievements(Game("local-folder", "1234", "3ds", Availability.LocalOnly, "Mario")))
    }

    @Test
    fun metadataUsesTheRomIdAndSearchesByTitleOnlyWhenThatIdIsUnknown() = runBlocking {
        val ops = ScriptedOps()
        var lookedUp: Long? = null
        var searched: String? = null
        ops.onRom = { id ->
            lookedUp = id
            rom("3ds", 3).copy(id = id, name = "By Id", pathCoverLarge = "/assets/by-id.jpg")
        }
        ops.onRoms = { query ->
            searched = query.searchTerm
            page(rom("3ds", 3).copy(id = 99, name = "By Title", fsName = "by-title.cci"))
        }
        val harness = harness(ops)
        val known = Game(ROMM_LIBRARY_ID, "1234", "3ds", Availability.RemoteOnly, "Wrong Title")
        val byId = harness.metadata.fetch(known)
        assertEquals("By Id", byId?.title)
        assertEquals(1234L, lookedUp)
        assertNull(searched)
        assertEquals(
            "http://romm.example/assets/by-id.jpg",
            byId?.artwork?.first()?.uri,
        )

        val unknown = known.copy(remoteKey = "shelf-copy", label = "By Title")
        val byTitle = harness.metadata.fetch(unknown)
        assertEquals("By Title", byTitle?.title)
        assertEquals("By Title", searched)

        ops.onRom = { throw RommHttpException(404, "missing") }
        val missing = runCatching {
            harness.metadata.fetch(known.copy(remoteKey = "404", label = "Still By Id"))
        }.exceptionOrNull()
        assertTrue(missing is PluginException.NotFound)
        assertEquals("By Title", searched)
    }

    @Test
    fun titleSearchAcceptsOnlyAnExactNormalizedNameOrFsName() = runBlocking {
        val ops = ScriptedOps()
        val harness = harness(ops)
        val shelf = Game(ROMM_LIBRARY_ID, "shelf-copy", "3ds", Availability.RemoteOnly, "By Title")

        ops.onRoms = {
            page(rom("3ds", 3).copy(id = 99, name = "By  Title", fsName = "other.cci"))
        }
        assertEquals("By  Title", harness.metadata.fetch(shelf)?.title)

        ops.onRoms = {
            page(rom("3ds", 3).copy(id = 100, name = "Cafe\u0301", fsName = "cafe.cci"))
        }
        assertEquals("Cafe\u0301", harness.metadata.fetch(shelf.copy(label = "Caf\u00e9"))?.title)

        ops.onRoms = {
            page(rom("3ds", 3).copy(id = 101, name = "Something Else", fsName = "by-title.cci"))
        }
        assertEquals("Something Else", harness.metadata.fetch(shelf.copy(label = "By-Title.CCI"))?.title)

        ops.onRoms = {
            page(rom("3ds", 3).copy(id = 102, name = "Super Mario", fsName = "mario.cci"))
        }
        assertNull(harness.metadata.fetch(shelf.copy(label = "Mario")))
        assertNull(harness.metadata.fetch(shelf.copy(label = "Super Mario Bros")))
        assertNull(harness.metadata.fetch(shelf.copy(label = "mario")))
        assertNull(harness.metadata.cached(shelf.copy(remoteKey = "102")))

        ops.onRoms = {
            RomPage(
                listOf(
                    rom("3ds", 3).copy(id = 103, name = "By Title Deluxe", fsName = "deluxe.cci"),
                    rom("3ds", 3).copy(
                        id = 104,
                        name = "By Title",
                        fsName = "exact.cci",
                        pathCoverLarge = "/assets/exact.jpg",
                    ),
                ),
                total = 2,
                limit = 50,
                offset = 0,
            )
        }
        val exact = harness.metadata.fetch(shelf)
        assertEquals("By Title", exact?.title)
        assertEquals("http://romm.example/assets/exact.jpg", exact?.artwork?.single()?.uri)
        assertNull(harness.metadata.cached(shelf.copy(remoteKey = "103")))

        ops.onRoms = {
            page(
                rom("3ds", 3).copy(
                    id = 105,
                    name = "Other",
                    fsName = "other.cci",
                    alternativeNames = listOf("By Title"),
                ),
            )
        }
        assertNull(harness.metadata.fetch(shelf))
    }

    @Test
    fun clientErrorsMapAndCancellationIsRethrown() = runBlocking {
        val mismatch = RommProtocolMismatch("6.0.0", 5).toPluginException()
        assertTrue(mismatch is PluginException.ProtocolMismatch)
        assertEquals("6.0.0", (mismatch as PluginException.ProtocolMismatch).serverVersion)
        assertTrue(RommHttpException(404, "missing").toPluginException() is PluginException.NotFound)
        assertTrue(RommHttpException(401, "no").toPluginException() is PluginException.NotAuthenticated)
        assertTrue(RommUnauthorized("no").toPluginException() is PluginException.NotAuthenticated)
        assertTrue(RommForbidden("no").toPluginException() is PluginException.NotAuthenticated)
        assertTrue(RommUnauthenticated().toPluginException() is PluginException.NotAuthenticated)
        assertTrue(RommUnavailable("down").toPluginException() is PluginException.Unavailable)
        val old = RommUnsupportedServer("5.3.1", "too old").toPluginException()
        assertEquals("5.3.1", (old as PluginException.ProtocolMismatch).serverVersion)

        val ops = ScriptedOps()
        val harness = harness(ops)
        ops.onPlatforms = { throw RommUnavailable("offline") }
        val failure = runCatching { harness.library.listPlatforms() }.exceptionOrNull()
        assertTrue(failure is PluginException.Unavailable)
        assertFalse(failure is CancellationException)

        val started = CompletableDeferred<Unit>()
        ops.onPlatforms = {
            started.complete(Unit)
            kotlinx.coroutines.suspendCancellableCoroutine<List<PlatformSummary>> { }
        }
        var seen: Throwable? = null
        val job = launch {
            try {
                harness.library.listPlatforms()
            } catch (error: Throwable) {
                seen = error
            }
        }
        withTimeout(2_000) { started.await() }
        job.cancelAndJoin()
        assertTrue(seen is CancellationException)
        assertFalse(seen is PluginException)
    }

    @Test
    fun keptBothAndQueuedMapOntoSyncResults() {
        val path = Files.createTempFile("save", ".sav")
        val kept = SaveSyncReport(
            sessionId = 1,
            serverVersion = "5.4.0",
            downloaded = emptyList(),
            uploadedSaveIds = emptyList(),
            keptBoth = listOf(KeptBoth(1, "main", 2L, 3, path)),
            deleted = emptyList(),
            queued = emptyList(),
            failed = emptyList(),
            completedSession = true,
        )
        assertEquals(SyncOutcome.KeptBoth, kept.toResult().outcome)
        assertEquals("Kept both copies", kept.toResult().note)
        val queued = kept.copy(keptBoth = emptyList(), queued = listOf("main.sav"))
        assertEquals(SyncOutcome.Queued, queued.toResult().outcome)
    }

    @Test
    fun downloadUsesPurposePlayAndAContentUri() = runBlocking {
        val server = TinyServer()
        val cache = Files.createTempDirectory("romm-play")
        try {
            server.route("GET", "/api/platforms") { exchange, _ ->
                json(exchange, 200, """[{"id":3,"slug":"3ds","fs_slug":"3ds","rom_count":1,"name":"Nintendo 3DS","display_name":"Nintendo 3DS"}]""")
            }
            server.route("GET", "/api/roms") { exchange, _ -> json(exchange, 200, ROM_PAGE) }
            server.route("GET", "/api/roms/1234/content/mario.cci") { exchange, _ ->
                bytes(exchange, 200, "hello-rom".toByteArray())
            }
            val library = live(server, cache)
            val game = library.listGames("3ds", GameQuery()).games.single()
            val target = library.ensureLocal(game) as LaunchTarget.ContentUri
            assertTrue(target.uri.startsWith("content://app.foldcade.romm.cache/romm/"))
            assertTrue(target.uri.endsWith("mario.cci"))
            val hit = server.recorded.single { it.path.endsWith("/mario.cci") }
            assertTrue(hit.query.orEmpty().contains("purpose=play"))
            assertFalse(hit.query.orEmpty().contains("format"))
            assertEquals("Bearer rmm_test", hit.header("Authorization"))
            assertFalse(cacheContains(cache, "rmm_test"))
        } finally {
            server.close()
        }
    }

    @Test
    fun aSwitchFolderDownloadsTheGameAndItsUpdateAsFilesInOneFolder() = runBlocking {
        val server = TinyServer()
        val cache = Files.createTempDirectory("romm-folder")
        val game = "base-game".toByteArray()
        val update = "upd".toByteArray()
        try {
            server.route("GET", "/api/platforms") { exchange, _ ->
                json(exchange, 200, """[{"id":3,"slug":"switch","fs_slug":"switch","rom_count":1,"name":"Nintendo Switch"}]""")
            }
            server.route("GET", "/api/roms") { exchange, _ -> json(exchange, 200, switchFolderPage(game, update)) }
            server.route("GET", "/api/roms/35/content/Fantasy Life i- The Girl Who Steals Time.nsp") { exchange, _ -> bytes(exchange, 200, game) }
            server.route("GET", "/api/roms/35/content/Fantasy Life i [Update v2.2.0].nsp") { exchange, _ ->
                bytes(exchange, 200, update)
            }
            val wiring = RommWiring(
                server.origin,
                RommTokenSource { "rmm_test" },
                cache,
                Files.createTempDirectory("romm-data"),
                contentUris = CachePathContentUri(cache, folderAuthority = "app.foldcade.romm.folders"),
            )
            val library = RommLibrary(RommGate { wiring })
            val heard = java.util.Collections.synchronizedList(mutableListOf<GameActivity>())
            library.observeActivity { _, activity -> heard += activity }
            val listed = library.listGames("switch", GameQuery()).games.single()
            assertEquals(Availability.RemoteOnly, listed.availability)

            // Player claims see the base, even though the update is listed first and has its own hash.
            val base = "Fantasy Life i- The Girl Who Steals Time.nsp"
            assertEquals(listOf(RomFileIdentity(base)), library.romFileIdentities(listed))
            assertEquals(listOf(RomFileHashes(base, null, md5Hex(game), null)), library.romFileHashes(listed))

            val target = library.ensureLocal(listed) as LaunchTarget.ContentUri

            // Each file on its own: asked for both at once, RomM sends a zip.
            val gameHit = server.recorded.single { it.path.endsWith("/$base") }
            val updateHit = server.recorded.single { it.path.endsWith("[Update v2.2.0].nsp") }
            assertTrue(gameHit.query.orEmpty().contains("file_ids=35"))
            assertFalse(gameHit.query.orEmpty().contains("36"))
            assertTrue(updateHit.query.orEmpty().contains("file_ids=36"))
            assertTrue(target.uri.startsWith("content://app.foldcade.romm.folders/tree/"))
            val gameFile = wiring.contentUris.pathFor(target.uri)!!
            assertEquals(base, gameFile.fileName.toString())
            assertArrayEquals(game, Files.readAllBytes(gameFile))
            assertArrayEquals(update, Files.readAllBytes(gameFile.resolveSibling("Fantasy Life i [Update v2.2.0].nsp")))
            // One bar for both files.
            assertEquals(GameActivity.Downloading(12L, 12L), heard.last { it is GameActivity.Downloading })
            assertEquals(Availability.Cached, library.listGames("switch", GameQuery()).games.single().availability)

            // Offline, the kept file list still knows the update.
            val spec = readRomSpec(wiring.romRoot, 35)!!
            assertEquals(listOf(AddOn(36, "Fantasy Life i [Update v2.2.0].nsp", 3, md5Hex(update), "update")), spec.addOns)
            assertEquals(gameFile, verifiedRom(wiring.romRoot, 35, spec))
            val hits = server.recorded.size
            assertEquals(target, library.ensureLocal(listed))
            assertEquals(hits, server.recorded.size)
        } finally {
            server.close()
        }
    }

    @Test
    fun aDownloadAndALaunchSyncTellTheHostWhatTheyAreDoing() = runBlocking {
        val server = TinyServer()
        val cache = Files.createTempDirectory("romm-activity")
        try {
            server.route("GET", "/api/platforms") { exchange, _ ->
                json(exchange, 200, """[{"id":3,"slug":"3ds","fs_slug":"3ds","rom_count":1,"name":"Nintendo 3DS"}]""")
            }
            server.route("GET", "/api/roms") { exchange, _ -> json(exchange, 200, ROM_PAGE) }
            server.route("GET", "/api/roms/1234/content/mario.cci") { exchange, _ ->
                bytes(exchange, 200, "hello-rom".toByteArray())
            }
            server.route("POST", "/api/devices") { exchange, _ -> json(exchange, 201, """{"device_id":"device-1"}""") }
            server.route("GET", "/openapi.json") { exchange, _ ->
                json(exchange, 200, """{"openapi":"3.1.0","info":{"title":"RomM API","version":"5.3.1"}}""")
            }
            val library = live(server, cache)
            val heard = java.util.Collections.synchronizedList(mutableListOf<Pair<String, GameActivity>>())
            library.observeActivity { key, activity -> heard += key to activity }
            val game = library.listGames("3ds", GameQuery()).games.single()

            library.ensureLocal(game)
            val download = heard.map { it.second }
            assertTrue(heard.all { it.first == "1234" })
            assertEquals(GameActivity.Downloading(0L, null), download.first())
            assertEquals(GameActivity.Downloading(9L, 9L), download.last { it is GameActivity.Downloading })
            assertEquals(GameActivity.Checking, download.last())

            heard.clear()
            val placement = library.prepareLaunch(game, NamedPlayer("azahar"))
            assertEquals(
                listOf(GameActivity.SyncingSaves, GameActivity.Synced(placement.sync)),
                heard.map { it.second },
            )
        } finally {
            server.close()
        }
    }

    @Test
    fun aFailedDownloadLeavesTheTileIdle() = runBlocking {
        val server = TinyServer()
        val cache = Files.createTempDirectory("romm-activity-fail")
        try {
            server.route("GET", "/api/platforms") { exchange, _ ->
                json(exchange, 200, """[{"id":3,"slug":"3ds","fs_slug":"3ds","rom_count":1,"name":"Nintendo 3DS"}]""")
            }
            server.route("GET", "/api/roms") { exchange, _ -> json(exchange, 200, ROM_PAGE) }
            server.route("GET", "/api/roms/1234/content/mario.cci") { exchange, _ -> json(exchange, 500, "{}") }
            val library = live(server, cache)
            val heard = java.util.Collections.synchronizedList(mutableListOf<GameActivity>())
            library.observeActivity { _, activity -> heard += activity }
            val game = library.listGames("3ds", GameQuery()).games.single()
            assertTrue(runCatching { library.ensureLocal(game) }.isFailure)
            assertEquals(GameActivity.Idle, heard.last())
        } finally {
            server.close()
        }
    }

    @Test
    fun olderServerStillLaunchesAndSaveSyncStaysInsideTheClient() = runBlocking {
        val server = TinyServer()
        val cache = Files.createTempDirectory("romm-old")
        try {
            server.route("GET", "/api/platforms") { exchange, _ ->
                json(exchange, 200, """[{"id":3,"slug":"3ds","fs_slug":"3ds","rom_count":1,"name":"Nintendo 3DS"}]""")
            }
            server.route("GET", "/api/roms") { exchange, _ -> json(exchange, 200, ROM_PAGE) }
            server.route("POST", "/api/devices") { exchange, _ ->
                json(exchange, 201, """{"device_id":"device-1"}""")
            }
            server.route("GET", "/openapi.json") { exchange, _ ->
                json(exchange, 200, """{"openapi":"3.1.0","info":{"title":"RomM API","version":"5.3.1"}}""")
            }
            val library = live(server, cache)
            val game = library.listGames("3ds", GameQuery()).games.single()
            val spec = rom("3ds", 3).bytes()
            val roms = cache.resolve("servers").resolve(RommData.serverKey(server.origin))
            val cached = RommClient.romCacheFile(roms, 1234, spec.fileName, spec.fileIds)
            Files.createDirectories(cached.parent)
            Files.write(cached, "hello-rom".toByteArray())
            val placement = library.prepareLaunch(game, NamedPlayer("azahar"))
            assertTrue(placement.target is LaunchTarget.ContentUri)
            assertEquals(SyncOutcome.Unchanged, placement.sync.outcome)
            assertTrue(placement.sync.note.orEmpty().contains("5.3.1"))
            assertTrue(server.recorded.none { it.path.contains("/sync/negotiate") })
            assertTrue(server.recorded.none { it.path.contains("/content/") })
        } finally {
            server.close()
        }
    }

    @Test
    fun aLaunchBringsTheFirmwareThePlayerAsksForAndKeepsItForOffline() = runBlocking {
        val server = TinyServer()
        val cache = Files.createTempDirectory("romm-firmware")
        val bios = "the-platform-bios".toByteArray()
        val firmwareUp = AtomicBoolean(true)
        try {
            server.route("GET", "/api/platforms") { exchange, _ ->
                json(exchange, 200, """[{"id":3,"slug":"3ds","fs_slug":"3ds","rom_count":1,"name":"Nintendo 3DS"}]""")
            }
            server.route("GET", "/api/roms") { exchange, _ -> json(exchange, 200, ROM_PAGE) }
            server.route("GET", "/api/firmware") { exchange, _ ->
                if (!firmwareUp.get()) return@route json(exchange, 503, "{}")
                json(
                    exchange,
                    200,
                    """[{"id":9,"platform_id":3,"file_name":"boot9.bin","file_size_bytes":${bios.size},"md5_hash":"${md5Hex(bios)}"},""" +
                        """{"id":10,"platform_id":3,"file_name":"readme.txt","file_size_bytes":4,"md5_hash":null},""" +
                        """{"id":11,"platform_id":3,"file_name":"../boot9.bin","file_size_bytes":4,"md5_hash":null}]""",
                )
            }
            server.route("GET", "/api/firmware/9/content/boot9.bin") { exchange, _ -> bytes(exchange, 200, bios) }
            val library = live(server, cache)
            val game = library.listGames("3ds", GameQuery()).games.single()
            val spec = rom("3ds", 3).bytes()
            val roms = cache.resolve("servers").resolve(RommData.serverKey(server.origin))
            val cached = RommClient.romCacheFile(roms, 1234, spec.fileName, spec.fileIds)
            Files.createDirectories(cached.parent)
            Files.write(cached, "hello-rom".toByteArray())
            val player = BiosPlayer(setOf("boot9.bin"))

            val online = (library.prepareLaunch(game, player).target as LaunchTarget.ContentUri).firmware
            assertEquals(listOf("boot9.bin"), online.map { it.name })
            val kept = CachePathContentUri(cache).pathFor(online.single().contentUri)!!
            assertEquals(roms.resolve("firmware/3/boot9.bin"), kept)
            assertArrayEquals(bios, Files.readAllBytes(kept))
            assertTrue(server.recorded.none { it.path.contains("/firmware/10/") || it.path.contains("/firmware/11/") })
            // A player that asks for none gets none.
            assertTrue((library.prepareLaunch(game, NamedPlayer("azahar")).target as LaunchTarget.ContentUri).firmware.isEmpty())

            firmwareUp.set(false)
            val offline = (library.prepareLaunch(game, player).target as LaunchTarget.ContentUri).firmware
            assertEquals(online, offline)
        } finally {
            server.close()
        }
    }

    @Test
    fun aZipOfFirmwareIsOfferedAsItsFilesAndKeptForOffline() = runBlocking {
        val server = TinyServer()
        val cache = Files.createTempDirectory("romm-firmware-zip")
        val zip = ByteArrayOutputStream().also { raw ->
            ZipOutputStream(raw).use { archive ->
                archive.putNextEntry(ZipEntry("boot.bin"))
                archive.write("the-bios".toByteArray())
                archive.closeEntry()
                archive.putNextEntry(ZipEntry("note.txt"))
                archive.write("skip".toByteArray())
                archive.closeEntry()
            }
        }.toByteArray()
        val firmwareUp = AtomicBoolean(true)
        try {
            server.route("GET", "/api/platforms") { exchange, _ ->
                json(exchange, 200, """[{"id":3,"slug":"3ds","fs_slug":"3ds","rom_count":1,"name":"Nintendo 3DS"}]""")
            }
            server.route("GET", "/api/roms") { exchange, _ -> json(exchange, 200, ROM_PAGE) }
            server.route("GET", "/api/firmware") { exchange, _ ->
                if (!firmwareUp.get()) return@route json(exchange, 503, "{}")
                json(
                    exchange,
                    200,
                    """[{"id":9,"platform_id":3,"file_name":"bios.zip","file_size_bytes":${zip.size},"md5_hash":"${md5Hex(zip)}"}]""",
                )
            }
            server.route("GET", "/api/firmware/9/content/bios.zip") { exchange, _ -> bytes(exchange, 200, zip) }
            val library = live(server, cache)
            val game = library.listGames("3ds", GameQuery()).games.single()
            val spec = rom("3ds", 3).bytes()
            val roms = cache.resolve("servers").resolve(RommData.serverKey(server.origin))
            val cached = RommClient.romCacheFile(roms, 1234, spec.fileName, spec.fileIds)
            Files.createDirectories(cached.parent)
            Files.write(cached, "hello-rom".toByteArray())
            val player = BiosPlayer(setOf("bios.zip", "bios.zip/boot.bin"))

            val online = (library.prepareLaunch(game, player).target as LaunchTarget.ContentUri).firmware.map { it.name }
            assertEquals(listOf("bios.zip", "bios.zip/boot.bin"), online.sorted())
            val kept = roms.resolve("firmware/3/bios.zip.unpacked/boot.bin")
            assertArrayEquals("the-bios".toByteArray(), Files.readAllBytes(kept))
            // The other file is unpacked too. The player did not ask for it, so it is not offered.
            assertTrue(Files.exists(roms.resolve("firmware/3/bios.zip.unpacked/note.txt")))

            firmwareUp.set(false)
            val offline = (library.prepareLaunch(game, player).target as LaunchTarget.ContentUri).firmware.map { it.name }
            assertEquals(online.sorted(), offline.sorted())
        } finally {
            server.close()
        }
    }

    @Test(timeout = 30_000)
    fun aFirstLaunchWaitsOutAFirmwareFetch() = runBlocking {
        val server = TinyServer(concurrent = true)
        val cache = Files.createTempDirectory("romm-firmware-first")
        val bios = "the-platform-bios".toByteArray()
        val release = AtomicBoolean(false)
        try {
            server.route("GET", "/api/platforms") { exchange, _ ->
                json(exchange, 200, """[{"id":3,"slug":"3ds","fs_slug":"3ds","rom_count":1,"name":"Nintendo 3DS"}]""")
            }
            server.route("GET", "/api/roms") { exchange, _ -> json(exchange, 200, ROM_PAGE) }
            server.route("GET", "/api/firmware") { exchange, _ ->
                json(exchange, 200, """[{"id":9,"platform_id":3,"file_name":"boot9.bin","file_size_bytes":${bios.size},"md5_hash":"${md5Hex(bios)}"}]""")
            }
            server.route("GET", "/api/firmware/9/content/boot9.bin") { exchange, _ ->
                while (!release.get()) Thread.sleep(20)
                bytes(exchange, 200, bios)
            }
            val library = live(server, cache)
            val game = library.listGames("3ds", GameQuery()).games.single()
            val spec = rom("3ds", 3).bytes()
            val roms = cache.resolve("servers").resolve(RommData.serverKey(server.origin))
            val cached = RommClient.romCacheFile(roms, 1234, spec.fileName, spec.fileIds)
            Files.createDirectories(cached.parent)
            Files.write(cached, "hello-rom".toByteArray())
            val player = BiosPlayer(setOf("boot9.bin"))
            val heard = java.util.Collections.synchronizedList(mutableListOf<GameActivity>())
            val synced = CompletableDeferred<Unit>()
            library.observeActivity { _, activity ->
                heard += activity
                if (activity is GameActivity.Synced && heard.count { it is GameActivity.Synced } == 1) synced.complete(Unit)
            }

            // Nothing is checked yet. The download is held past the short wait, and the launch stays with it.
            val pending = async { library.prepareLaunch(game, player) }
            withTimeout(10_000) { synced.await() }
            delay(6_000)
            assertFalse(pending.isCompleted)
            val sync = heard[1] as GameActivity.Synced
            // The tile shows the firmware download through the wait, and has not finished yet.
            assertEquals(
                listOf(GameActivity.SyncingSaves, sync, GameActivity.GettingFirmware(0L, bios.size.toLong())),
                heard.toList(),
            )
            release.set(true)
            val placement = withTimeout(15_000) { pending.await() }
            val firmware = (placement.target as LaunchTarget.ContentUri).firmware
            assertEquals(listOf("boot9.bin"), firmware.map { it.name })
            assertArrayEquals(bios, Files.readAllBytes(roms.resolve("firmware/3/boot9.bin")))
            assertEquals(GameActivity.Synced(placement.sync), sync)
            // Bytes as they arrive, then the hash check, then the same sync mark again.
            assertEquals(
                listOf(
                    GameActivity.SyncingSaves,
                    sync,
                    GameActivity.GettingFirmware(0L, bios.size.toLong()),
                    GameActivity.GettingFirmware(bios.size.toLong(), bios.size.toLong()),
                    GameActivity.Checking,
                    sync,
                ),
                heard.toList(),
            )
        } finally {
            release.set(true)
            server.close()
        }
    }

    @Test(timeout = 20_000)
    fun aPlayerThatWantsNoFirmwareDoesNotWaitOutAStalledListing() = runBlocking {
        val server = TinyServer(concurrent = true)
        val cache = Files.createTempDirectory("romm-firmware-none")
        val release = AtomicBoolean(false)
        try {
            server.route("GET", "/api/platforms") { exchange, _ ->
                json(exchange, 200, """[{"id":3,"slug":"3ds","fs_slug":"3ds","rom_count":1,"name":"Nintendo 3DS"}]""")
            }
            server.route("GET", "/api/roms") { exchange, _ -> json(exchange, 200, ROM_PAGE) }
            server.route("GET", "/api/firmware") { exchange, _ ->
                while (!release.get()) Thread.sleep(20)
                json(exchange, 200, """[{"id":9,"platform_id":3,"file_name":"boot9.bin","file_size_bytes":4,"md5_hash":null}]""")
            }
            val library = live(server, cache)
            val game = library.listGames("3ds", GameQuery()).games.single()
            val spec = rom("3ds", 3).bytes()
            val roms = cache.resolve("servers").resolve(RommData.serverKey(server.origin))
            val cached = RommClient.romCacheFile(roms, 1234, spec.fileName, spec.fileIds)
            Files.createDirectories(cached.parent)
            Files.write(cached, "hello-rom".toByteArray())
            // Eden, Azahar, and melonDS name no RomM firmware file.
            val player = NamedPlayer("azahar")
            val heard = java.util.Collections.synchronizedList(mutableListOf<GameActivity>())
            val syncedAt = AtomicLong(0)
            library.observeActivity { _, activity ->
                heard += activity
                if (activity is GameActivity.Synced) syncedAt.compareAndSet(0, System.nanoTime())
            }

            val placement = library.prepareLaunch(game, player)
            val waitedMs = (System.nanoTime() - syncedAt.get()) / 1_000_000
            // The listing never answers. The launch keeps the short wait and shows no download.
            assertTrue("returned after ${waitedMs}ms", waitedMs in 4_000..8_000)
            assertTrue((placement.target as LaunchTarget.ContentUri).firmware.isEmpty())
            assertEquals(
                listOf(GameActivity.SyncingSaves, GameActivity.Synced(placement.sync)),
                heard.toList(),
            )
        } finally {
            release.set(true)
            server.close()
        }
    }

    @Test(timeout = 20_000)
    fun aWaitedFirmwareZipReportsCheckingWhileItUnpacks() = runBlocking {
        val server = TinyServer(concurrent = true)
        val cache = Files.createTempDirectory("romm-firmware-zip-wait")
        val zip = ByteArrayOutputStream().also { raw ->
            ZipOutputStream(raw).use { archive ->
                archive.putNextEntry(ZipEntry("boot.bin"))
                archive.write("the-bios".toByteArray())
                archive.closeEntry()
            }
        }.toByteArray()
        val release = AtomicBoolean(false)
        try {
            server.route("GET", "/api/platforms") { exchange, _ ->
                json(exchange, 200, """[{"id":3,"slug":"3ds","fs_slug":"3ds","rom_count":1,"name":"Nintendo 3DS"}]""")
            }
            server.route("GET", "/api/roms") { exchange, _ -> json(exchange, 200, ROM_PAGE) }
            server.route("GET", "/api/firmware") { exchange, _ ->
                json(exchange, 200, """[{"id":9,"platform_id":3,"file_name":"bios.zip","file_size_bytes":${zip.size},"md5_hash":"${md5Hex(zip)}"}]""")
            }
            server.route("GET", "/api/firmware/9/content/bios.zip") { exchange, _ ->
                while (!release.get()) Thread.sleep(20)
                bytes(exchange, 200, zip)
            }
            val library = live(server, cache)
            val game = library.listGames("3ds", GameQuery()).games.single()
            val spec = rom("3ds", 3).bytes()
            val roms = cache.resolve("servers").resolve(RommData.serverKey(server.origin))
            val cached = RommClient.romCacheFile(roms, 1234, spec.fileName, spec.fileIds)
            Files.createDirectories(cached.parent)
            Files.write(cached, "hello-rom".toByteArray())
            val player = BiosPlayer(setOf("bios.zip", "bios.zip/boot.bin"))
            val heard = java.util.Collections.synchronizedList(mutableListOf<GameActivity>())
            val sawDownload = CompletableDeferred<Unit>()
            library.observeActivity { _, activity ->
                heard += activity
                if (activity is GameActivity.GettingFirmware && heard.any { it is GameActivity.Synced }) sawDownload.complete(Unit)
            }

            val pending = async { library.prepareLaunch(game, player) }
            withTimeout(10_000) { sawDownload.await() }
            release.set(true)
            val placement = withTimeout(15_000) { pending.await() }
            val sync = GameActivity.Synced(placement.sync)
            assertEquals(
                listOf(
                    GameActivity.SyncingSaves,
                    sync,
                    GameActivity.GettingFirmware(0L, zip.size.toLong()),
                    GameActivity.GettingFirmware(zip.size.toLong(), zip.size.toLong()),
                    GameActivity.Checking,
                    GameActivity.Checking,
                    sync,
                ),
                heard.toList(),
            )
            assertEquals(listOf("bios.zip", "bios.zip/boot.bin"), (placement.target as LaunchTarget.ContentUri).firmware.map { it.name }.sorted())
        } finally {
            release.set(true)
            server.close()
        }
    }

    @Test(timeout = 25_000)
    fun aSlowFirmwareFetchFallsBackToTheCheckedCopy() = runBlocking {
        val server = TinyServer(concurrent = true)
        val cache = Files.createTempDirectory("romm-firmware-checked")
        val bios = "already-checked".toByteArray()
        val replacement = "a-newer-bios".toByteArray()
        val release = AtomicBoolean(false)
        try {
            server.route("GET", "/api/platforms") { exchange, _ ->
                json(exchange, 200, """[{"id":3,"slug":"3ds","fs_slug":"3ds","rom_count":1,"name":"Nintendo 3DS"}]""")
            }
            server.route("GET", "/api/roms") { exchange, _ -> json(exchange, 200, ROM_PAGE) }
            server.route("GET", "/api/firmware") { exchange, _ ->
                json(exchange, 200, """[{"id":9,"platform_id":3,"file_name":"boot9.bin","file_size_bytes":${replacement.size},"md5_hash":"${md5Hex(replacement)}"}]""")
            }
            server.route("GET", "/api/firmware/9/content/boot9.bin") { exchange, _ ->
                while (!release.get()) Thread.sleep(20)
                bytes(exchange, 200, replacement)
            }
            val library = live(server, cache)
            val game = library.listGames("3ds", GameQuery()).games.single()
            val spec = rom("3ds", 3).bytes()
            val roms = cache.resolve("servers").resolve(RommData.serverKey(server.origin))
            val cached = RommClient.romCacheFile(roms, 1234, spec.fileName, spec.fileIds)
            Files.createDirectories(cached.parent)
            Files.write(cached, "hello-rom".toByteArray())
            val kept = roms.resolve("firmware/3/boot9.bin")
            Files.createDirectories(kept.parent)
            Files.write(kept, bios)
            Files.write(kept.resolveSibling("boot9.bin.verified"), """{"size":${bios.size},"md5":"${md5Hex(bios)}"}""".toByteArray())
            // chooseFirmware stays the default, so any one checked file keeps the short wait.
            val player = BiosPlayer(setOf("boot9.bin"))
            val heard = java.util.Collections.synchronizedList(mutableListOf<GameActivity>())
            val syncedAt = AtomicLong(0)
            library.observeActivity { _, activity ->
                heard += activity
                if (activity is GameActivity.Synced) syncedAt.compareAndSet(0, System.nanoTime())
            }

            val placement = library.prepareLaunch(game, player)
            val waitedMs = (System.nanoTime() - syncedAt.get()) / 1_000_000
            // The short wait, not the download. The checked copy is what launches.
            assertTrue("fell back after ${waitedMs}ms", waitedMs in 4_000..15_000)
            val firmware = (placement.target as LaunchTarget.ContentUri).firmware
            assertEquals(listOf("boot9.bin"), firmware.map { it.name })
            assertArrayEquals(bios, Files.readAllBytes(CachePathContentUri(cache).pathFor(firmware.single().contentUri)!!))
            // A checked copy keeps the sync mark and does not show the firmware download.
            assertEquals(
                listOf(GameActivity.SyncingSaves, GameActivity.Synced(placement.sync)),
                heard.toList(),
            )
        } finally {
            release.set(true)
            server.close()
        }
    }

    @Test(timeout = 30_000)
    fun keyFilesCheckedStillWaitForTheBiosDownload() = runBlocking {
        val server = TinyServer(concurrent = true)
        val cache = Files.createTempDirectory("romm-firmware-keys")
        val keys = listOf("civ.bin", "cks.bin", "eks.bin", "kek.bin").associateWith { "$it-key".toByteArray() }
        val bios = "BIOS-usa".toByteArray()
        val member = "ps2-0230a-20080220.bin"
        val zip = zipOf(mapOf(member to bios))
        val release = AtomicBoolean(false)
        try {
            server.route("GET", "/api/platforms") { exchange, _ ->
                json(exchange, 200, """[{"id":3,"slug":"3ds","fs_slug":"3ds","rom_count":1,"name":"Nintendo 3DS"}]""")
            }
            server.route("GET", "/api/roms") { exchange, _ -> json(exchange, 200, ROM_PAGE) }
            server.route("GET", "/api/firmware") { exchange, _ ->
                val listed = keys.entries.mapIndexed { index, (name, bytes) -> firmwareItem(index + 1L, name, bytes) }
                    .plus(firmwareItem(9, "PS2_BIOS.zip", zip))
                    .joinToString(",")
                json(exchange, 200, "[$listed]")
            }
            server.route("GET", "/api/firmware/9/content/PS2_BIOS.zip") { exchange, _ ->
                while (!release.get()) Thread.sleep(20)
                bytes(exchange, 200, zip)
            }
            val library = live(server, cache)
            val game = library.listGames("3ds", GameQuery()).games.single()
            val spec = rom("3ds", 3).bytes()
            val roms = cache.resolve("servers").resolve(RommData.serverKey(server.origin))
            val cached = RommClient.romCacheFile(roms, 1234, spec.fileName, spec.fileIds)
            Files.createDirectories(cached.parent)
            Files.write(cached, "hello-rom".toByteArray())
            val firmwareDir = roms.resolve("firmware/3")
            keys.forEach { (name, bytes) -> plantCheckedFile(firmwareDir, name, bytes) }
            val player = ChoosingBiosPlayer(
                wants = keys.keys + setOf("PS2_BIOS.zip", "PS2_BIOS.zip/$member"),
                marker = "BIOS".toByteArray(),
            )
            val heard = java.util.Collections.synchronizedList(mutableListOf<GameActivity>())
            val synced = CompletableDeferred<Unit>()
            library.observeActivity { _, activity ->
                heard += activity
                if (activity is GameActivity.Synced && heard.count { it is GameActivity.Synced } == 1) synced.complete(Unit)
            }

            // The key files are checked, and none of them is a BIOS. The launch stays with the zip.
            val pending = async { library.prepareLaunch(game, player) }
            withTimeout(10_000) { synced.await() }
            delay(6_000)
            assertFalse(pending.isCompleted)
            val total = keys.values.sumOf { it.size.toLong() } + zip.size
            assertTrue(heard.any { it is GameActivity.GettingFirmware && it.totalBytes == total })
            release.set(true)
            val placement = withTimeout(15_000) { pending.await() }
            val firmware = (placement.target as LaunchTarget.ContentUri).firmware
            assertEquals(
                (keys.keys + setOf("PS2_BIOS.zip", "PS2_BIOS.zip/$member")).sorted(),
                firmware.map { it.name }.sorted(),
            )
            val written = firmware.single { it.name == "PS2_BIOS.zip/$member" }
            assertArrayEquals(bios, Files.readAllBytes(CachePathContentUri(cache).pathFor(written.contentUri)!!))
            assertEquals(GameActivity.Synced(placement.sync), heard.last())
        } finally {
            release.set(true)
            server.close()
        }
    }

    @Test(timeout = 25_000)
    fun aCheckedBiosTakesTheShortWait() = runBlocking {
        val server = TinyServer(concurrent = true)
        val cache = Files.createTempDirectory("romm-firmware-bios")
        val keys = listOf("civ.bin", "cks.bin", "eks.bin", "kek.bin").associateWith { "$it-key".toByteArray() }
        val bios = "BIOS-usa".toByteArray()
        val member = "ps2-0230a-20080220.bin"
        val zip = zipOf(mapOf(member to bios))
        val replacement = "a-newer-bios-zip".toByteArray()
        val release = AtomicBoolean(false)
        try {
            server.route("GET", "/api/platforms") { exchange, _ ->
                json(exchange, 200, """[{"id":3,"slug":"3ds","fs_slug":"3ds","rom_count":1,"name":"Nintendo 3DS"}]""")
            }
            server.route("GET", "/api/roms") { exchange, _ -> json(exchange, 200, ROM_PAGE) }
            server.route("GET", "/api/firmware") { exchange, _ ->
                val listed = keys.entries.mapIndexed { index, (name, bytes) -> firmwareItem(index + 1L, name, bytes) }
                    .plus(firmwareItem(9, "PS2_BIOS.zip", replacement))
                    .joinToString(",")
                json(exchange, 200, "[$listed]")
            }
            server.route("GET", "/api/firmware/9/content/PS2_BIOS.zip") { exchange, _ ->
                while (!release.get()) Thread.sleep(20)
                bytes(exchange, 200, replacement)
            }
            val library = live(server, cache)
            val game = library.listGames("3ds", GameQuery()).games.single()
            val spec = rom("3ds", 3).bytes()
            val roms = cache.resolve("servers").resolve(RommData.serverKey(server.origin))
            val cached = RommClient.romCacheFile(roms, 1234, spec.fileName, spec.fileIds)
            Files.createDirectories(cached.parent)
            Files.write(cached, "hello-rom".toByteArray())
            val firmwareDir = roms.resolve("firmware/3")
            keys.forEach { (name, bytes) -> plantCheckedFile(firmwareDir, name, bytes) }
            plantCheckedZip(firmwareDir, "PS2_BIOS.zip", zip, mapOf(member to bios))
            val player = ChoosingBiosPlayer(
                wants = keys.keys + setOf("PS2_BIOS.zip", "PS2_BIOS.zip/$member"),
                marker = "BIOS".toByteArray(),
            )
            val heard = java.util.Collections.synchronizedList(mutableListOf<GameActivity>())
            val syncedAt = AtomicLong(0)
            library.observeActivity { _, activity ->
                heard += activity
                if (activity is GameActivity.Synced) syncedAt.compareAndSet(0, System.nanoTime())
            }

            val placement = library.prepareLaunch(game, player)
            val waitedMs = (System.nanoTime() - syncedAt.get()) / 1_000_000
            // The unpacked BIOS is one this player would write, so the short wait stands.
            assertTrue("fell back after ${waitedMs}ms", waitedMs in 4_000..15_000)
            val firmware = (placement.target as LaunchTarget.ContentUri).firmware
            val written = firmware.single { it.name == "PS2_BIOS.zip/$member" }
            assertArrayEquals(bios, Files.readAllBytes(CachePathContentUri(cache).pathFor(written.contentUri)!!))
            assertEquals(
                listOf(GameActivity.SyncingSaves, GameActivity.Synced(placement.sync)),
                heard.toList(),
            )
        } finally {
            release.set(true)
            server.close()
        }
    }

    @Test
    fun aThrowWhileChoosingFirmwareStillLaunchesTheCheckedCopy() = runBlocking {
        val server = TinyServer()
        val cache = Files.createTempDirectory("romm-firmware-choose-throws")
        val key = "civ-key".toByteArray()
        try {
            server.route("GET", "/api/platforms") { exchange, _ ->
                json(exchange, 200, """[{"id":3,"slug":"3ds","fs_slug":"3ds","rom_count":1,"name":"Nintendo 3DS"}]""")
            }
            server.route("GET", "/api/roms") { exchange, _ -> json(exchange, 200, ROM_PAGE) }
            server.route("GET", "/api/firmware") { exchange, _ -> json(exchange, 503, "{}") }
            val library = live(server, cache)
            val game = library.listGames("3ds", GameQuery()).games.single()
            val spec = rom("3ds", 3).bytes()
            val roms = cache.resolve("servers").resolve(RommData.serverKey(server.origin))
            val cached = RommClient.romCacheFile(roms, 1234, spec.fileName, spec.fileIds)
            Files.createDirectories(cached.parent)
            Files.write(cached, "hello-rom".toByteArray())
            plantCheckedFile(roms.resolve("firmware/3"), "civ.bin", key)
            val player = ChoosingBiosPlayer(setOf("civ.bin"), "BIOS".toByteArray(), fail = true)

            val placement = library.prepareLaunch(game, player)
            val firmware = (placement.target as LaunchTarget.ContentUri).firmware
            assertEquals(listOf("civ.bin"), firmware.map { it.name })
            assertArrayEquals(key, Files.readAllBytes(CachePathContentUri(cache).pathFor(firmware.single().contentUri)!!))
        } finally {
            server.close()
        }
    }

    @Test(timeout = 20_000)
    fun aFailedFirmwareFetchStillLaunches() = runBlocking {
        val server = TinyServer()
        val cache = Files.createTempDirectory("romm-firmware-failed")
        try {
            server.route("GET", "/api/platforms") { exchange, _ ->
                json(exchange, 200, """[{"id":3,"slug":"3ds","fs_slug":"3ds","rom_count":1,"name":"Nintendo 3DS"}]""")
            }
            server.route("GET", "/api/roms") { exchange, _ -> json(exchange, 200, ROM_PAGE) }
            server.route("GET", "/api/firmware") { exchange, _ -> json(exchange, 503, "{}") }
            val library = live(server, cache)
            val game = library.listGames("3ds", GameQuery()).games.single()
            val spec = rom("3ds", 3).bytes()
            val roms = cache.resolve("servers").resolve(RommData.serverKey(server.origin))
            val cached = RommClient.romCacheFile(roms, 1234, spec.fileName, spec.fileIds)
            Files.createDirectories(cached.parent)
            Files.write(cached, "hello-rom".toByteArray())

            val placement = library.prepareLaunch(game, BiosPlayer(setOf("boot9.bin")))
            assertTrue(placement.target is LaunchTarget.ContentUri)
            assertTrue((placement.target as LaunchTarget.ContentUri).firmware.isEmpty())
        } finally {
            server.close()
        }
    }

    @Test(timeout = 8_000)
    fun cancellingABrowseStopsTheClientCall() = runBlocking {
        val server = TinyServer()
        val release = AtomicBoolean(false)
        val started = CompletableDeferred<Unit>()
        server.route("GET", "/api/platforms") { exchange, _ ->
            started.complete(Unit)
            while (!release.get()) Thread.sleep(20)
            json(exchange, 200, "[]")
        }
        val cache = Files.createTempDirectory("romm-cancel")
        try {
            val library = live(server, cache)
            var seen: Throwable? = null
            val job = launch {
                try {
                    library.listPlatforms()
                } catch (error: Throwable) {
                    seen = error
                }
            }
            withTimeout(2_000) { started.await() }
            job.cancelAndJoin()
            assertTrue(seen is CancellationException)
            assertFalse(seen is PluginException)
        } finally {
            release.set(true)
            server.close()
        }
    }

    @Test
    fun aReplacedConnectionStaysOpenUntilTheInFlightCallFinishes() = runBlocking {
        val closes = AtomicInteger()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val first = ScriptedOps()
        first.onClose = { closes.incrementAndGet() }
        first.onPlatforms = {
            started.complete(Unit)
            release.await()
            emptyList()
        }
        val second = ScriptedOps()
        second.onClose = { closes.incrementAndGet() }
        var token = "rmm_test"
        val cache = Files.createTempDirectory("romm-race")
        val wiring = RommWiring("http://romm.example", RommTokenSource { token }, cache, Files.createTempDirectory("romm-data"))
        var opened = 0
        wiring.open = { _, _ ->
            opened += 1
            if (opened == 1) first else second
        }
        val library = RommLibrary(RommGate { wiring })
        val job = launch { library.listPlatforms() }
        withTimeout(2_000) { started.await() }
        token = "rmm_next"
        assertTrue(library.listPlatforms().isEmpty())
        assertEquals(0, closes.get())
        release.complete(Unit)
        job.join()
        assertEquals(1, closes.get())
        library.disconnect()
        assertEquals(2, closes.get())
    }

    @Test
    fun disconnectClosesOnceAfterEveryInFlightCallDrains() = runBlocking {
        val closes = AtomicInteger()
        val arrived = AtomicInteger()
        val both = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val ops = ScriptedOps()
        ops.onClose = { closes.incrementAndGet() }
        ops.onPlatforms = {
            if (arrived.incrementAndGet() == 2) both.complete(Unit)
            release.await()
            emptyList()
        }
        val cache = Files.createTempDirectory("romm-drain")
        val wiring = RommWiring("http://romm.example", RommTokenSource { "rmm_test" }, cache, Files.createTempDirectory("romm-data"))
        wiring.open = { _, _ -> ops }
        val library = RommLibrary(RommGate { wiring })
        val first = launch { library.listPlatforms() }
        val second = launch { library.listPlatforms() }
        withTimeout(2_000) { both.await() }
        library.disconnect()
        assertEquals(0, closes.get())
        release.complete(Unit)
        first.join()
        second.join()
        assertEquals(1, closes.get())
    }

    @Test
    fun eachSlotIsOneFileAndTrashIsNotASave() {
        val root = Files.createTempDirectory("romm-trash")
        try {
            val data = RommData(root, "http://romm.example")
            val file = data.slotFile(7, "autosave")
            Files.createDirectories(file.parent.resolve(".trash"))
            Files.writeString(file, "keep")
            Files.writeString(file.parent.resolve("stray.srm"), "stray")
            Files.writeString(file.parent.resolve(".trash").resolve("gone.srm"), "gone")
            val odd = data.slotFile(7, "../up")
            assertTrue(odd.normalize().startsWith(data.romSaves(7)))
            val listed = localSaves(data, 7, "azahar")
            assertEquals(listOf("autosave.sav"), listed.map { it.fileName })
            assertEquals("autosave", listed.single().slot)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun pairingReturnsTheTokenAndDoesNotWriteIt() = runBlocking {
        val server = TinyServer()
        val cache = Files.createTempDirectory("romm-pair")
        try {
            server.route("GET", "/api/heartbeat") { exchange, _ ->
                json(exchange, 200, """{"SYSTEM":{"VERSION":"5.4.0"}}""")
            }
            server.route("POST", "/api/auth/device/init") { exchange, _ ->
                json(
                    exchange,
                    201,
                    """{"device_code":"dev","user_code":"WDJB-MJHT","verification_path":"/pair","verification_path_complete":"/pair?user_code=WDJB-MJHT","expires_in":600,"interval":5}""",
                )
            }
            server.route("POST", "/api/auth/device/token") { exchange, _ ->
                json(
                    exchange,
                    200,
                    """{"access_token":"rmm_secret","device_id":"device-1","scopes":["roms.read","platforms.read"]}""",
                )
            }
            val data = Files.createTempDirectory("romm-pair-data")
            val wiring = RommWiring(server.origin, RommTokenSource { null }, cache, data)
            val pairing = RommPairing(wiring)
            val challenge = pairing.begin("device-identifier")
            assertEquals("WDJB-MJHT", challenge.userCode)
            assertTrue(challenge.verificationUrl.contains("WDJB-MJHT"))
            val approved = pairing.poll(challenge.deviceCode) as RommPairingPoll.Approved
            assertEquals("rmm_secret", approved.accessToken)
            assertFalse(approved.scopes.contains("roms.user.read"))
            assertFalse(approved.scopes.contains("collections.read"))
            val init = server.recorded.single { it.path == "/api/auth/device/init" }
            val body = init.body.toString(Charsets.UTF_8)
            assertFalse(body.contains("roms.user.read"))
            assertFalse(body.contains("collections.read"))
            assertFalse(body.contains("password"))
            assertFalse(cacheContains(cache, "rmm_secret"))
            assertNull(wiring.tokenSource.accessToken())
            assertEquals("device-1", wiring.rememberedDevice?.deviceId)
            assertEquals(wiring.clientVersion, wiring.rememberedDevice?.clientVersion)
            assertFalse(cacheContains(cache, "device-1"))
            assertFalse(cacheContains(data, "rmm_secret"))
            val restarted = RommWiring(server.origin, RommTokenSource { null }, cache, data)
            assertEquals("device-1", restarted.rememberedDevice?.deviceId)
        } finally {
            server.close()
        }
    }

    @Test
    fun setupIsOriginThenDeviceCode() {
        val library = RommLibrary(RommGate { null })
        val steps = library.setup()
        assertEquals(Setup.Text(ROMM_ORIGIN_KEY, "Server"), steps[0])
        assertTrue(steps.none { it is Setup.Secret })
        assertEquals("access-token", (steps[1] as Setup.DeviceCode).credentialKey)
    }

    @Test
    fun deviceCodePollMapsTheTokenAndKeepsTheDevice() = runBlocking {
        val cache = Files.createTempDirectory("romm-code")
        val data = Files.createTempDirectory("romm-code-data")
        try {
            val wiring = RommWiring("http://romm.example", RommTokenSource { null }, cache, data)
            val ops = ScriptedOps()
            var seenId: String? = null
            ops.onBegin = { id, _, _ ->
                seenId = id
                DeviceAuthChallenge("dev", "WDJB-MJHT", "/pair", "/pair?user_code=WDJB-MJHT", 600, 5)
            }
            ops.onUrl = { "http://romm.example/pair?user_code=WDJB-MJHT" }
            val polls = ArrayDeque(
                listOf(
                    DeviceTokenPoll.Pending,
                    DeviceTokenPoll.SlowDown,
                    DeviceTokenPoll.Denied,
                    DeviceTokenPoll.Expired,
                    DeviceTokenPoll.Approved("rmm_secret", "device-1", listOf("roms.read"), null),
                ),
            )
            ops.onPoll = { polls.removeFirst() }
            wiring.open = { _, _ -> ops }
            val library = RommLibrary(RommGate { wiring })
            val challenge = library.beginDeviceCode()
            assertEquals("WDJB-MJHT", challenge.userCode)
            assertEquals(Files.readString(data.resolve("install-id")).trim(), seenId)
            assertTrue(challenge.verificationUrl.contains("WDJB-MJHT"))
            assertEquals(DeviceCodePoll.Pending, library.pollDeviceCode(challenge.deviceCode))
            assertEquals(DeviceCodePoll.SlowDown, library.pollDeviceCode(challenge.deviceCode))
            assertEquals(DeviceCodePoll.Denied, library.pollDeviceCode(challenge.deviceCode))
            assertEquals(DeviceCodePoll.Expired, library.pollDeviceCode(challenge.deviceCode))
            val approved = library.pollDeviceCode(challenge.deviceCode) as DeviceCodePoll.Approved
            assertEquals("rmm_secret", approved.token)
            assertEquals("device-1", wiring.rememberedDevice?.deviceId)
            assertNull(wiring.tokenSource.accessToken())
        } finally {
            cache.toFile().deleteRecursively()
            data.toFile().deleteRecursively()
        }
    }

    @Test(timeout = 8_000)
    fun anInFlightFirmwareNotePublishesNothingAfterStop() {
        assertNothingPublishesAfterStop { progress, sink ->
            progress.follow(sink)
            listOf(Thread { progress.note(GameActivity.Downloading(1L, 10L)) }.also { it.start() })
        }
    }

    @Test(timeout = 8_000)
    fun replayingFirmwareProgressPublishesNothingAfterStop() {
        assertNothingPublishesAfterStop { progress, sink ->
            progress.note(GameActivity.Downloading(1L, 10L))
            listOf(Thread { progress.follow(sink) }.also { it.start() })
        }
    }

    /**
     * [start] begins a delivery that blocks inside [sink]. [LaunchProgress.stop]
     * takes the same lock as that delivery, so it must not return while the
     * delivery can still publish. A note after [stop] publishes nothing.
     */
    private fun assertNothingPublishesAfterStop(
        start: (progress: LaunchProgress, sink: (GameActivity) -> Unit) -> List<Thread>,
    ) {
        val progress = LaunchProgress()
        val deliveryEntered = CountDownLatch(1)
        val releaseDelivery = CountDownLatch(1)
        val events = java.util.Collections.synchronizedList(mutableListOf<String>())
        val sink = { _: GameActivity ->
            deliveryEntered.countDown()
            if (releaseDelivery.await(5, TimeUnit.SECONDS)) events += "published" else events += "delivery-timed-out"
        }
        val workers = start(progress, sink)
        assertTrue(deliveryEntered.await(5, TimeUnit.SECONDS))
        val stopped = CountDownLatch(1)
        val stopping = Thread {
            progress.stop()
            events += "stopped"
            stopped.countDown()
        }
        stopping.start()
        // The delivery holds the lock. Give stop long enough to return if it does not wait.
        assertFalse(
            "stop returned while a delivery was still in flight",
            stopped.await(200, TimeUnit.MILLISECONDS),
        )
        releaseDelivery.countDown()
        assertTrue(stopped.await(5, TimeUnit.SECONDS))
        (workers + stopping).forEach { thread ->
            thread.join(5_000)
            assertFalse(thread.isAlive)
        }
        assertEquals(listOf("published", "stopped"), events.toList())
        progress.note(GameActivity.Checking)
        assertEquals(listOf("published", "stopped"), events.toList())
    }
}

private fun harness(ops: ScriptedOps, platforms: List<Platform> = emptyList(), retry: RommReadRetry = RommReadRetry()): Harness {
    val cache = Files.createTempDirectory("romm-script")
    val wiring = RommWiring(
        origin = "http://romm.example",
        tokenSource = RommTokenSource { "rmm_test" },
        cacheRoot = cache,
        dataRoot = Files.createTempDirectory("romm-script-data"),
        platforms = platforms,
    )
    wiring.open = { _, _ -> ops }
    val gate = RommGate { wiring }
    return Harness(wiring, RommLibrary(gate, retry), RommMetadata(gate))
}

private fun live(server: TinyServer, cache: Path): RommLibrary {
    val wiring = RommWiring(server.origin, RommTokenSource { "rmm_test" }, cache, Files.createTempDirectory("romm-data"))
    return RommLibrary(RommGate { wiring })
}

private class Harness(
    val wiring: RommWiring,
    val library: RommLibrary,
    val metadata: RommMetadata,
)

private fun platform(id: Long, slug: String) = PlatformSummary(
    id = id,
    name = slug,
    displayName = slug,
    slug = slug,
    fsSlug = slug,
    abbreviation = slug,
    alternativeNames = emptyList(),
    romCount = 1,
)

private fun rom(slug: String, platformId: Long) = RomSummary(
    id = 1234,
    name = "Super Mario",
    fsName = "mario.cci",
    fsExtension = "cci",
    fsSizeBytes = 9,
    platformId = platformId,
    platformSlug = slug,
    platformFsSlug = slug,
    platformDisplayName = slug,
    alternativeNames = emptyList(),
    pathCoverSmall = null,
    pathCoverLarge = null,
    urlCover = null,
    hasSimpleSingleFile = true,
    hasNestedSingleFile = false,
    hasMultipleFiles = false,
    files = listOf(RomFileSummary(7, "mario.cci", 9)),
)

private val twoAchievements = listOf(
    RaAchievement("Stage Two", "Clear Stage 2", 5, "25176", "/badges/25176.png", "/badges/25176_lock.png", null, null, 2),
    RaAchievement("Stage One", "Clear Stage 1", 4, "25175", "/badges/25175.png", "/badges/25175_lock.png", null, null, 1),
).sortedBy { it.displayOrder }

private fun page(rom: RomSummary) = RomPage(listOf(rom), total = 1, limit = 50, offset = 0)

private fun aliasPlatform(id: String, aliases: Set<String>) = object : Platform {
    override val id = id
    override val displayName = id
    override val extensions = emptySet<String>()
    override val aliases = aliases
}

private class NamedPlayer(override val id: String) : Player {
    override val displayName = id
    override val platformId = "nintendo-3ds"
    override val packageNames = emptyList<String>()
    override val needsLocalFile = true
    override val startDisplay = StartDisplay.Primary
    override val occupiesBothDisplays = true
    override val requiresImportedGame = false
    override fun saveDeclarations(game: Game): List<SaveDeclaration> = listOf(SaveDeclaration("title", "content://saves"))
    override fun launchIntent(request: LaunchRequest): PlayerIntent = error("unused")
}

/** A player that looks for each firmware file in [wants] in its `bios` folder. */
private class BiosPlayer(private val wants: Set<String>) : Player {
    override val id = "bios-player"
    override val displayName = id
    override val platformId = "nintendo-3ds"
    override val packageNames = emptyList<String>()
    override val needsLocalFile = true
    override val startDisplay = StartDisplay.Primary
    override val occupiesBothDisplays = false
    override val requiresImportedGame = false
    override fun supportsSaveSync(game: Game): Boolean = true
    override fun saveDeclarations(game: Game): List<SaveDeclaration> = emptyList()
    override fun firmwareFileName(name: String): String? = if (name in wants) "bios/$name" else null
    override fun launchIntent(request: LaunchRequest): PlayerIntent = error("unused")
}

/**
 * A player that names [wants] and writes a file whose header starts with [marker].
 * Anything else it names is offered and then left out.
 */
private class ChoosingBiosPlayer(
    private val wants: Set<String>,
    private val marker: ByteArray,
    private val fail: Boolean = false,
) : Player {
    override val id = "choosing-bios"
    override val displayName = id
    override val platformId = "nintendo-3ds"
    override val packageNames = emptyList<String>()
    override val needsLocalFile = true
    override val startDisplay = StartDisplay.Primary
    override val occupiesBothDisplays = false
    override val requiresImportedGame = false
    override val firmwareHeaderSize: Int = marker.size
    override fun supportsSaveSync(game: Game): Boolean = true
    override fun saveDeclarations(game: Game): List<SaveDeclaration> = emptyList()
    override fun firmwareFileName(name: String): String? = if (name in wants) "bios/${name.substringAfterLast('/')}" else null
    override fun chooseFirmware(offered: List<FirmwareOffer>): List<FirmwareOffer> {
        if (fail) error("no")
        return offered.filter { it.header.size >= marker.size && it.header.copyOfRange(0, marker.size).contentEquals(marker) }
    }
    override fun launchIntent(request: LaunchRequest): PlayerIntent = error("unused")
}

internal class ScriptedOps : RommOps {
    var onHeartbeat: suspend () -> Heartbeat = { Heartbeat("5.4.0") }
    var onSearchCovers: suspend (String) -> List<app.foldcade.romm.RomCoverMatch> = { emptyList() }
    var onPlatforms: suspend () -> List<PlatformSummary> = { emptyList() }
    var onRoms: suspend (RomQuery) -> RomPage = { query -> RomPage(emptyList(), 0, query.limit, query.offset) }
    var onRom: suspend (Long) -> RomSummary = { id -> error("rom $id") }
    var onMe: suspend () -> RommUser = { throw RommForbidden("no me.read") }
    var onClose: () -> Unit = {}
    var onArtwork: suspend (String) -> ByteArray = { error("artwork") }
    var onListSaves: suspend (Long, String?) -> List<app.foldcade.romm.RommSave> = { _, _ -> error("list saves") }
    var onDevices: suspend () -> List<app.foldcade.romm.RommDevice> = { emptyList() }
    var onDownloadSave: suspend (app.foldcade.romm.RommSave, String, Path) -> Unit = { _, _, _ -> error("download save") }
    var onArchive: suspend (app.foldcade.romm.RommSave, String, String, ByteArray) -> Long = { _, _, _, _ -> error("archive save") }
    var onUploadSave: suspend (Long, String, String, String?, String, String, ByteArray) -> Long = { _, _, _, _, _, _, _ -> error("upload save") }
    var onDeleteSave: suspend (Long) -> Boolean = { error("delete save") }
    var onRegister: suspend (RegisteredDevice?, String, String) -> RegisteredDevice =
        { _, _, version -> RegisteredDevice("device-1", version) }
    var hostnames = mutableListOf<String?>()
    var onSync: suspend (String, List<LocalSave>, List<Long>, List<String>?) -> SaveSyncReport =
        { _, _, _, _ -> error("sync") }
    var onDownload: suspend (Long, String, Path, List<Long>, Long?, String?) -> Path =
        { _, _, _, _, _, _ -> error("download") }

    /** What a download reports before [onDownload] answers. */
    var downloadSteps: List<RomProgress> = emptyList()
    var onFirmware: suspend (Long) -> List<app.foldcade.romm.FirmwareSummary> = { emptyList() }
    var onDownloadFirmware: suspend (app.foldcade.romm.FirmwareSummary, Path) -> Path = { _, _ -> error("firmware") }

    /** What a firmware download reports before [onDownloadFirmware] answers. */
    var firmwareSteps: List<RomProgress> = emptyList()

    override suspend fun heartbeat() = onHeartbeat()
    override suspend fun listSaves(romId: Long, deviceId: String?) = onListSaves(romId, deviceId)
    override suspend fun devices() = onDevices()
    override suspend fun downloadSave(save: app.foldcade.romm.RommSave, deviceId: String, destination: Path) = onDownloadSave(save, deviceId, destination)
    var onConfirmSaveDownloaded: suspend (Long, String, String) -> Unit = { _, _, _ -> }
    override suspend fun confirmSaveDownloaded(saveId: Long, deviceId: String, contentHash: String) =
        onConfirmSaveDownloaded(saveId, deviceId, contentHash)

    override suspend fun uploadArchive(save: app.foldcade.romm.RommSave, deviceId: String, hash: String, bytes: ByteArray) = onArchive(save, deviceId, hash, bytes)
    override suspend fun uploadSave(romId: Long, fileName: String, slot: String, emulator: String?, deviceId: String, hash: String, bytes: ByteArray) = onUploadSave(romId, fileName, slot, emulator, deviceId, hash, bytes)
    override suspend fun deleteSave(saveId: Long) = onDeleteSave(saveId)
    override suspend fun artwork(uri: String) = onArtwork(uri)
    override suspend fun platforms() = onPlatforms()

    override suspend fun roms(query: RomQuery) = onRoms(query)
    override suspend fun rom(id: Long) = onRom(id)
    override suspend fun me() = onMe()
    override suspend fun searchCovers(title: String) = onSearchCovers(title)
    override suspend fun downloadRom(
        romId: Long,
        fileName: String,
        cacheRoot: Path,
        fileIds: List<Long>,
        expectedSize: Long?,
        expectedMd5: String?,
        progress: ((RomProgress) -> Unit)?,
        target: Path?,
    ): Path {
        downloadSteps.forEach { progress?.invoke(it) }
        return onDownload(romId, fileName, cacheRoot, fileIds, expectedSize, expectedMd5)
    }

    override suspend fun firmware(platformId: Long) = onFirmware(platformId)
    override suspend fun downloadFirmware(
        firmware: app.foldcade.romm.FirmwareSummary,
        target: Path,
        progress: ((RomProgress) -> Unit)?,
    ): Path {
        firmwareSteps.forEach { progress?.invoke(it) }
        return onDownloadFirmware(firmware, target)
    }

    override suspend fun registerDevice(
        stored: RegisteredDevice?,
        name: String,
        clientVersion: String,
        hostname: String?,
    ): RegisteredDevice {
        hostnames += hostname
        return onRegister(stored, name, clientVersion)
    }

    override suspend fun syncSaves(
        deviceId: String,
        saves: List<LocalSave>,
        romIds: List<Long>,
        emulators: List<String>?,
        destination: (SyncOperation) -> Path,
        ledger: SaveLedger,
        keptBoth: (app.foldcade.romm.KeptBoth) -> Unit,
    ) = onSync(deviceId, saves, romIds, emulators)

    var onBegin: suspend (String, String, String) -> DeviceAuthChallenge = { _, _, _ -> error("begin") }
    var onPoll: suspend (String) -> DeviceTokenPoll = { error("poll") }
    var onUrl: (DeviceAuthChallenge) -> String = { error("url") }

    override suspend fun beginDeviceAuth(clientDeviceIdentifier: String, name: String, clientVersion: String) =
        onBegin(clientDeviceIdentifier, name, clientVersion)

    override suspend fun pollDeviceToken(deviceCode: String) = onPoll(deviceCode)
    override fun verificationUrl(challenge: DeviceAuthChallenge) = onUrl(challenge)
    override fun close() = onClose()
}

/** Answers one request at a time, or each on its own thread when [concurrent], so a held answer stops no other. */
internal class TinyServer(concurrent: Boolean = false) : AutoCloseable {
    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val pool = if (concurrent) java.util.concurrent.Executors.newCachedThreadPool() else null
    private val routes = mutableListOf<Route>()
    val recorded: MutableList<Hit> = java.util.Collections.synchronizedList(mutableListOf())
    val origin: String

    init {
        server.createContext("/") { exchange ->
            val body = exchange.requestBody.readBytes()
            recorded += Hit(
                exchange.requestMethod,
                exchange.requestURI.path,
                exchange.requestURI.rawQuery,
                body,
                exchange.requestHeaders.entries.associate { it.key to it.value.toList() },
            )
            val route = routes.lastOrNull { it.method == exchange.requestMethod && it.path == exchange.requestURI.path }
            if (route == null) {
                val msg = "unmapped ${exchange.requestMethod} ${exchange.requestURI.path}".toByteArray()
                exchange.sendResponseHeaders(500, msg.size.toLong())
                exchange.responseBody.use { it.write(msg) }
            } else {
                route.handler(exchange, body)
            }
        }
        pool?.let(server::setExecutor)
        server.start()
        origin = "http://127.0.0.1:${server.address.port}"
    }

    fun route(method: String, path: String, handler: (HttpExchange, ByteArray) -> Unit) {
        routes += Route(method, path, handler)
    }

    override fun close() {
        server.stop(0)
        pool?.shutdownNow()
    }

    private data class Route(
        val method: String,
        val path: String,
        val handler: (HttpExchange, ByteArray) -> Unit,
    )
}

internal class Hit(
    val path: String,
    val query: String?,
    val body: ByteArray,
    private val headers: Map<String, List<String>>,
) {
    constructor(
        method: String,
        path: String,
        query: String?,
        body: ByteArray,
        headers: Map<String, List<String>>,
    ) : this(path, query, body, headers)

    fun header(name: String): String? =
        headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.firstOrNull()
}

internal fun json(exchange: HttpExchange, status: Int, text: String) {
    val body = text.toByteArray(Charsets.UTF_8)
    exchange.responseHeaders.add("Content-Type", "application/json")
    exchange.sendResponseHeaders(status, body.size.toLong())
    exchange.responseBody.use { it.write(body) }
}

internal fun bytes(exchange: HttpExchange, status: Int, body: ByteArray) {
    exchange.responseHeaders.add("Content-Type", "application/octet-stream")
    exchange.sendResponseHeaders(status, body.size.toLong())
    exchange.responseBody.use { it.write(body) }
}

private fun cacheContains(root: Path, needle: String): Boolean {
    if (!Files.exists(root)) return false
    val bytes = needle.toByteArray(Charsets.UTF_8)
    return Files.walk(root).use { stream ->
        stream.filter { Files.isRegularFile(it) }.anyMatch { file ->
            val data = Files.readAllBytes(file)
            indexOf(data, bytes) >= 0
        }
    }
}

private fun indexOf(data: ByteArray, needle: ByteArray): Int {
    if (needle.isEmpty() || data.size < needle.size) return -1
    for (start in 0..data.size - needle.size) {
        var matched = true
        for (offset in needle.indices) {
            if (data[start + offset] != needle[offset]) {
                matched = false
                break
            }
        }
        if (matched) return start
    }
    return -1
}

/** Fantasy Life i as RomM files it: the game at the top of its folder, the update in `updates/`. */
private fun switchFolderPage(game: ByteArray, update: ByteArray): String = """
{"items":[{"id":35,"name":"Fantasy Life i","fs_name":"Fantasy Life i","fs_extension":"","fs_size_bytes":${game.size + update.size},"platform_id":3,"platform_slug":"switch","platform_fs_slug":"switch","platform_display_name":"Nintendo Switch","alternative_names":[],"path_cover_small":null,"path_cover_large":null,"url_cover":null,"has_simple_single_file":false,"has_nested_single_file":true,"has_multiple_files":false,"files":[
{"id":36,"file_name":"Fantasy Life i [Update v2.2.0].nsp","file_size_bytes":${update.size},"md5_hash":"${md5Hex(update)}","category":"update","is_top_level":false},
{"id":35,"file_name":"Fantasy Life i- The Girl Who Steals Time.nsp","file_size_bytes":${game.size},"md5_hash":"${md5Hex(game)}","category":"game","is_top_level":true}
]}],"total":1,"limit":50,"offset":0}
"""

private fun md5Hex(bytes: ByteArray): String =
    java.security.MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }

private fun firmwareItem(id: Long, name: String, bytes: ByteArray): String =
    """{"id":$id,"platform_id":3,"file_name":"$name","file_size_bytes":${bytes.size},"md5_hash":"${md5Hex(bytes)}"}"""

private fun zipOf(entries: Map<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { raw ->
    ZipOutputStream(raw).use { archive ->
        entries.forEach { (name, bytes) ->
            archive.putNextEntry(ZipEntry(name))
            archive.write(bytes)
            archive.closeEntry()
        }
    }
}.toByteArray()

private fun plantCheckedFile(dir: Path, name: String, bytes: ByteArray) {
    val file = dir.resolve(name)
    Files.createDirectories(file.parent)
    Files.write(file, bytes)
    Files.write(file.resolveSibling("$name.verified"), """{"size":${bytes.size},"md5":"${md5Hex(bytes)}"}""".toByteArray())
}

/** A checked zip and its unpack, stamped with the same marker so the members count as checked. */
private fun plantCheckedZip(dir: Path, name: String, bytes: ByteArray, members: Map<String, ByteArray>) {
    plantCheckedFile(dir, name, bytes)
    val stamp = Files.readAllBytes(dir.resolve("$name.verified"))
    val unpacked = dir.resolve("$name.unpacked")
    Files.createDirectories(unpacked)
    members.forEach { (member, memberBytes) -> Files.write(unpacked.resolve(member), memberBytes) }
    Files.write(dir.resolve("$name.unpacked.verified"), stamp)
}

private const val ROM_PAGE = """
{"items":[{"id":1234,"name":"Super Mario","fs_name":"mario.cci","fs_extension":"cci","fs_size_bytes":9,"platform_id":3,"platform_slug":"3ds","platform_fs_slug":"3ds","platform_display_name":"Nintendo 3DS","alternative_names":[],"path_cover_small":"/assets/cover/small.jpg","path_cover_large":"/assets/cover/large.jpg","url_cover":null,"has_simple_single_file":true,"has_nested_single_file":false,"has_multiple_files":false,"files":[{"id":7,"file_name":"mario.cci","file_size_bytes":9}]}],"total":1,"limit":50,"offset":0}
"""
