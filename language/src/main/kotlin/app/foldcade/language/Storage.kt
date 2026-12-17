package app.foldcade.language

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

enum class StorageTab(val label: String) {
    Games("Games"), Saves("Saves"), Apps("Apps"), Foldcade("Foldcade"),
}

enum class StorageKind(val tab: StorageTab, val label: String) {
    RommGame(StorageTab.Games, ""),
    LocalGame(StorageTab.Games, ""),
    Saves(StorageTab.Saves, "Saves"),
    App(StorageTab.Apps, "App"),
    AndroidGame(StorageTab.Games, "Android"),
    Art(StorageTab.Foldcade, "Art cache"),
    Cores(StorageTab.Foldcade, "RetroArch cores"),
    Bios(StorageTab.Foldcade, "BIOS from RomM"),
    Unfinished(StorageTab.Foldcade, "Unfinished downloads"),
    Updates(StorageTab.Foldcade, "Update files"),
    /** Hidden files of local games whose removal went through but couldn't delete everything. */
    Leftovers(StorageTab.Foldcade, "Removal leftovers"),
    /** A local game whose removal hid its files and stopped before deleting any. A puts their names back. */
    HiddenGame(StorageTab.Foldcade, "Hidden files"),
}

enum class StorageStatus(val label: String, val reason: String? = null) {
    OnRomm("On RomM"),
    OnlyCopy("Only copy"),
    NotOnRommYet("Not on RomM yet", StorageCopy.notOnRomm),
    StillSyncing("Still syncing", StorageCopy.stillSyncing),
    // "Check" means ticking a row on this page, so the way to Saves is named for what it does.
    SaveNeedsAttention(StorageCopy.fixInSaves, StorageCopy.openSavesToFix),
    SharedCard("Shared memory card", StorageCopy.sharedCard),
    Playing("Playing", StorageCopy.playing),
    Paused("Paused", StorageCopy.paused),
    Downloading("Downloading", StorageCopy.downloading),
    InUse("In use", StorageCopy.inUse),
    ReadOnly("Read only", StorageCopy.readOnly),
    UnsafeRemoval("Can’t remove", StorageCopy.unsafeRemoval),
    UnknownFiles("Files unavailable", StorageCopy.unknownFiles),
    ServerUnavailable("RomM connection needed", StorageCopy.serverUnavailable),
}

enum class StorageCost(val line: String) {
    RommGame(StorageCopy.rommGame), OwnCopy(StorageCopy.ownCopy), OnlyCopy(StorageCopy.onlyCopy), Saves(StorageCopy.saves),
    Browsing(StorageCopy.browsing), Playing(StorageCopy.playingAgain), Retries(StorageCopy.retries),
    Updates(StorageCopy.updates), Bios(StorageCopy.bios), AppInfo(StorageCopy.androidRemoves),
    Leftovers(StorageCopy.leftovers), Restore(StorageCopy.hiddenGame),
}

sealed interface StorageArt {
    data class Game(val id: String) : StorageArt
    data class App(val packageName: String) : StorageArt
    data class Mark(val kind: StorageKind) : StorageArt
}

enum class StorageVolume(val label: String) { Internal("Internal"), SdCard("SD card") }

data class StorageCapacity(val totalBytes: Long, val freeBytes: Long) {
    val attention: Boolean get() = freeBytes < 10_000_000_000L
}

/**
 * A lock's words: a short [label] for the row, which must fit beside the system's name, and the
 * whole [reason] for the top card and A's message. [opensSaves] says whether Saves is the way on.
 */
data class StorageLockCopy(val label: String, val reason: String, val opensSaves: Boolean = true)

