package app.foldcade.language

/**
 * One complete file of a library game: a version to play, or a DLC that rides along with it.
 * [selected] is the version played next, or a DLC that is on. [downloaded] is on this device.
 * The library's order is kept as it is: Foldcade never guesses which version is newer.
 */
data class GameVersion(
    val id: Long,
    val fileName: String,
    val sizeBytes: Long,
    val selected: Boolean,
    val downloaded: Boolean = false,
    val extraDownloadBytes: Long? = 0L,
    val updateCount: Int = 0,
    val lastOpened: Boolean = false,
    val downloadFailed: Boolean = false,
    val skipped: Boolean = false,
    val partialBytes: Long = 0L,
)

object GameFileCopy {
    const val version = "Version"
    const val dlc = "DLC"
    const val chooseVersion = "Choose a version"
    const val notChosen = "Not chosen"
    const val allOn = "All on"
    const val allOff = "All off"
    const val on = "On"
    const val off = "Off"
    fun someOn(on: Int, of: Int) = "$on of $of on"
    const val downloaded = "Downloaded"
    const val notDownloaded = "Not downloaded"
    const val downloadsWhenPlayed = "Downloads on play"
    const val lastOpened = "Last opened"
    const val playsNext = "Plays next"
    const val older = "Older"
    const val newest = "Newest"
    fun olderThan(version: String) = "Older than $version"
    const val saveNote = "Older versions may not open newer saves."
    /**
     * Two versions numbered in different ways, as "3.0.0" and "Build 655360" are: neither is
     * called newer, and the advice is only what the player can act on.
     */
    fun unknownOrder(last: String?) = last
        ?.let { "Foldcade can’t tell which version is newer, so others may not open saves from $it." }
        ?: "Foldcade can’t tell which version is newer. If you have saves, choose the version they’re from."
    const val playNote = "Change later with"
    /** Two files with one name: each says its library id, the one thing that tells them apart. */
    fun withFileId(label: String, id: Long) = "$label · File $id"

    /** Keep adjacent download sizes at the same precision for gigabyte-sized games. */
    fun size(bytes: Long): String = if (bytes in 1_000_000_000L until 100_000_000_000L)
        String.format(java.util.Locale.ROOT, "%.1f GB", bytes / 1_000_000_000.0)
    else StorageCopy.size(bytes)

    /** What else this version needs from the library before it plays, after copies it can reuse. */
    fun missingExtras(file: GameVersion): String? {
        val bytes = file.extraDownloadBytes ?: return "More to download"
        if (bytes == 0L) return null
        return if (file.updateCount == 0) "${size(bytes)} DLC to download" else "${size(bytes)} more to download"
    }

    /** In the version list every size is a download cost. The other screen gives the file size. */
    fun versionCaption(file: GameVersion): String {
        if (file.downloaded) return missingExtras(file)?.let { "$downloaded · $it" } ?: downloaded
        if (file.partialBytes > 0 && file.partialBytes == file.sizeBytes) {
            val pending = "Not checked yet"
            return missingExtras(file)?.let { "$pending · $it" } ?: pending
        }
        if (file.partialBytes in 1 until file.sizeBytes) {
            val percent = (100.0 * file.partialBytes / file.sizeBytes).toInt()
            val progress = if (percent == 0) "Less than 1% downloaded" else "$percent% downloaded"
            val extras = file.extraDownloadBytes ?: return progress
            return "$progress · About ${size(file.sizeBytes - file.partialBytes + extras)} left"
        }
        val extras = file.extraDownloadBytes ?: return "Download needed"
        if (file.sizeBytes <= 0) return "Download needed"
        return "${size(file.sizeBytes + extras)} to download"
    }

    fun dlcCaption(file: GameVersion): String = listOfNotNull(
        file.sizeBytes.takeIf { it > 0 }?.let(::size),
        when {
            file.downloaded -> downloaded
            file.skipped -> "Skipped after download failed"
            file.downloadFailed -> "Couldn’t download"
            file.selected -> downloadsWhenPlayed
            else -> notDownloaded
        },
    ).joinToString(" · ")
}

