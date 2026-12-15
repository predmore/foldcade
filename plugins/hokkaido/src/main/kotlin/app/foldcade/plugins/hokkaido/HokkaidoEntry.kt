package app.foldcade.plugins.hokkaido

import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.LaunchFlag
import app.foldcade.api.plugin.LaunchRequest
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.api.plugin.PLUGIN_API_MINOR
import app.foldcade.api.plugin.PLUGIN_API_VERSION
import app.foldcade.api.plugin.Player
import app.foldcade.api.plugin.PlayerExtra
import app.foldcade.api.plugin.PlayerIntent
import app.foldcade.api.plugin.PluginEntry
import app.foldcade.api.plugin.PluginException
import app.foldcade.api.plugin.SaveDeclaration
import app.foldcade.api.plugin.SaveFolderHolder
import app.foldcade.api.plugin.StartDisplay

/**
 * Nintendo Switch 2 player for Hokkaido. The platform id is the local-folder catalog's
 * `nintendo-switch-2`. This entry does not declare that platform again, and does not scan a folder.
 *
 * This bundled entry is licensed under MIT. Hokkaido itself is GPL-3.0; Foldcade only
 * installs its published release and starts it by intent.
 */
class HokkaidoEntry : PluginEntry {
    override val apiVersion: Int = PLUGIN_API_VERSION
    override val apiMinor: Int = PLUGIN_API_MINOR

    val player: HokkaidoPlayer = HokkaidoPlayer()

    override val players: List<Player> = listOf(player)
}

/**
 * Hokkaido (read from 0.8.1). It keeps the application id `dev.lichii.android` from its
 * earlier name, so installs update in place.
 *
 * The launch starts its exported `EmulationActivity` with `VIEW` and `application/octet-stream`
 * (src/android/app/src/main/AndroidManifest.xml:81-103 @ android-0.8.1). Banana Native needs
 * a path and can't resolve Foldcade's content links (utils/GameEngine.kt:161-174 @ android-0.8.1).
 * With All files access, send a plain path when possible. GameHelper hands the URI string
 * to native code, while Banana reads the decoded path, so both must name the same file.
 * Otherwise keep the content link and read grant for Hokkaido's own engine
 * (model/Game.kt:121, fragments/EmulationFragment.kt:243-247 @ android-0.8.1).
 *
 * A game dumped as folders (see `Switch2Dump.kt` in local-folder) can't open by a content URI.
 * Hokkaido's own library starts one with the folder's path in the `exefs_path` extra
 * (model/Game.kt:83-91 @ android-0.8.1), which it reads before the data URI
 * (activities/EmulationActivity.kt:281-283, fragments/EmulationFragment.kt:241-242), and finds
 * the game and its newest update from there (utils/GameHelper.kt:349-373). That extra isn't
 * documented, so only a dump uses it, with the dump's `main.npdm` as the data URI to match the
 * filter. Reading the path needs Hokkaido's All files access (utils/GameHelper.kt:160, :389-391);
 * without it Hokkaido can't read the folder and refuses the game, with a message that may blame
 * keys or say no game is present, so [firstPlayNote] says to give it that access, and the shell says it
 * again when that access is missing.
 *
 * Hokkaido then starts the game on the engine chosen for it in Hokkaido, its own or Banana
 * Native, handing the start on to its home screen for the latter (EmulationActivity.kt:274-298,
 * utils/GameEngine.kt:119-125 @ android-0.8.1). Foldcade doesn't choose the engine.
 *
 * The activity is single-top, and any start that carries a file while a game runs is taken as
 * a switch to that file. So the flags clear its task: a new game replaces the running one the
 * way Xendroid+'s does. The start isn't sent again to resume ([LaunchFlag.SameStartResumes]),
 * since that would load the game over itself; the shell resumes through Hokkaido's launcher,
 * which is a different activity.
 *
 * Both engines keep committed account saves in the same NAND. Only Foldcade Thor's
 * authorized bridge can link this player's private data. The shell resolves the live profile.
 *
 * Hokkaido needs the player's own keys and firmware, set up in Hokkaido, before any game starts.
 * Foldcade can't check that, so [firstPlayNote] says it once.
 */
