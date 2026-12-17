package app.foldcade

import app.foldcade.plugins.gbads.DsApp
import app.foldcade.api.plugin.*
import app.foldcade.language.DEVICE_THOR
import app.foldcade.language.DeviceCapability
import app.foldcade.language.DeviceRoot
import app.foldcade.language.DeviceState
import app.foldcade.language.HokkaidoCopy
import app.foldcade.language.SaveStatus
import app.foldcade.plugins.gbads.GbaDsEntry
import app.foldcade.plugins.gbads.GbaDsPlayer
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class GbaDsTest {
    @Test fun settingsAccessNeedsTheAuthorizedAppDataGrantAndGbaDsRule() {
        val pkg = "app.foldcade.thor.debug"
        val ready = DeviceState(pkg, DEVICE_THOR, DeviceRoot.Granted, setOf(DeviceCapability.Saves),
            saveRoots = setOf(APP_DATA_ROOT), savePackages = setOf(GbaDsPlayer.PACKAGE))
        assertEquals(GbaDsPlayer.LOCAL, DsApp.Gba.bridgeGuidance(null, null, false, false))
        assertEquals("Turn on Control this device in Foldcade Thor to sync GBA DS saves.", DsApp.Gba.bridgeGuidance(ready, null, true, true))
        assertEquals(HokkaidoCopy.unavailable, DsApp.Gba.bridgeGuidance(null, pkg, true, true))
        assertEquals(HokkaidoCopy.unavailable, DsApp.Gba.bridgeGuidance(ready, pkg, true, false))
        assertEquals(HokkaidoCopy.unavailable, DsApp.Gba.bridgeGuidance(ready, "another", true, true))
        assertEquals("Give Foldcade Thor root access to sync GBA DS saves.",
            DsApp.Gba.bridgeGuidance(ready.copy(root = DeviceRoot.Denied), pkg, true, false))
        val update = "Update Foldcade Thor to 0.18.0 or later to sync GBA DS saves."
        for (old in listOf(ready.copy(saveRoots = setOf(DATA_ROOT)), ready.copy(savePackages = emptySet()), ready.copy(capabilities = emptySet())))
            assertEquals(update, DsApp.Gba.bridgeGuidance(old, pkg, true, true))
        for (player in GbaDsEntry().players) {
            val game = Game("romm", "11", player.platformId, Availability.Cached, "Test")
            assertFalse(player.supportsSaveSync(game))
            assertTrue(player.bindBridge(DsApp.Gba.bridgeGuidance(ready, pkg, true, true)))
            assertTrue(player.supportsSaveSync(game))
            assertTrue(player.bindBridge(update))
            assertFalse(player.bindBridge(update))
            assertFalse(player.supportsSaveSync(game))
            assertTrue(gameSaveHealth(game, player, onServer = true, waiting = false,
                offDevice = app.foldcade.language.OffDeviceFact.OnRomm(1L)) is SaveStatus.DeviceOnly)
        }
    }

    @Test fun installOnlyTheStableAndroidApk() {
        val entry = VerifiedAppCatalog.emulators.single { it.id == "gba-ds" }
        assertEquals(GbaDsPlayer.PACKAGE, entry.packageId)
        assertEquals("kyannon/gba-ds", entry.repository)
        assertEquals("95241fdd11b567f6d680c4c7678ebbf6463c52a6e3c9505b14c6a7962f046958", entry.signerSha256)
        assertFalse(entry.allowPrereleases)
        assertTrue(entry.matchesAsset("gba-ds-v1.9.2-android.apk", 36))
        assertTrue(entry.matchesAsset("gba-ds-v1.6.1.1-android.apk", 36))
        assertFalse(entry.matchesAsset("gba_ds_libretro-v1.9.2-android-arm64.zip", 36))
        assertFalse(entry.matchesAsset("gba-ds-v1.9.2-android.apk.sha256", 36))
    }

    @Test fun automaticKeepsExistingPlayersForAllThreeSystems() {
        val others = app.foldcade.plugins.retroarch.RetroArchEntry().players +
            app.foldcade.plugins.emulators.EmulatorsEntry().players + app.foldcade.plugins.explus.ExPlusEntry().players
        for (player in GbaDsEntry().players) {
            val existing = others.filter { it.platformId == player.platformId }
            val automatic = preferredPlayer(existing + player, { true }, ::playerRank, { true })
            assertSame(existing.minBy(::playerRank), automatic)
            for (other in existing) assertTrue(playerRank(other) < playerRank(player))
        }
    }

    @Test fun separateSaveNoticeOnlyForAnotherPlayersProgress() {
        assertTrue(DsApp.Gba.needsSeparateSaveNotice(listOf("srm")))
        assertTrue(DsApp.Gba.needsSeparateSaveNotice(listOf("battery", null)))
        assertFalse(DsApp.Gba.needsSeparateSaveNotice(listOf("srm", "gbads")))
        assertFalse(DsApp.Gba.needsSeparateSaveNotice(listOf(null)))
        assertFalse(DsApp.Gba.needsSeparateSaveNotice(emptyList()))
    }

    @Test fun grantedAccessSkipsOnlyTheFirstStep() {
        for (player in GbaDsEntry().players) {
            val intro = "GBA DS shows a map or game details on the bottom screen in supported games."
            assertTrue(player.firstPlayNote.startsWith("$intro\n1. Open GBA DS and allow All files access.\n"))
            val note = app.foldcade.language.withFileAccess(player.id, player.firstPlayNote)
            assertTrue(note.startsWith("$intro\n1. In GBA DS"))
            assertFalse("All files" in note)
            assertTrue("2. When" in note && "Select + Start" in note && "3. When" !in note)
        }
    }

    @Test fun batteryFilesAloneAreNotDownloadsAndAreFoundAfterARename() {
        val root = kotlin.io.path.createTempDirectory().toFile()
        try {
            val folder = root.resolve("roms/11")
            val old = folder.resolve("f1").apply { mkdirs() }
            val next = folder.resolve("f2").apply { mkdirs() }.resolve("New.gba")
            val target = next.resolveSibling("New.sav")
            DsApp.Gba.recoverBattery(next, target, move = true) { _, _ -> true }
            assertFalse(target.exists())
            old.resolve("Game.SAV").writeText("offline")
            folder.resolve("Game.srm").writeText("save")
            old.resolve("Game.gba.verified").writeText("marker")
            val conflict = assertThrows(UnresolvedSaveNotPlaced::class.java) { DsApp.Gba.recoverBattery(next, target, move = true) { _, _ -> true } }
            assertTrue("Game." in conflict.detail.orEmpty())
            assertFalse(target.exists())
            assertFalse(hasDownloadFiles(folder.toPath()))
            next.writeText("game")
            // A file is a download once RomM has marked it checked; until then it could be any app's.
            assertFalse(hasDownloadFiles(folder.toPath()))
            next.resolveSibling("New.gba.verified").writeText("marker")
            assertTrue(hasDownloadFiles(folder.toPath()))
        } finally { root.deleteRecursively() }
    }

    @Test fun onlyLaunchCanMoveASingleOrphanAndNeverOverwritesAWorkingSave() {
        val root = kotlin.io.path.createTempDirectory().toFile()
        try {
            val folder = root.resolve("roms/11")
            val old = folder.resolve("f1").apply { mkdirs() }
            val next = folder.resolve("f2").apply { mkdirs() }.resolve("New.gba").apply { writeText("rom") }
            val target = next.resolveSibling("New.sav")
            val other = root.resolve("roms/12").apply { mkdirs() }.resolve("Game.sav").apply { writeText("other") }
            for (ext in listOf("sav", "srm")) {
                val source = old.resolve("Game.$ext").apply { writeText("progress") }
                val pending = assertThrows(UnresolvedSaveNotPlaced::class.java) {
                    DsApp.Gba.recoverBattery(next, target, move = false) { _, _ -> true }
                }
                assertEquals("Foldcade found ${source.name} from an earlier download of this game. The next time you start the game with sync on, Foldcade will move the save into place.", pending.detail)
                assertEquals("progress", source.readText())
                val unsafe = assertThrows(UnresolvedSaveNotPlaced::class.java) {
                    DsApp.Gba.recoverBattery(next, target, move = false) { _, _ -> false }
                }
                assertTrue("can’t safely move" in unsafe.detail.orEmpty())
                assertFalse(target.exists())
                target.writeText("current")
                for (move in listOf(true, false)) DsApp.Gba.recoverBattery(next, target, move) { _, _ -> error("live save") }
                assertEquals("progress", source.readText())
                assertEquals("current", target.readText())
                target.delete()
                val crossVolume = assertThrows(UnresolvedSaveNotPlaced::class.java) {
                    DsApp.Gba.recoverBattery(next, target, move = true) { from, dir ->
                        assertEquals(source, from)
                        assertEquals(target.parentFile, dir)
                        false
                    }
                }
                assertTrue("in ${target.parent} as ${target.name}" in crossVolume.detail.orEmpty())
                assertTrue(source.name in crossVolume.detail.orEmpty() && target.name in crossVolume.detail.orEmpty())
                assertEquals("progress", source.readText())
                assertFalse(target.exists())
                val active = old.resolve("Game.gba").apply { writeText("other rom") }
                assertThrows(UnresolvedSaveNotPlaced::class.java) { DsApp.Gba.recoverBattery(next, target, move = true) { _, _ -> true } }
                active.delete()
                DsApp.Gba.recoverBattery(next, target, move = true) { _, _ -> true }
                assertFalse(source.exists())
                assertEquals("progress", target.readText())
                DsApp.Gba.recoverBattery(next, target, move = true) { _, _ -> true }
                target.delete()
            }
            assertEquals("other", other.readText())
        } finally { root.deleteRecursively() }
    }

    private val home = File("/storage/emulated/0/GBA DS")
    private fun save(path: String, vararg configs: Pair<String, String>, launching: Boolean = false) =
        DsApp.Gba.batteryFile(File(path), home, launching) { configs.toMap()[it.relativeTo(home).path]?.toByteArray() }

    @Test fun localAndDownloadedSavesUseTheRealRomName() {
        for (root in listOf("/storage/emulated/0/ROMs/gba", "/storage/emulated/0/Android/media/app.foldcade/romm/servers/x/roms/11",
                "/storage/1234-ABCD/GB")) {
            assertEquals(File(root, "Game.v2.sav"), save("$root/Game.v2.zip"))
        }
    }

    @Test fun libraryOverridesPrefsAndGameSettingsCannotRedirectSaves() {
        assertEquals(File("/storage/emulated/0/saves/Game.srm"), save("/sdcard/roms/Game.gba",
            "gba-ds.cfg" to "save_dir = /old", "states/prefs.cfg" to "save_ext = sav",
            "states/library.cfg" to "save_ext = srm\nsave_dir = /storage/emulated/0/saves",
            "states/Game.cfg" to "save_ext = state\nauto_load = 0", launching = true))
        assertEquals(home.path, DsApp.Gba.dataHome(null))
        assertEquals("/storage/emulated/0/New", DsApp.Gba.dataHome("data_dir = /storage/emulated/0/New\ndata_dir_now = /storage/emulated/0/New".toByteArray()))
        val move = assertThrows(UnresolvedSaveNotPlaced::class.java) { DsApp.Gba.dataHome("data_dir = /new".toByteArray()) }
        assertEquals("Open GBA DS once so it can finish moving its folder, then try again.", move.detail)
    }

    @Test fun aSeparatePatchSaveBlocksBothLaunchAndReturn() {
        val prefs = "states/prefs.cfg" to "auto_load = 0"
        for (launch in listOf(true, false)) {
            for (choices in listOf("on Patch.ips", "on Patch.ips\r\nseparate_save 1", "separate_save 0\non Patch\nseparate_save 1")) {
                val failure = assertThrows(UnresolvedSaveNotPlaced::class.java) {
                    save("/games/Test.gba", prefs, "states/Test.patches" to choices, launching = launch)
                }
                assertTrue(failure.detail!!.contains("Separate battery save"))
            }
            for (choices in listOf("separate_save 1", "on Patch.ips\nseparate_save 0")) {
                assertEquals(File("/games/Test.sav"), save("/games/Test.gba", prefs, "states/Test.patches" to choices, launching = launch))
            }
        }
    }

    @Test fun autoLoadNamesOnlyTheSettingThatControlsThisGame() {
        val global = "states/prefs.cfg" to "auto_load = 1"
        val game = "states/Game.cfg" to "auto_load = 1"
        assertEquals(File("/games/Game.sav"), save("/games/Game.gb", global, launching = false))
        val all = assertThrows(UnresolvedSaveNotPlaced::class.java) { save("/games/Game.gb", global, launching = true) }
        assertEquals("Choose Play anyway, press Select + Start, open the fast-forward tab and turn off Auto-load under All games, then choose Close GBA DS.", all.detail)
        for (value in 0..1) {
            val perGame = assertThrows(UnresolvedSaveNotPlaced::class.java) {
                save("/games/Game.gb", global.first to "auto_load = $value", game, launching = true)
            }
            assertTrue("fast-forward tab" in perGame.detail.orEmpty() && "Settings" !in perGame.detail.orEmpty())
        }
        assertEquals(File("/games/Game.sav"), save("/games/Game.gb", global, game.first to "auto_load = 0", launching = true))
    }

    @Test fun neverBindAStateOrGuessDuringSetup() {
        for (entry in listOf("save_ext = state", "save_dir = relative", "save_from = /old")) {
            assertThrows(UnresolvedSaveNotPlaced::class.java) { save("/games/Test.gb", "states/library.cfg" to entry) }
        }
        assertThrows(UnresolvedSaveNotPlaced::class.java) { save("/games/Test.gb", launching = true) }
        assertEquals(File("/games/Test.sav"), save("/games/Test.gb", "states/prefs.cfg" to "auto_load = 0", launching = true))
    }

    @Test fun rommOnlySeesTheResolvedFolderForThisGame() {
        val player = GbaDsEntry().players.first()
        val game = Game("romm", "11", player.platformId, Availability.Cached, "Test")
        player.bindBridge(null)
        val spot = SaveSpot("gbads", "content://test/saves", "Test.sav")
        assertEquals(spot.folderUri, playerForSaveSpots(player, game, listOf(spot)).saveDeclarations(game).single().locationUri)
        assertNull(playerForSaveSpots(player, game, emptyList()).saveDeclarations(game).single().locationUri)
    }

    @Test fun alternateBatteryFilesAreImportsOnlyWhenTheTargetIsAbsent() {
        val rom = File("/games/Game.gba")
        assertEquals(setOf(File("/games/Game.srm")), dsImports(rom, File("/games/Game.sav")))
        assertEquals(setOf(File("/saves/Game.sav"), File("/games/Game.srm"), File("/games/Game.sav")),
            dsImports(rom, File("/saves/Game.srm")))
        assertEquals(File("/games/Game.srm"), save(rom.path, "gba-ds.cfg" to "state_dir = ",
            "states/prefs.cfg" to "state_dir = $home/other", "other/library.cfg" to "save_ext = srm"))
    }
}
