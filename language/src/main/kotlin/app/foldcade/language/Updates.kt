package app.foldcade.language

/** Copy shared by Settings, R1 and the notes page. */
object UpdateCopy {
    const val title = "What’s new"
    const val automatic = "Update automatically"
    const val automaticCaption = "Foldcade and its plugins install updates when you’re not playing."
    const val prereleases = "Include pre-releases"
    const val prereleasesCaption = "Get Foldcade builds before they’re released."
    const val loading = "Loading…"
    const val failed = "Couldn’t load the notes. Check your connection and try again."
    const val latestUnavailable = "Couldn’t load the latest notes. Showing saved notes."
    const val empty = "No notes for this version."
    const val retry = "Try again"
    const val updatedPrefix = "foldcade:updated:"
    const val readyPrefix = "foldcade:update-ready:"
    fun updated(label: String) = "$label updated"
    fun body(version: String) = "$version · See what’s new"
    fun ready(label: String) = "$label update ready"
    fun readyBody(version: String) = "$version · Android asks first"
    fun from(version: String) = "Updated from $version"
}

data class ComponentVersion(val code: Long, val name: String, val previousCode: Long? = null, val previousName: String? = null)
data class ComponentUpdate(
    val packageName: String, val label: String, val fromCode: Long, val fromName: String?,
    val toCode: Long, val toName: String, val atMillis: Long,
)
data class ReleaseNotes(val code: Long?, val name: String, val body: String, val prerelease: Boolean = false, val tag: String = "")
data class UpdateLedger(val versions: Map<String, ComponentVersion> = emptyMap(), val unread: List<ComponentUpdate> = emptyList())

/** First sight is a baseline. Consecutive unread upgrades keep where the player started. */
fun UpdateLedger.observed(packageName: String, label: String, code: Long, name: String, now: Long): UpdateLedger {
    val old = versions[packageName]
    if (old?.code == code && old.name == name) return this
    val upgrade = old != null && code > old.code
    val version = ComponentVersion(code, name, if (upgrade) old?.code else old?.previousCode, if (upgrade) old?.name else old?.previousName)
    val pending = unread.firstOrNull { it.packageName == packageName }
    val updates = if (upgrade) unread.filterNot { it.packageName == packageName } + ComponentUpdate(
        packageName, label, pending?.fromCode ?: old!!.code, pending?.fromName ?: old?.name, code, name, now,
    ) else unread
    return copy(versions = versions + (packageName to version), unread = updates)
}

fun UpdateLedger.read(packageName: String): UpdateLedger = copy(unread = unread.filterNot { it.packageName == packageName })
fun ComponentUpdate.notice(): FoldNotice = FoldNotice(
    UpdateCopy.updatedPrefix + packageName, UpdateCopy.updated(label), UpdateCopy.body(toName), packageName, atMillis,
    updatePackage = packageName,
)
fun readyUpdateNotice(packageName: String, label: String, version: String, atMillis: Long): FoldNotice = FoldNotice(
    UpdateCopy.readyPrefix + packageName, UpdateCopy.ready(label), UpdateCopy.readyBody(version), packageName, atMillis,
    installUpdatePackage = packageName,
)

/** A process-killing self update waits longer than a plugin, even with both screens free. */
data class UpdateGate(
    val automatic: Boolean, val screensFree: Boolean, val saveSync: Boolean = false, val romDownload: Boolean = false,
    val themeInstall: Boolean = false, val backup: Boolean = false, val launching: Boolean = false,
    val screenOff: Boolean = false, val homeShown: Boolean = true, val idleMillis: Long = 0,
    val screenOffMillis: Long = 0, val holdingPlayers: Set<String> = emptySet(), val pluginWork: Boolean = false,
)
const val SELF_UPDATE_IDLE_MS = 10 * 60_000L
const val SELF_UPDATE_SCREEN_OFF_MS = 5 * 60_000L
fun mayInstallUpdate(packageName: String, self: Boolean, gate: UpdateGate): Boolean = gate.automatic && gate.screensFree &&
    !gate.saveSync && !gate.romDownload && !gate.themeInstall && !gate.backup && !gate.launching &&
    (if (self) !gate.pluginWork &&
        ((gate.screenOff && gate.screenOffMillis >= SELF_UPDATE_SCREEN_OFF_MS) || (gate.homeShown && gate.idleMillis >= SELF_UPDATE_IDLE_MS))
    else packageName !in gate.holdingPlayers && (gate.screenOff || gate.homeShown))

