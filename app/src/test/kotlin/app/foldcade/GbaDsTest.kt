package app.foldcade

import app.foldcade.api.plugin.*
import app.foldcade.plugins.gbads.GbaDsEntry
import app.foldcade.plugins.gbads.GbaDsPlayer
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class GbaDsTest {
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

    @Test fun automaticPrefersBothScreensOnlyForAdvance() {
        val others = app.foldcade.plugins.retroarch.RetroArchEntry().players +
            app.foldcade.plugins.emulators.EmulatorsEntry().players + app.foldcade.plugins.explus.ExPlusEntry().players
        for (player in GbaDsEntry().players) {
            val existing = others.filter { it.platformId == player.platformId }
            val automatic = preferredPlayer(existing + player, { true }, ::playerRank, { true })
            if (player.platformId == "game-boy-advance") assertSame(player, automatic)
            else assertSame(existing.minBy(::playerRank), automatic)
        }
    }

    private val home = File("/storage/emulated/0/GBA DS")
    private fun save(path: String, vararg configs: Pair<String, String>, launching: Boolean = false) =
        gbaDsSaveFile(File(path), home, launching) { configs.toMap()[it.relativeTo(home).path]?.toByteArray() }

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
        assertEquals(home.path, gbaDsHome(null))
        assertEquals("/storage/emulated/0/New", gbaDsHome("data_dir = /storage/emulated/0/New\ndata_dir_now = /storage/emulated/0/New".toByteArray()))
        assertThrows(UnresolvedSaveNotPlaced::class.java) { gbaDsHome("data_dir = /new".toByteArray()) }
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
        val spot = SaveSpot("gbads", "content://test/saves", "Test.sav")
        assertEquals(spot.folderUri, playerForSaveSpots(player, game, listOf(spot)).saveDeclarations(game).single().locationUri)
        assertNull(playerForSaveSpots(player, game, emptyList()).saveDeclarations(game).single().locationUri)
    }

    @Test fun alternateBatteryFilesAreImportsOnlyWhenTheTargetIsAbsent() {
        val rom = File("/games/Game.gba")
        assertEquals(setOf(File("/games/Game.srm")), gbaDsImports(rom, File("/games/Game.sav")))
        assertEquals(setOf(File("/saves/Game.sav"), File("/games/Game.srm"), File("/games/Game.sav")),
            gbaDsImports(rom, File("/saves/Game.srm")))
        assertEquals(File("/games/Game.srm"), save(rom.path, "gba-ds.cfg" to "state_dir = ",
            "states/prefs.cfg" to "state_dir = $home/other", "other/library.cfg" to "save_ext = srm"))
    }
}
