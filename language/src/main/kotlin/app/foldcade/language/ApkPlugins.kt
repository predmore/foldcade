package app.foldcade.language

/** Installed APK metadata and current device consent. No pairing material enters the UI model. */
data class ApkPluginSetting(
    val packageName: String, val activity: String, val label: String, val version: String, val fingerprint: String,
    val supported: Boolean, val scopes: Set<String>, val granted: Set<String>, val useForMoonlight: Boolean,
    /** The SHA-256 of each certificate the installed APK is signed with. */
    val signers: Set<String> = emptySet(),
    /** The device a device plugin controls ([docs/device-plugins.md]). Null for a play plugin. */
    val device: String? = null,
) {
    /** Signed exactly as its [PluginRegistry] entry pins, as an install from the registry is. */
    val verified: Boolean get() = signers.isNotEmpty() && PluginRegistry.source(packageName)?.signers == signers
}

/**
 * A plugin Foldcade can install and update from its GitHub releases. The registry names trusted
 * repositories, never versions: each plugin releases on its own schedule, so Foldcade asks
 * [repository] for its latest full release whenever it checks.
 *
 * [asset] is the one release file Foldcade downloads. Trust is [signers], the SHA-256 of each
 * certificate the APK must be signed with, exactly. It does not depend on how this copy of
 * Foldcade is signed, so a debug Foldcade installs the same release a signed one does.
 */
data class PluginSource(
    val packageName: String,
    /** Its full name, as its page and Android call it. */
    val label: String,
    /**
     * What its tile says: a word or two that fits a tile on one line. The tile sits under
     * Plugins and wears [mark], so this leaves out what those already say.
     */
    val name: String,
    /** The line under the plugin's page title, for it and its own debug build. */
    val detail: String,
    /** The [ShelfArt] mark its catalog tile wears. */
    val mark: String,
    /** GitHub `owner/name`. */
    val repository: String,
    val asset: String,
    val signers: Set<String>,
)

object PluginRegistry {
    /** First-party plugins are signed with Foldcade's own release key. */
    const val FOLDCADE_RELEASE_SIGNER = "36f6883086e694e0a8b245421543063e6b96450970bd4030198543a59e6581ff"

    /** Foldcade uses the same catalog, but is never a tile under Plugins. */
    val foldcade = PluginSource("app.foldcade", "Foldcade", "Foldcade", "", "", "predmore/foldcade", "foldcade.apk", setOf(FOLDCADE_RELEASE_SIGNER))

    val moonlight = PluginSource(
        packageName = "app.foldcade.moonlight",
        label = "Foldcade Moonlight",
        name = "Moonlight",
        detail = "Streams Moonlight games on both screens.",
        mark = "moonlight",
        repository = "predmore/foldcade-moonlight",
        asset = "foldcade-moonlight.apk",
        signers = setOf(FOLDCADE_RELEASE_SIGNER),
    )

    /** A device plugin ([docs/device-plugins.md]): device controls and emulator care on a rooted AYN Thor. */
    val thor = PluginSource(
        packageName = "app.foldcade.thor",
        label = "Foldcade Thor",
        name = "Thor",
        detail = "Fan, lights and screens, plus emulators that sync with RomM and set themselves up.",
        mark = "clamshell",
        repository = "predmore/foldcade-thor",
        asset = "foldcade-thor.apk",
        signers = setOf("6d3570114da628a5085edf54c43186e0bc8cf6592f0bff6dec7ab7ee75c93366"),
    )

    val sources: List<PluginSource> = listOf(moonlight, thor).also { requireValidRegistry(it) }

    fun source(packageName: String): PluginSource? = sources.firstOrNull { it.packageName == packageName }

    /** [packageName]'s entry, or the entry of the plugin it is the debug build of. */
    fun sourceOrDebug(packageName: String): PluginSource? = source(packageName) ?: source(packageName.removeSuffix(".debug"))
}

private val REPOSITORY = Regex("""[A-Za-z0-9-]+/[A-Za-z0-9._-]+""")
private val ASSET = Regex("""[A-Za-z0-9][A-Za-z0-9._-]*\.apk""")
private val SIGNER = Regex("""[0-9a-f]{64}""")
private val PACKAGE = Regex("""[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+""")

