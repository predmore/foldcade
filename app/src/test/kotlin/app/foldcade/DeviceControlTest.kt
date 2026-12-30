package app.foldcade

import app.foldcade.language.FanTier
import app.foldcade.language.HostScreen
import app.foldcade.language.ScreenLayout
import app.foldcade.language.wantedScreens
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The reconciler against a fake plugin, through the races reviews reproduced: a stuck call, a
 * cancelled start, a release behind a call in flight, a stale refresh, a game starting during a
 * fan choice, and a late publication. Every check waits for the worker to settle ([DeviceControl.awaitIdle]),
 * never for wall-clock time, except to hold a call open.
 */
class DeviceControlTest {
    @Test fun gameNativeRequiresItsOwnCapability() = runBlocking {
        val device = control().also { it.started() }
        assertTrue(device.gameNativeGames()?.isEmpty() == true)
        assertFalse("library.gamenative:" in plugin.calls)
        plugin.capabilities = arrayOf("library.gamenative")
        onMain { device.refresh() }
        withTimeout(10_000) { device.awaitIdle() }
        assertEquals("EPIC_7", device.gameNativeGames()?.single()?.remoteKey)
        assertEquals(1, plugin.calls.count { it == "library.gamenative:" })
        plugin.refusals["library.gamenative:"] = 1
        assertNull(device.gameNativeGames())
        plugin.throws["library.gamenative:"] = 1
        assertNull(device.gameNativeGames())
    }

    @Test fun slowLibraryDoesNotBlockHomeDeviceRead() = runBlocking {
        plugin.capabilities = arrayOf("library.gamenative")
        val device = control()
        assertNull(device.gameNativeGames())
        device.started()
        plugin.blocking = "library.gamenative"
        val read = async(Dispatchers.IO) { device.gameNativeGames() }
        try {
            assertTrue(plugin.entered.await(5, TimeUnit.SECONDS))
            onMain { device.onHomeResumed() }
            withTimeout(5_000) { device.awaitIdle() }
            assertFalse(read.isCompleted)
        } finally {
            plugin.unblock.countDown()
        }
        assertEquals("EPIC_7", read.await()?.single()?.remoteKey)
    }

    private class Plugin : DeviceTransport {
        @Volatile var appReply: Map<String, Any?>? = mapOf("ok" to true, "running" to false)
        @Volatile var installExtras: Map<String, Any?>? = null
        @Volatile var grantedPackage: String? = null
        @Volatile var screens = "top"
        @Volatile var bottom = 0.5f
        @Volatile var game: String? = null
        @Volatile var blocking: String? = null
        @Volatile var fixes = emptyArray<String>()
        @Volatile var capabilities = arrayOf("fan", "gameFan", "screens", "brightness")

        /** Calls to refuse (ok false) or throw on, a number of times each. */
        val refusals = java.util.concurrent.ConcurrentHashMap<String, Int>()
        val throws = java.util.concurrent.ConcurrentHashMap<String, Int>()
        val entered = CountDownLatch(1)
        val unblock = CountDownLatch(1)
        val calls = CopyOnWriteArrayList<String>()
        val returned = AtomicInteger()

        override fun call(authority: String, method: String, arg: String?, extras: Map<String, Any?>): Map<String, Any?>? {
            calls += "$method:${arg ?: extras["fan"] ?: ""}"
            if (method == blocking) {
                blocking = null
                entered.countDown()
                check(unblock.await(10, TimeUnit.SECONDS))
            }
            val key = "$method:${arg ?: ""}"
            if ((throws[key] ?: 0) > 0) {
                throws.merge(key, -1, Int::plus)
                throw IllegalStateException("plugin crashed")
            }
            if ((refusals[key] ?: 0) > 0) {
                refusals.merge(key, -1, Int::plus)
                return mapOf("ok" to false, "error" to "failed")
            }
            when (method) {
                "screens.set" -> screens = arg!!
                "game.begin" -> game = extras["fan"] as String
                "game.end", "fan.set" -> game = null
            }
            returned.incrementAndGet()
            if (method == "library.gamenative") return mapOf("ok" to true, "sources" to arrayOf("EPIC"),
                "ids" to intArrayOf(7), "titles" to arrayOf("Game"))
            if (method.startsWith("settings.")) {
                val applied = method == "settings.apply"
                return mapOf("ok" to true, "state" to if (applied) "right" else "wrong",
                    "phase" to if (applied) "applied" else "none", "canRestore" to applied, "stranded" to false)
            }
            if (method.startsWith("app.")) {
                if (method == "app.install") installExtras = extras
                grantedPackage = extras["package"] as? String
                return appReply
            }
            if (method == "brightness.set") {
                bottom = extras["level"] as Float
                return mapOf("ok" to true, "level" to extras["level"])
            }
            return mapOf(
                "ok" to true, "protocol" to 1, "device" to "ayn-thor", "root" to "granted",
                "capabilities" to capabilities, "settingFixes" to fixes,
                "fan" to (game ?: "balanced"), "fanBaseline" to "balanced", "fanGame" to game,
                "screens" to screens, "brightnessTop" to 0.5f, "brightnessBottom" to bottom,
            )
        }
    }