/**
 * A self update the player asked for, at the moment it would commit. Android replaces Foldcade at once,
 * killing anything it is doing, so it waits for the same work the automatic gate does. The player's
 * press stands in for the switch, the idle and screen-off waits, and Home being shown.
 */
fun maySelfUpdateNow(gate: UpdateGate): Boolean = gate.screensFree && !gate.saveSync && !gate.romDownload &&
    !gate.themeInstall && !gate.backup && !gate.launching && !gate.pluginWork

/** Eligibility is deliberately narrower than having the release application id. */
fun mayUpdateFoldcade(packageName: String, origin: String, signers: Set<String>): Boolean =
    packageName == PluginRegistry.foldcade.packageName && origin == "ci" && signers == PluginRegistry.foldcade.signers

/** Release metadata is text, not APK trust. Keep pre-release notes only for the version actually installed. */
fun notesInRange(notes: List<ReleaseNotes>, from: Long, to: Long): List<ReleaseNotes> = notes
    .filter { it.code?.let { code -> code > from && code <= to && (!it.prerelease || (it.tag == "pre-release" && code == to)) } == true }
    .sortedBy { it.prerelease }.distinctBy { it.code }.sortedByDescending { it.code }

/** Prefer the packaged player copy over any fetched or cached note for its version code. */
fun notesWithBundledCopy(update: ComponentUpdate, notes: List<ReleaseNotes>, bundled: ReleaseNotes?): List<ReleaseNotes> {
    val candidates = if (bundled == null) notes else notes.filterNot { it.code == bundled.code } + bundled
    return notesInRange(candidates, update.fromCode, update.toCode)
}

private val NOTE_METADATA = Regex("""(?:versionName|versionCode|commit|Asset name|Complete source(?:,[^:]+)?|\*\*Full Changelog\*\*):.*""")
private val NOTE_COMMENT = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
private val NOTE_HEADING = Regex("""(#{1,6})[ \t]+(\S.*?)(?:[ \t]+#+)?""")
private val NOTE_BULLET = Regex("""^([ \t]*)[-*+](?:[ \t]+|$)""")
private val MARKDOWN_LINK = Regex("""\[([^\[\]]+)]\((?:[^()]++|\([^()]*\))*\)""")
private val GITHUB_CREDIT = Regex(" by @[A-Za-z0-9_-]+ in https://github\\.com/\\S+/pull/[0-9]+\\s*$")

private val GITHUB_PR_REFERENCES = Regex("""[ 	]*\(#\d+(?:,\s*#\d+)*\)""")
private val GITHUB_URL = Regex("""[ 	]*<?https?://github\.com/[^\s<>`)]*[^\s<>`).,!?;:]>?""")

private val LEGACY_MAJOR_VERSION = Regex("""(?:^| )The major version stays \d+\.$""")
private val LEGACY_SINCE_VERSION = Regex("""Since \d+\.\d+\.\d+\.""")
private val LEGACY_CHECKLIST = Regex("""^The .+ hardware checklist is (?:open|closed)\.""", RegexOption.IGNORE_CASE)
private val SHORTCUT_EXTENSION = Regex("""`\.([a-z]+)`""")
private val LEGACY_SHORTCUT_LIST = Regex("""`\.[a-z]+`(?:, `\.[a-z]+`)*,? and `\.[a-z]+` files\b""")
private val SHORTCUT_NAMES = mapOf("steam" to "Steam", "epic" to "Epic", "gog" to "GOG", "amazon" to "Amazon", "pcgame" to "PC game")

private fun legacyShortcutNames(line: String): String = LEGACY_SHORTCUT_LIST.replace(line) { list ->
    val extensions = SHORTCUT_EXTENSION.findAll(list.value)
    if (extensions.all { it.groupValues[1] in SHORTCUT_NAMES }) {
        SHORTCUT_EXTENSION.replace(list.value.removeSuffix("files")) { SHORTCUT_NAMES.getValue(it.groupValues[1]) } + "shortcut files"
    } else {
        list.value
    }
}

private fun String.isKnownIssuesHeading() = equals("Known issues", ignoreCase = true)

