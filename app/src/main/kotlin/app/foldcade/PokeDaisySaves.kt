package app.foldcade

import app.foldcade.plugins.gbads.DsApp
import app.foldcade.plugins.gbads.PokeDaisyPlayer
import app.foldcade.plugins.gbads.PokeDaisyPlayer.Companion.PACKAGE
import app.foldcade.plugins.gbads.PokeDaisyPlayer.Companion.SLOT
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.zip.ZipFile

private const val FIRST = "Open PokeDaisy once and finish setup, then try again."
private const val DEFAULT = "/storage/emulated/0/Android/data/$PACKAGE/files/saves"
internal const val POKE_STILL_OPEN = "PokeDaisy is still open. If you’re playing, save in the game, tap the gear on the bottom screen and choose App › Close game. Otherwise, close PokeDaisy from Recents. Then try again."
internal const val POKE_UNKNOWN = "Foldcade can’t tell where PokeDaisy keeps this game’s save. Check Settings › Library › Folders in PokeDaisy, close PokeDaisy, then try again."

internal fun pokeFolderUnavailable(detail: String = POKE_UNKNOWN): Nothing =
    throw UnresolvedSaveNotPlaced(detail = detail, incompatible = true)

internal fun FoldcadeApp.checkPokeIdle(stopIdle: Boolean = false) = checkDsIdle(DsApp.Poke, stopIdle)

internal fun validPokeBattery(bytes: ByteArray) =
    bytes.isNotEmpty() && !(bytes.size >= 8 && bytes[7] == '#'.code.toByte() && bytes.decodeToString(0, 6) == "#RZIPv")

internal fun checkPokeBattery(bytes: ByteArray) {
    if (bytes.isEmpty()) throw SaveNotPlaced()
    if (!validPokeBattery(bytes))
        pokeFolderUnavailable("This save was compressed by RetroArch, and PokeDaisy needs to unpack it first. Choose Play anyway, save in the game, then tap the gear on the bottom screen and choose App › Close game. Foldcade checks it against RomM next time.")
}

internal data class PokeCart(val stems: List<String>, val ds: Boolean)

// v1.7.1 RomArchive.saveNames and RomIdentityReader.isNds. A renamed cart still uses its header.
internal fun pokeCart(rom: File): PokeCart {
    fun ds(input: InputStream): Boolean {
        val header = input.readNBytes(0x15e)
        if (header.size != 0x15e) pokeFolderUnavailable()
        return header[0x15c] == 0x56.toByte() && header[0x15d] == 0xcf.toByte()
    }
    val own = rom.nameWithoutExtension.takeIf { it.isNotBlank() } ?: pokeFolderUnavailable()
    val types = setOf("gba", "agb", "bin", "gb", "gbc", "nds")
    if (rom.extension.lowercase() !in setOf("zip", "7z")) return PokeCart(listOf(own), rom.inputStream().use(::ds))
    fun unpack(): Nothing = pokeFolderUnavailable("Foldcade can’t tell which save belongs to a game inside this archive. Choose Play anyway to play without syncing.")
    if (!rom.extension.equals("zip", true)) unpack()
    return ZipFile(rom).use { zip ->
        val entry = zip.entries().asSequence().filter {
            !it.isDirectory && !it.name.startsWith("__MACOSX/") && !it.name.substringAfterLast('/').startsWith('.') &&
                it.name.substringAfterLast('.').lowercase() in types && it.size in 512L..(512L shl 20)
        }.singleOrNull() ?: unpack()
        val inner = entry.name.substringAfterLast('/').substringBeforeLast('.')
        val stripped = own.takeIf { it.substringAfterLast('.', "").lowercase() in types }?.substringBeforeLast('.')
        PokeCart(listOfNotNull(inner, stripped, own).distinct(), zip.getInputStream(entry).use(::ds))
    }
}

// SavesLocation.saveIn: search all locations for an existing battery before creating one.
internal fun pokeBattery(rom: File, cart: PokeCart, prefs: Map<String, String>, writableBeside: Boolean,
    list: (File) -> Collection<String>): File {
    val own = prefs["romsavedir_${rom.name}"]
    val beside = rom.parentFile ?: pokeFolderUnavailable()
    val folders = if (own != null) listOf(File(own)) else buildList {
        if (cart.ds) add(beside)
        add(File(prefs["saves_dir_override"]?.takeIf { it.isNotBlank() } ?: DEFAULT))
        prefs["extra_save_dirs"]?.split('\n')?.filter { it.isNotBlank() }?.mapTo(this, ::File)
    }.distinct()
    for (dir in folders) {
        val names = list(dir)
        for (stem in cart.stems) for (ext in listOf("sav", "srm")) {
            val name = "$stem.$ext"
            if (names.any { it.equals(name, true) && it != name }) pokeFolderUnavailable()
            if (name in names) return dir.resolve(name)
        }
    }
    val first = folders.firstOrNull { own != null || !cart.ds || writableBeside || it != beside } ?: pokeFolderUnavailable()
    return first.resolve("${cart.stems.first()}.sav")
}

