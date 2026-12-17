package app.foldcade.language

/**
 * The full-screen settings page. Categories on the left, that category's rows on the
 * right, the way Cocoon lays out its settings. The L1 menu opens it and stays short.
 */
data class SettingsPage(
    val screen: HostScreen,
    val category: Int = 0,
    val row: Int = 0,
    /** True while the D-pad moves through the rows. False while it moves through the categories. */
    val onRows: Boolean = false,
    /** Grid focus to restore when the page closes. */
    val grid: GridFocus = GridFocus(),
    /**
     * A page inside the category's card: one emulator, one library source, or Add. [row]
     * then counts that page's rows. Null shows the category's own tiles and rows.
     */
    val inner: SettingsInner? = null,
    /**
     * The first column of the category's shelf on screen. The shelf is a strip, as the grid
     * is ([SettingsShelf]); it scrolls only as far as the focus needs, and keeps its place
     * while the focus is on the rows under it or on a tile's page.
     */
    val shelfFirst: Int = 0,
)

/** A page one step inside a Settings category. A tile on the category's shelf opens it, and B returns to that tile. */
sealed interface SettingsInner {
    /** The saved RomM source's connection actions, inside Settings › Library. */
    data object Romm : SettingsInner
    /** Each system's emulator, Automatic first. Settings › Emulators › Systems opens it. */
    /** A [PluginRegistry] plugin that isn't installed: install it from its latest release. */
    data class PluginCatalog(val packageName: String) : SettingsInner
    data class ApkPlugin(val packageName: String) : SettingsInner

    /** One recomp port from the catalog, installed or not, by its package. Settings › Recomps lists them. */
    data class Recomp(val packageName: String) : SettingsInner

    /** One emulator from the emulator catalog, installed or not, by its package. Settings › Emulators lists them under Get emulators. */
    data class EmulatorApp(val packageName: String) : SettingsInner

    data object Systems : SettingsInner

    /** One emulator's rows. [key] is its [EmulatorShelfEntry.key]. */
    data class Emulator(val key: String) : SettingsInner

    /** One folder the library reads, by its tree [uri]. */
    data class Folder(val uri: String) : SettingsInner

    /** One of Moonlight's computers, by its [StreamHostSetting.key]. */
    data class Host(val key: String) : SettingsInner

    /** A signed-in library other than RomM, which has its own connection actions. */
    data class Backend(val pluginId: String) : SettingsInner

    /** Ways to add a library: a folder, and a RomM server while none is saved. */
    data object Add : SettingsInner
}

enum class SettingsCategory {
    Personalization,
    Sound,
    Library,
    Players,
    /** Android ports of games, from the recomp catalog: install, update, and their saves. */
    Recomps,
    Screens,
    /** The granted device plugin's controls, named for the device: Settings › Thor. */
    Device,
    Plugins,
    About,
}

/** One or two words each. The page is for players, not a form, so nothing here explains itself twice. */
object SettingsCopy {
    const val title = "Settings"
    const val personalization = "Look"
    const val sound = "Sound"
    const val library = "Library"
    const val players = "Emulators"
    /** The same Android switch as Library's Auto-find games, so it reads the same way. */
    const val findSaves = "Auto-find saves"
    /** A folder that brings a frontend's art and facts, as ES-DE's or Batocera's. */
    const val artAndInfo = "art and info"
    const val accessAllowed = "Allowed"
    const val accessAsk = "Ask"
    const val screens = "System"
    const val about = "About"

    // What A does, as the other screen names it under the focused row.
    const val open = "Open"
    const val turnOn = "Turn on"
    const val turnOff = "Turn off"
    const val change = "Change"
    const val copy = "Copy"
    const val sync = "Sync"
}

/**
 * The keys Settings names on the other screen: what A does to the focused row, then where B
 * goes. A row whose work is under way names only B. The page's own head already wears B.
 */
fun settingsHints(model: PickerModel): List<HintKey> {
    val page = model.settings ?: return emptyList()
    val confirm = promptKeyOf(model.faceMap.confirmKey) ?: PromptKey.FaceA
    val backKey = promptKeyOf(model.faceMap.backKey) ?: PromptKey.FaceB
    if (model.capturingConfirm) return listOf(HintKey(PromptKey.Start, Copy.close))
    if (!page.onRows) return listOf(HintKey(confirm, SettingsCopy.open), HintKey(backKey, Copy.close))
    val back = HintKey(backKey, Copy.back)
    val row = settingsFocus(model) ?: return listOf(back)
    val action: HintKey? = when {
        row is Row.PluginInstall -> model.pluginCatalog(row.packageName).takeUnless { it.busy || it.arriving }
            ?.let { HintKey(confirm, ApkPluginCopy.action(it).label) }
        row is Row.RecompRelease -> model.recompRelease(row.packageName).takeUnless { it.busy || it.arriving }
            ?.let { HintKey(confirm, recompAction(it).label) }
        row is Row.EmulatorRelease -> model.emulatorApp(row.packageName)?.let { app ->
            model.emulatorRelease(row.packageName).takeUnless { !app.linked && (it.busy || it.arriving) }
                ?.let { HintKey(confirm, emulatorAction(app, it).label) }
        }
        row.destructive() -> HintKey(confirm, Copy.hold)
        row == Row.Version -> HintKey(confirm, SettingsCopy.copy)
        row == Row.ButtonLabels -> HintKey(confirm, Copy.setUp)
        row == Row.SyncLibrary -> HintKey(confirm, SettingsCopy.sync)
        row is Row.DeviceRoot -> HintKey(confirm, if (rootOpensMagisk(row, model)) DeviceCopy.openMagisk else DeviceCopy.checkAgain)
        row == Row.StickLights && model.device?.let { it.lightsNeedColor && it.colorSettings } == true -> HintKey(confirm, SettingsCopy.open)
        // Android owns these switches: A opens its access page, it does not flip them here.
        row == Row.FindGames || row == Row.FindSaves -> HintKey(confirm, SettingsCopy.open)
        row == Row.MusicVolume -> HintKey(PromptKey.DpadSides, SettingsCopy.change)
        else -> when (val control = rowControl(row, model)) {
            is RowControl.Toggle -> HintKey(confirm, if (control.on) SettingsCopy.turnOff else SettingsCopy.turnOn)
            is RowControl.Choice -> HintKey(PromptKey.DpadSides, SettingsCopy.change)
            is RowControl.Check -> HintKey(confirm, if (control.on) SettingsCopy.turnOff else SettingsCopy.turnOn)
            RowControl.Opens -> HintKey(confirm, SettingsCopy.open)
            // A state on the right still leads somewhere on A: Android's page, or a form.
            is RowControl.Value -> HintKey(confirm, SettingsCopy.open)
            RowControl.None -> null
        }
    }
    return listOfNotNull(action, back)
}

/** About's version row, and the one line it copies for a bug report. */
object AboutCopy {
    const val version = "Version"
    const val copied = "Copied"
    const val title = "Foldcade"
    const val android = "Android"
    const val device = "Device"

    /** About's one action row: the version sits in the page's head, so the row says what A does with it. */
    const val copyInfo = "Copy version info"

    /** "0.1.2 (230)": the name players see, and the build that tells two of them apart. */
    fun version(name: String, code: Long): String = "$name ($code)"