    private val thor = ApkPlugin("test.thor", "provider", "Test", "1", setOf("a".repeat(64)), 1, "", false, setOf("device"), "test.thor.device", "ayn-thor")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val plugin = Plugin()
    private val changedSlots = CopyOnWriteArrayList<String>()
    private val shown = CopyOnWriteArrayList<String?>()

    /** The games on the screens, the layout, and the panels the session's apps hold. */
    private val live = AtomicReference<Map<String, FanTier?>>(emptyMap())
    private val layout = AtomicReference(ScreenLayout.TopOnly)
    private val held = AtomicReference<Set<HostScreen>>(emptySet())

    private fun control(releaseMs: Long = 8_000, settingMs: Long = 4_000, installMs: Long = 5_000, installEnded: () -> Unit = {}) = DeviceControl(
        transport = plugin, scope = scope, onState = { shown += it?.packageName }, main = main,
        wantedScreens = { taking -> wantedScreens(layout.get(), held.get() + taking) },
        liveFans = { live.get() },
        releaseTimeoutMs = releaseMs, settingTimeoutMs = settingMs, slotChanged = { changedSlots += it },
        installTimeoutMs = installMs, installEnded = installEnded,
    )

    private suspend fun onMain(block: () -> Unit) = withContext(main) { block() }

    private suspend fun blocked() = check(withContext(Dispatchers.IO) { plugin.entered.await(5, TimeUnit.SECONDS) }) { "the call never came" }

    private suspend fun DeviceControl.started() {
        onMain { use(thor) }
        withTimeout(10_000) { awaitIdle() }
    }

    @After fun done() {
        plugin.unblock.countDown()
        scope.cancel()
        main.close()
    }

    private suspend fun settingsDevice(block: String): DeviceControl {
        plugin.capabilities = arrayOf("settings")
        plugin.fixes = arrayOf("ex.launchNoState")
        plugin.blocking = block
        return control(settingMs = 400).also { it.started() }
    }

    @Test fun slowClearProbeGetsAFreshWriteWindowAndStalledProbeAsks() = runBlocking {
        plugin.capabilities = arrayOf("settings")
        plugin.fixes = arrayOf("duckstation.cardPerGame")
        val device = control(settingMs = 400).also { it.started() }
        val pkg = "com.github.stenzek.duckstation"
        assertTrue(device.setting(pkg, FixRequest.Launch) { delay(550); true }.appliedNow)
        assertEquals(listOf(pkg), changedSlots)
        val thread = AtomicReference<String>()
        val stalled = async { device.setting(pkg, FixRequest.Launch) {
            thread.set(Thread.currentThread().name)
            plugin.unblock.await(8, TimeUnit.SECONDS)
            true
        } }
        assertTrue(withTimeout(3500) { stalled.await() }.ask)
        assertEquals("FoldcadeCardProbe", thread.get().substringBefore(" @"))
        assertTrue(withTimeout(1000) {
            device.setting(pkg, FixRequest.Launch) { error("listing still blocked") }.ask
        })
        assertTrue(device.setting(pkg, FixRequest.Status).status!!.first)
        plugin.unblock.countDown()
        assertEquals(1, plugin.calls.count { it.startsWith("settings.apply") })
    }

    @Test fun cancellingTheLaunchCannotLoseAnInFlightCardSwitch() = runBlocking {
        plugin.capabilities = arrayOf("settings")
        plugin.fixes = arrayOf("duckstation.cardPerGame")
        plugin.blocking = "settings.apply"
        val device = control().also { it.started() }
        val pkg = "com.github.stenzek.duckstation"
        val launch = async { device.setting(pkg, FixRequest.Again) }
        blocked()
        launch.cancelAndJoin()
        plugin.unblock.countDown()
        device.setting(pkg, FixRequest.Status) // Queued behind the claimed write.
        assertEquals(listOf(pkg), changedSlots)
    }

