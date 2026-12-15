package app.foldcade

import app.foldcade.language.DEVICE_THOR
import app.foldcade.language.parseDeviceState
import app.foldcade.plugins.aps3e.Aps3ePlayer
import app.foldcade.plugins.dolphin.DolphinPlayer
import app.foldcade.plugins.hokkaido.HokkaidoPlayer
import org.junit.Assert.*
import org.junit.Test

class SaveBridgeTest {
    private val pkg = "app.foldcade.thor.debug"
    private val tree = treeUri(DEBUG_SAVES, DATA_ID)
    private val player = Aps3ePlayer()
    private val id = bridgePlace(player, "aenu.aps3e")
    private val uri = folderDocumentUri(tree, id)
    private val grant = SaveFolderGrant(tree, true, true, bridgePackages = setOf("aenu.aps3e"))
    private val own = treeUri("aenu.aps3e.provider", "/storage/emulated/0/" + id.removePrefix("primary:"))
    private val provider = SaveFolderGrant(own, true, true)
    private val old = mapOf("device" to DEVICE_THOR, "root" to "granted", "capabilities" to arrayOf("saves"),
        "saveRoots" to arrayOf("hokkaido"))
    private val current = old + mapOf("saveRoots" to arrayOf("hokkaido", "android-data"),
        "savePackages" to arrayOf(HokkaidoPlayer.PACKAGE, "aenu.aps3e"))
    private fun finder(vararg grants: SaveFolderGrant) = SaveFolderFinder(grants.toList(), { true },
        { listOf("config", "GC") }, { false }, { false })

    @Test fun legacyBundlesOnlyOfferTheOriginalHokkaidoFlow() {
        val state = parseDeviceState(pkg, old)
        assertTrue(state!!.savePackages.isEmpty())
        assertNull(offeredDataTree(state, pkg))
        assertEquals(HokkaidoPlayer.DEBUG_TREE, hokkaidoTree(state, pkg, true))
        val updated = parseDeviceState(pkg, current)
        assertEquals(grant.bridgePackages + HokkaidoPlayer.PACKAGE, updated!!.savePackages)
        assertEquals(tree, offeredDataTree(updated, pkg))
        assertEquals(HokkaidoPlayer.DEBUG_TREE, hokkaidoTree(updated, pkg, true))
        assertNull(offeredDataTree(updated, null))
        assertNull(offeredDataTree(updated, "app.foldcade.thor"))
        for (bad in listOf(current - "savePackages", current - "capabilities", current + ("root" to "denied")))
            assertNull(offeredDataTree(parseDeviceState(pkg, bad), pkg))
    }

    @Test fun resultMustMatchEveryRequestedTreeInOrderAndStillBeOffered() {
        val expected = listOf(tree, HokkaidoPlayer.DEBUG_TREE)
        assertTrue(acceptsSaveLink(expected, expected, tree, expected, LINK_FLAGS))
        assertFalse(acceptsSaveLink(expected, expected, tree, expected.reversed(), LINK_FLAGS))
        assertFalse(acceptsSaveLink(expected, expected, tree, expected.drop(1), LINK_FLAGS))
        assertFalse(acceptsSaveLink(expected, expected.take(1), tree, expected, LINK_FLAGS))
        assertFalse(acceptsSaveLink(expected, expected, uri, expected, LINK_FLAGS))
        assertTrue(acceptsSaveLink(expected, expected, tree, expected, LINK_FLAGS or 256))
        for (bit in listOf(1, 2, 64, 128))
            assertFalse(acceptsSaveLink(expected, expected, tree, expected, LINK_FLAGS xor bit))
    }

    @Test fun vetoesOnlyGameOpenJournalAndTitleBusyAndFailsClosed() {
        val ready = mapOf("ok" to true, "root" to "granted", "installed" to true, "journal" to false,
            "game" to false, "open" to false, "activity" to true, "running" to true)
        assertEquals(BridgeStatus.Ready, bridgeStatus(ready))
        for (key in listOf("game", "open", "titleBusy")) assertEquals(BridgeStatus.Busy, bridgeStatus(ready + (key to true)))
        assertEquals(BridgeStatus.Journal, bridgeStatus(ready + ("journal" to true)))
        for (key in listOf("game", "open", "journal", "root", "installed", "ok"))
            assertEquals(BridgeStatus.Unavailable, bridgeStatus(ready - key))
        assertEquals(BridgeStatus.Unavailable, bridgeStatus(ready, title = true))
        val bridge = SaveBridge(DeviceTransport { authority, method, arg, extras ->
            assertEquals(DEBUG_SAVES, authority)
            assertEquals("saves.status", method)
            assertEquals("aenu.aps3e", arg)
            assertEquals(mapOf("document" to "$id/save"), extras)
            ready + ("open" to true)
        }) { true }
        val spot = SaveSpot("slot", uri, "save")
        assertTrue(bridge.check(spot, false, "$id/save").open)
        assertThrows(HokkaidoNotPlaced::class.java) { bridge.check(spot, true, "$id/save") }
    }

    @Test fun mirroredIdentitiesRankAfterSafAndBeforeAllFiles() {
        val external = treeUri(SharedPaths.EXTERNAL_STORAGE_AUTHORITY, id)
        val saf = SaveFolderGrant(external, true, true)
        val all = SaveFolderGrant(SharedStorageProvider.tree("app.foldcade"), true, true, allFiles = true)
        assertEquals(storageIdentity(external), storageIdentity(uri))
        assertEquals(storageIdentity(uri), storageIdentity(uri.replace(DEBUG_SAVES, RELEASE_SAVES)))
        assertEquals(external, finder(grant, all, saf).reachable(id))
        assertEquals(uri, finder(all, grant).reachable(id))
        assertNull(finder(grant).reachable("$DATA_ID/other/files"))
        assertEquals("aPS3e", folderPathLabel(uri))
    }

