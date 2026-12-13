// SPDX-License-Identifier: MIT

package app.foldcade.plugins.recomp

import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.RomFileHashes
import app.foldcade.api.plugin.RomFileIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PeanutsCatalogTest {
    private val entry = RecompCatalog.entries.single { it.id == "peanuts-native" }
    private val game = Game("local-folder", "opaque", "nintendo-switch", Availability.LocalOnly, "Mario Kart 8 Deluxe")
    private fun match(label: String) = PeanutsCatalog.match(game.copy(label = label))

    @Test fun releaseIncludesAllProfilesAndTheirDisplayVersions() {
        assertEquals("v0.2.1-1", entry.releaseTag)
        assertEquals(200100L, entry.versionCode)
        assertTrue(entry.usesSecondaryDisplay)
        assertTrue(entry.openAppForSaves)
        assertFalse(entry.saveRecoveryUnavailable)
        val profiles = checkNotNull(javaClass.getResourceAsStream("/peanuts-titles.tsv"))
            .bufferedReader().use { it.readLines() }
        assertEquals(198, profiles.map { it.substringBefore('\t') }.distinct().size)
        for (row in profiles) {
            val (id, name, updates) = row.split('\t')
            assertTrue(row, name.isNotBlank() && updates.isNotBlank())
            assertEquals(PeanutsTitle(id, name, updates), match("Game [${id.lowercase()}]"))
        }
        assertEquals("4.0.0, 4.0.1", PeanutsCatalog.match(game)?.updates)
        assertEquals("1.1.0", match("[01005EA01C0FC001]")?.updates)
    }

    @Test fun exactTitlesWorkWithoutIdsAndNeverMatchAnotherEditionBySubstring() {
        assertEquals("01001F5010DFA000", match("Pokemon Legends - Arceus")?.titleId)
        assertEquals("0100535012974000", match("HADES.nsp")?.titleId)
        assertEquals("0100A00019DE0000", match("Hades II")?.titleId)
        assertNull(match("Hades III"))
        assertNull(match("Mario Kart 8"))
        assertNull(match("Final Fantasy Resonance"))
        assertEquals("0100B8A026F14000", match("FINAL FANTASY RESONANCE (Asian release)")?.titleId)
        assertNull(PeanutsCatalog.match(game.copy(platformId = "wiiu")))
        assertNull(PeanutsCatalog.match(game.copy(label = "Hades"), identities = listOf(RomFileIdentity("Hades II.nsp"))))
    }

    @Test fun metadataAndFileNamesSurviveDisplayLabelCleanup() {
        val unlabeled = game.copy(label = "Game", platformId = "switch")
        val id = "01001F5010DFA000"
        val file = RomFileIdentity("Game.nsp", titleId = id.lowercase())
        assertEquals(id, PeanutsCatalog.match(unlabeled, identities = listOf(file))?.titleId)
        val hash = RomFileHashes("Game [$id].xci", null, null, null)
        assertEquals(id, PeanutsCatalog.match(unlabeled, listOf(hash))?.titleId)
        for (ext in listOf("nsp", "XCI", "nsz", "xcz")) {
            assertTrue(entry.matches(unlabeled, emptyList(), listOf(RomFileIdentity("Game [$id].$ext"))))
        }
        assertNull(PeanutsCatalog.match(game, listOf(hash), listOf(file.copy(titleId = "0100152000022000"))))
        assertNull(PeanutsCatalog.match(game, identities = listOf(file.copy(titleId = "0100FFFFFFFF0000"))))
    }

    @Test fun rommCanSupplyTheFullTitleOnlyInTheBaseFileName() {
        val rom = Game("romm", "35", "switch", Availability.RemoteOnly, "Fantasy Life i")
        val base = RomFileIdentity("Fantasy Life i- The Girl Who Steals Time.nsp")
        val update = RomFileIdentity("Fantasy Life i [Update v2.2.0].nsp")
        val hashes = listOf(RomFileHashes(base.fileName, null, "1".repeat(32), null))
        assertEquals("0100755017EE0000", PeanutsCatalog.resolve(rom, hashes, listOf(base))?.title?.titleId)
        assertTrue(entry.matches(rom, emptyList(), listOf(base)))
        assertFalse(entry.matches(rom, emptyList(), listOf(update)))
        // A backend still publishing both files hasn't identified a separate launch target.
        assertFalse(entry.matches(rom, hashes, listOf(update, base)))
    }

    @Test fun familiarLabelsDoNotTurnUpdatesOrArchivesIntoBaseGames() {
        val files = listOf("game.zip", "game.7z", "game [v65536].nsp", "game (Demo).nsp", "game [DLC].nsp", "game [UPD].nsz", "game - Update 4.0.0.nsp",
            "game [0100152000022800].nsp", "game [0100152000023001].nsp", "game [0100152000022000] [Patch].nsp")
        for (file in files) assertFalse(file, entry.matches(game, emptyList(), listOf(RomFileIdentity(file))))
        assertFalse(entry.matches(game, emptyList(), listOf(RomFileIdentity("a.nsp"), RomFileIdentity("b.nsp"))))
    }

    @Test fun anUpdateTagWinsEvenWhenTheBaseIdIsPresent() {
        val id = "0100152000022000"
        for (tag in listOf("[v65536]", "(v65536)", "[v1.2.0]", "(V2.0)", "[v256]", "[v1]", "[v0001]", "(v 0.1)")) {
            val update = "Game [$id] $tag.nsp"
            assertNull(tag, match(update))
            assertFalse(tag, entry.matches(game, emptyList(), listOf(RomFileIdentity(update))))
            assertFalse(tag, entry.matches(game, emptyList(), listOf(RomFileIdentity("Game $tag.nsz", titleId = id))))
            assertFalse(tag, entry.matches(game, listOf(RomFileHashes(update, null, null, null))))
        }
        assertEquals(id, match("Game [$id] [v0].nsp")?.titleId)
        assertEquals(id, match("Game [$id] (v0).nsp")?.titleId)
    }

    @Test fun preparedGamesAndEntriesNeverGoToTheGamesOwnPort() {
        val zelda = game.copy(label = "The Legend of Zelda: Link’s Awakening")
        val name = "Link’s Awakening [01006BB00C6F0000]"
        fun players(ext: String) = RecompCatalog.entries.filter {
            it.matches(zelda, emptyList(), listOf(RomFileIdentity("$name.$ext")))
        }.map { it.id }
        assertTrue("las-recomp" in players("nsp"))
        for (extension in listOf("nutshell", "nup")) {
            assertEquals(listOf("peanuts-native"), players(extension))
            val resolved = PeanutsCatalog.resolve(zelda, identities = listOf(RomFileIdentity("$name.$extension")))
            assertTrue(requireNotNull(resolved).nativeFile)
            assertEquals(if (extension == "nutshell") "01006BB00C6F0000" else null, resolved.title?.titleId)
        }
    }

    @Test fun nativeFilesCanBelongToNewerPeanutsReleasesButNotOtherPlatforms() {
        val unknown = game.copy(label = "Upcoming")
        for (name in listOf("Upcoming [0100FFFFFFFF0000].nutshell", "Renamed.nutshell", "Prepared.nup")) {
            val file = listOf(RomFileIdentity(name))
            assertEquals(PeanutsGame(null, true), PeanutsCatalog.resolve(unknown, identities = file))
            assertNull(PeanutsCatalog.resolve(unknown.copy(platformId = "switch-2"), identities = file))
            assertTrue(entry.matches(unknown, emptyList(), file))
            assertFalse(entry.matches(unknown.copy(platformId = "nintendo-switch-2"), emptyList(), file))
        }
        assertFalse(entry.matches(unknown, emptyList(), listOf(RomFileIdentity("Upcoming.nsp"))))
    }
}