    /** The maker is left out when the model already starts with it, as "AYN Thor" might. */
    fun device(manufacturer: String, model: String): String =
        if (model.startsWith(manufacturer, ignoreCase = true)) model else "$manufacturer $model".trim()

    fun debugLine(version: String, android: String, device: String, build: String): String =
        listOf("Foldcade $version", "Android $android", device, build).filter { it.isNotBlank() }.joinToString(" · ")
}

/** About's facts under its head: the Android it runs on and the device. Its version is in the head. */
fun aboutFacts(android: String, device: String): List<PageFact> = listOfNotNull(
    PageFact(AboutCopy.android, android).takeIf { android.isNotBlank() },
    PageFact(AboutCopy.device, device).takeIf { device.isNotBlank() },
)

fun settingsTitle(category: SettingsCategory): String = when (category) {
    SettingsCategory.Personalization -> SettingsCopy.personalization
    SettingsCategory.Sound -> SettingsCopy.sound
    SettingsCategory.Library -> SettingsCopy.library
    SettingsCategory.Players -> SettingsCopy.players
    SettingsCategory.Recomps -> RecompCopy.title
    SettingsCategory.Screens -> SettingsCopy.screens
    SettingsCategory.Device -> DeviceCopy.thor
    SettingsCategory.Plugins -> ApkPluginCopy.title
    SettingsCategory.About -> SettingsCopy.about
}

/**
 * Categories with at least one row. Emulators appears once an emulator is installed whose saves,
 * cores, or keys Foldcade can set up, once a system has an emulator to choose, or while the
 * emulator catalog has one to get.
 */
fun settingsCategories(model: PickerModel): List<SettingsCategory> =
    SettingsCategory.entries.filter { settingsRows(it, model).isNotEmpty() }

/** Opens the normal Settings page at a category, keeping the grid to return to. */
fun PickerModel.openSettings(
    screen: HostScreen,
    category: SettingsCategory = SettingsCategory.Personalization,
    grid: GridFocus = focus,
): PickerModel = copy(
    panel = null,
    settings = SettingsPage(screen, category = settingsCategories(this).indexOf(category).coerceAtLeast(0), grid = grid),
)

/**
 * A category's tiles, then its rows. Your things are tiles (each emulator, each library
 * source) and settings are rows, so no category needs to scroll on the Thor's top screen.
 */
fun settingsRows(category: SettingsCategory, model: PickerModel): List<Row> = when (category) {
    SettingsCategory.Personalization -> buildList {
        // Left and right step the pack; A opens every pack, Add a theme, and what was found in each.
        add(Row.Theme)
        add(Row.IconTheme)
        add(Row.Background)
        add(Row.MotionSpeed)
        // Calibration can be corrected even after the one-time setup hint is settled.
        add(Row.ButtonLabels)
    }
    SettingsCategory.Sound -> listOf(Row.Music, Row.MusicTrack, Row.MusicVolume)
    SettingsCategory.Library -> buildList {
        addAll(needsYouFirst(librarySources(model), model))
        // Only once there is a folder or a server to read.
        if (model.signedIn.isNotEmpty() || model.folders.isNotEmpty()) add(Row.SyncLibrary)
        // All-files access lets Foldcade find ROMs, ROMs on the card, and Emulation/roms by itself.
        add(Row.FindGames)
        addAll(listOf(Row.Artwork, Row.ArtKey))
        // Only where Foldcade Thor can hand the sign-in to emulators, or while signed in, so sign-out stays reachable.
        if (model.cheevosPackages().isNotEmpty() || model.cheevosUser != null) add(Row.Cheevos)
    }
    SettingsCategory.Players -> buildList {
        val shelf = emulatorShelf(model)
        // One whose games' saves don't sync leads the shelf, so the one to fix is the nearest; ones no game on Home plays on go last.
        val ranked = shelf.sortedBy { entry -> saveSetupRank(entry.key in model.boardEmulators, entry.rows.any { rowNeedsYou(it, model) }) }
        addAll(ranked.map { Row.SettingsTile(SettingsInner.Emulator(it.key)) })
        // Only once a system has more than one emulator to choose, or a choice to clear.
        if (model.systemPlayers.any { it.choice.visible }) add(Row.Systems)
        if (shelf.isNotEmpty()) {
            add(Row.SaveSetup)
            add(Row.FindSaves)
        } else if (model.savesOnlyHere > 0) {
            // Only launch-only emulators here: the row still says how many played games keep saves only on this device.
            add(Row.SaveSetup)
        }
        // Under what is set up here: the catalog's cards, to install, update, or get each emulator.
        addAll(emulatorAppRows(model))
    }
    // One card per port, as Plugins lists plugins. No catalog, no category.
    SettingsCategory.Recomps -> recompRows(model)
    SettingsCategory.Screens -> buildList {
        // Which screen shows what, then where A opens a game.
        add(Row.ScreenLayout)
        // A one-screen layout whose dark panel is powered off opens games on the lit screen, so Play on has nothing to choose.
        // Bottom only always plays on the bottom.
        if (model.layout != ScreenLayout.BottomOnly && (model.layout.darkScreen == null || !model.deviceHas(DeviceCapability.Screens))) add(Row.PlayOn)
        if (!model.homeRoleHeld) add(Row.SetAsHome)
        add(Row.DefaultHomeApp)
        // Android's permissions sit together: usage access for play time, then notification access.
        add(Row.UsageAccess)
        // Until Android grants it, so R1 can list notifications.
        if (model.askNoticeAccess) add(Row.NoticeAccess)
        // Setup and play history, to a file and back.
        add(Row.Storage)
        add(Row.Backup)
        add(Row.AndroidSettings)
    }
    // Only what the granted plugin reports it can do. Without either, there is no Thor category.
    SettingsCategory.Device -> buildList {
        if (model.deviceHas(DeviceCapability.Fan)) add(Row.Fan)
        if (model.deviceHas(DeviceCapability.Lights)) add(Row.StickLights)
    }
    SettingsCategory.Plugins -> model.apkPlugins.map { Row.SettingsTile(SettingsInner.ApkPlugin(it.packageName)) } +
        PluginRegistry.sources.filter { source -> model.apkPlugins.none { it.packageName == source.packageName } }
            .map { Row.SettingsTile(SettingsInner.PluginCatalog(it.packageName)) }
    SettingsCategory.About -> buildList {
        if (model.selfUpdates) add(Row.PluginInstall(PluginRegistry.foldcade.packageName))
        add(Row.AutomaticUpdates)
        if (model.selfUpdates) add(Row.IncludePrereleases)
        add(Row.WhatsNew(model.appPackage))
        add(Row.Version)
        add(Row.Licenses)
    }
}

/**
 * Settings › Library's tiles: RomM, any other signed-in library, each folder, each of
 * Moonlight's computers, then Add. Every source feeds the one home grid, so a tile only
 * opens what can be done to that source. None of them switches what the grid shows.
 */
fun librarySources(model: PickerModel): List<Row> {
    // A saved address keeps its tile while its token needs recovery.
    val connections = if (model.rommSaved && model.signedIn.none { it.pluginId == "romm" }) {
        listOf(SignedInBackend("romm", "RomM")) + model.signedIn
    } else model.signedIn
    return connections.map {
        if (it.pluginId == "romm") Row.RommConnection(it.pluginId, it.label)
        else Row.SettingsTile(SettingsInner.Backend(it.pluginId))
    } + model.folders.map { Row.SettingsTile(SettingsInner.Folder(it.uri)) } +
        model.streamHosts.map { Row.SettingsTile(SettingsInner.Host(it.key)) } +
        Row.SettingsTile(SettingsInner.Add)
}