class HokkaidoPlayer : Player, SaveFolderHolder {
    override val id: String = ID
    override val displayName: String = DISPLAY_NAME
    override val platformId: String = PLATFORM_ID
    override val packageNames: List<String> = listOf(PACKAGE)
    override val needsLocalFile: Boolean = true
    override val prefersSharedFile: Boolean = true
    override val startDisplay: StartDisplay = StartDisplay.PickerChoice
    override val occupiesBothDisplays: Boolean = false
    override val requiresImportedGame: Boolean = false

    @Volatile
    private var saveFolder: String? = null

    override fun bindSaveFolder(contentUri: String) {
        saveFolder = contentUri.takeIf { it == RELEASE_TREE || it == DEBUG_TREE }
    }

    val linkedTree: String? get() = saveFolder

    override fun hasSaveFolder() = saveFolder != null

    override fun saveDeclarations(game: Game): List<SaveDeclaration> =
        saveFolder?.let { listOf(SaveDeclaration("savedata", it)) }.orEmpty()

    override fun supportsSaveSync(game: Game): Boolean = hasSaveFolder()

    override val firstPlayNote: String = FIRST_PLAY_NOTE

    /**
     * The running shell's own found-folders authority, `<its application id>.library`, which the shell sets
     * once its plugins load. Only that one is read as a path besides Android's external storage provider:
     * another app could register a lookalike, such as another build's, and serve ids of its choosing.
     * Null until set, and then only Android's provider is read.
     */
    @Volatile
    var libraryAuthority: String? = null

    override fun launchIntent(request: LaunchRequest): PlayerIntent {
        if (request.resolvedPackage !in packageNames) throw PluginException.NotFound("$DISPLAY_NAME isn’t installed.")
        val shared = request.target as? LaunchTarget.SharedFile
        val uri = (shared?.uri ?: (request.target as? LaunchTarget.ContentUri)?.uri)?.takeIf { it.startsWith("content:") }
            ?: throw PluginException.NotFound("$DISPLAY_NAME opens games from a content link.")
        val extras = if (isDumpStart(uri)) {
            val folder = dumpFolderPath(uri, libraryAuthority)
                ?: throw PluginException.NotFound("$DISPLAY_NAME opens a game folder only from this device’s storage.")
            listOf(PlayerExtra.Text(EXTRA_EXEFS_PATH, folder))
        } else {
            emptyList()
        }
        val path = shared?.path?.takeIf { path ->
            extras.isEmpty() && path.startsWith('/') && path.none { it in PATH_UNSAFE }
        }
        return PlayerIntent(
            packageName = request.resolvedPackage,
            componentClass = EMULATION_ACTIVITY,
            action = ACTION_VIEW,
            dataUri = path ?: uri,
            extras = extras,
            mimeType = MIME_TYPE,
            grantReadUri = path == null,
            flags = setOf(LaunchFlag.NewTask, LaunchFlag.ClearTop, LaunchFlag.ClearTask),
        )
    }

    companion object {
        const val RELEASE_TREE = "content://app.foldcade.thor.saves/tree/hokkaido"
        const val DEBUG_TREE = "content://app.foldcade.thor.debug.saves/tree/hokkaido"
        const val ID: String = "hokkaido"
        const val DISPLAY_NAME: String = "Hokkaido"
        const val PLATFORM_ID: String = "nintendo-switch-2"
        const val PACKAGE: String = "dev.lichii.android"

        /**
         * Characters a scheme-less path can't carry through `Uri.parse`: `%` is decoded by `Uri.getPath`,
         * `#` and `?` end the path, and any `:` is read as the end of a scheme, so Banana Native would get no path.
         */
        private const val PATH_UNSAFE: String = "%#?:"

        const val EMULATION_ACTIVITY: String = "org.yuzu.yuzu_emu.activities.EmulationActivity"
        const val ACTION_VIEW: String = "android.intent.action.VIEW"
        const val MIME_TYPE: String = "application/octet-stream"

        /** The game folder Hokkaido's library starts a dump from, a filesystem path (model/Game.kt:83-91 @ android-0.8.1). */
        const val EXTRA_EXEFS_PATH: String = "exefs_path"

        const val FIRST_PLAY_NOTE: String =
            "Hokkaido is experimental and untested on the AYN Thor. A game’s first start can take a while.\n" +
                "1. Add keys and firmware dumped from your own console. With Foldcade Thor, put them in RomM, and Foldcade adds any that are missing when you start a game with Hokkaido closed. If this is Hokkaido’s first start, close Hokkaido once it opens, then start the game again. Without Foldcade Thor, add them in Hokkaido.\n" +
                "2. Give Hokkaido All files access in Android’s settings. Game folders and games set to Banana Native need it.\n" +
                "3. If games look wrong, try another graphics driver in Hokkaido’s settings."
    }
}

