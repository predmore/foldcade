package app.foldcade.language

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

/** A on the release row takes the release: the key matches, nothing holds it, and nothing is under way. */
val PluginCatalogSetting.recompCanInstall: Boolean get() = canInstall && !differentKey && !held && !downloadBlocked

/** The day a held release is offered, as "Dec 5" in this device's zone. */
fun recompReadyDay(millis: Long, style: DateStyle = DateStyle(), zone: ZoneId = ZoneId.systemDefault()): String =
    style.monthDay(Instant.ofEpochMilli(millis).atZone(zone))

/** How long a new release waits before Foldcade offers it, in words. */
private const val HOLD_WORDS = "2 days"

object RecompCopy {
    const val title = "Recomps"
    const val notInstalled = "Not installed"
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
    fun ready(day: String) = "Ready $day"

    /** Under the release row while a release waits out its first two days. */
    fun holdCaption(version: String?, day: String): String =
        "New releases wait $HOLD_WORDS here in case a problem turns up. " +
            (if (version != null) "$version is ready on $day." else "It’s ready on $day.")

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
fun recompAction(catalog: PluginCatalogSetting): PluginAction {
    val check = if (catalog.recompInstalled) ApkPluginCopy.check else ApkPluginCopy.checkAgain
    return when {
        catalog.differentKey -> PluginAction(RecompCopy.replace, RecompCopy.updateBlocked, attention = true)
        catalog.held -> PluginAction(check, RecompCopy.ready(recompReadyDay(catalog.holdUntilMillis!!)))
        catalog.downloadBlocked && !catalog.busy -> PluginAction(ApkPluginCopy.checkAgain, RecompCopy.downloadBlocked, attention = true)
        // Not yet asked: a port isn't offered before its release is read, so A checks first.
        catalog.status == PluginCatalogStatus.Unchecked -> PluginAction(check, null)
        else -> ApkPluginCopy.action(catalog.copy(installed = catalog.recompInstalled))
    }
}

/** Under the release row: why it can't take the release, or what stopped it. */
fun recompActionCaption(catalog: PluginCatalogSetting, setting: RecompSetting?): String? = when {
    catalog.differentKey -> RecompCopy.differentKeyCaption
    catalog.held -> RecompCopy.holdCaption(catalog.latest, recompReadyDay(catalog.holdUntilMillis!!))
    catalog.downloadBlocked && !catalog.busy -> RecompCopy.downloadBlockedCaption(setting?.title ?: "the port")
    else -> ApkPluginCopy.actionCaption(catalog)
}

/**
 * Settings › Recomps: one card per port, installed ones first so the ones in use are nearest,
 * each group A to Z. Status never reorders them, so a card never jumps while it updates.
 */
fun recompRows(model: PickerModel): List<Row> = model.recomps
    .sortedWith(compareBy({ !model.recompRelease(it.packageName).recompInstalled }, { it.title.lowercase() }))
    .map { Row.SettingsTile(SettingsInner.Recomp(it.packageName)) }

/**
 * A port's page: its release first, as a plugin's page leads with its own; then its saves,
 * which every port has; then its update switch while there is a verified copy to update. The
 * switch comes and goes last, so an install finishing never slides a row under the focus.
 */
fun recompPageRows(packageName: String, model: PickerModel): List<Row> {
    if (model.recomp(packageName) == null) return emptyList()
    val catalog = model.recompRelease(packageName)
    return buildList {
        add(Row.RecompRelease(packageName))
        add(Row.RecompSaves(packageName))
        if (catalog.recompInstalled && !catalog.differentKey) add(Row.RecompAutoUpdate(packageName))
    }
}

/** A port's card on Settings › Recomps, in the same frame as a plugin's. */
fun recompListing(packageName: String, model: PickerModel): PluginListing? {
    val setting = model.recomp(packageName) ?: return null
    val catalog = model.recompRelease(packageName)
    val verified = catalog.recompInstalled && catalog.installedSignerMatches == true
    val line = if (catalog.recompInstalled) {
        listOfNotNull(catalog.installedVersion, RecompCopy.autoUpdateLine.takeIf { catalog.autoUpdate && !catalog.differentKey })
            .joinToString(" · ").ifEmpty { null }
    } else RecompCopy.notInstalled
    val action = recompAction(catalog)
    return when {
        catalog.differentKey || (catalog.downloadBlocked && !catalog.busy) ->
            PluginListing(setting.title, line, action.value, attention = true, verified = verified)
        action.fresh -> PluginListing(setting.title, line, ApkPluginCopy.updateAvailable, fresh = true, verified = verified)
        (catalog.busy && (catalog.recompInstalled || catalog.status != PluginCatalogStatus.Checking)) ||
            catalog.status in setOf(PluginCatalogStatus.Failed, PluginCatalogStatus.NeedsPermission) ->
            PluginListing(setting.title, line, action.value ?: action.label, attention = action.attention, verified = verified)
        catalog.held -> PluginListing(setting.title, line, action.value, verified = verified)
        action.healthy -> PluginListing(setting.title, line, action.value, healthy = true, verified = verified)
        else -> PluginListing(setting.title, line, null, verified = verified)
    }
}

/** A port's facts under its rows: the version here, the newest one, its package, and whether its key matches. */
fun recompFacts(packageName: String, model: PickerModel): List<PageFact> {
    if (model.recomp(packageName) == null) return emptyList()
    val catalog = model.recompRelease(packageName)
    return listOfNotNull(
        catalog.installedVersion?.let { PageFact(ApkPluginCopy.version, it) },
        catalog.latest?.takeIf { it != catalog.installedVersion }?.let { PageFact(RecompCopy.latest, it) },
        PageFact(ApkPluginCopy.packageName, packageName),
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
    if (!catalog.recompInstalled) return emptyList()
    return listOfNotNull(
        PageChip(ApkPluginCopy.verified, verified = true).takeIf { catalog.installedSignerMatches == true },
        PageChip(RecompCopy.updateBlocked).takeIf { catalog.installedSignerMatches == false },
    )
}

/** Opening a port's page asks for its latest release, unless a check is under way or just ran. */
fun recompPageCheck(packageName: String, model: PickerModel): Effect? {
    if (model.recomp(packageName) == null) return null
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

/** Where a port's saves live and how to keep them. Open <title> is there while it is installed, to back them up. */
fun recompSavesDialog(setting: RecompSetting, installed: Boolean, screen: HostScreen): DialogState {
    val buttons = listOfNotNull(DialogButton.OpenPlayer.takeIf { installed && setting.openAppForSaves }, DialogButton.Ok)
    return DialogState(
        kind = DialogKind.RecompSaves,
        title = RecompCopy.savesTitle(setting.title),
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

/** Ports to a line on Settings › Recomps' grid, while the ports have a screen of their own. */
const val RECOMP_GRID_COLUMNS = 2

/**
 * Settings › Recomps once its ports are entered. With both screens Foldcade's, the page then
 * splits: the focused port's showcase where Settings was, the ports and their controls on the
 * other screen. On the categories it is Settings as ever.
 */
fun recompPageEntered(page: SettingsPage, model: PickerModel): Boolean =
    page.onRows && settingsCategories(model).getOrNull(page.category) == SettingsCategory.Recomps

/**
 * The D-pad on the ports' grid, [RECOMP_GRID_COLUMNS] to a line. It stops at the grid's edges,
 * since Settings' categories aren't beside it; B goes back to them. Null for any other key.
 */
fun recompGridStep(count: Int, index: Int, meaning: Meaning): Int? {
    if (count <= 0) return null
    val columns = RECOMP_GRID_COLUMNS
    val at = index.coerceIn(0, count - 1)
    val column = at % columns
    return when (meaning) {
        Meaning.MoveLeft -> if (column > 0) at - 1 else at
        Meaning.MoveRight -> if (column < columns - 1 && at + 1 < count) at + 1 else at
        Meaning.MoveUp -> if (at >= columns) at - columns else at
        Meaning.MoveDown -> when {
            at + columns < count -> at + columns
            // A short last line: down from over its gap lands on its last port.
            at / columns < (count - 1) / columns -> count - 1
            else -> at
        }
        else -> null
    }
}
