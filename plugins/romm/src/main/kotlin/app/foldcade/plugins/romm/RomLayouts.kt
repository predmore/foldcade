package app.foldcade.plugins.romm

import app.foldcade.romm.RomSummary
import app.foldcade.romm.RommClient
import app.foldcade.romm.writeDurably
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardOpenOption

// A marker contains only a length and MD5. Never read a ROM-sized file as metadata.
private const val MAX_MARKER_BYTES = 4096L
private val FILE_FOLDER = Regex("f[0-9]+(-[0-9]+)*")
private fun Path.side(suffix: String) = resolveSibling("$fileName$suffix")

/**
 * A rescan can change the file ids used to name the download folder. Only look
 * one level deep, never in disabled DLC, extracted files or another game's tree.
 * Other selectable versions own their folders even when their names match.
 */
internal class RomLayouts(root: Path, id: Long, private val rom: RomSummary?) {
    private val dir = root.resolve("roms").resolve(id.toString())
    private val others by lazy {
        val versions = rom?.selectableGames().orEmpty().map { "f${it.id}" }.toSet()
        if (Files.isSymbolicLink(root) || Files.isSymbolicLink(dir.parent) || !Files.isDirectory(dir, NOFOLLOW_LINKS)) {
            emptyList()
        } else {
            listOf(dir) + dir.toFile().listFiles().orEmpty().map { it.toPath() }.filter {
                it.fileName.toString() !in versions && FILE_FOLDER.matches(it.fileName.toString()) &&
                    Files.isDirectory(it, NOFOLLOW_LINKS)
            }
        }
    }

    /**
     * Listing and background save checks only consult the small markers. They pass no [underLock], so a
     * partial at [target], which a download may still be writing, hides the earlier copy until launch.
     *
     * With no comparable [md5] (RomM often publishes none, and an archive's isn't the file's), a name and a
     * size are all that match, so two candidates are ambiguous and neither is taken: the game downloads
     * instead of maybe opening another version's file. [from] limits the search to one folder.
     */
    fun earlier(target: Path, size: Long?, md5: String?, underLock: Boolean = false, from: Path? = null): Path? {
        if (size == null || size <= 0 || !Files.notExists(target, NOFOLLOW_LINKS) || Files.isSymbolicLink(target.parent) ||
            (!underLock && Files.exists(target.side(".partial"), NOFOLLOW_LINKS))) return null
        val name = target.fileName.toString()
        if (name == "rom.json" || name.endsWith(".partial") || name.endsWith(".partial.validator") ||
            name.endsWith(".verified")) return null
        val matches = others.asSequence().filter { it != target.parent && (from == null || it == from) }
            .map { it.resolve(name) }.filter {
                try {
                    Files.isRegularFile(it, NOFOLLOW_LINKS) && Files.isRegularFile(it.side(".verified"), NOFOLLOW_LINKS) &&
                        Files.size(it.side(".verified")) <= MAX_MARKER_BYTES && RommClient.isVerifiedRom(it, size, md5)
                } catch (_: IOException) {
                    // A launch may have just moved this file while the library was listing it.
                    false
                }
            }.take(2).toList()
        return if (md5 == null && matches.size > 1) null else matches.firstOrNull()
    }

    /**
     * Called under the game's file lock, so no download is writing a partial at the target. Stage the marker
     * first, so an interrupted rename leaves the complete file marked on whichever side it reached.
     */
    fun restore(
        boot: Path, spec: RomBytes,
        moveBattery: (Path, Path) -> Unit = { from, to -> Files.move(from, to) },
        moveRom: (Path, Path) -> Unit = { from, to -> Files.move(from, to, ATOMIC_MOVE) },
    ) {
        var bootFolder: Path? = null
        fun move(target: Path, size: Long?, md5: String?): Path? {
            // An add-on with no hash comes first from the folder the game file came from; elsewhere only when
            // exactly one old folder has a match (see earlier).
            val near = bootFolder?.takeIf { md5 == null && target != boot }?.let { earlier(target, size, md5, underLock = true, from = it) }
            val source = near ?: earlier(target, size, md5, underLock = true) ?: return null
            // A download the old layout made someone start again, then left: the verified bytes replace its
            // resume state, which would otherwise download them a second time.
            Files.deleteIfExists(target.side(".partial"))
            Files.deleteIfExists(target.side(".partial.validator"))
            writeDurably(target.side(".verified"), Files.readAllBytes(source.side(".verified")))
            // Keep both batteries beside the old boot file if the atomic rename fails.
            moveRom(source, target)
            // Never replace either save format at the destination.
            if (target == boot) {
                val stem = source.fileName.toString().substringBeforeLast('.')
                val names = listOf("$stem.sav", "$stem.srm")
                if (names.all { Files.notExists(target.resolveSibling(it), NOFOLLOW_LINKS) }) {
                    var moved: Path? = null
                    try {
                        for (name in names) {
                            val battery = source.resolveSibling(name)
                            if (!Files.isRegularFile(battery, NOFOLLOW_LINKS)) continue
                            moveBattery(battery, target.resolveSibling(name))
                            moved = battery
                        }
                    } catch (failure: Exception) {
                        // Keep the pair together if the second rename fails. Never overwrite a new save.
                        moved?.let { original ->
                            try { Files.move(target.resolveSibling(original.fileName), original) }
                            catch (rollback: Exception) { failure.addSuppressed(rollback) }
                        }
                        throw failure
                    }
                }
            }
            forceDirectory(target.parent)
            forceDirectory(source.parent)
            Files.deleteIfExists(source.side(".verified"))
            return source.parent
        }
        bootFolder = move(boot, spec.expectedSize, comparableMd5(spec))
        for (file in spec.addOns) {
            move(RommClient.besideRom(boot, file.fileName), file.size, comparableFileMd5(file.fileName, file.md5))
        }
    }

