package app.foldcade.plugins.gbads

import app.foldcade.api.plugin.*

class PokeDaisyEntry : PluginEntry {
    override val apiVersion = PLUGIN_API_VERSION
    override val apiMinor = PLUGIN_API_MINOR
    override val players = listOf("game-boy-advance", "game-boy", "game-boy-color", "nintendo-ds").map(::PokeDaisyPlayer)
}

class PokeDaisyPlayer(platformId: String) : DualScreenPlayer(platformId, DsApp.Poke) {
    override val firstPlayNote = "PokeDaisy shows your party, map, bag and battle details on the bottom screen in supported Pokémon games and ROM hacks.\n" +
        "1. Open PokeDaisy, finish its setup and allow All files access.\n" +
        "2. If you’re signed in to PokeDaisy Cloud, turn off Settings › Cloud sync › Sync saves in PokeDaisy so it and RomM don’t both change your save.\n" +
        "3. When you’re done, save in the game, tap the gear on the bottom screen and choose App › Close game. If sync is set up, Foldcade then syncs the save."

    companion object {
        const val LOCAL = "PokeDaisy saves stay on this device. Sync needs Foldcade Thor on a rooted Thor."
        const val PACKAGE = "com.pokedaisy.app"
        const val SLOT = "pokedaisy"
    }
}
