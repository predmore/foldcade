package app.foldcade.language

/**
 * What the Storage page's screens draw beside its words: which statuses ask for attention, the
 * symbol that leads an item's cost line, its facts, and how the capacity strip is coloured and drawn.
 */

/** An exception the player should notice: the only copy, or a save that needs attention. */
val StorageStatus.attention: Boolean get() =
    this == StorageStatus.OnlyCopy || this == StorageStatus.NotOnRommYet || this == StorageStatus.SaveNeedsAttention

/**
 * What leads the cost line: a copy that comes back, one gone for good, a lock, Android's way, or a plain note about
 * files nothing needs, or files that only need their names back.
 */
enum class StorageMark { Returns, Gone, Locked, AppInfo, Info }

val StorageItem.mark: StorageMark? get() = when {
    lockedReason != null -> StorageMark.Locked
    cost == StorageCost.AppInfo || art is StorageArt.App -> StorageMark.AppInfo
    cost == StorageCost.Leftovers || cost == StorageCost.Restore -> StorageMark.Info
    cost == StorageCost.OnlyCopy -> StorageMark.Gone
    cost != null -> StorageMark.Returns
    else -> null
}

/** The row's left mark: its check, its lock, or nothing for an App info or Restore row. */
enum class StorageRowMark { Check, Lock, None }

val StorageItem.rowMark: StorageRowMark get() = when {
    art is StorageArt.App -> StorageRowMark.None
    lockedReason != null -> StorageRowMark.Lock
    kind == StorageKind.HiddenGame -> StorageRowMark.None
    else -> StorageRowMark.Check
}

/** The subline's exception, which the row draws in its own colour, when there is one. */
val StorageItem.exception: StorageStatus? get() = status?.takeUnless { it == StorageStatus.OnRomm }

/** One fact on the top screen, led by its symbol. */
data class StorageFact(val symbol: String, val text: String)

/**
 * The focused item's facts: what it is, where it is, when it was last played, and what it includes. The card drops
 * whole facts from the end when it runs short, so when a game was played, what a delete weighs most, outlasts what it
 * includes. Where it is
 * names the volume only while an SD card is in use ([sdInUse]); with everything internal, "Internal" on every card
 * says nothing, so only a folder of its own shows. An app says nothing of its kind: every row on Apps is one.
 */
fun storageFacts(item: StorageItem, lastPlayed: String?, sdInUse: Boolean = false): List<StorageFact> = listOfNotNull(
    // A hidden game's row already says "Hidden files", and its picture and cost line say it again.
    (item.system ?: item.kind.label.takeIf { it.isNotEmpty() && it != item.name && item.kind != StorageKind.App && item.kind != StorageKind.HiddenGame })
        ?.let { StorageFact(StorageLookCopy.kindSymbol(item), it) },
    (if (sdInUse || StorageVolume.SdCard in item.bytesByVolume) StorageLookCopy.where(item) else item.folder)
        ?.takeIf { item.art !is StorageArt.App || StorageVolume.SdCard in item.bytesByVolume }?.let { StorageFact("folder", it) },
    lastPlayed?.takeIf { item.kind.tab != StorageTab.Foldcade && item.kind != StorageKind.App }?.let { StorageFact("clock", it) },
    item.includes.takeIf { it.isNotEmpty() }?.let { StorageFact("add-to", StorageLookCopy.includes(it)) },
)

/** Whether anything measured lives on the SD card, so where each item is is worth saying. */
val StoragePage.sdInUse: Boolean get() = measured.values.any { rows -> rows.any { StorageVolume.SdCard in it.bytesByVolume } }

/** The strip's colours: one categorical colour per kind of thing, and neutral for the rest. */
fun storageSegmentTint(kind: StorageSegmentKind): CollectionTint? = when (kind) {
    StorageSegmentKind.Games -> CollectionTint.Sky
    StorageSegmentKind.Saves -> CollectionTint.Mint
    StorageSegmentKind.Apps -> CollectionTint.Violet
    StorageSegmentKind.Foldcade -> CollectionTint.Rose
    StorageSegmentKind.Other, StorageSegmentKind.Free -> null
}

