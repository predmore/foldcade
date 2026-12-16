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
    override val firstPlayNote = (if (disc) "RetroDS shows a map or game details on the bottom screen in supported games. It needs .cue games and a US PlayStation BIOS, which Foldcade copies from RomM or your BIOS folder."
        else "RetroDS shows a map or game details on the bottom screen in supported games.") +
        "\n1. Open RetroDS and allow All files access." +
        "\n2. In RetroDS, turn off Settings › In-Game › Auto-load so you start from your synced save." +
        "\n3. When you’re done, save in the game, press L3 (push in the left stick) and choose Close RetroDS. If sync is set up, Foldcade then syncs the save."

    override fun validatePath(path: String) {
        val ext = path.substringAfterLast('.', "").lowercase()
        if (disc && ext != "cue") throw PluginException.NotFound("RetroDS needs a .cue file and its tracks. Choose another emulator under Y › Open with.")
        if (!disc && ext !in setOf("sfc", "smc", "swc", "fig", "zip"))
            throw PluginException.NotFound("RetroDS opens .sfc, .smc, .swc, .fig and .zip games. Choose another emulator under Y › Open with.")
    }

    override fun firmwareFileName(name: String): String? =
        if (disc && name.substringAfterLast('.').lowercase() in setOf("bin", "rom", "zip")) "bios/$BIOS" else null

    override val firmwareHeaderSize = 524289

    fun installedBios(folder: SaveFolderAccess): String? =
        folder.read("bios/$BIOS", firmwareHeaderSize)?.let(::model)

    override fun chooseFirmware(offered: List<FirmwareOffer>): List<FirmwareOffer> {
        if (!disc) return emptyList()
        // Prefer the image RetroDS documents, then the other recognized US revisions.
        return offered.mapNotNull { offer -> model(offer.header)?.let { it to offer } }
            .minByOrNull { (name, _) -> if (name == "SCPH-5501") 0 else 1 }?.second?.let(::listOf).orEmpty()
    }

    // Match emu_bios_present for an existing BIOS. Only an incoming copy needs a known hash.
    override fun needsFirmware(folder: SaveFolderAccess) = disc && folder.list("bios").orEmpty().none {
        !it.isFolder && it.size > 0 && it.name.equals(BIOS, ignoreCase = true)
    }
    override fun missingFirmware(game: Game, folder: SaveFolderAccess) =
        if (needsFirmware(folder)) listOf("US version, $BIOS") else emptyList()

    private fun model(bytes: ByteArray): String? {
        if (bytes.size != 524288) return null
        val hash = MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }
        return usImages[hash]
    }

    companion object {
        const val BIOS = "scph5501.bin"

        // RetroDS 1.2.0 src/emu.c checks the filename. Its SwanStation core identifies
        // the image by bytes (libretro/swanstation 631f0fb, src/core/bios.cpp, NTSC_U).
        internal val usImages = mapOf(
            "490f666e1afb15b7362b406ed1cea246" to "SCPH-5501",
            "924e392ed05558ffdb115408c263dccf" to "SCPH-1001",
            "dc2b9bf8da62ec93e868cfd29f0d067d" to "SCPH-1001",
            "da27e8b6dab242d8f91a9b25d80c63b8" to "SCPH-1001",
            "1e68c231d0896b7eadcad1d7d8e76129" to "SCPH-7001",
            "9a09ab7e49b422c007e6d54d7c49b965" to "SCPH-101",
            "6e3735ff4c7dc899ee98981385f6f3d0" to "SCPH-101",
        )
    }
}
