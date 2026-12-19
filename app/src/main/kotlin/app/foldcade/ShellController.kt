package app.foldcade

import app.foldcade.plugins.gbads.DualScreenPlayer
import app.foldcade.language.settingGuidance
import app.foldcade.language.settingFix
import app.foldcade.language.setupPackage
import app.foldcade.plugins.emulators.M64PlusPlayer
import app.foldcade.language.playScreen
import app.foldcade.language.HomeUndo
import app.foldcade.language.pluginCatalog
import app.foldcade.language.openSettings
import app.foldcade.language.folded
import app.foldcade.language.opened
import app.foldcade.language.refreshed
import app.foldcade.language.SAME_PREFIX
import app.foldcade.language.SameSource
import app.foldcade.language.foldSameGames
import app.foldcade.language.sameGameIds
import app.foldcade.language.sameKey
import app.foldcade.language.StorageCapacity
import app.foldcade.language.StoragePage
import app.foldcade.language.StorageStatus
import app.foldcade.language.StorageTab
import app.foldcade.language.openStorage
import app.foldcade.language.storageDeleteIds
import app.foldcade.language.DeleteHold
import app.foldcade.language.Row
import app.foldcade.language.promptKeyOf
import app.foldcade.language.HOME_ALL
import app.foldcade.language.HOME_ANDROID_GAMES
import app.foldcade.language.HOME_ANDROID_APPS
import app.foldcade.language.HOME_RECENT
import app.foldcade.language.HOME_ROOT
import app.foldcade.language.androidFolderOf
import app.foldcade.language.groupOnHome
import app.foldcade.language.ArtMatch
import app.foldcade.language.ArtKind
import app.foldcade.language.ArtPickerState
import app.foldcade.language.IconPick
import app.foldcade.language.collectionLook
import app.foldcade.language.BulkAction
import app.foldcade.language.HomeSelection
import app.foldcade.language.TileActions
import android.util.Log
import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.Player
import app.foldcade.api.plugin.PluginException
import app.foldcade.plugins.romm.rommGameFiles
import app.foldcade.plugins.romm.rommUsesPlaylist
import kotlinx.coroutines.sync.withLock
import app.foldcade.api.plugin.canonicalPlatformId
import app.foldcade.language.PlayerChoiceRow
import app.foldcade.language.SystemPlayerChoice
import app.foldcade.plugins.recomp.RecompCatalog
import app.foldcade.plugins.recomp.RecompPlayer
import app.foldcade.plugins.retroarch.RetroArchPlayer
import app.foldcade.api.plugin.GameActivity
import app.foldcade.api.plugin.Platform
import app.foldcade.api.plugin.SaveFolderHolder
import app.foldcade.api.plugin.SaveSyncState
import app.foldcade.api.plugin.SaveDeclaration
import app.foldcade.language.SaveStatus
import app.foldcade.language.*
import app.foldcade.api.plugin.SyncOutcome
import app.foldcade.api.plugin.SyncResult
import app.foldcade.artwork.ArtQuery
import app.foldcade.localfolder.LocalFolderBackend
import app.foldcade.plugins.droiddeck.DroidDeckLibrary
import app.foldcade.plugins.droiddeck.droidDeckSteamAppId
import app.foldcade.plugins.gamenative.GameNativeLibrary
import app.foldcade.plugins.gamenative.steamAppId
import app.foldcade.plugins.moonlight.MoonlightLibrary
import app.foldcade.plugins.moonlight.MoonlightPlatform
import app.foldcade.plugins.moonlight.isMoonlightRemoteKey
import app.foldcade.host.PluginHost
import app.foldcade.language.FoldNotice
import app.foldcade.language.FindEntry
import app.foldcade.language.FindKind
import app.foldcade.language.downloadFacts
import app.foldcade.language.StreamHostSetting
import app.foldcade.language.streamHostLine
import app.foldcade.language.HintKey
import app.foldcade.language.HomeKeys
import app.foldcade.language.libraryFindFilter
import app.foldcade.language.PanelLevel
import app.foldcade.language.collectionRows
import app.foldcade.language.tileMenu
import app.foldcade.language.findKeyboardHints
import app.foldcade.language.findResultHints
import app.foldcade.language.KeyFocus
import app.foldcade.language.brightnessPrompt
import app.foldcade.language.brightnessLinked
import app.foldcade.language.brightnessSplit
import app.foldcade.language.brightnessPosition
import app.foldcade.language.settingsCategories
import app.foldcade.language.scrolledShelf
import app.foldcade.language.withFolders
import app.foldcade.language.BackgroundMotion
import app.foldcade.language.ConnectField
import app.foldcade.language.SidePanel
import app.foldcade.language.ConnectKind
import app.foldcade.language.afterRommAdded
import app.foldcade.language.PairingCode
import app.foldcade.language.openRommSignIn
import app.foldcade.language.Chrome
import app.foldcade.language.Copy
import app.foldcade.language.DialogButton
import app.foldcade.language.DialogKind
import app.foldcade.language.DialogState
import app.foldcade.language.HomeGrid
import app.foldcade.language.HoldDrop
import app.foldcade.language.LaunchableApp
import app.foldcade.language.Effect
import app.foldcade.language.atRoot
import app.foldcade.language.FindCopy
import app.foldcade.language.EmptyGrid
import app.foldcade.language.GridFocus
import app.foldcade.language.actionRows
import app.foldcade.language.chordIndex
import app.foldcade.language.GridKind
import app.foldcade.language.HeroFolder
import app.foldcade.language.HIDDEN_HERO_KEY
import app.foldcade.language.MARK_HIDDEN
import app.foldcade.language.folderCount
import app.foldcade.language.FoundFolderCopy
import app.foldcade.language.HeroItem
import app.foldcade.language.HeroSubject
import app.foldcade.language.HomeFolder
import app.foldcade.language.HomeItem
import app.foldcade.language.HomeKind
import app.foldcade.language.isApp
import app.foldcade.language.HomePlatform
import app.foldcade.language.androidHomeId
import app.foldcade.language.bucketMark
import app.foldcade.language.homeGameId
import app.foldcade.language.homeGameKey
import app.foldcade.language.Motion
import app.foldcade.language.SyncMark
import app.foldcade.language.pendingGameTitle
import app.foldcade.language.BackupCopy
import app.foldcade.language.cancellableTransfer
import app.foldcade.language.DownloadTiming
import app.foldcade.language.TileActivity
import app.foldcade.language.PlayKey
import app.foldcade.language.resolvePlatform
import app.foldcade.language.kitMark
import app.foldcade.language.HomeMusicSetting
import app.foldcade.language.MusicTrack
import app.foldcade.language.offeredMusicTracks
import app.foldcade.language.selectedMusicTrack
import app.foldcade.language.HostScreen
import app.foldcade.language.LibraryFolder
import app.foldcade.language.Meaning
import app.foldcade.language.MotionSpeed
import app.foldcade.language.GridStrip
import app.foldcade.language.scrolledTo
import app.foldcade.language.draggedTo
import app.foldcade.language.shownFirstColumn
import app.foldcade.language.PromptKey
import app.foldcade.language.RemoveVerb
import app.foldcade.language.ThorStyle
import app.foldcade.language.actionFaces
import app.foldcade.language.faceMapWithConfirm
import app.foldcade.language.offerButtonCalibration
import app.foldcade.language.resolveFaceMap
import app.foldcade.language.PickerModel
import app.foldcade.language.PlayerSaveSetting
import app.foldcade.language.FolderPick
import app.foldcade.language.advanceSaveSetup
import app.foldcade.language.noteSaveSetup
import app.foldcade.language.openSaveSetup
import app.foldcade.language.saveSetupWanted
import app.foldcade.language.EdenSetting
import app.foldcade.language.RetroArchSetting
import app.foldcade.language.Side
import app.foldcade.language.SignedInBackend
import app.foldcade.language.connectFields
import app.foldcade.language.displaySource
import app.foldcade.language.focusAndActivateDialog
import app.foldcade.language.finishIslandRetire
import app.foldcade.language.replaceIsland
import app.foldcade.language.findGamesPrompt
import app.foldcade.language.addGamesDialog
import app.foldcade.language.noLibraryActions
import app.foldcade.language.retroArchCoresFirstDialog
import app.foldcade.language.RomFolderOffer
import app.foldcade.language.homePrompt
import app.foldcade.language.panelRows
import app.foldcade.language.previewDialogState
import app.foldcade.language.shouldOfferUsageAccess
import app.foldcade.language.usageAccessPrompt
import app.foldcade.language.reduce
import app.foldcade.language.signInAgainPrompt
import app.foldcade.language.onShownScreens
import app.foldcade.romm.cleartextCredentialWarning
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.coroutines.cancellation.CancellationException

private const val HOME_RETURN_WAIT_MS = 30_000L
private const val ADD_GAMES_HERO = "add-games"

/** Home's Add games tile and its top screen wear the plus Settings › Library's Add wears. */
internal const val ADD_GAMES_GLYPH = "control.add"

/** How long after a landing a Home recall counts as the same press reaching the other screen. */
private const val HOME_RECALL_ECHO_MS = 1_000L

