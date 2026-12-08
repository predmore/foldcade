package app.foldcade.language

import kotlin.math.abs

/**
 * One focused shelf item. [detail] is the short text. Artwork is the mark or icon.
 */
data class HeroItem(
    val key: String,
    val title: String,
    val detail: String,
    val mark: String? = null,
    val packageName: String? = null,
    val emptyShelfHint: Boolean = false,
    val availability: String? = null,
    /** A one-ink control glyph by its slot, for an action rather than a thing, as Add games's plus. */
    val control: String? = null,
    val game: Boolean = true,
    val playerLabel: String? = null,
    val recompLabel: String? = null,
)

/**
 * A focused platform folder. [count] is the game count when the library reported one.
 * Null means the count is unknown. [mark] is the platform's theme mark. [apps] counts apps,
 * not games, as [HomeFolder.holdsApps] does. This is not the folder grid.
 */
/** Hidden's own mark, a shut eye, for its hero when nothing is hidden. */
const val MARK_HIDDEN: String = "hidden"

/** The hero key of Hidden with nothing in it. */
const val HIDDEN_HERO_KEY: String = "home.hidden"

data class HeroFolder(
    val key: String,
    val name: String,
    val count: Int?,
    val mark: String? = null,
    val apps: Boolean = false,
    /** The line under the name when there is no [count] to show, as Hidden's "Nothing hidden". */
    val note: String? = null,
    val availability: String? = null,
)

sealed interface HeroSubject {
    val key: String

    data class Item(val item: HeroItem) : HeroSubject {
        override val key: String get() = item.key
    }

    data class Folder(val folder: HeroFolder) : HeroSubject {
        override val key: String get() = folder.key
    }
}

data class HeroCopy(
    val title: String,
    val detail: String,
    val showsArt: Boolean,
)

/** The hero's one line under [title]. Blank parts, repeats, and the title itself are left out. */
fun heroFacts(title: String, vararg parts: String?): String =
    parts.mapNotNull { it?.trim()?.ifEmpty { null } }
        .filter { !it.equals(title.trim(), ignoreCase = true) }
        .distinct()
        .joinToString(" · ")

/**
 * A game's one line under its name: [platform] · [year] · [genre], then [rest], which is
 * where the game is, both screens, and its play, in that order. When the whole line does
 * not [fit], the genre goes first, then the year, then both screens, then the system's maker,
 * so where it is and its play stay. Past that the line is what is left, and the card ends it in "…".
 */
fun heroGameFacts(
    title: String,
    platform: String?,
    year: Int?,
    genre: String?,
    rest: List<String?>,
    fits: (String) -> Boolean,
): String {
    val released = year?.toString()
    val spare = rest.filterNot { it == Copy.usesBothScreens }
    // Last, the system without its maker, so "Nintendo Switch 2" keeps the "2" that tells it apart.
    val short = platform?.let(::platformWithoutMaker)?.takeIf { it != platform }
    val tries = listOfNotNull(
        listOf(platform, released, genre) + rest,
        listOf(platform, released) + rest,
        listOf(platform) + rest,
        listOf(platform) + spare,
        short?.let { listOf(it) + spare },
    )
    var line = ""
    for (parts in tries) {
        val next = heroFacts(title, *parts.toTypedArray())
        if (next == line) continue
        line = next
        if (fits(line)) return line
    }
    return line
}

/** A system's name without the maker in front, as "Switch 2" for "Nintendo Switch 2". Unchanged when nothing is left. */
fun platformWithoutMaker(name: String): String =
    MAKERS.firstOrNull { name.startsWith(it) }?.let { name.removePrefix(it).trim() }?.ifEmpty { null } ?: name

private val MAKERS = listOf("Nintendo ", "Sega ", "Sony ", "Microsoft ")

/** The same text composition feeds the styled hero and tests of real shell subjects. */
data class HeroFactText(val save: String?, val live: String?, val facts: String) {
    val text: String get() = listOfNotNull(save, live, facts.takeIf { it.isNotEmpty() }).joinToString(" · ")
}

fun heroFactText(
    subject: HeroSubject,
    health: SaveStatus?,
    activity: TileActivity? = null,
    stopped: Boolean = false,
    year: Int? = null,
    genre: String? = null,
    rest: List<String?> = emptyList(),
    fits: (String) -> Boolean = { true },
): HeroFactText {
    val copy = heroCopy(subject)
    val item = (subject as? HeroSubject.Item)?.item
    if (item == null) return HeroFactText(null, null,
        heroFacts(copy.title, copy.detail, (subject as HeroSubject.Folder).folder.availability, *rest.toTypedArray()))
    if (item.emptyShelfHint) return HeroFactText(null, null, copy.detail)
    @Suppress("NAME_SHADOWING") val activity = shownActivity(health, activity)
    val save = health?.takeIf { saveHealthLeads(it, activity) }?.let(::saveHealthLine)
    val live = if (stopped) Copy.downloadStopped else activity?.let { if (health == null) activityLine(it) else heroActivityLine(health, it) }
    val lead = listOfNotNull(save, live).joinToString(" · ")
    val facts = heroGameFacts(copy.title, copy.detail, year, genre, listOf(item.availability.takeIf { live == null }) + rest) { line ->
        fits(listOfNotNull(lead.takeIf { it.isNotEmpty() }, line.takeIf { it.isNotEmpty() }).joinToString(" · "))
    }
    return HeroFactText(save, live, facts)
}