/** The row shows the whole download. Explain what the total covers before committing to play. */
fun TileActions.versionIncludes(forPlay: Boolean = false): String? {
    val updates = versions.firstOrNull()?.updateCount ?: 0
    val packs = dlc.filter { it.selected }
    val parts = listOfNotNull(
        when (updates) { 0 -> null; 1 -> "1 update"; else -> "$updates updates" },
        when (dlc.size) {
            0 -> null
            1 -> if (packs.isEmpty()) "DLC off" else "DLC on"
            else -> "DLC · ${GameFileCopy.someOn(packs.size, dlc.size)}"
        },
    )
    if (parts.isEmpty()) return null
    val missing = packs.filterNot { it.downloaded }
    if (forPlay && updates == 0 && missing.isNotEmpty() && missing.all { it.sizeBytes > 0 }) {
        return "Sizes include ${GameFileCopy.size(missing.sumOf { it.sizeBytes })} of DLC"
    }
    return parts.joinToString(" · ")
}

/** Verified packs are shared across versions, even before the player chooses one. */
private fun TileActions.missingDlc() = dlc.filter { it.selected && !it.downloaded }

/** How much of [missing] comes down: its size, or only that some does when a size is unknown. */
private fun missingSize(missing: List<GameVersion>): String? =
    if (missing.any { it.sizeBytes <= 0 }) null else GameFileCopy.size(missing.sumOf { it.sizeBytes })

/** Download cost for the selected version, for the menu's DLC row. */
private fun TileActions.pendingDlc(): String? {
    val missing = missingDlc().takeIf { it.isNotEmpty() } ?: return null
    return missingSize(missing)?.let { "$it to download" } ?: "Download needed"
}

private fun TileActions.dlcStatus(): String {
    val version = versions.singleOrNull { it.selected }?.takeIf { choosesVersion() }?.let { versionLabel(this, it.id) }
    val missing = missingDlc()
    return when {
        missing.isEmpty() -> version?.let { "No DLC to download for $it" } ?: "No DLC to download"
        else -> {
            val what = missingSize(missing) ?: GameFileCopy.dlc
            version?.let { "$what downloads when you play $it" } ?: "$what downloads when you play"
        }
    }
}

/** Keep the switch rows still as the amount left to download changes. */
fun TileActions.dlcNote(): String {
    val scope = if (choosesVersion()) "Applies to all versions. " else ""
    return "${dlcStatus()}\n${scope}Turning off DLC keeps files."
}

data class VersionAdvice(val text: String, val olderThan: String? = null, val warning: Boolean = olderThan != null)

/** Play without is a lasting opt-out. Keep it distinct from a switch the player turned off. */
fun TileActions.dlcAlert(): String? {
    if (dlc.any { it.selected && it.downloadFailed }) return "Couldn’t download DLC"
    return when (val count = dlc.count { it.skipped }) {
        0 -> null
        1 -> "1 DLC pack skipped"
        else -> "$count DLC packs skipped"
    }
}

fun TileActions.selectedDowngrade(): String? = versionAdvice(versions.indexOfFirst { it.selected })?.olderThan

private val DOTTED_VERSION = Regex("""[vV]?(\d+(?:\.\d+){1,3})""")

internal fun versionParts(label: String): List<Int>? {
    val number = DOTTED_VERSION.matchEntire(label)?.groupValues?.get(1) ?: return null
    return number.split('.').map { it.toIntOrNull() ?: return null }
}

private fun compareParts(a: List<Int>, b: List<Int>): Int {
    val delta = a.indices.firstOrNull { a[it] != b[it] } ?: return 0
    return a[delta].compareTo(b[delta])
}

/** Only call a version newest when every label is comparable and there is a real difference. */
internal fun newestParts(numbers: Collection<List<Int>?>): List<Int>? {
    val first = numbers.firstOrNull() ?: return null
    if (numbers.any { it?.size != first.size } || numbers.all { it == first }) return null
    return numbers.filterNotNull().maxWithOrNull(::compareParts)
}

private fun TileActions.olderThanLast(id: Long): GameVersion? {
    val last = versions.singleOrNull { it.lastOpened } ?: return null
    val current = versionNumbers[id] ?: return null
    val prior = versionNumbers[last.id] ?: return null
    return last.takeIf { current.size == prior.size && compareParts(current, prior) < 0 }
}