data class StorageItem(
    val id: String,
    val kind: StorageKind,
    val name: String,
    val sizeBytes: Long,
    val volume: StorageVolume,
    val art: StorageArt,
    val system: String? = null,
    val includes: List<String> = emptyList(),
    val folder: String? = null,
    val lastPlayedMillis: Long? = null,
    val status: StorageStatus? = null,
    val measuring: Boolean = false,
    val sizeKnown: Boolean = true,
    val cost: StorageCost? = null,
    /** Counts an item on both volumes when its parts live in different places. */
    val bytesByVolume: Map<StorageVolume, Long> = mapOf(volume to sizeBytes),
    val lockCopy: StorageLockCopy? = null,
    /** A RomM download's folder also holds files other apps made, such as a build. Deleting the download leaves them. */
    val keepsOtherFiles: Boolean = false,
) {
    val statusLabel: String? get() = lockCopy?.label ?: status?.takeUnless { it == StorageStatus.OnRomm }?.label
    val lockedReason: String? get() = lockCopy?.reason ?: status?.reason
    val deletable: Boolean get() = art !is StorageArt.App && kind != StorageKind.HiddenGame && cost != null && !measuring && lockedReason == null
    /** A hidden game is never deleted here: A puts its files' names back. */
    val restorable: Boolean get() = kind == StorageKind.HiddenGame && !measuring && lockedReason == null
    val checkAll: Boolean get() = deletable && when (kind) {
        StorageKind.RommGame, StorageKind.Saves -> status == StorageStatus.OnRomm
        // Removal leftovers don't come back, so they are checked one at a time, as an only copy is.
        StorageKind.Leftovers -> false
        else -> kind.tab == StorageTab.Foldcade
    }
    val sizeLabel: String get() = if (sizeKnown) StorageCopy.size(sizeBytes) else StorageCopy.unknownSize
    val costLine: String? get() = lockedReason ?: cost?.line?.takeUnless { measuring && status == null && art !is StorageArt.App }
        ?.let { if (keepsOtherFiles) "$it ${StorageCopy.otherFilesStay}" else it }
    /** A locked save whose fix is in Saves: A opens Saves for the game. Other locks are fixed elsewhere, so A says why. */
    val opensSaves: Boolean get() = kind == StorageKind.Saves && art is StorageArt.Game && lockedReason != null &&
        (lockCopy?.opensSaves ?: (status == StorageStatus.NotOnRommYet || status == StorageStatus.SaveNeedsAttention))
    /**
     * Whether "Never played" would be true. A download found on disk before the catalog has named it is
     * still measuring with no system, and its play date isn't known yet, so it says nothing rather than "never".
     */
    val playedKnown: Boolean get() = lastPlayedMillis != null || !(kind == StorageKind.RommGame && measuring && system == null)
    fun subline(today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): List<String> = listOfNotNull(
        // Every row of the Apps tab is an app, so "App" would only repeat itself.
        system ?: kind.label.takeIf { it.isNotEmpty() && it != name && kind != StorageKind.App },
        statusLabel
            // A player's own file that RomM also has says so, quietly, where a RomM download says when it was played.
            ?: StorageCopy.ownFile.takeIf { cost == StorageCost.OwnCopy }
            // Foldcade's own files are never played; an app Foldcade never launched has no use to speak of.
            ?: StorageCopy.lastPlayed(lastPlayedMillis, today, zone, verb = if (kind == StorageKind.App) "Used" else "Played")
                .takeUnless { kind.tab == StorageTab.Foldcade || kind == StorageKind.App && lastPlayedMillis == null || !playedKnown },
        volume.label.takeIf { StorageVolume.SdCard in bytesByVolume },
    )
}

