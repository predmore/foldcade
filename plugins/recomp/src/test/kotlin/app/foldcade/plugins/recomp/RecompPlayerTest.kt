// SPDX-License-Identifier: MIT

package app.foldcade.plugins.recomp

import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.LaunchFlag
import app.foldcade.api.plugin.LaunchRequest
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.api.plugin.Player
import app.foldcade.api.plugin.PluginEntry
import app.foldcade.api.plugin.PluginException
import app.foldcade.api.plugin.RomFileHashes
import app.foldcade.api.plugin.StartDisplay
import java.util.ServiceLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RecompPlayerTest {
    private val game = Game("romm", "100", "n64", Availability.RemoteOnly, "Majora’s Mask")
    private val majora = RomFileHashes("rom.z64", MAJORA_SHA1, null, null)

    @Test
    fun serviceLoadsCatalogPlayersAsHashOnlyChoices() {
        val entry = ServiceLoader.load(PluginEntry::class.java).filterIsInstance<RecompEntry>().single()
        assertEquals(RecompCatalog.entries.map { "recomp.${it.id}" }, entry.players.map { it.id })
        assertTrue(entry.players.all { it.platformId.isEmpty() && it.packageNames.size == 1 })
    }

    @Test
    fun claimsEveryMatchingPortUsingEitherPublishedDigest() {
        val candidates = RecompEntry().players
        val alternateFile = majora.copy(fileName = "unrelated.txt", sha1 = null)
        val hashes = listOf(alternateFile, majora.copy(sha1 = MAJORA_SHA1.uppercase()))

        assertEquals(
            listOf("recomp.zelda64-recompiled", "recomp.2ship2harkinian"),
            candidates.filter { it.playsGame(game, hashes) }.map { it.id },
        )
        assertTrue(player("zelda64-recompiled").playsGame(
            game.copy(backendId = "local-folder", platformId = "nintendo-64"), hashes,
        ))
        assertTrue(player("perfect-dark").playsGame(game, listOf(majora.copy(sha1 = null, md5 = PERFECT_DARK_MD5))))
        assertFalse(player("zelda64-recompiled").playsGame(game.copy(platformId = "snes"), hashes))
        assertFalse(player("zelda64-recompiled").playsGame(game, listOf(majora.copy(sha1 = null, crc = MAJORA_SHA1))))
        assertFalse(player("zelda64-recompiled").playsGame(game, emptyList()))
    }

    @Test
    fun dedupCoversOnlyInstalledPackagesWithVisibleMatchingGames() {
        val zelda = player("zelda64-recompiled")
        val ship = player("2ship2harkinian")
        val banjo = player("banjo-recompiled")
        val missingHash = game.copy(remoteKey = "101")
        fun playersClaiming(candidate: Game, eligible: (Player) -> Boolean): List<Player> {
            val hashes = if (candidate == game) listOf(majora) else emptyList()
            return listOf(zelda, ship, banjo).filter { eligible(it) && it.playsGame(candidate, hashes) }
        }

        assertEquals(
            setOf(zelda.entry.packageId),
            RecompCatalog.hiddenPackageIds(
                setOf(zelda.entry.packageId, banjo.entry.packageId),
                sequenceOf(missingHash, game),
                ::playersClaiming,
            ),
        )
        assertEquals(
            setOf(zelda.entry.packageId, ship.entry.packageId),
            RecompCatalog.hiddenPackageIds(setOf(zelda.entry.packageId, ship.entry.packageId), sequenceOf(game), ::playersClaiming),
        )
        assertTrue(
            RecompCatalog.hiddenPackageIds(setOf(zelda.entry.packageId), sequenceOf(missingHash), ::playersClaiming).isEmpty(),
        )
        assertTrue(
            RecompCatalog.hiddenPackageIds(setOf("unrelated.app"), sequenceOf(game), ::playersClaiming).isEmpty(),
        )
    }

    @Test
    fun guidanceUsesTheActualRomPlacementAndCatalogSaveRatings() {
        val twoShip = player("2ship2harkinian").entry
        assertEquals(RecompRomRating.FOLDER, twoShip.romRating)
        assertEquals("2S2H", twoShip.romFolder)
        assertEquals("Put your supported Majora’s Mask ROM in 2S2H, or pick it inside the app.", twoShip.guidance().rom)
        assertEquals(
            "Foldcade put your ROM in Internal storage/2S2H. Follow the in-app prompt to extract the game.",
            twoShip.guidance("Internal storage/2S2H").rom,
        )
        assertTrue(twoShip.guidance().folderAccess.orEmpty().contains("2S2H"))
        assertTrue(twoShip.guidance().placementFailure.orEmpty().contains("2S2H"))
        assertNull(twoShip.guidance().saveWarning)

        val coop = player("sm64coopdx").entry
        assertEquals(RecompRomRating.AUTO, coop.romRating)
        assertEquals("com.maniscat2.sm64coopdx/user", coop.romFolder)
        assertEquals("baserom.us.z64", coop.romFileName)
        assertTrue(coop.guidance("Internal storage/coop/baserom.us.z64").rom.contains("all-files access"))

        val starship = player("starship").entry
        assertEquals(RecompRomRating.PICKER, starship.romRating)
        assertNull(starship.romFolder)
        val pickerGuide = starship.guidance("Internal storage/Download/Star Fox 64.z64")
        assertEquals(
            "Pick your US Star Fox 64 ROM in Starship.\nFolder: Internal storage/Download\nFile: Star Fox 64.z64",
            pickerGuide.rom,
        )
        assertEquals("Export a backup in Starship’s saves manager before clearing app data or uninstalling.", pickerGuide.saves)
        assertEquals("Saves for this game won’t sync with RomM.", pickerGuide.saveWarning)
        assertNull(pickerGuide.folderAccess)
        assertNull(pickerGuide.placementFailure)

        val perfectDark = player("perfect-dark").entry.guidance()
        assertEquals("Saves for this game won’t sync with RomM.", perfectDark.saveWarning)
        assertTrue(perfectDark.signerWarning.orEmpty().contains("different signing key"))
        assertTrue(player("banjo-recompiled").entry.usesSecondaryDisplay)
        assertFalse(starship.usesSecondaryDisplay)
    }

    @Test
    fun launchUsesTheVerifiedMainActivityWithoutSendingTheRom() {
        val player = player("zelda64-recompiled")
        val request = LaunchRequest(game, LaunchTarget.ContentUri("content://foldcade/rom.z64"), player.entry.packageId)
        val intent = player.launchIntent(request)

        assertEquals(StartDisplay.Primary, player.startDisplay)
        assertFalse(player.occupiesBothDisplays)
        assertEquals("io.github.zelda64recomp", intent.packageName)
        assertEquals("io.github.zelda64recomp.cleanboot.CleanBootActivity", intent.componentClass)
        assertEquals("android.intent.action.MAIN", intent.action)
        assertEquals(setOf(LaunchFlag.NewTask), intent.flags)
        assertNull(intent.dataUri)
        assertFalse(intent.grantReadUri)
        assertTrue(intent.extras.isEmpty())
        assertThrows(PluginException.NotFound::class.java) {
            player.launchIntent(request.copy(resolvedPackage = "other.app"))
        }
    }

    private fun player(id: String) = RecompPlayer(RecompCatalog.entries.single { it.id == id })

    companion object {
        private const val MAJORA_SHA1 = "d6133ace5afaa0882cf214cf88daba39e266c078"
        private const val PERFECT_DARK_MD5 = "e03b088b6ac9e0080440efed07c1e40f"
    }
}