/** A registry entry becomes a GitHub API path and a download check, so each field must be plain. */
fun requireValidRegistry(sources: List<PluginSource>) {
    require(sources.map { it.packageName }.toSet().size == sources.size) { "Duplicate plugin package" }
    sources.forEach { source ->
        require(PACKAGE.matches(source.packageName)) { "Invalid plugin package ${source.packageName}" }
        require(REPOSITORY.matches(source.repository) && source.repository.split('/').none { it == "." || it == ".." }) {
            "Invalid repository for ${source.packageName}"
        }
        require(ASSET.matches(source.asset)) { "Invalid asset for ${source.packageName}" }
        require(source.signers.isNotEmpty() && source.signers.all { SIGNER.matches(it) }) { "Invalid signers for ${source.packageName}" }
        require(source.label.isNotBlank()) { "Missing label for ${source.packageName}" }
        require(source.name.isNotBlank()) { "Missing name for ${source.packageName}" }
    }
}

enum class PluginCatalogStatus { Unchecked, Checking, Ready, UpdateAvailable, NotPublished, Unavailable, Downloading, Installing, Installed, Current, NeedsPermission, Failed }

data class PluginCatalogSetting(
    val status: PluginCatalogStatus = PluginCatalogStatus.Unchecked,
    val installed: Boolean = false,
    val progress: Int? = null,
    val detail: String? = null,
    /** The latest release's name, such as 12.2-foldcade.2, once a check has read it. */
    val latest: String? = null,
    /** Android's own install confirmation is open on this screen, waiting for the player. Only while [status] is Installing. */
    val asking: HostScreen? = null,
    /** Which confirmation opened last: Android shows the newest in front of any older one. */
    val askOrder: Long = 0,
    val installedVersion: String? = null,
    val installedSignerMatches: Boolean? = null,
    val releaseSignerMatches: Boolean? = null,
    /** When [latest] leaves its first two days. Set only when no release has cleared that hold. */
    val holdUntilMillis: Long? = null,
    val autoUpdate: Boolean = false,
    val releaseVersionKnown: Boolean = true,
    /** A release newer than [latest] that is still in its first two days, and when it leaves them. */
    val newerVersion: String? = null,
    val newerReadyMillis: Long? = null,
    /** The source publishes only its newest version, so no older one can stand in while it waits. */
    val onlyNewestRelease: Boolean = false,
    /** Releases past their first two days were skipped because they failed Foldcade's checks. */
    val olderReleasesSkipped: Boolean = false,
    /** The offered release's download size, where its publisher says it. */
    val downloadBytes: Long? = null,
    /** A large release Foldcade will download by itself once on Wi-Fi; A still downloads it now. */
    val waitingForWifi: Boolean = false,
) {
    // Current only holds while the package is there; after an uninstall, Install works again. Installed never
    // installs again: before Android reports the package it is still arriving, and a removal re-offers the release.
    val canInstall: Boolean get() = !busy && status !in setOf(PluginCatalogStatus.NotPublished, PluginCatalogStatus.Unavailable, PluginCatalogStatus.Installed) &&
        !(installed && status in setOf(PluginCatalogStatus.Current, PluginCatalogStatus.Unchecked))
    val busy: Boolean get() = status in setOf(PluginCatalogStatus.Checking, PluginCatalogStatus.Downloading, PluginCatalogStatus.Installing)

    /**
     * Installed, but Android has not reported the package yet. A check now would read it as missing and
     * offer it again, so the release row waits, as it does while busy, until discovery sees it.
     */
    val arriving: Boolean get() = status == PluginCatalogStatus.Installed && !installed
}

/** No catalog answer means not checked yet; opening the page starts its stale-only check. */
fun PickerModel.pluginCatalog(packageName: String): PluginCatalogSetting =
    pluginCatalogs[packageName] ?: PluginCatalogSetting(installed = apkPlugins.any { it.packageName == packageName })

