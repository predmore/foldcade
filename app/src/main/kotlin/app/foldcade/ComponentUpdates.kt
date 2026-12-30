package app.foldcade

import android.app.AlarmManager
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.runtime.snapshotFlow
import app.foldcade.language.*
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray

internal const val AUTO_UPDATE_INTERVAL_MS = 6 * 60 * 60_000L
internal const val AUTO_UPDATE_RETRY_MS = 30 * 60_000L
internal const val AUTO_UPDATE_RESTART_MS = 60 * 60_000L

/** Wall time only throttles a restart. All live-process deadlines use the elapsed clock. */
internal fun automaticStartupDelay(now: Long, lastSuccess: Long): Long =
    if (lastSuccess > 0 && now >= lastSuccess) (AUTO_UPDATE_RESTART_MS - (now - lastSuccess)).coerceAtLeast(30_000L) else 30_000L

/** One scheduler and one quiet-moment gate for the app and every installed registry plugin. */
internal class ComponentUpdates(private val app: FoldcadeApp) {
    private var store: UpdateStore? = null
    private val loading by lazy { app.scope.async {
        UpdateStore(File(app.noBackupFilesDir, "updates/ledger.json"), app.scope).also { loaded ->
            observeVersions(loaded)
            withContext(Dispatchers.Main.immediate) { store = loaded; publishNotices() }
        }
    } }
    private val main = Handler(Looper.getMainLooper())
    private val alarms = app.getSystemService(AlarmManager::class.java)
    private var screenOffAt: Long? = null
    private val screenOffAlarm = AlarmManager.OnAlarmListener { reevaluate() }
    private var lastInput = SystemClock.elapsedRealtime()
    private val idle = Runnable { reevaluate() }
    private var started = false
    private var wasHomeReady = false
    private val observations = Mutex()
    private val checkWake = Channel<Unit>(Channel.CONFLATED)
    /** A setting the player just changed asks for the scheduled check now, so what it selects is staged without waiting hours. */
    @Volatile private var checkSoon = false

    /** Updates started from their R1 notice, by package. Main thread. */
    private val chosen = linkedMapOf<String, ChosenUpdate>()
    /** Of those, the ones handed to their catalog, and the ones whose installed version was read since they ended. */
    private val handedOver = mutableSetOf<String>()
    private val observing = mutableSetOf<String>()
    private val observed = mutableSetOf<String>()

    val selfEligible: Boolean by lazy {
        val signers = try { app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signerDigests() }
            catch (_: PackageManager.NameNotFoundException) { emptySet() }
        mayUpdateFoldcade(app.packageName, app.getString(R.string.foldcade_build_origin), signers)
    }

    fun label(packageName: String): String = when (packageName) {
        app.packageName -> if (packageName.endsWith(".debug")) "Foldcade Debug" else "Foldcade"
        else -> app.apkPluginCatalogs[packageName]?.source?.label ?: packageName
    }

    /** Package broadcasts and startup use the same comparison, including updates installed outside Foldcade. */
    fun observeInstalled(finished: ChosenUpdate? = null) {
        app.scope.launch {
            val loaded = loading.await()
            observations.withLock {
                observeVersions(loaded)
                withContext(Dispatchers.Main.immediate) {
                    if (finished != null && chosen[finished.packageName]?.chosenMillis == finished.chosenMillis) observed += finished.packageName
                    publishNotices()
                }
            }
        }
    }

    private fun observeVersions(loaded: UpdateStore) {
        (setOf(app.packageName) + app.apkPluginCatalogs.keys).forEach { packageName ->
            try {
                val info = app.packageManager.getPackageInfo(packageName, 0)
                loaded.observe(packageName, label(packageName), info.longVersionCode, info.versionName.orEmpty(), System.currentTimeMillis())
            } catch (_: PackageManager.NameNotFoundException) { }
        }
    }

