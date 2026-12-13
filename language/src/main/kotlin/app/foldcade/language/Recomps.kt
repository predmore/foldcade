package app.foldcade.language

import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * One Android recomp or decomp port from the recomp catalog: what Settings › Recomps lists.
 * Only what the catalog says about it lives here. Its release, its installed version and who
 * signed it are its [PluginCatalogSetting], read with [recompRelease], as a plugin's are.
 */
data class RecompSetting(
    /** The catalog id, such as `perfect-dark`. Its player is `recomp.<id>`. */
    val id: String,
    val title: String,
    val packageName: String,
    /** The original game's platform slug, such as `n64`. */
    val platform: String,
    /** Where its saves live and how to keep them, from the catalog's guidance. */
    val saves: String,
    /** Set when these saves can't sync with RomM. */
    val saveWarning: String? = null,
    /** Set when the port's signing key changed between releases, as Perfect Dark's did. */
    val signerWarning: String? = null,
    val saveRecovery: String? = null,
    val saveRecoveryUnavailable: Boolean = false,
    val openAppForSaves: Boolean = false,
    val system: String = "Nintendo 64",
    val rank: Int = 0,
    val experimental: Boolean = false,
    val rom: String = "",
    val setupNotes: List<String> = emptyList(),
    val repository: String = "",
    val unavailableReason: String? = null,
    val shortTitle: String = title,
) {
    /** The player Foldcade opens it as, so a save dialog can open the port to back saves up. */
    val playerId: String get() = "recomp.$id"
}

/** Show only what the folder grant proves. Peanuts keeps its own folder choice private. */
fun PickerModel.recompSaveStatus(packageName: String): String {
    val port = recomp(packageName)
    if (port?.id != "peanuts-native") return RecompCopy.savesNotSynced
    val setting = playerSaves.firstOrNull { it.playerId == port.playerId }
    return when {
        setting?.incident != null -> SaveSetupCopy.needsYou
        setting?.chosen == true -> boundFolderLabel(setting.location) ?: SaveProtectionCopy.folderSet
        else -> "Set up saves"
    }
}

/** The port behind [packageName], or null for anything else. */
fun PickerModel.recomp(packageName: String): RecompSetting? = recomps.firstOrNull { it.packageName == packageName }

/** The port's release state. Before the host has said anything, it reads as unchecked and not installed. */
fun PickerModel.recompRelease(packageName: String): PluginCatalogSetting =
    pluginCatalogs[packageName] ?: PluginCatalogSetting()

/** Installed, whatever signed it. [PluginCatalogSetting.installed] follows Android; the version is a fallback before it does. */
val PluginCatalogSetting.recompInstalled: Boolean get() = installed || installedVersion != null

/** The copy on this device isn't signed with the key the catalog pins. Foldcade never updates it. */
val PluginCatalogSetting.differentKey: Boolean get() = recompInstalled && installedSignerMatches == false

/** The release Foldcade downloaded isn't signed with the pinned key, so it wasn't installed. */
val PluginCatalogSetting.downloadBlocked: Boolean get() = releaseSignerMatches == false

/**
 * No release has left its first two days, so none is offered yet. Never said of a
 * release that is already installed: up to date is up to date, however new the release.
 */
val PluginCatalogSetting.held: Boolean get() = holdUntilMillis != null && !busy && !arriving &&
    status in setOf(PluginCatalogStatus.Ready, PluginCatalogStatus.UpdateAvailable, PluginCatalogStatus.NotPublished, PluginCatalogStatus.Unchecked)

/** Keep the held release presentation while a check refreshes its answer. */
val PluginCatalogSetting.showReleaseHold: Boolean get() =
    held || status == PluginCatalogStatus.Checking && holdUntilMillis != null

/** A on the release row takes the release: the key matches, nothing holds it, and nothing is under way. */
val PluginCatalogSetting.recompCanInstall: Boolean get() = canInstall && !differentKey && !held && !downloadBlocked