object ApkPluginCopy {
    const val title = "Plugins"
    const val pairedComputers = "Share paired computers"
    const val useForMoonlight = "Use for Moonlight games"
    const val signer = "Signer"
    const val version = "Version"
    const val packageName = "Package"
    const val checkAgain = "Check again"
    const val check = "Check for updates"
    const val install = "Install"
    const val update = "Update"
    const val installing = "Installing"
    const val updating = "Updating"
    const val allowInstalls = "Allow installs"
    const val unsupported = "Foldcade does not support this plugin’s platform yet."

    /** The signer of a plugin signed as its registry entry pins. */
    const val verified = "Verified"
    const val debug = "Debug"
    const val off = "Off"
    const val notSupported = "Not supported"
    const val updateAvailable = "Update available"

    /** A debug build's tile, so it reads apart from the release beside it. */
    fun debugName(name: String) = "$name Debug"
    const val officialMoonlight = "Moonlight games open in Moonlight instead."
    const val unknownSources = "Android asks once. Turn it on, then come back."
    const val downloadFailed = "Download failed. Check your connection and try again."
    const val verificationFailed = "This APK could not be verified. It was not installed."
    /** No published release passed the checks: the asset, its checksum, its link. Nothing is offered. */
    const val noVerifiedRelease = "No release passed Foldcade’s safety checks, so there’s nothing to install yet."
    const val installFailed = "Installation did not finish. Try again."
    const val androidAsks = "Android asks first"
    const val finishing = "Finishing…"

    /** Under Update when Foldcade could not update itself yet: updating restarts it, ending the work. */
    const val selfUpdateBusy = "Foldcade can’t restart yet. Finish what’s running, then try again."

    /** Under the sharing switch: everything the switch allows, in one breath. */
    const val consent = "It can stream and quit games on your paired computers. Your pairing key stays in Foldcade."

    /**
     * The one row that installs, updates, or checks: what A does, and the state on its right.
     * A plugin that is current offers the check; one with a release to take offers that.
     */
    fun action(catalog: PluginCatalogSetting): PluginAction {
        val take = if (catalog.installed) update else install
        val check = if (catalog.installed) check else checkAgain
        return when (catalog.status) {
            PluginCatalogStatus.Unchecked -> PluginAction(if (catalog.installed) ApkPluginCopy.check else install, null)
            PluginCatalogStatus.Checking -> PluginAction(check, "Checking…")
            // Installed, with a release that does not say its version: only the download can tell whether it is newer.
            PluginCatalogStatus.Ready -> PluginAction(take, catalog.latest)
            PluginCatalogStatus.UpdateAvailable -> PluginAction(update, catalog.latest, fresh = true)
            PluginCatalogStatus.NotPublished -> PluginAction(check, "Not available yet")
            PluginCatalogStatus.Unavailable -> PluginAction(check, "Unavailable", attention = true)
            PluginCatalogStatus.Downloading -> PluginAction(if (catalog.installed) updating else installing, catalog.progress?.let { "$it%" } ?: "Downloading…")
            // Most installs need no answer, so Android is just finishing. When it asks, the other screen says how to answer.
            PluginCatalogStatus.Installing -> PluginAction(if (catalog.installed) updating else installing, if (catalog.asking != null) androidAsks else finishing)
            // Just installed: its installed version is the one this check took, even before Android reports the package.
            PluginCatalogStatus.Installed -> PluginAction(ApkPluginCopy.check, "Up to date", healthy = true)
            PluginCatalogStatus.Current -> if (catalog.installed) PluginAction(check, "Up to date", healthy = true) else PluginAction(install, catalog.latest)
            PluginCatalogStatus.NeedsPermission -> PluginAction(allowInstalls, null)
            PluginCatalogStatus.Failed -> PluginAction(take, "Didn’t finish", attention = true)
        }
    }

    /** Under the action row: why it stopped, or what Android needs first. */
    /** Why a download didn't start: the device lacks the room for it and Android's copy while it installs. */
    fun notEnoughSpace(needed: String) = "Not enough space. It needs about $needed free. Free up some space and try again."

    fun actionCaption(catalog: PluginCatalogSetting): String? = when (catalog.status) {
        PluginCatalogStatus.NeedsPermission -> unknownSources
        PluginCatalogStatus.Failed -> catalog.detail ?: installFailed
        // A release still on offer says why the last press did not take it.
        PluginCatalogStatus.UpdateAvailable, PluginCatalogStatus.Ready -> catalog.detail
        else -> null
    }
}