/**
 * The tiles that wear the attention badge first, the rest after them, each in the order it
 * came. Add, which never wears one, stays last.
 */
private fun needsYouFirst(tiles: List<Row>, model: PickerModel): List<Row> {
    val (needsYou, fine) = tiles.partition { settingsTileStatus(it, model) == TileStatus.Attention }
    return needsYou + fine
}

/**
 * True for a row Settings draws as a tile on a category's shelf ([SettingsShelf]). A plugin is
 * no tile: there are few, and each has a version and a state worth reading, so Plugins lists
 * them as cards ([pluginListing]), one under another.
 */
fun Row.settingsTile(): Boolean = (this is Row.SettingsTile && !page.isPlugin()) || this is Row.RommConnection

/** A plugin's page, installed or not. */
fun SettingsInner.isPlugin(): Boolean = this is SettingsInner.ApkPlugin || this is SettingsInner.PluginCatalog || this is SettingsInner.Recomp ||
    this is SettingsInner.EmulatorApp

/**
 * A category's shelf of tiles is one strip, as the grid is: tiles fill a column top to
 * bottom, the columns run left to right, and [shown] of them are on screen. Up to [shown]
 * tiles sit on one line; more take two lines, so eight fit at rest and the ninth starts a
 * column off screen. The strip then scrolls sideways a column at a time to keep the focus
 * on screen. It never pages, and it never makes the page itself scroll: two lines of tiles
 * and the rows under them fit the Thor's top screen whatever the number of tiles.
 */
object SettingsShelf {
    /** Columns on screen. */
    const val shown = quickTileColumns

    /** Lines of tiles: one for a few, two for more. */
    fun lines(tiles: Int): Int = if (tiles <= shown) 1 else 2

    fun column(index: Int, tiles: Int): Int = index / lines(tiles)

    fun line(index: Int, tiles: Int): Int = index % lines(tiles)

    /** Columns holding at least one of [tiles]. */
    fun columns(tiles: Int): Int = if (tiles <= 0) 0 else (tiles + lines(tiles) - 1) / lines(tiles)

    /** The furthest the strip scrolls: the last [shown] columns on screen. */
    fun lastFirst(tiles: Int): Int = (columns(tiles) - shown).coerceAtLeast(0)

    /** True while some of [tiles] are off screen, so the strip scrolls and shows its bar. */
    fun scrolls(tiles: Int): Boolean = columns(tiles) > shown

    /** The first column on screen once the focus is in [column], moving only as far as it must from [first]. */
    fun follow(first: Int, column: Int, tiles: Int): Int =
        first.coerceIn(column - shown + 1, column).coerceIn(0, lastFirst(tiles))
}

/**
 * One emulator on Settings › Emulators: its tile, and the rows its page lists. [packageName]
 * is the installed package whose art the tile wears.
 */
data class EmulatorShelfEntry(
    val key: String,
    val label: String,
    val packageName: String?,
    val rows: List<Row>,
)

/**
 * A Save folder row Foldcade Thor links: the emulator's own private folder, which Android's picker can't open
 * on Android 17, so A says so rather than opening a picker that can't succeed. An incident still opens its fix.
 */
fun linkedFolderNotice(setting: PlayerSaveSetting, screen: HostScreen): DialogState? =
    if (!setting.thorLinked || setting.incident != null) null
    else playerNotice(Copy.saveFolder, "Foldcade Thor links ${setting.label}’s own save folder, so there’s nothing to choose.", screen)

/** The keys of RetroArch's and Eden's entries when no player with a save folder stands for them. */
const val RETROARCH_SHELF_KEY = "retroarch"
const val EDEN_SHELF_KEY = "eden"

/**
 * One entry per emulator Foldcade knows is installed, A to Z. Each holds only its own rows:
 * its save folder, the folder Foldcade hosts, its memory card, and one-time setup, then
 * RetroArch's cores or Eden's keys for the player that is RetroArch or Eden. RetroArch or
 * Eden without a save-folder player still gets an entry for that row alone.
 */
fun emulatorShelf(model: PickerModel): List<EmulatorShelfEntry> {
    val players = model.playerSaves.filter { it.installed }
    val retroArch = model.retroArch
    // Eden's keys come from RomM, so its row waits for a RomM server.
    val eden = model.eden.takeIf { model.signedIn.any { it.pluginId == "romm" } }.orEmpty()
    val retroArchOwner = retroArch?.packageName?.let { name -> players.firstOrNull { name in it.packages } }
    fun edenRows(id: String, setting: EdenSetting) = listOfNotNull(
        Row.EdenFolder(id), Row.EdenUser(id).takeIf {
            setting.setupSteps != null && (setting.fromRomm || players.any { it.playerId == id && it.thorLinked })
        },
    )
    val entries = players.mapNotNull { setting ->
        val fixPackage = setting.packages.firstOrNull { model.device.settingFix(it) != null }
        if (setting.settingOnly && (!setting.chosen || fixPackage == null)) return@mapNotNull null
        EmulatorShelfEntry(
            key = setting.playerId,
            label = setting.label,
            packageName = setting.packages.firstOrNull(),
            rows = if (setting.settingOnly) listOf(Row.SaveSetting(requireNotNull(fixPackage))) else buildList {
                // The save row the player must act on comes first: a hosted player's own folder only holds its BIOS.
                if (setting.hostedTitle != null) add(Row.HostedSaves(setting.playerId))
                add(Row.PlayerSave(setting.playerId))
                // Peanuts already checked the folder for a working directory when it reported sync.
                val bound = boundFolderLabel(setting.location) != null || setting.chosen || setting.hostedInUse || setting.saveSyncing
                if (setting.incident != null || (bound && !setting.peanutsSyncActive)) add(Row.SaveCheck(setting.playerId))
                if (setting.saveConfigReadable != null) add(Row.SaveConfig(setting.playerId))
                // The player's own setup before the saves it starts: the action comes before its result.
                if (setting.setupSteps != null && setting.playerId !in eden) add(Row.PlayerSetup(setting.playerId))
                if (setting.playerId != PEANUTS_ID && (setting.saveSyncing || setting.saveSyncSteps != null)) add(Row.SaveSync(setting.playerId))
                fixPackage?.let { add(Row.SaveSetting(it)) }
                if (setting.thorSetup != null) add(Row.ThorSetup(setting.playerId))
                if (setting === retroArchOwner) add(Row.RetroArchCores)
                eden[setting.playerId]?.let { addAll(edenRows(setting.playerId, it)) }
            },
        )
    }
    val loose = listOfNotNull(
        retroArch?.takeIf { retroArchOwner == null }?.let {
            EmulatorShelfEntry(RETROARCH_SHELF_KEY, Copy.retroArch, it.packageName, listOf(Row.RetroArchCores))
        },
    ) + eden.filterKeys { id -> players.none { it.playerId == id } }.map { (id, setting) ->
        EmulatorShelfEntry(id, if (id == "eden-duo") "Eden Duo" else Copy.eden, setting.packageName, edenRows(id, setting))
    }
    return (entries + loose).sortedBy { it.label.lowercase() }
}

