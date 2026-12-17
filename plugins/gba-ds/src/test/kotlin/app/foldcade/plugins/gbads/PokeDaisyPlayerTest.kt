package app.foldcade.plugins.gbads

import app.foldcade.api.plugin.*
import java.util.ServiceLoader
import org.junit.Assert.*
import org.junit.Test

class PokeDaisyPlayerTest {
    @Test fun onePathOnlyPlayerPerSystem() {
        val players = ServiceLoader.load(PluginEntry::class.java).filterIsInstance<PokeDaisyEntry>().single().players
        assertEquals(listOf("game-boy-advance", "game-boy", "game-boy-color", "nintendo-ds"), players.map { it.platformId })
        for (player in players) {
            val game = Game("romm", "11", player.platformId, Availability.Cached, "Test")
            val path = "/storage/emulated/0/Games/A Game.gba"
            val pkg = "com.pokedaisy.app"
            val request = LaunchRequest(game, LaunchTarget.SharedFile(path, "content://test/game"), pkg)
            assertEquals("pokedaisy.${player.platformId}", player.id)
            assertTrue(player.opensByPath && player.needsLocalFile && player.occupiesBothDisplays)
            assertEquals(StartDisplay.Primary, player.startDisplay)
            assertFalse(player.supportsSaveSync(game))
            assertTrue(player.saveDeclarations(game).isEmpty())
            player.bindBridge(null)
            assertTrue(player.supportsSaveSync(game))
            assertEquals(listOf(SaveDeclaration("pokedaisy", null)), player.saveDeclarations(game))
            assertEquals(PlayerIntent(packageName = pkg, componentClass = "$pkg.LaunchActivity",
                action = "android.intent.action.MAIN", extras = listOf(PlayerExtra.Text("rom", path)),
                flags = setOf(LaunchFlag.NewTask, LaunchFlag.SameStartResumes)), player.launchIntent(request))
            assertThrows(PluginException.NotFound::class.java) {
                player.launchIntent(request.copy(target = LaunchTarget.ContentUri("content://test/game")))
            }
            assertThrows(PluginException.NotFound::class.java) { player.launchIntent(request.copy(resolvedPackage = "other")) }
        }
    }
}
