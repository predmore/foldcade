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
 * The newest release is still in its first two days, so it isn't offered yet. Never said of a
 * release that is already installed: up to date is up to date, however new the release.
 */
val PluginCatalogSetting.held: Boolean get() = holdUntilMillis != null && !busy && !arriving &&
    status in setOf(PluginCatalogStatus.Ready, PluginCatalogStatus.UpdateAvailable, PluginCatalogStatus.NotPublished, PluginCatalogStatus.Unchecked)

/** Keep the held release presentation while a check refreshes its answer. */
val PluginCatalogSetting.showReleaseHold: Boolean get() =
    held || status == PluginCatalogStatus.Checking && holdUntilMillis != null

/** A on the release row takes the release: the key matches, nothing holds it, and nothing is under way. */
val PluginCatalogSetting.recompCanInstall: Boolean get() = canInstall && !differentKey && !held && !downloadBlocked

/** The day a held release is offered, as "Dec 5" in this device's zone. */
fun recompReadyDay(millis: Long, style: DateStyle = DateStyle(), zone: ZoneId = ZoneId.systemDefault()): String =
    style.monthDay(Instant.ofEpochMilli(millis).atZone(zone))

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

    /** A held release's value: when it will be offered. */
    fun ready(time: String?) = "Ready ${time ?: "now"}"

    /** Under the release row while a release waits out its first two days. */
    fun holdCaption(version: String?, day: String?): String =
        "New releases wait $HOLD_WORDS here in case a problem turns up. " + when {
            day == null -> "Check for the latest release."
            version != null -> "$version is ready on $day."
            else -> "It’s ready on $day."
        }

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
fun recompActionCaption(catalog: PluginCatalogSetting, setting: RecompSetting?): String? = when {
    catalog.differentKey -> RecompCopy.differentKeyCaption
    catalog.status == PluginCatalogStatus.Unavailable -> "Couldn’t reach the project’s releases. Try again later."
    catalog.showReleaseHold -> {
        val deadline = catalog.holdUntilMillis!!
        RecompCopy.holdCaption(catalog.latest, recompReadyDay(deadline).takeIf { deadline > System.currentTimeMillis() })
    }
    catalog.downloadBlocked && !catalog.busy -> RecompCopy.downloadBlockedCaption(setting?.title ?: "the port")
    else -> ApkPluginCopy.actionCaption(catalog)
}

private val recompSystems = listOf(
    "Game Boy / Color / Advance", "Nintendo DS", "Nintendo 64", "SNES / Genesis",
    "GameCube / Wii", "Switch / Wii U", "Xbox 360 / PS2",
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
            catalog.status in setOf(PluginCatalogStatus.Failed, PluginCatalogStatus.NeedsPermission, PluginCatalogStatus.ChecksPaused) ->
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
        catalog.latest?.takeIf { it != catalog.installedVersion }?.let { PageFact(RecompCopy.latest, it) },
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
        "peanuts-native" -> "Add your own prod.keys, firmware dump and NSP/XCI game folder."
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
