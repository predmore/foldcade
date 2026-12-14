package app.foldcade

import app.foldcade.api.plugin.Availability
import app.foldcade.api.plugin.Game
import app.foldcade.language.*
import app.foldcade.plugins.eden.EdenProfile
import app.foldcade.plugins.hokkaido.HokkaidoPlayer
import org.junit.Assert.*
import org.junit.Test

class HokkaidoSavesTest {
    private val pkg = "app.foldcade.thor"
    private val tree = HokkaidoPlayer.RELEASE_TREE
    private val state = mapOf("device" to DEVICE_THOR, "root" to "granted", "capabilities" to arrayOf("saves"), "saveRoots" to arrayOf("hokkaido"))

    @Test fun onlyLinkTheAuthorizedInstalledRootWithTheFullGrant() {
        val offered = parseDeviceState(pkg, state)
        assertEquals(tree, hokkaidoTree(offered, pkg, true))
        assertEquals(HokkaidoPlayer.DEBUG_TREE, hokkaidoTree(parseDeviceState("$pkg.debug", state), "$pkg.debug", true))
        assertNull(hokkaidoTree(offered, null, true))
        assertNull(hokkaidoTree(offered, "$pkg.debug", true))
        assertNull(hokkaidoTree(offered, pkg, false))
        for (bad in listOf(state - "capabilities", state - "saveRoots", state + ("root" to "denied"),
                state + ("saveRoots" to arrayOf("other")), state + ("saveRoots" to "hokkaido"))) {
            assertNull(hokkaidoTree(parseDeviceState(pkg, bad), pkg, true))
        }
        val flags = 1 or 2 or 64 or 128
        assertTrue(acceptsHokkaidoLink(tree, tree, tree, flags))
        assertFalse(acceptsHokkaidoLink(tree, null, tree, flags))
        assertFalse(acceptsHokkaidoLink(tree, tree, HokkaidoPlayer.DEBUG_TREE, flags))
        assertFalse(acceptsHokkaidoLink(tree, tree, "$tree/document/hokkaido%3A", flags))
        for (flag in listOf(1, 2, 64, 128)) assertFalse(acceptsHokkaidoLink(tree, tree, tree, flags xor flag))
    }

    @Test fun unknownStatusCannotAuthorizeAReadOrAWrite() {
        val ready = mapOf("ok" to true, "root" to "granted", "installed" to true, "running" to false, "titleBusy" to false, "journal" to false)
        assertEquals(HokkaidoStatus.Ready, hokkaidoStatus(ready))
        for (key in ready.keys) assertEquals(HokkaidoStatus.Unavailable, hokkaidoStatus(ready - key))
        assertEquals(HokkaidoStatus.Unavailable, hokkaidoStatus(ready + ("root" to "absent")))
        assertEquals(HokkaidoStatus.Unavailable, hokkaidoStatus(ready + ("installed" to false)))
        assertEquals(HokkaidoStatus.Busy, hokkaidoStatus(ready + ("running" to true)))
        assertEquals(HokkaidoStatus.Busy, hokkaidoStatus(ready + ("titleBusy" to true)))
        assertEquals(HokkaidoStatus.Journal, hokkaidoStatus(ready + mapOf("titleBusy" to true, "journal" to true)))
    }

    @Test fun aGrantAloneNeverProvesTheAccountOrRommCopy() {
        val player = HokkaidoPlayer()
        val game = Game("romm", "66", player.platformId, Availability.Cached, "Game")
        val bound = FolderRef(storageIdentity(tree), player.displayName)
        val nand = EdenSaveDirectory("nand", tree, "nand")
        val access = EdenSaveAccess.Ready(tree, nand, nand, EdenProfile.Missing, false)
        fun verdict(a: EdenSaveAccess) = edenRootVerdict(bound, a, HokkaidoPlayer.PACKAGE, 10)
        assertEquals(RootVerdict.NoNews, verdict(EdenSaveAccess.Unknown))
        assertEquals(RootVerdict.NoNews, verdict(access))
        assertEquals(RootVerdict.NoNews, verdict(access.copy(profile = EdenProfile.Unreadable)))
        val user = access.copy(profile = EdenProfile.User("01".repeat(16)))
        assertEquals(RootVerdict.NoNews, verdict(user.copy(dataUri = HokkaidoPlayer.DEBUG_TREE)))
        val proof = verdict(user) as RootVerdict.Uses
        assertNull(saveLaunchOffer(player, true))
        fun health(location: LocationFact, remote: OffDeviceFact) =
            gameSaveHealth(game, player, true, false, reachable = true, location = location, offDevice = remote)
        val verified = LocationFact.Verified(bound, proof.evidence, 10)
        val receipt = OffDeviceFact.OnRomm(20)
        assertTrue(health(verified, receipt) is SaveStatus.DeviceOnly)
        player.bindSaveFolder(tree)
        assertTrue(health(LocationFact.Bound(bound), receipt) is SaveStatus.Unconfirmed)
        assertTrue(health(verified, OffDeviceFact.Unknown) is SaveStatus.Unconfirmed)
        assertTrue(health(verified, receipt) is SaveStatus.Protected)
    }
}
