package app.foldcade.language

/**
 * What a library is doing with one game, as its tile and the top screen show it.
 * None of it asks anything of the player: the game opens when it is ready.
 */
sealed interface TileActivity {
    data object LoadingLibrary : TileActivity
    data object PreparingOnServer : TileActivity
    data object Retrying : TileActivity

    /**
     * The game, or Eden's firmware, is arriving.
     * [fraction] is 0..1, or null while the size is not known.
     * [firmware] uses its own words on the top screen. The pulse and the fraction stay the same.
     */
    data class Downloading(
        val fraction: Float?,
        val firmware: Boolean = false,
        val core: String? = null,
        val copyingRom: Boolean = false,
        /** A large game transfer can show its size alongside the percent on the other display. */
        val totalBytes: Long? = null,
        val timing: DownloadTiming? = null,
    ) : TileActivity

    /** Every byte is here and is being checked. */
    data object Checking : TileActivity

    /** The game's saves are syncing. */
    data object Syncing : TileActivity

    data object RestoringSave : TileActivity

    /** A sync ended. Its mark shows until [untilMillis], then the tile is quiet again. */
    data class Synced(val mark: SyncMark, val untilMillis: Long) : TileActivity

    /** The game is still open in its player, behind Home. A brings it back where it was. */
    data object Paused : TileActivity

    /** The computer [host] is streaming this game now. A streams it again where it is. */
    data class OnHost(val host: String) : TileActivity
}

/** Recent throughput. The first sample after a resume excludes all bytes already on disk. */
data class DownloadTiming(val bytes: Long, val at: Long, val startedAt: Long = at, val rate: Double = 0.0) {
    fun next(received: Long, now: Long): DownloadTiming {
        val gap = now - at
        if (received < bytes || gap < 0 || gap >= STALE_MS) return DownloadTiming(received, now)
        if (received == bytes || gap == 0L) return this
        // Average the first few seconds, then give recent samples more weight as the link changes.
        val weight = gap.toDouble() / (now - startedAt).coerceAtMost(STALE_MS)
        val current = (received - bytes) * 1000.0 / gap
        return DownloadTiming(received, now, startedAt, rate + (current - rate) * weight)
    }

    companion object { const val STALE_MS = 5_000L }
}

/** Transfer time only. Verification and opening the player are separate steps. */
fun TileActivity.Downloading.downloadEstimate(now: Long = timing?.at ?: 0L): String? {
    val total = totalBytes ?: return null
    val sample = timing ?: return null
    val elapsed = sample.at - sample.startedAt
    if (sample.bytes >= total) return null
    if (now - sample.at >= DownloadTiming.STALE_MS) return "Waiting for data"
    if (elapsed < 3_000 || sample.rate <= 0) return null
    val rate = sample.rate
    val seconds = (total - sample.bytes) / rate
    val left = when {
        seconds < 5 -> "A few seconds left"
        seconds <= 55 -> "About ${kotlin.math.ceil(seconds / 5).toLong() * 5} sec left"
        seconds < 3570 -> "About ${kotlin.math.round(seconds / 60).toLong()} min left"
        else -> {
            val tenths = kotlin.math.round(seconds / 360).toLong()
            val hours = if (tenths % 10 == 0L) "${tenths / 10}" else "${tenths / 10}.${tenths % 10}"
            "About $hours hr left"
        }
    }
    return "${StorageCopy.size(rate.toLong().coerceAtLeast(1))}/s · $left"
}

/** How a finished sync reads. Only [Synced] and [KeptBoth] earn the check. */
enum class SyncMark {
    Synced,
    KeptBoth,
    Later,
    NotSynced,
}

/** True when the sync worked, so the tile shows its check. */
val SyncMark.worked: Boolean get() = this == SyncMark.Synced || this == SyncMark.KeptBoth

/** The top screen's words for [activity], first on the line under the game's name. */
fun activityLine(activity: TileActivity): String = when (activity) {
    TileActivity.LoadingLibrary -> Copy.findingGame
    TileActivity.PreparingOnServer -> Copy.preparingOnServer
    TileActivity.Retrying -> Copy.retryingConnection
    is TileActivity.Downloading -> {
        val word = if (activity.copyingRom) "Preparing the ROM"
            else activity.core?.let(Copy::gettingCore) ?: if (activity.firmware) Copy.gettingFirmware else Copy.downloading
        activity.fraction
            ?.let { "$word ${(it.coerceIn(0f, 1f) * 100).toInt()}%" }
            ?: word
    }
    TileActivity.Checking -> Copy.checkingDownload
    TileActivity.Syncing -> Copy.syncingSaves
    TileActivity.RestoringSave -> Copy.restoringSave
    TileActivity.Paused -> Copy.paused
    is TileActivity.OnHost -> "Running on ${activity.host}"
    is TileActivity.Synced -> when (activity.mark) {
        SyncMark.Synced -> Copy.savesSynced
        SyncMark.KeptBoth -> Copy.savesKeptBoth
        SyncMark.Later -> Copy.savesSyncLater
        SyncMark.NotSynced -> Copy.savesNotSynced
    }
}

/** Short words fit the existing tile chip; the full line explains the wait above. */
fun pendingChip(activity: TileActivity?): String? = when (activity) {
    TileActivity.LoadingLibrary -> Copy.findingChip
    TileActivity.PreparingOnServer -> Copy.preparingChip
    TileActivity.Retrying -> Copy.retryingChip
    else -> null
}

val TileActivity.pendingLaunch: Boolean get() = pendingChip(this) != null

val TileActivity.cancellableTransfer: Boolean get() = pendingLaunch || this is TileActivity.Downloading || this == TileActivity.Checking

/** Keep the best known name while a catalog arrives, never an internal library key. */
fun pendingGameTitle(
    title: String,
    id: String,
    activity: TileActivity?,
    remembered: String? = null,
    cached: String? = null,
): String {
    if (activity != TileActivity.LoadingLibrary) return title
    return sequenceOf(title, remembered, cached)
        .mapNotNull { it?.trim()?.takeIf { name -> name.isNotEmpty() && name != id } }
        .firstOrNull() ?: Copy.yourGame
}