class ShellController(
    private val store: SessionStore,
    private val plugins: PluginHost,
    private val onMusic: (HomeMusicSetting) -> Unit = {},
    private val onTheme: (Int) -> Unit = {},
    private val themeNames: List<String> = listOf(Copy.builtIn),
    private val themeMotions: List<BackgroundMotion> = listOf(BackgroundMotion.Off),
    private val themeIds: List<String> = themeNames,
    private val backgroundChoices: List<app.foldcade.language.BackgroundChoice>? = null,
    private val cue: (themeIndex: Int, slot: String) -> Boolean = { _, _ -> false },
    private val bareTick: () -> Unit = {},
    private val homeTracks: List<MusicTrack> = emptyList(),
    private val themeTracks: List<MusicTrack?> = emptyList(),
    private val lastPlayedMillis: (String) -> Long? = { null },
    /** Every tile with play here, read once per count rather than once per catalog game. */
    private val playedTiles: () -> Collection<String> = { emptyList() },
    /** A game's total play time, which a folder sorted by Most played orders by. */
    private val playMillis: (String) -> Long? = { null },
    /** Delete shortcut was confirmed. The app drops its pinned shortcut. */
    private val onMoonlightRemoved: (remoteKey: String) -> Unit = {},
    private val apkMoonlightPlayer: (gameId: String) -> Player? = { null },
    /** Delete shortcut was confirmed. The app drops its pinned shortcut. */
    private val onDroidDeckRemoved: (remoteKey: String) -> Unit = {},
    private val onGameNativeRemoved: (remoteKey: String) -> Unit = {},
    /** The R1 slider moved to this position. The app stores it. */
    private val onBrightness: (position: Int) -> Unit = {},
    private val onArtApply: (String, ArtKind, String?) -> Unit = { _, _, _ -> },
    private val savedArtMatch: (String) -> ArtMatch? = { null },
    private val onArtMatch: (String, ArtMatch) -> Unit = { _, _ -> },
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
    /** Copies were folded into new tiles: tile id to its copies, first preferred. The app moves their art. */
    private val onSameGames: (Map<String, List<String>>) -> Unit = {},
    /** "0.1.2 (230)", read from the installed package. Settings › About shows it. */
    private val appVersion: String = "",
    private val onSaveHealthChanged: (Map<String, String>) -> Unit = {},
    private val onSavePickerClosed: () -> Unit = {},
    /** How Android's picker opens on a player's save folder, for Set up saves. */
    private val saveFolderPick: (Player) -> FolderPick = { FolderPick.Browse },
    /** A restored setup has its own one-time list of remaining sign-in and folder steps. */
    private val restoreResultPending: () -> Boolean = { false },
    /** Both folder scan paths notify the aggregate PC catalogs after the last pending tree clears. */
    private val onRestoreFoldersConnected: () -> Unit = {},
    /** Already loaded play history; resolving a launch wait must never read the disk. */
    private val rememberedPlayName: (String) -> String? = { null },
) {
    var artPicker by mutableStateOf<ArtPickerState?>(null)
        private set

    /** Find, open over the grid, which stays as it was under it. Null while it is closed. */
    var find by mutableStateOf<FindSession?>(null)
        private set

    /**
     * Counts Home's catalog merges. Art looked up from a tile (Storage's rows) keys on it, so a row drawn before
     * the catalog arrived looks again rather than keeping the placeholder it saw first. Declared here, before init merges.
     */
    var homeCatalogEpoch by mutableStateOf(0)
        private set

    /** Counts Show on Home landings. The grid's ring bursts on the focused tile at each new one. */
    var revealPulse by mutableStateOf(0)
        private set

    /** The last landing a ring burst for. A ring drawn later, as after a game, does not burst again. */
    private var revealBurst = 0

    /**
     * True once for each Show on Home landing: for the first grid ring to see it, which is the
     * new one drawn as Find closes, when it was Find that went there.
     */
    fun takeRevealBurst(): Boolean {
        if (revealPulse == revealBurst) return false
        revealBurst = revealPulse
        return true
    }
    private var keptArtTarget: Pair<String, GridFocus>? = null

    /**
     * The game whose name card R3 opened to its summary, by hero key. Moving to another game, or B,
     * folds it, so each game starts closed ([Meaning.Info]).
     */
    var summaryOpenFor by mutableStateOf<String?>(null)
        private set

    /** The hero's game that has a summary to show, by key, while the hero draws it. See [offerSummary]. */
    var summaryOffered by mutableStateOf<String?>(null)
        private set

    /** Each drawn hero's offer, newest last. */
    private val summaryOffers = LinkedHashMap<Any, String?>()

    /**
     * A hero says which game it could open to a summary, or none. Two heroes can be drawn while
     * one crossfades into the other, so each takes back only its own offer ([withdrawSummary]).
     */
    fun offerSummary(owner: Any, key: String?, pending: Boolean = false) {
        // Keep the last hint while the next hero/details resolve. Activation still requires its key.
        if (pending) return
        if (summaryOffers.keys.lastOrNull() !== owner || summaryOffers[owner] != key) {
            summaryOffers.remove(owner)
            summaryOffers[owner] = key
        }
        if (summaryOffered != key) summaryOffered = key
    }

    /** The hero [owner] leaves. The offer of a hero still drawn stands. */
    fun withdrawSummary(owner: Any) {
        summaryOffers.remove(owner)
        val left = summaryOffers.values.lastOrNull()
        if (summaryOffered != left) summaryOffered = left
    }

    /** The grid rests on the focused game with nothing over it, as the hero's card needs to open. */
    fun summaryResting(): Boolean = model.dialog == null && model.panel == null && !model.connectOpen &&
        model.focus.chrome == null && model.settings == null && model.playActivity == null && model.gameAbout == null &&
        model.savePicker == null && model.saveSetup == null && model.saveConflict == null && find == null &&
        typing() == null && folderIconPick() == null && artPicker == null &&
        homeKeys().let { it == HomeKeys.Idle || it == HomeKeys.AllLibrary }

    /** R3 has something to open: the hero holds the focused game's summary and the grid rests on it. */
    fun offersInfo(): Boolean = summaryOffered != null && summaryOffered == focusedHero()?.key && summaryResting()

    /** The hint holds its place during a focus change; R3 never opens the outgoing game's summary. */
    fun offersInfoHint(): Boolean = summaryOffered != null && summaryResting()

    /** The name card shows the focused game's summary now. */
    fun summaryShown(): Boolean = summaryOpenFor != null && summaryOpenFor == summaryOffered && offersInfo()

    private fun closeArtAfterFocusChange() {
        val state = artPicker ?: return
        val focused = focusedGame()
        val retained = keptArtTarget?.takeIf { it.second == model.focus && focused?.id.isNullOrEmpty() }?.first
        val game = retained?.let { homeShelf(home.faceOf(it)) } ?: focused
        if (model.focus.chrome != null || game?.let(::artQuery)?.key != state.gameId) artPicker = null
    }

    fun artCandidates(state: ArtPickerState, loadingResult: Boolean = true) {
        closeArtAfterFocusChange()
        val current = artPicker ?: return
        if (current.gameId == state.gameId && current.kind == state.kind && current.match?.id == state.match?.id) {
            artPicker = if (loadingResult) state.copy(preview = current.preview, currentArt = current.currentArt) else state
        }
    }

    fun artCurrent(gameId: String, art: Map<ArtKind, String>) {
        val state = artPicker?.takeIf { it.gameId == gameId } ?: return
        artPicker = state.withCurrent(art)
    }

    fun artMatches(gameId: String, matches: List<ArtMatch>, error: Boolean = false) {
        closeArtAfterFocusChange()
        val state = artPicker?.takeIf { it.gameId == gameId } ?: return
        val choices = (listOfNotNull(state.match) + matches).distinctBy { it.id }.take(8)
        artPicker = state.copy(matches = choices, match = state.match ?: choices.firstOrNull(), findingMatches = false,
            loading = choices.isNotEmpty(), error = error)
    }

    fun artInput(meaning: Meaning) {
        closeArtAfterFocusChange()
        val state = artPicker ?: return
        when (meaning) {
            Meaning.Back, Meaning.CancelHold -> artPicker = null
            Meaning.Activate -> state.focused?.let {
                if (it.url == state.currentArt[state.kind]) return
                state.match?.takeIf { it != savedArtMatch(state.gameId) }?.let { onArtMatch(state.gameId, it) }
                onArtApply(state.gameId, state.kind, it.url)
            }
            Meaning.ActivateBottom -> {
                state.match?.takeIf { it != savedArtMatch(state.gameId) }?.let { onArtMatch(state.gameId, it) }
                onArtApply(state.gameId, state.kind, null)
                artPicker = state.copy(preview = false)
            }
            else -> {
                val next = state.navigate(meaning)
                next.match?.takeIf { it != state.match }?.let { onArtMatch(state.gameId, it) }
                artPicker = next
            }
        }
    }

    private var installed: List<LaunchableApp> = emptyList()
    private var installedAppChoices: List<app.foldcade.language.Row.LaunchChoice> = emptyList()
    /**
     * The emulators on the device, so the hero can tell which one a game opens in without
     * asking Android while it draws. State, so a hero already drawn follows an install.
     */
    private var installedPlayers by mutableStateOf<Set<String>>(emptySet())
    private var playerPackages: Set<String> = emptySet()
    /** Each copy's id to the tile a game several libraries have is shown as. */
    private var sameAliases: Map<String, String> = store.sameGames()
        set(value) {
            field = value
            foldGeneration++
        }

    /**
     * Counts each change to how copies fold into tiles. It moves the moment the aliases do,
     * before any model is published, so a history read for the new fold is never the old one's.
     */
    var foldGeneration = 0
        private set

    /** What [foldSameGames] knows of each library game, by its own home id. */
    private val sameSources = HashMap<String, SameSource>()

    /** Each folded tile's copies listed now, first preferred. */
    private var sameCopies: Map<String, List<String>> = emptyMap()

    // A board from before collections is kept as it was before this release first rewrites it.
    private val home = store.run {
        keepHomeBoardBeforeCollections()
        HomeSession(homeBoardRaw(), sameGames = sameAliases, rememberedName = ::rememberedRommName).also { session ->
            session.restoredGaps = restoreHolds().sources.keys
            // Apps a release with Android shelves hid there are hidden on Home, the one Hidden place.
            val hidden = takeShelfHiddenApps()
            hidden.forEach { session.hide(androidHomeId(it)) }
            if (hidden.isNotEmpty()) saveHomeBoard(session.encoded())
        }
    }
    private var libraryItems: List<HomeItem> = emptyList()

    /** Libraries that have reported their games since launch. Until then their home tiles are kept. */
    private val settledLibraries = mutableSetOf<String>()
    private var restoreHolds = store.restoreHolds()
    private var restoreReportSerial = 0L
    private val restoreReports = mutableMapOf<String, Long>()
    private var forgottenHold: Triple<String, Set<String>, Long>? = null
    private var undoHold: Pair<HomeUndo, Triple<String, Set<String>, Long>>? = null

    /** Only a connected catalog's successful listing counts; dropping a source never does. */
    fun reportRestoreSources(sources: Set<String>) {
        sources.forEach { restoreReports[it] = ++restoreReportSerial }
        restoreHolds = store.updateRestoreHolds { it.reported(sources) }
        // Keep the rendering guard for this process: an edit can defer the catalog merge
        // until its move ends, even though the source has now answered durably.
    }

    fun reportRestoreFolders(trees: Set<String>) {
        updateRestoreFolders {
            reportRestoreSources(trees.mapTo(mutableSetOf()) { "folder:$it" } + "local-folder")
            store.reportRestoreFolders(trees)
        }
    }

    /** Forgetting a pending folder completes that restore step just as a finished scan does. */
    fun removeFolderTree(uri: String) {
        updateRestoreFolders {
            store.removeFolderTree(uri)
            reportRestoreSources(setOf("folder:$uri"))
            setFolders(store.libraryFolders())
        }
    }

    /** The Y heading for a held gap; ordinary empty slots keep their existing title. */
    fun restoredGapTitle(): String? {
        val index = (model.panel?.grid ?: model.focus).cellIndex
        return restoredGapTitle(index)
    }

    /** What the restored gap at [index] waits for, or null when no restored game is held there. */
    private fun restoredGapSources(index: Int): Set<String>? {
        if (!showingHome()) return null
        val id = home.restoredGapAt(index) ?: return null
        return store.restoreHolds().sources[id]
    }

    /** True while the restored gap at [index] waits for RomM, and RomM for a sign-in: A signs in there. */
    fun gapNeedsSignIn(index: Int = model.focus.cellIndex): Boolean =
        model.rommSignIn && restoredGapSources(index)?.contains(RommCredentials.PLUGIN_ID) == true

    private fun restoredGapTitle(index: Int): String? {
        val sources = restoredGapSources(index) ?: return null
        val folders = (store.libraryFolders().associate { it.uri to it.label } + store.restoreFolders().associate { it.uri to it.name })
        val computers = store.moonlightHostNames() + moonlightHosts.mapValues { it.value.name } + model.streamHosts.associate { it.key to it.name }
        return app.foldcade.language.restoreWaitingTitle(sources, folders, computers)
    }

    private fun updateRestoreFolders(change: () -> Unit) {
        val hadMissing = store.restoreFolders().isNotEmpty()
        change()
        if (hadMissing && store.restoreFolders().isEmpty()) onRestoreFoldersConnected()
    }

    /** An incomplete forest says nothing about games on an unmounted card. */
    fun finishFolderReport(complete: Boolean, trees: Set<String>, empty: Boolean, platforms: List<Platform>): Boolean {
        if (!complete) return false
        reportRestoreFolders(trees)
        if (empty) ingestLibrary("local-folder", emptyList(), platforms)
        return true
    }
    private var moonlightSettled = false
    private var droidDeckSettled = false
    private var installedAppsSettled = false
    private val libraryGames = HashMap<String, Game>()
    private var extraPlatforms: List<HomePlatform> = emptyList()

    private data class HomeReturn(val id: String, val ready: Boolean, val untilMillis: Long)

    // A cold Home waits briefly for the remembered tile's library, until the user takes over.
    private var homeReturn = store.pendingHomeGame()?.let { HomeReturn(it, true, nowMillis() + HOME_RETURN_WAIT_MS) }
    private var ignoreReturnRepeats = homeReturn != null

    /** When a return last put the cursor on its game, so the same recall reaching the other screen leaves it there. */
    private var homeLandedAt: Long? = null

    /** Platform names a library listed, by platform id. Used when nothing else names it. */
    private val listedPlatformNames = HashMap<String, String>()

    /** A pin-first game's export must inherit Delete shortcut, including merges before Android answers. */
    private val deletedGameNativeExports = mutableSetOf<String>()

    private var committedHome: String? = store.homeBoardRaw()
    private var saveHealthReady = false
    private var current by mutableStateOf(initial())

    /** The emulators Home's games play on, see [PickerModel.boardEmulators]. */
    private var boardEmulators: Set<String> = emptySet()

    /**
     * Every change keeps the columns the grid showed, so the next focus scrolls only as far as it must.
     * A change that scrolls the strip itself, as a swipe does, keeps where it put it.
     */
    var model: PickerModel
        get() = current
        private set(next) {
            val previousPanelSide = current.panel?.side
            val wasHokkaido = current.settings?.inner == SettingsInner.Emulator("hokkaido")
            val returnedToStorage = next.storage != null && current.savePicker != null && next.savePicker == null
            val changedView = next.homeGrid != current.homeGrid || next.libraryGrid != current.libraryGrid ||
                next.gridKind != current.gridKind || next.layout != current.layout ||
                (next.settings != null && current.settings == null) ||
                (next.playActivity != null && current.playActivity == null) ||
                (next.gameAbout != null && current.gameAbout == null) ||
                (next.connectOpen && !current.connectOpen)
            val prepared = if (home.selection != null && changedView) {
                home.finishSelection()
                commitHome(catalog = true)
                if (next.libraryGrid) next else withShelf(next)
            } else next
            val previewed = if (shelfPreview > 0 || current.playerSaves.any { it.playerId.startsWith("preview.") }) ShelfPreview.apply(prepared, shelfPreview) else prepared
            // Home's emulators go in before the pages settle, so Set up saves re-ranks the moment they change.
            val stable = app.foldcade.language.retainSaveSetup(current,
                app.foldcade.language.retainSettingsShelf(current, app.foldcade.language.retainSettingsCategory(current,
                    app.foldcade.language.retainMenuRows(current, previewed.copy(boardEmulators = boardEmulators)))))
                // Off the dark screen, and off one a game holds.
                .onShownScreens { store.session.pageAvailable(it.panel()) }
                .let(::withPlayCalendar)
            // A session's or a move's hold lives on Play activity, which has no menu: the page changing cancels it.
            // A folder's Remove lives on its Settings page: the page moving cancels it.
            val settingsHold = current.deleteHold?.row is Row.ForgetFolder
            val storageHold = current.deleteHold?.row as? Row.StorageDelete
            val holdMoved = if (storageHold != null) {
                val before = current.storage
                // The page as it will show: moved off a dark screen, or one a game holds, the hold is on a screen that changed.
                val after = stable.storage
                after == null || before == null || after.tab != before.tab || after.focus != before.focus ||
                    after.checked != before.checked || after.screen != before.screen || app.foldcade.language.storageCovered(next) ||
                    after.rows.filter { it.id in storageHold.ids } != before.rows.filter { it.id in storageHold.ids }
            } else if (current.deleteHold?.row in pageHolds) next.playActivity != current.playActivity
                else if (settingsHold) next.settings != current.settings
                else next.panel == null || next.panel != current.panel
            val canceled = current.deleteHold != null && (holdMoved || next.dialog != null || (!settingsHold && next.settings != null) || next.connectOpen)
            undo = when {
                stable.panel == null -> undo?.resume(nowMillis())
                stable.panel?.let { Row.Undo in panelRows(it, stable) } == true -> undo?.pause(nowMillis())
                else -> undo
            }
            current = stable.copy(firstColumn = shownFirstColumn(stable),
                emptyGridButton = showingHome(stable) && find == null && (home.emptyAll() || home.emptyCollection() != null),
                // Read off Home's games by refreshSaveHealth, never by a reducer, so no older model can drop it.
                boardEmulators = boardEmulators,
                // A replacement surface must not leave a return target for a later form.
                connectReturnSettings = stable.connectReturnSettings.takeIf { stable.connectOpen },
                deleteHold = if (canceled) null else next.deleteHold,
                deleteProgress = if (canceled) 0f else next.deleteProgress,
                deleteShake = next.deleteShake + if (canceled) 1 else 0)
            if (canceled) cue(next.themeIndex, "back")
            if ((next.storage != null) != storageShown || returnedToStorage) {
                storageShown = next.storage != null
                onStorageShown(storageShown)
            }
            if (!wasHokkaido && stable.settings?.inner == SettingsInner.Emulator("hokkaido")) onHokkaidoOpened()
            if (stable.panel?.side == Side.Right && previousPanelSide != Side.Right) onRightOpened()
            publishSavesDue()
            if (stable.saveSetup != null) saveSetupSeen = true
            closeArtAfterFocusChange()
            // Each game's name card starts closed: moving on folds the summary R3 opened.
            if (summaryOpenFor != null && summaryOpenFor != focusedHero()?.key) summaryOpenFor = null
        }

    private var storageShown = false
    internal var onStorageShown: (Boolean) -> Unit = {}

    internal fun openStoragePage(tab: StorageTab) {
        artPicker = null
        find = null
        publish(model.openStorage(tab))
    }

    internal fun updateStorage(change: (StoragePage) -> StoragePage) {
        val page = model.storage ?: return
        val next = change(page)
        model = model.copy(storage = next, storageInternal = next.capacity[app.foldcade.language.StorageVolume.Internal] ?: model.storageInternal)
    }

    internal fun noteStorageCapacity(capacity: StorageCapacity) {
        model = model.copy(storageInternal = capacity)
    }

    /**
     * How many of Storage's windows are still waiting, unseen, for Android's bars to go on a cold start. Until they
     * show, nothing the player can't see may be checked, moved to or held.
     */
    @Volatile internal var storageVeiled = 0

    private val storageHidden: Boolean get() = model.storage != null && storageVeiled > 0

    fun touchStorageTab(tab: StorageTab) {
        if (model.storage != null && !storageHidden && !app.foldcade.language.storageCovered(model) && model.deleteHold == null)
            updateStorage { it.selectTab(tab) }
    }

    /**
     * Focus moves to a row a touch scroll left in sight, without checking it, so X never arms a delete for a row
     * the player has scrolled away from.
     */
    fun focusStorageRow(id: String) {
        val page = model.storage ?: return
        if (page.focus == id || page.deleting || storageHidden || app.foldcade.language.storageCovered(model) ||
            model.deleteHold != null || page.rows.none { it.id == id }) return
        updateStorage { it.copy(focus = id, returnTo = null, message = null, focusMoved = true) }
    }

    fun touchStorageItem(id: String, screen: HostScreen): Effect? {
        val page = model.storage ?: return null
        if (page.deleting || storageHidden || app.foldcade.language.storageCovered(model) || model.deleteHold != null || page.rows.none { it.id == id }) return null
        updateStorage { it.copy(focus = id, message = null, returnTo = null, focusMoved = true) }
        return touchStorage(Meaning.Activate, screen)
    }

    fun touchStorage(meaning: Meaning, screen: HostScreen): Effect? =
        if (model.storage != null && !app.foldcade.language.storageCovered(model)) onMeaning(meaning, screen) else null

    /** A pointer can hold X on a panel while Android gives controller focus to the other one. */
    fun touchStorageDelete(down: Boolean, screen: HostScreen, canceled: Boolean = false): Effect? {
        val window = inputWindow(screen)
        if (down) {
            if (model.storage == null || storageHidden || model.savePicker != null || model.saveFix != null || model.dialog != null || model.deleteHold != null) return null
            val effect = reduce(model, Meaning.ActivateBottom, screen).second as? Effect.DeleteStorage ?: return null
            startStorageHold(effect.ids, window, touch = true)
        } else if (model.deleteHold?.let { it.touch && it.inputWindow == window } == true) {
            if (!canceled) return releaseDeleteHold()
            cancelDelete()
        }
        return null
    }

    private fun startStorageHold(ids: Set<String>, window: String, touch: Boolean = false) {
        val meaning = Meaning.ActivateBottom
        if (!touch) heldActions.capture(meaning.ordinal)
        val key = actionFaces(model.faceMap).bottomGlyph
        // Holding X chooses the row, as A does: a larger game sorting in above it must not move focus and cancel the hold.
        model = model.copy(storage = model.storage?.copy(focusMoved = true), deleteHold = DeleteHold(Row.StorageDelete(ids), key, nowMillis(), null,
            meaning, window, inputKeys[window].takeUnless { touch }, touch), deleteProgress = 0f)
    }

    internal fun storageGames(): List<Game> = libraryGames.values.toList()

    internal fun storageAndroidGame(app: LaunchableApp, players: Set<String> = playerPackages): Boolean =
        appKind(app, players) == HomeKind.AndroidGame

    internal fun storagePlatform(game: Game): String = homePlatforms().firstOrNull { it.id == game.platformId }?.name ?: game.platformId

    internal fun storageSaveEpoch(): Int = saveHealthEpoch

    internal fun storageAliases(tile: String): List<String> = tileIds(tileOf(tile))

    internal fun storageLastPlayed(id: String): Long? = lastPlayedMillis(tileOf(id))

    internal fun storageGameLock(id: String): StorageStatus? {
        val tile = tileOf(id)
        return when {
            isPaused(id) -> StorageStatus.Paused
            isRunning(tile) || tileIds(tile).any(store.session::runs) -> StorageStatus.Playing
            isDownloading(tile) -> StorageStatus.Downloading
            busyOnDevice(tile) -> StorageStatus.InUse
            else -> null
        }
    }

    /** Debug builds: how many tiles [ShelfPreview] fills Settings' shelves to, or 0 for none. */
    private var shelfPreview = 0

    fun previewShelf(count: Int) {
        shelfPreview = count.coerceIn(0, 32)
        model = model
    }

    /** Debug builds: Settings at [category], and at [plugin]'s page when it names one. Returns the page's release check. */
    fun previewSettings(category: String, plugin: String?): Effect? {
        val wanted = app.foldcade.language.SettingsCategory.entries.firstOrNull {
            it.name.equals(category, ignoreCase = true) || app.foldcade.language.settingsTitle(it).equals(category, ignoreCase = true)
        } ?: return null
        val opened = model.openSettings(model.layout.pageScreen, wanted)
        val page = opened.settings ?: return null
        val inner = plugin?.let { name ->
            when {
                model.apkPlugins.any { it.packageName == name } -> app.foldcade.language.SettingsInner.ApkPlugin(name)
                model.emulatorApps.any { it.packageName == name } -> app.foldcade.language.SettingsInner.EmulatorApp(name)
                else -> app.foldcade.language.SettingsInner.PluginCatalog(name)
            }
        }
        model = opened.copy(settings = page.copy(inner = inner, row = 0, onRows = inner != null))
        return inner?.let { app.foldcade.language.pluginPageCheck(it, model) }
    }

    /** Set up saves has been open in this process, so a saved one is from a Home that outlived it. */
    private var saveSetupSeen = false

    private var inputDeviceKey: String = "builtin"

    var connectToken by mutableStateOf("")
        private set

    private var setupValidation = 0
    var connectVisit: Int = 0
        private set
    var connectOriginRevision: Int = 0
        private set

    /** Only the current form may save credentials or show the result of its check. */
    fun beginSetupValidation(): Int? {
        if (!model.connectOpen || model.connectBusy) return null
        setupValidation += 1
        // A token submitted on either display retires every outstanding challenge.
        if (model.connectKind == ConnectKind.Romm) connectVisit += 1
        model = model.copy(connectBusy = true, connectHint = null, connectCode = null, connectRetry = model.connectKind == ConnectKind.Romm)
        return setupValidation
    }

    fun setupValidationCurrent(ticket: Int): Boolean = model.connectOpen && setupValidation == ticket

    fun finishSetupValidation(ticket: Int) {
        if (setupValidationCurrent(ticket)) model = model.copy(connectBusy = false)
    }

    private fun invalidateSetupValidation() {
        setupValidation += 1
        if (model.connectBusy) model = model.copy(connectBusy = false)
    }

    /** Counts A presses on a connect text field. Each one focuses that field and raises the keyboard. */
    var typingRequest by mutableStateOf(0)
        private set

    /** Home ids of server games downloading now. Their tiles pulse the cloud. */
    var downloading by mutableStateOf<Set<String>>(emptySet())
        private set

    /** Home ids of games whose download is being deleted now. They do not launch until it is gone. */
    var removing by mutableStateOf<Set<String>>(emptySet())
        private set

    /**
     * Libraries pointed at another server since their games were listed, with the
     * [deviceEdits] stamp of that change. Their copies are not theirs to delete.
     */
    private val relisting = HashMap<String, Long>()

    /** Counts on-device and server changes, so a scan that read before one does not undo it. */
    @Volatile private var deviceEdits = 0L
    private data class DeviceEdit(val at: Long, val availability: Availability, val sizeBytes: Long? = null)
    private val deviceEdited = HashMap<String, DeviceEdit>()
    private val editingFiles = mutableMapOf<String, RommGameMenu>()
    private var gameFileMenu: RommGameMenu? = null
    private var dlcRecoveryMenu: RommGameMenu? = null

    /** What libraries are doing with games, by home id. Tiles and the top screen show it. */
    var activity by mutableStateOf<Map<String, TileActivity>>(emptyMap())
        private set

    private var saveHealthEpoch by mutableStateOf(0)
    private var unsyncedSaves by mutableStateOf<Map<String, Set<String>>>(emptyMap())
    private data class SaveReachability(val locations: List<SaveDeclaration>, val reachable: Boolean, val spot: SpotFact.Unresolved? = null)
    private val reachableSaves = mutableMapOf<Pair<String, String>, SaveReachability>()
    private val saveSupport = mutableMapOf<Pair<String, Game>, GameSaveSupport>()
    private var healthPlayerSettings: List<PlayerSaveSetting>? = null
    private var healthPlayerFolders: List<String?> = emptyList()

    internal fun setUnsyncedSaves(libraryId: String, keys: Set<String>) {
        if (unsyncedSaves[libraryId] == keys) return
        unsyncedSaves = unsyncedSaves + (libraryId to keys)
        saveHealthEpoch += 1
        refreshSavePickerHealth()
    }

    /** [keepKnownSpot]: a refresh that could not say why keeps the reason a launch or return found. */
    internal fun noteSaveReachable(game: Game, playerId: String, reachable: Boolean, spot: SpotFact.Unresolved? = null,
        keepKnownSpot: Boolean = false) {
        val player = plugins.player(playerId) ?: return
        val key = homeGameId(game.backendId, game.remoteKey) to playerId
        val known = reachableSaves[key]?.takeIf { keepKnownSpot && !reachable && spot == null && !it.reachable }?.spot
        reachableSaves[key] = SaveReachability(player.saveDeclarations(game), reachable, spot ?: known)
        saveSupport.remove(playerId to game)
        saveHealthEpoch += 1
        refreshSavePickerHealth()
    }

    internal fun saveGame(libraryId: String, remoteKey: String): Game? = saveGame(homeGameId(libraryId, remoteKey))
    internal fun saveGame(homeId: String): Game? = libraryGames[homeId]

    /** The Settings row owns a shared folder's fix, such as RetroArch across several systems. */
    internal fun saveNoticePlayerId(playerId: String): String {
        val player = plugins.player(playerId) ?: return playerId
        if (player !is SaveFolderHolder) return playerId
        val key = player.saveFolderId()
        return plugins.playerIds().firstOrNull { id ->
            val candidate = plugins.player(id)
            candidate is SaveFolderHolder && candidate.saveFolderId() == key
        } ?: playerId
    }

    internal var runningPlayer: (String) -> Player? = { null }

    /** A game's own fan tier changed. A game open now takes it at once. */
    internal var onGameFanChanged: () -> Unit = {}

    /** R1 opened: its brightness reads the device afresh, since another app may have moved a screen's level. */
    internal var onHokkaidoOpened: () -> Unit = {}
    internal var onRightOpened: () -> Unit = {}
    internal var onPlayerChoiceChanged: (String) -> Unit = {}
    internal var onPlayerAvailabilityChanged: () -> Unit = {}

    /** Y › Open with's choice for [gameId]'s tile, or Default ([choice] null) for every copy it folded from. */
    internal fun setGamePlayerChoice(gameId: String, choice: PlayerChoice?) {
        val tile = tileOf(gameId)
        if (choice == null) {
            (listOf(tile) + sameGroups()[tile].orEmpty() + gameId).distinct().forEach { store.setGamePlayerChoice(it, null) }
        } else store.setGamePlayerChoice(tile, choice)
        onPlayerChoiceChanged("game:$tile")
        refreshSaveHealth()
        publish(model.copy(shelfEpoch = model.shelfEpoch + 1))
    }

    internal fun canonicalSystem(platformId: String): String =
        canonicalPlatformId(plugins.platformDefinitions(), platformId)
            ?: plugins.playersFor(platformId).firstOrNull()?.platformId ?: platformId

    /**
     * The game's own choice: saved under its tile, or under a copy's id from before the copies
     * folded into that tile. Read per game on every refresh, so only the tile's own copies are
     * looked at, never the whole same-games catalog.
     */
    internal fun gamePlayerChoice(gameId: String): PlayerChoice? =
        savedLaunchChoice(gameId)?.takeIf { it.installedAppPackage() == null }

    internal fun gameAppChoice(gameId: String): PlayerChoice? =
        savedLaunchChoice(gameId)?.takeIf { it.installedAppPackage() != null }

    private fun savedLaunchChoice(gameId: String): PlayerChoice? {
        val tile = tileOf(gameId)
        store.gamePlayerChoice(tile)?.let { return it }
        return (home.copies(tile).map { homeGameId(it.backendId, it.remoteKey) } + gameId)
            .firstNotNullOfOrNull { id -> id.takeIf { it != tile }?.let(store::gamePlayerChoice) }
    }

    /** The game's own fan tier, saved under its tile, or under a copy's id from before the copies folded, as [gamePlayerChoice] is. */
    internal fun gameFan(gameId: String): app.foldcade.language.FanTier? {
        val tile = tileOf(gameId)
        store.gameFan(tile)?.let { return it }
        return (home.copies(tile).map { homeGameId(it.backendId, it.remoteKey) } + gameId)
            .firstNotNullOfOrNull { id -> id.takeIf { it != tile }?.let(store::gameFan) }
    }

    /** Y's Fan row for [gameId], while the device plugin can give a game its own tier. */
    private fun gameFanSetting(gameId: String, device: app.foldcade.language.DeviceState?): app.foldcade.language.GameFanSetting? =
        if (device?.has(app.foldcade.language.DeviceCapability.GameFan) == true) app.foldcade.language.GameFanSetting(gameFan(gameId)) else null

    /**
     * The Switch 2 title Banana Native still builds shaders for as [gameId] plays, saved under its tile, or under a
     * copy's id from before the copies folded, as [gameFan] is.
     */
    internal fun bananaShaderTitle(gameId: String): String? {
        val tile = tileOf(gameId)
        store.bananaShaderTitle(tile)?.let { return it }
        return (home.copies(tile).map { homeGameId(it.backendId, it.remoteKey) } + gameId)
            .firstNotNullOfOrNull { id -> id.takeIf { it != tile }?.let(store::bananaShaderTitle) }
    }

    /** Y's Shaders row for [gameId]: Banana Native still builds its shaders as it plays, and the plugin can open it. */
    private fun buildsShaders(gameId: String, device: app.foldcade.language.DeviceState?): Boolean =
        device?.has(app.foldcade.language.DeviceCapability.Shaders) == true && bananaShaderTitle(gameId) != null

    /** A game's shader state changed: Y's menu gains or drops its Shaders row. */
    fun bananaShadersChanged() = publish(model)

    // RomM can name a disc folder instead of its boot file. Filter known incompatible
    // images here and check the actual shared path again before touching any saves.
    private fun playersForFile(platformId: String, gameId: String?, game: Game?): List<Player> {
        val players = plugins.playersFor(platformId)
        if (platformId != "playstation" && platformId != "snes") return players
        val id = game?.let { homeGameId(it.backendId, it.remoteKey) } ?: gameId ?: return players
        val ext = catalogFileNames[id]?.substringAfterLast('.', "")?.lowercase()
        val record = game ?: libraryGames[id]
        val unsupported = when (platformId) {
            "snes" -> ext != "zip" && (ext == "cue" || ext in unsupportedRetroDsDiscs)
            else -> ext in unsupportedRetroDsDiscs ||
                record != null && plugins.library(record.backendId)?.rommUsesPlaylist(record) == true
        }
        return if (unsupported) players.filterNot { it is app.foldcade.plugins.gbads.RetroDsPlayer } else players
    }

    internal fun playerResolution(
        gameId: String?, platformId: String,
        installed: (String) -> Boolean = installedPlayers::contains,
        game: Game? = null,
        gameChoice: PlayerChoice? = gameId?.let(::gamePlayerChoice),
    ): PlayerResolution {
        val apk = if (platformId == "moonlight" && gameId != null) {
            apkMoonlightPlayer(gameId)?.takeIf { it.packageNames.any(installed) }
        } else null
        // A Frontend entry is a shortcut into Peanuts. Never send it to Eden or a title-specific port.
        val switchGame = if (platformId.isSwitch()) game ?: gameId?.let { launchRoute(tileOf(it))?.play } else null
        val native = switchGame?.let(plugins::peanutsGame)?.nativeFile == true
        val platformPlayers = if (native) emptyList() else playersForFile(platformId, gameId, game)
        val usable = platformPlayers.filter { it.packageNames.any(installed) }
        // An experimental emulator doesn't displace a port the player installed for this game.
        val portsFirst = apk == null && usable.isNotEmpty() && usable.all(::experimentalEmulator)
        val needsFallback = apk == null && usable.isEmpty() || portsFirst
        val needsSavedClaim = gameChoice != null && platformPlayers.none { it.id == gameChoice.playerId }
        val record = if (needsFallback || needsSavedClaim) {
            game ?: gameId?.let { launchRoute(tileOf(it))?.play }
        } else null
        val claimants = record?.let {
            plugins.playersClaiming(it) { player ->
                // An experimental emulator that claims only some of a system's games, as Swap2-Native does for
                // Switch 2, opens one only when it's chosen for that game under Open with, never on its own.
                (!native || player.id == PEANUTS_PLAYER) &&
                    (needsFallback && !experimentalEmulator(player) || player.id == gameChoice?.playerId) &&
                    player !in platformPlayers && player.packageNames.any(installed)
            }
        }.orEmpty()
        val result = resolvePlayer(
            platformPlayers,
            gameChoice = gameChoice,
            systemChoice = if (apk == null && !native) store.systemPlayerChoice(canonicalSystem(platformId)) else null,
            installed = { it.packageNames.any(installed) },
            runnable = { runnableWith(it, it.packageNames.firstOrNull(installed)) },
            rank = { playerRankForGame(it, platformId) },
            coreFiles = { player -> (player as? RetroArchPlayer)?.let { it.packageNames.firstOrNull(installed)?.let(it.cores::coreFiles) } },
            gameClaimants = listOfNotNull(apk) + claimants,
            portsFirst = portsFirst,
        )
        return if (apk != null && result.source != PlayerChoiceSource.Game) result.copy(player = apk) else result
    }

    /** A game still open stays in the player that started it. */
    internal fun effectivePlayerResolution(
        gameId: String, platformId: String,
        installed: (String) -> Boolean = installedPlayers::contains,
        game: Game? = null,
    ): PlayerResolution {
        val running = runningPlayer(gameId)?.takeIf { it.packageNames.any(installed) }
        val resolved = playerResolution(gameId, platformId, installed, game = game)
        val routedApkId = if (running is ApkMoonlightPlayer) apkMoonlightPlayer(gameId)?.id else null
        return resolved.withRunningPlayer(running, routedApkId)
    }

    /** The label uses the same ROM copy and running player as the launch from this grid. */
    internal fun effectiveGamePlayerLabel(game: ShelfGame, pressed: Game? = null): String? {
        val id = if (pressed != null) homeGameId(pressed.backendId, pressed.remoteKey) else game.id
        installedGameApp(id)?.let { return it.label }
        val record = pressed ?: gameOnShelf(id) ?: launchRoute(tileOf(id))?.play ?: return null
        val player = effectivePlayerResolution(tileOf(id), record.platformId, game = record).player
        return playerChoiceLabel(player?.takeIf { it.packageNames.any(installedPlayers::contains) })
    }

    internal fun installedGameApp(id: String): LaunchableApp? {
        val packageName = gameAppChoice(id)?.installedAppPackage() ?: return null
        return installed.firstOrNull { it.packageName == packageName }
    }

    private fun alternateRecompLabel(game: ShelfGame, pressed: Game?, playerLabel: String?): String? {
        if (installedGameApp(game.id) != null) return null
        val record = pressed ?: gameOnShelf(game.id) ?: launchRoute(tileOf(game.id))?.play ?: return null
        val ports = plugins.playersClaiming(record) {
            it is RecompPlayer && it.entry.packageId in installedPlayers
        }
        if (ports.any { it.displayName == playerLabel }) return null
        return ports.firstOrNull()?.let { "${it.displayName} available in ${openWithShortcut()}" }
    }

    /** An installed player outside [platformId] that plays [game] when chosen for it, never by default, such as Swap2-Native. */
    internal fun installedClaimant(game: Game, platformId: String): String? {
        val platformPlayers = plugins.playersFor(platformId)
        return plugins.playersClaiming(game) { player -> player !in platformPlayers && player.packageNames.any(installedPlayers::contains) }
            .firstOrNull()?.displayName
    }

    internal fun optionsButton(): String = actionFaces(model.faceMap).optionsGlyph.name.removePrefix("Face")

    internal fun openWithShortcut(): String = "${optionsButton()} › Open with"

    private fun gameOnShelf(id: String): Game? {
        val game = home.shelfGame(id) ?: return null
        return when {
            game.libraryId != null && game.remoteKey != null -> shelfLaunchRoute(id, shelfGame(game)).play
            game.contentUri != null -> shelfGame(game)
            else -> null
        }
    }

    internal fun playerOptionsForGame(gameId: String, platformId: String, game: Game? = null): List<PlayerChoice> {
        val apk = if (platformId == "moonlight") apkMoonlightPlayer(gameId) else null
        val record = game ?: launchRoute(tileOf(gameId))?.play
        val native = record?.let(plugins::peanutsGame)?.nativeFile == true
        val platformPlayers = if (native) emptyList() else playersForFile(platformId, gameId, record)
        val claimants = record?.let {
            plugins.playersClaiming(it) { player ->
                (!native || player.id == PEANUTS_PLAYER) && player !in platformPlayers && player.packageNames.any(installedPlayers::contains)
            }
        }.orEmpty()
        return optionsForPlayers(platformPlayers + listOfNotNull(apk) + claimants, platformId).map {
            if (it.playerId == "recomp.gen1recomp" && platformId in setOf("gba", "game-boy-advance")) {
                it.copy(label = "Gen1Recomp (Experimental)")
            } else it
        }
    }

    internal fun playerOptionsFor(platformId: String): List<PlayerChoice> = optionsForPlayers(plugins.playersFor(platformId))

    private fun playerRankForGame(player: Player, platformId: String): Int =
        playerRank(player) + if (player.id == "recomp.gen1recomp" && platformId in setOf("gba", "game-boy-advance")) 1000 else 0

    private fun optionsForPlayers(players: List<Player>, platformId: String = ""): List<PlayerChoice> = playerOptions(
        players,
        installed = { it.packageNames.any(installedPlayers::contains) },
        runnable = { runnableWith(it, it.packageNames.firstOrNull(installedPlayers::contains)) },
        rank = { playerRankForGame(it, platformId) },
        coreFiles = { player -> (player as? RetroArchPlayer)?.let { it.packageNames.firstOrNull(installedPlayers::contains)?.let(it.cores::coreFiles) } },
    )

    private fun openWith(gameId: String, platformId: String, pressed: Game? = null): PlayerChoiceRow? {
        val game = pressed ?: gameOnShelf(gameId) ?: launchRoute(tileOf(gameId))?.play
        val platform = game?.platformId ?: platformId
        val selected = savedLaunchChoice(gameId)
        val appPackage = selected?.installedAppPackage()
        val usable = when {
            appPackage != null -> installed.any { it.packageName == appPackage }
            selected == null -> true
            else -> playerResolution(gameId, platform, game = game).source == PlayerChoiceSource.Game
        }
        val options = playerOptionsForGame(gameId, platform, game)
        return PlayerChoiceRow(
            options = options,
            selected = installedGameApp(gameId)?.let { selected?.copy(label = it.label) } ?: selected,
            selectedUsable = usable,
            inherited = playerResolution(gameId, platform, game = game, gameChoice = null).player
                ?.takeIf { it.packageNames.any(installedPlayers::contains) }?.asPlayerChoice(),
            selectedIncompatible = selected?.let { !usable && gameChoiceIncompatible(it, platform) } == true,
            selectedUnverified = appPackage != null && appPackage !in VerifiedAppCatalog.packageIds,
            showSingleChoice = options.singleOrNull()?.let { plugins.player(it.playerId) is RecompPlayer } == true,
            experimental = options.mapNotNullTo(HashSet()) { option -> option.playerId.takeIf { plugins.player(it)?.let(::experimentalEmulator) == true } },
        ).takeIf { it.visible || installedAppChoices.isNotEmpty() }
    }

    private fun gameFiles(gameId: String, game: Game?): RommGameMenu? {
        if (game == null || game.backendId in relisting) return null
        val library = plugins.library(game.backendId) ?: return null
        val pending = editingFiles[homeGameId(game.backendId, game.remoteKey)]
        if (pending?.subject == gameId) return pending
        val files = library.rommGameFiles(game) ?: return null
        return RommGameMenu(gameId, game, library, files)
    }

    private fun withGameOptions(tile: TileActions, gameId: String, platformId: String, panel: SidePanel?, pressed: Game? = null): TileActions {
        val route = launchRoute(tileOf(gameId), pressed)
        // A first-play picker already holds its launch copy. Y takes the copy the tile would play now.
        val held = panel?.side == Side.Tile && (panel.forPlay || model.panel?.side == Side.Tile)
        val menu = if (held) gameFileMenu?.takeIf { it.subject == gameId } else gameFiles(gameId, route?.play)
        if (panel?.side == Side.Tile) gameFileMenu = menu
        val withFiles = menu?.actions(tile, refresh = held) ?: tile
        val choice = openWith(tileOf(gameId), platformId, pressed) ?: return withFiles
        val apps = appsForOpenWith(choice)
        val offered = withFiles.copy(openWith = choice, installedAppChoices = apps)
        if (route == null) return offered
        if (installedGameApp(gameId) != null || route.servers.isEmpty() || store.storageSaveSyncPaused(route)) return offered
        val player = playerResolution(route.tileId, route.play.platformId, game = route.play).player
            ?.takeIf { it.packageNames.any(installedPlayers::contains) } ?: return offered
        if (!saveSupport.getOrPut(player.id to route.saves) { readGameSaveSupport(route.saves, player) }.supportsSync) return offered
        // An unchecked save or an active repair can still use sync once the check or repair completes.
        val health = saveHealthOf(route, player)
        if (health is SaveStatus.NotSyncing || health is SaveStatus.DeviceOnly) return offered
        fun supportsSync(candidate: Player): Boolean =
            saveSupport.getOrPut(candidate.id to route.saves) { readGameSaveSupport(route.saves, candidate) }.supportsSync

        val choicesWithoutSync = choice.options.filterTo(mutableSetOf<PlayerChoice?>()) { option ->
            plugins.player(option.playerId)?.let { !supportsSync(it) } == true
        }
        val defaultPlayer = playerResolution(route.tileId, route.play.platformId, game = route.play, gameChoice = null).player
        if (defaultPlayer == null || defaultPlayer.packageNames.none(installedPlayers::contains) || !supportsSync(defaultPlayer)) {
            choicesWithoutSync.add(null)
        }
        return offered.copy(openWithStopsSaveSync = choicesWithoutSync, installedAppsStopSaveSync = true)
    }

    private fun appsForOpenWith(choice: PlayerChoiceRow?): List<app.foldcade.language.Row.LaunchChoice> {
        val playerPackages = choice?.options.orEmpty().mapNotNull { option ->
            plugins.player(option.playerId)?.packageNames?.firstOrNull(installedPlayers::contains)
        }.toSet()
        return installedAppChoices.filter {
            it.choice?.playerId == choice?.selected?.playerId || it.choice?.installedAppPackage() !in playerPackages
        }
    }

    /** An installed hash claimant may be unavailable when a different copy is pressed. */
    internal fun gameChoiceIncompatible(choice: PlayerChoice, platformId: String, installed: (String) -> Boolean = installedPlayers::contains): Boolean =
        plugins.player(choice.playerId)?.packageNames?.any(installed) == true &&
            plugins.playersFor(platformId).none { it.id == choice.playerId }

    /** Notices and Set up saves choose a Settings row in the reducer, before Settings opens. */
    private fun settingsPlayerChoices(next: PickerModel): List<SystemPlayerChoice> =
        if (next.settings != null || next.panel != null || (next.saveSetup != null || next.saveFix != null)) systemPlayerChoices() else next.systemPlayers

    private fun systemPlayerChoices(): List<SystemPlayerChoice> =
        (libraryGames.values.map { it.platformId } + entries.mapNotNull { it.game?.platformId } + Shelf.games.mapNotNull { it.platformId })
            .distinct().map(::canonicalSystem).distinct().map { id ->
                val automatic = resolvePlayer(plugins.playersFor(id), installed = { it.packageNames.any(installedPlayers::contains) },
                    runnable = { runnableWith(it, it.packageNames.firstOrNull(installedPlayers::contains)) }, rank = ::playerRank,
                    coreFiles = { player -> (player as? RetroArchPlayer)?.let { it.packageNames.firstOrNull(installedPlayers::contains)?.let(it.cores::coreFiles) } })
                SystemPlayerChoice(id, plugins.platformDefinitions().firstOrNull { it.id == id }?.displayName ?: id,
                    PlayerChoiceRow(playerOptionsFor(id), store.systemPlayerChoice(id),
                        automatic.player?.takeIf { it.packageNames.any(installedPlayers::contains) }?.asPlayerChoice(), system = true,
                        selectedUsable = playerResolution(null, id).source == PlayerChoiceSource.System))
            }.filter { it.choice.visible }.sortedBy { it.label.lowercase() }

    internal fun savePlayer(route: GameRoute): Player? =
        effectivePlayerResolution(route.tileId, route.play.platformId, game = route.play).player
            ?.takeIf { it.packageNames.any(installedPlayers::contains) }

    private var saveLocations: Map<String, LocationFact> = emptyMap()
    private var duckStationConfigReadable = false
    internal var hostedCardChecked: (Player, Game) -> Boolean = { _, _ -> false }
    private var saveIncidents: List<SaveIncident> = emptyList()
    private val saveServices = mutableMapOf<String, app.foldcade.api.plugin.SaveServiceState>()
    // A beside-ROM folder belongs to a particular game. Only a receipt from that player can verify it.
    // Keyed by game, with the id of the player whose receipt verified it: GBA DS and PokeDaisy can share a game.
    private val gameSaveLocations = mutableMapOf<String, Pair<String, LocationFact.Verified>>()
    private val saveDestinations = mutableMapOf<String, OffDeviceFact>()

    internal fun setSaveProtection(readings: Map<String, LocationFact>, incidents: List<SaveIncident>, replace: Boolean = true, duckStationConfigReadable: Boolean = false) {
        this.duckStationConfigReadable = duckStationConfigReadable
        val locations = if (replace) readings else saveLocations + readings
        val changed = (saveLocations.keys + locations.keys).filter { key ->
            val old = saveLocations[key]
            val next = locations[key]
            fun identity(fact: LocationFact?): String? = when (fact) {
                is LocationFact.Bound -> fact.root.identity
                is LocationFact.Verified -> fact.root.identity
                is LocationFact.Mismatch -> fact.bound.identity
                else -> null
            }
            old is LocationFact.Verified && next !is LocationFact.Verified || old != null && identity(old) != identity(next)
        }.toSet()
        saveDestinations.keys.removeAll { id -> plugins.playerIds().mapNotNull(plugins::player).any { it.saveFolderId() in changed && it.platformId == libraryGames[id]?.platformId } }
        saveLocations = locations
        val fix = model.saveFix?.let { page ->
            val previous = saveIncidents.firstOrNull { it.id == page.incidentId }
            val current = incidents.firstOrNull { it.id == page.incidentId }
            val next = when {
                current == null && previous != null -> page.copy(index = 0, resolved = previous.copy(repair = app.foldcade.language.RepairState.Done),
                    offline = page.offline && !previous.automaticDone)
                current != null && current.repair != previous?.repair -> page.copy(index = 0, note = null)
                else -> page
            }
            if (current != null && current.staged != previous?.staged) next.copy(stagedDestinations = null) else next
        }
        val dialog = model.dialog?.takeUnless { dialog ->
            dialog.kind == DialogKind.CloseGame && DialogButton.ContinueFix in dialog.buttons &&
                incidents.none { it.id == dialog.subject && it.repair is RepairState.WaitingForClose }
        }
        saveIncidents = incidents
        model = model.copy(saveIncidents = incidents, saveFix = fix, dialog = dialog)
        saveSettingsCache = null
        refreshPlayerSaves()
        refreshSaveHealth()
    }

    internal fun protectionRoutes(): List<GameRoute> = libraryGames.keys.mapNotNull { launchRoute(tileOf(it)) }.distinctBy { it.tileId }

    private fun checkedSaveReachability(game: Game, player: Player, reachable: Boolean?): Boolean? = when {
        player !is app.foldcade.plugins.duckstation.DuckStationPlayer || player.usesOwnCards || reachable == false -> reachable
        saveLocations[player.saveFolderId()] is LocationFact.Verified && hostedCardChecked(player, game) -> true
        else -> null
    }

    internal fun setSaveService(libraryId: String, state: app.foldcade.api.plugin.SaveServiceState) {
        saveServices[libraryId] = state
        saveHealthEpoch += 1
        refreshSavePickerHealth()
    }

    private fun saveDestination(game: Game, player: Player?): OffDeviceFact? {
        val id = homeGameId(game.backendId, game.remoteKey)
        val receipt = saveDestinations[id]?.takeIf { (player as? DualScreenPlayer)?.id == gameSaveLocations[id]?.first || it !is OffDeviceFact.OnRomm }
        return when (saveServices[game.backendId]) {
            app.foldcade.api.plugin.SaveServiceState.SignedOut -> OffDeviceFact.NoDestination(NoDestinationWhy.SignedOut)
            is app.foldcade.api.plugin.SaveServiceState.ServerTooOld -> OffDeviceFact.NoDestination(NoDestinationWhy.ServerTooOld)
            is app.foldcade.api.plugin.SaveServiceState.Unreachable -> OffDeviceFact.Unreachable((receipt as? OffDeviceFact.OnRomm)?.atMillis)
            else -> receipt
        }
    }

    internal fun setSaveDestination(game: Game, destination: OffDeviceFact, player: Player? = null, spot: SaveSpot? = null) {
        val id = homeGameId(game.backendId, game.remoteKey)
        saveDestinations[id] = destination
        gameSaveLocations.remove(id)
        if (player is DualScreenPlayer && spot != null && destination is OffDeviceFact.OnRomm) {
            gameSaveLocations[id] = player.id to LocationFact.Verified(
                app.foldcade.language.FolderRef(storageIdentity(spot.folderUri), folderPathLabel(spot.folderUri)),
                app.foldcade.language.Evidence(app.foldcade.language.EvidenceKind.Config, spot.fileName),
                System.currentTimeMillis(),
            )
        }
        saveHealthEpoch += 1
        refreshSavePickerHealth()
    }

    private var saveProtectionRequest: DialogState? = null

    internal fun showSaveProtection(incident: SaveIncident, holdsLaunch: Boolean = true, receipt: Long? = null, hasVersions: Boolean = false,
        style: app.foldcade.language.DateStyle = app.foldcade.language.DateStyle()): DialogState? {
        // Folder-wide receipts are not interchangeable. Launch dialogs get a game receipt from the host.
        if (model.dialog != null) return null
        val dialog = saveProtectionDialog(incident, model.layout.gridScreen, receipt, hasVersions, style = style).copy(holdsLaunch = holdsLaunch)
        saveProtectionRequest = dialog
        showDialog(dialog)
        return dialog
    }

    internal fun updateSaveProtection(dialog: DialogState, incident: SaveIncident, receipt: Long?, hasVersions: Boolean,
        style: app.foldcade.language.DateStyle = app.foldcade.language.DateStyle()) {
        // Identity also distinguishes a later stop for another game sharing this folder incident.
        val current = model.dialog ?: return
        if (saveProtectionRequest !== dialog || current.kind != DialogKind.SaveProtection || current.subject != incident.id) return
        publish(model.copy(dialog = current.copy(body = SaveProtectionCopy.body(incident, receipt, hasVersions, stop = true, style = style))))
    }

    internal fun touchSaveFix(index: Int): Effect? {
        if (model.dialog != null || model.folderGuide != null) return null
        val page = model.saveFix ?: return null
        model = model.copy(saveFix = page.copy(index = index))
        return onMeaning(Meaning.Activate, page.screen)
    }

    /** Resolve the actual player even when several systems share one save settings row. */
    internal fun settingPackage(playerId: String?): String? {
        val player = playerId?.let(plugins::player) ?: return null
        return player.packageNames.firstOrNull { it in installedPlayers && model.device.settingFix(it) != null }
    }

    internal fun openSaveFix(incident: SaveIncident, steps: String?, playerId: String?, owner: Game? = null, offline: Boolean = false,
        playerManagesFolder: Boolean = false, fromSettings: Boolean = false, pickerOpensThere: Boolean = false, heldGame: String? = null): SaveFixPage {
        val origin = store.rommOrigin()
        val subject = incident.subject
        // With no game in hand, an emulator-wide incident covers the RomM games it plays whenever RomM is set up.
        val hasRommDestination = origin != null && (subject == null || subject.origin == origin) &&
            (owner?.backendId == RommCredentials.PLUGIN_ID || owner == null && !incident.hostedCardMismatch)
        val pkg = settingPackage(playerId)
        val page = SaveFixPage(incident.id, model.layout.gridScreen, steps, playerId = playerId, game = owner?.label, offline = offline,
            hasRommDestination = hasRommDestination, playerManagesFolder = playerManagesFolder, fromSettings = fromSettings,
            setupPending = playerId != null && setupSteps[playerId] != null, pickerOpensThere = pickerOpensThere, heldGame = heldGame,
            settingPackage = model.setupPackage(pkg, app.foldcade.language.SettingFixes.forCause(incident)))
        publish(model.copy(panel = null, dialog = null, saveFix = page))
        return page
    }

    /** Changes the open Fix page, if it is still [incidentId]'s: a RomM copy read late, or the network after a pick. */
    internal fun updateSaveFix(incidentId: String, change: (SaveFixPage) -> SaveFixPage) {
        val page = model.saveFix?.takeIf { it.incidentId == incidentId } ?: return
        publish(model.copy(saveFix = change(page)))
    }

    internal fun closeSaveFix() { model = model.copy(saveFix = null) }

    internal fun noteSaveFix(text: String) {
        model.saveFix?.let { model = model.copy(saveFix = it.copy(note = text)) }
    }

    internal fun saveHealthOf(id: String, pressed: Game? = null): SaveStatus {
        val homeId = pressed?.let { homeGameId(it.backendId, it.remoteKey) } ?: id
        val route = launchRoute(tileOf(homeId), pressed) ?: return when (home.item(tileOf(homeId))?.kind) {
            HomeKind.AndroidApp, HomeKind.AndroidGame -> SaveStatus.Unconfirmed(UnconfirmedWhy.AppKeepsSaves)
            // An emulator whose games' saves Foldcade syncs doesn't keep them to itself.
            HomeKind.Emulator -> emulatorTileStatus(tileOf(homeId))
            HomeKind.Moonlight -> SaveStatus.Unconfirmed(UnconfirmedWhy.HostComputer)
            HomeKind.GameNative -> SaveStatus.Unconfirmed(UnconfirmedWhy.PartnerCloud, keeper = SaveKeeper.Partner("GameNative", null))
            HomeKind.DroidDeck -> SaveStatus.Unconfirmed(UnconfirmedWhy.PartnerCloud, keeper = SaveKeeper.Partner("DroidDeck", "Steam Cloud"))
            else -> SaveStatus.Unconfirmed(UnconfirmedWhy.NoPlayer)
        }
        return saveHealthOf(route, savePlayer(route))
    }

    /** An emulator's own tile ([androidHomeId]) whose player keeps its saves where Foldcade syncs them. */
    /**
     * An emulator's own tile: which of its games sync when its rows say Syncing, the same once its
     * folder is set and only its own setup is left for a player that says which, else that it keeps them.
     */
    private fun emulatorTileStatus(tile: String): SaveStatus {
        val packageName = tile.removePrefix("android:").takeIf { it != tile } ?: return SaveStatus.Unconfirmed(UnconfirmedWhy.AppKeepsSaves)
        val settings = model.playerSaves.filter { packageName in it.packages }
        settings.firstOrNull(::emulatorSavesSync)?.let { return SaveStatus.Unconfirmed(UnconfirmedWhy.EmulatorSyncs, scope = it.saveSyncScopeCaption) }
        settings.firstNotNullOfOrNull { setting ->
            setting.saveSyncScopePendingCaption?.takeIf { setting.incident == null && setting.chosen && setting.setupSteps != null }
        }?.let { return SaveStatus.Unconfirmed(UnconfirmedWhy.EmulatorSyncs, scope = it) }
        return SaveStatus.Unconfirmed(UnconfirmedWhy.AppKeepsSaves)
    }

    private fun saveHealthOf(route: GameRoute, player: Player?): SaveStatus {
        saveHealthEpoch // Folder checks, player installs, and catalog changes invalidate this read.
        val waiting = route.servers.any { it.remoteKey in unsyncedSaves[it.backendId].orEmpty() }
        // A save still waiting for the server says so even after its emulator is gone.
        if (player == null) return storageSyncHealth(route,
            if (waiting) SaveStatus.Waiting(0) else SaveStatus.Unconfirmed(UnconfirmedWhy.NoPlayer))
        val saves = saveSupport.getOrPut(player.id to route.saves) { readGameSaveSupport(route.saves, player) }
        val reachability = reachableSaves[homeGameId(route.saves.backendId, route.saves.remoteKey) to player.id]
        val health = gameSaveHealth(
            route.saves, player, route.servers.isNotEmpty(),
            waiting = waiting,
            sync = saveSync[player.id],
            setup = setupSteps[player.id],
            reachable = checkedSaveReachability(route.saves, player, reachability?.takeIf { it.locations == saves.declarations }?.reachable),
            saves = saves,
            spotIssue = reachability?.spot?.reason, spotDetail = reachability?.spot?.detail,
            fileName = catalogFileNames[homeGameId(route.play.backendId, route.play.remoteKey)],
            location = if (player is DualScreenPlayer)
                gameSaveLocations[homeGameId(route.saves.backendId, route.saves.remoteKey)]?.takeIf { it.first == player.id }?.second else saveLocations[player.saveFolderId()],
            offDevice = saveDestination(route.saves, player),
            incidents = saveIncidents.filter { it.affectsSaveUse(player, route.saves) && it.repair != app.foldcade.language.RepairState.Done },
            playedHere = lastPlayedMillis(route.tileId) != null,
        )
        // Back from its own setup, its read not yet in: Not syncing may be what the setup just fixed.
        if (player.id in awaitingChecks && health is SaveStatus.NotSyncing) return SaveStatus.Unconfirmed(UnconfirmedWhy.GameNotChecked)
        return storageSyncHealth(route, health)
    }

    fun saveHealthAt(source: Int, game: ShelfGame?): SaveStatus {
        if (game == null) return SaveStatus.Unconfirmed(UnconfirmedWhy.NoPlayer)
        val pressed = if (model.libraryGrid) entries.getOrNull(source)?.game else null
        return saveHealthOf(pressed?.let { homeGameId(it.backendId, it.remoteKey) } ?: game.id, pressed)
    }

    private fun storageSyncHealth(route: GameRoute, health: SaveStatus): SaveStatus {
        // The working copy is gone on purpose, so "no RomM copy confirmed" would contradict the restore stop.
        if (health is SaveStatus.Unconfirmed && health.why == UnconfirmedWhy.RommCopyUnconfirmed && store.storageSaveRestoreDue(route))
            return SaveStatus.Unconfirmed(UnconfirmedWhy.RestoreDue)
        if (health is SaveStatus.Problem || !store.storageSaveSyncPaused(route)) return health
        val signedOut = store.rommOrigin() == null
        return SaveStatus.NotSyncing(
            destination = NoDestinationWhy.SignedOut.takeIf { signedOut },
            detail = if (signedOut) app.foldcade.language.SaveRouteCopy.signedOut else app.foldcade.language.SavePickerCopy.resumeStorageSync,
            needsRommSaveChoice = true,
        )
    }

    internal fun noteStorageSaveSyncChanged() = refreshSaveHealth()

    private fun refreshSaveHealth() {
        if (!saveHealthReady) return
        saveSupport.clear()
        saveHealthEpoch += 1
        val onHome = app.foldcade.language.onHomeIds(home.board)
        val routes = linkedMapOf<String, GameRoute>()
        for ((id, game) in libraryGames) {
            if (game.availability != Availability.LocalOnly && tileOf(id) in onHome) {
                val tile = tileOf(id)
                launchRoute(tile)?.let { routes[tile] = it }
            }
        }
        // Every emulator Home's games play on, healthy or not: what still needs you is read from
        // Settings › Emulators' own rows (savesDue), so R1 and Set up saves count the same ones.
        val board = routes.values.mapNotNullTo(linkedSetOf()) { route -> savePlayer(route)?.let { saveNoticePlayerId(it.id) } }
        refreshSavePickerHealth()
        refreshSavesOnlyHere()
        // Each refresh is heard, as the waiting-saves notices ride on it, but only once.
        savesDuePublished = null
        if (board != boardEmulators) {
            boardEmulators = board
            model = model
        }
        publishSavesDue()
    }


    /** Settings' count of played games whose saves have no way to RomM from here. A first play changes it too. */
    private fun refreshSavesOnlyHere() {
        if (!saveHealthReady) return
        // One snapshot of played tiles, then only those, from cached save metadata: where the next save
        // goes, not what an earlier emulator still has queued.
        val games = playedTiles().mapTo(linkedSetOf(), ::tileOf).mapNotNull { tile ->
            val route = launchRoute(tile)?.takeIf(::routeStaysHere) ?: return@mapNotNull null
            // Named on Set up saves' end, whose grid lists emulators, not games.
            homeTileOf(tile).title.ifBlank { route.play.label }
        }.sortedBy { it.lowercase() }
        if (games.size != model.savesOnlyHere || games != model.savesOnlyHereGames)
            model = model.copy(savesOnlyHere = games.size, savesOnlyHereGames = games)
    }

    /** Where [route]'s next save goes, from structure and cached metadata: true when it can't leave this device. */
    private fun routeStaysHere(route: GameRoute): Boolean {
        if (store.storageSaveSyncPaused(route)) return true
        val player = savePlayer(route) ?: return false
        val support = saveSupport.getOrPut(player.id to route.saves) { readGameSaveSupport(route.saves, player) }
        return savesOnlyHere(isSaveEmulator(player, support.supportsSync), support.supportsSync, route.servers.isNotEmpty())
    }

    /** True when the game's current emulator, or its missing RomM copy, keeps its next save on this device. */
    internal fun savesStayHere(libraryId: String, remoteKey: String): Boolean =
        launchRoute(tileOf(homeGameId(libraryId, remoteKey)))?.let(::routeStaysHere) == true

    /** What R1's not-syncing notice last heard, so it hears again only when that changes. */
    private var savesDuePublished: Map<String, String>? = null
    private var savesDueRead: SavesDueInputs? = null

    /** The model fields [savesDue] reads. The shelf is rebuilt only when one of them changes. */
    private data class SavesDueInputs(
        val saves: List<app.foldcade.language.PlayerSaveSetting>,
        val board: Set<String>,
        val retroArch: app.foldcade.language.RetroArchSetting?,
        val eden: Map<String, EdenSetting>,
        val signedIn: List<app.foldcade.language.SignedInBackend>,
    )

    /** R1's not-syncing notice names the emulators [savesDue] counts, less those with an incident notice of their own. */
    private fun publishSavesDue() {
        if (!saveHealthReady) return
        val now = current
        val inputs = SavesDueInputs(now.playerSaves, now.boardEmulators, now.retroArch, now.eden, now.signedIn)
        if (inputs == savesDueRead && savesDuePublished != null) return
        savesDueRead = inputs
        val due = app.foldcade.language.savesDueNotice(now).associate { it.key to it.label }
        if (due == savesDuePublished) return
        savesDuePublished = due
        onSaveHealthChanged(due)
    }

    /** Tiles whose game is still open in its player, see [RunningGames]. */
    var running by mutableStateOf<Set<String>>(emptySet())

    internal var canResumeGame: (String) -> Boolean = { true }
    internal var canCloseGame: (String) -> Boolean = { false }
    internal var moveGameScreen: (String) -> HostScreen? = { null }

    fun focusedCanClose(): Boolean = focusedPlayable()?.let { isPaused(it.id) && canCloseGame(it.id) } == true

    /** Moonlight's computers by host key, see [MoonlightHosts]. */
    internal var moonlightHosts by mutableStateOf<Map<String, MoonlightHost>>(emptyMap())
        private set

    /** Moonlight tiles a computer is streaming now, with its name. */
    private var streaming by mutableStateOf<Map<String, String>>(emptyMap())

    /** Computers Foldcade paired with itself, by host key. */
    private var pairedHosts: Set<String> = emptySet()

    internal fun setMoonlightHosts(hosts: Map<String, MoonlightHost>) {
        if (hosts == moonlightHosts) return
        moonlightHosts = hosts
        streaming = streamingTiles(hosts)
        publishStreamHosts()
    }

    fun setPairedHosts(keys: Set<String>) {
        if (keys == pairedHosts) return
        pairedHosts = keys
        publishStreamHosts()
    }

    /** Settings › Library's switch for each computer, by name. */
    private fun publishStreamHosts() {
        val rows = moonlightHosts.map { (key, host) -> StreamHostSetting(key, host.name, key in pairedHosts) }
            .sortedBy { it.name.lowercase() }
        if (rows != model.streamHosts) model = model.copy(streamHosts = rows)
    }

    /** Cells for the current grid. Empty when the grid is an empty state. */
    var entries by mutableStateOf<List<GridEntry>>(emptyList())
        private set

    var activeLibraryId: String? = null
        private set

    private var librarySavesMenuGame: Game? = null
    private var platformEntries: List<GridEntry> = emptyList()
    private var platformFocus: GridFocus = GridFocus()
    private var platformOrder: List<Int> = emptyList()
    private var loggedHomeTile: String? = null

    private var undo: HomeUndo? = null
    private var undoFocus = GridFocus()
    private var undoGrid = HomeGrid.StandIns
    private var completingDelete = false
    private val inputWindows = mutableMapOf<String, Boolean>()
    private val screenWindows = mutableMapOf<HostScreen, String>()
    private val inputKeys = mutableMapOf<String, Int>()
    private val heldActions = app.foldcade.language.HeldKeyGuard()

    fun registerInputWindow(screen: HostScreen, window: String) { screenWindows[screen] = window }
    fun inputWindow(screen: HostScreen): String = screenWindows[screen] ?: screen.name

    fun inputFocus(window: String, focused: Boolean) {
        inputWindows[window] = focused
        if (!focused) cancelDeleteHold(window)
    }

    /** A second key belongs to a fresh action, so it first cancels and consumes this hold. */
    fun inputKey(meaning: Meaning?, window: String, key: Int? = null): Boolean {
        if (key != null) inputKeys[window] = key
        val hold = model.deleteHold ?: return false
        if (!hold.touch && hold.meaning == meaning && hold.inputWindow == window && (hold.inputKey == null || hold.inputKey == key)) return false
        cancelDelete()
        return true
    }

    private fun activeUndo(): HomeUndo? = undo?.takeIf { it.available(nowMillis()) }

    fun tickRecovery(): Effect? {
        if (undo != null && activeUndo() == null) { undo = null; publish(model.copy(undoVerb = null)) }
        val hold = model.deleteHold ?: return null
        if (!hold.touch && inputWindows[hold.inputWindow] == false) { cancelDelete(); return null }
        val session = hold.row in pageHolds
        val storageHold = hold.row as? Row.StorageDelete
        if (storageHold != null) {
            val page = model.storage
            if (page == null || storageDeleteIds(page) != storageHold.ids || app.foldcade.language.storageCovered(model)) { cancelDelete(); return null }
            if (hold.complete(nowMillis())) {
                model = model.copy(storage = page.copy(deleting = true), deleteHold = null, deleteProgress = 0f)
                cue(model.themeIndex, "notify")
                return Effect.DeleteStorage(storageHold.ids)
            }
        } else if (hold.row == Row.RemoveSession) {
            val page = model.playActivity
            if (page?.sessions?.getOrNull(page.session) != hold.gameId) { cancelDelete(); return null }
        } else if (hold.row == Row.MovePlay) {
            val page = model.playActivity
            if (page?.game == null || !page.moving || page.sources.getOrNull(page.source) != hold.gameId || hold.gameId in page.moved) { cancelDelete(); return null }
        } else if (hold.row is Row.ForgetFolder) {
            if (app.foldcade.language.settingsFocus(model) != hold.row) { cancelDelete(); return null }
        } else {
            val selected = model.panel?.let { panelRows(it, model).getOrNull(it.index) }
            if (selected != hold.row || model.tileActions?.game != hold.gameId) { cancelDelete(); return null }
        }
        if (hold.complete(nowMillis())) {
            model = model.copy(deleteHold = null, deleteProgress = 0f)
            completingDelete = true
            cue(model.themeIndex, "notify")
            // A menu row runs on A; a session's list has no rows, so the key held is pressed again.
            val press = if (session) hold.meaning else Meaning.Activate
            val screen = model.settings?.screen?.takeIf { hold.row is Row.ForgetFolder } ?: model.layout.menuScreen
            return try { onMeaning(press, screen, inputWindow = hold.inputWindow) } finally { completingDelete = false }
        }
        model = model.copy(deleteProgress = hold.progress(nowMillis()))
        return null
    }

    fun cancelDeleteHold(window: String? = null) {
        if (window == null || model.deleteHold?.inputWindow == window) cancelDelete()
    }

    private fun cancelDelete() {
        if (model.deleteHold == null) return
        model = model.copy(deleteHold = null, deleteProgress = 0f, deleteShake = model.deleteShake + 1)
        cue(model.themeIndex, "back")
    }

    fun onMeaning(meaning: Meaning, screen: HostScreen, repeatCount: Int = 0, inputWindow: String = inputWindow(screen)): Effect? {
        if (model.folderGuide != null) return null
        // Storage still waiting, unseen, on a cold start takes no keys: nothing is done to rows the player can't see.
        if (storageHidden && model.deleteHold == null) return null
        if (swallowsHomeReturnRepeat(repeatCount)) return null
        landHomeReturn()
        if (ignoreReturnRepeats && repeatCount > 0) return null
        noteInput()
        if (!completingDelete && heldActions.swallows(meaning.ordinal, repeatCount, capturing = model.deleteHold?.meaning == meaning)) return null
        if (!completingDelete && model.deleteHold != null) {
            inputKey(meaning, inputWindow, inputKeys[inputWindow])
            return null
        }
        // R3 opens the focused game's summary on the hero, and folds it again. B folds it before
        // anything else B does, so the grid's own Back waits for the next press.
        if (meaning == Meaning.Info) {
            if (offersInfo()) {
                val opening = !summaryShown()
                summaryOpenFor = if (opening) summaryOffered else null
                cue(model.themeIndex, if (opening) "open" else "close")
            }
            return null
        }
        if (meaning == Meaning.Back && summaryShown()) {
            summaryOpenFor = null
            cue(model.themeIndex, "close")
            return null
        }
        val panel = model.panel
        val rows = panel?.let { panelRows(it, model) }.orEmpty()
        val at = if (meaning == Meaning.Activate) panel?.index?.coerceIn(0, (rows.size - 1).coerceAtLeast(0)) else chordIndex(rows, meaning)
        val directGapRemove = meaning == Meaning.ActivateBottom && panel == null && showingHome() && find == null &&
            model.dialog == null && model.settings == null && homeKeys() == HomeKeys.Idle && home.restoredGapAt(model.focus.cellIndex) != null
        val row = if (directGapRemove) Row.RemoveTile else at?.let { rows.getOrNull(it) }
        forgottenHold = null
        if (find == null && model.homeGrid == HomeGrid.Hidden && model.panel == null && model.playActivity == null && model.gameAbout == null && model.savePicker == null && model.saveSetup == null && model.storage == null && (meaning == Meaning.Activate || meaning == Meaning.ActivateBottom)) return null
        val before = home.board
        val beforeFocus = model.focus
        val beforeGrid = model.homeGrid
        val beforeSaved = home.encoded()
        val target = model.tileActions?.game
        val bulkIds = model.tileActions?.bulk
        val removeVerb = model.tileActions?.remove
        // One of Foldcade's folders keeps its games off Home, so its Undo says so rather than Removed.
        val removesFolder = removeVerb == RemoveVerb.Remove && before.atRoot &&
            before.folders[app.foldcade.language.visibleSlots(before).getOrNull((model.panel?.grid ?: model.focus).cellIndex)]?.system == true
        val signingOut = model.dialog?.kind == DialogKind.RommSignOut
        val result = routeConnect(applyMeaning(meaning, screen, repeatCount, inputWindow))
        // The press that answers the sign-out question stays its own: a held A can't reach the row under it.
        if (signingOut && model.dialog == null) heldActions.capture(meaning.ordinal)
        if (row != Row.Undo && (home.encoded() != beforeSaved || row == Row.MoveTile)) {
            // Taking a game out of Add to's choice: a collection, or Home, where it was a pin.
            val wasIn = { id: String?, choice: String ->
                id != null && if (choice == HOME_ROOT) id in before.slots else id in before.folders[choice]?.slots.orEmpty()
            }
            val unchecked = row is Row.Collection && (bulkIds?.all { wasIn(it, row.folderId) } ?: wasIn(target, row.folderId))
            val reversible = row == Row.RemoveTile || row == Row.Hide || row == Row.Tidy || unchecked
            if (reversible) {
                undo = HomeUndo(if (bulkIds != null) home.bulkBefore ?: before else before,
                when { row is Row.Collection -> if (row.folderId == HOME_ROOT) Copy.unpinned else Copy.removed
                    row == Row.Tidy -> Copy.tidied
                    row == Row.Hide -> Copy.hidden
                    removeVerb == RemoveVerb.Unpin -> Copy.unpinned
                    removesFolder -> Copy.offHome
                    else -> Copy.removed }, nowMillis(), after = if (bulkIds != null) home.bulkAfter ?: home.board else home.board).withFolderCleanup(home.board)
                undoFocus = beforeFocus
                undoGrid = beforeGrid
                forgottenHold?.let { undoHold = undo!! to it }
            }
            publish(model.copy(undoVerb = activeUndo()?.verb))
        }
        return result
    }

    private fun applyMeaning(meaning: Meaning, screen: HostScreen, repeatCount: Int, inputWindow: String): Effect? {
        if (model.storage != null && model.dialog == null && model.savePicker == null && model.saveFix == null) {
            val before = model
            val (next, effect) = reduce(before, meaning, screen, repeatCount)
            if (effect is Effect.DeleteStorage) {
                if (repeatCount == 0 && inputWindows[inputWindow] != false) startStorageHold(effect.ids, inputWindow)
                return null
            }
            if (before != next) {
                publish(next)
                cue(model.themeIndex, when (meaning) {
                    Meaning.Back -> "back"
                    Meaning.MoveUp, Meaning.MoveDown, Meaning.MoveLeft, Meaning.MoveRight, Meaning.LetterBackward, Meaning.LetterForward -> "move"
                    else -> "confirm"
                })
            }
            return effect
        }
        if ((model.saveSetup != null || model.saveFix != null) && model.dialog == null) {
            val before = model
            val (next, effect) = reduce(model, meaning, screen, repeatCount)
            // The press that closes the page stays its own until the key comes up, so a held Done never reaches the grid.
            if (next.saveSetup == null) heldActions.capture(meaning.ordinal)
            publish(next)
            cueSaveSetup(meaning, before, model, effect)
            return effect
        }
        if (model.savePicker != null) {
            val (next, effect) = reduce(model, meaning, screen, repeatCount)
            publish(next)
            return effect
        }
        if (model.gameAbout != null && model.dialog == null) {
            val before = model
            val (next, effect) = reduce(model, meaning, screen, repeatCount)
            // The press that closes the page stays its own until the key comes up, so a held B never reaches the grid.
            if (next.gameAbout == null) heldActions.capture(meaning.ordinal)
            publish(next)
            cueMeaning(meaning, before, model)
            return effect
        }
        if (artPicker != null) {
            artInput(meaning)
            return null
        }
        if (model.panel == null && home.releaseMenu()) publish(model)
        if (meaning == Meaning.ActivateBottom && model.panel == null && showingHome() && find == null &&
            model.dialog == null && model.settings == null && homeKeys() == HomeKeys.Idle && home.restoredGapAt(model.focus.cellIndex) != null) {
            if (repeatCount > 0) return null
            heldActions.capture(meaning.ordinal)
            return changeHome { removeHomeTile(it) }
        }
        // A on a restored place that waits for RomM signs in, as its hint and its hero say.
        if (meaning == Meaning.Activate && homeActive() && model.panel == null && find == null && model.dialog == null && model.settings == null &&
            !model.connectOpen && homeKeys() == HomeKeys.Idle && model.focus.chrome == null && gapNeedsSignIn()) {
            if (repeatCount > 0) return null
            heldActions.capture(meaning.ordinal)
            val (next, effect) = model.openRommSignIn(model.focus)
            publish(next)
            return effect
        }
        // A or X on Home's Add games tile, or in an empty All games, offers the ways to bring games,
        // the one that fits first. It is an action, not a thing, so Y has nothing to move or file there, unless it undoes.
        if (onAddGames() && (meaning == Meaning.Activate || meaning == Meaning.ActivateBottom || meaning == Meaning.Options && !undoOffered())) {
            if (meaning == Meaning.Options || repeatCount > 0) return null
            heldActions.capture(meaning.ordinal)
            publish(model.copy(dialog = addGamesDialog(model.layout.gridScreen, model.romFolderOffer)))
            cue(model.themeIndex, "open")
            return null
        }
        // An empty collection's one thing is Add games: Y has nothing there, unless it undoes, and
        // must not send the focus up to R1, where A would then open R1 instead (review-D 116).
        if (meaning == Meaning.Options && model.dialog == null && model.panel == null && model.focus.chrome == null &&
            emptyCollection() != null && !undoOffered()) return null
        if (meaning == Meaning.ActivateBottom && model.dialog == null && model.panel == null &&
            model.settings == null && model.playActivity == null && model.gameAbout == null && model.saveConflict == null && !model.connectOpen &&
            homeKeys().let { it == HomeKeys.Idle || it == HomeKeys.AllLibrary || it == HomeKeys.FindResults } &&
            focusedCanClose()) {
            if (repeatCount > 0) return null
            heldActions.capture(meaning.ordinal)
            return Effect.CloseGame(focusedPlayable()?.id)
        }
        find?.takeIf { findActive() }?.let { return findOutcome(it.handle(meaning)) }
        if (meaning == Meaning.View && canOpenFind()) {
            openFind()
            return null
        }
        syncPills()
        if (homeActive() && !opensPill(meaning)) {
            val before = model
            val wasInFolder = home.board.openFolderId != null
            val wasAll = home.board.allOpen
            val wasSelecting = home.selection != null
            val wasHeld = home.board.hold != null
            val wasInGroup = home.board.hold?.openFolderId != null
            val step = home.handle(meaning, model.focus.cellIndex, repeatCount)
            if (step != null && step.handled) {
                commitHome(catalog = wasSelecting && meaning == Meaning.Back)
                fileMadeCollection()
                showBoard(step.focus ?: model.focus, keepDialog = true)
                home.takeMade()?.let(::showMadeCollection)
                if (!wasInFolder && home.openedFolderHasGame()) Log.i("Foldcade", "library-ui games")
                if (!wasHeld && home.board.hold != null) Log.i("Foldcade", "home-ui lifted")
                if (wasInGroup && home.board.hold?.openFolderId == null && home.board.hold != null) Log.i("Foldcade", "home-ui carried out")
                if (home.board.allOpen && !wasAll) Log.i("Foldcade", "home-ui all-games")
                val typed = step.cue
                if (typed != null) typed.slot?.let { cue(model.themeIndex, it) } else cueMeaning(meaning, before, model)
                return step.effect
            }
        }
        val before = model
        if (model.libraryGrid && model.panel == null && meaning == Meaning.Options) librarySavesMenuGame = libraryEntry(model)?.game
        val current = if (model.libraryGrid) model else withShelf(model)
        val (next, effect) = reduce(current, meaning, screen, repeatCount)
        if (current.dialog?.kind == DialogKind.BackupDone && effect is Effect.DialogChoice && effect.button == app.foldcade.language.DialogButton.Library) {
            heldActions.capture(meaning.ordinal)
        }
        if (current.panel == null && next.panel?.level == PanelLevel.Actions && showingHome() && find == null) {
            home.keepMenu(current.tileActions?.game, folder = current.tileActions?.folderOnHome?.folderId?.takeIf { home.board.foldersOpen })
        }
        // L1 or R1 opening over Find's menu leaves Find: those drawers go places of their own.
        if (find != null && next.panel?.let { it.level == PanelLevel.Root || it.pendingSide != null } == true) find = null
        // Rows may change while a key is arriving (for example, Undo just expired). Guard
        // the reducer's actual effect, rather than trusting the row last drawn on screen.
        if (!completingDelete && (effect is Effect.RemoveDownload || effect is Effect.DeleteShortcut)) {
            val row = if (effect is Effect.RemoveDownload) Row.RemoveDownload else Row.DeleteShortcut
            val game = if (effect is Effect.RemoveDownload) effect.gameId else (effect as Effect.DeleteShortcut).gameId
            val panel = current.panel ?: return null
            val index = panelRows(panel, current).indexOf(row)
            if (index >= 0 && repeatCount == 0 && inputWindows[inputWindow] != false) {
                val key = if (meaning == Meaning.ActivateBottom) actionFaces(current.faceMap).bottomGlyph else promptKeyOf(current.faceMap.confirmKey) ?: PromptKey.FaceA
                heldActions.capture(meaning.ordinal)
                model = current.copy(panel = panel.copy(index = index),
                    deleteHold = DeleteHold(row, key, nowMillis(), game, meaning, inputWindow, inputKeys[inputWindow]), deleteProgress = 0f)
            }
            return null
        }
        // Removing a library folder from its Settings page is held first, as deleting a download is.
        if (!completingDelete && effect is Effect.ForgetFolder && current.settings != null) {
            val row = app.foldcade.language.settingsFocus(current)
            if (row is Row.ForgetFolder && repeatCount == 0 && inputWindows[inputWindow] != false) {
                heldActions.capture(meaning.ordinal)
                val key = promptKeyOf(current.faceMap.confirmKey) ?: PromptKey.FaceA
                model = current.copy(deleteHold = DeleteHold(row, key, nowMillis(), null, meaning, inputWindow, inputKeys[inputWindow]), deleteProgress = 0f)
            }
            return null
        }
        // Moving another game's play here is held first: it changes two games' time at once.
        if (!completingDelete && effect is Effect.MovePlayTime) {
            val page = current.playActivity
            if (page?.game != null && repeatCount == 0 && inputWindows[inputWindow] != false) {
                heldActions.capture(meaning.ordinal)
                val key = promptKeyOf(current.faceMap.confirmKey) ?: PromptKey.FaceA
                model = current.copy(
                    playActivity = next.playActivity?.copy(moved = page.moved),
                    deleteHold = DeleteHold(Row.MovePlay, key, nowMillis(), effect.from, meaning, inputWindow, inputKeys[inputWindow]),
                    deleteProgress = 0f,
                )
            }
            return null
        }
        // Removing a play session is held first, as deleting a download is.
        if (!completingDelete && effect is Effect.RemovePlaySession) {
            if (current.playActivity?.sessions != null && repeatCount == 0 && inputWindows[inputWindow] != false) {
                heldActions.capture(meaning.ordinal)
                val key = actionFaces(current.faceMap).bottomGlyph
                model = current.copy(deleteHold = DeleteHold(Row.RemoveSession, key, nowMillis(), effect.sessionId, meaning, inputWindow, inputKeys[inputWindow]), deleteProgress = 0f)
            }
            return null
        }
        if (current.panel?.forPlay == true && next.panel == null) heldActions.capture(meaning.ordinal)
        // The press that closes Play activity stays its own until the key comes up, so a held B never reaches the grid.
        if (current.playActivity != null && next.playActivity == null) heldActions.capture(meaning.ordinal)
        val wasSettings = current.settings
        val nowSettings = next.settings
        if (nowSettings != null && (wasSettings == null || wasSettings.inner != nowSettings.inner ||
                (!wasSettings.onRows && nowSettings.onRows))) heldActions.capture(meaning.ordinal)
        if (!next.connectOpen) connectToken = ""
        val targetGame = actionGame(current)
        val packageName = targetGame?.androidPackage
        val panelLabel = next.panel?.let { panel ->
            val row = app.foldcade.language.panelRows(panel, next).getOrNull(panel.index) ?: return@let null
            app.foldcade.language.rowText(row, next).label
        }
        if (panelLabel != null && (meaning == Meaning.LeftPanel || meaning == Meaning.MoveDown)) {
            Log.i("Foldcade", "home-ui row $panelLabel")
        }
        when (effect) {
            // Add to stays open, so the next choice is one press away, even when the game
            // leaves the collection on screen: the menu keeps acting on that game.
            is Effect.ToggleCollection -> {
                if (!model.libraryGrid) {
                    home.toggleCollection(next.focus.cellIndex, effect.folderId, effect.gameId)
                    commitHome()
                    syncHome()
                }
                publish(next.copy(notices = model.notices))
            }
            // Folders' switch, or Find's for a folder off Home, stays open too, so it can flip back
            // while the tile under it dims or lights. Find's list follows it.
            is Effect.FolderOnHome -> {
                if (!model.libraryGrid) {
                    home.setFolderOnHome(effect.folderId, effect.on, next.focus.cellIndex)
                    commitHome()
                    syncHome()
                    find?.refresh(findEntries())
                }
                publish(next.copy(notices = model.notices, shelfEpoch = next.shelfEpoch + 1))
            }
            else -> publish(next)
        }
        cueMeaning(meaning, before, model, effect)
        if (effect == Effect.DismissButtonLabels) {
            store.saveButtonPrompt(inputDeviceKey, store.buttonPromptConfirm(inputDeviceKey), dismissed = true)
        }
        val handled = when (effect) {
            is Effect.ToggleCollection -> null
            is Effect.MoveApp -> (effect.gameId ?: packageName?.let(::androidHomeId))?.let { id ->
                changeTile {
                    home.ensureAppFolder(effect.folderId)
                    home.placeIn(id, effect.folderId)
                }
            }
            is Effect.Hide -> (effect.gameId ?: current.tileActions?.game)?.let { id -> changeTile { home.hide(id) } }
            is Effect.OpenFolder -> {
                openHomeFolder(effect.folderId)
                null
            }
            is Effect.ChooseArt -> {
                if (artPickerAvailable()) {
                    // The picker previews on the game's own tile and hero, so from Find it goes there first.
                    if (find != null) effect.gameId?.let(::bringTile)
                    val game = actionGame(current, effect.gameId ?: current.tileActions?.game)
                    game?.let(::artQuery)?.let {
                        keptArtTarget = if (current.tileActions?.kept == true) game.id to current.focus else null
                        artPicker = ArtPickerState(it.key, match = savedArtMatch(it.key))
                    }
                }
                null
            }
            is Effect.SelectTile -> {
                home.startSelection(effect.gameId)
                showBoard(model.focus, keepDialog = true)
                null
            }
            is Effect.Bulk -> {
                val focus = model.focus.cellIndex
                home.bulk(effect.action, effect.ids, effect.collectionId, focus)
                commitHome()
                syncHome()
                showBoard(model.focus, keepDialog = true)
                null
            }
            Effect.MoveTile -> {
                if (current.tileActions?.move == true) pickUpHome(model.focus.cellIndex)
                null
            }
            Effect.Tidy -> changeHome { home.tidyBoard(it) }
            is Effect.SetGamePlayerChoice -> {
                setGamePlayerChoice(effect.gameId, effect.choice)
                null
            }
            is Effect.SetGameFan -> {
                val tile = tileOf(effect.gameId)
                if (effect.tier == null) {
                    (listOf(tile) + sameGroups()[tile].orEmpty() + effect.gameId).distinct().forEach { store.setGameFan(it, null) }
                } else store.setGameFan(tile, effect.tier)
                onGameFanChanged()
                publish(model.copy(shelfEpoch = model.shelfEpoch + 1))
                null
            }
            is Effect.SetSystemPlayerChoice -> {
                val id = canonicalSystem(effect.platformId)
                store.setSystemPlayerChoice(id, effect.choice)
                onPlayerChoiceChanged("system:$id")
                refreshSaveHealth()
                publish(model.copy(shelfEpoch = model.shelfEpoch + 1))
                null
            }
            is Effect.SortFolder -> {
                sortFolder(effect)
                null
            }
            is Effect.NewCollection -> {
                // Naming takes the keyboard Find has, so Find gives way to it, on Home.
                if (find != null) {
                    find = null
                    if (!showingHome()) home.showRoot().let { showBoard(GridFocus(cellIndex = it, lastColumn = GridStrip.column(it)), keepDialog = true) }
                }
                changeHome { home.newCollection(it, effect.gameId) }
            }
            is Effect.ShowOnHome -> {
                showOnHome(effect.id)
                null
            }
            Effect.RenameFolder -> changeHome { home.startRename(it); it }
            Effect.ChooseFolderIcon -> changeHome { home.pickIcon(it); it }
            // Remove takes a tile off the spot it is in on Home. Find and All have no spots, so none there.
            Effect.RemoveTile -> if (showingHome() && find == null) changeHome { removeHomeTile(it) } else null
            is Effect.ShowHidden -> {
                effect.id?.let { id ->
                    val wasFolder = id in home.board.retired
                    home.show(id)
                    commitHome()
                    if (!wasFolder) syncHome() else { commitHome(); find?.refresh(findEntries()) }
                    publish(model.copy(shelfEpoch = model.shelfEpoch + 1))
                }
                null
            }
            Effect.Undo -> {
                activeUndo()?.let { saved ->
                    undoHold?.takeIf { it.first.board === saved.board }?.second?.let { (id, sources, serial) ->
                        val waiting = sources.filterTo(mutableSetOf()) { (restoreReports[it] ?: 0) <= serial }
                        if (waiting.isNotEmpty()) {
                            restoreHolds = store.updateRestoreHolds { it.copy(sources = it.sources + (id to waiting)) }
                        }
                    }
                    undo = null
                    home.restore(saved.adopt(sameAliases).restore(home.board))
                    syncHome()
                    model = model.copy(undoVerb = null, rewind = model.rewind + 1, panel = null)
                    if (undoGrid == HomeGrid.StandIns) showBoard(undoFocus, keepDialog = false)
                    else publish(model.copy(homeGrid = undoGrid, focus = undoFocus))
                    cue(model.themeIndex, "back")
                }
                null
            }
            is Effect.DeleteShortcut -> {
                effect.gameId?.let { id ->
                    val removed = homeShelf(home.faceOf(id))
                    home.deleteShortcut(id)
                    if (removed.libraryId == GameNativeLibrary.ID) {
                        val game = (plugins.library(GameNativeLibrary.ID) as? GameNativeLibrary)?.confirmed()
                            ?.firstOrNull { it.remoteKey == removed.remoteKey }
                        if (game != null && game.gameSource != "SHORTCUT") {
                            val exportId = "gamenative.${game.gameSource}_${game.appId}"
                            if (exportId != id) {
                                deletedGameNativeExports += exportId
                                home.deleteShortcut(exportId)
                            }
                        }
                    }
                    commitHome()
                    removed.remoteKey?.let { key ->
                        when (removed.libraryId) {
                            MoonlightLibrary.ID -> onMoonlightRemoved(key)
                            DroidDeckLibrary.ID -> onDroidDeckRemoved(key)
                            GameNativeLibrary.ID -> onGameNativeRemoved(key)
                        }
                    }
                    showBoard(model.focus, keepDialog = false)
                    cue(model.themeIndex, "notify")
                }
                null
            }
            Effect.OpenAll -> {
                openHomeAll()
                Log.i("Foldcade", "home-ui all-games")
                null
            }
            Effect.ToggleAddNew -> {
                applyHomeAddNew(next.addNewToHome)
                null
            }
            is Effect.RecentOnHome -> changeHome { home.setRecentOnHome(effect.on, it) }
            Effect.OpenFolders -> {
                openHomeFolders()
                null
            }
            is Effect.FolderOnHome -> null
            Effect.GoHome -> {
                goHome()
                null
            }
            Effect.EditField -> {
                typingRequest++
                null
            }
            is Effect.OpenPlayDay -> {
                openPlayDay(effect.date, effect.game)
                null
            }
            is Effect.OpenPlayGame -> {
                openPlayGame(effect.gameId)
                null
            }
            else -> effect
        }
        // Once the menu has closed and acted, the grid's focused slot leads again.
        if (model.panel == null && home.releaseMenu()) publish(model)
        return handled
    }

    fun homeKeys(): app.foldcade.language.HomeKeys {
        if (model.storage != null) return HomeKeys.Idle
        if (artPicker != null) return app.foldcade.language.HomeKeys.ChoosingArt
        if (model.panel != null && home.selection != null) return HomeKeys.Selecting
        if (model.dialog != null || model.panel != null || model.playActivity != null || model.gameAbout != null ||
            model.saveConflict != null || model.savePicker != null || (model.saveSetup != null || model.saveFix != null) || model.connectOpen
        ) {
            return app.foldcade.language.HomeKeys.Idle
        }
        // On its results Find takes the grid's keys: A, X and Y mean what they do on a tile. Its
        // own state still guards a held key, since A on a folder closes Find under it.
        find?.takeIf { findActive() }?.let { return if (it.onResults) HomeKeys.FindResults else HomeKeys.Finding }
        if (model.libraryGrid || model.homeGrid != HomeGrid.StandIns) {
            return app.foldcade.language.HomeKeys.Idle
        }
        return home.keys()
    }

    fun homeSelection(): HomeSelection? = if (showingHome()) home.selection else null

    fun homeFace(index: Int): HomeFace? = home.face(index)

    /**
     * True while a grid opened from a command center must stay: a dialog, menu or page is up, a
     * name is being typed, a collection's icon is being chosen, or Find is open. Its idle timer would
     * otherwise drop the grid mid-word or mid-choice and leave the keyboard, editor or page open
     * with nothing to act on.
     */
    fun holdsCommandCenter(): Boolean =
        model.folderGuide != null || model.savePicker != null || (model.saveSetup != null || model.saveFix != null) || model.dialog != null || model.panel != null || model.connectOpen || typing() != null || home.iconPick != null || home.selection != null || find != null ||
            // Settings, Play activity and a game's About opened from that grid, as beside a game on the top screen.
            model.settings != null || model.playActivity != null || model.gameAbout != null

    /**
     * The collection or folder being named, as the top screen shows it over the name field.
     * Everything the keyboard shows comes from what it names, never from the grid's focus:
     * naming can begin with the focus on a game, or on a slot Add to just emptied.
     */
    fun typingHero(): HeroSubject? {
        if (!showingHome()) return null
        val id = home.renamingId ?: return null
        // A new collection is not on the board until Done; its preview stands for it.
        home.namingPreview?.takeIf { it.id == id }?.let { return folderHero(it, count = it.slots.count { slot -> slot != null }) }
        return home.board.folders[id]?.let(::folderHero)
    }

    /**
     * The collection open on Home while it holds no game, so its grid shows how to fill it
     * instead of tiles. Null anywhere else, and while Find is open over it.
     */
    fun emptyCollection(): HomeFolder? = if (showingHome() && find == null) home.emptyCollection() else null

    /**
     * A collection just named, made to hold the focused game: Y's card comes back on Add to with
     * the new collection's row focused and ticked, so the name and the game in it both show.
     * B closes it as usual. Nothing opens when the focus has left that game, as after Find.
     */
    private fun showMadeCollection(made: MadeCollection) {
        val shown = withShelf(model)
        if (!showingHome(shown) || shown.panel != null || shown.dialog != null || shown.tileActions?.game != made.gameId) return
        val index = collectionRows(shown.tileActions).indexOfFirst { it is Row.Collection && it.folderId == made.collectionId }
        if (index < 0) return
        home.keepMenu(made.gameId)
        publish(shown.copy(panel = tileMenu(shown.focus, shown.layout).copy(level = PanelLevel.Collections, index = index, via = PanelLevel.Actions)))
        cue(model.themeIndex, "notify")
    }

    /** Home's folder or collection [id], for its symbol on a menu row. */
    fun homeFolder(id: String): HomeFolder? = home.board.folders[id]

    /**
     * The folder or collection open on Home's grid, which the place pill over it names. Null at
     * Home's top level, in All games, Folders or Hidden, while Find is open, or in an empty
     * collection, whose own page names it.
     */
    fun openPlace(): HomeFolder? {
        if (!showingHome() || find != null) return null
        val board = home.board
        if (board.allOpen || board.foldersOpen) return null
        val folder = board.openFolderId?.let { board.folders[it] } ?: return null
        return folder.takeIf { home.emptyCollection() == null }
    }

    /** An empty collection keeps its name and look on the top screen, where an empty slot shows nothing. */
    fun emptyCollectionHero(): HeroSubject? = emptyCollection()?.let(::folderHero)

    /** All games open with no game in it. Its grid shows how to bring games instead of tiles. */
    fun emptyAll(): Boolean = showingHome() && find == null && home.emptyAll()

    /** All games with nothing in it keeps the name and look its Home tile has, where an empty slot shows nothing. */
    fun emptyAllHero(): HeroSubject? = if (!emptyAll()) null else home.faceOf(HOME_ALL).let { all ->
        HeroSubject.Folder(HeroFolder(key = HOME_ALL, name = all.title, count = 0, mark = all.mark))
    }

    /**
     * Hidden with nothing in it: the place itself, its shut eye and "Nothing hidden", so the top
     * screen names where the player is, as every other place does (review-B 135).
     */
    /** A library with nothing in it shows its focused button on the top screen. */
    fun noLibraryHero(): HeroSubject? = app.foldcade.language.noLibraryHero(model)

    fun emptyHiddenHero(): HeroSubject? =
        if (!model.libraryGrid && model.homeGrid == HomeGrid.Hidden && model.count == 0 && find == null) {
            HeroSubject.Folder(HeroFolder(key = HIDDEN_HERO_KEY, name = Copy.hiddenApps, count = null, mark = MARK_HIDDEN, note = Copy.noHiddenApps))
        } else null

    private fun folderHero(folder: HomeFolder, count: Int = folderCount(home.board, folder.id)): HeroSubject {
        val mark = collectionLook(folder)?.mark ?: folder.mark
        return HeroSubject.Folder(
            HeroFolder(key = folder.id, name = folder.name, count = count, mark = mark,
                apps = app.foldcade.language.countsApps(folder) { home.item(it)?.kind }, availability = folderLine(folder.id)),
        )
    }

    /** A tap on an empty collection's or an empty All games' Add games does what A does there, in one tap: it is the only thing to press. */
    fun touchAddGames(screen: HostScreen): Effect? {
        if (!homeActive() || artPicker != null || emptyCollection() == null && !emptyAll()) return null
        // The cursor may be on a pill. The tap names Add games, so it takes the cursor back first.
        if (model.focus.chrome != null) publish(model.copy(focus = model.focus.copy(chrome = null)))
        return onMeaning(Meaning.Activate, screen)
    }

    /** The open controller keyboard on Home. Null when none is open. */
    fun typing(): TypingSession? = if (showingHome()) home.typing else null

    /** The text being typed for a folder's name. Null when no keyboard is open. */
    fun renameDraft(): String? = typing()?.text

    /**
     * A new collection is made on the keyboard's Done, not by a Y action, so it is filed the way
     * [changeHome] files one: a game it admitted joins its platform folder at once, not at the next scan.
     */
    private fun fileMadeCollection() {
        if (!home.takeCreated()) return
        syncHome()
        commitHome()
    }

    /** A tap on the open keyboard: the cursor goes to that key or chip and presses it. */
    fun tapTyping(at: KeyFocus) {
        if (!homeActive()) return
        val step = home.tapTyping(at) ?: return
        commitHome()
        fileMadeCollection()
        showBoard(step.focus ?: model.focus, keepDialog = true)
        step.cue?.slot?.let { cue(model.themeIndex, it) }
        home.takeMade()?.let(::showMadeCollection)
    }

    /** Characters a hardware keyboard typed: onto Find's query, or the name on the open keyboard. */
    fun typeText(text: String): Effect? {
        find?.takeIf { findActive() }?.let { return findOutcome(it.typeText(text)) }
        if (!homeActive()) return null
        val step = home.typeText(text) ?: return null
        commitHome()
        fileMadeCollection()
        showBoard(step.focus ?: model.focus, keepDialog = true)
        step.cue?.slot?.let { cue(model.themeIndex, it) }
        return null
    }

    /**
     * Select opens Find over any grid of Home, All or a shelf, unless something else has
     * the keys: a menu, a page, a lifted tile, the keyboard, or a picker.
     */
    private fun canOpenFind(): Boolean =
        find == null && artPicker == null && !model.libraryGrid && model.dialog == null && model.panel == null &&
            model.settings == null && model.playActivity == null && model.gameAbout == null && model.saveConflict == null && model.savePicker == null && model.saveSetup == null && model.storage == null && !model.connectOpen &&
            (!showingHome() || home.keys().let { it == HomeKeys.Idle || it == HomeKeys.AllLibrary })

    /**
     * Opens Find on everything Home knows, the most recently played first. Over All games it
     * starts on Games, or on the system the open tab shows, so Search there looks through games.
     */
    fun openFind() {
        if (!canOpenFind()) return
        noteInput()
        val tab = if (showingHome() && home.board.allOpen) home.libraryView().tab else null
        find = FindSession(findEntries()) { filters -> if (tab == null) 0 else libraryFindFilter(tab, filters) }
        Log.i("Foldcade", "home-ui find")
        cue(model.themeIndex, "open")
        publish(model)
    }

    /** Closes Find. The grid under it still has its focus. */
    fun closeFind() {
        if (find == null) return
        find = null
        publish(model)
    }

    /** True while Find has the keys: open, with no menu, page or dialog over it. */
    private fun findActive(): Boolean =
        find != null && artPicker == null && model.dialog == null && model.panel == null && model.settings == null &&
            model.playActivity == null && model.gameAbout == null && model.saveConflict == null && model.savePicker == null && model.saveSetup == null && model.storage == null && !model.connectOpen

    /** Everything Find lists: the catalog and the groups on Home, then what only Hidden lists. */
    private fun findEntries(): List<FindEntry> {
        val hidden = hiddenRows()
        val hiddenIds = hidden.map { it.id }.toSet()
        val entries = home.findEntries().map { it.copy(hidden = it.id in hiddenIds) }
        val listed = entries.map { it.id }.toSet()
        return entries + hidden.filter { it.id !in listed }.map {
            FindEntry(it.id, it.title, if (it.id in home.board.retired) FindKind.Group
                else if (it.kind.isApp) FindKind.App else FindKind.Game,
                hidden = true, mark = it.mark)
        }
    }

    /** Does what a key in Find asked. A launch is the activity's to run, and Find closes once it has. */
    private fun findOutcome(outcome: FindOutcome): Effect? {
        when (outcome) {
            is FindOutcome.Stay -> {
                outcome.cue.slot?.let { cue(model.themeIndex, it) }
                publish(model)
            }
            FindOutcome.Close -> {
                closeFind()
                cue(model.themeIndex, "close")
            }
            is FindOutcome.Launch -> {
                cue(model.themeIndex, "launch")
                return Effect.Launch(model.focus.cellIndex, outcome.elsewhere)
            }
            is FindOutcome.OpenGroup -> {
                find = null
                // A folder off Home opens where it is, so its games are still a press away.
                val at = home.openGroup(outcome.id) ?: home.openOffHome(outcome.id)
                commitHome()
                showBoard(at?.let { GridFocus(cellIndex = it, lastColumn = GridStrip.column(it)) } ?: model.focus, keepDialog = true)
                cue(model.themeIndex, "activate")
            }
            // The tile menu, for the focused result, beside it as Y opens it on a grid.
            // The menu holds its result from here, and opens in the same step: a model published
            // without it in between would read as the menu closing.
            FindOutcome.Options -> {
                val session = find ?: return null
                session.holdMenu()
                val menu = model.copy(panel = app.foldcade.language.tileMenu(model.focus, model.layout))
                if (actionRows(withShelf(menu).tileActions).isNotEmpty()) publish(menu) else session.releaseMenu()
            }
        }
        return null
    }

    /** The line under a Find result's name: its platform or count, where it lives, and whether it is hidden. */
    fun findFacts(entry: FindEntry): List<String> =
        app.foldcade.language.findFacts(home.board, entry) { home.item(it)?.kind } + listOfNotNull(entry.id.takeIf { entry.kind != FindKind.Group }?.let(::downloadLine))

    /** A Find result as a game, for its tile's art and icon. */
    fun findGame(id: String): ShelfGame = homeShelf(home.faceOf(id))

    /**
     * A launch from Find has started. Find closes, so the grid is there to come back to. A game
     * that downloads first lands the ring on its place on Home, as Show on Home does but quietly,
     * so its tile and the top screen show the download.
     */
    fun closeFindAfterLaunch() {
        val id = find?.subject?.id
        // Find owns the version picker until its deferred launch takes over.
        if (model.panel?.forPlay == true || id != null && writingGameFiles(id)) return
        if (isDownloading(id) && showOnHome(id, burst = false)) return
        closeFind()
    }

    /** A tap on Find's keyboard. */
    fun tapFind(at: KeyFocus): Effect? = find?.takeIf { findActive() }?.let { findOutcome(it.tap(at)) }

    /** A tap on one of Find's filters. */
    fun tapFindFilter(at: Int): Effect? = find?.takeIf { findActive() }?.let { findOutcome(it.tapFilter(at)) }

    /** All games' tabs and the one open, for the bar over its grid, while All games is on screen. Null anywhere else, and with no game to find or sort. */
    fun libraryBar(): LibraryView? = if (showingHome() && home.board.allOpen && !home.emptyAll()) home.libraryView() else null

    /**
     * True while All games has the keys, so its bar takes taps: no Find, art chooser, menu, page,
     * dialog or lifted tile over it, which would each have the keys of their own.
     */
    private fun libraryBarLive(): Boolean =
        libraryBar() != null && find == null && artPicker == null && !model.connectOpen && home.keys() == HomeKeys.AllLibrary &&
            model.panel == null && model.settings == null &&
            model.playActivity == null && model.gameAbout == null && model.dialog == null && model.saveConflict == null && model.savePicker == null && model.saveSetup == null

    /** A tap on All games' tab [at]: it opens on its first game, as L2 and R2 do. */
    fun tapLibraryTab(at: Int) {
        if (!libraryBarLive() || !home.chooseLibraryTab(at)) return
        noteInput()
        cue(model.themeIndex, "move")
        showBoard(GridFocus(), keepDialog = true)
    }

    /** A tap on All games' Search: Find, as Select opens it there. */
    fun tapLibrarySearch() {
        if (libraryBarLive()) openFind()
    }

    /** A tap on one of Find's results: the first focuses it, a second opens it. */
    fun tapFindResult(at: Int): Effect? = find?.takeIf { findActive() }?.let { findOutcome(it.tapResult(at)) }

    /** Find's keys for the hint row. Null while Find is closed or covered. */
    fun findHints(): List<HintKey>? {
        val session = find?.takeIf { findActive() } ?: return null
        return if (session.onResults) {
            findResultHints(model.faceMap, screens = focusedLaunchesOnOneScreen(), options = hasOptions(), play = focusedPlayKey(), close = focusedCanClose(), playOn = model.playScreen())
        } else {
            findKeyboardHints(model.faceMap, typed = session.query.isNotEmpty())
        }
    }

    /**
     * Show on Home: leaves Find, All, or whatever is open for where [id] lives on Home (see
     * [app.foldcade.language.homeLanding]), opening its folder or collection when it is in one,
     * and lands the ring there with a burst.
     */
    fun showOnHome(id: String?): Boolean = showOnHome(id, burst = true)

    /** [showOnHome], with the ring's burst and sound only when [burst]. False when [id] is nowhere on Home. */
    private fun showOnHome(id: String?, burst: Boolean): Boolean {
        if (id == null) return false
        artPicker = null
        find = null
        val index = home.reveal(id)
        if (index == null) {
            publish(model)
            return false
        }
        commitHome()
        showBoard(GridFocus(cellIndex = index, lastColumn = GridStrip.column(index)), keepDialog = true)
        if (burst) {
            revealPulse++
            cue(model.themeIndex, "notify")
        }
        Log.i("Foldcade", "home-ui shown ${home.face(index)?.title.orEmpty()}")
        return true
    }

    /** Called before play history can reorder the grid or the player can outlive Home. */
    fun noteGameLaunched(id: String) {
        // A start that took its time, a download or a save, may have let About open meanwhile. The game is what is shown now.
        model.gameAbout?.let { page -> publish(model.copy(gameAbout = null, focus = page.grid)) }
        val tile = tileOf(id)
        homeReturn = HomeReturn(tile, false, Long.MAX_VALUE)
        store.setPendingHomeGame(tile)
        ignoreReturnRepeats = false
    }

    /**
     * An app opened for a game's sake, as an emulator's first setup from that game's message:
     * back from [appId], Home returns to [gameId] instead of the app's own tile. Any app's return clears it.
     */
    fun returnToAfter(appId: String, gameId: String) {
        appReturn = appId to tileOf(gameId)
    }

    private var appReturn: Pair<String, String>? = null

    /** The game an app opened for it returns to, until that app or another comes back. */
    internal val appReturnGame: String? get() = appReturn?.second

    /** A Home recall or a player leaving its panel gives the launched tile the cursor once. */
    fun noteHomeReturned(returnedId: String? = null) {
        val asked = appReturn?.takeIf { it.first == returnedId }?.second
        if (returnedId != null) appReturn = null
        // The game that asked is the return, as if it had been launched: the app it opened was for it.
        if (asked != null && homeReturn?.id?.let(::tileOf) != asked) {
            homeReturn = HomeReturn(asked, false, Long.MAX_VALUE)
            store.setPendingHomeGame(asked)
        }
        val tile = (asked ?: returnedId)?.let(::tileOf)?.takeIf { id ->
            id == homeReturn?.id?.let(::tileOf) || id == store.pendingHomeGame()?.let(::tileOf) ||
                home.catalog().any { it.id == id }
        }
        // Home on the free screen, or another app leaving it, is not a return: the game is still open beside it.
        // A game that did leave is one, even with another still open.
        val launched = homeReturn?.id?.let(::tileOf)
        if (tile == null && launched != null && tileIds(launched).any(store.session::runs)) return
        if (tile != null && homeReturn?.id?.let(::tileOf) != tile) {
            homeReturn = HomeReturn(tile, false, Long.MAX_VALUE)
            store.setPendingHomeGame(tile)
        }
        val pending = homeReturn ?: return
        if (!pending.ready) {
            homeReturn = pending.copy(ready = true, untilMillis = nowMillis() + HOME_RETURN_WAIT_MS)
            ignoreReturnRepeats = true
        }
        noteShelfChanged()
    }

    /** Checked before the command center too, so a held game key cannot open its grid. */
    fun swallowsHomeReturnRepeat(repeatCount: Int): Boolean {
        if (repeatCount > 0) return ignoreReturnRepeats
        ignoreReturnRepeats = false
        return false
    }

    private fun cancelHomeReturn(keepSaved: Boolean = false) {
        homeReturn = null
        if (!keepSaved) store.setPendingHomeGame(null)
    }

    /** A start that did not go in, or a game that left while the user browsed beside it: nothing to come back to. */
    fun forgetGameLaunch() = cancelHomeReturn()

    /** A key or a touch the player made. A restore after it no longer moves the ring, see [armRestoreReveal]. */
    private fun noteInput() {
        restoreReveal = null
        cancelHomeReturnOnInput()
    }

    private fun cancelHomeReturnOnInput() {
        if (homeReturn?.ready == true) cancelHomeReturn()
    }

    private fun homeReturnBlocked(): Boolean =
        find != null || artPicker != null || model.panel != null || model.dialog != null || model.settings != null ||
            model.playActivity != null || model.gameAbout != null || model.saveConflict != null || model.savePicker != null || (model.saveSetup != null || model.saveFix != null) ||
            model.connectOpen || home.board.editing || home.selection != null || home.typing != null || home.iconPick != null

    private fun landHomeReturn() {
        val pending = homeReturn?.takeIf { it.ready } ?: return
        if (nowMillis() > pending.untilMillis || homeReturnBlocked()) {
            cancelHomeReturn()
            return
        }
        val id = tileOf(pending.id)
        if (id in home.board.hidden) {
            cancelHomeReturn()
            return
        }
        // Saved board slots can arrive before their library records. They cannot launch yet.
        val known = home.catalog().any { it.id == id && !it.placeholder }
        if (!known && awaitingHomeTile(id)) return
        if (!known) {
            cancelHomeReturn()
            return
        }
        val landed = focusGridId(id, leftmost = true) ||
            (app.foldcade.language.homeLanding(home.board, id) != null && showOnHome(id, burst = false))
        // Home on the free screen leaves the game running on the other one.
        cancelHomeReturn(keepSaved = landed && tileIds(id).any(store.session::runs))
        if (landed) {
            ignoreReturnRepeats = true
            homeLandedAt = nowMillis()
        }
    }

    /** The current grid's tile, without Find or a menu substituting its own subject. */
    private fun gridFocusId(): String? {
        if (model.focus.chrome != null || homeReturnBlocked()) return null
        return when {
            model.libraryGrid -> libraryEntry(model)?.game?.let { tileOf(homeGameId(it.backendId, it.remoteKey)) }
            showingHome() -> home.face(model.focus.cellIndex)?.takeUnless { it.empty }?.id
            else -> null
        }
    }

    private fun gridIndexOf(id: String): Int =
        when {
            model.libraryGrid && model.gridKind == GridKind.Games -> (0 until model.count).firstOrNull { index ->
                entries.getOrNull(displaySource(model, index))?.game?.let { tileOf(homeGameId(it.backendId, it.remoteKey)) } == id
            } ?: -1
            showingHome() -> home.faces().indexOfFirst { !it.empty && it.id?.let(::tileOf) == id }
            else -> -1
        }

    /** Back from browsing returns to the transfer. Only another press there cancels it. */
    fun browsingDownload(id: String): Boolean =
        isDownloading(id) && !homeReturnBlocked() && gridFocusId()?.let(::tileOf) != id &&
            activityFor(id)?.cancellableTransfer == true && gridIndexOf(id) >= 0

    fun returnToDownload(id: String): Boolean = browsingDownload(id) && focusGridId(id)

    private fun focusGridId(id: String, leftmost: Boolean = false): Boolean {
        val index = gridIndexOf(id)
        if (index < 0) return false
        publish(model.copy(firstColumn = if (leftmost) 0 else model.firstColumn,
            focus = GridFocus(cellIndex = index, lastColumn = GridStrip.column(index))))
        return true
    }

    /**
     * Closes Find onto the game's place on Home, as Show on Home lands there, or onto the game in All
     * when it is nowhere on Home. Art chosen from Find's menu opens its picker there.
     */
    private fun bringTile(id: String) {
        if (showOnHome(id, burst = false)) return
        openHomeAll()
        val at = home.allIndexOf(id).takeIf { it >= 0 } ?: return
        showBoard(GridFocus(cellIndex = at, lastColumn = GridStrip.column(at)), keepDialog = true)
    }

    /**
     * [change] to the game a menu acts on, from Home, All or Find. On the board the focus keeps
     * its slot, or the last tile when the game left the end of the grid.
     */
    private fun changeTile(change: () -> Unit): Effect? =
        if (showingHome() && find == null) changeHome { change(); it.coerceAtMost((home.visibleCount() - 1).coerceAtLeast(0)) }
        else changeFound { change() }

    /** Runs one Y menu action Find opened on its focused result. Find stays, over the same grid. */
    private fun changeFound(change: (Int) -> Unit): Effect? {
        change(model.focus.cellIndex)
        commitHome()
        syncHome()
        publish(model.copy(shelfEpoch = model.shelfEpoch + 1))
        return null
    }

    /** The open collection icon picker and that collection's name, for the top screen. Null when closed. */
    fun folderIconPick(): Pair<IconPick, String>? {
        if (!showingHome()) return null
        val pick = home.iconPick ?: return null
        return pick to home.board.folders[pick.folderId]?.name.orEmpty()
    }

    /** When the home tile [id] last took a new look, or 0. Its tile settles into it. */
    fun settledAt(id: String?): Long = home.settled?.takeIf { it.first == id }?.second ?: 0L

    /**
     * True when the focused tile is a game that A opens on the top screen and X
     * on the bottom: one that takes one screen, while both screens are Foldcade's.
     */
    fun focusedLaunchesOnOneScreen(): Boolean {
        if (!store.session.bothScreensFree()) return false
        val game = focusedPlayable() ?: return false
        return !game.waitingForRomm && !game.occupiesBothDisplays && !isPaused(focusedTileId(game)) && !focusedRecomp(game)
    }

    /** What A says for the focused game when it is not a choice of screens. */
    fun focusedPlayKey(): PlayKey {
        if (focusedOpensPlace()) return PlayKey.Open
        val game = focusedPlayable() ?: return PlayKey.None
        return when {
            isPaused(focusedTileId(game)) -> if (canResumeGame(focusedTileId(game))) PlayKey.Resume else PlayKey.Play
            focusedRecomp(game) -> PlayKey.Top
            game.waitingForRomm || game.occupiesBothDisplays -> PlayKey.Play
            else -> PlayKey.None
        }
    }

    private fun focusedRecomp(game: ShelfGame): Boolean {
        val platform = game.platformId ?: return false
        return effectivePlayerResolution(focusedTileId(game), platform, game = focusedRecord()).player is RecompPlayer
    }

    /** The focused tile on Home or in Folders is a folder, a collection, or All games, which A opens. */
    private fun focusedOpensPlace(): Boolean {
        if (find != null || model.focus.chrome != null || model.libraryGrid || !showingHome()) return false
        val face = home.face(model.focus.cellIndex) ?: return false
        return !face.empty && (face.folder || face.allTile)
    }

    /** The focused tile when it is a game A would start. */
    private fun focusedPlayable(): ShelfGame? {
        if (find == null && model.focus.chrome != null) return null
        if (model.libraryGrid && model.gridKind != GridKind.Games) return null
        val found = find?.subject
        if (found != null && found.kind == FindKind.Group) return null
        val face = if (find == null && (showingHome() || home.board.allOpen)) home.face(model.focus.cellIndex) else null
        if (face != null && (face.folder || face.allTile || face.empty)) return null
        return focusedGame()?.takeUnless { it.emptyShelfHint }
    }

    /** The tile a focused game plays under. A library grid names a copy, which may be folded into another tile. */
    private fun focusedTileId(game: ShelfGame): String = tileOf(game.id)

    /** True when Y would open a menu for the focused tile. A grid with no tiles opens one only for Undo. */
    fun hasOptions(): Boolean =
        !(onAddGames() && !undoOffered()) && (model.focus.chrome == null || find != null) && actionRows(model.tileActions).isNotEmpty() &&
            (find != null || model.count > 0 || model.tileActions?.undo == true)

    fun homeEditing(): Boolean =
        showingHome() && home.board.editing && model.dialog == null && model.panel == null

    fun homeAllOpen(): Boolean =
        showingHome() && home.board.allOpen && model.dialog == null && model.panel == null

    fun homeLiftedIndex(): Int? = home.board.hold?.index

    /** The tile in the hand on Home, for the grid to draw lifted. Null while none is. */
    fun homeCarry(): HomeCarry? = if (homeEditing()) home.carry() else null

    /**
     * The ids in the Home board's slots on screen, a folder's when one is open. Empty in All
     * or off Home. The grid reads it to glide a tile that changed slots.
     */
    fun homeSlots(): List<String?> =
        if (showingHome() && !home.board.allOpen && !home.board.foldersOpen) app.foldcade.language.visibleSlots(home.board) else emptyList()

    /** The face of Home game or group [id] wherever it is, for a tile drawn in the hand. */
    fun homeFaceOf(id: String): HomeFace = home.faceOf(id)

    /** The tile [homeFaceOf] draws, with what its art is found by. */
    fun homeTileOf(id: String): ShelfGame = homeShelf(home.faceOf(id))

    /** What a drop does now on Home, which A's hint names. */
    fun homeHoldDrop(): HoldDrop = home.holdDrop() ?: HoldDrop.Place

    fun homeAnimToken(): String = home.animToken()

    /** The tile [id]'s game is only on a server: no copy of it is on this device. */
    fun onServer(id: String): Boolean =
        home.copies(id).let { copies -> copies.isNotEmpty() && copies.all { it.availability == Availability.RemoteOnly } }

    /** A copy of the tile [id]'s game is downloading. The tile pulses its cloud. */
    fun isDownloading(id: String?): Boolean = id != null && downloading.isNotEmpty() && tileIds(id).any { it in downloading }

    /**
     * Steps a folder's Sort from its menu, which stays open on that row. The grid reorders
     * behind it, and the focus, the menu's own included, follows the game it was on.
     */
    private fun sortFolder(effect: Effect.SortFolder) {
        if (!showingHome() || find != null) return
        // Saved, as any edit is, then read again at once, so Most played orders by play time
        // the catalog had not read yet.
        val at = home.stepSort(effect.folderId, effect.direction, model.focus.cellIndex) {
            commitHome()
            syncHome()
        }
        val grid = GridFocus(cellIndex = at, lastColumn = GridStrip.column(at))
        publish(model.copy(focus = grid, panel = model.panel?.copy(grid = grid), shelfEpoch = model.shelfEpoch + 1))
        // Move and Tidy come and go with Custom, so the rows were read again. Sort keeps the highlight.
        val open = model.panel ?: return
        val row = panelRows(open, model).indexOf(Row.SortFolder)
        if (row >= 0 && row != open.index) model = model.copy(panel = open.copy(index = row))
    }

    /** Runs one Y menu action on the focused home tile. [change] returns the index to focus after. */
    private fun changeHome(change: (Int) -> Int): Effect? {
        if (model.libraryGrid) return null
        val onHome = showingHome()
        val index = change(model.focus.cellIndex)
        commitHome()
        // A folder Foldcade made goes the moment its last game leaves it, not at the next scan.
        syncHome()
        commitHome()
        if (home.renamingId != null || onHome) showBoard(GridFocus(cellIndex = index, lastColumn = GridStrip.column(index)), keepDialog = true)
        else publish(model.copy(shelfEpoch = model.shelfEpoch + 1))
        return null
    }

    /** L1's Home: the board's top level, from a folder, All, or a shelf. The last root tile keeps the focus. */
    fun goHome(fromRecall: Boolean = false) {
        // The other Home window can receive the same recall after the game has already landed.
        if (fromRecall && homeLandedAt?.let { nowMillis() - it < HOME_RECALL_ECHO_MS } == true) return
        noteInput()
        artPicker = null
        find = null
        val rootFocus = model.focus.takeIf {
            showingHome() && home.board.atRoot
        }
        val index = home.showRoot()
        syncHome()
        showBoard(rootFocus ?: GridFocus(cellIndex = index, lastColumn = GridStrip.column(index)), keepDialog = true)
        Log.i("Foldcade", "library-ui home")
    }

    /**
     * A game's name for the Play activity page, wherever it lives. Null for one
     * Foldcade no longer knows. History from before the home id kept a library
     * game under its bare remote key, so a key one library game still has names it.
     */
    fun playTitle(gameId: String): String? = libraryTitle(gameId) ?: home.game(gameId)?.label

    /** The catalog as last merged: a new list whenever a library scan, sign-out, or install changes it. */
    fun catalogNow(): List<Any> = home.catalog()

    /** An installed app on Home as a game: in Android Games, a recomp, or flagged a game by Android. */
    fun isAndroidGame(packageName: String): Boolean =
        installed.any { it.packageName == packageName && appKind(it) == HomeKind.AndroidGame }

    /** Usage outside Foldcade counts as play only for games, including apps the player filed as games. */
    fun usageGameIds(): List<String> = installed.filter {
        // A recomp that plays library games would count each library launch twice, as emulators would.
        // Opening its own Android tile still records a session under the app's name.
        it.packageName !in playerPackages && appKind(it) == HomeKind.AndroidGame
    }.map { androidHomeId(it.packageName) }

    /**
     * [gameId]'s title in a catalog that has it now, or null for a game that is gone: its file
     * renamed, replaced, or removed, or its library signed out of. [playTitle] also reads the
     * games Home remembers after they leave, so it is not the test for gone.
     */
    fun libraryTitle(gameId: String): String? =
        home.item(gameId)?.title
            ?: Shelf.games.firstOrNull { it.id == gameId }?.title
            ?: installed.firstOrNull { androidHomeId(it.packageName) == gameId }?.label
            ?: home.catalog().singleOrNull { homeGameKey(it.id) == gameId }?.title

    /**
     * L1's Games and Apps: the board's Android folder [folderId], opened from wherever the grid
     * is. Back from it lands on its tile, as from any folder opened from its tile.
     */
    fun openHomeFolder(folderId: String) {
        artPicker = null
        find = null
        val index = home.openShelf(folderId)
        commitHome()
        showBoard(GridFocus(cellIndex = index, lastColumn = GridStrip.column(index)), keepDialog = true)
    }

    /** Edit home's Folders: every folder Foldcade makes, on Home or off it, in place of the board. */
    fun openHomeFolders() {
        artPicker = null
        find = null
        if (showingHome()) home.rememberRootFocus(model.focus.cellIndex)
        val index = home.showFolders()
        commitHome()
        showBoard(GridFocus(cellIndex = index, lastColumn = GridStrip.column(index)), keepDialog = true)
        Log.i("Foldcade", "home-ui folders")
    }

    /** Folders is on screen in place of the board. */
    fun homeFoldersOpen(): Boolean = showingHome() && home.board.foldersOpen

    fun openHomeAll() {
        artPicker = null
        find = null
        if (showingHome()) home.rememberRootFocus(model.focus.cellIndex)
        home.showAll()
        commitHome()
        showBoard(GridFocus(), keepDialog = true)
    }

    fun applyHomeAddNew(enabled: Boolean) {
        home.applyAddNew(enabled)
        commitHome()
        syncHome()
        publish(
            model.copy(
                addNewToHome = home.board.addNewToHome,
                shelfEpoch = model.shelfEpoch + 1,
            ),
        )
    }

    fun pickUpHome(index: Int) {
        if (model.libraryGrid || model.homeGrid != HomeGrid.StandIns) return
        if (model.dialog != null || model.panel != null || model.connectOpen) return
        home.startMove(index)
        if (home.board.hold != null) Log.i("Foldcade", "home-ui lifted")
        commitHome()
        showBoard(GridFocus(cellIndex = index, lastColumn = GridStrip.column(index)), keepDialog = true)
    }

    fun dragHome(meaning: Meaning) {
        if (home.board.hold == null) return
        home.drag(meaning)
        val index = home.board.hold?.index ?: return
        commitHome()
        showBoard(GridFocus(cellIndex = index, lastColumn = GridStrip.column(index)), keepDialog = true)
    }

    /**
     * Folds one backend's games into the curated board.
     * A later scan keeps placed tiles and only fills new ones when the setting is on.
     * Every library lands on the same board. An open panel or dialog stays open.
     * A snapshot ([settles] false) adds known games without pruning missing ones or finishing the source.
     */
    fun ingestLibrary(
        libraryId: String,
        entries: List<GridEntry>,
        platforms: List<Platform>,
        listedNames: Map<String, String> = emptyMap(),
        readAt: Long = deviceMark(),
        restoreReported: Boolean = true,
        settles: Boolean = true,
    ) {
        listedPlatformNames.putAll(listedNames.filterValues { it.isNotBlank() })
        val prefix = "lib:$libraryId:"
        if (settles) {
            if ((relisting[libraryId] ?: 0L) <= readAt) relisting.remove(libraryId)
            // A download or delete after [readAt] is newer than what the scan saw on disk.
            deviceEdited.entries.removeAll { (id, edit) -> id.startsWith(prefix) && edit.at <= readAt }
        }
        val items = ArrayList<HomeItem>()
        val remembered = HashMap<String, Game>()
        if (settles) sameSources.keys.removeAll { it.startsWith(prefix) }
        for (entry in entries) {
            val game = entry.game ?: continue
            val id = homeGameId(libraryId, game.remoteKey)
            val kind = when (libraryId) {
                "gamenative" -> HomeKind.GameNative
                "moonlight" -> HomeKind.Moonlight
                DroidDeckLibrary.ID -> HomeKind.DroidDeck
                else -> HomeKind.Rom
            }
            val title = entry.title.ifBlank { game.label }
            items += HomeItem(
                id = id,
                title = title,
                kind = kind,
                platformId = game.platformId,
                mark = kitMark(game.platformId),
                lastPlayedMillis = lastPlayedMillis(id) ?: 0L,
            )
            if (kind == HomeKind.Rom) {
                val fileName = entry.fileName
                if (fileName != null) catalogFileNames[id] = fileName else catalogFileNames.remove(id)
                sameSources[id] = SameSource(
                    key = sameKey(game.platformId, fileName),
                    rank = libraryRank(libraryId),
                    // A title that is only the file name, as a server without a match gives, does not name the tile.
                    named = fileName == null || (title != fileName && title != fileName.substringBeforeLast('.')),
                )
            }
            remembered[id] = deviceEdited[id]?.let { edit ->
                game.copy(availability = edit.availability, sizeBytes = edit.sizeBytes ?: game.sizeBytes)
            } ?: game
        }
        val replaced = if (settles) emptySet() else items.mapTo(HashSet()) { it.id }
        libraryItems = libraryItems.filterNot { if (settles) it.id.startsWith(prefix) else it.id in replaced } + items
        if (settles) {
            if (libraryId != "local-folder" && restoreReported) reportRestoreSources(setOf(libraryId))
            settledLibraries += libraryId
            libraryGames.keys.filter { it.startsWith(prefix) }.toList().forEach { libraryGames.remove(it) }
        }
        libraryGames.putAll(remembered)
        extraPlatforms = platforms.map { platform ->
            HomePlatform(
                id = platform.id,
                name = platform.displayName,
                aliases = platform.aliases,
                mark = kitMark(platform.id),
            )
        }
        noteShelfChanged()
    }

    /** A library that is no longer set up takes its tiles off the board. */
    fun dropLibrary(libraryId: String) {
        val prefix = "lib:$libraryId:"
        relisting.remove(libraryId)
        forgetGameFiles(libraryId)
        libraryItems = libraryItems.filterNot { it.id.startsWith(prefix) }
        settledLibraries += libraryId
        libraryGames.keys.removeAll { it.startsWith(prefix) }
        sameSources.keys.removeAll { it.startsWith(prefix) }
        noteShelfChanged()
    }

    /** A server game was downloaded. Its tile drops the cloud. */
    fun noteOnDevice(libraryId: String, remoteKey: String) {
        noteAvailability(libraryId, remoteKey, from = Availability.RemoteOnly, to = Availability.Cached)
    }

    /** A server game's download was deleted. Its tile shows the cloud again. */
    fun noteOffDevice(libraryId: String, remoteKey: String) {
        noteAvailability(libraryId, remoteKey, from = Availability.Cached, to = Availability.RemoteOnly)
    }

    private fun noteAvailability(libraryId: String, remoteKey: String, from: Availability, to: Availability) {
        val id = homeGameId(libraryId, remoteKey)
        deviceEdits += 1
        deviceEdited[id] = DeviceEdit(deviceEdits, to, deviceEdited[id]?.sizeBytes)
        val game = libraryGames[id] ?: entries.firstOrNull { it.game?.backendId == libraryId && it.game.remoteKey == remoteKey }?.game ?: return
        if (game.availability != from) return
        updateDeviceGame(id, game.copy(availability = to))
    }

    private fun updateDeviceGame(id: String, game: Game) {
        if (id in libraryGames) libraryGames[id] = game
        if (activeLibraryId == game.backendId) {
            entries = entries.map { entry ->
                if (entry.game?.backendId == game.backendId && entry.game.remoteKey == game.remoteKey)
                    entry.copy(game = game, availabilityLabel = availabilityCopy(game.availability))
                else entry
            }
            if (librarySavesMenuGame?.let { homeGameId(it.backendId, it.remoteKey) } == id) librarySavesMenuGame = game
        }
        noteShelfChanged()
        if (model.libraryGrid) publish(model)
    }

    private fun forgetGameFiles(libraryId: String) {
        if (gameFileMenu?.game?.backendId == libraryId) gameFileMenu = null
        if (dlcRecoveryMenu?.game?.backendId == libraryId) dlcRecoveryMenu = null
        editingFiles.entries.removeAll { it.value.game.backendId == libraryId }
        deviceEdited.keys.removeAll { libraryOf(it) == libraryId }
    }

    /** Keep the failed launch, including its requested display, independent of which grid is focused now. */
    internal fun offerDlcRecovery(title: String, launch: GameFileLaunch, failure: Throwable? = null): Boolean {
        if (model.dialog != null) return false
        val game = launch.game
        val id = homeGameId(game.backendId, game.remoteKey)
        val library = plugins.library(game.backendId) ?: return false
        val files = library.rommGameFiles(game) ?: return false
        val dialog = files.dlcRecovery(title, id, model.layout.gridScreen, failure) ?: return false
        dlcRecoveryMenu = RommGameMenu(id, game, library, files).also { it.launch = launch }
        showDialog(dialog)
        return true
    }

    internal suspend fun recoverDlc(subject: String?, button: DialogButton): GameFileLaunch? {
        val menu = dlcRecoveryMenu
        dlcRecoveryMenu = null
        if (button == DialogButton.NotNow) return null
        if (menu == null || menu.subject != subject) throw PluginException.Unavailable("Try playing again.")
        val missing = menu.missingPacks()
        return when (button) {
            DialogButton.TryAgain -> menu.launch
            DialogButton.PlayWithoutPack, DialogButton.PlayWithoutPacks ->
                writeGameFiles(menu, missing, enabled = false, launchPending = false, skipMissing = true)
            else -> null
        }
    }

    internal suspend fun changeGameFiles(
        subject: String, fileIds: Set<Long>, enabled: Boolean?, launchPending: Boolean, restoreSkipped: Set<Long> = emptySet(),
    ): GameFileLaunch? {
        val menu = gameFileMenu?.takeIf { it.subject == subject }
            ?: throw PluginException.Unavailable("The files for this game changed. Open the menu again.")
        return writeGameFiles(menu, fileIds, enabled, launchPending, restoreSkipped = restoreSkipped)
    }

    /** Main-thread reservation shared by both displays. The plugin moves its durable write to IO. */
    private suspend fun writeGameFiles(
        menu: RommGameMenu, fileIds: Set<Long>, enabled: Boolean?, launchPending: Boolean, skipMissing: Boolean = false,
        restoreSkipped: Set<Long> = emptySet(),
    ): GameFileLaunch? {
        val game = menu.game
        val id = homeGameId(game.backendId, game.remoteKey)
        // A reopened Y can show a first-play choice while it saves, but must not replace that launch.
        if (launchPending || editingFiles[id]?.let { it !== menu || it.pending.any { edit -> edit.launching } } == true ||
            id in downloading || id in removing || game.backendId in relisting) {
            throw PluginException.Unavailable("This game is busy. Try again when it finishes.")
        }
        val launching = menu.launch != null && (enabled == null || skipMissing)
        val edit = RommGameMenu.Edit(fileIds, enabled, launching, if (skipMissing) fileIds else restoreSkipped)
        editingFiles[id] = menu
        menu.pending += edit
        var saved: Game? = null
        if (model.panel != null) publish(model)
        try {
            val updated = menu.writes.withLock {
                if (editingFiles[id] !== menu) return null
                menu.change(edit, skipMissing)
            }
            if (editingFiles[id] !== menu) return null // The server changed during the write.
            deviceEdited[id] = DeviceEdit(++deviceEdits, updated.availability, updated.sizeBytes)
            updateDeviceGame(id, updated)
            saved = updated
            return if (launching) menu.launch?.copy(game = updated) else null
        } finally {
            menu.pending.remove(edit)
            if (menu.pending.isEmpty()) editingFiles.remove(id, menu)
            if (gameFileMenu === menu && model.panel != null) publish(model)
            edit.result.complete(saved)
        }
    }

    /** A press just after closing Y waits for the last choice that was visible to the player. */
    internal fun pendingGameFileEdit(game: Game) =
        editingFiles[homeGameId(game.backendId, game.remoteKey)]?.pending?.lastOrNull()?.result

    internal fun writingGameFiles(tile: String): Boolean = tileIds(tile).any { it in editingFiles }

    /** A fresh launch waits for an explicit choice. Resuming the running game never comes here. */
    internal fun holdForGameFiles(
        game: Game, screen: Panel, fresh: Boolean = false,
    ): Boolean {
        val id = homeGameId(game.backendId, game.remoteKey)
        if (id in editingFiles) return true
        val subject = if (model.libraryGrid) id else tileOf(id)
        val menu = gameFiles(subject, game)?.takeIf { it.needsChoice } ?: return false
        if (model.panel != null || modalOpen() || model.settings != null || model.connectOpen) return true
        when {
            model.libraryGrid -> librarySavesMenuGame = game
            find != null -> {
                if (find?.subject?.id != tileOf(id)) return true
                find?.holdMenu()
            }
            else -> home.keepMenu(tileOf(id))
        }
        menu.launch = GameFileLaunch(game, screen, fresh)
        gameFileMenu = menu
        publish(model.openVersionsForPlay(model.focus, model.layout.gridScreen))
        return true
    }

    /** Taken before a library scan reads the disk, and handed back to [ingestLibrary]. */
    fun deviceMark(): Long = deviceEdits

    /**
     * The focused home tile's game when its download can be deleted. Null when
     * it has no copy here, or while that copy is arriving, being checked, or deleted.
     */
    /**
     * The game a menu's Delete download named, when its download can be deleted: [gameId], or
     * the focused tile's game when null. The menu may have kept a game that left the slot on screen.
     */
    fun downloadFor(gameId: String?): Game? {
        if (gameId == null) return focusedDownload()
        if ((!showingHome() && find == null) || busyOnDevice(gameId)) return null
        return downloadOf(gameId)
    }

    fun focusedDownload(): Game? {
        if (!showingHome()) return null
        val id = focusedHomeFace()?.id ?: return null
        if (busyOnDevice(id)) return null
        return downloadOf(id)
    }

    /** The downloaded copy behind the tile [id]. Deleting it leaves a copy in a folder on the tile. */
    private fun downloadOf(id: String): Game? =
        home.copies(id).firstOrNull { game ->
            game.availability == Availability.Cached || plugins.library(game.backendId)?.rommGameFiles(game)?.hasDownload == true
        }

    private fun busyOnDevice(id: String): Boolean = isRunning(id) || tileIds(id).any { one ->
        one in downloading || one in removing || one in editingFiles || libraryOf(one) in relisting ||
            activity[one]?.cancellableTransfer == true
    }

    /** True while the game on [id]'s tile is still open in its player, in front or behind Home. */
    fun isRunning(id: String?): Boolean =
        id != null && running.isNotEmpty() && (tileOf(id) in running || tileIds(id).any { it in running })

    /** Still open in its player and on neither screen now: it waits behind Home, where A brings it back. */
    fun isPaused(id: String?): Boolean {
        if (id == null || !isRunning(id)) return false
        // On a screen under any id the tile has had, as a game started before a merge is.
        return (tileIds(tileOf(id)) + id).none(store.session::runs)
    }

    /** The tile [id] and the home id of each copy folded into it. */
    private fun tileIds(id: String): List<String> =
        if (id.startsWith(SAME_PREFIX)) listOf(id) + sameAliases.filterValues { it == id }.keys else listOf(id)

    /** What a library is doing with the tile [id]'s game, or with any copy of it. */
    private fun activityOf(id: String): TileActivity? =
        tileIds(id).firstNotNullOfOrNull { activity[it] } ?: TileActivity.Paused.takeIf { isPaused(id) }
            ?: streaming[id]?.let(TileActivity::OnHost)

    /**
     * [libraryId]'s connection is moving to another server. Delete download waits,
     * and no list clears that until [settleServerChange].
     */
    fun noteServerChanged(libraryId: String) {
        forgetGameFiles(libraryId)
        relisting[libraryId] = Long.MAX_VALUE
    }

    /** The move is saved and published, or failed. A list read after this clears the hold. */
    fun settleServerChange(libraryId: String) {
        if (relisting[libraryId] != Long.MAX_VALUE) return
        deviceEdits += 1
        relisting[libraryId] = deviceEdits
    }

    private val coreDownloadOwners = mutableMapOf<String, Any>()

    /** The same progress treatment for a local game and a library game. Main thread only. */
    fun noteCoreDownload(id: String, owner: Any, core: String, fraction: Float?) {
        coreDownloadOwners[id] = owner
        val next = TileActivity.Downloading(fraction, core = core)
        if (activity[id] != next) activity = activity + (id to next)
    }

    fun noteRecompCopy(game: Game, copying: Boolean) {
        val id = homeGameId(game.backendId, game.remoteKey)
        if (copying) activity = activity + (id to TileActivity.Downloading(null, copyingRom = true))
        else if ((activity[id] as? TileActivity.Downloading)?.copyingRom == true) activity = activity - id
    }

    fun endCoreDownload(id: String, owner: Any) {
        if (coreDownloadOwners[id] !== owner) return
        coreDownloadOwners.remove(id)
        if ((activity[id] as? TileActivity.Downloading)?.core != null) activity = activity - id
    }

    /** False when this game's download is already being deleted. */
    fun beginRemove(libraryId: String, remoteKey: String): Boolean {
        val id = homeGameId(libraryId, remoteKey)
        if (id in removing || id in editingFiles) return false
        removing = removing + id
        return true
    }

    fun endRemove(libraryId: String, remoteKey: String) {
        removing = removing - homeGameId(libraryId, remoteKey)
    }

    /** False when this game is already downloading, so a second press does nothing. */
    fun beginDownload(libraryId: String, remoteKey: String): Boolean {
        val id = homeGameId(libraryId, remoteKey)
        if (id in downloading || id in editingFiles) return false
        downloading = downloading + id
        return true
    }

    fun endDownload(libraryId: String, remoteKey: String) {
        val id = homeGameId(libraryId, remoteKey)
        downloading = downloading - id
        // The plugin refreshes partial files in ensureLocal's finally, after B has already closed the launch.
        val tile = model.tileActions
        if (tile != null && tile.versions.isNotEmpty() && (tile.game == id || tile.game == tileOf(id))) publish(model)
    }

    /**
     * Records what a library said it is doing with a game. A finished sync keeps
     * its mark for [Motion.durationSyncMark]; the time it ends is returned so the
     * caller can call [expireActivity] then. Anything else returns null.
     * [firmware] is Eden's firmware zip: the same fraction and pulse, with its own words.
     */
    fun noteActivity(
        libraryId: String,
        remoteKey: String,
        reported: GameActivity,
        nowMillis: Long,
        firmware: Boolean = false,
    ): Long? {
        val id = homeGameId(libraryId, remoteKey)
        val next = when (reported) {
            is GameActivity.Downloading -> {
                val bytes = reported.bytesSoFar
                val total = reported.totalBytes?.takeIf { it > 0 }
                val large = total?.takeIf { !firmware && it >= 1_000_000L }
                val previous = activity[id] as? TileActivity.Downloading
                TileActivity.Downloading(
                    total?.let { (bytes.toDouble() / it).toFloat().coerceIn(0f, 1f) },
                    firmware = firmware,
                    totalBytes = large,
                    timing = large?.let {
                        previous?.takeIf { it.totalBytes == large }?.timing?.next(bytes, nowMillis)
                            ?: DownloadTiming(bytes, nowMillis)
                    },
                )
            }
            is GameActivity.GettingFirmware -> TileActivity.Downloading(
                reported.totalBytes?.takeIf { it > 0 }?.let { total ->
                    (reported.bytesSoFar.toDouble() / total).toFloat().coerceIn(0f, 1f)
                },
                firmware = true,
            )
            GameActivity.PreparingOnServer -> TileActivity.PreparingOnServer
            GameActivity.Retrying -> TileActivity.Retrying
            GameActivity.Checking -> TileActivity.Checking
            GameActivity.SyncingSaves -> TileActivity.Syncing
            is GameActivity.Synced -> TileActivity.Synced(syncMark(reported.result), nowMillis + Motion.durationSyncMark)
            else -> null
        }
        if (next == null) {
            if (id in activity) activity = activity - id
            return null
        }
        if (activity[id] != next) activity = activity + (id to next)
        return (next as? TileActivity.Synced)?.untilMillis
    }

    private val catalogWaitTitles = HashMap<String, String>()
    private val catalogWaitRecords = HashMap<String, Game>()

    /** The same memory-only name before, during and after a catalog wait, including a cold offline start. */
    private fun rememberedRommName(id: String): String? {
        fun readable(name: String?): String? = name?.trim()?.takeIf { it.isNotEmpty() && it != id }
        readable(rememberedPlayName(id))?.let { return it }
        val key = homeGameKey(id) ?: return null
        val record = Game(RommCredentials.PLUGIN_ID, key, "", Availability.RemoteOnly, "")
        return readable(plugins.metadata(RommCredentials.METADATA_ID)?.cached(record)?.title)
    }

    fun beginCatalogWait(tileId: String) {
        val game = findGame(tileId)
        // This record is only an artwork identity, never a launch route. RomM's
        // cached metadata lookup is memory-only, including before Home's snapshot lands.
        val record = home.game(tileId) ?: tileIds(tileId).firstOrNull { libraryOf(it) == RommCredentials.PLUGIN_ID }
            ?.let(::homeGameKey)?.let {
                Game(RommCredentials.PLUGIN_ID, it, game.platformId.orEmpty(), Availability.RemoteOnly, game.title)
            }
        val cached = record?.takeIf { it.backendId == RommCredentials.PLUGIN_ID }?.let {
            plugins.metadata(RommCredentials.METADATA_ID)?.cached(it)
        }
        catalogWaitTitles[tileId] = pendingGameTitle(
            game.title.takeUnless { game.waitingForRomm && it == BackupCopy.waiting("RomM") }.orEmpty(), tileId, TileActivity.LoadingLibrary,
            if (game.waitingForRomm) null else rememberedPlayName(tileId), cached?.title?.takeIf { it.isNotBlank() } ?: record?.label,
        )
        // An unknown record would let art fetchers cache a failed provider lookup
        // or search for "Your game" under the real game's id before its catalog arrives.
        if (record != null && cached != null) catalogWaitRecords[tileId] = record
        activity = activity + (tileId to TileActivity.LoadingLibrary)
    }

    fun endCatalogWait(tileId: String) {
        catalogWaitTitles.remove(tileId)
        catalogWaitRecords.remove(tileId)
        if (activity[tileId] == TileActivity.LoadingLibrary) activity = activity - tileId
    }

    /** A newly named waiting face takes precedence over the title resolved at the press. */
    fun displayTitle(game: ShelfGame, activity: TileActivity? = activityOf(game.id)): String =
        if (game.waitingForRomm && activity == TileActivity.LoadingLibrary && game.title == BackupCopy.waiting("RomM")) catalogWaitTitles[game.id] ?: game.title
        else pendingGameTitle(game.title, game.id, activity, remembered = catalogWaitTitles[game.id])

    /** Drops a finished sync's mark when its time is up. A newer report for the game stays. */
    fun expireActivity(libraryId: String, remoteKey: String, untilMillis: Long) {
        val id = homeGameId(libraryId, remoteKey)
        val current = activity[id] as? TileActivity.Synced ?: return
        if (current.untilMillis == untilMillis) activity = activity - id
    }

    internal fun noteStorageSaveRestoring(game: Game, restoring: Boolean) {
        val id = homeGameId(game.backendId, game.remoteKey)
        if (restoring) {
            activity = activity + (id to TileActivity.RestoringSave)
            revealRestoring(tileOf(id))
        } else if (activity[id] == TileActivity.RestoringSave) activity = activity - id
    }

    /** The tile a launch or Try again just started. Its restore may bring the ring there, until the next key or touch. */
    private var restoreReveal: String? = null

    /** Called right after a launch or Try again starts for [tileId]. */
    fun armRestoreReveal(tileId: String) {
        restoreReveal = tileOf(tileId)
    }

    /**
     * The restore's progress is on its game's tile. A launch from Find, or All, can leave Home on another
     * tile, so the ring goes to that game quietly, as a download from Find does. Nothing moves under an
     * open menu, page, dialog or save screen, or while Home is being edited.
     */
    private fun revealRestoring(tile: String) {
        if (restoreReveal != tile) return
        restoreReveal = null
        if (focusedGame()?.id?.let(::tileOf) == tile) return
        // The same surfaces that hold back Home's return, save screens and editing included, and Storage.
        if (!showingHome() || homeReturnBlocked() || model.storage != null) return
        bringTile(tile)
    }

    /** A launch is over, opened or not. Only a finished sync's mark outlives it. */
    fun settleActivity(libraryId: String, remoteKey: String) {
        val id = homeGameId(libraryId, remoteKey)
        val current = activity[id] ?: return
        if (current !is TileActivity.Synced) activity = activity - id
    }

    /** The activity of the game at [source] in the grid shown now. */
    fun activityAt(source: Int): TileActivity? {
        if (activity.isEmpty() && running.isEmpty() && streaming.isEmpty()) return null
        val id = when {
            model.libraryGrid -> entries.getOrNull(source)?.game?.let { homeGameId(it.backendId, it.remoteKey) }
            showingHome() -> home.face(source)?.id
            else -> null
        }
        return id?.let(::activityOf)
    }

    /** The activity of the focused game, for the top screen. */
    fun focusedActivity(): TileActivity? {
        if (activity.isEmpty() && running.isEmpty() && streaming.isEmpty()) return null
        if (!model.libraryGrid) homeCarry()?.let { return activityOf(it.id) }
        val source = if (model.libraryGrid) {
            displaySource(model, model.focus.cellIndex)
        } else {
            model.focus.cellIndex
        }
        return activityAt(source)
    }

    /** Target-specific activity, including Find and the tile in hand. */
    fun activityFor(id: String): TileActivity? = activityOf(tileOf(id))

    /** True once any library has a game on the board. */
    fun hasLibraryGames(): Boolean = libraryItems.isNotEmpty()

    /** The scanned library is on the home grid. Emulator waits for this line. */
    fun showCuratedHome(fromStartup: Boolean = false) {
        // Startup kept Home usable: ingestion already refreshed it, including any page or menu.
        if (fromStartup && !model.libraryGrid) return
        val focus = model.focus.takeIf { showingHome() } ?: GridFocus()
        artPicker = null
        find = null
        syncHome()
        showBoard(focus, keepDialog = true)
        landHomeReturn()
        Log.i("Foldcade", "library-ui home")
    }

    /** [installedPlayers] are the emulator packages Android has, launcher entry or not. */
    fun setInstalledApps(
        apps: List<LaunchableApp>,
        players: Set<String>,
        installedPlayers: Set<String> = apps.mapTo(HashSet()) { it.packageName },
    ) {
        installed = apps.distinctBy { it.packageName }
        installedAppChoices = appLaunchChoices(installed, VerifiedAppCatalog.packageIds,
            VerifiedAppCatalog.emulatorPackageIds)
        this.installedPlayers = installedPlayers
        onPlayerAvailabilityChanged()
        installedAppsSettled = true
        playerPackages = players
        noteShelfChanged()
    }

    fun showHomeGrid(grid: HomeGrid) {
        artPicker = null
        find = null
        publish(
            model.copy(
                homeGrid = grid,
                libraryGrid = false,
                panel = null,
                arranging = false,
                hold = null,
                order = emptyList(),
                focus = GridFocus(),
                connectOpen = false,
                dialog = null,
            ),
        )
    }

    fun releaseMeaning(meaning: Meaning, window: String? = null, canceled: Boolean = false): Effect? {
        heldActions.up(meaning.ordinal, canceled)
        if (model.deleteHold?.touch == true) return null
        if (canceled) { cancelDeleteHold(window); return null }
        return if (model.deleteHold?.meaning == meaning && (window == null || model.deleteHold?.inputWindow == window)) releaseDeleteHold() else null
    }

    private fun releaseDeleteHold(): Effect? {
        val hold = model.deleteHold ?: return null
        if (hold.release(nowMillis())) return tickRecovery()
        cancelDelete()
        return null
    }

    fun setPromptHeld(key: PromptKey, down: Boolean, window: String? = null): Effect? {
        val effect = if (!down && model.deleteHold?.let { !it.touch && it.key == key && (window == null || it.inputWindow == window) } == true)
            releaseDeleteHold() else null
        val next = if (down) model.held + key else model.held - key
        if (next != model.held) model = model.copy(held = next)
        return effect
    }

    fun applyFacePrompt(style: ThorStyle?, deviceKey: String, firstSession: Boolean) {
        val confirm = store.buttonPromptConfirm(deviceKey)
        val map = resolveFaceMap(style, confirm)
        val keepCapture = model.capturingConfirm && inputDeviceKey == deviceKey && model.faceMap == map
        inputDeviceKey = deviceKey
        val offer = offerButtonCalibration(
            firstSession = firstSession,
            styleKnown = style != null,
            dismissed = store.buttonPromptDismissed(deviceKey),
            calibrated = confirm != null,
        )
        model = model.copy(
            faceMap = map,
            offerButtonLabels = offer,
            capturingConfirm = keepCapture,
        )
    }

    fun calibrateConfirm(key: PromptKey) {
        if (!model.capturingConfirm || !key.face) return
        store.saveButtonPrompt(inputDeviceKey, key, dismissed = false)
        model = model.copy(
            faceMap = faceMapWithConfirm(model.faceMap, key),
            capturingConfirm = false,
            offerButtonLabels = false,
        )
    }

    fun editOrigin(origin: String) {
        if (origin != model.connectOrigin) {
            invalidateSetupValidation()
            connectOriginRevision += 1
            // Keep retry available until a replacement challenge arrives; token checks retire polling.
            // The code was for the old address.
            model = model.copy(connectHint = null, connectCode = null)
        }
        model = model.copy(
            connectOrigin = origin,
            connectWarning = if (model.connectKind == ConnectKind.Cheevos) null else cleartextCredentialWarning(origin),
            connectIndex = if (model.connectFoundOrigin != null) (model.connectIndex - 1).coerceAtLeast(0) else model.connectIndex,
            connectFoundOrigin = null,
            connectSearching = false,
        )
    }

    /** An explicit phone/nearby choice starts a fresh challenge, even for a retried address. */
    fun chooseRommOrigin(origin: String) {
        editOrigin(origin)
        connectOriginRevision += 1
        model = model.copy(connectCode = null, connectHint = null, connectRetry = false, connectFoundOrigin = null, connectIndex = 0)
    }

    fun showNearbyRomm(origin: String?, searching: Boolean) {
        if (!model.connectOpen || model.connectKind != ConnectKind.Romm || model.connectOrigin.isNotBlank()) return
        val inserted = model.connectFoundOrigin == null && origin != null
        model = model.copy(
            connectFoundOrigin = origin,
            connectSearching = searching,
            connectIndex = when {
                inserted && model.connectIndex > 0 -> model.connectIndex + 1
                model.connectFoundOrigin != null && origin == null -> (model.connectIndex - 1).coerceAtLeast(0)
                else -> model.connectIndex
            },
        )
    }

    fun editToken(value: String) {
        if (value != connectToken) invalidateSetupValidation()
        connectToken = value
    }

    fun consumeConnectToken(): String = connectToken.also { connectToken = "" }

    fun openAddRomm() {
        openConnect(store.rommOrigin().orEmpty())
    }

    fun editRommConnection(): Boolean {
        val origin = store.rommOrigin()
        if (origin == null) {
            closeConnect()
            return false
        }
        openConnect(origin, returnPanel = model.connectReturnPanel)
        return true
    }

    fun openConnect(
        origin: String,
        returnPanel: SidePanel? = null,
    ) {
        invalidateSetupValidation()
        connectVisit += 1
        val screen = model.connectScreen ?: model.layout.pageScreen
        connectToken = ""
        model = model.copy(
            connectOpen = true,
            connectScreen = screen,
            connectReturnPanel = returnPanel,
            panel = null,
            connectOrigin = origin,
            connectFoundOrigin = null,
            connectSearching = origin.isBlank(),
            connectIndex = 0,
            connectWarning = cleartextCredentialWarning(origin),
            connectHint = null,
            connectCode = null,
            connectRetry = false,
            connectKind = ConnectKind.Romm,
        )
    }

    /** The connect form, asking for a SteamGridDB key. */
    fun openArtKey() {
        invalidateSetupValidation()
        connectVisit += 1
        val screen = model.connectScreen ?: model.layout.pageScreen
        connectToken = ""
        model = model.copy(
            connectOpen = true,
            connectScreen = screen,
            panel = null,
            connectIndex = 0,
            connectWarning = null,
            connectHint = null,
            connectCode = null,
            connectRetry = false,
            connectKind = ConnectKind.ArtKey,
            connectReturnPanel = null,
        )
    }

    /** The connect form, asking for a RetroAchievements sign-in. [user] fills the username when known. */
    fun openCheevos(user: String?) {
        invalidateSetupValidation()
        connectVisit += 1
        val screen = model.connectScreen ?: model.layout.pageScreen
        connectToken = ""
        model = model.copy(
            connectOpen = true,
            connectScreen = screen,
            panel = null,
            connectOrigin = user.orEmpty(),
            connectFoundOrigin = null,
            connectSearching = false,
            connectIndex = 0,
            connectWarning = null,
            connectHint = null,
            connectCode = null,
            connectRetry = false,
            connectKind = ConnectKind.Cheevos,
            connectReturnPanel = null,
        )
    }

    /** RomM's linked username, once it answers, only while the form is open and the field still empty. */
    fun prefillCheevosUser(visit: Int, user: String) {
        if (connectVisit != visit || !model.connectOpen || model.connectKind != ConnectKind.Cheevos || model.connectOrigin.isNotBlank()) return
        model = model.copy(connectOrigin = user)
    }

    fun setCheevosUser(user: String?) {
        if (model.cheevosUser != user) publish(model.copy(cheevosUser = user))
    }

    /** [status] null forgets what was read, as when the plugin can't answer. */
    fun setCheevosStatus(pkg: String, status: app.foldcade.language.CheevosStatus?) {
        val next = if (status == null) model.cheevosStatuses - pkg else model.cheevosStatuses + (pkg to status)
        if (next != model.cheevosStatuses) publish(model.copy(cheevosStatuses = next))
    }

    /** A line under the key field, such as a refused key. */
    fun showConnectNote(note: String) {
        model = model.copy(connectHint = note)
    }

    fun setArtKeySaved(saved: Boolean) {
        if (model.artKeySaved != saved) model = model.copy(artKeySaved = saved)
    }

    internal fun setApkPlugins(plugins: List<app.foldcade.language.ApkPluginSetting>) {
        // Foldcade's own catalog is not a plugin, so it keeps its entry, and any confirmation it has open, as it is.
        val catalogs = model.pluginCatalogs + app.foldcade.language.PluginRegistry.sources.associate { source ->
            source.packageName to model.pluginCatalog(source.packageName).copy(installed = plugins.any { it.packageName == source.packageName })
        }
        val next = model.copy(apkPlugins = plugins, pluginCatalogs = catalogs)
        publish(app.foldcade.language.afterApkPluginInstall(model, next))
        noteShelfChanged()
    }

    /** The granted device plugin's newest state, or null without one. Its controls come and go with what it reports. */
    internal fun setDevice(state: app.foldcade.language.DeviceState?) {
        // R1's Top slider writes the default display's level: split only where that display is the top panel.
        val shown = state?.let { app.foldcade.language.brightnessFor(it, defaultDisplayIsTop = store.session.defaultDisplayIsTop) }
        if (model.device == shown) return
        val same = model.device?.packageName == shown?.packageName && model.device?.settingFixes == shown?.settingFixes
        publish(model.copy(device = shown, fixStatuses = if (same) model.fixStatuses else emptyMap(),
            saveFix = if (same) model.saveFix else model.saveFix?.copy(settingPackage = null)))
    }

    internal fun setFixStatus(pkg: String, status: app.foldcade.language.FixStatus?, busy: Boolean = false) {
        // A refused call keeps the manual steps available until a successful read.
        val shown = status?.copy(busy = busy) ?: app.foldcade.language.FixStatus(app.foldcade.language.FixState.Unknown,
            app.foldcade.language.FixPhase.Failed, false)
        val next = model.fixStatuses + (pkg to shown)
        val updated = model.copy(fixStatuses = next)
        val page = model.saveFix
        val incident = model.saveIncidents.firstOrNull { it.id == page?.incidentId }
        val fix = if (page != null && incident != null && settingPackage(page.playerId) == pkg)
            page.copy(settingPackage = updated.setupPackage(pkg, app.foldcade.language.SettingFixes.forCause(incident))) else page
        if (next != model.fixStatuses || fix != page) publish(updated.copy(saveFix = fix))
    }

    /** A drag on R1's bottom-screen slider, to [position] from 0 to 100. The plugin applies the newest. */
    fun touchBottomBrightness(position: Int): Effect? {
        val device = model.device?.takeIf { it.has(app.foldcade.language.DeviceCapability.Brightness) } ?: return null
        val clamped = position.coerceIn(0, 100)
        // As with the D-pad: a split stays split for this visit while it is adjusted.
        publish(model.copy(device = device.copy(brightnessBottom = app.foldcade.language.bottomBrightnessLevel(clamped)), brightnessUnlinked = true))
        return Effect.SetBottomBrightness(clamped)
    }

    internal fun setUpdateBuild(packageName: String, eligible: Boolean) {
        model = model.copy(appPackage = packageName, selfUpdates = eligible)
    }

    /** The recomp catalog's ports, for Settings › Recomps. Their release states arrive by [setPluginCatalog]. */
    internal fun setRecomps(recomps: List<app.foldcade.language.RecompSetting>) {
        if (model.recomps != recomps) publish(model.copy(recomps = recomps))
    }

    /**
     * The emulator catalog, for Settings › Emulators › Get emulators. Installable ones' release
     * states arrive by [setPluginCatalog]; a linked one's install state comes with it, so call this
     * again as packages come and go.
     */
    internal fun setEmulatorApps(apps: List<app.foldcade.language.EmulatorAppSetting>) {
        if (model.emulatorApps != apps) publish(model.copy(emulatorApps = apps))
    }

    internal fun setUninstallAsk(ask: app.foldcade.language.InstallAsk?) {
        if (model.uninstallAsk != ask) publish(model.copy(uninstallAsk = ask))
    }

    internal fun setPluginCatalog(packageName: String, catalog: app.foldcade.language.PluginCatalogSetting) {
        publish(app.foldcade.language.afterApkPluginInstall(model, model.copy(pluginCatalogs = model.pluginCatalogs + (packageName to catalog))))
    }

    fun setLibrarySyncing(syncing: Boolean) {
        if (model.librarySyncing != syncing) model = model.copy(librarySyncing = syncing)
    }

    /** How the last read of RomM ended: Sync games and RomM's tile say so until the next one. */
    fun setRommReached(reached: Boolean) {
        val sync = if (reached) app.foldcade.language.LibrarySync.Done else app.foldcade.language.LibrarySync.RommUnreachable
        if (model.librarySync != sync) model = model.copy(librarySync = sync)
    }

    /** A sync that read only folders, which always answer. RomM out of reach stays said until RomM is read. */
    fun noteLibrarySynced() {
        if (model.librarySync == app.foldcade.language.LibrarySync.Unknown) model = model.copy(librarySync = app.foldcade.language.LibrarySync.Done)
    }

    fun setRommHost(host: String?) {
        if (model.rommHost != host) model = model.copy(rommHost = host)
    }

    /** The tree Pick again chose: once the folder it replaces leaves, Settings focuses it ([PickerModel.folderFocus]). */
    fun focusFolderAfterPick(uri: String) {
        model = model.copy(folderFocus = uri)
    }

    /** A ROM folder Foldcade saw that no source reads yet, where Add a folder's picker opens. */
    fun setFolderStart(start: String?) {
        if (model.folderStart != start) model = model.copy(folderStart = start)
    }

    /** A note on the form. One that ends the attempt ([retry]) takes its code away: a phone can no longer approve it. */
    fun showSetupHint(hint: String?, retry: Boolean = false) {
        model = model.copy(connectHint = hint, connectRetry = retry, connectCode = if (retry) null else model.connectCode)
    }

    /** A code a phone can approve now, which replaces any note about the last one. */
    fun showDeviceCode(code: PairingCode) {
        model = model.copy(connectCode = code, connectHint = null, connectRetry = false)
    }

    /** A retry on either display supersedes every previous device-code attempt. */
    fun beginDeviceCodeAttempt(): Int {
        connectVisit += 1
        model = model.copy(connectCode = null)
        showSetupHint(null)
        return connectVisit
    }

    fun deviceCodeVisitCurrent(visit: Int): Boolean =
        model.connectOpen && model.connectKind == ConnectKind.Romm && connectVisit == visit

    /** Even an edit back to the same address supersedes the previous challenge. */
    fun deviceCodeFormCurrent(visit: Int, originRevision: Int): Boolean =
        deviceCodeVisitCurrent(visit) && connectOriginRevision == originRevision && !model.connectBusy

    fun setSignedIn(backends: List<SignedInBackend>) {
        val signedIn = backends.any { it.pluginId == RommCredentials.PLUGIN_ID }
        val saved = store.rommOrigin() != null
        // A server gone takes its "Can't reach RomM" with it.
        val sync = if (!saved && !signedIn && model.librarySync == app.foldcade.language.LibrarySync.RommUnreachable) app.foldcade.language.LibrarySync.Done else model.librarySync
        model = model.copy(signedIn = backends, rommSaved = saved || signedIn, rommSignIn = saved && !signedIn, rommHost = rommHostLabel(store.rommOrigin()), librarySync = sync)
    }

    /** RomM answered with the saved token, so a refusal before it has passed. */
    fun rommAccepted() {
        if (model.signedIn.any { it.pluginId == RommCredentials.PLUGIN_ID } || store.rommOrigin() == null) return
        setSignedIn(listOf(SignedInBackend(RommCredentials.PLUGIN_ID, "RomM")) + model.signedIn)
    }

    /** RomM refused the saved token. Until a sign-in its saves wait, and every place RomM shows says so. */
    fun rommRefused() {
        if (model.signedIn.none { it.pluginId == RommCredentials.PLUGIN_ID }) return
        setSignedIn(model.signedIn.filter { it.pluginId != RommCredentials.PLUGIN_ID })
    }

    fun setFolders(folders: List<LibraryFolder>) {
        if (model.folders != folders) model = model.withFolders(folders)
    }

    /** Leaves the form. The companion's Open an app skips the Settings return page. */
    fun closeConnect(returnToPage: Boolean = true) {
        invalidateSetupValidation()
        connectToken = ""
        model = model.copy(
            connectOpen = false,
            connectScreen = null,
            connectHint = null,
            connectCode = null,
            connectRetry = false,
            panel = model.connectReturnPanel.takeIf { returnToPage },
            // A server just added shows itself: Library's shelf with RomM's tile focused, not Add.
            settings = model.connectReturnSettings?.takeIf { returnToPage }?.let {
                if (model.connectKind == ConnectKind.Romm) it.afterRommAdded(model) else it
            },
            connectReturnPanel = null,
            connectReturnSettings = null,
        )
        showQueuedPrompt()
    }

    fun openRommRecovery() {
        openConnect(store.rommOrigin().orEmpty())
    }

    fun askToSignInAgain() {
        if (restoreResultPending()) return
        if (model.dialog?.kind == DialogKind.ReLogin || model.reLoginPending) return
        if (model.connectOpen && model.connectKind == ConnectKind.Romm) return
        if (model.dialog != null || model.connectOpen) {
            model = model.copy(reLoginPending = true)
            return
        }
        invalidateSetupValidation()
        connectToken = ""
        model = model.copy(
            dialog = signInAgainPrompt(model.layout.menuScreen),
            connectOpen = false,
            connectScreen = null,
        )
    }

    /** Shows [dialog] unless another is open. True when it is shown. */
    fun present(dialog: DialogState): Boolean {
        if (model.dialog != null) return false
        model = model.copy(dialog = dialog)
        return true
    }

    /** Drops a dialog without activating its button. Debug captures use this before opening a menu. */
    fun dismissDialog() {
        if (model.dialog == null) return
        model = model.copy(dialog = null)
    }

    /**
     * A debug capture shows this shoulder now, in place of whichever island was open.
     * A real L1 or R1 press still retires the open island before the other expands.
     */
    fun previewIsland(side: Side) {
        val shown = replaceIsland(model, side)
        if (shown.panel == model.panel && shown.focus == model.focus) return
        publish(shown)
    }

    /**
     * The open island finished its leave morph. The pending shoulder expands now.
     * Calling this before the close finishes, or twice, does nothing.
     */
    fun completeIslandRetire() {
        val finished = finishIslandRetire(model)
        if (finished.panel == model.panel && finished.focus == model.focus) return
        if (finished.panel == null) home.releaseMenu()
        publish(finished)
    }

    /** Closes whichever top menu is open. A closed menu stays closed. */
    fun closePanel() {
        val panel = model.panel ?: return
        if (panel.side == Side.Tile) {
            // Y's menu shrinks back into its tile from any level, Add to's included.
            publish(model.copy(panel = null, focus = panel.grid))
            if (home.releaseMenu()) publish(model)
            cue(model.themeIndex, "close")
            return
        }
        val meaning = if (panel.side == Side.Left) Meaning.LeftPanel else Meaning.RightPanel
        onMeaning(meaning, model.layout.menuScreen)
    }

    fun showQueuedPrompt() {
        if (!model.reLoginPending || model.dialog != null || model.connectOpen) return
        model = model.copy(reLoginPending = false, dialog = signInAgainPrompt(model.layout.menuScreen))
    }

    /** One tap focuses a text row. Save activates on that tap. */
    fun touchConnect(index: Int, screen: HostScreen): Effect? {
        val field = connectFields(model.connectKind, model.connectFoundOrigin != null).getOrNull(index) ?: return null
        if (field == ConnectField.Origin || field == ConnectField.Token) {
            if (model.connectIndex != index) model = model.copy(connectIndex = index)
            return null
        }
        val (next, effect) = reduce(model.copy(connectIndex = index), Meaning.Activate, screen)
        if (!next.connectOpen) connectToken = ""
        publish(next)
        return routeConnect(effect)
    }

    /**
     * RomM's one button: with no token typed it pairs a phone, getting a new code once the last
     * attempt ended, and does nothing while a phone can still approve the code on screen.
     */
    private fun routeConnect(effect: Effect?): Effect? {
        if (effect != Effect.SaveRommToken || connectToken.isNotBlank()) return effect
        return if (model.connectCode == null || model.connectRetry) Effect.RetryRommDeviceCode else null
    }

    fun setRowsPerPage(rows: Int) {
        val next = rows.coerceAtLeast(1)
        if (model.rowsPerPage == next) return
        model = model.copy(rowsPerPage = next)
    }

    /** How many columns the panel showing the grid fits, see [app.foldcade.language.GridStrip]. */
    fun setColumnsShown(columns: Int) {
        if (model.columnsShown == columns) return
        model = model.copy(columnsShown = columns)
    }

    fun setHomeRoleHeld(held: Boolean) {
        if (model.homeRoleHeld == held) return
        model = model.copy(homeRoleHeld = held)
    }

    fun noteFolderExplained() {
        store.setFolderGrantExplained()
        model = model.copy(folderGrantPending = false)
    }

    /** One tap focuses a tile. A second tap on it activates, and hands back what that opens. */
    /** Whether the grid itself takes touches: nothing covers it. */
    private fun gridTouchable(): Boolean =
        find == null && artPicker == null && model.dialog == null && model.panel == null && model.savePicker == null && model.saveSetup == null && !model.connectOpen &&
            model.storage == null

    fun touchCell(index: Int, screen: HostScreen): Effect? {
        if (!gridTouchable()) return null
        noteInput()
        val current = model.focus
        val already = current.chrome == null && current.cellIndex == index
        if (!already) {
            publish(
                model.copy(
                    focus = GridFocus(
                        cellIndex = index,
                        lastColumn = GridStrip.column(index),
                        chrome = null,
                    ),
                ),
            )
            cue(model.themeIndex, "move")
            return null
        }
        return onMeaning(Meaning.Activate, screen)
    }

    /** Whether a finger can scroll the grid's strip now. */
    fun scrollsByTouch(): Boolean = gridTouchable() && !homeEditing() && model.hold == null

    /** A finger let the strip go at [first]. It rests there, and the cursor comes onto the screen if it was left behind. */
    fun touchScroll(first: Int) {
        if (!scrollsByTouch()) return
        noteInput()
        val before = model.focus
        val next = scrolledTo(model, first)
        if (next == model) return
        publish(next)
        if (next.focus != before) cue(model.themeIndex, "move")
    }

    /**
     * A finger holds the strip at [held] columns. The cursor steps along its row as its tile
     * slides past an edge, as a d-pad step would, so it is always on a whole tile.
     */
    fun touchDrag(held: Float) {
        if (!scrollsByTouch()) return
        val next = draggedTo(model, held)
        if (next == model) return
        noteInput()
        publish(next)
        cue(model.themeIndex, "move")
    }

    fun touchChrome(chrome: Chrome, screen: HostScreen) {
        if (find != null || model.dialog != null || model.panel != null || model.connectOpen) return
        noteInput()
        publish(model.copy(focus = model.focus.copy(chrome = chrome)))
        onMeaning(Meaning.Activate, screen)
    }

    /** One tap moves focus to that row. A second tap on it activates. */
    fun touchPanel(index: Int, screen: HostScreen): Effect? {
        if (modalOpen()) return null
        val panel = model.panel ?: return null
        if (panel.screen != screen) return null
        val rows = panelRows(panel, model)
        if (index !in rows.indices || rows[index] is Row.LaunchSection) return null
        if (panel.index != index) {
            publish(model.copy(panel = panel.copy(index = index)))
            return null
        }
        return onMeaning(Meaning.Activate, screen, inputWindow = inputWindow(screen))
    }

    /** A tap on a settings category shows its rows. A second tap steps into them. */
    fun touchSettingsCategory(index: Int, screen: HostScreen): Effect? {
        if (modalOpen()) return null
        val page = model.settings ?: return null
        if (page.screen != screen) return null
        if (index !in settingsCategories(model).indices) return null
        if (page.category != index || page.onRows) {
            publish(model.copy(capturingConfirm = false, versionCopied = false, settings = page.copy(category = index, row = 0, onRows = false, inner = null)))
            return null
        }
        return onMeaning(Meaning.MoveRight, screen)
    }

    /** A swipe along a shelf's strip, to the column [first]. The focus stays on screen with it. */
    fun scrollSettingsShelf(first: Int, screen: HostScreen) {
        if (modalOpen()) return
        val page = model.settings ?: return
        if (page.screen != screen) return
        val next = page.scrolledShelf(first, model)
        if (next != page) publish(model.copy(settings = next))
    }

    /** One tap on a settings row focuses it and acts on it, the same as a menu row. */
    fun touchSettingsRow(index: Int, screen: HostScreen): Effect? {
        if (modalOpen()) return null
        val page = model.settings ?: return null
        if (page.screen != screen) return null
        publish(model.copy(
            capturingConfirm = model.capturingConfirm && page.onRows && page.row == index,
            settings = page.copy(row = index, onRows = true),
        ))
        return onMeaning(Meaning.Activate, screen)
    }

    /**
     * The session ids Play activity lists for a day, of one game or of everything played,
     * first started first. The app reads them from its play log; see [app.foldcade.language.PlayHistory].
     */
    var playDaySessions: (date: java.time.LocalDate, game: String?) -> List<String> = { _, _ -> emptyList() }

    /** Where Play activity's cursor may go for one game, or for everything played: today and the days played. */
    var playCalendar: (game: String?) -> app.foldcade.language.PlayCalendar = {
        val zone = java.time.ZoneId.systemDefault()
        app.foldcade.language.PlayCalendar(java.time.Instant.ofEpochMilli(nowMillis()).atZone(zone).toLocalDate(), zone = zone)
    }

    /**
     * A page just opened reads its history once, and opens on its date. A game's copies folding
     * into one tile while its page is open give it the tile's id, so its history, sessions, and
     * sources are the tile's from then on.
     */
    private fun withPlayCalendar(next: PickerModel): PickerModel {
        val page = next.playActivity ?: return next
        val tile = page.game?.let(::tileOf)
        if (tile != null && tile != page.game) {
            return next.copy(playActivity = page.folded(tile, playSources(tile), playCalendar(tile)) { playDaySessions(it, tile) })
        }
        if (page.calendar != null) return next
        return next.copy(playActivity = page.opened(playCalendar(page.game)))
    }

    /** The open page's history or clock moved on: its bounds follow, and an open day's list keeps only what is still there. */
    private fun refreshPlayPage() {
        val page = model.playActivity ?: return
        val fresh = page.refreshed(playCalendar(page.game)) { playDaySessions(it, page.game) }
        if (fresh != page) publish(model.copy(playActivity = fresh))
    }

    /** The clock ticked, was set, or moved to another time zone while Play activity is open: today may be another day. */
    fun notePlayClock() = refreshPlayPage()

    /** The other games with play a game's page can take from, likeliest first. The app reads its play log. */
    var playSources: (tileId: String) -> List<String> = { emptyList() }

    /** A game's page opened: this visit's moves start over. Reading [playSources] again, as a fold does, keeps them. */
    var startPlayVisit: () -> Unit = {}

    /** A game's play time for its Y menu's Play time row. */
    var playTimeOf: (tileId: String) -> Long = { 0L }

    /** With no play of its own, the time a gone game of the tile's name left, for the row to say so. */
    var playFoundFor: (tileId: String) -> Long? = { null }

    /** True once anything has been played, so Play time has something to show. */
    var anyPlay: () -> Boolean = { false }

    /** Y › Play time: the page is about the tile the game shows as, and lists where its play can come from. */
    private fun openPlayGame(gameId: String) {
        val page = model.playActivity ?: return
        val tile = tileOf(gameId)
        // Its calendar is the tile's, which folds every copy's play.
        startPlayVisit()
        publish(model.copy(playActivity = page.copy(game = tile, sources = playSources(tile), source = 0, moved = emptySet(), moving = false).opened(playCalendar(tile))))
    }

    /** A move on a game's page found nothing finished to move, so its row does not say Moved here. */
    fun notePlayNotMoved(from: String) {
        val page = model.playActivity?.takeIf { from in it.moved } ?: return
        publish(model.copy(playActivity = page.copy(moved = page.moved - from)))
    }

    /** A on a day of Play activity lists its sessions. A day without any stays as it is. */
    private fun openPlayDay(date: java.time.LocalDate, game: String?) {
        val page = model.playActivity ?: return
        val ids = playDaySessions(date, game).takeIf { it.isNotEmpty() } ?: return
        publish(model.copy(playActivity = page.copy(sessions = ids, session = 0)))
    }

    /** A tap on one of Play activity's zoom tabs. An open list keeps the chart where it is. */
    fun tapPlayZoom(at: Int) {
        if (modalOpen()) return
        val page = model.playActivity?.takeIf { it.sessions == null && !it.moving } ?: return
        val zoom = app.foldcade.language.PlayZoom.entries.getOrNull(at)?.takeIf { it != page.zoom } ?: return
        cue(model.themeIndex, "move")
        publish(model.copy(playActivity = app.foldcade.language.playZoomed(page, zoom)))
    }

    /** A tap on the Play activity page's back pill. */
    fun closePlayActivity() {
        if (modalOpen()) return
        val page = model.playActivity ?: return
        publish(model.copy(playActivity = null, focus = page.grid))
    }

    /** A tap on a game's About page's back pill, or on the screen beside it. */
    fun closeGameAbout() {
        if (modalOpen()) return
        val page = model.gameAbout ?: return
        publish(model.copy(gameAbout = null, focus = page.grid))
    }

    /**
     * The screens changed hands. Republish so displaced pages can return without another key.
     * A game's About page stays only while its screen still shows
     * Foldcade's grid or hero: a game there covers it, a command center there takes its keys, and
     * the dark screen draws nothing.
     */
    fun noteSessionChanged() {
        val page = model.gameAbout
        val session = store.session
        val covered = page?.takeIf { !session.draws(it.screen.panel()) || session.surfaceOn(it.screen.panel()) == Surface.CommandCenter }
        publish(covered?.let { model.copy(gameAbout = null, focus = it.grid) } ?: model)
    }

    internal fun showFolderGuide(guide: app.foldcade.language.FolderGuide?) {
        publish(model.copy(folderGuide = guide))
    }

    /** The game a page about [gameId] shows: the tile it is now, as Home shows it. Null once no library lists it. */
    fun aboutGame(gameId: String): ShelfGame? {
        val tile = tileOf(gameId)
        if (home.item(tile) == null) return null
        return homeShelf(home.faceOf(tile))
    }

    fun closeSettings(): Effect? {
        if (modalOpen()) return null
        val page = model.settings ?: return null
        publish(model.copy(settings = null, focus = page.grid, capturingConfirm = false, versionCopied = false))
        return null
    }

    /** A tap on the page's back pill. A page inside a category returns to its tile, as B does; otherwise the page closes. */
    fun backSettings(screen: HostScreen): Effect? {
        val page = model.settings ?: return null
        if (page.inner == null || modalOpen()) return closeSettings()
        return onMeaning(Meaning.Back, screen)
    }

    /**
     * A dialog or save choice takes every key, so a touch on the page under it does nothing.
     * A tap on a Settings row once went on to activate the dialog's focused button.
     */
    private fun modalOpen(): Boolean = model.dialog != null || model.saveConflict != null || model.savePicker != null || model.storage != null || (model.saveSetup != null || model.saveFix != null)

    /** One tap focuses the button and activates it. Keys still move, then Activate. */
    fun touchDialog(index: Int, screen: HostScreen): Effect? {
        val dialog = model.dialog ?: return null
        if (dialog.screen != screen) return null
        noteInput()
        val (next, effect) = focusAndActivateDialog(model, index)
        publish(next)
        if (effect is Effect.SetGamePlayerChoice) {
            setGamePlayerChoice(effect.gameId, effect.choice)
            return null
        }
        return effect
    }

    /**
     * Moonlight tiles stay on Home, hidden flags included, until the first live
     * shortcut read. Before it, a tile missing from the shelf is not yet known to be gone.
     */
    fun settleMoonlight() {
        moonlightSettled = true
    }

    /** Publish the catalog before releasing its holds; both changes become visible in one merge. */
    fun publishMoonlightCatalog(games: List<ShelfGame>, reportedHost: String? = null) {
        Shelf.moonlightGames = games
        reportedHost?.let { reportRestoreSources(setOf("moonlight:$it")) }
        settleMoonlight()
        noteShelfChanged()
    }

    fun settleGameNative() {
        settledLibraries += GameNativeLibrary.ID
    }

    /**
     * DroidDeck tiles stay on Home until a live shortcut read and a finished
     * folder scan have both reported. Before that, a missing tile is not yet known to be gone.
     */
    fun settleDroidDeck() {
        droidDeckSettled = true
    }

    /**
     * A game just pinned in GameNative goes on Home even with Add new games off.
     */
    fun placeGameNativePin(shelfId: String) {
        if (!home.place(shelfId)) return
        commitHome()
        noteShelfChanged()
    }

    /** A game just pinned in DroidDeck goes on Home even with Add new games off. */
    fun placeDroidDeckPin(shelfId: String) {
        if (!home.place(shelfId)) return
        commitHome()
        noteShelfChanged()
    }

    /**
     * A game the user just pinned in Moonlight goes on Home in the Moonlight
     * folder, even with Add new games off and even if it was removed before.
     */
    fun placeMoonlightPin(remoteKey: String) {
        if (!home.place(remoteKey)) return
        commitHome()
        noteShelfChanged()
    }

    /** The stored [level] and whether Foldcade may write it. */
    fun setBrightness(level: Int?, allowed: Boolean) {
        val position = level?.let(::brightnessPosition) ?: model.brightness
        if (position == model.brightness && allowed == model.brightnessAllowed) return
        model = model.copy(brightness = position, brightnessAllowed = allowed)
    }

    /** R1's notices, newest first. A notice that went away while focused leaves the focus on the next. */
    fun setNotices(notices: List<FoldNotice>) {
        if (notices == model.notices) return
        model = model.copy(notices = notices)
    }

    fun setNoticeAccess(ask: Boolean) {
        if (ask == model.askNoticeAccess) return
        model = model.copy(askNoticeAccess = ask)
    }

    fun setUsageGranted(granted: Boolean) {
        if (model.usageGranted == granted) return
        model = model.copy(usageGranted = granted)
    }

    fun setCheckingSaves(checking: Boolean) {
        if (model.checkingSaves != checking) publish(model.copy(checkingSaves = checking))
    }

    fun setAllFilesGranted(granted: Boolean) {
        if (model.allFilesGranted == granted) return
        model = model.copy(allFilesGranted = granted)
    }

    /**
     * ROM folders Foldcade saw and may not read yet, or null. While set, the empty library and
     * Add games lead with Find games, and Add a folder opens Android's picker there. The empty
     * library's buttons follow it, so its focus starts again on the first.
     */
    fun setRomFolderOffer(offer: RomFolderOffer?) {
        if (model.romFolderOffer == offer) return
        val next = model.copy(romFolderOffer = offer)
        publish(
            if (next.libraryGrid && next.gridKind == GridKind.NoLibrary) {
                next.copy(count = noLibraryActions(next).size, focus = if (next.focus.chrome == null) GridFocus() else next.focus)
            } else next,
        )
    }

    /** Android's all-files page is open beside Foldcade, whose other screen says how to answer it. */
    fun setAllFilesPage(open: Boolean) {
        if (model.allFilesPage != open) publish(model.copy(allFilesPage = open))
    }

    /**
     * Whether the player has a place games come from: a folder, found or picked, a RomM server,
     * or ROMs already on the board. Streams and Android games alone leave Home's way in.
     */
    private fun hasGameSource(): Boolean =
        model.folders.isNotEmpty() || model.rommSaved || store.rommOrigin() != null || store.folderTrees().isNotEmpty() ||
            (model.allFilesGranted && store.foundRoots().isNotEmpty()) || libraryItems.any { it.kind == HomeKind.Rom }

    /**
     * Home's root strip ends in an Add games tile, in the first slot past the last tile, while
     * no folder or RomM server brings games. Its slot, or null. Gone once a source exists, and
     * while the board is being arranged.
     */
    fun addGamesSlot(): Int? {
        if (!showingHome() || !home.board.atRoot || home.board.editing || home.board.hold != null || home.selection != null) return null
        if (hasGameSource()) return null
        return home.visibleCount()
    }

    private fun undoOffered(): Boolean = model.tileActions?.undo == true

    /** Home with nothing over it and no tool holding the keys, where an ask can come up by itself. */
    private fun homeIdle(): Boolean = homeActive() && find == null && homeKeys() == HomeKeys.Idle

    /** The cursor rests on Home's Add games tile, or on an empty All games' button, with nothing open over Home. */
    fun onAddGames(): Boolean =
        homeActive() && find == null && model.focus.chrome == null &&
            (homeKeys() == HomeKeys.Idle && model.focus.cellIndex == addGamesSlot() || homeKeys() == HomeKeys.AllLibrary && emptyAll())

    /**
     * Once, on a first run with no ROM folder seen and no RomM server, asks where the games are:
     * RomM's phone sign-in first, then a folder. A player who already has a source never sees it.
     * Never over another dialog. Returns whether it showed.
     */
    fun maybeAskAddGames(): Boolean {
        // Owed while anything else has the keys: a page, a form, a menu, or a Home tool.
        if (store.addGamesAsked() || !homeIdle() || model.romFolderOffer != null) return false
        if (hasGameSource()) {
            store.setAddGamesAsked()
            return false
        }
        publish(model.copy(dialog = addGamesDialog(model.layout.gridScreen, null, ask = true)))
        return true
    }

    /**
     * Systems in the library an installed RetroArch can play, by name, A to Z. The first-run
     * cores ask names them.
     */
    internal fun retroArchSystems(): List<String> =
        libraryGames.values.map { it.platformId }.distinct().map(::canonicalSystem).distinct().filter { id ->
            plugins.playersFor(id).any { it is RetroArchPlayer && it.packageNames.any(installedPlayers::contains) }
        }.map { id -> plugins.platformDefinitions().firstOrNull { it.id == id }?.displayName ?: id }.sortedBy { it.lowercase() }

    /**
     * Once the library has games RetroArch plays, asks for its cores folder before any launch,
     * so the first game starts without a stop. Asked once, as the launch's own offer is, and
     * never while Foldcade can already see the cores. Returns whether it showed.
     */
    fun maybeOfferRetroArchCores(): Boolean {
        // Only over Home itself: a page, a menu, the sign-in form, or a Home tool finishes first.
        if (store.retroArchCoresOffered() || !homeIdle()) return false
        val retroArch = model.retroArch ?: return false
        if (retroArch.cores != null) return false
        val systems = retroArchSystems().takeIf { it.isNotEmpty() } ?: return false
        publish(model.copy(dialog = retroArchCoresFirstDialog(model.layout.gridScreen, systems)))
        return true
    }

    /** Once, after a session exists. Never on a cold start, and never over another dialog. */
    fun maybeOfferUsageAccess(hasTrackedSession: Boolean, granted: Boolean, screen: HostScreen) {
        val blocked = model.dialog != null
        if (!shouldOfferUsageAccess(hasTrackedSession, granted, store.usagePromptOffered(), blocked)) {
            return
        }
        present(usageAccessPrompt(screen))
    }

    /**
     * Asks once to be Home, so the Home button comes back to Foldcade. [apps] are the installed
     * apps that put games only on the Home app, Moonlight and DroidDeck, and the ask names them.
     * Never over another dialog. Answered once, it never comes back; Settings › System keeps
     * Set as Home.
     */
    fun maybeAskHome(roleHeld: Boolean, apps: List<String>) {
        if (roleHeld) {
            store.setHomePromptSettled()
            return
        }
        if (store.homePromptSettled() || model.dialog != null) return
        publish(model.copy(dialog = homePrompt(model.layout.gridScreen, apps)))
    }

    /**
     * Offers once to read the ROM folders Foldcade saw, [places], whose folders name [systems].
     * Never over another dialog; once answered it never comes back, and Settings › Library keeps
     * Find games. Returns whether it showed.
     */
    fun maybeOfferFindGames(places: List<String>, systems: List<String>): Boolean {
        if (places.isEmpty() || model.allFilesGranted || store.findGamesOffered() || model.dialog != null) return false
        publish(model.copy(dialog = findGamesPrompt(model.layout.gridScreen, places, systems)))
        return true
    }

    /** Debuggable captures. Replaces whatever dialog is up. */
    fun showPreviewDialog(kind: String, index: Int, screen: HostScreen) {
        val dialog = previewDialogState(kind, index, screen) ?: return
        Log.i(
            "Foldcade",
            "preview-dialog kind=$kind index=${dialog.index} screen=${screen.name.lowercase()} title=${dialog.title}",
        )
        publish(model.copy(panel = null, connectOpen = false, dialog = dialog))
    }

    /** The exact server copy the menu opened on, including a library-grid press. */
    internal fun savesMenuRoute(gameId: String): GameRoute? {
        val pressed = librarySavesMenuGame?.takeIf { homeGameId(it.backendId, it.remoteKey) == gameId }
        return launchRoute(tileOf(gameId), pressed)
    }

    /** The picker's original game's hero art, even if the covered grid has moved. */
    internal fun savePickerArt(target: app.foldcade.language.SavePickerTarget): RunningApp? {
        val tile = homeTileOf(target.gameId)
        if (artRecord(tile) != null) return runningApp(tile)
        // A library-grid game may not have entered the Home catalog yet.
        val record = savesMenuRoute(target.gameId)?.play ?: return null
        val game = ShelfGame(target.gameId, record.label, "", platformId = record.platformId,
            libraryId = record.backendId, remoteKey = record.remoteKey)
        return runningApp(game).copy(record = record)
    }

    internal fun savePickerHealth(target: app.foldcade.language.SavePickerTarget): SaveStatus {
        val route = savesMenuRoute(target.gameId) ?: return model.savePicker?.health ?: SaveStatus.Unconfirmed(UnconfirmedWhy.FolderNotChecked)
        val owner = route.servers.firstOrNull { it.backendId == target.libraryId && it.remoteKey == target.remoteKey } ?: route.saves
        val waiting = route.servers.any { it.remoteKey in unsyncedSaves[it.backendId].orEmpty() }
        val player = savePickerPlayer(target)
            ?: return storageSyncHealth(route, if (waiting) SaveStatus.Waiting(0) else SaveStatus.Unconfirmed(UnconfirmedWhy.NoPlayer))
        val saves = saveSupport.getOrPut(player.id to owner) { readGameSaveSupport(owner, player) }
        val reachability = reachableSaves[homeGameId(owner.backendId, owner.remoteKey) to player.id]
        val health = gameSaveHealth(owner, player, route.servers.isNotEmpty(), waiting,
            saveSync[player.id], setupSteps[player.id],
            reachable = checkedSaveReachability(owner, player, reachability?.takeIf { it.locations == saves.declarations }?.reachable), saves = saves,
            spotIssue = reachability?.spot?.reason, spotDetail = reachability?.spot?.detail,
            fileName = catalogFileNames[homeGameId(route.play.backendId, route.play.remoteKey)],
            location = if (player is DualScreenPlayer)
                gameSaveLocations[homeGameId(owner.backendId, owner.remoteKey)]?.takeIf { it.first == player.id }?.second else saveLocations[player.saveFolderId()],
            offDevice = saveDestination(owner, player),
            incidents = saveIncidents.filter { it.affectsSaveUse(player, owner) && it.repair != app.foldcade.language.RepairState.Done }, playedHere = lastPlayedMillis(tileOf(target.gameId)) != null) // The target names the tile; playId would qualify it again.
        val pkg = settingPackage(player.id)
        return model.settingGuidance(storageSyncHealth(route, health), pkg, (saveSync[player.id] as? SaveSyncState.NeedsSetup)?.steps)
    }

    /**
     * The installed player the page's target names. An APK-provided Moonlight adapter isn't a registered
     * player, so it is found through the game's route, as the launch finds it.
     */
    private fun savePickerPlayer(target: app.foldcade.language.SavePickerTarget): Player? = target.playerId?.let { id ->
        plugins.player(id) ?: savesMenuRoute(target.gameId)?.let(::savePlayer)?.takeIf { it.id == id }
    }?.takeIf { it.packageNames.any(installedPlayers::contains) }

    /** Each library game's file name as its catalog recorded it, by home id. */
    private val catalogFileNames = HashMap<String, String>()

    /** Y › Saves asks for a fresh page for [gameId]: the emulator its target names is no longer the one that plays it. */
    internal var onSavePickerPlayerChanged: (app.foldcade.language.SavePickerTarget) -> Unit = {}

    /** A game opened or closed: an open Saves page may now belong to another emulator. */
    internal fun noteRunningChanged() = refreshSavePickerHealth()

    private fun refreshSavePickerHealth() {
        val page = model.savePicker ?: return
        // A switch made while the old emulator held the game takes effect once it closes; the page follows.
        val playing = savesMenuRoute(page.target.gameId)?.let(::savePlayer)?.id
        // An uninstalled one leaves the page as it is: it says there is no emulator to play with.
        if (playing != null && playing != page.target.playerId && !page.busy && page.confirmation == null && page.copying == null) {
            onSavePickerPlayerChanged(page.target)
            return
        }
        val owner = savesMenuRoute(page.target.gameId)?.servers?.firstOrNull {
            it.backendId == page.target.libraryId && it.remoteKey == page.target.remoteKey
        }
        val player = savePickerPlayer(page.target)
        val slots = if (owner != null && player != null)
            saveSupport.getOrPut(player.id to owner) { readGameSaveSupport(owner, player) }.declarations.map { it.slot }
        else emptyList()
        // A chip that stops acting gives its focus to the newest save.
        val health = savePickerHealth(page.target)
        model = model.copy(savePicker = page.copy(health = health, ownSlots = slots, canPlay = player != null,
            restartsOpenGame = isRunning(page.target.gameId), route = savePickerRoute(page.target, health)).settled())
    }

    /**
     * How [target]'s saves can leave this device, for Y › Saves (§7.1), or null when the ordinary
     * page says it all. Only installed emulators are offered to switch to; one that isn't
     * installed is named. Partners, streams and apps are only explained.
     */
    internal fun savePickerRoute(target: app.foldcade.language.SavePickerTarget, health: SaveStatus = savePickerHealth(target)): app.foldcade.language.SaveRoute? {
        // A partner's tile has no library route: its page only says who keeps the saves.
        val route = savesMenuRoute(target.gameId) ?: return if (partnerSaves(target.gameId))
            saveRoute(app.foldcade.language.SaveRouteFacts(health, onRomm = false, rommConnected = store.rommOrigin() != null, player = null, playerSyncs = false))
        else null
        val owner = route.servers.firstOrNull { it.backendId == target.libraryId && it.remoteKey == target.remoteKey } ?: route.saves
        fun syncs(candidate: Player) = saveSupport.getOrPut(candidate.id to owner) { readGameSaveSupport(owner, candidate) }.supportsSync
        val player = savePickerPlayer(target)
        val playerSyncs = player != null && syncs(player)
        // gameSaveHealth's rule: a partner, stream or app is not an emulator that fails to sync.
        val emulator = player?.takeIf { isSaveEmulator(it, playerSyncs) }
        val platformId = route.play.platformId
        // Already switched while the old emulator still holds the game: say when it takes effect, offer nothing again.
        val chosen = gamePlayerChoice(route.tileId)?.takeIf { choice ->
            choice.playerId != player?.id && plugins.player(choice.playerId)?.let(::syncs) == true &&
                playerResolution(route.tileId, platformId, game = route.play, gameChoice = choice).source == PlayerChoiceSource.Game
        }
        val switchPending = !playerSyncs && chosen != null && player != null && runningPlayer(route.tileId)?.id == player.id
        val supported = if (playerSyncs) null else chosen?.takeIf { switchPending } ?: playerOptionsForGame(route.tileId, platformId, route.play).firstOrNull { choice ->
            choice.playerId != player?.id && plugins.player(choice.playerId)?.let(::syncs) == true
        }
        val installable = if (playerSyncs || supported != null) null else plugins.playersFor(platformId)
            .filter { it.packageNames.none(installedPlayers::contains) && syncs(it) }.minByOrNull(::playerRank)?.displayName
        val system = canonicalSystem(platformId).let { id -> plugins.platformDefinitions().firstOrNull { it.id == id }?.displayName }
        // The name the catalog recorded, which same-name folding matches on. A provider's document id can be opaque.
        val fileName = route.play.takeIf { it.backendId == LocalFolderBackend.ID }?.let { catalogFileNames[homeGameId(it.backendId, it.remoteKey)] }
        val guidance = saveRoute(app.foldcade.language.SaveRouteFacts(health, route.servers.isNotEmpty(), store.rommOrigin() != null,
            emulator?.displayName, playerSyncs, supported, installable, fileName, system, emulator?.id, switchPending)) ?: return null
        val setup = (player as? DualScreenPlayer)?.bridgeSetup ?: return guidance
        return guidance.copy(summary = setup, banner = setup)
    }

    /** A DroidDeck, GameNative or Moonlight tile: its player keeps its saves, and Y › Saves only says so. */
    internal fun partnerSaves(gameId: String): Boolean =
        home.item(tileOf(gameId))?.kind in setOf(HomeKind.DroidDeck, HomeKind.GameNative, HomeKind.Moonlight)

    /**
     * Y › Saves for a partner's tile: who keeps its saves, in the partner's words, with nothing to load,
     * play or press. Null for any other tile, which opens on its library route.
     */
    internal fun partnerSavesPage(gameId: String): app.foldcade.language.SavePickerState? {
        val tile = tileOf(gameId)
        if (launchRoute(tile) != null || !partnerSaves(tile)) return null
        val game = homeTileOf(tile)
        val health = saveHealthOf(tile)
        val target = app.foldcade.language.SavePickerTarget(tile, game.libraryId.orEmpty(), game.remoteKey.orEmpty(), null)
        return app.foldcade.language.SavePickerState(target, game.title, app.foldcade.language.SavePickerCopy.unknown, health,
            loading = false, onRomm = false, canPlay = false, route = savePickerRoute(target, health))
    }

    /** Y › Saves' route: [gameId] plays with [choice] from now on, as Y › Open with sets it. */
    internal fun useSavePlayer(gameId: String, choice: PlayerChoice) = setGamePlayerChoice(gameId, choice)

    fun presentSavePicker(state: app.foldcade.language.SavePickerState?) {
        artPicker = null
        find = null
        publish(model.copy(savePicker = state, saveConflict = null, panel = null, playActivity = null, gameAbout = null, settings = null, saveSetup = null, connectOpen = false))
    }

    /**
     * Set up saves, as a RomM sign-in finishes: only while an emulator still needs a step, and
     * never over a save page, a save conflict, or the form. Back returns to Settings when the
     * sign-in started there.
     */
    fun offerSaveSetup(screen: HostScreen) {
        if ((model.saveSetup != null || model.saveFix != null) || model.storage != null || model.savePicker != null || model.saveConflict != null || model.connectOpen || model.dialog != null) return
        if (!saveSetupWanted(model)) return
        artPicker = null
        find = null
        publish(model.openSaveSetup(model.settings?.screen ?: screen, settings = model.settings))
    }

    /** The page again on [focus] after Android recreated Home with it open, as when the process died behind a picker. */
    fun restoreSaveSetup(focus: String?, screen: HostScreen) {
        if (saveSetupSeen || (model.saveSetup != null || model.saveFix != null) || model.savePicker != null || model.saveConflict != null || model.connectOpen) return
        artPicker = null
        find = null
        publish(model.openSaveSetup(screen, target = focus))
    }

    /** [key]'s check has landed: the focus glides on, unless it has moved already. */
    fun advanceSaveSetup(key: String) {
        val next = model.advanceSaveSetup(key)
        if (next == model) return
        publish(next)
        cue(model.themeIndex, "move")
    }

    /** Why a pick for [playerId] was not kept, in Set up saves' own line. False when the page is not on its tile. */
    fun noteSaveSetup(playerId: String, text: String): Boolean {
        val next = model.noteSaveSetup(playerId, text) ?: return false
        publish(next)
        cue(model.themeIndex, "notify")
        return true
    }

    /** A tap on a strip tile focuses it. Its step waits for confirm, or a tap on the top screen's button. */
    fun touchSaveSetupTile(key: String) {
        val page = model.saveSetup ?: return
        if (model.dialog != null || page.focus == key) return
        publish(model.copy(saveSetup = page.copy(focus = key, celebrating = null, note = null, restoring = null)))
        cue(model.themeIndex, "move")
    }

    /** A tap on one of the top screen's buttons, or the header's Back, does what its key does. */
    fun touchSaveSetup(meaning: Meaning, screen: HostScreen): Effect? {
        if (model.saveSetup == null || model.dialog != null) return null
        return onMeaning(meaning, screen)
    }

    private fun cueSaveSetup(meaning: Meaning, before: PickerModel, after: PickerModel, effect: Effect?) {
        val was = before.saveSetup
        val now = after.saveSetup
        when (meaning) {
            Meaning.MoveLeft, Meaning.MoveRight -> cue(after.themeIndex, if (was?.focus != now?.focus) "move" else "edge")
            Meaning.Back -> cue(after.themeIndex, "close")
            Meaning.Activate -> cue(after.themeIndex, when {
                now == null && after.settings != null && before.settings == null -> "open"
                now == null -> "close"
                effect != null -> "open"
                else -> "activate"
            })
            Meaning.ActivateBottom, Meaning.Dismiss -> if (was?.skipped != now?.skipped) cue(after.themeIndex, "back")
            else -> Unit
        }
    }

    /** Async results are accepted only by the screen that requested them. */
    fun updateSavePicker(target: app.foldcade.language.SavePickerTarget, update: (app.foldcade.language.SavePickerState) -> app.foldcade.language.SavePickerState) {
        val state = model.savePicker?.takeIf { it.target == target } ?: return
        publish(model.copy(savePicker = update(state)))
    }

    fun touchSavePickerHeader(target: app.foldcade.language.SavePickerTarget): Effect? {
        val state = model.savePicker?.takeIf { it.target == target } ?: return null
        // A chip that only reports takes no tap, as it takes no focus.
        if (state.busy || state.confirmation != null || state.copying != null || !state.statusActs) return null
        model = model.copy(savePicker = state.copy(index = 0))
        return onMeaning(Meaning.Activate, model.layout.gridScreen)
    }

    fun touchSavePickerSave(target: app.foldcade.language.SavePickerTarget, saveId: String): Effect? {
        val state = model.savePicker?.takeIf { it.target == target } ?: return null
        if (state.busy || state.confirmation != null || state.copying != null) return null
        val index = state.saves.indexOfFirst { it.id == saveId }.takeIf { it >= 0 } ?: return null
        model = model.copy(savePicker = state.copy(index = index + 1))
        return onMeaning(Meaning.Activate, model.layout.gridScreen)
    }

    fun touchSavePickerDestination(target: app.foldcade.language.SavePickerTarget, destination: app.foldcade.language.SaveDestination): Effect? {
        val state = model.savePicker?.takeIf { it.target == target } ?: return null
        if (state.busy || state.confirmation != null || state.copying == null) return null
        val index = state.destinations().indexOf(destination).takeIf { it >= 0 } ?: return null
        model = model.copy(savePicker = state.copy(destinationIndex = index))
        return onMeaning(Meaning.Activate, model.layout.gridScreen)
    }

    fun touchSavePickerConfirm(target: app.foldcade.language.SavePickerTarget, choice: app.foldcade.language.SavePickerChoice, index: Int): Effect? {
        val state = model.savePicker?.takeIf { it.target == target } ?: return null
        if (state.confirmation != choice || state.busy) return null
        model = model.copy(savePicker = state.copy(confirmIndex = index))
        return onMeaning(Meaning.Activate, model.layout.gridScreen)
    }

    fun savePickerFix(target: app.foldcade.language.SavePickerTarget): Effect? {
        if (model.savePicker?.target != target) return null
        val player = target.playerId?.let(plugins::player)?.takeIf { it.packageNames.any(installedPlayers::contains) } ?: return null
        (model.savePicker?.health as? SaveStatus.NotSyncing)?.settingPackage?.let { return Effect.ShowSaveSetting(it) }
        val route = savesMenuRoute(target.gameId)
        val owner = route?.servers?.firstOrNull { it.backendId == target.libraryId && it.remoteKey == target.remoteKey } ?: route?.saves
        val incident = saveIncidents.firstOrNull {
            it.affectsSaveUse(player, owner) && it.repair != app.foldcade.language.RepairState.Done
        }
        return when {
            incident != null -> Effect.OpenSaveFix(incident.id)
            player.hostedSetup?.hostedFolderInUse() == false -> Effect.SetUpHostedSaves(player.id)
            player is SaveFolderHolder && !player.hasSaveFolder() -> Effect.ChoosePlayerSave(player.id)
            player is app.foldcade.plugins.emulators.FlycastPlayer && player.bridgeLinked -> Effect.OpenPlayer(player.id)
            player.id == PEANUTS_PLAYER && saveSync[player.id] is SaveSyncState.NeedsSetup -> Effect.OpenPlayer(player.id)
            saveSync[player.id] is SaveSyncState.NeedsSetup -> Effect.ShowSaveSync(player.id)
            setupSteps[player.id] != null -> Effect.ShowPlayerSetup(player.id)
            player is SaveFolderHolder -> Effect.ChoosePlayerSave(player.id)
            else -> null
        }
    }

    /** Puts a conflict on the bottom screen unless the save chooser owns it. */
    fun presentSaveConflict(prompt: app.foldcade.language.SaveConflictPrompt?) {
        if (model.savePicker != null || (model.saveSetup != null || model.saveFix != null)) return
        if (prompt == null && model.saveConflict?.preview == true) return
        if (prompt != null && !prompt.preview) {
            Log.i("Foldcade", "save-conflict ${prompt.gameLabel}")
        }
        publish(
            model.copy(
                saveConflict = prompt,
                panel = if (prompt != null) null else model.panel,
                playActivity = if (prompt != null) null else model.playActivity,
                gameAbout = if (prompt != null) null else model.gameAbout,
            ),
        )
    }

    /** Debuggable capture of the conflict screen. Choosing it does not touch a library. */
    fun showSaveConflictPreview() {
        val prompt = app.foldcade.language.previewSaveConflict()
        Log.i("Foldcade", "save-conflict ${prompt.gameLabel}")
        publish(
            model.copy(
                panel = null,
                connectOpen = false,
                dialog = null,
                settings = null,
                playActivity = null,
                gameAbout = null,
                saveConflict = prompt,
            ),
        )
    }

    /** A touch focuses that action and activates it, the same as the controller. */
    fun touchSaveConflict(focus: app.foldcade.language.SaveConflictFocus): Effect? {
        val prompt = model.saveConflict ?: return null
        model = model.copy(saveConflict = prompt.copy(focus = focus))
        return onMeaning(Meaning.Activate, model.layout.gridScreen)
    }

    /** A touch on Decide later, the same as B. Both copies stay and the prompt returns next launch. */
    fun touchSaveConflictLater(): Effect? {
        if (model.saveConflict == null) return null
        return onMeaning(Meaning.Back, model.layout.gridScreen)
    }

    fun focusedGame(): ShelfGame? = when {
        find != null -> foundGame()
        showingHome() -> focusedHomeFace()?.let(::homeShelf)
        else -> tileFromOrder(displaySource(model))
    }

    /**
     * The Home tile the top screen is about: the one in the hand while a tile is held, which
     * may be over a group or the Home target, away from the slot under the cursor, else the
     * focused one. Every hero, record and art lookup reads this, so they agree on one game.
     */
    private fun focusedHomeFace(): HomeFace? =
        homeCarry()?.let { home.faceOf(it.id) } ?: home.face(model.focus.cellIndex)

    /** The game cell [index] shows, as [focusedGame] reads the focused cell. Null off the grid. */
    fun gameAt(index: Int): ShelfGame? = when {
        index !in 0 until model.count -> null
        showingHome() -> home.face(index)?.let(::homeShelf)
        else -> tileFromOrder(displaySource(model, index))
    }

    /** Find's subject as a game: the focused result, or the best one on the keys. Null for a group. */
    private fun foundGame(): ShelfGame? {
        val entry = find?.subject?.takeIf { it.kind != FindKind.Group } ?: return null
        return homeShelf(home.faceOf(entry.id))
    }

    /**
     * A home tile as a game. A library game takes its screens from its platform's
     * players, as the library grid does, so a DS game reads as both screens. An
     * installed app does when it is one of [BOTH_SCREEN_APPS].
     */
    private fun homeShelf(face: HomeFace): ShelfGame {
        val game = home.asShelf(face)
        if (game.androidPackage in BOTH_SCREEN_APPS) return game.copy(occupiesBothDisplays = true)
        val platformId = game.platformId
        if (game.libraryId == null || platformId == null) return game
        return game.copy(occupiesBothDisplays = effectivePlayerResolution(game.id, platformId).player?.occupiesBothDisplays == true)
    }

    /**
     * The id play history is kept under. A library game has one id, its home id,
     * whichever grid it was launched or focused from.
     */
    fun playId(id: String): String {
        val libraryId = activeLibraryId
        return tileOf(if (model.libraryGrid && libraryId != null) homeGameId(libraryId, id) else id)
    }

    /** The tile a library game's [homeId] is shown as: the one its copies fold into, or its own. */
    fun tileOf(homeId: String): String = sameAliases[homeId] ?: homeId

    /** Every id [tileId]'s play is kept under: the tile's, and each copy's from before it folded. */
    fun historyIds(tileId: String): Set<String> = sameGameIds(tileOf(tileId), sameAliases)

    /** Each folded tile and its copies, first preferred, the ones not listed now after. */
    fun sameGroups(): Map<String, List<String>> = sameAliases.entries.groupBy({ it.value }, { it.key })
        .mapValues { (tile, ids) -> sameCopies[tile].orEmpty().let { listed -> listed + ids.filter { it !in listed }.sorted() } }

    /**
     * How a Home tile starts: which copy plays, and which keeps its saves. [pressed] is the copy
     * a library grid named, which plays. Null when the tile has no library game.
     */
    internal fun launchRoute(tileId: String, pressed: Game? = null): GameRoute? {
        val copies = home.copies(tileId).ifEmpty { listOfNotNull(pressed) }
        if (copies.isEmpty()) return null
        return routeSameGame(tileId, copies, pressed, ::libraryRank)
    }

    /** The cached catalog may have folded a folder tile into a new shared tile during startup. */
    internal fun preparedLaunchRoute(route: GameRoute): GameRoute {
        // Save selection and repair can deliberately choose a different server from the tile default.
        if (route.servers.isNotEmpty() || route.saves.availability != Availability.LocalOnly || route.saves != route.play) return route
        return launchRoute(tileOf(route.tileId), pressed = route.play)?.takeIf { it.servers.isNotEmpty() } ?: route
    }

    /** A shelf tile carries an id, but its library entry knows whether the copy lives on RomM. */
    internal fun shelfLaunchRoute(tileId: String, shelfCopy: Game): GameRoute {
        val tile = tileOf(tileId)
        val copy = home.copies(tile).firstOrNull { it.backendId == shelfCopy.backendId && it.remoteKey == shelfCopy.remoteKey }
            ?: shelfCopy
        return launchRoute(tile, pressed = copy) ?: GameRoute(tile, copy, copy)
    }

    /** RomM keeps a folded game's saves and gives its tile a name and art. */
    private fun libraryRank(libraryId: String): Int =
        if (libraryId == RommCredentials.PLUGIN_ID) 0 else Int.MAX_VALUE / 2

    /** A library game's platform, by the name its folder shows. Null off the library grid. */
    private fun libraryPlatformName(platformId: String?): String? {
        if (!model.libraryGrid || platformId == null) return null
        return platformEntries.firstOrNull { it.platformId == platformId }?.title
    }

    /** [game] as the command center beside it shows it: its name, icon or mark, and art. */
    fun runningApp(game: ShelfGame): RunningApp = RunningApp(
        title = game.title,
        packageName = game.androidPackage,
        mark = game.mark,
        record = artRecord(game),
        query = artQuery(game),
    )

    /** The focused tile as a [RunningApp], for the launch it is about to start. */
    fun focusedRunningApp(): RunningApp? = focusedGame()?.takeUnless { it.emptyShelfHint }?.let(::runningApp)

    /**
     * What the art sources need to look [game] up. Non-game apps keep their launcher
     * icons, and folders have no game to look up.
     */
    fun artQuery(game: ShelfGame): ArtQuery? {
        if (game.emptyShelfHint || game.id.isEmpty()) return null
        game.androidPackage?.let { packageName ->
            val isGame = appKind(installed.firstOrNull { it.packageName == packageName } ?: return null) == HomeKind.AndroidGame
            if (!isGame) return null
            return matchedArtQuery(ArtQuery(key = game.id, title = game.title))
        }
        val record = artRecord(game)
        val libraryId = record?.backendId ?: game.libraryId ?: return null
        val remoteKey = record?.remoteKey ?: game.remoteKey
        val platformId = (record?.platformId ?: game.platformId)?.let { id ->
            resolvePlatform(homePlatforms(), id)?.id ?: id
        }
        return matchedArtQuery(ArtQuery(
            key = if (model.libraryGrid && record != null) tileOf(homeGameId(libraryId, record.remoteKey)) else game.id,
            title = displayTitle(game),
            platformId = platformId,
            fileName = remoteKey?.takeIf { libraryId == LocalFolderBackend.ID }?.let(LocalFolderBackend::fileNameOf),
            steamAppId = when (libraryId) {
                GameNativeLibrary.ID -> remoteKey?.let { key ->
                    (plugins.library(GameNativeLibrary.ID) as? GameNativeLibrary)?.steamArtId(key) ?: steamAppId(key)
                }
                DroidDeckLibrary.ID -> remoteKey?.let(::droidDeckSteamAppId)
                else -> null
            },
        ))
    }

    private fun matchedArtQuery(query: ArtQuery): ArtQuery =
        query.copy(steamGridDbGameId = savedArtMatch(query.key)?.id)

    /** The library record behind [game], on the home grid or the library grid. */
    fun artRecord(game: ShelfGame): Game? =
        home.game(game.id) ?: entries.firstOrNull { it.id == game.id }?.game ?: catalogWaitRecords[game.id] ?: streamRecord(game)

    /** A Moonlight tile as its library lists it, so Moonlight's own poster can answer for it. */
    private fun streamRecord(game: ShelfGame): Game? {
        if (game.libraryId != MoonlightLibrary.ID) return null
        val key = game.remoteKey ?: return null
        return Game(
            backendId = MoonlightLibrary.ID,
            remoteKey = key,
            platformId = game.platformId ?: MoonlightPlatform.ID,
            availability = Availability.LocalOnly,
            label = game.title,
        )
    }

    /**
     * The library record behind the focused cell, for its metadata and art. Null for an app
     * or a shelf tile, except a Moonlight game's, whose poster comes from its library.
     */
    fun focusedRecord(): Game? = when {
        find != null -> find?.subject?.id?.let(home::game)
        showingHome() -> focusedHomeFace()?.id?.let(home::game)
        else -> focusedEntry()?.game
    } ?: focusedGame()?.let { catalogWaitRecords[it.id] ?: streamRecord(it) }

    /**
     * What the idle top screen shows for the focused cell.
     * A platform folder is its name and game count, with no artwork.
     * An empty or loading grid has nothing to show, and nor does an empty slot,
     * so the background shows through instead of a blank name card.
     */
    fun focusedHero(): HeroSubject? {
        find?.let { return foundHero(it) }
        // A tile in the hand stays on top while it walks, over a group too.
        val carried = homeCarry()?.let { home.faceOf(it.id) }?.let(::homeShelf)
        if (carried != null) return heroItem(carried)
        if (showingHome() && home.face(model.focus.cellIndex)?.empty == true) return restoredGapHero(model.focus.cellIndex)
        if (model.focus.chrome == null && model.focus.cellIndex == addGamesSlot()) return HeroSubject.Item(HeroItem(
            key = ADD_GAMES_HERO,
            title = Copy.addGames,
            detail = FoundFolderCopy.addGamesLine(model.romFolderOffer),
            control = ADD_GAMES_GLYPH,
        ))
        if (model.gridKind == GridKind.Platforms) {
            val entry = focusedEntry() ?: return null
            return HeroSubject.Folder(
                HeroFolder(
                    key = entry.id,
                    name = entry.title,
                    count = entry.shortText.toIntOrNull(),
                    mark = entry.platformId?.let(::kitMark),
                ),
            )
        }
        if (model.libraryGrid && model.gridKind != GridKind.Games) return null
        val game = focusedGame() ?: return null
        return heroItem(game, pressed = focusedEntry()?.game)
    }

    /**
     * A restored place still waiting for its source says what for on the top screen, rather than
     * leaving it empty: "Waiting for RomM", and how to bring it back when that is a sign-in.
     */
    private fun restoredGapHero(index: Int): HeroSubject? {
        val sources = restoredGapSources(index) ?: return null
        val title = restoredGapTitle(index) ?: return null
        val mark = when {
            RommCredentials.PLUGIN_ID in sources -> "cloud"
            sources.any { it.startsWith("folder:") } -> "folder"
            sources.any { it.startsWith("moonlight:") } -> "moonlight"
            else -> null
        }
        return HeroSubject.Item(HeroItem(
            key = "restore-gap:${home.restoredGapAt(index)}",
            title = title,
            detail = if (gapNeedsSignIn(index)) Copy.signInToBringBack else "",
            mark = mark,
        ))
    }

    /** A plain Android app, not a game or an emulator: it has no saves to speak of, so its hero says none. */
    internal fun plainApp(id: String): Boolean = home.item(tileOf(id))?.kind == HomeKind.AndroidApp

    private fun nonGameApp(game: ShelfGame): Boolean =
        home.item(game.id)?.kind?.isApp ?: game.androidPackage?.let { name ->
            installed.firstOrNull { it.packageName == name }?.let { appKind(it).isApp }
        } ?: false

    /** Only the hero observes a brief cancelled-download result. */
    var stoppedDownload by mutableStateOf<Pair<String, Long>?>(null)
        private set

    fun noteDownloadStopped(id: String): Pair<String, Long> = (id to nowMillis()).also { stoppedDownload = it }

    fun clearDownloadStopped(notice: Pair<String, Long>) {
        if (stoppedDownload == notice) stoppedDownload = null
    }

    private fun heroItem(game: ShelfGame, pressed: Game? = null): HeroSubject {
        val face = home.faceOf(game.id)
        if (face.allTile) return HeroSubject.Folder(HeroFolder(game.id, face.title, app.foldcade.language.allCount(home.catalog()), face.mark))
        home.board.folders[game.id]?.let { return folderHero(it) }
        val playerLabel = effectiveGamePlayerLabel(game, pressed)
        return HeroSubject.Item(
            HeroItem(
                key = game.id,
                title = displayTitle(game),
                detail = libraryPlatformName(game.platformId) ?: game.shortText,
                mark = game.mark,
                packageName = game.androidPackage,
                emptyShelfHint = game.emptyShelfHint,
                game = !nonGameApp(game),
                availability = game.availabilityLabel ?: streamLine(game) ?: downloadLine(game.id),
                playerLabel = playerLabel,
                recompLabel = alternateRecompLabel(game, pressed, playerLabel),
            ),
        )
    }

    /** In Folders, that a folder's tile is not on Home. Null on Home, or anywhere else. */
    private fun folderLine(id: String): String? =
        FindCopy.notOnHome.takeIf { homeFoldersOpen() && home.folderRows().any { it.folder.id == id && !it.onHome } }

    /**
     * What playing the tile [id]'s game would download, as [downloadFacts] says it, while no
     * copy is on the device ([onServer]). Null once one is, and while one is downloading: the
     * live activity line says that. The first copy is the one a launch fetches.
     */
    private fun downloadLine(id: String): String? {
        if (id.isEmpty() || !onServer(id) || isDownloading(id)) return null
        val copy = home.copies(id).firstOrNull() ?: return null
        return downloadFacts(plugins.library(copy.backendId)?.displayName)
    }

    /** Find's subject as the top screen shows it. A group shows as its folder does. */
    private fun foundHero(session: FindSession): HeroSubject? {
        val entry = session.subject ?: return null
        // A group's mark is already its look, as its result tile shows it.
        if (entry.kind == FindKind.Group) {
            // A folder off Home that the board has not made yet counts the games it would hold.
            val listed = home.folderRows().firstOrNull { it.folder.id == entry.id }
            val apps = (listed?.folder ?: home.board.folders[entry.id])?.let { app.foldcade.language.countsApps(it) { id -> home.item(id)?.kind } } == true
            val count = listed?.count ?: folderCount(home.board, entry.id)
            return HeroSubject.Folder(HeroFolder(key = entry.id, name = entry.title, count = count, mark = entry.mark, apps = apps))
        }
        val game = foundGame() ?: return null
        return HeroSubject.Item(
            HeroItem(
                key = game.id,
                title = game.title,
                detail = game.shortText,
                mark = game.mark,
                packageName = game.androidPackage,
                game = !nonGameApp(game),
                availability = game.availabilityLabel ?: streamLine(game) ?: downloadLine(game.id),
                playerLabel = effectiveGamePlayerLabel(game),
            ),
        )
    }

    /** A Moonlight game's computer, and whether it answers. Null for any other game. */
    private fun streamLine(game: ShelfGame): String? {
        if (game.libraryId != MoonlightLibrary.ID) return null
        val host = game.remoteKey?.substringBefore('|')?.let(moonlightHosts::get) ?: return null
        return streamHostLine(host.name, host.online)
    }

    fun tileFromOrder(source: Int): ShelfGame? = when {
        model.libraryGrid -> entries.getOrNull(source)?.asShelf()
        showingHome() -> home.face(source)?.let(::homeShelf)
        model.homeGrid == HomeGrid.StandIns -> Shelf.games.getOrNull(source)
        else -> hiddenTile(source)
    }

    private var thorSetups: Map<String, app.foldcade.language.ThorSetupSetting> = emptyMap()

    fun setThorSetups(setups: Map<String, app.foldcade.language.ThorSetupSetting>) {
        if (thorSetups == setups) return
        thorSetups = setups
        refreshPlayerSaves()
    }

    fun setThorSetup(playerId: String, setup: app.foldcade.language.ThorSetupSetting) =
        setThorSetups(thorSetups + (playerId to setup))

    fun refreshPlayerSaves() {
        saveSettingsCache = null
        val settings = playerSaveSettings()
        val folders = settings.map { store.playerSaveFolder(plugins.player(it.playerId)?.saveFolderId() ?: it.playerId) }
        if (settings == healthPlayerSettings && folders == healthPlayerFolders) return
        healthPlayerSettings = settings
        healthPlayerFolders = folders
        model = model.copy(playerSaves = settings)
        refreshSaveHealth()
    }

    /** Null while RetroArch is not installed. */
    fun setRetroArch(setting: RetroArchSetting?) {
        onPlayerAvailabilityChanged()
        model = model.copy(retroArch = setting)
        refreshSaveHealth()
        publish(model.copy(shelfEpoch = model.shelfEpoch + 1))
    }

    /** Eden's one-time setup rides with the other players' in [setupSteps], read off the main thread, under its player id, which is its shelf key. */
    fun setEden(settings: Map<String, EdenSetting>) {
        val next = settings.mapValues { (id, setting) -> setting.copy(setupSteps = setupSteps[id]) }
        if (model.eden != next) model = model.copy(eden = next)
        refreshSaveHealth()
    }

    private fun libraryEntry(snapshot: PickerModel): GridEntry? {
        if (!snapshot.libraryGrid) return null
        val source = displaySource(snapshot, snapshot.focus.cellIndex)
        return entries.getOrNull(source)
    }

    private fun GridEntry.asShelf(): ShelfGame = ShelfGame(
        id = id,
        title = title,
        shortText = shortText,
        platformId = platformId,
        occupiesBothDisplays = game?.let { record ->
            val tile = tileOf(homeGameId(record.backendId, record.remoteKey))
            effectivePlayerResolution(tile, record.platformId, game = record).player?.occupiesBothDisplays == true
        } ?: occupiesBothDisplays,
        mark = platformId?.let(::kitMark),
        availabilityLabel = availabilityLabel,
    )

    /** The cell [index] shows, after the arrange order. */
    fun entryAt(index: Int): GridEntry? {
        if (!model.libraryGrid || index !in 0 until model.count) return null
        val source = displaySource(model, index)
        return entries.getOrNull(source)
    }

    /**
     * The focused platform or game. Empty states and action rows have none,
     * so the hero stays blank.
     */
    fun focusedEntry(): GridEntry? {
        if (!model.libraryGrid) return null
        if (model.gridKind != GridKind.Games && model.gridKind != GridKind.Platforms) return null
        return entryAt(model.focus.cellIndex)
    }

    fun showNoLibrary() {
        activeLibraryId = null
        platformEntries = emptyList()
        platformOrder = emptyList()
        show(
            cells = emptyList(),
            count = noLibraryActions(model).size,
            kind = GridKind.NoLibrary,
            empty = EmptyGrid.None,
            atRoot = true,
            focus = GridFocus(),
            order = emptyList(),
        )
    }

    fun showLoading(insidePlatform: Boolean) {
        show(
            cells = emptyList(),
            count = 0,
            kind = if (insidePlatform) GridKind.Games else GridKind.Platforms,
            empty = EmptyGrid.Loading,
            atRoot = !insidePlatform,
            focus = GridFocus(chrome = Chrome.StatusCluster),
            order = emptyList(),
        )
    }

    fun showUnreachable(insidePlatform: Boolean) {
        show(
            cells = emptyList(),
            count = 1,
            kind = GridKind.Unreachable,
            empty = EmptyGrid.None,
            atRoot = !insidePlatform,
            focus = GridFocus(),
            order = emptyList(),
        )
    }

    fun showPlatforms(libraryId: String, cells: List<GridEntry>) {
        activeLibraryId = libraryId
        platformEntries = cells
        platformFocus = GridFocus()
        platformOrder = emptyList()
        val empty = cells.isEmpty()
        show(
            cells = cells,
            count = cells.size,
            kind = GridKind.Platforms,
            empty = if (empty) EmptyGrid.NoPlatforms else EmptyGrid.None,
            atRoot = true,
            focus = if (empty) GridFocus(chrome = Chrome.StatusCluster) else GridFocus(),
            order = emptyList(),
        )
    }

    fun showNoPlatforms(libraryId: String) {
        showPlatforms(libraryId, emptyList())
    }

    fun showGames(cells: List<GridEntry>) {
        val focusedId = gridFocusId().takeIf { model.libraryGrid && model.gridKind == GridKind.Games }
        val empty = cells.isEmpty()
        show(
            cells = cells,
            count = cells.size,
            kind = GridKind.Games,
            empty = if (empty) EmptyGrid.NoGames else EmptyGrid.None,
            atRoot = false,
            focus = GridFocus(),
            order = emptyList(),
        )
        if (focusedId != null) focusGridId(focusedId)
        landHomeReturn()
    }

    /** Saves the platform grid so Back can return to the same cell. */
    fun rememberPlatformPlace() {
        platformEntries = entries
        platformFocus = model.focus
        platformOrder = model.order
    }

    fun restorePlatforms() {
        entries = platformEntries
        show(
            cells = platformEntries,
            count = platformEntries.size,
            kind = GridKind.Platforms,
            empty = if (platformEntries.isEmpty()) EmptyGrid.NoPlatforms else EmptyGrid.None,
            atRoot = true,
            focus = platformFocus,
            order = platformOrder,
        )
    }

    fun showDialog(dialog: DialogState) {
        if (model.dialog != null) return
        val notify = dialog.kind == DialogKind.Ok || dialog.kind == DialogKind.MissingDlc
        publish(model.copy(dialog = dialog))
        if (notify) cue(model.themeIndex, "notify")
    }

    private fun show(
        cells: List<GridEntry>,
        count: Int,
        kind: GridKind,
        empty: EmptyGrid,
        atRoot: Boolean,
        focus: GridFocus,
        order: List<Int>,
    ) {
        artPicker = null
        find = null
        entries = cells
        val source = if (order.size == count && count > 0) {
            order.getOrElse(focus.cellIndex) { focus.cellIndex }
        } else {
            focus.cellIndex
        }
        publish(
            model.copy(
                count = count,
                gridKind = kind,
                emptyGrid = empty,
                atLibraryRoot = atRoot,
                focus = focus,
                order = order,
                arranging = false,
                hold = null,
                libraryGrid = true,
                homeGrid = HomeGrid.StandIns,
                dialog = null,
                panel = null,
                connectOpen = false,
            ),
        )
        val phrase = when {
            kind == GridKind.NoLibrary -> "library-ui no-library"
            kind == GridKind.Platforms && count > 0 -> "library-ui platforms"
            kind == GridKind.Games && count > 0 -> "library-ui games"
            else -> null
        }
        if (phrase != null) Log.i("Foldcade", phrase)
    }

    private fun displaySource(snapshot: PickerModel): Int {
        val index = snapshot.focus.cellIndex
        return displaySource(snapshot, index)
    }

    private fun artPickerAvailable(): Boolean = store.session.controlsPanel() != null

    private fun withShelf(next: PickerModel): PickerModel {
        val count = countFor(next.homeGrid)
        home.lastPlayed = lastPlayedMillis
        home.playTime = playMillis
        // Hidden and Folders run A to Z, so L2 and R2 jump letters there. All games' step its tabs instead.
        val labels = when {
            next.homeGrid != HomeGrid.StandIns -> hiddenRows().map { it.title }
            home.board.foldersOpen -> home.faces().map { it.title }
            else -> emptyList()
        }
        val lastOccupied = if (next.homeGrid == HomeGrid.StandIns && !home.board.allOpen && !home.board.foldersOpen) {
            home.lastOccupiedIndex()
        } else count - 1
        val counted = next.copy(count = count, playerSaves = playerSaveSettings(), systemPlayers = settingsPlayerChoices(next),
            gridLabels = labels, lastOccupiedIndex = lastOccupied,
            screenJumpLastColumn = if (showingHome(next) && !home.board.allOpen && !home.board.foldersOpen) GridStrip.column(lastOccupied.coerceAtLeast(0)) else null)
        val game = tileOn(counted)
        val onHome = showingHome(counted)
        // On Find's results, Y's menu is the focused result's, wherever the grid under it is. An
        // open menu keeps the result it opened on, however the results move under it.
        if (counted.panel == null) find?.releaseMenu()
        val found = find?.let { it.menuId ?: it.subject?.id?.takeIf { _ -> it.onResults } }?.let { id ->
            home.findActions(id, hidden = hiddenRows().any { it.id == id })
        }
        val tile = found ?: when {
            counted.homeGrid == HomeGrid.Hidden -> game?.let { TileActions(show = true, game = it.id) }
            onHome -> home.actions(counted.focus.cellIndex)
            else -> null
        }
        // Find's menu acts on its result: a group there has no game, so nothing on the grid under Find stands in.
        val targetGame = if (found != null && found.game == null) null else actionGame(counted, tile?.game)
        // A copy still arriving, or already going, is not one to delete.
        val busy = (tile?.game ?: home.face(counted.focus.cellIndex)?.id)?.let(::busyOnDevice) == true
        val offered = tile?.let {
            val removable = it.removeDownload || (it.bulk == null && (onHome || found != null) &&
                it.game?.let(::downloadOf) != null)
            it.copy(removeDownload = !busy && removable)
        }
            // A game still open in its player can start over. Find's menu acts on a result that may not be a tile.
            ?.let {
                val id = it.game
                if (id != null && isPaused(id)) it.copy(restart = true, close = canCloseGame(id), moveGame = moveGameScreen(id)) else it
            }
        // A merge can close the open folder, when its last game left, so read where the board is now.
        val root = if (onHome) home.board.atRoot else counted.atLibraryRoot
        val withArt = if (tile?.bulk == null && home.selection == null && counted.artKeySaved && artPickerAvailable() && targetGame?.let(::artQuery) != null) {
            (offered ?: TileActions()).copy(art = true)
        } else offered
        // Every library game has a Saves page: one RomM doesn't have shows how its saves can get there (§7.1).
        val withSaves = if (tile?.bulk == null && home.selection == null && targetGame != null &&
            (launchRoute(targetGame.id) != null || partnerSaves(targetGame.id))) (withArt ?: TileActions()).copy(saves = true, game = tile?.game ?: targetGame.id) else withArt
        // Only a game opens with an emulator. A platform folder has a system too, but no game to open.
        val choiceGame = (tile?.game ?: targetGame?.id)?.takeIf { id ->
            tile?.bulk == null && home.selection == null && targetGame != null &&
                home.item(id)?.let { item -> app.foldcade.language.listedInLibrary(item) } == true
        }
        val withChoice = if (choiceGame != null && targetGame != null) {
            withGameOptions((withSaves ?: TileActions()).copy(game = choiceGame), choiceGame, targetGame.platformId.orEmpty(),
                panel = counted.panel)
        } else withSaves
        // A game's own play, and where more of it can come from, once anything has been played.
        val playGame = (tile?.game ?: targetGame?.id)?.takeIf {
            tile?.bulk == null && home.selection == null && targetGame != null && home.item(it)?.let { item -> app.foldcade.language.listedInLibrary(item) } == true
        }
        val withPlay = if (playGame != null && anyPlay()) {
            val shown = tileOf(playGame)
            val time = playTimeOf(shown)
            (withChoice ?: TileActions()).copy(
                playTime = time,
                playFound = if (time == 0L) playFoundFor(shown) else null,
                game = withSaves?.game ?: playGame,
            )
        } else withChoice
        // A game a library lists has a page of its own. An app, a stream, or a shortcut has nothing for it to say.
        val aboutGame = playGame?.takeIf { home.item(it)?.let { item -> app.foldcade.language.hasAboutPage(item) } == true }
        val withAbout = if (aboutGame != null) (withPlay ?: TileActions()).copy(about = true, game = withPlay?.game ?: aboutGame) else withPlay
        // Every game Foldcade launches can have its own fan tier: a ROM, a stream, an Android game, a PC game.
        // Not an app, an emulator, a folder or a gap. Only while the device plugin can set one.
        val fanGame = (tile?.game ?: targetGame?.id)?.takeIf { id ->
            tile?.bulk == null && home.selection == null && home.item(id)?.let { item -> app.foldcade.language.listedInLibrary(item) } == true
        }
        val withFan = fanGame?.let { id -> gameFanSetting(id, counted.device) }
            ?.let { (withAbout ?: TileActions()).copy(gameFan = it, game = withAbout?.game ?: fanGame) } ?: withAbout
        val withShaders = fanGame?.takeIf { buildsShaders(it, counted.device) }
            ?.let { (withFan ?: TileActions()).copy(buildShaders = true, game = withFan?.game ?: it) } ?: withFan
        val signIn = tile?.bulk == null && home.selection == null && onHome && find == null && gapNeedsSignIn(counted.focus.cellIndex)
        return counted.copy(tileActions = (withShaders ?: TileActions()).copy(undo = home.selection == null && activeUndo() != null, signIn = signIn),
            undoVerb = activeUndo()?.verb, atLibraryRoot = root)
    }

    /** A menu acts on its named game even after Add to leaves the focused slot empty. */
    private fun actionGame(snapshot: PickerModel, gameId: String? = snapshot.tileActions?.game): ShelfGame? = when {
        snapshot.libraryGrid -> librarySavesMenuGame?.takeIf { record -> gameId == homeGameId(record.backendId, record.remoteKey) }
            ?.let { record -> entries.firstOrNull { it.game?.backendId == record.backendId && it.game.remoteKey == record.remoteKey }?.asShelf() }
            ?: libraryEntry(snapshot)?.takeIf { gameId == null || it.game?.let { game -> homeGameId(game.backendId, game.remoteKey) } == gameId }?.asShelf()
        gameId != null -> homeShelf(home.faceOf(gameId))
        else -> tileOn(snapshot)
    }

    private fun tileOn(snapshot: PickerModel): ShelfGame? {
        if (!snapshot.libraryGrid && snapshot.homeGrid == HomeGrid.StandIns) {
            return home.face(snapshot.focus.cellIndex)?.let(::homeShelf)
        }
        val source = displaySource(snapshot)
        return when (snapshot.homeGrid) {
            HomeGrid.StandIns -> Shelf.games.getOrNull(source)
            HomeGrid.Hidden -> hiddenTile(source)
        }
    }

    /** The last read of each player's [SaveSyncState]. Reading a card does not belong on this path. */
    private var saveSync: Map<String, SaveSyncState> = emptyMap()

    /** The last read of each player's one-time setup, or absent when it can start. */
    private var setupSteps: Map<String, String> = emptyMap()

    /** Replaces the cached card state and redraws the emulator rows. */
    /** Players opened for their own setup whose notes haven't been read since. See [noteAwaitingCheck]. */
    private val awaitingChecks = linkedSetOf<String>()

    /**
     * [playerId] was opened for its setup. Until its notes are read again its games' labels don't
     * say Saves not syncing, which the setup may already have changed: they read as not checked yet.
     */
    fun noteAwaitingCheck(playerId: String) {
        if (awaitingChecks.add(playerId)) { saveHealthEpoch += 1; refreshSavePickerHealth() }
    }

    fun awaitingCheck(): List<String> = awaitingChecks.toList()

    fun clearAwaitingCheck(playerId: String) {
        if (awaitingChecks.remove(playerId)) { saveHealthEpoch += 1; refreshSavePickerHealth() }
    }

    /** The Setup row of [playerId]'s open page takes the focus, when it has one: the next thing to do. */
    fun focusSetupRow(playerId: String) {
        val page = model.settings?.takeIf { it.inner == SettingsInner.Emulator(playerId) } ?: return
        val row = settingsInnerRows(SettingsInner.Emulator(playerId), model).indexOf(Row.PlayerSetup(playerId)).takeIf { it >= 0 } ?: return
        publish(model.copy(settings = page.copy(row = row, onRows = true)))
    }

    /** One player's notes, read just now, as after its folder is picked: the others keep theirs. */
    fun notePlayerNotes(playerId: String, sync: SaveSyncState?, setup: String?) {
        clearAwaitingCheck(playerId)
        setSaveSync(if (sync == null) saveSync - playerId else saveSync + (playerId to sync),
            if (setup == null) setupSteps - playerId else setupSteps + (playerId to setup))
        model.saveFix?.takeIf { it.playerId == playerId && it.setupPending != (setup != null) }?.let {
            publish(model.copy(saveFix = it.copy(setupPending = setup != null)))
        }
    }

    fun setSaveSync(states: Map<String, SaveSyncState>, setup: Map<String, String> = setupSteps) {
        if (states == saveSync && setup == setupSteps) return
        val changed = (states.keys + saveSync.keys + setup.keys + setupSteps.keys).filter {
            states[it] != saveSync[it] || setup[it] != setupSteps[it]
        }.toSet()
        reachableSaves.keys.removeAll { it.second in changed }
        saveSync = states
        setupSteps = setup
        model = model.copy(eden = model.eden.mapValues { (id, eden) -> eden.copy(setupSteps = setup[id]) })
        saveHealthEpoch += 1
        refreshPlayerSaves()
    }

    private data class SaveSettingsCache(
        val definitions: List<Platform>,
        val installed: Set<String>,
        val sync: Map<String, SaveSyncState>,
        val setup: Map<String, String>,
        val rows: List<PlayerSaveSetting>,
    )
    private var saveSettingsCache: SaveSettingsCache? = null

    /** Folder bindings are mutable plugin state; their owners call refreshPlayerSaves after a check. */
    private fun playerSaveSettings(): List<PlayerSaveSetting> {
        // PluginHost replaces this immutable snapshot after every registration, including player-only entries.
        val definitions = plugins.platformDefinitions()
        saveSettingsCache?.let {
            if (it.definitions === definitions && it.installed === installedPlayers &&
                it.sync === saveSync && it.setup === setupSteps) return if (shelfPreview > 0) ShelfPreview.players(it.rows, shelfPreview) else it.rows
        }
        return readPlayerSaveSettings().also {
            saveSettingsCache = SaveSettingsCache(definitions, installedPlayers, saveSync, setupSteps, it)
        }.let { if (shelfPreview > 0) ShelfPreview.players(it, shelfPreview) else it }
    }

    /** One row per save folder. Players that share a folder, as RetroArch's systems do, share a row. */
    private fun readPlayerSaveSettings(): List<PlayerSaveSetting> =
        plugins.playerIds().mapNotNull { id ->
            val player = plugins.player(id) ?: return@mapNotNull null
            if (player is M64PlusPlayer && player.offered) {
                val location = player.location
                val packages = player.packageNames.filter(installedPlayers::contains)
                return@mapNotNull player.id to PlayerSaveSetting(
                    player.id, player.displayName, chosen = location != null, installed = packages.isNotEmpty(),
                    packages = packages, location = saveLocations[player.id].takeIf { location != null },
                    automaticFolder = true, foundIn = location?.label(),
                )
            }
            if (player is app.foldcade.plugins.emulators.FlycastPlayer) {
                val packages = player.packageNames.filter(installedPlayers::contains)
                return@mapNotNull player.id to PlayerSaveSetting(player.id, player.displayName, chosen = player.bridgeLinked,
                    installed = packages.isNotEmpty(), packages = packages, settingOnly = true)
            }
            if (player !is SaveFolderHolder) return@mapNotNull null
            val sync = saveSync[player.id]
            player.saveFolderId() to PlayerSaveSetting(
                playerId = player.id,
                label = player.displayName,
                chosen = player.hasSaveFolder(),
                thorSetup = thorSetups[player.id],
                location = saveLocations[player.saveFolderId()].takeUnless { player is app.foldcade.plugins.hokkaido.HokkaidoPlayer && !player.hasSaveFolder() },
                incident = saveIncidents.firstOrNull { it.playerKey == player.saveFolderId() && it.repair != app.foldcade.language.RepairState.Done },
                saveConfigReadable = duckStationConfigReadable.takeIf { player is app.foldcade.plugins.duckstation.DuckStationPlayer },
                hostedTitle = player.hostedSetup?.hostedFolderTitle,
                hostedInUse = player.hostedSetup?.hostedFolderInUse() == true,
                saveSyncing = sync is SaveSyncState.Syncing,
                saveSyncSteps = (sync as? SaveSyncState.NeedsSetup)?.steps,
                saveSyncLabel = player.saveSyncLabel,
                saveSyncScope = player.saveSyncScope?.detail,
                saveSyncScopeCaption = player.saveSyncScope?.caption,
                saveSyncScopePending = player.saveSyncScope?.pendingDetail,
                saveSyncScopePendingCaption = player.saveSyncScope?.pendingCaption,
                saveSyncUsesCard = player !is app.foldcade.plugins.recomp.RecompPlayer,
                setupSteps = setupSteps[player.id],
                installed = player.packageNames.any(installedPlayers::contains),
                packages = player.packageNames.filter(installedPlayers::contains),
                pick = saveFolderPick(player),
                // All-files access never opens Android/data, so a player kept there is never found by it.
                findable = player.saveFolderPlaces.any { !it.startsWith("Android/", ignoreCase = true) },
                hostedSteps = player.hostedSetup?.hostedFolderSteps,
                thorLinked = player is app.foldcade.plugins.duckstation.DuckStationPlayer && player.usesOwnCards ||
                    player.hasSaveFolder() && (if (player is app.foldcade.plugins.eden.EdenPlayer)
                    player.packageNames.firstOrNull(installedPlayers::contains)?.let(store::edenFolder)
                    else store.playerSaveFolder(player.saveFolderId()))?.let(::isDataBridge) == true,
                foundIn = store.playerSaveFolder(player.saveFolderId())
                    ?.takeIf { player.hasSaveFolder() && store.playerSaveFolderFound(player.saveFolderId()) }?.let(::folderPathLabel),
            )
        }.distinctBy { it.first }.map { it.second }

    fun setMusicVolume(volume: Float) {
        publish(model.copy(music = model.music.withVolume(volume)))
    }

    /** A touch on the brightness slider. Without access it asks, as the keys do. */
    /** A drag on R1's brightness. The one slider moves the bottom screen with the top, through the device plugin. */
    fun touchBrightness(position: Int): Effect? {
        if (!model.brightnessAllowed) {
            if (model.device?.has(app.foldcade.language.DeviceCapability.Apps) == true) return Effect.AllowBrightness(position)
            present(brightnessPrompt(model.layout.menuScreen))
            return null
        }
        val clamped = position.coerceIn(0, 100)
        val device = model.device?.takeIf { model.brightnessLinked() }
        publish(model.copy(brightness = clamped, device = device?.copy(brightnessBottom = app.foldcade.language.bottomBrightnessLevel(clamped)) ?: model.device,
            brightnessUnlinked = model.brightnessUnlinked || model.brightnessSplit()))
        return if (device != null) Effect.SetBottomBrightness(clamped) else null
    }

    /**
     * The shelf gained or lost catalog games, or the empty-shelf hint changed.
     * [PickerModel.shelfEpoch] changes even when the count does not, so Compose
     * redraws the hint. Focus stays inside the new strip's reach, see [GridStrip.reach].
     */
    fun noteShelfChanged() = noteShelfChanged(gridFocusId())

    private fun noteShelfChanged(focusedId: String?) {
        shelfChanged(focusedId)
        // Copies can split off a tile without its id changing: an open Play activity page reads its
        // history again, and an open day's list keeps only sessions still under this game.
        refreshPlayPage()
    }

    private fun shelfChanged(focusedId: String?) {
        if (homeReturnBlocked()) cancelHomeReturnOnInput()
        syncHome()
        // A rescan can take the game an About page is about. A copy folding under another tile keeps
        // the page, since it reads the tile the game is now.
        val gone = model.gameAbout?.takeIf { aboutGame(it.game) == null }
        val next = model.copy(shelfEpoch = model.shelfEpoch + 1, gameAbout = model.gameAbout.takeIf { gone == null }, focus = gone?.grid ?: model.focus)
        if (model.libraryGrid) {
            model = next
            landHomeReturn()
            return
        }
        val counted = withShelf(next)
        val cell = counted.focus.cellIndex.coerceIn(0, (GridStrip.reach(counted.count) - 1).coerceAtLeast(0))
        model = if (cell == counted.focus.cellIndex) {
            counted
        } else {
            counted.copy(
                focus = counted.focus.copy(
                    cellIndex = cell,
                    lastColumn = if (counted.count == 0) 0 else GridStrip.column(cell),
                ),
            )
        }
        if (focusedId != null && !homeReturnBlocked()) focusGridId(tileOf(focusedId))
        landHomeReturn()
    }

    /**
     * Play history changed. The Recent sort and the Recently played collection follow the new
     * last-played times.
     */
    fun notePlayChanged() {
        // An open page's bounds follow its history: a removed or imported first day moves them.
        refreshPlayPage()
        refreshSavesOnlyHere()
        val focusedId = gridFocusId()
        if (homeReturnBlocked()) cancelHomeReturnOnInput()
        // All games' Recent and Most played reorder its rows, which the board does not see.
        if (showingHome() && home.board.allOpen) {
            syncHome()
            model = withShelf(model.copy(shelfEpoch = model.shelfEpoch + 1))
            if (focusedId != null && !homeReturnBlocked()) focusGridId(tileOf(focusedId))
            landHomeReturn()
            return
        }
        val before = home.board
        syncHome()
        if (home.board == before) {
            landHomeReturn()
            return
        }
        noteShelfChanged(focusedId)
    }

    private fun publish(requested: PickerModel) {
        // Layout changes at once. The model setter keeps pages on a shown screen and returns
        // them to their preferred screen when it is free again.
        if (requested.layout != model.layout) store.update { it.withLayout(requested.layout) }
        val next = if (requested.layout != model.layout && Panel.entries.none(store.session::draws)) {
            requested.copy(settings = null, playActivity = null, gameAbout = null, panel = null, focus = requested.settings?.grid ?: requested.gameAbout?.grid ?: requested.focus)
        } else requested
        if (showingHome() && next.homeGrid != HomeGrid.StandIns) {
            home.rememberRootFocus(model.panel?.grid?.cellIndex ?: model.focus.cellIndex)
        }
        // A save conflict waits for either save page to close.
        val savePickerClosed = (model.savePicker != null && next.savePicker == null) || (model.saveSetup != null && next.saveSetup == null) || (model.saveFix != null && next.saveFix == null)
        val connectClosed = model.connectOpen && !next.connectOpen
        if (model.connectOpen != next.connectOpen) invalidateSetupValidation()
        if (next.playOn != model.playOn) store.update { it.withPlayOn(next.playOn.panel()) }
        if (next.themeIndex != model.themeIndex) {
            store.setTheme(next.themeIds[next.themeIndex])
            onTheme(next.themeIndex)
        }
        if (next.iconThemeIndex != model.iconThemeIndex) {
            store.setIconTheme(next.iconThemeIndex?.let { themeIds.getOrNull(it) })
        }
        if (next.music != model.music) {
            store.setMusic(next.music.enabled, next.music.volume, next.music.trackId)
            onMusic(next.music)
        }
        if (next.backgroundPinned && (!model.backgroundPinned || next.backgroundMotion != model.backgroundMotion)) {
            store.setBackgroundMotion(next.backgroundMotion)
        }
        if (next.motionSpeed != model.motionSpeed) {
            store.setMotionSpeed(next.motionSpeed)
        }
        if (next.brightnessAllowed && next.brightness != model.brightness) onBrightness(next.brightness)
        if (next.automaticUpdates != model.automaticUpdates) store.setAutomaticUpdates(next.automaticUpdates)
        if (next.includePrereleases != model.includePrereleases) store.setIncludePrereleases(next.includePrereleases)
        if (next.artwork != model.artwork) store.setArtworkEnabled(next.artwork)
        val ready = if (!next.connectOpen) next.copy(connectBusy = false) else next
        model = if (ready.libraryGrid) {
            val game = if (ready.panel != null) librarySavesMenuGame ?: libraryEntry(ready)?.game else libraryEntry(ready)?.game
            val id = game?.let { homeGameId(it.backendId, it.remoteKey) }
            val canChoose = game != null && id != null && launchRoute(tileOf(id), game) != null
            ready.copy(tileActions = if (game != null && id != null) withGameOptions(
                TileActions(saves = canChoose, game = id, gameFan = gameFanSetting(tileOf(id), ready.device),
                    buildShaders = buildsShaders(id, ready.device)),
                id, game.platformId, panel = ready.panel, pressed = game,
            ) else null,
                playerSaves = playerSaveSettings(), systemPlayers = settingsPlayerChoices(ready))
        } else {
            withShelf(ready.copy(libraryGrid = false))
        }
        refreshSavePickerHealth()
        if (connectClosed) showQueuedPrompt()
        if (savePickerClosed) onSavePickerClosed()
        logHomeTile()
    }

    /**
     * The bottom labels ellipsize, and a presentation-display dump is often empty.
     * The capture follows this line to the Game Boy Advance folder.
     */
    private fun logHomeTile() {
        if (!showingHome() || !home.board.atRoot) {
            loggedHomeTile = null
            return
        }
        if (model.dialog != null || model.panel != null || model.connectOpen) return
        val title = home.face(model.focus.cellIndex)?.title?.takeIf { it.isNotBlank() } ?: return
        if (title == loggedHomeTile) return
        loggedHomeTile = title
        Log.i("Foldcade", "home-ui tile $title")
    }

    private fun countFor(grid: HomeGrid): Int = when (grid) {
        HomeGrid.StandIns -> home.visibleCount()
        HomeGrid.Hidden -> hiddenRows().size
    }

    private fun hiddenRows(): List<HomeItem> = home.hiddenItems()

    private fun hiddenTile(index: Int): ShelfGame? = hiddenRows().getOrNull(index)?.let { item ->
        homeShelf(home.faceOf(item.id)).copy(id = item.id, title = item.title, mark = item.mark ?: home.faceOf(item.id).mark)
    }

    private fun showingHome(snapshot: PickerModel = model): Boolean =
        !snapshot.libraryGrid && snapshot.homeGrid == HomeGrid.StandIns

    /** The home grid's top level with nothing open over it, where B has nothing left to close. */
    fun atRest(): Boolean =
        find == null && homeActive() && home.board.atRoot && home.board.hold == null &&
            home.iconPick == null && home.selection == null && renameDraft() == null

    /**
     * Home's grid or All, in any folder, with nothing over it: no dialog, menu, page, Find, art or icon picker, or tile being
     * moved or selected, and not Hidden, which takes no A. A prompt of Foldcade's own may show then, and get every key.
     */
    fun idleForPrompt(): Boolean = find == null && artPicker == null && home.iconPick == null && model.homeGrid != HomeGrid.Hidden &&
        model.dialog == null && model.panel == null && model.settings == null &&
        model.playActivity == null && model.gameAbout == null && model.saveConflict == null && model.savePicker == null &&
        model.saveSetup == null && model.storage == null && !model.connectOpen && home.board.hold == null && home.selection == null &&
        renameDraft() == null

    private fun homeActive(): Boolean =
        showingHome() && model.dialog == null && model.panel == null && model.settings == null &&
            model.playActivity == null && model.gameAbout == null && model.saveConflict == null && model.savePicker == null && model.saveSetup == null && model.storage == null && !model.connectOpen

    /**
     * A or X with the cursor on L1's or R1's pill opens that drawer, as the grid reducer
     * does. Home would act on the tile the cursor left. Typing, a held tile, an icon pick
     * and a selection keep their own keys.
     */
    private fun opensPill(meaning: Meaning): Boolean =
        model.focus.chrome != null && (meaning == Meaning.Activate || meaning == Meaning.ActivateBottom) &&
            home.keys().let { it == HomeKeys.Idle || it == HomeKeys.AllLibrary }

    /**
     * The pills are drawn on the islands' screen, so an app there leaves the cursor on the grid.
     * Up reaches them only where they are above the grid: on the top screen, or over the grid on
     * the same one. Under the grid, as Swapped has them, L1 and R1 still open them.
     * A selection keeps L1 and R1 shut, so their pills are out of reach then too.
     */
    private fun syncPills() {
        val session = store.session
        val menu = session.menuPanel()
        val above = menu == Panel.Top || session.surfaceOn(menu) == Surface.Picker
        val shown = session.islandsOpen() && above && home.keys() != HomeKeys.Selecting
        if (model.pills == shown) return
        model = model.copy(pills = shown, focus = if (shown) model.focus else model.focus.copy(chrome = null))
    }

    private var shownBoardView = Triple(home.board.openFolderId, home.board.allOpen, home.board.foldersOpen)

    private fun showBoard(focus: GridFocus, keepDialog: Boolean) {
        val view = Triple(home.board.openFolderId, home.board.allOpen, home.board.foldersOpen)
        val changedView = view != shownBoardView || model.libraryGrid || model.homeGrid != HomeGrid.StandIns
        shownBoardView = view
        // A child's strip position and a view's Undo belong to the view the player just left.
        if (changedView) undo = null
        val count = home.visibleCount()
        // An empty slot past the last tile keeps the cursor, as it does on the strip.
        val cell = focus.cellIndex.coerceIn(0, (GridStrip.reach(count) - 1).coerceAtLeast(0))
        publish(
            model.copy(
                libraryGrid = false,
                homeGrid = HomeGrid.StandIns,
                panel = null,
                arranging = false,
                hold = null,
                order = emptyList(),
                count = count,
                firstColumn = if (changedView) 0 else model.firstColumn,
                focus = GridFocus(
                    cellIndex = cell,
                    lastColumn = if (count == 0) 0 else GridStrip.column(cell),
                ),
                addNewToHome = home.board.addNewToHome,
                recentOnHome = groupOnHome(home.board, HOME_RECENT),
                shelfEpoch = model.shelfEpoch + 1,
                gridKind = GridKind.Games,
                emptyGrid = EmptyGrid.None,
                atLibraryRoot = home.board.atRoot,
                dialog = if (keepDialog) model.dialog else null,
            ),
        )
    }

    /**
     * [libraryId] has not listed its games since launch and may still. A RomM server no longer
     * saved never will, so a copy a folded tile remembers from it does not hold the tile.
     */
    private fun awaitingLibrary(libraryId: String): Boolean =
        libraryId !in settledLibraries &&
            (libraryId != RommCredentials.PLUGIN_ID || store.rommOrigin() != null)

    private fun awaitingHomeTile(id: String): Boolean =
        restoreHolds.awaiting(id) || tileIds(id).any { one -> libraryOf(one)?.let(::awaitingLibrary) == true } ||
            (!moonlightSettled && isMoonlightRemoteKey(id)) ||
            (!droidDeckSettled && id.startsWith(Shelf.DROIDDECK_PREFIX)) ||
            (!installedAppsSettled && id.startsWith("android:")) ||
            (GameNativeLibrary.ID !in settledLibraries && id.startsWith("gamenative."))

    /** The library a [homeGameId] belongs to, or null for a tile that is not a library game. */
    private fun libraryOf(id: String): String? =
        id.removePrefix("lib:").takeIf { it != id }?.substringBefore(':')

    private fun commitHome(catalog: Boolean = false) {
        val saved = home.encoded()
        val changed = saved != committedHome
        if (!catalog && (saved != committedHome || home.board.editing)) undo = null
        committedHome = saved
        store.saveHomeBoard(saved)
        if (!catalog && changed) refreshSaveHealth()
    }

    private fun removeHomeTile(index: Int): Int {
        home.restoredGapAt(index)?.let { id ->
            restoreHolds = store.updateRestoreHolds {
                forgottenHold = Triple(id, it.sources[id].orEmpty(), restoreReportSerial)
                it.without(id)
            }
        }
        return home.remove(index)
    }

    private fun syncHome() {
        restoreHolds = store.restoreHolds()
        home.rememberShelf(Shelf.games)
        val folded = foldSameGames(libraryItems, sameSources, sameAliases)
        sameCopies = folded.members
        if (folded.aliases != sameAliases) {
            val joined = folded.aliases.filter { (id, tile) -> sameAliases[id] != tile }.values.toSet()
            sameAliases = folded.aliases
            store.saveSameGames(sameAliases)
            onSameGames(sameGroups().filterKeys { it in joined })
        }
        val copies = folded.members.mapValues { (_, ids) -> ids.mapNotNull(libraryGames::get) }
        // Play time is read through every play, so only for the games a folder orders by it.
        val ranked = home.rankedByPlay()
        val timed = { item: HomeItem -> if (item.id in ranked) item.copy(playMillis = playMillis(item.id) ?: 0L) else item }
        home.remerge(
            shelfItems().map(timed),
            appItems().map(timed),
            // Read now, since a game played since its library listed it moves up Recently played.
            folded.items.map { item -> timed(item.copy(lastPlayedMillis = lastPlayedMillis(item.id) ?: 0L)) },
            homePlatforms(),
            // A tile's art and details come from its first copy: a server's, which knows the game.
            libraryGames + copies.mapNotNull { (tile, games) -> games.firstOrNull()?.let { tile to it } },
            unsettled = ::awaitingHomeTile,
            sameGames = sameAliases,
            copies = copies,
        )
        // Apply before persisting/publishing: an export may acquire its own id after unpin.
        // Retain the request across unrelated or deferred merges until that id actually exists.
        if (deletedGameNativeExports.isNotEmpty()) {
            deletedGameNativeExports.forEach(home::deleteShortcut)
            deletedGameNativeExports.removeAll(home.catalog().mapTo(HashSet()) { it.id })
        }
        commitHome(catalog = true)
        homeCatalogEpoch++
        find?.refresh(findEntries())
        refreshSaveHealth()
    }

    private fun shelfItems(): List<HomeItem> = Shelf.games.mapNotNull { game ->
        // The app itself is on Home, in Emulators, so its folder holds only games.
        if (game.id in Shelf.APP_TILES) return@mapNotNull null
        val kind = when {
            game.id == Shelf.PC_TILE || game.libraryId == "gamenative" -> HomeKind.GameNative
            game.id == "moonlight" || game.libraryId == "moonlight" -> HomeKind.Moonlight
            game.id == Shelf.DROIDDECK_TILE || game.libraryId == DroidDeckLibrary.ID -> HomeKind.DroidDeck
            !game.platformId.isNullOrBlank() && game.mark == null -> HomeKind.Rom
            else -> HomeKind.Loose
        }
        // The demo marks stay on the shelf. The home grid is system folders.
        if (kind == HomeKind.Loose) return@mapNotNull null
        HomeItem(
            id = game.id,
            title = game.title,
            kind = kind,
            platformId = game.platformId,
            mark = game.mark ?: game.platformId?.let { kitMark(it) },
            lastPlayedMillis = lastPlayedMillis(game.id) ?: 0L,
        )
    }

    /** Installed apps. One a player plugin launches games in is an emulator, filed apart from the games. */
    private fun appItems(): List<HomeItem> {
        val hidden = RecompCatalog.hiddenPackageIds(installedPlayers, libraryGames.values.asSequence(), plugins::playersClaiming)
        return installed.filterNot { it.packageName in hidden }.map(::appItem)
    }

    private fun appItem(app: LaunchableApp): HomeItem {
        val kind = appKind(app)
        return HomeItem(
            id = androidHomeId(app.packageName),
            title = app.label,
            kind = kind,
            mark = bucketMark(kind),
            lastPlayedMillis = lastPlayedMillis(androidHomeId(app.packageName)) ?: 0L,
        )
    }

    /**
     * What an installed app is: a game for a single-game recomp, an emulator when a player launches
     * games in it or it is one of [EMULATOR_APPS] or [RecompCatalog.emulatorPackageIds], else a game or
     * an app. The Android folder the user moved it to on Home decides that, and still does while
     * it is hidden, then the system's game flag, so All, Find and art follow a move between
     * Android Games and Android Apps.
     */
    private fun appKind(app: LaunchableApp, players: Set<String> = playerPackages): HomeKind {
        return when {
            app.packageName in RecompCatalog.emulatorPackageIds -> HomeKind.Emulator
            app.packageName in RecompCatalog.packageIds -> HomeKind.AndroidGame
            app.packageName in players || app.packageName in EMULATOR_APPS -> HomeKind.Emulator
            else -> when (androidFolderOf(home.board, androidHomeId(app.packageName))) {
                HOME_ANDROID_GAMES -> HomeKind.AndroidGame
                HOME_ANDROID_APPS -> HomeKind.AndroidApp
                else -> if (app.systemGame) HomeKind.AndroidGame else HomeKind.AndroidApp
            }
        }
    }

    private fun homePlatforms(): List<HomePlatform> {
        val known = listOf(
            HomePlatform("nintendo-3ds", "Nintendo 3DS", setOf("3ds", "n3ds", "new-nintendo-3ds")),
            HomePlatform("nintendo-ds", "Nintendo DS", setOf("nds")),
            HomePlatform("game-boy", "Game Boy", setOf("gb")),
            HomePlatform("game-boy-color", "Game Boy Color", setOf("gbc")),
            HomePlatform("game-boy-advance", "Game Boy Advance", setOf("gba")),
            HomePlatform("game-gear", "Sega Game Gear", setOf("gg")),
            HomePlatform("psp", "PSP", setOf("psp")),
        )
        val byId = LinkedHashMap<String, HomePlatform>()
        // Lowest priority: a name the library listed, so a platform Foldcade does not
        // define (RomM's Sega CD) is named "Sega CD", not its id "segacd".
        listedPlatformNames.forEach { (id, name) -> byId[id] = HomePlatform(id, name, emptySet(), kitMark(id)) }
        known.forEach { byId[it.id] = it }
        extraPlatforms.forEach { byId[it.id] = it }
        plugins.platformDefinitions().forEach { platform ->
            byId[platform.id] = HomePlatform(
                id = platform.id,
                name = platform.displayName,
                aliases = platform.aliases,
                mark = kitMark(platform.id),
            )
        }
        return byId.values.toList()
    }

    private fun initial(): PickerModel {
        val names = themeNames.ifEmpty { listOf(Copy.builtIn) }
        val index = store.themeIndex(themeIds, names)
        val pinned = store.backgroundMotionPinned()
        val savedMotion = if (pinned) {
            store.backgroundMotion()
        } else {
            themeMotions.getOrElse(index) { BackgroundMotion.Off }
        }
        val choices = backgroundChoices ?: app.foldcade.language.PickerModel(count = 0, rowsPerPage = 1).backgroundChoices
        val motion = app.foldcade.language.resolveBackgroundChoice(savedMotion, choices, themeMotions.getOrElse(index) { BackgroundMotion.Off })
        val stored = HomeMusicSetting(store.musicEnabled(), store.musicVolume(), store.musicTrackId())
        val offered = offeredMusicTracks(homeTracks, themeTracks.getOrNull(index))
        val selected = selectedMusicTrack(offered, stored.trackId)
        // Playback can fall back while a track is unavailable without erasing the user's choice.
        syncHome()
        return PickerModel(
            rommSaved = store.rommOrigin() != null,
            rommHost = rommHostLabel(store.rommOrigin()),
            folders = store.libraryFolders(),
            count = home.visibleCount(),
            addNewToHome = home.board.addNewToHome,
            recentOnHome = groupOnHome(home.board, HOME_RECENT),
            rowsPerPage = 2,
            layout = store.session.layout,
            playOn = store.session.playOn.screen(),
            folderGrantPending = store.folderGrantPending(),
            music = stored.copy(trackId = selected.id),
            trackTitle = selected.title,
            homeTracks = homeTracks,
            themeTracks = themeTracks,
            themes = names,
            themeIds = themeIds,
            themeIndex = index,
            iconThemeIndex = store.iconTheme()?.let { themeIds.indexOf(it).takeIf { index -> index >= 0 } },
            backgroundChoices = choices,
            themeMotions = themeMotions,
            backgroundMotion = motion,
            backgroundPinned = pinned,
            motionSpeed = store.motionSpeed(),
            artwork = store.artworkEnabled(),
            appVersion = appVersion,
            automaticUpdates = store.automaticUpdates(),
            includePrereleases = store.includePrereleases(),
        )
    }

    /** The move clip when the theme has one. Otherwise the short original tick. */
    private fun tickSlider(themeIndex: Int) {
        if (!cue(themeIndex, "move")) bareTick()
    }

    /** Volume and brightness steps, and a choice stepped with left or right. Each ticks while the row stays put. */
    private fun valueAdjusted(before: PickerModel, after: PickerModel): Boolean =
        before.music.volume != after.music.volume || before.music.trackId != after.music.trackId ||
            before.brightness != after.brightness || before.themeIndex != after.themeIndex ||
            before.iconThemeIndex != after.iconThemeIndex || before.backgroundMotion != after.backgroundMotion ||
            before.motionSpeed != after.motionSpeed ||
            before.layout != after.layout || before.playOn != after.playOn

    /**
     * The sound of a key that did something. Each cue past the first four falls back to the one
     * that played here before it existed (see [ThemeContract.soundCues]), so a pack that only
     * ships `activate` sounds as it always did.
     */
    private fun cueMeaning(meaning: Meaning, before: PickerModel, after: PickerModel, effect: Effect? = null) {
        when (meaning) {
            Meaning.Activate -> cue(after.themeIndex, activateCue(before, after, effect))
            Meaning.Back -> cue(after.themeIndex, if (closed(before, after)) "close" else "back")
            // A chord runs a row, so it sounds as A on that row would.
            Meaning.Menu, Meaning.View, Meaning.Options, Meaning.ActivateBottom -> {
                val panel = before.panel
                if (panel != null && chordIndex(panelRows(panel, before), meaning) != null) {
                    cue(after.themeIndex, activateCue(before, after, effect))
                } else if (meaning == Meaning.Options && panel?.side == Side.Tile && after.panel == null) {
                    // Y closing the menu it opened.
                    cue(after.themeIndex, "close")
                } else if (meaning == Meaning.Options && before.playActivity != null && before.playActivity?.moving != after.playActivity?.moving) {
                    // Y on a game's page opens Move time from, and closes it again.
                    cue(after.themeIndex, if (after.playActivity?.moving == true) "open" else "close")
                }
            }
            Meaning.LetterBackward, Meaning.LetterForward ->
                if ((before.playActivity != null && before.playActivity?.zoom != after.playActivity?.zoom) ||
                    (before.panel?.level == PanelLevel.OpenWith && before.panel?.index != after.panel?.index)
                ) cue(after.themeIndex, "move")
            Meaning.MoveUp, Meaning.MoveDown, Meaning.MoveLeft, Meaning.MoveRight -> {
                val moved = before.focus != after.focus || before.panel?.index != after.panel?.index ||
                    before.playActivity != after.playActivity
                val slid = valueAdjusted(before, after)
                // A move that changed nothing at all ran into an edge. Silent unless the pack ships `edge`.
                if (slid) tickSlider(after.themeIndex) else if (moved) cue(after.themeIndex, "move")
                else if (before == after) cue(after.themeIndex, "edge")
            }
            else -> Unit
        }
        if (before.dialog?.kind != DialogKind.Ok && after.dialog?.kind == DialogKind.Ok) {
            cue(after.themeIndex, "notify")
        }
        if (after.notices.size > before.notices.size) cue(after.themeIndex, "notify")
    }

    private fun activateCue(before: PickerModel, after: PickerModel, effect: Effect?): String = when {
        effect is Effect.Launch -> "launch"
        before.music.enabled != after.music.enabled || before.addNewToHome != after.addNewToHome ||
            before.recentOnHome != after.recentOnHome || before.artwork != after.artwork ||
            effect is Effect.FolderOnHome -> "toggle"
        opened(before, after) -> "open"
        else -> "activate"
    }

    /** A menu, a dialog, a page or the connection form came up. */
    private fun opened(before: PickerModel, after: PickerModel): Boolean =
        (before.panel == null && after.panel != null) || (before.dialog == null && after.dialog != null) ||
            (before.settings == null && after.settings != null) || (before.playActivity == null && after.playActivity != null) ||
            (before.gameAbout == null && after.gameAbout != null) || (!before.connectOpen && after.connectOpen)

    /** One of them went away. */
    private fun closed(before: PickerModel, after: PickerModel): Boolean = opened(after, before)

    // initial() merges the board before the later state fields and the app's shell binding exist.
    init { saveHealthReady = true }
}

