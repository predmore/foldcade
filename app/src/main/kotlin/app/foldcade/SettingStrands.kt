package app.foldcade

import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.Player
import app.foldcade.language.SettingFix
import app.foldcade.localfolder.FolderScan
import app.foldcade.localfolder.LocalFolderBackend
import app.foldcade.plugins.armsx2.ArmsX2Player
import app.foldcade.plugins.duckstation.DuckStationPlayer
import app.foldcade.plugins.duckstation.readDuckStationCardSettings
import app.foldcade.plugins.retroarch.RetroArchPlayer
import app.foldcade.plugins.retroarch.RetroArchConfigFile
import app.foldcade.plugins.retroarch.retroArchSaveRoot
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import kotlin.coroutines.cancellation.CancellationException

/** A failed listing, incomplete library or unrecognised path requires a tap too. Never read save bytes. */
internal fun FoldcadeApp.oldSlotClear(fix: SettingFix, player: Player, pkg: String): Boolean {
    return try {
        when (fix) {
            SettingFix.Duck -> player is DuckStationPlayer && duckCardsClear(player)
            SettingFix.Arms -> {
                if (player !is ArmsX2Player) return false
                val access = playerSaves.folderAccess(player, playerSaveFolder(player) ?: return false, allowWrite = false)
                val directory = player.cardConfig(access).directory ?: return false
                // Include serial cards for games that aren't currently on Home.
                access.list(directory)?.none { it.name.endsWith(".ps2", true) &&
                    !it.name.equals("mcd001.ps2", true) && !it.name.equals("mcd002.ps2", true) } == true
            }
            SettingFix.Melon -> contentFoldersClear(pkg, ContentSaves.Melon)
            SettingFix.Retro -> {
                if (player !is RetroArchPlayer) return false
                val files = saveProbes.retroArchFiles(pkg)
                val config = files.config(RetroArchPlayer.configPath(pkg)) as? RetroArchConfigFile.Read ?: return false
                val path = retroArchSaveRoot(config.text) ?: return false
                files.noOldSaves(path) && contentFoldersClear(pkg, ContentSaves.Retro)
            }
            else -> false
        }
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (_: Exception) { false }
}

private fun FoldcadeApp.duckCardsClear(player: DuckStationPlayer): Boolean {
    val root = playerSaveFolder(player) ?: return false
    if (storageIdentity(root, packageName) != storageIdentity(player.suggestedSaveFolder, packageName)) return false
    val access = playerSaves.folderAccess(player, root, allowWrite = false)
    val cards = readDuckStationCardSettings(access) ?: return false
    if (cards.any { it.card1Path?.contains('/') == true }) return false
    val names = if (cards.all { it.directory == null || it.directory == "memcards" }) {
        access.list("memcards")
    } else {
        val game = Game("", "", player.platformId, Availability.LocalOnly, "")
        val hosted = player.saveDeclarations(game).singleOrNull()?.locationUri ?: return false
        val folder = DuckStationSaveEvidence(cards, root, packageName).directory() ?: return false
        if (folder.identity != storageIdentity(hosted, packageName)) return false
        playerSaves.folderAccess(player, hosted, allowWrite = false).list("")
    } ?: return false
    return names.none { file -> file.name.endsWith(".mcd", true) || cards.any { it.card1Path.equals(file.name, true) } }
}

internal enum class ContentSaves(val depth: Int, private vararg val extensions: String) {
    Melon(0, "sav"),
    Retro(2, "srm", "sav", "dsv", "bkr", "bcr", "mcr", "brm", "eep", "sra", "fla", "mpk", "rtc");

    fun matches(name: String) = name.substringAfterLast('.', "").lowercase() in extensions
}

private fun FoldcadeApp.contentFoldersClear(pkg: String, saves: ContentSaves): Boolean {
    val scan = (plugins.library(LocalFolderBackend.ID) as? LocalFolderBackend)?.mediaScan()
    val platforms = if (saves == ContentSaves.Melon) setOf("nintendo-ds", "nintendo-dsi") else plugins.playerIds().mapNotNull(plugins::player)
        .filter { pkg in it.packageNames }.mapTo(mutableSetOf()) { it.platformId }
    return playerSaves.docs.localContentClear(scan, platforms, saves) &&
        noDownloadedSaves(rommSharedRoot() ?: return false, saves)
}

internal fun SaveDocuments.localContentClear(scan: FolderScan?, platforms: Set<String>, saves: ContentSaves): Boolean {
    if (scan == null || scan.cancelled) return false
    val parents = scan.games.asSequence().filter { it.platformId in platforms }
        .map { it.systemUri to it.relativePath.substringBeforeLast('/', "") }.distinct()
    var covered = false
    for ((uri, relative) in parents) {
        if (uri.isEmpty() || !noSavesIn(uri, relative, saves)) return false
        covered = true
    }
    // Downloads alone tell us nothing about saves beside other ROMs on the device.
    return covered
}

/** In RetroArch's dedicated save root any file counts, including core-specific formats. */
internal fun SaveDocuments.noSavesIn(uri: String, relative: String, content: ContentSaves? = null): Boolean {
    var remaining = 10000
    fun clear(parent: String, path: String, depth: Int): Boolean {
        val entries = children(parent, path) ?: return false
        remaining -= entries.size
        if (remaining < 0) return false
        return entries.all { child ->
            if (!child.isFolder) content != null && !content.matches(child.name)
            else if (depth == 0) content != null else clear(child.uri, "", depth - 1)
        }
    }
    return clear(uri, relative, content?.depth ?: 2)
}

internal fun noDownloadedSaves(root: Path, saves: ContentSaves): Boolean {
    if (Files.notExists(root, NOFOLLOW_LINKS)) return true
    var remaining = 10000
    return Files.walk(root).use { paths ->
        paths.iterator().asSequence().all { path ->
            --remaining >= 0 && !Files.isSymbolicLink(path) && !saves.matches(path.fileName.toString())
        }
    }
}
