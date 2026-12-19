package app.foldcade

import android.content.Intent
import app.foldcade.api.plugin.LaunchFlag
import app.foldcade.api.plugin.Player
import app.foldcade.plugins.emulators.M64PlusPlayer

/**
 * A game Foldcade started that may still be open in its player. The Home button
 * ends the play session, but the player keeps the game where it was. A on the
 * tile then brings that task back ([RESUME_FLAGS]), rather than a second start
 * that opens another copy of the player, or makes it load the game again.
 */
internal data class RunningGame(
    val tileId: String,
    val title: String,
    val platformId: String?,
    val packageName: String,
    /** The player's activity the game's start named. Some players hand the game on to another one. */
    val activity: String?,
    val panel: Panel,
    val occupiesBoth: Boolean,
    /** Wall time of the start. */
    val startedAtMillis: Long,
    /** What to read back when the game returns again, for a library game. */
    val saves: LibraryReturn?,
    /**
     * The game's own start, for a player that takes it again as a resume
     * ([app.foldcade.api.plugin.LaunchFlag.SameStartResumes]), with [resumeStartFlags].
     * Null resumes through the player's launcher.
     */
    val resumeStart: Intent? = null,
    /** Apps opened beside this run, in launch order. These associations live only in memory. */
    val companions: List<GameCompanion> = emptyList(),
    /** Explicitly tested across displays, independently of ordinary same-start resume. */
    val movesBetweenScreens: Boolean = false,
    /** The started player's folder, even if the platform's chosen player changes later. */
    val saveFolderKey: String? = null,
    val player: app.foldcade.api.plugin.Player? = null,
    /** The game switches and quits through the player's own start protocol. */
    val replacesInPlayer: Boolean = false,
    /** Set only after Android confirmed the grant was attached to this start. */
    val activityGrant: GameActivityGrant? = null,
    val recompGuidance: app.foldcade.plugins.recomp.RecompGuidance? = null,
    /** A game whose launcher cannot resume it can still be closed with the device plugin. */
    val canResume: Boolean = true,
    /** The game file the player was given, as a content or shared-file URI, when it was one. */
    val gameUri: String? = null,
)

/** Only a known emulator package can use the device plugin for Close. */
internal fun app.foldcade.api.plugin.Player.emulatesIn(packageName: String): Boolean =
    needsLocalFile && packageName in packageNames && canClearPlayerTask(packageName, this) &&
        (this !is app.foldcade.plugins.recomp.RecompPlayer || this is app.foldcade.plugins.recomp.PeanutsRecompPlayer)

internal fun RunningGame.deviceClosable(): Boolean = player?.emulatesIn(packageName) == true

internal enum class ClosePolicy { ClearTask, WaitForWriter, Dolphin, CheckVmu, StopProcess }

/**
 * A launcher task clear lets Android deliver onDestroy. A menu may keep the process alive
 * (observed on DuckStation), so a live PID after a timeout is never a reason to kill it.
 * Paused emulation stops the card timers in DuckStation and ARMSX2. Azahar and Eden can
 * hold buffered files until shutdown. EX flushes on background. Default to normal teardown.
 * https://github.com/stenzek/duckstation/blob/4e65f1d5d0a66c3708d8f732c720891be109061a/src/core/memory_card.cpp#L509-L517
 * https://github.com/ARMSX2/ARMSX2/blob/cac1c8fa6393fd60d6086fde5d243c8cafc7fac2/pcsx2/SIO/Memcard/MemoryCardFolder.cpp#L1123-L1135
 * https://github.com/azahar-emu/azahar/blob/6d60f10b92ba2988eb34b0053fca799b21f7f748/src/core/file_sys/disk_archive.cpp#L30-L40
 * https://github.com/eden-emulator/mirror/blob/66dd75087d4d148507c84179130379a35e0884e7/src/core/file_sys/fsa/fs_i_file.h#L143-L146
 * https://github.com/Rakashazi/emu-ex-plus-alpha/blob/1c12fac5ce49badaadff2e2f210dcc30b89f4943/EmuFramework/src/EmuApp.cc#L318-L323
 */