/** Omit whole private or superseded sections, including their subheadings. */
private fun playerNoteLines(body: String, includeKnownIssues: Boolean): Sequence<String> = sequence {
    var omittedLevel = Int.MAX_VALUE
    var beforeSections = true
    var legacy = false
    for (raw in NOTE_COMMENT.replace(body, "").lineSequence()) {
        val line = raw.trimEnd()
        val trimmed = line.trimStart()
        val heading = NOTE_HEADING.matchEntire(trimmed)
        if (heading != null) {
            beforeSections = false
            val (marks, title) = heading.destructured
            val level = marks.length
            if (level <= omittedLevel) {
                val omit = title.equals("Internal QA", ignoreCase = true) ||
                    (!includeKnownIssues && title.isKnownIssuesHeading())
                omittedLevel = if (omit) level else Int.MAX_VALUE
            }
        }
        if (omittedLevel != Int.MAX_VALUE || NOTE_METADATA.matches(trimmed)) continue

        // Already published notes used a version preamble, inline QA status and shortcut extensions.
        if (beforeSections && LEGACY_MAJOR_VERSION.containsMatchIn(trimmed)) {
            legacy = true
            val intro = trimmed.replace(LEGACY_MAJOR_VERSION, "")
            if (intro.isNotBlank() && !LEGACY_SINCE_VERSION.matches(intro)) yield(intro)
            continue
        }
        if (legacy) {
            val bullet = trimmed.trimStart('-', '*', '+', '•').trimStart()
            if (LEGACY_CHECKLIST.containsMatchIn(bullet)) continue
            if (trimmed.startsWith("The release asset is ")) continue
        }
        yield(if (legacy) legacyShortcutNames(line) else line)
    }
}

/** Render both cached and newly fetched release notes as player-facing text. */
fun cleanReleaseNotes(body: String, includeKnownIssues: Boolean = true): String {
    val lines = playerNoteLines(body, includeKnownIssues).map { raw ->
        val line = MARKDOWN_LINK.replace(GITHUB_CREDIT.replace(raw, ""), "$1")
            .replace(GITHUB_PR_REFERENCES, "")
            .replace(GITHUB_URL, "")
            .replace("`", "")
            .trimEnd()
        val bullet = NOTE_BULLET.find(line) ?: return@map line
        val text = line.substring(bullet.value.length)
        if (text.isBlank()) "" else bullet.groupValues[1] + "• " + text
    }.toList()

    return lines.mapIndexedNotNull { index, line ->
        val heading = NOTE_HEADING.matchEntire(line.trimStart()) ?: return@mapIndexedNotNull line
        val (marks, title) = heading.destructured
        if (title.equals("What changed", ignoreCase = true) || title.isKnownIssuesHeading()) {
            val next = lines.subList(index + 1, lines.size).firstOrNull { it.isNotBlank() }
                ?: return@mapIndexedNotNull null
            val nextHeading = NOTE_HEADING.matchEntire(next.trimStart())
            if (nextHeading != null && nextHeading.groupValues[1].length <= marks.length) return@mapIndexedNotNull null
        }
        // A release's own sections sit under the page's version headings, whatever depth its author used.
        "### $title"
    }.joinToString("\n").trim()
}

fun ComponentUpdate.updatedFromLine(): String? = fromName?.takeIf { it.isNotBlank() && it != toName }?.let(UpdateCopy::from)

data class UpdateNotes(val releases: List<ReleaseNotes>, val latestUnavailable: Boolean = false)

fun updateNotesAfterFetchFailure(update: ComponentUpdate, releases: List<ReleaseNotes>): UpdateNotes =
    UpdateNotes(releases, latestUnavailable = releases.none { it.code == update.toCode })

fun updateNotesText(
    update: ComponentUpdate,
    notes: List<ReleaseNotes>,
    latestUnavailable: Boolean = false,
): String = buildString {
    appendLine("# ${update.label} ${update.toName}")
    update.updatedFromLine()?.let { appendLine(); appendLine(it) }
    if (latestUnavailable) { appendLine(); appendLine(UpdateCopy.latestUnavailable) }
    if (notes.isEmpty()) { appendLine(); appendLine(UpdateCopy.empty) }
    // Rolling builds list commits. Keep the newest stable release's player-facing limitations.
    val knownIssuesIndex = notes.indexOfFirst { !it.prerelease }.coerceAtLeast(0)
    notes.forEachIndexed { index, release ->
        appendLine()
        if (notes.size > 1) appendLine("## ${release.name}")
        appendLine(cleanReleaseNotes(release.body, includeKnownIssues = index == knownIssuesIndex).ifBlank { UpdateCopy.empty })
    }
}.trim()

fun updatesHints(faces: FaceMap, retry: Boolean): List<HintKey> = buildList {
    if (retry) add(HintKey(promptKeyOf(faces.confirmKey) ?: PromptKey.FaceA, UpdateCopy.retry))
    addAll(licensesHints(faces))
}