/** [label] says what A does; [value] is the state on the right. [fresh] marks a release newer than the one installed. */
data class PluginAction(
    val label: String,
    val value: String?,
    val attention: Boolean = false,
    val healthy: Boolean = false,
    val fresh: Boolean = false,
)

/**
 * Android's install confirmation, open on [screen] for [source]. Android names it "Install this app?",
 * or "Update this app?" once the package is there ([update]), and shows no controller focus on its
 * buttons, so the other screen shows how to answer it.
 */
data class InstallAsk(val source: PluginSource, val update: Boolean, val screen: HostScreen, val uninstall: Boolean = false)

/** The confirmation Android has open, if any. Foldcade's own catalog is keyed by its package, as a plugin's is. */
fun PickerModel.installAsk(): InstallAsk? = uninstallAsk ?: pluginCatalogs.entries
    .filter { (_, catalog) -> catalog.asking != null && catalog.status == PluginCatalogStatus.Installing }
    .sortedByDescending { (_, catalog) -> catalog.askOrder }
    .firstNotNullOfOrNull { (packageName, catalog) ->
        val source = PluginRegistry.source(packageName) ?: PluginRegistry.foldcade.takeIf { it.packageName == packageName }
            // A recomp port: Android's dialog names it by its title, as its page does.
            ?: recomp(packageName)?.let { PluginSource(it.packageName, it.title, it.title, "", "", "", "", emptySet()) }
            ?: emulatorApp(packageName)?.let { PluginSource(it.packageName, it.title, it.title, "", "", "", "", emptySet()) }
        source?.let { InstallAsk(it, catalog.installed, catalog.asking!!) }
    }

/**
 * The other screen while Android asks. Keys reach Android's dialog, not Foldcade: from where it
 * opens, down lands on Cancel and right then moves to the confirm button, which A presses.
 * B is Back there, which cancels.
 */
object InstallAskCopy {
    /** Android's question, naming the app as its dialog does under it. */
    fun title(ask: InstallAsk): String =
        "${if (ask.uninstall) EmulatorAppCopy.uninstall else confirm(ask)} ${ask.source.label}?"

    fun where(screen: HostScreen): String = if (screen == HostScreen.Top) "Android is asking on the top screen." else "Android is asking on the bottom screen."

    /** The word on Android's own button. */
    fun confirm(ask: InstallAsk): String = when {
        ask.uninstall -> "OK"
        ask.update -> ApkPluginCopy.update
        else -> ApkPluginCopy.install
    }
    const val cancel = "Cancel"

    /** What a screen reader says for the key row, whose glyphs carry no words of their own. */
    fun keysSpoken(ask: InstallAsk): String =
        "Press D-pad down, then D-pad right, then A to ${if (ask.uninstall) "uninstall" else confirm(ask).lowercase()}."
    const val cancelSpoken = "Press B to cancel."

    /**
     * Under the keys: nothing on Android's dialog shows where they are, and that is expected.
     * "don’t light up" never breaks, so on two lines the break falls after the comma.
     */
    const val note = "Android’s buttons don’t\u00A0light\u00A0up, but these keys work."
}

/** One of a page's facts under its rows, as a plugin's version or the device About describes: read, never changed. */
data class PageFact(val label: String, val value: String, val verified: Boolean = false, val wrap: Boolean = false)

/**
 * A plugin page's facts: the version installed, its package, and who signed it. Before it is
 * installed, the release it would install and its package, so the page keeps its frame.
 */
