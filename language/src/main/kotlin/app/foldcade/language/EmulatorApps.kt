package app.foldcade.language

/**
 * One emulator from Foldcade's emulator catalog: what Settings › Emulators lists under Get
 * emulators. Foldcade installs and updates it from its releases, as it does a recomp port, unless
 * [linkOutUrl] is set: then Get it opens that page, and the emulator's own store or site updates it.
 *
 * An installable emulator's release, installed version and signer are its [PluginCatalogSetting],
 * read with [emulatorRelease]. A linked one's install state is here, since no catalog reads it.
 */
data class EmulatorAppSetting(
    val packageName: String,
    val title: String,
    /** What its card and page call it, where [title] is too long. */
    val shortTitle: String = title,
    /** The systems it plays, in a few words, such as "PlayStation 2". Empty says nothing. */
    val systems: String = "",
    /** Where Get it goes for an emulator Foldcade doesn't install. Null for one it installs. */
    val linkOutUrl: String? = null,
    /** GitHub `owner/name` its releases come from, for its facts. Empty names its package instead. */
    val repository: String = "",
    /** Publisher download host for releases that are hosted outside GitHub. */
    val downloadHost: String? = null,
    /** A linked emulator is on this device, under any of its packages. Unused for an installable one. */
    val installed: Boolean = false,
    /** A linked emulator's version here. Unused for an installable one. */
    val installedVersion: String? = null,
    val unavailableReason: String? = null,
    val storeListingAvailable: Boolean = false,
) {
    val linked: Boolean get() = linkOutUrl != null
    val storeListingUnavailable: Boolean
        get() = !storeListingAvailable && linkOutUrl?.let(::marketLink) != null
}

/** The catalog emulator behind [packageName], or null for anything else. */
fun PickerModel.emulatorApp(packageName: String): EmulatorAppSetting? = emulatorApps.firstOrNull { it.packageName == packageName }

/** Its release state. Before the host has said anything, it reads as unchecked and not installed. */
fun PickerModel.emulatorRelease(packageName: String): PluginCatalogSetting =
    pluginCatalogs[packageName] ?: PluginCatalogSetting()

/** On this device, from Foldcade or anywhere else. */
fun PickerModel.emulatorInstalled(packageName: String): Boolean {
    val app = emulatorApp(packageName) ?: return false
    return if (app.linked) app.installed else emulatorRelease(packageName).recompInstalled
}

/** The version on this device, if it is there. */
fun PickerModel.emulatorVersion(packageName: String): String? {
    val app = emulatorApp(packageName) ?: return null
    return if (app.linked) app.installedVersion?.takeIf { app.installed } else emulatorRelease(packageName).installedVersion
}

object EmulatorAppCopy {
    /** The heading over the catalog's cards on Settings › Emulators. */
    const val heading = "Get emulators"
    /** A linked emulator's one action, installed or not: its store or site has it, and its updates. */
    const val getIt = "Get it"
    const val notInstalled = "Not installed"
    const val installed = "Installed"
    const val otherSource = "Other source"
    const val replace = "Replace"
    const val uninstall = "Uninstall"
    const val publisher = "Publisher"
    const val getItFrom = "Get it from"
    const val googlePlay = "Google Play"
    const val appStore = "App store"
    const val storeNeeded = "Store needed"
    const val projectPage = "Project page"

    /** "3/12 installed", beside the heading, as each recomp system's is. */
    fun installedCount(installed: Int, total: Int) = "$installed/$total installed"

    /** A held release's value: the day Foldcade offers it. */
    fun heldUntil(day: String) = "Held until $day"

    fun linkedCaption(playStore: Boolean, installed: Boolean): String = when {
        playStore && installed -> "Opens the store listing for updates."
        playStore -> "Opens the store listing."
        installed -> "Opens the project’s page for updates."
        else -> "Opens the project’s page in your browser."
    }

    const val otherSourceCaption = "Installed from another source, so Foldcade can’t update it."

    fun replaceTitle(title: String) = "Replace $title?"

    /**
     * Replacing a copy from another source means Android uninstalls it first, and that erases what
     * the emulator keeps inside itself. The loss comes first, then backing up, then the one way on:
     * Android's own uninstall, which asks again. Foldcade never removes it by itself.
     */
    fun replaceBody(title: String): String = listOf(
        "Android has to uninstall this copy of $title before Foldcade can install its own. Uninstalling may erase saves, save states, and settings stored in the app.",
        "Back up first. Choose Uninstall to open Android’s confirmation. Press Down, Right, then A for OK, or B to cancel.",
    ).joinToString("\n\n")
}

