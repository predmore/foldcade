package app.foldcade.language

/** Copy shared by Settings, R1 and the notes page. */
object UpdateCopy {
    const val title = "What’s new"
    const val automatic = "Update automatically"
    const val automaticCaption = "Foldcade and its plugins install updates when you’re not playing."
    const val prereleases = "Include pre-releases"
    const val prereleasesCaption = "Get new Foldcade versions early. They may have bugs."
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
    fun readyBody(version: String, silent: Boolean) = if (silent) version else "$version · Android asks first"
    fun updating(label: String) = "$label updating"
    fun notUpdated(label: String) = "$label didn’t update"
    const val restarts = "Foldcade will restart"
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
fun readyUpdateNotice(packageName: String, label: String, version: String, atMillis: Long, silent: Boolean = false): FoldNotice = FoldNotice(
    UpdateCopy.readyPrefix + packageName, UpdateCopy.ready(label), UpdateCopy.readyBody(version, silent), packageName, atMillis,
    installUpdatePackage = packageName,
)

enum class ChosenUpdateStage { Updating, Failed, Updated }

/**
 * An update the player started from its R1 notice. The notice keeps its id and its place while it goes from
 * ready to updating to updated, so R1 stays open with the focus still on it.
 */
data class ChosenUpdate(
    val packageName: String, val label: String, val version: String, val placeMillis: Long,
    /** When A was pressed. A version change the ledger saw since then is this update's. */
    val chosenMillis: Long,
    /** What was installed when A was pressed. */
    val from: ComponentVersion?,
    val stage: ChosenUpdateStage = ChosenUpdateStage.Updating,
    /** Why it stopped, kept from that moment: a later check can change what the catalog says. */
    val failure: String? = null,
    /** It stopped with nothing wrong, as when Foldcade can't restart yet, so it is still ready. */
    val stillReady: Boolean = false,
)

/** The ledger's entry for this update, never an older one the player hasn't read yet. */
fun ChosenUpdate.landed(unread: List<ComponentUpdate>): ComponentUpdate? =
    unread.firstOrNull { it.packageName == packageName && it.atMillis >= chosenMillis }

/**
 * Where a chosen update stands, or null once its plain ready notice says enough, as after a decline.
 * [settled] is false while the attempt still runs. [installed] is the version there now, which says an install
 * landed however late it did and whatever the catalog made of it.
 */
fun ChosenUpdate.next(catalog: PluginCatalogSetting, settled: Boolean, installed: ComponentVersion?, unread: List<ComponentUpdate>): ChosenUpdate? {
    if (stage == ChosenUpdateStage.Updated) return this
    // What is in now names the finished row: a later check can put a newer release in the catalog.
    fun updated() = copy(stage = ChosenUpdateStage.Updated, version = installed?.name ?: version)
    // A release that keeps its version code changes only its name, and never reaches [unread].
    val renamed = from != null && installed != null && installed.code == from.code && installed.name != from.name
    if (renamed || landed(unread) != null) return updated()
    // In, and the ledger is about to say so, with the notes A opens.
    val arriving = from != null && installed != null && installed.code > from.code
    if (!settled || arriving) return this
    fun stopped(stillReady: Boolean) = if (stage == ChosenUpdateStage.Failed) this else copy(stage = ChosenUpdateStage.Failed,
        failure = ApkPluginCopy.actionCaption(catalog) ?: ApkPluginCopy.installFailed, stillReady = stillReady)
    return when (catalog.status) {
        PluginCatalogStatus.Installed -> updated()
        PluginCatalogStatus.Current -> null
        PluginCatalogStatus.UpdateAvailable, PluginCatalogStatus.Ready ->
            if (catalog.detail == null) null else stopped(stillReady = true)
        else -> stopped(stillReady = false)
    }
}

fun ChosenUpdate.notice(catalog: PluginCatalogSetting, self: Boolean, unread: List<ComponentUpdate>): FoldNotice {
    val id = UpdateCopy.readyPrefix + packageName
    val name = catalog.latest ?: version
    return when (stage) {
        ChosenUpdateStage.Updating -> {
            val step = when {
                catalog.asking != null -> ApkPluginCopy.androidAsks
                catalog.status == PluginCatalogStatus.Downloading -> catalog.progress?.let { "$it%" }
                self -> UpdateCopy.restarts
                catalog.status == PluginCatalogStatus.Installing -> ApkPluginCopy.finishing
                else -> null
            }
            FoldNotice(id, UpdateCopy.updating(label), listOfNotNull(name, step).joinToString(" · "), packageName,
                updating = true, placeMillis = placeMillis)
        }
        ChosenUpdateStage.Failed -> FoldNotice(id, if (stillReady) UpdateCopy.ready(label) else UpdateCopy.notUpdated(label),
            failure ?: ApkPluginCopy.installFailed, packageName, installUpdatePackage = packageName, updateFailed = true, placeMillis = placeMillis)
        ChosenUpdateStage.Updated -> landed(unread)?.notice()?.copy(id = id, placeMillis = placeMillis)
            // The ledger has no notes range for a release that kept its version code, so there is nothing to open.
            ?: FoldNotice(id, UpdateCopy.updated(label), version, packageName, placeMillis = placeMillis)
    }
}

/** R1's update notices. One the player started speaks for its package's ready notice, and once it is in, for its updated one. */
fun updateNotices(unread: List<ComponentUpdate>, ready: List<FoldNotice>, chosen: List<Pair<ChosenUpdate, FoldNotice>>): List<FoldNotice> {
    val packages = chosen.map { (update, _) -> update.packageName }.toSet()
    val updated = chosen.filter { (update, _) -> update.stage == ChosenUpdateStage.Updated }.map { (update, _) -> update.packageName }.toSet()
    return unread.filterNot { it.packageName in updated }.map { it.notice() } +
        ready.filterNot { it.installUpdatePackage in packages } + chosen.map { (_, notice) -> notice }
}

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
                    (!includeKnownIssues && title.equals("Known issues", ignoreCase = true))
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
        if (legacy && trimmed.startsWith("The release asset is ")) continue
        yield(line)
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

    // A heading with nothing under it, as an unused template section, is left out. Read from the
    // end, so a heading whose subheadings were all left out goes too.
    val kept = ArrayDeque<String>()
    var nextLevel: Int? = null // The level of the next kept heading, 0 for text, null at the end.
    for (line in lines.asReversed()) {
        val heading = NOTE_HEADING.matchEntire(line.trimStart())
        if (heading == null) {
            if (line.isNotBlank()) nextLevel = 0
            kept.addFirst(line)
            continue
        }
        val (marks, title) = heading.destructured
        val next = nextLevel
        if (next == null || next in 1..marks.length) continue
        nextLevel = marks.length
        // A release's own sections sit under the page's version headings, whatever depth its author used.
        kept.addFirst("### $title")
    }
    return kept.joinToString("\n").trim()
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