/**
 * A folder the player picked that was read and brought nothing ([LibraryFolder.empty]): its page
 * offers Pick again above Remove, so "0 games" comes with its fix (review-D 150). A found folder
 * is left out: Foldcade found it by itself, and replacing it would keep it away for good.
 */
private fun folderEmpty(folder: LibraryFolder): Boolean = folder.empty && !folder.found

/** The rows [inner] lists, or none once what it was about has gone. */
fun settingsInnerRows(inner: SettingsInner, model: PickerModel): List<Row> = when (inner) {
    SettingsInner.Romm -> if (model.rommSaved || model.signedIn.any { it.pluginId == "romm" })
        listOf(Row.EditRomm("romm"), Row.SignOut("romm", settingsInnerTitle(inner, model))) else emptyList()
    // One row installs, or checks again while there is nothing to take.
    is SettingsInner.PluginCatalog -> listOf(Row.PluginInstall(inner.packageName))
    // Its release first, as a store page leads with its button, then what it may do, then where its
    // games open. The release row never moves, so a finished update can't slide a switch under the
    // focus. What the plugin is ([pluginFacts]) is no row.
    is SettingsInner.ApkPlugin -> model.apkPlugins.firstOrNull { it.packageName == inner.packageName }?.let { plugin ->
        buildList {
            if (PluginRegistry.source(plugin.packageName) != null) {
                add(Row.PluginInstall(plugin.packageName))
                add(Row.WhatsNew(plugin.packageName))
            }
            plugin.scopes.sorted().forEach { add(Row.PluginGrant(plugin.packageName, it)) }
            if (plugin.supported && "gamestream" in plugin.granted) add(Row.PluginRouting(plugin.packageName))
            // Under its consent: what root still needs, until the plugin has it.
            if (deviceRootPending(plugin, model)) add(Row.DeviceRoot(plugin.packageName))
        }
    }.orEmpty()
    is SettingsInner.Recomp -> recompPageRows(inner.packageName, model)
    is SettingsInner.EmulatorApp -> emulatorAppPageRows(inner.packageName, model)
    SettingsInner.Systems -> model.systemPlayers.filter { it.choice.visible }.sortedBy { it.label.lowercase() }.map { Row.SystemPlayer(it.platformId) }
    is SettingsInner.Emulator -> emulatorShelf(model).firstOrNull { it.key == inner.key }?.rows.orEmpty()
    is SettingsInner.Folder -> model.folders.firstOrNull { it.uri == inner.uri }?.let {
        listOfNotNull(Row.PickFolderAgain(it.uri).takeIf { _ -> it.pickAgain || folderEmpty(it) }, Row.ForgetFolder(it.uri, it.label))
    }.orEmpty()
    // Moonlight names its computers, and pins their games, only for the Home app.
    is SettingsInner.Host -> model.streamHosts.filter { it.key == inner.key }.take(1)
        .flatMap { listOfNotNull(Row.StreamHost(it.key), Row.SetAsHome.takeIf { _ -> !model.homeRoleHeld }) }
    is SettingsInner.Backend -> model.signedIn.filter { it.pluginId == inner.pluginId }.take(1).map { Row.SignOut(it.pluginId, it.label) }
    // One RomM server at a time: once one is saved, its own tile edits it or signs out.
    SettingsInner.Add -> listOfNotNull(Row.AddFolder, Row.AddRomm.takeIf { !model.rommSaved && model.signedIn.none { it.pluginId == "romm" } })
}

/** Root access's A opens Magisk, where it can be opened, rather than asking the plugin again. */
fun rootOpensMagisk(row: Row.DeviceRoot, model: PickerModel): Boolean =
    model.device?.let { it.packageName == row.packageName && it.rootSettings } == true

/**
 * The line a settings row carries under its name, inside its highlight: what a switch allows,
 * or why an action stopped. Most rows need none.
 */
fun settingsRowCaption(row: Row, model: PickerModel, dateStyle: DateStyle = DateStyle()): String? = when (row) {
    Row.AutomaticUpdates -> UpdateCopy.automaticCaption
    Row.IncludePrereleases -> UpdateCopy.prereleasesCaption
    is Row.PluginGrant -> (if (row.scope == DEVICE_SCOPE) DeviceCopy.consent else ApkPluginCopy.consent)
        .takeIf { model.apkPlugins.any { it.packageName == row.packageName } }
    Row.StickLights -> DeviceCopy.lightsNeedColor.takeIf { model.device?.lightsNeedColor == true }
    is Row.DeviceRoot -> model.device?.takeIf { it.packageName == row.packageName }?.let { device ->
        if (device.root == DeviceRoot.Absent) DeviceCopy.rootMissing
        else DeviceCopy.rootSteps(model.apkPlugins.firstOrNull { it.packageName == row.packageName }?.let { plugin ->
            PluginRegistry.sourceOrDebug(plugin.packageName)?.label ?: plugin.label } ?: settingsInnerTitle(SettingsInner.ApkPlugin(row.packageName), model),
            checkAgain = !rootOpensMagisk(row, model))
    }
    is Row.PluginRouting -> ApkPluginCopy.officialMoonlight.takeIf { model.apkPlugins.any { it.packageName == row.packageName && !it.useForMoonlight } }
    is Row.PluginInstall -> ApkPluginCopy.actionCaption(model.pluginCatalog(row.packageName))
    is Row.RecompRelease -> recompActionCaption(model.recompRelease(row.packageName), model.recomp(row.packageName), dateStyle)
    is Row.RecompSetup -> model.recomp(row.packageName)?.let(::recompSetupSummary)
    is Row.RecompSaves -> model.recomp(row.packageName)?.saveWarning?.let { warning ->
        if ("erase your saves" in warning) "Uninstalling or clearing app data can erase saves." else null
    }
    is Row.RecompAutoUpdate -> RecompCopy.autoUpdateCaption(model.recompRelease(row.packageName).autoUpdate, model.deviceHas(DeviceCapability.Install))
    is Row.EmulatorRelease -> model.emulatorApp(row.packageName)?.let { emulatorActionCaption(it, model.emulatorRelease(row.packageName), dateStyle) }
    is Row.EmulatorAutoUpdate -> RecompCopy.autoUpdateCaption(model.emulatorRelease(row.packageName).autoUpdate, model.deviceHas(DeviceCapability.Install))
    is Row.PlayerSave -> model.playerSaves.firstOrNull { it.playerId == row.playerId }?.let {
        if (it.playerId == "hokkaido") {
            if (it.chosen) null else model.hokkaidoSetupMessage()
        }
        else if (it.automaticFolder) {
            if (it.chosen) "Linked by Foldcade Thor" else "Foldcade can’t read the save folder. Open ${it.label} and check its storage settings."
        }
        else if (it.thorLinked) "Linked by Foldcade Thor"
        else if (it.playerId != PEANUTS_ID) null
        else if (it.saveSyncing) it.saveSyncScopeCaption ?: it.saveSyncScope else it.saveSyncSteps ?: it.saveSyncScopePending
    }
    is Row.SaveSync -> model.playerSaves.firstOrNull { it.playerId == row.playerId }?.let { setting ->
        when {
            setting.incident?.kind == IncidentKind.LostAccess -> SaveProtectionCopy.lostFolderChooseAgain(setting.label)
            setting.chosen && setting.setupSteps != null -> setting.saveSyncScopePending ?: SaveSetupCopy.finishSetupToSync(setting.label)
            setting.saveSyncing -> setting.saveSyncScope
            else -> null
        }
    }
    is Row.EmulatorAlternative -> model.emulatorApp(row.packageName)?.let { app ->
        model.emulatorAlternative(app)?.let { EmulatorAppCopy.insteadCaption(app.shortTitle, it.shortTitle, reason = app.linkTarget == null) }
    }
    else -> null
}