/**
 * True when [uri] is a Switch 2 dump's start file, `main.npdm`, which Hokkaido can't open by
 * its content URI. Read from the decoded URI. A provider with opaque ids hides it, and the start
 * goes as a file's would, which Hokkaido refuses as it would any file it can't open.
 */
internal fun isDumpStart(uri: String): Boolean =
    percentDecode(uri.substringBefore('?').substringBefore('#'))?.substringAfterLast('/')
        ?.equals(MAIN_NPDM, ignoreCase = true) == true

/**
 * The folder a dump's `<game>/base/exefs/main.npdm` is in, `<game>`, as a path in shared storage,
 * or null when [uri] has none. Only two providers are read: Android's external storage provider,
 * for a folder the player picked, and [libraryAuthority], the running Foldcade's own found-folders
 * provider (LibraryFilesProvider), for folders found with All files access. Both write document ids as
 * `primary:<path>`, `home:<path>` (the Documents folder) or `<volume>:<path>`, a removable
 * volume such as `1A2B-3C4D`, as the shell's own SharedPaths reads them.
 */
internal fun dumpFolderPath(uri: String, libraryAuthority: String? = null): String? {
    if (!uri.startsWith("content://")) return null
    val authority = uri.removePrefix("content://").substringBefore('/')
    if (authority != EXTERNAL_STORAGE && (libraryAuthority == null || authority != libraryAuthority)) return null
    val segments = uri.removePrefix("content://$authority/").substringBefore('?').substringBefore('#').split('/')
    val documentId = when {
        segments.size == 2 && segments[0] == "document" -> segments[1]
        segments.size == 4 && segments[0] == "tree" && segments[2] == "document" -> segments[3]
        else -> return null
    }.let(::percentDecode) ?: return null
    val volume = documentId.substringBefore(':', missingDelimiterValue = "")
    val root = when {
        volume == "primary" -> PRIMARY
        volume == "home" -> "$PRIMARY/Documents"
        VOLUME.matches(volume) -> "/storage/$volume"
        else -> return null
    }
    val parts = documentId.substringAfter(':').split('/').filter { it.isNotEmpty() }
    if (parts.any { it == "." || it == ".." || '\u0000' in it }) return null
    // At least the game's own folder above base/exefs/main.npdm.
    if (parts.size < 4) return null
    val (base, exefs, start) = parts.takeLast(3)
    if (!base.equals("base", ignoreCase = true) || !exefs.equals("exefs", ignoreCase = true) ||
        !start.equals(MAIN_NPDM, ignoreCase = true)) return null
    return root + "/" + parts.dropLast(3).joinToString("/")
}

/** RFC 3986 percent-decoding as UTF-8. Null for a broken escape. */
private fun percentDecode(text: String): String? {
    val out = java.io.ByteArrayOutputStream(text.length)
    var i = 0
    while (i < text.length) {
        val c = text[i]
        if (c == '%') {
            val byte = text.substring(i + 1, minOf(i + 3, text.length)).takeIf { it.length == 2 }?.toIntOrNull(16)
                ?: return null
            out.write(byte)
            i += 3
        } else {
            out.write(c.toString().toByteArray(Charsets.UTF_8))
            i += 1
        }
    }
    return out.toString(Charsets.UTF_8.name())
}

private const val MAIN_NPDM = "main.npdm"
private const val EXTERNAL_STORAGE = "com.android.externalstorage.documents"
private const val PRIMARY = "/storage/emulated/0"

/** A removable volume's id, as the provider names it: `1A2B-3C4D`. */
private val VOLUME = Regex("[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}")