internal fun Player.closePolicy(): ClosePolicy = when (this) {
    // VMU blocks can stay in stdio until unload. A quiet file proves nothing.
    // https://github.com/flyinghead/flycast/blob/3ca60892cc2d852cec41a49f9398ec0cf22ed15b/core/hw/maple/maple_devs.cpp#L692-L710
    is app.foldcade.plugins.emulators.FlycastPlayer -> ClosePolicy.CheckVmu
    // Background threads flush GC folder cards after 1 s and DS SRAM after 2 s, even paused.
    // https://github.com/dolphin-emu/dolphin/blob/a33da0457293a4eafff6f7f2aabd86c739f4b58c/Source/Core/Core/HW/GCMemcard/GCMemcardDirectory.cpp#L261-L287
    // https://github.com/rafaelvcaetano/melonDS-android/blob/909647ba95ce903797e0112fedae570732bfd9cc/app/src/main/cpp/SaveManager.cpp#L145-L161
    is app.foldcade.plugins.dolphin.DolphinLaunchPlayer -> ClosePolicy.Dolphin
    is app.foldcade.plugins.melonds.MelonDsPlayer -> ClosePolicy.WaitForWriter
    // PPSSPP issues write() during the guest write. No deferred card buffer.
    // https://github.com/hrydgard/ppsspp/blob/3bc60270eae3069f13dfbfdb7292a7e1375de6f6/Core/Dialog/SavedataParam.cpp
    is app.foldcade.plugins.ppsspp.PpssppPlayer -> ClosePolicy.StopProcess
    else -> ClosePolicy.ClearTask
}

internal fun LibraryReturn.hasGameCubeFolderCard(readBack: List<SaveSpot> = spots): Boolean {
    val card = spots.singleOrNull() ?: return false
    val current = readBack.singleOrNull() ?: return false
    // Resolving the disc again can create a fresh filter object for the same folder.
    return current.filter != null && current.copy(filter = card.filter) == card &&
        player is app.foldcade.plugins.dolphin.DolphinPlayer && card.slot == app.foldcade.plugins.dolphin.DolphinPlayer.SLOT && card.requiresFilter && card.folders.isNotEmpty()
}

// CLEAR_TASK opens the launcher, which can keep both the process and the disc alive.
// Wii NAND writes use fwrite until close. Give shutdown time to close those files and
// raw or unresolved cards before falling back to a stop. This is a grace period, not
// proof of a flush. A resolved GCI folder has a separate writer we can actually check.
// https://github.com/dolphin-emu/dolphin/blob/a33da0457293a4eafff6f7f2aabd86c739f4b58c/Source/Core/Core/IOS/FS/HostBackend/File.cpp#L110-L164
// https://github.com/dolphin-emu/dolphin/blob/a33da0457293a4eafff6f7f2aabd86c739f4b58c/Source/Core/Common/IOFile.h#L70-L95
// https://github.com/dolphin-emu/dolphin/blob/a33da0457293a4eafff6f7f2aabd86c739f4b58c/Source/Core/Core/HW/GCMemcard/GCMemcardDirectory.cpp#L261-L287
internal suspend fun dolphinShutdownWindow(
    folderCard: Boolean,
    pause: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
    awaitQuiet: suspend () -> Boolean,
): Boolean {
    if (folderCard) return awaitQuiet()
    pause(5_000L)
    return true
}

internal enum class ReturnSettlement { BestEffort, QuietCard, BusyCard }

internal fun returnSettlement(strict: Boolean, settled: Boolean): ReturnSettlement =
    when {
        !strict -> ReturnSettlement.BestEffort
        settled -> ReturnSettlement.QuietCard
        else -> ReturnSettlement.BusyCard
    }

internal suspend fun dolphinReady(running: Boolean?, shutdownComplete: Boolean, stop: suspend () -> Boolean): Boolean =
    running == false || (running == true && shutdownComplete && stop())

internal const val BACKGROUND_WRITE_MS = 3_000L

internal fun ClosePolicy?.readBackQuietMillis(): Long =
    if (this == null || this == ClosePolicy.StopProcess) RETURN_SETTLE_POLL_MS else BACKGROUND_WRITE_MS

/** Once Android cleared the game, the optional Dolphin stop only gates relaunch. */
internal enum class CloseResult(val readBack: Boolean, val canRestart: Boolean) {
    Failed(false, false),
    Cancelled(false, false),
    Explained(false, false),
    Closed(true, true),
    RestartBlocked(true, false),
    Superseded(true, false),
}

internal fun RunningGame.canStillClose(current: RunningGame, paused: Boolean, clearable: Boolean): Boolean =
    !replacedBy(current) && paused && clearable