    @Test fun timedOutReadCannotApplyAfterLaunch() = runBlocking {
        val device = settingsDevice("settings.status")
        val pkg = "com.explusalpha.GbcEmu"
        val launch = async { device.setting(pkg, FixRequest.Launch, closeIdle = true) }
        blocked()
        assertEquals(FixResult(), withTimeout(3000) { launch.await() })
        plugin.unblock.countDown()
        // A fresh read queues behind the abandoned read.
        assertTrue(device.setting(pkg, FixRequest.Status).status!!.first)
        assertTrue(plugin.calls.none { it.startsWith("settings.apply") })
    }

    @Test fun lateStatusAndQueuedRestoreSkipWritesAndAllowRetry() = runBlocking {
        val device = settingsDevice("settings.status")
        val pkg = "com.explusalpha.GbcEmu"
        val launch = async { device.setting(pkg, FixRequest.Launch, closeIdle = true) }
        blocked()
        val restore = async(start = CoroutineStart.UNDISPATCHED) { device.setting(pkg, FixRequest.Restore) }
        // Both calls have used the time reserved for the read, even if the full timeout hasn't fired.
        delay(350)
        plugin.unblock.countDown()
        assertEquals(FixResult(), launch.await())
        assertEquals(FixResult(), restore.await())
        assertTrue(plugin.calls.none { it.startsWith("settings.apply") || it.startsWith("settings.restore") })
        assertTrue(device.setting(pkg, FixRequest.Launch).appliedNow)
    }

    @Test fun launchWaitsForWriteEvenPastDeadline() = runBlocking {
        val device = settingsDevice("settings.apply")
        val launch = async { device.setting("com.explusalpha.GbcEmu", FixRequest.Launch, closeIdle = true) }
        blocked()
        delay(550)
        assertFalse(launch.isCompleted)
        plugin.unblock.countDown()
        assertTrue(launch.await().appliedNow)
    }

    @Test fun settingsRequireConsentCapabilityAndListedFix() = runBlocking {
        val device = control()
        val pkg = "com.explusalpha.GbcEmu"
        device.setting(pkg, FixRequest.Launch)
        device.started()
        device.setting(pkg, FixRequest.Launch)
        plugin.capabilities = arrayOf("settings")
        device.check()
        device.awaitIdle()
        device.setting(pkg, FixRequest.Launch)
        assertTrue(plugin.calls.none { it.startsWith("settings.") })
    }

    private val apk = java.io.File("staged.apk")
    private val digest = apkSha256("verified bytes".byteInputStream())

    private val verified = PluginRelease("v42", "https://example.org/player.apk", 14, 42L, computedSha256 = digest)

    private suspend fun DeviceControl.tryInstall(target: String = "test.player") =
        install(target, apk, verified) { true }

    @Test fun onlyAuthorizedInstallsSendTheVerifiedDigest() = runBlocking {
        val device = control()
        assertEquals(DeviceInstallResult.Refused, device.tryInstall())
        device.started()
        assertEquals(DeviceInstallResult.Refused, device.tryInstall())
        plugin.capabilities = arrayOf("install")
        onMain { device.refresh() }
        device.awaitIdle()
        assertEquals(DeviceInstallResult.Refused, device.tryInstall(thor.packageName))
        assertEquals(DeviceInstallResult.Refused, device.tryInstall("app.foldcade"))
        assertEquals(DeviceInstallResult.Refused, device.install("test.player", apk, verified) { false })
        assertNull(plugin.installExtras)
        plugin.appReply = mapOf("ok" to true, "versionCode" to 42L)
        assertEquals(DeviceInstallResult.Installed, device.tryInstall())
        assertEquals(mapOf("apk" to apk, "package" to "test.player", "sha256" to digest), plugin.installExtras)
        assertEquals(1, plugin.calls.count { it == "app.install:" })
    }

    @Test fun onlyDefiniteRefusalsAllowAndroidFallback() = runBlocking {
        val device = control()
        plugin.capabilities = arrayOf("install")
        device.started()
        for (error in listOf("bad_request", "digest_mismatch", "no_space", "downgrade", "signer_changed",
            "no_root", "not_allowed", "unsupported")) {
            plugin.appReply = mapOf("ok" to false, "error" to error)
            assertEquals(error, DeviceInstallResult.Refused, device.tryInstall())
        }
        for (error in listOf("failed", "internal", "unknown")) {
            plugin.appReply = mapOf("ok" to false, "error" to error)
            assertEquals(error, DeviceInstallResult.Unknown, device.tryInstall())
        }
        plugin.appReply = null
        assertEquals(DeviceInstallResult.Unknown, device.tryInstall())
        plugin.appReply = mapOf("error" to "bad_request")
        assertEquals(DeviceInstallResult.Unknown, device.tryInstall())
        plugin.appReply = mapOf("ok" to true)
        assertEquals(DeviceInstallResult.Unknown, device.tryInstall())
        plugin.appReply = mapOf("ok" to true, "versionCode" to 41L)
        assertEquals(DeviceInstallResult.Unknown, device.tryInstall())
        plugin.throws["app.install:"] = 1
        assertEquals(DeviceInstallResult.Unknown, device.tryInstall())
    }

