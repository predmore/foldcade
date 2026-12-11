package app.foldcade.plugins.fractal

import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.GameFileReader
import app.foldcade.api.plugin.LaunchFlag
import app.foldcade.api.plugin.LaunchRequest
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.api.plugin.PLUGIN_API_MINOR
import app.foldcade.api.plugin.PLUGIN_API_VERSION
import app.foldcade.api.plugin.Player
import app.foldcade.api.plugin.PlayerIntent
import app.foldcade.api.plugin.PluginEntry
import app.foldcade.api.plugin.PluginException
import app.foldcade.api.plugin.SaveDeclaration
import app.foldcade.api.plugin.SaveFolderAccess
import app.foldcade.api.plugin.SaveFolderHolder
import app.foldcade.api.plugin.SaveFolderPart
import app.foldcade.api.plugin.SaveSyncScope
import app.foldcade.api.plugin.SaveSyncState
import app.foldcade.api.plugin.StartDisplay
import java.util.Locale

/**
 * Wii U player for Fractal. The platform id is the local-folder catalog's `wiiu`.
 * This entry does not declare that platform again, and does not scan a folder.
 *
 * This bundled entry is licensed under MIT. Fractal itself is MPL-2.0, with some
 * GPL-3.0 files; Foldcade only starts the installed app by intent and reads the
 * files it writes through its own documents provider.
 */
class FractalEntry : PluginEntry {
    override val apiVersion: Int = PLUGIN_API_VERSION
    override val apiMinor: Int = PLUGIN_API_MINOR

    val player: FractalPlayer = FractalPlayer()

    override val players: List<Player> = listOf(player)
}

/**
 * Fractal (read from 0.3-beta, `dev.dfd.fractal`), a Wii U emulator from Cemu.
 *
 * Read from its manifest, not yet seen on a device: `EmulationActivity` is exported,
 * `singleTop`, and runs in its `:EmulationProcess`. It takes the game as the
 * intent's data, a content URI it reads through its own storage layer, unless the
 * string extra `dev.dfd.fractal.LaunchPath` names it first. Its VIEW filter
 * matches on the file's ending, which fails for a name with an earlier dot, so the
 * start names the activity, not a filter. The URI is granted for reading. A game
 * kept as a folder starts from `code/<name>.rpx`; the shell grants the tree it is
 * in with it, so Fractal can read the `content` and `meta` folders beside `code`.
 *
 * The flags are aPS3e's and Xendroid+'s: [LaunchFlag.NewTask] with
 * [LaunchFlag.ClearTask] and [LaunchFlag.ClearTop] replace a game already running,
 * and [LaunchFlag.SameStartResumes] has the shell send the same start again,
 * without the clears, to bring it back. Assumed until seen on a device.
 *
 * On the Thor it starts on the primary display and takes both. Seen with a running game
 * on 0.3-beta: the GamePad's screen is off until the user turns on Show GamePad screen in
 * Fractal's Game menu (Back during a game); Fractal then shows it on the bottom display and
 * keeps the setting. Foldcade doesn't change Fractal's settings, so [firstPlayNote] says how,
 * once, and [bottomScreenHint] says it again on Foldcade's backdrop on the bottom display,
 * which is all that shows there until the GamePad screen covers it.
 *
 * Its data folder is `Android/data/dev.dfd.fractal/files`, or a folder the user
 * chose in Fractal, which it publishes as the root, `root`, of its documents
 * provider. A game's saves are `mlc01/usr/save/<title id high>/<title id low>`,
 * every account's save and its `meta` folder together. Only a `.wua` names its
 * title id in a form Foldcade reads for certain, see [wuaTitleId]: a game kept as
 * a folder is served by RomM as a zip, so no RomM copy ever matches it, and a
 * `.wud`, `.wux`, `.iso` or loose `.rpx` doesn't say which game it is without
 * decrypting it. Their saves stay with Fractal. So does everything when Fractal's
 * settings keep `mlc01` in another folder, see [readMlcPlace].
 */
class FractalPlayer : Player, SaveFolderHolder {
    override val id: String = ID
    override val displayName: String = DISPLAY_NAME
    override val platformId: String = PLATFORM_ID
    override val packageNames: List<String> = listOf(PACKAGE)
    override val needsLocalFile: Boolean = true
    override val startDisplay: StartDisplay = StartDisplay.Primary
    override val occupiesBothDisplays: Boolean = true
    override val requiresImportedGame: Boolean = false

    @Volatile
    private var saveFolder: String? = null

    override fun bindSaveFolder(contentUri: String) {
        saveFolder = contentUri.takeIf { it.startsWith("content:") }
    }

    override fun hasSaveFolder(): Boolean = saveFolder != null

    /** Fractal's own data folder, as the root the picker opens at. */
    override val suggestedSaveFolder: String = DATA_FOLDER

    /** Once Fractal has been opened, its data folder holds its settings and its Wii U storage. */
    override val saveFolderMarkers: Set<String> = setOf(SETTINGS, MLC)

    override fun saveDeclarations(game: Game): List<SaveDeclaration> =
        saveFolder?.let { listOf(SaveDeclaration(SLOT, it)) }.orEmpty()

    /**
     * A `.wua` game's save folder, with its files at the root of the zip. Fractal makes it
     * at the game's first save; the shell makes it when it places one first. Null, so
     * nothing is read or written, for any other file, while the settings keep `mlc01`
     * elsewhere, or when the archive doesn't name exactly one game.
     */
    override fun findSaveFolderParts(slot: String, game: GameFileReader, folder: SaveFolderAccess): List<SaveFolderPart>? {
        if (slot != SLOT || !syncsFile(game.fileName)) return null
        if (readMlcPlace(folder) != MlcPlace.DataFolder) return null
        val titleId = wuaTitleId(game) ?: return null
        return listOf(SaveFolderPart("", savePath(titleId)))
    }

