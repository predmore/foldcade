package app.foldcade.language

/** How a linked emulator can be had outside Foldcade, which shapes what its row says. */
enum class EmulatorAvailability {
    /** Its link is the way to get it, a store listing or a project page. */
    Listed,
    /** Its developer publishes the APK on their own page and asks other apps to link there, not download it. */
    DeveloperPage,
    /** Its developer publishes the Android app only on Google Play. */
    PlayOnly,
}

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
    /**
     * A linked emulator is on this device, under any of its packages. For an installable one, another build
     * of it is, under one of its other packages, such as a paid edition Foldcade doesn't install.
     */
    val installed: Boolean = false,
    /** That copy's version. */
    val installedVersion: String? = null,
    /** For an installable one, the other package that is here, when it is. */
    val installedPackage: String? = null,
    val unavailableReason: String? = null,
    val storeListingAvailable: Boolean = false,
    val availability: EmulatorAvailability = EmulatorAvailability.Listed,
    /** The developer's own site, opened instead of a store listing no app here can open. */
    val siteUrl: String? = null,
    /** Sold, not free, on its store. */
    val paid: Boolean = false,
    /** A catalog emulator Foldcade installs that plays the same games, offered where this one can't be had. */
    val alternativePackage: String? = null,
    /** Foldcade installs F-Droid's build of it, which F-Droid signs, not its developer. */
    val fdroidBuild: Boolean = false,
    /** Its download is larger than most, so its size is shown before it starts. */
    val largeDownload: Boolean = false,
    /** Many of its system's games don't run yet: its page and card say so. */
    val experimental: Boolean = false,
    /** Its games need the player's own keys and firmware: its page says so, and that Foldcade has none. */
    val needsOwnKeys: Boolean = false,
    /** The only games it plays, each chosen for it under Open with, never their default: its page says so. */
    val playsOnly: String? = null,
    /**
     * Its releases are signed with a key anyone can use, such as a public debug key. A matching signer then
     * only keeps updates in one line of builds, so it is never shown as Verified.
     */
    val publicSigner: Boolean = false,
    /** Every release it has is a beta, which the catalog allows for it alone: its page says so. */
    val beta: Boolean = false,
) {
    val linked: Boolean get() = linkOutUrl != null
    val storeListingUnavailable: Boolean
        get() = !storeListingAvailable && linkOutUrl?.let(::marketLink) != null

    /** Where A on its row goes: the store listing, or with no store here, the developer's site. Null when neither. */
    val linkTarget: String? get() = if (storeListingUnavailable) siteUrl else linkOutUrl
}

/** The catalog emulator behind [packageName], or null for anything else. */
fun PickerModel.emulatorApp(packageName: String): EmulatorAppSetting? = emulatorApps.firstOrNull { it.packageName == packageName }

/** Its release state. Before the host has said anything, it reads as unchecked and not installed. */
fun PickerModel.emulatorRelease(packageName: String): PluginCatalogSetting =
    pluginCatalogs[packageName] ?: PluginCatalogSetting()

/** On this device, from Foldcade or anywhere else. */
fun PickerModel.emulatorInstalled(packageName: String): Boolean {
    val app = emulatorApp(packageName) ?: return false
    return app.installed || emulatorRelease(packageName).recompInstalled
}

/** The version on this device, if it is there. */
fun PickerModel.emulatorVersion(packageName: String): String? {
    val app = emulatorApp(packageName) ?: return null
    if (app.linked) return app.installedVersion?.takeIf { app.installed }
    return emulatorRelease(packageName).installedVersion ?: app.installedVersion?.takeIf { app.installed }
}