data class StoragePage(
    val tab: StorageTab = StorageTab.Games,
    val focus: String? = null,
    val checks: Map<StorageTab, Set<String>> = emptyMap(),
    val measured: Map<StorageTab, List<StorageItem>> = emptyMap(),
    val loading: Set<StorageTab> = StorageTab.entries.toSet(),
    val capacity: Map<StorageVolume, StorageCapacity> = emptyMap(),
    val message: String? = null,
    /** A delete, or a hidden game's restore, is running. The page takes no keys until it ends. */
    val deleting: Boolean = false,
    val usageAccessMissing: Boolean = false,
    val screen: HostScreen = HostScreen.Top,
    val settings: SettingsPage? = null,
    val grid: GridFocus = settings?.grid ?: GridFocus(),
    /**
     * Each tab's last complete measurement. A rescan reports rows as it finds them; totals keep to
     * this until the rescan is done.
     */
    val settled: Map<StorageTab, List<StorageItem>> = emptyMap(),
    /**
     * The row the player had focused when a rescan briefly dropped it, as a save whose emulator just
     * closed. Focus comes back to it when it returns, unless the player has moved on meanwhile.
     */
    val returnTo: String? = null,
    /** Counts A on a locked row, so its lock can shake each time even when the reason it says is the same. */
    val lockNudge: Int = 0,
    /**
     * The player has moved or acted on this tab. Until then focus stays on the first row, the largest, as later
     * sizes sort above the rows first found: a list held on one of those would open scrolled past the biggest games.
     */
    val focusMoved: Boolean = false,
) {
    val rows: List<StorageItem> get() = measured[tab].orEmpty()
    val checked: Set<String> get() = checks[tab].orEmpty()
    val focused: StorageItem? get() = rows.firstOrNull { it.id == focus }
    val measuring: Boolean get() = tab in loading

    fun check(ids: Set<String>): StoragePage = copy(checks = checks + (tab to ids), message = null)

    /** Keep the focused item through re-sorts. If it left, take the next surviving item. */
    fun measure(tab: StorageTab, reported: List<StorageItem>, complete: Boolean = true): StoragePage {
        // The first Saves list appears together, after all rows have their final protection status.
        if (tab == StorageTab.Saves && !complete && tab !in settled) return this
        // An unsized game waiting for its probe could fill a slot that a measured game will need.
        val ready = if (tab == StorageTab.Games && !complete) reported.filterNot { it.measuring && !it.sizeKnown } else reported
        val retainPrevious = !complete && (tab == StorageTab.Games || tab in settled)
        // Keep rows a partial report hasn't reached, including earlier Games estimates, until the complete report.
        val items = if (!retainPrevious) ready else {
            val reportedIds = ready.mapTo(HashSet()) { it.id }
            ready + measured[tab].orEmpty().filter { it.id !in reportedIds }.map { it.copy(measuring = true) }
        }
        // A row whose deletion became removal for good loses its check: Check all never takes an only copy, and
        // neither may a check made when the row still came back from RomM.
        val checked = checks[tab].orEmpty()
        val before = if (checked.isEmpty()) emptyMap() else measured[tab].orEmpty().associateBy { it.id }
        // Retain the last cost for this comparison even while an estimate hides it from the card.
        val rows = if (checked.isEmpty()) items else items.map { item ->
            if (item.id in checked && item.measuring && item.cost == null) item.copy(cost = before[item.id]?.cost) else item
        }
        val kept = if (checked.isEmpty()) checked else checked - rows.mapNotNull { item ->
            item.id.takeIf { it in checked && item.cost == StorageCost.OnlyCopy && before[it]?.cost != StorageCost.OnlyCopy }
        }.toSet()
        val next = copy(
            measured = measured + (tab to storageSort(rows)),
            loading = if (complete) loading - tab else loading,
            checks = checks + (tab to if (complete) kept.intersect(items.map { it.id }.toSet()) else kept),
            settled = if (complete) settled + (tab to items) else settled,
        )
        if (tab != this.tab) return next
        val focusedNow = next.refocus(this, items)
        // A reason shown for the focused row goes once that row's reason changes, or it unlocks, or focus moves on.
        val stale = message != null && message == focused?.lockedReason && focusedNow.focused?.lockedReason != message
        return if (stale) focusedNow.copy(message = null) else focusedNow
    }

    /** Where focus goes after [before] was re-measured into this page with [items]. */
    private fun refocus(before: StoragePage, items: List<StorageItem>): StoragePage {
        if (!focusMoved) return copy(focus = rows.firstOrNull()?.id)
        val remaining = items.mapTo(HashSet()) { it.id }
        // The row focus was taken from has come back: focus returns to it.
        if (returnTo != null && returnTo in remaining) return copy(focus = returnTo, returnTo = null)
        if (focused != null) return this
        val previousIndex = before.rows.indexOfFirst { it.id == before.focus }
        if (previousIndex < 0) return retainFocus(0)
        val successor = before.rows.drop(previousIndex + 1).firstOrNull { it.id in remaining }
        // A delete moves on for good; a rescan that only dropped the row for a moment remembers it.
        val remember = if (before.deleting) null else returnTo ?: before.focus
        return copy(focus = successor?.id ?: rows.lastOrNull()?.id, returnTo = remember)
    }

    fun selectTab(tab: StorageTab): StoragePage =
        if (deleting || this.tab == tab) this else copy(tab = tab, focus = null, message = null, returnTo = null, focusMoved = false).retainFocus(0)

    fun retainFocus(index: Int): StoragePage {
        val rows = rows
        if (rows.any { it.id == focus }) return this
        return copy(focus = rows.getOrNull(index.coerceIn(0, rows.lastIndex.coerceAtLeast(0)))?.id)
    }
}

