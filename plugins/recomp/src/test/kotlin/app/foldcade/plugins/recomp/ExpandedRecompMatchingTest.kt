package app.foldcade.plugins.recomp

import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.RomFileHashes
import app.foldcade.api.plugin.RomFileIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpandedRecompMatchingTest {
    private fun game(platform: String, name: String) = Game("local", name, platform, Availability.LocalOnly, name)
    private fun entry(id: String) = RecompCatalog.entries.single { it.id == id }

    @Test fun hashUsesThePlatformBucketAndOmitsUnstableGen2Games() {
        val red = RomFileHashes("Red.gb", "ea9bcae617fdf159b045185467ae58b2e4a48b9a", null, null)
        assertEquals(listOf("gen1recomp", "gen2recomped"), RecompCatalog.entries
            .filter { it.matches(game("game-boy", "Red"), listOf(red)) }.map { it.id })
        assertFalse(entry("gen2recomped").matches(game("gbc", "Red"), listOf(red)))
        val beta = red.copy(sha1 = "6930b48af5844d373e3c9130f26d6dd1084cf4ed")
        assertFalse(entry("gen2recomped").matches(game("gbc", "Polished Crystal"), listOf(beta)))
    }

    @Test fun crc32WorksIndependentlyOfSha1() {
        assertTrue(entry("moonpearl").matches(game("snes", "ALttP"),
            listOf(RomFileHashes("a.sfc", "0".repeat(40), null, "777AAC2F"))))
    }

    @Test fun gameIdTakesPriorityOverTheTitle() {
        val port = entry("dusklight")
        val twilight = game("gamecube", "Twilight Princess")
        assertTrue(port.matches(twilight, emptyList()))
        val id = RomFileIdentity("game.iso", gameId = "gz2e01")
        assertTrue(port.matches(game("ngc", "game"), emptyList(), listOf(id)))
        assertFalse(port.matches(twilight, emptyList(), listOf(id.copy(gameId = "GMSE01"))))
    }

    @Test fun titleIdWorksInMetadataAndInFileNames() {
        val port = entry("las-recomp")
        val id = RomFileIdentity("game.nsp", titleId = "01006bb00c6f0000")
        assertTrue(port.matches(game("nintendo-switch", "game"), emptyList(), listOf(id)))
        assertFalse(port.matches(game("wiiu", "game"), emptyList(), listOf(id)))
        assertTrue(entry("peanuts-native").matches(game("switch", "game [0100000000010000]"), emptyList()))
    }

    @Test fun platformTitleRequiresTheRightSystem() {
        val port = entry("sonic3air")
        val sonic = game("genesis", "Sonic 3 & Knuckles")
        assertTrue(port.matches(sonic, emptyList()))
        assertFalse(port.matches(sonic.copy(platformId = "snes"), emptyList()))
        assertTrue(port.matches(sonic, listOf(RomFileHashes("game.bin", "0".repeat(40), null, null))))
    }
}
