package app.foldcade

import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.Player
import app.foldcade.language.SettingFix
import app.foldcade.plugins.armsx2.ArmsX2Player
import app.foldcade.plugins.duckstation.DuckStationPlayer
import app.foldcade.plugins.duckstation.readDuckStationCardSettings
import kotlin.coroutines.cancellation.CancellationException

/** A failed listing, incomplete library or unrecognised path requires a tap too. Never read save bytes. */
internal fun FoldcadeApp.oldSlotClear(fix: SettingFix, player: Player): Boolean {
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