    @Test fun queuedInstallHoldsOnlyItsPlayerAndReleasesItOnCompletion() = runBlocking {
        val device = control()
        plugin.capabilities = arrayOf("install")
        device.started()
        plugin.blocking = "state"
        onMain { device.refresh() }
        blocked()
        plugin.appReply = mapOf("ok" to true, "versionCode" to 42L)
        val attempt = scope.async(start = CoroutineStart.UNDISPATCHED) { device.tryInstall() }
        assertTrue(device.installing("test.player"))
        assertFalse(device.installing("other.player"))
        assertEquals(DeviceInstallResult.Unknown, device.tryInstall())
        plugin.unblock.countDown()
        assertEquals(DeviceInstallResult.Installed, attempt.await())
        assertFalse(device.installing("test.player"))
        assertEquals(1, plugin.calls.count { it == "app.install:" })
    }

    @Test fun installTimeoutDoesNotWaitForBinder() = runBlocking {
        val ended = java.util.concurrent.atomic.AtomicInteger()
        val device = control(installMs = 300, installEnded = { ended.incrementAndGet() })
        plugin.capabilities = arrayOf("install")
        device.started()
        plugin.blocking = "app.install"
        val attempt = scope.async { device.tryInstall() }
        blocked()
        assertTrue(device.installing("test.player"))
        assertFalse(device.installing("other.player"))
        assertEquals(DeviceInstallResult.Unknown, withTimeout(3_000) { attempt.await() })
        assertEquals("nothing has ended while the call is still blocked", 0, ended.get())
        assertTrue(device.installing("test.player"))
        plugin.unblock.countDown()
        device.awaitIdle()
        assertFalse(device.installing("test.player"))
        withTimeout(5_000) { while (ended.get() == 0) delay(10) }
        assertEquals(1, ended.get())
    }

    @Test fun installReplyFromPreviousGenerationIsIgnored() = runBlocking {
        val device = control()
        plugin.capabilities = arrayOf("install")
        device.started()
        plugin.appReply = mapOf("ok" to true, "versionCode" to 42L)
        plugin.blocking = "app.install"
        val attempt = scope.async { device.tryInstall() }
        blocked()
        onMain { device.use(null) }
        plugin.unblock.countDown()
        assertEquals(DeviceInstallResult.Unknown, attempt.await())
    }

    @Test fun appActionsNeedCapabilityAndAnExplicitAnswerFromTheCurrentPlugin() = runBlocking {
        val device = control()
        device.started()
        assertFalse(device.grant(AppAccess.Usage, "app.foldcade"))
        assertNull(device.running("test.player"))
        assertFalse(device.stop("test.player"))
        assertTrue(plugin.calls.none { it.startsWith("app.") })
        plugin.capabilities = arrayOf("apps")
        device.check()
        device.awaitIdle()
        plugin.appReply = mapOf("ok" to true, "granted" to true)
        for (access in AppAccess.entries) {
            val target = if (access == AppAccess.Files) "test.player" else "app.foldcade"
            assertTrue(device.grant(access, target))
            assertEquals(target, plugin.grantedPackage)
            assertEquals("app.grant:${access.id}", plugin.calls.last())
        }
        assertNull(device.running("test.player"))
        assertFalse(device.stop("test.player"))
        plugin.appReply = mapOf("ok" to false, "running" to false, "granted" to true)
        assertFalse(device.grant(AppAccess.Settings, "app.foldcade"))
        assertNull(device.running("test.player"))
        assertFalse(device.stop("test.player"))
        plugin.appReply = mapOf("ok" to true, "running" to false)
        assertEquals(false, device.running("test.player"))
        assertEquals("app.status:test.player", plugin.calls.last())
        assertTrue(device.stop("test.player"))
        assertEquals("app.stop:test.player", plugin.calls.last())
        assertTrue(device.apps)
        onMain { device.use(null) }
        assertFalse(device.stop("test.player"))
    }

    @Test fun firstPlayKeepsSetupAndTipsAfterFileAccess() {
        val hokkaido = app.foldcade.plugins.hokkaido.HokkaidoPlayer.FIRST_PLAY_NOTE
        val swap = app.foldcade.plugins.swap2native.Swap2NativePlayer.FIRST_PLAY_NOTE
        val xbox = app.foldcade.plugins.xendroid.XendroidPlayer.FIRST_RUN
        val ready = app.foldcade.language.withFileAccess("hokkaido", hokkaido)
        assertTrue("keys and firmware" in ready && "2. If games look wrong" in ready)
        val play = app.foldcade.language.withFileAccess("swap2-native", swap)
        assertTrue("Tap Play" in play)
        val setup = app.foldcade.language.withFileAccess("xendroid", xbox)
        assertTrue("finish its setup" in setup)
        assertTrue(listOf(ready, play, setup).none { "All files access" in it })
    }