/** A hold ending within two days includes the local time. An elapsed hold has no deadline to show. */
internal fun releaseHoldTime(
    millis: Long,
    style: DateStyle,
    now: Instant = Instant.now(),
    zone: ZoneId = ZoneId.systemDefault(),
): String? {
    val end = Instant.ofEpochMilli(millis)
    if (end <= now) return null
    val localEnd = end.atZone(zone)
    if (end > now.plus(Duration.ofDays(2))) return style.monthDay(localEnd)
    val time = style.time(localEnd)
    val today = now.atZone(zone).toLocalDate()
    return when (localEnd.toLocalDate()) {
        today -> time
        today.plusDays(1) -> "tomorrow $time"
        else -> "${style.monthDay(localEnd)} $time"
    }
}

/** How long a new release waits before Foldcade offers it, in words. */
private const val HOLD_WORDS = "2 days"

/**
 * When a held release is offered, as part of a sentence, in this device's zone: "today at 10:05 AM",
 * "tomorrow at 10:05 AM", or "on Dec 6 at 10:05 AM".
 */
fun releaseReadyAt(
    millis: Long,
    style: DateStyle = DateStyle(),
    zone: ZoneId = ZoneId.systemDefault(),
    now: Instant = Instant.now(),
): String {
    val at = Instant.ofEpochMilli(millis).atZone(zone)
    val today = now.atZone(zone).toLocalDate()
    val day = when (at.toLocalDate()) {
        today -> "today"
        today.plusDays(1) -> "tomorrow"
        else -> "on ${style.monthDay(at)}"
    }
    return "$day at ${style.time(at)}"
}

/**
 * The 48-hour hold, as recomps and emulators both explain it. Foldcade offers the newest release
 * past its first two days, so a held one is only news: a note under the row, or, when no release
 * has cleared yet, the reason nothing is offered. The row's value already says when.
 */
object ReleaseHoldCopy {
    /**
     * Under a row offering an older release ([offered]), or already up to date. Offered, it says the
     * newer one follows as an update, so nobody waits for it instead of installing.
     */
    fun newerNote(version: String?, at: String, offered: Boolean): String {
        val name = version?.let { "Version $it" } ?: "A newer version"
        return if (offered) "$name will be offered as an update $at." else "$name will be ready $at."
    }

    /** Under the row when no release has cleared the hold. [elapsed] once that time has passed. */
    fun allHeld(title: String?, version: String?, elapsed: Boolean, onlyNewest: Boolean, skipped: Boolean): String = listOfNotNull(
        when {
            onlyNewest -> "${title ?: "This source"} only offers its newest version, and it’s less than $HOLD_WORDS old."
            skipped -> "Older versions didn’t pass Foldcade’s safety checks, and the rest are less than $HOLD_WORDS old."
            else -> "All its releases so far are less than $HOLD_WORDS old."
        },
        "Foldcade waits $HOLD_WORDS in case a problem turns up.",
        when {
            elapsed -> "Check again for the latest release."
            onlyNewest || version == null -> null
            else -> "Version $version is next."
        },
    ).joinToString(" ")
}

/** The hold's words under a release row for [title], or null when nothing waits. */
fun releaseHoldCaption(
    catalog: PluginCatalogSetting,
    style: DateStyle,
    now: Long = System.currentTimeMillis(),
    title: String? = null,
): String? = when {
    catalog.showReleaseHold -> ReleaseHoldCopy.allHeld(title, catalog.latest, catalog.holdUntilMillis!! <= now,
        catalog.onlyNewestRelease, catalog.olderReleasesSkipped)
    else -> newerReleaseNote(catalog, style, now)
}

/** "Version 0.5.7 will be offered as an update tomorrow at 10:05 AM", while a newer release than the one offered waits. */
fun newerReleaseNote(catalog: PluginCatalogSetting, style: DateStyle, now: Long = System.currentTimeMillis()): String? {
    val ready = catalog.newerReadyMillis?.takeIf { it > now && !catalog.differentKey } ?: return null
    val offered = catalog.status in setOf(PluginCatalogStatus.Ready, PluginCatalogStatus.UpdateAvailable) && !catalog.held
    return ReleaseHoldCopy.newerNote(catalog.newerVersion, releaseReadyAt(ready, style, now = Instant.ofEpochMilli(now)), offered)
}