    /** Its saves are folders, not a memory card. */
    override val saveSyncLabel: String = "Saves"

    /** Only a `.wua` game's saves can be placed, see [findSaveFolderParts]. */
    override val saveSyncScope: SaveSyncScope = SaveSyncScope(
        caption = "Syncs .wua game saves",
        detail = "Only .wua games sync. Game folders, disc images and homebrew don’t yet.",
        pendingCaption = "Syncs .wua saves after setup",
        pendingDetail = "Only .wua games sync. Follow the note below to start.",
    )

    override fun saveSyncState(folder: SaveFolderAccess): SaveSyncState = when (readMlcPlace(folder)) {
        MlcPlace.DataFolder -> SaveSyncState.Syncing
        MlcPlace.Elsewhere -> SaveSyncState.NeedsSetup(MLC_ELSEWHERE)
        MlcPlace.Unreadable -> SaveSyncState.NeedsSetup(UNREADABLE)
    }

    override val firstPlayNote: String = FIRST_PLAY_NOTE

    // The switch is in the Game menu, during a game: Fractal's home screen can't turn it on.
    override val firstPlayNoteInGame: Boolean = true

    // The note is shown once, before the game. This stays under the game until Fractal draws there.
    override val bottomScreenHint: String = BOTTOM_SCREEN_HINT

    override fun launchIntent(request: LaunchRequest): PlayerIntent {
        if (request.resolvedPackage !in packageNames) throw PluginException.NotFound("$DISPLAY_NAME isn’t installed.")
        val uri = (request.target as? LaunchTarget.ContentUri)?.uri?.takeIf { it.startsWith("content:") }
            ?: throw PluginException.NotFound("$DISPLAY_NAME needs a content URI.")
        if (!opensFile(documentName(uri))) throw PluginException.NotFound(WRONG_FILE)
        return PlayerIntent(
            packageName = request.resolvedPackage,
            componentClass = EMULATION_ACTIVITY,
            action = ACTION_VIEW,
            dataUri = uri,
            grantReadUri = true,
            flags = setOf(LaunchFlag.NewTask, LaunchFlag.ClearTop, LaunchFlag.ClearTask, LaunchFlag.SameStartResumes),
        )
    }

    companion object {
        const val ID: String = "fractal"
        const val DISPLAY_NAME: String = "Fractal"
        const val PLATFORM_ID: String = "wiiu"
        const val PACKAGE: String = "dev.dfd.fractal"

        const val EMULATION_ACTIVITY: String = "dev.dfd.fractal.emulation.EmulationActivity"
        const val ACTION_VIEW: String = "android.intent.action.VIEW"

        /** Fractal's documents provider. Its root document, `root`, is the data folder. */
        const val PROVIDER: String = "$PACKAGE.provider"
        const val DATA_FOLDER: String = "content://$PROVIDER/root/root"

        const val SETTINGS: String = "settings.xml"
        const val MLC: String = "mlc01"
        const val SLOT: String = "saves"

        /** Every ending Fractal opens: archives and disc images, homebrew, and the `.rpx` in a folder game’s `code` folder. */
        val GAME_ENDINGS: Set<String> = setOf("wua", "wux", "wud", "iso", "rpx", "wuhb", "elf")

        /** True for a file Fractal starts, by its ending. */
        fun opensFile(name: String): Boolean = name.substringAfterLast('.', "").lowercase(Locale.ROOT) in GAME_ENDINGS

        /** True for a file whose saves Foldcade places: a `.wua`. */
        fun syncsFile(name: String?): Boolean = name?.endsWith(".wua", ignoreCase = true) == true

        /** A game's save folder below the data folder, by its 16-digit title id. */
        fun savePath(titleId: String): String {
            require(Regex("[0-9a-f]{16}").matches(titleId))
            return "$MLC/usr/save/${titleId.substring(0, 8)}/${titleId.substring(8)}"
        }

        /**
         * The file name a content URI's last path segment ends with: a storage document id
         * such as `primary:Wii U/Game.wua`, or a plain file URI's name.
         */
        fun documentName(uri: String): String {
            val segment = uri.substringBefore('?').substringBefore('#').substringAfterLast('/')
            val decoded = try {
                java.net.URLDecoder.decode(segment.replace("+", "%2B"), Charsets.UTF_8.name())
            } catch (_: IllegalArgumentException) {
                segment
            }
            return decoded.substringAfterLast('/').substringAfterLast(':')
        }

        const val MLC_ELSEWHERE: String =
            "Fractal keeps its Wii U storage (mlc01) in another folder, so Foldcade can’t find its saves. Set it back to Fractal’s default folder in Fractal’s settings."
        const val UNREADABLE: String = "Foldcade can’t read Fractal’s settings, so it can’t find its saves. Open Fractal once, then check again."
        /** Fractal's own labels, as 0.3-beta shows them. */
        const val FIRST_PLAY_NOTE: String =
            "Fractal is in beta. Its GamePad screen is off until you turn it on:\n" +
                "1. In a game, press Back to open Fractal’s Game menu.\n" +
                "2. Turn on Show GamePad screen to see it on the bottom screen."
        /**
         * On the bottom screen under a Fractal game until the GamePad screen covers it, in
         * Fractal's own labels, for a user who has left the note behind.
         */
        const val BOTTOM_SCREEN_HINT: String =
            "The GamePad screen is off.\n" +
                "Press Back to open Fractal’s Game menu,\n" +
                "then turn on Show GamePad screen."
        const val WRONG_FILE: String = "Fractal opens Wii U games as .wua, .wux, .wud, .iso, .rpx or .wuhb."
    }
}