fun storageSort(items: List<StorageItem>): List<StorageItem> =
    items.sortedWith(compareByDescending<StorageItem> { if (it.sizeKnown) it.sizeBytes else null }.thenBy { it.name.lowercase() })

/**
 * What a hold would delete: the checked rows that can go now, or the focused row with nothing checked.
 * A check that can't go right now, as a row a failed delete left locked, stays visible but isn't held.
 */
fun storageDeleteIds(page: StoragePage): Set<String> = when {
    page.tab == StorageTab.Apps || page.deleting -> emptySet()
    page.checked.isNotEmpty() -> page.rows.filter { it.id in page.checked && it.deletable }.mapTo(LinkedHashSet()) { it.id }
    else -> setOfNotNull(page.focused?.takeIf { it.deletable }?.id)
}

data class StorageBasket(val items: List<StorageItem>) {
    val sizeBytes: Long get() = items.sumOf { it.sizeBytes }
    /** The only copies first, so a name that goes for good is never the one folded into "and N more". */
    val ordered: List<StorageItem> get() = items.sortedBy { it.status != StorageStatus.OnlyCopy }
    val shown: List<StorageItem> get() = ordered.take(5)
    val more: Int get() = (items.size - shown.size)
    val title: String get() = StorageCopy.basket(items.size, sizeBytes)
    val onlyCopies: Int get() = items.count { it.status == StorageStatus.OnlyCopy }
    val onlyCopiesLabel: String? get() = onlyCopies.takeIf { it > 0 }?.let(StorageCopy::basketOnlyCopies)
    val summary: String get() = listOfNotNull(title, onlyCopiesLabel).joinToString(" · ")
    /** What deleting costs, once each. Removal for good always leads, because it is the one that can't be undone. */
    val costs: List<Pair<StorageCost, String>> get() = items.mapNotNull { it.cost }.groupingBy { it }.eachCount()
        .entries.sortedBy { it.key != StorageCost.OnlyCopy }.map { (cost, count) ->
        cost to when (cost) {
            // "RomM keeps it." only reads right alone; beside other items it says which, by count.
            StorageCost.RommGame -> if (items.size > 1) StorageCopy.rommGames(count) else cost.line
            // In a basket "checked one at a time" no longer helps: it says how many are the player's own, as only copies do.
            StorageCost.OwnCopy -> StorageCopy.ownCopies(count)
            StorageCost.OnlyCopy -> StorageCopy.onlyCopies(count)
            StorageCost.Saves -> StorageCopy.basketSaves
            else -> cost.line
        }
    } + listOfNotNull(items.takeIf { list -> list.any { it.keepsOtherFiles } }?.let {
        // Said once, after what the downloads cost: what other apps made in their folders isn't deleted.
        StorageCost.RommGame to if (it.size > 1) StorageCopy.otherFilesStayAll else StorageCopy.otherFilesStay
    })
}

fun storageBasket(page: StoragePage, holding: Boolean = false): StorageBasket =
    StorageBasket(page.rows.filter { (it.id in page.checked || holding && page.checked.isEmpty() && it.id == page.focus) && it.deletable })

enum class StorageSegmentKind(val label: String, val tab: StorageTab? = null) {
    Games("Games", StorageTab.Games), Saves("Saves", StorageTab.Saves), Apps("Apps", StorageTab.Apps),
    Foldcade("Foldcade", StorageTab.Foldcade), Other("Android and other"), Free("Free"),
}

data class StorageSegment(val kind: StorageSegmentKind, val bytes: Long, val checkedBytes: Long = 0, val measuring: Boolean = false)