/** The newest version a source has: a held one still counts, though an older one is what's offered. */
val PluginCatalogSetting.newestVersion: String? get() = newerVersion ?: latest

/** Two captions as one, the first leading. */
internal fun joinCaptions(first: String?, second: String?): String? =
    listOfNotNull(first, second).joinToString(" ").ifEmpty { null }

object RecompCopy {
    const val title = "Recomps"
    const val notInstalled = "Not installed"
    const val experimental = "Experimental"
    const val autoUpdate = "Update automatically"
    const val autoUpdateLine = "Updates automatically"
    const val saves = "Saves"
    const val savesNotSynced = "Not synced"
    private const val noSaveExport = "Foldcade has no verified way to export this port’s saves."
    const val latest = "Latest"
    const val replace = "Replace"
    const val differentKey = "Different key"
    const val updateBlocked = "Can’t update"
    const val downloadBlocked = "Download blocked"
    const val openAppInfo = "Open app info"

    /** The line under a port's page title. Nintendo 64 ports are all the catalog has today. */
    fun detail(platform: String): String = when (platform.lowercase()) {
        "n64", "nintendo-64" -> "Android port of a Nintendo 64 game"
        else -> "Android port"
    }

    /** A held release's value: when it will be offered, as an emulator's says. */
    fun ready(time: String?) = time?.let(EmulatorAppCopy::heldUntil) ?: "Ready now"


    /** Under the release row when the download's key didn't match: the copy on this device is untouched. */
    fun downloadBlockedCaption(title: String): String =
        "The download isn’t signed with $title’s usual key, so Foldcade didn’t install it."

    /** The host's [PluginCatalogSetting.detail] for that refusal, should it want the same words. */
    fun apkKeyMismatch(title: String): String = downloadBlockedCaption(title)

    /** Under the release row while the installed copy is signed with another key. */
    const val differentKeyCaption = "Foldcade can’t update this copy. It uses a different signing key."

    fun autoUpdateCaption(on: Boolean): String =
        if (on) "Each update still waits $HOLD_WORDS after release, and Android asks before installing."
        else "Foldcade tells you when an update is ready."

    fun keyTitle(title: String) = "Replace $title?"

    /**
     * Replacing a port signed with another key means uninstalling it, which erases what it keeps
     * inside itself. The save warning comes before the way to uninstall, and says what Foldcade
     * can't do: it doesn't sync these saves, so it has no copy of them.
     */
    fun keyBody(setting: RecompSetting): String {
        val signingChange = setting.signerWarning?.substringBefore(" Back up your saves")
            ?: "This copy uses a different signing key."
        val recovery = if (setting.saveRecoveryUnavailable) noSaveExport else setting.saveRecovery ?: setting.saves
        val next = if (setting.saveRecoveryUnavailable) {
            "If you can’t keep a copy of your saves, choose Not now. If you replace this copy, return to Recomps to install the new version."
        } else {
            "If you can’t recover your saves, choose Not now. When they’re safe, open app info and choose Uninstall. Return here to install the new version."
        }
        return listOf(
            "$signingChange Replacing it means uninstalling first. Uninstalling can erase your saves. Foldcade has no backup.",
            recovery,
            next,
        ).joinToString("\n\n")
    }

    fun savesTitle(title: String) = "$title saves"

    fun savesBody(setting: RecompSetting): String = listOfNotNull(
        setting.saveWarning ?: "Foldcade doesn’t sync these saves yet.",
        setting.saves,
        if (setting.saveRecoveryUnavailable) noSaveExport else setting.saveRecovery,
    ).joinToString("\n\n")
}

