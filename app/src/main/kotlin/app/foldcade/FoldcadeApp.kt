package app.foldcade

import app.foldcade.plugins.gbads.DsApp
import app.foldcade.plugins.gbads.DualScreenPlayer
import app.foldcade.plugins.swap2native.Swap2NativePlayer
import app.foldcade.plugins.emulators.M64PlusPlayer
import app.foldcade.plugins.emulators.FlycastPlayer
import android.os.Bundle
import android.app.Activity
import app.foldcade.language.AboutCopy
import app.foldcade.language.launchFixes
import app.foldcade.language.cheevosPackages
import app.foldcade.language.SettingFix
import app.foldcade.language.FixStatus
import app.foldcade.language.emulatorRelease
import app.foldcade.language.LaunchFixCopy
import app.foldcade.language.deviceHas
import app.foldcade.language.ArtChoices
import app.foldcade.language.ThemeFile
import app.foldcade.language.MusicTrack
import app.foldcade.language.ThemeProcessExit
import app.foldcade.language.ArtMatch
import app.foldcade.language.ArtKind
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.Settings
import android.util.Log
import android.view.Display
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import app.foldcade.language.fullPageOn
import app.foldcade.api.plugin.Credential
import app.foldcade.api.plugin.CredentialLookup
import app.foldcade.api.plugin.CredentialStore
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.GameActivity
import app.foldcade.api.plugin.HostedSaveFolder
import app.foldcade.api.plugin.LaunchFlag
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.api.plugin.Player
import app.foldcade.api.plugin.PlayerIntent
import app.foldcade.api.plugin.PluginException
import app.foldcade.api.plugin.SaveFolderHolder
import app.foldcade.api.plugin.SyncOutcome
import app.foldcade.language.EdenSetting
import app.foldcade.language.LaunchableApp
import app.foldcade.language.RetroArchSetting
import app.foldcade.plugins.recomp.PeanutsRecompPlayer
import app.foldcade.plugins.droiddeck.DroidDeckGame
import app.foldcade.plugins.droiddeck.DroidDeckLibrary
import app.foldcade.plugins.droiddeck.DroidDeckPlayer
import app.foldcade.plugins.droiddeck.droidDeckShortcutKey
import app.foldcade.plugins.gamenative.GameNativeLibrary
import app.foldcade.plugins.gamenative.GameNativePlayer
import app.foldcade.plugins.moonlight.MoonlightArt
import app.foldcade.plugins.moonlight.MoonlightLibrary
import app.foldcade.plugins.moonlight.isMoonlightPosterUri
import app.foldcade.plugins.moonlight.moonlightShortcutKey
import app.foldcade.credentials.AndroidCredentialStore
import app.foldcade.host.PluginHost
import app.foldcade.plugins.retroarch.PACKAGES as RETROARCH_PACKAGES
import app.foldcade.plugins.retroarch.RetroArchPlayer
import app.foldcade.language.dolphinCustomCard
import app.foldcade.plugins.romm.CachePathContentUri
import app.foldcade.plugins.romm.RomFolderDocuments
import app.foldcade.plugins.romm.ROMM_MEDIA_PATH
import app.foldcade.plugins.romm.ROMM_ORIGIN_KEY
import app.foldcade.plugins.romm.RommArtwork
import app.foldcade.plugins.eden.ALL_EDEN_PACKAGES
import app.foldcade.plugins.duckstation.DuckStationPlayer
import app.foldcade.plugins.eden.EdenPlayer
import app.foldcade.plugins.hokkaido.HokkaidoPlayer
import app.foldcade.plugins.romm.RommCoverArt
import app.foldcade.plugins.romm.RommFirmware
import app.foldcade.plugins.romm.RommPlugins
import app.foldcade.romm.FirmwareSummary
import app.foldcade.romm.RomProgress
import app.foldcade.plugins.romm.SaveBytes
import app.foldcade.artwork.ART_HOSTS
import app.foldcade.artwork.ArtBytes
import app.foldcade.artwork.ArtFinder
import app.foldcade.artwork.ArtIndex
import app.foldcade.artwork.LibretroThumbnails
import app.foldcade.artwork.PublicArtHttp
import app.foldcade.artwork.SteamGridDb
import app.foldcade.artwork.SteamStoreArt
import app.foldcade.net.PublicHttps
import coil3.ImageLoader
import coil3.request.allowHardware
import coil3.toBitmap
import android.service.notification.NotificationListenerService
import app.foldcade.language.homeGameId
import app.foldcade.language.FoldNotice
import app.foldcade.language.orderedNotices
import app.foldcade.language.brightnessLevel
import app.foldcade.language.BackgroundMotion
import app.foldcade.language.Motion
import app.foldcade.language.Copy
import app.foldcade.language.StorageCopy
import app.foldcade.plugins.romm.removeRommStorageDownload
import app.foldcade.language.EmptyGrid
import app.foldcade.language.RomFolderOffer
import app.foldcade.language.GridKind
import app.foldcade.language.LibraryFolder
import app.foldcade.language.SignedInBackend
import app.foldcade.language.builtInTheme
import app.foldcade.localfolder.LocalFolderBackend
import app.foldcade.localfolder.LocalRemoval
import app.foldcade.localfolder.localRemovalHoldingName
import app.foldcade.localfolder.LocalMediaProvider
import app.foldcade.localfolder.LocalMediaIndex
import app.foldcade.localfolder.buildLocalMediaIndex
import app.foldcade.localfolder.SteamShortcut
import app.foldcade.language.FALLBACK_THEME_ID
import app.foldcade.music.HomeMusic
import app.foldcade.ui.FoldPaint
import java.io.File
import java.io.InputStream
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.lang.ref.WeakReference
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class FoldcadeApp : Application() {
    internal val apkPluginBrokerReady = CompletableDeferred<Unit>()
    internal val apkPluginLaunchTokens = ApkPluginLaunchTokens()
    lateinit var store: SessionStore
        private set

    internal val setupBackups by lazy { SetupBackups(filesDir, getSharedPreferences("foldcade", MODE_PRIVATE)) }
    internal val backupWork = ObservableMutex()
    internal var pendingSetupRestore: app.foldcade.host.backup.SetupBackup? = null
    internal var pendingSetupAction = app.foldcade.language.RestoreAction.Restore
    internal var restoreNoticeShown = false

    /** Includes Home's initial health, protection and receipt pass. */
    internal suspend fun awaitPlugins() = pluginsReady.await()

    internal fun startSaveRecovery(recover: suspend () -> Unit) = savePreparation.startRecovery(scope, recover)

    internal val startupRecoveryDone: Boolean get() = savePreparation.recoveryDone

    /** Storage can verify download ownership before the save preparation finishes. */
    internal suspend fun awaitStorageRomm() = launchReady.await()

    /** Match local copies once RomM's saved catalog has joined Home's games. */
    internal suspend fun awaitStorageRommCatalog() = savePreparation.awaitStorage()

    internal suspend fun awaitSavePreparation() = savePreparation.await()

    /** Local rows need the published folder catalog and its file sets. */
    internal suspend fun awaitStorageFolders() {
        startupFoldersScheduled.await()
        folderRefreshes.awaitReport()
    }

    /** The grid can publish before this; every player launch still waits for save preparation. */
    internal val savePreparationReady: Boolean get() = savePreparation.ready

    /** One save flow at a time: a launch's placement, or a return's read-back. */
    internal val saveFlow = ObservableMutex()
    private val protectionSweep = SaveProtectionSweep(saveFlow)

    /** A Home save pass is running, though it lets launches through between probes. Updates wait for it as for the save flow. */
    internal val saveSweepRunning: Boolean get() = protectionSweep.running

    /**
     * Save deletes waiting out their undo window, by Saves page and save. App-wide, as both screens'
     * activities dispatch the page's keys: Undo from either one cancels the delete the other started.
     * Read and written on the main thread only.
     */
    internal val pendingSaveDeletes = mutableMapOf<Pair<app.foldcade.language.SavePickerTarget, String>, kotlinx.coroutines.Job>()

    /** Saves page openings where the cleanup rule may no longer run by itself: it ran, or the player confirmed a run there. App-wide like the page. */
    internal val saveCleanupOpenings = app.foldcade.language.SaveCleanupOpenings()
    internal var savePickerSerial = 0L
    internal var savePickerRequest: SavePickerRequest? = null

    /** A return's save notice, held until the library says how its sync ended. Main thread only. */
    private val returnNotices = ReturnSyncNotices()
    private val saveSetupNotices = SaveSetupNotices()
    private val waitingSaveNotices = WaitingSaveNotices()
    private val unsyncedSaveKeys = mutableMapOf<String, Set<String>>()
    private val saveHealthReads = mutableMapOf<String, Job>()
    private val noticeHandler by lazy { Handler(Looper.getMainLooper()) }

    /** A hand-back of [game] is about to go to [libraryId], whose sync may report before it returns. Main thread only. */
    internal fun expectSaveReturn(libraryId: String, game: Game) = returnNotices.handingBack(libraryId, game)

    /** The hand-back [expectSaveReturn] announced failed. One it held back may be due now. Main thread only. */
    internal fun dropSaveReturn(libraryId: String, game: Game) {
        returnNotices.dropped(libraryId, game)
        returnNotices.expire(System.currentTimeMillis()).forEach(::postNotice)
    }

    /**
     * Posts the notice for a hand-back of [game] that returned [outcome], or holds it
     * for the sync the library finishes in the background. Main thread only.
     */
    internal fun noteSaveReturn(libraryId: String, game: Game, outcome: SyncOutcome) {
        val now = System.currentTimeMillis()
        returnNotices.returned(libraryId, game, outcome, now)?.let(::postNotice) ?: noticeHandler.postDelayed(
            { returnNotices.expire(System.currentTimeMillis()).forEach(::postNotice) },
            RETURN_SYNC_PATIENCE_MS,
        )
    }

    /** First-time configuration, read and changed only on IO. */
    internal val thorPresets: AndroidThorPresets by lazy { AndroidThorPresets(this) }

    /** Moves library saves in and out; replaced files are kept in `save-backups`. */
    internal val playerSaves: PlayerSaves by lazy {
        val documents = AndroidSaveDocuments(contentResolver)
        val folders = AndroidSaveFolderFinder(this)
        PlayerSaves(
            documents,
            store,
            filesDir.toPath().resolve("save-backups"),
            filesDir.toPath().resolve("save-handover"),
            bridge = SaveBridge(ProviderTransport(this), ::holdsSaveBridge),
            dsSpot = ::dsSpot,
            dsIdle = ::checkDsIdle,
            m64Name = ::m64Name,
            m64Route = { pkg ->
                m64Player(pkg)?.let { m64Location(it, pkg) }?.let { location -> authorizedSavePlugin()?.let { location to it } }
            },
            edenGrant = { id -> edenExternalGrant(id, folders.grants(emptyList())) },
            edenReadsAllowed = ::edenSaveReadsAllowed,
            sharedStorageAuthority = packageName + SharedStorageProvider.AUTHORITY_SUFFIX,
            storageRestorePending = store::storageSaveRestorePending,
            edenRoot = { playerSaveFolder(EdenPlayer()) },
            peanutsInstall = { verifiedPeanuts()?.firstInstallTime },
        ) { uri -> ContentGameFile(contentResolver, uri) }
    }

    /** Launch-only firmware state; source versions avoid repeated BIOS reads and ZIP copies. */
    internal val playerFirmware: PlayerFirmware by lazy { PlayerFirmware(this, playerSaves) { store.playerFirmwareFolder("retroarch") } }

    /**
     * Host-owned secrets. Plugins do not open this store.
     * RomM reads its token through [rommTokenSource], which looks up this
     * same instance. There is no second token file.
     */
    lateinit var credentials: CredentialStore
        private set

    lateinit var music: HomeMusic
        private set
    lateinit var shell: ShellController
        private set
    lateinit var plugins: PluginHost
        private set
    var themePacks: List<PackagedTheme> = emptyList()
        private set
    var packaged: PackagedTheme? = null
        private set

    /** The packs in files/themes, and the trials that keep a crashing one from staying. */
    internal val themeInstalls: ThemeInstalls by lazy { ThemeInstalls(filesDir) }
    private var themeTrialClock: Job? = null
    private val themeTrialScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    /** When Home's shown time was last counted towards the trials. Main thread. */
    private var themeTrialMark = 0L
    private var bundledThemeIds: Set<String> = setOf(FALLBACK_THEME_ID)

    /**
     * Installs a downloaded pack, on trial from the next start. This is the theme updater's way in;
     * call it off the main thread.
     */
    internal fun installTheme(input: InputStream): ThemeInstallResult {
        updateThemeBusy = true
        try {
            return themeInstalls.install(input, bundledThemeIds) { zip ->
                // A pack that extends one already installed is checked over that one, as it will load.
                val parent = zip.file.extends?.let { id -> themePacks.firstOrNull { it.resources.id == id } }
                themeInstallable(zip, (parent ?: packaged)?.resources)
            }.also { if (it is ThemeInstallResult.Installed) themesChanged = true }
        } finally { updateThemeBusy = false }
    }

    /** Takes an installed pack out for the next start. False for a pack Foldcade ships. */
    internal fun removeTheme(pack: PackagedTheme): Boolean {
        val archive = pack.archive ?: return false
        return themeInstalls.remove(archive).also { if (it) themesChanged = true }
    }

    /** A pack was installed or taken out since this process started; a restart shows it. */
    var themesChanged by mutableStateOf(false)
        private set

    /**
     * The Settings activity until it is destroyed, so Open an app can finish it even
     * while Android covers it. Only a resumed activity takes companion keys. Snapshot state,
     * so the companion beside it takes its title and hints once it starts.
     */
    internal var settingsPageActivity: app.foldcade.language.PanelKeyActivity? by mutableStateOf(null)
    /** The staged install an update ready notice asked for while Android's install switch was off. Main thread. */
    internal var installAfterAccess: String? = null

    /** Mark the page before Home stops, so its Settings parent never moves to the other screen. */
    internal fun noteSettingsPage(activity: android.app.Activity) {
        val panel = Displays(this).panelFor(activity, store.session.defaultDisplayIsTop) ?: return
        store.place(panel, ExternalApp("foldcade:settings-page", foldcadePage = true))
    }

    internal fun settingsPageCovered(activity: android.app.Activity) {
        // onStop means another activity may cover the page without Home resuming:
        // https://developer.android.com/guide/components/activities/activity-lifecycle#onstop
        if (settingsPageActivity !== activity) return
        Displays(this).panelFor(activity, store.session.defaultDisplayIsTop)?.let { panel ->
            store.update { it.settingsPageCovered(panel) }
        }
    }

    /** The other app in front of a screen, for the command center beside it. */
    val frontApps by lazy { FrontApps(UsageAccess(this), packageName) }

    private val themeTurn = java.util.concurrent.atomic.AtomicInteger()

    /**
     * The theme the shell has chosen, with its sounds loaded and its loop written for the player.
     * Only the latest choice reaches [then], so a slow write cannot put an older loop back.
     */
    private fun themeChosen(index: Int, then: (MusicTrack?) -> Unit) {
        val pack = themePacks.getOrNull(index - 1)
        val turn = themeTurn.incrementAndGet()
        scope.launch {
            pack?.sounds?.warm()
            val track = pack?.prepareMusic()
            if (turn == themeTurn.get()) then(track)
        }
    }

    /** Public art hosts over HTTPS only. RomM has its own client. */
    private val publicArt: PublicHttps by lazy { PublicHttps(ART_HOSTS) }

    /** The user's SteamGridDB key, read from the credential store at start. Null when none is saved. */
    @Volatile
    var steamGridDbKey: String? = null

    private val rommCoverArt by lazy { RommCoverArt(publicArt::allows) { RommPlugins.wiring } }

    val steamGridDb by lazy { SteamGridDb(PublicArtHttp(publicArt)) { steamGridDbKey } }
    private val artChoiceFile by lazy { File(filesDir, "art/choices.json") }
    var artChoices by mutableStateOf(ArtChoices())
        private set
    var artRevision by mutableStateOf(0)
        private set

    fun chooseArt(id: String, kind: ArtKind, url: String?) {
        saveArtChoices(artChoices.set(id, kind, url))
    }

    fun chooseArtMatch(id: String, match: ArtMatch) {
        saveArtChoices(artChoices.setMatch(id, match))
    }

    private fun saveArtChoices(next: ArtChoices) {
        artChoiceFile.parentFile?.mkdirs()
        val temp = File(artChoiceFile.parentFile, "choices.tmp")
        temp.writeText(next.encode())
        check(temp.renameTo(artChoiceFile))
        artChoices = next
        artRevision++
    }

    /**
     * Art from Steam's CDN for Steam games, then libretro's
     * thumbnails for ROMs, then the connected RomM server's cover search,
     * then SteamGridDB when a key is saved. Results and
     * misses are kept in filesDir, listings and images in cacheDir. Nothing is
     * sent while the Game art setting is off.
     */
    val art: ArtFinder by lazy {
        val http = PublicArtHttp(publicArt)
        val sources = listOf(
            SteamStoreArt(http),
            lockedStorageArt(LibretroThumbnails(http, File(cacheDir, "art/libretro"))),
            rommCoverArt,
            steamGridDb,
        )
        ArtFinder({ sources }, ArtIndex(File(filesDir, "art/index.tsv"))) { shell.model.artwork }
    }

    private fun lockedStorageArt(source: app.foldcade.artwork.ArtSource) = object : app.foldcade.artwork.ArtSource by source {
        override suspend fun find(query: app.foldcade.artwork.ArtQuery) = storageArtWork.read { source.find(query) }
        override suspend fun scene(query: app.foldcade.artwork.ArtQuery) = storageArtWork.read { source.scene(query) }
    }

    private val artBytes: ArtBytes by lazy { ArtBytes(File(cacheDir, "art/images"), PublicArtHttp(publicArt)) }

    /** Whether SteamGridDB accepts [key]. Null when it cannot be reached. */
    suspend fun checkSteamGridDbKey(key: String): Boolean? = SteamGridDb.accepts(PublicArtHttp(publicArt), key)

    /** Cover addresses: the metadata providers first, then the public sources. */
    val covers: CoverArt by lazy { CoverArt(plugins, art) { artChoices } }

    /** Facts for library records. Phase B observes these with rememberGameDetails. */
    val gameInfo: GameInfo by lazy { GameInfo(plugins) }

    var infoRevision by mutableStateOf(0)
        private set

    private val localMedia: LocalMediaProvider?
        get() = plugins.metadata(LocalMediaProvider.ID) as? LocalMediaProvider

    /** Decodes and caches covers. Public art loads through :net, RomM's through its own client. */
    val images: ImageLoader by lazy {
        val romm = RommArtwork { RommPlugins.wiring }
        ImageLoader.Builder(this)
            .components {
                add(
                    CoverFetcher.Factory { uri ->
                        storageArtWork.read {
                            when {
                                isMoonlightPosterUri(uri) -> readMoonlightPoster(this@FoldcadeApp, uri)
                                moonlightStreams.isHostArt(uri) -> readHostArt(uri)
                                uri.startsWith("content://") -> readLibraryArtwork(contentResolver, uri,
                                    libraryTrees(), localMedia?.index()?.artworkUris.orEmpty())
                                !publicArt.allows(uri) -> romm.load(uri)
                                shell.model.artwork -> artBytes.load(uri)
                                else -> null
                            }
                        }
                    },
                    CoverImage::class,
                )
                add(CoverKeyer, CoverImage::class)
            }
            .build()
    }

    /** Local play history. Not a plugin API. */
    lateinit var plays: PlaySessions
        private set

    /**
     * What each move on a game's Play activity did, by the game it came from and the game it
     * went to, so A puts it back while the page is open. Cleared when a game's page opens.
     */
    private val playMoves = HashMap<Pair<String, String>, List<app.foldcade.host.play.PlayMove>>()

    /** Tiles whose cover was kept in this process, so a page drawing them again does not keep them again. */
    private val keptPlayArt = java.util.Collections.synchronizedSet(HashSet<String>())

    /**
     * Moves every finished session of [from] onto [to], from a game's Play activity. False
     * when nothing could move, as when [from]'s only play is still running.
     */
    fun movePlay(from: String, to: String): Boolean {
        val moves = plays.move(from, to)
        if (moves.isEmpty()) {
            playMoves.remove(from to to)
            return false
        }
        playMoves[from to to] = moves
        // The game it went to may never have been played: its name now has history to read.
        shell.playTitle(to)?.let { plays.rememberName(shell.tileOf(to), it) }
        return true
    }

    /**
     * Puts back the last [movePlay] of [from] onto [to]. [to] may have folded into another tile
     * since, while its page stayed open, so the move is found by the tile it went to now.
     */
    fun undoPlayMove(from: String, to: String) {
        val tile = shell.tileOf(to)
        val key = playMoves.keys.firstOrNull { it.first == from && (it.second == to || shell.tileOf(it.second) == tile) } ?: return
        playMoves.remove(key)?.let(plays::undo)
    }

    /** A game's page opened: Undo is for this visit's moves, so nothing from an earlier one is left to put back. */
    fun startPlayVisit() = playMoves.clear()

    /** A tile's play time for its Y menu, read once per change to the log: menus ask on every publish. */
    private fun playTimeOf(tileId: String): Long {
        val catalog = shell.catalogNow()
        if (playTimeStamp != plays.stamp || playTimeCatalog !== catalog) {
            playTimeStamp = plays.stamp
            playTimeCatalog = catalog
            playTimes.clear()
            playFound.clear()
        }
        // A copy folding into the tile changes its total without a new session, so its ids are the key too.
        return playTimes.getOrPut(tileId to shell.historyIds(tileId)) { plays.shown(tileId).activeMillis }
    }

    private var playTimeStamp = -1
    private var playTimeCatalog: List<Any>? = null
    private val playTimes = HashMap<Pair<String, Set<String>>, Long>()

    /**
     * The other games a game's page can take play from, likeliest first: each tile with play
     * but [tileId] and its copies, by [app.foldcade.language.playSourceOrder].
     */
    fun playSources(tileId: String): List<String> {
        val (title, sources) = sourcesFor(tileId)
        return app.foldcade.language.playSourceOrder(title, sources).map { it.id }
    }

    /** [tileId]'s name, and every other tile with play as a source for its page. */
    private fun sourcesFor(tileId: String): Pair<String, List<app.foldcade.language.PlaySource>> {
        val own = shell.historyIds(tileId) + shell.tileOf(tileId)
        val title = shell.playTitle(tileId) ?: plays.name(tileId).orEmpty()
        val sources = plays.played().values
            .filter { it.gameId !in own && it.activeMillis > 0L }
            .map { totals ->
                val current = shell.playTitle(totals.gameId)
                app.foldcade.language.PlaySource(
                    id = totals.gameId,
                    name = playName(totals.gameId, current, plays.name(totals.gameId)),
                    gone = shell.libraryTitle(totals.gameId) == null,
                    activeMillis = totals.activeMillis,
                )
            }
        return title to sources
    }

    /** For a game's Play time row: the time a gone game of its name left, read once per change to the log. */
    private fun playFoundFor(tileId: String): Long? {
        // Its time is read first, which starts both caches over after a change to the log.
        playTimeOf(tileId)
        // A scan can take a game away, or bring one back, without a change to the log.
        val catalog = shell.catalogNow()
        if (catalog !== playFoundCatalog) {
            playFoundCatalog = catalog
            playFound.clear()
        }
        val key = tileId to shell.historyIds(tileId)
        // Most games have nothing found, so null is kept too rather than looked for again.
        if (key in playFound) return playFound[key]
        val (title, sources) = sourcesFor(tileId)
        return app.foldcade.language.foundSource(title, sources)?.activeMillis.also { playFound[key] = it }
    }

    private val playFound = HashMap<Pair<String, Set<String>>, Long?>()
    private var playFoundCatalog: List<Any>? = null

    /**
     * Keeps [tileId]'s cover beside its play, from [uri] when the caller has drawn it, else
     * from wherever the grid finds its art. A game's cover is kept once a process unless a
     * session starts, which keeps it again, so new art is what history shows.
     */
    /** The last histories read, everything played and the game on screen, kept until play or the catalog changes. */
    private val playHistories = LinkedHashMap<String?, Pair<List<Any>, app.foldcade.language.PlayHistory>>()

    /**
     * Play activity's history of [game], or of everything played: read once per change of the
     * play log or of how copies fold into tiles, so a held D-pad never reads the log again.
     */
    fun playHistory(id: String?): app.foldcade.language.PlayHistory {
        // Spans are kept under the tile a game shows as now, so a copy's old id reads its tile's history.
        val game = id?.let(shell::tileOf)
        val zone = java.time.ZoneId.systemDefault()
        // The fold's own count moves with the aliases, before the model that shows them is published.
        val key = listOf(plays.stamp, shell.model.shelfEpoch, shell.foldGeneration, zone)
        playHistories[game]?.takeIf { it.first == key }?.let { return it.second }
        val spans = plays.spans().let { all -> if (game == null) all else all.filter { it.gameId == game } }
        val history = app.foldcade.language.PlayHistory(spans, zone)
        playHistories.remove(game)
        playHistories[game] = key to history
        // Everything played, and the one or two games last looked at.
        while (playHistories.size > PLAY_HISTORIES) playHistories.remove(playHistories.keys.first { it != null })
        return history
    }

    /** Today's date here, as Play activity counts days. */
    fun playToday(): java.time.LocalDate = java.time.LocalDate.now(java.time.ZoneId.systemDefault())

    fun keepPlayArt(tileId: String, uri: String? = null, again: Boolean = false) {
        if (!again && tileId in keptPlayArt) return
        // Marked while it runs, so a page drawing the cover again waits; kept only once written.
        keptPlayArt += tileId
        themeTrialScope.launch {
            var kept = false
            try {
                kept = keepPlayArtNow(tileId, uri)
            } finally {
                if (!kept) keptPlayArt -= tileId
            }
        }
    }

    /** [keepPlayArt]'s work, on the main thread until the image loads. True once the cover is written. */
    private suspend fun keepPlayArtNow(tileId: String, uri: String?): Boolean {
        val game = shell.findGame(tileId).takeIf { !it.emptyShelfHint && it.id.isNotEmpty() } ?: return false
        val record = shell.artRecord(game)
        val query = shell.artQuery(game)
        val source = uri ?: (covers.cached(record, query) ?: if (record != null || query != null) covers.fetch(record, query) else null)
            ?.let { it.square ?: it.cover } ?: return false
        return withContext(Dispatchers.IO) {
            try {
                val request = coil3.request.ImageRequest.Builder(this@FoldcadeApp)
                    .data(CoverImage(source))
                    .size(PLAY_ART_PX)
                    .allowHardware(false)
                    .build()
                val image = (images.execute(request) as? coil3.request.SuccessResult)?.image ?: return@withContext false
                plays.art.keep(tileId, image.toBitmap())
                true
            } catch (cancelled: kotlin.coroutines.cancellation.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("FoldcadePlay", "Cover not kept", error)
                false
            }
        }
    }

    /** Both screens' brightness, for the R1 slider. */
    lateinit var brightness: ScreenBrightness
        private set

    /** The external player session opened by the host launch path. */
    val externalPlay = ExternalPlay()

    /** Games left open in their players behind Home. Their tiles read Paused, and A brings them back. */
    internal val runningGames = RunningGames().also { games ->
        games.onChange = { ids -> if (::shell.isInitialized) { shell.running = ids; shell.noteRunningChanged(); componentUpdates.reevaluate(); resumeSaveRepairs() } }
    }

    /** Fresh returns' read-backs by record key, while a Resume of the same session may still call them off. Either Home can. */
    internal val returnReadBacks = java.util.concurrent.ConcurrentHashMap<String, ReturnReadBack>()

    /** A library launch held while its player's save folder is asked for. It outlives a recreated Home, as the ask does. */
    internal var pendingSaveAsk: PendingBackendLaunch? = null

    /** The player the hosted-saves ask is about, and the library launch waiting on it, if any. Kept here as the ask is, for either Home to answer. */
    internal var hostedAsk: HostedAsk? = null

    internal val recompPlacement by lazy { RecompRomPlacement(this) }

    internal var edenCloseAsk: Pair<String, kotlinx.coroutines.CompletableDeferred<Boolean>>? = null

    /** Either Home can answer a setup prompt while launch waits. */
    internal var launchAsk: Pair<String, kotlinx.coroutines.CompletableDeferred<app.foldcade.language.DialogButton>>? = null

    /** The tile Restart asked about, until its dialog closes. The app keeps it, as it keeps the dialog, for either Home to answer. */
    internal var restartAsk: RunningGame? = null

    /** The exact run and companion list the Close confirmation named. */
    internal var closeGameAsk: RunningGame? = null
    /** The latest return's deferred save conflicts coming back. Every Home's shader offer waits for it: a conflict comes first. */
    internal var conflictReopen: Job? = null

    private var bananaShadersCheckedAt = 0L

    /**
     * Games whose shaders Banana Native built as they played are asked again, at most every 30 s, when Home comes
     * back: a build the player started in Banana Native drops the game's Shaders row once it is done.
     */
    internal fun refreshBananaShaders() {
        val tiles = store.bananaShaderTiles()
        val now = android.os.SystemClock.elapsedRealtime()
        if (tiles.isEmpty() || now - bananaShadersCheckedAt < 30_000L && bananaShadersCheckedAt != 0L) return
        if (shell.model.device?.has(app.foldcade.language.DeviceCapability.Shaders) != true) return
        bananaShadersCheckedAt = now
        scope.launch {
            var changed = false
            for ((tile, title) in tiles) {
                val state = deviceControl.shaders(title) ?: continue
                if (state == app.foldcade.language.BananaShaderState.Partial) continue
                withContext(Dispatchers.Main.immediate) {
                    if (store.bananaShaderTitle(tile) == title) store.setBananaShaders(tile, null)
                }
                changed = true
            }
            if (changed) withContext(Dispatchers.Main.immediate) { shell.bananaShadersChanged() }
        }
    }
    internal val closingPlayers = mutableSetOf<String>()

    private fun m64Player(name: String) = plugins.playerIds().asSequence().mapNotNull(plugins::player)
        .filterIsInstance<M64PlusPlayer>().firstOrNull { name in it.packageNames }

    internal fun canClearTask(name: String) = canClearPlayerTask(name, m64Player(name))

    // The player may have switched storage since launch, before Home's discovery finishes.
    internal suspend fun refreshStopPolicy(name: String) {
        m64Player(name)?.let { bindM64(it) }
    }

    internal fun canCloseGame(tileId: String): Boolean = runningOn(tileId)?.let {
        it.packageName !in closingPlayers && ((deviceControl.apps && it.deviceClosable()) ||
            (it.canResume && canClearTask(it.packageName) && packageManager.getLaunchIntentForPackage(it.packageName) != null))
    } == true

    internal fun moveGameTarget(tileId: String): Panel? {
        val game = runningOn(tileId) ?: return null
        // A launcher aimed at the other display can create a menu task there.
        // A reusable start alone does not promise a move; the player must opt in.
        if (game.packageName in closingPlayers || game.resumeStart == null) return null
        val saveAwaitsLoad = game.saveFolderKey?.let(store::saveAwaitsLoad) == true
        val target = game.moveTarget(store.session, saveAwaitsLoad) ?: return null
        val activity = game.activity ?: return null
        val changes = try {
            packageManager.getActivityInfo(android.content.ComponentName(game.packageName, activity), 0).configChanges
        } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
            return null
        }
        if (!handlesPanelSizeChange(changes)) return null
        val assignment = Displays(this).assignment(store.session.defaultDisplayIsTop)
        if (target == Panel.Bottom && assignment.bottomDisplayId == null) return null
        return target
    }

    /** The running game on tile [tileId], under whichever id its tile has now. */
    internal fun runningOn(tileId: String): RunningGame? = runningGames.forTile(tileId, shell::tileOf)

    /** The display whose Home last came back through the Home button, until its resume reads it. */
    internal var homeRecalledOn: Int? = null

    /** Looks for the open player's process exit while Home stays behind it. */
    private var playerExitWatch: Job? = null

    /** The quiet screen beside a single-screen app, and how bright it is. */
    lateinit var commandCenter: CommandCenter
        private set
    private val homes = mutableMapOf<Int, WeakReference<FoldcadeHomeActivity>>()
    /** A stopped emulator can recreate its window again. Ownership still gates each showing. */
    internal var panelRecoveryRequested = false
        private set

    internal fun requestPanelRecovery(reclaim: Boolean = true) {
        panelRecoveryRequested = true
        refreshHomeRecovery(reclaim)
    }

    private fun refreshHomeRecovery(reclaim: Boolean = false) {
        homes.values.toList().forEach { it.get()?.refreshRecoveryWindow(reclaim) }
    }

    internal fun homeOnDisplay(displayId: Int): FoldcadeHomeActivity? = homes[displayId]?.get()?.takeUnless { it.isDestroyed || it.isFinishing }

    internal fun companionAlive(displayId: Int): Boolean = homes[displayId]?.get()?.let {
        !it.isDestroyed && !it.isFinishing
    } == true

    /** Android may replace an explicit task with its Home task. Keep one Foldcade surface per display. */
    internal fun homeCreated(activity: FoldcadeHomeActivity) {
        val displayId = activity.display?.displayId ?: return
        val previous = homes.put(displayId, WeakReference(activity))?.get()
        if (activity is CompanionHomeActivity) companionLaunch.arrived()
        if (previous != null && previous !== activity && !previous.isDestroyed) previous.finishAndRemoveTask()
    }

    internal fun homeDestroyed(activity: FoldcadeHomeActivity) {
        val displayId = activity.display?.displayId ?: return
        if (homes[displayId]?.get() === activity) homes.remove(displayId)
    }

    /**
     * The screen that started a download is gone. Ask a Home that is still up
     * to show a save conflict that download left behind.
     */
    /** The Home still up, the resumed one first: a Saves page reopen goes there, not to whichever Home registered last. */
    internal fun liveHome(): FoldcadeHomeActivity? = homes.values.mapNotNull { it.get() }.filterNot { it.isDestroyed || it.isFinishing }
        .sortedByDescending { it.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }.firstOrNull()

    internal fun refreshSaveConflictOnSurvivor() {
        val snapshot = homes.mapNotNull { (displayId, ref) ->
            val activity = ref.get() ?: return@mapNotNull null
            SaveConflictHome(
                displayId,
                destroyed = activity.isDestroyed,
                resumed = activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED),
            )
        }
        val displayId = saveConflictSurvivor(starterAlive = false, snapshot) ?: return
        homes[displayId]?.get()?.refreshSaveConflict()
    }

    /** A start for the other screen is on its way, so a second resume does not start another. */
    internal val companionLaunch = CompanionLaunch()

    /** True only for the process that first recorded a launch. Calibration waits for the next one. */
    var buttonPromptFirstSession: Boolean = false
        private set

    /**
     * Where the grid has slid to. Both screens' scenes follow it, so the top slides with
     * the bottom's grid as the 3DS's top screen does.
     */
    internal val backdropCamera = app.foldcade.ui.BackdropCamera()

    /** A launching game's art, growing over both screens while the game opens. */
    internal val launchBlooms = LaunchBlooms()

    /** Set before composition when a debug capture freezes the island morph. */
    var islandHold by mutableStateOf<IslandHold?>(null)

    /**
     * Sign-in and credential work. Keystore seal and open run here, on
     * [Dispatchers.IO], not on the main thread. Compose updates hop back to main.
     */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** Both displays cancel the same pending launch, including its network transfer. */
    internal val storageHub by lazy { StorageHub(this) }
    internal val storageArtWork = StorageArtWork()

    internal fun storageRommRoots(): List<Path> =
        listOfNotNull(rommPrivateRoot(), rommSharedRoot()).flatMap { directories(it.resolve("servers")) }

    internal fun storageArtRoots(): List<Path> =
        listOf(File(cacheDir, "art").toPath(), File(cacheDir, "moonlight/art").toPath()) +
            directories(rommPrivateRoot().resolve("servers")).map { it.resolve("artwork") }

    internal fun storageCoreRoot(): Path? = externalMediaDirs.firstOrNull()?.toPath()?.resolve("retroarch-cores")

    /** Both the tile's Remove download and Storage reserve the copy before changing disk. */
    internal suspend fun removeDownloadCopy(
        game: Game,
        checked: app.foldcade.plugins.romm.RommStorageDownload? = null,
    ): DownloadRemoval {
        val libraryId = game.backendId
        val id = homeGameId(libraryId, game.remoteKey)
        val busy = withContext(Dispatchers.Main.immediate) {
            val denied = shell.storageGameLock(id)
            when {
                denied != null -> denied
                launchWork.active || launchWork.waitingToLight -> app.foldcade.language.StorageStatus.InUse
                !shell.beginRemove(libraryId, game.remoteKey) -> app.foldcade.language.StorageStatus.InUse
                else -> null
            }
        }
        if (busy != null) return DownloadRemoval.Refused(busy)
        var removed = false
        return try {
            if (checked == null) plugins.removeLocal(libraryId, game)
            else {
                val library = plugins.library(libraryId) ?: return DownloadRemoval.Refused()
                library.removeRommStorageDownload(checked)
            }
            removed = true
            DownloadRemoval.Removed
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            DownloadRemoval.Refused()
        } finally {
            withContext(NonCancellable + Dispatchers.Main.immediate) {
                if (removed) shell.noteOffDevice(libraryId, game.remoteKey)
                shell.endRemove(libraryId, game.remoteKey)
            }
        }
    }

    internal suspend fun removeStorageLocal(
        backend: LocalFolderBackend, game: Game, keys: List<String>, expected: List<StorageDocument>,
    ): StorageRemoval = folderRead.withLock {
        val id = homeGameId(game.backendId, game.remoteKey)
        val reserved = withContext(Dispatchers.Main.immediate) {
            !launchWork.active && !launchWork.waitingToLight && shell.storageGameLock(id) == null &&
                shell.beginRemove(game.backendId, game.remoteKey)
        }
        if (!reserved) return@withLock StorageRemoval.Refused(StorageCopy.inUse)
        try {
            val files = StorageFiles(this)
            val documents = expected.associateBy { it.uri }
            val operation = java.util.UUID.randomUUID()
            // What the record names: each file's folder and exact holding name, known before anything moves.
            val entries = documents.mapValues { (_, document) ->
                // Renaming keeps size and time; each hidden file's ready check proves they still match.
                files.place(document)?.let {
                    storageLeftoverEntry(it, localRemovalHoldingName(operation, document.name), document.size, document.modified)
                }
            }
            val result = backend.removeFiles(game, keys,
                canDelete = { key -> files.document(key)?.takeIf {
                    it.canDelete && (keys.size == 1 || files.canStage(it) && entries[key] != null)
                }?.let { it == documents[key] } == true },
                hold = { key -> files.holdLocalDocument(documents.getValue(key), operation) },
                commit = { localRemovals.write(operation.toString(), keys.map { entries.getValue(it)!! }) },
                delete = { key -> files.deleteDocument(documents.getValue(key)) })
            if (keys.size > 1) localRemovals.forget(operation.toString(), result.removed.mapNotNull { entries[it] })
            val bytes = result.removed.sumOf { documents.getValue(it).size ?: 0L }
            if (result.removed.size == keys.size) StorageRemoval.Removed(bytes)
            // A committed removal took the game out of the library even if files were left: they are Removal leftovers now.
            else if (result.leftovers == LocalRemoval.Leftovers.Cleanup) {
                StorageRemoval.Refused(StorageCopy.localRemovalLeftovers, bytes, leftFiles = keys.size - result.removed.size)
            } else StorageRemoval.Refused(if (result.leftovers == LocalRemoval.Leftovers.Rollback) StorageCopy.localRemovalRollbackFailed
                else StorageCopy.deleteFailed, bytes)
        } finally {
            withContext(NonCancellable + Dispatchers.Main.immediate) { shell.endRemove(game.backendId, game.remoteKey) }
        }
    }

    /** Which hidden files a removal left once it had committed. Written and changed only under the folder lock. */
    internal val localRemovals by lazy { LocalRemovalRecords(getSharedPreferences(LocalRemovalRecords.PREFS_NAME, MODE_PRIVATE)) }

    /** Storage changes hidden removal leftovers only under the folder lock, as a removal does. */
    internal suspend fun <T> withStorageFolders(block: suspend () -> T): T = folderRead.withLock { block() }

    internal suspend fun refreshStorageFolders() {
        withContext(Dispatchers.Main.immediate) { refreshFolderQuietly(force = true) }.join()
    }

    internal var appLaunchNote by mutableStateOf<Pair<Panel, String>?>(null)
        private set
    private var appLaunchNoteTimeout: Job? = null

    internal fun showAppLaunchNote(message: String, opensOn: Panel?): Boolean {
        val panel = store.session.appLaunchNotePanel(avoiding = opensOn) ?: return false
        appLaunchNote = panel to message
        appLaunchNoteTimeout?.cancel()
        appLaunchNoteTimeout = scope.launch(Dispatchers.Main.immediate) {
            kotlinx.coroutines.delay(5_000)
            appLaunchNote = null
        }
        return true
    }

    internal fun clearAppLaunchNote() {
        appLaunchNoteTimeout?.cancel()
        appLaunchNote = null
    }

    internal val launchWork = LaunchWork()

    /** What the launch under way is doing, for the hero and the picker's keys. */
    internal val launchProgress by lazy {
        val main = Handler(Looper.getMainLooper())
        LaunchProgress(
            post = { work -> if (Looper.myLooper() == Looper.getMainLooper()) work() else main.post(work) },
            postDelayed = { delay, work -> main.postDelayed(work, delay) },
            now = android.os.SystemClock::uptimeMillis,
        )
    }

    /** Battery, network, Bluetooth, and the clock. Both screens show the same reading. */
    val deviceStatus: DeviceStatusWatcher by lazy { DeviceStatusWatcher(this, scope) }

    private val apkPluginChanges = Mutex()
    private val apkPluginRefreshVersion = AtomicInteger()
    @Volatile private var installedApkPlugins: List<ApkPlugin> = emptyList()
    @Volatile private var apkPluginsLoaded = false
    internal val componentUpdates by lazy { ComponentUpdates(this) }
    internal var updateThemeBusy by mutableStateOf(false)
        private set
    internal val updateHomeShown: Boolean get() = homeShownNow

    internal val githubReleaseChecks by lazy {
        GitHubReleaseChecks(cacheDir = File(noBackupFilesDir, "github-release-checks"), scope = scope)
    }

    internal fun githubPauseTime(untilMillis: Long): String =
        formatGitHubPauseUntil(untilMillis, android.text.format.DateFormat.getTimeFormat(this))

    internal val apkPluginGrants by lazy { ApkPluginGrants.open(this) }
    /** APK plugins, verified apps and an eligible CI Foldcade share one installer, by package. */
    internal val apkPluginCatalogs: Map<String, ApkPluginCatalog> by lazy {
        val verifiedApps = VerifiedAppCatalog.installable.associateBy { it.source.packageName }
        val sources = app.foldcade.language.PluginRegistry.sources +
            listOfNotNull(app.foldcade.language.PluginRegistry.foldcade.takeIf { componentUpdates.selfEligible }) +
            verifiedApps.values.map { it.source }
        app.foldcade.language.requireValidRegistry(sources)
        sources.associate { source ->
            val verifiedApp = verifiedApps[source.packageName]
            source.packageName to ApkPluginCatalog(this, scope, source, githubReleaseChecks,
                verifiedApp = verifiedApp,
                autoUpdateEnabled = { store.recompAutoUpdate(source.packageName) },
                includePrereleases = { store.includePrereleases() },
                onRelease = { componentUpdates.keepRelease(source.packageName, it) },
                onStaged = { componentUpdates.reevaluate() },
                automaticAllowed = { componentUpdates.mayInstall(source.packageName) },
            ) {
                shell.setPluginCatalog(source.packageName, it)
                if (it.status == app.foldcade.language.PluginCatalogStatus.Installing || componentUpdates.follows(source.packageName)) {
                    componentUpdates.publishNotices()
                }
                if (it.status == app.foldcade.language.PluginCatalogStatus.Installed) refreshApkPlugins()
            }
        }
    }

    internal fun setRecompAutoUpdate(packageName: String, enabled: Boolean) {
        val catalog = apkPluginCatalogs[packageName]?.takeIf { it.verifiedApp?.recomp != null } ?: return
        setVerifiedAppAutoUpdate(catalog, enabled)
    }

    internal fun setEmulatorAutoUpdate(packageName: String, enabled: Boolean) {
        val catalog = apkPluginCatalogs[packageName]?.takeIf { it.verifiedApp?.emulator != null } ?: return
        setVerifiedAppAutoUpdate(catalog, enabled)
        if (!enabled) scope.launch { prepareLaunchSetting(packageName, restoreOnly = true) }
        else if (packageName == app.foldcade.plugins.eden.EDEN_DUO_PACKAGE) scope.launch { prepareDuoUpdates() }
    }

    internal suspend fun prepareDuoUpdates() {
        val pkg = app.foldcade.plugins.eden.EDEN_DUO_PACKAGE
        if (SettingFix.EdenDuoUpdates in deviceControl.state.launchFixes(pkg))
            prepareLaunchSetting(pkg, SettingFix.EdenDuoUpdates, restoreOnly = false)
    }

    internal suspend fun prepareLaunchSetting(pkg: String, restoreOnly: Boolean = false) {
        for (fix in deviceControl.state.launchFixes(pkg)) prepareLaunchSetting(pkg, fix, restoreOnly)
        if (!restoreOnly && pkg == HokkaidoPlayer.PACKAGE && deviceControl.state?.has(app.foldcade.language.DeviceCapability.HokkaidoFirmware) == true) {
            hokkaidoFirmware.prepare {
                packageManager.getInstallSourceInfo(pkg).installingPackageName == packageName &&
                    apkPluginCatalogs[pkg]?.installedFromCatalog() == true
            }
        }
        // Signed in to RetroAchievements: the emulator is too, unless it has another account.
        if (!restoreOnly) cheevos.apply(pkg)
    }

    private val hokkaidoFirmware by lazy {
        HokkaidoSetup(File(cacheDir, "hokkaido-firmware"), store::rommOrigin,
            rommFirmware::listSwitch2, rommFirmware::listSwitch, rommFirmware::download, deviceControl::hokkaido,
            store::refusedHokkaidoFirmware, store::rememberRefusedHokkaidoFirmware)
    }

    private val gpuDriverDownload by lazy { GpuDriverDownload({ File(noBackupFilesDir, "gpu-drivers") }) }

    /**
     * What the driver setting needs before a launch, or null for nothing.
     * - Launch: Foldcade's pinned driver is in place for the setting to name. Only while the setting is the
     *   untouched default and the player has never had another driver (the plugin checks and remembers both),
     *   and only for the emulator's own release build, whose settings and folders are the ones checked.
     * - Restore: the player deleted the driver Foldcade set. That's their choice, so the setting goes back to
     *   what it was (the plugin only changes Foldcade's exact value) and the driver is never placed again.
     */
    private suspend fun driverRequest(pkg: String): FixRequest? {
        val driver = GpuDriverCatalog.forPackage(pkg) ?: return null
        val status = deviceControl.setting(pkg, FixRequest.Status, launchFix = SettingFix.HokkaidoDriver).status ?: return null
        val step = DriverStep.of(status)
        if (step == DriverStep.None) return null
        if (step == DriverStep.Restore) return FixRequest.Restore
        if (!withContext(Dispatchers.IO) { apkPluginCatalogs[pkg]?.installedFromCatalog() == true }) return null
        if (step == DriverStep.Launch) return FixRequest.Launch
        val file = try {
            gpuDriverDownload.verified(driver)
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            Log.w("Foldcade", "Driver download failed", failure)
            return null
        }
        return FixRequest.Launch.takeIf { deviceControl.installDriver(pkg, driver, file) }
    }

    /** Null when there was nothing to do. A status still waiting for the emulator to close is [FixStatus.busy]. */
    private suspend fun prepareLaunchSetting(pkg: String, fix: SettingFix, restoreOnly: Boolean): FixStatus? {
        val request = if (fix == SettingFix.Analytics) {
            if (restoreOnly) return null
            FixRequest.Launch
        } else if (fix == SettingFix.HokkaidoDriver) {
            // Not tied to updates: turning them off leaves the driver as it is.
            if (restoreOnly) return null
            driverRequest(pkg) ?: return null
        } else withContext(Dispatchers.IO) {
            // A link-out entry (Eden today) is never installed or updated by Foldcade, so nothing was set to restore.
            if (apkPluginCatalogs[pkg]?.verifiedApp == null) return@withContext null
            val installer = runCatching { packageManager.getInstallSourceInfo(pkg).installingPackageName }
                .getOrElse { return@withContext null }
            updaterRequest(installer, packageName, apkPluginCatalogs[pkg]?.managesEmulatorUpdates() == true, restoreOnly)
        } ?: return null
        // Foldcade Thor refuses while any process of the emulator runs, and Foldcade never stops one for this.
        val result = deviceControl.setting(pkg, request, launchFix = fix)
        // A refused restore has no status of its own. The setting is read again so the page still says what it is.
        val status = (result.status ?: if (result.busy) deviceControl.setting(pkg, FixRequest.Status, launchFix = fix).status else null)
            ?.copy(busy = result.busy)
        withContext(Dispatchers.Main.immediate) {
            if (fix in deviceControl.state.launchFixes(pkg)) shell.setFixStatus(fix.id, status, busy = result.busy)
        }
        return status
    }

    /** The emulator's page and its row ask again for a setting still owed, without ever stopping the emulator. */
    internal suspend fun retryLaunchSetting(pkg: String, fix: SettingFix): FixStatus? {
        var published = false
        val status = retryOwedSetting(
            running = { deviceControl.running(pkg) },
            apply = { prepareLaunchSetting(pkg, fix, restoreOnly = false)?.also { published = true } },
            read = { deviceControl.setting(pkg, FixRequest.Status, launchFix = fix).status },
        )
        if (!published) withContext(Dispatchers.Main.immediate) {
            if (fix in deviceControl.state.launchFixes(pkg)) shell.setFixStatus(fix.id, status, busy = status?.busy == true)
        }
        return status
    }

    private fun setVerifiedAppAutoUpdate(catalog: ApkPluginCatalog, enabled: Boolean) {
        val packageName = catalog.source.packageName
        store.setRecompAutoUpdate(packageName, enabled)
        catalog.refreshPolicy()
        if (enabled) scope.launch {
            catalog.automaticCheck(automatic = false, onlyIfStale = true)
            withContext(Dispatchers.Main.immediate) { componentUpdates.reevaluate() }
        }
        componentUpdates.reevaluate()
    }

    private fun refreshEmulatorApps() {
        shell.setEmulatorApps(VerifiedAppCatalog.emulators.map { entry ->
            // A linked one is here under any of its packages. An installed one's own package is its release's to
            // report, so only its other packages are looked up, as another build of it already on this device.
            val packages = if (entry.linkOutUrl != null) listOf(entry.packageId) + entry.otherPackageIds else entry.otherPackageIds
            val installed = packages.firstNotNullOfOrNull { packageName ->
                try { packageManager.getPackageInfo(packageName, 0) }
                catch (_: PackageManager.NameNotFoundException) { null }
            }
            app.foldcade.language.EmulatorAppSetting(
                packageName = entry.packageId, title = entry.title, systems = entry.systems,
                linkOutUrl = entry.linkOutUrl,
                storeListingAvailable = entry.linkOutUrl?.let(::emulatorStoreIntent)?.resolveActivity(packageManager) != null,
                repository = entry.repository.orEmpty().takeIf { entry.source == "github-release" }.orEmpty(),
                downloadHost = when {
                    entry.mode != "install" || entry.releaseSource == VerifiedReleaseSource.GitHub -> null
                    entry.releaseSource == VerifiedReleaseSource.PokeDaisy -> entry.releaseSource.apiHost
                    else -> entry.releaseSource.downloadHosts.single()
                },
                installed = installed != null, installedVersion = installed?.versionName,
                installedPackage = installed?.packageName?.takeIf { entry.mode == "install" },
                unavailableReason = entry.unavailableReason().takeIf { entry.mode == "install" },
                availability = when (entry.availability) {
                    "developer-page" -> app.foldcade.language.EmulatorAvailability.DeveloperPage
                    "play-only" -> app.foldcade.language.EmulatorAvailability.PlayOnly
                    else -> app.foldcade.language.EmulatorAvailability.Listed
                },
                siteUrl = entry.siteUrl,
                paid = entry.paid,
                alternativePackage = entry.alternativeId?.let { id -> VerifiedAppCatalog.emulators.firstOrNull { it.id == id }?.packageId },
                fdroidBuild = entry.fdroidBuild != null,
                largeDownload = entry.maxApkBytes > MAX_VERIFIED_APP_APK_BYTES,
                experimental = entry.experimental,
                needsOwnKeys = entry.needsOwnKeys,
                playsOnly = entry.playsOnly,
                publicSigner = entry.publicSigner,
                beta = entry.allowPrereleases,
            )
        })
    }

    internal fun refreshApkPlugins() {
        val version = apkPluginRefreshVersion.incrementAndGet()
        scope.launch {
            apkPluginChanges.withLock {
                if (version != apkPluginRefreshVersion.get()) return@withLock
                val plugins = installedPlugins()
                apkPluginGrants.repairRoute(plugins)
                val rows = plugins.map { plugin ->
                    app.foldcade.language.ApkPluginSetting(plugin.packageName, plugin.activity, plugin.label, plugin.version, plugin.fingerprint,
                        plugin.supported, plugin.scopes, plugin.scopes.filter { apkPluginGrants.granted(plugin, it) }.toSet(), apkPluginGrants.routes(plugin),
                        signers = plugin.signers, device = plugin.device)
                }
                // One device plugin at a time: the granted one Foldcade can drive.
                val device = plugins.firstOrNull { it.device != null && it.supported && apkPluginGrants.granted(it, app.foldcade.language.DEVICE_SCOPE) }
                withContext(Dispatchers.Main.immediate) {
                    if (version == apkPluginRefreshVersion.get()) {
                        installedApkPlugins = plugins
                        apkPluginsLoaded = true
                        shell.setApkPlugins(rows)
                        deviceControl.use(device)
                        // A plugin installed without consent never emits a device state.
                        if (device == null && this@FoldcadeApp::plugins.isInitialized) bindDsPlayers()
                        apkPluginCatalogs.values.forEach { it.reassess() }
                    }
                }
            }
        }
    }

    /** Play plugins, then device plugins. A package that is both is listed as the play plugin it is first. */
    private fun installedPlugins(): List<ApkPlugin> =
        (discoverApkPlugins(packageManager) + discoverDevicePlugins(packageManager)).distinctBy { it.packageName }

    internal fun setPluginGrant(packageName: String, scopeName: String, on: Boolean) {
        scope.launch {
            apkPluginChanges.withLock {
                // Foldcade may not call a plugin once it is no longer the device plugin, so it puts the device back
                // first: before its own consent goes, or before another plugin is granted in its place.
                if (scopeName == app.foldcade.language.DEVICE_SCOPE) deviceControl.pluginPackage
                    ?.takeIf { current -> if (on) current != packageName else current == packageName }
                    ?.let { pkg ->
                        deviceControl.release(pkg)
                        contentResolver.persistedUriPermissions.filter { it.uri.authority == "$pkg.saves" && isBridgeTree(it.uri.toString()) }
                            .forEach { try { contentResolver.releasePersistableUriPermission(it.uri, LINK_ACCESS) } catch (_: SecurityException) {} }
                    }
                installedPlugins().firstOrNull { it.packageName == packageName }?.let {
                    apkPluginGrants.setGranted(it, scopeName, on)
                }
                // Only a new grant lets a plugin that was let go be used again.
                if (on && scopeName == app.foldcade.language.DEVICE_SCOPE) withContext(Dispatchers.Main.immediate) { deviceControl.granted(packageName) }
                refreshApkPlugins()
            }
        }
    }

    internal fun setPluginRouting(packageName: String, on: Boolean) {
        scope.launch {
            apkPluginChanges.withLock {
                discoverApkPlugins(packageManager).firstOrNull { it.packageName == packageName }?.let { apkPluginGrants.setRouting(it, on) }
                refreshApkPlugins()
            }
        }
    }

    /**
     * The granted device plugin: the fan, stick lights and screens it reports, and the panels and
     * game fan tiers Foldcade keeps it at. See docs/device-plugins.md.
     */
    internal val deviceControl: DeviceControl by lazy {
        DeviceControl(
            transport = ProviderTransport(this),
            slotChanged = saveRefreshes::slotChanged,
            installEnded = { componentUpdates.observeInstalled() },
            scope = scope,
            onState = {
                val previous = shell.model.device
                val hadApps = previous?.has(app.foldcade.language.DeviceCapability.Apps) == true
                val hasApps = it?.has(app.foldcade.language.DeviceCapability.Apps) == true
                shell.setDevice(it)
                val catalog = app.foldcade.language.DeviceCapability.GameNative
                if (it != null && (previous?.has(catalog) != it.has(catalog) || previous.root != it.root)) {
                    refreshGameNativeShelf(force = true)
                }
                val stale = foldcadeNotices.filter { notice ->
                    app.foldcade.language.SettingFixCopy.stale(notice, previous, it)
                }
                stale.forEach { notice -> dismissNotice(notice.id) }
                if (!hadApps && hasApps) checkDeviceApps()
                if (hadApps && !hasApps) {
                    // Restore the old replacement guard for players whose launcher cannot resume.
                    runningGames.snapshot().values.filterNot { game -> game.canResume }.forEach { game ->
                        runningGames.noteHolding(game.packageName, activityGrant = game.activityGrant)
                    }
                }
                refreshSaveBindings()
                refreshSaveBridge()
            },
            wantedScreens = ::wantedDeviceScreens,
            // Every game on a screen, one-screen, both-screen or a stand-in, by the id the session holds it under.
            liveFans = { store.session.let { session -> Panel.entries.mapNotNull { session.externalOn(it)?.id }.distinct().associateWith(shell::gameFan) } },
            colorSettings = { aynStickColorsOpen(packageManager) },
            rootSettings = { packageManager.getLaunchIntentForPackage(MAGISK_PACKAGE) != null },
        ).also { it.watchDisplays(this) }
    }

    private var permissionCheck: Job? = null
    private val playerChecks = mutableMapOf<String, Job>()

    /** Both Home activities share in-flight work. Rendering never waits for a provider. */
    internal fun checkDeviceApps(): Job? {
        if (!deviceControl.apps) return null
        for ((name, game) in runningGames.snapshot()) {
            if (name in closingPlayers || playerChecks[name]?.isActive == true) continue
            playerChecks[name] = scope.launch(Dispatchers.Main) {
                try {
                    val running = deviceControl.running(name)
                    if (name !in closingPlayers && runningGames.confirmExit(game, running)) {
                        if (externalPlay.packageName == name) externalPlay.endBecausePlayerGone(plays)
                        store.update { session -> Panel.entries.fold(session) { held, panel -> held.clearIfCurrent(panel, game.tileId) } }
                    }
                } finally {
                    playerChecks.remove(name)
                }
            }
        }
        permissionCheck?.takeIf { it.isActive }?.let { return it }
        return scope.launch(Dispatchers.Main) {
            if (!UsageAccess(this@FoldcadeApp).granted() && deviceControl.grant(AppAccess.Usage, packageName)) {
                shell.setUsageGranted(true)
                storageHub.refresh()
            }
            if (!brightness.allowed() && deviceControl.grant(AppAccess.Settings, packageName)) refreshBrightness()
        }.also { permissionCheck = it }
    }

    internal fun playerCheck(packageName: String): Job? = playerChecks[packageName]

    /** The panels the layout and the screens' apps want lit: Foldcade's own, any a game holds, and any a start waits to take. */
    private fun wantedDeviceScreens(taking: Set<app.foldcade.language.HostScreen>): app.foldcade.language.DeviceScreens {
        val session = store.session
        val held = Panel.entries.filter { session.externalOn(it) != null ||
            (it == Panel.Bottom && session.topApp?.keepsBottomLit == true)
        }.map { it.screen() }.toSet()
        return app.foldcade.language.wantedScreens(session.layout, held + taking)
    }

    private fun apkMoonlightPlayer(gameId: String): Player? {
        val remoteKey = gameId.removePrefix("lib:moonlight:")
        val game = (plugins.library(MoonlightLibrary.ID) as? MoonlightLibrary)?.app(remoteKey) ?: return null
        val host = moonlightStreams.pairedHost(game.hostUuid) ?: return null
        // A launch before the first refresh finishes looks once, rather than settling on official Moonlight.
        val installed = if (apkPluginsLoaded) installedApkPlugins else discoverApkPlugins(packageManager).also {
            installedApkPlugins = it
            apkPluginsLoaded = true
        }
        val plugin = installed.firstOrNull { it.supported && apkPluginGrants.routes(it) } ?: return null
        return ApkMoonlightPlayer(plugin, packageName, host.uuid, host.name, game.label)
    }

    /** Moonlight's computers: how each is, the ones Foldcade paired with, and their apps. */
    internal val moonlightStreams: MoonlightStreams by lazy {
        MoonlightStreams(
            context = this,
            store = store,
            scope = scope,
            shell = { shell },
            library = { plugins.library(MoonlightLibrary.ID) as? MoonlightLibrary },
            refreshShelf = ::putMoonlightOnShelf,
            refreshArt = ::refreshMoonlightArt,
            artWork = storageArtWork,
        )
    }
    private val credentialGate = Mutex()
    private val pluginLoad = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** Full startup, including the initial save health pass. */
    private val pluginsReady = CompletableDeferred<Unit>()
    private val saveFoldersReady = CompletableDeferred<Unit>()
    /** Players, save bindings, cores, migrated downloads and RomM publication. */
    private val launchReady = CompletableDeferred<Unit>()
    private val shelfPinsReady = CompletableDeferred<Unit>()
    private val startupFoldersScheduled = CompletableDeferred<Unit>()

    /** The plugin entries are loaded, so their players are known, long before [pluginsReady]. */
    private val playersLoaded = CompletableDeferred<Unit>()
    private val libraryTicket = AtomicInteger()
    private val rommTicket = AtomicInteger()
    private var rommRefreshJob: Job? = null
    private val savePreparation = SavePreparationReadiness(launchReady)
    private var libraryRetry: () -> Job = { reloadFolder() }
    private lateinit var rommPublish: RommPublish

    /** Closing the lid turns the screens off. An external game's time stops until its screen is on again. */
    private val playScreen = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            notePlayScreen()
            if (intent?.action == Intent.ACTION_SCREEN_ON) scope.launch { peanutsSetup.clean() }
            componentUpdates.screenChanged(intent?.action == Intent.ACTION_SCREEN_OFF)
        }
    }

    private val playDisplay = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = onDisplayChanged(displayId)
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == externalPlay.displayId) notePlayScreen()
        }
    }

    /**
     * After a player start, watch that package's process exits. Home coming
     * forward still ends the session the usual way. A crash that never brings
     * Home forward ends it here, so play time stops. Foldcade's own package
     * is the stand-in and is not watched. Without usage access the lookup
     * throws and the watch stops; the session then waits for Home, as before.
     */
    internal fun noteExternalPlayerOpened() {
        playerExitWatch?.cancel()
        playerExitWatch = null
        val watched = externalPlay.packageName
        if (watched == null || !watchPlayerPackage(watched, packageName)) return
        playerExitWatch = scope.launch {
            while (isActive) {
                delay(PLAYER_EXIT_POLL_MS)
                if (externalPlay.sessionId == null || externalPlay.packageName != watched) return@launch
                val exits = try {
                    playerExitTimestamps(watched)
                } catch (_: SecurityException) {
                    return@launch
                }
                val ended = withContext(Dispatchers.Main.immediate) {
                    if (externalPlay.sessionId == null || externalPlay.packageName != watched) return@withContext true
                    if (restartStillExpected(SystemClock.uptimeMillis(), pendingRestart?.until)) return@withContext false
                    val started = externalPlay.startedAtMillis ?: return@withContext true
                    if (!playerDiedAfterStart(started, exits)) return@withContext false
                    val gameId = externalPlay.gameId
                    externalPlay.endBecausePlayerGone(plays)
                    runningGames.forget(watched)
                    // Its screen is no longer its: a game that took it since keeps it. This also lets go of its fan tier.
                    gameId?.let { id -> store.update { session -> Panel.entries.fold(session) { held, panel -> held.clearIfCurrent(panel, id) } } }
                    true
                }
                if (ended) return@launch
            }
        }
    }

    /** Whether any of Foldcade's activities is visible now, for [startSentFromBackground]. Main thread. */
    internal val visibleActivities = VisibleActivities()

    /**
     * Process-exit times for [packageName], newest history Android still has. For another app's
     * package Android requires DUMP, which Foldcade doesn't hold, so this throws SecurityException
     * and callers treat it as unknown. A player force-stopped behind Home therefore keeps its
     * Paused tile until the next A on it.
     */
    internal fun playerExitTimestamps(packageName: String): List<Long> {
        val manager = getSystemService(ActivityManager::class.java) ?: return emptyList()
        return manager.getHistoricalProcessExitReasons(packageName, 0, 20).map { it.timestamp }
    }

    private fun bootAtMillis() = System.currentTimeMillis() - SystemClock.elapsedRealtime()

    // The stopped flag can be set before Android kills the processes. Require the system's
    // completed stop broadcast as well, and recheck the flag in case the player reopened.
    private val stoppedRepairPlayers = mutableSetOf<String>()
    private val storageStoppedOnStart = mutableSetOf<String>()
    private var storageHoldsReadAt = 0L
    private var storageHoldCheck: Job? = null

    private fun packageStoppedFlag(name: String): Boolean = try {
        packageManager.getApplicationInfo(name, 0).flags and android.content.pm.ApplicationInfo.FLAG_STOPPED != 0
    } catch (_: PackageManager.NameNotFoundException) { false }
    catch (_: SecurityException) { false }

    private fun repairPackageStopped(name: String): Boolean = name in stoppedRepairPlayers && packageStoppedFlag(name)

    /** A stopped package or a settled, revoked activity grant can release a hold with no live session. */
    internal fun storageBusyPlayers(): Set<String> {
        // A flag already set when Home started still has to survive the shutdown's write flush.
        val now = SystemClock.elapsedRealtime()
        val startSettled = now - storageHoldsReadAt >= CLOSE_SETTLE_MS
        val onScreens = Panel.entries.mapNotNull { panel ->
            val id = store.session.externalOn(panel)?.id ?: return@mapNotNull null
            if (id.startsWith("android:")) id.removePrefix("android:") else runningOn(id)?.packageName
        }
        val active = closingPlayers + onScreens + listOfNotNull(externalPlay.packageName.takeIf { externalPlay.sessionId != null })
        return runningGames.storageHoldingPackages(active) { name ->
            repairPackageStopped(name) || (startSettled && name in storageStoppedOnStart && packageStoppedFlag(name)) ||
                runningGames.storageActivityClosed(name, now, { it.heldByPlayer(this) }, ::refreshStorageAfterPlayerReturn)
        }
    }

    /** Home can return before Android removes the finishing task and revokes its grant. */
    internal fun refreshStorageAfterPlayerReturn(afterMillis: Long = CLOSE_SETTLE_MS) {
        if (!runningGames.hasStorageActivityHolds() || shell.model.storage == null || storageHoldCheck?.isActive == true) return
        storageHoldCheck = scope.launch {
            delay(afterMillis)
            withContext(Dispatchers.Main.immediate) {
                storageHoldCheck = null
                storageHub.refresh()
            }
        }
    }

    internal val repairPlayerHolds by lazy {
        RepairPlayerHolds(store, ::bootAtMillis, ::repairPackageStopped, ::playerExitTimestamps)
    }

    /** Opening an emulator by its icon does not create a Paused tile. Save repair still waits for release. */
    internal fun noteRepairAppOpened(packageName: String) {
        stoppedRepairPlayers.remove(packageName)
        if (isSaveFolderPlayer(packageName))
            store.noteRepairPlayerOpened(packageName, System.currentTimeMillis())
    }

    private fun isSaveFolderPlayer(packageName: String): Boolean =
        plugins.playerIds().asSequence().mapNotNull(plugins::player).any { it is SaveFolderHolder && packageName in it.packageNames }

    /** "0.1.2 (230)" from the installed package. The build has no BuildConfig to read it from. */
    private fun installedVersion(): String = try {
        val info = packageManager.getPackageInfo(packageName, 0)
        AboutCopy.version(info.versionName.orEmpty(), info.longVersionCode)
    } catch (_: PackageManager.NameNotFoundException) {
        ""
    }

    /** Reads the external game's screen now. A game opened with the lid already closed starts asleep. */
    internal fun notePlayScreen() {
        val displayId = externalPlay.displayId ?: return
        val interactive = getSystemService(PowerManager::class.java)?.isInteractive ?: true
        val state = getSystemService(DisplayManager::class.java)?.getDisplay(displayId)?.state
        externalPlay.displayOn(plays, interactive && state == Display.STATE_ON)
    }

    private val packageChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_PACKAGE_RESTARTED -> {
                    val name = intent.data?.schemeSpecificPart ?: return
                    if (android.os.Build.VERSION.SDK_INT >= 35 && isSaveFolderPlayer(name)) {
                        stoppedRepairPlayers.add(name)
                        if (runningGames.forPackage(name)?.activityGrant != null && repairPackageStopped(name)) {
                            runningGames.forget(name)
                        }
                        resumeSaveRepairs()
                        storageHub.refresh()
                    }
                }
                Intent.ACTION_PACKAGE_UNSTOPPED -> intent.data?.schemeSpecificPart?.let { name ->
                    val stopped = stoppedRepairPlayers.remove(name)
                    val restored = storageStoppedOnStart.remove(name)
                    if (stopped || restored) storageHub.refresh()
                }
                Intent.ACTION_PACKAGE_DATA_CLEARED -> storageHub.refresh()
                Intent.ACTION_PACKAGE_ADDED,
                Intent.ACTION_PACKAGE_REMOVED,
                Intent.ACTION_PACKAGE_CHANGED,
                Intent.ACTION_PACKAGE_REPLACED,
                -> {
                    app.foldcade.ui.LauncherIcons.clear()
                    reloadInstalledApps()
                    val changed = intent.data?.schemeSpecificPart
                    // Any package can add or remove a handler for market listings.
                    refreshEmulatorApps()
                    // Forget first, so the refresh below sees a removed plugin's route and repairs it.
                    if (intent.action == Intent.ACTION_PACKAGE_REMOVED && !intent.getBooleanExtra(Intent.EXTRA_REPLACING, false) && changed != null) {
                        apkPluginGrants.forget(changed)
                    }
                    refreshApkPlugins()
                    componentUpdates.observeInstalled()
                    // A game cannot still run in an emulator that is gone, so its tile falls back
                    // to the game's choice, and Close and Move find the run that replaces it.
                    if (intent.action == Intent.ACTION_PACKAGE_REMOVED && changed != null) {
                        stoppedRepairPlayers.remove(changed)
                        storageStoppedOnStart.remove(changed)
                        runningGames.forget(changed)
                        if (!intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) storageHub.refresh()
                    }
                    if (changed in GameNativePlayer.PACKAGES || changed == DroidDeckPlayer.PACKAGE) rerouteSteamFiles()
                    if (changed in app.foldcade.plugins.recomp.RecompCatalog.packageIds &&
                        !intent.getBooleanExtra(Intent.EXTRA_REPLACING, false) && libraryTrees().isNotEmpty()
                    ) reloadFolder(startup = true)
                    if (changed in RETROARCH_PACKAGES) refreshRetroArchCores()
                    if (changed in ALL_EDEN_PACKAGES) refreshEdenSetting()
                }
            }
        }
    }

    override fun onCreate() {
        LaunchTrace.sink = { Log.i("FoldcadeLaunch", it) }
        super.onCreate()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) = visibleActivities.started()
            override fun onActivityStopped(activity: Activity) = visibleActivities.stopped()
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        // RestartActivity's process only brings Home back. It must not load packs or count exits.
        if (getProcessName() != packageName) return
        startupTracing = applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
        // Before the packs load, so a pack that crashed Foldcade twice is already back out of the way.
        perfMark("theme-recovery-start")
        val themeRollbacks = try {
            themeInstalls.begin(processExits())
        } catch (error: Exception) { Log.w("FoldcadeTheme", "Theme trials skipped", error); emptyList() }
        perfMark("theme-recovery-end")
        applySetupRestore()
        // Restore applies first. Replay history on IO while Main prepares the theme, but join it
        // before constructing the shell so its first Recent order and play totals are complete.
        val preparedPlays = scope.async {
            perfMark("history-prepare-start")
            PlaySessions.open(File(filesDir, "play-sessions/events.log")).also { perfMark("history-prepare-end") }
        }
        store = SessionStore(getSharedPreferences(SessionStore.PREFS_NAME, MODE_PRIVATE))
        // Sweep interrupted imports even if plugin loading or RomM startup never finishes.
        scope.launch { peanutsSetup.clean() }
        val (heldPlayers, closedPlayers) = store.restoreGameHolds(bootAtMillis(), System.currentTimeMillis())
        runningGames.restore(heldPlayers, closedPlayers)
        heldPlayers.filterTo(storageStoppedOnStart, ::packageStoppedFlag)
        storageHoldsReadAt = SystemClock.elapsedRealtime()
        runningGames.onPlayersChange = { store.setPlayersHoldingGames(it, runningGames.closedPackages()) }
        buttonPromptFirstSession = !store.buttonPromptSeenLaunch()
        if (buttonPromptFirstSession) store.setButtonPromptSeenLaunch()
        credentials = AndroidCredentialStore(this)
        plugins = PluginHost(Dispatchers.IO, credentials)
        music = HomeMusic(this, store) { slot ->
            ::shell.isInitialized && themePacks.getOrNull(shell.model.themeIndex - 1)?.sounds?.has(slot) == true
        }
        var artSession = store.session
        store.afterSessionChanged = {
            val next = store.session
            if (homeIconCacheMayTrim(artSession, next)) {
                // The screen beside the game draws its new page after this change. What that page
                // shows by the time the fade ends stays cached, and so does what the game covered.
                val unshown = app.foldcade.ui.ThemeIconImages.unshown()
                noticeHandler.postDelayed({
                    val released = app.foldcade.ui.ThemeIconImages.trim(unshown)
                    Log.d("Foldcade", "Home icon cache released $released unused bytes")
                }, HOME_ICON_TRIM_DELAY_MS)
            }
            artSession = next
            music.onSessionChanged()
            if (::shell.isInitialized) shell.noteSessionChanged()
            // A panel is lit before a game takes it, and dark again once it leaves. A game on a screen holds its fan tier.
            if (::shell.isInitialized && shell.model.device != null) {
                deviceControl.reconcile()
            }
            refreshHomeRecovery()
            componentUpdates.reevaluate()
        }
        perfMark("themes-start")
        val manifests = mutableMapOf<String, ThemeFile>()
        themePacks = PackagedTheme.loadAll(this) { archive, manifest ->
            manifests[archive] = manifest
            try { themeInstalls.read(archive, manifest) } catch (error: Exception) { Log.w("FoldcadeTheme", "Theme trials not saved", error) }
        }
        perfMark("themes-end")
        bundledThemeIds = setOf(FALLBACK_THEME_ID) + themePacks.filter { it.archive == null }.map { it.resources.id }
        packaged = themePacks.firstOrNull { it.resources.id == FALLBACK_THEME_ID }
        val names = listOf(Copy.builtIn) + themePacks.map { it.name }
        val ids = listOf("builtin") + themePacks.map { it.resources.id }
        val sceneChoices = themePacks.flatMap { pack -> pack.resources.scenes.map { (id, scene) ->
            app.foldcade.language.BackgroundChoice(id, if (pack.resources.id == "afterglow") scene.name else "${pack.name} · ${scene.name}")
        } } + app.foldcade.language.BackgroundChoice(BackgroundMotion.Off, Copy.motionOff)
        val motions = listOf(BackgroundMotion.Off) + themePacks.map { pack ->
            if (pack.resources.file.version == 1 && pack.resources.scenes.isEmpty())
                app.foldcade.language.resolveBackgroundChoice(pack.resources.file.backgroundMotion, sceneChoices, BackgroundMotion.Off)
            else pack.backgroundMotion
        }
        val themeTrackList = listOf(null) + themePacks.map { it.music }
        val initialTheme = store.themeIndex(ids, names)
        themeChosen(initialTheme, music::setThemeChoice)
        perfMark("history-start")
        plays = runBlocking { preparedPlays.await() }
        perfMark("history-end")
        val sliderTick = SliderTick()
        plays.packageOf = { gameId ->
            playTimePackage(gameId) { shelfId ->
                val platform = Shelf.games.firstOrNull { it.id == shelfId }?.platformId
                val player = platform?.let { playerFor(shelfId, it) }
                player?.packageNames?.let { names -> names.firstOrNull(::packageInstalled) ?: names.firstOrNull() }
            }
        }
        artChoices = ArtChoices.decode(artChoiceFile.takeIf { it.isFile }?.readText())
        shell = ShellController(
            store,
            plugins,
            music::apply,
            onArtApply = ::chooseArt,
            savedArtMatch = { artChoices.matches[it] },
            onArtMatch = ::chooseArtMatch,
            onTheme = { index -> themeChosen(index, music::setThemeChoice) },
            themeNames = names,
            themeMotions = motions,
            themeIds = ids,
            backgroundChoices = sceneChoices,
            cue = { index, slot ->
                themePacks.getOrNull(index - 1)?.sounds?.play(slot) == true
            },
            bareTick = sliderTick::play,
            homeTracks = music.homeTracks(),
            themeTracks = themeTrackList,
            lastPlayedMillis = plays::lastPlayedMillis,
            playedTiles = { plays.played().keys },
            playMillis = { plays.shown(it).activeMillis },
            rememberedPlayName = plays::name,
            onMoonlightRemoved = ::unpinMoonlightGame,
            apkMoonlightPlayer = ::apkMoonlightPlayer,
            onDroidDeckRemoved = ::unpinDroidDeckGame,
            onGameNativeRemoved = { key -> pluginLoad.launch {
                val game = (plugins.library(GameNativeLibrary.ID) as? GameNativeLibrary)?.confirmed()?.firstOrNull { it.remoteKey == key }
                if (game != null && unpinGameNativeShortcut(this@FoldcadeApp, game)) refreshGameNative()
            } },
            // With the bottom screen's own slider, this one is the top screen's alone.
            onBrightness = { position ->
                brightness.write(brightnessLevel(position), both = !shell.model.deviceHas(app.foldcade.language.DeviceCapability.Brightness))
            },
            onSameGames = { groups -> saveArtChoices(artChoices.adopt(groups)) },
            appVersion = installedVersion(),
            onSavePickerClosed = { onSaveConflicts?.invoke() },
            saveFolderPick = ::saveFolderPick,
            restoreResultPending = { setupBackups.hasNotice() },
            onRestoreFoldersConnected = { pluginLoad.launch { refreshGameNative(); publishDroidDeck() } },
            onSaveHealthChanged = { players ->
                saveSetupNotices.update(players)
                publishNotices()
                updateWaitingSaveNotices()
            },
        )
        shell.runningPlayer = { id -> runningOn(id)?.takeIf { packageInstalled(it.packageName) }?.player }
        shell.hostedCardChecked = { player, game -> saveProtection.hostedCardChecked(player.saveFolderId(), game) }
        shell.onPlayerChoiceChanged = { scope ->
            dismissNotice("foldcade:player-choice:$scope")
            if (scope.startsWith("game:")) clearAppLaunchNote()
        }
        // A switch made while the old emulator held the game: once it closes, the open Saves page shows the new one.
        shell.onSavePickerPlayerChanged = { target -> liveHome()?.reopenSaves(target) }
        shell.onPlayerAvailabilityChanged = ::clearUsablePlayerChoiceNotices
        shell.canCloseGame = ::canCloseGame
        shell.canResumeGame = { runningOn(it)?.canResume != false }
        shell.moveGameScreen = { id -> moveGameTarget(id)?.let { if (it == Panel.Top) app.foldcade.language.HostScreen.Top else app.foldcade.language.HostScreen.Bottom } }
        // Loading ends once the shell has resolved the choices against the packs.
        perfMark("theme-loaded-start")
        try { themeInstalls.loaded(manifests, themeArchivesInUse()) } catch (error: Exception) { Log.w("FoldcadeTheme", "Theme trials not saved", error) }
        perfMark("theme-loaded-end")
        // A pack chosen in Settings is in use from that moment, so a crash right after counts against it.
        themeTrialScope.launch {
            snapshotFlow { themeArchivesInUse() }.collect { inUse ->
                if (themeInstalls.ledger.themes.any { it.trial != null }) saveThemeTrial(inUse, 0)
            }
        }
        themeRollbacks.forEach { postNotice(themeRollbackNotice(it)) }
        // R1's sign-in notice comes and goes with RomM's sign-in.
        scope.launch(Dispatchers.Main.immediate) { snapshotFlow { shell.model.rommSignIn }.collect { publishNotices() } }
        // A RomM download keeps the CPU and Wi-Fi awake until its tile stops downloading.
        val downloadAwake = DownloadAwake(this)
        scope.launch(Dispatchers.Main.immediate) {
            snapshotFlow { shell.downloading.isNotEmpty() }.collect(downloadAwake::hold)
        }
        // The SteamGridDB form's phone page listens while that form is open on a shown screen, and not a moment longer.
        scope.launch(Dispatchers.Main.immediate) {
            snapshotFlow { (homeShownNow && shell.model.connectOpen && shell.model.connectKind == app.foldcade.language.ConnectKind.ArtKey) to shell.model.connectBusy }
                .collect { (wanted, busy) ->
                    keyDrop.want(wanted)
                    // A phone's key whose check ended, refused or set aside by an edit, gets a fresh phone page.
                    keyDrop.checking(busy)
                }
        }
        // The RomM address page follows the same visible-form lifetime as the key page.
        scope.launch(Dispatchers.Main.immediate) {
            snapshotFlow {
                val model = shell.model
                Triple(homeShownNow && model.connectOpen && model.connectKind == app.foldcade.language.ConnectKind.Romm &&
                    !model.connectBusy && model.connectCode == null && shell.connectToken.isBlank() && app.foldcade.language.rommNeedsAddress(model), model.connectRetry, model.connectOrigin)
            }.collect { (wanted, retry, _) -> rommPhone.want(wanted, retry) }
        }
        scope.launch(Dispatchers.Main.immediate) {
            snapshotFlow { homeShownNow && shell.model.connectOpen && shell.model.connectKind == app.foldcade.language.ConnectKind.Romm }
                .collectLatest { open ->
                    if (!open || shell.model.connectOrigin.isNotBlank()) return@collectLatest
                    shell.showNearbyRomm(null, searching = true)
                    val found = withContext(Dispatchers.IO) {
                        lanAddress(getSystemService(ConnectivityManager::class.java))?.hostAddress?.let { app.foldcade.romm.findNearbyRomm(it) }
                    }
                    shell.showNearbyRomm(found, searching = false)
                }
        }
        // A game several libraries have is one tile, and its copies' play counts on it.
        plays.historyIds = shell::historyIds
        plays.tileOf = shell::tileOf
        plays.usageGames = shell::usageGameIds
        // A game's cover is kept when it is played, so its history keeps showing it after it leaves.
        plays.onStarted = { tile -> keepPlayArt(tile, again = true) }
        shell.playSources = ::playSources
        shell.startPlayVisit = ::startPlayVisit
        shell.onStorageShown = storageHub::visible
        storageHub.refreshCapacity()
        shell.playTimeOf = ::playTimeOf
        shell.playFoundFor = ::playFoundFor
        shell.anyPlay = plays::hasPlay
        shell.playDaySessions = { date, game -> playHistory(game).daySessions(date).map { it.sessionId } }
        shell.playCalendar = { game -> playHistory(game).calendar(playToday()) }
        // Moving art is saved apart from the tiles, so a stop between the two is put right here.
        artChoices.adopt(shell.sameGroups()).takeIf { it != artChoices }?.let(::saveArtChoices)
        plays.onChanged = shell::notePlayChanged
        shell.onGameFanChanged = { if (shell.model.device != null) deviceControl.reconcile() }
        scope.launch(Dispatchers.Main.immediate) {
            snapshotFlow {
                val model = shell.model
                val key = (model.saveFix?.playerId ?: model.savePicker?.target?.playerId ?: model.saveSetup?.focus ?:
                    (model.settings?.inner as? app.foldcade.language.SettingsInner.Emulator)?.key)?.takeIf { homeShownNow }
                val pkg = shell.settingPackage(key)
                pkg to model.device?.packageName
            }.collectLatest { (pkg, _) ->
                if (pkg != null) shell.setFixStatus(pkg, deviceControl.setting(pkg, FixRequest.Status).status)
            }
        }
        scope.launch(Dispatchers.Main.immediate) {
            snapshotFlow {
                val model = shell.model
                val pkg = (model.settings?.inner as? app.foldcade.language.SettingsInner.EmulatorApp)?.packageName
                val fixes = model.device.launchFixes(pkg)
                if (homeShownNow && pkg != null && fixes.isNotEmpty()) Triple(pkg, fixes, model.device?.packageName) else null
            }.collectLatest { page ->
                // Update checks still on while Foldcade updates the emulator are tried again if it has closed,
                // and otherwise the row says they are still on.
                if (page != null) for (fix in page.second) {
                    val status = deviceControl.setting(page.first, FixRequest.Status, launchFix = fix).status
                    if (LaunchFixCopy.owed(fix, status, shell.model.fixStatuses[fix.id], shell.model.emulatorRelease(page.first).autoUpdate))
                        retryLaunchSetting(page.first, fix)
                    else shell.setFixStatus(fix.id, status)
                }
            }
        }
        // An emulator's page reads its RetroAchievements sign-in each time it opens.
        scope.launch(Dispatchers.Main.immediate) {
            snapshotFlow {
                val model = shell.model
                val pkg = (model.settings?.inner as? app.foldcade.language.SettingsInner.EmulatorApp)?.packageName
                pkg?.takeIf { homeShownNow && it in model.cheevosPackages() }?.let { Triple(it, model.cheevosUser, model.device?.packageName) }
            }.collectLatest { page -> if (page != null) cheevos.refresh(page.first) }
        }
        shell.onHokkaidoOpened = { scope.launch(Dispatchers.Main) { liveHome()?.showHokkaidoLink() } }
        shell.onRightOpened = { if (shell.model.device != null) deviceControl.refresh() }
        commandCenter = CommandCenter(
            store = store,
            scope = scope,
            load = { record ->
                awaitPlugins()
                plugins.metadataIds().firstNotNullOfOrNull { id -> plugins.fetchAchievements(id, record) }
            },
            showHome = {
                settingsPageActivity?.finish()
                shell.goHome()
            },
            busy = shell::holdsCommandCenter,
        )
        // A page that moved onto a command center, as when an app took the top while Settings was open, makes
        // that screen browse, as Start does there: the page, and any menu it opens, draws and takes keys and taps.
        scope.launch(Dispatchers.Main.immediate) {
            // Either order counts: the page moving onto the screen, or the screen turning into a command center under it.
            // Full pages only: a dialog alone draws over the command center and takes its keys without it.
            snapshotFlow { Panel.entries.filter { shell.model.fullPageOn(it.screen()) && store.session.surfaceOn(it) == Surface.CommandCenter } }
                .collect { panels ->
                    panels.forEach { panel ->
                        store.update { it.browse(panel) }
                        // Its idle timer, as Start's browse has, hands the screen back to the command center once the page has closed.
                        commandCenter.touch(panel)
                    }
                }
        }
        brightness = ScreenBrightness(this)
        // The Thor's own quick settings, or Android's, can move it too. The slider follows.
        brightness.observe(::refreshBrightness)
        refreshBrightness()
        refreshNoticeAccess()
        // Libraries report from their own threads. The shell hears them in order on the main one.
        val main = Handler(Looper.getMainLooper())
        plugins.activityListener = { libraryId, remoteKey, reported ->
            val receivedAt = SystemClock.elapsedRealtime()
            main.post {
                // The hand-back that upload settles always hears its result, so its waiting notice never fires late.
                if (reported is GameActivity.Synced) {
                    returnNotices.synced(libraryId, remoteKey, reported.result, System.currentTimeMillis())?.let(::postNotice)
                }
                // But an earlier emulator's upload finishing, even one that showed as waiting, puts no check on
                // the tile and no "synced" in the hero of a game whose current emulator keeps its saves here (§7.1).
                val shown = if (reported is GameActivity.Synced && shell.savesStayHere(libraryId, remoteKey)) GameActivity.Idle else reported
                val time = if (shown is GameActivity.Downloading) receivedAt else System.currentTimeMillis()
                val until = shell.noteActivity(libraryId, remoteKey, shown, time)
                if (reported.refreshesSaveHealth()) {
                    refreshUnsyncedSaves(libraryId, remoteKey)
                }
                if (until != null) {
                    main.postDelayed(
                        { shell.expireActivity(libraryId, remoteKey, until) },
                        Motion.durationSyncMark.toLong(),
                    )
                }
            }
        }
        rommPublish = RommPublish(
            read = {
                readRommPublish(
                    origin = store::rommOrigin,
                    platforms = plugins::platformDefinitions,
                    cacheRoot = ::rommCacheRoot,
                    dataRoot = ::rommDataRoot,
                )
            },
            apply = { request ->
                publishRommWiring(
                    request.origin,
                    store.restoreCredentials(credentials),
                    request.cacheRoot,
                    request.platforms,
                    // The manifest's FileProvider authority. The debug build's id ends in .debug.
                    contentAuthority = rommAuthority,
                    cachePath = rommCachePath(request.cacheRoot),
                    folderAuthority = rommFolderAuthority,
                    dataRoot = request.dataRoot,
                    artCacheRoot = rommPrivateRoot(),
                    saveBytes = SaveBytes { uri -> AndroidSaveDocuments(contentResolver).read(uri) },
                )
            },
        )
        registerReceiver(
            packageChanges,
            IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_DATA_CLEARED)
                addAction(Intent.ACTION_PACKAGE_CHANGED)
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addAction(Intent.ACTION_PACKAGE_RESTARTED)
                addAction(Intent.ACTION_PACKAGE_UNSTOPPED)
                addDataScheme("package")
            },
            RECEIVER_EXPORTED,
        )
        registerReceiver(
            playScreen,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            },
            RECEIVER_NOT_EXPORTED,
        )
        getSystemService(DisplayManager::class.java)?.registerDisplayListener(playDisplay, main)
        getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(rommReconnect)
        refreshCredentials()
        reloadInstalledApps()
        shell.setRecomps(app.foldcade.plugins.recomp.RecompCatalog.entries.map { it.setting() })
        refreshEmulatorApps()
        refreshApkPlugins()
        shell.setUpdateBuild(packageName, componentUpdates.selfEligible)
        componentUpdates.start()
        // This one read also serves both activities' initial resume.
        val initialSaveRefresh = refreshFoundSaveFolders(changed = false)
        pluginLoad.launch {
            playersLoaded.await()
            try {
                restoreMoonlightPins()
                restoreDroidDeckPins()
            } finally {
                perfMark("shelf-pins-ready")
                shelfPinsReady.complete(Unit)
            }
            refreshGameNative()
            readMoonlightShelf()
            readDroidDeckShelf()
            reloadInstalledApps()
        }
        pluginLoad.launch {
            prepareStartup(playersLoaded, launchReady, pluginsReady,
                onFailure = { Log.w("Foldcade", "Plugin preparation failed", it) },
            ) {
                try {
                    try {
                        perfMark("entries-start")
                        plugins.load(classLoader)
                        (plugins.player(PEANUTS_PLAYER) as? PeanutsRecompPlayer)?.resolveGame = plugins::peanutsGame
                        // Hokkaido reads a game folder's path from this app's found-folders provider, and no other app's.
                        (plugins.player(HokkaidoPlayer.ID) as? HokkaidoPlayer)?.libraryAuthority = libraryAuthority
                        perfMark("entries-end")
                    } finally {
                        playersLoaded.complete(Unit)
                    }
                    // Found ROM folders join the first scan, so their games never arrive in a second pass.
                    val rootsChanged = try {
                        perfMark("rom-roots-start")
                        romRootLook.withLock { lookForRomRoots() }.changed.also { perfMark("rom-roots-end") }
                    } finally {
                        startupRootsLooked.complete(Unit)
                    }
                    // Listing games needs entries, not save-folder providers or old ROM copies. Found
                    // folders whose access was turned off (Android restarts Foldcade then) still reload,
                    // so their games leave the board rather than stay as tiles that cannot open.
                    // A found folder deleted while Foldcade was closed leaves the set too, and its games with it.
                    if (libraryTrees().isNotEmpty() || store.foundRoots().isNotEmpty() || rootsChanged) reloadFolder(startup = true)
                } finally {
                    startupFoldersScheduled.complete(Unit)
                }
                prepareStartupSaves(saveFoldersReady, launchReady, initialSaveRefresh,
                    prepareLibraries = {
                        readRetroArchCores()
                        perfMark("save-cores-read")
                        moveRommDownloadsToSharedStorage()
                        perfMark("save-downloads-moved")
                        publishRomm()
                        perfMark("save-romm-published")
                        syncRomm()
                        perfMark("save-romm-sync-scheduled")
                    },
                    refreshHealth = { refreshUnsyncedSaves() },
                )
                pluginsReady.complete(Unit)
            }
            try {
                plugins.reopenDeferredSaveConflicts()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Unit
            }
            plugins.addSaveConflictListener {
                scope.launch(Dispatchers.Main.immediate) { onSaveConflicts?.invoke() }
            }
            withContext(Dispatchers.Main.immediate) { onSaveConflicts?.invoke() }
        }
        apkPluginBrokerReady.complete(Unit)
    }

    /** The activity refreshes the bottom screen when a library kept both saves. */
    var onSaveConflicts: (() -> Unit)? = null

    /** True while a game is being started, so a conflict waits until Foldcade is in front again. */
    @Volatile
    var suppressSaveConflict: Boolean = false

    private var androidNotices: List<FoldNotice> = emptyList()
    private var foldcadeNotices: List<FoldNotice> = emptyList()
    private val firmwareNoticeDismissals = FirmwareNoticeDismissals()

    /** The device's notifications, from [NoticeListener]. Main thread. */
    fun setAndroidNotices(notices: List<FoldNotice>) {
        androidNotices = notices
        publishNotices()
    }

    /** A notice of Foldcade's own. One with the same id replaces it. */
    fun postNotice(notice: FoldNotice) {
        if (!firmwareNoticeDismissals.allows(notice)) return
        foldcadeNotices = foldcadeNotices.filter { it.id != notice.id } + notice
        publishNotices()
    }

    /** Removes a notice; only explicit user actions suppress later optional BIOS guidance. */
    fun dismissNotice(id: String, byUser: Boolean = false) {
        componentUpdates.dismiss(listOf(id))
        if (id.startsWith(app.foldcade.language.UpdateCopy.updatedPrefix) || id.startsWith(app.foldcade.language.UpdateCopy.readyPrefix)) {
            componentUpdates.publishNotices()
            return
        }
        firmwareNoticeDismissals.dismiss(foldcadeNotices.firstOrNull { it.id == id }, byUser)
        playerChoiceNotices.remove(id)
        saveSetupNotices.dismiss(id)
        saveIncidentNotices.dismiss(id)
        if ((id.startsWith("foldcade:save-setup:") || id.startsWith("foldcade:save-incident:"))) {
            publishNotices()
            return
        }
        if (foldcadeNotices.any { it.id == id }) {
            foldcadeNotices = foldcadeNotices.filter { it.id != id }
            publishNotices()
            return
        }
        NoticeListener.connected?.cancelNotification(id)
    }

    fun clearNotices() {
        componentUpdates.dismiss(foldcadeNotices.filter { it.dismissable }.map { it.id })
        foldcadeNotices.filter { it.dismissable }.forEach { firmwareNoticeDismissals.dismiss(it, byUser = true) }
        saveSetupNotices.clear()
        saveIncidentNotices.clear()
        foldcadeNotices = foldcadeNotices.filter { !it.dismissable }
        publishNotices()
        NoticeListener.connected?.cancelAllNotifications()
    }

    internal fun replaceUpdateNotices(notices: List<FoldNotice>) {
        foldcadeNotices = foldcadeNotices.filterNot { it.id.startsWith(app.foldcade.language.UpdateCopy.updatedPrefix) || it.id.startsWith(app.foldcade.language.UpdateCopy.readyPrefix) } + notices
        publishNotices()
    }

    /**
     * Whether R1 asks for notification access. Right after the user grants it,
     * Android may not have bound the listener yet, so this asks it to.
     */
    fun refreshNoticeAccess() {
        val granted = NoticeListener.granted(this)
        shell.setNoticeAccess(ask = !granted)
        if (granted && NoticeListener.connected == null) {
            NotificationListenerService.requestRebind(NoticeListener.component(this))
        }
    }

    private fun publishNotices() {
        val now = System.currentTimeMillis()
        // RomM waiting for a sign-in stands in R1 until it is signed in. Nothing else would say its saves wait.
        val signIn = if (shell.model.rommSignIn) listOf(app.foldcade.language.rommSignInNotice(rommSignInSince ?: now.also { rommSignInSince = it })) else {
            rommSignInSince = null
            emptyList()
        }
        shell.setNotices(orderedNotices(signIn + foldcadeNotices + androidNotices + saveSetupNotices.notices(now) + saveIncidentNotices.notices(now)))
    }

    /** When RomM began waiting for a sign-in, so its notice keeps its place among the others. */
    private var rommSignInSince: Long? = null

    /** Reads the level and the write access again. Resume calls this after Android's access page. */
    fun refreshBrightness() {
        shell.setBrightness(brightness.level(), brightness.allowed())
    }

    /** Home and Storage classify the same launcher entries with the same player list. */
    internal suspend fun scanInstalledApps(): Pair<List<LaunchableApp>, Set<String>> {
        val apps = InstalledAppCatalog(packageManager, packageName).list()
        val apkPlayers = discoverApkPlugins(packageManager).map { it.packageName }
        // Player entry metadata is enough. Save preparation and library scans can continue independently.
        playersLoaded.await()
        return apps to (plugins.playerPackageNames() + apkPlayers)
    }

    /** MAIN / LAUNCHER list. Package add, remove, and change call this again. */
    fun reloadInstalledApps() {
        scope.launch {
            val (apps, players) = scanInstalledApps()
            // Checked as a launch checks them: an emulator may hide its launcher entry.
            val installedPlayers = players.filterTo(HashSet(), ::packageInstalled)
            nameOwnRecompApps(plugins.playerIds().mapNotNull(plugins::player), installedPlayers)
            withContext(Dispatchers.Main.immediate) {
                if (::shell.isInitialized) {
                    shell.setInstalledApps(apps, players, installedPlayers)
                    storageHub.refreshAppKinds(apps)
                }
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::music.isInitialized) music.onTrimMemory(level)
    }

    private val composedPaints = mutableMapOf<Pair<Int, Int?>, FoldPaint>()

    /**
     * Checks the SteamGridDB key, typed or sent from the phone, with one search, then keeps
     * it in the credential store. A refused or unreachable key leaves the form open with a note.
     */
    internal fun saveArtKey() {
        val key = shell.connectToken.trim()
        if (key.isEmpty()) return
        val ticket = shell.beginSetupValidation() ?: return
        scope.launch {
            try {
                val accepted = checkSteamGridDbKey(key)
                if (accepted != true) {
                    withContext(Dispatchers.Main.immediate) {
                        if (shell.setupValidationCurrent(ticket)) {
                            shell.showConnectNote(if (accepted == false) Copy.artKeyRefused else Copy.artKeyUnreachable)
                        }
                    }
                    return@launch
                }
                editCredentials {
                    if (!withContext(Dispatchers.Main.immediate) { shell.setupValidationCurrent(ticket) }) return@editCredentials
                    val saved = try {
                        credentials.put(
                            SteamGridDb.CREDENTIAL_ID,
                            SteamGridDb.CREDENTIAL_KEY,
                            Credential.ApiToken(key),
                        )
                        true
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        false
                    }
                    if (saved) {
                        steamGridDbKey = key
                        art.forgetMisses()
                    }
                    withContext(Dispatchers.Main.immediate) {
                        if (saved) shell.setArtKeySaved(true)
                        if (shell.setupValidationCurrent(ticket)) {
                            if (saved) shell.closeConnect() else shell.showConnectNote(Copy.artKeyUnreachable)
                        }
                    }
                }
            } finally {
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    shell.finishSetupValidation(ticket)
                }
            }
        }
    }

    /**
     * The SteamGridDB form's phone page. It listens only while that form is open on a shown
     * screen; a key that arrives goes into the form and is checked at once.
     */
    internal val keyDrop by lazy {
        KeyDropHost(
            connectivity = getSystemService(ConnectivityManager::class.java),
            scope = scope,
            colors = {
                val theme = paintFor(shell.model.themeIndex).theme
                app.foldcade.language.KeyDropPage.Colors(
                    background = KeyDropHost.hex(theme.background),
                    surface = KeyDropHost.hex(theme.surface),
                    text = KeyDropHost.hex(theme.onBackground),
                    muted = KeyDropHost.hex(theme.muted),
                    accent = KeyDropHost.hex(theme.focus),
                )
            },
            onKey = { key ->
                // The newest key wins: a different one retires a check of a typed key still running.
                if (shell.model.connectOpen && shell.model.connectKind == app.foldcade.language.ConnectKind.ArtKey) {
                    shell.editToken(key)
                    saveArtKey()
                }
            },
        )
    }

    /** RetroAchievements, signed in once and handed to the emulators by Foldcade Thor. */
    internal val cheevos by lazy {
        val app = this
        CheevosHost(object : CheevosHostEnv {
            override val scope get() = app.scope
            override val shell get() = app.shell
            override val credentials get() = app.credentials
            override val version get() = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull()
            override suspend fun editCredentials(block: suspend () -> Unit) = app.editCredentials(block)
            override suspend fun cheevos(method: String, pkg: String, user: String?, token: String?) =
                deviceControl.cheevos(method, pkg, user, token)
        })
    }

    internal val rommPhone by lazy {
        RommPhoneHost(getSystemService(ConnectivityManager::class.java), scope, colors = {
            val theme = paintFor(shell.model.themeIndex).theme
            app.foldcade.language.KeyDropPage.Colors(
                KeyDropHost.hex(theme.background), KeyDropHost.hex(theme.surface), KeyDropHost.hex(theme.onBackground),
                KeyDropHost.hex(theme.muted), KeyDropHost.hex(theme.focus),
            )
        }, onAddress = address@{ origin ->
            val home = homes.values.firstNotNullOfOrNull { it.get()?.takeIf { home -> home.shellVisible } } ?: return@address null
            home.beginRommFromPhone(origin)
            val visit = shell.connectVisit
            val revision = shell.connectOriginRevision
            // RomM returns /pair/device?user_code=<public user_code>. The device_code and access token
            // stay in the existing polling flow, never in the LAN response:
            // https://github.com/rommapp/romm/blob/5.4.1/backend/utils/device_auth.py
            val model = snapshotFlow { shell.model }.first { model ->
                !homeShownNow || !shell.deviceCodeFormCurrent(visit, revision) || model.connectCode != null || model.connectRetry
            }
            if (homeShownNow && shell.deviceCodeFormCurrent(visit, revision)) model.connectCode?.url?.let { app.foldcade.romm.rommPhoneApprovalUrl(origin, it) } else null
        })
    }

    /** True while any Home screen is shown, for what runs only then. */
    private var homeShownNow by mutableStateOf(false)

    fun paintFor(themeIndex: Int): FoldPaint = composedPaints.getOrPut(themeIndex to shell.model.iconThemeIndex) {
        val base = themePacks.getOrNull(themeIndex - 1)
        val override = shell.model.iconThemeIndex?.let { themePacks.getOrNull(it - 1) }
        val composition = app.foldcade.language.ThemeComposition(base?.resources, override?.resources, packaged?.resources)
        val slots = (composition.base?.icons?.keys.orEmpty() + composition.iconProvider?.icons?.keys.orEmpty() + composition.fallback?.icons?.keys.orEmpty()).toSet()
        val paint = base?.paint ?: FoldPaint(builtInTheme())
        val icons = if (shell.model.iconThemeIndex == 0) emptyMap() else slots.associateWith(composition::iconCandidates)
        paint.copy(icons = icons)
    }

    fun backgroundFor(motion: BackgroundMotion): app.foldcade.language.ThemeScene? =
        themePacks.firstNotNullOfOrNull { it.resources.scenes[motion] }

    fun refreshCredentials() {
        scope.launch {
            credentialGate.withLock { loadSignedIn() }
        }
    }

    suspend fun editCredentials(block: suspend () -> Unit) {
        credentialGate.withLock { block() }
    }

    private suspend fun loadSignedIn() {
        val romm = readRommRecovery(store.restoreCredentials(credentials), store.rommOrigin())
        val ids = try {
            credentials.pluginIds()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptySet()
        }
        // The art key and RetroAchievements are not libraries. RomM has its own connection row.
        val others = ids
            .filter { it != SteamGridDb.CREDENTIAL_ID && it != RommCredentials.PLUGIN_ID && it != CheevosCredentials.ID }
            .map { SignedInBackend(it, backendLabel(it)) }
        val artKey = lookupOrUnreadable(credentials, SteamGridDb.CREDENTIAL_ID, SteamGridDb.CREDENTIAL_KEY)
        steamGridDbKey = ((artKey as? CredentialLookup.Present)?.credential as? Credential.ApiToken)?.value
        val recovery = romm.copy(backends = romm.backends + others)
        val cheevosUser = cheevos.load()
        withContext(Dispatchers.Main.immediate) {
            shell.setArtKeySaved(steamGridDbKey != null)
            shell.setCheevosUser(cheevosUser)
            shell.applyRecovery(recovery)
            publishRomm()
        }
    }

    /**
     * Installs or clears [app.foldcade.plugins.romm.RommPlugins].
     * Reads the saved origin, then the host platform list, then the cache directory.
     * A later call supersedes an earlier one. The same origin, cache, and platforms
     * leave the current wiring in place.
     */
    /** Shortcuts and the stored list. A failure leaves the shelf tiles already there. */
    /**
     * One GameNative refresh at a time. Each reads the .steam games when its turn comes, so a
     * refresh started before a folder was forgotten cannot finish last with that folder's games.
     */
    private val gameNativeRefresh = Mutex()

    // Reuse the last snapshot when a folder scan or pin change only reroutes exports.
    private val installedGameNative by lazy { InstalledGameNative(File(filesDir, "gamenative/installed.txt")) }

    private suspend fun refreshGameNative(): Unit = gameNativeRefresh.withLock {
        refreshGameNativeNow()
    }

    private suspend fun refreshGameNativeNow() {
        val library = plugins.library(GameNativeLibrary.ID) as? GameNativeLibrary ?: return
        Shelf.gameNativeInstalled = gameNativePackagePresent()
        val files = steamFiles
        try {
            if (!packageInstalled(GameNativePlayer.VANILLA_PACKAGE)) installedGameNative.accept(emptyList())
            val reported = refreshGameNativeCatalog(this, library, File(filesDir, "gamenative/catalog.txt"), files.route.gameNative, installedGameNative.games)
            withContext(Dispatchers.Main.immediate) {
                if (reported.releasesRestore(files.reported, libraryTrees().isNotEmpty()) && Shelf.gameNativeInstalled && store.restoreFolders().isEmpty()) shell.reportRestoreSources(setOf("gamenative"))
                if (reported.settles(files.reported, libraryTrees().isNotEmpty())) shell.settleGameNative()
                shell.noteShelfChanged()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Unit
        }
    }

    // Both displays resume together. Keep the device wait outside the folder/pin merge lock
    // so the first scan can restore the saved list even during a slow root read.
    private val gameNativeProbe = Mutex()
    private var nextGameNativeProbe = 0L

    fun refreshGameNativeShelf(force: Boolean = false) {
        pluginLoad.launch {
            playersLoaded.await()
            gameNativeProbe.withLock {
                val now = android.os.SystemClock.elapsedRealtime()
                val reply = if (force || now >= nextGameNativeProbe) {
                    nextGameNativeProbe = now + 30_000L
                    deviceControl.gameNativeGames()
                } else null
                // Android pins can change even when the installed-game check is throttled.
                gameNativeRefresh.withLock {
                    try {
                        installedGameNative.accept(reply)
                    } catch (_: java.io.IOException) {
                        // Keep the previous durable list until the next refresh.
                    }
                    refreshGameNativeNow()
                }
            }
        }
    }

    fun acceptedGameNativePin(packageName: String, shortcutId: String) {
        val pin = app.foldcade.plugins.gamenative.gameNativeShortcut(packageName, shortcutId, null, true, true) ?: return
        pluginLoad.launch {
            pluginsReady.await()
            refreshGameNative()
            val game = (plugins.library(GameNativeLibrary.ID) as? GameNativeLibrary)?.confirmed()
                ?.firstOrNull { it.appId == pin.appId && it.shortcutPackage == packageName } ?: pin
            withContext(Dispatchers.Main.immediate) { shell.placeGameNativePin("gamenative.${game.remoteKey}") }
        }
    }

    /** `getPackageInfo` on the GameNative package list. Not a query of every package. */
    private fun gameNativePackagePresent(): Boolean =
        GameNativePlayer.PACKAGES.any(::packageInstalled)

    private fun packageInstalled(name: String): Boolean = playerPackageInstalled(name)

    private suspend fun restorePlayerSaveFolders() {
        for (id in plugins.playerIds()) {
            val player = plugins.player(id) ?: continue
            if (player !is SaveFolderHolder) continue
            val uri = playerSaveFolder(player) ?: continue
            if (!isDataBridge(uri) || holdsSaveBridge(uri)) player.bindSaveFolder(uri)
        }
        findPlayerSaveFolders()
        refreshHostedFolders()
        contentResolver.notifyChange(DocumentsContract.buildRootsUri(hostedAuthority), null, false)
    }

    private val receiptSpots = ConcurrentHashMap<Game, Pair<Player, List<SaveSpot>>>()

    /** A receipt concerns the bytes in the working copy, never just a held library snapshot. */
    private val receiptRefreshes = java.util.concurrent.ConcurrentHashMap<Pair<String, String>, Job>()

    /**
     * [refreshSaveReceipt] without waiting for it. The receipt only words the hero's save line, and
     * reading it can wait behind RomM's sync of the same game, so a launch or return never holds the
     * save flow for it. A newer refresh of the same game replaces one still running.
     */
    internal fun refreshSaveReceiptSoon(game: Game, player: Player, spots: List<SaveSpot>) {
        val key = game.backendId to game.remoteKey
        val job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) { refreshSaveReceipt(game, player, spots) }
        receiptRefreshes.put(key, job)?.cancel()
        job.invokeOnCompletion { receiptRefreshes.remove(key, job) }
        job.start()
    }

    internal suspend fun refreshSaveReceipt(game: Game, player: Player, spots: List<SaveSpot>) {
        receiptSpots[game] = player to spots
        val destination = try {
            val backend = plugins.library(game.backendId) ?: return
            withContext(Dispatchers.IO) { readSaveReceipt(playerSaves, backend, game, spots) }
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (_: Exception) { app.foldcade.language.OffDeviceFact.Unknown }
        withContext(Dispatchers.Main.immediate) { shell.setSaveDestination(game, destination, player, spots.singleOrNull()) }
    }

    /**
     * Resolve only Home games with held saves, using current bindings and local ROMs. Let a launch through between games.
     * [games] narrows a [libraryId] pass to those games' remote keys.
     */
    private suspend fun refreshHomeSaveReceipts(libraryId: String? = null, games: Set<String>? = null) = withContext(Dispatchers.IO) {
        val routes = withContext(Dispatchers.Main.immediate) {
            shell.protectionRoutes().mapNotNull { route -> shell.savePlayer(route)?.let { route to it } }
        }
        val seen = mutableSetOf<Pair<String, String>>()
        // Reading a Switch player's account goes through its own provider and takes seconds. It is the same
        // for each of its games in one folder, so the pass reads it once for all of them.
        val edenReads = HashMap<Pair<String, String?>, EdenSaveAccess>()
        for ((route, player) in routes) for (game in (listOf(route.saves) + route.servers).distinct()) {
            if (libraryId != null && game.backendId != libraryId || games != null && game.remoteKey !in games) continue
            if (!seen.add(game.backendId to game.remoteKey)) continue
            saveFlow.withLock {
                // A launch may have run since the routes were read and picked another player for this game; its
                // receipt is newer, so this pass leaves the game alone rather than replace it with the old player's.
                val current = withContext(Dispatchers.Main.immediate) { shell.savePlayer(route) }
                if (current?.id != player.id) return@withLock
                // Read under the lock: a launch or return between games updates the map under it.
                val prior = if (receiptSpots.containsKey(game)) game
                    else receiptSpots.keys.firstOrNull { it.backendId == game.backendId && it.remoteKey == game.remoteKey } ?: game
                val eden = { edenReads.getOrPut(player.id to player.saveDeclarations(game).singleOrNull()?.locationUri) { playerSaves.edenSaveAccess(player, game) } }
                refreshHomeSaveReceipt(route, player, game, prior, eden)
            }
        }
    }

    private suspend fun refreshHomeSaveReceipt(route: GameRoute, player: Player, game: Game, prior: Game, eden: () -> EdenSaveAccess) {
        val backend = plugins.library(game.backendId) ?: return
        // An open GBA DS or RetroDS holds its battery, and its return reads it. A check now only finds the app open,
        // which is not a save that isn't syncing: keep what the last read found.
        if (player is app.foldcade.plugins.gbads.DualScreenPlayer && dsRunning(player.app) == true) return
        val previous = receiptSpots[prior]
        var target: LaunchTarget? = null
        suspend fun local(): LaunchTarget? = target ?: (if (player is app.foldcade.plugins.gbads.DualScreenPlayer &&
            route.play.backendId == LocalFolderBackend.ID) plugins.ensureLocal(route.play.backendId, route.play)
            else app.foldcade.plugins.romm.cachedRommSaveTarget(backend, game)
                ?: if (route.play.backendId == LocalFolderBackend.ID) plugins.ensureLocal(route.play.backendId, route.play) else null)
            .also { target = it }
        val spots = try {
            resolveReceiptSpots(playerSaves, backend, game, player, cached = previous?.takeIf { it.first.id == player.id }?.second,
                eden = { if (player.usesSwitchAccounts) eden() else null }) { local() }
        } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { null }
        if (spots == null) {
            if (previous == null) return // No held save or prior receipt: no per-game Main hop or state write.
            receiptSpots.remove(prior, previous)
            withContext(Dispatchers.Main.immediate) { shell.setSaveDestination(game, app.foldcade.language.OffDeviceFact.Unknown) }
            return
        }
        val reachable = spots.isNotEmpty() && player.saveDeclarations(game).all { declaration -> spots.any { it.slot == declaration.slot } }
        // Keep the reason a launch or return found. A bare unreachable reads as an unreadable game ID.
        val issue = if (reachable) RefreshSpot.Reason(null) else try {
            if (player.usesSwitchAccounts) RefreshSpot.Reason(playerSaves.unresolvedEdenSpot(player, game, eden()))
            else local()?.let { target -> refreshSpotIssue(player, game, target) } ?: RefreshSpot.Reason(null)
        } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { RefreshSpot.Reason(null) }
        receiptReachability(reachable, issue)?.let { note ->
            withContext(Dispatchers.Main.immediate) { shell.noteSaveReachable(game, player.id, reachable, note.spot, keepKnownSpot = true) }
        }
        // Its caller holds the save flow; a receipt can wait on RomM's sync of the game, so it reads later.
        refreshSaveReceiptSoon(game, player, spots)
    }

    /** Why a game Home refreshed has no save place. */
    private fun refreshSpotIssue(player: Player, game: Game, target: LaunchTarget): RefreshSpot {
        val uri = (target as? LaunchTarget.ContentUri)?.uri ?: (target as? LaunchTarget.SharedFile)?.uri
        if (player is app.foldcade.plugins.armsx2.ArmsX2Player && uri != null) {
            when (val card = playerSaves.armsX2CardState(player, game, uri)) {
                is app.foldcade.api.plugin.SaveSyncState.NeedsSetup -> return RefreshSpot.Reason(
                    app.foldcade.language.SpotFact.Unresolved(app.foldcade.language.SpotIssue.CardNotFolder, card.steps))
                app.foldcade.api.plugin.SaveSyncState.Syncing -> return RefreshSpot.SetUpAtLaunch
                null -> Unit
            }
        }
        return RefreshSpot.Reason(playerSaves.unresolvedSpot(player, game, target))
    }

    internal val saveProtection by lazy { SaveProtectionStore(filesDir.toPath().resolve("save-protection")) }
    internal val saveIncidentCopies by lazy {
        SaveIncidentCopies(playerSaves, plugins, saveProtection, store::rommOrigin, background = BackgroundUploads(
            launch = { work -> scope.launch { work() } },
            withSaveFlow = { work -> saveFlow.withLock { work() } },
            recorded = ::resumeSaveRepairs,
        ), outsideBackup = { game, player ->
            scope.launch(Dispatchers.Main.immediate) {
                postNotice(FoldNotice("outside-save:${game.remoteKey}:${player.id}", game.label,
                    app.foldcade.language.SaveProtectionCopy.outsideBackup(player.displayName), postedMillis = System.currentTimeMillis()))
            }
        })
    }
    internal val saveProbes by lazy { SaveProbes(this, playerSaves, saveProtection, ::playerSaveFolder, saveIncidentCopies,
        sharedTarget = sharedPaths::target, rommMedia = ::rommSharedRoot,
        hostedCardOpens = hostedCardOpens, duckStationRomOpens = duckStationRomOpens,
        edenReadsAllowed = ::edenSaveReadsAllowed) }
    internal val saveRegression by lazy {
        SaveRegression(playerSaves, saveProtection, baseline = { game, slot, folder ->
            val library = plugins.library(game.backendId)
            app.foldcade.plugins.romm.rommSyncedSave(library, game, slot, SAVE_ZIP_LIMIT)?.let { inspectSave(it, folder) }
                ?: SaveInspection(null, null).takeIf { library?.saveReceipts(game)?.containsKey(slot) == true }
        })
    }
    private val saveRepair by lazy {
        SaveRepair(saveProtection, { repairWork(it) }, changed = { publishSaveProtection(emptyMap(), replace = false) })
    }

    internal fun associateSaveRepair(player: Player, subject: app.foldcade.language.SaveIncidentGame) {
        val target = subject.targetUri
        if (player.probesContentSaves && target != null) {
            val key = player.saveFolderId()
            val id = homeGameId(subject.libraryId, subject.gameId)
            val incident = saveProtection.incident("WrongFolder:$key:$id")
            if (incident?.besideGame == true) {
                val previous = incident.subject
                if (previous == null || previous.romFileName == null && previous.targetUri == target) {
                    val origin = subject.origin.takeIf { app.foldcade.plugins.romm.supportsRommRepair(plugins.library(subject.libraryId)) }
                    val romName = playerSaves.romDisplayName(target)
                    saveProtection.put(incident.copy(subject = subject.copy(origin = origin, romFileName = romName)))
                }
            }
        }
        if (player is app.foldcade.plugins.dolphin.DolphinPlayer && subject.targetUri != null) {
            val gameId = homeGameId(subject.libraryId, subject.gameId)
            val scoped = saveProtection.incident("WrongFolder:${player.saveFolderId()}:$gameId")
            if (scoped?.dolphinCustomCard == true && scoped.subject == null)
                saveProtection.put(scoped.copy(subject = subject))
        }
        if (player is HostedSaveFolder || subject.targetUri == null || !app.foldcade.plugins.romm.supportsRommRepair(plugins.library(subject.libraryId))) return
        val incident = saveProtection.incident("WrongFolder:${player.saveFolderId()}") ?: return
        if (incident.live != null && incident.repair == app.foldcade.language.RepairState.NotStarted && incident.subject == null)
            saveProtection.put(incident.copy(subject = subject))
    }

    internal suspend fun advanceSaveRepair(id: String, start: Boolean = false,
        choice: Pair<app.foldcade.language.RepairState.Choosing, app.foldcade.language.SaveConflictAction>? = null,
        confirmedAtMillis: Long? = null): app.foldcade.language.SaveIncident? =
        withContext(Dispatchers.IO) {
            awaitPlugins()
            saveFoldersReady.await()
            saveFlow.withLock {
                if (confirmedAtMillis != null) withContext(Dispatchers.Main.immediate) { confirmRepairPlayerClosed(id, confirmedAtMillis) }
                val done = saveRepair.advance(id, start, choice)
                val subject = done?.subject
                val player = subject?.playerId?.let(plugins::player)
                if (subject != null && player != null) {
                    refreshSaveProtection(player, flowHeld = true)
                    // Publish after the binding update invalidates the receipt for the old folder.
                    val game = subject.game()
                    val spots = try {
                        subject.targetUri?.let { playerSaves.spots(player, game, LaunchTarget.ContentUri(it)) }
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { null }
                    if (spots != null) {
                        refreshSaveReceipt(game, player, spots)
                    }
                } else publishSaveProtection(emptyMap(), replace = false)
                done
            }
        }

    internal fun resumeSaveRepairs() {
        if (!::plugins.isInitialized || !::shell.isInitialized) return
        scope.launch {
            for (incident in saveProtection.incidents()) {
                when (incident.repair) {
                    app.foldcade.language.RepairState.Keeping, app.foldcade.language.RepairState.Rebinding,
                    is app.foldcade.language.RepairState.WaitingForClose, is app.foldcade.language.RepairState.WaitingForRomm,
                    is app.foldcade.language.RepairState.Placing, app.foldcade.language.RepairState.Done ->
                        advanceSaveRepair(incident.id)?.let { repairFinished(it) }
                    else -> Unit
                }
            }
        }
    }

    /** Active sessions and Android handoffs still take precedence over a confirmation in Fix. */
    internal fun repairHasRunningTask(packageName: String): Boolean =
        packageName in runningGames.holdingPackages() ||
            (externalPlay.sessionId != null && externalPlay.packageName == packageName) ||
            Panel.entries.any { store.session.externalOn(it)?.id == "android:$packageName" }

    private fun confirmRepairPlayerClosed(id: String, confirmedAtMillis: Long) {
        val incident = saveProtection.incident(id) ?: return
        if (incident.repair !is app.foldcade.language.RepairState.WaitingForClose || launchWork.active || launchWork.waitingToLight) return
        val subject = incident.subject ?: return
        val player = plugins.player(subject.playerId) ?: return
        val installed = player.packageNames.filter(::packageInstalled)
        val repairPackage = subject.packageName?.takeIf { it in installed } ?: installed.singleOrNull()
        for (name in installed) {
            if (name in closingPlayers) continue
            val fallback = incident.openedAtMillis.takeIf { (player is RetroArchPlayer || incident.besideGame) && name == repairPackage }
            repairPlayerHolds.confirmClosed(name, fallback, confirmedAtMillis, hasRunningTask = repairHasRunningTask(name))
        }
    }

    internal suspend fun repairFinished(incident: app.foldcade.language.SaveIncident) = withContext(Dispatchers.Main.immediate) {
        val subject = incident.subject ?: return@withContext
        val live = if (incident.besideGame) incident.bound.takeIf { incident.automaticDone } else incident.live
        if (live != null) postNotice(app.foldcade.language.FoldNotice("foldcade:fixed:${incident.id}",
            app.foldcade.language.SaveProtectionCopy.fixed(subject.label), app.foldcade.language.saveFixRestoredCopy(incident, live.label),
            postedMillis = System.currentTimeMillis()))
        if (shell.model.saveFix?.incidentId != incident.id) return@withContext
        val home = homes.values.mapNotNull { it.get() }.firstOrNull { it.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }
        if (!incident.besideGame) home?.continueRepairedLaunch(incident)
    }

    internal fun cachedSaveSpots(player: Player): Map<Game, List<SaveSpot>> = receiptSpots
        .filterValues { it.first.saveFolderId() == player.saveFolderId() }.mapValues { it.value.second }

    internal suspend fun refreshSaveProtection(player: Player? = null, flowHeld: Boolean = false, hasKnownSave: Boolean = false) {
        if (player != null) {
            if (!flowHeld) return saveFlow.withLock { refreshSaveProtection(player, flowHeld = true, hasKnownSave = hasKnownSave) }
            val location = withContext(Dispatchers.IO) {
                if ((player is SaveFolderHolder || player is FlycastPlayer || player is M64PlusPlayer) && player.packageNames.any(::packageInstalled)) refreshLocation(player, hasKnownSave) else null
            }
            publishSaveProtection(location?.let { mapOf(player.saveFolderId() to it) }.orEmpty(), replace = false)
            return
        }
        check(!flowHeld)
        withContext(Dispatchers.IO) {
            protectionSweep.refresh(
                players = {
                    val routes = withContext(Dispatchers.Main.immediate) {
                        shell.protectionRoutes().mapNotNull { route -> shell.savePlayer(route)?.let { it.saveFolderId() to route.saves } }
                    }
                    // A library may hash held files to report its slots. Yield the flow between games too.
                    val known = mutableSetOf<String>()
                    for ((key, game) in routes) {
                        if (key in known || hasKnownSave) continue
                        val held = saveFlow.withLock {
                            try { plugins.saves(game.backendId, game).slots.isNotEmpty() }
                            catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { false }
                        }
                        if (held) known.add(key)
                    }
                    plugins.playerIds().mapNotNull(plugins::player)
                        .filter { (it is SaveFolderHolder || it is FlycastPlayer || it is M64PlusPlayer) && it.packageNames.any(::packageInstalled) }.distinctBy { it.saveFolderId() }
                        .associate { it.saveFolderId() to (it to (hasKnownSave || it.saveFolderId() in known)) }
                },
                probe = { (picked, known) -> refreshLocation(picked, known) },
                publish = { publishSaveProtection(it, replace = true) },
                receipts = {
                    perfMark("save-receipts-start")
                    refreshHomeSaveReceipts()
                    perfMark("save-receipts-end")
                },
            )
        }
    }

    private fun refreshLocation(player: Player, known: Boolean) =
        try { saveProbes.refresh(player, known) }
        catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { null }

    internal suspend fun publishSaveGate(player: Player, reading: app.foldcade.language.ProbeSnapshot?) {
        val locations = reading?.let { mapOf(player.saveFolderId() to saveProbes.location(player, it)) }.orEmpty()
        publishSaveProtection(locations, replace = false)
    }

    private suspend fun publishSaveProtection(locations: Map<String, app.foldcade.language.LocationFact>, replace: Boolean) = withContext(Dispatchers.Main.immediate) {
        val incidents = saveProtection.incidents()
        if (!replace) protectionSweep.published(locations)
        shell.setSaveProtection(locations, incidents, replace, saveProbes.duckStationConfigReadable)
        saveIncidentNotices.update(incidents)
        publishNotices()
        shell.model.saveFix?.let { page ->
            incidents.firstOrNull { it.id == page.incidentId }?.let { refreshSaveFixDetails(it) }
        }
    }

    internal suspend fun refreshSaveFixDetails(incident: app.foldcade.language.SaveIncident) {
        val destinations = withContext(Dispatchers.IO) { saveIncidentCopies.destinations(incident.staged) }
        withContext(Dispatchers.Main.immediate) {
            val current = saveProtection.incident(incident.id) ?: return@withContext
            if (current.staged != incident.staged) return@withContext
            val closePackage = repairClosePackage(current)
            val mustQuit = current.repair is app.foldcade.language.RepairState.WaitingForClose &&
                current.subject?.playerId?.let(plugins::player)?.packageNames.orEmpty().any { name ->
                    name != closePackage && repairHasRunningTask(name) && !repairPackageStopped(name)
                }
            shell.updateSaveFix(incident.id) { it.copy(mustQuitInEmulator = mustQuit, stagedDestinations = destinations) }
        }
    }

    /** A restored Android task may still hold a game even though its Paused tile is gone. */
    internal fun repairClosePackage(incident: app.foldcade.language.SaveIncident): String? {
        if (incident.repair !is app.foldcade.language.RepairState.WaitingForClose) return null
        val bootAt = bootAtMillis()
        return incident.subject?.playerId?.let(plugins::player)?.packageNames?.filter { name ->
            (name in runningGames.holdingPackages() || store.repairPlayerOpenedAt(name)?.let { it >= bootAt } == true) &&
                name !in closingPlayers && canClearTask(name) && !repairPackageStopped(name) &&
                packageManager.getLaunchIntentForPackage(name) != null
        }?.singleOrNull()
    }

    /** Called by discovery on resume and again at launch. A saved choice always wins. */
    internal suspend fun refreshPeanuts(player: PeanutsRecompPlayer): Set<String>? = withContext(Dispatchers.IO) {
        val installed = verifiedPeanuts()?.firstInstallTime ?: return@withContext null
        val key = player.saveFolderId()
        if (store.playerSaveFolder(key) == null) {
            val uri = peanutsSaveRoot(Environment.getExternalStorageDirectory(), packageName,
                AllFilesAccess(this@FoldcadeApp).granted())
            if (uri != null && PeanutsRecompPlayer.isSaveFolder(playerSaves.peanutsFolder(uri))) {
                withContext(Dispatchers.Main.immediate) {
                    if (store.playerSaveFolder(key) == null) {
                        store.setPlayerSaveFolder(key, uri)
                        player.bindSaveFolder(uri)
                        notifyPeanutsRoots()
                        shell.refreshPlayerSaves()
                    }
                }
            }
        }
        val folder = playerSaveFolder(player)
        val entries = folder?.let { playerSaves.peanutsFolder(it).list("") }
        val seen = entries.orEmpty().mapNotNullTo(peanutsShortcuts().toMutableSet(), PeanutsRecompPlayer::builtTitle)
        val built = store.rememberPeanutsBuilds(installed, seen)
        if (built.isNotEmpty()) peanutsSetup.clean()
        built
    }

    private val saveFolderFindLock = Mutex()
    private val saveFolderStarts = ConcurrentHashMap<String, String>()

    // A temporary route is valid only for the choice it was resolved against.
    private val saveRoutes = ConcurrentHashMap<String, Pair<String, String>>()
    private fun routedFolder(key: String, saved: String?): String? =
        saveRoutes[key]?.takeIf { it.first == saved }?.second ?: saved

    private suspend fun bindFlycast(player: FlycastPlayer) = withContext(Dispatchers.Main.immediate) {
        if (player.bindBridge(flycastFolder(dataGrant()))) shell.noteStorageSaveSyncChanged()
    }

    private suspend fun bindM64(player: M64PlusPlayer) = withContext(Dispatchers.IO) {
        val pkg = player.packageName.takeIf(::packageInstalled)
        val offered = pkg != null && pkg in deviceControl.state?.savePackages.orEmpty() && linkedAppData() != null
        val next = pkg?.takeIf { offered }?.let { runCatching { m64Location(player, it) }.getOrNull() }
        withContext(Dispatchers.Main.immediate) {
            if (player.bind(next, offered)) {
                shell.refreshPlayerSaves()
                shell.noteStorageSaveSyncChanged()
            }
        }
    }

    internal suspend fun routeSaveFolder(player: Player) {
        if (player is M64PlusPlayer) return bindM64(player)
        if (player is Swap2NativePlayer) return withContext(Dispatchers.Main.immediate) {
            bindSwap2(player)
        }
        if (player is FlycastPlayer) return bindFlycast(player)
        if (player !is SaveFolderHolder || player is HokkaidoPlayer || player is PeanutsRecompPlayer) return
        val saved = if (player is EdenPlayer) installedEdenPackage(player, ::packageInstalled)?.let(store::edenFolder)
            ?: store.playerSaveFolder(player.saveFolderId()) else store.playerSaveFolder(player.saveFolderId())
        val routeCards = player is DuckStationPlayer &&
            (player.usesOwnCards || DuckStationPlayer.PACKAGE in dataGrant()?.bridgePackages.orEmpty())
        if (routeCards || saved?.let(::isDataBridge) == true || player.packageNames.any { it in deviceControl.state?.savePackages.orEmpty() } &&
            (linkedAppData() != null || saved != null && dataGrant() != null))
            findPlayerSaveFolders(player)
    }

    internal suspend fun findPlayerSaveFolders(only: Player? = null) = withContext(Dispatchers.IO) {
        saveFolderFindLock.withLock {
            perfMark("discovery")
            if (!::plugins.isInitialized) return@withLock
            val players = plugins.playerIds().mapNotNull(plugins::player)
                .filter { it is SaveFolderHolder }.distinctBy { it.saveFolderId() }
            val android = AndroidSaveFolderFinder(this@FoldcadeApp)
            val grants = android.grants(players.filterIsInstance<SaveFolderHolder>())
            val appData = linkedAppData()
            val packages = deviceControl.state?.savePackages.orEmpty()
            if (only == null) withContext(Dispatchers.Main.immediate) { bindDsPlayers() }
            if (only == null) (plugins.player(Swap2NativePlayer.ID) as? Swap2NativePlayer)?.let { routeSaveFolder(it) }
            if (only == null) (plugins.player(FlycastPlayer.ID) as? FlycastPlayer)?.let { bindFlycast(it) }
            plugins.playerIds().mapNotNull(plugins::player).filterIsInstance<M64PlusPlayer>()
                .filter { only == null || it == only }.forEach { bindM64(it) }
            val newlyFound = mutableListOf<Pair<String, String>>()
            var firstFound: String? = null
            for (player in players) {
                if (only != null && only.saveFolderId() != player.saveFolderId()) continue
                if (player is HokkaidoPlayer) continue // No SAF picker or discovered folder can prove this binding.
                if (player is PeanutsRecompPlayer) {
                    refreshPeanuts(player)
                    continue
                }
                // Eden's explicit, per-package data-folder choice also supplies keys and firmware.
                // Keep it ahead of discovery; its external-files place is useful with an older SAF grant.
                val edenPackage = if (player is EdenPlayer) installedEdenPackage(player, ::packageInstalled) else null
                if (player is EdenPlayer && (edenPackage == null || !edenSaveReadsAllowed(player))) continue
                val edenChoice = edenPackage?.let(store::edenFolder)
                val bridgeAvailable = grants.any { grant -> grant.bridgePackages.any { it in player.packageNames } }
                if (edenChoice != null && !isDataBridge(edenChoice) && !bridgeAvailable && !saveRoutes.containsKey(player.id)) continue
                val holder = if (player is EdenPlayer) object : SaveFolderHolder by player {
                    override val saveFolderPlaces = listOf("Android/data/$edenPackage/files")
                } else player as SaveFolderHolder
                val key = player.saveFolderId()
                val stored = store.playerSaveFolder(key)?.let { SavedSaveFolder(it, store.playerSaveFolderFound(key)) }
                val saved = edenChoice?.let { SavedSaveFolder(it, false) } ?: stored
                val finder = android.finder(player, grants)
                val active = if (saved?.found == false || player.packageNames.none { it in packages }) null else
                    player.packageNames.firstOrNull(::packageInstalled)?.let { android.activeLocation(player, it, grants) }
                val useBridge = active != null || only != null || bridgeAvailable || saved?.uri?.let(::isDataBridge) == true || saveRoutes.containsKey(key)
                fun discover(): String? {
                    if (only != null && active == null && player !is DuckStationPlayer) return null
                    val result = if (active != null) finder.findActive(holder, active) else finder.find(holder, player)
                    if (result.placeStart != null) saveFolderStarts[key] = result.placeStart else saveFolderStarts.remove(key)
                    return result.folder
                }
                fun held(uri: String) = android.holdsGrant(uri, grants)
                val decision = if (useBridge) finder.binding(player, holder, saved, ::discover, ::held, android::isDirectory, heal = only == null,
                    active = active, appPackage = packageName)
                else {
                    val folder = discover()
                    val chosen = if (saved != null && providerSaveRootPackage(player, saved.uri) != null) saved
                        else detectedSaveFolder(saved) { folder }
                    SaveBinding(chosen, chosen?.uri?.takeIf(::held))
                }
                val bridge = grants.firstOrNull { it.bridge }
                val cardBridge = bridge?.takeIf { DuckStationPlayer.PACKAGE in it.bridgePackages }
                val cardConfig = if (player is DuckStationPlayer && cardBridge != null) {
                    val data = folderDocumentUri(cardBridge.uri, bridgePlace(player, DuckStationPlayer.PACKAGE))
                    saveProbes.readDuckStationConfig(data, player)?.second
                } else null
                // A picker can finish while the provider is being read. Its choice wins.
                withContext(Dispatchers.Main.immediate) {
                    if (edenPackage?.let(store::edenFolder) != edenChoice) return@withContext
                    if (store.playerSaveFolder(key) != stored?.uri || store.playerSaveFolderFound(key) != (stored?.found == true)) return@withContext
                    if (active != null && (appData != linkedAppData() || packages != deviceControl.state?.savePackages)) return@withContext
                    if ((player is DuckStationPlayer || decision.active?.let(::isDataBridge) == true) && bridge != knownDataGrant) return@withContext
                    if (player is DuckStationPlayer) player.updateCardRoot(cardBridge != null, cardConfig)
                    val (next, route) = decision.checkMemoryStick(player, saved, packageName, store::playerSaveFolder)
                    val bound = route != null
                    if (next != saved) {
                        val healing = saved != null && (active != null || next != null && isDataBridge(next.uri))
                        if (saved != null && active != null && storageIdentity(saved.uri, packageName) != active.identity) {
                            saveProtection.rebound(key)
                        } else if (saved != null && next != null && isDataBridge(next.uri)) {
                            val old = app.foldcade.language.FolderRef(storageIdentity(saved.uri, packageName), folderPathLabel(saved.uri))
                            val pkg = providerSaveRootPackage(player, next.uri)
                            val installed = pkg?.let { try { packageManager.getPackageInfo(it, 0) } catch (_: PackageManager.NameNotFoundException) { null } }
                            if (old.identity != storageIdentity(next.uri, packageName) || installed != null &&
                                saveProtection.reinstalled(key, old, installed.packageName, installed.firstInstallTime)) saveProtection.rebound(key)
                        }
                        if (edenPackage != null && next != null && isDataBridge(next.uri)) store.setEdenFolder(edenPackage, next.uri)
                        else store.setPlayerSaveFolder(key, next?.uri, next?.found == true, durable = healing)
                    }
                    val uri = route.orEmpty()
                    if (next != null && bound && uri != next.uri) saveRoutes[key] = next.uri to uri else saveRoutes.remove(key)
                    // Only an emulator on the device is news. Eden has no standalone save-folder tile,
                    // so its find stays a readable notice instead of reopening a folder picker.
                    if (next?.found == true && bound && next.uri != saved?.uri && player.packageNames.any(::packageInstalled)) {
                        newlyFound += player.displayName to folderPathLabel(next.uri)
                        if (firstFound == null && player !is EdenPlayer) firstFound = player.id
                    }
                    for (id in plugins.playerIds()) {
                        val sharing = plugins.player(id) ?: continue
                        if (sharing is SaveFolderHolder && sharing.saveFolderId() == key) sharing.bindSaveFolder(uri)
                    }
                }
            }
            withContext(Dispatchers.Main.immediate) {
                shell.refreshPlayerSaves()
                // A folder bound without asking says where, so a wrong one is never bound unseen. A opens
                // Set up saves on the first one with a save-folder tile, whose page says where again.
                if (newlyFound.isNotEmpty()) postNotice(FoldNotice(
                    id = SAVES_FOUND_NOTICE_ID, title = Copy.savesFoundTitle, body = Copy.savesFoundBody(newlyFound),
                    postedMillis = System.currentTimeMillis(), savePlayerId = firstFound,
                ))
            }
        }
    }

    /**
     * One player's notes, read now from its own folder: what a pick or a fix just changed shows on its
     * page, and its fix card, at once, before the slower read of every folder. Main thread.
     */
    internal suspend fun refreshPlayerNotes(player: Player) {
        if (player !is SaveFolderHolder) {
            withContext(Dispatchers.Main.immediate) { shell.clearAwaitingCheck(player.id) }
            return
        }
        val folder = playerSaveFolder(player)
        val (sync, setup) = withContext(Dispatchers.IO) {
            if (folder == null) null to null else playerSaves.saveSync(player, folder) to playerSetupSteps(player, folder)
        }
        withContext(Dispatchers.Main.immediate) {
            shell.notePlayerNotes(player.id, sync, setup)
            shell.refreshPlayerSaves()
        }
    }

    /** The players opened for their own setup, read now that Foldcade is back. Main thread. */
    internal fun checkAwaitedPlayers() {
        for (id in shell.awaitingCheck()) {
            val player = plugins.player(id) ?: run { shell.clearAwaitingCheck(id); continue }
            scope.launch(Dispatchers.Main.immediate) {
                try { refreshPlayerNotes(player) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { shell.clearAwaitingCheck(id) }
            }
        }
    }

    /**
     * The bound folders' notes alone, with no search for others: what a pick or a player's own setup just
     * changed shows on its page and its games at once, before a slower discovery that follows. Main thread.
     */
    internal fun refreshSaveFolderNotes(): kotlinx.coroutines.Deferred<Unit> = saveRefreshes.request(discover = false)

    /** A changed grant must be read even if it arrives during another discovery. Main thread. */
    internal fun refreshFoundSaveFolders(changed: Boolean = true): kotlinx.coroutines.Deferred<Unit> =
        saveRefreshes.request(discover = true, changed = changed)

    private var saveFoldersRestored = false
    /** A pass of the running refresh skipped the sweep for a later pass to do. Main thread. */
    private var sweepOwed = false
    private val saveRefreshes = SaveRefreshes(
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        checking = { shell.setCheckingSaves(it) },
    ) { discover, followed ->
        try {
            readSaveFolders(discover, followed)
        } catch (failure: Throwable) {
            // A failed pass ends the refresh, so no later pass sweeps for one that left it the sweep.
            if (sweepOwed && failure !is CancellationException) {
                sweepOwed = false
                refreshSaveProtection()
            }
            throw failure
        }
    }

    private suspend fun readSaveFolders(discover: Boolean, followed: () -> Boolean) {
        playersLoaded.await()
        val notes = try {
            withContext(Dispatchers.IO) {
                if (!saveFoldersRestored) {
                    perfMark("save-folders-start")
                    restorePlayerSaveFolders()
                    saveFoldersRestored = true
                } else if (discover) {
                    findPlayerSaveFolders()
                    refreshHostedFolders()
                }
                // A library can reconcile saves with the bound folders while Settings reads card health.
                saveFoldersReady.complete(Unit)
                readPlayerFolderNotes()
            }
        } catch (failure: Throwable) {
            saveFoldersReady.completeExceptionally(failure)
            throw failure
        }
        perfMark("save-notes-read")
        // The sweep reads every game's save, which takes seconds. A return asks for these notes and then a
        // discovery pass; only the last pass sweeps, so a return reads each save once instead of twice.
        sweepOwed = followed()
        if (!sweepOwed) {
            refreshSaveProtection()
            perfMark("save-protection-end")
        }
        refreshEdenSetting()
        shell.setThorSetups(notes.thor)
        shell.setSaveSync(notes.sync, notes.setup)
        shell.refreshPlayerSaves()
        shell.noteShelfChanged()
    }

    private val homeSaveReturns = HomeSaveReturns()

    internal fun noteHomePaused() = homeSaveReturns.notePaused()

    internal fun refreshSavesOnReturn(returnedFromGame: Boolean) {
        if (homeSaveReturns.needsRefresh(returnedFromGame)) {
            // A player's own setup, as Xendroid+'s first run, changes its notes: read those first.
            refreshSaveFolderNotes()
            refreshFoundSaveFolders()
        }
    }

    internal fun saveFolderStart(player: Player?): String? = (player as? SaveFolderHolder)?.let {
        (when (player) {
            is app.foldcade.plugins.retroarch.RetroArchPlayer -> app.foldcade.plugins.retroarch.DEFAULT_SAVE_FOLDER
            is app.foldcade.plugins.aps3e.Aps3ePlayer -> player.packageNames.firstOrNull(::packageInstalled)?.let { "content://$it.provider/root/root" }
            is app.foldcade.plugins.dolphin.DolphinPlayer, is app.foldcade.plugins.xendroid.XendroidPlayer,
            is app.foldcade.plugins.fractal.FractalPlayer -> it.suggestedSaveFolder
            is PeanutsRecompPlayer -> playerSaveFolder(player)?.let { storageFolderDocument(folderDocumentId(it)) }
                ?: primaryFolderDocument(PeanutsRecompPlayer.DEFAULT_FOLDER)
            is app.foldcade.plugins.recomp.UnleashedRecompPlayer -> app.foldcade.plugins.recomp.UnleashedRecompPlayer.PICKER_ROOT
            else -> null
        })
            ?: saveFolderStarts[player.saveFolderId()] ?: it.suggestedSaveFolder ?: it.saveFolderPlaces.firstOrNull()?.let(::primaryFolderDocument)
    }

    /** True when the picker opens at a folder that is there: a place found on the device, or the player's own. */
    internal fun saveFolderOpensThere(player: Player?): Boolean = (player as? SaveFolderHolder)?.let {
        saveFolderStarts[player.saveFolderId()] != null || it.suggestedSaveFolder != null
    } == true

    /**
     * How Android's picker meets [player]'s save folder, for Set up saves: the root of the
     * player's own files, which Android shows alone, a folder that is there, or nowhere known.
     */
    internal fun saveFolderPick(player: Player): app.foldcade.language.FolderPick =
        (player as? SaveFolderHolder)?.let { saveFolderPickOf(it.suggestedSaveFolder, saveFolderOpensThere(player)) }
            ?: app.foldcade.language.FolderPick.Browse

    /** The manifest's [HostedSavesProvider] authority. */
    val hostedAuthority: String get() = "$packageName${HostedSavesProvider.AUTHORITY_SUFFIX}"

    internal val hostedCardOpens = HostedCardOpens()
    internal val duckStationRomOpens = DuckStationRomOpens()

    /** The save folders [HostedSavesProvider] serves: one for each player that keeps its saves there. */
    internal val hostedFolders: HostedFolders by lazy {
        HostedFolders(filesDir.resolve("hosted-saves")) {
            // A player can ask for its saves while Foldcade is still starting, as after a reboot. Its folder
            // is known once the plugins are, which takes a moment and no network. Binder threads only wait.
            if (!playersLoaded.isCompleted) runBlocking { withTimeoutOrNull(PLAYERS_LOAD_WAIT_MS) { playersLoaded.await() } }
            plugins.playerIds().mapNotNull { id ->
                (plugins.player(id) as? HostedSaveFolder)?.let { HostedFolder(id, it.hostedFolderTitle) }
            }
        }
    }

    private val saveIncidentNotices = SaveIncidentNotices()

    private val thorSetupNotices = app.foldcade.language.ThorSetupNotices()

    /** Apply before launch; publishing one settings snapshot and a notice never delays Home drawing. */
    internal suspend fun applyThorPreset(player: Player) {
        if (player.id != "azahar") return
        var appliedNow = false
        val result = withContext(Dispatchers.IO) {
            thorPresets.apply(player.id, playerSaveFolder(player)) { appliedNow = true }
        } ?: return
        withContext(Dispatchers.Main.immediate) {
            shell.setThorSetup(player.id, result)
            if (result.status in setOf(app.foldcade.language.ThorSetupStatus.Applied, app.foldcade.language.ThorSetupStatus.Kept, app.foldcade.language.ThorSetupStatus.Restored)) {
                dismissNotice(app.foldcade.language.ThorSetupCopy.noticePrefix + player.id)
            }
            thorSetupNotices.update(player.id, result.status, System.currentTimeMillis(), appliedNow, deviceControl.apps)?.let(::postNotice)
        }
    }

    /**
     * Reads whether each player's saves sync, off the main thread, and updates
     * Settings. A card image is large, so this is not part of drawing a frame.
     */
    fun refreshSaveSync(): kotlinx.coroutines.Deferred<Unit> {
        if (!::plugins.isInitialized || !::shell.isInitialized) return kotlinx.coroutines.CompletableDeferred(Unit)
        return refreshSaveFolderNotes()
    }

    internal suspend fun awaitSaveSlot(pkg: String?) = withContext(Dispatchers.Main.immediate) {
        saveRefreshes.awaitSlot(pkg)
    }

    internal fun noteSaveLaunch(route: GameRoute) {
        shell.savePlayer(route)?.let {
            saveSetupNotices.launch(shell.saveNoticePlayerId(it.id))
            saveIncidentNotices.launch(it.saveFolderId())
        }
        publishNotices()
    }

    internal fun refreshSaveService(libraryId: String) { refreshUnsyncedSaves(libraryId) }

    private val receiptsDue = ReceiptsDue()

    /**
     * Superseded reads are cancelled on main, so only the latest completed snapshot publishes.
     * [remoteKey] is the one game whose receipt changed; without it, every game's is read again.
     */
    private fun refreshUnsyncedSaves(libraryId: String? = null, remoteKey: String? = null) {
        scope.launch(Dispatchers.Main.immediate) {
            val ids = libraryId?.let(::listOf) ?: plugins.libraryIds()
            for (id in ids) {
                receiptsDue.owe(id, remoteKey.takeIf { libraryId != null })
                val replaced = saveHealthReads.remove(id)?.also { it.cancel() }
                saveHealthReads[id] = launch {
                    // A replaced read can be inside a provider call that only sees its cancellation when it
                    // returns, still holding the games it took. Wait for it to hand them back. Even a read
                    // replaced in turn waits, so the newest read is the one that takes them all.
                    replaced?.let { withContext(NonCancellable) { it.join() } }
                    val service = try { withContext(Dispatchers.IO) { plugins.library(id)?.saveServiceState() } }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { app.foldcade.api.plugin.SaveServiceState.Unknown }
                    if (service != null) shell.setSaveService(id, service)
                    if (service == app.foldcade.api.plugin.SaveServiceState.Ready) withContext(Dispatchers.IO) {
                        // Uploads run with the save flow free, so a launch never waits on them.
                        saveIncidentCopies.keepAllQueued(id) { work -> saveFlow.withLock { work() } }
                        resumeSaveRepairs()
                    }
                    val keys = try {
                        plugins.unsyncedSaves(id)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        return@launch // Failed reads keep the last known waiting set.
                    }
                    unsyncedSaveKeys[id] = keys
                    shell.setUnsyncedSaves(id, keys)
                    val due = receiptsDue.take(id)
                    var read = false
                    try {
                        if (due?.isEmpty() != true) refreshHomeSaveReceipts(id, due)
                        read = true
                    } finally {
                        // A newer read replaced this one: it reads these games as well.
                        if (!read) receiptsDue.giveBack(id, due)
                    }
                    updateWaitingSaveNotices()
                }
            }
        }
    }

    private val waitingSaveExpiry = Runnable { updateWaitingSaveNotices() }

    private fun updateWaitingSaveNotices() {
        val games = unsyncedSaveKeys.flatMap { (libraryId, keys) ->
            keys.mapNotNull { key -> shell.saveGame(libraryId, key) }
        }
        waitingSaveNotices.update(games, System.currentTimeMillis()).forEach(::postNotice)
        val settled = waitingSaveNotices.settled(foldcadeNotices)
        if (settled.isNotEmpty()) {
            foldcadeNotices = foldcadeNotices - settled.toSet()
            publishNotices()
        }
        noticeHandler.removeCallbacks(waitingSaveExpiry)
        waitingSaveNotices.nextDueMillis()?.let { due ->
            noticeHandler.postDelayed(waitingSaveExpiry, (due - System.currentTimeMillis()).coerceAtLeast(1L))
        }
    }

    private fun readPlayerFolderNotes(): PlayerFolderNotes {
        perfMark("health")
        val sync = linkedMapOf<String, app.foldcade.api.plugin.SaveSyncState>()
        val setup = linkedMapOf<String, String>()
        for (id in plugins.playerIds()) {
            val player = plugins.player(id) ?: continue
            if (player !is app.foldcade.api.plugin.SaveFolderHolder) continue
            val uri = playerSaveFolder(player) ?: continue
            if (isDataBridge(uri) && !holdsSaveBridge(uri)) continue
            playerSaves.saveSync(player, uri)?.let { sync[player.id] = it }
            playerSetupSteps(player, uri)?.let { setup[player.id] = it }
        }
        val thor = listOfNotNull(plugins.player("azahar")).associate { player ->
            player.id to thorPresets.read(player.id, playerSaveFolder(player))!!
        }
        return PlayerFolderNotes(sync, setup, thor)
    }

    private fun playerSetupSteps(player: Player, folder: String): String? {
        if (player !is EdenPlayer) return playerSaves.setupSteps(player, folder)
        // Avoid starting the provider again once the folder has shown a user.
        if (folder == edenUserFolders[player.id]) return null
        when (playerSaves.edenSaveAccess(player, folder).setupProfile) {
            is app.foldcade.plugins.eden.EdenProfile.User -> edenUserFolders[player.id] = folder
            app.foldcade.plugins.eden.EdenProfile.Missing -> return Copy.edenUserSteps
            else -> Unit
        }
        return null
    }

    /** The Eden folder last seen holding a user. Users are not taken away in passing. */
    private val edenUserFolders = ConcurrentHashMap<String, String>()

    private data class PlayerFolderNotes(
        val sync: Map<String, app.foldcade.api.plugin.SaveSyncState>,
        val setup: Map<String, String>,
        val thor: Map<String, app.foldcade.language.ThorSetupSetting>,
    )

    /**
     * Hands each player its hosted folder, and whether it has been given it: the
     * player itself holds write access to that folder, from the grant Android's
     * picker gave it. Another app given the folder, such as a file manager, does
     * not count. Cheap; call it before reading whether a player has it.
     */
    fun refreshHostedFolders() {
        for (id in plugins.playerIds()) {
            val player = plugins.player(id) as? HostedSaveFolder ?: continue
            val uri = DocumentsContract.buildTreeDocumentUri(hostedAuthority, HostedFolders.rootId(id))
            val inUse = (player as? Player)?.packageNames.orEmpty().any { name -> holdsWrite(uri, name) }
            player.bindHostedFolder(uri.toString(), inUse)
        }
    }

    /** True when installed package [name] may write [uri], which a grant on it allows. */
    private fun holdsWrite(uri: Uri, name: String): Boolean = try {
        val uid = packageManager.getApplicationInfo(name, 0).uid
        // Any pid but the system's: Android answers for the uid, from the grants it holds.
        checkUriPermission(uri, -1, uid, Intent.FLAG_GRANT_WRITE_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED
    } catch (_: Exception) {
        false
    }

    /** Game-specific resolution is shared with save health and every shell hint. */
    fun playerFor(gameId: String?, platformId: String): Player? =
        playerFor(gameId, platformId, ::packageInstalled)

    /** A catalog load passes one package snapshot; launches keep the live default above. */
    private fun playerFor(gameId: String?, platformId: String, installed: (String) -> Boolean, game: Game? = null): Player? =
        gameId?.let { playerResolution(it, platformId, installed, game).player } ?: shell.playerResolution(null, platformId, installed).player

    internal fun playerResolution(
        gameId: String, platformId: String, installed: (String) -> Boolean = ::packageInstalled,
        game: Game? = null,
    ): PlayerResolution = shell.effectivePlayerResolution(gameId, platformId, installed, game)

    /**
     * True when starting [gameId] may open RetroArch: it is installed for the platform, and it
     * is what the game resolves to now or what a saved choice names. Its cores are read first
     * then, since the core decides both the choice and where RetroArch keeps the save. Other
     * launches skip the read, which starts RetroArch's process.
     */
    internal fun mayOpenRetroArch(gameId: String, platformId: String, game: Game? = null): Boolean {
        val players = plugins.playersFor(platformId)
        val retroArch = players.filterIsInstance<RetroArchPlayer>().filter { it.packageNames.any(::packageInstalled) }
        if (retroArch.isEmpty()) return false
        if (playerResolution(gameId, platformId, game = game).player is RetroArchPlayer) return true
        val saved = listOfNotNull(shell.gamePlayerChoice(gameId), store.systemPlayerChoice(shell.canonicalSystem(platformId)))
        return saved.any { choice -> retroArch.any { it.id == choice.playerId } }
    }

    private data class ChoiceNotice(val platformId: String, val choice: PlayerChoice, val gameId: String?, val game: Game?)
    private val playerChoiceNotices = mutableMapOf<String, ChoiceNotice>()

    /** Called only once the resolved player actually starts. The saved preference stays. */
    internal fun notePlayerChoiceLaunch(gameId: String, platformId: String, resolution: PlayerResolution, game: Game? = null) {
        val label = playerChoiceLabel(resolution.player) ?: return
        val choices = buildList {
            add("game:${shell.tileOf(gameId)}" to shell.gamePlayerChoice(gameId))
            if (resolution.source != PlayerChoiceSource.Game) {
                val system = shell.canonicalSystem(platformId)
                add("system:$system" to store.systemPlayerChoice(system))
            }
        }
        for ((scope, choice) in choices) {
            val id = "foldcade:player-choice:$scope"
            if (choice != null && choice in resolution.skipped) {
                val gameScope = scope.startsWith("game:")
                playerChoiceNotices[id] = ChoiceNotice(platformId, choice, gameId.takeIf { gameScope }, game)
                val incompatible = gameScope && shell.gameChoiceIncompatible(choice, platformId, ::packageInstalled)
                postNotice(FoldNotice(id, app.foldcade.language.PlayerChoiceCopy.opened(label),
                    app.foldcade.language.PlayerChoiceCopy.unavailable(choice, incompatible), postedMillis = System.currentTimeMillis(),
                    // A system's choice is fixed in Settings › Emulators; a game's in its own Y menu.
                    settingsCategory = app.foldcade.language.SettingsCategory.Players.takeIf { scope.startsWith("system:") }))
            } else if (foldcadeNotices.any { it.id == id }) dismissNotice(id)
        }
    }

    private fun clearUsablePlayerChoiceNotices() {
        for ((id, saved) in playerChoiceNotices.toMap()) {
            val resolved = shell.playerResolution(saved.gameId, saved.platformId, ::packageInstalled, saved.game, gameChoice = saved.choice)
            if (resolved.source == PlayerChoiceSource.Game) {
                playerChoiceNotices.remove(id)
                dismissNotice(id)
            }
        }
    }

    internal val retroArchCoreReader: RetroArchCoreReader by lazy { RetroArchCoreReader(this, store::retroArchCoresFolder) }
    internal val retroArchCoreDownload by lazy {
        RetroArchCoreDownload {
            java.io.File(externalMediaDirs.firstOrNull() ?: throw java.io.IOException("Shared storage unavailable"), "retroarch-cores")
        }
    }

    /** The granted Eden folder, per installed package. */
    internal val edenFolderReader: EdenFolderReader by lazy {
        EdenFolderReader(this, { pkg ->
            val id = app.foldcade.plugins.eden.edenPlayerId(pkg)
            routedFolder(id, store.edenFolder(pkg) ?: store.playerSaveFolder(id))
        })
    }

    // The Thor route only exposes saves. Keep using the explicit grant for keys and firmware.
    internal val edenSetupFolder: EdenFolderReader by lazy {
        EdenFolderReader(this, { pkg -> store.edenFolder(pkg) ?: store.playerSaveFolder(app.foldcade.plugins.eden.edenPlayerId(pkg)) })
    }

    /**
     * The Eden package Foldcade added files to that has not started since.
     * Set from the install's worker as each file lands. Cleared when the device
     * boot count changes, or when Eden is in the stopped state Force stop sets.
     */
    internal fun edenRestartPending(pkg: String): EdenRestartPending? = store.edenRestartPending(pkg)

    /** Records [Settings.Global.BOOT_COUNT], or -1 when Android does not report one. */
    internal fun noteEdenRestartPending(packageName: String) {
        store.setEdenRestartPending(packageName, deviceBootCount())
    }

    internal fun clearEdenRestartPending(pkg: String) {
        store.clearEdenRestartPending(pkg)
    }

    private fun deviceBootCount(): Int =
        Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1)

    /** Switch keys and firmware on the signed-in RomM server. */
    internal val rommFirmware: RommFirmware by lazy { RommFirmware { RommPlugins.wiring } }

    internal val peanutsSetup by lazy {
        PeanutsSetup(scope, File(cacheDir, "peanuts-setup"), { store.rommOrigin() },
            rommFirmware::listSwitch, rommFirmware::download, SystemClock::elapsedRealtime,
            store::hasPeanutsBuilds, ::notifyPeanutsRoots)
    }

    internal fun notifyPeanutsRoots() {
        contentResolver.notifyChange(DocumentsContract.buildRootsUri("$packageName.peanuts.setup"), null)
    }

    /**
     * Adds the keys and firmware the granted Eden folder is missing.
     * One install at a time. The cached zip lives under `cache/eden-firmware`.
     */
    internal val edenInstaller: EdenInstaller by lazy {
        EdenInstaller(
            openTree = { packageName ->
                val tree = edenSetupFolder.granted(packageName) ?: return@EdenInstaller null
                if (isDataBridge(tree.toString())) return@EdenInstaller null
                EdenDocumentTree(contentResolver, tree)
            },
            source = object : EdenFileSource {
                override suspend fun server() = rommFirmware.listSwitch()

                override suspend fun download(
                    origin: String,
                    file: FirmwareSummary,
                    target: Path,
                    progress: ((RomProgress) -> Unit)?,
                ) {
                    rommFirmware.download(origin, file, target, progress)
                }
            },
            cacheDirectory = {
                val dir = File(cacheDir, "eden-firmware")
                dir.mkdirs()
                dir.toPath()
            },
            refusedFirmware = store::refusedEdenFirmware,
            rememberRefusedFirmware = store::rememberRefusedEdenFirmware,
        )
    }

    private var attemptedLink: Pair<List<String>, Set<String>>? = null
    private var knownAppData: String? = null
    private var knownDataGrant: SaveFolderGrant? = null
    private var linking = false

    /** Both Home activities can resume for the same result. Only start one request,
     * and don't loop when the result itself resumes Home after a refusal. */
    internal fun refreshSaveBridge() {
        val grant = dataGrant()
        val appData = linkedAppData()
        if (knownDataGrant != grant || knownAppData != appData) {
            knownAppData = appData
            knownDataGrant = grant
            // A full health sweep can be hashing an entire library. Bind the new
            // grant as soon as discovery is free, before waiting on that sweep.
            if (::plugins.isInitialized) scope.launch(Dispatchers.Main.immediate) {
                playersLoaded.await()
                findPlayerSaveFolders()
                refreshSaveFolderNotes()
            }
        }
        val offered = listOfNotNull(offeredData().takeIf { grant == null }, offeredAppData().takeIf { appData == null })
        if (offered.isEmpty()) {
            attemptedLink = null
            return
        }
        val key = offered to deviceControl.state?.savePackages.orEmpty()
        if (linking || attemptedLink == key || launchWork.active ||
            Panel.entries.any { store.session.externalOn(it) != null }) return
        val home = liveHome()?.takeIf { it.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) } ?: return
        linking = true
        scope.launch(Dispatchers.Main.immediate) {
            try {
                if (home.linkSaveTrees() && offered.any { !holdsTree(it) }) attemptedLink = key
            } finally { linking = false }
        }
    }

    internal fun offeredData(): String? = offeredDataTree(deviceControl.state, authorizedSavePlugin())

    internal fun offeredAppData(): String? = offeredDataTree(deviceControl.state, authorizedSavePlugin(), APP_DATA_ROOT)

    internal fun linkedAppData(): String? = offeredAppData()?.takeIf(::holdsTree)

    internal fun dataGrant(): SaveFolderGrant? {
        val state = deviceControl.state ?: return null
        val tree = offeredDataTree(state, authorizedSavePlugin()) ?: return null
        if (!holdsTree(tree)) return null
        val packages = state.savePackages - HokkaidoPlayer.PACKAGE
        return SaveFolderGrant(tree, true, true, bridgePackages = packages).takeIf { it.bridge }
    }

    internal fun holdsSaveBridge(uri: String): Boolean = if (isAppDataBridge(uri)) {
        linkedAppData() == folderGrantUri(uri) && dataPackage(folderDocumentId(uri)) in deviceControl.state?.savePackages.orEmpty()
    } else if (isDataBridge(uri)) {
        dataGrant()?.let { it.uri == folderGrantUri(uri) && it.serves(folderDocumentId(uri)) } == true
    } else isHokkaidoTree(uri) && uri == linkedHokkaidoTree()

    internal fun authorizedSavePlugin(): String? {
        val control = deviceControl
        val pkg = control.pluginPackage ?: return null
        val plugin = installedApkPlugins.firstOrNull { it.packageName == pkg && it.device != null } ?: return null
        if (!apkPluginGrants.granted(plugin, app.foldcade.language.DEVICE_SCOPE)) return null
        return pkg
    }

    internal fun offeredHokkaidoTree(): String? {
        return hokkaidoTree(deviceControl.state, authorizedSavePlugin(), packageInstalled(HokkaidoPlayer.PACKAGE))
    }

    /** The persisted grant never substitutes for current device consent and a matching provider. */
    internal fun linkedHokkaidoTree(): String? = offeredHokkaidoTree()?.takeIf(::holdsTree)

    private fun holdsTree(tree: String): Boolean {
        val authority = Uri.parse(tree).authority ?: return false
        return packageManager.resolveContentProvider(authority, 0)?.packageName == deviceControl.pluginPackage &&
            contentResolver.persistedUriPermissions.any { it.uri.toString() == tree && it.isReadPermission && it.isWritePermission }
    }

    // The persisted grant tells us sync was linked, never that we may access it now.
    internal fun hasLinkedAppDataTree() = contentResolver.persistedUriPermissions.any {
        it.isReadPermission && it.isWritePermission && isAppDataBridge(it.uri.toString())
    }

    internal fun hasLinkedDataTree() = contentResolver.persistedUriPermissions.any {
        it.isReadPermission && it.isWritePermission && isDataBridge(it.uri.toString())
    }

    /**
     * A Swap2-Native launch can expect a bridge: the data tree is linked, and the plugin either hasn't answered yet
     * or offers Swap2-Native. An older plugin that doesn't offer it plays without sync, as with no link at all.
     */
    internal fun swap2BridgeExpected(): Boolean = swap2BridgeExpected(hasLinkedDataTree(), deviceControl.state)

    internal fun dsBridgeSetup(ds: DsApp): String? = ds.bridgeGuidance(deviceControl.state, authorizedSavePlugin(),
        installedApkPlugins.any { it.device == app.foldcade.language.DEVICE_THOR },
        linkedAppData() != null && (ds != DsApp.Poke || dataGrant() != null))

    private fun bindDsPlayers() {
        val changed = plugins.playerIds().mapNotNull(plugins::player)
            .filterIsInstance<DualScreenPlayer>().filter { it.bindBridge(dsBridgeSetup(it.app)) }
        if (changed.isEmpty()) return
        shell.noteStorageSaveSyncChanged()
        changed.filter { it.bridgeSetup == null }.forEach { retryLostReturns(it.id) }
    }

    private fun bindSwap2(player: Swap2NativePlayer) {
        val folder = swap2Folder(dataGrant())
        if (!player.bindBridge(folder)) return
        shell.refreshPlayerSaves()
        shell.noteStorageSaveSyncChanged()
        if (folder != null) retryLostReturns(player.id)
    }

    private fun retryLostReturns(playerId: String) {
        scope.launch {
            // Let startup recovery finish before retrying records that survived it.
            awaitSavePreparation()
            withContext(Dispatchers.Main.immediate) { liveHome() }?.resumeLostReturn(onlyPlayerId = playerId)
        }
    }

    internal fun refreshSaveBindings() {
        if (!::plugins.isInitialized) return
        bindDsPlayers()
        (plugins.player(Swap2NativePlayer.ID) as? Swap2NativePlayer)?.let(::bindSwap2)
        val player = plugins.player(HokkaidoPlayer.ID) as? HokkaidoPlayer ?: return
        val tree = linkedHokkaidoTree()
        if (player.linkedTree == tree) return
        player.bindSaveFolder(tree.orEmpty())
        if (tree != null) retryLostReturns(player.id)
        shell.refreshPlayerSaves()
        refreshSaveFolderNotes()
        scope.launch { refreshSaveProtection(player) }
    }

    /** Eden can use the bridge for saves alone. Keys and firmware require its own grant. */
    internal fun playerSaveFolder(player: Player): String? = if (player is EdenPlayer) {
        installedEdenPackage(player, ::packageInstalled)?.let { edenFolderReader.granted(it)?.toString() }
    } else if (player is M64PlusPlayer) {
        player.location?.uri
    } else if (player is Swap2NativePlayer) {
        swap2Folder(dataGrant())
    } else if (player is FlycastPlayer) {
        flycastFolder(dataGrant())
    } else if (player is HokkaidoPlayer) {
        linkedHokkaidoTree()
    } else if (player is SaveFolderHolder) {
        routedFolder(player.saveFolderId(), store.playerSaveFolder(player.saveFolderId()))
    } else null

    // Opening a provider can clear its stopped flag before the launch checks it.
    private fun edenSaveReadsAllowed(player: Player): Boolean =
        installedEdenPackage(player, ::packageInstalled)?.let(::edenRestartPending) == null

    private fun edenPlayers() = plugins.playerIds().mapNotNull { plugins.player(it) as? EdenPlayer }

    internal fun refreshEdenSetting() {
        shell.setEden(edenPlayers().mapNotNull { player ->
            val pkg = installedEdenPackage(player, ::packageInstalled)
            val folder = pkg?.let { edenFolderReader.granted(it)?.toString() }
            player.bindSaveFolder(folder.orEmpty())
            if (pkg == null) return@mapNotNull null
            val setup = edenSetupFolder.granted(pkg)?.toString()
            player.id to EdenSetting(fromRomm = setup != null && !isDataBridge(setup), packageName = pkg)
        }.toMap())
    }

    private val retroArchRead = Mutex()

    /** Any RetroArch player. They share one view of the cores. */
    fun retroArchPlayer(): RetroArchPlayer? =
        plugins.playerIds().firstNotNullOfOrNull { plugins.player(it) as? RetroArchPlayer }

    /** Reads RetroArch's cores again, off the main thread. */
    fun refreshRetroArchCores(): Job = pluginLoad.launch { readRetroArchCores() }

    @Volatile
    private var retroArchReadAt = 0L

    /**
     * [refreshRetroArchCores] when Foldcade comes back to the front, at most once a minute.
     * Listing RetroArch's folder starts its process, so not on every return.
     * A RetroArch launch reads them again regardless.
     */
    fun refreshRetroArchCoresOnReturn() {
        val now = SystemClock.elapsedRealtime()
        if (retroArchReadAt != 0L && now - retroArchReadAt < RETROARCH_RETURN_READ_MS) return
        retroArchReadAt = now
        refreshRetroArchCores()
    }

    /**
     * Which cores each installed RetroArch has, for the players and for Settings.
     * Runs at start, when a RetroArch package changes, when Foldcade comes back
     * to the front, and before each RetroArch launch.
     */
    suspend fun readRetroArchCores() = retroArchRead.withLock {
        val player = retroArchPlayer() ?: return@withLock
        retroArchReadAt = SystemClock.elapsedRealtime()
        val installed = RETROARCH_PACKAGES.filter(::packageInstalled)
        val byPackage = installed.associateWith { retroArchCoreReader.read(it) }
        val changed = player.cores.update(byPackage)
        val active = player.cores.activePackage()
        val setting = active?.let { RetroArchSetting(cores = byPackage[it]?.size, packageName = it) }
        // The cores decide the Systems and Open with choices too, so a changed set republishes them.
        withContext(Dispatchers.Main.immediate) { if (changed || shell.model.retroArch != setting) shell.setRetroArch(setting) }
    }

    /**
     * The intent to start for [player]. A player that cannot switch games in
     * place ([LaunchFlag.ReplaceRunning]) may run this game already, under
     * either of the two ways RetroArch can name it. Normally the start uses the
     * one it was last started with, so the game resumes. When a save was written
     * since, it uses the other one, so the player starts fresh and loads it.
     */
    fun startIntent(player: Player, intent: PlayerIntent, fresh: Boolean = false): PlayerIntent {
        if (LaunchFlag.ReplaceRunning !in intent.flags) return intent
        val other = (player as? RetroArchPlayer)?.freshStart(intent) ?: return intent
        val normal = chooseStart(intent, other, store.lastPlayerStart(intent.packageName), fresh || store.saveAwaitsLoad(player.saveFolderId()))
        return launchWork.retroArchCore?.sideload(normal) ?: normal
    }

    /**
     * Records [intent] as started for [player]. True when it asks for
     * [LaunchFlag.ReplaceRunning] and is not the last one started for its
     * package, so the player may quit when it arrives. RetroArch 1.22 does:
     * handed another game, it quits and expects its launcher to start it again.
     */
    fun noteStarted(player: Player, intent: PlayerIntent): Boolean {
        store.setSaveAwaitsLoad(player.saveFolderId(), false)
        val installed = launchWork.retroArchCore?.installedIntent(intent) ?: intent
        stoppedRepairPlayers.remove(installed.packageName)
        if (player is RetroArchPlayer) {
            store.noteRepairPlayerOpened(installed.packageName, System.currentTimeMillis())
        }
        if (LaunchFlag.ReplaceRunning !in intent.flags) return false
        val key = startKey(installed)
        val replacing = store.lastPlayerStart(intent.packageName) != key
        store.setLastPlayerStart(intent.packageName, key)
        return replacing
    }

    /** A start to repeat if Foldcade comes back before [PendingRestart.until], see [noteStarted]. */
    @Volatile
    var pendingRestart: PendingRestart? = null

    /** Reads Moonlight's pinned games again and puts them on the shelf. */
    fun refreshMoonlightShelf() {
        pluginLoad.launch { readMoonlightShelf() }
    }

    /**
     * Reads Moonlight's shortcuts when this app is the home app and puts every
     * enabled pinned game on the shelf, and so on Home. A failed read leaves the
     * previous list. Only a read that ran settles the Moonlight tiles, so one
     * missing from the shelf is taken off Home only once Android has said so.
     */
    private suspend fun readMoonlightShelf() {
        shelfPinsReady.await()
        val library = plugins.library(MoonlightLibrary.ID) as? MoonlightLibrary ?: return
        val read = queryMoonlightShortcuts(this)
        if (read != null) {
            library.replacePinned(read.games)
            store.setMoonlightPins(read.games)
            store.setMoonlightHostNames(read.hostNames)
            moonlightStreams.hosts.knowNames(read.hostNames)
        }
        Shelf.moonlightGames = plugins.moonlightShelfGames()
        withContext(Dispatchers.Main.immediate) {
            if (read != null) {
                shell.settleMoonlight()
            }
            shell.noteShelfChanged()
        }
    }

    /** The last read fills the shelf at start, before Android answers. It never settles. */
    private suspend fun restoreMoonlightPins() {
        val library = plugins.library(MoonlightLibrary.ID) as? MoonlightLibrary ?: return
        library.replacePinned(store.moonlightPins())
        (plugins.metadata(MoonlightArt.ID) as? MoonlightArt)?.poster = moonlightStreams::poster
        moonlightStreams.restore(store.moonlightHostNames())
        Shelf.moonlightGames = plugins.moonlightShelfGames()
    }

    /**
     * The Moonlight catalog changed without a shortcut read: a paired computer listed its
     * apps, or one was forgotten. That is a live answer, as a shortcut read is, so a game it
     * dropped leaves Home even while Foldcade is not the home app and cannot read shortcuts.
     */
    private suspend fun putMoonlightOnShelf(reportedHost: String? = null) {
        val games = plugins.moonlightShelfGames()
        withContext(Dispatchers.Main.immediate) { shell.publishMoonlightCatalog(games, reportedHost) }
    }

    /** Tiles of the computer [hostKey] ask for their art again. Main thread. */
    internal fun refreshMoonlightArt(hostKey: String) {
        (plugins.metadata(MoonlightArt.ID) as? MoonlightArt)?.forgetHost(hostKey)
        covers.forget(MoonlightLibrary.ID) { it.startsWith("$hostKey|") }
        artRevision++
    }

    /** A paired computer's box art, as [MoonlightStreams.poster] saved it. */
    private suspend fun readHostArt(uri: String): ByteArray? = withContext(Dispatchers.IO) {
        android.net.Uri.parse(uri).path?.let(::File)?.takeIf { it.isFile && it.length() <= 8L * 1024 * 1024 }?.readBytes()
    }

    /** Settings › Library: pair with Moonlight's computer [key]. */
    fun pairMoonlightHost(key: String, screen: app.foldcade.language.HostScreen) = moonlightStreams.pair(key, screen)

    fun cancelMoonlightPairing() = moonlightStreams.cancelPairing()

    fun forgetMoonlightHost(key: String) {
        shell.reportRestoreSources(setOf("moonlight:$key"))
        shell.noteShelfChanged()
        moonlightStreams.forget(key)
    }

    /**
     * [PinShortcutActivity] accepted Moonlight's Create shortcut for [shortcutId].
     * The game is read back from Android's pinned shortcuts, not from the
     * request, then placed on Home.
     */
    fun acceptedMoonlightPin(shortcutId: String) {
        val key = moonlightShortcutKey(shortcutId) ?: return
        pluginLoad.launch {
            pluginsReady.await()
            readMoonlightShelf()
            withContext(Dispatchers.Main.immediate) { shell.placeMoonlightPin(key) }
        }
    }

    /** Remove from Home on a Moonlight game drops Foldcade's pin for it. */
    private fun unpinMoonlightGame(remoteKey: String) {
        pluginLoad.launch {
            if (unpinMoonlightShortcut(this@FoldcadeApp, remoteKey)) readMoonlightShelf()
        }
    }

    /** DroidDeck's pinned games from the last shortcut read, or the saved list before one ran. */
    @Volatile
    private var droidDeckPinned: List<DroidDeckGame> = emptyList()

    @Volatile
    private var droidDeckShortcutsRead = false

    /** Reads DroidDeck's pinned games again and puts them on the shelf. */
    fun refreshDroidDeckShelf() {
        pluginLoad.launch { readDroidDeckShelf() }
    }

    /**
     * Reads DroidDeck's shortcuts when this app is the home app. A failed read
     * leaves the previous list. Only a read that ran can settle the DroidDeck
     * tiles, so one missing from the shelf is taken off Home only once Android
     * and the folder scan have both said so.
     */
    private suspend fun readDroidDeckShelf() {
        shelfPinsReady.await()
        if (plugins.library(DroidDeckLibrary.ID) !is DroidDeckLibrary) return
        val read = queryDroidDeckShortcuts(this)
        if (read != null) {
            droidDeckPinned = read
            droidDeckShortcutsRead = true
            store.setDroidDeckPins(read)
        }
        publishDroidDeck()
    }

    /** The last read fills the shelf at start, before Android answers. It never settles. */
    private suspend fun restoreDroidDeckPins() {
        droidDeckPinned = store.droidDeckPins()
        publishDroidDeck()
    }

    /**
     * Pinned games first, so a pinned game keeps DroidDeck's whole name over
     * the shortened file name. Settles once both sources have answered.
     */
    private val droidDeckPublish = Mutex()

    private suspend fun publishDroidDeck(): Unit = droidDeckPublish.withLock {
        val library = plugins.library(DroidDeckLibrary.ID) as? DroidDeckLibrary ?: return@withLock
        val files = steamFiles
        val pinsRead = droidDeckShortcutsRead
        library.replaceGames(droidDeckPinned + files.route.droidDeck)
        Shelf.droidDeckInstalled = packageInstalled(DroidDeckPlayer.PACKAGE)
        Shelf.droidDeckGames = plugins.droidDeckShelfGames()
        // With no folder there is no scan to wait for.
        val settled = pinsRead && (files.reported || libraryTrees().isEmpty())
        withContext(Dispatchers.Main.immediate) {
            if (settled) {
                if (Shelf.droidDeckInstalled && store.restoreFolders().isEmpty()) shell.reportRestoreSources(setOf("droiddeck"))
                shell.settleDroidDeck()
            }
            shell.noteShelfChanged()
        }
    }

    /**
     * [PinShortcutActivity] accepted DroidDeck's Add to home screen for [shortcutId].
     * The game is read back from Android's pinned shortcuts, then placed on Home.
     */
    fun acceptedDroidDeckPin(shortcutId: String) {
        val key = droidDeckShortcutKey(shortcutId) ?: return
        pluginLoad.launch {
            pluginsReady.await()
            readDroidDeckShelf()
            withContext(Dispatchers.Main.immediate) { shell.placeDroidDeckPin(Shelf.DROIDDECK_PREFIX + key) }
        }
    }

    /** Remove from Home on a DroidDeck game drops Foldcade's pin for it. A synced file stays. */
    private fun unpinDroidDeckGame(remoteKey: String) {
        pluginLoad.launch {
            if (unpinDroidDeckShortcut(this@FoldcadeApp, remoteKey)) readDroidDeckShelf()
        }
    }

    fun publishRomm() {
        scope.launch { peanutsSetup.clean(); notifyPeanutsRoots() }
        rommPublish.publish()
        configureSavedRomm()
        pluginLoad.launch { rommCoverArt.disconnect() }
    }

    /**
     * Gives the saved RomM server its origin. Editing an origin calls this again
     * and then [syncRomm], which reconnects. Shared roots stay on [app.foldcade.plugins.romm.RommPlugins].
     */
    private fun configureSavedRomm() {
        if (plugins.library(RommCredentials.PLUGIN_ID) == null) return
        val origin = store.rommOrigin()
        if (!origin.isNullOrBlank()) {
            plugins.configure(RommCredentials.PLUGIN_ID, mapOf(ROMM_ORIGIN_KEY to origin))
        }
    }

    /**
     * Downloaded RomM games. They live in Foldcade's folder under `Android/media`,
     * which a player that opens games by path, such as RetroArch, can read. Only
     * without shared storage do they stay in the app cache.
     */
    private fun rommCacheRoot(): Path = rommSharedRoot() ?: rommPrivateRoot()

    internal fun peanutsDownloads(): String? {
        val shared = rommSharedRoot() ?: return null
        return RommPlugins.wiring?.takeIf { it.cacheRoot == shared && it.origin == store.rommOrigin() }
            ?.downloadDirectory?.takeIf { it.toFile().isDirectory }?.toString()
    }

    private fun rommPrivateRoot(): Path = cacheDir.toPath().resolve("romm")

    internal fun rommSharedRoot(): Path? {
        val media = externalMediaDirs.firstOrNull() ?: return null
        if (Environment.getExternalStorageState(media) != Environment.MEDIA_MOUNTED) return null
        return media.toPath().resolve("romm")
    }

    private fun rommCachePath(root: Path): String = if (root == rommPrivateRoot()) "romm" else ROMM_MEDIA_PATH

    private val rommAuthority: String get() = "$packageName.romm.cache"

    /** The manifest's [RommFolderProvider] authority. */
    val rommFolderAuthority: String get() = "$packageName.romm.folders"

    /** Document ids [RommFolderProvider] serves: downloads in either root, named as in their content URIs. */
    internal fun rommFolderDocuments(): RomFolderDocuments = RomFolderDocuments(
        buildMap {
            put(rommCachePath(rommPrivateRoot()), rommPrivateRoot())
            rommSharedRoot()?.let { put(ROMM_MEDIA_PATH, it) }
        },
    )

    /** Downloads an older version kept in the app cache, moved once to the shared root. Cover art stays. */
    private fun moveRommDownloadsToSharedStorage() {
        val shared = rommSharedRoot() ?: return
        val old = rommPrivateRoot()
        for (folder in listOf("servers", "roms")) {
            moveRommDownloads(old.resolve(folder), shared.resolve(folder)) { it.any { part -> part.toString() == "artwork" } }
        }
    }

    /** Paths for games a player opens by path. RomM downloads count only in the shared root. */
    internal val sharedPaths: SharedPaths by lazy {
        SharedPaths(
            ownFile = { uri ->
                val root = rommCacheRoot()
                CachePathContentUri(root, rommAuthority, rommDataRoot(), rommCachePath(root), rommFolderAuthority)
                    .pathFor(uri)
            },
            sharedRoots = { listOfNotNull(rommSharedRoot()) },
            libraryAuthority = libraryAuthority,
        )
    }

    /** Saves and the RomM device id. Not the cache: the system may clear that. */
    private fun rommDataRoot(): Path = filesDir.toPath().resolve("romm")

    fun backendLabel(pluginId: String): String = when (pluginId) {
        RommCredentials.PLUGIN_ID -> "RomM"
        else -> pluginId
    }

    /** Adds the picked tree to the folders the library reads, and scans them all. */
    fun useFolder(uri: Uri) {
        // A pick that covers a found folder, or sits in one, lists those games itself.
        synchronized(foundRootsLock) {
            store.addFolderTree(uri.toString())
            val picked = pickedStorageFolders(store.folderTrees())
            store.setFoundRoots(store.foundRoots().filter { id -> picked.none { containsFolder(it, id) || containsFolder(id, it) } })
        }
        val picked = uri.toString()
        val reload = reloadFolder()
        refreshFoundSaveFolders()
        // A folder that brings nothing says so where it was picked, with the way to pick again.
        scope.launch(Dispatchers.Main.immediate) {
            reload.join()
            // Art and info are sorted out after the scan, and a folder of art alone is no empty pick.
            mediaIndexJob?.join()
            if ((plugins.library(LocalFolderBackend.ID) as? LocalFolderBackend)?.mediaScan() == null) return@launch
            val folder = libraryFolders().firstOrNull { it.uri == picked } ?: return@launch
            val read = boundForest?.reportedTrees?.contains(picked) == true
            if (!read || folder.games > 0 || folder.media) return@launch
            val screen = shell.model.settings?.screen ?: shell.model.layout.menuScreen
            shell.present(app.foldcade.language.emptyFolderDialog(folder.label, screen))
        }
    }

    /**
     * Stops reading [uri]. Its games, and its .steam files, leave the grid. A found folder,
     * or a picked one in Android's own storage, is never found again by itself.
     */
    fun forgetFolder(uri: String) {
        val found = synchronized(foundRootsLock) {
            store.foundRoots().firstOrNull { romRootTree(libraryAuthority, it) == uri }?.also(store::removeRoot)
                ?: run { pickedStorageFolders(listOf(uri)).forEach(store::removeRoot); null }
        }
        if (found != null) {
            reloadFolder()
            return
        }
        shell.removeFolderTree(uri)
        releaseUnusedFolderGrant(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        reloadFolder()
    }

    /** Removing one saved reference must not revoke another saved folder's access. */
    fun releaseUnusedFolderGrant(uri: String, flags: Int) {
        if (isBridgeTree(uri)) return // One grant covers multiple players until consent ends.
        if (store.folderTreeInUse(uri) || recompPlacement.usesGrant(uri)) return
        try {
            contentResolver.releasePersistableUriPermission(Uri.parse(folderGrantUri(uri)), flags)
        } catch (_: SecurityException) {
            // Already released.
        }
    }

    /** The folders the library reads, named for the Sources rows. */
    fun libraryFolders(): List<LibraryFolder> {
        val scan = (plugins.library(LocalFolderBackend.ID) as? LocalFolderBackend)?.mediaScan()
        val gameUris = scan?.let { it.games.map { game -> game.documentUri } + it.steamShortcuts.map { game -> game.documentUri } }.orEmpty()
        val sources = localMedia?.index()?.sourceUris.orEmpty()
        val grantOf = { uri: String -> runCatching { folderGrantUri(uri) }.getOrNull() }
        val gamesIn = gameUris.groupingBy(grantOf).eachCount()
        val mediaIn = sources.mapNotNullTo(HashSet(), grantOf)
        val read = boundForest?.reportedTrees.orEmpty()
        val picked = store.libraryFolders().map { folder ->
            val grant = grantOf(folder.uri)
            val games = gamesIn[grant] ?: 0
            val media = grant in mediaIn
            val artAndInfo = isMediaOnlyLibraryTree(folder.uri, sources, gameUris)
            folder.copy(
                artAndInfo = artAndInfo,
                path = runCatching { folderPathLabel(folder.uri) }.getOrNull(),
                games = games,
                media = media,
                // As useFolder's empty-folder notice decides it: scanned, read, and nothing in it.
                empty = scan != null && folder.uri in read && games == 0 && !media && !artAndInfo,
            )
        }
        val found = foundRootIds().map { id ->
            val tree = romRootTree(libraryAuthority, id)
            // The tile already names a card, so the page's line gives only its folder.
            LibraryFolder(tree, romRootTileLabel(id), path = id.substringAfter(':'), games = gamesIn[tree] ?: 0, media = tree in mediaIn, found = true)
        }
        return picked + found
    }

    /** [LibraryFilesProvider]'s authority in this build. */
    internal val libraryAuthority: String by lazy { packageName + LibraryFilesProvider.AUTHORITY_SUFFIX }

    /** Android's all-files access when Foldcade last looked for ROM folders. Only [lookForRomRoots] writes it. */
    @Volatile
    private var allFilesHeld = false

    /** The found folders the library reads now: none without all-files access. Any thread. */
    internal fun foundRootIds(): List<String> = if (allFilesHeld) store.foundRoots() else emptyList()

    /** Every folder the library reads: the player's picks, then the ROM folders Foldcade found. */
    internal fun libraryTrees(): List<String> = store.folderTrees() + foundRootIds().map { romRootTree(libraryAuthority, it) }

    /** What one look for ROM folders saw, and whether the folders the library reads changed. */
    private class RomRootLook(val seen: List<RomRoot>, val changed: Boolean, val pickStart: String?)

    private val romRootLook = Mutex()
    private val startupRootsLooked = CompletableDeferred<Unit>()
    private var romRootRefresh: Job? = null

    /**
     * Looks for `ROMs`, `roms` and `Emulation/roms` on every volume ([findRomRoots]). With
     * all-files access the ones no pick covers and the player has not removed become found
     * folders; a card that is out keeps its folders, so their games come back with it. Without
     * it nothing changes, and what was seen is only offered. Reads the disk: under [romRootLook],
     * never on Main.
     */
    private fun lookForRomRoots(): RomRootLook {
        val held = Environment.isExternalStorageManager()
        val wasHeld = allFilesHeld
        val volumes = try {
            mountedVolumes(this)
        } catch (failure: RuntimeException) {
            Log.w("Foldcade", "Storage volumes unreadable", failure)
            emptyList()
        }
        val folders = findRomFolders(volumes)
        val listed = folders.filter { it.systems.isNotEmpty() }
        var pickStart: String? = null
        // The disk is read; picks and removals are read now, under the lock Remove and Add a folder take.
        val (seen, before, next) = synchronized(foundRootsLock) {
            val picked = pickedStorageFolders(store.folderTrees())
            val removed = store.removedRoots()
            val seen = usableRomRoots(listed, picked, removed)
            val before = store.foundRoots()
            val next = if (!held) before else {
                val mounted = volumes.mapTo(HashSet()) { it.id }
                val away = before.filter { it.substringBefore(':') !in mounted && romRootUsable(it, picked, removed) }
                (seen.map { it.documentId } + away).distinct()
            }
            if (next != before) store.setFoundRoots(next)
            // Found folders the library reads already (all-files access) are no place to pick again.
            pickStart = libraryPickStart(folders, picked + if (held) next else emptyList(), removed)
            Triple(seen, before, next)
        }
        allFilesHeld = held
        return RomRootLook(seen, next != before || held != wasHeld && next.isNotEmpty(), pickStart)
    }

    /** Guards the found folders' store against a look that read the disk before a Remove or a pick. */
    private val foundRootsLock = Any()

    /**
     * Back on Home: Android's all-files page may have been answered, or a card put in. Looks
     * again off Main and scans only when the found folders changed, keeping the grid as it is
     * meanwhile. Then the one-time asks get their turn, see [offerSetupAsks].
     */
    internal fun refreshRomRoots() {
        if (romRootRefresh?.isActive == true) return
        romRootRefresh = pluginLoad.launch {
            startupRootsLooked.await()
            val look = romRootLook.withLock { lookForRomRoots() }
            // Games found just now count for the asks: RetroArch's cores ask names their systems.
            if (look.changed) reloadFolder(startup = true).join()
            val roleHeld = getSystemService(android.app.role.RoleManager::class.java)
                .isRoleHeld(android.app.role.RoleManager.ROLE_HOME)
            val apps = listOfNotNull(
                MoonlightLibrary.DISPLAY_NAME.takeIf { packageInstalled(app.foldcade.plugins.moonlight.MoonlightPlayer.OFFICIAL_PACKAGE) },
                GameNativeLibrary.DISPLAY_NAME.takeIf { gameNativePackagePresent() },
                DroidDeckLibrary.DISPLAY_NAME.takeIf { packageInstalled(DroidDeckPlayer.PACKAGE) },
            )
            withContext(Dispatchers.Main.immediate) { offerSetupAsks(look.seen, look.pickStart, roleHeld, apps) }
        }
    }

    /**
     * At most one ask per return Home, each once: first reading the ROM folders Foldcade saw,
     * then being Home. A restore's notice goes first.
     */
    private fun offerSetupAsks(seen: List<RomRoot>, pickStart: String?, roleHeld: Boolean, apps: List<String>) {
        shell.setHomeRoleHeld(roleHeld)
        val places = seen.map { romRootProse(it.documentId) }.distinct()
        val systems = seen.flatMap { it.systems }.distinct()
        // What was seen but can't be read yet leads Home's ways to add games, until access is allowed.
        shell.setRomFolderOffer(seen.firstOrNull()?.takeIf { !allFilesHeld }?.let { RomFolderOffer(places, systems, it.documentId) })
        // A ROM folder seen on this device, even one with no system folders yet: Add a folder's picker
        // opens there, not at the top of storage, where Android can't use the folder.
        shell.setFolderStart(pickStart)
        if (setupBackups.hasNotice()) return
        if (shell.maybeOfferFindGames(places, systems)) return
        // The offer is still owed: it waits for a moment without a dialog rather than queue behind Home.
        if (!allFilesHeld && seen.isNotEmpty() && !store.findGamesOffered()) return
        // No ROM folder to offer: RomM, a phone code away, or a folder of the player's own.
        if (shell.maybeAskAddGames()) return
        if (shell.maybeOfferRetroArchCores()) return
        shell.maybeAskHome(roleHeld, apps)
    }

    /**
     * Games just arrived: RetroArch's cores ask, if their systems need it, comes now rather than
     * at the first launch. Main thread. A restore's notice and a dialog already up go first.
     */
    private fun offerCoresForNewGames() {
        if (setupBackups.hasNotice()) return
        shell.maybeOfferRetroArchCores()
    }

    /**
     * Tells R1 once how many games found folders brought, after the scan that first sees
     * games in them. A folder with none yet waits, so games copied in later are told then.
     * Main thread.
     */
    private fun announceFoundGames() {
        val announced = store.announcedRoots()
        val fresh = foundRootIds().filter { it !in announced }
        if (fresh.isEmpty()) return
        val scan = (plugins.library(LocalFolderBackend.ID) as? LocalFolderBackend)?.mediaScan() ?: return
        val uris = scan.games.map { it.documentUri } + scan.steamShortcuts.map { it.documentUri }
        val counts = uris.groupingBy { runCatching { folderGrantUri(it) }.getOrNull() }.eachCount()
        val told = fresh.mapNotNull { id -> counts[romRootTree(libraryAuthority, id)]?.takeIf { it > 0 }?.let { id to it } }
        if (told.isEmpty()) return
        store.setAnnouncedRoots(announced + told.map { it.first })
        val places = told.map { romRootPlace(it.first) }
        postNotice(FoldNotice(
            id = FOUND_GAMES_NOTICE_ID,
            title = app.foldcade.language.FoundFolderCopy.foundTitle(told.sumOf { it.second }, places),
            body = app.foldcade.language.FoundFolderCopy.foundBody(places),
            postedMillis = System.currentTimeMillis(),
            settingsCategory = app.foldcade.language.SettingsCategory.Library,
        ))
    }

    /** Routed games and their completed-folder report travel together, including across an in-flight shortcut read. */
    @Volatile
    private var steamFiles = SteamFileReport()

    /** Captured with its folder snapshot, then routed only after local publication. */
    private class FoundSteamFiles(val files: List<SteamShortcut>, val current: () -> Boolean)

    private suspend fun useSteamFiles(found: FoundSteamFiles) {
        shelfPinsReady.await()
        routeSteamFiles(found)
    }

    /** Splits the .steam files between GameNative and DroidDeck. See [routeSteamFiles]. */
    private val steamRouting = Mutex()

    private suspend fun routeSteamFiles(found: FoundSteamFiles? = null): Unit = steamRouting.withLock {
        // A newer scan or forgotten folder can supersede a report while pins are restoring.
        if (found != null && !found.current()) return@withLock
        val before = steamFiles
        val files = found?.files ?: before.files
        val route = routeSteamFiles(
            files,
            gameNativeInstalled = gameNativePackagePresent(),
            droidDeckInstalled = packageInstalled(DroidDeckPlayer.PACKAGE),
        )
        steamFiles = SteamFileReport(files, route, found != null || before.reported)
        if (!before.reported || route.gameNative != before.route.gameNative) {
            refreshGameNative()
        }
        publishDroidDeck()
    }

    /** GameNative or DroidDeck came or went, so the .steam files may belong to the other now. */
    private fun rerouteSteamFiles() {
        pluginLoad.launch {
            pluginsReady.await()
            routeSteamFiles()
        }
    }

    private val folderRefreshes = FolderRefreshes(pluginLoad, 5_000L, SystemClock::elapsedRealtime)

    /** The folders the backend is bound to, so a background walk can tell whether it reached them all. */
    @Volatile
    private var boundForest: FolderForest? = null

    private var mediaIndexJob: Job? = null

    /** Builds after the ROM list is ready, and publishes only for the scan still bound to this forest. */
    private suspend fun refreshLocalMedia(backend: LocalFolderBackend, forest: FolderForest) = withContext(Dispatchers.Main.immediate) {
        if (boundForest !== forest) return@withContext
        val scan = backend.mediaScan() ?: return@withContext
        mediaIndexJob?.cancel()
        mediaIndexJob = pluginLoad.launch {
            try {
                val context = coroutineContext
                val index = buildLocalMediaIndex(scan, forest::children, forest::readText) { !context.isActive }
                withContext(Dispatchers.Main.immediate) {
                    if (boundForest !== forest || backend.mediaScan() !== scan || libraryTrees().isEmpty()) return@withContext
                    if (localMedia?.replace(index) == true) {
                        covers.forget(LocalFolderBackend.ID) { true }
                        gameInfo.forget(LocalFolderBackend.ID)
                        artRevision++
                        infoRevision++
                    }
                    // A tree can gain or lose games without changing its indexed media.
                    shell.setFolders(libraryFolders())
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w("Foldcade", "Local media index failed", failure)
            }
        }
    }

    /**
     * Returning Home walks the folders again in the background, so a DroidDeck or
     * GameNative sync shows without a restart. The board stays as it is while the
     * walk runs, and an unchanged or unreadable folder leaves it alone, as does a
     * walk that could not reach every saved folder: a card that is briefly away
     * keeps its games on Home. A reload that binds the folders again wins. Returns the walk,
     * or the one already running.
     */
    fun refreshFolderQuietly(force: Boolean = false): Job = folderRefreshes.quietly(force) {
        pluginLoad.launch {
            playersLoaded.await()
            val saved = libraryTrees()
            if (saved.isEmpty()) return@launch
            val backend = plugins.library(LocalFolderBackend.ID) as? LocalFolderBackend ?: return@launch
            val forest = boundForest ?: return@launch
            val refresh = try {
                perfMark("folder-walk quiet")
                readFolderRefresh(backend, { forest.complete && boundForest === forest }) {
                    loadPlatforms(
                        plugins,
                        LocalFolderBackend.ID,
                        folderName = backend::folderName,
                        occupiesBoth = { playerFor(null, it)?.occupiesBothDisplays == true },
                        connect = false,
                    )
                } ?: return@launch
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (fatal: VirtualMachineError) {
                throw fatal
            } catch (failure: Exception) {
                Log.w("Foldcade", "Folder refresh failed", failure)
                return@launch
            }
            val loaded = refresh.library
            if (loaded == LoadedLibrary.Unreachable) return@launch
            val found = folderRead.withLock {
                if (boundForest !== forest) return@withLock null
                val scan = backend.mediaScan()
                FoundSteamFiles(backend.steamShortcuts()) {
                    boundForest === forest && backend.mediaScan() === scan && libraryTrees() == saved
                }
            }
            // loadPlatforms uses the completed rescan, so the media index uses that same snapshot.
            if (refresh.changed) refreshLocalMedia(backend, forest)
            val games = when (loaded) {
                is LoadedLibrary.Platforms -> try {
                    loadEveryGame(LocalFolderBackend.ID, loaded)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    Log.w("Foldcade", "Folder refresh failed", failure)
                    return@launch
                }
                else -> emptyList()
            }
            withContext(Dispatchers.Main.immediate) {
                // The last folder was forgotten meanwhile, and its games already left.
                if (libraryTrees().isEmpty() || boundForest !== forest) return@withContext
                if (!refresh.changed) {
                    // The cached catalog is still current. Report a reconnected empty tree
                    // without republishing a scan and invalidating an in-flight media index.
                    shell.finishFolderReport(true, forest.reportedTrees.toSet(),
                        empty = backend.mediaScan()?.platforms?.isEmpty() == true, plugins.platformDefinitions())
                    shell.noteShelfChanged()
                } else if (loaded is LoadedLibrary.Platforms) {
                    shell.reportRestoreFolders(forest.reportedTrees.toSet())
                    shell.ingestLibrary(
                        LocalFolderBackend.ID,
                        games,
                        plugins.platformDefinitions(),
                        loaded.entries.associate { (it.platformId ?: it.id) to it.title },
                    )
                } else {
                    shell.reportRestoreFolders(forest.reportedTrees.toSet())
                    shell.dropLibrary(LocalFolderBackend.ID)
                }
                val waiting = shell.model.libraryGrid && shell.model.emptyGrid != EmptyGrid.Loading
                if (waiting && shell.hasLibraryGames()) shell.showCuratedHome()
                // Games copied into a found folder that had none are told about now.
                if (refresh.changed) announceFoundGames()
                offerCoresForNewGames()
            }
            found?.let { useSteamFiles(it) }
        }
    }

    fun reloadFolder(startup: Boolean = false): Job {
        libraryRetry = { reloadFolder() }
        val ticket = libraryTicket.incrementAndGet()
        val report = CompletableDeferred<Unit>()
        return folderRefreshes.record(pluginLoad.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            playersLoaded.await()
            if (ticket != libraryTicket.get()) return@launch
            val saved = libraryTrees()
            withContext(Dispatchers.Main.immediate) { shell.setFolders(libraryFolders()) }
            if (saved.isEmpty()) {
                withContext(Dispatchers.Main.immediate) {
                    if (ticket != libraryTicket.get()) return@withContext
                    mediaIndexJob?.cancel()
                    boundForest = null
                    localMedia?.replace(LocalMediaIndex.Empty)
                    covers.forget(LocalFolderBackend.ID) { true }
                    gameInfo.forget(LocalFolderBackend.ID)
                    artRevision++
                    infoRevision++
                    // The last folder was forgotten: its games leave the board.
                    shell.dropLibrary(LocalFolderBackend.ID)
                    // RomM's games are on the same board, so no folder is not no library. At startup
                    // (found folders whose access was turned off) Home keeps its board, as a fresh one does.
                    if (shell.hasLibraryGames() || startup) shell.showCuratedHome(fromStartup = startup) else shell.showNoLibrary()
                }
                report.complete(Unit)
                useSteamFiles(FoundSteamFiles(emptyList()) { boundForest == null && libraryTrees().isEmpty() })
                return@launch
            }
            // Home can draw its saved places before this scan finishes. An early startup read
            // must not replace that first grid with Loading; an explicit reload still shows it.
            if (!startup) withContext(Dispatchers.Main.immediate) {
                if (ticket == libraryTicket.get()) shell.showLoading(insidePlatform = false)
            }
            if (ticket != libraryTicket.get()) return@launch
            val backend = plugins.library(LocalFolderBackend.ID) as? LocalFolderBackend
            if (backend == null) {
                showFailure(ticket, insidePlatform = false)
                return@launch
            }
            val read = readFolders(ticket, backend, saved)
            deliverLibrary(ticket, LocalFolderBackend.ID, read.library, startup = startup,
                hasSteamFiles = read.steam?.files?.isNotEmpty() ?: steamFiles.files.isNotEmpty())
            // Storage can use the games now, while this reload finishes routing shortcut files.
            report.complete(Unit)
            withContext(Dispatchers.Main.immediate) {
                if (ticket != libraryTicket.get()) return@withContext
                announceFoundGames()
                // A folder just chosen: its games may need RetroArch's cores. Startup asks in its own order.
                if (!startup) offerCoresForNewGames()
            }
            read.steam?.let { useSteamFiles(it) }
        }, report).also {
            it.invokeOnCompletion { report.complete(Unit) }
            it.start()
        }
    }

    /** One folder read at a time, since each binds the backend to its own tree. */
    private val folderRead = Mutex()

    private data class FolderRead(val library: LoadedLibrary?, val steam: FoundSteamFiles? = null)

    /** Scans [saved] and captures their .steam files without waiting for shortcut restoration. */
    private suspend fun readFolders(ticket: Int, backend: LocalFolderBackend, saved: List<String>): FolderRead = folderRead.withLock {
        if (ticket != libraryTicket.get()) return@withLock FolderRead(null)
        try {
            // With all-files access, a folder Android's storage provider lists as empty is read again directly.
            val forest = FolderForest(contentResolver, saved.map(Uri::parse), sharedStorageWithAccess())
            val probePlatforms = app.foldcade.plugins.recomp.RecompCatalog.allEntries.asSequence()
                .filter { packageInstalled(it.packageId) }.flatMap { it.localProbePlatforms }
                .toSet()
            val openRom: ((String) -> java.io.InputStream?)? =
                if (probePlatforms.isNotEmpty()) { uri -> contentResolver.openInputStream(Uri.parse(uri)) } else null
            backend.bindTree(forest.root(), forest::children, openRom, probePlatforms)
            boundForest = forest
            perfMark("folder-walk reload")
            val loaded = loadPlatforms(
                plugins,
                LocalFolderBackend.ID,
                folderName = backend::folderName,
                occupiesBoth = { playerFor(null, it)?.occupiesBothDisplays == true },
            )
            // A failed read says nothing about the .steam files, and a newer reload has its own.
            val found = if (loaded != LoadedLibrary.Unreachable && ticket == libraryTicket.get()) {
                refreshLocalMedia(backend, forest)
                val scan = backend.mediaScan()
                if (forest.complete) FoundSteamFiles(backend.steamShortcuts()) {
                    boundForest === forest && backend.mediaScan() === scan && libraryTrees() == saved
                } else null
            } else null
            FolderRead(loaded, found)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (fatal: VirtualMachineError) {
            throw fatal
        } catch (failure: Exception) {
            Log.w("Foldcade", "Folder library failed", failure)
            FolderRead(null)
        }
    }

    internal val libraryResync = LibraryResync(
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        intervalMillis = RESYNC_INTERVAL_MILLIS,
        now = SystemClock::elapsedRealtime,
        onRunning = { shell.setLibrarySyncing(it) },
        work = ::resyncLibraries,
    )

    /** A Home screen was shown or covered. The resync and theme trial clocks run while any one is shown. */
    internal fun noteHomeShown() {
        val shown = homes.values.any { it.get()?.shellVisible == true }
        homeShownNow = shown
        libraryResync.noteShown(shown)
        noteThemeTrialShown(shown)
        moonlightStreams.hosts.watch(shown)
        componentUpdates.reevaluate()
    }

    /**
     * While Home is shown, the packs in use on trial count the time towards ending their trial,
     * every tick and the part of one when Home is covered. Main thread.
     */
    private fun noteThemeTrialShown(shown: Boolean) {
        if (shown == (themeTrialClock?.isActive == true)) return
        themeTrialClock?.cancel()
        themeTrialClock = null
        if (!shown) {
            creditThemeTrial()
            return
        }
        if (themeInstalls.ledger.themes.none { it.trial != null }) return
        themeTrialMark = SystemClock.elapsedRealtime()
        saveThemeTrial(themeArchivesInUse(), 0)
        themeTrialClock = themeTrialScope.launch {
            while (themeInstalls.ledger.themes.any { it.trial != null }) {
                delay(THEME_TRIAL_TICK_MILLIS)
                creditThemeTrial()
            }
        }
    }

    /** Counts the time since the last credit towards the trials of the packs in use. Main thread. */
    private fun creditThemeTrial() {
        val now = SystemClock.elapsedRealtime()
        val millis = (now - themeTrialMark).coerceAtLeast(0)
        themeTrialMark = now
        saveThemeTrial(themeArchivesInUse(), millis)
    }

    private fun saveThemeTrial(inUse: Set<String>, millis: Long) {
        scope.launch {
            try {
                themeInstalls.using(inUse)
                if (millis > 0) themeInstalls.shown(millis)
            } catch (error: Exception) { Log.w("FoldcadeTheme", "Theme trial not saved", error) }
        }
    }

    /**
     * The archives in files/themes the shell has in use: its theme, its icon theme, and the pack
     * of the background it shows. Main thread.
     */
    private fun themeArchivesInUse(): Set<String> = themePacksInUse().mapNotNull { it.archive }.toSet()

    /** The packs the saved theme, icon and background choices resolve to, with the packs each builds on. */
    private fun themePacksInUse(): List<PackagedTheme> {
        val model = shell.model
        val theme = themePacks.getOrNull(model.themeIndex - 1)
        val icons = model.iconThemeIndex?.let { themePacks.getOrNull(it - 1) }
        val background = themePacks.firstOrNull { model.backgroundMotion in it.resources.scenes }
        // A pack that extends another draws that one's icons and sounds too.
        return listOfNotNull(theme, icons, background).flatMap { listOf(it) + it.parents }.distinct()
    }

    /** Every pack as Settings › Look › Themes lists it. */
    internal fun themeEntries(): List<app.foldcade.language.ThemeEntry> {
        val inUse = themePacksInUse().map { it.resources.id }.toSet()
        val trials = themeInstalls.ledger.themes.filter { it.trial != null }.map { it.file }.toSet()
        // A pack taken out still loads until the restart, but the page has let it go.
        return themePacks.filter { pack -> pack.archive == null || themeInstalls.ledger.theme(pack.archive) != null }.map { pack ->
            app.foldcade.language.ThemeEntry(
                id = pack.resources.id,
                name = pack.name,
                release = pack.resources.file.release?.toString(),
                about = pack.resources.file.about,
                diagnostics = pack.resources.diagnostics,
                removable = pack.archive != null,
                inUse = pack.resources.id in inUse,
                onTrial = pack.archive != null && pack.archive in trials,
                parents = pack.parents.map { it.name },
            )
        }
    }

    /**
     * Starts Foldcade again, so packs installed or taken out load. A helper in its own process
     * brings Home back once this one has gone; this one leaves as an app does, not as a crash,
     * so no pack on trial is blamed.
     */
    internal fun restart(from: android.app.Activity) {
        from.startOnDisplay(Intent(from, RestartActivity::class.java),
            android.view.Display.DEFAULT_DISPLAY, multipleTask = false)
        from.finishAffinity()
        Runtime.getRuntime().exit(0)
    }

    /** Android's record of how this process ended before. A crash or ANR counts against a pack on trial. */
    private fun processExits(): List<ThemeProcessExit> {
        val manager = getSystemService(ActivityManager::class.java) ?: return emptyList()
        return manager.getHistoricalProcessExitReasons(packageName, 0, 16)
            .filter { it.processName == packageName }
            .map { ThemeProcessExit(it.timestamp, it.reason in ABNORMAL_EXITS) }
    }

    /**
     * Every library reads its games again: the folders, each RomM server, and the GameNative
     * catalog. New games join the board, gone ones leave it, and nothing else moves. The
     * Moonlight and DroidDeck shortcuts are read each time Home comes forward, so not here.
     */
    private suspend fun resyncLibraries() {
        pluginsReady.await()
        Log.i("Foldcade", "library-resync start")
        val model = shell.model
        val folders = when {
            libraryTrees().isEmpty() -> null
            !model.libraryGrid -> refreshFolderQuietly(force = true)
            // A failed read tries again, and an empty folder looks again. An open platform is left alone.
            model.gridKind == GridKind.Unreachable -> retryLibrary()
            model.emptyGrid == EmptyGrid.NoPlatforms -> reloadFolder()
            else -> null
        }
        val romm = joinOrSyncRomm()
        withContext(Dispatchers.IO) {
            // After the folders, which route their .steam files into the catalog.
            folders?.join()
            refreshGameNative()
        }
        romm.join()
        // Folders always answer; RomM said its own outcome as it ended.
        withContext(Dispatchers.Main.immediate) { shell.noteLibrarySynced() }
        Log.i("Foldcade", "library-resync end")
    }

    fun openPlatform(index: Int) {
        val entry = shell.entryAt(index) ?: return
        val libraryId = shell.activeLibraryId ?: return
        val platformId = entry.platformId ?: return
        shell.rememberPlatformPlace()
        libraryRetry = { openPlatformId(libraryId, platformId) }
        openPlatformId(libraryId, platformId)
    }

    fun leavePlatform() {
        libraryTicket.incrementAndGet()
        libraryRetry = { reloadFolder() }
        shell.restorePlatforms()
    }

    fun retryLibrary(): Job {
        return libraryRetry()
    }

    private fun openPlatformId(libraryId: String, platformId: String): Job {
        val ticket = libraryTicket.incrementAndGet()
        return pluginLoad.launch {
            playersLoaded.await()
            if (ticket != libraryTicket.get()) return@launch
            withContext(Dispatchers.Main.immediate) {
                if (ticket == libraryTicket.get()) shell.showLoading(insidePlatform = true)
            }
            val installed = plugins.playerPackageNames().filterTo(HashSet(), ::packageInstalled)
            val games = try {
                val folderName = (plugins.library(libraryId) as? LocalFolderBackend)?.let { backend ->
                    backend::folderName
                } ?: { "" }
                loadGames(
                    plugins,
                    libraryId,
                    platformId,
                    folderName = folderName,
                    occupiesBoth = { playerFor(null, it, installed::contains)?.occupiesBothDisplays == true },
                    gameOccupiesBoth = { game -> playerFor(shell.tileOf(homeGameId(game.backendId, game.remoteKey)), game.platformId, installed::contains, game)?.occupiesBothDisplays == true },
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (fatal: VirtualMachineError) {
                throw fatal
            } catch (failure: Exception) {
                Log.w("Foldcade", "Folder games failed", failure)
                null
            }
            withContext(Dispatchers.Main.immediate) {
                if (ticket != libraryTicket.get()) return@withContext
                if (games == null) shell.showUnreachable(insidePlatform = true) else shell.showGames(games)
            }
        }
    }

    /**
     * A network coming back refreshes the RomM catalog and syncs saves changed offline.
     * It waits until Android has validated the network, so a captive portal or a
     * link with no route yet does not use up the retry.
     */
    private val rommReconnect = object : ConnectivityManager.NetworkCallback() {
        private var validated: Network? = null

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            val ready = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            if (!ready) {
                if (validated == network) validated = null
                return
            }
            if (validated == network) return
            validated = network
            reconnectRomm()
        }

        override fun onLost(network: Network) {
            if (validated == network) validated = null
        }
    }

    /** Reloading also connects, which starts the plugin's sync of unsynced saves. */
    private fun reconnectRomm() {
        val sync = syncRomm()
        // After RomM has reconnected: a read racing the reconnect fails as if RomM were down (seen on the Thor).
        scope.launch(Dispatchers.Main.immediate) {
            sync.join()
            onNetworkBack?.invoke()
        }
    }

    /** Home's hook for a validated network coming back, as to reload a Saves page that had none. */
    var onNetworkBack: (() -> Unit)? = null

    /** True while Android has a network it has validated, so a failed RomM read is RomM's, not the device's. */
    internal fun hasValidatedNetwork(): Boolean = try {
        val connectivity = getSystemService(ConnectivityManager::class.java)
        connectivity?.getNetworkCapabilities(connectivity.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    } catch (_: SecurityException) {
        true
    }

    /**
     * Puts RomM's games on the same home board as the folder's, or takes them off
     * once no server is saved. The grid does not change mode while this runs. A
     * server that cannot be reached leaves the board as it was, placed tiles included.
     */
    /** Launch waits join startup's refresh instead of repeatedly cancelling it. */
    fun joinOrSyncRomm(): Job = synchronized(rommTicket) {
        rommRefreshJob?.takeIf { it.isActive } ?: syncRomm()
    }

    fun syncRomm(): Job {
        synchronized(rommTicket) {
            val readAt = shell.deviceMark()
            val report = savePreparation.beginReport()
            val ticket = rommTicket.incrementAndGet()
            rommRefreshJob?.cancel()
            return pluginLoad.launch {
                launchReady.await()
                if (ticket != rommTicket.get()) return@launch
                configureSavedRomm()
                val libraryId = RommCredentials.PLUGIN_ID
                if (store.rommOrigin() == null) {
                    withContext(Dispatchers.Main.immediate) {
                        if (ticket == rommTicket.get()) shell.dropLibrary(libraryId)
                    }
                    return@launch
                }
                try {
                    app.foldcade.plugins.romm.refreshRommCatalog(
                        plugins.library(libraryId),
                        cached = { snapshot ->
                            val savedGames = gameEntries(
                                plugins, libraryId, snapshot.games,
                                gameOccupiesBoth = { game -> playerFor(shell.tileOf(homeGameId(game.backendId, game.remoteKey)), game.platformId, ::packageInstalled, game)?.occupiesBothDisplays == true },
                            )
                            withContext(Dispatchers.Main.immediate) {
                                if (ticket != rommTicket.get() || store.rommOrigin() == null) return@withContext
                                shell.ingestLibrary(
                                    libraryId, savedGames, plugins.platformDefinitions(),
                                    snapshot.platforms.associate { it.platformId to it.displayName },
                                    readAt = readAt,
                                    restoreReported = false,
                                    settles = false,
                                )
                                refreshSaveService(libraryId)
                                val waiting = shell.model.libraryGrid && shell.model.emptyGrid != EmptyGrid.Loading
                                if (waiting && savedGames.isNotEmpty()) shell.showCuratedHome()
                            }
                        },
                    ) {
                        // The cached callback has answered. Launch and Storage need not wait for the live server.
                        report.complete(Unit)
                        val listed = when (val loaded = loadPlatforms(
                            plugins,
                            libraryId,
                            occupiesBoth = { playerFor(null, it)?.occupiesBothDisplays == true },
                        )) {
                            is LoadedLibrary.Platforms -> loaded
                            LoadedLibrary.NoPlatforms -> null
                            LoadedLibrary.Unreachable -> {
                                // Said where Sync games was pressed, and on RomM's tile, until a read gets through.
                                withContext(Dispatchers.Main.immediate) { if (ticket == rommTicket.get()) shell.setRommReached(false) }
                                return@refreshRommCatalog
                            }
                        }
                        val games = listed?.let { loadEveryGame(libraryId, it) }.orEmpty()
                        // A list read with the saved token means it works again, after a refusal that passed.
                        val tokenWorks = lookupOrUnreadable(store.restoreCredentials(credentials), RommCredentials.PLUGIN_ID, RommCredentials.ACCESS_TOKEN) is CredentialLookup.Present
                        withContext(Dispatchers.Main.immediate) {
                            if (ticket != rommTicket.get() || store.rommOrigin() == null) return@withContext
                            // Only a live answer counts: an offline cache would read with a refused token too.
                            val live = app.foldcade.plugins.romm.rommCatalogLive(plugins.library(libraryId))
                            if (tokenWorks && live) {
                                shell.rommAccepted()
                                refreshSaveService(libraryId)
                            }
                            // A list from the saved copy means RomM didn't answer this time.
                            shell.setRommReached(live)
                            shell.ingestLibrary(
                                libraryId,
                                games,
                                plugins.platformDefinitions(),
                                listed?.entries.orEmpty().associate { (it.platformId ?: it.id) to it.title },
                                readAt = readAt,
                                restoreReported = app.foldcade.plugins.romm.rommCatalogLive(plugins.library(libraryId)),
                            )
                            val waiting = shell.model.libraryGrid && shell.model.emptyGrid != EmptyGrid.Loading
                            if (waiting && games.isNotEmpty()) shell.showCuratedHome()
                            offerCoresForNewGames()
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (refused: PluginException.NotAuthenticated) {
                    // Not the message: a refusal's body can carry private details.
                    val status = (refused.cause as? app.foldcade.romm.RommHttpException)?.status
                    Log.w("Foldcade", "RomM library refused: ${refused.cause?.javaClass?.simpleName ?: "no token"} ${status ?: ""}".trimEnd())
                    // A restore leaves the token out on purpose, so its sign-in is still to do: R1's notice, RomM's
                    // tile and its places already say so, and it doesn't interrupt every launch with a dialog.
                    // A token RomM refused, or one that could not be read, still asks.
                    val restored = store.restoreRommNeedsSignIn()
                    withContext(Dispatchers.Main.immediate) {
                        if (ticket == rommTicket.get() && store.rommOrigin() != null) {
                            // Refused, not unreachable: until a sign-in its saves wait, and RomM's places say so.
                            shell.rommRefused()
                            if (!restored) shell.askToSignInAgain()
                        }
                    }
                } catch (failure: Exception) {
                    Log.w("Foldcade", "RomM library failed", failure)
                    withContext(Dispatchers.Main.immediate) { if (ticket == rommTicket.get() && store.rommOrigin() != null) shell.setRommReached(false) }
                }
            }.also {
                rommRefreshJob = it
                it.invokeOnCompletion { report.complete(Unit) }
            }
        }
    }

    /**
     * A library with platforms lands on the curated home grid.
     * Games are read here, off the main thread, then the board is updated.
     */
    private suspend fun deliverLibrary(
        ticket: Int,
        libraryId: String,
        loaded: LoadedLibrary?,
        startup: Boolean = false,
        hasSteamFiles: Boolean = false,
    ) {
        val games = if (loaded is LoadedLibrary.Platforms) {
            try {
                loadEveryGame(libraryId, loaded)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (fatal: VirtualMachineError) {
                throw fatal
            } catch (failure: Exception) {
                Log.w("Foldcade", "Library games failed", failure)
                null
            }
        } else {
            null
        }
        withContext(Dispatchers.Main.immediate) {
            if (ticket != libraryTicket.get()) return@withContext
            val onlyFound = libraryId == LocalFolderBackend.ID && store.folderTrees().isEmpty() && foundRootIds().isNotEmpty()
            val folderReported = libraryId == LocalFolderBackend.ID && loaded != LoadedLibrary.Unreachable && loaded != null &&
                (loaded !is LoadedLibrary.Platforms || games != null) && shell.finishFolderReport(
                    boundForest?.complete == true, boundForest?.reportedTrees?.toSet().orEmpty(),
                    empty = loaded == LoadedLibrary.NoPlatforms, plugins.platformDefinitions(),
                )
            when (loaded) {
                is LoadedLibrary.Platforms -> if (games == null) {
                    shell.showUnreachable(insidePlatform = false)
                } else {
                    shell.ingestLibrary(
                        libraryId,
                        games,
                        plugins.platformDefinitions(),
                        loaded.entries.associate { (it.platformId ?: it.id) to it.title },
                    )
                    shell.showCuratedHome(fromStartup = startup)
                    perfMark("library-published games=${games.size}")
                }
                // A folder of .steam files has games, just none of its own: GameNative's, DroidDeck's, or both.
                // Folders Foldcade found by itself never take Home over: an empty one (ES-DE makes
                // every system folder) has no games yet, and an unreachable one is a card that is out.
                LoadedLibrary.NoPlatforms -> if ((hasSteamFiles || onlyFound) && folderReported) {
                    shell.dropLibrary(libraryId)
                    shell.showCuratedHome(fromStartup = startup)
                } else if (onlyFound) {
                    // A card that is out may still hold games: they stay until a complete scan says otherwise.
                    shell.showCuratedHome(fromStartup = startup)
                } else {
                    shell.showNoPlatforms(libraryId)
                }
                LoadedLibrary.Unreachable, null -> if (onlyFound) shell.showCuratedHome(fromStartup = startup)
                    else shell.showUnreachable(insidePlatform = false)
            }
        }
    }

    private suspend fun loadEveryGame(libraryId: String, loaded: LoadedLibrary.Platforms): List<GridEntry> {
        val installed = plugins.playerPackageNames().filterTo(HashSet(), ::packageInstalled)
        val backend = plugins.library(libraryId)
        val folderName = (backend as? LocalFolderBackend)?.let { it::folderName } ?: { "" }
        val games = ArrayList<GridEntry>()
        for (entry in loaded.entries) {
            val platformId = entry.platformId ?: continue
            // A platform the listing counted as empty has nothing to fetch.
            if (entry.shortText == "0") continue
            games += loadGames(
                plugins,
                libraryId,
                platformId,
                folderName = folderName,
                occupiesBoth = { playerFor(null, it, installed::contains)?.occupiesBothDisplays == true },
                gameOccupiesBoth = { game -> playerFor(shell.tileOf(homeGameId(game.backendId, game.remoteKey)), game.platformId, installed::contains, game)?.occupiesBothDisplays == true },
            )
        }
        return games
    }

    private suspend fun showFailure(ticket: Int, insidePlatform: Boolean) {
        withContext(Dispatchers.Main.immediate) {
            if (ticket == libraryTicket.get()) shell.showUnreachable(insidePlatform)
        }
    }
}

/** The shortest time between two reads of RetroArch's cores when Foldcade returns to the front. */
private const val RETROARCH_RETURN_READ_MS = 60_000L

/** A kept cover's size: the grid's own tile size. */
private const val PLAY_ART_PX = 384

/** Histories kept for Play activity: everything played and two games. */
private const val PLAY_HISTORIES = 3

/** How long a hosted save folder waits, at most, for the players to load while Foldcade starts. */
private const val PLAYERS_LOAD_WAIT_MS = 10_000L

/** One notice for every folder found without asking; a later find replaces it. */
private const val SAVES_FOUND_NOTICE_ID = "foldcade:saves-found"
private const val FOUND_GAMES_NOTICE_ID = "foldcade:found-games"

/** How often a shown Home adds to the trial of the packs in use. */
private const val THEME_TRIAL_TICK_MILLIS = 15_000L

private val ABNORMAL_EXITS = setOf(
    ApplicationExitInfo.REASON_CRASH,
    ApplicationExitInfo.REASON_CRASH_NATIVE,
    ApplicationExitInfo.REASON_ANR,
)

/** What a Home receipt refresh learned about where a game's saves go. */
internal sealed interface RefreshSpot {
    /** Why the game has no save place; null when it has one, or this refresh can't tell. */
    data class Reason(val spot: app.foldcade.language.SpotFact.Unresolved?) : RefreshSpot
    /** An ARMSX2 card the next launch sets up, like a folder card the player just made. Only that launch can tell. */
    data object SetUpAtLaunch : RefreshSpot
}

/**
 * What the refresh records: whether the saves are reachable, and why not. Null records nothing, so a
 * card the next launch sets up neither reads as a bad game file nor replaces what the last launch found.
 */
internal fun receiptReachability(reachable: Boolean, found: RefreshSpot): ReceiptNote? = when (found) {
    RefreshSpot.SetUpAtLaunch -> null
    is RefreshSpot.Reason -> ReceiptNote(found.spot.takeUnless { reachable })
}

internal data class ReceiptNote(val spot: app.foldcade.language.SpotFact.Unresolved?)

/** See [FoldcadeApp.swap2BridgeExpected]. A null [state] hasn't answered yet; lost root must still block, as Hokkaido does. */
internal fun swap2BridgeExpected(linked: Boolean, state: app.foldcade.language.DeviceState?): Boolean =
    linked && (state == null || state.root != app.foldcade.language.DeviceRoot.Granted ||
        app.foldcade.plugins.swap2native.Swap2NativePlayer.PACKAGE in state.savePackages)