    /**
     * Only after a complete launch under the file lock, with a catalog. In layouts other than [boot]'s, delete
     * RomM resume files, and verified copies of this spec's own files ([boot] and its add-ons, by name) that are
     * already verified at their place beside [boot]: true duplicates. Any other verified file stays, since after
     * a rescan renumbers file ids another version's download sits in a folder named after its old id, and
     * nothing here can tell it from an obsolete one. A marker whose file is gone goes when its name is one of
     * this spec's, and an old `f…` folder left empty goes too. Metadata, unmarked files, links and
     * subdirectories stay. A failed cleanup can wait until the next launch.
     */
    fun prune(boot: Path, spec: RomBytes) {
        if (rom == null) return
        // Each placed file's recorded size and hash: an old copy is a duplicate only with the same bytes, since a
        // different file (another version's pack, say) can share the name.
        val placed = (listOf(boot) + spec.addOns.map { RommClient.besideRom(boot, it.fileName) })
            .filter { RommClient.isVerifiedRom(it, null, null) }
            .mapNotNull { file -> markerOf(file)?.let { file.fileName.toString() to it } }
            .toMap()
        for (folder in others) {
            if (folder == boot.parent) continue
            for (entry in folder.toFile().listFiles().orEmpty()) {
                val path = entry.toPath()
                if (!Files.isRegularFile(path, NOFOLLOW_LINKS)) continue
                try {
                    when {
                        entry.name.endsWith(".partial") || entry.name.endsWith(".partial.validator") ->
                            Files.deleteIfExists(path)
                        entry.name.endsWith(".verified") && Files.size(path) <= MAX_MARKER_BYTES -> {
                            val name = entry.name.removeSuffix(".verified")
                            val (size, md5) = placed[name] ?: continue
                            val file = folder.resolve(name)
                            if (Files.notExists(file, NOFOLLOW_LINKS)) {
                                Files.deleteIfExists(path)
                            } else if (Files.isRegularFile(file, NOFOLLOW_LINKS) &&
                                RommClient.isVerifiedRom(file, size, md5, besidePartial = true)) {
                                Files.deleteIfExists(file)
                                Files.deleteIfExists(path)
                            }
                        }
                    }
                } catch (_: IOException) {
                    // A removable drive may have gone away.
                }
            }
            if (folder != dir) {
                try {
                    // Only an empty folder: delete refuses one that still holds anything.
                    Files.deleteIfExists(folder)
                } catch (_: IOException) {
                    Unit
                }
            }
        }
    }
}

private val MARKER_SIZE = Regex(""""size"\s*:\s*([0-9]+)""")
private val MARKER_MD5 = Regex(""""md5"\s*:\s*"([0-9A-Fa-f]{32})"""")

/** The size and MD5 a verified marker records for [file], or null when it records no hash. */
private fun markerOf(file: Path): Pair<Long, String>? = try {
    val marker = file.side(".verified")
    if (Files.size(marker) > MAX_MARKER_BYTES) null else {
        val text = String(Files.readAllBytes(marker), Charsets.UTF_8)
        val size = MARKER_SIZE.find(text)?.groupValues?.get(1)?.toLongOrNull()
        val md5 = MARKER_MD5.find(text)?.groupValues?.get(1)
        if (size != null && md5 != null) size to md5 else null
    }
} catch (_: IOException) {
    null
}

/** Makes a rename in [dir] survive a power cut. Best effort: not every file system lets a directory be opened. */
private fun forceDirectory(dir: Path) {
    try {
        FileChannel.open(dir, StandardOpenOption.READ).use { it.force(true) }
    } catch (_: IOException) {
        Unit
    } catch (_: UnsupportedOperationException) {
        Unit
    }
}