/** Where a linked emulator's page is, in a word: Google Play, or the site's name. */
fun emulatorStoreName(url: String): String {
    val host = url.substringAfter("://", "").substringBefore('/').substringBefore('?').lowercase().removePrefix("www.")
    return when {
        host == "play.google.com" -> EmulatorAppCopy.googlePlay
        host.isNotEmpty() -> host
        else -> url
    }
}

/**
 * A Google Play link as the store app opens it, `market://details?id=…`, or null for any other
 * page.
 */
fun marketLink(url: String): String? {
    val host = url.substringAfter("://", "").substringBefore('/').lowercase()
    if (host != "play.google.com") return null
    val id = url.substringAfter("?", "").split('&').firstOrNull { it.startsWith("id=") }?.removePrefix("id=")
        ?.takeIf { it.isNotBlank() } ?: return null
    return "market://details?id=$id"
}

/** The release row: what A does, and the state on its right. */
fun emulatorAction(app: EmulatorAppSetting, catalog: PluginCatalogSetting, style: DateStyle = DateStyle()): PluginAction {
    app.linkOutUrl?.let { url ->
        return PluginAction(EmulatorAppCopy.getIt,
            if (marketLink(url) != null) EmulatorAppCopy.appStore else EmulatorAppCopy.projectPage)
    }
    val check = if (catalog.recompInstalled) ApkPluginCopy.check else ApkPluginCopy.checkAgain
    return when {
        catalog.differentKey -> PluginAction(EmulatorAppCopy.replace, null, attention = true)
        catalog.held -> {
            val time = releaseHoldTime(catalog.holdUntilMillis!!, style)
            PluginAction(check, time?.let(EmulatorAppCopy::heldUntil) ?: RecompCopy.ready(null))
        }
        catalog.downloadBlocked && !catalog.busy -> PluginAction(ApkPluginCopy.checkAgain, RecompCopy.downloadBlocked, attention = true)
        // Not yet asked: nothing is offered before its release is read, so A checks first.
        catalog.status == PluginCatalogStatus.Unchecked -> PluginAction(check, null)
        catalog.recompInstalled && !catalog.releaseVersionKnown && catalog.status == PluginCatalogStatus.Ready -> PluginAction(check, null)
        else -> ApkPluginCopy.action(catalog.copy(installed = catalog.recompInstalled)).let { action ->
            when {
                catalog.asking != null -> action.copy(value = if (catalog.asking == HostScreen.Top) "Confirm on top screen" else "Confirm on bottom screen")
                action.label == ApkPluginCopy.install && catalog.latest != null -> action.copy(value = "Version ${catalog.latest}")
                else -> action
            }
        }
    }
}

/** Under the release row: where a linked one comes from, why A can't take the release, or what stopped it. */
fun emulatorActionCaption(
    app: EmulatorAppSetting,
    catalog: PluginCatalogSetting,
    style: DateStyle = DateStyle(),
    now: Long = System.currentTimeMillis(),
): String? {
    app.linkOutUrl?.let { return EmulatorAppCopy.linkedCaption(marketLink(it) != null, app.installed) }
    return when {
        catalog.differentKey -> EmulatorAppCopy.otherSourceCaption
        catalog.status == PluginCatalogStatus.Unavailable -> "Couldn’t reach its releases. Try again later."
        catalog.showReleaseHold -> releaseHoldCaption(catalog, style, now)
        catalog.downloadBlocked && !catalog.busy ->
            joinCaptions(RecompCopy.downloadBlockedCaption(app.shortTitle), newerReleaseNote(catalog, style, now))
        else -> joinCaptions(ApkPluginCopy.actionCaption(catalog), newerReleaseNote(catalog, style, now))
    }
}

/** The catalog's cards on Settings › Emulators, A to Z, so an install never moves one. */
fun emulatorAppRows(model: PickerModel): List<Row> = model.emulatorApps
    .sortedBy { it.shortTitle.lowercase() }
    .map { Row.SettingsTile(SettingsInner.EmulatorApp(it.packageName)) }