object EmulatorAppCopy {
    /** The heading over the catalog's cards on Settings › Emulators. */
    const val heading = "Get emulators"
    /** A linked emulator's one action, installed or not: its store or site has it, and its updates. */
    const val getIt = "Get it"
    const val notInstalled = "Not installed"
    /** Under an experimental emulator's page title, beside its Experimental chip, so it says what that means. */
    fun experimental(systems: String) = "Many $systems games don’t run yet."
    /** Under the release row of one whose games need the console's own files. */
    const val ownKeys = "Needs your own keys and firmware, dumped from your console. Foldcade doesn’t provide them."
    /**
     * Under the release row of one that plays only [what], each game chosen for it, never by default. Short: it
     * shares three lines with a release hold's note beside the version.
     */
    fun playsOnly(what: String) = "Plays only $what, chosen under Open with."
    /** The signer fact of one signed with a key anyone can use: a match proves nothing, so no tick. */
    const val publicKey = "Public key · unverified"
    /** The same, for an emulator whose every release is a beta: [name] says which. */
    fun experimentalBeta(systems: String, name: String) = "${experimental(systems)} $name is in beta."
    const val installed = "Installed"
    const val otherSource = "Other source"
    const val replace = "Replace"
    const val uninstall = "Uninstall"
    const val publisher = "Publisher"
    const val getItFrom = "Get it from"
    const val googlePlay = "Google Play"
    const val appStore = "App store"
    const val projectPage = "Project page"
    /** A linked emulator's state when its only Android release is on Google Play and this device has no store. */
    const val googlePlayOnly = "Google Play only"
    const val visitSite = "Visit site"
    const val developerPage = "Developer’s page"
    const val developerSite = "Developer site"
    const val price = "Price"
    const val paid = "Paid"
    const val fdroid = "F-Droid"
    /** Under its title when another edition is here and Foldcade's isn't: why there's nothing to install. */
    fun otherEdition(title: String) = "Another edition of $title is installed. Foldcade won’t add a second copy or update this one."

    /** A Play-only emulator on a device with no store: why it can't be had or updated here, then what A does. */
    fun playOnlyCaption(paid: Boolean, site: Boolean, installed: Boolean = false): String = listOfNotNull(
        when {
            installed -> "Updates come only from Google Play, which this device doesn’t have."
            paid -> "Sold only on Google Play, which this device doesn’t have."
            else -> "Only on Google Play, which this device doesn’t have."
        },
        "Opens the developer’s site.".takeIf { site },
    ).joinToString(" ")

    /** A developer who asks apps to link to their download page, not to download the APK for the player. */
    fun developerPageCaption(installed: Boolean): String =
        if (installed) "Opens the developer’s download page for updates."
        else "Its developer asks that you download it from their page. Opens that page in your browser."

    /** The row that leads to an emulator Foldcade installs, from one it can't. */
    fun getInstead(title: String) = "Get $title instead"

    /** Under it: what the other one is, led by why this one can't be had when no other row says so. */
    fun insteadCaption(title: String, other: String, reason: Boolean) = listOfNotNull(
        "$title is only on Google Play, which this device doesn’t have.".takeIf { reason },
        "$other plays the same games, and Foldcade installs and updates it.",
    ).joinToString(" ")

    /** Before a large download starts: its size, so a player on a slow or capped connection can wait. */
    fun largeDownload(size: String) = "Large download: $size."
    const val waitingForWifi = "Downloads by itself on Wi-Fi."
    const val fdroidCaption = "F-Droid’s build, signed by F-Droid, not the developer."

    /** "3/12 installed", beside the heading, as each recomp system's is. */
    fun installedCount(installed: Int, total: Int) = "$installed/$total installed"