    @Test fun keepWorkingChoicesAndOnlyHealTheSameLocation() {
        val finder = finder(grant)
        val choice = SavedSaveFolder(own, false)
        assertEquals(SaveBinding(choice, own), finder.binding(player, player, choice, { uri }, { true }, { true }, true))
        val other = SavedSaveFolder(treeUri(SharedPaths.EXTERNAL_STORAGE_AUTHORITY, "primary:Games"), false)
        assertEquals(SaveBinding(other, null), finder.binding(player, player, other, { uri }, { false }, { false }, true))
        assertEquals(SaveBinding(SavedSaveFolder(uri, true), uri), finder.binding(player, player, choice, { uri }, { false }, { false }, true))
        assertEquals(SaveBinding(choice, uri), finder.binding(player, player, choice, { uri }, { true }, { false }, true))
        assertEquals(SaveBinding(choice, uri), finder.binding(player, player, choice, { uri }, { false }, { false }, false))
        val saved = SavedSaveFolder(uri, true)
        assertEquals(SaveBinding(saved, folderDocumentUri(own, folderTreeId(own))),
            finder(provider).binding(player, player, saved, { null }, { false }, { false }, false))
    }

    @Test fun rediscoverOnlyStaleAutomaticFoldersDuringDiscovery() {
        val arms = app.foldcade.plugins.armsx2.ArmsX2Player()
        val stable = SavedSaveFolder(folderDocumentUri(tree, bridgePlace(arms, "com.armsx2")), true)
        val nightly = folderDocumentUri(tree, bridgePlace(arms, "com.armsx2.nightly"))
        val finder = SaveFolderFinder(listOf(grant.copy(bridgePackages = setOf("com.armsx2.nightly"))),
            { it == nightly }, { listOf("memcards") }, { false }, { false })
        val chosen = stable.copy(found = false)
        assertEquals(SaveBinding(chosen, null), finder.binding(arms, arms, chosen, { error("chosen") }, { false }, { false }, true))
        assertEquals(SaveBinding(stable, null), finder.binding(arms, arms, stable, { error("use time") }, { false }, { false }, false))
        assertEquals(SaveBinding(stable, stable.uri), finder.binding(arms, arms, stable, { error("working") }, { true }, { true }, true))
        assertEquals(SaveBinding(null, null), finder.binding(arms, arms, stable, { null }, { false }, { false }, true))
        assertEquals(SaveBinding(SavedSaveFolder(nightly, true), nightly),
            finder.binding(arms, arms, stable, { finder.find(arms).folder }, { false }, { false }, true))
    }

    @Test fun fractalProviderMayPointElsewhereUntilReinstalled() {
        val fractal = app.foldcade.plugins.fractal.FractalPlayer()
        val root = treeUri("dev.dfd.fractal.provider", "root")
        val saved = SavedSaveFolder(root, false)
        val data = grant.copy(bridgePackages = fractal.packageNames.toSet())
        val default = folderDocumentUri(tree, bridgePlace(fractal, fractal.packageNames.single()))
        fun routes(vararg extra: SaveFolderGrant) = SaveFolderFinder(listOf(data, *extra),
            { it == default }, { listOf("mlc01") }, { false }, { false })
        val held = routes(SaveFolderGrant(root, true, true))
        assertNull(held.find(fractal).folder)
        assertNull(held.alternate(fractal, fractal, root))
        assertNotEquals(saveLocation(fractal, root), saveLocation(fractal, default))
        assertEquals(SaveBinding(saved, root), held.binding(fractal, fractal, saved, { default }, { true }, { false }, true))
        assertEquals(SaveBinding(saved, null), routes().binding(fractal, fractal, saved, { default }, { false }, { false }, false))
        assertEquals(SaveBinding(SavedSaveFolder(default, true), default),
            routes().binding(fractal, fractal, saved, { error("heal") }, { false }, { false }, true))
    }

    @Test fun edenDataAndProviderRootsNameTheSameLocationButAnotherPackageCannotHeal() {
        val eden = app.foldcade.plugins.eden.EdenPlayer()
        val pkg = eden.packageNames.first()
        val data = grant.copy(bridgePackages = setOf(pkg))
        val document = bridgePlace(eden, pkg)
        val expected = folderDocumentUri(tree, document)
        assertTrue(edenDataRoot(pkg, DEBUG_SAVES, document))
        assertFalse(edenDataRoot(pkg, DEBUG_SAVES, "$document/keys"))
        assertEquals(expected, finder(data).find(eden).folder)
        assertEquals(expected, finder(data).alternate(eden, eden, treeUri("$pkg.user", "root/")))
        assertNull(finder(data).alternate(eden, eden, treeUri("${eden.packageNames.last()}.user", "root")))
        assertNull(finder(grant).alternate(player, player, treeUri("aenu.aps3e.provider",
            "/storage/emulated/10/Android/data/aenu.aps3e/files/aps3e")))
    }

    @Test fun onlyOneMatchingPlaceCanBind() {
        assertEquals(uri, finder(grant).find(player).folder)
        val dolphin = DolphinPlayer()
        val data = grant.copy(bridgePackages = dolphin.packageNames.toSet())
        val shared = SaveFolderGrant(treeUri(SharedPaths.EXTERNAL_STORAGE_AUTHORITY, "primary:dolphin-emu"), true, true)
        val result = finder(shared, data).find(dolphin)
        assertEquals(2, result.candidates.size)
        assertNull(result.folder)
        assertNull(finder(shared, data).binding(dolphin, dolphin, null, { result.folder }, { true }, { true }, true).active)
    }
}