fun pluginFacts(inner: SettingsInner, model: PickerModel): List<PageFact> {
    if (inner is SettingsInner.Recomp) return recompFacts(inner.packageName, model)
    if (inner is SettingsInner.EmulatorApp) return emulatorAppFacts(inner.packageName, model)
    if (inner is SettingsInner.PluginCatalog) {
        val source = PluginRegistry.source(inner.packageName) ?: return emptyList()
        return listOfNotNull(
            model.pluginCatalog(inner.packageName).latest?.let { PageFact(ApkPluginCopy.version, it) },
            PageFact(ApkPluginCopy.packageName, source.packageName),
        )
    }
    val packageName = (inner as? SettingsInner.ApkPlugin)?.packageName ?: return emptyList()
    val plugin = model.apkPlugins.firstOrNull { it.packageName == packageName } ?: return emptyList()
    return listOf(
        PageFact(ApkPluginCopy.version, plugin.version),
        PageFact(ApkPluginCopy.packageName, plugin.packageName),
        PageFact(ApkPluginCopy.signer, plugin.fingerprint, verified = plugin.verified),
    )
}

/** A word beside a page's title: who signed it, or that it is a debug build. */
data class PageChip(val text: String, val verified: Boolean = false, val attention: Boolean = false)

/** The chips beside [inner]'s title. Only plugins wear any. */
fun settingsInnerChips(inner: SettingsInner, model: PickerModel): List<PageChip> {
    if (inner is SettingsInner.Recomp) return recompChips(inner.packageName, model)
    if (inner is SettingsInner.EmulatorApp) return emulatorAppChips(inner.packageName, model)
    val plugin = (inner as? SettingsInner.ApkPlugin)?.let { page -> model.apkPlugins.firstOrNull { it.packageName == page.packageName } } ?: return emptyList()
    return listOfNotNull(
        PageChip(ApkPluginCopy.verified, verified = true).takeIf { plugin.verified },
        PageChip(ApkPluginCopy.debug).takeIf { PluginRegistry.source(plugin.packageName) == null && PluginRegistry.sourceOrDebug(plugin.packageName) != null },
    )
}

/**
 * One plugin's card on Settings › Plugins: its name, a line of what it is (its version, or what
 * it does before it is installed), and on the right what needs doing, if anything.
 */
data class PluginListing(
    val name: String,
    val line: String?,
    val value: String?,
    val attention: Boolean = false,
    val fresh: Boolean = false,
    val healthy: Boolean = false,
    /** Signed as its registry entry pins: the card wears the check its page's chip does. */
    val verified: Boolean = false,
    /** A release it can install: the value wears the download's cloud, as an action rather than a state. */
    val offer: Boolean = false,
)

fun pluginListing(inner: SettingsInner, model: PickerModel, style: DateStyle = DateStyle()): PluginListing? = when (inner) {
    is SettingsInner.Recomp -> recompListing(inner.packageName, model, style)
    is SettingsInner.EmulatorApp -> emulatorAppListing(inner.packageName, model, style)
    is SettingsInner.PluginCatalog -> PluginRegistry.source(inner.packageName)?.let { source ->
        val catalog = model.pluginCatalog(inner.packageName)
        val action = ApkPluginCopy.action(catalog)
        // Named as its page and Android's install dialog name it, so the card and what it opens agree.
        // A failed attempt says so; only a release waiting to be taken is an offer.
        val offer = action.label == ApkPluginCopy.install && catalog.status != PluginCatalogStatus.Failed
        PluginListing(source.label, source.detail, if (offer) ApkPluginCopy.install else action.value ?: action.label, attention = action.attention, offer = offer)
    }
    is SettingsInner.ApkPlugin -> model.apkPlugins.firstOrNull { it.packageName == inner.packageName }?.let { plugin ->
        // Named as its page is; a debug build says so beside its version, as its page's chip does.
        val name = settingsInnerTitle(inner, model)
        val debug = PluginRegistry.source(plugin.packageName) == null && PluginRegistry.sourceOrDebug(plugin.packageName) != null
        // The version's name alone; its build number is in the page's facts.
        val line = listOfNotNull(plugin.version.substringBefore(" ("), ApkPluginCopy.debug.takeIf { debug }).joinToString(" · ")
        when {
            !plugin.supported -> PluginListing(name, line, verified = plugin.verified, value = ApkPluginCopy.notSupported, attention = true)
            // A release waiting is the news; then one under way (a check included) or that failed, as its page's release row says;
            // then a plugin with nothing shared, which can do nothing yet.
            PluginRegistry.source(plugin.packageName) != null && ApkPluginCopy.action(model.pluginCatalog(plugin.packageName)).fresh ->
                PluginListing(name, line, verified = plugin.verified, value = ApkPluginCopy.updateAvailable, fresh = true)
            PluginRegistry.source(plugin.packageName) != null && model.pluginCatalog(plugin.packageName).status in
                setOf(PluginCatalogStatus.Checking, PluginCatalogStatus.Downloading, PluginCatalogStatus.Installing, PluginCatalogStatus.Failed, PluginCatalogStatus.NeedsPermission) ->
                ApkPluginCopy.action(model.pluginCatalog(plugin.packageName)).let { action ->
                    // Allow installs has no value: the card names the step itself.
                    PluginListing(name, line, verified = plugin.verified, value = action.value ?: action.label, attention = action.attention)
                }
            plugin.scopes.isNotEmpty() && plugin.granted.isEmpty() -> PluginListing(name, line, verified = plugin.verified, value = ApkPluginCopy.off)
            // Allowed, but its root manager has not let it in: it can do nothing yet, and its page says what to do.
            deviceRootPending(plugin, model) -> PluginListing(name, line, verified = plugin.verified, value = DeviceCopy.needsRoot, attention = true)
            PluginRegistry.source(plugin.packageName) != null -> ApkPluginCopy.action(model.pluginCatalog(plugin.packageName)).let { action ->
                when {
                    action.healthy -> PluginListing(name, line, verified = plugin.verified, value = action.value, healthy = true)
                    // Only a failed install asks for the player; a check that could not reach the release does not.
                    action.attention && model.pluginCatalog(plugin.packageName).status == PluginCatalogStatus.Failed -> PluginListing(name, line, verified = plugin.verified, value = action.value, attention = true)
                    else -> PluginListing(name, line, verified = plugin.verified, value = null)
                }
            }
            else -> PluginListing(name, line, verified = plugin.verified, value = null)
        }
    }
    else -> null
}