internal fun RunningGame.companionsToClose(current: RunningGame, latest: RunningGame?): List<GameCompanion> =
    companions.filter { it in (latest ?: current).companions }

internal fun RunningGame.replacedBy(latest: RunningGame?): Boolean =
    latest != null && (latest.startedAtMillis != startedAtMillis || latest.tileId != tileId)

internal data class GameCompanion(val packageName: String, val title: String, val panel: Panel)

/** One game per player package: a player holds one game, so a new start there replaces the last. */
internal class RunningGames {
    private val byPackage = LinkedHashMap<String, RunningGame>()

    /**
     * Players that may hold a game no tile can bring back: one an earlier Foldcade
     * process started, or one in a player whose front door is where its games run
     * ([noteHolding]). No tile reads Paused for them, but a start there still
     * replaces the task instead of opening a second one beside it.
     */
    private val holdingOnly = LinkedHashSet<String>()
    private val holdingActivities = mutableMapOf<String, HoldingActivity>()

    private data class HoldingActivity(val grant: GameActivityGrant, var revokedAt: Long? = null)

    /** Close keeps a replacement guard, but its player may later be opened as an app beside another game. */
    private val closedPlayers = LinkedHashSet<String>()

    /** Called with every tile id still running, after each change. */
    var onChange: (Set<String>) -> Unit = {}

    /** Called with every player that may still hold a game, after each change, to keep across restarts. */
    var onPlayersChange: (Set<String>) -> Unit = {}

    /** Players a previous process noted, read back once at start. */
    fun restore(players: Set<String>, closed: Set<String> = emptySet()) {
        holdingOnly += players - byPackage.keys
        closedPlayers += closed.intersect(holdingOnly)
    }

    fun note(game: RunningGame) {
        dropCompanion(game.packageName)
        closedPlayers -= game.packageName
        holdingOnly -= game.packageName
        holdingActivities.remove(game.packageName)
        byPackage[game.packageName] = game
        changed()
    }

    /** Keep the replacement guard without a Paused tile. [closed] lets its app be a companion after Close. */
    fun noteHolding(packageName: String, closed: Boolean = false, activityGrant: GameActivityGrant? = null) {
        dropCompanion(packageName)
        byPackage.remove(packageName)
        holdingOnly += packageName
        if (activityGrant != null && !closed) holdingActivities[packageName] = HoldingActivity(activityGrant)
        else holdingActivities.remove(packageName)
        if (closed) closedPlayers += packageName else closedPlayers -= packageName
        changed()
    }

    /**
     * The game on tile [tileId]. [tileOf] names the tile an id plays under now: a game
     * noted under its own id may since have been folded into a tile it shares with
     * another library's copy, and it is still the same game.
     */
    fun forTile(tileId: String, tileOf: (String) -> String = { it }): RunningGame? {
        val tile = tileOf(tileId)
        return byPackage.values.firstOrNull { it.tileId == tileId || tileOf(it.tileId) == tile }
    }

    fun tiles(): Set<String> = byPackage.values.map { it.tileId }.toSet()

    fun forPackage(packageName: String?): RunningGame? = packageName?.let { byPackage[it] }

    /** Every run now, by player, to put one back after a start Android likely aborted ([guardBackgroundStart]). */
    fun snapshot(): Map<String, RunningGame> = byPackage.toMap()

    /**
     * A start sent while no Foldcade screen was visible, which Android likely aborted ([startSentFromBackground]).
     * A player with no run yet keeps only the replacement guard. One that held a resumable run before the start
     * ([before]) keeps that run: the game it held is still open there, and dropping it would let the next start
     * replace that task. The start itself may already have let go of it as a replaced game.
     */
    fun guardBackgroundStart(packageName: String, before: RunningGame?) {
        if (before != null) note(before) else noteHolding(packageName, closed = true)
    }

    /** An answer for an earlier start cannot retire its replacement. */
    fun confirmExit(checked: RunningGame, running: Boolean?): Boolean {
        val current = byPackage[checked.packageName] ?: return false
        if (running != false || current.startedAtMillis != checked.startedAtMillis || current.tileId != checked.tileId) return false
        forget(checked.packageName)
        return true
    }

    fun packages(): Set<String> = byPackage.keys.toSet()

    /**
     * Players that may hold a game an update would kill. A player the player closed in this process holds
     * nothing, so its update need not wait for the next game to end; one restored from an earlier process still may.
     */
    fun holdingPackages(): Set<String> = byPackage.keys + (holdingOnly - closedPlayers)