    fun start() {
        if (started) return
        started = true
        screenChanged()
        app.scope.launch {
            val loaded = loading.await()
            app.awaitPlugins()
            val startedAt = SystemClock.elapsedRealtime()
            val allowColdChecksAt = startedAt + GitHubReleaseChecks.FRESH_MS
            var nextCheck = startedAt + automaticStartupDelay(System.currentTimeMillis(), loaded.lastAutomaticCheck)
            // Restore installed rows immediately. An expired disk entry can revalidate on the
            // usual schedule, while an empty cache waits until the first browsing window ends.
            val restored = mutableSetOf<ApkPluginCatalog>()
            for (catalog in installedCatalogs()) {
                if (catalog.automaticCheck(automatic = false, onlyIfStale = true, cacheOnly = true)) {
                    restored += catalog
                }
            }
            while (true) {
                if (checkSoon) { checkSoon = false; nextCheck = SystemClock.elapsedRealtime() }
                val remaining = nextCheck - SystemClock.elapsedRealtime()
                if (remaining > 0) {
                    // Screen-on wakes this wait too: time asleep counts on the elapsed clock.
                    withTimeoutOrNull(remaining) { checkWake.receive() }
                    continue
                }
                var success = true
                var deferred = false
                val allowColdChecks = SystemClock.elapsedRealtime() >= allowColdChecksAt
                val enabled = withContext(Dispatchers.Main.immediate) { app.shell.model.automaticUpdates }
                for (catalog in installedCatalogs()) {
                    if (!allowColdChecks && catalog.usesGitHubReleaseChecks &&
                        catalog !in restored && !catalog.hasReadRecompReleaseList) {
                        deferred = true
                        continue
                    }
                    val checked = catalog.automaticCheck(enabled, onlyIfStale = true, searchOlderReleases = true, scheduled = true)
                    if (catalog.verifiedApp == null) success = checked && success
                }
                val now = System.currentTimeMillis()
                val pause = app.githubReleaseChecks.pausedUntil.value
                if (success && !deferred && pause <= now) loaded.checked(now)
                withContext(Dispatchers.Main.immediate) { reevaluate() }
                val delay = when {
                    pause > now -> pause - now
                    success -> AUTO_UPDATE_INTERVAL_MS
                    else -> AUTO_UPDATE_RETRY_MS
                }
                nextCheck = SystemClock.elapsedRealtime() + delay
                if (deferred) nextCheck = minOf(nextCheck, allowColdChecksAt)
            }
        }
        app.scope.launch(Dispatchers.Main.immediate) {
            // Elapsed durations have their own deadlines; model changes should compare only gate state.
            snapshotFlow { gate().copy(idleMillis = 0, screenOffMillis = 0) }.collect { reevaluate() }
        }
        app.scope.launch(Dispatchers.Main.immediate) {
            // Closing R1 lets go of a finished update's place, so it sorts by its own time from then on.
            snapshotFlow { r1Open }.collect { open -> if (!open) publishNotices() }
        }
        app.scope.launch(Dispatchers.Main.immediate) {
            var previous = app.shell.model.includePrereleases
            snapshotFlow { app.shell.model.includePrereleases }.collect { include ->
                if (include != previous && selfEligible) {
                    previous = include
                    app.apkPluginCatalogs[PluginRegistry.foldcade.packageName]?.channelChanged()
                    checkNow()
                }
            }
        }
        app.scope.launch(Dispatchers.Main.immediate) {
            var previous = app.shell.model.automaticUpdates
            snapshotFlow { app.shell.model.automaticUpdates }.collect { on ->
                // Turned back on: a release a check found while it was off is downloaded now, not at the next tick.
                if (on && !previous) checkNow()
                previous = on
            }
        }
    }

