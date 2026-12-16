package app.foldcade

import app.foldcade.api.plugin.PluginException
import app.foldcade.plugins.gbads.DsApp
import app.foldcade.language.DEVICE_THOR
import app.foldcade.language.DeviceCapability
import app.foldcade.language.DeviceRoot
import app.foldcade.language.DeviceState
import app.foldcade.language.HokkaidoCopy
import app.foldcade.plugins.gbads.DualScreenPlayer
import app.foldcade.plugins.gbads.PokeDaisyPlayer
import java.io.File
import java.nio.file.Files
import kotlin.coroutines.cancellation.CancellationException

internal val unsupportedRetroDsDiscs = setOf("chd", "iso", "pbp", "img", "m3u", "bin", "zip", "7z")
private val batteryOwners = unsupportedRetroDsDiscs + setOf("gba", "gb", "gbc", "nds", "sfc", "smc", "swc", "fig", "cue")

private val DsApp.tab get() = if (this == DsApp.Retro) "System" else "fast-forward"
private val DsApp.DEFAULT_HOME get() = "/storage/emulated/0/$title"
private val DsApp.UNKNOWN get() = if (this == DsApp.Poke) POKE_UNKNOWN else "Foldcade can’t tell where $title keeps this game’s save. Check Settings › System › Folders in $title, then try again."
private val DsApp.UPDATE get() = "Update Foldcade Thor to $version or later to sync $title saves."
private val DsApp.ROOT get() = "Give Foldcade Thor root access to sync $title saves."
private val DsApp.LINK get() = "Turn on Control this device in Foldcade Thor to sync $title saves."
private val DsApp.FIRST_RUN get() = "Open $title once, then try again."

// A general Android/data grant alone doesn't cover the private data-folder.cfg rule.
internal fun DsApp.bridgeGuidance(device: DeviceState?, authorized: String?, installed: Boolean, linked: Boolean): String? = when {
    !installed -> local
    authorized == null -> LINK
    device == null || device.device != DEVICE_THOR || device.packageName != authorized -> HokkaidoCopy.unavailable
    device.root != DeviceRoot.Granted -> ROOT
    // PokeDaisy's default save folder is under Android/data, so it needs both roots.
    !device.has(DeviceCapability.Saves) || APP_DATA_ROOT !in device.saveRoots || pkg !in device.savePackages ||
        this == DsApp.Poke && DATA_ROOT !in device.saveRoots -> UPDATE
    !linked -> HokkaidoCopy.unavailable
    else -> null
}

private fun DsApp.unavailable(detail: String = UNKNOWN): Nothing =
    throw UnresolvedSaveNotPlaced(detail = detail, incompatible = true)

// GBA DS 1.9.2 and RetroDS 1.2.0 src/config.c load_file and src/paths.c kv_get. Reject truncated paths and ambiguous input.
private fun DsApp.settings(bytes: ByteArray, perGame: Boolean = false): Map<String, String> = buildMap {
    bytes.decodeToString(throwOnInvalidSequence = true).split('\n').forEach { line ->
        if ('\u0000' in line || line.toByteArray().size >= 1023) unavailable()
        if ('=' in line) {
            val key = line.substringBefore('=').trim()
            put(if (key == "auto_resume" && !(perGame && this@settings == DsApp.Retro)) "auto_load" else key, line.substringAfter('=').trim())
        }
    }
}

internal fun DsApp.dataHome(record: ByteArray?): String {
    val config = record?.let { settings(it) }.orEmpty()
    fun path(key: String) = config[key]?.trimEnd('/')?.ifEmpty { null } ?: DEFAULT_HOME
    val current = path("data_dir_now")
    // Android moves the tree at startup. Wait until the move has actually completed.
    if (current.toByteArray().size >= 480) unavailable()
    if (current != path("data_dir")) unavailable("Open $title once so it can finish moving its folder, then try again.")
    return current
}