/** Age stays visible after a launch. The warning, separately, compares with the last handoff. */
fun TileActions.versionAge(id: Long): String? {
    val number = versionNumbers[id] ?: return null
    val newest = newestVersion ?: return GameFileCopy.older.takeIf { olderThanLast(id) != null }
    return if (number == newest) GameFileCopy.newest else GameFileCopy.older
}

fun TileActions.versionAdvice(focus: Int): VersionAdvice? {
    val file = versions.getOrNull(focus) ?: return null
    olderThanLast(file.id)?.let {
        val priorLabel = versionLabel(this, it.id)
        return VersionAdvice("${GameFileCopy.olderThan(priorLabel)}. Newer saves may not open.", olderThan = priorLabel)
    }
    val last = versions.singleOrNull { it.lastOpened }
    if (newestVersion == null && versionNumbers.values.distinct().size > 1) {
        return VersionAdvice(GameFileCopy.unknownOrder(last?.let { versionLabel(this, it.id) }))
    }
    return if (last != null || versions.any { it.selected }) VersionAdvice(GameFileCopy.saveNote) else null
}

/** X changes all packs. While the list is open, Y can restore the original mix from either state. */
internal data class DlcShortcut(
    val label: String, val ids: Set<Long>, val enabled: Boolean, val restore: Map<Long, GameVersion>?,
    val skipped: Set<Long> = emptySet(),
)

internal fun SidePanel.dlcShortcut(packs: List<GameVersion>, undo: Boolean = false): DlcShortcut? {
    if (packs.size < 2) return null
    val selection = packs.associateBy { it.id }
    val mixed = packs.any { it.selected } && packs.any { !it.selected }
    val original = if (mixed) selection else dlcBeforeBulk?.takeIf { before ->
        before.size == packs.size && packs.all { pack ->
            val old = before[pack.id]
            old?.fileName == pack.fileName && old.sizeBytes == pack.sizeBytes
        }
    }
    val enable = packs.none { it.selected }
    if (undo) {
        if (original == null || mixed) return null
        val changes = original.filterValues { it.selected == enable }
        return DlcShortcut("Restore ${original.values.count { it.selected }} of ${original.size}",
            changes.keys, enable, null, changes.filterValues { it.skipped }.keys)
    }
    return DlcShortcut(if (enable) "Turn all on" else "Turn all off", selection.keys, enable, original)
}

/** Y › Version, for a game with [GameVersion]s to choose among. One alone is nothing to choose. */
fun TileActions.choosesVersion(): Boolean = versions.size >= 2

/**
 * What each of [files] is called on screen, by id: the part of its name the others don't share, so
 * "Game (1.0).nsp" and "Game [v2].nsp" read "(1.0)" and "[v2]". [alongside] are names the shared
 * part is also read against, as a game's versions are for its DLC. Names are compared composed
 * (NFC), so an "é" written two ways is one letter. They cut only at a word or a bracket, and only
 * the shared file extension goes from the end. Whenever cutting would leave a name empty, or two
 * different files alike, every name stays whole. Files whose names are the same still read apart:
 * each says its library file id ([GameFileCopy.withFileId]).
 */
fun gameFileLabels(files: List<GameVersion>, alongside: List<GameVersion> = emptyList()): Map<Long, String> {
    val names = files.associate { it.id to it.fileName.composed() }
    val pool = (files + alongside).map { it.fileName.composed() }.distinct()
    val cut = if (pool.size < 2) null else {
        val extension = sharedExtension(pool)
        val stems = pool.map { it.removeSuffix(extension) }
        val start = sharedStart(stems.map { it.prefixKey() })
        val end = sharedEnd(stems)
        names.mapValues { (_, name) ->
            val stem = name.removeSuffix(extension)
            (if (start + end < stem.length) stem.substring(start, stem.length - end) else "").trim().trimStart(*LEAD_SEPARATORS).trim()
        }
    }
    // A cut is kept only while two files that differ still read apart; files named alike get their ids.
    val usable = cut != null && cut.values.none { it.isEmpty() || it.none(Char::isLetterOrDigit) } &&
        files.groupBy { cut.getValue(it.id) }.values.all { same -> same.map { names.getValue(it.id) }.distinct().size == 1 }
    val labels = if (usable) cut else names
    val repeated = labels.values.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
    return labels.mapValues { (id, label) -> if (label in repeated) GameFileCopy.withFileId(label, id) else label }
}