/**
 * The legend, in the bar's order. Finished kinds under [minShare] or with no bytes step out. A legend that can wrap
 * ([keepNamed]) keeps saves, what a player looks for however small, and a kind with checked bytes, whose lifted slice
 * on the bar needs its name. One kept to one line can't, or something else would fall off its end unseen.
 * While measuring, keep the entry so its estimate can settle in place.
 */
fun storageLegend(strip: StorageStrip, unknown: Set<StorageSegmentKind> = emptySet(), minShare: Float = 0f, keepNamed: Boolean = true): List<StorageSegment> {
    val used = strip.usedBytes
    return strip.segments.filter { segment ->
        segment.kind != StorageSegmentKind.Free &&
            (segment.kind in unknown || segment.measuring ||
                segment.bytes > 0 && (keepNamed && (segment.kind == StorageSegmentKind.Saves || segment.checkedBytes > 0) || segment.bytes >= used * minShare))
    }
}

/**
 * A kind reads "—" while no sizes have arrived, or when Android won't report app sizes.
 * The rest of the used bytes already belong to "Android and other".
 */
fun storageUnknownKinds(page: StoragePage): Set<StorageSegmentKind> =
    StorageSegmentKind.entries.filterTo(HashSet()) { kind ->
        val tab = kind.tab ?: return@filterTo false
        (tab == StorageTab.Apps && page.usageAccessMissing) ||
            (tab in page.loading && tab !in page.settled && page.countedItems(tab).isEmpty())
    }

/** The filesystem reports used space before any file or app has been counted. */
val StorageStrip.usedBytes: Long get() = (capacity.totalBytes - capacity.freeBytes).coerceAtLeast(0)

/**
 * Something has risen over Storage: a save conflict, Saves, its fix or setup, a dialog, or the connect form.
 * It takes the keys, so a delete hold that was filling must stop rather than finish under it.
 */
fun storageCovered(model: PickerModel): Boolean =
    model.saveConflict != null || model.savePicker != null || model.saveFix != null || model.saveSetup != null ||
        model.dialog != null || model.connectOpen

/** The Apps tab without usage access: its list is hidden behind the ask, so nothing in it is focused. */
val StoragePage.appsHidden: Boolean get() = tab == StorageTab.Apps && usageAccessMissing

/** Under half a percent used: splitting it would fill a bar with a few megabytes. */
val StorageStrip.nearlyEmpty: Boolean get() = usedBytes * 200 < capacity.totalBytes

/** How the head's message reads: freed space or a restored game, a failed delete or restore, or a reason a row is locked. */
enum class StorageMessageKind { Freed, Failed, Reason }

private val FAILED_MARKERS = listOf(StorageCopy.failed(1, "").substringBefore(" 1"), StorageCopy.restoreFailed("", "").substringBefore(':'))
private val DONE_MARKERS = listOf(StorageCopy.freed(0).substringBefore(' '), StorageCopy.restored("", 2).substringBefore(' '))

fun storageMessageKind(message: String): StorageMessageKind = when {
    // "Freed 2.6 MB · Couldn't delete 1: …" is still a failure: what went wrong leads the mark.
    FAILED_MARKERS.any(message::contains) -> StorageMessageKind.Failed
    DONE_MARKERS.any(message::startsWith) -> StorageMessageKind.Freed
    else -> StorageMessageKind.Reason
}

/**
 * A delete that left something behind, split so each part has room: the [summary] the head's toast keeps to one
 * line, "Freed 2.6 MB · Couldn’t delete 1", and the row's [name] and [reason], which say what to look for.
 */
data class StorageFailureNote(val summary: String, val name: String?, val reason: String)