internal fun DsApp.batteryFile(rom: File, home: File, launching: Boolean, read: (File) -> ByteArray?): File {
    fun config(file: File) = read(file)?.let { settings(it) }.orEmpty()
    val base = rom.nameWithoutExtension
    if (base.isBlank() || rom.name.toByteArray().size >= 256 || rom.path.toByteArray().size >= 1024) unavailable()
    val defaults = config(home.resolve(this.config))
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
    val ext = prefs["save_ext"]?.ifEmpty { "sav" } ?: extension
    if (folder.toByteArray().size >= 512 || ext !in setOf("sav", "srm") || !prefs["save_from"].isNullOrEmpty()) unavailable()
    val dir = if (folder.isEmpty()) rom.parentFile ?: unavailable() else File(folder)
    if (!dir.isAbsolute || !states.isAbsolute) unavailable()
    // paths.c patch_choice_load and game_paths_patched. Only the emulator knows whether a
    // selected patch applies. Never verify the unpatched file while it could be using another.
    read(states.resolve("$base.patches"))?.let { bytes ->
        val lines = bytes.decodeToString(throwOnInvalidSequence = true).split('\n').map { it.removeSuffix("\r") }
        if (lines.any { it.toByteArray().size >= 510 || '\u0000' in it }) unavailable()
        if (lines.any { it.startsWith("on ") } && lines.lastOrNull { it.startsWith("separate_save ") } != "separate_save 0")
            unavailable(if (this == DsApp.Retro) "This game has a patch turned on in RetroDS, and the patch keeps its own save. Choose Play anyway to play without syncing."
                else "This game’s patch keeps its own save. Choose Play anyway, press $menu, open Patches and turn off Separate battery save, then choose Close $title.")
    }
    if (launching) {
        // RetroDS filters per-game keys before interpreting the legacy auto_resume alias.
        val override = read(states.resolve("$base.cfg"))?.let { settings(it, perGame = true)["auto_load"] }
        val auto = override ?: prefs["auto_load"]
        if (auto == null || auto.lowercase() in setOf("1", "true", "yes", "on")) {
            val scope = if (override != null) "This game" else "All games"
            unavailable("Choose Play anyway, press $menu, open the $tab tab and turn off Auto-load under $scope, then choose Close $title.")
        }
    }
    return dir.resolve("$base.$ext").also { if (it.path.toByteArray().size >= 1024) unavailable() }
}

// paths.c imports the other extension, then tries both beside the ROM, before opening a new save.
// Placing a server copy first would silently hide that local progress.
internal fun dsImports(rom: File, save: File): Set<File> {
    val alternate = save.nameWithoutExtension + if (save.extension == "sav") ".srm" else ".sav"
    return setOf(save.resolveSibling(alternate), rom.resolveSibling(save.name), rom.resolveSibling(alternate)) - save
}

// A rescan can change the ROM's stem or file-id directory. Only the launch may
// adopt a unique orphan. A status check must never move a player's progress.
internal fun DsApp.recoverBattery(rom: File, save: File, move: Boolean, sameVolume: (File, File) -> Boolean) {
    // An old download never supersedes a live battery. Leave it intact for manual recovery.
    if (save.exists()) return
    val parent = rom.parentFile ?: unavailable()
    val root = if (parent.parentFile?.name == "roms") parent else parent.parentFile ?: unavailable()
    if (root.parentFile?.name != "roms" || root.name.toLongOrNull() == null) unavailable()
    val imports = dsImports(rom, save)
    val old = Files.walk(root.toPath(), 2).use { paths ->
        paths.iterator().asSequence().map { it.toFile() }
            .filter { it != save && it !in imports && it.extension.lowercase() in setOf("sav", "srm") }
            .take(2).toList()
    }
    val source = old.firstOrNull() ?: return
    val folder = storageIdentity(save.parentFile?.path ?: unavailable()).removePrefix("primary:").ifEmpty { "/" }
    fun blocked(): Nothing = unavailable(
        "Foldcade found ${source.name} from an earlier download of this game and can’t safely move it. Put the save you want in $folder as ${save.name}, or choose Play anyway to play without syncing.")
    // A patch-specific battery can outlive the patch selection. Never adopt it as the retail save.
    if (old.size != 1 || " + " in source.nameWithoutExtension || !Files.isRegularFile(source.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS) ||
        source.length() == 0L || !Files.notExists(save.toPath()) || imports.any { !Files.notExists(it.toPath()) }) blocked()
    // A second ROM in this game's folder can still use its own battery.
    if (source.parentFile?.listFiles()?.any {
            it != rom && it.nameWithoutExtension.equals(source.nameWithoutExtension, true) &&
                it.extension.lowercase() in batteryOwners
        } != false) blocked()
    try {
        // A move across volumes can fall back to copy-and-delete.
        if (!sameVolume(source, save.parentFile ?: blocked())) blocked()
        if (!move) unavailable("Foldcade found ${source.name} from an earlier download of this game. The next time you start the game with sync on, Foldcade will move the save into place.")
        Files.move(source.toPath(), save.toPath()) // no REPLACE_EXISTING
    } catch (_: java.io.IOException) { blocked() }
}