    /**
     * A held release's value: when Foldcade offers it. An installed copy says an update is coming;
     * with nothing installed yet, it's the first copy, so it says when that's available.
     */
    fun heldUntil(day: String, installed: Boolean = true) = if (installed) "Update coming $day" else "Available $day"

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
        return when {
            app.storeListingUnavailable -> PluginAction(EmulatorAppCopy.visitSite, EmulatorAppCopy.googlePlayOnly)
            app.availability == EmulatorAvailability.DeveloperPage -> PluginAction(EmulatorAppCopy.getIt, EmulatorAppCopy.developerPage)
            else -> PluginAction(EmulatorAppCopy.getIt,
                if (marketLink(url) != null) EmulatorAppCopy.appStore else EmulatorAppCopy.projectPage)
        }
    }
    val check = if (catalog.recompInstalled) ApkPluginCopy.check else ApkPluginCopy.checkAgain
    return when {
        catalog.differentKey -> PluginAction(EmulatorAppCopy.replace, null, attention = true)
        catalog.held -> {
            val time = releaseHoldTime(catalog.holdUntilMillis!!, style)
            PluginAction(check, RecompCopy.ready(time, catalog.recompInstalled))
        }
        catalog.downloadBlocked && !catalog.busy -> PluginAction(ApkPluginCopy.checkAgain, RecompCopy.downloadBlocked, attention = true)
        // Not yet asked: nothing is offered before its release is read, so A checks first.
        catalog.status == PluginCatalogStatus.Unchecked -> PluginAction(check, null)
        // A large release whose version only its download says: A downloads it, its size shown first, rather than a Check
        // that would download it anyway. Its tag already differs from the copy here, or it would read as current.
        largeUpdateOffered(app, catalog) -> PluginAction(ApkPluginCopy.update, "Version ${catalog.latest}", fresh = true)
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
    app.linkOutUrl?.let {
        return when {
            app.storeListingUnavailable -> EmulatorAppCopy.playOnlyCaption(app.paid, app.siteUrl != null, app.installed)
            app.availability == EmulatorAvailability.DeveloperPage -> EmulatorAppCopy.developerPageCaption(app.installed)
            else -> EmulatorAppCopy.linkedCaption(marketLink(it) != null, app.installed)
        }
    }
    return when {
        catalog.differentKey -> EmulatorAppCopy.otherSourceCaption
        catalog.status == PluginCatalogStatus.Unavailable -> "Couldn’t reach its releases. Try again later."
        catalog.showReleaseHold -> releaseHoldCaption(catalog, style, now, app.shortTitle)
        catalog.downloadBlocked && !catalog.busy ->
            joinCaptions(RecompCopy.downloadBlockedCaption(app.shortTitle), newerReleaseNote(catalog, style, now))
        else -> listOfNotNull(
            ApkPluginCopy.actionCaption(catalog),
            // What it is and how big, only while A would take it: once installed, the facts say so.
            EmulatorAppCopy.fdroidCaption.takeIf { app.fdroidBuild && offersRelease(app, catalog) && !catalog.recompInstalled },
            catalog.downloadBytes?.takeIf { app.largeDownload && it > 0 && offersRelease(app, catalog) }
                ?.let { EmulatorAppCopy.largeDownload(formatDownloadSize(it)) },
            EmulatorAppCopy.waitingForWifi.takeIf { app.largeDownload && catalog.waitingForWifi && offersRelease(app, catalog) },
            newerReleaseNote(catalog, style, now),
            // What it needs that no install brings, while Install is what A does: once installed, the player's own note says it.
            EmulatorAppCopy.ownKeys.takeIf { app.needsOwnKeys && !catalog.recompInstalled && !catalog.busy },
            app.playsOnly?.takeIf { !catalog.recompInstalled && !catalog.busy }?.let(EmulatorAppCopy::playsOnly),
        ).joinToString(" ").ifEmpty { null }
    }
}

/**
 * Another build of an installable emulator is here, such as a paid edition, and Foldcade's isn't. Its page then
 * shows only its facts: offering the free build would put a second copy of the same emulator on the device.
 */
fun EmulatorAppSetting.otherBuildOnly(model: PickerModel): Boolean =
    !linked && installed && !model.emulatorRelease(packageName).recompInstalled

/** A would download its release now: an install, or an update to a newer one. */
private fun offersRelease(app: EmulatorAppSetting, catalog: PluginCatalogSetting): Boolean = catalog.recompCanInstall &&
    (catalog.status == PluginCatalogStatus.UpdateAvailable || catalog.status == PluginCatalogStatus.Ready && !catalog.recompInstalled ||
        largeUpdateOffered(app, catalog))

