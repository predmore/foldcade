package app.foldcade.plugins.gbads

import app.foldcade.api.plugin.*
import java.security.MessageDigest

class RetroDsEntry : PluginEntry {
    override val apiVersion = PLUGIN_API_VERSION
    override val apiMinor = PLUGIN_API_MINOR
    override val players = listOf("snes", "playstation").map(::RetroDsPlayer)
}

class RetroDsPlayer(platformId: String) : DualScreenPlayer(platformId, DsApp.Retro) {
    private val disc = platformId == "playstation"
    override val firstPlayNote = (if (disc) "RetroDS needs a .cue file, its tracks and scph5501.bin in RetroDS/bios."
        else "RetroDS shows a map or game details on the bottom screen in supported games.") +
        "\n1. Open RetroDS and allow All files access." +
        "\n2. In RetroDS, turn off Settings › In-Game › Auto-load so you start from your synced save." +
        "\n3. When you’re done, save in the game, press L3 and choose Close RetroDS."

    override fun validatePath(path: String) {
        val ext = path.substringAfterLast('.', "").lowercase()
        if (disc && ext != "cue") throw PluginException.NotFound("RetroDS needs a .cue file and its tracks. Choose another emulator under Y › Open with.")
        if (!disc && ext !in setOf("sfc", "smc", "swc", "fig", "zip"))
            throw PluginException.NotFound("RetroDS opens .sfc, .smc, .swc, .fig and .zip games.")
    }

    override fun firmwareFileName(name: String): String? =
        if (disc && name.substringAfterLast('.').lowercase() in setOf("bin", "rom", "zip")) "bios/$BIOS" else null

    override val firmwareHeaderSize = 524289
    private fun matches(bytes: ByteArray?) = bytes?.size == 524288 &&
        MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) } == "490f666e1afb15b7362b406ed1cea246"

    override fun chooseFirmware(offered: List<FirmwareOffer>) = offered.filter { disc && matches(it.header) }.take(1)
    override fun needsFirmware(folder: SaveFolderAccess) = disc && !matches(folder.read("bios/$BIOS", firmwareHeaderSize))
    override fun missingFirmware(game: Game, folder: SaveFolderAccess) = if (needsFirmware(folder)) listOf(BIOS) else emptyList()

    companion object { const val BIOS = "scph5501.bin" }
}
