package app.foldcade

import app.foldcade.language.DEVICE_THOR
import app.foldcade.language.DeviceCapability
import app.foldcade.language.DeviceRoot
import app.foldcade.language.DeviceState
import app.foldcade.language.HokkaidoCopy
import app.foldcade.plugins.gbads.GbaDsPlayer
import java.io.File
import java.nio.file.Files
import kotlin.coroutines.cancellation.CancellationException

private const val DEFAULT_HOME = "/storage/emulated/0/GBA DS"
private const val UNKNOWN = "Foldcade can’t tell where GBA DS keeps this game’s save. Check Settings › System › Folders in GBA DS, then try again."
private const val UPDATE = "Update Foldcade Thor to 0.18.0 or later to sync GBA DS saves."
private const val ROOT = "Give Foldcade Thor root access to sync GBA DS saves."
private const val LINK = "Turn on Control this device in Foldcade Thor to sync GBA DS saves."
private const val FIRST_RUN = "Open GBA DS once, then try again."

// A general Android/data grant alone doesn't cover the private data-folder.cfg rule.
internal fun gbaDsSetup(device: DeviceState?, authorized: String?, installed: Boolean, linked: Boolean): String? = when {
    !installed -> GbaDsPlayer.LOCAL
    authorized == null -> LINK
    device == null || device.device != DEVICE_THOR || device.packageName != authorized -> HokkaidoCopy.unavailable
    device.root != DeviceRoot.Granted -> ROOT
    !device.has(DeviceCapability.Saves) || APP_DATA_ROOT !in device.saveRoots || GbaDsPlayer.PACKAGE !in device.savePackages -> UPDATE
    !linked -> HokkaidoCopy.unavailable
    else -> null
}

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
    if (current.toByteArray().size >= 480) unavailable()
    if (current != path("data_dir")) unavailable("Open GBA DS once so it can finish moving its folder, then try again.")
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
    // paths.c patch_choice_load and game_paths_patched. Only the emulator knows whether a
    // selected patch applies. Never verify the unpatched file while it could be using another.
    read(states.resolve("$base.patches"))?.let { bytes ->
        val lines = bytes.decodeToString(throwOnInvalidSequence = true).split('\n').map { it.removeSuffix("\r") }
        if (lines.any { it.toByteArray().size >= 510 || '\u0000' in it }) unavailable()
        if (lines.any { it.startsWith("on ") } && lines.lastOrNull { it.startsWith("separate_save ") } != "separate_save 0")
            unavailable("This game’s patch keeps its own save. Choose Play anyway, press Select + Start, open Patches and turn off Separate battery save, then choose Close GBA DS.")
    }
    if (launching) {
        val override = config(states.resolve("$base.cfg"))["auto_load"]
        val auto = override ?: prefs["auto_load"]
        if (auto == null || auto.lowercase() in setOf("1", "true", "yes", "on")) {
            val scope = if (override != null) "This game" else "All games"
            unavailable("Choose Play anyway, press Select + Start, open the fast-forward tab and turn off Auto-load under $scope, then choose Close GBA DS.")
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

// A rescan can change the ROM's stem or file-id directory. Only the launch may
// adopt a unique orphan. A status check must never move a player's progress.
internal fun recoverGbaDsBattery(rom: File, save: File, move: Boolean, sameVolume: (File, File) -> Boolean) {
    // An old download never supersedes a live battery. Leave it intact for manual recovery.
    if (save.exists()) return
    val parent = rom.parentFile ?: unavailable()
    val root = if (parent.parentFile?.name == "roms") parent else parent.parentFile ?: unavailable()
    if (root.parentFile?.name != "roms" || root.name.toLongOrNull() == null) unavailable()
    val imports = gbaDsImports(rom, save)
    val old = Files.walk(root.toPath(), 2).use { paths ->
        paths.iterator().asSequence().map { it.toFile() }
            .filter { it != save && it !in imports && it.extension.lowercase() in setOf("sav", "srm") }
            .take(2).toList()
    }
    val source = old.firstOrNull() ?: return
    val folder = storageIdentity(save.parentFile?.path ?: unavailable()).removePrefix("primary:").ifEmpty { "/" }
    fun blocked(): Nothing = unavailable(
        "Foldcade found ${source.name} from an earlier download of this game and can’t safely move it. Put the save you want in $folder as ${save.name}, or choose Play anyway to play without syncing.")
    if (old.size != 1 || !Files.isRegularFile(source.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS) ||
        source.length() == 0L || !Files.notExists(save.toPath()) || imports.any { !Files.notExists(it.toPath()) }) blocked()
    // A second ROM in this game's folder can still use its own battery.
    if (source.parentFile?.listFiles()?.any {
            it != rom && it.nameWithoutExtension.equals(source.nameWithoutExtension, true) &&
                it.extension.lowercase() in setOf("gba", "gb", "gbc", "zip", "7z")
        } != false) blocked()
    try {
        // A move across volumes can fall back to copy-and-delete.
        if (!sameVolume(source, save.parentFile ?: blocked())) blocked()
        if (!move) unavailable("Foldcade found ${source.name} from an earlier download of this game. The next time you start the game with sync on, Foldcade will move the save into place.")
        Files.move(source.toPath(), save.toPath()) // no REPLACE_EXISTING
    } catch (_: java.io.IOException) { blocked() }
}

internal fun gbaDsSeparateSaveNotice(slots: Collection<String?>): Boolean =
    GbaDsPlayer.SLOT !in slots && slots.any { it == "battery" || it == "srm" }

/** A live game keeps the old image mapped, even if the file underneath it is replaced. */
internal const val GBA_DS_STILL_OPEN = "GBA DS is still open. Go back to it, press Select + Start and choose Close GBA DS, then try again."

internal fun FoldcadeApp.checkGbaDsIdle() {
    val pkg = GbaDsPlayer.PACKAGE
    gbaDsBridgeSetup()?.let { unavailable(it) }
    val plugin = authorizedSavePlugin() ?: unavailable(LINK)
    val status = ProviderTransport(this).call("$plugin.device", "app.status", pkg, emptyMap())
    if (status?.get("root") in setOf("denied", "absent") || status?.get("error") == "no_root") unavailable(ROOT)
    if (status?.get("error") == "unsupported") unavailable(UPDATE)
    if (status?.get("ok") != true || status["running"] !is Boolean) unavailable(HokkaidoCopy.unavailable)
    if (status["files"] !is Boolean) unavailable(UPDATE)
    if (status["files"] != true || !AllFilesAccess(this).granted())
        unavailable("Give Foldcade and GBA DS All files access to sync saves.")
    if (status["running"] != false) throw HokkaidoNotPlaced(GBA_DS_STILL_OPEN)
}

internal sealed interface GbaDsCheck {
    data object Launch : GbaDsCheck
    data object Inspect : GbaDsCheck
    data object Diagnose : GbaDsCheck
    data class Return(val original: SaveSpot) : GbaDsCheck
}

// A folder change takes effect next time. Read the file the session had open, even if the
// new folder has not been created yet. Only a freshly resolved spot can earn a receipt.
internal fun PlayerSaves.gbaDsSessionSave(original: SaveSpot, folderId: String, name: String): SaveSpot? {
    if (name == original.fileName && folderId == folderDocumentId(original.folderUri)) return null
    fun missing(): Nothing = throw HokkaidoNotPlaced(
        "Foldcade can’t find ${original.fileName} in ${folderPathLabel(original.folderUri)}. Check Settings › System › Folders in GBA DS, close GBA DS, then try again.")
    val held = try { readSpot(original, strict = true) }
        catch (busy: HokkaidoNotPlaced) { throw busy }
        catch (_: SaveNotPlaced) { missing() }
    if (held == null && !original.emptyAtLaunch) missing()
    return original
}

internal fun FoldcadeApp.gbaDsSpot(player: GbaDsPlayer, uri: String, check: GbaDsCheck): SaveSpot {
    try {
        checkGbaDsIdle()
        val tree = linkedAppData() ?: unavailable(HokkaidoCopy.unavailable)
        val files = folderDocumentUri(tree, "$APP_DATA_ID${GbaDsPlayer.PACKAGE}/files")
        if (!holdsSaveBridge(files)) unavailable(gbaDsBridgeSetup() ?: HokkaidoCopy.unavailable)
        val docs = playerSaves.docs
        val names = docs.childNames(files) ?: unavailable(FIRST_RUN)
        val record = if ("data-folder.cfg" in names)
            docs.readBounded(folderDocumentUri(tree, folderDocumentId(files) + "/data-folder.cfg"), 1 shl 20) ?: unavailable()
        else null
        val home = File(gbaDsHome(record))
        val rom = File(sharedPaths.pathFor(uri) ?: unavailable())
        if (record == null && !home.exists()) unavailable(FIRST_RUN)
        if (!home.isDirectory || !home.canWrite() || !rom.isFile) unavailable()
        val save = gbaDsSaveFile(rom, home, check == GbaDsCheck.Launch || check == GbaDsCheck.Diagnose) { file ->
            if (!file.isAbsolute || !file.path.startsWith("/storage/") || file.canonicalFile != file) unavailable()
            when {
                Files.notExists(file.toPath()) -> null
                !file.isFile || file.length() > 1 shl 20 -> unavailable()
                else -> file.inputStream().use { readSaveStream(it, 1 shl 20) ?: unavailable() }
            }
        }
        val dir = save.parentFile ?: unavailable()
        val id = storageIdentity(dir.path).let {
            if (it.startsWith("primary:")) it else {
                val volume = dir.path.removePrefix("/storage/").substringBefore('/')
                if (!dir.path.startsWith("/storage/") || !volume.matches(Regex("[0-9a-fA-F]{4}-[0-9a-fA-F]{4}"))) unavailable()
                "$volume:" + dir.path.removePrefix("/storage/$volume/")
            }
        }
        if (check is GbaDsCheck.Return) playerSaves.gbaDsSessionSave(check.original, id, save.name)?.let { return it }
        if (!dir.isDirectory || !dir.canWrite() || dir.canonicalFile != dir) unavailable()
        val finder = AndroidSaveFolderFinder(this)
        val grants = finder.grants(emptyList()).filter { it.allFiles || java.net.URI(it.uri).authority == SharedPaths.EXTERNAL_STORAGE_AUTHORITY }
        val folder = finder.finder(player, grants).reachable(id) ?: unavailable()
        if (check !is GbaDsCheck.Return && java.net.URI(uri).authority == rommFolderAuthority)
            recoverGbaDsBattery(rom, save, move = check == GbaDsCheck.Launch) { source, destination ->
                try { android.system.Os.stat(source.path).st_dev == android.system.Os.stat(destination.path).st_dev }
                catch (_: android.system.ErrnoException) { false }
            }
        val children = docs.children(folder, "") ?: unavailable()
        if (children.any { it.name.equals(save.name, true) && (it.name != save.name || it.isFolder) }) unavailable()
        if (save.exists() != children.any { it.name == save.name }) unavailable()
        if (check !is GbaDsCheck.Return && !save.exists() && gbaDsImports(rom, save).any { !Files.notExists(it.toPath()) })
            unavailable("GBA DS needs to import this game’s existing save first. Choose Play anyway, then press Select + Start and choose Close GBA DS. Foldcade checks it against RomM next time.")
        return SaveSpot(GbaDsPlayer.SLOT, folder, save.name)
    } catch (failure: CancellationException) { throw failure }
      catch (failure: SaveNotPlaced) { throw failure }
      catch (_: Exception) { unavailable() }
}