/**
 * What an inner page is called. A media folder's page says what it is for; its tile, with
 * less room, says only [settingsTileLabel].
 */
fun settingsInnerTitle(inner: SettingsInner, model: PickerModel): String = when (inner) {
    SettingsInner.Romm -> model.signedIn.firstOrNull { it.pluginId == "romm" }?.label ?: "RomM"
    is SettingsInner.PluginCatalog -> PluginRegistry.source(inner.packageName)?.label.orEmpty()
    is SettingsInner.Recomp -> model.recomp(inner.packageName)?.shortTitle.orEmpty()
    is SettingsInner.EmulatorApp -> model.emulatorApp(inner.packageName)?.shortTitle.orEmpty()
    // A debug build is titled as its release is; its page wears Debug beside the name ([settingsInnerChips]).
    is SettingsInner.ApkPlugin -> PluginRegistry.sourceOrDebug(inner.packageName)?.label
        ?: model.apkPlugins.firstOrNull { it.packageName == inner.packageName }?.label.orEmpty()
    SettingsInner.Systems -> PlayerChoiceCopy.systems
    is SettingsInner.Emulator -> emulatorShelf(model).firstOrNull { it.key == inner.key }?.label ?: inner.key
    is SettingsInner.Folder -> model.folders.firstOrNull { it.uri == inner.uri }?.let {
        if (it.pickAgain) "${it.label} · ${BackupCopy.pickAgain}" else libraryFolderLabel(it.label, it.artAndInfo)
    }.orEmpty()
    is SettingsInner.Host -> model.streamHosts.firstOrNull { it.key == inner.key }?.name.orEmpty()
    is SettingsInner.Backend -> model.signedIn.firstOrNull { it.pluginId == inner.pluginId }?.label.orEmpty()
    SettingsInner.Add -> Copy.add
}

/**
 * The page as it can be shown now, and the rows its card lists: the inner page's, or the
 * category's. An inner page whose subject has gone, as a folder just removed, gives way
 * to the category's shelf.
 */
fun settingsShown(page: SettingsPage, model: PickerModel): Pair<SettingsPage, List<Row>> {
    val categories = settingsCategories(model)
    if (categories.isEmpty()) return page.copy(inner = null) to emptyList()
    val category = categories[page.category.coerceIn(0, categories.lastIndex)]
    page.inner?.let { inner ->
        val rows = settingsInnerRows(inner, model)
        // A page with facts can stay open even when there are no actions.
        val hasFacts = when (inner) {
            is SettingsInner.ApkPlugin -> model.apkPlugins.any { it.packageName == inner.packageName }
            is SettingsInner.EmulatorApp -> model.emulatorApp(inner.packageName)?.let { it.storeListingUnavailable || it.otherBuildOnly(model) } == true
            is SettingsInner.Recomp -> model.recomp(inner.packageName) != null
            else -> false
        }
        if (rows.isNotEmpty() || hasFacts) return page to rows
    }
    return page.copy(inner = null) to settingsRows(category, model)
}

/**
 * A folder just added from Add shows itself: the card returns to the shelf with the new folder's
 * tile focused. So does one that replaced the folder whose page asked for it (Pick again).
 */
fun PickerModel.withFolders(folders: List<LibraryFolder>): PickerModel {
    val next = copy(folders = folders)
    // From Add, or from the Add tile, which opens the picker itself while a folder is its one way in.
    val page = settings ?: return next
    val category = settingsCategories(next).getOrNull(page.category) ?: return next
    val onAddTile = page.inner == null && page.onRows && settingsRows(category, this).getOrNull(page.row) == Row.SettingsTile(SettingsInner.Add)
    val replaced = (page.inner as? SettingsInner.Folder)?.let { open -> folders.none { it.uri == open.uri } } == true
    if (page.inner != SettingsInner.Add && !onAddTile && !replaced) return next
    // A replacement may be a folder the library already read: Pick again named it, so it takes the focus.
    val added = folders.firstOrNull { new -> this.folders.none { it.uri == new.uri } }
        ?: folderFocus?.takeIf { replaced }?.let { chosen -> folders.firstOrNull { it.uri == chosen } }
        ?: return next
    val index = settingsTileIndex(category, SettingsInner.Folder(added.uri), next).takeIf { it >= 0 } ?: return next
    return next.copy(settings = page.copy(inner = null, row = index), folderFocus = null)
}

/**
 * Back from the RomM form once a server took the token: from Add, whose RomM row has gone,
 * the card returns to Library's shelf with RomM's tile focused, so the new source is in sight.
 */
fun SettingsPage.afterRommAdded(model: PickerModel): SettingsPage {
    if (inner != SettingsInner.Add) return this
    val category = settingsCategories(model).getOrNull(category) ?: return this
    val index = settingsRows(category, model).indexOfFirst(::opensRomm).takeIf { it >= 0 } ?: return this
    return copy(inner = null, row = index, onRows = true)
}

/** RomM's tile on Library's shelf. */
private fun opensRomm(row: Row): Boolean = row is Row.RommConnection

/**
 * Add with one way in, as once a RomM server is saved, is no page of its own: its tile does
 * what that row would. Null when Add has more than one row, or [row] is another tile.
 */
fun settingsTileShortcut(row: Row, model: PickerModel): Row? =
    (row as? Row.SettingsTile)?.takeIf { it.page == SettingsInner.Add }?.let { settingsInnerRows(it.page, model).singleOrNull() }

/** The tile on [category]'s shelf that opens [inner], or -1. */
fun settingsTileIndex(category: SettingsCategory, inner: SettingsInner, model: PickerModel): Int =
    settingsRows(category, model).indexOfFirst { (it is Row.SettingsTile && it.page == inner) || (it == Row.Systems && inner == SettingsInner.Systems) || (it is Row.RommConnection && inner == SettingsInner.Romm) }

/** How a tile's corner badge reads. */
enum class TileStatus {
    Fine,
    Attention,
}

/**
 * An emulator tile wears a check while all its rows are fine, and the not-syncing mark
 * while any says Not syncing or waits to be set up and a game on Home plays on it, as
 * [savesDue] counts. One no game on Home plays on has no saves at stake yet, so it wears
 * nothing until one does. A folder awaiting its restored grant wears Attention too, as
 * RomM does while it waits for a sign-in; other source tiles wear none.
 */
fun settingsTileStatus(row: Row, model: PickerModel): TileStatus? {
    // RomM waiting for a sign-in wears it too: its saves wait until then.
    if (row is Row.RommConnection) return TileStatus.Attention.takeIf { model.rommSignIn || model.librarySync == LibrarySync.RommUnreachable }
    val inner = (row as? Row.SettingsTile)?.page ?: return null
    if (inner is SettingsInner.Folder) return TileStatus.Attention.takeIf { model.folders.any { it.uri == inner.uri && it.pickAgain } }
    if (inner !is SettingsInner.Emulator) return null
    val needsYou = settingsInnerRows(inner, model).any { rowNeedsYou(it, model) }
    return when {
        !needsYou -> TileStatus.Fine.takeIf { model.playerSaves.firstOrNull { it.playerId == inner.key }?.folderHealthy == true }
        inner.key in model.boardEmulators -> TileStatus.Attention
        else -> null
    }
}