private fun String.composed(): String = java.text.Normalizer.normalize(this, java.text.Normalizer.Form.NFC)

// Preserve character offsets into the original filename, including non-Latin scripts.
private fun String.prefixKey(): String = buildString(length) {
    for (c in this@prefixKey) {
        val base = if (c.code < 128) c else java.text.Normalizer.normalize(c.toString(), java.text.Normalizer.Form.NFD).first()
        append(base.lowercaseChar())
    }
}

private val LEAD_SEPARATORS = charArrayOf('-', '–', '—', '_', '·', ':', ',')

/** ".nsp" when every name ends with that one short extension, else nothing. */
private fun sharedExtension(names: List<String>): String {
    val dot = names.first().lastIndexOf('.')
    if (dot <= 0) return ""
    val extension = names.first().substring(dot)
    val plain = extension.length in 2..6 && extension.drop(1).all(Char::isLetterOrDigit) && extension.any(Char::isLetter)
    return if (plain && names.all { it.endsWith(extension) && it.length > extension.length }) extension else ""
}

/** How much of every name's start they share, cut back to just after a space or just before a bracket. */
private fun sharedStart(names: List<String>): Int {
    var shared = names.minOf { it.length }
    for (name in names) shared = minOf(shared, names.first().commonPrefixWith(name).length)
    var at = shared
    while (at > 0) {
        val afterSpace = names.first()[at - 1].isWhitespace()
        val beforeBracket = names.all { it.length > at && it[at] in OPENING }
        if (afterSpace || beforeBracket) return at
        at--
    }
    return 0
}

/** How much of every name's end they share, cut back to where a space begins it. */
private fun sharedEnd(names: List<String>): Int {
    var shared = names.minOf { it.length }
    for (name in names) shared = minOf(shared, names.first().commonSuffixWith(name).length)
    var length = shared
    while (length > 0) {
        if (names.first()[names.first().length - length].isWhitespace()) return length
        length--
    }
    return 0
}

private const val OPENING = "([{"

/** The Y-menu row's value: the version to be played, by its short name, or that none is chosen. */
fun versionValue(tile: TileActions): String {
    val chosen = tile.versions.firstOrNull { it.selected } ?: return GameFileCopy.notChosen
    val label = versionLabel(tile, chosen.id)
    return tile.selectedDowngrade()?.let { "$label · ${GameFileCopy.olderThan(it)}" } ?: label
}

/** On the grid, keep the next version visible alongside the game's regular save and player facts. */
fun TileActions.gridVersion(): VersionAdvice? {
    val alert = dlcAlert()
    val chosen = versions.singleOrNull { it.selected && choosesVersion() }
        ?: return alert?.let { VersionAdvice(it, warning = true) }
            ?: VersionAdvice("Choose a version when you play").takeIf { choosesVersion() }
    val prior = selectedDowngrade()
    val label = versionLabel(this, chosen.id)
    val extra = when {
        prior != null -> GameFileCopy.olderThan(prior)
        alert != null -> alert
        !chosen.downloaded -> GameFileCopy.versionCaption(chosen)
        else -> GameFileCopy.missingExtras(chosen)
    }
    val title = if (versionNumbers[chosen.id] != null) "Version $label" else label
    return VersionAdvice(listOfNotNull(title, extra).joinToString(" · "), olderThan = prior,
        warning = prior != null || alert != null)
}

/** The DLC row's value: how many are on. */
fun dlcValue(tile: TileActions): String {
    val on = tile.dlc.count { it.selected }
    val selection = when {
        tile.dlc.size == 1 -> if (on == 1) GameFileCopy.on else GameFileCopy.off
        on == tile.dlc.size -> GameFileCopy.allOn
        on == 0 -> GameFileCopy.allOff
        else -> GameFileCopy.someOn(on, tile.dlc.size)
    }
    val skipped = tile.dlc.count { it.skipped }
    val status = when {
        tile.dlc.any { it.selected && it.downloadFailed } -> "Couldn’t download"
        skipped > 0 -> "$skipped skipped"
        else -> tile.pendingDlc()
    }
    return status?.let { "$selection · $it" } ?: selection
}

/** A version or DLC by its file id, from the focused game's. */
fun TileActions.versionFile(id: Long): GameVersion? = versions.firstOrNull { it.id == id }
fun TileActions.dlcFile(id: Long): GameVersion? = dlc.firstOrNull { it.id == id }