    private fun installedCatalogs(): List<ApkPluginCatalog> = app.apkPluginCatalogs.values.filter { catalog ->
        try {
            app.packageManager.getPackageInfo(catalog.source.packageName, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    private fun checkNow() {
        checkSoon = true
        checkWake.trySend(Unit)
    }

    /** Called for Home input and taps; a new deadline replaces the old one. */
    fun playerInput() {
        lastInput = SystemClock.elapsedRealtime()
        main.removeCallbacks(idle)
        main.postDelayed(idle, SELF_UPDATE_IDLE_MS)
    }

    /** A brief lid close must never authorize a process-killing self update. */
    fun screenChanged(off: Boolean = app.getSystemService(PowerManager::class.java)?.isInteractive == false) {
        if (off) {
            if (screenOffAt == null) {
                val off = SystemClock.elapsedRealtime()
                screenOffAt = off
                alarms?.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, off + SELF_UPDATE_SCREEN_OFF_MS,
                    "foldcade:self-update", screenOffAlarm, main)
            }
        } else {
            screenOffAt = null
            alarms?.cancel(screenOffAlarm)
            app.githubReleaseChecks.clearExpiredPause()
            checkWake.trySend(Unit)
        }
        reevaluate()
    }

    val pluginWorkInFlight: Boolean get() = app.apkPluginCatalogs.values.any {
        it.source != PluginRegistry.foldcade && it.installInFlight
    }

    private fun gate(): UpdateGate = UpdateGate(
        automatic = app.shell.model.automaticUpdates,
        screensFree = app.store.session.bothScreensFree(),
        saveSync = app.saveFlow.isLocked || app.saveSweepRunning || app.shell.model.librarySyncing || app.shell.activity.values.any { it == TileActivity.Syncing },
        romDownload = app.shell.downloading.isNotEmpty() || app.shell.activity.values.any {
            it is TileActivity.Downloading || it == TileActivity.Checking || it == TileActivity.PreparingOnServer
        },
        themeInstall = app.updateThemeBusy,
        backup = app.backupWork.isLocked,
        launching = app.launchWork.active || app.launchWork.waitingToLight || app.suppressSaveConflict,
        screenOff = app.getSystemService(PowerManager::class.java)?.isInteractive == false,
        homeShown = app.updateHomeShown,
        idleMillis = SystemClock.elapsedRealtime() - lastInput,
        screenOffMillis = screenOffAt?.let { SystemClock.elapsedRealtime() - it } ?: 0,
        holdingPlayers = app.runningGames.holdingPackages(),
        pluginWork = pluginWorkInFlight,
    )

    /** A self update the player chose may commit now; see [maySelfUpdateNow]. */
    fun mayUpdateSelfNow(): Boolean = maySelfUpdateNow(gate())

    fun mayInstall(packageName: String): Boolean = mayInstall(packageName, gate())

    private fun mayInstall(packageName: String, gate: UpdateGate): Boolean {
        val verifiedApp = app.apkPluginCatalogs[packageName]?.verifiedApp
        if (verifiedApp == null) return mayInstallUpdate(packageName, packageName == app.packageName, gate)
        // Android may need to confirm a verified app update. Start one only while Home can show it.
        return gate.homeShown && !gate.screenOff && app.shell.model.uninstallAsk == null &&
            (app.packageManager.canRequestPackageInstalls() || app.deviceControl.canInstall(packageName)) &&
            app.apkPluginCatalogs.values.none { it.source.packageName != packageName && it.confirmationInFlight } &&
            mayInstallUpdate(packageName, false, gate.copy(automatic = app.store.recompAutoUpdate(packageName)))
    }

    /** Event driven: a gate change, Home return, screen-off or the idle deadline. */
    fun reevaluate() {
        if (!started) return
        checkWake.trySend(Unit)
        publishNotices()
        var gate = gate()
        val homeReady = gate.homeShown && gate.screensFree
        if (homeReady && !wasHomeReady) {
            lastInput = SystemClock.elapsedRealtime()
            gate = gate.copy(idleMillis = 0)
        }
        wasHomeReady = homeReady
        val catalogs = app.apkPluginCatalogs.values
        catalogs.filter { it.source != PluginRegistry.foldcade }.forEach { catalog ->
            if (mayInstall(catalog.source.packageName, gate)) catalog.installAutomatically()
        }
        // Starting a plugin above makes its job active immediately. Self goes last and checks again at commit.
        catalogs.firstOrNull { it.source == PluginRegistry.foldcade }?.let { self ->
            if (mayInstall(self.source.packageName)) self.installAutomatically()
        }
        main.removeCallbacks(idle)
        if (gate.idleMillis < SELF_UPDATE_IDLE_MS) main.postDelayed(idle, SELF_UPDATE_IDLE_MS - gate.idleMillis)
    }

    suspend fun keepRelease(packageName: String, release: PluginRelease) {
        loading.await().keepNotes(packageName, listOf(ReleaseNotes(release.versionCode, release.name.orEmpty(), release.body, release.prerelease, release.tag)))
    }

    private fun ApkPluginCatalog.readyVersion(): ReadyUpdateVersion? =
        stagedCode?.let { ReadyUpdateVersion(it, stagedName.takeIf { verifiedApp?.sameCodeRelease == true }) }

    private val r1Open: Boolean get() = app.shell.model.panel?.side == Side.Right

    /** Main thread. A on an update ready notice: the notice says updating at once, and follows the install to its end. */
    fun installFromNotice(packageName: String) {
        val catalog = app.apkPluginCatalogs[packageName] ?: return
        val before = chosen[packageName]
        if (before?.stage == ChosenUpdateStage.Updating) return
        forget(packageName)
        val now = System.currentTimeMillis()
        val update = ChosenUpdate(packageName, catalog.source.label, catalog.stagedName ?: before?.version.orEmpty(),
            before?.placeMillis ?: catalog.stagedAt, now)
        chosen[packageName] = update
        publishNotices()
        app.scope.launch(Dispatchers.Main.immediate) {
            catalog.installChosen()
            // Dismissed meanwhile: the install goes on, and its notice stays away.
            if (chosen[packageName]?.chosenMillis == now) handedOver += packageName
            publishNotices()
        }
    }

    fun follows(packageName: String): Boolean = packageName in chosen

    private fun forget(packageName: String) {
        chosen -= packageName
        handedOver -= packageName
        observing -= packageName
        observed -= packageName
    }

    private fun followChosen(unread: List<ComponentUpdate>): List<Pair<ChosenUpdate, FoldNotice>> {
        for ((packageName, update) in chosen.toMap()) {
            val catalog = app.apkPluginCatalogs[packageName]
            val state = app.shell.model.pluginCatalog(packageName)
            val settled = packageName in handedOver && catalog?.attemptSettled != false
            val next = update.next(state, settled, packageName in observed, unread)
            // With R1 closed the ledger's notice takes over. A release that kept its version code has none there,
            // so its own stays until it is dismissed or a newer release is ready.
            val replaced = update.landed(unread) != null || catalog?.stagedCode != null
            if (next == null || (next.stage == ChosenUpdateStage.Updated && !r1Open && replaced)) { forget(packageName); continue }
            chosen[packageName] = next
            val landed = state.status == PluginCatalogStatus.Installed || state.status == PluginCatalogStatus.Current
            if (settled && landed && next.stage != ChosenUpdateStage.Updated && observing.add(packageName)) observeInstalled(next)
        }
        return chosen.values.map { it to it.notice(app.shell.model.pluginCatalog(it.packageName), it.packageName == app.packageName, unread) }
    }

    fun publishNotices() {
        val store = store ?: return // Loaded history is observed before any update notice is published.
        val unread = store.unread()
        val following = followChosen(unread)
        val notices = mutableListOf<FoldNotice>()
        app.apkPluginCatalogs.values.forEach { catalog ->
            val version = catalog.readyVersion()
            val ready = if (catalog.verifiedApp == null) catalog.needsConfirmation else catalog.canNotify()
            if (version != null && ready && !store.readyHidden(catalog.source.packageName, version)) {
                notices += readyUpdateNotice(catalog.source.packageName, catalog.source.label, catalog.stagedName.orEmpty(),
                    catalog.stagedAt, silent = catalog.canInstallViaDevice)
            }
        }
        app.replaceUpdateNotices(updateNotices(unread, notices, following))
    }

    fun dismiss(ids: List<String>) {
        val store = store ?: return
        val read = mutableSetOf<String>()
        val ready = mutableMapOf<String, ReadyUpdateVersion>()
        ids.forEach { id -> when {
            id.startsWith(UpdateCopy.updatedPrefix) -> {
                val packageName = id.removePrefix(UpdateCopy.updatedPrefix)
                read += packageName
                if (chosen[packageName]?.stage == ChosenUpdateStage.Updated) forget(packageName)
            }
            id.startsWith(UpdateCopy.readyPrefix) -> {
                val packageName = id.removePrefix(UpdateCopy.readyPrefix)
                // A finished update keeps this id while R1 is open, so dismissing it reads it. A release
                // staged since then hasn't been shown, so its own ready notice still comes.
                if (chosen[packageName]?.stage == ChosenUpdateStage.Updated) read += packageName
                else app.apkPluginCatalogs[packageName]?.readyVersion()?.let { ready[packageName] = it }
                forget(packageName)
            }
        } }
        if (read.isNotEmpty() || ready.isNotEmpty()) store.dismiss(read, ready)
    }

    suspend fun update(packageName: String): ComponentUpdate? = loading.await().update(packageName, label(packageName))
    suspend fun flush() = loading.await().flush()

    suspend fun notes(update: ComponentUpdate): UpdateNotes {
        val store = loading.await()
        val bundledCode = 403L
        val bundled = if (update.packageName == app.packageName && update.fromCode < bundledCode && update.toCode >= bundledCode) {
            try {
                val body = app.assets.open("player-notes-v0.1.21.md").bufferedReader().use { it.readText() }
                ReleaseNotes(bundledCode, "0.1.21", body, tag = "v0.1.21")
            } catch (_: IOException) {
                null
            }
        } else null
        fun withBundled(notes: List<ReleaseNotes>): List<ReleaseNotes> =
            notesWithBundledCopy(update, notes, bundled)

        store.cached(update)?.let { return UpdateNotes(withBundled(it)) }
        val catalog = app.apkPluginCatalogs[update.packageName]
        if (catalog?.verifiedApp?.emulator != null) return UpdateNotes(store.known(update))
        val source = if (update.packageName == app.packageName) PluginRegistry.foldcade
            else catalog?.source ?: return UpdateNotes(emptyList())
        try {
            suspend fun read(cacheOnly: Boolean): List<ReleaseNotes> {
                val response = app.githubReleaseChecks.githubReleaseResponse(releaseListApi(source),
                    maxBytes = RELEASE_LIST_MAX_BYTES, revalidate = !cacheOnly, cacheOnly = cacheOnly)
                if (cacheOnly && response.status == 404) return emptyList()
                check(response.status == 200)
                return JSONArray(response.body.decodeToString()).objects().filterNot { it.optBoolean("draft") }.map { release ->
                    val body = if (release.isNull("body")) "" else release.optString("body")
                    val name = body.lineSequence().firstOrNull { it.startsWith("versionName:") }?.substringAfter(':')?.trim()
                        ?: release.optString("tag_name").removePrefix("v")
                    ReleaseNotes(releaseVersionCode(body), name, body, release.optBoolean("prerelease"), release.optString("tag_name"))
                }
            }

            val cached = try { read(cacheOnly = true) } catch (_: GitHubReleaseNotCached) { emptyList() }
            val releases = if (cached.any { it.code == update.toCode }) cached else read(cacheOnly = false)
            val complete = releases.any { it.code == update.toCode }
            store.keepNotes(update.packageName, releases, rangeKey(update).takeIf { complete })
            return UpdateNotes(withBundled(store.known(update)))
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled
        } catch (failure: Exception) {
            // A downloaded release still has its notes when GitHub is offline or its rolling tag moved.
            val available = withBundled(store.known(update)).ifEmpty { throw failure }
            return updateNotesAfterFetchFailure(update, available)
        }
    }
}
