package app.foldcade

import app.foldcade.plugins.gbads.DsApp
import app.foldcade.plugins.emulators.M64PlusPlayer
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.edit
import android.app.Activity
import android.app.ActivityOptions
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.ComponentName
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.provider.Settings
import android.view.InputDevice
import android.os.Bundle
import android.view.Display
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.focus.FocusRequester
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import app.foldcade.host.play.PlaySignal
import app.foldcade.api.isAndroidHomeRecall
import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Credential
import app.foldcade.api.plugin.DeviceCodePoll
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.GameActivity
import app.foldcade.api.plugin.LaunchFlag
import app.foldcade.api.plugin.LaunchRequest
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.api.plugin.Player
import app.foldcade.api.plugin.PluginException
import app.foldcade.api.plugin.SaveConflict
import app.foldcade.api.plugin.SaveConflictChoice
import app.foldcade.api.plugin.SaveCopy
import app.foldcade.api.plugin.HostedSaveFolder
import app.foldcade.api.plugin.SaveFolderHolder
import app.foldcade.api.plugin.SaveFolderPart
import app.foldcade.api.plugin.SaveFolderSearch
import app.foldcade.api.plugin.SaveSyncState
import app.foldcade.api.plugin.StartDisplay
import app.foldcade.language.hokkaidoSetupMessage
import app.foldcade.plugins.hokkaido.HokkaidoPlayer
import app.foldcade.plugins.gbads.DualScreenPlayer
import app.foldcade.plugins.gbads.PokeDaisyPlayer
import app.foldcade.plugins.swap2native.Swap2NativePlayer
import app.foldcade.plugins.recomp.PeanutsRecompPlayer
import app.foldcade.plugins.recomp.PeanutsTitle
import app.foldcade.plugins.recomp.recompStorageLabel
import app.foldcade.plugins.recomp.RecompGuidance
import app.foldcade.plugins.recomp.RecompHandoff
import app.foldcade.plugins.recomp.RecompPlayer
import app.foldcade.plugins.recomp.UnleashedRecompPlayer
import app.foldcade.plugins.recomp.RecompRomRating
import app.foldcade.artwork.SteamGridDb
import app.foldcade.language.StorageCopy
import app.foldcade.language.StorageTab
import app.foldcade.language.settingsActivityScreen
import app.foldcade.language.MotionSpeed
import app.foldcade.language.AboutCopy
import app.foldcade.language.playScreen
import app.foldcade.language.SaveConflictAction
import app.foldcade.language.SaveConflictPrompt
import app.foldcade.language.SaveConflictSide
import app.foldcade.language.Copy
import app.foldcade.language.PlayerChoiceCopy
import app.foldcade.language.SignedInBackend
import app.foldcade.language.DialogButton
import app.foldcade.language.*
import app.foldcade.plugins.emulators.FlycastPlayer
import app.foldcade.plugins.fractal.FractalPlayer
import app.foldcade.host.backup.*
import app.foldcade.language.PlayCopy
import app.foldcade.language.playHistoryDone
import app.foldcade.language.DialogKind
import app.foldcade.language.DialogState
import app.foldcade.language.Effect
import app.foldcade.language.GridKind
import app.foldcade.language.HOME_ANDROID_APPS
import app.foldcade.language.HOME_ANDROID_GAMES
import app.foldcade.language.HomeKeys
import app.foldcade.language.HostScreen
import app.foldcade.language.LaunchStep
import app.foldcade.language.closeBothPanelDialog
import app.foldcade.language.SAME_PREFIX
import app.foldcade.language.homeGameId
import app.foldcade.language.missingPlayerDialog
import app.foldcade.language.noFileDialog
import app.foldcade.language.noSharedPathDialog
import app.foldcade.language.playerNotice
import app.foldcade.language.PlayerPages
import app.foldcade.language.AndroidSetting
import app.foldcade.language.edenRestartDialog
import app.foldcade.language.blocksLaunch
import app.foldcade.language.isEdenGrant
import app.foldcade.language.isEdenSessionChange
import app.foldcade.language.canConfirmSaveLocation
import app.foldcade.language.hostedCardMismatch
import app.foldcade.language.armsX2OutsideCard
import app.foldcade.language.edenWrongFolderDialog
import app.foldcade.language.retroArchCoresDialog
import app.foldcade.language.retroArchStorageDialog
import app.foldcade.language.retroArchStoreBuildDialog
import app.foldcade.language.hostedSavesDialog
import app.foldcade.language.playerSetupDialog
import app.foldcade.language.saveFolderDialog
import app.foldcade.language.closeGameDialog
import app.foldcade.language.restartGameDialog
import app.foldcade.language.resumeGameDialog
import app.foldcade.language.PanelKeyActivity
import app.foldcade.language.PromptKey
import app.foldcade.language.interpretThorStyle
import app.foldcade.plugins.armsx2.ArmsX2Player
import app.foldcade.plugins.aps3e.Aps3ePlayer
import app.foldcade.plugins.dolphin.DolphinPlayer
import app.foldcade.plugins.eden.EdenPlayer
import app.foldcade.plugins.eden.EDEN_DUO_PACKAGE
import app.foldcade.plugins.explus.ExPlusPlayer
import app.foldcade.plugins.ppsspp.PpssppPlayer
import app.foldcade.plugins.retroarch.RetroArchPlayer
import app.foldcade.plugins.romm.ROMM_ORIGIN_KEY
import app.foldcade.plugins.romm.noteRommVersionOpened
import app.foldcade.romm.RomProgress
import app.foldcade.romm.RommClient
import app.foldcade.romm.RommSignInResult
import app.foldcade.romm.normalizeSetupOrigin
import java.time.Duration
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import app.foldcade.ui.PanelHost

/** How long a confirmed save delete can be undone before RomM is asked. */
private const val SAVE_DELETE_UNDO_MS = 8_000L

abstract class FoldcadeHomeActivity : PanelKeyActivity() {
    protected abstract val launchesCompanion: Boolean

    private companion object {
        const val EXTRA_DIALOG = "foldcade.dialog"
        const val EXTRA_SHELF_PREVIEW = "foldcade.shelfPreview"
        const val EXTRA_SETTINGS_PREVIEW = "foldcade.settings"
        const val EXTRA_DIALOG_INDEX = "foldcade.dialogIndex"
        const val EXTRA_DIALOG_SCREEN = "foldcade.dialogScreen"
        const val EXTRA_SAVE_CONFLICT = "foldcade.saveConflict"
        const val STATE_FOLDER_PICKER = "foldcade.folderPicker"

        /** Set up saves was open, on this tile ("" for All set), so a Home Android recreates opens it again. */
        const val STATE_SAVE_SETUP = "foldcade.saveSetup"
    }

    private val displays by lazy { Displays(this) }
    private val foldcade by lazy { application as FoldcadeApp }
    private var resumed = false
    private var initialHomeRecallPending = false
    private var reopenedFromIntent = false
    private var recoveryWindow: PanelRecoveryWindow? = null
    internal val panelFocus = FocusRequester()

    /** True while this panel is resumed and its display is fully on. */
    var shellVisible by mutableStateOf(false)
        private set

    /** Windows the panel has been attached to. [PanelRecoveryWindow] moves it at each wake and return. */
    var panelWindows by mutableIntStateOf(0)
        private set

    private val backdropDisplayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = refreshShellVisible()
        override fun onDisplayRemoved(displayId: Int) = refreshShellVisible()
        override fun onDisplayChanged(displayId: Int) = refreshShellVisible()
    }

    private var folderPurpose = FolderPurpose.Library
    private var folderGuide: app.foldcade.language.FolderGuide? = null
    /** The library folder Pick again stands in for: a different pick replaces it, so an empty source never lingers beside the new one. */
    private var folderReplacing: String? = null
    private var besideFixPickerId: String? = null
    private var pendingLaunch: Int? = null

    /** A library game waiting on the save-folder ask, see [askSaveFolder]. Kept by the app, so a recreated Home still has it. */
    private var pendingBackend: PendingBackendLaunch?
        get() = foldcade.pendingSaveAsk
        set(value) {
            foldcade.pendingSaveAsk = value
        }

    private var closeConfirmed = false
    private var pendingGameResume: (() -> Unit)? = null
    private var settingsPlayerId: String? = null
    private var libraryReturn: LibraryReturn? = null
    private var deviceCodeJob: Job? = null

    /** Settings › System › Backup › Play history › Export: where the file goes. */
    private val playExport = registerForActivityResult(ExportDocument()) { uri ->
        uri?.let(::exportPlayHistory)
    }

    /** Settings › System › Backup › Play history › Import: the file to add. */
    private val playImport = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(::importPlayHistory)
    }

    private val setupExport = registerForActivityResult(ExportDocument()) { uri ->
        if (uri != null) exportSetup(uri)
    }
    private val setupImport = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) readSetup { contentResolver.openInputStream(uri) ?: throw java.io.IOException("No input") }
    }

    private var recompSetupResult: CompletableDeferred<ActivityResult>? = null
    private val recompSetupActivity = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val pending = recompSetupResult
        recompSetupResult = null
        pending?.complete(result)
    }

    private var bridgeResult: CompletableDeferred<ActivityResult?>? = null
    private val bridgeLink = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        bridgeResult?.complete(it)
    }

    private fun missingTrees(): Map<String, String> = buildMap {
        if (foldcade.dataGrant() == null) foldcade.offeredData()?.let { put(DATA_ROOT, it) }
        if (foldcade.linkedAppData() == null) foldcade.offeredAppData()?.let { put(APP_DATA_ROOT, it) }
        if (foldcade.linkedHokkaidoTree() == null) foldcade.offeredHokkaidoTree()?.let { put(HokkaidoPlayer.ID, it) }
    }

    /** Suppress repeat prompts after a delivered answer, but allow a retry if linking was interrupted. */
    internal suspend fun linkSaveTrees(): Boolean {
        if (bridgeResult != null || isFinishing || isDestroyed) return false
        val expected = missingTrees()
        if (DATA_ROOT !in expected && APP_DATA_ROOT !in expected) return false
        val pkg = foldcade.deviceControl.pluginPackage ?: return false
        val pending = CompletableDeferred<ActivityResult?>()
        bridgeResult = pending
        val result = try {
            bridgeLink.launch(Intent().setClassName(pkg, "app.foldcade.thor.LinkSavesActivity")
                .putExtra("roots", expected.keys.toTypedArray()))
            pending.await()
        } catch (cancelled: CancellationException) { throw cancelled }
          catch (_: RuntimeException) { return false }
          finally { bridgeResult = null }
        if (result == null) return false
        val data = result.data ?: return true
        val clip = data.clipData ?: return true
        if (result.resultCode != Activity.RESULT_OK || clip.itemCount != expected.size ||
            !acceptsSaveLink(expected.values.toList(), missingTrees().values.toList(), data.dataString,
                List(clip.itemCount) { clip.getItemAt(it).uri?.toString() }, data.flags)) return true
        var persisted = true
        for (tree in expected.values) {
            try { contentResolver.takePersistableUriPermission(Uri.parse(tree), LINK_ACCESS) }
            catch (_: SecurityException) { persisted = false }
        }
        foldcade.refreshSaveBindings()
        foldcade.refreshSaveBridge()
        return persisted
    }

    /** No folder picker. Re-check consent, the exact tree, and the durable grant after the activity returns. */
    internal suspend fun linkHokkaido() = withContext(Dispatchers.Main.immediate) {
        val control = foldcade.deviceControl
        if (control.pluginPackage != null && foldcade.offeredHokkaidoTree() == null) {
            control.check()
            kotlinx.coroutines.withTimeoutOrNull(5_000) { control.awaitIdle() }
        }
        foldcade.refreshSaveBindings()
        val expected = foldcade.offeredHokkaidoTree() ?: return@withContext
        if (foldcade.linkedHokkaidoTree() != null || isFinishing || isDestroyed) return@withContext
        val pkg = control.pluginPackage ?: return@withContext
        if (bridgeResult != null) {
            bridgeResult?.await()
            if (foldcade.linkedHokkaidoTree() != null || isFinishing || isDestroyed) return@withContext
        }
        val pending = CompletableDeferred<ActivityResult?>().also {
            bridgeResult = it
            try {
                bridgeLink.launch(Intent().setClassName(pkg, "app.foldcade.thor.LinkSavesActivity").putExtra("root", HokkaidoPlayer.ID))
            } catch (_: RuntimeException) { it.complete(null) }
        }
        val result = try { pending.await() } finally { if (bridgeResult === pending) bridgeResult = null }
        val data = result?.data
        if (result?.resultCode != Activity.RESULT_OK || data == null ||
            !acceptsHokkaidoLink(expected, foldcade.offeredHokkaidoTree(), data.dataString, data.flags)) throw HokkaidoNotPlaced(app.foldcade.language.HokkaidoCopy.unavailable)
        try {
            contentResolver.takePersistableUriPermission(Uri.parse(expected), LINK_ACCESS)
        } catch (_: SecurityException) { throw HokkaidoNotPlaced(app.foldcade.language.HokkaidoCopy.unavailable) }
        foldcade.refreshSaveBindings()
        if (foldcade.linkedHokkaidoTree() != expected) throw HokkaidoNotPlaced(app.foldcade.language.HokkaidoCopy.unavailable)
    }

    internal suspend fun showHokkaidoLink(explicit: Boolean = false) {
        try {
            linkHokkaido()
            if (!explicit || foldcade.linkedHokkaidoTree() != null) return
        } catch (_: HokkaidoNotPlaced) { /* Explain a refused link in Settings. */ }
        val message = foldcade.shell.model.hokkaidoSetupMessage()
        foldcade.shell.present(playerNotice(HokkaidoPlayer.DISPLAY_NAME, message, hostScreen()))
    }

    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        folderGuide = null
        foldcade.shell.showFolderGuide(null)
        val purpose = folderPurpose
        folderPurpose = FolderPurpose.Library
        val replacing = folderReplacing
        folderReplacing = null
        val besideFixId = besideFixPickerId
        besideFixPickerId = null
        if (uri == null) {
            when (purpose) {
                FolderPurpose.Firmware -> settingsPlayerId = null
                FolderPurpose.LaunchOffer -> skipSaveFolderAndLaunch(SaveFolderAnswer.PickerCancelled)
                FolderPurpose.SaveOffer -> {
                    settingsPlayerId = null
                    skipSaveFolderAndLaunch(SaveFolderAnswer.PickerCancelled)
                }
                FolderPurpose.Settings -> {
                    val playerId = settingsPlayerId
                    settingsPlayerId = null
                    foldcade.scope.launch(Dispatchers.IO) {
                        foldcade.awaitPlugins()
                        val player = playerId?.let(foldcade.plugins::player)
                        foldcade.saveProtection.incidents().filter {
                            it.playerKey == player?.saveFolderId() && it.repair == RepairState.Binding &&
                                if (besideFixId == null) !it.besideGame else it.id == besideFixId
                        }
                            .forEach { foldcade.saveProtection.put(it.copy(repair = app.foldcade.language.RepairState.Guided)) }
                        foldcade.refreshSaveProtection(player)
                    }
                }
                FolderPurpose.Library -> Unit
                FolderPurpose.RetroArchCores -> settleRetroArchCores()
                FolderPurpose.EdenFolder -> declineEdenFolder()
                FolderPurpose.EdenSaveOffer -> skipSaveFolderAndLaunch(SaveFolderAnswer.PickerCancelled)
            }
            return@registerForActivityResult
        }
        foldcade.scope.launch(Dispatchers.Main.immediate) {
            // A process that died behind the picker is still loading: the saved player id needs its player.
            foldcade.awaitPlugins()
            when (purpose) {
                FolderPurpose.RetroArchCores -> useRetroArchFolder(uri)
                FolderPurpose.EdenFolder -> useEdenFolder(uri)
                FolderPurpose.EdenSaveOffer -> useEdenFolder(uri, saveOffer = true)
                FolderPurpose.Library -> {
                    if (persistTreeGrant(write = true) { flags ->
                        contentResolver.takePersistableUriPermission(uri, flags)
                    }) {
                        // Pick again on a source with nothing in it: the new folder takes its place.
                        replacing?.takeIf { it != uri.toString() }?.let { old ->
                            // Named before the old folder leaves, so the shelf lands on this one even if the library already read it.
                            foldcade.shell.focusFolderAfterPick(uri.toString())
                            foldcade.forgetFolder(old)
                        }
                        foldcade.useFolder(uri)
                    } else {
                        foldcade.shell.present(playerNotice(Copy.folderGrantTitle, Copy.folderGrantFailed, hostScreen()))
                    }
                }
                FolderPurpose.LaunchOffer -> {
                    // Not the player's folder: ask again, and the game waits.
                    val player = playerForPendingLaunch()
                    val folder = pickedSaveFolder(uri, player, ask = true) ?: return@launch
                    if (foldcade.saveFlow.withLock { rememberSaveFolder(folder, player) }) {
                        pendingLaunch?.let { launchGame(it) }
                    } else {
                        cancelLaunches()
                    }
                }
                FolderPurpose.SaveOffer -> {
                    val player = settingsPlayerId?.let { foldcade.plugins.player(it) }
                    settingsPlayerId = null
                    val folder = pickedSaveFolder(uri, player, ask = pendingBackend != null) ?: return@launch
                    // A recreated screen lost the game. The folder is kept, and the next press starts it.
                    val pending = pendingBackend
                    pendingBackend = null
                    if (foldcade.saveFlow.withLock { rememberSaveFolder(folder, player) } && pending != null) {
                        continueBackendSaveAsk(pending, SaveFolderAnswer.Chosen)
                    } else {
                        cancelLaunches()
                    }
                }
                FolderPurpose.Firmware -> {
                    val player = settingsPlayerId?.let(foldcade.plugins::player)
                    settingsPlayerId = null
                    val docs = AndroidSaveDocuments(contentResolver)
                    val destination = withContext(Dispatchers.IO) {
                        pickedFirmwareFolder(uri.toString(), AndroidSaveFolderFinder(foldcade)::isDirectory) { root ->
                            if (docs.createFolder(root, "system")) docs.children(root, "")?.firstOrNull { it.isFolder && it.name == "system" }?.uri else null
                        }
                    }
                    if (destination == null) {
                        if (player != null) foldcade.shell.showDialog(app.foldcade.language.firmwareFolderDialog(
                            player.id, app.foldcade.language.FirmwareCopy.wrongFolder, hostScreen()))
                        return@launch
                    }
                    if (!persistTreeGrant(write = true) { flags -> contentResolver.takePersistableUriPermission(uri, flags) }) {
                        foldcade.shell.present(playerNotice(Copy.saveFolderTitle, Copy.folderGrantFailed, hostScreen()))
                    } else if (player != null) {
                        val previous = foldcade.store.playerFirmwareFolder("retroarch")
                        foldcade.store.setPlayerFirmwareFolder("retroarch", destination)
                        foldcade.dismissNotice("firmware-folder:${player.saveFolderId()}")
                        if (previous != null && previous != destination) foldcade.releaseUnusedFolderGrant(previous,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                    }
                }
                FolderPurpose.Settings -> {
                    val player = settingsPlayerId?.let { foldcade.plugins.player(it) }
                    settingsPlayerId = null
                    if (besideFixId != null) {
                        val incident = foldcade.saveProtection.incident(besideFixId)?.takeIf { it.besideGame && it.playerKey == player?.saveFolderId() }
                        if (incident != null && player != null) {
                            val folder = pickedSaveFolder(uri, player, ask = false) ?: return@launch
                            confirmBesideSaveFolder(player, incident, folder)
                        }
                        return@launch
                    }
                    val incident = foldcade.saveProtection.incidents().firstOrNull {
                        it.playerKey == player?.saveFolderId() && it.repair == RepairState.Binding && !it.besideGame
                    }
                    if (player is EdenPlayer && incident?.isEdenGrant == true) {
                        allowEdenSaveFolder(player, incident, uri)
                        return@launch
                    }
                    if (incident != null && player != null) {
                        val folder = pickedSaveFolder(uri, player, ask = false) ?: return@launch
                        val scopedRetroArch = player is RetroArchPlayer && incident.gameIds.isNotEmpty()
                        val repairInPlace = scopedRetroArch || incident.armsX2OutsideCard || incident.dolphinCustomCard
                        val expected = if (repairInPlace) incident.bound?.identity else incident.live?.identity
                        val oldOwnProvider = incident.bound?.identity?.substringBefore(':') == DolphinPlayer.PROVIDER
                        val requiresDolphinProvider = player is DolphinPlayer && oldOwnProvider &&
                            (incident.kind == IncidentKind.LostAccess || incident.dolphinCustomCard)
                        if (!repairFolderMatches(expected, storageIdentity(folder.toString(), packageName)) ||
                            requiresDolphinProvider && providerSaveRootPackage(player, folder.toString()) == null) {
                            val copy = app.foldcade.language.SaveProtectionCopy
                            foldcade.shell.noteSaveFix(when {
                                requiresDolphinProvider -> copy.dolphinOwnFolder
                                repairInPlace -> copy.chooseThere(incident.bound?.label.orEmpty())
                                else -> copy.wrongPick(incident.playerName, incident.live?.label.orEmpty())
                            })
                            return@launch
                        }
                        if (!usesOwnStorage(folder) &&
                            !persistTreeGrant(write = true) { flags -> contentResolver.takePersistableUriPermission(Uri.parse(folderGrantUri(folder.toString())), flags) }) {
                            foldcade.shell.noteSaveFix(Copy.folderGrantFailed)
                            return@launch
                        }
                        if (player is DolphinPlayer && incident.dolphinCustomCard) {
                            try { confirmDolphinCard(player, incident, folder) }
                            catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { foldcade.shell.noteSaveFix(Copy.saveNotPlacedBody) }
                            return@launch
                        }
                        try {
                            foldcade.saveFlow.withLock {
                                val knownGame = if (scopedRetroArch && incident.retroArchAlternate() != null) withContext(Dispatchers.Main.immediate) {
                                    incident.gameIds.firstNotNullOfOrNull(foldcade.shell::saveGame)
                                } else null
                                val preserved = withContext(Dispatchers.IO) {
                                    if (player is ArmsX2Player && incident.armsX2OutsideCard) {
                                        val config = player.cardConfig(foldcade.playerSaves.folderAccess(player, folder.toString(), allowWrite = false))
                                        if (!config.nativeReadable || config.directory == null) {
                                            val copy = app.foldcade.language.SaveProtectionCopy
                                            val detail = if (config.nativeReadable) copy.armsX2CardOutside else copy.armsX2ConfigUnavailableDetail
                                            withContext(Dispatchers.Main.immediate) { foldcade.shell.noteSaveFix(detail) }
                                            return@withContext null
                                        }
                                    }
                                    foldcade.saveProtection.put(incident.copy(recoveryRequired = true))
                                    val copies = foldcade.cachedSaveSpots(player).filterKeys(incident::appliesTo)
                                        .mapValues { (_, spots) -> spots.map { it.copy(folderUri = folder.toString()) } }.toMutableMap()
                                    val route = foldcade.hostedAsk?.pending?.route ?: foldcade.savePickerRequest?.route
                                    if (route != null && repairReadsHeldGame(incident, route)) {
                                        val target = foldcade.plugins.ensureLocal(route.play.backendId, route.play)
                                        copies[route.saves] = foldcade.playerSaves.probeSpots(player, route.saves, target, folder.toString())
                                    }
                                    if (player is RetroArchPlayer && incident.retroArchAlternate() != null) {
                                        val game = copies.keys.firstOrNull() ?: knownGame
                                        if (game != null) {
                                            val gamePlayer = foldcade.plugins.player(RetroArchPlayer.ID_PREFIX + game.platformId) as? RetroArchPlayer ?: player
                                            if (foldcade.saveProbes.recaptureAlternate(gamePlayer, game, incident)) foldcade.saveIncidentCopies.keep(game, gamePlayer)
                                        }
                                    }
                                    // Keep a durable copy before binding, then mark its hash once binding succeeds.
                                    copies.map { (game, spots) ->
                                        val observed = foldcade.saveIncidentCopies.stage(game, player, spots, incident, mark = false)
                                        foldcade.saveIncidentCopies.keep(game, player)
                                        Triple(game, spots, observed)
                                    }
                                } ?: return@withLock
                                // Fence every game before the new binding can become visible, including after process death.
                                if (!scopedRetroArch) withContext(Dispatchers.IO) { foldcade.saveProtection.rebound(player.saveFolderId()) }
                                if (rememberSaveFolder(folder, player)) withContext(Dispatchers.IO) {
                                    preserved.forEach { (game, spots, observed) ->
                                        foldcade.playerSaves.noteHandedOver(game.backendId, game, player, spots, observed)
                                        if (observed.slots.isNotEmpty()) foldcade.saveProtection.handled(player.saveFolderId(), game)
                                        foldcade.refreshSaveReceipt(game, player, spots)
                                    }
                                    foldcade.saveProtection.incidents().filter {
                                        it.playerKey == incident.playerKey && it.kind != app.foldcade.language.IncidentKind.MaybeNewSave &&
                                            (it.id == incident.id || incident.gameIds.isEmpty() && it.gameIds.isEmpty())
                                    }
                                        .forEach { foldcade.saveProtection.put(it.copy(repair = app.foldcade.language.RepairState.Done, recoveryRequired = false)) }
                                }
                            }
                            foldcade.refreshSaveProtection(player)
                            // The finished page reads offline or not as of now: offline it only closes.
                            foldcade.shell.updateSaveFix(incident.id) { it.copy(offline = !foldcade.hasValidatedNetwork()) }
                            // What the new folder says now, so the card can name the player's own setup as what is next.
                            foldcade.refreshPlayerNotes(player)
                        } catch (cancelled: CancellationException) { throw cancelled
                        } catch (_: Exception) { foldcade.shell.noteSaveFix(Copy.saveNotPlacedBody) }
                    } else pickedSaveFolder(uri, player, ask = false)?.let { folder ->
                        if (foldcade.saveFlow.withLock { rememberSaveFolder(folder, player) } && player != null) {
                            // Its Saves and Setup rows at once, before the slower read of every folder.
                            foldcade.refreshPlayerNotes(player)
                        }
                    }
                }
            }
            // The picked folder's own rows first, so its page shows them at once; then the search for the rest.
            foldcade.refreshSaveFolderNotes()
            foldcade.refreshFoundSaveFolders()
        }
    }

    private val homeRole = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val held = getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)
        foldcade.shell.setHomeRoleHeld(held)
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {
            launchCompanionIfNeeded()
        }

        override fun onDisplayRemoved(displayId: Int) {
            foldcade.companionLaunch.displayRemoved(displayId, foldcade.companionAlive(displayId))
        }

        override fun onDisplayChanged(displayId: Int) = Unit
    }

    // The hero has no controls of its own. Android gives its display input focus after a
    // launcher-icon start or Home on that screen, so its keys drive the picker too.
    override fun pickerIsFocused(): Boolean = foldcadeSurfaceFocused()

    override fun foldcadeSurfaceFocused(): Boolean {
        val panel = displays.panelFor(this, foldcade.store.session.defaultDisplayIsTop) ?: return false
        return foldcade.store.session.takesKeys(panel)
    }

    internal val inputWindow: String = java.util.UUID.randomUUID().toString()

    override fun onInputKey(meaning: app.foldcade.language.Meaning?, key: Int): Boolean = foldcade.shell.inputKey(meaning, inputWindow, key)

    override fun onInputCanceled() { foldcade.shell.cancelDeleteHold(inputWindow) }

    override fun onTypedText(text: String) {
        // The command center on this screen covers the field; its keys are its own.
        val panel = displays.panelFor(this, foldcade.store.session.defaultDisplayIsTop) ?: return
        if (foldcade.store.session.surfaceOn(panel) == Surface.CommandCenter) return
        dispatch(foldcade.shell.typeText(text))
    }

    override fun faceMap(): app.foldcade.language.FaceMap = foldcade.shell.model.faceMap

    override fun onPromptHeld(key: PromptKey, held: Boolean) {
        dispatch(foldcade.shell.setPromptHeld(key, held, inputWindow))
    }

    override fun capturingHold(): Boolean = foldcade.shell.model.deleteHold?.inputWindow == inputWindow

    override fun capturingConfirm(): Boolean = foldcade.shell.model.capturingConfirm

    override fun onMeaningReleased(meaning: app.foldcade.language.Meaning, canceled: Boolean) {
        if (meaning == app.foldcade.language.Meaning.MoveUp || meaning == app.foldcade.language.Meaning.MoveDown) {
            (companionPageInputTarget() as? NoticeScrollActivity)?.releaseNoticeDirection(meaning, canceled)
        }
        dispatch(foldcade.shell.releaseMeaning(meaning, inputWindow, canceled))
    }

    override fun onCalibrateConfirm(key: PromptKey) {
        foldcade.shell.calibrateConfirm(key)
    }

    override fun homeKeys(): HomeKeys = foldcade.shell.homeKeys()

    override fun rowsTakeVerticalKeys(): Boolean = foldcade.shell.model.connectOpen || foldcade.shell.model.savePicker != null || foldcade.shell.model.storage != null

    override fun onMeaning(meaning: app.foldcade.language.Meaning) = onMeaningRepeated(meaning, 0)

    override fun onMeaningRepeated(meaning: app.foldcade.language.Meaning, repeatCount: Int) {
        foldcade.componentUpdates.playerInput()
        if (foldcade.shell.model.folderGuide != null) return
        // The companion's keys drive Themes or Licenses, keeping the parent Settings inactive.
        companionPageInputTarget()?.let { page ->
            page.dispatchPanelMeaning(meaning, repeatCount)
            return
        }
        if (foldcade.shell.swallowsHomeReturnRepeat(repeatCount)) return
        if (meaning == app.foldcade.language.Meaning.Back && repeatCount > 0 && foldcade.shell.stoppedDownload != null) return
        if (commandCenterKey(meaning, repeatCount)) return
        if (app.foldcade.language.topMenuKeyBlocked(meaning, foldcade.shell.homeKeys(), foldcade.store.session.islandsOpen())) return
        // Once the player is opening, the start is handed over: Back no longer cancels it, and does nothing else meanwhile.
        if (meaning == app.foldcade.language.Meaning.Back && launchShown() && foldcade.launchProgress.status?.handedOver == true) return
        if (meaning == app.foldcade.language.Meaning.Back && launchShown()) {
            // Holding Back after returning to the download must never cancel it.
            if (repeatCount > 0) return
            val tile = foldcade.launchProgress.status?.tileId
            if (tile != null && foldcade.shell.returnToDownload(tile)) return
            LaunchTrace.mark("cancelled")
            val stopped = foldcade.launchWork.pendingSubject?.takeIf { foldcade.shell.isDownloading(it) }
            cancelLaunches()
            if (stopped != null) {
                val notice = foldcade.shell.noteDownloadStopped(stopped)
                foldcade.scope.launch(Dispatchers.Main.immediate) {
                    delay(app.foldcade.language.Motion.durationSyncMark.toLong())
                    foldcade.shell.clearDownloadStopped(notice)
                }
            }
            return
        }
        if (app.foldcade.language.cancelsPendingLaunch(
                meaning,
                dialogOpen = foldcade.shell.model.dialog != null,
                conflictOpen = foldcade.shell.model.saveConflict != null,
            )
        ) {
            val stopped = foldcade.launchWork.pendingSubject?.takeIf { foldcade.shell.isDownloading(it) }
            cancelLaunches()
            if (meaning == app.foldcade.language.Meaning.Back && stopped != null) {
                val notice = foldcade.shell.noteDownloadStopped(stopped)
                foldcade.scope.launch(Dispatchers.Main.immediate) {
                    delay(app.foldcade.language.Motion.durationSyncMark.toLong())
                    foldcade.shell.clearDownloadStopped(notice)
                }
                // This B belongs to the transfer; it must not also leave the folder.
                return
            }
        }
        foldcade.music.duckForThemeSound(meaning)
        val panel = displays.panelFor(this, foldcade.store.session.defaultDisplayIsTop) ?: return
        dispatch(foldcade.shell.onMeaning(meaning, inputScreen(panel), repeatCount, inputWindow))
    }

    /** The command center on this screen, or the grid opened from it, takes the key first. Set up saves covers it and keeps its keys. */
    private fun commandCenterKey(meaning: app.foldcade.language.Meaning, repeatCount: Int): Boolean {
        if (foldcade.shell.model.saveSetup != null || foldcade.shell.model.storage != null) return false
        val panel = displays.panelFor(this, foldcade.store.session.defaultDisplayIsTop) ?: return false
        // A page or dialog that moved onto this screen covers the command center and keeps its keys
        // (see FoldcadeApp's browse for displaced pages): B must close a dialog that has no Not now.
        if (foldcade.shell.model.pageOn(panel.screen())) return false
        // A held launch button must not immediately browse away from the new guide.
        if (repeatCount > 0 && meaning == Meaning.Activate &&
            foldcade.store.session.surfaceOn(panel) == Surface.CommandCenter &&
            foldcade.commandCenter.beside(panel)?.recompGuidance != null
        ) return true
        return foldcade.commandCenter.onKey(panel, meaning, foldcade.shell::atRest)
    }

    fun dispatch(effect: Effect?) {
        when (effect) {
            is Effect.Launch -> {
                // A second A/X keeps the original request, including its screen and bloom subject.
                val focused = foldcade.shell.focusedGame()?.id?.let(foldcade.shell::tileOf)
                // A player already opening is not started over by another press, on any tile.
                if (launchShown() && foldcade.launchProgress.status?.handedOver == true) return
                // While a slow save check offers it, A says start now, wherever the cursor is, as the picker names it.
                if (launchShown() && foldcade.launchProgress.status?.offersPlayNow == true) {
                    foldcade.launchProgress.playNow()
                    return
                }
                // A on the game already starting keeps that start.
                if (focused != null && launchShown() && foldcade.launchProgress.status?.tileId == focused) return
                if (focused != null && foldcade.launchWork.pending(focused)) return
                foldcade.clearAppLaunchNote()
                LaunchTrace.begin(foldcade.shell.focusedGame()?.title.orEmpty())
                foldcade.shell.focusedGame()?.takeUnless { it.emptyShelfHint }?.let { game ->
                    // A launch still working keeps its own line: a path that really takes over begins its own.
                    if (!foldcade.launchWork.active) foldcade.launchProgress.begin(foldcade.shell.tileOf(game.id), game.title)
                }
                val started = foldcade.launchWork.press(aim = {
                    val screen = launchScreen
                    val subject = launchSubject
                    val bloom = bloomPress
                    val putBack: () -> Unit = { launchScreen = screen; launchSubject = subject; bloomPress = bloom }
                    // Play on's screen, or in a one-screen layout whose other panel is powered off, the lit one.
                    launchScreen = foldcade.shell.model.playScreen().panel().let { if (effect.elsewhere) it.flip() else it }
                    launchSubject = foldcade.shell.focusedRunningApp()
                    bloomPress = BloomPress(foldcade.shell.focusedGame()?.id, SystemClock.uptimeMillis())
                    putBack
                }) {
                    if (foldcade.shell.model.libraryGrid) launchLibraryGame(effect.index) else launchFocused()
                }
                // A library launch still working kept going: it opens where, and as, its own press asked,
                // and its return ring stays on its own game, not on the tile only pressed since.
                if (!started) return
                if (foldcade.shell.model.panel?.forPlay == true || focused?.let(foldcade.shell::writingGameFiles) == true) return
                // Its save restore, if one is due, may bring the ring to the game. A launch from Find read its game first.
                foldcade.shell.focusedGame()?.id?.let(foldcade.shell::armRestoreReveal)
                // A launch from Find has read its game; the grid is what to come back to.
                foldcade.shell.closeFindAfterLaunch()
            }
            is Effect.ChooseVersion -> changeGameFiles(effect.game, setOf(effect.fileId), play = effect.play)
            is Effect.SetDlc -> changeGameFiles(effect.game, effect.fileIds, enabled = effect.enabled, restoreSkipped = effect.restoreSkipped)
            is Effect.OpenPlatform -> foldcade.openPlatform(effect.index)
            Effect.LeavePlatform -> foldcade.leavePlatform()
            Effect.TryAgain -> foldcade.retryLibrary()
            Effect.AddFolder -> pickLibraryFolder()
            is Effect.PickFolderAgain -> {
                folderPurpose = FolderPurpose.Library
                folderReplacing = effect.uri
                launchFolderPicker(libraryFolderStart(effect.uri)?.let(Uri::parse)) // OpenDocumentTree supplies EXTRA_INITIAL_URI.
            }
            Effect.SyncLibrary -> foldcade.libraryResync.syncNow()
            is Effect.ChoosePlayerSave -> choosePlayerSave(effect.playerId)
            is Effect.SetUpHostedSaves -> (foldcade.plugins.player(effect.playerId) as? HostedSaveFolder)?.let { player ->
                askHostedSaves(player, pending = null)
            }
            is Effect.ShowSaveSync -> showSaveSync(effect.playerId)
            is Effect.ShowPlayerSetup -> showPlayerSetup(effect.playerId)
            is Effect.ChooseFirmwareFolder -> foldcade.plugins.player(effect.playerId)?.let(::openFirmwareFolder)
            is Effect.ShowSaveSetting -> saveSetting(effect.pkg)
            is Effect.ShowThorSetup -> showThorSetup(effect.playerId)
            is Effect.OpenPlayer -> {
                cancelLaunches()
                openPlayerApp(effect.playerId)
            }
            Effect.ShowRetroArchCores -> showRetroArchCores(retry = null)
            is Effect.ShowEdenFolder -> openEdenFolder(false, effect.playerId)
            Effect.Undo, is Effect.ShowHidden, is Effect.DeleteShortcut -> Unit
            // The shell applies Y's tile actions and A on a text field itself and hands back null; these never arrive.
            is Effect.SelectTile, is Effect.Bulk, is Effect.ChooseArt, Effect.MoveTile, is Effect.ShowOnHome, is Effect.ToggleCollection, is Effect.NewCollection, is Effect.RecentOnHome,
            Effect.OpenFolders, is Effect.FolderOnHome,
            is Effect.MoveApp, is Effect.Hide,
            Effect.RenameFolder, Effect.ChooseFolderIcon, Effect.RemoveTile, Effect.Tidy, Effect.GoHome, Effect.EditField,
            is Effect.SortFolder, is Effect.SetGamePlayerChoice, is Effect.SetSystemPlayerChoice, is Effect.SetGameFan,
            -> Unit
            // The model already shows the new value; the plugin's reply replaces it.
            is Effect.SetFan -> foldcade.deviceControl.setFan(effect.tier)
            is Effect.SetStickLights -> foldcade.deviceControl.setLights(effect.mode)
            is Effect.AllowBrightness -> requestBrightness(effect)
            is Effect.SetBottomBrightness -> foldcade.deviceControl.setBottomBrightness(app.foldcade.language.bottomBrightnessLevel(effect.position))
            is Effect.CheckDevice -> foldcade.deviceControl.check()
            is Effect.RemoveDownload -> removeDownload(effect.gameId)
            is Effect.DeleteStorage -> foldcade.storageHub.delete(effect.ids)
            is Effect.RestoreStorage -> foldcade.storageHub.restore(effect.id)
            is Effect.StorageAppInfo -> {
                val panel = displays.panelFor(this, foldcade.store.session.defaultDisplayIsTop)
                foldcade.store.handoffAndroidSetting(panel) { openAndroidSetting(AndroidSetting.AppInfo, effect.packageName) }
            }
            Effect.StorageUsageAccess -> requestUsageAccess()
            is Effect.RestartGame -> askRestart(effect.gameId)
            is Effect.CloseGame -> askCloseGame(effect.gameId)
            is Effect.BuildShaders -> askBuildShaders(effect.gameId)
            is Effect.MoveGame -> moveGame(effect.gameId)
            is Effect.RemovePlaySession -> foldcade.plays.remove(effect.sessionId)
            // The shell lists the day's sessions, and a game's sources, itself.
            is Effect.OpenPlayDay, is Effect.OpenPlayGame -> Unit
            is Effect.MovePlayTime -> if (!foldcade.movePlay(effect.from, effect.to)) foldcade.shell.notePlayNotMoved(effect.from)
            is Effect.UndoPlayMove -> foldcade.undoPlayMove(effect.from, effect.to)
            Effect.OpenAll -> foldcade.shell.openHomeAll()
            is Effect.OpenFolder -> foldcade.shell.openHomeFolder(effect.folderId)
            Effect.ToggleAddNew -> foldcade.shell.applyHomeAddNew(foldcade.shell.model.addNewToHome)
            Effect.EditRommConnection -> {
                if (foldcade.shell.editRommConnection()) beginRommDeviceCode()
            }
            Effect.OpenAddRomm -> {
                foldcade.shell.openAddRomm()
                beginRommDeviceCode()
            }
            Effect.SaveRommToken -> saveRommToken()
            Effect.RetryRommDeviceCode -> beginRommDeviceCode()
            Effect.UseFoundRomm -> foldcade.shell.model.connectFoundOrigin?.let {
                beginRommFromPhone(it)
            }
            is Effect.SetPluginGrant -> foldcade.setPluginGrant(effect.packageName, effect.scope, effect.on)
            is Effect.SetPluginRouting -> foldcade.setPluginRouting(effect.packageName, effect.on)
            is Effect.CheckPluginRelease -> foldcade.apkPluginCatalogs[effect.packageName]?.let { catalog ->
                val pause = foldcade.githubReleaseChecks.pausedUntil.value
                if (!effect.onlyIfStale && catalog.usesGitHubReleaseChecks && pause > System.currentTimeMillis()) {
                    val panel = displays.panelFor(settingsHome(), foldcade.store.session.defaultDisplayIsTop)
                    showAppLaunchNote("GitHub checks resume at ${foldcade.githubPauseTime(pause)}.", opensOn = panel)
                } else if (catalog.verifiedApp == null) catalog.checkRelease(effect.onlyIfStale)
                else foldcade.scope.launch { catalog.automaticCheck(automatic = false, onlyIfStale = effect.onlyIfStale) }
            }
            is Effect.InstallPlugin -> {
                // An update ready notice is the player asking to install now. Without install access the
                // catalog could only say so on a page R1 isn't showing, so A goes to Android's switch at once
                // and the install carries on when Home returns with it allowed.
                val fromNotice = effect.staged && !packageManager.canRequestPackageInstalls() &&
                    !foldcade.deviceControl.canInstall(effect.packageName)
                if (fromNotice) foldcade.installAfterAccess = effect.packageName
                if (fromNotice || foldcade.shell.model.pluginCatalog(effect.packageName).status == app.foldcade.language.PluginCatalogStatus.NeedsPermission &&
                    !packageManager.canRequestPackageInstalls()) {
                    val home = settingsHome()
                    val panel = displays.panelFor(home, foldcade.store.session.defaultDisplayIsTop)
                    foldcade.store.handoffAndroidSetting(panel) {
                        try {
                            home.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
                            true
                        } catch (_: ActivityNotFoundException) { false }
                    }
                } else if (effect.staged) foldcade.componentUpdates.installFromNotice(effect.packageName)
                else foldcade.apkPluginCatalogs[effect.packageName]?.install()
            }
            is Effect.SetRecompAutoUpdate -> foldcade.setRecompAutoUpdate(effect.packageName, effect.on)
            is Effect.SetEmulatorAutoUpdate -> foldcade.setEmulatorAutoUpdate(effect.packageName, effect.on)
            // Only a web page: the catalog names https links, and nothing else is opened from here.
            is Effect.OpenEmulatorLink -> foldcade.shell.model.emulatorApp(effect.packageName)?.linkTarget?.takeIf { it.startsWith("https://") }?.let(::openEmulatorLink)
            is Effect.UninstallApp -> uninstallApp(effect.packageName)
            Effect.OpenArtKey -> foldcade.shell.openArtKey()
            Effect.SaveArtKey -> foldcade.saveArtKey()
            Effect.OpenCheevos -> foldcade.cheevos.open()
            Effect.SaveCheevos -> foldcade.cheevos.save()
            is Effect.CheevosEmulator -> foldcade.cheevos.signInNow(effect.pkg)
            is Effect.ForgetCredentials -> forget(effect.pluginId)
            is Effect.ForgetFolder -> foldcade.forgetFolder(effect.uri)
            is Effect.PairStreamHost -> foldcade.pairMoonlightHost(effect.key, hostScreen())
            is Effect.DialogChoice -> onDialog(effect)
            Effect.RequestHome -> requestHome()
            is Effect.OpenAndroidSetting -> {
                // Wi-Fi can be a translucent Android panel: Home pauses without stopping, so
                // noteCovered alone cannot give its companion the command center.
                val panel = displays.panelFor(this, foldcade.store.session.defaultDisplayIsTop)
                foldcade.store.handoffAndroidSetting(panel) { openAndroidSetting(effect.setting) }
            }
            Effect.OpenAllFilesAccess -> openAllFilesAccess()
            is Effect.OpenWhatsNew -> {
                foldcade.scope.launch {
                    val update = foldcade.componentUpdates.update(effect.packageName)
                    if (update != null) withContext(Dispatchers.Main.immediate) {
                        // From R1 no Settings page is open, and the key came from the grid's screen: a full page
                        // still opens where the layout puts pages, as Settings itself would.
                        val model = foldcade.shell.model
                        openSettingsPage(WhatsNewActivity::class.java, model.settings?.screen ?: model.layout.pageScreen) { putUpdate(it, update) }
                        foldcade.dismissNotice(app.foldcade.language.UpdateCopy.updatedPrefix + effect.packageName, byUser = true)
                    }
                }
            }
            Effect.OpenLicenses -> openSettingsPage(LicensesActivity::class.java)
            Effect.OpenThemes -> openSettingsPage(ThemesActivity::class.java)
            Effect.OpenBackup -> {
                val screen = foldcade.shell.model.backupDialogScreen(hostScreen())
                foldcade.scope.launch {
                    val action = foldcade.setupBackups.undoAction()
                    withContext(Dispatchers.Main.immediate) {
                        foldcade.shell.present(backupDialog(screen, undo = action != null, redo = action == RestoreAction.Redo))
                    }
                }
            }
            Effect.CopyDebugInfo -> copyDebugInfo()
            Effect.DismissButtonLabels -> Unit
            is Effect.OpenNotice -> openNotice(effect.id)
            is Effect.DismissNotice -> foldcade.dismissNotice(effect.id, byUser = true)
            Effect.ClearNotices -> foldcade.clearNotices()
            is Effect.OpenSaves -> {
                if (!openSaves(effect.gameId) && foldcade.launchWork.active) {
                    foldcade.shell.updateStorage { it.copy(message = StorageCopy.inUse) }
                }
            }
            is Effect.LoadSavePicker -> loadSavePicker(effect.target)
            is Effect.SaveCleanupDue -> if (foldcade.shell.model.savePicker?.target == effect.target) runDueSaveCleanup()
            is Effect.OpenSaveFix -> openSaveFix(effect.incidentId)
            is Effect.ChooseRepairSave -> chooseRepairSave(effect.incidentId)
            is Effect.RetrySaveRepair -> retrySaveRepair(effect.incidentId)
            is Effect.PickFixFolder -> pickFixFolder(effect.incidentId)
            is Effect.FinishSaveFix -> finishSaveFix(effect.incidentId, effect.openSaves, effect.setUp, effect.play)
            Effect.CancelSaveFix -> { foldcade.hostedAsk = null; cancelLaunches() }
            is Effect.ShowSaveCheck -> showSaveCheck(effect.playerId)
            is Effect.ConfirmSaveLocation -> foldcade.saveProtection.incidents().firstOrNull { it.id == effect.incidentId }?.let {
                foldcade.shell.showDialog(app.foldcade.language.saveFolderFineDialog(it, foldcade.shell.model.layout.gridScreen))
            }
            is Effect.FixSavePicker -> dispatch(foldcade.shell.savePickerFix(effect.target))
            is Effect.SyncSavePicker -> changeServerSave(effect.target, null)
            is Effect.ResumeStorageSaveSync -> changeServerSave(effect.target, null, resumeStorageSync = true)
            is Effect.UseSavePlayer -> useSavePlayer(effect.target, effect.choice)
            is Effect.PlayPickedSave -> changeServerSave(effect.target, effect.saveId)
            is Effect.CopyPickedSave -> changeServerSave(effect.target, effect.saveId, effect.destination)
            is Effect.DeletePickedSave -> deletePickedSave(effect.target, effect.saveId)
            is Effect.CleanUpSaves -> foldcade.savePickerRequest?.takeIf { it.target == effect.target }?.let { request ->
                // This run is the one the player previewed: its reload, even after a part-way stop, runs nothing more.
                foldcade.saveCleanupOpenings.settle(effect.target)
                foldcade.store.setSaveCleanupKeep(cleanupKey(request.owner), effect.keep)
                runSaveCleanup(effect.target, app.foldcade.language.SaveCleanupPlan(effect.keep, effect.saveIds, auto = false))
            }
            is Effect.SetSaveCleanup -> foldcade.savePickerRequest?.takeIf { it.target == effect.target }?.let { request ->
                // A rule turned on or changed here with nothing to remove first runs at the next opening, never on a reload of this one.
                foldcade.saveCleanupOpenings.settle(effect.target)
                foldcade.store.setSaveCleanupKeep(cleanupKey(request.owner), effect.keep)
                android.util.Log.i("Foldcade", "Save cleanup for ${request.owner.label}: ${effect.keep?.let { "keep the newest $it" } ?: "off"}")
            }
            // Too late: the window closed and RomM is being asked. Say so rather than "Kept".
            is Effect.UndoPickedSaveDelete -> foldcade.pendingSaveDeletes.remove(effect.target to effect.saveId)?.cancel()
                ?: foldcade.shell.updateSavePicker(effect.target) { it.copy(message = app.foldcade.language.SavePickerCopy.undoTooLate) }
            is Effect.ResolveSaveConflict -> resolveSaveConflict(effect)
            null -> Unit
        }
    }

    /** "Foldcade play history 2026-10-31.zip", in the device's own calendar. */
    private fun playHistoryFileName(): String = "Foldcade play history ${java.time.LocalDate.now()}.zip"

    /** Android's file picker, or a word when this device has none. */
    private fun startPicker(otherwise: String, backup: Boolean = false, launch: () -> Unit) {
        try {
            launch()
        } catch (missing: android.content.ActivityNotFoundException) {
            Log.w("FoldcadePlay", "No document picker", missing)
            foldcade.shell.present(if (backup) backupDone(otherwise, foldcade.shell.model.backupDialogScreen(hostScreen())) else playHistoryDone(otherwise, foldcade.shell.model.backupDialogScreen(hostScreen())))
        }
    }

    /** Writes the whole play history to [uri], off the main thread, then says how it went. */
    private fun exportPlayHistory(uri: Uri) {
        val screen = foldcade.shell.model.backupDialogScreen(hostScreen())
        foldcade.scope.launch {
            val message = try {
                val out = contentResolver.openOutputStream(uri, "wt") ?: throw java.io.IOException("no stream for $uri")
                out.use { foldcade.plays.export(it) }
                exportResult(uri)
            } catch (cancelled: kotlin.coroutines.cancellation.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w("FoldcadePlay", "Play history not exported", failure)
                PlayCopy.notSaved
            }
            withContext(Dispatchers.Main.immediate) { foldcade.shell.present(playHistoryDone(message, screen)) }
        }
    }

    /** Reads [uri] off the main thread and adds it to the play history on it, then says what it added. */
    private fun importPlayHistory(uri: Uri) {
        val screen = foldcade.shell.model.backupDialogScreen(hostScreen())
        foldcade.scope.launch {
            var refusal = PlayCopy.unreadable
            val read = try {
                val input = contentResolver.openInputStream(uri) ?: throw java.io.IOException("no stream for $uri")
                input.use { app.foldcade.host.play.PlayArchive.read(it) }.also { foldcade.plays.art.adopt(it.art) }
            } catch (cancelled: kotlin.coroutines.cancellation.CancellationException) {
                throw cancelled
            } catch (refused: app.foldcade.host.play.PlayArchiveException) {
                Log.w("FoldcadePlay", "Not a play history", refused)
                refusal = PlayCopy.notHistory
                null
            } catch (failure: Exception) {
                Log.w("FoldcadePlay", "Play history not imported", failure)
                null
            }
            withContext(Dispatchers.Main.immediate) {
                val message = read?.let { foldcade.plays.merge(it) }?.let { merged ->
                    when {
                        merged.sessions > 0 -> PlayCopy.imported(merged.sessions)
                        merged.changes > 0 -> PlayCopy.updated
                        else -> PlayCopy.nothingNew
                    }
                } ?: refusal
                foldcade.shell.present(playHistoryDone(message, screen))
            }
        }
    }

    private fun exportSetup(uri: Uri) {
        val screen = foldcade.shell.model.backupDialogScreen(hostScreen())
        foldcade.scope.launch {
            val message = try {
                foldcade.backupWork.withLock {
                    val work = foldcade.setupBackups.workspace("export")
                    try {
                        val snapshot = foldcade.setupSnapshot(work)
                        val output = contentResolver.openOutputStream(uri, "wt") ?: throw java.io.IOException("No output")
                        BackupCopy.saved(output.use { SetupArchive.write(it, snapshot) }.skippedThemes, exportResult(uri))
                    } finally { work.deleteRecursively() }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                Log.w("FoldcadeBackup", "Backup not saved", failure)
                BackupCopy.notSaved
            }
            withContext(Dispatchers.Main.immediate) { foldcade.shell.present(backupDone(message, screen)) }
        }
    }

    private fun readSetup(action: RestoreAction = RestoreAction.Restore, open: () -> java.io.InputStream) {
        val screen = foldcade.shell.model.backupDialogScreen(hostScreen())
        foldcade.scope.launch {
            var refusal = BackupCopy.unreadable
            val backup = try {
                foldcade.backupWork.withLock { open().use(foldcade.setupBackups::read) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: SetupArchiveException) {
                refusal = when (failure.reason) {
                    BackupRefusal.Foreign -> BackupCopy.foreign
                    BackupRefusal.Newer -> BackupCopy.newer
                    BackupRefusal.Unreadable -> BackupCopy.unreadable
                }
                null
            } catch (failure: Exception) {
                Log.w("FoldcadeBackup", "Backup not read", failure)
                null
            }
            withContext(Dispatchers.Main.immediate) {
                val previous = foldcade.pendingSetupRestore
                foldcade.scope.launch { foldcade.setupBackups.discard(previous) }
                foldcade.pendingSetupRestore = backup
                foldcade.pendingSetupAction = action
                val dialog = if (backup == null) backupDone(refusal, screen) else {
                    val available = foldcade.shell.catalogNow().filterIsInstance<HomeItem>().mapTo(mutableSetOf()) { it.id }
                    val model = foldcade.shell.model
                    val (date, detail) = backupPreview(backup, available, foldcade.store.rommOrigin(), model.themeIds.zip(model.themes).toMap())
                    restoreDialog(date, detail, screen, action)
                }
                foldcade.shell.present(dialog)
            }
        }
    }

    private fun restoreSetup(backup: SetupBackup, action: RestoreAction) {
        val screen = foldcade.shell.model.backupDialogScreen(hostScreen())
        foldcade.scope.launch {
            try {
                foldcade.backupWork.withLock {
                    val work = foldcade.setupBackups.workspace("before")
                    try {
                        foldcade.saveFlow.withLock { foldcade.setupBackups.stage(backup, foldcade.setupSnapshot(work, includeThemes = false), action) }
                    } finally { work.deleteRecursively(); foldcade.setupBackups.discard(backup) }
                }
                withContext(Dispatchers.Main.immediate) { foldcade.restart(this@FoldcadeHomeActivity) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                Log.w("FoldcadeBackup", "Restore not staged", failure)
                withContext(Dispatchers.Main.immediate) { foldcade.shell.present(backupDone(BackupCopy.restoreFailed, screen)) }
            }
        }
    }

    private fun showRestoredSetup() {
        if (foldcade.restoreNoticeShown || !foldcade.setupBackups.hasNotice()) return
        foldcade.restoreNoticeShown = true
        val screen = foldcade.shell.model.backupDialogScreen(hostScreen())
        foldcade.scope.launch {
            if (foldcade.setupBackups.failed.isFile || foldcade.setupBackups.failurePending) {
                withContext(Dispatchers.Main.immediate) {
                    snapshotFlow { foldcade.shell.model.dialog == null }.first { it }
                    foldcade.shell.present(backupDone(BackupCopy.restoreUnfinished, screen).copy(subject = "restore-failed"))
                }
                return@launch
            }
            foldcade.awaitPlugins()
            val todo = foldcade.setupBackups.result.readLines()
            val signedIn = readRommRecovery(foldcade.store.restoreCredentials(foldcade.credentials), foldcade.store.rommOrigin()).backends.isNotEmpty()
            val lines = buildList {
                if ("romm" in todo && !signedIn) add(BackupCopy.signIn)
                todo.firstOrNull { it.startsWith("folders:") }?.let { add(BackupCopy.folders(it.removePrefix("folders:"))) }
                todo.firstOrNull { it.startsWith("saves:") }?.let { row ->
                    val players = foldcade.plugins.playerIds().mapNotNull(foldcade.plugins::player)
                    val names = row.removePrefix("saves:").split(", ").mapNotNull { id -> players.firstOrNull { it.id == id || it.saveFolderId() == id }?.displayName }.distinct()
                    if (names.isNotEmpty()) add(BackupCopy.saves(names.joinToString(", ")))
                }
                if ("computers" in todo && storedComputersNeedPairing(foldcade.store, runCatching { GameStreamIdentity.existing()?.fingerprint }.getOrNull())) add(BackupCopy.pair)
                if ("cores" in todo) add(BackupCopy.cores)
                BackupCopy.eden("eden" in todo, "eden-duo" in todo)?.let { add(it) }
            }
            // The before-copy offers Redo only once an Undo was what ran.
            val undone = foldcade.setupBackups.undoAction() == RestoreAction.Redo
            withContext(Dispatchers.Main.immediate) {
                snapshotFlow { foldcade.shell.model.dialog == null }.first { it }
                foldcade.shell.present(backupDone(lines.joinToString("\n"), screen, restored = true,
                    library = todo.any { it.startsWith("folders:") }, undone = undone).copy(subject = "restored"))
            }
        }
    }

    /** One line a player can paste into a bug report: Foldcade's build, Android's, and the device's. */
    private fun copyDebugInfo() {
        val line = AboutCopy.debugLine(
            version = foldcade.shell.model.appVersion,
            android = Build.VERSION.RELEASE,
            device = AboutCopy.device(Build.MANUFACTURER, Build.MODEL),
            build = Build.DISPLAY,
        )
        getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(AboutCopy.version, line))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("edenRestartPackage", edenRestartPackage)
        outState.putString(
            STATE_FOLDER_PICKER,
            FolderPickerState(folderPurpose, pendingLaunch, settingsPlayerId, folderGuide, folderReplacing, besideFixPickerId).encode(),
        )
        foldcade.shell.model.saveSetup?.let { outState.putString(STATE_SAVE_SETUP, it.focus.orEmpty()) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        edenRestartPackage = savedInstanceState?.getString("edenRestartPackage")
        decodeFolderPickerState(savedInstanceState?.getString(STATE_FOLDER_PICKER)).let { restored ->
            folderPurpose = restored.purpose
            pendingLaunch = restored.pendingLaunch
            settingsPlayerId = restored.settingsPlayerId
            folderGuide = restored.guide
            folderReplacing = restored.replacing
            besideFixPickerId = restored.besideFixId
        }
        foldcade.homeCreated(this)
        // Either Home can supply the process-wide pass, even if it never reaches onResume.
        foldcade.startSaveRecovery { resumeLostReturn() }
        folderGuide?.let(foldcade.shell::showFolderGuide)
        // The process may have died behind Android's picker or an emulator. A live one still has the page.
        savedInstanceState?.getString(STATE_SAVE_SETUP)?.let { focus ->
            foldcade.shell.restoreSaveSetup(focus.ifEmpty { null }, hostScreen())
        }
        // Secondary Home may be created behind a running emulator. A Home intent
        // must count as leaving it paused only when this activity actually resumes.
        if (launchesCompanion) acceptHome(intent)
        else initialHomeRecallPending = savedInstanceState == null && isAndroidHomeRecall(intent.action, intent.categories ?: emptySet())
        acceptShelf(intent)
        acceptFolderLibrary(intent)
        val roleManager = getSystemService(RoleManager::class.java)
        val held = roleManager.isRoleHeld(RoleManager.ROLE_HOME)
        foldcade.shell.setHomeRoleHeld(held)
        if (launchesCompanion) showRestoredSetup()
        foldcade.onSaveConflicts = { refreshSaveConflict() }
        foldcade.onNetworkBack = { foldcade.shell.model.savePicker?.takeIf { it.error }?.let { retrySavePicker(it.target) } }
        applyDialogPreview(intent)
        applySaveConflictPreview(intent)
        applySavesPreview(intent)
        applyShelfPreview(intent)
        applySettingsPreview(intent)
        applyCheevosPreview(intent)
        applyStoragePreview(intent)
        applyIslandPreview(intent)
        if (launchesCompanion) {
            val manager = getSystemService(DisplayManager::class.java)
            manager.registerDisplayListener(displayListener, null)
            launchCompanionIfNeeded()
        }
        getSystemService(DisplayManager::class.java).registerDisplayListener(backdropDisplayListener, null)
        getSystemService(InputManager::class.java).registerInputDeviceListener(inputDevices, null)
        refreshFacePrompt()
        val root = FrameLayout(this)
        val panel = ComposeView(this).apply {
            id = android.R.id.content
            // Both containers belong to this activity; moving windows must preserve panel state.
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnLifecycleDestroyed(lifecycle))
            setContent { PanelHost(activity = this@FoldcadeHomeActivity, displays = displays) }
            addOnAttachStateChangeListener(
                object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(view: View) {
                        panelWindows++
                    }

                    override fun onViewDetachedFromWindow(view: View) = Unit
                },
            )
        }
        root.addView(panel, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        setContentView(root)
        // What shows before the first frame and while the window moves is the theme's, not black.
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(themeBackgroundArgb()))
        if (presentationRecoveryWorks(Build.VERSION.SDK_INT)) recoveryWindow = PanelRecoveryWindow(this, root, panel)
        hideSystemBars()
    }

    /** The chosen theme's background, for windows drawn before Compose is. */
    internal fun themeBackgroundArgb(): Int =
        foldcade.paintFor(foldcade.shell.model.themeIndex).theme.background.toArgb()

    private fun companionPageInputTarget(): PanelKeyActivity? {
        val panel = displays.panelFor(this, foldcade.store.session.defaultDisplayIsTop) ?: return null
        if (foldcade.store.session.pageKeyTarget(panel) == null) return null
        return foldcade.settingsPageActivity?.takeIf {
            it.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
        }
    }

    override fun dispatchGenericMotionEvent(event: android.view.MotionEvent): Boolean {
        if (event.isFromSource(android.view.InputDevice.SOURCE_JOYSTICK)) {
            val target = companionPageInputTarget() as? NoticeScrollActivity
            if (target?.dispatchNoticeStick(event) == true) {
                foldcade.componentUpdates.playerInput()
                return true
            }
        }
        return super.dispatchGenericMotionEvent(event)
    }

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) foldcade.componentUpdates.playerInput()
        return super.dispatchTouchEvent(event)
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        foldcade.componentUpdates.playerInput()
        return super.dispatchKeyEvent(event)
    }

    override fun onResume() {
        foldcade.launchProgress.homeResumed(System.identityHashCode(this))
        perfMark("resume ${javaClass.simpleName}")
        super.onResume()
        foldcade.storageHub.refreshCapacity()
        foldcade.storageHub.refresh()
        val reopened = reopenedFromIntent
        reopenedFromIntent = false
        if (initialHomeRecallPending) {
            initialHomeRecallPending = false
            acceptHome(intent)
        }
        // onPause marked this window unfocused. A pause that kept focus, as Home or a new
        // intent to this screen does, brings no focus change to mark it focused again,
        // and a hold to delete would wait for one.
        foldcade.shell.inputFocus(inputWindow, hasWindowFocus())
        if (restartReplacedPlayer()) return
        // A core installed in RetroArch counts for the order of players. Its launch reads them again anyway.
        foldcade.refreshRetroArchCoresOnReturn()
        // A player may have been pointed at the folder Foldcade hosts for its saves while Home was away.
        foldcade.refreshHostedFolders()
        foldcade.shell.setAllFilesGranted(AllFilesAccess(this).granted())
        foldcade.shell.setAllFilesPage(false)
        grantedFiles = null
        // In front again here, so Android's install confirmation on this screen has gone, answered or not.
        displays.panelFor(this, foldcade.store.session.defaultDisplayIsTop)?.screen()?.let { screen ->
            foldcade.apkPluginCatalogs.values.forEach { it.closeAsk(screen) }
            if (foldcade.shell.model.uninstallAsk?.screen == screen) foldcade.shell.setUninstallAsk(null)
        }
        // Android's install-unknown-apps page may have been answered, or a plugin installed meanwhile.
        foldcade.apkPluginCatalogs.values.forEach { it.reassess() }
        // Back from Android's install switch, asked for by an update ready notice: allowed, that install goes on.
        foldcade.installAfterAccess?.let { packageName ->
            foldcade.installAfterAccess = null
            if (packageManager.canRequestPackageInstalls()) foldcade.componentUpdates.installFromNotice(packageName)
        }
        // Android's all-files page may have been answered, or a card put in: look for ROM folders again.
        foldcade.refreshRomRoots()
        foldcade.refreshEdenSetting()
        foldcade.shell.refreshPlayerSaves()
        val displayId = display?.displayId
        val pending = libraryReturn
        val leftPlayer = foldcade.externalPlay.packageName
        val leftAndroidGame = foldcade.externalPlay.gameId?.startsWith("android:") == true
        // An Android game has no saves to read back: its return is not a game return for them.
        val returned = displayId != null && foldcade.externalPlay.endIfDisplayHome(foldcade.plays, displayId) && !leftAndroidGame
        // A companion resume (lid, Move) can have consumed the pause while the game was still open.
        foldcade.refreshSavesOnReturn(returnedFromGame = returned)
        // A cleanup that waited for a game to close goes now, on the Saves page still open.
        runDueSaveCleanup()
        // A player opened for its setup is read first, on its own: its games' labels wait for that read.
        foldcade.checkAwaitedPlayers()
        val homeRecalled = foldcade.homeRecalledOn == displayId
        val leftRun = foldcade.runningGames.forPackage(leftPlayer)
        val quitAtOnce = leftRun != null && quitRightAfterStart(leftRun.startedAtMillis, System.currentTimeMillis())
        if (leftPlayer != null && forgetsRunOnReturn(
                returned = returned,
                homeRecalledOnThisDisplay = homeRecalled,
                holdsHomeRole = getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME),
                replacesInPlayer = leftRun?.replacesInPlayer == true,
                reopenedFromIntent = reopened,
                hasActivityGrant = leftRun?.activityGrant != null,
                quitRightAfterStart = quitAtOnce,
            )
        ) {
            // No Resume either way. A quick return keeps the replacement guard, as Close does: the player's menu
            // may still be open, or, outside the Home role, Recents brought Foldcade over a game that started less
            // than a minute ago. The next start then replaces that task instead of opening a second one beside it.
            if (quitAtOnce) foldcade.runningGames.noteHolding(leftPlayer, closed = true)
            else foldcade.runningGames.forget(leftPlayer)
        }
        forgetClosedGameActivities(leftRun.takeIf { returned })
        foldcade.refreshStorageAfterPlayerReturn()
        if (!homeRecalled) {
            val leftApp = displays.panelFor(this, foldcade.store.session.defaultDisplayIsTop)
                ?.let { foldcade.store.session.externalOn(it)?.id }
            if (leftApp?.startsWith("android:") == true) foldcade.runningGames.forgetCompanion(leftApp.removePrefix("android:"))
        }
        if (homeRecalled) foldcade.homeRecalledOn = null
        if (returned) foldcade.suppressSaveConflict = false
        var readBack: Job? = null
        if (returned && pending != null) {
            libraryReturn = null
            readBack = reconcile(pending)
            // Chained, so the field covers every return still reopening, on either screen.
            val earlier = foldcade.conflictReopen
            foldcade.conflictReopen = foldcade.scope.launch {
                earlier?.join()
                try {
                    foldcade.plugins.reopenDeferredSaveConflicts()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    Unit
                }
                withContext(Dispatchers.Main.immediate) { refreshSaveConflict() }
            }
        } else {
            if (foldcade.startupRecoveryDone && libraryReturn == null && foldcade.externalPlay.sessionId == null) {
                foldcade.scope.launch {
                    foldcade.awaitPlugins()
                    resumeLostReturn()
                }
            }
            if (!foldcade.suppressSaveConflict) refreshSaveConflict()
        }
        // After its saves are read back, if they sync: Banana Native may still build the game's shaders as it plays.
        if (returned && leftRun != null) checkBananaShaders(leftRun, readBack)
        foldcade.resumeSaveRepairs()
        // Back in front where the game opened: its art leaves both screens, including one a
        // presentation covered, which never stopped.
        displays.panelFor(this, foldcade.store.session.defaultDisplayIsTop)?.let { panel ->
            if (foldcade.launchBlooms.current?.gamePanels?.contains(panel) == true) foldcade.launchBlooms.retire()
        }
        // Foldcade in front on this panel means the game there has left. A launcher-icon
        // start is not a Home recall, so without this a Foldcade that is not the default
        // Home keeps the panel for the game and ignores every key.
        var reclaimedPanel = false
        displays.panelFor(this, foldcade.store.session.defaultDisplayIsTop)?.let { panel ->
            reclaimedPanel = foldcade.store.session.surfaceOn(panel) == null
            val returnedId = foldcade.store.session.externalOn(panel)?.id
            // Browsing the grid beside the game: a game that quits by itself leaves the cursor where the user has it.
            val browsing = foldcade.store.session.browsing != null
            foldcade.store.update { it.foldcadeResumed(panel) }
            if (returned || (reclaimedPanel && foldcade.store.session.externalOn(panel) == null)) {
                if (browsing) foldcade.shell.forgetGameLaunch() else foldcade.shell.noteHomeReturned(returnedId)
            }
        }
        resumed = true
        // Primary Home coming forward reclaims the launcher, including a fresh icon start.
        // A secondary Home can resume behind an emulator and cannot arm recovery by itself.
        if (launchesCompanion) foldcade.requestPanelRecovery(reclaim = reclaimedPanel)
        refreshShellVisible()
        if (launchesCompanion) launchCompanionIfNeeded()
        foldcade.reloadInstalledApps()
        refreshFacePrompt()
        displays.panelFor(this, foldcade.store.session.defaultDisplayIsTop)?.let(foldcade.music::onHomeResume)
        foldcade.refreshMoonlightShelf()
        foldcade.refreshDroidDeckShelf()
        foldcade.refreshFolderQuietly()
        foldcade.refreshBrightness()
        foldcade.brightness.refreshOther()
        foldcade.refreshNoticeAccess()
        // No game left open ends any game's fan override, and the dark panel goes dark again.
        foldcade.deviceControl.onHomeResumed()
        // A build started in Banana Native may have finished: its game drops Y's Shaders row.
        foldcade.refreshBananaShaders()
        // A game whose offer waited, for a save conflict, a busy screen or the game still open, may make it now. It waits
        // for any save read-back, so a return's own check, which stores what it learned first, offers again after.
        offerBananaShaders()
        foldcade.refreshGameNativeShelf(force = leftPlayer in app.foldcade.plugins.gamenative.GameNativePlayer.PACKAGES)
        reconcileUsage(foldcade.checkDeviceApps())
    }

    override fun onPostResume() {
        super.onPostResume()
        foldcade.refreshSaveBridge()
    }

    override fun onStop() {
        LaunchTrace.mark("home onStop " + this::class.java.simpleName)
        super.onStop()
        // Whatever covers this screen now, a game or not, its launch art has nowhere left to show.
        displays.panelFor(this, foldcade.store.session.defaultDisplayIsTop)?.let(foldcade.launchBlooms::covered)
        // A Home created behind another app must not keep that old recall until the app quits.
        initialHomeRecallPending = false
        noteCovered()
    }

    /**
     * Another app now covers this screen while Foldcade thought it was showing.
     * It might come from Recents, another launcher, or a notification. The session
     * marks this screen taken, so the other screen shows the grid instead of a hero
     * for a grid nobody can see. Foldcade's own launches mark their screen first,
     * and coming back to the front clears it ([Session.foldcadeResumed]).
     */
    private fun noteCovered() {
        if (isChangingConfigurations || isFinishing) return
        // Sleep stops the activity too. That is not another app.
        if (display?.state != Display.STATE_ON) return
        val panel = displays.panelFor(this, foldcade.store.session.defaultDisplayIsTop) ?: return
        if (foldcade.store.session.surfaceOn(panel) == null) return
        foldcade.store.place(panel, ExternalApp(OTHER_APP_ID))
    }

    override fun onPause() {
        LaunchTrace.mark("home onPause " + this::class.java.simpleName)
        foldcade.launchProgress.homePaused(System.identityHashCode(this))
        foldcade.noteHomePaused()
        foldcade.shell.inputFocus(inputWindow, false)
        resumed = false
        refreshShellVisible()
        displays.panelFor(this, foldcade.store.session.defaultDisplayIsTop)?.let(foldcade.music::onHomePause)
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        foldcade.shell.inputFocus(inputWindow, hasFocus)
        if (!hasFocus) {
            (companionPageInputTarget() as? NoticeScrollActivity)?.stopNoticeInput()
        }
        if (hasFocus) {
            hideSystemBars()
            app.foldcade.ui.noteWindowFocus()
        }
    }

    /** True while this screen is Android's focused display. Each screen's window has focus of its own. */
    private var topResumed by mutableStateOf(false)

    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        topResumed = isTopResumedActivity
    }

    /**
     * Android raises the keyboard only on the focused display. The keys usually come from
     * the other screen, so this one starts itself again there, which moves focus to it.
     * Android pauses and resumes it around the new intent; resuming only refreshes state.
     * This returns once it has focus.
     */
    suspend fun takeKeyboardFocus() {
        val displayId = display?.displayId ?: return
        if (!topResumed) {
            val options = ActivityOptions.makeBasic().apply { launchDisplayId = displayId }
            startActivity(Intent(this, this::class.java), options.toBundle())
        }
        withTimeoutOrNull(KEYBOARD_FOCUS_WAIT_MS) { snapshotFlow { topResumed }.first { it } }
        recoveryWindow?.takeKeyboardFocus()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!resumed) reopenedFromIntent = true
        initialHomeRecallPending = false
        setIntent(intent)
        acceptHome(intent)
        acceptShelf(intent)
        acceptFolderLibrary(intent)
        applyDialogPreview(intent)
        applySaveConflictPreview(intent)
        applySavesPreview(intent)
        applyShelfPreview(intent)
        applySettingsPreview(intent)
        applyCheevosPreview(intent)
        applyStoragePreview(intent)
        // Home relaunches this activity before a debug capture intent arrives.
        applyIslandPreview(intent, replace = true)
    }

    private fun applyStoragePreview(intent: Intent) {
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        val tab = intent.getStringExtra("foldcade.storage") ?: return
        StorageTab.entries.firstOrNull { it.name.equals(tab, ignoreCase = true) }?.let(foldcade.shell::openStoragePage)
    }

    private fun applyDialogPreview(intent: Intent) {
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        val kind = intent.getStringExtra(EXTRA_DIALOG) ?: return
        // Without an index the dialog opens where it would for real.
        val index = intent.getIntExtra(EXTRA_DIALOG_INDEX, -1)
        val screen = if (intent.getStringExtra(EXTRA_DIALOG_SCREEN) == "top") {
            HostScreen.Top
        } else {
            HostScreen.Bottom
        }
        foldcade.shell.showPreviewDialog(kind, index, screen)
    }

    /** Debug builds: `--ei foldcade.shelfPreview 16` fills Settings' shelves with stand-ins, 0 clears them. */
    private fun applyShelfPreview(intent: Intent) {
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        if (!intent.hasExtra(EXTRA_SHELF_PREVIEW)) return
        foldcade.shell.previewShelf(intent.getIntExtra(EXTRA_SHELF_PREVIEW, 0))
    }

    /**
     * Debug builds: `--es foldcade.settings plugins` opens Settings at a category, by its title or
     * name, and `plugins/<package>` at that plugin's page, so a device check needs no key path.
     */
    private fun applySettingsPreview(intent: Intent) {
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        val target = intent.getStringExtra(EXTRA_SETTINGS_PREVIEW) ?: return
        foldcade.shell.previewSettings(target.substringBefore('/'), target.substringAfter('/', "").ifEmpty { null })?.let(::dispatch)
    }

    /**
     * Debug builds: `--es foldcade.cheevosQa signIn` signs in to RetroAchievements as Foldcade Thor's fake
     * QA account without asking RetroAchievements, so sign-out can be checked with no real account.
     */
    private fun applyCheevosPreview(intent: Intent) {
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        if (intent.getStringExtra("foldcade.cheevosQa") == "signIn") foldcade.cheevos.debugSignIn()
    }

    /** Debug builds: `--es foldcade.saves lib:romm:2` opens that game's **Y › Saves** page, so a device check needs no key path. */
    private fun applySavesPreview(intent: Intent) {
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        val gameId = intent.getStringExtra("foldcade.saves") ?: return
        foldcade.scope.launch {
            foldcade.awaitPlugins()
            withContext(Dispatchers.Main.immediate) { if (!isDestroyed && !isFinishing) openSaves(gameId) }
        }
    }

    private fun applySaveConflictPreview(intent: Intent) {
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        if (intent.getStringExtra(EXTRA_SAVE_CONFLICT) == null) return
        foldcade.shell.showSaveConflictPreview()
    }

    override fun onDestroy() {
        bridgeResult?.complete(null)
        usageReconcile.cancel()
        // A download still running on this instance would finish on a dead
        // activity and, if the start threw, send both screens home.
        cancelLaunchIfOwned(foldcade.launchWork, ownedLaunch)
        recoveryWindow?.close()
        foldcade.homeDestroyed(this)
        val manager = getSystemService(DisplayManager::class.java)
        manager.unregisterDisplayListener(backdropDisplayListener)
        if (launchesCompanion) manager.unregisterDisplayListener(displayListener)
        getSystemService(InputManager::class.java).unregisterInputDeviceListener(inputDevices)
        super.onDestroy()
    }

    private val inputDevices = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = refreshFacePrompt()
        override fun onInputDeviceRemoved(deviceId: Int) = refreshFacePrompt()
        override fun onInputDeviceChanged(deviceId: Int) = refreshFacePrompt()
    }

    private fun refreshFacePrompt() {
        foldcade.shell.applyFacePrompt(
            style = interpretThorStyle(readThorControllerStyle()),
            deviceKey = inputDeviceKey(this),
            firstSession = foldcade.buttonPromptFirstSession,
        )
    }

    /** Readable Thor style, or null when the setting is missing, blank, or blocked. */
    private fun readThorControllerStyle(): String? {
        val resolver = contentResolver
        val keys = listOf(
            "controller_style",
            "thor_controller_style",
            "gamepad_style",
            "ayn_controller_style",
        )
        for (key in keys) {
            val value = readSystemOrGlobal(resolver, key) ?: continue
            if (value.isNotBlank()) return value
        }
        return null
    }

    /**
     * The command center's dim, as this window's own brightness. On the Thor that
     * moves this panel's backlight and no other. Not dimmed hands the panel back
     * to its own level, with nothing to remember or restore. [dark], the screen a
     * one-screen layout leaves black, goes to the lowest backlight there is.
     * Where the other panel follows the default display's backlight (LineageOS),
     * the default display keeps its level: dimming it would dim the game beside it.
     */
    fun applyCommandCenterDim(dimmed: Boolean, dark: Boolean = false) {
        val leadsOtherPanel = display?.displayId == Display.DEFAULT_DISPLAY && foldcade.brightness.panelsShareBacklight
        val level = when {
            leadsOtherPanel -> WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            dark -> WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_OFF
            dimmed -> commandCenterDimLevel()
            else -> WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
        val attributes = window.attributes
        if (attributes.screenBrightness == level) return
        attributes.screenBrightness = level
        window.attributes = attributes
        recoveryWindow?.brightness(level)
    }

    /** A screen the user keeps darker than the dim stays at its own level. */
    private fun commandCenterDimLevel(): Float {
        val dim = CommandCenter.DIM_BRIGHTNESS
        val id = display?.displayId ?: return dim
        return minOf(dim, foldcade.brightness.fraction(id) ?: return dim)
    }

    private fun refreshShellVisible() {
        val state = display?.state ?: Display.STATE_ON
        shellVisible = resumed && state == Display.STATE_ON
        foldcade.noteHomeShown()
        refreshRecoveryWindow()
    }

    internal fun refreshRecoveryWindow(reclaim: Boolean = false) {
        val panel = displays.panelFor(this, foldcade.store.session.defaultDisplayIsTop)
        val ownsPanel = panel != null && canRecoverPanel(foldcade.store.session, panel)
        recoveryWindow?.update(
            wanted = foldcade.panelRecoveryRequested && shellVisible && ownsPanel && !isFinishing && !isDestroyed &&
                display?.displayId != Display.DEFAULT_DISPLAY,
            reclaim = reclaim,
        )
    }

    private fun applyIslandPreview(intent: Intent, replace: Boolean = false) {
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        val raw = intent.getStringExtra("foldcade.island")
        if (raw == "closed") {
            foldcade.islandHold = null
            cancelLaunches()
            foldcade.shell.dismissDialog()
            foldcade.shell.closePanel()
            return
        }
        val hold = parseIslandHold(raw) ?: return
        if (!replace && foldcade.islandHold != null) return
        // A leftover dialog swallows shoulders and leaves the bottom screen sharp.
        // Show this shoulder directly. onMeaning would retire the other island and
        // leave that panel on screen under the new hold.
        cancelLaunches()
        foldcade.shell.dismissDialog()
        foldcade.shell.previewIsland(hold.side)
        foldcade.islandHold = hold
    }

    private fun acceptHome(intent: Intent) {
        if (!isAndroidHomeRecall(intent.action, intent.categories ?: emptySet())) return
        // The player was left with Home, so the game it holds is still open there.
        foldcade.homeRecalledOn = display?.displayId
        // The user left the game. Only a player quitting by itself is started again.
        foldcade.pendingRestart = null
        val panel = displays.panelFor(this, foldcade.store.session.defaultDisplayIsTop) ?: return
        foldcade.apkPluginCatalogs.values.forEach { it.leaveVerifiedAppPrompt(panel.screen()) }
        val surface = foldcade.store.session.surfaceOn(panel)
        val returnedId = foldcade.store.session.externalOn(panel)?.id
        if (surface == Surface.Picker || surface == Surface.Hero) foldcade.shell.goHome(fromRecall = true)
        foldcade.store.update { it.home(panel) }
        foldcade.shell.noteHomeReturned(returnedId)
        if (foldcade.panelRecoveryRequested) foldcade.requestPanelRecovery()
    }

    /**
     * Starts the other screen's Foldcade when it does not exist: at first launch, and
     * again if Android destroyed it. One that exists behind another app is left there;
     * [noteCovered] hands the grid to this screen instead.
     */
    private fun launchCompanionIfNeeded() {
        val assignment = displays.assignment(foldcade.store.session.defaultDisplayIsTop)
        val other = assignment.allIds().firstOrNull { it != Display.DEFAULT_DISPLAY } ?: return
        if (foldcade.companionAlive(other)) return
        if (!foldcade.companionLaunch.begin(other)) return
        val intent = Intent(this, CompanionHomeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val options = ActivityOptions.makeBasic().apply { launchDisplayId = other }
        try {
            startActivity(intent, options.toBundle())
        } catch (failure: RuntimeException) {
            foldcade.companionLaunch.failed()
            Log.w("Foldcade", "Could not open the other screen", failure)
        }
    }

    /** A visible early library must not allow a player to bypass startup save preparation. */
    private fun waitForSavePreparation(subject: String? = null, then: () -> Unit): Boolean {
        if (foldcade.savePreparationReady) return false
        LaunchTrace.mark("waits for startup save preparation")
        val generation = beginLaunch(subject)
        foldcade.launchWork.job = foldcade.scope.launch {
            foldcade.awaitSavePreparation()
            withContext(Dispatchers.Main.immediate) {
                if (!launchCurrent(generation)) return@withContext
                foldcade.launchWork.job = null
                then()
            }
        }
        return true
    }

    private fun launchGame(index: Int, saveSyncDeclinedFor: String? = null, foldersChecked: Boolean = false, coresChecked: Boolean = false) {
        val game = Shelf.games.getOrNull(index) ?: return
        if (waitForSavePreparation {
            val currentIndex = Shelf.games.indexOfFirst { it.id == game.id }
            if (currentIndex >= 0) launchGame(currentIndex, saveSyncDeclinedFor, foldersChecked, coresChecked)
        }) return
        if (game.emptyShelfHint) {
            foldcade.launchWork.keepGoing()
            return
        }
        val shelfCopy = shelfGame(game)
        val route = if (game.libraryId != null && game.remoteKey != null) foldcade.shell.shelfLaunchRoute(game.id, shelfCopy) else null
        val apiGame = route?.play ?: shelfCopy
        if (launchChosenApp(game.id, game.title, game.platformId, apiGame.takeIf { route != null },
                game.contentUri?.let { LaunchTarget.ContentUri(it) }, shelfLaunch = true) {
                val currentIndex = Shelf.games.indexOfFirst { it.id == game.id }
                if (currentIndex >= 0) launchGame(currentIndex, saveSyncDeclinedFor, foldersChecked, coresChecked)
            }) return
        if (coreDownloadInProgress(game.id)) {
            foldcade.launchWork.keepGoing()
            return
        }
        if (route != null && resumeRunning(game.id, game.title, game.platformId) {
                launchBackendGame(game.title, game.platformId, route, fresh = true)
            }) return
        if (route != null && holdForGameFiles(route.play)) return
        if (!coresChecked && game.platformId?.let { foldcade.mayOpenRetroArch(game.id, it, apiGame) } == true) {
            val generation = beginLaunch()
            foldcade.launchWork.job = foldcade.scope.launch {
                foldcade.readRetroArchCores()
                withContext(Dispatchers.Main.immediate) {
                    if (!launchCurrent(generation)) return@withContext
                    foldcade.launchWork.job = null
                    launchGame(index, saveSyncDeclinedFor, foldersChecked, coresChecked = true)
                }
            }
            return
        }
        val resolution = game.platformId?.let { foldcade.playerResolution(game.id, it, game = apiGame) }
        val player = resolution?.player
        if (player == null) {
            if (game.platformId != null) {
                val generation = beginLaunch()
                pendingLaunch = index
                val missing = resolution?.missingChoice(game.platformId)
                if (missing != null) presentMissing(missing.label, generation)
                else if (launchCurrent(generation)) showNoCompatiblePlayer()
                return
            }
            launchStandIn(game)
            return
        }
        if (playerUpdating(player.packageNames.singleOrNull())) return
        if (player is RecompPlayer && route != null) {
            launchBackendGame(game.title, game.platformId, route, fresh = true)
            return
        }
        // Only a player that would ask for its folder looks first, so other launches start at once.
        if (!foldersChecked && player is SaveFolderHolder && player !is PeanutsRecompPlayer && player !is HokkaidoPlayer && !player.hasSaveFolder()) {
            // A library game already preparing keeps going, as before.
            if (game.libraryId != null && game.remoteKey != null && foldcade.launchWork.active) {
                foldcade.launchWork.keepGoing()
                return
            }
            val generation = beginLaunch()
            foldcade.launchWork.job = foldcade.scope.launch {
                foldcade.findPlayerSaveFolders()
                withContext(Dispatchers.Main.immediate) {
                    if (!launchCurrent(generation)) return@withContext
                    foldcade.launchWork.job = null
                    launchGame(index, saveSyncDeclinedFor, foldersChecked = true, coresChecked = coresChecked)
                }
            }
            return
        }
        val libraryId = game.libraryId
        val remoteKey = game.remoteKey
        if (libraryId != null && remoteKey != null && route != null) {
            if (foldcade.launchWork.active) {
                foldcade.launchWork.keepGoing()
                return
            }
            val generation = beginLaunch()
            foldcade.launchProgress.carryOn(foldcade.shell.tileOf(game.id), game.title)
            pendingLaunch = index
            foldcade.launchWork.job = foldcade.scope.launch {
                grantPlayerFiles(player, generation)
                var notPlaced: SaveNotPlaced? = null
                if (installedEdenPackage(player, ::packageInstalled) != null &&
                    edenHeld(player, generation, libraryId, remoteKey)) return@launch
                val prepared = try {
                    val local = LaunchTrace.span("ensureLocal") { foldcade.plugins.ensureLocal(libraryId, apiGame) }
                    withContext(Dispatchers.Main.immediate) { foldcade.shell.noteOnDevice(libraryId, remoteKey) }
                    val chosenPackage = saveProbePackage(
                        player, apiGame, local, installedPackages(player.packageNames),
                        ::playerFiles, foldcade.sharedPaths::target,
                    )
                    applySaveSetting(player, chosenPackage, saveSyncDeclinedFor, route.servers.isNotEmpty())
                    try {
                        LaunchTrace.span("saves") { prepareSaves(route, player, local, saveSyncDeclinedFor, chosenPackage) }
                    } catch (failure: Exception) {
                        if (failure is CancellationException || failure is SaveNotPlaced || player !is HokkaidoPlayer && player !is Swap2NativePlayer) throw failure
                        throw SaveNotPlaced().apply { initCause(failure) }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (fatal: VirtualMachineError) {
                    throw fatal
                } catch (failure: SaveNotPlaced) {
                    notPlaced = failure
                    null
                } catch (_: Exception) {
                    null
                }
                withContext(Dispatchers.Main.immediate) {
                    if (!launchCurrent(generation) || pendingLaunch != index) return@withContext
                    notPlaced?.let { failure ->
                        val pending = unresolvedSaveHold(failure) { PendingBackendLaunch(game.title, apiGame.platformId, route, player.id, launchScreen, false) }
                        showSaveNotPlaced(game.title, pending, failure)
                    }
                    if (prepared == null) return@withContext
                    finishLaunch(index, game, player, prepared.target, apiGame, generation, prepared.spots, baseline = prepared.baseline,
                        edenSession = prepared.edenSession, coresRead = true, edenChecked = true, saveSyncDeclinedFor = saveSyncDeclinedFor,
                        saveOwner = prepared.owner ?: route.saves, skipSaveReturn = prepared.skipSaveReturn)
                }
            }
            return
        }
        val generation = beginLaunch()
        fun finish() = finishLaunch(
            index, game, player, game.contentUri?.let { LaunchTarget.ContentUri(it) }, apiGame, generation,
            saveSyncDeclinedFor = saveSyncDeclinedFor, coresRead = coresChecked,
        )
        val device = foldcade.deviceControl.state
        // A Gold build or fork listed first must not hide the package Foldcade can set up.
        val fixPackage = player.packageNames.firstOrNull {
            (device.settingFix(it) != null || device.launchFixes(it).isNotEmpty()) && packageInstalled(it)
        }
        if (fixPackage != null || foldcade.deviceControl.apps && player.needsFileAccess()) {
            foldcade.launchWork.job = foldcade.scope.launch {
                grantPlayerFiles(player, generation)
                applySaveSetting(player, fixPackage, saveSyncDeclinedFor, onServer = false)
                withContext(Dispatchers.Main.immediate) { finish() }
            }
        } else finish()
    }

    private fun finishLaunch(
        index: Int,
        game: ShelfGame,
        player: Player,
        target: LaunchTarget?,
        apiGame: Game,
        generation: Int,
        spots: List<SaveSpot> = emptyList(),
        baseline: app.foldcade.language.ProbeSnapshot? = null,
        edenSession: EdenSaveSession? = null,
        retroArchChecked: Boolean = false,
        coresRead: Boolean = false,
        edenChecked: Boolean = false,
        saveSyncDeclinedFor: String? = null,
        saveOwner: Game = apiGame,
        skipSaveReturn: Boolean = false,
    ) {
        if (!launchCurrent(generation)) return
        if (player is RecompPlayer) {
            foldcade.launchWork.job = foldcade.scope.launch {
                val steps = playerSetupSteps(player, target)
                if (steps != null) {
                    withContext(Dispatchers.Main.immediate) {
                        if (launchCurrent(generation)) showPlayerSetup(player.id, steps, returnTo = game.id)
                    }
                    return@launch
                }
                val profile = (player as? PeanutsRecompPlayer)?.resolveGame(apiGame)?.takeUnless { it.nativeFile }?.title
                val builds = if (profile != null) foldcade.refreshPeanuts(player) else null
                startRecomp(game.id, game.title, apiGame, player, target, generation, profile, builds)
            }
            return
        }
        if (firstPlayHeld(player, generation, game.id) {
                Shelf.games.indexOfFirst { it.id == game.id }.takeIf { it >= 0 }?.let { launchGame(it, saveSyncDeclinedFor) }
            }) return
        if (gameFolderHeld(player, target, generation, game.id) {
                Shelf.games.indexOfFirst { it.id == game.id }.takeIf { it >= 0 }?.let { launchGame(it, saveSyncDeclinedFor) }
            }) return
        if (player is RetroArchPlayer && !retroArchChecked) {
            foldcade.launchWork.job = foldcade.scope.launch {
                if (retroArchHeld(player, generation, game.id, readCores = !coresRead) {
                    Shelf.games.indexOfFirst { it.id == game.id }.takeIf { it >= 0 }?.let { launchGame(it, saveSyncDeclinedFor) }
                }) return@launch
                withContext(Dispatchers.Main.immediate) {
                    finishLaunch(
                        index,
                        game,
                        player,
                        target,
                        apiGame,
                        generation,
                        spots,
                        baseline = baseline,
                        edenSession = edenSession,
                        retroArchChecked = true,
                        coresRead = coresRead,
                        edenChecked = edenChecked,
                        saveSyncDeclinedFor = saveSyncDeclinedFor,
                        saveOwner = saveOwner,
                        skipSaveReturn = skipSaveReturn,
                    )
                }
            }
            return
        }
        if (!edenChecked && installedEdenPackage(player, ::packageInstalled) != null) {
            foldcade.launchWork.job = foldcade.scope.launch {
                if (edenHeld(player, generation, game.libraryId, game.remoteKey)) return@launch
                withContext(Dispatchers.Main.immediate) {
                    finishLaunch(
                        index,
                        game,
                        player,
                        target,
                        apiGame,
                        generation,
                        spots,
                        baseline = baseline,
                        edenSession = edenSession,
                        retroArchChecked = true,
                        coresRead = coresRead,
                        edenChecked = true,
                        saveSyncDeclinedFor = saveSyncDeclinedFor,
                        saveOwner = saveOwner,
                        skipSaveReturn = skipSaveReturn,
                    )
                }
            }
            return
        }
        val continuing = pendingLaunch == index && closeConfirmed
        val decision = try {
            planPlayerLaunch(
                player = player,
                game = apiGame,
                target = target,
                installedPackages = installedPackages(player.packageNames),
                anotherBothPanelRunning = anotherBothPanelRunning(foldcade.store.session, game.id),
                closeConfirmed = continuing,
                saveFolderSettled = saveSyncDeclinedFor == player.id,
                componentResolves = { intent ->
                    packageManager.resolveActivity(intent.toAndroidIntent(), 0) != null
                },
                hasAllFilesAccess = ::playerFiles,
                sharedFile = foldcade.sharedPaths::target,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: PluginException) {
            pendingLaunch = index
            foldcade.shell.present(
                playerNotice(player.displayName, error.message ?: Copy.missingPlayerBody, hostScreen()),
            )
            return
        }
        if (!launchCurrent(generation)) return
        pendingLaunch = index
        when (decision) {
            is PlayerLaunch.Blocked -> if (launchCurrent(generation)) when (decision.block) {
                LaunchBlock.CloseFirst -> foldcade.shell.present(closeBothPanelDialog(hostScreen(), runningBothPanelTitle()))
                LaunchBlock.MissingPlayer -> presentMissing(game.platformId?.let {
                    foldcade.playerResolution(game.id, it, game = apiGame).missingChoice(it)?.label
                } ?: decision.playerName, generation)
                LaunchBlock.NoLocalFile -> foldcade.shell.present(noFileDialog(hostScreen()))
                LaunchBlock.SaveFolder -> foldcade.shell.present(
                    if (needsItsFolder(player)) {
                        saveFolderDialog(
                            hostScreen(),
                            playerName = player.displayName,
                            opensThere = foldcade.saveFolderOpensThere(player),
                            needed = true,
                        )
                    } else {
                        saveFolderDialog(hostScreen())
                    },
                )
                LaunchBlock.NoSharedPath -> foldcade.shell.present(noSharedPathDialog(decision.playerName, hostScreen()))
            }
            is PlayerLaunch.Ready -> {
                foldcade.launchWork.job = foldcade.scope.launch {
                    if (target != null && foldcade.launchWork.prepareFiles(
                        generation, apiGame,
                        saves = { PreparedLaunch(target, spots, saveOwner) },
                        firmware = { firmwareTarget, backendId -> prepareFirmwareFiles(player, apiGame, firmwareTarget, generation, backendId) },
                    ) == null) return@launch
                    val steps = playerSetupSteps(player)
                    LaunchTrace.mark("ready to start")
                    whenLit({ if (steps == null) startPanels(decision.occupiesBothDisplays, primary = decision.startDisplay == StartDisplay.Primary) else emptySet() }) {
                        withContext(Dispatchers.Main.immediate) {
                            if (!launchCurrent(generation)) return@withContext
                            if (steps != null) {
                                showPlayerSetup(player.id, steps, returnTo = game.id)
                                return@withContext
                            }
                            clearPendingLaunch()
                            startPlayer(game, decision, apiGame, saveOwner, player, generation, spots, saveSyncForLaunch(player, saveSyncDeclinedFor), baseline, target?.saveReadUri(), edenSession, skipSaveReturn)
                        }
                    }
                }
            }
        }
    }

    private fun acceptShelf(intent: Intent) {
        val folder = when (intent.getStringExtra(EXTRA_ANDROID_SHELF)) {
            "games" -> HOME_ANDROID_GAMES
            "apps" -> HOME_ANDROID_APPS
            else -> return
        }
        foldcade.shell.openHomeFolder(folder)
    }

    /** Emulator hook, same kind as the Android shelf extra. A saved folder still loads on its own. */
    private fun acceptFolderLibrary(intent: Intent) {
        if (!intent.hasExtra(EXTRA_FOLDER_LIBRARY)) return
        foldcade.reloadFolder()
    }

    /**
     * Same top or bottom placement as any other single-screen launch. One of [BOTH_SCREEN_APPS]
     * opens on the top screen and takes both, as a 3DS game does.
     * [PluginHost.openInstalledApp] does not read a save folder, so a missing one does not block this.
     */
    /**
     * The panels a start is about to take: both for a both-screen app, the first display's for a
     * player that always starts there, else the screen it asked for, or the free one.
     */
    private fun startPanels(both: Boolean, primary: Boolean = false, requested: Panel = launchScreen): Set<Panel> = when {
        both -> Panel.entries.toSet()
        primary -> setOf(Panel.Top)
        else -> setOfNotNull(foldcade.store.session.singleScreenTarget(requested))
    }

    /**
     * A device plugin powers a one-screen layout's dark panel off. A start that takes it waits, a
     * bounded moment, for it to light, so the game never opens on a panel that is off. The panel
     * stays wanted until [start] returns. Without such a plugin, [start] runs at once.
     */
    private suspend fun <T> whenLit(panels: () -> Set<Panel>, start: suspend () -> T): T {
        val taking = withContext(Dispatchers.Main.immediate) { panels().map { it.screen() }.toSet() }
        if (!foldcade.deviceControl.mustLight(taking)) return start()
        // While it waits, a start that needs no panel lit supersedes it ([afterLit]).
        val job = currentCoroutineContext()[Job]
        withContext(Dispatchers.Main.immediate) { foldcade.launchWork.lighting = job }
        try {
            return foldcade.deviceControl.whenLit(taking, start)
        } finally {
            withContext(NonCancellable + Dispatchers.Main.immediate) {
                if (foldcade.launchWork.lighting === job) foldcade.launchWork.lighting = null
            }
        }
    }

    /**
     * A start begun on the main thread: [start] at once, as without a device plugin, or once its
     * panel is lit. The wait is the launch's own job, so B, a cancel or a newer launch drops it.
     */
    private fun afterLit(panels: Set<Panel>, subject: String? = null, start: () -> Unit) {
        val taking = panels.map { it.screen() }.toSet()
        if (!foldcade.deviceControl.mustLight(taking)) {
            // An older start still waiting for its panel is superseded by this one, as a newer launch always is.
            // Only then: without a device plugin no start ever waits, and nothing else is cancelled.
            if (foldcade.launchWork.waitingToLight) cancelLaunches()
            return start()
        }
        val generation = beginLaunch(subject)
        val job = foldcade.scope.launch(Dispatchers.Main.immediate) {
            try {
                foldcade.deviceControl.whenLit(taking) {
                    if (launchCurrent(generation) && !isDestroyed && !isFinishing) start()
                }
            } finally {
                if (foldcade.launchWork.lighting === coroutineContext[Job]) foldcade.launchWork.lighting = null
            }
        }
        foldcade.launchWork.job = job
        foldcade.launchWork.lighting = job
    }

    /** Returns false when the saved app is gone so the caller can use its normal launch. */
    private fun launchChosenApp(
        id: String,
        title: String,
        platformId: String?,
        game: Game? = null,
        target: LaunchTarget? = null,
        shelfLaunch: Boolean = false,
        useDefault: () -> Unit,
    ): Boolean {
        val choice = foldcade.shell.gameAppChoice(id) ?: return false
        val pkg = choice.installedAppPackage() ?: return false
        val launcher = packageManager.getLaunchIntentForPackage(pkg)
        if (launcher == null) {
            showMissingAppDefault(choice.label, waitingForCore = shelfLaunch && coreDownloadInProgress(id))
            return false
        }
        val fetching = game?.availability == Availability.RemoteOnly
        if (game != null) {
            if (holdForGameFiles(game)) return true
            val copyId = homeGameId(game.backendId, game.remoteKey)
            // Nothing starts for this press; a launch still working keeps going.
            if (copyId in foldcade.shell.removing || copyId in foldcade.shell.downloading ||
                (fetching && !foldcade.shell.beginDownload(game.backendId, game.remoteKey))
            ) {
                foldcade.launchWork.keepGoing()
                return true
            }
        }
        val generation = beginLaunch(id)
        foldcade.launchProgress.carryOn(foldcade.shell.tileOf(id), title)
        foldcade.launchWork.job = foldcade.scope.launch {
            val local = try {
                try {
                    if (game == null) target else {
                        foldcade.plugins.ensureLocal(game.backendId, game).also {
                            withContext(Dispatchers.Main.immediate) { foldcade.shell.noteOnDevice(game.backendId, game.remoteKey) }
                        }
                    }
                } finally {
                    if (game != null) withContext(NonCancellable + Dispatchers.Main.immediate) {
                        if (fetching) foldcade.shell.endDownload(game.backendId, game.remoteKey)
                        foldcade.shell.settleActivity(game.backendId, game.remoteKey)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                whenAppLaunchReady(generation) {
                    if (game != null && holdForGameFiles(game)) return@whenAppLaunchReady
                    if (fetching) showDownloadFailed(title, game, failure)
                    else foldcade.shell.present(noFileDialog(hostScreen()))
                }
                return@launch
            }
            var appRemoved = false
            val view = romViewIntent(pkg, local, foldcade.rommFolderAuthority)
            whenLit({ startPanels(false) }) {
                whenAppLaunchReady(generation) {
                    val session = foldcade.store.session
                    val opensOn = session.singleScreenTarget(launchScreen)
                    var handedOff = view != null
                    try {
                        foldcade.music.onExternalLaunch()
                        val started = startExternal(id, title, platformId, false, view ?: launcher, startFallback = view?.let {
                            {
                                handedOff = false
                                launcher
                            }
                        })
                        // Opening, and the keys it holds, only once the start is in.
                        if (started) foldcade.launchProgress.step(LaunchStep.Opening, choice.label)
                        if (started && handedOff && game != null) noteVersionOpened(game, local)
                        if (started && !handedOff) {
                            showAppLaunchNote("You may need to open the game inside ${choice.label}.", opensOn)
                        }
                    } catch (failure: RuntimeException) {
                        if (failure !is ActivityNotFoundException && failure !is SecurityException) throw failure
                        foldcade.store.update { session }
                        if (packageManager.getLaunchIntentForPackage(pkg) == null) {
                            appRemoved = true
                        } else {
                            showAppLaunchNote("${choice.label} could not open. Choose another app in Open with.")
                        }
                    }
                }
            }
            if (appRemoved) whenAppLaunchReady(generation) {
                showMissingAppDefault(choice.label, waitingForCore = shelfLaunch && coreDownloadInProgress(id))
                // Hand off only after this launch’s download state has settled.
                foldcade.launchWork.job = null
                useDefault()
            }
        }
        return true
    }

    private suspend fun whenAppLaunchReady(generation: Int, action: () -> Unit) {
        lifecycle.withResumed {
            if (launchCurrent(generation) && !isDestroyed && !isFinishing) action()
        }
    }

    private fun coreDownloadInProgress(id: String): Boolean =
        (foldcade.shell.activity[id] as? app.foldcade.language.TileActivity.Downloading)?.core != null

    private fun showMissingAppDefault(label: String, waitingForCore: Boolean) {
        if (waitingForCore) {
            showAppLaunchNote("$label isn’t installed. Try Play after the core download.")
        } else {
            val opensOn = foldcade.store.session.singleScreenTarget(launchScreen)
            showAppLaunchNote("$label isn’t installed. Play uses the default app.", opensOn)
        }
    }

    private fun playerUpdating(packageName: String?): Boolean {
        val catalog = packageName?.let { foldcade.apkPluginCatalogs[it] } ?: return false
        if (!catalog.deviceInstallInFlight) return false
        showAppLaunchNote("${catalog.source.label} · ${app.foldcade.language.ApkPluginCopy.updating}…")
        return true
    }

    private var appLaunchToast: Toast? = null

    private fun showAppLaunchNote(message: String, opensOn: Panel? = null) {
        appLaunchToast?.cancel()
        appLaunchToast = null
        if (foldcade.showAppLaunchNote(message, opensOn)) return
        val assignment = displays.assignment(foldcade.store.session.defaultDisplayIsTop)
        val displayId = when (opensOn) {
            Panel.Top -> assignment.topDisplayId
            Panel.Bottom -> assignment.bottomDisplayId
            null -> null
        }
        val target = displayId?.let { getSystemService(DisplayManager::class.java).getDisplay(it) }
        val context = target?.let(::createDisplayContext) ?: this
        appLaunchToast = Toast.makeText(context, message, Toast.LENGTH_LONG).also(Toast::show)
    }

    // Android games and stand-ins also occupy externalPlay, which would suppress lost-return recovery.
    private fun launchAndroid(game: ShelfGame) {
        // A plain app opens no session, so it doesn't wait for save recovery; an Android game does.
        if (game.androidPackage?.let(foldcade.shell::isAndroidGame) != false && waitForSavePreparation(game.id) { launchAndroid(game) }) return
        if (launchChosenApp(game.id, game.title, game.platformId) { launchInstalled(game) }) return
        launchInstalled(game)
    }

    private fun launchInstalled(game: ShelfGame) =
        afterLit(startPanels(game.occupiesBothDisplays), game.id) { launchInstalledNow(game) }

    private fun launchInstalledNow(game: ShelfGame) {
        val pkg = game.androidPackage ?: return
        if (playerUpdating(pkg)) return
        val opened = foldcade.plugins.openInstalledApp(pkg)
        val launch = packageManager.getLaunchIntentForPackage(pkg) ?: return
        val external = ExternalApp(opened.sessionId, game.occupiesBothDisplays)
        val session = foldcade.store.session
        val panel = if (external.occupiesBothDisplays) Panel.Top else session.singleScreenTarget(launchScreen) ?: return
        val assignment = displays.assignment(session.defaultDisplayIsTop)
        val displayId = when (panel) {
            Panel.Top -> assignment.topDisplayId
            Panel.Bottom -> assignment.bottomDisplayId ?: return
        }
        foldcade.music.onExternalLaunch()
        // The player opened by its own icon is the player's to steer now, and its game may
        // close without Foldcade seeing it, so that game is no longer held as paused.
        val beside = if (external.occupiesBothDisplays) null else session.externalOn(panel.flip())?.id?.let(foldcade::runningOn)?.packageName
        val running = foldcade.shell.runningApp(game)
        foldcade.commandCenter.note(external.id, running)
        val still = bloomLaunch(running, displayId, external.occupiesBothDisplays)
        foldcade.shell.noteGameLaunched(external.id)
        foldcade.store.place(panel, external)
        val options = ActivityOptions.makeBasic().apply { launchDisplayId = displayId }
        if (still) bloomStart(launch)
        // A game is played until Home comes back on its screen, as an emulator's game is.
        val tracked = tracksAndroidGameLaunch(foldcade.shell.isAndroidGame(pkg), foldcade.externalPlay.gameId)
        try {
            if (tracked) {
                foldcade.externalPlay.open(foldcade.plays, external.id, game.title, displayId, pkg) {
                    startActivity(launch, options.toBundle())
                }
            } else {
                startActivity(launch, options.toBundle())
            }
        } catch (failure: RuntimeException) {
            foldcade.launchBlooms.cancel()
            foldcade.shell.forgetGameLaunch()
            throw failure
        }
        if (tracked) {
            foldcade.noteExternalPlayerOpened()
            foldcade.notePlayScreen()
        }
        foldcade.runningGames.noteApp(GameCompanion(pkg, game.title, panel), beside,
            setOf(packageName, "app.foldcade"))
        foldcade.noteRepairAppOpened(pkg)
        foldcade.runningGames.forget(pkg)
    }

    /**
     * The screen the launch now starting asked for: Play on's for A, the other for X. A
     * newer launch replaces it, and an older one still running is dropped by its
     * generation check before it places anything.
     */
    private var launchScreen: Panel = Panel.Top

    /** The tile behind the launch now starting, for the command center beside it. */
    private var launchSubject: RunningApp? = null

    /** The tile focused at the last A or X, and when, so a start right after it grows from that tile. */
    private class BloomPress(val focusedId: String?, val at: Long)

    private var bloomPress: BloomPress? = null

    /**
     * [art] grows to fill both screens while the start to [displayId] goes in, see
     * [LaunchBlooms]. Called in the same moment as the start, so it never delays a launch,
     * and before the play is noted, while the grid and the hero still show the game.
     * Motion Off and Android's remove-animations open the game with no art. True when the
     * game should open with no slide, over the art or with Motion Off: see [bloomStart].
     */
    private fun bloomLaunch(art: RunningApp, displayId: Int, both: Boolean): Boolean {
        val press = bloomPress
        bloomPress = null
        // Motion Off asks for less movement, so its games open without Android's slide too.
        val still = foldcade.shell.model.motionSpeed == MotionSpeed.Off
        // An app with no art of its own opens as it always has.
        if (art.record == null && art.query == null) return still
        val motion = foldcade.paintFor(foldcade.shell.model.themeIndex).theme.motion
        val timing = motion.launchBloom(foldcade.shell.model.motionSpeed, motion.animatorScale(contentResolver)) ?: return still
        val assignment = displays.assignment(foldcade.store.session.defaultDisplayIsTop)
        val panels = if (both) Panel.entries.toSet() else setOfNotNull(assignment.panelFor(displayId))
        // A start that waited on a download or a question grows from the middle: the
        // cursor may be on another tile by now.
        val pressed = press != null &&
            SystemClock.uptimeMillis() - press.at <= BLOOM_PRESS_MS &&
            press.focusedId != null &&
            foldcade.shell.focusedGame()?.id == press.focusedId
        foldcade.launchBlooms.start(
            art = art,
            gamePanels = panels,
            timing = timing,
            pressed = pressed,
            finding = foldcade.shell.find != null,
            heroKey = foldcade.shell.focusedHero()?.key,
        )
        return true
    }

    private fun launchFocused() {
        // A hint tile starts nothing: a launch still working keeps going.
        val game = foldcade.shell.focusedGame()?.takeUnless { it.emptyShelfHint } ?: return foldcade.launchWork.keepGoing()
        if (foldcade.launchWork.pending(game.id)) return
        if (game.androidPackage != null) return launchAndroid(game)
        val index = Shelf.games.indexOfFirst { it.id == game.id }
        if (index >= 0) {
            launchGame(index)
            return
        }
        val route = foldcade.shell.launchRoute(game.id)
        if (route != null) {
            playBackendGame(game.title, route.play.platformId, route)
            return
        }
        if (game.id.startsWith("lib:") || game.id.startsWith(SAME_PREFIX)) {
            waitForCatalogGame(game)
            return
        }
        launchStandIn(game)
    }

    private fun waitForCatalogGame(game: ShelfGame) {
        val tileId = game.id
        if (foldcade.launchWork.pending(tileId)) return
        val generation = beginLaunch(tileId)
        val screen = launchScreen
        foldcade.shell.beginCatalogWait(tileId)
        foldcade.launchWork.job = foldcade.scope.launch(Dispatchers.Main.immediate) {
            try {
                val route = awaitCatalogGame(
                    resolve = { foldcade.shell.launchRoute(tileId) },
                    sync = foldcade::joinOrSyncRomm,
                )
                if (!launchCurrent(generation)) return@launch
                foldcade.shell.endCatalogWait(tileId)
                if (route != null) {
                    foldcade.launchWork.resolved(generation)
                    launchScreen = screen
                    playBackendGame(game.title.takeUnless { it == tileId } ?: route.play.label, route.play.platformId, route)
                } else {
                    foldcade.shell.present(catalogGameUnavailableDialog(offline = !foldcade.hasValidatedNetwork(), screen = hostScreen()))
                }
            } finally {
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    foldcade.shell.endCatalogWait(tileId)
                }
            }
        }
    }

    private fun launchLibraryGame(index: Int) {
        val entry = foldcade.shell.entryAt(index) ?: return
        val game = entry.game ?: return
        val libraryId = foldcade.shell.activeLibraryId ?: return
        // The copy pressed plays. Its tile keeps the play, and saves go where the tile's do.
        val tileId = foldcade.shell.tileOf(homeGameId(libraryId, game.remoteKey))
        val route = foldcade.shell.launchRoute(tileId, pressed = game) ?: return
        playBackendGame(entry.title, entry.platformId, route)
    }

    private fun playBackendGame(title: String, platformId: String?, route: GameRoute) {
        if (foldcade.launchWork.pending(route.tileId)) return
        if (waitForSavePreparation(route.tileId) {
            val preparedRoute = foldcade.shell.preparedLaunchRoute(route)
            playBackendGame(title, platformId, preparedRoute)
        }) return
        val launchDefault = { launchBackendGame(title, platformId, route) }
        if (!launchChosenApp(route.tileId, title, platformId, route.play, useDefault = launchDefault)) launchDefault()
    }

    private fun noteVersionOpened(game: Game, target: LaunchTarget?) {
        val library = foldcade.plugins.library(game.backendId) ?: return
        foldcade.scope.launch(Dispatchers.Main.immediate) { library.noteRommVersionOpened(game, target) }
    }

    private fun holdForGameFiles(game: Game, fresh: Boolean = false): Boolean {
        foldcade.shell.pendingGameFileEdit(game)?.let { edit ->
            val screen = launchScreen
            val generation = beginLaunch()
            foldcade.scope.launch(Dispatchers.Main.immediate) {
                val updated = edit.await() ?: return@launch
                launchAfterGameFiles(generation, GameFileLaunch(updated, screen, fresh))
            }
            return true
        }
        if (!foldcade.shell.holdForGameFiles(game, launchScreen, fresh)) return false
        if (foldcade.shell.model.panel?.forPlay == true) cancelLaunches() else foldcade.launchWork.keepGoing()
        return true
    }

    private fun changeGameFiles(
        subject: String, fileIds: Set<Long>, enabled: Boolean? = null, play: Boolean = false, restoreSkipped: Set<Long> = emptySet(),
    ) {
        val shell = foldcade.shell
        val busy = foldcade.launchWork.pending(shell.tileOf(subject))
        val generation = if (play && !busy) beginLaunch() else null
        foldcade.scope.launch(Dispatchers.Main.immediate) {
            val pending = try {
                shell.changeGameFiles(subject, fileIds, enabled, launchPending = busy, restoreSkipped = restoreSkipped)
            } catch (error: PluginException) {
                shell.present(DialogState(DialogKind.Ok, "Couldn’t change game files",
                    error.message ?: "Open the game’s menu and try again.", listOf(DialogButton.Ok), 0, 0, hostScreen()))
                return@launch
            }
            if (generation == null || pending == null) return@launch
            launchAfterGameFiles(generation, pending)
        }
    }

    private suspend fun launchAfterGameFiles(generation: Int, pending: GameFileLaunch) {
        whenAppLaunchReady(generation) {
            val shell = foldcade.shell
            val game = pending.game
            val tile = shell.tileOf(homeGameId(game.backendId, game.remoteKey))
            val route = shell.launchRoute(tile, pressed = game) ?: return@whenAppLaunchReady
            launchScreen = pending.screen
            if (holdForGameFiles(game, pending.fresh)) return@whenAppLaunchReady
            launchSubject = shell.runningApp(shell.findGame(tile))
            if (pending.fresh) {
                launchBackendGame(game.label, game.platformId, route, fresh = true)
            } else playBackendGame(game.label, game.platformId, route)
            shell.armRestoreReveal(tile)
            shell.closeFindAfterLaunch()
        }
    }

    private fun launchBackendGame(
        title: String,
        platformId: String?,
        route: GameRoute,
        fresh: Boolean = false,
        saveSyncDeclinedFor: String? = null,
        retryStorageRestore: Boolean = false,
    ) {
        if (foldcade.launchWork.pending(route.tileId)) return
        if (waitForSavePreparation {
            val preparedRoute = foldcade.shell.preparedLaunchRoute(route)
            launchBackendGame(title, platformId, preparedRoute, fresh, saveSyncDeclinedFor, retryStorageRestore)
        }) return
        foldcade.noteSaveLaunch(route)
        // A game still open in its player comes back where it was, with nothing downloaded or placed.
        if (!fresh && resumeRunning(route.tileId, title, platformId) {
            launchBackendGame(title, platformId, route, fresh = true, retryStorageRestore = retryStorageRestore)
        }) return
        val game = route.play
        if (holdForGameFiles(game, fresh)) return
        val libraryId = game.backendId
        // Play history uses the tile's id from every grid.
        val id = route.tileId
        // Its download is being deleted. A press once that is done downloads it again.
        if (homeGameId(libraryId, game.remoteKey) in foldcade.shell.removing) {
            foldcade.launchWork.keepGoing()
            return
        }
        // A server game downloads first. Its tile pulses until then, and a second press waits.
        val fetching = game.availability == Availability.RemoteOnly
        if (fetching && !foldcade.shell.beginDownload(libraryId, game.remoteKey)) {
            foldcade.launchWork.keepGoing()
            return
        }
        // A game on the device pulses while Eden's firmware downloads for it. A second press waits for that too.
        if (!fetching && homeGameId(libraryId, game.remoteKey) in foldcade.shell.downloading) {
            foldcade.launchWork.keepGoing()
            return
        }
        val generation = beginLaunch(route.tileId)
        // The same launch carrying on keeps its line; a retry after Play now, or another game, starts afresh.
        foldcade.launchProgress.carryOn(route.tileId, title)
        foldcade.suppressSaveConflict = true
        foldcade.launchWork.job = foldcade.scope.launch {
            try {
                runBackendLaunch(title, platformId, route, fetching, generation, fresh, saveSyncDeclinedFor, retryStorageRestore)
            } finally {
                // Opened or not, a half-told download or sync is stale now. A sync's mark stays.
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    if (fetching) foldcade.shell.endDownload(libraryId, game.remoteKey)
                    foldcade.shell.settleActivity(libraryId, game.remoteKey)
                    foldcade.shell.settleActivity(route.saves.backendId, route.saves.remoteKey)
                    // A game that started shows the conflict when Foldcade is in front again.
                    if (foldcade.externalPlay.sessionId == null && libraryReturn == null) {
                        foldcade.suppressSaveConflict = false
                        // The screen that started the download may already be gone.
                        if (!isDestroyed && !isFinishing) refreshSaveConflict()
                        else foldcade.refreshSaveConflictOnSurvivor()
                    }
                }
            }
        }
    }

    /** Download, saves, then the player, for [launchBackendGame]. Each step that shows anything checks [generation]. */
    private suspend fun runBackendLaunch(
        title: String,
        platformId: String?,
        route: GameRoute,
        fetching: Boolean,
        generation: Int,
        fresh: Boolean,
        saveSyncDeclinedFor: String?,
        retryStorageRestore: Boolean,
    ) {
        val game = route.play
        val libraryId = game.backendId
        val id = route.tileId
        // Refresh before resolving: both the choice and its save path depend on core visibility.
        if (foldcade.mayOpenRetroArch(id, game.platformId, game)) foldcade.readRetroArchCores()
        val resolution = foldcade.playerResolution(id, game.platformId, game = game)
        val players = listOfNotNull(resolution.player)
        val installedPackage = { player: Player ->
            player.packageNames.firstOrNull { name ->
                runCatching { packageManager.getPackageInfo(name, 0) }.isSuccess
            }
        }
        // Say so before a download that could take minutes, not after it.
        val plan = planLaunch(players, installedPackage = installedPackage)
        val missing = plan as? GameLaunch.Missing
        if (missing != null || players.isEmpty()) {
            val name = resolution.missingChoice(game.platformId)?.label ?: missing?.playerName
            withContext(Dispatchers.Main.immediate) {
                if (fetching) foldcade.shell.endDownload(libraryId, game.remoteKey)
                if (launchCurrent(generation)) {
                    if (name == null) showNoCompatiblePlayer()
                    else showMissing(name,
                        foldcade.plugins.playersFor(game.platformId).sortedBy(::playerRank).map { it.displayName }.distinct() - name, game)
                }
            }
            return
        }
        // RetroArch's core and storage, also before a download.
        val installed = plan as? GameLaunch.Installed
        val first = installed?.player
        if (first != null && withContext(Dispatchers.Main.immediate) {
                !launchCurrent(generation) || playerUpdating(first.packageNames.singleOrNull())
            }) return
        if (first is RecompPlayer && !withContext(Dispatchers.Main.immediate) {
                launchCurrent(generation) && recompTopAvailable(first)
            }) return
        if (first != null) grantPlayerFiles(first, generation)
        if (first is RetroArchPlayer) {
            val retry = { launchBackendGame(title, platformId, route) }
            if (retroArchHeld(first, generation, id, readCores = false, retry = retry)) {
                if (fetching) withContext(Dispatchers.Main.immediate) { foldcade.shell.endDownload(libraryId, game.remoteKey) }
                return
            }
        }
        // Fractal's first-play note explains the very setting we can turn on before play.
        val gamePad = first is FractalPlayer
        if (gamePad) applySaveSetting(first, installed.packageName, saveSyncDeclinedFor, route.servers.isNotEmpty())
        if (first != null && withContext(Dispatchers.Main.immediate) {
                firstPlayHeld(first, generation, id) { launchBackendGame(title, platformId, route, fresh, saveSyncDeclinedFor, retryStorageRestore) }
            }) {
            if (fetching) withContext(Dispatchers.Main.immediate) { foldcade.shell.endDownload(libraryId, game.remoteKey) }
            return
        }
        // Auto-link before either the sync check or save preparation can see an unbound player.
        val peanuts = (first as? PeanutsRecompPlayer)?.resolveGame(game)
        val profile = peanuts?.takeUnless { it.nativeFile }?.title
        val builds = if (profile != null) foldcade.refreshPeanuts(first) else null
        if (first is SaveFolderHolder && first !is PeanutsRecompPlayer && first !is HokkaidoPlayer && !first.hasSaveFolder()) foldcade.findPlayerSaveFolders()
        // Eden's keys and firmware need its discovered folder, also before a download.
        if (first != null && installedEdenPackage(first, ::packageInstalled) != null) {
            try {
                if (edenHeld(first, generation, libraryId, game.remoteKey)) {
                    if (fetching) withContext(Dispatchers.Main.immediate) { foldcade.shell.endDownload(libraryId, game.remoteKey) }
                    return
                }
            } catch (cancelled: CancellationException) {
                // ensureLocal's finally never runs, so a RemoteOnly pulse would stay on.
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    if (fetching) foldcade.shell.endDownload(libraryId, game.remoteKey)
                }
                throw cancelled
            }
        }
        if (first is HostedSaveFolder) {
            foldcade.refreshHostedFolders()
            foldcade.routeSaveFolder(first)
        }
        if (first is SaveFolderHolder && first.checksProviderSaveRoot &&
            !first.hasSaveFolder() && saveSyncForLaunch(first, saveSyncDeclinedFor)) {
            // A revoked provider grant is a Fix, even before the generic folder offer or ROM download.
            foldcade.refreshSaveProtection(first)
            val lost = foldcade.saveProtection.incidents().firstOrNull {
                it.playerKey == first.saveFolderId() && it.kind == IncidentKind.LostAccess && it.blocksLaunch
            }
            if (lost != null) {
                withContext(Dispatchers.Main.immediate) {
                    if (fetching) foldcade.shell.endDownload(libraryId, game.remoteKey)
                    if (launchCurrent(generation)) {
                        val pending = PendingBackendLaunch(title, platformId, route, first.id, launchScreen, fresh)
                        showSaveNotPlaced(title, pending, SaveProtectionStop(lost))
                    }
                }
                return
            }
        }
        // Prepared containers without a known title open by path and have no safe account mapping.
        val canSync = first !is PeanutsRecompPlayer || peanuts?.title != null
        val setting = installed?.takeUnless { gamePad }?.let {
            applySaveSetting(it.player, it.packageName, saveSyncDeclinedFor, route.servers.isNotEmpty())
        }
        val slotReady = foldcade.awaitSaveSlot(installed?.packageName)
        // Defer Dolphin's launch setup check until the disc is known. A revision can override a global raw card.
        val syncState = if (slotReady && canSync && first is SaveFolderHolder && first !is DolphinPlayer && first.hasSaveFolder()) {
            val folder = foldcade.playerSaveFolder(first)
            if (folder != null) withContext(Dispatchers.IO) { foldcade.playerSaves.saveSync(first, folder) } else null
        } else null
        val offer = first?.takeIf { slotReady && canSync }?.let { saveLaunchOffer(it, route.servers.isNotEmpty(), saveSyncDeclinedFor, syncState, setting) }
        val declinedFor = if (offer == null) saveSyncDeclinedFor else {
            val answer = withContext(Dispatchers.Main.immediate) {
                foldcade.launchWork.awaitSaveOffer(generation, endDownload = {
                    if (fetching) foldcade.shell.endDownload(libraryId, game.remoteKey)
                }) {
                    val pending = PendingBackendLaunch(title, platformId, route, first.id, launchScreen, fresh)
                    when (offer) {
                        SaveLaunchOffer.Folder -> {
                            askSaveFolder(pending)
                            SaveLaunchContinuation.Cancel
                        }
                        is SaveLaunchOffer.Setup -> askSaveSetup(first, installed.packageName, offer, pending)
                    }
                }
            }
            if (answer !is SaveLaunchContinuation.Launch) return
            answer.declinedFor
        }
        val local = try {
            LaunchTrace.span("ensureLocal") { foldcade.plugins.ensureLocal(libraryId, game) }.also {
                withContext(Dispatchers.Main.immediate) { foldcade.shell.noteOnDevice(libraryId, game.remoteKey) }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (fatal: VirtualMachineError) {
            throw fatal
        } catch (failure: Exception) {
            withContext(Dispatchers.Main.immediate) {
                if (launchCurrent(generation) && !holdForGameFiles(game, fresh)) {
                    showDownloadFailed(title, game, failure, fresh)
                }
            }
            return
        } finally {
            if (fetching) {
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    foldcade.shell.endDownload(libraryId, game.remoteKey)
                }
            }
        }
        if (first != null && withContext(Dispatchers.Main.immediate) {
                gameFolderHeld(first, local, generation, id) { launchBackendGame(title, platformId, route, fresh, declinedFor, retryStorageRestore) }
            }) return
        if (first is RecompPlayer) {
            if (first !is SaveFolderHolder || !canSync) {
                startRecomp(id, title, game, first, local, generation)
                return
            }
            // Installation needs the downloaded files. Check before writing a save into this root.
            val steps = playerSetupSteps(first, local)
            if (steps != null) {
                withContext(Dispatchers.Main.immediate) {
                    if (launchCurrent(generation)) showPlayerSetup(first.id, steps, returnTo = route.tileId)
                }
                return
            }
        }
        val target = if (plan is GameLaunch.Installed && local is LaunchTarget.ContentUri) {
            plan.player.fileTarget(local, plan.packageName, ::playerFiles, foldcade.sharedPaths::target) ?: run {
                withContext(Dispatchers.Main.immediate) {
                    if (launchCurrent(generation)) {
                        foldcade.shell.showDialog(noSharedPathDialog(plan.player.displayName, hostScreen()))
                    }
                }
                return
            }
        } else {
            local
        }
        if (plan is GameLaunch.Installed && plan.player is DualScreenPlayer && target is LaunchTarget.SharedFile) {
            try { plan.player.validatePath(target.path) } catch (error: PluginException) {
                withContext(Dispatchers.Main.immediate) {
                    if (launchCurrent(generation)) foldcade.shell.present(playerNotice(plan.player.displayName, error.message ?: Copy.missingPlayerBody, hostScreen()))
                }
                return
            }
        }
        // Saves go into the player's folder before it starts, and come back when it returns.
        var owner = route.saves
        var saveBaseline: app.foldcade.language.ProbeSnapshot? = null
        var edenSession: EdenSaveSession? = null
        var skipSaveReturn = false
        val unleashedSaveSetup = (syncState as? SaveSyncState.NeedsSetup)?.steps.takeIf {
            plan is GameLaunch.Installed && plan.player is UnleashedRecompPlayer
        }
        val spots = if (plan is GameLaunch.Installed && unleashedSaveSetup == null) {
            try {
                val prepared = foldcade.launchWork.prepareFiles(
                    generation, game,
                    saves = {
                        try {
                            LaunchTrace.span("saves") { prepareSaves(route, plan.player, local, declinedFor,
                                saveProbePackage(
                                    plan.player, game, target, setOf(plan.packageName),
                                    ::playerFiles, foldcade.sharedPaths::target,
                                ),
                                retryStorageRestore = retryStorageRestore, slotReady = slotReady, slotPackage = plan.packageName) }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: SaveNotPlaced) {
                            throw failure
                        } catch (failure: Exception) {
                            if (plan.player is DualScreenPlayer || plan.player is HokkaidoPlayer || plan.player is Swap2NativePlayer || plan.player is PeanutsRecompPlayer || (plan.player is UnleashedRecompPlayer && plan.player.hasSaveFolder())) {
                                throw SaveNotPlaced().apply { initCause(failure) }
                            }
                            // The player keeps its own save. Firmware still runs before play.
                            PreparedLaunch(local, emptyList(), route.saves)
                        }
                    },
                    firmware = { firmwareTarget, backendId -> prepareFirmwareFiles(plan.player, game, firmwareTarget, generation, backendId) },
                ) ?: return
                owner = prepared.owner ?: owner
                saveBaseline = prepared.baseline
                edenSession = prepared.edenSession
                skipSaveReturn = prepared.skipSaveReturn
                prepared.spots
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (fatal: VirtualMachineError) {
                throw fatal
            } catch (failure: SaveNotPlaced) {
                withContext(Dispatchers.Main.immediate) {
                    if (launchCurrent(generation)) {
                        val pending = unresolvedSaveHold(failure) { PendingBackendLaunch(title, platformId, route, plan.player.id, launchScreen, fresh) }
                        showSaveNotPlaced(title, pending, failure)
                    }
                }
                return
            }
        } else {
            emptyList()
        }
        if (plan is GameLaunch.Installed && plan.player is DualScreenPlayer && !confirmDsSave(plan.player.app, owner, generation)) return
        // A player that still needs its own setup, such as firmware, does not start.
        suspend fun libraryReturn(player: Player, startedAt: Long): LibraryReturn? {
            if (skipSaveReturn || unleashedSaveSetup != null) return null
            if (player is HokkaidoPlayer && edenSession == null && spots.isEmpty()) return null
            if (player is PeanutsRecompPlayer && spots.isEmpty()) return null
            val bypass = !saveSyncForLaunch(player, declinedFor)
            return LibraryReturn(
                owner.backendId, owner, player, spots, target.saveReadUri(), saveBaseline, bypass,
                preserveAsBackup = bypass && foldcade.saveIncidentCopies.beginUnprotected(owner, player),
                sessionStartedAtMillis = startedAt,
                edenSession = edenSession,
                firstLink = if (bypass) foldcade.saveIncidentCopies.firstLinkSession(owner, player) else null,
            )
        }
        if (plan is GameLaunch.Installed && plan.player is RecompPlayer) {
            val syncing = syncState == SaveSyncState.Syncing && owner in route.servers && spots.isNotEmpty() &&
                saveSyncForLaunch(plan.player, declinedFor) && !skipSaveReturn
            startRecomp(id, title, game, plan.player, target, generation, profile, builds, syncing,
                (syncState as? SaveSyncState.NeedsSetup)?.steps, onServer = route.servers.isNotEmpty()) { startedAt ->
                libraryReturn(plan.player, startedAt)
            }
            return
        }
        if (plan is GameLaunch.Installed) {
            val steps = playerSetupSteps(plan.player)
            if (steps != null) {
                withContext(Dispatchers.Main.immediate) {
                    if (launchCurrent(generation)) showPlayerSetup(plan.player.id, steps, returnTo = route.tileId)
                }
                return
            }
        }
        val playerIntent = if (plan is GameLaunch.Installed) {
            try {
                plan.player.launchIntent(LaunchRequest(game, target, plan.packageName)).let { foldcade.startIntent(plan.player, it, fresh = fresh) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (fatal: VirtualMachineError) {
                throw fatal
            } catch (refused: PluginException) {
                // The player is installed but can't start this file, as Xendroid+ with a zip: say why, as a local game does.
                withContext(Dispatchers.Main.immediate) {
                    if (launchCurrent(generation)) foldcade.shell.present(
                        playerNotice(plan.player.displayName, refused.message ?: Copy.missingPlayerBody, hostScreen()),
                    )
                }
                return
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }
        val installedIntent = playerIntent?.toStartIntent(foldcade.rommFolderAuthority)
        val taking = { when (plan) {
            is GameLaunch.Installed -> if (installedIntent != null) startPanels(plan.player.occupiesBothDisplays) else emptySet()
            is GameLaunch.Dummy -> startPanels(false)
            else -> emptySet()
        } }
        LaunchTrace.mark("ready to start")
        whenLit(taking) {
            withContext(Dispatchers.Main.immediate) {
                if (!launchCurrent(generation)) return@withContext
                when (plan) {
                    is GameLaunch.Dummy -> openContent(
                        id,
                        title,
                        platformId,
                        plan.uri,
                        occupiesBoth = false,
                    )
                    is GameLaunch.Installed -> if (installedIntent != null) {
                        val startedAt = System.currentTimeMillis()
                        val activityGrant = markGameActivity(installedIntent, plan.player)
                        val fromBackground = sendingFromBackground()
                        val started = startExternal(
                            id,
                            title,
                            game.platformId,
                            plan.player.occupiesBothDisplays,
                            installedIntent,
                            noteStart = { playerIntent?.let { foldcade.noteStarted(plan.player, it) } == true },
                            bottomScreenHint = plan.player.bottomScreenHint(foldcade.shell.model),
                        )
                        if (started) {
                            foldcade.launchProgress.step(LaunchStep.Opening, plan.player.displayName)
                            noteVersionOpened(game, local)
                            foldcade.notePlayerChoiceLaunch(id, game.platformId, resolution, game)
                            val saves = libraryReturn(plan.player, startedAt)
                            if (saves != null) rememberReturn(saves)
                            noteRunning(id, title, game.platformId, plan.player, playerIntent, installedIntent, saves, activityGrant,
                                fromBackground = fromBackground)
                        }
                    } else if (launchCurrent(generation)) {
                        showMissing(plan.player.displayName, emptyList())
                    }
                    is GameLaunch.Missing -> if (launchCurrent(generation)) {
                        showMissing(plan.playerName, plan.alsoRuns, game)
                    }
                    GameLaunch.NotAFile -> foldcade.retryLibrary()
                }
            }
        }
    }

    private suspend fun startRecomp(
        id: String,
        title: String,
        game: Game,
        player: RecompPlayer,
        target: LaunchTarget?,
        generation: Int,
        profile: PeanutsTitle? = null,
        builds: Set<String>? = null,
        syncing: Boolean = false,
        saveSetup: String? = null,
        onServer: Boolean = false,
        returnForStart: suspend (Long) -> LibraryReturn? = { null },
    ) {
        val entry = player.entry
        // A port that opens games by path gets the file's shared-storage path when it has one.
        val handed = (target as? LaunchTarget.ContentUri)?.takeIf { entry.handoff == RecompHandoff.FILE_PATH }
            ?.let { foldcade.sharedPaths.target(it.uri) } ?: target
        val planned = withContext(Dispatchers.Main.immediate) {
            if (!launchCurrent(generation) || !recompTopAvailable(player)) return@withContext null
            val plan = planPlayerLaunch(
                player, game, handed, installedPackages(player.packageNames),
                anotherBothPanelRunning = false, closeConfirmed = false,
                saveFolderSettled = true,
            )
            when (plan) {
                is PlayerLaunch.Ready -> plan
                is PlayerLaunch.Blocked -> {
                    if (plan.block == LaunchBlock.NoLocalFile) foldcade.shell.present(noFileDialog(hostScreen()))
                    else showMissing(player.displayName, emptyList())
                    null
                }
            }
        } ?: return
        val isPeanuts = player.id == PEANUTS_PLAYER
        if (isPeanuts && profile == null && planned.intent.componentClass == entry.mainActivity) {
            withContext(Dispatchers.Main.immediate) {
                if (launchCurrent(generation)) foldcade.shell.present(playerNotice(player.displayName,
                    "Add the game from a folder on this device or SD card so Peanuts can open it.", hostScreen()))
            }
            return
        }
        val home = profile != null && profile.titleId !in builds.orEmpty()
        val ready = if (profile != null && !home) {
            planned.copy(intent = player.peanutsLaunch(LaunchRequest(game, requireNotNull(handed), entry.packageId), profile))
        } else handed?.takeIf { entry.handoff == RecompHandoff.GAME_URI }?.saveReadUri()?.let { uri ->
            withContext(Dispatchers.IO) { runCatching { recompRomSha1(contentResolver, Uri.parse(uri)) }.getOrNull() }
        }?.let { sha1 ->
            planned.copy(intent = player.launchIntent(LaunchRequest(game, requireNotNull(handed), planned.intent.packageName), sha1))
        } ?: planned
        if (!withContext(Dispatchers.Main.immediate) { launchCurrent(generation) }) return
        val rom = requireNotNull(target)
        val savesFolder = if (home && onServer && saveSetup != null && isPeanuts)
            foldcade.playerSaveFolder(player)?.let { folderDocumentId(it).recompStorageLabel() } else null
        val saveNotice = (player as? PeanutsRecompPlayer)?.saveNotice(onServer, syncing, saveSetup, guided = savesFolder != null)
        val guidance = if (home) {
            val stage = builds?.isEmpty() == true && withContext(Dispatchers.Main.immediate) {
                foldcade.shell.model.signedIn.any { it.pluginId == RommCredentials.PLUGIN_ID }
            }
            var failed = false
            val files = if (stage) stagePeanutsFiles(game) { failed = true } else null
            foldcade.notifyPeanutsRoots()
            val path = (handed as? LaunchTarget.SharedFile)?.path
            val downloads = foldcade.peanutsDownloads()?.takeIf { builds != null && path?.startsWith("$it/") == true }
            val folder = path?.substringBeforeLast('/')?.recompStorageLabel()
            entry.guidance(portName = title).copy(
                rom = peanutsHomeGuide(profile.name, profile.updates, downloads != null, folder, files?.firmware, failed,
                    setUp = !builds.isNullOrEmpty(), savesFolder = savesFolder),
                saveWarning = PEANUTS_KEYS_WARNING.takeIf { files?.checkKeys == true },
                saves = saveNotice ?: if (syncing) "Saves sync with RomM." else "",
            )
        } else if (isPeanuts) {
            // The player just chose Play without syncing. Only a folder Peanuts hasn't used yet needs telling.
            saveNotice?.takeIf { profile != null && (saveSetup != null || (player as? PeanutsRecompPlayer)?.hasSaveFolder() != true) }
                ?.let { entry.guidance(portName = title).copy(rom = "", saves = it, saveWarning = null) }
        } else if (entry.romFolder == null || entry.romRating == RecompRomRating.PICKER) {
            val guide = recompPickerGuidance(player, rom)
            if (player is UnleashedRecompPlayer && player.hasSaveFolder()) {
                guide.copy(rom = "Choose Launch game in Unleashed Recomp.",
                    saves = when {
                        syncing -> "Save sync uses the game files folder you allowed in Foldcade."
                        saveSetup != null -> "Save sync is paused. $saveSetup"
                        else -> "Save sync was skipped for this launch."
                    })
            } else guide
        } else {
            prepareRecompRom(player, game, rom, generation) ?: return
        }
        val beside = guidance?.takeUnless { entry.usesSecondaryDisplay }
        val canGuide = withContext(Dispatchers.Main.immediate) { canShowRecompGuide(player) }
        if (guidance != null && !canGuide && !withContext(Dispatchers.Main.immediate) {
                launchCurrent(generation) && confirmRecomp(title, guidance)
            }) return

        whenLit({ setOf(Panel.Top, Panel.Bottom) }) {
            withContext(Dispatchers.Main.immediate) {
                if (!launchCurrent(generation) || !recompTopAvailable(player)) return@withContext
                val intent = if (home) packageManager.getLaunchIntentForPackage(entry.packageId) else ready.intent.toAndroidIntent().apply {
                    if (action == Intent.ACTION_VIEW) {
                        // Resolve the file receiver declared by this installed package.
                        component = null
                        setPackage(entry.packageId)
                    }
                }.takeIf { packageManager.resolveActivity(it, PackageManager.MATCH_DEFAULT_ONLY) != null }
                    ?: packageManager.getLaunchIntentForPackage(entry.packageId)
                    ?: packageManager.getLeanbackLaunchIntentForPackage(entry.packageId)
                // Checked again here: the app may have been replaced while the panels woke.
                if (intent == null || !packageInstalled(entry.packageId)) {
                    showMissing(player.displayName, emptyList())
                    return@withContext
                }
                // The lower display may have been taken while the panels were waking.
                if (guidance != null && canGuide && !canShowRecompGuide(player) && !confirmRecomp(title, guidance)) return@withContext
                if (!launchCurrent(generation) || foldcade.store.session.topApp != null) return@withContext
                clearPendingLaunch()
                foldcade.music.onExternalLaunch()
                try {
                    val startedAt = System.currentTimeMillis()
                    val fromBackground = sendingFromBackground()
                    if (startExternal(
                            id, title, game.platformId, false, intent,
                            primary = true,
                            keepsBottomLit = true,
                            runningApp = (launchSubject?.takeIf { it.title == title } ?: RunningApp(title))
                                .copy(packageName = entry.packageId, recompGuidance = beside),
                        )) {
                        foldcade.launchProgress.step(LaunchStep.Opening, player.displayName)
                        if (player is PeanutsRecompPlayer) foldcade.noteStarted(player, ready.intent)
                        if (profile != null || intent.action == Intent.ACTION_VIEW) noteVersionOpened(game, target)
                        if (beside != null) foldcade.commandCenter.touch(Panel.Bottom)
                        foldcade.notePlayerChoiceLaunch(id, game.platformId,
                            foldcade.playerResolution(id, game.platformId, game = game).copy(player = player), game)
                        val saves = returnForStart(startedAt)
                        if (saves != null) rememberReturn(saves)
                        noteRunning(id, title, game.platformId, player, ready.intent, intent, saves, null,
                            recompGuidance = beside, fromBackground = fromBackground)
                    }
                } catch (failure: RuntimeException) {
                    foldcade.store.update { it.clearIfCurrent(Panel.Top, id) }
                    Log.w("Foldcade", "Could not open ${player.displayName}", failure)
                    showMissing(player.displayName, emptyList())
                }
            }
        }
    }

    private suspend fun stagePeanutsFiles(game: Game, onFailure: () -> Unit): PeanutsFiles? {
        foldcade.launchProgress.step(LaunchStep.PeanutsSetup)
        val progress = TileDownload(foldcade.shell, game.backendId, game.remoteKey)
        return try {
            foldcade.peanutsSetup.prepare(onFailure, progress::onStep)
        } finally {
            withContext(NonCancellable) { progress.finish() }
        }
    }

    private fun recompTopAvailable(player: RecompPlayer): Boolean {
        if (foldcade.store.session.topApp == null) return true
        foldcade.shell.present(playerNotice(player.displayName,
            "Press Home on the top screen, then select this game again.", hostScreen()))
        return false
    }

    private fun canShowRecompGuide(player: RecompPlayer): Boolean {
        val session = foldcade.store.session
        val bottomId = displays.assignment(session.defaultDisplayIsTop).bottomDisplayId ?: return false
        return !player.entry.usesSecondaryDisplay && session.bottomApp == null && foldcade.homeOnDisplay(bottomId) != null
    }

    private suspend fun confirmRecomp(title: String, guide: RecompGuidance): Boolean =
        launchPrompt(
            title,
            listOfNotNull(guide.saveWarning, guide.signerWarning, guide.rom, guide.saves).filter { it.isNotBlank() }.joinToString("\n\n"),
            listOf(DialogButton.PlayRecomp),
        ) == DialogButton.PlayRecomp

    private fun recompPickerGuidance(player: RecompPlayer, target: LaunchTarget): RecompGuidance {
        val path = target.saveReadUri()?.let(foldcade.sharedPaths::pathFor)
        return player.entry.guidance(path?.recompStorageLabel(), portName = player.displayName)
    }

    private suspend fun prepareRecompRom(player: RecompPlayer, game: Game, target: LaunchTarget, generation: Int): RecompGuidance? {
        val entry = player.entry
        val manual = entry.guidance()
        suspend fun place(): RecompRomPlacement.Result {
            withContext(Dispatchers.Main.immediate) { foldcade.shell.noteRecompCopy(game, copying = true) }
            return try {
                foldcade.recompPlacement.prepare(player.id, target, entry.sha1, entry.md5)
            } finally {
                withContext(NonCancellable + Dispatchers.Main.immediate) { foldcade.shell.noteRecompCopy(game, copying = false) }
            }
        }
        var result = place()
        var rejectedFolder = false
        while (result == RecompRomPlacement.Result.NeedsFolder) {
            val choice = withContext(Dispatchers.Main.immediate) {
                if (!launchCurrent(generation)) return@withContext DialogButton.NotNow
                val access = requireNotNull(manual.folderAccess)
                val body = if (rejectedFolder) "Foldcade couldn’t use that folder. $access" else access
                val actions = buildList {
                    add(DialogButton.ChooseRomFolder)
                    add(DialogButton.OpenRecomp)
                    if (entry.romRating == RecompRomRating.AUTO &&
                        !(foldcade.deviceControl.apps && playerFiles(entry.packageId))) add(DialogButton.ThorFileAccess)
                }
                launchPrompt(entry.title, body, actions)
            }
            when (choice) {
                DialogButton.OpenRecomp -> return manual
                DialogButton.ThorFileAccess -> withContext(Dispatchers.Main.immediate) {
                    if (launchCurrent(generation)) {
                        if (foldcade.deviceControl.grant(AppAccess.Files, entry.packageId)) {
                            if (launchCurrent(generation)) grantedFiles = generation to entry.packageId
                            return@withContext
                        }
                        val settings = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.fromParts("package", entry.packageId, null))
                        launchRecompSetupActivity(settings)
                    }
                }
                DialogButton.ChooseRomFolder -> {
                    val tree = withContext(Dispatchers.Main.immediate) {
                        if (!launchCurrent(generation)) null else pickRecompFolder(player)
                    } ?: continue
                    rejectedFolder = !foldcade.recompPlacement.recordGrant(player.id, tree)
                    if (!rejectedFolder) result = place()
                }
                else -> return null
            }
        }
        return when (result) {
            is RecompRomPlacement.Result.Placed -> entry.guidance(result.location.substringBeforeLast('/').recompStorageLabel())
            RecompRomPlacement.Result.IncompatibleRom -> {
                withContext(Dispatchers.Main.immediate) {
                    if (launchCurrent(generation)) foldcade.shell.present(playerNotice(
                        entry.title, "This file doesn’t match a ROM supported by ${entry.title}. Use ${foldcade.shell.openWithShortcut()} to choose another player.", hostScreen(),
                    ))
                }
                null
            }
            else -> withContext(Dispatchers.Main.immediate) {
                if (launchCurrent(generation) && launchPrompt(
                        entry.title, requireNotNull(manual.placementFailure), listOf(DialogButton.OpenRecomp),
                    ) == DialogButton.OpenRecomp
                ) manual else null
            }
        }
    }

    private suspend fun pickRecompFolder(player: RecompPlayer): Uri? {
        val request = foldcade.recompPlacement.pickerIntent(player.id) ?: return null
        return launchRecompSetupActivity(request)?.takeIf { it.resultCode == Activity.RESULT_OK }?.data?.data
    }

    private suspend fun launchRecompSetupActivity(intent: Intent): ActivityResult? {
        if (recompSetupResult != null) return null
        val pending = CompletableDeferred<ActivityResult>()
        recompSetupResult = pending
        try {
            recompSetupActivity.launch(intent)
        } catch (_: ActivityNotFoundException) {
            recompSetupResult = null
            foldcade.shell.present(playerNotice("Setup unavailable", "Android couldn’t open this setup screen.", hostScreen()))
            return null
        }
        return pending.await()
    }

    private suspend fun confirmDsSave(ds: DsApp, game: Game, generation: Int): Boolean {
        if (game.backendId != RommCredentials.PLUGIN_ID) return true
        val origin = foldcade.store.rommOrigin() ?: return true
        val key = "${ds.id}.save:$origin:${game.remoteKey}"
        if (foldcade.store.firstPlayNoteSeen(key)) return true
        // The held set can omit other emulators' slots. Check the server before starting an empty cartridge.
        val slots = try {
            val held = foldcade.plugins.saves(game.backendId, game).slots.map { it.slot }
            if (ds.slot in held) return true
            val listed = kotlinx.coroutines.withTimeoutOrNull(5000L) {
                app.foldcade.plugins.romm.rommRepairSaves(foldcade.plugins.library(game.backendId), game, origin).map { it.slot }
            }
            listed ?: held.takeIf(ds::needsSeparateSaveNotice)
        } catch (cancelled: CancellationException) { throw cancelled }
          catch (_: Exception) { null }
        if (slots != null && !ds.needsSeparateSaveNotice(slots)) return true
        val body = if (slots == null) "Foldcade couldn’t check RomM. If another emulator has a save for this game, ${ds.title} starts its own instead."
            else if (ds == DsApp.Retro) "Your other saves stay in RomM. RetroDS starts a separate save for this game. To keep playing one of them, choose Not now and pick it under Y › Saves."
            else "Your RomM save stays with the other emulator. ${ds.title} starts a separate save for this game. To keep playing that save, choose Not now and pick the other emulator under Y › Open with."
        return withContext(Dispatchers.Main.immediate) {
            val play = launchCurrent(generation) && launchPrompt("${ds.title} uses its own save", body, listOf(DialogButton.Play)) == DialogButton.Play
            if (play && slots != null) foldcade.store.setFirstPlayNoteSeen(key)
            play
        }
    }

    private suspend fun launchPrompt(
        title: String, body: String, actions: List<DialogButton>,
    ): DialogButton {
        val prompt = recompSetupDialog(title, body, actions, hostScreen(), java.util.UUID.randomUUID().toString())
        return awaitLaunchDialog(prompt, DialogButton.NotNow)
    }

    private suspend fun awaitLaunchDialog(
        dialog: DialogState, dismissed: DialogButton = DialogButton.Dismiss,
    ): DialogButton = kotlinx.coroutines.coroutineScope {
        val prompt = if (dialog.kind == DialogKind.RecompSetup) dialog else
            dialog.copy(kind = DialogKind.RecompSetup, holdsLaunch = true, subject = java.util.UUID.randomUUID().toString())
        if (!foldcade.shell.present(prompt)) return@coroutineScope dismissed
        val answer = CompletableDeferred<DialogButton>()
        foldcade.launchAsk = requireNotNull(prompt.subject) to answer
        val replaced = launch(Dispatchers.Main) {
            snapshotFlow { foldcade.shell.model.dialog?.subject }.first { it != prompt.subject }
            answer.complete(dismissed)
        }
        try {
            answer.await()
        } finally {
            replaced.cancel()
            if (foldcade.launchAsk?.second === answer) foldcade.launchAsk = null
            if (foldcade.shell.model.dialog?.subject == prompt.subject) foldcade.shell.dismissDialog()
        }
    }

    /**
     * Every run now, when a start sent now likely never reaches its player ([app.foldcade.startSentFromBackground]),
     * so [noteRunning] can keep a run that player already held. Null when the start goes ahead as usual.
     */
    private fun sendingFromBackground(): Map<String, RunningGame>? =
        foldcade.runningGames.snapshot().takeIf {
            startSentFromBackground(foldcade.visibleActivities.any || lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED),
                holdsHomeRole = getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME))
        }

    /**
     * Records a successful start using the intent the player can resume. A start sent while no Foldcade
     * screen was visible ([fromBackground], the runs before it) is likely aborted: the player keeps the run
     * it already held, or only the replacement guard ([RunningGames.guardBackgroundStart]).
     */
    private fun noteRunning(
        id: String,
        title: String,
        platformId: String?,
        player: Player,
        playerIntent: app.foldcade.api.plugin.PlayerIntent,
        intent: Intent,
        saves: LibraryReturn?,
        activityGrant: GameActivityGrant?,
        recompGuidance: RecompGuidance? = null,
        fromBackground: Map<String, RunningGame>?,
        gameUri: String? = null,
    ) {
        val launchFlags = playerIntent.flags
        val started = foldcade.launchWork.retroArchCore?.installedIntent(playerIntent)
            ?.takeIf { it != playerIntent }?.toStartIntent(foldcade.rommFolderAuthority) ?: intent
        val pkg = started.component?.packageName ?: return
        if (pkg == packageName) return
        if (fromBackground != null) {
            foldcade.runningGames.guardBackgroundStart(pkg, fromBackground[pkg])
            return
        }
        val confirmedGrant = activityGrant?.takeIf { it.heldByPlayer(this) == true }
        val canResume = player is ApkMoonlightPlayer || resumable(packageManager.getLaunchIntentForPackage(pkg)?.component?.className, started.component?.className, launchFlags)
        if (!canResume && !(foldcade.deviceControl.apps && player.emulatesIn(pkg))) {
            foldcade.runningGames.noteHolding(pkg, activityGrant = confirmedGrant)
            return
        }
        // Where the game landed, which may not be where it was asked for when that screen was busy.
        val panel = landedPanel() ?: if (player.occupiesBothDisplays) Panel.Top else launchScreen
        val movesBetweenScreens = LaunchFlag.MovesBetweenScreens in launchFlags
        val sameStartResumes = movesBetweenScreens || LaunchFlag.SameStartResumes in launchFlags || player is ApkMoonlightPlayer
        val resumeStart = if (sameStartResumes) Intent(started).apply {
            flags = resumeStartFlags(flags, launchFlags)
        } else null
        foldcade.runningGames.note(RunningGame(id, title, platformId, pkg, started.component?.className, panel,
            player.occupiesBothDisplays, System.currentTimeMillis(), saves, resumeStart,
            movesBetweenScreens = movesBetweenScreens, saveFolderKey = player.saveFolderId(), player = player,
            replacesInPlayer = LaunchFlag.ReplaceRunning in launchFlags,
            activityGrant = confirmedGrant, recompGuidance = recompGuidance, canResume = canResume,
            // The file the player was handed, when the start named one: a content link, or a shared path.
            gameUri = gameUri ?: playerIntent.dataUri))
    }

    private fun forgetClosedGameActivities(returned: RunningGame?) {
        for (packageName in foldcade.runningGames.packages()) {
            val grant = foldcade.runningGames.forPackage(packageName)?.activityGrant ?: continue
            if (grant.heldByPlayer(this) == false) foldcade.runningGames.forget(packageName)
            else if (returned?.activityGrant == grant) lifecycleScope.launch {
                // Home can resume before Android removes the finishing activity and its grant.
                delay(RESUME_CHECK_MS)
                if (foldcade.runningGames.forPackage(packageName)?.activityGrant == grant && grant.heldByPlayer(this@FoldcadeHomeActivity) == false) {
                    foldcade.runningGames.forget(packageName)
                    foldcade.storageHub.refresh()
                }
            }
        }
    }

    /** The screen the game just started is on. */
    private fun landedPanel(): Panel? = foldcade.externalPlay.displayId
        ?.let { displays.assignment(foldcade.store.session.defaultDisplayIsTop).panelFor(it) }

    /**
     * Brings back the game on tile [tileId] if it is still open in its player.
     * True when that start was sent, or is waiting on the read-back of the game's
     * last session, see [LaunchFlag.SameStartResumes]; if that start then cannot be
     * sent, [startAnew] launches the game as a new press would. Its player may have
     * closed since without Android saying so; the same start then opens the game anew.
     */
    private fun resumeRunning(
        tileId: String, title: String, platformId: String?, warned: Boolean = false,
        resumeFlycast: Boolean = false, startAnew: () -> Unit,
    ): Boolean {
        val running = foldcade.runningOn(tileId) ?: return false
        if (resumeFlycast && running.player !is FlycastPlayer) return false
        val check = foldcade.playerCheck(running.packageName)
        if (running.packageName in foldcade.closingPlayers) {
            foldcade.launchWork.keepGoing()
            return true
        }
        // A chosen save must load even when the old game is still paused behind Home.
        if (running.saveFolderKey?.let(foldcade.store::saveAwaitsLoad) == true) return false
        // A player that takes its game's start again as a resume gets that, see LaunchFlag.SameStartResumes.
        val front = running.resumeStart?.let(::Intent)
            ?: packageManager.getLaunchIntentForPackage(running.packageName)?.apply { flags = RESUME_FLAGS } ?: run {
            foldcade.runningGames.forget(running.packageName)
            return false
        }
        if (resumeFlycast) front.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        cancelLaunches()
        val generation = beginLaunch()
        // Going Home started a read-back that waits for the saves to settle while it holds the save flow. Coming
        // straight back calls it off before it reads anything, so this press does not wait for it.
        val readBack = running.saves?.let { saves ->
            foldcade.returnReadBacks[saves.storeKey]?.takeIf { it.sessionStartedAtMillis == saves.sessionStartedAtMillis }
        }?.takeIf { it.callOff() }
        if (readBack != null) LaunchTrace.mark("resume calls off the return read-back ${running.saves?.game?.remoteKey}")
        // Set once the game was brought back, or a fresh start took over its records, and only after that call
        // returned. Otherwise a read-back this press called off runs again, so the session before Home still
        // reaches the library.
        var handled = false
        foldcade.launchWork.job = foldcade.scope.launch {
          try {
            foldcade.saveFlow.withLock {
                check?.join()
                // This press's claim stops the read-back before it reads, even if it hasn't reached the lock yet:
                // the resumed run continues that session either way.
                val continueSession = readBack?.stopIfWanted() == true
                // A prior return can open an incident or clear a run while this press waits.
                val exited = try {
                    playerDiedAfterStart(running.startedAtMillis, foldcade.playerExitTimestamps(running.packageName))
                } catch (_: SecurityException) { false }
                whenLit({
                    if (running.player is RecompPlayer) setOf(Panel.Top, Panel.Bottom)
                    else startPanels(running.occupiesBoth, requested = running.panel)
                }) {
                    withContext(Dispatchers.Main.immediate) {
                        if (!launchCurrent(generation) || isDestroyed || isFinishing) return@withContext
                        val current = foldcade.runningOn(tileId)
                            ?.takeIf { it.packageName == running.packageName && it.startedAtMillis == running.startedAtMillis }
                        val grant = current?.activityGrant
                        val resume = gameActivityResume(exited, grant != null, grant?.heldByPlayer(this@FoldcadeHomeActivity), warned)
                        if (current == null || resume == GameActivityResume.Launch || current.saveFolderKey?.let(foldcade.store::saveAwaitsLoad) == true) {
                            if (current != null && resume == GameActivityResume.Launch) foldcade.runningGames.forget(current.packageName)
                            // A fresh start reads this game's outstanding records before it places a save.
                            startAnew()
                            handled = true
                            return@withContext
                        }
                        if (current.packageName in foldcade.closingPlayers || playerUpdating(current.packageName)) return@withContext
                        if (!current.canResume && !resumeFlycast) {
                            // The launcher would open a second copy. Ask before replacing the live game.
                            askRestart(tileId)
                            return@withContext
                        }
                        if (resume == GameActivityResume.Warn) {
                            if (foldcade.shell.present(resumeGameDialog(hostScreen(), current.player?.displayName))) {
                                pendingGameResume = {
                                    val run = foldcade.runningOn(tileId)
                                    if (run == null) startAnew()
                                    else if (run.startedAtMillis == current.startedAtMillis && run.packageName == current.packageName) {
                                        if (!resumeRunning(tileId, title, platformId, warned = true, startAnew = startAnew)) startAnew()
                                    }
                                }
                            }
                            return@withContext
                        }
                        if (resume == GameActivityResume.Resume) {
                            if (!sendResume(current, tileId, title, platformId, front, continueSession = continueSession)) startAnew()
                            handled = true
                            return@withContext
                        }
                        // A press from the other screen brings the same visible game forward.
                        val session = foldcade.store.session
                        val shown = Panel.entries.firstOrNull { panel -> session.externalOn(panel)?.id.let { it == tileId || it == current.tileId } }
                        if (shown != null) {
                            val assignment = displays.assignment(session.defaultDisplayIsTop)
                            val displayId = if (shown == Panel.Top) assignment.topDisplayId else assignment.bottomDisplayId
                            if (displayId != null) {
                                val resumed = rememberResume(current, continuing = true, continueSession = continueSession) {
                                    foldcade.shell.noteGameLaunched(tileId)
                                    startOnDisplay(front, displayId, multipleTask = false)
                                    true
                                }
                                if (!resumed) startAnew()
                                handled = true
                            }
                        } else {
                            if (!sendResume(current, tileId, title, platformId, front, continueSession = continueSession)) startAnew()
                            handled = true
                        }
                    }
                }
            }
          } finally {
            // Not brought back (a dialog, another press, a closing player): read the session before Home after all.
            // On Home's thread, as every return read-back starts: it notes the run the press left behind. A newer
            // press that replaced this one claims the read-back on that thread first, and then it is that press's.
            if (readBack != null && !handled && readBack.withdraw()) {
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    if (!readBack.wanted) running.saves?.let { reconcile(it) }
                }
            }
          }
        }
        return true
    }

    /**
     * Sends [front], which brings back [running], and notes the resumed return. [continueSession]: the return's
     * read-back was called off, so this run continues the session before Home.
     */
    private suspend fun sendResume(running: RunningGame, tileId: String, title: String, platformId: String?, front: Intent, panel: Panel = running.panel,
        continueSession: Boolean = false): Boolean {
        foldcade.music.onExternalLaunch()
        launchScreen = panel
        launchSubject = foldcade.shell.focusedRunningApp()
        val recomp = running.player as? RecompPlayer
        if (recomp != null && foldcade.store.session.topApp != null) return false
        val sentAt = System.currentTimeMillis()
        val started = rememberResume(running, continuing = false, continueSession = continueSession) {
            startExternal(tileId, title, platformId ?: running.platformId, running.occupiesBoth, front, resume = true,
                primary = recomp != null, keepsBottomLit = recomp != null,
                bottomScreenHint = running.player?.bottomScreenHint(foldcade.shell.model),
                runningApp = recomp?.let { (launchSubject?.takeIf { it.title == title } ?: RunningApp(title))
                    .copy(packageName = running.packageName, recompGuidance = running.recompGuidance) },
            )
        }
        if (started && running.resumeStart == null) {
            checkLauncherResume(running, sentAt, front.component?.className)
        }
        return started
    }

    /** Caller holds saveFlow, so an older read-back cannot clear the resumed record. */
    private suspend fun rememberResume(running: RunningGame, continuing: Boolean, continueSession: Boolean = false,
        start: () -> Boolean): Boolean = withContext(NonCancellable) {
        // A same-start intent can boot a closed game, so measure before sending it.
        val startedAt = if (continuing) null else System.currentTimeMillis()
        val resumed = try {
            foldcade.saveIncidentCopies.resume(running, sessionStartedAtMillis = startedAt, continueSession = continueSession, start = start)
        } catch (_: ActivityNotFoundException) {
            foldcade.runningGames.forget(running.packageName)
            null
        } ?: return@withContext false
        val pending = resumed.saves
        if (pending != null) {
            if (continuing) {
                val assignment = displays.assignment(foldcade.store.session.defaultDisplayIsTop)
                val homes = assignment.allIds().mapNotNull(foldcade::homeOnDisplay)
                // A return read-back stamps an end on the run's copy, so a continued session is matched by its record.
                fun holds(home: FoldcadeHomeActivity) = home.libraryReturn == running.saves ||
                    continueSession && home.libraryReturn.isSessionOf(pending)
                val held = homes.filter(::holds)
                held.forEach { home -> home.libraryReturn = pending }
                // A called-off read-back's Home already let its return go. The continued session needs one again,
                // as an ordinary resume sets it below, or its next return would wait for recovery. Never in place
                // of another game's return: that one keeps its Home, and this record stays on disk for recovery.
                if (held.isEmpty() && continueSession) {
                    (listOf(this@FoldcadeHomeActivity) + homes).firstOrNull { it.libraryReturn == null }?.libraryReturn = pending
                }
            } else {
                libraryReturn = pending
            }
            withContext(Dispatchers.IO) { foldcade.store.setPendingSaveReturn(pending.storeKey, pending.encode()) }
        }
        foldcade.runningGames.note(resumed.copy(panel = landedPanel() ?: running.panel))
        true
    }

    /** The press already opened the player's task. Report the result without starting another launch. */
    private fun checkLauncherResume(running: RunningGame, sentAt: Long, frontDoor: String?) {
        val session = foldcade.externalPlay.sessionId ?: return
        foldcade.scope.launch {
            delay(RESUME_CHECK_MS)
            val resumed = UsageAccess(this@FoldcadeHomeActivity)
                .resumedSince(running.packageName, sentAt, System.currentTimeMillis())
            // Usage events name the target of an activity alias, including ARMSX2's game activity.
            val activity = running.activity
            val targetActivity = if (running.activityGrant != null && activity != null && resumed.isNotEmpty()) {
                try {
                    packageManager.getActivityInfo(ComponentName(running.packageName, activity), 0).targetActivity
                } catch (_: PackageManager.NameNotFoundException) {
                    null
                }
            } else null
            withContext(Dispatchers.Main.immediate) {
                if (isDestroyed || isFinishing || foldcade.externalPlay.sessionId != session) return@withContext
                val current = foldcade.runningGames.forPackage(running.packageName) ?: return@withContext
                if (current.startedAtMillis != running.startedAtMillis) return@withContext
                val grant = current.activityGrant
                val held = grant?.heldByPlayer(this@FoldcadeHomeActivity)
                when (launcherResumeResult(grant != null, held, resumed, frontDoor, activity, targetActivity)) {
                    LauncherResumeResult.KeepRun -> Unit
                    LauncherResumeResult.Warn -> Toast.makeText(applicationContext, Copy.resumeGameWarning(current.player?.displayName), Toast.LENGTH_LONG).show()
                    LauncherResumeResult.ForgetRun -> {
                        foldcade.runningGames.forget(running.packageName)
                        Toast.makeText(applicationContext, Copy.resumeGameClosed, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    /**
     * Holds [pending] and asks for its player's save folder. Choosing opens the picker;
     * declining starts only this launch, or closes when the player requires its folder.
     */
    private fun askSaveFolder(pending: PendingBackendLaunch) {
        pendingBackend = pending
        val player = foldcade.plugins.player(pending.playerId)
        foldcade.shell.present(
            saveFolderDialog(
                hostScreen(),
                syncs = true,
                playerName = player?.displayName,
                opensThere = foldcade.saveFolderOpensThere(player),
                needed = needsItsFolder(player),
                inApp = SaveProtectionCopy.gbcPickInApp.takeIf { player?.saveFolderId() == "gbc-emu" },
            ),
        )
    }

    /**
     * True when [player] cannot start a game until it has its folder: it gives setup
     * steps with none picked, see [Player.setupSteps]. Its folder ask is not skipped
     * for good, so the next start asks again.
     */
    private fun needsItsFolder(player: Player?): Boolean = player is SaveFolderHolder && try {
        player.setupSteps(null) != null
    } catch (_: Exception) {
        false
    }

    /**
     * How to give [player] the folder Foldcade hosts for its saves. Before a launch,
     * [pending] waits on it: Play without syncing starts only this launch, and Set up
     * opens the player. The next launch asks again while setup is incomplete.
     * False when another dialog is up, so it could not ask.
     */
    private fun askHostedSaves(player: HostedSaveFolder, pending: PendingBackendLaunch?): Boolean {
        val named = player as? Player ?: return false
        val shown = foldcade.shell.present(
            hostedSavesDialog(named.displayName, player.hostedFolderSteps, pending != null, hostScreen()),
        )
        if (shown) foldcade.hostedAsk = HostedAsk(named.id, pending)
        return shown
    }

    /** The same setup ask for a memory card as for a hosted save folder. */
    private suspend fun askSaveSetup(player: Player, pkg: String, offer: SaveLaunchOffer.Setup, pending: PendingBackendLaunch): SaveLaunchContinuation {
        val steps = offer.steps
        val fix = if (offer.manualOnly) null else SettingFixes.forCause(steps)
        val control = foldcade.deviceControl
        if (fix != null && control.state.settingFix(pkg) == fix && packageInstalled(pkg)) {
            val shell = foldcade.shell
            // A decline can outlive the in-memory status.
            if (pkg !in shell.model.fixStatuses) shell.setFixStatus(pkg, control.setting(pkg, FixRequest.Status).status)
            val install = installation(pkg)
            if (install != null && shell.model.setupPackage(pkg, fix) != null) {
                val answer = awaitLaunchDialog(SettingFixCopy.launchOffer(player.displayName, fix, hostScreen()))
                val skip = when (answer) {
                    DialogButton.PlayWithoutSyncing -> player.id
                    DialogButton.SetUpSaves -> {
                        val result = confirmedLaunchSetting(player, pkg, fix, install)
                        shell.setFixStatus(pkg, result.status, result.busy)
                        if (result.status?.right != true) return SaveLaunchContinuation.Cancel
                        null
                    }
                    else -> return SaveLaunchContinuation.Cancel
                }
                return SaveLaunchContinuation.Launch(skip)
            }
        }
        if (foldcade.shell.present(app.foldcade.language.saveSyncDialog(player.displayName, steps, hostScreen(), beforeLaunch = true))) {
            foldcade.hostedAsk = HostedAsk(player.id, pending)
        }
        return SaveLaunchContinuation.Cancel
    }

    /**
     * Opens the player [playerId] names on a screen of its own, as Home opens any app. Back from
     * it, Home focuses [returnTo], the game that asked, rather than the player's own tile.
     */
    private fun openPlayerApp(playerId: String, returnTo: String? = null) {
        val packageName = foldcade.plugins.player(playerId)?.packageNames?.firstOrNull { name ->
            packageManager.getLaunchIntentForPackage(name) != null
        } ?: return
        openAppForSetup(packageName)
        if (returnTo != null) foldcade.shell.returnToAfter("android:$packageName", returnTo)
        // Its setup can change its saves: their labels wait, neutral, for the read when it comes back.
        if (foldcade.plugins.player(playerId) is SaveFolderHolder) foldcade.shell.noteAwaitingCheck(playerId)
    }

    /** Y's Shaders row: what the build means and the steps left in Banana Native, before it opens. */
    private fun askBuildShaders(gameId: String?) {
        val id = gameId ?: return
        if (foldcade.shell.bananaShaderTitle(id) == null) return
        foldcade.shell.present(buildShadersDialog(hostScreen(), foldcade.shell.playTitle(id)))
    }

    /**
     * After a game Hokkaido played, and after its saves were read back, ask the device plugin whether Banana Native
     * still builds that game's shaders as it plays. Y's Shaders row follows the answer, and the first such answer for
     * a title offers the build, once, if nothing else is on the screen.
     */
    private fun checkBananaShaders(run: RunningGame, readBack: Job?) {
        val player = run.player as? HokkaidoPlayer ?: return
        val tile = run.tileId
        val uri = run.gameUri
        if (uri == null || foldcade.shell.model.device?.has(app.foldcade.language.DeviceCapability.Shaders) != true) return
        foldcade.scope.launch {
            readBack?.join()
            // The file decides, since the tile may now hold another file. What was stored only stands in for a failed read.
            val title = withContext(Dispatchers.IO) { foldcade.playerSaves.hokkaidoTitle(player, uri) }
                ?: withContext(Dispatchers.Main.immediate) { foldcade.shell.bananaShaderTitle(tile) }
                ?: return@launch
            val state = foldcade.deviceControl.shaders(title) ?: return@launch
            Log.i("Foldcade", "Banana Native shaders $title: ${state.wire}")
            withContext(Dispatchers.Main.immediate) {
                // Under the tile the game is on now, which a fold during play may have changed. A copy's old entry goes.
                val key = foldcade.shell.tileOf(tile)
                if (key != tile) foldcade.store.setBananaShaders(tile, null)
                foldcade.store.setBananaShaders(key, title.takeIf { state == app.foldcade.language.BananaShaderState.Partial })
                foldcade.shell.bananaShadersChanged()
            }
            offerBananaShaders(preferTile = tile)
        }
    }

    /**
     * The once-a-game offer to build a game's shaders, for a game known to build them as it plays. Not while that game
     * is still open in Hokkaido, as after Home, and not over anything else: a later return or Home makes it then.
     */
    internal fun offerBananaShaders(preferTile: String? = null) {
        if (foldcade.shell.model.device?.has(app.foldcade.language.DeviceCapability.Shaders) != true) return
        if (foldcade.store.bananaShaderTiles().values.all(foldcade.store::bananaShadersOffered)) return
        foldcade.scope.launch {
            // A save read-back still running, and then a save conflict waiting to show, come first: the offer waits for
            // a later return, Close or Home.
            val conflicts = try {
                foldcade.awaitPlugins()
                foldcade.saveFlow.withLock { }
                foldcade.conflictReopen?.join()
                foldcade.plugins.pendingSaveConflicts().isNotEmpty()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                true
            }
            if (conflicts) return@launch
            fun ready() = resumed && !isFinishing && !isDestroyed && !foldcade.launchWork.active && foldcade.shell.idleForPrompt()
            fun waiting(tile: String, title: String) = foldcade.store.bananaShaderTitle(tile) == title &&
                !foldcade.store.bananaShadersOffered(title) && !foldcade.shell.isRunning(tile)
            // The game just played or closed comes first; any other waits for a later Home.
            val (tile, title) = withContext(Dispatchers.Main.immediate) {
                if (!ready()) return@withContext null
                foldcade.store.bananaShaderTiles().entries
                    .filter { (tile, title) -> waiting(tile, title) }
                    .sortedByDescending { (tile, _) -> preferTile != null && foldcade.shell.tileOf(tile) == foldcade.shell.tileOf(preferTile) }
                    .firstOrNull()?.toPair()
            } ?: return@launch
            // What was stored may be old: the set may be built by now. Only a fresh answer offers; none tries again later.
            val state = foldcade.deviceControl.shaders(title) ?: return@launch
            withContext(Dispatchers.Main.immediate) {
                if (state != app.foldcade.language.BananaShaderState.Partial) {
                    if (foldcade.store.bananaShaderTitle(tile) == title) foldcade.store.setBananaShaders(tile, null)
                    foldcade.shell.bananaShadersChanged()
                    return@withContext
                }
                if (!ready() || !waiting(tile, title)) return@withContext
                if (foldcade.shell.present(buildShadersDialog(hostScreen(), foldcade.shell.playTitle(tile), afterPlay = true))) {
                    foldcade.store.setBananaShadersOffered(title)
                }
            }
        }
    }

    /** Banana Native's launcher, through the device plugin, on this screen. Home stays covered until it opens. */
    private fun openBananaShaders() {
        val displayId = display?.displayId ?: return
        val panel = displays.panelFor(this, foldcade.store.session.defaultDisplayIsTop)
        if (panel != null) foldcade.store.place(panel, ExternalApp(OTHER_APP_ID))
        foldcade.scope.launch(Dispatchers.Main.immediate) {
            if (foldcade.deviceControl.openShaders(displayId)) return@launch
            if (panel != null) foldcade.store.update { it.foldcadeResumed(panel) }
            foldcade.shell.present(playerNotice(BananaShadersCopy.openFailed, BananaShadersCopy.openFailedBody, hostScreen()))
        }
    }

    /** X, including Find's X and Y's Close, asks about the exact run shown now. */
    private fun askCloseGame(gameId: String?) {
        val id = gameId ?: return
        if (!foldcade.shell.isPaused(id) || !foldcade.canCloseGame(id)) return
        val running = foldcade.runningOn(id) ?: return
        val closable = running.copy(companions = running.companions.filter { foldcade.canClearTask(it.packageName) })
        val title = running.title.takeIf { foldcade.deviceControl.apps && running.deviceClosable() }
        if (foldcade.shell.present(closeGameDialog(hostScreen(), closable.companions.map { it.title }, title))) {
            foldcade.closeGameAsk = closable
        }
    }

    private fun closeGame(asked: RunningGame, restart: (() -> Unit)? = null) {
        val running = foldcade.runningGames.forPackage(asked.packageName) ?: return
        if (running.startedAtMillis != asked.startedAtMillis || !foldcade.shell.isPaused(running.tileId) || !foldcade.canCloseGame(running.tileId)) return
        if (!foldcade.closingPlayers.add(running.packageName)) return
        cancelLaunches()
        val policy = running.player?.takeIf { foldcade.deviceControl.apps && running.deviceClosable() }
            ?.closePolicy()
        val deviceStop = policy == ClosePolicy.StopProcess
        val ticket = restart?.let { beginLaunch() }
        // This job belongs to the application, never to a launch that a newer press may cancel.
        foldcade.scope.launch {
            var finished = false
            try {
                foldcade.saveFlow.withLock {
                    if (policy == ClosePolicy.WaitForWriter || policy == ClosePolicy.Dolphin) delay(BACKGROUND_WRITE_MS)
                    foldcade.refreshStopPolicy(running.packageName)
                    val vmu = if (policy == ClosePolicy.CheckVmu) foldcade.playerSaves.flycastCardStatus(running.saves?.spots.orEmpty())
                        else VmuStatus.Clear
                    val vmuBusy = vmu != VmuStatus.Clear &&
                        foldcade.deviceControl.running(running.packageName) != false
                    val result = withContext(Dispatchers.Main.immediate) {
                        val current = foldcade.runningGames.forPackage(running.packageName)
                        if (current == null || !running.canStillClose(current, foldcade.shell.isPaused(running.tileId),
                                foldcade.canClearTask(running.packageName))) return@withContext CloseResult.Cancelled
                        if (vmuBusy) {
                            if (!foldcade.shell.present(app.foldcade.language.quitFlycastDialog(hostScreen(), checkFailed = vmu == VmuStatus.Unverified))) return@withContext CloseResult.Cancelled
                            pendingGameResume = {
                                // Flycast shares its launcher and game activity. Bring back its task
                                // without sending a new disc or asking to restart the open game.
                                if (foldcade.runningGames.forPackage(running.packageName)?.startedAtMillis == running.startedAtMillis) {
                                    resumeRunning(running.tileId, running.title, running.platformId, warned = true, resumeFlycast = true) {}
                                }
                            }
                            return@withContext CloseResult.Explained
                        }
                        val assignment = displays.assignment(foldcade.store.session.defaultDisplayIsTop)
                        val displayId = if (running.panel == Panel.Top) assignment.topDisplayId else assignment.bottomDisplayId
                        if (!deviceStop && displayId == null) return@withContext CloseResult.Cancelled
                        // Persist after revalidation and before touching the player.
                        running.saves?.let { foldcade.store.setPendingSaveReturn(it.storeKey, it.encode()) }
                        if (deviceStop) {
                            if (!foldcade.deviceControl.stop(running.packageName)) return@withContext CloseResult.Failed
                        } else {
                            if (!clearBehindHome(running.packageName, requireNotNull(displayId))) return@withContext CloseResult.Failed
                        }
                        val ready = policy != ClosePolicy.Dolphin || finishDolphinClose(running)
                        // A bridge call can suspend while Home changes on either panel.
                        val latest = foldcade.runningGames.forPackage(running.packageName)
                        // Process exit can remove the run during stop. Only a replacement owns the tile now.
                        if (running.replacedBy(latest)) return@withContext CloseResult.Superseded
                        for (app in asked.companionsToClose(current, latest)) {
                            val appDisplay = if (app.panel == Panel.Top) assignment.topDisplayId else assignment.bottomDisplayId
                            if (appDisplay != null && clearBehindHome(app.packageName, appDisplay)) {
                                val appId = "android:${app.packageName}"
                                foldcade.store.update { it.clearIfCurrent(app.panel, appId) }
                            }
                        }
                        foldcade.store.noteRepairPlayerClosed(running.packageName)
                        // A disc still in use must stay closable. A goes through Restart instead of
                        // handing the same disc to Dolphin again while the old process owns it.
                        if (!ready && latest != null) foldcade.runningGames.note(latest.copy(canResume = false))
                        else if (deviceStop) foldcade.runningGames.forget(running.packageName)
                        else foldcade.runningGames.noteHolding(running.packageName, closed = true)
                        if (ready) CloseResult.Closed else CloseResult.RestartBlocked
                    }
                    if (result == CloseResult.Failed) {
                        withContext(Dispatchers.Main.immediate) {
                            val name = running.player?.displayName ?: running.title
                            Toast.makeText(applicationContext, app.foldcade.language.closeFailure(name), Toast.LENGTH_SHORT).show()
                        }
                    } else if (result.readBack) {
                        // Android sends destroy asynchronously. Keep new save handovers behind the shutdown flush.
                        val clearedAt = System.currentTimeMillis()
                        delay(CLOSE_SETTLE_MS)
                        val readBack = running.saves?.let {
                            Log.i("Foldcade", "game-close read-back ${running.packageName} after ${CLOSE_SETTLE_MS}ms")
                            reconcileLocked(it, settleSince = clearedAt, quietMillis = policy.readBackQuietMillis()).also { read ->
                                Log.i("Foldcade", "game-close read-back finished=${read.done} ${running.packageName}")
                            }
                        }
                        val busyCard = readBack?.settlement == ReturnSettlement.BusyCard
                        finished = when {
                            busyCard -> false
                            result != CloseResult.RestartBlocked -> result.canRestart
                            else -> withContext(Dispatchers.Main.immediate) {
                                val ready = finishDolphinClose(running, readBack?.settlement == ReturnSettlement.QuietCard)
                                if (running.replacedBy(foldcade.runningGames.forPackage(running.packageName))) return@withContext false
                                if (ready) foldcade.runningGames.noteHolding(running.packageName, closed = true)
                                ready
                            }
                        }
                        // Only a held game still offers Y › Close. A closed one with a busy card says so only when the
                        // player asked to Restart, since nothing else is waiting; its save syncs on the next return Home.
                        val held = result == CloseResult.RestartBlocked
                        if (!finished && (held || busyCard && ticket != null)) {
                            withContext(Dispatchers.Main.immediate) {
                                if (shellVisible && (ticket == null || launchCurrent(ticket)) && !running.replacedBy(foldcade.runningGames.forPackage(running.packageName))) {
                                    foldcade.shell.present(app.foldcade.language.dolphinClosePendingDialog(hostScreen(), closed = !held))
                                }
                            }
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w("Foldcade", "Could not finish closing player", failure)
            } finally {
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    foldcade.closingPlayers.remove(running.packageName)
                    if (finished && !isDestroyed && !isFinishing && ticket != null && launchCurrent(ticket)) restart?.invoke()
                    // A game closed from Y, not restarted, may have the offer it held back while it was open. Closing can
                    // bring Home back as a new screen, which then offers it in this one's place.
                    if (finished && restart == null) {
                        val assignment = displays.assignment(foldcade.store.session.defaultDisplayIsTop)
                        val gameDisplay = if (running.panel == Panel.Top) assignment.topDisplayId else assignment.bottomDisplayId
                        val home = this@FoldcadeHomeActivity.takeUnless { isDestroyed || isFinishing } ?: gameDisplay?.let(foldcade::homeOnDisplay)
                        home?.offerBananaShaders(preferTile = running.tileId)
                    }
                }
                foldcade.resumeSaveRepairs()
            }
        }
    }

    private suspend fun finishDolphinClose(game: RunningGame, readBackQuiet: Boolean? = null): Boolean {
        val pending = game.saves
        val folderCard = pending?.hasGameCubeFolderCard() == true
        val shutdownComplete = if (readBackQuiet != null) !folderCard || readBackQuiet
        else dolphinShutdownWindow(folderCard) {
            withContext(Dispatchers.IO) {
                awaitReturnSavesSettled(System.currentTimeMillis(),
                    { foldcade.playerSaves.settleFingerprint(requireNotNull(pending).spots, strict = true) }, quietMillis = BACKGROUND_WRITE_MS)
            }
        }
        return dolphinReady(foldcade.deviceControl.running(game.packageName), shutdownComplete) {
            foldcade.runningGames.forPackage(game.packageName)?.startedAtMillis == game.startedAtMillis &&
                foldcade.shell.isPaused(game.tileId) && shellVisible && foldcade.deviceControl.stop(game.packageName)
        }
    }

    /** Task identity stays with its creator. A task first created by the player's menu on another screen can take this clear. */
    private fun clearBehindHome(playerPackage: String, displayId: Int): Boolean {
        if (!foldcade.canClearTask(playerPackage)) return false
        val front = packageManager.getLaunchIntentForPackage(playerPackage) ?: return false
        val home = foldcade.homeOnDisplay(displayId) ?: return false
        front.flags = CLOSE_FLAGS
        val homeIntent = Intent(this, if (displayId == Display.DEFAULT_DISPLAY) PrimaryHomeActivity::class.java else CompanionHomeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        return try {
            home.startActivities(arrayOf(front, homeIntent), ActivityOptions.makeBasic().apply { launchDisplayId = displayId }.toBundle())
            // Home may cover a different game now using this panel. Keep that game
            // paused, as a Home press does, instead of treating it as a player exit.
            if (foldcade.externalPlay.displayId == displayId) foldcade.homeRecalledOn = displayId
            Log.i("Foldcade", "game-close $playerPackage display=$displayId")
            true
        } catch (failure: RuntimeException) {
            Log.w("Foldcade", "Could not close player behind Home", failure)
            false
        }
    }

    /** A paused one-screen game resumes on the other free panel, using its existing task. */
    private fun moveGame(gameId: String?) {
        val id = gameId ?: return
        val running = foldcade.runningOn(id) ?: return
        if (!foldcade.shell.isPaused(id)) return
        val target = foldcade.moveGameTarget(id) ?: return
        val front = running.resumeStart?.let(::Intent) ?: return
        cancelLaunches()
        val generation = beginLaunch()
        foldcade.launchWork.job = foldcade.scope.launch {
            // SameStartResumes may boot a closed game, so finish its preceding save return first.
            foldcade.saveFlow.withLock {
                // A status check still in flight could otherwise end the run Move is about to start.
                foldcade.playerCheck(running.packageName)?.join()
                whenLit({ startPanels(running.occupiesBoth, requested = target) }) {
                    withContext(Dispatchers.Main.immediate) {
                        // A save choice may have committed while Move waited for the flow. The same
                        // run may have gained or lost a companion meanwhile, so it is matched by its start.
                        val current = foldcade.runningOn(id)
                            ?.takeIf { it.packageName == running.packageName && it.startedAtMillis == running.startedAtMillis }
                        if (current == null || !launchCurrent(generation) || isDestroyed || isFinishing || foldcade.moveGameTarget(id) != target) return@withContext
                        sendResume(current, id, current.title, current.platformId, front, panel = target)
                    }
                }
            }
        }
    }

    /** Y's Restart asks first: what the game has not saved is lost. */
    private fun askRestart(gameId: String?) {
        val id = gameId?.let { foldcade.shell.tileOf(it) } ?: return
        val game = foldcade.runningOn(id) ?: return
        if (foldcade.shell.present(restartGameDialog(hostScreen()))) foldcade.restartAsk = game
    }

    /** Starts the game on tile [id] over: a fresh start that replaces the task it is open in. */
    private fun restartGame(asked: RunningGame) {
        val running = foldcade.runningGames.forPackage(asked.packageName) ?: return
        if (running.startedAtMillis != asked.startedAtMillis || running.tileId != asked.tileId) return
        val route = foldcade.shell.launchRoute(foldcade.shell.tileOf(running.tileId)) ?: return
        val start = {
            launchScreen = running.panel
            launchSubject = null
            launchBackendGame(title = running.title, platformId = running.platformId, route = route, fresh = true)
        }
        if (foldcade.deviceControl.apps && running.deviceClosable()) closeGame(running.copy(companions = emptyList()), start)
        else start()
    }

    /**
     * Y's Delete download. Not while a launch is under way or the game holds
     * either screen, since either may be reading that copy. The game does not
     * launch until the copy is gone.
     */
    private fun removeDownload(gameId: String?) {
        val game = foldcade.shell.downloadFor(gameId) ?: return
        foldcade.scope.launch {
            if (foldcade.removeDownloadCopy(game) == DownloadRemoval.Refused()) {
                withContext(Dispatchers.Main.immediate) { showDeleteFailed(game.label) }
            }
        }
    }

    private fun showDeleteFailed(title: String) {
        foldcade.shell.showDialog(
            DialogState(
                kind = DialogKind.Ok,
                title = "${Copy.deleteFailed} $title",
                body = Copy.deleteFailedBody,
                buttons = listOf(DialogButton.Ok),
                index = 0,
                safeIndex = 0,
                screen = hostScreen(),
            ),
        )
    }

    private fun showDownloadFailed(
        title: String, game: Game?, failure: Exception, fresh: Boolean = false,
    ) {
        val noSpace = noSpace(failure)
        if (!noSpace && game != null && foldcade.shell.offerDlcRecovery(title, GameFileLaunch(game, launchScreen, fresh), failure)) return
        foldcade.shell.showDialog(
            DialogState(
                kind = DialogKind.Ok,
                title = "${Copy.downloadFailed} $title",
                body = if (noSpace) StorageCopy.noSpace else Copy.downloadFailedBody,
                buttons = if (noSpace) listOf(DialogButton.Storage, DialogButton.Ok) else listOf(DialogButton.Ok),
                index = 0,
                safeIndex = if (noSpace) 1 else 0,
                screen = hostScreen(),
            ),
        )
    }

    private fun showSaveNotPlaced(title: String, pending: PendingBackendLaunch?, failure: SaveNotPlaced) {
        if (failure is EdenStillRunning) {
            foldcade.shell.showDialog(playerNotice(title, failure.detail, hostScreen()))
            return
        }
        if (failure is StorageRestoreStop) {
            val problem = failure.problem
            val dialog = when (problem) {
                StorageRestoreProblem.Unavailable -> app.foldcade.language.storageSaveRestoreDialog(hostScreen())
                is StorageRestoreProblem.NoHead -> app.foldcade.language.storageSaveMissingDialog(hostScreen())
                is StorageRestoreProblem.MissingOwner -> app.foldcade.language.storageSaveUnlinkedDialog(hostScreen())
                is StorageRestoreProblem.CannotPlace -> app.foldcade.language.storageSaveCannotPlaceDialog(hostScreen(), problem.due != null)
                is StorageRestoreProblem.DifferentPlayer -> {
                    val due = problem.due
                    val name = foldcade.plugins.player(due.playerId)?.displayName ?: due.playerName ?: due.playerId
                    app.foldcade.language.storageSaveWrongPlayerDialog(hostScreen(), name)
                }
            }
            foldcade.shell.showDialog(dialog)
            if (pending != null) foldcade.hostedAsk = HostedAsk(pending.playerId, pending, problem)
            return
        }
        if (failure is SaveProtectionStop) {
            val style = foldcade.deviceStatus.status.value.dateStyle
            val dialog = foldcade.shell.showSaveProtection(failure.incident, pending != null, style = style) ?: return
            if (pending != null) {
                foldcade.hostedAsk = HostedAsk(pending.playerId, pending)
                foldcade.scope.launch {
                    val owner = pending.route.saves
                    val receipts = try { foldcade.plugins.library(owner.backendId)?.saveReceipts(owner).orEmpty() }
                        catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { emptyMap() }
                    val hasVersions = receipts.isNotEmpty() || try { foldcade.plugins.serverSaves(owner.backendId, owner).isNotEmpty() }
                        catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { false }
                    withContext(Dispatchers.Main.immediate) {
                        foldcade.shell.updateSaveProtection(dialog, failure.incident, receipts.values.filterNotNull().minOrNull(), hasVersions, style)
                    }
                }
            }
            return
        }
        val unresolved = failure as? UnresolvedSaveNotPlaced
        val dialog = if (failure is PendingSaveRead && pending != null) failure.dialog(hostScreen())
        else if (unresolved?.needsEdenUser == true && pending != null)
            app.foldcade.language.edenUserDialog(foldcade.plugins.player(pending.playerId)?.displayName ?: Copy.eden, hostScreen())
        else app.foldcade.language.saveNotPlacedDialog(
            title, hostScreen(), pending != null, needsEdenUser = unresolved?.needsEdenUser == true,
            detail = (failure as? HokkaidoNotPlaced)?.detail ?: unresolved?.detail,
            incompatible = unresolved?.incompatible == true, programConflicts = unresolved?.programConflicts.orEmpty(),
        )
        foldcade.shell.showDialog(dialog)
        if (pending != null) foldcade.hostedAsk = HostedAsk(pending.playerId, pending)
    }

    /** BIOS search and writes run only during a launch, off Main. */
    private suspend fun prepareFirmwareFiles(player: Player, game: Game, target: LaunchTarget, generation: Int, firmwareBackendId: String): Boolean {
        val libraries = foldcade.store.libraryFolders().map { it.uri }
        val interested = withContext(Dispatchers.IO) {
            firmwareRequired(player, game)
        }
        if (!interested) return true
        val progress = TileDownload(foldcade.shell, game.backendId, game.remoteKey)
        val launchContext = kotlinx.coroutines.currentCoroutineContext()
        val result = try {
            kotlinx.coroutines.runInterruptible(Dispatchers.IO) {
                foldcade.playerFirmware.prepare(player, game, target, foldcade.playerSaveFolder(player), libraries) {
                    launchContext.ensureActive()
                    progress.onStep(RomProgress.Receiving(0L, null))
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            withContext(Dispatchers.Main.immediate) {
                if (launchCurrent(generation)) foldcade.postNotice(app.foldcade.language.FoldNotice(
                    id = "firmware-folder:${player.saveFolderId()}", title = app.foldcade.language.FirmwareCopy.folderNoticeTitle(player.displayName),
                    body = app.foldcade.language.FirmwareCopy.unreachable(player.displayName),
                    postedMillis = System.currentTimeMillis(), firmwarePlayerId = player.id))
            }
            return true
        } finally {
            withContext(NonCancellable) { progress.finish() }
        }
        return withContext(Dispatchers.Main.immediate) {
            if (!launchCurrent(generation)) return@withContext false
            if (result.blocksLaunch) foldcade.dismissNotice("firmware:${player.id}")
            firmwareWrittenNotice(result, player, foldcade.plugins.platform(game.platformId)?.displayName ?: game.platformId)
                ?.let { foldcade.postNotice(it) }
            if (!result.needsFolder) foldcade.dismissNotice("firmware-folder:${player.saveFolderId()}")
            when {
                result.needsFolder -> {
                    foldcade.postNotice(app.foldcade.language.FoldNotice(
                        id = "firmware-folder:${player.saveFolderId()}", title = app.foldcade.language.FirmwareCopy.folderNoticeTitle(player.displayName),
                        body = app.foldcade.language.FirmwareCopy.folder(
                            if (player is RetroArchPlayer) "RetroArch" else player.displayName, result.place),
                        postedMillis = System.currentTimeMillis(), firmwarePlayerId = player.id))
                    true
                }
                result.blocksLaunch -> {
                    val message = app.foldcade.language.FirmwareCopy.missing(
                        foldcade.plugins.platform(game.platformId)?.displayName ?: game.platformId,
                        result.missing, result.place,
                        rommConnected = canUseRommFirmware(firmwareBackendId, foldcade.store.rommOrigin() != null))
                    foldcade.shell.showDialog(app.foldcade.language.missingFirmwareDialog(message, hostScreen(),
                        firmwarePlayerId = (player as? RetroArchPlayer)?.id))
                    false
                }
                else -> true
            }
        }
    }

    /**
     * [route]'s saves into the player's folder, see [LaunchSaves.prepare]. One save flow
     * runs at a time, so a second launch or a return read-back waits rather than racing this one.
     */
    private suspend fun prepareSaves(
        route: GameRoute, player: Player, local: LaunchTarget, declinedFor: String?, resolvedPackage: String?,
        retryStorageRestore: Boolean = false,
        slotReady: Boolean = true,
        slotPackage: String? = resolvedPackage,
    ): PreparedLaunch {
        // Wait for the disc. A shared VMU should never switch for an image we cannot sync.
        if (slotReady && player is FlycastPlayer && player.bridgeLinked && saveSyncForLaunch(player, declinedFor)) {
            withContext(Dispatchers.Main.immediate) {
                val running = foldcade.runningGames.forPackage(FlycastPlayer.PACKAGE) != null
                if (!foldcade.store.canAutoApplyFlycastVmu(running)) return@withContext
                applySaveSetting(player, resolvedPackage, declinedFor, route.servers.isNotEmpty(), disc = local)
            }
        }
        // A setup offer can switch the slot after the initial check. Never read back an unverified card.
        if (!slotReady || !foldcade.awaitSaveSlot(slotPackage)) {
            withContext(Dispatchers.Main.immediate) {
                foldcade.postNotice(slotUnavailableNotice(route.saves))
            }
            return unavailableSlotLaunch(local, route.saves)
        }
        if (player is HokkaidoPlayer) {
            // A link that is refused or can't start leaves Hokkaido unbound, which plays with its
            // saves on this device, as it does without Foldcade Thor. Only a bound folder blocks.
            try { linkHokkaido() } catch (refused: HokkaidoNotPlaced) { if (player.hasSaveFolder()) throw refused }
        }
        if (saveSyncForLaunch(player, declinedFor) && (player is Swap2NativePlayer && foldcade.hasLinkedDataTree() ||
                player is DualScreenPlayer && foldcade.authorizedSavePlugin() != null)) awaitSaveBridge()
        // The last game's read-back holds the save flow; this launch's saves wait for it.
        if (foldcade.saveFlow.isLocked) foldcade.launchProgress.step(LaunchStep.FinishingLastSave)
        return foldcade.saveFlow.withLock {
            LaunchTrace.mark("save flow lock held")
            // A previously linked bridge needs an explicit opt-out even if it lost root or its settings rule.
            if (player is DualScreenPlayer && saveSyncForLaunch(player, declinedFor) &&
                foldcade.authorizedSavePlugin() != null && foldcade.hasLinkedAppDataTree()) {
                foldcade.dsBridgeSetup(player.app)?.let { throw UnresolvedSaveNotPlaced(detail = it, incompatible = true) }
            }
            // Freeze local-only play before deciding whether an older return must finish.
            val syncing = saveSyncForLaunch(player, declinedFor) && (player !is DualScreenPlayer || player.supportsSaveSync(route.saves))
            finishSwitchReturn(route, player, syncing)
            foldcade.routeSaveFolder(player)
            foldcade.launchProgress.step(LaunchStep.CheckingSaves)
            var launchReading: app.foldcade.language.ProbeSnapshot? = null
            LaunchSaves(
                foldcade.playerSaves,
                foldcade.plugins,
                dataTreeLinked = foldcade::swap2BridgeExpected,
                protectionGate = { route, player, eden ->
                    val known = try { foldcade.plugins.saves(route.saves.backendId, route.saves).slots.isNotEmpty() }
                        catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { false }
                    try { foldcade.saveProbes.gate(player, route.saves, local, known, resolvedPackage, eden) { launchReading = it } }
                    finally {
                        val uri = (local as? LaunchTarget.ContentUri)?.uri ?: (local as? LaunchTarget.SharedFile)?.uri
                        foldcade.associateSaveRepair(player, incidentGame(route.saves, player, uri, foldcade.store.rommOrigin(), launchReading))
                        try { foldcade.publishSaveGate(player, launchReading) }
                        catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { Unit }
                    }
                },
                baseline = { player, game, target, spots ->
                    try { foldcade.saveProbes.snapshot(player, game, target, resolvedPackage = resolvedPackage, edenSpots = spots, launchReading = launchReading) }
                    catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { null }
                },
                preserveOutside = foldcade.saveIncidentCopies::preserveBeforeLaunch,
                firstLink = { route, owner, player, target, spots, outside, edenSession ->
                    // The hero, R1 and Fix read the new two-saves incident at once.
                    // The build that launches, as other incidents record it, so repair picks it when two are installed.
                    val packageName = launchReading?.packageName ?: resolvedPackage
                    val installed = launchReading?.installFirstMillis ?: packageName?.let { name ->
                        runCatching { packageManager.getPackageInfo(name, 0).firstInstallTime }.getOrNull()
                    }
                    checkOtherEden(route, owner, player, target, spots)
                        ?: foldcade.saveIncidentCopies.holdFirstLink(route, owner, player, target, spots, outside, edenSession, packageName, installed)
                            .also { if (it is FirstLinkResult.Stop) foldcade.publishSaveGate(player, null) }
                },
                onHeadPlaced = foldcade.saveIncidentCopies::headPlaced,
                storageRestoreDue = foldcade.store::storageSaveRestore,
                clearStorageRestore = foldcade.store::clearStorageSaveRestore,
                storageRestoreProgress = { restoring ->
                    withContext(Dispatchers.Main.immediate) { foldcade.shell.noteStorageSaveRestoring(route.play, restoring) }
                },
                firmwareAvailable = { picked, game, target -> foldcade.playerFirmware.canPlace(picked, game, foldcade.playerSaveFolder(picked), target) },
                awaitLoad = { foldcade.store.setSaveAwaitsLoad(it, true) },
                onSpots = { game, picked, spots ->
                    val reachable = spots.isNotEmpty() && picked.saveDeclarations(game).all { declaration -> spots.any { it.slot == declaration.slot } }
                    val issue = if (reachable) null else foldcade.playerSaves.unresolvedSpot(picked, game, local)
                    withContext(Dispatchers.Main.immediate) { foldcade.shell.noteSaveReachable(game, picked.id, reachable, issue) }
                },
            )
                .let { saves ->
                    // A can stop the wait on a slow server, as its time limit would.
                    withContext(foldcade.launchProgress.newSyncWait()) {
                        saves.prepare(route, player, local, syncing = syncing, retryStorageRestore = retryStorageRestore)
                    }
                }.also { prepared ->
                    foldcade.refreshSaveReceiptSoon(prepared.owner ?: route.saves, player, prepared.spots)
                    foldcade.launchProgress.step(LaunchStep.GettingReady)
                }
        }
    }

    private fun PlayerResolution.missingChoice(platformId: String): PlayerChoice? =
        skipped.firstOrNull { !foldcade.shell.gameChoiceIncompatible(it, platformId, ::packageInstalled) }

    private fun showNoCompatiblePlayer() {
        foldcade.shell.showDialog(playerNotice(PlayerChoiceCopy.noCompatiblePlayer, PlayerChoiceCopy.noCompatiblePlayerBody, hostScreen()))
    }

    private fun showMissing(playerName: String, alsoRuns: List<String>, game: Game? = null) {
        val choice = game?.let { foldcade.shell.installedClaimant(it, it.platformId) }
        foldcade.shell.showDialog(
            missingPlayerDialog(playerName, hostScreen(), canGet = PlayerPages.of(playerName) != null, alsoRuns = alsoRuns,
                installedChoice = choice, openWith = foldcade.shell.openWithShortcut()),
        )
    }

    private fun openContent(
        id: String,
        title: String,
        platformId: String?,
        uri: String,
        occupiesBoth: Boolean,
    ) {
        val intent = Intent(this, StandInActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse(uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            putExtra(StandInActivity.EXTRA_ID, id)
            putExtra(StandInActivity.EXTRA_TITLE, title)
        }
        startExternal(id, title, platformId, occupiesBoth, intent)
    }

    /**
     * True when the app was asked to start. [resume] brings back the task a game is
     * still open in. A fresh start in a player that still holds a game Foldcade
     * started replaces that game's task, so the player never runs two at once.
     */
    private fun startExternal(
        id: String,
        title: String,
        platformId: String?,
        occupiesBoth: Boolean,
        intent: Intent,
        noteStart: () -> Boolean = { false },
        resume: Boolean = false,
        primary: Boolean = false,
        runningApp: RunningApp? = null,
        keepsBottomLit: Boolean = false,
        bottomScreenHint: String? = null,
        startFallback: (() -> Intent)? = null,
    ): Boolean {
        if (playerUpdating(intent.component?.packageName ?: intent.`package`)) return false
        if (intent.component?.packageName in foldcade.closingPlayers) return false
        val session = foldcade.store.session
        val running = runningApp ?: launchSubject?.takeIf { it.title == title } ?: RunningApp(title)
        val external = ExternalApp(id, occupiesBoth, guidesOnBottom = running.recompGuidance != null, keepsBottomLit = keepsBottomLit,
            bottomScreenHint = bottomScreenHint.takeIf { occupiesBoth })
        foldcade.commandCenter.note(id, running)
        val assignment = displays.assignment(session.defaultDisplayIsTop)
        val displayId = if (occupiesBoth) {
            foldcade.store.update { it.launch(external, launchScreen) }
            assignment.topDisplayId
        } else {
            val panel = if (primary) Panel.Top else session.singleScreenTarget(launchScreen) ?: return false
            foldcade.store.place(panel, external)
            when (panel) {
                Panel.Top -> assignment.topDisplayId
                Panel.Bottom -> assignment.bottomDisplayId ?: return false
            }
        }
        if (intent.action == ApkPluginProtocol.PLAY) {
            intent.putExtra(ApkPluginProtocol.EXTRA + "TITLE", title)
            intent.putExtra(ApkPluginProtocol.EXTRA + "TOP_DISPLAY", assignment.topDisplayId)
            intent.putExtra(ApkPluginProtocol.EXTRA + "BOTTOM_DISPLAY", assignment.bottomDisplayId ?: -1)
        }
        val playerPackage = intent.component?.packageName
        val replacing = !resume && foldcade.runningGames.mayHold(playerPackage)
        if (replacing && playerPackage != null && foldcade.canClearTask(playerPackage)) intent.flags = replaceFlags(intent.flags)
        // Only a Home press after this start says the game was left open.
        foldcade.homeRecalledOn = null
        // Before the play is noted: noting it can reorder a Recent folder under the cursor.
        val still = bloomLaunch(running, displayId, occupiesBoth)
        foldcade.shell.noteGameLaunched(id)
        try {
            foldcade.externalPlay.open(foldcade.plays, id, title, displayId, playerPackage) {
                try {
                    LaunchTrace.mark("startActivity ${intent.component?.packageName ?: intent.`package`}")
                    startOnDisplay(intent, displayId, multipleTask = !resume && !replacing, bloom = still)
                } catch (failure: RuntimeException) {
                    if (startFallback == null || (failure !is ActivityNotFoundException && failure !is SecurityException)) throw failure
                    startOnDisplay(startFallback(), displayId, multipleTask = false, bloom = still)
                }
                if (noteStart()) armRestart(intent, displayId)
            }
        } catch (failure: Exception) {
            foldcade.launchBlooms.cancel()
            foldcade.shell.forgetGameLaunch()
            throw failure
        }
        // The game it replaced is gone. This one is noted once the start is in.
        if (replacing && playerPackage != null) foldcade.runningGames.forget(playerPackage)
        foldcade.noteExternalPlayerOpened()
        foldcade.notePlayScreen()
        return true
    }

    private fun launchStandIn(game: ShelfGame) {
        if (waitForSavePreparation(game.id) { launchStandIn(game) }) return
        afterLit(startPanels(game.occupiesBothDisplays), game.id) { launchStandInNow(game) }
    }

    private fun launchStandInNow(game: ShelfGame) {
        foldcade.music.onExternalLaunch()
        val session = foldcade.store.session
        val external = ExternalApp(game.id, game.occupiesBothDisplays)
        val running = foldcade.shell.runningApp(game)
        foldcade.commandCenter.note(game.id, running)
        if (game.occupiesBothDisplays) {
            val displayId = displays.assignment(session.defaultDisplayIsTop).topDisplayId
            val still = bloomLaunch(running, displayId, both = true)
            foldcade.shell.noteGameLaunched(game.id)
            foldcade.store.update { it.launch(external, launchScreen) }
            beginPlay(game, displayId, still)
            return
        }
        val panel = session.singleScreenTarget(launchScreen) ?: return
        val assignment = displays.assignment(session.defaultDisplayIsTop)
        val displayId = when (panel) {
            Panel.Top -> assignment.topDisplayId
            Panel.Bottom -> assignment.bottomDisplayId ?: return
        }
        val still = bloomLaunch(running, displayId, both = false)
        foldcade.shell.noteGameLaunched(game.id)
        foldcade.store.place(panel, external)
        beginPlay(game, displayId, still)
    }

    /** Opens a play session, then starts the stand-in. That activity reports the rest of the session. */
    private fun beginPlay(game: ShelfGame, displayId: Int, bloom: Boolean = false) {
        val playId = foldcade.plays.start(game.id, game.title)
        try {
            startOnDisplay(StandInActivity::class.java, displayId, bloom) {
                putExtra(StandInActivity.EXTRA_ID, game.id)
                putExtra(StandInActivity.EXTRA_TITLE, game.title)
                putExtra(StandInActivity.EXTRA_PLAY, playId)
            }
        } catch (failure: RuntimeException) {
            foldcade.plays.signal(playId, PlaySignal.End)
            foldcade.launchBlooms.cancel()
            foldcade.shell.forgetGameLaunch()
            throw failure
        }
    }

    private suspend fun startPlayer(
        game: ShelfGame,
        ready: PlayerLaunch.Ready,
        apiGame: Game,
        saveOwner: Game,
        player: Player,
        generation: Int,
        spots: List<SaveSpot>,
        syncing: Boolean,
        baseline: app.foldcade.language.ProbeSnapshot? = null,
        saveReadUri: String? = null,
        edenSession: EdenSaveSession? = null,
        skipSaveReturn: Boolean = false,
    ) {
        if (playerUpdating(ready.intent.packageName)) return
        foldcade.music.onExternalLaunch()
        val assignment = displays.assignment(foldcade.store.session.defaultDisplayIsTop)
        val panel = when (ready.startDisplay) {
            StartDisplay.Primary -> Panel.Top
            StartDisplay.PickerChoice ->
                foldcade.store.session.singleScreenTarget(launchScreen) ?: return
            else -> Panel.Top
        }
        val displayId = when (panel) {
            Panel.Top -> assignment.topDisplayId
            Panel.Bottom -> assignment.bottomDisplayId ?: return
        }
        val external = ExternalApp(game.id, ready.occupiesBothDisplays,
            bottomScreenHint = player.bottomScreenHint(foldcade.shell.model).takeIf { ready.occupiesBothDisplays })
        val running = foldcade.shell.runningApp(game)
        foldcade.commandCenter.note(game.id, running)
        // Before the play is noted: noting it can reorder a Recent folder under the cursor.
        val still = bloomLaunch(running, displayId, ready.occupiesBothDisplays)
        foldcade.shell.noteGameLaunched(game.id)
        if (ready.occupiesBothDisplays) {
            foldcade.store.update { it.launch(external, launchScreen) }
        } else {
            foldcade.store.place(panel, external)
        }
        val gameNativePin = player.id == app.foldcade.plugins.gamenative.GameNativePlayer.ID &&
            ready.intent.extras.any { it.key == app.foldcade.plugins.gamenative.GameNativePlayer.EXTRA_SHORTCUT_ID }
        try {
            val intent = foldcade.startIntent(player, ready.intent).withApkPluginDisplays(assignment.topDisplayId, assignment.bottomDisplayId)
            val start = intent.toAndroidIntent(foldcade.rommFolderAuthority)
            val activityGrant = markGameActivity(start, player)
            val startedAt = System.currentTimeMillis()
            val fromBackground = sendingFromBackground()
            foldcade.externalPlay.open(foldcade.plays, game.id, game.title, displayId, intent.packageName) {
                val options = ActivityOptions.makeBasic().apply { launchDisplayId = displayId }
                if (start.action == ApkPluginProtocol.PLAY) start.putExtra(ApkPluginProtocol.EXTRA + "TITLE", game.title)
                if (still) bloomStart(start)
                val shortcutId = intent.extras.filterIsInstance<app.foldcade.api.plugin.PlayerExtra.Text>()
                    .firstOrNull { it.key == app.foldcade.plugins.gamenative.GameNativePlayer.EXTRA_SHORTCUT_ID }?.value
                if (player.id == app.foldcade.plugins.gamenative.GameNativePlayer.ID && shortcutId != null) {
                    getSystemService(android.content.pm.LauncherApps::class.java)
                        .startShortcut(intent.packageName, shortcutId, null, options.toBundle(), android.os.Process.myUserHandle())
                } else {
                    foldcade.authorizeApkPluginStart(start)
                    grantStartUris(start)
                    LaunchTrace.mark("startActivity ${start.component?.packageName ?: start.`package`}")
                    startActivity(start, options.toBundle())
                    if (foldcade.noteStarted(player, intent)) armRestart(start, displayId)
                }
            }
            // Opening, and the keys it holds, only once the start is in.
            foldcade.launchProgress.step(LaunchStep.Opening, player.displayName)
            foldcade.noteExternalPlayerOpened()
            foldcade.notePlayScreen()
            game.platformId?.let { platform ->
                val resolution = foldcade.playerResolution(game.id, platform, game = apiGame).copy(player = player)
                foldcade.notePlayerChoiceLaunch(game.id, platform, resolution, apiGame)
            }
            if (game.libraryId != null) {
                val noAccount = player is HokkaidoPlayer && edenSession == null && spots.isEmpty()
                val saves = if (skipSaveReturn || noAccount) null else LibraryReturn(saveOwner.backendId, saveOwner, player, spots, saveReadUri, baseline, !syncing,
                    preserveAsBackup = !syncing && foldcade.saveIncidentCopies.beginUnprotected(saveOwner, player),
                    sessionStartedAtMillis = startedAt, edenSession = edenSession,
                    firstLink = if (!syncing) foldcade.saveIncidentCopies.firstLinkSession(saveOwner, player) else null)
                if (saves != null) rememberReturn(saves)
                noteRunning(game.id, game.title, game.platformId, player, intent, start, saves, activityGrant,
                    fromBackground = fromBackground, gameUri = saveReadUri)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: ActivityNotFoundException) {
            foldcade.launchBlooms.cancel()
            foldcade.shell.forgetGameLaunch()
            foldcade.store.update { it.home(Panel.Top).home(Panel.Bottom) }
            val name = playerChoiceLabel(player) ?: "Player"
            if (gameNativePin) foldcade.shell.present(app.foldcade.language.gameNativeShortcutPrompt(hostScreen()))
            else presentMissing(name, generation)
        } catch (failure: Exception) {
            foldcade.launchBlooms.cancel()
            foldcade.shell.forgetGameLaunch()
            foldcade.store.update { it.home(Panel.Top).home(Panel.Bottom) }
            if (gameNativePin) {
                val prompt = if (failure is SecurityException) {
                    app.foldcade.language.homePrompt(hostScreen(), listOf(app.foldcade.plugins.gamenative.GameNativePlayer.DISPLAY_NAME))
                } else app.foldcade.language.gameNativeShortcutPrompt(hostScreen())
                foldcade.shell.present(prompt)
            }
        }
    }

    /**
     * Opens a notice's app on the Play on screen, or the other when a game holds it,
     * the way an app from the grid opens. A notice that only runs a service or a
     * broadcast leaves both screens to Foldcade.
     */
    private fun openNotice(key: String) {
        val listener = NoticeListener.connected ?: return
        val session = foldcade.store.session
        val panel = session.singleScreenTarget(foldcade.shell.model.playScreen().panel()) ?: return
        val assignment = displays.assignment(session.defaultDisplayIsTop)
        val displayId = when (panel) {
            Panel.Top -> assignment.topDisplayId
            Panel.Bottom -> assignment.bottomDisplayId ?: return
        }
        val pkg = foldcade.shell.model.notices.firstOrNull { it.id == key }?.packageName
        afterLit(setOf(panel)) { openNoticeOn(listener, key, displayId, panel, pkg) }
    }

    private fun openNoticeOn(listener: NoticeListener, key: String, displayId: Int, panel: Panel, pkg: String?) {
        listener.open(key, displayId) {
            foldcade.music.onExternalLaunch()
            val id = "notice:${pkg ?: key}"
            foldcade.commandCenter.note(id, pkg?.let { RunningApp(title = "", packageName = it) })
            foldcade.store.place(panel, ExternalApp(id))
        }
    }

    /** The first of [intents] this device can open. */
    /**
     * Android's folder picker for a library folder. It opens (OpenDocumentTree's
     * EXTRA_INITIAL_URI) at the ROM folder Foldcade saw, so choosing it is Use this folder and
     * Allow. Otherwise it opens at the top of internal storage, where ROM folders live, rather
     * than wherever Android's picker was last left, which on the Thor is often an emulator's own files.
     */
    private fun pickLibraryFolder() {
        folderPurpose = FolderPurpose.Library
        folderReplacing = null
        val start = foldcade.shell.model.romFolderOffer?.start ?: foldcade.shell.model.folderStart ?: "primary:"
        launchFolderPicker(Uri.parse(storageFolderDocument(start)), opensThere = start != "primary:")
    }

    /**
     * Android's all-files page for Foldcade. Its switch takes a touch: with the D-pad, focus
     * starts on the app's header, or on nothing in touch mode, so Foldcade's other screen says
     * what to do until the player comes back.
     */
    private fun requestAccess(access: AppAccess, fallback: () -> Unit, granted: () -> Unit) {
        if (!foldcade.deviceControl.apps) return fallback()
        foldcade.scope.launch(Dispatchers.Main.immediate) {
            val allowed = foldcade.deviceControl.grant(access, packageName)
            if (isDestroyed || isFinishing) return@launch
            if (allowed) granted() else if (resumed) fallback()
            else if (access == AppAccess.Settings) brightnessRequest = null
        }
    }

    private var brightnessRequest: Effect.AllowBrightness? = null

    private fun requestBrightness(change: Effect.AllowBrightness = Effect.AllowBrightness()) {
        val pending = brightnessRequest != null
        brightnessRequest = change
        if (pending) return
        val shell = foldcade.shell
        val panel = shell.model.panel
        requestAccess(AppAccess.Settings, {
            brightnessRequest = null
            startActivity(foldcade.brightness.accessIntent())
        }) {
            val latest = brightnessRequest
            brightnessRequest = null
            foldcade.refreshBrightness()
            if (shell.model.brightnessAllowed && shell.model.panel == panel && shell.model.dialog == null) {
                latest?.position?.let { dispatch(shell.touchBrightness(it)) }
                if (latest?.activate == true) dispatch(shell.onMeaning(app.foldcade.language.Meaning.Activate, hostScreen()))
            }
        }
    }

    private fun requestUsageAccess() = requestAccess(AppAccess.Usage, {
        startFirst(listOf(UsageAccess(this).settingsIntent()))
    }) {
        reconcileUsage()
        foldcade.storageHub.refresh()
    }

    private fun openAllFilesAccess() = requestAccess(AppAccess.Files, {
        if (startFirst(AllFilesAccess(this).settingsIntents())) foldcade.shell.setAllFilesPage(true)
    }) {
        foldcade.shell.setAllFilesGranted(true)
        foldcade.refreshFoundSaveFolders()
        foldcade.refreshFolderQuietly(force = true)
    }

    /** Starts the first of [intents] Android can open. False when it has none of them. */
    private fun startFirst(intents: List<Intent>): Boolean {
        for (intent in intents) {
            try {
                startActivity(intent)
                return true
            } catch (_: ActivityNotFoundException) {
                continue
            }
        }
        return false
    }

    private fun hostScreen(): HostScreen {
        val panel = displays.panelFor(this, foldcade.store.session.defaultDisplayIsTop) ?: Panel.Bottom
        return inputScreen(panel)
    }

    /** The screen a key or a page from [panel] belongs to. The dark screen's are the grid's. */
    private fun inputScreen(panel: Panel): HostScreen {
        val session = foldcade.store.session
        return if (session.surfaceOn(panel) == Surface.Dark) session.gridPanel().screen() else panel.screen()
    }

    private fun installedPackages(packageNames: List<String>): Set<String> =
        packageNames.filter(::packageInstalled).toSet()

    private fun packageInstalled(name: String): Boolean = playerPackageInstalled(name)

    /** Several emulators can serve one platform. See [FoldcadeApp.playerFor]. */
    private fun playerFor(game: ShelfGame): Player? = game.platformId?.let { foldcade.playerFor(game.id, it) }

    private val usageReconcile = UsageReconcile()

    /**
     * A week of usage events is too much for the frame that is resuming.
     * The query runs on the app scope, and the result is applied only if this
     * screen is still in front.
     */
    private fun reconcileUsage(permissions: Job? = null) {
        val startedAt = System.currentTimeMillis()
        usageReconcile.request(
            scope = foldcade.scope,
            deliver = Dispatchers.Main.immediate,
            alive = { resumed && !isDestroyed },
            read = {
                permissions?.join()
                val access = UsageAccess(this@FoldcadeHomeActivity)
                val granted = access.granted()
                val samples = if (granted) {
                    access.samples(startedAt - UsageAccess.LOOKBACK_MS, startedAt)
                } else {
                    emptyList()
                }
                UsageSnapshot(granted, samples)
            },
            publish = { snapshot ->
                val now = System.currentTimeMillis()
                foldcade.plays.applyUsage(snapshot.granted, snapshot.samples, now)
                foldcade.shell.setUsageGranted(snapshot.granted)
                foldcade.shell.maybeOfferUsageAccess(
                    foldcade.plays.hasTrackedSession(),
                    snapshot.granted,
                    hostScreen(),
                )
            },
        )
    }

    private fun clearPendingLaunch() {
        pendingLaunch = null
        pendingBackend = null
        closeConfirmed = false
    }

    /** The generation this activity started, so its destruction does not cancel a later one. */
    private var ownedLaunch: Int? = null

    private fun beginLaunch(subject: String? = null): Int = foldcade.launchWork.begin(subject).also { ownedLaunch = it }

    /** Drops an in-flight launch so a late result cannot open a missing-player dialog. */
    private fun cancelLaunches() {
        foldcade.launchProgress.end()
        foldcade.launchWork.cancel()
        clearPendingLaunch()
        pendingGameResume = null
        retroArchRetry = null
        firstPlayHold = null
    }

    private fun launchCurrent(generation: Int): Boolean = foldcade.launchWork.current(generation)

    /** True while the hero says what a launch is doing, with nothing over the picker. */
    private fun launchShown(): Boolean = foldcade.shell.model.let { model ->
        model.dialog == null && model.saveConflict == null && model.panel == null && model.savePicker == null && model.saveFix == null &&
            !model.connectOpen && model.settings == null && model.playActivity == null && model.gameAbout == null && foldcade.shell.find == null
    } && foldcade.launchProgress.visible(foldcade.launchWork.active || foldcade.launchWork.waitingToLight)

    private fun presentMissing(name: String, generation: Int) {
        if (!launchCurrent(generation)) return
        foldcade.shell.present(missingPlayerDialog(name, hostScreen(), canGet = PlayerPages.of(name) != null))
    }

    /** The game already on both screens, by name, for the dialog that asks to close it. */
    private fun runningBothPanelTitle(): String? {
        val session = foldcade.store.session
        val app = listOfNotNull(session.topApp, session.bottomApp).firstOrNull { it.occupiesBothDisplays } ?: return null
        return foldcade.runningOn(app.id)?.title?.takeIf { it.isNotBlank() }
    }

    /** Open the listing from the screen where Settings is active. */
    private fun openEmulatorLink(url: String) {
        val storeIntent = emulatorStoreIntent(url)
        if (storeIntent == null || storeIntent.resolveActivity(packageManager) == null) {
            openWebPage(url)
            return
        }
        val home = settingsHome()
        storeIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val panel = displays.panelFor(home, foldcade.store.session.defaultDisplayIsTop)
        foldcade.store.handoffAndroidSetting(panel) {
            try {
                home.startActivity(storeIntent)
                true
            } catch (_: ActivityNotFoundException) { false }
        }
    }

    /**
     * Android's own uninstall for a catalog emulator, after its replace dialog warned what it
     * erases. Android asks again before it removes anything; Foldcade never removes it itself.
     */
    private fun uninstallApp(packageName: String) {
        val catalog = foldcade.apkPluginCatalogs[packageName]?.takeIf { it.canReplaceEmulator() } ?: return
        val home = settingsHome()
        val panel = displays.panelFor(home, foldcade.store.session.defaultDisplayIsTop)
        foldcade.store.handoffAndroidSetting(panel) {
            try {
                home.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName")))
                foldcade.shell.setUninstallAsk(app.foldcade.language.InstallAsk(
                    catalog.source, update = false, screen = home.hostScreen(), uninstall = true,
                ))
                true
            } catch (_: ActivityNotFoundException) { false }
        }
    }

    /** The Home on the screen Settings is open on, so what it opens lands where the player is looking. */
    private fun settingsHome(): FoldcadeHomeActivity {
        val defaultDisplayIsTop = foldcade.store.session.defaultDisplayIsTop
        return foldcade.shell.model.settings?.let { page ->
            val assignment = displays.assignment(defaultDisplayIsTop)
            val displayId = if (page.screen == HostScreen.Top) assignment.topDisplayId else assignment.bottomDisplayId
            displayId?.let(foldcade::homeOnDisplay)
        } ?: this
    }

    private fun openWebPage(url: String, screen: HostScreen? = null) {
        openSettingsPage(WebPageActivity::class.java, on = screen) {
            it.putExtra(WebPageActivity.URL, url)
        }
    }

    private fun retryStorageLaunch(pending: PendingBackendLaunch, retryStorageRestore: Boolean = false) {
        launchScreen = pending.screen
        foldcade.shell.armRestoreReveal(pending.route.tileId)
        launchBackendGame(pending.title, pending.platformId, pending.route, fresh = pending.fresh, retryStorageRestore = retryStorageRestore)
    }

    private fun continueStorageLaunch(pending: PendingBackendLaunch, problem: StorageRestoreProblem, button: DialogButton) {
        val generation = beginLaunch(pending.route.tileId)
        foldcade.launchWork.job = foldcade.scope.launch {
            val stopped = try {
                foldcade.saveFlow.withLock { foldcade.store.answerStorageSaveRestore(problem, button) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w("Foldcade", "Could not record the Storage save restore choice", failure)
                StorageRestoreProblem.CannotPlace()
            }
            withContext(Dispatchers.Main.immediate) {
                if (!launchCurrent(generation)) return@withContext
                foldcade.launchWork.job = null
                if (stopped == null) {
                    foldcade.shell.noteStorageSaveSyncChanged()
                    retryStorageLaunch(pending)
                } else showSaveNotPlaced(pending.title, pending, StorageRestoreStop(problem = stopped))
            }
        }
    }

    private fun onDialog(effect: Effect.DialogChoice) {
        if (effect.kind == DialogKind.ThorSetup || effect.kind == DialogKind.RestoreThorSetup) {
            val playerId = effect.subject ?: return
            when (effect.button) {
                DialogButton.ApplyThorSetup -> changeThorSetup(playerId, restore = false)
                DialogButton.RestoreThorSetup -> if (effect.kind == DialogKind.ThorSetup)
                    foldcade.shell.showDialog(app.foldcade.language.restoreThorSetupDialog(playerId, hostScreen()))
                    else changeThorSetup(playerId, restore = true)
                DialogButton.CloseAzahar, DialogButton.CloseAzaharRestore -> {
                    val name = foldcade.thorPresets.packageToClose()
                    foldcade.scope.launch {
                        if (name == null || stopForSetup(name)) {
                            changeThorSetup(playerId, restore = effect.button == DialogButton.CloseAzaharRestore)
                        } else withContext(Dispatchers.Main.immediate) {
                            openAndroidSetting(AndroidSetting.AppInfo, name)
                        }
                    }
                }
                DialogButton.ThorAppInfo -> foldcade.thorPresets.packageToClose()?.let { name ->
                    startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", name, null)))
                }
                DialogButton.ThorFileAccess -> openAllFilesAccess()
                DialogButton.ChooseSaveFolder -> choosePlayerSave(playerId)
                else -> Unit
            }
            return
        }

        when (effect.kind) {
            DialogKind.MissingDlc -> {
                val generation = if (effect.button == DialogButton.NotNow) null else beginLaunch()
                foldcade.scope.launch(Dispatchers.Main.immediate) {
                    val launch = try {
                        foldcade.shell.recoverDlc(effect.subject, effect.button)
                    } catch (error: PluginException) {
                        foldcade.shell.present(DialogState(DialogKind.Ok, "Couldn’t change game files",
                            error.message ?: "Try playing again.", listOf(DialogButton.Ok), 0, 0, hostScreen()))
                        return@launch
                    }
                    if (generation != null && launch != null) launchAfterGameFiles(generation, launch)
                }
            }
            DialogKind.RecompSetup -> foldcade.launchAsk?.takeIf { it.first == effect.subject }?.second?.complete(effect.button)
            // The reducer answers a port's own dialogs itself ([app.foldcade.language.recompDialogEffect]).
            DialogKind.RecompKey, DialogKind.RecompSaves, DialogKind.EmulatorReplace -> Unit
            DialogKind.SaveFolderFine -> if (effect.button == DialogButton.KeepWatchingSaveFolder) {
                val incident = foldcade.saveProtection.incidents().firstOrNull { it.id == effect.subject && canConfirmSaveLocation(it) }
                if (incident != null) foldcade.scope.launch {
                    val player = foldcade.plugins.playerIds().mapNotNull(foldcade.plugins::player).firstOrNull { it.saveFolderId() == incident.playerKey }
                    if (player != null) foldcade.saveProbes.markBound(player)
                    foldcade.saveProtection.close(incident.id)
                    foldcade.refreshSaveProtection()
                    withContext(Dispatchers.Main.immediate) { foldcade.shell.closeSaveFix() }
                }
            }
            DialogKind.StorageSaveRestore -> {
                val ask = foldcade.hostedAsk
                foldcade.hostedAsk = null
                cancelLaunches()
                val pending = ask?.pending ?: return
                when (effect.button) {
                    DialogButton.TryAgain -> retryStorageLaunch(pending, retryStorageRestore = true)
                    DialogButton.StartWithoutIt, DialogButton.PlayWithoutSaveSync ->
                        ask.storageRestore?.let { continueStorageLaunch(pending, it, effect.button) }
                    else -> Unit
                }
            }
            DialogKind.SaveProtection -> when (effect.button) {
                DialogButton.SetUpSaves, DialogButton.FixSaves, DialogButton.ChooseSaves, DialogButton.PutSaveBack, DialogButton.Allow -> effect.subject?.let(::openSaveFix)
                DialogButton.PlayWithoutSyncing -> {
                    val pending = foldcade.hostedAsk?.pending
                    foldcade.hostedAsk = null
                    pending?.let { launchScreen = it.screen; launchBackendGame(it.title, it.platformId, it.route, it.fresh, saveSyncDeclinedFor = it.playerId) }
                }
                else -> { foldcade.hostedAsk = null; cancelLaunches() }
            }
            DialogKind.SettingFix -> effect.subject?.let { saveSetting(it, effect.button) }
            DialogKind.ThorSetup, DialogKind.RestoreThorSetup -> Unit
            DialogKind.Brightness -> if (effect.button == DialogButton.Allow) {
                requestBrightness()
            }
            DialogKind.NoticeAccess -> if (effect.button == DialogButton.Allow) {
                startFirst(NoticeListener.accessIntents(this))
            }
            DialogKind.Notice -> Unit
            DialogKind.UsageAccess -> {
                foldcade.store.setUsagePromptOffered()
                if (effect.button == DialogButton.Allow) requestUsageAccess()
            }
            DialogKind.Home -> {
                foldcade.store.setHomePromptSettled()
                if (effect.button == DialogButton.UseAsHome) requestHome()
            }
            DialogKind.FindGames -> {
                foldcade.store.setFindGamesOffered()
                if (effect.button == DialogButton.Allow) openAllFilesAccess()
            }
            DialogKind.AddGames -> {
                foldcade.store.setAddGamesAsked()
                when (effect.button) {
                    DialogButton.FindGames -> {
                        foldcade.store.setFindGamesOffered()
                        openAllFilesAccess()
                    }
                    // The dialog said what to choose, so the picker needs no explainer of its own.
                    DialogButton.AddFolder -> {
                        foldcade.shell.noteFolderExplained()
                        pickLibraryFolder()
                    }
                    DialogButton.SignInRomm -> {
                        foldcade.shell.openAddRomm()
                        beginRommDeviceCode()
                    }
                    else -> Unit
                }
            }
            // Continue on the explainer, or Add a folder on a pick that held no games.
            DialogKind.Folder -> if (effect.button == DialogButton.ContinueGrant || effect.button == DialogButton.AddFolder) {
                foldcade.shell.noteFolderExplained()
                pickLibraryFolder()
            }
            DialogKind.Ok -> {
                cancelLaunches()
                if (effect.button == DialogButton.Wifi) dispatch(Effect.OpenAndroidSetting(AndroidSetting.Wifi))
                if (effect.button == DialogButton.Storage) foldcade.shell.openStoragePage(StorageTab.Games)
            }
            DialogKind.ReLogin -> if (effect.button == DialogButton.SignInRomm) {
                foldcade.shell.openRommRecovery()
                beginRommDeviceCode()
            }
            DialogKind.MissingPlayer -> {
                cancelLaunches()
                if (effect.button == DialogButton.GetPlayer) {
                    effect.subject?.let(PlayerPages::of)?.let { openWebPage(it, effect.screen) }
                }
            }
            DialogKind.ClosePlayer -> if (effect.button == DialogButton.CloseIt) {
                closeConfirmed = true
                pendingLaunch?.let { launchGame(it) }
            } else {
                cancelLaunches()
            }
            DialogKind.ForgetArtKey -> if (effect.button == DialogButton.ForgetKey) forgetArtKey()
            DialogKind.CheevosSignOut -> if (effect.button == DialogButton.SignOut) foldcade.cheevos.signOut()
            // Its only button is Not now, which stops waiting for the code.
            DialogKind.PairHost -> foldcade.cancelMoonlightPairing()
            DialogKind.ForgetHost -> if (effect.button == DialogButton.ForgetHost) effect.subject?.let(foldcade::forgetMoonlightHost)
            DialogKind.RetroArchCores -> when (effect.button) {
                DialogButton.ContinueGrant -> showRetroArchCores(retroArchRetry)
                // Back stops the launch it held. The offer stays, so the next start asks again.
                DialogButton.Dismiss -> cancelLaunches()
                // Play anyway, or the first run's Not now: launches try the system's first core from now on.
                else -> settleRetroArchCores()
            }
            DialogKind.FirstPlay -> answerFirstPlay(effect.button)
            DialogKind.GameFolderAccess -> answerGameFolderAccess(effect.button)
            DialogKind.EdenRestart -> if (effect.subject != null) {
                foldcade.edenCloseAsk?.takeIf { it.first == effect.subject }?.second?.complete(effect.button == DialogButton.CloseEden || effect.button == DialogButton.CloseEdenDuo)
            } else if (effect.button == DialogButton.ContinueGrant) {
                val pkg = edenRestartPackage
                edenRestartPackage = null
                if (pkg != null) openAndroidSetting(AndroidSetting.AppInfo, pkg)
            } else {
                // Not now only closes. The pending restart stays until Eden is force-stopped or the device restarts.
                edenRestartPackage = null
            }
            DialogKind.EdenWrongFolder -> when (effect.button) {
                DialogButton.TryAgain -> openEdenFolder(pendingBackend != null || pendingLaunch != null, settingsPlayerId)
                // Back never starts a held launch.
                DialogButton.Dismiss -> cancelLaunches()
                else -> declineEdenFolder()
            }
            DialogKind.RetroArchSetup -> {
                if (effect.button == DialogButton.AllowFiles) openRetroArchPermissions() else {
                    cancelLaunches()
                    if (effect.button == DialogButton.OpenRetroArch) openRetroArch()
                }
            }
            DialogKind.RetroArchDownload -> {
                val retry = retroArchRetry
                if (effect.button == DialogButton.TryAgain) retryAfterRetroArchCores(retry) else {
                    cancelLaunches()
                    if (effect.button == DialogButton.OpenRetroArch) openRetroArch()
                }
            }
            DialogKind.PlayHistory -> when (effect.button) {
                DialogButton.ExportPlay -> startPicker(PlayCopy.notSaved) { playExport.launch(playHistoryFileName()) }
                DialogButton.ImportPlay -> startPicker(PlayCopy.unreadable) { playImport.launch(arrayOf("application/zip", "application/octet-stream")) }
                else -> Unit
            }
            DialogKind.PlayHistoryDone -> Unit
            DialogKind.Backup -> when (effect.button) {
                DialogButton.BackUp -> startPicker(BackupCopy.notSaved, backup = true) { setupExport.launch("Foldcade backup ${java.time.LocalDate.now()}.zip") }
                DialogButton.PickRestore -> startPicker(BackupCopy.unreadable, backup = true) { setupImport.launch(arrayOf("application/zip", "application/octet-stream")) }
                DialogButton.UndoRestore -> readSetup(RestoreAction.Undo) { foldcade.setupBackups.before.inputStream() }
                DialogButton.RedoRestore -> readSetup(RestoreAction.Redo) { foldcade.setupBackups.before.inputStream() }
                else -> Unit
            }
            DialogKind.RestoreBackup -> {
                val backup = foldcade.pendingSetupRestore
                val action = foldcade.pendingSetupAction
                foldcade.pendingSetupRestore = null
                foldcade.pendingSetupAction = RestoreAction.Restore
                if (effect.button in setOf(DialogButton.RestoreBackup, DialogButton.UndoRestore, DialogButton.RedoRestore) && backup != null) restoreSetup(backup, action)
                else foldcade.scope.launch { foldcade.setupBackups.discard(backup) }
            }
            // The shell answers it itself: Sign out forgets RomM, Not now only closes.
            DialogKind.RommSignOut, DialogKind.OpenWithWithoutSync, DialogKind.OlderVersion -> Unit
            DialogKind.BackupDone -> when (effect.subject) {
                "restored" -> foldcade.scope.launch { foldcade.setupBackups.result.delete() }
                "restore-failed" -> foldcade.scope.launch { foldcade.setupBackups.acknowledgeFailure() }
            }
            DialogKind.EdenSaveHold -> {
                val ask = foldcade.hostedAsk
                foldcade.hostedAsk = null
                if (effect.button == DialogButton.OpenPeanuts) {
                    cancelLaunches()
                    openPlayerApp(PEANUTS_PLAYER)
                } else answerUnresolvedSaveHold(
                    effect.button,
                    cancel = ::cancelLaunches,
                    openPlayer = { ask?.playerId?.let(::openPlayerApp) },
                    playWithoutSyncing = {
                        ask?.pending?.let { pending ->
                            launchScreen = pending.screen
                            launchBackendGame(pending.title, pending.platformId, pending.route, pending.fresh, saveSyncDeclinedFor = pending.playerId)
                        }
                    },
                )
            }
            DialogKind.HostedSaves -> {
                val ask = foldcade.hostedAsk
                foldcade.hostedAsk = null
                val pending = ask?.pending
                val playerId = ask?.playerId
                when {
                    effect.button == DialogButton.OpenPlayer || effect.button == DialogButton.SetUpSaves -> {
                        cancelLaunches()
                        // Asked by a game: back from the player, Home returns to that game, not the player's tile.
                        playerId?.let { openPlayerApp(it, returnTo = setupReturnTile(ask)) }
                    }
                    // Back stops the launch. Only Play without syncing starts it.
                    effect.button == DialogButton.Dismiss -> cancelLaunches()
                    pending != null -> {
                        launchScreen = pending.screen
                        launchBackendGame(pending.title, pending.platformId, pending.route, pending.fresh, saveSyncDeclinedFor = pending.playerId)
                    }
                }
            }
            DialogKind.CloseGame -> {
                val asked = foldcade.closeGameAsk
                foldcade.closeGameAsk = null
                if (effect.button == DialogButton.ContinueFix) effect.subject?.let(::closeGameForRepair)
                if (effect.button == DialogButton.CloseIt && asked != null) closeGame(asked)
            }
            DialogKind.BuildShaders -> if (effect.button == DialogButton.OpenBanana) openBananaShaders()
            DialogKind.RestartGame -> {
                val asked = foldcade.restartAsk
                foldcade.restartAsk = null
                if (effect.button == DialogButton.Restart && asked != null) restartGame(asked)
            }
            DialogKind.ResumeGame -> {
                val resume = pendingGameResume
                pendingGameResume = null
                if (effect.button == DialogButton.ContinueGrant || effect.button == DialogButton.Resume) resume?.invoke()
            }
            DialogKind.FirmwareFolder -> {
                if (effect.button == DialogButton.ChooseSaveFolder) {
                    foldcade.plugins.player(effect.subject ?: return)?.let(::openFirmwareFolder)
                }
            }
            DialogKind.PeanutsRecovery ->
                if (effect.button == DialogButton.OpenPeanuts) openPlayerApp(PEANUTS_PLAYER)
            // Back stops the launch the ask held. Only its own button plays without syncing.
            DialogKind.SaveFolder -> if (effect.button == DialogButton.Dismiss) {
                cancelLaunches()
            } else if (pendingBackend != null) {
                val pending = pendingBackend ?: return
                if (effect.button == DialogButton.ChooseSaveFolder) {
                    if (foldcade.plugins.player(pending.playerId) is EdenPlayer) {
                        openEdenFolder(true, pending.playerId)
                    } else {
                        folderPurpose = FolderPurpose.SaveOffer
                        settingsPlayerId = pending.playerId
                        openSaveFolderPicker(foldcade.plugins.player(pending.playerId))
                    }
                } else if (effect.button == DialogButton.PlayWithoutSyncing) {
                    skipSaveFolderAndLaunch()
                } else {
                    cancelLaunches()
                }
            } else if (effect.button == DialogButton.ChooseSaveFolder) {
                val eden = playerForPendingLaunch()
                if (eden is EdenPlayer) {
                    openEdenFolder(true, eden.id)
                } else {
                    folderPurpose = FolderPurpose.LaunchOffer
                    openSaveFolderPicker(playerForPendingLaunch())
                }
            } else {
                skipSaveFolderAndLaunch()
            }
        }
        foldcade.shell.showQueuedPrompt()
    }

    private fun saveRommToken() {
        val origin = normalizeSetupOrigin(foldcade.shell.model.connectOrigin) ?: return
        val token = foldcade.shell.connectToken.trim()
        if (token.isEmpty()) return
        deviceCodeJob?.cancel()
        validateRommToken(origin, token)
    }

    /** Check once, then store only if this is still the form that submitted the token. */
    private fun validateRommToken(origin: String, token: String) {
        val instanceId = RommCredentials.PLUGIN_ID
        val ticket = foldcade.shell.beginSetupValidation() ?: return
        foldcade.scope.launch {
            try {
                val result = try {
                    RommClient(
                        origin = origin,
                        accessToken = { token },
                        connectTimeout = Duration.ofSeconds(4),
                        readTimeout = Duration.ofSeconds(4),
                    ).use { it.confirmSignIn() }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    RommSignInResult.StayOnForm("Could not check this RomM server. Check the address and try again.")
                }
                val current = withContext(Dispatchers.Main.immediate) {
                    if (!foldcade.shell.setupValidationCurrent(ticket)) false else {
                        foldcade.shell.showSetupHint(result.hint, retry = true)
                        true
                    }
                }
                if (!current || result !is RommSignInResult.Accepted) return@launch
                foldcade.editCredentials {
                    if (!withContext(Dispatchers.Main.immediate) { foldcade.shell.setupValidationCurrent(ticket) }) return@editCredentials
                    var newServer = false
                    val saved = try {
                        val before = foldcade.store.rommOrigin()
                        newServer = before == null || normalizeSetupOrigin(before) != origin
                        // Its tiles name the old server's ROM ids until the new one lists its games.
                        if (newServer) {
                            withContext(Dispatchers.Main.immediate) { foldcade.shell.noteServerChanged(instanceId) }
                        }
                        saveRommConnection(foldcade.store, foldcade.credentials, origin, token)
                        true
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        false
                    }
                    if (saved) {
                        foldcade.publishRomm()
                        foldcade.art.forgetMisses()
                    }
                    withContext(Dispatchers.Main.immediate) {
                        // Before the refresh, so only a list from the server now saved clears the hold.
                        foldcade.shell.settleServerChange(instanceId)
                        if (saved) {
                            refreshRommSignedIn()
                            if (foldcade.shell.setupValidationCurrent(ticket)) {
                                foldcade.shell.closeConnect()
                                // A new server is the moment to get every emulator's saves onto it.
                                // Not beside a running game: the page would take the controls from it.
                                if (newServer && Panel.entries.none { foldcade.store.session.externalOn(it) != null }) foldcade.shell.offerSaveSetup(hostScreen())
                            }
                            foldcade.syncRomm()
                        } else if (foldcade.shell.setupValidationCurrent(ticket)) {
                            foldcade.shell.showSetupHint("Could not save the RomM credentials. Try again.", retry = true)
                        }
                    }
                }
            } finally {
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    foldcade.shell.settleServerChange(instanceId)
                    foldcade.shell.finishSetupValidation(ticket)
                }
            }
        }
    }

    private fun refreshRommSignedIn() {
        foldcade.refreshSaveService(RommCredentials.PLUGIN_ID)
        foldcade.shell.setSignedIn(
            listOfNotNull(foldcade.store.rommOrigin()?.let { SignedInBackend(RommCredentials.PLUGIN_ID, "RomM") }) +
                foldcade.shell.model.signedIn.filter { it.pluginId != RommCredentials.PLUGIN_ID },
        )
    }

    /**
     * Device code is the main path once an origin is on the form. Paste stays in the token field.
     * The code follows the address on this form, including a phone's explicit choice.
     */
    internal fun beginRommFromPhone(origin: String) {
        foldcade.shell.chooseRommOrigin(origin)
        beginRommDeviceCode()
    }

    private fun beginRommDeviceCode() {
        deviceCodeJob?.cancel()
        val visit = foldcade.shell.beginDeviceCodeAttempt()
        deviceCodeJob = foldcade.scope.launch {
            var pairedRevision: Int? = null
            while (withContext(Dispatchers.Main.immediate) { foldcade.shell.deviceCodeVisitCurrent(visit) }) {
                val (revision, origin) = withContext(Dispatchers.Main.immediate) {
                    foldcade.shell.connectOriginRevision to normalizeSetupOrigin(foldcade.shell.model.connectOrigin)
                }
                if (origin == null || revision == pairedRevision) {
                    delay(200)
                    continue
                }
                delay(400)
                if (!withContext(Dispatchers.Main.immediate) { foldcade.shell.deviceCodeFormCurrent(visit, revision) }) continue
                pairedRevision = revision
                // Keep the existing token's server-switch policy; restored setups have no visible token.
                val mayConfigure = mayPairRommOrigin(foldcade.store.rommOrigin(), origin, foldcade.store.restoreCredentials(foldcade.credentials))
                if (!withContext(Dispatchers.Main.immediate) {
                    if (!foldcade.shell.deviceCodeFormCurrent(visit, revision)) false
                    else if (!mayConfigure) {
                        foldcade.shell.showSetupHint(app.foldcade.language.RommPhoneCopy.changeServerToken, retry = true)
                        false
                    } else true
                }) continue
                try {
                    // An attempt owns its own wiring. Only validateRommToken publishes an accepted origin.
                    val pairing = requireNotNull(app.foldcade.plugins.romm.RommPlugins.supply).pendingSignIn(origin)
                    val outcome = pollRommDeviceCode(pairing, visit, revision)
                    withContext(Dispatchers.Main.immediate) {
                        if (foldcade.shell.deviceCodeFormCurrent(visit, revision)) {
                            when (outcome) {
                                is DeviceCodePoll.Approved -> validateRommToken(origin, outcome.token)
                                DeviceCodePoll.Expired -> foldcade.shell.showSetupHint(Copy.rommCodeExpired, retry = true)
                                DeviceCodePoll.Denied -> foldcade.shell.showSetupHint(Copy.rommCodeDenied, retry = true)
                                else -> Unit
                            }
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    withContext(Dispatchers.Main.immediate) {
                        if (foldcade.shell.deviceCodeFormCurrent(visit, revision)) {
                            foldcade.shell.showSetupHint(Copy.rommCodeUnavailable, retry = true)
                        }
                    }
                }
            }
        }
    }

    private suspend fun pollRommDeviceCode(pairing: app.foldcade.api.plugin.LibraryBackend, visit: Int, originRevision: Int): DeviceCodePoll = pollDeviceCode(
        begin = { pairing.beginDeviceCode() },
        poll = { code ->
            val current = withContext(Dispatchers.Main.immediate) { foldcade.shell.deviceCodeFormCurrent(visit, originRevision) }
            if (current) pairing.pollDeviceCode(code) else DeviceCodePoll.Expired
        },
        onChallenge = { challenge ->
            withContext(Dispatchers.Main.immediate) {
                if (foldcade.shell.deviceCodeFormCurrent(visit, originRevision)) {
                    foldcade.shell.showDeviceCode(app.foldcade.language.PairingCode(challenge.userCode, challenge.verificationUrl))
                }
            }
        },
    )

    private fun forgetArtKey() {
        foldcade.scope.launch {
            foldcade.editCredentials {
                val forgotten = try {
                    foldcade.credentials.forgetPlugin(SteamGridDb.CREDENTIAL_ID)
                    true
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    false
                }
                if (forgotten) foldcade.steamGridDbKey = null
                withContext(Dispatchers.Main.immediate) {
                    if (forgotten) foldcade.shell.setArtKeySaved(false)
                }
            }
        }
    }

    private fun forget(pluginId: String) {
        foldcade.scope.launch {
            foldcade.editCredentials {
                val forgotten = try {
                    if (pluginId == RommCredentials.PLUGIN_ID) {
                        removeRommServer(foldcade.credentials, foldcade.store)
                    } else {
                        foldcade.credentials.forgetPlugin(pluginId)
                    }
                    true
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    false
                }
                if (forgotten) {
                    foldcade.publishRomm()
                    if (pluginId == RommCredentials.PLUGIN_ID && foldcade.plugins.library(pluginId) != null) {
                        try {
                            foldcade.plugins.configure(pluginId, mapOf(ROMM_ORIGIN_KEY to ""))
                            foldcade.plugins.disconnect(pluginId)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            Log.w("Foldcade", "Could not close RomM connection $pluginId", failure)
                        }
                    }
                    foldcade.syncRomm()
                }
                withContext(Dispatchers.Main.immediate) {
                    if (forgotten) {
                        if (pluginId == RommCredentials.PLUGIN_ID) {
                            foldcade.shell.reportRestoreSources(setOf("romm"))
                            foldcade.shell.dropLibrary(pluginId)
                        }
                        foldcade.shell.setSignedIn(
                            foldcade.shell.model.signedIn.filter { it.pluginId != pluginId },
                        )
                    } else {
                        foldcade.shell.askToSignInAgain()
                    }
                }
            }
        }
    }

    private fun openSaveFix(id: String) {
        val incident = foldcade.saveProtection.incident(id) ?: return
        val player = foldcade.plugins.playerIds().mapNotNull(foldcade.plugins::player).firstOrNull { it.saveFolderId() == incident.playerKey }
        val hosted = player is app.foldcade.plugins.duckstation.DuckStationPlayer &&
            (incident.kind != app.foldcade.language.IncidentKind.MaybeNewSave || incident.hostedCardMismatch)
        val automatic = foldcade.shell.model.automaticLaunchMode(player?.packageNames?.firstOrNull())
        val steps = when {
            incident.hostedCardMismatch -> app.foldcade.language.SaveProtectionCopy.hostedCardSteps
            incident.besideGame -> SaveProtectionCopy.besideLocationSteps(incident, automatic)
            else -> (player as? app.foldcade.api.plugin.SaveLocationProbe)?.locationSteps
                ?: (player as? app.foldcade.api.plugin.HostedSaveFolder)?.hostedFolderSteps
        }
        val route = foldcade.hostedAsk?.pending?.route ?: foldcade.savePickerRequest?.route
        val owner = incident.subject?.game() ?: route?.saves?.takeIf(incident::appliesTo)
            ?: incident.gameIds.singleOrNull()
                ?.takeIf { incident.hostedCardMismatch || incident.armsX2OutsideCard || incident.besideGame || incident.dolphinCustomCard }
                ?.let(foldcade.shell::saveGame)
        // Settings and Set up saves fix the folder itself, even when the incident remembers the game that found it.
        val fromSettings = foldcade.shell.model.let { it.settings != null || it.saveSetup != null }
        // A launch this incident stopped: the finished page can carry it on.
        val held = foldcade.hostedAsk?.pending?.takeIf { incident.appliesTo(it.route.saves) }
        val page = foldcade.shell.openSaveFix(incident, steps ?: SaveProtectionCopy.locationSteps(incident.playerKey, automatic,
            privateStick = player is PpssppPlayer && player.duo && canLinkPrivateStick()), player?.id,
            owner = owner, offline = !foldcade.hasValidatedNetwork(), playerManagesFolder = hosted, fromSettings = fromSettings,
            // The picker opens at a provider emulator's own root, and at the folder a fix ends on: nothing to find.
            pickerOpensThere = player?.checksProviderSaveRoot == true, heldGame = held?.title)
        foldcade.scope.launch { foldcade.refreshSaveFixDetails(incident) }
        if (!hosted && !incident.isEdenGrant && !incident.isEdenSessionChange && !incident.dolphinCustomCard) {
            if (page.hasRommDestination && incident.kind == app.foldcade.language.IncidentKind.MaybeNewSave && incident.repair is app.foldcade.language.RepairState.Choosing)
                chooseRepairSave(id)
            else retrySaveRepair(id, start = true)
        }
        if (owner == null || !page.hasRommDestination) return
        foldcade.scope.launch {
            val receipts = try { foldcade.plugins.library(owner.backendId)?.saveReceipts(owner).orEmpty() }
                catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { emptyMap() }
            val hasVersions = receipts.isNotEmpty() || try { foldcade.plugins.serverSaves(owner.backendId, owner).isNotEmpty() }
                catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { false }
            val receipt = receipts.values.filterNotNull().minOrNull()
            // Only a copy Foldcade has seen on RomM is claimed.
            if (receipt == null && !hasVersions) return@launch
            withContext(Dispatchers.Main.immediate) {
                foldcade.shell.updateSaveFix(incident.id) { it.copy(safe = app.foldcade.language.SaveFixSafe(owner.label, receipt)) }
            }
        }
    }

    private fun closeGameForRepair(id: String) {
        val incident = foldcade.saveProtection.incident(id) ?: return
        if (incident.repair !is app.foldcade.language.RepairState.WaitingForClose) return
        val name = foldcade.repairClosePackage(incident)
        if (name == null) {
            retrySaveRepair(id, confirmedAtMillis = System.currentTimeMillis())
            return
        }
        val running = foldcade.runningGames.forPackage(name)
        if (running != null) {
            closeGame(running.copy(companions = emptyList()))
            return
        }
        // After process death there may be an Android task without a tile. The user confirmed
        // Close for this package. Keep the same shutdown settling and read-back as tile Close.
        val displayId = display?.displayId ?: return
        if (!foldcade.closingPlayers.add(name)) return
        foldcade.scope.launch {
            try {
                foldcade.saveFlow.withLock {
                    foldcade.refreshStopPolicy(name)
                    val closed = withContext(Dispatchers.Main.immediate) {
                        val trackedApp = foldcade.store.repairPlayerOpenedAt(name) != null
                        if (foldcade.launchWork.active || !(foldcade.runningGames.mayHold(name) || trackedApp) ||
                            foldcade.runningGames.forPackage(name) != null || !clearBehindHome(name, displayId)) return@withContext false
                        foldcade.store.noteRepairPlayerClosed(name)
                        foldcade.runningGames.noteHolding(name, closed = true)
                        true
                    }
                    if (closed) {
                        delay(CLOSE_SETTLE_MS)
                        reconcileClosedPlayerReturns(name, foldcade.store, foldcade.plugins::player) { reconcileLocked(it).done }
                    }
                }
            } finally {
                withContext(NonCancellable + Dispatchers.Main.immediate) { foldcade.closingPlayers.remove(name) }
                foldcade.resumeSaveRepairs()
            }
        }
    }

    private fun retrySaveRepair(id: String, start: Boolean = false, confirmedAtMillis: Long? = null) {
        foldcade.scope.launch {
            foldcade.advanceSaveRepair(id, start, confirmedAtMillis = confirmedAtMillis)?.let { foldcade.repairFinished(it) }
        }
    }

    private fun chooseRepairSave(id: String) {
        val incident = foldcade.saveProtection.incident(id) ?: return
        val subject = incident.subject ?: return
        val choosing = incident.repair as? app.foldcade.language.RepairState.Choosing ?: return
        foldcade.scope.launch {
            val prompt = try { foldcade.saveRepairPrompt(incident, subject, choosing) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { null }
            withContext(Dispatchers.Main.immediate) {
                if (foldcade.shell.model.saveFix?.incidentId != id || isDestroyed || isFinishing) return@withContext
                if (foldcade.saveProtection.incident(id)?.repair != choosing) return@withContext
                if (prompt == null) {
                    retrySaveRepair(id, start = true)
                    return@withContext
                }
                foldcade.shell.closeSaveFix()
                foldcade.shell.presentSavePicker(null)
                foldcade.shell.presentSaveConflict(prompt)
            }
        }
    }

    internal fun continueRepairedLaunch(incident: app.foldcade.language.SaveIncident) {
        val pending = foldcade.hostedAsk?.pending ?: return
        val subject = incident.subject ?: return
        if (subject.libraryId != pending.route.saves.backendId || subject.gameId != pending.route.saves.remoteKey) return
        foldcade.hostedAsk = null
        foldcade.shell.closeSaveFix()
        clearPendingLaunch()
        launchBackendGame(pending.title, pending.platformId, pending.route, fresh = true)
    }

    private fun pickFixFolder(id: String) {
        foldcade.scope.launch(Dispatchers.Main.immediate) {
            val incident = withContext(Dispatchers.IO) {
                foldcade.saveFlow.withLock {
                    val latest = foldcade.saveProtection.incident(id)?.takeIf {
                        it.repair in setOf(app.foldcade.language.RepairState.Guided, app.foldcade.language.RepairState.NotStarted, app.foldcade.language.RepairState.Binding)
                    } ?: return@withLock null
                    foldcade.saveProtection.put(latest.copy(repair = app.foldcade.language.RepairState.Binding))
                    latest
                }
            } ?: return@launch
            val player = foldcade.plugins.playerIds().mapNotNull(foldcade.plugins::player).firstOrNull { it.saveFolderId() == incident.playerKey } ?: return@launch
            settingsPlayerId = player.id
            folderPurpose = FolderPurpose.Settings
            besideFixPickerId = incident.id.takeIf { incident.besideGame }
            val preferred = if (incident.besideGame || incident.armsX2OutsideCard || incident.dolphinCustomCard || player is RetroArchPlayer && incident.gameIds.isNotEmpty()) incident.bound
                else app.foldcade.language.saveFixTarget(incident)
            val initial = preferred?.identity?.takeIf { incident.isEdenGrant || it.startsWith("primary:") }?.let(::storageFolderDocument)
                ?: foldcade.saveFolderStart(player)
            launchFolderPicker(initial?.let(Uri::parse))
        }
    }

    private suspend fun confirmBesideSaveFolder(player: Player, incident: SaveIncident, folder: Uri) {
        val bound = incident.bound ?: return
        if (!repairFolderMatches(bound.identity, storageIdentity(folder.toString(), packageName))) {
            foldcade.shell.noteSaveFix(SaveProtectionCopy.chooseThere(bound.label))
            return
        }
        try {
            val startRepair = foldcade.saveFlow.withLock {
                val picked = storageIdentity(folder.toString(), packageName)
                val watched = foldcade.playerSaveFolder(player)?.let { storageIdentity(it, packageName) }
                confirmBesideSaveFolder(foldcade.saveProtection, incident.id, picked, watched,
                    hasRomm = { subject ->
                        subject.origin != null && subject.origin == foldcade.store.rommOrigin() &&
                            app.foldcade.plugins.romm.supportsRommRepair(foldcade.plugins.library(subject.libraryId))
                    },
                    preserveLocal = { current, subject -> withContext(Dispatchers.IO) {
                        val gamePlayer = foldcade.plugins.player(subject.playerId)?.takeIf { it.saveFolderId() == player.saveFolderId() }
                            ?: throw SaveNotPlaced()
                        val game = subject.game()
                        val target = subject.targetUri?.let { LaunchTarget.ContentUri(it) }
                        val candidate = foldcade.saveProbes.besideCandidate(gamePlayer, game, target, bound)
                        val bytes = besideBytesForRepair(candidate, current)
                        if (candidate != null && bytes != null)
                            foldcade.saveIncidentCopies.stageBackup(game, gamePlayer, candidate.spot, bytes, current)
                        candidate?.source ?: BesideSaveSource.Missing
                    } },
                    remember = { rememberSaveFolder(folder, player) })
            }
            foldcade.refreshSaveProtection(player)
            if (startRepair) retrySaveRepair(incident.id)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { foldcade.shell.noteSaveFix(Copy.saveNotPlacedBody) }
    }

    private suspend fun confirmDolphinCard(player: DolphinPlayer, incident: SaveIncident, folder: Uri) {
        val done = foldcade.saveFlow.withLock {
            withContext(Dispatchers.IO) {
                val current = foldcade.saveProtection.incident(incident.id)?.takeIf { it.repair == RepairState.Binding } ?: return@withContext false
                val watched = foldcade.playerSaveFolder(player) ?: return@withContext false
                if (storageIdentity(watched, packageName) != storageIdentity(folder.toString(), packageName)) return@withContext false
                val subject = current.subject ?: return@withContext false
                val target = subject.targetUri?.let { LaunchTarget.ContentUri(it) } ?: return@withContext false
                val game = subject.game()
                if (foldcade.playerSaves.probeSpots(player, game, target, folder.toString()).isEmpty()) return@withContext false
                if (!foldcade.saveProbes.stageDolphinAlternate(player, game, target)) throw SaveNotPlaced()
                foldcade.saveIncidentCopies.keep(game, player)
                val latest = foldcade.saveProtection.incident(incident.id) ?: return@withContext false
                foldcade.saveProtection.put(latest.copy(repair = RepairState.Done, recoveryRequired = false))
                true
            }
        }
        if (done) foldcade.refreshSaveProtection(player)
        else foldcade.shell.noteSaveFix(SaveProtectionCopy.dolphinCustomCardSteps)
    }

    /** An external save or NAND grant supplements Eden's provider grant for keys and config. */
    private suspend fun allowEdenSaveFolder(player: EdenPlayer, incident: app.foldcade.language.SaveIncident, uri: Uri) {
        val expected = incident.live ?: return
        if (uri.authority != SharedPaths.EXTERNAL_STORAGE_AUTHORITY || !containsFolder(folderDocumentId(uri.toString()), expected.identity)) {
            foldcade.shell.noteSaveFix(app.foldcade.language.SaveProtectionCopy.wrongPick(player.displayName, expected.label))
            return
        }
        val route = foldcade.hostedAsk?.pending?.route ?: foldcade.savePickerRequest?.route
        val granted = try {
            foldcade.saveFlow.withLock {
                withContext(Dispatchers.IO) {
                    // The next save operation for every game checks its local bytes before a head can be placed.
                    foldcade.saveProtection.rebound(player.saveFolderId())
                    if (!persistTreeGrant(write = true) { flags -> contentResolver.takePersistableUriPermission(Uri.parse(folderGrantUri(uri.toString())), flags) })
                        return@withContext false
                    val data = foldcade.playerSaveFolder(player) ?: return@withContext false
                    when (val access = foldcade.playerSaves.edenSaveAccess(player, data)) {
                        is EdenSaveAccess.Ready -> {
                            foldcade.saveProtection.put(incident.copy(recoveryRequired = true))
                            if (route != null && route.play.availability != Availability.RemoteOnly) {
                                val target = foldcade.plugins.ensureLocal(route.play.backendId, route.play)
                                val spots = foldcade.playerSaves.spots(player, route.saves, target, eden = access)
                                foldcade.saveIncidentCopies.stage(route.saves, player, spots, incident, mark = true)
                                foldcade.saveIncidentCopies.keep(route.saves, player)
                            }
                            val current = foldcade.saveProtection.incidents().firstOrNull { it.id == incident.id } ?: incident
                            foldcade.saveProtection.put(current.copy(repair = app.foldcade.language.RepairState.Done, recoveryRequired = false))
                            true
                        }
                        is EdenSaveAccess.NeedsGrant -> {
                            // The save root and NAND may be on separate trees. Refresh opens the next grant step.
                            foldcade.saveProtection.put(incident.copy(repair = app.foldcade.language.RepairState.NotStarted))
                            true
                        }
                        EdenSaveAccess.Unknown, EdenSaveAccess.Uninitialized -> false
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            foldcade.shell.noteSaveFix(Copy.saveNotPlacedBody)
            return
        }
        if (!granted) foldcade.shell.noteSaveFix(Copy.folderGrantFailed)
        foldcade.refreshSaveProtection(player)
        foldcade.shell.updateSaveFix(incident.id) { it.copy(offline = !foldcade.hasValidatedNetwork(), note = if (granted) null else it.note) }
    }

    private val saveFixFinishes = SaveFixFinishes()

    private fun finishSaveFix(id: String, openSaves: Boolean = true, setUp: Boolean = false, play: Boolean = false) {
        val incident = foldcade.saveProtection.incidents().firstOrNull {
            it.id == id && (it.repair == app.foldcade.language.RepairState.Done || it.isEdenSessionChange)
        }
            ?: foldcade.shell.model.saveFix?.resolved?.takeIf { it.id == id } ?: return
        val tileId = incident.gameIds.singleOrNull()?.takeIf { incident.hostedCardMismatch || incident.armsX2OutsideCard || incident.besideGame }
            ?: foldcade.hostedAsk?.pending?.route?.tileId ?: foldcade.savePickerRequest?.route?.tileId
            ?: incident.subject?.let { homeGameId(it.libraryId, it.gameId) }
        // Play carries the held launch on through the ordinary launch, which reads the folder before placing anything.
        val held = foldcade.hostedAsk?.pending?.takeIf { play && incident.appliesTo(it.route.saves) }
        if (!saveFixFinishes.begin(id)) return
        // Before the save flow: the page closes and the held launch is taken now, so no later Play or Close
        // reaches this fix, and nothing clears the launch this Play starts next.
        foldcade.hostedAsk = null
        clearPendingLaunch()
        foldcade.shell.closeSaveFix()
        // Play starts the held launch now, as A on its tile does: the tile is launching from this moment, so a
        // press on it waits for this launch, and nothing between here and the launch can drop it. A finished
        // incident no longer blocks a launch, and the launch takes the save flow itself, before or after this finish's work.
        // Fresh, as after an automatic repair ([continueRepairedLaunch]): a player still open starts over from the save placed.
        if (held != null) {
            launchScreen = held.screen
            launchBackendGame(held.title, held.platformId, held.route, fresh = true)
        }
        foldcade.scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    // Keep offline-copy references and alternate paths for the next launch's recheck.
                    foldcade.saveFlow.withLock {
                        if (incident.isEdenSessionChange) foldcade.saveProtection.close(incident.id)
                        foldcade.saveProtection.incidents().filter { it.playerKey == incident.playerKey && it.repair == app.foldcade.language.RepairState.Done &&
                            it.staged.isEmpty() && it.retroArchAlternate() == null }
                            .forEach { foldcade.saveProtection.close(it.id) }
                    }
                }
                withContext(Dispatchers.Main.immediate) {
                    // The folder is set; the player's own setup is next, on the page the fix was opened from.
                    val player = foldcade.plugins.playerIds().mapNotNull(foldcade.plugins::player).firstOrNull { it.saveFolderId() == incident.playerKey }
                    // Its setup is next: the page the fix came from has the focus on it.
                    player?.let { foldcade.shell.focusSetupRow(it.id) }
                    if (setUp) player?.let { showPlayerSetup(it.id) }
                }
                foldcade.refreshSaveProtection()
                // Offline the page only closes: Saves would just say it can't reach RomM.
                if (openSaves) withContext(Dispatchers.Main.immediate) { tileId?.let(::openSaves) }
            } finally {
                withContext(NonCancellable + Dispatchers.Main.immediate) { saveFixFinishes.end(id) }
            }
        }
    }

    private fun showSaveCheck(playerId: String) {
        val setting = foldcade.shell.model.playerSaves.firstOrNull { it.playerId == playerId } ?: return
        val copy = app.foldcade.language.SaveProtectionCopy
        val detail = when (val location = setting.location) {
            is app.foldcade.language.LocationFact.Verified -> copy.checkDetail(location, setting.label, style = foldcade.deviceStatus.status.value.dateStyle)
            is app.foldcade.language.LocationFact.Bound -> location.configDetail ?: when {
                location.cardOutside -> copy.armsX2CardOutside
                !location.configUnavailable -> copy.checkByPlaying
                playerId == ArmsX2Player.ID -> copy.armsX2ConfigUnavailableDetail
                setting.playerId == Aps3ePlayer.ID || setting.playerId == "dolphin.gamecube" -> copy.cantReadConfig
                else -> copy.configUnavailableDetail(setting.label)
            }
            else -> copy.checkByPlaying
        }
        foldcade.shell.showDialog(playerNotice("Check", detail, foldcade.shell.model.layout.menuScreen))
    }

    private fun choosePlayerSave(playerId: String) {
        clearPendingLaunch()
        val player = foldcade.plugins.player(playerId)
        if (player is HokkaidoPlayer) {
            foldcade.scope.launch(Dispatchers.Main.immediate) { showHokkaidoLink(explicit = true) }
            return
        }
        if (player is EdenPlayer) {
            openEdenFolder(false, player.id)
            return
        }
        foldcade.shell.model.playerSaves.firstOrNull { it.playerId == playerId }
            ?.let { app.foldcade.language.linkedFolderNotice(it, foldcade.shell.model.layout.menuScreen) }
            ?.let { foldcade.shell.showDialog(it); return }
        settingsPlayerId = playerId
        folderPurpose = FolderPurpose.Settings
        openSaveFolderPicker(player)
    }

    /** Optional BIOS setup opens from R1 without holding or restarting a game launch. */
    private fun openFirmwareFolder(player: Player) {
        settingsPlayerId = player.id
        if (player is RetroArchPlayer) {
            folderPurpose = FolderPurpose.Firmware
            launchFolderPicker(Uri.parse(foldcade.store.playerFirmwareFolder("retroarch") ?: app.foldcade.plugins.retroarch.DEFAULT_SAVE_FOLDER))
        } else {
            folderPurpose = FolderPurpose.Settings
            openSaveFolderPicker(player)
        }
    }

    /**
     * One handoff for all SAF trees: the free screen guides the choice until a result arrives.
     * OpenDocumentTree supplies EXTRA_INITIAL_URI and returns null for cancellation:
     * https://developer.android.com/reference/androidx/activity/result/contract/ActivityResultContracts.OpenDocumentTree
     */
    private fun launchFolderPicker(initialUri: Uri?, opensThere: Boolean = initialUri != null) {
        val playerId = when (folderPurpose) {
            FolderPurpose.RetroArchCores -> foldcade.plugins.playerIds().firstOrNull { foldcade.plugins.player(it) is RetroArchPlayer }
            FolderPurpose.Library -> null
            else -> settingsPlayerId
        }
        val guide = app.foldcade.language.FolderGuide(hostScreen(), playerId, opensThere)
        folderGuide = guide
        foldcade.shell.showFolderGuide(guide)
        try {
            folderPicker.launch(initialUri)
        } catch (failure: RuntimeException) {
            besideFixPickerId = null
            folderGuide = null
            foldcade.shell.showFolderGuide(null)
            throw failure
        }
    }

    private fun openSettingsPage(page: Class<*>, on: HostScreen? = null, configure: (Intent) -> Unit = {}) {
        // A key received on the grid still opens this page on Settings' screen.
        val screen = on ?: foldcade.shell.model.settingsActivityScreen(hostScreen())
        val assignment = displays.assignment(foldcade.store.session.defaultDisplayIsTop)
        val displayId = if (screen == HostScreen.Top) assignment.topDisplayId else assignment.bottomDisplayId
        val host = displayId?.let(foldcade::homeOnDisplay) ?: this
        // Settings may be on the free screen while Android covers its previous native page.
        foldcade.settingsPageActivity?.finish()
        foldcade.noteSettingsPage(host)
        try {
            host.startActivity(Intent(host, page).also(configure))
        } catch (failure: RuntimeException) {
            displays.panelFor(host, foldcade.store.session.defaultDisplayIsTop)?.let { panel ->
                foldcade.store.update { it.foldcadeResumed(panel) }
            }
            throw failure
        }
    }

    /** Opens the save-folder picker at the start the last look found. */
    private fun openSaveFolderPicker(player: Player?) {
        settingsPlayerId = player?.id
        launchFolderPicker(foldcade.saveFolderStart(player)?.let(Uri::parse))
    }

    /**
     * A player handed a different game may quit instead of opening it, as
     * RetroArch 1.22 does, and Foldcade comes back. For a moment after such a
     * start, coming back starts the same intent again, which opens the game.
     */
    private fun armRestart(intent: Intent, displayId: Int) {
        foldcade.pendingRestart = PendingRestart(intent, displayId, SystemClock.uptimeMillis() + RESTART_WINDOW_MS)
    }

    /** True when this return was the player quitting to switch games, and the game started again. */
    private fun restartReplacedPlayer(): Boolean {
        val pending = foldcade.pendingRestart ?: return false
        foldcade.pendingRestart = null
        if (SystemClock.uptimeMillis() > pending.until) return false
        if (playerUpdating(pending.intent.component?.packageName ?: pending.intent.`package`)) return false
        return try {
            startOnDisplay(pending.intent, pending.displayId)
            pending.intent.component?.packageName?.let(foldcade::noteRepairAppOpened)
            foldcade.externalPlay.notePlayerRestarted()
            foldcade.runningGames.forPackage(foldcade.externalPlay.packageName)?.let { running ->
                foldcade.runningGames.note(running.copy(startedAtMillis = foldcade.externalPlay.startedAtMillis ?: running.startedAtMillis))
            }
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }

    /** The launch to try again once the RetroArch cores offer is answered, and its generation. */
    private var retroArchRetry: Pair<Int, () -> Unit>? = null

    private fun Player.needsFileAccess() = opensByPath || prefersSharedFile || this is PeanutsRecompPlayer ||
        (this is RecompPlayer && entry.romRating == RecompRomRating.AUTO)

    /** Android can hide another app’s app-op. Trust the plugin’s read-back only for this start. */
    @Volatile private var grantedFiles: Pair<Int, String>? = null

    private fun playerFiles(name: String): Boolean =
        (foldcade.deviceControl.apps && grantedFiles?.let { it.second == name && launchCurrent(it.first) } == true) ||
            playerHasAllFilesAccess(name)

    private suspend fun grantPlayerFiles(player: Player, generation: Int) {
        if (!foldcade.deviceControl.apps || !player.needsFileAccess()) return
        val name = player.packageNames.firstOrNull(::packageInstalled) ?: return
        if (player is RetroArchPlayer || player is RecompPlayer) {
            // Old builds ask for READ_EXTERNAL_STORAGE instead. Keep their existing setup.
            val permissions = runCatching { packageManager.getPackageInfo(name, PackageManager.GET_PERMISSIONS).requestedPermissions }.getOrNull()
            if (android.Manifest.permission.MANAGE_EXTERNAL_STORAGE !in permissions.orEmpty()) return
        }
        if (!playerHasAllFilesAccess(name) && foldcade.deviceControl.grant(AppAccess.Files, name)) {
            withContext(Dispatchers.Main.immediate) {
                if (launchCurrent(generation)) grantedFiles = generation to name
            }
        }
    }

    private fun canLinkPrivateStick() = PpssppPlayer.DUO_PACKAGE in foldcade.dataGrant()?.bridgePackages.orEmpty() &&
        foldcade.linkedAppData() != null

    private fun setupCopy(player: Player, note: String): String {
        if (!foldcade.deviceControl.apps || !player.needsFileAccess() || player.packageNames.none(::playerFiles)) return note
        return app.foldcade.language.withFileAccess(player.id, note)
    }

    /** A start held by a player's note before its first game: whose, which launch, and how to start it again. */
    private class FirstPlayHold(val playerId: String, val generation: Int, val returnTo: String, val retry: () -> Unit)

    private var firstPlayHold: FirstPlayHold? = null

    /**
     * Shows [player]'s note before its first game from Foldcade, once, and holds the start
     * ([retry] starts it again). True when the note is up. Main thread. With another dialog up
     * the start goes ahead, and the note waits for the next one.
     */
    private fun firstPlayHeld(player: Player, generation: Int, returnTo: String, retry: () -> Unit): Boolean {
        val note = if (player is PpssppPlayer && player.duo) {
            player.duoSetup(privateStick = canLinkPrivateStick())
        } else player.firstPlayNote(foldcade.shell.model) ?: return false
        if (!launchCurrent(generation) || foldcade.store.firstPlayNoteSeen(player.id)) return false
        val shown = foldcade.shell.present(firstPlayDialog(player.displayName, setupCopy(player, note), hostScreen(), inGame = player.firstPlayNoteInGame))
        if (shown) firstPlayHold = FirstPlayHold(player.id, generation, returnTo, retry)
        return shown
    }

    private fun answerFirstPlay(button: DialogButton?) {
        val hold = firstPlayHold ?: return
        firstPlayHold = null
        when (button) {
            DialogButton.Play, DialogButton.PlayAnyway -> {
                foldcade.store.setFirstPlayNoteSeen(hold.playerId)
                if (launchCurrent(hold.generation)) hold.retry()
            }
            DialogButton.OpenPlayer -> {
                foldcade.store.setFirstPlayNoteSeen(hold.playerId)
                cancelLaunches()
                // Back from the player, Home returns to the game that asked.
                openPlayerApp(hold.playerId, returnTo = hold.returnTo)
            }
            // Back cancels the start; the note comes back next time.
            else -> cancelLaunches()
        }
    }

    /** Hold a file or folder start once while Hokkaido lacks All files access. Main thread. */
    private fun gameFolderHeld(player: Player, target: LaunchTarget?, generation: Int, returnTo: String, retry: () -> Unit): Boolean {
        if (player !is HokkaidoPlayer || target !is LaunchTarget.ContentUri) return false
        if (!launchCurrent(generation) || foldcade.store.allFilesNoteDeclined(player.id)) return false
        if (!packageInstalled(HokkaidoPlayer.PACKAGE) || playerFiles(HokkaidoPlayer.PACKAGE)) return false
        val shown = foldcade.shell.present(gameFolderAccessDialog(player.displayName, hostScreen()))
        if (shown) firstPlayHold = FirstPlayHold(player.id, generation, returnTo, retry)
        return shown
    }

    private fun answerGameFolderAccess(button: DialogButton?) {
        val hold = firstPlayHold ?: return
        firstPlayHold = null
        when (button) {
            DialogButton.PlayAnyway -> {
                foldcade.store.setAllFilesNoteDeclined(hold.playerId)
                if (launchCurrent(hold.generation)) hold.retry()
            }
            DialogButton.AllowFiles -> {
                // The player comes back from Android's page and presses Play again.
                cancelLaunches()
                // The other screen says how to answer the page, as for Foldcade's own access.
                if (startFirst(allFilesAccessIntents(HokkaidoPlayer.PACKAGE))) foldcade.shell.setAllFilesPage(true)
            }
            // Back cancels the start; the note comes back next time.
            else -> cancelLaunches()
        }
    }

    /**
     * The Eden package the restart dialog's Continue opens App info for.
     */
    private var edenRestartPackage: String? = null

    /**
     * What Eden needs before [player] starts. A grant is checked and filled in.
     * The save-folder flow owns the single offer. Returns true when Eden has
     * to restart before it can see files Foldcade added. This runs before save
     * placement, including the local-library launch path.
     */
    private suspend fun edenHeld(
        player: Player,
        generation: Int,
        libraryId: String?,
        remoteKey: String?,
    ): Boolean {
        val packageName = installedEdenPackage(player, ::packageInstalled) ?: return false
        // Before Eden's documents provider. Opening it starts Eden and clears the stopped state.
        if (edenRestartBlocks(packageName, generation)) return true
        // The Thor plugin can only adjust update checks before the provider starts Duo.
        if (packageName == EDEN_DUO_PACKAGE) foldcade.prepareLaunchSetting(packageName)
        withContext(Dispatchers.Main.immediate) { foldcade.refreshEdenSetting() }
        val holds = foldcade.edenSetupFolder.granted(packageName)?.let { !isDataBridge(it.toString()) } == true
        val gate = edenGate(holds)
        when (gate) {
            EdenGate.Check -> {
                val progress = if (libraryId != null && remoteKey != null) {
                    TileDownload(foldcade.shell, libraryId, remoteKey)
                } else {
                    null
                }
                try {
                    foldcade.edenInstaller.ensure(
                        packageName,
                        onProgress = progress?.let { tile -> tile::onStep },
                        onAdded = { foldcade.noteEdenRestartPending(packageName) },
                    )
                } finally {
                    withContext(NonCancellable) { progress?.finish() }
                }
                // A launch replaced during the install still leaves the restart pending.
                if (foldcade.edenRestartPending(packageName)?.packageName != packageName) return false
                // A held external-storage grant need not start Eden's provider.
                // If Eden is still stopped, it has not cached the old files.
                return edenRestartBlocks(packageName, generation)
            }
            EdenGate.Ready -> return false
        }
    }

    /** Check before touching the provider, which starts the process and clears FLAG_STOPPED. */
    private fun edenNeedsRestart(packageName: String): Boolean {
        val pending = foldcade.edenRestartPending(packageName) ?: return false
        val currentBoot = Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1)
        val stopped = try {
            (packageManager.getApplicationInfo(packageName, 0).flags and ApplicationInfo.FLAG_STOPPED) != 0
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
        if (edenRestartStillNeeded(pending.bootCount, currentBoot, stopped)) return true
        foldcade.clearEdenRestartPending(packageName)
        return false
    }

    /**
     * True when [packageName] still has to restart, so this launch must not open Eden.
     * A reboot or a force stop clears the pending restart and the launch continues.
     * Showing the prompt, dismissing it, or finding another dialog already open leaves it pending.
     */
    private suspend fun edenRestartBlocks(packageName: String, generation: Int): Boolean {
        if (!edenNeedsRestart(packageName)) return false
        if (foldcade.deviceControl.apps) {
            val allowed = withContext(Dispatchers.Main.immediate) {
                if (!launchCurrent(generation)) return@withContext false
                val playing = foldcade.runningGames.holdingPackages().contains(packageName) || foldcade.externalPlay.packageName == packageName
                !playing || confirmEdenClose(packageName)
            }
            if (!allowed) return true
            if (stopForSetup(packageName, generation)) {
                foldcade.clearEdenRestartPending(packageName)
                return false
            }
        }
        withContext(Dispatchers.Main.immediate) { presentEdenRestart(packageName, generation) }
        return true
    }

    private suspend fun confirmEdenClose(packageName: String): Boolean = kotlinx.coroutines.coroutineScope {
        val token = java.util.UUID.randomUUID().toString()
        if (!foldcade.shell.present(app.foldcade.language.closeEdenDialog(hostScreen(), token, edenName(packageName)))) return@coroutineScope false
        val answer = CompletableDeferred<Boolean>()
        foldcade.edenCloseAsk = token to answer
        val replaced = launch(Dispatchers.Main) {
            snapshotFlow { foldcade.shell.model.dialog?.subject }.first { it != token }
            answer.complete(false)
        }
        try {
            answer.await()
        } finally {
            replaced.cancel()
            if (foldcade.edenCloseAsk?.first == token) foldcade.edenCloseAsk = null
            if (foldcade.shell.model.dialog?.subject == token) foldcade.shell.dismissDialog()
        }
    }

    /** Keep a later launch behind the stop and save read-back, even if this launch gets cancelled. */
    private suspend fun stopForSetup(name: String, generation: Int? = null): Boolean = foldcade.saveFlow.withLock {
        foldcade.refreshStopPolicy(name)
        withContext(Dispatchers.Main.immediate + NonCancellable) {
            if (generation != null && !launchCurrent(generation)) return@withContext false
            if (isDestroyed || isFinishing || !foldcade.canClearTask(name) || !foldcade.closingPlayers.add(name)) return@withContext false
            try {
                val game = foldcade.runningGames.forPackage(name)
                game?.saves?.let { foldcade.store.setPendingSaveReturn(it.storeKey, it.encode()) }
                if (!foldcade.deviceControl.stop(name)) return@withContext false
                // Reading the save folder below can immediately restart the documents provider.
                if (name == EDEN_DUO_PACKAGE) foldcade.prepareDuoUpdates()
                foldcade.runningGames.forget(name)
                foldcade.store.noteRepairPlayerClosed(name)
                if (foldcade.externalPlay.packageName == name) foldcade.externalPlay.endBecausePlayerGone(foldcade.plays)
                game?.let { foldcade.store.update { session -> Panel.entries.fold(session) { held, panel -> held.clearIfCurrent(panel, it.tileId) } } }
                game?.saves?.let { withContext(Dispatchers.IO) { reconcileLocked(it, settleSince = System.currentTimeMillis()) } }
                true
            } finally {
                foldcade.closingPlayers.remove(name)
            }
        }
    }

    /**
     * Asks for Eden to be started again, for files added to [packageName].
     * False when [generation] is no longer the current launch. Another dialog
     * already open still holds this launch. The pending restart stays either way.
     */
    private fun presentEdenRestart(packageName: String, generation: Int): Boolean {
        if (!launchCurrent(generation)) return false
        if (!foldcade.shell.present(edenRestartDialog(hostScreen(), edenName(packageName)))) return true
        edenRestartPackage = packageName
        return true
    }

    /** Android's picker, opened at the Eden package a launch uses. [fromOffer] is a launch, not Settings. */
    private fun openEdenFolder(fromOffer: Boolean, playerId: String?) {
        val player = playerId?.let(foldcade.plugins::player) as? EdenPlayer ?: return
        val packageName = installedEdenPackage(player, ::packageInstalled) ?: return
        settingsPlayerId = player.id
        if (!fromOffer) clearPendingLaunch()
        folderPurpose = if (fromOffer) FolderPurpose.EdenSaveOffer else FolderPurpose.EdenFolder
        launchFolderPicker(EdenFolders.root(packageName))
    }

    /**
     * Not now, or the Eden picker closed from a launch or from Settings.
     * The offer is answered. A held launch starts; Settings has none.
     */
    private fun declineEdenFolder() {
        if (pendingBackend != null || pendingLaunch != null) skipSaveFolderAndLaunch(SaveFolderAnswer.PickerCancelled)
    }

    private fun useEdenFolder(uri: Uri, saveOffer: Boolean = false, continueLaunch: Boolean = true, playerId: String? = settingsPlayerId): Boolean {
        // Derived again so a recreated activity still expects the package launches use.
        val player = playerId?.let(foldcade.plugins::player) as? EdenPlayer ?: return false
        val expected = installedEdenPackage(player, ::packageInstalled)
        val packageName = EdenFolders.packageOf(uri)
        val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
        val write = Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val flags = read or write
        val root = packageName != null && packageName == expected && EdenFolders.isRoot(uri)
        val grant = Uri.parse(folderGrantUri(uri.toString()))
        val took = root && try {
            contentResolver.takePersistableUriPermission(grant, flags)
            true
        } catch (_: SecurityException) {
            false
        }
        val held = took && contentResolver.persistedUriPermissions.any { permission ->
            folderGrantUri(permission.uri.toString()) == grant.toString() && permission.isReadPermission && permission.isWritePermission
        }
        if (!held || packageName != expected) {
            // The held launch stays. Try again opens the picker; Play without syncing starts it, and Back cancels it.
            if (took) releaseUnlessUsed(uri.toString(), flags)
            foldcade.refreshEdenSetting()
            val held = pendingBackend != null || pendingLaunch != null
            foldcade.shell.present(edenWrongFolderDialog(hostScreen(), name = player.displayName, launchHeld = held, needed = held && needsItsFolder(pendingBackend?.playerId?.let(foldcade.plugins::player) ?: playerForPendingLaunch())))
            return false
        }
        val previous = foldcade.store.edenFolder(packageName)
        foldcade.store.setEdenFolder(packageName, uri.toString())
        if (previous != null && previous != uri.toString()) releaseUnlessUsed(previous, flags)
        foldcade.refreshEdenSetting()
        foldcade.saveProbes.markBound(player)
        foldcade.refreshSaveSync()
        if (continueLaunch && saveOffer) skipSaveFolderAndLaunch(SaveFolderAnswer.Chosen)
        return true
    }

    /**
     * What RetroArch needs before [player] starts: storage access, and a core
     * for the system. Reads the cores again first, unless this launch already
     * did before placing saves, so a core installed a moment ago counts. Shows
     * what is missing and returns true when the launch stops. [retry] starts
     * the launch again after the cores offer.
     */
    private suspend fun retroArchHeld(
        player: RetroArchPlayer,
        generation: Int,
        gameId: String,
        readCores: Boolean = true,
        retry: () -> Unit,
    ): Boolean = !foldcade.launchWork.prepare(generation) {
        !prepareRetroArch(player, generation, gameId, readCores, retry)
    }

    private suspend fun prepareRetroArch(
        player: RetroArchPlayer,
        generation: Int,
        gameId: String,
        readCores: Boolean,
        retry: () -> Unit,
    ): Boolean {
        val packageName = player.packageNames.firstOrNull(::packageInstalled) ?: return false
        if (readCores) foldcade.readRetroArchCores()
        val storage = try {
            retroArchStorage(packageManager.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS))
        } catch (_: PackageManager.NameNotFoundException) {
            return false
        }
        val gate = retroArchGate(player, packageName, storage, foldcade.store.retroArchCoresOffered())
        if (gate == RetroArchGate.Ready) return false
        if (gate is RetroArchGate.MissingCore) {
            val owner = Any()
            try {
                withContext(Dispatchers.Main.immediate) {
                    if (launchCurrent(generation)) foldcade.shell.noteCoreDownload(gameId, owner, gate.core.libraryName, null)
                }
                val activity = packageManager.getActivityInfo(ComponentName(packageName, CORE_SIDELOAD_ACTIVITY), 0)
                if (!activity.exported || !activity.enabled || activity.permission != null) throw java.io.IOException("Core sideload unavailable")
                val info = packageManager.getApplicationInfo(packageName, 0)
                val abi = RetroArchAbi.fromLibraryDirectory(info.nativeLibraryDir)
                    ?: throw java.io.IOException("Unsupported RetroArch architecture")
                val prepared = foldcade.retroArchCoreDownload.prepare(packageName, gate.core, abi) { bytes, total ->
                    foldcade.scope.launch(Dispatchers.Main.immediate) {
                        if (launchCurrent(generation)) foldcade.shell.noteCoreDownload(
                            gameId, owner, gate.core.libraryName,
                            total?.takeIf { it > 0 }?.let { (bytes.toDouble() / it).toFloat().coerceIn(0f, 1f) },
                        )
                    }
                }
                return withContext(Dispatchers.Main.immediate) {
                    if (!launchCurrent(generation)) true else {
                        foldcade.launchWork.retroArchCore = prepared
                        false
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                withContext(Dispatchers.Main.immediate) {
                    if (launchCurrent(generation)) {
                        retroArchRetry = generation to retry
                        foldcade.shell.present(app.foldcade.language.coreDownloadFailedDialog(gate.core.libraryName, hostScreen()))
                    }
                }
                return true
            } finally {
                withContext(NonCancellable + Dispatchers.Main.immediate) { foldcade.shell.endCoreDownload(gameId, owner) }
            }
        }
        withContext(Dispatchers.Main.immediate) {
            if (!launchCurrent(generation)) return@withContext
            val screen = hostScreen()
            when (gate) {
                RetroArchGate.OfferCores -> {
                    retroArchRetry = generation to retry
                    foldcade.shell.present(retroArchCoresDialog(screen))
                }
                is RetroArchGate.MissingCore -> Unit // handled by the download above
                is RetroArchGate.Storage -> {
                    if (gate.storage == RetroArchStorage.NotAllowed) retroArchRetry = generation to retry
                    foldcade.shell.present(
                        if (gate.storage == RetroArchStorage.Never) retroArchStoreBuildDialog(screen) else retroArchStorageDialog(screen),
                    )
                }
                RetroArchGate.Ready -> Unit
            }
        }
        return true
    }

    /** Android's picker, opened at RetroArch's data folder. Choosing it lets Foldcade list the cores. */
    private fun showRetroArchCores(retry: Pair<Int, () -> Unit>?) {
        val packageName = foldcade.retroArchPlayer()?.cores?.activePackage()
        retroArchRetry = retry
        folderPurpose = FolderPurpose.RetroArchCores
        launchFolderPicker(packageName?.let(RetroArchCoreReader::dataFolder))
    }

    /** The offer was answered without a folder. Launches try the system's first core from now on. */
    private fun settleRetroArchCores() {
        foldcade.store.setRetroArchCoresOffered()
        retryAfterRetroArchCores(retroArchRetry)
    }

    /** Starts the launch the cores offer held, unless a newer launch or a cancel replaced it. */
    private fun retryAfterRetroArchCores(retry: Pair<Int, () -> Unit>?) {
        retroArchRetry = null
        val (generation, launch) = retry ?: return
        if (launchCurrent(generation)) launch()
    }

    private fun useRetroArchFolder(uri: Uri) {
        val retry = retroArchRetry
        retroArchRetry = null
        val packageName = RetroArchCoreReader.packageOf(uri)
        val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
        val granted = packageName != null && try {
            contentResolver.takePersistableUriPermission(uri, read)
            true
        } catch (_: SecurityException) {
            false
        }
        foldcade.scope.launch {
            // A folder without cores, such as one inside RetroArch's, would only ever read as none installed.
            val holdsCores = granted && foldcade.retroArchCoreReader.holdsCores(uri)
            withContext(Dispatchers.Main.immediate) {
                if (!holdsCores || packageName == null) {
                    if (granted) releaseUnlessUsed(uri.toString(), read)
                    cancelLaunches()
                    foldcade.shell.present(playerNotice(Copy.retroArchCoresTitle, Copy.retroArchWrongFolder, hostScreen()))
                    return@withContext
                }
                // The folder just chosen is the one read from now on. A grant a library or save folder uses stays.
                val previous = foldcade.store.retroArchCoresFolder(packageName)
                foldcade.store.setRetroArchCoresFolder(packageName, uri.toString())
                if (previous != null && previous != uri.toString()) releaseUnlessUsed(previous, read)
                foldcade.store.setRetroArchCoresOffered()
            }
            if (!holdsCores || packageName == null) return@launch
            foldcade.readRetroArchCores()
            withContext(Dispatchers.Main.immediate) { retryAfterRetroArchCores(retry) }
        }
    }

    private fun releaseUnlessUsed(uri: String, flags: Int) = foldcade.releaseUnusedFolderGrant(uri, flags)

    private fun releaseGrant(uri: Uri, flags: Int) {
        try {
            contentResolver.releasePersistableUriPermission(uri, flags)
        } catch (_: SecurityException) {
            Unit
        }
    }

    /** RetroArch's own menu, on this screen, so the user can install a core or allow storage. */
    private fun openRetroArch() {
        val packageName = foldcade.retroArchPlayer()?.cores?.activePackage() ?: return
        openAppForSetup(packageName)
    }

    private val retroArchStorageSettings = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val retry = retroArchRetry ?: return@registerForActivityResult
        val pkg = foldcade.retroArchPlayer()?.cores?.activePackage() ?: return@registerForActivityResult
        foldcade.scope.launch {
            val allowed = runCatching {
                retroArchStorage(packageManager.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS)) == RetroArchStorage.Granted
            }.getOrDefault(false)
            withContext(Dispatchers.Main.immediate) {
                if (allowed) retryAfterRetroArchCores(retry) else cancelLaunches()
            }
        }
    }

    private fun openRetroArchPermissions() {
        val pkg = foldcade.retroArchPlayer()?.cores?.activePackage() ?: return
        // MANAGE_APP_PERMISSIONS is protected by GRANT_RUNTIME_PERMISSIONS on AOSP/Thor.
        // App info is the public deep link for this legacy READ_EXTERNAL_STORAGE build.
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
        try {
            retroArchStorageSettings.launch(intent)
        } catch (_: ActivityNotFoundException) {
            cancelLaunches()
            openRetroArch()
        }
    }

    /** Opens [packageName] on the screen a single-screen app would take, for the user to set something up there. */
    private fun openAppForSetup(packageName: String) {
        if (playerUpdating(packageName)) return
        val launch = packageManager.getLaunchIntentForPackage(packageName) ?: return
        val session = foldcade.store.session
        // The screen it was asked from. The dark screen's keys are the grid's, so it opens there.
        val here = displays.panelFor(this, session.defaultDisplayIsTop)?.let { inputScreen(it).panel() } ?: Panel.Top
        val panel = session.singleScreenTarget(here) ?: return
        val assignment = displays.assignment(session.defaultDisplayIsTop)
        val displayId = when (panel) {
            Panel.Top -> assignment.topDisplayId
            Panel.Bottom -> assignment.bottomDisplayId ?: return
        }
        val opened = foldcade.plugins.openInstalledApp(packageName)
        foldcade.music.onExternalLaunch()
        foldcade.store.place(panel, ExternalApp(opened.sessionId, occupiesBothDisplays = false))
        val options = ActivityOptions.makeBasic().apply { launchDisplayId = displayId }
        startActivity(launch, options.toBundle())
        foldcade.noteRepairAppOpened(packageName)
    }

    private fun continueBackendSaveAsk(pending: PendingBackendLaunch, answer: SaveFolderAnswer) {
        when (val continuation = saveLaunchContinuation(pending.playerId, answer, needsItsFolder(foldcade.plugins.player(pending.playerId)))) {
            SaveLaunchContinuation.Cancel -> cancelLaunches()
            is SaveLaunchContinuation.Launch -> {
                launchScreen = pending.screen
                launchBackendGame(pending.title, pending.platformId, pending.route, pending.fresh, saveSyncDeclinedFor = continuation.declinedFor)
            }
        }
    }

    private fun skipSaveFolderAndLaunch(answer: SaveFolderAnswer = SaveFolderAnswer.PlayWithoutSyncing) {
        pendingBackend?.let { pending ->
            pendingBackend = null
            continueBackendSaveAsk(pending, answer)
            return
        }
        val index = pendingLaunch ?: return
        val player = playerForPendingLaunch() ?: return
        when (val continuation = saveLaunchContinuation(player.id, answer, needsItsFolder(player))) {
            SaveLaunchContinuation.Cancel -> cancelLaunches()
            is SaveLaunchContinuation.Launch -> launchGame(index, saveSyncDeclinedFor = continuation.declinedFor)
        }
    }

    private fun playerForPendingLaunch(): Player? {
        val index = pendingLaunch ?: return null
        val game = Shelf.games.getOrNull(index) ?: return null
        return playerFor(game)
    }

    /**
     * The picked folder or one unambiguous save folder inside it. With [ask],
     * a folder that does not fit brings the save-folder ask back and the launch
     * still waits; without, a notice says so.
     */
    private suspend fun pickedSaveFolder(uri: Uri, player: Player?, ask: Boolean): Uri? {
        if (player is EdenPlayer) return uri
        val held = pendingBackend
        val setupRoot = player is PeanutsRecompPlayer && uri.authority == "$packageName.peanuts.setup"
        val needsStorage = setupRoot && !AllFilesAccess(this).granted()
        val narrowed = withContext(Dispatchers.IO) {
            val holder = player as? SaveFolderHolder ?: return@withContext uri
            if (player is PeanutsRecompPlayer) {
                val folder = if (setupRoot) {
                    if (needsStorage) return@withContext null
                    val id = folderDocumentId(uri.toString())
                    if (!id.startsWith("primary:")) return@withContext null
                    Uri.parse(folderDocumentUri(SharedStorageProvider.tree(packageName), id))
                } else uri
                return@withContext folder.takeIf {
                    PeanutsRecompPlayer.isSaveRoot(it.toString()) &&
                        PeanutsRecompPlayer.isSaveFolder(foldcade.playerSaves.peanutsFolder(it.toString()))
                }
            }
            if (player != null && ownProviderOnly(player)) {
                val pkg = player.packageNames.firstOrNull(::packageInstalled)
                return@withContext uri.takeIf { pkg != null && providerSaveRootPackage(player, it.toString()) == pkg }
            }
            if (player is DolphinPlayer && providerSaveRootPackage(player, uri.toString()) != null) return@withContext uri
            if (player is RetroArchPlayer && folderDocumentId(uri.toString()).substringAfter(':').substringAfterLast('/').equals("RetroArch", true)) {
                val docs = AndroidSaveDocuments(contentResolver)
                if (!docs.createFolder(uri.toString(), "saves")) return@withContext null
                return@withContext docs.children(uri.toString(), "")?.firstOrNull { it.isFolder && it.name == "saves" }?.uri?.let(Uri::parse)
            }
            AndroidSaveFolderFinder(foldcade).finder(player, emptyList()).narrow(holder, uri.toString())?.let(Uri::parse)
                // A folder the provider cannot list yet passes, as it always has.
                ?: uri.takeIf { AndroidSaveDocuments(contentResolver).childNames(it.toString()) == null }
        }
        if (player is PeanutsRecompPlayer && held !== pendingBackend) return null
        if (narrowed != null) return narrowed
        val storageHint = if (needsStorage) "Choose Peanuts Saves under Internal storage in the folder picker." else null
        val wrong = storageHint ?: rejectedSaveFolderCopy(player)
        if (ask) {
            foldcade.shell.present(saveFolderDialog(
                hostScreen(), syncs = true, wrong = wrong,
                playerName = player?.displayName, needed = needsItsFolder(player),
            ))
        } else if (player == null || !foldcade.shell.noteSaveSetup(player.id, storageHint ?: rejectedSaveFolderCopy(player, inSetup = true))) {
            // Set up saves says it in its own line, under the step, which stays.
            foldcade.shell.present(playerNotice(Copy.saveFolderTitle, wrong, hostScreen()))
        }
        return null
    }

    // Our storage provider uses All files access directly. There is no SAF grant to persist.
    private fun usesOwnStorage(uri: Uri) =
        uri.authority == packageName + SharedStorageProvider.AUTHORITY_SUFFIX && AllFilesAccess(this).granted()

    private fun rememberSaveFolder(uri: Uri, player: Player?): Boolean {
        if (player is EdenPlayer) {
            return useEdenFolder(uri, continueLaunch = false, playerId = player.id)
        }
        val identity = storageIdentity(uri.toString(), packageName)
        memoryStickOwner(player, uri.toString(), packageName, foldcade.store::playerSaveFolder)?.let { owner ->
            val ownerName = foldcade.plugins.player(owner)?.displayName ?: return false
            val name = player?.displayName ?: return false
            foldcade.shell.present(playerNotice(Copy.saveFolderTitle, SaveProtectionCopy.otherMemoryStick(ownerName, name), hostScreen()))
            return false
        }
        val beside = if (player?.probesContentSaves == true)
            foldcade.saveProtection.incidents().filter { it.playerKey == player.saveFolderId() && it.besideGame && it.blocksLaunch }
        else emptyList()
        beside.firstOrNull { it.live?.identity == identity }?.let { incident ->
            val body = incident.bound?.let { SaveProtectionCopy.chooseThere(it.label) } ?: Copy.saveFolderBody
            foldcade.shell.present(playerNotice(Copy.saveFolderTitle, body, hostScreen()))
            return false
        }
        val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
        val write = Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val tree = Uri.parse(folderGrantUri(uri.toString()))
        val take = { flags: Int -> contentResolver.takePersistableUriPermission(tree, flags) }
        val persisted = when {
            usesOwnStorage(uri) -> true
            player is UnleashedRecompPlayer || player is PeanutsRecompPlayer -> upgradeTreeGrant { take(read or write) }
            else -> persistTreeGrant(write = true, take = take)
        }
        if (!persisted) {
            foldcade.shell.present(playerNotice(Copy.saveFolderTitle, Copy.folderGrantFailed, hostScreen()))
            return false
        }
        if (player is SaveFolderHolder) {
            val key = player.saveFolderId()
            val previous = foldcade.store.playerSaveFolder(key)
            val changed = beside.isNotEmpty() && previous?.let { storageIdentity(it, packageName) } != identity
            if (changed) foldcade.saveProtection.rebound(key)
            if (previous != null && (player.checksProviderSaveRoot || isDataBridge(previous))) {
                // Another install can have the same document ID. Fence its working bytes before the binding changes.
                val old = FolderRef(storageIdentity(previous, packageName), folderPathLabel(previous))
                val pkg = providerSaveRootPackage(player, previous)?.let { name ->
                    try { packageManager.getPackageInfo(name, 0) } catch (_: PackageManager.NameNotFoundException) { null }
                }
                if (old.identity != identity ||
                    pkg != null && foldcade.saveProtection.reinstalled(key, old, pkg.packageName, pkg.firstInstallTime) ||
                    foldcade.saveProtection.incidents().any { it.playerKey == key && it.kind == IncidentKind.LostAccess && it.blocksLaunch }) {
                    foldcade.saveProtection.rebound(key)
                }
            }
            // Every player that shares the folder gets it, as at startup.
            for (id in foldcade.plugins.playerIds()) {
                val sharing = foldcade.plugins.player(id) ?: continue
                if (sharing is SaveFolderHolder && sharing.saveFolderId() == key) sharing.bindSaveFolder(uri.toString())
            }
            foldcade.store.setPlayerSaveFolder(key, uri.toString(), durable = changed)
            if (player is PeanutsRecompPlayer && previous != uri.toString()) {
                foldcade.shell.notePlayerNotes(player.id, null, null)
                foldcade.notifyPeanutsRoots()
            }
            foldcade.saveProbes.markBound(player, picked = true)
            if (beside.isNotEmpty()) foldcade.saveProtection.retargetBesideRepairs(key, FolderRef(identity, folderPathLabel(uri.toString())))
            foldcade.dismissNotice("firmware-folder:$key")
            if (previous != null && previous != uri.toString() && foldcade.saveProtection.incidents().none { it.playerKey == key }) {
                foldcade.releaseUnusedFolderGrant(previous, read or write)
            }
            foldcade.shell.refreshPlayerSaves()
            foldcade.refreshSaveSync()
        }
        return true
    }

    /** Lost folder access stops every save step: the player's own steps can't bring it back. */
    private fun lostSaveFolder(playerId: String): app.foldcade.language.SaveIncident? =
        foldcade.shell.model.playerSaves.firstOrNull { it.playerId == playerId }?.incident?.takeIf { it.kind == IncidentKind.LostAccess }

    /** A lost folder goes straight to its Fix, which picks it again and fences what it held: one ask, not two. */
    private fun showChooseFolderAgain(player: Player): Boolean {
        val lost = lostSaveFolder(player.id) ?: return false
        openSaveFix(lost.id)
        return true
    }

    /** Steps asked from Settings or a fix, where no game waits: Xendroid+'s first run ends on its saves, not on play. */
    private fun outsideGame(player: Player, steps: String): String {
        val settings = foldcade.shell.model.let { it.settings != null || it.saveSetup != null }
        return if (settings && player is app.foldcade.plugins.xendroid.XendroidPlayer) app.foldcade.plugins.xendroid.XendroidPlayer.stepsOutsideGame(steps) else steps
    }

    private fun showSaveSync(playerId: String) {
        val player = foldcade.plugins.player(playerId) ?: return
        if (showChooseFolderAgain(player)) return
        val steps = foldcade.shell.model.playerSaves.firstOrNull { it.playerId == playerId }?.saveSyncSteps ?: return
        val model = foldcade.shell.model
        val pkg = model.setupPackage(foldcade.shell.settingPackage(player.id), SettingFixes.forCause(steps))
        if (pkg != null) return saveSetting(pkg)
        val shown = foldcade.shell.present(app.foldcade.language.saveSyncDialog(player.displayName, outsideGame(player, steps), hostScreen()))
        if (shown) foldcade.hostedAsk = HostedAsk(player.id, null)
    }

    /** Skip matching steps only after an explicit decline or a verified setting. */
    private suspend fun applySaveSetting(
        player: Player, pkg: String?, declined: String?, onServer: Boolean, disc: LaunchTarget? = null,
    ): LaunchSetting? {
        if (pkg == null) return null
        val control = foldcade.deviceControl
        if (disc == null && pkg != EDEN_DUO_PACKAGE) foldcade.prepareLaunchSetting(pkg)
        val fix = control.state.settingFix(pkg) ?: return null
        if (fix != SettingFix.Fractal && !saveSyncForLaunch(player, declined)) return null
        if (fix == SettingFix.Flycast) {
            if (disc == null || player !is FlycastPlayer || !player.bridgeLinked) return null
        } else if (fix.container && player !is SaveFolderHolder) return null // e.g. Dolphin's Wii player
        return withContext(Dispatchers.Main.immediate) {
            if (fix != SettingFix.Fractal && !foldcade.shell.model.needsLaunchSettingCheck(pkg)) return@withContext null
            val install = if (fix.container) installation(pkg) ?: return@withContext null else 0L
            val preferences = foldcade.getSharedPreferences("declined-save-settings", MODE_PRIVATE)
            if (fix.declinedFor(install, preferences.getLong(pkg, -1))) return@withContext null
            var result = fix.checkLaunchSetting(onServer) {
                if (disc != null && !withContext(Dispatchers.IO) { foldcade.playerSaves.hasFlycastCard(disc) })
                    return@checkLaunchSetting null
                control.setting(pkg, FixRequest.Launch, closeIdle = foldcade.runningGames.forPackage(pkg) == null) {
                    foldcade.oldSlotClear(fix, player) && installation(pkg) == install
                }
            } ?: return@withContext null
            if (control.state.settingFix(pkg) != fix) return@withContext null
            var answer: DialogButton? = null
            if (result.askBeforePlay(onServer) && installation(pkg) == install) {
                answer = awaitLaunchDialog(SettingFixCopy.launchWarning(player.displayName, fix, hostScreen(),
                    java.util.UUID.randomUUID().toString()))
                if (control.state.settingFix(pkg) != fix || installation(pkg) != install) return@withContext null
                when (answer) {
                    DialogButton.NotNow -> preferences.edit { putLong(pkg, install) }
                    DialogButton.ApplyFix -> result = confirmedLaunchSetting(player, pkg, fix, install)
                    else -> Unit
                }
            }
            if (control.state.settingFix(pkg) != fix) return@withContext null
            foldcade.shell.setFixStatus(pkg, result.status, result.busy)
            if (result.status?.right == false) foldcade.dismissNotice(SettingFixCopy.prefix + pkg)
            if (result.appliedNow) {
                foldcade.postNotice(SettingFixCopy.notice(pkg, player.displayName, System.currentTimeMillis()))
            }
            if (answer == null && !result.appliedNow) null else LaunchSetting(fix, result.suppressesManualSteps(answer))
        }
    }

    private suspend fun confirmedLaunchSetting(player: Player, pkg: String, fix: SettingFix, install: Long): FixResult {
        val control = foldcade.deviceControl
        val name = player.displayName
        fun current() = control.state.settingFix(pkg) == fix && installation(pkg) == install
        suspend fun apply() = control.setting(pkg, FixRequest.Again, closeIdle = foldcade.runningGames.forPackage(pkg) == null)
        if (!current()) return FixResult()
        var result = apply()
        val reply = result.confirmationReply(pkg, name, hostScreen(), control.apps && current())
        if (reply != null) {
            if (awaitLaunchDialog(reply) != DialogButton.CloseReapplyFix) return result
            result = if (current() && control.apps && stopForSetup(pkg) && current()) apply() else FixResult()
            result.confirmationReply(pkg, name, hostScreen(), canClose = false)?.let { awaitLaunchDialog(it) }
        }
        if (result.status?.right == true) {
            foldcade.getSharedPreferences("declined-save-settings", MODE_PRIVATE).edit { remove(pkg) }
        }
        return result
    }

    private fun installation(pkg: String): Long? =
        runCatching { packageManager.getPackageInfo(pkg, 0).firstInstallTime }.getOrNull()

    private fun launchSetting(subject: String, button: DialogButton?) {
        val shell = foldcade.shell
        val control = foldcade.deviceControl
        val (fix, pkg) = LaunchFixCopy.parse(subject) ?: return
        fun current() = shell.model.settings?.inner == SettingsInner.EmulatorApp(pkg) &&
            fix in control.state.launchFixes(pkg)
        if (!current()) return
        val name = shell.model.emulatorApp(pkg)?.shortTitle ?: return
        val request = when (button) {
            null -> FixRequest.Status
            DialogButton.AskRestoreFix -> {
                shell.showDialog(LaunchFixCopy.confirm(pkg, name, fix, hostScreen()))
                return
            }
            DialogButton.RestoreFix -> FixRequest.Restore
            else -> return
        }
        foldcade.scope.launch(Dispatchers.Main.immediate) {
            // A setting still waiting for the emulator to close is tried again before the row says what it is.
            val status = if (request == FixRequest.Status && LaunchFixCopy.waiting(fix, shell.model.fixStatuses[fix.id]))
                foldcade.retryLaunchSetting(pkg, fix)
            else control.setting(pkg, request, launchFix = fix).status
            if (!current()) return@launch
            shell.setFixStatus(fix.id, status, busy = status?.busy == true)
            if (request == FixRequest.Restore && status?.phase == FixPhase.Restored) return@launch
            shell.present(if (request == FixRequest.Restore) playerNotice(LaunchFixCopy.title(fix, name),
                "Couldn’t change the setting. Close $name and try again.", hostScreen())
                else LaunchFixCopy.dialog(pkg, name, fix, status, hostScreen()))
        }
    }

    private fun saveSetting(pkg: String, button: DialogButton? = null) {
        if (pkg.startsWith(LaunchFixCopy.prefix)) return launchSetting(pkg, button)
        val shell = foldcade.shell
        val entry = shell.model.openSettingPlayer(pkg, shell::saveNoticePlayerId) ?: return
        val control = foldcade.deviceControl
        val fix = control.state.settingFix(pkg) ?: return
        val request = when (button) {
            null -> FixRequest.Status
            DialogButton.AskRestoreFix -> {
                shell.showDialog(SettingFixCopy.confirmRestore(pkg, entry.label, hostScreen()))
                return
            }
            DialogButton.RestoreFix, DialogButton.CloseRestoreFix -> FixRequest.Restore
            DialogButton.ApplyFix, DialogButton.CloseApplyFix -> FixRequest.Apply
            DialogButton.ReapplyFix, DialogButton.CloseReapplyFix -> FixRequest.Again
            else -> return
        }
        val close = button == DialogButton.CloseApplyFix || button == DialogButton.CloseReapplyFix || button == DialogButton.CloseRestoreFix
        foldcade.scope.launch(Dispatchers.Main.immediate) {
            if (fix == SettingFix.Flycast && request != FixRequest.Status) {
                val running = foldcade.runningGames.forPackage(pkg) != null
                val allowed = foldcade.store.canChangeFlycastVmu(running, foldcade.saveFlow.isLocked) { message ->
                    shell.present(playerNotice("Finish syncing your save", message, hostScreen()))
                }
                if (!allowed) return@launch
            }
            if (close && (!control.apps || !stopForSetup(pkg))) {
                shell.model.openSettingPlayer(pkg, shell::saveNoticePlayerId)?.let { shell.present(SettingFixCopy.failed(it.label, hostScreen(), pkg)) }
                return@launch
            }
            val idle = foldcade.runningGames.forPackage(pkg) == null
            val result = control.setting(pkg, request, closeIdle = idle)
            if (control.state.settingFix(pkg) != fix) return@launch
            shell.setFixStatus(pkg, result.status)
            if (fix.container && request != FixRequest.Status && result.status != null) {
                if (result.status.right) foldcade.getSharedPreferences("declined-save-settings", MODE_PRIVATE).edit { remove(pkg) }
                foldcade.refreshSaveSync()
            }
            val restore = request == FixRequest.Restore
            if (result.status?.right == false) foldcade.dismissNotice(SettingFixCopy.prefix + pkg)
            if (restore && result.status?.phase == FixPhase.Restored) return@launch
            val name = shell.model.openSettingPlayer(pkg, shell::saveNoticePlayerId)?.label ?: return@launch
            val dialog = when {
                result.busy && control.apps && !close && request != FixRequest.Status ->
                    SettingFixCopy.busy(pkg, name, restore, hostScreen(), again = request == FixRequest.Again)
                result.status == null && request != FixRequest.Status -> SettingFixCopy.failed(name, hostScreen(), pkg)
                else -> SettingFixCopy.dialog(pkg, name, fix, result.status, hostScreen())
            }
            shell.present(dialog)
        }
    }

    private fun showThorSetup(playerId: String) {
        foldcade.scope.launch {
            val player = foldcade.plugins.player(playerId) ?: return@launch
            val setup = withContext(Dispatchers.IO) { foldcade.thorPresets.read(playerId, foldcade.playerSaveFolder(player)) } ?: return@launch
            foldcade.shell.setThorSetup(playerId, setup)
            foldcade.shell.showDialog(app.foldcade.language.thorSetupDialog(playerId, setup, hostScreen(), foldcade.deviceControl.apps))
        }
    }

    private fun changeThorSetup(playerId: String, restore: Boolean) {
        foldcade.scope.launch {
            val player = foldcade.plugins.player(playerId) ?: return@launch
            val setup = withContext(Dispatchers.IO) {
                if (restore) foldcade.thorPresets.restore(playerId, foldcade.playerSaveFolder(player))
                else foldcade.thorPresets.apply(playerId, foldcade.playerSaveFolder(player))
            } ?: return@launch
            foldcade.shell.setThorSetup(playerId, setup)
            // A successful settings action resolves the standing launch notice as well.
            if (setup.status in setOf(app.foldcade.language.ThorSetupStatus.Applied,
                    app.foldcade.language.ThorSetupStatus.Kept, app.foldcade.language.ThorSetupStatus.Restored)) {
                foldcade.dismissNotice(app.foldcade.language.ThorSetupCopy.noticePrefix + playerId)
            }
            foldcade.shell.showDialog(app.foldcade.language.thorSetupDialog(playerId, setup, hostScreen(), foldcade.deviceControl.apps))
        }
    }

    /**
     * What [player] needs once before it starts, read off the main thread from the
     * folder the user picked for it, or asked with none when none is picked.
     * Null for a player that keeps no folder.
     */
    private suspend fun playerSetupSteps(player: Player, target: LaunchTarget? = null): String? {
        if (player !is SaveFolderHolder) return null
        val folder = foldcade.playerSaveFolder(player)
        foldcade.applyThorPreset(player)
        val steps = withContext(Dispatchers.IO) { foldcade.playerSaves.setupSteps(player, folder) }
        return if (player is UnleashedRecompPlayer && steps == UnleashedRecompPlayer.INSTALL_STEPS && target != null)
            recompPickerGuidance(player, target).rom
        else steps
    }

    /**
     * What [playerId] needs once before a game can start. [steps] is used when the
     * launch just read them; Settings uses the row's copy. Open starts the player.
     * Not now only closes.
     */
    private fun showPlayerSetup(playerId: String, steps: String? = null, returnTo: String? = null) {
        val player = foldcade.plugins.player(playerId) ?: return
        if (steps == null && showChooseFolderAgain(player)) return
        val body = steps ?: foldcade.shell.model.playerSaves.firstOrNull { it.playerId == playerId }?.setupSteps ?: return
        val shown = foldcade.shell.present(playerSetupDialog(player.displayName, setupCopy(player, if (returnTo == null) outsideGame(player, body) else body), hostScreen()))
        if (shown) foldcade.hostedAsk = HostedAsk(player.id, null, returnTo = returnTo)
    }

    private fun requestHome() {
        val roleManager = getSystemService(RoleManager::class.java)
        foldcade.shell.setHomeRoleHeld(roleManager.isRoleHeld(RoleManager.ROLE_HOME))
        if (!roleManager.isRoleHeld(RoleManager.ROLE_HOME)) {
            homeRole.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_HOME))
        }
    }

    private suspend fun returnPlayerRunning(name: String): Boolean = withContext(Dispatchers.Main.immediate) {
        val running = foldcade.deviceControl.running(name)
        if (name in foldcade.closingPlayers) return@withContext true
        if (running == true && name == DsApp.Poke.pkg) {
            // A recovered session can still have a cached process after Close game.
            withContext(Dispatchers.IO) {
                try {
                    foldcade.checkPokeIdle(stopIdle = true)
                    false
                } catch (cancelled: CancellationException) { throw cancelled }
                  catch (_: Exception) { true }
            }
        } else running ?: foldcade.repairHasRunningTask(name)
    }

    /** Both launch and Y › Saves must check the other account before negotiating the shared slot. */
    private suspend fun checkOtherEden(route: GameRoute, owner: Game, player: Player, local: LaunchTarget?,
        spots: List<SaveSpot>): FirstLinkResult.Stop? {
        if (player !is EdenPlayer || local == null || !player.sharesSwitchSave(owner, spots)) return null
        val other = foldcade.plugins.player(if (player.id == "eden") "eden-duo" else "eden") as? EdenPlayer ?: return null
        val pkg = installedEdenPackage(other, ::packageInstalled) ?: return null
        val folder = other.saveDeclarations(owner).singleOrNull()?.locationUri ?: return null
        // saveFlow is already held. Closing another game here would need the same lock for its return.
        withContext(Dispatchers.Main.immediate) {
            checkOtherEdenIdle(other, pkg, foldcade.runningGames.forPackage(pkg) != null,
                foldcade.externalPlay.packageName, ::returnPlayerRunning,
                prepareUpdates = if (pkg == EDEN_DUO_PACKAGE && !isDataBridge(folder)) foldcade::prepareDuoUpdates else null,
                providerOnly = {
                    val tree = foldcade.offeredData()
                    val title = spots.single().folders.firstOrNull()?.name
                    tree != null && title != null && pkg !in foldcade.closingPlayers &&
                        !foldcade.repairHasRunningTask(pkg) && withContext(Dispatchers.IO) {
                            ProviderTransport(foldcade).edenProviderOnly(java.net.URI(tree).authority, pkg, title)
                        }
                }, restartPending = ::edenNeedsRestart)
        }
        foldcade.routeSaveFolder(other)
        if (!other.hasSaveFolder()) throw otherEdenUnavailable(other, EdenSaveAccess.Unknown)
        val installed = runCatching { packageManager.getPackageInfo(pkg, 0).firstInstallTime }.getOrNull()
        return foldcade.saveIncidentCopies.checkOtherEden(route, owner, other, local, spots.single(), pkg, installed)
            ?.also { foldcade.publishSaveGate(other, null) }
    }

    /** Finish the previous account before another synced player can replace its return. */
    private suspend fun finishSwitchReturn(route: GameRoute, player: Player, syncing: Boolean = true) {
        if (player.independentReturn(route.saves, syncing)) return
        if (player is Swap2NativePlayer && !foldcade.swap2BridgeExpected()) return
        suspend fun finish(pending: LibraryReturn) {
            finishPendingSwitchSave(player, pending, ::returnPlayerRunning) {
                val read = reconcileLocked(it, settleSince = it.sessionEndedAtMillis ?: 0L)
                if (!read.done && read.detail != null) throw HokkaidoNotPlaced(read.detail)
                read.done
            }
        }
        for (owner in (listOf(route.saves) + route.servers).distinct()) {
            val key = "${owner.backendId}\u0000${owner.remoteKey}"
            // A bypass can still owe a Backup or first-link read. Only this player's
            // outstanding bypasses must finish before we place a new head for it.
            for (stored in foldcade.store.pendingBypassReturns(key)) {
                val bypass = decodeLibraryReturn(stored, foldcade.plugins::player) ?: continue
                if (bypass.player.id == player.id) finish(bypass)
            }
            val record = foldcade.store.pendingSaveReturn(key) ?: continue
            val pending = decodeReturnForLaunch(record, player, foldcade.plugins::player) ?: continue
            finish(pending)
        }
    }

    /** Kept on disk too, so a process that dies while the game runs still reads its saves back. */
    private fun rememberReturn(pending: LibraryReturn) {
        libraryReturn = pending
        // Make the record visible to VMU setup immediately, even before the disk write finishes.
        if (pending.player is FlycastPlayer) foldcade.store.rememberFlycastReturn(pending.storeKey, pending.encode())
        else foldcade.scope.launch { foldcade.store.setPendingSaveReturn(pending.storeKey, pending.encode()) }
    }

    private suspend fun awaitSaveBridge() = withContext(Dispatchers.Main.immediate) {
        val control = foldcade.deviceControl
        if (control.state == null) kotlinx.coroutines.withTimeoutOrNull(5_000) { control.awaitFirstState() }
        foldcade.refreshSaveBindings()
    }

    /**
     * Read-backs an earlier process never finished. Runs only when no game is
     * open, and only once the plugins are loaded: before that no player can be
     * found, and the record would be dropped.
     */
    internal suspend fun resumeLostReturn(onlyPlayerId: String? = null) {
        var checkedBridge = false
        recoverLostReturns(foldcade.store, foldcade.plugins::player) { lost, stored ->
            if (onlyPlayerId != null && lost.player.id != onlyPlayerId) return@recoverLostReturns null
            if (!checkedBridge && (lost.player is HokkaidoPlayer || lost.player is Swap2NativePlayer || lost.player is DualScreenPlayer)) {
                checkedBridge = true
                awaitSaveBridge()
            }
            withContext(Dispatchers.Main.immediate) {
                // Closing a companion resumes its Home too. Close already owns this
                // persisted return; do not queue a second read behind its save lock.
                if (libraryReturn == null && foldcade.externalPlay.sessionId == null &&
                    lost.player.packageNames.none { it in foldcade.closingPlayers }) reconcile(lost, recovered = stored)
                else null
            }
        }
    }

    /**
     * Bind the whole screen and its later effects to the menu's original game. A game RomM doesn't
     * have opens on its own copy, with nothing to load: the page shows how its saves can get there.
     */
    private fun openSaves(gameId: String, message: String? = null, owner: Pair<String, String>? = null): Boolean {
        if (foldcade.launchWork.active) return false
        val route = foldcade.shell.savesMenuRoute(gameId) ?: return foldcade.shell.partnerSavesPage(gameId)?.let { page ->
            // Nothing to load or play: the page says who keeps this game's saves, and no request can act on it.
            foldcade.savePickerRequest = null
            foldcade.shell.presentSavePicker(page)
            true
        } ?: false
        @Suppress("NAME_SHADOWING") val owner = route.servers.firstOrNull { owner != null && it.backendId == owner.first && it.remoteKey == owner.second }
            ?: route.servers.firstOrNull { it == route.saves } ?: route.servers.firstOrNull() ?: route.saves
        val onRomm = route.servers.isNotEmpty()
        val player = foldcade.shell.savePlayer(route)
        val target = app.foldcade.language.SavePickerTarget(route.tileId, owner.backendId, owner.remoteKey, player?.id, ++foldcade.savePickerSerial)
        foldcade.savePickerRequest = SavePickerRequest(target, route, owner, player)
        val health = foldcade.shell.saveHealthOf(gameId)
        foldcade.shell.presentSavePicker(app.foldcade.language.SavePickerState(
            target, owner.label, player?.displayName ?: app.foldcade.language.SavePickerCopy.unknown,
            health, ownSlots = player?.saveDeclarations(owner).orEmpty().map { it.slot },
            deviceName = app.foldcade.language.SavePickerCopy.thisDeviceName(Build.MANUFACTURER.orEmpty(), Build.MODEL.orEmpty()),
            cleanupKeep = foldcade.store.saveCleanupKeep(cleanupKey(owner)),
            cleanupLast = foldcade.store.saveCleanupLog(cleanupKey(owner)).firstNotNullOfOrNull(app.foldcade.language.SaveCleanupRun::parse),
            loading = onRomm, message = message, onRomm = onRomm, canPlay = player != null,
        ).let { it.copy(route = foldcade.shell.savePickerRoute(target, foldcade.shell.savePickerHealth(target))).settled() })
        if (onRomm) loadSavePicker(target)
        return true
    }

    /**
     * The open Saves page again for [target]'s game and the RomM copy it named, now with the emulator
     * that plays it: a switch made while the old one held the game took effect when it closed.
     */
    internal fun reopenSaves(target: app.foldcade.language.SavePickerTarget) {
        if (isDestroyed || isFinishing || foldcade.shell.model.savePicker?.target != target) return
        openSaves(target.gameId, owner = target.libraryId to target.remoteKey)
    }

    /** The Saves page's route: switch the game to an emulator Foldcade syncs, then show its saves with it. */
    private fun useSavePlayer(target: app.foldcade.language.SavePickerTarget, choice: app.foldcade.language.PlayerChoice) {
        if (foldcade.shell.model.savePicker?.target != target) return
        // A running session is never interrupted: the choice applies once its emulator closes.
        val running = foldcade.shell.runningPlayer(target.gameId)?.takeIf { it.id != choice.playerId }
        foldcade.shell.useSavePlayer(target.gameId, choice)
        val message = running?.let { app.foldcade.language.SaveRouteCopy.afterClose(choice.label, it.displayName) }
            ?: app.foldcade.language.SaveRouteCopy.switched(choice.label)
        // A launch starting meanwhile owns the screen; this page just stops waiting and says the switch happened.
        if (!openSaves(target.gameId, message, owner = target.libraryId to target.remoteKey)) foldcade.shell.updateSavePicker(target) { it.copy(busy = false, message = message) }
    }

    /** The Saves page's load in flight. A newer load cancels it, so only the latest listing is shown. */
    private val savePickerLoad = LatestLoad()

    private fun loadSavePicker(target: app.foldcade.language.SavePickerTarget) {
        val request = foldcade.savePickerRequest?.takeIf { it.target == target } ?: return
        // A game RomM doesn't have has no list to ask for.
        if (request.route.servers.isEmpty()) return
        savePickerLoad.start(foldcade.scope) { stillLatest ->
            try {
                // The kinds come with the listing they describe, so no other load can relabel these rows.
                val listing = foldcade.plugins.serverSaveListing(request.owner.backendId, request.owner, request.player)
                val listed = listing.saves
                val kinds = listing.kinds
                val backups = foldcade.plugins.serverSaveBackups(request.owner.backendId, request.owner)
                val origins = foldcade.plugins.serverSaveOrigins(request.owner.backendId, request.owner)
                // RomM names an emulator by its id; players know it by its name.
                val names = foldcade.plugins.playerIds().mapNotNull { foldcade.plugins.player(it) }
                    .associate { it.id.substringBefore('.').lowercase() to it.displayName }
                // A copy of bytes a slot still holds is shown once, as that slot's version.
                val saves = listed.filter { kinds[it.id] != app.foldcade.api.plugin.ServerSaveKind.Duplicate }.map {
                    // A source names the emulator only when it is an emulator's id outright.
                    val emulatorName = it.emulator?.substringBefore('.')?.lowercase()?.let(names::get)
                        ?: it.source?.takeIf { _ -> it.emulator == null }?.lowercase()?.let(names::get)
                    val origin = origins[it.id]?.let { detail -> app.foldcade.language.SavePickerOrigin(detail.client, detail.deviceName, detail.thisDevice) }
                    val label = saveEmulatorLabel(target.playerId, it.emulator, origin?.client, emulatorName)
                    // A library that names kinds says which saves are its Backups in this same listing.
                    val backup = if (kinds.isEmpty()) it.id in backups else kinds[it.id] == app.foldcade.api.plugin.ServerSaveKind.Backup
                    app.foldcade.language.SavePickerSave(it.id, it.slot, it.emulator, it.source, it.updatedAtMillis, it.sizeBytes, it.playing, it.screenshotUri, backup, origin, label,
                        folderLabel = it.source.takeIf { _ -> request.owner.backendId == RommCredentials.PLUGIN_ID && backup },
                        kind = saveKind(kinds[it.id], backup = backup, slot = it.slot))
                }.let { app.foldcade.language.managerOrder(it) }
                val pokeCloud = request.player is PokeDaisyPlayer && withContext(Dispatchers.IO) { foldcade.pokeCloudSync() }
                withContext(Dispatchers.Main.immediate) {
                    // A newer load owns the page now.
                    if (!stillLatest()) return@withContext
                    foldcade.shell.updateSavePicker(target) { previous ->
                        val id = previous.focused?.id
                        // A save that left the list (as one just deleted) keeps focus where it was, on the row that took its place.
                        val index = if (previous.index == 0) 0 else saves.indexOfFirst { it.id == id }.let { if (it >= 0) it + 1 else previous.index }
                        previous.copy(saves = saves, index = index, loading = false, error = false,
                            pokeCloudSync = pokeCloud, health = foldcade.shell.savePickerHealth(target), ownSlots = request.player?.saveDeclarations(request.owner).orEmpty().map { it.slot }).settled()
                    }
                    // A cleanup rule the player previewed and turned on runs here, where they see it, once per opening.
                    runDueSaveCleanup()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // With no network at all, the page sends the player to Wi-Fi and reloads once it is back.
                val offline = !foldcade.hasValidatedNetwork()
                withContext(Dispatchers.Main.immediate) {
                    if (stillLatest()) foldcade.shell.updateSavePicker(target) { it.copy(loading = false, error = true, offline = offline) }
                }
            }
        }
    }

    /** A library that names no kinds still has slots and Backups: a slotted save reads as current, an unslotted one as unslotted. */
    private fun saveKind(kind: app.foldcade.api.plugin.ServerSaveKind?, backup: Boolean, slot: String?): app.foldcade.language.SaveKind = when (kind) {
        app.foldcade.api.plugin.ServerSaveKind.Current -> app.foldcade.language.SaveKind.Current
        app.foldcade.api.plugin.ServerSaveKind.Older -> app.foldcade.language.SaveKind.Older
        app.foldcade.api.plugin.ServerSaveKind.Backup -> app.foldcade.language.SaveKind.Backup
        app.foldcade.api.plugin.ServerSaveKind.KeptAfterConflict -> app.foldcade.language.SaveKind.KeptAfterConflict
        app.foldcade.api.plugin.ServerSaveKind.Unslotted -> app.foldcade.language.SaveKind.Unslotted
        // Not shown; a duplicate reads as the Backup it is if one ever reaches here.
        app.foldcade.api.plugin.ServerSaveKind.Duplicate, null -> when {
            backup -> app.foldcade.language.SaveKind.Backup
            slot.isNullOrBlank() -> app.foldcade.language.SaveKind.Unslotted
            else -> app.foldcade.language.SaveKind.Current
        }
    }

    /**
     * A confirmed delete waits [SAVE_DELETE_UNDO_MS] for Undo, then asks the library, which syncs first and
     * checks every rule again against a fresh listing. Nothing on RomM changes before the window passes,
     * and a delete whose page closed still goes, since the player confirmed it.
     */
    private fun deletePickedSave(target: app.foldcade.language.SavePickerTarget, saveId: String) {
        val request = foldcade.savePickerRequest?.takeIf { it.target == target } ?: return
        val key = target to saveId
        foldcade.pendingSaveDeletes.remove(key)?.cancel()
        foldcade.pendingSaveDeletes[key] = foldcade.scope.launch {
            delay(SAVE_DELETE_UNDO_MS)
            val job = currentCoroutineContext()[Job]
            // The window closes on the main thread, where Undo runs: one of them wins, never both.
            val committed = withContext(NonCancellable + Dispatchers.Main.immediate) {
                (job?.isActive == true && foldcade.pendingSaveDeletes[key] === job).also { if (it) foldcade.pendingSaveDeletes.remove(key) }
            }
            if (!committed) return@launch
            // Past this point the delete goes ahead: the page stops offering Undo.
            val kind = withContext(NonCancellable + Dispatchers.Main.immediate) {
                foldcade.shell.model.savePicker?.pendingDelete?.takeIf { it.id == saveId }?.kind
            }
            withContext(NonCancellable + Dispatchers.Main.immediate) {
                foldcade.shell.updateSavePicker(target) { it.copy(deleteCommitted = it.pendingDelete?.id == saveId || it.deleteCommitted) }
            }
            val message = withContext(NonCancellable) {
                // An emulator on either display may still be writing the save the sync reads first.
                if (foldcade.launchWork.active || Panel.entries.any { foldcade.store.session.externalOn(it) != null }) return@withContext app.foldcade.language.SavePickerCopy.deleteBlockedPlaying
                try {
                    foldcade.saveFlow.withLock {
                        // Asked again under the lock a launch also takes, so a launch that won it first is seen.
                        if (gameBusy()) return@withContext app.foldcade.language.SavePickerCopy.deleteBlockedPlaying
                        foldcade.plugins.deleteServerSave(request.owner.backendId, request.owner, saveId, request.player)
                    }
                    app.foldcade.language.SavePickerCopy.deleted(kind)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (incomplete: app.foldcade.api.plugin.PluginException.SaveDeleteIncomplete) {
                    app.foldcade.language.SavePickerCopy.deleteIncomplete
                } catch (refused: app.foldcade.api.plugin.PluginException.SaveDeleteRefused) {
                    when (refused.why) {
                        app.foldcade.api.plugin.SaveDeleteRefusal.ConflictWaiting -> app.foldcade.language.SavePickerCopy.deleteRefusedConflict
                        else -> app.foldcade.language.SavePickerCopy.deleteRefusedInUse
                    }
                } catch (_: Exception) {
                    app.foldcade.language.SavePickerCopy.deleteFailed
                }
            }
            withContext(NonCancellable + Dispatchers.Main.immediate) {
                foldcade.shell.updateSavePicker(target) { page ->
                    val done = page.pendingDelete?.id == saveId
                    page.copy(pendingDelete = page.pendingDelete.takeUnless { done }, deleteCommitted = page.deleteCommitted && !done, message = message)
                }
                if (foldcade.shell.model.savePicker?.target == target) loadSavePicker(target)
            }
        }
    }

    /**
     * A game's cleanup rule and log are its own on its own server: another server can reuse the same ROM ID
     * for another game, which must never inherit a rule the player previewed for this one.
     */
    private fun cleanupKey(owner: Game): String {
        val server = if (owner.backendId == RommCredentials.PLUGIN_ID) foldcade.store.rommOrigin().orEmpty() else ""
        return "${owner.backendId}:$server:${owner.remoteKey}"
    }

    /** A game being played or launched: its save may still be changing, so nothing is removed. */
    private fun gameBusy(): Boolean = foldcade.launchWork.active || Panel.entries.any { foldcade.store.session.externalOn(it) != null }

    /**
     * Removes [saveIds] for the game's cleanup rule: the saves a preview listed, or on [auto] the rule's
     * candidates when Saves opens. The library syncs first and checks each one again; whatever it
     * removes is logged with its name and time.
     */
    /**
     * Runs the cleanup due on the open Saves page, if any: a confirmed run that waited for a game to close,
     * or the rule's own run once per opening. Asked after each load and when Foldcade comes back from a game.
     */
    private fun runDueSaveCleanup() {
        val page = foldcade.shell.model.savePicker ?: return
        if (foldcade.savePickerRequest?.target != page.target) return
        // Not while any delete of this game still waits out its undo window, from this opening or an earlier one.
        val deleting = foldcade.pendingSaveDeletes.keys.any { it.first.gameId == page.target.gameId }
        foldcade.saveCleanupOpenings.next(page, gameBusy(), deleting)?.let { runSaveCleanup(page.target, it) }
    }

    private fun runSaveCleanup(target: app.foldcade.language.SavePickerTarget, plan: app.foldcade.language.SaveCleanupPlan) {
        val (keep, saveIds, auto) = plan
        val request = foldcade.savePickerRequest?.takeIf { it.target == target } ?: return
        val named = foldcade.shell.model.savePicker?.takeIf { it.target == target }?.let { page ->
            val names = app.foldcade.language.saveNames(page.saves, page.ownSlots, dateStyle(this), System.currentTimeMillis(), withTime = true)
            page.saves.filter { it.id in saveIds }.associate { it.id to (names[it.id] ?: it.id) }
        }.orEmpty()
        foldcade.shell.updateSavePicker(target) { it.copy(busy = true, busyNote = app.foldcade.language.SavePickerCopy.removing(saveIds.size), message = null) }
        foldcade.scope.launch {
            // A game open before anything was removed: the run waits for it to close rather than being lost.
            var stoppedForGame = false
            val message = withContext(NonCancellable) {
                if (gameBusy()) return@withContext app.foldcade.language.SavePickerCopy.cleanupBlockedPlaying.also { stoppedForGame = true }
                try {
                    val removed = foldcade.saveFlow.withLock {
                        // Asked again under the lock a launch also takes, so a launch that won it first is seen.
                        if (gameBusy()) return@withContext app.foldcade.language.SavePickerCopy.cleanupBlockedPlaying.also { stoppedForGame = true }
                        foldcade.plugins.cleanUpServerSaves(request.owner.backendId, request.owner, saveIds, request.player)
                    }
                    if (removed.isNotEmpty()) {
                        val line = app.foldcade.language.SaveCleanupRun(System.currentTimeMillis(), removed.size)
                            .logLine("Removed ${removed.joinToString("; ") { named[it] ?: it }}" + if (auto) " (rule)" else "")
                        withContext(Dispatchers.Main.immediate) { foldcade.store.logSaveCleanup(cleanupKey(request.owner), line) }
                        android.util.Log.i("Foldcade", "Save cleanup for ${request.owner.label}, keep $keep: $line")
                    }
                    app.foldcade.language.SavePickerCopy.cleanedUp(removed.size, keep).takeIf { removed.isNotEmpty() || !auto }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: app.foldcade.api.plugin.PluginException.SaveDeleteIncomplete) {
                    // Some may be gone: the log says which it was trying, so a removal is never unrecorded.
                    val line = app.foldcade.language.SaveCleanupRun(System.currentTimeMillis(), 0, partial = true)
                        .logLine("Stopped part way, tried ${saveIds.joinToString("; ") { named[it] ?: it }}" + if (auto) " (rule)" else "")
                    withContext(NonCancellable + Dispatchers.Main.immediate) { foldcade.store.logSaveCleanup(cleanupKey(request.owner), line) }
                    android.util.Log.i("Foldcade", "Save cleanup for ${request.owner.label}, keep $keep: $line")
                    app.foldcade.language.SavePickerCopy.cleanupIncomplete
                } catch (refused: app.foldcade.api.plugin.PluginException.SaveDeleteRefused) {
                    if (refused.why == app.foldcade.api.plugin.SaveDeleteRefusal.ConflictWaiting) app.foldcade.language.SavePickerCopy.deleteRefusedConflict
                    else app.foldcade.language.SavePickerCopy.cleanupFailed
                } catch (_: Exception) {
                    app.foldcade.language.SavePickerCopy.cleanupFailed
                }
            }
            withContext(NonCancellable + Dispatchers.Main.immediate) {
                if (stoppedForGame) foldcade.saveCleanupOpenings.stoppedForGame(target, plan)
                val last = foldcade.store.saveCleanupLog(cleanupKey(request.owner)).firstNotNullOfOrNull(app.foldcade.language.SaveCleanupRun::parse)
                foldcade.shell.updateSavePicker(target) { it.copy(busy = false, busyNote = null, message = message ?: it.message, cleanupLast = last) }
                if (foldcade.shell.model.savePicker?.target == target) loadSavePicker(target)
            }
        }
    }

    /** The Saves page tries again by itself, as when the network it lacked comes back. */
    private fun retrySavePicker(target: app.foldcade.language.SavePickerTarget) {
        foldcade.shell.updateSavePicker(target) { it.copy(loading = true, error = false, offline = false, message = null) }
        loadSavePicker(target)
    }

    private fun changeServerSave(target: app.foldcade.language.SavePickerTarget, saveId: String?,
        destination: app.foldcade.language.SaveDestination? = null, resumeStorageSync: Boolean = false) {
        val request = foldcade.savePickerRequest?.takeIf { it.target == target } ?: return
        val page = foldcade.shell.model.savePicker?.takeIf { it.target == target } ?: return
        if (resumeStorageSync && !page.canResumeStorageSync) {
            foldcade.shell.updateSavePicker(target) { it.copy(busy = false) }
            return
        }
        val incident = request.player?.let { player -> foldcade.saveProtection.incidents().firstOrNull { it.gatesLaunch(player, request.owner) } }
        if ((saveId != null || resumeStorageSync) && incident != null) {
            foldcade.shell.updateSavePicker(target) { it.copy(busy = false, confirmation = null) }
            openSaveFix(incident.id)
            return
        }
        // An emulator on either display can still be writing its save; ask for Home first.
        if (foldcade.launchWork.active || Panel.entries.any { foldcade.store.session.externalOn(it) != null }) {
            foldcade.shell.updateSavePicker(target) { it.copy(busy = false, message = app.foldcade.language.SavePickerCopy.returnHome) }
            return
        }
        val installedPlayer = request.player?.takeIf { it.packageNames.any(::packageInstalled) }
        val needsPlayer = resumeStorageSync ||
            saveId != null && (destination == null || request.player?.saveDeclarations(request.owner).orEmpty().any { it.slot == destination.slot })
        if (needsPlayer && installedPlayer == null) {
            foldcade.shell.updateSavePicker(target) { it.copy(busy = false, message = app.foldcade.language.SavePickerCopy.installFirst) }
            return
        }
        foldcade.scope.launch {
            var success = false
            var resumedStorageSync = false
            var storagePickFailed = false
            var failure = app.foldcade.language.SavePickerCopy.failed
            try {
                // Picking a save can replace the working copy before launching it.
                foldcade.awaitSavePreparation()
                foldcade.saveFlow.withLock {
                    // Recovery after a restart may have opened an incident (a save beside the ROM, say) while
                    // this waited; the check before the wait didn't see it, so look again before placing.
                    if (saveId != null || resumeStorageSync) request.player?.let { player ->
                        foldcade.saveProtection.incidents().firstOrNull { it.gatesLaunch(player, request.owner) }
                            ?.let { throw SaveProtectionStop(it) }
                    }
                    if (installedPlayer != null) {
                        finishSwitchReturn(request.route, installedPlayer)
                        foldcade.routeSaveFolder(installedPlayer)
                    }
                    val eden = installedPlayer?.takeIf { it.usesSwitchAccounts }?.let { player ->
                        withContext(Dispatchers.IO) {
                            val access = foldcade.playerSaves.edenSaveAccess(player, request.owner)
                            val probe = foldcade.saveProbes.snapshot(player)
                            if (probe != null) foldcade.saveProbes.check(player, probe, eden = access)
                            foldcade.publishSaveGate(player, probe)
                            if (needsPlayer) foldcade.saveProtection.incidents().firstOrNull { it.playerKey == player.saveFolderId() && it.blocksLaunch }
                                ?.let { throw SaveProtectionStop(it) }
                            access
                        }
                    }
                    val flow = ServerSaveFlow(foldcade.playerSaves, foldcade.plugins, foldcade.store::saveAwaitsLoad,
                        storageRestoreDue = foldcade.store::storageSaveRestore,
                        clearStorageRestore = { due ->
                            if (foldcade.store.clearStorageSaveRestore(due) && due.withoutSync) {
                                resumedStorageSync = true
                                withContext(Dispatchers.Main.immediate) {
                                    if (resumeStorageSync) foldcade.shell.setSaveDestination(request.owner, app.foldcade.language.OffDeviceFact.Unknown)
                                    foldcade.shell.noteStorageSaveSyncChanged()
                                }
                            }
                        },
                        preserveOutside = foldcade.saveIncidentCopies::preserveBeforeLaunch,
                        firstLink = { route, owner, player, local, spots, observed, session ->
                            val installed = player.packageNames.firstOrNull(::packageInstalled)
                            checkOtherEden(route, owner, player, local, spots)
                                ?: foldcade.saveIncidentCopies.holdFirstLink(route, owner, player, local, spots, observed, session, installed)
                                    .also { if (it is FirstLinkResult.Stop) foldcade.publishSaveGate(player, null) }
                        },
                        protectionGate = { player, game, local ->
                            if (player.checksProviderSaveRoot || foldcade.playerSaveFolder(player)?.let(::isDataBridge) == true) withContext(Dispatchers.IO) {
                                var reading: ProbeSnapshot? = null
                                try { foldcade.saveProbes.gate(player, game, local) { reading = it } }
                                finally {
                                    val uri = (local as? LaunchTarget.ContentUri)?.uri ?: (local as? LaunchTarget.SharedFile)?.uri
                                    foldcade.associateSaveRepair(player, incidentGame(game, player, uri, foldcade.store.rommOrigin(), reading))
                                    foldcade.publishSaveGate(player, reading)
                                }
                            }
                        },
                        onHeadPlaced = { game, player ->
                            // Playing a chosen save is the explicit choice a first-link stop waits for.
                            foldcade.saveIncidentCopies.headPlaced(game, player, chosen = saveId != null && destination == null)
                            if (saveId != null && destination == null) {
                                val id = regressionIncidentId(game, player)
                                if (foldcade.saveProtection.incident(id)?.repair == app.foldcade.language.RepairState.Guided) {
                                    foldcade.saveProtection.close(id)
                                    foldcade.refreshSaveProtection(player, flowHeld = true)
                                }
                            }
                        },
                        awaitLoad = foldcade.store::setSaveAwaitsLoad)
                    val current = request.copy(player = installedPlayer)
                    if (resumeStorageSync) flow.resumeStorageSync(current, eden)
                    else flow.perform(current, saveId, destination, eden)
                }
                success = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (stop: SaveProtectionStop) {
                withContext(Dispatchers.Main.immediate) { openSaveFix(stop.incident.id) }
            } catch (error: Exception) {
                failure = serverSaveFailure(error)
                storagePickFailed = page.needsRommSaveChoice && error is StorageSavePickNotPlaced
            } finally {
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    foldcade.shell.updateSavePicker(target) { current ->
                        val message = when {
                            !success -> failure
                            resumeStorageSync -> if (current.onRomm) app.foldcade.language.SavePickerCopy.resumeNextPlay else app.foldcade.language.SavePickerCopy.resumeAfterLink
                            saveId == null -> app.foldcade.language.SavePickerCopy.synced
                            else -> app.foldcade.language.SavePickerCopy.copied
                        }
                        current.copy(busy = false, copying = null, message = message,
                            storagePickFailed = current.storagePickFailed || storagePickFailed,
                            index = if (storagePickFailed) 0 else current.index).settled()
                    }
                }
            }
            withContext(Dispatchers.Main.immediate) {
                if (success && saveId != null && destination == null && !isDestroyed && !isFinishing && foldcade.shell.model.savePicker?.target == target) {
                    foldcade.shell.presentSavePicker(null)
                    launchScreen = foldcade.runningOn(target.gameId)?.panel ?: foldcade.shell.model.playScreen().panel()
                    // The picked save belongs to this copy. Another copy on the tile may have its own head.
                    val route = if (resumedStorageSync) request.route.copy(saves = request.owner, servers = listOf(request.owner)) else request.route
                    launchBackendGame(request.owner.label, route.play.platformId, route, fresh = true)
                } else if (success && !resumeStorageSync) loadSavePicker(target)
            }
        }
    }

    /** Shows the first conflict that is still waiting, unless a launch or a preview is up. */
    internal fun refreshSaveConflict() {
        if (foldcade.suppressSaveConflict) return
        if (foldcade.shell.model.saveConflict?.let { it.preview || it.repair != null } == true) return
        foldcade.scope.launch {
            foldcade.awaitPlugins()
            if (foldcade.suppressSaveConflict) return@launch
            val pending = try {
                foldcade.plugins.pendingSaveConflicts()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                return@launch
            }
            withContext(Dispatchers.Main.immediate) {
                if (foldcade.suppressSaveConflict) return@withContext
                if (foldcade.shell.model.saveConflict?.let { it.preview || it.repair != null } == true) return@withContext
                foldcade.shell.presentSaveConflict(pending.firstOrNull()?.toPrompt())
            }
        }
    }

    private fun resolveSaveConflict(effect: Effect.ResolveSaveConflict) {
        if (effect.preview) return
        val repair = effect.repair
        if (repair != null) {
            resolveRepairChoice(effect, repair)
            return
        }
        if (effect.action == SaveConflictAction.DecideLater) {
            foldcade.scope.launch {
                try {
                    foldcade.plugins.resolveSaveConflict(
                        effect.libraryId,
                        effect.id,
                        SaveConflictChoice.DecideLater,
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    withContext(Dispatchers.Main.immediate) { refreshSaveConflict() }
                }
            }
            return
        }
        foldcade.scope.launch {
            try {
                foldcade.plugins.resolveSaveConflict(effect.libraryId, effect.id, effect.action.toChoice())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Unit
            }
            withContext(Dispatchers.Main.immediate) { refreshSaveConflict() }
        }
    }

    private fun resolveRepairChoice(effect: Effect.ResolveSaveConflict, choice: app.foldcade.language.RepairState.Choosing) {
        if (effect.action == SaveConflictAction.DecideLater) {
            foldcade.hostedAsk = null
            clearPendingLaunch()
            return
        }
        val incident = foldcade.saveProtection.incident(effect.id) ?: return
        val subject = incident.subject ?: return
        val held = foldcade.hostedAsk?.pending
        // Keep Later available while the selected save is being checked and placed.
        if (effect.action == SaveConflictAction.KeepBoth) foldcade.hostedAsk = null
        foldcade.shell.openSaveFix(incident, null, subject.playerId, owner = subject.game())
        foldcade.scope.launch {
            val done = foldcade.advanceSaveRepair(incident.id, choice = choice to effect.action)
            withContext(Dispatchers.Main.immediate) {
                val mayLaunch = done != null && foldcade.shell.model.saveFix?.incidentId == incident.id && !isDestroyed && !isFinishing
                if (mayLaunch) foldcade.hostedAsk = null
                if (done != null) foldcade.repairFinished(done)
                if (!mayLaunch) return@withContext
                foldcade.hostedAsk = null
                foldcade.shell.closeSaveFix()
                clearPendingLaunch()
                if (effect.action == SaveConflictAction.KeepBoth) return@withContext
                val route = held?.route?.takeIf { it.saves.backendId == subject.libraryId && it.saves.remoteKey == subject.gameId }
                    ?: foldcade.shell.launchRoute(foldcade.shell.tileOf(homeGameId(subject.libraryId, subject.gameId))) ?: return@withContext
                launchScreen = foldcade.shell.model.playScreen().panel()
                launchBackendGame(subject.label, subject.platformId, route, fresh = true)
            }
        }
    }

    /** Reads back what the player wrote and gives it to the library. */
    /** [recovered] is the stored record a lost return was read from. It is read back only if the record is still on disk. */
    private fun reconcile(pending: LibraryReturn, recovered: String? = null): Job {
        val returned = pending.copy(sessionEndedAtMillis = pending.sessionEndedAtMillis ?: System.currentTimeMillis())
        if (recovered == null) pending.player.packageNames.firstNotNullOfOrNull { name -> foldcade.runningGames.forPackage(name)?.takeIf { it.saves == pending } }?.let {
            foldcade.runningGames.note(it.copy(saves = returned))
        }
        // A Resume of this session while it still waits can call it off (resumeRunning).
        val readBack = if (recovered == null) ReturnReadBack(pending.storeKey, returned.sessionStartedAtMillis)
            .also { foldcade.returnReadBacks[pending.storeKey] = it } else null
        return foldcade.scope.launch {
            try {
                foldcade.saveFlow.withLock {
                    LaunchTrace.mark("return read-back holds save flow ${pending.game.remoteKey}")
                    if (readBack?.mayStart() == false) {
                        LaunchTrace.mark("return read-back called off by Resume ${pending.game.remoteKey}")
                        return@withLock
                    }
                    // A return read, or a new launch's record, can have replaced it while this waited for the lock.
                    if (recovered != null && recovered !in foldcade.store.pendingSaveReturns()) return@withLock
                    // Home may have restarted while the emulator still owns the battery.
                    if (recovered != null && pending.stillPlaying(::returnPlayerRunning)) return@withLock
                    val settleSince = if (recovered == null) returned.sessionEndedAtMillis else pending.sessionEndedAtMillis ?: 0L
                    // Only a return just now waits for the player to exit. A retry or another game's launch reads at once.
                    reconcileLocked(returned, settleSince = settleSince, freshReturn = recovered == null, readBack = readBack)
                    LaunchTrace.mark("return read-back releases save flow ${pending.game.remoteKey}")
                }
            } finally {
                readBack?.let { releaseReturnReadBack(foldcade.returnReadBacks, pending.storeKey, it) }
            }
        }
    }

    private data class ReadBack(val done: Boolean, val settlement: ReturnSettlement, val detail: String?)

    /**
     * The caller holds saveFlow, including any shutdown settling time before this read.
     * With [settleSince], when the session ended, a return first waits for the player to finish writing its saves.
     */
    private suspend fun reconcileLocked(
        pending: LibraryReturn, settleSince: Long? = null, quietMillis: Long = RETURN_SETTLE_POLL_MS,
        freshReturn: Boolean = false, readBack: ReturnReadBack? = null,
    ): ReadBack {
        var settlement = ReturnSettlement.BestEffort
        var quarantined = false
        var detail: String? = null
        val done = reconcilePendingSaveReturn(foldcade.store, pending, unreachable = { issue ->
            detail = issue.detail
            withContext(Dispatchers.Main.immediate) {
                foldcade.shell.noteSaveReachable(pending.game, pending.player.id, false, issue)
            }
        }) { pending ->
            foldcade.routeSaveFolder(pending.player)
            val endedAtMillis = checkNotNull(pending.sessionEndedAtMillis)
            val saves = foldcade.playerSaves
            // Older builds also recorded launches with neither an account nor a save destination.
            if (pending.player is HokkaidoPlayer && pending.edenSession == null && pending.spots.isEmpty()) return@reconcilePendingSaveReturn true
            val eden = pending.player.takeIf { it.usesSwitchAccounts }?.let { player -> planEdenReturn(saves, pending, player) }
            if (eden?.backupOnly == true) {
                foldcade.store.setPendingSaveReturn(pending.storeKey, pending.copy(preserveAsBackup = true).encode())
                foldcade.saveIncidentCopies.preserveEdenReturn(pending, eden)
                foldcade.refreshSaveProtection(pending.player, flowHeld = true)
                foldcade.refreshSaveReceiptSoon(pending.game, pending.player, emptyList())
                return@reconcilePendingSaveReturn true
            }
            // Home is back before a closed GBA DS or RetroDS process has exited. Reading it then finds the
            // app open and marks a fine save as not syncing until a later read, so a fresh return lets it exit first.
            if (waitsForPlayerExit(pending.player, freshReturn)) withContext(Dispatchers.IO) {
                val app = (pending.player as DualScreenPlayer).app
                if (!awaitReturnPlayerExit({ foldcade.dsRunning(app) })) Log.i("Foldcade", "return read-back ${pending.game.remoteKey}: ${app.title} still running")
            }
            val legacyBackup = foldcade.saveIncidentCopies.preserveUnsupportedRetroArchReturn(pending)
            // Read the card again, and do not set one up: the player has just been holding it.
            val spots = if (legacyBackup) emptyList() else eden?.spots ?: returnSpots(saves, pending)
            // Seed once before probes, Backup capture and both ordinary return paths.
            if (pending.player is PeanutsRecompPlayer || pending.player.usesSwitchAccounts) {
                saves.seedSwitchLayout(foldcade.plugins.library(pending.libraryId), pending.game, pending.player, spots)
            }
            // Home, Close and recovery can all reach the same GCI while Dolphin is writing.
            // Keep the durable return for retry before judging, capturing or publishing any bytes.
            val strict = pending.hasGameCubeFolderCard(spots)
            if (strict || (settleSince != null && spots.isNotEmpty())) {
                val quiet = if (strict) BACKGROUND_WRITE_MS else quietMillis
                val settled = awaitReturnSavesSettled(settleSince ?: endedAtMillis,
                    { saves.settleFingerprint(spots, strict) }, quietMillis = quiet,
                    pause = { readBack?.pause(it) ?: delay(it) }, stopped = { readBack?.stopIfWanted() == true })
                Log.i("Foldcade", "return read-back ${pending.game.remoteKey} settled=$settled after ${System.currentTimeMillis() - endedAtMillis}ms")
                settlement = returnSettlement(strict, settled)
            }
            // The last point a Resume can call this off: nothing has been judged, captured or published yet.
            // The durable record stays, and the resumed run continues this session. A wait the press ended
            // stays ended, so a press that then withdraws can't let an unsettled read through.
            if (readBack?.beginReading() == false) {
                LaunchTrace.mark("return read-back called off by Resume ${pending.game.remoteKey}")
                return@reconcilePendingSaveReturn false
            }
            if (settlement == ReturnSettlement.BusyCard) return@reconcilePendingSaveReturn false
            val reachable = spots.isNotEmpty() && pending.player.saveDeclarations(pending.game).all { declaration -> spots.any { it.slot == declaration.slot } }
            val probeTarget = pending.targetUri?.let { LaunchTarget.ContentUri(it) }
            val issue = if (reachable) null else probeTarget?.let { saves.unresolvedSpot(pending.player, pending.game, it) }
            withContext(Dispatchers.Main.immediate) { foldcade.shell.noteSaveReachable(pending.game, pending.player.id, reachable, issue) }
            val backupOnly = legacyBackup || pending.preserveAsBackup || foldcade.saveProtection.pendingBackup(pending.player.saveFolderId(), pending.game)
            // Judge and publish before reconcile can report Synced for the stale bound copy.
            // Optional probe failures still cannot block handing that copy back to the library.
            val key = pending.player.saveFolderId()
            var subject = incidentGame(pending.game, pending.player, pending.targetUri, foldcade.store.rommOrigin(), pending.baseline)
            var root = pending.baseline?.roots?.singleOrNull { it.bound }?.root
            var after: app.foldcade.language.ProbeSnapshot? = null
            var reinstalled = false
            fun hasOpenFolderIncident() = foldcade.saveProtection.incidents().any { it.playerKey == key && it.blocksLaunch && it.appliesTo(pending.game) &&
                it.kind in setOf(app.foldcade.language.IncidentKind.WrongFolder, app.foldcade.language.IncidentKind.FolderEmptied) }
            val openBeforeJudgement = hasOpenFolderIncident()
            try {
                val reading = foldcade.saveProbes.judgeReturn(pending.player, pending.game,
                    probeTarget, pending.baseline,
                    unprotected = backupOnly, startedByFoldcade = pending.startedByFoldcade,
                    sessionStartedAtMillis = pending.sessionStartedAtMillis, sessionEndedAtMillis = endedAtMillis, edenSpots = eden?.spots, spots = spots,
                    beforeJudgement = { snapshot ->
                        after = snapshot
                        root = snapshot.roots.singleOrNull { it.bound }?.root
                        reinstalled = root?.let { foldcade.saveProtection.reinstalled(key, it, snapshot.packageName, snapshot.installFirstMillis) } == true
                    })
                subject = incidentGame(pending.game, pending.player, pending.targetUri, foldcade.store.rommOrigin(), reading ?: pending.baseline)
                foldcade.associateSaveRepair(pending.player, subject)
                foldcade.publishSaveGate(pending.player, reading)
            } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { Unit }
            if (pending.player is RetroArchPlayer || pending.player is DolphinPlayer || pending.player.probesContentSaves) try {
                foldcade.saveProbes.captureReturn(pending.player, pending.game, probeTarget, pending.baseline, after, backupOnly)
            } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { return@reconcilePendingSaveReturn false }
            foldcade.saveProbes.stageDuckStationReturn(pending.player, pending.game, spots, pending.sessionStartedAtMillis, endedAtMillis,
                startedByFoldcade = pending.startedByFoldcade)
            val preserved = try {
                val providerPlayer = pending.player.checksProviderSaveRoot
                val lostProvider = providerPlayer &&
                    foldcade.saveProtection.incidents().any { it.playerKey == key && it.kind == IncidentKind.LostAccess && it.blocksLaunch }
                // A legacy Backup does not complete the fence for a compatible working slot.
                if (legacyBackup) true
                else if (providerPlayer && spots.isEmpty()) {
                    // Leave an unreadable launch-time spot in place and fence it before any later placement.
                    if (pending.spots.isNotEmpty()) foldcade.saveProtection.requireBackup(key, pending.game)
                    true
                }
                else foldcade.saveProbes.preserveArmsX2Return(pending, probeTarget, spots, after) ||
                    // A fenced return with no card held or found has nothing to stage. The fence stays for the next placement.
                    pending.player is ArmsX2Player && spots.isEmpty() && pending.spots.isEmpty() &&
                    (pending.preserveAsBackup || foldcade.saveProtection.pendingBackup(key, pending.game)) ||
                    foldcade.saveIncidentCopies.preserveReturn(pending.game, pending.player, spots, pending.preserveAsBackup || lostProvider, pending.firstLink)
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (_: Exception) {
                // Keep both the return record and the durable per-game latch. A later launch must stage it before placement.
                return@reconcilePendingSaveReturn false
            }
            val regressionContext = returnRegressionContext(pending.baseline, after, pending.player is HostedSaveFolder && spots.none { isDataBridge(it.folderUri) },
                null, null, // Eden profile changes are handled by the frozen Backup-only return above.
                reinstalled, openBeforeJudgement || hasOpenFolderIncident())
            val (observed, returned) = when {
                preserved -> app.foldcade.api.plugin.ObservedSaves(emptyList()) to null
                subject.origin != null && spots.size == 1 &&
                    app.foldcade.plugins.romm.supportsRommRepair(foldcade.plugins.library(pending.libraryId)) ->
                    foldcade.saveRegression.capture(pending.libraryId, pending.game, pending.player, spots)
                else -> saves.changedSince(pending.libraryId, pending.game, pending.player, spots) to null
            }
            quarantined = returned?.let {
                foldcade.saveRegression.quarantine(subject.copy(edenContext = eden?.context?.repairKey()), pending.player, it, root, regressionContext)
            } == true
            if (!preserved && !quarantined) {
                // The library may finish its sync before reconcile returns. The notice waits for either.
                withContext(Dispatchers.Main.immediate) { foldcade.expectSaveReturn(pending.libraryId, pending.game) }
                var announced = true
                try {
                    val result = foldcade.plugins.reconcile(
                        pending.libraryId,
                        pending.game,
                        playerForSaveSpots(pending.player, pending.game, spots),
                        observed,
                    )
                    withContext(Dispatchers.Main.immediate) {
                        announced = false
                        foldcade.noteSaveReturn(pending.libraryId, pending.game, result.outcome)
                    }
                } finally {
                    // Taken back before the save flow is free, so the next hand-back's own announcement stays.
                    if (announced) {
                        withContext(NonCancellable + Dispatchers.Main.immediate) {
                            foldcade.dropSaveReturn(pending.libraryId, pending.game)
                        }
                    }
                }
                saves.noteHandedOver(pending.libraryId, pending.game, pending.player, spots, observed)
            }
            // Optional evidence and live-copy capture cannot prevent the bound save reaching RomM.
            try {
                if (pending.player !is RetroArchPlayer && pending.player !is DolphinPlayer && !pending.player.probesContentSaves)
                    foldcade.saveProbes.captureReturn(pending.player, pending.game, probeTarget, pending.baseline, after)
                foldcade.saveIncidentCopies.keepSoon(pending.game, pending.player)
            } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { Unit }
            foldcade.refreshSaveProtection(pending.player, flowHeld = true)
            // A session can finish in the old folder. Only the current location can earn a receipt.
            val current = if (pending.player is DualScreenPlayer && pending.targetUri != null)
                saves.spots(pending.player, pending.game, LaunchTarget.ContentUri(pending.targetUri)) else spots
            foldcade.refreshSaveReceiptSoon(pending.game, pending.player, current)
            true
        }
        if (done && quarantined) foldcade.resumeSaveRepairs()
        return ReadBack(done, settlement, detail)
    }

}

/** The player [askHostedSaves] asked about, and the library launch [pending] on the answer, if any. */
/** [returnTo] is the game a launch-time setup message was shown for, when no launch waits on the answer. */
internal class HostedAsk(val playerId: String, val pending: PendingBackendLaunch?, val storageRestore: StorageRestoreProblem? = null,
    val returnTo: String? = null)

/** The game Home goes back to after the player a setup message opened: the game that asked, if any. */
internal fun setupReturnTile(ask: HostedAsk?): String? = ask?.pending?.route?.tileId ?: ask?.returnTo

/**
 * Firmware download progress on one game's tile, the same pulse and fraction a game download uses.
 * A game that is already downloading keeps that begin and end. This only adds the fraction,
 * and clears a pulse it started itself so the tile does not stay on Downloading.
 */
private class TileDownload(
    private val shell: ShellController,
    private val libraryId: String,
    private val remoteKey: String,
) {
    private val main = Handler(Looper.getMainLooper())
    private var owned = false
    /** A report has been posted. That post is what claims the tile. */
    @Volatile private var claimed = false
    private var shownAt = 0L
    private var shown = -1L

    fun onStep(step: RomProgress) {
        val reported = when (step) {
            is RomProgress.Receiving -> {
                val total = step.total
                val percent = if (total != null && total > 0L) step.bytes * 100 / total else -1L
                val now = System.nanoTime()
                val last = total != null && step.bytes >= total
                // The first report claims the tile. The gap must not drop it.
                if (claimed && !last && (percent == shown || now - shownAt < PROGRESS_GAP_NS)) return
                shownAt = now
                shown = percent
                GameActivity.Downloading(step.bytes, total)
            }
            RomProgress.Checking -> GameActivity.Checking
        }
        claimed = true
        main.post {
            if (!owned && shell.beginDownload(libraryId, remoteKey)) owned = true
            shell.noteActivity(libraryId, remoteKey, reported, System.currentTimeMillis(), firmware = true)
        }
    }

    /** Waits until the queued progress has been applied, then drops a pulse this download started. */
    suspend fun finish() {
        val done = CompletableDeferred<Unit>()
        main.post {
            try {
                if (owned) {
                    shell.endDownload(libraryId, remoteKey)
                    shell.settleActivity(libraryId, remoteKey)
                    owned = false
                }
            } finally {
                done.complete(Unit)
            }
        }
        done.await()
    }

    private companion object {
        /** Same gap the RomM library uses between download reports. */
        const val PROGRESS_GAP_NS = 100_000_000L
    }
}

/** A library launch held while its player's save folder is asked for. */
internal class PendingBackendLaunch(
    val title: String,
    val platformId: String?,
    val route: GameRoute,
    val playerId: String,
    /** The screen A or X asked for, which a recreated Home would not know. */
    val screen: Panel,
    /** Restart asked for it, so the answer starts the game over rather than bringing it back. */
    val fresh: Boolean = false,
)

/** See [FoldcadeHomeActivity.armRestart]. */
class PendingRestart(val intent: Intent, val displayId: Int, val until: Long)

/** How long after a start a return counts as the player quitting to switch games. */
private const val RESTART_WINDOW_MS = 3_000L

/** The session's id for an app Foldcade did not open. */
internal const val OTHER_APP_ID = "android:other"

/** How long A on a text field waits for its screen to take focus before raising the keyboard anyway. */
private const val KEYBOARD_FOCUS_WAIT_MS = 1_000L

/** How long after A or X a start still grows from the pressed tile. Later ones waited on something. */
private const val BLOOM_PRESS_MS = 1_500L

internal const val EXTRA_ANDROID_SHELF = "app.foldcade.extra.SHELF"
internal const val EXTRA_FOLDER_LIBRARY = "app.foldcade.extra.FOLDER_LIBRARY"

private fun SaveConflict.toPrompt(): SaveConflictPrompt = SaveConflictPrompt(
    id = id,
    libraryId = libraryId,
    gameLabel = gameLabel,
    local = local.toSide(),
    remote = remote.toSide(),
)

private fun SaveCopy.toSide(): SaveConflictSide = SaveConflictSide(source, updatedAtMillis, sizeBytes)

private fun SaveConflictAction.toChoice(): SaveConflictChoice = when (this) {
    SaveConflictAction.KeepLocal -> SaveConflictChoice.KeepLocal
    SaveConflictAction.KeepRemote -> SaveConflictChoice.KeepRemote
    SaveConflictAction.KeepBoth -> SaveConflictChoice.KeepBoth
    SaveConflictAction.DecideLater -> SaveConflictChoice.DecideLater
}

private val Player.hasDualScreenAlternative: Boolean
    get() = platformId in setOf("game-boy", "game-boy-color", "game-boy-advance", "gb", "gbc", "gba", "snes", "playstation")

// A launch-only emulator has no sync offer to decline. Both it and an explicit Play anyway
// can start while the previous player is unavailable, without taking over its pending return.
internal fun Player.independentReturn(game: Game, syncing: Boolean): Boolean =
    !syncing || hasDualScreenAlternative && !supportsSaveSync(game)

internal data class LibraryReturn(
    val libraryId: String,
    val game: Game,
    val player: Player,
    val spots: List<SaveSpot> = emptyList(),
    /** The game file, so a return can find the card again without setting one up. */
    val targetUri: String? = null,
    val baseline: app.foldcade.language.ProbeSnapshot? = null,
    val unprotectedSession: Boolean = false,
    /** Decided after the successful start; later incident closure cannot authorize promotion. */
    val preserveAsBackup: Boolean = false,
    val startedByFoldcade: Boolean = true,
    val sessionStartedAtMillis: Long? = null,
    val sessionEndedAtMillis: Long? = null,
    val edenSession: EdenSaveSession? = null,
    /** The first-link stop this session played past, on the server it was raised for. Only it is followed on return. */
    val firstLink: FirstLinkSession? = null,
    // Keep the same identity on resume, close and process recovery, even if the start time changes.
    val bypassId: String? = if (player !is DualScreenPlayer && player.independentReturn(game, !unprotectedSession))
        java.util.UUID.randomUUID().toString() else null,
)

private fun SessionStore.hasFlycastReturn(openOnly: Boolean): Boolean = pendingSaveReturns().any { stored ->
    val json = runCatching { JSONObject(stored) }.getOrNull() ?: return@any false
    json.optString("player") == FlycastPlayer.ID &&
        (!openOnly || runCatching { json.nullableLong("sessionEndedAtMillis") }.getOrNull() == null)
}

/** Defer automatic setup to a later launch if any card still awaits read-back. */
internal fun SessionStore.canAutoApplyFlycastVmu(running: Boolean): Boolean =
    !running && !hasFlycastReturn(openOnly = false)

/** Settings can recover a failed return. Changing PerGameVmu leaves the shared card intact. */
internal fun SessionStore.canChangeFlycastVmu(running: Boolean, saveFlowLocked: Boolean, blocked: (String) -> Unit): Boolean {
    val busy = running || saveFlowLocked || hasFlycastReturn(openOnly = true)
    if (!busy) return true
    blocked("Finish your last game and let Foldcade sync its save before changing Flycast’s VMU setting.")
    return false
}

/** Whether this return is the same session as [other]: same record and same start. */
internal fun LibraryReturn?.isSessionOf(other: LibraryReturn): Boolean =
    this != null && storeKey == other.storeKey && sessionStartedAtMillis == other.sessionStartedAtMillis

/** Close can recover a task's saved return even after the original Home process is gone. */
internal suspend fun reconcileClosedPlayerReturns(
    packageName: String, store: SessionStore, player: (String) -> Player?, reconcile: suspend (LibraryReturn) -> Boolean,
) {
    for (stored in store.pendingSaveReturns()) {
        val pending = decodeLibraryReturn(stored, player) ?: continue
        if (packageName in pending.player.packageNames) reconcile(pending)
    }
}

internal class PendingSaveRead(detail: String, private val peanuts: Boolean, private val allowBypass: Boolean = true) :
    UnresolvedSaveNotPlaced(detail = detail, incompatible = true) {
    fun dialog(screen: HostScreen): DialogState {
        val buttons = buildList {
            if (peanuts) add(DialogButton.OpenPeanuts)
            if (allowBypass) add(DialogButton.PlayWithoutSyncing)
            add(DialogButton.NotNow)
        }
        return DialogState(kind = DialogKind.EdenSaveHold, title = "Finish syncing your save",
            body = checkNotNull(detail), buttons = buttons, index = if (peanuts) 0 else buttons.lastIndex,
            safeIndex = buttons.lastIndex, screen = screen, holdsLaunch = true)
    }
}

private suspend fun LibraryReturn.stillPlaying(running: suspend (String) -> Boolean): Boolean =
    sessionEndedAtMillis == null && player.packageNames.any { running(it) }

private fun Player.needsOwnReturn() = this is PeanutsRecompPlayer || this is HokkaidoPlayer ||
    this is Swap2NativePlayer || this is DualScreenPlayer

/** Ordinary players can still hand over their working save when a stored player is gone. */
internal fun decodeReturnForLaunch(record: String, player: Player, lookup: (String) -> Player?): LibraryReturn? {
    val pending = decodeLibraryReturn(record, lookup)
    if (pending == null && (player.needsOwnReturn() || player.usesSwitchAccounts)) throw SaveNotPlaced()
    return pending
}

internal suspend fun finishPendingSwitchSave(
    player: Player, previous: LibraryReturn, running: suspend (String) -> Boolean, read: suspend (LibraryReturn) -> Boolean,
) {
    if (previous.bypassId == null && previous.player.id == player.id &&
        !previous.player.needsOwnReturn() && !player.needsOwnReturn()) return
    if (previous.stillPlaying(running)) {
        val detail = if (previous.player is DualScreenPlayer) previous.player.app.stillOpen
            else "${previous.player.displayName} is still open. Close ${previous.player.displayName}, then try again."
        // A second start in the same emulator can just resume the existing game. Swap2 shares a live
        // account with Hokkaido, so an open Hokkaido is never bypassed from Swap2 either.
        throw PendingSaveRead(detail, peanuts = false, allowBypass = previous.player.id != player.id &&
            previous.player.packageNames.none { it in player.packageNames } &&
            !(player is Swap2NativePlayer && previous.player is HokkaidoPlayer))
    }
    val detail = try {
        if (read(previous)) return
        when {
            player is Swap2NativePlayer -> HokkaidoCopy.unavailable
            previous.player is PeanutsRecompPlayer -> PEANUTS_SAVE_RECOVERY
            previous.player.id == player.id -> "Foldcade hasn’t finished syncing your last ${player.displayName} save. Choose Play anyway to play without syncing this time. Foldcade tries again next time you start the game."
            previous.player is DualScreenPlayer && previous.player.app != DsApp.Poke -> "Open ${previous.game.label} in ${previous.player.displayName}, press ${previous.player.app.menu} and choose Close ${previous.player.displayName} so Foldcade can finish its save."
            else -> "Open ${previous.game.label} in ${previous.player.displayName} and close it so Foldcade can finish its save."
        }
    } catch (blocked: HokkaidoNotPlaced) {
        // Swap2 shares a live account with Hokkaido. Never bypass an open game there.
        if (player is Swap2NativePlayer && blocked !is BridgeUnavailable &&
            blocked.detail != app.foldcade.language.HokkaidoCopy.unavailable) throw blocked
        blocked.detail
    }
    throw PendingSaveRead(detail, previous.player is PeanutsRecompPlayer)
}

/** Wait for the read-backs themselves, including time queued behind the save lock. */
internal suspend fun recoverLostReturns(
    store: SessionStore, player: (String) -> Player?, reconcile: suspend (LibraryReturn, String) -> Job?,
) {
    store.pendingSaveReturns().mapNotNull { stored ->
        val lost = decodeLibraryReturn(stored, player)
        if (lost == null) {
            // The player is gone or the record is unreadable. Its next launch still hands the save over.
            storedReturnKey(stored)?.let { store.setPendingSaveReturn(it, null) }
            return@mapNotNull null
        }
        reconcile(lost, stored)
    }.joinAll()
}

/** Keep the pending record until the return completes. An unresolvable spot must also clear the all-clear on Home. */
internal suspend fun reconcilePendingSaveReturn(
    store: SessionStore, pending: LibraryReturn, unreachable: suspend (SpotFact.Unresolved) -> Unit,
    reconcile: suspend (LibraryReturn) -> Boolean,
): Boolean = try {
    // Keep upload, lock and retry time out of the launch's minimum session duration.
    val returned = pending.copy(sessionEndedAtMillis = pending.sessionEndedAtMillis ?: System.currentTimeMillis())
    // A newer launch of the same game stored its own record while this one waited. Its launch already handed
    // these bytes over, and its own return reads the game back. Leave its record alone.
    val stored = store.pendingSaveReturn(pending.storeKey)
    if (stored != null && storedSessionStart(stored).let { it != null && it != returned.sessionStartedAtMillis }) return false
    store.setPendingSaveReturn(pending.storeKey, returned.encode())
    // A launch of the same game can write its own record while this read-back runs. Keep that one.
    reconcile(returned).also { done ->
        if (done) store.clearPendingSaveReturn(pending.storeKey) { storedSessionStart(it) == returned.sessionStartedAtMillis }
    }
} catch (blocked: HokkaidoNotPlaced) {
    unreachable(SpotFact.Unresolved(SpotIssue.Unreadable, blocked.detail))
    false
} catch (blocked: UnresolvedSaveNotPlaced) {
    unreachable(SpotFact.Unresolved(SpotIssue.Unreadable, blocked.detail))
    false
} catch (_: ReturnSpotUnavailable) {
    unreachable(SpotFact.Unresolved(SpotIssue.Unreadable, if (pending.player is PeanutsRecompPlayer)
        PEANUTS_SAVE_RECOVERY else "Make the original game file available to finish syncing this save."))
    false
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    false
}

private class ReturnSpotUnavailable : SaveNotPlaced()

/**
 * Reads the launch spots unless the player needs a fresh lookup. A persisted
 * filtered spot can only be read after restoring its filter.
 */
internal fun returnSpots(saves: PlayerSaves, pending: LibraryReturn): List<SaveSpot> {
    if (unsupportedRetroArchReturn(saves, pending)) return emptyList()
    val stored = pending.spots.map { spot ->
        if (!isDataBridge(spot.folderUri) && !spot.folderUri.startsWith("content://${SharedPaths.EXTERNAL_STORAGE_AUTHORITY}/") &&
            !pending.player.checksProviderSaveRoot) return@map spot
        val current = pending.player.saveDeclarations(pending.game).firstOrNull { it.slot == spot.slot }?.locationUri
        if (current != null && current != spot.folderUri &&
            saveLocation(pending.player, current) == saveLocation(pending.player, spot.folderUri)) spot.copy(folderUri = current)
        else spot
    }
    if (pending.player is DualScreenPlayer) {
        val original = stored.singleOrNull() ?: throw ReturnSpotUnavailable()
        val uri = pending.targetUri ?: throw ReturnSpotUnavailable()
        return try {
            listOf(saves.dsSpot(pending.player, uri, DsCheck.Return(original)))
        } catch (blocked: UnresolvedSaveNotPlaced) {
            throw HokkaidoNotPlaced(blocked.detail ?: throw ReturnSpotUnavailable())
        }
    }
    if (pending.player is M64PlusPlayer) {
        if (stored.isEmpty()) return emptyList()
        val target = LaunchTarget.ContentUri(pending.targetUri ?: throw ReturnSpotUnavailable())
        if (saves.spots(pending.player, pending.game, target) != stored) throw ReturnSpotUnavailable()
        return stored
    }
    if (pending.player is Swap2NativePlayer && stored.isNotEmpty() && !pending.player.supportsSaveSync(pending.game))
        throw HokkaidoNotPlaced(app.foldcade.language.HokkaidoCopy.unavailable)
    // Never attribute a newly selected VMU to an earlier session. Retry if the disc or settings are unavailable.
    if (pending.player is FlycastPlayer) {
        if (stored.isEmpty()) return emptyList()
        val target = LaunchTarget.ContentUri(pending.targetUri ?: throw ReturnSpotUnavailable())
        val fresh = saves.spots(pending.player, pending.game, target)
        if (fresh != stored) {
            val reason = saves.unresolvedSpot(pending.player, pending.game, target)
            throw HokkaidoNotPlaced(reason.detail ?: "Check the game file and VMU settings in Flycast.")
        }
        return stored
    }
    // Read only the bound, committed account. An interrupted swap or a lost grant must be retried.
    if (pending.player is PeanutsRecompPlayer) {
        if (stored.isEmpty()) return emptyList()
        val spot = stored.singleOrNull() ?: throw ReturnSpotUnavailable()
        // All-files access can be replaced by a picker grant while a return is pending.
        // Only change how we reach the original folder. A different folder has its own progress.
        val current = pending.player.saveDeclarations(pending.game).singleOrNull()?.locationUri
        val root = current?.takeIf { peanutsFolderKey(it) == peanutsFolderKey(spot.folderUri) } ?: spot.folderUri
        val fresh = saves.spotsForFileName(pending.player, pending.game, spot.fileName, root = root).singleOrNull()
        if (fresh == null || fresh.slot != spot.slot || fresh.folders != spot.folders) throw ReturnSpotUnavailable()
        return listOf(spot.copy(folderUri = root))
    }
    // Recheck the provider binding and any save settings that can change during play.
    val refreshProvider = pending.player.checksProviderSaveRoot
    val restoreFilters = stored.any { it.missingFilter }
    if (!refreshProvider && !restoreFilters && !pending.unprotectedSession && stored.none { it.search != null }) return stored
    val uri = pending.targetUri
    if (uri == null) {
        if (refreshProvider) return emptyList()
        if (restoreFilters) throw ReturnSpotUnavailable()
        return stored
    }
    val fresh = try {
        saves.spots(pending.player, pending.game, LaunchTarget.ContentUri(uri), forLaunch = false)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        if (restoreFilters && !refreshProvider) throw ReturnSpotUnavailable().apply { initCause(failure) }
        if (refreshProvider) throw failure
        return stored
    }
    // The game may have booted on its own ARMSX2 card. The shared card held at launch would read as this session's.
    val player = pending.player
    if (fresh.isEmpty() && player is ArmsX2Player && saves.armsX2CardNeedsSetup(player, pending.game, uri)) return emptyList()
    val safe = fresh.filter { spot -> spot.filter != null || stored.none { it.slot == spot.slot && it.requiresFilter } }
    // An unreadable provider spot follows the usual backup fence before a later placement.
    if (refreshProvider) return safe
    // Throwing keeps this return pending so an unreadable game file can be retried.
    if (restoreFilters) return stored.map { spot ->
        if (!spot.missingFilter) return@map spot
        val filter = safe.singleOrNull {
            it.slot == spot.slot && it.fileName == spot.fileName && it.folders == spot.folders && it.search == spot.search
        }?.filter ?: throw ReturnSpotUnavailable()
        // Restore the selection for the same game, keeping the folder used for this session.
        spot.copy(filter = filter)
    }
    return safe.ifEmpty { stored }
}

internal fun unsupportedRetroArchReturn(saves: PlayerSaves, pending: LibraryReturn): Boolean {
    val player = pending.player as? RetroArchPlayer ?: return false
    return player.unsupportedSaveFormat(pending.targetUri?.let(saves::romDisplayName).orEmpty()) != null
}

/** Synced sessions keep the original per-game key. A bypass may still need its own Backup or first-link read. */
internal val LibraryReturn.storeKey: String get() = returnKey(libraryId, game.remoteKey, bypassId)

internal fun bypassReturnPrefix(gameKey: String) = "$gameKey\u0000bypass:"

private fun returnKey(library: String, game: String, bypassId: String?): String {
    val key = "$library\u0000$game"
    return if (bypassId == null) key else bypassReturnPrefix(key) + bypassId
}

private fun storedReturnKey(text: String): String? = try {
    val json = JSONObject(text)
    returnKey(json.getString("library"), json.getString("key"), json.optString("bypassId").ifEmpty { null })
} catch (_: Exception) {
    null
}

/** The session start a stored return records, or null when it has none or cannot be read. */
internal fun storedSessionStart(stored: String): Long? = try {
    JSONObject(stored).let { if (it.isNull("sessionStartedAtMillis")) null else it.getLong("sessionStartedAtMillis") }
} catch (_: org.json.JSONException) {
    null
}

internal fun LibraryReturn.encode(): String = JSONObject().apply {
    put("library", libraryId)
    put("backend", game.backendId)
    put("key", game.remoteKey)
    put("platform", game.platformId)
    put("availability", game.availability.name)
    put("label", game.label)
    put("player", player.id)
    (player as? RetroArchPlayer)?.pinnedCore?.let { put("core", it) }
    targetUri?.let { put("target", it) }
    baseline?.let { put("baseline", it.toJson()) }
    put("unprotectedSession", unprotectedSession)
    bypassId?.let { put("bypassId", it) }
    put("preserveAsBackup", preserveAsBackup)
    put("startedByFoldcade", startedByFoldcade)
    put("sessionStartedAtMillis", sessionStartedAtMillis ?: JSONObject.NULL)
    put("sessionEndedAtMillis", sessionEndedAtMillis ?: JSONObject.NULL)
    edenSession?.let { put("edenSession", it.toJson()) }
    firstLink?.let { put("firstLink", JSONObject().put("incident", it.incidentId).put("origin", it.origin)) }
    put(
        "spots",
        JSONArray(
            spots.map { spot ->
                JSONObject().apply {
                    put("slot", spot.slot)
                    put("folder", spot.folderUri)
                    put("file", spot.fileName)
                    spot.m64Package?.let { put("m64Package", it) }
                    if (spot.emptyAtLaunch) put("emptyAtLaunch", true)
                    if (spot.requiresFilter || spot.filter != null) put("requiresFilter", true)
                    if (spot.folders.isNotEmpty()) {
                        put("parts", JSONArray(spot.folders.map { part ->
                            JSONObject().apply {
                                put("name", part.name)
                                put("path", part.path)
                            }
                        }))
                    }
                    spot.search?.let { search ->
                        put("search", JSONObject().apply {
                            put("parent", search.parent)
                            put("contains", search.nameContains)
                        })
                    }
                }
            },
        ),
    )
}.toString()

internal fun decodeLibraryReturn(text: String, player: (String) -> Player?): LibraryReturn? {
    val json = try {
        JSONObject(text)
    } catch (_: Exception) {
        return null
    }
    val resolved = player(json.optString("player")) ?: return null
    return try {
        val pinned = if (resolved is RetroArchPlayer) json.optString("core").takeIf { it.isNotBlank() }?.let(resolved::withCore) ?: resolved else resolved
        decodeLibraryReturn(json, pinned)
    } catch (_: Exception) {
        null
    }
}

private fun decodeLibraryReturn(json: JSONObject, player: Player): LibraryReturn {
    val spots = json.getJSONArray("spots")
    return LibraryReturn(
        libraryId = json.getString("library"),
        game = Game(
            backendId = json.getString("backend"),
            remoteKey = json.getString("key"),
            platformId = json.getString("platform"),
            availability = Availability.valueOf(json.getString("availability")),
            label = json.getString("label"),
        ),
        player = player,
        spots = (0 until spots.length()).map { index ->
            val spot = spots.getJSONObject(index)
            val parts = spot.optJSONArray("parts")
            val folders = (0 until (parts?.length() ?: 0)).map { part ->
                val folder = parts!!.getJSONObject(part)
                SaveFolderPart(folder.getString("name"), folder.getString("path"))
            }
            val search = spot.optJSONObject("search")?.let {
                SaveFolderSearch(it.getString("parent"), it.getString("contains"))
            }
            // Early records omitted the marker. These adapters already filtered their folder spots.
            val requiresFilter = spot.optBoolean("requiresFilter") || when (player) {
                is ExPlusPlayer, is DolphinPlayer -> folders.isNotEmpty()
                is PpssppPlayer -> search != null
                else -> false
            }
            SaveSpot(spot.getString("slot"), spot.getString("folder"), spot.getString("file"), folders, search,
                requiresFilter = requiresFilter, m64Package = spot.optString("m64Package").takeIf { it.isNotEmpty() },
                emptyAtLaunch = spot.optBoolean("emptyAtLaunch"))
        },
        targetUri = json.optString("target", "").takeIf { it.isNotEmpty() },
        baseline = json.optJSONObject("baseline")?.let { runCatching { snapshotFromJson(it) }.getOrNull() },
        unprotectedSession = json.optBoolean("unprotectedSession"),
        // Older bypasses were written under the ordinary per-game key.
        bypassId = json.optString("bypassId").ifEmpty { null },
        // Old opt-outs conservatively preserve, since they did not persist the launch's incident decision.
        preserveAsBackup = json.optBoolean("preserveAsBackup", json.optBoolean("unprotectedSession")),
        startedByFoldcade = json.optBoolean("startedByFoldcade", false),
        sessionStartedAtMillis = json.nullableLong("sessionStartedAtMillis"),
        sessionEndedAtMillis = json.nullableLong("sessionEndedAtMillis"),
        edenSession = json.optJSONObject("edenSession")?.let(::edenSessionFromJson),
        firstLink = json.optJSONObject("firstLink")?.let { FirstLinkSession(it.getString("incident"), it.getString("origin")) },
    )
}


class PrimaryHomeActivity : FoldcadeHomeActivity() {
    override val launchesCompanion: Boolean = true
}

class CompanionHomeActivity : FoldcadeHomeActivity() {
    override val launchesCompanion: Boolean = false
}

internal fun inputDeviceKey(activity: Activity): String {
    val descriptors = InputDevice.getDeviceIds().asIterable().mapNotNull { id ->
        val device = InputDevice.getDevice(id) ?: return@mapNotNull null
        val pad = device.sources and (
            InputDevice.SOURCE_GAMEPAD or
                InputDevice.SOURCE_JOYSTICK or
                InputDevice.SOURCE_DPAD
            )
        if (pad == 0) return@mapNotNull null
        device.descriptor.takeIf { it.isNotBlank() }
    }.sorted()
    return if (descriptors.isEmpty()) "builtin" else descriptors.joinToString(",")
}

private fun readSystemOrGlobal(resolver: android.content.ContentResolver, key: String): String? =
    try {
        Settings.System.getString(resolver, key)?.takeIf { it.isNotBlank() }
            ?: Settings.Global.getString(resolver, key)
    } catch (_: SecurityException) {
        null
    }

internal fun Activity.hideSystemBars() {
    window.insetsController?.apply {
        hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
        systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}

/** SharedFile.path launches the emulator; its uri remains the host's readable game handle. */
internal fun LaunchTarget.saveReadUri(): String? = when (this) {
    is LaunchTarget.ContentUri -> uri
    is LaunchTarget.SharedFile -> uri
    else -> null
}

internal fun emulatorStoreIntent(url: String): Intent? =
    marketLink(url)?.let { Intent(Intent.ACTION_VIEW, Uri.parse(it)) }
