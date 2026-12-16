package app.foldcade

import app.foldcade.plugins.gbads.GbaDsPlayer
import java.io.File
import java.nio.file.Files
import kotlin.coroutines.cancellation.CancellationException

private const val DEFAULT_HOME = "/storage/emulated/0/GBA DS"
private const val UNKNOWN = "Foldcade can’t find the save. Check Settings › System › Folders in GBA DS."
private const val LINK = "Open GBA DS once, then link saves in Foldcade Thor so Foldcade can check the save folder."

private fun unavailable(detail: String = UNKNOWN): Nothing =
    throw UnresolvedSaveNotPlaced(detail = detail, incompatible = true)

// v1.9.2 src/config.c load_file and src/paths.c kv_get. Reject truncated paths and ambiguous input.
private fun settings(bytes: ByteArray): Map<String, String> = buildMap {
    bytes.decodeToString(throwOnInvalidSequence = true).split('\n').forEach { line ->
        if ('\u0000' in line || line.toByteArray().size >= 1023) unavailable()
        if ('=' in line) {
            val key = line.substringBefore('=').trim()
            put(if (key == "auto_resume") "auto_load" else key, line.substringAfter('=').trim())
        }
    }
}

internal fun gbaDsHome(record: ByteArray?): String {
    val config = record?.let(::settings).orEmpty()
    fun path(key: String) = config[key]?.trimEnd('/')?.ifEmpty { null } ?: DEFAULT_HOME
    val current = path("data_dir_now")
    // Android moves the tree at startup. Wait until the move has actually completed.
    if (current.toByteArray().size >= 480 || current != path("data_dir")) unavailable()
    return current
}

internal fun gbaDsSaveFile(rom: File, home: File, launching: Boolean, read: (File) -> ByteArray?): File {
    fun config(file: File) = read(file)?.let(::settings).orEmpty()
    val base = rom.nameWithoutExtension
    if (base.isBlank() || rom.name.toByteArray().size >= 256 || rom.path.toByteArray().size >= 1024) unavailable()
    val defaults = config(home.resolve("gba-ds.cfg"))
    var states = home.resolve("states")
    val prefs = defaults.toMutableMap()
    if (prefs["state_dir"] == "") prefs.remove("state_dir")
    // Each file can change the directory used to find the next one.
    for (name in listOf("prefs.cfg", "library.cfg", "hotkeys.cfg", null)) {
        prefs.remove("state_dir")?.let {
            if (!File(it).isAbsolute || it.toByteArray().size >= 512) unavailable()
            states = File(it)
        }
        if (name != null) prefs.putAll(config(states.resolve(name)))
    }
    val folder = prefs["save_dir"].orEmpty()
    val ext = prefs["save_ext"].orEmpty().ifEmpty { "sav" }
    if (folder.toByteArray().size >= 512 || ext !in setOf("sav", "srm") || !prefs["save_from"].isNullOrEmpty()) unavailable()
    val dir = if (folder.isEmpty()) rom.parentFile ?: unavailable() else File(folder)
    if (!dir.isAbsolute || !states.isAbsolute) unavailable()
    if (launching) {
        val auto = config(states.resolve("$base.cfg"))["auto_load"] ?: prefs["auto_load"]
        if (auto == null || auto.lowercase() in setOf("1", "true", "yes", "on")) {
            unavailable("In GBA DS, turn off Settings › Games › Auto-load, then quit. Otherwise a resume point can hide your synced save.")
        }
    }
    return dir.resolve("$base.$ext").also { if (it.path.toByteArray().size >= 1024) unavailable() }
}

// paths.c imports the other extension, then tries both beside the ROM, before opening a new save.
// Placing a server copy first would silently hide that local progress.
internal fun gbaDsImports(rom: File, save: File): Set<File> {
    val alternate = save.nameWithoutExtension + if (save.extension == "sav") ".srm" else ".sav"
    return setOf(save.resolveSibling(alternate), rom.resolveSibling(save.name), rom.resolveSibling(alternate)) - save
}

/** A live game keeps the old image mapped, even if the file underneath it is replaced. */
internal fun FoldcadeApp.checkGbaDsIdle() {
    val pkg = GbaDsPlayer.PACKAGE
    val plugin = authorizedSavePlugin() ?: unavailable(LINK)
    val status = ProviderTransport(this).call("$plugin.device", "app.status", pkg, emptyMap())
    if (status?.get("ok") != true || status["files"] !is Boolean) unavailable(LINK)
    if (status["files"] != true || !AllFilesAccess(this).granted())
        unavailable("Give Foldcade and GBA DS All files access to sync saves.")
    if (status["running"] != false) throw HokkaidoNotPlaced("Quit GBA DS before syncing saves.")
}

internal fun FoldcadeApp.gbaDsSpot(player: GbaDsPlayer, uri: String, launching: Boolean): SaveSpot {
    try {
        checkGbaDsIdle()
        val tree = linkedAppData() ?: unavailable(LINK)
        val files = folderDocumentUri(tree, "$APP_DATA_ID${GbaDsPlayer.PACKAGE}/files")
        if (!holdsSaveBridge(files)) unavailable(LINK)
        val docs = playerSaves.docs
        val names = docs.childNames(files) ?: unavailable(LINK)
        val record = if ("data-folder.cfg" in names)
            docs.readBounded(folderDocumentUri(tree, folderDocumentId(files) + "/data-folder.cfg"), 1 shl 20) ?: unavailable()
        else null
        val home = File(gbaDsHome(record))
        val rom = File(sharedPaths.pathFor(uri) ?: unavailable())
        if (!home.isDirectory || !home.canWrite() || !rom.isFile) unavailable()
        val save = gbaDsSaveFile(rom, home, launching) { file ->
            if (!file.isAbsolute || !file.path.startsWith("/storage/") || file.canonicalFile != file) unavailable()
            when {
                Files.notExists(file.toPath()) -> null
                !file.isFile || file.length() > 1 shl 20 -> unavailable()
                else -> file.inputStream().use { readSaveStream(it, 1 shl 20) ?: unavailable() }
            }
        }
        val dir = save.parentFile ?: unavailable()
        if (!dir.isDirectory || !dir.canWrite() || dir.canonicalFile != dir) unavailable()
        val id = storageIdentity(dir.path).let {
            if (it.startsWith("primary:")) it else {
                val volume = dir.path.removePrefix("/storage/").substringBefore('/')
                if (!dir.path.startsWith("/storage/") || !volume.matches(Regex("[0-9a-fA-F]{4}-[0-9a-fA-F]{4}"))) unavailable()
                "$volume:" + dir.path.removePrefix("/storage/$volume/")
            }
        }
        val finder = AndroidSaveFolderFinder(this)
        val grants = finder.grants(emptyList()).filter { it.allFiles || java.net.URI(it.uri).authority == SharedPaths.EXTERNAL_STORAGE_AUTHORITY }
        val folder = finder.finder(player, grants).reachable(id) ?: unavailable()
        val children = docs.children(folder, "") ?: unavailable()
        if (children.any { it.name.equals(save.name, true) && (it.name != save.name || it.isFolder) }) unavailable()
        if (save.exists() != children.any { it.name == save.name }) unavailable()
        if (!save.exists() && gbaDsImports(rom, save).any { !Files.notExists(it.toPath()) })
            unavailable("Open this game in GBA DS once to import its existing save, then choose Close GBA DS.")
        return SaveSpot(GbaDsPlayer.SLOT, folder, save.name)
    } catch (failure: CancellationException) { throw failure }
      catch (failure: SaveNotPlaced) { throw failure }
      catch (_: Exception) { unavailable() }
}