data class StorageStrip(val volume: StorageVolume, val capacity: StorageCapacity, val segments: List<StorageSegment>) {
    val previewBytes: Long get() = segments.sumOf { it.checkedBytes }
    val freeLabel: String get() = StorageCopy.freePreview(capacity.freeBytes, previewBytes)
    val label: String get() = if (volume == StorageVolume.Internal) freeLabel
        else StorageCopy.sdCard(capacity, freeLabel)
}

/** Category totals arrive independently. Clamp to used space and preserve the preview of checked files. */
fun storageSegments(page: StoragePage, holding: Boolean = false): List<StorageStrip> {
    val preview = storageBasket(page, holding).items.filter { it.deletable }.mapTo(HashSet()) { it.id }
    return StorageVolume.entries.mapNotNull { volume ->
        val capacity = page.capacity[volume] ?: return@mapNotNull null
        var remaining = (capacity.totalBytes - capacity.freeBytes).coerceAtLeast(0)
        val counted = STORAGE_CLAMP_ORDER.associateWith { kind ->
            val tab = checkNotNull(kind.tab)
            val items = page.countedItems(tab)
            val bytes = items.sumOf { it.bytesByVolume[volume] ?: 0 }.coerceIn(0, remaining)
            remaining -= bytes
            val checked = items.filter { it.id in preview }.sumOf { it.bytesByVolume[volume] ?: 0 }.coerceIn(0, bytes)
            StorageSegment(kind, bytes, checked, measuring = tab in page.loading && (tab == StorageTab.Games || tab !in page.settled))
        }
        val segments = StorageSegmentKind.entries.map { kind ->
            when (kind) {
                StorageSegmentKind.Free -> StorageSegment(kind, capacity.freeBytes)
                StorageSegmentKind.Other -> StorageSegment(kind, remaining)
                else -> counted.getValue(kind)
            }
        }
        StorageStrip(volume, capacity, segments)
    }
}

/** Keep the last total during a rescan. With no total yet, count the estimates already on screen. */
internal fun StoragePage.countedItems(tab: StorageTab): List<StorageItem> =
    (settled[tab] ?: measured[tab]).orEmpty().filter {
        it.sizeKnown && (!usageAccessMissing || tab != StorageTab.Apps && it.art !is StorageArt.App)
    }

private val STORAGE_CLAMP_ORDER = listOf(StorageSegmentKind.Games, StorageSegmentKind.Saves, StorageSegmentKind.Foldcade, StorageSegmentKind.Apps)

fun storageHints(page: StoragePage, faces: FaceMap): List<HintKey> = buildList {
    val focused = page.focused
    val keys = actionFaces(faces)
    val confirm = promptKeyOf(keys.confirm) ?: PromptKey.FaceA
    val recoverable = page.rows.filter { it.checkAll }
    if (!page.deleting) {
        when {
            page.tab == StorageTab.Apps && page.usageAccessMissing -> add(HintKey(confirm, StorageCopy.allow))
            focused?.art is StorageArt.App -> add(HintKey(confirm, StorageCopy.appInfo))
            focused?.id in page.checked -> add(HintKey(confirm, StorageCopy.uncheck))
            focused?.deletable == true -> add(HintKey(confirm, StorageCopy.check))
            focused?.restorable == true -> add(HintKey(confirm, StorageCopy.restore))
            focused?.opensSaves == true -> add(HintKey(confirm,
                if (focused.status == StorageStatus.SaveNeedsAttention) StorageCopy.fixInSaves else StorageCopy.openSaves))
        }
        if (storageDeleteIds(page).isNotEmpty()) {
            val basket = storageBasket(page)
            add(HintKey(keys.bottomGlyph, StorageCopy.hold(basket.items.size, basket.sizeBytes)))
        }
        // A tab still measuring with nothing to show yet, as Saves waiting on its check, points to the tabs that are ready.
        if (page.rows.isEmpty() && page.measuring && !(page.tab == StorageTab.Apps && page.usageAccessMissing)) {
            add(HintKey(PromptKey.L2, ""))
            add(HintKey(PromptKey.R2, StorageCopy.otherTabs))
        }
        // Once everything Y would check is checked, B already says Clear checks; Y still clears, quietly.
        if (recoverable.isNotEmpty() && !recoverable.all { it.id in page.checked }) add(HintKey(keys.optionsGlyph, StorageCopy.checkAll))
        add(HintKey(promptKeyOf(keys.back) ?: PromptKey.FaceB,
            if (page.checked.isEmpty()) StorageCopy.back else StorageCopy.clearChecks))
    }
}