/** See [emulatorAction]: an installed large app whose release's version is unknown until downloaded. */
private fun largeUpdateOffered(app: EmulatorAppSetting, catalog: PluginCatalogSetting): Boolean =
    app.largeDownload && catalog.recompInstalled && !catalog.releaseVersionKnown && catalog.latest != null &&
        catalog.status == PluginCatalogStatus.Ready && catalog.recompCanInstall

/** The emulator Foldcade installs in place of [app], when [app] can't be had here and isn't on this device. */
fun PickerModel.emulatorAlternative(app: EmulatorAppSetting): EmulatorAppSetting? {
    if (!app.storeListingUnavailable || app.installed) return null
    return app.alternativePackage?.let(::emulatorApp)?.takeIf { !it.linked && it.unavailableReason == null }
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
    if (app.unavailableReason != null || app.otherBuildOnly(model)) return emptyList()
    val catalog = model.emulatorRelease(packageName)
    return buildList {
        // A linked one with nowhere to send the player has no release row, only its facts and any way to another.
        // Where this one can't be had, the one Foldcade installs leads, so A takes the player somewhere useful.
        if (model.emulatorAlternative(app) != null) add(Row.EmulatorAlternative(packageName))
        if (!app.linked || app.linkTarget != null) add(Row.EmulatorRelease(packageName))
        if (!app.linked && catalog.recompInstalled && !catalog.differentKey) add(Row.EmulatorAutoUpdate(packageName))
        if (packageName in model.cheevosPackages()) add(Row.CheevosEmulator(packageName))
        if (catalog.recompInstalled) for (fix in model.device.launchFixes(packageName)) {
            val status = model.fixStatuses[fix.id]
            // One still waiting for the emulator to close says so, rather than leaving the switch above to imply it.
            if (status?.restore == true || status?.phase == FixPhase.Restored || LaunchFixCopy.waiting(fix, status))
                add(Row.SaveSetting(packageName, fix))
        }
    }
}

/** An emulator's card under Get emulators, in the same frame as a plugin's. */
fun emulatorAppListing(packageName: String, model: PickerModel, style: DateStyle): PluginListing? {
    val app = model.emulatorApp(packageName) ?: return null
    val name = app.shortTitle
    if (app.unavailableReason != null) return PluginListing(name, "Unavailable", null)
    // An experimental one says so on its card, installed or not.
    fun marked(line: String) = if (app.experimental) "$line · ${RecompCopy.experimental}" else line
    val waiting = marked(app.systems.ifBlank { EmulatorAppCopy.notInstalled })
    if (app.linked) {
        val line = if (app.installed) app.installedVersion ?: EmulatorAppCopy.installed else waiting
        val status = when {
            app.installed -> null
            app.storeListingUnavailable -> EmulatorAppCopy.googlePlayOnly
            else -> EmulatorAppCopy.getIt
        }
        return PluginListing(name, line, status)
    }
    val catalog = model.emulatorRelease(packageName)
    // Another build of it is here and Foldcade's isn't: the card says so rather than offering a second copy.
    if (!catalog.recompInstalled && app.installed) {
        return PluginListing(name, app.installedVersion ?: EmulatorAppCopy.installed, EmulatorAppCopy.installed)
    }
    val verified = catalog.recompInstalled && catalog.installedSignerMatches == true && !app.publicSigner
    val line = if (catalog.recompInstalled) {
        marked(catalog.installedVersion ?: EmulatorAppCopy.installed)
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
            PageFact(ApkPluginCopy.version, app.installedVersion ?: EmulatorAppCopy.installed).takeIf { app.installed },
            when {
                app.storeListingUnavailable -> PageFact(EmulatorAppCopy.getItFrom, EmulatorAppCopy.googlePlayOnly)
                app.availability == EmulatorAvailability.DeveloperPage -> PageFact(EmulatorAppCopy.getItFrom, emulatorStoreName(url))
                else -> PageFact(EmulatorAppCopy.getItFrom, if (marketLink(url) != null) EmulatorAppCopy.appStore else emulatorStoreName(url))
            },
            PageFact(EmulatorAppCopy.price, EmulatorAppCopy.paid).takeIf { app.paid },
            app.siteUrl?.takeIf { app.storeListingUnavailable }?.let { PageFact(EmulatorAppCopy.developerSite, emulatorStoreName(it)) },
            PageFact(ApkPluginCopy.packageName, packageName, wrap = app.storeListingUnavailable),
        )
    }
    val catalog = model.emulatorRelease(packageName)
    if (app.otherBuildOnly(model)) return listOfNotNull(
        PageFact(ApkPluginCopy.version, app.installedVersion ?: EmulatorAppCopy.installed),
        app.installedPackage?.let { PageFact(ApkPluginCopy.packageName, it, wrap = true) },
    )
    return listOfNotNull(
        catalog.installedVersion?.let { PageFact(ApkPluginCopy.version, it) },
        catalog.newestVersion?.takeIf { it != catalog.installedVersion }?.let { PageFact(RecompCopy.latest, it) },
        app.repository.takeIf(String::isNotBlank)?.let { PageFact(EmulatorAppCopy.publisher, "$it releases", wrap = true) }
            ?: app.downloadHost?.let { PageFact(EmulatorAppCopy.publisher, it) }
            ?: PageFact(ApkPluginCopy.packageName, packageName),
        when {
            // F-Droid signs its own builds: the one signer fact names it, with the tick once the copy here matches.
            app.fdroidBuild -> PageFact(ApkPluginCopy.signer, EmulatorAppCopy.fdroid,
                verified = catalog.recompInstalled && catalog.installedSignerMatches == true)
            !catalog.recompInstalled -> null
            catalog.installedSignerMatches == true && app.publicSigner -> PageFact(ApkPluginCopy.signer, EmulatorAppCopy.publicKey)
            catalog.installedSignerMatches == true -> PageFact(ApkPluginCopy.signer, ApkPluginCopy.verified, verified = true)
            else -> null
        },
    )
}

