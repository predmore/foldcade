package app.foldcade

import app.foldcade.api.plugin.*
import app.foldcade.language.withFileAccess
import app.foldcade.plugins.gbads.DsApp
import app.foldcade.plugins.gbads.RetroDsEntry
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class RetroDsTest {
    private val ds = DsApp.Retro

    @Test fun onlyStableAndroidReleasesWithTheMeasuredSigner() {
        val entry = VerifiedAppCatalog.emulators.single { it.id == "retrods" }
        val release = VerifiedApp(entry.updateSource(), emulator = entry)
        assertEquals(ds.pkg, entry.packageId)
        assertEquals("iosue-iulianus/retro-ds", entry.repository)
        assertEquals("263c322111bd9731f97e7925c0cdb4e9e7c5fd5e5280938d76dafef71a6f055c", entry.signerSha256)
        assertTrue(release.acceptsRelease("v1.2.0", false))
        assertFalse(release.acceptsRelease("v1.2.0", true))
        assertFalse(release.acceptsRelease("v1.2.0-beta", false))
        assertTrue(entry.matchesAsset("retrods-v1.2.0-android.apk", 37))
        assertFalse(entry.matchesAsset("retrods-v1.2.0-android-update.apk", 37))
    }

    @Test fun pathOnlyLaunchUsesBothDisplaysAndOwnSave() {
        for (player in RetroDsEntry().players) {
            val disc = player.platformId == "playstation"
            val game = Game("romm", "36", player.platformId, Availability.Cached, "Test")
            fun launch(ext: String): PlayerIntent {
                val target = LaunchTarget.SharedFile("/storage/emulated/0/Roms/A Game.$ext", "content://rom")
                return player.launchIntent(LaunchRequest(game, target, ds.pkg))
            }
            for (ext in if (disc) listOf("cue", "CUE") else listOf("smc", "sfc", "zip", "swc", "fig")) {
                val intent = launch(ext)
                assertEquals("${ds.pkg}.LauncherActivity", intent.componentClass)
                assertEquals(listOf(PlayerExtra.Text("rom", "/storage/emulated/0/Roms/A Game.$ext")), intent.extras)
            }
            for (ext in listOf("chd", "bin", "m3u", "iso", "pbp", if (disc) "zip" else "cue"))
                assertThrows(PluginException.NotFound::class.java) { launch(ext) }
            assertTrue(player.occupiesBothDisplays && player.opensByPath && ds.pkg in BOTH_SCREEN_APPS)
            assertEquals(StartDisplay.Primary, player.startDisplay)
            assertFalse(player.supportsSaveSync(game))
            player.bindBridge(null)
            assertEquals(listOf(SaveDeclaration("retrods", null)), player.saveDeclarations(game))
            assertEquals(disc, firmwareRequired(player, game))
            assertTrue(player.chooseFirmware(listOf(FirmwareOffer("scph5501.bin", ByteArray(524288)))).isEmpty())
            val note = withFileAccess(player.id, player.firstPlayNote)
            assertFalse("All files" in note)
            assertTrue("1. In RetroDS" in note && "2. When" in note)
        }
        assertFalse(ds.needsSeparateSaveNotice(emptyList()))
        assertTrue(ds.needsSeparateSaveNotice(listOf(null)))
        assertTrue(ds.needsSeparateSaveNotice(listOf("card1")))
        assertTrue(ds.needsSeparateSaveNotice(listOf("srm")))
        assertFalse(ds.needsSeparateSaveNotice(listOf("retrods", "card1")))
    }

    @Test fun existingBiosMatchesRetroDsWithoutRequiringAKnownHash() {
        val player = RetroDsEntry().players.single { it.platformId == "playstation" }
        var entry = SaveFolderEntry("SCPH5501.BIN", false, 1)
        val folder = object : SaveFolderAccess {
            override fun list(path: String) = if (path == "bios") listOf(entry) else null
            override fun read(path: String, limit: Int): ByteArray? = error("no hash required")
            override fun read(path: String, offset: Long, length: Int): ByteArray? = error("no hash required")
            override fun write(path: String, bytes: ByteArray) = false
            override fun createFolder(path: String) = false
            override fun moveToBackup(path: String) = false
        }
        assertFalse(player.needsFirmware(folder))
        entry = entry.copy(size = 0)
        assertTrue(player.needsFirmware(folder))
        entry = entry.copy(isFolder = true, size = 1)
        assertTrue(player.needsFirmware(folder))
        entry = entry.copy(isFolder = false, name = "scph1001.bin")
        assertTrue(player.needsFirmware(folder))
    }

    @Test fun biosNoticeIdentifiesTheActualImageAndItsRequiredFilename() {
        val player = RetroDsEntry().players.single { it.platformId == "playstation" }
        assertEquals("bios/scph5501.bin", player.firmwareFileName("SCPH1001.BIN"))
        val written = FirmwareResult(listOf("bios/scph5501.bin"), emptyList(), false, "RetroDS/bios", retroDsBios = "SCPH-1001")
        val notice = firmwareWrittenNotice(written, player, "PlayStation")!!
        assertEquals("Foldcade copied your SCPH-1001 BIOS to RetroDS/bios and named it scph5501.bin so RetroDS can find it.", notice.body)
        val standard = written.copy(retroDsBios = "SCPH-5501", defaultRetroDsFolder = true)
        assertEquals("Foldcade copied your SCPH-5501 BIOS to the default folder (RetroDS/bios). Time to play.",
            firmwareWrittenNotice(standard, player, "PlayStation")!!.body)
        assertNull(firmwareWrittenNotice(written.copy(written = emptyList()), player, "PlayStation"))
        assertNull(firmwareWrittenNotice(written.copy(missing = listOf("US BIOS")), player, "PlayStation"))
    }

    @Test fun anotherDiscStillOwnsItsCardAfterACueDownload() {
        val root = kotlin.io.path.createTempDirectory().toFile()
        try {
            val dir = root.resolve("roms/36/f39").apply { mkdirs() }
            val old = dir.resolve("Previous.srm").apply { writeText("card") }
            val card = dir.resolve("Castle.srm")
            for (ext in listOf("chd", "iso", "pbp", "img", "m3u", "BIN", "zip", "7z")) {
                val sibling = dir.resolve("Previous.$ext").apply { writeText("disc") }
                assertThrows(UnresolvedSaveNotPlaced::class.java) {
                    ds.recoverBattery(dir.resolve("Castle.cue"), card, move = true) { _, _ -> true }
                }
                assertEquals("card", old.readText())
                assertFalse(card.exists())
                sibling.delete()
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun neverAdoptAnOrphanedPatchSaveAsTheRetailCard() {
        val root = kotlin.io.path.createTempDirectory().toFile()
        try {
            val dir = root.resolve("roms/36/f39").apply { mkdirs() }
            val patched = dir.resolve("Castle + Translation.srm").apply { writeText("patched") }
            val card = dir.resolve("Castle.srm")
            assertThrows(UnresolvedSaveNotPlaced::class.java) {
                ds.recoverBattery(dir.resolve("Castle.cue"), card, move = true) { _, _ -> true }
            }
            assertEquals("patched", patched.readText())
            assertFalse(card.exists())
        } finally { root.deleteRecursively() }
    }

    @Test fun checkTheActualCardBeforeLaunchAndNeverGuessWhenPatched() {
        val home = File(ds.dataHome(null))
        assertEquals("/storage/emulated/0/RetroDS", home.path)
        val settings = mutableMapOf<String, String>()
        fun save(launch: Boolean) = ds.batteryFile(File("/games/Castle.cue"), home, launch) {
            settings[it.relativeTo(home).path]?.toByteArray()
        }
        assertEquals(File("/games/Castle.srm"), save(false))
        assertThrows(UnresolvedSaveNotPlaced::class.java) { save(true) }
        settings["retrods.cfg"] = "auto_load = 0"
        settings["states/library.cfg"] = "save_dir = /storage/ABCD-1234/Cards\nsave_ext = sav"
        assertEquals(File("/storage/ABCD-1234/Cards/Castle.sav"), save(true))
        settings["states/Castle.cfg"] = "auto_resume = 1"
        assertEquals(File("/storage/ABCD-1234/Cards/Castle.sav"), save(true))
        settings["retrods.cfg"] = "auto_resume = 1"
        settings["states/Castle.cfg"] = "auto_resume = 0"
        val global = assertThrows(UnresolvedSaveNotPlaced::class.java) { save(true) }
        assertTrue("All games" in global.detail.orEmpty())
        settings["states/Castle.cfg"] = "auto_load = 1"
        val failure = assertThrows(UnresolvedSaveNotPlaced::class.java) { save(true) }
        assertTrue("This game" in failure.detail.orEmpty() && "RetroDS" in failure.detail.orEmpty())
        settings["states/Castle.patches"] = "on hack.ips"
        val patch = assertThrows(UnresolvedSaveNotPlaced::class.java) { save(false) }
        assertEquals("This game has a patch turned on in RetroDS, and the patch keeps its own save. Choose Play anyway to play without syncing.", patch.detail)
    }
}