/**
 * True while an emulator's row says Not syncing, or the quiet Not set up of one no game on Home
 * plays on, or waits to be set up. Set up saves reads its steps' progress from this too.
 */
fun rowNeedsYou(row: Row, model: PickerModel): Boolean = when (row) {
    Row.RetroArchCores -> model.retroArch?.cores == null
    is Row.EdenFolder -> model.eden[row.playerId]?.fromRomm != true &&
        model.playerSaves.none { it.playerId == row.playerId && it.thorLinked }
    else -> (rowControl(row, model) as? RowControl.Value)?.let { it.attention || it.text == SaveSetupCopy.notSetUp } == true
}

/**
 * Where the D-pad goes in a card that leads with tiles. The tiles sit in a strip of
 * columns ([SettingsShelf]); the rows under them are one column. Left and right step a
 * column, keeping the line; Right into a shorter last column lands on its tile. Down from
 * a column's last tile goes to the rows, and Up from the first row lands on the bottom
 * tile of the first column on screen, [first]. Null means the move leaves the card: Left
 * from the first column.
 */
fun settingsFocusIndex(rows: List<Row>, index: Int, meaning: Meaning, first: Int = 0): Int? {
    if (rows.isEmpty()) return 0
    val current = index.coerceIn(0, rows.lastIndex)
    val tiles = rows.takeWhile { it.settingsTile() }.size
    val lines = SettingsShelf.lines(tiles)
    if (current >= tiles) {
        return when (meaning) {
            Meaning.MoveUp -> if (current == tiles && tiles > 0) {
                val column = first.coerceIn(0, SettingsShelf.columns(tiles) - 1)
                (column * lines + lines - 1).coerceAtMost(tiles - 1)
            } else (current - 1).coerceAtLeast(0)
            Meaning.MoveDown -> (current + 1).coerceAtMost(rows.lastIndex)
            else -> current
        }
    }
    val column = SettingsShelf.column(current, tiles)
    val line = SettingsShelf.line(current, tiles)
    val lastColumn = SettingsShelf.columns(tiles) - 1
    return when (meaning) {
        Meaning.MoveLeft -> if (column == 0) null else current - lines
        Meaning.MoveRight -> if (column == lastColumn) current else (current + lines).coerceAtMost(tiles - 1)
        Meaning.MoveUp -> if (line == 0) current else current - 1
        Meaning.MoveDown -> when {
            line < lines - 1 && current + 1 < tiles -> current + 1
            tiles < rows.size -> tiles
            else -> current
        }
        else -> current
    }
}

/**
 * The first column of [page]'s shelf on screen: following a focused tile only as far as
 * it must, else where the strip was, kept inside the shelf. A tile's page keeps the
 * shelf's place for the way back.
 */
fun shownShelfFirst(page: SettingsPage, model: PickerModel): Int {
    if (page.inner != null) return page.shelfFirst
    val tiles = settingsShown(page, model).second.takeWhile { it.settingsTile() }.size
    return if (page.onRows && page.row < tiles) SettingsShelf.follow(page.shelfFirst, SettingsShelf.column(page.row, tiles), tiles)
    else page.shelfFirst.coerceIn(0, SettingsShelf.lastFirst(tiles))
}

/**
 * The shelf after any change: a new category starts at its first column, the focus stays
 * on the tile it was on when the tiles reorder under it (as when an emulator's saves start
 * syncing and its tile leaves the front), and the strip follows the focus.
 */
fun retainSettingsShelf(previous: PickerModel, next: PickerModel): PickerModel {
    val page = next.settings ?: return next
    val was = previous.settings
    var settled = page
    if (was != null && was.category != page.category) settled = settled.copy(shelfFirst = 0)
    if (was != null && was.onRows && page.onRows && was.inner == null && page.inner == null &&
        was.category == page.category && was.row == page.row
    ) {
        // A tile, or a plugin's card: either keeps the focus when the list changes around it.
        val held = settingsShown(was, previous).second.getOrNull(was.row)?.takeIf { it.settingsTile() || it is Row.SettingsTile }
        val rows = settingsShown(page, next).second
        // A folder just added takes the focus on purpose ([withFolders]), even where its tile lands on the old tile's place.
        val added = (rows.getOrNull(page.row) as? Row.SettingsTile)?.page.let { it is SettingsInner.Folder && previous.folders.none { folder -> folder.uri == it.uri } }
        if (held != null && !added && rows.getOrNull(page.row) != held) {
            val moved = rows.indexOf(held)
            if (moved >= 0) settled = settled.copy(row = moved)
        }
    }
    settled = settled.copy(shelfFirst = shownShelfFirst(settled, next))
    return if (settled == page) next else next.copy(settings = settled)
}

/**
 * The shelf scrolled to [first] by a swipe. A focused tile the strip left behind gives its
 * place to the tile on its line in the nearest column still on screen.
 */
fun SettingsPage.scrolledShelf(first: Int, model: PickerModel): SettingsPage {
    if (inner != null) return this
    val tiles = settingsShown(this, model).second.takeWhile { it.settingsTile() }.size
    val start = first.coerceIn(0, SettingsShelf.lastFirst(tiles))
    if (!onRows || row >= tiles) return copy(shelfFirst = start)
    val column = SettingsShelf.column(row, tiles).coerceIn(start, start + SettingsShelf.shown - 1)
    val lines = SettingsShelf.lines(tiles)
    val focus = (column * lines + SettingsShelf.line(row, tiles)).coerceAtMost(tiles - 1)
    return copy(shelfFirst = start, row = focus)
}

/** The row the D-pad is on in the settings page, or null while the categories have it or the page is shut. */
fun settingsFocus(model: PickerModel): Row? {
    val page = model.settings?.takeIf { it.onRows } ?: return null
    return settingsShown(page, model).second.getOrNull(page.row)
}

/**
 * The page keeps its category when the list of categories changes under it, as when the
 * last emulator is uninstalled and Emulators leaves. A category that left drops the focus
 * back to the categories, at the same place.
 */
fun retainSettingsCategory(previous: PickerModel, next: PickerModel): PickerModel {
    val was = previous.settings ?: return next
    val page = next.settings ?: return next
    if (page.category != was.category) return next
    val held = settingsCategories(previous).getOrNull(was.category) ?: return next
    val now = settingsCategories(next)
    if (now.getOrNull(page.category) == held) return next
    val index = now.indexOf(held)
    val settled = if (index >= 0) page.copy(category = index)
        else page.copy(category = page.category.coerceIn(0, now.lastIndex.coerceAtLeast(0)), onRows = false, row = 0, inner = null)
    return next.copy(settings = settled)
}

/** Version reads Copied only until the focus leaves it. */
fun PickerModel.versionCopySettled(): PickerModel =
    if (versionCopied && settingsFocus(this) != Row.Version) copy(versionCopied = false) else this

/**
 * How a row shows its value on the right. A [Toggle] is a switch that A flips. A [Check]
 * marks a choice that A puts in or takes out, as a game in a collection. A [Choice]
 * reads ‹ value ›, and left and right step it. [Opens] leads somewhere else. [Value] is
 * plain text. Sliders draw their own row, so they show [None] here.
 */