/**
 * Beside its page title: Experimental, Verified for a copy signed as the catalog pins (unless that key is public),
 * Other source for one that isn't.
 */
fun emulatorAppChips(packageName: String, model: PickerModel): List<PageChip> {
    val app = model.emulatorApp(packageName) ?: return emptyList()
    if (app.linked) return emptyList()
    val catalog = model.emulatorRelease(packageName)
    return listOfNotNull(
        PageChip(RecompCopy.experimental, attention = true).takeIf { app.experimental },
        PageChip(ApkPluginCopy.verified, verified = true).takeIf { catalog.recompInstalled && catalog.installedSignerMatches == true && !app.publicSigner },
        PageChip(EmulatorAppCopy.otherSource).takeIf { catalog.differentKey },
    )
}

/** Opening an installable emulator's page asks for its latest release, unless a check is under way or just ran. */
fun emulatorAppPageCheck(packageName: String, model: PickerModel): Effect? {
    val app = model.emulatorApp(packageName) ?: return null
    if (app.linked || app.unavailableReason != null || app.otherBuildOnly(model)) return null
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
    if (app.unavailableReason != null || app.otherBuildOnly(model)) return model to null
    if (app.linked) return model to app.linkTarget?.let { Effect.OpenEmulatorLink(packageName) }
    val catalog = model.emulatorRelease(packageName)
    return when {
        catalog.differentKey -> model.copy(dialog = emulatorReplaceDialog(app, screen)) to null
        catalog.busy || catalog.arriving -> model to null
        largeUpdateOffered(app, catalog) -> model to Effect.InstallPlugin(packageName)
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

/** A on the row that leads to [packageName]'s alternative: its page, which checks for its release on opening. */
fun openEmulatorAlternative(packageName: String, model: PickerModel): Pair<PickerModel, Effect?> {
    val app = model.emulatorApp(packageName) ?: return model to null
    val other = model.emulatorAlternative(app) ?: return model to null
    val settings = model.settings ?: return model to null
    val page = SettingsInner.EmulatorApp(other.packageName)
    val next = model.copy(settings = settings.copy(inner = page, row = 0))
    return next to emulatorAppPageCheck(other.packageName, next)
}