    /** A finished task can keep its replacement guard after Storage is safe. Active displays always win. */
    fun storageHoldingPackages(active: Set<String> = emptySet(), released: (String) -> Boolean): Set<String> {
        for (name in active) holdingActivities[name]?.revokedAt = null
        return active + byPackage.keys + (holdingOnly - closedPlayers).filterNot { it !in active && released(it) }
    }

    fun hasStorageActivityHolds(): Boolean = holdingActivities.isNotEmpty()

    /** Android revokes the confirmed grant when the owning activity leaves its task. Allow its writes to settle. */
    fun storageActivityClosed(packageName: String, now: Long, held: (GameActivityGrant) -> Boolean?, recheck: (Long) -> Unit): Boolean {
        val activity = holdingActivities[packageName] ?: return false
        if (held(activity.grant) != false) {
            activity.revokedAt = null
            return false
        }
        val revokedAt = activity.revokedAt ?: now.also { activity.revokedAt = it }
        val remaining = CLOSE_SETTLE_MS - (now - revokedAt)
        if (remaining > 0) recheck(remaining)
        return remaining <= 0
    }

    fun closedPackages(): Set<String> = closedPlayers.toSet()

    /** True when [packageName] may still hold a game Foldcade started, in this process or an earlier one. */
    fun mayHold(packageName: String?): Boolean = packageName != null && (packageName in byPackage || packageName in holdingOnly)

    fun forget(packageName: String) {
        closedPlayers -= packageName
        holdingActivities.remove(packageName)
        val known = byPackage.remove(packageName) != null
        if (holdingOnly.remove(packageName) || known) changed()
    }

    /** An app that returned to Home by itself no longer closes with its former game. */
    fun forgetCompanion(packageName: String) {
        if (byPackage.values.any { game -> game.companions.any { it.packageName == packageName } }) {
            dropCompanion(packageName)
            changed()
        }
    }

    private fun changed() {
        onChange(byPackage.values.map { it.tileId }.toSet())
        onPlayersChange(byPackage.keys + holdingOnly)
    }

    /** Opening an app alone releases any earlier association; another library game is never a companion. */
    fun noteApp(app: GameCompanion, besidePlayer: String?, ownPackages: Set<String>) {
        dropCompanion(app.packageName)
        val game = besidePlayer?.let(byPackage::get)
        if (game != null && !game.occupiesBoth && game.panel != app.panel &&
            ownPackages.none { app.packageName == it || app.packageName.startsWith("$it.") } &&
            (!mayHold(app.packageName) || app.packageName in closedPlayers)) {
            byPackage[game.packageName] = game.copy(companions = game.companions + app)
        }
        changed()
    }

    private fun dropCompanion(packageName: String) {
        byPackage.replaceAll { _, game -> game.copy(companions = game.companions.filterNot { it.packageName == packageName }) }
    }
}

/**
 * When Foldcade is Android Home, an unprompted return on the launch display means
 * the player closed. Outside the Home role, reopening Foldcade can cover a live
 * game without a Home recall, so keep tracking it for resume. A player with
 * its own switch/quit protocol also closes on a direct return to non-default
 * Home, while a new intent to reopen Foldcade keeps the run. So does a player that
 * came back by itself within [QUICK_EXIT_MS] of the game's start ([quitRightAfterStart]),
 * Home or not: it refused the game, as one missing its keys or BIOS does, and holds nothing.
 * A confirmed activity grant gives a separate signal for when the activity ends.
 */
internal fun forgetsRunOnReturn(
    returned: Boolean,
    homeRecalledOnThisDisplay: Boolean,
    holdsHomeRole: Boolean,
    replacesInPlayer: Boolean = false,
    reopenedFromIntent: Boolean = false,
    hasActivityGrant: Boolean = false,
    quitRightAfterStart: Boolean = false,
): Boolean = !hasActivityGrant && returned && !homeRecalledOnThisDisplay && !reopenedFromIntent &&
    (holdsHomeRole || replacesInPlayer || quitRightAfterStart)

/**
 * True when Home came back within [QUICK_EXIT_MS] of the run's first start. Resumes keep that
 * first start, so a game played a while and then resumed never counts. A clock that moved back
 * between the two reads isn't a quick exit.
 */