/** The release row: what A does, and the state on its right. */
fun recompAction(catalog: PluginCatalogSetting, style: DateStyle = DateStyle()): PluginAction {
    val check = if (catalog.recompInstalled) ApkPluginCopy.check else ApkPluginCopy.checkAgain
    return when {
        catalog.differentKey -> PluginAction(RecompCopy.replace, RecompCopy.updateBlocked, attention = true)
        catalog.held -> PluginAction(check, RecompCopy.ready(releaseHoldTime(catalog.holdUntilMillis!!, style)))
        catalog.downloadBlocked && !catalog.busy -> PluginAction(ApkPluginCopy.checkAgain, RecompCopy.downloadBlocked, attention = true)
        // Not yet asked: a port isn't offered before its release is read, so A checks first.
        catalog.status == PluginCatalogStatus.Unchecked -> PluginAction(check, null)
        catalog.recompInstalled && !catalog.releaseVersionKnown && catalog.status == PluginCatalogStatus.Ready ->
            PluginAction(check, null)
        else -> ApkPluginCopy.action(catalog.copy(installed = catalog.recompInstalled))
    }
}

/** Under the release row: why it can't take the release, or what stopped it. */
fun recompActionCaption(
    catalog: PluginCatalogSetting,
    setting: RecompSetting?,
    style: DateStyle = DateStyle(),
    now: Long = System.currentTimeMillis(),
): String? = when {
    catalog.differentKey -> RecompCopy.differentKeyCaption
    catalog.status == PluginCatalogStatus.Unavailable -> "Couldn’t reach the project’s releases. Try again later."
    catalog.showReleaseHold -> releaseHoldCaption(catalog, style, now, setting?.shortTitle)
    catalog.downloadBlocked && !catalog.busy ->
        joinCaptions(RecompCopy.downloadBlockedCaption(setting?.title ?: "the port"), newerReleaseNote(catalog, style, now))
    else -> joinCaptions(ApkPluginCopy.actionCaption(catalog), newerReleaseNote(catalog, style, now))
}

private val recompSystems = listOf(
    "Game Boy / Color / Advance", "Nintendo DS", "Nintendo 64", "SNES / Genesis",
    "GameCube / Wii", "Switch / Wii U", "Xbox 360", "PS2",
)

fun recompRows(model: PickerModel): List<Row> = model.recomps
    .sortedWith(compareBy({ recompSystems.indexOf(it.system) }, { it.experimental }, { it.rank }, { it.title }))
    .map { Row.SettingsTile(SettingsInner.Recomp(it.packageName)) }

/**
 * An available port's page: release, setup when needed, saves, then its update switch. The
 * switch comes and goes last, so an install finishing never slides a row under the focus.
 */
fun recompPageRows(packageName: String, model: PickerModel): List<Row> {
    val setting = model.recomp(packageName) ?: return emptyList()
    if (setting.unavailableReason != null) return emptyList()
    val catalog = model.recompRelease(packageName)
    return buildList {
        add(Row.RecompRelease(packageName))
        if (setting.rom.isNotBlank()) add(Row.RecompSetup(packageName))
        add(Row.RecompSaves(packageName))
        if (catalog.recompInstalled && !catalog.differentKey) add(Row.RecompAutoUpdate(packageName))
    }
}

/** Initials for a catalog entry before its launcher icon is available. */
fun recompMonogram(title: String): String {
    val words = title.substringBefore('(').split(' ').map { it.filter(Char::isLetterOrDigit) }
        .filter(String::isNotEmpty)
    val first = words.firstOrNull() ?: return ""
    val second = if (words.size > 1) words[1].first() else
        first.drop(1).firstOrNull(Char::isDigit) ?: first.getOrNull(1)
    return first.first().uppercase() + second?.uppercase().orEmpty()
}