/**
 * An emulator's page: its release first, as a plugin's page leads with its own, then its update
 * switch while there is a verified copy Foldcade updates. The switch comes last, so an install
 * finishing never slides a row under the focus.
 */
fun emulatorAppPageRows(packageName: String, model: PickerModel): List<Row> {
    val app = model.emulatorApp(packageName) ?: return emptyList()
    if (app.unavailableReason != null || app.storeListingUnavailable) return emptyList()
    val catalog = model.emulatorRelease(packageName)
    return buildList {
        add(Row.EmulatorRelease(packageName))
        if (!app.linked && catalog.recompInstalled && !catalog.differentKey) add(Row.EmulatorAutoUpdate(packageName))
    }
}

/** An emulator's card under Get emulators, in the same frame as a plugin's. */
fun emulatorAppListing(packageName: String, model: PickerModel, style: DateStyle): PluginListing? {
    val app = model.emulatorApp(packageName) ?: return null
    val name = app.shortTitle
    if (app.unavailableReason != null) return PluginListing(name, "Unavailable", null)
    val waiting = app.systems.ifBlank { EmulatorAppCopy.notInstalled }
    if (app.linked) {
        val line = if (app.installed) app.installedVersion ?: EmulatorAppCopy.installed else waiting
        val status = when {
            app.installed -> null
            app.storeListingUnavailable -> EmulatorAppCopy.storeNeeded
            else -> EmulatorAppCopy.getIt
        }
        return PluginListing(name, line, status)
    }
    val catalog = model.emulatorRelease(packageName)
    val verified = catalog.recompInstalled && catalog.installedSignerMatches == true
    val line = if (catalog.recompInstalled) {
        catalog.installedVersion ?: EmulatorAppCopy.installed
    } else waiting
    val action = emulatorAction(app, catalog, style)
    return when {
        catalog.differentKey -> PluginListing(name, line, EmulatorAppCopy.otherSource, attention = true)
        catalog.downloadBlocked && !catalog.busy ->
            PluginListing(name, line, action.value, attention = true, verified = verified)
        action.fresh -> PluginListing(name, line, ApkPluginCopy.updateAvailable, fresh = true, verified = verified)
        (catalog.busy && (catalog.recompInstalled || catalog.status != PluginCatalogStatus.Checking)) ||
            catalog.status in setOf(PluginCatalogStatus.Failed, PluginCatalogStatus.NeedsPermission) ->
            PluginListing(name, line, action.value ?: action.label, attention = action.attention, verified = verified)
        catalog.held -> PluginListing(name, line, action.value, verified = verified)
        action.healthy -> PluginListing(name, line, action.value, healthy = !verified, verified = verified)
        // A release it can take now: the card offers it, as a plugin's catalog card does.
        !catalog.recompInstalled && catalog.recompCanInstall && catalog.status != PluginCatalogStatus.Unchecked ->
            PluginListing(name, line, ApkPluginCopy.install, offer = true)
        catalog.status == PluginCatalogStatus.Unchecked -> PluginListing(name, line, "Check for release".takeUnless { verified }, verified = verified)
        catalog.status in setOf(PluginCatalogStatus.Checking, PluginCatalogStatus.NotPublished, PluginCatalogStatus.Unavailable) ->
            PluginListing(name, line, action.value, attention = action.attention, verified = verified)
        else -> PluginListing(name, line, null, verified = verified)
    }
}

/** An emulator's facts under its rows: the version here, the newest one, where it comes from, and whether its key matches. */
fun emulatorAppFacts(packageName: String, model: PickerModel): List<PageFact> {
    val app = model.emulatorApp(packageName) ?: return emptyList()
    app.linkOutUrl?.let { url ->
        return listOfNotNull(
            app.installedVersion?.takeIf { app.installed }?.let { PageFact(ApkPluginCopy.version, it) },
            if (app.storeListingUnavailable) {
                PageFact(
                    "No compatible store",
                    "Look up this package in another store.",
                    wrap = true,
                )
            } else {
                PageFact(EmulatorAppCopy.getItFrom, if (marketLink(url) != null) EmulatorAppCopy.appStore else emulatorStoreName(url))
            },
            PageFact(ApkPluginCopy.packageName, packageName, wrap = app.storeListingUnavailable),
        )
    }
    val catalog = model.emulatorRelease(packageName)
    return listOfNotNull(
        catalog.installedVersion?.let { PageFact(ApkPluginCopy.version, it) },
        catalog.latest?.takeIf { it != catalog.installedVersion }?.let { PageFact(RecompCopy.latest, it) },
        app.repository.takeIf(String::isNotBlank)?.let { PageFact(EmulatorAppCopy.publisher, "$it releases", wrap = true) }
            ?: app.downloadHost?.let { PageFact(EmulatorAppCopy.publisher, it) }
            ?: PageFact(ApkPluginCopy.packageName, packageName),
        when {
            !catalog.recompInstalled -> null
            catalog.installedSignerMatches == true -> PageFact(ApkPluginCopy.signer, ApkPluginCopy.verified, verified = true)
            else -> null
        },
    )
}

