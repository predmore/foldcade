package app.foldcade.plugins.ppsspp

import app.foldcade.api.plugin.*

/** PSP saves, separately from the launch-only emulator table. Licensed under MIT. */
class PpssppEntry : PluginEntry {
    override val apiVersion = PLUGIN_API_VERSION
    override val apiMinor = PLUGIN_API_MINOR
    override val players: List<Player> = listOf(PpssppPlayer(), PpssppPlayer(duo = true))
}

class PpssppPlayer(val duo: Boolean = false) : Player, SaveFolderHolder, SaveLocationProbe {
    // Keep the former table id, including saved per-game emulator choices.
    override val id = if (duo) DUO_ID else STOCK_ID
    override val displayName = if (duo) "PPSSPP Duo" else "PPSSPP"
    override val platformId = "psp"
    override val packageNames = if (duo) listOf(DUO_PACKAGE) else listOf("org.ppsspp.ppssppgold", "org.ppsspp.ppsspp")
    override val needsLocalFile = true
    override val startDisplay = if (duo) StartDisplay.Primary else StartDisplay.PickerChoice
    override val occupiesBothDisplays = duo
    override val requiresImportedGame = false
    override val firstPlayNote = if (duo) duoSetup(privateStick = false) else null

    fun duoSetup(privateStick: Boolean): String {
        val choice = if (privateStick) "choose Skip for now, or create" else "create"
        return "PPSSPP Duo shows a dashboard, a touch gamepad or a game companion on the bottom screen.\n" +
            "1. On its Welcome screen, $choice a new folder such as Duo/PSP.\n" +
            "2. Don’t choose the PSP folder PPSSPP already uses. Your saves still reach PPSSPP through RomM."
    }

    @Volatile private var folder: String? = null
    override fun bindSaveFolder(contentUri: String) { folder = contentUri.takeIf { it.startsWith("content:") } }
    override fun hasSaveFolder() = folder != null
    // PPSSPP Core/Config.cpp GetSysDirectory and UI/MemStickScreen.cpp:
    // https://github.com/hrydgard/ppsspp/tree/3bc60270eae3069f13dfbfdb7292a7e1375de6f6
    // Pick PSP itself, whose children include SAVEDATA and SYSTEM.
    override val saveFolderPlaces = if (duo) listOf("Android/data/$DUO_PACKAGE/files/PSP") else listOf("PSP",
        "Android/data/org.ppsspp.ppsspp/files/PSP", "Android/data/org.ppsspp.ppssppgold/files/PSP")
    override val saveFolderMarkers = setOf("SAVEDATA", "SYSTEM")
    override val saveFolderPickedInPlayer = true
    override val suggestedSaveFolder = if (duo) null else "content://com.android.externalstorage.documents/document/primary%3APSP"
    override fun saveDeclarations(game: Game) = listOf(SaveDeclaration(SLOT, folder))

    // The active Memory Stick selection is in PPSSPP's private memstick_dir.txt.
    override val saveConfigPrivate = true

    // 1.20.4 lacks the hook. Newer source has a startup-only override that also
    // selects the settings folder. No Free or Gold APK is approved for pinning.
    override fun pinsSaveFolder(packageName: String, versionCode: Long): Boolean = false

    // Argosy uses the same prefix-folder ZIP layout:
    // https://github.com/rommapp/argosy-launcher/blob/dbe576f3cfa5dfb9db7001f3d2de7f473e5238fe/app/src/main/kotlin/com/nendo/argosy/data/sync/platform/PrefixBundleFolderHandler.kt
    override fun findSaveFolders(slot: String, game: GameFileReader, folder: SaveFolderAccess, forLaunch: Boolean): SaveFolderSearch? =
        if (slot == SLOT) pspDiscId(game)?.let { SaveFolderSearch("SAVEDATA", it) } else null

    override fun saveArchiveFilter(slot: String, game: GameFileReader): SaveArchiveFilter? {
        if (slot != SLOT) return null
        val id = pspDiscId(game) ?: return null
        return object : SaveArchiveFilter {
            override val headerSize = 0
            // A substring match alone could steal a different game's folder. Require
            // the actual nine-character DISC_ID at the start, without normalization.
            override fun accepts(path: String, header: ByteArray) = path.substringBefore('/').startsWith(id)
        }
    }

    override fun launchIntent(request: LaunchRequest): PlayerIntent {
        if (request.resolvedPackage !in packageNames) throw PluginException.NotFound("$displayName is not installed.")
        val uri = (request.target as? LaunchTarget.ContentUri)?.uri?.takeIf { it.startsWith("content:") }
            ?: throw PluginException.NotFound("$displayName can’t open this game file.")
        return PlayerIntent(request.resolvedPackage, "org.ppsspp.ppsspp.PpssppActivity", "android.intent.action.VIEW",
            dataUri = uri, grantReadUri = true,
            flags = setOf(LaunchFlag.NewTask, LaunchFlag.ClearTop, LaunchFlag.ClearTask))
    }

    companion object {
        const val SLOT = "savedata"
        const val STOCK_ID = "ppsspp.psp"
        const val DUO_ID = "ppsspp-duo.psp"
        const val DUO_PACKAGE = "org.ppsspp.ppssppduo"
    }
}