/** A port's card on Settings › Recomps, in the same frame as a plugin's. */
fun recompListing(packageName: String, model: PickerModel, style: DateStyle): PluginListing? {
    val setting = model.recomp(packageName) ?: return null
    if (setting.unavailableReason != null) return PluginListing(setting.shortTitle, if (setting.unavailableReason.contains("32-bit")) "32-bit only · Unavailable" else "Unavailable", null)
    val catalog = model.recompRelease(packageName)
    val verified = catalog.recompInstalled && catalog.installedSignerMatches == true
    val line = if (catalog.recompInstalled) {
        listOfNotNull(catalog.installedVersion, RecompCopy.autoUpdateLine.takeIf { catalog.autoUpdate && !catalog.differentKey })
            .joinToString(" · ").ifEmpty { null }
    } else RecompCopy.notInstalled
    val action = recompAction(catalog, style)
    return when {
        catalog.differentKey || (catalog.downloadBlocked && !catalog.busy) ->
            PluginListing(setting.shortTitle, line, action.value, attention = true, verified = verified)
        action.fresh -> PluginListing(setting.shortTitle, line, ApkPluginCopy.updateAvailable, fresh = true, verified = verified)
        (catalog.busy && (catalog.recompInstalled || catalog.status != PluginCatalogStatus.Checking)) ||
            catalog.status in setOf(PluginCatalogStatus.Failed, PluginCatalogStatus.NeedsPermission) ->
            PluginListing(setting.shortTitle, line, action.value ?: action.label, attention = action.attention, verified = verified)
        catalog.held -> PluginListing(setting.shortTitle, line, action.value, verified = verified)
        action.healthy -> PluginListing(setting.shortTitle, line, action.value, healthy = true, verified = verified)
        else -> PluginListing(setting.shortTitle, line, null, verified = verified)
    }
}

/** A port's facts under its rows: the version here, the newest one, its package, and whether its key matches. */
fun recompFacts(packageName: String, model: PickerModel): List<PageFact> {
    val setting = model.recomp(packageName) ?: return emptyList()
    val catalog = model.recompRelease(packageName)
    return listOfNotNull(
        catalog.installedVersion?.let { PageFact(ApkPluginCopy.version, it) },
        catalog.newestVersion?.takeIf { it != catalog.installedVersion }?.let { PageFact(RecompCopy.latest, it) },
        setting.repository.takeIf(String::isNotBlank)?.let { PageFact("Source", "$it releases", wrap = true) }
            ?: PageFact(ApkPluginCopy.packageName, packageName),
        when {
            !catalog.recompInstalled -> null
            catalog.installedSignerMatches == true -> PageFact(ApkPluginCopy.signer, ApkPluginCopy.verified, verified = true)
            catalog.installedSignerMatches == false -> PageFact(ApkPluginCopy.signer, RecompCopy.differentKey)
            else -> null
        },
    )
}

/** Beside a port's page title: Verified for a copy signed with the pinned key, Different key for one that isn't. */
fun recompChips(packageName: String, model: PickerModel): List<PageChip> {
    val catalog = model.recompRelease(packageName)
    return listOfNotNull(
        PageChip(RecompCopy.experimental, attention = true).takeIf { model.recomp(packageName)?.experimental == true },
        PageChip(ApkPluginCopy.verified, verified = true).takeIf { catalog.installedSignerMatches == true },
        PageChip(RecompCopy.updateBlocked).takeIf { catalog.installedSignerMatches == false },
    )
}

/** Opening a port's page asks for its latest release, unless a check is under way or just ran. */
fun recompPageCheck(packageName: String, model: PickerModel): Effect? {
    val setting = model.recomp(packageName) ?: return null
    if (setting.unavailableReason != null) return null
    val catalog = model.recompRelease(packageName)
    if (catalog.busy || catalog.arriving) return null
    return Effect.CheckPluginRelease(packageName, onlyIfStale = true)
}

/** Replacing a copy signed with another key: save recovery first, then App info, where Android uninstalls it. */
fun recompKeyDialog(setting: RecompSetting, screen: HostScreen): DialogState {
    val buttons = listOfNotNull(DialogButton.OpenPlayer.takeIf { setting.openAppForSaves }, DialogButton.AppInfo, DialogButton.NotNow)
    return DialogState(
        kind = DialogKind.RecompKey,
        title = RecompCopy.keyTitle(setting.title),
        body = RecompCopy.keyBody(setting),
        buttons = buttons,
        index = buttons.lastIndex,
        safeIndex = buttons.lastIndex,
        screen = screen,
        subject = setting.title,
    )
}

