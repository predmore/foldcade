package app.foldcade

import android.app.AppOpsManager
import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.api.plugin.LaunchFlag
import app.foldcade.api.plugin.LaunchTarget
import app.foldcade.api.plugin.PlayerExtra
import app.foldcade.api.plugin.StartDisplay
import app.foldcade.localfolder.LocalFolderEntry
import app.foldcade.language.Copy
import app.foldcade.plugins.azahar.AzaharPlayer
import app.foldcade.plugins.azahar.Nintendo3ds
import app.foldcade.plugins.aps3e.Aps3eEntry
import app.foldcade.plugins.armsx2.ArmsX2Entry
import app.foldcade.plugins.duckstation.DuckStationEntry
import app.foldcade.plugins.emulators.EmulatorsEntry
import app.foldcade.plugins.gamenative.GameNativeLibrary
import app.foldcade.plugins.gamenative.GameNativePlayer
import app.foldcade.plugins.gamenative.MAIN_ACTIVITY
import app.foldcade.plugins.hokkaido.HokkaidoPlayer
import app.foldcade.plugins.melonds.EMULATOR_ACTIVITY
import app.foldcade.plugins.melonds.MelonDsPlayer
import app.foldcade.plugins.moonlight.SHORTCUT_TRAMPOLINE
import app.foldcade.plugins.moonlight.MoonlightPlayer
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerLaunchTest {
    private val game = Game(
        backendId = "shelf",
        remoteKey = "nintendo-3ds.azahar",
        platformId = Nintendo3ds.ID,
        availability = Availability.LocalOnly,
        label = "3DS",
    )
    private val uri = LaunchTarget.ContentUri("content://games/title.cci")

    @Test fun optionalPathsNeedBothAccessAndAMapping() {
        val player = HokkaidoPlayer()
        val link = LaunchTarget.ContentUri("content://games/game.nup")
        val file = LaunchTarget.SharedFile("/storage/emulated/0/Game + Update.nup", link.uri)
        for (allowed in listOf(true, false)) for (mapped in listOf(true, false)) {
            val plan = planPlayerLaunch(
                player, game, link, player.packageNames.toSet(), false, false,
                hasAllFilesAccess = { it == HokkaidoPlayer.PACKAGE && allowed },
                sharedFile = { uri -> file.takeIf { mapped && uri == link.uri } },
            ) as PlayerLaunch.Ready
            assertEquals(if (allowed && mapped) file.path else link.uri, plan.intent.dataUri)
            assertEquals(!(allowed && mapped), plan.intent.grantReadUri)
        }
    }

    @Test fun onlyDefaultAllFilesModeUsesThePermission() {
        assertTrue(allFilesAllowed(AppOpsManager.MODE_ALLOWED) { error("unexpected permission check") })
        assertTrue(allFilesAllowed(AppOpsManager.MODE_DEFAULT) { true })
        assertFalse(allFilesAllowed(AppOpsManager.MODE_DEFAULT) { false })
        for (mode in listOf(null, AppOpsManager.MODE_IGNORED, AppOpsManager.MODE_ERRORED, AppOpsManager.MODE_FOREGROUND)) {
            assertFalse(allFilesAllowed(mode) { true })
        }
    }

    @Test fun theSaveProbeUsesThePackageChosenByTheLaunchIntent() {
        val original = AzaharPlayer()
        val selected = object : app.foldcade.api.plugin.Player by original {
            override fun launchIntent(request: app.foldcade.api.plugin.LaunchRequest): app.foldcade.api.plugin.PlayerIntent =
                original.launchIntent(request).copy(packageName = "chosen.flavor")
        }
        assertEquals("chosen.flavor", saveProbePackage(selected, game, uri, original.packageNames.toSet()) { null })
    }

    @Test
    fun missingInstallIsReportedBeforeTheFile() {
        val decision = planPlayerLaunch(
            player = AzaharPlayer(),
            game = game,
            target = null,
            installedPackages = emptySet(),
            anotherBothPanelRunning = false,
            closeConfirmed = false,
        )
        val blocked = decision as PlayerLaunch.Blocked
        assertEquals(LaunchBlock.MissingPlayer, blocked.block)
        assertEquals("Azahar", blocked.playerName)
    }

    @Test
    fun installedPlayerWithoutAFileDoesNotAskForASaveFolder() {
        val decision = planPlayerLaunch(
            player = AzaharPlayer(),
            game = game,
            target = null,
            installedPackages = setOf(AzaharPlayer.PACKAGES.first()),
            anotherBothPanelRunning = false,
            closeConfirmed = false,
        )
        assertEquals(LaunchBlock.NoLocalFile, (decision as PlayerLaunch.Blocked).block)
    }

    @Test
    fun saveFolderComesAfterAContentUri() {
        val player = AzaharPlayer()
        val ask = planPlayerLaunch(
            player = player,
            game = game,
            target = uri,
            installedPackages = setOf("io.github.lime3ds.android"),
            anotherBothPanelRunning = false,
            closeConfirmed = false,
        )
        assertEquals(LaunchBlock.SaveFolder, (ask as PlayerLaunch.Blocked).block)

        player.bindSaveFolder("content://trees/saves")
        val ready = planPlayerLaunch(
            player = player,
            game = game,
            target = uri,
            installedPackages = setOf(AzaharPlayer.PACKAGES.first(), "io.github.lime3ds.android"),
            anotherBothPanelRunning = false,
            closeConfirmed = false,
        ) as PlayerLaunch.Ready
        assertEquals("org.azahar_emu.azahar", ready.intent.packageName)
        assertEquals("content://games/title.cci", ready.intent.dataUri)
        assertTrue(ready.intent.grantReadUri)
        assertTrue(ready.occupiesBothDisplays)
        assertEquals(StartDisplay.Primary, ready.startDisplay)
        assertTrue(LaunchFlag.ClearTop in ready.intent.flags)
        assertEquals("content://trees/saves", player.saveDeclarations(game).single().locationUri)
    }

    @Test
    fun aSkippedSaveFolderStillLaunches() {
        val player = AzaharPlayer()
        val ready = planPlayerLaunch(
            player = player,
            game = game,
            target = uri,
            installedPackages = setOf(AzaharPlayer.PACKAGES.first()),
            anotherBothPanelRunning = false,
            closeConfirmed = false,
            saveFolderSettled = true,
        ) as PlayerLaunch.Ready
        assertFalse(player.hasSaveFolder())
        assertNull(player.saveDeclarations(game).single().locationUri)
        assertEquals("content://games/title.cci", ready.intent.dataUri)
    }

    @Test
    fun anUnresolvedComponentIsTheMissingPlayerState() {
        val player = AzaharPlayer()
        val decision = planPlayerLaunch(
            player = player,
            game = game,
            target = uri,
            installedPackages = setOf("io.github.lime3ds.android"),
            anotherBothPanelRunning = false,
            closeConfirmed = false,
            saveFolderSettled = true,
            componentResolves = { false },
        )
        val blocked = decision as PlayerLaunch.Blocked
        assertEquals(LaunchBlock.MissingPlayer, blocked.block)
        assertEquals("Azahar", blocked.playerName)
    }

    @Test
    fun aSecondBothPanelGameAsksToCloseTheFirst() {
        val session = Session().launch(ExternalApp("already", occupiesBothDisplays = true))
        assertTrue(anotherBothPanelRunning(session, "nintendo-3ds.azahar"))
        assertFalse(anotherBothPanelRunning(session, "already"))

        val player = AzaharPlayer().also { it.bindSaveFolder("content://trees/saves") }
        val ask = planPlayerLaunch(
            player = player,
            game = game,
            target = uri,
            installedPackages = setOf(AzaharPlayer.PACKAGES.first()),
            anotherBothPanelRunning = true,
            closeConfirmed = false,
        )
        assertEquals(LaunchBlock.CloseFirst, (ask as PlayerLaunch.Blocked).block)

        val ready = planPlayerLaunch(
            player = player,
            game = game,
            target = uri,
            installedPackages = setOf(AzaharPlayer.PACKAGES.first()),
            anotherBothPanelRunning = true,
            closeConfirmed = true,
        )
        assertTrue(ready is PlayerLaunch.Ready)
    }

    @Test
    fun platformDeclarationMatchesTheLocalFolderCatalog() {
        val folder = LocalFolderEntry().platforms.first { it.id == Nintendo3ds.ID }
        val player = AzaharPlayer()
        assertEquals(folder.id, player.platformId)
        assertEquals(folder.displayName, "Nintendo 3DS")
        assertEquals(folder.extensions, Nintendo3ds.extensions)
        assertEquals(folder.aliases, Nintendo3ds.aliases)
    }

    @Test
    fun manifestSeesBothPackagesWithoutBroadPackageVisibility() {
        val xml = File("src/main/AndroidManifest.xml").readText()
        assertFalse(xml.contains("QUERY_ALL_PACKAGES"))
        AzaharPlayer.PACKAGES.forEach { name ->
            assertTrue(xml.contains("android:name=\"$name\""))
        }
    }

    @Test
    fun stableMelonDsPackageWinsAndKeepsTheMelonDsLaunch() {
        val ds = dsGame()
        val player = MelonDsPlayer().also { it.bindSaveFolder("content://trees/saves") }
        val ready = planPlayerLaunch(
            player = player,
            game = ds,
            target = LaunchTarget.ContentUri("content://games/title.nds"),
            installedPackages = setOf(MelonDsPlayer.NIGHTLY_PACKAGE, MelonDsPlayer.STABLE_PACKAGE),
            anotherBothPanelRunning = false,
            closeConfirmed = false,
        ) as PlayerLaunch.Ready
        assertEquals(MelonDsPlayer.STABLE_PACKAGE, ready.intent.packageName)
        assertEquals(EMULATOR_ACTIVITY, ready.intent.componentClass)
        assertEquals("content://games/title.nds", ready.intent.dataUri)
        assertTrue(ready.intent.grantReadUri)
        assertTrue(ready.intent.extras.isEmpty())
        assertEquals(setOf(LaunchFlag.NewTask), ready.intent.flags)
        assertTrue(ready.occupiesBothDisplays)
        assertEquals(StartDisplay.Primary, ready.startDisplay)
    }

    @Test
    fun nightlyMelonDsIsUsedWhenItIsTheOnlyInstall() {
        val player = MelonDsPlayer().also { it.bindSaveFolder("content://trees/saves") }
        val ready = planPlayerLaunch(
            player = player,
            game = dsGame(),
            target = LaunchTarget.ContentUri("content://games/title.nds"),
            installedPackages = setOf(MelonDsPlayer.NIGHTLY_PACKAGE),
            anotherBothPanelRunning = false,
            closeConfirmed = false,
        ) as PlayerLaunch.Ready
        assertEquals(MelonDsPlayer.NIGHTLY_PACKAGE, ready.intent.packageName)
        assertEquals(EMULATOR_ACTIVITY, ready.intent.componentClass)
    }

    @Test
    fun melonDsPlatformMatchesTheLocalFolderCatalog() {
        val folder = LocalFolderEntry().platforms.first { it.id == MelonDsPlayer.PLATFORM_ID }
        val player = MelonDsPlayer()
        assertEquals(folder.id, player.platformId)
        assertEquals("Nintendo DS", folder.displayName)
        assertTrue("nds" in folder.aliases)
        assertTrue("nds" in folder.extensions)
    }

    @Test
    fun everyEmulatorPlatformIsInTheLocalFolderCatalog() {
        val folder = LocalFolderEntry().platforms.map { it.id }.toSet()
        (app.foldcade.plugins.eden.EdenEntry().players + EmulatorsEntry().players + DuckStationEntry().players + ArmsX2Entry().players + Aps3eEntry().players + app.foldcade.plugins.xendroid.XendroidEntry().players + app.foldcade.plugins.fractal.FractalEntry().players).forEach { player ->
            assertTrue(player.id, player.platformId in folder)
        }
    }

    @Test
    fun manifestSeesEveryEmulatorPackage() {
        val xml = File("src/main/AndroidManifest.xml").readText()
        (app.foldcade.plugins.eden.EdenEntry().players + EmulatorsEntry().players + DuckStationEntry().players + ArmsX2Entry().players + Aps3eEntry().players + app.foldcade.plugins.xendroid.XendroidEntry().players + app.foldcade.plugins.fractal.FractalEntry().players + app.foldcade.plugins.gbads.GbaDsEntry().players + app.foldcade.plugins.swap2native.Swap2NativeEntry().players).flatMap { it.packageNames }.distinct().forEach { name ->
            assertTrue(name, xml.contains("android:name=\"$name\""))
        }
    }

    @Test
    fun theFirstInstalledEmulatorOpensTheGame() {
        val gba = EmulatorsEntry().players.filter { it.platformId == "game-boy-advance" }
        val pizza = setOf("it.dbtecno.pizzaboygba")
        assertEquals("Pizza Boy GBA", preferredPlayer(gba) { it in pizza }?.displayName)
        val both = pizza + "com.fastemulator.gba"
        assertEquals("My Boy!", preferredPlayer(gba) { it in both }?.displayName)
        assertEquals("My Boy!", preferredPlayer(gba) { false }?.displayName)
        assertNull(preferredPlayer(emptyList()) { true })
    }

    @Test
    fun anEmulatorLaunchesOnThePickerScreenWithAContentUri() {
        val player = app.foldcade.plugins.ppsspp.PpssppPlayer().apply { bindSaveFolder("content://test/saves") }
        val ready = planPlayerLaunch(
            player = player,
            game = game.copy(platformId = "psp"),
            target = LaunchTarget.ContentUri("content://tree/game.iso"),
            installedPackages = setOf("org.ppsspp.ppsspp"),
            anotherBothPanelRunning = true,
            closeConfirmed = false,
        ) as PlayerLaunch.Ready
        assertEquals("org.ppsspp.ppsspp", ready.intent.packageName)
        assertEquals("content://tree/game.iso", ready.intent.dataUri)
        assertFalse(ready.occupiesBothDisplays)
        assertEquals(StartDisplay.PickerChoice, ready.startDisplay)
    }

    @Test
    fun gameNativeLaunchesOnThePickerScreenWithAnIntAppId() {
        val player = GameNativePlayer()
        val ready = planPlayerLaunch(
            player = player,
            game = pcGame(),
            target = LaunchTarget.AppRef(mapOf("app_id" to "730", "game_source" to "STEAM")),
            installedPackages = setOf(GameNativePlayer.VANILLA_PACKAGE, GameNativePlayer.GOLD_PACKAGE),
            anotherBothPanelRunning = false,
            closeConfirmed = false,
        ) as PlayerLaunch.Ready
        assertFalse(ready.occupiesBothDisplays)
        assertEquals(StartDisplay.PickerChoice, ready.startDisplay)
        assertEquals(GameNativePlayer.VANILLA_PACKAGE, ready.intent.packageName)
        assertEquals(MAIN_ACTIVITY, ready.intent.componentClass)
        assertEquals(GameNativePlayer.ACTION_LAUNCH_GAME, ready.intent.action)
        val appId = ready.intent.extras.filterIsInstance<PlayerExtra.Integer>().single()
        assertEquals("app_id", appId.key)
        assertEquals(730, appId.value)
        assertEquals(
            setOf(LaunchFlag.NewTask, LaunchFlag.ClearTop),
            ready.intent.flags,
        )
        assertEquals(Copy.progressInGameNative, GameNativeLibrary.PROGRESS_NOTE)
    }

    @Test
    fun gameNativeGoldIsUsedWhenItIsTheOnlyInstall() {
        val ready = planPlayerLaunch(
            player = GameNativePlayer(),
            game = pcGame(),
            target = LaunchTarget.AppRef(mapOf("app_id" to "4", "game_source" to "EPIC")),
            installedPackages = setOf(GameNativePlayer.GOLD_PACKAGE),
            anotherBothPanelRunning = false,
            closeConfirmed = false,
        ) as PlayerLaunch.Ready
        assertEquals(GameNativePlayer.GOLD_PACKAGE, ready.intent.packageName)
        assertEquals(MAIN_ACTIVITY, ready.intent.componentClass)
    }

    @Test
    fun gameNativeMissingPackageIsTheMissingPlayerState() {
        val decision = planPlayerLaunch(
            player = GameNativePlayer(),
            game = pcGame(),
            target = LaunchTarget.AppRef(mapOf("app_id" to "1", "game_source" to "STEAM")),
            installedPackages = emptySet(),
            anotherBothPanelRunning = false,
            closeConfirmed = false,
        )
        val blocked = decision as PlayerLaunch.Blocked
        assertEquals(LaunchBlock.MissingPlayer, blocked.block)
        assertEquals("GameNative", blocked.playerName)
    }

    @Test
    fun manifestSeesGameNativePackagesAndDoesNotAskForEveryPackage() {
        val xml = File("src/main/AndroidManifest.xml").readText()
        assertFalse(xml.contains("QUERY_ALL_PACKAGES"))
        GameNativePlayer.PACKAGES.forEach { name ->
            assertTrue(xml.contains("android:name=\"$name\""))
        }
    }

    @Test
    fun manifestSeesMelonDsPackagesAndDoesNotAskForEveryPackage() {
        val xml = File("src/main/AndroidManifest.xml").readText()
        assertFalse(xml.contains("QUERY_ALL_PACKAGES"))
        MelonDsPlayer.PACKAGES.forEach { name ->
            assertTrue(xml.contains("android:name=\"$name\""))
        }
    }

    @Test
    fun moonlightLaunchesOnThePickerScreenAndLeavesTheOtherFree() {
        val host = "f81d4fae-7dec-11d0-a765-00a0c91e6bf6"
        val stream = Game(
            backendId = "moonlight",
            remoteKey = "$host|123",
            platformId = "moonlight",
            availability = Availability.LocalOnly,
            label = "Desktop",
        )
        val ready = planPlayerLaunch(
            player = MoonlightPlayer(),
            game = stream,
            target = LaunchTarget.AppRef(
                mapOf(MoonlightPlayer.HOST_UUID to host, MoonlightPlayer.APP_ID to "123"),
            ),
            installedPackages = setOf(MoonlightPlayer.OFFICIAL_PACKAGE),
            anotherBothPanelRunning = false,
            closeConfirmed = false,
        ) as PlayerLaunch.Ready
        assertEquals(MoonlightPlayer.OFFICIAL_PACKAGE, ready.intent.packageName)
        assertEquals(SHORTCUT_TRAMPOLINE, ready.intent.componentClass)
        assertEquals("123", (ready.intent.extras[1] as PlayerExtra.Text).value)
        assertFalse(ready.intent.extras.any { it is PlayerExtra.Integer })
        assertFalse(ready.occupiesBothDisplays)
        assertEquals(StartDisplay.PickerChoice, ready.startDisplay)

        val onTop = Session().place(Panel.Top, ExternalApp(stream.remoteKey, occupiesBothDisplays = false))
        assertNull(onTop.surfaceOn(Panel.Top))
        assertEquals(Surface.CommandCenter, onTop.surfaceOn(Panel.Bottom))
        val homeOnTop = onTop.home(Panel.Top)
        assertNull(homeOnTop.topApp)
        assertNull(homeOnTop.bottomApp)
        assertEquals(Surface.Hero, homeOnTop.surfaceOn(Panel.Top))

        val onBottom = Session().place(Panel.Bottom, ExternalApp(stream.remoteKey, occupiesBothDisplays = false))
        assertEquals(Surface.CommandCenter, onBottom.surfaceOn(Panel.Top))
        assertNull(onBottom.surfaceOn(Panel.Bottom))
        val homeOnBottom = onBottom.home(Panel.Bottom)
        assertNull(homeOnBottom.bottomApp)
        assertEquals(Surface.Hero, homeOnBottom.surfaceOn(Panel.Top))
        assertEquals(Surface.Picker, homeOnBottom.surfaceOn(Panel.Bottom))
    }

    @Test
    fun moonlightWithoutAnInstallIsTheMissingPlayerState() {
        val decision = planPlayerLaunch(
            player = MoonlightPlayer(),
            game = Game(
                backendId = "shelf",
                remoteKey = "moonlight",
                platformId = "moonlight",
                availability = Availability.RemoteOnly,
                label = "Moonlight",
            ),
            target = null,
            installedPackages = emptySet(),
            anotherBothPanelRunning = false,
            closeConfirmed = false,
        )
        assertEquals(LaunchBlock.MissingPlayer, (decision as PlayerLaunch.Blocked).block)
        assertEquals("Moonlight", decision.playerName)
    }

    @Test
    fun manifestSeesMoonlightAndDoesNotAskForEveryPackage() {
        val xml = File("src/main/AndroidManifest.xml").readText()
        assertFalse(xml.contains("QUERY_ALL_PACKAGES"))
        MoonlightPlayer.PACKAGES.forEach { name ->
            assertTrue(xml.contains("android:name=\"$name\""))
        }
    }

    private fun pcGame() = Game(
        backendId = GameNativeLibrary.ID,
        remoteKey = "STEAM_730",
        platformId = "pc",
        availability = Availability.LocalOnly,
        label = "Counter-Strike",
    )

    private fun dsGame() = Game(
        backendId = "shelf",
        remoteKey = "nintendo-ds.melonds",
        platformId = MelonDsPlayer.PLATFORM_ID,
        availability = Availability.LocalOnly,
        label = "DS",
    )
}
