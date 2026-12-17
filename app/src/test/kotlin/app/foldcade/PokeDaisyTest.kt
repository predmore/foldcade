package app.foldcade

import app.foldcade.plugins.gbads.DsApp
import app.foldcade.plugins.gbads.GbaDsPlayer
import app.foldcade.plugins.gbads.PokeDaisyEntry
import app.foldcade.plugins.gbads.PokeDaisyPlayer
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class PokeDaisyTest {
    @Test fun choiceIsExplicitEvenWhenThisIsTheOnlyPlayer() {
        for (player in PokeDaisyEntry().players) {
            val players = listOf(player)
            assertNull(preferredPlayer(players) { true })
            assertNull(resolvePlayer(players, installed = { true }).player)
            val choice = playerOptions(players, installed = { true }).single()
            assertSame(player, resolvePlayer(players, gameChoice = choice, installed = { true }).player)
            assertSame(player, resolvePlayer(players, systemChoice = choice, installed = { true }).player)
            val granted = app.foldcade.language.withFileAccess(player.id, player.firstPlayNote)
            assertFalse("All files" in granted)
            assertTrue("1. Open PokeDaisy once and finish its setup." in granted && "2. If" in granted && "3. When" in granted)
        }
    }

    @Test fun returnStopsTheCachedProcessInsteadOfWaitingForItToExit() {
        val poke = PokeDaisyPlayer("game-boy-advance")
        assertFalse(waitsForPlayerExit(poke, freshReturn = true))
        assertTrue(waitsForPlayerExit(GbaDsPlayer("game-boy-advance"), freshReturn = true))
        assertEquals(POKE_STILL_OPEN, DsApp.Poke.stillOpen)
        assertEquals(DsApp.Poke.local, PokeDaisyPlayer.LOCAL)
        assertEquals("com.pokedaisy.app.LaunchActivity", poke.launchIntent(app.foldcade.api.plugin.LaunchRequest(
            app.foldcade.api.plugin.Game("romm", "1", poke.platformId, app.foldcade.api.plugin.Availability.Cached, "Test"),
            app.foldcade.api.plugin.LaunchTarget.SharedFile("/storage/emulated/0/A.gba", "content://a"), PokeDaisyPlayer.PACKAGE)).componentClass)
    }

    @Test fun publisherOnlyStableApksWithTheRightSizeAndName() {
        val entry = VerifiedAppCatalog.installable.single { it.id == "pokedaisy" }
        assertEquals("https://pokedaisy.com/api/releases/v1/releases.json", entry.apiUrl())
        assertEquals(setOf("dl.pokedaisy.com"), entry.releaseSource.downloadHosts)
        assertEquals("6a37679eaf61e505840da9b6d74895d28831ded17fe0d5a782b4a6a26eb556fd", entry.emulator!!.signerSha256)
        val url = "https://pokedaisy.com/dl/v1.7.1/PokeDaisy-1.7.1.apk"
        val row = """{"tag_name":"v1.7.1","draft":false,"prerelease":false,"published_at":"2026-12-15T15:45:00Z",
            "assets":[{"name":"PokeDaisy-1.7.1.apk","size":52569915,"browser_download_url":"$url"}]}"""
        val stable = pokeReleases("[$row]").single()
        assertEquals("https://dl.pokedaisy.com/v1.7.1/PokeDaisy-1.7.1.apk", stable.url)
        assertEquals(52569915L, stable.bytes)
        assertEquals("a4af0f80b1b6ec8f50e63ef66b0bd050794af250c2176ff06d4647c49fa3406d", stable.digest)
        assertTrue(pokeReleases("[" + row.replace("1.7.1", "1.7.2") + "]").isEmpty())
        assertNotNull(verifiedReleaseHoldUntil(stable, stable.published!!.toEpochMilli()))
        // A backdated index can't end the hold early: the pinned date wins.
        val pinned = java.time.Instant.parse("2026-12-15T15:45:00Z")
        val backdated = pokeReleases("[" + row.replace("2026-12-15T15:45:00Z", "2020-01-01T00:00:00Z") + "]").single()
        assertEquals(pinned, backdated.published)
        assertNotNull(verifiedReleaseHoldUntil(backdated, pinned.toEpochMilli() + 60_000))
        assertNull(verifiedReleaseHoldUntil(backdated, pinned.toEpochMilli() + VERIFIED_APP_HOLD_MILLIS))
        assertEquals(pinned, siteRelease(VerifiedReleaseSource.PokeDaisy, "v1.7.1", java.time.Instant.EPOCH).published)
        for (bad in listOf(row.replaceFirst("false", "true"), row.replace("prerelease\":false", "prerelease\":true"),
            row.replace("1.7.1", "1.7.1-beta"), row.replace("52569915", "0"), row.replace("52569915", "999999999"),
            row.replace("pokedaisy.com", "example.org"), row.replaceFirst(".apk", ".ipa"))) {
            assertEquals(listOf(stable), pokeReleases("[$bad,$row]"))
        }
    }

    @Test fun heldReleaseMustBeNewerThanTheInstalledBuild() {
        assertTrue(pokeAlreadyInstalled("v1.7.1", "1.7.1"))
        assertTrue(pokeAlreadyInstalled("v1.7.1", "1.10.0"))
        assertTrue(pokeAlreadyInstalled("v1.7.1", "1.7.1.1"))
        assertFalse(pokeAlreadyInstalled("v1.7.1", "1.7.0"))
        assertFalse(pokeAlreadyInstalled("v1.7.1", "1.7.1-beta"))
        assertFalse(pokeAlreadyInstalled("v1.7.1", null))
    }

    @Test fun syncSwitchSurvivesFilteredPreferences() {
        for (flag in listOf(true, false)) {
            val prefs = preferences("""<map><boolean name="cloud_sync_saves" value="$flag"/></map>""".toByteArray())
            assertEquals(flag.toString(), prefs["cloud_sync_saves"])
        }
    }

    @Test fun looseCartsUseTheirHeaderAndAmbiguousArchivesAreBlocked() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val rom = dir.resolve("Cart.dsi")
            rom.writeBytes(ByteArray(512).apply { this[0x15c] = 0x56; this[0x15d] = 0xcf.toByte() })
            assertEquals(PokeCart(listOf("Cart"), true), pokeCart(rom))
            val zip = dir.resolve("Carts.zip")
            ZipOutputStream(zip.outputStream()).use {
                for (name in listOf("A.gb", "B.gba")) {
                    it.putNextEntry(ZipEntry(name))
                    it.write(ByteArray(512))
                }
            }
            for (file in listOf(zip, dir.resolve("Cart.7z")))
                assertThrows(UnresolvedSaveNotPlaced::class.java) { pokeCart(file) }
        } finally { dir.deleteRecursively() }
    }

    @Test fun perGameThenDsNeighborThenFirstExistingSaveThenNewFile() {
        val rom = File("/games/Cart.nds")
        val cart = PokeCart(listOf("Cart"), true)
        val prefs = preferences("""<map><string name="saves_dir_override">/saves</string>
            <string name="extra_save_dirs">/a
/b</string></map>""".toByteArray())
        fun resolve(vararg names: String, writable: Boolean = true, own: Boolean = false, ds: Boolean = true) =
            pokeBattery(rom, cart.copy(ds = ds), if (own) prefs + ("romsavedir_Cart.nds" to "/own") else prefs, writable) { dir ->
                names.map(::File).filter { it.parentFile == dir }.map { it.name }
            }.path
        assertEquals("/own/Cart.sav", resolve("/games/Cart.sav", own = true))
        assertEquals("/games/Cart.sav", resolve())
        assertEquals("/saves/Cart.sav", resolve(writable = false))
        assertEquals("/games/Cart.srm", resolve("/games/Cart.srm", "/saves/Cart.sav", writable = false))
        assertEquals("/saves/Cart.sav", resolve("/games/Cart.sav", ds = false))
        assertEquals("/a/Cart.sav", resolve("/a/Cart.srm", "/a/Cart.sav", "/b/Cart.sav"))
        assertEquals("/saves/Cart.srm", resolve("/saves/Cart.srm", "/b/Cart.sav"))
        assertThrows(UnresolvedSaveNotPlaced::class.java) { resolve("/games/cart.sav") }
    }

    @Test fun zippedCartUsesInnerNameAndDsHeader() {
        val zip = File.createTempFile("bundle", ".nds.zip")
        try {
            ZipOutputStream(zip.outputStream()).use {
                it.putNextEntry(ZipEntry("dir/Inner.nds"))
                it.write(ByteArray(512).apply { this[0x15c] = 0x56; this[0x15d] = 0xcf.toByte() })
            }
            val cart = pokeCart(zip)
            assertTrue(cart.ds)
            assertEquals(listOf("Inner", zip.nameWithoutExtension.substringBeforeLast('.'), zip.nameWithoutExtension), cart.stems)
            assertEquals("Inner.sav", pokeBattery(zip, cart, emptyMap(), true) { emptyList() }.name)
            assertEquals("${zip.nameWithoutExtension}.srm", pokeBattery(zip, cart, emptyMap(), true) {
                listOf("${zip.nameWithoutExtension}.srm")
            }.name)
        } finally { zip.delete() }
    }

    @Test fun aDefaultFolderLinkIsNeverASave() {
        val dir = kotlin.io.path.createTempDirectory().toFile().canonicalFile
        try {
            val outside = dir.resolve("outside.bin").apply { writeBytes(ByteArray(16)) }
            val link = dir.resolve("Game.sav")
            java.nio.file.Files.createSymbolicLink(link.toPath(), outside.toPath())
            assertFalse(pokeDefaultSaveSafe(link))
            link.delete()
            java.nio.file.Files.createSymbolicLink(link.toPath(), dir.resolve("missing.bin").toPath())
            assertFalse(pokeDefaultSaveSafe(link))
            link.delete()
            assertTrue(pokeDefaultSaveSafe(link))
            link.writeBytes(ByteArray(16))
            assertTrue(pokeDefaultSaveSafe(link))
            assertFalse(pokeDefaultSaveSafe(dir))
        } finally { dir.deleteRecursively() }
    }

    @Test fun separateSlotRejectsCompressedBatteries() {
        assertTrue(DsApp.Poke.needsSeparateSaveNotice(listOf("gbads", "sav")))
        assertFalse(DsApp.Poke.needsSeparateSaveNotice(listOf("pokedaisy", "battery")))
        // GBA DS and PokeDaisy share these systems, so each warns about the other's RomM slot.
        assertTrue(DsApp.Gba.needsSeparateSaveNotice(listOf("pokedaisy")))
        assertFalse(DsApp.Gba.needsSeparateSaveNotice(listOf("pokedaisy", "gbads")))
        assertThrows(UnresolvedSaveNotPlaced::class.java) { checkPokeBattery("#RZIPv1#".toByteArray()) }
        assertEquals(SaveNotPlaced::class.java, assertThrows(SaveNotPlaced::class.java) { checkPokeBattery(byteArrayOf()) }.javaClass)
        checkPokeBattery(ByteArray(131088))
    }
}