sealed interface RowControl {
    data class Toggle(val on: Boolean) : RowControl
    data class Check(val on: Boolean, val some: Boolean = false) : RowControl
    /** [short] is what [value] shortens to where it does not fit, such as the emulator alone for "Default · X". */
    data class Choice(val value: String, val attention: Boolean = false, val short: String? = null) : RowControl
    data object Opens : RowControl
    /**
     * A state on the right. [opens] adds the way-in mark, for a row A takes somewhere, and
     * [healthy] leads it with the check, for a row that is as it should be.
     */
    data class Value(val text: String, val attention: Boolean = false, val opens: Boolean = false, val healthy: Boolean = false,
        /** In focus ink: something new to take, as a plugin's update. */
        val accent: Boolean = false,
        /** In full ink: a state that is under way, read over the fill that shows how far it has got. */
        val strong: Boolean = false) : RowControl
    data object None : RowControl
}

/** [value] is the row's [rowText] value, for a caller that already has it. */
fun rowControl(row: Row, model: PickerModel, value: String? = rowText(row, model).value): RowControl = when (row) {
    Row.AutomaticUpdates -> RowControl.Toggle(model.automaticUpdates)
    Row.IncludePrereleases -> RowControl.Toggle(model.includePrereleases)
    Row.Music -> RowControl.Toggle(model.music.enabled)
    Row.AddNewGames -> RowControl.Toggle(model.addNewToHome)
    // Android owns the switch: A opens its all-files page, and the switch shows what it says.
    Row.FindSaves, Row.FindGames -> RowControl.Toggle(model.allFilesGranted)
    Row.RecentOnHome -> RowControl.Toggle(model.recentOnHome)
    Row.FolderOnHome -> RowControl.Toggle(model.tileActions?.folderOnHome?.on == true)
    Row.Artwork -> RowControl.Toggle(model.artwork)
    // Paired, a switch A turns off; unpaired, a way in to the pairing code.
    is Row.PluginGrant -> RowControl.Toggle(model.apkPlugins.any { it.packageName == row.packageName && row.scope in it.granted })
    is Row.PluginRouting -> RowControl.Toggle(model.apkPlugins.any { it.packageName == row.packageName && it.useForMoonlight })
    // A does the row's own action, so it takes no way-in mark: nothing opens, and the value never shifts.
    // A copies the line for a bug report; the check says it took.
    Row.Version -> if (model.versionCopied) RowControl.Value(AboutCopy.copied, healthy = true) else RowControl.None
    is Row.PluginInstall -> model.pluginCatalog(row.packageName).let { catalog ->
        val action = ApkPluginCopy.action(catalog)
        action.value?.let { RowControl.Value(it, attention = action.attention, healthy = action.healthy, accent = action.fresh, strong = catalog.busy) }
            ?: RowControl.None
    }
    is Row.RecompRelease -> model.recompRelease(row.packageName).let { catalog ->
        val action = recompAction(catalog)
        value?.let { RowControl.Value(it, attention = action.attention, healthy = action.healthy, accent = action.fresh, strong = catalog.busy) }
            ?: RowControl.None
    }
    is Row.RecompAutoUpdate -> RowControl.Toggle(model.recompRelease(row.packageName).autoUpdate)
    // A linked emulator's row leads out to its store or site, so it wears the way-in mark.
    is Row.EmulatorRelease -> model.emulatorApp(row.packageName)?.let { app ->
        val catalog = model.emulatorRelease(row.packageName)
        val action = emulatorAction(app, catalog)
        value?.let { RowControl.Value(it, attention = action.attention, healthy = action.healthy, accent = action.fresh,
            strong = !app.linked && catalog.busy, opens = app.linked) }
    } ?: RowControl.None
    is Row.EmulatorAutoUpdate -> RowControl.Toggle(model.emulatorRelease(row.packageName).autoUpdate)
    // It opens another page in Settings, as a tile does.
    is Row.EmulatorAlternative -> RowControl.Opens
    // Never syncing is no fault to fix here, so it reads plainly; A says where the saves are.
    is Row.RecompSetup -> RowControl.Value("", opens = true)
    is Row.RecompSaves -> RowControl.Value(RecompCopy.savesNotSynced, opens = true)
    is Row.StreamHost -> if (model.streamHosts.any { it.key == row.key && it.paired }) RowControl.Toggle(true) else RowControl.Opens
    // RomM out of reach reads in the attention colour until a sync gets through.
    Row.SyncLibrary -> librarySyncValue(model)?.let { RowControl.Value(it, attention = it == Copy.rommUnreachable) } ?: RowControl.None
    // An emulator choice that is not installed reads in the attention colour, as Not syncing does.
    Row.OpenWith -> RowControl.Value(value.orEmpty(), attention = model.tileActions?.openWith?.missing == true, opens = true)
    Row.ChooseVersion -> RowControl.Value(value.orEmpty(), opens = true)
    Row.Dlc -> RowControl.Value(value.orEmpty(), opens = true)
    is Row.VersionFile -> RowControl.Value("", healthy = model.tileActions?.versionFile(row.id)?.selected == true)
    is Row.DlcFile -> RowControl.Toggle(model.tileActions?.dlcFile(row.id)?.selected == true)
    is Row.LaunchChoice -> RowControl.Value(
        value.orEmpty(),
        healthy = model.tileActions?.openWith?.selected.let { selected ->
            if (selected == null) row.choice == null else row.choice?.samePlayer(selected) == true
        },
    )
    is Row.SystemPlayer -> model.systemPlayers.firstOrNull { it.platformId == row.platformId }?.choice.let { choice ->
        RowControl.Choice(value.orEmpty(), attention = choice?.missing == true, short = choice?.shortValue())
    }
    in choiceRows -> RowControl.Choice(value.orEmpty())
    Row.MusicVolume, Row.Brightness, Row.BottomBrightness -> RowControl.None
    // Root is the plugin's to get, so it reads as something to do; A asks the plugin again.
    is Row.DeviceRoot -> value?.takeIf { it.isNotEmpty() }?.let { RowControl.Value(it, attention = true) } ?: RowControl.None
    is Row.Collection -> model.tileActions?.collections?.firstOrNull { it.folderId == row.folderId }.let { RowControl.Check(it?.member == true, it?.some == true) }
    Row.EditHome, Row.Folders, Row.Hidden, Row.AddToCollection, is Row.RommConnection,
    Row.AddFolder, Row.AddRomm, Row.SetAsHome, Row.DefaultHomeApp, Row.AndroidSettings, Row.Licenses, is Row.WhatsNew, is Row.SettingsTile,
    Row.Backup, is Row.PickFolderAgain, Row.Systems, is Row.EditRomm, Row.SignInRomm,
    -> RowControl.Opens
    Row.Storage -> value?.let { RowControl.Value(it, attention = model.storageInternal?.attention == true, opens = true) } ?: RowControl.Opens
    Row.SaveSetup -> value?.let { RowControl.Value(it, attention = true, opens = true) } ?: RowControl.Opens
    // An emulator's own rows each open something: a state, the check once it is as it should be,
    // and the way-in mark, so the one row on the page says what A does.
    is Row.SaveCheck, is Row.PlayerSave, is Row.HostedSaves, is Row.SaveSync, is Row.PlayerSetup, is Row.ThorSetup, is Row.SaveSetting,
    Row.RetroArchCores, is Row.EdenFolder, is Row.EdenUser,
    -> value?.takeIf { it.isNotEmpty() }?.let { RowControl.Value(it, attention = emulatorRowAttention(row, model, it), opens = true, healthy = emulatorRowHealthy(row, model)) }
        ?: RowControl.Opens
    else -> value?.takeIf { it.isNotEmpty() }?.let {
        RowControl.Value(it, attention = (it == Copy.notSyncing || it == Copy.savesNotSyncing) &&
            (row is Row.PlayerSave || row is Row.HostedSaves || row is Row.SaveSync || row is Row.PlayerSetup || row is Row.EdenUser || row is Row.EdenFolder))
    } ?: RowControl.None
}