object StorageCopy {
    const val title = "Storage"
    const val measuring = "Measuring…"
    const val check = "Check"
    const val uncheck = "Uncheck"
    const val checkAll = "Check all"
    const val otherTabs = "Other tabs"
    const val clearChecks = "Clear checks"
    const val appInfo = "App info"
    const val back = "Back"
    const val allow = "Allow"
    const val openSaves = "Open Saves"
    const val fixInSaves = "Fix in Saves"
    const val usage = "See how much space apps use"
    const val rommGame = "RomM keeps it. Downloads again over Wi-Fi."
    /** What another app made in a download's folder, as a Peanuts build: RomM can't bring it back, so it stays. */
    const val otherFilesStay = "Files other apps made for it stay."
    const val otherFilesStayAll = "Files other apps made for these games stay."
    /** Why Y leaves a player's own file out, with its ending kept whole so "too." never wraps alone. */
    const val ownCopy = "Your own file, so Check all skips it. RomM has this\u00A0game\u00A0too."
    /** The row's quiet status in place of when it was played: what sets it apart from a RomM download. */
    const val ownFile = "Your own file"
    const val onlyCopy = "No other copy. This removes it for good. Its saves stay."
    const val androidRemoves = "Android removes it from App info."
    const val saves = "Saves stay on RomM. Connect to Wi-Fi to bring them back before you play."
    const val basketSaves = "Connect to Wi-Fi to bring saves back before you play."
    const val browsing = "Downloads again over Wi-Fi as you browse."
    const val playingAgain = "Downloads again over Wi-Fi when a game needs one."
    const val retries = "Downloads start over."
    const val bios = "Placed again over Wi-Fi before a game needs it."
    const val unknownSize = "—"
    const val updates = "Downloads again when you update."
    const val notOnRomm = "Not on RomM yet. Play and return Home online to sync, or open Saves."
    const val stillSyncing = "Foldcade is still syncing this save. Try again in a moment."
    /** Its spaces don't break, so the phrase never wraps to leave "it." alone on a line. */
    const val openSavesToFix = "Fix\u00A0it\u00A0in\u00A0Saves."
    const val sharedCard = "On a shared memory card. Remove it in the emulator."
    const val playing = "Playing now."
    const val paused = "Paused. Close it from Home first."
    const val downloading = "Downloading now."
    const val inUse = "In use."
    const val readOnly = "Foldcade can’t write to this folder."
    const val unsafeRemoval = "Foldcade can’t safely remove games with several files from this folder."
    const val unknownFiles = "Foldcade can’t identify every file."
    const val noSpace = "There isn’t enough space on this Thor."
    const val serverUnavailable = "Reconnect this RomM server to remove the download."
    const val gameChanged = "The game files changed."
    const val deleteFailed = "The files could not be removed."
    /** A removal went through but left hidden files: they are listed as Removal leftovers. */
    const val localRemovalLeftovers = "What’s left is in Removal leftovers on the Foldcade\u00A0tab."
    /** A removal stopped and couldn't put every name back: the game is listed on the Foldcade tab to restore. */
    const val localRemovalRollbackFailed = "Nothing was deleted. Restore it from the Foldcade\u00A0tab."
    const val restore = "Restore"
    const val leftovers = "Left from games you removed. No game uses them."
    /** An older removal could delete some of a game's files before it stopped, so this promises only the names. */
    const val hiddenGame = "Removing this game stopped partway. Restore brings back the files still here."
    const val nameTaken = "Another file already has one of its names."
    const val renameFailed = "Not every file could be renamed."

    fun saveProblem(health: SaveStatus): StorageLockCopy? = when (health) {
        is SaveStatus.Protected, is SaveStatus.Waiting -> null
        // The row says only where to go, "Check Saves"; the whole headline is the reason, on the top card.
        else -> SavePickerCopy.header(health).let { StorageLockCopy(StorageStatus.SaveNeedsAttention.label, "${it.trimEnd('.')}. $openSavesToFix") }
    }