/** A granted device plugin whose own state says root isn't granted: its page shows Root access. */
fun deviceRootPending(plugin: ApkPluginSetting, model: PickerModel): Boolean =
    plugin.device != null && DEVICE_SCOPE in plugin.granted &&
        model.device?.takeIf { it.packageName == plugin.packageName }?.root.let { it != null && it != DeviceRoot.Granted }

/**
 * Installation and discovery can report in either order. Once both have arrived, a first install,
 * made from the catalog page, moves on to the plugin's page and its consent. An update leaves the
 * player where they are: the page's first row is a switch one more A would flip.
 */
fun afterApkPluginInstall(previous: PickerModel, next: PickerModel): PickerModel {
    fun arrived(model: PickerModel, packageName: String) =
        model.pluginCatalog(packageName).status == PluginCatalogStatus.Installed && model.apkPlugins.any { it.packageName == packageName }
    val source = PluginRegistry.sources.firstOrNull { arrived(next, it.packageName) && !arrived(previous, it.packageName) } ?: return next
    val page = next.settings ?: return next
    if (settingsCategories(next).getOrNull(page.category) != SettingsCategory.Plugins) return next
    val inner = SettingsInner.ApkPlugin(source.packageName)
    if (page.inner != SettingsInner.PluginCatalog(source.packageName)) return next
    // Its consent is what a first install needs next.
    val consent = settingsInnerRows(inner, next).indexOfFirst { it is Row.PluginGrant }.coerceAtLeast(0)
    return next.copy(settings = page.copy(inner = inner, row = consent, onRows = true))
}

/** Opening a registry plugin's page asks for its latest release, unless a check is already under way. */
fun pluginPageCheck(inner: SettingsInner, model: PickerModel): Effect? {
    val packageName = when (inner) {
        is SettingsInner.Recomp -> return recompPageCheck(inner.packageName, model)
        is SettingsInner.EmulatorApp -> return emulatorAppPageCheck(inner.packageName, model)
        is SettingsInner.PluginCatalog -> inner.packageName
        is SettingsInner.ApkPlugin -> inner.packageName
        else -> return null
    }
    if (PluginRegistry.source(packageName) == null || model.pluginCatalogs[packageName]?.let { it.busy || it.arriving } == true) return null
    return Effect.CheckPluginRelease(packageName, onlyIfStale = true)
}
