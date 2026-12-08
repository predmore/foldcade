package app.foldcade.plugins.fractal

import app.foldcade.api.plugin.SaveFolderAccess

/** Where Fractal's settings say its Wii U storage, `mlc01`, and so every game's saves, are kept. */
internal enum class MlcPlace {
    /** `mlc01` in the data folder: no settings yet, an empty path, or the default folder's own. */
    DataFolder,

    /** Another folder, which Foldcade can't follow. */
    Elsewhere,

    /** The settings are too large, not text, or name the path more than once. */
    Unreadable,
}

/** Cemu's settings are a few kilobytes; a much larger file isn't them. */
private const val SETTINGS_LIMIT = 256 * 1024

private val MLC_PATH = Regex("""<mlc_path>([^<]*)</mlc_path>""")
private val EMPTY_MLC_PATH = Regex("""<mlc_path\s*/>""")

/**
 * Reads only `<mlc_path>` from `settings.xml` in Fractal's data folder. With no settings,
 * Fractal hasn't been opened, so its storage will be made in the data folder.
 * A path is the data folder's only when it ends in the default data folder's `mlc01`:
 * a custom data folder chosen in Fractal reads as [MlcPlace.Elsewhere], since Foldcade
 * can't tell from here that it is the folder it was given.
 */
internal fun readMlcPlace(folder: SaveFolderAccess): MlcPlace {
    val listed = folder.list("") ?: return MlcPlace.Unreadable
    if (listed.none { it.name == FractalPlayer.SETTINGS && !it.isFolder }) return MlcPlace.DataFolder
    val text = folder.read(FractalPlayer.SETTINGS, SETTINGS_LIMIT)?.toString(Charsets.UTF_8) ?: return MlcPlace.Unreadable
    if ('\uFFFD' in text || '\u0000' in text) return MlcPlace.Unreadable
    val paths = MLC_PATH.findAll(text).map { it.groupValues[1].trim() }.toList()
    val empty = EMPTY_MLC_PATH.findAll(text).count()
    if (paths.size + empty > 1) return MlcPlace.Unreadable
    val path = paths.singleOrNull()?.trimEnd('/', '\\') ?: return MlcPlace.DataFolder
    return when {
        path.isEmpty() -> MlcPlace.DataFolder
        DEFAULT_MLC.matches(path) -> MlcPlace.DataFolder
        else -> MlcPlace.Elsewhere
    }
}

/** The default data folder's `mlc01`, by its absolute path for any user. */
private val DEFAULT_MLC = Regex("""/storage/emulated/[0-9]+/Android/data/${Regex.escape(FractalPlayer.PACKAGE)}/files/mlc01""")