fun recompSetupNotes(setting: RecompSetting): List<String> =
    listOfNotNull(setting.rom.takeIf(String::isNotBlank)) + setting.setupNotes

fun recompSetupSummary(setting: RecompSetting): String =
    when (setting.id) {
        "totk-native" -> "Use your own extracted ExeFS and RomFS, or XCI/NSP, update and prod.keys. All-files access required."
        "peanuts-native" -> "Add your games folder in Peanuts, then build each game."
        "gsrecomp" -> "Put your Golden Sun ROMs in the shared ROMs folder. All-files access required."
        else -> setting.rom
    }

/** Where a port's saves live and how to keep them. Open <title> is there while it is installed, to back them up. */
fun recompSavesDialog(setting: RecompSetting, installed: Boolean, screen: HostScreen): DialogState {
    val buttons = listOfNotNull(DialogButton.OpenPlayer.takeIf { installed && setting.openAppForSaves }, DialogButton.Ok)
    return DialogState(
        kind = DialogKind.RecompSaves,
        title = RecompCopy.savesTitle(setting.shortTitle),
        body = RecompCopy.savesBody(setting),
        buttons = buttons,
        index = buttons.lastIndex,
        safeIndex = buttons.lastIndex,
        screen = screen,
        subject = setting.title,
    )
}

/** What a button on a port's dialog does. Null closes the dialog and does nothing else. */
fun recompDialogEffect(dialog: DialogState, choice: DialogButton, model: PickerModel): Effect? {
    val setting = model.recomps.firstOrNull { it.title == dialog.subject } ?: return null
    return when (choice) {
        DialogButton.OpenPlayer -> Effect.OpenPlayer(setting.playerId)
        DialogButton.AppInfo -> Effect.StorageAppInfo(setting.packageName)
        else -> null
    }
}

/** A on a port's release row. */
fun activateRecompRelease(packageName: String, model: PickerModel, screen: HostScreen): Pair<PickerModel, Effect?> {
    val catalog = model.recompRelease(packageName)
    val setting = model.recomp(packageName)
    return when {
        catalog.differentKey && setting != null -> model.copy(dialog = recompKeyDialog(setting, screen)) to null
        catalog.busy || catalog.arriving -> model to null
        catalog.recompCanInstall && catalog.status != PluginCatalogStatus.Unchecked -> model to Effect.InstallPlugin(packageName)
        else -> model to Effect.CheckPluginRelease(packageName)
    }
}

/** A on a port's update switch flips it here at once; the host stores it and its next state replaces this one. */
fun toggleRecompAutoUpdate(packageName: String, model: PickerModel): Pair<PickerModel, Effect?> {
    val catalog = model.recompRelease(packageName)
    val on = !catalog.autoUpdate
    return model.copy(pluginCatalogs = model.pluginCatalogs + (packageName to catalog.copy(autoUpdate = on))) to
        Effect.SetRecompAutoUpdate(packageName, on)
}

/** A Switch game's shortcut to the verified installer or the build guide. */
data class PeanutsAction(val packageName: String, val installed: Boolean, val download: Boolean = false, val opened: Boolean = false) {
    val label: String get() = when {
        !installed -> "Get Peanuts Native"
        download -> "Download for Peanuts"
        opened -> PEANUTS_RETURN
        else -> PEANUTS_BUILD
    }
}

internal const val PEANUTS_ID = "recomp.peanuts-native"
const val PEANUTS_FILES = "RomM setup"
const val PEANUTS_BUILD = "Build in Peanuts"
const val PEANUTS_RETURN = "Build or play in Peanuts"

