package app.foldcade

import app.foldcade.plugins.gbads.DualScreenPlayer
import app.foldcade.plugins.emulators.M64PlusPlayer
import app.foldcade.plugins.emulators.FlycastPlayer
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.api.plugin.LibraryBackend
import app.foldcade.api.plugin.Player
import app.foldcade.language.OffDeviceFact

/** Read local ROMs for held saves and for settings that depend on the disc. */
internal suspend fun resolveReceiptSpots(saves: PlayerSaves, backend: LibraryBackend, game: Game, player: Player,
    cached: List<SaveSpot>? = null,
    local: suspend () -> LaunchTarget?): List<SaveSpot>? {
    // Flycast can override VMU settings per product. Check local games even before their first save.
    if ((player is FlycastPlayer || player is M64PlusPlayer || player is DualScreenPlayer) && player.supportsSaveSync(game)) return local()?.let { saves.spots(player, game, it) }
    if (backend.saves(game).slots.isEmpty()) {
        val known = cached ?: return null
        // A profile, card, content folder or VFS mapping can change while the grant stays the same.
        if (player.usesSwitchAccounts || player.checksProviderSaveRoot || player is app.foldcade.plugins.armsx2.ArmsX2Player)
            return local()?.let { saves.spots(player, game, it) }
        val declarations = player.saveDeclarations(game)
        return known.takeIf { spots -> spots.all { spot -> declarations.any { declaration ->
            declaration.slot == spot.slot && declaration.locationUri?.let { storageIdentity(it) } == storageIdentity(spot.folderUri)
        } } }
    }
    val target = local() ?: return null
    return saves.spots(player, game, target, forLaunch = false)
}

/** Re-read working bytes and compare with the backend's held hashes and receipts. */
internal suspend fun readSaveReceipt(saves: PlayerSaves, backend: LibraryBackend, game: Game, spots: List<SaveSpot>): OffDeviceFact {
    val receipts = backend.saveReceipts(game)
    val held = backend.saves(game).slots.associate { it.slot to it.contentHash }
    val working = spots.mapNotNull { spot -> saves.readSpot(spot, strict = true)?.first?.let { spot.slot to md5Hex(it) } }.toMap()
    return if (spots.isEmpty()) OffDeviceFact.Unknown else readSaveReceipt(receipts, held, working)
}

internal fun readSaveReceipt(
    receipts: Map<String, Long?>, held: Map<String, String>, working: Map<String, String>,
): OffDeviceFact = when {
    working.isEmpty() && held.isEmpty() -> OffDeviceFact.NothingYet
    working.isNotEmpty() && working.all { (slot, hash) -> held[slot] == hash && receipts.containsKey(slot) } -> {
        val times = working.keys.map { receipts[it] }
        OffDeviceFact.OnRomm(if (times.any { it == null }) null else times.filterNotNull().minOrNull())
    }
    else -> OffDeviceFact.Unknown
}
