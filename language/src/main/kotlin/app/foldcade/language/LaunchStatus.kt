package app.foldcade.language

/**
 * What a launch is doing between the press and the player taking over, in the order a launch
 * meets them. Each is said plainly on the hero; none is shown for a start that needs no wait.
 */
enum class LaunchStep {
    /** Downloads, cores, firmware and the player's own checks: anything not about saves. */
    GettingReady,

    /** Getting files for Peanuts’ own import picker. */
    PeanutsSetup,

    /** The last game's save is still being read back; this launch's saves wait for it. */
    FinishingLastSave,

    /** This game's saves are being checked and synced with the library. */
    CheckingSaves,

    /** The player has been asked to start. */
    Opening,
}

/**
 * The launch in progress for [tileId], named [title]. [slowSaves] once the library has kept the
 * launch waiting long enough that starting without it is offered; [skipped] once the player chose to.
 */
data class LaunchStatus(
    val tileId: String,
    val title: String,
    val step: LaunchStep = LaunchStep.GettingReady,
    val playerName: String? = null,
    val slowSaves: Boolean = false,
    val skipped: Boolean = false,
    /**
     * The wait was cut after RomM's save had already replaced the one in the slot. The game starts
     * from RomM's save, and the device's copy is kept (in the slot's trash or beside it), so nothing
     * may say the device's save was used.
     */
    val romSaveApplied: Boolean = false,
    val syncOff: Boolean = false,
) {
    /** A press of A starts the game now. Only while a slow save check is what the launch waits on. */
    val offersPlayNow: Boolean get() = slowSaves && !skipped && !romSaveApplied && step == LaunchStep.CheckingSaves

    /**
     * True once the player has been asked to open: the start is handed over, so no key cancels it or
     * starts another game on top of it while its card is up. The picker names no keys then either.
     */
    val handedOver: Boolean get() = step == LaunchStep.Opening
}

object LaunchCopy {
    const val starting = "Starting"
    const val finishingLastSave = "Saving your last game"
    const val checkingSaves = "Checking saves"
    const val gettingReady = "Getting game ready"
    const val slowSaves = "RomM is slow to answer"
    const val playNow = "Play now"
    /** Under the line while Play now is offered: what it does, plainly. */
    const val playNowNote = "Plays with this device’s saves. They sync later."
    /** A cut wait came after RomM's save was already in place: said plainly, never "this device's saves". */
    const val romSaveApplied = "RomM’s save was already in place"
    const val deviceCopyKept = "Your copy from this device is kept."
    /** The pill's words while Play now is offered, when the card names another game. */
    const val slowPlayNow = "RomM is slow · Play now uses this device’s saves"
    fun opening(player: String?) = player?.trim()?.takeIf { it.isNotEmpty() }?.let { "Opening $it" } ?: "Opening"
}

/**
 * The hero's line for [status]: what the launch waits on, led by Starting until the player is
 * asked to open. A download or another transfer on the tile says its own words instead, with its
 * percent. A skipped save check says, once, that the saves sync later.
 */
fun launchLine(status: LaunchStatus, transfer: TileActivity? = null, led: Boolean = true): String {
    if (status.step == LaunchStep.PeanutsSetup) {
        if (transfer == TileActivity.Checking) return "Checking files for Peanuts"
        val fraction = (transfer as? TileActivity.Downloading)?.fraction
        return "Getting keys and firmware from RomM" + (fraction?.let { " · ${(it.coerceIn(0f, 1f) * 100).toInt()}%" } ?: "")
    }
    val doing = when {
        status.step == LaunchStep.Opening -> return listOfNotNull(
            LaunchCopy.opening(status.playerName),
            when {
                status.syncOff -> "Save sync is off"
                status.romSaveApplied -> LaunchCopy.romSaveApplied
                else -> Copy.savesSyncLater.takeIf { status.skipped }
            },
        ).joinToString(" · ")
        led && transfer is TileActivity.Downloading && transfer.totalBytes != null && transfer.fraction != null -> {
            val bytes = (transfer.fraction.coerceIn(0f, 1f).toDouble() * transfer.totalBytes).toLong()
            return "${activityLine(transfer)} · ${GameFileCopy.size(bytes)} of ${GameFileCopy.size(transfer.totalBytes)}"
        }
        transfer == TileActivity.Checking -> return "Checking download"
        transfer != null && transfer.isTransfer -> activityLine(transfer)
        status.romSaveApplied -> LaunchCopy.romSaveApplied
        status.skipped -> Copy.savesSyncLater
        status.step == LaunchStep.FinishingLastSave -> LaunchCopy.finishingLastSave
        status.step == LaunchStep.CheckingSaves -> if (status.slowSaves) LaunchCopy.slowSaves else LaunchCopy.checkingSaves
        else -> LaunchCopy.gettingReady
    }
    return if (led) "${LaunchCopy.starting} · $doing" else doing
}

/** A download, check or server wait the tile is showing, whose own words beat the launch's general ones. */
private val TileActivity.isTransfer: Boolean get() = when (this) {
    is TileActivity.Downloading, TileActivity.Checking, TileActivity.PreparingOnServer, TileActivity.Retrying -> true
    else -> false
}

/**
 * The picker's keys while a launch waits: A starts now when a slow save check offers it, and
 * B returns to a download being browsed away from, or cancels on the download itself.
 */
fun launchHints(status: LaunchStatus, faceMap: FaceMap, browse: Boolean = false, returnToDownload: Boolean = false): List<HintKey> {
    val confirm = promptKeyOf(faceMap.confirmKey) ?: PromptKey.FaceA
    val back = promptKeyOf(faceMap.backKey) ?: PromptKey.FaceB
    if (status.handedOver) return emptyList()
    return listOfNotNull(
        HintKey(PromptKey.DpadUpDown, "Browse").takeIf { browse && !status.offersPlayNow },
        HintKey(confirm, LaunchCopy.playNow).takeIf { status.offersPlayNow },
        HintKey(back, if (returnToDownload) "Back to download" else Copy.cancelLaunch),
    )
}
