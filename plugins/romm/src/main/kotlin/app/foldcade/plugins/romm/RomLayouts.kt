package app.foldcade.plugins.romm

import app.foldcade.romm.RomSummary
import app.foldcade.romm.RommClient
import app.foldcade.romm.writeDurably
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE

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

    /** Listing and background save checks only consult the small markers. */
    fun earlier(target: Path, size: Long?, md5: String?): Path? {
        if (size == null || size <= 0 || !Files.notExists(target, NOFOLLOW_LINKS) ||
            Files.isSymbolicLink(target.parent) || Files.exists(target.side(".partial"), NOFOLLOW_LINKS)) return null
        val name = target.fileName.toString()
        if (name == "rom.json" || name.endsWith(".partial") || name.endsWith(".partial.validator") ||
            name.endsWith(".verified")) return null
        return others.asSequence().filter { it != target.parent }.map { it.resolve(name) }.firstOrNull {
            try {
                Files.isRegularFile(it, NOFOLLOW_LINKS) && Files.isRegularFile(it.side(".verified"), NOFOLLOW_LINKS) &&
                    Files.size(it.side(".verified")) <= MAX_MARKER_BYTES && RommClient.isVerifiedRom(it, size, md5)
            } catch (_: IOException) {
                // A launch may have just moved this file while the library was listing it.
                false
            }
        }
    }

    /** Called under the game's file lock. Stage the marker first, so an interrupted
     * rename leaves the complete file marked on whichever side it reached. */
    fun restore(boot: Path, spec: RomBytes) {
        fun move(target: Path, size: Long?, md5: String?) {
            val source = earlier(target, size, md5) ?: return
            writeDurably(target.side(".verified"), Files.readAllBytes(source.side(".verified")))
            Files.move(source, target, ATOMIC_MOVE)
            Files.deleteIfExists(source.side(".verified"))
        }
        move(boot, spec.expectedSize, comparableMd5(spec))
        for (file in spec.addOns) {
            move(RommClient.besideRom(boot, file.fileName), file.size, comparableFileMd5(file.fileName, file.md5))
        }
    }

    /**
     * Only after a complete launch under the file lock, with a catalog to identify
     * other versions. Delete only RomM resume files and verified pairs (including
     * generated playlists) in obsolete layouts. Leave metadata, unmarked files,
     * links and subdirectories alone. A failed cleanup can wait until next launch.
     */
    fun prune(boot: Path) {
        if (rom == null) return
        // An opted-out pack can still belong to the game, including a name
        // prefixed by its id to avoid a collision with the old boot file.
        val packs = rom.files.filter { it.category == "dlc" }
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
                            if (name == "rom.json" || packs.any { name == it.fileName || name == "${it.id}-${it.fileName}" }) continue
                            val file = folder.resolve(name)
                            if (Files.isRegularFile(file, NOFOLLOW_LINKS) &&
                                RommClient.isVerifiedRom(file, null, null, besidePartial = true)) {
                                Files.deleteIfExists(file)
                                Files.deleteIfExists(path)
                            }
                        }
                    }
                } catch (_: IOException) {
                    // A removable drive may have gone away.
                }
            }
        }
    }
}