fun storageFailureNote(message: String): StorageFailureNote? {
    val at = FAILED_MARKERS.map(message::indexOf).filter { it >= 0 }.minOrNull() ?: return null
    val colon = message.indexOf(": ", at).takeIf { it >= 0 } ?: return null
    val detail = message.substring(colon + 2)
    val dot = detail.indexOf(" · ")
    return if (dot > 0) StorageFailureNote(message.substring(0, colon), detail.substring(0, dot), detail.substring(dot + 3))
        else StorageFailureNote(message.substring(0, colon), null, detail)
}

object StorageLookCopy {
    const val usageAsk = "Allow usage access to see app sizes."

    fun used(strip: StorageStrip) = "${StorageCopy.size(strip.usedBytes)} used"

    fun segmentSize(segment: StorageSegment, unknown: Boolean): String = when {
        unknown -> StorageCopy.unknownSize
        segment.measuring -> "≈ ${StorageCopy.size(segment.bytes)}"
        else -> StorageCopy.size(segment.bytes)
    }

    /**
     * What free space becomes once [extra] bytes go: "878 GB", or, when that rounds to the same
     * number as now, what is added, "+ 252 MB", so a small delete on a large disk still shows.
     */
    fun freeAfter(free: Long, extra: Long): String {
        val after = StorageCopy.size(free + extra)
        return if (after == StorageCopy.size(free)) "+ ${StorageCopy.size(extra)}" else "→ $after"
    }

    fun where(item: StorageItem): String {
        val place = if (StorageVolume.SdCard in item.bytesByVolume) StorageVolume.SdCard.label else StorageVolume.Internal.label
        return item.folder?.let { "$place · $it" } ?: place
    }

    /**
     * What a tab says while it measures. Saves waits on every save's backup being checked, which can take
     * a while after startup, so it says what it's doing rather than only "Measuring…".
     */
    /**
     * Under a long wait, what to expect and what to do meanwhile, without promising a time the check can't keep.
     * Only Saves waits long enough to need it.
     */
    fun measuringMore(tab: StorageTab): String? =
        if (tab == StorageTab.Saves) "This can take a little while. The other tabs are ready." else null

    fun measuring(tab: StorageTab): String =
        if (tab == StorageTab.Saves) "Checking which saves are backed up…" else StorageCopy.measuring

    /** What TalkBack says of a row's check. */
    fun checkState(checked: Boolean) = if (checked) "Checked" else "Not checked"

    /** The quiet line under a Games list whose first look through the game folders isn't done. */
    const val lookingInFolders = "Looking in your game folders…"

    fun includes(parts: List<String>) = "Includes ${parts.joinToString(", ")}"

    /** The symbol for what an item is: its system's console, an app, saves, or Foldcade's own files. */
    fun kindSymbol(item: StorageItem): String = when (item.kind) {
        StorageKind.RommGame, StorageKind.LocalGame -> "console"
        // A save's card names its game's system, as a game's does, with the same controller; the floppy is for saves.
        StorageKind.Saves -> if (item.system != null) "console" else "saves"
        StorageKind.App -> "android-apps"
        StorageKind.AndroidGame -> "android-games"
        else -> markSymbol(item.kind)
    }

    /** The symbol Foldcade's own rows wear for art, and a game whose art is not known. */
    fun markSymbol(kind: StorageKind): String = when (kind) {
        StorageKind.Art -> "art"
        StorageKind.Cores -> "emulators"
        StorageKind.Bios -> "cartridge"
        // Not the hourglass: that is the busy lock on Saves. These are downloads to clear.
        StorageKind.Unfinished -> "remove-download"
        StorageKind.Updates -> "restart"
        StorageKind.Leftovers -> "remove"
        StorageKind.HiddenGame -> "hidden"
        StorageKind.Saves -> "saves"
        StorageKind.App -> "android-apps"
        StorageKind.AndroidGame -> "android-games"
        StorageKind.RommGame -> "console"
        StorageKind.LocalGame -> "folder"
    }

    /** Each tab's symbol over its empty note. */
    fun tabSymbol(tab: StorageTab): String = when (tab) {
        StorageTab.Games -> "library"
        StorageTab.Saves -> "saves"
        StorageTab.Apps -> "android-apps"
        StorageTab.Foldcade -> "tidy"
    }
}