/**
 * The amber of a row whose saves can't reach RomM yet, and of RetroArch's cores while Foldcade
 * can't see them, as their tile's not-syncing mark promises. Read from the row's own value, so
 * it never asks [rowNeedsYou], which asks this.
 */
private fun emulatorRowAttention(row: Row, model: PickerModel, value: String): Boolean = when (row) {
    Row.RetroArchCores -> model.retroArch?.cores == null
    is Row.ThorSetup -> false
    is Row.PlayerSetup -> value == Copy.notDone || value == Copy.notSyncing
    // An incident lights the folder and what the check found, each in its own words.
    is Row.PlayerSave, is Row.HostedSaves, is Row.SaveCheck -> value == Copy.notSyncing || value == Copy.savesNotSyncing ||
        model.playerSaves.firstOrNull { it.playerId == emulatorRowPlayer(row) }?.incident != null
    else -> value == Copy.notSyncing
}

private fun emulatorRowPlayer(row: Row): String? = when (row) {
    is Row.PlayerSave -> row.playerId
    is Row.HostedSaves -> row.playerId
    is Row.SaveCheck -> row.playerId
    else -> null
}

private val PlayerSaveSetting.peanutsSyncActive: Boolean
    get() = playerId == PEANUTS_ID && chosen && saveSyncing && incident == null &&
        location !is LocationFact.Missing && location !is LocationFact.Mismatch

private val PlayerSaveSetting.folderHealthy: Boolean
    get() = if (playerId == PEANUTS_ID) peanutsSyncActive else location is LocationFact.Verified

/** The check: the save folder held, the hosted folder or card in use, the cores seen, Eden's files held, Azahar set for both screens. */
private fun emulatorRowHealthy(row: Row, model: PickerModel): Boolean {
    val setting = { id: String -> model.playerSaves.firstOrNull { it.playerId == id } }
    return when (row) {
        is Row.PlayerSave -> setting(row.playerId)?.let { it.chosen && it.incident == null && it.folderHealthy } == true
        is Row.HostedSaves -> setting(row.playerId)?.let { it.hostedInUse && it.incident == null && it.location is LocationFact.Verified } == true
        is Row.SaveSync -> setting(row.playerId)?.let { it.saveSyncing && it.incident == null && it.location is LocationFact.Verified } == true
        is Row.SaveSetting -> model.fixStatuses[row.pkg]?.right == true &&
            emulatorShelf(model).firstOrNull { row in it.rows }?.rows?.none { it !is Row.SaveSetting && rowNeedsYou(it, model) } == true
        is Row.ThorSetup -> setting(row.playerId)?.thorSetup?.status == ThorSetupStatus.Applied
        Row.RetroArchCores -> model.retroArch?.cores != null
        is Row.EdenFolder -> model.eden[row.playerId]?.fromRomm == true
        else -> false
    }
}

/** What the tile that opens an inner page is called: a folder's own name, else the page's title. */
fun settingsTileLabel(inner: SettingsInner, model: PickerModel): String = when (inner) {
    is SettingsInner.Folder -> model.folders.firstOrNull { it.uri == inner.uri }?.label.orEmpty()
    // A registry plugin's tile says its short name; its page says the full one.
    is SettingsInner.PluginCatalog -> PluginRegistry.source(inner.packageName)?.name ?: settingsInnerTitle(inner, model)
    is SettingsInner.ApkPlugin -> PluginRegistry.source(inner.packageName)?.name
        // Its debug build often sits beside the release, so its tile says which it is.
        ?: PluginRegistry.sourceOrDebug(inner.packageName)?.name?.let(ApkPluginCopy::debugName)
        ?: settingsInnerTitle(inner, model)
    else -> settingsInnerTitle(inner, model)
}

/** A picked media tree's page title: its name, with its purpose made clear. */
fun libraryFolderLabel(name: String, artAndInfo: Boolean): String =
    if (artAndInfo) "$name · ${SettingsCopy.artAndInfo}" else name

/**
 * The line under a folder page's name: where the folder is, how many games it brings, and
 * art and info when it brings those beside its games. A media-only folder's title already says so.
 */
fun libraryFolderDetail(folder: LibraryFolder): String? = listOfNotNull(
    // A folder at the top of its storage is named by its path, so the path says nothing more.
    folder.path?.ifEmpty { null }?.takeIf { it != folder.label },
    // "0 games" too: a folder that brings nothing says so. A folder of art alone is titled for that.
    folderCountLine(folder.games).takeIf { !folder.artAndInfo },
    SettingsCopy.artAndInfo.takeIf { folder.media && !folder.artAndInfo },
).joinToString(" · ").ifEmpty { null }

/** The line under an inner page's name, or null for a page that has none. */
fun settingsInnerDetail(inner: SettingsInner, model: PickerModel): String? = when (inner) {
    is SettingsInner.PluginCatalog -> PluginRegistry.source(inner.packageName)?.detail
    is SettingsInner.Recomp -> model.recomp(inner.packageName)?.let {
        when {
            it.unavailableReason != null -> "Unavailable\n${it.unavailableReason}"
            it.experimental -> "Expect bugs. Keep a save backup."
            else -> it.system
        }
    }
    is SettingsInner.EmulatorApp -> model.emulatorApp(inner.packageName)?.let {
        it.unavailableReason ?: EmulatorAppCopy.otherEdition(it.shortTitle).takeIf { _ -> it.otherBuildOnly(model) }
            ?: (if (it.beta) EmulatorAppCopy.experimentalBeta(it.systems, it.shortTitle) else EmulatorAppCopy.experimental(it.systems))
                .takeIf { _ -> it.experimental }
            ?: it.systems.ifBlank { null }
    }
    is SettingsInner.ApkPlugin -> when {
        model.apkPlugins.any { it.packageName == inner.packageName && !it.supported } ->
            if (model.apkPlugins.any { it.packageName == inner.packageName && it.device != null }) DeviceCopy.unsupported else ApkPluginCopy.unsupported
        // A registry plugin, or its own debug build, says what it does; another plugin says nothing it may not do.
        else -> PluginRegistry.sourceOrDebug(inner.packageName)?.detail
    }
    SettingsInner.Romm -> rommPageDetail(model)
    is SettingsInner.Folder -> model.folders.firstOrNull { it.uri == inner.uri }?.let(::libraryFolderDetail)
    // An unpaired computer's tile is dim; its page says why, and its one row pairs it.
    is SettingsInner.Host -> model.streamHosts.firstOrNull { it.key == inner.key }?.let { if (it.paired) Copy.hostPaired else Copy.hostNotPaired }
    else -> null
}

/** The line under RomM's page name: the server it reads, without its scheme. */
fun rommPageDetail(model: PickerModel): String? = model.rommHost?.ifBlank { null }
