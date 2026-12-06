// SPDX-License-Identifier: MIT

package app.foldcade.plugins.recomp

import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.LaunchRequest
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.api.plugin.PluginException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnRecompAppsTest {
    private val own = RecompCatalog.ownApps

    private fun game(label: String, platform: String = "xbox360", backend: String = "romm") =
        Game(backend, "1", platform, Availability.RemoteOnly, label)

    @Test
    fun ownAppsStayOutOfTheCatalogAndItsUpdates() {
        assertEquals(ownRecompApps.size, own.size)
        assertTrue(own.all { it.ownApp })
        assertTrue(RecompCatalog.entries.none { it.ownApp })
        val listed = RecompCatalog.entries.map { it.packageId }.toSet()
        assertTrue(own.none { it.packageId in listed })
        assertEquals(RecompCatalog.entries + own, RecompCatalog.allEntries)
        assertEquals(RecompCatalog.allEntries.map { it.packageId }.toSet(), RecompCatalog.packageIds)
        for (entry in own) {
            assertTrue(entry.signerSha256.matches(Regex("[0-9a-f]{64}")))
            assertTrue(entry.id.startsWith("byo-"))
            assertNull(entry.handoff)
            assertEquals(RecompRomRating.PICKER, entry.romRating)
            assertTrue(entry.setupNotes.isEmpty())
        }
    }

    @Test
    fun eachAppClaimsOnlyItsOwnGameOnItsPlatform() {
        for (app in ownRecompApps) {
            val entry = own.single { it.packageId == app.packageId }
            val title = app.titles.first().split(' ').joinToString(" ") { it.replaceFirstChar(Char::uppercase) }
            assertTrue(entry.matches(game(title), emptyList()))
            assertTrue(entry.matches(game("$title (USA) (En,Fr)", backend = "local-folder"), emptyList()))
            assertFalse(entry.matches(game(title, platform = "ps3"), emptyList()))
            assertFalse(entry.matches(game("${title}x"), emptyList()))
            for (other in ownRecompApps - app) {
                assertFalse(entry.matches(game(other.titles.first()), emptyList()))
            }
        }
    }

    @Test
    fun opensAtTheAppsOwnStartScreenUnderItsInstalledName() {
        val entry = own.first()
        val player = RecompEntry().players.filterIsInstance<RecompPlayer>().single { it.entry == entry }
        assertEquals(OWN_APP_FALLBACK_NAME, player.displayName)
        player.installedLabel = "Label From Android"
        assertEquals("Label From Android", player.displayName)

        val request = LaunchRequest(game("Any"), LaunchTarget.ContentUri("content://foldcade/game.iso"), entry.packageId)
        val intent = player.launchIntent(request)
        assertEquals(entry.packageId, intent.packageName)
        assertEquals(entry.mainActivity, intent.componentClass)
        assertEquals("android.intent.action.MAIN", intent.action)
        assertNull(intent.dataUri)

        val notInstalled = assertThrows(PluginException.NotFound::class.java) {
            player.launchIntent(request.copy(resolvedPackage = "com.example.other"))
        }
        assertEquals("Label From Android is not installed.", notInstalled.message)
    }

    @Test
    fun guidanceIsHonestAboutHandoffAndSaves() {
        val guide = own.first().guidance("/storage/emulated/0/Games/Xbox 360/game.iso", portName = "Label From Android")
        assertEquals("Label From Android", guide.portName)
        assertTrue(guide.rom.contains("Select the game ISO, its title update, and any DLC files together."))
        assertTrue(guide.rom.contains("File: game.iso"))
        assertTrue(guide.saves.contains("allow Unleashed Recomp game files"))
        assertNull(guide.saveWarning)
    }
}

class CatalogAssetRuleTest {
    @Test
    fun aCatalogEntryWithOriginalAssetsIsRefused() {
        val entry = ownRecompApps.first().catalogEntry().copy(id = "example", shipsOriginalAssetsOrCode = true)
        assertTrue(runCatching { requireListable(listOf(entry)) }.isFailure)
        assertEquals(1, requireListable(listOf(entry.copy(shipsOriginalAssetsOrCode = false))).size)
    }

    @Test
    fun aListedPortIsNeverAlsoAnOwnApp() {
        val listed = RecompCatalog.entries.map { it.packageId }.toSet()
        assertTrue(RecompCatalog.ownApps.none { it.packageId in listed })
        val xbox = RecompCatalog.entries.filter { "xbox360" in it.platforms }
        assertEquals(1, xbox.size)
        assertTrue(xbox.single().matches(Game("romm", "1", "xbox360", Availability.RemoteOnly, "Skate 3"), emptyList()))
        assertFalse(xbox.single().matches(Game("romm", "1", "xbox360", Availability.RemoteOnly, "Skate 2"), emptyList()))
    }
}