internal fun quitRightAfterStart(startedAtMillis: Long, returnedAtMillis: Long): Boolean =
    returnedAtMillis - startedAtMillis in 0 until QUICK_EXIT_MS

/**
 * How soon after a start a player's own return to Home means it never ran the game. A player
 * that refuses a game may say why in its own dialog first, as Hokkaido does for an encrypted ROM
 * without keys, so this leaves time to read and dismiss it. The cost is outside the Home role:
 * going back to Foldcade through Recents this soon after a start also drops that game's Resume.
 * The replacement guard stays, so the next start replaces the task, and at most this much play is lost.
 */
internal const val QUICK_EXIT_MS = 60_000L

/**
 * True when a start is sent while none of Foldcade's screens is visible ([foldcadeVisible]: any of its
 * activities at least started, Home or not), outside the Home role. Android then aborts it as a background
 * activity start and doesn't tell the caller, as after A and then a quick Home press while the launch was
 * still being prepared. Such a start is kept only as a replacement guard, not for Resume: if it did get
 * through, the next start replaces the task. Any visible window of Foldcade's lets the start through, so a
 * page over Home, such as What's new or Themes, keeps its Resume. So does the Home app, which Android lets
 * start activities from the background. Read just before the start: the game arriving stops Foldcade soon after.
 */
internal fun startSentFromBackground(foldcadeVisible: Boolean, holdsHomeRole: Boolean): Boolean =
    !holdsHomeRole && !foldcadeVisible

/** How many of Foldcade's activities are started now, Home or any other page: whether it has a visible window. */
internal class VisibleActivities {
    private var started = 0

    val any: Boolean get() = started > 0

    fun started() {
        started++
    }

    /** A stop without a matching start, as for an activity created before this count began, never goes below none. */
    fun stopped() {
        started = (started - 1).coerceAtLeast(0)
    }
}

/**
 * True when the player's front door ([frontDoor], its launcher activity) can bring
 * back a game started in [started]. When they are the same activity, the launcher
 * intent is that activity again with another intent, which Android stacks as a
 * second copy over the game rather than bringing the game's task back. A player
 * with an explicitly reusable game start does not need its launcher to resume.
 */
internal fun resumable(frontDoor: String?, started: String?, flags: Set<LaunchFlag> = emptySet()): Boolean =
    LaunchFlag.SameStartResumes in flags || LaunchFlag.MovesBetweenScreens in flags ||
        (frontDoor != null && frontDoor != started)

/**
 * What a resume brought to the front, from the player's activities that resumed
 * since it was sent, oldest first. A task still there comes back without the
 * player's [frontDoor] (its launcher activity), so the front door coming forward
 * suggests that the player opened its menu. A live game may still be in another
 * task. The observation only informs the warning. It also covers a handoff to the
 * player's own menu at once, as aPS3e's QuickStartActivity opens its
 * MainActivity, unless the activity the game started in ([started]) came last:
 * the player opened the game again itself. Any other activity is the game,
 * whichever one the player runs it in. A front door that is also where the
 * game's start went can't tell the two apart, so it never says gone. Nothing
 * seen yet is not known.
 */
internal fun resumeFound(resumed: List<String>, frontDoor: String?, started: String?): Boolean? {
    val last = resumed.lastOrNull() ?: return null
    return frontDoor == null || frontDoor == started || frontDoor !in resumed || last == started
}

/** How long after a resume to look at what came to the front. */
internal const val RESUME_CHECK_MS = 1_500L

/**
 * The flags on the player's own launcher intent that bring its open task back
 * the way a launcher does. Sending the game's start again would not: a player
 * whose game activity is single-top, as Azahar's is, takes it as a new game
 * and loads it over the one in progress. With these flags Android finds the
 * player's task, brings it to the front and drops the start, because the
 * launcher activity is not the task's root.
 */
internal const val RESUME_FLAGS: Int = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED

/**
 * The flags for a game's own start sent again as a resume
 * ([app.foldcade.api.plugin.LaunchFlag.SameStartResumes]): the start's own, without
 * the ones that would clear the game's task or open another beside it.
 */
internal fun resumeStartFlags(flags: Int, launchFlags: Set<LaunchFlag> = emptySet()): Int =
    (flags and (Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_MULTIPLE_TASK).inv()) or
        Intent.FLAG_ACTIVITY_NEW_TASK or (if (LaunchFlag.MovesBetweenScreens in launchFlags) Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED else 0)

