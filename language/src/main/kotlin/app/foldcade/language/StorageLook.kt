package app.foldcade.language

/**
 * What the Storage page's screens draw beside its words: which statuses ask for attention, the
 * symbol that leads an item's cost line, its facts, and how the capacity strip is coloured and drawn.
 */

/** An exception the player should notice: the only copy, or a save RomM does not have yet. */
val StorageStatus.attention: Boolean get() = this == StorageStatus.OnlyCopy || this == StorageStatus.NotOnRommYet

/** What leads the cost line: a copy that comes back, one gone for good, a lock, or Android's way. */
enum class StorageMark { Returns, Gone, Locked, AppInfo }

val StorageItem.mark: StorageMark? get() = when {
    lockedReason != null -> StorageMark.Locked
    cost == StorageCost.AppInfo || art is StorageArt.App -> StorageMark.AppInfo
    cost == StorageCost.OnlyCopy -> StorageMark.Gone
    cost != null -> StorageMark.Returns
    else -> null
}

/** The row's left mark: its check, its lock, or nothing for an App info row. */
enum class StorageRowMark { Check, Lock, None }

val StorageItem.rowMark: StorageRowMark get() = when {
    art is StorageArt.App -> StorageRowMark.None
    lockedReason != null -> StorageRowMark.Lock
    else -> StorageRowMark.Check
}

/** The subline's exception, which the row draws in its own colour, when there is one. */
val StorageItem.exception: StorageStatus? get() = status?.takeUnless { it == StorageStatus.OnRomm }

/** The row's subline. An app Foldcade never launched has no play to speak of, so it says only what it is. */
fun storageSubline(item: StorageItem, today: java.time.LocalDate = java.time.LocalDate.now(), zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): List<String> {
    val parts = item.subline(today, zone)
    if (item.kind != StorageKind.App || item.lastPlayedMillis != null) return parts
    val never = StorageCopy.lastPlayed(null, today, zone)
    return parts.filterNot { it == never }
}

/** One fact on the top screen, led by its symbol. */
data class StorageFact(val symbol: String, val text: String)

/** The focused item's facts: what it is, where it is, what it includes, and when it was last played. */
fun storageFacts(item: StorageItem, lastPlayed: String?): List<StorageFact> = listOfNotNull(
    (item.system ?: item.kind.label.takeIf { it.isNotEmpty() && it != item.name })?.let { StorageFact(StorageLookCopy.kindSymbol(item), it) },
    StorageFact("folder", StorageLookCopy.where(item)).takeIf { item.art !is StorageArt.App || StorageVolume.SdCard in item.bytesByVolume },
    item.includes.takeIf { it.isNotEmpty() }?.let { StorageFact("add-to", StorageLookCopy.includes(it)) },
    lastPlayed?.takeIf { item.kind.tab != StorageTab.Foldcade && item.kind != StorageKind.App }?.let { StorageFact("clock", it) },
)

/** The strip's colours: one categorical colour per kind of thing, and neutral for the rest. */
fun storageSegmentTint(kind: StorageSegmentKind): CollectionTint? = when (kind) {
    StorageSegmentKind.Games -> CollectionTint.Sky
    StorageSegmentKind.Saves -> CollectionTint.Mint
    StorageSegmentKind.Apps -> CollectionTint.Violet
    StorageSegmentKind.Foldcade -> CollectionTint.Rose
    StorageSegmentKind.Other, StorageSegmentKind.Free -> null
}

/** The legend: each counted segment with its size, largest kinds first as the strip draws them. Free is the strip's own label. */
fun storageLegend(strip: StorageStrip): List<StorageSegment> =
    strip.segments.filter { it.kind != StorageSegmentKind.Free && it.bytes > 0 }

object StorageLookCopy {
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

    fun includes(parts: List<String>) = "Includes ${parts.joinToString(", ")}"

    /** The symbol for what an item is: its system's console, an app, saves, or Foldcade's own files. */
    fun kindSymbol(item: StorageItem): String = when (item.kind) {
        StorageKind.RommGame, StorageKind.LocalGame -> "console"
        StorageKind.Saves -> "saves"
        StorageKind.App -> "android-apps"
        StorageKind.AndroidGame -> "android-games"
        else -> markSymbol(item.kind)
    }

    /** The symbol Foldcade's own rows wear for art, and a game whose art is not known. */
    fun markSymbol(kind: StorageKind): String = when (kind) {
        StorageKind.Art -> "art"
        StorageKind.Cores -> "emulators"
        StorageKind.Bios -> "cartridge"
        StorageKind.Unfinished -> "hourglass"
        StorageKind.Updates -> "restart"
        StorageKind.Saves -> "saves"
        StorageKind.App -> "android-apps"
        StorageKind.AndroidGame -> "android-games"
        StorageKind.RommGame -> "cloud"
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