private val TITLE_TAG = Regex("""\[([a-fA-F0-9]{16})]""")
private val BUILD_TAG = Regex("""\[v(\d+)]""", RegexOption.IGNORE_CASE)
private val VERSION_TAG = Regex("""[\(\[](v?\d+(?:\.\d+)+)[\)\]]""", RegexOption.IGNORE_CASE)
private val PACKAGE_EXTENSION = Regex("""\.(?:nsp|nup|xci|nsz|xcz)$""", RegexOption.IGNORE_CASE)

/** Short labels are only for display. Retain the identifying tags if removing them creates a tie. */
internal fun Map<Long, String>.readable(dlc: Boolean): Map<Long, String> {
    fun short(label: String): String {
        val title = TITLE_TAG.find(label)?.groupValues?.get(1)
        val stem = label.replace(TITLE_TAG, "").trim()
        if (dlc) {
            val name = stem.replace(PACKAGE_EXTENSION, "").replace(BUILD_TAG, "").trim()
            if (title != null && (name.isEmpty() || name.equals("[DLC]", true))) {
                val index = title.takeLast(3).toInt(16)
                return if (index > 0) "Add-on $index" else label
            }
            return name.removeSuffix(" [DLC]").trim().ifEmpty { label }
        }
        BUILD_TAG.matchEntire(stem)?.let { return "Build " + it.groupValues[1] }
        VERSION_TAG.matchEntire(stem)?.let { return it.groupValues[1] }
        return stem.ifBlank { label }
    }
    val labels = mapValues { short(it.value) }
    return if (labels.values.distinct().size == size) labels else this
}

fun versionLabel(tile: TileActions?, id: Long): String =
    tile?.versionLabels?.get(id).orEmpty()

fun dlcLabel(tile: TileActions?, id: Long): String =
    tile?.dlcLabels?.get(id).orEmpty()

/**
 * The opposite display's account of the focused version or DLC. [state] names it and says what it
 * is to this game, lit when it plays or is on and in the attention colour when it is older than
 * the version last opened; [facts] give its size and what is still to come down. A DLC brings its
 * own [dlcTitle]. [fileName] is the exact name, kept only where the name on screen is Foldcade's
 * rather than the file's own ([exactNameShown]); elsewhere it would only repeat the title.
 */
data class GameFileDetail(
    val state: String,
    val facts: String,
    val active: Boolean,
    val dlcTitle: String? = null,
    val warning: Boolean = false,
    val fileName: String? = null,
    val factsWarning: Boolean = false,
)

private val ADD_ON = Regex("""Add-on \d+""")

/**
 * Whether a file's exact name says more than [label]: when Foldcade made the label up from the
 * file's ids ("Add-on 1" or "Build 655360"), or shortened twins that only their library ids tell apart. A label that
 * is already the whole name never repeats it.
 */
internal fun exactNameShown(file: GameVersion, label: String): Boolean {
    val name = file.fileName.composed()
    if (label.startsWith(name)) return false
    return label.endsWith(GameFileCopy.withFileId("", file.id)) ||
        ADD_ON.matches(label) && !name.contains(label) ||
        label.startsWith("Build ") && BUILD_TAG.containsMatchIn(name)
}