/**
 * The flags for a start in a player that still holds another game, or the same
 * one started over. Clearing its task closes that game, so the player starts
 * this one alone instead of in a second task beside it.
 */
internal fun replaceFlags(flags: Int): Int =
    (flags and Intent.FLAG_ACTIVITY_MULTIPLE_TASK.inv()) or Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK

/** Clear the player's task behind Home, without opening a second task beside it. */
internal const val CLOSE_FLAGS: Int = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or
    Intent.FLAG_ACTIVITY_NO_ANIMATION

/**
 * RetroArch must quit through its own run loop. Clearing its NativeActivity can
 * deadlock android_app_free: it joins that loop while holding the app mutex.
 * This also applies when RetroArch was opened as a companion app, not a player.
 * https://github.com/libretro/RetroArch/blob/69a4f0ea1e8aaf442ae4858f2e7f2b31a1776576/frontend/drivers/platform_unix.c#L265
 */
internal fun canClearPlayerTask(packageName: String, player: Player? = null): Boolean {
    if (packageName in app.foldcade.plugins.retroarch.PACKAGES) return false
    // External M64Plus exports private saves only on normal shutdown. Keep launch-only
    // behavior without a compatible plugin, but require verified internal storage once linked.
    if (player is M64PlusPlayer && player.offered) {
        val location = player.location ?: return false
        return location.pkg == packageName && isAppDataBridge(location.uri)
    }
    return true
}

/** A shutdown may finish writes after its activities leave the task history. */
internal const val CLOSE_SETTLE_MS = 1_500L

/** Moving never displaces an app on the other panel. */
internal fun RunningGame.moveTarget(session: Session, saveAwaitsLoad: Boolean): Panel? =
    panel.flip().takeIf { movesBetweenScreens && !saveAwaitsLoad && !occupiesBoth && session.externalOn(it) == null }

/** The Thor panels change width and aspect ratio; unhandled changes would recreate the game activity. */
internal fun handlesPanelSizeChange(configChanges: Int): Boolean {
    val needed = android.content.pm.ActivityInfo.CONFIG_SCREEN_SIZE or android.content.pm.ActivityInfo.CONFIG_SCREEN_LAYOUT
    return configChanges and needed == needed
}

/** How often an ordinary return looks at the player's save files again while they may still be written. */
internal const val RETURN_SETTLE_POLL_MS = 500L

/** A player that keeps writing longer than this is read anyway. A later return or launch hands over the rest. */
internal const val RETURN_SETTLE_CAP_MS = 8_000L

/** How long a return waits for a player that has just closed to exit before reading its save anyway. */
internal const val RETURN_EXIT_CAP_MS = 5_000L

/**
 * Waits while [running] says the returning player is still up. GBA DS's Close finishes its activity
 * and Home resumes about half a second before its process exits; a read in between finds it open and
 * would report a save that isn't syncing. Only an explicit true waits: false, or an unknown answer, is
 * left to the read to judge. Returns false when the player was still running at [RETURN_EXIT_CAP_MS].
 */
internal suspend fun awaitReturnPlayerExit(
    running: suspend () -> Boolean?,
    pause: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
    elapsed: () -> Long = android.os.SystemClock::elapsedRealtime,
): Boolean {
    val started = elapsed()
    while (running() == true) {
        if (elapsed() - started >= RETURN_EXIT_CAP_MS) return false
        pause(RETURN_EXIT_POLL_MS)
    }
    return true
}

private const val RETURN_EXIT_POLL_MS = 250L

/**
 * Only the read right after a GBA DS or RetroDS session ends waits for it to exit. Every other read holds
 * the save flow: a player left open would hold up each retry and other games' launches, so they check once.
 * PokeDaisy keeps a cached process after Close game, so its return asks Foldcade Thor to stop it instead.
 */
internal fun waitsForPlayerExit(player: app.foldcade.api.plugin.Player, freshReturn: Boolean): Boolean =
    freshReturn && player is app.foldcade.plugins.gbads.DualScreenPlayer && player !is app.foldcade.plugins.gbads.PokeDaisyPlayer

/**
 * Waits until a returning player's saves have stopped changing. Some players (EX Plus emulators
 * such as GBC.emu) flush their battery save from onStop, after Home is already back, so a read
 * at resume can catch the bytes from before the flush. The wait is at least [CLOSE_SETTLE_MS]
 * after [endedAtMillis], the same allowance Close gives, and then lasts until readings of
 * [fingerprint] taken [RETURN_SETTLE_POLL_MS] apart agree for [quietMillis], or [RETURN_SETTLE_CAP_MS] passes. A null reading
 * (unreadable) never agrees.
 * Returns true when the saves settled, false when the cap was reached or [stopped] said to give up.
 */