/** Keep setup steps in the same numbered layout as other first-play guides. */
fun peanutsBuildGuide(
    game: String, updates: String, folder: String?, firstSetup: Boolean, downloaded: Boolean,
    opened: Boolean, optionsButton: String, romm: Boolean = false, retryKeys: Boolean = false,
): String {
    val steps = buildList {
        if (opened && retryKeys) add("Still seeing “Choose firmware”? Update your files in RomM, then choose “Keys from RomM” again.")
        else if (romm && opened) add("To finish setup, open Peanuts or get keys and firmware from RomM.")
        else if (romm) add("Select “Keys from RomM” for keys and firmware, or “Open Peanuts” to use your own files.")
        else if (firstSetup) add("Allow All files access and add your prod.keys and firmware.")
        if (opened && !romm) add("To finish setup or rebuild, choose Open Peanuts.")
        add(if (folder != null) peanutsFolderStep(folder) else
            "Move your game and update to a folder on the device or SD card, then choose that folder in Peanuts.")
        if (downloaded && folder != null) add("Keep this download. If the update is in a separate folder, add it in Peanuts too.")
        add(if (downloaded) "Select the game and tap Build (5–40 min)."
            else "Select the game, add the matching update if needed, and tap Build (5–40 min).")
        if (!opened) add("Back in Foldcade, press $optionsButton on this game. Choose “$PEANUTS_RETURN”, then “${dialogButtonLabel(DialogButton.AlreadyBuilt)}”.")
    }
    return "$game · Needs game version ${updates.replace(", ", " or ")}\n" +
        steps.mapIndexed { index, step -> "${index + 1}. $step" }.joinToString("\n")
}

/** Peanuts' LibraryWalk includes files two directories below the selected Games folder. */
private val rommGameFolder = Regex("""(.*/romm/servers/[0-9a-fA-F]+/roms)/[0-9]+(?:/f[0-9]+(?:-[0-9]+)*)?""")

fun peanutsFolderStep(folder: String): String {
    val root = rommGameFolder.matchEntire(folder)?.groupValues?.get(1)
    return if (root != null) "For all RomM downloads, add ${peanutsFolderLabel(root)} once under Games."
        else "Choose ${peanutsFolderLabel(folder)} as your game folder."
}

fun peanutsGamesDialog(screen: HostScreen, downloads: String?, optionsButton: String) = DialogState(
    kind = DialogKind.PeanutsGames,
    title = "Games in Peanuts Native",
    body = "Add a folder once, then build each game in Peanuts.\n" +
        "1. In Peanuts, open Settings › Library › Add folder › Games.\n" +
        (if (downloads != null) "2. For RomM, choose ${peanutsFolderLabel(downloads)}. For local games, choose your Switch folder.\n"
         else "2. Choose your Switch folder. For RomM, download a game in Foldcade first.\n") +
        "3. Select a game and tap Build. Don’t delete the game or its update after building.",
    detail = "For keys, firmware and game versions, press $optionsButton on a Switch game in Foldcade and choose Peanuts.",
    buttons = listOf(DialogButton.OpenPeanuts),
    index = 0,
    safeIndex = BACK_CLOSES,
    screen = screen,
)

// Preserve the storage location and the folder to pick without pushing the actions off a handheld screen.
private fun peanutsFolderLabel(folder: String): String =
    if (folder.length <= 120) folder else folder.take(42).substringBeforeLast('/') + "/…/" +
        folder.takeLast(72).substringAfter('/', missingDelimiterValue = "…" + folder.takeLast(70))

private const val PEANUTS_SAVES_MENU = "Settings › Library › Saves folder"
private const val PEANUTS_DEFAULT_PATH = "Internal storage › Peanuts Saves"
private const val PEANUTS_OVERRIDES = "A game’s own folder overrides shared saves. Back up that save before choosing Folders › Save folder › Default."