fun PickerModel.gameFileDetail(): GameFileDetail? {
    val menu = panel ?: return null
    val tile = tileActions ?: return null
    if (menu.side != Side.Tile || tile.versions.isEmpty() && tile.dlc.isEmpty()) return null
    val row = panelRows(menu, this).getOrNull(menu.index)
    if (row == Row.Dlc && tile.dlc.isNotEmpty()) {
        val count = tile.dlc.count { it.selected }
        val state = if (tile.dlc.size == 1) {
            if (count == 1) "DLC on" else "DLC off"
        } else "DLC · ${GameFileCopy.someOn(count, tile.dlc.size)}"
        val alert = tile.dlcAlert()
        return GameFileDetail(state, alert ?: tile.dlcStatus(), active = count > 0, factsWarning = alert != null)
    }
    val file = when (row) {
        is Row.VersionFile -> tile.versionFile(row.id)
        is Row.DlcFile -> tile.dlcFile(row.id)
        Row.ChooseVersion -> tile.versions.singleOrNull { it.selected }
        else -> null
    } ?: return null
    val name = file.fileName.composed()
    if (row is Row.DlcFile) {
        val label = dlcLabel(tile, file.id)
        return GameFileDetail(
            state = if (file.selected) "DLC on" else "DLC off",
            facts = GameFileCopy.dlcCaption(file),
            factsWarning = file.downloadFailed || file.skipped,
            active = file.selected,
            dlcTitle = label,
            fileName = name.takeIf { exactNameShown(file, label) },
        )
    }
    val label = versionLabel(tile, file.id)
    val older = tile.versionAdvice(tile.versions.indexOf(file))?.olderThan
    val state = listOfNotNull(
        label,
        older?.let(GameFileCopy::olderThan) ?: tile.versionAge(file.id),
        GameFileCopy.lastOpened.takeIf { file.lastOpened },
        GameFileCopy.playsNext.takeIf { file.selected && !file.lastOpened },
        // Before it is chosen, the risk is the reason to think twice. Once chosen, only the fact stays.
        "Newer saves may not open".takeIf { older != null && !file.selected },
    ).joinToString(" · ")
    val facts = listOfNotNull(
        file.sizeBytes.takeIf { it > 0 }?.let(GameFileCopy::size),
        if (file.partialBytes > 0) GameFileCopy.versionCaption(file) else
            listOfNotNull(
                if (file.downloaded) GameFileCopy.downloaded else GameFileCopy.notDownloaded,
                GameFileCopy.missingExtras(file),
            ).joinToString(" · "),
    ).joinToString(" · ")
    return GameFileDetail(state, facts, file.selected, warning = older != null,
        fileName = name.takeIf { exactNameShown(file, label) })
}

/**
 * What a screen reader says for a version or DLC row: its whole file name, size and where it is.
 * The chosen or on state is the row's own, said by its role.
 */
fun gameFileDescription(file: GameVersion, label: String = file.fileName, version: Boolean = false): String = listOfNotNull(
    file.fileName.composed().let { name -> if (label.endsWith(GameFileCopy.withFileId("", file.id))) GameFileCopy.withFileId(name, file.id) else name },
    GameFileCopy.lastOpened.takeIf { file.lastOpened },
    if (version) GameFileCopy.versionCaption(file) else GameFileCopy.dlcCaption(file),
).joinToString(", ")

/**
 * Opens Y's Version list straight from a play, for a game whose version isn't chosen yet:
 * choosing one plays it ([Effect.ChooseVersion.play]), and Back plays nothing. The shell puts the
 * game's [TileActions] in place first.
 */
fun PickerModel.openVersionsForPlay(grid: GridFocus, screen: HostScreen): PickerModel {
    val versions = tileActions?.versions.orEmpty()
    val chosen = versions.indexOfFirst { it.selected }.takeIf { it >= 0 }
        ?: versions.indexOfFirst { it.lastOpened }.coerceAtLeast(0)
    return copy(
        panel = SidePanel(Side.Tile, screen, PanelLevel.GameVersions, chosen, grid, forPlay = true),
        focus = grid,
    )
}

/** Marks [id] as the version played next, in the menu's own copy, so the check moves at once. */
internal fun TileActions.withVersion(id: Long): TileActions =
    copy(versions = versions.map { it.copy(selected = it.id == id) })

/** Turns DLC [ids] on or off in the menu's own copy. */
fun TileActions.withDlc(ids: Set<Long>, on: Boolean, restoreSkipped: Set<Long> = emptySet()): TileActions {
    // Update the first-play total even while the choice is still being saved.
    val changed = dlc.filter { it.id in ids && it.selected != on && !it.downloaded }
    val delta = changed.sumOf { it.sizeBytes } * if (on) 1 else -1
    return copy(
        dlc = dlc.map {
            if (it.id !in ids || it.selected == on) it
            else it.copy(selected = on, skipped = it.id in restoreSkipped && !it.downloaded)
        },
        versions = if (changed.isEmpty()) versions else versions.map { version ->
            val bytes = version.extraDownloadBytes?.takeIf { changed.all { it.sizeBytes > 0 } }
            version.copy(extraDownloadBytes = bytes?.let { (it + delta).coerceAtLeast(0L) })
        },
    )
}