internal suspend fun awaitReturnSavesSettled(
    endedAtMillis: Long,
    fingerprint: () -> String?,
    now: () -> Long = System::currentTimeMillis,
    pause: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
    elapsed: () -> Long = android.os.SystemClock::elapsedRealtime,
    quietMillis: Long = RETURN_SETTLE_POLL_MS,
    stopped: () -> Boolean = { false },
): Boolean {
    // Only the session's end is wall-clock time. The opening delay is clamped to the Close allowance, so a clock
    // change can shorten or skip it but never stretch it, and the cap runs on the monotonic clock.
    val first = (endedAtMillis + CLOSE_SETTLE_MS - now()).coerceIn(0L, CLOSE_SETTLE_MS)
    val started = elapsed()
    if (first > 0) pause(first)
    if (stopped()) return false
    var last = fingerprint()
    var quietSince = elapsed()
    while (elapsed() - started < RETURN_SETTLE_CAP_MS) {
        pause(RETURN_SETTLE_POLL_MS)
        if (stopped()) return false
        val next = fingerprint()
        // An unreadable reading (null) never matches, not even another one.
        if (next == null || next != last) quietSince = elapsed()
        else if (elapsed() - quietSince >= quietMillis) return true
        last = next
    }
    return false
}

/**
 * The read-back that a return to Home starts, while it can still be called off. It waits for the player's saves to
 * settle before reading, which can take seconds and holds the save flow. A Resume of the same session during that
 * wait calls it off: nothing has been read, its durable record stays, and the resumed run continues the same
 * session, so the next return reads everything both parts wrote. Once [beginReading] has passed it runs to the end.
 */
internal class ReturnReadBack(val storeKey: String, val sessionStartedAtMillis: Long?) {
    /** Presses that asked it to stop and haven't finished. A second press replaces the first, so each counts. */
    private var claims = 0
    private var reading = false
    private var stopped = false

    /** Asks it to stop before reading, or claims it if it already stopped. False once it has begun reading. */
    fun callOff(): Boolean = synchronized(this) {
        if (reading) false else { claims++; true }
    }

    /**
     * The press that called it off did not bring the game back. True when it was the last such press and the
     * read-back had already stopped, so it must run again.
     */
    fun withdraw(): Boolean = synchronized(this) {
        if (claims > 0) claims--
        stopped && claims == 0
    }

    /** Whether it stopped without reading because a Resume called it off. */
    val calledOff: Boolean get() = synchronized(this) { stopped }

    /** Whether a call-off is waiting, so a settle wait can end early. */
    val wanted: Boolean get() = synchronized(this) { claims > 0 }

    /** Stops it if a call-off is waiting. Once stopped it stays stopped, even if that press withdraws. */
    fun stopIfWanted(): Boolean = synchronized(this) {
        if (claims > 0) stopped = true
        stopped
    }

    /** The read-back's check before it does anything. False: stop here and keep the durable record. */
    fun mayStart(): Boolean = !stopIfWanted()

    /** The read-back's last check before it reads any save. After true, [callOff] has no effect. */
    fun beginReading(): Boolean = synchronized(this) {
        if (claims > 0 || stopped) { stopped = true; false } else { reading = true; true }
    }

    /**
     * A settle pause that ends early once a call-off is waiting. It ends only through the latch, so a press that
     * withdraws after that finds it stopped and starts a full read again, never a wait with its pause cut short.
     */
    suspend fun pause(millis: Long) {
        var left = millis
        while (left > 0 && !stopIfWanted()) {
            val step = minOf(left, CALL_OFF_POLL_MS)
            kotlinx.coroutines.delay(step)
            left -= step
        }
    }

    private companion object {
        const val CALL_OFF_POLL_MS = 100L
    }
}

/**
 * A read-back leaving the save flow. One a Resume called off stays listed until the next return replaces it, so a
 * second press of the same session (a double tap) still finds it and continues that session rather than starting one.
 */
internal fun releaseReturnReadBack(readBacks: MutableMap<String, ReturnReadBack>, key: String, readBack: ReturnReadBack) {
    if (!readBack.calledOff) readBacks.remove(key, readBack)
}