/** How a finished sync reads on its tile. Unchanged with a note is a sync that could not run. */
internal fun syncMark(result: SyncResult): SyncMark = when (result.outcome) {
    SyncOutcome.KeptBoth -> SyncMark.KeptBoth
    SyncOutcome.Queued -> SyncMark.Later
    SyncOutcome.Unchanged -> if (result.note == null) SyncMark.Synced else SyncMark.NotSynced
    else -> SyncMark.Synced
}

/** Holds that live on Play activity's page rather than on a menu row. */
private val pageHolds = setOf(Row.RemoveSession, Row.MovePlay)

/** A RomM address as its page names it: no scheme, no trailing slash. */
internal fun rommHostLabel(origin: String?): String? = origin?.substringAfter("://")?.trimEnd('/')?.ifBlank { null }

/**
 * True when Settings › Emulators' rows for [setting] all read as syncing: a folder set (or the hosted
 * one in use), the player's own save state syncing where it has one, no setup left, and no incident.
 * An emulator's tile says Foldcade syncs its saves only then, so it never contradicts that page.
 */
internal fun emulatorSavesSync(setting: app.foldcade.language.PlayerSaveSetting): Boolean = setting.incident == null &&
    setting.setupSteps == null && when {
        setting.hostedTitle != null -> setting.hostedInUse
        !setting.chosen -> false
        setting.playerId == PEANUTS_PLAYER -> setting.saveSyncing
        setting.saveSyncSteps != null -> false
        else -> true
    }