internal fun DsApp.needsSeparateSaveNotice(slots: Collection<String?>): Boolean =
    // RomM can have only unassigned backups for a disc, with no current card slot.
    slot !in slots && if (this == DsApp.Retro) slots.isNotEmpty()
        else slots.any { it == DsApp.Gba.slot || it == DsApp.Poke.slot || it == "battery" || it == "srm" || it == "sav" }

/** A live game keeps the old image mapped, even if the file underneath it is replaced. */
internal val DsApp.stillOpen get() = if (this == DsApp.Poke) POKE_STILL_OPEN else "$title is still open. Go back to it, press $menu and choose Close $title, then try again."

private fun FoldcadeApp.dsStatus(app: DsApp, plugin: String) =
    ProviderTransport(this).call("$plugin.device", "app.status", app.pkg, emptyMap())

/** Whether [app]'s process is up, as [checkDsIdle] reads it. Null when the bridge can't say. */
internal fun FoldcadeApp.dsRunning(app: DsApp): Boolean? = try {
    authorizedSavePlugin()?.let { dsStatus(app, it) }?.takeIf { it["ok"] == true }?.get("running") as? Boolean
} catch (failure: CancellationException) { throw failure } catch (_: Exception) { null }

/** [stopIdle] lets Foldcade Thor stop a cached process once it confirms no game is open. */
internal fun FoldcadeApp.checkDsIdle(app: DsApp, stopIdle: Boolean = false): Unit = with(app) {
    dsBridgeSetup(this@with)?.let { unavailable(it) }
    val plugin = authorizedSavePlugin() ?: unavailable(LINK)
    val status = dsStatus(this, plugin)
    if (status?.get("root") in setOf("denied", "absent") || status?.get("error") == "no_root") unavailable(ROOT)
    if (status?.get("error") == "unsupported") unavailable(UPDATE)
    if (status?.get("ok") != true || status["running"] !is Boolean) unavailable(HokkaidoCopy.unavailable)
    if (status["files"] !is Boolean) unavailable(UPDATE)
    if (status["files"] != true || !AllFilesAccess(this@checkDsIdle).granted())
        unavailable("Give Foldcade and $title All files access to sync saves.")
    if (status["running"] == false) return@with
    if (stopIdle) {
        val stopped = ProviderTransport(this@checkDsIdle).call("$plugin.device", "app.stopIdle", pkg, emptyMap())
        if (stopped?.get("ok") == true && stopped["running"] == false) return@with
    }
    throw HokkaidoNotPlaced(stillOpen)
}

internal sealed interface DsCheck {
    data object Launch : DsCheck
    data object Inspect : DsCheck
    /** An explicit sync from Y › Saves. Unlike [Inspect], PokeDaisy may stop its cached process. */
    data object Sync : DsCheck
    data object Diagnose : DsCheck
    data class Return(val original: SaveSpot) : DsCheck
}

// A folder change takes effect next time. Read the file the session had open, even if the
// new folder has not been created yet. Only a freshly resolved spot can earn a receipt.
internal fun PlayerSaves.dsSessionSave(original: SaveSpot, folderId: String, name: String): SaveSpot? {
    if (name == original.fileName && folderId == folderDocumentId(original.folderUri)) return null
    return heldSessionSave(original)
}

/** The file [original] names, still readable where the session opened it. */
internal fun PlayerSaves.heldSessionSave(original: SaveSpot): SaveSpot {
    val app = DsApp.entries.single { it.slot == original.slot }
    val folders = if (app == DsApp.Poke) "Settings › Library › Folders" else "Settings › System › Folders"
    fun missing(): Nothing = throw HokkaidoNotPlaced(
        "Foldcade can’t find ${original.fileName} in ${folderPathLabel(original.folderUri)}. Check $folders in ${app.title}, close ${app.title}, then try again.")
    val held = try { readSpot(original, strict = true) }
        catch (busy: HokkaidoNotPlaced) { throw busy }
        catch (_: SaveNotPlaced) { missing() }
    if (held == null && !original.emptyAtLaunch) missing()
    return original
}