    fun emulatorOpen(name: String) = StorageLockCopy("$name open", "$name is still open. Close it, then come back.", opensSaves = false)

    fun empty(tab: StorageTab): String = when (tab) {
        StorageTab.Games -> "No games on this Thor"
        StorageTab.Saves -> "No saves on this Thor"
        StorageTab.Apps -> "No apps"
        StorageTab.Foldcade -> "Nothing to clear"
    }

    fun size(bytes: Long): String {
        val units = listOf("B", "KB", "MB", "GB", "TB")
        val unit = units.indices.last { it == 0 || bytes >= Math.pow(1_000.0, it.toDouble()) }
        val value = bytes / Math.pow(1_000.0, unit.toDouble())
        if (unit < units.lastIndex && value.roundToInt() >= 1_000)
            return String.format(Locale.ROOT, "%.1f %s", value / 1_000, units[unit + 1])
        val number = if (value >= 100 || unit == 0 || (value * 10).roundToInt() % 10 == 0)
            String.format(Locale.ROOT, "%.0f", value) else String.format(Locale.ROOT, "%.1f", value)
        return "$number ${units[unit]}"
    }

    fun free(bytes: Long) = "${size(bytes)} free"
    fun overview(bytes: Long) = "of ${size(bytes)} on this Thor"
    fun freePreview(free: Long, extra: Long) = if (extra == 0L) free(free) else "${free(free)} → ${size(free + extra)}"
    fun sdCard(capacity: StorageCapacity, freeLabel: String = free(capacity.freeBytes)) = "SD card · $freeLabel of ${size(capacity.totalBytes)}"
    fun hold(count: Int, bytes: Long) = if (count == 0) "Hold to delete" else "Hold to delete $count · ${size(bytes)}"
    fun basket(count: Int, bytes: Long) = "$count to delete · ${size(bytes)}"
    fun more(count: Int) = "and $count more"
    fun rommGames(count: Int) = if (count == 1) "RomM keeps 1 game. It downloads again over Wi-Fi."
        else "RomM keeps $count games. They download again over Wi-Fi."
    fun ownCopies(count: Int) = if (count == 1) "1 is your own file. RomM has this\u00A0game\u00A0too."
        else "$count are your own files. RomM has these\u00A0games\u00A0too."
    fun onlyCopies(count: Int) = if (count == 1) "1 has no other copy and is removed for good."
        else "$count have no other copy and are removed for good."
    fun basketOnlyCopies(count: Int) = if (count == 1) "1 is the only copy" else "$count are the only copy"

    /** "Played today", "Played 3 days ago" within this month, then "Played in March"; [verb] is "Used" for an app. */
    fun lastPlayed(millis: Long?, today: LocalDate, zone: ZoneId, verb: String = "Played"): String {
        val date = millis?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() } ?: return "Never ${verb.lowercase(Locale.ROOT)}"
        val days = date.until(today, java.time.temporal.ChronoUnit.DAYS)
        return when {
            days <= 0 -> "$verb today"
            days == 1L -> "$verb yesterday"
            date.year == today.year && date.month == today.month -> "$verb $days days ago"
            else -> "$verb in ${date.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)}" +
                if (date.year == today.year) "" else " ${date.year}"
        }
    }
    fun rommDownload(id: String) = "RomM download $id"
    fun freed(bytes: Long) = "Freed ${size(bytes)}"
    fun itemFailed(name: String, reason: String) = if (reason == playing) "$name is playing" else "$name · $reason"
    fun failed(count: Int, reason: String) = "Couldn’t delete $count: $reason"
    /** A removal that went through but left files behind counts the files, not the games. */
    fun failedFiles(count: Int, reason: String) = "Couldn’t delete ${files(count)}: $reason"
    /** Counts the files that came back, since a hidden game may not be whole. */
    fun restored(name: String, files: Int) = "Restored $name · ${files(files)}"
    /** Some files came back and some kept their hidden names. */
    fun partlyRestored(restored: Int, of: Int) = "$restored of ${files(of)} restored."
    fun files(count: Int) = if (count == 1) "1 file" else "$count files"
    fun restoreFailed(name: String, reason: String) = "Couldn’t restore: $name · $reason"
}