private fun FoldcadeApp.pokePrefs(): Map<String, String> {
    val tree = linkedAppData() ?: pokeFolderUnavailable()
    val prefsUri = folderDocumentUri(tree, "$APP_DATA_ID$PACKAGE/shared_prefs/pokedaisy.xml")
    if (!holdsSaveBridge(prefsUri)) pokeFolderUnavailable()
    return preferences(playerSaves.docs.readBounded(prefsUri, 1 shl 20) ?: pokeFolderUnavailable(FIRST))
}

// PokeDaisy defaults Sync saves to on. It takes effect only when signed in.
internal fun FoldcadeApp.pokeCloudSync(): Boolean = try {
    checkPokeIdle()
    pokePrefs()["cloud_sync_saves"] != "false"
} catch (cancelled: kotlin.coroutines.cancellation.CancellationException) {
    throw cancelled
} catch (busy: HokkaidoNotPlaced) {
    // A cached process blocks preference reads. Keep the conditional warning without stopping it.
    busy.detail == POKE_STILL_OPEN
} catch (_: Exception) {
    false
}

/**
 * Foldcade Thor already hides and refuses a link in the default folder: it walks with O_NOFOLLOW and
 * serves only single-link regular files. Where this process can also see the file, it must agree.
 * A missing or hidden path passes, since the bridge is what reads and writes it.
 */
internal fun pokeDefaultSaveSafe(save: File): Boolean {
    val path = save.toPath()
    if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return true
    return Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) && save.canonicalFile == save
}

internal fun FoldcadeApp.pokeSpot(player: PokeDaisyPlayer, uri: String, check: DsCheck): SaveSpot {
    checkPokeIdle(stopIdle = check == DsCheck.Launch || check == DsCheck.Sync || check is DsCheck.Return)
    if (check is DsCheck.Return) return playerSaves.heldSessionSave(check.original)
    val docs = playerSaves.docs
    val prefs = pokePrefs()
    val rom = File(sharedPaths.pathFor(uri) ?: pokeFolderUnavailable())
    val cart = pokeCart(rom)
    val finder = AndroidSaveFolderFinder(this)
    val grants = finder.grants(emptyList()).filter { it.allFiles || java.net.URI(it.uri).authority == SharedPaths.EXTERNAL_STORAGE_AUTHORITY }
    val shared = finder.finder(player, grants)
    val folders = mutableMapOf<File, String>()
    val save = pokeBattery(rom, cart, prefs, rom.parentFile?.canWrite() == true) { dir ->
        val folder = if (dir.path == DEFAULT) {
            val data = dataGrant()?.uri ?: pokeFolderUnavailable()
            val base = folderDocumentUri(data, "$DATA_ID/$PACKAGE/files")
            // PokeDaisy may not have opened a cartridge yet. Only launch can create its empty folder.
            if (check == DsCheck.Launch && "saves" !in (docs.childNames(base) ?: pokeFolderUnavailable())) {
                checkPokeIdle()
                if (!docs.createFolder(base, "saves")) pokeFolderUnavailable()
            }
            folderDocumentUri(data, "$DATA_ID/$PACKAGE/files/saves")
        } else {
            if (!dir.isAbsolute || dir.canonicalFile != dir || !dir.isDirectory) pokeFolderUnavailable()
            val id = sharedFolderId(dir) ?: pokeFolderUnavailable()
            shared.reachable(id) ?: pokeFolderUnavailable()
        }
        folders[dir] = folder
        val children = docs.children(folder, "") ?: pokeFolderUnavailable()
        if (children.any { it.isFolder && it.name.substringBeforeLast('.') in cart.stems &&
                it.name.substringAfterLast('.') in setOf("sav", "srm") }) pokeFolderUnavailable()
        children.map { it.name }
    }
    val dir = save.parentFile ?: pokeFolderUnavailable()
    val folder = folders.getValue(dir)
    if (dir.path != DEFAULT && !dir.canWrite()) pokeFolderUnavailable()
    if (dir.path != DEFAULT && (save.exists() && (!save.isFile || !save.canWrite()) ||
            save.canonicalFile != save)) pokeFolderUnavailable()
    if (dir.path == DEFAULT && !pokeDefaultSaveSafe(save)) pokeFolderUnavailable()
    val spot = SaveSpot(SLOT, folder, save.name)
    if (cart.ds && dir == rom.parentFile && java.net.URI(uri).authority == rommFolderAuthority) {
        DsApp.Poke.recoverBattery(rom, save, move = check == DsCheck.Launch) { source, destination ->
            android.system.Os.stat(source.path).st_dev == android.system.Os.stat(destination.path).st_dev
        }
    }
    return spot
}