/** Beside its page title: Verified for a copy signed as the catalog pins, Other source for one that isn't. */
fun emulatorAppChips(packageName: String, model: PickerModel): List<PageChip> {
    if (model.emulatorApp(packageName)?.linked != false) return emptyList()
    val catalog = model.emulatorRelease(packageName)
    return listOfNotNull(
        PageChip(ApkPluginCopy.verified, verified = true).takeIf { catalog.recompInstalled && catalog.installedSignerMatches == true },
        PageChip(EmulatorAppCopy.otherSource).takeIf { catalog.differentKey },
    )
}

/** Opening an installable emulator's page asks for its latest release, unless a check is under way or just ran. */
fun emulatorAppPageCheck(packageName: String, model: PickerModel): Effect? {
    val app = model.emulatorApp(packageName) ?: return null
    if (app.linked || app.unavailableReason != null) return null
    val catalog = model.emulatorRelease(packageName)
    if (catalog.busy || catalog.arriving) return null
    return Effect.CheckPluginRelease(packageName, onlyIfStale = true)
}

/**
 * Replacing a copy from another source: what uninstalling erases and to back up first, then
 * Android's own uninstall, which asks again. It opens on Not now, which Back presses too.
 */
fun emulatorReplaceDialog(app: EmulatorAppSetting, screen: HostScreen): DialogState {
    val buttons = listOf(DialogButton.Uninstall, DialogButton.NotNow)
    return DialogState(
        kind = DialogKind.EmulatorReplace,
        title = EmulatorAppCopy.replaceTitle(app.shortTitle),
        body = EmulatorAppCopy.replaceBody(app.shortTitle),
        buttons = buttons,
        index = buttons.lastIndex,
        safeIndex = buttons.lastIndex,
        screen = screen,
        subject = app.packageName,
    )
}

/** What a button on the replace dialog does. Only Uninstall does anything: it opens Android's uninstall. */
fun emulatorReplaceEffect(dialog: DialogState, choice: DialogButton, model: PickerModel): Effect? {
    val packageName = dialog.subject?.takeIf { model.emulatorApp(it) != null } ?: return null
    return if (choice == DialogButton.Uninstall) Effect.UninstallApp(packageName) else null
}

/** A on an emulator's release row. */
fun activateEmulatorRelease(packageName: String, model: PickerModel, screen: HostScreen): Pair<PickerModel, Effect?> {
    val app = model.emulatorApp(packageName) ?: return model to null
    if (app.unavailableReason != null || app.storeListingUnavailable) return model to null
    if (app.linked) return model to Effect.OpenEmulatorLink(packageName)
    val catalog = model.emulatorRelease(packageName)
    return when {
        catalog.differentKey -> model.copy(dialog = emulatorReplaceDialog(app, screen)) to null
        catalog.busy || catalog.arriving -> model to null
        catalog.recompInstalled && !catalog.releaseVersionKnown && catalog.status == PluginCatalogStatus.Ready ->
            model to Effect.CheckPluginRelease(packageName)
        catalog.recompCanInstall && catalog.status != PluginCatalogStatus.Unchecked -> model to Effect.InstallPlugin(packageName)
        else -> model to Effect.CheckPluginRelease(packageName)
    }
}

/** A on an emulator's update switch flips it here at once; the host stores it and its next state replaces this one. */
fun toggleEmulatorAutoUpdate(packageName: String, model: PickerModel): Pair<PickerModel, Effect?> {
    val catalog = model.emulatorRelease(packageName)
    val on = !catalog.autoUpdate
    return model.copy(pluginCatalogs = model.pluginCatalogs + (packageName to catalog.copy(autoUpdate = on))) to
        Effect.SetEmulatorAutoUpdate(packageName, on)
}
