package app.foldcade.plugins.gamenative

import app.foldcade.api.plugin.GameQuery
import app.foldcade.api.plugin.LaunchRequest
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.api.plugin.PlayerExtra
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class GameNativeShortcutsTest {
    @Test fun installedGamesSharePinsAndExportsButStoreIdsRemainDistinct() = runBlocking {
        val pin = gameNativeShortcut(GameNativePlayer.VANILLA_PACKAGE, "game_42", "Game", true, true)!!
        val installed = listOf(CatalogGame("Game", 42, "STEAM"), CatalogGame("Other", 42, "EPIC"))
        val files = listOf(CatalogGame("Renamed", 42, "STEAM"))
        val library = GameNativeLibrary().apply {
            confirm(mergeGameNativeGames(restoreGameNativePins(listOf(pin), listOf(pin)), files, installed))
        }
        assertEquals(listOf(pin.remoteKey, "EPIC_42"), library.confirmed().map { it.remoteKey })
        assertEquals(42, library.steamArtId(pin.remoteKey))
        val game = library.listGames(PcPlatform.ID, GameQuery()).games.last()
        val launch = GameNativePlayer().launchIntent(LaunchRequest(game, library.ensureLocal(game), GameNativePlayer.VANILLA_PACKAGE))
        assertEquals("app.gamenative.LAUNCH_GAME", launch.action)
        assertEquals(listOf(PlayerExtra.Integer("app_id", 42), PlayerExtra.Text("game_source", "EPIC")), launch.extras)
        assertTrue(GAME_SOURCES.containsAll(listOf("EA", "UBISOFT")))
    }

    @Test fun pinsKeepTheirPublisherAndLaunchTheOriginalIntentWithoutGuessingStore() = runBlocking {
        val pin = gameNativeShortcut(GameNativePlayer.GOLD_PACKAGE, "game_42", "A GOG game", true, true)!!
        assertNull(steamAppId(pin.remoteKey))
        assertEquals(pin, catalogGameFromLine(catalogLine(pin)))
        val library = GameNativeLibrary().apply { confirm(listOf(pin)) }
        val game = library.listGames(PcPlatform.ID, GameQuery()).games.single()
        val target = library.ensureLocal(game) as LaunchTarget.AppRef
        val launch = GameNativePlayer().launchIntent(LaunchRequest(game, target, GameNativePlayer.VANILLA_PACKAGE))
        assertEquals(GameNativePlayer.GOLD_PACKAGE, launch.packageName)
        assertEquals(listOf(PlayerExtra.Text(GameNativePlayer.EXTRA_SHORTCUT_ID, "game_42")), launch.extras)
    }

    @Test fun disabledUnpinnedOrMalformedShortcutsAreIgnored() {
        for (id in listOf("game_0", "game_-2", "game_2147483648", "other_42", "game_42_extra")) {
            assertNull(gameNativeShortcut(GameNativePlayer.VANILLA_PACKAGE, id, "Game", true, true))
        }
        assertNull(gameNativeShortcut("other.app", "game_42", "Game", true, true))
        assertNull(gameNativeShortcut(GameNativePlayer.VANILLA_PACKAGE, "game_42", "Game", true, false))
        assertNull(gameNativeShortcut(GameNativePlayer.VANILLA_PACKAGE, "game_42", "Game", false, true))
    }

    @Test fun onlyAnExportWithTheSameIdAndNameIsDeduplicated() {
        val pin = gameNativeShortcut(GameNativePlayer.VANILLA_PACKAGE, "game_42", "A Game", true, true)!!
        val same = CatalogGame("A Game", 42, "GOG")
        val other = CatalogGame("Another game", 42, "STEAM")
        assertEquals(listOf(same.copy(shortcutPackage = pin.shortcutPackage), other), mergeGameNativeGames(listOf(pin), listOf(same, other)))
        assertEquals(listOf(same, other), mergeGameNativeGames(emptyList(), listOf(same, other)))
    }

    @Test fun aMatchingPinKeepsTheSteamExportIdentityAndArtButLaunchesItsActualPublisher() = runBlocking {
        val pin = gameNativeShortcut(GameNativePlayer.GOLD_PACKAGE, "game_42", "Game", true, true)!!
        val export = CatalogGame("Game", 42, "STEAM")
        val merged = mergeGameNativeGames(listOf(pin), listOf(export)).single()
        assertEquals(export.remoteKey, merged.remoteKey)
        assertEquals(42, steamAppId(merged.remoteKey))
        assertEquals(merged, catalogGameFromLine(catalogLine(merged)))
        val library = GameNativeLibrary().apply { confirm(listOf(merged)) }
        val game = library.listGames(PcPlatform.ID, GameQuery()).games.single()
        val launch = GameNativePlayer().launchIntent(LaunchRequest(game, library.ensureLocal(game), GameNativePlayer.VANILLA_PACKAGE))
        assertEquals(GameNativePlayer.GOLD_PACKAGE, launch.packageName)
        assertTrue(PlayerExtra.Integer(GameNativePlayer.EXTRA_APP_ID, 42) in launch.extras)
        assertTrue(PlayerExtra.Text(GameNativePlayer.EXTRA_GAME_SOURCE, "STEAM") in launch.extras)
        assertFalse(launch.extras.any { it.key == GameNativePlayer.EXTRA_SHORTCUT_ID })
    }

    @Test fun aPinThatPredatesAnExportKeepsItsIdentityAcrossRefreshesAndExportRemoval() {
        val pin = gameNativeShortcut(GameNativePlayer.VANILLA_PACKAGE, "game_42", "Game", true, true)!!
        val stored = listOf(catalogGameFromLine(catalogLine(pin))!!)
        val live = restoreGameNativePins(listOf(pin), stored)
        val merged = mergeGameNativeGames(live, listOf(CatalogGame("Game", 42, "STEAM"))).single()
        assertEquals(pin.remoteKey, merged.remoteKey)
        val library = GameNativeLibrary().apply { confirm(listOf(merged)) }
        assertEquals(42, library.steamArtId(pin.remoteKey))
        val reloaded = restoreGameNativePins(listOf(pin), listOf(catalogGameFromLine(catalogLine(merged))!!))
        assertEquals(merged, reloaded.single())
        assertEquals(merged, mergeGameNativeGames(reloaded, emptyList()).single())
        assertEquals(reloaded, restoreGameNativePins(null, reloaded))
        assertTrue(restoreGameNativePins(emptyList(), reloaded).isEmpty())
    }

    @Test fun sanitizedNamesAndDuplicateExportsStillProduceOneGameAndKeepTheLearnedStore() {
        for ((title, exported) in listOf("Who's Lila?" to "Who's Lila_", "FEAR:Game" to "FEAR Game", "A/B" to "A B")) {
            val pin = gameNativeShortcut(GameNativePlayer.GOLD_PACKAGE, "game_42", title, true, true)!!
            val file = CatalogGame(exported, 42, "GOG")
            val library = GameNativeLibrary().apply { confirm(mergeGameNativeGames(listOf(pin), listOf(file, file))) }
            val merged = library.confirmed().single()
            assertEquals(file.remoteKey, merged.remoteKey)
            assertEquals(title, merged.title)
            assertEquals(pin.shortcutPackage, merged.shortcutPackage)
            val restored = restoreGameNativePins(listOf(pin), listOf(merged)).single()
            assertEquals("GOG", restored.gameSource)
            assertEquals(file.remoteKey, restored.remoteKey)
        }
    }

    @Test fun everyExportSourceKeepsItsStoreInTheLaunchIntent() = runBlocking {
        for (source in GAME_SOURCES) {
            val library = GameNativeLibrary().apply { confirm(listOf(CatalogGame("Game", 42, source))) }
            val game = library.listGames(PcPlatform.ID, GameQuery()).games.single()
            val intent = GameNativePlayer().launchIntent(LaunchRequest(game, library.ensureLocal(game), GameNativePlayer.VANILLA_PACKAGE))
            assertTrue(PlayerExtra.Text(GameNativePlayer.EXTRA_GAME_SOURCE, source) in intent.extras)
            assertEquals(if (source == "STEAM") 42 else null, steamAppId(game.remoteKey))
        }
    }
}