/** Reopening Storage selects a tab on the page that owns the active measurements. */
fun PickerModel.openStorage(tab: StorageTab = StorageTab.Games, settings: SettingsPage? = this.settings): PickerModel =
    copy(settings = null, panel = null, playActivity = null, gameAbout = null, saveSetup = null, savePicker = null, saveFix = null, connectOpen = false,
        storage = storage?.selectTab(tab) ?: StoragePage(tab = tab, screen = settings?.screen ?: layout.pageScreen, settings = settings,
            capacity = storageInternal?.let { mapOf(StorageVolume.Internal to it) }.orEmpty(),
            grid = settings?.grid ?: focus))

fun applyStorage(model: PickerModel, current: StoragePage, meaning: Meaning, repeatCount: Int = 0): Pair<PickerModel, Effect?> {
    if (current.deleting) return model to null
    if (repeatCount > 0 && meaning !in setOf(Meaning.MoveUp, Meaning.MoveDown)) return model to null
    // Acting on a row gives up a pending return to an earlier focus.
    val page = if (meaning == Meaning.Activate || meaning == Meaning.Options) current.copy(returnTo = null, focusMoved = true) else current
    val focused = page.focused
    return when (meaning) {
        Meaning.Back -> if (page.checked.isNotEmpty()) model.copy(storage = page.check(emptySet())) to null
            else model.copy(storage = null, settings = page.settings, focus = page.grid) to null
        Meaning.MoveUp, Meaning.MoveDown -> {
            val index = page.rows.indexOfFirst { it.id == page.focus }
            val step = if (meaning == Meaning.MoveUp) -1 else 1
            val row = page.rows.getOrNull((index + step).coerceIn(0, page.rows.lastIndex.coerceAtLeast(0)))
            // A press that can't move, as Up on the top row, chooses nothing: focus still keeps to the largest row.
            model.copy(storage = page.copy(focus = row?.id, message = null, returnTo = null,
                focusMoved = page.focusMoved || row?.id != page.focus)) to null
        }
        Meaning.MoveLeft, Meaning.LetterBackward, Meaning.MoveRight, Meaning.LetterForward -> {
            val step = if (meaning == Meaning.MoveLeft || meaning == Meaning.LetterBackward) -1 else 1
            val tabs = StorageTab.entries
            model.copy(storage = page.selectTab(tabs[(page.tab.ordinal + step + tabs.size) % tabs.size])) to null
        }
        Meaning.Activate -> when {
            // These leave for Android, but the focus stays with the row the player acted on when sizes come back.
            page.tab == StorageTab.Apps && page.usageAccessMissing -> model.copy(storage = page) to Effect.StorageUsageAccess
            focused?.art is StorageArt.App -> model.copy(storage = page) to Effect.StorageAppInfo(focused.art.packageName)
            focused != null && focused.id in page.checked -> model.copy(storage = page.check(page.checked - focused.id)) to null
            focused?.deletable == true -> model.copy(storage = page.check(page.checked + focused.id)) to null
            // Renaming back loses nothing, so one press does it. The page waits, as it does for a delete, until the folder is read again.
            focused?.restorable == true -> model.copy(storage = page.copy(deleting = true, message = null)) to Effect.RestoreStorage(focused.id)
            focused != null -> {
                val saves = (focused.art as? StorageArt.Game)?.takeIf { focused.opensSaves }
                val reason = focused.lockedReason.takeIf { saves == null }
                model.copy(storage = page.copy(message = reason, lockNudge = page.lockNudge + if (reason != null) 1 else 0)) to
                    saves?.let { Effect.OpenSaves(it.id) }
            }
            else -> model to null
        }
        Meaning.Options -> {
            val allowed = page.rows.filter { it.checkAll }.mapTo(LinkedHashSet()) { it.id }
            // Once everything Y would check is checked, Y does nothing more: its hint has stepped aside, and B clears.
            if (allowed.isEmpty() || page.checked.containsAll(allowed)) model to null
            else model.copy(storage = page.check(page.checked + allowed)) to null
        }
        Meaning.ActivateBottom -> model to storageDeleteIds(page).takeIf { it.isNotEmpty() }?.let(Effect::DeleteStorage)
        else -> model to null
    }
}
