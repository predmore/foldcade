package app.foldcade.plugins.gbads

import app.foldcade.api.plugin.*

/** MIT. Launches the separately installed GPL-3.0 emulator. */
class GbaDsEntry : PluginEntry {
    override val apiVersion = PLUGIN_API_VERSION
    override val apiMinor = PLUGIN_API_MINOR
    override val players = listOf("game-boy-advance", "game-boy", "game-boy-color").map(::GbaDsPlayer)
}

class GbaDsPlayer(platformId: String) : DualScreenPlayer(platformId, DsApp.Gba) {
    override val firstPlayNote = "GBA DS shows a map or game details on the bottom screen in supported games.\n" +
        "1. Open GBA DS and allow All files access.\n" +
        "2. In GBA DS, turn off Settings › Games › Auto-load, so it doesn’t skip your synced save.\n" +
        "3. When you’re done, save in the game, press Select + Start and choose Close GBA DS. If sync is set up, Foldcade then syncs the save."

    companion object {
        const val LOCAL = "GBA DS saves stay on this device. Sync needs Foldcade Thor on a rooted Thor."
        const val PACKAGE = "io.github.kyannon.gbads"
        const val SLOT = "gbads"
    }
}