/** Only the user's explicit confirmation links the prepared folder. Opening the app proves nothing. */
fun peanutsSavesDialog(
    screen: HostScreen,
    beforeLaunch: Boolean,
    linked: String? = null,
    returning: Boolean = false,
    preparedPath: String? = null,
    wrong: Boolean = false,
): DialogState {
    val confirm = returning && preparedPath != null && linked == null && !wrong
    val actions = listOfNotNull(
        DialogButton.OpenPeanuts,
        DialogButton.ChooseSaveFolder,
        DialogButton.UsePeanutsSaves.takeIf { confirm },
        DialogButton.PlayWithoutPeanutsSync.takeIf { beforeLaunch },
    )
    return DialogState(
        kind = DialogKind.PeanutsSaves,
        title = when {
            wrong -> "Choose the shared Saves folder"
            confirm -> "Does Peanuts use this folder?"
            else -> "Shared saves in Peanuts Native"
        },
        body = when {
            wrong -> PEANUTS_WRONG_FOLDER
            linked != null -> "Foldcade uses $linked. Check that Peanuts shows the same path under $PEANUTS_SAVES_MENU."
            confirm -> "In Peanuts, $PEANUTS_SAVES_MENU should show $preparedPath.\n" +
                "If it matches, select “Use Peanuts Saves”. For a different path, select “Choose folder”."
            returning -> "In Foldcade, choose the folder shown in Peanuts under $PEANUTS_SAVES_MENU. " +
                "If it’s missing, use Add folder › Saves in Peanuts first."
            else -> "One folder shares the first Peanuts user’s saves with Eden through RomM.\n" +
                "1. In Peanuts, close any running game and open Settings › Library. If you see Saves folder, use that folder here.\n" +
                "2. Otherwise, select Add folder › Saves and choose $PEANUTS_DEFAULT_PATH. Create it if needed, then return here."
        },
        detail = PEANUTS_OVERRIDES.takeUnless { confirm },
        buttons = actions,
        // Returning from the other app is not evidence that its setting changed.
        index = if (returning || wrong) actions.indexOf(DialogButton.ChooseSaveFolder) else 0,
        safeIndex = BACK_CLOSES,
        holdsLaunch = beforeLaunch,
        screen = screen,
    )
}

const val PEANUTS_SAVE_RECOVERY = "Foldcade couldn’t confirm your last Peanuts save. Open Peanuts, finish saving and close the game. " +
    "Make sure both apps use the same Peanuts Saves folder, then start this game again in Foldcade."

fun peanutsRecoveryDialog(screen: HostScreen) = DialogState(
    kind = DialogKind.PeanutsRecovery,
    title = "Finish syncing your save",
    body = PEANUTS_SAVE_RECOVERY,
    buttons = listOf(DialogButton.OpenPeanuts, DialogButton.NotNow),
    index = 0,
    safeIndex = 1,
    screen = screen,
)

const val PEANUTS_WRONG_FOLDER = "Choose the folder shown in Peanuts under $PEANUTS_SAVES_MENU. " +
    "A single game’s folder or loose files won’t work. If there’s no shared folder, use Add folder › Saves and create Peanuts Saves."

fun peanutsSaveNote(changePlayer: Boolean, linked: Boolean = false, onServer: Boolean = true): String =
    (if (changePlayer) "Playing switches this game to Peanuts. " else "") + when {
        !onServer -> "Saves stay on this device until you link this game to RomM."
        linked -> "The first Peanuts user shares a RomM save with Eden. Use the same game version."
        else -> "Choose “Play built game” to set up save sync with Eden through RomM."
    }

fun peanutsImportGuide(firmware: String): String =
    "Follow setup in Peanuts, or open Settings › Console › Keys. Files are available for up to 20 minutes.\n" +
        "1. Allow All files access if asked. Choose keys, then open the file picker’s sidebar. Scroll to $PEANUTS_FILES and select prod.keys.\n" +
        "2. Choose Firmware › Zip file. Open $PEANUTS_FILES again and select $firmware.\n" +
        "3. Add your game folder in Library, then select the game and tap Build."

const val PEANUTS_KEYS_WARNING = "Your prod.keys may be too old for firmware 23.0.1. Peanuts needs matching files to build the game.\n" +
    "1. In RomM, open Nintendo Switch › Firmware and add matching keys and firmware from your console.\n" +
    "2. Come back to this game and choose “Keys from RomM” again."