    @Test fun recoveryCanWaitForTheFirstStateBeforeThePluginIsAttached() = runBlocking {
        val control = control()
        val waiting = async(start = CoroutineStart.UNDISPATCHED) { control.awaitFirstState() }
        plugin.blocking = "state"
        onMain { control.use(thor) }
        blocked()
        assertFalse(waiting.isCompleted)
        plugin.unblock.countDown()
        withTimeout(10_000) { waiting.await() }
        onMain { assertEquals(thor.packageName, control.state?.packageName) }
    }

    @Test fun withoutAPluginNothingWaitsAndNothingIsSent() = runBlocking {
        val control = control()
        assertFalse(control.mustLight(setOf(HostScreen.Bottom)))
        var started = false
        control.whenLit(setOf(HostScreen.Bottom)) { started = true }
        assertTrue(started)
        onMain { control.setFan(FanTier.Quiet) }
        control.reconcile()
        onMain { control.onHomeResumed() }
        control.release("test.thor")
        control.awaitIdle()
        assertEquals(emptyList<String>(), plugin.calls)
        assertNull(control.state)
    }

    @Test fun aStuckCallDelaysTheLastGamesEndButNeverDropsIt() = runBlocking {
        plugin.screens = "dual"
        live.set(mapOf("kart" to FanTier.Performance))
        held.set(setOf(HostScreen.Bottom))
        val control = control()
        control.started()
        assertEquals("performance", plugin.game)
        plugin.blocking = "brightness.set"
        control.setBottomBrightness(0.4f)
        blocked()
        // The game leaves while the worker is stuck. Every signal meanwhile is kept, not dropped.
        live.set(emptyMap())
        held.set(emptySet())
        control.reconcile()
        onMain { control.onHomeResumed() }
        plugin.unblock.countDown()
        control.awaitIdle()
        assertNull(plugin.game)
        assertEquals("top", plugin.screens)
    }