/** Where a remote game is. Download size belongs in About. */
fun downloadFacts(server: String?): String =
    server?.trim()?.ifEmpty { null }?.let { "On $it" } ?: Copy.notOnDevice

/**
 * Where a streamed game is: the computer [host], and that it does not answer
 * when [reachable] is false. Null is not known yet, which reads as reachable.
 */
fun streamHostLine(host: String, reachable: Boolean?): String =
    if (reachable == false) "$host is offline" else "On $host"

/** A download's size, as a save's is shown, on up to GB: "512 MB", "1.4 GB". A whole number drops its ".0". */
fun formatDownloadSize(bytes: Long): String {
    val size = bytes.coerceAtLeast(0L)
    val units = listOf("KB", "MB", "GB", "TB")
    if (size < 1024L) return "$size B"
    var value = size / 1024.0
    var unit = 0
    while (value >= 1024.0 && unit < units.lastIndex) {
        value /= 1024.0
        unit++
    }
    val shown = String.format(java.util.Locale.US, "%.1f", value).removeSuffix(".0")
    // Rounding can reach the next unit's 1024, as 1023.96 MB does; that reads as 1 GB.
    if (shown == "1024" && unit < units.lastIndex) return "1 ${units[unit + 1]}"
    return "$shown ${units[unit]}"
}

/** Count under a folder name. One stays singular. A folder of apps (Android Apps, Emulators) counts apps. */
fun folderCountLine(count: Int, apps: Boolean = false): String {
    val total = count.coerceAtLeast(0)
    val noun = if (apps) "app" else "game"
    return if (total == 1) "1 $noun" else "$total ${noun}s"
}

fun heroCopy(subject: HeroSubject): HeroCopy = when (subject) {
    is HeroSubject.Item -> HeroCopy(
        title = subject.item.title,
        detail = subject.item.detail,
        showsArt = true,
    )
    is HeroSubject.Folder -> HeroCopy(
        title = subject.folder.name,
        detail = subject.folder.count?.let { folderCountLine(it, apps = subject.folder.apps) } ?: subject.folder.note.orEmpty(),
        showsArt = subject.folder.mark != null,
    )
}

/**
 * Which way the cursor went to reach the art arriving on the top screen. Art
 * arrives from that side and the art it replaces leaves toward the other.
 * [None] is a jump: a new folder, a new grid, or the first focus.
 */
enum class HeroTravel(val x: Float, val y: Float) {
    None(0f, 0f),
    Left(-1f, 0f),
    Right(1f, 0f),
    Up(0f, -1f),
    Down(0f, 1f),
}

/**
 * The travel from cell [from] to cell [to] along the [GridStrip]. The longer
 * step decides, and a tie reads across.
 */
fun heroTravel(from: Int?, to: Int): HeroTravel {
    if (from == null || from == to || from < 0 || to < 0) return HeroTravel.None
    val across = GridStrip.column(to) - GridStrip.column(from)
    val down = GridStrip.row(to) - GridStrip.row(from)
    return when {
        abs(across) >= abs(down) -> if (across > 0) HeroTravel.Right else HeroTravel.Left
        down > 0 -> HeroTravel.Down
        else -> HeroTravel.Up
    }
}

/**
 * Two layers at most. A newer focus becomes [HeroBlend.front] and the item
 * that was arriving becomes [HeroBlend.back], at the alpha it had already
 * reached. The layer that was leaving is dropped, so rapid moves do not queue.
 */
data class HeroBlend<T>(
    val front: T?,
    val back: T?,
    val frontAlpha: Float,
    val backAlpha: Float,
)

fun <T> retargetHero(
    current: HeroBlend<T>,
    next: T?,
    same: (T?, T?) -> Boolean = { left, right -> left == right },
): HeroBlend<T> {
    if (same(next, current.front)) {
        return if (next == current.front) current else current.copy(front = next)
    }
    // A fast layout upgrade may arrive before the cover is visible. Keep the stronger
    // outgoing image behind it. The arriving and leaving layers must have different keys.
    val keepBack = current.back != null &&
        current.backAlpha * (1f - current.frontAlpha) > current.frontAlpha && !same(next, current.back)
    return HeroBlend(
        front = next,
        back = if (keepBack) current.back else current.front,
        frontAlpha = 0f,
        backAlpha = (if (keepBack) current.backAlpha else current.frontAlpha).coerceIn(0f, 1f),
    )
}

/**
 * True only while artwork is arriving or leaving.
 * A settled front is not a layer: a graphics layer left in place keeps the
 * accessibility dump empty, so a platform title is not on screen.
 */
fun heroCrossfadeActive(hasFront: Boolean, hasBack: Boolean, frontAlpha: Float, backAlpha: Float): Boolean {
    if (hasBack || backAlpha > 0.001f) return true
    if (!hasFront) return false
    return frontAlpha < 0.999f
}