internal fun sharedFolderId(dir: File): String? {
    val id = storageIdentity(dir.path)
    if (id.startsWith("primary:")) return id
    val volume = dir.path.removePrefix("/storage/").substringBefore('/')
    if (!dir.path.startsWith("/storage/") || !volume.matches(Regex("[0-9a-fA-F]{4}-[0-9a-fA-F]{4}"))) return null
    return "$volume:" + dir.path.removePrefix("/storage/$volume/")
}

internal fun FoldcadeApp.dsDataFolder(ds: DsApp): File = with(ds) {
    val tree = linkedAppData() ?: unavailable(HokkaidoCopy.unavailable)
    val files = folderDocumentUri(tree, "${APP_DATA_ID}$pkg/files")
    if (!holdsSaveBridge(files)) unavailable(dsBridgeSetup(this@with) ?: HokkaidoCopy.unavailable)
    val docs = playerSaves.docs
    val names = docs.childNames(files) ?: unavailable(FIRST_RUN)
    val record = if ("data-folder.cfg" in names)
        docs.readBounded(folderDocumentUri(tree, folderDocumentId(files) + "/data-folder.cfg"), 1 shl 20) ?: unavailable()
    else null
    val home = File(dataHome(record))
    if (record == null && !home.exists()) unavailable(FIRST_RUN)
    if (!home.path.startsWith("/storage/") || home.canonicalFile != home) unavailable()
    home
}

internal fun FoldcadeApp.dsSpot(player: DualScreenPlayer, uri: String, check: DsCheck): SaveSpot = with(player.app) {
    try {
        if (player is PokeDaisyPlayer) return pokeSpot(player, uri, check)
        checkDsIdle(player.app)
        val home = dsDataFolder(player.app)
        val rom = File(sharedPaths.pathFor(uri) ?: unavailable())
        if (!home.isDirectory || !home.canWrite() || !rom.isFile) unavailable()
        try { player.validatePath(rom.path) }
        catch (failure: PluginException) { unavailable(failure.message ?: UNKNOWN) }
        val save = batteryFile(rom, home, check == DsCheck.Launch || check == DsCheck.Diagnose) { file ->
            if (!file.isAbsolute || !file.path.startsWith("/storage/") || file.canonicalFile != file) unavailable()
            when {
                Files.notExists(file.toPath()) -> null
                !file.isFile || file.length() > 1 shl 20 -> unavailable()
                else -> file.inputStream().use { readSaveStream(it, 1 shl 20) ?: unavailable() }
            }
        }
        val dir = save.parentFile ?: unavailable()
        val id = sharedFolderId(dir) ?: unavailable()
        if (check is DsCheck.Return) playerSaves.dsSessionSave(check.original, id, save.name)?.let { return it }
        if (!dir.isDirectory || !dir.canWrite() || dir.canonicalFile != dir) unavailable()
        val finder = AndroidSaveFolderFinder(this@dsSpot)
        val grants = finder.grants(emptyList()).filter { it.allFiles || java.net.URI(it.uri).authority == SharedPaths.EXTERNAL_STORAGE_AUTHORITY }
        val folder = finder.finder(player, grants).reachable(id) ?: unavailable()
        if (check !is DsCheck.Return && java.net.URI(uri).authority == rommFolderAuthority)
            recoverBattery(rom, save, move = check == DsCheck.Launch) { source, destination ->
                try { android.system.Os.stat(source.path).st_dev == android.system.Os.stat(destination.path).st_dev }
                catch (_: android.system.ErrnoException) { false }
            }
        val children = playerSaves.docs.children(folder, "") ?: unavailable()
        if (children.any { it.name.equals(save.name, true) && (it.name != save.name || it.isFolder) }) unavailable()
        if (save.exists() != children.any { it.name == save.name }) unavailable()
        if (check !is DsCheck.Return && !save.exists() && dsImports(rom, save).any { !Files.notExists(it.toPath()) })
            unavailable("$title needs to import this game’s existing save first. Choose Play anyway, then press $menu and choose Close $title. Foldcade checks it against RomM next time.")
        return SaveSpot(slot, folder, save.name)
    } catch (failure: CancellationException) { throw failure }
      catch (failure: SaveNotPlaced) { throw failure }
      catch (_: Exception) { unavailable() }
}