    @Test fun aCancelledStartNeverLeavesAPanelLit() = runBlocking {
        val control = control()
        control.started()
        plugin.blocking = "fan.set"
        onMain { control.setFan(FanTier.Quiet) }
        blocked()
        assertTrue(control.mustLight(setOf(HostScreen.Bottom)))
        val start = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            control.whenLit(setOf(HostScreen.Bottom)) { error("a cancelled start must not run") }
        }
        start.cancelAndJoin()
        plugin.unblock.countDown()
        control.awaitIdle()
        assertEquals("top", plugin.screens)
        assertFalse(plugin.calls.any { it == "screens.set:dual" })
    }

    @Test fun aStartWaitsForItsPanelThenRuns() = runBlocking {
        val control = control()
        control.started()
        val lit = control.whenLit(setOf(HostScreen.Bottom)) { plugin.screens }
        assertEquals("dual", lit)
        // Once the start is over and nothing holds the panel, it goes dark again.
        control.awaitIdle()
        assertEquals("top", plugin.screens)
    }

    @Test fun releaseWaitsForTheCallInFlightThenCleansUp() = runBlocking {
        // Whatever the worker is in when consent goes, release returns only after it, with both panels on and no override.
        for (method in listOf("screens.set", "game.begin", "state", "brightness.set")) {
            val plugin = Plugin()
            plugin.screens = if (method == "screens.set") "dual" else "bottom"
            plugin.game = if (method == "state") "performance" else null
            val games = if (method == "game.begin" || method == "brightness.set") mapOf("kart" to FanTier.Performance) else emptyMap()
            val control = DeviceControl(
                transport = plugin, scope = scope, onState = {}, main = main,
                wantedScreens = { if (method == "screens.set") app.foldcade.language.DeviceScreens.Top else app.foldcade.language.DeviceScreens.Bottom },
                liveFans = { games }, releaseTimeoutMs = 8_000,
            )
            plugin.blocking = method
            onMain { control.use(thor) }
            if (method == "brightness.set") {
                control.awaitIdle()
                control.setBottomBrightness(0.4f)
            }
            check(withContext(Dispatchers.IO) { plugin.entered.await(5, TimeUnit.SECONDS) }) { method }
            val release = scope.async { control.release("test.thor") }
            delay(100)
            assertFalse(method, release.isCompleted)
            plugin.unblock.countDown()
            release.await()
            assertNull(method, control.pluginPackage)
            assertEquals(method, "dual", plugin.screens)
            assertNull(method, plugin.game)
            // Nothing calls it afterwards, whatever is signalled.
            val before = plugin.calls.size
            control.reconcile()
            onMain { control.onHomeResumed() }
            control.awaitIdle()
            assertEquals(method, before, plugin.calls.size)
        }
    }

    @Test fun aStaleRefreshCantUndoARelease() = runBlocking {
        plugin.screens = "bottom"
        layout.set(ScreenLayout.BottomOnly)
        live.set(mapOf("kart" to FanTier.Performance))
        val control = control(releaseMs = 300)
        control.started()
        assertEquals("performance", plugin.game)
        plugin.blocking = "state"
        control.check()
        blocked()
        // Stuck past the bound: it is let go untouched.
        control.release("test.thor")
        assertNull(control.pluginPackage)
        // A refresh computed before the consent went names it again: it stays let go.
        onMain { control.use(thor) }
        assertNull(control.pluginPackage)
        val before = plugin.calls.size
        plugin.unblock.countDown()
        control.awaitIdle()
        assertEquals(before, plugin.calls.size)
        // Granted anew, it is used again.
        onMain {
            control.granted("test.thor")
            control.use(thor)
        }
        assertEquals("test.thor", control.pluginPackage)
        control.awaitIdle()
        assertTrue(plugin.calls.size > before)
    }

    @Test fun theHighestTierOfTheGamesOnScreenHolds() = runBlocking {
        plugin.screens = "dual"
        layout.set(ScreenLayout.ShowcaseTop)
        live.set(mapOf("kart" to FanTier.Quiet))
        val control = control()
        control.started()
        assertEquals("quiet", plugin.game)
        suspend fun games(now: Map<String, FanTier?>): String? {
            live.set(now)
            control.reconcile()
            control.awaitIdle()
            return plugin.game
        }
        // A second game on the other screen with a higher tier takes over; the first keeps running.
        assertEquals("performance", games(mapOf("kart" to FanTier.Quiet, "zelda" to FanTier.Performance)))
        assertEquals("quiet", games(mapOf("kart" to FanTier.Quiet)))
        assertNull(games(emptyMap()))
        // The player taking the fan during a game keeps their tier until another game starts.
        assertEquals("quiet", games(mapOf("kart" to FanTier.Quiet)))
        onMain { control.setFan(FanTier.Performance) }
        control.awaitIdle()
        assertNull(plugin.game)
        assertNull(games(mapOf("kart" to FanTier.Quiet)))
        assertEquals("balanced", games(mapOf("kart" to FanTier.Quiet, "zelda" to FanTier.Balanced)))
    }

    @Test fun aGameStartingDuringAFanChoiceKeepsItsTier() = runBlocking {
        plugin.screens = "dual"
        layout.set(ScreenLayout.ShowcaseTop)
        live.set(mapOf("kart" to FanTier.Quiet))
        val control = control()
        control.started()
        assertEquals("quiet", plugin.game)
        plugin.blocking = "fan.set"
        onMain { control.setFan(FanTier.Performance) }
        blocked()
        // Zelda starts while the choice is still in the plugin: the choice was not for it.
        live.set(mapOf("kart" to FanTier.Quiet, "zelda" to FanTier.Balanced))
        control.reconcile()
        plugin.unblock.countDown()
        control.awaitIdle()
        assertEquals("balanced", plugin.game)
    }

    @Test fun aLatePublicationCantBringBackControlsAlreadyGone() = runBlocking {
        val control = control()
        control.started()
        assertEquals("test.thor", shown.last())
        // The worker answers a read while the main thread is busy; consent goes before its state is shown.
        val busy = CountDownLatch(1)
        val blocker = scope.launch(main) {
            busy.await(5, TimeUnit.SECONDS)
            control.use(null)
        }
        val returned = plugin.returned.get()
        control.check()
        withTimeout(5_000) { while (plugin.returned.get() == returned) delay(1) }
        delay(50)
        busy.countDown()
        blocker.join()
        control.awaitIdle()
        withContext(main) { }
        assertNull(shown.last())
        assertNull(control.state)
    }

    @Test fun aReplyReadWhileThePluginIsLetGoChangesNothing() = runBlocking {
        // Hold the reply's parsing after the call checked its generation: consent goes meanwhile.
        val parsing = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val first = java.util.concurrent.atomic.AtomicBoolean()
        val base = mapOf<String, Any?>("ok" to true, "device" to "ayn-thor", "root" to "granted",
            "capabilities" to arrayOf("fan", "screens"), "screens" to "top", "fan" to "balanced")
        val reply = object : Map<String, Any?> by base {
            override fun get(key: String): Any? {
                if (key == "root" && first.compareAndSet(false, true)) {
                    parsing.countDown()
                    check(resume.await(5, TimeUnit.SECONDS))
                }
                return base[key]
            }
        }
        val control = DeviceControl(DeviceTransport { _, _, _, _ -> reply }, scope, { shown += it?.packageName },
            { app.foldcade.language.DeviceScreens.Top }, { emptyMap() }, main = main)
        onMain { control.use(thor) }
        check(withContext(Dispatchers.IO) { parsing.await(5, TimeUnit.SECONDS) })
        onMain { control.use(null) }
        resume.countDown()
        control.awaitIdle()
        withContext(main) { }
        assertNull(control.pluginPackage)
        assertNull(control.state)
        assertNull(shown.last())
        assertFalse(shown.contains("test.thor"))
    }

    @Test fun aStartNeedingNoPanelSupersedesOneStillWaitingForItsPanel() = runBlocking {
        // A ROM waits for the dark bottom panel; an app opens on the lit top meanwhile.
        val control = control()
        control.started()
        val work = LaunchWork()
        val starts = CopyOnWriteArrayList<String>()
        plugin.blocking = "screens.set"
        onMain {
            val generation = work.begin("rom")
            val job = scope.launch {
                control.whenLit(setOf(HostScreen.Bottom)) { withContext(main) { if (work.current(generation)) starts += "old ROM" } }
            }
            work.job = job
            work.lighting = job
        }
        blocked()
        onMain {
            assertFalse(control.mustLight(setOf(HostScreen.Top)))
            assertTrue(work.waitingToLight)
            if (work.waitingToLight) work.cancel()
            starts += "new app"
        }
        // The superseded wait lets go of its panel as it ends.
        work.lighting!!.join()
        plugin.unblock.countDown()
        control.awaitIdle()
        assertEquals(listOf("new app"), starts)
        assertFalse(work.waitingToLight)
        // Nothing wants the bottom panel any more: it goes dark again.
        assertEquals(plugin.calls.toString(), "top", plugin.screens)
    }

    @Test fun releaseRetriesACleanupThePluginRefusedOrFailed() = runBlocking {
        plugin.screens = "bottom"
        layout.set(ScreenLayout.BottomOnly)
        live.set(mapOf("kart" to FanTier.Performance))
        val control = control()
        control.started()
        assertEquals("performance", plugin.game)
        // The panel refuses twice and the override's end throws once: release keeps at it, then lets go.
        plugin.refusals["screens.set:dual"] = 2
        plugin.throws["game.end:"] = 1
        control.release("test.thor")
        assertNull(control.pluginPackage)
        assertEquals("dual", plugin.screens)
        assertNull(plugin.game)
        assertEquals(3, plugin.calls.count { it == "screens.set:dual" })
    }

    @Test fun aFanChoiceBeforeTheGamesOverrideBeganHolds() = runBlocking {
        // The game is on screen, but the plugin hasn't answered yet, so no override has begun.
        plugin.screens = "dual"
        layout.set(ScreenLayout.ShowcaseTop)
        live.set(mapOf("kart" to FanTier.Quiet))
        plugin.blocking = "state"
        val control = control()
        onMain { control.use(thor) }
        blocked()
        onMain { control.setFan(FanTier.Performance) }
        plugin.unblock.countDown()
        control.awaitIdle()
        // The player's tier holds for the game on screen: no game.begin undoes it.
        assertFalse(plugin.calls.toString(), plugin.calls.any { it.startsWith("game.begin") })
        assertTrue(plugin.calls.contains("fan.set:performance"))
        // A game that starts afterwards gets its own tier.
        live.set(mapOf("kart" to FanTier.Quiet, "zelda" to FanTier.Balanced))
        control.reconcile()
        control.awaitIdle()
        assertEquals("balanced", plugin.game)
    }

    @Test fun somethingWithoutATierOpenedBesideTheGameKeepsThePlayersFan() = runBlocking {
        plugin.screens = "dual"
        layout.set(ScreenLayout.ShowcaseTop)
        live.set(mapOf("kart" to FanTier.Quiet))
        val control = control()
        onMain { control.use(thor) }
        control.awaitIdle()
        assertEquals("quiet", plugin.game)
        onMain { control.setFan(FanTier.Performance) }
        control.awaitIdle()
        val before = plugin.calls.size
        // A notice's app opens on the free panel while the game stays.
        live.set(mapOf("kart" to FanTier.Quiet, "notice:com.example.chat" to null))
        control.reconcile()
        control.awaitIdle()
        val after = plugin.calls.drop(before)
        assertFalse(after.toString(), after.any { it.startsWith("game.begin") })
        // Dismissing it changes nothing either.
        live.set(mapOf("kart" to FanTier.Quiet))
        control.reconcile()
        control.awaitIdle()
        assertFalse(plugin.calls.drop(before).any { it.startsWith("game.begin") })
    }

    @Test fun changingARunningGamesTierAfterTheGlobalFanTakesEffect() = runBlocking {
        plugin.screens = "dual"
        layout.set(ScreenLayout.ShowcaseTop)
        live.set(mapOf("kart" to null))
        val control = control()
        onMain { control.use(thor) }
        control.awaitIdle()
        onMain { control.setFan(FanTier.Quiet) }
        control.awaitIdle()
        // Y › Fan on the running game: Default to Performance.
        live.set(mapOf("kart" to FanTier.Performance))
        control.reconcile()
        control.awaitIdle()
        assertEquals("performance", plugin.game)
    }

    @Test fun aStartBeforeThePluginAnsweredWaitsForItsPanel() = runBlocking {
        // Top only, cold: the plugin hasn't said whether the bottom panel is off.
        plugin.blocking = "state"
        val control = control()
        onMain { control.use(thor) }
        blocked()
        // Only a panel the layout leaves dark waits; the lit one, or both in a two-screen layout, start at once.
        assertTrue(withContext(main) { control.mustLight(setOf(HostScreen.Bottom)) })
        assertFalse(withContext(main) { control.mustLight(setOf(HostScreen.Top)) })
        layout.set(ScreenLayout.ShowcaseTop)
        assertFalse(withContext(main) { control.mustLight(setOf(HostScreen.Bottom)) })
        layout.set(ScreenLayout.TopOnly)
        val start = scope.async(main) { control.whenLit(setOf(HostScreen.Bottom)) { plugin.screens } }
        plugin.unblock.countDown()
        // It started only once the panel was lit.
        assertEquals("dual", start.await())
        control.awaitIdle()
        assertEquals("top", plugin.screens)
    }

    @Test fun aPluginWithoutScreenControlNeverHoldsAStart() = runBlocking {
        plugin.capabilities = arrayOf("fan")
        val control = control()
        control.started()
        assertFalse(withContext(main) { control.mustLight(setOf(HostScreen.Bottom)) })
        var started = false
        control.whenLit(setOf(HostScreen.Bottom)) { started = true }
        assertTrue(started)
    }

    @Test fun aGameOnScreenGetsItsTierAgainOnceThePluginIsUpdated() = runBlocking {
        plugin.screens = "dual"
        layout.set(ScreenLayout.ShowcaseTop)
        live.set(mapOf("kart" to FanTier.Quiet))
        val control = control()
        control.started()
        assertEquals("quiet", plugin.game)
        // The player takes the fan: kart keeps their tier while this plugin build is in use.
        onMain { control.setFan(FanTier.Performance) }
        control.awaitIdle()
        assertNull(plugin.game)
        // A new build of the plugin is a new generation: kart is owed its own tier again.
        onMain { control.use(thor.copy(version = "2")) }
        control.awaitIdle()
        assertEquals("quiet", plugin.game)
    }

    @Test fun releaseEndsTheOverrideWhileThePanelKeepsFailing() = runBlocking {
        plugin.screens = "bottom"
        layout.set(ScreenLayout.BottomOnly)
        live.set(mapOf("kart" to FanTier.Performance))
        val control = control(releaseMs = 1_000)
        control.started()
        assertEquals("performance", plugin.game)
        plugin.refusals["screens.set:dual"] = Int.MAX_VALUE
        control.release("test.thor")
        assertNull(control.pluginPackage)
        // The panel never lit, but the override ended on the first pass, and the panel was tried throughout.
        assertNull(plugin.game)
        assertEquals("bottom", plugin.screens)
        assertEquals(1, plugin.calls.count { it == "game.end:" })
        assertTrue(plugin.calls.count { it == "screens.set:dual" } > 1)
    }

    @Test fun aRefreshReadsALevelChangedOutsideFoldcade() = runBlocking {
        layout.set(ScreenLayout.ShowcaseTop)
        plugin.screens = "dual"
        val control = control()
        control.started()
        assertEquals(0.5f, control.state!!.brightnessBottom!!, 0.0001f)
        // Another app sets the bottom panel; R1 opening asks again, with a plain read rather than a probe.
        plugin.bottom = 0.2f
        val before = plugin.calls.size
        onMain { control.refresh() }
        control.awaitIdle()
        assertEquals(0.2f, control.state!!.brightnessBottom!!, 0.0001f)
        assertEquals(listOf("state:"), plugin.calls.drop(before))
    }
}
